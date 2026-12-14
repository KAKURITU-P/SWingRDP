// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import android.app.Activity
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
import dev.swingrdp.w2in.W2inPackageStore

/**
 * The Input half of the logical two-pane layout.
 *
 * The selected Input occupies the whole pane. Android Back opens one shared
 * menu for every Input: the Input list, add/manage, display mode and the
 * connection actions. Back again returns to the previous Input without
 * recreating its WebView or reconnecting RDP.
 */
internal class InputHostView(
    private val activity: Activity,
    openTransport: (InternalInputTransport.Ownership) -> InternalInputTransport,
    private val actions: Actions,
) : FrameLayout(activity) {
    interface Actions {
        fun toggleFullscreen()
        fun reconnect()
        fun disconnect()
        fun showConnectionScreen()
        fun showSettings()
        fun addInput()
        fun manageInputs()
    }

    val pad = InputPane(activity)
    private val w2in = W2inInputView(activity, openTransport)
    private val menu = LinearLayout(activity)
    private val selection = InputSelectionStore(activity)
    private var menuShown = false

    init {
        setBackgroundColor(activity.getColor(R.color.wing_pad_input_bg))
        addView(pad, LayoutParams(-1, -1))
        addView(w2in, LayoutParams(-1, -1))
        menu.orientation = LinearLayout.VERTICAL
        menu.setBackgroundColor(activity.getColor(R.color.app_bg))
        addView(menu, LayoutParams(-1, -1))
        w2in.visibility = View.GONE
        menu.visibility = View.GONE
        w2in.onPackageStarted = { applySelection(InputEntry.W2in(it), closeMenu = false) }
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

    fun openMenu() {
        if (menuShown) return
        menuShown = true
        pad.release()
        w2in.suspendInput()
        rebuildMenu()
        menu.visibility = View.VISIBLE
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
        menuShown = false
        menu.visibility = View.GONE
        applySelection(selection.selected(), closeMenu = false)
    }

    private fun applySelection(entry: InputEntry, closeMenu: Boolean) {
        if (closeMenu && menuShown) {
            menuShown = false
            menu.visibility = View.GONE
        }
        when (entry) {
            is InputEntry.Trackpad -> {
                w2in.suspendInput()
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
        menu.addView(TextView(activity).apply {
            text = "Input メニュー"
            textSize = 15f
            setTypeface(null, 1)
            setTextColor(activity.getColor(R.color.text_primary))
            setPadding(dp(12), dp(10), dp(12), dp(2))
        })
        menu.addView(TextView(activity).apply {
            text = "戻るで前の Input に戻る"
            textSize = 11f
            setTextColor(activity.getColor(R.color.text_muted))
            setPadding(dp(12), 0, dp(12), dp(6))
        })

        val content = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        content.addView(InputPickerView(activity).apply {
            onChosen = { entry -> applySelection(entry, closeMenu = true) }
            onAdd = {
                menuShown = false
                menu.visibility = View.GONE
                actions.addInput()
            }
            onManage = {
                menuShown = false
                menu.visibility = View.GONE
                actions.manageInputs()
            }
        })
        content.addView(divider())
        for ((label, run) in listOf(
            "画面表示切替" to actions::toggleFullscreen,
            "再接続" to actions::reconnect,
            "切断" to actions::disconnect,
            "接続画面" to actions::showConnectionScreen,
            "設定" to actions::showSettings,
        )) {
            content.addView(menuAction(label) {
                closeMenu()
                run()
            })
        }
        menu.addView(
            ScrollView(activity).apply { addView(content) },
            LinearLayout.LayoutParams(-1, 0, 1f),
        )
    }

    private fun divider(): View = View(activity).apply {
        setBackgroundColor(activity.getColor(R.color.border_alt))
    }.also { view ->
        view.layoutParams = LinearLayout.LayoutParams(-1, dp(1)).apply {
            topMargin = dp(6)
            bottomMargin = dp(4)
        }
    }

    private fun menuAction(label: String, run: () -> Unit): TextView = TextView(activity).apply {
        text = label
        textSize = 14f
        gravity = Gravity.CENTER_VERTICAL
        setTextColor(activity.getColor(R.color.text_primary))
        setPadding(dp(14), 0, dp(14), 0)
        minimumHeight = dp(46)
        background = activity.box(R.color.surface, R.color.border_alt)
        setOnClickListener { run() }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(3) }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
