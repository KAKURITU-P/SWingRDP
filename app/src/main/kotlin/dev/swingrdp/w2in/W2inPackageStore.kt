// SPDX-License-Identifier: Apache-2.0
// Adapted from KAKURITU-P/W2In app/src/main/java/dev/w2in/reference/PackageStore.kt
// at de9ecd26a6b9dea84ca8c585585655af4e243904. Copyright W2IN contributors.
package dev.swingrdp.w2in

import android.content.Context
import dev.w2in.core.ManifestParser
import dev.w2in.core.PackageIdentity
import dev.w2in.core.PackageReader
import dev.w2in.core.SignatureInfo
import dev.w2in.core.W2inManifest
import dev.w2in.core.W2inPermission
import dev.w2in.core.sha256Hex
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * 検証済みの `.w2in` をアプリ専用領域へ展開する。
 *
 * - 展開前に PackageReader が ZIP パス・サイズ・整合性・署名を検証する。
 * - 書き込みは staging で行い、完了後に rename する。
 * - パッケージ間でファイルを共有しない。
 * - 権限の承認はパッケージIDと署名鍵（未署名はインストールID）の組に紐付ける。
 */
class W2inPackageStore(private val context: Context) {

    enum class Change { NEW, UPGRADE, DOWNGRADE, SAME_VERSION, SIGNER_CHANGED, UNSIGNED_TO_SIGNED, SIGNED_TO_UNSIGNED }

    data class Installed(
        val directory: File,
        val manifest: W2inManifest,
        val identity: PackageIdentity,
        val signature: SignatureInfo,
        val source: String?,
        val installId: String,
        val approved: Set<W2inPermission>,
    ) {
        val entryFile: File get() = File(directory, manifest.entry)

        /** Storage and approval subject. Changes with the signer, not with the version. */
        val trustKey: String
            get() = identity.id + "\n" + (identity.signerKeySha256?.let { "key:$it" }
                ?: "unsigned:$installId")

        fun pendingPermissions(): List<W2inPermission> =
            manifest.permissionRequests.map { it.permission }.filterNot { it in approved }
    }

    data class InstallResult(val installed: Installed, val previous: Installed?, val change: Change)

    private val root = File(context.filesDir, "w2in-packages")
    private val prefs = context.getSharedPreferences("w2in_packages", Context.MODE_PRIVATE)
    private val approvals = context.getSharedPreferences("w2in_approvals", Context.MODE_PRIVATE)

    fun install(bytes: ByteArray, source: String? = null): InstallResult {
        val loaded = PackageReader.read(bytes)
        val sha = loaded.packageSha256
        val id = loaded.manifest.id
        val previous = activeOrLatest(id)
        // Same package id keeps its install identity so an unsigned update can keep its
        // storage after the user approves it. A signer change still gets a new namespace.
        val installId = previous?.installId ?: UUID.randomUUID().toString()
        val installLabel = installId.replace(Regex("[^A-Za-z0-9._-]"), "_").take(8)
        val target = File(File(root, id), "$sha-$installLabel")

        if (!target.isDirectory) {
            val staging = File(root, ".staging/${UUID.randomUUID()}")
            try {
                for ((path, data) in loaded.files) {
                    val file = File(staging, path)
                    file.parentFile?.mkdirs()
                    file.writeBytes(data)
                }
                check(File(staging, loaded.manifest.entry).isFile) { "package entry is missing" }
                val meta = File(staging, ".w2in").apply { mkdirs() }
                File(meta, "manifest.json").writeBytes(loaded.manifestBytes)
                File(meta, "package.sha256").writeText(loaded.packageSha256)
                File(meta, "signature.json").writeText(signatureJson(loaded.signature).toString())
                File(meta, "install-id").writeText(installId)
                source?.let { File(meta, "source.txt").writeText(it) }
                target.parentFile?.mkdirs()
                if (!staging.renameTo(target)) {
                    staging.copyRecursively(target, overwrite = true)
                    staging.deleteRecursively()
                }
            } finally {
                if (staging.exists()) staging.deleteRecursively()
            }
        }

        prefs.edit().putString("active", target.absolutePath).apply()
        val installed = readInstalled(target) ?: error("installed package cannot be read back")
        return InstallResult(installed, previous, classify(previous, installed))
    }

