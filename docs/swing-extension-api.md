# SWingRDP Extension API

**This is a SWingRDP-specific public extension API, not a W2IN standard API.**
It does not change W2IN 1.0, its SDK, manifest, JSON Schema, package format,
protocol, permission model or WOSP. A third-party Input may use it when the
Runtime supports it, and must keep working without it.

- Contract version: `1.0`
- Status: SWingRDP-specific public extension API
- Runtime: SWingRDP 1.3.1
- Reference implementation: `dev.swingrdp.w2in.extensions`
- W2IN guidance (informative, not a W2IN standard):
  https://github.com/KAKURITU-P/W2In/blob/main/docs/36-runtime-extension-guidance.md

Japanese: [swing-extension-api.ja.md](swing-extension-api.ja.md)

## 1. Declaration

Place the declaration at exactly:

```text
content/extensions/SWingAPI.json
```

It is an ordinary package content file. The W2IN runtime verifies the package
first; SWingRDP then reads this file from the verified installed package, never
from JavaScript-supplied JSON.

```json
{
  "apiVersion": "1.0",
  "permissions": {
    "required": [],
    "optional": [
      {
        "id": "swingrdp.display.zoom",
        "reason": "Zoom the local RDP image from the trackpad"
      }
    ]
  }
}
```

JSON Schema: [`docs/schemas/SWingAPI.schema.json`](schemas/SWingAPI.schema.json).

Limits and validation:

- declaration file: at most 16 KiB of UTF-8
- at most 16 permissions in total
- `apiVersion` must be exactly `"1.0"`
- `required` and `optional` are arrays; an omitted array means empty
- each permission is `{ "id": "...", "reason": "..." }`
- `reason` is optional, at most 280 characters
- unknown fields, duplicate JSON keys, duplicate permissions, unknown
  permission IDs and unsupported versions disable the extension
- a declaration does not change the W2IN package verification result

## 2. Permission and approval

Effective extension permission is the intersection of:

```text
declared extension permission
∩ user approval
∩ Runtime capability
∩ current valid W2IN session and extension session
```

`swingrdp.display.zoom` means: change only the local Display zoom/pan state.
It does not grant remote keyboard, mouse, clipboard, storage or network access.

`swingrdp.menu.open` means: ask the host to open the Input menu. Opening the
menu follows the existing host behavior (held input is released and the Input
session is suspended). It does not disconnect the RDP session. Repeated calls
while the menu is already open do not create additional transitions.

`swingrdp.display.overlay` means: propose that the Input WebView be allowed to
cover the Display in a host-controlled landscape overlay. It is separate from
pointer, text and zoom permissions. The Host decides whether the overlay is
available, and the user must enable it for the running Input in the Input menu.
Approval of the permission does not enable the overlay by itself.

Approval is managed in **Input管理 → Input詳細 → SWingRDP独自拡張の権限**.
Required and optional permissions are shown separately, with the developer's
reason and the Runtime's own description. Approving is never automatic.

An approval is bound to the package ID, trust identity (signer key or unsigned
install ID), package SHA-256, declaration SHA-256, API contract version,
permission semantics revision and the approved permission set. Updating the
package, changing the key or declaration, or rolling back requires a new
approval. Removing an Input removes its approval.

The extension is available only when the package has complete integrity
verification and a complete installed-package verification record. If that
record is missing, SWingRDP does not grant an extension permission. At
extension-session start the Runtime also re-checks the stored manifest hash,
package hash, every integrity-listed asset and the package file set; it does
not re-hash the package for each API call.

## 3. SDK and feature detection

The SDK is served by the Runtime at:

```text
/__w2in/swing-api.js
```

It defines `window.SWingAPI`. Loading the script does not grant a permission.
A typical loader:

```html
<script src="/__w2in/swing-api.js"></script>
<script>
  const zoom = window.SWingAPI && window.SWingAPI.display;
  if (!zoom) {
    // Keep the standard W2IN pointer UI.
  }
</script>
```

`SWingAPI.isAvailable` only says that the bridge object exists. Check
`describe()` and the returned `permissions.approved` before showing extension
controls. An unsupported Runtime simply has no `SWingAPI`; the standard W2IN
SDK and pointer operation must continue.

The bridge object is `window.SWingNative.post(json)`. The SDK wraps the fixed
JSON contract; hand-written clients may use the same contract directly.

## 4. Methods

