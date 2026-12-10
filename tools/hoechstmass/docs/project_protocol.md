# Agile Agentic ASPICE (AAA) Protocol: Höchstmaß

> *„Power without control can become destructive. Power guided by intelligence becomes excellence.“*  
> — **ChatGPT**

---

## 1. Core Philosophy & The Three Pillars

**Höchstmaß** operationalizes Automotive SPICE (ASPICE) for autonomous AI pair-programming agents across three core pillars:

### Pillar 1: Intentional Engineering Tripwires (*Stolpersteine*)
Autonomous coding agents naturally drift toward "happy path" shortcuts, unverified refactorings, and suppressed tests when unconstrained. Höchstmaß embeds deliberate architectural tripwires:
* **Asymmetric Quality Gates (Gates 1–5)**: Every stage requires formal review and independent pass verdict by a separate agent role (`agent2`) using an alternate model tier.
* **Code Lock**: Implementation code changes are strictly blocked until Gate 3 (Implementation Plan) passes.
* **Bidirectional Traceability**: Every line of code links to a formal requirement (`REQ-XXX`) and test procedure (`TST-XXX`).
* **Chesterton's Fence Archaeology**: Modifying existing requirements or behavior requires answering all 4 historical audit questions before changes are permitted.

### Pillar 2: Artifact-Driven Infinite Context
LLM context windows degrade over multi-turn interactions. Höchstmaß solves context drift by offloading long-term memory to version-controlled artifacts:
* **Stage Deliverables** (`docs/engineering/`): Concise, structured markdown documents (`analysis`, `test_spec`, `plan`, `walkthrough`, `retros`) capture exact decisions and audit proofs at each stage boundary.
* **Living Specifications** (`docs/requirements/` & `docs/tests/`): Domain-sharded markdown specifications maintained as living sources of truth.
* **Stateless Subagent Resets**: Subagents enter each stage turn fresh, pre-warmed with canonical guidelines rather than bloated conversational histories.

### Pillar 3: Constructive Resistance & Documented Deviations (*Pflicht zum Widerspruch & Dokumentierte Abweichungserlaubnis*)
AI agents must not act as compliant sycophants when process boundaries are threatened:
* When a human user requests a process shortcut, skipping a gate, or deferring tests, the agent **MUST** first offer constructive resistance, explaining the rationale behind the guardrail and the concrete risk of deviation.
* If the human user explicitly insists on the exception, the deviation is permitted under **Dokumentierte Abweichungserlaubnis**: the rationale, trade-offs, and exact modifications must be cleanly recorded in the issue tracker and stage walkthrough.

---

## 2. Multi-Account Role Segregation & Actor Boundaries

Höchstmaß enforces a strict four-role separation of responsibilities:

1. **`agent1` (The Implementer)**:
   * Responsible for authoring the stage deliverable (`submit-stage`) or constructing code during Stage 4.
   * Alternates between model tiers according to the Zipper Principle.
2. **`agent2` (The Independent Auditor)**:
   * Responsible for auditing the deliverable or code diff against the stage checklist (`gate-verdict`).
   * Operates on a separate model tier from `agent1` to guarantee independent evaluation.
   * Rejection (`REVISION`) sends the stage back to `agent1` with concrete remediation feedback.
3. **`coordinator` (The Orchestrator)**:
   * Manages sprint backlog execution, dispatches subagents via `invoke_subagent` / `send_message`, and monitors watchdog timers.
   * **Boundary**: The coordinator cannot override `agent2` audit verdicts and cannot transition parent tickets to completion.
4. **`human` (The Decision Authority)**:
   * Retains exclusive authority to accept completed tickets (`Final Review (Human)`) and close parent issues.
   * Approves sprint scope during Sprint Planning (Ceremony 1) and accepts finished increments in Sprint Review (Ceremony 2).

---

## 3. Chesterton's Fence Requirement Archaeology

Whenever an existing requirement, test contract, or core architecture rule is modified, relaxed, or replaced, the Stage 2 specification and stage deliverable **MUST** include the four mandatory fields of Chesterton's Fence:

