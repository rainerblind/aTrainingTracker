---
name: schicht-orchestrator
description: Lightweight Master Orchestrator for continuous 3-Schicht autonomous delivery. Runs on Gemini Helium (Medium) and spawns a fresh top-level conversation on Gemini 4 Neon (High) via agentapi for each Schicht (01_Früh, 02_Spät, 03_Nacht), enforcing deterministic sequential Schichtwechsel handoffs with zero race conditions and zero cross-Schicht context drift.
---

# Skill: schicht-orchestrator

## Overview
This skill defines the **Two-Tier Master $\leftrightarrow$ Per-`Schicht` Coordinator** architecture (`aspice_governance.md` `Rule 2.1`, `Rule 2.2`, `Rule 7.2`):
* **Tier 0 — Master Orchestrator (this agent)**: One long-lived, ultra-lightweight top-level conversation running on **Gemini Helium (Medium)**. It holds **zero** ticket, diff, or code context. Its sole responsibility is enforcing the `05:00` / `15:00` / `22:00` local-time `Schichtwechsel` state machine (`IDLE` $\rightarrow$ `RUNNING` $\rightarrow$ `CLOSING` $\rightarrow$ `RUNNING`) and verifying clean handoffs across `develop` and Jira.
* **Tier 1 — Per-`Schicht` Coordinator (fresh top-level conversation per `Schicht`)**: Spawned by the Master via `agentapi new-conversation --model=gemini-4-neon-high` (`nestingDepth: 0`, visible as its own conversation in the sidebar titled `Schicht YYYY-MM-DD_0x_Schichtname`). Each `Schicht` Coordinator owns **strictly one `Schicht`** — executing Ceremony 1, 3-lane Phase 2 execution (`Model: "flash"` = Gemini 4 Hydrogen High `MODEL_PLACEHOLDER_M530` for `tier-c` & routine `tier-b` Stages 1–5; `Model: "pro"` = Gemini Helium xhigh `MODEL_PLACEHOLDER_M562` for routine `tier-b` Stage 6; strictly `Model: "inherit"` = Gemini 4 Neon High `MODEL_PLACEHOLDER_M532` for `tier-a`, complex, graphical `Rule 8.5` tasks, and Bounce 2–5 escalations; Anthropic Claude `M405`/`M402` for `tier-a` Stage 6), and Ceremony 2 closeout into `develop`, then notifying the Master and stopping cleanly.

### Why `gemini-4-neon-high` on Spawned `Schicht` Coordinators?
1. `invoke_subagent` only accepts generic tiers (`inherit`, `flash_lite`, `flash`, `pro`), which resolve on a `gemini-4-neon-high` Coordinator to:
   * `Model: "flash"` $\rightarrow$ **Gemini 4 Hydrogen High** (`MODEL_PLACEHOLDER_M530`)
   * `Model: "pro"` $\rightarrow$ **Gemini Helium xhigh** (`MODEL_PLACEHOLDER_M562`)
   * `Model: "inherit"` $\rightarrow$ **Gemini 4 Neon High** (`MODEL_PLACEHOLDER_M532`)
2. Pinning each `Schicht` Coordinator to `--model=gemini-4-neon-high` keeps all three Google subagent tiers simultaneously reachable (`Rule 7.1`, `Rule 7.2`): `tier-a`, complex (concurrency/DB/BLE/ANT+/DSP), graphical (`Rule 8.5`), and Bounce 2–5 escalations execute strictly on `Model: "inherit"` (**Neon High**, explicitly NOT `Model: "pro"`), routine `tier-b` Stage 6 upgrades to `Model: "pro"` (**Helium xhigh**), and `tier-c` / routine `tier-b` Stages 1–5 run on `Model: "flash"` (**Hydrogen High**).
3. Because each `Schicht` runs in a brand-new `nestingDepth: 0` conversation, its 3-lane Author/Reviewer pairs and Stage 6 Cold Reviewers stay at a flat `nestingDepth: 1` (no nested 2-level subagents) and every `Schicht` begins with a 100% fresh context window.

