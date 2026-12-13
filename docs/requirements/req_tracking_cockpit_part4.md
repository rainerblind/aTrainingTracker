# Living Requirements: Tracking & Live Sensor Cockpit (Part 4 of 4)

**Document ID**: `DOC-REQ-TRK-P4`  
**Version**: 1.0.1  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  

**Domain**: `tracking_cockpit_part4`  
**Prefixes**: `CON`, `FIL`, `SEN`, `TRK`, `WEA`  
**Scope**: Live sensor telemetry, Bluetooth/ANT+ connectivity, filtering, GPS/tracking lifecycle.  
**Total Requirements**: 1

---

### REQ-FIL-083: Pocket Walking PDR: Thigh-Swing Stride/ZUPT Detector, Self-Calibrated Speed Fusion & `WALKING_TRANSITION` Canopy Fallback (`ATT-10461`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-083`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-010` — Adds pure-Kotlin zero-allocation pocket walking thigh-swing stride/ZUPT detection, bounded self-calibrated walking speed EKF fusion, `WALKING_TRANSITION` canopy fallback + live blackout Tier-1 publication, and stride-synchronous yaw smoothing while preserving cycling/running dynamics and zero new external HAL/RF/API interfaces (`REQ-FIL-029`, `REQ-FIL-078.2`, `REQ-FIL-081`, `REQ-FIL-082`).
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PocketWalkingPdrEstimator.kt`, `AttFusedHorizontalController.kt`, `AttFusedDevice.kt`, `CanopyHeadingRecoveryHelper.kt`, `SmartphoneImuCadenceEstimator.kt`, `VehicleDrivingDetector.kt`, `VehicleDrivingBridge.kt`, `BANALService.java`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Tübinger Weihnachtsmarkt pocket walk telemetry (`2026-12-11_164256.phone_raw.csv.gz`, `STEP = 0`, 59% standing, `12.2%` raw GNSS `> 20 m`, two `86–136 s` walking underpass outages) exhibited `655 m` standstill drift, phantom quiet-standing waveform strides, unprotected `WALKING_TRANSITION` canopy periods, and unsmoothed `±2–3 rad/s` stride-frequency yaw wobble despite clean thigh-swing gyro separation (`ATT-10461`, Epic `ATT-166`).
- **Description**:
  1. *Uniform-Grid Pocket Walking Stride, Standstill ZUPT & Sensor/Handling Degradation (`REQ-FIL-083.1`)*: Horizontal fusion SHALL operate a zero-allocation, leaf-locked pocket walking detector resampling heterogeneous `50–400 Hz` IMU streams onto an exact `50 Hz` (`20 ms`) grid ahead of world-horizontal gyro RMS (`2.0 s`), dominant thigh-swing bandpass (`0.3–2.2 Hz`), and vertical dynamic acceleration bandpass (`0.5–4.0 Hz`) to confirm rhythmic strides down to `30 strides/min` without `TYPE_STEP_DETECTOR`, asserting strict ZUPT (`isConfirmedStationary`) when rhythmic walking energy is absent (`hgyro_rms < 0.40 rad/s`, `< 2` consecutive strides) while rejecting single standing fidget spikes, gating quiet-standing and pre-`STATIONARY` fidget waveform strides in `SmartphoneImuCadenceEstimator` (with peak-history reset on suppression), degrading gracefully when out of pocket (`|gravY| < 0.65`) or without gyroscope (ACC-only ZUPT/motion gating), and rejecting non-finite inputs.
  2. *Self-Calibrated Walking Speed Estimator & EKF Speed/ZUPT Fusion (`REQ-FIL-083.2`)*: Strictly during active `WALKING_TRANSITION` (`speed <= 2.5 m/s`, excluding cycling modes, moving external wheel sensors, and lock-free active `VehicleDrivingDetector` state), the estimator SHALL learn bounded personal walking-speed parameters from stride cadence, thigh-swing angle, and Weinberg vertical ACC amplitude exclusively on clean straight moving GNSS chords (`acc <= 10.0 m`, in-pocket `|gravY| >= 0.65`), clamp emitted walking speeds strictly to `[0.15, 2.30] m/s` (`0.0 m/s` on confirmed standstill), fuse the IMU speed prior into `UnicycleOdometryEkf.updateSpeed()` during degraded GPS (`acc > 15.0 m`) or GNSS outages, and enforce immediate ZUPT (`0.0 m/s`) with position pinning on confirmed standstill.
  3. *`WALKING_TRANSITION` Canopy Fallback, Live Blackout Publication & Stride-Synchronous Yaw Smoothing (`REQ-FIL-083.3`)*: `CanopyHeadingRecoveryHelper` and `AttFusedDevice` SHALL extend two-tier canopy fallback (`GNSS_FUSED` Tier 1 + relaxed raw GPS Tier 2 up to `50.0 m` and walking-compatible `0.40 m/s` canopy chord heading, plus guarded live Tier-1 `GNSS_FUSED` publication across `>= 3 s` raw GNSS blackouts without re-recording raw `GNSS` or bypassing stationary/indoor pinning) to `WALKING_TRANSITION` strictly when pocket walking confirms active rhythmic strides (blocked when stationary, at rest, indoor, or wheel-stopped), while applying causal `50 Hz`-bucketed `1.25–1.50 s` stride-window world yaw-rate smoothing exclusively during `WALKING_TRANSITION` to cancel hip yaw wobble without biasing `90°` turns.
  4. *Corpus Accuracy, Lock Discipline & Non-Target Isolation (`REQ-FIL-083.4`)*: Replaying `2026-12-11_164256.phone_raw.csv.gz` through `OfflineTelemetryReplayHarness` SHALL reduce standing-period drift to `< 30 m` with zero phantom quiet-standing strides, bridge `86–136 s` walking underpass outages (`16:56` Outage 1 `~110 m ± 20%`, `21:04` Outage 3 `~90 m ± 20%`) with `0` jumps `> 10 m`, keep Outage 2 `STATIONARY < 5.0 m` (`REQ-FIL-081`), land total workout distance within `±8%` of `4,450–4,600 m` reference, preserve all cycling (`#31`) and running (`#47`) corpus bounds (`REQ-FIL-074.3`, `REQ-FIL-078`, `REQ-FIL-082`) and `AttFusedStepLengthEstimator` (`>= 130 spm`), and maintain 3-level lock ordering (`REQ-FIL-064.2`) and SWE.3 `fusion_ekf.md` parity.
