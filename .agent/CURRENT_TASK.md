# Current Task

- **Issue:** [#245](https://github.com/garanj/drytoast/issues/245) — `fix(data): fix API 29-30 crashes/dead paths in AndroidHapticEngine & AndroidLocationSource and remove unused alpha Room`
- **Branch:** `fix/245-api29-haptics-location-and-remove-room`
- **Status:** Verification & PR Gates

## Checklist
- [x] **Build & Dependency Cleanup:** Remove unused `androidx.room:*` (`2.7.0-alpha13`) and `ksp` from `gradle/libs.versions.toml`, `build.gradle.kts`, and `data/build.gradle.kts`, and wire Robolectric `android-all-instrumented` jars for SDK 29, 30, and 31 in `:data`.
- [x] **TDD Red:** Expand `AndroidHapticEngineTest` and `AndroidLocationSourceTest` to `@Config(sdk = [29, 30, 31, 34])` with tests covering API 30 `PRIMITIVE_THUD` guard, `areAllPrimitivesSupported` exception safety, `VibrationEffect.createPredefined` fallbacks on API 29–30, API 29 active location refresh + `LocationListenerCompat` default methods, `requestLocationUpdates` failure cleanup without listener count underflow or 5s wedge, and immediate cleanup when an API 31+ `maxUpdates = 1` fix is stale.
- [x] **TDD Green:** Fix `AndroidHapticEngine` and `AndroidLocationSource` to satisfy all multi-SDK tests cleanly.
- [x] **Refactor & Gates:** Verify `./gradlew spotlessCheck test :app:compileReleaseKotlin`, confirm `MultiInstanceInvalidationService` is absent from merged manifest, push branch, and open PR assigned to `garanj`.
