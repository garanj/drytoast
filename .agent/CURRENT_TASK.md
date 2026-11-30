# Current Task

- **Issue:** [#241](https://github.com/garanj/drytoast/issues/241) — `fix(app): restore system Back on API 29-32 and prevent onNewIntent launcher self-destruct`
- **Branch:** `fix/241-back-navigation-and-onnewintent`
- **Status:** Verification & PR Gates

## Checklist
- [x] **TDD Red:** Add `MainActivityBackAndIntentLifecycleTest` covering API 29–32 `Activity.onBackPressed()` across Home/Search/Friction/Settings/Profiles/Onboarding, `CATEGORY_LAUNCHER` -> `ROLE_HOME` -> `onNewIntent(CATEGORY_HOME)` -> `onStop()` preservation, and AMS unmutated deep-link `Intent` + `savedInstanceState` restoration without re-firing `DisableHardenedMode` / `SettingsLock`.
- [x] **TDD Green:** Fix `MainActivity.onBackPressed()`, call `setIntent(intent)` + track Home-task promotion in `MainActivity.onNewIntent`, and persist consumed/pending deep-link state in `onSaveInstanceState`.
- [x] **Refactor & Gates:** Verify `./gradlew spotlessCheck test :app:compileReleaseKotlin`, push branch, and open PR assigned to `garanj`.
