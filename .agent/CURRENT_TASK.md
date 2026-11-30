# Current Task

- **Issue:** [#240](https://github.com/garanj/drytoast/issues/240) — `fix(core,search): allow Blocked and Guarded app launches during active Break-Glass sessions`
- **Branch:** `fix/240-break-glass-app-launch`
- **Status:** Ready for Review

## Checklist
- [x] **TDD Red:** Add comprehensive failing tests across `:core` (`CascadingResolutionEngineTest`), `:app` ViewModel (`SearchViewModelTest`), and `:app` Compose UI (`DryToastHomeScreenTest` covering Quick Action tap, Search Result tap, partial-query IME `Go` with `requireFullTypingOfGuardedApps = true`, `BLOCK_ALL` / `GUARD_ALL` custom profiles, early tap-off, and exact-millisecond expiry boundary).
- [x] **TDD Green:** Add `isBreakGlassActive: Boolean = false` to `CascadingResolutionEngine.resolveAppAccess` and wire `settings.isBreakGlassActive(nowEpochMillisProvider())` across `SearchViewModel` launch paths.
- [x] **Refactor & Gates:** Verify `./gradlew spotlessCheck test :app:compileReleaseKotlin`, zero `android.*` imports in `:core`, fix Step 7 tablet cold-start stale-`ActivityRecord` double-Activity recreation in `scripts/test-emulator-smoke.sh`, push branch, and verify green CI on PR #254.
