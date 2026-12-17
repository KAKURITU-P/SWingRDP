// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

internal data class ZoomRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val isValid: Boolean get() = width > 0f && height > 0f
}

internal data class ZoomState(val scale: Float, val left: Float, val top: Float)

/**
 * Local Display magnification independent of the RDP session.
 *
 * The base rectangle is the normal aspect-fitted image inside the logical
 * Display pane. The viewport is the full workspace expressed in Display-pane
 * coordinates, so the image may grow behind the Input pane or off the pane.
 * Scale and origin are the single source used by the Surface, cursor overlay
 * and touch mapping (touch uses the transformed view dimensions).
 *
 * It has no Android dependency so a future Runtime API can reuse it after the
 * permission and session checks are added.
 */
internal class DisplayZoomController(
    private val minScale: Float = 1f,
    private val maxScale: Float = 5f,
) {
    private var base: ZoomRect? = null
    private var viewport: ZoomRect? = null
    private var scale = minScale
    private var left = 0f
    private var top = 0f

    val minimumScale: Float get() = minScale
    val maximumScale: Float get() = maxScale
    val isDefault: Boolean get() = kotlin.math.abs(scale - minScale) < EPSILON

    fun state(): ZoomState = ZoomState(scale, left, top)

    fun imageRect(): ZoomRect? {
        val origin = base ?: return null
        return ZoomRect(left, top, left + origin.width * scale, top + origin.height * scale)
    }

    /** Recomputes bounds after a layout, rotation, Fold or split change. */
    fun configure(base: ZoomRect, viewport: ZoomRect): ZoomState {
        require(base.isValid) { "invalid base rectangle" }
        require(viewport.isValid) { "invalid viewport" }
        val first = this.base == null
        this.base = base
        this.viewport = viewport
        if (first || scale <= minScale + EPSILON) {
            reset()
        } else {
            clamp()
        }
        return state()
    }

    /** Restores a state saved across Activity recreation, then clamps it. */
    fun restore(saved: ZoomState): ZoomState {
        scale = saved.scale.coerceIn(minScale, maxScale)
        left = saved.left
        top = saved.top
        if (scale <= minScale + EPSILON) reset() else clamp()
        return state()
    }

    /** Relative zoom around a point in the same coordinates as [imageRect]. */
    fun zoomBy(factor: Float, focusX: Float, focusY: Float): ZoomState {
        if (!factor.isFinite() || factor <= 0f || base == null) return state()
        val next = (scale * factor).coerceIn(minScale, maxScale)
        if (next <= minScale + EPSILON) return reset()
        val ratio = next / scale
        left = focusX - (focusX - left) * ratio
        top = focusY - (focusY - top) * ratio
        scale = next
        clamp()
        return state()
    }

    fun panBy(dx: Float, dy: Float): ZoomState {
        if (!dx.isFinite() || !dy.isFinite()) return state()
        left += dx
        top += dy
        clamp()
        return state()
    }

    fun reset(): ZoomState {
        scale = minScale
        left = base?.left ?: 0f
        top = base?.top ?: 0f
        return state()
    }

    /** A gesture that ends near scale 1 snaps back to the normal view. */
    fun finish(): ZoomState =
        if (scale <= minScale + 0.01f) reset() else state()

    private fun clamp() {
        val origin = base ?: return
        val area = viewport ?: return
        val width = origin.width * scale
        val height = origin.height * scale
        left = if (width <= area.width) {
            left.coerceIn(area.left, area.right - width)
        } else {
            left.coerceIn(area.right - width, area.left)
        }
        top = if (height <= area.height) {
            top.coerceIn(area.top, area.bottom - height)
        } else {
            top.coerceIn(area.bottom - height, area.top)
        }
    }

    private companion object {
        const val EPSILON = 0.0001f
    }
}
