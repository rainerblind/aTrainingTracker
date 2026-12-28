---
name: jira-workflow
description: Guides role-safe Jira operations, composite stage transitions (submit-stage and gate-verdict), subtask lifecycle management, and human gate governance using tools/jira_util.py.
---

# Skill: jira-workflow

## Overview
This skill provides standardized guidance for interacting with Jira in accordance with the project's Scrum/ASPICE workflow rules and multi-account CLI tooling (`tools/jira_util.py`).

## Roles & Persistent `neon` / `flash` Ping-Pong Subagents (Core Rule 7)
* **`agent1` (Implementer)**: Role used during a stage's Doing turn for authoring deliverables, submitting stages (`--as agent1 submit-stage`), and moving tickets between work states.
* **`agent2` (Auditor)**: Independent role used during a stage's Gate 1–5 Review turn (`--as agent2 gate-verdict`). Hardwired in `gate-verdict` to prevent impersonation.
* **Epic-Scoped Persistent Ping-Pong Pattern (`Rules 61, 62 & 63`, `Core Rule 7.2`)**: Run **3 parallel lanes** across disjoint Parent Epics (at most 1 Process/Governance lane per `Rule 7.2`), maintaining a dedicated pair of persistent `TypeName: "self"` subagents per **Parent Epic** (`epic_agents[epic_key] = (author_id, reviewer_id)`, or per ticket when a ticket has no Parent Epic). Under the 3-tier Google mapping (`Model: "flash"` = Gemini 4 Hydrogen High `MODEL_PLACEHOLDER_M530`; `Model: "pro"` = Gemini Helium xhigh `MODEL_PLACEHOLDER_M562` [routine `tier-b` Stage 6]; strictly `Model: "inherit"` on `gemini-4-neon-high` Coordinator = Gemini 4 Neon High `MODEL_PLACEHOLDER_M532`), Stages 1–5 use **`Model: "flash"`** (`M530`) for `tier-c` and routine `tier-b`, reserving **`Model: "inherit"`** (`M532` — explicitly **NOT** `Model: "pro"`) strictly for `tier-a`, complex, or graphical (`Rule 8.5`) tasks. Reuse their `conversationId`s across Stages 1–5 via `send_message`, maintaining strictly separated authorship where the Gate N reviewer never authors Stage N+1 on that ticket (`REQ-PRO-107.1`, `Rule 7.4`):
  * **Author (`--as agent1`)**: Constructs deliverables across Stages 1–5 (`submit-stage`).
  * **Reviewer (`--as agent2`)**: Conducts independent evidence-backed reviews across Gates 1–5 (`gate-verdict`).
  * Proactively rotate Epic-scoped subagent pairs after every 3 completed tickets (`Rule 62`), and terminate standalone ticket subagents or completed Epic subagent pairs via `manage_subagents`.
* **`coordinator` (Orchestrator)**: Backlog grooming, subtask creation, sprint queries. Cannot close tickets or override auditor verdicts.
* **`human` (User / Gatekeeper)**: Holds exclusive authority for approving release gates and transitioning parent tickets to `Erledigt`.

