// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guards the quality bit layout shared with the native FreeRDP settings code
 * in wingrdp.c and the recommended values ported from WingRDP.
 */
class QualitySettingsTest {
    @Test
    fun customFlagLayoutMatchesNativeConstants() {
        assertEquals(1, AppSettings.CUSTOM_COMPRESSION)
        assertEquals(2, AppSettings.CUSTOM_H264)
        assertEquals(4, AppSettings.CUSTOM_REMOTEFX)
        assertEquals(8, AppSettings.CUSTOM_DISABLE_EFFECTS)
        assertEquals(16, AppSettings.CUSTOM_FONT_SMOOTHING)
        assertEquals(32, AppSettings.CUSTOM_DESKTOP_COMPOSITION)
        assertEquals(8, AppSettings.CUSTOM_CONNECTION_SHIFT)
        assertEquals(0xF shl 8, AppSettings.CUSTOM_CONNECTION_MASK)
    }

    @Test
    fun defaultCustomProfileIsBalancedLike() {
        assertEquals(1039, AppSettings.DEFAULT_QUALITY_CUSTOM)
        assertEquals(
            AppSettings.CONNECTION_BROADBAND_HIGH,
            AppSettings.customConnectionType(AppSettings.DEFAULT_QUALITY_CUSTOM),
        )
    }

    @Test
    fun recommendedValuesForEachConnectionType() {
        assertEquals(1807, AppSettings.recommendedCustomQuality(AppSettings.CONNECTION_AUTODETECT))
        assertEquals(1599, AppSettings.recommendedCustomQuality(AppSettings.CONNECTION_LAN))
        assertEquals(1055, AppSettings.recommendedCustomQuality(AppSettings.CONNECTION_BROADBAND_HIGH))
        for (connection in listOf(
            AppSettings.CONNECTION_BROADBAND_LOW,
            AppSettings.CONNECTION_WAN,
            AppSettings.CONNECTION_MODEM,
        )) {
            val flags = AppSettings.recommendedCustomQuality(connection)
            assertEquals(connection, AppSettings.customConnectionType(flags))
            assertTrue(flags and AppSettings.CUSTOM_REMOTEFX != 0)
            assertEquals(0, flags and AppSettings.CUSTOM_H264)
        }
    }

    @Test
    fun offeredConnectionTypesStayInFreeRdpRange() {
        // wingrdp.c clamps values outside CONNECTION_TYPE_MODEM..AUTODETECT.
        listOf(
            AppSettings.CONNECTION_AUTODETECT,
            AppSettings.CONNECTION_LAN,
            AppSettings.CONNECTION_BROADBAND_HIGH,
            AppSettings.CONNECTION_BROADBAND_LOW,
            AppSettings.CONNECTION_WAN,
            AppSettings.CONNECTION_MODEM,
        ).forEach { assertTrue(it in AppSettings.CONNECTION_MODEM..AppSettings.CONNECTION_AUTODETECT) }
    }

    @Test
    fun defaultPresetKeepsThePreviousNativePath() {
        // v1.0.0 always passed quality=0, which is the WingRDP "auto" preset.
        assertEquals(0, AppSettings.QUALITY_AUTO)
    }

    @Test
    fun invalidValuesAreNormalized() {
        assertEquals(AppSettings.QUALITY_AUTO, AppSettings.normalizeQuality(-1))
        assertEquals(AppSettings.QUALITY_CUSTOM, AppSettings.normalizeQuality(99))
        assertEquals(AppSettings.QUALITY_BALANCED, AppSettings.normalizeQuality(1))
        // Unknown flag bits and non-connection bits are dropped on save.
        assertEquals(0xF3F, AppSettings.normalizeCustomFlags(-1))
        assertEquals(
            AppSettings.CUSTOM_H264 or AppSettings.CUSTOM_REMOTEFX,
            AppSettings.normalizeCustomFlags(
                AppSettings.CUSTOM_H264 or AppSettings.CUSTOM_REMOTEFX or 0x10000,
            ),
        )
    }

    @Test
    fun audioQualityValuesMatchWingRdpAndAreNormalized() {
        assertEquals(0, AppSettings.AUDIO_QUALITY_STANDARD)
        assertEquals(1, AppSettings.AUDIO_QUALITY_LOW_BANDWIDTH)
        assertEquals(AppSettings.AUDIO_QUALITY_STANDARD, AppSettings.normalizeAudioQuality(-1))
        assertEquals(AppSettings.AUDIO_QUALITY_LOW_BANDWIDTH, AppSettings.normalizeAudioQuality(99))
        assertEquals(AppSettings.AUDIO_QUALITY_LOW_BANDWIDTH, AppSettings.normalizeAudioQuality(1))
    }

    @Test
    fun lanEnablesSmoothingAndComposition() {
        val flags = AppSettings.recommendedCustomQuality(AppSettings.CONNECTION_LAN)
        assertTrue(flags and AppSettings.CUSTOM_FONT_SMOOTHING != 0)
        assertTrue(flags and AppSettings.CUSTOM_DESKTOP_COMPOSITION != 0)
        assertTrue(flags and AppSettings.CUSTOM_H264 != 0)
        assertTrue(flags and AppSettings.CUSTOM_REMOTEFX != 0)
    }
}
