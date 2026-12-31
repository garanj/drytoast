# Current Task

- **Issue:** #411 - Lower fresh-install Home rating callout threshold from 7 to 4 active launcher days
- **Branch:** `feat/411-day4-rating-prompt`
- **Status:** In progress

## Scope
1. Lower `RatingPromptReducer.MIN_FRESH_ACTIVE_DAYS` from `7` to `4` in `:core` and update KDocs.
2. Update `home_rating_prompt_variant_{0,2,3}` across all 11 locales so copy has no hardcoded "7 days / Week 1" count.
3. Update `RatingPromptReducerTest`, `RatingPromptControllerTest`, `HomeRatingCalloutTest`, and re-record the two affected `HomeRatingCallout` Roborazzi goldens.
4. Pass `spotlessCheck`, `verifyArchitectureGuardrails`, `lintRelease`, and full `./gradlew test`.
