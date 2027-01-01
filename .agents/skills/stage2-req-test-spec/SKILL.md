---
name: stage2-req-test-spec
description: Executes Stage 2 (Requirement & Test Specification) of the agile ASPICE lifecycle. Formulates formal requirements (REQ-XXX), test cases (TST-XXX), Given-When-Then acceptance criteria, 9-language localization parity, and synchronizes living documentation.
---

# Skill: stage2-req-test-spec

## Overview
This skill guides the agent through **Stage 2 (Requirement & Test Specification)**. It defines the formal requirement (`REQ-XXX`) and the concrete verification procedures (`TST-XXX`) required to validate the feature or fix prior to planning software construction.

## Subagent Model Pairing ("Zipper Principle" & Persistent Ping-Pong — Core Rule 7)
Reuse the ticket's two persistent `TypeName: "self"` subagents via `send_message` (obeying `Rule 7.2`: `Model: "flash"` = Gemini 4 Hydrogen High `M530`; strictly `Model: "inherit"` = Gemini 4 Neon High `M532`, NOT `Model: "pro"`, for `tier-a`/complex/graphical tasks):
- **Doing (`--as agent1`)**: **`subagent_flash`** (`Model: "flash"`, Hydrogen High `M530` — already warm from auditing Gate 1 on `tier-a`, or authoring Section 2–3 on routine `tier-b`) — Translating the approved Stage 1 analysis into formal `REQ-XXX` (`SHALL`), `TST-XXX` (`Given-When-Then`), and 9-locale string tables is structured specification drafting.
- **Gate 2 Review (`--as agent2`)**: **`subagent_neon`** (`Model: "inherit"`, Gemini 4 Neon High `M532` — explicitly NOT `Model: "pro"`; applies to `tier-a` / complex / graphical tasks; under `Rule 3.2`, `tier-b` and `tier-c` bypass Gate 2) — Deep semantic scrutiny challenging whether the specified tests genuinely prove the fix/invariants and auditing all 4 fields of *Chesterton's Fence*, followed by executing `python3 tools/jira_util.py --as agent2 gate-verdict <SUBTASK_KEY> PASS ...`.

