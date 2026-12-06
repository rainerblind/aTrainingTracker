# Sprint Review & Retrospective: Schicht 2026-12-05_03_Nacht (Sprint 512 — ATT-10159)

**Document ID**: `DOC-RETRO-ATT10159`  
**Sprint**: `2026-12-05_03_Nacht` (Jira ID: `512`, Window: `22:00 – 05:00 CET`, `2026-12-05`–`2026-12-06`)  
**Process Baseline**: `aaa-v2` (`.agents/rules/aspice_governance.md` `v1.0.34` → `v1.0.38`, 3 parallel lanes with `Rule 9.1` JIT Pull)  
**Ceremony Ticket**: `ATT-10159` | **Rolling Weekly Retro**: `ATT-9947` (`2026-KW49`)  
**Sprint Branch HEAD**: `c3e50a9f` (pre-Ceremony-2 commit)  
**Physical Device**: `Pixel 10` (`66020DLCR002FL`) unplugged during Schicht (`emulator-5554` attached; Abschlussstand APK archived cleanly under `~/.cache/att_schicht_apks/` per `Rule 7.6` / `ATT-9960`)

---

## 1. Delivered Scope & Planned vs. Completed Velocity (`REQ-PRO-029`)

| Metric | Planned / Active | Completed (`Final Review (Human)`) | Preserved Hot WIP Carryover | Untouched Returned / PO-Action Routed |
| :--- | :---: | :---: | :---: | :---: |
| **Work Tickets** *(excl. `ATT-10159`)* | **13** active *(+1 returned, +1 routed)* | **11** (`84.6%` active / `78.6%` sprint) | **2** (`15.4%`) | **1** returned (`ATT-10104` → `447`), **1** routed (`ATT-9992` → `453`) |
| **Story Points (`SP`)** | **28.0 SP** active | **22.0 SP** (`78.6%`, above 42-sprint mean `21.33 SP`) | **6.0 SP** | **1.0 SP** returned (`ATT-10104`), **1.0 SP** routed (`ATT-9992`) |
| **Carryover Completion** | **2** (`6.0 SP`: `ATT-10089`, `ATT-10032`) | **2 / 2** (`100.0%`) | — | — |

