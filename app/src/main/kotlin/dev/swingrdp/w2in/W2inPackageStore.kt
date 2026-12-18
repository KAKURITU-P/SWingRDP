// SPDX-License-Identifier: Apache-2.0
// Adapted from KAKURITU-P/W2In app/src/main/java/dev/w2in/reference/PackageStore.kt
// at 2b0fed6. Copyright W2IN contributors.
package dev.swingrdp.w2in

import android.content.Context
import android.content.SharedPreferences
import dev.w2in.core.LoadedPackage
import dev.w2in.core.ManifestParser
import dev.w2in.core.PackageDescriptor
import dev.w2in.core.PackageIdentity
import dev.w2in.core.PackagePermission
import dev.w2in.core.PackageReader
import dev.w2in.core.PackageUpdate
import dev.w2in.core.PackageUpdateAssessment
import dev.w2in.core.PackageVersion
import dev.w2in.core.SemVer
import dev.w2in.core.SignatureInfo
import dev.w2in.core.W2inManifest
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.Properties
import java.util.UUID

/**
 * Small key-value surface so the package store can be tested without Android.
 *
 * [put] must apply all values and removals atomically: switching the current
 * version and the active Input has to survive a process stop as one change.
 */
interface PackagePreferences {
    fun getString(key: String): String?
    fun put(values: Map<String, String>, remove: Set<String> = emptySet())
}

class SharedPreferencesPackagePreferences(
    private val prefs: SharedPreferences,
) : PackagePreferences {
    override fun getString(key: String): String? = prefs.getString(key, null)

    override fun put(values: Map<String, String>, remove: Set<String>) {
        if (values.isEmpty() && remove.isEmpty()) return
        val editor = prefs.edit()
        for ((key, value) in values) editor.putString(key, value)
        for (key in remove) editor.remove(key)
        check(editor.commit()) { "package preferences could not be persisted" }
    }
}

/**
 * 検証済みパッケージをアプリ専用領域へ展開する。
 *
 * - 展開前に PackageReader が ZIP パス・サイズ・整合性・署名を検証する。
 * - 書き込みは staging ディレクトリで行い、承認後に rename する。
 * - 現行版の参照は信頼主体ごとに永続化し、旧版はロールバック用に残す。
 * - パッケージ間でファイルを共有しない。
 */
