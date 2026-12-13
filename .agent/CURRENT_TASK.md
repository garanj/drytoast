# Current Task

- **Issue:** [#311](https://github.com/garanj/drytoast/issues/311) (`fix(settings): preserve sibling activity aliases & Guarded leases on component disable and promote boot shadow in removeApps`)
- **Branch:** `fix/311-remove-apps-alias-and-boot-shadow`
- **Status:** Ready for Review

## Checklist
- [x] Write failing TDD tests in `SettingsRepositoryContractTest`, `AndroidPackageIndexSourceTest`, and `SearchViewModelPackageAliasTest` reproducing `<activity-alias>` sibling Quick Action wiping, Guarded lease revocation on component disable, and post-reboot pre-`BOOT_COMPLETED` `STAGED_SHADOW` Quick Action resurrection.
- [x] Add `isPackageRemoved: Boolean = true` to `PackageChangeEvent.Removed` and emit `isPackageRemoved = false` on `onPackageChanged` component disables in `AndroidPackageIndexSource`.
- [x] Restrict package-wide Quick Action matching in `AndroidSettingsRepository.removeApps` and `FakeSettingsRepository.removeApps` strictly to `PACKAGE_LEVEL_ACTIVITY`, and call `promoteStagedShadowInPrefs(prefs)` on post-reboot `removeApps`.
- [x] Preserve active Guarded session leases and sibling Quick Actions on component-only `PackageChangeEvent.Removed` in `SearchViewModel`.
- [x] Run full PR gates (`./gradlew spotlessCheck verifyArchitectureGuardrails lintRelease test`) and open PR assigned to `garanj`.
