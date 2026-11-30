# Current Task

- **Issue:** [#242](https://github.com/garanj/drytoast/issues/242) — `perf(memory): prevent eager getInstalledApps() +25MB PSS spike when BLOCK_ALL or GUARD_ALL profiles exist`
- **Branch:** `fix/242-prevent-eager-package-index-pss-spike`
- **Status:** Verification & PR Gates

## Checklist
- [x] **TDD Red:** Add `AndroidPackageIndexSourceTest` verifying `getInstalledComponents()` never touches `LauncherActivityInfo.getLabel()`, plus `LazyPackageIndexMemoryInvariantTest` verifying `SearchViewModel` and `DryToastAppContainer.reconcileDpcFromSettings()` (including `ACTION_SCREEN_OFF`) never call `getInstalledApps()` and only call `getInstalledComponents()` when a `BLOCK_ALL`/`GUARD_ALL` profile is currently active AND `isDeviceOwner()` is `true`.
- [x] **TDD Green:** Override `AndroidPackageIndexSource.getInstalledComponents()` without label resolution, and gate component enumeration in `SearchViewModel.reconcileWorkingSetLocked` and `DryToastAppContainer.reconcileDpcFromSettings` on `effectiveProfile.defaultAccess !is AppAccessState.Direct && appAccessController.isDeviceOwner()`.
- [x] **Refactor & Gates:** Verify `./gradlew spotlessCheck test :app:compileReleaseKotlin`, push branch, and open PR assigned to `garanj`.
