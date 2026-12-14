// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.w2in

import dev.w2in.core.PackageUpdateKind
import dev.w2in.core.PackageUpdateMode
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class W2inPackageStoreTest {
    private class FakePreferences : PackagePreferences {
        val values = LinkedHashMap<String, String>()
        override fun getString(key: String): String? = values[key]
        override fun put(values: Map<String, String>, remove: Set<String>) {
            this.values.putAll(values)
            remove.forEach { this.values.remove(it) }
        }
    }

    private fun newStore(): Pair<W2inPackageStore, FakePreferences> {
        val root = Files.createTempDirectory("w2in-store").toFile()
        val preferences = FakePreferences()
        return W2inPackageStore(root, preferences) to preferences
    }

    private fun packageBytes(
        version: String = "1.0.0",
        id: String = "dev.test.input",
        permissions: List<Pair<String, Boolean>> = emptyList(),
    ): ByteArray {
        val manifest = JSONObject()
            .put("specVersion", "0.1")
            .put("id", id)
            .put("name", "Test Input")
            .put("version", version)
            .put("entry", "index.html")
            .put("protocol", JSONObject().put("min", 1).put("max", 1))
        if (permissions.isNotEmpty()) {
            val required = JSONArray()
            val optional = JSONArray()
            for ((wire, isRequired) in permissions) {
                val item = JSONObject().put("id", wire)
                if (isRequired) required.put(item) else optional.put(item)
            }
            manifest.put("permissions", JSONObject().put("required", required).put("optional", optional))
        }
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            fun entry(name: String, text: String) {
                // Fixed timestamp so equal content is also equal bytes.
                zip.putNextEntry(ZipEntry(name).apply { time = 315532800000L })
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            entry("manifest.json", manifest.toString())
            entry("index.html", "<!doctype html><meta charset=utf-8><title>test</title>")
        }
        return output.toByteArray()
    }

    @Test
    fun installStagesWithoutSwitchingThenCommits() {
        val (store, _) = newStore()
        val prepared = store.prepare(packageBytes())
        assertEquals(PackageUpdateMode.INSTALL, prepared.assessment.mode)
        assertEquals(PackageUpdateKind.NEW_INSTALL, prepared.assessment.versionKind)
        assertNull(store.active())

        val installed = store.commit(prepared)
        assertEquals(installed.directory.absolutePath, store.active()?.directory?.absolutePath)
        assertEquals(1, store.list().size)
        assertTrue(store.isCurrent(installed))
    }

    @Test
    fun sameContentIsNotInstalledTwice() {
        val (store, _) = newStore()
        val first = store.commit(store.prepare(packageBytes()))
        val second = store.commit(store.prepare(packageBytes()))
        assertEquals(first.directory.absolutePath, second.directory.absolutePath)
        assertEquals(1, store.listAll().size)
    }

    @Test
    fun upgradeKeepsTrustIdentityAndRetainsTheOldVersion() {
        val (store, _) = newStore()
        val first = store.commit(store.prepare(packageBytes(version = "1.0.0")))
        val prepared = store.prepare(packageBytes(version = "1.1.0"))

        assertEquals(PackageUpdateMode.UPDATE, prepared.assessment.mode)
        assertEquals(PackageUpdateKind.UPGRADE, prepared.assessment.versionKind)
        assertTrue(prepared.assessment.keepsInstallId)
        assertTrue(prepared.assessment.keepsStorageNamespace)
        assertEquals(first.installId, prepared.next.installId)

        val second = store.commit(prepared)
        assertEquals(2, store.listAll().size)
        assertEquals(2, store.versionsOf(second).size)
        assertTrue(store.isCurrent(second))
        assertFalse(store.isCurrent(first))
    }

    @Test
    fun downgradeIsClassifiedAndRequiresAnExplicitRollback() {
        val (store, _) = newStore()
        store.commit(store.prepare(packageBytes(version = "1.1.0")))
        val prepared = store.prepare(packageBytes(version = "1.0.0"))

        assertEquals(PackageUpdateMode.DOWNGRADE, prepared.assessment.mode)
        assertEquals(PackageUpdateKind.DOWNGRADE, prepared.assessment.versionKind)
    }

    @Test
    fun permissionDiffIsReported() {
        val (store, _) = newStore()
        store.commit(
            store.prepare(packageBytes(permissions = listOf("input.keyboard" to true))),
        )
        val prepared = store.prepare(
            packageBytes(
                version = "1.0.1",
                permissions = listOf("input.keyboard" to true, "input.text" to false),
            ),
        )
        assertEquals(setOf("input.text"), prepared.assessment.addedPermissions)
        assertTrue(prepared.assessment.permissionChanges.any { it.wire == "input.text" })
    }

    @Test
    fun recoveryDiscardsUnapprovedStaging() {
        val (store, _) = newStore()
        val prepared = store.prepare(packageBytes())
        assertTrue(prepared.stagingDirectory.isDirectory)

        store.recover()

        assertFalse(prepared.stagingDirectory.exists())
        assertNull(store.active())
    }

    @Test
    fun uninstallRemovesEveryVersionOfTheTrustIdentity() {
        val (store, _) = newStore()
        store.commit(store.prepare(packageBytes(version = "1.0.0")))
        store.commit(store.prepare(packageBytes(version = "1.1.0")))
        val current = requireNotNull(store.active())

        assertEquals(2, store.uninstall(current))

        assertNull(store.active())
        assertTrue(store.listAll().isEmpty())
    }

    @Test
    fun rollbackIsExplicitAndDeletionDoesNotPromoteARetainedVersion() {
        val (store, _) = newStore()
        val first = store.commit(store.prepare(packageBytes(version = "1.0.0")))
        val second = store.commit(store.prepare(packageBytes(version = "1.1.0")))

        store.rollback(first)
        assertTrue(store.isCurrent(first))
        assertFalse(store.isCurrent(second))

        store.deleteVersion(second)
        assertTrue(store.isCurrent(first))
        assertEquals(1, store.list().size)
    }

    @Test
    fun currentVersionCannotBeDeletedAsARetainedVersion() {
        val (store, _) = newStore()
        val installed = store.commit(store.prepare(packageBytes()))
        assertThrows(IllegalArgumentException::class.java) { store.deleteVersion(installed) }
    }
}
