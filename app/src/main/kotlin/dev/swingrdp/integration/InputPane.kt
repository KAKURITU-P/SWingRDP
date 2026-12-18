// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 かくりつ（確率P） (WingRDP upstream portions)
// Adapted from KAKURITU-P/WingRDP PadActivity.kt at f2656aa0c01b873eceffe755f3270c03134f9019.
package dev.swingrdp.integration

import android.content.Context
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import dev.swingrdp.app.R

/** WingRDP's standard pad in the Host's logical input region. */
internal class InputPane(context: Context) : LinearLayout(context), KeyboardView.Listener, TouchPadView.Listener {
    private val settings = StandardInputSettings(context)
    private var source: InputDispatcher.Source? = null
    private var available = false
    private var desktopPointer = -1
    private lateinit var statusView: TextView
    private lateinit var keyboard: KeyboardView
    private lateinit var touchpad: TouchPadView
    private lateinit var displayTouchAction: TextView

    init {
        orientation = VERTICAL
        buildUi()
    }

    private fun buildUi() {
        val ui = settings.inputContext()
        setBackgroundColor(ui.getColor(R.color.wing_pad_input_bg))
        statusView = TextView(ui).apply {
            textSize = 11f
            setPadding(ui.dp(4), 0, ui.dp(4), 0)
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        }
        val haptics = headerAction(ui, R.string.wing_pad_haptics_on) { button ->
            settings.haptics = !settings.haptics
            keyboard.isHapticFeedbackEnabled = settings.haptics
            touchpad.isHapticFeedbackEnabled = settings.haptics
            if (settings.haptics && !InputHaptics.systemEnabled(ui)) {
                Toast.makeText(ui, R.string.wing_pad_haptics_system_off, Toast.LENGTH_LONG).show()
            }
            styleToggle(ui, button, settings.haptics, R.string.wing_pad_haptics_on, R.string.wing_pad_haptics_off)
        }
        styleToggle(ui, haptics, settings.haptics, R.string.wing_pad_haptics_on, R.string.wing_pad_haptics_off)

        displayTouchAction = headerAction(ui, R.string.wing_pad_display_touch_on) { button ->
            setDisplayTouch(!settings.displayTouch)
        }
        styleToggle(ui, displayTouchAction, settings.displayTouch, R.string.wing_pad_display_touch_on, R.string.wing_pad_display_touch_off)

        val disconnect = headerAction(ui, R.string.wing_pad_disconnect) {
            release()
            HostRuntime.rdp.stop()
        }
        val preferences = headerAction(ui, R.string.wing_pad_host_settings) { showSettings() }
        preferences.contentDescription = ui.getString(R.string.wing_pad_host_settings)
        preferences.text = "⚙"
        addView(LinearLayout(ui).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(statusView, LayoutParams(0, -2, 1f))
            for (item in listOf(haptics, displayTouchAction, disconnect)) {
                addView(item, LayoutParams(0, -2, 1f).apply { marginStart = ui.dp(2) })
            }
            addView(preferences, LayoutParams(ui.dp(38), -2).apply { marginStart = ui.dp(2) })
        })