## Composite Stage-Transition Commands (Preferred — 1 CLI Call per Stage/Gate)
> **Shell Safety Mandate (`ATT-9519`)**: Always pass review/stage/comment bodies via **`@file`** or single-quoted stdin heredoc (**`- <<'EOF'`**) — NEVER double-quoted inline strings containing backticks, which bash executes as command substitution. `jira_util.py` rejects empty, flag-only, or backtick-corrupted bodies.
```bash
# 1. Submit a stage deliverable as agent1 (1|analysis, 2|test-spec, 3|impl-plan, 4|impl, 5|test):
#    Atomically ensures parent stage, creates or updates the canonical stage subtask, and moves it to In Überprüfung:
python3 tools/jira_util.py --as agent1 submit-stage <PARENT_KEY> <STAGE> @<DELIVERABLE_FILE>
#    Or via single-quoted stdin heredoc:
python3 tools/jira_util.py --as agent1 submit-stage <PARENT_KEY> <STAGE> - <<'EOF'
<DELIVERABLE_TEXT>
EOF

# 2. Record an independent Gate 1-5 audit verdict as agent2 (PASS or REVISION):
#    Executed directly by the reviewing persistent subagent (subagent_flash or subagent_neon).
#    Atomically assigns subtask to agent2, posts role-attributed audit comment, and either:
#    - PASS: moves subtask via 'freigabe' to Erledigt, advances parent ticket to next stage (Stage 5 -> Final Review (Agent)), and injects next stage SKILL.md!
#    - REVISION: moves subtask back to In Bearbeitung and reassigns to agent1.
python3 tools/jira_util.py --as agent2 gate-verdict <SUBTASK_KEY> PASS @<AUDIT_REPORT_FILE>
python3 tools/jira_util.py --as agent2 gate-verdict <SUBTASK_KEY> REVISION - <<'EOF'
<AUDIT_REPORT>
EOF

# 3. Record Stage 6 ('Final Review (Agent)') Cold Review verdict as agent2 (PASS or BOUNCE) with --plan-model provenance:
#    Executed by an independent Cold reviewer on the parent ticket in Final Review (Agent):
#    - PASS: posts [FINAL REVIEW (AGENT) — PASS], transitions parent to Final Review (Human), assigns to human.
#    - BOUNCE: posts [FINAL REVIEW (AGENT) — BOUNCE X/5] (up to 5 bounces), transitions parent back to implementation|analysis|zu erledigen, assigns to agent1 (escalates to Final Review (Human) after 5 bounces).
python3 tools/jira_util.py --as agent2 final-review-verdict <PARENT_KEY> PASS @<EXECUTIVE_SUMMARY_FILE>
python3 tools/jira_util.py --as agent2 final-review-verdict <PARENT_KEY> BOUNCE - --bounce-target=implementation <<'EOF'
<DEFECT_REPORT>
EOF
```

## Other Common CLI Commands
```bash
# Show parent issue details, comments, attachments, and subtasks
python3 tools/jira_util.py show <KEY>

# Check issue status
python3 tools/jira_util.py status <KEY>

# Search issues with JQL (always include ORDER BY rank ASC for sprint/backlog queries)
python3 tools/jira_util.py search "project = ATT AND sprint = <SPRINT_ID> ORDER BY rank ASC"

# Ensure the active sprint has a 'Review & Retro' ticket (creates or normalizes bare automation titles)
python3 tools/jira_util.py ensure-retro

# Close a verified per-Schicht 'Review & Retro' ticket post-rollup (coordinator only; rejects product/weekly tickets)
python3 tools/jira_util.py --as coordinator close-retro <RETRO_KEY>

# Create a parent / follow-up / Beifang issue (automatically ranked at the top of the backlog!)
# TYPE can be "Bug" (10006), "Feature" (10007), or "Verbesserung" / "Improvement" (10008)
# Rule 5.2 Guardrail (ATT-9964): For new Feature/Verbesserung tickets outside a PO Ticket Review / Sprint Review session,
# act as a Requirements Expert and ask 3-5 targeted clarifying questions (scope boundaries, non-goals, edge cases,
# UI/sensor touchpoints, Given-When-Then ACs) BEFORE calling create-issue — bypass ONLY on explicit PO "just file it as-is".
# Sprint-Review / PO Ticket Review Lean-Capture Exemption (Rule 3.1): review follow-ups (--follow-up-of) & Beifang (--beifang-of) remain lean.
# --follow-up-of=KEY creates a 'Follow-up' (10038, fallback Relates) link + 'po-review-followup' label + back-reference comment
# --beifang-of=KEY creates a 'Beifang' (10039) link + 'review-beifang' label (mutually exclusive with --follow-up-of; never triggers auto-revert)
python3 tools/jira_util.py create-issue "<SUMMARY>" "<DESC_OR_@FILE>" [Feature|Bug|Verbesserung] [EPIC_KEY] [--follow-up-of=KEY | --beifang-of=KEY]

# Create a native Jira issue link where FROM_KEY <type.outward> TO_KEY (e.g. Follow-up, Beifang, Relates, Blocks)
python3 tools/jira_util.py link-issue <FROM_KEY> <TO_KEY> [Follow-up|Beifang|Relates|Blocks]

# Upload / attach a screenshot or log file to an issue
python3 tools/jira_util.py upload <KEY> <FILE_PATH>

# Rank an existing issue at the very top of the backlog
python3 tools/jira_util.py rank-top <KEY>

# Set or clear Fix Version (Lösungsversion) on a finished parent ticket (NEVER on subtasks or unfinished tickets)
python3 tools/jira_util.py --as coordinator set-fixversion <PARENT_KEY> <VERSION> --comment "<PO review comment & verdict>"
python3 tools/jira_util.py clear-fixversion <KEY>

# Post a role-attributed comment or update description
python3 tools/jira_util.py comment <KEY> "<COMMENT_TEXT_OR_@FILE>"
python3 tools/jira_util.py update-desc <KEY> "<CONTENT_OR_@FILE>"

# Transition parent ticket states (NEVER move parent tickets to Erledigt!)
# Note: Moving a parent ticket into a lifecycle stage automatically injects that stage's SKILL.md into stdout,
# and automatically steps forward along PARENT_STAGE_ORDER (capped at Final Review (Agent)) for tier-b/tier-c live board visibility (Rule 2.4)!
python3 tools/jira_util.py move <PARENT_KEY> "analysis"             # tier-a / tier-b start
python3 tools/jira_util.py --as agent1 move <PARENT_KEY> "implementation"  # tier-c start, or tier-b when coding starts
python3 tools/jira_util.py --as agent1 move <PARENT_KEY> "test"            # tier-b / tier-c when verification starts
python3 tools/jira_util.py move <PARENT_KEY> "final review"         # Assigns to human for final review (only from Final Review (Agent))

# Check Gate 3 prerequisite before modifying production code
python3 tools/jira_util.py check-gate <IMPL_PLAN_SUBTASK_KEY>

# List all project Epics with Done/Open child ticket counts (Canonical Epic Taxonomy)
python3 tools/jira_util.py list-epics

# Route a non-field-test ticket requiring PO action to Bereit für PO Abnahme (453) (Rule 3.1)
python3 tools/jira_util.py --as coordinator route-po-action <KEY>

# Defer an outdoor/hardware field-test ticket to Bereit für PO Systemtest (454) (Rule 7.6)
python3 tools/jira_util.py --as coordinator defer-systemtest <KEY>

# Close a completed Milestone Epic with triple guardrail enforcement (coordinator/human only, requires 0 open children)
python3 tools/jira_util.py --as coordinator close-epic <EPIC_KEY>

# Recalculate living documentation master index tables (or use verify_requirement_governance.py --sync-indexes)
python3 tools/jira_util.py recalc-docs

# Run commands under the sprint mutual exclusion lock (REQ-PRO-041.2)
python3 tools/parallel_sprint_lock.py <command>
```

