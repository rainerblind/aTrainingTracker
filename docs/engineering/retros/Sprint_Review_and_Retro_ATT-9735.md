# Sprint Review & Retrospective: Schicht 2026-11-26_01_Früh (Sprint 483)

**Document ID**: `DOC-RETRO-ATT-9735`  
**Ticket**: [ATT-9735](https://rainerblind.atlassian.net/browse/ATT-9735)  
**Date**: 2026-11-26  
**Window**: `2026-11-26 05:00 – 15:00 CET`  
**Sprint Branch**: `sprint/2026-11-26_01_Früh` (`f0809a51`, branched off `develop` @ `50bf9934`)  
**Process Version**: `aaa-v2` (`aspice_governance.md` v1.0.22, 3 Parallel Lanes)

---

## 1. Delivered Scope & Story Point Velocity (`REQ-PRO-029`)

**9 / 10 active work tickets (`23.0 / 26.0 SP`, `88.5%` SP velocity)** passed independent Stage 6 Cold Reviews, merged atomically onto `sprint/2026-11-26_01_Früh` (`f0809a51`, including the Tier-2 `SourceTextReadingAuditContractTest` baseline ratchet after `ATT-9638`), and are archived in `Final Review (Human)` (`sprint-2026-11-26_01_Früh`) $\rightarrow$ `Bereit für PO Abnahme` (`453`). One hot Stage-5-verified WIP ticket (**`ATT-9721`**, `3.0 SP`, `tier-b`, `105/105` targeted tests + live emulator verified) is preserved intact on **`feature/ATT-9721` @ `0ee7d9d5`** in Jira status `Final Review (Agent)` for immediate Stage 6 Cold Review in `2026-11-26_02_Spät`.

| Metric | Planned (Active) | Completed (`Final Review (Human)`) | Returned Untouched (`447`) | Hot WIP Carryover (`feature/*`) |
| :--- | :---: | :---: | :---: | :---: |
| **Work Tickets** | 10 (`8` initial + `2` mid-sprint PO) | **9** (`90.0%`) | **0** | **1** (`ATT-9721` in `Final Review (Agent)`) |
| **Story Points (`SP`)** | 26.0 SP | **23.0 SP** (`88.5%`) | 0.0 SP | **3.0 SP** (`feature/ATT-9721` @ `0ee7d9d5`) |
| **Risk-Tier Mix** | `1× tier-a`, `7× tier-b`, `2× tier-c` | `1× tier-a`, `6× tier-b`, `2× tier-c` | `0` | `1× tier-b` |

### Completed Tickets (9 Atomic Feature Commits + 1 Tier-2 Ratchet on `sprint/2026-11-26_01_Früh`)
* **Lane 1 — MMP Backend & Cards (`ATT-68`, 2/3 merged = `6.0 SP`; `ATT-9721` preserved hot WIP)**:
  * `ATT-9720` (`3 SP`, `tier-a`, `77b7d605`): Persist & backfill historical `POWER_PEAK_5S/1M/5M/20M` PR benchmarks with `<= 2500 W` spike filter (Gate 3 `ATT-9736` Pass 2 + Stage 6 Pass 2 sanctioned truthful Gemini 4 Neon High fallback).
  * `ATT-9722` (`3 SP`, `tier-b`, `6ee7cf08`): Workout Details Per-Workout MMP Curve Card (Stage 6 Pass 1).
* **Lane 2 — Cockpit W'bal, Live MMP & Default Tabs (`ATT-5908`, 3/3 merged = `9.0 SP`)**:
  * `ATT-9726` (`3 SP`, `tier-b`, `7bdb8070`): W'bal 5-Zone Scale & fixed `0–100%` `DYNAMIC_ZONE` sparkline (Stage 6 Pass 2).
  * `ATT-9719` (`3 SP`, `tier-b`, `88cdec67`): `LiveMmpCurveChart` 8-sensor filter auto-registration, reactive PR benchmarks & X-axis dead-zone fix (Stage 6 Pass 2).
  * `ATT-9717` (`3 SP`, `tier-b`, `3496ba95`): Default Tracking Tabs V5.0 (unified Row 1, `W_PRIME_BAL` `DYNAMIC_ZONE`, `Power+` Row 4 weights; Stage 6 Pass 1).
* **Lane 3 — Global UI, JIT Onboarding & Zones Settings (`ATT-355` + mid-sprint `tier-c`, 4/4 merged = `8.0 SP`)**:
  * `ATT-9638` (`3 SP`, `tier-b`, `026dd486`): Zero-Friction First Launch JIT permissions & post-workout reliability prompt (Stage 6 Pass 2; stale `PermissionOnboardingLaunchContractTest.kt` entry ratcheted from `app/source-reading-baseline.txt` at `f0809a51`).
  * `ATT-9727` (`3 SP`, `tier-b`, `b0b877b3`): W'bal Zone Display Options (background tint, side bars, text color) & Apply-to-All sync (Stage 6 Pass 2).
  * `ATT-9744` (`1 SP`, `tier-c`, `8b066f66`): `TelemetryMetricGraph` `Ø` average label whitespace spacing (Stage 6 Flash Pass 1).
  * `ATT-9745` (`1 SP`, `tier-c`, `8f7df9bf`): Export/Import/Backup/Restore tabs bottom navigation-bar inset clearance (Stage 6 Flash Pass 1).

---

## 2. Quantitative Sprint Scorecard & PA 4.2 SPC Analysis (`REQ-PRO-038`, `REQ-PRO-060`)

| Metric | Sprint 483 Value | Status / Control Assessment |
| :--- | :---: | :--- |
| **Completed Work Tickets** | **9 / 10** active (`10` incl. `ATT-9721` in `Final Review` bucket in Jira metrics) | In Control |
| **Completed Story Points** | **23.0 / 26.0 SP** merged (`3.0 SP` hot WIP `ATT-9721`) | In Control |
| **Gate 3 (Impl-Plan) FTPR (`tier-a`)** | **0.0%** (`0/1`: `ATT-9736` on `ATT-9720`) | ⚠️ PA 4.2 Special Cause Alert (`n=1`, RCA below) |
| **Stage 6 Cold Review FTPR** | **44.4%** (`4/9` 1st-pass; `5` high-value bounces healed) | Strong Adversarial Barrier |
| **End-to-End FTPR (Gates 1–6)** | **40.0%** | Healthy |
| **Bug Resolution Rate (`SUP.9`)** | **100.0%** (`3/3` bugs: `2 Major`, `1 Minor`, `0` open, `0 >7d`) | Clean |
| **Static Analysis Ceilings** | Detekt `9509 / 9516` (`delta=0`), Lint `216 / 216` (`delta=0`) | Clean |
| **Lean Tier-2 Integration Gate** | **`4,495 / 4,495` PASS (`100.0%`, `0` failures, `0` errors, `0` skipped)** across **`797` XML suites** | **100% GREEN** (`:app:assembleDebug`, `:app:compileDebugAndroidTestKotlin`, `:app:checkDebugDuplicateClasses` PASS; pre-existing `ATT-9681` livelock excluded) |
| **Python Tooling & Governance** | `verify_requirement_governance.py` `21/21` PASS (`14,212` files, `21/21` SYSREQs), `4/4` safety/secrets linters PASS (`15,242` files), `tools/test_*.py` `621/622` PASS | Clean (`1` pre-existing Sprint 476 `ATT-9607` `REQ-DAT-049` rationale suffix; `ANT-Android-SDKs` gitlink `160000` intact) |
| **Pixel 10 Deploy & Heap (`Rule 7.6`)** | Ceremony 1 heap check `0` HPROF/CSV (`05:33 CET`); Ceremony 2 physical deploy deferred (device unplugged at `15:01 CET`) | Compliant (`Rule 7.6` best-effort) |

### PA 4.2 Special Cause Variation RCA — `OVERALL_FTPR = 0.0%` (`n = 1` Gate 3 Subtask)
* **Observed Alert**: `sprint-metrics` flagged a PA 4.2 Special Cause Variation because `OVERALL_FTPR` (which aggregates formal pre-Stage-6 Gate subtasks under `aaa-v2`) dropped to `0.0%`.
* **Root-Cause Analysis (Small-$n$ Genuine Pre-Coding Catch)**: Under Lean AAA v2 (`aspice_governance.md` v1.0.22), only `tier-a` tickets create a Gate 3 (`Impl-Plan`) subtask. Sprint 483 contained exactly **`n = 1` `tier-a` ticket (`ATT-9720`, subtask `ATT-9736`)**, making `OVERALL_FTPR` strictly binary (`0%` or `100%`). Gate 3 (`agent2`) legitimately issued `REVISION` on Pass 1 after catching **3 high-value architectural and correctness defects prior to coding**:
  1. Gap-stitching `mapNotNull` / Smart Recording sliding-window peak math error (would have over-computed peaks across pause/drop gaps).
  2. Robolectric `WorkoutRepository.init` concurrency & `SettingsDataStore` singleton pollution risk in backfill tests.
  3. `TrackingViewModel` `1,497 / 1,500` LoC hard ceiling hazard requiring decomposition before adding new reactive state.
  All 3 findings were cleanly resolved before Gate 3 Pass 2 (`PASS`), preventing far costlier Stage 4–6 rework.
* **Countermeasure Proposal (for `ATT-8223`)**: Recalibrate PA 4.2 `OVERALL_FTPR` SPC control bands in `tools/sprint_metrics.py` under `aaa-v2` to enforce a minimum sample-size guard (`n >= 3`) or evaluate blended End-to-End FTPR (Gate 3 + Stage 6) so single-ticket `tier-a` Sprints do not emit noisy binary `0%`/`100%` alerts.

### Second-Vendor Independence Provenance (`ATT-9546` / `RISK-011`)
* Verified via `swarm(action="models", all=true)` at Schicht start: `claude-sonnet-5-5-high` remained at **`0%` weekly quota until `2026-11-28T08:17:14Z`**.
* The sole `tier-a` ticket (`ATT-9720`) used the sanctioned truthful Gemini 4 Neon High fallback (`--vendor google --model gemini-4-neon-high --allow-same-vendor-fallback --fallback-reason=claude_quota_exhausted`), catching real defects on Stage 6 Bounce 1 before passing cleanly on Pass 2. Across all 9 merged tickets, Stage 6 caught and healed **5 genuine defect cycles** (`44.4%` Stage 6 FTPR).

---

## 3. Retrospective Insights & Tooling Proposals (Rolled Up to `ATT-8223`)

1. **`auto_gate.py` Unbatched Gradle `--tests` Fan-Out Triggers Gradle 9.6 `TestWorker.execute()` Deadlock**:
   * *Observed*: Running `auto_gate.py` with 50–290+ auto-discovered dependent suites repeatedly triggered Gradle 9.6 `TestWorker.execute()` monitor deadlocks, stalling shared build locks until interrupted. Splitting into bounded batches with `--max-workers=2` and `JAVA_TOOL_OPTIONS="-XX:ReservedCodeCacheSize=256m"` resolved every run cleanly (`4,495/4,495` Tier-2 PASS).
   * *Proposal*: Batch `--tests` invocations inside `tools/auto_gate.py` to `<= 15` suites per Gradle call (or add `--reuse-junit-xmls` so verified targeted Stage 4/5 XMLs are reused without re-triggering massive fan-outs).
2. **Prohibit Wrapping `./gradlew` in `timeout` Inside Background PTYs (`SIGTTOU` `T`-Stop Hazard)**:
   * *Observed*: Wrapping `./gradlew` inside GNU `timeout` within a background PTY session caused POSIX `SIGTTOU` process-group suspension (`T`-stop), leaving deadlocked processes holding `/tmp/att_build_merge.lock` and `/tmp/att_emulator.lock` indefinitely until manually killed.
   * *Proposal*: Document in `aspice_governance.md` / `parallel_sprint_lock.py` that `--timeout` on `parallel_sprint_lock.py` (which manages child PGIDs cleanly without PTY `SIGTTOU`) must be used instead of wrapping `./gradlew` in shell `timeout`.
3. **Host `~/.gradle/gradle.properties` `-Xmx2048m` Override Causes `KotlinCompileDaemon` GC Thrash (Tracked in `ATT-9728`)**:
   * *Observed*: Whenever `-Pkotlin.daemon.jvmargs=-Xmx3072m` was omitted, the host `~/.gradle/gradle.properties` `-Xmx2048m` setting caused `KotlinCompileDaemon` to thrash at `229%` CPU during unit-test compilation. Passing `-Pkotlin.daemon.jvmargs=-Xmx3072m -Dorg.gradle.jvmargs=-Xmx4096m` eliminated thrashing completely.
   * *Proposal*: Prioritize `ATT-9728` (and enforce the `-Pkotlin.daemon.jvmargs=-Xmx3072m` default inside `tools/auto_gate.py` and `tools/parallel_sprint_lock.py`).
4. **Resolve Pre-Existing `ATT-9681` Livelock & `ATT-9607` `REQ-DAT-049` Governance Assertion**:
   * *Observed*: Pre-existing `ATT-9681` (`TuningPreferencesDataStoreRoundTripTest` coroutine `emit` livelock in Robolectric) still requires explicit Tier-2 exclusion, and pre-existing Sprint 476 `ATT-9607` (`REQ-DAT-049` missing System-Refinement rationale suffix) remains the sole failure (`621/622`) in `tools/test_verify_requirement_governance.py`.
   * *Proposal*: Pull `ATT-9681` and a 1-SP fix for `REQ-DAT-049` into `Vom PO Freigegeben` (`447`) so Tier-2 requires zero exclusions and Python tools return to `622/622` (`100%`).
5. **PA 4.2 `OVERALL_FTPR` Small-$n$ Calibration Under `aaa-v2`**:
   * *Observed*: Single-ticket `tier-a` Gate 3 samples (`n=1`) emit binary `0%`/`100%` SPC alerts.
   * *Proposal*: Update `tools/sprint_metrics.py` PA 4.2 check to require `n >= 3` or evaluate blended E2E FTPR (Gate 3 + Stage 6).

---

## 4. QA Findings & Corrective Actions (`REQ-PRO-091.4`, `SUP.1`)

* **Sprint 483 QA Audit (`docs/engineering/qa_audits/sprint_2026-11-26_01_früh.md`, `agent2`, seed `79685`)**:
  * **Overall Verdict**: **`COMPLIANT` (`2 / 2` sampled tickets PASS across all 6 ASPICE criteria: `ATT-9727`, `ATT-9638`)**.
  * **Corrective Action Tickets Created**: **`0`** (**2nd consecutive 100% compliant Schicht** since `ATT-9723` aligned `qa-audit` with Lean AAA v2!).
* **Quality Gate Verdict Spot-Check (`REQ-PRO-092.6`)**: Spot-checked Gate 3 (`ATT-9736` on `ATT-9720`) and Stage 6 verdicts (`ATT-9720`, `ATT-9638`, `ATT-9726`, `ATT-9727`, `ATT-9719`, `ATT-9717`, `ATT-9722`, `ATT-9744`, `ATT-9745`) in `docs/engineering/gates/sprint_2026-11-26_01_früh.md` (`16` total gate records) — `100%` authentic code-grounded findings, `0` rubber-stamps, with `1` Gate 3 pre-coding catch and `5` Stage 6 adversarial bounces fixing genuine defects before merge.

---

## 5. Risk Register & Hardware Hygiene Review (`REQ-STP-010.2`, `Rule 7.6`)

* **`docs/management/risk_register.md`** updated to **`v1.2.51`** (`Status: Reviewed`): `RISK-001`..`RISK-012` reviewed & stable (`ATT-9720` strengthens `RISK-006` DB backfill integrity; `ATT-9638` strengthens `RISK-003` JIT runtime permission gating while upgrading `PermissionOnboardingLaunchContractTest` to a true behavioral Compose test; `RISK-009` remains clean with 2 consecutive `2/2 COMPLIANT` QA audits; `RISK-011` Claude quota monitored at `0%` until `2026-11-28T08:17:14Z`).
* **Pixel 10 (`66020DLCR002FL`)**: Ceremony 1 (`05:33 CET`) debug heap hygiene verified 100% clean (`0` HPROF dumps, `0` `.heap.csv` files). At Ceremony 2 closeout (`15:01 CET`), `Pixel 10` was unplugged (`emulator-5554` only), so best-effort physical APK deploy was deferred cleanly per `Rule 7.6`.
