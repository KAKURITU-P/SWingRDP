package dev.w2in.core

/**
 * W2IN 0.1 (Beta) の固定値。
 *
 * 数値・文字列は仕様書 docs/04-protocol.md と一致させること。
 */
object W2in {
    const val SPEC_VERSION = "0.1"
    const val PROTOCOL_VERSION = 1

    const val MAX_PACKAGE_BYTES = 8 * 1024 * 1024
    const val MAX_UNCOMPRESSED_BYTES = 32 * 1024 * 1024
    const val MAX_ENTRY_BYTES = 8 * 1024 * 1024
    const val MAX_ENTRIES = 512
    const val MAX_MANIFEST_BYTES = 64 * 1024
    const val MAX_WEB_MESSAGE_BYTES = 16 * 1024
    const val MAX_TEXT_CODE_POINTS = 64
    const val MAX_HELD_KEYS = 16
    const val MAX_DELTA = 2048
    const val MAX_WHEEL = 1200
    const val MAX_STORAGE_KEY = 64
    const val MAX_STORAGE_VALUE = 64 * 1024
    const val MAX_STORAGE_TOTAL = 256 * 1024
    const val MAX_DOCUMENT_BYTES = 256 * 1024
    const val MAX_CLIPBOARD_BYTES = 8 * 1024
    const val MAX_SHARE_BYTES = 16 * 1024
    const val MAX_HAPTIC_MS = 60
    const val MESSAGE_RATE_PER_SECOND = 400
    const val MESSAGE_BURST = 200
}

/** Abstract haptic effects. A host maps them to its own vibration API. */
enum class HapticEffect(val wire: String) {
    TICK("tick"),
    TAP("tap"),
    LONG_PRESS("long-press"),
    CONFIRM("confirm"),
    REJECT("reject"),
    ;

    companion object {
        fun fromWire(value: String): HapticEffect? = values().firstOrNull { it.wire == value }
    }
}

/**
 * Host-side operations that cannot be implemented inside runtime-core.
 * All methods return false when the host cannot perform the operation.
 */
interface HostServices {
    fun openDocument(requestId: Any, mimeTypes: List<String>): Boolean = false
    fun saveDocument(
        requestId: Any,
        suggestedName: String,
        mimeType: String,
        text: String,
    ): Boolean = false
    fun haptic(effect: HapticEffect): Boolean = false
    fun writeClipboard(text: String): Boolean = false
    fun shareText(text: String, subject: String?): Boolean = false

    companion object {
        val NONE: HostServices = object : HostServices {}
    }
}

/**
 * パッケージが要求できる権限。未知の名前はインストール時に拒否する。
 *
 * `core` は W2IN 仕様の共通権限、`core == false` はホストアダプタ固有の
 * 拡張権限である。拡張権限も同じ「宣言 ∩ 承認 ∩ 実装」の規則に従う。
 */
enum class W2inPermission(
    val wire: String,
    val core: Boolean,
    val runtimeDescription: String,
) {
    INPUT_KEYBOARD(
        "input.keyboard",
        true,
        "Generate keyboard key press and release events.",
    ),
    INPUT_POINTER(
        "input.pointer",
        true,
        "Move the pointer and press or release mouse buttons.",
    ),
    INPUT_SCROLL(
        "input.scroll",
        true,
        "Send mouse wheel or scroll events.",
    ),
    INPUT_TEXT(
        "input.text",
        true,
        "Send printable text as Unicode code points.",
    ),
    STORAGE_PRIVATE(
        "storage.private",
        true,
        "Read and write storage private to this package.",
    ),
    DISPLAY_INFO(
        "display.info",
        true,
        "Read host display configuration such as layout, theme, and speed.",
    ),
    STORAGE_DOCUMENT(
        "storage.document",
        true,
        "Read or save a document the user explicitly chooses through the host.",
    ),
    FEEDBACK_HAPTIC(
        "feedback.haptic",
        true,
        "Request short haptic feedback for a user action.",
    ),
    CLIPBOARD_WRITE(
        "clipboard.write",
        true,
        "Write text to the system clipboard after an explicit user action.",
    ),
    SYSTEM_SHARE(
        "system.share",
        true,
        "Ask the host to show its standard share UI for user-visible text.",
    ),
    INPUT_DISPLAY_TOUCH(
        "input.display-touch",
        false,
        "Enable or disable the host display's touch input mode.",
    ),
    SESSION_DISCONNECT(
        "session.disconnect",
        false,
        "Release held input and disconnect the input transport.",
    ),
    ;

    companion object {
        val all: List<W2inPermission> = values().toList()
        val core: List<W2inPermission> = all.filter { it.core }
        fun fromWire(value: String): W2inPermission? = all.firstOrNull { it.wire == value }
    }
}

