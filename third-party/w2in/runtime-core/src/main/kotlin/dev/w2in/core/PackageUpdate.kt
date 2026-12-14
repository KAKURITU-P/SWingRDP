package dev.w2in.core

/** One permission as declared by a package. */
data class PackagePermission(val wire: String, val required: Boolean)

/**
 * The parts of an installed package that update decisions depend on.
 *
 * Runtimes build this from their package store so the decision logic stays
 * independent of Android (W2IN Box) or any other platform.
 */
data class PackageDescriptor(
    val id: String,
    val name: String,
    val version: String,
    val packageSha256: String,
    val signerKeySha256: String?,
    val installId: String,
    val signaturePresent: Boolean,
    val permissions: List<PackagePermission> = emptyList(),
)

enum class PackageUpdateMode {
    /** No install of this logical package yet. */
    INSTALL,

    /** Same trust identity, newer version. */
    UPDATE,

    /** Same trust identity, same version or a version that cannot be ordered. */
    REINSTALL,

    /** Same trust identity, older version. */
    DOWNGRADE,

    /** Signer or unsigned install identity changes; not a normal update. */
    TRUST_CHANGE,
}

enum class PermissionChangeKind { ADDED, REMOVED, NOW_REQUIRED, NOW_OPTIONAL }

data class PermissionChange(val wire: String, val kind: PermissionChangeKind)

/**
 * Pure update decision shared by all runtimes.
 *
 * - Package ID is logical identity.
 * - Signer fingerprint (or unsigned install ID) is trust identity.
 * - Package SHA-256 is content identity.
 * - Version ordering is SemVer.
 */
data class PackageUpdateAssessment(
    val mode: PackageUpdateMode,
    val versionKind: PackageUpdateKind,
    val trust: PackageTrustRelation,
    val permissionChanges: List<PermissionChange>,
    /** The new install keeps the old install ID (same trust identity only). */
    val keepsInstallId: Boolean,
    /** Saved storage and WebView origin remain the same namespace. */
    val keepsStorageNamespace: Boolean,
    /** Existing per-permission approvals may be reused for unchanged permissions. */
    val inheritsApprovals: Boolean,
    /** The user must separately decide whether to migrate saved data. */
    val requiresDataMigrationDecision: Boolean,
    /** The same bytes are already installed under this trust identity. */
    val sameContent: Boolean,
) {
    val addedPermissions: Set<String>
        get() = permissionChanges
            .filter { it.kind == PermissionChangeKind.ADDED || it.kind == PermissionChangeKind.NOW_REQUIRED }
            .map { it.wire }
            .toSet()

    val removedPermissions: Set<String>
        get() = permissionChanges
            .filter { it.kind == PermissionChangeKind.REMOVED || it.kind == PermissionChangeKind.NOW_OPTIONAL }
            .map { it.wire }
            .toSet()
}

object PackageUpdate {

    fun assess(current: PackageDescriptor?, next: PackageDescriptor): PackageUpdateAssessment {
        if (current == null) {
            return PackageUpdateAssessment(
                mode = PackageUpdateMode.INSTALL,
                versionKind = PackageUpdateKind.NEW_INSTALL,
                trust = PackageTrustRelation.SAME_SIGNER,
                permissionChanges = next.permissions.map {
                    PermissionChange(it.wire, PermissionChangeKind.ADDED)
                },
                keepsInstallId = false,
                keepsStorageNamespace = false,
                inheritsApprovals = false,
                requiresDataMigrationDecision = false,
                sameContent = false,
            )
        }

        val sameTrust = PackageVersion.sameTrustIdentity(
            current.signerKeySha256,
            current.installId,
            next.signerKeySha256,
            next.installId,
        )
        val trust = PackageVersion.trustRelation(
            current.signerKeySha256,
            current.installId,
            next.signerKeySha256,
            next.installId,
        )
        val versionKind = PackageVersion.classify(
            current.version,
            current.packageSha256,
            next.version,
            next.packageSha256,
        )
        val sameContent = current.packageSha256 == next.packageSha256
        val mode = when {
            !sameTrust -> PackageUpdateMode.TRUST_CHANGE
            versionKind == PackageUpdateKind.UPGRADE -> PackageUpdateMode.UPDATE
            versionKind == PackageUpdateKind.DOWNGRADE -> PackageUpdateMode.DOWNGRADE
            else -> PackageUpdateMode.REINSTALL
        }
        return PackageUpdateAssessment(
            mode = mode,
            versionKind = versionKind,
            trust = trust,
            permissionChanges = permissionChanges(current.permissions, next.permissions),
            keepsInstallId = sameTrust,
            keepsStorageNamespace = sameTrust,
            inheritsApprovals = sameTrust,
            requiresDataMigrationDecision = !sameTrust,
            sameContent = sameContent,
        )
    }

    private fun permissionChanges(
        current: List<PackagePermission>,
        next: List<PackagePermission>,
    ): List<PermissionChange> {
        val before = current.associate { it.wire to it.required }
        val after = next.associate { it.wire to it.required }
        val changes = ArrayList<PermissionChange>()
        for ((wire, required) in after) {
            when (val old = before[wire]) {
                null -> changes += PermissionChange(wire, PermissionChangeKind.ADDED)
                required -> Unit
                true -> changes += PermissionChange(wire, PermissionChangeKind.NOW_OPTIONAL)
                false -> changes += PermissionChange(wire, PermissionChangeKind.NOW_REQUIRED)
            }
        }
        for (wire in before.keys - after.keys) {
            changes += PermissionChange(wire, PermissionChangeKind.REMOVED)
        }
        return changes.sortedBy { it.wire }
    }
}
