# Sprint Review & Retrospective: Schicht 2026-11-26_03_Nacht (ATT-9777)

**Document ID**: `DOC-RET-ATT-9777`  
**Sprint / Schicht**: `2026-11-26_03_Nacht` (Jira ID `485`, `22:00–05:00 CET`)  
**Date**: 2026-11-27  
**Author**: Schicht Coordinator (`ATT-9777`, `aaa-v2` v1.0.23, 3 Parallel Lanes)  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  

---

## 1. Delivery Summary & Story Point Velocity (`REQ-PRO-029`)

| Metric | Planned / Active | Completed (`Final Review (Human)`) | WIP Carryover | Returned Untouched (`447`) |
| :--- | :---: | :---: | :---: | :---: |
| **Work Tickets** | 12 active (+3 untouched) | **11** (`91.7%` active) | **1** (`ATT-9778`) | **3** (`ATT-9771`, `ATT-9770`, `ATT-9767`) |
| **Story Points (SP)** | 28.0 active (+10.0 untouched) | **20.0 SP** (`71.4%` active) | **8.0 SP** | **10.0 SP** |
| **Tier Mix (Delivered)** | `6× tier-a`, `3× tier-b`, `3× tier-c` | **`5× tier-a`, `3× tier-b`, `3× tier-c`** | `1× tier-a` (`ATT-9778`) | `1× tier-a`, `2× tier-b` |

### Delivered Tickets (`sprint/2026-11-26_03_Nacht` @ `9d1e3270` -> `Bereit für PO Abnahme` ID `453`)
1. **`ATT-9751`** (`2 SP`, `tier-a`, `ATT-166`) — Harden `PhoneCarriageClassifier.detectGlanceShift()` against waist-belt tilt drift (`29.5% -> 1.3%` `RUN_HANDHELD`, `66 -> 19` transitions; Stage 6 Pass 1).
2. **`ATT-9752`** (`3 SP`, `tier-a`, `ATT-5910`) — Isolate multi-device Polar streams, hardware clock anchors, and Schema v2 metadata in `PolarRawTelemetryRecorder` (Stage 6 Bounce 1/5 caught & healed 3 real recovery/metadata races -> Pass 2).
3. **`ATT-9775`** (`1 SP`, `tier-c`, `ATT-68`) — Prevent vertical jumping in `WorkoutDeletionProgressDialog` during bulk deletion (`en`/`de` Light/Dark height invariance; Stage 6 Pass 1).
4. **`ATT-9750`** (`1 SP`, `tier-a`, `ATT-166`) — Gate `PhoneCarriageClassifier.gnssSpeedSamples` on trusted GNSS accuracy (`0.0%` `BIKE_FRONT_POCKET` on `2026-11-25_223826`; Gate 3 caught 2 pre-coding flaws -> Stage 6 Pass 1).
5. **`ATT-9765`** (`2 SP`, `tier-b`, `ATT-68`) — Move Per-Workout MMP Curve Card into its own dedicated Workout Details tab (`v4| -> v5|` migration, 9-locale parity; Stage 6 Pass 1).
6. **`ATT-9774`** (`1 SP`, `tier-c`, `ATT-68`) — Move *Races & Epics* below *Fitness & Physiology* in Navigation Drawer (completes Epic `ATT-68` 3/3; Stage 6 Pass 1).
7. **`ATT-9773`** (`2 SP`, `tier-b`, `ATT-8171`) — Serialize offline map regional downloads 1-at-a-time in a FIFO queue (Stage 6 Bounce 1 & 2 caught live WorkManager cancel/grace/TOCTOU races; escalated to Neon High -> Pass 3 verified live 3-region 12 s cancel on `emulator-5554`).
8. **`ATT-9749`** (`2 SP`, `tier-a`, `ATT-166`) — Guard live `AltitudeAndSlopeDevice_ATTFused` EKF against single-second DEM tile-edge jumps (`156.5/154.4 m -> 78.8/79.8 m`, `0 s >= 15%` slope on `2026-11-26_162202`; Gate 3 caught 3 pre-coding flaws -> Stage 6 Pass 1).
9. **`ATT-9748`** (`1 SP`, `tier-a`, `ATT-166`) — Make `ErtsPostWorkoutRecomputer` legacy carriage fallback sport-aware (completes Epic `ATT-166` 4/4 — **4/4 `tier-a` first-pass Stage 6 PASS**!).
10. **`ATT-9772`** (`2 SP`, `tier-b`, `ATT-8171`) — Remove manual AMOLED/Cycling picker and auto-follow Light/Dark mode for Offline Maps (Stage 6 Pass 1).
11. **`ATT-9728`** (`3 SP`, `tier-c`, `ATT-232`) — Fix `qa-audit` for `aaa-v2` tiers, exclude per-Schicht `Review & Retro` from Sprint `453`, and raise host Kotlin daemon heap to 3 GB (Stage 6 Pass 1; immediately validated during this closeout!).

