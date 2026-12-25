---
name: stage1-analysis
description: Executes Stage 1 (Problem Domain & Root Cause Analysis) of the agile ASPICE lifecycle. Conducts forensic investigation, Chesterton's Fence requirement archaeology, scope bounding, and generates the Stage 1 Analysis deliverable.
---

# Skill: stage1-analysis

## Overview
This skill guides the agent through **Stage 1 (Analysis)** of the engineering lifecycle. The objective is to understand the problem domain completely before proposing test specifications or implementation code.
- **Tier-Aware Just-In-Time Transition (`Rule 2.4` / `Rule 78` — `ATT-5829`)**: A sprint ticket remains in `Zu erledigen` until work actually begins for that ticket (never batch-move future tickets in advance). For **`tier-a`** and **`tier-b`**, transition to `Analysis` (`python3 tools/jira_util.py move <TICKET_KEY> "analysis"`) right when Stage 1 starts (`tier-b` then transitions to `Implementation` via `move <TICKET_KEY> "implementation"` as soon as Sections 1–3 of `docs/engineering/tickets/<TICKET_KEY>.md` are drafted and coding begins). **`tier-c` Fast Lane** tickets skip Stage 1 and transition directly to `Implementation` (`python3 tools/jira_util.py --as agent1 move <TICKET_KEY> "implementation"`).

## Subagent Model Pairing ("Zipper Principle" & Epic-Scoped Persistent Ping-Pong — Core Rule 7)
Maintain an **Epic-scoped pair** of persistent `TypeName: "self"` subagents (`epic_agents[epic_key] = (subagent_neon, subagent_flash)` or `(lane_author, lane_reviewer)` per standalone ticket when no Parent Epic exists) obeying the 3-tier Google mapping (`Rule 7.2`: `Model: "flash"` = **Gemini 4 Hydrogen High** `MODEL_PLACEHOLDER_M530`; `Model: "pro"` = **Gemini Helium xhigh** `MODEL_PLACEHOLDER_M562` [used for routine `tier-b` Stage 6]; strictly `Model: "inherit"` on a `gemini-4-neon-high` Coordinator = **Gemini 4 Neon High** `MODEL_PLACEHOLDER_M532` — explicitly **NOT** `Model: "pro"`), reused across up to 3 tickets in the same Epic (`Rule 7.3`) and across Stages 1–5 via `send_message`:
- **Doing (`--as agent1`)**: **`subagent_neon`** (`TypeName: "self"`, strictly `Model: "inherit"` = Gemini 4 Neon High `M532`, NOT `Model: "pro"`) for `tier-a`, complex (concurrency/DB/BLE/ANT+/DSP), and graphical (`Rule 8.5`) tasks; **`subagent_flash`** (`Model: "flash"` = Gemini 4 Hydrogen High `M530`) for routine `tier-b` tickets — Open-ended forensic root-cause investigation, distinguishing symptoms from true causes, concurrency/lifecycle analysis, and blast-radius discovery.
- **Concurrent Background Pre-Warming & Gate 1 Review (`--as agent2`, `Rule 63`)**: **`subagent_flash`** (`TypeName: "self"`, `Model: "flash"` = Hydrogen High `M530`, spawned concurrently in the background at Stage 1 start on `tier-a` to pre-warm governance/target files; under `Rule 3.2`, `tier-b` and `tier-c` omit Gate 1 subtasks) — Independent verification of cited call sites, all 5 required analysis sections, and scope grounding, followed by executing `python3 tools/jira_util.py --as agent2 gate-verdict <SUBTASK_KEY> PASS ...` and **immediately executing Stage 2 Doing (`--as agent1`) in the same turn** (`Rule 60`).

## Key Responsibilities (`subagent_neon` / `subagent_flash` as `agent1`)
1. **Forensic Root Cause Analysis (RCA)**:
   - For defects: Investigate stack traces, system logs, SQLite table constraints, thread concurrency, and Android framework lifecycles.
   - For features: Perform gap analysis against current architectural components.
