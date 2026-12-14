package dev.w2in.core

import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.util.UUID

private val MIME_PATTERN = Regex("^[A-Za-z0-9*!#$&^_.+-]+/[A-Za-z0-9*!#$&^_.+-]+$")

enum class SecurityNoticeKind {
    /** The package used an operation it never declared in its manifest. */
    UNDECLARED_CAPABILITY,

    /** The package declared the operation, but the user has not approved it. */
    DECLARED_BUT_DENIED,

    /** The user approved the operation earlier and then revoked it. */
    REVOKED,

    /** The runtime or transport does not implement the operation. */
    UNSUPPORTED,

    /** Ordinary connection or lifecycle state, not a security decision. */
    LIFECYCLE,
}

data class SecurityNotice(
    val kind: SecurityNoticeKind,
    val permission: String?,
    val message: String,
)

class SessionException(
    val code: String,
    message: String,
    val requestId: Any? = null,
    val permission: String? = null,
    val detail: String? = null,
) : Exception(message)

/**
 * トランスポート非依存の W2IN セッション。
 *
 * - WebView / SDK からのメッセージを検証し、権限と押下台帳を適用する。
 * - 実際の入力送出は [InputTransport] に委譲する（Beta では LegacyTcpTransport）。
 * - RDP 資格情報には一切触れない。Display の設定は config として受け取るだけ。
 *
 * 権限の実効値は「パッケージ宣言 ∩ ユーザー承認 ∩ ランタイム実装」。
 * さらに入力の送出には有効な実行セッション（hello 済み・前面・停止していない）
 * を必要とする。
 */
