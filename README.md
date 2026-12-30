<div align="center">
  <img src="docs/images/closewise-icon.png" width="140" alt="CloseWise / KillApps Ultra icon" />
  <h1>CloseWise — KillApps Ultra 2.0.0</h1>
  <p><strong>A tiny, offline, privacy-first Android app for closing unlocked apps through Android's own App info controls.</strong></p>

  [![Version 2.0.0](https://img.shields.io/badge/Version-2.0.0-2143F5)](https://github.com/k5rxd/CloseWise/releases/latest)
  [![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B%20(API%2026--36)-0F9F6E?logo=android&logoColor=white)](https://developer.android.com/about/versions/oreo)
  [![Java 17](https://img.shields.io/badge/Java-17%20Framework--Only-6A52F0?logo=openjdk&logoColor=white)](https://openjdk.org/projects/jdk/17/)
  [![APK 133 KB](https://img.shields.io/badge/Release%20APK-133%20KB-0F9F6E)](https://github.com/k5rxd/CloseWise/releases/latest)
  [![Privacy: Offline](https://img.shields.io/badge/Privacy-No%20INTERNET-2143F5)](PRIVACY.md)
  [![License: MIT](https://img.shields.io/badge/License-MIT-0F9F6E.svg)](LICENSE)

  [Download v2.0.0 release](https://github.com/k5rxd/CloseWise/releases/latest) · [Changelog](CHANGELOG.md) · [Architecture](docs/ARCHITECTURE.md) · [Report an issue](https://github.com/k5rxd/CloseWise/issues)
</div>

<div align="center">
  <img src="docs/images/brand/closewise-cipher-hero.png" width="100%" alt="CloseWise privacy-first concept artwork" />
</div>

> **Release status:** `v2.0.0` is published as a **Release Candidate** (verified on API 36 emulator release builds and a real Motorola Edge 50 Fusion on Android 16). Older API emulators (26/30/34), Samsung/Xiaomi ROMs, and a 500-close stress run are marked **NOT RUN** in the [Verification](#verification) section below.
>
> **Package ID note:** The `v2.0.0` release uses application ID **`com.kgr.killapps`** (`versionCode = 3`, `versionName = 2.0.0`) and upgrades in place over KillApps Ultra `1.1.0` (`com.kgr.killapps`, `versionCode = 2`) while preserving all user data. The legacy `v1.1.0` tag in this repository used `com.closewise.app` and remains available under git tag [`v1.1.0`](https://github.com/k5rxd/CloseWise/releases/tag/v1.1.0).

---

## Overview

**KillApps Ultra 2.0.0** (hosted in `k5rxd/CloseWise`) is a complete **framework-only Java 17** rewrite — **no AndroidX, no Compose, no Material library, no WebView, no 3D engine**, producing a **133 KB (`136,160` bytes)** signed release APK.

Design direction: **MIX** — combining the clean **Daylight** Home layout (large headline, real memory bar, 4-column scrollable app grid, one 66dp CTA) with the **Orbit** closing/done experience (glass orb, progress ring, up to 12 orbiting app icons that spiral in on verified close or bounce back with a warning mark on fail/defer).

It requires **no root, no Shizuku, no ADB, no account, no ads, no trackers, and no `INTERNET` permission**.

## Screenshots (v2.0.0)

<div align="center">
  <img src="docs/images/v2/home-light-en.png" width="220" alt="Home screen (Light, English)" />
  &nbsp;
  <img src="docs/images/v2/home-dark-bn-real.png" width="220" alt="Home screen on real Motorola Edge 50 Fusion (Dark, Bengali)" />
  &nbsp;
  <img src="docs/images/v2/closing-orbit-bn.png" width="220" alt="A · Orbit closing overlay (Bengali)" />
  &nbsp;
  <img src="docs/images/v2/done-dark-bn.png" width="220" alt="Done summary screen (Dark, Bengali)" />
  <br/><br/>
  <img src="docs/images/v2/rules-dark-bn.png" width="220" alt="Rules tab (Dark, Bengali)" />
  &nbsp;
  <img src="docs/images/v2/history-dark-bn.png" width="220" alt="History tab grouped by day (Dark, Bengali)" />
  &nbsp;
  <img src="docs/images/v2/settings-dark-bn.png" width="220" alt="Settings screen (Dark, Bengali)" />
  &nbsp;
  <img src="docs/images/v2/app-sheet-light-en.png" width="220" alt="App options bottom sheet (Light, English)" />
  <br/><br/>
  <img src="docs/images/v2/onboarding-light-en.png" width="220" alt="Onboarding consent and protection suggestions" />
  &nbsp;
  <img src="docs/images/v2/service-off-light-en.png" width="220" alt="Service off state banner" />
  &nbsp;
  <img src="docs/images/v2/done-deferred-en.png" width="220" alt="Deferred screen-lock result" />
  &nbsp;
  <img src="docs/images/v2/home-200font-en.png" width="220" alt="200% font scale accessibility layout" />
</div>

## What's new in 2.0.0

- **Pure-Java `EngineStateMachine`** with immutable session & step tokens — stale callbacks are ignored and **0 taps ever happen after Stop**.
- **Strict target verification before every tap** — checks resolved Settings package, a fresh window/event after launch, and the **exact normalized target label** (resolved in the system locale, fixing mismatches when the app UI is Bengali and OS Settings is English).
- **Safe dialog confirmation** — only taps OK on a dialog opened by our own Force stop tap, and verifies `ApplicationInfo.FLAG_STOPPED` before counting `SUCCESS`.
- **Honest status accounting** — separates **Closed / Kept / Failed / Deferred**. Screen-off, keyguard lock, focus loss, and service disconnect are recorded as `DEFERRED_*` (never `FAILED_*`).
- **A · Orbit closing & done UI (`OrbitClosingView`)** — zero-allocation `onDraw`, glass orb with progress ring, breathing halo, up to 12 orbiting app icons (overflow feeds in automatically), spiral pull-in on verified close, recoil warning mark on fail/defer, pauses when hidden or in power-save mode, respects disabled system animations.
- **Full-screen `TYPE_ACCESSIBILITY_OVERLAY`** with compact bottom-card fallback and `isAccessibilityTool="false"`, scoped strictly to resolved Settings packages + `"android"` dialogs.
- **B · Daylight Home layout** — honest `"N apps can be closed"` headline (never claims "running"), real `ActivityManager.MemoryInfo` bar, 4-column scrollable grid (3-column at ≥160% font scale), tap to lock/unlock, long-press App Sheet (also exposed to TalkBack), compact Search & Filter (`Recent`, `All not stopped`, `Custom`, `Protected`, `System`). Search never changes the selected close count `N`.
- **Suggestion-only rules** — unlock, boot, timer, and RAM threshold rules **never auto-close apps**; they only post a user-tappable notification with a 30-minute cooldown and no polling.
- **Complete English & Bengali (`bn`) localization** — plurals, Bengali digits (`০–৯`), zero all-caps or letter-spacing in Bengali, verified at 200% font scale.
- **Hardened security & backup** — `allowBackup="false"`, minimal exported components, immutable `PendingIntent`s, `RECEIVER_NOT_EXPORTED`, strict bounded JSON backup validation (`BackupCodec`), `DebugKillReceiver` strictly debug-only, zero hardcoded secrets.
- **Fixes all 11 issues from 1.1.0**, including dynamic `PackageInfo` version reading, Settings-only window discovery (`flagRetrieveInteractiveWindows` + `ACTION_APPLICATION_DETAILS_SETTINGS`), single service-recovery banner, hiding "Grant" buttons for already-granted permissions, app names instead of raw package IDs in History/Rules, and separating Clear actions into overflow menus.

## Permissions

| Permission | Purpose | Required? |
|---|---|---|
| Accessibility service (`isAccessibilityTool="false"`) | Opens App info and activates **Force stop** + confirmation for apps you choose; idle otherwise | Required to close apps |
| `QUERY_ALL_PACKAGES` | Lists installed apps and checks `FLAG_STOPPED` | Required |
| `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_SPECIAL_USE` | Runs user-initiated background closes (tile/widget/shortcut) and optional quick-close notification | Optional feature |
| `POST_NOTIFICATIONS` | Shows progress, quick-close, and suggestion-only notifications (Android 13+) | Optional |
| `RECEIVE_BOOT_COMPLETED` | Restores optional quick-close notification or pending boot suggestion | Optional |
| Usage Access (special access) | Improves ordering for the **Recent** filter | Optional |

No `INTERNET`, contacts, location, camera, microphone, storage, advertising, or billing permission. See [PRIVACY.md](PRIVACY.md) and [SECURITY.md](SECURITY.md).

## Build from source

Requirements: **JDK 17**, **Android SDK Platform 36**, **Build Tools 36.0.0**.

```bash
git clone https://github.com/k5rxd/CloseWise.git
cd CloseWise
printf 'sdk.dir=/absolute/path/to/android-sdk\n' > local.properties

# Run all unit tests, lint (enforces zero errors & zero MissingTranslation), and build debug APK
./gradlew :app:testDebugUnitTest :app:testReleaseUnitTest :app:lintDebug :app:lintRelease :app:assembleDebug
```

To produce a signed release APK (signing keys are never committed), pass credentials via environment variables or `local.properties`:

```bash
export KILLAPPS_STORE_FILE=/path/to/release.keystore
export KILLAPPS_STORE_PASSWORD=...
export KILLAPPS_KEY_ALIAS=...
export KILLAPPS_KEY_PASSWORD=...
./gradlew :app:assembleRelease
```

The signed release APK is written to `app/build/outputs/apk/release/app-release.apk`.

## Verification

| Check / Gate | Result | Evidence |
|---|---|---|
| Java 17, framework-only (no AndroidX/Compose/Material/WebView) | **PASS** | `app/build.gradle` — test-only deps (`junit`, `org.json`) |
| `minSdk 26`, `compileSdk 36`, `targetSdk 36`, AGP `8.13.2` | **PASS** | `aapt2 dump badging` → `versionCode=3`, `versionName=2.0.0` |
| No `INTERNET` permission, no debug hooks in release | **PASS** | `aapt2 dump permissions` (5 perms, no `INTERNET`); `DebugKillReceiver` absent from release manifest |
| `isAccessibilityTool="false"` & Settings-only scope | **PASS** | `accessibility_service_config.xml` + `restrictToSettingsPackages()` |
| Release APK size ≤ 250 KB | **PASS** | **`136,160` bytes (133 KB)** |
| JVM Unit tests (state machine, node trees, selection, rules, hostile backups) | **PASS** | `:app:testDebugUnitTest` & `:app:testReleaseUnitTest` — **37/37 passed** |
| Lint + `MissingTranslation` check | **PASS** | `:app:lintRelease` — **0 errors**, **0 missing translations** |
| In-place upgrade 1.1.0 → 2.0.0 (`com.kgr.killapps`) | **PASS** | API 36 emulator: `killapps_ultra_prefs.xml` MD5 identical before/after |
| Live closing & Stop mid-run (full-screen Orbit overlay) | **PASS** | Emulator: **8/8 (100%)**; real Moto Edge 50 Fusion: **18/18 (100%, 0 wrong taps)**; Stop aborts in 4 ms with 0 follow-up taps |
| Screen-off / lock handling | **PASS** | Recorded `DEFERRED_LOCKED` (`0 Closed, 0 Failed, 5 Deferred`) |
| Visual QA (Light/Dark, EN/BN, 200% font, rotation) | **PASS** | Screenshots in `docs/images/v2/` |
| Janky frames < 5% (real device) | **PASS** | Motorola Edge 50 Fusion `dumpsys gfxinfo`: **1/141 = 0.71%** (`50th gpu: 1ms`, `90th gpu: 5ms`) |
| Per-app p95 ≤ 0.9 s (real device) | **PASS** | **p95 = 0.670 s** (`min = 0.431 s`) |
| Per-app p50 ≤ 0.45 s (real device) | **BORDERLINE** | **p50 = 0.471 s** across mixed rounds (warm round: 10 apps in 4.425 s = **0.442 s/app avg**) |
| Release cold start ≤ 350 ms | **FAIL (above target)** | Real Moto Edge 50 Fusion fresh release launch: `TotalTime: 722 ms` (`WaitTime: 755 ms`); debug: `708 ms` |
| Full 500-close real-device stress run | **NOT RUN** | Verified in 50-close batch (18 logcat-captured items, 0 failures) |
| Emulators API 26 / 30 / 34 & Samsung / Xiaomi ROMs | **NOT RUN** | Only API 36 system image was available locally |

## Known limitations

- Android forbids ordinary apps from silently force-stopping other apps; the Accessibility service must open System Settings → App info and tap Force stop.
- Some apps (such as Chrome or certain system services) may restart themselves immediately after being force-stopped. The engine only counts `FLAG_STOPPED`-verified stops as `SUCCESS`.
- Samsung (One UI), Xiaomi (HyperOS/MIUI), and Android 8/11/14 (API 26/30/34) have not been tested on-device yet.
- On Android 17+ or restricted sideload installs, **Advanced Protection** or **Restricted settings** may block the Accessibility service until allowed in App info.

## Documentation

- [Changelog](CHANGELOG.md)
- [Architecture](docs/ARCHITECTURE.md)
- [Privacy policy](PRIVACY.md)
- [Security policy](SECURITY.md)
- [Contributing](CONTRIBUTING.md)

## Author

Designed and developed by **Kazi Golam Rafsan** — [@k5rxd](https://github.com/k5rxd)

## License

Released under the [MIT License](LICENSE).
