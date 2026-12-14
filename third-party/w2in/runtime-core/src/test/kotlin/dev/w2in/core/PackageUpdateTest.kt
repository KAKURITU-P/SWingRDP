package dev.w2in.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PackageUpdateTest {

    private fun descriptor(
        version: String,
        hash: String,
        signer: String? = null,
        installId: String = "install-a",
        permissions: List<PackagePermission> = emptyList(),
    ) = PackageDescriptor(
        id = "dev.w2in.test",
        name = "Test",
        version = version,
        packageSha256 = hash,
        signerKeySha256 = signer,
        installId = installId,
        signaturePresent = signer != null,
        permissions = permissions,
    )

    @Test
    fun firstInstallDoesNotInheritAnything() {
        val result = PackageUpdate.assess(
            null,
            descriptor("1.0.0", "h1", permissions = listOf(PackagePermission("input.pointer", true))),
        )
        assertEquals(PackageUpdateMode.INSTALL, result.mode)
        assertEquals(PackageUpdateKind.NEW_INSTALL, result.versionKind)
        assertFalse(result.keepsInstallId)
        assertFalse(result.keepsStorageNamespace)
        assertFalse(result.inheritsApprovals)
        assertEquals(setOf("input.pointer"), result.addedPermissions)
    }

    @Test
    fun sameSignerUpgradeKeepsIdentityAndStorage() {
        val result = PackageUpdate.assess(
            descriptor("1.0.0", "h1", signer = "key-a"),
            descriptor("1.1.0", "h2", signer = "key-a"),
        )
        assertEquals(PackageUpdateMode.UPDATE, result.mode)
        assertEquals(PackageTrustRelation.SAME_SIGNER, result.trust)
        assertTrue(result.keepsInstallId)
        assertTrue(result.keepsStorageNamespace)
        assertTrue(result.inheritsApprovals)
        assertFalse(result.requiresDataMigrationDecision)
    }

    @Test
    fun signerChangeIsNotANormalUpdate() {
        val result = PackageUpdate.assess(
            descriptor("1.0.0", "h1", signer = "key-a"),
            descriptor("1.1.0", "h2", signer = "key-b"),
        )
        assertEquals(PackageUpdateMode.TRUST_CHANGE, result.mode)
        assertEquals(PackageTrustRelation.SIGNER_CHANGED, result.trust)
        assertFalse(result.keepsInstallId)
        assertFalse(result.keepsStorageNamespace)
        assertFalse(result.inheritsApprovals)
        assertTrue(result.requiresDataMigrationDecision)
    }

    @Test
    fun unsignedToSignedIsATrustChange() {
        val result = PackageUpdate.assess(
            descriptor("1.0.0", "h1"),
            descriptor("1.1.0", "h2", signer = "key-a"),
        )
        assertEquals(PackageUpdateMode.TRUST_CHANGE, result.mode)
        assertEquals(PackageTrustRelation.SIGNATURE_ADDED, result.trust)
        assertTrue(result.requiresDataMigrationDecision)
    }

    @Test
    fun differentUnsignedInstallIdsAreDifferentTrustIdentities() {
        val result = PackageUpdate.assess(
            descriptor("1.0.0", "h1", installId = "install-a"),
            descriptor("1.1.0", "h2", installId = "install-b"),
        )
        assertEquals(PackageUpdateMode.TRUST_CHANGE, result.mode)
        assertEquals(PackageTrustRelation.UNSIGNED_INSTALL_CHANGED, result.trust)
    }

    @Test
    fun downgradeIsDistinguished() {
        val result = PackageUpdate.assess(
            descriptor("2.0.0", "h1", signer = "key-a"),
            descriptor("1.9.0", "h2", signer = "key-a"),
        )
        assertEquals(PackageUpdateMode.DOWNGRADE, result.mode)
        assertEquals(PackageUpdateKind.DOWNGRADE, result.versionKind)
    }

    @Test
    fun sameVersionSameHashIsReinstallWithoutDuplicate() {
        val result = PackageUpdate.assess(
            descriptor("1.0.0", "h1", signer = "key-a"),
            descriptor("1.0.0", "h1", signer = "key-a"),
        )
        assertEquals(PackageUpdateMode.REINSTALL, result.mode)
        assertEquals(PackageUpdateKind.SAME_VERSION_SAME_HASH, result.versionKind)
        assertTrue(result.sameContent)
    }

    @Test
    fun reportsPermissionChangesIncludingRequiredness() {
        val result = PackageUpdate.assess(
            descriptor(
                "1.0.0", "h1", signer = "key-a",
                permissions = listOf(
                    PackagePermission("input.pointer", false),
                    PackagePermission("input.keyboard", true),
                    PackagePermission("storage.private", true),
                ),
            ),
            descriptor(
                "1.1.0", "h2", signer = "key-a",
                permissions = listOf(
                    PackagePermission("input.pointer", true),
                    PackagePermission("input.keyboard", false),
                    PackagePermission("input.text", true),
                ),
            ),
        )
        assertEquals(
            listOf(
                PermissionChange("input.keyboard", PermissionChangeKind.NOW_OPTIONAL),
                PermissionChange("input.pointer", PermissionChangeKind.NOW_REQUIRED),
                PermissionChange("input.text", PermissionChangeKind.ADDED),
                PermissionChange("storage.private", PermissionChangeKind.REMOVED),
            ),
            result.permissionChanges,
        )
    }
}
