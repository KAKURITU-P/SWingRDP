// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.w2in

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class W2inVersionTest {
    private fun compare(left: String, right: String): Int =
        Integer.signum(W2inPackageStore.compareVersions(left, right))

    @Test
    fun ordersNumericReleaseComponents() {
        assertEquals(0, compare("1.0.0", "1.0.0"))
        assertEquals(-1, compare("1.0.0", "1.0.1"))
        assertEquals(1, compare("2.0.0", "1.9.9"))
        assertEquals(1, compare("1.10.0", "1.9.0"))
    }

    @Test
    fun prereleaseSortsBeforeItsRelease() {
        assertEquals(-1, compare("1.0.0-beta", "1.0.0"))
        assertEquals(1, compare("1.0.0", "1.0.0-rc.1"))
        assertEquals(-1, compare("1.0.0-beta.1", "1.0.0-beta.2"))
        assertEquals(1, compare("1.0.0-alpha.10", "1.0.0-alpha.2"))
    }

    @Test
    fun buildMetadataDoesNotChangeOrder() {
        assertEquals(0, compare("1.0.0+build.5", "1.0.0"))
    }

    @Test
    fun downgradeDetectionIsStrict() {
        assertTrue(compare("0.2.1", "0.2.2") < 0)
        assertTrue(compare("0.2.2", "0.2.1") > 0)
        assertTrue(compare("0.2.2", "0.2.2") == 0)
    }
}