## Critical Governance Invariants
1. **Subtask Direct Completion & Automatic Context Injection**: Subtasks in `In Überprüfung` that pass Gate audit transition directly to `Erledigt` via `gate-verdict <SUBTASK_KEY> PASS` (or `move <SUBTASK_KEY> freigabe`), which synchronously advances the parent ticket one column forward and prints the next stage's `SKILL.md` to `stdout`.
2. **Parent Final Review Gate & `Erledigt` Prohibition**: Parent tickets mandate a `Final Review (Human)` state after Stage 5 (`Test`). AI agents are strictly forbidden from transitioning parent tickets (`Feature`, `Bug`, `Verbesserung`, or rolling weekly `Wochen Review & Retro`) to `Erledigt` (the sole narrow retro exemption is `--as coordinator close-retro <RETRO_KEY>` strictly for dedicated per-Schicht `Review & Retro` ceremony tickets after verified metrics + `post-weekly-rollup` completion).
3. **Prohibition on Agent Sprint Manipulation (Except `ensure-retro`)**: Agents must NEVER move backlog feature/bug tickets into active sprints autonomously.
4. **Separation of Ticket Creation vs. Implementation & Default Socratic Elicitation (`Rule 5.1`, `Rule 5.2`, `ATT-9964`)**: Before calling `create-issue` for any new `Feature` (`10007`) or `Verbesserung` (`10008`) ticket outside an interactive PO Ticket Review / Sprint Review session, ask **3–5 targeted clarifying questions** (covering scope boundaries, non-goals, edge cases, UI/sensor touchpoints, and Given-When-Then acceptance criteria) unless the PO explicitly says *"just file it as-is"*; during PO Ticket Review sessions (`Rule 3.1`), lean capture of review follow-ups (`--follow-up-of`) and *Beifang* (`--beifang-of`) remains exempt. Creating a ticket (`create-issue`) is strictly an ideation/logging step — report the new issue key and STOP immediately.
5. **Fix Version Hygiene**: Sub-tasks must NEVER receive a `Lösungsversion` (`fixVersions`). Parent tickets receive `Lösungsversion` only upon completion/acceptance during Sprint Review or release.
6. **Unattended Autonomous In-Sprint Escalation**: When a decision requires human input mid-sprint, assign the blocked sub-task to `human`, post the question as a comment, and immediately continue with the next sprint ticket.
7. **Triple Guardrail on Epic Closure (`REQ-PRO-040`)**: Milestone Epics can be closed via `close-epic <KEY>` only under `--as coordinator` or `human`, only if the issue type is `Epic`, and only if exactly 0 open child tickets remain. Standard parent tickets (`Feature`, `Bug`, `Verbesserung`) remain 100% blocked from `Erledigt` transition by AI agents.
8. **Parallel Sprint Execution Across Disjoint Epics (`REQ-PRO-041`)**: Execute **3 parallel lanes** across disjoint Parent Epics using `Workspace: "share"` worktrees (`Rule 7.2`, `Rule 9.1`). All heavy Gradle test runs and Stage 6 post-PASS squash-merges + index recalculations serialize under POSIX `flock` on `/tmp/att_build_merge.lock` (`python3 tools/parallel_sprint_lock.py <cmd>`).
9. **Release-Cut Fence (`pack-barrier` Label — `ATT-10901`, `REQ-PRO-097.8`)**: Labeling a ticket `pack-barrier` in `Vom PO Freigegeben` (`447`) enforces a clean release-cut boundary in `pack-sprint`: `pack-sprint` halts before pulling the barrier or any lower-ranked ticket until zero eligible tickets remain above it in `447` AND the target sprint has zero non-ceremony tickets in any status (ensuring `develop` flush at `Schichtwechsel`), then pulls ONLY the `pack-barrier` ticket and locks lower-ranked pulls until it completes (`Final Review (Human)` / `Erledigt`) or leaves the sprint (e.g. via `route-po-action`).

