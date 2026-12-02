# Current Task

- **Issue:** [#270](https://github.com/garanj/drytoast/issues/270) — `feat(search): unify launcher actions into search and drop colon syntax`
- **Branch:** `feat/270-unify-actions-into-search`
- **Status:** PR Open / Awaiting Review

## Checklist
- [x] **Red (`:core` & `:app`):** Write unit tests in `SearchEngineTest` and `SearchViewModelTest` for prefix-free unified action search, `Apps > Actions` equal-tier ranking, subsequence noise suppression on actions, and complete removal of `:` / `,` syntax.
- [x] **Green (`:core`):** Update `SearchEngine` to drop `:` / `,` special handling, suppress cross-word `SUBSEQUENCE` matches on `ActionCandidate`, and rank `SearchItem.App` ahead of `SearchItem.Action` within equal match sub-tiers.
- [x] **Green (`:app`):** Update `buildLauncherActions` keywords (`settings`, `wallpaper`, `feedback`), add `DryToastIcons.CommandPrompt` + `[ ACTION ]` keycap pill with adaptive `fontScale` layout in `DryToastSearchSurface`, and update Onboarding / Quick Reference strings & tests.
- [x] **Visual & Quality Gates:** Record and visually inspect new unified-action Roborazzi golden (`snapshotSearchSurfaceUnifiedActions`), run `./gradlew spotlessCheck verifyArchitectureGuardrails lintRelease test :app:assembleRelease :app:compileDebugAndroidTestKotlin :benchmark:assemble`, push branch, and open PR (`Closes #270`) assigned to `garanj`.
