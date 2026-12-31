# Current Task

- **Issue:** #415 - ASO: refresh 7-slot Google Play phone screenshots for clearer conversion hierarchy and real NFC trigger
- **Branch:** `feat/415-play-store-phone-screenshots`
- **Status:** In progress

## Scope
1. Reorder and refine the 7 phone scenes in `PlayStoreAssetsScreenshotTest.kt` (`01_home_dark`, `02_configure_apps_aqua_dark`, `03_toaster_toast_light`, `04_profiles_dusk_dark` with a real `NfcTrigger`, `05_home_light_eink`, `06_search_sage_dark`, `07_appearance_toast_dark`).
2. Re-record the 7 phone PNGs in `docs/play-store/phone/` via Roborazzi and remove stale old-numbered PNGs.
3. Run a blind A/B evaluation with an independent subagent comparing the old and new 7-screenshot sets.
4. Pass `spotlessCheck`, `verifyArchitectureGuardrails`, `lintRelease`, and `./gradlew test`.
