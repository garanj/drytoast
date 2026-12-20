# Current Task: Issue #362 — 60-Second Quick Start Onboarding

- **Issue:** https://github.com/garanj/drytoast/issues/362
- **Branch:** `feat/362-quick-start-onboarding`
- **Status:** PR open for review by `garanj`

## Scope Delivered
- Condensed onboarding from 5 pages to 4 focused steps (`01 // PHILOSOPHY` → `02 // QUICK ACTIONS` → `03 // GUARD DISTRACTIONS` → `04 // ACTIVATION`).
- Added pure Kotlin `OnboardingDistractionSuggester` in `:core` (Tier 1 social/short-form, Tier 2 video/streaming, OS `ApplicationInfo.CATEGORY_GAME` via `PackageIndexSource.getGamePackageNames()`, hard exclusions for Dialer, messengers, browsers, shortcuts, and Step 2 pinned Quick Actions).
- Added M3 `OnboardingGuardDistractionsPage` (`Checkbox(onCheckedChange = null)` + `.toggleable(role = Role.Checkbox)`, `48.dp` touch targets, hairline filter bar, counter, Suggested + All Apps sections, Skip).
- Wired one-shot default pre-checking and atomic `transformBaseProfile` persistence in `SearchViewModel` so Back/Forward navigation preserves explicit user unticks and Dialer is never guarded.
- Localized all 8 new strings across all 10 locales, verified with `LocalizationOverflowTest`.
- Added unit, Compose UI, ViewModel persistence, and Dark + Light/E-Ink Roborazzi golden tests covering all, some, none, and Skip selections on both Step 2 and Step 3.
