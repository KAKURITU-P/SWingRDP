// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import android.content.Context
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector

/**
 * Display-side gesture detection only. It reports zoom, pan and reset commands;
 * [DisplayZoomController] owns the transform and bounds.
 */
internal class DisplayZoomGesture(
    context: Context,
    private val listener: Listener,
) {
    interface Listener {
        fun onZoom(factor: Float, focusX: Float, focusY: Float)
        fun onPan(dx: Float, dy: Float)
        fun onReset()
        fun onGestureEnd()
    }

    private val scale = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            listener.onZoom(detector.scaleFactor, detector.focusX, detector.focusY)
            return true
        }
    })
    private val taps = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(event: MotionEvent): Boolean {
            listener.onReset()
            return true
        }
    })
    private var tracking = false
    private var gesturing = false
    private var lastX = 0f
    private var lastY = 0f

    fun onTouchEvent(event: MotionEvent): Boolean {
        var handled = scale.onTouchEvent(event)
        if (taps.onTouchEvent(event)) handled = true
        if (event.pointerCount >= 2) {
            val x = (event.getX(0) + event.getX(1)) / 2f
            val y = (event.getY(0) + event.getY(1)) / 2f
            if (tracking && event.actionMasked == MotionEvent.ACTION_MOVE) {
                listener.onPan(x - lastX, y - lastY)
            }
            lastX = x
            lastY = y
            tracking = true
            gesturing = true
            handled = true
        } else {
            tracking = false
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> endGesture()
            MotionEvent.ACTION_POINTER_UP -> if (event.pointerCount <= 2) endGesture()
        }
        return handled
    }

    fun cancel() {
        tracking = false
        endGesture()
    }

    private fun endGesture() {
        if (!gesturing) return
        gesturing = false
        tracking = false
        listener.onGestureEnd()
    }
}