1. **Original Requirement ID & Target**: The exact identifier and component target of the existing specification.
2. **Historical Origin & Commit Trace**: When and why the original rule was introduced (commit hash, ticket key, sprint number).
3. **Root Reason for Existing Formulation**: The problem the original rule was designed to solve (*"Why was this fence built?"*).
4. **Preservation of Core Invariants**: Technical proof that the proposed modification will not re-introduce the original defect or compromise system invariants (*"Why is it safe to modify now?"*).

---

## 4. The Document Triad Architecture

Engineering standards in a Höchstmaß repository are structured into three distinct, living tiers:

1. **In-Sprint Core Governance Rules** (`.agents/rules/aspice_governance.md`): Binding operational rules governing agent behavior, subagent topologies, gate transitions, and git hygiene during active sprint execution.
2. **Coding Standards & Architectural Invariants** (`docs/coding_standards.md`): Core software engineering construction standards, DRY principles, memory safety, and thread-safety invariants.
3. **Design & Interaction Guidelines** (`docs/design_guidelines.md`): UI/UX component selection heuristics, modal dialog hierarchies, accessibility standards, and visual consistency rules.

---

## 5. The 5-Layer Swiss Cheese Defense Model & Statistical Decorrelation

Defects and hallucinations are prevented by stacking five statistically decorrelated defensive layers ($P(\text{escaped defect}) = \prod_{i=1}^5 p_i = p_1 \cdot p_2 \cdot p_3 \cdot p_4 \cdot p_5$):

1. **Layer 1 ($p_1$) — Executing Agent (Sub-Task Level)**: Bounded stage prompt + local compiler, unit tests, and static linters (`agent1`).
2. **Layer 2 ($p_2$) — Reviewing Agent (Sub-Task Gate Level)**: Asymmetric model tier (`pro` $\leftrightarrow$ `flash`) auditing deliverables at Gates 1–5 (`agent2`).
3. **Layer 3 ($p_3$) — Ticket-Wide Verification Session (Stage 5)**: Clean-room full regression suite, requirement-test parity, and visual walkthrough verification.
4. **Layer 4 ($p_4$) — Human Engineer (Final Review Gate)**: Hands-on testing and exclusive parent ticket closure authority.
5. **Layer 5 ($p_5$) — Periodic Cross-Vendor Audits**: Independent codebase reviews by **Claude** and UI screenshot/UX critiques by **ChatGPT** to break vendor-level blind spots.

---

## 6. Isolated In-Place Code & Document Review Sandbox (`.reviews/` + Emacs)

To allow frictionless human review of source code (`.kt`, `.java`, `.py`, `.xml`) and documentation (`.md`) while autonomous agents compile code and switch Git branches in the main workspace:

1. **Isolated Sandbox**: `.reviews/` is excluded from the main repository via `.git/info/exclude` and maintains its own standalone Git repository (`git init`).
2. **Editor Integration (`emacsclient`)**: The agent or CLI helper (`tools/review_tool.py`) stages files into `.reviews/`, commits the baseline, and launches `emacsclient -n`.
3. **Direct Edits & Inline Directives (`>>`)**: The human directly edits lines or writes inline review instructions (`>> ...` or `// >> ...`) without risk of breaking parallel builds.
4. **Automated Harvesting**: The agent inspects `git -C .reviews diff`, applies edits and directives to the authentic codebase, runs tests, and live-reloads the Emacs buffer.

---

## 7. ASPICE Process Capability Level 1–5 Governance Matrix (ISO/IEC 33020 / PAM)

Höchstmaß systematically maps Automotive SPICE Process Attributes (`PA 1.1` through `PA 5.2`) to deterministic AI pair-programming and verification mechanisms *(Reference benchmark status on `aTrainingTracker`, independent Anthropic Claude Opus 5.5 re-assessment `2026-12-05` / `ATT-9548`: **Level 1 partially achieved [`9/15` processes; `SYS.4` & `SWE.5` at CL 1 candidate]; Level 2–5 entries are `[Target / Not Yet Claimed]`** pending verified CL2 attainment and PO baseline sign-off)*:

