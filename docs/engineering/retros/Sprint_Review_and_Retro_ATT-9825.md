# Sprint Review & Retrospective: Schicht 2026-11-27_03_Nacht (ATT-9825)

**Document ID**: `DOC-RET-ATT-9825`  
**Sprint / Schicht**: `2026-11-27_03_Nacht` (Jira ID `488`, `22:00–05:00 CET`)  
**Date**: 2026-11-28  
**Author**: Schicht Coordinator (`ATT-9825`, `aaa-v2` v1.0.24, 3 Parallel Lanes)  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  

---

## 1. Delivery Summary & Story Point Velocity (`REQ-PRO-029`)

| Metric | Planned / Active | Completed (`Final Review (Human)`) | WIP Carryover | Returned Untouched (`447`) |
| :--- | :---: | :---: | :---: | :---: |
| **Work Tickets** | 11 active (`0` untouched) | **10** (`90.9%` active; Jira metrics counts `10/12` incl. retro + WIP) | **1** (`ATT-9806`) | **0** |
| **Story Points (SP)** | 20.0 active | **18.0 SP** (`90.0%` active SP velocity) | **2.0 SP** (`2 SP`) | **0.0 SP** |
| **Tier Mix (Delivered)** | `1× tier-a`, `6× tier-b`, `4× tier-c` | **`1× tier-a`, `5× tier-b`, `4× tier-c`** | `1× tier-b` | `0` |

### Delivered Tickets (`sprint/2026-11-27_03_Nacht` @ `a60249a6` -> `Bereit für PO Abnahme` ID `453`)
1. **`ATT-9793`** (`1 SP`, `tier-c`, `ATT-5910`) — Grouped HR summary cards (`Ruhe-HF`, `Max-HF`, `LTHR`) above Power metrics (`FTP | W/kg`, `CP | W'`) and aligned Progression chips on `AthleteProfileScreen` Tab 0 -> Stage 6 **1st-pass PASS** (`b02deb14`).
2. **`ATT-9794`** (`1 SP`, `tier-c`, `ATT-5908`, WIP carryover) — Switched `WPrimeBatteryGaugeBar` fill from `resolveZoneStrokeContrast` (`Zone1StrokeLight`) to canonical `TTColor.Zone1..Zone5` (`#7FFF00` Chartreuse in Light mode) -> Stage 6 **1st-pass PASS** (`59633ef1`).
3. **`ATT-9792`** (`2 SP`, `tier-c`, `ATT-5910`, completes `ATT-5910` 2/2) — Moved `AthleteMmpCurveCard` out of Tab 0 into its own dedicated conditional `Power Curve (MMP)` / `Leistungskurve (MMP)` tab across all 9 locales with dynamic tab-identity preservation -> Stage 6 **1st-pass PASS** (`b3c0ebb9`).
4. **`ATT-9789`** (`3 SP`, `tier-a`, `severity-major`, `ATT-176`, Gate 3 `ATT-9826` Rev 2 PASS) — Extracted `WorkoutClusterReconciler` for authoritative centroid/`preview_paths` recomputation on move/unassign/delete/sport-change + single-flight `centroidRepairMutex` startup/refresh self-healing (`SP_KEY_LAST_CENTROID_PREVIEW_REPAIR`); Stage 6 Bounce 1 caught & healed `onWorkoutSportChanged()` `+1` `hitCount` inflation & empty `--skip-tests` XML bundle -> Pass 2 (`962f2d30` + Tier-2 fixture `a60249a6`).
5. **`ATT-9809`** (`1 SP`, `tier-c`, `ATT-355`) — Switched `AppDialogActions.DestructiveConfirmButton` from filled red `Button` to borderless red `TextButton` across Light/Dark/AMOLED and updated `docs/design_guidelines.md` §5.3 & `REQ-UI-2807` -> Stage 6 **1st-pass PASS** (`44ab00b9`).
6. **`ATT-9816`** (`3 SP`, `tier-b`, `severity-major`, `ATT-5908`) — Added `ElevationProfilePathSanitizer` + `88.dp` floating button clearance + `ElevationProfileZoomMath.resolveReadableDistanceStep` fixing double overlapping live elevation curves and clipped x-axis labels; Stage 6 Bounce 1 caught & healed `ProfileXAxisDomain.TIME` / trackless workout preservation & dropout+jitter recovery -> Pass 2 (`00a37464`).
7. **`ATT-9807`** (`1 SP`, `tier-b`, `ATT-9625`, completes `ATT-9625` 1/1) — Standardized `AeT (LT1)` & `LTHR (LT2)` labels across all 9 locales and kept `AeT (LT1)` collapsed by default unless stored -> Stage 6 **1st-pass PASS** (`c9723170`).
8. **`ATT-9798`** (`2 SP`, `tier-b`, `ATT-5908`, completes `ATT-5908` 3/3) — Added `hasWorkoutOnDate(localDate)` in `WorkoutSummariesDatabaseManager` / `WorkoutRepository` (`5,115 / 5,117` LoC), reactive `HrvReadinessRepository.readinessMutationEvents`, and immediate Start-screen Morning Check CTA hiding -> Stage 6 **1st-pass PASS** (`d1c8ddc0`).
9. **`ATT-9808`** (`2 SP`, `tier-b`, `ATT-355`, completes `ATT-355` 2/2) — Removed Trophy Vault card from `SupporterScreen`, moved *100% Free Core* card above plans, and refined 9-locale funding copy; Stage 6 Bounce 1 caught & healed `REQ-SPT-001` living-doc code-grounding contradiction -> Pass 2 (`f69af8ed`).
10. **`ATT-9822`** (`2 SP`, `tier-b`, `ATT-8171`) — Added capability-gated HiDPI `512×512` Mapsforge tiles (`density >= 2.0f && !isLowRamDevice && memoryClass >= 256 && totalMem >= 4 GiB`) with dynamic memory-bounded `ByteBoundedTileLruCache` (`4–16 MiB` vs `24–32 MiB`) and `trimMemory()` compliance -> Stage 6 **1st-pass PASS** (`cf79fec8`).

