// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * Verifies the license manifest shared by the APK build and the in-app reader.
 * The final signed APK is additionally checked by release-tools/Build-Apk.ps1.
 */
class LicenseAssetsTest {
    private fun repoRoot(): Path {
        var directory = Paths.get(System.getProperty("user.dir")).toAbsolutePath()
        while (true) {
            if (Files.isRegularFile(directory.resolve("third-party/license-assets.txt"))) {
                return directory
            }
            directory = directory.parent ?: throw AssertionError(
                "Cannot find the repository root from ${System.getProperty("user.dir")}",
            )
        }
    }

    private fun manifest(): Map<String, Path> {
        val root = repoRoot()
        val source = root.resolve("third-party/license-assets.txt")
        val entries = linkedMapOf<String, Path>()
        Files.readAllLines(source, StandardCharsets.UTF_8).forEachIndexed { index, line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) return@forEachIndexed
            val parts = trimmed.split('\t', limit = 2)
            assertEquals("manifest line ${index + 1}", 2, parts.size)
            val asset = parts[0].trim()
            val path = parts[1].trim()
            assertTrue("manifest line ${index + 1}", asset.isNotEmpty() && path.isNotEmpty())
            assertFalse("duplicate $asset", entries.containsKey(asset))
            entries[asset] = root.resolve(path)
        }
        return entries
    }

    @Test
    fun everyManifestSourceExistsAndIsNotEmpty() {
        val entries = manifest()
        assertTrue(entries.isNotEmpty())
        entries.forEach { (asset, path) ->
            assertTrue("$asset: $path", Files.isRegularFile(path))
            assertTrue("$asset is empty", Files.size(path) > 0)
        }
    }

    @Test
    fun everyCatalogReferenceIsInTheManifest() {
        val entries = manifest()
        LicenseCatalog.thirdParty.forEach { component ->
            assertNotNull("$component license", entries[component.licenseAsset])
            component.noticeAsset?.let { assertNotNull("$component notice", entries[it]) }
        }
        // The app's own license is displayed separately from the third-party list.
        assertTrue(entries.containsKey("SWingRDP-LICENSE"))
    }

    @Test
    fun theAppOwnLicenseIsTheRepositoryLicense() {
        val root = repoRoot()
        val entries = manifest()
        val appLicense = entries["SWingRDP-LICENSE"]
        assertEquals(root.resolve("LICENSE"), appLicense)
        assertNotNull(appLicense)
        assertTrue(
            String(Files.readAllBytes(appLicense!!), StandardCharsets.UTF_8)
                .contains("Apache License"),
        )
    }

    @Test
    fun assetPathMatchesTheApkLayout() {
        assertEquals("licenses/Apache-2.0.txt", LicenseCatalog.assetPath("Apache-2.0.txt"))
        assertEquals("licenses/W2IN-NOTICE.txt", LicenseCatalog.assetPath("W2IN-NOTICE.txt"))
        assertThrows(IllegalArgumentException::class.java) { LicenseCatalog.assetPath("") }
        assertThrows(IllegalArgumentException::class.java) { LicenseCatalog.assetPath("../x") }
        assertThrows(IllegalArgumentException::class.java) { LicenseCatalog.assetPath("a/b") }
        assertThrows(IllegalArgumentException::class.java) { LicenseCatalog.assetPath("a\\b") }
    }

    @Test
    fun manifestAssetNamesAreFlatFileNames() {
        manifest().keys.forEach { name ->
            assertFalse(name, name.contains('/'))
            assertFalse(name, name.contains('\\'))
            assertFalse(name, name == "." || name == "..")
        }
    }

    @Test
    fun licenseTextsContainTheirExpectedMarkers() {
        val entries = manifest()
        fun text(asset: String): String {
            val path = entries[asset]
            assertNotNull("$asset missing", path)
            return String(Files.readAllBytes(path!!), StandardCharsets.UTF_8)
        }
        assertTrue(text("Apache-2.0.txt").contains("Apache License"))
        assertTrue(text("SWingRDP-LICENSE").contains("Apache License"))
        assertTrue(text("WingRDP-Input-NOTICE.txt").contains("WingRDP"))
        assertTrue(text("W2IN-LICENSE.txt").contains("Apache License"))
        assertTrue(text("W2IN-NOTICE.txt").contains("W2IN"))
        assertTrue(text("FreeRDP-LICENSE.txt").contains("Apache License"))
        assertTrue(text("OpenSSL-LICENSE.txt").contains("OpenSSL License"))
        assertTrue(text("OpenSSL-LICENSE.txt").contains("Original SSLeay License"))
        assertTrue(text("EdDSA-CC0-LICENSE.txt").contains("CC0 1.0 Universal"))
        assertTrue(text("ANDROIDX-WINDOW-NOTICE.txt").contains("AndroidX"))
        assertTrue(text("Kotlin-NOTICE.txt").contains("Apache License"))
    }
}
