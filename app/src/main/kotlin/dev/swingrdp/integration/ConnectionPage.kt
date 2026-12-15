/*
 * Connection form and preset interaction adapted from WingRDP MainActivity.kt.
 * SPDX-License-Identifier: Apache-2.0
 */
package dev.swingrdp.integration

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.AdapterView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Switch
import dev.swingrdp.app.R

internal class ConnectionPage(
    private val activity: Activity,
    private val onConnect: (ProfileStore.Profile, String) -> Unit,
    private val onSave: (MutableList<ProfileStore.Profile>) -> Boolean,
    private val manageInput: () -> Unit,
    private val settings: () -> Unit,
) : ScrollView(activity) {
    private val form = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(activity.dp(32), activity.dp(8), activity.dp(32), activity.dp(8))
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        isFocusableInTouchMode = true
    }
    private var profiles: List<ProfileStore.Profile> = emptyList()
    private var selected = -1
    private var domain = ""
    private var fingerprint = ""
    private var fingerprintEndpoint: Pair<String, Int>? = null
    private var available = true

    private val presetSpinner = Spinner(activity).apply {
        background = activity.box(R.color.surface, R.color.border)
        setPadding(activity.dp(12), activity.dp(10), activity.dp(28), activity.dp(10))
        minimumHeight = activity.dp(48)
        adapter = WingSpinnerAdapter(activity, listOf(activity.getString(R.string.ux_no_presets)))
        onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (position == selected + 1) return
                if (position <= 0) selectPreset(-1) else applyProfile(position - 1)
            }
        }
    }
    private val name = activity.editText(R.string.ux_preset_name)
    private val host = activity.editText(R.string.ux_host)
    private val port = activity.editText(R.string.ux_port, InputType.TYPE_CLASS_NUMBER)
    private val user = activity.editText(R.string.ux_user)
    private val password = activity.passwordField(R.string.ux_password)
    private val remember = Switch(activity).apply { setText(R.string.ux_remember_password) }
    private val custom = activity.editText(R.string.ux_custom_resolution)
    private val modes = DesktopSize.modes
    private val resolutionLabels = listOf(
        activity.getString(R.string.ux_auto), "16:9", "16:10", "4:3", "21:9",
        activity.getString(R.string.ux_custom_ratio), "1920 × 1080", "1600 × 900", "1280 × 720",
        activity.getString(R.string.ux_custom_pixels),
    )
    private val resolution = activity.spinner(resolutionLabels, 0).apply {
        onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                custom.visibility = if (modes[position].startsWith("custom")) View.VISIBLE else View.GONE
            }
        }
    }
    private val inputSelector = InputSelectorView(activity)
    private val connect = activity.action(activity.getString(R.string.ux_connect), primary = true) {
        collect()?.let { onConnect(it, password.text.toString()) }
    }
    private val save = activity.action(activity.getString(R.string.ux_save_preset)) { savePreset() }
    private val delete = activity.action(activity.getString(R.string.ux_delete_preset), alt = true) { deletePreset() }

    init {
        addView(form)
        form.addView(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = activity.box(R.color.surface_alt, R.color.border_alt)
            setPadding(activity.dp(16), activity.dp(12), activity.dp(16), activity.dp(14))
            addView(activity.label(activity.getString(R.string.ux_connection_preset), 14f, R.color.label))
            addView(activity.label(activity.getString(R.string.ux_connection_preset_hint), 12f, R.color.text_muted).apply {
                setPadding(0, activity.dp(2), 0, activity.dp(6))
            })
            addView(presetSpinner, LinearLayout.LayoutParams(-1, -2))
        })
        form.addView(name)
        form.addView(host)
        form.addView(port)
        form.addView(user)
        form.addView(password)
        form.addView(remember)
        form.addView(activity.label(activity.getString(R.string.ux_remote_resolution)).apply {
            setPadding(0, activity.dp(12), 0, 0)
        })
        form.addView(resolution)
        form.addView(custom)
        form.addView(activity.label(activity.getString(R.string.ux_input)).apply {
            setPadding(0, activity.dp(12), 0, 0)
        })
        form.addView(inputSelector)
        form.addView(activity.action(activity.getString(R.string.ux_input_manage), alt = true) { manageInput() })
        form.addView(connect)
        form.addView(save)
        form.addView(delete)
        form.addView(activity.action(activity.getString(R.string.ux_advanced), alt = true) { settings() })
        port.setText(ProfileStore.DEFAULT_PORT.toString())
    }

    fun load(list: List<ProfileStore.Profile>, canSave: Boolean, state: Bundle?) {
        profiles = list
        available = canSave
        save.isEnabled = available
        selected = state?.getInt("preset")?.takeIf { it in profiles.indices } ?: -1
        if (state != null) {
            name.setText(state.getString("name"))
            host.setText(state.getString("host"))
            port.setText(state.getString("port"))
            user.setText(state.getString("user"))
            domain = state.getString("domain").orEmpty()
            fingerprint = state.getString("fingerprint").orEmpty()
            fingerprintEndpoint = state.getString("fingerprintHost")?.let { it to state.getInt("fingerprintPort") }
            remember.isChecked = state.getBoolean("remember")
            setResolution(state.getInt("resolution"), state.getString("custom").orEmpty())
        }
        refreshPresetSpinner()
        delete.isEnabled = available && selected >= 0
        form.requestFocus()
    }

    fun state() = Bundle().apply {
        putInt("preset", selected)
        putString("name", name.text.toString())
        putString("host", host.text.toString())
        putString("port", port.text.toString())
        putString("user", user.text.toString())
        putString("domain", domain)
        putString("fingerprint", fingerprint)
        fingerprintEndpoint?.let { (host, port) ->
            putString("fingerprintHost", host)
            putInt("fingerprintPort", port)
        }
        putBoolean("remember", remember.isChecked)
        putInt("resolution", resolution.selectedItemPosition.coerceAtLeast(0))
        putString("custom", custom.text.toString())
    }

    fun updateTrust(list: List<ProfileStore.Profile>, approved: RdpController.Address) {
        val previous = profiles.getOrNull(selected)
        profiles = list
        val address = draftAddress() ?: return
        if (address.host().equals(approved.host(), true) && address.port() == approved.port() &&
            (fingerprint.isEmpty() || fingerprint == previous?.fingerprint)) {
            fingerprint = approved.fingerprint()
            fingerprintEndpoint = approved.host() to approved.port()
        }
    }

    fun refreshInputs() = inputSelector.refresh()

    /** Domain and certificate pin of the connection being edited. */
    fun connectionOptions(): Bundle = Bundle().apply {
        putString("domain", domain)
        putString("fingerprint", fingerprint)
        putString("host", host.text.toString())
        putString("port", port.text.toString())
    }

    fun applyConnectionOptions(domain: String, fingerprintInput: String) {
        this.domain = domain
        val normalized = ProfileStore.normalizeFingerprint(fingerprintInput) ?: return
        if (normalized != fingerprint) {
            fingerprintEndpoint = draftAddress()?.let { it.host() to it.port() }
        }
        fingerprint = normalized
    }

    private fun refreshPresetSpinner() {
        val entries = presetEntries()
        presetSpinner.adapter = WingSpinnerAdapter(activity, entries)
        presetSpinner.setSelection((selected + 1).coerceIn(0, entries.size - 1), false)
    }

    private fun presetEntries(): List<String> =
        if (profiles.isEmpty()) listOf(activity.getString(R.string.ux_no_presets))
        else listOf(activity.getString(R.string.ux_choose_preset)) + profiles.map { it.name }

    /** Keeps the form but detaches it from a saved preset ("save as new"). */
    private fun selectPreset(index: Int) {
        selected = index
        delete.isEnabled = available && index >= 0
    }

    private fun applyProfile(index: Int) {
        val profile = profiles.getOrNull(index) ?: return
        selected = index
        name.setText(profile.name)
        host.setText(profile.host)
        port.setText(profile.port.toString())
        user.setText(profile.user)
        password.setText(profile.password)
        remember.isChecked = profile.password.isNotEmpty()
        domain = profile.domain
        fingerprint = profile.fingerprint
        fingerprintEndpoint = profile.host to profile.port
        val mode = profile.resolution
        val indexOfMode = modes.indexOf(mode)
        setResolution(indexOfMode.takeIf { it >= 0 } ?: if (':' in mode) 5 else 9,
            mode.takeIf { indexOfMode < 0 }.orEmpty())
        delete.isEnabled = available
    }

    private fun setResolution(index: Int, value: String) {
        resolution.setSelection(index.coerceIn(0, modes.size - 1))
        custom.setText(value)
        custom.visibility = if (modes[resolution.selectedItemPosition].startsWith("custom")) View.VISIBLE else View.GONE
    }

    private fun draftAddress() = runCatching {
        ConnectionFields.parse(host.text.toString(), port.text.toString(), user.text.toString(), domain)
    }.getOrNull()

    private fun pinMatches(address: RdpController.Address): Boolean = fingerprintEndpoint?.let { (host, port) ->
        address.host().equals(host, true) && address.port() == port
    } ?: true

    private fun collect(): ProfileStore.Profile? {
        val address = try {
            ConnectionFields.parse(host.text.toString(), port.text.toString(), user.text.toString(), domain)
        } catch (error: ConnectionFields.Invalid) {
            host.error = activity.getString(error.messageRes)
            host.requestFocus()
            return null
        }
        val mode = modes[resolution.selectedItemPosition.coerceAtLeast(0)]
        val requested = if (mode.startsWith("custom")) custom.text.toString() else mode
        val normalized = DesktopSize.normalize(requested)
        if (normalized == null || (mode == "custom ratio" && ':' !in normalized) ||
            (mode == "custom pixels" && 'x' !in normalized)) {
            custom.error = activity.getString(
                if (mode == "custom ratio") R.string.ux_invalid_ratio else R.string.ux_invalid_pixels,
            )
            custom.requestFocus()
            return null
        }
        return ProfileStore.Profile(
            name.text.toString().trim().ifEmpty { address.host() },
            address.host(),
            address.user(),
            if (remember.isChecked) password.text.toString() else "",
            address.port(),
            address.domain(),
            normalized,
            if (pinMatches(address)) fingerprint else "",
        )
    }

    private fun savePreset() {
        val profile = collect() ?: return
        val index = selected.takeIf { it in profiles.indices } ?: profiles.size
        val next = profiles.toMutableList().apply { if (index == size) add(profile) else set(index, profile) }
        val typedPassword = password.text.toString()
        if (onSave(next)) {
            profiles = next
            selected = index
            refreshPresetSpinner()
            delete.isEnabled = available
            if (!remember.isChecked) password.setText(typedPassword)
        }
    }

    private fun deletePreset() {
        val index = selected
        val profile = profiles.getOrNull(index) ?: return
        AlertDialog.Builder(activity).setTitle(R.string.ux_delete_question).setMessage(profile.name)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.ux_delete_preset) { _, _ ->
                val next = profiles.toMutableList().apply { removeAt(index) }
                if (onSave(next)) {
                    profiles = next
                    selected = -1
                    refreshPresetSpinner()
                    delete.isEnabled = false
                }
            }.show()
    }
}