---

## Schicht Windows & Naming Convention (`Rule 2.2`)
Local time (`Europe/Berlin` / host local timezone):
* **`01_Früh`**: `05:00 – 15:00` (10h) $\rightarrow$ `YYYY-MM-DD_01_Früh`
* **`02_Spät`**: `15:00 – 22:00` (7h) $\rightarrow$ `YYYY-MM-DD_02_Spät`
* **`03_Nacht`**: `22:00 – 05:00` (7h) $\rightarrow$ `YYYY-MM-DD_03_Nacht` (uses the date of the `22:00` start)

---

## Master Orchestrator Startup & State Tracking

When the human Product Owner launches the Master Orchestrator conversation (on **Gemini Helium (Medium)**):

1. **Read Governance & Identify Master ID**:
   * Read `.agents/rules/aspice_governance.md` (`Rule 1.1`).
   * Note this conversation's `CONVERSATION_ID` (from `<user_information>`).
   * Persist minimal runtime state in `<Artifact Directory Path>/scratch/schicht_master_state.json`:
     ```json
     {
       "master_conversation_id": "<MASTER_ID>",
       "state": "IDLE | RUNNING | CLOSING",
       "active_schicht_name": "2026-11-22_01_Früh",
       "active_sprint_id": 470,
       "active_conversation_id": "<SCHICHT_CONV_ID>",
       "started_at": "2026-11-22T05:00:05+01:00"
     }
     ```
2. **Schedule the 3 Daily `Schichtwechsel` Triggers**:
   * Register **one** recurring cron job via `schedule`:
     ```text
     schedule(
       CronExpression="0 5,15,22 * * *",
       ExactTiming=true,
       Prompt="SCHICHTWECHSEL_TICK: Check current local time, trigger closeout of the active Schicht (if any), wait for SCHICHT_CLOSED, and spawn the next Schicht Coordinator if work exists."
     )
     ```
3. **Initial Reconciliation (Never Spawn Duplicate Overlapping `Schichten`)**:
   * Inspect git (`git branch --list 'sprint/*'`) and Jira active sprints (`python3 tools/jira_util.py list-sprints` or `search`).
   * If an existing `sprint/<NAME>` is already active and being run by an existing conversation, record/adopt it or wait for the next `Schichtwechsel` — **NEVER** spawn a second `Schicht` Coordinator while an unmerged `sprint/*` branch is active.
   * If `develop` is clean, no `sprint/*` branch is active, and the current window has eligible work (active carryover WIP or `Vom PO Freigegeben` ID `447` non-`human-execution` tickets), immediately run **Phase C (Spawn Next `Schicht`)**.

---

## Deterministic Sequential `Schichtwechsel` State Machine

