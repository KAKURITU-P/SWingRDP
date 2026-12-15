/*
 * Application information and offline third-party license viewer.
 * Uses the shared WingUi building blocks of the settings screen.
 * SPDX-License-Identifier: Apache-2.0
 */
package dev.swingrdp.integration

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.swingrdp.app.R

class AppInfoActivity : Activity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(DisplayUi.wrap(newBase))
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val info = packageManager.getPackageInfo(packageName, 0)
        val version = info.versionName.orEmpty()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.app_bg))
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        root.addView(title(getString(R.string.ux_app_info_title)).apply {
            setPadding(0, 0, 0, dp(12))
        })
        root.addView(label(getString(R.string.ux_app_name), 18f, R.color.text_strong))
        root.addView(label(
            getString(R.string.ux_app_version_value, version, info.longVersionCode),
            14f,
            R.color.text_muted,
        ).apply { setPadding(0, dp(2), 0, dp(8)) })
        root.addView(label(
            getString(R.string.ux_app_developer, getString(R.string.ux_app_developer_name)),
        ))
        root.addView(action(getString(R.string.ux_app_project_name), alt = true) {
            open("https://github.com/KAKURITU-P/SWingRDP")
        })

        root.addView(sectionHeading(getString(R.string.ux_app_license_section)))
        root.addView(licenseRow(LicenseComponent(
            name = "SWingRDP",
            version = version,
            license = "Apache License 2.0",
            copyright = "Copyright 2026 かくりつ（確率P）",
            url = "https://github.com/KAKURITU-P/SWingRDP",
            licenseAsset = "SWingRDP-LICENSE",
        )), rowParams())

        root.addView(sectionHeading(getString(R.string.ux_third_party_title)))
        root.addView(hintText(getString(R.string.ux_third_party_hint)))
        LicenseCatalog.thirdParty.forEach { component ->
            root.addView(licenseRow(component), rowParams())
        }

        root.addView(sectionHeading(getString(R.string.ux_w2in_boundary_title)))
        root.addView(hintText(
            getString(R.string.ux_w2in_boundary) + "\n\n" +
                getString(R.string.ux_w2in_license_unavailable),
        ))

        root.addView(sectionHeading(getString(R.string.ux_build_only_title)))
        root.addView(hintText(getString(R.string.ux_build_only_note)))

        setContentView(ScrollView(this).apply {
            setBackgroundColor(getColor(R.color.app_bg))
            isFillViewport = true
            addView(root, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
            ))
        })
    }

    private fun rowParams() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT,
    ).apply { topMargin = dp(6) }

    private fun licenseRow(entry: LicenseComponent): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = box(R.color.surface, R.color.border_alt)
        setPadding(dp(12), dp(10), dp(12), dp(10))
        addView(label(entry.name, 14f, R.color.text_strong))
        val summary = listOf(entry.version, entry.license)
            .filter { it.isNotEmpty() }
            .joinToString(" · ")
        if (summary.isNotEmpty()) {
            addView(label(summary, 12f, R.color.text_muted).apply {
                setPadding(0, dp(2), 0, 0)
            })
        }
        setOnClickListener { showLicense(entry) }
    }

    private fun showLicense(entry: LicenseComponent) {
        val metadata = buildList {
            if (entry.version.isNotEmpty()) add(getString(R.string.ux_license_version, entry.version))
            if (entry.license.isNotEmpty()) add(getString(R.string.ux_license_license, entry.license))
            if (entry.copyright.isNotEmpty()) add(getString(R.string.ux_license_copyright, entry.copyright))
            if (entry.url.isNotEmpty()) add(entry.url)
        }.joinToString("\n")
        val body = buildString {
            if (metadata.isNotEmpty()) append(metadata).append("\n\n")
            append(readAsset(entry.licenseAsset))
            entry.noticeAsset?.let { notice ->
                append("\n\n").append(getString(R.string.ux_license_notice)).append("\n\n")
                append(readAsset(notice))
            }
        }
        val text = TextView(this).apply {
            text = body
            textSize = 12f
            setTextColor(getColor(R.color.text_primary))
            setTextIsSelectable(true)
            setPadding(dp(18), dp(12), dp(18), dp(12))
        }
        val builder = AlertDialog.Builder(this)
            .setTitle(entry.name)
            .setView(ScrollView(this).apply {
                setBackgroundColor(getColor(R.color.surface))
                addView(text)
            })
            .setPositiveButton(android.R.string.ok, null)
        if (entry.url.isNotEmpty()) {
            builder.setNeutralButton(R.string.ux_open_project) { _, _ -> open(entry.url) }
        }
        builder.show()
    }

    private fun readAsset(name: String): String = try {
        assets.open(LicenseCatalog.assetPath(name)).bufferedReader().use { it.readText() }
            .ifBlank { getString(R.string.ux_license_read_failed) }
    } catch (_: Exception) {
        getString(R.string.ux_license_read_failed)
    }

    private fun open(url: String) {
        if (url.isEmpty()) return
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            AlertDialog.Builder(this)
                .setMessage(getString(R.string.ux_open_link_failed, url))
                .setPositiveButton(android.R.string.ok, null)
                .show()
        }
    }
}