## Key Responsibilities (`subagent_flash` as `agent1` — `Model: "flash"` `M530`)
1. **Requirement Formulation (`REQ-XXX`)**:
   - Write clear SHALL/MUST clauses, structured architectural constraints, and Given-When-Then acceptance criteria.
   - Insert new requirement rows into the appropriate domain shard under `docs/requirements/` (`docs/requirements.md` master index) using the multi-line section format:
   - **`SYS.2` / `SYS.3` System Traceability & Impact Check (`REQ-PRO-131.4`, `ATT-8201`)**: For any `SYSTEM_REFINED_PREFIXES` requirement (`CON`, `FIL`, `FUSION`, `SEN`, `TRK`, `WEA`, `DAT`, `EXP`, `EXT`, `MIG`, `GEO`, `MAP`, `NAV`, `ROU`, `CLM`, `RAD`), populate `- **System Requirement(s)**:` with an authentic `SYSREQ-*` parent (or `Derived (SW-only)` rationale) and specify any required `SYS.2` (`docs/system/sysreq_*.md`) or `SYS.3` (`docs/system/system_architecture.md`, `system_context.md`) updates when external sensors, RF protocols, platform HALs, or cloud APIs change.
   - **Opt-In MedTech Profile Hook (`ATT-10844`)**: *Applies ONLY if ticket carries `medtech-profile` or touches physiological ECG/HRV/respiration modules (skip on ordinary tickets).* Link risk-control requirements/tests (`HAZ-XXX`/`REQ-SAF-*`/`TST-SAF-*`), verify `🐞` non-medical disclaimer parity if UI/export strings change, and reference [`docs/engineering/medtech/iec62304_profile.md`](../../../docs/engineering/medtech/iec62304_profile.md).
     ```markdown
     ### REQ-DOM-NNN: Formal Title [Planned]
     - **Tests**: `TST-DOM-NNN`
     - **Priority**: Critical / High / Medium / Low
     - **Type**: Functional / Non-Functional
     - **Verification Method**: Unit / Integration / On-Device Manual / Review / Formal Analysis
     - **Implementation**: `TargetComponent.kt`
     - **Rationale**: Architectural justification...
     - **Description**: Normative contract specification...
     ```
   - (or conduct Chesterton's Fence archaeology if modifying existing lines).
   - Bump `**Version**` patch (keeping `**Status**: Reviewed` and updating `Change History`) on any modified living requirement/test shard (`docs/requirements/*.md`, `docs/tests/*.md`) per `REQ-PRO-120`.
   - Validate governance via `python3 tools/verify_requirement_governance.py`.
2. **Test Specification (`TST-XXX`)**:
   - Specify deterministic unit, repository, ViewModel, database, and UI test cases obeying the **Lean Android Testing Pyramid & Anti-Fragmentation Policy (`Rule 8.10.4`, `docs/coding_standards.md` §5.4a)**: default to pure-JVM JUnit tests for ViewModels, state reducers, repositories, formatters, chart/geometry math, and parsers (reserving Robolectric strictly for `createComposeRule()` UI, SQLite/lifecycle, or `§5.1a` platform shadows), and name the existing canonical `<ClassUnderTest>Test.kt` or `<Screen>UiTest.kt` suite to extend (max 1 Robolectric UI suite per screen/dialog; never specify net-new `1–3`-test per-ticket Robolectric micro-files or 1-for-1 Robolectric replacements for deleted signature-only reflection stubs).
   - Include 9-language localization audit (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`) ensuring zero missing entries, matching format specifiers, and literal `\n` linebreaks (never XML entity `&#10;` which AAPT2 collapses).
   - Synchronize the appropriate domain shard under `docs/tests/` (`docs/tests.md` master index) with the new test definition.
3. **Traceability Matrix**:
   - Map all test cases to requirement IDs in a structured markdown table.
4. **Single-Turn Stage Submission (`submit-stage`) & Concise Deliverable Cap (Rule 60, `ATT-9541`)**:
   - **`tier-a`**: Author `docs/engineering/test_specs/<TICKET_KEY>_test_spec.md` using `templates/test_spec_template.md` in a **concise bullet-and-table format (target $\le 60\text{--}80$ lines)**.
   - **`tier-b` (`ATT-9541`)**: Populate Section 3 (`REQ / TST Delta`) inside the single combined `docs/engineering/tickets/<TICKET_KEY>.md` and submit `@docs/engineering/tickets/<TICKET_KEY>.md` (no separate `test_specs/` file).
   - Submit Stage 2 in a single composite CLI call (creates/updates `[Req & Test Spec]` sub-task and moves it to `In Überprüfung`):
     ```bash
     python3 tools/jira_util.py --as agent1 submit-stage <TICKET_KEY> 2 @docs/engineering/test_specs/<TICKET_KEY>_test_spec.md
     ```
   - **One Commit per Ticket (Core Rule 8)**: Do not create an intermediate git commit for Stage 2; keep changes on the working branch until Stage 5.

## Gate 2 Independent Review Checklist (`subagent_neon` as `agent2` — `Model: "inherit"` Neon High `M532`, Fused with Stage 3 Doing)
Message the ticket's persistent `subagent_neon` (`Model: "inherit"`, Gemini 4 Neon High `M532`, `send_message`) to audit the Stage 2 deliverable and living documentation against this checklist, record the verdict via `--as agent2 gate-verdict`, and **immediately execute Stage 3 Doing (`--as agent1`) in the same turn if Gate 2 is `PASS`**:
1. **Requirement Phrasing Standards**:
   - Verify standard syntax: `SHALL` for functional behavior, `MUST` for technical constraints.
   - Verify atomic, unambiguous, system-centric, and state-oriented descriptions (not implementation steps).
   - Verify explicit `Given-When-Then` acceptance criteria and System Invariants.
   - **User Scope Grounding (`ATT-1250`)**: Verify requirements strictly focus on the scoped feature or bugfix. Do NOT require expanding requirements to unrelated components or unrequested workflows.
2. **Test Case Traceability**:
   - Verify concrete test procedure and expected result in `docs/tests.md`.
   - Ensure complete bidirectional traceability between requirements and test cases.
   - **Stage Awareness**: In Gate 2 (Stage 2), test cases and procedures are SPECIFIED in `docs/tests.md` and the deliverable. Implementation code and unit test files are constructed during Stage 4. Do NOT reject Gate 2 for uncommitted test code files.
3. **Requirement Archaeology (Chesterton's Fence)**:
   - If existing requirements are modified, relaxed, or replaced in `docs/requirements.md`, verify presence and validity of the 4-field archaeology section:
     - `Original Requirement ID & Target`
     - `Historical Origin & Commit Trace`
     - `Root Reason for Existing Formulation` ("Why was this fence built?")
     - `Preservation of Core Invariants` ("Why is it safe to modify now?")
   - Net-new requirements (novel IDs absent from base) are exempt from this hurdle.
5. **Requirement Attributes Audit (`REQ-PRO-077`, SWE.1 BP2)**:
   - Verify that new or modified requirements explicitly define valid `Priority` (`Critical`, `High`, `Medium`, `Low`), `Type` (`Functional`, `Non-Functional`), and `Verification Method` (`Unit`, `Integration`, `On-Device Manual`, `Review`, `Formal Analysis`) attributes in living docs and the Stage 2 deliverable.
4. **Gate Verdict (`gate-verdict`) + Fused Stage 3 Continuation (Rule 60)**:
   - Record the verdict in a single composite CLI call (which closes the sub-task to `Erledigt`, advances the parent ticket to `Implementation Plan`, and automatically injects `stage3-impl-plan/SKILL.md` into stdout):
     ```bash
     python3 tools/jira_util.py --as agent2 gate-verdict <TEST_SPEC_SUBTASK_KEY> PASS "<Audit Report>"
     ```
   - If `PASS`, **immediately proceed in the same turn** to execute Stage 3 (`--as agent1`) following the injected `stage3-impl-plan/SKILL.md`. *(If `REVISION`, stop and report back.)*

## Deliverable Template
Use the standardized markdown template located at:
`templates/test_spec_template.md`
