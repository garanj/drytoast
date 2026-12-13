# Current Task

- **Issue:** [#319](https://github.com/garanj/drytoast/issues/319) (`fix(runtime): refresh warm headless Geo & NFC-companion location, register dynamic hardware receiver, and deduplicate package/DPC pipelines`)
- **Branch:** `fix/319-headless-geo-hardware-and-pipeline-dedup`
- **Status:** Ready for Review

## Checklist
- [x] Write TDD Red tests across `ProfileRuntimeCoordinatorTest` (`:core`), `AndroidPackageIndexSourceTest` (`:data`), and `DryToastRuntimeCoordinationTest` (`:app`).
- [x] `[8 / 13]` (`BUG-7`): Refresh location on warm-process companion `Geo + NFC` scans in `ProfileRuntimeCoordinator.processNfcTagScan`, pass `refreshLocationOnGeo = true` in `DryToastAppContainer.reconcileDpcFromSettings`, and start headless `locationSource.currentLocation` DPC observer in `DryToastAppContainer`.
- [x] `[9 / 13]` (`BUG-4`): Remove the 3 dead unexported implicit hardware actions from `AndroidManifest.xml` and register a dynamic process-scoped `RECEIVER_EXPORTED` hardware capability receiver (`MODE_CHANGED_ACTION`, `PROVIDERS_CHANGED_ACTION`, `ACTION_ADAPTER_STATE_CHANGED`) in `DryToastAppContainer`.
- [x] `[12 / 13]` (`DEBT-3`): Share `AndroidPackageIndexSource.observePackageChanges()` through a single upstream `LauncherApps.Callback` (`shareIn`) and pass `settingsSnapshot` into `AppAccessController.reconcileBlockedPackages` to eliminate redundant `getSettings()` reads.
- [x] Run full PR gates (`./gradlew spotlessCheck verifyArchitectureGuardrails lintRelease test`) and open PR assigned to `garanj`.
