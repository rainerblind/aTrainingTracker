# Agile Agentic ASPICE (AAA) Protocol & Architecture Pointer: aTrainingTracker

**Document ID**: `DOC-GOV-PROTOCOL`  
**Version**: 1.0.4  
**Status**: Approved  
**Approver**: Rainer Blind (PO)  
**Last-Approved-Baseline**: 2026-KW49 @ 01b17236  
**Working-Tip-State**: Clean  

Agile Agentic ASPICE (AAA) operationalizes Automotive SPICE for autonomous AI pair-programming agents across three core pillars *(adopted permanently in **Lean AAA v2 / `aaa-v2`** form per PO-approved evaluation [`docs/management/lean_aaa_v2_evaluation.md`](management/lean_aaa_v2_evaluation.md), `ATT-9548`, `2026-12-06`)*:
1. **Intentional Engineering Tripwires (*Stolpersteine*)**: Risk-tiered quality controls (`tier-a` full deliverables + independent Gate 3 `[Impl-Plan]` + second-vendor Stage 6; `tier-b` single combined ticket doc + automated gate + Stage 6; `tier-c` tests + automated gate + Stage 6), automated SHA-256 machine evidence bundles (`tools/auto_gate.py`), bidirectional requirement/test traceability (`REQ-XXX` $\leftrightarrow$ `TST-XXX`), Chesterton's Fence archaeology (`REQ-PRO-022`), and independent Stage 6 Cold Final Review + weekly dual-vendor audits prevent autonomous agents from taking unverified shortcuts.
2. **Artifact-Driven Infinite Context**: Risk-tiered deliverables in `docs/engineering/` (`tickets/<KEY>.md` for `tier-b`, legacy/Tier-A stage docs, SHA-256 `test_evidence/tickets/<KEY>/` bundles, `retros/Sprint_Review_and_Retro_<KEY>.md`), plus living specifications (`docs/requirements.md` + `docs/requirements/req_*.md`, `docs/tests.md` + `docs/tests/tst_*.md`), maintain persistent external long-term memory across context compactions and agent turns.
3. **Constructive Resistance & Documented Deviations (*Pflicht zum Widerspruch & Dokumentierte Abweichungserlaubnis*)**: Agents MUST NOT initiate shortcuts. When the human user requests an exception from standard process, the agent SHALL first offer constructive resistance (explaining the guardrail's purpose and associated risk). Only if the human explicitly insists may the exception proceed—and even then, the exception, its justification, and all changes made MUST be cleanly documented in Jira and the walkthrough/docs.

## Document Triad & In-Sprint Architecture
Authoritative engineering governance and living standards are decoupled into the **Document Triad** and modular `.agents/skills/`:
1. **In-Sprint Core Rules (9 Core Rules)**: [`.agents/rules/aspice_governance.md`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/.agents/rules/aspice_governance.md)
2. **UI & Interaction Design Guidelines**: [`docs/design_guidelines.md`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/docs/design_guidelines.md)
3. **Technical Architecture & Coding Standards**: [`docs/coding_standards.md`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/docs/coding_standards.md)
4. **Stage & Ceremony Skills**: [`.agents/skills/stage1-analysis/SKILL.md`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/.agents/skills/stage1-analysis/SKILL.md) through [`.agents/skills/stage6-final-review/SKILL.md`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/.agents/skills/stage6-final-review/SKILL.md), [`.agents/skills/sprint-planner/SKILL.md`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/.agents/skills/sprint-planner/SKILL.md), and [`.agents/skills/jira-workflow/SKILL.md`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/.agents/skills/jira-workflow/SKILL.md).
5. **Historical Rule Archive (Rules 1–85+)**: [`docs/engineering/rule_history_archive.md`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/docs/engineering/rule_history_archive.md)

## Multi-Account Role Segregation & Invariants (`REQ-PRO-020` / `REQ-PRO-022`)
* **Per-Role Credential Partitioning (`.env.jira.<role>` — `REQ-PRO-019` / ATT-6147)**: To enforce ASPICE SUP.1 and SUP.8 role segregation, credentials are partitioned into gitignored per-role files (`.env.jira.agent1`, `.env.jira.agent2`, `.env.jira.coordinator`) with `.gitignore` covering `.env.jira*`. `tools/jira_util.py` dynamically resolves the active role's file (`agent1` via `JIRA_AGENT1_USER` / `JIRA_AGENT1_TOKEN`, `agent2` via `JIRA_AGENT2_USER` / `JIRA_AGENT2_TOKEN`, `coordinator` via `JIRA_COORDINATOR_USER` / `JIRA_COORDINATOR_TOKEN`) with zero cross-role fallback or disclosure. Human credentials (`JIRA_USER`/`JIRA_TOKEN`) are absent from the workspace.
* **Coordinator Role Boundaries**: The **Coordinator** orchestrates sprint backlog queries and sub-task creation, **cannot override** independent Auditor (`agent2`) verdicts, cannot skip quality gates, and cannot transition parent tickets to `Erledigt` (reserved exclusively for the human user).
* **Requirement Archaeology (Chesterton's Fence — `REQ-PRO-022`)**: Any Stage 2 deliverable that modifies, relaxes, or replaces an existing requirement in `docs/requirements.md` must include a 4-field `Requirement Archaeology & Chesterton's Fence Audit` section (`Original Requirement ID & Target`, `Historical Origin & Commit Trace`, `Root Reason for Existing Formulation`, `Preservation of Core Invariants`), verified by `tools/verify_requirement_governance.py`.

## 5-Layer Swiss Cheese Defense Model & Statistical Decorrelation
Defects are prevented by stacking 5 statistically decorrelated defensive layers ($P(\text{escaped defect}) = \prod_{i=1}^5 p_i = p_1 \cdot p_2 \cdot p_3 \cdot p_4 \cdot p_5$):
1. **Layer 1 ($p_1$) — Executing Agent (Sub-Task Level)**: Bounded stage prompt + local compiler, unit tests, and static analyzers (`agent1`).
2. **Layer 2 ($p_2$) — Reviewing Agent (Sub-Task Gate Level)**: Asymmetric model tier (`pro` $\leftrightarrow$ `flash`) auditing deliverables at Gates 1–5 (`agent2`).
3. **Layer 3 ($p_3$) — Ticket-Wide Verification Session (Stage 5)**: Clean-room full regression suite, requirement-test parity, and visual walkthrough verification.
4. **Layer 4 ($p_4$) — Human Engineer (Final Review Gate)**: Live application testing and exclusive parent ticket closure authority.
5. **Layer 5 ($p_5$) — Periodic Cross-Vendor Audits**: Independent codebase reviews by **Claude** and UI screenshot/UX critiques by **ChatGPT** to break vendor-level blind spots.

## Isolated In-Place Code & Document Review Workflow (`.reviews/` + Emacs)
To allow frictionless human review of source code (`.kt`, `.java`, `.py`, `.xml`) and documentation (`.md`) while autonomous agents compile code and switch Git branches in the main workspace:
1. **Isolated Sandbox**: `.reviews/` is excluded from the main repository via `.git/info/exclude` and maintains its own standalone Git repository (`git init`).
2. **Editor Integration (`emacsclient`)**: The agent or CLI helper (`tools/review_tool.py`) stages files into `.reviews/`, commits the baseline, and launches `emacsclient -n`.
3. **Direct Edits & Inline Directives (`>>`)**: The human directly edits lines or writes inline review instructions (`>> ...` or `// >> ...`) without risk of breaking parallel builds.
4. **Automated Harvesting**: The agent inspects `git -C .reviews diff`, applies edits and directives to the authentic codebase, runs tests, and live-reloads the Emacs buffer.

## ASPICE Process Capability Level 1–5 Governance Matrix (ISO/IEC 33020 / PAM)

Höchstmaß systematically maps Automotive SPICE Process Attributes (`PA 1.1` through `PA 5.2`) to deterministic AI pair-programming and verification mechanisms *(**Re-assessed status 2026-12-05 (`ATT-10050` / `ATT-9548`): Capability Level 1 partially achieved (`9/15` processes; `SYS.4` & `SWE.5` at CL 1 candidate); Level 2 is `[Target / Not Yet Claimed]`** — see [Assessed Capability Profile](#assessed-capability-profile-2026-12-05) below. Level 3–5 entries remain `[Target / Not Yet Claimed]` pending verified CL2 attainment. The Level 2 row describes the target mechanisms, not an attained level.)*:

| Capability Level | Process Attribute (PA) | ISO/IEC 33020 Definition | Höchstmaß Operational Implementation / Target Status |
| :--- | :--- | :--- | :--- |
| **Level 1: Performed** `[Partially Achieved — 9/15 processes]` | **PA 1.1: Process Performance** | The process achieves its defined outcomes. | **6-Stage ASPICE Lifecycle**: Stages 1–5 execution (`SWE.1`–`SWE.6` sub-tasks) + Stage 6 Cold Final Review (`Final Review (Agent)`); atomic squash-merge per ticket; verifiable artifact deliverables at each stage boundary. |
| **Level 2: Managed** `[Target / Not Yet Claimed]` | **PA 2.1: Performance Management** | Process performance is planned, monitored, and adjusted. | **Sprint Capacity Envelope**: Capacity bounding (~24–30 SP across 12–15 atomic tickets); story point estimation split guardrail ($\le 3$ SP); autonomous in-sprint zipper ping-pong; velocity monitoring. |
| | **PA 2.2: Work Product Management** | Work products are documented, controlled, and integrity is maintained. | **Rule 67 Canonical Deliverables**: Standardized `docs/engineering/` directories; living documentation sharding and master index parity (`verify_requirement_governance.py`); strict branch isolation (`feature/` $\rightarrow$ `sprint/` $\rightarrow$ `develop`). |
| **Level 3: Established** `[Target / Not Yet Claimed]` | **PA 3.1: Process Definition** | A standard process is established across the organization. | **`[Target / Not Yet Claimed]` — Document Triad & Skills**: Universal 9 Core In-Sprint Governance Rules (`aspice_governance.md`); 11 parameterized agent skills (`SKILL.md`); standardized deliverable templates; coding standards and design guidelines. |
| | **PA 3.2: Process Deployment** | The standard process is systematically deployed and enforced. | **`[Target / Not Yet Claimed]` — Tooling Enforcement & Role Isolation**: Automated CLI enforcement (`tools/jira_util.py`); pre-warmed prompt injection; separate role accounts and API tokens (`agent1`, `agent2`, `coordinator`, `human`). |
| **Level 4: Predictable** `[Target / Not Yet Claimed]` | **PA 4.1: Quantitative Analysis** | Quantitative objectives are established and measured. | **`[Target / Not Yet Claimed]` — Quantitative Sprint Scorecard**: Automated aggregation of Gate 1–5 First-Time-Pass-Rates (FTPR); empirical Swiss Cheese escape rates ($p_1 \dots p_5$); terminal Human Acceptance Rate; historical persistence in `docs/engineering/metrics/process_metrics.jsonl`. |
| | **PA 4.2: Quantitative Control** | Process is statistically controlled to achieve predictability. | **`[Target / Not Yet Claimed]` — Statistical Process Control (SPC)**: Bounded `[0, 100]` p-chart / clamped control bands ($UCL$, $LCL$) partitioned by `process_version`; automated detection and warning of out-of-control conditions (Special Cause Variations) in Ceremony 2. |
| **Level 5: Innovating** `[Target / Not Yet Claimed]` | **PA 5.1: Process Innovation** | Continuous, systematic evaluation of process innovations. | **`[Target / Not Yet Claimed]` — AI Architectural Innovations**: Multi-model adversarial reviews (intra-sprint `pro` $\leftrightarrow$ `flash` plus cross-vendor **Claude** & **ChatGPT**); isolated in-place `.reviews/` Emacs sandbox; dynamic contract tests. |
| | **PA 5.2: Process Optimization** | Continuous closed-loop improvement based on quantitative feedback. | **`[Target / Not Yet Claimed]` — Closed-Loop Ceremony 2 Retro Countermeasures**: Mandatory root-cause analysis (RCA) and concrete process/skill adjustments in the Retrospective prior to sprint merge whenever a PA 4.2 Special Cause Variation is detected. |

### Assessed Capability Profile (2026-12-05)

Source: independent dual-vendor ASPICE 4.0 re-assessment (`ATT-10050` / `ATT-9548`) of `develop` @ `815414ba` + KW49 verification @ `d1525000` — Anthropic Claude Opus 5.5 High pass ([`2026-12-04_claude_aspice_audit.md`](engineering/aspice_audits/2026-12-04_claude_aspice_audit.md), `planModel=MODEL_PLACEHOLDER_M402`) and Google Gemini pass ([`2026-12-04_dual_vendor_aspice_audit.md`](engineering/aspice_audits/2026-12-04_dual_vendor_aspice_audit.md)), evaluated alongside [`docs/management/lean_aaa_v2_evaluation.md`](management/lean_aaa_v2_evaluation.md). Both passes conclude **CL2 is not yet attained** (`ATT-9494` `20/26` closed; `7/7` KW48 audit items closed). The stricter independent (Claude) rating governs claimed status.

| Process | Claimed CL (Claude) | Reconciled Delta (`11-21` $\rightarrow$ `12-05`) | Key remaining blocker to next level |
| :--- | :---: | :--- | :--- |
| SYS.2 System Requirements Analysis | 1 | CL 1 *(unchanged)* | Stakeholder requirements & PO baseline stamp (`ATT-9521`, weekly PO sign-off) |
| SYS.3 System Architectural Design | 1 | CL 1 *(unchanged)* | System mode model, rationale & PO baseline stamp (`ATT-9521`) |
| SYS.4 System Integration & Integration Verification | **0** | CL 1 candidate *(`6/6` APK checks PASS)* | Fresh RC re-run bound to `V5.0.0-rc1` at M3 (`2026-12-13`) |
| SYS.5 System Verification | **0** | CL 0 *(unchanged)* | Execute attested Pixel 10 field runs (`ATT-8423`, `ATT-8428`..`8434`, scheduled M4 `2026-12-14..27`) |
| SWE.1 Software Requirements Analysis | 1 | CL 1 *(weakened)* | Verifier REQ heading attribution & version-bump guard (`ATT-10123`), feature-structured spec (`ATT-9522`) |
| SWE.2 Software Architectural Design | 1 | CL 1 *(unchanged)* | Rule/skill routing consistency (`ATT-10127`), PO baseline sign-off |
| SWE.3 Software Detailed Design & Unit Construction | 1 | CL 1 *(improved)* | Complete dual-vendor code-review rotation (`ATT-10173`..`10185`), Lint ingress & Detekt ratchet (`ATT-10125`) |
| SWE.4 Software Unit Verification | 1 | CL 1 *(strengthened)* | Non-fail-fast verifier (`ATT-10123`), weekly commit binding (`ATT-10124`), `auto_gate` hardening (`ATT-10125`), regression selection (`ATT-9518`) |
| SWE.5 Software Component & Integration Verification | **0** | CL 0 / CL 1 candidate | Multi-screen & API 26–30 sweep coverage + hashed instrumented JUnit (`ATT-10130`) |
| SWE.6 Software Verification | **0** | CL 0 *(unchanged)* | Release-level V5.0.0 unit-test zip + `7/7` Group B manual NFRs (M4); Group A honesty fixed in `ATT-10128` |
| MAN.3 Project Management | **0** | CL 0 *(improved; `ATT-9524` closed)* | Weekly PO session cadence (`ATT-10133`/`10163`), Jira `V5.0.0.releaseDate` (`ATT-10132`) |
| SUP.1 Quality Assurance | **0** | CL 0 *(mixed; `ATT-9517` closed)* | Dedicated `JIRA_QA_USER` (`ATT-10126`), Tier-A Claude Opus fallback & `M402` mapping (`ATT-10105`), stratified `>= 5%` QA sample |
| SUP.8 Configuration Management | 1 | CL 1 *(improved; `ATT-9896`/`10129`)* | Commit authorship/trailers (`ATT-9525`), Strava/Dropbox credential rotation (`ATT-10059`/`10060`) |
| SUP.9 Problem Resolution Management | 1 | CL 1 *(strengthened; `ATT-9516` closed)* | PO baseline sign-off for CL 2 PA 2.2 |
| SUP.10 Change Request Management | 1 | CL 1 *(unchanged)* | Batch PO `Last-Approved-Baseline` sign-off (`ATT-10133`/`10163`) |

**Claim rule:** This profile SHALL only be raised on the basis of a subsequent independent assessment record in `docs/engineering/aspice_audits/` and PO sign-off; agents SHALL NOT upgrade claimed levels on their own.

## Two-Tier Device Verification Policy (ATT-6506 / REQ-TST-004)
To ensure 24/7 autonomous agent execution without disrupting the Product Owner's physical daily driver smartphone (`Pixel 10`), a strict Two-Tier Device Policy is enforced across all tooling and governance:
1. **In-Sprint Per-Ticket Validation (Phase 2, Stages 1–5)**: Autonomous agents execute on-device verification exclusively against an emulated device (`emulator-5554`, `Pixel_8_Android_15` via `tools/agent_emulator.py`). Desk simulation tools (`fake_gps.py`, `simulate_kill.py`, `replay_workout.py`) enforce physical phone guardrails and abort if targeting physical USB hardware in agent mode.
2. **Full-Sprint Integrated Evaluation (Ceremony 2, Sprint Review)**: The integrated release candidate on `sprint/<SPRINT_NAME>` is built and verified on the **real physical phone** (`Pixel 10`, `ANDROID_SERIAL=<physical_serial> ./gradlew installDebug`), guaranteeing real hardware validation before sprint completion.

## Problem Resolution & Commit Hygiene (`SUP.9` / `REQ-PRO-121`)
* **Every Fix Has a Problem Record**: Post-cutoff commits (including hotfixes and Tier-2 fixes) MUST reference an `ATT-\d+` ticket key (`.githooks/commit-msg`, `verify_requirement_governance.py --check-commit-hygiene`). Unresolved Git conflict markers are blocked locally (`.githooks/pre-commit`) and in CI (`--check-conflict-markers`). Activate local hooks via `git config core.hooksPath .githooks`.
* **SUP.9 Resolution States & `process-escape` Tracking**: Bugs support explicit resolution states (`Rejected`, `Duplicate`, `Cannot Reproduce`, `Fixed` via `jira_util.py resolve-bug`), require fix verification before `Final Review (Human)`, and track gate/Tier-2 escapes via deduplicated `process-escape` Bugs (`file-process-escape`).

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-11-17 | AI Agent (`ATT-8164`) | `ATT-8164` | Added `DOC-GOV-PROTOCOL` header and reconciled `9 Core Rules`, `Rules 1–85+`, and `6-Stage` lifecycle (`Stages 1–5` + `Stage 6`). |
| `1.0.1` | 2026-11-17 | AI Agent (`ATT-8165`) | `ATT-8165` | Documented SUP.9 commit-key/conflict-marker hooks, bug resolution states, and `process-escape` problem records (`REQ-PRO-121`). |
| `1.0.2` | 2026-11-17 | AI Agent (`ATT-8168`) | `ATT-8168` | Suspended unsupported CL3–CL5 claims as `[Target / Not Yet Claimed]` pending verified CL2 attainment (`REQ-PRO-122.6`). |
| `1.0.3` | 2026-11-21 | Independent ASPICE Assessor (Anthropic Claude Opus 5.5) | `ATT-9494` | Interactive-PO: replaced unsubstantiated "Level 1–2 active baseline" claim with assessed status (CL1 partially achieved, CL2 `[Target / Not Yet Claimed]`); added per-process Assessed Capability Profile from the 2026-11-21 dual-vendor audit and claim rule. |
| `1.0.4` | 2026-12-06 | Workflow Architect (`Interactive-PO`) & Rainer Blind (PO) | `ATT-9548` | Interactive-PO: recorded permanent **Keep & Adjust** adoption of Lean AAA v2 (`docs/management/lean_aaa_v2_evaluation.md`) and refreshed Assessed Capability Profile to the `2026-12-05` independent Claude Opus 5.5 High re-assessment (`2026-12-04_claude_aspice_audit.md` / `ATT-10050`), preserving truthful strict ratings (`9/15` CL 1, `0/15` CL 2; `SYS.4`/`SWE.5` CL 1 candidates) and updating remaining blockers. |
