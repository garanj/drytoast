# Current Task

- **Issue:** [#331](https://github.com/garanj/drytoast/issues/331) (`Add reordering for quick actions`)
- **Branch:** `feat/331-reorder-quick-actions`
- **Status:** Ready for Review

## Checklist
- [x] TDD Red/Green `:core` (`BaseProfileSettings.withQuickActionMoved`, `SettingsRepository.moveQuickAction`, `SettingsRepository.setQuickActions`).
- [x] Shared `SettingsRepositoryContractTest` parity for atomic Quick Action reordering, normalization, reboot staging, and Settings Lock guard.
- [x] Localize `cd_move_quick_action_up` / `cd_move_quick_action_down` across all 10 locales (`values*`).
- [x] Wire accessible vector reorder controls (`DryToastIcons.KeyboardArrowUp` / `KeyboardArrowDown`, `48.dp` touch targets, `rotaryDetent()` haptics, deterministic `SettingsTestTags`) into `settingsQuickActionsSection` / `DryToastSettingsScreen` / `SettingsRoute`.
- [x] Add `SettingsViewModelTest` & `DryToastSettingsScreenTest` coverage, update affected Roborazzi goldens, and pass all acceptance gates (`spotlessCheck`, `verifyArchitectureGuardrails`, `lintRelease`, `test`).
- [x] Open PR (`Closes #331`) assigned to `garanj`.
