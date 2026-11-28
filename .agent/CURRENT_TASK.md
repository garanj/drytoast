# Current Task

- **Issue:** [#221](https://github.com/garanj/drytoast/issues/221) — `feat(home): show build version and Hardened Mode status Toast on 10 consecutive home canvas taps`
- **Branch:** `feat/221-home-diagnostic-tap-toast`
- **Status:** Ready for Verification & PR

## Checklist
- [x] TDD Red: Add `HomeTapDiagnosticsTest` covering 10 consecutive bare-canvas taps (`ShadowToast` version + Hardened Mode `Active` / `Not enabled`, counter reset after firing), intervening child tap reset (Dialer, Quick Action, Search bar), cadence timeout reset (`> 3,000ms`), and non-interference with 3-second Settings long-press and upward Search swipe.
- [x] TDD Green: Implement modular `HomeTapDiagnostics.kt`, localized diagnostic Toast strings in `strings.xml`, `SearchViewModel.isHardenedModeActive()`, and bare-canvas tap tracking in `DryToastHomeScreen.kt`.
- [x] Verify `./gradlew spotlessCheck --no-daemon`, `./gradlew test`, `:app:compileReleaseKotlin`, zero `android.*` imports in `:core`, and green GitHub Actions CI.
