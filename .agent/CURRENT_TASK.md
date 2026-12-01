# Current Task

- **Issue:** [#231](https://github.com/garanj/drytoast/issues/231) — `refactor(app): decompose large multi-screen UI files and extract NavDisplay graph from MainActivity`
- **Branch:** `refactor/231-decompose-ui-monoliths`
- **Status:** PR Open / Awaiting Review

## Checklist
- [x] **Seam 1 (`ui/friction/`):** Decompose `CaretTracingSurface.kt` (1,206 LOC) -> `CaretTracingSurface.kt` + `ToasterIsometricScene.kt` + `ToasterLoafGeometry.kt` + unit tests (`ToasterGeometryAndSceneTest.kt`).
- [x] **Seam 2 (`ui/home/`):** Decompose `DryToastHomeCanvas.kt` (907 LOC) -> `DryToastHomeCanvas.kt` + `HomeHeadersAndBadges.kt`, consolidate `ImeUtils.findActivity`, update `baseline-prof.txt`, and verify `DryToastHomeCanvasTest`.
- [x] **Seam 3 (`ui/settings/` Hardened & Challenge):** Decompose `HardenedModeScreen.kt` (1,306 LOC) -> `HardenedModeScreen.kt` + `SecurityChallengeScreens.kt` + `ChallengeVerificationSection.kt` + unit tests.
- [x] **Seam 4 (`ui/settings/` Settings & ConfigureApps):** Decompose `DryToastSettingsScreen.kt` (1,171 LOC) -> `DryToastSettingsScreen.kt` + `SettingsDialogsAndSheets.kt` + `SettingsComponents.kt`; decompose `ConfigureAppsScreen.kt` (852 LOC) -> `ConfigureAppsScreen.kt` (with `ConfigureAppsRoute`) + `ConfigureAppsRow.kt` + component tests.
- [x] **Seam 5 (`ui/settings/` Profiles):** Decompose `ProfilesScreen.kt` (921 LOC) -> `ProfilesScreen.kt` + `ProfilesDialogsAndSheets.kt`.
- [x] **Seam 6 (`MainActivity` + `DryToastRoute` + `DryToastNavHost` + `SettingsRoute`):** Extract `DryToastRoute.kt` (`com.garan.drytoast`), `ui/navigation/DryToastNavHost.kt` (scoping `currentLocation` to `Profiles`), and `ui/settings/SettingsRoute.kt`; update `ArchitectureAndConfigGuardTest.kt` (including modularity LOC budget guard) and add `DryToastNavHostIsolationTest.kt`.
- [x] **Full Quality Gates:** Run `./gradlew spotlessCheck verifyArchitectureGuardrails lintRelease test :app:assembleRelease :app:compileDebugAndroidTestKotlin :benchmark:assemble`, verify zero Roborazzi golden diffs, push branch, and open PR (`Closes #231`) assigned to `garanj`.
