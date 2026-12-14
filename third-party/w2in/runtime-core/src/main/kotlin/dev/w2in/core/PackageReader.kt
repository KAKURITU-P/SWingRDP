package dev.w2in.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.zip.ZipInputStream

data class SignatureInfo(
    val present: Boolean,
    val verified: Boolean,
    val keyId: String?,
    val publicKeyBase64: String?,
    val algorithm: String?,
)

data class LoadedPackage(
    val manifest: W2inManifest,
    val manifestBytes: ByteArray,
    val manifestSha256: String,
    val packageSha256: String,
    val files: Map<String, ByteArray>,
    val signature: SignatureInfo,
) {
    val identity: PackageIdentity
        get() = PackageIdentity(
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
                ?.let { Ed25519.decodeBase64(it) }
                ?.let { sha256Hex(it) },
        )
}

/**
 * .w2in (ZIP) をメモリ上で検証する。
 *
 * 信頼境界:
 * - まず ZIP のパス・サイズを制限し、展開爆弾とパストラバーサルを拒否する。
 * - manifest.json を厳格に検証する。
 * - integrity.files の SHA-256 を全件照合する。
 * - META-INF の署名があれば manifest.json のバイト列に対して Ed25519 検証する。
 * - 署名が「あるのに不正」な場合は常に拒否する（fail closed）。
 */
object PackageReader {
    private const val MANIFEST = "manifest.json"

    fun read(file: File): LoadedPackage {
        if (file.length() > W2in.MAX_PACKAGE_BYTES) {
            throw PackageFormatException("package is too large")
        }
        return read(file.readBytes())
    }

    fun read(bytes: ByteArray): LoadedPackage {
        if (bytes.size > W2in.MAX_PACKAGE_BYTES) {
            throw PackageFormatException("package is too large")
        }

        val files = readZip(bytes)
        val manifestBytes = files[MANIFEST]
            ?: throw PackageFormatException("manifest.json is missing")
        val manifest = ManifestParser.parse(manifestBytes)
        if (!files.containsKey(manifest.entry)) {
            throw PackageFormatException("entry is missing: ${manifest.entry}")
        }
        validateIcon(files, manifest)

        validateAllowedLayout(files)
        verifyIntegrity(files, manifest)
        val signature = verifySignature(files, manifestBytes)
        if (signature.present && manifest.integrity == null) {
            // A signature over the manifest alone does not protect the content files.
            throw PackageFormatException("signed packages must declare integrity")
        }

        return LoadedPackage(
            manifest = manifest,
            manifestBytes = manifestBytes,
            manifestSha256 = sha256Hex(manifestBytes),
            packageSha256 = sha256Hex(bytes),
            files = files.filterKeys { it != MANIFEST && !it.startsWith("META-INF/") },
            signature = signature,
        )
    }