### Delivered Tickets Merged onto `sprint/2026-12-05_03_Nacht` (`Final Review (Human)` → `453`)
1. **`ATT-10089`** (`1 SP`, `tier-c`, Epic `ATT-232`, `31aa2302`, carryover): Lowered `ensure-weekly-reviews` overdue thresholds to `3` days for Code Reviews and `5` days for the other 6 weekly pillars across `jira_util.py`, unit tests (`186/186`), governance rules, and `qa_plan.md`.
2. **`ATT-10094`** (`1 SP`, `tier-c`, Epic `ATT-232`, `c5aba9be`): Consolidated small subsystem slices (`exporter, cloud & onlinecommunities`, `segments & climbs`), added `ui/map/`, and completed `ATT-10050` Scope Extension `S-04` reconciling 100% of all `1,104` production `.kt`/`.java` files in `coverage_matrix.md` with zero overlap (`188/188` Python tests).
3. **`ATT-10137`** (`2 SP`, `tier-c`, Epic `ATT-232`, `25d233e7`): Added Weekly PO Decision Session as automated 8th pillar in `ensure-weekly-reviews` (`REQ-PRO-146` in new `req_process_stability_part3.md` respecting the 4,000-line shard cap, `TST-PRO-145`, `5d` parity with `ATT-10089`, auto-routing to `453` / `human`, `828/828` Python tests).
4. **`ATT-10121`** (`1 SP`, `tier-c`, Epic `ATT-8171`, `c685fd20`): Toned down dominant contour lines & elevation labels across all 4 contour-bearing Mapsforge XML themes (`scale="none"`, muted translucent strokes, nested `<rule zoom-min>` around `<pathText>`, `priority="-20"` restoring POI visibility; `4` BEFORE/AFTER `Freizeitkarte_AND.map` renders + live emulator verified).
5. **`ATT-10109`** (`1 SP`, `tier-c`, Epic `ATT-232`, `849f796d`): Upgraded Weekly Reddit Scan template (`jira_util.py`, `docs/engineering/community/README.md`, `REQ-PRO-145`) with Section A Discussion/Highlight split, Section B full source links, and mandatory `app/src/main/` Codebase-First Gap Check (`190/190` Python tests).
6. **`ATT-10122`** (`2 SP`, `tier-b`, `severity-minor`, Epic `ATT-8171`, `f0e952c6`): Rendered missing trails/tracks on Freizeitkarte maps across all 6 bundled outdoor themes (`feldweg1`/`023`/`45`, `fussweg`, `radweg`/`radfussweg`, `reitweg`, `bergweg1..6`, `mtbs_0..6`, `v="-|..."` exclusive-negation fallbacks) and replaced zoom-bloated chunky dashed brown trails with crisp `scale="none"` dashes (`13/13` tests, `4` BEFORE/AFTER Skia renders + live emulator Map tab verified).
7. **`ATT-10032`** (`5 SP`, `tier-a`, Epic `ATT-9024`, `6c859c1b`, carryover, **authentic Second-Vendor Anthropic `claude-sonnet-5-5-high` Stage 6 1st-pass PASS**): Added Triathlon sport type (`bsport_triathlon.xml`), Sprint/Olympic/Middle/Long/Custom presets, `WorkoutSummaries.db v37` Swim/T1/Bike/T2/Run splits (`27` columns), `.attbackup` & FIT codec round-trip, 9-locale parity, and Race History & Trends UI (`1,346` Android + `15` Python tests, `11/11` screenshots, live emulator DB v37 verified).
8. **`ATT-10072`** (`2 SP`, `tier-c`, Epic `ATT-3539`, `78afe567`): Reclaimed wasted left/right horizontal space on `HrvReadinessTrendCard` (removed double `16.dp` padding, fontScale-aware canvas insets shared with scrub hit-testing) and added subtle Light/Dark/AMOLED weekend shading (`TTColor.ChartWeekendBand*`, `831/831` Android tests, `8` screenshots + live emulator verified).
9. **`ATT-10107`** (`2 SP`, `tier-b`, `severity-minor`, Epic `ATT-232`, `ca37cd03`): Diagnosed & fixed `WorkoutCropExtremaRecomputerTest` (`TST-WKO-041.3`) race by moving `vacuumIfFragmented` synchronously inside `cropWorkout()` IO+`cropMutex` (with `runCatching` post-Stage-6 Bounce 1/5) + receiver/singleton cleanup, seeded `docs/engineering/metrics/flake_register.jsonl` (`7` authentic `Q49-06` + `S-02` entries), and wired `auto_gate.py` + `method_scorecard.py` (`1,030/1,030` Android + `183/183` Python tests).
10. **`ATT-10108`** (`2 SP`, `tier-c`, Epic `ATT-232`, `04deb8fe`): Reconciled `Rule 2.7` (`aspice_governance.md` `v1.0.38` & `sprint-planner/SKILL.md`) 1:1 with `RETRO_ALLOWLIST_PATTERNS` + unit test guard, wired `po_weekly_session.py ensure-truthfulness` into Ceremony 1 checklists, truthfully recorded `2026-KW48` `NOT_PERFORMED` in `po_sessions.jsonl`, and backfilled `FixVersion = V5.0.0` with audit comments on `ATT-9955`, `ATT-9839`, `ATT-9526`, and `ATT-5374` (`Q49-07/08/09` + `S-03`, `159/159` Python tests).
11. **`ATT-10106`** (`3 SP`, `tier-b`, Epic `ATT-232`, `c3e50a9f`): Replaced fragile `^(?:FAIL|ERROR):` Python failure regex in `auto_gate.py` with structured `unittest.TestResult` JSON runner + SHA-256 hashed `python_junit_summary.json`, wired Python `@tst(...)` correlation into `generate_test_evidence.py`, and established tracked legacy `[Verified]` TST ratchet burn-down (`1,093 -> 1,070`, `B1`–`B4` milestones in `qa_plan.md`, `203/203` Python tests).

### Preserved Hot WIP Carryovers (`ATT-9967` Pre-`kill_all` Verified Clean → `2026-12-06_01_Früh`)
* **`ATT-10073`** (`3 SP`, `tier-b`, Epic `ATT-68`, status `Test`): `feature/ATT-10073` @ `9bb47b60` (`ATT-10073: Extract PostTrimMetadataRecomputer for Detekt LargeClass & nesting hygiene` — implementation & tests complete, ready for final `auto_gate` & Stage 6 in `01_Früh`).
* **`ATT-10075`** (`3 SP`, `tier-a`, Epic `ATT-166`, status `Test`, Gate 3 `ATT-10160` **PASS**, Claude Bounce 1/5 healed): `feature/ATT-10075` @ `dae0e400` (`ATT-10075: Stage 6 Bounce 1/5 heal (mid-drive stop sign, car-park creep guard, PreDriveAnchorHistory & 3 regressions)` — ready for final `auto_gate` & Second-Vendor Claude Pass 2 in `01_Früh`).

---

## 2. Quantitative Sprint Scorecard (`PA 4.1` & `PA 4.2`) & Tier-2 Gate Evidence

