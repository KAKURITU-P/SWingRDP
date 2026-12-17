# Local Display zoom

## Scope

Stage 1 from SWingRDP Discussions #2 and #3: local magnification inside
SWingRDP, without a W2IN API. The Input pane stays in front and keeps its
placement and size. The RDP resolution, DPI and Windows desktop are unchanged.
Windows Magnifier is not used.

No code from 分割GODAN or another product was copied.

## Architecture

| Layer | File | Role |
| --- | --- | --- |
| Transform | `DisplayZoomController.kt` | Pure scale/origin state, relative zoom/pan, cursor-focused zoom, reset, clamping and snapshots |
| Display gesture | `DisplayZoomGesture.kt` | Pinch, two-finger pan and double-tap detection only |
| Input pinch decision | `TouchPadPinch.kt` | Chooses pinch vs the existing two-finger scroll |
| Input integration | `TouchPadView.kt` | Reports zoom factors from the standard trackpad |
| Host bridge | `InputPane.kt` | Forwards standard-Input zoom requests to the Display |
| Application | `DisplayActivity.kt` | Applies one rectangle to the Surface and cursor overlay |

Gesture detection and rendering control are separate. The controller has no
Android dependency, so a future Runtime API can reuse it after adding its own
permission and session checks.

## Coordinate model

- The base rectangle is the normal aspect-fitted RDP image in the logical
  Display pane.
- The viewport is the whole workspace in Display-pane coordinates. This lets
  the image grow behind the Input pane or outside the Display pane.
- The Surface and cursor overlay receive the same rectangle. Touch mapping
  uses the transformed view dimensions, so remote coordinates stay consistent.
- Scale is clamped to 1x..5x. Pan is clamped to the workspace: a smaller image
  stays inside it; a larger image must cover it.

## Operations

Display pane, when Display touch is off:

- pinch out / in: zoom around the gesture focus
- two-finger drag while zoomed: pan
- double-tap: reset
- Input menu: Reset display zoom

Standard Input trackpad:

- a deliberate pinch zooms around the current remote cursor position (or the
  Display centre when no cursor is available)
- two-finger scroll, two-finger right click and the scroll strip keep their
  previous behavior
- the pinch decision is made once per gesture; if the centroid movement
  dominates, the gesture stays a scroll
- a trackpad setting can disable pinch zoom

Display touch on keeps the existing remote touch behavior. Local zoom gestures
are not sent to the remote as pointer input.

## Preserved behavior

- Logical two-pane Display/Input layout
- Input pane placement and size
- RDP session, Surface and Input lifetime separation
- RDPGFX / H.264 rendering
- Input switching
- Certificate verification and trust
- W2IN standard, SDK, manifest, protocol and permissions (unchanged)

`SurfaceBinding` now ignores an attach of the same owner and Surface so a
zoom-driven size change does not re-attach an unchanged Surface.

## Tests

- `DisplayZoomControllerTest`: default rectangle, focus stability, scale
  limits, pan bounds, offset viewport, rotation reconfiguration, reset,
  restore and snap-back.
- `TouchPadPinchTest`: pinch disabled, pending, span-dominant pinch and
  centroid-dominant scroll.
- `SurfaceBindingTest`: unchanged owner/target is not re-rendered.
- Existing Host and W2IN suites, Lint, Debug and Release builds.

## Unverified on a device

- Visual overflow behind the Input pane and outside the Display pane
- Pinch, pan, double-tap and reset on the Display
- Trackpad pinch vs two-finger scroll, right click and scroll strip
- Cursor position and touch mapping while zoomed
- Display touch on/off switching during a gesture
- Rotation, Fold, split-ratio changes and Activity recreation
- RDP connect/disconnect/reconnect during zoom
- Rendering performance and memory use
- Existing standard and W2IN Input operation after the change

The pure transform and gesture-classification logic is JVM tested; the
SurfaceView compositor behavior and actual RDP picture cannot be verified in
this environment.
