# Sprint Review & Retrospective: Schicht 2026-11-27_01_Früh (ATT-9784)

**Document ID**: `DOC-RET-ATT-9784`  
**Sprint / Schicht**: `2026-11-27_01_Früh` (Jira ID `486`, `05:00–15:00 CET`)  
**Date**: 2026-11-27  
**Author**: Schicht Coordinator (`ATT-9784`, `aaa-v2` v1.0.24, 3 Parallel Lanes)  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  

---

## 1. Delivery Summary & Story Point Velocity (`REQ-PRO-029`)

| Metric | Planned / Active | Completed (`Final Review (Human)`) | WIP Carryover | Returned Untouched (`447`) |
| :--- | :---: | :---: | :---: | :---: |
| **Work Tickets** | 17 active (+3 untouched) | **15** (`88.2%` active; Jira metrics counts `16/18` incl. unmerged Stage-6-ready `ATT-9791`) | **2** (`ATT-9791`, `ATT-9788`) | **3** (`ATT-9523`, `ATT-9790`, `ATT-9789`) |
| **Story Points (SP)** | 45.0 active (+8.0 untouched) | **41.0 SP** (`91.1%` active; Jira metrics reports `43.0 SP` incl. `ATT-9791`) | **4.0 SP** (`2+2 SP`) | **8.0 SP** (`3+2+3 SP`) |
| **Tier Mix (Delivered)** | `4× tier-a`, `10× tier-b`, `3× tier-c` | **`3× tier-a`, `9× tier-b`, `3× tier-c`** | `1× tier-a`, `1× tier-b` | `1× tier-a`, `1× tier-b`, `1× tier-c` |

### Delivered Tickets (`sprint/2026-11-27_01_Früh` @ `c720baee` -> `Bereit für PO Abnahme` ID `453`)
1. **`ATT-9778`** (`8 SP`, `tier-a`, `ATT-281`, WIP carryover) — Merge missing sensor streams and RR intervals on duplicate workout import (Stage 6 Bounce 1 caught & healed -> Pass 2, `ea7357ad`).
2. **`ATT-9771`** (`5 SP`, `tier-b`, `ATT-8171`) — Dynamic worldwide Mapsforge v5 catalog, country grouping, alphabetical sort & location/locale-first (Stage 6 Pass 2, `82e7c9a0`).
3. **`ATT-9767`** (`2 SP`, `tier-b`, `ATT-9625`) — Intuitive LTHR/LT1/LT2 grid order, decoupled threshold markers & 9-locale info text (Stage 6 Pass 2, `0c0c8d6f`).
4. **`ATT-9764`** (`1 SP`, `tier-b`, `ATT-5908`) — Re-evaluate Morning Check CTA visibility on resume and across cutoff hour (Stage 6 Pass 1, `42b75147`).
5. **`ATT-9795`** (`3 SP`, `tier-c`, `ATT-1286`) — Full bidirectional radar light control & visual mode display in `tools/replay_workout.py` (Stage 6 Pass 1, `88114340`).
6. **`ATT-9800`** (`2 SP`, `tier-b`, `ATT-232`) — Guarded `--as coordinator close-retro <KEY>`, `ensure-retro` bare-title normalization, and anchored ceremony retro helpers (Stage 6 Pass 1, `9cf68ff3`; validated immediately in this closeout!).
7. **`ATT-9770`** (`3 SP`, `tier-a`, `severity-major`, `ATT-8171`, Gate 3 `ATT-9801` Rev 2 PASS) — Preserve partial offline map downloads & resume via HTTP Range `206` with foreground WorkManager `dataSync` (Stage 6 Pass 2, `86394c98`; completes Epic `ATT-8171`).
8. **`ATT-9797`** (`1 SP`, `tier-b`, `ATT-3539`) — Minimum beat-count warmup gate (`>= 20` beats, `>= 2` artifacts) for live `MorningHrvCheckViewModel` high-artifact warning (Stage 6 Pass 2, `a244e7b6`).
9. **`ATT-9637`** (`3 SP`, `tier-a`, `ATT-355`, Gate 3 `ATT-9802` Rev 2 PASS) — SupporterScreen Silver-first ordering & Play Billing `9.1.0` 30-day free trial offer (Stage 6 Pass 1, `8438cfc1`).
10. **`ATT-9495`** (`1 SP`, `tier-c`, `severity-major`, `ATT-9494`) — Harden `generate_release_verification_summary.py` QA sign-off parser (`[AWAITING]`/`[PENDING]`), `SWER-05` release gate, and regenerate `V5.0.0/verification_summary.md` (Stage 6 Pass 3, `d5f91324`).
11. **`ATT-9500`** (`2 SP`, `tier-c`, `ATT-9494`) — Harden `baseline_manager.py` manifest against FAIL governance / `NONE` evidence, add detached-HEAD guard to `qa-audit`/`sprint-metrics`, standardize Jira URL (Stage 6 Pass 1, `db87df34`).
12. **`ATT-9799`** (`2 SP`, `tier-b`, `ATT-355`) — Unify destructive Delete confirmation buttons in red across 21 entry points / 15 files via `AppDialogActions.DestructiveConfirmButton` (Stage 6 Pass 1, `a15b528a`; completes Epic `ATT-355`).
13. **`ATT-9796`** (`2 SP`, `tier-b`, `ATT-3539`) — Track optional alcohol portion count (`1/2/3/4+`) alongside Alcohol HRV context tag (Stage 6 Pass 2, `0c658aff`; completes Epic `ATT-3539`).
14. **`ATT-9503`** (`3 SP`, `tier-b`, `ATT-9494`) — Wire PMD static analysis for 104 legacy `.java` files (`app/pmd-baseline.xml` = `62` with conditional Gradle input caching fix), raise Kover floors (`70%/50%`), and burn down Detekt baseline `-356` (`9,509 -> 9,153`) (Stage 6 Pass 2, `3a2dadf9`).
15. **`ATT-9520`** (`3 SP`, `tier-b`, `severity-major`, `ATT-9494`) — Specify and execute real `SYS.4` APK integration verification across all 6 system interfaces (`SYS-IF-01..06`, `6/6 PASS` on `emulator-5554`, `executes_android_app=true`, `logcat_clean=true`), unify `SYS-INT-001..006` vs `SIM-*`, and re-ground all 21 `SYSREQ` Verification Methods (Stage 6 Pass 3, `c720baee`).