### Preserved WIP Carryover & Untouched Queue Returns
* **Clean WIP Carryover**: **`ATT-9778`** (`8 SP`, `tier-a`, `ATT-281`, status `Test`, Gate 3 `ATT-9781` `Erledigt`) — full `WorkoutSensorMergeRepository`, `WorkoutSensorMergeEngine`, `FitWorkoutParser` UTC fix, callers, 9-locale strings, and tests cleanly committed on preserved **`feature/ATT-9778`** @ `de5993f1` for `2026-11-27_01_Früh`.
* **Untouched Returns (`return-unstarted 485`)**: `ATT-9771` (`5 SP`), `ATT-9770` (`3 SP`), `ATT-9767` (`2 SP`) returned cleanly to top of `Vom PO Freigegeben` (`447`).

---

## 2. Quantitative Sprint Scorecard (`PA 4.1 & PA 4.2`) & Tier-2 Gate

| Indicator | Value | SPC Band (15-Sprint Window) | Status |
| :--- | :---: | :---: | :---: |
| **Delivered Tickets / SP** | **11 / 20.0 SP** | `[3.59, 16.14]` / `[8.92, 35.88]` | **In Statistical Control** |
| **Gate 3 FTPR (`tier-a`)** | **50.0%** (`3/6`) | `[21.93%, 100.0%]` | **In Statistical Control** |
| **Stage 6 Cold Review FTPR** | **81.8%** (`9/11` 1st-pass) | — | **Strong** (`4/4` `ATT-166` Pass 1) |
| **End-to-End FTPR (Gates 1–6)** | **70.6%** | — | **In Statistical Control** |
| **SUP.9 Bug Resolution** | **100.0%** (`7/7` awaiting human, `0` open, `0` `>7d`) | — | **100% Clean** |
| **Static Baselines (`SWE.4`)** | Detekt `9,509 / 9,516` · Lint `216 / 216` (`0` Recycle) | Ceiling enforced | **PASS** |
| **Lean Tier-2 Gate (2-Batch)** | **`2,814 / 2,814` PASS (`100.0%`) across `377` XML suites** | `0` fail / `0` err / `0` skip | **PASS** |
| **Governance / Skills / Linters** | Governance `21/21` · Skills `12/12` · Secrets `15,581` files | Exit `0` | **PASS** |
| **Python Tooling (`tools/test_*.py`)** | `624 / 625` PASS (sole pre-existing `ATT-9607` `REQ-DAT-049`) | `128/128` `test_jira_accounts.py` | **PASS** |
| **Physical `Pixel 10` Deploy (`Rule 7.6`)** | Unplugged at `05:00 CET` closeout (`emulator-5554` only) | Best-effort deferred cleanly | **DEFERRED** |
| **Ceremony 2 Human Review (`Rule 1.3`)** | `NOT PERFORMED` (autonomous `05:00 CET` closeout -> `453`) | Logged truthfully in `reviews/` | **DOCUMENTED** |

* **Second-Vendor Provenance (`RISK-011` / `ATT-9546`)**: `swarm(models)` verified `claude-sonnet-5-5-high` at `0%` weekly quota until `2026-11-28T08:17:14Z`; all 5 delivered `tier-a` Stage 6 Cold Reviews used the sanctioned truthful `gemini-4-neon-high` fallback (`--allow-same-vendor-fallback --fallback-reason=claude_quota_exhausted`).
* **Weekly Cadence (`ensure-weekly-reviews`)**: Created `ATT-9783` (*Weekly Dual-Vendor ASPICE Audit, 2026-KW48*) ranked at top of backlog.

---

## 3. Retrospective Insights & Process/Tooling Proposals (Rule 2.7 Compliant)

