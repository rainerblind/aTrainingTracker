# Post-Hoc Anthropic Claude Stage 6 Re-Review Queue (`ATT-10105` / `Q49-01` / `ATT-10050` S-01)

**Document ID**: `DOC-QA-REREVIEW-QUEUE`  
**Version**: 1.0.14  
**Status**: Active (PO Option C Retrospective Waiver Recorded 2026-12-14)  
**Owner**: QA / Second-Vendor Governance (`ATT-232`, `Rule 3.3`, `REQ-PRO-160.4`, `REQ-PRO-166`) — **Execution Owner**: `Schicht Coordinator` (`--as coordinator`, `ATT-10516`)  
**Scope**: Deterministic retrospective Anthropic Claude (`claude-opus-5-5-high` `M402` or `claude-sonnet-5-5-high` `M405`) cold-review queue for `tier-a` tickets integrated under same-vendor Gemini fallback during upstream outages (`RISK-011`).

> [!IMPORTANT]
> **Non-Retroactive Honesty Notice (`ATT-10050` S-01 / `REQ-PRO-160.2`)**: The `anthropic_upstream_outage` rule path introduced by `ATT-10105` (`Rule 3.3`, `aspice_governance.md` v`1.0.48`) is strictly **forward-looking**. The `36` historical 2026-KW49 (`2026-11-29`..`2026-12-06`) `tier-a` same-vendor fallbacks below remain transparently classified as KW49 process deviations (`Q49-01`) until audited retrospectively by an authentic Anthropic Claude reviewer (`independent=true`, `plan_model` in `{MODEL_PLACEHOLDER_M402, MODEL_PLACEHOLDER_M405}`). No unauthorized Jira backlog tickets were created (`Rule 5.1`); this ledger is surfaced directly to the PO via `tools/method_scorecard.py`.

> [!WARNING]
> **2026-KW50 Pre-`ATT-10105` PO Deviation Notice (`ATT-10399` Findings `Q50-01` & `Q50-03` / `ATT-10501`)**: Between `2026-12-06` and `2026-12-10 22:43 CET` (prior to `ATT-10105` commit `4232230f`), `30` squashed `tier-a` tickets (`31` total including pre-`ATT-10105` bounces on `ATT-10383`; `45` fallback verdict rows) bypassed second-vendor Anthropic Claude review using uncontrolled free-text `fallback=` strings (`39` rows across `9` variants), Sonnet-only probing without Opus (`M402`), missing `quota_probe` (`13` rows), and `11` cross-ticket reused probe IDs (`2ee9c317` `7x`, `14963674` `4x`, `7a28ce53` `3x`, `7b948c13` `3x`, `9d965cab` `3x`, `ca47dc48` `3x`, `8fe9d6a6` `3x`, `1b9f3a97` `2x`, `3e975186` `2x`, `3f8abc48` `2x`, `779ab943` `2x` — plus `025bfdb5` reused across `ATT-10148`/`ATT-10153`). Additionally, `2` compliant post-`ATT-10105` fallbacks (`ATT-10383`, `ATT-10433`) were omitted before manual queuing started at `2026-12-11_01_Früh`. All `32` omitted KW50 tickets are backfilled below (`10` `P0`, `12` `P1`, `10` `P2`) alongside the `10` KW50 forward rows so `PO` out-of-band Claude prioritization and `P0`-first Coordinator drainage (`ATT-10516`) have `100%` coverage.

> [!IMPORTANT]
> **PO Weekly Decision (`2026-12-14`, `ATT-10246`, Option C — Retrospective Queue Waiver & Live-Budget Policy)**: Product Owner (`Rainer Blind`) formally **waived retrospective Claude re-review** of the historical KW49/KW50 backlog below (all tickets were individually PO-verified/accepted and M4 Pixel 10 field testing is active). Going forward, independent Anthropic Claude review remains the preferred control **strictly while Claude token budget and uptime allow**; once Claude quota is exhausted or unavailable, truthful same-vendor Gemini fallback is accepted without accumulating retrospective re-review debt (100% of available Claude budget is reserved for live `tier-a` Stage 6 reviews and weekly QA/ASPICE audits). Historical rows below are preserved verbatim for audit traceability (`test_method_scorecard.py` parity) pending post-`V5.0.0` tooling simplification (`ATT-10406`).

## Queue Summary (2026-KW49 + 2026-KW50 Cohorts)

* **Total Queued `tier-a` Same-Vendor Fallback Tickets**: `79` (`19` `P0` Critical / Data-Loss / DB Migration + `27` `P1` `severity-major` + `33` `P2` Standard `tier-a`)
  * *2026-KW49 Baseline Cohort*: `36` (`5` `P0` + `10` `P1` + `21` `P2`)
  * *2026-KW50 Backfill Cohort (`Q50-01` / `Q50-03`)*: `32` (`10` `P0` + `12` `P1` + `10` `P2`)
  * *2026-KW50 Forward Cohort (`2026-12-11_01_Früh`+)*: `11` (`4` `P0` + `5` `P1` + `2` `P2`)
* **Verification Workflow**: For each `PENDING` row, spawn an independent Anthropic Claude reviewer (`claude-opus-5-5-high` `M402` or `claude-sonnet-5-5-high` `M405`), inspect `git show <Squash SHA>`, verify no latent defects escaped same-vendor Stage 6, record findings (filing any genuine defect via `create-issue` per `Rule 5.1`), and update the row status from `PENDING` to `COMPLETED` with reviewer conversation ID and `planModel`.

## Coordinator-Owned `P0`-First Drainage Workflow (`ATT-10516` / `C50-07`)

