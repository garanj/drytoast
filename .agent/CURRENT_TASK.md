# Current Task

- **Issue:** [#222](https://github.com/garanj/drytoast/issues/222) — `feat(home): add discreet toggleable Help button and offline quick-reference sheet on Home screen`
- **Branch:** `feat/222-home-help-button-sheet`
- **Status:** Ready for Verification & PR

## Checklist
- [x] TDD Red: Add unit & Compose tests across `:core` (`ConfigBackupCodecTest` round-trip + legacy backup default `showHelpIcon = true`), `:data` (`AndroidSettingsRepositoryTest` DataStore persistence + staged-reboot dirty/promotion), and `:app` (`SettingsViewModelTest`, `DryToastSettingsScreenTest`, and modular `HomeHelpBottomSheetTest` covering `HOME_HELP_BUTTON_TEST_TAG` `>= 48dp x 48dp`, Search/setting visibility, `StateRestorationTester` sheet survival, `891x390dp` landscape scrolling, documentation link callback, and `#221` 10-tap streak reset).
- [x] TDD Green: Add `GeneralSettings.showHelpIcon = true` (`:core`), `AndroidSettingsRepository` persistence (`:data`), `DryToastIcons.HelpOutline`, `HomeHelpBottomSheet.kt`, `DryToastHomeCanvas` / `DryToastHomeScreen` Help button, and *"Show help icon on launcher"* switch in `DryToastSettingsScreen` / `SettingsViewModel` / `MainActivity`.
- [x] Re-record and visually inspect (`read_file`) affected Roborazzi snapshots; verify `./gradlew spotlessCheck --no-daemon`, `./gradlew test`, `:app:compileReleaseKotlin`, zero `android.*` imports in `:core`, and green GitHub Actions CI.
