/*
 * Connection quality and remote audio settings adapted from WingRDP AppSettings.kt
 * (KAKURITU-P/WingRDP at f2656aa). The preference file, keys, defaults and
 * custom-quality bit layout match the WingRDP original so that the native
 * quality handling in wingrdp.c receives the same values.
 * SPDX-License-Identifier: Apache-2.0
 */
package dev.swingrdp.integration

import android.content.Context

internal object AppSettings {
    const val QUALITY_AUTO = 0
    const val QUALITY_BALANCED = 1
    const val QUALITY_LOW_BANDWIDTH = 2
    const val QUALITY_CUSTOM = 3

    const val AUDIO_QUALITY_STANDARD = 0
    const val AUDIO_QUALITY_LOW_BANDWIDTH = 1

    // Custom quality bit flags (stored as one Int).
    const val CUSTOM_COMPRESSION = 1
    const val CUSTOM_H264 = 1 shl 1
    const val CUSTOM_REMOTEFX = 1 shl 2
    const val CUSTOM_DISABLE_EFFECTS = 1 shl 3
    const val CUSTOM_FONT_SMOOTHING = 1 shl 4
    const val CUSTOM_DESKTOP_COMPOSITION = 1 shl 5
    const val CUSTOM_CONNECTION_SHIFT = 8
    const val CUSTOM_CONNECTION_MASK = 0xF shl CUSTOM_CONNECTION_SHIFT

    // FreeRDP CONNECTION_TYPE_* values (see freerdp/settings.h).
    const val CONNECTION_MODEM = 1
    const val CONNECTION_BROADBAND_LOW = 2
    const val CONNECTION_BROADBAND_HIGH = 4
    const val CONNECTION_WAN = 5
    const val CONNECTION_LAN = 6
    const val CONNECTION_AUTODETECT = 7

    /** Balanced-like default for the custom preset. */
    val DEFAULT_QUALITY_CUSTOM: Int =
        CUSTOM_COMPRESSION or CUSTOM_H264 or CUSTOM_REMOTEFX or CUSTOM_DISABLE_EFFECTS or
            (CONNECTION_BROADBAND_HIGH shl CUSTOM_CONNECTION_SHIFT)

    private const val PREFS = "wingrdp_settings"
    private const val KEY_CONNECTION_QUALITY = "connection_quality"
    private const val KEY_QUALITY_CUSTOM = "quality_custom"
    private const val KEY_AUDIO_PLAYBACK = "audio_playback"
    private const val KEY_AUDIO_QUALITY = "audio_quality"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun normalizeQuality(value: Int): Int = value.coerceIn(QUALITY_AUTO, QUALITY_CUSTOM)

    fun normalizeCustomFlags(value: Int): Int = value and (CUSTOM_CONNECTION_MASK or 0x3F)

    fun normalizeAudioQuality(value: Int): Int =
        value.coerceIn(AUDIO_QUALITY_STANDARD, AUDIO_QUALITY_LOW_BANDWIDTH)

    /** Connection quality preset: 0=auto, 1=balanced, 2=low bandwidth, 3=custom. */
    fun connectionQuality(context: Context): Int =
        normalizeQuality(prefs(context).getInt(KEY_CONNECTION_QUALITY, QUALITY_AUTO))

    fun setConnectionQuality(context: Context, value: Int) =
        prefs(context).edit()
            .putInt(KEY_CONNECTION_QUALITY, normalizeQuality(value))
            .commit()

    /** Bit flags used when [connectionQuality] is [QUALITY_CUSTOM]. */
    fun qualityCustom(context: Context): Int =
        prefs(context).getInt(KEY_QUALITY_CUSTOM, DEFAULT_QUALITY_CUSTOM)

    fun setQualityCustom(context: Context, value: Int) =
        prefs(context).edit()
            .putInt(KEY_QUALITY_CUSTOM, normalizeCustomFlags(value))
            .commit()

    fun customConnectionType(context: Context): Int =
        customConnectionType(qualityCustom(context))

    fun customConnectionType(flags: Int): Int =
        (flags and CUSTOM_CONNECTION_MASK) ushr CUSTOM_CONNECTION_SHIFT

    /** Remote audio is enabled by default, matching WingRDP. */
    fun audioPlayback(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUDIO_PLAYBACK, true)

    fun setAudioPlayback(context: Context, value: Boolean) =
        prefs(context).edit().putBoolean(KEY_AUDIO_PLAYBACK, value).commit()

    /**
     * 0=standard (server default format, high quality mode),
     * 1=low bandwidth (medium quality mode requested from rdpsnd).
     */
    fun audioQuality(context: Context): Int =
        normalizeAudioQuality(prefs(context).getInt(KEY_AUDIO_QUALITY, AUDIO_QUALITY_STANDARD))

    fun setAudioQuality(context: Context, value: Int) =
        prefs(context).edit()
            .putInt(KEY_AUDIO_QUALITY, normalizeAudioQuality(value))
            .commit()

    /**
     * Recommended toggles for each connection type. Selecting a type applies
     * these values in the custom-quality dialog, but every checkbox can still
     * be changed afterwards.
     */
    fun recommendedCustomQuality(connection: Int): Int {
        var flags = connection shl CUSTOM_CONNECTION_SHIFT
        flags = flags or CUSTOM_COMPRESSION or CUSTOM_DISABLE_EFFECTS
        return when (connection) {
            CONNECTION_LAN ->
                flags or CUSTOM_H264 or CUSTOM_REMOTEFX or
                    CUSTOM_FONT_SMOOTHING or CUSTOM_DESKTOP_COMPOSITION
            CONNECTION_BROADBAND_HIGH ->
                flags or CUSTOM_H264 or CUSTOM_REMOTEFX or CUSTOM_FONT_SMOOTHING
            CONNECTION_BROADBAND_LOW,
            CONNECTION_WAN,
            CONNECTION_MODEM -> flags or CUSTOM_REMOTEFX
            else -> flags or CUSTOM_H264 or CUSTOM_REMOTEFX
        }
    }
}
