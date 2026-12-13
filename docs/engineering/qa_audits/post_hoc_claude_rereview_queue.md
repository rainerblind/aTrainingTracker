# Post-Hoc Anthropic Claude Stage 6 Re-Review Queue (`ATT-10105` / `Q49-01` / `ATT-10050` S-01)

**Document ID**: `DOC-QA-REREVIEW-QUEUE`  
**Version**: 1.0.5  
**Status**: Active  
**Owner**: QA / Second-Vendor Governance (`ATT-232`, `Rule 3.3`, `REQ-PRO-160.4`) — **Execution Owner**: `Schicht Coordinator` (`--as coordinator`, `ATT-10516`)  
**Scope**: Deterministic retrospective Anthropic Claude (`claude-opus-5-5-high` `M402` or `claude-sonnet-5-5-high` `M405`) cold-review queue for `tier-a` tickets integrated under same-vendor Gemini fallback during upstream outages (`RISK-011`).

> [!IMPORTANT]
> **Non-Retroactive Honesty Notice (`ATT-10050` S-01 / `REQ-PRO-160.2`)**: The `anthropic_upstream_outage` rule path introduced by `ATT-10105` (`Rule 3.3`, `aspice_governance.md` v`1.0.48`) is strictly **forward-looking**. The `36` historical 2026-KW49 (`2026-11-29`..`2026-12-06`) `tier-a` same-vendor fallbacks below remain transparently classified as KW49 process deviations (`Q49-01`) until audited retrospectively by an authentic Anthropic Claude reviewer (`independent=true`, `plan_model` in `{MODEL_PLACEHOLDER_M402, MODEL_PLACEHOLDER_M405}`). No unauthorized Jira backlog tickets were created (`Rule 5.1`); this ledger is surfaced directly to the PO via `tools/method_scorecard.py`.

## Queue Summary (2026-KW49 Baseline Cohort)

* **Total Queued KW49 `tier-a` Same-Vendor Fallback Tickets**: `36` (`5` `P0` Critical / Data-Loss / DB Migration + `10` `P1` `severity-major` + `21` `P2` Standard `tier-a`)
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

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-12-10 | Lane 1 Author (`ATT-10105`, `--as agent1`) | `ATT-10105` | Initial deterministic retrospective Claude re-review queue enumerating all `36` authentic 2026-KW49 `tier-a` same-vendor fallback tickets (`P0`=`5`, `P1`=`10`, `P2`=`21`) with squash commit SHAs and `ATT-10050` S-01 stale-probe notes (`REQ-PRO-160.4`). |
| `1.0.1` | 2026-12-11 | Schicht Coordinator (`ATT-10442`) | `ATT-10442` | Appended 2026-KW50 Schicht `2026-12-11_01_Früh` (`528`) controlled `anthropic_upstream_outage` fallback cohort (`4` `tier-a` tickets: `ATT-10425`, `ATT-10381`, `ATT-10423`, `ATT-10112`, all with fresh per-verdict Sonnet+Opus 10-min probe provenance). |
| `1.0.2` | 2026-12-11 | Schicht Coordinator (`ATT-10452`) | `ATT-10452` | Appended 2026-KW50 Schicht `2026-12-11_02_Spät` (`529`) controlled `anthropic_upstream_outage` fallback cohort (`3` `tier-a` tickets: `ATT-10422`, `ATT-10193`, `ATT-10198`, all with fresh per-verdict Sonnet+Opus 10-min probe provenance). |
| `1.0.3` | 2026-12-12 | Schicht Coordinator (`ATT-10464`) | `ATT-10464` | Appended 2026-KW50 Schicht `2026-12-11_03_Nacht` (`530`) controlled `anthropic_upstream_outage` fallback cohort (`2` `tier-a` `severity-critical` tickets: `ATT-10199`, `ATT-10212`, both with fresh per-verdict Sonnet+Opus 10-min probe provenance). |
| `1.0.4` | 2026-12-12 | Schicht Coordinator (`ATT-10466`) | `ATT-10466` | Appended 2026-KW50 Schicht `2026-12-12_01_Früh` (`531`) controlled `anthropic_upstream_outage` fallback (`1` `tier-a` `severity-major` ticket: `ATT-10463` @ `6962daba`, with fresh per-verdict Sonnet+Opus 10-min probe provenance; `ATT-10200` @ `cb82ba60` subsequently passed authentic Anthropic Claude Sonnet 5.5 High `89465273` on 1st pass and requires no post-hoc queue entry). |
| `1.0.5` | 2026-12-13 | Lane 2 Author (`ATT-10516`, `--as agent1`) | `ATT-10516` | Established Coordinator-owned `P0`-first queue drainage workflow (`C50-07`), `COMPLETED` (`conv_id=...`, `planModel=...`, `defects=...`) row contract, and `method_scorecard.py` Claude defect-catch rate surfacing. |