* **Execution Owner**: The active **`Schicht Coordinator`** (`--as coordinator`) owns draining `PENDING` rows during normal `Schicht` windows whenever Anthropic Claude (`M405` / `M402`) is responsive.
* **Strict Priority Order (`P0` $\to$ `P1` $\to$ `P2`)**: Query `python3 tools/jira_util.py post-hoc-rereview-next [--limit N]` to pull the next `PENDING` batch in strict **`P0` first**, then **`P1`**, then **`P2`** order. Never pull `P1`/`P2` rows ahead of open `P0` rows.
* **Per-Row Execution & Provenance Contract**:
  1. Spawn a fresh, read-only Anthropic Claude reviewer (`agentapi new-conversation --model=claude-sonnet-5-5-high`, falling back to `claude-opus-5-5-high` `M402` if `M405` stalls or has `0%` quota — never a Google model).
  2. Supply the ticket key, `git show <Squash SHA>`, and `docs/engineering/test_evidence/tickets/<KEY>/` bundle path.
  3. Verify via `agentapi get-conversation-metadata` that `planModel` is in `{"MODEL_PLACEHOLDER_M405", "MODEL_PLACEHOLDER_M402"}` (Claude Non-Simulation Protocol).
  4. If Claude uncovers a latent defect, file a Backlog `Bug` ticket via `python3 tools/jira_util.py --as coordinator create-issue ... --follow-up-of=<KEY>` (`Rule 5.1`, `Rule 3.1.4`).
  5. Update the row's `Status` cell atomically via `python3 tools/jira_util.py post-hoc-rereview-complete <KEY> --conv-id <CONV_ID> --plan-model <MODEL_PLACEHOLDER_M405|MODEL_PLACEHOLDER_M402> --defects <N> [--followups ATT-XXXX,...]`, writing:
     `` `COMPLETED` (`conv_id=<CONV_ID>`, `planModel=<MODEL_PLACEHOLDER_M405|MODEL_PLACEHOLDER_M402>`, `defects=<N>`) ``
     *(plus `, followup=<KEYS>` when follow-up defect ticket(s) were filed)*.
* **Scorecard Visibility**: `tools/method_scorecard.py` (`read_post_hoc_rereview_queue()`, `render_scorecard_markdown()`) parses this contract to report queue completion progress (`completed/total`, `P0` pending) and **Claude defect-catch rate** (`claude_defect_catch_rate_percent` = % of `COMPLETED` Claude re-reviews catching $\ge 1$ latent defect).

---

## P0 — Critical / Data-Loss / DB Migration / FGS Priority (`5` Tickets)

| Priority | Ticket | Squash SHA | Resolved (UTC/CET) | Severity / Risk Area | Recorded KW49 Fallback Reason | Stale Probe Note (`S-01`) | Status |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| P0 | `ATT-9939` | `bd4706c0` | 2026-12-01 | `severity-critical` · TrackerService session isolation, Stop & Trim anchor, degraded rehydrate | `anthropic_upstream_unresponsive` | No `quota_probe` | `PENDING` |
| P0 | `ATT-9943` | `a3c5af14` | 2026-12-01 | `severity-major` · Eliminate TrackerService Main-Thread SQLite I/O & post-processing durability | `anthropic_upstream_unresponsive` | No `quota_probe` | `PENDING` |
| P0 | `ATT-9940` | `3e2d66e2` | 2026-12-01 | `severity-major` · TrackerService & WorkoutPostProcessingService FGS promotion & START safety | `anthropic_upstream_unresponsive` | No `quota_probe` | `PENDING` |
| P0 | `ATT-9949` | `cf7c2238` | 2026-12-02 | `severity-major` · DualWheelTpmsEstimator false-positive puncture alerts (async polling race) | `anthropic_upstream_unresponsive` | No `quota_probe` | `PENDING` |
| P0 | `ATT-10052` | `ee3a32a7` | 2026-12-04 | DB migration · Built-in Gravel & Hike default sport types with non-destructive migration | `anthropic_upstream_outage_e91b05a0_0steps_438m` | Reused `e91b05a0` (438m) | `PENDING` |

---

## P1 — Remaining `severity-major` Sensor, Fusion & Persistence Tickets (`10` Tickets)

| Priority | Ticket | Squash SHA | Resolved (UTC/CET) | Severity / Risk Area | Recorded KW49 Fallback Reason | Stale Probe Note (`S-01`) | Status |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| P1 | `ATT-9928` | `51a64192` | 2026-12-04 | `severity-major` · Newly discovered/auto-paired BLE sensors fail to stream live values | `claude_upstream_outage` | Contradictory `0%` probe | `PENDING` |
| P1 | `ATT-9942` | `874727a4` | 2026-12-01 | `severity-major` · LiveWorkoutSession NaN/altitude bounds & AutoPauseManager visibility | `anthropic_upstream_unresponsive` | No `quota_probe` | `PENDING` |
| P1 | `ATT-9951` | `a91132b3` | 2026-12-03 | `severity-major` · Wheel circumference history wiped by `clearBreadcrumbs` | `anthropic_upstream_unresponsive` | `59fc7586` (165m) | `PENDING` |
| P1 | `ATT-9954` | `ebb9cb26` | 2026-12-02 | `severity-major` · 1s `WORLD_YAW_RATE_radps` phase lag & ERTS cornering | `anthropic_upstream_unresponsive_conv_5ee10752_0_steps_4h22m` | Reused `5ee10752` | `PENDING` |
| P1 | `ATT-9955` | `4da787be` | 2026-12-02 | `severity-major` · Reject stale held wheel speeds during stops in ATT-Fused/ERTS | `anthropic_upstream_unresponsive_conv_4138b099_0_steps_17m` | `4138b099` (17m) | `PENDING` |
| P1 | `ATT-9956` | `1dbfb8fd` | 2026-12-03 | `severity-major` · Re-inflate ATT-Fused EKF covariance on pause-resume & cold-start gate | `anthropic_upstream_outage_0_steps_f027be38` | Reused `f027be38` | `PENDING` |
| P1 | `ATT-10006` | `512034f2` | 2026-12-05 | `severity-major` · Polar BLE streaming reconnect backoff cap & state preservation | `anthropic_upstream_unresponsive` | Reused `c04c95e8` | `PENDING` |
| P1 | `ATT-10008` | `21140302` | 2026-12-05 | `severity-major` · Preserve non-empty `.polar_raw.csv.gz` sidecar during offline RR backfill | `anthropic_upstream_unresponsive` | Reused `a4785a19` | `PENDING` |
| P1 | `ATT-10010` | `74fd64c7` | 2026-12-05 | `severity-major` · ATT-Fused live speed/distance GNSS position-snap chord inflation | `anthropic_upstream_unresponsive` | Reused `bcce9057` | `PENDING` |
| P1 | `ATT-10034` | `4cd4605c` | 2026-12-04 | `severity-major` · iTPMS wheel circumference calibration failing to lock on real rides | `anthropic_upstream_outage_0_steps` | Reused `f1d5ae27` | `PENDING` |

