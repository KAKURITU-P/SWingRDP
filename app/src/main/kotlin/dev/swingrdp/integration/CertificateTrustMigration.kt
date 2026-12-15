// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

/**
 * One-time import of the certificate pins that older SWingRDP versions stored
 * inside connection presets.
 *
 * The import never broadens trust:
 * - a pin is keyed by the preset's normalized host and port;
 * - two presets for the same endpoint with different pins import nothing;
 * - an existing endpoint entry is never replaced by an older preset pin.
 *
 * The caller must set the migration marker only when [Result.complete] is true,
 * so a failed write is retried while a deleted trust entry is not recreated.
 */
internal object CertificateTrustMigration {
    data class Result(
        val imported: Int = 0,
        val alreadyPresent: Int = 0,
        val ambiguousEndpoints: Int = 0,
        val conflictingEndpoints: Int = 0,
        val failed: Int = 0,
    ) {
        val complete: Boolean get() = failed == 0
    }

    fun migrate(
        store: CertificateTrust.Store,
        profiles: List<ProfileStore.Profile>,
    ): Result {
        val grouped = linkedMapOf<Pair<String, Int>, MutableSet<String>>()
        for (profile in profiles) {
            val fingerprint = CertificateTrust.normalizeFingerprint(profile.fingerprint)
                ?: continue
            val host = CertificateTrust.normalizeHost(profile.host)
            if (host.isEmpty() || profile.port !in 1..65535) continue
            grouped.getOrPut(host to profile.port) { mutableSetOf() }.add(fingerprint)
        }
        var imported = 0
        var alreadyPresent = 0
        var ambiguous = 0
        var conflicting = 0
        var failed = 0
        for ((endpoint, pins) in grouped) {
            if (pins.size != 1) {
                ambiguous++
                continue
            }
            val pin = pins.first()
            val existing = CertificateTrust.snapshot(store).entryFor(endpoint.first, endpoint.second)
            if (existing != null) {
                if (existing.fingerprint == pin) alreadyPresent++ else conflicting++
                continue
            }
            if (CertificateTrust.record(store, endpoint.first, endpoint.second, pin)) imported++
            else failed++
        }
        return Result(imported, alreadyPresent, ambiguous, conflicting, failed)
    }
}
