// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.w2in.extensions

import dev.w2in.core.PackageReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Paths

class OverlaySampleTest {
    private fun repoRoot(): File {
        var directory = Paths.get(System.getProperty("user.dir")).toAbsolutePath()
        while (true) {
            if (directory.resolve("third-party/w2in").toFile().isDirectory) return directory.toFile()
            directory = directory.parent ?: error("repository root not found")
        }
    }

    @Test
    fun theInternalOverlaySampleIsValidAndDeclaresThePermission() {
        val file = File(repoRoot(), "build/test-inputs/overlay-sample.w2in")
        assumeTrue("overlay sample not built", file.isFile)
        val loaded = PackageReader.read(file)
        assertEquals("dev.swingrdp.sample.overlay", loaded.manifest.id)
        assertNotNull(loaded.manifest.integrity)
        val declarationBytes = loaded.files[SWingExtensionManifest.RELATIVE_PATH]
        assertNotNull("declaration missing from package files", declarationBytes)
        val declaration = SWingExtensionManifest.parse(declarationBytes!!)
        assertTrue(SWingExtensionManifest.OVERLAY_PERMISSION in declaration.permissionIds)
        assertTrue(SWingExtensionManifest.ZOOM_PERMISSION in declaration.permissionIds)
    }
}