---

## P2 — Remaining KW49 `tier-a` Fallback Tickets (`21` Tickets)

| Priority | Ticket | Squash SHA | Resolved (UTC/CET) | Risk Area | Recorded KW49 Fallback Reason | Stale Probe Note (`S-01`) | Status |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| P2 | `ATT-6291` | `e7604e49` | 2026-12-05 | Monetization & Pioneer Cutoff paywall activation | `anthropic_upstream_unresponsive` | Reused `bcce9057` | `PENDING` |
| P2 | `ATT-8191` | `a343112c` | 2026-12-02 | Running Dynamics domain, SQLite persistence & FIT round-trip | `anthropic_upstream_unresponsive` | No `quota_probe` | `PENDING` |
| P2 | `ATT-9851` | `6d0a4760` | 2026-12-02 | Zero-OpenGL Offline OSM tile-stitched previews | `anthropic_upstream_unresponsive_conv_1f39d6b5_0_steps_84m` | `1f39d6b5` (84m) | `PENDING` |
| P2 | `ATT-9895` | `c33c2601` | 2026-11-30 | Pause locations & durations on workout detail map | `anthropic_upstream_unresponsive` | 3 stalled convs (`e0bbca6e`) | `PENDING` |
| P2 | `ATT-9931` | `09d35deb` | 2026-12-02 | Free Core sensor quota policy update | `anthropic_upstream_unresponsive` | No `quota_probe` | `PENDING` |
| P2 | `ATT-9948` | `164a2247` | 2026-12-01 | Suppress iTPMS tire pressure warnings until calibrated | `anthropic_upstream_unresponsive` | No `quota_probe` | `PENDING` |
| P2 | `ATT-9957` | `755e0b2f` | 2026-12-03 | Remove standalone Barometer & Topographic DEM modes | `anthropic_upstream_outage_fe60f8d0_0_steps_75m` | No `quota_probe` (`fe60f8d0`) | `PENDING` |
| P2 | `ATT-9968` | `4a921e35` | 2026-12-03 | PhoneCarriageClassifier `RUN_HANDHELD` calibration | `claude_upstream_outage` | Contradictory `0%` probe | `PENDING` |
| P2 | `ATT-9970` | `3551f839` | 2026-12-02 | Smartphone Hip-Belt Running Dynamics estimator | `anthropic_upstream_unresponsive_conv_5ee10752_0_steps_1h20m` | Reused `5ee10752` | `PENDING` |
| P2 | `ATT-9971` | `f5c2fdc4` | 2026-12-01 | Morning Check sleep duration input via Bedtime/Wake-up | `anthropic_upstream_unresponsive` | No `quota_probe` | `PENDING` |
| P2 | `ATT-9982` | `0e8ca2a6` | 2026-12-01 | Weekly PO-approved Play Store Open Testing beta release workflow | `anthropic_upstream_unresponsive` | No `quota_probe` | `PENDING` |
| P2 | `ATT-9989` | `8d6b5e9e` | 2026-12-02 | iTPMS GNSS baseline calibration 95% confidence gate | `anthropic_upstream_unresponsive_conv_5ee10752_0_steps_1h` | Reused `5ee10752` | `PENDING` |
| P2 | `ATT-9990` | `af9871f6` | 2026-12-02 | PhoneCarriageClassifier `BIKE_JERSEY_BACK` vs `BIKE_FRONT_POCKET` | `anthropic_upstream_unresponsive_conv_5ee10752_0_steps_15m` | Reused `5ee10752` | `PENDING` |
| P2 | `ATT-10007` | `a04f4017` | 2026-12-04 | Polar H10 offline backfill `RR_INTERVAL` & per-device Polar data | `anthropic_upstream_outage_0_steps` | Reused `f1d5ae27` | `PENDING` |
| P2 | `ATT-10011` | `085a2752` | 2026-12-05 | Virtual `STEP_LENGTH` and `VERTICAL_RATIO` on `ATT_FUSED`/ERTS | `anthropic_upstream_unresponsive` | Reused `a4785a19` | `PENDING` |
| P2 | `ATT-10014` | `d0095748` | 2026-12-03 | Polar Shared Session Battery Sync | `anthropic_upstream_outage_0_steps_75m_f027be38` | Reused `f027be38` | `PENDING` |
| P2 | `ATT-10015` | `24e62957` | 2026-12-03 | Polar Live IMU Battery Polling (GATT `0x2A19` 5-min poll) | `anthropic_upstream_outage_0_steps_145m_f027be38` | Reused `f027be38` | `PENDING` |
| P2 | `ATT-10035` | `f032bf2d` | 2026-12-04 | Persist partial iTPMS wheel circumference calibration blocks | `anthropic_upstream_outage_e91b05a0_0steps_52m` | Reused `e91b05a0` | `PENDING` |
| P2 | `ATT-10046` | `abd4c929` | 2026-12-05 | Offline `.hgt` DEM packs reader, import/storage & offline lookup | `anthropic_upstream_unresponsive` | Reused `a4785a19` | `PENDING` |
| P2 | `ATT-10053` | `744a9e37` | 2026-12-05 | Sport-specific Offline OSM render theme hierarchy & persistence | `anthropic_upstream_unresponsive` | Reused `c04c95e8` | `PENDING` |
| P2 | `ATT-10056` | `9306d01e` | 2026-12-05 | Respect user-configured search timeout for Polar BLE sensors | `anthropic_upstream_unresponsive` | Reused `bcce9057` | `PENDING` |

---

## 2026-KW50 Backfill Cohort (`Q50-01` / `Q50-03` — `32` Omitted Tickets: `10` `P0`, `12` `P1`, `10` `P2`)

