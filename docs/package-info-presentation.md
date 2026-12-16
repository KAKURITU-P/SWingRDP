# Package information presentation port

## Source and attribution

Ported from **KAKURITU-P/W2In (W2IN Box) v1.1.1**, reference commit
`463cf5f789f6fcef5eb07afc791a5caad275e915`.

| Upstream file | SWingRDP file |
| --- | --- |
| `app/src/main/java/dev/w2in/reference/PackagePresentation.kt` | `app/src/main/kotlin/dev/swingrdp/integration/PackagePresentation.kt` |
| `app/src/main/java/dev/w2in/reference/PackagePresentationStrings.kt` | `app/src/main/kotlin/dev/swingrdp/integration/PackagePresentationStrings.kt` |
| `app/src/test/java/dev/w2in/reference/PackagePresentationTest.kt` | `app/src/test-jvm/dev/swingrdp/integration/PackagePresentationTest.kt` |
| `docs/35-package-info-presentation.md` | this document (port record) |

The upstream files are Apache-2.0. Their headers retain the upstream
attribution. W2IN's LICENSE and NOTICE remain in the APK's license assets.

## What was reused

`PackagePresentation` is the shared, Android-independent model for:

- signature state (`UNSIGNED`, `INVALID`, `REMOVED`, `FIRST_KEY`,
  `MATCHING_KEY`, `CHANGED_KEY`);
- signing-key trust text;
- risk warning selection from requested permissions;
- current/retained version status;
- developer-claim rows (description, publisher, developer);
- runtime-verified rows (package/manifest SHA-256, source, integrity,
  signature, key trust, signer fingerprint).

`PermissionText` provides Japanese and English permission labels and
descriptions from `W2inPermission`.

`PackagePresentationStrings` provides the Japanese and English text keys. The
Host selects `ja` or `en` from the effective Android locale, so the existing
SWingRDP language setting is respected.

## SWingRDP adaptation

`PackageInfo.kt` adapts `W2inPackageStore.Installed` and
`W2inPackageStore.Prepared` to the upstream model. It does not re-check
signatures, permissions or trust; it displays facts already produced by the
W2IN runtime, the package store and `W2inApprovals`.

`InputManagerActivity` uses one `packageInfoContent(model)` renderer for:

- the installed-Input detail screen;
- the import confirmation dialog.

The surrounding SWingRDP management actions (versions, rollback, saved data,
delete, permission change) remain in their existing structure.

## Differences from W2IN Box

- The UI uses SWingRDP's existing square rows, colors and section headings,
  not W2IN Box's Android layout.
- The management screen never runs a package, so active-session transport and
  viewport rows are not shown. Current/retained version state and saved-data
  status remain.
- Permission approval stays an explicit SWingRDP action; installing a package
  does not grant permissions.
- No W2IN standard, SDK, package format, signature verification, permission
  model or trust decision was changed.

## Regression coverage

JVM tests:

- `PackagePresentationTest`: signature states, trust text, risk selection,
  claim fallbacks, verified-row fallbacks, version status, localized
  permission text and every row key in both languages.
- `PackageInfoTest`: signed/verified, unsigned, invalid signature, changed
  signer during import, optional claim presence/absence, permission approval,
  retained version state, long version/publisher values, and the 418 Teapot
  sample when it is available locally.

The 418 Teapot sample (`418-Teapot-1912.8.16.w2in`) is read only from the local
W2IN Family assets when present. The test is skipped when the file is absent.

## Unverified

- Actual detail and import dialogs on an Android device (layout, scrolling,
  long values, light/dark, Japanese/English).
- Switching a retained version and re-reading every row on a device.
- Permission approval/revocation through the dialog on a device.
- Visual confirmation with the 418 Teapot sample.

The model and package parsing are tested on the JVM; the Android UI is not.
