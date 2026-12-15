// SPDX-License-Identifier: Apache-2.0
// Adapted from WingRDP CertificateRejectionTest.kt (KAKURITU-P/WingRDP at v1.5.0).
package dev.swingrdp.integration

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CertificateRejectionTest {
    private val pin = "a".repeat(64)
    private val otherPin = "b".repeat(64)

    private fun rejection(
        reasons: Int,
        fingerprint: String = pin,
        flags: Int = 0,
    ) = CertificateRejection(
        host = "server.example",
        port = 3389,
        fingerprint = fingerprint,
        subject = "CN=server.example",
        issuer = "CN=server.example",
        notBefore = "2025-01-01 00:00:00 UTC",
        notAfter = "2027-01-01 00:00:00 UTC",
        flags = flags,
        reasons = reasons,
    )

    @Test
    fun untrustedButWellFormedCertificateCanBeExplicitlyPinned() {
        val review = rejection(CertificateRejection.REASON_UNVERIFIED)
        assertTrue(review.unverifiedChain)
        assertTrue(review.canTrust)
    }

    @Test
    fun hostnameMismatchIsWarnedButCanBeConfirmedByExactFingerprint() {
        val review = rejection(CertificateRejection.REASON_HOST_MISMATCH)
        assertTrue(review.hostnameMismatch)
        assertTrue(review.canTrust)
        assertTrue(review.canConfirm(pin))
        assertTrue(review.canConfirm(pin.uppercase().chunked(2).joinToString(":")))
        assertFalse(review.canConfirm(otherPin))
        assertFalse(review.canConfirm(""))
    }

    @Test
    fun selfSignedAndNameMismatchCanBothBeConfirmed() {
        val review = rejection(
            CertificateRejection.REASON_UNVERIFIED or CertificateRejection.REASON_HOST_MISMATCH,
        )
        assertTrue(review.unverifiedChain)
        assertTrue(review.hostnameMismatch)
        assertTrue(review.canTrust)
        assertTrue(review.canConfirm(pin))
    }

    @Test
    fun expiredCertificateIsNeverBypassedByAPin() {
        val review = rejection(CertificateRejection.REASON_EXPIRED)
        assertTrue(review.expired)
        assertFalse(review.canTrust)
        assertFalse(review.canConfirm(pin))
    }

    @Test
    fun notYetValidCertificateIsNeverBypassedByAPin() {
        assertFalse(rejection(CertificateRejection.REASON_NOT_YET_VALID).canTrust)
    }

    @Test
    fun unknownValidityPeriodIsNeverBypassedByAPin() {
        assertFalse(rejection(CertificateRejection.REASON_TIME_INVALID).canTrust)
    }

    @Test
    fun redirectedGatewayAndLegacyConnectionsAreNotTrustable() {
        assertFalse(rejection(CertificateRejection.REASON_REDIRECT).canTrust)
        assertFalse(rejection(CertificateRejection.REASON_GATEWAY).canTrust)
        assertFalse(rejection(CertificateRejection.REASON_LEGACY).canTrust)
    }

    @Test
    fun endpointMismatchAndUnparsedCertificateAreNotTrustable() {
        assertFalse(rejection(CertificateRejection.REASON_ENDPOINT_MISMATCH).canTrust)
        assertFalse(rejection(CertificateRejection.REASON_UNPARSED).canTrust)
    }

    @Test
    fun invalidFingerprintIsNotTrustable() {
        assertFalse(rejection(CertificateRejection.REASON_UNVERIFIED, fingerprint = "").canTrust)
        assertFalse(rejection(CertificateRejection.REASON_UNVERIFIED, fingerprint = "xyz").canTrust)
    }

    @Test
    fun aChangedCertificateIsDetectedAgainstTheSavedPin() {
        val review = rejection(
            CertificateRejection.REASON_PIN_MISMATCH,
            fingerprint = otherPin,
        )
        assertTrue(review.pinMismatch)
        assertTrue(review.changedFrom(pin))
        assertFalse(review.changedFrom(otherPin))
        assertFalse(review.changedFrom(null))
        // A changed certificate still requires an explicit decision.
        assertTrue(review.canTrust)
        assertTrue(review.canConfirm(otherPin))
        assertFalse(review.canConfirm(pin))
    }

    @Test
    fun copyingTheDisplayedFingerprintRequiresRiskAcknowledgement() {
        val review = rejection(CertificateRejection.REASON_UNVERIFIED)
        assertFalse(review.canCopyFingerprint(false))
        assertTrue(review.canCopyFingerprint(true))
        assertFalse(rejection(CertificateRejection.REASON_EXPIRED).canCopyFingerprint(true))
        assertFalse(
            rejection(CertificateRejection.REASON_UNVERIFIED, fingerprint = "")
                .canCopyFingerprint(true),
        )
    }

    @Test
    fun changeWarningRemainsVisibleForChangedOrReplacedPins() {
        assertTrue(rejection(CertificateRejection.REASON_CHANGED).requiresChangeWarning)
        assertTrue(rejection(CertificateRejection.REASON_PIN_MISMATCH).requiresChangeWarning)
        assertFalse(rejection(CertificateRejection.REASON_UNVERIFIED).requiresChangeWarning)
    }

    @Test
    fun hardFailuresRejectEvenWithTheDisplayedFingerprint() {
        listOf(
            CertificateRejection.REASON_EXPIRED,
            CertificateRejection.REASON_NOT_YET_VALID,
            CertificateRejection.REASON_TIME_INVALID,
            CertificateRejection.REASON_ENDPOINT_MISMATCH,
            CertificateRejection.REASON_REDIRECT,
            CertificateRejection.REASON_GATEWAY,
            CertificateRejection.REASON_LEGACY,
            CertificateRejection.REASON_UNPARSED,
        ).forEach { reason ->
            val review = rejection(reason)
            assertFalse("reason $reason", review.canTrust)
            assertFalse("reason $reason", review.canConfirm(pin))
        }
    }

    @Test
    fun aHardFailureStillBlocksTrustWhenOtherReasonsArePresent() {
        val review = rejection(
            CertificateRejection.REASON_UNVERIFIED or CertificateRejection.REASON_EXPIRED,
        )
        assertTrue(review.unverifiedChain)
        assertTrue(review.expired)
        assertFalse(review.canTrust)
        assertFalse(review.canConfirm(pin))
    }

    @Test
    fun approvalEndpointMustMatchNormalizedHostAndPort() {
        val review = rejection(CertificateRejection.REASON_UNVERIFIED)
        assertTrue(review.matchesEndpoint("SERVER.example.", 3389))
        assertFalse(review.matchesEndpoint("server.example", 3390))
        assertFalse(review.matchesEndpoint("other.example", 3389))
        assertFalse(review.matchesEndpoint("", 3389))
        val ipv6 = review.copy(host = "::1")
        assertTrue(ipv6.matchesEndpoint("[::1]", 3389))
    }

    @Test
    fun endpointFormattingCoversIpv4HostnamesAndIpv6() {
        assertEquals("server.example:3389", CertificateRejection.formatEndpoint("server.example", 3389))
        assertEquals("192.168.10.20:3390", CertificateRejection.formatEndpoint("192.168.10.20", 3390))
        assertEquals("[::1]:3389", CertificateRejection.formatEndpoint("::1", 3389))
        assertEquals("[::1]:3389", CertificateRejection.formatEndpoint("[::1]", 3389))
    }
}