### Preserved WIP Carryover & Untouched Queue Returns
* **Clean WIP Carryover (for `2026-11-28_01_Früh`)**:
  1. **`ATT-9806`** (`2 SP`, `tier-b`, `ATT-8171`, status `Implementation`) — Offline Maps Catalog (collapsible user region, expanded/collapsed visual clarity, unloaded subfolder pre-expand subtitle across 9 locales + 2 test suites + `ATT-9806.md`) cleanly snapshot-committed on preserved **`feature/ATT-9806`** @ `1d09962c` (`15` files, `+1,023/-228` lines) prior to `kill_all`.
* **Untouched Returns (`return-unstarted 488`)**: `0` untouched tickets.

---

## 2. Quantitative Sprint Scorecard (`PA 4.1 & PA 4.2`) & Tier-2 Gate

| Indicator | Value | SPC Band (18-Sprint Window) | Status |
| :--- | :---: | :---: | :---: |
| **Delivered Tickets / SP** | **10 merged / 18.0 SP** (`90.9%` active tickets / `90.0%` active SP) | `[3.54, 16.69]` / `[6.44, 39.34]` | **In Statistical Control** |
| **Gate 3 FTPR (`tier-a`, `OVERALL_FTPR`)** | **0.0%** (`0/1`: single `tier-a` Gate 3 subtask `ATT-9826` on `ATT-9789` revised once -> Pass 2) | `[17.5%, 100.0%]` | **⚠️ PA 4.2 Small-$n$ Alert (RCA below)** |
| **Stage 6 Cold Review FTPR** | **70.0%** (`7/10` 1st-pass PASS; `3` high-value adversarial bounces healed) | — | **Strong Quality** |
| **End-to-End FTPR (Gates 1–6)** | **63.6%** | — | **Healthy** |
| **SUP.9 Bug Resolution** | **100.0%** (`2/2` Major bugs awaiting human, `0` open, `0` `>7d`) | — | **PASS** (`avg age 0.0d`) |
| **Static Baselines (`SWE.4`)** | Detekt **`9,153 / 9,153`** · Lint **`216 / 216`** (`0` Recycle) · PMD **`62 / 62`** | All ceilings enforced | **PASS** |
| **Lean Tier-2 Gate (2-Batch)** | **3,394 / 3,394 PASS (`100.0%`, `0` fail / `0` err / `0` skip) across `565` JUnit XML suites** (`Batch 1: 1,685/1,686` caught `ATT-9789` fixture -> fixed `a60249a6`; `Batch 2 + confirmation: 100% PASS`) | `:app:assembleDebug`, `:app:compileDebugAndroidTestKotlin`, `:app:checkDebugDuplicateClasses`, `:app:pmdMain` | **PASS** |
| **Governance / Skills / Linters** | Governance `21/21` · Skills `12/12` · Secrets `16,596` files · `3/3` safety linters · Python `tools/test_*.py` PASS · `ANT-Android-SDKs` `160000` | Exit `0` | **PASS** |
| **Physical `Pixel 10` Deploy & Heap Hygiene (`Rule 7.6`)** | Deployed **`5.0.0-dev-a60249a6`** (`66020DLCR002FL`, `49s`); triaged `401 MB` (`78.3%`) HPROF into **`ATT-9827`** (`tier-a`, `3 SP`, `ATT-235`) & pruned all 4 device heap files | `REQ-TST-004` & `REQ-STB-022.4` verified | **PASS** |
| **Ceremony 2 Human Review (`Rule 1.3`)** | `SKIPPED` (autonomous `05:00 CET` Schichtwechsel -> `453`) | Logged truthfully in `reviews/` | **DOCUMENTED** |

