// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.w2in.extensions

import dev.swingrdp.w2in.W2inPackageStore
import dev.w2in.core.IntegrityManifest
import dev.w2in.core.PackageIdentity
import dev.w2in.core.ProtocolRange
import dev.w2in.core.SignatureInfo
import dev.w2in.core.W2inManifest
import dev.w2in.core.W2inPermission
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SWingExtensionApprovalsTest {
    private class FakeStore(var value: String? = null) : SWingExtensionApprovals.Store {
        override fun read(): String? = value
        override fun write(value: String): Boolean {
            this.value = value
            return true
        }
    }

    private val signer = "a".repeat(64)
    private val otherSigner = "b".repeat(64)
    private val declaration = SWingExtensionManifest.parse(
        """{"apiVersion":"1.0","permissions":{"optional":[{"id":"swingrdp.display.zoom","reason":"zoom"}]}}"""
            .toByteArray(),
    )

    private fun installed(
        signerValue: String? = signer,
        packageSha: String = "1".repeat(64),
        verificationRecordComplete: Boolean = true,
        integrity: Boolean = true,
    ): W2inPackageStore.Installed {
        val manifest = W2inManifest(
            specVersion = "0.1",
            id = "dev.example.input",
            name = "Example",
            version = "1.0.0",
            entry = "index.html",
            icon = null,
            description = "",
            publisher = null,
            developer = null,
            permissionRequests = emptyList(),
            protocol = ProtocolRange(1, 1),
            integrity = if (integrity) IntegrityManifest("sha256", mapOf("content/index.html" to "0".repeat(64))) else null,
        )
        return W2inPackageStore.Installed(
            directory = File("."),
            manifest = manifest,
            identity = PackageIdentity(
                id = manifest.id,
                name = manifest.name,
                version = manifest.version,
                publisherId = null,
                publisherName = null,
                manifestSha256 = "2".repeat(64),
                packageSha256 = packageSha,
                signatureVerified = signerValue != null,
                signerKeyId = "key",
                signerKeySha256 = signerValue,
            ),
            signature = SignatureInfo(
                signerValue != null, signerValue != null, "key", null, "Ed25519",
            ),
            source = "content://sample",
            installId = "install-1",
            verificationRecordComplete = verificationRecordComplete,
        )
    }

    @Test
    fun approvalIsStoredAndReturned() {
        val store = FakeStore()
        val approvals = SWingExtensionApprovals(store)
        val pkg = installed()
        assertTrue(approvals.set(pkg, declaration, setOf(SWingExtensionManifest.ZOOM_PERMISSION)))
        assertEquals(
            setOf(SWingExtensionManifest.ZOOM_PERMISSION),
            approvals.approved(pkg, declaration),
        )
    }

    @Test
    fun changedPackageDeclarationOrSignerInvalidatesTheApproval() {
        val store = FakeStore()
        val approvals = SWingExtensionApprovals(store)
        val pkg = installed()
        assertTrue(approvals.set(pkg, declaration, setOf(SWingExtensionManifest.ZOOM_PERMISSION)))
        assertTrue(approvals.approved(pkg.copy(identity = pkg.identity.copy(packageSha256 = "9".repeat(64))), declaration).isEmpty())
        val changedDeclaration = SWingExtensionManifest.parse(
            """{"apiVersion":"1.0","permissions":{"optional":[{"id":"swingrdp.display.zoom","reason":"different"}]}}"""
                .toByteArray(),
        )
        assertTrue(approvals.approved(pkg, changedDeclaration).isEmpty())
        assertTrue(approvals.approved(pkg.copy(identity = pkg.identity.copy(signerKeySha256 = otherSigner)), declaration).isEmpty())
    }

    @Test
    fun incompleteVerificationOrMissingIntegrityNeverGrantsApproval() {
        val store = FakeStore()
        val approvals = SWingExtensionApprovals(store)
        val incomplete = installed(verificationRecordComplete = false)
        assertFalse(approvals.set(incomplete, declaration, setOf(SWingExtensionManifest.ZOOM_PERMISSION)))
        assertTrue(approvals.approved(incomplete, declaration).isEmpty())
        val noIntegrity = installed(integrity = false)
        assertFalse(approvals.set(noIntegrity, declaration, setOf(SWingExtensionManifest.ZOOM_PERMISSION)))
        assertTrue(approvals.approved(noIntegrity, declaration).isEmpty())
    }

    @Test
    fun unsignedApprovalRoundTripsAndSurvivesRestart() {
        val store = FakeStore()
        val pkg = installed(signerValue = null)
        val approvals = SWingExtensionApprovals(store)
        assertTrue(approvals.set(pkg, declaration, setOf(SWingExtensionManifest.ZOOM_PERMISSION)))
        assertEquals(
            setOf(SWingExtensionManifest.ZOOM_PERMISSION),
            SWingExtensionApprovals(store).approved(pkg, declaration),
        )
    }

    @Test
    fun unsignedApprovalIsNotReusedForAnotherInstallIdOrASignedPackage() {
        val store = FakeStore()
        val pkg = installed(signerValue = null)
        val approvals = SWingExtensionApprovals(store)
        assertTrue(approvals.set(pkg, declaration, setOf(SWingExtensionManifest.ZOOM_PERMISSION)))
        assertTrue(approvals.approved(pkg.copy(installId = "install-2"), declaration).isEmpty())
        assertTrue(
            approvals.approved(
                pkg.copy(identity = pkg.identity.copy(signerKeySha256 = signer)),
                declaration,
            ).isEmpty(),
        )
    }

    @Test
    fun invalidStoredSignerIsIgnored() {
        val pkg = installed()
        val approvals = SWingExtensionApprovals(FakeStore())
        val raw = approvals.encode(listOf(
            record(pkg, declaration, SWingExtensionManifest.ZOOM_PERMISSION)
                .copy(signerFingerprint = "not-a-fingerprint"),
        ))
        val snapshot = SWingExtensionApprovals(FakeStore(raw)).snapshot()
        assertTrue(snapshot.records.isEmpty())
        assertTrue(snapshot.ignored > 0)
    }

    @Test
    fun revokeAllRemovesTheEndpointRecord() {
        val store = FakeStore()
        val approvals = SWingExtensionApprovals(store)
        val pkg = installed()
        assertTrue(approvals.set(pkg, declaration, setOf(SWingExtensionManifest.ZOOM_PERMISSION)))
        assertTrue(approvals.revokeAll(pkg))
        assertTrue(approvals.approved(pkg, declaration).isEmpty())
        assertNull(approvals.recordFor(pkg))
    }

    @Test
    fun malformedJsonFailsClosed() {
        val snapshot = SWingExtensionApprovals(FakeStore("{bad")).snapshot()
        assertTrue(snapshot.unreadable)
        assertTrue(snapshot.records.isEmpty())
    }

    @Test
    fun conflictingDuplicateRecordsAreIgnored() {
        val pkg = installed()
        val approvals = SWingExtensionApprovals(FakeStore())
        val first = approvals.encode(listOf(
            record(pkg, declaration, SWingExtensionManifest.ZOOM_PERMISSION),
        ))
        val second = approvals.encode(listOf(
            record(pkg, declaration, SWingExtensionManifest.ZOOM_PERMISSION)
                .copy(approved = emptySet()),
        ))
        val raw = "[" + first.removePrefix("[").removeSuffix("]") + "," +
            second.removePrefix("[").removeSuffix("]") + "]"
        val snapshot = SWingExtensionApprovals(FakeStore(raw)).snapshot()
        assertTrue(snapshot.records.isEmpty())
        assertTrue(snapshot.ignored > 0)
    }

    @Test
    fun encodeDecodeRoundTripKeepsBindingFields() {
        val approvals = SWingExtensionApprovals(FakeStore())
        val pkg = installed()
        val record = record(pkg, declaration, SWingExtensionManifest.ZOOM_PERMISSION)
        val decoded = approvals.decode(approvals.encode(listOf(record))).records.single()
        assertEquals(record, decoded)
    }

    private fun record(
        pkg: W2inPackageStore.Installed,
        manifest: SWingExtensionManifest,
        permission: String,
    ) = SWingExtensionApprovalRecord(
        packageId = pkg.identity.id,
        signerFingerprint = pkg.identity.signerKeySha256,
        installId = pkg.installId,
        packageSha256 = pkg.identity.packageSha256,
        declarationSha256 = manifest.declarationSha256,
        apiVersion = manifest.apiVersion,
        semanticsRevision = SWingExtensionApprovals.SEMANTICS_REVISION,
        approved = setOf(permission),
        approvedAt = 1L,
    )
}
