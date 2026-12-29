# Stage 2: Requirement & Test Specification - ATT-10322: Incremental BLE Wheel Distance Continuity Across Mid-Workout GATT Disconnects

**Ticket**: `ATT-10322` (`2 SP`, `Bug`, `tier-a`, `severity-major`) | **Parent Epic**: `ATT-5910` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-08_01_Früh` | **Branch**: `feature/ATT-10322` (base `be313d38`)  
**Requirement Mapping**: `REQ-SEN-042` (`REQ-SEN-042.1`–`.4`) | **Test Spec ID**: `TST-SEN-042` (`TST-SEN-042.1`–`.4`)  
**Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-08

---

## 1. Requirement Specification (`REQ-SEN-042`)

### 1.1 Attributes
* **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration
* **System Requirement(s)**: `SYSREQ-TRK-002`
* **Implementation**: `CscRevolutionTracker.kt`, `BTLEBikeDevice.java`, `BTLEBikePowerDevice.java`
* **Localization Parity**: `N/A - 0 UI or string changes (pure BLE wheel revolution & accumulator telemetry fix)`

### 1.2 Normative Clauses
1. **Per-Packet Incremental Wheel Delta & Reconnect Continuity (`REQ-SEN-042.1`)**:
   * `CscRevolutionTracker.WheelUpdate` **SHALL** expose `deltaDistanceMeters = calibrationFactor * revDiff` and `timeDiff` on `WheelStatus.COMPUTED` (while retaining `distanceMeters` for backward compatibility).
   * `BTLEBikeDevice.applyWheelSample()` (shared by `BTLEBikeSpeedDevice`, `BTLEBikeSpeedAndCadenceDevice`, and `BTLEBikePowerDevice`) **SHALL** apply `distanceSensor.increment(deltaDistanceMeters)` and `lapDistanceSensor.increment(deltaDistanceMeters)` (guarded on `Double.isFinite(deltaDistanceMeters) && deltaDistanceMeters >= 0.0`, preserving `0.0` updates when `revDiff == 0` with advancing time for `WheelDistanceSynchronizer` freshness) instead of `accumulate(update.getDistanceMeters())`, eliminating `"Negative increment detected"` warnings and dropped moving packets on reconnect, initial workout start, and `newLap()`.
2. **Disconnect Speed Re-Anchoring & `> 64 s` / `> 32 s` Timer Rollover Safety (`REQ-SEN-042.2`)**:
   * `BTLEBikeDevice.unregisterSensors()` and `BTLEBikePowerDevice.unregisterSensors()` **SHALL** retain `mCscRevolutionTracker.reset()` so disconnects exceeding `UINT16` `wheelEventTime` rollover (`64 s` CSC `1024 Hz` / `32 s` CPS `2048 Hz`) re-anchor cleanly on packet #1 (`WheelStatus.INITIAL_BASELINE`) without emitting an aliased `speedMps` spike, while packet #2 immediately increments preserved session/lap distance totals.
3. **Wheel Plausibility Guard Against Battery-Pull Rollbacks & Speed Spikes (`REQ-SEN-042.3`)**:
   * `CscRevolutionTracker.processWheel()` **SHALL** reject samples violating `revDiff <= MAX_PLAUSIBLE_WHEEL_REV_DIFF` (`10_000L`), finite `deltaDistanceMeters >= 0.0`, or finite `speedMps in 0.0..MAX_PLAUSIBLE_WHEEL_SPEED_MPS` (`70.0` m/s), returning `WheelStatus.IGNORED_OUT_OF_RANGE` (`deltaDistanceMeters = 0.0`), re-anchoring `initWheelRevolutions = maskedRevs`, and unconditionally updating `lastWheelRevolutions` and `lastWheelEventTime`.
   * On `IGNORED_OUT_OF_RANGE`, `BTLEBikeDevice.applyWheelSample()` **MUST** log a warning and skip updates to `speedSensor`, `paceSensor`, `distanceSensor`, `lapDistanceSensor`, and `wheelNotificationTarget.notifyWheelRevolutions(...)`. Legitimate `UINT32` revolution wraps (`0xFFFFFFFE -> 2`, `revDiff = 4`) and `UINT16` event-time rollovers (`65000 -> 500`) **SHALL** continue computing normally.
4. **Pause/Tracking Gating, Lap Parity & Preserved Contracts (`REQ-SEN-042.4`)**:
   * `MyAccumulatorSensor` `mRespectPause = true` gating (`!isTracking() || isPaused() || isAutoPaused()`) and independent `newLap()` resets **MUST** remain intact via `increment()`. `BTLEBikeDevice`-only `notifyWheelRevolutions`, `BTLEBikeCadenceDevice` null-sensor safety, crank `0..250` rpm guard, `MAX_IDENTICAL = 4`, `MyAccumulatorSensor.java`, `MyBTLEDevice.java`, and 9-locale strings (`0` edits) **MUST** remain intact; `CscRevolutionTracker.kt <= 260` LoC, `BTLEBikeDevice.java <= 275` LoC.

---

## 2. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-SEN-042`, refining `REQ-SET-124` (`req_settings_profiles.md:2993`) and `REQ-CON-024.4` (`req_tracking_cockpit_part1.md:3059`), harmonizing with `REQ-FIL-038.1` (`req_tracking_cockpit_part3.md:1285`).
2. **Historical Origin & Commit Trace**: `18d6297d` (`ATT-6162`), `db8d50c1` (`ATT-6042`), `4da787be` (`ATT-9955`), `ATT-8994` (`REQ-FIL-038.1`).
3. **Root Reason for Existing Formulation**: `ATT-6162`/`ATT-6042` reset `CscRevolutionTracker` on disconnect to block aliased `UINT16` deltas and retained legacy `accumulate(distanceMeters)` before `ATT-8994` preserved `MyAccumulatorSensor` totals across disconnects.
4. **Preservation of Core Invariants**: Keeps `unregisterSensors()` `reset()`, `1024`/`2048 Hz` wheel resolutions, `MAX_IDENTICAL = 4`, crank `0..250` rpm guard, `UINT16`/`UINT32` wraps, `mRespectPause` gating, `BTLEBikeDevice`-only `notifyWheelRevolutions`, and zero edits to `MyAccumulatorSensor`/`MyBTLEDevice`/ANT+/UI.

