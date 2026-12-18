# GameVerse Android

The Android player app: the Kotlin/Jetpack Compose + NDK/Vulkan
native app (`apps/android-kotlin/`, gameplay in the APK, portrait
menus / landscape gameplay, protected Boy/Girl characters and
engine-controlled buttons). This is the only Android app version in
this repo — the old Capacitor/WebGL app (`apps/android/`) was removed
on 2026-12-18. Pre-split relative paths are preserved (`apps/`,
`packages/`, `engine/`) so relative imports work unchanged.


> **Source of truth (cutover done):** the split `GameVerse-*` repos are
> the source for their areas; deploy sources were repointed to them
> (verified 2026-12-17). The main `Gameverse` repo holds only
> docs/games/packages/scripts (pre-split tree at tag `monorepo-final`)
> and is not the live runtime or shipping source. Local edits in this
> checkout are not uploaded or deployed until the owner approves a
> publish; production deployment always needs that explicit approval.

## Modules (use only what you need)

Each module is versioned separately (SemVer + `<module>/v<version>`
tag; `modules.json`, `docs/VERSIONING.md`).

| Module | Path | What it does |
|---|---|---|
| android-kotlin | `apps/android-kotlin/` | Kotlin/Compose UI, JNI/Vulkan/AAudio bridge (the Android app) |
| shared-types | `packages/shared-types/` | Shared platform types/protocol constants |
| ts-engine | `engine/` | TypeScript engine modules used by the web runtime |
| game-runtime | `packages/game-runtime/` | Package runtime glue over ts-engine |
| asset-manager | `packages/asset-manager/` | Asset loading/caching policy |
| game-package | `packages/game-package/` | `.gvpkg` reading/validation (format v2) |
| game-sdk | `packages/game-sdk/` | Developer SDK surface game-package validates against |
| docs | `docs/` | Android architecture, area streaming, hybrid runtime |

External repos: **GameVerse-Engine** (native C++20 runtime consumed by
android-kotlin), **GameVerse-SDK** (package format/ABI),
**GameVerse-Backend** (the API this app talks to; no server code here),
**GameVerse-Web** (download page). See `docs/COMPATIBILITY.md`.

## Build and test

```sh
python3 tools/check_modules.py
npm install --ignore-scripts
npm run typecheck && npm test
```

APK builds run in CI (`.github/workflows/android-native-apk.yml` and
`.github/workflows/kotlin.yml`, debug APK as a workflow artifact).
A new APK is needed only for new engine capability; game content
publishes server-side as packages.

## Status / honest limits

Extracted from the GameVerse monorepo (2026-12-17); cutover is done
and this split repo is the Android source (see banner above). The Kotlin native
app is the only Android version kept here; the old Capacitor app was
deleted 2026-12-18. Release signing is not configured here. Game-content tests
(`packages/game-package/test/native-package.test.ts`, run via
`npm run test:games`) need a sibling `Gameverse/games/` checkout —
games are published packages, never
inbuilt in this repo, so they are excluded from `npm test`/CI here.
