# Current Task

- **Issue:** [#325](https://github.com/garanj/drytoast/issues/325) (`fix(stability): post-sweep regression fixes, defensive DataStore/DPC self-healing, and CI release migration gates`)
- **Branch:** `fix/325-stability-and-migration-gates`
- **Status:** Ready for Review

## Checklist
- [x] Write Red TDD unit tests across `:core`, `:data`, and `:app` for all 8 post-sweep regression fixes and 4 defensive DataStore/DPC self-healing hardenings.
- [x] Implement `:core` fix (`ProfileRuntimeCoordinator.processNfcTagScan` preserving screen-off Guarded lease alarm via `resolveExtraAlarmExpiryMillis`).
- [x] Implement `:data` fixes & persistence hardenings (`ReplaceFileCorruptionHandler`, coupled `CUSTOM_PROFILES` + `SAVED_TRIGGERS` writes and per-section `runCatching` barriers in `DataStoreSettingsMapper`, finite-`Double` validation in `DataStoreSettingsJsonCodec`, authoritative `AndroidPackageIndexSource` component cache lifecycle, `ACTION_SCREEN_ON` hook in `AndroidAntiMetricsRepository`, and `lastActiveLocationSample` retention in `AndroidLocationSource`).
- [x] Implement `:app` fixes & DPC self-healing (cold-start orphan OS-suspension sweep in `AndroidAppAccessController` + `DpcPolicyBridge`, non-keyguard wake `lastObservedScreenInteractive` reset + loop-free `startLocationLifecycleMonitor()` in `DryToastAppContainer`, `ConfigureAppsScreen` `isLoading` + active `ROLE_DIALER` filtering, and `HomeHelpBottomSheet` `rememberRestorableModalBottomSheetState()`).
- [x] Build Layer 1 CI Release Migration Suite (`v0.2.4`, `v0.4.0`, `v0.5.3` binary `.preferences_pb` & `.json` backup golden fixtures + `DataStoreReleaseMigrationTest`).
- [x] Build & locally verify Layer 2 Headless Emulator CI Upgrade Gate (`scripts/test-emulator-upgrade.sh` + `.github/workflows/ci.yml` integration).
- [x] Pass full PR acceptance gates (`./gradlew spotlessCheck verifyArchitectureGuardrails lintRelease test`) and open PR assigned to `garanj`.
