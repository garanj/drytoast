# Active Task: Home Footer Settings Icon & Long-Press Fix (#335)

- **Issue:** [#335](https://github.com/garanj/drytoast/issues/335)
- **Branch:** `feat/335-home-settings-icon-and-long-press`
- **Status:** In Progress

## Scope
1. Add `GeneralSettings.showSettingsIcon: Boolean = true` across `:core`, `ConfigBackupCodec`, `:data` (`DataStoreSettingsMapper` + `DataStoreSettingsJsonCodec`), and Settings UI toggle (`Show settings icon on launcher`).
2. Add a quiet monochrome Settings icon button (`HOME_SETTINGS_BUTTON_TEST_TAG`) to `HomeCanvasFooterBar` (bottom-left, balancing `?` on the bottom-right, hidden during active search/IME, respecting `isSettingsLocked`).
3. Fix `customLongClickable` in `DryToastHomeScreen` so recompositions mid-hold never cancel the gesture (`rememberUpdatedState(onLongClick)`, key `pointerInput` only on `longPressTimeoutMillis`), shorten `SETTINGS_LONG_PRESS_TIMEOUT_MS` from `3_000L` to `800L`, and fire `hapticEngine.rotaryDetent()` on trigger.
4. Update 10-locale `strings.xml`, contract/unit/UI tests, and Roborazzi goldens.
