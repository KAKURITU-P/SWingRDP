// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

/** Coordinates shared with transparent landscape Inputs. */
internal data class LandscapeOverlay(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    data class Insets(val left: Int, val top: Int, val right: Int, val bottom: Int)

    companion object {
        fun resolve(
            width: Int,
            height: Int,
            enabled: Boolean,
            hinge: Boolean,
            density: Float,
            preferred: Insets? = null,
        ): LandscapeOverlay? {
            if (!enabled || hinge || height <= 0 || width <= height) return null
            val minLeft = maxOf(width * 11 / 100, (60 * density).toInt())
            val maxLeft = maxOf(minLeft, width * 30 / 100)
            val minRight = maxOf(width * 18 / 100, (97 * density).toInt())
            val maxRight = maxOf(minRight, width * 30 / 100)
            val minVertical = maxOf(height * 11 / 100, (34 * density).toInt())
            val maxVertical = maxOf(minVertical, height * 30 / 100)
            val left = (preferred?.left ?: minLeft).coerceIn(minLeft, maxLeft)
            val rightInset = (preferred?.right ?: minRight).coerceIn(minRight, maxRight)
            val top = (preferred?.top ?: minVertical).coerceIn(minVertical, maxVertical)
            val bottomInset = (preferred?.bottom ?: minVertical).coerceIn(minVertical, maxVertical)
            val right = width - rightInset
            val bottom = height - bottomInset
            if (left >= right || top >= bottom) return null
            return LandscapeOverlay(left, top, right, bottom)
        }
    }
}
