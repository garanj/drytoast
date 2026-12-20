# Current Task

- **Issue:** [#360](https://github.com/garanj/drytoast/issues/360) (`feat(home): add discreet auto-expiring Day-7 footer rating callout (zero Play Core)`)
- **Branch:** `feat/360-home-rating-callout`
- **Status:** Ready for Review

## Checklist
- [x] Pure `:core` `RatingPromptState` & `RatingPromptReducer` (monotonic day tracking, hybrid Day-7 fast-track for existing pre-update installs, 3-day shown budget + permanent retirement on 4th day / Rate / `×`, defers behind Day-0 `HomeNextStepCallout` without burning budget, daily `floorMod(todayEpochDay, 4)` copy rotation).
- [x] Atomic `transformRatingPromptState` in `SettingsRepository`, `AndroidSettingsRepository` (5 primitive DataStore keys, diff-only writes), and `FakeSettingsRepository`, bypassing Settings Lock & Reboot-to-Apply and preserved across import/discard.
- [x] Process-scoped `RatingPromptController` with zero-IPC `MainActivity.onResume()` hot path, cached install metadata, and DST-safe `ZonedDateTime` midnight boundary.
- [x] Quiet monochrome `HomeRatingCallout` in `DryToastHomeScreen`'s `bottomBannerContent` slot (`market://` + HTTPS web fallback, zero Play Core, 10 locales, 48dp accessible touch targets).
- [x] 4-layer TDD matrix (`RatingPromptReducerTest`, `SettingsRepositoryContractTest`, `RatingPromptControllerTest`, `HomeRatingCalloutTest`, Dark + Light/E-Ink Roborazzi goldens, `ArchitectureAndConfigGuardTest`).
- [x] Full local PR gate passed (`./gradlew spotlessCheck verifyArchitectureGuardrails lintRelease test`) and PR opened assigned to `garanj`.
