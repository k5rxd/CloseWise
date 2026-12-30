# Architecture (v2.0.0)

CloseWise / KillApps Ultra 2.0.0 is built exclusively with **Java 17 and Android framework widgets** — zero AndroidX, Compose, Material, WebView, or 3D engine dependencies, yielding a **133 KB** signed release APK.

## Module Map (`app/src/main/java/com/kgr/killapps/`)

### Pure-Java Core (unit-tested on JVM)

| Class | Responsibility |
|---|---|
| `EngineStateMachine` | Explicit state machine (`IDLE → OPENING → VERIFYING_PAGE → WAITING_BUTTON → WAITING_CONFIRM → VERIFYING_STOPPED`) with immutable `sessionId` & `stepId` tokens, strict pre-tap target verification, dialog-origin proof, `FLAG_STOPPED` verification, and `DEFERRED_*` vs `FAILED_*` separation. |
| `NodeSnapshot` | Pure-Java representation of an accessibility window tree supporting Unicode normalization (NBSP, zero-width, bidi marks), exact normalized matching (immune to `"Force stop?"` dialog title traps), view-ID lookup, and dialog-bounds detection. |
| `SelectionModel` | Computes Home filter lists (`RECENT`, `ALL_NOT_STOPPED`, `CUSTOM`, `PROTECTED`, `SYSTEM`) and exact close targets. Guarantees search queries only filter displayed tiles and never alter close count `N`. |
| `RuleEvaluator` | Pure evaluator for suggestion-only rules (unlock, boot, timer, RAM threshold) enforcing the 30-minute cooldown and refusing to trigger while running or disconnected. |
| `BackupCodec` | Encodes/parses backup JSON (formats v1 & v2) with strict package-name regex validation, max payload size (`512 KB`), max list length (`2,000`), and allow-listed settings values. |

### Android Engine & Services

| Class | Responsibility |
|---|---|
| `ForceStopEngine` | Android runtime adapter for `EngineStateMachine`. Captures only Settings/`android` windows, resolves button & target strings in the **system locale**, launches App info via the BAL-exempt `AccessibilityService` context with `FLAG_ACTIVITY_NO_HISTORY | FLAG_ACTIVITY_NO_ANIMATION`, and drives the overlay strictly from engine events. |
| `KillAccessibilityService` | Minimal privacy-first service (`isAccessibilityTool="false"`, `flagReportViewIds | flagRetrieveInteractiveWindows`). Dynamically restricted to resolved Settings packages + `"android"`. Idle when no closing run is active. Hosts the A · Orbit `TYPE_ACCESSIBILITY_OVERLAY` (full-screen or compact bottom-card fallback). |
| `KillService` | Foreground service (`specialUse`) for user-initiated background runs (tile, widgets, shortcuts, notification) and suggestion-only rule notifications (`ACTION_USER_PRESENT` / `ACTION_POWER_CONNECTED`, `RECEIVER_NOT_EXPORTED`). |
| `KillRunner` | Shared selection computation, verified v2 history recording (backward-compatible with v1.1.0 entries), and failure-list management (`DEFERRED_*` never enters the Failed list). |
| `AppScanner` | Scans installed packages via `FLAG_STOPPED` (honest status — never claims "running"), optional `UsageStats` timestamps for the Recent filter, and real `ActivityManager.MemoryInfo`. |
| `EssentialApps` | Resolves Settings packages (via `ACTION_APPLICATION_DETAILS_SETTINGS` and `ACTION_SETTINGS`), launcher, default dialer, enabled keyboards/IMEs, and enabled accessibility services. Hard-protects critical packages and generates onboarding protection suggestions with plain reasons. |
| `AppInfoUtil` | Reads version metadata from `PackageInfo` and resolves target app labels in both the system locale and app locale. |
| `ServiceHealth` | Three-state accessibility health detector (`CONNECTED`, `ENABLED_NOT_CONNECTED`, `DISABLED`). |
| `Prefs` | On-device `SharedPreferences` preserving all 1.1.0 keys for seamless in-place upgrades. |
| `KillTileService`, `KillWidgetProvider`, `KillWidget2Provider`, `WidgetHelper`, `ShortcutActivity`, `BootReceiver` | Quick Settings tile, home widgets, pinned shortcuts, and boot-suggestion receiver (boot never auto-closes). |

### Native UI Layer (MIX = B · Daylight + A · Orbit)

| Class | Responsibility |
|---|---|
| `UltraApp` | Application lifecycle, locale wrapping (`system`/`en`/`bn`), theme switching, and API 26–36 edge-to-edge system bar inset helpers. |
| `ThemeTokens` | Light/Dark palette tokens with ≥ 4.5:1 WCAG contrast, zero-allocation Canvas backdrop (`Daylight` linear / `Orbit` cosmic radial), and Bengali-safe typography helpers. |
| `UiKit` | Reusable framework widgets (4dp grid, ≥ 48dp touch targets, thin memory bar, bottom sheet dialogs, TalkBack custom actions). |
| `OrbitClosingView` | Zero-allocation `Canvas` + `ValueAnimator` + `RadialGradient` closing & done view: breathing halo, glass orb, progress ring, up to 12 orbiting icons (overflow fed in), spiral pull-in on verified close, bounce-back `!` badge on fail/defer, amber warning state when 0 closed, pauses when hidden or in power-save, respects disabled animations. |
| `MainActivity` | Lazy-initialized single-activity UI: Home (4-col grid, 3-col at ≥160% font scale), Rules (Protected / Custom / Failed + Suggestion rules), History (grouped by day, app names, plain reasons, Retry), Settings, Onboarding & consent, App Sheet, Closing, Done, and predictive back support (`OnBackInvokedCallback` on API 33+). |
| `PickerActivity` | Multi-select app picker with protection reasons and search. |
| `LocaleFormat` | Locale-aware digits (`০–৯` in Bengali), byte units, durations, day headers, and time formatting. |

## Safety & Privacy Boundaries

```mermaid
flowchart LR
    A[User tap] --> B[SelectionModel<br/>exclude protected & self]
    B --> C[EngineStateMachine<br/>new session token]
    C --> D[Open App info<br/>Settings pkg only]
    D --> E[Verify fresh window<br/>+ exact system-locale label]
    E --> F[Tap Force stop]
    F --> G[Confirm ONLY dialog<br/>opened by our tap]
    G --> H[Verify FLAG_STOPPED]
    H --> I[Record verified result<br/>Closed / Failed / Deferred]
```

- **No silent force-stop:** every stop runs visibly through Android's own Settings → App info page after explicit consent.
- **No tap after Stop:** `cancel()` increments `sessionId` immediately, invalidating all queued ticks and callbacks.
- **No background auto-closing:** rules only post a notification; closing starts strictly on user tap.
- **Debug isolation:** `DebugKillReceiver` lives exclusively under `app/src/debug/` and is absent from release builds.
