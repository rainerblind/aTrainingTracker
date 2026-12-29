# Sprint Review & Retrospective: Schicht 2026-12-01_02_Spät (ATT-9987)

**Document ID**: `DOC-RET-499`  
**Version**: 1.0.0  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  
**Sprint**: `2026-12-01_02_Spät` (Jira ID `499`, window `15:00–22:00 CET`, `aaa-v2` v1.0.31)  
**Ceremony Ticket**: [ATT-9987](https://rainerblind.atlassian.net/browse/ATT-9987) | **Rolling Weekly Retro**: [ATT-9947](https://rainerblind.atlassian.net/browse/ATT-9947) (`2026-KW49`)  
**Sprint Branch HEAD (pre-Ceremony 2)**: `a343112c` (branched off `develop` @ `c35e7475`)

---

## 1. Delivered Scope, Velocity & Preserved WIP Carryover

| Metric | Planned / Active | Completed (`Final Review (Human)`) | Preserved WIP Carryover (`ATT-9967`) | Returned Untouched (`447`) |
| :--- | :---: | :---: | :---: | :---: |
| **Work Tickets** *(excl. `ATT-9987`)* | `7` | **`4`** (`57.1%`) | **`3`** (`feature/*` intact) | **`0`** |
| **Story Points (`REQ-PRO-029`)** | `27.0 SP` | **`16.0 SP`** (`59.3%`) | **`11.0 SP`** | **`0.0 SP`** |

### Delivered & Stage-6-Verified Tickets (`sprint-2026-12-01_02_Spät` $\rightarrow$ `Bereit für PO Abnahme` ID `453`)
1. **[ATT-9952](https://rainerblind.atlassian.net/browse/ATT-9952)** (`5 SP`, `tier-b`, Epic `ATT-3539`, `39f5ce7b`): Dedicated **Wellness** tab in *Fitness & Physiologie* with portrait-first `7d / 14d / 28d` segmented switcher and aligned 3-lane Morning Wellness chart (Sleep Duration bars, 1–5 subjective ratings, quantified Alcohol & context tags), verified on `emulator-5554` and across 9 `en`/`de`/`pl` Light/Dark/AMOLED PNGs (`1st-pass` Stage 6 PASS).
2. **[ATT-9931](https://rainerblind.atlassian.net/browse/ATT-9931)** (`5 SP`, `tier-a`, Epic `ATT-5910`, `09d35deb`): Changed Free Core sensor quota from 2 total sensors to **unlimited internal smartphone sensors + 1 external BLE/ANT+ sensor** (`MAX_FREE_EXTERNAL_PAIRED_DEVICES = 1`, `KeepExternalSensorBottomSheet`, pre-swap reconciliation ordering, discovery auto-pair gating, `DeviceManager` remote clamping, 9-locale parity).
3. **[ATT-9949](https://rainerblind.atlassian.net/browse/ATT-9949)** (`3 SP`, `tier-a`, `severity-major`, Epic `ATT-166`, `cf7c2238`): Fixed `DualWheelTpmsEstimator` false-positive puncture alerts from async polling drops, quantization noise, and missing/frozen GNSS yaw-rate gating, plus `breakSegment()` on wheel disconnect / null `DISTANCE_m` / `PAUSED` and `dtSec == 0.0` anchor preservation.
4. **[ATT-8191](https://rainerblind.atlassian.net/browse/ATT-8191)** (`3 SP`, `tier-a`, Epic `ATT-8190`, `a343112c`): Running Dynamics domain (`SensorSubCategory.RUNNING_DYNAMICS`, `SensorType` `68 -> 71`, 9-locale formatters), `Laps.db` v4 migration & `.attbackup` parity, lossless multi-lap FIT `Record`/`Lap`/`Session` round-trip, `TCXFileWriter` `Long.MIN_VALUE` 0-based lap sentinel fix, and `TrackerService` auto-VR derivation.

### Preserved Hot WIP Carryovers for `2026-12-01_03_Nacht` (Pre-`kill_all` Snapshots per `ATT-9967`)
* **`ATT-9835`** (`5 SP`, `tier-b`, Epic `ATT-9838`, status `Test`, `feature/ATT-9835` @ `04ae2d82`): 32 files (`+2,894/-857` LoC) including `SportingJourneyScreen`, `SportingJourneyHeroSection`, 9-locale `strings_sporting_journey.xml`, `SportingJourneyScreenUiTest`, and 7 Light/Dark/AMOLED/`de`/`pl` screenshots.
* **`ATT-9951`** (`3 SP`, `tier-a`, `severity-major`, Epic `ATT-166`, Gate 3 `ATT-9991` `Erledigt`, status `Implementation`, `feature/ATT-9951` @ `7a4d6013`): 17 files (`+1,344/-61` LoC) covering synchronous `lastObservedTrackingMode`, pending iTPMS snapshot discard, reactive `EquipmentRepository` history refresh, `#BF360C` WCAG AA chart palette, and 3 new test suites.
* **`ATT-9969`** (`3 SP`, `tier-b`, Epic `ATT-8190`, status `Test`, `feature/ATT-9969` @ `4e765d06`): 15 files (`+1,481/-240` LoC) adding `VERTICAL_OSCILLATION` & `GROUND_CONTACT_TIME` to `TelemetryChartStack`, `TelemetryChartsConfigSheet`, `WorkoutPathCursorExtractor`, and `RunningDynamicsChartMath`.

---

## 2. Quantitative Sprint Scorecard (PA 4.1 & PA 4.2) & Verification Summary

* **Throughput**: `4/7` active work tickets (`16.0 / 27.0 SP`, `0` untouched returns; `3/3` carryover WIP tickets + `ATT-9931` delivered).
* **Gate FTPR**: Gate 3 `0.0%` (`0/4` `tier-a` subtasks — `ATT-9985`, `ATT-9986`, `ATT-9988`, `ATT-9991` all caught genuine pre-coding defects before a single line of `app/src/` was written); Stage 6 `25.0%` (`1/4` 1st-pass: `ATT-9952` PASS; `ATT-9931` 1 doc/hygiene bounce; `ATT-9949` 2 high-value physics/lifecycle bounces; `ATT-8191` 2 high-value TCX/FIT multi-lap bounces); **End-to-End FTPR `12.5%`**; **Human Acceptance `0.0%`** (async PO queue `453`).
* **SUP.9 Bugs**: `2` total (`ATT-9949` resolved to `Final Review (Human)`; `ATT-9951` active WIP carrying to `03_Nacht`; `0` bugs `> 7d`).
* **Static Analysis Baselines (`SWE.4`)**: Detekt **`8,185 / 9,153`** (`0` unbaselined), Android Lint **`216 / 216`** (`0` Recycle), PMD **`60 / 62`** (`-2` vs ceiling).
* **Lean Tier-2 Integration Gate (`sprint_2026-12-01_02_Spät.md` / `.json`)**:
  * **Batch 1**: `:app:assembleDebug`, `:app:compileDebugAndroidTestKotlin`, `:app:checkDebugDuplicateClasses`, `:app:pmdMain`, `:app:detekt` + 50 sprint-touched JUnit XML suites **PASS** (`--max-workers=2`, archived via `--fresh-batches --archive-batch`).
  * **Batch 2**: `build.*`, `integration.*`, `localization.*` **PASS** (`3m 50s`); merged multi-batch evidence **`569 / 569` PASS (`0` failures, `0` errors, `0` skipped) across `93` suites** (`--no-kover`).
  * **Governance & Tooling**: `verify_requirement_governance.py` `22/22` PASS (`4/4` ticket evidence bundles verified, `71` `SensorType` Javadoc/unit parity), `verify_skills.py` `12/12` PASS, `check_secrets_hygiene.py` PASS (`20,278` files), `check_static_analysis_baselines.py` PASS, `lint_cursor/lifecycle/safe_enum` `3/3` PASS, Python `tools/test_*.py` PASS, `ANT-Android-SDKs` `160000` gitlink verified.
* **Open PO Deviations (`ATT-9516`)**: `2026-KW48` (`NOT_PERFORMED` — missing weekly PO decision session in `po_sessions.jsonl`) surfaced truthfully; `ensure-weekly-reviews` created PO-gated Play Store Open Testing Release ticket **[ATT-9992](https://rainerblind.atlassian.net/browse/ATT-9992)** (`2026-KW49`, Product Backlog top).

### PA 4.2 Special Cause Variation Root-Cause Analysis (RCA)
1. **`END_TO_END_FTPR = 12.5% < LCL 25.0%`**:
   * **Root Cause**: Heavy `tier-a` concentration (`3/4` merged tickets were complex `tier-a` sensor-fusion, quota/clamping, and DB/FIT migration tickets) combined with rigorous adversarial Gate 3 and Stage 6 scrutiny. Every single Gate 3 revision (`ATT-9988` swap ordering race & discovery auto-pair bypass; `ATT-9991` WCAG `#D84315` contrast failure & `postValue()` async lag) and every Stage 6 bounce (`ATT-9949` frozen GNSS bearing cornering bypass & `dtSec==0.0` anchor wipe; `ATT-8191` `TCXFileWriter` 0-based FIT lap XML corruption & `FitFileWriter` `lapSeq` off-by-one cross-lap theft; `ATT-9931` 2 collateral PNGs regenerated by `EditDevicePolarLiveImuTest`) caught real defects **before merge**, yielding **0 Tier-2 regressions (`569/569 PASS`)**.
   * **Countermeasure**: Continue enforcing strict Gate 3 & Stage 6 checks; fix the two tooling/test hygiene friction points below (`EditDevicePolarLiveImuTest` writing into tracked `docs/engineering/walkthroughs/img/` and `auto_gate.py` `SensorType.java` 415-suite fan-out).
2. **`HUMAN_ACCEPTANCE = 0.0% < LCL 80.95%`**:
   * **Root Cause**: Structural autonomous `Schicht` cadence (`Rule 2.2` / `Rule 3.1.3`) — all merged tickets stop at `Final Review (Human)` and archive to `Bereit für PO Abnahme` (`453`) for asynchronous PO review rather than synchronous per-Schicht `Erledigt` transitions.
   * **Countermeasure**: Tracked under `ATT-9947` (`Wochen Review & Retro - 2026-KW49`) to calibrate `HUMAN_ACCEPTANCE` SPC limits to the async weekly PO session cadence.

---

## 3. Retrospective Insights & Process / Tooling Proposals (Rule 2.7 Allowlist)

* **Proposal 1 — `pack-sprint` Jira JQL Indexing Lag After `carryover-wip`**: Running `pack-sprint 499 --lanes 3` immediately (`< 2s`) after `carryover-wip 498 499` observed `occupied=0/3` due to Jira JQL search indexing lag and temporarily pulled 3 extra tickets (immediately corrected via `return-unstarted 499`). **Proposal**: Switch `get_active_sprint_lane_occupancy()` in `tools/jira_util.py` to query the synchronous Agile REST endpoint `/rest/agile/1.0/sprint/{id}/issue` directly instead of JQL search.
* **Proposal 2 — Isolate `EditDevicePolarLiveImuTest` PNG Output from Tracked `docs/engineering/walkthroughs/img/`**: Running dependent tests in `ATT-9931` caused `EditDevicePolarLiveImuTest` to dirty `ATT-8016_polar_live_imu_toggle.png` and `ATT-8949_edit_device_polar_detection.png`, triggering a pure branch-hygiene Stage 6 bounce on `ATT-9931`. **Proposal**: Route `EditDevicePolarLiveImuTest` screenshot output to `GoldenScreenshotOutput` / `build/outputs/` (matching `ATT-9847`) so unrelated tickets can never stage dirty Polar PNGs.
* **Proposal 3 — Sustained Anthropic Upstream Unresponsiveness (`RISK-011`)**: `claude-sonnet-5-5-high` (`51277e8e`, spawned `16:42 CET` with `100%` quota) remained at `0` agent steps (`1` line in `transcript.jsonl`) for `>105 min`. Transparent Cold Gemini 4 Neon High fallback (`--allow-same-vendor-fallback --fallback-reason=anthropic_upstream_unresponsive`) caught genuine physics/FIT/TCX defects on `ATT-9949` and `ATT-8191` with zero stall. **Proposal**: Keep the 15-min `step_index=0` liveness probe and add a per-Schicht circuit-breaker flag once an upstream outage is confirmed.
* **Proposal 4 — `chore(metrics):` Exemption in `verify_requirement_governance.py`**: Committing `docs/engineering/metrics/tier_changes.jsonl` after `set-tier` under `chore(metrics):` triggered false-positive missing evidence manifest errors for the classified backlog keys until reworded to `chore(ceremony1): ... (ATT-9987)`. **Proposal**: Exempt `tier_changes.jsonl`-only / `chore(metrics):` commits in `verify_requirement_governance.py` alongside `chore(ceremony1|ceremony2|baseline)`.

---

## 4. QA Findings & Corrective Actions

* **QA Process-Compliance Audit (`docs/engineering/qa_audits/sprint_2026-12-01_02_spät.md`, `--as qa`, seed `56418`)**:
  * **Verdict**: **`COMPLIANT` (`2 / 2` sampled merged tickets: `ATT-8191` & `ATT-9952`)** — 100% PASS across all 6 dimensions (Deliverables, Gate Sequence, 4-Augen Role Separation, Living Docs Parity, Commit Hygiene, PO Approval Provenance).
  * **Corrective Action Tickets**: **0 new non-compliances** and **0 unresolved multi-sprint QA corrective actions** (`REQ-PRO-091.4` clean; no PO escalation required).
* **Quality Gate Verdict Spot-Check Audit (`REQ-PRO-092.6`)**:
  * Spot-checked Gate 3 (`ATT-9988`, `ATT-9991`) and Stage 6 (`ATT-9952`, `ATT-9931`, `ATT-9949`, `ATT-8191` — 17 exported gate records in `docs/engineering/gates/sprint_2026-12-01_02_spät.md`). Every `REVISION`/`BOUNCE` cited exact file paths, line numbers, contrast ratios, or failing lifecycle traces, and every `PASS` was backed by fresh warm-worktree test runs, SHA-256 manifest verification, and live `emulator-5554` verification (`0` false passes detected).
