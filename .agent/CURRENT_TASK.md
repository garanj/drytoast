# Current Task

- **Issue:** #419 - feat(v0.8.5): Toaster default friction, onboarding preview/pre-select, starter profiles & repo hygiene
- **Branch:** `feat/419-v085-onboarding-and-repo-fixes`
- **Status:** Ready for PR review

## Scope
1. Switch fresh-install `defaultFriction` from `TYPED_INTENTION` to `CARET_TRACING` (`Toaster Timer`) in `:core` and `:data` while preserving persisted preferences.
2. Shorten Onboarding Step 1 (`01 // PHILOSOPHY`) across all 11 UI locales, render the isometric 8-slice Dualit Toaster illustration, and enable `Skip` on Step 1.
3. Pre-select up to 4 suggested essential tools on Step 2 (`02 // QUICK ACTIONS`), add a 11-locale Dialer note, and align `Quick Reference (?)` search copy to `"Swipe up or type..."`.
4. Add `"Preview Home first"` soft activation on Step 4 (`04 // ACTIVATION`) + Home default-launcher callout when `!isDefaultLauncher`.
5. Seed 3 disabled-by-default localized Starter Profiles (*Workday*, *Bedtime*, *Desk NFC Lock*) + reusable `SavedTrigger`s on fresh onboarding completion, keeping `HomeSetupPromptResolver` active until at least one profile is enabled.
6. Fix `README.md` hero screenshot paths, sync `fastlane` screenshots + `805.txt`, add `firebase.json` `hosting.predeploy` sync for `provisioning-qr-payload.json`, and update stale `"three seconds"`/`:settings` site copy.
7. Pass `spotlessCheck`, `verifyArchitectureGuardrails`, `lintRelease`, `./gradlew test`, and verify live onboarding video + starter profile screenshots on emulator.