| Method | Permission | Parameters | Result |
| --- | --- | --- | --- |
| `describe` | none (active W2IN session required) | none | Runtime, contract version, methods, declared/approved permissions, scale limits |
| `display.zoomBy` | `swingrdp.display.zoom` | `factor`: number 0.5..2.0 | `{ "status": "accepted" }` |
| `display.panBy` | `swingrdp.display.zoom` | `dxRatio`, `dyRatio`: number -1.0..1.0 | `{ "status": "accepted" }` |
| `display.reset` | `swingrdp.display.zoom` | none | `{ "status": "accepted" }` |
| `display.getState` | `swingrdp.display.zoom` | none | Current applied state snapshot |
| `menu.open` | `swingrdp.menu.open` | none | Opens the host Input menu; `{ "status": "accepted" }` |
| `display.overlay.getState` | `swingrdp.display.overlay` | none | Host overlay decision, revision and bounds |
| `display.overlay.requestLayout` | `swingrdp.display.overlay` | `mode`: `auto`, `overlay` or `split`; optional `preferredInsetsCss`; optional `devicePixelRatio` | Host decision; `{ "status": "accepted" }` |
| `display.overlay.release` | `swingrdp.display.overlay` | none | Disables the overlay for the running Input |

### Coordinate system

- `zoomBy(factor)` multiplies the current local scale. Final scale is clamped
  to 1.0..5.0.
- `panBy(dxRatio, dyRatio)` is relative to the visible Display width/height.
  Positive `dx` moves the image right and positive `dy` moves it down.
- Zoom is focused on the remote cursor when its position is available, otherwise
  on the visible Display centre.
- `getState()` returns:

```json
{
  "scale": 2.0,
  "minScale": 1.0,
  "maxScale": 5.0,
  "atDefault": false,
  "visibleRect": { "left": 0.1, "top": 0.2, "width": 0.7, "height": 0.6 }
}
```

`visibleRect` is the visible part of the RDP image after clipping, normalized
to 0..1. It is a logical snapshot: it does not guarantee that a physical frame
has been presented, and it never returns image pixels, credentials, the host
name or another Input's state.

### Display overlay

The overlay is opt-in and initially landscape-only. The API contract is not
orientation-specific; unsupported orientation, a separating hinge, a small
window or a missing permission returns a state with `hostAvailable=false` or
`active=false` and a reason.

`display.overlay.getState` returns host pixel bounds:

```json
{
  "revision": 3,
  "mode": "overlay",
  "active": true,
  "userEnabled": true,
  "hostAvailable": true,
  "reason": null,
  "hostWidth": 2286,
  "hostHeight": 958,
  "displayBoundsPx": { "left": 251, "top": 105, "right": 1874, "bottom": 852 },
  "inputBoundsPx": { "left": 0, "top": 0, "right": 2286, "bottom": 958 },
  "videoBoundsPx": { "left": 251, "top": 105, "right": 1874, "bottom": 852 },
  "density": 2.625,
  "orientation": "landscape",
  "hinge": false
}
```

- `displayBoundsPx` is the Host-assigned Display pane.
- `videoBoundsPx` is the actual RDP image rectangle after zoom/pan.
- `inputBoundsPx` is the input WebView area.
- No image pixels or remote connection details are exposed.

`requestLayout` accepts a proposal, not a command. `preferredInsetsCss` is in
CSS pixels and `devicePixelRatio` converts it to host pixels. The Host clamps the
result to the minimum Display area and Control margins from the PR policy. Use
`overlay.toCss(rect)` in the SDK to convert a host rect to CSS pixels.

`SWingAPI.on('layout', callback)` receives `{ type: 'layout', state: ... }`
when the Host layout revision changes. If the resolved layout is unchanged,
the revision is not advanced and no layout event is emitted. The event is a
hint; `getState` remains authoritative. `requestLayout` and `release` return
acceptance, not physical frame completion.


## 5. Request and response

Request:

```json
{
  "v": "1.0",
  "method": "display.zoomBy",
  "requestId": "42",
  "params": { "factor": 1.1 }
}
```

Accepted response:

```json
{ "ok": true, "requestId": "42", "result": { "status": "accepted" } }
```

Error response:

```json
{
  "ok": false,
  "requestId": "42",
  "error": { "code": "PERMISSION_DENIED", "permission": "swingrdp.display.zoom" }
}
```

Messages are limited to 16 KiB of UTF-8. `requestId` is a string of 1..64
characters. Unknown fields, methods, versions, missing/extra parameters,
non-finite numbers and out-of-range values are rejected.

A change response means the request was accepted, not that the UI has already
applied it. Three states are distinct:

- **accepted**: the bridge authorized and queued the command;
- **applied**: `DisplayZoomController` has the new logical state, observable
  through `display.getState`;
- **presented**: the Surface/compositor has shown the frame. Beta.3 does not
  promise this and has no per-request completion notification.

