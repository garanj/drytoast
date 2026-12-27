# Current Task

- **Issue:** #380 — `feat: live Appearance Editor, home screen typography/layout customisation, and subtle whole-app Instrument Tints (with per-Profile overrides)`
- **Branch:** `feat/380-appearance-editor-and-tints`
- **Status:** In Progress

## Plan
1. **`:core` Models & Resolution (TDD):**
   - Add `ThemeTint`, `HomeTextAlignment`, `HomeVerticalAnchor`, `HomeTextScale`, `HomeTypeface`, `HomeTextWeight` (pure Kotlin, zero `android.*` imports).
   - Add `AppearanceSettings` (or fields on `GeneralSettings`) + `showQuickActionNumbers: Boolean = true` + `homeTextItalic: Boolean = false` — all treated as immediate visual settings (like `themeMode`, never staged for reboot).
   - Add `FocusProfile.themeTintOverride: ThemeTint? = null` and helper to resolve effective `ThemeTint` across priority-ordered active profiles falling back to `GeneralSettings.themeTint`.
   - Update `SettingsRepository`, `SettingsStateReducer`, and `ConfigBackupDtos` (backwards-compatible).
2. **`:data` Persistence & Contract Parity:**
   - Persist all new appearance fields and `FocusProfile.themeTintOverride` in `DataStoreSettingsMapper` and `AndroidSettingsRepository` with atomic updates.
   - Update `FakeSettingsRepository` and `SettingsRepositoryContractTest`.
3. **`:app` Whole-App Subtle Tints (`Color.kt` / `Theme.kt`):**
   - Implement WCAG AAA (`>= 12:1`) Dark & Light `ColorScheme`s for all 6 `ThemeTint` values (`NEUTRAL`, `TOAST`, `AQUA`, `SAGE`, `AMBER`, `DUSK`).
   - Resolve active profile's `themeTintOverride` -> global `themeTint` in `MainActivity` / `DryToastTheme` so the entire app reflects the active tint seamlessly.
4. **`:app` Live Appearance Editor (`DryToastRoute.Appearance`) & Home Canvas:**
   - Update `DryToastHomeCanvas` to honour `alignment`, `verticalAnchor`, `textScale`, `typeface`, `textWeight`, `italic`, and `showQuickActionNumbers` (mirroring index numbers cleanly when `END`-aligned, never clamping OS `fontScale`).
   - Build `AppearanceEditorScreen` (pinned live `DryToastHomeCanvas` preview + 2-tab M3 `Colour` / `Type & Layout` control deck, `Reset` in `TopAppBar`, zero pinned Save button, `PRIMITIVE_TICK` haptics, structured `testTag`s).
   - Wire Settings -> Appearance navigation (compact + adaptive master-detail) and add optional Tint Override picker to Profile Detail editor.
5. **Verification:**
   - Unit tests, `SettingsRepositoryContractTest`, `ThemeContrastAndModeTest`, `DryToastHomeCanvasTest`, `AppearanceEditorScreenTest`, Roborazzi goldens, `./gradlew spotlessCheck verifyArchitectureGuardrails test lintRelease`.
