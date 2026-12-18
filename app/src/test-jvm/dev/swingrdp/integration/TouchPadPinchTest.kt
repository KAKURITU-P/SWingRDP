// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import org.junit.Assert.assertEquals
import org.junit.Test

class TouchPadPinchTest {
    private val config = TouchPadPinch.Config(
        absoluteSpanPx = 60f,
        relativeSpan = 0.08f,
        scrollPx = 60f,
        holdMs = 140L,
    )

    private fun decide(
        spanDelta: Float,
        centroidPath: Float,
        centroidNet: Float = centroidPath,
        elapsedMs: Long = 0L,
        enabled: Boolean = true,
    ) = TouchPadPinch.evaluate(
        enabled,
        TouchPadPinch.Observation(
            spanDelta = spanDelta,
            startSpan = 250f,
            centroidPath = centroidPath,
            centroidNet = centroidNet,
            elapsedMs = elapsedMs,
        ),
        config,
    )

    @Test
    fun disabledKeepsTheExistingScrollPath() {
        assertEquals(TouchPadPinch.Decision.SCROLL, decide(100f, 0f, enabled = false))
    }

    @Test
    fun smallMovementWaitsForADecision() {
        assertEquals(TouchPadPinch.Decision.PENDING, decide(2f, 3f))
    }

    @Test
    fun fastSpanChangeStartsPinch() {
        assertEquals(TouchPadPinch.Decision.PINCH, decide(40f, 5f))
    }

    @Test
    fun slowPinchWinsAtTheEndOfTheHold() {
        assertEquals(TouchPadPinch.Decision.PENDING, decide(15f, 4f, elapsedMs = 100))
        assertEquals(TouchPadPinch.Decision.PINCH, decide(15f, 5f, elapsedMs = 150))
    }

    @Test
    fun movingCentroidDuringPinchDoesNotTurnItIntoScroll() {
        assertEquals(TouchPadPinch.Decision.PINCH, decide(20f, 10f))
    }

    @Test
    fun slightSpanDriftDuringScrollStaysScroll() {
        assertEquals(TouchPadPinch.Decision.PENDING, decide(5f, 50f, elapsedMs = 100))
        assertEquals(TouchPadPinch.Decision.SCROLL, decide(5f, 50f, elapsedMs = 150))
    }

    @Test
    fun diagonalScrollIsRecognized() {
        assertEquals(
            TouchPadPinch.Decision.SCROLL,
            decide(3f, centroidPath = 45f, centroidNet = 35f, elapsedMs = 150),
        )
    }

    @Test
    fun ambiguousHoldWithoutPinchEvidenceFallsBackToScroll() {
        assertEquals(TouchPadPinch.Decision.PENDING, decide(10f, 5f, elapsedMs = 100))
        assertEquals(TouchPadPinch.Decision.SCROLL, decide(10f, 5f, elapsedMs = 150))
    }

    @Test
    fun confirmedModeIsLockedUntilTheGestureEnds() {
        val session = TouchPadPinchSession(enabled = true, config = config)
        session.begin(250f, 0f, 0f, 0L)
        assertEquals(TouchPadPinch.Decision.PENDING, session.update(260f, 0f, 0f, 20L))
        assertEquals(TouchPadPinch.Decision.PINCH, session.update(310f, 0f, 0f, 40L))
        // A later scroll-like move cannot switch the confirmed pinch.
        assertEquals(TouchPadPinch.Decision.PINCH, session.update(250f, 200f, 0f, 60L))

        session.begin(250f, 0f, 0f, 100L)
        assertEquals(TouchPadPinch.Decision.SCROLL, session.update(250f, 200f, 0f, 120L))
        // A later pinch-like move cannot switch the confirmed scroll.
        assertEquals(TouchPadPinch.Decision.SCROLL, session.update(400f, 200f, 0f, 140L))
    }

    @Test
    fun resetAllowsAFreshDecisionAfterFingerLoss() {
        val session = TouchPadPinchSession(enabled = true, config = config)
        session.begin(250f, 0f, 0f, 0L)
        assertEquals(TouchPadPinch.Decision.PINCH, session.update(330f, 0f, 0f, 20L))
        session.reset()
        session.begin(250f, 0f, 0f, 100L)
        assertEquals(TouchPadPinch.Decision.SCROLL, session.update(250f, 200f, 0f, 120L))
    }
}
