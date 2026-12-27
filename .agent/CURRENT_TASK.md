# Current Task: #385 — Refresh Play Store & Website Image Assets + v0.8.0 Release Prep

- **Issue:** https://github.com/garanj/drytoast/issues/385
- **Branch:** `feat/385-v080-assets-and-release-prep`
- **Status:** PR Ready for Review (`garanj`)

## Checklist
- [x] Cycle `ThemeTint`, `HomeTypeface`, and `HomeTextAlignment` across Phone (7 reordered slots incl. Appearance Editor), Tablet (7"/10"), and Foldable Play Store screenshots in `PlayStoreAssetsScreenshotTest`.
- [x] Add `SiteImagesScreenshotTest` to render crisp 2x HiDPI `site/images/*.png` (including `appearance.png`).
- [x] Regenerate all Roborazzi Play Store & website assets and visually inspect them.
- [x] Sync refreshed screenshots into `fastlane/metadata/android/en-US/images/`, update `site/index.html`, `site/configuration.html`, `site/features.html`, `README.md`, and add `fastlane/metadata/android/en-US/changelogs/800.txt`.
- [x] Run `./gradlew spotlessCheck verifyArchitectureGuardrails test`.
- [ ] Merge PR (`garanj`), tag `v0.8.0`, and deploy `site/` to Firebase Hosting.
