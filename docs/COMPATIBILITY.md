# Compatibility — GameVerse Android

- **GameVerse-Backend**: talks to the `gameverse-api` Worker over HTTPS
  (auth, discovery, package download with hash validation, cloud saves,
  multiplayer/voice signalling). API route or protocol changes are
  coordinated releases: backend keeps backward compatibility for the
  last shipped APK, because installed APKs update slowly. Game updates
  are re-enter-only behind the Resource loading bar, never mid-game.
- **GameVerse-Engine 0.1.0**: `apps/android-kotlin` consumes the native
  runtime (`platform/android`, `libgv_runtime.so`); packages declare a
  minimum engine version and newer packages are refused.
- **GameVerse-SDK 0.1.0**: `.gvpkg` format v2, host-import ABI v1.
  `packages/game-package` must stay byte-compatible with the SDK
  builder/reader and the backend publisher.
- **GameVerse-Web**: the website Download page links the APK; version
  shown there must match the shipped build stamp.
- Protected surface (not developer-changeable): default Boy/Girl
  characters, movement/animation, all control buttons.
