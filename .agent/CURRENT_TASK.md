# Active Task: #299 PR2 — Managed App Restrictions Persistence & Config Backup v2 (#346)

- **Issue:** [#346](https://github.com/garanj/drytoast/issues/346) (Sub-issue of [#299](https://github.com/garanj/drytoast/issues/299))
- **Branch:** `feat/346-app-restrictions-persistence`
- **Status:** In Progress

## Scope
1. Extend `:core` settings models (`BaseProfileSettings.appRestrictions`, `CustomProfile.appRestrictions`, `StagedSettingsSnapshot.savedUrlLists`, `DryToastSettings.savedUrlLists`, runtime-only `DryToastSettings.dpcRestrictedPackages`).
2. Add `saveUrlList`, atomic D5 `deleteUrlList`, and runtime-only `updateDpcRestrictedPackages` to `SettingsRepository`, `SettingsNormalizer`, and `SettingsStateReducer`.
3. Bump `ConfigBackupCodec` to schema v2 (D3): accept versions `1..2`, bind AES-GCM AAD to envelope version, expose `sourceVersion` on `ConfigImportResult.Success`, and validate `savedUrlLists` + `appRestrictions` via `RestrictionsJson` strict mode.
4. Persist `savedUrlLists`, `baseAppRestrictions`, and `dpcRestrictedPackages` under separate DataStore keys with per-key caches in `DataStoreSettingsMapper` and staged-shadow support in `DataStoreSettingsJsonCodec`.
5. Verify full parity via `StagedSettingsSnapshotParityTest`, `ConfigBackupCodecTest`, and shared `SettingsRepositoryContractTest` (`AndroidSettingsRepository` + `FakeSettingsRepository`).
