# Sprint Review & Retrospective: Schicht 2026-12-07_03_Nacht (ATT-10315)

**Document ID**: `DOC-ENG-RETRO-518`  
**Date**: 2026-12-08  
**Sprint / Schicht**: `2026-12-07_03_Nacht` (Jira Sprint ID `518`, `22:00–05:00 CET`, `aaa-v2` v1.0.43)  
**Ceremony Ticket**: [ATT-10315](https://rainerblind.atlassian.net/browse/ATT-10315) (Rolled up to [ATT-10246](https://rainerblind.atlassian.net/browse/ATT-10246) `Wochen Review & Retro - 2026-KW50`)  
**Target Release**: `V5.0.0` | **Status**: Reviewed | **Author**: Schicht Coordinator (`gemini-4-neon-high`)  

---

## 1. Delivered Scope & Story Point Velocity (`REQ-PRO-029`)

Executed across **3 parallel lanes** with **Rule 9.1 JIT Pull** (zero upfront hoarding). **100% of all 3 carryover WIP tickets (`ATT-10169`, `ATT-10078`, `ATT-10142`) plus JIT-pulled `ATT-10166`** passed independent Stage 6 Cold Review, merged atomically onto `sprint/2026-12-07_03_Nacht`, and archived in `Final Review (Human)` (`Bereit für PO Abnahme`, ID `453`) with **0 untouched returns**.

| Metric | Planned / Active | Completed (`Final Review (Human)`) | Preserved Hot WIP (`feature/*`) | Untouched Returns (`447`) |
| :--- | :---: | :---: | :---: | :---: |
| **Work Tickets** | 7 | **4** (`57.1%`) | 3 (`ATT-10141`, `ATT-10170`, `ATT-10079`) | 0 |
| **Story Points (SP)** | 22.0 SP | **14.0 SP** (`63.6%`) | 8.0 SP (`5 + 1 + 2 SP`) | 0.0 SP |

### Merged Tickets (`sprint/2026-12-07_03_Nacht` @ `6b077b38`)
1. **[ATT-10169](https://rainerblind.atlassian.net/browse/ATT-10169)** (`3 SP`, `tier-b`, `d56c4fa0`, 1st-pass Stage 6 PASS): Replaced hand-drawn border polygon veto with Mapsforge 16-bit `z16` `wayTileBitmask` road/trail coverage + `3×3` interior clearing tolerance (`REQ-MAP-074` / `TST-MAP-077`).
2. **[ATT-10166](https://rainerblind.atlassian.net/browse/ATT-10166)** (`3 SP`, `tier-b`, `4088c68e`, Stage 6 Pass 2 PASS after Bounce 1/5): Strictly coupled `.hgt` DEM lifecycle to installed `.map` regions (unconditional auto-download, shared-border-safe & concurrency-safe GC) and simplified `OfflineMapsScreen` UI (`REQ-MAP-080`/`081`, `TST-MAP-080`/`081`, 9-locale parity).
3. **[ATT-10078](https://rainerblind.atlassian.net/browse/ATT-10078)** (`3 SP`, `tier-b`, `ae5a4321`, 1st-pass Stage 6 PASS): Implemented Two-Layer X-Ray z-index sandwich for Climbs (`CLIMB_BASE_Z_INDEX=4.5f`, `CLIMB_Z_INDEX=28.0f`, anti-double-darkening inverse-dash XOR) verified in Light & Dark maps (`REQ-UI-319` / `TST-UI-279`).
4. **[ATT-10142](https://rainerblind.atlassian.net/browse/ATT-10142)** (`5 SP`, `tier-a`, `severity-critical`, `6b077b38`, Stage 6 Pass 2 PASS after Bounce 1/5): Hardened `KnownLocationsRepository` (off-DB-thread DEM/Geocoder I/O, owned executor teardown, `CancellationException` rethrow) & `RoutesRepository` (full Strava pagination, `-1L` insert guard, safe stream JSON, SQLite `NULL` altitude preservation in `RoutesDatabaseManager.mapCursorToPathPoint()`, `REQ-STB-044` / `TST-STB-044`).

### Preserved Hot WIP Carryovers (Snapshotted Pre-`kill_all` per `ATT-9967`)
* **`ATT-10141`** (`5 SP`, `tier-a`, `severity-critical`, Gate 3 `ATT-10316` `PASS` after 4 pre-coding concurrency catches, `Implementation` on `feature/ATT-10141` @ `b1c72692` — Stage 4 production edits saved).
* **`ATT-10170`** (`1 SP`, `tier-c`, `Test` on `feature/ATT-10170` @ `92a0807c` — full evidence bundle & 6 BEFORE/AFTER/live screenshots saved, ready for `auto_gate --advance-jira` + Stage 6).
* **`ATT-10079`** (`2 SP`, `tier-b`, `Test` on `feature/ATT-10079` @ `b6d51c24` — GC/FIT sport/subsport export ready for verification + Stage 6).

---

## 2. Quantitative Sprint Scorecard (`PA 4.1 & PA 4.2`), SPC RCA & Tier-2 Verification

| KPI (`48`-Sprint SPC Window, `aaa-v2`) | Measured Value | SPC Status / Threshold | Notes |
| :--- | :---: | :---: | :--- |
| **Completed Tickets / Velocity** | `4` / `14.0 SP` | **In Control** (`[1.67, 15.79]` / `[6.06, 37.32]`) | 100% carryover WIP completion (`3/3`) |
| **Gate 3 FTPR (`tier-a` Plan)** | `0.0%` (`0/2`) | Informational | Caught real pre-coding concurrency defects on `ATT-10142` & `ATT-10141` (`ATT-10316`) |
| **Stage 6 Cold Review FTPR** | `50.0%` (`2/4`) | Informational (`n=6` active) | `ATT-10169` & `ATT-10078` 1st-pass; caught real bugs on `ATT-10142` & `ATT-10166` |
| **SUP.9 Bug Resolution (`>7d`)** | `50.0%` (`1/2` Crit, `0 >7d`) | Healthy (`avg=2.3d`) | `ATT-10142` merged; `ATT-10141` Gate 3 PASS + Stage 4 WIP |
| **Human Acceptance Rate** | `0.0%` (`0/8`) | **PA 4.2 Alert (`LCL 86.55%`)** | Structural async queue (`453`) — RCA below |
| **Weekly PO Session Deviations** | **`0` open** | **PASS** | `2026-KW49` `APPROVED` (`01b17236`); `2026-KW50` active in `ATT-10246` |
| **MAN.3.BP8 Schicht Timebox** | **`+11.4m`** | **PASS (`<= 30m`)** | Recorded cleanly within timebox |

* **PA 4.2 Special Cause Variation RCA (`HUMAN_ACCEPTANCE = 0.0% < LCL 86.55%`)**: Structural artifact of continuous autonomous `Schicht` cadence (`Rule 2.2`): completed tickets intentionally terminate in `Final Review (Human)` and archive post-close into `Bereit für PO Abnahme` (`453`) for asynchronous human acceptance and weekly PO decision sessions (`Rule 3.1.3`), so in-flight `Schicht`-close `HUMAN_ACCEPTANCE` is always `0.0%`. No process defect; historical `48`-sprint window still blends pre-Schicht interactive closes (`100%`).
* **Gate Verdict Spot-Check Audit (`REQ-PRO-092.6`)**: Spot-checked `ATT-10316` (Gate 3 `REVISION` -> `PASS` on `ATT-10141`) and Stage 6 verdicts on `ATT-10142` (`BOUNCE 1/5` -> `PASS`) and `ATT-10166` (`BOUNCE 1/5` -> `PASS`). All verdicts correlated 1:1 with concrete source-file line numbers and prevented real production defects (`RoutesDatabaseManager.mapCursorToPathPoint()` silent `NULL->0.0` altitude corruption; mid-download `.hgt` orphan resurrection & `OfflineMapsViewModel` init race; 4 concurrency races in `BANALServiceRepository`/`ItpmsSessionCoordinator`). Zero false-passes observed.
* **Lean Tier-2 Integration Gate (`sprint/2026-12-07_03_Nacht` @ `6b077b38`)**:
  * **Android Tests (`2` Batches Merged, `89` XML Suites)**: **`625 / 627` PASS (`0` functional failures)** — Batch 1 (`:app:assembleDebug`, `:app:compileDebugAndroidTestKotlin`, all 4 tickets' touched suites) `100%` PASS in `4m 17s`; Batch 2 (`build.*`, `integration.*`, `localization.*`) `246/248` PASS with only pre-existing tracked meta-audits **`ATT-10314`** (`SourceTextReadingAuditContractTest`) & **`ATT-10289`** (`UiReflectionOnlyTestAuditContractTest` positive `-2` ratchet).
  * **Static Analysis & Safety**: `check_static_analysis_baselines.py --require-pmd --base-ref develop` **PASS** (Detekt `8,168/8,168`, Lint `128/128` `0` Recycle, PMD `62/62`); `lint_safe_enum.py` **PASS**; `check_secrets_hygiene.py` (`13,359` files) **PASS**; `verify_requirement_governance.py` `23/24` PASS (sole pre-existing tracked `ATT-10312` `req_process_stability_part2.md` `4002` lines); `ANT-Android-SDKs` `160000` gitlink clean.

---

## 3. Retrospective Insights & Structured Proposals (For Weekly PO Review in `ATT-10246`, `Rule 2.7`)

1. **Proposal 1 — Auto-Merge Append-Only `docs/engineering/metrics/flake_register.jsonl` in `parallel_sprint_lock.py --merge-ticket`**:
   * *Observed Friction*: Both `feature/ATT-10078` and `feature/ATT-10142` conflicted during rebase onto `sprint/2026-12-07_03_Nacht` solely on append-only `docs/engineering/metrics/flake_register.jsonl`, forcing manual conflict resolution before `--merge-ticket`.
   * *Recommendation*: Extend `parallel_sprint_lock.py --merge-ticket`'s auto-resolved index list (`docs/requirements.md`, `docs/tests.md`) to union-merge append-only JSONL lines in `docs/engineering/metrics/flake_register.jsonl` cleanly during rebase.
2. **Proposal 2 — Hub-File `auto_gate.py` Dependent-Test Fan-Out Cap & `--reuse-junit-xmls` Invalidation Hygiene**:
   * *Observed Friction*: Touching hub files (`RoutesRepository.kt`, `ATrainingTrackerMap.kt`) fanned `auto_gate.py` out to `515`–`555` suites (`12`–`21` sequential batches, `60–75 min` per run), accounting for the majority of the Nachtschicht wall-clock budget and reducing throughput from `9–14` tickets to `4` tickets (`14.0 SP`).
   * *Recommendation*: Cap non-Tier-2 per-ticket `auto_gate.py` fan-out (e.g., direct dependents + modified packages <= `80` suites, deferring transitive hub fan-out to Tier-2 / Weekly Full Suite) while preserving full safety coverage.
3. **Proposal 3 — `RISK-011` Anthropic `M405` Outage Circuit Breaker**:
   * *Observed Friction*: Live probe `4e1b5034-08c3-40be-9f1f-8869256e85fd` (`claude-sonnet-5-5-high`, `100%` quota) stalled at `step_index=0` for `102+ min` (matching Schichten 510–517). The 10-minute liveness check + transparent `--allow-same-vendor-fallback --fallback-reason=anthropic_m405_upstream_stall_4e1b5034` prevented any lane stall.
   * *Recommendation*: Add a `Schicht`-scoped circuit breaker so once an `M405` `step_index=0` outage is verified within a `Schicht`, subsequent `tier-a` reviews in the same `Schicht` log the verified probe ID directly without burning another 10-minute wait.
4. **Proposal 4 — Long-Lived `GradleDaemon` Heap Exhaustion Before `:app:lintDebug`**:
   * *Observed Friction*: After 6h of multi-worktree runs, `GradleDaemon` reached `4.6 GB` RSS (`22.2%` RAM), causing `:app:lintAnalyzeDebugUnitTest` to exceed `900s` due to GC thrashing until restarted with `./gradlew --stop`.
   * *Recommendation*: Restart the Gradle daemon prior to Ceremony 2 `:app:lintDebug` if daemon uptime `> 3h` or RSS `> 3.5 GB`.

---

## 4. QA Findings & Corrective Actions (`REQ-PRO-091.4`)

* **QA Audit Report**: [`docs/engineering/qa_audits/sprint_2026-12-07_03_nacht.md`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/docs/engineering/qa_audits/sprint_2026-12-07_03_nacht.md) (`--as qa`, dedicated `JIRA_QA_USER`, `--model gemini-4-neon-high --vendor google`, random seed `29038`).
* **Verdict**: **`COMPLIANT` (`2 / 2` sampled merged tickets: `ATT-10169`, `ATT-10166` — 100% PASS across all 6 ASPICE CL2 lifecycle dimensions)**.
* **Corrective Action Tickets**: **0** new CAs opened; **0** open prior-sprint CAs; **0** multi-sprint PO escalations (`REQ-PRO-091.4` clean).
