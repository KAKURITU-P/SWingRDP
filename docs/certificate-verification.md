# Server certificate verification and trust

This document records the certificate verification backport from
`KAKURITU-P/WingRDP` v1.5.0 to SWingRDP. It is an engineering record, not a
security certification. WingRDP v1.5.0 itself has not completed native TLS
testing on a physical device, so it is not treated as unconditionally proven.

## Scope

- FreeRDP 3.34.2, the same native engine as WingRDP v1.5.0.
- SWingRDP's existing `ProfileStore`, `RdpController`, `DisplayActivity`,
  `SettingsActivity` and JNI session.
- Legacy TCP Input is a separate feature and is unchanged. "Legacy security"
  in this document means RDP Security without TLS, not Legacy TCP Input.

## Previous behavior (SWingRDP v1.1.0)

`wing_check_cert` used FreeRDP's `VerifyCertificateEx` string callback. It
accepted an exception when the callback host matched the requested host and a
pin stored in the connection preset matched. It did not independently check
the certificate name, validity period, endpoint normalization or parse errors.
Trust lived in `ProfileStore.Profile.fingerprint`, so editing a preset could
move a pin to a different endpoint.

## New behavior

FreeRDP's normal chain and hostname verification still runs first. A
certificate that validates against the system CA directory connects without a
dialog. `FreeRDP_IgnoreCertificate` and `FreeRDP_AutoAcceptCertificate` are
both off.

When normal verification fails, `VerifyX509Certificate` receives the PEM
certificate. SWingRDP parses it with OpenSSL and applies this policy:

| Condition | Result |
| --- | --- |
| Callback host/port differs from the requested server/port | Reject |
| Certificate expired, not yet valid, or validity unreadable | Reject |
| Redirect, gateway, or legacy RDP Security flag | Reject |
| Certificate cannot be parsed | Reject |
| Certificate name does not match the server | Standard verification fails; an explicitly confirmed endpoint pin may still be used |
| A saved SHA-256 matches and no hard failure applies | Accept this session only |
| No saved SHA-256, or a different SHA-256 | Reject and report details |

Accepting returns `2`, which tells FreeRDP to accept for this session only.
SWingRDP never writes FreeRDP's `known_hosts`.

The review dialog shows the endpoint, SHA-256, subject, issuer, validity
period, rejection reasons and, when present, the previously saved SHA-256.
When the certificate may be pinned, the dialog also requires the user to type
or paste the SHA-256 that was verified through a separate trusted channel.
The connect button stays disabled until that input normalizes to exactly the
displayed fingerprint. The displayed fingerprint is never copied into the
input automatically; the optional copy button only copies it to the clipboard.
The positive action is never available for a hard failure.

## Explicit pinning policy

Standard PKI verification remains authoritative. A pin is an exception for
one endpoint, not a global switch that disables name or time checks:

- A name mismatch is shown as a warning and can be pinned only after the
  independent SHA-256 confirmation. IP addresses, VPNs, Tailscale, aliases and
  servers whose certificate names a Windows computer name can therefore work.
- A self-signed certificate and a name mismatch may occur together; both are
  reported, and the same explicit confirmation applies.
- Expiry, not-yet-valid, unknown validity, unparsable certificates, missing
  SHA-256, endpoint mismatch, redirect/gateway verification and legacy RDP
  Security remain hard stops even when the pin matches.
- A changed certificate is never approved automatically. The old fingerprint
  is shown and the new one must be confirmed again.
- Trust is never moved to another endpoint by reusing the same certificate.

### Manual trust aid

