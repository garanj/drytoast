# Current Task

- **Issue:** [#236](https://github.com/garanj/drytoast/issues/236) — `fix(docs): update foldable Play Store screenshots to Play Console 1:1, 4:3, and 10:16 aspect ratios`
- **Branch:** `fix/236-foldable-play-screenshots`
- **Status:** Ready for Review

## Checklist
- [x] Update `PlayStoreAssetsScreenshotTest` with Play Console compliant foldable screenshots (`1:1` `2160x2160`, `4:3` `2520x1890`, `10:16` `1200x1920`, plus dimension/ratio assertions).
- [x] Record and visually inspect (`read_file`) all foldable PNGs in `docs/play-store/foldable/`.
- [x] Rebuild `drytoast-v0.3.0-play-screenshots.zip`, verify `./gradlew spotlessCheck test`, and open PR assigned to `garanj`.
