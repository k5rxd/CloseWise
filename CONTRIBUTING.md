# Contributing

Contributions that improve OEM compatibility, accessibility, reliability, privacy, localization (English/Bengali), or UI polish are welcome.

1. Fork the repository and create a focused branch.
2. Build with **JDK 17**, **Android SDK Platform 36**, and **Build Tools 36.0.0**.
3. Run all checks before opening a PR:
   ```bash
   ./gradlew :app:testDebugUnitTest :app:testReleaseUnitTest :app:lintDebug :app:lintRelease :app:assembleDebug
   ```
4. Test accessibility changes on disposable test apps (see `tools/testapps/build_testapps.sh`), never on essential system components.
5. Keep signing keys, `local.properties`, device dumps, APKs, and videos out of commits.
6. Ensure every new string exists in both `values/strings.xml` and `values-bn/strings.xml` (`MissingTranslation` fails the build).

Do not add `INTERNET` permission, analytics, ads, trackers, root requirements, AndroidX/Compose bloat, or copied third-party code/assets.
