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
import android.view.View
import android.widget.AdapterView
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import dev.swingrdp.app.R

/**
 * All Display settings in one dedicated screen. Values are staged and only
 * written by "Save settings & return"; Back and "Back without saving" discard.
 * Legacy TCP and Built-in Input settings are returned to the caller as well.
 */
class SettingsActivity : Activity() {
    private lateinit var languageSpinner: Spinner
    private lateinit var themeSpinner: Spinner
    private lateinit var qualitySpinner: Spinner
    private lateinit var qualityCustomButton: Button
    private var pendingCustomQuality = 0
    private lateinit var audioSpinner: Spinner
    private lateinit var audioQualitySpinner: Spinner
    private lateinit var immersive: Switch
    private lateinit var domainField: EditText
    private lateinit var trustContainer: LinearLayout
    private lateinit var trustStore: CertificateTrust.Store
    private lateinit var placementSpinner: Spinner
    private lateinit var ratioSlider: SeekBar
    private lateinit var ratioLabel: TextView
    private lateinit var backModeSpinner: Spinner
    private lateinit var gestureExclusion: Switch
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
        trustStore = CertificateTrustStore.from(this)

        val horizontal = horizontalMargin()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.app_bg))
            setPadding(horizontal, dp(16), horizontal, dp(16))
            ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
                val edge = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() or
                        WindowInsetsCompat.Type.displayCutout(),
                )
                view.setPadding(
                    horizontal + edge.left, dp(16) + edge.top,
                    horizontal + edge.right, dp(16) + edge.bottom,
                )
                insets
            }
        }
        root.addView(title(getString(R.string.ux_settings)).apply {
            setPadding(0, 0, 0, dp(8))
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
        root.addView(hintText(getString(R.string.ux_hide_system_bars_hint)))

        // ---- RDP connection ----
        root.addView(sectionHeading(getString(R.string.ux_rdp)))
        domainField = editText(R.string.ux_domain).apply { setText(domain) }
        root.addView(domainField)
        root.addView(sectionHeading(getString(R.string.ux_certificates)))
        root.addView(hintText(getString(R.string.ux_certificates_hint)))
        trustContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(trustContainer)
        renderCertificateTrust()
        qualitySpinner = spinner(
            listOf(
                getString(R.string.ux_quality_auto),
                getString(R.string.ux_quality_balanced),
                getString(R.string.ux_quality_low),
                getString(R.string.ux_quality_custom),
            ),
            AppSettings.connectionQuality(this).coerceIn(0, 3),
        )
        root.addView(field(getString(R.string.ux_connection_quality), qualitySpinner))
        pendingCustomQuality = AppSettings.qualityCustom(this)
        qualityCustomButton = action(getString(R.string.ux_quality_custom_button)) {
            showCustomQualityDialog()
        }
        root.addView(qualityCustomButton)
        qualitySpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: AdapterView<*>?,
                view: View?,
                position: Int,
                id: Long,
            ) {
                updateCustomQualityVisibility()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        updateCustomQualityVisibility()
        audioSpinner = spinner(
            listOf(
                getString(R.string.ux_audio_on),
                getString(R.string.ux_audio_off),
            ),
            if (AppSettings.audioPlayback(this)) 0 else 1,
        )
        root.addView(field(getString(R.string.ux_audio_playback), audioSpinner))
        audioQualitySpinner = spinner(
            listOf(
                getString(R.string.ux_audio_quality_standard),
                getString(R.string.ux_audio_quality_low),
            ),
            AppSettings.audioQuality(this),
        )
        root.addView(field(getString(R.string.ux_audio_quality), audioQualitySpinner))
        audioQualitySpinner.isEnabled = audioSpinner.selectedItemPosition == 0
        audioSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: AdapterView<*>?,
                view: View?,
                position: Int,
                id: Long,
            ) {
                audioQualitySpinner.isEnabled = position == 0
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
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
        backModeSpinner = spinner(
            listOf(
                getString(R.string.ux_back_once),
                getString(R.string.ux_back_twice),
            ),
            if (prefs.getInt("backPressMode", 0) == 1) 1 else 0,
        )
        root.addView(field(getString(R.string.ux_back_menu), backModeSpinner))
        root.addView(hintText(getString(R.string.ux_back_menu_hint)))
        gestureExclusion = Switch(this).apply {
            setText(R.string.ux_gesture_exclusion)
            isChecked = prefs.getBoolean("gestureExclusion", false)
        }
        root.addView(gestureExclusion)
        root.addView(hintText(getString(R.string.ux_gesture_exclusion_hint)))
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
        root.addView(action(getString(R.string.ux_licenses), alt = true) {
            startActivity(Intent(this, AppInfoActivity::class.java))
        })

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
        DisplayUi.save(
            this,
            languageValues[languageSpinner.selectedItemPosition],
            themeValues[themeSpinner.selectedItemPosition],
        )
        AppSettings.setConnectionQuality(this, qualitySpinner.selectedItemPosition)
        AppSettings.setQualityCustom(this, pendingCustomQuality)
        AppSettings.setAudioPlayback(this, audioSpinner.selectedItemPosition == 0)
        AppSettings.setAudioQuality(this, audioQualitySpinner.selectedItemPosition)
        getSharedPreferences("interface", MODE_PRIVATE).edit()
            .putBoolean("immersiveSession", immersive.isChecked)
            .putString("inputPlacement", placements[placementSpinner.selectedItemPosition].name)
            .putInt(ratioKey, ratio)
            .putInt("backPressMode", if (backModeSpinner.selectedItemPosition == 1) 1 else 0)
            .putBoolean("gestureExclusion", gestureExclusion.isChecked)
            .apply()
        Toast.makeText(this, R.string.ux_settings_saved, Toast.LENGTH_SHORT).show()
        setResult(RESULT_OK, Intent()
            .putExtra(EXTRA_DOMAIN_RESULT, domainField.text.toString())
            .putExtra(EXTRA_LEGACY_RESULT, legacy.isChecked))
        finish()
    }

    private fun discard() {
        setResult(RESULT_CANCELED)
        finish()
    }

    private fun renderCertificateTrust() {
        if (!::trustContainer.isInitialized) return
        trustContainer.removeAllViews()
        val snapshot = CertificateTrust.snapshot(trustStore)
        if (snapshot.unreadable || snapshot.ignored > 0) {
            trustContainer.addView(label(
                getString(R.string.ux_certificates_corrupt),
                13f,
                R.color.error,
            ).apply { setPadding(dp(4), dp(4), dp(4), dp(8)) })
        }
        if (snapshot.entries.isEmpty()) {
            trustContainer.addView(label(
                getString(R.string.ux_certificates_empty),
                13f,
                R.color.text_hint,
            ).apply { setPadding(dp(4), 0, dp(4), dp(8)) })
            return
        }
        for (entry in snapshot.entries) {
            trustContainer.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(4), 0, dp(12))
                addView(label(
                    CertificateRejection.formatEndpoint(entry.host, entry.port),
                    14f,
                    R.color.text_strong,
                ))
                addView(label(entry.fingerprint, 12f, R.color.text_primary).apply {
                    setTextIsSelectable(true)
                })
                if (entry.subject.isNotEmpty() || entry.issuer.isNotEmpty()) {
                    addView(label(
                        getString(
                            R.string.ux_certificate_subject_issuer,
                            entry.subject,
                            entry.issuer,
                        ),
                        12f,
                        R.color.text_hint,
                    ))
                }
                addView(action(getString(R.string.ux_certificate_remove), alt = true) {
                    confirmRemoveCertificate(entry)
                })
            })
        }
        trustContainer.addView(action(
            getString(R.string.ux_certificate_remove_all),
            alt = true,
        ) { confirmRemoveAllCertificates() })
    }

    private fun confirmRemoveCertificate(entry: CertificateTrust.Entry) {
        AlertDialog.Builder(this)
            .setTitle(R.string.ux_certificate_remove_title)
            .setMessage(getString(
                R.string.ux_certificate_remove_question,
                CertificateRejection.formatEndpoint(entry.host, entry.port),
            ))
            .setNegativeButton(R.string.ux_cancel, null)
            .setPositiveButton(R.string.ux_certificate_remove) { _, _ ->
                if (CertificateTrust.remove(trustStore, entry.host, entry.port)) {
                    renderCertificateTrust()
                    Toast.makeText(this, R.string.ux_certificate_removed, Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, R.string.ux_certificate_save_error, Toast.LENGTH_LONG).show()
                }
            }
            .show()
    }

    private fun confirmRemoveAllCertificates() {
        AlertDialog.Builder(this)
            .setTitle(R.string.ux_certificate_remove_all_title)
            .setMessage(R.string.ux_certificate_remove_all_question)
            .setNegativeButton(R.string.ux_cancel, null)
            .setPositiveButton(R.string.ux_certificate_remove_all) { _, _ ->
                if (CertificateTrust.clear(trustStore)) {
                    renderCertificateTrust()
                    Toast.makeText(this, R.string.ux_certificate_removed, Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, R.string.ux_certificate_save_error, Toast.LENGTH_LONG).show()
                }
            }
            .show()
    }

    private fun updateCustomQualityVisibility() {
        if (!::qualityCustomButton.isInitialized) return
        val custom = qualitySpinner.selectedItemPosition == AppSettings.QUALITY_CUSTOM
        qualityCustomButton.visibility = if (custom) View.VISIBLE else View.GONE
    }

    private fun checkBox(label: String, checked: Boolean) = CheckBox(this).apply {
        text = label
        isChecked = checked
        textSize = 14f
        setTextColor(getColor(R.color.text_strong))
        setPadding(0, dp(4), 0, dp(4))
    }

    private fun showCustomQualityDialog() {
        val connectionLabels = listOf(
            getString(R.string.ux_connection_auto),
            getString(R.string.ux_connection_lan),
            getString(R.string.ux_connection_broadband_high),
            getString(R.string.ux_connection_broadband_low),
            getString(R.string.ux_connection_wan),
            getString(R.string.ux_connection_modem),
        )
        val connectionValues = listOf(
            AppSettings.CONNECTION_AUTODETECT,
            AppSettings.CONNECTION_LAN,
            AppSettings.CONNECTION_BROADBAND_HIGH,
            AppSettings.CONNECTION_BROADBAND_LOW,
            AppSettings.CONNECTION_WAN,
            AppSettings.CONNECTION_MODEM,
        )
        val current = pendingCustomQuality
        val currentType = AppSettings.customConnectionType(current)
        val connectionSpinner = spinner(
            connectionLabels,
            connectionValues.indexOf(currentType).coerceAtLeast(0),
        )
        val h264 = checkBox(
            getString(R.string.ux_custom_h264),
            current and AppSettings.CUSTOM_H264 != 0,
        )
        val remoteFx = checkBox(
            getString(R.string.ux_custom_remotefx),
            current and AppSettings.CUSTOM_REMOTEFX != 0,
        )
        val compression = checkBox(
            getString(R.string.ux_custom_compression),
            current and AppSettings.CUSTOM_COMPRESSION != 0,
        )
        val effects = checkBox(
            getString(R.string.ux_custom_disable_effects),
            current and AppSettings.CUSTOM_DISABLE_EFFECTS != 0,
        )
        val fontSmoothing = checkBox(
            getString(R.string.ux_custom_font_smoothing),
            current and AppSettings.CUSTOM_FONT_SMOOTHING != 0,
        )
        val composition = checkBox(
            getString(R.string.ux_custom_desktop_composition),
            current and AppSettings.CUSTOM_DESKTOP_COMPOSITION != 0,
        )

        fun applyRecommended(flags: Int) {
            h264.isChecked = flags and AppSettings.CUSTOM_H264 != 0
            remoteFx.isChecked = flags and AppSettings.CUSTOM_REMOTEFX != 0
            compression.isChecked = flags and AppSettings.CUSTOM_COMPRESSION != 0
            effects.isChecked = flags and AppSettings.CUSTOM_DISABLE_EFFECTS != 0
            fontSmoothing.isChecked = flags and AppSettings.CUSTOM_FONT_SMOOTHING != 0
            composition.isChecked = flags and AppSettings.CUSTOM_DESKTOP_COMPOSITION != 0
        }

        // Ignore the initial callback so the saved checkboxes are kept when the
        // dialog opens; only a user change of the connection type applies presets.
        var selectedConnection = connectionSpinner.selectedItemPosition
        connectionSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: AdapterView<*>?,
                view: View?,
                position: Int,
                id: Long,
            ) {
                if (position == selectedConnection) return
                selectedConnection = position
                applyRecommended(AppSettings.recommendedCustomQuality(connectionValues[position]))
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
            addView(field(getString(R.string.ux_custom_connection_type), connectionSpinner))
            addView(h264)
            addView(remoteFx)
            addView(compression)
            addView(effects)
            addView(fontSmoothing)
            addView(composition)
            addView(TextView(this@SettingsActivity).apply {
                text = getString(R.string.ux_custom_quality_hint)
                textSize = 12f
                setTextColor(getColor(R.color.text_hint))
                setPadding(0, dp(12), 0, 0)
            })
        }

        AlertDialog.Builder(this)
            .setTitle(R.string.ux_custom_quality_title)
            .setView(ScrollView(this).apply { addView(content) })
            .setPositiveButton(android.R.string.ok) { _, _ ->
                var flags = connectionValues[connectionSpinner.selectedItemPosition] shl
                    AppSettings.CUSTOM_CONNECTION_SHIFT
                if (h264.isChecked) flags = flags or AppSettings.CUSTOM_H264
                if (remoteFx.isChecked) flags = flags or AppSettings.CUSTOM_REMOTEFX
                if (compression.isChecked) flags = flags or AppSettings.CUSTOM_COMPRESSION
                if (effects.isChecked) flags = flags or AppSettings.CUSTOM_DISABLE_EFFECTS
                if (fontSmoothing.isChecked) flags = flags or AppSettings.CUSTOM_FONT_SMOOTHING
                if (composition.isChecked) flags = flags or AppSettings.CUSTOM_DESKTOP_COMPOSITION
                pendingCustomQuality = flags
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    companion object {
        const val EXTRA_DOMAIN = "domain"
        const val EXTRA_RATIO = "ratio"
        const val EXTRA_RATIO_KEY = "ratioKey"
        const val EXTRA_PLACEMENT = "placement"
        const val EXTRA_DOMAIN_RESULT = "resultDomain"
        const val EXTRA_LEGACY_RESULT = "resultLegacyTcp"
    }
}