- **Chesterton's Fence (`REQ-PRO-022`)**: Refines `REQ-FIL-078.2` (`ATT-10294`), `REQ-FIL-081.2`/`.3` (`ATT-10463` — adds pocket walking PDR as valid non-sticky walking locomotion corroboration while preserving Outage 2 `STATIONARY < 5.0 m` and `STATIONARY < 50 m` / `< 30 m` drift bounds), and `REQ-FIL-029` (`ATT-8895` quiet-standing & pre-`STATIONARY` fidget waveform stride guard) while preserving `RUN_*` step-length/RD (`>= 130 spm`), `BIKE_*` wheel/iTPMS/tunnel behavior, `REQ-FIL-082` heading accuracy, and `REQ-FIL-064.2` lock ordering.
- **Acceptance Criteria (Given-When-Then)**: (1) Pocket stall standstill with `15–40 m` GPS drift -> ZUPT pins position, `0.0 m/s`, standing drift `< 30 m`, `0` quiet phantom strides; (2) `86–136 s` walking underpass outages -> live track published cleanly (`0` jumps `> 10 m`), outage distances within `±20%` (`~110 m` / `~90 m`); (3) Full `2026-12-11_164256` replay -> total distance within `±8%` of `4,450–4,600 m` and `0` `#31`/`#47` regressions; (4) Out-of-pocket, missing-gyro, heterogeneous `50/100/200 Hz`, vehicle, and cycling-dismount unit tests -> `0` NaN/Infinity, `0` false cycling/vehicle speed injection, speeds in `[0.0, 2.3] m/s`.

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-12-12 | Lane 2 Author (`ATT-10461`, `--as agent1`) | `ATT-10461` | Created continuation shard `req_tracking_cockpit_part4.md` (keeping `part3` safely below 4,000-line cap) with Gate 3 Rev 1 `[Planned]` `REQ-FIL-083` (`.1`–`.4`, linked to `TST-FIL-083` and `SYSREQ-TRK-003`, `SYSREQ-TRK-010`). |
| `1.0.1` | 2026-12-13 | Lane 1 Author (`ATT-10461`, `--as agent1`) | `ATT-10461` | Promoted `REQ-FIL-083` to `[Verified]` after Stage 4–5 implementation, targeted unit/contract/corpus verification (`83/83 PASS`), and Stage 5 walkthrough (`docs/engineering/walkthroughs/ATT-10461_walkthrough.md`). |
