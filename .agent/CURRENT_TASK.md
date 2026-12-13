# Current Task

- **Issue:** [#301](https://github.com/garanj/drytoast/issues/301) (`fix(settings): uninstall + reinstall silently deletes an app's Block/Guard rules and disables profiles (bypasses Require Reboot & Hardened Mode)`)
- **Branch:** `fix/301-preserve-rules-on-uninstall`
- **Status:** Ready for Review

## Checklist
- [x] Write comprehensive tests across `CascadingResolutionEngineTest`, `SettingsRepositoryContractTest`, `AndroidSettingsRepositoryTest`, `AndroidPackageIndexSourceTest`, `AndroidAppAccessControllerTest`, `SearchViewModelTest`, `SettingsViewModelTest`, `ConfigureAppsScreenTest`, and `DryToastRuntimeCoordinationTest`.
- [x] Preserve `appAssignments` and `CustomProfile.enabled` on uninstall/storage-unmount while continuing to prune `quickActions` only on genuine uninstall (`!isTemporaryUnavailable`).
- [x] Handle uninstalled & reinstalled packages in `AndroidAppAccessController` (`isPackageInstalled` + `isPackageSuspended` + `invalidatePackageCache`) without breaking the O(1) fast-path or skipping re-suspension on reinstall.
- [x] Register lightweight process-scoped `LauncherApps.Callback` in `DryToastAppContainer` for headless package install/remove reconciliation while preserving zero cold-boot app-list loading (`< 25 MB` PSS invariant).
- [x] Synthesize `"Not installed"` rows and activity-rename fallback/migration in `ConfigureAppsScreen` with 10-locale string parity.
- [x] Run full PR gates (`./gradlew spotlessCheck verifyArchitectureGuardrails lintRelease test`) and open PR assigned to `garanj`.