class W2inSession(
    private val identity: PackageIdentity,
    declaredPermissions: List<PermissionRequest>,
    approvedPermissions: Set<W2inPermission>,
    private val transport: InputTransport,
    private val storage: PackageStorage,
    private val hostServices: HostServices = HostServices.NONE,
    private val listener: Listener,
    initialViewport: Viewport,
    private val nowNanos: () -> Long = System::nanoTime,
) {
    interface Listener {
        /** WebView へ渡す native→web イベント。UI スレッドで実行されることは保証しない。 */
        fun toWeb(message: JSONObject)
        fun onTransportState(state: TransportState, detail: String?)
        fun onLog(level: String, message: String)

        /**
         * ランタイムが単独でユーザーへ出せるセキュリティ通知。
         * 実装は集約・間引きを行うこと。権限付与ダイアログを自動で出してはならない。
         */
        fun onSecurityNotice(notice: SecurityNotice) {}
    }

    private val sessionId: String = UUID.randomUUID().toString()

    private val declarationOrder: List<W2inPermission> =
        declaredPermissions.map { it.permission }.distinct()
    private val declared: Map<W2inPermission, PermissionRequest> =
        declaredPermissions.associateBy { it.permission }

    @Volatile
    private var granted: Set<W2inPermission> =
        approvedPermissions.intersect(declared.keys).toSet()

    @Volatile
    private var revoked: Set<W2inPermission> = emptySet()

    private val ledger = InputLedger()
    private val pendingDocuments = LinkedHashSet<Any>()

    @Volatile
    private var viewport: Viewport = initialViewport

    @Volatile
    private var displayConfig: DisplayConfig? = null

    @Volatile
    private var webReady = false

    @Volatile
    private var active = false

    @Volatile
    private var foreground = true

    @Volatile
    private var stopped = false

    private var tokenBucket = W2in.MESSAGE_BURST.toDouble()
    private var lastRefillNanos = nowNanos()

    private val transportListener = object : InputTransport.Listener {
        override fun onState(state: TransportState, detail: String?) {
            if (state == TransportState.DISCONNECTED) {
                // 送れないので台帳だけ破棄する。再接続時に押下を再生しない（安全側）。
                val held = synchronized(this@W2inSession) {
                    val count = ledger.heldKeyCount + ledger.heldButtonCount
                    ledger.clear()
                    count
                }
                if (held > 0) {
                    emit(
                        "input.released",
                        JSONObject()
                            .put("reason", "transport.disconnected")
                            .put("count", held)
                            .put("sent", 0),
                    )
                    listener.onLog("warn", "discarded $held held input(s) after transport loss")
                }
            }
            listener.onTransportState(state, detail)
            emit(
                "transport.state",
                JSONObject()
                    .put("state", state.name.lowercase())
                    .put("kind", transport.kind)
                    .put("detail", detail ?: JSONObject.NULL),
            )
        }

        override fun onConfig(config: DisplayConfig) {
            displayConfig = config
            if (W2inPermission.DISPLAY_INFO in granted) {
                emit("display.config", configToJson(config))
            }
        }
    }

    fun start() {
        if (stopped) return
        transport.start(transportListener)
        listener.onLog("info", "session started: ${identity.id} ${identity.version}")
    }

    /** ユーザー操作で再接続する。押下状態は解放してから繋ぎ直す。 */
    fun reconnect() {
        if (stopped) return
        releaseAll("reconnect")
        transport.flush(1000)
        transport.start(transportListener)
        transport.retryNow()
    }

    /** セッションと WebView は維持したまま TCP 接続だけを閉じる。 */
    fun disconnectTransport(reason: String) {
        releaseAll(reason)
        transport.flush(1000)
        transport.stop()
    }

    fun isWebReady(): Boolean = webReady

    fun isActive(): Boolean = active && foreground && !stopped

    fun transportState(): TransportState = transport.state

    fun setViewport(next: Viewport) {
        viewport = next
        emit("viewport.changed", viewportToJson(next))
    }

    /**
     * アプリの前面/背面を反映する。背面では入力を解放し、以後の送出を拒否する。
     * RDP セッションや WebView は維持する。
     */
    fun setForeground(value: Boolean) {
        if (foreground == value) return
        foreground = value
        if (!value) releaseAll("background")
    }

    fun grantedPermissions(): Set<W2inPermission> = granted

    fun revokedPermissions(): Set<W2inPermission> = revoked

    fun isClosed(): Boolean = stopped

    /** Declaration, approval, runtime support, and non-revocation, without the foreground check. */
    fun hasEffectivePermission(permission: W2inPermission): Boolean =
        permission in granted &&
            permission !in revoked &&
            Capabilities.supports(permission)

    /**
     * 実行中の許可を更新する（剥奪・再許可）。剥奪時は保持入力を解放する。
     * セッションの再作成は不要。
     */
    fun updateGrants(next: Set<W2inPermission>) {
        synchronized(this) {
            val oldGranted = granted
            val sanitized = next.intersect(declared.keys).toSet()
            val removed = oldGranted - sanitized
            granted = sanitized
            revoked = (revoked + removed) - sanitized
            if (removed.any { it.controlsInput() }) {
                releaseAll("permission revoked")
            }
            if (W2inPermission.DISPLAY_INFO in sanitized &&
                W2inPermission.DISPLAY_INFO !in oldGranted
            ) {
                displayConfig?.let { emit("display.config", configToJson(it)) }
            }
            emit(
                "permissions.changed",
                JSONObject()
                    .put("permissions", JSONArray(sanitized.map { it.wire }.sorted()))
                    .put("revoked", JSONArray(revoked.map { it.wire }.sorted())),
            )
        }
    }

    /**
     * Completes an asynchronous host document operation. The host must call
     * this for every open/save request, including cancellation and errors.
     */
    fun deliverDocumentResult(
        requestId: Any,
        action: String,
        ok: Boolean,
        cancelled: Boolean = false,
        name: String? = null,
        mimeType: String? = null,
        text: String? = null,
        size: Int = 0,
        error: String? = null,
    ) {
        synchronized(this) {
            if (!pendingDocuments.remove(requestId)) return
            val body = JSONObject()
                .put("requestId", requestId)
                .put("action", action)
                .put("ok", ok)
                .put("cancelled", cancelled)
                .put("size", size)
            if (name != null) body.put("name", name)
            if (mimeType != null) body.put("mimeType", mimeType)
            if (text != null) body.put("text", text)
            if (error != null) body.put("error", error)
            emit("document.result", body)
        }
    }

    fun availableCapabilities(): List<String> =
        (Capabilities.native + "transport.${transport.kind}").distinct().sorted()

    /** WebView の準備完了時に呼ぶ。client.hello 前でも state を確認できる。 */
    fun snapshot(): JSONObject = sessionReady(JSONObject())

    fun stop(reason: String) {
        if (stopped) return
        stopped = true
        active = false
        webReady = false
        pendingDocuments.clear()
        releaseAll(reason)
        if (!transport.flush(1000)) {
            listener.onLog("warn", "timed out flushing held input before stop")
        }
        transport.stop()
        listener.onLog("info", "session stopped: $reason")
    }

    /** フォーカス喪失・画面離脱・WebView 破棄時に必ず呼ぶ。 */
    fun releaseAll(reason: String): Int {
        val events = synchronized(this) { ledger.releaseEvents() }
        var sent = 0
        for (event in events) {
            if (transport.send(event)) sent++
        }
        if (events.isNotEmpty()) {
            emit(
                "input.released",
                JSONObject()
                    .put("reason", reason)
                    .put("count", events.size)
                    .put("sent", sent),
            )
            listener.onLog("info", "released ${events.size} held inputs ($reason)")
        }
        return events.size
    }

    /**
     * WebView からの 1 メッセージを処理する。
     * 返り値は同期 ack。非同期の結果は native→web イベントで返す。
     */
    fun handleWebMessage(raw: String): JSONObject = synchronized(this) {
        try {
            if (stopped) throw SessionException("NOT_ACTIVE", "session is closed")
            val rawBytes = raw.toByteArray(StandardCharsets.UTF_8)
            if (rawBytes.size > W2in.MAX_WEB_MESSAGE_BYTES) {
                throw SessionException("message_too_large", "message exceeds the size limit")
            }
            if (!consumeToken()) {
                throw SessionException("rate_limited", "too many messages")
            }

            val message = try {
                JSONObject(raw)
            } catch (_: Exception) {
                throw SessionException("invalid_json", "message is not a JSON object")
            }
            val version = message.optInt("v", W2in.PROTOCOL_VERSION)
            if (version != W2in.PROTOCOL_VERSION) {
                throw SessionException(
                    "protocol_version_unsupported",
                    "unsupported message version: $version",
                )
            }
            val type = message.optString("type")
            if (type.isEmpty()) throw SessionException("missing_type", "message.type is required")

            when (type) {
                "client.hello" -> handleHello(message)
                "client.bye" -> {
                    releaseAll("client.bye")
                    active = false
                    webReady = false
                }
                // Releasing input is always safe, even before hello or after revocation.
                "input.releaseAll" -> releaseAll("web request")
                "ping" -> {
                    if (!webReady) throw SessionException("handshake_required", "send client.hello first")
                    emit("pong", JSONObject().put("t", message.opt("t") ?: 0L))
                }
                else -> {
                    requireActiveSession()
                    handleInput(type, message)
                }
            }
            JSONObject().put("ok", true)
        } catch (e: SessionException) {
            val error = JSONObject()
                .put("code", e.code)
                .put("message", e.message ?: e.code)
            if (e.requestId != null) error.put("requestId", e.requestId)
            if (e.permission != null) error.put("permission", e.permission)
            if (e.detail != null) error.put("detail", e.detail)
            emit("error", error)
            listener.onLog("warn", "rejected ${e.code}: ${e.message}")
            JSONObject().put("ok", false).put("error", error)
        } catch (e: InputLimitException) {
            val error = JSONObject()
                .put("code", "INVALID_ARGUMENT")
                .put("message", e.message ?: "input limit reached")
                .put("detail", "input_limit")
            emit("error", error)
            JSONObject().put("ok", false).put("error", error)
        } catch (e: Exception) {
            val error = JSONObject()
                .put("code", "internal_error")
                .put("message", "internal error")
            listener.onLog("error", "internal error: ${e.javaClass.simpleName}")
            JSONObject().put("ok", false).put("error", error)
        }
    }

    private fun handleHello(message: JSONObject) {
        if (stopped) throw SessionException("NOT_ACTIVE", "session is closed")
        val version = message.optInt("protocolVersion", -1)
        if (version != W2in.PROTOCOL_VERSION) {
            throw SessionException(
                "protocol_version_unsupported",
                "runtime supports protocol ${W2in.PROTOCOL_VERSION}",
            )
        }
        if (webReady) {
            throw SessionException("handshake_duplicate", "client.hello was already sent")
        }
        webReady = true
        active = true
        emit("session.ready", sessionReady(message))
        listener.onLog("info", "web client hello accepted")
    }

    private fun requireActiveSession() {
        if (stopped) throw SessionException("NOT_ACTIVE", "session is closed")
        if (!webReady) throw SessionException("handshake_required", "send client.hello first")
        if (!active || !foreground) {
            throw SessionException("NOT_ACTIVE", "input is not active in the foreground")
        }
    }

    private fun sessionReady(hello: JSONObject): JSONObject {
        val body = JSONObject()
            .put("sessionId", sessionId)
            .put("protocolVersion", W2in.PROTOCOL_VERSION)
            .put("specVersion", W2in.SPEC_VERSION)
            .put(
                "package",
                JSONObject()
                    .put("id", identity.id)
                    .put("name", identity.name)
                    .put("version", identity.version)
                    .put("publisherId", identity.publisherId ?: JSONObject.NULL)
                    .put("publisherName", identity.publisherName ?: JSONObject.NULL)
                    .put("manifestSha256", identity.manifestSha256)
                    .put("packageSha256", identity.packageSha256)
                    .put("signatureVerified", identity.signatureVerified)
                    .put("signerKeyId", identity.signerKeyId ?: JSONObject.NULL),
            )
            .put(
                "transport",
                JSONObject()
                    .put("kind", transport.kind)
                    .put("state", transport.state.name.lowercase()),
            )
            .put("capabilities", JSONArray(availableCapabilities()))
            .put("permissions", JSONArray(granted.map { it.wire }.sorted()))
            .put("requestedPermissions", JSONArray(declared.keys.map { it.wire }.sorted()))
            .put(
                "requiredPermissions",
                JSONArray(declarationOrder.filter { declared[it]?.required == true }.map { it.wire }),
            )
            .put(
                "optionalPermissions",
                JSONArray(declarationOrder.filter { declared[it]?.required == false }.map { it.wire }),
            )
            .put("permissionDetails", permissionDetailsJson())
            .put("viewport", viewportToJson(viewport))
            .put(
                "limits",
                JSONObject()
                    .put("maxMessageBytes", W2in.MAX_WEB_MESSAGE_BYTES)
                    .put("maxHeldKeys", W2in.MAX_HELD_KEYS)
                    .put("maxTextCodePoints", W2in.MAX_TEXT_CODE_POINTS)
                    .put("maxDelta", W2in.MAX_DELTA)
                    .put("maxWheel", W2in.MAX_WHEEL)
                    .put("maxStorageValue", W2in.MAX_STORAGE_VALUE)
                    .put("maxDocumentBytes", W2in.MAX_DOCUMENT_BYTES)
                    .put("maxClipboardBytes", W2in.MAX_CLIPBOARD_BYTES)
                    .put("maxShareBytes", W2in.MAX_SHARE_BYTES)
                    .put("maxHapticMs", W2in.MAX_HAPTIC_MS),
            )
            .put(
                "client",
                JSONObject().put(
                    "requestedCapabilities",
                    hello.optJSONArray("capabilities") ?: JSONArray(),
                ),
            )
        if (displayConfig != null && W2inPermission.DISPLAY_INFO in granted) {
            body.put("display", configToJson(displayConfig!!))
        }
        return body
    }

    private fun permissionDetailsJson(): JSONArray {
        val array = JSONArray()
        for (permission in declarationOrder) {
            val request = declared[permission] ?: continue
            val item = JSONObject()
                .put("id", permission.wire)
                .put("required", request.required)
                .put("runtimeDescription", permission.runtimeDescription)
                .put("declared", true)
                .put("supported", Capabilities.supports(permission))
                .put("granted", permission in granted)
                .put("revoked", permission in revoked)
            if (request.reason.isBlank()) item.put("reason", JSONObject.NULL)
            else item.put("reason", request.reason)
            array.put(item)
        }
        return array
    }

    private fun handleInput(type: String, message: JSONObject) {
        when (type) {
            "key.down" -> {
                requirePermission(W2inPermission.INPUT_KEYBOARD)
                val code = readScanCode(message)
                val extended = message.optBoolean("extended", false)
                if (ledger.keyDown(code, extended)) {
                    if (!transport.send(InputEvent.Key(code, true, extended))) {
                        ledger.keyUp(code, extended)
                        unavailable()
                    }
                }
            }
            "key.up" -> {
                requirePermission(W2inPermission.INPUT_KEYBOARD)
                val code = readScanCode(message)
                val extended = message.optBoolean("extended", false)
                if (ledger.keyUp(code, extended)) {
                    if (!transport.send(InputEvent.Key(code, false, extended))) unavailable()
                }
            }
            "key.tap" -> {
                requirePermission(W2inPermission.INPUT_KEYBOARD)
                val code = readScanCode(message)
                val extended = message.optBoolean("extended", false)
                if (ledger.isKeyHeld(code, extended)) {
                    throw invalid("key_already_held", "key is already held")
                }
                ledger.keyDown(code, extended)
                if (!transport.send(InputEvent.Key(code, true, extended))) {
                    ledger.keyUp(code, extended)
                    unavailable()
                }
                if (ledger.keyUp(code, extended)) {
                    if (!transport.send(InputEvent.Key(code, false, extended))) unavailable()
                }
            }
            "text" -> {
                requirePermission(W2inPermission.INPUT_TEXT)
                val text = message.optString("text", "")
                if (text.isEmpty()) throw invalid("empty_text", "text is empty")
                val codePoints = text.codePoints().toArray()
                if (codePoints.size > W2in.MAX_TEXT_CODE_POINTS) {
                    throw invalid(
                        "text_too_long",
                        "text exceeds ${W2in.MAX_TEXT_CODE_POINTS} characters",
                    )
                }
                for (codePoint in codePoints) {
                    if (codePoint > 0xFFFF || codePoint < 0x20) {
                        throw invalid(
                            "text_unsupported",
                            "only printable BMP characters are supported",
                        )
                    }
                }
                for (codePoint in codePoints) {
                    if (!transport.send(InputEvent.Text(codePoint))) unavailable()
                }
            }
            "pointer.move" -> {
                requirePermission(W2inPermission.INPUT_POINTER)
                val dx = readDelta(message, "dx")
                val dy = readDelta(message, "dy")
                if (!transport.send(InputEvent.PointerMove(dx, dy))) unavailable()
            }
            "pointer.button" -> {
                requirePermission(W2inPermission.INPUT_POINTER)
                val button = readButton(message)
                val down = message.optBoolean("down", false)
                val changed = if (down) ledger.buttonDown(button) else ledger.buttonUp(button)
                if (changed) {
                    if (!transport.send(InputEvent.PointerButtonEvent(button, down))) {
                        if (down) ledger.buttonUp(button)
                        unavailable()
                    }
                }
            }
            "pointer.click" -> {
                requirePermission(W2inPermission.INPUT_POINTER)
                val button = readButton(message)
                if (ledger.isButtonHeld(button)) {
                    throw invalid("button_already_held", "button is already held")
                }
                if (!transport.send(InputEvent.PointerClick(button))) unavailable()
            }
            "wheel" -> {
                requirePermission(W2inPermission.INPUT_SCROLL)
                val dx = readWheel(message, "dx")
                val dy = readWheel(message, "dy")
                if (!transport.send(InputEvent.Wheel(dx, dy))) unavailable()
            }
            "display.touch" -> {
                requirePermission(W2inPermission.INPUT_DISPLAY_TOUCH)
                val enabled = message.optBoolean("enabled", true)
                if (!transport.send(InputEvent.DisplayTouch(enabled))) unavailable()
            }
            "session.disconnect" -> {
                requirePermission(W2inPermission.SESSION_DISCONNECT)
                releaseAll("session.disconnect")
                if (!transport.send(InputEvent.Disconnect)) {
                    listener.onLog("warn", "disconnect frame was not queued")
                }
                // stop() flushes the release + disconnect frames before closing.
                stop("session.disconnect")
            }
            "storage.get" -> handleStorageGet(message)
            "storage.set" -> handleStorageSet(message)
            "document.open" -> handleDocumentOpen(message)
            "document.save" -> handleDocumentSave(message)
            "haptic.pulse" -> handleHaptic(message)
            "clipboard.write" -> handleClipboardWrite(message)
            "share.text" -> handleShareText(message)
            else -> throw SessionException("unknown_message_type", "unknown message type: $type")
        }
    }

    private fun handleStorageGet(message: JSONObject) {
        requirePermission(W2inPermission.STORAGE_PRIVATE)
        val requestId = readRequestId(message)
        val key = readStorageKey(message)
        val value = storage.get(key)
        emit(
            "storage.value",
            JSONObject()
                .put("requestId", requestId)
                .put("key", key)
                .put("value", value ?: JSONObject.NULL),
        )
    }

    private fun handleStorageSet(message: JSONObject) {
        requirePermission(W2inPermission.STORAGE_PRIVATE)
        val requestId = readRequestId(message)
        val key = readStorageKey(message)
        val value = message.optString("value", "")
        if (value.toByteArray(StandardCharsets.UTF_8).size > W2in.MAX_STORAGE_VALUE) {
            throw invalid("storage_value_too_large", "storage value is too large", requestId)
        }
        val ok = storage.put(key, value)
        emit("storage.ack", JSONObject().put("requestId", requestId).put("ok", ok).put("key", key))
        if (!ok) throw invalid("storage_full", "storage limit reached", requestId)
    }

    private fun handleDocumentOpen(message: JSONObject) {
        requirePermission(W2inPermission.STORAGE_DOCUMENT)
        val requestId = readRequestId(message)
        if (!pendingDocuments.add(requestId)) {
            throw invalid("document_request_pending", "a document request is already pending", requestId)
        }
        val mimeTypes = readMimeTypes(message)
        if (!hostServices.openDocument(requestId, mimeTypes)) {
            pendingDocuments.remove(requestId)
            throw SessionException(
                "NOT_SUPPORTED",
                "the host cannot open a document picker",
                requestId = requestId,
                detail = "document_host_unavailable",
            )
        }
    }

    private fun handleDocumentSave(message: JSONObject) {
        requirePermission(W2inPermission.STORAGE_DOCUMENT)
        val requestId = readRequestId(message)
        val text = message.optString("text", "")
        if (text.toByteArray(StandardCharsets.UTF_8).size > W2in.MAX_DOCUMENT_BYTES) {
            throw invalid("document_too_large", "document exceeds the size limit", requestId)
        }
        val suggestedName = readSuggestedName(message)
        val mimeType = readMimeType(message, "mimeType", "application/json")
        if (!pendingDocuments.add(requestId)) {
            throw invalid("document_request_pending", "a document request is already pending", requestId)
        }
        if (!hostServices.saveDocument(requestId, suggestedName, mimeType, text)) {
            pendingDocuments.remove(requestId)
            throw SessionException(
                "NOT_SUPPORTED",
                "the host cannot save a document",
                requestId = requestId,
                detail = "document_host_unavailable",
            )
        }
    }

    private fun handleHaptic(message: JSONObject) {
        requirePermission(W2inPermission.FEEDBACK_HAPTIC)
        val wire = message.optString("effect", "")
        val effect = HapticEffect.fromWire(wire)
            ?: throw invalid("invalid_haptic_effect", "unknown haptic effect: $wire")
        if (!hostServices.haptic(effect)) {
            throw SessionException(
                "NOT_SUPPORTED",
                "haptic feedback is not available",
                detail = "haptic_unavailable",
            )
        }
    }

    private fun handleClipboardWrite(message: JSONObject) {
        requirePermission(W2inPermission.CLIPBOARD_WRITE)
        val text = readBoundedText(message, "text", W2in.MAX_CLIPBOARD_BYTES)
        if (!hostServices.writeClipboard(text)) {
            throw SessionException(
                "NOT_SUPPORTED",
                "clipboard write is not available",
                detail = "clipboard_unavailable",
            )
        }
    }

    private fun handleShareText(message: JSONObject) {
        requirePermission(W2inPermission.SYSTEM_SHARE)
        val text = readBoundedText(message, "text", W2in.MAX_SHARE_BYTES)
        val subject = message.optString("subject", "").trim().takeIf { it.isNotEmpty() }
        if (subject != null && (subject.length > 128 || subject.any { it.code < 0x20 })) {
            throw invalid("invalid_subject", "share subject is invalid")
        }
        if (!hostServices.shareText(text, subject)) {
            throw SessionException(
                "NOT_SUPPORTED",
                "system share is not available",
                detail = "share_unavailable",
            )
        }
    }

    private fun readMimeTypes(message: JSONObject): List<String> {
        val array = message.optJSONArray("mimeTypes") ?: return listOf(
            "application/json",
            "text/plain",
        )
        if (array.length() > 8) throw invalid("invalid_mime_types", "too many MIME types")
        val result = LinkedHashSet<String>()
        for (i in 0 until array.length()) {
            val value = array.optString(i, "").lowercase()
            if (!MIME_PATTERN.matches(value)) {
                throw invalid("invalid_mime_types", "invalid MIME type")
            }
            result += value
        }
        return if (result.isEmpty()) listOf("application/json", "text/plain") else result.toList()
    }

    private fun readMimeType(message: JSONObject, name: String, fallback: String): String {
        val value = message.optString(name, fallback).lowercase()
        if (!MIME_PATTERN.matches(value)) throw invalid("invalid_mime_type", "invalid MIME type")
        return value
    }

    private fun readSuggestedName(message: JSONObject): String {
        val name = message.optString("suggestedName", "w2in-document.json").trim()
        if (name.isEmpty() ||
            name.length > 128 ||
            name.any { it.code < 0x20 } ||
            name.contains('/') ||
            name.contains('\\') ||
            name.contains(':')
        ) {
            throw invalid("invalid_document_name", "invalid suggested document name")
        }
        return name
    }

    private fun readBoundedText(message: JSONObject, name: String, maxBytes: Int): String {
        val text = message.optString(name, "")
        if (text.isEmpty()) throw invalid("empty_${name}", "$name is empty")
        if (text.toByteArray(StandardCharsets.UTF_8).size > maxBytes) {
            throw invalid("${name}_too_large", "$name exceeds the size limit")
        }
        return text
    }

    private fun readScanCode(message: JSONObject): Int {
        val code = message.optInt("code", -1)
        if (code !in 0..0x7F) throw invalid("invalid_scancode", "code must be 0..127")
        return code
    }

    private fun readButton(message: JSONObject): PointerButton {
        val wire = message.optString("button", "")
        return PointerButton.fromWire(wire)
            ?: throw invalid("invalid_button", "button must be left or right")
    }

    private fun readDelta(message: JSONObject, name: String): Int {
        val value = message.optInt(name, Int.MIN_VALUE)
        if (value == Int.MIN_VALUE || kotlin.math.abs(value) > W2in.MAX_DELTA) {
            throw invalid("invalid_delta", "$name is out of range")
        }
        return value
    }

    private fun readWheel(message: JSONObject, name: String): Int {
        val value = message.optInt(name, Int.MIN_VALUE)
        if (value == Int.MIN_VALUE || kotlin.math.abs(value) > W2in.MAX_WHEEL) {
            throw invalid("invalid_wheel", "$name is out of range")
        }
        return value
    }

    private fun readRequestId(message: JSONObject): Any {
        val value = message.opt("requestId")
        if (value == null || value == JSONObject.NULL) {
            throw invalid("missing_request_id", "requestId is required")
        }
        return when (value) {
            is Int, is Long, is String -> value
            is Number -> value.toLong()
            else -> throw invalid("invalid_request_id", "requestId must be a number or string")
        }
    }

    private fun readStorageKey(message: JSONObject): String {
        val key = message.optString("key", "")
        if (!Regex("^[A-Za-z0-9._-]{1,64}$").matches(key)) {
            throw invalid("invalid_storage_key", "invalid storage key")
        }
        return key
    }

    private fun requirePermission(permission: W2inPermission) {
        val request = declared[permission]
        if (request == null) {
            notify(
                SecurityNoticeKind.UNDECLARED_CAPABILITY,
                permission,
                "blocked an operation that was not declared: ${permission.wire}",
            )
            throw SessionException(
                "PERMISSION_NOT_DECLARED",
                "permission is not declared by the package: ${permission.wire}",
                permission = permission.wire,
            )
        }
        if (!Capabilities.supports(permission)) {
            notify(
                SecurityNoticeKind.UNSUPPORTED,
                permission,
                "runtime does not support: ${permission.wire}",
            )
            throw SessionException(
                "NOT_SUPPORTED",
                "runtime does not support: ${permission.wire}",
                permission = permission.wire,
            )
        }
        if (permission in revoked) {
            notify(
                SecurityNoticeKind.REVOKED,
                permission,
                "permission was revoked: ${permission.wire}",
            )
            throw SessionException(
                "PERMISSION_REVOKED",
                "permission was revoked: ${permission.wire}",
                permission = permission.wire,
            )
        }
        if (permission !in granted) {
            notify(
                SecurityNoticeKind.DECLARED_BUT_DENIED,
                permission,
                "permission is declared but not approved: ${permission.wire}",
            )
            throw SessionException(
                "PERMISSION_DENIED",
                "permission is not granted: ${permission.wire}",
                permission = permission.wire,
            )
        }
    }

    private fun notify(kind: SecurityNoticeKind, permission: W2inPermission, message: String) {
        try {
            listener.onSecurityNotice(SecurityNotice(kind, permission.wire, message))
        } catch (_: Exception) {
            // A notification failure must never change the authorization decision.
        }
    }

    private fun unavailable() {
        throw SessionException(
            "NOT_CONNECTED",
            "input transport is not connected",
            detail = "transport_unavailable",
        )
    }

    private fun invalid(detail: String, message: String, requestId: Any? = null): SessionException =
        SessionException("INVALID_ARGUMENT", message, requestId = requestId, detail = detail)

    private fun W2inPermission.controlsInput(): Boolean = when (this) {
        W2inPermission.INPUT_KEYBOARD,
        W2inPermission.INPUT_POINTER,
        W2inPermission.INPUT_SCROLL,
        W2inPermission.INPUT_TEXT,
        W2inPermission.INPUT_DISPLAY_TOUCH,
        -> true
        else -> false
    }

    private fun consumeToken(): Boolean {
        val now = nowNanos()
        val elapsed = (now - lastRefillNanos).coerceAtLeast(0L) / 1_000_000_000.0
        lastRefillNanos = now
        tokenBucket = (tokenBucket + elapsed * W2in.MESSAGE_RATE_PER_SECOND)
            .coerceAtMost(W2in.MESSAGE_BURST.toDouble())
        if (tokenBucket < 1.0) return false
        tokenBucket -= 1.0
        return true
    }

    private fun emit(type: String, body: JSONObject) {
        val message = JSONObject()
            .put("v", W2in.PROTOCOL_VERSION)
            .put("type", type)
        val keys = body.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            message.put(key, body.get(key))
        }
        listener.toWeb(message)
    }

    private fun configToJson(config: DisplayConfig): JSONObject = JSONObject()
        .put("uiLanguage", config.uiLanguage)
        .put("keyboardLayout", config.keyboardLayout)
        .put("theme", config.theme)
        .put("cursorSpeed", config.cursorSpeed)
        .put("scrollSpeed", config.scrollSpeed)
        .put("naturalScroll", config.naturalScroll)
        .put("scrollInertia", config.scrollInertia)

    private fun viewportToJson(viewport: Viewport): JSONObject = JSONObject()
        .put("widthCss", viewport.widthCss)
        .put("heightCss", viewport.heightCss)
        .put("devicePixelRatio", viewport.devicePixelRatio)
        .put("densityDpi", viewport.densityDpi)
        .put("orientation", viewport.orientation)
        .put("displayId", viewport.displayId)
        .put(
            "insetsCss",
            JSONObject()
                .put("top", viewport.insetTopCss)
                .put("right", viewport.insetRightCss)
                .put("bottom", viewport.insetBottomCss)
                .put("left", viewport.insetLeftCss),
        )
}
