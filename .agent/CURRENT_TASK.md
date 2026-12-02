# Current Task

- **Issue:** [#275](https://github.com/garanj/drytoast/issues/275) — `feat(home): adaptive two-pane split layout on compact-height phone landscape`
- **Branch:** `feat/275-landscape-split-pane`
- **Status:** Ready for Review

## Checklist
- [x] **Red (`:app`):** Write unit and Compose UI tests in `DryToastHomeCanvasTest` and `HomeLandscapeSplitScreenTest` covering `shouldUseLandscapeSplitHomeLayout`, 2-pane spatial geometry (LTR & RTL), Left-Pane Dialer/Help placement, 7-item non-truncated `>= 48.dp` Quick Actions at `1.0x` + scrollable large `fontScale`, Left-Input / Right-Results active search above IME, and portrait/tablet/tabletop parity.
- [x] **Green (`:app`):** Implement `HomeLandscapeSplitLayout.kt`, factor `DryToastSearchSurface` into `DryToastSearchInputBar` + `DryToastSearchListPane`, wire `secondaryPaneContent` in `DryToastHomeCanvas` & `DryToastHomeScreen`, and tighten split-pane `QuickActionRow` to `48.dp` `titleLarge` touch targets.
- [x] **Goldens & Emulator Check:** Update `home_canvas_phone_landscape.png` (7 Quick Actions) + add `home_search_phone_landscape_ime.png`, visually inspect PNGs via `read_file`, and verify `DryToastSearchRotationInstrumentedTest` + `DryToastMasterDetailInstrumentedTest` on headless AVD.
- [x] **Full Quality Gates & PR:** Run `./gradlew spotlessCheck verifyArchitectureGuardrails lintRelease test :app:assembleRelease :app:compileDebugAndroidTestKotlin :benchmark:assemble`, push branch, and open PR (`Closes #275`) assigned to `garanj`.
