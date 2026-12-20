// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

/** Coordinates shared with transparent landscape Inputs. */
internal data class LandscapeOverlay(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    companion object {
        fun resolve(width: Int, height: Int, enabled: Boolean, hinge: Boolean, density: Float): LandscapeOverlay? {
            if (!enabled || hinge || height <= 0 || width <= height) return null
            val left = maxOf(width * 11 / 100, (60 * density).toInt())
            val right = minOf(width * 82 / 100, width - (97 * density).toInt())
            val inset = maxOf(height * 11 / 100, (34 * density).toInt())
            if (left >= right || inset * 2 >= height) return null
            return LandscapeOverlay(left, inset, right, height - inset)
        }
    }
}
