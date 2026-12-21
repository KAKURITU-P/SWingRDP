# Display Overlay

## Source contribution

Initial landscape-overlay commit from AoneSenbongi's PR #4:

- commit `5275cc6` ("横向きでW2INの透明な操作面をDisplayに重ねる選択肢を追加")
- cherry-picked with the original Git author preserved

The later PR commit `44bd864` also contained certificate-dialog changes. Those
were deliberately not included here; the certificate work remains separate.
`InputStartup` and the zoom bottom-clearance ideas were reimplemented from the
PR design in this branch.

## Architecture

- The RDP `SurfaceView` remains the Display renderer.
- The W2IN `WebView` is transparent and covers the workspace while the overlay
  is active.
- `WorkspacePanes` assigns the Display a host-controlled rectangle inside the
  workspace; Input keeps the full workspace.
- Touches reach the WebView first. The Host explicitly suppresses Display
  touch while the overlay is active, rather than relying only on z-order.
- `SWingDisplayExtension` is the typed host interface. It does not expose
  `DisplayActivity`, the RDP controller, input dispatcher or arbitrary Android
  APIs to JavaScript.

## Permission, activation and execution

These are separate:

- **Permission**: `swingrdp.display.overlay` is declared in
  `content/extensions/SWingAPI.json` and approved in the Input management UI.
- **Activation**: the user enables the overlay for the running Input in the
  Input menu.
- **Execution**: the Host decides whether the current orientation, hinge,
  window size, RDP connection and session state allow it.

The overlay is off by default. Approval alone does not activate it. The
existing SWingAPI approval store binds approval to the package ID, trust
identity, package SHA-256, declaration SHA-256, contract version and permission
semantics.

### Applied state owns touch and transparency (RC2)

`InputHostView` only requests a layout. `WorkspacePanes` resolves the actual
layout, and `DisplayActivity` publishes the applied state back to the Input:

- Display touch is suppressed only while the overlay is actually applied.
- The WebView becomes transparent only while it is actually applied.
- A menu, portrait rotation, a hinge, a small window or an explicit release
  falls back to the split layout and restores the user's original Display-touch
  setting. It is never unconditionally turned on.
- Held keys/buttons are released when the applied state changes.
- Input switch, package update/rollback, permission revocation, WebView stop,
  RDP disconnect and Activity recreation invalidate the old request.


## API

- `display.overlay.getState`
- `display.overlay.requestLayout`
- `display.overlay.release`
- `SWingAPI.on('layout', callback)` for Host layout revision notifications

`requestLayout` accepts a proposal in CSS pixels plus `devicePixelRatio`.
The Host clamps it using the PR's minimum Control margins and applies the final
layout. The state returns host-pixel Display, Input and actual RDP video rects,
density, orientation and hinge state. `overlay.toCss(rect)` performs the
host-to-CSS conversion.

A successful call means accepted, not that a physical frame was presented.
`getState` is authoritative for the applied logical layout.

## Security and fallback

- No image pixels, host name or credentials are exposed.
- Standard W2IN pointer/text permissions are still required for standard input.
- The overlay permission is not a W2IN standard permission.
- The declaration is read from the verified package, not from JavaScript.
- Requests are rejected after permission revocation, Input switch, session
  suspension, RDP disconnect/reconnect or Activity pause.
- A failing orientation, hinge or size condition falls back to the normal
  split layout.
- The Host menu remains outside the WebView and can disable the overlay.

## Unverified

- Real-device touch delivery, double-delivery prevention and held-key release
- Rotation, Fold, Activity recreation, menu recovery and fullscreen
- Overlay plus zoom/pan and cursor following
- Permission denial/revocation and package update/rollback
- Built-in Trackpad, existing W2IN Input and Legacy TCP regression
- Third-party Input layout quality and the minimal sample Input
- Performance and memory
