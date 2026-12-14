// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import android.app.Activity
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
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
 * The selected Input occupies the whole pane. Android Back opens an in-pane
 * selection menu (Trackpad and every W2IN Input are peers); Back again returns
 * to the previous Input without recreating its WebView or reconnecting RDP.
 */
internal class InputHostView(
    private val activity: Activity,
    openTransport: (InternalInputTransport.Ownership) -> InternalInputTransport,
) : FrameLayout(activity) {
    val pad = InputPane(activity)
    private val w2in = W2inInputView(activity, openTransport)
    private val menu = LinearLayout(activity)
    private var menuShown = false
    private var w2inVisible = false
    private var selected: W2inPackageStore.Installed? = null

    init {
        setBackgroundColor(activity.getColor(R.color.wing_pad_input_bg))
        addView(pad, LayoutParams(-1, -1))
        addView(w2in, LayoutParams(-1, -1))
        menu.orientation = LinearLayout.VERTICAL
        menu.setBackgroundColor(activity.getColor(R.color.wing_pad_input_bg))
        addView(menu, LayoutParams(-1, -1))
        w2in.visibility = View.GONE
        menu.visibility = View.GONE
        pad.onW2in = { openMenu() }
        w2in.onPackageStarted = { installed ->
            // Import or approval may start a package while the menu is open.
            w2inVisible = true
            selected = installed
            menuShown = false
            menu.visibility = View.GONE
            pad.visibility = View.GONE
            w2in.visibility = View.VISIBLE
        }
    }

    fun setDisplayTouch(enabled: Boolean): Boolean = pad.setDisplayTouch(enabled)

    fun release() = pad.release()

    fun openMenu() {
        if (menuShown) return
        menuShown = true
        selected = if (w2inVisible) w2in.currentPackage() else null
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
        if (w2inVisible && selected != null) {
            pad.visibility = View.GONE
            w2in.visibility = View.VISIBLE
            w2in.activate(selected!!)
        } else {
            w2in.visibility = View.GONE
            pad.visibility = View.VISIBLE
        }
    }

    private fun chooseTrackpad() {
        w2inVisible = false
        selected = null
        closeMenu()
    }

    private fun choosePackage(installed: W2inPackageStore.Installed) {
        w2inVisible = true
        selected = installed
        closeMenu()
    }

    private fun rebuildMenu() {
        menu.removeAllViews()
        menu.addView(TextView(activity).apply {
            text = "Input を選択"
            textSize = 15f
            setTypeface(null, 1)
            setTextColor(activity.getColor(R.color.wing_pad_key_text))
            setPadding(dp(12), dp(10), dp(12), dp(2))
        })
        menu.addView(TextView(activity).apply {
            text = "戻るで前の Input に戻る"
            textSize = 11f
            setTextColor(activity.getColor(R.color.wing_pad_key_text_muted))
            setPadding(dp(12), 0, dp(12), dp(6))
        })

        val list = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val packages = w2in.packages()
        list.addView(
            row(
                icon = null,
                glyph = "⌨",
                title = "内蔵 Trackpad",
                subtitle = "キーボード・トラックパッド",
                checked = selected == null,
            ) { chooseTrackpad() },
        )
        for (installed in packages) {
            list.addView(
                row(
                    icon = installed.iconFile?.takeIf { it.isFile }?.absolutePath,
                    glyph = "W",
                    title = installed.identity.name,
                    subtitle = installed.identity.version +
                        (if (installed.identity.signatureVerified) " · 署名済み" else " · 未署名"),
                    checked = selected?.directory == installed.directory,
                ) { choosePackage(installed) },
            )
        }
        if (packages.isEmpty()) {
            list.addView(TextView(activity).apply {
                text = "W2IN Input はまだありません。"
                textSize = 12f
                setTextColor(activity.getColor(R.color.wing_pad_key_text_muted))
                setPadding(dp(12), dp(8), dp(12), dp(8))
            })
        }
        menu.addView(
            ScrollView(activity).apply { addView(list) },
            LinearLayout.LayoutParams(-1, 0, 1f),
        )

        val actions = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(action("Input を追加") {
            closeMenu()
            w2in.importPackageFromPicker()
        }, LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginEnd = dp(2) })
        actions.addView(action("Input 管理") {
            closeMenu()
            w2in.managePackages()
        }, LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginStart = dp(2) })
        menu.addView(actions, LinearLayout.LayoutParams(-1, -2).apply {
            setPadding(dp(6), dp(6), dp(6), dp(6))
        })
    }

    private fun row(
        icon: String?,
        glyph: String,
        title: String,
        subtitle: String,
        checked: Boolean,
        run: () -> Unit,
    ): View = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(10), dp(6), dp(10), dp(6))
        setBackgroundColor(
            activity.getColor(if (checked) R.color.wing_pad_key_modifier_on else R.color.wing_pad_key),
        )
        addView(iconView(icon, glyph), LinearLayout.LayoutParams(dp(40), dp(40)).apply {
            marginEnd = dp(10)
        })
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(activity).apply {
                text = title
                textSize = 14f
                setTextColor(activity.getColor(R.color.wing_pad_key_text))
            })
            addView(TextView(activity).apply {
                text = subtitle
                textSize = 11f
                setTextColor(activity.getColor(R.color.wing_pad_key_text_muted))
            })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        if (checked) {
            addView(TextView(activity).apply {
                text = "✓"
                textSize = 18f
                setTextColor(activity.getColor(R.color.wing_pad_success))
            })
        }
        setOnClickListener { run() }
    }.also { view ->
        view.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(2) }
    }

    private fun iconView(icon: String?, glyph: String): View {
        val bitmap = icon?.let { BitmapFactory.decodeFile(it) }
        return if (bitmap != null) {
            ImageView(activity).apply {
                setImageDrawable(BitmapDrawable(resources, bitmap))
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
        } else {
            TextView(activity).apply {
                text = glyph
                textSize = 18f
                gravity = Gravity.CENTER
                setTextColor(activity.getColor(R.color.wing_pad_key_text))
            }
        }
    }

    private fun action(label: String, run: () -> Unit): TextView = TextView(activity).apply {
        text = label
        textSize = 12f
        gravity = Gravity.CENTER
        setTextColor(activity.getColor(R.color.wing_pad_key_text))
        setBackgroundColor(activity.getColor(R.color.wing_pad_key))
        setOnClickListener { run() }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