class W2inPackageStore internal constructor(
    private val root: File,
    private val prefs: PackagePreferences,
) {

    constructor(context: Context) : this(
        // Same root and preference file as the earlier SWingRDP store so existing
        // installs and the active reference stay readable across the upgrade.
        File(context.filesDir, "w2in-packages"),
        SharedPreferencesPackagePreferences(
            context.getSharedPreferences("w2in_packages", Context.MODE_PRIVATE),
        ),
    )

    data class Installed(
        val directory: File,
        val manifest: W2inManifest,
        val identity: PackageIdentity,
        val signature: SignatureInfo,
        /** Where the package came from, when the runtime knows it. */
        val source: String?,
        /** Stable per-install identifier; unsigned packages use it for storage. */
        val installId: String,
        /**
         * True only when the stored manifest, package hash, signature record
         * and install id were all present and readable. Extension approvals
         * require this record in addition to full package integrity.
         */
        val verificationRecordComplete: Boolean = false,
    ) {
        val entryFile: File get() = File(directory, manifest.entry)
        val iconFile: File? get() = manifest.icon?.let { File(directory, it) }

        val descriptor: PackageDescriptor
            get() = PackageDescriptor(
                id = identity.id,
                name = identity.name,
                version = identity.version,
                packageSha256 = identity.packageSha256,
                signerKeySha256 = identity.signerKeySha256,
                installId = installId,
                signaturePresent = signature.present,
                permissions = manifest.permissionRequests.map {
                    PackagePermission(it.permission.wire, it.required)
                },
            )
    }

    /** A validated package in the staging area, waiting for user approval. */
    data class Prepared(
        val next: Installed,
        /** Current install this would update, or null for a new identity. */
        val target: Installed?,
        val assessment: PackageUpdateAssessment,
        val plannedInstallId: String,
        val source: String?,
        /** Manifest bytes hash of the approved package. */
        internal val manifestSha256: String,
        /** Per-file hashes of the approved package content. */
        internal val contentSha256: Map<String, String>,
    ) {
        val stagingDirectory: File get() = next.directory
    }

    /** More than one unsigned install could be the update target. */
    class AmbiguousTarget(val candidates: List<Installed>) :
        Exception("multiple unsigned installs; choose an update target")

    /**
     * The same package bytes are already installed under this trust identity but
     * are not the current version. Nothing is switched; an explicit rollback in
     * the version manager is required.
     */
    class AlreadyInstalled(val installed: Installed) :
        Exception(
            "this package is already installed as ${installed.identity.version} " +
                "(retained); no changes were made",
        )

    data class Recovery(val rolledBack: List<String>, val completed: List<String>)

    private val stagingRoot = File(root, ".staging")
    private val pendingRoot = File(root, ".pending")

    // ---------- preparation ----------

    fun prepare(
        bytes: ByteArray,
        source: String? = null,
        targetInstallId: String? = null,
        newInstall: Boolean = false,
    ): Prepared = prepare(PackageReader.read(bytes), source, targetInstallId, newInstall)

    /**
     * Validates and stages a package without changing any current reference.
     * The caller must either [commit] or [discard] the result.
     */
    fun prepare(
        loaded: LoadedPackage,
        source: String? = null,
        targetInstallId: String? = null,
        newInstall: Boolean = false,
    ): Prepared {
        val id = loaded.manifest.id
        val signer = loaded.identity.signerKeySha256
        val target = selectTarget(id, signer, targetInstallId, newInstall)
        val plannedInstallId = when {
            target != null && PackageVersion.sameTrustIdentity(
                target.identity.signerKeySha256,
                target.installId,
                signer,
                target.installId,
            ) -> target.installId
            else -> UUID.randomUUID().toString()
        }
        val next = stage(loaded, plannedInstallId, source)
        val assessment = PackageUpdate.assess(
            target?.descriptor,
            descriptorOf(loaded, plannedInstallId),
        )
        return Prepared(
            next = next,
            target = target,
            assessment = assessment,
            plannedInstallId = plannedInstallId,
            source = source,
            manifestSha256 = loaded.manifestSha256,
            contentSha256 = loaded.files.mapValues { dev.w2in.core.sha256Hex(it.value) },
        )
    }

    private fun selectTarget(
        id: String,
        signer: String?,
        targetInstallId: String?,
        newInstall: Boolean,
    ): Installed? {
        if (newInstall) return null
        if (targetInstallId != null) {
            // Install IDs are shared by all versions of one trust identity, so
            // prefer the version that is currently referenced.
            val matching = listAll().filter {
                it.identity.id == id && it.installId == targetInstallId
            }
            return matching.firstOrNull {
                prefs.getString(currentKey(identityKey(it))) == it.directory.absolutePath
            } ?: matching.firstOrNull()
                ?: throw IllegalArgumentException("update target is not installed")
        }
        val visible = list().filter { it.identity.id == id }
        if (signer != null) {
            visible.firstOrNull { it.identity.signerKeySha256 == signer }?.let { return it }
        } else {
            val unsigned = visible.filter { it.identity.signerKeySha256 == null }
            if (unsigned.size > 1) throw AmbiguousTarget(unsigned)
            unsigned.firstOrNull()?.let { return it }
        }
        // Different trust identity: keep the current install as the comparison
        // target so the change is classified as a trust change, never an update.
        val active = active()
        return visible.firstOrNull {
            it.directory.absolutePath == active?.directory?.absolutePath
        } ?: visible.maxWithOrNull(Comparator { a, b -> compareVersions(a, b) })
    }

    private fun descriptorOf(loaded: LoadedPackage, installId: String): PackageDescriptor =
        PackageDescriptor(
            id = loaded.manifest.id,
            name = loaded.manifest.name,
            version = loaded.manifest.version,
            packageSha256 = loaded.packageSha256,
            signerKeySha256 = loaded.identity.signerKeySha256,
            installId = installId,
            signaturePresent = loaded.signature.present,
            permissions = loaded.manifest.permissionRequests.map {
                PackagePermission(it.permission.wire, it.required)
            },
        )

    private fun stage(loaded: LoadedPackage, installId: String, source: String?): Installed {
        val staging = File(stagingRoot, UUID.randomUUID().toString())
        try {
            for ((path, data) in loaded.files) {
                val file = File(staging, path)
                file.parentFile?.mkdirs()
                file.writeBytes(data)
            }
            check(File(staging, loaded.manifest.entry).isFile) { "package entry is missing" }
            // Runtime metadata is kept out of the HTML-visible package root.
            val meta = File(staging, ".w2in").apply { mkdirs() }
            File(meta, "manifest.json").writeBytes(loaded.manifestBytes)
            File(meta, "package.sha256").writeText(loaded.packageSha256)
            File(meta, "signature.json").writeText(signatureJson(loaded.signature).toString())
            File(meta, "install-id").writeText(installId)
            source?.let { File(meta, "source.txt").writeText(it) }
            return readInstalled(staging) ?: error("staged package cannot be read back")
        } catch (e: Exception) {
            staging.deleteRecursively()
            throw e
        }
    }

    fun discard(prepared: Prepared) {
        prepared.stagingDirectory.deleteRecursively()
    }

    // ---------- committing ----------

    /**
     * Moves a prepared package into place and switches the current reference.
     *
     * The reference switch is one atomic preference write. A journal entry
     * makes an interrupted commit recoverable on the next start.
     */
    fun commit(prepared: Prepared): Installed {
        val next = prepared.next
        val identity = identityKey(next)
        val currentKey = currentKey(identity)
        val oldCurrent = prefs.getString(currentKey)

        // The same bytes under the same trust identity are one install, never a
        // second copy. Re-importing must not move the current reference to a
        // retained older version either.
        val duplicate = listAll().firstOrNull {
            it.identity.id == next.identity.id &&
                it.identity.packageSha256 == next.identity.packageSha256 &&
                it.identity.signerKeySha256 == next.identity.signerKeySha256 &&
                (it.identity.signerKeySha256 != null || it.installId == next.installId)
        }
        if (duplicate != null) {
            discard(prepared)
            val current = oldCurrent?.let { readInstalled(File(it)) }
            if (current?.directory?.absolutePath != duplicate.directory.absolutePath) {
                throw AlreadyInstalled(current ?: duplicate)
            }
            return duplicate
        }

        val target = finalDirectory(next)
        val journal = writeJournal(currentKey, target, oldCurrent, prepared.manifestSha256)
        try {
            target.parentFile?.mkdirs()
            if (target.exists()) throw IOException("update target already exists: ${target.name}")
            if (!next.directory.renameTo(target)) {
                throw IOException("package could not be moved into place")
            }
            val installed = readInstalled(target)
                ?: throw IOException("updated package cannot be read back")
            verifyExtracted(target, prepared)
            check(installed.installId == next.installId) { "updated install id mismatch" }
            prefs.put(
                mapOf(
                    currentKey to target.absolutePath,
                    "active" to target.absolutePath,
                    "last" to target.absolutePath,
                ),
            )
            journal.delete()
            return installed
        } catch (e: Exception) {
            if (prefs.getString(currentKey) == target.absolutePath) {
                // The switch itself succeeded; treat the update as committed.
                journal.delete()
                return readInstalled(target) ?: throw e
            }
            target.deleteRecursively()
            next.directory.deleteRecursively()
            journal.delete()
            throw e
        }
    }

    private fun finalDirectory(next: Installed): File {
        val idDir = File(root, next.identity.id)
        val label = next.installId.replace(Regex("[^A-Za-z0-9._-]"), "_").take(8)
        val base = "${next.identity.packageSha256}-$label"
        var candidate = File(idDir, base)
        var suffix = 1
        while (candidate.exists()) {
            candidate = File(idDir, "$base-$suffix")
            suffix++
        }
        return candidate
    }

    /**
     * Re-hashes the actual extracted files after the rename. The stored
     * package.sha256 metadata alone would also match a truncated or modified
     * extraction, so every content file is checked against the bytes that
     * PackageReader validated before approval.
     */
    private fun verifyExtracted(directory: File, prepared: Prepared) {
        val manifestFile = metadata(directory, "manifest.json")
        val manifestBytes = manifestFile.readBytes()
        if (dev.w2in.core.sha256Hex(manifestBytes) != prepared.manifestSha256) {
            throw IOException("updated manifest does not match the approved package")
        }
        val expected = prepared.contentSha256
        for ((path, hash) in expected) {
            val file = File(directory, path)
            if (!file.isFile) throw IOException("updated package is missing $path")
            if (dev.w2in.core.sha256Hex(file.readBytes()) != hash) {
                throw IOException("updated package content mismatch: $path")
            }
        }
        directory.walkTopDown().filter { it.isFile }.forEach { file ->
            val relative = file.relativeTo(directory).path.replace(File.separatorChar, '/')
            if (relative.startsWith(".w2in/")) return@forEach
            if (!expected.containsKey(relative)) {
                throw IOException("unexpected file in updated package: $relative")
            }
        }
        val manifest = ManifestParser.parseInstalled(manifestBytes)
        manifest.integrity?.let { integrity ->
            for ((path, hash) in integrity.files) {
                val file = File(directory, path)
                if (!file.isFile || dev.w2in.core.sha256Hex(file.readBytes()) != hash) {
                    throw IOException("updated package fails declared integrity: $path")
                }
            }
        }
    }

    private fun writeJournal(
        currentKey: String,
        newPath: File,
        oldPath: String?,
        manifestSha256: String,
    ): File {
        pendingRoot.mkdirs()
        val name = UUID.randomUUID().toString()
        val temp = File(pendingRoot, "$name.tmp")
        val journal = File(pendingRoot, "$name.properties")
        val props = Properties().apply {
            setProperty("currentKey", currentKey)
            setProperty("newPath", newPath.absolutePath)
            setProperty("oldPath", oldPath ?: "")
            setProperty("manifestSha256", manifestSha256)
            setProperty("activate", "true")
        }
        temp.outputStream().use { props.store(it, null) }
        check(temp.renameTo(journal)) { "update journal could not be written" }
        return journal
    }

    /**
     * Finishes or rolls back an interrupted commit. Safe to call on every start.
     * Staged packages cannot be approved after a restart and are removed.
     */
    fun recover(): Recovery {
        val rolledBack = ArrayList<String>()
        val completed = ArrayList<String>()

        stagingRoot.listFiles()?.forEach { it.deleteRecursively() }

        val journals = pendingRoot.listFiles()?.sortedBy { it.name } ?: emptyList()
        for (journal in journals) {
            if (journal.name.endsWith(".tmp")) {
                journal.delete()
                continue
            }
            val props = try {
                Properties().apply { journal.inputStream().use { load(it) } }
            } catch (_: Exception) {
                journal.renameTo(File(pendingRoot, journal.name + ".corrupt"))
                continue
            }
            val currentKey = props.getProperty("currentKey") ?: continue
            val newPath = props.getProperty("newPath") ?: continue
            val oldPath = props.getProperty("oldPath")?.takeIf { it.isNotEmpty() }
            if (prefs.getString(currentKey) == newPath) {
                if (!verifyRecovered(File(newPath), props.getProperty("manifestSha256"))) {
                    rollbackReference(currentKey, newPath, oldPath)
                    File(newPath).deleteRecursively()
                    rolledBack += newPath
                } else {
                    if (props.getProperty("activate") == "true" &&
                        prefs.getString("active") != newPath
                    ) {
                        prefs.put(mapOf("active" to newPath))
                    }
                    completed += newPath
                }
            } else {
                File(newPath).deleteRecursively()
                rolledBack += newPath
            }
            journal.delete()
        }
        return Recovery(rolledBack, completed)
    }

    /** Light check after a crash: manifest identity, entry, and declared integrity. */
    private fun verifyRecovered(directory: File, manifestSha256: String?): Boolean {
        if (!directory.isDirectory) return false
        val manifestFile = metadata(directory, "manifest.json")
        val manifestBytes = try {
            manifestFile.readBytes()
        } catch (_: Exception) {
            return false
        }
        if (!manifestSha256.isNullOrEmpty() &&
            dev.w2in.core.sha256Hex(manifestBytes) != manifestSha256
        ) {
            return false
        }
        val manifest = try {
            ManifestParser.parseInstalled(manifestBytes)
        } catch (_: Exception) {
            return false
        }
        if (!File(directory, manifest.entry).isFile) return false
        manifest.integrity?.let { integrity ->
            for ((path, hash) in integrity.files) {
                val file = File(directory, path)
                if (!file.isFile || dev.w2in.core.sha256Hex(file.readBytes()) != hash) {
                    return false
                }
            }
        }
        return true
    }

    private fun rollbackReference(currentKey: String, newPath: String, oldPath: String?) {
        val old = oldPath?.let { File(it) }
        val activeIsNew = prefs.getString("active") == newPath
        if (old != null && old.isDirectory && readInstalled(old) != null) {
            val values = LinkedHashMap<String, String>()
            values[currentKey] = old.absolutePath
            if (activeIsNew) values["active"] = old.absolutePath
            prefs.put(values)
        } else {
            val remove = LinkedHashSet<String>()
            remove += currentKey
            if (activeIsNew) remove += "active"
            if (prefs.getString("last") == newPath) remove += "last"
            prefs.put(emptyMap(), remove)
        }
    }

    // ---------- listing and references ----------

    private fun identityKey(installed: Installed): String = identityKey(
        installed.identity.id,
        installed.identity.signerKeySha256,
        installed.installId,
    )

    private fun identityKey(id: String, signer: String?, installId: String): String =
        id + ":" + (signer ?: "unsigned:$installId")

    private fun currentKey(identity: String): String = "current:$identity"

    private fun compareVersions(a: Installed, b: Installed): Int {
        val va = PackageVersion.parse(a.manifest.version)
        val vb = PackageVersion.parse(b.manifest.version)
        return when {
            va != null && vb != null -> va.compareTo(vb)
            va != null -> 1
            vb != null -> -1
            else -> a.manifest.version.compareTo(b.manifest.version)
        }
    }

    fun active(): Installed? {
        val path = prefs.getString("active") ?: return null
        return readInstalled(File(path))
    }

    fun findById(id: String): Installed? = list().firstOrNull { it.identity.id == id }

    /** Every installed directory, including superseded versions kept for rollback. */
    fun listAll(): List<Installed> {
        val result = ArrayList<Installed>()
        val ids = root.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }
            ?: return result
        for (idDir in ids) {
            val versions = idDir.listFiles()?.filter { it.isDirectory } ?: continue
            for (dir in versions) {
                readInstalled(dir)?.let { result += it }
            }
        }
        return result
    }

    /**
     * One visible Input per trust identity. A persisted current reference wins;
     * a retained version is never promoted automatically, not even after the
     * current version is deleted.
     */
    fun list(): List<Installed> {
        val activePath = prefs.getString("active")
        return listAll()
            .groupBy { identityKey(it) }
            .values
            .mapNotNull { versions ->
                val identity = identityKey(versions.first())
                val currentPath = prefs.getString(currentKey(identity))
                val chosen = if (currentPath != null) {
                    versions.firstOrNull { it.directory.absolutePath == currentPath }
                } else {
                    val initial = versions.firstOrNull {
                        it.directory.absolutePath == activePath
                    } ?: versions.maxWith(
                        compareBy { PackageVersion.parse(it.manifest.version) ?: SemVer(0, 0, 0) },
                    )
                    prefs.put(mapOf(currentKey(identity) to initial.directory.absolutePath))
                    initial
                }
                chosen
            }
            .sortedWith(compareBy({ it.identity.name.lowercase() }, { it.identity.version }))
    }

    /** Installed versions that are not the current one; rollback/deletion only. */
    fun retainedVersions(): List<Installed> {
        list()
        return listAll()
            .filter {
                prefs.getString(currentKey(identityKey(it))) != it.directory.absolutePath
            }
            .sortedWith(compareBy({ it.identity.name.lowercase() }, { it.identity.version }))
    }

    /** All versions of one trust identity, newest first. */
    fun versionsOf(installed: Installed): List<Installed> {
        val identity = identityKey(installed)
        return listAll()
            .filter { identityKey(it) == identity }
            .sortedWith(Comparator { a, b -> compareVersions(b, a) })
    }

    fun isCurrent(installed: Installed): Boolean =
        prefs.getString(currentKey(identityKey(installed))) == installed.directory.absolutePath

    /** Explicit user action. Saved-data compatibility with older versions is not guaranteed. */
    fun select(installed: Installed) {
        val exists = listAll().any { it.directory.absolutePath == installed.directory.absolutePath }
        require(exists) { "package is not installed" }
        prefs.put(
            mapOf(
                currentKey(identityKey(installed)) to installed.directory.absolutePath,
                "active" to installed.directory.absolutePath,
                "last" to installed.directory.absolutePath,
            ),
        )
    }

    fun rollback(installed: Installed) = select(installed)

    /** Deletes one retained version. The current version cannot be deleted here. */
    fun deleteVersion(installed: Installed) {
        require(!isCurrent(installed)) {
            "the current version must be uninstalled or replaced explicitly"
        }
        installed.directory.deleteRecursively()
    }

    /**
     * Removes every version of one trust identity and its current reference.
     * Other identities of the same Package ID are separate and stay installed.
     */
    fun uninstall(installed: Installed): Int {
        val identity = identityKey(installed)
        val versions = listAll().filter { identityKey(it) == identity }
        val paths = versions.map { it.directory.absolutePath }.toSet()
        versions.forEach { it.directory.deleteRecursively() }
        val remove = LinkedHashSet<String>()
        remove += currentKey(identity)
        if (prefs.getString("active") in paths) remove += "active"
        if (prefs.getString("last") in paths) remove += "last"
        prefs.put(emptyMap(), remove)
        return versions.size
    }

    // ---------- reading installed packages ----------

    private fun metadata(directory: File, name: String): File {
        val nested = File(File(directory, ".w2in"), name)
        return if (nested.isFile) nested else File(directory, name)
    }

    private fun readInstallId(directory: File): String? = try {
        File(File(directory, ".w2in"), "install-id").readText().trim().takeIf { it.isNotEmpty() }
    } catch (_: Exception) {
        null
    }

    private fun readInstalled(directory: File): Installed? {
        return try {
            val manifestBytes = metadata(directory, "manifest.json").readBytes()
            val manifest = ManifestParser.parseInstalled(manifestBytes)
            if (!File(directory, manifest.entry).isFile) return null
            val signatureJson = try {
                JSONObject(metadata(directory, "signature.json").readText())
            } catch (_: Exception) {
                null
            }
            val signature = SignatureInfo(
                present = signatureJson?.optBoolean("present", false) ?: false,
                verified = signatureJson?.optBoolean("verified", false) ?: false,
                keyId = signatureJson?.optString("keyId")?.takeIf { it.isNotBlank() },
                publicKeyBase64 = signatureJson?.optString("publicKey")?.takeIf { it.isNotBlank() },
                algorithm = signatureJson?.optString("algorithm")?.takeIf { it.isNotBlank() },
            )
            val manifestSha256 = dev.w2in.core.sha256Hex(manifestBytes)
            val storedPackageSha = try {
                metadata(directory, "package.sha256").readText().trim()
            } catch (_: Exception) {
                null
            }
            val packageShaValid = storedPackageSha != null &&
                storedPackageSha.matches(Regex("[0-9a-f]{64}"))
            val packageSha256 = if (packageShaValid) storedPackageSha!! else manifestSha256
            val storedInstallId = readInstallId(directory)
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
                    ?.let { dev.w2in.core.sha256Hex(it) },
            )
            val source = try {
                metadata(directory, "source.txt").readText().takeIf { it.isNotBlank() }
            } catch (_: Exception) {
                null
            }
            Installed(
                directory,
                manifest,
                identity,
                signature,
                source,
                storedInstallId ?: packageSha256,
                verificationRecordComplete = signatureJson != null && packageShaValid &&
                    storedInstallId != null,
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun signatureJson(signature: SignatureInfo): JSONObject = JSONObject()
        .put("present", signature.present)
        .put("verified", signature.verified)
        .put("keyId", signature.keyId ?: "")
        .put("publicKey", signature.publicKeyBase64 ?: "")
        .put("algorithm", signature.algorithm ?: "")
}