    fun active(): Installed? {
        val path = prefs.getString("active", null) ?: return null
        return readInstalled(File(path))
    }

    /** Re-reads a stored package after approvals or metadata changed. */
    fun reload(installed: Installed): Installed? = readInstalled(installed.directory)

    fun activeFor(id: String): Installed? = active()?.takeIf { it.identity.id == id }

    fun activeOrLatest(id: String): Installed? =
        activeFor(id) ?: list().filter { it.identity.id == id }.maxByOrNull { it.identity.version }

    /** Every stored version, newest directory last. */
    fun list(): List<Installed> {
        val result = ArrayList<Installed>()
        val ids = root.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") } ?: return result
        for (idDir in ids) {
            for (dir in idDir.listFiles()?.filter { it.isDirectory } ?: continue) {
                readInstalled(dir)?.let { result += it }
            }
        }
        return result.sortedWith(compareBy({ it.identity.name.lowercase() }, { it.identity.version }))
    }

    /** One row per package id for the chooser: the active version or the newest. */
    fun latestPerId(): List<Installed> = list()
        .groupBy { it.identity.id }
        .map { (_, versions) ->
            versions.firstOrNull { it.directory.absolutePath == prefs.getString("active", null) }
                ?: versions.maxBy { it.identity.version }
        }
        .sortedBy { it.identity.name.lowercase() }

    fun select(installed: Installed) {
        prefs.edit().putString("active", installed.directory.absolutePath).apply()
    }

    fun delete(installed: Installed, deleteStorage: Boolean = false) {
        installed.directory.deleteRecursively()
        if (prefs.getString("active", null) == installed.directory.absolutePath) {
            prefs.edit().remove("active").apply()
        }
        if (deleteStorage) {
            W2inPackageStorage.delete(
                context,
                installed.identity.id,
                installed.identity.signerKeySha256,
                installed.installId,
            )
        }
    }

    fun approve(installed: Installed, permissions: Set<W2inPermission>) {
        val current = installed.approved + permissions
        approvals.edit().putStringSet(installed.trustKey, current.map { it.wire }.toSet()).apply()
    }

    fun revokeAll(installed: Installed) {
        approvals.edit().remove(installed.trustKey).apply()
    }

    fun hasStorage(installed: Installed): Boolean = W2inPackageStorage.hasData(
        context,
        installed.identity.id,
        installed.identity.signerKeySha256,
        installed.installId,
    )

    /** The installed package runs with an explicit permission set from the user. */
    fun approved(installed: Installed): Set<W2inPermission> =
        approvals.getStringSet(installed.trustKey, emptySet())
            ?.mapNotNull { W2inPermission.fromWire(it) }
            ?.toSet()
            ?: emptySet()

    private fun classify(previous: Installed?, next: Installed): Change {
        if (previous == null) return Change.NEW
        val oldSigner = previous.identity.signerKeySha256
        val newSigner = next.identity.signerKeySha256
        if (oldSigner != newSigner) {
            return when {
                oldSigner == null -> Change.UNSIGNED_TO_SIGNED
                newSigner == null -> Change.SIGNED_TO_UNSIGNED
                else -> Change.SIGNER_CHANGED
            }
        }
        return when (compareVersions(next.identity.version, previous.identity.version)) {
            1 -> Change.UPGRADE
            -1 -> Change.DOWNGRADE
            else -> Change.SAME_VERSION
        }
    }

