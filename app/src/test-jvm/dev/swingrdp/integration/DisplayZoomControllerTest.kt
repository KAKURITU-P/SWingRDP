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
    fun gestureFinishingNearOneSnapsBack() {
        val zoom = controller()
        zoom.zoomBy(1.005f, 200f, 150f)
        assertFalse(zoom.isDefault)
        assertTrue(zoom.finish().scale == 1f)
    }
}