The dialog can copy the displayed SHA-256 to the clipboard so it can be
pasted into the comparison field manually. The copy action is available only
after the user checks the risk acknowledgement ("using a trusted network such
as a VPN and understanding the risk of trusting an unverified certificate").
The checkbox resets every time the dialog opens, and the fingerprint is never
auto-filled.

This is a convenience for the manual-trust flow, not independent verification:
using a VPN does not prove the certificate is genuine, and copying the value
shown by the same dialog cannot confirm that value. Approval still requires the
comparison field to match the displayed fingerprint exactly, and trust is saved
only after a successful connection.


## Trust model

- **PKI first.** System-trusted certificates are not pinned and do not prompt.
- **Explicit exception second.** A pin can bypass an untrusted chain or a
  name mismatch after independent fingerprint confirmation. It never bypasses
  time, endpoint, redirect, gateway, legacy or parse failures.
- **Endpoint scoped.** Trust is stored for a normalized `host:port`, not for a
  preset. Editing or deleting a preset does not move or remove it.
- **Session scoped until success.** An approved pin is used for one retry and
  is written to the trust store only after that connection succeeds.
- **Change is visible.** A changed certificate shows the old and new SHA-256.
  The old entry is replaced only after the new connection succeeds.
- **Reject means abort.** Cancel, Back and dialog dismissal leave the
  connection stopped and never enter an automatic reconnect.
- **No implicit approval.** Activity recreation does not restore an approval.
- **Fail closed.** Malformed JSON, invalid fingerprints or ports, conflicting
  duplicate endpoint entries and unreadable records yield no trust.

## Storage and migration

Trust is stored in the app-private `wingrdp_certificate_trust` preferences as
validated JSON entries containing host, port, SHA-256, subject, issuer and a
timestamp. It contains no password or private key. It is not part of preset
storage, and the app has no preset backup feature that would move it between
devices.

Older pins in `ProfileStore` are imported once:

- a pin is keyed by the preset's normalized host and port;
- two presets for one endpoint with different pins import nothing;
- an existing endpoint entry is never replaced by an older preset pin;
- invalid pins, hosts or ports are skipped;
- the migration marker is set only after all writes succeed, so a deleted
  trust entry is not recreated on the next launch.

The preset fingerprint field remains in the encrypted profile JSON for data
compatibility, but it is no longer used to make trust decisions. An invalid
stored pin no longer makes the whole preset store unreadable.

`SettingsActivity` lists saved exceptions and can remove one or all of them.
Removal applies immediately, unlike the staged display settings.

## FreeRDP integration

- `instance->VerifyX509Certificate` replaces the old
  `VerifyCertificateEx` / `VerifyChangedCertificateEx` callbacks.
- `FreeRDP_ConfigPath` is `filesDir/freerdp-cert-config`, so an old
  `filesDir/.config/freerdp/certs/known_hosts` is not consulted. The old
  directory is left untouched.
- `SSL_CERT_DIR` points OpenSSL at
  `/system/etc/security/cacerts:/apex/com.android.conscrypt/cacerts` when it is
  not already set.
- `NlaSecurity` and `TlsSecurity` are enabled; `RdpSecurity` is disabled.
  SWingRDP v1.1.0 already had this setting.
- `AuthenticationLevel` is left at FreeRDP's default `2`.
  `CertificateAcceptedFingerprints`, `ExternalCertificateManagement`,
  `IgnoreCertificate` and `AutoAcceptCertificate` are not used to bypass
  verification.
- OpenSSL headers matching FreeRDP's OpenSSL are supplied as
  `OPENSSL_INCLUDE_DIR`. FreeRDP exports the OpenSSL symbols on Android, so no
  extra shared library is bundled.

## Bypass audit

Checked against the FreeRDP 3.34.2 source in
`H:\AIcoder\LGWingRDP\freerdp`:

- `tls.c: is_accepted()` checks a session `AcceptedCert` before the
  callback. The dedicated `ConfigPath` means no stale `known_hosts` entry can
  seed it, and the callback never returns `1`, so nothing is written.
- `tls.c: is_accepted_fingerprint()` is inert because
  `CertificateAcceptedFingerprints` is not set.
- `tls.c: match == 0` auto-accepts a known host. The same `ConfigPath`
  isolation keeps old entries out of that branch.
- `tls.c: IgnoreCertificate` and `AuthenticationLevel == 0` branches are not
  reachable: ignore is false and the authentication level is the default 2.
- `nego.c: nego_enable_rdp(settings->RdpSecurity)` is false, and a server that
  selects `PROTOCOL_RDP` sets `NEGO_STATE_FAIL` (`nego.c` negotiation response
  handling). RDP Security without TLS cannot be selected.
- `session_thread` aborts if `freerdp_connect()` reports success after the
  certificate callback rejected the server.

### Redirect and AcceptedCert reuse

`is_accepted()` uses different slots: `AcceptedCert` for a normal
connection, `RedirectionAcceptedCert` for a redirected one, and
`GatewayAcceptedCert` for a gateway. `accept_cert()` stores into the slot for
the current phase. A certificate accepted on the first connection is stored in
`AcceptedCert`; a later redirect reads `RedirectionAcceptedCert`, so it cannot
reuse that approval.

The only remaining reuse is within one session when an identical PEM was
already accepted in the *same* phase. SWingRDP's callback rejects every
redirect and gateway certificate, so `RedirectionAcceptedCert` and
`GatewayAcceptedCert` are never populated by this client. The persistent trust
store remains endpoint scoped. This was confirmed by source inspection only;
a live redirect server test is not available in this environment.

## Fail-closed connection lifecycle

1. `DisplayActivity` looks up the pin for the exact endpoint in
   `CertificateTrust` and passes it to `nativeConnect`.
2. The native callback rejects or accepts the certificate and records the
   details.
3. On rejection, the native session thread calls
   `onCertificateRejected(...)` and then `onDisconnected("certificate
   rejected: ...")`.
4. `RdpController` drops any pending reconnect and exposes the rejection to
   the UI only after the session is torn down.
5. Approving retries the same connection settings with the reviewed pin;
   cancelling does not retry.
6. A successful pinned connection records the trust entry. A failed one does
   not.

## Certificate dialog layout

The review dialog is bounded to the visible window instead of growing with its
content:

- Width is `min(frameWidth - 32dp, 640dp)` and height is
  `min(frameHeight * 0.92, 680dp)`.
- Certificate details, the name-mismatch warning, the fingerprint field and
  the match status live in a `BoundedScrollView`.
- The approve/cancel buttons stay in AlertDialog's button panel, outside the
  scroll area.
- The scroll height reserves title/button space scaled by the system font
  scale.
- The dialog window uses `SOFT_INPUT_ADJUST_RESIZE`; a global layout listener
  recomputes the bounds when the IME opens or the window changes.
- The fingerprint field uses `IME_FLAG_NO_EXTRACT_UI` so landscape does not
  open the full-screen editor.
- The name mismatch is explained once, next to the fingerprint field, instead
  of repeating a short reason in the reason list.

`CertificateDialogBounds` contains the pure sizing rules.

## Tests

JVM tests added:

- `CertificateTrustTest` covers host/port scoping, normalization, replacement,
  deletion, invalid input, write failure, malformed JSON, ignored malformed
  entries, conflicting duplicate pins and encode/decode round trips.
- `CertificateRejectionTest` covers explicit pinning for an untrusted chain
  and for a name mismatch (including self-signed + name mismatch), mandatory
  exact fingerprint confirmation, hard rejects (expiry, not yet valid,
  unknown time, redirect, gateway, legacy, endpoint mismatch, unparsed),
  invalid fingerprints, change detection and endpoint formatting.
- `CertificateTrustMigrationTest` covers preset-to-endpoint import,
  normalization, duplicate pins, conflicts with existing entries, write
  failure and invalid legacy data.
- `CertificateDialogBoundsTest` covers landscape, portrait, small windows,
  tiny frames, scroll limits and larger font scales.

The native callback path is compile-verified and linked against the FreeRDP
OpenSSL symbols. It has not been executed against a local TLS server or a real
RDP server on a device in this environment.

## Security limitations

- OpenSSL sees the Android system CA store, not user-installed Android CAs.
- The pin trusts one exact leaf certificate. Revocation and intermediate CA
  expiry are covered by the user's explicit decision rather than re-checked
  separately.
- Validity checks depend on the device clock.
- The trust store is protected by the Android app sandbox, not encrypted. It
  contains public fingerprints and endpoint names, not secrets.
- The current W2IN package format does not provide license information; this
  is unrelated to certificate trust.
- A real-device TLS test, redirect test, expired/name-mismatch test, old
  `known_hosts` bypass test and post-rejection reconnect test remain
  unverified.

## Build

The native library needs the OpenSSL headers used by FreeRDP:

```powershell
cmake -S app/src/main/cpp -B build/native -G Ninja `
  "-DCMAKE_MAKE_PROGRAM=$ninja" `
  "-DCMAKE_TOOLCHAIN_FILE=$ndk/build/cmake/android.toolchain.cmake" `
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-28 -DCMAKE_BUILD_TYPE=Release `
  "-DFREERDP_INSTALL_ROOT=$freerdpPrefix" `
  "-DOPENSSL_INCLUDE_DIR=$opensslInclude"
```

The review window uses the Activity's stable system-bar bounds. Android resizes its content for the IME. Closing the keyboard restores the scroll area without retaining the keyboard-sized window. Rotation retains the pending review but requires fresh comparison. Cancellation still discards it.
