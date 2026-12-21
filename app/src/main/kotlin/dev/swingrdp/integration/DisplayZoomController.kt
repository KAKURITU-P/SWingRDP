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

internal data class ZoomPoint(val x: Float, val y: Float)

/**
 * Local Display magnification independent of the RDP session.
 *
 * Four rectangles are kept distinct:
 * - the base image fitted into the logical Display pane at 1x;
 * - the transformed image rectangle actually drawn;
 * - the full workspace where drawing is allowed;
 * - the visible Display area not covered by the Input pane.
 *
 * Scale and origin are the single source used by the Surface, cursor overlay
 * and coordinate conversion.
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
    private var visible: ZoomRect? = null
    private var bottomClearance = 0f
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

    fun visibleRect(): ZoomRect? = visible

    /** Maps normalized image coordinates (0..1) to display coordinates. */
    fun displayPoint(normalizedX: Float, normalizedY: Float): ZoomPoint? {
        val rect = imageRect() ?: return null
        return ZoomPoint(
            rect.left + normalizedX.coerceIn(0f, 1f) * rect.width,
            rect.top + normalizedY.coerceIn(0f, 1f) * rect.height,
        )
    }

    /** Maps display coordinates back to normalized image coordinates. */
    fun normalizedPoint(displayX: Float, displayY: Float): ZoomPoint? {
        val rect = imageRect() ?: return null
        if (rect.width <= 0f || rect.height <= 0f) return null
        return ZoomPoint(
            ((displayX - rect.left) / rect.width).coerceIn(0f, 1f),
            ((displayY - rect.top) / rect.height).coerceIn(0f, 1f),
        )
    }

    /** Recomputes bounds after a layout, rotation, Fold or split change. */
    fun configure(
        base: ZoomRect,
        viewport: ZoomRect,
        visible: ZoomRect = viewport,
        bottomClearance: Float = 0f,
    ): ZoomState {
        require(base.isValid) { "invalid base rectangle" }
        require(viewport.isValid) { "invalid viewport" }
        require(visible.isValid) { "invalid visible rectangle" }
        val first = this.base == null
        this.base = base
        this.viewport = viewport
        this.visible = visible
        this.bottomClearance = bottomClearance.coerceIn(0f, visible.height / 4f)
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
        if (scale <= minScale + EPSILON) return state()
        if (!dx.isFinite() || !dy.isFinite()) return state()
        left += dx
        top += dy
        clamp()
        return state()
    }

    /**
     * One combined pinch+pan step. The image point under [previousFocusX/Y]
     * moves to [focusX/Y] exactly once; scale and focus movement are not
     * applied twice.
     */
    fun transformBy(
        factor: Float,
        focusX: Float,
        focusY: Float,
        previousFocusX: Float,
        previousFocusY: Float,
    ): ZoomState {
        if (!factor.isFinite() || factor <= 0f || base == null) return state()
        if (!focusX.isFinite() || !focusY.isFinite() ||
            !previousFocusX.isFinite() || !previousFocusY.isFinite()
        ) {
            return state()
        }
        val next = (scale * factor).coerceIn(minScale, maxScale)
        if (next <= minScale + EPSILON) return reset()
        val ratio = next / scale
        left = focusX - (previousFocusX - left) * ratio
        top = focusY - (previousFocusY - top) * ratio
        scale = next
        clamp()
        return state()
    }

    /**
     * Moves the image by the minimum amount needed to keep the cursor inside
     * the visible Display area with [margin]. The remote cursor position is not
     * changed; only the local origin moves. At 1x follow is disabled.
     */
    fun followCursor(cursorX: Float, cursorY: Float, margin: Float): ZoomState {
        if (scale <= minScale + EPSILON) return state()
        if (!cursorX.isFinite() || !cursorY.isFinite()) return state()
        val area = visible ?: return state()
        val safeMargin = margin.coerceAtLeast(bottomClearance)
        val safe = if (area.width > safeMargin * 2f && area.height > safeMargin * 2f) {
            ZoomRect(
                area.left + safeMargin,
                area.top + safeMargin,
                area.right - safeMargin,
                area.bottom - safeMargin,
            )
        } else {
            area
        }
        val dx = when {
            cursorX < safe.left -> safe.left - cursorX
            cursorX > safe.right -> safe.right - cursorX
            else -> 0f
        }
        val dy = when {
            cursorY < safe.top -> safe.top - cursorY
            cursorY > safe.bottom -> safe.bottom - cursorY
            else -> 0f
        }
        if (dx == 0f && dy == 0f) return state()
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
        val area = visible ?: viewport ?: return
        val width = origin.width * scale
        val height = origin.height * scale
        left = if (width <= area.width) {
            left.coerceIn(area.left, area.right - width)
        } else {
            left.coerceIn(area.right - width, area.left)
        }
        val bottom = area.bottom - if (isDefault) 0f else bottomClearance
        top = if (height <= bottom - area.top) {
            top.coerceIn(area.top, bottom - height)
        } else {
            top.coerceIn(bottom - height, area.top)
        }
    }

    private companion object {
        const val EPSILON = 0.0001f
    }
}
