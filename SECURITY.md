# Security policy

## Supported version

Security fixes are applied to the latest published release (`v2.0.0`).

## Reporting a vulnerability

Please do not disclose suspected vulnerabilities in a public issue. Use GitHub private vulnerability reporting when available, or contact the maintainer via [github.com/k5rxd](https://github.com/k5rxd).

Include the app version, Android version, device manufacturer, reproduction steps, impact, and relevant logs with secrets removed.

## Security design (v2.0.0)

- **Zero network access**: no `INTERNET` permission, no ads, no analytics, no remote config.
- **No privileged bypass**: no root, shell, Shizuku, or hidden force-stop API.
- **Explicit Accessibility scope**: `isAccessibilityTool="false"`, restricted dynamically to resolved Settings packages + `"android"` dialogs, idle outside active closing runs.
- **Strict state-machine invariants**:
  - Immutable session and step tokens invalidate stale callbacks; 0 taps after Stop.
  - Pre-tap verification checks Settings package, fresh window/event, and exact normalized target label.
  - Confirmation OK is tapped only inside a dialog opened by our own Force stop tap.
  - `FLAG_STOPPED` is verified before recording `SUCCESS`.
  - Screen-off, keyguard lock, focus loss, and service disconnect abort safely as `DEFERRED_*`.
- **Hard-protected packages**: self, home launcher, default dialer, enabled keyboards/IMEs, Settings, SystemUI, phone/telecom, and enabled accessibility services can never be targeted.
- **Android component hardening**: `android:allowBackup="false"`, minimal exported components, `ShortcutActivity` and `BootReceiver` non-exported, `PendingIntent.FLAG_IMMUTABLE` everywhere, `RECEIVER_NOT_EXPORTED` on runtime receivers.
- **Validated restore input**: `BackupCodec` enforces size limit (`512 KB`), entry limit (`2,000`), strict package-name regex, format check (`v1`/`v2`), and allow-listed preference values.
- **No secrets or debug hooks in release**: signing credentials are loaded from environment variables or `local.properties` (git-ignored). `DebugKillReceiver` resides strictly in `src/debug/` and is absent from release APKs.
- **R8 minification & resource shrinking** enabled on release builds.
