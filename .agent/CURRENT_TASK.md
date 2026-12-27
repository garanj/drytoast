# Current Task

- **Issue:** #383 — `feat(ui): deduplicate theme selector, default anti-metrics & home dividers off, and remove idle 'Dry Toast' status text`
- **Branch:** `feat/383-home-visual-polish`
- **Status:** In Progress

## Scope
1. Remove duplicate Dark/Light/System selector from main `DryToastSettingsScreen` (keep exclusively inside `AppearanceEditorScreen`), and include Theme Mode in the Appearance nav row summary.
2. Default `GeneralSettings.showUnlocks` and `GeneralSettings.showRest` to `false`.
3. Remove idle `"Dry Toast"` status text when unlocks & rest are hidden (and Break-Glass is inactive).
4. Add `GeneralSettings.showHomeDividers: Boolean = false` toggle in Appearance -> Type & Layout (live preview + Home header & ambient search dividers), persisted in DataStore/backups and localized across all 10 locales.