    private fun readInstalled(directory: File): Installed? {
        return try {
        val manifestBytes = metadata(directory, "manifest.json").readBytes()
        val manifest = ManifestParser.parse(manifestBytes)
        if (!File(directory, manifest.entry).isFile) return null
        val signatureJson = try {
            JSONObject(metadata(directory, "signature.json").readText())
        } catch (_: Exception) {
            JSONObject()
        }
        val signature = SignatureInfo(
            present = signatureJson.optBoolean("present", false),
            verified = signatureJson.optBoolean("verified", false),
            keyId = signatureJson.optString("keyId").takeIf { it.isNotBlank() },
            publicKeyBase64 = signatureJson.optString("publicKey").takeIf { it.isNotBlank() },
            algorithm = signatureJson.optString("algorithm").takeIf { it.isNotBlank() },
        )
        val manifestSha256 = sha256Hex(manifestBytes)
        val packageSha256 = try {
            metadata(directory, "package.sha256").readText().trim()
        } catch (_: Exception) {
            manifestSha256
        }
        val identity = PackageIdentity(
            id = manifest.id,
            name = manifest.name,
            version = manifest.version,
            publisherId = manifest.publisher?.id,
            publisherName = manifest.publisher?.name,
            manifestSha256 = manifestSha256,
            packageSha256 = packageSha256,
            signatureVerified = signature.verified,
            signerKeyId = signature.keyId,
            signerKeySha256 = signature.publicKeyBase64
                ?.let { java.util.Base64.getDecoder().decode(it) }
                ?.let { sha256Hex(it) },
        )
        val installId = readInstallId(directory) ?: packageSha256
        val source = try {
            metadata(directory, "source.txt").readText().takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
        val approved = approvals.getStringSet(
            identity.id + "\n" + (identity.signerKeySha256?.let { "key:$it" } ?: "unsigned:$installId"),
            emptySet(),
        )?.mapNotNull { W2inPermission.fromWire(it) }?.toSet() ?: emptySet()
        Installed(directory, manifest, identity, signature, source, installId, approved)
        } catch (_: Exception) {
            null
        }
    }

    private fun metadata(directory: File, name: String): File {
        val nested = File(File(directory, ".w2in"), name)
        return if (nested.isFile) nested else File(directory, name)
    }

    private fun readInstallId(directory: File): String? = try {
        File(File(directory, ".w2in"), "install-id").readText().trim().takeIf { it.isNotEmpty() }
    } catch (_: Exception) {
        null
    }

    private fun signatureJson(signature: SignatureInfo): JSONObject = JSONObject()
        .put("present", signature.present)
        .put("verified", signature.verified)
        .put("keyId", signature.keyId ?: "")
        .put("publicKey", signature.publicKeyBase64 ?: "")
        .put("algorithm", signature.algorithm ?: "")

    companion object {
        /**
         * Minimal SemVer-like comparison for update classification. The upstream
         * Runtime Core is adding the shared implementation; replace this when it
         * is available in the pinned snapshot.
         */
        fun compareVersions(left: String, right: String): Int {
            fun parse(version: String): Pair<List<Int>, List<String>> {
                val withoutBuild = version.substringBefore('+')
                val core = withoutBuild.substringBefore('-')
                val pre = withoutBuild.substringAfter('-', "").takeIf { it.isNotEmpty() }
                    ?.split('.') ?: emptyList()
                return core.split('.').map { it.toIntOrNull() ?: 0 } to pre
            }
            val (leftCore, leftPre) = parse(left)
            val (rightCore, rightPre) = parse(right)
            for (index in 0 until maxOf(leftCore.size, rightCore.size)) {
                val compare = (leftCore.getOrNull(index) ?: 0).compareTo(rightCore.getOrNull(index) ?: 0)
                if (compare != 0) return compare
            }
            if (leftPre.isEmpty() && rightPre.isEmpty()) return 0
            if (leftPre.isEmpty()) return 1
            if (rightPre.isEmpty()) return -1
            for (index in 0 until maxOf(leftPre.size, rightPre.size)) {
                val a = leftPre.getOrNull(index) ?: return -1
                val b = rightPre.getOrNull(index) ?: return 1
                val an = a.toIntOrNull()
                val bn = b.toIntOrNull()
                val compare = when {
                    an != null && bn != null -> an.compareTo(bn)
                    an != null -> -1
                    bn != null -> 1
                    else -> a.compareTo(b)
                }
                if (compare != 0) return compare
            }
            return 0
        }
    }
}
