// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.w2in.extensions

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SWingExtensionRateLimiterTest {
    @Test
    fun burstIsCappedThenRefills() {
        val limiter = SWingExtensionRateLimiter(capacity = 2, refillPerSecond = 1.0)
        assertTrue(limiter.allow(0))
        assertTrue(limiter.allow(10))
        assertFalse(limiter.allow(20))
        assertTrue(limiter.allow(1_020))
        assertFalse(limiter.allow(1_030))
    }

    @Test
    fun clockRollbackDoesNotCreateTokens() {
        val limiter = SWingExtensionRateLimiter(capacity = 1, refillPerSecond = 1.0)
        assertTrue(limiter.allow(1_000))
        assertFalse(limiter.allow(500))
        assertFalse(limiter.allow(500))
        assertTrue(limiter.allow(2_000))
    }
}
