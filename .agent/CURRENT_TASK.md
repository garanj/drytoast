# Current Task

- **Issue:** [#315](https://github.com/garanj/drytoast/issues/315) (`refactor(settings): scope SettingsViewModel to Settings nav graph, wire Nav3 entryDecorators, and lazy-load app labels`)
- **Branch:** `refactor/315-lazy-settings-lifecycle`
- **Status:** Ready for Review

## Checklist
- [x] Write TDD Red lifecycle, decorator, and lazy-app-loading tests (`NavEntryViewModelStoreAndSettingsLifecycleTest`).
- [x] Expose `isSettingsLoaded` and `isSettingsLocked` on `SearchUiState` (already backed by `SearchViewModel`'s `settingsRepository.observeSettings()` collector) so `Home`, `Onboarding`, `DisableHardenedMode`, and `SettingsLock` require zero `SettingsViewModel`.
- [x] Implement `NavScopeViewModelStoreHolder` and `rememberViewModelStoreNavEntryDecorator` and wire `listOf(rememberSaveableStateHolderNavEntryDecorator(), rememberViewModelStoreNavEntryDecorator())` into `NavDisplay`.
- [x] Scope `SettingsViewModel` lazily to the Settings navigation hierarchy (`onCleared()` clearing `pendingEncryptedImportJson`, `pendingExportRequest`, and loaded app lists upon exiting Settings) and make foreign-APK label loading strictly lazy on app-picker surfaces (`ConfigureAppsRoute` + `"Add quick action"` sheet).
- [x] Update existing test assertions that reached into `activity.settingsViewModel` while on `Home`/`Onboarding`, run full PR gates (`./gradlew spotlessCheck verifyArchitectureGuardrails lintRelease test`), and open PR assigned to `garanj`.
