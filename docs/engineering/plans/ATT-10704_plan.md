# Stage 3 Implementation Plan: ATT-10704 — Speed-Matched Trailing RearVue 820 Vehicles (`0.0 m/s`)

**Ticket**: [ATT-10704](https://atrainingtracker.atlassian.net/browse/ATT-10704) (`2 SP`, `Bug`, `tier-a`, `severity-major`) | **Epic**: `ATT-1286` | **Target Release**: `V5.0.0`  
**Requirements**: `REQ-CON-030` (`.3.3`) | **Tests**: `TST-CON-030` (`.3`, `.4`)  
**Code Lock (`Rule 4.1`)**: Active (`0` edits in `app/src/` until `check-gate` exits `0`) | **Date**: 2026-12-20

---

## 1. SWE.2 / SWE.3 Architectural Design
* **1A. Preserve Speed-Matched Active-Corridor Vehicles While Excluding Receding Targets (`RadarV2PacketDecoder.kt`, `REQ-CON-030.3.3`)**:
  * In `RadarV2PacketDecoder.decodeTarget()` (`:153-165`), preserve the signed wire speed direction prior to non-negative clamping:
    - `val rawSpeedY = payload[offset + OFF_SPD_Y]`
    - `val speedYUnknown = (rawSpeedY.toInt() and BYTE_MASK) == UNKNOWN_SPEED_SENTINEL` (`0x80`)
    - `val isReceding = !speedYUnknown && rawSpeedY > 0` (`rawSpeedY in 1..127` $\Rightarrow$ signed closing speed `-0.5..-63.5 m/s < 0.0f`)
    - Keep `approachSpeedMps = if (speedYUnknown) 0.0f else (-rawSpeedY * SPD_SCALE).coerceAtLeast(0.0f)` and `longitudinalSpeedMps = if (speedYUnknown) null else approachSpeedMps` strictly non-negative (zero `RadarTarget` schema or downstream consumer regressions).
  * Update `RadarV2PacketDecoder.classifyThreatLevel(threatClass, speedYUnknown, isReceding, rangeMeters, approachSpeedMps, unconfirmedWidePhantom)` (`6` params, Detekt `LongParameterList` threshold `8`):
    - `val validRange = rangeMeters.isFinite() && rangeMeters > 0.0f && rangeMeters <= MAX_RANGE_M`
    - `val eligible = threatClass.isActiveCorridorThreat && !speedYUnknown && !isReceding && validRange && !unconfirmedWidePhantom`
    - Return `ThreatLevel.FAST_APPROACHING` when `eligible && approachSpeedMps >= FAST_APPROACHING_MPS`, `ThreatLevel.APPROACHING` when `eligible` (covering both closing `rawSpeedY < 0` and speed-matched `rawSpeedY == 0` with `approachSpeedMps == 0.0f`), and `ThreatLevel.NONE` otherwise (receding `rawSpeedY > 0`, unknown `0x80`, post-pass `rangeMeters <= 0.0f`, `> 180.0f`, `LOW(16)`/`LOW_STABLE(13)`/`UNKNOWN(4)`, or wide-lateral high-speed phantom).
* **1B. Verified Unchanged Downstream Pipeline (`RadarV2PhantomTrackFilter`, `RadarWindowAggregator`, `BTLERadarDevice`, `RadarAlertManager`, `SmartRadarLightEngine`, `RadarEdgeOverlay`)**:
  * `RadarV2PhantomTrackFilter` (`RadarV2PacketDecoder.kt:236-328`): automatically retains speed-matched `ThreatLevel.APPROACHING` targets in both `liveDisplayTargets` and `aggregatorTargets`, while continuing to exclude `LOW`/`LOW_STABLE`/`UNKNOWN`, receding (`rawSpeedY > 0`), `0x80`, and wide-lateral/snap-to-zero phantoms.
  * `RadarWindowAggregator.kt` (`446 / 480` LoC, unchanged): retains `ThreatLevel.APPROACHING` (`0.0 m/s`) targets in `approachingCount` (`RADAR_THREAT_COUNT`) and `observations` (`RADAR_CLOSEST_DISTANCE_m`), pushes `0.0f` through 3-frame median `updateConfirmedSpeed()` so `lastConfirmedSpeedMps -> 0.0f < MIN_PASS_CLOSING_SPEED_MPS (1.5 m/s)`, blocks premature `captureBoundedPassingLateral()`, and prevents `RADAR_VEHICLE_COUNT` inflation when a trailing car drops back/expires without overtaking.
  * `RadarAlertManager` & `SmartRadarLightEngine`: continuous `ThreatLevel.APPROACHING` eliminates spurious `APPROACHING -> NONE -> APPROACHING` AllClear/re-Approach audio chime flaps and tail-light Stage `1 -> 0` drops on trailing vehicles. `RadarLongitudinalCoastSession` already treats `0.0 m/s` as non-coasting (`110 ms` smooth settle, `0` idle loop).
  * **SWE.2 / SWE.3 Living Docs (`REQ-PRO-114`)**: Update `docs/architecture/detailed_design/my_btle_device.md` (`§4.4` LoC + `§5` `RadarV2PacketDecoderTest` verification row + Change History) to document speed-matched `rawSpeedY == 0` persistence vs. `rawSpeedY > 0` receding exclusion. No new subsystem/GATT UUIDs, so `docs/architecture.md` requires no structural change. **UI Consistency**: `N/A — 0 UI changes`.

---

## 2. Target LoC Budgets & Atomic Implementation Sequence (`REQ-PRO-129.2`)
| File | Current LoC | Target LoC Cap | Detekt / Responsibility |
| :--- | ---: | :--- | :--- |
| `banalservice/devices/radar/RadarV2PacketDecoder.kt` | `337` | `<= 345 / 480` | Add `isReceding` check in `decodeTarget()` & update `classifyThreatLevel()` (`6/8` params, `0` new classes) |
| `banalservice/devices/radar/RadarWindowAggregator.kt` | `446` | `446 / 480` (unchanged) | Verified already pass-safe for `APPROACHING` @ `0.0 m/s` |
| `banalservice/devices/bluetooth_le/BTLERadarDevice.java` | `1,474` | `1,474 / 1,500` (unchanged) | Live production caller (`Rule 81` verified via `decodeV2Packet()`) |

1. **Step 0 (`Rule 4.1` Code Lock)**: Run `python3 tools/jira_util.py check-gate <IMPL_PLAN_SUBTASK_KEY>` and confirm exit `0` (`GATE_PASSED`).
2. **Step 1 (`REQ-CON-030.3.3`)**: Edit `RadarV2PacketDecoder.kt` (`decodeTarget()` + `classifyThreatLevel()` + KDoc) to pass `isReceding = !speedYUnknown && rawSpeedY > 0` and classify eligible non-receding targets (`rawSpeedY <= 0`, incl. `0.0 m/s`) as `APPROACHING` (`FAST_APPROACHING` if `>= 15.0 m/s`).
3. **Step 2 (`TST-CON-030.3`)**: Update/add `@Tst("TST-CON-030.3")` unit tests in `RadarV2PacketDecoderTest.kt`:
   - Update `testSpeedYSentinelAndStationaryRecedingClutter_decodeAsThreatNone` -> `#testSpeedYSentinelRecedingAndSpeedMatchedClassification` asserting `cls=26/23/36` + `rawSpeedY=0x00` -> `APPROACHING` (`0.0f`), while `cls=16/13/4` + `rawSpeedY=0x00`, `cls=26` + `rawSpeedY=0x01..0x06` (receding), `rawSpeedY=0x80`, and `rng <= 0.0f` post-pass tails all decode `ThreatLevel.NONE`.
   - Add `#testRide20261218_tid158AndTid165SpeedMatched_retainsClosestDistanceAndThreatCount` replaying verbatim `2026-12-18_060947` `tid=158`+`tid=165` (`seq=869..895` + overtake `rng=-2.1 m`) through `RadarV2PacketDecoder` + `RadarV2PhantomTrackFilter` + `RadarWindowAggregator` (`threatCount >= 2`, `closestDistance in 9.0..9.7 m`, no `70.3 m` jump, `vehicleCount == 1`).
   - Add `#testRide20261218_tid203SpeedMatchedThenReceding_persistsWhileTrailingAndClearsOnRecede` replaying verbatim `tid=203` (`47.5 -> 8.0–9.8 m` speed-matched -> receding `rawSpeedY=+1..+3` -> expiry at `15.1 m`: `threatCount == 1`, `closestDistance ~8.0–9.8 m`, receding frames -> `NONE`, `vehicleCount == 0`, `passingDistanceMeters == null`).
4. **Step 3 (`TST-CON-030.4` & End-to-End Parity)**:
   - Add `@Tst("TST-CON-030.4")` tests in `RadarWindowAggregatorTest.kt`: `#testSpeedMatchedTrailing_tid158AndTid165_noClosestDistanceJump` and `#testSpeedMatchedTrailingExpiry_tid203AndZurPostPattern_noFalsePassInflation` (covering `tid=203` and *Zur Post #3* `tid=27` `8.9 -> 20.2 m` / `tid=93` `15.9 -> 7.2 m` non-passing expiries -> `vehicleCount == 0`, `passingDistanceMeters == null`).
   - Add `@Tst("TST-CON-030.3")` test in `BTLERadarDeviceTest.kt`: `#testV2SpeedMatchedTrailing_preservesLiveOverlayAndAvoidsThreatFlapping` verifying `RadarStateRepository` holds `ThreatLevel.APPROACHING` across `tid=203` `0.0 m/s` frames without `APPROACHING -> NONE -> APPROACHING` flapping.
5. **Step 4 (Verification & Living-Doc Promotion)**: Run Tier-1 targeted tests, `:app:detekt`, `verify_requirement_governance.py`, sync SWE.3 `docs/architecture/detailed_design/my_btle_device.md`, promote `REQ-CON-030` & `TST-CON-030` `[Planned] -> [Verified]` (`--sync-indexes`), and run `tools/auto_gate.py --ticket ATT-10704 --tier tier-a --write-bundle`.

---

## 3. Pre-Submission Architectural Self-Check (`ATT-10186`), Upgrade Path & Verification
* **Invariants**: `0` SQLite migrations; `0` UI/string changes; `0` binary fixtures; `RadarTarget` constructor & non-negative `approachSpeedMps` unchanged; preserves `ATT-10651` `LOW`/`LOW_STABLE`/`UNKNOWN` & `RadarV2PhantomTrackFilter` suppression (`tid=62`, `tid=96`, `tid=251`), `ATT-10629`/`ATT-10648` post-pass `<= 0 m` tail & `2026-12-16` `vc=3` `[3.4, 3.1, 2.1]`, `rawSpeedY == 0x80` sentinel, receding `rawSpeedY > 0` exclusion, verbatim `RadarRawTelemetryRecorder` logging, V1/ANT+ parity, and `Rule 81` live caller reachability (`BTLERadarDevice.java:735,1343`).
* **Concurrency & Dispatcher Ownership**: `RadarV2PacketDecoder` is a stateless pure-JVM `object` invoked on Main Looper (`BTLERadarDevice.mHandler`) before leaf-locked `RadarV2ScanReassembler.lock`, `RadarV2PhantomTrackFilter.lock`, `RadarLateralStabilizer.lock`, `RadarStateRepository.threatLock`, and `RadarWindowAggregator.lock`; `0` new locks or threads.
* **Failure, Rollback & Upgrade-Path (`§5.6`)**: Unknown `byte[1]` codes, `rawSpeedY == 0x80`, `rawSpeedY > 0`, and non-finite/`<= 0 m`/`> 180 m` ranges fail safe to `ThreatLevel.NONE`; live telemetry only (`0` persisted migrations); isolated on `feature/ATT-10704` (1-commit revert).
* **Tier-1 Verification Command (`@Tst("TST-CON-030.3")`, `@Tst("TST-CON-030.4")`)**:
  `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.banalservice.devices.radar.RadarV2PacketDecoderTest" --tests "com.atrainingtracker.banalservice.devices.radar.RadarWindowAggregatorTest" --tests "com.atrainingtracker.banalservice.devices.bluetooth_le.BTLERadarDeviceTest" --tests "com.atrainingtracker.banalservice.devices.radar.RadarV2ScanReassemblerTest" --tests "com.atrainingtracker.trainingtracker.ui.tracking.radar.RadarDisplayDropoutHoldTest" --tests "com.atrainingtracker.trainingtracker.audio.radar.RadarAlertManagerTest" --tests "com.atrainingtracker.banalservice.devices.radar.SmartRadarLightEngineTest" --tests "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest" --tests "com.atrainingtracker.trainingtracker.build.DetailedDesignParityContractTest"`
