// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.ResultReceiver
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import dev.swingrdp.app.R
import java.io.IOException

internal class InputSelection(private val activity: Activity) {
    private val catalog = InputCatalog(activity)
    private var popup: PopupWindow? = null
    private val approvals = activity.getSharedPreferences("input-approvals", Context.MODE_PRIVATE)

    fun currentTitle(): String {
        val state = InputUiState.snapshot()
        val hash = state.target?.hash?.takeIf { state.showGuest || state.launching }
        return hash?.let { catalog.list().firstOrNull { entry -> entry.sha256() == it }?.title() }
            ?: activity.getString(R.string.ux_built_in_input)
    }

    fun show(anchor: View? = null, region: Rect? = null) {
        val state = InputUiState.snapshot()
        if (state.launching || state.updating) return
        val active = state.target?.hash?.takeIf { state.showGuest }
        val canLaunch = RuntimePane.matchingUid(activity) >= 0
        val approved = catalog.list().filter { approvals.getBoolean(it.sha256(), false) && catalog.eligibility(it).isEmpty() }
        val titles = listOf(activity.getString(R.string.ux_built_in_input)) + approved.map { entry ->
            if (approved.count { it.title() == entry.title() } == 1) entry.title() else "${entry.title()} · ${entry.version()}"
        }
        val activeIndex = approved.indexOfFirst { it.sha256() == active } + 1
        fun choose(index: Int) {
            val current = InputUiState.snapshot()
            if (current.launching || current.updating) return
            val entry = approved.getOrNull(index - 1)
            if (entry?.sha256() == current.target?.hash?.takeIf { current.showGuest }) return
            if (entry == null) InputUiState.builtIn(activity) else confirmTcp(entry)
        }

        if (anchor == null || region == null) {
            val builder = AlertDialog.Builder(activity).setTitle(R.string.ux_switch_input)
                .setSingleChoiceItems(titles.toTypedArray(), activeIndex) { selection, index ->
                    if (index == 0 || canLaunch) { selection.dismiss(); choose(index) }
                }.setNegativeButton(android.R.string.cancel, null)
            if (!canLaunch && approved.isNotEmpty()) builder.setNeutralButton(R.string.ux_runtime_management) { _, _ ->
                activity.startActivity(InputCatalogActivity.runtimeIntent(activity))
            }
            val dialog = builder.show()
            if (!canLaunch && approved.isNotEmpty()) dialog.listView.alpha = .8f
            return
        }

        dismiss()
        val panel = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(activity.dp(8), activity.dp(4), activity.dp(8), activity.dp(4))
        }
        val rows = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        titles.forEachIndexed { index, title ->
            val label = if (index == activeIndex) activity.getString(R.string.ux_active_input, title) else title
            rows.addView(activity.action(label, index == activeIndex) { dismiss(); choose(index) }.apply {
                isEnabled = index == 0 || canLaunch
            })
        }
        panel.addView(ScrollView(activity).apply { addView(rows) }, LinearLayout.LayoutParams(-1, 0, 1f))
        if (!canLaunch && approved.isNotEmpty()) {
            panel.addView(activity.action(activity.getString(R.string.ux_runtime_management)) {
                dismiss()
                activity.startActivity(InputCatalogActivity.runtimeIntent(activity))
            })
        }
        panel.addView(activity.action(activity.getString(android.R.string.cancel)) { dismiss() })
        popup = PopupWindow(panel, region.width(), region.height(), true).apply {
            setBackgroundDrawable(activity.box())
            elevation = activity.dp(6).toFloat()
            isOutsideTouchable = true
            isTouchModal = false
            inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
            setOnDismissListener { popup = null }
            // This window covers the guest's on-top SurfaceView without detaching it.
            showAsDropDown(anchor, region.left, region.top - anchor.height, Gravity.LEFT)
        }
    }

    fun dismiss() { popup?.dismiss() }

    private fun confirmTcp(entry: InputCatalog.Entry) {
        if (HostRuntime.legacy.isEnabled) { launch(entry); return }
        AlertDialog.Builder(activity).setTitle(R.string.ux_legacy_tcp)
            .setMessage(R.string.ux_legacy_explanation).setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.ux_tcp_disabled_apply) { _, _ -> launch(entry) }
            .setPositiveButton(R.string.ux_tcp_enable_apply) { _, _ ->
                try { HostRuntime.legacy.start(); launch(entry) }
                catch (_: IOException) { error(activity.getString(R.string.ux_tcp_port_error)) }
            }.show()
    }

    private fun launch(entry: InputCatalog.Entry) {
        val state = InputUiState.snapshot()
        if (state.launching || state.updating || state.target?.hash == entry.sha256() && state.showGuest) return
        if (!approvals.getBoolean(entry.sha256(), false) || catalog.eligibility(entry).isNotEmpty() ||
            RuntimePane.matchingUid(activity) < 0) {
            error(activity.getString(R.string.ux_input_unavailable))
            return
        }
        val app = activity.applicationContext
        val attempt = InputUiState.begin(app, entry)
        fun complete(slot: Int, problem: String?) {
            if (InputUiState.complete(app, attempt, entry, slot, problem) && problem != null && !activity.isDestroyed) error(problem)
        }
        val result = object : ResultReceiver(Handler(activity.mainLooper)) {
            override fun onReceiveResult(code: Int, data: Bundle?) {
                val slot = data?.getInt("slot", -1) ?: -1
                if (code == Activity.RESULT_OK && slot in 0..7) complete(slot, null)
                else complete(-1, data?.getString("reason") ?: activity.getString(R.string.ux_input_unavailable))
            }
        }
        try { RuntimePane.launch(activity, entry, RuntimePane.viewport(activity), result) }
        catch (_: ActivityNotFoundException) { complete(-1, activity.getString(R.string.ux_input_unavailable)) }
        catch (_: SecurityException) { complete(-1, activity.getString(R.string.ux_input_unavailable)) }
        catch (_: IllegalStateException) { complete(-1, activity.getString(R.string.ux_input_unavailable)) }
    }

    private fun error(message: String) {
        AlertDialog.Builder(activity).setTitle(R.string.ux_input_unavailable).setMessage(message)
            .setPositiveButton(android.R.string.ok, null).show()
    }
}
