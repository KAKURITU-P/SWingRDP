# v1.4.1 Input UX changes and tutorial source record

## W2IN Box tutorial source

Checked repository: `KAKURITU-P/W2In`
Checked commit: `f804fb3db2ef40c7077df93fc6705f3d67fa5fda` (`origin/main` at the time)

Files checked:

- `app/src/main/java/dev/w2in/reference/MainActivity.kt`
- its embedded Japanese/English string maps

The existing W2IN Box onboarding is a text card on the management screen:

- shown when `onboarding_shown` is false;
- Japanese: "Android の戻る操作で、Input の切替や W2IN Box の設定を開くことができます。";
- English: "Use Android's Back action to switch Inputs or open W2IN Box settings.";
- an OK button sets `onboarding_shown`;
- a "Show the guide again" button clears it.

No animated left/right edge-swipe tutorial, dedicated layout, drawable or animation resource was found in the W2IN Box source or APK at that commit. The SWingRDP instruction asks for a visual user guide, so SWingRDP reused the W2IN Box text/intent and implemented the visual part with the host's existing colours and a small custom View. This is a documented adaptation, not a claim that W2IN Box contains the same animation.

## Built-in Input measurements

| Item | Before | After |
| --- | --- | --- |
| Top bar minimum height | 38dp | 28dp |
| Keyboard : Trackpad weight | 1.5 : 1.0 | 1.35 : 1.15 |
| Space above Trackpad | 8dp | 4dp |
| Click strip maximum | 48dp / 25% | 56dp / 28% |
| Left/right click dead zone | none | 4dp |

The bar is not exactly 50% of the old height; 28dp was chosen to keep an 11sp label readable and provide a usable horizontal tap target. The saved haptics preference remains in `wingrdp_pad_settings`.

## Settings placement

- The built-in Trackpad card in the Input menu has its own gear.
- The card body selects the Input; the gear opens built-in settings.
- The gear is present for the Trackpad card even when another Input is selected.
- Third-party W2IN cards are unchanged.
- Back from settings returns to the W2IN menu.

## SWingAPI menu.open

- Permission: `swingrdp.menu.open`
- SDK: `SWingAPI.menu.open()`
- Parameters: none
- Result: `{"status":"accepted"}`
- Uses the existing extension declaration, approval store, bridge origin check, session generation, epoch invalidation and rate limiter.
- The host rejects a call if the menu is already open, preventing repeated transitions.
- Opening the menu uses the existing held-input release and Input session suspension; it does not disconnect RDP.

## Automatic tutorial

- Preference: `interface/showW2inTutorial`, default `true`.
- Shown once per RDP session after a successful connection, for either built-in or third-party Input.
- The session flag is saved in Activity state so rotation/Activity recreation does not repeat it.
- A checkbox ("Do not show again") is unchecked initially and, when checked on dismissal, sets the preference to false.
- Manual viewing from the Input menu never changes the preference.
- Manual viewing closes the menu first and reopens it after dismissal.

## Unverified

- Real-device layout and touch targets
- Light/dark themes, portrait/landscape and Fold-equivalent layouts
- Menu transitions, card gear, tutorial return path
- Automatic display on the first real RDP connection and its persistence across app restarts/updates
- `menu.open` on a device, permission denial, rapid calls and session invalidation
- Regression of existing third-party Inputs, Activity recreation and Android 10-12L
