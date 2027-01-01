---
name: stage3-impl-plan
description: Executes Stage 3 (Implementation Plan) of the agile ASPICE lifecycle. Deconstructs requirements into bite-sized atomic steps, designs SWE.2 architecture, enforces invariants, and prepares Gate 3 review.
---

# Skill: stage3-impl-plan

## Overview
This skill guides the agent through **Stage 3 (Implementation Planning)**. It produces a detailed, step-by-step engineering plan defining the exact components, classes, SQLite migrations, and test mappings before writing production code.

## Subagent Model Pairing ("Zipper Principle" & Persistent Ping-Pong — Core Rule 7)
Reuse the lane's two distinct persistent `TypeName: "self"` subagents via `send_message` (`Rule 7.1`, `Rule 7.2`, `Rule 7.4`):
- **Doing (`--as agent1`)**: **`lane_author`** (**strictly `Model: "inherit"`** = **Gemini 4 Neon High** `MODEL_PLACEHOLDER_M532` — explicitly **NOT** `Model: "pro"`, which resolves to Helium xhigh `M562` — for `tier-a`, complex, and graphical `Rule 8.5` tasks; `Model: "flash"` = **Gemini 4 Hydrogen High** `MODEL_PLACEHOLDER_M530` for routine `tier-b`) — SWE.2 architectural design (layer boundaries, thread safety, SQLite `onCreate`/`onUpgrade` parity, decomposition into atomic steps) is authored by the designated author subagent.
- **Gate 3 Review (`--as agent2`)**: **`lane_reviewer`** (**strictly `Model: "inherit"`** = **Gemini 4 Neon High** `MODEL_PLACEHOLDER_M532` — **NOT** `Model: "flash"` and **NOT** `Model: "pro"` — for **`tier-a`** Gate 3 reviews per `Rules 7.1–7.2`) — Audits structural completeness (1:1 mapping of `REQ`/`TST` to atomic steps, DB migration checklist, concurrency/lifecycle safety, and strict *Code Lock* verification), followed by executing `python3 tools/jira_util.py --as agent2 gate-verdict <SUBTASK_KEY> PASS ...`. *(Under Lean AAA v2 `Rule 3.2`, `tier-b` and `tier-c` bypass Gate 3.)*

## Key Responsibilities (`lane_author` as `agent1` — `Model: "inherit"` Neon High `M532` for `tier-a`/complex/graphical; `Model: "flash"` `M530` for routine `tier-b`)
1. **Architectural Decomposition & Continuous SWE.2 Maintenance (`ATT-5431`)**:
   - Identify clean architecture boundaries: UI (Jetpack Compose), ViewModel (`StateFlow`), Repository, Database (SQLite / Room / ContentProvider), Service (`TrackerService`).
   - Define thread dispatchers (`dbDispatcher`, `Dispatchers.Main`, `Dispatchers.IO`).
   - **Continuous SWE.2 Maintenance**: If the ticket introduces a new subsystem, foreground service, database manager, repository, or requirement prefix family, explicitly schedule an atomic step to update [`docs/architecture.md`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/docs/architecture.md) (component models, requirement allocations, Mermaid dynamic flows, and threading/DB invariants).
   - **Continuous SWE.3 Living Detailed Design Maintenance (`REQ-PRO-114`, Finding C-09)**: Stage 3 plans **reference and update** the living detailed-design documents under `docs/architecture/detailed_design/` rather than replacing them with frozen per-ticket design prose. Whenever a ticket modifies state handling, interfaces, resource constraints, transitions, lifecycle flags, GATT/search queues, fusion/EKF pipelines, or SQLite/repository contracts in any covered core component, explicitly schedule an atomic step to update the corresponding living detailed-design document:
     - `docs/architecture/detailed_design/tracker_service.md` (`TrackerService`, `WorkoutPostProcessingService`)
     - `docs/architecture/detailed_design/banal_service.md` (`BANALService`, `DeviceManager`, `MySensorManager`, `ProxySensor`, `FilterManager`, `MyANTDevice`)
     - `docs/architecture/detailed_design/my_btle_device.md` (`MyBTLEDevice`, `PolarOnlineStreamingBridge`, `PolarOfflineGattCoordinator`)
     - `docs/architecture/detailed_design/fusion_ekf.md` (`SpeedAndLocationDevice_ATTFused`, `AltitudeAndSlopeDevice_ATTFused`, `PhoneCarriageClassifier`, `UnicycleOdometryEkf`, `KinematicAltitudeSlopeEkf`, `ExtendedRtsOdometrySmoother`, `ExtendedRtsAltitudeSlopeSmoother`)
     - `docs/architecture/detailed_design/persistence_managers.md` (`BaseDatabaseManager`, `WorkoutSummariesDatabaseManager`, `WorkoutSamplesDatabaseManager`, `WorkoutClusterDatabaseManager`, `DevicesDatabaseManager`)
     - `docs/architecture/detailed_design/workout_repository.md` (`WorkoutRepository`)
     Verify code parity via `DetailedDesignParityContractTest`.
   - **Target LoC Budgets & Deterministic Tool Enforcement (`REQ-PRO-129.2`, Finding C-09 AC 3)**: Declare explicit target LoC ceilings (`<= 1,500` LoC for new/non-monolith files; strict non-growth for baseline monoliths) in the Stage 3 plan table. LoC budget compliance is verified **deterministically by tooling** (`tools/auto_gate.py` `loc_budgets` check and `ArchitectureConformanceContractTest#testMonolithLocRatchet_noNewOrGrowingGodClasses`) — never rely on gate prose alone.
   - **Opt-In MedTech Profile Hook (`ATT-10844`)**: *Applies ONLY if ticket carries `medtech-profile` or touches physiological ECG/HRV/respiration modules (skip on ordinary tickets).* Enforce pure-JVM DSP segregation (`hrv/`, `physiology/`, ECG/respiration DSP decoupled from UI/BLE/Export per [`docs/engineering/medtech/iec62304_profile.md`](../../../docs/engineering/medtech/iec62304_profile.md) §3.2) and schedule SOUP / Verification Dossier updates where required.
