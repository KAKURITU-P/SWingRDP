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
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Switch
import dev.swingrdp.app.R

internal class ConnectionPage(
    private val activity: Activity,
    private val onConnect: (ProfileStore.Profile, String) -> Unit,
    private val onSave: (MutableList<ProfileStore.Profile>) -> Boolean,
    manageInput: () -> Unit,
    settings: () -> Unit,
) : ScrollView(activity) {
    private val form = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(activity.dp(4), 0, activity.dp(4), activity.dp(12))
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        isFocusableInTouchMode = true
    }
    private var profiles: List<ProfileStore.Profile> = emptyList()
    private var selected = -1
    private var domain = ""
    private var fingerprint = ""
    private var fingerprintEndpoint: Pair<String, Int>? = null
    private var available = true
    private val preset = activity.action(activity.getString(R.string.ux_new_preset)) { showPresets() }
    private val name = field(R.string.ux_preset_name)
    private val host = field(R.string.ux_host)
    private val port = field(R.string.ux_port, InputType.TYPE_CLASS_NUMBER)
    private val user = field(R.string.ux_user)
    private val password = field(R.string.ux_password, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
    private val remember = Switch(activity).apply { setText(R.string.ux_remember_password) }
    private val custom = field(R.string.ux_custom_resolution)
    private val modes = DesktopSize.modes
    private val resolution = Spinner(activity).apply {
        background = activity.box(R.color.surface, R.color.border)
        setPadding(activity.dp(12), activity.dp(10), activity.dp(28), activity.dp(10))
        minimumHeight = activity.dp(48)
        adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item,
            listOf(activity.getString(R.string.ux_auto), "16:9", "16:10", "4:3", "21:9",
                activity.getString(R.string.ux_custom_ratio), "1920 × 1080", "1600 × 900", "1280 × 720",
                activity.getString(R.string.ux_custom_pixels)))
        onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                custom.visibility = if (modes[position].startsWith("custom")) View.VISIBLE else View.GONE
            }
        }
    }
    private val input = InputPickerView(activity).apply {
        onAdd = { manageInput() }
        onManage = { manageInput() }
    }
    private val connect = activity.action(activity.getString(R.string.ux_connect), true) {
        collect()?.let { onConnect(it, password.text.toString()) }
    }
    private val save = activity.action(activity.getString(R.string.ux_save_preset)) { savePreset() }
    private val delete = activity.action(activity.getString(R.string.ux_delete_preset)) { deletePreset() }

    init {
        addView(form)
        form.addView(activity.label(activity.getString(R.string.ux_connection_preset)))
        form.addView(preset)
        listOf(name, host, port, user, password, remember).forEach { form.addView(it) }
        form.addView(activity.label(activity.getString(R.string.ux_remote_resolution)))
        form.addView(resolution, LinearLayout.LayoutParams(-1, activity.dp(48)))
        form.addView(custom)
        form.addView(activity.label(activity.getString(R.string.ux_input)))
        form.addView(input)
        form.addView(connect)
        form.addView(LinearLayout(activity).apply { addWeighted(save); addWeighted(delete) })
        form.addView(activity.action(activity.getString(R.string.ux_advanced)) { settings() })
        bind(-1)
    }

    fun load(list: List<ProfileStore.Profile>, canSave: Boolean, state: Bundle?) {
        profiles = list
        available = canSave
        bind(state?.getInt("preset", -1)?.takeIf { it in profiles.indices } ?: -1)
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

    fun refreshInputs() = input.refresh()

    fun showConnectionOptions() {
        val fields = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(activity.dp(20), 0, activity.dp(20), activity.dp(8))
        }
        val domainField = field(R.string.ux_domain).apply { setText(domain) }
        val pinApplies = draftAddress()?.let(::pinMatches) ?: (fingerprintEndpoint == null)
        val pin = field(R.string.ux_certificate_fingerprint).apply {
            setText(fingerprint.takeIf { pinApplies }.orEmpty())
        }
        fields.addView(domainField)
        fields.addView(pin)
        fields.addView(activity.label(activity.getString(R.string.ux_certificate_explanation), 12f, R.color.text_muted))
        val dialog = AlertDialog.Builder(activity).setTitle(R.string.ux_connection_options)
            .setView(fields).setNegativeButton(android.R.string.cancel, null).setPositiveButton(android.R.string.ok, null).show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val normalized = ProfileStore.normalizeFingerprint(pin.text.toString())
            if (normalized == null) { pin.error = activity.getString(R.string.ux_invalid_fingerprint); return@setOnClickListener }
            domain = domainField.text.toString()
            fingerprint = normalized
            fingerprintEndpoint = draftAddress()?.let { it.host() to it.port() }
            dialog.dismiss()
        }
    }

    private fun field(hint: Int, kind: Int = InputType.TYPE_CLASS_TEXT) = EditText(activity).apply {
        setHint(hint)
        inputType = kind
        setSingleLine(true)
        isSaveEnabled = false
        // WingRDP's shared boxed form control: square corners, surface fill, 1dp border.
        background = activity.box(R.color.surface, R.color.border)
        setPadding(activity.dp(12), activity.dp(12), activity.dp(12), activity.dp(12))
        minimumHeight = activity.dp(48)
        setTextColor(activity.getColor(R.color.text_primary))
        setHintTextColor(activity.getColor(R.color.text_hint))
    }

    private fun showPresets() {
        val choices = listOf(activity.getString(R.string.ux_new_preset)) + profiles.map { it.name }
        AlertDialog.Builder(activity).setTitle(R.string.ux_connection_preset)
            .setSingleChoiceItems(choices.toTypedArray(), selected + 1) { dialog, position -> bind(position - 1); dialog.dismiss() }
            .setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun bind(index: Int) {
        selected = index
        val profile = profiles.getOrNull(index)
        preset.text = profile?.name ?: activity.getString(R.string.ux_new_preset)
        name.setText(profile?.name.orEmpty())
        host.setText(profile?.host.orEmpty())
        port.setText((profile?.port ?: ProfileStore.DEFAULT_PORT).toString())
        user.setText(profile?.user.orEmpty())
        password.setText(profile?.password.orEmpty())
        remember.isChecked = !profile?.password.isNullOrEmpty()
        domain = profile?.domain.orEmpty()
        fingerprint = profile?.fingerprint.orEmpty()
        fingerprintEndpoint = profile?.let { it.host to it.port }
        val mode = profile?.resolution ?: ProfileStore.DEFAULT_RESOLUTION
        val indexOfMode = modes.indexOf(mode)
        setResolution(indexOfMode.takeIf { it >= 0 } ?: if (':' in mode) 5 else 9,
            mode.takeIf { indexOfMode < 0 }.orEmpty())
        save.isEnabled = available
        delete.isEnabled = available && profile != null
    }

    private fun setResolution(index: Int, value: String) {
        resolution.setSelection(index)
        custom.setText(value)
        custom.visibility = if (modes[index].startsWith("custom")) View.VISIBLE else View.GONE
    }

    private fun draftAddress() = runCatching {
        ConnectionFields.parse(host.text.toString(), port.text.toString(), user.text.toString(), domain)
    }.getOrNull()

    private fun pinMatches(address: RdpController.Address): Boolean = fingerprintEndpoint?.let { (host, port) ->
        address.host().equals(host, true) && address.port() == port
    } ?: true

    private fun collect(): ProfileStore.Profile? {
        val address = try { ConnectionFields.parse(host.text.toString(), port.text.toString(), user.text.toString(), domain) }
        catch (error: IllegalArgumentException) { host.error = error.message; host.requestFocus(); return null }
        val mode = modes[resolution.selectedItemPosition.coerceAtLeast(0)]
        val requested = if (mode.startsWith("custom")) custom.text.toString() else mode
        val normalized = DesktopSize.normalize(requested)
        if (normalized == null || (mode == "custom ratio" && ':' !in normalized) || (mode == "custom pixels" && 'x' !in normalized)) {
            custom.error = activity.getString(if (mode == "custom ratio") R.string.ux_invalid_ratio else R.string.ux_invalid_pixels)
            custom.requestFocus()
            return null
        }
        return ProfileStore.Profile(name.text.toString().trim().ifEmpty { address.host() }, address.host(), address.user(),
            if (remember.isChecked) password.text.toString() else "", address.port(), address.domain(), normalized,
            if (pinMatches(address)) fingerprint else "")
    }

    private fun savePreset() {
        val profile = collect() ?: return
        val index = selected.takeIf { it >= 0 } ?: profiles.size
        val next = profiles.toMutableList().apply { if (index == size) add(profile) else set(index, profile) }
        val typedPassword = password.text.toString()
        if (onSave(next)) {
            profiles = next
            bind(index)
            if (!remember.isChecked) password.setText(typedPassword)
        }
    }

    private fun deletePreset() {
        val index = selected
        val profile = profiles.getOrNull(index) ?: return
        AlertDialog.Builder(activity).setTitle(R.string.ux_delete_question).setMessage(profile.name)
            .setNegativeButton(android.R.string.cancel, null).setPositiveButton(R.string.ux_delete_preset) { _, _ ->
                val next = profiles.toMutableList().apply { removeAt(index) }
                if (onSave(next)) { profiles = next; bind(-1) }
            }.show()
    }
}
