// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InputStartupTest {
    @Test
    fun waitsForDisplayAndStartsOncePerRequest() {
        val startup = InputStartup()
        startup.request()
        assertFalse(startup.consume(ready = false, hidden = false))
        assertFalse(startup.consume(ready = true, hidden = true))
        assertTrue(startup.consume(ready = true, hidden = false))
        assertFalse(startup.consume(ready = true, hidden = false))
        startup.request()
        assertTrue(startup.consume(ready = true, hidden = false))
    }

    @Test
    fun cancelDropsThePendingStart() {
        val startup = InputStartup()
        startup.request()
        startup.cancel()
        assertFalse(startup.consume(ready = true, hidden = false))
    }
}
