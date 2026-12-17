// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import org.junit.Assert.assertEquals
import org.junit.Test

class TouchPadPinchTest {
    @Test
    fun disabledKeepsTheExistingScrollPath() {
        assertEquals(
            TouchPadPinch.Decision.SCROLL,
            TouchPadPinch.decide(false, spanDelta = 100f, centroidDelta = 0f, startThreshold = 8f),
        )
    }

    @Test
    fun smallMovementWaitsForADecision() {
        assertEquals(
            TouchPadPinch.Decision.PENDING,
            TouchPadPinch.decide(true, spanDelta = 2f, centroidDelta = 3f, startThreshold = 8f),
        )
    }

    @Test
    fun dominantSpanChangeStartsPinch() {
        assertEquals(
            TouchPadPinch.Decision.PINCH,
            TouchPadPinch.decide(true, spanDelta = 20f, centroidDelta = 4f, startThreshold = 8f),
        )
    }

    @Test
    fun strongSpanChangeCanStartPinchBeforeTheFullThreshold() {
        assertEquals(
            TouchPadPinch.Decision.PINCH,
            TouchPadPinch.decide(true, spanDelta = 14f, centroidDelta = 3f, startThreshold = 24f),
        )
    }

    @Test
    fun dominantCentroidMovementKeepsScroll() {
        assertEquals(
            TouchPadPinch.Decision.SCROLL,
            TouchPadPinch.decide(true, spanDelta = 10f, centroidDelta = 20f, startThreshold = 8f),
        )
        assertEquals(
            TouchPadPinch.Decision.SCROLL,
            TouchPadPinch.decide(true, spanDelta = 10f, centroidDelta = 9f, startThreshold = 8f),
        )
    }
}
