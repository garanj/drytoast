# Current Task

- **Issue:** [#354](https://github.com/garanj/drytoast/issues/354) (`Pre-0.7.0 hardening & review completion for Managed App Restrictions (#299)`)
- **Branch:** `fix/354-url-list-byte-caps`
- **Status:** P0 fix ready for review (P1 #2, P1 #3 and review passes 3–4 still open)

## Checklist
- [x] P0: enforce serialized byte caps on write (`SettingsNormalizer` via `RestrictionByteBudget`) for URL lists, Base and profile restrictions.
- [x] P0: lenient read tail-truncates over-cap blobs instead of wiping them (strict backup import still rejects).
- [x] P0: write-then-read contract test at the cap (Fake + Android parity), verified red on `main` and green with the fix.
- [ ] P1: reject non-`UrlListRefs` types on `URLBlocklist` / `URLAllowlist` (resolver + `RestrictionsJson.toDomain`).
- [ ] P1: coupled-pair fail-open on URL list deletion (`AppRestrictionResolver.removeUrlListFromProfile`).
- [ ] Review pass 3: DPC adapter (PR3 #349).
- [ ] Review pass 4: `:app` UI (PR4 #353).
