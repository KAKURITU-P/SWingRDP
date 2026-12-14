// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.w2in

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import dev.w2in.core.PackageReader
import dev.w2in.core.SecurityNotice
import dev.w2in.core.TransportState
import dev.w2in.core.Viewport
import dev.w2in.core.W2in
import dev.w2in.core.W2inSession
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * SWingRDP の Input ペイン内で W2IN パッケージを選択・承認・実行する。
 *
 * - WebView と W2IN Session は Input ペインの実寸で動く。RDP の解像度とは独立。
 * - 入出力は InternalInputTransport 経由で InputDispatcher に接続する。
 * - Input の切替・画面離脱・破棄では押下を解放し、RDP セッションは終了しない。
 */
internal class W2inInputView(
    private val activity: Activity,
    private val openTransport: (InternalInputTransport.Ownership) -> InternalInputTransport,
) : LinearLayout(activity) {
    private val store = W2inPackageStore(activity)
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    private lateinit var title: TextView
    private lateinit var status: TextView
    private lateinit var empty: TextView
    private lateinit var content: FrameLayout

    private var webView: WebView? = null
    private var webRuntime: W2inWebRuntime? = null
    private var session: W2inSession? = null
    private var transport: InternalInputTransport? = null
    private var running: W2inPackageStore.Installed? = null
    private var generation = 0L
    private var suspended = false
    private var pendingOpen: Any? = null
    private var pendingSave: Pair<Any, String>? = null

    var onClose: (() -> Unit)? = null

    init {
        orientation = VERTICAL
        setBackgroundColor(0xff101418.toInt())
        buildUi()
    }

    private fun buildUi() {
        val header = LinearLayout(activity).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(activity.dp(4), activity.dp(2), activity.dp(4), activity.dp(2))
        }
        title = TextView(activity).apply {
            textSize = 12f
            setTextColor(0xffd6e2ea.toInt())
            setPadding(activity.dp(4), 0, activity.dp(4), 0)
        }
        status = TextView(activity).apply {
            textSize = 10f
            setTextColor(0xff8fa3b0.toInt())
            maxLines = 2
        }
        val import = action("取込") { startImport() }
        val list = action("一覧") { showPackages() }
        val close = action("閉じる") { onClose?.invoke() }
        header.addView(LinearLayout(activity).apply {
            orientation = VERTICAL
            addView(title)
            addView(status)
        }, LayoutParams(0, -2, 1f))
        for (item in listOf(import, list, close)) {
            header.addView(item, LayoutParams(activity.dp(48), -2).apply { marginStart = activity.dp(2) })
        }
        addView(header)

        content = FrameLayout(activity)
        empty = TextView(activity).apply {
            text = "取り込んだ W2IN Input はありません。\n「取込」から .w2in ファイルを選択してください。"
            gravity = Gravity.CENTER
            setTextColor(0xff8fa3b0.toInt())
            textSize = 12f
            setPadding(activity.dp(12), activity.dp(12), activity.dp(12), activity.dp(12))
        }
        content.addView(empty, FrameLayout.LayoutParams(-1, -1))
        addView(content, LayoutParams(-1, 0, 1f))
        updateTitle()
    }

    private fun action(label: String, run: () -> Unit): TextView = TextView(activity).apply {
        text = label
        textSize = 11f
        gravity = Gravity.CENTER
        minHeight = activity.dp(38)
        setTextColor(0xffd6e2ea.toInt())
        setBackgroundColor(0xff1d2a33.toInt())
        setOnClickListener { run() }
    }

    fun show() {
        visibility = View.VISIBLE
        webView?.onResume()
        val current = session
        if (current != null && suspended) {
            // Resume the same package state; only input ownership was released.
            suspended = false
            current.setForeground(true)
            current.reconnect()
        } else {
            val active = store.active()
            if (active != null && session == null) approveAndRun(active)
        }
        updateTitle()
    }

    /**
     * Hides the pane without destroying the package. Input ownership is released so
     * the built-in trackpad or Legacy TCP can be used, and the WebView is paused.
     */
    fun hide() {
        if (visibility == View.GONE) return
        val current = session
        if (current != null) {
            webView?.onPause()
            current.setForeground(false)
            current.disconnectTransport("input pane hidden")
            suspended = true
        }
        visibility = View.GONE
    }

    fun onResume() {
        if (suspended) return
        webView?.onResume()
        session?.setForeground(true)
    }

    fun onPause() {
        session?.setForeground(false)
        webView?.onPause()
    }

    fun onDestroy() {
        stopSession()
    }

    private fun updateTitle() {
        val active = running ?: store.active()
        title.text = if (active == null) "W2IN Input"
        else "${active.identity.name} ${active.identity.version}"
        if (session == null) status.text = if (active == null) "" else "停止中"
    }

    // ---- package management ----

    private fun startImport() {
        // `.w2in` has no registered MIME type; the content is validated on import.
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
        try {
            activity.startActivityForResult(intent, REQUEST_IMPORT)
        } catch (_: Exception) {
            toast("ファイル選択を開けません")
        }
    }

    private fun importPackage(uri: Uri) {
        val bytes = try {
            readBounded(uri, W2in.MAX_PACKAGE_BYTES.toLong())
        } catch (error: Exception) {
            alert("取り込めません", error.message ?: "ファイルを読み取れません")
            return
        }
        val preview = try {
            PackageReader.read(bytes)
        } catch (error: Exception) {
            alert("取り込めません", "W2IN パッケージとして検証できません: ${error.message}")
            return
        }
        val previous = store.activeOrLatest(preview.manifest.id)
        val downgrade = previous != null &&
            W2inPackageStore.compareVersions(preview.manifest.version, previous.manifest.version) < 0
        fun doInstall() {
            val result = try {
                store.install(bytes, "document:${uri}")
            } catch (error: Exception) {
                alert("取り込めません", error.message ?: "展開に失敗しました")
                return
            }
            val installed = result.installed
            val warning = when (result.change) {
                W2inPackageStore.Change.SIGNER_CHANGED -> "署名鍵が変わりました。権限と保存データは引き継がれません。"
                W2inPackageStore.Change.UNSIGNED_TO_SIGNED -> "未署名から署名付きになりました。権限は再承認が必要です。"
                W2inPackageStore.Change.SIGNED_TO_UNSIGNED -> "署名付きから未署名になりました。権限は再承認が必要です。"
                W2inPackageStore.Change.DOWNGRADE -> "古いバージョンへ戻しました。"
                else -> null
            }
            if (warning != null) alert("確認", warning)
            updateTitle()
            approveAndRun(installed)
        }
        if (downgrade) {
            AlertDialog.Builder(activity)
                .setTitle("ダウングレード")
                .setMessage(
                    "${preview.manifest.name} ${preview.manifest.version} は現在の " +
                        "${previous?.manifest?.version} より古い版です。保存データを維持したまま戻しますか？",
                )
                .setPositiveButton("戻す") { _, _ -> doInstall() }
                .setNegativeButton("取消", null)
                .show()
        } else {
            doInstall()
        }
    }

    private fun showPackages() {
        val packages = store.latestPerId()
        if (packages.isEmpty()) {
            toast("取り込んだ Input はありません")
            return
        }
        val labels = packages.map {
            val active = store.active()?.directory == it.directory
            (if (active) "● " else "") + it.identity.name + " " + it.identity.version +
                (if (it.identity.signatureVerified) "（署名済み）" else "（未署名）")
        }.toTypedArray()
        AlertDialog.Builder(activity)
            .setTitle("W2IN Input")
            .setItems(labels) { _, index -> showPackage(packages[index]) }
            .setNegativeButton("閉じる", null)
            .show()
    }

    private fun showPackage(installed: W2inPackageStore.Installed) {
        val permissions = installed.manifest.permissionRequests
        val approved = installed.approved
        val details = buildString {
            append("ID: ").append(installed.identity.id).append('\n')
            append("版: ").append(installed.identity.version).append('\n')
            append("発行元: ").append(installed.identity.publisherName ?: "未指定").append('\n')
            append("署名: ").append(
                if (installed.identity.signatureVerified) "検証済み ${installed.identity.signerKeyId ?: ""}"
                else if (installed.signature.present) "未検証" else "なし",
            ).append('\n')
            append("保存データ: ").append(if (store.hasStorage(installed)) "あり" else "なし").append('\n')
            if (permissions.isNotEmpty()) {
                append("権限:\n")
                for (request in permissions) {
                    append(if (request.permission in approved) "  ✓ " else "  - ")
                    append(request.permission.wire)
                    append(if (request.required) "（必須）" else "（任意）")
                    if (request.reason.isNotEmpty()) append(": ").append(request.reason)
                    append('\n')
                }
            }
        }
        AlertDialog.Builder(activity)
            .setTitle(installed.identity.name)
            .setMessage(details)
            .setPositiveButton("実行") { _, _ -> approveAndRun(installed) }
            .setNeutralButton("削除") { _, _ -> confirmDelete(installed) }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun confirmDelete(installed: W2inPackageStore.Installed) {
        AlertDialog.Builder(activity)
            .setTitle("Input を削除")
            .setMessage(installed.identity.name + " " + installed.identity.version + " を削除します。保存データは保持できます。")
            .setPositiveButton("Input のみ") { _, _ ->
                if (running?.directory == installed.directory) stopSession()
                store.delete(installed, deleteStorage = false)
                updateTitle()
            }
            .setNeutralButton("データも削除") { _, _ ->
                if (running?.directory == installed.directory) stopSession()
                store.delete(installed, deleteStorage = true)
                updateTitle()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun approveAndRun(installed: W2inPackageStore.Installed) {
        val pending = installed.pendingPermissions()
        if (pending.isEmpty()) {
            run(installed)
            return
        }
        val requests = installed.manifest.permissionRequests.filter { it.permission in pending }
        val message = buildString {
            append(installed.identity.name).append(" は次の権限を要求しています。\n\n")
            for (request in requests) {
                append(if (request.required) "必須: " else "任意: ")
                append(request.permission.runtimeDescription)
                if (request.reason.isNotEmpty()) append("\n  ").append(request.reason)
                append('\n')
            }
            if (installed.identity.signerKeySha256 == null) {
                append("\nこのパッケージは未署名です。提供元を確認してください。")
            }
        }
        AlertDialog.Builder(activity)
            .setTitle("Input の権限")
            .setMessage(message)
            .setPositiveButton("すべて許可") { _, _ ->
                store.approve(installed, pending.toSet())
                store.reload(installed)?.let { run(it) }
            }
            .setNeutralButton("必須のみ") { _, _ ->
                store.approve(installed, requests.filter { it.required }.map { it.permission }.toSet())
                store.reload(installed)?.let { run(it) }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    // ---- runtime ----

    private fun run(installed: W2inPackageStore.Installed) {
        stopSession()
        generation++
        val frame = generation
        suspended = false
        running = installed
        store.select(installed)
        updateTitle()

        val view = WebView(activity)
        webView = view
        content.addView(view, FrameLayout.LayoutParams(-1, -1))
        empty.visibility = View.GONE

        val transport = openTransport(InternalInputTransport.Ownership.TAKE_OVER)
        this.transport = transport
        val runtime = W2inWebRuntime(
            activity,
            view,
            { message -> bridge(message) },
            { level, message -> Log.println(if (level == "error") Log.ERROR else Log.INFO, "SWingRdpW2in", message) },
            { onRendererGone(frame) },
        )
        webRuntime = runtime
        runtime.configure()

        val created = W2inSession(
            identity = installed.identity,
            declaredPermissions = installed.manifest.permissionRequests,
            approvedPermissions = installed.approved,
            transport = transport,
            storage = W2inPackageStorage(
                activity,
                installed.identity.id,
                installed.identity.signerKeySha256,
                installed.installId,
            ),
            hostServices = W2inHostServices(activity, documents),
            listener = object : W2inSession.Listener {
                override fun toWeb(message: JSONObject) {
                    webRuntime?.sendToWeb(message.toString())
                }

                override fun onTransportState(state: TransportState, detail: String?) {
                    main.post {
                        if (frame != generation) return@post
                        status.text = "入力: " + state.name.lowercase() + (detail?.let { " · $it" } ?: "")
                    }
                }

                override fun onLog(level: String, message: String) {
                    Log.println(if (level == "error") Log.ERROR else Log.INFO, "SWingRdpW2in", message)
                }

                override fun onSecurityNotice(notice: SecurityNotice) {
                    Log.w("SWingRdpW2in", notice.message)
                }
            },
            initialViewport = viewport(view),
        )
        session = created
        view.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (frame == generation) created.setViewport(viewport(view))
        }
        runtime.load(installed) {
            if (frame != generation) return@load
            created.setViewport(viewport(view))
            created.setForeground(true)
        }
        created.start()
    }

    private fun bridge(message: String): JSONObject =
        session?.handleWebMessage(message)
            ?: JSONObject().put("ok", false)
                .put("error", JSONObject().put("code", "NOT_ACTIVE").put("message", "session is not running"))

    private fun onRendererGone(frame: Long) {
        main.post {
            if (frame != generation) return@post
            stopSession()
            empty.text = "WebView のプロセスが終了しました。Input を再実行してください。"
            empty.visibility = View.VISIBLE
        }
    }

    private fun stopSession() {
        generation++
        suspended = false
        val current = session
        session = null
        running = null
        current?.setForeground(false)
        current?.stop("input pane closed")
        transport?.stop()
        transport = null
        webView?.let { content.removeView(it) }
        webRuntime?.destroy()
        webRuntime = null
        webView = null
        pendingOpen = null
        pendingSave = null
        empty.text = "取り込んだ W2IN Input はありません。\n「取込」から .w2in ファイルを選択してください。"
        empty.visibility = View.VISIBLE
        updateTitle()
    }

    private fun viewport(view: WebView): Viewport {
        val metrics = resources.displayMetrics
        val density = metrics.density.coerceAtLeast(0.1f)
        val width = (view.width / density).toInt().coerceAtLeast(1)
        val height = (view.height / density).toInt().coerceAtLeast(1)
        val orientation = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
            "landscape" else "portrait"
        return Viewport(
            widthCss = width,
            heightCss = height,
            devicePixelRatio = density.toDouble(),
            densityDpi = metrics.densityDpi,
            orientation = orientation,
            displayId = view.display?.displayId ?: 0,
            insetBottomCss = imeInsetCss(view, density),
        )
    }

    /**
     * The pane is already laid out inside the system-bar insets, so only the IME can
     * cover it. Compute the overlap between the IME and this view in CSS pixels.
     */
    private fun imeInsetCss(view: WebView, density: Float): Double {
        val insets = view.rootWindowInsets ?: return 0.0
        val ime = insets.getInsets(WindowInsets.Type.ime())
        if (ime.bottom == 0) return 0.0
        val location = IntArray(2)
        view.getLocationInWindow(location)
        val windowHeight = view.rootView.height
        val viewBottom = location[1] + view.height
        val overlapped = (ime.bottom - (windowHeight - viewBottom)).coerceAtLeast(0)
        return (overlapped / density).toDouble().coerceAtMost((view.height / density).toDouble())
    }

    // ---- document / activity results ----

    private val documents = object : W2inHostServices.DocumentDelegate {
        override fun openDocument(requestId: Any, mimeTypes: List<String>): Boolean {
            if (pendingOpen != null) return false
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*")
                .putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes.toTypedArray())
            return try {
                pendingOpen = requestId
                activity.startActivityForResult(intent, REQUEST_OPEN)
                true
            } catch (_: Exception) {
                pendingOpen = null
                false
            }
        }

        override fun saveDocument(
            requestId: Any,
            suggestedName: String,
            mimeType: String,
            text: String,
        ): Boolean {
            if (pendingSave != null) return false
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType(mimeType)
                .putExtra(Intent.EXTRA_TITLE, suggestedName)
            return try {
                pendingSave = requestId to text
                activity.startActivityForResult(intent, REQUEST_SAVE)
                true
            } catch (_: Exception) {
                pendingSave = null
                false
            }
        }
    }

    /** Returns true when this view consumed the result. */
    fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?): Boolean {
        when (requestCode) {
            REQUEST_IMPORT -> {
                val uri = data?.data
                if (resultCode == Activity.RESULT_OK && uri != null) importPackage(uri)
                return true
            }
            REQUEST_OPEN -> {
                val requestId = pendingOpen ?: return false
                pendingOpen = null
                val uri = data?.data
                if (resultCode != Activity.RESULT_OK || uri == null) {
                    session?.deliverDocumentResult(requestId, "open", ok = false, cancelled = true)
                    return true
                }
                try {
                    val text = String(readBounded(uri, W2in.MAX_DOCUMENT_BYTES.toLong()), Charsets.UTF_8)
                    session?.deliverDocumentResult(
                        requestId,
                        "open",
                        ok = true,
                        name = displayName(uri),
                        mimeType = activity.contentResolver.getType(uri),
                        text = text,
                        size = text.toByteArray(Charsets.UTF_8).size,
                    )
                } catch (error: Exception) {
                    session?.deliverDocumentResult(
                        requestId,
                        "open",
                        ok = false,
                        error = error.message ?: "read failed",
                    )
                }
                return true
            }
            REQUEST_SAVE -> {
                val pending = pendingSave ?: return false
                pendingSave = null
                val uri = data?.data
                if (resultCode != Activity.RESULT_OK || uri == null) {
                    session?.deliverDocumentResult(pending.first, "save", ok = false, cancelled = true)
                    return true
                }
                try {
                    val bytes = pending.second.toByteArray(Charsets.UTF_8)
                    activity.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                        ?: throw IOException("output is unavailable")
                    session?.deliverDocumentResult(
                        pending.first,
                        "save",
                        ok = true,
                        name = displayName(uri),
                        mimeType = activity.contentResolver.getType(uri),
                        size = bytes.size,
                    )
                } catch (error: Exception) {
                    session?.deliverDocumentResult(
                        pending.first,
                        "save",
                        ok = false,
                        error = error.message ?: "write failed",
                    )
                }
                return true
            }
        }
        return false
    }

    // ---- helpers ----

    private fun readBounded(uri: Uri, limit: Long): ByteArray {
        val input = activity.contentResolver.openInputStream(uri) ?: throw IOException("unreadable")
        return input.use {
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0L
            while (true) {
                val read = it.read(buffer)
                if (read < 0) break
                total += read
                if (total > limit) throw IOException("ファイルが大きすぎます")
                output.write(buffer, 0, read)
            }
            output.toByteArray()
        }
    }

    private fun displayName(uri: Uri): String? = try {
        activity.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
    } catch (_: Exception) {
        null
    }

    private fun alert(title: String, message: String) {
        AlertDialog.Builder(activity).setTitle(title).setMessage(message)
            .setPositiveButton(android.R.string.ok, null).show()
    }

    private fun toast(message: String) {
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
    }

    private fun android.content.Context.dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val REQUEST_IMPORT = 4091
        private const val REQUEST_OPEN = 4092
        private const val REQUEST_SAVE = 4093
    }
}
