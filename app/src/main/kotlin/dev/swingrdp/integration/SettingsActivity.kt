/*
 * Detailed settings screen. Layout and save/discard behavior follow WingRDP
 * SettingsActivity.kt (KAKURITU-P/WingRDP at f2656aa).
 * SPDX-License-Identifier: Apache-2.0
 */
package dev.swingrdp.integration

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import dev.swingrdp.app.R

/**
 * All Display settings in one dedicated screen. Values are staged and only
 * written by "Save settings & return"; Back and "Back without saving" discard.
 * Legacy TCP and Built-in Input settings are returned to the caller as well.
 */
class SettingsActivity : Activity() {
    private lateinit var languageSpinner: Spinner
    private lateinit var themeSpinner: Spinner
    private lateinit var immersive: Switch
    private lateinit var domainField: EditText
    private lateinit var fingerprintField: EditText
    private lateinit var placementSpinner: Spinner
    private lateinit var ratioSlider: SeekBar
    private lateinit var ratioLabel: TextView
    private lateinit var legacy: Switch

    private val languageValues = listOf(DisplayUi.FOLLOW, DisplayUi.LANGUAGE_JA, DisplayUi.LANGUAGE_EN)
    private val themeValues = listOf(DisplayUi.FOLLOW, DisplayUi.THEME_DARK, DisplayUi.THEME_LIGHT)
    private val placements = WorkspacePanes.Placement.entries
    private var ratio = 47
    private lateinit var ratioKey: String

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(DisplayUi.wrap(newBase))
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val prefs = getSharedPreferences("interface", MODE_PRIVATE)
        ratio = intent.getIntExtra(EXTRA_RATIO, prefs.getInt("inputPercent", 47)).coerceIn(25, 65)
        ratioKey = intent.getStringExtra(EXTRA_RATIO_KEY) ?: "inputPercent"
        val placement = intent.getStringExtra(EXTRA_PLACEMENT)
            ?.let { name -> placements.firstOrNull { it.name == name } } ?: WorkspacePanes.Placement.AUTO
        val domain = intent.getStringExtra(EXTRA_DOMAIN).orEmpty()
        val fingerprint = intent.getStringExtra(EXTRA_FINGERPRINT).orEmpty()
        val host = intent.getStringExtra(EXTRA_HOST).orEmpty()
        val port = intent.getStringExtra(EXTRA_PORT).orEmpty()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.app_bg))
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        root.addView(title(getString(R.string.ux_settings)).apply {
            setPadding(0, 0, 0, dp(12))
        })

        // ---- General ----
        root.addView(sectionHeading(getString(R.string.ux_general)))
        languageSpinner = spinner(
            listOf(
                getString(R.string.ux_follow_system),
                getString(R.string.ux_language_ja),
                getString(R.string.ux_language_en),
            ),
            languageValues.indexOf(DisplayUi.language(this)).coerceAtLeast(0),
        )
        root.addView(field(getString(R.string.ux_ui_language), languageSpinner))
        themeSpinner = spinner(
            listOf(
                getString(R.string.ux_follow_system),
                getString(R.string.ux_theme_dark),
                getString(R.string.ux_theme_light),
            ),
            themeValues.indexOf(DisplayUi.theme(this)).coerceAtLeast(0),
        )
        root.addView(field(getString(R.string.ux_theme), themeSpinner))
        immersive = Switch(this).apply {
            setText(R.string.ux_hide_system_bars)
            isChecked = prefs.getBoolean("immersiveSession", false)
        }
        root.addView(immersive)

        // ---- RDP connection ----
        root.addView(sectionHeading(getString(R.string.ux_rdp)))
        domainField = editText(R.string.ux_domain).apply { setText(domain) }
        root.addView(domainField)
        fingerprintField = editText(R.string.ux_certificate_fingerprint).apply {
            setText(fingerprint)
            setTextIsSelectable(true)
        }
        root.addView(fingerprintField)
        root.addView(hintText(getString(R.string.ux_certificate_explanation)))
        if (host.isNotEmpty()) {
            root.addView(label(
                getString(R.string.ux_certificate_target, host, port.ifEmpty { "3389" }),
                12f,
                R.color.text_muted,
            ).apply { setPadding(dp(4), 0, dp(4), dp(8)) })
        }

        // ---- Display and layout ----
        root.addView(sectionHeading(getString(R.string.ux_display_layout)))
        placementSpinner = spinner(placements.map { it.label(this) }, placements.indexOf(placement))
        root.addView(field(getString(R.string.ux_input_placement), placementSpinner))
        ratioLabel = label("", 13f, R.color.text_primary)
        ratioSlider = SeekBar(this).apply {
            max = 40
            progress = ratio - 25
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onStartTrackingTouch(bar: SeekBar) = Unit
                override fun onStopTrackingTouch(bar: SeekBar) = Unit
                override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                    ratio = progress + 25
                    updateRatioLabel()
                }
            })
        }
        root.addView(field(getString(R.string.ux_input_area), ratioSlider))
        root.addView(ratioLabel)
        root.addView(action(getString(R.string.ux_ratio_reset), alt = true) {
            ratioSlider.progress = 22
        })
        updateRatioLabel()

        // ---- Input and interaction ----
        root.addView(sectionHeading(getString(R.string.ux_input_interaction)))
        root.addView(action(getString(R.string.ux_builtin_settings)) {
            StandardInputSettings(this).show { }
        })
        legacy = Switch(this).apply {
            setText(R.string.ux_legacy_tcp)
            isChecked = HostRuntime.legacy.isEnabled
        }
        root.addView(legacy)
        root.addView(hintText(getString(R.string.ux_legacy_explanation)))
        root.addView(action(getString(R.string.ux_manage_w2in), alt = true) {
            startActivity(Intent(this, InputManagerActivity::class.java))
        })

        // ---- App info ----
        root.addView(sectionHeading(getString(R.string.ux_app_info)))
        root.addView(label(
            getString(R.string.ux_app_version, packageManager.getPackageInfo(packageName, 0).versionName),
        ).apply { setPadding(0, dp(8), 0, 0) })
        root.addView(action(getString(R.string.ux_releases)) {
            val uri = Uri.parse("https://github.com/KAKURITU-P/SWingRDP/releases")
            try {
                startActivity(Intent(Intent.ACTION_VIEW, uri))
            } catch (_: android.content.ActivityNotFoundException) {
                AlertDialog.Builder(this).setMessage(uri.toString())
                    .setPositiveButton(android.R.string.ok, null).show()
            }
        })
        root.addView(action(getString(R.string.ux_licenses), alt = true) { showLicenses() })

        // ---- Save / discard ----
        root.addView(action(getString(R.string.ux_settings_save), primary = true) { save() })
        root.addView(action(getString(R.string.ux_settings_discard), alt = true) { discard() })

        setContentView(ScrollView(this).apply {
            setBackgroundColor(getColor(R.color.app_bg))
            isFillViewport = true
            addView(root, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
            ))
        })
    }

    private fun updateRatioLabel() {
        ratioLabel.text = if (ratio == 47) {
            getString(R.string.ux_ratio_default)
        } else {
            getString(R.string.ux_ratio_value, ratio, 100 - ratio)
        }
    }

    private fun save() {
        val fingerprint = ProfileStore.normalizeFingerprint(fingerprintField.text.toString())
        if (fingerprint == null) {
            fingerprintField.error = getString(R.string.ux_invalid_fingerprint)
            fingerprintField.requestFocus()
            return
        }
        DisplayUi.save(
            this,
            languageValues[languageSpinner.selectedItemPosition],
            themeValues[themeSpinner.selectedItemPosition],
        )
        getSharedPreferences("interface", MODE_PRIVATE).edit()
            .putBoolean("immersiveSession", immersive.isChecked)
            .putString("inputPlacement", placements[placementSpinner.selectedItemPosition].name)
            .putInt(ratioKey, ratio)
            .apply()
        Toast.makeText(this, R.string.ux_settings_saved, Toast.LENGTH_SHORT).show()
        setResult(RESULT_OK, Intent()
            .putExtra(EXTRA_DOMAIN_RESULT, domainField.text.toString())
            .putExtra(EXTRA_FINGERPRINT_RESULT, fingerprint)
            .putExtra(EXTRA_LEGACY_RESULT, legacy.isChecked))
        finish()
    }

    private fun discard() {
        setResult(RESULT_CANCELED)
        finish()
    }

    private fun showLicenses() {
        val files = assets.list("licenses").orEmpty().sorted()
        AlertDialog.Builder(this).setTitle(R.string.ux_licenses).setItems(files.toTypedArray()) { _, index ->
            val file = files[index]
            val content = assets.open("licenses/$file").bufferedReader().use { it.readText() }
            AlertDialog.Builder(this).setTitle(file)
                .setView(ScrollView(this).apply {
                    addView(TextView(this@SettingsActivity).apply {
                        text = content
                        textSize = 12f
                        setTextColor(getColor(R.color.text_primary))
                        setPadding(dp(18), dp(12), dp(18), dp(12))
                    })
                })
                .setPositiveButton(android.R.string.ok, null).show()
        }.setNegativeButton(android.R.string.cancel, null).show()
    }

    companion object {
        const val EXTRA_DOMAIN = "domain"
        const val EXTRA_FINGERPRINT = "fingerprint"
        const val EXTRA_HOST = "host"
        const val EXTRA_PORT = "port"
        const val EXTRA_RATIO = "ratio"
        const val EXTRA_RATIO_KEY = "ratioKey"
        const val EXTRA_PLACEMENT = "placement"
        const val EXTRA_DOMAIN_RESULT = "resultDomain"
        const val EXTRA_FINGERPRINT_RESULT = "resultFingerprint"
        const val EXTRA_LEGACY_RESULT = "resultLegacyTcp"
    }
}
