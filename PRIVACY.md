# Privacy policy

**Effective date:** December 31, 2026

CloseWise / KillApps Ultra 2.0.0 operates entirely on your device.

## Data accessed

- **Installed app inventory (`QUERY_ALL_PACKAGES`)**: used to display app icons/names, group apps into filters, and check Android's `FLAG_STOPPED` flag.
- **Accessibility service (`isAccessibilityTool="false"`)**: dynamically restricted to resolved Android System Settings packages and `"android"` confirmation dialogs. It reads only Settings window content **during a user-initiated closing run** to verify the exact target app page, tap **Force stop**, and confirm OK. It is completely idle outside a closing run.
- **Usage Access (optional)**: if granted, reads recent foreground activity timestamps locally to sort the **Recent** filter.
- **Notifications (optional)**: if granted on Android 13+, posts closing progress, optional quick-close notification, and suggestion-only reminders.

## Data collection and transmission

The app does **not** collect, upload, sell, rent, share, or transmit any personal or diagnostic data. It has **no `INTERNET` permission**, no ads, no analytics, no billing, no telemetry, no account system, and no remote backend.

## Local storage & backups

Protected lists, Custom lists, Failed lists, run history, and preferences stay strictly in private on-device `SharedPreferences` (`android:allowBackup="false"`). Manual backup/restore uses Android's Storage Access Framework (`ACTION_CREATE_DOCUMENT` / `ACTION_OPEN_DOCUMENT`) only when you choose a file. Diagnostics are shared only if you manually tap **Share** in Settings.

## Contact

For privacy questions, open an issue at [github.com/k5rxd/CloseWise/issues](https://github.com/k5rxd/CloseWise/issues).