    private fun readZip(bytes: ByteArray): Map<String, ByteArray> {
        val entries = LinkedHashMap<String, ByteArray>()
        var total = 0L
        var count = 0
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                count++
                if (count > W2in.MAX_ENTRIES) throw PackageFormatException("too many zip entries")
                val name = entry.name
                if (!ManifestParser.isSafeRelativePath(name)) {
                    throw PackageFormatException("unsafe zip entry: $name")
                }
                if (entry.isDirectory) {
                    zip.closeEntry()
                    continue
                }
                if (entries.containsKey(name)) {
                    throw PackageFormatException("duplicate zip entry: $name")
                }
                val buffer = ByteArrayOutputStream()
                val chunk = ByteArray(16 * 1024)
                var entryBytes = 0
                while (true) {
                    val read = zip.read(chunk)
                    if (read < 0) break
                    entryBytes += read
                    total += read
                    if (entryBytes > W2in.MAX_ENTRY_BYTES) {
                        throw PackageFormatException("zip entry is too large: $name")
                    }
                    if (total > W2in.MAX_UNCOMPRESSED_BYTES) {
                        throw PackageFormatException("package expands beyond the limit")
                    }
                    buffer.write(chunk, 0, read)
                }
                entries[name] = buffer.toByteArray()
                zip.closeEntry()
            }
        }
        return entries
    }

    private fun validateIcon(files: Map<String, ByteArray>, manifest: W2inManifest) {
        val path = manifest.icon ?: return
        val data = files[path] ?: throw PackageFormatException("icon is missing: $path")
        if (data.size > MAX_ICON_BYTES) throw PackageFormatException("icon is too large")
        val size = when {
            isPng(data) -> readInt(data, 16) to readInt(data, 20)
            isJpeg(data) -> jpegSize(data)
            else -> throw PackageFormatException("icon must be PNG or JPEG")
        }
        val width = size.first
        val height = size.second
        if (width !in 1..MAX_ICON_DIMENSION || height !in 1..MAX_ICON_DIMENSION) {
            throw PackageFormatException("icon dimensions are out of range")
        }
    }

    private fun isPng(data: ByteArray): Boolean =
        data.size >= 24 &&
            data[0] == 0x89.toByte() && data[1] == 0x50.toByte() &&
            data[2] == 0x4E.toByte() && data[3] == 0x47.toByte()

    private fun isJpeg(data: ByteArray): Boolean =
        data.size >= 4 && data[0] == 0xFF.toByte() && data[1] == 0xD8.toByte()

    private fun readInt(data: ByteArray, offset: Int): Int =
        ((data[offset].toInt() and 0xFF) shl 24) or
            ((data[offset + 1].toInt() and 0xFF) shl 16) or
            ((data[offset + 2].toInt() and 0xFF) shl 8) or
            (data[offset + 3].toInt() and 0xFF)

    private fun jpegSize(data: ByteArray): Pair<Int, Int> {
        var index = 2
        while (index + 9 < data.size) {
            if (data[index].toInt() and 0xFF != 0xFF) { index++; continue }
            val marker = data[index + 1].toInt() and 0xFF
            if (marker in 0xC0..0xC3 || marker in 0xC5..0xC7 ||
                marker in 0xC9..0xCB || marker in 0xCD..0xCF
            ) {
                val height = ((data[index + 5].toInt() and 0xFF) shl 8) or
                    (data[index + 6].toInt() and 0xFF)
                val width = ((data[index + 7].toInt() and 0xFF) shl 8) or
                    (data[index + 8].toInt() and 0xFF)
                return width to height
            }
            val length = ((data[index + 2].toInt() and 0xFF) shl 8) or
                (data[index + 3].toInt() and 0xFF)
            if (length < 2) break
            index += 2 + length
        }
        throw PackageFormatException("invalid JPEG icon")
    }

    private const val MAX_ICON_BYTES = 512 * 1024
    private const val MAX_ICON_DIMENSION = 1024

    private fun validateAllowedLayout(files: Map<String, ByteArray>) {
        for (name in files.keys) {
            // .w2in/ is runtime metadata; __w2in/ is the runtime-served SDK namespace.
            if (name.startsWith(".w2in/") || name.startsWith("__w2in/")) {
                throw PackageFormatException("reserved package path: $name")
            }
        }
    }

    private fun verifyIntegrity(files: Map<String, ByteArray>, manifest: W2inManifest) {
        val integrity = manifest.integrity ?: return
        val actualContent = files.keys
            .filterNot { it == MANIFEST || it.startsWith("META-INF/") }
            .toSet()
        val declared = integrity.files.keys
        if (actualContent != declared) {
            val missing = actualContent - declared
            val extra = declared - actualContent
            throw PackageFormatException(
                "integrity.files must list every package file " +
                    "(missing=${missing.take(3)}, unknown=${extra.take(3)})"
            )
        }
        for ((path, expected) in integrity.files) {
            val data = files[path] ?: throw PackageFormatException("missing file: $path")
            if (sha256Hex(data) != expected) {
                throw PackageFormatException("integrity mismatch: $path")
            }
        }
    }

    private fun verifySignature(
        files: Map<String, ByteArray>,
        manifestBytes: ByteArray,
    ): SignatureInfo {
        val signatureBytes = files["META-INF/publisher.sig"]
        val publisherBytes = files["META-INF/publisher.json"]
        if (signatureBytes == null && publisherBytes == null) {
            return SignatureInfo(false, false, null, null, null)
        }
        if (signatureBytes == null || publisherBytes == null) {
            throw PackageFormatException("incomplete signature metadata")
        }
        val meta = try {
            org.json.JSONObject(String(publisherBytes, StandardCharsets.UTF_8))
        } catch (_: Exception) {
            throw PackageFormatException("invalid META-INF/publisher.json")
        }
        val algorithm = meta.optString("algorithm")
        if (algorithm != "ed25519") throw PackageFormatException("unsupported signature algorithm")
        val keyId = meta.optString("keyId").takeIf { it.isNotBlank() }
            ?: throw PackageFormatException("signature keyId is missing")
        if (keyId.length > 128) throw PackageFormatException("signature keyId is too long")
        val publicKeyB64 = meta.optString("publicKey")
        val publicKey = Ed25519.decodeBase64(publicKeyB64)
            ?: throw PackageFormatException("invalid signature publicKey")
        if (!Ed25519.verify(publicKey, manifestBytes, signatureBytes)) {
            throw PackageFormatException("signature verification failed")
        }
        return SignatureInfo(true, true, keyId, publicKeyB64, algorithm)
    }
}
