# Known Limitations

Updated 2026-12-18 (the old Phase-1 text here was stale). Migration
detail: `docs/NATIVE_PACKAGE_MIGRATION.md`.

- Migration status: the Kotlin/NDK/Vulkan native app
  (`apps/android-kotlin/`) is the only Android app in this repo; the
  old Capacitor/WebGL app (`apps/android/`) was removed 2026-12-18.
  Cut-over is **not** done: `applicationId` is still
  `com.gameverse.app.kotlin` (side-by-side install), the published
  `apk-latest` is not replaced by this repo, and dropping the suffix /
  replacing the release needs explicit owner approval + phone proof.
- Release signing is not configured (no keystore/signingConfig for the
  `release` build type; only debug/nonMinifiedRelease signing exists).
  Release keystore/credentials are an owner gate — never commit them.
- Version identity mismatch to fix before the next shipped build:
  Gradle `versionName = "0.3.0-native-session"` (versionCode 2) vs
  `AppConfig.APP_VERSION = "0.4.0"` and the native host banner. The
  settings build stamp shows the Gradle value.
- Voice is WebRTC mesh/STUN only (no TURN/SFU provisioned); strict-NAT
  pairs may fail. Two-client device verification is still pending.
- HTTPS App Links need `/.well-known/assetlinks.json` published on the
  website host; until then Android shows the app chooser.
- Package downloads fail closed on the pinned Ed25519 manifest
  signature (`REQUIRE_PACKAGE_SIGNATURE = true`); the in-package
  `.gvpkg` signature section is reserved/unused in format v2.0.
- FPS/polish on the owner's phone is the gate for the current local
  build; emulator/headless passes are not a substitute.
