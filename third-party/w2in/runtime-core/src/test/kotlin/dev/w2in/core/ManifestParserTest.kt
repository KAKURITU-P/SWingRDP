package dev.w2in.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets

class ManifestParserTest {

    private fun manifest(overrides: Map<String, Any?> = emptyMap()): ByteArray {
        val json = JSONObject()
            .put("specVersion", "0.1")
            .put("id", "dev.w2in.test")
            .put("name", "Test Pad")
            .put("version", "1.2.3")
            .put("entry", "content/index.html")
            .put("description", "test")
            .put(
                "permissions",
                JSONObject()
                    .put(
                        "required",
                        JSONArray(listOf(
                            JSONObject().put("id", "input.keyboard").put("reason", "keys"),
                        )),
                    )
                    .put(
                        "optional",
                        JSONArray(listOf(
                            JSONObject().put("id", "storage.private").put("reason", "presets"),
                        )),
                    ),
            )
            .put("protocol", JSONObject().put("min", 1).put("max", 1))
            .put(
                "integrity",
                JSONObject()
                    .put("algorithm", "sha256")
                    .put("files", JSONObject().put("content/index.html", "0".repeat(64))),
            )
        for ((key, value) in overrides) {
            if (value == null) json.remove(key) else json.put(key, value)
        }
        return json.toString().toByteArray(StandardCharsets.UTF_8)
    }

    @Test
    fun parsesValidManifest() {
        val parsed = ManifestParser.parse(manifest())
        assertEquals("dev.w2in.test", parsed.id)
        assertEquals(
            setOf(W2inPermission.INPUT_KEYBOARD, W2inPermission.STORAGE_PRIVATE),
            parsed.permissions,
        )
        assertEquals(listOf("input.keyboard", "storage.private"), parsed.requestedCapabilities())
        assertEquals("keys", parsed.requestFor(W2inPermission.INPUT_KEYBOARD)?.reason)
        assertTrue(parsed.requestFor(W2inPermission.INPUT_KEYBOARD)?.required == true)
        assertFalse(parsed.requestFor(W2inPermission.STORAGE_PRIVATE)?.required == true)
    }

    @Test
    fun installedLegacyVersionIsReadableButNewImportIsRejected() {
        val legacy = manifest(mapOf("version" to "01.0.0"))
        assertThrows(PackageFormatException::class.java) { ManifestParser.parse(legacy) }
        assertEquals("01.0.0", ManifestParser.parseInstalled(legacy).version)
    }

    @Test
    fun acceptsLegacyPermissionArrayAsRequired() {
        val parsed = ManifestParser.parse(
            manifest(mapOf("permissions" to JSONArray(listOf("input.keyboard", "input.pointer")))),
        )
        assertEquals(2, parsed.requiredPermissions.size)
        assertTrue(parsed.optionalPermissions.isEmpty())
        assertTrue(parsed.requiredPermissions.all { it.reason.isEmpty() })
    }

    @Test
    fun parsesDeveloperInfo() {
        val parsed = ManifestParser.parse(
            manifest(
                mapOf(
                    "developer" to JSONObject()
                        .put("name", "Example Dev")
                        .put("contact", "dev@example.invalid")
                        .put("url", "https://example.invalid"),
                ),
            ),
        )
        assertEquals("Example Dev", parsed.developer?.name)
        assertEquals("dev@example.invalid", parsed.developer?.contact)
    }

    @Test
    fun integrityIsOptional() {
        val parsed = ManifestParser.parse(manifest(mapOf("integrity" to null)))
        assertNull(parsed.integrity)
    }

    @Test
    fun rejectsUnknownPermission() {
        val bytes = manifest(
            mapOf(
                "permissions" to JSONObject().put(
                    "required",
                    JSONArray(listOf(JSONObject().put("id", "system.anything"))),
                ),
            ),
        )
        assertThrows(PackageFormatException::class.java) { ManifestParser.parse(bytes) }
    }

    @Test
    fun acceptsEntryOutsideContentButRejectsReservedPaths() {
        val parsed = ManifestParser.parse(
            manifest(
                mapOf(
                    "entry" to "index.html",
                    "integrity" to JSONObject()
                        .put("algorithm", "sha256")
                        .put("files", JSONObject().put("index.html", "0".repeat(64))),
                ),
            ),
        )
        assertEquals("index.html", parsed.entry)
        assertThrows(PackageFormatException::class.java) {
            ManifestParser.parse(manifest(mapOf("entry" to "META-INF/index.html")))
        }
        assertThrows(PackageFormatException::class.java) {
            ManifestParser.parse(manifest(mapOf("entry" to "../index.html")))
        }
    }

    @Test
    fun rejectsUnsupportedProtocolRange() {
        val bytes = manifest(mapOf("protocol" to JSONObject().put("min", 2).put("max", 3)))
        assertThrows(PackageFormatException::class.java) { ManifestParser.parse(bytes) }
    }

    @Test
    fun rejectsTraversalPaths() {
        assertFalse(ManifestParser.isSafeRelativePath("../manifest.json"))
        assertFalse(ManifestParser.isSafeRelativePath("content/../../x"))
        assertFalse(ManifestParser.isSafeRelativePath("C:/x"))
        assertFalse(ManifestParser.isSafeRelativePath("content\\x"))
        assertTrue(ManifestParser.isSafeRelativePath("content/deep/ok.html"))
    }

    @Test
    fun rejectsDuplicatePermissionsAcrossRequiredAndOptional() {
        val bytes = manifest(
            mapOf(
                "permissions" to JSONObject()
                    .put("required", JSONArray(listOf("input.keyboard")))
                    .put("optional", JSONArray(listOf("input.keyboard"))),
            ),
        )
        assertThrows(PackageFormatException::class.java) { ManifestParser.parse(bytes) }
    }

    @Test
    fun rejectsOverlongPermissionReason() {
        val bytes = manifest(
            mapOf(
                "permissions" to JSONObject().put(
                    "required",
                    JSONArray(listOf(
                        JSONObject().put("id", "input.keyboard").put("reason", "x".repeat(281)),
                    )),
                ),
            ),
        )
        assertThrows(PackageFormatException::class.java) { ManifestParser.parse(bytes) }
    }
}
