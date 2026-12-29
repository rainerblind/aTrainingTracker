# Sprint Review & Retrospective: Schicht 2026-12-09_02_Spät (ATT-10346)

**Document ID**: `DOC-RETRO-ATT-10346`  
**Sprint / Schicht**: `2026-12-09_02_Spät` (Jira ID `523`, window `15:00 – 22:00 CET`, started `16:02 CET`)  
**Target Release**: `V5.0.0` | **Process Version**: `aaa-v2` (`aspice_governance.md` v1.0.44)  
**Coordinator**: `Schicht Coordinator` (`Gemini 4 Neon High`)  
**Date**: 2026-12-09  

---

## 1. Delivered Scope & Velocity Summary (`REQ-PRO-029`)

| Metric | Planned / Active | Completed (`Final Review (Human)`) | Preserved Hot WIP Carryover | Returned Untouched |
| :--- | :---: | :---: | :---: | :---: |
| **Work Tickets** *(excl. `ATT-10346`)* | 4 | **2** (`50.0%`) | 2 (`ATT-10294`, `ATT-10115`) | 0 |
| **Story Points (`SP`)** | 14.0 SP | **6.0 SP** (`42.9%`) | 8.0 SP | 0.0 SP |

### Merged & Stage-6-Verified Tickets (Archived to `Bereit für PO Abnahme` `453`, label `sprint-2026-12-09_02_Spät`)
1. **`ATT-10111`** (`3 SP`, `tier-a`, `severity-critical`, Epic `ATT-235`, commit `2f53441f`): Fixed `CyclingPowerMetricsDevice` cross-workout state leak (`onAccumulatorsReset()`), `ANTBikeRadarDevice` 6 unregistered scalar `MySensor`s + shutdown/channel leaks, Android 8–11 (`API 26–30`) unconditional `BLUETOOTH_CONNECT` check (`BANALService.hasBluetoothConnectPermission`), and `ScheduledExecutorService` try/catch + daemon threads across 4 devices (`MyBTLEDevice.java` shrunk `1,498 -> 1,493 / 1,500` LoC; Stage 6 `197/197` PASS + live `emulator-5554` verified).
2. **`ATT-10350`** (`3 SP`, `tier-b`, `po-review-followup`, Epic `ATT-232`, commit `de961314`): Removed `host_memory_hygiene.py` exit `11` halt on `language_server >= 4096 MiB` so autonomous `Schichten` always continue (`exit 0`), added fail-open deduplicated Product Backlog Jira PO notifications (`host-memory-hygiene-alert`, `master-transcript-rotation-alert`), synchronized `schicht-orchestrator/SKILL.md` & `aspice_governance.md` (`v1.0.44`), and resolved brittle version test (`ATT-10292`) restoring Python suite to `930/930` PASS (`Stage 6` caught real `jira_util.py` `--labels=` single-token CLI bug in Bounce 1/5!).

### Preserved Clean Hot `tier-a` WIP Carryovers (Pre-`kill_all` Verified Clean per `ATT-9967`)
- **`ATT-10294`** (`3 SP`, `tier-a`, `severity-major`, Epic `ATT-166`, Gate 3 `ATT-10345` PASS, status `Test`): Preserved clean on `feature/ATT-10294` @ `01e80bd0` with all 4 Stage 6 Bounce 1/5 fixes committed & `126/126` targeted tests passing (needs `auto_gate.py --write-bundle --advance-jira` + Stage 6 Bounce 1 re-audit in `03_Nacht`).
- **`ATT-10115`** (`5 SP`, escalated `tier-b -> tier-a` per `Rule 8.3`, `severity-major`, Epic `ATT-5910`, Gate 3 `ATT-10347` PASS, status `Test`): Preserved clean on `feature/ATT-10115` @ `3d995e96`, already rebased cleanly onto `ATT-10111` (needs `auto_gate.py --write-bundle --advance-jira` + Stage 6 Cold Review in `03_Nacht`).

---

## 2. Quantitative Sprint Scorecard (`PA 4.1 & PA 4.2`), Tier-2 Gate & Spot-Check Audit

