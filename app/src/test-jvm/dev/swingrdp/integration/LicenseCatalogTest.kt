// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Keeps the in-app OSS list complete and its offline asset references well formed. */
class LicenseCatalogTest {
    @Test
    fun everyEntryHasRequiredMetadata() {
        LicenseCatalog.thirdParty.forEach { entry ->
            assertTrue(entry.name.isNotBlank())
            assertTrue(entry.version.isNotBlank())
            assertTrue(entry.license.isNotBlank())
            assertTrue(entry.licenseAsset.isNotBlank())
            entry.noticeAsset?.let { assertTrue(it.isNotBlank()) }
        }
    }

    @Test
    fun componentNamesAreUnique() {
        val names = LicenseCatalog.thirdParty.map { it.name }
        assertEquals(names.size, names.toSet().size)
    }

    @Test
    fun distributedComponentsAreAllListed() {
        val names = LicenseCatalog.thirdParty.map { it.name }
        listOf(
            "WingRDP",
            "W2IN Runtime",
            "FreeRDP",
            "OpenSSL",
            "EdDSA-Java",
            "AndroidX Window and transitive AndroidX libraries",
            "Kotlin standard library, kotlinx.coroutines and JetBrains annotations",
        ).forEach { assertTrue("missing $it", it in names) }
    }

    @Test
    fun apacheComponentsShareTheBundledApacheText() {
        LicenseCatalog.thirdParty
            .filter {
                it.license == "Apache License 2.0" &&
                    it.name !in setOf("W2IN Runtime", "FreeRDP")
            }
            .forEach { assertEquals("Apache-2.0.txt", it.licenseAsset) }
    }
}