* **Second-Vendor Provenance (`RISK-011` / `ATT-9546`)**: `swarm(models)` verified `claude-sonnet-5-5-high` at `0%` weekly quota until `2026-11-28T08:17:14Z`; the sole `tier-a` Stage 6 Cold Review (`ATT-9789`) used the sanctioned truthful `gemini-4-neon-high` fallback (`--allow-same-vendor-fallback --fallback-reason=claude_quota_exhausted`).
* **PA 4.2 Special Cause Variation RCA (`OVERALL_FTPR = 0.0% < LCL 17.5%`)**:
  * **Root Cause**: Under Lean `aaa-v2` (`ATT-9543`), Gate 1–5 agent2 prose subtasks only exist for `tier-a` Gate 3 (`n = 1` subtask in Sprint 488: `ATT-9826` for `ATT-9789`). Because $n = 1$, a single high-value Gate 3 revision produces a binary `0.0%` sample point despite `70.0%` Stage 6 FTPR and `63.6%` E2E FTPR. Crucially, `ATT-9826`'s Revision caught 4 genuine pre-coding defects (`ATT-296` retention-pruned `hitCount` clobbering, `AtomicBoolean`/`lifecycleScope` startup heal race, `WorkoutClusterPreviewPersistenceTest` conflict, and `minAltCount`/`maxAltCount` denominator distortion), confirming healthy adversarial scrutiny rather than process degradation.
  * **Countermeasure**: Track `E2E FTPR (Gates 1–6)` (`63.6%`) alongside `Gate 3 FTPR` for small-$n$ `aaa-v2` Schichten (reinforcing weekly SPC recalibration proposal on `ATT-8223`).

---

## 3. Retrospective Insights & Process/Tooling Proposals (Rule 2.7 Compliant)

### What Worked Exceptionally Well
1. **High-Throughput 3-Lane Execution (`10` Tickets / `18.0 SP`, `70%` Stage 6 FTPR)**: Balanced `Flash` (routine `tier-b`/`tier-c` & routine Stage 6) + `Neon High` (complex `tier-a` & `Rule 8.5` graphical tasks) delivered 10 tickets cleanly across 6 disjoint Epics (`ATT-176`, `ATT-5910`, `ATT-5908`, `ATT-355`, `ATT-9625`, `ATT-8171`), completing 4 Epics' Sprint 488 queues 100%.
2. **Adversarial Stage 6 & Tier-2 Caught 4 Real Bugs Before Merge/Develop**: Stage 6 caught `ATT-9789` `onWorkoutSportChanged()` `+1` `hitCount` inflation, `ATT-9816` `ProfileXAxisDomain.TIME` / trackless workout collapse, and `ATT-9808` `REQ-SPT-001` code-grounding drift; Lean Tier-2 Batch 1 caught the missing `SP_KEY_LAST_CENTROID_PREVIEW_REPAIR` seed in `WorkoutClusterApexMigrationTest`, yielding a **`3,394 / 3,394` (`100.0%`)** green gate.
3. **Pixel 10 Heap Watchdog (`REQ-STB-022.4`) Caught a Genuine 401 MB Memory Anomaly**: Automated closeout inspection discovered `2026-11-27_200148_401MB.hprof` (`78.3%` Java heap + `197 MB` native across a 30-min 9-sensor session), filed structured `tier-a` Bug **`ATT-9827`** under `ATT-235` with attached CSVs, and cleaned device storage.

