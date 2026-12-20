# Android 10 compatibility

## Result

`minSdk` is 29 (Android 10). `targetSdk` remains 34. `compileSdk` remains 35.
The application ID, signing key and ARM64-only ABI are unchanged.

## Dependency and native check

| Component | Minimum relevant to this change | Result |
| --- | --- | --- |
| AndroidX Window 1.3.0 | minSdk 21 | compatible |
| AndroidX Core 1.8.0 | minSdk 21; now a direct dependency | compatible |
| Kotlin standard library 2.0.21 | Android 21+ | compatible |
| W2IN Runtime Core | JVM library | compatible |
| FreeRDP / WinPR / OpenSSL native set | built for Android API 28, arm64-v8a | compatible with minSdk 29 |
| APK signing | existing v3-capable lineage; same certificate | unchanged |

The old "Android 13" requirement came from the earlier APK Runtime and WSA validation baseline. The current single-APK W2IN architecture no longer requires it.

## App changes

- Window insets, Immersive Mode and IME hiding use AndroidX `WindowInsetsCompat` / `WindowInsetsControllerCompat` instead of API 30-only framework calls.
- Settings screen insets use the same AndroidX compat path.
- The W2IN viewport IME inset uses `WindowInsetsCompat.Type.ime()`.
- Haptics use `Vibrator` below API 31 and `VibratorManager` above it; the usage-aware `VibrationAttributes` path is used only on API 33+.
- The API 31-only foreground-service exception type is no longer referenced directly; a general runtime failure is handled.
- `POST_NOTIFICATIONS` is requested only on API 33+.
- The API 34 `SurfaceView.setSurfaceLifecycle` call remains guarded.

No new Android API is used without a compat path or version guard.

## Preserved behavior

- Jetpack WindowManager hinge detection and the logical two-pane layout
- W2IN Runtime, package verification, approvals and the extension API
- Certificate verification and endpoint trust
- Legacy TCP, built-in Trackpad, RDP session/Surface/Input lifetime separation
- Existing application data and approval formats

## Verification

Completed by the development team:

- Host JVM tests
- W2IN Core tests
- Lint with minSdk 29 (0 errors)
- Debug build
- Signed Release build

Confirmed by the representative:

- Basic operation on an Android 17 device

This is not a full regression matrix. It does not confirm every feature on
Android 17.

Not completed:

- Installation and launch on Android 10, 11, 12 or 12L
- RDP connection, drawing, input, Trackpad, W2IN VN/FX, certificate, IME,
  Back, fullscreen, rotation, split ratio and hinge on Android 10-12L
- Full regression on Android 13+ (only the representative's Android 17
  operation check exists)
- Physical dual-screen devices such as Surface Duo
- In-place update from the existing v1.3.1 install

The Android 10 target is build/static verified. Runtime behavior on Android
10-12L remains unverified.