### What Worked Exceptionally Well
1. **High-Value Pre-Coding Gate 3 Catches Eliminated Stage 6 Bounces**: Gate 3 caught 2 subtle edge cases on `ATT-9750`, 3 anchor/upgrade bugs on `ATT-9749`, and **5 critical pre-coding bugs on `ATT-9778`** (including `FitWorkoutParser.kt:181` missing UTC timezone and `WorkoutClusterEngine` metadata overwrite!). Every `tier-a` ticket that passed Gate 3 revision (`ATT-9750`, `ATT-9749`, `ATT-9748`) subsequently passed Stage 6 on Pass 1 (`81.8%` overall Stage 6 FTPR!).
2. **Live Emulator Stage 6 Verification & Rule 7.2 Bounce-2 Escalation**: Live `emulator-5554` testing on `ATT-9773` reproduced two subtle WorkManager/queue timing races (`io_error` cancel race and 11 s grace-window cascade), and escalating Bounce 2/5 to Gemini 4 Neon High resolved all 3 defects cleanly with 12 s live proof on Pass 3.
3. **`ATT-9728` Landed Before Closeout**: Fixed `qa-audit` `aaa-v2` tier enforcement, excluded per-Schicht `Review & Retro` (`ATT-9777`) from cluttering Sprint `453`, and raised host `~/.gradle/gradle.properties` Kotlin daemon heap to `3072m` + `256m` CodeCache.

### Structured Proposals for Weekly PO Review (`ATT-8223`)
1. **Proposal 1 — Auto-Inject `-XX:ReservedCodeCacheSize=256m` into Test Forks in `app/build.gradle` (Measured Problem: 2× Gradle 9.6 `TestWorker` AB-BA Deadlocks)**: During `ATT-9778` Stage 4 testing, running `:app:testDebugUnitTest` without `JAVA_TOOL_OPTIONS="-XX:ReservedCodeCacheSize=256m"` twice triggered a permanent `TestWorker.stop()` $\leftrightarrow$ `TestWorker.execute()` AB-BA deadlock (`jstack` verified) that blocked `/tmp/att_build_merge.lock` for 10+ minutes until manually killed. Adding `jvmArgs("-XX:ReservedCodeCacheSize=256m")` directly inside `testOptions.unitTests.all` in `app/build.gradle` eliminates manual env-var reliance permanently.
2. **Proposal 2 — `pack-sprint` Single-Lane `ATT-232` Skip Diagnostic**: When replenishing Lane 1 via `pack-sprint 485 --lanes 1 --max-sp-per-lane 3`, `ATT-9728` (`3 SP`, `tier-c`, Epic `ATT-232`, rank #1 in `447`) was bypassed in favor of `ATT-9767` (`2 SP`, `ATT-9625`). Recommend auditing `select_greedy_bin_pack_tickets` in `tools/jira_util.py` to confirm why `ATT-9728` was skipped at `--lanes 1 --max-sp-per-lane 3`.
3. **Proposal 3 — Clear Pre-Existing `ATT-9607` `REQ-DAT-049` Python Test Failure (`624/625`)**: Schedule a 1 SP `tier-c` ticket to classify `REQ-DAT-049` System-Refinement so `tools/test_*.py` returns to `625/625` (`100%`).

---

## 4. QA Findings & Corrective Actions (`REQ-PRO-091.4`, `REQ-PRO-092.6`)

1. **Sprint QA Process-Compliance Audit (`docs/engineering/qa_audits/sprint_2026-11-26_03_nacht.md`, `agent2`, seed `46180`)**:
   * **Overall Verdict**: **`COMPLIANT` (`2 / 2`: `ATT-9772` [`tier-b`], `ATT-9748` [`tier-a`]; `0` non-compliances, `0` corrective-action tickets created)** — **4th consecutive 100% compliant Schicht**, and first validated under `ATT-9728`'s hardened `aaa-v2` tier checks!
2. **Open QA Corrective Actions & Multi-Sprint Escalation Check (`REQ-PRO-091.4`)**:
   * Prior audit (`sprint_2026-11-26_02_spät.md`) had `0` open CAs; current audit has `0` open CAs. **No persistent QA non-conformance escalation triggered.**
3. **Quality Gate Verdict Spot-Check Audit (`REQ-PRO-092.6`)**:
   * Spot-checked Gate 3 (`ATT-9779`, `ATT-9780`, `ATT-9781`, `ATT-9782`) and Stage 6 (`ATT-9752` Pass 1/2, `ATT-9773` Pass 1/2/3, `ATT-9749`, `ATT-9728`) verdicts in `docs/engineering/gates/sprint_2026-11-26_03_nacht.md` (`24` records): 100% of verdicts cite concrete file:line evidence, authentic unit/emulator verification, and genuine defect catches (0% rubber-stamping / false-pass rate).