### Structured Proposals for Weekly PO Review (`ATT-8223`)
1. **Proposal 1 — Chunked Batching & Fan-Out Cap in `tools/auto_gate.py:353` (Measured Problem: `ATT-9794` 22-Min CodeCache Wedge, `ATT-9789` 190-Suite `1800s` `TimeoutExpired`, `ATT-9798` 239-Suite Fan-Out)**: Touching widely-referenced files (`Color.kt`, `WorkoutRepository.kt`, `MainActivityWithNavigation.kt`) causes `select_dependent_tests()` to pass `100–239` Android test classes into one single `./gradlew` subprocess with hardcoded `timeout=1800s`, exhausting the 49 MB default CodeCache or timing out and blocking all parallel lanes on `/tmp/att_build_merge.lock`. Propose adding chunked Gradle batching (`40–50` suites per call) or `--tests-file` / `--max-dependent-suites` cap to `tools/auto_gate.py`.
2. **Proposal 2 — Hard-Wire `-XX:ReservedCodeCacheSize=256m` into `app/build.gradle` `Test` Worker `jvmArgs` (Measured Problem: Daemon Env Inheritance Gap on `ATT-9794` / `ATT-9789`)**: Pre-existing Gradle daemons do not forward client `JAVA_TOOL_OPTIONS` into `GradleWorkerMain` (`-Xmx768m -XX:TieredStopAtLevel=1`), causing 49 MB CodeCache deadlocks until the daemon is manually restarted with `JAVA_TOOL_OPTIONS`. Adding `jvmArgs("-XX:ReservedCodeCacheSize=256m")` directly in `app/build.gradle` `testOptions.unitTests.all` permanently eliminates worker CodeCache hangs.
3. **Proposal 3 — Prioritize Already-Queued `ATT-9818` (`close_retro_ticket` `adf_to_text` `NameError`)**: Note `ATT-9818` (`1 SP`, `tier-c`, `ATT-232`) is already in `Vom PO Freigegeben` (`447`); if `close-retro ATT-9825` hits the `NameError` at closeout, log the fallback cleanly and prioritize `ATT-9818` in `01_Früh`.

---

## 4. QA Findings & Corrective Actions (`REQ-PRO-091.4`, `REQ-PRO-092.6`)

1. **Sprint QA Process-Compliance Audit (`docs/engineering/qa_audits/sprint_2026-11-27_03_nacht.md`, `agent2`, seed `58657`)**:
   * **Overall Verdict**: **`COMPLIANT` (`2 / 2`: `ATT-9794` [`tier-c`], `ATT-9816` [`tier-b`]; `0` non-compliances, `0` corrective-action tickets created)** — **7th consecutive 100% compliant Schicht**.
2. **Open QA Corrective Actions & Multi-Sprint Escalation Check (`REQ-PRO-091.4`)**:
   * Prior audit (`sprint_2026-11-27_02_spät.md`) had `0` open CAs; current audit has `0` open CAs. **No persistent QA non-conformance escalation triggered.**
3. **Quality Gate Verdict Spot-Check Audit (`REQ-PRO-092.6`)**:
   * Spot-checked Gate 3 (`ATT-9826` Rev 1/Pass 2) and Stage 6 (`ATT-9793`, `ATT-9794`, `ATT-9792`, `ATT-9789` Bounce 1/Pass 2, `ATT-9809`, `ATT-9816` Bounce 1/Pass 2, `ATT-9807`, `ATT-9798`, `ATT-9808` Bounce 1/Pass 2, `ATT-9822`) verdicts across all `15` exported records in `docs/engineering/gates/sprint_2026-11-27_03_nacht.md`: `100%` cite concrete file:line, SHA-256 bundle, `--verify-warm` unit test, and `read_file` / live `emulator-5554` verification evidence (`0%` rubber-stamping / false-pass rate).