---

## 3. Acceptance Criteria (Given-When-Then)
* **AC-1 (Zero Negative-Increment Drops Across All 3 BLE Wheel Drivers)**: *Given* `BTLEBikeSpeedDevice`, `BTLEBikeSpeedAndCadenceDevice`, or `BTLEBikePowerDevice` accumulating `948.384 m` (`444` revs at `2.136 m`), disconnecting (`unregisterSensors()`), reconnecting (`registerSensors()`, `INITIAL_BASELINE` at `rev = 444`), and receiving `rev = 445, 446, 447` during active tracking, *When* `applyWheelSample` runs, *Then* `0` `"Negative increment detected"` warnings are logged, packet `rev = 445` increments immediately (`+2.136 m`), total distance reaches `954.792 m`, and `mLapDistanceSensor` matches identically.
* **AC-2 (`> 64 s` / `> 32 s` Disconnect Rollover & Battery-Pull Rollback Safety)**: *Given* a `> 64 s` (CSC) / `> 32 s` (CPS) disconnect or hardware counter reset to `0` (both across disconnect and mid-connection without disconnect), *When* packets resume, *Then* packet #1 post-disconnect emits no aliased `speedMps` spike, mid-connection rollback `444 -> 0` returns `IGNORED_OUT_OF_RANGE` (`0` distance/speed/`notifyWheelRevolutions` corruption) and re-anchors cleanly for `rev = 1` (`+2.136 m`), and `UINT32` wrap (`0xFFFFFFFE -> 2`) computes `revDiff = 4`, `deltaDistanceMeters = 8.0 m`.
* **AC-3 (Pause / Auto-Pause / Not-Tracking & Independent Lap Parity)**: *Given* pre-disconnect revolutions while paused/not-tracking followed by reconnect and active `rev = 445, 446, 447`, *Then* total distance equals `3 * 2.136 = 6.408 m`; *Given* `newLap()` before or after disconnect, *Then* `mLapDistanceSensor` resets independently and accumulates from the very first post-lap moving packet without dropping 1 revolution.

---

## 4. Unit Test Matrix & Traceability (`TST-SEN-042`)
| Test Case | Scenario & Concrete Assertions | Target Test Suite(s) | Requirement | Status |
| :--- | :--- | :--- | :---: | :---: |
| `TST-SEN-042.1` | Mid-workout disconnect/reconnect (`444` revs -> `unregisterSensors`/`registerSensors` -> `444, 445, 446, 447`) across `BTLEBikeSpeedDevice`, `BTLEBikeSpeedAndCadenceDevice`, and `BTLEBikePowerDevice`: `0` `Log.w("MyAccumulatorSensor", ...)`, exact `954.792 m` session & lap distance; initial `100 -> 101 -> 103` yields exact `2.096 * 3` (`TST-SET-126.2` sync) | `BTLEMeasurementParsingTest` | `REQ-SEN-042.1` | Planned |
| `TST-SEN-042.2` | `> 64 s` CSC / `> 32 s` CPS aliased `wheelEventTime` post-disconnect emits `INITIAL_BASELINE` (no speed spike) then normal `+delta`; battery-pull counter reset to `0` (across disconnect AND mid-connection `444 -> 0`, `1 -> 0`, `calibrationFactor = 0.0`) returns `IGNORED_OUT_OF_RANGE`, re-anchors cleanly, skips `notifyWheelRevolutions`, and resumes on `rev = 1`; `> 70 m/s` rejected vs `70.0 m/s` boundary & `UINT32` wrap (`0xFFFFFFFE -> 2`) accepted | `CscRevolutionTrackerTest`, `BTLEMeasurementParsingTest` | `REQ-SEN-042.2`, `REQ-SEN-042.3` | Planned |
| `TST-SEN-042.3` | Paused/not-tracking pre-disconnect revs (`0.0 m`) -> active post-reconnect `445..447` (`6.408 m`); auto-pause blocks post-reconnect increment until resumed; `newLap()` independent reset before/after disconnect with zero dropped first-lap revolution | `BTLEMeasurementParsingTest` | `REQ-SEN-042.4` | Planned |
| `TST-SEN-042.4` | Full existing `CscRevolutionTrackerTest`, `BTLEMeasurementParsingTest`, `MyAccumulatorSensorTest`, `AccumulatorTest`, `HardwareHalIngestionIntegrationTest`, LoC/Detekt/Architecture/Interface/DetailedDesign contracts, and `verify_requirement_governance.py` pass 100% | Targeted + Governance Contracts | `REQ-SEN-042.4` | Planned |