### Phase A — Closeout Trigger (`05:00` / `15:00` / `22:00`)
When `SCHICHTWECHSEL_TICK` fires and `state == "RUNNING"`:
1. Transition state to `CLOSING` in `schicht_master_state.json`.
2. Send a structured closeout command to the active `Schicht` Coordinator via `agentapi send-message`:
   ```bash
   agentapi send-message <SCHICHT_CONV_ID> \
     "CLOSE_SCHICHT schicht=<CLOSING_SCHICHT> master_id=<MASTER_ID> reason=schichtwechsel. Freeze merges onto sprint/<CLOSING_SCHICHT>, snapshot dirty tracked/untracked WIP on active feature/<KEY> worktrees (wip(<KEY>): pre-Schichtwechsel snapshot) BEFORE calling manage_subagents(Action='kill_all'), immediately AFTER kill_all and BEFORE Tier-2 Gate run python3 tools/parallel_sprint_lock.py --cleanup-orphaned-gradle and python3 device_testing/agent_emulator.py shutdown, execute Lightweight Per-Schicht Handoff (ATT-10664: resolve Two-Mode Gate via baseline_manager.py check-tier2-mode: Fast Merge-Safety Gate on 01_Früh/03_Nacht omitting :app:lintDebug/heavy batches/export-test-evidence, OR Daily Tier-2 Gate at 02_Spät/skipped-02_Spät >24h rollover with cumulative diff + :app:lintDebug -PskipTestSourceLint=true; merge sprint/<CLOSING_SCHICHT> --no-ff to develop & delete local sprint branch; run baseline_manager.py record-tier2-pass --schicht <CLOSING_SCHICHT> --mode <daily|merge-safety> --sha develop; assemble -PstampGitHash=true -PstampSchichtName=<CLOSING_SCHICHT> (:app:assemblePlayDebug) + archive-apk --sha develop --install-if-attached; flush memory via parallel_sprint_lock.py -- ./gradlew --stop and device_testing/agent_emulator.py shutdown; close Jira sprint, archive Final Review (Human) to 453, and post concise <= 15-line handoff comment via jira_util.py --as coordinator post-schicht-handoff onto rolling Wochen Review & Retro — zero per-Schicht Review & Retro tickets, zero Sprint_Review_and_Retro_*.md, zero risk_register.md edits, zero sprint_*/manifest.md, zero sprint/* tags; run weekly formal ceremony + weekly/YYYY-KWww SUP.8 baseline once per ISO week), then send SCHICHT_CLOSED back to <MASTER_ID> and STOP. Do NOT start the next Schicht."
   ```
3. Set a single 45-minute closeout watchdog timer:
   ```text
   schedule(
     DurationSeconds=2700,
     TimerCondition="<SCHICHT_CONV_ID>",
     Prompt="CLOSEOUT_WATCHDOG: Schicht <CLOSING_SCHICHT> (<SCHICHT_CONV_ID>) did not report SCHICHT_CLOSED within 45 min. Inspect git/Jira state and recover or escalate."
   )
   ```
4. End the turn (zero further tool calls) and wait reactively for `SCHICHT_CLOSED`.

### Phase B — Closing `Schicht` Coordinator Obligations
*(Executed inside the closing `Schicht` conversation upon receiving `CLOSE_SCHICHT`)*:
1. **Freeze Merges, Snapshot Worktree WIP & Clean Up Subagents (`ATT-9967`)**: Immediately stop dispatching new tickets and freeze merges onto `sprint/<CLOSING_SCHICHT>`. **BEFORE** calling `manage_subagents(Action="kill_all")` (which deletes shared worktrees), snapshot any dirty tracked or untracked changes on active `feature/<KEY>` worktrees onto their `feature/<KEY>` branches (`wip(<KEY>): pre-Schichtwechsel snapshot`):
   ```bash
   git worktree list --porcelain | awk '/^worktree /{wt=$2} /^branch refs\/heads\/feature\//{sub("refs/heads/feature/","",$2); print wt, $2}' | while read -r wt key; do
     if [ -n "$(git -C "$wt" status --porcelain)" ]; then
       git -C "$wt" add -A && git -C "$wt" commit -m "wip($key): pre-Schichtwechsel snapshot"
     fi
   done
   ```
   Only after all dirty `feature/<KEY>` worktrees are snapshotted, call `manage_subagents(Action="kill_all")` so no background lane or Stage 6 subagent can touch git, hold `/tmp/att_build_merge.lock`, or leave orphaned worktrees behind.
2. **Pre-Ceremony-2 Orphaned Gradle & Emulator Cleanup (`ATT-10390` / `REQ-PRO-156`)**: Immediately **after** `manage_subagents(Action="kill_all")` and **before** running the Lean Tier-2 Gate (`:app:lintDebug`, `:app:assembleDebug`, unit tests):
   ```bash
   python3 tools/parallel_sprint_lock.py --cleanup-orphaned-gradle
   python3 device_testing/agent_emulator.py shutdown
   ```
   This reaps any orphaned repo-scoped Gradle wrapper/worker processes, runs `./gradlew --stop` under `/tmp/att_build_merge.lock` so duplicate daemons are flushed, and shuts down any idle `emulator-*` instance under `/tmp/att_emulator.lock` (no-op if none running; never touches physical devices) before heavy lint/compile begins.
