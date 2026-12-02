# Current Task

- **Issue:** [#269](https://github.com/garanj/drytoast/issues/269) — `feat(search): index static manifest app shortcuts in search and quick actions`
- **Branch:** `feat/269-static-app-shortcuts`
- **Status:** PR Open / Awaiting Review

## Checklist
- [x] **Red (`:core`):** Write unit tests in `SearchEngineTest`, `BaseProfileSettingsTest`, and `ConfigBackupCodecTest` for `AppShortcut`, `ShortcutSearchCandidate` (`query.length >= 2`, multi-word `app + verb` matching, parent-app Gatekeeper inheritance, `Apps > Actions > Shortcuts` ranking, zero auto-launch), `GeneralSettings.showAppShortcutsInSearch`, and Quick Action shortcut uniqueness/backup round-trip.
- [x] **Green (`:core`):** Implement `AppShortcut`, `InstalledApp` optional shortcut metadata (`shortcutId`, `parentAppLabel`, `quickActionKey`), `GeneralSettings.showAppShortcutsInSearch`, `PackageIndexSource.getStaticShortcuts()`, `SearchItem.Shortcut` + `ShortcutSearchCandidate` in `SearchEngine`, and `ConfigBackupCodec` round-trip.
- [x] **Red & Green (`:data` + Contract Parity):** Implement `AndroidPackageIndexSource.getStaticShortcuts()` (`FLAG_MATCH_MANIFEST` only, enabled check, multi-profile / quiet-mode fault tolerance, zero icon loading) + `AndroidPackageIndexSourceTest`; persist `showAppShortcutsInSearch` & shortcut Quick Actions in `AndroidSettingsRepository` + `FakeSettingsRepository` + `SettingsRepositoryContractTest`.
- [x] **Red & Green (`:app`):** Wire `AppLauncher.launchShortcut` (`AndroidAppLauncherTest`), `SearchViewModel` (lazy static shortcut indexing, `showAppShortcutsInSearch` toggle filtering, Guarded shortcut friction + Hardened DPC grace session, shortcut Quick Actions), `SettingsViewModel` / `DryToastSettingsScreen` / `AddQuickActionBottomSheet`, extract `SearchRows.kt` (`DryToastIcons.ShortcutArrow` + `APP NAME` / `APP NAME · GUARDED` provenance), and add UI + Roborazzi golden tests (`snapshotSearchSurfaceWithShortcuts`).
- [x] **Full Quality Gates:** Run `./gradlew spotlessCheck verifyArchitectureGuardrails lintRelease test :app:assembleRelease :app:compileDebugAndroidTestKotlin :benchmark:assemble`, inspect PNG goldens, push branch, and open PR (`Closes #269`) assigned to `garanj`.
