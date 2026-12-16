# Active Task: #299 PR3 — Managed App Restrictions DPC Reconciliation, Schema Reader & CI Probe (#348)

- **Issue:** [#348](https://github.com/garanj/drytoast/issues/348) (Sub-issue of [#299](https://github.com/garanj/drytoast/issues/299))
- **Branch:** `feat/348-app-restrictions-dpc`
- **Status:** In Review ([PR #349](https://github.com/garanj/drytoast/pull/349))

## Scope
1. Extend `DpcPolicyBridge` with `getApplicationRestrictions` / `setApplicationRestrictions`.
2. Add `DpcAppRestrictionsReconciler` (write-ahead `dpcRestrictedPackages`, OS read-back diffing, D4 denylist & Dialer/Self safety, `deactivateHardenedMode()` cleanup) and wire into `AndroidAppAccessController` + `FakeAppAccessController`.
3. Add `AndroidAppRestrictionSchemaSource` (`RestrictionsManager.getManifestRestrictions`, D4 filtering, `(packageName, longVersionCode)` caching) and wire into `DryToastAppContainer` + `LauncherApps.Callback` cache invalidation.
4. Wire `AppRestrictionResolver` + `appAccessController.reconcileAppRestrictions` into `ProfileRuntimeCoordinator` for foreground & headless reconciliation.
5. Add `res/xml/app_restrictions.xml` + `RestrictionsProbeReceiver` to `fixtures/dummy-app` and `DpcAppRestrictionsInstrumentedTest` (via `HardenedModeEmulatorTestSupport` in `:app:connectedDebugAndroidTest`).