3. **Execute Lightweight Per-`Schicht` Handoff (`sprint-planner/SKILL.md`, `Rule 2.2`, `ATT-10664`, `REQ-PRO-177`)**:
   * Resolve the Two-Mode Tier-2 Gate (`python3 tools/baseline_manager.py check-tier2-mode <CLOSING_SCHICHT> --target HEAD --develop develop --json`, `Rule 7.5`, `ATT-10424`): on `01_Früh`/`03_Nacht` within `24h` of Daily Tier-2 run the **Fast Merge-Safety Gate** (`:app:assembleDebug :app:compileDebugAndroidTestKotlin :app:checkDebugDuplicateClasses --max-workers=1` if `app/` changed, conditional `TranslationParityTest`/`tools/test_*.py`, `check_static_analysis_baselines.py --require-pmd --base-ref develop`, `verify_requirement_governance.py`, safety/secrets/skills/gitlink checks; skip `:app:lintDebug`, heavy Android test batches, and `export-test-evidence`); on `02_Spät` (or skipped-`02_Spät` `> 24h` rollover with cumulative `app/` changes) run the **Daily Tier-2 Gate** over the cumulative diff since latest Daily Tier-2 baseline (`:app:assembleDebug :app:lintDebug -PskipTestSourceLint=true :app:compileDebugAndroidTestKotlin :app:checkDebugDuplicateClasses :app:testDebugUnitTest --rerun --tests <DayTouchedSuites> --tests "com.atrainingtracker.trainingtracker.build.*" --tests "com.atrainingtracker.trainingtracker.integration.*" --tests "com.atrainingtracker.trainingtracker.localization.*" --max-workers=1` when cumulative `app/` changed, plus `daily_extra_android_suites` (`OfflineTelemetryCorpusSlowReplayTest`) in a separate isolated `--cmd-timeout 2400` (`>= 2400s`) Gradle invocation whenever `run_slow_corpus_replay=true` (`ATT-11087`, `ATT-10797`, `REQ-PRO-193.2`); skip `:app:lintDebug` when zero cumulative `app/` changed; run `check_static_analysis_baselines.py --require-pmd --base-ref <cumulative_base_ref>`, `verify_requirement_governance.py`, full `tools/test_*.py`, and safety linters). Block `02_Spät` merge if `02_Spät` introduced a failure; for verified pre-existing `develop` escapes, file/deduplicate `file-process-escape` (`Rule 2.7` compliant) without stalling rollover.
   * Merge `sprint/<CLOSING_SCHICHT>` `--no-ff` into `develop`, delete local `sprint/<CLOSING_SCHICHT>`, prune merged `feature/ATT-*`/`review/ATT-*` (`parallel_sprint_lock.py --cleanup-merged-branches --base-ref develop`), and record Tier-2 completion into host-local `~/.cache/att_schicht_apks/tier2_state.json` via `python3 tools/baseline_manager.py record-tier2-pass --schicht <CLOSING_SCHICHT> --mode <daily|merge-safety> --sha "$(git rev-parse develop)"` (**do NOT** create per-`Schicht` Jira `Review & Retro` tickets, `Sprint_Review_and_Retro_*.md`, `chore(ceremony1/2/baseline)` commits, `risk_register.md` edits, `docs/releases/sprint_*/manifest.md`, or `sprint/*` tags — those consolidated formal ceremonies execute **1×/week** in `Wochen Review & Retro` + per-release via `weekly/YYYY-KWww` SUP.8 tag+manifest and `--as qa qa-audit --weekly <YYYY-KWww> --model <ID> --vendor <google|anthropic>`).
   * On the final `develop` HEAD assemble the Schicht-stamped Abschlussstand `playDebug` APK (`./gradlew :app:assemblePlayDebug -PstampGitHash=true -PstampSchichtName=<CLOSING_SCHICHT>` -> `app/build/outputs/apk/play/debug/app-play-debug.apk`), archive it under `~/.cache/att_schicht_apks/` (updating `latest.apk`/`latest.json`, max 10 retained) and deploy best-effort onto attached `Pixel 10` via `python3 tools/baseline_manager.py archive-apk --schicht <CLOSING_SCHICHT> --sha "$(git rev-parse --short develop)" --install-if-attached` (skipping cleanly if unplugged), flush co-resident memory (`python3 tools/parallel_sprint_lock.py -- ./gradlew --stop` and `python3 device_testing/agent_emulator.py shutdown`), push `develop`, close the Jira sprint, run `archive-po-acceptance` (moving completed `Final Review (Human)` items to `453`), run `ensure-weekly-reviews`, and post a concise **`<= 15`-line append-only handoff comment** directly onto rolling `Wochen Review & Retro` via `python3 tools/jira_util.py --as coordinator post-schicht-handoff --schicht <CLOSING_SCHICHT> --sha "$(git rev-parse --short develop)" --tier2-mode <mode> --tier2-status PASS --delivered "<CSV>" --sp "<N>" --wip "<CSV>" --apk "<STATUS>" --archived-453 <N> --blockers "<CSV>"`.
