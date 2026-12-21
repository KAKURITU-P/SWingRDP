# SWingRDP

[日本語](README.ja.md) | [Portal](https://kakuritu-p.github.io/W2IN-Family/) | [Wiki](https://github.com/KAKURITU-P/W2In/wiki)

Control a Windows PC from a regular Android device over RDP. SWingRDP shows the remote desktop and an Input panel area on the same screen, so you can keep viewing the PC while sending keyboard/mouse input from on-screen panels.

- **Good for**: Android users who want PC remote control with a separate operation panel, without depending on the LG Wing.
- **What you get**: RDP display + software Input layout on one Android device, W2IN Input package support, saved connections, and local/LAN input routing options.

<img src="docs/images/desktop-and-input.webp" alt="SWingRDP: the remote desktop and the Input panel on one Android screen" width="280">

*SWingRDP: the remote desktop and Input panel share one Android screen (a logical split), so it does not depend on the LG Wing's two physical screens.*

## Get started

- **Download**: [Latest release](https://github.com/KAKURITU-P/SWingRDP/releases/latest)
- **Direct download**: [SWingRDP.apk](https://github.com/KAKURITU-P/SWingRDP/releases/latest/download/SWingRDP.apk)
- **Requirements**: Android 10 (API 29) or later, ARM64 (arm64-v8a)

The representative has confirmed operation on an Android 17 device. Android 10-12L runtime testing is still pending, and that confirmation is not a full regression result.
- **License**: Apache License 2.0

Verify the APK's SHA-256 against `SHA256SUMS.txt` on the release page before installing.

## Overview

SWingRDP is an RDP client for Android. It splits the screen into an RDP display area and an Input area, and does not depend on the LG WING's physical layout. The UI follows WingRDP's design and interaction model.

The app connects over RDP with FreeRDP and uses the W2IN runtime bundled in the same APK for Input. It includes a built-in Trackpad Input. You can also add W2IN Input packages (`.w2in`) or use a compatible legacy TCP Input.

The Display can be locally magnified and panned without changing the remote resolution or DPI. Third-party W2IN Inputs can request this local Display control through SWingRDP's experimental extension API.

## Key features

- **Remote desktop control**: Connect to a Windows PC with RDP and operate it from your Android device.
- **Logical two-pane layout**: Show the remote display and Input area on one device. The default split is 27:31, hinges are avoided when the device reports them, and the ratio/arrangement can be changed.
- **Input options**: Use the built-in Trackpad Input, add/select W2IN Input packages (`.w2in`), or use a compatible legacy TCP Input. You do not need to add an external Input package to start using the built-in Input.
- **W2IN package management**: Add, review permissions, approve, update, roll back and remove `.w2in` packages from **Input management**. Developer claims are shown separately from information verified by the runtime.
- **Session controls**: Open the Input menu with Android Back during a session. Switch Input, change display options, use fullscreen, reconnect, disconnect, or open settings. Back behavior and Input edge gesture protection are configurable.
- **Local Display zoom**: With Display touch off, pinch the Display to zoom, drag with two fingers to pan, and double-tap (or use the menu action) to reset. The built-in Trackpad can also pinch to zoom around the remote cursor. Input stays in front and the RDP resolution is unchanged.
- **SWingRDP extension API**: W2IN Inputs can declare `content/extensions/SWingAPI.json` and, with separate user approval, call `display.zoomBy`, `display.panBy`, `display.reset`, `display.getState` and `describe`. This is a SWingRDP-specific extension, not a W2IN standard API.
- **Connection and display settings**: Choose automatic/balanced/low-bandwidth/custom quality, Japanese/English UI, and light/dark/system theme.
- **Legacy TCP (compatibility)**: Disabled by default. When enabled by the user, it listens only on IPv4 loopback `127.0.0.1:3390`. The connecting app is not authenticated.
- **Certificate confirmation**: For an untrusted certificate, the app shows the host, port and SHA-256. A trust exception for that endpoint is saved only after an approved connection succeeds.

## Requirements and compatibility

| Item | Requirement |
| --- | --- |
| Platform | Android 10 (API 29) or later |
| CPU | arm64-v8a |
| RDP | Remote Desktop must be enabled on the host PC |
| Input | Built-in Trackpad, W2IN package (`.w2in`), or compatible legacy TCP Input |
| Languages | Japanese / English |

See [Known limitations](docs/known-limitations.md) for unverified environments and current limitations, including 16 KiB page devices, Bluetooth RFCOMM, ChromeOS, and physical Fold devices.

## Installation and updates

1. Install `SWingRDP.apk` on an ARM64 device running Android 10 or later.
2. On the connection screen, set a preset, host, username, password, remote resolution and Input, then connect.
3. To use an additional W2IN Input, add the `.w2in` package in **Input management**, approve its permissions, then select it.
4. Updates: builds with the same applicationId and signing lineage can be installed in place and keep app data. If the installed APK has a different signature, uninstall it first; uninstalling removes saved data, so back up anything you need.
5. The old Input Runtime APK is no longer needed. Guest data from the old runtime is not deleted automatically, but the current app does not use it.

<img src="docs/images/reinstall-confirmation.webp" alt="Reinstall confirmation" width="220">

*Reinstall confirmation: review the information shown before approving.*

## Usage

- Add a connection and connect from the list.
- During a session, the Input menu provides Input switching, display options, fullscreen, reconnect, disconnect and settings.
- In the Input area, use the built-in Trackpad, a selected W2IN Input, or a compatible legacy TCP Input.
- Settings include display language, theme, Input layout, split ratio, connection quality, Legacy TCP, W2IN Input management, app information and licenses, and session display (fullscreen, Back, gesture protection).

| Connection | Input selection |
| --- | --- |
| <img src="docs/images/connection-settings.webp" alt="Connection settings with a saved connection" width="220"> | <img src="docs/images/input-selection.webp" alt="Input selection screen" width="220"> |

*Connection screen: manage saved connections and connect.*

Input selection: choose the built-in Trackpad, a W2IN package, or a compatible legacy TCP Input. W2IN packages are added and approved in Input management.

### Example

<img src="docs/images/task-manager-and-input.webp" alt="Task Manager on the remote desktop with the Input panel on the same screen" width="220">

*Example: Task Manager on the remote PC, with the Input panel on the same Android screen.*

## Known limitations

- Some UI, RDP connection/rendering/input and certificate verification paths have not been verified on a device.
- The extension API is SWingRDP-specific, not a W2IN standard API. Contract 1.0 follows the compatibility policy in its documentation; device coverage remains partial.
- The half/full-width IME issue was improved on the representative's Windows hosts by changing the Japanese keyboard layout DLL to `KBD106.DLL`. This is a Windows-side configuration, not something the app changes automatically. See [Windows keyboard layout](docs/windows-keyboard-ime.md).
- Legacy TCP does not authenticate the connecting app. While it is enabled, other apps on the same device can connect.
- 16 KiB page devices, Bluetooth RFCOMM, ChromeOS and physical Fold devices are not verified.

The current list is in [Known limitations](docs/known-limitations.md).

## Related projects

- [Split GODAN](https://github.com/AoneSenbongi/SplitGODAN) - third-party W2IN Input that uses the SWingRDP Display zoom extension (developed independently).
- [WingRDP](https://github.com/KAKURITU-P/WingRDP) - RDP client for the LG Wing; the reference for the Input protocol and UI.
- [W2In](https://github.com/KAKURITU-P/W2In) - W2IN specification, runtime and W2IN Box.
- [W2In-Pads](https://github.com/KAKURITU-P/W2In-Pads) - VN / FX packages for W2IN.
- [WingRDPad VN](https://github.com/KAKURITU-P/WingRDPad-VN) / [WingRDPad FX](https://github.com/KAKURITU-P/WingRDPad-FX) - custom Inputs for WingRDP (legacy TCP).
- [W2IN Family portal](https://kakuritu-p.github.io/W2IN-Family/) - entry point for all products.

## Documentation and development

- [W2IN integration plan](docs/W2IN-INTEGRATION.md)
- [Known limitations](docs/known-limitations.md)
- [Session display, Back and gestures](docs/session-controls.md)
- [v1.4.1 Input UX and tutorial source record](docs/input-ux-1.4.1.md)
- [Local Display zoom](docs/local-display-zoom.md)
- [Display Overlay](docs/display-overlay.md)
- [SWingRDP Extension API](docs/swing-extension-api.md) / [日本語](docs/swing-extension-api.ja.md)
- [W2IN Runtime Extension Design Guidance](https://github.com/KAKURITU-P/W2In/blob/main/docs/36-runtime-extension-guidance.md) (informative, not a W2IN standard)
- [Windows keyboard layout and the half/full-width key](docs/windows-keyboard-ime.md)
- [Android 10 compatibility](docs/android10-compatibility.md)
- [Connection quality](docs/quality-settings.md)
- [Package information presentation](docs/package-info-presentation.md)
- [Build guide](docs/building.md) (Japanese)
- [Release history](docs/release-history.md) (Japanese; moved from the previous README)
- [Release notes](https://github.com/KAKURITU-P/SWingRDP/releases)

## Contributors

- [AoneSenbongi](https://github.com/AoneSenbongi) - original Display Overlay concept and initial implementation (PR #4); Split GODAN development.
- [KAKURITU-P](https://github.com/KAKURITU-P) - SWingRDP maintainer.

## License and notices

SWingRDP's original code is Apache License 2.0 ([LICENSE](LICENSE)). See [third-party](third-party) for reused code and bundled libraries. Third-party copyright notices and license texts for FreeRDP, OpenSSL, W2IN and others are retained.
