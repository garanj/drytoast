# Active Task: #299 PR4 — Managed App Restrictions UI, URL Lists Manager & v1 Import Notice (#352)

- **Issue:** [#352](https://github.com/garanj/drytoast/issues/352) (Sub-issue of [#299](https://github.com/garanj/drytoast/issues/299))
- **Branch:** `feat/352-app-restrictions-ui`
- **Status:** In Progress

## Scope
1. Navigation 3 routes (`DryToastRoute.ManagedApps`, `DryToastRoute.AppRestrictionEditor`, `DryToastRoute.UrlLists`) and Hardened-Mode-gated entry points in Settings & Profile App Assignment.
2. `ManagedAppsScreen` (lists installed apps declaring `APP_RESTRICTIONS` via `AppRestrictionSchemaSource`).
3. `AppRestrictionEditorScreen` (`COMMON`/`SET`/`ALL` filter chips, typed editors, coupled D1 `URLBlocklist`/`URLAllowlist` editor with 1,000-URL overflow indicator, Base vs Profile Inherit/Set/Clear semantics with D2 `ALLOW_ALL` notice).
4. `UrlListsScreen` & editor sheet (create/edit/delete `SavedUrlList` with `UrlListPasteNormalizer` bulk paste and D5 referencing-profile delete confirmation).
5. Config Backup v1 overwrite warning (D3) in `ConfigBackupSheets` / `SettingsViewModel`.
6. 10-locale string resources, ViewModel & Compose UI tests, and Roborazzi screenshot goldens.
