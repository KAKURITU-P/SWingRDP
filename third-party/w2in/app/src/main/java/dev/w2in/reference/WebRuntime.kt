package dev.w2in.reference

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.net.Uri
import android.view.View
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import dev.w2in.core.WebOriginPolicy
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URLDecoder

/**
 * パッケージ HTML を WebView に閉じ込めて実行する。
 *
 * セキュリティ境界:
 * - 読み込み元は https://w2in.local/ のみ。外部 URL への遷移は拒否。
 * - パッケージ外のファイルは配信しない（canonical path 検証）。
 * - ネットワーク読み込みを禁止し、CSP で connect-src を 'none' にする。
 * - JavaScript bridge は入力メッセージ 1 種類だけ。ネイティブ API は公開しない。
 */
class WebRuntime(
    private val activity: Activity,
    private val webView: WebView,
    private val bridgeHandler: (String) -> JSONObject,
    private val onLog: (level: String, message: String) -> Unit,
    private val onRendererGone: () -> Unit = {},
) {
    private var packageDirectory: File? = null
    private var packageId: String = ""
    private var packageSigner: String? = null
    private var packageInstallId: String? = null
    private var entryPath: String = ""
    private var packageHost: String = WebOriginPolicy.BASE_HOST
    private var packageOrigin: String = "https://${WebOriginPolicy.BASE_HOST}"
    private var destroyed = false
    private var pageReadyCallback: (() -> Unit)? = null

    private val sdkScript: String by lazy {
        activity.assets.open("w2in-sdk.js").use { String(it.readBytes(), Charsets.UTF_8) }
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun configure() {
        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = false
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.allowFileAccessFromFileURLs = false
        settings.allowUniversalAccessFromFileURLs = false
        settings.javaScriptCanOpenWindowsAutomatically = false
        settings.setSupportMultipleWindows(false)
        settings.setGeolocationEnabled(false)
        settings.saveFormData = false
        settings.savePassword = false
        settings.cacheMode = WebSettings.LOAD_NO_CACHE
        settings.setBlockNetworkLoads(true)
        settings.mediaPlaybackRequiresUserGesture = true
        settings.textZoom = 100
        settings.builtInZoomControls = false
        settings.displayZoomControls = false
        // Older WebView versions may ignore some of the above; navigation and CSP are the
        // enforcing layers, so no package content is allowed to reach the network.

        CookieManager.getInstance().setAcceptCookie(false)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, false)

        webView.setBackgroundColor(0xFF101418.toInt())
        webView.overScrollMode = View.OVER_SCROLL_NEVER
        webView.isVerticalScrollBarEnabled = false
        webView.isFocusableInTouchMode = true
        webView.requestFocus(View.FOCUS_DOWN)
        webView.addJavascriptInterface(Bridge(), "W2INNative")
        webView.webViewClient = RuntimeClient()
        webView.webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(
                view: WebView,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: android.os.Message,
            ): Boolean = false

            // Package-controlled native dialogs could impersonate trusted runtime UI.
            // Packages must use HTML <dialog> or CSS popups inside their own viewport.
            override fun onJsAlert(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                onLog("warn", "blocked JS alert; use an HTML dialog")
                result?.cancel()
                return true
            }

            override fun onJsConfirm(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                onLog("warn", "blocked JS confirm; use an HTML dialog")
                result?.cancel()
                return true
            }

            override fun onJsPrompt(
                view: WebView?,
                url: String?,
                message: String?,
                defaultValue: String?,
                result: JsPromptResult?,
            ): Boolean {
                onLog("warn", "blocked JS prompt; use an HTML dialog")
                result?.cancel()
                return true
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?,
            ): Boolean {
                onLog("warn", "blocked file chooser")
                filePathCallback?.onReceiveValue(null)
                return true
            }

            override fun onPermissionRequest(request: PermissionRequest?) {
                onLog("warn", "denied WebView permission request")
                request?.deny()
            }

            override fun onGeolocationPermissionsShowPrompt(
                origin: String?,
                callback: GeolocationPermissions.Callback?,
            ) {
                callback?.invoke(origin, false, false)
            }

            override fun onConsoleMessage(message: android.webkit.ConsoleMessage): Boolean {
                onLog("console", "${message.message()} (${message.lineNumber()})")
                return true
            }
        }
        if (BuildConfig.DEBUG) {
            WebView.setWebContentsDebuggingEnabled(true)
        }
    }

    fun load(installed: PackageStore.Installed, onPageReady: () -> Unit) {
        packageDirectory = installed.directory
        packageId = installed.identity.id
        packageSigner = installed.identity.signerKeySha256
        packageInstallId = installed.installId
        entryPath = installed.manifest.entry
        pageReadyCallback = onPageReady
        // A distinct origin per (package id, signer key / unsigned install id)
        // isolates localStorage, IndexedDB, and any other origin-scoped state.
        packageHost = WebOriginPolicy.packageHost(packageId, packageSigner, packageInstallId)
        packageOrigin = WebOriginPolicy.origin(packageId, packageSigner, packageInstallId)
        val url = "$packageOrigin/$entryPath"
        onLog("info", "loading $url")
        webView.loadUrl(url)
    }

    fun sendToWeb(json: String) {
        if (destroyed) return
        activity.runOnUiThread {
            if (destroyed) return@runOnUiThread
            val quoted = JSONObject.quote(json)
            webView.evaluateJavascript(
                "window.W2IN && window.W2IN._native($quoted)",
                null,
            )
        }
    }

    fun evaluate(script: String) {
        if (destroyed) return
        activity.runOnUiThread {
            if (!destroyed) webView.evaluateJavascript(script, null)
        }
    }

    /** Reload 時に WebView を破棄せず、古いページと bridge だけを切り離す。 */
    fun stopPage() {
        if (destroyed) return
        destroyed = true
        try {
            webView.removeJavascriptInterface("W2INNative")
            webView.stopLoading()
            webView.loadUrl("about:blank")
            webView.clearHistory()
            webView.clearFormData()
        } catch (_: Exception) {
        }
    }

    fun destroy() {
        if (destroyed) return
        destroyed = true
        try {
            webView.removeJavascriptInterface("W2INNative")
            webView.stopLoading()
            webView.loadUrl("about:blank")
            webView.clearHistory()
            webView.clearCache(true)
            webView.destroy()
        } catch (_: Exception) {
        }
    }

    private inner class Bridge {
        @JavascriptInterface
        fun post(message: String): String {
            if (destroyed) {
                return JSONObject()
                    .put("ok", false)
                    .put(
                        "error",
                        JSONObject().put("code", "STALE_SESSION")
                            .put("message", "this page is no longer active"),
                    )
                    .toString()
            }
            return try {
                bridgeHandler(message).toString()
            } catch (e: Exception) {
                JSONObject()
                    .put("ok", false)
                    .put(
                        "error",
                        JSONObject()
                            .put("code", "bridge_error")
                            .put("message", e.javaClass.simpleName),
                    )
                    .toString()
            }
        }

        @JavascriptInterface
        fun log(message: String) {
            if (destroyed) return
            val safe = message.take(500)
            onLog("web", safe)
        }
    }

    private inner class RuntimeClient : WebViewClient() {
        override fun shouldInterceptRequest(
            view: WebView,
            request: WebResourceRequest,
        ): WebResourceResponse? {
            val url = request.url ?: return blocked("bad request")
            if (!WebOriginPolicy.isAllowedRequest(
                    packageId,
                    packageSigner,
                    packageInstallId,
                    url.scheme,
                    url.host,
                )
            ) {
                onLog("warn", "blocked request: ${url.scheme}://${url.host}")
                return blocked("external network is disabled")
            }

            val decoded = try {
                URLDecoder.decode(url.encodedPath ?: "/", "UTF-8")
            } catch (_: Exception) {
                return blocked("bad path")
            }

            if (decoded == WebOriginPolicy.SDK_PATH) {
                return response(
                    "application/javascript",
                    sdkScript.toByteArray(Charsets.UTF_8),
                    csp = false,
                )
            }

            val dir = packageDirectory ?: return blocked("no package")
            val relative = when {
                decoded == "/" || decoded.isEmpty() -> entryPath
                else -> decoded.removePrefix("/")
            }
            if (relative.isEmpty() ||
                relative.contains('\\') ||
                relative.split('/').any { it.isEmpty() || it == ".." || it == "." }
            ) {
                return blocked("unsafe path")
            }
            // Runtime metadata and legacy metadata locations are never web-visible.
            if (WebOriginPolicy.isReservedPath(relative)) {
                return notFound()
            }

            val packageRoot = dir.canonicalFile
            val file = File(packageRoot, relative).canonicalFile
            if (!file.path.startsWith(packageRoot.path + File.separator) || !file.isFile) {
                return notFound()
            }

            return try {
                response(mimeOf(file.name), file.readBytes(), csp = file.name.endsWith(".html"))
            } catch (_: Exception) {
                notFound()
            }
        }

        override fun shouldOverrideUrlLoading(
            view: WebView,
            request: WebResourceRequest,
        ): Boolean {
            val url: Uri = request.url
            if (url.scheme == "https" && url.host == packageHost) return false
            onLog("warn", "blocked navigation: ${url.scheme}://${url.host}")
            return true
        }

        override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
            onRendererGone()
            onLog("error", "WebView renderer gone (crashed=${detail?.didCrash()})")
            return true // keep the runtime process and the separate RDP session alive
        }

        override fun onPageFinished(view: WebView, url: String) {
            if (destroyed) return
            view.evaluateJavascript("(typeof window.W2IN !== 'undefined')") { present ->
                if (present != "true") {
                    view.evaluateJavascript(sdkScript, null)
                }
                pageReadyCallback?.invoke()
            }
        }
    }

    private fun response(
        mime: String,
        bytes: ByteArray,
        csp: Boolean,
    ): WebResourceResponse {
        val headers = LinkedHashMap<String, String>()
        headers["Cache-Control"] = "no-store"
        headers["X-Content-Type-Options"] = "nosniff"
        if (csp) {
            headers["Content-Security-Policy"] =
                "default-src 'self'; " +
                "script-src 'self' 'unsafe-inline'; " +
                "style-src 'self' 'unsafe-inline'; " +
                "img-src 'self' data:; " +
                "font-src 'self' data:; " +
                "connect-src 'none'; " +
                "media-src 'none'; " +
                "object-src 'none'; " +
                "frame-src 'none'; " +
                "worker-src 'none'; " +
                "child-src 'none'; " +
                "manifest-src 'none'; " +
                "prefetch-src 'none'; " +
                "base-uri 'none'; " +
                "form-action 'none'"
        }
        val body = if (csp && mime == "text/html") injectRestrictions(bytes) else bytes
        return WebResourceResponse(mime, "UTF-8", ByteArrayInputStream(body)).apply {
            setResponseHeaders(headers)
        }
    }

    /**
     * Runs before package scripts. It removes capabilities that 0.1 does not
     * expose even though WebView may implement them (clipboard, location,
     * camera/microphone). The WebChromeClient denies the native side as well.
     */
    private fun injectRestrictions(htmlBytes: ByteArray): ByteArray {
        val html = String(htmlBytes, Charsets.UTF_8)
        fun afterTag(name: String): Int {
            val match = Regex("<$name\\b", RegexOption.IGNORE_CASE).find(html) ?: return -1
            val end = html.indexOf('>', match.range.last)
            return if (end >= 0) end + 1 else -1
        }
        val insertAt = afterTag("head").takeIf { it >= 0 }
            ?: afterTag("html").takeIf { it >= 0 }
            ?: 0
        return (html.substring(0, insertAt) + RESTRICTION_SHIM + html.substring(insertAt))
            .toByteArray(Charsets.UTF_8)
    }

    private fun blocked(reason: String): WebResourceResponse {
        onLog("warn", "blocked: $reason")
        return WebResourceResponse(
            "text/plain",
            "UTF-8",
            403,
            "Blocked",
            mapOf("Cache-Control" to "no-store"),
            ByteArrayInputStream(reason.toByteArray(Charsets.UTF_8)),
        )
    }

    private fun notFound(): WebResourceResponse = WebResourceResponse(
        "text/plain",
        "UTF-8",
        404,
        "Not Found",
        mapOf("Cache-Control" to "no-store"),
        ByteArrayInputStream(ByteArray(0)),
    )

    private fun mimeOf(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "html", "htm" -> "text/html"
        "js", "mjs" -> "application/javascript"
        "css" -> "text/css"
        "json" -> "application/json"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "gif" -> "image/gif"
        "svg" -> "image/svg+xml"
        "webp" -> "image/webp"
        "woff" -> "font/woff"
        "woff2" -> "font/woff2"
        "ttf" -> "font/ttf"
        "ico" -> "image/x-icon"
        "txt" -> "text/plain"
        else -> "application/octet-stream"
    }

    companion object {
        const val HOST = WebOriginPolicy.BASE_HOST

        private val RESTRICTION_SHIM = """
            <script>(function(){
              'use strict';
              function hide(target, name) {
                try {
                  Object.defineProperty(target, name, {
                    configurable: false,
                    enumerable: false,
                    get: function () { return undefined; }
                  });
                } catch (_) {}
              }
              hide(Navigator.prototype, 'clipboard');
              hide(Navigator.prototype, 'geolocation');
              hide(Navigator.prototype, 'mediaDevices');
              hide(Navigator.prototype, 'getUserMedia');
              hide(Navigator.prototype, 'webkitGetUserMedia');
              hide(Navigator.prototype, 'serviceWorker');
              hide(window, 'RTCPeerConnection');
              hide(window, 'webkitRTCPeerConnection');
              hide(window, 'RTCDataChannel');
              hide(window, 'Worker');
              hide(window, 'SharedWorker');
              try {
                var original = Document.prototype.execCommand;
                Object.defineProperty(Document.prototype, 'execCommand', {
                  configurable: false,
                  writable: false,
                  value: function (command) {
                    if (/^(copy|cut|paste)$/i.test(String(command))) return false;
                    return original.apply(this, arguments);
                  }
                });
              } catch (_) {}
            })();</script>
        """.trimIndent()
    }
}
