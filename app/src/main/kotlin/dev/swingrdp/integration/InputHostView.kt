// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.swingrdp.app.R
import dev.swingrdp.w2in.InternalInputTransport
import dev.swingrdp.w2in.W2inInputView
import dev.swingrdp.w2in.extensions.SWingDisplayExtension
import dev.swingrdp.w2in.extensions.SWingExtensionManifest

/**
 * The Input half of the logical two-pane layout.
 *
 * The selected Input occupies the whole pane. Android Back opens one shared
 * menu for every Input: the Input list, add/manage, display mode and a
 * secondary menu for the connection actions. Back again returns to the
 * previous Input without recreating its WebView or reconnecting RDP.
 */
internal class InputHostView(
    private val activity: Activity,
    openTransport: (InternalInputTransport.Ownership) -> InternalInputTransport,
    private val displayExtension: SWingDisplayExtension,
    private val actions: Actions,
) : FrameLayout(activity) {
    interface Actions {
        fun toggleFullscreen()
        fun toggleImmersive()
        fun resetZoom()
        fun tutorialShown()
        fun reconnect()
        fun disconnect()
        fun showConnectionScreen()
        fun showSettings()
        fun addInput()
        fun manageInputs()
    }

    val pad = InputPane(activity)
    private val w2in = W2inInputView(
        activity,
        openTransport,
        displayExtension,
        { openMenuFromExtension() },
    )
    private val menu = LinearLayout(activity)
    private val selection = InputSelectionStore(activity)
    private var menuShown = false
    var overlayPackageHash: String? = null
    private var overlayUserEnabled = false
    val overlayActivated: Boolean get() = overlayUserEnabled
    var onOverlayRequested: ((Boolean) -> Unit)? = null
    private var pendingOverlayRestore = false

    private fun overlayApproved(): Boolean =
        w2in.hasApprovedExtensionPermission(SWingExtensionManifest.OVERLAY_PERMISSION)

    /** Requests a layout; actual touch/background ownership is set by onOverlayApplied. */
    private fun updateOverlayRequest() {
        if (!overlayApproved() && !pendingOverlayRestore) overlayUserEnabled = false
        val requested = overlayUserEnabled && !menuShown && w2in.visibility == View.VISIBLE &&
            overlayPackageHash == w2in.currentPackage()?.identity?.packageSha256
        onOverlayRequested?.invoke(requested)
    }

    /** Called only after WorkspacePanes confirms the overlay is really applied. */
    fun onOverlayApplied(applied: Boolean) {
        setBackgroundColor(
            if (applied) android.graphics.Color.TRANSPARENT
            else activity.getColor(R.color.wing_pad_input_bg),
        )
        w2in.setOverlayBackground(applied)
    }

    fun setOverlayUserEnabled(enabled: Boolean) {
        overlayUserEnabled = enabled && overlayApproved()
        overlayPackageHash = if (overlayUserEnabled) w2in.currentPackage()?.identity?.packageSha256 else null
        updateOverlayRequest()
    }

    /** Restores the Activity's overlay choice only for the same package version. */
    fun restoreOverlay(hash: String?) {
        overlayPackageHash = hash
        pendingOverlayRestore = hash != null
        overlayUserEnabled = false
        updateOverlayRequest()
    }

    /** Called once the running package's extension session is available. */
    fun onExtensionReady() {
        if (!pendingOverlayRestore) return
        pendingOverlayRestore = false
        overlayUserEnabled = overlayPackageHash != null &&
            overlayPackageHash == w2in.currentPackage()?.identity?.packageSha256 &&
            overlayApproved()
        updateOverlayRequest()
    }

    fun refreshOverlayPermission() {
        if (overlayApproved() || pendingOverlayRestore) return
        overlayUserEnabled = false
        overlayPackageHash = null
        updateOverlayRequest()
        onOverlayApplied(false)
    }

    fun clearOverlay() {
        overlayUserEnabled = false
        overlayPackageHash = null
        pendingOverlayRestore = false
        updateOverlayRequest()
        onOverlayApplied(false)
    }

    fun releaseHeldInput() {
        pad.release()
        w2in.releaseHeldInput()
    }

    /** Host-side hook for gesture exclusion and Back-gate resets. */
    var onMenuVisibilityChanged: ((Boolean) -> Unit)? = null

    init {
        setBackgroundColor(activity.getColor(R.color.wing_pad_input_bg))
        pad.onOpenMenu = { openMenu() }
        addView(pad, LayoutParams(-1, -1))
        addView(w2in, LayoutParams(-1, -1))
        menu.orientation = LinearLayout.VERTICAL
        menu.setBackgroundColor(activity.getColor(R.color.app_bg))
        addView(menu, LayoutParams(-1, -1))
        w2in.visibility = View.GONE
        menu.visibility = View.GONE
        // Keep the pane on W2IN when a package actually starts (for example after
        // a permission prompt). Do not call activate() again from here: the run
        // notification can arrive while the session is still being created.
        w2in.onPackageStarted = {
            if (overlayPackageHash != it.identity.packageSha256) {
                overlayPackageHash = null
                overlayUserEnabled = false
            }
            pad.visibility = View.GONE
            w2in.visibility = View.VISIBLE
            updateOverlayRequest()
        }
        w2in.onExtensionReady = { onExtensionReady() }
        w2in.onSessionStopped = { clearOverlay() }
    }

    fun setDisplayTouch(enabled: Boolean): Boolean = pad.setDisplayTouch(enabled)

    fun release() = pad.release()

    /** Stops input delivery without destroying the selected Input (fullscreen). */
    fun suspendAll() {
        pad.release()
        w2in.suspendInput()
    }

    /** Applies the persisted Input choice (used when a session starts). */
    fun restoreSelection() = applySelection(selection.selected(), closeMenu = false)

    /** Rebuilds the built-in pad after its settings changed in another screen. */
    fun reloadPad() = pad.reload()

    fun openMenu() {
        if (menuShown) return
        pad.release()
        w2in.suspendInput()
        rebuildMenu()
        setMenuVisible(true)
    }

    /** Used by the SWingAPI menu.open method; rejects repeated transitions. */
    fun openMenuFromExtension(): Boolean {
        if (menuShown) return false
        openMenu()
        return true
    }

    /** Returns true when the Input menu consumed the Back event. */
    fun onBack(): Boolean {
        if (menuShown) {
            closeMenu()
            return true
        }
        openMenu()
        return true
    }

    val isMenuShown: Boolean get() = menuShown

    fun onResume() {
        if (!menuShown) w2in.onResume()
    }

    fun onPause() = w2in.onPause()

    fun onDestroy() = w2in.onDestroy()

    fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?): Boolean =
        w2in.onActivityResult(requestCode, resultCode, data)

    private fun closeMenu() {
        if (!menuShown) return
        applySelection(selection.selected(), closeMenu = false)
        setMenuVisible(false)
    }

    private fun setMenuVisible(visible: Boolean) {
        if (menuShown == visible) return
        menuShown = visible
        menu.visibility = if (visible) View.VISIBLE else View.GONE
        updateOverlayRequest()
        onMenuVisibilityChanged?.invoke(visible)
    }

    private fun applySelection(entry: InputEntry, closeMenu: Boolean) {
        if (closeMenu) setMenuVisible(false)
        when (entry) {
            is InputEntry.Trackpad -> {
                w2in.suspendInput()
                overlayPackageHash = null
                overlayUserEnabled = false
                updateOverlayRequest()
                w2in.visibility = View.GONE
                pad.visibility = View.VISIBLE
            }
            is InputEntry.W2in -> {
                pad.visibility = View.GONE
                w2in.visibility = View.VISIBLE
                w2in.activate(entry.installed)
            }
        }
    }

    private fun rebuildMenu() {
        menu.removeAllViews()
        // Fixed, compact header.
        menu.addView(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(6), dp(10), dp(2))
            addView(TextView(activity).apply {
                text = getString(R.string.ux_input_menu)
                textSize = 15f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(activity.getColor(R.color.text_strong))
            })
            addView(TextView(activity).apply {
                text = getString(R.string.ux_input_menu_hint)
                textSize = 10f
                setTextColor(activity.getColor(R.color.text_muted))
            })
        })

        // Input list: the main content and the only scrolling region.
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(4), dp(8), dp(8))
        }
        if (w2in.visibility == View.VISIBLE && w2in.currentPackage() != null && overlayApproved()) {
            content.addView(android.widget.CheckBox(activity).apply {
                setText(R.string.ux_landscape_overlay)
                setTextColor(activity.getColor(R.color.text_strong))
                isChecked = overlayUserEnabled
                setOnCheckedChangeListener { _, checked -> setOverlayUserEnabled(checked) }
            })
        }
        content.addView(InputPickerView(activity).apply {
            onChosen = { entry -> applySelection(entry, closeMenu = true) }
            onSettings = { pad.showSettings() }
            onAdd = {
                setMenuVisible(false)
                actions.addInput()
            }
            onManage = {
                setMenuVisible(false)
                actions.manageInputs()
            }
        })
        menu.addView(
            ScrollView(activity).apply {
                isFillViewport = true
                addView(content)
            },
            LinearLayout.LayoutParams(-1, 0, 1f),
        )

        // Fixed footer: display switch plus the secondary connection menu.
        menu.addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(8), dp(4), dp(8), dp(8))
            addView(footerAction(getString(R.string.ux_display_toggle)) { actions.toggleFullscreen() },
                LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(2) })
            addView(footerAction(getString(R.string.ux_more_actions)) { showMoreActions() },
                LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginStart = dp(2) })
        })
    }

    /** Connection-related actions kept out of the Input list. */
    private fun showMoreActions() {
        val items = arrayOf(
            getString(R.string.ux_reconnect),
            getString(R.string.ux_disconnect),
            getString(R.string.ux_toggle_immersive),
            getString(R.string.ux_reset_display_zoom),
            getString(R.string.ux_w2in_tutorial),
            getString(R.string.ux_connection_screen),
            getString(R.string.ux_settings),
        )
        AlertDialog.Builder(activity)
            .setTitle(R.string.ux_session_menu)
            .setItems(items) { _, index ->
                closeMenu()
                when (index) {
                    0 -> actions.reconnect()
                    1 -> actions.disconnect()
                    2 -> actions.toggleImmersive()
                    3 -> actions.resetZoom()
                    4 -> showTutorial()
                    5 -> actions.showConnectionScreen()
                    6 -> actions.showSettings()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** Shows the host-owned Back/swipe guide; the menu is restored afterwards. */
    private fun showTutorial() {
        actions.tutorialShown()
        W2inTutorial.show(activity, allowSuppress = false) { openMenu() }
    }

    private fun footerAction(label: String, run: () -> Unit): TextView = TextView(activity).apply {
        text = label
        textSize = 12f
        gravity = Gravity.CENTER
        setTextColor(activity.getColor(R.color.button_text))
        background = activity.box(R.color.button, R.color.border_alt)
        setOnClickListener { run() }
    }

    private fun getString(id: Int) = activity.getString(id)

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
