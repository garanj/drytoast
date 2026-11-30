# Current Task

- **Issue:** [#253](https://github.com/garanj/drytoast/issues/253) — `test(data,app): add shared SettingsRepositoryContractTest, fix vacuous callback test, and cover DPC/NFC receivers`
- **Branch:** `fix/253-settings-contract-and-receiver-tests`
- **Status:** PR Open / Awaiting Review

## Checklist
- [x] **TDD Red:**
  - Create shared `SettingsRepositoryContractTest` executed against both `AndroidSettingsRepository` and `FakeSettingsRepository` covering legacy inline-trigger migration, profile priority sorting, single-emission atomic `updateGeneralSettings`, string/UID normalization, `bootCount` shadow promotion, and `NfcDailyUsage` validation & pruning.
  - Strengthen `AndroidPackageIndexSourceTest` (`observePackageChanges unregisters callback upon flow cancellation`) with real callback unregistration and post-cancellation suppression assertions.
  - Add `DryToastDeviceAdminReceiverTest` covering `DryToastDeviceAdminReceiver` (`onEnabled`, `onProfileProvisioningComplete`, `onDisabled`) and headless `NfcTagDispatchActivity` / `DryToastAppContainer.processBackgroundNfcTagScan` when no foreground `SearchViewModel` is active.
- [x] **TDD Green:** Align `FakeSettingsRepository` with `AndroidSettingsRepository` across all 6 parity invariants and harden `DryToastDeviceAdminReceiver` async receiver completion.
- [x] **Refactor & Quality Gates:** Verify `./gradlew spotlessCheck lintRelease test :app:assembleRelease :app:compileDebugAndroidTestKotlin :benchmark:assemble`, push branch, and open PR (`Closes #253`) assigned to `garanj`.
