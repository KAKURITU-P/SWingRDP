// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import android.content.Context
import android.graphics.Canvas
import android.graphics.RectF
import android.view.View

/** Draws the server cursor in the same fitted rectangle as the RDP Surface. */
internal class CursorOverlay(context: Context) : View(context) {
    private var pointer: RdpController.Pointer? = null
    private var cursorPixels: ByteArray? = null
    private var cursor: android.graphics.Bitmap? = null
    private var defaultArrow: android.graphics.Bitmap? = null
    private val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)

    fun show(value: RdpController.Pointer?) {
        if (cursorPixels !== value?.rgba()) {
            cursorPixels = value?.rgba()
            cursor = value?.rgba()?.let { PointerArtwork.buildCursor(it, value.cursorWidth(), value.cursorHeight()) }
        }
        pointer = value
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val state = pointer ?: return
        if (!state.visible() || width == 0 || height == 0) return
        val bitmap = cursor ?: (defaultArrow ?: PointerArtwork.defaultArrow().also { defaultArrow = it })
        val sx = width.toFloat() / state.desktopWidth()
        val sy = height.toFloat() / state.desktopHeight()
        val left = (state.x() - state.hotX()) * sx
        val top = (state.y() - state.hotY()) * sy
        canvas.drawBitmap(bitmap, null, RectF(left, top, left + bitmap.width * sx, top + bitmap.height * sy), paint)
    }
}
