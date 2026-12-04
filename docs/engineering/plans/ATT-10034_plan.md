# Stage 3: Implementation Plan - ATT-10034: Fix iTPMS Wheel Circumference Calibration Failing to Lock on Real Rides (Rev 1)

**Ticket**: `ATT-10034` (`5 SP`, `Bug`, `severity-major`, `tier-a`) | **Parent Epic**: `ATT-166` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-03_03_Nacht` | **Branch**: `feature/ATT-10034` (base `181dc832`) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-03  
**Requirement Mapping**: `REQ-SEN-040` (`REQ-SEN-040.1`–`.5`) | **Test Mapping**: `TST-SEN-040` (`TST-SEN-040.1`–`.5`) | **Gate 3 Subtask**: `ATT-10044`

---

## 1. Architecture, Clock-Domain Causality, Thread-Safety & LoC Budgets (`SWE.2` / `SWE.3`)
* **Single Monotonic Clock Domain & Causal 1-Tick Delayed `pendingGnssFix` Pipeline (`REQ-SEN-040.2`)**:
  * Both wheel and GNSS timestamps run strictly on one monotonic domain (`monotonicClockMsProvider: () -> Long = ClockDevice::getMonotonicTimeMs`, injectable for tests): `ItpmsLocationBridge` resolves GNSS fix timestamps via `location.elapsedRealtimeNanos / 1_000_000L` (guarded by `±60_000L` ms skew fallback to `monotonicClockMsProvider()` matching `VehicleDrivingBridge.resolveMonotonicTimestampMs`) and records `WheelMeasurementListener.onWheelDistance()` arrivals using `monotonicClockMsProvider()` (never `System.currentTimeMillis()`).
  * **Causal 1-Tick Delayed Buffering**: `SpeedAndLocationDevice.onNewLocation()` (strictly `DeviceType.SPEED_AND_LOCATION_GPS`) and `AttFusedHorizontalController.processLocation()` (strictly raw pre-EKF `Location`) forward raw fixes to `ItpmsLocationBridge.onRawGnssLocation()`. After monotonic timestamp dedup, `ItpmsLocationBridge` flushes any prior `pendingGnssFix` and latches the new raw fix + nullable finite `WORLD_YAW_RATE_radps` into `pendingGnssFix`. When bracketing wheel samples arrive (`t_w0 <= pending.tsMonoMs <= t_w1`, `1..3000 ms`, `d_w1 >= d_w0`) or on the next GNSS fix / `ClockTick`, `WheelDistanceSynchronizer` linearly interpolates `d_interp(pending.tsMonoMs)` and dispatches to `ItpmsSessionCoordinator`. Both `WheelDistanceSynchronizer` and `ItpmsLocationBridge` (`pendingGnssFix`, `lastRawGnssFixTsMonoMs`) reset explicitly on `RESET_ACCUMULATORS_INTENT`, `TrackingMode.READY`, `BANALService.onDestroy()`, `TrackingMode.PAUSED` (clears `pendingGnssFix` + breaks segments), and non-monotonic backward distance jumps (`d < prevD - 1e-6`).
* **Unbound `MainActivity` Safety, Plain-JVM `§5.5` Isolation & Zero Hotpath SQLite (`REQ-SEN-040.2`, `.3`, `.4`)**:
  * `ItpmsLocationBridge.isItpmsWheelDevice(MyDevice)` is strictly in-memory (`0` SQLite reads on 1-Hz hotpath): `BIKE_SPEED || BIKE_SPEED_AND_CADENCE || (BIKE_POWER && getSensor(DISTANCE_m)?.value is Number)`; `BikePowerSensorsHelper` DB flag queries stay on `Dispatchers.IO`.
  * `BANALService` registers BOTH `mItpmsClockTickListener` (driving GPS-free `DualWheelTpmsEstimator` at 1 Hz without `MainActivity`) and `mItpmsWheelMeasurementListener` in `onCreate()`, and unregisters BOTH + calls `ItpmsLocationBridge.resetSessionState()` in `onDestroy()`. `ItpmsLocationBridge` NEVER cold-instantiates `BANALServiceRepository.getInstance(context)` when `mode != TRACKING` or active wheel devices are empty (using `BANALServiceRepository.getExistingInstanceOrNull()` for `PAUSED`/`READY`/disconnect breaks, preserving `§5.5` / `BANALServiceLifecycleTest`).
  * `BANALServiceRepository` removes the UI-bound `delay(1000)` iTPMS loop (`:707-731`), reads active remote devices from `BANALService.getDeviceManager()?.databaseIdsOfActiveRemoteDevices` (falling back to `_activeRemoteDevicesIds.value`), lazily refreshes wheel positions when the active wheel-device set changes, calls `breakAllSegments()` on `PAUSED` (`:279`, `:809`), and resolves `persistConvergedCircumferences(equipmentId = null)` by intersecting non-retired `BSportType.BIKE` links strictly across the **converged wheel device IDs** from `ItpmsSessionCoordinator` (zero `firstOrNull()` fallback).
  * **Lock Ordering (Acyclic, Leaf-Only)**: `ItpmsLocationBridge.stateLock` -> snapshot outside lock -> `ItpmsSessionCoordinator.itpmsLock` -> `emitTpmsAlert` strictly outside lock. SWE.3 `docs/architecture/detailed_design/banal_service.md` updated in Stage 4 (`REQ-PRO-114`); `0` edits to `WorkoutRepository.kt`.

| Target Production File (`app/src/main/java/...`) | Current LoC | Target LoC Cap | Change Summary |
| :--- | :---: | :---: | :--- |
| `com/atrainingtracker/banalservice/tpms/IndirectTpmsEstimator.kt` | 417 | <= 525 | Anchor-holding segment integration, `breakSegment()`, `@JvmOverloads` `yawRateRadPerSec: Double? = null` + circular-EMA bearing fallback, `MAX_GNSS_ACCURACY_METERS = 10.0`, reliability-weighted Kish `n_eff` Student-t CI (`SE_w = sqrt((W2/(W*(W^2-W2)))*Q)`) |
| `com/atrainingtracker/banalservice/tpms/WheelDistanceSynchronizer.kt` | 0 | <= 150 | Pure-JVM monotonic 2-sample bracketed linear wheel-distance interpolator (`recordWheelDistance`, `interpolateAt`, `removeSensor`, `reset`, backward-jump slot reset) |
| `com/atrainingtracker/banalservice/tpms/ItpmsLocationBridge.kt` | 0 | <= 220 | Monotonic pre-EKF GNSS dedup + causal 1-tick `pendingGnssFix` buffer, `WheelMeasurementListener` & `ClockTickListener` adapters, zero-SQLite `isItpmsWheelDevice()`, `resetSessionState()` |
| `com/atrainingtracker/trainingtracker/repositories/ItpmsSessionCoordinator.kt` | 424 | <= 500 | Split single-wheel GNSS & dual-wheel clock paths, `breakAllSegments()`, `onWheelSensorDisconnected(sensorId)`, converged-wheel-ID bike resolver hook |
| `com/atrainingtracker/trainingtracker/repositories/BANALServiceRepository.kt` | 1303 | <= 1320 | Remove `delay(1000)` iTPMS loop, expose `getExistingInstanceOrNull()`, unbound `DeviceManager` active-device wheel cache refresh, `PAUSED -> breakAllSegments()`, converged-wheel-ID bike intersection |
| `com/atrainingtracker/banalservice/BANALService.java` | 1194 | <= 1230 | Register/unregister BOTH `mItpmsClockTickListener` & `mItpmsWheelMeasurementListener`, reset `ItpmsLocationBridge` in `clearInferredSportTelemetry()` & `onDestroy()` |
| `com/atrainingtracker/banalservice/devices/SpeedAndLocationDevice.java` | 887 | <= 900 | Forward raw `DeviceType.SPEED_AND_LOCATION_GPS` `Location` pre-smoothing to `ItpmsLocationBridge` |
| `com/atrainingtracker/banalservice/devices/AttFusedHorizontalController.kt` | 844 | <= 855 | Forward raw pre-EKF `Location` in `processLocation()` to `ItpmsLocationBridge` |
| `com/atrainingtracker/trainingtracker/database/EquipmentAndSportTypeDiscoveryManager.kt` | 468 | <= 500 | Intersect strictly **non-empty** per-device non-retired equipment sets (with `bSportType`-filtered fallback) in `resolveIdentity()` |
| `com/atrainingtracker/trainingtracker/tracker/PostWorkoutFinalizer.kt` | 602 | <= 620 | Stage 7a fallback to `repository.getWorkoutDataDirect(workoutId)?.equipmentId` post-clustering |
| `com/atrainingtracker/trainingtracker/ui/equipment/EquipmentViewModel.kt` | 538 | <= 550 | Add `sportType: BSportType = if (frameType > 0) BIKE else RUN` & `val isBike` on `EquipmentItem`, hydrated from `EquipmentData.sportType` |
| `com/atrainingtracker/trainingtracker/ui/equipment/EquipmentTabsScreen.kt` | 829 | <= 835 | Replace `frameType > 0` (`:95-96, 314-320`) with `item.isBike` and set `sportType` on `newItem` |
| `com/atrainingtracker/trainingtracker/ui/equipment/EditEquipmentDialog.kt` | 598 | <= 605 | Replace `item.frameType > 0` (`:169, 173`) with `item.isBike` |

---

## 2. UI Consistency (`docs/design_guidelines.md`), Upgrade-Path (§5.6), Invariants & Rollback
* **UI / Upgrade / Rollback**: Zero new UI controls or strings (`Localization Parity: N/A`); `BikeTypeSelector` already handles `frameType == 0`. Zero DB migrations (`Devices.db` v18 & `Equipment.db` v5 unchanged). Single atomic commit on `feature/ATT-10034` enables clean revert.
* **Preserved Invariants**: 0-arg `clearBreadcrumbs()` ABI, `REQ-SEN-036.4` silent `-1.0` reset, `REQ-SEN-034.2` GPS-free dual-wheel alerting, `IF-SWE-03` `onGatedStep(Double, Double)` ABI, exact unweighted `ATT-9989` Student-t CI algebra (`TST-SEN-039.2`), `0.6%`/`1.0%` thresholds, plain-JVM `§5.5` isolation, and strict Code Lock (`Rule 4.1`: zero `app/src/` edits prior to `check-gate ATT-10044` exiting `0`).

---

## 3. Atomic Stage 4 Implementation Sequence & Verification
* **Step 0 (`Rule 4.1`)**: Confirm `python3 tools/jira_util.py check-gate ATT-10044` returns `GATE_PASSED` (`exit 0`).
* **Step 1 (`REQ-SEN-040.1`)**: Update `IndirectTpmsEstimator.kt`: anchor-holding (`MAX_STALL_TICKS = 3`, `MAX_ANCHOR_SPAN_SEC = 5.0`), `breakSegment()`, `@JvmOverloads processTelemetry(..., yawRateRadPerSec: Double? = null)`, gyro `< 3.0 deg/s` + circular-EMA bearing fallback (`alpha = 0.4`, instant `>= 8.0 deg/s`), `MAX_GNSS_ACCURACY_METERS = 10.0`, and reliability-weighted Student-t CI `SE_w = sqrt((W2 / (W * (W^2 - W2))) * sum(w_i * (x_i - mean_w)^2))` guarded on `W > 0.0 && W * W - W2 > 1e-12`, `n >= 8`, `n_eff = W^2 / W2 >= 6.0`, `r_95 <= 0.20%`.
* **Step 2 (`REQ-SEN-040.2`, `.3`)**: Implement `WheelDistanceSynchronizer.kt` & `ItpmsLocationBridge.kt` (monotonic clock domain, causal 1-tick `pendingGnssFix`, zero-SQLite `isItpmsWheelDevice()`, `getExistingInstanceOrNull()` on non-tracking/empty-wheel ticks, full lifecycle resets); wire `BANALService.java` (both listeners registered & unregistered + `onDestroy()`/`clearInferredSportTelemetry()` reset), `SpeedAndLocationDevice.java`, `AttFusedHorizontalController.kt`, `ItpmsSessionCoordinator.kt`, and `BANALServiceRepository.kt` (remove `delay(1000)` loop, `PAUSED -> breakAllSegments()`, unbound `DeviceManager` active-device refresh).
* **Step 3 (`REQ-SEN-040.4`)**: Intersect strictly **non-empty** per-device non-retired equipment sets (with `bSportType`-filtered fallback) in `EquipmentAndSportTypeDiscoveryManager.resolveIdentity()`, read `repository.getWorkoutDataDirect(workoutId)?.equipmentId` post-clustering in `PostWorkoutFinalizer` Stage 7a, and intersect converged wheel-device bike links in `BANALServiceRepository.persistConvergedCircumferences()` (zero `firstOrNull()` fallback).
* **Step 4 (`REQ-SEN-040.5`)**: Add `sportType` & `isBike` to `EquipmentItem`, hydrate in `EquipmentViewModel`, and switch `EquipmentTabsScreen` & `EditEquipmentDialog` from `frameType > 0` to `item.isBike`.
* **Step 5 (`TST-SEN-040.1`–`.5`)**: Add/extend unit, replay (Pixel 10 `2026-12-03_060509.csv`), Compose UI, and lifecycle tests, update SWE.3 `docs/architecture/detailed_design/banal_service.md`, and run locked incremental Gradle (`Rule 7.5`, never `--rerun-tasks`):
  ```bash
  ./gradlew :app:testDebugUnitTest --rerun \
    --tests "com.atrainingtracker.banalservice.tpms.*" \
    --tests "com.atrainingtracker.banalservice.BANALServiceLifecycleTest" \
    --tests "com.atrainingtracker.banalservice.devices.SpeedAndLocationDevice*Test" \
    --tests "com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository*Test" \
    --tests "com.atrainingtracker.trainingtracker.tracker.PostWorkoutFinalizer*Test" \
    --tests "com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager*Test" \
    --tests "com.atrainingtracker.trainingtracker.ui.equipment.*" \
    --tests "*InterfaceSignatureDriftContractTest" --tests "*ArchitectureConformanceContractTest" \
    --tests "*DetailedDesignParityContractTest" --tests "*SourceTextReadingAuditContractTest" \
    --tests "*SystemLiveTrackingRequirementsContractTest" :app:detekt :app:assembleDebug
  ```

---

## 4. Requirement-to-Step & Test Traceability Matrix
| Requirement | Plan Step(s) | Target File(s) | Test Case | Test Suite(s) |
| :--- | :---: | :--- | :---: | :--- |
| `REQ-SEN-040.1` | Steps 1, 5 | `IndirectTpmsEstimator.kt` | `TST-SEN-040.1` | `IndirectTpmsEstimatorTest`, `ItpmsLocationBridgeAndSyncTest` |
| `REQ-SEN-040.2` | Steps 2, 5 | `WheelDistanceSynchronizer.kt`, `ItpmsLocationBridge.kt`, `ItpmsSessionCoordinator.kt`, `BANALServiceRepository.kt`, `BANALService.java`, `SpeedAndLocationDevice.java`, `AttFusedHorizontalController.kt` | `TST-SEN-040.2` | `ItpmsLocationBridgeAndSyncTest`, `BANALServiceRepositoryItpmsWiringTest`, `BANALServiceLifecycleTest` |
| `REQ-SEN-040.3` | Steps 2, 5 | `ItpmsLocationBridge.kt`, `ItpmsSessionCoordinator.kt`, `BANALServiceRepository.kt` | `TST-SEN-040.3` | `ItpmsLocationBridgeAndSyncTest`, `BANALServiceRepositoryItpmsWiringTest` |
| `REQ-SEN-040.4` | Steps 3, 5 | `EquipmentAndSportTypeDiscoveryManager.kt`, `PostWorkoutFinalizer.kt`, `BANALServiceRepository.kt` | `TST-SEN-040.4` | `EquipmentAndSportTypeDiscoveryManagerMovingSpeedTest`, `BANALServiceRepositoryItpmsWiringTest`, `PostWorkoutFinalizerItpmsTest` |
| `REQ-SEN-040.5` | Steps 4, 5 | `EquipmentViewModel.kt`, `EquipmentTabsScreen.kt`, `EditEquipmentDialog.kt`, `banal_service.md` | `TST-SEN-040.5` | `EditEquipmentDialogWheelPositionTest`, `EquipmentTabsCircumferenceRefreshUiTest`, Governance Contracts |
