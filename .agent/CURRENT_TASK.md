# Current Task

- **Issue:** [#288](https://github.com/garanj/drytoast/issues/288) (`Add discreet Rate on Google Play button in Settings when Play Store is present`)
- **Branch:** `feat/288-rate-on-play-button`
- **Status:** Ready for Review

## Checklist
- [x] Write unit tests for `PlayStoreIntentFactory` (Play present, Play absent, non-Play `market://` handler ignored) and Compose UI visibility/click tests.
- [x] Implement `PlayStoreIntentFactory` (`market://details?id=...` targeted to `com.android.vending`).
- [x] Add discreet `Rate on Google Play` `TextButton` below `Feedback is a gift!` in `SettingsComponents.kt` (`showRateOnPlay`, `onRateOnPlay`, `SettingsTestTags.RATE_ON_PLAY_BUTTON`).
- [x] Wire `PlayStoreIntentFactory.isPlayStoreAvailable` and launch intent in `SettingsRoute` -> `DryToastSettingsScreen`.
- [x] Run `./gradlew spotlessCheck verifyArchitectureGuardrails :core:test :app:testDebugUnitTest`.
- [ ] Commit, push, and open PR (`Closes #288`) assigned to `garanj`.
