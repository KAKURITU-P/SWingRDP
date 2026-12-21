// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DisplayZoomControllerTest {
    private val base = ZoomRect(100f, 100f, 300f, 200f)
    private val viewport = ZoomRect(0f, 0f, 600f, 400f)

    private fun controller() = DisplayZoomController(1f, 5f).apply {
        configure(base, viewport)
    }

    @Test
    fun overlayLeavesBottomClearanceOnlyWhenZoomed() {
        val zoom = DisplayZoomController()
        zoom.configure(base, viewport, base, bottomClearance = 8f)
        assertEquals(base, zoom.imageRect())
        zoom.zoomBy(2f, 200f, 150f)
        assertEquals(150f, zoom.displayPoint(.5f, .5f)!!.y, .01f)
        zoom.followCursor(200f, zoom.imageRect()!!.bottom, 24f)
        assertEquals(192f, zoom.imageRect()!!.bottom, .01f)
        zoom.panBy(0f, 500f)
        assertEquals(100f, zoom.imageRect()!!.top, .01f)
        zoom.panBy(0f, -500f)
        assertEquals(192f, zoom.imageRect()!!.bottom, .01f)
        zoom.reset()
        assertEquals(base, zoom.imageRect())
        zoom.configure(base, viewport, base)
        zoom.zoomBy(2f, 200f, 150f)
        zoom.panBy(0f, -500f)
        assertEquals(200f, zoom.imageRect()!!.bottom, .01f)
    }

    @Test
    fun defaultStateKeepsTheNormalFittedRectangle() {
        val zoom = controller()
        assertTrue(zoom.isDefault)
        assertEquals(ZoomState(1f, 100f, 100f), zoom.state())
        assertEquals(base, zoom.imageRect())
    }

    @Test
    fun zoomKeepsTheFocusPointOverTheSameImagePoint() {
        val zoom = controller()
        val remoteX = 100f
        val remoteY = 50f
        zoom.zoomBy(2f, base.left + remoteX, base.top + remoteY)
        val rect = zoom.imageRect()!!
        assertEquals(2f, zoom.state().scale)
        assertEquals(remoteX, (base.left + remoteX - rect.left) / 2f)
        assertEquals(remoteY, (base.top + remoteY - rect.top) / 2f)
    }

    @Test
    fun scaleIsClampedToMinimumAndMaximum() {
        val zoom = controller()
        assertEquals(5f, zoom.zoomBy(100f, 200f, 150f).scale)
        assertEquals(1f, zoom.zoomBy(0.00001f, 200f, 150f).scale)
        assertTrue(zoom.isDefault)
        assertEquals(1f, zoom.zoomBy(Float.NaN, 200f, 150f).scale)
    }

    @Test
    fun panIsClampedWhenTheImageIsSmallerThanTheViewport() {
        val zoom = controller()
        zoom.zoomBy(2f, 200f, 150f)
        zoom.panBy(-10_000f, -10_000f)
        assertEquals(0f, zoom.state().left)
        assertEquals(0f, zoom.state().top)
        zoom.panBy(10_000f, 10_000f)
        assertEquals(200f, zoom.state().left)
        assertEquals(200f, zoom.state().top)
    }

    @Test
    fun panMustCoverTheViewportWhenTheImageIsLarger() {
        val zoom = controller()
        zoom.zoomBy(5f, 200f, 150f)
        zoom.panBy(10_000f, 10_000f)
        val rect = zoom.imageRect()!!
        assertTrue(rect.left <= viewport.left)
        assertTrue(rect.top <= viewport.top)
        assertTrue(rect.right >= viewport.right)
        assertTrue(rect.bottom >= viewport.bottom)
    }

    @Test
    fun reconfigureForRotationClampsTheExistingZoom() {
        val zoom = controller()
        zoom.zoomBy(2f, 200f, 150f)
        zoom.configure(base, ZoomRect(0f, 0f, 400f, 600f))
        val rect = zoom.imageRect()!!
        assertTrue(rect.left <= 0f)
        assertTrue(rect.right >= 400f)
        assertEquals(2f, zoom.state().scale)
    }

    @Test
    fun resetReturnsToTheWholeView() {
        val zoom = controller()
        zoom.zoomBy(3f, 200f, 150f)
        zoom.panBy(50f, 50f)
        assertEquals(ZoomState(1f, 100f, 100f), zoom.reset())
        assertTrue(zoom.isDefault)
    }

    @Test
    fun restoredStateIsClamped() {
        val zoom = controller()
        zoom.restore(ZoomState(2f, -500f, -500f))
        val rect = zoom.imageRect()!!
        assertEquals(2f, zoom.state().scale)
        assertTrue(rect.left <= 0f)
        assertTrue(rect.top <= 0f)
    }

    @Test
    fun offsetWorkspaceViewportIsCoveredWhenZoomed() {
        val zoom = DisplayZoomController(1f, 5f).apply {
            configure(base, ZoomRect(-200f, -100f, 400f, 300f))
        }
        zoom.zoomBy(5f, 200f, 150f)
        zoom.panBy(10_000f, 10_000f)
        val rect = zoom.imageRect()!!
        assertTrue(rect.left <= -200f)
        assertTrue(rect.top <= -100f)
        assertTrue(rect.right >= 400f)
        assertTrue(rect.bottom >= 300f)
    }

    @Test
    fun visibleRegionConstrainsPanInsteadOfTheWholeWorkspace() {
        val zoom = DisplayZoomController(1f, 5f).apply {
            configure(
                base,
                ZoomRect(-100f, -50f, 300f, 250f),
                ZoomRect(0f, 0f, 200f, 100f),
            )
        }
        zoom.zoomBy(2f, 100f, 50f)
        zoom.panBy(-10_000f, -10_000f)
        val rect = zoom.imageRect()!!
        // A 400x200 image over a 200x100 visible area can pan until its
        // bottom/right edge reaches the visible bottom/right.
        assertEquals(-200f, rect.left)
        assertEquals(-100f, rect.top)
        assertEquals(200f, rect.right)
        assertEquals(100f, rect.bottom)
        zoom.panBy(10_000f, 10_000f)
        val reversed = zoom.imageRect()!!
        assertEquals(0f, reversed.left)
        assertEquals(0f, reversed.top)
        assertEquals(400f, reversed.right)
        assertEquals(200f, reversed.bottom)
    }

    @Test
    fun followCursorMovesOnlyWhenTheCursorLeavesTheVisibleMargin() {
        val zoom = DisplayZoomController(1f, 5f).apply {
            configure(base, ZoomRect(-100f, -50f, 300f, 250f), ZoomRect(0f, 0f, 200f, 100f))
        }
        zoom.zoomBy(4f, 100f, 50f)
        val inside = zoom.state()
        assertEquals(inside, zoom.followCursor(100f, 50f, 10f))
        val before = zoom.state()
        zoom.followCursor(250f, 120f, 10f)
        val after = zoom.state()
        val cursorX = 250f + (after.left - before.left)
        val cursorY = 120f + (after.top - before.top)
        assertTrue(cursorX <= 190f)
        assertTrue(cursorY <= 90f)
    }

    @Test
    fun followIsDisabledAtOneToOne() {
        val zoom = controller()
        val before = zoom.state()
        assertEquals(before, zoom.followCursor(10_000f, 10_000f, 10f))
    }

    @Test
    fun normalizedAndDisplayCoordinatesRoundTrip() {
        val zoom = controller()
        zoom.zoomBy(3f, 180f, 130f)
        for (point in listOf(0f to 0f, 0.25f to 0.75f, 1f to 1f)) {
            val display = zoom.displayPoint(point.first, point.second)!!
            val normalized = zoom.normalizedPoint(display.x, display.y)!!
            assertEquals(point.first, normalized.x, 0.0001f)
            assertEquals(point.second, normalized.y, 0.0001f)
        }
    }

    @Test
    fun panAtOneToOneKeepsTheNormalView() {
        val zoom = controller()
        val before = zoom.state()
        assertEquals(before, zoom.panBy(100f, 100f))
    }

    @Test
    fun combinedTransformDoesNotDoubleApplyFocusMovement() {
        val zoom = controller()
        val previousFocus = 150f
        val currentFocus = 170f
        val remoteX = previousFocus - base.left
        zoom.transformBy(2f, currentFocus, 150f, previousFocus, 150f)
        val rect = zoom.imageRect()!!
        assertEquals(currentFocus, rect.left + remoteX * 2f, 0.0001f)
    }

    @Test
    fun transformWithAStableSpanPansOnce() {
        val zoom = controller()
        zoom.zoomBy(2f, 200f, 150f)
        val before = zoom.state()
        zoom.transformBy(1f, 210f, 160f, 200f, 150f)
        val after = zoom.state()
        assertEquals(before.left + 10f, after.left, 0.0001f)
        assertEquals(before.top + 10f, after.top, 0.0001f)
    }

    @Test
    fun theImageNeverLeavesTheVisibleDisplayEntirely() {
        val visible = ZoomRect(0f, 0f, 200f, 100f)
        val fitted = ZoomRect(50f, 25f, 150f, 75f)
        for (factor in listOf(1f, 1.2f, 2f, 5f)) {
            val zoom = DisplayZoomController(1f, 5f).apply {
                configure(fitted, ZoomRect(-100f, -50f, 300f, 250f), visible)
                zoomBy(factor, 100f, 50f)
            }
            for (direction in listOf(-1f, 1f)) {
                zoom.panBy(10_000f * direction, 10_000f * direction)
                val rect = zoom.imageRect()!!
                assertTrue(
                    "factor=$factor direction=$direction",
                    minOf(rect.right, visible.right) > maxOf(rect.left, visible.left),
                )
                assertTrue(
                    "factor=$factor direction=$direction",
                    minOf(rect.bottom, visible.bottom) > maxOf(rect.top, visible.top),
                )
            }
        }
    }

    @Test
    fun allFourImageCornersCanReachTheVisibleEdges() {
        val visible = ZoomRect(0f, 0f, 200f, 100f)
        val zoom = DisplayZoomController(1f, 5f).apply {
            configure(ZoomRect(50f, 25f, 150f, 75f), ZoomRect(-100f, -50f, 300f, 250f), visible)
            zoomBy(3f, 100f, 50f)
        }
        zoom.panBy(-10_000f, -10_000f)
        assertEquals(visible.right, zoom.imageRect()!!.right, 0.0001f)
        assertEquals(visible.bottom, zoom.imageRect()!!.bottom, 0.0001f)
        zoom.panBy(10_000f, 10_000f)
        assertEquals(visible.left, zoom.imageRect()!!.left, 0.0001f)
        assertEquals(visible.top, zoom.imageRect()!!.top, 0.0001f)
        zoom.panBy(-10_000f, 10_000f)
        assertEquals(visible.right, zoom.imageRect()!!.right, 0.0001f)
        assertEquals(visible.top, zoom.imageRect()!!.top, 0.0001f)
        zoom.panBy(10_000f, -10_000f)
        assertEquals(visible.left, zoom.imageRect()!!.left, 0.0001f)
        assertEquals(visible.bottom, zoom.imageRect()!!.bottom, 0.0001f)
    }

    @Test
    fun shrinkingTowardOneConvergesOnTheBasePosition() {
        val zoom = controller()
        zoom.zoomBy(5f, 0f, 0f)
        zoom.panBy(-10_000f, -10_000f)
        var previous = Float.MAX_VALUE
        for (factor in listOf(0.8f, 0.8f, 0.7f, 0.6f, 0.4f, 0.1f)) {
            zoom.zoomBy(factor, 200f, 150f)
            val state = zoom.state()
            val distance = kotlin.math.abs(state.left - base.left) +
                kotlin.math.abs(state.top - base.top)
            assertTrue("factor=$factor distance=$distance previous=$previous", distance <= previous)
            previous = distance
        }
        assertEquals(1f, zoom.state().scale)
        assertEquals(base.left, zoom.state().left, 0.0001f)
        assertEquals(base.top, zoom.state().top, 0.0001f)
    }

    @Test
    fun gestureFinishingNearOneSnapsBack() {
        val zoom = controller()
        zoom.zoomBy(1.005f, 200f, 150f)
        assertFalse(zoom.isDefault)
        assertTrue(zoom.finish().scale == 1f)
    }
}
