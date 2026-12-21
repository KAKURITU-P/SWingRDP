// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.w2in

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import android.view.View
import android.webkit.WebView
import android.widget.LinearLayout
import androidx.core.view.WindowInsetsCompat
import dev.swingrdp.app.R
import dev.swingrdp.w2in.extensions.SWingDisplayExtension
import dev.swingrdp.w2in.extensions.SWingExtensionApprovalPreferences
import dev.swingrdp.w2in.extensions.SWingExtensionApprovals
import dev.swingrdp.w2in.extensions.SWingExtensionEvidence
import dev.swingrdp.w2in.extensions.SWingExtensionManifest
import dev.swingrdp.w2in.extensions.SWingExtensionSession
import dev.w2in.core.SecurityNotice
import dev.w2in.core.TransportState
import dev.w2in.core.Viewport
import dev.w2in.core.W2in
import dev.w2in.core.W2inSession
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * Runs one W2IN package inside the Input pane.
 *
 * There is no persistent runtime bar: the shared Input menu owns selection and
 * management. This view only hosts the restricted WebView, the W2IN session and
 * the internal input transport. Input switching suspends the page instead of
 * destroying it.
 */
internal class W2inInputView(
    private val activity: Activity,
    private val openTransport: (InternalInputTransport.Ownership) -> InternalInputTransport,
    private val displayExtension: SWingDisplayExtension,
    private val openInputMenu: () -> Boolean,
) : LinearLayout(activity) {
    private var webView: WebView? = null
    private var webRuntime: W2inWebRuntime? = null
    private var session: W2inSession? = null
    @Volatile
    private var extensionSession: SWingExtensionSession? = null
    private var transport: InternalInputTransport? = null
    private var running: W2inPackageStore.Installed? = null
    @Volatile
    private var generation = 0L
    private var suspended = false
    private var pendingOpen: Any? = null
    private var pendingSave: Pair<Any, String>? = null

    /** Reports a package that just became the running Input. */
    var onPackageStarted: ((W2inPackageStore.Installed) -> Unit)? = null
    /** Reports that the extension session for the running package is ready. */
    var onExtensionReady: (() -> Unit)? = null
    /** Reports that the running WebView/session was stopped. */
    var onSessionStopped: (() -> Unit)? = null

    init {
        orientation = VERTICAL
    }

    /** Runs or resumes exactly this package. A different package replaces the session. */
    fun activate(installed: W2inPackageStore.Installed) {
        visibility = View.VISIBLE
        webView?.onResume()
        val current = session
        if (current != null && running?.directory == installed.directory) {
            if (suspended) {
                suspended = false
                current.setForeground(true)
                current.reconnect()
            }
        } else {
            approveAndRun(installed)
        }
    }

    /**
     * Releases input ownership and pauses the page without destroying it. The same
     * package can be resumed later without regenerating the WebView.
     */
    fun suspendInput() {
        val current = session
        extensionSession?.invalidatePending()
        if (current != null && !suspended) {
            webView?.onPause()
            current.setForeground(false)
            current.disconnectTransport("input menu")
            suspended = true
        }
    }

    private var overlayBackground = false

    fun setOverlayBackground(enabled: Boolean) {
        overlayBackground = enabled
        webView?.setBackgroundColor(if (enabled) android.graphics.Color.TRANSPARENT else 0xFF101418.toInt())
    }

    fun currentPackage(): W2inPackageStore.Installed? = running

    /** Releases any held key/button without destroying the WebView. */
    fun releaseHeldInput() {
        val current = session ?: return
        current.setForeground(false)
        if (!suspended) current.setForeground(true)
    }

    fun declaresExtensionPermission(permission: String): Boolean =
        extensionSession?.declaresPermission(permission) == true

    fun hasApprovedExtensionPermission(permission: String): Boolean =
        extensionSession?.isPermissionApproved(permission) == true

    fun onResume() {
        extensionSession?.invalidatePending()
        if (suspended) return
        webView?.onResume()
        session?.setForeground(true)
    }

    fun onPause() {
        extensionSession?.invalidatePending()
        session?.setForeground(false)
        webView?.onPause()
    }

    fun onDestroy() = stopSession()

    /** Returns true when this view consumed the activity result. */
    fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?): Boolean {
        when (requestCode) {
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
                        requestId, "open", ok = true, name = displayName(uri),
                        mimeType = activity.contentResolver.getType(uri), text = text,
                        size = text.toByteArray(Charsets.UTF_8).size,
                    )
                } catch (error: Exception) {
                    session?.deliverDocumentResult(requestId, "open", ok = false, error = error.message ?: "read failed")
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
                        pending.first, "save", ok = true, name = displayName(uri),
                        mimeType = activity.contentResolver.getType(uri), size = bytes.size,
                    )
                } catch (error: Exception) {
                    session?.deliverDocumentResult(pending.first, "save", ok = false, error = error.message ?: "write failed")
                }
                return true
            }
        }
        return false
    }

    private fun approveAndRun(installed: W2inPackageStore.Installed) {
        val approvals = W2inApprovals(activity)
        val pending = approvals.pending(installed)
        if (pending.isEmpty()) {
            run(installed)
            return
        }
        val requests = installed.manifest.permissionRequests.filter { it.permission in pending }
        val message = buildString {
            append(activity.getString(R.string.ux_input_permission_message, installed.identity.name)).append("\n\n")
            for (request in requests) {
                append(activity.getString(
                    if (request.required) R.string.ux_input_permission_required
                    else R.string.ux_input_permission_optional,
                ))
                append(request.permission.runtimeDescription)
                if (request.reason.isNotEmpty()) append("\n  ").append(request.reason)
                append('\n')
            }
            if (installed.identity.signerKeySha256 == null) {
                append("\n").append(activity.getString(R.string.ux_input_permission_unsigned))
            }
        }
        AlertDialog.Builder(activity)
            .setTitle(R.string.ux_input_permission_title)
            .setMessage(message)
            .setPositiveButton(R.string.ux_allow_all) { _, _ ->
                approvals.approve(installed, pending.toSet())
                run(installed)
            }
            .setNeutralButton(R.string.ux_required_only) { _, _ ->
                approvals.approve(installed, requests.filter { it.required }.map { it.permission }.toSet())
                run(installed)
            }
            .setNegativeButton(R.string.ux_cancel, null)
            .show()
    }

    private fun run(installed: W2inPackageStore.Installed) {
        stopSession()
        generation++
        val frame = generation
        suspended = false
        running = installed
        onPackageStarted?.invoke(installed)
        val extensionEvidence = SWingExtensionEvidence.verify(installed)
        val extensionDeclaration = if (extensionEvidence.valid) {
            try {
                SWingExtensionManifest.read(installed.directory)
            } catch (error: Exception) {
                Log.w("SWingRdpW2in", "extension declaration rejected: ${error.javaClass.simpleName}")
                null
            }
        } else {
            Log.i("SWingRdpW2in", "extension disabled: ${extensionEvidence.reason}")
            null
        }
        val extensionApprovals = SWingExtensionApprovals(
            SWingExtensionApprovalPreferences.from(activity),
        )

        val view = WebView(activity)
        webView = view
        addView(view, LayoutParams(-1, -1))

        val transport = openTransport(InternalInputTransport.Ownership.TAKE_OVER)
        this.transport = transport
        var boundExtension: SWingExtensionSession? = null
        val runtime = W2inWebRuntime(
            activity,
            view,
            { message -> bridge(message) },
            { message -> boundExtension?.handle(message) ?: extensionUnavailable() },
            { level, message ->
                Log.println(if (level == "error") Log.ERROR else Log.INFO, "SWingRdpW2in", message)
            },
            { onRendererGone(frame) },
        )
        webRuntime = runtime
        runtime.configure()
        if (overlayBackground) setOverlayBackground(true)

        val created = W2inSession(
            identity = installed.identity,
            declaredPermissions = installed.manifest.permissionRequests,
            approvedPermissions = W2inApprovals(activity).approved(installed),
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
                    Log.i("SWingRdpW2in", "transport ${state.name} ${detail ?: ""}")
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
        val extension = extensionDeclaration?.let { declaration ->
            SWingExtensionSession(
                installed = installed,
                declaration = declaration,
                approvals = extensionApprovals,
                display = displayExtension,
                generation = frame,
                currentGeneration = { generation },
                standardSessionActive = {
                    created.isActive() && created.isWebReady() &&
                        displayExtension.extensionDisplayAvailable()
                },
                runOnUiThread = { activity.runOnUiThread(it) },
                openInputMenu = openInputMenu,
                sendEvent = { json -> webRuntime?.sendExtensionEvent(json) },
                nowMs = { android.os.SystemClock.uptimeMillis() },
            )
        }
        extensionSession = extension
        boundExtension = extension
        onExtensionReady?.invoke()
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

    private fun extensionUnavailable(): String = JSONObject().put("ok", false)
        .put(
            "error",
            JSONObject().put("code", "NOT_SUPPORTED")
                .put("message", "SWingRDP extensions are not available for this Input"),
        )
        .toString()

    private fun onRendererGone(frame: Long) {
        post {
            if (frame != generation) return@post
            stopSession()
        }
    }

    private fun stopSession() {
        val hadSession = session != null || webView != null || extensionSession != null
        generation++
        suspended = false
        extensionSession?.close()
        extensionSession = null
        val current = session
        session = null
        running = null
        current?.setForeground(false)
        current?.stop("input stopped")
        transport?.stop()
        transport = null
        webView?.let { removeView(it) }
        webRuntime?.destroy()
        webRuntime = null
        webView = null
        pendingOpen = null
        pendingSave = null
        if (hadSession) onSessionStopped?.invoke()
    }

    private fun viewport(view: WebView): Viewport {
        val metrics = resources.displayMetrics
        val density = metrics.density.coerceAtLeast(0.1f)
        val orientation = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
            "landscape" else "portrait"
        return Viewport(
            widthCss = (view.width / density).toInt().coerceAtLeast(1),
            heightCss = (view.height / density).toInt().coerceAtLeast(1),
            devicePixelRatio = density.toDouble(),
            densityDpi = metrics.densityDpi,
            orientation = orientation,
            displayId = view.display?.displayId ?: 0,
            insetBottomCss = imeInsetCss(view, density),
        )
    }

    /**
     * The pane is already inside the system-bar insets, so only the IME can cover
     * it. Compute the overlap between the IME and this view in CSS pixels.
     */
    private fun imeInsetCss(view: WebView, density: Float): Double {
        val raw = view.rootWindowInsets ?: return 0.0
        val insets = WindowInsetsCompat.toWindowInsetsCompat(raw, view)
        val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
        if (ime.bottom == 0) return 0.0
        val location = IntArray(2)
        view.getLocationInWindow(location)
        val windowHeight = view.rootView.height
        val viewBottom = location[1] + view.height
        val overlapped = (ime.bottom - (windowHeight - viewBottom)).coerceAtLeast(0)
        return (overlapped / density).toDouble().coerceAtMost((view.height / density).toDouble())
    }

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
                if (total > limit) throw IOException(activity.getString(R.string.ux_file_too_large))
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

    private companion object {
        const val REQUEST_OPEN = 4092
        const val REQUEST_SAVE = 4093
    }
}