4. **Report Completion & Terminate**:
   ```bash
   agentapi send-message <MASTER_ID> \
     "SCHICHT_CLOSED schicht=<CLOSING_SCHICHT> develop_sha=$(git rev-parse --short develop) sprint_closed=true"
   ```
   Cancel any remaining local timers (`manage_task`) and **stop immediately**. A `Schicht` Coordinator **SHALL NEVER** branch or start the next `Schicht`.

### Phase C — Post-Close Verification & Next-`Schicht` Spawn (Master Orchestrator)
When the Master receives `SCHICHT_CLOSED` (or starts from `IDLE` at `Schichtwechsel`):
1. **Verify Clean Boundary Post-Conditions**:
   * Confirm `git branch --list 'sprint/*'` has no unmerged `sprint/<CLOSING_SCHICHT>` branch remaining and `git rev-parse --short develop` matches the reported SHA (with clean working tree on `develop`).
   * If post-conditions fail (e.g., `sprint/<CLOSING_SCHICHT>` still exists unmerged), do **NOT** spawn the next `Schicht`; send a corrective message back to `<SCHICHT_CONV_ID>` or escalate to the human PO.
2. **Best-Effort Auto-Archive Older Closed `Schicht` & Stage 6 Review Chats (`ATT-10062`, `ATT-10241`)**:
   * Right after `SCHICHT_CLOSED` confirmation, run:
     ```bash
     python3 tools/archive_schicht_chats.py --keep-schichten 3
     ```
   * Uses `ConversationService/UpdateConversation` (`"annotations": {"archived": true}`) to keep the **3 most recent `Schicht` conversations** visible while archiving older idle `Schicht` chats and older idle Stage 6 Cold Review chats (`DeleteConversation` is never called by default; `ANTIGRAVITY_CONVERSATION_ID`, non-idle, pinned, starred, and unmatched interactive PO chats are never archived).
   * Periodic opt-in pruning (`ATT-10241` / `REQ-PRO-150.4`): when explicitly enabled (e.g. weekly or manual maintenance via `--prune-archived-older-than-days 14`, supporting `--dry-run`), `DeleteConversation` runs strictly on already-archived, `RUN_STATE_IDLE`, unpinned/unstarred `Schicht`/`Stage 6` conversations older than `N` days (`N >= 1`, never Master or unmatched interactive PO chats).
   * Strictly **best-effort**: if `ANTIGRAVITY_LS_ADDRESS`/`ANTIGRAVITY_CSRF_TOKEN` are unset or `ConversationService` returns an error, log the warning and continue Phase C without blocking the next `Schicht` spawn.
