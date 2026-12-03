# Current Task

- **Issue:** [#239](https://github.com/garanj/drytoast/issues/239) — `fix(manifest): mark android.hardware.location optional so Play Device Catalog includes location-less tablets, Chromebooks, and e-ink devices`
- **Branch:** `fix/239-optional-location-hardware`
- **Status:** Ready for Review

## Checklist
- [x] **Red (`:data` & `:app`):** Add unit tests in `ArchitectureAndConfigGuardTest`, `AndroidLocationSourceTest`, and `AndroidProfileCapabilityCheckerTest` covering `<uses-feature android:required="false" />` declarations and graceful handling of missing `FEATURE_LOCATION*` / `null` `LocationManager`.
- [x] **Green (`:data`, `:app`, CI):** Declare `android.hardware.location`, `.gps`, and `.network` as `android:required="false"` in `app/src/main/AndroidManifest.xml`, guard missing location hardware in `AndroidLocationSource`, `AndroidProfileCapabilityChecker`, and `MainActivity`, and add an `aapt2 dump badging` verification step in `.github/workflows/ci.yml`.
- [x] **Verify & PR:** Verify `aapt2 dump badging` on assembled release APK + full host/lint/unit/Roborazzi gates, push branch, and open PR (`Closes #239`) assigned to `garanj`.