| Priority | Ticket | Squash SHA | Resolved (UTC/CET) | Severity / Risk Area | Recorded KW50 Fallback Reason | Stale Probe Note (`S-01`) | Status |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| P0 | `ATT-10148` | `91e85b63` | 2026-12-06 | `severity-critical` · Live cockpit 1-Hz altitude input wipe, European decimal-comma, route fallback & `POWER_TO_WEIGHT` zone | `anthropic_backend_stall` | Reused `7b948c13` (3x, 258m@step0), `9d965cab` (3x, 246m@step0), `025bfdb5` (2x, 56m@step0); Sonnet+Opus probed | `PENDING` |
| P0 | `ATT-10153` | `9788c5a2` | 2026-12-06 | `severity-critical` · `ui/aftermath/` stale `CropWorkoutViewModel` re-crop corruption, Null-Island/§2.4 apex & NaN/OOM | `anthropic_backend_stall` | Reused `7b948c13` (3x, 290m@step0), `9d965cab` (3x, 278m@step0), `025bfdb5` (2x, 90m@step0); Sonnet+Opus probed | `PENDING` |
| P0 | `ATT-10154` | `e7ece674` | 2026-12-06 | `severity-critical` · `ui/aftermath/` Main-thread SQLite, spatial scoring, list sort/filter, `CancellationException` & leaks | `anthropic_backend_stall` | Reused `7b948c13` (3x, 22m@step0), `9d965cab` (3x, 10m@step0); Sonnet+Opus probed | `PENDING` |
| P0 | `ATT-10147` | `d0fd40bd` | 2026-12-07 | `severity-critical` · `ui/tracking/` Compose snapshot-state composition writes, recovery dialog & NaN/width crashes | `anthropic_upstream_outage` (pre-`ATT-10105` free-text) | Sonnet-only probe `94bb8e90` (>10m@step0); Opus not probed; no `probe_conv_id` | `PENDING` |
| P0 | `ATT-10141` | `9c364163` | 2026-12-08 | `severity-critical` · `BANALServiceRepository` & `ItpmsSessionCoordinator` 1-Hz loop, rehydration/binding races & GPS | `claude_upstream_outage` (pre-`ATT-10105` free-text) | Probes `0b9f53db` (16m+) & `5361ffe2` (5m+, `<10m` stall criterion); no `conv_id` | `PENDING` |
| P0 | `ATT-10142` | `6b077b38` | 2026-12-08 | `severity-critical` · `KnownLocationsRepository` DB-thread network starvation & `RoutesRepository` pagination/I/O | `anthropic_m405_upstream_stall_4e1b5034` | Sonnet-only `4e1b5034` embedded in reason; no `quota_probe`; Opus not probed | `PENDING` |
| P0 | `ATT-10111` | `2f53441f` | 2026-12-09 | `severity-critical` · `CyclingPowerMetricsDevice` reset, `ANTBikeRadarDevice` scalar sensors & API 26–30 BLE gate | `anthropic_upstream_outage` (pre-`ATT-10105` free-text) | Reused Sonnet-only `3e975186` (2x, ~111m old); Opus not probed; truncated `quota_probe` | `PENDING` |
| P0 | `ATT-10134` | `4a407558` | 2026-12-09 | `severity-critical` · `TrackingViews` cross-sport layout corruption, v4 duplicate-row upgrade & DDL exceptions | `anthropic_upstream_outage_probe_2ee9c317` | Reused `2ee9c317` (7x, 255m@step0); Sonnet-only; Opus not probed | `PENDING` |
| P0 | `ATT-10135` | `030b59a0` | 2026-12-09 | `severity-critical` · Unclosed `SQLiteStatement` leaks, blocking `Geocoder` in SQLite locks & cross-DB mutations | `anthropic_upstream_outage_probe_2ee9c317` | Reused `2ee9c317` (7x, 10m & 68m@step0); Sonnet-only; Opus not probed | `PENDING` |
| P0 | `ATT-10323` | `693be348` | 2026-12-09 | `severity-critical` · Auto-Pause split-brain deadlock when queued pause broadcast races 1-Hz tick | `anthropic_upstream_outage_probe_2ee9c317` | Reused `2ee9c317` (7x, 410m@step0); Sonnet-only; Opus not probed | `PENDING` |
| P1 | `ATT-10143` | `374282c0` | 2026-12-07 | `severity-major` · `RaceResultsStore` standalone duplicate, `WorkoutSensorMergeRepository` & non-atomic deletions | `claude_upstream_outage_step0_1b9f3a97` | Reused `1b9f3a97` (2x); no `quota_probe`; Opus not probed | `PENDING` |
| P1 | `ATT-10149` | `016d1cbe` | 2026-12-07 | `severity-major` · `ui/tracking/` ViewModel leaks, off-screen 1-Hz, Main-thread SQLite, `!!` & dead code | `anthropic_upstream_outage` (pre-`ATT-10105` free-text) | Reused `3f8abc48` (2x, >22m); truncated Opus UUID `9df38fd0-72b6-4270-b013` (`Q50-04`) | `PENDING` |
| P1 | `ATT-10322` | `7b86d186` | 2026-12-08 | `severity-major` · Preserve BLE wheel distance accumulation across mid-workout GATT disconnects | `claude_api_outage` | Reused `7a28ce53` (3x, 10+m@step0); Sonnet-only; Opus not probed | `PENDING` |
| P1 | `ATT-10113` | `c67067e2` | 2026-12-09 | `severity-major` · Polar GATT & ACC concurrency: alias-aware mutex, paired-only check & lease races | `anthropic_upstream_outage_probe_2ee9c317` | Reused `2ee9c317` (7x, 10m@step0); Sonnet-only; Opus not probed | `PENDING` |
| P1 | `ATT-10114` | `a0e7dcb0` | 2026-12-09 | `severity-major` · Sensor/filter pipeline finite gate, monotonic clock, bounds & accumulator ordering | `anthropic_upstream_outage_probe_2ee9c317` | Reused `2ee9c317` (7x, 10m & 48m@step0); Sonnet-only; Opus not probed | `PENDING` |
| P1 | `ATT-10136` | `2c28bdc7` | 2026-12-09 | `severity-major` · SQLite timestamp TEXT comparison, SQL interpolation, thread-unsafe EXIF format | `claude_api_outage` | Reused `779ab943` (2x, 118+m@step0); Sonnet-only; Opus not probed | `PENDING` |
| P1 | `ATT-10293` | `82caaa95` | 2026-12-09 | `severity-major` · Prevent ERTS post-workout distance freeze, +-35% slope spikes & indoor-stop inflation | `anthropic_upstream_outage_probe_2ee9c317` | Reused `2ee9c317` (7x, 307m@step0); Sonnet-only; Opus not probed | `PENDING` |
| P1 | `ATT-10295` | `f61bf22e` | 2026-12-09 | `severity-major` · Suppress Polar Verity Sense running cadence spikes from stationary phone-handling | `anthropic_upstream_outage_probe_2ee9c317` | Reused `2ee9c317` (7x, 366m@step0); Sonnet-only; Opus not probed | `PENDING` |
| P1 | `ATT-10115` | `f4fb4f32` | 2026-12-10 | `severity-major` · Main-Thread SQLite, 50Hz UI-looper IMU EKF, Cursor leaks, v3 crash & §2.5 backdoors | `anthropic_m405_outage_probe_ca47dc48` | Reused `ca47dc48` (3x); no `quota_probe`; Opus not probed | `PENDING` |
| P1 | `ATT-10294` | `1cb3cef4` | 2026-12-10 | `severity-major` · Unlock ATT Fused live EKF heading & prevent canopy position stall after turn | `anthropic_m405_outage_probe_ca47dc48` | Reused `3e975186` (2x) & `ca47dc48` (3x); no `quota_probe` on Pass 2; Opus not probed | `PENDING` |
| P1 | `ATT-10383` | `3ab34e4f` | 2026-12-10 | `severity-major` · Polar H10 offline RR backfill PMD quiescence, decoupled budget & PFTP 303 | `anthropic_upstream_outage` (Pass 3 compliant; prior bounces `claude_upstream_outage_m405`) | Post-`ATT-10105` Pass 3 compliant fresh Sonnet `8191273f` + Opus `90a359d4` (`conv_id=34bc0de9`); prior bounces reused `8fe9d6a6` (3x) | `PENDING` |
| P1 | `ATT-10433` | `470b5360` | 2026-12-11 | `severity-major` · Unified BLE scan coordinator, learned address types & BT `STATE_ON` recovery | `anthropic_upstream_outage` (`ATT-10105` compliant) | Post-`ATT-10105` compliant: Pass 1 fresh Sonnet `95b1f529` + Opus `0ab7623c`, Pass 2 fresh Sonnet `24511653` + Opus `43cf3f23` | `PENDING` |
| P2 | `ATT-10167` | `7611fc60` | 2026-12-07 | `tier-a` · Update `privacy.md` for V5.0.0, unify `url_privacy` & Health Connect rationale sheet | `claude_upstream_outage_step0_1b9f3a97_37m` | Reused `1b9f3a97` (2x, 37m); no `quota_probe`; Opus not probed | `PENDING` |
| P2 | `ATT-10168` | `14f78056` | 2026-12-07 | `tier-a` · Minimize `AndroidManifest.xml` media & foreground service permissions for Google Play | `anthropic_upstream_outage` (pre-`ATT-10105` free-text) | Reused Sonnet `3f8abc48` (2x, shared with `ATT-10149`); Opus quota 100% not probed | `PENDING` |
| P2 | `ATT-10321` | `8385c64d` | 2026-12-08 | `severity-minor` · Prevent ERTS 10m cold-start altitude cliff across pause gaps & wheel undershoot | `claude_api_outage` | Reused `7a28ce53` (3x, 29+m@step0); Sonnet-only; Opus not probed | `PENDING` |
| P2 | `ATT-10080` | `45224fa8` | 2026-12-09 | `tier-a` · Configurable Golden Cheetah SubSport tags across all relevant sport types | `claude_api_outage` | Reused `7a28ce53` (3x, 108+m) & `779ab943` (2x, 12+m); Sonnet-only; Opus not probed | `PENDING` |
| P2 | `ATT-9813` | `e6ec8c3c` | 2026-12-10 | `tier-a` · Radar V2 persistent dismissible bonding prompt & multi-radar state isolation | `anthropic_m405_outage_probe_14963674` | Reused `ca47dc48` (3x) & `14963674` (4x); no `quota_probe`; Opus not probed | `PENDING` |
| P2 | `ATT-10359` | `440ed21a` | 2026-12-10 | `tier-a` · Derive live `GROUND_CONTACT_BALANCE` (% L / % R) from 200 Hz Polar H10 3D accel | `claude_upstream_outage_m405` | Reused `8fe9d6a6` (3x, >10m/>110m); Sonnet-only; Opus not probed | `PENDING` |
| P2 | `ATT-10360` | `00b46afc` | 2026-12-10 | `tier-a` · Derive confidence-gated Smartphone waist-belt `GROUND_CONTACT_BALANCE` via ROTVEC | `claude_upstream_outage_m405` | Reused `8fe9d6a6` (3x, >95m/>150m); Sonnet-only; Opus not probed | `PENDING` |
| P2 | `ATT-10361` | `28d482eb` | 2026-12-10 | `tier-a` · Harmonize Smartphone vs Polar H10 VO/GCT, damp whip & prevent `RUN_HANDHELD` gaps | `anthropic_m405_outage_probe_14963674` | Reused `14963674` (4x); no `quota_probe`; Opus not probed | `PENDING` |
| P2 | `ATT-10386` | `530b576f` | 2026-12-10 | `tier-a` · Suppress Polar H10 Vertical Oscillation below 130 spm to match GCT & ATT Fused | `anthropic_m405_outage_probe_14963674` | Reused `14963674` (4x); no `quota_probe`; Opus not probed | `PENDING` |
| P2 | `ATT-10387` | `be9c098c` | 2026-12-10 | `tier-a` · Lower ATT Fused Step Length minimum speed threshold from 1.2 to 1.0 m/s | `anthropic_m405_outage_probe_14963674` | Reused `14963674` (4x); no `quota_probe`; Opus not probed | `PENDING` |

