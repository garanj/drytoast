# Current Task

- **Issue:** [#185](https://github.com/garanj/drytoast/issues/185) — `feat(ui): add optional Light / E-Ink theme mode (Dark default / Light / System)`
- **Branch:** `feat/185-light-eink-theme-mode`
- **Status:** Ready for Review

## Checklist
- [x] **Red (`:core`, `:data`, `:app`):** Add unit & contract tests covering `ThemeMode` defaults, immediate live application bypassing staged-reboot shadow, `ConfigBackupCodec` backup/restore round-trip & legacy fallback, WCAG AA contrast (`>= 4.5:1`) across `LightColorScheme` / `DarkColorScheme` / profile badges, and `DryToastSettingsScreen` segmented selector (`>= 48.dp` touch targets).
- [x] **Green (`:core`, `:data`, `:app`):** Implement `ThemeMode` (`DARK`, `LIGHT`, `SYSTEM`), wire immediate persistence + synchronous Frame-0 startup mirror in `AndroidSettingsRepository` & `FakeSettingsRepository`, add crisp Light / E-Ink `ColorScheme` + `ToasterSceneColors`, wire `MainActivity` live `uiMode` edge-to-edge system bar updates, and add the Material 3 `SingleChoiceSegmentedButtonRow` in `DryToastSettingsScreen`.
- [x] **Roborazzi & Quality Gates:** Record and visually inspect updated Settings goldens + new Light / E-Ink Roborazzi goldens (`home_canvas_light.png`, `search_results_light.png`, `settings_screen_light.png`, `caret_tracing_light.png`), run full `spotlessCheck`, `verifyArchitectureGuardrails`, `lintRelease`, `test`, `:app:assembleRelease`, `:app:compileDebugAndroidTestKotlin`, and `:benchmark:assemble`, and open PR (`Closes #185`) assigned to `garanj`.
