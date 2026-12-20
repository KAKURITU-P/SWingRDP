// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.view.animation.LinearInterpolator
import dev.swingrdp.app.R

/**
 * Small visual guide for the Android Back gesture from either screen edge.
 * It uses the host's existing colours and does not send input.
 */
internal class SwipeTutorialView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.border_alt)
        style = Paint.Style.STROKE
        strokeWidth = dp(1.5f)
    }
    private val arrow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.accent)
        style = Paint.Style.STROKE
        strokeWidth = dp(4f)
        strokeCap = Paint.Cap.ROUND
    }
    private val finger = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.accent)
        style = Paint.Style.FILL
    }
    private val frame = RectF()
    private var phase = 0f
    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 2400L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            phase = it.animatedValue as Float
            invalidate()
        }
    }

    init {
        minimumHeight = dp(112f).toInt()
        isSaveEnabled = false
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!animator.isStarted) animator.start()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val inset = dp(8f)
        frame.set(inset, inset, width - inset, height - inset)
        canvas.drawRoundRect(frame, dp(12f), dp(12f), border)
        val centerY = height / 2f
        val span = width * 0.25f
        val edge = inset + dp(12f)
        val leftPhase = (phase / 0.5f).coerceIn(0f, 1f)
        val rightPhase = ((phase - 0.5f) / 0.5f).coerceIn(0f, 1f)
        drawSwipe(canvas, edge, centerY, edge + span * smooth(leftPhase),
            leftPhase < 1f || phase < 0.5f, rightward = true)
        drawSwipe(canvas, width - edge, centerY, width - edge - span * smooth(rightPhase),
            rightPhase < 1f || phase >= 0.5f, rightward = false)
    }

    private fun drawSwipe(
        canvas: Canvas,
        fromX: Float,
        y: Float,
        toX: Float,
        active: Boolean,
        rightward: Boolean,
    ) {
        val alpha = if (active) 255 else 70
        arrow.alpha = alpha
        finger.alpha = alpha
        canvas.drawLine(fromX, y, toX, y, arrow)
        val head = dp(7f)
        val direction = if (rightward) 1f else -1f
        canvas.drawLine(toX, y, toX - head * direction, y - head, arrow)
        canvas.drawLine(toX, y, toX - head * direction, y + head, arrow)
        canvas.drawCircle(toX, y, dp(9f), finger)
    }

    private fun smooth(value: Float): Float = value * value * (3f - 2f * value)

    private fun dp(value: Float): Float = value * density
}
