// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyLayoutTest {
    @Test
    fun theJisHalfFullWidthKeyDoesNotAutoRepeat() {
        val key = KeyLayout.rowToolbar.first { it.label == "半/全" }
        assertEquals(0x29, key.scancode)
        assertTrue(key.noRepeat)
    }

    @Test
    fun theUsBacktickKeyIsPreservedAndMayRepeat() {
        val rows = KeyLayout.rows(fnMode = false, symbolMode = false, japaneseLayout = false)
        val key = rows.flatMap { it }.first { it.label == "`" }
        assertEquals(0x29, key.scancode)
        assertFalse(key.noRepeat)
        assertEquals('`', KeyLayout.printedChar(key.label, shift = false))
        assertEquals('`', KeyLayout.printedChar(key.label, shift = true))
    }
}