2. **Atomic Step Sequencing & Production Reachability Wiring (`Rule 81` — `ATT-6289`)**:
   - Break down construction into bite-sized, order-dependent steps, mapping each step to specific target files and targeted unit test commands.
   - **Mandatory Reachability Step (`Rule 81`)**: Whenever introducing a new `@Composable` screen/section/dialog, `SensorType` enum, or background importer/backfill engine, explicitly schedule an atomic step to mount it in its live host (`MainActivityWithNavigation` / `AppNavigationDrawer` / `AdvancedTuningScreen` / `SensorGridScreen` / `WorkoutDetailTabbedContent`, `ActivityType.getSensorTypeArray()`, or startup/`WorkManager` hook). Never plan an isolated component without its host wiring, and never plan public `*DatabaseManager`/`Cursor` getters on Repositories (`docs/coding_standards.md` §1.12, §2.5).
3. **Invariant Protection & Rollback Safety**:
   - Explicitly list non-negotiable invariants (backward compatibility, null safety, human decision gate).
   - **UI Consistency & Style Guide Compliance (`docs/design_guidelines.md`)**: If the ticket adds or changes UI, read the **entire** [`docs/design_guidelines.md`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/docs/design_guidelines.md) (especially **§1 Component Selection Matrix** and `TuningFormControls.kt`) and fill the plan's `UI Consistency` section:
     - **2–3 mutually exclusive options** $\rightarrow$ `SingleChoiceSegmentedButtonRow` with `SegmentedButton(..., icon = {})` (or `TuningSegmentedButtonRow` in Expert Settings). **Never** propose `FilterChip` for mutually exclusive mode choices.
     - **Expert Settings (`ui/settings/tuning/categories/`)** $\rightarrow$ Always use the standardized wrappers in `TuningFormControls.kt` (`TuningToggleItem`, `TuningSliderItem`, `TuningSegmentedButtonRow`, `TuningDropdownRow`). Never propose raw unscaled `Switch`, raw `FilterChip`, or nested `ElevatedCard` inside an `ExpertCategoryCard`.
     - **Side-by-Side Action Buttons** $\rightarrow$ Ensure German translations fit on a single line (`maxLines = 1`) on 360dp–412dp screens and that the recommended primary action is the filled `Button` while the secondary/destructive fallback is the `OutlinedButton`.
     - **Anti-"Broken Window" Rule**: If a neighboring file still contains a legacy anti-pattern (e.g., `FilterChip` for a binary toggle), **follow `docs/design_guidelines.md` — never copy a legacy anti-pattern from a sibling file.**
4. **Pre-Submission Architectural Self-Check (`ATT-10186` — Mandatory before `submit-stage <KEY> 3`)**:
   Before invoking `submit-stage <TICKET_KEY> 3`, verify the drafted plan explicitly specifies all four architectural dimensions (missing items are the top driver of `tier-a` Gate 3 `REVISION` bounces):
   - **Invariants**: Non-target metrics, DB/schema compatibility, null/range boundaries, and `Rule 81` live host/caller reachability (`grep`-verified host wiring; zero island components or public `*DatabaseManager`/`Cursor` getters).
   - **Concurrency & Dispatcher Ownership**: Exact thread/dispatcher owner (`Dispatchers.Main`, `Dispatchers.IO`, `dbDispatcher`, single-thread executor, mutex/lock ordering) for every state mutation and callback.
   - **Failure & Rollback Behavior**: Explicit degraded/error handling, SQLite transaction or `try/finally` resource cleanup, and safe rollback/revert path.
   - **Explicit Test Contract & `@Tst` Linkage**: Concrete target test classes/methods, edge cases, and 1:1 `@Tst("TST-...")` method-level annotation targets mapped to every `REQ-*`/`TST-*` in Stage 2 — strictly obeying the **Lean Android Testing Pyramid & Anti-Fragmentation Policy (`Rule 8.10.4`, `docs/coding_standards.md` §5.4a)**: prefer pure-JVM JUnit tests over Robolectric unless `createComposeRule()` UI, SQLite/lifecycle, or `§5.1a` platform shadows are required, name the existing canonical `<ClassUnderTest>Test.kt` / `<Screen>UiTest.kt` suite to extend (max 1 Robolectric UI suite per screen/dialog; never plan net-new `1–3`-test per-ticket Robolectric micro-files), and schedule deletion + `@Tst` repointing (never 1-for-1 Robolectric conversion) when retiring signature-only `*Kt` reflection stubs.
