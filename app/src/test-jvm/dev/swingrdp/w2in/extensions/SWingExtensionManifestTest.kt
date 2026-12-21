// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.w2in.extensions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.nio.file.Files

class SWingExtensionManifestTest {
    private val valid = """
        {"apiVersion":"1.0","permissions":{
          "required":[],
          "optional":[{"id":"swingrdp.display.zoom","reason":"Trackpad zoom"}]
        }}
    """.trimIndent().toByteArray()

    @Test
    fun parsesTheSupportedDeclaration() {
        val manifest = SWingExtensionManifest.parse(valid)
        assertEquals("1.0", manifest.apiVersion)
        assertEquals(setOf(SWingExtensionManifest.ZOOM_PERMISSION), manifest.permissionIds)
        assertEquals(64, manifest.declarationSha256.length)
    }

    @Test
    fun missingDeclarationIsNotAnError() {
        val directory = Files.createTempDirectory("swing-ext").toFile()
        assertNull(SWingExtensionManifest.read(directory))
    }

    @Test
    fun parsesTheOverlayPermission() {
        val manifest = SWingExtensionManifest.parse(
            """{"apiVersion":"1.0","permissions":{"optional":[{"id":"swingrdp.display.overlay"}]}}"""
                .toByteArray(),
        )
        assertEquals(setOf(SWingExtensionManifest.OVERLAY_PERMISSION), manifest.permissionIds)
    }

    @Test
    fun rejectsUnknownTopLevelAndPermissionFields() {
        assertThrows(SWingExtensionManifest.Invalid::class.java) {
            SWingExtensionManifest.parse(
                """{"apiVersion":"1.0","permissions":{},"extra":1}""".toByteArray(),
            )
        }
        assertThrows(SWingExtensionManifest.Invalid::class.java) {
            SWingExtensionManifest.parse(
                """{"apiVersion":"1.0","permissions":{"optional":[{"id":"swingrdp.display.zoom","x":1}]}}""".toByteArray(),
            )
        }
    }

    @Test
    fun rejectsUnsupportedVersionsAndMissingPermissions() {
        assertThrows(SWingExtensionManifest.Invalid::class.java) {
            SWingExtensionManifest.parse("""{"apiVersion":"2.0","permissions":{}}""".toByteArray())
        }
        assertThrows(SWingExtensionManifest.Invalid::class.java) {
            SWingExtensionManifest.parse("""{"apiVersion":"1.0"}""".toByteArray())
        }
    }

    @Test
    fun rejectsUnknownAndDuplicatePermissions() {
        assertThrows(SWingExtensionManifest.Invalid::class.java) {
            SWingExtensionManifest.parse(
                """{"apiVersion":"1.0","permissions":{"optional":[{"id":"other.api"}]}}""".toByteArray(),
            )
        }
        assertThrows(SWingExtensionManifest.Invalid::class.java) {
            SWingExtensionManifest.parse(
                """{"apiVersion":"1.0","permissions":{"required":[{"id":"swingrdp.display.zoom"}],"optional":[{"id":"swingrdp.display.zoom"}]}}""".toByteArray(),
            )
        }
    }

    @Test
    fun rejectsTooManyPermissionsAndLongReasons() {
        val many = (1..17).joinToString(",") {
            """{"id":"swingrdp.display.zoom","reason":"$it"}"""
        }
        assertThrows(SWingExtensionManifest.Invalid::class.java) {
            SWingExtensionManifest.parse(
                """{"apiVersion":"1.0","permissions":{"optional":[$many]}}""".toByteArray(),
            )
        }
        assertThrows(SWingExtensionManifest.Invalid::class.java) {
            SWingExtensionManifest.parse(
                """{"apiVersion":"1.0","permissions":{"optional":[{"id":"swingrdp.display.zoom","reason":"${"x".repeat(281)}"}]}}""".toByteArray(),
            )
        }
    }

    @Test
    fun rejectsExplicitNullWhereTheSchemaRequiresAValue() {
        assertThrows(SWingExtensionManifest.Invalid::class.java) {
            SWingExtensionManifest.parse("""{"apiVersion":"1.0","permissions":null}""".toByteArray())
        }
        assertThrows(SWingExtensionManifest.Invalid::class.java) {
            SWingExtensionManifest.parse("""{"apiVersion":"1.0","permissions":{"required":null}}""".toByteArray())
        }
        assertThrows(SWingExtensionManifest.Invalid::class.java) {
            SWingExtensionManifest.parse(
                """{"apiVersion":"1.0","permissions":{"optional":[{"id":"swingrdp.display.zoom","reason":null}]}}""".toByteArray(),
            )
        }
    }

    @Test
    fun rejectsInvalidUtf8AndDuplicateJsonKeys() {
        assertThrows(SWingExtensionManifest.Invalid::class.java) {
            SWingExtensionManifest.parse(byteArrayOf(0xC3.toByte(), 0x28))
        }
        assertThrows(SWingExtensionManifest.Invalid::class.java) {
            SWingExtensionManifest.parse(
                """{"apiVersion":"1.0","apiVersion":"1.0","permissions":{}}""".toByteArray(),
            )
        }
    }

    @Test
    fun rejectsOversizedFiles() {
        val directory = Files.createTempDirectory("swing-ext").toFile()
        val file = java.io.File(directory, SWingExtensionManifest.RELATIVE_PATH)
        requireNotNull(file.parentFile).mkdirs()
        file.writeBytes(ByteArray(SWingExtensionManifest.MAX_BYTES + 1) { ' '.code.toByte() })
        assertThrows(SWingExtensionManifest.Invalid::class.java) {
            SWingExtensionManifest.read(directory)
        }
    }
}
