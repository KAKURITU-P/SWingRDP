// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InputGestureExclusionTest {
    private fun bands(
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        width: Int = 2400,
    ) = InputGestureExclusion.bands(
        inputLeft = left,
        inputTop = top,
        inputRight = right,
        inputBottom = bottom,
        windowWidth = width,
        edgeTolerance = 4,
        stripWidth = 64,
        maxEdgeLength = 800,
    )

    @Test
    fun inputOnTheRightOnlyExcludesTheRightScreenEdge() {
        val result = bands(1200, 100, 2400, 900)
        assertEquals(1, result.size)
        assertEquals(InputGestureExclusion.EdgeBand(2336, 100, 2400, 900), result[0])
    }

    @Test
    fun inputOnTheLeftOnlyExcludesTheLeftScreenEdge() {
        val result = bands(0, 100, 1100, 900)
        assertEquals(1, result.size)
        assertEquals(InputGestureExclusion.EdgeBand(0, 100, 64, 900), result[0])
    }

    @Test
    fun inputSpanningTheWidthExcludesBothScreenEdges() {
        val result = bands(0, 100, 2400, 900)
        assertEquals(2, result.size)
        assertEquals(0, result[0].left)
        assertEquals(2400, result[1].right)
    }

    @Test
    fun theInternalSplitBoundaryIsNotExcluded() {
        val result = bands(900, 100, 1800, 900)
        assertTrue(result.isEmpty())
    }

    @Test
    fun tallInputIsLimitedToA200dpBandCenteredOnThePane() {
        val result = bands(0, 100, 1100, 1900)
        assertEquals(1, result.size)
        assertEquals(800, result[0].height)
        assertEquals(100 + (1800 - 800) / 2, result[0].top)
    }

    @Test
    fun shortInputKeepsItsFullHeight() {
        val result = bands(0, 100, 1100, 400)
        assertEquals(300, result[0].height)
        assertEquals(100, result[0].top)
    }

    @Test
    fun invalidBoundsProduceNoExclusion() {
        assertTrue(bands(500, 100, 500, 900).isEmpty())
        assertTrue(bands(0, 500, 1100, 500).isEmpty())
        assertTrue(bands(0, 0, 1100, 900, width = 0).isEmpty())
    }

    @Test
    fun exclusionRequiresResumedSessionAndHiddenMenu() {
        fun allowed(
            resumed: Boolean = true,
            enabled: Boolean = true,
            rdpActive: Boolean = true,
            workspaceVisible: Boolean = true,
            inputPaneVisible: Boolean = true,
            inputMenuShown: Boolean = false,
            hasBounds: Boolean = true,
        ) = InputGestureExclusion.shouldApply(
            resumed, enabled, rdpActive, workspaceVisible,
            inputPaneVisible, inputMenuShown, hasBounds,
        )

        assertTrue(allowed())
        assertFalse("paused", allowed(resumed = false))
        assertFalse("disabled", allowed(enabled = false))
        assertFalse("no RDP", allowed(rdpActive = false))
        assertFalse("workspace hidden", allowed(workspaceVisible = false))
        assertFalse("input hidden", allowed(inputPaneVisible = false))
        assertFalse("menu shown", allowed(inputMenuShown = true))
        assertFalse("no bounds", allowed(hasBounds = false))
    }

    @Test
    fun theDisplayScreenEdgeIsAvailableForRecoveryGestures() {
        // Input on the left: the right (Display) screen edge must stay usable.
        val result = bands(0, 100, 1100, 900)
        assertTrue(result.none { it.right == 2400 })
        // Input on the right: the left (Display) screen edge must stay usable.
        val other = bands(1300, 100, 2400, 900)
        assertTrue(other.none { it.left == 0 })
    }
}