3. **`language_server` RSS+Swap Boundary Guard & Master Rotation Telemetry (`ATT-10241`, `ATT-10350` / `REQ-PRO-150.2`–`.3`)**:
   * Strictly **after** `SCHICHT_CLOSED` (verified `state == "IDLE"` in `schicht_master_state.json` and zero active `sprint/*` branches) and **before** spawning the next `Schicht`, run:
     ```bash
     python3 tools/host_memory_hygiene.py \
       --state-file "<Artifact Directory Path>/scratch/schicht_master_state.json" \
       --master-id "<MASTER_ID>"
     ```
   * **Never self-kill mid-`Schicht`.** Interpret the exit code deterministically:
     * **Exit `0` (`proceed` / `notify_continue`)**:
       * `< 4096 MiB` (`proceed`): RSS/swap and host `MemAvailable` logged cleanly; proceed immediately to Step 4.
       * `>= 4096 MiB` without external host helper (`notify_continue`, `ATT-10350`): `host_memory_hygiene.py` creates or updates a deduplicated top-of-Product-Backlog Jira ticket (`host-memory-hygiene-alert`, Epic `ATT-232`, `human-execution`, `tier-c`, assigned `human`, fail-open on Jira errors) — **NEVER pause in `IDLE` or halt the next `Schicht`**; proceed immediately to Step 4.
       * Master transcript rotation advisory (`> 500` steps or `--weekly-rollover`): `host_memory_hygiene.py` creates or updates a deduplicated top-of-Product-Backlog Jira ticket (`master-transcript-rotation-alert`, Epic `ATT-232`, `human-execution`, `tier-c`, assigned `human`, fail-open) while exiting `0` so Step 4 continues uninterrupted.
       * `origin/develop` sync lag advisory (`> 50` unpushed commits on local `develop`): `host_memory_hygiene.py` prints a warning to `stderr` and creates/updates a deduplicated top-of-Product-Backlog Jira ticket (`origin-develop-lag-alert`, Epic `ATT-232`, `human-execution`, `tier-c`, assigned `human`, fail-open) while exiting `0`.
     * **Exit `10` (`restart_requested`, `>= 4096 MiB` with external host helper installed)**: `~/.cache/att_host_hygiene/restart_requested.json` was written atomically at verified `IDLE`; keep `state = "IDLE"`, end the turn cleanly without spawning the next `Schicht`, and wait for the external helper to restart Antigravity and auto-resume Master.
     * **Exit `1` (`refused_not_idle`)**: active `sprint/*` branch or non-`IDLE`/corrupted state; abort external trigger/spawn and reconcile before proceeding.
4. **Check Eligible Work Queue & Monday `05:00` Weekly Closeout Rollover (No Empty `Schicht` Conversations — `ATT-11007`)**:
   * On weekly rollover (Monday `05:00`, strictly after Sunday `03_Nacht` of `<prev_iso_week>` has closed and merged to `develop` with zero active `sprint/*` branches), run the deterministic weekly closeout & prior-week PO session truthfulness reconciliation (or delegate to the Monday `01_Früh` Coordinator in Ceremony 1):
     ```bash
     PREV_WEEK=$(python3 -c "import datetime as dt; d = dt.date.today() - dt.timedelta(days=7); y, w, _ = d.isocalendar(); print(f'{y}-KW{w:02d}')")
     python3 tools/baseline_manager.py weekly-closeout --week "$PREV_WEEK" --target develop --post-jira
     python3 tools/po_weekly_session.py ensure-truthfulness --week "$PREV_WEEK"
     ```
     This idempotently backfills all closed `<prev_iso_week>` Schichten into `docs/engineering/metrics/process_metrics.jsonl` (anchored on Jira `completeDate`), runs stratified `>= 5%` `qa-audit --weekly "$PREV_WEEK"`, persists & posts `method_scorecard.jsonl`, and creates the immutable `weekly/$PREV_WEEK` `SUP.8` annotated tag + `docs/releases/weekly_$PREV_WEEK/manifest.md` (commit the `Rule 2.7`-allowlisted artifacts as `chore(baseline): weekly closeout for $PREV_WEEK` and push `develop` + `weekly/$PREV_WEEK`).
   * Query active carryover WIP and `Vom PO Freigegeben` (ID `447`, excluding `human-execution` tickets).
   * If **both** active WIP and eligible tickets in `447` are empty: set `state = "IDLE"`, log cleanly, and wait until the next `05:00` / `15:00` / `22:00` tick (or human ping).
