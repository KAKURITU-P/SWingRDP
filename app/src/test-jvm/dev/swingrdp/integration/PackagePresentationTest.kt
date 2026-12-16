// SPDX-License-Identifier: Apache-2.0
// Ported from KAKURITU-P/W2In v1.1.1 (app/src/test/java/dev/w2in/reference/PackagePresentationTest.kt at 463cf5f789f6fcef5eb07afc791a5caad275e915).
// Copyright W2IN contributors.
package dev.swingrdp.integration

import dev.w2in.core.W2inPermission
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PackagePresentationTest {

    private fun facts(
        signaturePresent: Boolean = true,
        signatureVerified: Boolean = true,
        signer: String? = "a".repeat(64),
        pinned: String? = null,
        wasPresent: Boolean = false,
    ) = VerifiedFacts(
        packageSha256 = "0".repeat(64),
        manifestSha256 = "1".repeat(64),
        source = "content://example",
        integrityDeclared = true,
        integrityFileCount = 2,
        signaturePresent = signaturePresent,
        signatureVerified = signatureVerified,
        signerFingerprint = signer,
        pinnedFingerprint = pinned,
        signatureWasPresentBefore = wasPresent,
    )

    @Test
    fun signatureStates() {
        assertEquals(
            SignatureState.UNSIGNED,
            PackagePresentation.signatureState(facts(signaturePresent = false)),
        )
        assertEquals(
            SignatureState.REMOVED,
            PackagePresentation.signatureState(facts(signaturePresent = false, wasPresent = true)),
        )
        assertEquals(
            SignatureState.INVALID,
            PackagePresentation.signatureState(facts(signatureVerified = false)),
        )
        assertEquals(
            SignatureState.FIRST_KEY,
            PackagePresentation.signatureState(facts(pinned = null)),
        )
        assertEquals(
            SignatureState.MATCHING_KEY,
            PackagePresentation.signatureState(facts(pinned = "a".repeat(64))),
        )
        assertEquals(
            SignatureState.CHANGED_KEY,
            PackagePresentation.signatureState(facts(pinned = "b".repeat(64))),
        )
    }

    @Test
    fun signatureAndTrustKeys() {
        assertEquals("sig_unsigned", PackagePresentation.signatureKey(SignatureState.UNSIGNED))
        assertEquals("sig_removed", PackagePresentation.signatureKey(SignatureState.REMOVED))
        assertEquals("trust_changed_key", PackagePresentation.trustKey(SignatureState.CHANGED_KEY))
        assertEquals("trust_pinned_key", PackagePresentation.trustKey(SignatureState.MATCHING_KEY))
        assertEquals("trust_unsigned", PackagePresentation.trustKey(SignatureState.UNSIGNED))
    }

    @Test
    fun riskWarningUsesOnlyRemoteControlPermissions() {
        assertEquals("risk_input", PackagePresentation.riskWarningKey(listOf("input.keyboard")))
        assertEquals("risk_input", PackagePresentation.riskWarningKey(listOf("input.text")))
        assertEquals(
            "risk_no_input",
            PackagePresentation.riskWarningKey(listOf("storage.private", "display.info")),
        )
        assertEquals("risk_no_input", PackagePresentation.riskWarningKey(emptyList()))
    }

    @Test
    fun claimsUseFallbacksWithoutLosingPresentValues() {
        val missing = PackagePresentation.claimsRows(
            DeveloperClaims(null, null, null, null, null, null),
        )
        assertEquals(
            listOf("description_missing", "publisher_missing", "developer_missing"),
            missing.map { it.valueKey },
        )
        val present = PackagePresentation.claimsRows(
            DeveloperClaims("description", "com.example", "Example", "Dev", "dev@example.invalid", "https://example.invalid"),
        )
        assertEquals("description", present[0].value)
        assertEquals("Example (com.example)", present[1].value)
        assertEquals(
            "Dev · dev@example.invalid · https://example.invalid",
            present[2].value,
        )
    }

    @Test
    fun verifiedRowsFallBackForMissingSourceAndIntegrity() {
        val rows = PackagePresentation.verifiedRows(
            facts().copy(source = null, integrityDeclared = false, integrityFileCount = 0),
        )
        assertTrue(rows.any { it.valueKey == "source_missing" })
        assertTrue(rows.any { it.valueKey == "integrity_missing" })
        assertTrue(rows.any { it.valueKey == "sig_first_key" })
        assertTrue(rows.any { it.labelKey == "info_signer_fp" })
    }

    @Test
    fun versionStatuses() {
        assertEquals("version_current_active", PackagePresentation.versionKey(true, true))
        assertEquals("version_current", PackagePresentation.versionKey(true, false))
        assertEquals("version_active", PackagePresentation.versionKey(false, true))
        assertEquals("version_retained", PackagePresentation.versionKey(false, false))
    }

    @Test
    fun permissionTextIsLocalizedAndNeverFallsBackToTheWireId() {
        for (permission in W2inPermission.all) {
            assertNotEquals(permission.wire, PermissionText.label(permission, "en"))
            assertNotEquals(permission.wire, PermissionText.label(permission, "ja"))
            assertTrue(PermissionText.description(permission, "en").isNotBlank())
            assertTrue(PermissionText.description(permission, "ja").isNotBlank())
        }
    }

    @Test
    fun everyRowKeyExistsInBothLanguages() {
        val rows = PackagePresentation.claimsRows(
            DeveloperClaims(null, null, null, null, null, null),
        ) + PackagePresentation.verifiedRows(facts())
        for (row in rows) {
            for (language in listOf("ja", "en")) {
                assertNotNull(
                    "${row.labelKey} ($language)",
                    PackagePresentationStrings.get(row.labelKey, language),
                )
                row.valueKey?.let {
                    assertNotNull("$it ($language)", PackagePresentationStrings.get(it, language))
                }
            }
        }
    }
}
