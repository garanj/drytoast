# Current Task

- **Issue:** [#303](https://github.com/garanj/drytoast/issues/303) (`fix(dpc): exempt active IMEs and accessibility services from package suspension and cap OS-refused retry churn`)
- **Branch:** `fix/303-dpc-ime-and-retry-guard`
- **Status:** Ready for Review

## Checklist
- [x] Write failing unit & Robolectric tests in `AndroidAppAccessControllerSystemSafetyTest` covering dynamic IME/Accessibility/Settings/Admin exemptions, mid-profile IME activation auto-unsuspend, transient vs permanent OS-refused retry cap restoring O(1) fast-path, and uncapped unsuspend safety retries.
- [x] Extract `DpcPolicyBridge` / `AndroidDpcPolicyBridge` into `DpcPolicyBridge.kt` (keeping `AndroidAppAccessController.kt` well below ~600 LOC) and implement `resolveProtectedSystemPackages()`.
- [x] Update `AndroidAppAccessController` fast-path invalidation, dynamic protected package exemptions, and bounded consecutive suspend-failure cache.
- [x] Run full PR gates (`./gradlew spotlessCheck verifyArchitectureGuardrails lintRelease test`) and open PR assigned to `garanj`.
