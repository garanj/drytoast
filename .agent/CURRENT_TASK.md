# Current Task

- **Issue:** [#292](https://github.com/garanj/drytoast/issues/292) (`Localize app strings.xml (de, es, fr, it, ja, nl, pl, pt-BR, sv) with automated overflow verification`)
- **Branch:** `feat/292-app-localization`
- **Status:** Ready for Review

## Checklist
- [x] Add `res/xml/locales_config.xml` and wire `android:localeConfig` in `AndroidManifest.xml`.
- [x] Add localized `strings.xml` for 9 locales (`de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt-rBR`, `sv`).
- [x] Add static localization parity & length-budget guard test (`LocalizationParityGuardTest.kt`).
- [x] Add automated multi-locale Compose `TextLayoutResult` overflow, ellipsis, and viewport-clipping test across all 10 locales × 2 font scales (`1.0f`, `1.3f`) at `360dp` (`LocalizationOverflowTest.kt`).
- [x] Fix layout squeeze surfaced by the overflow test in `ConfigureAppsRow.kt` at `fontScale >= 1.3f` for German, Spanish, and Italian.
- [x] Run `./gradlew spotlessCheck verifyArchitectureGuardrails lintRelease :core:test :app:testDebugUnitTest`.
- [ ] Commit, push, and open PR (`Closes #292`) assigned to `garanj`.