2. **Independent Hypothesis Verification (4-Augen-Prinzip — ATT-3534, Rules 69 & 70 — ATT-5202, ATT-5284)**:
   - When a Jira ticket already includes a detailed root-cause analysis or architectural proposal, treat it strictly as a hypothesis.
   - Independently audit the hypothesis against the live `sprint/<SPRINT_NAME>` codebase: cross-check cited files, line ranges, and architectural assumptions (including visual continuity of sparse/non-contiguous chart bins, domain-boundary clamping so out-of-range bins do not stack at `y = 0` via `.coerceAtLeast(1f)`, and header vs. body duplication in shared layout containers — `ATT-5190`/`ATT-5281`/`ATT-5311`, `ATT-5196`/`ATT-5279`) to identify blind spots or potential regressions.
   - Include an explicit **"Independent Peer Review & Verification"** subsection in the Stage 1 deliverable (`docs/engineering/analysis/<TICKET_KEY>_analysis.md`).
3. **Chesterton's Fence Archaeology (`REQ-PRO-022`), Side-Effect Audit (`Rule 68`) & Documentation Code-Grounding (`ATT-5431`)**:
   - Inspect git history (`git log -S <REQ-ID> docs/requirements.md`) before proposing modifications to existing requirements.
   - If modifying an existing requirement, populate the 4 mandatory fields:
     - `Original Requirement ID & Target`
     - `Historical Origin & Commit Trace`
     - `Root Reason for Existing Formulation`
     - `Preservation of Core Invariants`
   - **Documentation Code-Grounding Mandate (`ATT-5431`)**: When investigating documentation, guides (`docs/guide/`), or architectural assets, ground every claim against authentic production code (`AndroidManifest.xml`, Compose composables, strings, and Repositories). Unverified keywords, draft claims, or speculation from ticket descriptions must never be accepted without codebase proof.
   - **`SYS.2` / `SYS.3` System-Level Impact Check (`REQ-PRO-131.4`, `ATT-8201`)**: Explicitly evaluate whether the change introduces or alters external hardware sensors, BLE/ANT+ profiles, Android platform/FGS/HAL sensors, cloud/external REST APIs, or cross-boundary data exchange; if impacted, enumerate affected `SYSREQ-*` (`docs/system/sysreq_*.md`), `system_context.md`, and `system_architecture.md` (`SYS-EL-*` / `SYS-IF-*`) elements in Section 5 (`Change-Request Impact Analysis`).
   - **Mandatory Side-Effect & Cross-Caller Impact Analysis (`Rule 68` — `"There should be more emphasis on possible side-effects."`)**:
     - Trace all runtime wrappers/decorators returned by factory methods (e.g., `MySensorManager.getSensor()` returning `ProxySensor` wrapping `MyAccumulatorSensor` — `ATT-5191`).
     - When adding or modifying a repository loader or shared `StateFlow` (e.g., `loadAllClustersLightweight()`), audit **every downstream consumer** (`MapFragmentWithTrackViewModel`, `TrackingViewModel`, `ClusterOnMapSheet`, `WorkoutClustersViewModel`) to ensure companion state flows (`_clusterStats`) are hydrated and overlays do not leak into unintended screens (`ATT-5196`, `ATT-5197`).
4. **User Scope Grounding (`ATT-1250`) & Complexity Split Guardrail (`REQ-PRO-029`)**:
   - Explicitly delineate in-scope objectives from out-of-scope adjacent refactorings to prevent scope creep.
   - Audit ticket complexity against the canonical **Fibonacci** Story Point scale **`{0, 1, 2, 3, 5, 8, 13, 21}`** (`Rule 8.3`): `0–5 SP` are allowed directly (`0`: Zero-effort/meta, `1`: Trivial, `2`: Standard, `3`: Complex, `5`: Substantial single-feature); `8 SP` requires a **PO decision** (implicit if already estimated at `8 SP` and placed by PO into `Vom PO Freigegeben` / active sprint, otherwise escalate via `Rule 6.1` if forensic analysis uncovers `8 SP` scope on a ticket originally estimated `<= 5 SP`); any ticket exceeding `8 SP` (`13` or `21 SP`) MUST be flagged for **mandatory splitting** before proceeding to Stage 2.
   - **Risk-Tier Escalation Check (`ATT-9540`, `Rule 8.3`)**: Verify the ticket's `tier-a`/`tier-b`/`tier-c` label against the code actually touched. If forensic analysis reveals higher-risk scope (e.g. a `tier-b` ticket touching `TrackerService` concurrency, BLE/ANT+ sensors, EKF/fusion, DB persistence/migrations, crash/ANR, or data-loss paths), immediately escalate via `python3 tools/jira_util.py --as coordinator set-tier <TICKET_KEY> tier-a --reason "<rationale>"` (which logs the escalation in Jira). Never silently downgrade a risk tier.
   - **Opt-In MedTech Profile Hook (`ATT-10844`)**: *Applies ONLY if ticket carries `medtech-profile` or touches physiological ECG/HRV/respiration modules (skip on ordinary tickets).* Classify IEC 62304 Safety Class (`A/B/C` per [`docs/engineering/medtech/iec62304_profile.md`](../../../docs/engineering/medtech/iec62304_profile.md)), identify affected Hazard/SOUP/Use-Error items, and confirm the non-medical sports & wellness boundary (`🐞` disclaimer).
