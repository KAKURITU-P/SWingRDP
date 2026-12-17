// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CursorFollowStateTest {
    @Test
    fun manualGestureSuppressesFollowUntilTheNextCursorMove() {
        val state = CursorFollowState()
        assertTrue(state.onCursorMoved())
        state.beginManual()
        assertFalse(state.onCursorMoved())
        state.endManual()
        // No snap-back on gesture end.
        assertTrue(state.followSuppressed)
        assertTrue(state.onCursorMoved())
        assertFalse(state.followSuppressed)
    }

    @Test
    fun resetClearsBothFlags() {
        val state = CursorFollowState()
        state.beginManual()
        state.reset()
        assertFalse(state.manualActive)
        assertFalse(state.followSuppressed)
        assertTrue(state.onCursorMoved())
    }
}