### Preserved WIP Carryover & Untouched Queue Returns
* **Clean WIP Carryovers (for `2026-11-27_02_Spät`)**:
  1. **`ATT-9791`** (`2 SP`, `tier-b`, `ATT-176`, status `Final Review (Agent)`) — Bounce 1 healed on preserved **`feature/ATT-9791`** @ `0db4e9ee` (`674/674` `auto_gate.py PASS` across `111` XML suites, ready for immediate Stage 6 Pass 2 Cold Review).
  2. **`ATT-9788`** (`2 SP`, `tier-a`, `ATT-235`, status `Test`, Gate 3 `ATT-9803` `Erledigt`) — Stage 4–5 implementation, live `emulator-5554` SQLite `0`-duplicate/skip verification, and `DeviceDataRepositoryEquipmentSyncTest` DataStore test isolation committed on preserved **`feature/ATT-9788`** @ `d7b56713` (ready for final `auto_gate.py` bundle + Stage 6 Cold Review).
* **Untouched Returns (`return-unstarted 486`)**: `ATT-9523` (`3 SP`), `ATT-9790` (`2 SP`), `ATT-9789` (`3 SP`) returned cleanly to top of `Vom PO Freigegeben` (`447`).

---

## 2. Quantitative Sprint Scorecard (`PA 4.1 & PA 4.2`) & Tier-2 Gate

| Indicator | Value | SPC Band (16-Sprint Window) | Status |
| :--- | :---: | :---: | :---: |
| **Delivered Tickets / SP** | **15 merged / 41.0 SP** (`sprint-metrics`: `16/18`, `43.0 SP` incl. `ATT-9791`) | `[3.85, 16.02]` / `[9.18, 35.32]` | **Record Velocity (+1.6σ / +2.9σ)** |
| **Gate 3 FTPR (`tier-a`, `OVERALL_FTPR`)** | **0.0%** (`0/4`: `ATT-9781`, `ATT-9801`, `ATT-9802`, `ATT-9803`) | `[20.85%, 100.0%]` | **⚠️ PA 4.2 Special Cause (RCA below)** |
| **Stage 6 Cold Review FTPR** | **37.5%** (`6/16` 1st-pass; `10` adversarial bounces healed) | — | **High Adversarial Defect Catch** |
| **End-to-End FTPR (Gates 1–6)** | **30.0%** | — | **Monitored** |
| **SUP.9 Bug Resolution** | **75.0%** (`3/4` awaiting human, `1` WIP `ATT-9788`, `0` `>7d`) | — | **Healthy** (`avg age 0.4d`) |
| **Static Baselines (`SWE.4`)** | Detekt **`9,153 / 9,153` (`-356`)** · Lint **`216 / 216`** (`0` Recycle) · PMD **`62 / 62`** (NEW) | All ceilings enforced | **PASS** |
| **Lean Tier-2 Gate (2-Batch)** | **Batch 1 + Batch 2 `BUILD SUCCESSFUL` (`0` fail / `0` err / `0` skip; Batch 2 `314/314` across `41` XMLs)** | `:app:assembleDebug`, `:app:compileDebugAndroidTestKotlin`, `:app:checkDebugDuplicateClasses`, `:app:pmdMain` | **PASS** |
| **Governance / Skills / Linters** | Governance `21/21` · Skills `12/12` · Secrets `15,903` files · `ANT-Android-SDKs` `160000` | Exit `0` | **PASS** |
| **Python Tooling (`tools/test_*.py`)** | `654 / 655` tools (`1` pre-existing `ATT-9607` `REQ-DAT-049`) + `64 / 64` `hoechstmass` | `0` Schicht regressions | **PASS** |
| **Physical `Pixel 10` Deploy (`Rule 7.6`)** | Unplugged at `15:00 CET` closeout (`emulator-5554` only) | Best-effort deferred cleanly | **DEFERRED** |
| **Ceremony 2 Human Review (`Rule 1.3`)** | `SKIPPED` (autonomous `15:00 CET` Schichtwechsel -> `453`) | Logged truthfully in `reviews/` | **DOCUMENTED** |

