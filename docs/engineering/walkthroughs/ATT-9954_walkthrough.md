# Stage 5 Walkthrough: ATT-9954 - Fix 1-Second `WORLD_YAW_RATE_radps` Phase Lag & Aliasing

**Ticket**: [ATT-9954](https://atrainingtracker.atlassian.net/browse/ATT-9954) | **Parent Epic**: [ATT-166](https://atrainingtracker.atlassian.net/browse/ATT-166) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a` (`5 SP`)  
**Requirements**: `REQ-FIL-069` (`.1`–`.4`) `[Verified]` | **Tests**: `TST-FIL-069` (`.1`–`.4`) `[Verified]` | **Localization Parity**: `N/A - 0 string changes`  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-9954/`](../test_evidence/tickets/ATT-9954/) (`evidence_summary.json` + SHA-256 `manifest.json`)  
**Author**: AI Agent 1 (Lane 3 Author) | **Date**: 2026-12-02

---

## 1. Implementation Summary & LoC Compliance (`REQ-FIL-069`)
| File (`app/src/main/java/com/atrainingtracker/...`) | Final LoC | Plan Budget | Implemented Responsibility |
| :--- | ---: | :--- | :--- |
| `banalservice/odometry/PhoneCarriageMode.kt` | `256` | `<= 260` | Raised `BIKE_HANDLEBAR.profile.yawWindowSec` from `0.25` to `1.0` s (`>= 1.0 s` Nyquist floor across all 9 carriage modes). |
| `banalservice/devices/AttFusedCarriageCoordinator.kt` | `418` | `<= 425` | Replaced `ArrayDeque<YawRateSample>` + dead `yawRateWeightedSum` with zero-alloc `512`-slot primitive circular ring (`DoubleArray(512)`, `YAW_RATE_RING_MASK = 511`, explicit head eviction before tail write) + exact `computeRingMeanLocked()` (`ringSize > 0 && dtSum > 0.0` NaN guard) + exact per-interval accumulators `(intervalYawRad, intervalDurationSec)`, monotonic `lastGyroTimestampMs` + skew-safe `latchMonoMs`, `>= 50 ms` post-outage clock-advance livelock guard, non-destructive `latchWorldYawRateForLocationEpoch(timestampMs)`, and `>= 1.5 s` outage contiguous `1.0 s` bucket fallback. |
| `banalservice/devices/AttFusedHorizontalController.kt` | `759` | `<= 775` | Passed `timestampMs` into `carriageCoordinator.recordWorldYawRate()` and added single `carriageCoordinator.latchWorldYawRateForLocationEpoch(timestampMs)` call right after `runEkfLocationStep()` outside `synchronized(ekf)` (covering stationary rejected and moving/wheel-cal paths). |

* **Strict Preservation Invariant**: `0` edits to `ExtendedRtsOdometrySmoother.kt` (wheel+gyro authority & `gyroNoiseScale = 1.0` untouched), `UnicycleOdometryEkf.kt`, `ErtsPostWorkoutRecomputer.kt`, `PhoneCarriageClassifier.kt`, `TrackerService.java`, DB schemas, UI, or `strings*.xml`; `docs/architecture/detailed_design/fusion_ekf.md` (`v1.0.10`) synced.

## 2. Verification Matrix (Tier 1 Targeted Scope + Static Analysis + Emulator)
* **Explicit Scope**: Tier 1 targeted Gradle unit, corpus replay, and architecture contract suites (`26` Android suites, **`372/372 PASS`**, `0` failures/errors/skipped, `--rerun`) + `tools/test_aspice_swe_audit.py` (**`15/15 PASS`**) + `:app:detekt` (**`0` findings**, `0` production compiler warnings):

| Suite (`com.atrainingtracker...`) | Result | Coverage (`TST-FIL-069`) |
| :--- | :---: | :--- |
| `banalservice.devices.SpeedAndLocationDevice_ATTFusedTest` | `45/45 PASS` | `TST-FIL-069.1`/`.2`: `BIKE_HANDLEBAR.yawWindowSec == 1.0`, 50 Hz 90° turn + 1.3/2.3 Hz wobble (`< 2°` error, `lag = 0 s` across all 6 `TrackerService` phases, non-destructive 10× reads, `< 50 ms` duplicate guard, `reset()`), pre-GNSS sample-1, 20 s tunnel outage + `20 ms` post-outage skew-safe livelock guard, `200 Hz` `512`-slot ring saturation + `700`-sample eviction safety, stationary latch, `RUN_HANDHELD` glance exclusion. |
| `banalservice.devices.AttFusedDeviceTest` | `10/10 PASS` | `TST-FIL-069.2`: unified `AttFusedDevice` GNSS-epoch latched yaw-rate parity & non-destructive multi-reader consistency. |
| `banalservice.odometry.ExtendedRtsOdometrySmootherTest` | `17/17 PASS` | `TST-FIL-069.3`: synthetic 90° intersection with wobble + corner-cutting raw GPS (ERTS improves RMSE over raw GPS with zero `> 10 m` overshoot) + archived Pixel 10 `2026-11-30_060556` (*Zum Bäcker #29*) Corner 1 (`t = 145–174 s`) replay. |
| `banalservice.odometry.UnicycleOdometryEkfTest` | `21/21 PASS` | Live 5-State EKF odometry regression. |
| `banalservice.odometry.PhoneCarriageClassifierTest` | `39/39 PASS` | Carriage classification & profile regression. |
| `trainingtracker.database.ErtsPostWorkoutRecomputerTest` | `27/27 PASS` | Post-workout ERTS recomputer regression. |
| `banalservice.replay.OfflineTelemetryReplayHarnessTest` | `29/29 PASS` | Full archived Pixel 10 multi-session corpus replay regression. |
| `trainingtracker.build.*` (`Architecture`, `DetailedDesign`, `InterfaceSignature`, `Adr`) | `22/22 PASS` | SWE.2/SWE.3 parity, LoC ceilings, public ABI contract guard. |
| Remaining `15` dependent ATT-Fused / odometry / aftermath suites | `162/162 PASS` | Zero regressions across `AltitudeAndSlopeDevice_ATTFused`, `AttFusedRunningDynamics`, `BANALServiceIntegration`, `ExtendedRtsAltitudeSlope`, `KinematicSport`, `Multisport`, `Cadence`, `RunningDynamics`, `VehicleDriving`, `Formatter`, and `ui.aftermath`/`ui.map` consumers. |

## 3. Real-World Pixel 10 Telemetry & ERTS Corner 1 Metrics (`2026-11-30_060556`)
* **Synthetic 90° Intersection (wobble + corner-cutting raw GPS, `acc = 5 m`)**: ERTS corner RMSE improved from raw GPS `1.22 m` to **`0.64 m`**, turn recovery error **`< 2°`**, `lag = 0 s` peak correlation **`r > 0.95`** across all 6 `TrackerService` phases `phi in {0.0..0.8}`.
* **Archived Pixel 10 `2026-11-30_060556` (*Zum Bäcker #29*) Corner 1 (`t = 145–174 s`)**: Logged `WORLD_YAW_RATE_radps` peak correlation shifted from broken `lag = +1 s` (`r = -0.703` vs `lag = 0 s` `-0.198`) to **`lag = 0 s` (`r = -0.900` vs live ATT `dBearing`, `+1.000` vs true `dPsi`)**, moving RMS dropped from `0.248` to **`0.173 rad/s`** (`< 0.19`), turn-angle recovery error dropped from `31°–96°` to **`0.41°`**, and ERTS Corner 1 RMSE vs live ATT dropped from `3.30 m` to **`0.96 m`** with **zero `> 10 m` overshoot**.

## 4. Emulator Verification & Governance
* **Live Emulator (`emulator-5554`, `Pixel_8_Android_15`)**: `agent_emulator.py exec --ensure` ran `:app:installDebug` (`BUILD SUCCESSFUL`), cold-launched `com.atrainingtracker.debug/...MainActivityWithNavigation` (`Status: ok`, `TotalTime: 6184 ms`, `PID=14559`), and confirmed `adb logcat -b crash -d` empty (`0` crashes / `0` fatal exceptions).
* **Governance & Auto-Gate**: `verify_requirement_governance.py` (`0` errors) and `auto_gate.py --ticket ATT-9954 --tier tier-a --base-ref sprint/2026-12-02_01_Früh --reuse-junit-xmls --write-bundle --advance-jira --as agent1` (`PASS`) archived the verified bundle and advanced `ATT-9954` to `Final Review (Agent)` on preserved `feature/ATT-9954`.
