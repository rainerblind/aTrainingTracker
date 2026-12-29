# Stage 3 Implementation Plan: ATT-10648 — BLE V2 RadarWindowAggregator Post-Pass Tails, 0.0 m Masked Lateral & Transient TRUCK_OR_BUS

**Ticket**: [ATT-10648](https://atrainingtracker.atlassian.net/browse/ATT-10648) (`3 SP`, `Bug`, `tier-a`, `severity-major`) | **Epic**: `ATT-1286` | **Target Release**: `V5.0.0`  
**Requirements**: `REQ-CON-030` (`.4.1`, `.4.4`, `.4.5`) | **Tests**: `TST-CON-030` (`.3`, `.4`)  
**Code Lock (`Rule 4.1`)**: Active (`0` edits in `app/src/` until `check-gate` exits `0`) | **Author**: Lane 2 Author (`--as agent1`) | **Date**: 2026-12-17

---

## 1. SWE.2 / SWE.3 Architectural Design
* **1A. Defect 1 — Post-Pass `rangeMeters <= 0.0f` `ThreatLevel.NONE` Speed Preservation (`RadarWindowAggregator.kt`, `REQ-CON-030.4.1`)**:
  * In `updateTrackedNonApproachingTargetLocked(track, target, nowMs)`: guard `lastRangeMeters`, `minRangeMeters`, and `appendRangeSample()` behind `if (target.rangeMeters.isFinite())`; compute `val isPostPassTail = target.rangeMeters.isFinite() && target.rangeMeters <= 0.0f`; invoke `pushSpeedAndRecompute(track, 0.0f)` strictly when `!isPostPassTail`.
  * Positive-range (`> 0.0f`) and non-finite `ThreatLevel.NONE` frames keep decaying `lastConfirmedSpeedMps` to `0.0f` (rejecting slowing/roundabout followers like `tid=233` and `RadarWindowAggregatorTest` case `(c)`), while post-pass `0.0..-4.6 m` tails (`tid=169`, `2026-12-16` `tid=250/251/10`) retain their confirmed pre-pass closing speed for `evaluateAndCompletePassLocked()`.
  * Keep `RadarV2PacketDecoder.classifyThreatLevel()` unchanged (`rangeMeters <= 0.0f -> ThreatLevel.NONE`) so already-passed vehicles never keep triggering live rear alerts or negative `RADAR_CLOSEST_DISTANCE_m`.
* **1B. Defect 2 — Strictly-Positive Bounded Lateral Passing Clearance (`RadarWindowAggregator.kt`, `REQ-CON-030.4.4`)**:
  * Add `const val MIN_PLAUSIBLE_PASSING_LATERAL_METERS = 0.0` in `RadarWindowAggregator.companion`.
  * In `captureBoundedPassingLateral(track, target, confirmedSpeed)`: tighten `validLat` to `lat != null && lat.isFinite() && lat > MIN_PLAUSIBLE_PASSING_LATERAL_METERS && lat <= MAX_PLAUSIBLE_PASSING_LATERAL_METERS`. Exact `0.0 m` / `-0.0 m` masked close-range frames (`tid=62` `seq=4082..4085`) return early without latching `0.0 m` or overwriting any prior valid close clearance (`>= 0.1 m`), while `RadarV2PacketDecoder` keeps decoding `latBits == 0 -> 0.0f` (`IN_RIDER_LANE`) for live centerline rendering.
* **1C. Defect 3 — Dimension-Weighted Non-Monotonic Large-Vehicle Classification (`RadarWindowAggregator.kt`, `REQ-CON-030.4.5`)**:
  * Add `const val LARGE_VEHICLE_MIN_LENGTH_METERS = 6.0f` and `const val LARGE_VEHICLE_MIN_WIDTH_METERS = 2.25f` in `RadarWindowAggregator.companion` (matching RearVue 820 truck/bus `15.0x2.25 m` vs car `4.0x1.75 m` vs moto `2.0x1.0 m` and `ATT-10651`).
  * Replace monotonic `TrackedTargetInfo.vehicleSizeCategory` with 5 compact fields (`confirmedLargeDimFrames`, `confirmedNonLargeDimFrames`, `largeCategoryFrames`, `nonLargeCategoryFrames`, `lastCategoryWasLarge`).
  * Add `updateVehicleSizeClassification(track, target)` (invoked on every approaching frame in `updateApproachingTargetLocked`) and `isConfirmedLargeVehicle(info)` (invoked in `evaluateAndCompletePassLocked`):
    * Positive finite dimensions (`w > 0f || l > 0f`) increment `confirmedLargeDimFrames` iff `l >= 6.0f || w >= 2.25f`, else `confirmedNonLargeDimFrames`.
    * Every approaching frame increments `largeCategoryFrames` (`lastCategoryWasLarge = true`) for `TRUCK_OR_BUS`, else `nonLargeCategoryFrames` (`lastCategoryWasLarge = false`).
    * `isConfirmedLargeVehicle(info)` returns `confirmedLargeDimFrames > confirmedNonLargeDimFrames` whenever any positive dimensions were observed (`confirmedLargeDimFrames + confirmedNonLargeDimFrames > 0`), else `lastCategoryWasLarge && largeCategoryFrames >= nonLargeCategoryFrames`.
* **1D. Living SWE.3 & UI Consistency**: Sync `docs/architecture/detailed_design/my_btle_device.md` (`RadarWindowAggregator` LoC ceiling & pass-tail/clearance/size behavior per `REQ-PRO-114`). **UI Consistency (`docs/design_guidelines.md`)**: `N/A` — zero UI/Compose/string changes.

---

## 2. Target LoC Budgets & Atomic Implementation Sequence (`REQ-PRO-129.2`)
| File | Current LoC | Target LoC Cap | Responsibility |
| :--- | ---: | :--- | :--- |
| `banalservice/devices/radar/RadarWindowAggregator.kt` | `386` | `<= 430 / 480` | Post-pass `<= 0 m` `NONE` speed preservation, `lat > 0.0` clearance bound, dimension-weighted large-vehicle classification |
| `banalservice/devices/radar/RadarV2PacketDecoder.kt` | `143` | `143 / 480` | Read-only verification (0 production edits; preserves `<= 0 m -> NONE` & `0x00 -> 0.0f` live decode) |
| `banalservice/devices/bluetooth_le/BTLERadarDevice.java` | `1,438` | `1,438 / 1,500` | Unchanged caller of `RadarV2PacketDecoder` & `RadarWindowAggregator` |
| `docs/architecture/detailed_design/my_btle_device.md` | `189` | living sync | SWE.3 LoC & `RadarWindowAggregator` invariant sync (`REQ-PRO-114`) |

1. **Step 0 (`Rule 4.1` Code Lock)**: Verify `python3 tools/jira_util.py check-gate <Impl-Plan-Subtask-Key>` exits `0` (`GATE_PASSED`).
2. **Step 1 (`REQ-CON-030.4.1`, `.4.4`, `.4.5`)**: Update `RadarWindowAggregator.kt` (`updateTrackedNonApproachingTargetLocked`, `captureBoundedPassingLateral`, `TrackedTargetInfo`, `updateVehicleSizeClassification`, `isConfirmedLargeVehicle`, companion constants).
3. **Step 2 (`TST-CON-030.4`)**: Add 3 `@Tst("TST-CON-030.4")` tests in `RadarWindowAggregatorTest.kt`:
   - `testPostPassNegativeRangeNoneTail_preservesClosingSpeedAndCountsAuthenticOvertakes` (`tid=169` 12-frame `0.0..-4.6 m` tail + `2026-12-16` `tid=250/251/10` 3–4-frame tails + positive-range `NONE` `tid=233` & turn-exit rejection).
   - `testMaskedZeroLateralOffset_neverCorruptsPassingDistanceOrOverwritesPriorClearance` (`tid=62` masked `0.0 m` -> `null`; real car `1.6 m` followed by masked `0.0 m` -> preserves `1.6 m`).
   - `testLargeVehicleClassification_rejectsTransientFarZeroDimTruckAndCountsConfirmedTrucks` (`tid=62` far `w=0, l=0` `TRUCK_OR_BUS` -> `1.75x4.0 m` `UNKNOWN_OR_LIGHT` == `0`; dim-less `TRUCK_OR_BUS` -> `CAR`/`UNKNOWN_OR_LIGHT` == `0`; real truck `2.25x15.0 m` with trailing zero-dim dropout == `1`; dim-less `TRUCK_OR_BUS` `w=null, l=null` == `1`).
4. **Step 3 (`TST-CON-030.3`, `TST-CON-030.4`)**: Add `@Tst("TST-CON-030.3")` test `testRearVue820RealCaptureWireSequences_postPassTailMaskedZeroLatAndTransientTruck` in `RadarV2PacketDecoderTest.kt` decoding verbatim hex payloads from `2026-12-17_060455.radar_raw.csv.gz` (`tid=169` `seq=3737..3750` and `tid=62` `seq=4065..4085`) and feeding decoded targets end-to-end into `RadarWindowAggregator`.
5. **Step 4 (SWE.3 Sync & Tier-1 Verification)**: Sync `docs/architecture/detailed_design/my_btle_device.md`, run Tier-1 unit/contract suites + `:app:detekt` + `tools/auto_gate.py --ticket ATT-10648 --tier tier-a --write-bundle`.

---

## 3. Pre-Submission Architectural Self-Check (`ATT-10186`), Upgrade Path & Verification
* **Invariants**: `0` SQLite schema changes; `0` UI/string changes; preserves `1,200 ms` grace window, positive-range `NONE` follower decay, turn/roundabout guard, speed-spike median/kinematic filter, pass-completion-deferred clearance & `1,000 ms` latch decay, ANT+ `0.0 m` 0-bin (`lat = 1.5 m`), BLE V2 `0.0 m` centerline decoding & `<= 0 m` `ThreatLevel.NONE` live alert clearing; live host reachability (`Rule 81`) via `BTLERadarDevice` & `ANTBikeRadarDevice` -> `RadarWindowAggregator`. Auto-pause counting (`ATT-10629`) and `byte[1]` corridor/threat-class decoding (`ATT-10651`) remain cleanly out of scope.
* **Concurrency & Dispatcher Ownership**: All `RadarWindowAggregator` mutations execute on `BTLERadarDevice` / `ANTBikeRadarDevice` Main-Looper `mHandler` under existing `RadarWindowAggregator.lock` -> leaf `RadarPoseTrailBuffer.trailLock` strictly outside `RadarStateRepository.threatLock` (zero new locks, acyclic DAG preserved); `RadarV2PacketDecoder` is stateless pure-JVM on caller thread.
* **Failure & Rollback**: Non-finite `rangeMeters`/`lateralOffsetMeters`/`widthMeters`/`lengthMeters` guarded via `.isFinite()`; non-finite `rangeMeters` on `NONE` frame does not overwrite `lastRangeMeters` and safely decays speed to `0.0f`; missing/zero dimensions fall back safely to category majority + latest class; isolated on `feature/ATT-10648` for clean revert.
* **Upgrade-Path (`§5.6`)**: Live recording behavior only; zero persisted schema or preference migrations; existing workouts unaffected.
* **Tier-1 Verification Command (`@Tst("TST-CON-030.3")`, `@Tst("TST-CON-030.4")`)**:
  `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.banalservice.devices.radar.RadarWindowAggregatorTest" --tests "com.atrainingtracker.banalservice.devices.radar.RadarV2PacketDecoderTest" --tests "com.atrainingtracker.banalservice.devices.bluetooth_le.BTLERadarDeviceTest" --tests "com.atrainingtracker.banalservice.devices.ant_plus.ANTBikeRadarDeviceTest" --tests "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest" --tests "com.atrainingtracker.trainingtracker.build.DetailedDesignParityContractTest"`