* **Second-Vendor Provenance (`RISK-011` / `ATT-9546`)**: `swarm(models)` verified `claude-sonnet-5-5-high` at `0%` weekly quota until `2026-11-28T08:17:14Z`; all 3 delivered `tier-a` Stage 6 Cold Reviews (`ATT-9778`, `ATT-9770`, `ATT-9637`) used the sanctioned truthful `gemini-4-neon-high` fallback (`--allow-same-vendor-fallback --fallback-reason=claude_quota_exhausted`).
* **PA 4.2 Special Cause Variation RCA (`OVERALL_FTPR = 0.0% < LCL 20.85%`)**:
  * **Root Cause**: Under Lean AAA v2 (`ATT-9543`), Gate 1, Gate 2, Gate 4, and Gate 5 subtasks were retired (`0` subtasks), leaving **exclusively high-risk `tier-a` Gate 3 (`Impl-Plan`)** subtasks in the `OVERALL_FTPR` denominator (`N = 4`: `ATT-9781`, `ATT-9801`, `ATT-9802`, `ATT-9803`). Every single one of those 4 Gate 3 reviews legitimately caught major pre-coding architectural/concurrency defects (e.g., `ATT-9803` caught Android deep-sleep `CLOCK_BOOTTIME` vs `CLOCK_MONOTONIC` permanent UTC drift, 3 teardown/concurrency races, and `TrackerService.java` LoC headroom; `ATT-9801` caught WorkManager `dataSync` FGS & HTTP Range `206` races; `ATT-9802` caught Play Billing `9.1.0` trial offer eligibility; `ATT-9781` caught `FitWorkoutParser` UTC & cluster metadata overwrite). The SPC control band (`mu=63.4%`, `LCL=20.85%`) is still calibrated against 16 historical sprints that included ~40 routine Gate 1–5 subtasks per sprint, creating a small-$n$ (`N=4`) regime-shift alert even though Gate 3 performed exactly as designed.
  * **Countermeasure**: (1) Recalibrate `OVERALL_FTPR` SPC baseline post-`ATT-9543` (`aaa-v2` regime) or report small-$n$ confidence bands when `N < 10`, and (2) add a concise pre-Gate-3 `tier-a` checklist (sleep/monotonic clocks, shutdown ordering, LoC caps, doc version headers) to `.agents/skills/stage3-impl-plan/SKILL.md` via a PO-approved ticket.

---

## 3. Retrospective Insights & Process/Tooling Proposals (Rule 2.7 Compliant)

### What Worked Exceptionally Well
1. **Record Single-Schicht Delivery (`15` Tickets / `41.0 SP`) + Major ASPICE/Audit Milestones**: Completed Epics `ATT-8171` (Offline Maps), `ATT-355` (Global UI/Billing), and `ATT-3539` (HRV), plus four major `ATT-9494` ASPICE remediation items (`ATT-9495`, `ATT-9500`, `ATT-9503` PMD/Kover/Detekt `-356`, and `ATT-9520` real `6/6` APK `SYS.4` integration verification on `emulator-5554`).
2. **Adversarial Gate 3 & Stage 6 Caught High-Impact Real Defects**: Gate 3 (`ATT-9803`) prevented deep-sleep UTC drift in `ClockDevice`; Stage 6 caught real Gradle `pmdMain` baseline cache-bypass (`ATT-9503`), `generate_release_verification_summary.py` simulator-only label bug + vacuous `SYS-INT-006` credential check + fail-open `logcat` (`ATT-9520`), collateral PNG overwrites + duplicate alcohol token bug (`ATT-9796`), and `learnFromWorkout` missing altitude-bounds forwarding (`ATT-9791`).
3. **Smooth Mid-Sprint PO Intervention & New Tooling Validated Live**: Cleanly handled the `08:18–08:53 CET` PO queue intervention with zero leaked work, and immediately validated `ATT-9800` (`close-retro ATT-9784`), `ATT-9500` (hardened `baseline_manager.py`), and `ATT-9503` (`:app:pmdMain` + `check_static_analysis_baselines.py --require-pmd`) in this very Ceremony 2 closeout.

