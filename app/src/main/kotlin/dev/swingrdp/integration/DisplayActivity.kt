/*
 * Connection form, profile actions, and view styling adapt WingRDP MainActivity.kt
 * and ProfileStore.kt (KAKURITU-P/WingRDP, f2656aa0c01b873eceffe755f3270c03134f9019).
 * SPDX-License-Identifier: Apache-2.0
 */
package dev.swingrdp.integration

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Rect
import android.graphics.Typeface
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.swingrdp.app.R
import dev.swingrdp.w2in.extensions.SWingDisplayExtension
import dev.swingrdp.w2in.extensions.SWingDisplayState
import dev.swingrdp.w2in.extensions.SWingOverlayDecision
import dev.swingrdp.w2in.extensions.SWingOverlayInsetsCss
import dev.swingrdp.w2in.extensions.SWingOverlayState
import dev.swingrdp.w2in.extensions.SWingRectPx
import java.util.function.Consumer
import kotlin.math.roundToInt

class DisplayActivity : Activity(), SurfaceHolder.Callback, SWingDisplayExtension {
    private val rdp = HostRuntime.rdp
    private val uiPrefs by lazy { getSharedPreferences("interface", MODE_PRIVATE) }
    private val trustStore by lazy { CertificateTrustStore.from(this) }
    private val inputStartup = InputStartup()
    private val backGate = DoubleBackGate(800)
    private var imeVisible = false
    private val zoomController = DisplayZoomController()
    private lateinit var zoomGesture: DisplayZoomGesture
    private var pendingZoomState: ZoomState? = null
    private var zoomApplyPending = false
    private var inputZoomFocus: ZoomPoint? = null
    @Volatile
    private var displayTargetGeneration = 0L
    @Volatile
    private var extensionDisplayReady = false
    private var lastRdpActive = false
    @Volatile
    private var extensionSnapshot = SWingDisplayState(
        scale = 1f, minScale = 1f, maxScale = 5f, atDefault = true,
        visibleLeft = 0f, visibleTop = 0f, visibleWidth = 1f, visibleHeight = 1f,
    )
    @Volatile
    private var overlaySnapshot = SWingOverlayState(
        revision = 0L, mode = "split", active = false, userEnabled = false,
        hostAvailable = false, reason = "not-enabled", hostWidth = 0, hostHeight = 0,
        display = SWingRectPx(0, 0, 0, 0), input = SWingRectPx(0, 0, 0, 0),
        video = SWingRectPx(0, 0, 0, 0), density = 1f, orientation = "portrait",
        hinge = false,
    )
    private var overlayRevision = 0L
    private var overlaySignature = ""
    private var lastOverlayApplied = false
    private var overlayPreferred: LandscapeOverlay.Insets? = null
    private val overlayListeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()
    private var profiles = mutableListOf<ProfileStore.Profile>()
    private var profileStoreAvailable = true
    private var showingProfiles = false
    private var hidePanel = false
    private var resumed = false
    private var ratio = 47
    private var certificateDialog: AlertDialog? = null
    private lateinit var root: LinearLayout
    private lateinit var profilePage: ConnectionPage
    private lateinit var workspace: WorkspacePanes
    private lateinit var foldObserver: FoldWindowObserver
    private var expandedViewport = false
    private lateinit var input: InputPane
    private lateinit var inputHost: InputHostView
    private lateinit var inputArea: LinearLayout
    private lateinit var inputStatus: TextView
    private lateinit var display: FrameLayout
    private lateinit var screen: SurfaceView
    private lateinit var cursor: CursorOverlay
    private var lastPointer: RdpController.Pointer? = null
    private var lastPointerX = Int.MIN_VALUE
    private var lastPointerY = Int.MIN_VALUE
    private val cursorFollow = CursorFollowState()
    private val cursorObserver = Consumer<RdpController.Pointer?> { pointer ->
        lastPointer = pointer
        cursor.show(pointer)
        if (pointer != null) {
            val moved = pointer.x() != lastPointerX || pointer.y() != lastPointerY
            lastPointerX = pointer.x()
            lastPointerY = pointer.y()
            if (moved && cursorFollow.onCursorMoved()) followCursor(pointer)
        }
    }
    private lateinit var status: TextView
    private lateinit var homeHeader: View
    private lateinit var returnSession: View
    private var appliedLanguage = ""
    private var appliedTheme = ""
    private var tutorialShownThisSession = false
    private val observer = Consumer<String> { message -> renderState(message) }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(DisplayUi.wrap(newBase))
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        appliedLanguage = DisplayUi.language(this)
        appliedTheme = DisplayUi.theme(this)
        expandedViewport = resources.configuration.screenWidthDp >= 600
        ratio = readSplitRatio()
        showingProfiles = state?.getBoolean("profiles") ?: false
        hidePanel = state?.getBoolean("fullDisplay") ?: false
        tutorialShownThisSession = state?.getBoolean("tutorialShown") ?: false
        pendingZoomState = state?.takeIf { it.containsKey("zoomScale") }?.let {
            ZoomState(
                it.getFloat("zoomScale"),
                it.getFloat("zoomLeft"),
                it.getFloat("zoomTop"),
            )
        }
        try { profiles = ProfileStore.load(this) }
        catch (_: Exception) { profileStoreAvailable = false }
        if (profileStoreAvailable && !CertificateTrustStore.profilePinMigrationDone(this)) {
            val migrated = CertificateTrustMigration.migrate(trustStore, profiles)
            if (migrated.complete) CertificateTrustStore.markProfilePinMigrationDone(this)
            android.util.Log.i(
                "SWingRdpCertificate",
                "preset pin migration imported=${migrated.imported} present=${migrated.alreadyPresent} " +
                    "ambiguous=${migrated.ambiguousEndpoints} conflicting=${migrated.conflictingEndpoints} " +
                    "failed=${migrated.failed}",
            )
        }

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            setBackgroundColor(getColor(R.color.app_bg))
            ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
                val edge = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
                )
                view.setPadding(edge.left, edge.top, edge.right, edge.bottom)
                val ime = insets.isVisible(WindowInsetsCompat.Type.ime())
                if (ime != imeVisible) {
                    imeVisible = ime
                    backGate.reset()
                }
                insets
            }
        }
        // WingRDP's title block: 20sp strong text, 48dp side padding.
        homeHeader = title(getString(R.string.ux_app_name)).apply {
            setPadding(horizontalMargin(), dp(16), horizontalMargin(), dp(8))
        }
        root.addView(homeHeader)
        status = label("", 14f, R.color.success).apply {
            setPadding(horizontalMargin(), 0, horizontalMargin(), dp(8))
            setTextIsSelectable(true)
        }
        root.addView(status)
        returnSession = action(getString(R.string.ux_return_session), primary = true) { showWorkspace() }
        root.addView(returnSession, LinearLayout.LayoutParams(-1, -2).apply {
            setMargins(horizontalMargin(), 0, horizontalMargin(), dp(8))
        })

        profilePage = ConnectionPage(
            this, ::connect, ::saveProfiles,
            { startActivity(Intent(this, InputManagerActivity::class.java)) },
            ::openSettings,
        )
        profilePage.load(profiles, profileStoreAvailable, state?.getBundle("connectionForm"))
        root.addView(profilePage, LinearLayout.LayoutParams(-1, 0, 1f))

        workspace = WorkspacePanes(this).apply {
            clipChildren = false
            placement = WorkspacePanes.Placement.entries.firstOrNull { it.name == uiPrefs.getString("inputPlacement", null) }
                ?: WorkspacePanes.Placement.AUTO
        }
        foldObserver = FoldWindowObserver(this) { folding -> workspace.folding = folding }
        display = FrameLayout(this).apply {
            clipChildren = false
            setBackgroundColor(0xff0d141b.toInt())
        }
        screen = SurfaceView(this).apply {
            if (android.os.Build.VERSION.SDK_INT >= 34) setSurfaceLifecycle(SurfaceView.SURFACE_LIFECYCLE_FOLLOWS_ATTACHMENT)
        }
        screen.holder.addCallback(this)
        display.addView(screen, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        cursor = CursorOverlay(this)
        cursor.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        display.addView(cursor, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        zoomGesture = DisplayZoomGesture(this, object : DisplayZoomGesture.Listener {
            override fun onTransform(
                factor: Float,
                focusX: Float,
                focusY: Float,
                previousFocusX: Float,
                previousFocusY: Float,
            ) {
                cursorFollow.beginManual()
                zoomController.transformBy(
                    factor, focusX, focusY, previousFocusX, previousFocusY,
                )
                scheduleZoomApply()
            }

            override fun onReset() = resetZoom()

            override fun onGestureEnd() {
                cursorFollow.endManual()
                zoomController.finish()
                scheduleZoomApply()
            }
        })
        // Fixed Display coordinate space: gestures work from the image margins
        // too, and do not shift when the Surface is panned or scaled.
        val zoomOverlay = View(this).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setOnTouchListener { _, event ->
                if (input.displayTouchEnabled) false else zoomGesture.onTouchEvent(event)
            }
        }
        display.addView(zoomOverlay, FrameLayout.LayoutParams(-1, -1))
        screen.setOnTouchListener { view, event ->
            input.desktopTouch(event, view.width, view.height, rdp.desktopWidth(), rdp.desktopHeight())
        }
        screen.setOnHoverListener { view, event ->
            input.desktopTouch(event, view.width, view.height, rdp.desktopWidth(), rdp.desktopHeight())
        }
        display.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> fitDisplay() }
        screen.setOnGenericMotionListener { view, event ->
            input.desktopTouch(event, view.width, view.height, rdp.desktopWidth(), rdp.desktopHeight())
        }
        workspace.addView(display)
        inputHost = InputHostView(
            this,
            openTransport = { ownership ->
                HostRuntime.openW2inInput(ownership) { enabled -> input.setDisplayTouch(enabled) }
            },
            displayExtension = this,
            actions = object : InputHostView.Actions {
                override fun toggleFullscreen() {
                    hidePanel = !hidePanel
                    applySplit()
                    rdp.observe(observer)
                }

                override fun reconnect() = reconnectRdp()
                override fun disconnect() = stopRdp()
                override fun toggleImmersive() = this@DisplayActivity.toggleImmersive()
                override fun resetZoom() = this@DisplayActivity.resetZoom()
                override fun tutorialShown() {
                    tutorialShownThisSession = true
                }
                override fun showConnectionScreen() {
                    showingProfiles = true
                    rdp.observe(observer)
                }

                override fun showSettings() = openSettings()
                override fun addInput() = startActivity(InputManagerActivity.intent(this@DisplayActivity, import = true))
                override fun manageInputs() = startActivity(InputManagerActivity.intent(this@DisplayActivity))
            },
        )
        inputHost.onOverlayRequested = { requested ->
            workspace.overlayRequested = requested
            workspace.requestLayout()
            root.post { updateOverlaySnapshot() }
        }
        inputHost.restoreOverlay(state?.getString("overlayPackageHash"))
        inputHost.onMenuVisibilityChanged = { shown ->
            backGate.reset()
            updateGestureExclusion()
            if (!shown) maybeShowTutorial(rdp.isActive && !showingProfiles)
        }
        input = inputHost.pad
        input.onDisplayTouchChanged = { enabled ->
            if (enabled) {
                zoomGesture.cancel()
                zoomController.finish()
                cursorFollow.endManual()
                scheduleZoomApply()
            }
        }
        input.onLocalZoom = { factor -> zoomFromInput(factor) }
        input.onLocalZoomEnd = {
            inputZoomFocus = null
            cursorFollow.endManual()
            zoomController.finish()
            scheduleZoomApply()
        }
        inputArea = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(inputHost, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        workspace.addView(inputArea)
        root.addView(workspace, LinearLayout.LayoutParams(-1, 0, 1f))
        inputStatus = label("", 12f, R.color.text_muted).apply { visibility = View.GONE }
        root.addView(inputStatus)
        workspace.addOnLayoutChangeListener { _, left, _, right, _, _, _, _, _ ->
            val width = right - left
            val expanded = width >= dp(600)
            if (width > 0 && expanded != expandedViewport) {
                expandedViewport = expanded
                ratio = readSplitRatio()
                workspace.post { applySplit() }
            }
            updateGestureExclusion()
            updateOverlaySnapshot()
        }
        inputArea.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            updateGestureExclusion()
        }
        applySplit()
        setContentView(root)
        root.post { updateGestureExclusion() }
        rdp.observe(observer)
        rdp.observePointer(cursorObserver)
        HostRuntime.legacy.setConnectionObserver { runOnUiThread { renderInputStatus() } }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("overlayPackageHash", inputHost.overlayPackageHash)
        outState.putBoolean("profiles", showingProfiles)
        outState.putBoolean("fullDisplay", hidePanel)
        outState.putBoolean("tutorialShown", tutorialShownThisSession)
        val zoom = zoomController.state()
        outState.putFloat("zoomScale", zoom.scale)
        outState.putFloat("zoomLeft", zoom.left)
        outState.putFloat("zoomTop", zoom.top)
        outState.putBundle("connectionForm", profilePage.state())
        super.onSaveInstanceState(outState)
    }

    private fun renderState(message: String) {
        // Any session/status transition invalidates a pending two-press Back.
        backGate.reset()
        val live = rdp.isActive
        if (!live && ::inputHost.isInitialized) inputHost.clearOverlay()
        val currentlyActive = live && rdp.isConnected
        if (lastRdpActive && !currentlyActive) displayTargetGeneration++
        lastRdpActive = currentlyActive
        val session = live && !showingProfiles
        val text: String
        val color: Int
        when {
            message == "Connected" -> {
                text = getString(R.string.ux_status_connected)
                color = R.color.success
            }
            message == "Disconnected" -> {
                text = if (profileStoreAvailable) getString(R.string.ux_status_ready)
                else getString(R.string.ux_profiles_unreadable)
                color = if (profileStoreAvailable) R.color.text_muted else R.color.error
            }
            message.startsWith("Disconnected:") -> {
                text = getString(R.string.ux_status_disconnected)
                color = R.color.text_muted
            }
            message.startsWith("Connecting") -> {
                text = getString(R.string.ux_status_connecting)
                color = R.color.text_muted
            }
            message.startsWith("Disconnecting") -> {
                text = getString(R.string.ux_status_disconnecting)
                color = R.color.text_muted
            }
            "certificate rejected:" in message -> {
                text = getString(
                    R.string.ux_status_certificate_rejected,
                    message.substringAfter("certificate rejected:").trim(),
                )
                color = R.color.error
            }
            "TLS negotiation failed" in message -> {
                text = getString(R.string.ux_status_tls_failed)
                color = R.color.error
            }
            "connection or login failed" in message -> {
                text = getString(R.string.ux_status_connect_failed, message.substringAfterLast("failed "))
                color = R.color.error
            }
            "cancelled" in message || message.endsWith(": disconnected") -> {
                text = getString(R.string.ux_status_disconnected)
                color = R.color.text_muted
            }
            message.startsWith("Enter connection") -> {
                text = getString(R.string.ux_status_choose_profile)
                color = R.color.text_muted
            }
            message.startsWith("FreeRDP is unavailable") -> {
                text = getString(R.string.ux_status_engine_unavailable)
                color = R.color.error
            }
            else -> {
                text = message
                color = R.color.text_muted
            }
        }
        status.text = text
        status.setTextColor(getColor(color))
        homeHeader.visibility = if (session) View.GONE else View.VISIBLE
        returnSession.visibility = if (live && showingProfiles) View.VISIBLE else View.GONE
        status.visibility = if (status.text.isEmpty() || (session && rdp.isConnected)) View.GONE else View.VISIBLE
        applyImmersive(session)
        profilePage.visibility = if (session) View.GONE else View.VISIBLE
        val workspaceVisibility = if (session) View.VISIBLE else View.GONE
        if (workspace.visibility != workspaceVisibility) {
            workspace.visibility = workspaceVisibility
            if (workspaceVisibility == View.VISIBLE) inputStartup.request() else inputHost.suspendAll()
            updateSurface()
        }
        input.connected(rdp.isConnected)
        renderInputStatus()
        fitDisplay()
        if (!session) {
            input.release()
            cursorFollow.reset()
            inputZoomFocus = null
            if (!zoomController.isDefault) {
                zoomController.reset()
                scheduleZoomApply()
            }
        }
        updateGestureExclusion()
        rdp.takeCertificateToSave()?.let { approved ->
            val saved = CertificateTrust.record(
                trustStore, approved.host(), approved.port(), approved.fingerprint(),
                approved.subject(), approved.issuer(),
            )
            android.widget.Toast.makeText(
                this,
                if (saved) R.string.ux_certificate_trust_saved else R.string.ux_certificate_save_failed,
                android.widget.Toast.LENGTH_LONG,
            ).show()
        }
        val review = rdp.certificateReview()
        if (review != null && certificateDialog == null) showCertificateReview(review)
        if (session) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        maybeShowTutorial(session)
        refreshExtensionDisplayReady()
    }

    private fun applyImmersive(session: Boolean) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        val night = (resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        controller.isAppearanceLightStatusBars = !night
        controller.isAppearanceLightNavigationBars = !night
        if (session && (hidePanel || uiPrefs.getBoolean("immersiveSession", false))) {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun maybeShowTutorial(session: Boolean) {
        if (!session || !resumed || tutorialShownThisSession || !rdp.isConnected) return
        if (hidePanel || !::workspace.isInitialized || !workspace.isShown) return
        if (certificateDialog != null) return
        if (::inputHost.isInitialized && inputHost.isMenuShown) return
        if (!W2inTutorial.shouldAutoShow(this)) return
        // One automatic display per RDP session, including across Activity recreation.
        tutorialShownThisSession = true
        root.post {
            if (!isFinishing && !isDestroyed) W2inTutorial.show(this, allowSuppress = true)
        }
    }

    private fun toggleImmersive() {
        val next = !uiPrefs.getBoolean("immersiveSession", false)
        uiPrefs.edit().putBoolean("immersiveSession", next).apply()
        val session = rdp.isActive && !showingProfiles
        applyImmersive(session)
        android.widget.Toast.makeText(
            this,
            if (session && (hidePanel || next)) R.string.ux_immersive_on else R.string.ux_immersive_off,
            android.widget.Toast.LENGTH_SHORT,
        ).show()
    }

    private fun backPressTwice() = uiPrefs.getInt("backPressMode", 0) == 1

    /**
     * Requests gesture exclusion only for screen edges covered by the Input
     * pane. Android caps it at 200dp per edge and may ignore it entirely.
     */
    private fun updateGestureExclusion() {
        if (!::root.isInitialized || !::workspace.isInitialized || !::inputArea.isInitialized) {
            return
        }
        val menuShown = ::inputHost.isInitialized && inputHost.isMenuShown
        val hasBounds = inputArea.width > 0 && inputArea.height > 0 && root.width > 0
        val active = InputGestureExclusion.shouldApply(
            resumed = resumed,
            enabled = uiPrefs.getBoolean("gestureExclusion", false),
            rdpActive = rdp.isActive,
            workspaceVisible = workspace.visibility == View.VISIBLE,
            inputPaneVisible = !hidePanel,
            inputMenuShown = menuShown,
            hasBounds = hasBounds,
        )
        if (!active) {
            root.setSystemGestureExclusionRects(emptyList())
            return
        }
        val inputLocation = IntArray(2)
        val rootLocation = IntArray(2)
        inputArea.getLocationInWindow(inputLocation)
        root.getLocationInWindow(rootLocation)
        val left = inputLocation[0] - rootLocation[0]
        val top = inputLocation[1] - rootLocation[1]
        val bands = InputGestureExclusion.bands(
            left, top, left + inputArea.width, top + inputArea.height,
            root.width, dp(4), dp(32), dp(InputGestureExclusion.MAX_EDGE_LENGTH_DP),
        )
        root.setSystemGestureExclusionRects(
            bands.map { Rect(it.left, it.top, it.right, it.bottom) },
        )
    }

    /** Returns true when the Back event was handled by the session UI. */
    private fun handleBack(): Boolean {
        if (imeVisible) {
            WindowCompat.getInsetsController(window, window.decorView)
                .hide(WindowInsetsCompat.Type.ime())
            backGate.reset()
            return true
        }
        if (workspace.visibility != View.VISIBLE) {
            backGate.reset()
            return false
        }
        if (hidePanel) {
            backGate.reset()
            showFullscreenMenu()
            return true
        }
        if (!::inputHost.isInitialized) return false
        if (inputHost.isMenuShown) {
            inputHost.onBack()
            backGate.reset()
            return true
        }
        if (!backPressTwice()) {
            backGate.reset()
            return inputHost.onBack()
        }
        if (backGate.press(android.os.SystemClock.uptimeMillis())) {
            inputHost.openMenu()
        } else {
            android.widget.Toast.makeText(
                this, R.string.ux_back_again, android.widget.Toast.LENGTH_SHORT,
            ).show()
        }
        return true
    }

    private fun certificateText(
        value: String,
        selectable: Boolean = false,
        top: Int = 0,
        colorRes: Int = R.color.text_primary,
        size: Float = 14f,
        monospace: Boolean = false,
    ): TextView = TextView(this).apply {
        text = value
        textSize = size
        if (monospace) typeface = Typeface.MONOSPACE
        setTextColor(getColor(colorRes))
        setPadding(0, dp(top), 0, 0)
        if (selectable) setTextIsSelectable(true)
    }

    private fun showCertificateReview(review: CertificateRejection) {
        backGate.reset()
        val previous = CertificateTrust.snapshot(trustStore).entryFor(review.host, review.port)
        val changed = review.changedFrom(previous?.fingerprint) || review.requiresChangeWarning
        val reasons = certificateReasonLabels(review)
        val offered = review.normalizedFingerprint.ifEmpty {
            getString(R.string.ux_certificate_unknown)
        }
        val details = buildString {
            append(getString(R.string.ux_certificate_subject, review.subject.ifEmpty { getString(R.string.ux_certificate_unknown) }))
            append('\n')
            append(getString(R.string.ux_certificate_issuer, review.issuer.ifEmpty { getString(R.string.ux_certificate_unknown) }))
            append("\n\n")
            append(getString(R.string.ux_certificate_valid_from, review.notBefore.ifEmpty { getString(R.string.ux_certificate_unknown) }))
            append('\n')
            append(getString(R.string.ux_certificate_valid_until, review.notAfter.ifEmpty { getString(R.string.ux_certificate_unknown) }))
            if (reasons.isNotEmpty()) {
                append("\n\n")
                append(getString(R.string.ux_certificate_reasons_label)).append('\n')
                reasons.forEach { append("• ").append(it).append('\n') }
            }
            if (!changed && previous != null) {
                append('\n')
                append(getString(R.string.ux_certificate_matches_saved)).append('\n')
            }
        }
        val comparison = if (review.canTrust) {
            editText(R.string.ux_certificate_compare_hint).apply {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
                setSingleLine(false)
                minLines = 2
                maxLines = 4
            }
        } else {
            null
        }
        val matchStatus = if (review.canTrust) {
            certificateText("", colorRes = R.color.text_hint, size = 13f)
        } else {
            null
        }
        val manualAck = if (review.canTrust) {
            android.widget.CheckBox(this).apply {
                setText(R.string.ux_certificate_manual_trust)
                textSize = 13f
                setTextColor(getColor(R.color.text_primary))
                minimumHeight = dp(48)
                setPadding(0, dp(4), 0, dp(4))
            }
        } else {
            null
        }
        val copyLink = if (review.canTrust) {
            TextView(this).apply {
                setText(R.string.ux_certificate_copy_fingerprint)
                textSize = 13f
                minimumHeight = dp(48)
                gravity = Gravity.CENTER_VERTICAL
                isEnabled = false
                setTextColor(getColor(R.color.text_muted))
            }
        } else {
            null
        }
        if (manualAck != null && copyLink != null) {
            manualAck.setOnCheckedChangeListener { _, checked ->
                copyLink.isEnabled = review.canCopyFingerprint(checked)
                copyLink.setTextColor(getColor(
                    if (copyLink.isEnabled) R.color.accent else R.color.text_muted,
                ))
            }
            copyLink.setOnClickListener {
                if (!review.canCopyFingerprint(manualAck.isChecked)) return@setOnClickListener
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText(
                    "SHA-256", review.normalizedFingerprint,
                ))
                android.widget.Toast.makeText(
                    this, R.string.ux_certificate_copied, android.widget.Toast.LENGTH_SHORT,
                ).show()
            }
        }
        val detailsView = certificateText(details, selectable = true, top = 8, size = 13f)
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        var detailsExpanded = !review.canTrust || !landscape
        detailsView.visibility = if (detailsExpanded) View.VISIBLE else View.GONE
        val toggle = if (review.canTrust) {
            TextView(this).apply {
                textSize = 13f
                setTextColor(getColor(R.color.accent))
                minimumHeight = dp(48)
                gravity = Gravity.CENTER_VERTICAL
                text = getString(
                    if (detailsExpanded) R.string.ux_certificate_details_hide
                    else R.string.ux_certificate_details_show,
                )
                setOnClickListener {
                    detailsExpanded = !detailsExpanded
                    detailsView.visibility = if (detailsExpanded) View.VISIBLE else View.GONE
                    text = getString(
                        if (detailsExpanded) R.string.ux_certificate_details_hide
                        else R.string.ux_certificate_details_show,
                    )
                }
            }
        } else {
            null
        }
        val side = if (resources.configuration.screenWidthDp >= 600) dp(20) else dp(16)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            // Explicit horizontal padding keeps text away from the dialog edge.
            setPadding(side, dp(12), side, dp(12))
            addView(certificateText(getString(R.string.ux_certificate_endpoint, review.endpoint())))
            addView(certificateText(getString(R.string.ux_certificate_fingerprint_label), top = 8, colorRes = R.color.text_muted, size = 12f))
            addView(certificateText(offered, top = 2, monospace = true))
            if (review.hostnameMismatch) {
                addView(certificateText(
                    getString(R.string.ux_certificate_name_mismatch_warning),
                    top = 10,
                    colorRes = R.color.error,
                    size = 13f,
                ))
            }
            if (changed) {
                addView(certificateText(
                    buildString {
                        append(getString(R.string.ux_certificate_change_warning)).append('\n')
                        append(getString(R.string.ux_certificate_previous_label)).append('\n')
                        append(previous?.fingerprint ?: getString(R.string.ux_certificate_unknown))
                    },
                    top = 10,
                    colorRes = R.color.error,
                    size = 13f,
                ))
            }
            if (manualAck != null && copyLink != null) {
                addView(manualAck)
                addView(copyLink)
                addView(certificateText(
                    getString(R.string.ux_certificate_manual_trust_hint),
                    colorRes = R.color.text_hint,
                    size = 12f,
                ))
            }
            if (comparison != null && matchStatus != null) {
                addView(certificateText(getString(R.string.ux_certificate_compare_label), top = 12, size = 13f))
                addView(comparison)
                addView(matchStatus, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
            }
            addView(certificateText(
                getString(
                    if (review.canTrust) R.string.ux_certificate_verify_hint
                    else R.string.ux_certificate_cannot_trust,
                ),
                top = 10,
                colorRes = if (review.canTrust) R.color.text_hint else R.color.error,
                size = 13f,
            ))
            if (toggle != null) addView(toggle)
            addView(detailsView)
        }
        val scroll = BoundedScrollView(this).apply { addView(content) }
        val builder = AlertDialog.Builder(this)
            .setTitle(
                if (changed) R.string.ux_certificate_change_title
                else R.string.ux_certificate_review_title,
            )
            .setView(scroll)
            .setNegativeButton(if (review.canTrust) R.string.ux_cancel else R.string.ux_close, null)
        if (review.canTrust) builder.setPositiveButton(R.string.ux_certificate_accept, null)
        val dialog = builder.create()
        certificateDialog = dialog
        dialog.setOnDismissListener {
            if (certificateDialog === dialog) certificateDialog = null
            // Cancel, Back and dialog dismissal never retry.
            rdp.dismissCertificate(review)
        }
        dialog.show()
        fitCertificateDialog(dialog, scroll, comparison)
        if (comparison != null && matchStatus != null) {
            val positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE) ?: return
            fun endpointMatches() = review.matchesEndpoint(
                rdp.lastAddress().host(), rdp.lastAddress().port(),
            )
            fun refresh() {
                val value = comparison.text.toString()
                val confirmed = review.canConfirm(value)
                positive.isEnabled = endpointMatches() && confirmed
                when {
                    value.isBlank() -> { matchStatus.text = "" }
                    confirmed -> {
                        matchStatus.setText(R.string.ux_certificate_compare_match)
                        matchStatus.setTextColor(getColor(R.color.success))
                    }
                    else -> {
                        matchStatus.setText(R.string.ux_certificate_compare_mismatch)
                        matchStatus.setTextColor(getColor(R.color.error))
                    }
                }
            }
            positive.isEnabled = false
            comparison.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(
                    value: CharSequence?, start: Int, count: Int, after: Int,
                ) = Unit
                override fun onTextChanged(
                    value: CharSequence?, start: Int, before: Int, count: Int,
                ) = Unit
                override fun afterTextChanged(value: Editable?) = refresh()
            })
            positive.setOnClickListener {
                if (!endpointMatches() || !review.canConfirm(comparison.text.toString())) {
                    return@setOnClickListener
                }
                startSessionService()
                displayTargetGeneration++
                rdp.retryWithCertificate(review)
                dialog.dismiss()
            }
            refresh()
        }
    }

    /**
     * Keeps the dialog and its scrolling content inside the visible window.
     * The frame shrinks when the IME opens, so the button panel stays reachable
     * while the certificate details and fingerprint field scroll.
     */
    private fun fitCertificateDialog(
        dialog: AlertDialog,
        scroll: BoundedScrollView,
        input: EditText?,
    ) {
        val window = dialog.window ?: return
        window.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                WindowManager.LayoutParams.SOFT_INPUT_STATE_UNSPECIFIED,
        )
        val decor = window.decorView
        fun updateBounds() {
            if (!dialog.isShowing) return
            val frame = Rect()
            decor.getWindowVisibleDisplayFrame(frame)
            if (frame.width() <= 0 || frame.height() <= 0) return
            val density = resources.displayMetrics.density
            val size = CertificateDialogBounds.dialog(frame.width(), frame.height(), density)
            val attributes = window.attributes
            if (attributes.width != size.width || attributes.height != size.height)
                window.setLayout(size.width, size.height)
            val maxScroll = CertificateDialogBounds.scroll(
                frame.height(), density, resources.configuration.fontScale,
            )
            if (scroll.maxHeight != maxScroll) {
                scroll.maxHeight = maxScroll
                scroll.requestLayout()
                val focused = input?.takeIf { it.hasFocus() }
                if (focused != null) focused.post {
                    scroll.requestChildRectangleOnScreen(
                        focused,
                        Rect(0, 0, focused.width, focused.height),
                        false,
                    )
                }
            }
        }
        decor.viewTreeObserver.addOnGlobalLayoutListener { updateBounds() }
        decor.post { updateBounds() }
    }

    /** ScrollView whose measured height can be capped while the window resizes. */
    private class BoundedScrollView(context: Context) : ScrollView(context) {
        var maxHeight: Int = Int.MAX_VALUE

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val bounded = if (maxHeight == Int.MAX_VALUE ||
                android.view.View.MeasureSpec.getMode(heightMeasureSpec) ==
                android.view.View.MeasureSpec.EXACTLY
            ) {
                heightMeasureSpec
            } else {
                val available = android.view.View.MeasureSpec.getSize(heightMeasureSpec)
                android.view.View.MeasureSpec.makeMeasureSpec(
                    minOf(maxHeight, available),
                    android.view.View.MeasureSpec.AT_MOST,
                )
            }
            super.onMeasure(widthMeasureSpec, bounded)
        }
    }

    private fun certificateReasonLabels(review: CertificateRejection): List<String> {
        val labels = mutableListOf<String>()
        if (review.unverifiedChain) labels += getString(R.string.ux_certificate_reason_unverified)
        if (review.expired) labels += getString(R.string.ux_certificate_reason_expired)
        if (review.notYetValid) labels += getString(R.string.ux_certificate_reason_not_yet_valid)
        if (review.timeInvalid) labels += getString(R.string.ux_certificate_reason_time_unknown)
        if (review.unparsed) labels += getString(R.string.ux_certificate_reason_unparsed)
        if (review.pinMismatch) labels += getString(R.string.ux_certificate_reason_pin)
        if (review.endpointMismatch) labels += getString(R.string.ux_certificate_reason_endpoint)
        if (review.redirected) labels += getString(R.string.ux_certificate_reason_redirect)
        if (review.gateway) labels += getString(R.string.ux_certificate_reason_gateway)
        if (review.legacy) labels += getString(R.string.ux_certificate_reason_legacy)
        // A name mismatch is explained once, above the fingerprint field.
        if (labels.isEmpty() && !review.hostnameMismatch)
            labels += getString(R.string.ux_certificate_reason_unverified)
        return labels
    }

    private fun ratioKey() = if (expandedViewport) "inputPercentExpanded" else "inputPercentCompact"
    private fun readSplitRatio() = uiPrefs.getInt(ratioKey(), uiPrefs.getInt("inputPercent", 47)).coerceIn(25, 65)

    private fun applySplit() {
        backGate.reset()
        workspace.splitPercent = ratio
        inputArea.visibility = if (hidePanel) View.GONE else View.VISIBLE
        if (::inputHost.isInitialized) {
            if (hidePanel) inputHost.suspendAll() else if (workspace.visibility == View.VISIBLE) inputStartup.request()
        } else if (hidePanel) {
            input.release()
        }
        if (::inputStatus.isInitialized) renderInputStatus()
        workspace.post {
            updateGestureExclusion()
            updateOverlaySnapshot()
        }
        refreshExtensionDisplayReady()
    }

    private fun fitDisplay() {
        val width = display.width
        val height = display.height
        if (width == 0 || height == 0 || workspace.width == 0 || workspace.height == 0) return
        val aspect = rdp.desktopAspect()
        workspace.desktopAspect = aspect
        val w = minOf(width, (height * aspect).toInt()).coerceAtLeast(1)
        val h = minOf(height, (width / aspect).toInt()).coerceAtLeast(1)
        val left = (width - w) / 2f
        val top = (height - h) / 2f
        zoomController.configure(
            ZoomRect(left, top, left + w, top + h),
            ZoomRect(
                -display.left.toFloat(),
                -display.top.toFloat(),
                (workspace.width - display.left).toFloat(),
                (workspace.height - display.top).toFloat(),
            ),
            ZoomRect(0f, 0f, width.toFloat(), height.toFloat()),
            bottomClearance = if (workspace.overlayActive) dp(8).toFloat() else 0f,
        )
        pendingZoomState?.let {
            zoomController.restore(it)
            pendingZoomState = null
        }
        applyZoom()
    }

    private fun scheduleZoomApply() {
        if (zoomApplyPending || !::screen.isInitialized) return
        zoomApplyPending = true
        screen.post {
            zoomApplyPending = false
            applyZoom()
        }
    }

    /**
     * The Surface and cursor overlay share one rectangle. Touch events use the
     * same transformed view dimensions, so remote coordinates stay consistent.
     */
    private fun applyZoom() {
        if (!::screen.isInitialized || !::cursor.isInitialized) return
        val rect = zoomController.imageRect() ?: return
        place(screen, rect)
        place(cursor, rect)
        val visible = zoomController.visibleRect()
        if (visible != null) {
            val interLeft = maxOf(rect.left, visible.left)
            val interTop = maxOf(rect.top, visible.top)
            val interRight = minOf(rect.right, visible.right)
            val interBottom = minOf(rect.bottom, visible.bottom)
            val left = ((interLeft - rect.left) / rect.width).coerceIn(0f, 1f)
            val top = ((interTop - rect.top) / rect.height).coerceIn(0f, 1f)
            val right = ((interRight - rect.left) / rect.width).coerceIn(0f, 1f)
            val bottom = ((interBottom - rect.top) / rect.height).coerceIn(0f, 1f)
            extensionSnapshot = SWingDisplayState(
                scale = zoomController.state().scale,
                minScale = zoomController.minimumScale,
                maxScale = zoomController.maximumScale,
                atDefault = zoomController.isDefault,
                visibleLeft = left,
                visibleTop = top,
                visibleWidth = (right - left).coerceAtLeast(0f),
                visibleHeight = (bottom - top).coerceAtLeast(0f),
            )
        }
        updateOverlaySnapshot()
    }

    private fun place(view: View, rect: ZoomRect) {
        val width = rect.width.roundToInt().coerceAtLeast(1)
        val height = rect.height.roundToInt().coerceAtLeast(1)
        val params = view.layoutParams as? FrameLayout.LayoutParams
        if (params == null || params.width != width || params.height != height ||
            params.gravity != (Gravity.TOP or Gravity.START)
        ) {
            view.layoutParams = FrameLayout.LayoutParams(
                width, height, Gravity.TOP or Gravity.START,
            )
        }
        view.x = rect.left
        view.y = rect.top
    }

    private fun resetZoom() {
        inputZoomFocus = null
        cursorFollow.reset()
        zoomController.reset()
        scheduleZoomApply()
    }

    override fun extensionTargetGeneration(): Long = displayTargetGeneration

    override fun extensionDisplayAvailable(): Boolean = extensionDisplayReady

    private fun refreshExtensionDisplayReady() {
        if (!::workspace.isInitialized || !::screen.isInitialized) {
            extensionDisplayReady = false
            return
        }
        extensionDisplayReady = resumed && !showingProfiles &&
            workspace.visibility == View.VISIBLE && rdp.isActive && rdp.isConnected &&
            screen.holder.surface.isValid
        if (inputStartup.consume(extensionDisplayReady, hidePanel || inputHost.isMenuShown)) {
            inputHost.restoreSelection()
        }
    }

    override fun applyExtensionZoom(factor: Float) {
        cursorFollow.beginManual()
        try {
            val focus = focusFromCursor() ?: visibleCenter()
            zoomController.zoomBy(factor, focus.x, focus.y)
            scheduleZoomApply()
        } finally {
            cursorFollow.endManual()
        }
    }

    override fun applyExtensionPan(dxRatio: Float, dyRatio: Float) {
        cursorFollow.beginManual()
        try {
            val visible = zoomController.visibleRect() ?: return
            zoomController.panBy(dxRatio * visible.width, dyRatio * visible.height)
            scheduleZoomApply()
        } finally {
            cursorFollow.endManual()
        }
    }

    override fun resetExtensionZoom() = resetZoom()

    override fun extensionDisplayState(): SWingDisplayState = extensionSnapshot

    override fun extensionOverlayState(): SWingOverlayState = overlaySnapshot

    override fun extensionRequestOverlay(
        mode: String,
        insetsCss: SWingOverlayInsetsCss?,
        devicePixelRatio: Float,
    ): SWingOverlayDecision {
        if (!::inputHost.isInitialized || !inputHost.overlayActivated) {
            return SWingOverlayDecision(false, "NOT_ENABLED", overlaySnapshot)
        }
        val density = resources.displayMetrics.density
        val ratio = if (devicePixelRatio in 0.5f..4f) devicePixelRatio else density
        val preferred = insetsCss?.let {
            LandscapeOverlay.Insets(
                (it.left * ratio).roundToInt().coerceAtLeast(0),
                (it.top * ratio).roundToInt().coerceAtLeast(0),
                (it.right * ratio).roundToInt().coerceAtLeast(0),
                (it.bottom * ratio).roundToInt().coerceAtLeast(0),
            )
        }
        if (mode == "split") {
            inputHost.setOverlayUserEnabled(false)
            workspace.overlayRequested = false
            workspace.overlayInsets = null
            overlayPreferred = null
            workspace.requestLayout()
            root.post { updateOverlaySnapshot() }
            return SWingOverlayDecision(true, null, overlaySnapshot)
        }
        val area = LandscapeOverlay.resolve(
            workspace.width, workspace.height, true, workspace.inHingeLayout,
            density, preferred,
        )
        if (area == null) {
            updateOverlaySnapshot()
            return SWingOverlayDecision(false, overlayFailureReason(), overlaySnapshot)
        }
        overlayPreferred = preferred
        workspace.overlayInsets = preferred
        workspace.overlayRequested = true
        workspace.requestLayout()
        root.post {
            fitDisplay()
            updateOverlaySnapshot()
        }
        return SWingOverlayDecision(true, null, overlaySnapshot)
    }

    override fun addExtensionLayoutListener(listener: () -> Unit): AutoCloseable {
        overlayListeners += listener
        return object : AutoCloseable {
            override fun close() {
                overlayListeners.remove(listener)
            }
        }
    }

    private fun overlayFailureReason(): String = when {
        resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE -> "ORIENTATION"
        workspace.inHingeLayout -> "HINGE"
        else -> "SIZE"
    }

    /**
     * Publishes one consistent overlay snapshot. Video bounds may change with
     * zoom without advancing the layout revision; pane/activation changes do.
     */
    private fun updateOverlaySnapshot() {
        if (!::workspace.isInitialized) return
        val width = workspace.width
        val height = workspace.height
        if (width <= 0 || height <= 0) return
        val regions = workspace.regions
        val inputRect = regions?.input ?: Rect(0, 0, width, height)
        val displayRect = regions?.display ?: inputRect
        val videoLocal = zoomController.imageRect()
        val videoRect = if (videoLocal != null) {
            Rect(
                displayRect.left + videoLocal.left.roundToInt(),
                displayRect.top + videoLocal.top.roundToInt(),
                displayRect.left + videoLocal.right.roundToInt(),
                displayRect.top + videoLocal.bottom.roundToInt(),
            )
        } else {
            displayRect
        }
        val density = resources.displayMetrics.density
        val orientation = if (resources.configuration.orientation ==
            Configuration.ORIENTATION_LANDSCAPE
        ) "landscape" else "portrait"
        val hinge = workspace.inHingeLayout
        val userEnabled = ::inputHost.isInitialized && inputHost.overlayActivated
        val available = LandscapeOverlay.resolve(width, height, true, hinge, density) != null
        val active = workspace.overlayActive
        val mode = when {
            active -> "overlay"
            userEnabled -> "fallback"
            else -> "split"
        }
        val reason = when {
            !userEnabled -> "not-enabled"
            !available -> when {
                orientation != "landscape" -> "orientation"
                hinge -> "hinge"
                else -> "size"
            }
            else -> null
        }
        val candidate = SWingOverlayState(
            revision = 0L,
            mode = mode,
            active = active,
            userEnabled = userEnabled,
            hostAvailable = available,
            reason = reason,
            hostWidth = width,
            hostHeight = height,
            display = SWingRectPx(displayRect.left, displayRect.top, displayRect.right, displayRect.bottom),
            input = SWingRectPx(inputRect.left, inputRect.top, inputRect.right, inputRect.bottom),
            video = SWingRectPx(videoRect.left, videoRect.top, videoRect.right, videoRect.bottom),
            density = density,
            orientation = orientation,
            hinge = hinge,
        )
        val signature = "$mode|$active|$userEnabled|$available|$reason|$width|$height|" +
            "$displayRect|$inputRect|$orientation|$hinge"
        if (signature != overlaySignature) {
            overlaySignature = signature
            overlayRevision++
            overlaySnapshot = candidate.copy(revision = overlayRevision)
            overlayListeners.toList().forEach { it() }
        } else {
            overlaySnapshot = candidate.copy(revision = overlayRevision)
        }
        applyOverlayOwnership(active)
    }

    private fun applyOverlayOwnership(applied: Boolean) {
        if (applied == lastOverlayApplied) return
        lastOverlayApplied = applied
        if (::inputHost.isInitialized) {
            inputHost.onOverlayApplied(applied)
            inputHost.releaseHeldInput()
        }
        if (::input.isInitialized) input.setOverlayTouchSuppressed(applied)
    }

    private fun visibleCenter(): ZoomPoint {
        val visible = zoomController.visibleRect()
        return if (visible != null) {
            ZoomPoint((visible.left + visible.right) / 2f, (visible.top + visible.bottom) / 2f)
        } else {
            ZoomPoint(display.width / 2f, display.height / 2f)
        }
    }

    /** Standard Input pinch: focus on the remote cursor, or the Display centre. */
    private fun zoomFromInput(factor: Float) {
        if (!factor.isFinite() || factor <= 0f || factor == 1f) return
        val focus = inputZoomFocus ?: focusFromCursor()
            ?: ZoomPoint(display.width / 2f, display.height / 2f)
        inputZoomFocus = focus
        cursorFollow.beginManual()
        zoomController.zoomBy(factor, focus.x, focus.y)
        scheduleZoomApply()
    }

    private fun focusFromCursor(): ZoomPoint? {
        val pointer = lastPointer ?: return null
        val width = pointer.desktopWidth()
        val height = pointer.desktopHeight()
        if (width <= 0 || height <= 0) return null
        val point = zoomController.displayPoint(
            pointer.x().toFloat() / width,
            pointer.y().toFloat() / height,
        ) ?: return null
        val visible = zoomController.visibleRect() ?: return point
        if (point.x < visible.left || point.x > visible.right ||
            point.y < visible.top || point.y > visible.bottom
        ) {
            return null
        }
        return point
    }

    /** Minimal origin movement that keeps the displayed cursor in the visible area. */
    private fun followCursor(pointer: RdpController.Pointer) {
        if (zoomController.isDefault) return
        val width = pointer.desktopWidth()
        val height = pointer.desktopHeight()
        if (width <= 0 || height <= 0) return
        val point = zoomController.displayPoint(
            pointer.x().toFloat() / width,
            pointer.y().toFloat() / height,
        ) ?: return
        val before = zoomController.state()
        zoomController.followCursor(point.x, point.y, dp(24).toFloat())
        if (zoomController.state() != before) scheduleZoomApply()
    }

    private fun saveProfiles(next: MutableList<ProfileStore.Profile>): Boolean {
        try { ProfileStore.save(this, next) }
        catch (_: Exception) {
            AlertDialog.Builder(this).setTitle(R.string.ux_profiles_save_failed)
                .setPositiveButton(R.string.ux_close, null).show()
            return false
        }
        profiles = next
        return true
    }

    private fun connect(profile: ProfileStore.Profile, password: String) {
        if (rdp.isActive) {
            if (sameTarget(rdp.lastAddress(), profileAddress(profile))) showWorkspace()
            else AlertDialog.Builder(this).setMessage(R.string.ux_connection_in_use)
                .setPositiveButton(android.R.string.ok, null).show()
            return
        }
        start(profile, password)
    }

    /** Trust is endpoint-scoped; a preset only supplies the endpoint and credentials. */
    private fun profileAddress(profile: ProfileStore.Profile) = RdpController.Address(
        profile.host,
        profile.port,
        profile.user,
        profile.domain,
        CertificateTrust.fingerprintFor(trustStore, profile.host, profile.port).orEmpty(),
    )

    private fun sameTarget(left: RdpController.Address, right: RdpController.Address) =
        left.host().equals(right.host(), ignoreCase = true) &&
            left.port() == right.port() && left.user() == right.user() &&
            left.domain() == right.domain()

    /** Reads the standard Input's JIS/US preference; never forces Japanese on US users. */
    private fun keyboardProfile(): RdpKeyboardProfile {
        val inputLayout = StandardInputSettings(this).layout
        val language = resources.configuration.locales[0].language
        val profile = RdpKeyboardProfile.from(inputLayout, language)
        android.util.Log.i(
            "SWingRdpKeyboard",
            "requested layout=0x%08X type=%d inputLayout=%s deviceLanguage=%s".format(
                profile.layoutId, profile.keyboardType,
                inputLayout.ifEmpty { "follow-device" }, language,
            ),
        )
        return profile
    }

    /** Reconnect with the current quality settings and the current endpoint trust. */
    private fun stopRdp() {
        displayTargetGeneration++
        rdp.stop()
    }

    private fun reconnectRdp() {
        displayTargetGeneration++
        tutorialShownThisSession = false
        val address = rdp.lastAddress()
        val keyboard = keyboardProfile()
        rdp.reconnect(
            AppSettings.connectionQuality(this),
            AppSettings.qualityCustom(this),
            AppSettings.audioPlayback(this),
            AppSettings.audioQuality(this),
            keyboard.layoutId,
            keyboard.keyboardType,
            CertificateTrust.fingerprintFor(trustStore, address.host(), address.port()).orEmpty(),
        )
    }

    private fun start(profile: ProfileStore.Profile, password: String) {
        displayTargetGeneration++
        tutorialShownThisSession = false
        WindowCompat.getInsetsController(window, window.decorView)
            .hide(WindowInsetsCompat.Type.ime())
        showingProfiles = false
        val side = root.width > root.height
        val inputWeight = if (ratio == 47) 27f / 58f else ratio / 100f
        val widthHint = if (side && !hidePanel) (root.width * (1 - inputWeight)).toInt() else root.width
        val heightHint = if (!side && !hidePanel) (root.height * (1 - inputWeight)).toInt() else root.height
        val (width, height) = DesktopSize.request(profile.resolution, widthHint, heightHint)
        startSessionService()
        val keyboard = keyboardProfile()
        rdp.start(
            profileAddress(profile), password, width, height, filesDir.absolutePath,
            AppSettings.connectionQuality(this), AppSettings.qualityCustom(this),
            AppSettings.audioPlayback(this), AppSettings.audioQuality(this),
            keyboard.layoutId, keyboard.keyboardType,
        )
    }

    private fun startSessionService() {
        if (!RdpSessionService.start(this)) {
            android.widget.Toast.makeText(this, R.string.ux_background_unavailable, android.widget.Toast.LENGTH_LONG).show()
            return
        }
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED &&
            !uiPrefs.getBoolean("requestedSessionNotification", false)) {
            uiPrefs.edit().putBoolean("requestedSessionNotification", true).apply()
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    private fun showWorkspace() { showingProfiles = false; rdp.observe(observer) }

    override fun onResume() {
        super.onResume()
        resumed = true
        HostRuntime.resumeInput(this)
        rdp.trace("activity-resumed")
        updateSurface()
        inputHost.onResume()
        inputHost.refreshOverlayPermission()
        profilePage.refreshInputs()
        refreshExtensionDisplayReady()
        if (::root.isInitialized) root.post { updateGestureExclusion() }
    }

    private fun renderInputStatus() {
        val tcp = HostRuntime.legacy.connection()
        inputStatus.visibility = if (workspace.visibility == View.VISIBLE && !hidePanel &&
            tcp != LoopbackInputServer.Connection.OFF) View.VISIBLE else View.GONE
        inputStatus.text = when (tcp) {
            LoopbackInputServer.Connection.OFF -> ""
            LoopbackInputServer.Connection.LISTENING -> getString(R.string.ux_legacy_listening)
            LoopbackInputServer.Connection.CONNECTED -> getString(R.string.ux_legacy_connected)
            LoopbackInputServer.Connection.ACTIVE -> getString(R.string.ux_legacy_active)
            LoopbackInputServer.Connection.PAUSED -> getString(R.string.ux_legacy_paused)
        }
    }

    /** Opens the dedicated settings screen with the current form and layout state. */
    private fun openSettings() {
        backGate.reset()
        val options = profilePage.connectionOptions()
        val intent = Intent(this, SettingsActivity::class.java)
            .putExtra(SettingsActivity.EXTRA_DOMAIN, options.getString("domain"))
            .putExtra(SettingsActivity.EXTRA_RATIO, ratio)
            .putExtra(SettingsActivity.EXTRA_RATIO_KEY, ratioKey())
            .putExtra(SettingsActivity.EXTRA_PLACEMENT, workspace.placement.name)
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQ_SETTINGS)
    }

    private fun applyLegacyTcp(enabled: Boolean) {
        if (enabled == HostRuntime.legacy.isEnabled) return
        if (!enabled) {
            HostRuntime.legacy.close()
        } else {
            try {
                input.release()
                HostRuntime.legacy.start()
            } catch (_: java.io.IOException) {
                AlertDialog.Builder(this).setMessage(R.string.ux_tcp_port_error)
                    .setPositiveButton(android.R.string.ok, null).show()
            }
        }
        renderInputStatus()
    }

    private fun updateSurface() {
        val target = screen.holder.surface
        if (resumed && workspace.isShown && target.isValid) rdp.attach(screen, target)
        else rdp.detach(screen)
        refreshExtensionDisplayReady()
    }

    override fun surfaceCreated(holder: SurfaceHolder) { updateSurface() }
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) { updateSurface() }
    override fun surfaceDestroyed(holder: SurfaceHolder) { rdp.detach(screen) }

    override fun onPause() {
        resumed = false
        extensionDisplayReady = false
        backGate.reset()
        if (::root.isInitialized) root.setSystemGestureExclusionRects(emptyList())
        if (::inputHost.isInitialized) inputHost.onPause()
        HostRuntime.pauseInput(this)
        input.release()
        rdp.detach(screen)
        rdp.trace("activity-paused")
        super.onPause()
    }

    @Deprecated("Back opens the in-pane Input menu")
    override fun onBackPressed() {
        if (handleBack()) return
        super.onBackPressed()
    }

    /** Fullscreen keeps a path to restore, disconnect, reconnect or change settings. */
    private fun showFullscreenMenu() {
        backGate.reset()
        val items = arrayOf(
            getString(R.string.ux_split_screen),
            getString(R.string.ux_open_input_menu),
            getString(R.string.ux_reconnect),
            getString(R.string.ux_disconnect),
            getString(R.string.ux_settings),
            getString(R.string.ux_connection_screen),
        )
        AlertDialog.Builder(this)
            .setTitle(R.string.ux_app_name)
            .setItems(items) { _, index ->
                when (index) {
                    0 -> { hidePanel = false; applySplit(); rdp.observe(observer) }
                    1 -> {
                        hidePanel = false
                        applySplit()
                        rdp.observe(observer)
                        inputHost.openMenu()
                    }
                    2 -> reconnectRdp()
                    3 -> stopRdp()
                    4 -> openSettings()
                    5 -> { showingProfiles = true; rdp.observe(observer) }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    @Deprecated("Activity result for Settings and the W2IN input pane")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == REQ_SETTINGS) {
            backGate.reset()
            if (resultCode == Activity.RESULT_OK && data != null) {
                profilePage.applyConnectionOptions(
                    data.getStringExtra(SettingsActivity.EXTRA_DOMAIN_RESULT).orEmpty(),
                )
                applyLegacyTcp(
                    data.getBooleanExtra(SettingsActivity.EXTRA_LEGACY_RESULT, HostRuntime.legacy.isEnabled),
                )
                ratio = readSplitRatio()
                WorkspacePanes.Placement.entries
                    .firstOrNull { it.name == uiPrefs.getString("inputPlacement", null) }
                    ?.let { workspace.placement = it }
                applySplit()
                inputHost.reloadPad()
                if (DisplayUi.language(this) != appliedLanguage || DisplayUi.theme(this) != appliedTheme) {
                    recreate()
                    return
                }
                rdp.observe(observer)
            }
            updateGestureExclusion()
            if (::inputHost.isInitialized) inputHost.refreshOverlayPermission()
            return
        }
        if (::inputHost.isInitialized && inputHost.onActivityResult(requestCode, resultCode, data)) return
        super.onActivityResult(requestCode, resultCode, data)
    }

    override fun onStart() { super.onStart(); foldObserver.start() }
    override fun onStop() { foldObserver.stop(); input.release(); super.onStop() }
    override fun onDestroy() {
        if (::inputHost.isInitialized) inputHost.onDestroy()
        certificateDialog?.dismiss()
        HostRuntime.legacy.setConnectionObserver(null)
        rdp.detach(screen)
        rdp.unobserve(observer)
        rdp.unobservePointer(cursorObserver)
        super.onDestroy()
    }

    private companion object {
        const val REQ_SETTINGS = 4100
    }
}
