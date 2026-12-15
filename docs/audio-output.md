# Remote audio output investigation

## Reported symptom

Windows shows a remote audio device, but SWingRDP produces no sound on the
Android device.

## Reference

- WingRDP commit `5397c769733d3b1efda4619ff867dcd023499f51`
  ("Fix FreeRDP3 channel loading and audio for v1.4.0-pre4")
- WingRDP `BUILDING.md`
- WingRDP v1.4.0-pre2〜pre4 release notes

The WingRDP fix added `instance->LoadChannels = freerdp_client_load_channels`
and a `DesktopResize` callback, and refreshed the bundled FreeRDP libraries.
SWingRDP v1.1.5 already has both the `LoadChannels` assignment and the explicit
`rdpsnd` OpenSL ES registration.

## FreeRDP library comparison

Compared libraries:

- WingRDP at `5397c76` (the v1.4.0-pre4 audio fix):
  `main-client/src/main/jniLibs/arm64-v8a/`
- SWingRDP v1.1.5 distribution APK:
  `lib/arm64-v8a/`

| Library | WingRDP pre4 SHA-256 | SWingRDP v1.1.5 SHA-256 |
| --- | --- | --- |
| `libfreerdp3.so` | `b93cca14a49383907b483d68a8849d62a1cb55017afbbbfe617d6783508b5f81` | `f59b98e97c8a7b8ebb3eb689edda93133ffd17f3c734ba07bd5d5f3093e8221a` |
| `libfreerdp-client3.so` | `e757f35047605b8b0440985ffb96e917f32b44571e0afa065a0e29730416a8f5` | `d816d2b10b33108bd57ffdca4865fa07d34642ea5cda62daed9fa41f7251e672` |
| `libwinpr3.so` | `214ec5b0e3a3d11c22b4fd3bbccf49286d00927f7af4d9bb000716c79e27b37b` | `8b453fcee5e34b58634aca6021c06548761bff8c0f1db2b31aa66092d76d0245` |

The binaries differ, but the audio backend is present in both:

- Both report `WITH_OPENSLES=ON` and `WITH_AAUDIO=OFF`.
- Both `libfreerdp-client3.so` binaries contain the OpenSL ES `rdpsnd`
  backend (`rdpsnd_opensles_play`, `opensles`) and depend on
  `libOpenSLES.so`.
- The SWingRDP v1.1.5 build additionally enables `WITH_RDPEUDP=ON`; the
  WingRDP pre4 build does not. The size and hash differences are therefore not
  evidence of a missing audio backend.

The SWingRDP link-time libraries in
`H:\AIcoder\LGWingRDP\freerdp3-link-prefix-opensles-udp\lib` match the three
libraries packaged in the v1.1.5 APK by SHA-256. There is no link/package
mismatch for these libraries.

## Root cause found in SWingRDP

`FreerdpSession.connect` always passed `audioPlayback=false` and
`audioQuality=0` to `nativeConnect`. SWingRDP had no remote-audio setting in
its UI or preferences. Consequently `wing_pre_connect` never registered the
`rdpsnd` channel, even though the native OpenSL ES backend was available.

`LoadChannels` was already correct, so adding it again would not have fixed
the problem.

## Change

WingRDP's existing audio settings were ported:

- `audio_playback` (default on)
- `audio_quality` (standard / low bandwidth)
- Settings UI for both, with the quality selector disabled while audio is off
- Values passed through `RdpController` and `FreerdpSession` to the existing JNI
  arguments and `rdpsnd` registration

The low-bandwidth option keeps WingRDP's behavior: it adds only the
`quality:medium` hint and does not pin a specific audio format.

## Preserved behavior

- Certificate verification and manual trust
- W2IN Runtime
- RDP session and Surface lifetime separation
- RDPGFX / H.264 rendering
- Input switching
- Audio on/off and low-bandwidth settings (now reachable from the UI)

## Verification

Verified:

- Host JVM tests (including audio quality normalization)
- W2IN Core tests
- Lint, Debug build and signed Release build
- The distributed FreeRDP libraries contain the OpenSL ES `rdpsnd` backend
- Link-time and packaged FreeRDP library hashes match

Not verified:

- Actual audible output on an Android device
- Server-side audio format negotiation with a real Windows host
- OpenSL ES stream behavior under route changes, volume changes or background
  playback
- Whether the reported Windows-side device display corresponds to this path

A successful build is not evidence that audio is audible. Device testing is
required before calling the issue fixed.
