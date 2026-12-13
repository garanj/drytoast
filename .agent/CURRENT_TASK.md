# Current Task

- **Issue:** [#313](https://github.com/garanj/drytoast/issues/313) (`refactor(settings): unify SettingsNormalizer & SettingsStateReducer in :core and fix BUG-9 persistence drift`)
- **Branch:** `refactor/313-unified-settings-reducer`
- **Status:** Ready for Review

## Checklist
- [x] Write Layer 1 `DataStoreSettingsWireCompatTest` reproducing all 3 `BUG-9` persistence bugs + locking in v0.1–v0.3 DataStore preference keys and legacy JSON wire compatibility (TDD Red).
- [x] Implement pure-Kotlin `SettingsNormalizer` and `SettingsStateReducer` in `:core` (zero `android.*` imports) + `GeneralSettings.withRuntimeFlagsFrom` equality unification.
- [x] Write Layer 3 `:core` unit suites (`SettingsNormalizerTest` and `SettingsStateReducerTest`).
- [x] Extract `DataStoreSettingsMapper.kt` and `DataStoreSettingsJsonCodec.kt` from `AndroidSettingsRepository.kt` (all files < 600 LOC) and delegate both `AndroidSettingsRepository` and `FakeSettingsRepository` to `SettingsStateReducer`.
- [x] Write Layer 2 `SettingsRepositoryDifferentialFuzzTest` (50 seeds x 40 randomized multi-step mutations + cold uncached mapper reloads + physical `.preferences_pb` cold disk reloads + `ConfigBackupCodec` round-trips).
- [x] Run full PR gates (`./gradlew spotlessCheck verifyArchitectureGuardrails lintRelease test`) and open PR assigned to `garanj`.
