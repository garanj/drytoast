# Current Task

- **Issue:** [#250](https://github.com/garanj/drytoast/issues/250) — `ci(build,benchmark): harden release/CI workflows, fail smoke test on empty PSS, and repair Baseline Profiles`
- **Branch:** `fix/250-harden-ci-release-and-baseline-profiles`
- **Status:** PR Open / Awaiting Review

## Checklist
- [x] **TDD Red:** Add guard & script regression tests in `ArchitectureAndConfigGuardTest` covering:
  - `release.yml` passing `inputs.version` strictly via `env:` (never `${{ inputs.version }}` inline in `run:`) and failing immediately if `signed_with_release_key != 'true'` when publishing releases or deploying QR payloads.
  - `ci.yml` never skipping `.github/workflows/ci.yml` changes, and executing `lintRelease` and `:benchmark:assemble` in the host gate.
  - `scripts/test-emulator-smoke.sh` rejecting empty, non-numeric, or `0` `PHONE_PSS` / `TABLET_PSS` values (verified via shell execution against stubbed `adb`).
  - Consolidated Baseline Profile (`app/src/main/baselineProfiles/baseline-prof.txt`, removing duplicate stale `app/src/main/baseline-prof.txt`) referencing only real compiled classes (`ThemeKt` instead of nonexistent `DryToastThemeKt`, `ui/home/DryToastHomeCanvasKt` instead of `com/garan/drytoast/DryToastHomeCanvasKt`), and `BaselineProfileGenerator` / `StartupAndFrameTimingBenchmark` granting `android.app.role.HOME` and targeting `search_input_placeholder`.
- [x] **TDD Green:** Implement fixes across `.github/workflows/release.yml`, `.github/workflows/ci.yml`, `scripts/test-emulator-smoke.sh`, Baseline Profile files, `BaselineProfileGenerator.kt`, `StartupAndFrameTimingBenchmark.kt`, and resolve all `lintRelease` API-29 & permission errors (`AndroidAntiMetricsRepository`, `AndroidHapticEngine`, `AndroidAppAccessController`, `AndroidManifest.xml`).
- [x] **Refactor & Gates:** Verify `./gradlew spotlessCheck lintRelease :benchmark:assemble test :app:compileReleaseKotlin`, push branch, and open PR (`Closes #250`) assigned to `garanj`.
