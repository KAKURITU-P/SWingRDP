// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.w2in.extensions

import dev.swingrdp.w2in.W2inPackageStore
import dev.w2in.core.sha256Hex
import java.io.File

/**
 * One-time package evidence check at extension session start or approval time.
 *
 * It re-hashes the stored manifest, package identity and every integrity file,
 * and rejects unknown package assets. It is deliberately not called for every
 * API/pinch event: the resulting session is bound to this verified snapshot.
 */
internal object SWingExtensionEvidence {
    data class Result(val valid: Boolean, val reason: String? = null)

    private fun invalid(reason: String) = Result(false, reason)

    fun verify(installed: W2inPackageStore.Installed): Result {
        if (!installed.verificationRecordComplete) return invalid("verification-record")
        val integrity = installed.manifest.integrity ?: return invalid("integrity-missing")
        val root = try {
            installed.directory.canonicalFile
        } catch (_: Exception) {
            return invalid("package-directory")
        }
        val storedManifest = File(root, ".w2in/manifest.json")
        if (!storedManifest.isFile) return invalid("manifest-record")
        if (sha256Hex(storedManifest.readBytes()) != installed.identity.manifestSha256) {
            return invalid("manifest-hash")
        }
        val packageRecord = File(root, ".w2in/package.sha256")
        if (!packageRecord.isFile) return invalid("package-record")
        val packageSha = packageRecord.readText().trim().lowercase()
        if (!packageSha.matches(Regex("[0-9a-f]{64}")) ||
            packageSha != installed.identity.packageSha256
        ) {
            return invalid("package-hash")
        }
        val actualFiles = contentFiles(root)
        val declaredFiles = integrity.files.keys.map { it.trim() }.toSet()
        if (actualFiles != declaredFiles) return invalid("asset-set")
        for ((path, expected) in integrity.files) {
            val file = File(root, path).canonicalFile
            if (!file.path.startsWith(root.path + File.separator) || !file.isFile) {
                return invalid("asset-missing")
            }
            if (sha256Hex(file.readBytes()) != expected.trim().lowercase()) {
                return invalid("asset-hash")
            }
        }
        if (SWingExtensionManifest.RELATIVE_PATH !in declaredFiles) {
            return invalid("declaration-not-in-integrity")
        }
        return Result(true)
    }

    private fun contentFiles(root: File): Set<String> =
        root.walkTopDown()
            .filter { it.isFile }
            .map { it.relativeTo(root).invariantSeparatorsPath }
            .filterNot {
                it == "manifest.json" || it.startsWith("META-INF/") || it.startsWith(".w2in/")
            }
            .toSet()
}
