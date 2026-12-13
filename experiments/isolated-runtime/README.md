# Single-APK isolated Runtime experiment

This test-only APK uses package `dev.swingrdp.isolationprobe`. The trusted Activity and non-exported `isolatedProcess` service are installed from one APK. There is no embedded Runtime APK or installer step. The production Host and Input Runtime remain the dual-APK implementation at `601dcac` on `main`.

## Experiment 1 — UID, Binder, and code loading

The Activity creates one synthetic private file and confirms it can open it before binding a fresh isolated service instance. The service takes one message from the Host's transport UID. It receives read-only descriptors for a fixed DEX payload and an optional compatibility fixture DEX. The Activity checks the kernel-provided reply UID against its own UID and the worker's reported UID. The service tries opening the synthetic file for reading and writing without receiving a descriptor to that file. `ENOENT` means the path is not visible to the worker, rather than that the Host file has vanished. IPv4 socket creation is tested locally without a destination or network request.

On Android 16 / API 36 (A142), one installed probe APK produced the following on 2026-12-13:

```text
PASS: isolated Binder, DEX execution, and canary isolation
Host UID 10394 · worker Binder UID 99277 · PID 30761
Synthetic Host file: read ENOENT, write ENOENT
INTERNET permission: false
AF_INET socket only: Host created, worker EACCES
Compatibility fixture (class loading only): dev.swingrdp.compatfixture.FixtureActivity
Worker error: none
```

This test executes a synthetic DEX method. The reused `Compatibility-Fixture.apk` contributes its original primary DEX. The experiment resolves `FixtureActivity` through the new class loader without initializing or launching it. VN, FX and the legacy WingRDP Input were not run in the isolated service. An existing Android debug certificate signs the test APK. It does not use production credentials or the release signing lineage.

## Experiment 2 — direct cross-UID SurfacePackage

After experiment 1 passed on the same A142, a second isolated service tried to create a `SurfaceControlViewHost` with the token of a Host-owned `SurfaceView`. At 18:08:16, it returned `OutOfResourcesException`; the worker's system log reported `waitForService for SurfaceFlingerAIDL: Status(-1, EX_SECURITY): 'SELinux denied for service.'`. No package or input channel reached the Host, so no direct wrapped rendering or touch was verified. This is a measured restriction on the tested Android 16 device. [SurfaceControlViewHost API](https://developer.android.com/reference/android/view/SurfaceControlViewHost)

## Findings from source inspection

| Layer | Existing NEXTVM-derived path | Isolated service suitability |
| --- | --- | --- |
| APK import and approval | `SwingRdpStageOneActivity`, APK parser, Host catalog, SHA-256 and approval tickets | Keep validation and approval storage on the trusted side. Deliver only an approved read-only payload descriptor. Activity/resource loading from an APK needs verification separate from the DEX probe. |
| Activity, application, package context | `VirtualEngine`, `ActivityThreadHook`, `VirtualApplicationManager`; stub activities, `LoadedApk` and instrumentation hooks | The current stubs run under Runtime's own normal UID. AOSP rejects isolated callers at the Activity start API. A Host Activity could mediate a UI request, but instantiating guest code in that Activity would lose isolation. The process must also skip privileged Host startup code. |
| Rendering, dialogs, focus and IME | `RemoteGuestSurfaceService`, `SurfaceControlViewHost`, window and IME Binder proxies | The existing View export assumes a guest Activity. An isolated windowless view is a bounded alternative to test. Independent `Dialog`, nested modal, `PopupWindow` and IME behavior need separate OS tests. A Surface alone gives no proof of Activity or dialog compatibility. |
| Persistent storage and rollback | Guest-specific directories, virtual Context, package registry and `GuestUpdateJournal` | Worker UID is ephemeral, and it cannot open the Host's application-private paths. Keep journal and persistent data on the trusted side. Test a guest-scoped typed storage interface or exact authorized guest-file descriptors; never pass arbitrary paths, directory access or a generic read/write Binder. Compatibility with `SharedPreferences`, SQLite, rename and file locking remains open. |
| Network and legacy Input | Unmodified VN／FX use the Host's loopback Input protocol | The worker could not create an IPv4 socket on the measured phone. Direct loopback therefore cannot serve as the legacy transport in this configuration. A future typed Input channel can carry approved events, but bytes or sockets must not be exposed generically, and legacy compatibility has not been established. |
| JNI and native code | NEXTVM guest APK library extraction and `LoadedApk` library path configuration | The DEX-only result says nothing about loading guest `.so` files. Android linker namespace, architecture and available read/execute mappings are separate checks. |

Android documents `android:isolatedProcess` as a service with no permissions of its own. AOSP also applies the `isolated_app` security domain and blocks direct opens of app data paths. The public `bindIsolatedService` API permits separate instances for disjoint guest lifecycles. [Android service manifest](https://developer.android.com/guide/topics/manifest/service-element#isolated) [Context API](https://developer.android.com/reference/android/content/Context) [Android SELinux](https://source.android.com/docs/security/features/selinux/concepts) [AOSP Activity launch checks](https://android.googlesource.com/platform/frameworks/base/+/a113e9971a714f56e8d187742cc432add19b7d93/services/core/java/com/android/server/wm/ActivityTaskManagerService.java#1115)

An ordinary same-UID process grants no added app-data or permission isolation. WebView's isolated renderer runs Web content. SDK Runtime's loading and UI APIs apply to participating SDKs, not arbitrary existing APKs. AVF Microdroid has a different payload and OS model, and AOSP documents platform authorization for pVM access. No compatible single-APK replacement for the current product has been established. [SDK sandbox](https://developer.android.com/design-for-safety/privacy-sandbox/reference/sdksandbox/SdkSandboxManager) [AVF security](https://source.android.com/docs/core/virtualization/security)

RDP credentials, certificate trust, Host storage, approvals, and RDP session ownership must remain in the trusted Host. The probe creates no broker for those resources and has no RDP or guest import UI.

## Build and test

Use JDK 17, Android SDK Platform 35 and Build Tools 34.0.0. The optional fixture is the unchanged `dev.swingrdp.compatfixture` APK already archived with the WSA tests. The build extracts its primary DEX into a test asset. Without a debug keystore the script leaves an unsigned APK. Normal probe use requires only opening the app and tapping **Run isolation probe**. ADB can be used for installation and debug output.

```powershell
.\Build-Probe.ps1 -AndroidSdk $SdkPath -OutputDirectory $NewOutput `
  -CompatibilityFixture $ArchivedCompatibilityFixture -DebugKeystore $ExistingAndroidDebugKeystore
adb -s $Serial install $ProbeApk
adb -s $Serial logcat -s SwingIsolationProbe:I
```

Check the APK independently of the JVM or Android results. It contains a non-exported isolated service, a separate DEX asset for the payload, and a DEX asset from the compatibility fixture when supplied. There are no embedded APK files. The first device run used the debug-signed `isolated-runtime-probe.apk` SHA-256 `6ba2eddbab646477f1b3db92ed3315f4114fce1941dd9939d50f0851124377d0`.
