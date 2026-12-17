# Active Task: Skip Static Shortcuts Bound to Disabled Launcher Activity-Aliases (#355)

- **Issue:** [#355](https://github.com/garanj/drytoast/issues/355)
- **Branch:** `fix/355-ignore-disabled-alias-shortcuts`
- **Status:** In Progress

## Scope
1. Add TDD unit tests in `AndroidPackageIndexSourceTest` reproducing duplicate YouTube-style static shortcuts attached to disabled `<activity-alias>` components (and verifying `activity == null` still falls back to `primaryAppByPackage`).
2. Update `AndroidPackageIndexSource.getStaticShortcuts()` to require an exact match in `appsByExactComponent` when `shortcutInfo.activity != null`, skipping shortcuts bound to disabled/non-launcher aliases.
3. Verify `./gradlew spotlessCheck verifyArchitectureGuardrails lintRelease test`.
