package dev.w2in.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class InputLedgerTest {

    @Test
    fun ignoresDuplicateDownAndUp() {
        val ledger = InputLedger()
        assertTrue(ledger.keyDown(0x1E, false))
        assertFalse(ledger.keyDown(0x1E, false))
        assertTrue(ledger.keyUp(0x1E, false))
        assertFalse(ledger.keyUp(0x1E, false))
        assertTrue(ledger.isEmpty)
    }

    @Test
    fun releasesInReversePressOrder() {
        val ledger = InputLedger()
        ledger.keyDown(0x1D, false) // Ctrl
        ledger.keyDown(0x2A, false) // Shift
        ledger.keyDown(0x1E, false) // A
        ledger.buttonDown(PointerButton.LEFT)

        val events = ledger.releaseEvents()

        assertEquals(
            listOf(
                InputEvent.Key(0x1E, false, false),
                InputEvent.Key(0x2A, false, false),
                InputEvent.Key(0x1D, false, false),
                InputEvent.PointerButtonEvent(PointerButton.LEFT, false),
            ),
            events,
        )
        assertTrue(ledger.isEmpty)
    }

    @Test
    fun distinguishesExtendedKeys() {
        val ledger = InputLedger()
        ledger.keyDown(0x1D, true)
        assertFalse(ledger.keyUp(0x1D, false))
        assertTrue(ledger.keyUp(0x1D, true))
    }

    @Test
    fun enforcesHeldKeyLimit() {
        val ledger = InputLedger(maxKeys = 2)
        ledger.keyDown(1, false)
        ledger.keyDown(2, false)
        assertThrows(InputLimitException::class.java) { ledger.keyDown(3, false) }
    }
}