## Deployment Modes: Jira Cloud vs. Jira Data Center (REQ-PRO-039)
The tooling supports both **Jira Cloud** (default) and enterprise on-premise **Jira Data Center** / **Jira Server**:
* **Configuration**: Set `deployment_type: "datacenter"` in `hoechstmass_config.json` or `JIRA_DEPLOYMENT=datacenter` in `.env.jira`.
* **Authentication**: In Data Center mode, configure Personal Access Tokens (PAT) via `Authorization: Bearer <PAT>` using `JIRA_API_TOKEN` / `JIRA_TOKEN` without username, or Basic auth when `JIRA_USER` is configured.
* **Corporate CA Bundles**: Support custom corporate CA certificates via `JIRA_CA_BUNDLE=/path/to/ca.crt` and toggle verification via `JIRA_SSL_VERIFY=true|false`.
* **Assignee Dispatch**: Data Center assignment emits `{"name": "<username>"}` (via `JIRA_<ROLE>_NAME` or username) instead of `{"accountId": "..."}`.
* **Epic Link Custom Field**: In Data Center mode, top-level issues link to Epics via custom field (default `customfield_10014`, configurable via `JIRA_EPIC_LINK_FIELD`), while sub-tasks strictly retain `fields.parent`.
* **JQL Search Routing**: Automatically queries `/rest/api/2/search` in Data Center mode vs `/rest/api/3/search/jql` in Cloud mode.

## Canonical "Put on the Agenda of the Next PO Session" Procedure (`ATT-10812`, `Rule 3.1.3`)
Whenever the PO asks to *"put X on the agenda of the next PO session"*, *"add to PO agenda"*, or *"discuss in the weekly PO session"*:
1. Ensure the current week's rolling `Wochen Review & Retro - <YYYY>-KW<ww>` ticket exists:
   ```bash
   python3 tools/jira_util.py --as coordinator ensure-weekly-retro
   ```
2. Post a structured comment beginning with the canonical **`[PO-AGENDA]`** marker (via single-quoted heredoc or `@file` per `ATT-9519`):
   ```bash
   python3 tools/jira_util.py --as coordinator comment <WEEKLY_RETRO_KEY> - <<'EOF'
   [PO-AGENDA] <Concise Agenda Title>
   - Context: <origin ticket / observation>
   - Decision / Action Requested: <concrete options or fix>
   EOF
   ```
3. `python3 tools/po_weekly_session.py generate-digest --week <YYYY>-KW<ww> --with-jira` automatically extracts all `[PO-AGENDA]` items into **Section `0. PO Agenda Items`** of `docs/engineering/reviews/po_digest_<WEEK>.md` so nothing is buried under 21 Schicht rollups.
4. **Stop-After-Logging Invariant (`Rule 1.4` / `Rule 5.1`)**: Report `<WEEKLY_RETRO_KEY>` and STOP immediately — logging a PO agenda item must never trigger implementation.
