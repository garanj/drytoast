# Current Task

- **Issue:** [#294](https://github.com/garanj/drytoast/issues/294) (`chore(release): add IzzyOnDroid / F-Droid Fastlane metadata and disable APK dependency blob`)
- **Branch:** `chore/294-izzyondroid-fastlane-metadata`
- **Status:** Ready for Review

## Checklist
- [x] Add `fastlane/metadata/android/en-US/` (`title.txt`, `short_description.txt`, `full_description.txt`, `changelogs/501.txt`, and phone/7-inch/10-inch screenshots).
- [x] Add `dependenciesInfo { includeInApk = false; includeInBundle = false }` to `app/build.gradle.kts` for clean IzzyOnDroid `APKCheck` & reproducible builds.
- [x] Add `fastlane/*` to `.github/workflows/ci.yml` non-Android skip list.
- [x] Validate Fastlane character limits, run `./gradlew spotlessCheck verifyArchitectureGuardrails`, and open PR (`Closes #294`) assigned to `garanj`.
