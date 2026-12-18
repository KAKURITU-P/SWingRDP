// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 かくりつ（確率P） (WingRDP upstream portions)
// Adapted from KAKURITU-P/WingRDP input-pad at f2656aa0c01b873eceffe755f3270c03134f9019.
package dev.swingrdp.integration
import dev.swingrdp.app.R

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration


class KeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    interface Listener {
        /** [printed] はキーに印字された文字（無ければ null） */
        fun onKey(scancode: Int, mods: Mods, ext: Boolean, printed: Char?)
        fun onUnicode(codePoint: Int)

        fun onModTap(scancode: Int, ext: Boolean)
    }

    var listener: Listener? = null
    var touchDelegate: ((MotionEvent) -> Boolean)? = null


    fun toggleFnMode() {
        cancelRepeat()
        fnMode = !fnMode
        symbolMode = false
        pressedRow = -1
        pressedCol = -1
        invalidate()
    }

    fun isFnMode(): Boolean = fnMode

    private val mods = Mods()
    private var fnMode = false
    private var symbolMode = false

    private val handler = Handler(Looper.getMainLooper())
    private var pressedRow = -1
    private var pressedCol = -1
    private var repeatRunnable: Runnable? = null
    private var symRunnable: Runnable? = null
    private var symFired = false

    // ---- 謠冗判 ----
    private val bgPaint = Paint().apply { color = context.getColor(R.color.wing_pad_input_bg) }
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.wing_pad_key) }
    private val keyPressedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.wing_pad_key_pressed) }
    private val modifierPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.wing_pad_key_modifier) }
    private val modifierOnPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.wing_pad_key_modifier_on) }
    private val capsOnPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.wing_pad_key_accent) }
    private val enterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.wing_pad_key_accent) }
    private val fnOnPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.wing_pad_key_fn) }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.wing_pad_key_border)
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.wing_pad_key_text)
        textSize = 32f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT
    }
    private val rect = RectF()
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.wing_pad_key_text_muted)
        textSize = LABEL_HINT_SIZE
        textAlign = Paint.Align.LEFT
    }

    /** "jis" / "us" override the device locale; "" follows the device setting. */
    var keyboardLayout: String = ""
        set(value) {
            field = value
            invalidate()
        }

    private val isJapaneseLayout: Boolean
        get() = when (keyboardLayout) {
            "jis" -> true
            "us" -> false
            else -> context.resources.configuration.locales[0].language == "ja"
        }
    private val rows get() = KeyLayout.rows(fnMode, symbolMode, isJapaneseLayout)
    private var capsLockOn = false

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
        val rowCount = rows.size
        val rowH = height.toFloat() / rowCount
        val w = width.toFloat()

        for (r in 0 until rowCount) {
            val defs = rows[r]
            val totalWeight = defs.sumOf { it.weight.toDouble() }.toFloat()
            var x = 0f
            val top = r * rowH
            for (c in defs.indices) {
                val key = defs[c]
                val kw = key.weight / totalWeight * w
                if (key.scancode < 0 && key.unicodeCodePoint == null) {
                    x += kw
                    continue
                }
                val isPressed = r == pressedRow && c == pressedCol
                rect.set(x + 1, top + 1, x + kw - 1, top + rowH - 1)

                val paint = when {
                    (key.isFnToggle && fnMode) || (key.isSymbolToggle && symbolMode) -> fnOnPaint
                    key.isModifier && modifierOn(key) -> modifierOnPaint
                    isPressed -> keyPressedPaint
                    key.scancode == CAPS_LOCK_SCANCODE && capsLockOn -> capsOnPaint
                    key.scancode == ENTER_SCANCODE -> enterPaint
                    key.isModifier -> modifierPaint
                    else -> keyPaint
                }
                canvas.drawRoundRect(rect, 6f, 6f, paint)
                canvas.drawRoundRect(rect, 6f, 6f, strokePaint)

                val cx = x + kw / 2
                val cy = top + rowH / 2 - (labelPaint.descent() + labelPaint.ascent()) / 2
                if (!fnMode) {
                    val sym = key.symLabel
                    if (sym != null) {
                        hintPaint.textSize = LABEL_HINT_SIZE
                        val ht = hintPaint.measureText(sym)
                        val hmaxW = kw - 12f
                        if (hmaxW > 0 && ht > hmaxW)
                            hintPaint.textSize = LABEL_HINT_SIZE * hmaxW / ht
                        canvas.drawText(sym, x + 8f, top + rowH * 0.3f, hintPaint)
                    }
                }
                val keyLabel = key.label
                labelPaint.textSize = LABEL_BASE_SIZE
                val tw = labelPaint.measureText(keyLabel)
                val maxW = kw - 10f
                if (maxW > 0 && tw > maxW) {
                    val shrunk = LABEL_BASE_SIZE * maxW / tw
                    labelPaint.textSize = if (shrunk < LABEL_MIN_SIZE) LABEL_MIN_SIZE else shrunk
                }
                canvas.drawText(keyLabel, cx, cy, labelPaint)
                x += kw
            }
        }
    }

    private fun modifierOn(key: KeyDef): Boolean = when (key.scancode) {
        0x1D -> mods.ctrl
        0x2A -> mods.shift
        0x38 -> mods.alt
        0x5B -> mods.win
        else -> false
    }

    private fun keyAt(x: Float, y: Float): Pair<Int, Int> {
        val rowCount = rows.size
        val rowH = height.toFloat() / rowCount
        val w = width.toFloat()
        var bestRow = 0
        var bestCol = 0
        var bestD2 = Float.MAX_VALUE

        for (r in 0 until rowCount) {
            val defs = rows[r]
            val totalWeight = defs.sumOf { it.weight.toDouble() }.toFloat()
            var left = 0f
            val top = r * rowH
            val bottom = top + rowH
            for (c in defs.indices) {
                val key = defs[c]
                val kw = key.weight / totalWeight * w
                val right = left + kw
                val isSpacer = key.scancode < 0 && key.unicodeCodePoint == null
                if (!isSpacer) {
                    val dx = when {
                        x < left -> left - x
                        x > right -> x - right
                        else -> 0f
                    }
                    val dy = when {
                        y < top -> top - y
                        y > bottom -> y - bottom
                        else -> 0f
                    }
                    val d2 = dx * dx + dy * dy
                    if (d2 < bestD2) {
                        bestD2 = d2
                        bestRow = r
                        bestCol = c
                    }
                }
                left = right
            }
        }
        return bestRow to bestCol
    }

    private var delegatePointerId = -1
    private var pendingSpacePointerId = -1
    private var pendingSpaceX = 0f
    private var pendingSpaceY = 0f
    private var recentNonSpaceTap = false
    private val touchSlop by lazy { ViewConfiguration.get(context).scaledTouchSlop.toFloat() }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val idx = if (event.actionMasked == MotionEvent.ACTION_DOWN) 0 else event.actionIndex
                val pid = event.getPointerId(idx)
                if (delegatePointerId != -1 || pendingSpacePointerId != -1) return true

                val hit = keyAt(event.getX(idx), event.getY(idx))
                val key = rows.getOrNull(hit.first)?.getOrNull(hit.second)
                if (event.actionMasked == MotionEvent.ACTION_DOWN &&
                    !recentNonSpaceTap && key?.scancode == SPACE_SCANCODE &&
                    touchDelegate != null
                ) {
                    setPressed(hit)
                    cancelRepeat()
                    cancelSym()
                    symFired = false
                    pendingSpacePointerId = pid
                    pendingSpaceX = event.getX(idx)
                    pendingSpaceY = event.getY(idx)
                    scheduleRepeat()
                    return true
                }

                setPressed(hit)
                cancelRepeat()
                cancelSym()
                symFired = false
                val pressedKey = currentKey() ?: return true
                if (pressedKey.scancode >= 0 && pressedKey.scancode != CAPS_LOCK_SCANCODE &&
                    !pressedKey.isModifier && !pressedKey.isFnToggle && !pressedKey.isSymbolToggle) {
                    if (pressedKey.symLabel != null) scheduleSym() else scheduleRepeat()
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (delegatePointerId != -1) return dispatchToTouchpad(event)
                if (pendingSpacePointerId != -1) {
                    val idx = event.findPointerIndex(pendingSpacePointerId)
                    if (idx >= 0) {
                        val dx = event.getX(idx) - pendingSpaceX
                        val dy = event.getY(idx) - pendingSpaceY
                        if (dx * dx + dy * dy > touchSlop * touchSlop) {
                            pendingSpacePointerId = -1
                            setPressed(-1, -1)
                            delegatePointerId = event.getPointerId(idx)
                            recentNonSpaceTap = false
                            val down = MotionEvent.obtain(
                                event.downTime, event.eventTime, MotionEvent.ACTION_DOWN,
                                pendingSpaceX, pendingSpaceY + height.toFloat(), 0
                            )
                            try { touchDelegate?.invoke(down) } finally { down.recycle() }
                            return dispatchToTouchpad(event)
                        }
                    }
                    return true
                }
                val p = keyAt(event.x, event.y)
                if (p.first != pressedRow || p.second != pressedCol) {
                    setPressed(p)
                    cancelRepeat()
                    cancelSym()
                    symFired = false
                    val key = currentKey()
                    if (key != null && key.scancode >= 0 && key.scancode != CAPS_LOCK_SCANCODE &&
                        !key.isModifier && !key.isFnToggle && !key.isSymbolToggle) {
                        if (key.symLabel != null) scheduleSym() else scheduleRepeat()
                    }
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val pid = event.getPointerId(event.actionIndex)
                if (delegatePointerId != -1 && pid == delegatePointerId) {
                    val handled = dispatchToTouchpad(event)
                    delegatePointerId = -1
                    return handled
                }
                if (pendingSpacePointerId != -1 && pid == pendingSpacePointerId) {
                    pendingSpacePointerId = -1
                    return handleKeyRelease(isCancel = false)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (delegatePointerId != -1) {
                    val handled = dispatchToTouchpad(event)
                    delegatePointerId = -1
                    return handled
                }
                if (pendingSpacePointerId != -1) {
                    pendingSpacePointerId = -1
                }
                return handleKeyRelease(isCancel = event.actionMasked == MotionEvent.ACTION_CANCEL)
            }
        }
        return true
    }

    private fun handleKeyRelease(isCancel: Boolean): Boolean {
        val key = currentKey()
        cancelRepeat()
        cancelSym()
        pressedRow = -1
        pressedCol = -1
        if (!isCancel && key != null && !symFired) {
            InputHaptics.key(this)
            recentNonSpaceTap = key.scancode != SPACE_SCANCODE
            onKeyReleased(key)
        } else if (!isCancel) {
            recentNonSpaceTap = false
        }
        symFired = false
        invalidate()
        return true
    }

    private fun dispatchToTouchpad(event: MotionEvent): Boolean {
        val delegate = touchDelegate ?: return false
        val mapped = MotionEvent.obtain(event)
        mapped.offsetLocation(0f, height.toFloat())
        return try {
            delegate(mapped)
        } finally {
            mapped.recycle()
        }
    }

    private fun setPressed(row: Int, col: Int) {
        pressedRow = row
        pressedCol = col
        invalidate()
    }

    private fun setPressed(p: Pair<Int, Int>) {
        setPressed(p.first, p.second)
    }

    private fun currentKey(): KeyDef? {
        if (pressedRow < 0) return null
        return rows[pressedRow].getOrNull(pressedCol)
    }

    private fun onKeyReleased(key: KeyDef) {
        when {
            key.isFnToggle -> {
                fnMode = !fnMode
                symbolMode = false
            }
            key.isSymbolToggle -> {
                symbolMode = !symbolMode
                fnMode = false
            }
            key.isModifier -> {
                val wasOn = modifierOn(key)
                when (key.scancode) {
                    0x1D -> mods.ctrl = !mods.ctrl
                    0x2A -> mods.shift = !mods.shift
                    0x38 -> mods.alt = !mods.alt
                    0x5B -> mods.win = !mods.win
                }
                if (wasOn)
                    listener?.onModTap(key.scancode, key.scancode in KeyLayout.EXT_KEYS)
            }
            key.unicodeCodePoint != null -> {
                listener?.onUnicode(key.unicodeCodePoint)
                mods.shift = false
                mods.alt = false
                mods.win = false
            }
            key.scancode >= 0 -> {
                val ext = key.scancode in KeyLayout.EXT_KEYS
                val sendMods = Mods(
                    ctrl = mods.ctrl,
                    shift = mods.shift || key.tapShift,
                    alt = mods.alt,
                    win = mods.win,
                )
                listener?.onKey(key.scancode, sendMods, ext, KeyLayout.printedChar(key.label, sendMods.shift))
                if (key.scancode == CAPS_LOCK_SCANCODE) capsLockOn = !capsLockOn
                mods.shift = false
                mods.alt = false
                mods.win = false
            }
        }
        invalidate()
    }


    private fun scheduleRepeat() {
        val key = currentKey() ?: return
        if (key.noRepeat) return
        val sc = key.scancode
        val r = object : Runnable {
            override fun run() {
                val cur = currentKey()
                if (cur != null && cur.scancode == sc && pressedRow >= 0) {
                    listener?.onKey(sc, mods, sc in KeyLayout.EXT_KEYS, KeyLayout.printedChar(cur.label, mods.shift))
                    handler.postDelayed(this, REPEAT_INTERVAL)
                }
            }
        }
        handler.postDelayed(r, REPEAT_DELAY)
        repeatRunnable = r
    }

    private fun cancelRepeat() {
        repeatRunnable?.let { handler.removeCallbacks(it) }
        repeatRunnable = null
    }


    private fun scheduleSym() {
        val key = currentKey() ?: return
        val symSc = key.symSc
        val symShift = key.symShift
        val ext = symSc in KeyLayout.EXT_KEYS
        val baseSc = key.scancode
        val r = Runnable {
            val cur = currentKey()
            if (cur != null && cur.scancode == baseSc && pressedRow >= 0) {
                InputHaptics.longPress(this)
                symFired = true
                listener?.onKey(
                    symSc, Mods(shift = symShift), ext,
                    KeyLayout.printedChar(key.symLabel ?: "", false),
                )
                mods.shift = false
                mods.alt = false
                mods.win = false
                invalidate()
            }
        }
        handler.postDelayed(r, SYM_LONG_PRESS)
        symRunnable = r
    }

    private fun cancelSym() {
        symRunnable?.let { handler.removeCallbacks(it) }
        symRunnable = null
    }

    fun cancelPendingInput() {
        cancelRepeat()
        cancelSym()
        pressedRow = -1
        pressedCol = -1
        delegatePointerId = -1
        pendingSpacePointerId = -1
        invalidate()
    }

    override fun onDetachedFromWindow() {
        cancelRepeat()
        cancelSym()
        super.onDetachedFromWindow()
    }

    companion object {
        private const val REPEAT_DELAY = 400L
        private const val REPEAT_INTERVAL = 50L
        private const val SYM_LONG_PRESS = 300L
        private const val CAPS_LOCK_SCANCODE = 0x3A
        private const val ENTER_SCANCODE = 0x1C
        private const val SPACE_SCANCODE = 0x39
        private const val LABEL_BASE_SIZE = 30f
        private const val LABEL_MIN_SIZE = 24f
        private const val LABEL_HINT_SIZE = 16f
    }
}
