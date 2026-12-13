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

## Experiment 3 — software pixels and bounded touch coordinates

The isolated service rendered a 224 × 80 software bitmap and returned precisely one pixel array. The Host checked the exact size and rendered it with its own `ImageView`. The only reverse UI operation was an in-bounds tap coordinate tied to that one binding. On A142 the software image appeared, and a tap was handled by the same isolated Binder UID that supplied the image:

```text
18:11:54 PASS: isolated Binder, DEX execution, and canary isolation
18:11:54 Host UID 10394 · worker Binder UID 99281 · PID 492
18:11:56 SOFTWARE FRAME READY: Host UID 10394 · worker Binder UID 99282
18:11:58 SOFTWARE TOUCH PASS: coordinate handled by isolated UID 99282
```

The software experiment exercises one frame and one tap. It does not implement a guest Activity, stream arbitrary Windows, grant compositor access, or inject Android input events. The baseline checks also passed again on this build. No JVM simulation or WSA result was used as physical-device evidence. ADB showed one `base.apk` for the probe package. Production packages did not participate in the experiment.

## Experiment 4 — unchanged Activity and native windows

The probe reads the launcher class from the archived compatibility APK's manifest and gives the isolated worker only the original primary DEX. The fixture APK SHA-256 is `5e1dca2205580ac20ae3bdc586ef89095e5b7938b0ac7f5ea4c967bb1b70d9cb`. No changes were made to the fixture APK. This checks Activity creation and attachment before any attempt at complete guest APK resources or lifecycle integration.

On A142 / Android 16 on 2026-12-13 at 18:27:40 JST, Host UID 10394 and worker UID 99286 repeated the UID, Binder, DEX, file and IPv4 socket checks. The Activity and window probes returned:

| Experiment | Observed result |
| --- | --- |
| Public system launch of a declared probe Activity | `NullPointerException` in `Instrumentation.execStartActivity` |
| Archived guest Activity constructor | Constructed with no Window |
| Public instrumentation test attachment using the local Service context | `SecurityException` identifying the isolated caller, before guest `onCreate` |
| Framework `TextView` constructed in the Service context | `NullPointerException` in `ViewConfiguration` |
| Android framework XML layout inflation | `InflateException` |
| Simple native `Dialog` | `SecurityException` identifying the isolated caller |
| PopupWindow and IME | Both failed during framework View construction, before a valid anchor or IME target could be tested |

The system start exception describes the measured probe route. Independently, AOSP rejects an isolated caller in ActivityTaskManager's start path. The public `Instrumentation.newActivity` context overload is designed for testing and does not give the instance system Activity ownership. Nested windows, modal stacking, focused IME delivery and guest-specific Android resources remain unverified. [Instrumentation API](https://developer.android.com/reference/android/app/Instrumentation) [AOSP Activity start](https://android.googlesource.com/platform/frameworks/base/+/a113e9971a714f56e8d187742cc432add19b7d93/services/core/java/com/android/server/wm/ActivityTaskManagerService.java#1115)

An intermediate build disconnected when an asynchronously posted callback accessed a recycled `Message.replyTo`. The fixed probe captures the Messenger before posting. The final signed test-only `0.4-experiment` APK SHA-256 was `2ed171b329865c2ff02171eda49e34261b96ec95ea4b511c1f208a0e11f05580`.

## Findings from source inspection

| Layer | Existing NEXTVM-derived path | Isolated service suitability |
| --- | --- | --- |
| APK import and approval | `SwingRdpStageOneActivity`, APK parser, Host catalog, SHA-256 and approval tickets | Keep validation and approval storage on the trusted side. Deliver only an approved read-only payload descriptor. Activity/resource loading from an APK needs verification separate from the DEX probe. |
| Activity, application, package context | `VirtualEngine`, `ActivityThreadHook`, `VirtualApplicationManager`; stub activities, `LoadedApk` and instrumentation hooks | The current stubs run under Runtime's own normal UID. AOSP rejects isolated callers at the Activity start API. A Host Activity could mediate a UI request, but instantiating guest code in that Activity would lose isolation. The process must also skip privileged Host startup code. |
| Rendering, dialogs, focus and IME | `RemoteGuestSurfaceService`, `SurfaceControlViewHost`, window and IME Binder proxies | The existing View export assumes a guest Activity. An isolated windowless view is a bounded alternative to test. Independent `Dialog`, nested modal, `PopupWindow` and IME behavior need separate OS tests. A Surface alone gives no proof of Activity or dialog compatibility. |
| Persistent storage and rollback | Guest-specific directories, virtual Context, package registry and `GuestUpdateJournal` | Worker UID is ephemeral, and it cannot open the Host's application-private paths. Keep journal and persistent data on the trusted side. Test a guest-scoped typed storage interface or exact authorized guest-file descriptors; never pass arbitrary paths, directory access or a generic read/write Binder. Compatibility with `SharedPreferences`, SQLite, rename and file locking remains open. |
| Network and legacy Input | Unmodified VN／FX use the Host's loopback Input protocol | The worker could not create an IPv4 socket on the measured phone. Direct loopback therefore cannot serve as the legacy transport in this configuration. A future typed Input channel can carry approved events, but bytes or sockets must not be exposed generically, and legacy compatibility has not been established. |
| JNI and native code | NEXTVM guest APK library extraction and `LoadedApk` library path configuration | The DEX-only result says nothing about loading guest `.so` files. Android linker namespace, architecture and available read/execute mappings are separate checks. |

The archived VN 1.0.1, FX 1.0.1, and legacy WingRDP Input 1.2.10 APKs each declare a launcher Activity and `INTERNET`. APK inspection found no `lib/*.so` payload in these three copies. The immediate compatibility gaps for these samples are their Activity/context and loopback dependencies. The file and networking probes do not establish a persistent guest backend or a compatible bridge for their unchanged code.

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

The APK contains non-exported isolated services, a separate DEX asset for the payload, and a DEX asset from the compatibility fixture when supplied. There are no embedded APK files. The first device run used SHA-256 `6ba2eddbab646477f1b3db92ed3315f4114fce1941dd9939d50f0851124377d0`. The final debug-signed `0.3-experiment` build used SHA-256 `c41056a63103ed58b7f274e1c933f473ded792e90f62b0bc25659c5d4943f68e`. After **Run isolation probe**, use **Open surface probe** for the direct compositor experiment or **Open software probe** for the frame and tap test.
