# Stage 2 Requirement & Test Specification: ATT-10482 — Prevent ANTRunSpeedDevice from Unconditionally Registering and Recording Dead CALORIES = 0 Stream

**Ticket**: [ATT-10482](https://atrainingtracker.atlassian.net/browse/ATT-10482) | **Parent Epic**: [ATT-5910](https://atrainingtracker.atlassian.net/browse/ATT-5910) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Reserved IDs**: `REQ-SEN-045` (`.1`–`.3`), `TST-SEN-045` (`.1`–`.3`) | **Localization Parity**: `N/A - 0 string changes` | **Revision**: `Rev 1` (Gate 3 `ATT-10540`)  
**Author**: AI Agent 1 (Lane 3 Author) | **Date**: 2026-12-14

---

## 1. Formal Requirement Specification (`REQ-SEN-045`)
- **Title**: Lazy Sensor-Presence Registration & Teardown for ANT+ Foot Pod Calories (`ATT-10482`) `[Planned]`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-003`
- **Priority**: Medium | **Type**: Functional | **Verification Method**: Unit, Integration
- **Implementation**: `ANTRunSpeedDevice.java`

### Normative Clauses (`REQ-PRO-161` Q1–Q5 Compliant)
1. **Zero-Emission Suppression & Lazy Registration on Positive Calorie Data (`REQ-SEN-045.1`)**:
   - An ANT+ Stride Speed & Distance foot pod (`DeviceType.RUN_SPEED`) SHALL register `SensorType.CALORIES` into `MySensorManager` strictly upon receiving a valid positive cumulative calorie reading (`0 < cumulativeCalories <= Integer.MAX_VALUE`) rather than during initial sensor registration, ensuring foot pods emitting only zero or absent calorie pages never populate `CALORIES` in `MySensorManager`, `mAccumulatedSensorTypeSet`, workout samples, or summaries and never mask any other active calorie source.
2. **Baseline-Accurate Accumulation, Pause Gating & Resume Rehydration (`REQ-SEN-045.2`)**:
   - Upon dynamic registration of `SensorType.CALORIES`, the ANT+ foot pod SHALL accumulate strictly non-negative calorie deltas while respecting active tracking/pause state and preserving resumed `MySensorManager` initial calorie values—accounting for any prior observed zero baseline (`0 -> N` yields `+N` kcal when actively tracking) while anchoring directly on pre-populated non-zero hardware counters (`B -> B + d` yields `+d` kcal without a phantom `+B` jump) and rejecting negative or out-of-range (`> Integer.MAX_VALUE`) calorie payloads.
3. **Disconnect Teardown, Session Reset & Post-Shutdown Isolation (`REQ-SEN-045.3`)**:
   - The ANT+ foot pod SHALL enforce symmetric lifecycle teardown for `SensorType.CALORIES`: deactivating, unregistering from `MySensorManager`, removing any dynamically registered calorie sensor, clearing cached zero-baseline state, and rejecting late/buffered calorie callbacks while disconnected (`unregisterSensors()`) until reconnection (`registerSensors()`) so neither late disconnected packets nor reconnect can resurrect `CALORIES` without fresh positive data; clearing cached zero-baseline state on session accumulator reset (`onAccumulatorsReset()`); and ignoring subsequent late calorie callbacks after permanent teardown (`shutDown()`).

### Chesterton's Fence (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-SEN-045` targeting `ANTRunSpeedDevice.java`, extending Rule 52 sensor-presence gating (`ATT-4368`), `ANTHeartRateDevice` lazy `RR_INTERVAL` registration (`REQ-CON-027`), and `REQ-SEN-043.4` (`ATT-10471` observed-only `AccumulatedSensors`).
2. **Historical Origin & Commit Trace**: Legacy `ANTRunSpeedDevice.addSensors()` pre-dates Rule 52; `ATT-10477` (`REQ-SEN-044`) updated `ANTRunSpeedDevice` distance calibration without changing `mCaloriesSensor`.
3. **Root Reason for Existing Formulation**: Early ANT+ SDM implementation eagerly registered all 7 `AntPlusStrideSdmPcc` sensors assuming every foot pod populated calorie pages.
4. **Preservation of Core Invariants**: Retains all 6 core SDM sensors (`CADENCE`, `SPEED_mps`, `PACE_spm`, `DISTANCE_m`, `DISTANCE_m_LAP`, `STRIDES`), `ATT-10477` `RawFootPodDistanceProvider` incremental distance & `mDistanceLock`, `DeviceType.CALORIES -> {RUN_SPEED}`, `ActivityType` `CALORIES` visibility, `BTLERunSpeedDevice` parity, `TrackerService` resume `setInitialSensorValue(CALORIES, ...)`, and `0` DB/UI/string edits.

---

## 2. Acceptance Criteria (Given-When-Then)
- **AC-1 (`REQ-SEN-045.1`)**: *Given* an `ANTRunSpeedDevice` connected to a Garmin Foot Pod emitting `cumulativeCalories == 0` or no calorie pages, *When* a workout is tracked, *Then* `SensorType.CALORIES` is never registered in `ANTRunSpeedDevice` or `MySensorManager`, `CALORIES` is absent from `getAccumulatedSensorTypeSet()`, and any other active calorie source remains unmasked.
- **AC-2 (`REQ-SEN-045.1`, `REQ-SEN-045.2`)**: *Given* an `ANTRunSpeedDevice` connected to an SDM pod emitting valid `cumulativeCalories > 0`, *When* the first positive reading arrives, *Then* `mCaloriesSensor` is dynamically registered and accumulates accurate pause-gated deltas (including `0 -> N` zero-baseline capture, `B -> B + d` non-zero counter anchoring, and resumed `MySensorManager` initial values).
- **AC-3 (`REQ-SEN-045.3`)**: *Given* a dynamically registered `mCaloriesSensor`, *When* the foot pod disconnects (`unregisterSensors()`) or shuts down (`shutDown()`), *Then* `mCaloriesSensor` is cleanly deactivated, unregistered from `MySensorManager`, and removed from `ANTRunSpeedDevice`, reconnect does not resurrect it until new positive data arrives, and post-shutdown callbacks are ignored.

---

## 3. Test Specification & Traceability Matrix (`TST-SEN-045`)
| Test ID | Target Suite (`app/src/test/...`) | Verification Scope (`@Tst` Methods) | Maps To |
| :--- | :--- | :--- | :--- |
| `TST-SEN-045.1` | `banalservice/devices/ant_plus/ANTRunSpeedDeviceTest.kt` | Initial `addSensors()`/`registerSensors()` omits `CALORIES` while registering all 6 core SDM sensors; repeated `cal == 0`, negative (`-5`), and overflow (`Long.MAX_VALUE`) callbacks never register `CALORIES` in `ANTRunSpeedDevice` or `MySensorManager` (`getAccumulatedSensorTypeSet()` excludes `CALORIES`); co-registered active `CALORIES` sensor on another device stays selected as `ProxySensor` source. | `REQ-SEN-045.1` |
| `TST-SEN-045.2` | `banalservice/devices/ant_plus/ANTRunSpeedDeviceTest.kt` | First `cal > 0` lazily creates/pre-seeds/registers/activates `mCaloriesSensor` in `ANTRunSpeedDevice` & `MySensorManager`: (a) `0 -> 5 -> 12` yields `5` immediately on registration (zero transient `0` push) then `12` kcal during tracking; (b) pre-populated `100 -> 115` anchors cleanly to `0` then `15` kcal; (c) paused/non-tracking state suppresses increment (`respectPause = true`); (d) pre-seeded `MySensorManager.setInitialValue(CALORIES, 250)` rehydrates `250 + delta`; (e) subsequent `cal == 0` counter reset re-anchors safely. | `REQ-SEN-045.2` |
| `TST-SEN-045.3` | `ANTRunSpeedDeviceTest.kt`, `FootPodCalibratorTest.kt`, `DeviceTypeSensorMappingTest.kt`, `ActivityTypeTest.kt`, Contract Suites | `unregisterSensors()` deactivates (`!isActivated()`), unregisters from `MySensorManager` (`ProxySensor.sourceSensor == null`), removes `CALORIES` from `ANTRunSpeedDevice`, drops late/buffered `cal > 0` packets arriving while disconnected (before reconnect `registerSensors()`) with zero zombie registration, and clears zero-baseline so reconnect (`registerSensors()`) does not resurrect `CALORIES` until new `cal > 0`; `onAccumulatorsReset()` clears zero-baseline & resets active `CALORIES` to `0`; `shutDown()` blocks late `cal > 0` zombie registration; concurrent callback vs teardown stress passes NPE-free; regression + LoC/SWE.3 (`banal_service.md`)/ABI contract suites pass. | `REQ-SEN-045.3` |
