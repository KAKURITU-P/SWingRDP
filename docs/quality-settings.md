# Connection quality settings

This document records the WingRDP-faithful quality port and the actual FreeRDP
settings it drives. The UI text, preset values, custom-quality bit layout and
preference keys follow `KAKURITU-P/WingRDP` at `f2656aa` (v1.4.2):
`AppSettings.kt`, `SettingsActivity.kt`, `MainActivity.kt` and
`main-client/src/main/cpp/wingrdp.c`.

## What was already present

SWingRDP v1.0.0 already contained the WingRDP native quality block in
`app/src/main/cpp/wingrdp.c` and the JNI arguments `quality` and
`qualityCustom`, but the Java/Kotlin side always passed `0, 0`. There was no
quality UI or persistence. This change supplies exactly that missing part
instead of adding a second quality implementation.

## Settings and values

| Setting | Storage | Default |
| --- | --- | --- |
| Connection quality preset | `wingrdp_settings` / `connection_quality` | `0` (Auto) |
| Custom quality flags | `wingrdp_settings` / `quality_custom` | `1039` |

The preference file, keys and defaults are the WingRDP originals. An existing
SWingRDP installation has no such keys, so the default is Auto, which is the
same native path v1.0.0 already used.

Preset values passed to `freerdp_settings_set_*` in `wing_pre_connect`:

| Preset | Connection type | Compression | H.264 | RemoteFX | Wallpaper, drag, animations, themes | Font smoothing | Desktop composition | Color depth |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Auto (0) | `AUTODETECT` + auto-detect | on | on (common default) | on (common default) | server default | server default | server default | 32 |
| Balanced (1) | `BROADBAND_HIGH` | on | on (common default) | on (common default) | wallpaper, drag, animations off; themes not set | off | off | 32 |
| Low bandwidth (2) | `BROADBAND_LOW` | on | off | on | all four off | off | off | 32 |
| Custom (3) | selected 1..7 | checkbox | checkbox | checkbox | checkbox | checkbox | checkbox | 32 |

The RDP Graphics Pipeline is enabled for every preset. `GfxAVC444` and
`NSCodec` stay disabled, matching the WingRDP native code.

Custom flags are one `Int`:

| Bits | Mask | Meaning |
| --- | --- | --- |
| 0 | `0x01` | Enable compression |
| 1 | `0x02` | Use H.264 (GFX) |
| 2 | `0x04` | Use RemoteFX |
| 3 | `0x08` | Disable wallpaper, themes and animations |
| 4 | `0x10` | Font smoothing |
| 5 | `0x20` | Desktop composition |
| 8-11 | `0xF00` | FreeRDP connection type (1, 2, 4, 5, 6 or 7) |

The custom dialog offers Auto (server detect), LAN, Broadband (high),
Broadband (low), WAN and Modem. Changing the connection type applies
WingRDP's recommended flags; each checkbox remains editable afterwards.

## Application path and timing

1. `SettingsActivity` stages the preset and the custom flags. Only
   **Save settings & return** writes them; Back and **Back without saving**
   discard them.
2. `DisplayActivity` reads the values when a connection starts and when the
   user explicitly reconnects.
3. `RdpController.Attempt` carries the values to `FreerdpSession.connect`.
4. The JNI `nativeConnect` stores them in `WingContext`; `wing_pre_connect`
   translates them into FreeRDP settings before the session connects.

Changing or saving the settings never disconnects a live session. RDP
settings are consumed during `PreConnect`, so a change needs a new connection
or an explicit reconnect to take effect. A certificate retry reuses the last
attempt's quality values.

The server and FreeRDP negotiate the actual codec and transport. Requested
values are not a guarantee: for example, H.264 is used only when the server
offers GFX H.264 and the device can decode it. FreeRDP logs are available under
the `WingRDP` logcat tag; the custom preset also logs its requested flags.

## What is not exposed

- **Color depth**: always 32 bpp, as in WingRDP, for GFX pipeline compatibility.
- **AVC444 / NS codec**: hard-disabled in the shared native code; no UI.
- **Bitmap cache, bitrate, quality percentage, FPS**: no grounded upstream
  setting or value; not added.
- **Local scaling/interpolation**: the Android display already fits the remote
  surface by aspect ratio. It is a display concern, not an RDP quality setting.
- **Remote audio quality and RDP-UDP**: separate WingRDP settings. This port
  covers image quality only; the Java call sites still pass audio off and UDP
  off, as v1.0.0 did.

## Separation from Display and Input

These remain independent and are not written by the quality settings:

- Remote desktop resolution: per connection profile (`ProfileStore.resolution`,
  `DesktopSize`).
- Android display scaling: aspect-preserving fit in `DisplayActivity.fitDisplay`.
- Display/Input split ratio: `interface` preferences
  (`inputPercent`, `inputPercentExpanded`, `inputPercentCompact`).
- Input viewport and density: W2IN Input pane and WebView configuration.

## Verification

- `QualitySettingsTest` guards the native bit layout, the balanced-like default,
  recommended values per connection type and the FreeRDP connection range.
- JVM tests, lint, Debug build and a signed Release build were run. A real RDP
  session, visual comparison of the presets and device screenshots remain
  unverified because no RDP host or device was available in this environment.
