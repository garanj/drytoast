# Current Task

- **Issue:** #434 - fix(ui): polish Tag trigger editor, Schedule -> Tag clarity, side-by-side tag cards, and centered Home dialer
- **Branch:** `fix/434-polish-tag-trigger-ui-and-home-dialer`
- **Status:** Ready for PR review

## Scope
1. **Unified `Tag` naming across all 11 UI locales:**
   - Update `profile_edit_action_nfc` (`"NFC"` -> `"Tag"`), `trigger_editor_edit_nfc_title` (`"Edit NFC Trigger"` -> `"Edit Tag Trigger"`), `trigger_default_name_nfc` (`"NFC Trigger"` -> `"Tag Trigger"`), `cd_nfc_profile`, `cd_nfc_trigger`, and mode descriptions (`"scan or tap a registered tag"`), adjusting `LocalizationParityGuardTest` (`profile_edit_action_nfc` max budget `10` matching sibling profile action buttons).
2. **High-contrast SegmentedButton selection inside Trigger Editor:**
   - Add `triggerEditorSegmentedButtonColors()` (`activeContainerColor = primary`, `activeContentColor = onPrimary`, `inactiveContainerColor = surface`, `inactiveContentColor = onSurfaceVariant`) and apply across `NfcActivationModeSelector`, `GeoEditorFields`, and `TriggerKindSelectorSection`.
3. **Single-row 7-day Active Days selector (`M T W T F S S`):**
   - Match `ScheduleEditorFields` equal-width 7-column `Row` (`day.narrowName(currentLocale)`, `Modifier.weight(1f)`) at standard font scales (`< 1.25f`) with wrapped `FlowRow` fallback at accessibility `fontScale >= 1.25f`.
4. **Clear `Toggle` / `Timed` / `Schedule -> Tag` mode naming & live plain-English summary:**
   - Rename modes to `Toggle` · `Timed` · `Schedule → Tag`.
   - Show a live plain-English summary for `Schedule → Tag` displaying the selected days, start time, and computed fallback clock time (`computeFallbackEndTime`, e.g. `22:00` + `12h` -> `10:00`), and rename rows to `Turns on automatically at` and `FALLBACK AUTO-OFF (IF AWAY FROM TAG)`.
5. **Equal peer side-by-side `ADD A TAG` cards + `REGISTERED TAGS` above:**
   - Show bound NFC and QR/barcode tags first under `REGISTERED TAGS` when non-empty, followed by `ADD A TAG` rendering `[Hold NFC tag]` and `[Scan QR or barcode]` side by side (`50/50` equal-height bordered peer cards, stacking cleanly at `fontScale >= 1.25f` or single-hardware devices), with full-width error banner below when an invalid NFC card is tapped.
6. **Centered Home Dialer icon when `showScanIcon = true`:**
   - Keep `HomeDialerButton` anchored dead-center (`Alignment.Center`) in `HomeCanvasFooterBar` (`Scan` on `CenterEnd`, alongside `Help` when visible), falling back to `Arrangement.SpaceBetween` only on ultra-narrow split panes (`maxWidth < 240.dp`) when all 4 icons are shown simultaneously so `48.dp` touch targets remain disjoint.
7. **Tests:**
   - Add regression tests verifying centered `HomeDialerButton` when `showScanIcon = true` (both 2-icon `Dialer + Scan` and 4-icon portrait), `computeFallbackEndTime`, side-by-side peer tag cards, and 11-locale parity/overflow checks.
