---
name: sprint-planner
description: Facilitates the agile Sprint lifecycle ceremonies. Conducts upfront Coordinator batch audit and exception-based clarification at Sprint-Start (keeping approved tickets in Zu erledigen until Stage 1 Analysis actually starts for each ticket) and facilitates the one-by-one Sprint-End Joint Review (evaluating tickets in Final Review, merging accepted tickets, or bouncing back to Analysis).
---

# Skill: sprint-planner

## Overview
This skill acts as the **Agile Sprint Facilitator & Scrum Master**. It orchestrates the two human-in-the-loop anchor points of every sprint and governs the **Strategy A (Sprint Integration Branch)** continuous integration model:
1. **Phase 1: Sprint-Start & Coordinator Ticket-Screening** (Establishing `sprint/<sprint_id>`, auditing all sprint tickets in detail upfront, and resolving any open questions while keeping tickets in `Zu erledigen` until each ticket's Stage 1 Analysis starts).
2. **Phase 2: Autonome In-Sprint Pipeline mit Continuous Sprint Integration** (Agents work autonomously, merging verified tickets directly into `sprint/<sprint_id>` to eliminate merge conflicts).
3. **Phase 3: Sprint-Ende & Joint Review** (Strict one-by-one evaluation on the integrated, Tier-2-verified sprint baseline, release sign-off, and final merge to `develop`).

### PO Coordinator Model Selection & Phase-Boundary Handoff Checkpoints (`Rule 81` — `ATT-6289`)
The Product Owner (human user) manually switches the top-level Coordinator model across the three sprint phases (while persistent Epic subagents in Phase 2 explicitly specify `Model: "pro"` and `Model: "flash"` per Core Rule 7):
* **Planning (Ceremony 1)**: `Argon` or `Carbon`
* **Main Execution (Phase 2 Coordinator)**: `Flash`
* **Review & Retro (Ceremony 2 — Sprint & Epic Reviews)**: `Gemini 4 Carbon` (`Pro` model for Sprint and Epic Reviews only)

Because model switching in the chat UI is a manual human action, the Coordinator **MUST** enforce two explicit phase-boundary handoff checkpoints (and **zero** interruptions inside Phase 2 itself):
1. **End of Ceremony 1 $\rightarrow$ Phase 2 Handoff**: After sprint screening and open questions are resolved (with all tickets kept in `Zu erledigen` per Rule 78), conclude Ceremony 1 with: *"Ceremony 1 Planning complete. Please switch the model to `Flash` and reply `start` to begin autonomous Phase 2 execution."* Wait for the user's `start` on `Flash` before spawning subagents.
2. **End of Phase 2 $\rightarrow$ Ceremony 2 Handoff**: After all sprint tickets reach `Final Review (Human)` and the Tier 2 Sprint Integration & CI Gate + `./gradlew installDebug` pass 100%, conclude Phase 2 with: *"Phase 2 and Tier 2 Gate complete. Please switch the model to `Gemini 4 Carbon` to begin Ceremony 2 (Sprint & Epic Review and Retro)."*

---

## Strategy A Branching Model & PO-Aligned Continuous `Schicht` Cadence (`ATT-8030` evolved)

To eliminate merge conflicts across shared living documents (`docs/requirements.md`, `docs/tests.md`, Navigation, ViewModels), maintain continuous autonomous delivery, and decouple human device testing from development blocking:
* **PO-Aligned 3-`Schicht` Cadence (`05:00`, `15:00`, `22:00`) & Naming (`YYYY-MM-DD_0x_Schichtname`)**:
  * Continuous autonomous sprints operate as three PO-aligned **`Schicht` windows** local time:
    - **`01_Früh`**: `05:00 – 15:00` (10h)
    - **`02_Spät`**: `15:00 – 22:00` (7h)
    - **`03_Nacht`**: `22:00 – 05:00` (7h)
    using naming **`YYYY-MM-DD_0x_Schichtname`** (e.g. `2026-11-16_02_Spät`, `2026-11-16_03_Nacht`).
  * **Two-Tier Master Orchestrator $\leftrightarrow$ Fresh Per-`Schicht` Coordinator (`.agents/skills/schicht-orchestrator/SKILL.md`)**:
    - Under continuous autonomous operation, a lightweight **Master Orchestrator** conversation on **Gemini 4 Neon (Medium)** (`gemini-4-neon-medium`) spawns a **brand-new top-level conversation per `Schicht`** pinned to **Gemini 4 Neon (High)** (`agentapi new-conversation --model=gemini-4-neon-high --title="Schicht YYYY-MM-DD_0x_Schichtname"`, `nestingDepth: 0`) so each `Schicht` runs with zero cross-`Schicht` compaction drift and guarantees `Model: "inherit"` subagents execute on Gemini 4 Neon (High) while routine lanes stay on `Model: "flash"` (`Rule 7.2`).
    - Each `Schicht` Coordinator owns **strictly one `Schicht`** and SHALL NOT branch or start the next `Schicht` itself.
  * **Schichtwechsel & Deterministic Sequential Handoff (`05:00` / `15:00` / `22:00`)**: At each `Schichtwechsel` (`05:00` / `15:00` / `22:00` local time), the Master sends `CLOSE_SCHICHT` via `agentapi send-message`. The closing `Schicht` Coordinator freezes merges onto `sprint/<CLOSING_SCHICHT>`, snapshots any dirty tracked/untracked WIP on active `feature/<KEY>` worktrees (`wip(<KEY>): pre-Schichtwechsel snapshot`) **before** terminating all active lane/Stage-6 subagents cleanly via `manage_subagents(Action="kill_all")`, keeps all Stage-6-verified `Final Review (Human)` items in the closing Schicht (archived post-close into `Bereit für PO Abnahme` ID `453` with `sprint-<SCHICHT_ID>` label and zero artificial WIP/overflow cap), runs the **Lean Tier-2 Gate** (`./gradlew :app:assembleDebug :app:lintDebug :app:compileDebugAndroidTestKotlin :app:testDebugUnitTest --rerun --tests <SprintTouchedSuites> --tests "com.atrainingtracker.trainingtracker.build.*" --tests "com.atrainingtracker.trainingtracker.integration.*" --tests "com.atrainingtracker.trainingtracker.localization.*" --max-workers=1 && python3 tools/verify_requirement_governance.py && python3 tools/check_static_analysis_baselines.py --require-pmd --base-ref develop`, never `--rerun-tasks`, plus Python `tools/test_*.py` and safety linters; full `:app:testDebugUnitTest`, `:app:detekt`, and `:app:koverXmlReportDebug` run once a week during the Dual-Vendor Code Review / ASPICE Audit per `Rule 3.5` and on releases), records Ceremony 2 Retro/metrics/gates/QA audit/risk review (with `post-weekly-rollup`), merges `sprint/<CLOSING_SCHICHT>` `--no-ff` into `develop`, creates the immutable annotated tag + SUP.8 manifest (`sprint/<CLOSING_SCHICHT>`) and commits `manifest.md` onto `develop`, **then** on the final `develop` HEAD assembles the Schicht-stamped Abschlussstand debug APK (`./gradlew :app:assembleDebug -PstampGitHash=true -PstampSchichtName=<CLOSING_SCHICHT>`), archives it under `~/.cache/att_schicht_apks/` with atomic `latest.apk`/`latest.json` (max 10 retained) and best-effort `Pixel 10` install via `python3 tools/baseline_manager.py archive-apk --schicht <CLOSING_SCHICHT> --sha "$(git rev-parse --short develop)" --install-if-attached` (never blocking rollover if unplugged), flushes co-resident memory (`python3 tools/parallel_sprint_lock.py -- ./gradlew --stop` under `/tmp/att_build_merge.lock` and `python3 tools/agent_emulator.py shutdown` under `/tmp/att_emulator.lock` — no-op if no emulator runs, never touching physical devices), closes the Jira sprint, notifies the Master via `agentapi send-message <MASTER_ID> "SCHICHT_CLOSED ..."`, and **stops cleanly**.
  * **Next-`Schicht` Spawn (Owned by Master Orchestrator)**: Strictly **after** receiving `SCHICHT_CLOSED` and confirming `develop` & Jira are clean, the Master checks carryover WIP and **`Vom PO Freigegeben`** (ID `447`); if eligible work exists, it verifies `gemini-4-neon-high` availability and spawns a brand-new `Schicht` Coordinator conversation, which branches `sprint/<NEW_SCHICHT>` off updated `develop`, carries active WIP (`carryover-wip`), fills free lanes Just-in-Time (`pack-sprint <NEW_SPRINT_ID> --lanes 3`, strictly 1 highest-ranked disjoint-Epic ticket per free lane, re-invoked whenever a lane completes a ticket) from ID `447` `ORDER BY rank ASC`, records Ceremony 1 Risk Review, and starts Strategy A execution (if both `447` and active WIP are empty, the Master skips spawning an empty `Schicht` and waits for the next `Schichtwechsel`).
* **Protected Four-Tier Jira Board (`SUP.10.BP4`)**:
  1. **Tier 1 (`active` Schicht)**: Current `Schicht` execution container.
  2. **Tier 2 (`Vom PO Freigegeben`, permanent `future` pseudo-sprint ID `447`)**: Strictly PO-curated approved queue positioned below active/planned Schichten. Agents SHALL NEVER promote Product Backlog tickets into ID `447` or reorder it (`jira_util.py` tamper lock); `--as coordinator` may pull ranked `Zu erledigen` tickets out of `447` into a starting Schicht and keep `447` below future Schichten via `/rest/agile/1.0/sprint/{id}/swap`.
  3. **Protected Human Queues (`future` pseudo-sprints — NEVER touched by AI work loops)**:
     * **`Bereit für PO Abnahme`** (ID `453`): The PO's single action inbox collecting both completed `Final Review (Human)` tickets moved out of closed Schichten post-close (`archive-po-acceptance`) **and** non-field-test tickets requiring PO action (PO decisions, Play Console/OAuth prerequisites, interactive-PO audit tasks — routed via `route-po-action <KEY>`) so Backlog and `447` remain uncluttered until PO action/sign-off -> `Erledigt`.
     * **`Bereit für PO Systemtest`** (ID `454`): Strictly for outdoor/field-test physical system verification tickets (`SYS.5`) and *Deferred Field Test* items requiring real outdoor rides / hardware testing (`Rule 7.6`, routed via `defer-systemtest <KEY>`). Never pulled into active AI sprints (`pack-sprint` skips `human-execution`, `453`, and `454`).
  4. **Tier 4 (`Product Backlog`)**: Unapproved backlog / follow-up proposals.
* **Dual-Ticket Retrospective Model (`Review & Retro` + Rolling `Wochen Review & Retro`)**:
  * Retain a lean per-Schicht `Review & Retro - Schicht YYYY-MM-DD_0x_Schichtname (HH:MM - HH:MM)` ticket (logs automated metrics, gates, QA audit, optional `installDebug` status & anomalies) alongside a persistent rolling **`Wochen Review & Retro`** ticket (Epic `ATT-232`) pushed forward week-to-week for the 1x/week consolidated human retrospective (weekly SPC trends, `docs/management/risk_register.md`, skill updates, and weekly external review tickets).
* **Sprint Branch**: Created at Schicht-Start from `develop`: `sprint/<SCHICHT_NAME>` (e.g. `sprint/2026-11-16_02_Spät`).
* **Feature Branches**: Each ticket branches from `sprint/<SCHICHT_NAME>`: `feature/<KEY>`.
* **Single Atomic Commit per Ticket ("One Commit per Ticket", Rule 44, `REQ-PRO-125`)**: Upon Gate 5 `PASS`, `feature/<KEY>` remains intact while Stage 6 Cold Review audits `git diff sprint/<SCHICHT_NAME>...feature/<KEY>` strictly read-only. ONLY upon Stage 6 `final-review-verdict PASS` does `--merge-ticket` integrate `feature/<KEY>` into `sprint/<SCHICHT_NAME>` as **strictly one atomic commit** (`git merge --squash feature/<KEY> && git commit -m "<KEY>: <Summary>"`), delete `feature/<KEY>`, and advance the parent ticket to `Final Review (Human)` (`sprint-<SCHICHT_ID>` label).
* **Schicht-End Integration**: Upon Tier-2 Gate green at `05:00`/`15:00`/`22:00` (or interactive Ceremony 2 close), `sprint/<CLOSING_SCHICHT>` merges `--no-ff` into `develop` (`sprint/<CLOSING_SCHICHT>` tag preserved, local branch deleted).

---

## Ceremony 1: Sprint-Start & Interaktives Ticket-Screening

### Objective
Ensure that every ticket committed to the active sprint has clear, unambiguous acceptance criteria, an understood problem statement, and no unresolved architectural questions before development begins, while establishing the clean sprint integration branch.

### Step-by-Step Procedure
1. **Query Active Sprint Backlog & Ensure `Review & Retro` Ticket Exists**:
   * Find all tickets in the active sprint currently in status `Zu erledigen` using the exact active sprint ID or name (do not use generic `openSprints()` which can match multiple concurrently active sprints):
     ```bash
     python3 tools/jira_util.py search "project = ATT AND sprint = <SPRINT_ID> AND status = 'Zu erledigen' ORDER BY rank ASC"
     ```
   * **Ensure Sprint `Review & Retro`, Weekly Cadence Tickets & Prior-Week PO Session Truthfulness Exist**: Jira has an automation intended to create ceremony tickets, but it frequently fails to fire. Therefore, during Ceremony 1 (Sprint Planning / weekly rollover), the agent **MUST** ensure sprint and rolling weekly tickets exist and reconcile prior-week PO session truthfulness (`po_sessions.jsonl` / `po_deviation_<prev_iso_week>.md` if no `APPROVED` session occurred):
     ```bash
     python3 tools/jira_util.py ensure-retro
     python3 tools/jira_util.py ensure-weekly-retro
     python3 tools/jira_util.py ensure-weekly-reviews
     python3 tools/po_weekly_session.py ensure-truthfulness --week <prev_iso_week>
     ```
     *(Compute `<prev_iso_week>` deterministically on weekly rollover via `python3 -c "import datetime as dt; d = dt.date.today() - dt.timedelta(days=7); y, w, _ = d.isocalendar(); print(f'{y}-KW{w:02d}')"`; idempotent when the prior week already has an `APPROVED` or `NOT_PERFORMED` record.)* `ensure-retro` also normalizes bare/generic Jira-automation summaries (e.g., `Review & Retro` without a sprint identifier) to `Review & Retro - Schicht <SPRINT_NAME>` idempotently. `ensure-weekly-reviews` checks whether $\ge 3$ days have elapsed for Code Reviews (`docs/engineering/code_reviews/`) and $\ge 5$ days have elapsed across Pillars 2–7 (`docs/engineering/aspice_audits/`, `docs/engineering/emulator_sweeps/`, `docs/engineering/test_evidence/weekly_*.md`, `docs/engineering/qa_audits/weekly_qa_*.md`, `beta/*` Play Store Open Testing releases, `docs/engineering/community/weekly_reddit_*.md`), automatically creating deduplicated `Verbesserung` tickets under Epic `ATT-232` (and Epic `ATT-2273` for the strictly read-only Reddit community scan) ranked at `rank-top` (`add_to_sprint=False`, `rank_top=True`), and as Pillar 8 (`ATT-10163`) routes completed prior-week `Wochen Review & Retro - <YYYY>-KW<prev>` tickets (`ticket_iso_week < current_iso_week`, guarded against active Sunday `03_Nacht`) directly into `Bereit für PO Abnahme` (`453`) assigned to `human` on Monday without creating a second ticket or routing mid-week/weekend.
   * *Strict Invariant*: Aside from `ensure-retro` for the sprint's `Review & Retro` ceremony ticket, AI agents MUST NEVER move backlog feature/bug tickets into active sprints autonomously (`"Agents must not move tickets to sprints!"`). Only the human user assigns backlog tickets to sprints.
2. **Establish Sprint Integration Branch**:
   Create and push the sprint integration branch from latest `develop`:
   ```bash
   git checkout develop
   git pull origin develop
   git checkout -b sprint/<SPRINT_NAME>  # e.g. sprint/2026-40.1
   ```
3. **Upfront Coordinator Batch Audit & Exception-Based Clarification (`Rule 77` — `ATT-5762`, `"At the sprint start, we do not have to go through each ticket in Detail. All tickets are approved by the human by moving the ticket into the sprint. Nevertheless, the coordinating Agent should critically check each ticket in detail and ask questions before the sprint is started."`)**:
   * **No Mandatory One-by-One Walkthrough at Sprint-Start**: Because only the human user assigns tickets to an active sprint, placing a ticket into the sprint already constitutes human pre-approval. Do **NOT** force a slow ticket-by-ticket walkthrough at Sprint-Start (note: strict one-by-one review `Rule 68` applies exclusively to **Ceremony 2: Sprint Review**).
   * **Mandatory Deep Coordinator Audit of Every Sprint Ticket**: Before starting Phase 2, the Coordinator MUST inspect every regular sprint ticket (`python3 tools/jira_util.py show <KEY>`, skipping `Review & Retro`) in detail:
     * **Duplicate / Overlapping Ticket Detection (`Rule 63` — `ATT-4670`)**: Check whether any two tickets in the sprint address the same root cause or overlapping scope. Flag any duplicate immediately and propose consolidating into the primary ticket.
     * **Story Point Estimation, Risk-Tier Classification (`ATT-9540`) & Complexity Split Guardrail (`REQ-PRO-029`, `Rule 8.3`)**: Check that every ticket has both a canonical **Fibonacci** Story Point estimate from **`{0, 1, 2, 3, 5, 8, 13, 21}`** (`0–5 SP` allowed directly; `8 SP` requires a **PO decision** — discussed with the PO at ticket creation time, and implicitly confirmed once placed by the PO into `Vom PO Freigegeben` ID `447` or an active sprint; `> 8 SP` [`13, 21 SP`] $\rightarrow$ **mandatory split**) AND a canonical risk-tier label (`tier-a`: sensors/BLE/ANT+, fusion/EKF, concurrency, persistence/migrations, data loss, crash/ANR, release; `tier-b`: normal features & bugs; `tier-c`: UI-only tweaks, docs, tooling, test-only). Classify unlabeled tickets via `python3 tools/jira_util.py --as coordinator set-tier <KEY> <tier-a|tier-b|tier-c>` (`pack-sprint` refuses unlabeled tickets and prints the packed tier mix). Propose and set (`python3 tools/jira_util.py set-points <KEY> <POINTS>`) Fibonacci estimates for any unestimated tickets (flagging any newly estimated `8 SP` ticket for PO decision).
     * **Human Prerequisite & Upstream Ticket Dependency Detection (`Rule 22` & `Rule 81` — `ATT-6181`/`ATT-6139`)**: Check whether any ticket depends on actions only the human can perform (OAuth registration, Play Console, external hardware) OR declares upstream Jira ticket dependencies (`Dependencies: ATT-XXXX`) that were left in the backlog outside the sprint; flag any missing upstream prerequisite immediately.
     * **Ambiguity, Tooling Diet (`ATT-9547`, `Rule 8.10`) & Edge-Case Audit**: Critically verify that the problem statement, acceptance criteria, and architectural boundaries are unambiguous. Reject or flag any ticket proposing new process tooling (`tools/*.py`) or a new `docs/engineering/*` category that does not reference a concrete measured problem (`method_scorecard.jsonl` metric, SPC alert, or archived ASPICE/QA audit finding).
   * **Project Risk Register Review & Timestamp Update (`REQ-STP-010` — `ATT-6151`, ASPICE `MAN.3.BP5`)**:
     * The Coordinator MUST inspect `docs/management/risk_register.md`:
       1. Verify that active project risks (`RISK-001`..`RISK-006`) are reviewed against current sprint scope and operational context.
       2. Confirm that every risk evaluated with High Exposure ($E \ge 15$) links to an active or planned Jira remediation ticket.
       3. Append a row to the Sprint Review Log table in `docs/management/risk_register.md` recording the review date, current sprint ID, and reviewer notes.
   * **Prior Sprint QA Audit Corrective Action Verification (`REQ-PRO-091.4` — `ATT-7558`, ASPICE `SUP.1`)**:
     * The Coordinator MUST inspect the previous sprint's QA process audit report in `docs/engineering/qa_audits/`:
       1. Review Section 4 ("Non-Compliance Tracking & Remediation") of the prior sprint's QA audit report.
       2. Verify that all referenced Jira corrective-action tickets (`[ATT-XXXX]`) for non-compliant findings are either completed (`Erledigt`) or actively scheduled in the active sprint backlog.
       3. Flag any unaddressed or orphaned non-compliance findings to the human user before sprint execution begins.
   * **Periodic Pixel 10 Debug Heap Hygiene Check (`REQ-STB-022.4` — `ATT-9352`)**:
     * Whenever the reference Google Pixel 10 (`66020DLCR002FL`) is attached via ADB during Ceremony 1 (or any connected-device hygiene check), inspect `files/debug_hprof/` and `files/debug_heap/` on `com.atrainingtracker.debug`:
       1. List artifacts via `adb -s 66020DLCR002FL shell run-as com.atrainingtracker.debug ls -la files/debug_hprof files/debug_heap`.
       2. If an `.hprof` dump exists or a `.heap.csv` log shows sustained abnormal heap growth / `>= 70%` high-water crossing, pull it via `adb -s 66020DLCR002FL exec-out run-as com.atrainingtracker.debug cat <file> > /tmp/<file>`, inspect the evidence, file a structured backlog `Bug` ticket under Epic `ATT-235` (*Crash-Free Resilience*, stopping immediately per `Rule 5.1` without starting autonomous implementation), and **delete the processed file from the device** (`adb -s 66020DLCR002FL shell run-as com.atrainingtracker.debug rm <file>`) so it is not re-triaged on subsequent checks.
       3. Clean/healthy `.heap.csv` logs showing no anomaly may also be pruned via `run-as com.atrainingtracker.debug rm <file>` after review.
   * **Consolidated Presentation & Approval — Keep Tickets in `Zu erledigen` Until Stage 1 Starts (`Rule 78` — `ATT-5829`, `"Tickets sollten von den Agenten erst dann nach Analyse geschoben werden, wenn die Analyse startet."`)**:
     * Present a compact overview table of all sprint tickets (Rank, Key, Summary, Story Points, Audit Status) together with any specific clarifying questions or proposed estimates in a single turn.
     * Wait for the user's confirmation (and answers to any open questions) and update any refined descriptions (`python3 tools/jira_util.py update-desc <KEY> ...`).
     * **Strict Prohibition of Batch-Moving at Sprint-Start (`Rule 2.4` / `Rule 78`)**: Do **NOT** batch-transition all sprint tickets out of `Zu erledigen` during Ceremony 1. Approved sprint tickets **MUST remain in `Zu erledigen`** until work actually begins for that specific ticket in Phase 2 (so the Jira board reflects live progress and untouched tickets remain in `Zu erledigen` if a sprint ends early).
4. **Handoff to Autonomous Execution (Phase 2)**:
   Once all regular sprint tickets have been audited and confirmed in `Zu erledigen` (with the `Review & Retro` ticket retained for in-sprint anomaly logging and Ceremony 2 retrospective documentation), Phase 1 concludes. The agent runs `python3 tools/jira_util.py list` and verifies the active lanes are populated Just-in-Time (`1` ticket per disjoint-Epic lane via `pack-sprint <SPRINT_ID> --lanes 3`, replenished 1-by-1 whenever any lane finishes a ticket). The implementation agents (`agent1`, `agent2`) take over Phase 2:
   * **Continuous Unattended Execution, In-Progress Rollover Priority (`Rule 82` — `ATT-7161`), Tier-Aware Just-In-Time Transitions (`Rule 2.4` / `Rule 78`) & Full-Sprint Mandate**: The sprint pipeline runs continuously and autonomously across the entire sprint backlog (`ORDER BY rank ASC`) without stopping the console, pausing between tickets, or asking whether to continue (`"Again, I was asked if we should continue. → Agents should do the entire Sprint."`). **Always drain and heal rollover in-progress / Stage-6-bounced tickets FIRST** (`status IN ('Implementation', 'Analysis', 'Test Spec', 'Implementation Plan', 'Test', 'Final Review (Agent)') ORDER BY rank ASC`, excluding `Review & Retro`) before starting untouched `Zu erledigen` tickets, so bounced rollover WIP is never stranded in `Implementation` by `Zu erledigen`-only queries (`ATT-7161`). Right when work on an untouched `Zu erledigen` ticket begins, transition **only that ticket** according to its Risk Tier (`Rule 2.4`): `tier-a` $\rightarrow$ `move <KEY> "analysis"`; `tier-b` $\rightarrow$ `move <KEY> "analysis"` for Sections 1–3, `move <KEY> "implementation"` when coding begins, and `move <KEY> "test"` during verification; `tier-c` $\rightarrow$ `move <KEY> "implementation"` directly on start and `move <KEY> "test"` during verification.
   * **Automatic Realization of Mid-Sprint Added Tickets (`Rule 65` — `ATT-4776`, `"When a new ticket is added to the sprint when the sprint is already started. Please realize this ticket."`)**: Because only the human user assigns backlog tickets to sprints, any ticket added by the human user to an already-started sprint during Phase 2 (`status = 'Zu erledigen'`, excluding `Review & Retro`) carries implicit human approval. Before concluding Phase 2, always re-query the active sprint for any newly added `Zu erledigen` tickets (`python3 tools/jira_util.py search "project = ATT AND sprint = <SPRINT_ID> AND status = 'Zu erledigen' ORDER BY rank ASC"`), and for each one, transition it just-in-time per its Risk Tier (`Rule 2.4`: `analysis` for `tier-a`/`tier-b`, `implementation` for `tier-c`) when starting work and execute its tier lifecycle on `sprint/<SPRINT_NAME>` without stopping or asking for confirmation.
   * **Synchronous Parent Stage Progression (Rule 3 / Rule 45 / REQ-PRO-058)**: Whenever a stage subtask (`[Analysis]`, `[Req & Test Spec]`, `[Impl-Plan]`, `[Implementation]`, `[Test]`) transitions to `Erledigt` via `freigabe`, the parent ticket immediately advances to the next workflow column (`Test Spec` $\rightarrow$ `Implementation Plan` $\rightarrow$ `Implementation` $\rightarrow$ `Test` $\rightarrow$ `Final Review (Agent)`), enforced automatically by `tools/jira_util.py move <SUBTASK_KEY> freigabe`. Once in `Final Review (Agent)` (Stage 6), an independent Cold reviewer (**Anthropic Claude** `claude-sonnet-5-5-high` via `agentapi new-conversation` for `tier-a` with quota-verified Neon `inherit` fallback per `Rule 3.3`; `Model: "flash"` for `tier-c` / routine `tier-b`; `Model: "inherit"` / `Pro` strictly for complex or graphical `tier-b` tasks or Bounce 2–5 escalations per `Rule 7.2`) audits `git diff sprint/<SPRINT_NAME>...feature/<KEY>` plus live `emulator-5554` / simulator verification when `tools/agent_emulator.py check-install-required` reports `INSTALL_REQUIRED=true` (`Rule 3.3`, `stage6-final-review/SKILL.md`) and executes `final-review-verdict <KEY> PASS|BOUNCE ...` (with up to **5** healing bounces) before `--merge-ticket` advances the ticket to `Final Review (Human)`.
   * **In-Sprint Human Escalation Protocol**: If an agent encounters a blocker, design decision, or requirement ambiguity that strictly requires human guidance, the agent MUST NOT halt or prompt the console. Instead:
     1. Post a clarifying question/decision comment on the subtask: `python3 tools/jira_util.py comment <SUBTASK_KEY> "Question for Human: ..."`
     2. Reassign the subtask to Human: `python3 tools/jira_util.py assign <SUBTASK_KEY> human`
     3. Immediately switch context to the next available sprint ticket and continue execution.
     4. When the human answers in a comment and reassigns to coordinator, the coordinator reassigns to `agent1` to resume the ticket.
   * Each ticket branches from the active `sprint/<SPRINT_NAME>` branch.
   * **Mandatory Rules & Skills Refresh ("Obey the Rules")**: At the start of handling each ticket, the agent MUST explicitly re-read `.agents/rules/aspice_governance.md` and the skill for the active stage using `view_file` to reload constraints into active working memory and prevent context drift across compactions.
   * **One Commit per Ticket (Rule 44, `REQ-PRO-125`)**: Upon completing Stage 5 verification, `feature/<KEY>` stays intact for Stage 6 Cold Review (`git diff sprint/<SPRINT_NAME>...feature/<KEY>`); strictly after `final-review-verdict PASS`, `--merge-ticket` integrates the ticket into `sprint/<SPRINT_NAME>` as a **single atomic commit** (`git merge --squash feature/<KEY> && git commit -m "<KEY>: <Summary>"`).
   * **Parallel Sprint Execution via Just-in-Time (JIT) Disjoint-Epic Pull (`Rule 9`, `REQ-PRO-041`, `Rule 81`, `Rule 85`, `REQ-PRO-097` — `ATT-6289`, `ATT-7025`, `ATT-8030`, `ATT-8162`)**: Execute **3 active parallel lanes** across disjoint Parent Epics (with routine Stages 1–5 on `Flash` and `Pro` / Neon `inherit` reserved strictly for complex or graphical tasks per `Rule 7.2`) using **Just-in-Time (JIT) Pull** (`python3 tools/jira_util.py --as coordinator pack-sprint <SPRINT_ID> --lanes 3`, **without** `--max-sp-per-lane 13` upfront hoarding). At Schicht start and **every time any lane finishes a ticket** (merges to `Final Review (Human)`), re-run `pack-sprint <SPRINT_ID> --lanes 3`: it automatically inspects active (non-terminal) tickets in the Schicht, excludes their in-flight Parent Epics, and pulls strictly **1 highest-ranked disjoint-Epic ticket per free lane** from **`Vom PO Freigegeben`** (`447`) in strict `ORDER BY rank ASC` (skipping `human-execution` and unsplit `> 8 SP` tickets). This keeps parallel lanes conflict-free while ensuring lower-ranked follow-up tickets never leapfrog a higher-ranked 4th+ Epic and preserving PO rank order in `447`. Architecture/strategy ADRs (`Migrate vs. Keep`) MUST NOT spawn backlog follow-up tickets without prior PO approval. Persistent subagents for parallel tickets MUST be spawned with `Workspace: "share"` to ensure isolated Git worktrees. Heavy Gradle test runs, emulator ADB verification (`emulator-5554`), and post-Stage-6-`PASS` squash-merges onto `sprint/<SCHICHT_NAME>` serialize under POSIX `flock` on `/tmp/att_build_merge.lock` (`python3 tools/parallel_sprint_lock.py <cmd>`). Post-Stage-6-`PASS` squash-merges execute via `python3 tools/parallel_sprint_lock.py --merge-ticket <KEY> --sprint sprint/<SCHICHT_NAME> --summary "<KEY>: <Summary>"`.
   * **Pre-Build Schicht-Stamped Debug APK, Local Cache Archive & Best-Effort Install onto Physical Phone (`Rule 64`, `Rule 85` — `ATT-4718`, `ATT-8030`, `ATT-9960`)**: Immediately after Tier-2 passes, `sprint/<CLOSING_SCHICHT>` merges `--no-ff` into `develop`, and the `sprint/<CLOSING_SCHICHT>` baseline tag + `manifest.md` commit land on `develop`, assemble the Schicht-stamped debug APK on that final `develop` HEAD (`./gradlew :app:assembleDebug -PstampGitHash=true -PstampSchichtName=<CLOSING_SCHICHT>`), archive it under `~/.cache/att_schicht_apks/` (updating `latest.apk` / `latest.json`, retaining at most 10 archives) and deploy onto an attached physical device ONLY if connected via `python3 tools/baseline_manager.py archive-apk --schicht <CLOSING_SCHICHT> --sha "$(git rev-parse --short develop)" --install-if-attached` (skipping emulators per `REQ-TST-004` — if unplugged, log deferral cleanly and continue rollover without pausing), then execute Ceremony 2 co-resident memory cleanup (`python3 tools/parallel_sprint_lock.py -- ./gradlew --stop` and `python3 tools/agent_emulator.py shutdown` under `/tmp/att_emulator.lock`, keeping emulators warm mid-`Schicht` and shutting down idle `emulator-*` instances cleanly at `Schichtwechsel` — `ATT-10241` / `REQ-PRO-150.1`).
   * **Pre-`kill_all` Worktree WIP Snapshot & Tier 2 Schicht Integration Gate at `Schichtwechsel` (`05:00`/`15:00`/`22:00` — `Rules 66, 81, 85`, `ATT-9967`)**: At `05:00`/`15:00`/`22:00` (upon `CLOSE_SCHICHT` from the Master Orchestrator per `.agents/skills/schicht-orchestrator/SKILL.md`):
     1. Freeze merges onto `sprint/<CLOSING_SCHICHT>`.
     2. **Mandatory Pre-`kill_all` WIP Snapshot**: Because `manage_subagents(Action="kill_all")` permanently deletes shared subagent worktree directories, FIRST inspect every active worktree (`git worktree list --porcelain`) on a `feature/<KEY>` branch and commit any dirty tracked or untracked changes onto `feature/<KEY>` (`wip(<KEY>): pre-Schichtwechsel snapshot`) so no completed or in-progress Stage 4/5 code is lost across the `Schicht` boundary:
        ```bash
        git worktree list --porcelain | awk '/^worktree /{wt=$2} /^branch refs\/heads\/feature\//{sub("refs/heads/feature/","",$2); print wt, $2}' | while read -r wt key; do
          if [ -n "$(git -C "$wt" status --porcelain)" ]; then
            git -C "$wt" add -A && git -C "$wt" commit -m "wip($key): pre-Schichtwechsel snapshot"
          fi
        done
        ```
     3. ONLY after all dirty `feature/<KEY>` worktrees are snapshotted, call `manage_subagents(Action="kill_all")` to cleanly tear down all active lane/Stage-6 subagents and shared worktrees.
     4. Run the **Lean Tier-2 Gate** (`./gradlew :app:assembleDebug :app:lintDebug :app:compileDebugAndroidTestKotlin :app:testDebugUnitTest --rerun --tests <SprintTouchedSuites> --tests "com.atrainingtracker.trainingtracker.build.*" --tests "com.atrainingtracker.trainingtracker.integration.*" --tests "com.atrainingtracker.trainingtracker.localization.*" --max-workers=1 && python3 tools/verify_requirement_governance.py && python3 tools/check_static_analysis_baselines.py --require-pmd --base-ref develop`, never `--rerun-tasks`, plus Python `tools/test_*.py` and safety linters; full `:app:testDebugUnitTest`, `:app:detekt`, and `:app:koverXmlReportDebug` run **once a week** per `Rule 3.5` and on releases) on `sprint/<CLOSING_SCHICHT>` (plus `git ls-tree HEAD ANT-Android-SDKs` verifying `160000` gitlink integrity) and resolve any failures before merging `--no-ff` into `develop`. Then move closing `Final Review (Human)` items to `Bereit für PO Abnahme` (`453`) post-close, notify `<MASTER_ID>` via `agentapi send-message <MASTER_ID> "SCHICHT_CLOSED ..."`, and **stop cleanly** so the Master Orchestrator spawns a brand-new `Schicht` Coordinator (`--model=gemini-4-neon-high`) for the next `Schicht` (which branches `sprint/<NEW_SCHICHT>` off `develop`, runs `carryover-wip`, and pulls 1 ticket per free lane via JIT `pack-sprint <NEW_SPRINT_ID> --lanes 3`).
   * **Lost-Wakeup Watchdog (`Rule 66` — `ATT-4864`)**: After every subagent dispatch, set one `schedule` watchdog (`DurationSeconds=1200`, `TimerCondition=<subagent id>`); if it fires, re-derive the state from Jira/git and continue. Never end a Phase 2 Coordinator turn with only a status report while tickets remain, and never let a subagent take over the Coordinator role (see `aspice_governance.md` Core Rule 7).
   * *In-Sprint Anomaly Logging*: Any process hiccups, tool issues, or user corrections during execution are immediately logged as comments in the sprint's `Review & Retro` ticket.

---

## Ceremony 2: Sprint-Ende & Joint Review

### Objective
Jointly review all completed sprint tickets with the human user against expectations on the integrated sprint build, authorize release, handle rejected items, and cleanly close the sprint into `develop`.

### Step-by-Step Procedure
0. **Step 0.5 — Stage 6 (`Final Review (Agent)`) Verification & Retroactive Cold Review Sweep (`REQ-PRO-058`, `ATT-7101`)**:
   Before presenting tickets to the human user in Step 3, verify whether any completed sprint tickets are still in status **`Final Review (Agent)`**:
   ```bash
   python3 tools/jira_util.py search "project = ATT AND sprint = <SPRINT_ID> AND status = 'Final Review (Agent)' ORDER BY rank ASC"
   ```
   * **Retroactive Batch Mode (When tickets remain in `Final Review (Agent)` at Sprint-End)**:
     1. Group the `Final Review (Agent)` tickets by Parent Epic (or batches of 1–3 tickets) and dispatch fresh **Cold Reviewers** (**Anthropic Claude** `claude-sonnet-5-5-high` for `tier-a` with quota-verified Neon `inherit` fallback; `Flash` / Neon per `Rule 7.2` & `stage6-final-review/SKILL.md`) to audit `git diff sprint/<SPRINT_NAME>...feature/<KEY>` plus live `emulator-5554` / simulator verification when `INSTALL_REQUIRED=true` against the 6-Point Adversarial Checklist.
     2. For each ticket that passes, execute `python3 tools/jira_util.py --as agent2 final-review-verdict <KEY> PASS - <<'EOF' ... EOF` to advance it to `Final Review (Human)` and assign it to `human`, then run `python3 tools/parallel_sprint_lock.py --merge-ticket <KEY> --sprint sprint/<SPRINT_NAME> --summary "<KEY>: <Summary>"`.
     3. For any ticket that fails the Cold Audit, execute `python3 tools/jira_util.py --as agent2 final-review-verdict <KEY> BOUNCE - --bounce-target=implementation <<'EOF' ... EOF` (per `stage6-final-review/SKILL.md`), heal the defect on `feature/<KEY>` (up to **5** bounces), and re-verify until all sprint tickets pass Stage 6 and integrate cleanly onto `sprint/<SPRINT_NAME>`.
1. **Mandatory Latest `Schicht`-Stand Verification & Phone Deployment at Review Start (`Rule 3.1`, Rules 62 & 65, `ATT-9960`)**:
   At the very start of any PO Ticket Review / Abnahme session (before presenting the first ticket to the human user), the agent MUST ensure the **latest closed `Schicht`-Stand (`develop` / latest `sprint/*` tag merged into `develop`)** is installed on the attached physical phone (e.g. Google Pixel 10, skipping `emulator-*`):
   1. Check the target commit SHA (`TARGET_SHA=$(git rev-parse --short develop)`) and installed debug build version on the physical phone (`adb -s <physical_serial> shell dumpsys package com.atrainingtracker.debug | grep versionName | head -n 1`).
   2. If the installed `versionName` already carries `-<TARGET_SHA>`, confirm that the latest `Schicht`-Stand is already on the phone and launch `com.atrainingtracker.debug`.
   3. Otherwise (phone is behind or unstamped), **first check the local Abschlussstand APK archive (`~/.cache/att_schicht_apks/latest.apk`)** for an archive matching `TARGET_SHA` so installation completes in ~5 seconds without rebuilding; fall back to a clean detached worktree build at `develop` only if the cached APK is missing or stale (`"Sprint Review session must start with installing the latest Schicht-Stand on the phone."`):
      ```bash
      if CACHED_APK=$(python3 tools/baseline_manager.py resolve-cached-apk --sha "$TARGET_SHA" --print-path 2>/dev/null); then
        adb -s <physical_serial> install -r "$CACHED_APK"
      else
        ANDROID_SERIAL=<physical_serial> ./gradlew installDebug -PstampGitHash=true
      fi
      adb -s <physical_serial> shell am start -n com.atrainingtracker.debug/com.atrainingtracker.trainingtracker.activities.MainActivityWithNavigation
      ```
      *(For legacy interactive single-sprint Ceremony 2 closes before `develop` merge, deploy from `sprint/<SPRINT_NAME>` and launch the Tier 2 confirmation test run `./gradlew testDebugUnitTest --max-workers=2 && python3 tools/verify_requirement_governance.py` in the background with `WaitMsBeforeAsync <= 1000`.)*
   4. If no physical phone is attached, inform the PO immediately before starting UI ticket reviews.

2. **Query Tickets Strictly from `Bereit für PO Abnahme` (Sprint ID `453`) — Never Ask Which Tickets (`Rule 3.1`)**:
   * **Hard Invariant**: Agents SHALL **NEVER** ask the PO *"Which tickets should we review?"*. PO Ticket Review / Abnahme sessions ALWAYS review **exclusively** open tickets inside **`Bereit für PO Abnahme` (Sprint ID `453`)** (both completed `Final Review (Human)` tickets and PO-action items routed via `route-po-action`) sorted strictly by backlog rank (`ORDER BY rank ASC`), and NEVER pull tickets from the currently running `Schicht`, `Vom PO Freigegeben` (`447`), or `Bereit für PO Systemtest` (`454`):
   ```bash
   python3 tools/jira_util.py search "project = ATT AND sprint = 453 AND status != 'Erledigt' ORDER BY rank ASC"
   ```
   Immediately begin Step 3 with the #1 highest-ranked ticket in `453`.

3. **Collaborative Ticket Inspection**:
   Inspect each ticket's committed changes on `develop` (the merged latest `Schicht`-Stand, or `sprint/<SPRINT_NAME>` for a legacy unmerged interactive sprint) via `git log --grep="<KEY>" -n 1 -p develop` / `git show <SHA>`.
   * **Rule (Strict Rank Order)**: Review tickets strictly in backlog rank order (`ORDER BY rank ASC`) (`"During the sprint planning and the sprint review, always respect the rank of the tickets."`). No ticket may jump ahead of a higher-ranked ticket.
   * **Rule (Single-Ticket Focus & Zero Tool Calls in Presentation Turn — `Rule 68` / `Rule 79`, `ATT-5082`, `ATT-5890`)**: Evaluate tickets **strictly one-by-one** (`"Please make one ticket after the other. Please also keep this in mind for the retro."` / `"During Review: Only one ticket at each time. 🙂"` / `"Gerade wurden irgendwie zwei Tickets vermischt. Ich ahbe nur das erste angenommen."`). Never batch or present multiple tickets simultaneously. Complete all preparatory tool calls (`set-fixversion` for Ticket $N-1$, `read_file` / `git show` for Ticket $N$) **before** emitting the presentation response for Ticket $N$, and ensure the response presenting Ticket $N$ contains **zero tool calls** so the agent turn terminates immediately and never continues after a trailing tool call to output Ticket $N+1$ before the user has responded to Ticket $N$. If a turn during Ceremony 2 revisits a *previous* ticket (e.g., to create or update a follow-up ticket) while ticket $N$ is pending review, and the user says *"Let's go to the next one"*, that means returning to ticket $N$ — **never** marking ticket $N$ approved or jumping to ticket $N+1$ before the user has explicitly evaluated ticket $N$.
   For each ticket in `Final Review (Human)`:
   * Present the walkthrough deliverable (`docs/engineering/walkthroughs/<KEY>_walkthrough.md`), a summary of changes, and a concise **Code Review of the actual git diff** (`git show` / key modified files, verifying edge-case handling, resource safety, and adherence to architectural invariants) (`"Within the last tickets, you also did a review of the code-changes. I would like to keep this."` — Sprint Retro 2026-42.4 / ATT-3679).
   * **Critical Co-Reviewer Completeness & Dynamic Symbol-vs-Source Sweep (`ATT-3534`, `Rule 81` — `ATT-6179`, `ATT-6289`)**: On refactoring, API modernization, cleanup, or migration tickets, run a targeted codebase completeness sweep (`grep -rn` or `rg` across `app/src/main`) to verify that no deprecated patterns, legacy helper calls, unmounted UI/importer islands, or `*DatabaseManager` backdoor getters were missed. On architecture (`SWE.2`) and system (`SYS.2`/`SYS.3`) documentation tickets, run a dynamic symbol-vs-source sweep verifying that every backticked `.kt`/`.java`/`.xml` filename, class, method signature, and manifest attribute exists in `app/src/main/` and that cross-document requirement allocations (`SYS.2 <-> SYS.3`) have exact bidirectional ID set equality.
   * **Mandatory Proactive Review Recommendation (`Rule 63` — `ATT-4670`, `"For some recent tickets, I asked for your suggestion during the review. This should become standard."`)**: Always conclude the presentation of each ticket with a dedicated **`Recommendation`** section stating:
     1. Your explicit verdict recommendation (e.g., **Accept as `i.O.`**, **Accept with Follow-Up Ticket**, or **Deferred Field Test**) and the technical rationale why.
     2. Whether the ticket has an **on-device UI/behavioral touchpoint** (giving the exact screen/navigation path on the phone if the user wants to test it) or is a **pure backend/unit-test ticket** already 100% verified by the automated test suite.
   * User verifies on-device behavior (Pixel 10 APK built from `sprint/<SPRINT_NAME>` and deployed to real physical hardware per Two-Tier Device Policy `ATT-6506` / `REQ-TST-004`: `ANDROID_SERIAL=<physical_serial> ./gradlew installDebug -PstampGitHash=true`) and inspects the code review and recommendation.
   * **Evaluation Decision (Mandatory PO Comment Persistence — Atomic with `set-fixversion`, `Rule 3.1`)**:
     * **Always Record PO Review Comment on the Reviewed Ticket**: Whenever setting `FixVersion` on acceptance (`i.O.` or `i.O. + follow-up`), pass `--comment "<PO comment & verdict>"` directly to `set-fixversion` (hard-enforced by `tools/jira_util.py` so `Lösungsversion` and `PO Review (<YYYY-MM-DD>, FixVersion <VERSION>): ...` are recorded atomically in one call). For Deferred Field Test or `n.i.O.` decisions without `set-fixversion`, post via `python3 tools/jira_util.py --as coordinator comment <KEY> "PO Review (<YYYY-MM-DD>): <PO comment & verdict>"`.
     * **In Ordnung (i.O. / Accepted)**:
       1. Set the active unreleased Fix Version (`Lösungsversion`) AND record the PO review comment atomically (Rule 3.1 / Rule 14):
          ```bash
          python3 tools/jira_util.py --as coordinator set-fixversion <KEY> <VERSION> --comment "<PO comment & verdict>"
          ```
       2. Human user transitions ticket from `Final Review (Human)` to `Erledigt` in Jira.
     * **User Feedback / Refinements ("No Code Changes During Review & Lean Defect Recording")**:
       * **Mandate**: Under NO circumstances may code be modified during Ceremony 2 (`"No code changes during the Sprint Review!"`).
       * **Lean Defect Recording, Follow-Up Linking vs. *Beifang* Isolation & Requirement-Driven Ticket Types (`Rule 3.1`, `Rule 8.3`)**: Do NOT conduct a deep technical root-cause or code analysis during review (`"Während des Sprint Reviews soll es noch keine detaillierte Analyse der Auffälligkeit geben. Es soll eigentlich nur ein Ticket zur Aufnahme der Auffälligkeit erstellt werden. Dabei ist es jedoch wichtig, den Kontext der Beanstandung nicht zu verlieren. Falls erforderlich ist natürlich auch eine kurze Analyse notwendig."`). Only perform a brief sanity check if strictly required to frame the issue.
         * **Select Ticket Type strictly by Requirement Effect (`Rule 8.3`)**: **`Feature`** = adds a **new** `REQ-*`; **`Verbesserung`** = **changes/refines** an existing `REQ-*`; **`Bug`** = existing `REQ-*` stays **unchanged** because implementation failed (including crashes/data-loss violating implicit invariants).
         * **Direct Follow-Up vs. *Beifang***: If the new ticket is a **direct follow-up** to the ticket currently being reviewed (`<REVIEWED_KEY>`), **ALWAYS pass `--follow-up-of=<REVIEWED_KEY>`** (creates Jira `Follow-up` link `10038` [`<NEW> is follow-up of <REVIEWED_KEY>`, with `Relates` fallback] + `po-review-followup` label + back-reference comment so auditors and `method_scorecard.py` distinguish *Clean Acceptance*, *Accepted with Refinement*, and *Accepted with Bug Escape*). If the observation is unrelated ***Beifang*** spotted elsewhere on the phone during the session, **NEVER pass `--follow-up-of`**; instead pass **`--beifang-of=<REVIEWED_KEY>`** (creates Jira `Beifang` link `10039` [`<NEW> spotted during review of <REVIEWED_KEY>`] + `review-beifang` label, strictly ignored by acceptance/escape metrics and REQ/TST auto-revert) or omit both flags (`--follow-up-of` and `--beifang-of` are mutually exclusive).
         ```bash
         # Direct follow-up linked to currently reviewed ticket <REVIEWED_KEY> (Follow-up 10038 + po-review-followup):
         python3 tools/jira_util.py create-issue "<CLEAN_SUMMARY>" "<DESC_OR_@FILE>" <Feature|Bug|Verbesserung> [EPIC_KEY] --follow-up-of=<REVIEWED_KEY>
         # Unrelated Beifang spotted during review of <REVIEWED_KEY> (Beifang 10039 + review-beifang; excluded from escape metrics):
         python3 tools/jira_util.py create-issue "<CLEAN_SUMMARY>" "<DESC_OR_@FILE>" <Feature|Bug|Verbesserung> [EPIC_KEY] --beifang-of=<REVIEWED_KEY>
         # Completely standalone backlog item (no review link):
         python3 tools/jira_util.py create-issue "<CLEAN_SUMMARY>" "<DESC_OR_@FILE>" <Feature|Bug|Verbesserung> [EPIC_KEY]
         # Upload on-device screenshot or log evidence:
         python3 tools/jira_util.py upload <NEW_KEY> <SCREENSHOT_PATH>
         ```
       * Set Fix Version AND record the PO review comment atomically on the current ticket (`python3 tools/jira_util.py --as coordinator set-fixversion <KEY> <VERSION> --comment "<PO comment & linked follow-up key>"`), have the human user transition the current ticket to `Erledigt`, and proceed strictly to the next ticket.
     * **Deferred Review State for Field-Tested Features**:
       * When a sprint ticket modifies in-ride GPS dynamics, algorithmic filtering, sensor connectivity, or real-time cycling cockpit prompts requiring outdoor rides or real-world physical activities to evaluate, move it into the dedicated human field-verification queue **`Bereit für PO Systemtest`** (ID `454`) with label `human-execution` via `python3 tools/jira_util.py --as coordinator defer-systemtest <KEY>` (keeping status `Final Review (Human)` / assigned to `human` across sprint close while `sprint/<SPRINT_NAME>` is merged to `develop`).
     * **Nicht in Ordnung (n.i.O. / Rejection of Core Scope)**:
       * Move ticket back to `Analysis` with explicit human feedback:
         ```bash
         python3 tools/jira_util.py comment <KEY> "Revision needed: [Human feedback]"
         python3 tools/jira_util.py move <KEY> "analysis"
         ```
4. **Milestone Epic Review & Human-Confirmed Closure (`REQ-PRO-040`)**:
   * Inspect project Epics via CLI:
     ```bash
     python3 tools/jira_util.py list-epics
     ```
   * If any **Milestone Epic** (e.g. `Periods 2.0`, `Cycling Dynamics`) has **0 open child tickets** remaining and all intended scope is verified:
     1. Proactively present the Epic completion status to the human user.
     2. Recommend closing the Milestone Epic (Evergreen Epics remain open indefinitely).
     3. Upon explicit human confirmation, close the Epic:
        ```bash
        python3 tools/jira_util.py --as coordinator close-epic <EPIC_KEY>
        ```
     4. *Strict Invariant*: Standard sprint tickets (`Feature`, `Bug`, `Verbesserung`) remain strictly under the Human Decision Gate. Only Milestone Epics with 0 open child tickets may be closed via `close-epic` after human confirmation.
5. **Sprint Retrospective, Tier 2 Sprint Integration Gate & Process Hardening ("Retro Before Merge")**:
   * **Mandate**: Conduct the Retrospective, run the **Lean Tier-2 Sprint Integration Gate** (or full weekly suite when scheduled) and `python3 tools/verify_requirement_governance.py` if not already verified on the exact final code tree of `sprint/<SPRINT_NAME>`, and update governance documents on `sprint/<SPRINT_NAME>` **BEFORE** merging into `develop`.
   * **Mandatory Quantitative Sprint Metrics & Scorecard Generation (PA 4.1 & PA 4.2 — `REQ-PRO-038`, `REQ-PRO-060`, `ATT-5764`, `ATT-6150`)**:
     At the very start of Step 4, the Coordinator **MUST** execute:
     ```bash
     python3 tools/jira_util.py --as coordinator sprint-metrics --record --post-to-retro
     python3 tools/verify_requirement_governance.py --check-metrics
     ```
     This calculates Gate 1–5 First-Time-Pass-Rates (FTPR), Reason Swiss Cheese defect escape rates ($p_1 \dots p_5$, $P_{\text{escape}} = \prod p_i$), **ASPICE SUP.9 bug counts/age/multi-sprint trend chart** (`REQ-PRO-121.1`), and Statistical Process Control (SPC) moving baseline limits ($\mu \pm 2\sigma$), idempotently updates `docs/engineering/metrics/process_metrics.jsonl`, verifies that planned and completed story points are $> 0$ via `--check-metrics`, and posts the markdown scorecard (including the Bug Trend vs Previous Sprints section) directly as a comment on the sprint's `Review & Retro` ticket. Review open/aging bugs (`>7d`, `Critical`/`Major`) and any `process-escape` Bugs in the Retrospective deliverable.
   * **Mandatory Sprint Quality Gate Records Export (`REQ-PRO-059`, `ATT-6149`)**:
     To maintain independent ASPICE SUP.1 (Quality Assurance) and GP 2.2 (Work Product Evidence) proof in repository configuration management, the Coordinator **MUST** export all Gate 1–5 and Stage 6 review verdicts to version control and verify its presence before sprint merge:
     ```bash
     python3 tools/jira_util.py --as coordinator export-gates
     python3 tools/verify_requirement_governance.py --check-gates
     ```
     This exports all gate decisions, review comments, evaluator roles, actor IDs, and timestamps to `docs/engineering/gates/<sprint>.md`.
   * **Mandatory Sprint Test & Coverage Evidence Export (`REQ-PRO-100`, `ATT-8144`, `ATT-9900`)**:
     To maintain baseline-controlled test results and coverage metrics in repository configuration management (`SUP.8`), the Coordinator **MUST** preserve multi-batch Tier-2 JUnit XMLs (running `export-test-evidence --archive-batch` after Batch 1 before Batch 2 runs, or passing `--merge-results-dir`), export unit test counts, per-TST statuses, and Kover line/branch coverage to version control, and verify its presence before sprint merge:
     ```bash
     # Between Tier-2 Batch 1 and Batch 2 (prevents Batch 2 from overwriting Batch 1 XMLs):
     python3 tools/jira_util.py --as coordinator export-test-evidence --archive-batch
     # After final Tier-2 batch:
     python3 tools/jira_util.py --as coordinator export-test-evidence --no-kover
     python3 tools/verify_requirement_governance.py --check-test-evidence
     ```
     This persists versioned evidence to `docs/engineering/test_evidence/<sprint>.md` and `<sprint>.json`.
   * **Mandatory Sprint QA Process-Compliance Audit (`REQ-PRO-061`, `REQ-PRO-091`, `ATT-6154`, `ATT-7558`, `ATT-9517`, `ATT-10127`)**:
     To maintain independent ASPICE `SUP.1.BP1` process compliance evidence, the dedicated QA auditor role (`--as qa`, strictly rejecting `agent1`, `agent2`, and `coordinator` per `REQ-PRO-091` / `ATT-9517`) **MUST** dynamically sample $\ge \max(2, \lceil 0.10 \times N \rceil)$ merged sprint tickets and execute a QA process-compliance audit before sprint merge, **always passing explicit `--model <ID>` and `--vendor <google|anthropic>`** so `Model: unspecified` / `Vendor: unspecified` is never recorded (`G49-01`):
     ```bash
     python3 tools/jira_util.py --as qa qa-audit --model gemini-4-neon-high --vendor google
     # Or when executed by Anthropic Claude:
     # python3 tools/jira_util.py --as qa qa-audit --model claude-sonnet-5-5-high --vendor anthropic
     python3 tools/verify_requirement_governance.py --check-qa-audits
     ```
     This evaluates the 6-point lifecycle process checklist (tier-aware deliverables, tier-aware gate/Stage 6 sequence, 4-Augen role separation, living doc parity, commit hygiene, PO approval) with controlled provenance (`Account Provisioning`, `Account Isolation`, `Model`, `Vendor`, `Independence Status`) and persists the audit report in `docs/engineering/qa_audits/<sprint>.md`.
   * **Mandatory 'QA Findings & Corrective Actions' Retrospective Section & Multi-Sprint PO Escalation (`REQ-PRO-091.4`, `ATT-8153`)**:
     The Retrospective document (`docs/engineering/retros/Sprint_Review_and_Retro_<KEY>.md`) MUST contain a dedicated `## QA Findings & Corrective Actions` section reviewing:
     1. Audit verdict and findings from `docs/engineering/qa_audits/<sprint>.md`.
     2. Status of all dedicated corrective action tickets created by `qa-audit` under Epic ATT-8138/ATT-232.
     3. **Multi-Sprint PO Escalation Protocol (`REQ-PRO-091.4`, SUP.1 BP6)**: When an open QA corrective action ticket remains unresolved for more than 2 sprints (> 2 sprints) or the same non-conformance category recurs in consecutive sprints, the Retrospective deliverable MUST explicitly include a prominent `⚠️ PO Escalation: Persistent QA Non-Conformance` alert with the ticket links, root-cause summary, and escalation rationale.
   * **Quality Gate Verdict Spot-Check Auditing (`REQ-PRO-092.6`, `ATT-7559`)**:
     To prevent gate discrimination blind spots and verify that gate subtask verdicts authentically reflect technical quality, the QA Auditor / Coordinator **MUST** spot-check a sample of completed gate subtasks (Gates 1–5), verify that written review verdicts correlate with codebase evidence, and document any discrepancy observations or false-pass rates in the Retrospective deliverable.
   * **Mandatory Independent QA & Cross-Vendor Review Recording (`REQ-PRO-062`, `REQ-PRO-142.3`, `ATT-6155`, `ATT-8030`, `ATT-8142`, `ATT-9516`)**:
     To maintain demonstrable QA independence from the authoring agent vendor under ASPICE SUP.1 (Quality Assurance), per-Schicht Layer-4 human sprint review is formally **superseded** by the weekly PO decision session recorded in `Wochen Review & Retro` (`tools/po_weekly_session.py`, `ATT-9545`), while Layer 5 cross-vendor reviews and any historical/deferred Layer-4 records remain tracked under `docs/engineering/reviews/`. All review records mandate `--verdict` and explicit `--findings` (defaulting to PASS or ungrounded success strings is strictly prohibited). If a weekly PO session did not take place or an interactive Ceremony 2 review was skipped, record `NOT_PERFORMED` (`po_weekly_session.py record-session --not-performed` / `ensure-truthfulness`) or `--verdict "NOT PERFORMED"` / `"SKIPPED"` truthfully with explicit rationale; `verify_requirement_governance.py --check-reviews` and `po_weekly_session.py check-deviations` prominently surface all `NOT PERFORMED` / `SKIPPED` entries as **open deviations**:
     ```bash
     python3 tools/jira_util.py --as coordinator record-review --reviewer "Human" --scope "Ceremony 2 Sprint Review" --verdict "PASS" --findings "<Detailed review findings and acceptance notes>"
     # When skipped:
     python3 tools/jira_util.py --as coordinator record-review --reviewer "Human" --scope "Ceremony 2 Sprint Review" --verdict "SKIPPED" --findings "<PO directive / skip rationale>"
     python3 tools/verify_requirement_governance.py --check-reviews
     python3 tools/po_weekly_session.py check-deviations
     ```
     This serializes traceable reviewer metadata (Human process owner or external AI vendor, date, reviewed targets, scope, and findings/verdict) to `docs/engineering/reviews/<sprint>.md`.
   * **Dual-Ticket Weekly Retrospective Roll-Up, Weekly PO Decision Session & Weekly Review Backlog Placement (`ensure-weekly-retro`, `post-weekly-rollup`, `ensure-weekly-reviews`, `po_weekly_session.py`, `ATT-8030`, `ATT-8213`, `ATT-8223`, `ATT-9545`)**:
     `sprint-metrics --record --post-to-retro` automatically posts an idempotent compact scorecard + PA 4.2 SPC alert rollup onto the open rolling **`Wochen Review & Retro`** ticket (`ensure-weekly-retro` under Epic `ATT-232`). Immediately after authoring `docs/engineering/retros/Sprint_Review_and_Retro_<KEY>.md` (and BEFORE closing the Schicht or merging into `develop`), the Coordinator **MUST** also execute:
     ```bash
     python3 tools/jira_util.py --as coordinator post-weekly-rollup --retro-file docs/engineering/retros/Sprint_Review_and_Retro_<KEY>.md
     python3 tools/jira_util.py --as coordinator close-retro <KEY>
     python3 tools/jira_util.py --as coordinator ensure-weekly-reviews
     ```
     At the weekly PO session boundary (`ATT-9545`, replacing per-Schicht Layer-4 human reviews), generate the digest (`python3 tools/po_weekly_session.py generate-digest --week <YYYY-KWnn>`) and record the PO's authentic `Human-Approved` baseline (`record-session --baseline-sha <SHA> --minutes <N> --tag --post-jira`); if a week passes without a PO session, record an explicit open deviation `"PO session not performed"` (`record-session --not-performed`) — never a synthetic approval. `post-weekly-rollup` idempotently extracts the Delivered summary, Retrospective Insights / Tooling Proposals (Section 3), and QA Findings & Corrective Actions (Section 4) from the retro markdown and posts them directly onto the rolling `Wochen Review & Retro` ticket so closing per-Schicht `Review & Retro` tickets via `--as coordinator close-retro <KEY>` never drops any finding. `close-retro` rejects non-coordinator roles, product tickets, rolling weekly `Wochen Review & Retro` tickets, and any per-Schicht retro missing scorecard/deliverable/weekly-rollup evidence (`Rule 3.1` / `REQ-PRO-139`). `ensure-weekly-reviews` verifies across all 8 weekly pillars that overdue review/audit/sweep/suite/QA/beta/community tickets exist and routes completed prior-week `Wochen Review & Retro - <YYYY>-KW<prev>` tickets (`ticket_iso_week < current_iso_week`, guarded against still-active Sunday `03_Nacht`) directly into `Bereit für PO Abnahme` `453` assigned to `human` on Monday with the `po_weekly_session.py` runbook (zero second ticket and zero premature weekend routing; `ATT-10163`).
   * **Closed-Loop Process Improvement Trigger (PA 4.2 $\rightarrow$ PA 5.2)**:
     Whenever the scorecard detects an out-of-control condition (`⚠️ PA 4.2 Special Cause Variation` where any metric falls outside $\mu \pm 2\sigma$), the Retrospective document (`docs/engineering/retros/Sprint_Review_and_Retro_<KEY>.md`) **MUST** contain an explicit Root-Cause Analysis (RCA) and concrete process/skill countermeasure prior to sprint merge.
   * **Mandatory Tier 2 Re-Verification When Any Ticket Is Dropped or Reverted During Review (`Rule 77` — `ATT-5762`)**: If any ticket commit is removed (`git reset --hard`) or reverted (`git revert`) from `sprint/<SPRINT_NAME>` during Ceremony 2 (e.g., `ATT-5665`), the pre-review Tier 2 test run is invalidated because the code state at Sprint-End has changed. You **MUST** re-execute the full Tier 2 Sprint Integration Gate (`./gradlew testDebugUnitTest --max-workers=2 && python3 tools/verify_requirement_governance.py`) and `./gradlew installDebug` on the post-drop sprint branch **before** merging into `develop`.
   * Synthesize real-time comments logged during the sprint in the `Review & Retro` ticket into actionable root cause analyses.
   * **Mandatory Per-Sprint Risk Review (ASPICE 4.0 MAN.5 BP6 / REQ-STP-010.2)**: Review and update `docs/management/risk_register.md` (`REQ-STP-010`, Sprint Review Log + risk exposures/mitigation tickets) at Ceremony 2 close (and Ceremony 1 start), bumping its `**Version**` patch while keeping `**Status**: Reviewed` (never self-declaring `Approved`, per `REQ-PRO-120`). If new systemic risks, score adjustments, or mitigations surfaced during the sprint, record them with linked tickets in the Sprint Review Log. If no risk attributes changed, record an explicit entry with the sprint closing date and "No Change / Risks Monitored & Stable". A Ceremony 2 sprint close without an explicit risk register review entry is strictly prohibited.
   * Document insights in `docs/engineering/retros/Sprint_Review_and_Retro_<KEY>.md`, including the Quantitative Sprint Scorecard section (`PA 4.1 & PA 4.2`) and the Planned vs. Completed Story Points velocity metric table alongside ticket counts (`REQ-PRO-029`).
   * **Autonomous Schicht-End Close Write-Allowlist (`REQ-PRO-117`, `Rule 2.7`)**:
     * **Allowed Evidence & Log Paths ONLY (`chore(ceremony2)`)**: `docs/engineering/retros/Sprint_Review_and_Retro_*.md`, `docs/engineering/gates/*`, `docs/engineering/qa_audits/*`, `docs/engineering/reviews/*`, `docs/engineering/test_evidence/*`, `docs/engineering/metrics/process_metrics.jsonl`, `docs/engineering/metrics/method_scorecard.jsonl`, `docs/engineering/metrics/tier_changes.jsonl`, `docs/engineering/metrics/flake_register.jsonl`, `docs/management/risk_register.md` (Sprint Review Log updates per `REQ-STP-010.2`), `docs/management/v5_0_0_roadmap_burnup.png`, and `docs/releases/*/manifest.md` (`REQ-PRO-119.3`).
     * **Protected Paths (`PROHIBITED` Without Interactive PO / Dedicated PO-Approved Ticket)**: `.agents/rules/**`, `.agents/skills/**`, `docs/coding_standards.md`, `docs/design_guidelines.md`, `docs/project_governance.md`, `docs/project_protocol.md`, `docs/engineering/rule_history_archive.md`, and `tools/**`. During autonomous Schicht closes, do **NOT** edit these protected paths directly; instead, record any proposed rule, skill, or standard change as a structured proposal in `docs/engineering/retros/Sprint_Review_and_Retro_<KEY>.md` and the rolling `Wochen Review & Retro` ticket for weekly PO review (or execute only inside an interactive `Interactive-PO:` session or PO-approved ticket).
   * Commit retrospective deliverables to `sprint/<SPRINT_NAME>` (verified via `python3 tools/verify_requirement_governance.py --check-retro-allowlist`).
6. **Sprint Closure, Milestone Tagging & Merge to `develop`**:
   * Once all tickets and the Retrospective are signed off, merge `sprint/<SPRINT_NAME>` into `develop` with `--no-ff`, delete the local sprint branch (to keep the active branch list clean), create an **immutable annotated** `sprint/<SPRINT_NAME>` Git tag (`git tag -a`, never `-f` force overwrite) and generate the baseline content manifest `docs/releases/sprint_<SPRINT_NAME>/manifest.md` via `tools/baseline_manager.py` (`REQ-PRO-119`) so every completed sprint remains directly addressable and reproducible (`git checkout sprint/<SPRINT_NAME>`, `git diff`, `regression-bisect`):
   ```bash
   git checkout develop
   git pull origin develop
   git merge --no-ff sprint/<SPRINT_NAME> -m "Merge branch 'sprint/<SPRINT_NAME>' into develop"
   git branch -d sprint/<SPRINT_NAME>
   python3 tools/baseline_manager.py tag sprint/<SPRINT_NAME> --target HEAD -m "Sprint baseline sprint/<SPRINT_NAME>"
   python3 tools/baseline_manager.py manifest sprint/<SPRINT_NAME> --target sprint/<SPRINT_NAME> --prune-stale-branches
   git add docs/releases/sprint_<SPRINT_NAME>/manifest.md && git commit -m "chore(baseline): record manifest for sprint/<SPRINT_NAME>"
   ./gradlew :app:assembleDebug -PstampGitHash=true -PstampSchichtName=<SPRINT_NAME>
   python3 tools/baseline_manager.py archive-apk --schicht <SPRINT_NAME> --sha "$(git rev-parse --short develop)" --install-if-attached
   python3 tools/parallel_sprint_lock.py -- ./gradlew --stop
   python3 tools/agent_emulator.py shutdown
   git push origin develop
   git push origin sprint/<SPRINT_NAME>
   # Post-condition verification: ensure no merged sprint branches remain locally and annotated sprint tag exists
   git branch --list 'sprint/*'
   git cat-file -t refs/tags/sprint/<SPRINT_NAME>  # must print 'tag'
   ```
   * Close the per-Schicht `Review & Retro` ceremony ticket via `python3 tools/jira_util.py --as coordinator close-retro <KEY>` (strictly after `sprint-metrics --record --post-to-retro` and `post-weekly-rollup` succeed; product tickets and rolling `Wochen Review & Retro` remain strictly under the `Rule 3.1` Human Decision Gate).
   * Post final integration notice to Jira.