| Metric | Value | 42-Sprint SPC Control Band | Status |
| :--- | :---: | :---: | :---: |
| **Completed Tickets / SP** | `11` / **`22.0 SP`** (`78.6%`) | `[1.86, 15.29]` / `[7.18, 35.49]` | **In Control** |
| **Gate 3 FTPR (`tier-a` Plan)** | `50.0%` (`1/2` — `ATT-10032` PASS; `ATT-10075` caught 3 real edge cases & passed Rev 1) | Informational (`n=2`) | **High-Value Catch** |
| **Stage 6 Cold Review FTPR** | `83.3%` (`10/12` 1st-pass; `2` Bounces healed genuine defects on `ATT-10107` & `ATT-10075`) | `END_TO_END_FTPR`: **`78.6%`** (above UCL `77.28%`, positive) | **PASS** |
| **SUP.9 Bug Resolution** | `100.0%` (`2/2` Minor: `ATT-10122`, `ATT-10107`; `0` open, `0` `>7d`) | — | **PASS** |
| **Human Acceptance Rate** | `0.0%` (asynchronous PO review in `453`) | `[83.47%, 100.0%]` | **⚠️ PA 4.2 Special Cause** |
| **2-Batch Lean Tier-2 Gate** | **`2,133 / 2,133` Android tests PASS (`100.0%`, `0` failures) across `342` merged suites** (`sprint_2026-12-05_03_Nacht.json`) | `:app:assembleDebug`, `:app:compileDebugAndroidTestKotlin`, `:app:checkDebugDuplicateClasses`, `:app:pmdMain`, `:app:detekt` | **PASS** |
| **Python Full Suite & Governance** | **`841 / 841` Python `tools/test_*.py` PASS (`100.0%`)**; **`24/24` `verify_requirement_governance.py` PASS** | `12/12` skills, `32/32` shards, `21,384` files secrets clean, `3/3` safety linters PASS | **PASS** |
| **Static Baselines** | `detekt 8,168/9,153`, `lint 216/216 (0 Recycle)`, `pmd 62/62` | — | **PASS** |

### PA 4.2 Root-Cause Analysis (Special Cause Variation on `HUMAN_ACCEPTANCE = 0.0%`) & Open PO Deviations
* **RCA**: Under the 3-`Schicht` autonomous cadence (`Rule 2.2`, `Rule 3.1.3`), all 11 Stage-6-verified tickets close into `Final Review (Human)` and archive to `Bereit für PO Abnahme` (`453`) for asynchronous physical-device review on `Pixel 10`, while per-Schicht Layer-4 reviews are formally superseded by the weekly PO decision session (`po_weekly_session.py`). Thus `HUMAN_ACCEPTANCE = 0.0%` at automated closeout is structural rather than a quality failure (`0` Tier-2 failures across `2,133` Android + `841` Python tests).
* **Open PO Deviation (`ATT-9516`)**: `po_weekly_session.py check-deviations` truthfully surfaces **`2026-KW48: [NOT_PERFORMED]`** (now explicitly persisted in `docs/engineering/reviews/po_sessions.jsonl` & `po_deviation_2026-KW48.md` via `ATT-10108`). `2026-KW49` weekly PO session remains pending in `ATT-9947`.

### Quality Gate Verdict Spot-Check Audit (`REQ-PRO-092.6`)
* **Second-Vendor Anthropic `claude-sonnet-5-5-high` (`M405`) Restored & High-Signal**: Audited both `tier-a` tickets (`ATT-10032` `24a3c719` → 1st-pass `PASS` across 12 suites + 11 screenshots + live DB v37 emulator; `ATT-10075` `7be700cd` → `BOUNCE 1/5` via independent differential reproduction catching mid-drive stop-sign anchor steal [`169` vs `119`] and `12 s` `1 m/s` car-park creep anchor clear [`162/166` vs `119`]).
* **Gate 3 (`ATT-10075` / `ATT-10160`, Neon `agent2`)**: Caught 3 pre-coding kinematic edge cases (`> 20 s` parking-lot ramp fallback, isolated-blip guard against `0.4/0.6 m/s` alternating strolls, `handlePausedTick()` `normalSportResumeMs` reset) before a single line of production code was written.
* **Stage 6 (`ATT-10107` Bounce 1/5 → Pass 2, Neon `agent2`)**: Empirically reproduced Android same-commit `FAIL->PASS` double-logging in `auto_gate.py` causing false `2x` repeat offenders + missing `runCatching` on post-commit `vacuumIfFragmented` in `WorkoutRepository.cropWorkout()`, both healed cleanly before Pass 2 `PASS`. `0` false passes detected; `0` Tier-2 regressions escaped.

---

## 3. Retrospective Insights & Tooling Proposals (For Weekly Rollup into `ATT-9947`)

