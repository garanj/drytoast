# Current Task

- **Issue:** [#307](https://github.com/garanj/drytoast/issues/307) (`test(dpc): comprehensive real-emulator Hardened Mode (Device Owner) integration test suite`)
- **Branch:** `feat/307-hardened-mode-emulator-suite`
- **Status:** Ready for Review

## Checklist
- [x] Add shared `HardenedModeEmulatorTestSupport` helper for real Device Owner provisioning, bundled `dummy-app.apk` installation, and deterministic active-admin/state cleanup.
- [x] Implement `DryToastHardenedModeLifecycleInstrumentedTest` (Scenarios 1–4: anti-tamper & `pm uninstall` rejection, lock-screen branding sync, `SettingsLockReceiver` ADB + `DUMP` permission boundary, and QR challenge/TOTP deactivation ceremony).
- [x] Fix cold-launch QR challenge lockout race in `DryToastNavHost` when `isSettingsLocked` is `true` on Frame 1 (`backStack.lastOrNull()`) and add `DryToastNavHostIsolationTest` unit regression coverage.
- [x] Implement `DryToastHardenedModeEnforcementInstrumentedTest` (Scenarios 5–8: real OS activity launch rejection vs friction grant, `BLOCK_ALL`/`GUARD_ALL` IME/Dialer/Settings survival, headless uninstall+reinstall auto-resuspend, and `requireReboot` `STAGED_SHADOW` + `BOOT_COMPLETED` promotion).
- [x] Implement `DryToastHardenedModeTriggersInstrumentedTest` (Scenarios 9–12: headless `NfcTagDispatchActivity` toggle & `TIMED_SESSION` daily cap, Break-Glass NFC + `DISALLOW_INSTALL_APPS` lift/relock, schedule & real `LocationManager` geofence + 25m hysteresis suspension, and Work Profile `userSerial != 0L` isolation).
- [x] Execute all 14 real-emulator Hardened Mode tests on `ci34phone` over `/dev/kvm`, run full host PR gates (`./gradlew spotlessCheck verifyArchitectureGuardrails lintRelease test`), and open PR assigned to `garanj`.