| Capability Level | Process Attribute (PA) | ISO/IEC 33020 Definition | Höchstmaß Operational Implementation / Target Status |
| :--- | :--- | :--- | :--- |
| **Level 1: Performed** `[Partially Achieved — 9/15 in reference benchmark]` | **PA 1.1: Process Performance** | The process achieves its defined outcomes. | **Risk-Tiered 6-Stage ASPICE Lifecycle (`Lean AAA v2`)**: Tier-A full deliverables + Gate 3 `[Impl-Plan]`, Tier-B single combined doc, Tier-C fast lane; deterministic `auto_gate.py` + SHA-256 evidence bundles; Stage 6 Cold Final Review; atomic squash-merge per ticket. |
| **Level 2: Managed** `[Target / Not Yet Claimed]` | **PA 2.1: Performance Management** | Process performance is planned, monitored, and adjusted. | **`[Target / Not Yet Claimed]` — JIT Parallel Capacity & Fibonacci Guardrail**: Just-in-Time disjoint-Epic lanes; canonical Fibonacci sizing (`0–5 SP` direct, `8 SP` PO decision, `> 8 SP` split); weekly method scorecard & PO decision session. |
| | **PA 2.2: Work Product Management** | Work products are documented, controlled, and integrity is maintained. | **`[Target / Not Yet Claimed]` — Canonical Deliverables & Machine Evidence**: Tiered `docs/engineering/` artifacts + compact SHA-256 `test_evidence/tickets/<KEY>/` bundles; living documentation sharding and master index parity (`verify_requirement_governance.py`); strict branch isolation (`feature/` $\rightarrow$ `sprint/` $\rightarrow$ `develop`). |
| **Level 3: Established** `[Target / Not Yet Claimed]` | **PA 3.1: Process Definition** | A standard process is established across the organization. | **`[Target / Not Yet Claimed]` — Document Triad & Skills**: Universal 9 Core In-Sprint Governance Rules (`aspice_governance.md`); 11 parameterized agent skills (`SKILL.md`); standardized deliverable templates; coding standards and design guidelines. |
| | **PA 3.2: Process Deployment** | The standard process is systematically deployed and enforced. | **`[Target / Not Yet Claimed]` — Tooling Enforcement & Role Isolation**: Automated CLI enforcement (`tools/jira_util.py`); pre-warmed prompt injection; separate role accounts and API tokens (`agent1`, `agent2`, `coordinator`, `human`). |
| **Level 4: Predictable** `[Target / Not Yet Claimed]` | **PA 4.1: Quantitative Analysis** | Quantitative objectives are established and measured. | **`[Target / Not Yet Claimed]` — Quantitative Sprint Scorecard**: Automated aggregation of Gate 1–5 First-Time-Pass-Rates (FTPR); empirical Swiss Cheese escape rates ($p_1 \dots p_5$); terminal Human Acceptance Rate; historical persistence in `docs/engineering/metrics/process_metrics.jsonl`. |
| | **PA 4.2: Quantitative Control** | Process is statistically controlled to achieve predictability. | **`[Target / Not Yet Claimed]` — Statistical Process Control (SPC)**: Bounded `[0, 100]` p-chart / clamped control bands ($UCL$, $LCL$) partitioned by `process_version`; automated detection and warning of out-of-control conditions (Special Cause Variations) in Ceremony 2. |
| **Level 5: Innovating** `[Target / Not Yet Claimed]` | **PA 5.1: Process Innovation** | Continuous, systematic evaluation of process innovations. | **`[Target / Not Yet Claimed]` — AI Architectural Innovations**: Multi-model adversarial reviews (intra-sprint `pro` $\leftrightarrow$ `flash` plus cross-vendor **Claude** & **ChatGPT**); isolated in-place `.reviews/` Emacs sandbox; dynamic contract tests. |
| | **PA 5.2: Process Optimization** | Continuous closed-loop improvement based on quantitative feedback. | **`[Target / Not Yet Claimed]` — Closed-Loop Ceremony 2 Retro Countermeasures**: Mandatory root-cause analysis (RCA) and concrete process/skill adjustments in the Retrospective prior to sprint merge whenever a PA 4.2 Special Cause Variation is detected. |