/** Runtime が実装している能力。権限とは別に、機能の有無を発見するために使う。 */
object Capabilities {
    const val INPUT_KEYBOARD = "input.keyboard"
    const val INPUT_POINTER = "input.pointer"
    const val INPUT_SCROLL = "input.scroll"
    const val INPUT_TEXT = "input.text"
    const val STORAGE_PRIVATE = "storage.private"
    const val DISPLAY_INFO = "display.info"
    const val STORAGE_DOCUMENT = "storage.document"
    const val FEEDBACK_HAPTIC = "feedback.haptic"
    const val CLIPBOARD_WRITE = "clipboard.write"
    const val SYSTEM_SHARE = "system.share"
    const val INPUT_DISPLAY_TOUCH = "input.display-touch"
    const val SESSION_DISCONNECT = "session.disconnect"
    const val TEXT_UNICODE = "text.unicode"
    const val TRANSPORT_LEGACY_TCP = "transport.legacy-tcp-v1"

    val native: List<String> = listOf(
        INPUT_KEYBOARD,
        INPUT_POINTER,
        INPUT_SCROLL,
        INPUT_TEXT,
        STORAGE_PRIVATE,
        DISPLAY_INFO,
        STORAGE_DOCUMENT,
        FEEDBACK_HAPTIC,
        CLIPBOARD_WRITE,
        SYSTEM_SHARE,
        INPUT_DISPLAY_TOUCH,
        SESSION_DISCONNECT,
        TEXT_UNICODE,
    )

    fun supports(permission: W2inPermission): Boolean = permission.wire in native

    fun wireOf(permission: W2inPermission): String = permission.wire
}

/** ポインタボタン。W2IN 0.1 では left/right のみ。 */
enum class PointerButton(val wire: String) {
    LEFT("left"),
    RIGHT("right"),
    ;

    companion object {
        fun fromWire(value: String): PointerButton? = values().firstOrNull { it.wire == value }
    }
}

/** Viewport 情報。CSS px と端末密度を分離して渡す。 */
data class Viewport(
    val widthCss: Int,
    val heightCss: Int,
    val devicePixelRatio: Double,
    val densityDpi: Int,
    val orientation: String,
    val displayId: Int,
    val insetTopCss: Double = 0.0,
    val insetRightCss: Double = 0.0,
    val insetBottomCss: Double = 0.0,
    val insetLeftCss: Double = 0.0,
) {
    init {
        require(widthCss > 0 && heightCss > 0)
        require(devicePixelRatio > 0.0)
    }
}

/** 表示側（WingRDP Display）から届く設定。 */
data class DisplayConfig(
    val uiLanguage: String = "",
    val keyboardLayout: String = "",
    val theme: String = "",
    val cursorSpeed: Double = 1.0,
    val scrollSpeed: Double = 1.0,
    val naturalScroll: Boolean = false,
    val scrollInertia: Boolean = false,
) {
    companion object {
        fun fromJson(json: org.json.JSONObject): DisplayConfig = DisplayConfig(
            uiLanguage = json.optString("uiLanguage", ""),
            keyboardLayout = json.optString("keyboardLayout", ""),
            theme = json.optString("theme", ""),
            cursorSpeed = json.optDouble("cursorSpeed", 1.0).coerceIn(0.5, 3.0),
            scrollSpeed = json.optDouble("scrollSpeed", 1.0).coerceIn(0.5, 3.0),
            naturalScroll = json.optBoolean("naturalScroll", false),
            scrollInertia = json.optBoolean("scrollInertia", false),
        )
    }
}

/** トランスポート非依存の入力イベント。 */
sealed class InputEvent {
    /**
     * Windows Set-1 スキャンコード。modifiers は付けない。
     * 同時押しは修飾キーも明示的な down/up イベントとして送る。
     */
    data class Key(
        val scancode: Int,
        val down: Boolean,
        val extended: Boolean = false,
    ) : InputEvent()

    /** BMP の Unicode コードポイント。 */
    data class Text(val codePoint: Int) : InputEvent()

    data class PointerMove(val dx: Int, val dy: Int) : InputEvent()
    data class PointerButtonEvent(val button: PointerButton, val down: Boolean) : InputEvent()
    data class PointerClick(val button: PointerButton) : InputEvent()
    data class Wheel(val dx: Int, val dy: Int) : InputEvent()
    data class DisplayTouch(val enabled: Boolean) : InputEvent()
    data object Disconnect : InputEvent()
}

enum class TransportState { DISCONNECTED, CONNECTING, CONNECTED }

/** Android Runtime と TCP Adapter の境界。 */
interface InputTransport {
    val kind: String
    val state: TransportState

    fun start(listener: Listener)
    fun stop()

    /** 再接続待ちのバックオフを中断して今すぐ試す。既定では何もしない。 */
    fun retryNow() {}

    /** false は「接続されていないため送れなかった」を意味する。 */
    fun send(event: InputEvent): Boolean

    /**
     * 送信待ちのイベントが実際に書き込まれるまで待つ。
     * 切断前に release を確実に届けるために使う。既定では何もしない。
     */
    fun flush(timeoutMs: Long): Boolean = true

    interface Listener {
        fun onState(state: TransportState, detail: String?)
        fun onConfig(config: DisplayConfig)
    }
}

/** パッケージごとの永続ストレージ。 */
interface PackageStorage {
    fun get(key: String): String?
    fun put(key: String, value: String): Boolean
    fun remove(key: String)
    fun snapshot(): Map<String, String>
}
