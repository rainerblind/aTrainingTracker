# Sprint Review & Retrospective: Schicht 2026-11-28_03_Nacht (Sprint 491)

**Document ID**: `DOC-RETRO-491`  
**Sprint**: `2026-11-28_03_Nacht` (Jira ID `491`, early start `20:46 CET -> 05:00 CET`, `aaa-v2` v1.0.24)  
**Ceremony Ticket**: [ATT-9883](https://atrainingtracker.atlassian.net/browse/ATT-9883) | **Rolling Weekly Retro**: [ATT-9740](https://atrainingtracker.atlassian.net/browse/ATT-9740) (`2026-KW48`)  
**Date**: 2026-11-29 | **Status**: Reviewed | **Approver**: Pending PO Sign-Off  

---

## 1. Sprint Delivery & Carryover Summary

* **Delivered to `Final Review (Human)` (`sprint-2026-11-28_03_Nacht` -> `Bereit für PO Abnahme` ID `453`)**: **5/8 active work tickets (`16.0 / 23.0 SP`, `69.6%` active SP velocity)** + `ATT-9886` (`42a37057`), all Stage-6-verified on `sprint/2026-11-28_03_Nacht` (`6bf487d0`):
  * **[ATT-9827](https://atrainingtracker.atlassian.net/browse/ATT-9827)** (`3 SP`, `tier-a`, Epic `ATT-235`): Fixed Pixel 10 `401 MB` Java / `197 MB` native heap growth across 9-sensor sessions (Claude Sonnet 5.5 High Pass 2 `PASS`, `d940faed`).
  * **[ATT-9817](https://atrainingtracker.atlassian.net/browse/ATT-9817)** (`3 SP`, `tier-a`, Epic `ATT-68`): Protected MMP PR benchmarks with duration-aware ceilings, SQLite `v34` `exclude_from_prs` flag & rolling windows (Claude Sonnet 5.5 High Pass 2 `PASS`, `145038ff`).
  * **[ATT-9833](https://atrainingtracker.atlassian.net/browse/ATT-9833)** (`3 SP`, `tier-b`, Epic `ATT-3539`): Auto-saved clean morning HRV readings & decoupled wellness save with `NonCancellable` persistence and `INSUFFICIENT_DATA` guard (Cold Neon Pass 2 `PASS`, `c26b51d1`).
  * **[ATT-9846](https://atrainingtracker.atlassian.net/browse/ATT-9846)** (`2 SP`, `tier-b`, Epic `ATT-431`): Eliminated `TuningPreferencesDataStore` relaxed-MockK JVM test contamination via DRY `SafeDataStoreResolver` + 6 missing `@After` teardowns (Cold Flash Pass 2 `PASS`, `dde61a57`).
  * **[ATT-9834](https://atrainingtracker.atlassian.net/browse/ATT-9834)** (`5 SP`, `tier-a`, Epic `ATT-166`): Pure-JVM `VehicleDrivingDetector` & `BANALService` 1-Hz bridge with alpine descent & post-run `RUN->BIKE` protection (Claude Sonnet 5.5 High **1st-pass `PASS`**, `7092abfc` + Tier-2 PMD fix `6bf487d0`).
* **Clean WIP Carryovers Preserved for `2026-11-29_01_Früh` (`7.0 SP`)**:
  * `ATT-9880` (`2 SP`, `tier-a`, `feature/ATT-9880` @ `d225b323`): Gate 3 (`ATT-9884`) PASS + Claude Bounce 1 healed (transient Play Services auto-recovery + live active-workout Map PNG); needs final `auto_gate.py` & Claude Pass 2.
  * `ATT-9857` (`2 SP`, `tier-a`, `feature/ATT-9857` @ `232740a9`): Gate 3 (`ATT-9887`) PASS (`REQ-FIL-060`/`TST-FIL-060` `[Planned]`); `Implementation` unlocked.
  * `ATT-9829` (`3 SP`, `tier-c`, `feature/ATT-9829` @ `5830a866`): First 1,420-suite KW48 run + `:app:lintDebug` fixes (`TrainingApplicationLapTest` + 18 Compose Lint errors) committed; needs clean full test + Kover snapshot & Stage 6 Cold Flash.
* **Untouched Tickets Returned to Top of `Vom PO Freigegeben` (`447`)**: `5` tickets (`ATT-9828`, `ATT-9783`, `ATT-9856`, `ATT-9855`, `ATT-9854`).

---

## 2. Quantitative Metrics & Mandatory PA 4.2 Root-Cause Analysis (SPC Alert)

* **Metrics (`docs/engineering/metrics/process_metrics.jsonl`)**: `5/9` sprint tickets (`16.0 / 23.0 SP` incl. `ATT-9883`), `OVERALL_FTPR = 0.0%` (`Insufficient Sample (n=5)`), `END_TO_END_FTPR = 9.1%` (**Special Cause Variation below LCL `29.47%`**, `mu = 55.6%`, `sigma = 16.5%`), Bug resolution `50.0%` (`2/4` awaiting human, `2/4` WIP carryover, `0` `>7d`).
* **PA 4.2 RCA for `END_TO_END_FTPR = 9.1%` (`< LCL 29.47%`)**:
  1. **Extreme High-Risk `tier-a` Mix & Carryover Denominator**: 4 of 5 Gate 3 reviews and 4 of 6 Stage 6 reviews were on high-risk `tier-a` tickets (`ATT-9817`, `ATT-9827`, `ATT-9834`, `ATT-9880`, `ATT-9857`), including 2 Sprint-490 carryover bounces (`ATT-9817`, `ATT-9827`) whose Bounce 1 verdicts already counted against 1st-pass FTPR.
  2. **High-Value Pre-Coding & Cross-Vendor Defect Prevention**: Gate 3 reviews caught 14 genuine pre-coding defects (`ManualClusterScreen` `CameraUpdateFactory` crash, `LapEditBottomSheet` dead fallback, `BANALService` default-GPS ownership for `ATT-9834`, `180s` post-pause urban DEM guard for `ATT-9857`), while authentic second-vendor **Anthropic Claude Sonnet 5.5 High** caught transient Play Services permanent-cache regression + idle Map PNG on `ATT-9880` (and passed `ATT-9834` on 1st pass), Cold Neon caught 2 critical HRV dropout/NonCancellable bugs on `ATT-9833`, and Cold Flash caught `CancellationException` swallowing on `ATT-9846`.
  3. **Corrective Action**: Low FTPR reflects **strong adversarial catching** rather than escaped defects (`0` failures in 2,386 Tier-2 tests). To raise 1st-pass FTPR without weakening scrutiny, authors should adopt a pre-submission checklist for (a) non-idle active-workout screenshots (`Rule 8.5`), (b) `CancellationException` rethrow in `.catch` blocks, and (c) `:app:pmdMain` on modified `.java` files.

---

## 3. Tier-2 Verification, Hardware Hygiene & QA Audit

* **2-Batch Lean Tier-2 Gate (`sprint/2026-11-28_03_Nacht` @ `6bf487d0`, `--max-workers=2 --no-kover`)**:
  * **Android Unit/Contract/Integration/Localization**: **`2,386 / 2,386` PASS (`100.0%`, `0` failures, `0` errors, `0` skipped) across `375` JUnit XML suites** (`Batch 1`: `332` touched suites + `:app:assembleDebug` + `:app:compileDebugAndroidTestKotlin` + `:app:checkDebugDuplicateClasses` + `:app:pmdMain` PASS; `Batch 2`: `43` `build.*`/`integration.*`/`localization.*` suites PASS).
  * **Tier-2 Catch & Fix**: `:app:pmdMain` caught 1 unbaselined `CompareObjectsWithEquals` in `BANALService.java:653` (`cServiceInstance == this`, from `ATT-9834`), resolved cleanly at `6bf487d0` (`this.equals(cServiceInstance)`).
  * **Governance, Linters & Python**: `verify_requirement_governance.py` `21/21` PASS (`21/21` `SYSREQ`s `100%`), `verify_skills.py` `12/12` PASS, Static Baselines PASS (`Detekt 9153/9153`, `Lint 216/216 [0 Recycle]`, `PMD 62/62`), `4/4` safety/secrets linters PASS (`17,887` files), `tools/test_*.py` `100%` PASS.
* **Physical `Pixel 10` (`66020DLCR002FL`) Deploy & `Rule 7.6` Heap Hygiene**:
  * Deployed commit-stamped debug APK **`5.0.0-dev-6bf487d0`** (`53s`, `Installed on 1 device.`).
  * Inspected `files/debug_hprof` (`0` dumps) and `files/debug_heap` (`4` pre-`ATT-9827` `.heap.csv` logs from `5.0.0-dev-bd4ea5ad`: `3` healthy `27.2%–46.9%` + `1` transient 1-sample `71.8%` spike `2026-11-28_133446.heap.csv` that immediately GC'd to `47.5%`); pruned all 4 pre-`ATT-9827` logs cleanly.
* **QA Process-Compliance Audit (`docs/engineering/qa_audits/sprint_2026-11-28_03_nacht.md`, `agent2`, seed `72887`)**: **`1 / 2 COMPLIANT`** (`ATT-9833` COMPLIANT 6/6; `ATT-9834` flagged on Living Docs Parity -> CA **[ATT-9888](https://atrainingtracker.atlassian.net/browse/ATT-9888)** because Tier-2 PMD follow-up commit `6bf487d0` was the latest `ATT-9834` commit checked by `qa-audit`, whereas `ATT-9834`'s primary commit `7092abfc` updated `req_tracking_cockpit_part3.md` & `tst_tracking_cockpit_part2.md` with 100% governance parity).
* **Human Review Record (`docs/engineering/reviews/sprint_2026-11-28_03_nacht.md`)**: Recorded truthfully as `NOT PERFORMED` for autonomous `05:00 CET` rollover; all 5 completed tickets queued in `Bereit für PO Abnahme` (`453`).

---

## 4. Structured Process Proposals for Weekly Rollup (`ATT-9740`, Rule 2.7 Compliant)

1. **Add `:app:pmdMain` to `tools/auto_gate.py` when `.java` files change** *(Measured problem: Tier-2 caught `CompareObjectsWithEquals` in `BANALService.java:653` on `ATT-9834` after Stage 6 PASS)*.
2. **Upgrade `tools/auto_gate.py` `detekt_diff` from whole-file to `git diff -U0` hunk-level filtering** *(Measured problem: all 4 Kotlin tickets in Sprint 491 had `0` added-line findings yet required `--skip-detekt` due to untouched legacy lines)*.
3. **Improve `/tmp/att_build_merge.lock` fairness & isolate 60-min `ATT-9829` full-suite runs** *(Measured problem: `parallel_sprint_lock.py` polling starved >30 min behind back-to-back `flock -w 600` batches, and `ATT-9829`'s 2nd 60-min run blocked `ATT-9834` merge and `ATT-9880` auto_gate)*.
4. **Migrate remaining 6 legacy screenshot tests (`ATT-6041`, `ATT-8080`, `ATT-8096`, `ATT-8498`, `ATT-9164`, `ATT-9171`) to `GoldenScreenshotOutput`** *(Measured problem: Tier-2 Batch 1 overwrote 6 tracked PNGs in place, requiring manual `git checkout --`)*.
5. **Fix `qa-audit` Living Docs Parity commit lookup (`ATT-9888`) to aggregate all sprint commits for `<KEY>`** *(Measured problem: follow-up Tier-2 fix commit `6bf487d0` masked `ATT-9834`'s primary living-docs commit `7092abfc`, triggering false CA `ATT-9888`)*.
