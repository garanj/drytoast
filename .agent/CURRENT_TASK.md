# Current Task

- **Issue:** #426 - feat(triggers): add scheduled Auto-lock mode and active-latch settings lock
- **Branch:** `feat/426-scheduled-auto-lock-and-active-latch-lock`
- **Status:** Ready for PR review

## Scope
1. Extend `NfcTriggerMode` with `AUTO_LOCK` (`autoLockDays`, `autoLockTime`, `autoLockSafetyMinutes`, `lockSettingsWhileActive`) and extract `AutoLockCycleEvaluator` in `:core` with DST-safe wakeup boundaries, bounded missed-cycle boot catch-up, mid-setup pre-arming (including `stagedShadow` Reboot-to-Apply), early manual-tap rollover, companion `Geo`/`Schedule` `AND` support, and clock/timezone tamper pruning.
2. Add unified `DryToastSettings.isEffectivelySettingsLocked(nowEpochMillis)` across `SettingsStateReducer`, `:data`, `FakeSettingsRepository`, `SearchUiState`, `SettingsUiState`, `SettingsLockScreen`, and `SettingsLockReceiver` (`ACTION_UNLOCK_SETTINGS`), plus bump `ConfigBackupCodec` to v3 (fixing `SettingsViewModel` v1-only warning check).
3. Add 3-way `Activation mode` (`Tap toggle` | `Timed session` | `Auto-lock`), day/time/safety-timeout controls, and `Lock Settings while active` toggle in `TriggerEditorSheet` across all 11 UI locales with full unit, contract, fuzz, and UI overflow test coverage.
