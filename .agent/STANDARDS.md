# Engineering Standards & Guardrails: Dry Toast

## 1. Jetpack Compose, Material 3 & Navigation 3 Guidelines

> **Mandatory Skill:** Whenever designing, building, refactoring, or auditing UI in `:app`, you MUST read and follow [`.agent/skills/compose-m3-ui/SKILL.md`](skills/compose-m3-ui/SKILL.md).

1. **State Immutability & Stability:**
   - Mark domain models exposed to Composables with `@Immutable` or `@Stable`.
   - Never pass unstable lambdas or mutable collections directly down the tree; prefer `ImmutableList<T>` (kotlinx.collections.immutable) or pass stable events.
2. **Recomposition Hygiene:**
   - Use `derivedStateOf` when deriving state from rapidly changing values (e.g. scroll offsets, search text lengths).
   - Never perform allocations, regex compilation, or object instantiations inside `@Composable` functions without `remember`.
3. **Motion Curves:**
   - Optical curve spec: `CubicBezierEasing(0.16f, 1.0f, 0.3f, 1.0f)`.
   - Durations strictly between 80ms and 140ms.
   - Zero spring physics or bouncy overshoot.
4. **Jetpack Navigation 3 (`androidx.navigation3`):**
   - All multi-screen navigation MUST use Navigation 3 (`NavDisplay`, `@Serializable` `NavKey` routes, `rememberNavBackStack()`, and `entryProvider` DSL).
   - Never use manual `enum class` screen switching (`when (currentScreen)`) or loose `mutableStateOf` route IDs in `MainActivity`.
5. **Material 3 Component, Token, i18n/BiDi, & Foldable Fidelity (Zero "AI-Slop" UI):**
   - **No Hardcoded Colors or Font Sizes:** Never declare `Color(0x...)`, `Color.Black`, `Color.White`, or ad-hoc `fontSize = ...sp` in screen files (outside `ui/theme/Color.kt` and `SolidColor(Color.White)` vector path masks in `DryToastIcons.kt` — enforced by `./gradlew verifyArchitectureGuardrails`). Always use `MaterialTheme.colorScheme` semantic roles (including `error` / `onError` / `errorContainer` / `onErrorContainer`) and `MaterialTheme.typography`.
   - **Canonical M3 Components:** Always use `Scaffold` + `TopAppBar`, `ListItem`, `FilterChip`, `SingleChoiceSegmentedButtonRow`, `ModalBottomSheet`, and `TimePicker` / `TimeInput`. Do not hand-roll top bars, settings rows, or custom `"▲"`/`"▼"` steppers.
   - **No ASCII Icons:** Never use text characters (`"▲"`, `"▼"`, `"→"`, `"☾"`) as icons or buttons.
   - **Dialog Restraint:** `AlertDialog` is strictly reserved for binary destructive confirmations. Never put scrollable lists, app pickers, schedule editors, or multi-field forms inside a `Dialog`.
   - **Edge-to-Edge Insets:** On `Scaffold` screens, pass `innerPadding` to `LazyColumn(contentPadding = innerPadding)` and `Modifier.consumeWindowInsets(innerPadding)`. Never apply `.windowInsetsPadding(WindowInsets.safeDrawing)` on the root container of a `Scaffold` screen.
   - **48dp Minimum Touch Targets & Uncapped `fontScale`:** Every interactive control must meet the `48.dp × 48.dp` accessibility touch target minimum. Never clamp or suppress user `fontScale` on text controls (allow clean multi-line or adaptive wrapping at `200%` font scale).
   - **Localization (`stringResource`), BiDi & OS Time Skeletons:**
     - Never hardcode English user-visible strings in Kotlin/Compose; declare resources in `values/strings.xml` across supported locales and refresh cached dynamic labels (such as `:settings` / `:wallpaper` / `:feedback` launcher commands) when `LocalConfiguration.current` changes in a warm process.
     - Format clocks and dates with `DateFormat.is24HourFormat(context)` and `DateFormat.getBestDateTimePattern(locale, skeleton)` — never hardcode `"HH:mm"` or `"EEEE, MMMM d"`.
     - For search inputs and custom carets, use `TextDirection.ContentOrLtr` on input text (`TextDirection.Content` on placeholders) and layout-direction-aware start alignment (`LocalLayoutDirection`) rather than left-assuming `AbsoluteOffset` math.
   - **Adaptive & Foldable Continuity:**
     - Preserve active sub-screen routes across live fold/unfold transitions between compact single-pane navigation and expanded master-detail layouts.
     - Gate `Modifier.onGloballyPositioned` layout measurements strictly behind active `FoldingFeature.State.HALF_OPENED` tabletop posture rather than attaching unconditional layout callbacks when flat.