`getState` is a state query, not a guarantee that a particular request
completed. Requests queued across a pause, menu, permission change, Input
switch or RDP target change are dropped.

### JSON Schema limits

`docs/schemas/SWingAPI.schema.json` validates the file shape, but these rules
are enforced by the Runtime implementation and documented here because JSON
Schema cannot express them:

- the 16 KiB UTF-8 declaration limit;
- the 16-permission limit across `required` and `optional` combined;
- duplicate JSON keys (the strict parser rejects them);
- duplicate permission IDs across both arrays;
- permission semantics, Runtime capability and the current approval state;
- the package integrity/verification record required before approval.


### Error codes

| Code | Meaning |
| --- | --- |
| `NOT_ACTIVE` | The standard W2IN session is not active/foreground. |
| `PERMISSION_NOT_DECLARED` | The method's permission is absent from `SWingAPI.json`. |
| `PERMISSION_DENIED` | The permission is declared but not currently approved. |
| `NOT_SUPPORTED` | Unknown method, unsupported contract version or no extension session. |
| `INVALID_ARGUMENT` | Malformed message or invalid parameter. |
| `STALE_SESSION` | The bridge belongs to an old Input/WebView generation. |
| `RATE_LIMITED` | The per-session call or pending-request limit was reached. |
| `origin_rejected` | Bridge call from a non-package origin. |
| `BRIDGE_ERROR` | The bridge or Runtime failed before a structured error. |

A revoked approval is reported as `PERMISSION_DENIED`; the caller must query
`describe()` again rather than assuming approval.

## 6. Security and compatibility

- Developer description, publisher and signing state are not a guarantee of
  safety. Confirm where the Input came from.
- The extension can only change local Display presentation. It cannot send RDP
  input, read the remote screen, access files or open network connections.
- A package may ship declarations for other Runtimes; SWingRDP ignores them.
- No W2IN permission is added or changed. Standard W2IN permissions are still
  required for standard operations.
- Contract `1.0` is the public SWingRDP-specific contract. Within the 1.x line,
  changes are additive. A breaking change requires a new contract version,
  migration notes and a deprecation period. The declaration path, permission
  meaning, API names, arguments, coordinate system and result shape are not
  silently changed.
- The W2IN Runtime Extension Design Guidance is informative. It does not make
  this API a W2IN standard API or a W2IN-certified API.
- Split GODAN 0.1.9 is a third-party Input that uses this contract. This is a
  usage precedent, not a conformance or security certification.
- Review and test requests: use the published document and SDK. Internal test
  fixtures are not third-party Inputs.

### Versioning and deprecation

- The extension contract version is independent of the W2IN specification,
  package format, protocol and product versions.
- Within contract `1.0`, new optional methods, fields or error details may be
  added. Existing names, required parameters, coordinate meanings and success
  shapes remain compatible.
- A breaking change gets a new contract version. The previous contract remains
  documented during a deprecation period, with migration notes and an
  announcement in the release notes.
- A Runtime capability may be removed only with the same deprecation process.
- Inputs should feature-detect and fall back to standard W2IN behavior; they
  must not assume every 1.x Runtime supports every optional addition.

## 7. Minimal example

```html
<script src="/__w2in/sdk.js"></script>
<script src="/__w2in/swing-api.js"></script>
<script>
  W2IN.whenReady().then(async () => {
    if (!window.SWingAPI) return;
    const info = await SWingAPI.describe();
    if (!info.permissions.approved.includes('swingrdp.display.zoom')) return;
    // Call from your own gesture detector; SWingRDP does not impose its
    // standard-Input gesture classifier on third-party Inputs.
    await SWingAPI.display.zoomBy(1.1);
    const state = await SWingAPI.display.getState();
    console.log(state.scale, state.visibleRect);
    if (info.permissions.approved.includes('swingrdp.menu.open')) {
      await SWingAPI.menu.open();
    }
  }).catch(console.warn);
</script>
```

For high-frequency gestures, remember the 30 calls/second budget. Accumulate
the intended factor and send it at a bounded rate; if a call returns
`RATE_LIMITED`, keep the accumulated factor for the next attempt instead of
dropping it:

```js
let pending = 1;
let timer = null;
function queueZoom(factor) {
  pending *= factor;
  if (timer) return;
  timer = setTimeout(async () => {
    timer = null;
    const send = pending;
    pending = 1;
    try {
      await SWingAPI.display.zoomBy(send);
    } catch (error) {
      pending *= send;
      if (error.code !== 'RATE_LIMITED') pending = 1;
    }
  }, 34);
}
```

