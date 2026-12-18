# Changelog

Per-module entries; tag `<module>/v<version>` (see docs/VERSIONING.md).

## Unreleased
- Production-readiness audit (local, no build): native gvpkg reader +
  TS package parser reject a claimed reserved signature section/
  unknown sections; stale KNOWN_LIMITATIONS replaced with current
  migration status (Capacitor removed, cut-over/signing still owner
  gates, versionName vs AppConfig mismatch noted).
- README cutover status corrected (split repos are source;
  monorepo is not the shipping source). check_modules synced
  byte-identical from canonical GameVerse-Tools copy.
- HUD press-and-drag camera (code only, not built yet): every HUD
  button (Run/Sit/Jump/Lie/context, chat/mic/speaker/settings,
  game-declared buttons) activates instantly on touch-down as
  before, and dragging the finger on across the screen without
  lifting also moves the camera with the same normalised deltas
  as a surface drag, while the button stays active until
  finger-up. Joystick excluded (its drag is movement); panel
  buttons unchanged. Device verification pending.
- Performance (code only, not built/released yet): persisted
  VkPipelineCache (header-validated disk blob in cache dir),
  frame-pacing gate enforcing target FPS + thermal cap
  (PowerManager listener, 45/30 FPS, quality untouched), opt-in
  Dynamic resolution (0.65x–1.0x, default OFF) and opt-in Auto
  graphics device tier (default OFF, never auto-Low), package +
  character/atlas loading on worker threads, zero-allocation
  kernel-effect drain + joystick draw. Resident map, High/Ultra
  quality and HUD rules unchanged. Swappy, ASTC/ETC2 texture
  compression and an OpenGL ES fallback are NOT included (see
  report); device FPS/thermal verification still pending.
- Removed the old Capacitor/WebGL Android app (`apps/android/`), its
  CI workflow and old-html check scripts; Kotlin native
  (`apps/android-kotlin/`) is now the only Android version. Boy/Girl
  rig+texture assets live in the Kotlin app assets.

## v0.1.0 — 2026-12-17 (initial extraction)
- android-app/v0.1.0 — Capacitor/WebGL player app (`apps/android/`),
  area-streaming runtime, protected characters/buttons.
- android-kotlin/v0.1.0 — Kotlin/Compose + NDK/Vulkan migration scaffold.
- shared-types/v0.1.0, ts-engine/v0.1.0, game-runtime/v0.1.0,
  asset-manager/v0.1.0, game-package/v0.1.0, game-sdk/v0.1.0 — runtime libraries copied
  with monorepo-relative paths preserved.
- CI: node typecheck/tests, debug APK artifact (no release publish),
  Kotlin assemble. Extracted locally; not published.