---

## 2026-KW50 Forward Cohort (`ATT-10105` Controlled `anthropic_upstream_outage` Fallbacks)

| Priority | Ticket | Squash SHA | Resolved (UTC/CET) | Severity / Risk Area | Recorded Fallback Reason & Fresh Probes | Status |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| P1 | `ATT-10425` | `216a71e6` | 2026-12-11 | `severity-major` · `MyBTLEDevice` per-GATT `configureServices()` reconnect | `anthropic_upstream_outage` (fresh Sonnet `36b6f978` + Opus `dbe888c4`, both 0 steps / 10m) | `PENDING` |
| P2 | `ATT-10381` | `25a6fb38` | 2026-12-11 | `tier-a` · SPL.2 Management Release Approval & cut-off gate (`baseline_manager.py`) | `anthropic_upstream_outage` (Pass 1 `0fb5d25c`/`43646bc5`, Pass 2 `f4dab503`/`dd3897f1`, 0 steps / 10m) | `PENDING` |
| P1 | `ATT-10423` | `fa2d51aa` | 2026-12-11 | `severity-major` · UID-wide BLE scan priority quota, interactive fence & Polar connect accounting | `anthropic_upstream_outage` (Pass 3 fresh Sonnet `5fba2344` + Opus `d70245bb`, 0 steps / 10m) | `PENDING` |
| P1 | `ATT-10112` | `05096e99` | 2026-12-11 | `severity-major` · Harden BLE, ANT+, Radar & `DeviceManager` lifecycles | `anthropic_upstream_outage` (Pass 2 fresh Sonnet `0df7d415` + Opus `47ff2868`, 0 steps / 10m) | `PENDING` |
| P1 | `ATT-10422` | `d69a0220` | 2026-12-11 | `severity-major` · `MyBTLEDevice` pre-activation target GATT service validation & mismatch teardown | `anthropic_upstream_outage` (fresh Sonnet `54bb19d3` + Opus `6a70d682`, both 0 steps / 10m) | `PENDING` |
| P0 | `ATT-10193` | `600fe927` | 2026-12-11 | `severity-critical` · `StravaUploader` non-destructive error handling/cancellation & `StravaEquipmentSynchronizeThread`/`Worker` hardening | `anthropic_upstream_outage` (fresh Sonnet `acb028fb` + Opus `2c720f27`, both 0 steps / 10m) | `PENDING` |
| P0 | `ATT-10198` | `f7ec321f` | 2026-12-11 | `severity-critical` · `BackupOrchestrator` `Mutex`+`FileLock`, `BackupManager` WAL/integrity & cloud `CancellationException` hardening | `anthropic_upstream_outage` (fresh Sonnet `3d8cb9f7` + Opus `079fb43a`, both 0 steps / 10m) | `PENDING` |
| P0 | `ATT-10199` | `5e66b2fa` | 2026-12-12 | `severity-critical` · `MigrationEngine` clobber-free restore, lock/space/rollback hardening, atomic `RestoreJournalManager`, schema & ZIP guards | `anthropic_upstream_outage` (fresh Sonnet `1ab1dcb5` + Opus `2d836a64`, both 0 steps / 10m) | `PENDING` |
| P0 | `ATT-10212` | `4ea59f0b` | 2026-12-12 | `severity-critical` · `SensorQuotaReconciliationManager` cold-start Pro/Pioneer hydration & off-Main I/O + `ProFeatureManager`/`GarageLeagueDetector`/`SupporterBillingClient` concurrency | `anthropic_upstream_outage` (fresh Sonnet `cd33a75f` + Opus `3c9ec8e0`, both 0 steps / 10m) | `PENDING` |
| P1 | `ATT-10463` | `6962daba` | 2026-12-12 | `severity-major` · ATT Fused stationary GNSS-outage ZUPT & throttled footstrike corroboration (`10.6×` replay fix) | `anthropic_upstream_outage` (Pass 1 fresh Sonnet `a4054600` + Opus `e93edd95`, Pass 2 fresh Sonnet `59c094fa` + Opus `952643c7`, all 0 steps / 10m; Claude recovered mid-Schicht at `13:37 CET` for `ATT-10462`/`ATT-10200`) | `PENDING` |
| P2 | `ATT-10384` | `00c9614c` | 2026-12-14 | `tier-a` · Open Source product flavor (`com.atrainingtracker.opensource`), Smaragd badge & Play Billing bypass *(unmerged Bounce 1 fallback; Pass 2 scheduled for `01_Früh`)* | `anthropic_upstream_outage` (Bounce 1 fresh Sonnet `24c243ee` 20m + Opus `6426c303` 10m @ 0 steps; Neon fallback `e528a644` caught 2 test-authenticity defects; Pass 2 pending Claude re-probe) | `PENDING` |
| P1 | `ATT-10481` | `Pending merge` | 2026-12-14 | `severity-major` · Fix forest-canopy GNSS Doppler speed under-reading and ERTS position-vs-distance (-5.6%) shortfall on sensor-free runs | `anthropic_upstream_outage` (probe `8b86a43d-70fe-48ef-b9ed-bfdfddf2e57f`, rev `c41ec4e5-1b69-4414-929d-39a3e913e3bc`, `MODEL_PLACEHOLDER_M532`) | `PENDING` |
| P2 | `ATT-10478` | `Pending merge` | 2026-12-14 | `tier-a` · Fuse Auto-Calibrated Foot Pod (RUN_SPEED) into ATT Fused Live EKF and ERTS Post-Workout Smoother | `anthropic_upstream_outage` (probe `ec139ae9-dca9-4b8d-88f0-05e6bf70446f`, rev `a645c8c5-dea5-4708-a9f4-db41dcae243c`, `MODEL_PLACEHOLDER_M532`) | `PENDING` |
| P2 | `ATT-10482` | `Pending merge` | 2026-12-14 | `tier-a` · Prevent ANTRunSpeedDevice from unconditionally registering and recording dead CALORIES = 0 stream | `anthropic_upstream_outage` (probe `5dc01594-0aef-4236-8e89-21fed2f5c410`, rev `f98062e1-50cd-4b7c-8dde-cd6ef84b2b9b`, `MODEL_PLACEHOLDER_M532`) | `PENDING` |
| P2 | `ATT-10479` | `23df6653` | 2026-12-14 | `tier-a` · ANT+ HRM Page 4 (previousHeartBeatEventTime) lossless RR recovery for single-packet RF drops (deltaC == 2) | `anthropic_upstream_outage` (probe `716cad85-a131-4714-ae09-e1076e78cbbf`, rev `843f22c9-f770-4def-8151-601cd5d6d540`, `MODEL_PLACEHOLDER_M532`) | `PENDING` |
| P1 | `ATT-10480` | `22b86802` | 2026-12-15 | `severity-major` · Fix Smartphone waist-belt GROUND_CONTACT_TIME uphill/low-amplitude collapse and inverted speed/slope correlation | `anthropic_upstream_outage` (Bounce 1 Sonnet `339ad980` + Opus `fc7bacbf`, rev `cef2d6e6`; Pass 2 60-min circuit-breaker probe `ab7f6cd2-5978-4af6-98b1-5a12fb441e35` @ `2026-12-15T00:31:00Z`, rev `7fe51e18-b051-42cf-b010-4b0d1e89724f`, `MODEL_PLACEHOLDER_M532`) | `PENDING` |
| P2 | `ATT-10547` | `81c26510` | 2026-12-15 | `tier-a` · Record raw cycling radar telemetry sidecars (.radar_raw.csv.gz) for offline analysis | `anthropic_upstream_outage` (Pass 1 probe `5731e6f1-39dc-4e3e-beb2-6da2c3cee8be`, rev `a7b72d94-96d1-404d-b736-ed4fbbde6af3`; Pass 2 parallel 3-min probe `88a7ef9c` / `ab7f6cd2-5978-4af6-98b1-5a12fb441e35`, rev `fa34cb0a-302d-46e9-b92f-07a94c30efe2`, `MODEL_PLACEHOLDER_M532`) | `PENDING` |
| P1 | `ATT-10546` | `805a7680` | 2026-12-15 | `severity-major` · Foot Pod auto-calibration fails to converge on waist/body-mounted phones because WORLD_YAW_RATE_radps (< 4 deg/s) resets the 45 m accumul... | `anthropic_upstream_outage` (probe `e08a317f-21ba-4d36-8b25-d43672464fb4`, rev `a5d1b743-663d-4e30-b185-7328446911db`, `MODEL_PLACEHOLDER_M532`) | `PENDING` |
| P2 | `ATT-10548` | `a63fb34d` | 2026-12-15 | `tier-a` · Stabilize continuous radar lateral positioning across curves with breadcrumb-trail projection and smooth overlay animation | `anthropic_upstream_outage` (Pass 2 fresh 3-min parallel probe `fce48729-f94a-4c9f-a55d-b8dc07b179cf`, rev `413b281a-ac84-40a7-8f26-751e137f2994`, `MODEL_PLACEHOLDER_M532`) | `PENDING` |
| P1 | `ATT-10541` | `47df2fc3` | 2026-12-15 | `severity-major` · Guard BANALService.onDestroy() FootPodCalibrationSessionCoordinator cleanup against null base context | `anthropic_upstream_outage` (probe `feffa46b-e598-4ce3-90d7-349650195bc7`, rev `69e7ed2a-da28-4205-a988-b5044352848f`, `MODEL_PLACEHOLDER_M532`) | `PENDING` |
| P1 | `ATT-10545` | `49d4456d` | 2026-12-15 | `severity-major` · Foot Pod multi-second saturation spikes (9.0 m/s) bypass Live EKF and ERTS outlier gating, causing 46 m overshoot and 7.83 m/s smoothed s... | `anthropic_upstream_outage` (probe `feffa46b-e598-4ce3-90d7-349650195bc7`, rev `c77bf091-97f5-43bb-8823-b06a02e40376`, `MODEL_PLACEHOLDER_M532`) | `PENDING` |
| P1 | `ATT-10483` | `13d931ee` | 2026-12-15 | `severity-major` · Smartphone waist-belt GROUND_CONTACT_BALANCE never latches on gyro-equipped phones (Mode B unreachable under GAME_ROTATION_VECTOR, Mode A... | `anthropic_upstream_outage` (probe `38f6d048-33c0-4ac0-b0a1-8fdaf7724b27`, rev `0ac59690-6765-4f52-98ef-a42e3a2bbb19`, `MODEL_PLACEHOLDER_M532`) | `PENDING` |
| P2 | `ATT-10579` | `18601e98` | 2026-12-16 | `tier-a` · Use rear-frame trail-tangent heading in RadarPoseTrailBuffer to reject handlebar steering wobble at long range | `anthropic_upstream_outage` (probe `1e837dd2-b88a-4d04-a9a9-3443c4603cb8`, rev `630f2749-e590-458e-ac80-6680328e5a0a`, `MODEL_PLACEHOLDER_M532`) | `PENDING` |
| P1 | `ATT-10566` | `Pending merge` | 2026-12-16 | `severity-major` · Process-Escape: OfflineTelemetryReplayHarnessTest#tstFil085_4 fails on newly added 2026-12-12_135458.phone_raw.csv.gz (ERTS 9412.59 m vs... | `anthropic_upstream_outage` (probe `59ea0567-2165-491a-9912-34e8f200a50c`, rev `3dd65845-a9b4-489d-bf4b-6f9e5ccc4e88`, `MODEL_PLACEHOLDER_M532`) | `PENDING` |

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.6` | 2026-12-13 | Lane 2 Author (`ATT-10501`, `--as agent1`) | `ATT-10501` | Backfilled all `32` omitted 2026-KW50 `tier-a` same-vendor fallback tickets (`10` `P0`, `12` `P1`, `10` `P2`; bringing total queue to `78` unique rows) with authentic SHAs, dates, severities, `S-01` stale-probe notes, and `Q50-03` KW50 pre-`ATT-10105` PO deviation notice (`REQ-PRO-166.1`). |
| `1.0.0` | 2026-12-10 | Lane 1 Author (`ATT-10105`, `--as agent1`) | `ATT-10105` | Initial deterministic retrospective Claude re-review queue enumerating all `36` authentic 2026-KW49 `tier-a` same-vendor fallback tickets (`P0`=`5`, `P1`=`10`, `P2`=`21`) with squash commit SHAs and `ATT-10050` S-01 stale-probe notes (`REQ-PRO-160.4`). |
| `1.0.1` | 2026-12-11 | Schicht Coordinator (`ATT-10442`) | `ATT-10442` | Appended 2026-KW50 Schicht `2026-12-11_01_Früh` (`528`) controlled `anthropic_upstream_outage` fallback cohort (`4` `tier-a` tickets: `ATT-10425`, `ATT-10381`, `ATT-10423`, `ATT-10112`, all with fresh per-verdict Sonnet+Opus 10-min probe provenance). |
| `1.0.2` | 2026-12-11 | Schicht Coordinator (`ATT-10452`) | `ATT-10452` | Appended 2026-KW50 Schicht `2026-12-11_02_Spät` (`529`) controlled `anthropic_upstream_outage` fallback cohort (`3` `tier-a` tickets: `ATT-10422`, `ATT-10193`, `ATT-10198`, all with fresh per-verdict Sonnet+Opus 10-min probe provenance). |
| `1.0.3` | 2026-12-12 | Schicht Coordinator (`ATT-10464`) | `ATT-10464` | Appended 2026-KW50 Schicht `2026-12-11_03_Nacht` (`530`) controlled `anthropic_upstream_outage` fallback cohort (`2` `tier-a` `severity-critical` tickets: `ATT-10199`, `ATT-10212`, both with fresh per-verdict Sonnet+Opus 10-min probe provenance). |
| `1.0.4` | 2026-12-12 | Schicht Coordinator (`ATT-10466`) | `ATT-10466` | Appended 2026-KW50 Schicht `2026-12-12_01_Früh` (`531`) controlled `anthropic_upstream_outage` fallback (`1` `tier-a` `severity-major` ticket: `ATT-10463` @ `6962daba`, with fresh per-verdict Sonnet+Opus 10-min probe provenance; `ATT-10200` @ `cb82ba60` subsequently passed authentic Anthropic Claude Sonnet 5.5 High `89465273` on 1st pass and requires no post-hoc queue entry). |
| `1.0.5` | 2026-12-13 | Lane 2 Author (`ATT-10516`, `--as agent1`) | `ATT-10516` | Established Coordinator-owned `P0`-first queue drainage workflow (`C50-07`), `COMPLETED` (`conv_id=...`, `planModel=...`, `defects=...`) row contract, and `method_scorecard.py` Claude defect-catch rate surfacing. |
| `1.0.7` | 2026-12-14 | Schicht Coordinator (`ATT-10529`) | `ATT-10529` | Queued `ATT-10384` (unmerged Bounce 1 `anthropic_upstream_outage` fallback `e528a644` with fresh Sonnet `24c243ee` + Opus `6426c303` probes) pending `01_Früh` Pass 2 Claude review and filed process-escape bug for `verify_post_hoc_rereview_queue_completeness()` flagging unmerged `BOUNCE` records. |
| `1.0.8` | 2026-12-14 | Schicht Coordinator (`ATT-10544`) | `ATT-10544` | Queued `ATT-10480` (unmerged Bounce 1 `anthropic_upstream_outage` fallback `cef2d6e6` with fresh Sonnet `339ad980` + Opus `fc7bacbf` probes) pending `03_Nacht` Pass 2 Claude re-probe alongside merged `ATT-10479` @ `23df6653`. |
| `1.0.9` | 2026-12-15 | Schicht Coordinator (`ATT-10565`) | `ATT-10565` | Queued merged `ATT-10547` @ `81c26510` (`tier-a` `P2`, `anthropic_upstream_outage` Pass 1 `a7b72d94` / Pass 2 `fa34cb0a` with parallel 3-min probe `88a7ef9c` / `ab7f6cd2`). |
| `1.0.10` | 2026-12-15 | Schicht Coordinator (`ATT-10565`) | `ATT-10565` | Updated merged `ATT-10480` @ `22b86802` (`tier-a` `P1`, `anthropic_upstream_outage` Pass 2 `7fe51e18` via 60-min circuit-breaker probe `ab7f6cd2`). |
| `1.0.12` | 2026-12-15 | Schicht Coordinator (`ATT-10569`) | `ATT-10569` | Updated merged SHAs for Schicht `2026-12-15_01_Früh` (`572`) `tier-a` controlled `anthropic_upstream_outage` fallbacks (`ATT-10546` @ `805a7680`, `ATT-10541` @ `47df2fc3`, `ATT-10545` @ `49d4456d`) and restored merged `ATT-10548` @ `a63fb34d` (`P2`, fresh 3-min parallel probe `fce48729`, Pass 2 rev `413b281a`). |
| `1.0.13` | 2026-12-15 | Schicht Coordinator (`ATT-10577`) | `ATT-10577` | Recorded merged SHA for Schicht `2026-12-15_02_Spät` (`573`) `tier-a` controlled `anthropic_upstream_outage` fallback (`ATT-10483` @ `13d931ee`, `P1`, fresh 3-min parallel probe `38f6d048` / `51d08f06`, rev `0ac59690`). |
| `1.0.14` | 2026-12-16 | Schicht Coordinator (`ATT-10602`) | `ATT-10602` | Recorded merged SHA for Schicht `2026-12-15_03_Nacht` (`574`) `tier-a` controlled `anthropic_upstream_outage` fallback (`ATT-10579` @ `18601e98`, `P2`, fresh 3-min parallel probe `1e837dd2` / `81d6e3bf`, rev `630f2749`) and queued `ATT-10566` (`Pending merge`, `P1`, fresh 3-min parallel probe `59ea0567` / `50e808ac`, rev `3dd65845`, frozen post-`05:00` for `2026-12-16_01_Früh` merge). |
