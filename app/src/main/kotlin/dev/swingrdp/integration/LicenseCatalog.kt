// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

/**
 * One third-party component shown in the in-app license list.
 *
 * [licenseAsset] and [noticeAsset] name files bundled under `assets/licenses`.
 * Keeping the texts in the APK makes the required notices available offline.
 */
internal data class LicenseComponent(
    val name: String,
    val version: String,
    val license: String,
    val copyright: String = "",
    val url: String = "",
    val licenseAsset: String,
    val noticeAsset: String? = null,
)

/**
 * Components actually distributed in the Host APK. Versions come from the
 * Gradle release runtime classpath and the bundled native libraries.
 */
internal object LicenseCatalog {
    const val ASSET_DIR = "licenses"

    /** The only path the app reads license texts from (APK assets). */
    fun assetPath(name: String): String {
        require(
            name.isNotEmpty() && !name.contains('/') && !name.contains('\\') &&
                name != "." && name != "..",
        ) { "Invalid license asset name" }
        return "$ASSET_DIR/$name"
    }

    val thirdParty: List<LicenseComponent> = listOf(
        LicenseComponent(
            name = "WingRDP",
            version = "f2656aa (v1.4.2 reference)",
            license = "Apache License 2.0",
            copyright = "Copyright 2026 かくりつ（確率P）",
            url = "https://github.com/KAKURITU-P/WingRDP",
            licenseAsset = "Apache-2.0.txt",
            noticeAsset = "WingRDP-Input-NOTICE.txt",
        ),
        LicenseComponent(
            name = "W2IN Runtime",
            version = "0.1.0-beta.1 (snapshot 2b0fed6)",
            license = "Apache License 2.0",
            copyright = "Copyright 2026 W2IN contributors",
            url = "https://github.com/KAKURITU-P/W2In",
            licenseAsset = "W2IN-LICENSE.txt",
            noticeAsset = "W2IN-NOTICE.txt",
        ),
        LicenseComponent(
            name = "FreeRDP",
            version = "3.34.2",
            license = "Apache License 2.0",
            url = "https://github.com/FreeRDP/FreeRDP",
            licenseAsset = "FreeRDP-LICENSE.txt",
        ),
        LicenseComponent(
            name = "OpenSSL",
            version = "1.1.1w",
            license = "OpenSSL License and Original SSLeay License",
            copyright = "Copyright 1998-2019 The OpenSSL Project; " +
                "Copyright 1995-1998 Eric A. Young",
            url = "https://www.openssl.org/",
            licenseAsset = "OpenSSL-LICENSE.txt",
        ),
        LicenseComponent(
            name = "EdDSA-Java",
            version = "0.3.0",
            license = "CC0 1.0 Universal",
            copyright = "No copyright reserved (CC0 public-domain dedication)",
            url = "https://github.com/str4d/ed25519-java",
            licenseAsset = "EdDSA-CC0-LICENSE.txt",
        ),
        LicenseComponent(
            name = "AndroidX Window and transitive AndroidX libraries",
            version = "window 1.3.0 and transitive AndroidX libraries",
            license = "Apache License 2.0",
            copyright = "Copyright The Android Open Source Project",
            url = "https://developer.android.com/jetpack/androidx",
            licenseAsset = "Apache-2.0.txt",
            noticeAsset = "ANDROIDX-WINDOW-NOTICE.txt",
        ),
        LicenseComponent(
            name = "Kotlin standard library, kotlinx.coroutines and JetBrains annotations",
            version = "stdlib 2.0.21 · coroutines 1.7.3 · annotations 23.0.0",
            license = "Apache License 2.0",
            copyright = "Copyright JetBrains s.r.o. and Kotlin contributors",
            url = "https://github.com/JetBrains/kotlin",
            licenseAsset = "Apache-2.0.txt",
            noticeAsset = "Kotlin-NOTICE.txt",
        ),
    )
}
