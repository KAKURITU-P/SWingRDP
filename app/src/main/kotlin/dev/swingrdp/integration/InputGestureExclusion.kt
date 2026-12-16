// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

/**
 * Geometry for Android's System Gesture Exclusion API.
 *
 * Only screen-edge strips covered by the logical Input pane are requested;
 * the internal Display/Input split boundary is never excluded. Android honors
 * at most 200dp of exclusion per edge, so a taller Input pane is represented
 * by a centred 200dp band.
 */
internal object InputGestureExclusion {
    const val MAX_EDGE_LENGTH_DP = 200

    data class EdgeBand(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width: Int get() = right - left
        val height: Int get() = bottom - top
    }

    /**
     * Exclusion is only valid while the Activity is resumed, the session is
     * visible, the Input pane is shown outside its menu, and bounds exist.
     */
    fun shouldApply(
        resumed: Boolean,
        enabled: Boolean,
        rdpActive: Boolean,
        workspaceVisible: Boolean,
        inputPaneVisible: Boolean,
        inputMenuShown: Boolean,
        hasBounds: Boolean,
    ): Boolean = resumed && enabled && rdpActive && workspaceVisible &&
        inputPaneVisible && !inputMenuShown && hasBounds

    fun bands(
        inputLeft: Int,
        inputTop: Int,
        inputRight: Int,
        inputBottom: Int,
        windowWidth: Int,
        edgeTolerance: Int,
        stripWidth: Int,
        maxEdgeLength: Int,
    ): List<EdgeBand> {
        if (inputRight <= inputLeft || inputBottom <= inputTop ||
            windowWidth <= 0 || stripWidth <= 0
        ) {
            return emptyList()
        }
        val height = inputBottom - inputTop
        val bandHeight = minOf(height, maxEdgeLength.coerceAtLeast(1))
        val bandTop = inputTop + (height - bandHeight) / 2
        val bandBottom = bandTop + bandHeight
        val left = inputLeft.coerceIn(0, windowWidth)
        val right = inputRight.coerceIn(0, windowWidth)
        val result = mutableListOf<EdgeBand>()
        if (left <= edgeTolerance) {
            result += EdgeBand(0, bandTop, minOf(stripWidth, windowWidth), bandBottom)
        }
        if (right >= windowWidth - edgeTolerance) {
            result += EdgeBand(maxOf(0, windowWidth - stripWidth), bandTop, windowWidth, bandBottom)
        }
        return result.distinct()
    }
}
