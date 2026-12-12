// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import android.content.Context
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.LinearLayout
import dev.swingrdp.app.R
import kotlin.math.abs

/** In-process controls for the remote desktop. External APKs remain separate Android apps. */
internal class InputPane(context: Context) : LinearLayout(context) {
    private var source: InputDispatcher.Source? = null
    private var available = false
    private val hint = context.label("接続すると操作できます", 12f, R.color.text_muted)
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var moved = false
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    init {
        orientation = VERTICAL
        background = context.box(R.color.input_bg, R.color.border_alt)
        val edge = context.dp(8)
        setPadding(edge, edge, edge, edge)
        addView(context.label("入力パネル", 16f))
        addView(hint)

        val keys = LinearLayout(context)
        listOf(Triple("Esc", 1, false), Triple("Tab", 15, false), Triple("Enter", 28, false),
            Triple("←", 75, true), Triple("→", 77, true)).forEach { (label, code, extended) ->
            keys.addWeighted(context.action(label) { withInput { it.tapKey(code, extended) } })
        }
        addView(keys)

        val pad = context.label("タッチパッド", 16f, R.color.text_muted).apply {
            gravity = android.view.Gravity.CENTER
            background = context.box(R.color.touch_bg, R.color.border_alt, 10)
            isClickable = true
            setOnClickListener { withInput { it.tap(1) } }
            setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.x; downY = event.y; lastX = event.x; lastY = event.y; moved = false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (abs(event.x - downX) > slop || abs(event.y - downY) > slop) moved = true
                        if (moved) {
                            val dx = (event.x - lastX).toInt()
                            val dy = (event.y - lastY).toInt()
                            if (dx != 0 || dy != 0) withInput { it.move(dx, dy) }
                        }
                        lastX = event.x; lastY = event.y
                    }
                    MotionEvent.ACTION_UP -> if (!moved) view.performClick()
                }
                true
            }
        }
        addView(pad, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        val buttons = LinearLayout(context)
        buttons.addWeighted(context.action("左クリック") { withInput { it.tap(1) } })
        buttons.addWeighted(context.action("右クリック") { withInput { it.tap(2) } })
        addView(buttons)
    }

    fun connected(value: Boolean) {
        available = value
        if (!value) release()
        hint.text = if (value) "ドラッグで移動、タップでクリック" else "接続すると操作できます"
    }

    fun release() { source?.close(); source = null }

    private fun withInput(action: (InputDispatcher.Source) -> Unit) {
        if (!available) return
        val input = source ?: HostRuntime.acquirePanel()?.also { source = it }
        if (input == null) hint.text = "外部Inputが接続中です"
        else {
            hint.text = "ドラッグで移動、タップでクリック"
            action(input)
        }
    }
}
