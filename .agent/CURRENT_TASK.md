# Current Task

- **Issue:** #400 — Add Hindi (hi / hi-IN) in-app localization and Play Store listing
- **Branch:** `feat/400-hindi-localization`
- **Status:** In progress

## Scope
1. Add `app/src/main/res/values-hi/strings.xml` covering all 625 translatable strings and `typed_intention_phrases`.
2. Register `<locale android:name="hi" />` in `app/src/main/res/xml/locales_config.xml`.
3. Add `fastlane/metadata/android/hi-IN/{title.txt,short_description.txt,full_description.txt}`.
4. Independent subagent linguistic audit of Hindi UI & Play Store translations.
5. Verify XML validity, key/format-specifier parity, Spotless, guardrails, lintRelease, and JVM tests.
