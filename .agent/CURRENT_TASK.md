# Current Task

- **Issue:** [#251](https://github.com/garanj/drytoast/issues/251) — `fix(i18n,rtl): fix ConfigureApps enum leakage, RTL search/slot alignment, and respect OS 12/24h & locale date format`
- **Branch:** `fix/251-i18n-rtl-and-home-clock-formatting`
- **Status:** PR Open / Awaiting Review

## Checklist
- [x] **TDD Red:** Write failing unit tests covering:
  - `ConfigureAppsScreenTest`: localized `"Toaster Timer"` / `"Drag-to-Match"` subtitles instead of raw enum `"caret tracing"` / `"drag sort"`.
  - `ProfilesScreenTest`: localized `profile_default_rule_summary_*` on `ProfileCard` (both with and without per-app overrides).
  - `SearchViewModelTest`: dynamic `updateActions(...)` refreshing `:settings`, `:wallpaper`, and `:feedback` labels across locale changes.
  - `DryToastSearchInternationalInputTest`: RTL search cursor (`TextDirection.ContentOrLtr` + start-edge alignment), placeholder BiDi (`TextDirection.Content`), and 2-column `QuickActionRow` (`slotFormatted` separate from `item.label`).
  - `DryToastHomeCanvasTest`: OS 12/24-hour clock formatting (`DateFormat.is24HourFormat`) + locale date skeleton (`DateFormat.getBestDateTimePattern(locale, "EEEEMMMMd")`) reactive to `ACTION_TIME_CHANGED` and `LocalConfiguration`.
- [x] **TDD Green:** Implement fixes in `strings.xml`, `ConfigureAppsScreen.kt`, `ProfileCards.kt`, `SearchViewModel.kt`, `MainActivity.kt`, `DryToastSearchSurface.kt`, and `DryToastHomeCanvas.kt`.
- [x] **Visual & Quality Gates:** Record & visually inspect updated RTL/UI Roborazzi goldens (`search_results_rtl.png`, `home_canvas_rtl.png`, `configure_apps_*.png`), verify `./gradlew spotlessCheck lintRelease test :app:assembleRelease :benchmark:assemble`, push branch, and open PR (`Closes #251`) assigned to `garanj`.
