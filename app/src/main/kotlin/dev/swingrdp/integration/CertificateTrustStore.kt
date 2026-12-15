/*
 * Android storage for endpoint certificate trust, adapted from WingRDP
 * CertificateTrustStore.kt (KAKURITU-P/WingRDP at v1.5.0).
 * SPDX-License-Identifier: Apache-2.0
 */
package dev.swingrdp.integration

import android.content.Context

/** Android-backed storage for [CertificateTrust]. */
internal object CertificateTrustStore {
    private const val PREFS = "wingrdp_certificate_trust"
    private const val KEY_ENTRIES = "trusted_certificates_json"
    private const val KEY_PROFILE_PIN_MIGRATION = "profile_pin_migration_v1"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun from(context: Context): CertificateTrust.Store {
        val prefs = prefs(context)
        return object : CertificateTrust.Store {
            override fun read(): String? = prefs.getString(KEY_ENTRIES, null)

            override fun write(value: String): Boolean =
                prefs.edit().putString(KEY_ENTRIES, value).commit()
        }
    }

    /** Prevents a deleted trust entry from being re-imported from an old preset. */
    fun profilePinMigrationDone(context: Context): Boolean =
        prefs(context).getBoolean(KEY_PROFILE_PIN_MIGRATION, false)

    fun markProfilePinMigrationDone(context: Context): Boolean =
        prefs(context).edit().putBoolean(KEY_PROFILE_PIN_MIGRATION, true).commit()
}
