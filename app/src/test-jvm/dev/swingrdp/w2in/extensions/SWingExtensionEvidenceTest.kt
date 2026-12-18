// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.w2in.extensions

import dev.swingrdp.w2in.W2inPackageStore
import dev.w2in.core.IntegrityManifest
import dev.w2in.core.PackageIdentity
import dev.w2in.core.ProtocolRange
import dev.w2in.core.SignatureInfo
import dev.w2in.core.W2inManifest
import dev.w2in.core.sha256Hex
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SWingExtensionEvidenceTest {
    @get:Rule
    val temp = TemporaryFolder()
    private var folderIndex = 0

    private val manifestBytes =
        """{"specVersion":"0.1","id":"dev.example.input","name":"Example","version":"1.0.0","entry":"content/index.html","permissions":{}}"""
            .toByteArray()

    private fun packageDir(
        declaration: Boolean = true,
        tamper: Boolean = false,
        extra: Boolean = false,
        includeDeclarationInIntegrity: Boolean = true,
    ): Pair<File, W2inPackageStore.Installed> {
        val root = temp.newFolder("pkg-${folderIndex++}")
        File(root, "manifest.json").writeBytes(manifestBytes)
        File(root, ".w2in").mkdirs()
        File(root, ".w2in/manifest.json").writeBytes(manifestBytes)
        File(root, ".w2in/package.sha256").writeText("1".repeat(64))
        File(root, "content").mkdirs()
        File(root, "content/index.html").writeText("<html></html>")
        if (declaration) {
            File(root, "content/extensions").mkdirs()
            File(root, "content/extensions/SWingAPI.json").writeText(
                """{"apiVersion":"1.0","permissions":{"optional":[{"id":"swingrdp.display.zoom"}]}}""",
            )
        }

        val files = linkedMapOf<String, String>()
        root.walkTopDown().filter { it.isFile }.forEach {
            val relative = it.relativeTo(root).invariantSeparatorsPath
            if (relative == "manifest.json" || relative.startsWith(".w2in/")) return@forEach
            if (!includeDeclarationInIntegrity && relative == SWingExtensionManifest.RELATIVE_PATH) return@forEach
            files[relative] = sha256Hex(it.readBytes())
        }
        val manifest = W2inManifest(
            specVersion = "0.1", id = "dev.example.input", name = "Example", version = "1.0.0",
            entry = "content/index.html", icon = null, description = "", publisher = null,
            developer = null, permissionRequests = emptyList(), protocol = ProtocolRange(1, 1),
            integrity = IntegrityManifest("sha256", files),
        )
        if (tamper) File(root, "content/index.html").writeText("tampered")
        if (extra) File(root, "content/unknown.txt").writeText("unknown")
        val installed = W2inPackageStore.Installed(
            directory = root,
            manifest = manifest,
            identity = PackageIdentity(
                id = manifest.id, name = manifest.name, version = manifest.version,
                publisherId = null, publisherName = null, manifestSha256 = sha256Hex(manifestBytes),
                packageSha256 = "1".repeat(64), signatureVerified = false, signerKeyId = null,
            ),
            signature = SignatureInfo(false, false, null, null, null),
            source = "content://sample",
            installId = "install-1",
            verificationRecordComplete = true,
        )
        return root to installed
    }

    @Test
    fun aCompletePackagePasses() {
        val (_, installed) = packageDir()
        assertTrue(SWingExtensionEvidence.verify(installed).valid)
    }

    @Test
    fun tamperedOrUnknownAssetsAreRejected() {
        val (_, tampered) = packageDir(tamper = true)
        assertFalse(SWingExtensionEvidence.verify(tampered).valid)
        val (_, extra) = packageDir(extra = true)
        assertFalse(SWingExtensionEvidence.verify(extra).valid)
    }

    @Test
    fun missingVerificationMetadataIsRejected() {
        val (_, installed) = packageDir()
        assertFalse(
            SWingExtensionEvidence.verify(installed.copy(verificationRecordComplete = false)).valid,
        )
        assertFalse(
            SWingExtensionEvidence.verify(
                installed.copy(manifest = installed.manifest.copy(integrity = null)),
            ).valid,
        )
    }

    @Test
    fun theDeclarationMustBeCoveredByIntegrity() {
        val (_, installed) = packageDir(includeDeclarationInIntegrity = false)
        val result = SWingExtensionEvidence.verify(installed)
        assertFalse(result.valid)
        assertTrue(result.reason == "asset-set" || result.reason == "declaration-not-in-integrity")
    }
}
