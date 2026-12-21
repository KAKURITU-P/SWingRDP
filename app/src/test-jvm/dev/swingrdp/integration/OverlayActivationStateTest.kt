// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayActivationStateTest {
    private val hash = "a".repeat(64)

    @Test
    fun rotationRestoresTheChoiceAfterTheFreshActivityInitializes() {
        val state = OverlayActivationState()
        state.restore(hash)
        assertTrue(state.restoring)
        // The new W2inInputView starts with no existing session.
        state.sessionStopped(hadSession = false)
        assertTrue(state.restoring)
        state.extensionReady(hash, approved = true)
        assertTrue(state.userEnabled)

        // Portrait is only a layout fallback: activation is unchanged.
        assertTrue(state.userEnabled)
        // Rotate back: Activity recreation restores it again.
        state.restore(hash)
        state.sessionStopped(hadSession = false)
        state.extensionReady(hash, approved = true)
        assertTrue(state.userEnabled)
    }

    @Test
    fun aRealSessionStopClearsTheRestore() {
        val state = OverlayActivationState()
        state.restore(hash)
        state.sessionStopped(hadSession = true)
        assertNull(state.hash)
        assertFalse(state.restoring)
        assertFalse(state.userEnabled)
    }

    @Test
    fun explicitDisableAndInputSwitchClearIt() {
        val state = OverlayActivationState()
        state.restore(hash)
        state.extensionReady(hash, approved = true)
        state.setEnabled(false, hash, approved = true)
        assertFalse(state.userEnabled)
        assertNull(state.hash)

        state.restore(hash)
        state.extensionReady(hash, approved = true)
        state.clear()
        assertFalse(state.userEnabled)
        assertNull(state.hash)
    }

    @Test
    fun permissionLossClearsAnActiveOrPendingRestore() {
        val state = OverlayActivationState()
        state.restore(hash)
        state.extensionReady(hash, approved = true)
        state.permissionChanged(approved = false)
        assertFalse(state.userEnabled)
        assertNull(state.hash)

        state.restore(hash)
        state.permissionChanged(approved = false)
        assertTrue(state.restoring)
        state.extensionReady(hash, approved = false)
        assertFalse(state.userEnabled)
        assertNull(state.hash)
    }

    @Test
    fun aChangedPackageHashDoesNotInheritActivation() {
        val state = OverlayActivationState()
        state.restore(hash)
        state.extensionReady("b".repeat(64), approved = true)
        assertFalse(state.userEnabled)
        assertNull(state.hash)
        assertEquals(null, state.hash)
    }
}
