# Active Task: #299 PR1 — Managed App Restrictions `:core` Engine (#344)

- **Issue:** [#344](https://github.com/garanj/drytoast/issues/344) (Sub-issue of [#299](https://github.com/garanj/drytoast/issues/299))
- **Branch:** `feat/344-app-restrictions-core`
- **Status:** In Progress

## Scope (Pure Kotlin `:core`, Zero `android.*` Imports)
1. Domain models (`SavedUrlList`, `RestrictionValue`, `RestrictionOverride`, `ResolvedRestrictionValue`, `AppRestrictionType`, `AppRestrictionDefinition`) & `AppRestrictionSchemaSource` port.
2. Hard aggregate caps (`AppRestrictionLimits`), package & key denylists (`AppRestrictionDenylist`, D4), and `UrlListPasteNormalizer`.
3. Pure `AppRestrictionResolver` (top-wins cascade, D1 coupled URL pair, D2 `ALLOW_ALL`, Break-Glass short-circuit, D5 `withoutUrlList`, 1,000-entry Chromium union cap).
4. Single shared `RestrictionsJson` (strict import mode + lenient storage mode).
5. Default no-op `reconcileAppRestrictions` on `AppAccessController`.
6. Comprehensive unit tests + 1,000-case seeded property/fuzz tests.
