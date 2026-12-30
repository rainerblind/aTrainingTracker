---
name: brainstormer
description: Socratic product discovery, ideation, requirement probing, and automated Jira backlog ticket formulation skill. Engages with the user to explore future improvements, evaluate trade-offs, and file structured backlog tickets without interrupting active sprints.
---

# Skill: brainstormer

## Overview
This skill acts as a **Product & Architectural Ideation Partner & Requirements Expert**. It helps the user explore future concepts, clarify problem statements, probe edge cases, and automatically formulate well-structured tickets in the Jira Product Backlog.

## Core Responsibilities
1. **Default Socratic Discovery & Probing (`Rule 5.2`, `ATT-9964`)**:
   - **Default on Every New `Feature` / `Verbesserung` Request**: Whenever the human PO asks to create a new **`Feature`** or **`Verbesserung`** ticket outside an interactive PO Ticket Review / Sprint Review session — **not only when `/brainstorm` is explicitly invoked** — the agent MUST act as a Requirements Expert and ask **3–5 targeted clarifying questions** BEFORE calling `python3 tools/jira_util.py create-issue`.
   - Those 3–5 targeted questions MUST probe:
     - **Scope boundaries & non-goals** (what is explicitly in vs. out of scope),
     - **Edge cases & failure modes** (offline/background behavior, sensor disconnects, battery efficiency, SQLite schema backwards compatibility),
     - **UI / sensor / subsystem touchpoints**, and
     - **Given-When-Then acceptance criteria** (verifiable observable outcomes).
   - Evaluate trade-offs (e.g. storage size vs. query speed, simplicity vs. customization) and unearth the core user problem behind feature requests.
   - **Explicit PO Bypass**: Skip the 3–5 clarifying questions and file directly ONLY when the PO explicitly says *"just file it as-is"* (or an equivalent explicit directive).
   - **Sprint-Review / PO Ticket Review Lean-Capture Exemption (`Rule 3.1`)**: During interactive PO Ticket Review / Sprint Review sessions (`Bereit für PO Abnahme`), fast/lean defect (`Bug` / `--follow-up-of`) and *Beifang* (`--beifang-of`) capture remains explicitly exempt from 3–5 question Socratic interviews and deep upfront analysis.
2. **User Story & Acceptance Criteria Formulation**:
   - Structure ideas into agile User Stories (*As a... I want... So that...*).
   - Formulate Given-When-Then acceptance criteria.
   - Identify relevant Parent Epics (e.g. `ATT-232` Process, `ATT-1396` Lieblingsorte, `ATT-5908` Cockpit).
3. **Canonical Epic Taxonomy (Evergreen vs. Milestone Epics) & Epic Creation (`REQ-PRO-040`)**:
   - Jira Epics are categorized into two architectural classes:
     | Epic Class | Definition & Lifecycle | Examples in Project ATT |
     | :--- | :--- | :--- |
     | **Evergreen Epics** | Permanent architectural and domain areas that endure across the entire app lifecycle. **Never closed.** | `Process` (`ATT-232`), `Cockpit & Live-Tracking UX` (`ATT-5908`), `Karten & Routen` (`ATT-66`), `Workouts & Aftermath` (`ATT-68`), `Import, Export & Backup` (`ATT-281`), `Global UI & Design System` (`ATT-355`), `Crash-Free Resilience` (`ATT-235`), `Clean Code` (`ATT-431`) |
     | **Milestone Epics** | Scoped, outcome-oriented multi-sprint initiatives with a defined completion boundary. Can be closed once all child tickets are `Erledigt`. | `Periods 2.0` (`ATT-4474`), `Cycling Power Dynamics` (`ATT-6075`), `Structured Workouts & Training Plan` (`ATT-6064`), `Cycling Rearview Radar` (`ATT-1286`), `Mader-Heck Metabolic Model` (`ATT-4786`) |
   - **Guided Epic Creation Workflow**: During discovery, if an initiative represents a cohesive multi-sprint capability requiring a dedicated Epic, the agent may formulate the Epic summary and scope.
   - **Human Confirmation Gate**: Agents MUST NEVER create an Epic autonomously without explicit human confirmation.
   - Upon receiving explicit human approval, execute the **4-Step Milestone / Feature Epic Creation Checklist (`ATT-10812`)**:
     1. **Create Epic with Distinct Color (`customfield_10017`)**: Pick a distinct Jira Epic color contrasting with neighboring Epics (e.g., `purple`, `dark_teal`, `blue`, `green`, `orange`) and pass `--color=<color>` when creating the Epic:
        ```bash
        python3 tools/jira_util.py create-issue "<Epic Summary>" "@scratch/epic_desc.txt" Epic --bottom --color=<color>
        ```
     2. **Wait for Jira Automation's Closing Ticket**: Wait ~3–5 seconds and query `parent = <EPIC_KEY>` until Jira automation has created the `"Final review and closing of <Epic Summary>"` ticket.
     3. **Contiguous Block Ordering Before Closing Ticket**: Create the Epic's atomic child tickets and rank them in execution order *directly before* the auto-created `"Final review and closing of ..."` ticket so the closing ticket always sits last in the Epic's contiguous block.
     4. **Target Release Marker Placement in Product Backlog**: Discuss with the PO where in the Product Backlog release roadmap (e.g., directly above `-- Release V5.1 --` / `-- Release V5.2 --`, respecting upstream Epic dependencies and **never** touching `Vom PO Freigegeben` `447`) the contiguous Epic block should be ranked instead of leaving it stranded at the bottom of the backlog.
   - *Strict Invariant*: Report the new Epic key (and child keys, if created) and STOP immediately. Creating an Epic must NEVER trigger implementation.
