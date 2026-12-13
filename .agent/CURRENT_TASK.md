# Current Task

- **Issue:** [#309](https://github.com/garanj/drytoast/issues/309) (`fix(search): prevent mid-checkpoint Blocked transition bypass in SearchViewModel`)
- **Branch:** `fix/309-mid-checkpoint-blocked-transition`
- **Status:** Ready for Review

## Checklist
- [x] Write failing TDD unit tests (`SearchViewModelMidCheckpointBlockedTest`) covering reactive mid-checkpoint `Blocked` dismissal, delayed-alarm live-clock launch rejection (Standard + Hardened DPC + Shortcuts + timed Break-Glass/NFC expiry), mid-checkpoint package uninstall, and `ROLE_DIALER` allowlist safety.
- [x] Extract `SearchUiState.kt` from `SearchViewModel.kt` to keep `SearchViewModel.kt` cleanly under ~600 LOC.
- [x] Implement live reactive checkpoint dismissal + launch-time live-clock gatekeeper enforcement in `SearchViewModel.kt`.
- [x] Add real-emulator Hardened Mode (`DevicePolicyManager`) scenario in `DryToastHardenedModeEnforcementInstrumentedTest` and verify on `ci34phone`.
- [x] Run full PR gates (`./gradlew spotlessCheck verifyArchitectureGuardrails lintRelease test`) and open PR assigned to `garanj`.
