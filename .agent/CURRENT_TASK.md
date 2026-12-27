# Current Task: #387 - Update Play Store ASO Metadata Across All 10 Locales (v0.8.0)

- **Issue:** https://github.com/garanj/drytoast/issues/387
- **Branch:** `feat/387-localized-play-store-aso`
- **Status:** PR Ready for Review (`garanj`)

## Checklist
- [x] Validate localized Play SERP keywords and in-app localized feature terminology across all 10 locales (`en-US`, `de-DE`, `es-ES`, `fr-FR`, `it-IT`, `ja-JP`, `nl-NL`, `pl-PL`, `pt-BR`, `sv-SE`).
- [x] Write and programmatically validate `title.txt` (`<= 30`), `short_description.txt` (`<= 80`), and `full_description.txt` (`<= 4,000`) with zero em dashes across all 10 locales under `fastlane/metadata/android/`.
- [x] Verify static guardrails (`./gradlew spotlessCheck verifyArchitectureGuardrails`).
- [ ] Merge PR (`garanj`) and paste updated copy into Google Play Console.
