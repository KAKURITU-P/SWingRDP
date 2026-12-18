// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import org.junit.Assert.assertEquals
import org.junit.Test

class RdpKeyboardProfileTest {
    @Test
    fun explicitJisAndUsWinOverTheDeviceLocale() {
        assertEquals(
            RdpKeyboardProfile.JAPANESE_LAYOUT,
            RdpKeyboardProfile.from("jis", "en").layoutId,
        )
        assertEquals(
            RdpKeyboardProfile.US_LAYOUT,
            RdpKeyboardProfile.from("us", "ja").layoutId,
        )
        assertEquals(7, RdpKeyboardProfile.from("jis", "en").keyboardType)
        assertEquals(4, RdpKeyboardProfile.from("us", "ja").keyboardType)
    }

    @Test
    fun followDeviceUsesTheLocale() {
        assertEquals(
            RdpKeyboardProfile.JAPANESE_LAYOUT,
            RdpKeyboardProfile.from("", "ja-JP").layoutId,
        )
        assertEquals(
            RdpKeyboardProfile.US_LAYOUT,
            RdpKeyboardProfile.from("", "en-US").layoutId,
        )
    }

    @Test
    fun functionKeyDefaultsAreExplicit() {
        val profile = RdpKeyboardProfile.from("jis", "ja")
        assertEquals(0, profile.subType)
        assertEquals(12, profile.functionKeys)
    }
}
