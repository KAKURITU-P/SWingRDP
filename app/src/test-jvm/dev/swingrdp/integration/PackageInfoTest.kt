// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import dev.swingrdp.w2in.W2inPackageStore
import dev.w2in.core.DeveloperInfo
import dev.w2in.core.PackageIdentity
import dev.w2in.core.PackageReader
import dev.w2in.core.PackageTrustRelation
import dev.w2in.core.PackageUpdateAssessment
import dev.w2in.core.PackageUpdateKind
import dev.w2in.core.PackageUpdateMode
import dev.w2in.core.PermissionRequest
import dev.w2in.core.ProtocolRange
import dev.w2in.core.PublisherIdentity
import dev.w2in.core.SignatureInfo
import dev.w2in.core.W2inManifest
import dev.w2in.core.W2inPermission
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class PackageInfoTest {
    private val pin = "a".repeat(64)
    private val otherPin = "b".repeat(64)

    private fun installed(
        signaturePresent: Boolean = true,
        signatureVerified: Boolean = true,
        signer: String? = pin,
        description: String = "",
        publisher: PublisherIdentity? = null,
        developer: DeveloperInfo? = null,
        permissions: List<PermissionRequest> = emptyList(),
        version: String = "1.2.3",
    ): W2inPackageStore.Installed {
        val manifest = W2inManifest(
            specVersion = "1.0",
            id = "dev.example.input",
            name = "Example Input",
            version = version,
            entry = "index.html",
            icon = null,
            description = description,
            publisher = publisher,
            developer = developer,
            permissionRequests = permissions,
            protocol = ProtocolRange(1, 1),
            integrity = null,
        )
        val identity = PackageIdentity(
            id = manifest.id,
            name = manifest.name,
            version = manifest.version,
            publisherId = publisher?.id,
            publisherName = publisher?.name,
            manifestSha256 = "1".repeat(64),
            packageSha256 = "0".repeat(64),
            signatureVerified = signatureVerified,
            signerKeyId = if (signer != null) "key-id" else null,
            signerKeySha256 = signer,
        )
        return W2inPackageStore.Installed(
            directory = File("."),
            manifest = manifest,
            identity = identity,
            signature = SignatureInfo(
                signaturePresent, signatureVerified, "key-id", null, "Ed25519",
            ),
            source = "content://sample",
            installId = "install-1",
        )
    }

    private fun row(model: PackageInfoModel, labelKey: String): InfoRow? =
        model.sections.flatMap { it.rows }.firstOrNull { it.labelKey == labelKey }

    @Test
    fun signedVerifiedInputShowsThePinnedKeyState() {
        val model = PackageInfo.forInstalled(installed(), emptySet(), current = true)
        val signature = row(model, "info_signature")
        val trust = row(model, "info_key_trust")
        assertEquals("sig_matching_key", signature?.valueKey)
        assertEquals("trust_pinned_key", trust?.valueKey)
        assertEquals(pin, row(model, "info_signer_fp")?.value)
        assertEquals("version_current", row(model, "info_status")?.valueKey)
    }

    @Test
    fun unsignedInputIsShownAsUnsigned() {
        val model = PackageInfo.forInstalled(
            installed(signaturePresent = false, signatureVerified = false, signer = null),
            emptySet(),
            current = false,
        )
        assertEquals("sig_unsigned", row(model, "info_signature")?.valueKey)
        assertEquals("trust_unsigned", row(model, "info_key_trust")?.valueKey)
        assertEquals(null, row(model, "info_signer_fp"))
        assertEquals("version_retained", row(model, "info_status")?.valueKey)
    }

    @Test
    fun invalidSignatureIsNotPresentedAsTrusted() {
        val model = PackageInfo.forInstalled(
            installed(signatureVerified = false),
            emptySet(),
            current = true,
        )
        assertEquals("sig_invalid", row(model, "info_signature")?.valueKey)
        assertEquals("trust_unverified", row(model, "info_key_trust")?.valueKey)
    }

    @Test
    fun changedSignerIsShownAsUntrustedDuringImport() {
        val target = installed(signer = pin)
        val next = installed(signer = otherPin, version = "2.0.0")
        val assessment = PackageUpdateAssessment(
            mode = PackageUpdateMode.TRUST_CHANGE,
            versionKind = PackageUpdateKind.UPGRADE,
            trust = PackageTrustRelation.SIGNER_CHANGED,
            permissionChanges = emptyList(),
            keepsInstallId = false,
            keepsStorageNamespace = false,
            inheritsApprovals = false,
            requiresDataMigrationDecision = true,
            sameContent = false,
        )
        val prepared = W2inPackageStore.Prepared(
            next = next,
            target = target,
            assessment = assessment,
            plannedInstallId = next.installId,
            source = "content://sample",
            manifestSha256 = next.identity.manifestSha256,
            contentSha256 = emptyMap(),
        )
        val model = PackageInfo.forPrepared(prepared, emptySet(), "Trust change")
        assertEquals("sig_changed_key", row(model, "info_signature")?.valueKey)
        assertEquals("trust_changed_key", row(model, "info_key_trust")?.valueKey)
        assertEquals(otherPin, row(model, "info_signer_fp")?.value)
    }

    @Test
    fun optionalClaimsFallBackWithoutLosingPresentValues() {
        val missing = PackageInfo.forInstalled(installed(), emptySet(), current = true)
        assertEquals("description_missing", row(missing, "info_description")?.valueKey)
        assertEquals("publisher_missing", row(missing, "info_publisher")?.valueKey)
        assertEquals("developer_missing", row(missing, "info_developer")?.valueKey)

        val present = PackageInfo.forInstalled(
            installed(
                description = "A useful Input",
                publisher = PublisherIdentity("com.example", "Example Publisher"),
                developer = DeveloperInfo("Example Dev", "dev@example.invalid", "https://example.invalid"),
            ),
            emptySet(),
            current = true,
        )
        assertEquals("A useful Input", row(present, "info_description")?.value)
        assertEquals("Example Publisher (com.example)", row(present, "info_publisher")?.value)
        assertEquals(
            "Example Dev · dev@example.invalid · https://example.invalid",
            row(present, "info_developer")?.value,
        )
    }

    @Test
    fun permissionApprovalStateIsReflected() {
        val model = PackageInfo.forInstalled(
            installed(
                permissions = listOf(
                    PermissionRequest(W2inPermission.INPUT_KEYBOARD, true, "Keys"),
                    PermissionRequest(W2inPermission.INPUT_TEXT, false, ""),
                ),
            ),
            setOf(W2inPermission.INPUT_KEYBOARD),
            current = true,
        )
        assertEquals(2, model.permissions.size)
        assertTrue(model.permissions[0].approved)
        assertFalse(model.permissions[1].approved)
        assertTrue(model.riskKeys.contains("risk_input"))
        assertTrue(model.riskKeys.contains("risk_signature"))
    }

    @Test
    fun longVersionAndPublisherIdArePreserved() {
        val publisher = PublisherIdentity("ddg173.bc-kongo-long-publisher-id", "BC-KONGO")
        val version = "1912.8.16.1234567890"
        val model = PackageInfo.forInstalled(
            installed(version = version, publisher = publisher),
            emptySet(),
            current = true,
        )
        assertTrue(model.title.contains(version))
        assertEquals(version, row(model, "info_version")?.value)
        assertTrue(row(model, "info_publisher")?.value?.contains(publisher.id) == true)
    }

    @Test
    fun teapot418SampleBuildsWhenAvailable() {
        val directory = File("H:/AIcoder/W2IN-Family/assets/w2in")
        val file = directory.listFiles { candidate ->
            candidate.isFile && candidate.name.startsWith("418-Teapot-") &&
                candidate.name.endsWith(".w2in")
        }?.sortedBy { it.name }?.lastOrNull()
        assumeTrue("418 sample not present", file != null)
        val loaded = PackageReader.read(file!!)
        val installed = W2inPackageStore.Installed(
            directory = requireNotNull(file.parentFile),
            manifest = loaded.manifest,
            identity = loaded.identity,
            signature = loaded.signature,
            source = file.absolutePath,
            installId = "teapot-sample",
        )
        val model = PackageInfo.forInstalled(installed, emptySet(), current = true)
        assertEquals("418 Teapot ${loaded.manifest.version}", model.title)
        assertTrue(row(model, "info_publisher")?.value?.contains("ddg173.bc-kongo") == true)
        assertEquals(loaded.manifest.permissionRequests.size, model.permissions.size)
    }
}
