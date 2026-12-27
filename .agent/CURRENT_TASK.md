# Current Task: Issue #379 — Prevent Soft Keyboard Re-Appearing After Typed Intention Completion

- **Issue:** https://github.com/garanj/drytoast/issues/379
- **Branch:** `fix/379-typed-intention-keyboard-flicker`
- **Status:** PR open for review by `garanj`

## Scope Delivered
- Kept `typedIntentionKeyboardOptions()` invariant (`ImeAction.None`) so completing a Typed Intention phrase never mutates `ImeOptions` or triggers Compose `CoreTextField`'s `DisposableEffect(imeOptions)` `StartInput` session restart (`showKeyboard = true`).
- Cleared focus (`focusManager.clearFocus(force = true)`), disabled post-completion focus/editing (`readOnly = isComplete`, `focusProperties { canFocus = !isComplete }`), and dismissed the window IME (`keyboardController?.hide()` + `ImeUtils.dismissIme`) upon non-embedded phrase completion while preserving TalkBack `"Phrase complete"` semantics and >= 48dp touch bounds.
- Gated initial/restored `LaunchedEffect(embedded, isComplete)` focus and background tap-to-focus on `!isComplete` (explicitly calling `keyboardController?.show()` on mid-phrase background taps so manually minimized keyboards recover cleanly).
- Added host JVM unit tests (`TypedIntentionSurfaceTest`) and a real-Gboard soft-keyboard touch instrumented regression test (`DryToastFrictionRotationInstrumentedTest`) covering phrase completion, a 1,000ms post-completion no-flicker settle window, post-completion background taps, and Portrait -> Landscape rotation.
