# Licensing and attribution

This document records the dependency audit behind the in-app application
information and OSS license viewer. It is an engineering record, not legal
advice.

## Project license

SWingRDP is licensed under the Apache License 2.0 (`LICENSE`). The copyright
line in the license appendix is `Copyright 2026 かくりつ（確率P）`.

## What the distributed Host APK actually contains

Audited from the release APK contents, the Gradle
`releaseRuntimeClasspath`, and the bundled native libraries:

| Component | Version | License | Attribution |
| --- | --- | --- | --- |
| SWingRDP | 1.0.0 (21) | Apache-2.0 | Copyright 2026 かくりつ（確率P） |
| WingRDP reused code | `f2656aa` (v1.4.2) | Apache-2.0 | Copyright 2026 かくりつ（確率P） |
| W2IN Runtime Core snapshot | 0.1.0-beta.1, `2b0fed6` | Apache-2.0 | Copyright 2026 W2IN contributors |
| FreeRDP | 3.34.2 | Apache-2.0 | Upstream project |
| OpenSSL | 1.1.1w | OpenSSL License + Original SSLeay License | The OpenSSL Project; Eric A. Young |
| EdDSA-Java | 0.3.0 | CC0 1.0 Universal | No copyright reserved |
| AndroidX Window + transitive AndroidX | window 1.3.0 | Apache-2.0 | The Android Open Source Project |
| Kotlin stdlib / coroutines / annotations | 2.0.21 / 1.7.3 / 23.0.0 | Apache-2.0 | JetBrains s.r.o. and contributors |
| Launcher icon artwork | 1.0.0 | Project asset | Original SWingRDP artwork |

The AndroidX transitive versions are recorded in
`third-party/ANDROIDX-WINDOW-NOTICE.txt`. `net.i2p.crypto:eddsa:0.3.0` is a
runtime dependency of W2IN Core and is therefore shipped; its POM declares
CC0 1.0.

Native libraries in the APK: `libfreerdp-client3.so`, `libfreerdp3.so`,
`libwinpr3.so` and `libwingrdp.so`. OpenSSL is linked into that native set and
has no separate APK entry.

## Not distributed

`junit:junit:4.13.2` and `org.json:json:20240303` are test-only dependencies of
the Host build and are absent from the release APK. They are called out as
build-only in the app.

The archived NEXTVM Input Runtime is not part of the product. Its historical
license files remain under `app/src/main/assets/` in the repository, but that
directory is not a packaged asset source for the Host APK. The release APK
contains no NEXTVM classes or assets.

## W2IN Input packages installed by users

W2IN Input packages are independent distributions. SWingRDP must not present
them as part of its own licensed work, and the app does not relicense them.

The W2IN manifest at the pinned snapshot exposes `publisher` and `developer`
information, but no license field. SWingRDP therefore does not invent a
package license. The app explains that package terms come from the package's
own distribution. Extending the W2IN manifest would be a separate change in
the W2IN repositories; it was not made here.

## In-app viewer

`AppInfoActivity` is opened from Settings. It shows:

- app name, version and version code, developer, project URL;
- the SWingRDP license and each third-party component;
- version, license, copyright (where known), upstream URL, full license text
  and the component NOTICE;
- the W2IN package boundary and the build-only note.

All texts are read from `assets/licenses` through
`LicenseCatalog.assetPath(name)`, which is the single definition of the
`licenses/` prefix; no network access is needed. The same license text is
shared between Apache-2.0 components, while each component keeps its own
copyright/NOTICE entry. Japanese and English UI strings are in
`values/ux_strings.xml` and `values-ja/ux_strings.xml`.

## License asset manifest and verification

`third-party/license-assets.txt` is the single list of shipped license files:

```text
<asset name in assets/licenses/>    <source path in the repository>
```

It includes the app's own `LICENSE` as `SWingRDP-LICENSE` and every component
notice. `release-tools/Build-Apk.ps1` copies exactly this list and, after
signing, opens the final APK and checks for every entry:

- the `assets/licenses/<name>` path exists;
- the entry is not empty;
- its SHA-256 matches the source file.

`LicenseAssetsTest` verifies the same manifest from the JVM side: every
catalog reference is listed, the app license maps to the repository `LICENSE`,
sources exist and are non-empty, asset names are flat file names, and known
license markers are present. This is a source/manifest test; the APK ZIP check
is performed by the build script. Android AssetManager and the rendered dialog
still require device verification.

## Repository documents changed

- `third-party/THIRD_PARTY_NOTICES.txt`: corrected to the components actually
  shipped by SWingRDP.
- `third-party/Kotlin-NOTICE.txt`: corrected from Kotlin 1.9.23 to the
  resolved 2.0.21, and coroutines/annotations versions made explicit.
- `third-party/ANDROIDX-WINDOW-NOTICE.txt`: keeps the verified AndroidX
  versions, moves Kotlin to its own notice, points to `Apache-2.0.txt`.
- `third-party/WingRDP-Input-NOTICE.txt`: adds the Display UI and FreeRDP JNI
  reuse that actually exists in SWingRDP.
- Added `third-party/Apache-2.0.txt` (canonical Apache text) and
  `third-party/EdDSA-CC0-LICENSE.txt` (CC0 text).
- `release-tools/Build-Apk.ps1`: packages the new texts, stops shipping
  `WingRDP-THIRD_PARTY_NOTICES.md` (it describes WingRDP Display's dependency
  set, not SWingRDP's), and verifies every asset required by the in-app catalog.

No existing license grant was changed. The notice corrections align statements
with the versions actually resolved by the build.

## Open questions and limits

- The prebuilt FreeRDP/OpenSSL native set was not rebuilt here. Its complete
  transitive native dependency list was not independently audited; the
  documented FreeRDP and OpenSSL notices were retained.
- Two W2IN-adapted files (`W2inWebRuntime.kt`, `W2inPackageStorage.kt`) cite
  `de9ecd26` in their provenance headers while the vendored Core snapshot is
  `2b0fed6`. The license and copyright holder are the same. The headers were
  not changed without evidence of which upstream revision each adaptation used.
- `WingRDP-THIRD_PARTY_NOTICES.md` remains in the repository as an upstream
  reference but is no longer packaged in the APK.
- Real-device visual checks of the license viewer and the quality presets are
  unverified; see `quality-settings.md`.
