# Agent Operating Manual: Dry Toast

Welcome to **Dry Toast** (`com.garan.drytoast`).
Dry Toast is a tactile, minimalist Android launcher designed to treat the smartphone like a precision mechanical instrument rather than an entertainment console.

This file establishes the **non-negotiable operating rules, boundaries, and standards** for any AI agent or human contributor working in this repository.

---

## 1. Prime Invariants & Architectural Boundaries ("No Shenanigans")

Every line of code committed to Dry Toast must adhere to these non-negotiable boundaries:

1. **Zero Accessibility Service for App Blocking:**
   - Dry Toast NEVER uses an `AccessibilityService` to inspect active window titles, scrape third-party screens, kill background tasks, or draw persistent blocking overlays.
   - Dry Toast is an **Intent Gatekeeper** at the home screen and search index. Restricted apps simply do not appear or cannot be launched from Dry Toast's surfaces.

2. **Universal Dialer AllowList Safety Invariant:**
   - The package holding `android.app.role.DIALER` is **permanently AllowListed** regardless of active profiles, bedtime locks, or friction states. Emergency dialing and core phone communication must never be locked out.

3. **Pure Kotlin `core/` Module (Port-and-Adapter):**
   - The `:core` module contains all domain models, state machines, the 4-tier conflict resolution engine, intent gatekeeper logic, and fuzzy search.
   - **Zero `android.*` imports are permitted in `:core`** (except standard annotations if strictly necessary, but prefer pure Kotlin). All Android OS interactions (PackageManager, LauncherApps, WallpaperManager, NfcAdapter, NotificationManager) must be injected via interfaces defined in `:core` and implemented in `:data` or `:app`.

4. **Offline & Private by Default:**
   - Zero internet permissions (`android.permission.INTERNET`) in the core app.
   - No analytics SDKs, cloud sync, telemetry, or remote crash reporters. All state resides locally in Room / DataStore.

5. **OS-Owned Task Switcher (Recents) Boundary:**
   - In standard mode, Dry Toast does not tamper with the system Overview/Recents task switcher.
   - Kernel-level package suspension (`setPackagesSuspended`) and Lock Task mode are strictly isolated to the optional, opt-in **Device Policy Controller (DPC)** mode, mediated by an abstract `AppAccessController` interface.

6. **Memory Ceiling (< 30 MB Total PSS) & Zero `Activity` Retention in `ViewModel`s:**
   - Long-lived state must NEVER hold uncompressed `Bitmap` instances or large icon caches.
   - Typographic mode maintains memory under 25 MB. The hard ceiling in CI is 35,000 KB PSS (accommodating SwiftShader software rendering overhead).
   - **Never capture an `Activity` in a `ViewModel` or `ViewModelProvider.Factory`:** Because `ViewModel`s outlive `Activity` recreation (e.g., on `fontScale`, `density`, or `locale` changes), no `ViewModel` constructor argument, lambda, or repository may reference `this@MainActivity` or per-Activity fields. All Activity-independent services (`PackageIndexSource`, `SettingsRepository`, `LocationSource`, `HapticEngine`, `ScheduleAlarmScheduler`, `ProfileCapabilityChecker`, and test overrides) must live in the process-scoped `DryToastAppContainer` (`DryToastApplication`) initialized with `applicationContext`.

7. **Headless Process Completeness & Atomic Persistence:**
   - **Atomic Read-Modify-Write (RMW) Only:** Never read a shared store via `.first()`, mutate a snapshot in a caller, and write it back when background receivers share that store. All partial updates on DataStore / SharedPreferences MUST execute inside an atomic `transform* { current -> ... }` transaction (`DataStore.edit` or synchronized lock).
   - **Headless Receiver Parity:** Every OS-driven state transition (schedule boundary, staged-shadow unlock, boot, time/timezone shift, package install/removal, DPC admin callback, cold NFC tap) MUST reconcile end-to-end inside `DryToastAppContainer` / broadcast receivers **with zero `Activity` or `ViewModel` alive** — including recomputing DPC suspended packages (while protecting system-critical packages) and scheduling the next alarm.

---

## 2. Sensory & UI Contract: Material 3, Navigation 3, Micro-Haptics & Motion

- **Material 3 & Navigation 3 UI Standard (Mandatory `compose-m3-ui` Skill):**
  - Before designing, building, modifying, or reviewing any UI in `:app`, you **MUST** read [`.agent/skills/compose-m3-ui/SKILL.md`](.agent/skills/compose-m3-ui/SKILL.md).
  - Use Jetpack Navigation 3 (`NavDisplay`, `@Serializable` `NavKey` routes, `rememberNavBackStack`) for all screen navigation, preserving sub-screen state across foldable single-pane <-> master-detail posture transitions.
  - Use canonical Material 3 components (`Scaffold` + `TopAppBar`, `ListItem`, `FilterChip`, `SingleChoiceSegmentedButtonRow`, `ModalBottomSheet`, `TimeInput`/`TimePicker`) and semantic `MaterialTheme.colorScheme` roles.
  - **Zero "AI-Slop" UI & Strict Color Tokens:** No `Color(0x...)`, `Color.Black`, or `Color.White` literals outside `Color.kt` (except `SolidColor(Color.White)` vector masks in `DryToastIcons.kt`), no ASCII characters (`"▲"`, `"▼"`, `"→"`) used as icons, no nested bordered box-in-a-box containers, no pinned `"Save"` footer buttons on settings screens, and no `Dialog`s for pickers, lists, or multi-field forms.
  - **Localization, BiDi & Accessibility (`fontScale`):** Use `stringResource(...)` for all user-visible strings (and refresh dynamic command labels on warm-process `locale` changes), respect OS 12/24-hour date-time skeletons, use BiDi-safe `TextDirection` (`ContentOrLtr` / `Content`) with layout-direction-aware caret alignment, and never cap `fontScale` on accessibility text.
  - **Deterministic UI Automation (`testTag` & `testTagsAsResourceId`):** Expose `Modifier.semantics { testTagsAsResourceId = true }` at the root composable and attach structured `Modifier.testTag(...)` identifiers (keyed by entity ID or rule index for repeating/nested items) to all primary interactive controls, tabs, sheets, and repeating list actions so both Compose tests (`onNodeWithTag`) and UiAutomator (`By.res`) can target elements without fragile text or index heuristics.
