# Active Task: #299 PR0 — Prep for Managed App Restrictions (#340)

- **Issue:** [#340](https://github.com/garanj/drytoast/issues/340) (Sub-issue of [#299](https://github.com/garanj/drytoast/issues/299))
- **Branch:** `refactor/340-app-restrictions-prep`
- **Status:** In Progress

## Scope (Zero Behavior Change)
1. Refactor `DryToastSettings.hasSameConfigurationAs` to use `StagedSettingsSnapshot` data-class equality + add reflection-driven `StagedSettingsSnapshotParityTest` (P0-1 foundation).
2. Split `ConfigBackupCodec.kt` into `ConfigBackupCodec.kt`, `ConfigBackupCrypto.kt`, and `ConfigBackupDtos.kt`.
3. Extract `SettingsUiState.kt` from `SettingsViewModel.kt`.
4. Add shared `FakeAppAccessController` and `AppAccessControllerContractTest` executed against both `FakeAppAccessController` and `AndroidAppAccessController`.