- **Throughput & SPC (53-sprint window)**: `COMPLETED_SP = 6.0` (In Control `[5.72, 36.99]`), `COMPLETED_TICKETS = 2` (In Control `[1.43, 15.59]`), **Gate 3 FTPR `33.3%`** (`1/3`), **Stage 6 FTPR `33.3%`** (`1/3`; Bounce 1/5 caught 4 real physics/HAL/TOCTOU defects on `ATT-10294` and 1 real `--labels=` CLI parsing defect on `ATT-10350`), **Overall / E2E FTPR `33.3%`** (`n=6`, informational), **SUP.9 Bug Resolution `33.3%`** (`1/3` resolved, `1/1` Critical resolved, `0 >7d`, avg age `3.2d`), **`0` open weekly PO review deviations** (`2026-KW49` `APPROVED` @ `01b17236`).
- **PA 4.2 Special Cause Variation RCA (`HUMAN_ACCEPTANCE = 0.0%` < LCL `81.5%`)**: Structural artifact of autonomous `Schichtwechsel` closeout under `Rule 2.2` / `Rule 3.1.3` — Stage-6-verified tickets (`ATT-10111`, `ATT-10350`) enter `Bereit für PO Abnahme` (`453`) post-close for asynchronous physical-device PO evaluation and weekly PO decision sessions (`ATT-10246`), so terminal `Erledigt` transitions never occur synchronously during the Schicht window. No defect in quality or process adherence; countered by weekly `method_scorecard.py` 3-way acceptance tracking.
- **MAN.3.BP8 Timebox RCA**: `sprint-metrics` ran at `+16.6m` (`<= 30m`), while subsequent `:app:lintDebug --max-workers=2` took `19m 56s`, pushing final merge/tag past `+30m` (identical pattern to `2026-12-09_01_Früh` `20m 27s`). See Proposal #3 below.
- **Gate Verdict Spot-Check Audit (`REQ-PRO-092.6`)**: Audited all 6 active gates (`ATT-10347` Rev 1 catching 5 real `DeviceManager`/raw-recorder/contract-test defects before coding; `ATT-10348` `PASS` with 3 verified non-blocking notes incorporated in `ATT-10111`; Stage 6 `ATT-10294` Bounce 1/5 catching 4 genuine HAL skew/canopy Doppler/TOCTOU defects; Stage 6 `ATT-10111` `PASS` with `197/197` tests + live `emulator-5554`; Stage 6 `ATT-10350` Bounce 1/5 catching real `jira_util.py` `--labels=` parsing bug and passing on Bounce 1 re-check `20/20`). **0% false-pass rate**; strong authentic discrimination across every gate.
- **Lean Tier-2 Integration Gate (`de961314`)**:
  - **2-Batch Android (`57` merged suites)**: **`477 / 479` PASS** (`0` functional failures; sole `2` failures are pre-existing tracked positive baseline-ratchet shrinks `ATT-10328` & `ATT-10289`; `MeasuredNfrBenchmarkTest` **`11/11` PASS**).
  - **`:app:assembleDebug` + `:app:compileDebugAndroidTestKotlin`**: **PASS**.
  - **`:app:lintDebug --max-workers=2`** (`19m 56s`): **`0` NEW errors** (sole `1` error is pre-existing tracked `ATT-10240` `NonObservableLocale` in `EditSensorFieldDialog.kt:596`).
  - **Static Analysis Baselines (`--require-pmd --base-ref develop`)**: **PASS** (Detekt `8168/8168`, Lint `128/128` `0` Recycle, PMD `62/62`).
  - **Python `tools/test_*.py`**: **`930 / 930` (`100%`) PASS** (resolved `ATT-10292` via `ATT-10350`).
  - **Governance (`25/25`), Skills (`12/12`), `lint_safe_enum.py`, Secrets (`13,657` files), `ANT-Android-SDKs` `160000`**: **ALL PASS**.

---

## 3. Retrospective Insights & Process Proposals (For Weekly PO Review in `ATT-10246`)

