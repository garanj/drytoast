# Current Task

- **Issue:** [#321](https://github.com/garanj/drytoast/issues/321) (`fix: enforce symmetric Break-Glass NFC tag collision checks and NFD Unicode Typed Intention completion`)
- **Branch:** `fix/321-nfc-collision-and-nfd-typed-intention`
- **Status:** Ready for Review

## Checklist
- [x] Write TDD Red tests in `ConfigBackupCodecTest` (`:core`), `ProfilesScreenTest` / `TriggerBreakGlassCollisionTest` (`:app`), and `TypedIntentionSurfaceTest` (`:app`).
- [x] `[10 / 13]` (`BUG-8`): Reject `general.breakGlassTagUid` collisions in `ConfigBackupCodec.decode(...)` and in `TriggerEditorSheet` / `ProfileRulesEditorSheet` / `ProfilesScreen` / `DryToastNavHost`.
- [x] `[11 / 13]` (`BUG-11a`): Fix NFD decomposed Unicode completion in `TypedIntentionSurface` (`matchedCount >= session.targetPhrase.length && session.isComplete`).
- [x] Run full PR gates (`./gradlew spotlessCheck verifyArchitectureGuardrails lintRelease test`) and open PR assigned to `garanj`.
