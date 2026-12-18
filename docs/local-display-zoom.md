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

Four regions are kept separate:

- **Base rectangle**: the normal aspect-fitted RDP image in the logical
  Display pane at 1x.
- **Image rectangle**: the transformed RDP image actually drawn.
- **Viewport**: the whole workspace in Display-pane coordinates. Drawing may
  extend here, behind the Input pane or off-screen.
- **Visible Display**: the logical Display pane not covered by Input.

Pan limits use the visible Display, not the whole workspace. When the image is
larger than the visible area on an axis, it may move until either edge reaches
the far side of the visible area, so the image top can go off-screen and the
part hidden behind Input can be brought up. When it is smaller, it stays inside
the visible area. The workspace remains the drawing region; the image is not
forced to stay inside the Display pane.

The Surface and cursor overlay receive the same rectangle. Normalized
image-to-display and display-to-image conversions live in the controller, and
touch mapping uses the transformed view dimensions.

Display gestures are detected by a transparent overlay fixed to the Display
pane, not by the moving SurfaceView. Gesture focus and deltas therefore do not
change as the image moves, and gestures can start in the image margins.

Scale is clamped to 1x..5x.

## Cursor follow

While zoomed, a remote cursor movement that would leave the visible Display
(with a 24dp margin) shifts the image origin by the minimum needed. The remote
cursor position itself is never changed.

- The image does not move while the cursor is inside the margin.
- Manual pinch/pan suppresses following immediately.
- After a manual gesture ends, the next cursor movement resumes following; the
  image does not snap back on gesture end.
- Following is disabled at 1x.
- `CursorFollowState` holds this start/stop policy and is shared, not specific
  to the standard Input.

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
- the pinch/scroll decision combines cumulative span change (absolute and
  relative), centroid path and net centroid movement; a clear winner confirms
  immediately and an ambiguous gesture is held for up to 140ms
- the classifier locks its decision until the fingers are released; no scroll
  event is sent while the decision is pending
- the two-finger centroid is re-seeded after a finger is added or removed, and
  the combined zoom+pan transform is applied once per event
- a trackpad setting can disable pinch zoom

### Pinch/scroll classifier rationale

- Absolute span threshold: 24dp, matching the previous touch heuristic.
- Relative span threshold: 8% of the starting span, so a small pad is not
  forced to move an unrealistically large distance.
- Scroll threshold: 24dp of centroid path or net movement.
- Hold: 140ms (about eight 60Hz frames). Clear pinch or scroll evidence is
  confirmed earlier; the hold only applies while the evidence is ambiguous.
- Dominance: pinch must be 1.25x the scroll score, while scroll must be 1.4x
  the pinch score. Scroll is slightly more conservative because losing a
  scroll gesture is more disruptive than waiting a few frames.
- At the end of the hold, pinch wins with at least 0.6 evidence and a higher
  score than scroll; otherwise it falls back to scroll to preserve the
  established behavior.

These values are provisional and require on-device evaluation.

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
  limits, pan bounds, visible-region clamping, offset viewport, rotation
  reconfiguration, cursor following, coordinate round trips, combined
  transform without double pan, reset, restore and snap-back.
- `CursorFollowStateTest`: manual suppression and resume on the next cursor
  move.
- `TouchPadPinchTest`: pinch disabled, pending, strong span-dominant pinch,
  full-threshold pinch and centroid-dominant scroll.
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
