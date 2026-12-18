// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

/**
 * Maps the standard Input's JIS/US preference to the keyboard information sent
 * in the RDP Client Info PDU. An explicit JIS/US choice wins; otherwise the
 * device language decides. This never forces a Japanese layout on US users.
 */
internal data class RdpKeyboardProfile(
    val layoutId: Int,
    val keyboardType: Int,
    val subType: Int,
    val functionKeys: Int,
) {
    companion object {
        const val JAPANESE_LAYOUT = 0x00000411
        const val US_LAYOUT = 0x00000409
        const val JAPANESE_KEYBOARD_TYPE = 7
        const val ENHANCED_101_KEYBOARD_TYPE = 4

        fun from(inputLayout: String, deviceLanguage: String): RdpKeyboardProfile {
            val jis = when (inputLayout.lowercase()) {
                "jis" -> true
                "us" -> false
                else -> deviceLanguage.startsWith("ja", ignoreCase = true)
            }
            return if (jis) {
                RdpKeyboardProfile(JAPANESE_LAYOUT, JAPANESE_KEYBOARD_TYPE, 0, 12)
            } else {
                RdpKeyboardProfile(US_LAYOUT, ENHANCED_101_KEYBOARD_TYPE, 0, 12)
            }
        }
    }
}
