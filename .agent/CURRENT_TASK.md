# Current Task

- **Issue:** [#247](https://github.com/garanj/drytoast/issues/247) — `fix(settings,data): make SettingsRepository mutations atomic, isolate per-item JSON errors, and fix ConfigureApps clobber`
- **Branch:** `fix/247-atomic-settings-json-isolation-and-configure-apps`
- **Status:** Verification & PR Gates

## Checklist
- [x] **TDD Red:** Add unit tests in `AndroidSettingsRepositoryTest`, `SettingsViewModelTest`, and `ConfigureAppsScreenTest` covering:
  - Partial JSON corruption in `custom_profiles`, `saved_triggers`, `quick_actions`, `nfc_latches`, and `nfc_daily_usage` skipping individual malformed entries without wiping valid siblings.
  - Concurrent `SettingsViewModel` mutations across `GeneralSettings`, `BaseProfileSettings`, and `CustomProfile` preserving every update without read-modify-write clobbering.
  - Rapid sequential app assignment taps in `ConfigureAppsScreen` + `SettingsViewModel` with delayed/async state emissions never clobbering earlier or later taps.
- [x] **TDD Green:**
  - Add atomic `transformGeneralSettings`, `transformBaseProfile`, `transformCustomProfile`, `updateBaseAppAssignment`, and `updateCustomProfileAppAssignment` on `SettingsRepository` (`AndroidSettingsRepository` & `FakeSettingsRepository`) and migrate `SettingsViewModel` mutators.
  - Drive `ConfigureAppsScreen` directly from `initialAssignments` + `onUpdateAppAssignment` per-app delta callbacks without a duplicate `mutableStateMapOf`.
  - Isolate per-element `runCatching` inside each JSON array iteration in `AndroidSettingsRepository`.
  - Rethrow `CancellationException` in `MainActivity` backup export/import blocks.
- [x] **Refactor & Gates:** Verify `./gradlew spotlessCheck test :app:compileReleaseKotlin`, push branch, and open PR assigned to `garanj`.