### Structured Proposals for Weekly PO Review (`ATT-8223`)
1. **Proposal 1 — Systemic `TuningPreferencesDataStore` Test-Isolation Sweep (Measured Problem: Blocked `auto_gate.py` on Both `ATT-9791` & `ATT-9788`)**: Both `RoutesRepositorySyncTest` (`ATT-9791`) and `DeviceDataRepositoryEquipmentSyncTest` (`ATT-9788`, introduced in `ATT-8113`) instantiated `TuningPreferencesDataStore` against a relaxed MockK `Context` (`filesDir = File(path=null)`), leaking an uncaught `Dispatchers.Default` NPE into later `runTest` suites on the same Gradle worker. Recommend a 1–2 SP `tier-b` hygiene ticket to (a) add `.catch` / safe test fallback in `TuningPreferencesDataStore.init` and (b) sweep all unit tests for missing `TuningPreferencesDataStore.setInstanceForTesting` teardown.
2. **Proposal 2 — Recalibrate PA 4.2 `OVERALL_FTPR` SPC Regime for `aaa-v2` Small-$n$ Gate 3 (`N=4`)**: Update `tools/jira_util.py` `sprint-metrics` to suppress or tag small-$n$ (`N < 8`) `OVERALL_FTPR` SPC alerts after the `ATT-9543` `aaa-v2` transition (and exclude unmerged `Final Review (Agent)` WIP tickets from `COMPLETED_TICKETS`/`COMPLETED_SP` so Jira metrics match merged `Final Review (Human)` throughput 1:1).
3. **Proposal 3 — Classify Pre-Existing `ATT-9607` `REQ-DAT-049` (`654/655` Python Tests)**: Schedule a 1 SP `tier-c` ticket to add the missing `System-Refinement` (`SYSREQ-*`) tag on `REQ-DAT-049` so `tools/test_*.py` returns to `655/655` (`100%`).
4. **Proposal 4 — Stop `MorningHrvCheckScreenTest` From Mutating Tracked Legacy Walkthrough PNGs**: Running `MorningHrvCheckScreenTest` overwrites tracked `docs/engineering/walkthroughs/img/ATT-8846_morning_hrv_force_full.png` and `ATT-9177_morning_hrv_optical_ppi.png` in-place (causing Bounce 1 collateral diffs on `ATT-9796` and requiring `git checkout --` after Tier-2). Redirect test screenshot output to `app/build/outputs/` unless an explicit `-PupdateGoldenScreenshots=true` flag is passed.

---

## 4. QA Findings & Corrective Actions (`REQ-PRO-091.4`, `REQ-PRO-092.6`)

1. **Sprint QA Process-Compliance Audit (`docs/engineering/qa_audits/sprint_2026-11-27_01_früh.md`, `agent2`, seed `40308`)**:
   * **Overall Verdict**: **`COMPLIANT` (`2 / 2`: `ATT-9778` [`tier-a`], `ATT-9764` [`tier-b`]; `0` non-compliances, `0` corrective-action tickets created)** — **5th consecutive 100% compliant Schicht**.
2. **Open QA Corrective Actions & Multi-Sprint Escalation Check (`REQ-PRO-091.4`)**:
   * Prior audit (`sprint_2026-11-26_03_nacht.md`) had `0` open CAs; current audit has `0` open CAs. **No persistent QA non-conformance escalation triggered.**
3. **Quality Gate Verdict Spot-Check Audit (`REQ-PRO-092.6`)**:
   * Spot-checked Gate 3 (`ATT-9801`, `ATT-9802`, `ATT-9803`) and Stage 6 (`ATT-9503` Pass 1/2 incl. live PMD mutation check, `ATT-9520` Pass 1/2/3 incl. independent live `emulator-5554` APK `SYS.4` `6/6` run, `ATT-9796` Pass 1/2, `ATT-9791` Pass 1) verdicts across `36` exported records in `docs/engineering/gates/sprint_2026-11-27_01_früh.md`: `100%` cite concrete file:line code/test/emulator evidence with genuine adversarial defect catches (`0%` rubber-stamping / false-pass rate).
