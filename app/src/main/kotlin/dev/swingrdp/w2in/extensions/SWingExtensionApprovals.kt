// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.w2in.extensions

import dev.swingrdp.w2in.W2inPackageStore
import org.json.JSONArray
import org.json.JSONObject

internal data class SWingExtensionApprovalRecord(
    val packageId: String,
    val signerFingerprint: String?,
    val installId: String,
    val packageSha256: String,
    val declarationSha256: String,
    val apiVersion: String,
    val semanticsRevision: String,
    val approved: Set<String>,
    val approvedAt: Long,
) {
    val identityKey: String
        get() = packageId + "\n" + (signerFingerprint ?: "unsigned:$installId")
}

/**
 * Host-side approvals for SWingRDP extension permissions.
 *
 * Approvals are deliberately bound to the package content hash and the
 * declaration hash. An update, rollback, key change or changed declaration
 * therefore starts without an approval. Malformed records are ignored.
 */
internal class SWingExtensionApprovals(private val store: Store) {
    interface Store {
        fun read(): String?
        fun write(value: String): Boolean
    }

    data class Snapshot(
        val records: List<SWingExtensionApprovalRecord> = emptyList(),
        val ignored: Int = 0,
        val unreadable: Boolean = false,
    )

    fun snapshot(): Snapshot = decode(store.read())

    fun recordFor(installed: W2inPackageStore.Installed): SWingExtensionApprovalRecord? {
        val key = identityKey(installed)
        return snapshot().records.firstOrNull { it.identityKey == key }
    }

    fun approved(
        installed: W2inPackageStore.Installed,
        declaration: SWingExtensionManifest,
    ): Set<String> {
        if (!installed.verificationRecordComplete || installed.manifest.integrity == null) {
            return emptySet()
        }
        val record = recordFor(installed) ?: return emptySet()
        if (record.packageSha256 != installed.identity.packageSha256 ||
            record.declarationSha256 != declaration.declarationSha256 ||
            record.apiVersion != declaration.apiVersion ||
            record.semanticsRevision != SEMANTICS_REVISION
        ) {
            return emptySet()
        }
        return record.approved intersect declaration.permissionIds
    }

    fun set(
        installed: W2inPackageStore.Installed,
        declaration: SWingExtensionManifest,
        permissions: Set<String>,
    ): Boolean {
        if (!installed.verificationRecordComplete || installed.manifest.integrity == null) return false
        val valid = permissions intersect declaration.permissionIds
        val key = identityKey(installed)
        val kept = snapshot().records.filterNot { it.identityKey == key }
        if (kept.size >= MAX_ENTRIES) return false
        val record = SWingExtensionApprovalRecord(
            packageId = installed.identity.id,
            signerFingerprint = installed.identity.signerKeySha256,
            installId = installed.installId,
            packageSha256 = installed.identity.packageSha256,
            declarationSha256 = declaration.declarationSha256,
            apiVersion = declaration.apiVersion,
            semanticsRevision = SEMANTICS_REVISION,
            approved = valid,
            approvedAt = System.currentTimeMillis(),
        )
        return store.write(encode(kept + record))
    }

    fun revokeAll(installed: W2inPackageStore.Installed): Boolean {
        val key = identityKey(installed)
        val current = snapshot().records
        val next = current.filterNot { it.identityKey == key }
        if (next.size == current.size) return true
        return store.write(encode(next))
    }

    fun decode(raw: String?): Snapshot {
        if (raw == null) return Snapshot()
        val array = try {
            JSONArray(raw)
        } catch (_: Exception) {
            return Snapshot(unreadable = true)
        }
        val parsed = mutableListOf<SWingExtensionApprovalRecord>()
        var ignored = 0
        for (index in 0 until array.length()) {
            if (index >= MAX_ENTRIES) {
                ignored += array.length() - index
                break
            }
            val item = array.optJSONObject(index)
            if (item == null) {
                ignored++
                continue
            }
            val record = decodeRecord(item)
            if (record == null) ignored++ else parsed += record
        }
        val entries = mutableListOf<SWingExtensionApprovalRecord>()
        parsed.groupBy { it.identityKey }.forEach { (_, group) ->
            if (group.distinct().size == 1) entries += group.first() else ignored += group.size
        }
        return Snapshot(
            entries.sortedWith(compareBy({ it.packageId }, { it.identityKey })),
            ignored,
        )
    }

    private fun decodeRecord(item: JSONObject): SWingExtensionApprovalRecord? {
        val packageId = item.optString("packageId")
        val installId = item.optString("installId")
        val packageSha256 = normalizeSha(item.optString("packageSha256")) ?: return null
        val declarationSha256 = normalizeSha(item.optString("declarationSha256")) ?: return null
        val apiVersion = item.optString("apiVersion")
        val semantics = item.optString("semanticsRevision")
        if (packageId.isBlank() || installId.isBlank() || apiVersion.isBlank() || semantics.isBlank()) {
            return null
        }
        val signerRaw = if (item.isNull("signerFingerprint")) null
        else item.optString("signerFingerprint")
        val signer = if (signerRaw.isNullOrBlank()) null else normalizeSha(signerRaw) ?: return null
        val approved = mutableSetOf<String>()
        val approvedArray = item.optJSONArray("approved") ?: JSONArray()
        for (index in 0 until approvedArray.length()) {
            val value = approvedArray.optString(index)
            if (value in SWingExtensionManifest.KNOWN_PERMISSIONS) approved += value
        }
        return SWingExtensionApprovalRecord(
            packageId = packageId,
            signerFingerprint = signer,
            installId = installId,
            packageSha256 = packageSha256,
            declarationSha256 = declarationSha256,
            apiVersion = apiVersion,
            semanticsRevision = semantics,
            approved = approved,
            approvedAt = item.optLong("approvedAt", 0L).coerceAtLeast(0L),
        )
    }

    fun encode(records: List<SWingExtensionApprovalRecord>): String {
        val array = JSONArray()
        records.forEach { record ->
            array.put(
                JSONObject().apply {
                    put("packageId", record.packageId)
                    put("signerFingerprint", record.signerFingerprint ?: JSONObject.NULL)
                    put("installId", record.installId)
                    put("packageSha256", record.packageSha256)
                    put("declarationSha256", record.declarationSha256)
                    put("apiVersion", record.apiVersion)
                    put("semanticsRevision", record.semanticsRevision)
                    put("approved", JSONArray(record.approved.sorted()))
                    put("approvedAt", record.approvedAt)
                },
            )
        }
        return array.toString()
    }

    private fun identityKey(installed: W2inPackageStore.Installed): String =
        installed.identity.id + "\n" +
            (installed.identity.signerKeySha256
                ?: "unsigned:${installed.installId}")

    private fun normalizeSha(value: String): String? {
        val normalized = value.trim().lowercase()
        return normalized.takeIf {
            it.length == 64 && it.all { ch -> ch in '0'..'9' || ch in 'a'..'f' }
        }
    }

    companion object {
        const val SEMANTICS_REVISION = "1"
        private const val MAX_ENTRIES = 64
    }
}
