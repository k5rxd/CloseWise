# Changelog

## 2.0.0 (2026-12-31) — Release Candidate

### Highlights
- **MIX Design System** — B · Daylight Home layout (large honest headline, real `MemoryInfo` bar, 4-column scrollable grid, one 66dp CTA, bottom nav) combined with A · Orbit closing & done experience (glass orb, progress ring, up to 12 orbiting app icons with spiral pull-in and recoil warning badge).
- **Zero-dependency Java 17** — framework widgets only (no AndroidX, Compose, Material, or WebView); signed release APK is **133 KB** (`136,160` bytes).
- **Pure-Java `EngineStateMachine`** — session/step tokens, exact system-locale target verification, dialog-origin proof, `FLAG_STOPPED` verification, immediate Stop guarantee, and `DEFERRED_*` vs `FAILED_*` separation.
- **Full-screen A · Orbit Accessibility Overlay** (`TYPE_ACCESSIBILITY_OVERLAY`) with compact bottom-card fallback and `isAccessibilityTool="false"`, restricted strictly to resolved Settings packages + `"android"` dialogs.
- **Complete English & Bengali (`bn`) localization** with plurals, Bengali numerals (`০–৯`), no all-caps/letter-spacing in Bengali, and 200% font-scale layout support.
- **Suggestion-only rules** — unlock, boot, timer, and RAM rules post user-tappable notifications only (30-minute cooldown, no polling).
- **Hardened security & backup** — `allowBackup="false"`, minimal exported components, immutable `PendingIntent`s, `RECEIVER_NOT_EXPORTED`, strict bounded JSON restore validation (`BackupCodec`), and debug-only `DebugKillReceiver`.
- **Upgrades in place** over KillApps Ultra `1.1.0` (`com.kgr.killapps`, `versionCode 2` → `3`) with all preferences and history preserved.

### Fixes over 1.1.0
1. Eliminated overlay/page mismatch during transitions by verifying fresh window + exact system-locale target label before every tap.
2. Added `flagRetrieveInteractiveWindows` and `ACTION_APPLICATION_DETAILS_SETTINGS` resolution to fix Settings-page detection (e.g., Chrome, 5G Only).
3. Recorded screen-off / locked-screen runs as `DEFERRED_LOCKED` instead of `FAILED`.
4. Hid "Grant" / "Turn on" buttons when permissions are already granted.
5. Kept close button count `N` strictly equal to unlocked apps in the active filter; search never alters selection.
6. Unified service recovery into a single clear banner card with accurate wording and Android 17 Advanced Protection / Restricted settings guidance.
7. Fixed Failed list empty text and moved Clear actions safely into overflow menus.
8. Displayed human-readable app names instead of raw package IDs in Rules, History, and Done summaries.
9. Replaced "Auto-close" wording with honest suggestion-rule wording.
10. Read app version dynamically from `PackageInfo` instead of hardcoded `1.0.0`.
11. Removed mixed English words from Bengali UI screens.

### Known notes
- Package ID is `com.kgr.killapps` (legacy `v1.1.0` repository tag used `com.closewise.app`).
- Verified on API 36 emulator (release) and Motorola Edge 50 Fusion (Android 16). API 26/30/34 emulators, Samsung/Xiaomi OEMs, and full 500-close stress run are marked NOT RUN.

## 1.1.0 (2026-10-01)
- Initial public release of CloseWise (`com.closewise.app`).
