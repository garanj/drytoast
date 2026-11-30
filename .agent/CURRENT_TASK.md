# Current Task

- **Issue:** [#244](https://github.com/garanj/drytoast/issues/244) — `fix(search,friction): replace KeyboardType.Password with KeyboardType.Text to unblock non-ASCII/CJK/Emoji apps`
- **Branch:** `fix/244-keyboard-type-text-for-non-ascii-apps`
- **Status:** Verification & PR Gates

## Checklist
- [x] **TDD Red:** Add unit tests in `TypedIntentionSessionTest`, `TypedIntentionSurfaceTest`, and `DryToastSearchInternationalInputTest` covering `KeyboardType.Text` (`autoCorrectEnabled = false`), CJK/Pinyin & Katakana IME composition, Arabic, accented Latin, surrogate-pair/ZWJ emoji graphemes, clipboard paste rejection, and TalkBack non-password phrase/progress semantics.
- [x] **TDD Green:** Switch `DryToastSearchSurface` and `TypedIntentionSurface` from `KeyboardType.Password` to `KeyboardType.Text`, upgrade `TypedIntentionSession` + `TypedIntentionSurface` to grapheme-cluster & IME-composition-aware matching, and expose clean TalkBack phrase/progress semantics on `TypedIntentionSurface`.
- [x] **Refactor & Gates:** Verify `./gradlew spotlessCheck test :app:compileReleaseKotlin`, push branch, and open PR assigned to `garanj`.
