# Current Task

- **Issues:** [#238](https://github.com/garanj/drytoast/issues/238) (`docs(play-store): expand 7-inch and 10-inch tablet store screenshots from 2 to 4–6 scenes`) & [#280](https://github.com/garanj/drytoast/issues/280) (`docs(play-store): add Light / E-Ink mode screenshots to Google Play store listing`)
- **Branch:** `docs/238-280-play-store-screenshots`
- **Status:** Ready for Review

## Checklist
- [x] Build monochrome editorial `PlayStoreMarketingFrame` (Dark AMOLED & Light / E-Ink paper polarity) in `PlayStoreAssetsScreenshotTest.kt` with clean device bezel framing.
- [x] Generate all 19 ordered Play Store screenshots across Phone (`6`), 7-inch Tablet (`4`), 10-inch Tablet (`4`), and Foldable (`5`) in `docs/play-store/`, with Light / E-Ink placed at Slot 3 in each gallery.
- [x] Visually inspect generated PNGs across all 4 form factors, verify exact Play Console dimensions & strict Roborazzi verification, and open PR (`Closes #238`, `Closes #280`) assigned to `garanj`.
