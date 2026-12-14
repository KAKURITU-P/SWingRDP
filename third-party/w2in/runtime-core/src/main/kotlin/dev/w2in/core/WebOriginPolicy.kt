package dev.w2in.core

import java.nio.charset.StandardCharsets

/**
 * Origin and path policy for package content served to a WebView.
 *
 * This is deliberately free of Android types so the allow/deny decisions can
 * be tested on the JVM. The WebView still has to enforce the same decisions.
 */
object WebOriginPolicy {
    const val BASE_HOST = "w2in.local"
    const val SDK_PATH = "/__w2in/sdk.js"

    private val RESERVED_ROOT_FILES = setOf(
        "manifest.json",
        "signature.json",
        "package.sha256",
        "source.txt",
    )

    /**
     * Origin subject: package id plus signer public-key fingerprint.
     * An unsigned package uses its install id, so separate unsigned installs
     * and signed packages of the same id never share origin storage.
     */
    fun storageSubject(
        packageId: String,
        signerFingerprint: String?,
        installId: String? = null,
    ): String = packageId + "\n" + if (signerFingerprint != null) {
        "key:" + signerFingerprint.lowercase()
    } else {
        "unsigned:" + (installId ?: "legacy")
    }

    /** A stable DNS label for one package identity. The id is not used verbatim. */
    fun packageHost(
        packageId: String,
        signerFingerprint: String?,
        installId: String? = null,
    ): String =
        "p-" + sha256Hex(
            storageSubject(packageId, signerFingerprint, installId)
                .toByteArray(StandardCharsets.UTF_8),
        ).take(16) + "." + BASE_HOST

    fun origin(
        packageId: String,
        signerFingerprint: String?,
        installId: String? = null,
    ): String = "https://" + packageHost(packageId, signerFingerprint, installId)

    fun isAllowedRequest(
        packageId: String,
        signerFingerprint: String?,
        installId: String?,
        scheme: String?,
        host: String?,
    ): Boolean =
        scheme == "https" && host == packageHost(packageId, signerFingerprint, installId)

    /** Origin used by pre-fingerprint Beta builds, kept only for migration decisions. */
    fun legacyPackageHost(packageId: String): String =
        "p-" + sha256Hex(packageId.toByteArray(StandardCharsets.UTF_8)).take(16) + "." + BASE_HOST

    /** Runtime metadata, signature metadata, and the SDK namespace are never package content. */
    fun isReservedPath(relative: String): Boolean {
        if (relative.startsWith(".w2in/") ||
            relative.startsWith("META-INF/") ||
            relative.startsWith("__w2in/")
        ) {
            return true
        }
        return relative in RESERVED_ROOT_FILES
    }
}
