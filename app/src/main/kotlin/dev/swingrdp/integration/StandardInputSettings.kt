// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 かくりつ（確率P） (WingRDP upstream portions)
// Input settings adapted from WingRDP PadActivity and Display SettingsActivity at f2656aa0.
package dev.swingrdp.integration

import android.app.AlertDialog
import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import dev.swingrdp.app.R
import kotlin.math.roundToInt

internal class StandardInputSettings(private val context: Context) {
    private val prefs = context.getSharedPreferences("wingrdp_pad_settings", Context.MODE_PRIVATE)
    private val previous = context.getSharedPreferences("interface", Context.MODE_PRIVATE)
    var haptics: Boolean
        get() = prefs.getBoolean("haptics_enabled", true)
        set(value) { prefs.edit().putBoolean("haptics_enabled", value).apply() }
    var displayTouch: Boolean
        get() = prefs.getBoolean("display_touch_enabled", true)
        set(value) { prefs.edit().putBoolean("display_touch_enabled", value).apply() }
    val layout: String get() = prefs.getString("keyboard_layout", "").orEmpty()
    val cursorSpeed: Float get() = prefs.getFloat("cursor_speed", previous.getInt("trackpadSensitivity", 10) / 10f)
        .coerceIn(0.5f, 3f)
    val scrollSpeed: Float get() = prefs.getFloat("scroll_speed", 1f).coerceIn(0.5f, 3f)
    val naturalScroll: Boolean get() = prefs.getBoolean("natural_scroll", previous.getBoolean("trackpadNaturalScroll", false))
    val scrollInertia: Boolean get() = prefs.getBoolean("scroll_inertia", false)
    val pinchZoom: Boolean get() = prefs.getBoolean("pinch_zoom", true)
    private val language: String get() = prefs.getString("ui_language", "").orEmpty()
    private val theme: String get() = prefs.getString("theme", "").orEmpty()

    fun inputContext(): Context {
        val config = Configuration(context.resources.configuration)
        if (language.isNotEmpty()) config.setLocales(LocaleList.forLanguageTags(language))
        val nightMode = when (theme) {
            "dark" -> Configuration.UI_MODE_NIGHT_YES
            "light" -> Configuration.UI_MODE_NIGHT_NO
            else -> return if (language.isEmpty()) context else context.createConfigurationContext(config)
        }
        config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or nightMode
        return context.createConfigurationContext(config)
    }

    fun show(onSaved: () -> Unit) {
        val ui = inputContext()
        val view = LinearLayout(ui).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(8))
        }
        fun label(resourcesId: Int) {
            view.addView(TextView(ui).apply { setText(resourcesId); setPadding(0, ui.dp(8), 0, 0) })
        }
        fun choice(title: Int, labels: List<String>, keys: List<String>, saved: String): () -> String {
            label(title)
            val picker = Spinner(ui).apply {
                adapter = ArrayAdapter(ui, android.R.layout.simple_spinner_dropdown_item, labels)
                setSelection(keys.indexOf(saved).coerceAtLeast(0))
            }
            view.addView(picker)
            return { keys[picker.selectedItemPosition.coerceAtLeast(0)] }
        }
        fun speed(title: Int, current: Float): () -> Float {
            label(title)
            val row = LinearLayout(ui).apply { gravity = android.view.Gravity.CENTER_VERTICAL }
            val amount = TextView(ui)
            val slider = SeekBar(ui).apply {
                max = 25
                progress = ((current - 0.5f) * 10).roundToInt()
            }
            fun update(progress: Int) { amount.text = String.format("%.1f", 0.5f + progress / 10f) }
            update(slider.progress)
            slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onStartTrackingTouch(bar: SeekBar) = Unit
                override fun onStopTrackingTouch(bar: SeekBar) = Unit
                override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) = update(progress)
            })
            row.addView(amount, LinearLayout.LayoutParams(ui.dp(48), -2))
            row.addView(slider, LinearLayout.LayoutParams(0, -2, 1f))
            view.addView(row)
            return { 0.5f + slider.progress / 10f }
        }
        fun toggle(title: Int, enabled: Boolean) = Switch(ui).apply {
            setText(title)
            isChecked = enabled
            view.addView(this)
        }

        val follow = ui.getString(R.string.wing_pad_settings_theme_follow)
        val selectedLanguage = choice(R.string.wing_pad_settings_ui_language,
            listOf(follow, ui.getString(R.string.wing_pad_settings_language_ja),
                ui.getString(R.string.wing_pad_settings_language_en)), listOf("", "ja", "en"), language)
        val selectedLayout = choice(R.string.wing_pad_settings_keyboard_layout, listOf(follow, "JIS", "US"),
            listOf("", "jis", "us"), layout)
        val selectedTheme = choice(R.string.wing_pad_settings_theme,
            listOf(follow, ui.getString(R.string.wing_pad_settings_theme_dark),
                ui.getString(R.string.wing_pad_settings_theme_light)), listOf("", "dark", "light"), theme)
        val selectedCursor = speed(R.string.wing_pad_settings_cursor_speed, cursorSpeed)
        val selectedScroll = speed(R.string.wing_pad_settings_scroll_speed, scrollSpeed)
        val natural = toggle(R.string.wing_pad_settings_natural_scroll, naturalScroll)
        val inertia = toggle(R.string.wing_pad_settings_scroll_inertia, scrollInertia)
        val pinch = toggle(R.string.wing_pad_settings_pinch_zoom, pinchZoom)
        val hapticsToggle = toggle(R.string.wing_pad_settings_haptics, haptics)

        AlertDialog.Builder(context).setTitle(ui.getString(R.string.wing_pad_host_settings))
            .setView(ScrollView(ui).apply { addView(view) })
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                prefs.edit().putString("ui_language", selectedLanguage()).putString("keyboard_layout", selectedLayout())
                    .putString("theme", selectedTheme()).putFloat("cursor_speed", selectedCursor())
                    .putFloat("scroll_speed", selectedScroll()).putBoolean("natural_scroll", natural.isChecked)
                    .putBoolean("scroll_inertia", inertia.isChecked)
                    .putBoolean("pinch_zoom", pinch.isChecked)
                    .putBoolean("haptics_enabled", hapticsToggle.isChecked).apply()
                onSaved()
            }.show()
    }
}
