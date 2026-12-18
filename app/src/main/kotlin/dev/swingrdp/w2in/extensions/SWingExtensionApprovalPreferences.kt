// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.w2in.extensions

import android.content.Context

/** Android storage for [SWingExtensionApprovals]. */
internal object SWingExtensionApprovalPreferences {
    private const val PREFS = "swing_extension_approvals"
    private const val KEY = "approvals_json"

    fun from(context: Context): SWingExtensionApprovals.Store {
        val prefs = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return object : SWingExtensionApprovals.Store {
            override fun read(): String? = prefs.getString(KEY, null)
            override fun write(value: String): Boolean =
                prefs.edit().putString(KEY, value).commit()
        }
    }
}