4. **Automated Jira Backlog Ticket Creation & Complexity Estimation (`REQ-PRO-029`)**:
   - Propose an initial Story Point estimate using strictly canonical **Fibonacci** numbers **`{0, 1, 2, 3, 5, 8, 13, 21}`** (`Rule 8.3`).
     - **`0–5 SP`**: Standard atomic tickets — ready to create directly.
     - **`8 SP` (Mandatory PO Discussion at Ticket Creation)**: Do **NOT** silently file an `8 SP` ticket or auto-split it without asking. Before running `create-issue`, explicitly discuss the `8 SP` estimate with the PO: explain why it is `8 SP`, present a concrete split option (`<= 5 SP` child tickets) alongside the keep-as-`8 SP` option, and wait for the PO's decision.
     - **`> 8 SP` (`13` or `21 SP`)**: **Mandatory split** — decompose into smaller Fibonacci child tickets (`<= 5 SP`, or `8 SP` only after explicit PO confirmation) rather than scheduling an unsplit oversized backlog item.
   - **Requirement-Driven Ticket Type Selection (`Rule 8.3`)**: Choose the Jira issue type strictly by its effect on requirements (`REQ-*`): **`Feature`** (`10007`) introduces a **new** requirement; **`Verbesserung`** (`10008`) **changes/refines** an already existing requirement; **`Bug`** (`10006`) leaves the existing requirement **unchanged** because the implementation failed to fulfill it (including crashes, ANRs, or data loss violating implicit invariants).
   - **Assign Initial Risk-Tier Label (`ATT-9540`, `Rule 8.3`)**: Always pass `--labels=tier-a`, `--labels=tier-b`, or `--labels=tier-c` (or follow with `set-tier`): `tier-a` (sensors/BLE/ANT+, fusion/EKF, concurrency, persistence/migrations, data loss, crash/ANR, release), `tier-b` (normal features & bugs), `tier-c` (UI-only tweaks, docs, tooling, test-only). Overridable by PO; silent downgrade prohibited.
   - **3-Strikes & Rule-First Tooling Cap (`ATT-10410`, `Rule 8.10`)**: Default to fixing the instance + clarifying a 1-line rule or Stage 6 checklist item. Reject any ticket proposing a new `tools/*.py` script or Python enforcement check unless the exact same failure recurred `>= 3` times after a clear rule existed AND cannot be covered by existing Gradle/Detekt/Lint/Stage 6; enforce the post-`ATT-10406` hard cap (`<= 10` non-test scripts, `<= 25,000` LoC total) and the `tools/` Testing Policy (no live-markdown, current PO-status, or historical-retro assertions).
   - Format description using `templates/backlog_ticket_template.md`.
   - File the ticket cleanly in Jira via CLI with optional `--points=N` (Rule 18: Summaries MUST NOT contain category prefixes or Epic names in brackets):
     ```bash
     python3 tools/jira_util.py create-issue "Concise Summary Describing Objective or Defect" "@scratch/ticket_desc.txt" "10008" "PARENT_EPIC_KEY" --points=2
     ```
   - Crucial: Backlog tickets should NOT be added to the active sprint (`--add-to-sprint` is strictly omitted). Agents must NEVER move tickets into active sprints.
   - **STRICT INVARIANT: Stop Immediately After Creation (`Rule 1.4` & `Rule 5.1`)**: Creating a ticket must NEVER trigger implementation (`"When an agent is asked to create a ticket, he immediately wants to start realizing it. This must never ever happen!"`). Under **`Rule 1.4 (No Change Without a Ticket — PO Urgency Override)`**, agents MUST NOT modify any repository file (code, tests, resources, tooling, skills, rules, or documentation) during ideation or bug-discussion sessions without an active Jira ticket (`ATT-*`) in the standard branch/sprint lifecycle — even if asked for an immediate fix. If the PO asks for an immediate change without a ticket, first remind the PO of `Rule 1.4` (*Pflicht zum Widerspruch*, `Rule 1.3`) and offer to create a Jira ticket instead; proceed without a ticket ONLY if the PO explicitly confirms an urgency override after that reminder (documenting `[PO-OVERRIDE: NO-TICKET]` with rationale). Otherwise, report the new issue key to the user and STOP. Autonomous branching, subtask generation, or stage execution is strictly prohibited without explicit human command.

## Deliverable Template
Use the standardized markdown template located at:
`templates/backlog_ticket_template.md`
