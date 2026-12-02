# FreeMOMO Android v1.0.0 Release

- Release date: 2026-12-03
- Version name: `1.0.0`
- Android version code: `100`
- Package ID: `org.freemomo.app`
- Minimum Android version: Android 8.0 (API 26)
- Build type: signed Release APK
- SHA-256: `63ee6ad2de34d913fa88cf4aa5827213ab47ec6716e44c46c3acdc84039365ed`

Install with Android Package Installer or run `adb install -r FreeMOMO-Android-v1.0.0.apk`.

The APK passed Gradle Release build and signature verification. On the Android emulator it installed as an update, launched, rendered the study card in light and dark themes, passed the active-recall/feedback UI flow, and displayed statistics charts with reference-style axis labels. The current automated suite passes 21 tests.

The matching signing key is local to `Android/signing/` and excluded from source control. Preserve it securely to sign future updates. The iOS directory is a placeholder and contains no iOS app.
