# Current Task

- **Issues:**
  - [#248](https://github.com/garanj/drytoast/issues/248) — `fix(ui): fix portrait IME Home clock collapse, bottom-sheet nav-bar clipping, and 2-pane ConfigureApps back-stack`
  - [#249](https://github.com/garanj/drytoast/issues/249) — `fix(a11y): add TalkBack/Switch/keyboard actions on Friction & Home gestures and enforce 48dp touch targets`
- **Branch:** `fix/248-249-ui-insets-two-pane-and-accessibility`
- **Status:** PR Open / Awaiting Review

## Checklist
- [x] **TDD Red:** Write failing unit & Compose UI tests for:
  - Portrait IME height exclusion on `DryToastHomeCanvas` (`shouldUseCompactHomeHeader`) keeping `StandardHomeHeader` when portrait IME opens on `<= 800dp` phones, while compacting in landscape / `< 440dp` split-screen.
  - Bottom-sheet navigation-bar inset protection & scrollability (`CapabilityFaultBottomSheet` + settings/profile sheets).
  - `OnboardingScreen` Page 0 Back pass-through when `!isDefaultLauncher` (exiting `CATEGORY_LAUNCHER` task in `MainActivity`), while staying non-finishing when `isDefaultLauncher == true` or on Page `> 0`, plus Page 3 IME padding.
  - Two-pane `ConfigureApps(profileId = null)` back-stack normalization and preserved filter/expanded-row state across `Compact <-> Expanded` fold/unfold transitions.
  - Assistive-tech accessibility actions (`CustomAccessibilityAction`s, `SemanticsActions.OnClick`, hardware keyboard activation, polite live-region progress) on `DragSortSurface` and `CaretTracingSurface` preserving full step count and full timed duration without bypassing friction.
  - `SemanticsActions.OnLongClick` and `touchSlop` drag cancellation on `DryToastHomeScreen.customLongClickable`.
  - `>= 48.dp × 48.dp` touch targets enforced via `assertAllInteractiveNodesAtLeast48dp()` and `boundsInRoot` assertions across Home, Search, Friction (`DragSortSurface`, `CaretTracingSurface`, `TypedIntentionSurface`), and Onboarding screens.
- [x] **TDD Green:** Implement fixes across `:app` UI & `MainActivity`.
- [x] **Refactor & Gates:** Verify `./gradlew spotlessCheck test :app:compileReleaseKotlin`, visually inspect updated Roborazzi goldens, push branch, and open PR (`Closes #248`, `Closes #249`) assigned to `garanj`.
