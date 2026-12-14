# Dry Toast — Architecture & Systems Guide

> **Audience:** Principal architects, senior Android engineers, and core maintainers onboarding onto **Dry Toast** (`com.garan.drytoast`).
> **How to read this guide:** Sections 1–3 establish the 30,000-foot mental model (philosophy, OS trust boundaries, module topology, and the two execution lifecycles). Sections 4–8 zoom progressively into Dry Toast's core engines through structural, sequence, class, and state-machine diagrams. Sections 9–10 cover verification defense-in-depth and the safe-extension playbook.

---

## Table of Contents

1. [Philosophy & System Context ("The Mechanical Instrument")](#1-philosophy--system-context-the-mechanical-instrument)
2. [Module Topology & Hexagonal Port-and-Adapter Architecture](#2-module-topology--hexagonal-port-and-adapter-architecture)
3. [The Two Execution Worlds: Warm UI vs. Cold Headless Process](#3-the-two-execution-worlds-warm-ui-vs-cold-headless-process)
4. [Engine 1 — Domain Model, Cascading Profiles & Trigger State Machine](#4-engine-1--domain-model-cascading-profiles--trigger-state-machine)
5. [Engine 2 — Runtime Coordination & Hardened Mode (DPC)](#5-engine-2--runtime-coordination--hardened-mode-dpc)
6. [Engine 3 — Persistence, Reboot-Staging & Self-Healing](#6-engine-3--persistence-reboot-staging--self-healing)
7. [Offline Anti-Impulse Ceremonies: Second-Device TOTP & Break-Glass](#7-offline-anti-impulse-ceremonies-second-device-totp--break-glass)
8. [Engine 4 — UI, Search, Navigation 3, Foldable Continuity & `< 30 MB` Memory](#8-engine-4--ui-search-navigation-3-foldable-continuity---30-mb-memory)
9. [Verification & Defense-in-Depth Pyramid](#9-verification--defense-in-depth-pyramid)
10. [Architect's Playbook: Safe Extension Checklist](#10-architects-playbook-safe-extension-checklist)

---

## 1. Philosophy & System Context ("The Mechanical Instrument")

Most digital-wellbeing apps fight the Android OS from the outside: they request `AccessibilityService` privileges to scrape active window titles on every UI frame, draw `SYSTEM_ALERT_WINDOW` overlays on top of third-party apps, run persistent foreground services, and phone telemetry home. That approach drains battery, creates severe privacy exposure, and invites cat-and-mouse bypasses.

Dry Toast takes the opposite architectural stance: **it *is* the launcher** (`android.app.role.HOME`). By sitting directly at the intent-dispatch entry point of the phone — and optionally pairing with Android's native enterprise **Device Owner (`DevicePolicyManager`)** APIs in **Hardened Mode** — Dry Toast enforces calm, deliberate phone use using zero surveillance APIs, zero background polling loops, and zero network access.

```mermaid
flowchart LR
    subgraph UserWorld["Physical World & Companion"]
        User["User (Touch, Swipe, Hardware Keys)"]
        NfcTags["Physical NFC Tags (Profile Pucks & Break-Glass Card)"]
        SecondDevice["Second Device Browser (drytoast.app/console — Offline HMAC)"]
    end

    subgraph DryToast["Dry Toast (com.garan.drytoast)"]
        Gate["Intent Gatekeeper & Friction Checkpoints"]
        Coord["ProfileRuntimeCoordinator (Schedules · Geo · NFC · Break-Glass)"]
        Store[("Local Preferences DataStore (allowBackup = false)")]
    end

    subgraph SanctionedOS["Sanctioned Android OS Boundaries"]
        RoleMgr["RoleManager (ROLE_HOME & ROLE_DIALER)"]
        LauncherApps["LauncherApps & UserManager (Personal #0 & Work #10)"]
        Alarms["AlarmManager (Exact Transition Boundaries Only)"]
        Sensors["LocationManager · NfcAdapter · Vibrator (Optional Hardware)"]
        DPM["DevicePolicyManager (Opt-In Hardened Mode Suspension)"]
    end

    subgraph ForbiddenOS["Refused by Design (Never Touched)"]
        A11y["❌ AccessibilityService (No Screen Scraping)"]
        Overlay["❌ SYSTEM_ALERT_WINDOW (No Floating Overlays)"]
        Net["❌ android.permission.INTERNET (Zero Cloud or Telemetry)"]
        Recents["❌ Recents Task-Killing Hacks (OS Owns Overview)"]
    end

    User --> Gate
    NfcTags --> Coord
    SecondDevice -. "Air-Gapped QR + 6-Digit TOTP" .-> Gate
    Coord <--> Store
    Gate <--> Coord
    Gate --> RoleMgr
    Gate --> LauncherApps
    Coord --> Alarms
    Coord --> Sensors
    Coord --> DPM
    DryToast -. "Blocked by CI & Manifest Guardrails" .-x ForbiddenOS
```

### The 7 Prime Invariants

Every design decision in the repository traces back to seven non-negotiable rules. If a proposed feature conflicts with one of these invariants, the feature is redesigned or rejected.

| # | Prime Invariant | Architectural Consequence | Automated Enforcement |
| :- | :--- | :--- | :--- |
| **1** | **Zero `AccessibilityService` Blocking** | Standard mode acts strictly as an **Intent Gatekeeper** on the Home canvas and Search index; OS-level blocking is isolated exclusively to opt-in Device Owner suspension. | [`AndroidManifest.xml`](app/src/main/AndroidManifest.xml), [`ArchitectureAndConfigGuardTest`](app/src/test/kotlin/com/garan/drytoast/ArchitectureAndConfigGuardTest.kt) |
| **2** | **Universal Dialer Safety (`ROLE_DIALER`)** | The active default Phone app is permanently `Direct` (Allowed) across search, profiles, friction, and DPC suspension — emergency and core calling can never be locked out. | [`CascadingResolutionEngine`](core/src/main/kotlin/com/garan/drytoast/core/cascading/CascadingResolutionEngine.kt), [`AndroidAppAccessController`](app/src/main/kotlin/com/garan/drytoast/dpc/AndroidAppAccessController.kt), [`ConfigureAppsRow`](app/src/main/kotlin/com/garan/drytoast/ui/settings/ConfigureAppsRow.kt) |
| **3** | **Pure Kotlin `:core` Module** | `:core` has **zero `android.*` imports** and runs on host JVM in milliseconds. Every OS capability is injected via a port interface in `:core/port`. | `verifyArchitectureGuardrails` in [`build.gradle.kts`](build.gradle.kts), [`ArchitectureBoundaryTest`](core/src/test/kotlin/com/garan/drytoast/core/ArchitectureBoundaryTest.kt) |
| **4** | **Offline & Private by Default** | Zero `android.permission.INTERNET` in the release APK, `android:allowBackup="false"`, zero analytics/crash SDKs, and optional AES-256-GCM encryption on user-exported backups. | Release `aapt2 dump badging` gate in [`ci.yml`](.github/workflows/ci.yml) |
| **5** | **OS-Owned Task Switcher Boundary** | Standard mode never hacks Android's Overview/Recents screen. Kernel-level package suspension (`setPackagesSuspended`) only runs when the user explicitly provisions Device Owner (**Hardened Mode**). | [`AppAccessController`](core/src/main/kotlin/com/garan/drytoast/core/port/AppAccessController.kt) port boundary |
| **6** | **`< 30 MB` PSS Memory Ceiling & Zero `Activity` Leaks** | Typographic UI holds **zero icon `Bitmap` caches**, lazily loads/unloads `LauncherApps` metadata outside Home, and never captures an `Activity` reference inside a `ViewModel`. | [`LazyPackageIndexMemoryInvariantTest`](app/src/test/kotlin/com/garan/drytoast/LazyPackageIndexMemoryInvariantTest.kt), Phone & Tablet `dumpsys meminfo` gate in [`test-emulator-smoke.sh`](scripts/test-emulator-smoke.sh) |
| **7** | **Headless Completeness & Atomic Persistence** | Every OS-driven transition (alarm, boot, timezone shift, package change, cold NFC tap) reconciles end-to-end with **zero `Activity` or `ViewModel` alive**, and all DataStore writes use atomic RMW transactions. | [`DryToastAppContainer`](app/src/main/kotlin/com/garan/drytoast/DryToastApplication.kt), [`SettingsRepositoryContractTest`](app/src/test/kotlin/com/garan/drytoast/ui/settings/SettingsRepositoryContractTest.kt) |

---

## 2. Module Topology & Hexagonal Port-and-Adapter Architecture

Dry Toast uses a strict **Hexagonal (Port-and-Adapter)** dependency graph across three production Gradle modules (`:core`, `:data`, `:app`) plus `:benchmark` and test `:fixtures`. Dependencies point strictly **inward** toward `:core`.

```mermaid
flowchart TD
    subgraph AppModule[":app (~21.1k LOC Kotlin) — UI, Navigation 3, DPC & OS Receivers"]
        UI["Compose M3 Screens & Friction Canvases (home · search · friction · settings · onboarding)"]
        Nav["Navigation 3 & Two-Pane Layout (DryToastNavHost · SettingsTwoPaneSceneStrategy · NavScopeViewModelStoreHolder)"]
        VMs["ViewModels (SearchViewModel · SettingsViewModel)"]
        Container["DryToastAppContainer (Process-Scoped DI & Headless Lifecycles)"]
        AppAdapters["App-Bound Adapters & Manifest Entry Points (AndroidAppAccessController · AndroidScheduleAlarmScheduler · AndroidNfcReaderSource · Receivers)"]
    end

    subgraph DataModule[":data (~2.5k LOC Kotlin) — Android Platform Service Adapters"]
        SettingsData["AndroidSettingsRepository (DataStoreSettingsMapper · JsonCodec · ReplaceFileCorruptionHandler)"]
        PkgData["AndroidPackageIndexSource (LauncherApps · UserManager · Static Manifest Shortcuts)"]
        LocData["AndroidLocationSource (Zero-GMS Cache-First · 30s Cooldown · 5s Cutoff · Telemetry)"]
        SensoryData["AndroidHapticEngine · AndroidAntiMetricsRepository · AndroidWallpaperController"]
    end

    subgraph CoreModule[":core (~4.9k LOC Pure Kotlin — ZERO android.* Imports)"]
        Ports["12 Port Interfaces (SettingsRepository · PackageIndexSource · AppAccessController · LocationSource · NfcReaderSource · ScheduleAlarmScheduler · HapticEngine · etc.)"]
        Engines["Domain Engines (CascadingResolutionEngine · ScheduleHorizonCalculator · ProfileRuntimeCoordinator · SettingsStateReducer · SearchEngine · ConfigBackupCodec · ChallengeResponseVerifier)"]
        Models["Immutable Domain Models (DryToastSettings · StagedSettingsSnapshot · CustomProfile · SavedTrigger · ComponentKey · AppAssignment · AppAccessState)"]
    end

    subgraph BenchmarkModule[":benchmark — Macrobenchmark & Baseline Profiles"]
        Bench["Startup, Frame Timing & BaselineProfileGenerator"]
    end

    UI --> Nav --> VMs
    VMs --> Container
    Container --> AppAdapters
    Container --> DataModule
    VMs --> CoreModule
    AppAdapters --> Ports
    DataModule --> Ports
    Ports --> Models
    Engines --> Ports
    Engines --> Models
    Bench -. "Measures Minified Release APK" .-> AppModule
```

> [!NOTE]
> **Why do some Android adapters live in `:data` while others live in `:app`?**
> `:data` houses pure platform-service adapters (`DataStore`, `LauncherApps`, `LocationManager`, `Vibrator`, `WallpaperManager`, `ACTION_SCREEN_OFF`/`ACTION_USER_PRESENT` anti-metrics) that require only an `applicationContext`. Adapters that must construct explicit `PendingIntent`s or `ComponentName`s targeting manifest-declared components in `:app` — such as [`AndroidAppAccessController`](app/src/main/kotlin/com/garan/drytoast/dpc/AndroidAppAccessController.kt) (targeting [`DryToastDeviceAdminReceiver`](app/src/main/kotlin/com/garan/drytoast/dpc/DryToastDeviceAdminReceiver.kt) and [`MainActivity`](app/src/main/kotlin/com/garan/drytoast/MainActivity.kt)) or [`AndroidScheduleAlarmScheduler`](app/src/main/kotlin/com/garan/drytoast/schedule/AndroidScheduleAlarmScheduler.kt) (targeting [`ScheduleAlarmReceiver`](app/src/main/kotlin/com/garan/drytoast/schedule/ScheduleAlarmReceiver.kt)) — live in `:app` while still implementing `:core/port` interfaces.

### Spatial Codebase Map ("Where to Find Any Concept in 10 Seconds")

| Concept / Responsibility | Canonical Entry Point(s) |
| :--- | :--- |
| **Domain models & value invariants** | [`core/model/`](core/src/main/kotlin/com/garan/drytoast/core/model) ([`DryToastSettings.kt`](core/src/main/kotlin/com/garan/drytoast/core/model/DryToastSettings.kt), [`CustomProfile.kt`](core/src/main/kotlin/com/garan/drytoast/core/model/CustomProfile.kt), [`SavedTrigger.kt`](core/src/main/kotlin/com/garan/drytoast/core/model/SavedTrigger.kt), [`ComponentKey.kt`](core/src/main/kotlin/com/garan/drytoast/core/model/ComponentKey.kt)) |
| **Port contracts between `:core` and Android** | [`core/port/`](core/src/main/kotlin/com/garan/drytoast/core/port) (`12` narrow interfaces + `NoOp*` defaults) |
| **Profile precedence, triggers, Geo/NFC state** | [`CascadingResolutionEngine.kt`](core/src/main/kotlin/com/garan/drytoast/core/cascading/CascadingResolutionEngine.kt), [`ScheduleHorizonCalculator.kt`](core/src/main/kotlin/com/garan/drytoast/core/cascading/ScheduleHorizonCalculator.kt) |
| **Single mutex-guarded runtime coordinator** | [`ProfileRuntimeCoordinator.kt`](core/src/main/kotlin/com/garan/drytoast/core/runtime/ProfileRuntimeCoordinator.kt) |
| **Settings mutations, Lock & Reboot staging** | [`SettingsStateReducer.kt`](core/src/main/kotlin/com/garan/drytoast/core/settings/SettingsStateReducer.kt), [`SettingsNormalizer.kt`](core/src/main/kotlin/com/garan/drytoast/core/settings/SettingsNormalizer.kt) |
| **DataStore wire schema & self-healing** | [`AndroidSettingsRepository.kt`](data/src/main/kotlin/com/garan/drytoast/data/settings/AndroidSettingsRepository.kt), [`DataStoreSettingsMapper.kt`](data/src/main/kotlin/com/garan/drytoast/data/settings/DataStoreSettingsMapper.kt), [`DataStoreSettingsJsonCodec.kt`](data/src/main/kotlin/com/garan/drytoast/data/settings/DataStoreSettingsJsonCodec.kt) |
| **Versioned JSON & AES-256-GCM backups** | [`ConfigBackupCodec.kt`](core/src/main/kotlin/com/garan/drytoast/core/backup/ConfigBackupCodec.kt) |
| **Zero-allocation fuzzy search & shortcuts** | [`SearchEngine.kt`](core/src/main/kotlin/com/garan/drytoast/core/search/SearchEngine.kt), [`FuzzyMatcher.kt`](core/src/main/kotlin/com/garan/drytoast/core/search/FuzzyMatcher.kt), [`IntentGatekeeper.kt`](core/src/main/kotlin/com/garan/drytoast/core/gatekeeper/IntentGatekeeper.kt) |
| **Second-device HMAC-SHA256 TOTP ceremony** | [`ChallengeResponseVerifier.kt`](core/src/main/kotlin/com/garan/drytoast/core/security/ChallengeResponseVerifier.kt), [`SecurityChallengeScreens.kt`](app/src/main/kotlin/com/garan/drytoast/ui/settings/SecurityChallengeScreens.kt) |
| **Hardened Mode (Device Owner / DPC)** | [`AndroidAppAccessController.kt`](app/src/main/kotlin/com/garan/drytoast/dpc/AndroidAppAccessController.kt), [`DpcPolicyBridge.kt`](app/src/main/kotlin/com/garan/drytoast/dpc/DpcPolicyBridge.kt), [`DryToastDeviceAdminReceiver.kt`](app/src/main/kotlin/com/garan/drytoast/dpc/DryToastDeviceAdminReceiver.kt) |
| **Process DI container & headless monitors** | [`DryToastApplication.kt`](app/src/main/kotlin/com/garan/drytoast/DryToastApplication.kt) (`DryToastAppContainer`) |
| **Navigation 3, foldable 2-pane & scoping** | [`DryToastRoute.kt`](app/src/main/kotlin/com/garan/drytoast/DryToastRoute.kt), [`DryToastNavHost.kt`](app/src/main/kotlin/com/garan/drytoast/ui/navigation/DryToastNavHost.kt), [`AdaptiveSettingsLayout.kt`](app/src/main/kotlin/com/garan/drytoast/ui/settings/AdaptiveSettingsLayout.kt), [`NavEntryViewModelStoreDecorator.kt`](app/src/main/kotlin/com/garan/drytoast/ui/navigation/NavEntryViewModelStoreDecorator.kt) |

---

## 3. The Two Execution Worlds: Warm UI vs. Cold Headless Process

The single most important architectural fact in Dry Toast is that **the app operates in two distinct Android lifecycles that must never drift out of sync**:

1. **The Warm Interactive World (`MainActivity` + `ViewModel`s alive):** The user is actively on the Home canvas, searching for an app, completing a friction checkpoint, or editing profiles in Settings.
2. **The Cold Headless World (Zero `Activity` or `ViewModel` alive):** The phone is asleep in the user's pocket at 22:00 when a Bedtime schedule begins, or the device just booted (`BOOT_COMPLETED`), or the user tapped a physical NFC puck from inside another app, or an app was freshly installed while Hardened Mode's `BLOCK_ALL` rule is active.

If state machines lived inside `SearchViewModel` or `MainActivity`, **Hardened Mode would silently fail whenever the launcher UI had been evicted or never opened**. Conversely, if background `BroadcastReceiver`s instantiated their own separate evaluators, they would lose 25-meter Geo exit hysteresis (`previouslyActiveTriggerIds`) and race against foreground UI mutations.

Dry Toast solves this by anchoring all long-lived services and a **single shared [`ProfileRuntimeCoordinator`](core/src/main/kotlin/com/garan/drytoast/core/runtime/ProfileRuntimeCoordinator.kt)** inside the process-scoped [`DryToastAppContainer`](app/src/main/kotlin/com/garan/drytoast/DryToastApplication.kt) (`Application.onCreate`).

```mermaid
flowchart TD
    subgraph ColdTriggers["Cold / Headless OS Entry Points (Zero UI Required)"]
        AlarmRcv["ScheduleAlarmReceiver (Alarms · BOOT_COMPLETED · TIME_SET · TIMEZONE_CHANGED)"]
        AdminRcv["DryToastDeviceAdminReceiver (DEVICE_ADMIN_ENABLED · PROVISIONING_COMPLETE)"]
        LockRcv["SettingsLockReceiver (permission: DUMP — ADB Lock/Unlock/Disable)"]
        NfcAct["NfcTagDispatchActivity (Theme.NoDisplay — NDEF drytoast://tag anywhere in OS)"]
        DynMonitors["Process-Scoped Dynamic Monitors (SCREEN_OFF/ON · USER_PRESENT · LauncherApps · LocationFix · Hardware)"]
    end

    subgraph AppContainer["DryToastAppContainer (Process Singleton — applicationContext Only)"]
        BgScope["backgroundScope (SupervisorJob + Dispatchers.IO + Bounded goAsync Timeouts)"]
        Coordinator["ProfileRuntimeCoordinator (Single Mutex owning Geo/NFC Hysteresis, Latches & latestSnapshot)"]
        Notifier["ScheduleTransitionNotifier (Conflated SharedFlow Wakeup Signal)"]
    end

    subgraph WarmUI["Warm Interactive UI (Created & Destroyed on Demand)"]
        MainAct["MainActivity (singleTask · CATEGORY_HOME)"]
        SearchVM["SearchViewModel (Observes latestSnapshot, Settings, Location, NFC & Notifier)"]
        SettingsVM["SettingsViewModel (Scoped strictly to Settings Nav3 Sub-Graph)"]
    end

    subgraph SideEffects["Atomic OS & Storage Side Effects"]
        Repo[("AndroidSettingsRepository (Preferences DataStore)")]
        DpcCtrl["AndroidAppAccessController (DevicePolicyManager Suspension)"]
        AlarmSched["AndroidScheduleAlarmScheduler (Next Chronological Alarm)"]
    end

    AlarmRcv --> BgScope
    AdminRcv --> BgScope
    LockRcv --> BgScope
    NfcAct --> BgScope
    DynMonitors --> BgScope

    BgScope --> Coordinator
    BgScope --> Notifier

    MainAct --> SearchVM
    MainAct --> SettingsVM
    Notifier -. "Triggers UI Refresh when Alive" .-> SearchVM
    SearchVM <--> Coordinator
    SettingsVM --> Repo

    Coordinator <--> Repo
    Coordinator --> DpcCtrl
    Coordinator --> AlarmSched
```

> [!IMPORTANT]
> **Why `ViewModel`s Must Never Capture `MainActivity`:**
> On Android, changing accessibility `fontScale`, display `density`, system `locale`, or folding/unfolding certain postures destroys and recreates `MainActivity` while retaining `ViewModel` instances across the transition. Because [`DryToastAppContainer`](app/src/main/kotlin/com/garan/drytoast/DryToastApplication.kt) owns every dependency using `applicationContext`, no `ViewModel` or `ViewModelProvider.Factory` ever touches `this@MainActivity` — guaranteeing zero leaked `Activity` hierarchies and keeping total memory comfortably below the 30 MB PSS budget.

---

## 4. Engine 1 — Domain Model, Cascading Profiles & Trigger State Machine

### Core Domain Aggregate Map

All persistent and runtime domain concepts in `:core/model` stem from [`DryToastSettings`](core/src/main/kotlin/com/garan/drytoast/core/model/DryToastSettings.kt). User-editable configuration is cleanly separated from operational runtime state (`nfcLatches`, `dpcSuspendedPackages`, `breakGlassUntilEpochMillis`, `isSettingsLocked`) so backups and Reboot-to-Apply staging (`stagedShadow`) only snapshot editable policy:

```mermaid
classDiagram
    class DryToastSettings {
        +GeneralSettings general
        +BaseProfileSettings baseProfile
        +List~CustomProfile~ customProfiles
        +List~SavedTrigger~ savedTriggers
        +StagedSettingsSnapshot? stagedShadow
        +Map~String,NfcLatchState~ nfcLatches
        +Map~String,NfcDailyUsage~ nfcDailyUsage
        +Boolean isSettingsLocked
        +Set~String~ dpcSuspendedPackages
        +Long? breakGlassUntilEpochMillis
    }

    class StagedSettingsSnapshot {
        +GeneralSettings general
        +BaseProfileSettings baseProfile
        +List~CustomProfile~ customProfiles
        +List~SavedTrigger~ savedTriggers
    }

    class BaseProfileSettings {
        +FrictionChoice defaultFriction
        +Map~ComponentKey,AppAssignment~ appAssignments
        +List~InstalledApp~ quickActions
    }

    class CustomProfile {
        +String id
        +String name
        +Boolean enabled
        +Int priority
        +List~TriggerRule~ activationRules
        +Map~ComponentKey,AppAssignment~ appAssignments
        +ProfileDefaultRule defaultRule
        +FrictionChoice? frictionOverride
    }

    class TriggerRule {
        +List~String~ triggerIds
    }

    class SavedTrigger {
        +String id
        +String name
        +ProfileTrigger trigger
    }

    class ComponentKey {
        +String packageName
        +String activityName
        +Long userSerial
    }

    DryToastSettings *-- BaseProfileSettings
    DryToastSettings *-- "0..*" CustomProfile
    DryToastSettings *-- "0..*" SavedTrigger
    DryToastSettings *-- "0..1" StagedSettingsSnapshot
    BaseProfileSettings --> ComponentKey : keys appAssignments
    CustomProfile *-- "0..*" TriggerRule : OR clauses
    TriggerRule --> "1..*" SavedTrigger : AND triggerIds
    CustomProfile --> ComponentKey : keys appAssignments
```

### Multi-User Component Identity (`ComponentKey`)

Android devices frequently host more than one user profile on the same physical phone — most notably a **Personal Profile (`userSerial = 0`)** alongside a managed **Work Profile (`userSerial = 10+`)** or Android 15 Private Space — and individual packages can expose multiple launcher activities or swap icons via `<activity-alias>`.

Dry Toast identifies every launchable target via [`ComponentKey(packageName, activityName, userSerial)`](core/src/main/kotlin/com/garan/drytoast/core/model/ComponentKey.kt) (serialized compactly as `com.pkg/com.pkg.MainActivity#0`). Personal Slack (`#0`) and Work Slack (`#10`) can therefore hold completely independent rules (e.g., Personal Slack `Blocked` during work hours while Work Slack is `Direct`), while [`CascadingResolutionEngine`](core/src/main/kotlin/com/garan/drytoast/core/cascading/CascadingResolutionEngine.kt) also falls back across `(packageName, userSerial)` if an app update renames its main `<activity-alias>`.

### The App Access Precedence Waterfall

Unlike rigid tier systems where schedules always beat locations, Dry Toast uses a **user-ordered priority cascade ("Top-Wins with Explicit Fallthrough")**, bracketed by two absolute safety short-circuits at the top and the Base Profile at the bottom:

```mermaid
flowchart TD
    Start(["Resolve Access for ComponentKey (pkg / activity # userSerial)"]) --> Tier0

    Tier0{"Tier 0: Safety & Emergency Override — isDefaultDialer (ROLE_DIALER) OR isBreakGlassActive?"}
    Tier0 -- "Yes (Unconditional)" --> DirectOut["AppAccessState.Direct (Immediate Launch · Never Suspended)"]
    Tier0 -- "No" --> EvalTriggers

    EvalTriggers["Evaluate Active SavedTriggers & Sort Active CustomProfiles by ascending priority (0 = Top)"] --> NextProf

    NextProf{"More Active CustomProfiles in Priority Order?"}
    NextProf -- "Yes: Inspect Profile[i]" --> ExplicitCheck

    ExplicitCheck{"Does Profile[i].appAssignments match ComponentKey (exact or same pkg + userSerial)?"}
    ExplicitCheck -- "Standard (Allow)" --> DirectOut
    ExplicitCheck -- "Blocked" --> BlockedOut["AppAccessState.Blocked (Hidden from Home/Search · Suspended in DPC)"]
    ExplicitCheck -- "Guarded" --> GuardedExplicit["AppAccessState.Guarded (AppOverride ?: ProfileOverride ?: BaseDefault)"]

    ExplicitCheck -- "No Explicit Entry" --> DefaultRuleCheck{"Profile[i].defaultRule?"}
    DefaultRuleCheck -- "ALLOW_ALL" --> DirectOut
    DefaultRuleCheck -- "BLOCK_ALL" --> BlockedOut
    DefaultRuleCheck -- "GUARD_ALL" --> GuardedDefault["AppAccessState.Guarded (ProfileOverride ?: BaseDefault)"]
    DefaultRuleCheck -- "FALLTHROUGH" --> NextProf

    NextProf -- "No Active Profile Matched (Cascade Reaches Base Profile)" --> BaseCheck{"BaseProfile.appAssignments for ComponentKey?"}
    BaseCheck -- "Blocked" --> BlockedOut
    BaseCheck -- "Guarded" --> GuardedBase["AppAccessState.Guarded (AppOverride ?: BaseDefault)"]
    BaseCheck -- "Standard or Unassigned" --> DirectOut
```

### Reusable `SavedTrigger`s, DNF (`OR`-of-`AND`s) Rules & Trigger Hysteresis

Triggers are first-class, reusable entities ([`SavedTrigger`](core/src/main/kotlin/com/garan/drytoast/core/model/SavedTrigger.kt)) that can be shared across any number of [`CustomProfile`](core/src/main/kotlin/com/garan/drytoast/core/model/CustomProfile.kt)s. Each profile defines `activationRules: List<TriggerRule>`, structured in **Disjunctive Normal Form (DNF — an `OR` list of `AND` clauses)**:

```mermaid
flowchart LR
    subgraph Rule1["Rule 1 (AND Clause — All Must Be Active)"]
        T1["Schedule Trigger (Mon–Fri 09:00–17:00)"]
        T2["Geo Trigger (Inside Office 200m)"]
    end

    subgraph Rule2["Rule 2 (AND Clause — Single Trigger)"]
        T3["NFC Trigger (Brass Desk Puck)"]
    end

    T1 & T2 --> AndGate["AND"]
    T3 --> OrGate["OR (Any Satisfied Rule)"]
    AndGate --> OrGate
    Enabled["profile.enabled == true"] --> FinalGate["AND"]
    OrGate --> FinalGate
    FinalGate --> Active(["CustomProfile ACTIVE"])
```

Each of the three trigger modalities solves a tricky real-world physical boundary problem:

| Modality | Core Domain Model | Key Boundary & Anti-Flap Mechanics |
| :--- | :--- | :--- |
| **Schedule** | [`ScheduleTrigger`](core/src/main/kotlin/com/garan/drytoast/core/model/ScheduleTrigger.kt) & [`ScheduleHorizonCalculator`](core/src/main/kotlin/com/garan/drytoast/core/cascading/ScheduleHorizonCalculator.kt) | Supports uniform or per-day windows, **overnight wrap-around** (e.g., Monday `22:00–06:30` spills into Tuesday `00:00–06:30`), **continuous All-Day windows** (`00:00–00:00` across consecutive days with zero no-op midnight wakeups), and **DST gap/overlap calculation** via `ZoneRules.getTransition`. |
| **Location (Geo)** | [`GeoTrigger`](core/src/main/kotlin/com/garan/drytoast/core/model/GeoTrigger.kt) & [`AndroidLocationSource`](data/src/main/kotlin/com/garan/drytoast/data/location/AndroidLocationSource.kt) | Pure WGS84 Haversine distance (`INSIDE` or `OUTSIDE` a 100m–5km radius) with a **25-meter exit hysteresis deadband** (`EXIT_HYSTERESIS_METERS = 25.0`): entering an `INSIDE` zone requires `distance <= R`, while exiting requires `distance > R + 25m` (and symmetrically `R - 25m` for `OUTSIDE`), preventing GPS jitter from flapping DPC suspension at zone edges. Zero Google Play Services required: cache-first (`<= 2m`), lowest-power provider (`FUSED → NETWORK → GPS`), 30s cooldown, 5s hard listener cutoff. |
| **Physical NFC** | [`NfcTrigger`](core/src/main/kotlin/com/garan/drytoast/core/model/NfcTrigger.kt) & [`NfcTagDispatchActivity`](app/src/main/kotlin/com/garan/drytoast/nfc/NfcTagDispatchActivity.kt) | Supports `TOGGLE_ON_TAP` and `TIMED_SESSION` (`5..480` min, optional `maxDailyUses` per local calendar day). Dispatched via zero-UI `NDEF_DISCOVERED` (`drytoast://tag`) rather than permanent foreground `enableReaderMode()`, **preserving Google Wallet Host Card Emulation (HCE)** on the Home screen. |

#### The NFC Companion-Condition Latch State Machine ("No Early Taps" & Auto-Unlatch)

When an NFC trigger is combined in an `AND` rule with ambient conditions (e.g., `At Office Geo AND Desk NFC Tag`), naive independent latching creates a bug: tapping the tag at home hours earlier would "pre-arm" the latch and surprise-activate the profile the moment the user walked near the office. [`CascadingResolutionEngine`](core/src/main/kotlin/com/garan/drytoast/core/cascading/CascadingResolutionEngine.kt) enforces strict companion coupling:

```mermaid
stateDiagram-v2
    state "Unlatched (Inactive)" as Unlatched
    state "Latched ON (TOGGLE_ON_TAP or TIMED_SESSION)" as Latched

    [*] --> Unlatched

    Unlatched --> Unlatched : Tap when companion Schedule/Geo AND conditions FALSE (Rejected -> resistanceDetent)
    Unlatched --> Unlatched : Tap when TIMED_SESSION maxDailyUses reached today (Rejected -> resistanceDetent)
    Unlatched --> Latched : Tap when companion AND conditions TRUE & quota available (relaySnap haptic)

    Latched --> Unlatched : Second tap on matching tag (Unlatches OFF -> relaySnap, zero quota used)
    Latched --> Unlatched : TIMED_SESSION expiresAtEpochMillis reached (ScheduleAlarmScheduler wakeup)
    Latched --> Unlatched : Companion Schedule or Geo condition turns FALSE (Auto-unlatches immediately)
```

---

## 5. Engine 2 — Runtime Coordination & Hardened Mode (DPC)

### Optimistic Geo Pre-Read & Single-Mutex Coordination

[`ProfileRuntimeCoordinator`](core/src/main/kotlin/com/garan/drytoast/core/runtime/ProfileRuntimeCoordinator.kt) serializes all runtime transitions under a single coroutine `Mutex` while carefully keeping potentially slow location refreshes (`up to 1.5s` when no cached fix exists) **outside** the lock using an atomic `lockEpoch` counter:

1. Before acquiring `mutex`, `reconcile()` / `processNfcTagScan()` snapshots `preEpoch = lockEpoch`. If enabled Geo profiles exist, it triggers `locationSource.refreshLocation()` outside the lock.
2. Upon entering `mutex.withLock`, if no location refresh waited and `lockEpoch == preEpoch` (no concurrent mutation slipped in), it reuses the pre-read settings snapshot (1 DataStore read instead of 2); otherwise it re-reads the freshest settings inside the lock.
3. Inside the lock, it evaluates [`CascadingResolutionEngine.resolveWorkingSet`](core/src/main/kotlin/com/garan/drytoast/core/cascading/CascadingResolutionEngine.kt) (upgrading to a full `getInstalledComponents()` sweep when Device Owner is active under `BLOCK_ALL` / `GUARD_ALL`), updates Geo/NFC hysteresis state, diff-reconciles DPC package suspension, syncs the single next `AlarmManager` wakeup, and emits an immutable [`ProfileRuntimeSnapshot`](core/src/main/kotlin/com/garan/drytoast/core/runtime/ProfileRuntimeCoordinator.kt) to `latestSnapshot`.

### Guarded App Session Grace Lifecycle in Hardened Mode

In **Hardened Mode** (Device Owner), **both `Blocked` apps and resting `Guarded` apps are suspended at the OS level** via `DevicePolicyManager.setPackagesSuspended(..., true)`. Why suspend `Guarded` apps at rest? Because if a `Guarded` app remained unsuspended in the OS, the user could bypass Dry Toast's friction checkpoint by launching it from Android's Recents switcher, a notification tap, or a widget.

Suspending `Guarded` apps at rest requires a precision **temporary session lease** ([`AndroidAppAccessController.grantGuardedSession`](app/src/main/kotlin/com/garan/drytoast/dpc/AndroidAppAccessController.kt)) with two critical UX and security guarantees:
1. **Mid-Checkpoint `Blocked` Re-Verification:** If a user opens a friction checkpoint at `21:59:50` and a `22:00` `Blocked` schedule crosses before they finish typing/sorting at `22:00:05`, [`SearchViewModel.confirmFrictionAndLaunch`](app/src/main/kotlin/com/garan/drytoast/ui/search/SearchViewModel.kt) re-evaluates live access *both* on the UI thread and on `ioDispatcher` right before calling `grantGuardedSession`, rejecting the launch if the app became `Blocked`.
2. **Never Kill an Active Foreground App Mid-Use:** Calling `setPackagesSuspended(pkg, true)` causes Android to force-stop the target app's foreground UI immediately. Therefore, while the screen remains interactive, a timed grace lease (`1–30` min) **never schedules a foreground kill alarm**. Instead, expiry is enforced cleanly across screen-off ("pocket expiry"), unlock (`ACTION_USER_PRESENT`), or returning Home:

```mermaid
sequenceDiagram
    actor User
    participant SearchVM as SearchViewModel
    participant Coord as ProfileRuntimeCoordinator
    participant DPC as AndroidAppAccessController
    participant DPM as Android DevicePolicyManager
    participant Alarm as ScheduleAlarmScheduler

    Note over DPC,DPM: Resting state: Guarded app is OS-suspended

    User->>SearchVM: Taps Guarded app and completes Friction Checkpoint
    SearchVM->>Coord: resolveAppAccess(component) [Mid-checkpoint Blocked check]
    Coord-->>SearchVM: AppAccessState.Guarded (still permitted)
    SearchVM->>DPC: grantGuardedSession(component, graceDurationMillis)
    DPC->>DPM: setPackagesSuspended([pkg], false)
    DPM-->>DPC: Unsuspended
    SearchVM->>User: Launches target app via LauncherApps.startMainActivity

    alt 0-Minute ("Immediate") Grace Period
        Note over DPC: 5-second handover buffer prevents activity transition race
        User->>SearchVM: Returns Home OR Locks Screen (even 1.5s later)
        SearchVM->>DPC: revokeImmediateGuardedLeases() or expireImmediateGuardedLeases()
        DPC->>DPM: setPackagesSuspended([pkg], true) [Re-suspended immediately]
    else Timed Grace Period (e.g. 5 Minutes)
        Note over User,Alarm: Screen stays ON — zero foreground kill alarm scheduled
        User->>Coord: Locks screen at t + 2m (ACTION_SCREEN_OFF)
        Coord->>Alarm: Schedules pocket-expiry alarm for t + 5m
        alt User wakes or unlocks early at t + 3m (USER_PRESENT or non-keyguard SCREEN_ON)
            User->>Coord: Screen interactive again (< t + 5m)
            Coord->>Alarm: Cancels pocket-expiry alarm (app remains usable)
        else Phone stays asleep in pocket past t + 5m
            Alarm->>Coord: ScheduleAlarmReceiver fires at t + 5m
            Coord->>DPC: reconcileBlockedPackages() sees expired lease
            DPC->>DPM: setPackagesSuspended([pkg], true) [Re-suspended in pocket]
        end
    end
```

### Multi-Layer DPC System-Safety Shield & Self-Healing

When a user enables Hardened Mode with a `BLOCK_ALL` or `GUARD_ALL` profile, `getInstalledComponents()` returns every launchable app on the device. Suspending an active soft keyboard (IME), screen reader (TalkBack), OEM Settings app, or active Device Admin would brick input or trap the user. [`AndroidAppAccessController`](app/src/main/kotlin/com/garan/drytoast/dpc/AndroidAppAccessController.kt) and [`DpcPolicyBridge`](app/src/main/kotlin/com/garan/drytoast/dpc/DpcPolicyBridge.kt) enforce a **6-layer safety filter** before any package reaches `setPackagesSuspended`:

```mermaid
flowchart LR
    Candidates["Candidate Blocked & Resting Guarded Packages"] --> F1

    F1["1. User Boundary: Drop userSerial != 0L (Work Profile isolated)"] --> F2
    F2["2. Dialer & Self: Drop ROLE_DIALER & com.garan.drytoast"] --> F3
    F3["3. Core AOSP: Drop android · systemui · settings · phone · telecom"] --> F4
    F4["4. Dynamic OS Roles: Drop enabled IMEs, Accessibility, Active Admins & /system Settings"] --> F5
    F5["5. 2-Strike Refusal Cap: Cache OS-rejected apps in osRefusedSuspendPackages"] --> F6
    F6["6. Cold-Start Orphan Sweep: Unsuspend orphaned OS-suspended apps if DataStore reset"] --> SafeDPM["DevicePolicyManager.setPackagesSuspended()"]
```

---

## 6. Engine 3 — Persistence, Reboot-Staging & Self-Healing

Dry Toast deliberately avoids SQLite / Room for configuration storage. All configuration and runtime latch state fits in a few kilobytes of structured key-value preferences backed by Jetpack **Preferences DataStore** (`dry_toast_settings.preferences_pb`), governed by an architecture split cleanly into **pure state transitions** (`:core`) and **diff-based wire persistence** (`:data`).

### Pure State Reducer & Atomic RMW Pipeline

No caller in Dry Toast is ever allowed to read `.first()`, mutate a snapshot in memory, and write it back — doing so causes classic lost-update races when background broadcast receivers update NFC latches or DPC suspended packages concurrently with Settings UI toggles. Instead, every mutation runs inside `DataStore.edit` through a single pure pipeline:

```mermaid
flowchart LR
    Caller["UI ViewModel or Headless Receiver"] -- "transform* { ... }" --> Repo["AndroidSettingsRepository (dataStore.edit Mutex)"]
    Repo -- "readPersistedState(prefs)" --> MapperRead["DataStoreSettingsMapper (Raw-String Caches + Per-Section runCatching)"]
    MapperRead --> Norm["SettingsNormalizer (Clamping · Deduplication · Legacy Trigger Synthesis)"]
    Norm --> Reducer["SettingsStateReducer (Pure Kotlin Lock Guard · BOOT_COUNT Promotion · Staging)"]
    Reducer -- "writePersistedStateDiff(prev, next)" --> MapperWrite["DataStoreSettingsMapper (Writes Changed Keys + Coupled Profiles/Triggers)"]
    MapperWrite --> Disk[("dry_toast_settings.preferences_pb + ReplaceFileCorruptionHandler")]
```

### The "Reboot to Apply" (`BOOT_COUNT`) & Settings Lock State Machine

Two anti-impulse persistence controls live entirely inside [`SettingsStateReducer`](core/src/main/kotlin/com/garan/drytoast/core/settings/SettingsStateReducer.kt):

1. **Settings Lock (`isSettingsLocked == true`):** Rejects all user configuration mutations (both live and staged, including `removeApps` uninstall pruning so uninstalling an app cannot erase a locked block rule), while *explicitly permitting* runtime operational writes (`nfcLatches`, `nfcDailyUsage`, `breakGlassUntilEpochMillis`, `dpcSuspendedPackages`, and boot promotion).
2. **Reboot-to-Apply (`requireRebootForSettingsChange == true`):** Turning *on* `requireRebootForSettingsChange` takes effect immediately on live settings. Once active on live settings, any subsequent user configuration edit (`general`, `baseProfile`, `customProfiles`, `savedTriggers`, or JSON backup import) does **not** alter active enforcement (`DryToastSettings`); instead, it writes into `stagedShadow: StagedSettingsSnapshot` alongside Android's kernel boot counter (`Settings.Global.BOOT_COUNT`), surfacing in Settings via `settings.editableSnapshot` and a `"Pending reboot"` banner until the user physically reboots the phone:

```mermaid
stateDiagram-v2
    state "Live Only (stagedShadow == null)" as LiveOnly
    state "Shadow Staged (Live != Editable Shadow, stagedAtBootCount = N)" as Staged
    state "Settings Locked (Config Edits Rejected; Runtime Latches Allowed)" as Locked

    [*] --> LiveOnly

    LiveOnly --> LiveOnly : Edit settings while requireReboot == false (Applies immediately to Live)
    LiveOnly --> LiveOnly : Enable requireReboot = true (Applies immediately to Live)
    LiveOnly --> Staged : Edit config while live.requireReboot == true (Records stagedAtBootCount = N)

    Staged --> Staged : Further user edits mutate stagedShadow (Home, Search & DPC keep enforcing Live)
    Staged --> LiveOnly : Discard Pending Changes OR edit shadow back to match Live (Auto-collapse)
    Staged --> LiveOnly : Device Reboots (currentBootCount > N — Virtual read + BOOT_COMPLETED promotion)

    LiveOnly --> Locked : Lock Settings (UI or ADB DUMP broadcast)
    Staged --> Locked : Lock Settings
    Locked --> LiveOnly : Second-Device TOTP Ceremony or ADB Unlock (no pending shadow)
    Locked --> Staged : Second-Device TOTP Ceremony or ADB Unlock (pending shadow preserved)
```

> [!TIP]
> **Non-Staged Immediate Flags (`withRuntimeFlagsFrom`):**
> Even while `requireRebootForSettingsChange` is active, three UX flags — `themeMode` (OLED Dark vs. Light / E-Ink), `hasCompletedOnboarding`, and `hasSeenFirstRunHint` — propagate immediately across *both* live and `stagedShadow` via `GeneralSettings.withRuntimeFlagsFrom(...)`, and `themeMode` is mirrored synchronously into a tiny `SharedPreferences` file (`dry_toast_startup_theme`) so cold process startup sets the window background before async DataStore I/O completes (zero white-on-black startup flash).

### Four-Layer Persistence Self-Healing & Encrypted Backups

Because Dry Toast runs as the user's pinned `CATEGORY_HOME` launcher, an uncaught `CorruptionException` or `IllegalArgumentException` while reading preferences would crash-loop the home screen. Storage resilience is therefore layered four deep:

1. **File-Level Protobuf Recovery:** [`settingsCorruptionHandler()`](data/src/main/kotlin/com/garan/drytoast/data/settings/AndroidSettingsRepository.kt) attaches `ReplaceFileCorruptionHandler { emptyPreferences() }` to DataStore so truncated `.preferences_pb` files self-heal on both reads and `edit` transactions (paired with [`AndroidAppAccessController`](app/src/main/kotlin/com/garan/drytoast/dpc/AndroidAppAccessController.kt)'s cold-start orphan OS-suspension sweep).
2. **Section-Level Crash Barriers:** [`DataStoreSettingsMapper`](data/src/main/kotlin/com/garan/drytoast/data/settings/DataStoreSettingsMapper.kt) isolates `general`, `quickActions`, `appAssignments`, `savedTriggers` + `customProfiles`, `nfcLatches`, `nfcDailyUsage`, and `stagedShadow` inside independent `runCatching` blocks so corruption in one key never wipes unrelated user rules.
3. **Element-Level Validation:** [`DataStoreSettingsJsonCodec`](data/src/main/kotlin/com/garan/drytoast/data/settings/DataStoreSettingsJsonCodec.kt) wraps each JSON array element in `runCatching`, skipping malformed entries (such as invalid hours or `NaN` coordinates) while preserving valid sibling triggers and profiles.
4. **Domain Normalization & Release Migration Gates:** [`SettingsNormalizer`](core/src/main/kotlin/com/garan/drytoast/core/settings/SettingsNormalizer.kt) clamps bounds, deduplicates Quick Actions (`<= 7`), strips reserved Break-Glass NFC UIDs, and synthesizes reusable `SavedTrigger`s from legacy `v0.2.x` inline triggers — verified continuously against committed binary `.preferences_pb` and `.json` golden fixtures in [`DataStoreReleaseMigrationTest`](data/src/test/kotlin/com/garan/drytoast/data/settings/DataStoreReleaseMigrationTest.kt).

For user portability without cloud accounts, [`ConfigBackupCodec`](core/src/main/kotlin/com/garan/drytoast/core/backup/ConfigBackupCodec.kt) exports and imports versioned JSON snapshots (`format = "drytoast-config"`, `version = 1`) in either plaintext or **authenticated encryption** (`PBKDF2WithHmacSHA256` with 210,000 iterations + 16-byte random salt → 256-bit key → `AES/GCM/NoPadding` with 12-byte IV, 128-bit tag, and version-bound AAD `"drytoast-config:v1"`).

---

## 7. Offline Anti-Impulse Ceremonies: Second-Device TOTP & Break-Glass

A central design puzzle for an offline-only (`INTERNET`-free) focus tool is: **how do you stop the user from impulsively unlocking Settings Lock or disabling Hardened Mode at 23:30 on the very phone they are trying to put down, without relying on a remote server or stranding them in an emergency?**

Dry Toast provides three orthogonal, 100% offline mechanisms:

### 1. Focus-Locked Second-Device TOTP Ceremony (`ChallengeResponseVerifier`)

Both **Unlock Settings** (`DryToastRoute.SettingsLock`) and **Disable Hardened Mode** (`DryToastRoute.DisableHardenedMode`) require a domain-separated 6-digit HMAC-SHA256 response code computed by [`ChallengeResponseVerifier`](core/src/main/kotlin/com/garan/drytoast/core/security/ChallengeResponseVerifier.kt) (and mirrored in static client-side Web Crypto JavaScript at `drytoast.app/console`).

The critical anti-bypass trick is **window-focus rotation**:

```mermaid
sequenceDiagram
    actor User
    participant Phone as Dry Toast Phone (SecurityChallengeScreens + FLAG_SECURE)
    participant Verifier as ChallengeResponseVerifier (Pure Kotlin HMAC-SHA256)
    participant Laptop as Second Device Browser (drytoast.app/console)

    User->>Phone: Opens Unlock Settings or Disable Hardened Mode
    Phone->>Verifier: generateChallenge() -> "482"
    Phone->>User: Renders QR Code + 3-digit Challenge "482" (FLAG_SECURE blocks screenshots)

    alt User tries to cheat on the SAME phone by switching to a browser
        User->>Phone: Leaves Dry Toast window (ON_PAUSE / window focus lost)
        Phone->>Verifier: generateChallenge(previous = "482") -> "917"
        Note over Phone: Old challenge "482" is instantly invalidated
    else User scans QR or enters "482" on a separate device (Laptop / Friend's Phone)
        User->>Laptop: Opens QR link (domain + challenge "482")
        Laptop->>Laptop: Computes 6-digit HMAC-SHA256(secret, "utc5mBucket:domain:482")
        Laptop-->>User: Displays 6-digit unlock code
        User->>Phone: Enters 6-digit code while window kept continuous focus
        Phone->>Verifier: verify(domain, "482", code, now) [Checks buckets -1, 0, +1]
        Verifier-->>Phone: Constant-time match == TRUE
        Phone->>User: Unlocks Settings OR Deactivates Device Owner cleanly
    end
```

### 2. Physical NFC Break-Glass Card (`breakGlassTagUid`)

Users can register a dedicated emergency NFC tag (kept in a wallet, car glovebox, or kitchen drawer) on [`BreakGlassScreen`](app/src/main/kotlin/com/garan/drytoast/ui/settings/BreakGlassScreen.kt):
- Tapping the Break-Glass card anywhere in the OS routes through [`NfcTagDispatchActivity`](app/src/main/kotlin/com/garan/drytoast/nfc/NfcTagDispatchActivity.kt) → [`ProfileRuntimeCoordinator.processNfcTagScan`](core/src/main/kotlin/com/garan/drytoast/core/runtime/ProfileRuntimeCoordinator.kt), immediately granting temporary `AppAccessState.Direct` across all apps (and unsuspending all DPC packages) for the configured duration (`15–120` minutes), armed with an exact `AlarmManager` expiry wakeup. Tapping the Break-Glass card a second time ends the session early.
- **Symmetric Collision Invariant:** A physical NFC tag UID registered as Break-Glass can never simultaneously exist in a profile `SavedTrigger` (enforced symmetrically in UI sheets, [`ConfigBackupCodec`](core/src/main/kotlin/com/garan/drytoast/core/backup/ConfigBackupCodec.kt), and [`SettingsNormalizer`](core/src/main/kotlin/com/garan/drytoast/core/settings/SettingsNormalizer.kt)).

### 3. Desktop ADB Escape Hatch (`SettingsLockReceiver`)

[`SettingsLockReceiver`](app/src/main/kotlin/com/garan/drytoast/settings/SettingsLockReceiver.kt) exposes explicit broadcast actions (`LOCK_SETTINGS`, `UNLOCK_SETTINGS`, `DISABLE_HARDENED_MODE`, `SYNC_HARDENED_MODE`) protected by `android.permission.DUMP` — callable from a USB-connected computer via `adb shell am broadcast` (or WebADB on `drytoast.app/console`), while remaining completely uncallable by third-party Android apps on the device.

---

## 8. Engine 4 — UI, Search, Navigation 3, Foldable Continuity & `< 30 MB` Memory

### Zero-Allocation Fuzzy Search, Static Shortcuts & Decisive Auto-Launch

Swiping up anywhere on the Home canvas opens [`DryToastSearchSurface`](app/src/main/kotlin/com/garan/drytoast/ui/search/DryToastSearchSurface.kt) backed by [`SearchEngine`](core/src/main/kotlin/com/garan/drytoast/core/search/SearchEngine.kt) and [`FuzzyMatcher`](core/src/main/kotlin/com/garan/drytoast/core/search/FuzzyMatcher.kt). Every candidate label is NFD/ASCII-normalized **once** when the package index loads so per-keystroke scoring performs **zero heap string allocations** across hundreds of apps:

```mermaid
flowchart LR
    Key["User Keystroke"] --> NormQ["FuzzyMatcher.normalize(query) (Once per keystroke)"]
    NormQ --> Actions["1. Built-In Actions (:settings · :wallpaper · :feedback — Contiguous/Acronym Match)"]
    NormQ --> ModeBranch{"Effective Profile defaultAccess == Blocked?"}

    ModeBranch -- "Yes (Bedtime / Lockout Fast-Path)" --> GateFirst["O(1) IntentGatekeeper Filter FIRST -> Fuzzy-score only surviving Allowed/Guarded apps"]
    ModeBranch -- "No (Standard Fast-Path)" --> FuzzyFirst["Zero-Alloc Fuzzy Score FIRST -> Query Gatekeeper only on matched apps"]

    GateFirst & FuzzyFirst --> Shortcuts["3. Static Manifest Shortcuts (query >= 2 chars · 'app verb' split · inherits parent Gatekeeper access)"]
    Actions & Shortcuts --> Rank["Rank by Score & Alphabetical Tie-Break"]
    Rank --> AutoCheck{"Single Decisive Match (Direct & not Backspacing)?"}
    AutoCheck -- "Yes" --> InstantLaunch["Auto-Launch Immediately"]
    AutoCheck -- "No / Guarded" --> RenderList["Render Typographic Results (Guarded items route to Friction Checkpoint)"]
```

### Jetpack Navigation 3 & Adaptive Two-Pane Foldable Continuity

All navigation in `:app` runs on **Jetpack Navigation 3 (`androidx.navigation3`)** using `@Serializable` [`DryToastRoute`](app/src/main/kotlin/com/garan/drytoast/DryToastRoute.kt) keys owned by `rememberNavBackStack` inside [`DryToastNavHost`](app/src/main/kotlin/com/garan/drytoast/ui/navigation/DryToastNavHost.kt).

On large screens (`width >= 600.dp` — tablets and unfolded inner foldable displays), [`SettingsTwoPaneSceneStrategy`](app/src/main/kotlin/com/garan/drytoast/ui/settings/AdaptiveSettingsLayout.kt) dynamically composes `DryToastRoute.Settings` (left master rail) side-by-side with the active detail destination (`ConfigureApps`, `Profiles`, `HardenedMode`, or `BreakGlass`) **from the exact same Navigation 3 backstack**:

- Unfolding a foldable phone while deep inside `Profiles` transitions seamlessly from single-pane into `[Settings | Profiles]` master-detail without losing open editor drafts.
- All `ModalBottomSheet` editors use [`rememberRestorableModalBottomSheetState()`](app/src/main/kotlin/com/garan/drytoast/ui/settings/DryToastTimeInputDialog.kt) so back-to-back multi-stage foldable configuration recreations (`wm size` followed immediately by `wm density`) restore directly to `SheetValue.Expanded` rather than snapshotting transient `SheetValue.Hidden`.

### How Dry Toast Stays Under `< 30 MB` Total PSS

A typical modern Android Compose launcher consumes 90–180 MB of RAM because it eagerly loads `PackageManager` labels and rasterizes dozens of `Bitmap` app icons into memory at startup. Dry Toast idles at **~22–25 MB PSS on phones** (and **< 31.5 MB PSS** even under headless CI SwiftShader software rendering on a `2560×1600` tablet viewport) through four deliberate mechanisms:

```mermaid
flowchart TD
    Boot["Cold Home Startup (DryToastRoute.Home)"] --> Ambient["1. Lazy Ambient Home (< 25 MB PSS): Zero LauncherApps queries at boot; renders only <= 7 DataStore Quick Actions + Anti-Metrics + Zero Icon Bitmaps"]

    Ambient -- "User swipes up to Search" --> SearchLoad["2. On-Demand Search Index (SearchViewModel): Lazily resolves InstalledApps & Static Shortcuts on IO; pre-normalizes search keys ONCE"]

    Ambient -- "User opens Settings" --> SettingsGraph["3. Nav3 Graph-Scoped SettingsViewModel (NavScopeViewModelStoreHolder): Even inside Settings root, LauncherApps stays unloaded until ConfigureApps or QuickAction picker mounts"]

    SettingsGraph -- "User pops Settings back to Home" --> Evict["4. Automatic Scope Eviction: NavEntryDecorator.onPop clears ViewModelStore -> SettingsViewModel.onCleared() -> releaseLoadedApps() unregisters callback & frees lists"]
    Evict --> Ambient
```

### Sensory, Motion & Accessibility Contract

- **Semantic Monochrome Tokens Only:** [`Color.kt`](app/src/main/kotlin/com/garan/drytoast/ui/theme/Color.kt) and [`Theme.kt`](app/src/main/kotlin/com/garan/drytoast/ui/theme/Theme.kt) define two high-contrast semantic Material 3 `ColorScheme`s — pure-black **OLED Dark** (`#000000`) and crisp black-on-white **Light / E-Ink** (`#FFFFFF`, designed for reflective E-Ink Android devices). Raw `Color(...)`, `Color.Black`, or `Color.White` literals outside `Color.kt` fail `./gradlew verifyArchitectureGuardrails`.
- **120Hz Optical Motion (Zero Springs):** [`DryToastMotion`](app/src/main/kotlin/com/garan/drytoast/ui/motion/DryToastMotion.kt) uses short (`80ms–140ms`) decelerating optical curves (`cubic-bezier(0.16, 1, 0.3, 1)`) and 1dp hairline dividers — never bouncy spring physics.
- **Tactile Micro-Haptics:** [`AndroidHapticEngine`](data/src/main/kotlin/com/garan/drytoast/data/haptics/AndroidHapticEngine.kt) maps `VibrationEffect.Composition` primitives to mechanical detents (`PRIMITIVE_TICK` rotary detents, firm `resistanceDetent` on blocked/rejected actions, and `PRIMITIVE_HEAVY_CLICK` + delayed `30ms` `PRIMITIVE_TICK` physical **"Relay Snap"** on NFC tag latches).
- **Three Intentional Friction Checkpoints:**
  1. **Typed Intention ([`TypedIntentionSurface`](app/src/main/kotlin/com/garan/drytoast/ui/friction/TypedIntentionSurface.kt) + [`TypedIntentionSession`](core/src/main/kotlin/com/garan/drytoast/core/friction/TypedIntentionSession.kt)):** Prompt phrase matching with Unicode NFD accent-folding completion and anti-paste guarding.
  2. **Drag Sort ([`DragSortSurface`](app/src/main/kotlin/com/garan/drytoast/ui/friction/DragSortSurface.kt) + [`DragSortSession`](core/src/main/kotlin/com/garan/drytoast/core/friction/DragSortSession.kt)):** Tactile sequence-matching puzzle with deterministic collision-free layout.
  3. **Deliberate Pause / Toaster ([`CaretTracingSurface`](app/src/main/kotlin/com/garan/drytoast/ui/friction/CaretTracingSurface.kt) + [`ToasterIsometricScene`](app/src/main/kotlin/com/garan/drytoast/ui/friction/ToasterIsometricScene.kt)):** Pure vector 2.5D isometric mechanical toaster countdown (`Canvas` geometry in [`ToasterLoafGeometry`](app/src/main/kotlin/com/garan/drytoast/ui/friction/ToasterLoafGeometry.kt), zero bitmap assets).
- **10-Locale i18n, BiDi & Uncapped `fontScale`:** Full translations across `en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt-rBR`, and `sv` (enforced by [`LocalizationParityGuardTest`](app/src/test/kotlin/com/garan/drytoast/LocalizationParityGuardTest.kt)), OS 12/24-hour clock skeletons, warm-process `onLocaleChanged` app/command label refresh, BiDi-safe `TextDirection.ContentOrLtr`, uncapped accessibility `fontScale`, and deterministic `Modifier.testTag` + `testTagsAsResourceId = true` coverage across all interactive controls.

---

## 9. Verification & Defense-in-Depth Pyramid

Because Dry Toast acts as both `ROLE_HOME` and an optional `DevicePolicyManager` Device Owner, tests cannot rely on happy-path mocks that drift from Android OS behavior. Verification is structured as a **5-layer pyramid** executed on every pull request in [`.github/workflows/ci.yml`](.github/workflows/ci.yml):

```mermaid
flowchart BT
    L1["Layer 1 — Static & Architectural Guardrails (< 5s): Spotless · LintRelease · verifyArchitectureGuardrails · 625-LOC UI Budgets · 10-Locale Parity"]

    L2["Layer 2 — Pure :core Unit Suite & Differential Fuzzing (< 5s): 210+ JVM Tests · DST Horizon · Shared SettingsRepositoryContractTest · Differential Fuzzing"]

    L3["Layer 3 — Robolectric Platform, Migration & Visual Goldens (~3m): 800+ SDK 29–35 Tests · DataStoreReleaseMigrationTest (v0.2.4, v0.4.0, v0.5.3 .preferences_pb) · 45 Roborazzi Goldens"]

    L4["Layer 4 — Live Android 14 Emulator & Real DPC Suite (~8m): 29 Instrumented Tests · Real dpm set-device-owner Suspension · IME/Dialer Safety · Foldable Recreations · < 35 MB PSS Gate"]

    L5["Layer 5 — Live Multi-Release R8 APK Upgrade Gate (~35s): scripts/test-emulator-upgrade.sh (v0.2.4 -> v0.4.0 -> v0.5.3 -> HEAD R8 app-release.apk) + Zero-INTERNET Badging Audit"]

    L1 --> L2 --> L3 --> L4 --> L5
```

> [!WARNING]
> **Two Mandatory Test Hygiene Rules:**
> 1. **Shared `*ContractTest` Parity:** Any change to [`SettingsRepository`](core/src/main/kotlin/com/garan/drytoast/core/port/SettingsRepository.kt) semantics must be asserted inside [`SettingsRepositoryContractTest`](app/src/test/kotlin/com/garan/drytoast/ui/settings/SettingsRepositoryContractTest.kt) so [`FakeSettingsRepository`](app/src/test/kotlin/com/garan/drytoast/ui/settings/FakeSettingsRepository.kt) and [`AndroidSettingsRepository`](data/src/main/kotlin/com/garan/drytoast/data/settings/AndroidSettingsRepository.kt) never diverge.
> 2. **Robolectric `ViewModelStore` Cleanup:** Any Robolectric test instantiating a `ViewModel` directly must host it inside a `ViewModelStore` cleared in `finally { vmStore.clear() }` so `viewModelScope` unsubscribes from singleton flows ([`ScheduleTransitionNotifier`](app/src/main/kotlin/com/garan/drytoast/schedule/AndroidScheduleAlarmScheduler.kt)) before test teardown.

---

## 10. Architect's Playbook: Safe Extension Checklist

When designing or reviewing a new feature in Dry Toast, walk through these four checklists to guarantee zero regressions across persistence, headless execution, DPC safety, and memory:

### A. Adding a New Persisted Setting or Domain Entity
1. **Model & Normalization (`:core`):** Add the field to [`GeneralSettings`](core/src/main/kotlin/com/garan/drytoast/core/model/GeneralSettings.kt) / [`BaseProfileSettings`](core/src/main/kotlin/com/garan/drytoast/core/model/BaseProfileSettings.kt) / [`CustomProfile`](core/src/main/kotlin/com/garan/drytoast/core/model/CustomProfile.kt) / [`StagedSettingsSnapshot`](core/src/main/kotlin/com/garan/drytoast/core/model/DryToastSettings.kt), clamp/normalize it in [`SettingsNormalizer`](core/src/main/kotlin/com/garan/drytoast/core/settings/SettingsNormalizer.kt), and route mutations through [`SettingsStateReducer`](core/src/main/kotlin/com/garan/drytoast/core/settings/SettingsStateReducer.kt) (deciding explicitly whether it stages behind `requireRebootForSettingsChange` or propagates immediately via `withRuntimeFlagsFrom`).
2. **Wire Persistence (`:data`):** Add the `Preferences.Key` to [`DataStoreSettingsMapper`](data/src/main/kotlin/com/garan/drytoast/data/settings/DataStoreSettingsMapper.kt) with a safe default when absent on historical `.preferences_pb` files, wrap complex JSON parsing in a per-section `runCatching` barrier + raw-string memoization cache, and verify `DataStoreReleaseMigrationTest` passes.
3. **Backup & Restore (`:core/backup`):** Add the field with a backward-compatible default in [`ConfigBackupCodec`](core/src/main/kotlin/com/garan/drytoast/core/backup/ConfigBackupCodec.kt) so `v0.2.4`–`v0.5.x` backups still import cleanly.
4. **Contract Parity:** Add a round-trip and staging test to [`SettingsRepositoryContractTest`](app/src/test/kotlin/com/garan/drytoast/ui/settings/SettingsRepositoryContractTest.kt).

### B. Adding a New Trigger Condition or OS-Driven State Transition
1. **Headless Parity First:** Ask: *"What happens if this transition occurs at 03:00 while `MainActivity` and all `ViewModel`s are dead?"* Ensure the signal routes into [`DryToastAppContainer`](app/src/main/kotlin/com/garan/drytoast/DryToastApplication.kt) → [`ProfileRuntimeCoordinator`](core/src/main/kotlin/com/garan/drytoast/core/runtime/ProfileRuntimeCoordinator.kt) on `backgroundScope` (with bounded `goAsync()` handling if triggered by a `BroadcastReceiver`).
2. **Alarm Horizon Integration:** If the state has a deterministic future expiry timestamp, include it in `ProfileRuntimeCoordinator.resolveExtraAlarmExpiryMillis` or [`ScheduleHorizonCalculator`](core/src/main/kotlin/com/garan/drytoast/core/cascading/ScheduleHorizonCalculator.kt) so `ScheduleAlarmScheduler` arms the exact next wakeup without polling.

### C. Adding or Modifying Hardened Mode (`DevicePolicyManager`) Enforcement
1. **System & Emergency Exemptions:** Never apply restrictive DPC policies to `ROLE_DIALER`, `com.garan.drytoast`, `PROTECTED_SYSTEM_PACKAGES`, `DpcPolicyBridge.resolveProtectedSystemPackages()` (active IMEs, enabled AccessibilityServices, active Device Admins, `/system` Settings apps), or non-owner `userSerial != 0L` profiles, and always lift restrictions while `isBreakGlassActive` is true.
2. **Reinstall & Deactivation Parity:** Remember that uninstalling and reinstalling a third-party app resets per-package OS state in `PackageManagerService` — always verify live OS state or invalidate fast-path caches on `notifyPackageTopologyChanged()`, and explicitly clear every applied DPC policy inside `AndroidAppAccessController.deactivateHardenedMode()`.
3. **Real DPC Emulator Test:** Add an instrumented test under `app/src/androidTest/kotlin/com/garan/drytoast/dpc/` exercising real `DevicePolicyManager` APIs as active Device Owner.

### D. Adding or Modifying Compose UI Screens (`:app`)
1. **Material 3 & Navigation 3:** Follow [`.agent/skills/compose-m3-ui/SKILL.md`](.agent/skills/compose-m3-ui/SKILL.md): `@Serializable` [`DryToastRoute`](app/src/main/kotlin/com/garan/drytoast/DryToastRoute.kt) destination (with `SettingsTwoPaneSceneStrategy.detailMetadata(...)` if part of Settings), semantic `MaterialTheme.colorScheme` tokens only, `rememberRestorableModalBottomSheetState()` for sheets, `stringResource(...)` across all 10 `values*/strings.xml` files, and structured `Modifier.testTag(...)` identifiers.
2. **File-Size & Memory Discipline:** Keep decomposed UI files under the `625`-line guardrail (`~600` LOC target), never load `LauncherApps` metadata on the cold `Home` route, and never pass an `Activity` into a `ViewModel`.
