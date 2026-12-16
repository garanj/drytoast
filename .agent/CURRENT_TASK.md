# Active Task: Prevent ModalBottomSheet Off-Screen Snap During Multi-Stage Foldable Unfold (#350)

- **Issue:** [#350](https://github.com/garanj/drytoast/issues/350)
- **Branch:** `fix/350-foldable-bottom-sheet-unfold`
- **Status:** Verification

## Scope
1. Diagnose exact cross-`ViewRootImpl` `ModalBottomSheetDialog` same-frame `0`-height -> full-height measure/layout race during multi-stage foldable transitions (`wm size` + `wm density`).
2. Add a deterministic Compose unit test (`triggerEditorSheet_recoversFromSameFrameZeroHeightDialogResizeRaceDuringUnfold`) in `ProfilesScreenTest` proving TDD Red -> Green and preserving legitimate Scrim dismissal.
3. Harden `rememberRestorableModalBottomSheetState()` so sheets stranded at `SheetValue.Hidden` by `updateAnchors()` without `confirmValueChange(SheetValue.Hidden)` automatically recover to `SheetValue.Expanded`.
4. Verify 10 consecutive green runs on `ci34phone` (`emulator-5554`) + full host gates (`spotlessCheck`, `verifyArchitectureGuardrails`, `lintRelease`, `test`).