1. **What Went Exceptionally Well**:
   * **Zero-Defect 100% Green Tier-2 Across All Suites**: **`2,133/2,133`** Android tests (`342` suites), **`841/841`** Python tests, **`24/24`** governance checks, **`12/12`** skills, **`32/32`** shards, and **`3/3`** safety linters passed 100% on the first run with zero regressions.
   * **Authentic Second-Vendor Claude Sonnet 5.5 High (`M405`) Operational Again**: After multi-day upstream stalls in Sprints 502–510, `claude-sonnet-5-5-high` ran live on both `tier-a` reviews (`ATT-10032` PASS; `ATT-10075` high-value differential BOUNCE 1/5), empirically validating `ATT-9546`.
   * **Major Backlog Burn-Down**: Cleared all 4 `ATT-10085` KW49 QA-sample findings (`ATT-10106`, `ATT-10107`, `ATT-10108` + `ATT-10109`), both PO map-styling follow-ups (`ATT-10121`, `ATT-10122`), `ATT-10032` (`5 SP` Triathlon `tier-a`), `ATT-10072` (HRV chart space & weekend shading), and `ATT-10089`/`ATT-10094`/`ATT-10137` weekly review governance upgrades.
2. **Anomalies & Process Tooling Proposals (For PO Review in `ATT-9947`)**:
   * **Proposal 1 — `pack-sprint` Upstream Dependency Parser Self-Epic Bug**: `pack-sprint 512 --lanes 3` skipped `ATT-10054`, `ATT-10055` (`blocked by unresolved upstream dependency ATT-8171 (Zu erledigen)`) and `ATT-8194` (`blocked by unresolved upstream dependency ATT-8190 (Zu erledigen)`), even though `ATT-8171` and `ATT-8190` are their own open parent Epics! Fix `tools/jira_util.py` dependency regex/resolver to exclude a ticket's own parent Epic key (or `issuetype == Epic`) from blocking upstream dependencies.
   * **Proposal 2 — `ATT-9992` Play Store Beta Host Prerequisites (`Bereit für PO Abnahme` `453`)**: `ATT-9992` (*Play Store Open Testing Release 2026-KW49*) was routed cleanly to `453` (`Rule 3.1.1`/`Rule 6.1`) because `gh` CLI is not installed on the workstation, no `GITHUB_TOKEN` is present, `origin/develop` is 94+ commits behind local `develop`, and one-time Play Console / `PLAY_STORE_SERVICE_ACCOUNT_JSON` setup requires PO confirmation.
   * **Proposal 3 — Default `--merge-ticket` `flock` Timeout (`600s` → `1800s`)**: `ATT-10032`'s initial `--merge-ticket` timed out at default `600s` while Lane 1 (`ATT-10107`) ran a 4-batch hub-file `WorkoutRepository.kt` `auto_gate` fan-out, then succeeded immediately with `--timeout 1800`. Raising `--merge-ticket` default wait timeout (or decoupling hub-file fan-outs) avoids unnecessary timeout retries.
   * **Proposal 4 — Sequential `kill` + `worktree prune` Before `--merge-ticket`**: Calling `manage_subagents(kill)` in parallel with `--merge-ticket` triggered a transient worktree-dirty check on `ATT-10072` mid-deletion; running `git worktree prune` inside `--merge-ticket` before checking dirty worktrees eliminates the race.

---

## 4. QA Findings & Corrective Actions (`REQ-PRO-091.4`)

* **QA Audit Report**: [`docs/engineering/qa_audits/sprint_2026-12-05_03_nacht.md`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/docs/engineering/qa_audits/sprint_2026-12-05_03_nacht.md) (`--as qa`, `--model gemini-4-neon-high --vendor google`, random seed `84015`).
* **Sampled Tickets**: `ATT-10107`, `ATT-10089` (`2 / 11` tickets = `18.2% >= 10%` dynamic threshold).
* **Overall Verdict**: **`COMPLIANT` (`2 / 2` PASS across all 6 ASPICE CL2 criteria; `0` non-compliances; `0` corrective action tickets required)**.
* **Multi-Sprint Escalation Check (`SUP.1.BP6`)**: Zero open QA corrective action tickets unresolved `> 2` sprints. *(Provisional `JIRA_QA_USER` credential isolation gap tracked via PO-admin ticket `ATT-10126` in `453`.)*

---

## 5. Risk Review Summary (`MAN.5.BP6` / `REQ-STP-010.2`)

* Updated [`docs/management/risk_register.md`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/docs/management/risk_register.md) (`v1.3.34` → `v1.3.35`, `**Status**: Reviewed`) with full Ceremony 2 closure row for `2026-12-05_03_Nacht` (Sprint `512`).
* `RISK-001`..`RISK-012` reviewed and stable (`RISK-012` remains sole High Exposure `E=15` pending PO credential rotation `ATT-10059`/`ATT-10060`/`ATT-8883`; `RISK-006` guarded via `ATT-10032` `WorkoutSummaries.db v37` migration parity; `RISK-011` substantially improved with `claude-sonnet-5-5-high` live and delivering independent `tier-a` Stage 6 catches).