1. **Proposal — Per-Ticket JUnit XML Subdirectory Inside `--verify-warm` (Fix Cross-Lane `--reuse-junit-xmls` Eviction)**:
   - *Observed Bottleneck*: All 3 lanes ran heavy `tier-a` `banalservice/` tickets simultaneously, hitting `20–30 min` per `BANALService.java` `auto_gate` run (2 batches of 45 suites). When `ATT-10294` hit a 1/480 timing flake (`ExtendedRtsOdometrySmootherTest`) and retried with `--reuse-junit-xmls`, `ATT-10111` ran on shared `~/.cache/att_wt_verify_warm` in between and overwrote `app/build/test-results/`, forcing `ATT-10294` to re-run all 80 suites from scratch (burning ~60 min of serialized lock time and explaining the PO's 19:45 CET *"Why is there currently no throughput?"* query).
   - *Proposal*: Persist `auto_gate` per-batch JUnit XMLs keyed by `<ticket>_<commit_sha>` under `~/.cache/att_auto_gate_xmls/<KEY>/<SHA>/` so another lane using `--verify-warm` never evicts a retrying lane's passing batch XMLs.
2. **Proposal — Exclude Flaky Wall-Clock Benchmarks (`MeasuredNfrBenchmarkTest` / `ExtendedRtsOdometrySmootherTest`) from `auto_gate` Hub Fan-Out**:
   - *Observed Bottleneck*: Both `ATT-10294` retries failed strictly on wall-clock timing flakes under concurrent host load (`MeasuredNfrBenchmarkTest.testNfr003_periodicTickLatency_measuredBelow50Ms` and `ExtendedRtsOdometrySmootherTest.testPerformanceBenchmark_14400Samples_executesUnder100Ms`), whereas `MeasuredNfrBenchmarkTest` passed `11/11` (`19.22 ms < 50 ms`) cleanly under isolated Tier-2.
   - *Proposal*: Defer wall-clock NFR benchmarks to Tier-2 / weekly runs (or auto-retry single-method benchmark failures once inside `auto_gate.py`) to eliminate 30-minute false retries.
3. **Proposal — Diff-Scoped or Pre-Warm-Daemon `:app:lintDebug` Strategy for Ceremony 2 `MAN.3.BP8 <= 30m`**:
   - *Observed Bottleneck*: `:app:lintDebug --max-workers=2` consistently consumes `~20 min` (`20m 27s` in `01_Früh`, `19m 56s` in `02_Spät`), pushing Ceremony 2 past the 30-min `MAN.3.BP8` threshold even when only 1 Android ticket merged.
   - *Proposal*: Run `:app:lintDebug` conditionally in Ceremony 2 only when `app/src/main/` Kotlin/Java/XML files changed (skipping on pure-Python/doc Schichten) and investigate `lintOptions.checkDependencies = false` / `android.experimental.lint.analysisPerComponent` to cut lint runtime from ~20 min to `< 5 min`.
4. **Observation — Sustained `RISK-011` Anthropic `MODEL_PLACEHOLDER_M405` Outage**:
   - Live probe `3e975186-afac-4d37-bd5c-b24213cf3ce6` (`claude-sonnet-5-5-high`, `MODEL_PLACEHOLDER_M405`, spawned `19:38:54Z`) remained stuck at `step_index=0` (`1` `USER_INPUT` line, `0` model steps) for `>18 min`. Mitigated transparently via Cold Gemini 4 Neon High fallback with zero simulation (`--allow-same-vendor-fallback --fallback-reason=anthropic_upstream_outage`). Implementing `ATT-10105` (Opus `M402` probe before Gemini fallback) remains high-value once PO prioritizes it in `447`.

---

## 4. QA Findings & Corrective Actions

- **QA Audit Report**: `docs/engineering/qa_audits/sprint_2026-12-09_02_spät.md` (`--as qa`, dedicated `JIRA_QA_USER`, `--model gemini-4-neon-high --vendor google`, seed `35154`).
- **Verdict**: **`2 / 2 COMPLIANT`** (`ATT-10111` 6/6 PASS, `ATT-10350` 6/6 PASS).
- **Corrective Actions**: **`0`** non-compliances detected; `0` open multi-sprint QA escalations (`REQ-PRO-091.4` clear).

---

## 5. Risk Register Review (`MAN.5.BP6` / `REQ-STP-010.2`)

Updated `docs/management/risk_register.md` (`v1.3.58 -> v1.3.59`, `Status: Reviewed`):
- All `RISK-001`..`RISK-012` monitored and stable (`0` High-exposure risks).
- `ATT-10111` directly mitigates `RISK-004` (BLE API 26–30 permission failure, ANT+ radar scalar sensors & channel leaks, CyclingPower cross-workout bleed).
- `ATT-10350` directly mitigates `RISK-008` / `RISK-011` operational continuity (eliminating silent autonomous `Schicht` halts on high `language_server` RSS while surfacing deduplicated PO backlog tickets).
- `RISK-011` continues under active monitoring following sustained `M405` outage probe `3e975186`.
