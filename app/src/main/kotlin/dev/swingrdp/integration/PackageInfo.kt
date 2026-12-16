// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import dev.swingrdp.w2in.W2inPackageStore
import dev.w2in.core.W2inPermission

/** One permission row for the shared information view. */
internal data class PermissionRow(
    val permission: W2inPermission,
    val required: Boolean,
    val reason: String,
    val approved: Boolean,
)

/**
 * Host-neutral package information used by both the import confirmation and
 * the installed-package detail screen.
 */
internal data class PackageInfoModel(
    val title: String,
    val sections: List<InfoSection>,
    val permissions: List<PermissionRow>,
    val riskKeys: List<String>,
)

/**
 * Adapts SWingRDP's package store to the presentation model ported from W2IN
 * Box. It does not re-check signatures or permissions; it only displays the
 * facts the store and approval store already produced.
 */
internal object PackageInfo {
    fun forInstalled(
        installed: W2inPackageStore.Installed,
        approved: Set<W2inPermission>,
        current: Boolean,
    ): PackageInfoModel {
        val signer = installed.identity.signerKeySha256
            ?.takeIf { installed.signature.present && installed.signature.verified }
        val facts = facts(installed, signer, signer, false)
        return PackageInfoModel(
            title = "${installed.identity.name} ${installed.identity.version}",
            sections = listOf(
                InfoSection("info_identity", listOf(
                    InfoRow("info_name", value = installed.identity.name),
                    InfoRow("info_id", value = installed.identity.id),
                    InfoRow("info_version", value = installed.identity.version),
                    InfoRow(
                        "info_status",
                        valueKey = PackagePresentation.versionKey(current, false),
                    ),
                )),
                InfoSection(
                    "info_claims",
                    PackagePresentation.claimsRows(claims(installed.manifest)),
                ),
                InfoSection(
                    "info_verified",
                    PackagePresentation.verifiedRows(facts),
                ),
            ),
            permissions = permissions(installed.manifest.permissionRequests, approved),
            riskKeys = riskKeys(installed.manifest.permissionRequests),
        )
    }

    fun forPrepared(
        prepared: W2inPackageStore.Prepared,
        priorApproved: Set<W2inPermission>,
        updateLabel: String,
    ): PackageInfoModel {
        val next = prepared.next
        val target = prepared.target
        val signer = next.identity.signerKeySha256
            ?.takeIf { next.signature.present && next.signature.verified }
        val facts = facts(next, signer, target?.identity?.signerKeySha256,
            target?.signature?.present == true)
        return PackageInfoModel(
            title = "${next.identity.name} ${next.identity.version}",
            sections = listOf(
                InfoSection("info_identity", listOf(
                    InfoRow("info_name", value = next.identity.name),
                    InfoRow("info_id", value = next.identity.id),
                    InfoRow("info_version", value = next.identity.version),
                    InfoRow("info_status", value = updateLabel),
                )),
                InfoSection("info_claims", PackagePresentation.claimsRows(claims(next.manifest))),
                InfoSection("info_verified", PackagePresentation.verifiedRows(facts)),
            ),
            permissions = permissions(next.manifest.permissionRequests, priorApproved),
            riskKeys = riskKeys(next.manifest.permissionRequests),
        )
    }

    private fun facts(
        installed: W2inPackageStore.Installed,
        signerFingerprint: String?,
        pinnedFingerprint: String?,
        wasPresentBefore: Boolean,
    ) = VerifiedFacts(
        packageSha256 = installed.identity.packageSha256,
        manifestSha256 = installed.identity.manifestSha256,
        source = installed.source,
        integrityDeclared = installed.manifest.integrity != null,
        integrityFileCount = installed.manifest.integrity?.files?.size ?: 0,
        signaturePresent = installed.signature.present,
        signatureVerified = installed.signature.verified,
        signerFingerprint = signerFingerprint,
        pinnedFingerprint = pinnedFingerprint,
        signatureWasPresentBefore = wasPresentBefore,
    )

    private fun claims(manifest: dev.w2in.core.W2inManifest) = DeveloperClaims(
        description = manifest.description,
        publisherId = manifest.publisher?.id,
        publisherName = manifest.publisher?.name,
        developerName = manifest.developer?.name,
        developerContact = manifest.developer?.contact,
        developerUrl = manifest.developer?.url,
    )

    private fun permissions(
        requests: List<dev.w2in.core.PermissionRequest>,
        approved: Set<W2inPermission>,
    ): List<PermissionRow> = requests.map {
        PermissionRow(it.permission, it.required, it.reason, it.permission in approved)
    }

    private fun riskKeys(requests: List<dev.w2in.core.PermissionRequest>): List<String> =
        listOf(
            PackagePresentation.riskWarningKey(requests.map { it.permission.wire }),
            "risk_signature",
        )
}
