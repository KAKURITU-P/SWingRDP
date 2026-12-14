// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import dev.swingrdp.app.R
import dev.swingrdp.w2in.W2inPackageStore

/** Input entry points for the connection screen. In-session switching is in the Input pane. */
internal class InputSelection(private val activity: Activity) {
    fun currentTitle(): String {
        val active = W2inPackageStore(activity).active()
        return active?.let { "${it.identity.name} ${it.identity.version}" }
            ?: activity.getString(R.string.ux_built_in_input)
    }

    fun show() {
        AlertDialog.Builder(activity)
            .setTitle(R.string.ux_switch_input)
            .setItems(
                arrayOf(activity.getString(R.string.ux_built_in_input), "W2IN Input"),
            ) { _, index ->
                if (index == 1) {
                    activity.startActivity(Intent(activity, W2inActivity::class.java))
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    fun dismiss() {}
}
