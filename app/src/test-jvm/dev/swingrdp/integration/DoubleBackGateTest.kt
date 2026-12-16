// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DoubleBackGateTest {
    @Test
    fun firstPressIsConsumedAndSecondPressOpens() {
        val gate = DoubleBackGate(800)
        assertFalse(gate.press(1_000))
        assertTrue(gate.waiting)
        assertTrue(gate.press(1_500))
        assertFalse(gate.waiting)
        assertFalse(gate.press(1_600))
    }

    @Test
    fun theWindowIsInclusiveAtTheBoundary() {
        val gate = DoubleBackGate(800)
        assertFalse(gate.press(0))
        assertTrue(gate.press(800))
    }

    @Test
    fun anExpiredFirstPressStartsANewWindow() {
        val gate = DoubleBackGate(800)
        assertFalse(gate.press(0))
        assertFalse(gate.press(801))
        assertTrue(gate.press(1_500))
    }

    @Test
    fun resetDropsThePendingPress() {
        val gate = DoubleBackGate(800)
        assertFalse(gate.press(0))
        gate.reset()
        assertFalse(gate.press(100))
        assertTrue(gate.press(200))
    }

    @Test
    fun aBackwardsClockStartsANewWindow() {
        val gate = DoubleBackGate(800)
        assertFalse(gate.press(1_000))
        assertFalse(gate.press(500))
        assertTrue(gate.press(600))
    }
}
