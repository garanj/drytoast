# Current Task

- **Issue:** [#282](https://github.com/garanj/drytoast/issues/282) (`feat(console): offer optional standalone offline HTML console and clarify no-server lock/unlock`)
- **Branch:** `feat/282-offline-console-download`
- **Status:** Ready for Review

## Checklist
- [x] Add pure-JS HMAC-SHA256 fallback (for `file://` contexts without `crypto.subtle`) and calm optional offline console download banner to `site/console/index.html` and `site/console/hardening/index.html`.
- [x] Create `scripts/build_offline_console.py` to generate self-contained `site/console/drytoast-console.html` (both Settings Lock & Hardened Mode, inline `qrcode.js`, `webadb.bundle.js`, and embedded `provisioning-qr-payload.json`).
- [x] Add automated verification test confirming pure-JS HMAC-SHA256 matches `crypto.subtle` / `:core` `ChallengeCodeGenerator` and `drytoast-console.html` has zero external asset dependencies.
- [x] Update `.github/workflows/release.yml` to rebuild `site/console/drytoast-console.html` on release before Firebase Hosting deploy.
- [x] Update Android app copy in `app/src/main/res/values/strings.xml` to calmly clarify no-server local execution, optional offline copy, and ADB fallback.
- [x] Run `./gradlew spotlessCheck verifyArchitectureGuardrails test`, inspect goldens if affected, and open PR (`Closes #282`) assigned to `garanj`.
