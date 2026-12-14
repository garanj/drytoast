# Current Task

- **Issue:** [#323](https://github.com/garanj/drytoast/issues/323) (`refactor(ui): decompose Profile & Trigger editor sheets, localize Profiles/Triggers across 10 locales, and add locale/clock/shortcut polish`)
- **Branch:** `refactor/323-sheets-split-i18n-and-locale-polish`
- **Status:** Ready for Review

## Checklist
- [x] Write TDD tests for warm-process locale refresh (`SearchViewModel`), `SearchItem.Shortcut` long-press App Info (`DryToastSearchSurface`), 12h/24h `DateFormat.is24HourFormat` (`DryToastTimeInputDialog`), and localized Profiles/Triggers rendering.
- [x] `BUG-11b` & `BUG-10a` & `BUG-10b`: Enable `SearchItem.Shortcut` long-press in `DryToastSearchSurface`, add lazy-safe `onLocaleChanged` to `SearchViewModel` / `SettingsViewModel` / `MainActivity`, and respect `DateFormat.is24HourFormat` in `DryToastTimeInputDialog`.
- [x] `DEBT-4`: Eliminate vestigial `ProfileEditorSheet` wrapper, split `TriggerEditorSheet.kt` (`909` LOC) + `DryToastTimeInputDialog.kt` and `ProfileRulesEditorSheet.kt` (`649` LOC) + `ProfileRuleComponents.kt` under `~600` LOC, and add them to `ArchitectureAndConfigGuardTest`.
- [x] `BUG-10c`: Extract all remaining hardcoded English strings in Profiles & Triggers into `values/strings.xml` and all 9 translated `values-*/strings.xml` files (`de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt-rBR`, `sv`).
- [x] Run full PR gates (`./gradlew spotlessCheck verifyArchitectureGuardrails lintRelease test`) and open PR assigned to `garanj`.
