# Current Task

- **Issue:** [#305](https://github.com/garanj/drytoast/issues/305) (`fix(dpc): re-suspend expired Guarded sessions across screen lock and unlock without interrupting active foreground use`)
- **Branch:** `fix/305-guarded-grace-screen-lock`
- **Status:** Ready for Review

## Checklist
- [x] Write failing TDD unit tests covering `0 min` immediate handover expiry on screen-off & Home return, `> 0 min` non-interruptive active foreground use, screen-off lease expiry alarm scheduling & cancellation on early unlock, and `ACTION_USER_PRESENT` post-expiry re-suspension.
- [x] Extend `AppAccessController`, `AndroidAppAccessController`, `ProfileRuntimeCoordinator`, `AndroidAntiMetricsRepository`, `DryToastAppContainer`, `SearchViewModel`, and `DryToastHomeScreen` to implement screen-off/unlock Guarded lease reconciliation and `removeActiveAdmin` on `deactivateHardenedMode()`.
- [x] Fix two real-OS production bugs caught by emulator integration testing:
  - Initialize `startScreenLifecycleMonitor()` in `DryToastApplication.onCreate()` so `ACTION_SCREEN_OFF` / `ACTION_USER_PRESENT` are registered immediately on headless process starts before `MainActivity` opens.
  - Register `AndroidAntiMetricsRepository`'s `<protected-broadcast>` receiver with `ContextCompat.RECEIVER_EXPORTED` so Android 14+ does not drop `ACTION_USER_PRESENT` sent by `com.android.systemui` (`u0_a...`, non-1000 UID).
- [x] Add real Device Owner emulator instrumented test (`DryToastHardenedModeGraceInstrumentedTest`) and verify locally on headless `ci34phone` AVD over `/dev/kvm`.
- [x] Run full PR gates (`./gradlew spotlessCheck verifyArchitectureGuardrails lintRelease test`) and open PR assigned to `garanj`.
