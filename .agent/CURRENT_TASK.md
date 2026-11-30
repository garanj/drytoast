# Current Task

- **Issue:** [#243](https://github.com/garanj/drytoast/issues/243) — `fix(core,data): isolate Work Profile userSerial rules, preserve BLOCK_ALL on uninstall, and refresh default dialer`
- **Branch:** `fix/243-work-profile-isolation-uninstall-and-dialer`
- **Status:** Verification & PR Gates

## Checklist
- [x] **TDD Red:** Add unit tests across `:core` (`CascadingResolutionEngineTest`), `:data` (`AndroidSettingsRepositoryTest`), and `:app` (`AndroidAppAccessControllerTest`, `SearchViewModelTest`) for multi-user `userSerial` isolation, `BLOCK_ALL`/`GUARD_ALL` exception uninstalls + `SETTINGS_LOCKED` protection, and runtime `ROLE_DIALER` switching.
- [x] **TDD Green:** Isolate package wildcard fallbacks and `removeApps` by `userSerial`, filter DPC suspension/leases to owner `userSerial == 0L`, auto-disable only `FALLTHROUGH` profiles on uninstall (respecting `SETTINGS_LOCKED`), refresh `SearchViewModel`'s cached default dialer on reconciliation/search activation/launch, and wire `defaultDialerPackageProvider` into `AndroidAppAccessController.setPackagesSuspended`.
- [x] **Refactor & Gates:** Verify `./gradlew spotlessCheck test :app:compileReleaseKotlin`, push branch, and open PR assigned to `garanj`.