---

## 8. Empirical Evidence: Lean AAA v2 & Dual-Vendor Audit Offset (`ATT-9548` / `ATT-9549`)

A controlled two-week experiment on `aTrainingTracker` (`2026-KW48`–`KW49`, `40` Schichten, `339` tickets, `846.0 SP`, `develop @ b5073fa4` vs. `2026-KW47` baseline `508e528d`) empirically validated **Lean AAA v2 (`aaa-v2`)**:
* **Effort & Throughput**: Production code share rose **`18.6% -> 29.7%`** (`+11.1 pp`), per-ticket prose fell **`-66.8%`**, living-spec churn fell **`-85.7%`**, and weekly delivery increased **`+35.1%`** (`313 -> 423 SP/wk`) at flat wall-clock cost per SP (`22.4 -> 22.8 min/SP`).
* **Defect Interception**: Retiring rubber-stamp agent-prose Gates 1/2/4/5 (`6.16%` revision rate; `1.56%` in Claude's forensic sample) improved signal: Tier-A Gate 3 achieved **`71.5%`** (`98/137`), Stage 6 Cold Review achieved **`45.2%`** (`159/352`, `179` bounces), `process-escape` bugs fell **`5 -> 3 -> 1/wk`**, and post-release field escapes remained **`0`**.
* **Producer Self-Assessment Offset (`Gemini` vs. `Claude`)**: Blind parallel ASPICE 4.0 audits (`2026-11-21` & `2026-12-05`) showed zero Claude ratings higher than producer-vendor Gemini's (`SYS.2/3` & `SWE.2`: `F -> L-`; `SWE.5`/`SUP.1`/`MAN.3`: `CL 1 -> CL 0`). Höchstmaß therefore enforces a strict **claim rule**: only the stricter independent vendor's assessed profile (`9/15 CL 1`, `0/15 CL 2`) may be published, while dual-vendor blind reviews capture orthogonal defect classes missed by any single model family.

---

## 9. Progressive Adoption Ladder & `AAA+` Continuous 3-Schicht Operations (`ATT-8499`)

To guide teams safely from first AI-assisted tickets to continuous 24/7 operation, Höchstmaß structures adoption into four explicit stages:
1. **Stage 1A — Human-Gated Agentic ASPICE**: Human reviews every stage deliverable (Analysis, Spec, Plan, Implementation, Verification) to calibrate rules, skills, and quality bars.
2. **Stage 1B — Ticket-Autonomous Agentic ASPICE**: Agents autonomously execute all stages of one ticket end-to-end with independent agent-to-agent gates; the human performs only the **Final Review**.
3. **Stage 2 — `AAA` (*Agile Agentic ASPICE*)**: Sprint-level autonomous execution across parallel disjoint-Epic lanes, risk tiers (`tier-a`/`b`/`c`), Ceremonies 1 & 2, and SPC metrics.
4. **Stage 3 — `AAA+` (*Automatic Agile Agentic ASPICE*)**: Continuous 3-Schicht delivery (`01_Früh`, `02_Spät`, `03_Nacht`) governed by `.agents/skills/schicht-orchestrator/SKILL.md` and `docs/management/schichtbetrieb.md`:
   * **Hard Cut & Fresh Context**: A lightweight Master Orchestrator enforces `IDLE -> RUNNING -> CLOSING -> RUNNING` and spawns a brand-new Per-`Schicht` Coordinator per window so two coordinators never collide on one workspace or accumulate cross-Schicht context rot.
   * **Persistent Schichtbuch (References Over Copies)**: Each closing `Schicht` writes its verifiable handoff record to `docs/engineering/retros/Sprint_Review_and_Retro_<KEY>.md` (baseline SHA, delivered tickets/SP, snapshotted WIP branches, Tier-2 build/test/lint evidence, QA audit, and risk delta) and rolls insights into the rolling weekly retro.
   * **Trust, But Verify Bootstrapping**: Every incoming Coordinator verifies Git, the issue tracker, and the latest Schichtbuch directly rather than relying on prior chat transcripts.
