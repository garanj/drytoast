# Current Task

- **Issue:** [#354](https://github.com/garanj/drytoast/issues/354) (`Pre-0.7.0 hardening & review completion for Managed App Restrictions (#299)`)
- **Branch:** `fix/354-app-restrictions-hardening`
- **Status:** Ready for Review (All 10 remaining P1 findings resolved; closes #354)

## Checklist
- [x] P0 byte-cap & lenient truncation (merged in PR #358).
- [x] P1 #1: Reject non-`UrlListRefs` types on `COUPLED_URL_KEYS` in `RestrictionsJson.toDomain` & `AppRestrictionResolver`.
- [x] P1 #2: Drop orphaned `URLAllowlist` in `AppRestrictionResolver.removeUrlListFromProfile` when deleting a list empties `URLBlocklist` (`!blockAll`).
- [x] P1 #3: Retain already-restricted packages on transient `setApplicationRestrictions` update failure in `DpcAppRestrictionsReconciler`.
- [x] P1 #4: Offload suspending DPC Binder IPC methods in `AndroidAppAccessController` onto injected `ioDispatcher = Dispatchers.IO`.
- [x] P1 #5: Debounce `INTEGER`/`STRING` restriction text fields with local draft state + focus-loss/dispose flush (`AppRestrictionEditorComponents.kt`).
- [x] P1 #6: Guard unknown / not-yet-loaded `profileId` in `AppRestrictionEditorRoute` & `ManagedAppsRoute` (never silently mutate Base defaults).
- [x] P1 #7: Compute `isSubDetail = ... || trailingEntries.size > 1` in `AdaptiveSettingsLayout.kt` so `UrlLists` keeps its Back arrow in 2-pane mode.
- [x] P1 #8: Replace hardcoded English strings in `formatRestrictionSummary` with localized string resources across all 10 locales.
- [x] P1 #9: Extract `AppRestrictionEditorComponents.kt` (`AppRestrictionEditorScreen.kt` 826 → 574 LOC) and register all new UI files in `ArchitectureAndConfigGuardTest`.
- [x] P1 #10: Add `Role.Switch`, `Role.RadioButton`, and `Role.Checkbox` semantics + 48dp touch targets across restriction toggles & pickers.
- [x] Pass full local PR acceptance gate (`./gradlew spotlessCheck verifyArchitectureGuardrails lintRelease test`) and open PR assigned to `garanj`.