5. **Pre-Spawn Neon Model Verification (Anti-Fallback Guard)**:
   * Call `swarm(action="models", all=true)` and confirm `gemini-4-neon-high` is listed and has quota remaining (`> 0%`).
   * If `gemini-4-neon-high` is temporarily unavailable or out of quota, pause/escalate to the PO (or fall back only if explicitly authorized by the PO) rather than silently running on Flash.
6. **Spawn Fresh Top-Level `Schicht` Coordinator**:
   ```bash
   agentapi new-conversation \
     --model=gemini-4-neon-high \
     --title="Schicht <NEW_SCHICHT>" \
     -- "<BOOTSTRAP_PROMPT>"
   ```
   * Parse the returned JSON `response.newConversation.conversationId` as `<NEW_CONV_ID>`.
7. **Post-Spawn Metadata Sanity Check**:
   * Run `agentapi get-conversation-metadata <NEW_CONV_ID>` to confirm:
     * `workspaceUris` contains `file:///home/rainer/AndroidStudioProjects/aTrainingTracker`.
     * `nestingDepth == 0` and `hideFromConversationList == false`.
     * `planModel` did not silently fall back to the Flash placeholder.
   * Persist `state = "RUNNING"`, `active_schicht_name = "<NEW_SCHICHT>"`, `active_conversation_id = "<NEW_CONV_ID>"` in `schicht_master_state.json`, and end the turn cleanly.

---

## Recovery & Edge Cases
* **Early Drain (`SCHICHT_IDLE`)**: If a `Schicht` Coordinator completes all tickets in its sprint and both WIP and `447` are drained before the window ends, it may send `SCHICHT_IDLE schicht=<NAME> reason=queue_empty` to `<MASTER_ID>` and remain idle waiting for mid-sprint human additions (`Rule 2.5`) until `CLOSE_SCHICHT` arrives at the scheduled `Schichtwechsel`.
* **Closeout Watchdog Timeout (`CLOSEOUT_WATCHDOG`)**: If 45 minutes pass after `CLOSE_SCHICHT` without `SCHICHT_CLOSED`:
  1. Check `git branch --list 'sprint/*'`, `git log -n 3 --oneline develop`, and active Jira sprints to see whether Ceremony 2 actually finished and only the callback message was lost.
  2. If already merged and closed cleanly, proceed to **Phase C**.
  3. If still open/stalled, send one `CLOSE_SCHICHT_RETRY` to `<SCHICHT_CONV_ID>` with a 20-minute watchdog; if it still does not respond, halt rollover and notify the human PO in the Master chat (never spawn a concurrent overlapping `Schicht`).
* **Post-Compaction Master Resume (`Rule 2.6`)**: Read `<Artifact Directory Path>/scratch/schicht_master_state.json`, cross-check against `git branch --list 'sprint/*'` and Jira active sprints, verify the `0 5,15,22 * * *` cron task via `manage_task(Action="list")` (re-registering if missing), and resume immediately.

---

