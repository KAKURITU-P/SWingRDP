/*
 * Certificate rejection policy, adapted from WingRDP CertificateRejection.kt
 * (KAKURITU-P/WingRDP at v1.5.0).
 * SPDX-License-Identifier: Apache-2.0
 */
package dev.swingrdp.integration

/**
 * Details of a server certificate that FreeRDP could not verify.
 *
 * The native callback fills this from the certificate itself, not from user
 * input. [canTrust] deliberately refuses to turn a pin into a blanket bypass:
 * an invalid validity period or a redirected/gateway connection can never be
 * approved by pinning the offered certificate. A name mismatch is reported as
 * a warning and needs an exact, independently verified fingerprint.
 */
internal data class CertificateRejection(
    val host: String,
    val port: Int,
    val fingerprint: String,
    val subject: String,
    val issuer: String,
    val notBefore: String,
    val notAfter: String,
    val flags: Int,
    val reasons: Int,
) {
    val normalizedFingerprint: String
        get() = CertificateTrust.normalizeFingerprint(fingerprint).orEmpty()

    val hostnameMismatch: Boolean get() = has(REASON_HOST_MISMATCH)
    val expired: Boolean get() = has(REASON_EXPIRED)
    val notYetValid: Boolean get() = has(REASON_NOT_YET_VALID)
    val changed: Boolean get() = has(REASON_CHANGED)
    val pinMismatch: Boolean get() = has(REASON_PIN_MISMATCH)
    val endpointMismatch: Boolean get() = has(REASON_ENDPOINT_MISMATCH)
    val redirected: Boolean get() = has(REASON_REDIRECT)
    val gateway: Boolean get() = has(REASON_GATEWAY)
    val legacy: Boolean get() = has(REASON_LEGACY)
    val unparsed: Boolean get() = has(REASON_UNPARSED)
    val timeInvalid: Boolean get() = has(REASON_TIME_INVALID)
    val unverifiedChain: Boolean get() = has(REASON_UNVERIFIED)

    /** A changed or replaced pin must stay visible outside collapsible details. */
    val requiresChangeWarning: Boolean get() = changed || pinMismatch

    /**
     * True when the failure may be overridden by an explicitly verified pin.
     *
     * A name mismatch is shown as a warning but is not a hard stop: IP
     * addresses, VPNs and aliases commonly reach a server whose certificate
     * names its Windows computer name. Expiry, unknown time, endpoint
     * mismatch, redirect, gateway, legacy security and unparsable
     * certificates remain hard stops.
     */
    val canTrust: Boolean
        get() = normalizedFingerprint.isNotEmpty() &&
            !expired && !notYetValid && !endpointMismatch &&
            !redirected && !gateway && !legacy && !unparsed && !timeInvalid

    /**
     * The user must type or paste the SHA-256 they verified independently.
     * Merely seeing the fingerprint in this dialog is not a confirmation.
     */
    fun canConfirm(enteredFingerprint: String): Boolean {
        val entered = CertificateTrust.normalizeFingerprint(enteredFingerprint)
            ?: return false
        return canTrust && normalizedFingerprint.isNotEmpty() &&
            entered == normalizedFingerprint
    }

    /**
     * Copying the displayed value is only a convenience after the user has
     * acknowledged the risk. It is not independent verification.
     */
    fun canCopyFingerprint(acknowledged: Boolean): Boolean =
        acknowledged && canTrust && normalizedFingerprint.isNotEmpty()

    fun changedFrom(previousFingerprint: String?): Boolean {
        val previous = previousFingerprint
            ?.let { CertificateTrust.normalizeFingerprint(it) }
            ?: return false
        return previous != normalizedFingerprint
    }

    fun endpoint(): String = formatEndpoint(host, port)

    /** True when the reviewed certificate belongs to this exact requested endpoint. */
    fun matchesEndpoint(host: String, port: Int): Boolean {
        val requested = CertificateTrust.normalizeHost(host)
        return requested.isNotEmpty() && port == this.port &&
            requested == CertificateTrust.normalizeHost(this.host)
    }

    private fun has(reason: Int): Boolean = reasons and reason != 0

    companion object {
        // Must match the CERT_REJECT_* bits in wingrdp.c.
        const val REASON_HOST_MISMATCH = 1 shl 0
        const val REASON_EXPIRED = 1 shl 1
        const val REASON_NOT_YET_VALID = 1 shl 2
        const val REASON_CHANGED = 1 shl 3
        const val REASON_PIN_MISMATCH = 1 shl 4
        const val REASON_ENDPOINT_MISMATCH = 1 shl 5
        const val REASON_REDIRECT = 1 shl 6
        const val REASON_GATEWAY = 1 shl 7
        const val REASON_LEGACY = 1 shl 8
        const val REASON_UNPARSED = 1 shl 9
        const val REASON_TIME_INVALID = 1 shl 10
        const val REASON_UNVERIFIED = 1 shl 11

        fun formatEndpoint(host: String, port: Int): String =
            if (':' in host && !host.startsWith("[")) "[$host]:$port" else "$host:$port"
    }
}
