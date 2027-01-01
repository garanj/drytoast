# Current Task

- **Issue:** #432 - fix(triggers,barcode): resolve adversarial audit edge cases across Auto-lock (#430) and QR/barcode tags (#431)
- **Branch:** `fix/432-harden-autolock-and-barcode-edge-cases`
- **Status:** Ready for PR review

## Scope
1. `:core`:
   - `PhysicalTagModels.kt`: Persist bounded `kdfIterations` (`1_000..100_000`) on `RegisteredTag.Barcode` and verify using `registered.kdfIterations`; mask `<= 8`-char / `EAN_8` / `UPC_E` tails as `"••••"` (zero trailing digits leaked) and sanitize whitespace/control chars & surrogate pairs in suffixes.
   - `BarcodeTagValidator.kt`: Permit `\t`, `\n`, `\r`, and GS1 `\u001D` while rejecting `Character.FORMAT` (`U+FEFF`, zero-width, bidi overrides), C0/C1 controls, and unpaired surrogates; NFKC-normalize and collapse whitespace before reserved-scheme/console/JSON checks.
   - `AutoLockCycleEvaluator.kt`: Reset `settingsLockCleared = false` on rollover into a new `activeCycle.cycleKey`; clear `handledCycles[triggerId]` when an active `AUTO_LOCK` latch expires by wall-clock timeout (fixing clock-jump forward-and-back escape); use `Instant.ofEpochMilli(nowEpochMillis)` when aligned with `LocalDayTime` in `zoneId` and `offsetBefore` for DST fall-back overlap boundaries; align `hasCameraHardware: Boolean = true` default.
   - `CascadingResolutionEngine.kt`: Preserve `isEnforcingProfile = true` on an already-enforcing `AUTO_LOCK` latch when `currentLocation == null` and only `Geo` companion conditions are unverified (unlocking only when `currentLocation != null` confirms outside geofence or non-Geo companion condition is false); align legacy `"trigger-<profileId>"` rule handling across `evaluateActiveTriggerIds` and `reconcileNfcLatches`.
   - `SettingsStateReducer.kt`: Atomically merge `settingsLockCleared` and `nfcAutoLockHandledCycles` inside `updateNfcLatches` (preserving concurrent TOTP unlock and trigger-save pre-arm keys while allowing timeout-expired cycles to clear); defer `stagedShadow` boot promotion while `hasActiveLatchSettingsLock(nowEpochMillis)` is true.
   - `ProfileRuntimeCoordinator.kt`: Add monotonic `sameTagCooldownMillis` bounce protection on state-mutating scans (`wasBreakGlass`, `LATCHED_ON`, `UNLATCHED_OFF`) and pass `clockSource.now()` to `updateNfcLatches`.
   - `ConfigBackupDtos.kt`: Persist `kdfIterations` on `BarcodeTagDto`.
2. `:data`:
   - `TagCodec.kt`, `AndroidSettingsRepository.kt`: Persist `kdfIterations` on `RegisteredTag.Barcode` JSON; pass `clockSource.now()` into `SettingsStateReducer.updateNfcLatches`.
3. `:app`:
   - `ZxingLumaAnalyzer.kt`: Add monotonic `repeatEmissionCooldownMillis` (preventing 30fps repeated emissions while holding an unrecognized/rejected code in view, resetting after 2 blank frames), `@Volatile var isPaused: Boolean`, and catch `Exception` in `decodeWithReader`.
   - `BarcodeScannerCameraPreview.kt`: Marshal `onBarcodeDecoded` onto `ContextCompat.getMainExecutor(context)` guarded by `isDisposed` and `isScanningPaused`; call `imageAnalysis.clearAnalyzer()` when `isScanningPaused` becomes true and before `unbindAll()` / `analysisExecutor.shutdown()` on dispose; surface camera-in-use / unavailable errors alongside disabled/policy states.
   - `BarcodeScannerScreen.kt`: Re-check `CAMERA` permission on `Lifecycle.Event.ON_RESUME`; respect Android's second permission prompt via `ActivityCompat.shouldShowRequestPermissionRationale`; support `isScanningPaused` and camera-unavailable notice state; update privacy/policy wording.
   - `SearchViewModel.kt`: Run `coordinator.processTagScan` inside `withContext(ioDispatcher)`.
   - `SecurityAndScannerNavEntries.kt`, `DryToastNavHost.kt`, `DryToastRoute.kt`, `SettingsViewModel.kt`, `TriggerEditorSheet.kt`, `DryToastTimeInputDialog.kt`: Synchronous `AtomicBoolean` single-flight scan gate before `scope.launch`; lock-evict registration scanner purposes (`REGISTER_*`) when Settings locks and preserve back-stack drafts on `DEEP_LINK_SCAN_TAG`; pass all other saved triggers' `barcodeTags` + live draft `barcodeTags` into `REGISTER_PROFILE_TAG` validation (waiting for settings load); scope pending registered barcodes to `targetDraftSessionId` persisted in `SavedStateHandle`; persist `kdfIterations` in `BarcodeTagEntryListSaver`.
   - `DpcPolicyBridge.kt`, `AndroidAppAccessController.kt`, `AndroidProfileCapabilityChecker.kt`, `DryToastApplication.kt`: Query `getPermissionGrantState` on cold start, update cache only when `setPermissionGrantState` succeeds, check `DevicePolicyManager.getCameraDisabled(null)` in capability/usability checks, and wire `sameTagCooldownMillis = 1_500L` with `SystemClock::elapsedRealtime`.
4. Exhaustive regression & adversarial tests across `:core`, `:data`, and `:app` + independent adversarial subagent re-audit before opening PR.