## Standard Per-`Schicht` Bootstrap Prompt Template
When calling `agentapi new-conversation --model=gemini-4-neon-high --title="Schicht <NEW_SCHICHT>" -- "<PROMPT>"`, pass a concise, self-contained prompt containing:
1. **Identity & Scope**: `You are the dedicated Schicht Coordinator for Schicht <NEW_SCHICHT> (window <WINDOW> local time). Master Orchestrator Conversation ID: <MASTER_ID>. You own STRICTLY this single Schicht.`
2. **Mandatory Context Refresh (`Rule 1.1`)**: `Read .agents/rules/aspice_governance.md and .agents/skills/sprint-planner/SKILL.md immediately.`
3. **Schicht Startup**: `Branch sprint/<NEW_SCHICHT> off updated develop, create/start the Jira Schicht if needed, run carryover-wip + JIT pack-sprint <SPRINT_ID> --lanes 3 (no --max-sp-per-lane upfront batching: pull 1 ticket per free disjoint-Epic lane at start, and immediately upon Stage 6 PASS / Final Review (Human) run pack-sprint <SPRINT_ID> --lanes 3 and dispatch the newly pulled disjoint-Epic ticket's Stage 1-3 Author subagent in its isolated Workspace='share' worktree IN PARALLEL with background --merge-ticket execution for the completed ticket — never block lane refill on /tmp/att_build_merge.lock while honoring pack-barrier fences per ATT-11028), run ensure-weekly-retro / ensure-weekly-reviews and on Monday 05:00 weekly rollover run python3 tools/baseline_manager.py weekly-closeout --week <prev_iso_week> --target develop --post-jira (committing Rule 2.7 allowlisted artifacts & pushing weekly/<prev_iso_week>) + python3 tools/po_weekly_session.py ensure-truthfulness --week <prev_iso_week> (skip per-Schicht ensure-retro & risk_register.md commits per ATT-10664; run Pixel 10 heap hygiene check if attached per Rule 7.6), and execute Phase 2 across 3 parallel lanes (Model: 'flash' [= Hydrogen High M530] for tier-c & routine tier-b impl; Model: 'pro' [= Helium xhigh M562] for routine tier-b Stage 6; strictly Model: 'inherit' [= Gemini 4 Neon High M532, NOT 'pro'] for tier-a, complex, graphical Rule 8.5, and Bounce 2-5 escalations; Anthropic Claude M405/M402 for tier-a Stage 6 per Rule 7.2).`
4. **Hard Single-Schicht Closeout Boundary**: `Do NOT start the next Schicht. Wait for CLOSE_SCHICHT from Master <MASTER_ID> (at <END_TIME> local time). Upon receiving CLOSE_SCHICHT: freeze merges, snapshot any dirty tracked/untracked work on active feature/<KEY> worktrees (wip(<KEY>): pre-Schichtwechsel snapshot) BEFORE calling manage_subagents(Action='kill_all'), immediately AFTER kill_all and BEFORE Lean Tier-2 Gate run python3 tools/parallel_sprint_lock.py --cleanup-orphaned-gradle and python3 device_testing/agent_emulator.py shutdown, execute Lightweight Per-Schicht Handoff (ATT-10664: Two-Mode Gate via baseline_manager.py check-tier2-mode — Merge-Safety Gate on 01_Früh/03_Nacht omitting :app:lintDebug/heavy batches/export-test-evidence, or Daily Tier-2 Gate at 02_Spät/rollover with cumulative diff + :app:lintDebug -PskipTestSourceLint=true; merge sprint/<NEW_SCHICHT> --no-ff into develop & delete local sprint branch; run baseline_manager.py record-tier2-pass --schicht <NEW_SCHICHT> --mode <daily|merge-safety> --sha develop; assemble :app:assemblePlayDebug -PstampGitHash=true -PstampSchichtName=<NEW_SCHICHT> + archive-apk --sha develop --install-if-attached; flush memory via parallel_sprint_lock.py -- ./gradlew --stop and device_testing/agent_emulator.py shutdown; close Jira sprint, archive Final Review (Human) to 453, and post concise <= 15-line handoff comment via jira_util.py --as coordinator post-schicht-handoff onto rolling Wochen Review & Retro — zero per-Schicht Review & Retro tickets, Sprint_Review_and_Retro_*.md, risk_register.md edits, sprint_*/manifest.md, or sprint/* tags), notify Master via: agentapi send-message <MASTER_ID> "SCHICHT_CLOSED schicht=<NEW_SCHICHT> develop_sha=$(git rev-parse --short develop) sprint_closed=true", cancel local timers, and STOP.`
