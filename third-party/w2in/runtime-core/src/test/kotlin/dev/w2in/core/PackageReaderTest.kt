package dev.w2in.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PackageReaderTest {

    private fun zip(entries: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, bytes) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun packageBytes(
        content: Map<String, String> = mapOf("content/index.html" to "<html>ok</html>"),
        permissions: List<String> = listOf("input.keyboard"),
        signature: Pair<ByteArray, ByteArray>? = null,
        includeIntegrity: Boolean = true,
        entry: String = "content/index.html",
    ): ByteArray {
        val contentBytes = content.mapValues { it.value.toByteArray(StandardCharsets.UTF_8) }
        val hashes = JSONObject()
        for ((path, bytes) in contentBytes) hashes.put(path, sha256Hex(bytes))
        val manifest = JSONObject()
            .put("specVersion", "0.1")
            .put("id", "dev.w2in.test")
            .put("name", "Test Pad")
            .put("version", "1.0.0")
            .put("entry", entry)
            .put("permissions", org.json.JSONArray(permissions))
            .put("protocol", JSONObject().put("min", 1).put("max", 1))
        if (includeIntegrity) {
            manifest.put("integrity", JSONObject().put("algorithm", "sha256").put("files", hashes))
        }
        val manifestBytes = manifest.toString(2).toByteArray(StandardCharsets.UTF_8)
        val entries = LinkedHashMap<String, ByteArray>()
        entries["manifest.json"] = manifestBytes
        entries.putAll(contentBytes)
        if (signature != null) {
            val (publicKey, sig) = signature
            entries["META-INF/publisher.sig"] = sig
            entries["META-INF/publisher.json"] = JSONObject()
                .put("algorithm", "ed25519")
                .put("keyId", "test-key")
                .put("publicKey", java.util.Base64.getEncoder().encodeToString(publicKey))
                .toString()
                .toByteArray(StandardCharsets.UTF_8)
        }
        return zip(entries)
    }

    @Test
    fun readsAndVerifiesContentHashes() {
        val loaded = PackageReader.read(packageBytes())
        assertEquals("dev.w2in.test", loaded.manifest.id)
        assertTrue(loaded.files.containsKey("content/index.html"))
        assertFalse(loaded.signature.present)
        assertEquals("dev.w2in.test", loaded.identity.id)
    }

    @Test
    fun acceptsEntryAtPackageRoot() {
        val loaded = PackageReader.read(
            packageBytes(
                content = mapOf("index.html" to "<html>root</html>", "pad.js" to "1"),
                entry = "index.html",
            ),
        )
        assertEquals("index.html", loaded.manifest.entry)
        assertTrue(loaded.files.containsKey("pad.js"))
    }

    @Test
    fun rejectsEntryThatIsNotInTheArchive() {
        assertThrows(PackageFormatException::class.java) {
            PackageReader.read(packageBytes(entry = "content/missing.html", includeIntegrity = false))
        }
    }

    @Test
    fun acceptsUnsignedPackageWithoutIntegrity() {
        val loaded = PackageReader.read(packageBytes(includeIntegrity = false))
        assertEquals("dev.w2in.test", loaded.manifest.id)
        assertFalse(loaded.signature.present)
        assertEquals(64, loaded.packageSha256.length)
    }

    @Test
    fun rejectsContentThatIsNotInIntegrity() {
        val index = "<html>ok</html>".toByteArray(StandardCharsets.UTF_8)
        val manifest = JSONObject()
            .put("specVersion", "0.1")
            .put("id", "dev.w2in.test")
            .put("name", "Test Pad")
            .put("version", "1.0.0")
            .put("entry", "content/index.html")
            .put("permissions", org.json.JSONArray())
            .put("protocol", JSONObject().put("min", 1).put("max", 1))
            .put(
                "integrity",
                JSONObject().put("algorithm", "sha256").put(
                    "files",
                    JSONObject().put("content/index.html", sha256Hex(index)),
                ),
            )
            .toString()
            .toByteArray(StandardCharsets.UTF_8)
        val bytes = zip(
            mapOf(
                "manifest.json" to manifest,
                "content/index.html" to index,
                "content/extra.js" to "alert(1)".toByteArray(),
            ),
        )
        assertThrows(PackageFormatException::class.java) { PackageReader.read(bytes) }
    }

    @Test
    fun rejectsHashMismatch() {
        val manifest = JSONObject()
            .put("specVersion", "0.1")
            .put("id", "dev.w2in.test")
            .put("name", "Test Pad")
            .put("version", "1.0.0")
            .put("entry", "content/index.html")
            .put("permissions", org.json.JSONArray())
            .put("protocol", JSONObject().put("min", 1).put("max", 1))
            .put(
                "integrity",
                JSONObject().put("algorithm", "sha256").put(
                    "files",
                    JSONObject().put("content/index.html", "0".repeat(64)),
                ),
            )
            .toString()
            .toByteArray(StandardCharsets.UTF_8)
        val bytes = zip(
            mapOf(
                "manifest.json" to manifest,
                "content/index.html" to "<html>original</html>".toByteArray(),
            ),
        )
        assertThrows(PackageFormatException::class.java) { PackageReader.read(bytes) }
    }

    @Test
    fun rejectsOversizedPackageBeforeParsing() {
        assertThrows(PackageFormatException::class.java) {
            PackageReader.read(ByteArray(W2in.MAX_PACKAGE_BYTES + 1))
        }
    }

    @Test
    fun rejectsTooManyZipEntries() {
        val entries = LinkedHashMap<String, ByteArray>()
        for (i in 0..W2in.MAX_ENTRIES) entries["content/$i.js"] = ByteArray(1)
        assertThrows(PackageFormatException::class.java) { PackageReader.read(zip(entries)) }
    }

    @Test
    fun rejectsOversizedZipEntry() {
        val entries = LinkedHashMap<String, ByteArray>()
        entries["manifest.json"] = "{}".toByteArray()
        entries["content/huge.bin"] = ByteArray(W2in.MAX_ENTRY_BYTES + 1)
        assertThrows(PackageFormatException::class.java) { PackageReader.read(zip(entries)) }
    }

    @Test
    fun rejectsReservedRuntimePaths() {
        val entries = LinkedHashMap<String, ByteArray>()
        entries["manifest.json"] = "{}".toByteArray()
        entries["__w2in/sdk.js"] = "x".toByteArray()
        assertThrows(PackageFormatException::class.java) { PackageReader.read(zip(entries)) }
    }

    private fun pngHeader(width: Int, height: Int): ByteArray {
        val data = ByteArray(24)
        data[0] = 0x89.toByte(); data[1] = 0x50; data[2] = 0x4E; data[3] = 0x47
        data[12] = 'I'.code.toByte(); data[13] = 'H'.code.toByte()
        data[14] = 'D'.code.toByte(); data[15] = 'R'.code.toByte()
        fun putInt(offset: Int, value: Int) {
            data[offset] = (value ushr 24).toByte()
            data[offset + 1] = (value ushr 16).toByte()
            data[offset + 2] = (value ushr 8).toByte()
            data[offset + 3] = value.toByte()
        }
        putInt(16, width)
        putInt(20, height)
        return data
    }

    private fun iconPackage(icon: ByteArray?): ByteArray {
        val html = "<html>icon</html>".toByteArray(StandardCharsets.UTF_8)
        val integrity = JSONObject().put("content/index.html", sha256Hex(html))
        if (icon != null) integrity.put("content/icon.png", sha256Hex(icon))
        val manifest = JSONObject()
            .put("specVersion", "0.1")
            .put("id", "dev.w2in.icon")
            .put("name", "Icon Test")
            .put("version", "1.0.0")
            .put("entry", "content/index.html")
            .put("protocol", JSONObject().put("min", 1).put("max", 1))
            .put("integrity", JSONObject().put("algorithm", "sha256").put("files", integrity))
        if (icon != null) manifest.put("icon", "content/icon.png")
        val entries = LinkedHashMap<String, ByteArray>()
        entries["manifest.json"] = manifest.toString().toByteArray(StandardCharsets.UTF_8)
        entries["content/index.html"] = html
        if (icon != null) entries["content/icon.png"] = icon
        return zip(entries)
    }

    @Test
    fun validatesDeclaredIcon() {
        assertEquals("content/icon.png", PackageReader.read(iconPackage(pngHeader(256, 256))).manifest.icon)
        assertThrows(PackageFormatException::class.java) {
            PackageReader.read(iconPackage(pngHeader(2048, 256)))
        }
        assertThrows(PackageFormatException::class.java) {
            PackageReader.read(iconPackage("not an image".toByteArray()))
        }
        assertThrows(PackageFormatException::class.java) {
            val bytes = iconPackage(pngHeader(64, 64))
            val manifest = JSONObject()
                .put("specVersion", "0.1")
                .put("id", "dev.w2in.icon")
                .put("name", "Icon Test")
                .put("version", "1.0.0")
                .put("entry", "content/index.html")
                .put("icon", "content/missing.png")
                .put("protocol", JSONObject().put("min", 1).put("max", 1))
            PackageReader.read(zip(mapOf("manifest.json" to manifest.toString().toByteArray(), "content/index.html" to "<html/>".toByteArray())))
            bytes
        }
    }

    @Test
    fun rejectsTraversalEntries() {
        val bytes = zip(
            mapOf(
                "manifest.json" to "{}".toByteArray(),
                "../escape.html" to "x".toByteArray(),
            ),
        )
        assertThrows(PackageFormatException::class.java) { PackageReader.read(bytes) }
    }

    @Test
    fun rejectsIncompleteSignature() {
        val loaded = packageBytes(signature = Pair(ByteArray(32), ByteArray(64)))
        // The signature entries exist, but the signature itself is invalid.
        assertThrows(PackageFormatException::class.java) { PackageReader.read(loaded) }
    }

    @Test
    fun rejectsContentOutsideAllowedLayout() {
        val bytes = zip(
            mapOf(
                "manifest.json" to "{}".toByteArray(),
                "native/lib.so" to "x".toByteArray(),
            ),
        )
        assertThrows(PackageFormatException::class.java) { PackageReader.read(bytes) }
    }
}
