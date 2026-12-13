# Current Task

- **Issue:** [#317](https://github.com/garanj/drytoast/issues/317) (`fix(schedule): support continuous All-Day schedule windows and suppress no-op midnight alarms`)
- **Branch:** `fix/317-all-day-schedule-windows`
- **Status:** Ready for Review

## Checklist
- [x] Write TDD Red `:core` tests across `ScheduleTriggerTest` (10,080-minute week sweeps), `ScheduleHorizonCalculatorTest` (single all-day, consecutive no-op midnight suppression, 7-day 24/7 `null` alarm suppression, DST weekends), and `CascadingResolutionEngineTest`.
- [x] Implement `TimeWindow.ALL_DAY`, `isAllDay`, `isFull24Hours`, `spansToNextDay` in `ScheduleTrigger.kt` and genuine state-transition boundary filtering in `ScheduleHorizonCalculator.kt` (TDD Green for `:core`).
- [x] Add persistence & backup wire-compatibility round-trip tests (`DataStoreSettingsWireCompatTest` & `ConfigBackupCodec`) for `TimeWindow.ALL_DAY` (`00:00 – 00:00`).
- [x] Extract `ScheduleEditorFields.kt` (`401` LOC, shrinking `TriggerTypeEditorFields.kt` from `810` -> `549` LOC), add localized M3 `"All day"` toggles (uniform + per-day) and non-midnight zero-duration validation in `TriggerEditorSheet.kt`, update `TriggerFormatting.kt`, and add Compose UI + formatting tests (`ScheduleAllDayEditorAndFormattingTest`).
- [x] Run full PR gates (`./gradlew spotlessCheck verifyArchitectureGuardrails lintRelease test`) and open PR assigned to `garanj`.
