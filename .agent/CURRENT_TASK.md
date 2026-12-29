# Current Task

- **Issue:** #398 — Show 'Swipe up or type...' placeholder when home search is idle
- **Branch:** `feat/398-swipe-up-search-placeholder`
- **Status:** In progress

## Scope
1. Add `search_placeholder_idle` across all 10 `values*/strings.xml` files (`Swipe up or type...`).
2. Update `DryToastSearchSurface` / `DryToastSearchInputBar` to show `idlePlaceholderText` when idle and `placeholderText` (`Type to launch...`) when search is active.
3. Add unit test coverage and update affected test assertions and Roborazzi goldens.