5. **Single-Turn Stage Submission (`submit-stage`) & Concise Deliverable Cap (Rule 60, `ATT-9541`)**:
   - **`tier-a`**: Author `docs/engineering/plans/<TICKET_KEY>_plan.md` using `templates/plan_template.md` in a **concise bullet-and-table format (target $\le 60\text{--}80$ lines)**.
   - **`tier-b` (`ATT-9541`)**: Populate Section 4 (`Implementation Plan`) inside the single combined `docs/engineering/tickets/<TICKET_KEY>.md` and submit `@docs/engineering/tickets/<TICKET_KEY>.md` (no separate `plans/` file).
   - Submit Stage 3 in a single composite CLI call after completing the Pre-Submission Architectural Self-Check above (creates/updates `[Impl-Plan]` sub-task and moves it to `In Überprüfung`):
     ```bash
     python3 tools/jira_util.py --as agent1 submit-stage <TICKET_KEY> 3 @docs/engineering/plans/<TICKET_KEY>_plan.md
     ```
   - **One Commit per Ticket (Core Rule 8)**: Do not create an intermediate git commit for Stage 3; keep changes on the working branch until Stage 5.

## Gate 3 Independent Review Checklist (`lane_reviewer` as `agent2` — strictly `Model: "inherit"` Neon High `M532` for `tier-a`, per Rules 7.1–7.2)
Message the lane's reviewing persistent **`subagent_neon`** (**strictly `Model: "inherit"`** = Gemini 4 Neon High `MODEL_PLACEHOLDER_M532`, explicitly **NOT** `Model: "pro"`) subagent (`send_message`, distinct from `lane_author` per `Rule 7.4`) to audit the `tier-a` Stage 3 plan against this checklist and record the verdict via `--as agent2 gate-verdict`:
1. **Architectural Integrity & Layering**:
   - Verify component boundaries, layering rules (SWE.2), and interface stability. Note: This gate audits the architectural implementation plan document (Stage 3). Under ASPICE / TDD process governance, production code implementation is strictly deferred to Stage 4 after the plan passes Gate 3 audit. Do not penalize Stage 3 for not yet having code modifications in the git diff.
   - If the plan modifies state handling, interfaces, resource constraints, transitions, or concurrency in `TrackerService`, `BANALService` / `DeviceManager` / `ProxySensor`, `MyBTLEDevice`, fusion/EKF (`fusion_ekf.md`), persistence managers (`persistence_managers.md`), or `WorkoutRepository`, verify it references and schedules updates to the living detailed-design document under `docs/architecture/detailed_design/` (`REQ-PRO-114`) rather than replacing it, and verify target LoC budgets are machine-checkable (`tools/auto_gate.py` / `ArchitectureConformanceContractTest`).
2. **Invariant Verification**:
   - Confirm all system invariants, non-target metrics, and file schemas are explicitly protected.
3. **Verification Coverage**:
   - Ensure every proposed change maps to an automated or manual test case in `docs/tests.md`.
4. **UI & Design Guidelines Compliance (`docs/design_guidelines.md`)**:
   - If the plan touches any UI or Settings screen, verify that the `UI Consistency` section strictly adheres to `docs/design_guidelines.md` §1 (`SingleChoiceSegmentedButtonRow` with `icon = {}` for 2–3 exclusive choices, `TuningFormControls.kt` wrappers in `ui/settings/tuning/categories/`, single-line button labels in German). Reject (`REVISION`) any plan that proposes `FilterChip` for exclusive mode choices or raw unscaled `Switch` / nested `ElevatedCard` in Expert Settings.
5. **Gate Verdict (`gate-verdict`) & Handover to `lane_author` (`Rule 7.4`)**:
   - Record the verdict in a single composite CLI call (which closes the sub-task to `Erledigt`, advances the parent ticket to `Implementation`, and automatically injects `stage4-implementation/SKILL.md` into stdout):
     ```bash
     python3 tools/jira_util.py --as agent2 gate-verdict <IMPL_PLAN_SUBTASK_KEY> PASS "<Audit Report>"
     ```
   - After `PASS`, `lane_author` (`--as agent1`, distinct from the Gate 3 `lane_reviewer` per `Rule 7.4`) runs `python3 tools/jira_util.py check-gate <IMPL_PLAN_SUBTASK_KEY>` and executes Stage 4 following the injected `stage4-implementation/SKILL.md`. *(If `REVISION`, stop and return to `lane_author` for plan revision.)*

## Deliverable Template
Use the standardized markdown template located at:
`templates/plan_template.md`
