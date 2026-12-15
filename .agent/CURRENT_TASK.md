# Current Task

- **Issue:** [#332](https://github.com/garanj/drytoast/issues/332) (`feat(onboarding): Day-0 activation — Quick Actions onboarding step, quiet 3-day home setup callout, and debug deep link`)
- **Branch:** `feat/332-day0-activation`
- **Status:** Ready for Review

## Checklist
- [x] TDD Red/Green `:core` (`HomeSetupPromptKind`, `HomeSetupPromptResolver`, `OnboardingEssentialSuggester` excluding active Dialer, `GeneralSettings.onboardingCompletedAtEpochMillis` & `hasDismissedHomeSetupPrompt`, `SettingsStateReducer` & `SettingsRepository`).
- [x] Persist new runtime flags in `DataStoreSettingsMapper` / `AndroidSettingsRepository` + `FakeSettingsRepository`, verified via `SettingsRepositoryContractTest` (including upgrading-user migration non-annoyance invariant).
- [x] Condense onboarding to 5 pages (`01` Philosophy, `02` Intentional Friction, `03` Profiles & Safeguards, `04` Pin Daily Tools, `05` Set Default Launcher) with extracted `OnboardingQuickActionsPage.kt` and 10-locale translations.
- [x] Add quiet, hairline-separated, self-retiring `NEXT STEP` callout on Home (`HomeNextStepCallout.kt`) with 72h expiry, permanent `×` dismiss (`48.dp` touch target), and breadcrumbed Back navigation via `Settings` (`Home -> Settings -> Profiles`).
- [x] Add debug-only onboarding re-entry deep link (`drytoast://debug/onboarding` with optional `?page=<index>` & `?resetPrompt=true`) strictly in `app/src/debug/` + `src/release/` compile-time no-op stub.
- [x] Update unit, Compose UI, overflow, accessibility, and Roborazzi golden tests; pass `./gradlew spotlessCheck verifyArchitectureGuardrails lintRelease test`.
- [x] Open PR (`Closes #332`) assigned to `garanj`.
