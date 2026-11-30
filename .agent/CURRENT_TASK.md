# Current Task

- **Issue:** [#246](https://github.com/garanj/drytoast/issues/246) — `refactor(runtime): unify ProfileRuntimeCoordinator to fix screen-off Geo/NFC race and fix DST alarm drift`
- **Branch:** `refactor/246-profile-runtime-coordinator-and-dst-alarms`
- **Status:** Verification & PR Gates

## Checklist
- [x] **TDD Red:** Add unit & integration tests covering:
  - `ACTION_SCREEN_OFF` (`DryToastAppContainer.reconcileDpcFromSettings()`) inside the 25m Geo exit hysteresis buffer with an active Geo+NFC companion latch (`DryToastRuntimeCoordinationTest`, `ProfileRuntimeCoordinatorTest`).
  - DST spring-forward (`23h` day), DST fall-back (`25h` day), spring-forward `02:30` gap, and `:59.999` minute-boundary atomic snapshot (`ScheduleHorizonCalculatorTest` & `AndroidScheduleAlarmSchedulerTest`).
  - Bounded `goAsync()` receiver timeout (`8_000L`), single alarm sync in `ScheduleAlarmReceiver`, and `DryToastProvisioningActivity` reconciliation on `container.backgroundScope`.
- [x] **TDD Green:**
  - Extract mutex-guarded `ProfileRuntimeCoordinator` in `:core` (`com.garan.drytoast.core.runtime.ProfileRuntimeCoordinator`), wire into `DryToastAppContainer`, `SearchViewModel`, `ScheduleAlarmReceiver`, `DryToastDeviceAdminReceiver`, `SettingsLockReceiver`, and `NfcTagDispatchActivity`.
  - Implement `ZonedDateTime`-based `ScheduleHorizonCalculator.findNextTransitionEpochMillis` and single-snapshot `AndroidScheduleAlarmScheduler`.
  - Add `withTimeoutOrNull(8_000L)` to `goAsync()` receivers, remove redundant pre-reconcile alarm sync in `ScheduleAlarmReceiver`, and run `DryToastProvisioningActivity` reconciliation on `container.backgroundScope`.
- [x] **Refactor & Gates:** Verify `./gradlew spotlessCheck test :app:compileReleaseKotlin`, verify zero `android.*` imports in `:core`, push branch, and open PR assigned to `garanj`.