        keyboard = KeyboardView(ui).apply {
            listener = this@InputPane
            contentDescription = ui.getString(R.string.wing_pad_settings_keyboard_layout)
            keyboardLayout = settings.layout
            isHapticFeedbackEnabled = settings.haptics
        }
        touchpad = TouchPadView(ui).apply {
            listener = this@InputPane
            contentDescription = ui.getString(R.string.wing_pad_trackpad_area_label)
            isHapticFeedbackEnabled = settings.haptics
            sensitivity = settings.cursorSpeed
            scrollFactor = 1.5f * settings.scrollSpeed
            naturalScroll = settings.naturalScroll
            scrollInertia = settings.scrollInertia
            pinchZoomEnabled = settings.pinchZoom
        }
        keyboard.touchDelegate = touchpad::dispatchTouchEvent
        addView(keyboard, LayoutParams(-1, 0, 1.5f))
        addView(touchpad, LayoutParams(-1, 0, 1f).apply { topMargin = ui.dp(8) })
        showStatus(false)
    }

    private fun headerAction(ui: Context, title: Int, action: (TextView) -> Unit) = TextView(ui).apply {
        setText(title)
        textSize = 12f
        setTextColor(ui.getColor(R.color.wing_pad_key_text))
        gravity = Gravity.CENTER
        minHeight = ui.dp(38)
        setPadding(ui.dp(3), ui.dp(2), ui.dp(3), ui.dp(2))
        setBackgroundColor(ui.getColor(R.color.wing_pad_key))
        setOnClickListener { action(this) }
    }

    private fun styleToggle(ui: Context, view: TextView, enabled: Boolean, on: Int, off: Int) {
        view.setText(if (enabled) on else off)
        view.setBackgroundColor(ui.getColor(if (enabled) R.color.wing_pad_key_modifier_on else R.color.wing_pad_key))
    }

    /** Display touch is the single switch behind both the pad header and W2IN. */
    fun setDisplayTouch(enabled: Boolean): Boolean {
        if (!enabled) release()
        settings.displayTouch = enabled
        styleToggle(displayTouchAction.context, displayTouchAction, enabled,
            R.string.wing_pad_display_touch_on, R.string.wing_pad_display_touch_off)
        onDisplayTouchChanged?.invoke(enabled)
        return true
    }

    val displayTouchEnabled: Boolean get() = settings.displayTouch

    /** Lets the Display cancel local zoom gestures when remote touch is enabled. */
    var onDisplayTouchChanged: ((Boolean) -> Unit)? = null

    fun showSettings() = settings.show { reload() }

    /** Rebuilds the pad after its saved settings changed elsewhere. */
    fun reload() {
        release()
        removeAllViews()
        buildUi()
    }

    fun connected(value: Boolean) {
        if (available == value) return
        available = value
        if (!value) release()
        showStatus(false)
    }

    private fun showStatus(busy: Boolean) {
        statusView.setText(when {
            busy -> R.string.wing_pad_host_busy
            available -> R.string.wing_pad_status_connected
            else -> R.string.wing_pad_host_idle
        })
        statusView.setTextColor(statusView.context.getColor(if (available && !busy)
            R.color.wing_pad_success else R.color.wing_pad_key_text_muted))
    }

    override fun onKey(scancode: Int, mods: Mods, ext: Boolean, printed: Char?) {
        val mask = (if (mods.ctrl) 1 else 0) or (if (mods.shift) 2 else 0) or
            (if (mods.alt) 4 else 0) or (if (mods.win) 8 else 0)
        if (scancode == 0x29) {
            Log.i("SWingRdpKeyboard", "OEM_3/KANA down ext=$ext mods=$mask")
        }
        withInput {
            it.key(scancode, true, ext, mask)
            it.key(scancode, false, ext, 0)
        }
        if (scancode == 0x29) Log.i("SWingRdpKeyboard", "OEM_3/KANA up ext=$ext")
    }
    override fun onModTap(scancode: Int, ext: Boolean) = withInput { it.tapKey(scancode, ext) }
    override fun onUnicode(codePoint: Int) = withInput { it.unicode(codePoint) }
    override fun onMove(dx: Int, dy: Int) = withInput { it.move(dx, dy) }
    override fun onTap(btn: String) = withInput { it.tap(button(btn)) }
    override fun onButton(btn: String, down: Boolean) = withInput { it.button(button(btn), down) }
    override fun onScroll(dx: Int, dy: Int) = withInput { it.wheel(dx, dy) }
    override fun onZoom(factor: Float) { onLocalZoom?.invoke(factor) }
    override fun onZoomEnd() { onLocalZoomEnd?.invoke() }
    var onLocalZoom: ((Float) -> Unit)? = null
    var onLocalZoomEnd: (() -> Unit)? = null
    private fun button(name: String) = if (name == "right") 2 else 1

    fun desktopTouch(event: MotionEvent, width: Int, height: Int, desktopWidth: Int, desktopHeight: Int): Boolean {
        if (!settings.displayTouch || !available || width <= 0 || height <= 0) return false
        val kind = event.actionMasked
        val mouse = event.isFromSource(android.view.InputDevice.SOURCE_MOUSE)
        if (!mouse && kind == MotionEvent.ACTION_DOWN) desktopPointer = event.getPointerId(0)
        val index = if (mouse) 0 else event.findPointerIndex(desktopPointer)
        if (index < 0 && kind != MotionEvent.ACTION_CANCEL) return false
        withInput {
            if (index >= 0 && kind != MotionEvent.ACTION_CANCEL) {
                it.position(DesktopSize.coordinate(event.getX(index), width, desktopWidth),
                    DesktopSize.coordinate(event.getY(index), height, desktopHeight))
            }
            when {
                kind == MotionEvent.ACTION_CANCEL -> {
                    desktopPointer = -1
                    it.button(1, false)
                    it.button(2, false)
                }
                mouse && (kind == MotionEvent.ACTION_BUTTON_PRESS || kind == MotionEvent.ACTION_BUTTON_RELEASE) -> {
                    val button = when (event.actionButton) {
                        MotionEvent.BUTTON_PRIMARY -> 1
                        MotionEvent.BUTTON_SECONDARY -> 2
                        else -> 0
                    }
                    if (button != 0) it.button(button, kind == MotionEvent.ACTION_BUTTON_PRESS)
                }
                mouse && kind == MotionEvent.ACTION_SCROLL ->
                    it.wheel((event.getAxisValue(MotionEvent.AXIS_HSCROLL) * 120).toInt(),
                        (event.getAxisValue(MotionEvent.AXIS_VSCROLL) * 120).toInt())
                !mouse && kind == MotionEvent.ACTION_DOWN -> it.button(1, true)
                !mouse && (kind == MotionEvent.ACTION_UP || kind == MotionEvent.ACTION_POINTER_UP) &&
                    event.getPointerId(event.actionIndex) == desktopPointer -> {
                    desktopPointer = -1
                    it.button(1, false)
                }
            }
        }
        return true
    }

    fun release() {
        keyboard.cancelPendingInput()
        touchpad.cancelPendingInput()
        source?.close()
        source = null
        desktopPointer = -1
    }

    private fun withInput(action: (InputDispatcher.Source) -> Unit) {
        if (!available) return
        // Another surface (W2IN or Legacy TCP) may have taken ownership.
        val input = source?.takeIf { it.ownsInput() } ?: HostRuntime.acquirePanel()?.also { source = it }
        showStatus(input == null)
        if (input != null) action(input)
    }
}