6. **UI Automation & Deterministic `testTag` Standards:**
   - **Root `testTagsAsResourceId = true`:** Always enable `@OptIn(ExperimentalComposeUiApi::class) Modifier.semantics { testTagsAsResourceId = true }` at the root `DryToastHomeScreen` container so every `Modifier.testTag(...)` is automatically exposed as an Android `resource-id` (`By.res(...)`) for UiAutomator instrumented tests (`androidTest`), Macrobenchmark, and `android layout` inspection.
   - **When `Modifier.testTag(...)` Is Mandatory:**
     1. **Nested Sheets / Dialogs:** Any action button or text field inside a `ModalBottomSheet` or `AlertDialog` that shares a label with an underlying screen/sheet (e.g., `"Create"` / `"Save"` / `"Name"` in `ProfileRulesEditorSheet` vs `TriggerEditorSheet`).
     2. **Repeating Cards, Rows, and Rule Groups:** Controls inside a list of profiles, triggers, apps, or `AND`/`OR` rule groups MUST include the stable entity ID or rule index in the tag (e.g., `profile_toggle_<id>`, `profile_delete_<id>`, `profile_rule_<index>_add_and`, `profile_rule_<index>_remove_<triggerId>`). Never rely on `.onAllNodes(...)[index]` or `.onLast()` when a deterministic tag can be attached.
     3. **Icon-Only & Non-Text Controls:** Switches, sliders, segmented tabs, reorder buttons, and icon buttons.
   - **Shared `TestTags` Constants:** Define tag names and builder functions (`fun profileToggle(id: String) = "profile_toggle_$id"`) in `internal object` / `object` constants so production UI and tests share a single source of truth.

---

## 2. Memory & Performance Rules

1. **Zero-Bitmap Memory Baseline:**
   - Do NOT store decoded `android.graphics.Bitmap` instances in persistent state or long-lived caches.
   - If icons are rendered in glyph mode, use vector glyphs or monochromatic masks.
   - Total PSS must stay strictly **under 35 MB** in CI emulator (typographic baseline < 25 MB on device).
2. **Zero-Allocation Fuzzy Search (`:core`):**
   - The fuzzy search matcher must operate using in-place character index matching, avoiding object creation (e.g. intermediate substring lists or boxing) during keystroke search loops.
3. **IME Handling:**
   - Dismiss the software keyboard cleanly via `WindowInsetsController` prior to triggering `startActivity()`. This eliminates keyboard jitter and redraw delays during app transition.
4. **Zero `Activity` Retention in `ViewModel`s & Process-Scoped Dependencies:**
   - Never pass an `Activity` reference or a lambda that captures `this@MainActivity` (including lambdas reading `Activity` properties or calling `this@MainActivity.applicationContext`) into a `ViewModel` or `ViewModelProvider.Factory`.
   - Never instantiate shared stateful sources (such as `AndroidLocationSource`, `AndroidSettingsRepository`, or test override hooks) as per-`Activity` `by lazy` properties when a `ViewModel` also observes them—after configuration recreation (`fontScale`, `density`, `locale`), the new `Activity` UI and the surviving `ViewModel` will split onto separate instances and leak the old `Activity`.
   - Always wire Activity-independent dependencies through `DryToastAppContainer` (owned by `DryToastApplication` and constructed strictly with `applicationContext`).

---

## 3. Pure Kotlin Core Constraint

- **Module:** `:core`
- **Rule:** Never import anything from `android.*`.
- **Reason:** Guarantees sub-second host JVM execution for all domain tests and prevents coupling domain logic to OS release cycles.

---

## 4. Zero Avoidable Deprecated APIs (`allWarningsAsErrors = true`)

All modules compile with `allWarningsAsErrors.set(true)`. Never silence a deprecation warning with `@Suppress("DEPRECATION")` when a current, non-deprecated API exists:

1. **Prefer Modern Jetpack / AndroidX Compat APIs First:**
   - Use `OnBackPressedCallback` / `BackHandler` / Navigation 3 `NavDisplay` (never override `Activity.onBackPressed()`).
   - Use AndroidX compat helpers (`IntentCompat`, `BundleCompat`, `PackageInfoCompat`, `ContextCompat`) instead of manual raw deprecated `Intent`/`Bundle` getters.
   - Remove redundant Compose/Kotlin parameters once defaults match (e.g., `PlatformTextStyle(includeFontPadding = false)`).
