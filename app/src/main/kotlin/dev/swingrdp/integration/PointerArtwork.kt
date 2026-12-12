// SPDX-License-Identifier: Apache-2.0
// Adapted from WingRDP CursorOverlayView.kt at f2656aa0c01b873eceffe755f3270c03134f9019.
package dev.swingrdp.integration

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path

internal object PointerArtwork {
        private const val MAX_CURSOR_DIMENSION = 512

    /** native 側で RGBA32 に正規化されたカーソルデータからビットマップを構築する */
    fun buildCursor(rgba: ByteArray, w: Int, h: Int): Bitmap? {
        if (w <= 0 || h <= 0 || w > MAX_CURSOR_DIMENSION || h > MAX_CURSOR_DIMENSION)
            return null
        val pixelCount = w * h
        if (rgba.size < pixelCount * 4) return null
        val px = IntArray(pixelCount)
        for (i in 0 until pixelCount) {
            val off = i * 4
            val r = rgba[off].toInt() and 0xFF
            val g = rgba[off + 1].toInt() and 0xFF
            val b = rgba[off + 2].toInt() and 0xFF
            val a = rgba[off + 3].toInt() and 0xFF
            px[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
        }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.setPixels(px, 0, w, 0, 0, w, h)
        return bmp
    }

    /** 標準矢印カーソル（白塗り＋黒縁）を生成する */
    fun defaultArrow(): Bitmap {
        val w = 28
        val h = 36
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val path = Path().apply {
            moveTo(1f, 1f)
            lineTo(1f, 25f)
            lineTo(8f, 19f)
            lineTo(11f, 31f)
            lineTo(14f, 30f)
            lineTo(11f, 18f)
            lineTo(19f, 17f)
            close()
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
        }
        canvas.drawPath(path, fill)
        canvas.drawPath(path, stroke)
        return bmp
    }
}
