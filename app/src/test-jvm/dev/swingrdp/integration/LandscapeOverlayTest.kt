// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LandscapeOverlayTest {
    @Test fun reservesTheTransparentCenter() {
        assertEquals(LandscapeOverlay(110, 44, 820, 356), LandscapeOverlay.resolve(1000, 400, true, false, 1f))
    }

    @Test fun leavesSpaceForMinimumControlsAtHighDensity() {
        assertEquals(LandscapeOverlay(120, 68, 606, 532),
            LandscapeOverlay.resolve(800, 600, true, false, 2f))
        assertNull(LandscapeOverlay.resolve(300, 200, true, false, 2f))
    }

    @Test fun preservesExistingLayouts() {
        assertNull(LandscapeOverlay.resolve(1000, 400, false, false, 1f))
        assertNull(LandscapeOverlay.resolve(1000, 400, true, true, 1f))
        assertNull(LandscapeOverlay.resolve(400, 1000, true, false, 1f))
        assertNull(LandscapeOverlay.resolve(800, 800, true, false, 1f))
        assertNull(LandscapeOverlay.resolve(800, 0, true, false, 1f))
    }
}