2. **Version-Gated `minSdk = 29` Fallbacks & Unreplaceable Platform Calls:**
   - When an Android framework API was replaced on a newer SDK (`API 31` `VibratorManager`, `API 33` `PackageManager.ResolveInfoFlags`), always call the non-deprecated overload on `Build.VERSION.SDK_INT >= ...` and isolate `@Suppress("DEPRECATION")` strictly to a 1-line `private fun ...Legacy(...)` helper—never annotate entire classes or large methods.
   - Unreplaceable platform calls (such as `DevicePolicyManager.clearDeviceOwnerApp` for voluntary local Device Owner exit without factory reset) must keep `@Suppress("DEPRECATION")` scoped strictly to that single wrapper method.

---

## 5. Concurrency, Persistence & Receiver Hardening

1. **Atomic Read-Modify-Write (RMW) Persistence (`transform*` Only):**
   - Never read a shared `Flow` snapshot via `.first()`, mutate fields locally in a caller, and write back via `save(...)` when background broadcast receivers or NFC activities share that store.
   - All partial state updates on `DataStore` (`AndroidSettingsRepository`) or `SharedPreferences` (`AndroidAntiMetricsRepository`) MUST run inside an atomic `transform* { current -> ... }` transaction (`DataStore.edit` or synchronized lock) emitting a single consistent snapshot.
2. **Headless-First Receiver Reconciliation:**
   - Every OS-driven transition (`ScheduleAlarmReceiver`, `SettingsLockReceiver`, `DryToastDeviceAdminReceiver`, `NfcTagDispatchActivity` when no foreground `SearchViewModel` collector is active, boot, time/timezone changes, and package additions/removals) MUST reconcile end-to-end inside `DryToastAppContainer` without requiring `MainActivity` or `SearchViewModel` to be alive.
   - Headless reconciliation MUST recompute DPC package suspension (`AppAccessController`) and schedule the next boundary/unlock alarm immediately.
3. **`BroadcastReceiver` & `goAsync()` Safety Checklist:**
   - Validate `intent?.action` against an explicit allowlist of expected actions before executing receiver logic.
   - Always pass explicit `ContextCompat.RECEIVER_NOT_EXPORTED` when registering dynamic broadcast receivers for internal or system-only broadcasts.
   - When using `goAsync()`, always rethrow `CancellationException` and call `runCatching { pendingResult?.finish() }` inside a `finally` block so the broadcast queue is never leaked or crashed on timeout.
4. **DPC System-Critical Package Safety & Reboot-Safe Locks:**
   - DPC suspension (`AndroidAppAccessController`) must NEVER suspend Dry Toast itself, the Default Dialer (`RoleManager.ROLE_DIALER` / `ACTION_DIAL`), System UI, Settings, Permission Controller, package installers, enabled input methods (IMEs), or enabled accessibility services.
   - Time-based cooldowns (`SettingsLockState`) must verify both wall-clock/monotonic expiry and `Settings.Global.BOOT_COUNT` (`bootCountProvider`) before promoting a `stagedShadow` so clock tampering or reboots cannot bypass active locks prematurely.
5. **Security Challenge Screen Hardening:**
   - Verification screens guarding lock removal (`DisableHardenedModeScreen`, `SettingsLockScreen`) must set `WindowManager.LayoutParams.FLAG_SECURE` via `DisposableEffect` while visible and rotate the challenge phrase after repeated failed attempts.

---

## 6. Contract Testing, Robolectric Hygiene & Modularity

1. **Shared `*ContractTest` Parity for Ports & Fakes:**
   - Whenever an interface in `:core` has both a production implementation (`:data`/`:app`) and an in-memory test `Fake*` (e.g., `AndroidSettingsRepository` + `FakeSettingsRepository`), define an abstract `*ContractTest` executed against both implementations covering normalization, migrations, sorting, atomicity, and pruning.
2. **Zero Vacuous Tests & Clean Robolectric Teardown:**
   - Every unit test must assert concrete postconditions (e.g., verifying callback unregistration and post-cancellation silence rather than merely cancelling a `Job`).
   - Any Robolectric test instantiating a `ViewModel` directly MUST host it inside a `ViewModelStore` cleared in `finally` (`vmStore.clear()`) so `viewModelScope` coroutines unsubscribe from singleton event streams (`ScheduleTransitionNotifier`, etc.) before Robolectric tears down `ActivityThread`.
3. **File-Size Ceiling (~600 LOC Target) & Pre-Release Audits:**
   - Proactively decompose state reducers, persistence mappers, and Compose sub-screens when files approach ~600 lines rather than accumulating multi-thousand-line monoliths.
   - Before cutting each minor release (`v0.4.0`, etc.), run a parallel multi-domain + adversarial principal-architect audit across `:core`, `:data`, and `:app` to catch cross-feature seam regressions early.
