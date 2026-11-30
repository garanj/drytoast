# Current Task

- **Issue:** [#252](https://github.com/garanj/drytoast/issues/252) — `perf(ui,data): eliminate 120Hz recomposition hotspots, offload package callback IPC, harden challenge screen, and clean up M3 tokens`
- **Branch:** `perf/252-recomposition-ipc-challenge-and-m3-tokens`
- **Status:** PR Open / Awaiting Review

## Checklist
- [x] **TDD Red:** Write failing unit tests covering:
  - `AndroidPackageIndexSourceTest`: `LauncherApps.Callback` offloads Binder IPC / label queries onto `ioDispatcher` off the UI main thread while preserving FIFO event order.
  - `AndroidAntiMetricsRepositoryTest`: instance-scoped `BroadcastReceiver` registration (`RECEIVER_NOT_EXPORTED`, no static `activeInstance` clobbering), synchronized `SharedPreferences` RMW, and monotonic `elapsedRealtimeProvider()` unlock debounce immune to wall-clock jumps.
  - `HardenedModeScreenTest`: scoped `WindowManager.LayoutParams.FLAG_SECURE` while `DisableHardenedModeScreen` / `SettingsLockScreen` are mounted and automatic 3-digit challenge rotation after 3 consecutive failed attempts.
  - `DryToastMultiStateToggleTest` & `ArchitectureAndConfigGuardTest`: monochrome `error` / `errorContainer` roles in `Theme.kt`, `MaterialTheme.colorScheme` usage across search/toggle/friction/home surfaces, and uncapped accessibility `fontScale` scaling on `DryToastMultiStateToggle`.
- [x] **TDD Green:** Implement fixes across `DryToastHomeCanvas.kt`, `DryToastHomeScreen.kt`, `ConfigureAppsScreen.kt`, `AndroidPackageIndexSource.kt`, `AndroidAntiMetricsRepository.kt`, `HardenedModeScreen.kt`, `Color.kt`, `Theme.kt`, `DryToastMultiStateToggle.kt`, `DryToastSearchSurface.kt`, `DragSortSurface.kt`, and `TypedIntentionSurface.kt`.
- [x] **Visual & Quality Gates:** Record & visually inspect any updated monochrome error goldens (`settings_lock_split_screen_blocked.png`), verify `./gradlew spotlessCheck lintRelease test :app:assembleRelease :app:compileDebugAndroidTestKotlin :benchmark:assemble`, push branch, and open PR (`Closes #252`) assigned to `garanj`.
