// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList

/**
 * Display UI language and theme, following WingRDP's LocaleHelper/ThemeHelper.
 *
 * The values live in the same "interface" preferences as the layout settings.
 * An empty value follows the device. Input pad settings stay in their own
 * "wingrdp_pad_settings" preferences and are not touched here.
 */
internal object DisplayUi {
    const val FOLLOW = ""
    const val LANGUAGE_JA = "ja"
    const val LANGUAGE_EN = "en"
    const val THEME_DARK = "dark"
    const val THEME_LIGHT = "light"

    private fun prefs(context: Context) =
        context.getSharedPreferences("interface", Context.MODE_PRIVATE)

    fun language(context: Context): String =
        prefs(context).getString("uiLanguage", FOLLOW).orEmpty()

    fun theme(context: Context): String =
        prefs(context).getString("uiTheme", FOLLOW).orEmpty()

    fun save(context: Context, language: String, theme: String) {
        prefs(context).edit()
            .putString("uiLanguage", language)
            .putString("uiTheme", theme)
            .apply()
    }

    /** Applies the saved language and theme; empty values follow the device. */
    fun wrap(context: Context): Context {
        val language = language(context)
        val theme = theme(context)
        if (language.isEmpty() && theme.isEmpty()) return context
        val configuration = Configuration(context.resources.configuration)
        if (language.isNotEmpty()) {
            configuration.setLocales(LocaleList.forLanguageTags(language))
        }
        if (theme.isNotEmpty()) {
            val night = if (theme == THEME_DARK) {
                Configuration.UI_MODE_NIGHT_YES
            } else {
                Configuration.UI_MODE_NIGHT_NO
            }
            configuration.uiMode =
                (configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
        }
        return context.createConfigurationContext(configuration)
    }
}