- **Micro-Haptics (`VibrationEffect.Composition`):**
  - Use `PRIMITIVE_CLICK` / `PRIMITIVE_TICK` for rotary index detents.
  - Use `PRIMITIVE_HEAVY_CLICK` + delayed `PRIMITIVE_TICK` (30ms) for the physical "Relay Snap" on NFC tap.
  - Firm resistance detent on friction-guarded apps.
- **Motion Restraint:**
  - **No bouncy springs.** No overshoot or playful physics.
  - 120Hz-tuned decelerating optical curves (`cubic-bezier(0.16, 1, 0.3, 1)`), durations strictly 80ms–140ms.
  - Hairline Shutter Wipe (1dp rule) anchors transitions.

---

## 3. Engineering Workflow & 1:1 Issue-to-PR Contract

We operate strictly via **Issue-Driven Development (IDD)**:

1. **Every change traces to a GitHub Issue:**
   - Never write code without an active issue.
   - Work is tracked in `.agent/CURRENT_TASK.md` while in progress.
2. **Branch Naming Convention:**
   - `feat/<issue-number>-<short-description>`
   - `fix/<issue-number>-<short-description>`
   - `refactor/<issue-number>-<short-description>`
3. **Commit Message Format:**
   - Format: `type(scope): imperative summary (#issue-number)`
   - Examples:
     - `feat(core): implement 4-tier conflict resolution engine (#12)`
     - `test(core): add edge-case unit tests for intra-tier schedule overlaps (#12)`
     - `fix(search): prevent memory allocation in fuzzy search loop (#15)`
4. **Test-Driven Development (TDD), Contract Parity & Modularity Mandatory:**
   - **Red:** Write unit tests against the `:core` interface or fake. Every test MUST assert observable postconditions (zero vacuous tests).
   - **Green:** Implement the minimum code to pass.
   - **Refactor & File-Size Discipline (~600 LOC Target):** Clean up, verify memory allocations and linting, and proactively split state reducers, persistence mappers, and Compose sub-screens before single files exceed ~600 lines.
   - **Shared `*ContractTest` Parity:** Whenever a `:core` port/repository has both an Android implementation (`:data`/`:app`) and an in-memory test `Fake*`, execute a shared abstract `*ContractTest` (e.g., `SettingsRepositoryContractTest`) against both so fakes never silently drift from production normalization, migrations, or atomicity.
   - **Robolectric Lifecycle Hygiene:** Any unit test instantiating a `ViewModel` directly MUST host it inside a `ViewModelStore` cleared in `finally` (`vmStore.clear()`) so `viewModelScope` unsubscribes from singleton event buses across tests.
5. **PR Review & Merge Invariant (Human Gatekeeper):**
   - **Every PR MUST be reviewed by `garanj` before merge.**
   - The agent MUST assign every created PR to `garanj` (`assignees: ["garanj"]`) and output the direct GitHub review URL to the user.
   - **The agent must NEVER self-merge or bypass review.** Only `garanj` has authority to approve and merge pull requests.
6. **PR Acceptance Gates:**
   - Static architecture & formatting gates (`./gradlew spotlessCheck verifyArchitectureGuardrails lintRelease`) pass.
   - All host JVM tests (`./gradlew test`) pass.
   - Zero `android.*` imports in `:core` and zero raw `Color(...)` / `Color.Black` / `Color.White` literals outside `Color.kt` (enforced automatically by `verifyArchitectureGuardrails`).
   - Host JVM Compose screenshot tests match goldens.
   - PSS memory footprint verified within budget (< 35 MB in CI).
7. **PR Review Feedback & Threaded Reply Protocol:**
   - When `garanj` reviews a PR and leaves review comments:
     a. Fetch all inline review comments via `gh api repos/{owner}/{repo}/pulls/{number}/comments`.
     b. Implement the necessary code/test changes and verify locally with `./gradlew test`.
     c. **Direct Threaded Replies Mandatory:** The agent MUST respond directly to each individual review comment thread via `POST /repos/{owner}/{repo}/pulls/{number}/comments` with `in_reply_to: <comment_id>`, explaining the resolution. Never post solely a top-level summary without replying in-thread.
     d. Push the changes to the feature branch and notify the user with the updated PR link.

---

## 4. Progressive Disclosure Layout for Agents

To optimize token efficiency and agent context:

- **`AGENTS.md`** (this file): Invariants, core rules, DoD, architecture overview.
- **`.agent/ROADMAP.md`**: Breakdown of phases, epics, and planned tasks.
- **`.agent/CURRENT_TASK.md`**: Single source of truth for the active task being developed right now.
- **`.agent/STANDARDS.md`**: Compose stability guidelines, Material 3 & Navigation 3 UI standards, memory benchmarks, code style rules.
- **`.agent/skills/compose-m3-ui/SKILL.md`**: Mandatory Material 3, Navigation 3, and UX design & audit skill for all `:app` UI work.
- **`.agent/issues/`**: Issue templates and ready-to-file specs.