5. **Single-Turn Stage Submission (`submit-stage`) & Concise Deliverable Cap (Rule 60, `ATT-9541`)**:
   - **`tier-a`**: Author `docs/engineering/analysis/<TICKET_KEY>_analysis.md` using `templates/analysis_template.md` in a **concise bullet-and-table format (target $\le 60\text{--}80$ lines)**—do not repeat the ticket description verbatim or add narrative filler.
   - **`tier-b` (Combined Deliverable — `ATT-9541`)**: Author Section 1–2 of the single combined file `docs/engineering/tickets/<TICKET_KEY>.md` (using `templates/tier_b_ticket_template.md`, ~1–2 pages total across all stages) and pass `@docs/engineering/tickets/<TICKET_KEY>.md` to `submit-stage`. Do NOT create a separate `analysis/` file for `tier-b`.
   - Submit Stage 1 in a single composite CLI call (creates/updates `[Analysis]` sub-task and moves it to `In Überprüfung`):
     ```bash
     python3 tools/jira_util.py --as agent1 submit-stage <TICKET_KEY> 1 @docs/engineering/analysis/<TICKET_KEY>_analysis.md
     ```
   - **One Commit per Ticket (Core Rule 8)**: Do not create an intermediate git commit for Stage 1; keep changes on the working branch until Stage 5.

## Gate 1 Independent Review Checklist (`subagent_flash` as `agent2` — `Model: "flash"` Hydrogen High `M530`, Fused with Stage 2 Doing)
Instruct the ticket's persistent `subagent_flash` (`Model: "flash"`, Hydrogen High `M530`) to audit the Stage 1 deliverable against the codebase using this checklist, record the verdict via `--as agent2 gate-verdict`, and **immediately execute Stage 2 Doing (`--as agent1`) in the same turn if Gate 1 is `PASS`**:
1. **Scrutinize Problem Domain & Analysis**:
   - For bug tickets: Stress-test RCA conclusions (symptoms vs. cause, call-site audit, reproducible traces).
   - For features/improvements: Verify deep domain comprehension, user motivation, scope boundaries, and architectural side effects.
   - **User Scope Grounding (`ATT-1250`)**: Ground review expectations strictly in the user's specific problem statement and parent ticket description. Do NOT challenge deliverables or mandate out-of-scope refactorings, speculative edge cases, or theoretical redesigns not requested by the user.
2. **Call Site Audit**: Verify that all affected callers, classes, and resources are identified in the codebase.
3. **Requirement Mapping Audit**: Check mapped Requirement IDs against `docs/requirements.md`.
4. **System Invariants Verification**: Confirm explicit system invariants (what existing behavior, data precision, schema, or API contracts MUST NOT change).
5. **Change-Request Impact Analysis Audit (`REQ-PRO-064` / ASPICE SUP.10)**:
   - Verify that the deliverable contains an explicit `## Change Impact Analysis` (or `## Change-Request Impact Analysis`) section.
   - Verify all 4 mandatory dimensions are populated with non-empty, non-placeholder content: Affected Requirements, Affected Architecture Elements, Verification Impact & Test Surface, and Risk Assessment & Invariants.
6. **Risk Rating & Gate Verdict (`gate-verdict`) + Fused Stage 2 Continuation (Rule 60)**:
   - Assign risk rating (`LOW`, `MEDIUM`, `HIGH`) with technical justification and record the verdict in a single composite CLI call (which closes the sub-task to `Erledigt`, advances the parent ticket to `Test Spec`, and automatically injects `stage2-req-test-spec/SKILL.md` into stdout):
     ```bash
     python3 tools/jira_util.py --as agent2 gate-verdict <ANALYSIS_SUBTASK_KEY> PASS "<Audit Report>"
     ```
   - If `PASS`, **immediately proceed in the same turn** to execute Stage 2 (`--as agent1`) following the injected `stage2-req-test-spec/SKILL.md`. *(If `REVISION`, stop and report back.)*

## Deliverable Template
Use the standardized markdown template located at:
`templates/analysis_template.md`
