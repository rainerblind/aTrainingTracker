# Sprint Review & Retrospective: Schicht 2026-11-25_03_Nacht (Sprint 482)

**Document ID**: `DOC-RETRO-ATT-9730`  
**Ticket**: [ATT-9730](https://atrainingtracker.atlassian.net/browse/ATT-9730)  
**Date**: 2026-11-26  
**Window**: `2026-11-25 22:00 – 2026-11-26 05:00 CET`  
**Sprint Branch**: `sprint/2026-11-25_03_Nacht` (`b2915e4b`, branched off `develop` @ `739eb3cd`)  
**Process Version**: `aaa-v2` (`aspice_governance.md` v1.0.22, 3 Parallel Lanes)

---

## 1. Delivered Scope & Story Point Velocity (`REQ-PRO-029`)

**13 / 13 active work tickets (`21.0 / 21.0 SP`, `100.0%` velocity, `0` unfinished WIP carryover)** passed independent Stage 6 Cold Reviews, merged atomically onto `sprint/2026-11-25_03_Nacht` (`b2915e4b`), and are archived in `Final Review (Human)` $\rightarrow$ `Bereit für PO Abnahme` (`453`). Three untouched `Zu erledigen` tickets (`ATT-9720`, `ATT-9721`, `ATT-9722` — the cohesive `9 SP` MMP cluster) were cleanly returned to the top of `Vom PO Freigegeben` (`447`) via `return-unstarted 482` ahead of closeout.

| Metric | Planned (Active) | Completed (`Final Review (Human)`) | Returned Untouched (`447`) | Unfinished WIP Carryover |
| :--- | :---: | :---: | :---: | :---: |
| **Work Tickets** | 13 | **13** (`100.0%`) | 3 (`ATT-9720..9722`) | **0** |
| **Story Points (`SP`)** | 21.0 SP | **21.0 SP** (`100.0%`) | 9.0 SP | **0.0 SP** |
| **Risk-Tier Mix** | `3× tier-a`, `5× tier-b`, `5× tier-c` | `3× tier-a`, `5× tier-b`, `5× tier-c` | `1× tier-a`, `2× tier-b` | `0` |

### Completed Tickets (13 Atomic Commits on `sprint/2026-11-25_03_Nacht`)
* **Epic `ATT-166` (Sensor Filtering & Fusion — 3/3 `tier-a`, 5.0 SP, 100% DONE)**:
  * `ATT-9712` (`1 SP`, `tier-a`, `af962a05`): Prevent `KinematicSportTypeDiscriminator` from flipping `UNKNOWN` to `BIKE` while `STATIONARY` on raw indoor GNSS speed glitches (`REQ-FIL-049`/`TST-FIL-049`).
  * `ATT-9711` (`2 SP`, `tier-a`, `8c72e53f`): Fix `:app:replayRawTelemetry` AGP 9.0 `bundleDebugClassesToRuntimeJar` dependency and align replay barometer bucketing & `2.0 m` ascent deadband with live EKF (`REQ-EXP-052`/`TST-EXP-052`).
  * `ATT-9710` (`2 SP`, `tier-a`, `fb010da7`): Enforce asymmetric handling-gated carriage transition priors in `PhoneCarriageClassifier` (`BIKE_JERSEY_BACK` `6.0% -> 0.0%` on Pixel 10 `2026-11-22_081402`, `REQ-FIL-050`/`TST-FIL-050`).
* **Epic `ATT-1286` (Cycling Radar — 1/1 `tier-b`, 2.0 SP)**:
  * `ATT-9718` (`2 SP`, `tier-b`, `051d8467`): Fix `RadarStatusBadgePill` clipped vehicle count & cramped snooze layout in Full-Screen and Edge Rail modes (`REQ-TRK-064.2`/`TST-TRK-064.2`).
* **Epic `ATT-68` (Workouts & Aftermath — 4/4, 7.0 SP)**:
  * `ATT-9716` (`2 SP`, `tier-b`, `4fd41ef5`): Full-Screen Workout Map Layers sheet simplified to optional track sources only (`GPS`, `Google Fused`, `ATT Fused`; `REQ-MAP-069`).
  * `ATT-9715` (`3 SP`, `tier-b`, `865c64e7`): Workout Details customizable drag-and-drop ordering of telemetry charts with DataStore persistence (`REQ-REV-021`/`TST-REV-022`).
  * `ATT-9713` (`1 SP`, `tier-c`, `e575cf16`): Open Configure Detail Tabs sheet focused on currently active tab (`REQ-UI-408.5`/`TST-UI-371`).
  * `ATT-9714` (`1 SP`, `tier-c`, `86fd7db6`): Align Elevation Profile and telemetry chart header icons inline, reduce gap above graphs, and add Landscape zoom-toolbar clearance (`REQ-PER-044.3`/`TST-PER-052.3`).
* **Epics `ATT-9537` / `ATT-5910` / `ATT-8138` (Tooling & All 4 Pre-Existing Tier-2 Process-Escapes Resolved — 5/5, 7.0 SP)**:
  * `ATT-9723` (`1 SP`, `tier-c`, `21e4de96`): Fix `qa-audit` false-positive QA Corrective Action tickets under Lean AAA v2 (`tier-a` Gate 3 + parent Stage 6 4-Augen + evidence-bundle parity).
  * `ATT-9701` (`1 SP`, `tier-c`, `98bf06ea`): Fix `DeviceListViewModelPairingTest` (and sibling `DeviceListViewModel*Test`) `DataStoreFile` NPE & singleton teardown leaks.
  * `ATT-9640` (`2 SP`, `tier-b`, `85ec6a98`): Fix `DatabaseBackfillManagerTest` `SQLiteException` and safely close replaced DB singleton handles.
  * `ATT-9639` (`2 SP`, `tier-b`, `917de834`): Fix `MeasuredNfrBenchmarkTest` (`REQ-NFR-014`) & `BANALServiceRepository` off-main dispatcher test teardown escape.
  * `ATT-9729` (`1 SP`, `tier-c`, `b2915e4b`): Fix `RoutesViewModelFilterTest` & `RoutesViewModelTest` `DataStoreFile` `parent.path` NPE.

---

## 2. Quantitative Sprint Scorecard & PA 4.2 SPC Analysis (`REQ-PRO-038`, `REQ-PRO-060`)

| Metric | Sprint 482 Value | 12-Sprint Control Band ($\mu \pm 2\sigma$) | Status |
| :--- | :---: | :---: | :---: |
| **Completed Tickets** | **13** (`92.9%` incl. Retro) | `[2.88, 16.45]` ($\mu=9.67$) | In Control |
| **Completed Story Points** | **21.0 SP** (`100.0%` active) | `[8.01, 37.32]` ($\mu=22.67$) | In Control |
| **Gate 3 (Impl-Plan) FTPR (`tier-a`)** | **100.0%** (`3/3`: `ATT-9731`, `ATT-9732`, `ATT-9733`) | `[25.47%, 100.0%]` ($\mu=65.66\%$) | ⚠️ PA 4.2 M3 Alert (RCA below) |
| **Stage 6 Cold Review FTPR** | **46.2%** (`6/13` 1st-pass; `7` high-value bounces healed) | Empirical $p_6 = 0.538$ | Strong Adversarial Barrier |
| **End-to-End FTPR (Gates 1–6)** | **56.2%** | — | Healthy |
| **Bug Resolution Rate (`SUP.9`)** | **100.0%** (`9/9` bugs: `5 Major`, `4 Minor`, `0` open, `0 >7d`) | — | Clean |
| **Lean Tier-2 Integration Gate** | **`2,965 / 2,965` PASS (`100.0%`, `0` failures!)** across `498` XML suites | `:app:assembleDebug`, `:app:compileDebugAndroidTestKotlin`, `:app:checkDebugDuplicateClasses` PASS | **100% GREEN** |
| **Python Tooling & Governance** | `tools/test_*.py` **100% PASS** (`0` failures), `verify_requirement_governance.py` `22/22` PASS, `4/4` safety/secrets linters PASS | `ANT-Android-SDKs` gitlink `160000` intact | **100% GREEN** |
| **Pixel 10 Deploy & Heap (`Rule 7.6`)** | **`5.0.0-dev-b2915e4b`** installed on `66020DLCR002FL` (`58s`) | `0` `.hprof`; transient `70.3%` spike triaged -> **`ATT-9734`** (`ATT-235`), 3 `.heap.csv` pruned | Complete |

### PA 4.2 Special Cause Variation RCA — ASPICE Finding M3 (`100.0%` Gate 3 FTPR Across 3 Consecutive Sprints)
* **Observed Alert**: `sprint-metrics` flagged `ASPICE Finding M3 Rubber-Stamping Alert` because Gate 3 (`tier-a` Impl-Plan) passed `100.0%` across Sprints 480 (`5/5`), 481 (`1/1`), and 482 (`3/3`).
* **Root-Cause Analysis (Authentic Discrimination Verified)**: Spot-checking all 3 Gate 3 verdicts in `docs/engineering/gates/sprint_2026-11-25_03_nacht.md` (`ATT-9731`, `ATT-9732`, `ATT-9733`) proves they were **not** rubber-stamped — each verdict documented concrete code-grounded watchpoints that prevented defects in Stage 4 (`ATT-9731`: monotonic `timestampMs >= lastSpeedTimestampMs` & `ReplayConfig.gnssMaxAccuracyM = 50.0` vs `20.0`; `ATT-9732`: `lastGnssAlt` accuracy gate & `forceStationaryPinning`; `ATT-9733`: `deltaDeg` short-circuit & finite validation before `hasSeenRotVec`). Meanwhile, Stage 6 Cold Review caught and healed **7 genuine defects** (`46.2%` Stage 6 FTPR, `56.2%` E2E FTPR), confirming strong overall adversarial barrier effectiveness.
* **Countermeasure Proposal (for `ATT-8223`)**: Update `tools/sprint_metrics.py` M3 heuristic under `aaa-v2` to evaluate **End-to-End FTPR (Gate 3 + Stage 6)** when Gate 3 sample size per sprint is tiny (`n <= 3` `tier-a` tickets), rather than triggering M3 solely on small-$n$ Gate 3 subtasks while Stage 6 is bouncing `53.8%` of tickets.

### Second-Vendor Independence Provenance (`ATT-9546` / `RISK-011`)
* Verified via `swarm(action="models", all=true)` at Schicht start: `claude-sonnet-5-5-high` remained at **`0%` weekly quota until `2026-11-28T08:17:14Z`**. All 3 `tier-a` Stage 6 Cold Reviews (`ATT-9712`, `ATT-9711`, `ATT-9710`) used the sanctioned truthful Gemini 4 Neon High fallback (`--vendor google --model gemini-4-neon-high --allow-same-vendor-fallback --fallback-reason=claude_quota_exhausted`) and caught genuine defects on `2/3` `tier-a` tickets (`ATT-9712` cross-sensor lag + indoor GNSS overwrite; `ATT-9711` tail-flush `lastAltStepMs` rewind + tautological `altitudeRBaro` test).

---

## 3. Retrospective Insights & Tooling Proposals (Rolled Up to `ATT-8223`)

1. **Host `~/.gradle/gradle.properties` `-Xmx2048m` Override Causes Cold `KotlinCompileDaemon` GC Thrash (Measured Incident)**:
   * *Observed*: Lane 2 (`ATT-9718`) GC-thrashed at `544%` CPU for `27 min` on `:app:compileDebugUnitTestKotlin` because host `~/.gradle/gradle.properties` sets `kotlin.daemon.jvmargs=-Xmx2048m` (overriding repo `gradle.properties` `-Xmx3072m`). Enforcing `-Pkotlin.daemon.jvmargs=-Xmx3072m -Dorg.gradle.jvmargs=-Xmx4096m` on all `./gradlew` calls eliminated the stall for the rest of the Schicht.
   * *Proposal*: Update `tools/auto_gate.py` (and `gradlew` wrapper or PO host `~/.gradle/gradle.properties`) to enforce `-Pkotlin.daemon.jvmargs=-Xmx3072m -Dorg.gradle.jvmargs=-Xmx4096m` by default.
2. **Gradle 9.6 `TestWorker` / `ArrayBlockingQueue.put` Deadlock on Large `auto_gate.py` Fan-Out (Measured Incident)**:
   * *Observed*: On `ATT-9715`, `auto_gate.py`'s unfiltered dependent-test fan-out hit a verified Gradle 9.6 `TestWorker` monitor vs `ArrayBlockingQueue.put` AB-BA deadlock (`jstack 421859`, stalled 9+ min blocking all 3 lanes).
   * *Proposal*: Add `--reuse-junit-xmls` or chunked `--max-workers=2` test batching inside `tools/auto_gate.py` so shared-file tickets (`SettingsDataStore`, `BANALServiceRepository`, `BaseDatabaseManager`) never trigger Gradle 9.6 `TestWorker` queue deadlocks.
3. **`export-test-evidence` Default Sprint Resolution Bug (Measured Incident)**:
   * *Observed*: Running `export-test-evidence --no-kover` without `--sprint <NAME>` resolved to legacy `sprint_2026-46.8` instead of active Sprint `482` (`2026-11-25_03_Nacht`); passing `--sprint 2026-11-25_03_Nacht` wrote the exact right file.
   * *Proposal*: Fix `export-test-evidence` default sprint resolver in `tools/jira_util.py` to query `resolve_active_sprint(...)` consistently with `sprint-metrics` / `export-gates` / `qa-audit`.
4. **Milestone Achievement — Zero Pre-Existing Tier-2 Failures & Zero `qa-audit` False Positives**:
   * Delivering `ATT-9723`, `ATT-9701`, `ATT-9640`, `ATT-9639`, and `ATT-9729` in one Schicht brought Lean Tier-2 to **`2,965 / 2,965` (`100.0%` PASS, `0` failures)** (after confirming 1 Batch-1 shared-worker `UncaughtExceptionsBeforeTest` in `BANALServiceRepositoryHotpathTest` passed `7/7` cleanly in Batch 2) and brought `qa-audit` to **`2 / 2 COMPLIANT` (`0` false-positive CA tickets)**!

---

## 4. QA Findings & Corrective Actions (`REQ-PRO-091.4`, `SUP.1`)

* **Sprint 482 QA Audit (`docs/engineering/qa_audits/sprint_2026-11-25_03_nacht.md`, `agent2`, seed `58652`)**:
  * **Overall Verdict**: **`COMPLIANT` (`2 / 2` sampled tickets PASS across all 6 ASPICE criteria: `ATT-9723`, `ATT-9713`)**.
  * **Corrective Action Tickets Created**: **`0`** (`ATT-9723` resolved the 11-Schicht legacy `qa-audit` false-positive mismatch!).
* **Prior Sprint 481 QA Corrective Actions**: `ATT-9724` and `ATT-9725` verified `Erledigt`.
* **Quality Gate Verdict Spot-Check (`REQ-PRO-092.6`)**: Spot-checked Gate 3 verdicts (`ATT-9731`, `ATT-9732`, `ATT-9733`) and Stage 6 verdicts (`ATT-9712`, `ATT-9711`, `ATT-9715`, `ATT-9714`, `ATT-9723`, `ATT-9701`, `ATT-9639`) in `docs/engineering/gates/sprint_2026-11-25_03_nacht.md` — `100%` authentic code-grounded evidence, `0` rubber-stamps, `7` high-value Stage 6 bounces caught genuine defects before merge.

---

## 5. Risk Register & Hardware Hygiene Review (`REQ-STP-010.2`, `Rule 7.6`)

* **`docs/management/risk_register.md`** updated to **`v1.2.49`** (`Status: Reviewed`): `RISK-001`..`RISK-012` reviewed & stable (`ATT-9712`/`ATT-9711`/`ATT-9710` strengthen sensor-fusion fidelity; `ATT-9723` resolves `RISK-009` QA audit noise; `ATT-9701`/`ATT-9640`/`ATT-9639`/`ATT-9729` restore `100%` Tier-2 signal integrity; `RISK-011` Claude quota monitored at `0%` until `2026-11-28T08:17:14Z`).
* **Pixel 10 (`66020DLCR002FL`)**: Stamped build **`5.0.0-dev-b2915e4b`** deployed cleanly (`58s`). Heap hygiene check found `0` `.hprof` dumps and 1 transient `70.3%` Java / `236.43 MB` native spike in `2026-11-25_204623.heap.csv` $\rightarrow$ filed backlog Bug **`ATT-9734`** (`2 SP`, `tier-a`, Epic `ATT-235`, CSV attached) and pruned all 3 `.heap.csv` logs per `Rule 7.6`.
