# Session display, Back and Input gesture controls

These settings are implemented in the SWingRDP Android host. W2IN, its SDK,
manifest, package format, protocol and permission model are unchanged.

## Settings

| Setting | Storage | Default | Effect |
| --- | --- | --- | --- |
| Hide system bars during a session | `interface/immersiveSession` | `false` | Immersive Mode while connected |
| Back opens the Input menu | `interface/backPressMode` | `0` (once) | `0` = one press, `1` = two presses within 800 ms |
| Protect Input edge gestures | `interface/gestureExclusion` | `false` | Requests System Gesture Exclusion for Input edges |

They are independent. Fullscreen does not change the Back mode, and gesture
exclusion does not change either.

## Fullscreen

The connection screen and the Settings/management screens stay in normal
display. During a session the user can toggle Immersive Mode from the Input
menu's secondary actions; the existing Settings switch is the same preference.
Status and navigation bars are hidden with
`WindowInsetsController.hide(WindowInsets.Type.systemBars())` and transient
bars follow Android's swipe behavior. Hiding or showing the bars only changes
window insets: it does not stop, reconnect or resize the RDP session. The
existing `WorkspacePanes` layout and `fitDisplay()` aspect fitting handle the
changed area.

`hidePanel` (the Display/Input "Display only" mode) also hides the bars, as
before. Leaving the session always restores them.

## Back mode

`DoubleBackGate` is host-owned:

- first Back starts an 800 ms window and is consumed;
- a second Back inside the window opens the Input menu;
- a later Back starts a new window;
- the Input app cannot change or disable this.

Back still goes first to the IME if it is visible, and dialogs receive Back in
their own window. The gate resets on timeout, menu open/close, split changes,
Settings return, connection end, Activity pause and other screen transitions.

The 800 ms value is provisional and should be aligned with the W2IN Box input
design if it is exposed there. No W2IN change was made.

The app does not opt into the Predictive Back animation API. Back is handled by
the platform's classic dispatcher (`onBackPressed`) so the host can intercept it
for the Input menu and the two-press gate. IME and dialog priority remain the
platform's normal behavior.

## Input gesture exclusion

When enabled, `View.setSystemGestureExclusionRects` (Android 10 / API 29+; the
app's minSdk is 33) receives rectangles only for screen edges covered by the
logical Input pane:

- left edge if the Input pane touches the screen's left edge;
- right edge if it touches the right edge;
- both edges for a stacked Input pane;
- never the internal Display/Input split boundary;
- never the Display pane.

The geometry is in `InputGestureExclusion` and is refreshed from layout
changes (split ratio, rotation, Fold, window size), on resume and after Settings.
Rects are cleared on pause, connection end and when the Input pane is hidden.

Android limits exclusions to about 200dp per edge. A taller Input pane therefore
uses a centred 200dp band. The API is best-effort: three-button navigation has
no back gesture to exclude, some OEMs or system modes ignore the request, and
Immersive Mode may change how edges behave. No new permission, Accessibility
Service, root or ADB is used.

The Display pane keeps a route back to the session menu: Back opens the Input
menu during a split session, and the Display-only menu has an **Input menu**
item that restores the split if necessary and opens it.

## Tests

- `DoubleBackGateTest`: first/second press, boundary, timeout, reset, clock
  rollback.
- `InputGestureExclusionTest`: left/right/full-width panes, split boundary,
  200dp cap, short panes, invalid bounds.
- Existing Host and W2IN suites, Lint, Debug and Release builds.

## Unverified on a device

- Actual Back gesture behavior with two-press mode and Predictive Back.
- System Gesture Exclusion on gesture/three-button navigation, different OEMs,
  Fold states and Immersive Mode.
- Screen-edge flicks in a split-GODAN-style W2IN Input while exclusion is on.
- IME, dialog, background return, Activity recreation and held-input release.
- Fullscreen toggle with a live RDP session and Surface resize.
