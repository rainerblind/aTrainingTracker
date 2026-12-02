# Stage 3 Implementation Plan: ATT-9970 - Smartphone Hip-Belt Running Dynamics (VO & GCT)

**Ticket**: [ATT-9970](https://atrainingtracker.atlassian.net/browse/ATT-9970) | **Parent Epic**: [ATT-8190](https://atrainingtracker.atlassian.net/browse/ATT-8190) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Requirements**: `REQ-FIL-067` (`.1`–`.4`) | **Tests**: `TST-FIL-067` (`.1`–`.4`) | **Code Lock**: Active (`0` edits in `app/src/` until Gate 3 `PASS`)  
**Author**: AI Agent 1 (Lane 2 Author) | **Date**: 2026-12-02

---

## 1. SWE.2 / SWE.3 Architectural Decomposition
* **Layer Boundaries & Pure-JVM Reuse**:
  * **DSP Core (`banalservice/odometry/SmartphoneRunningDynamicsEstimator.kt`)**: Pure Kotlin, zero Android imports, zero heap allocation on `100 Hz` hotpath. Reuses `BiquadBandPass` & `BiquadSection` from `ImuCadenceDsp.kt`, closed-form quaternion row-2 world-vertical projection (supporting 3-element HAL `ROTVEC` via `qw = sqrt(max(0.0, 1.0 - (qx² + qy² + qz²)))` matching `PhoneCarriageClassifier.kt:275-279`) + `0.25 Hz` DC gravity/bias LPF, with deterministic 3D `0.25 Hz` gravity-LPF fallback when `ROTVEC` is absent, degenerate (`normSq <= 1e-12`), or stale (`> 2_000L` ms; cached `ROTVEC` cleared on `reset()`/`resetForGap()`). Rejects non-finite/negative/non-monotonic (`ts <= lastRawTsMs`) samples and checks `> 500 ms` gaps **before** `100 Hz` (`10 ms`) linear grid resampling (`avgDtMs <= 25.0 ms` rate guard). Uses pre-allocated `300`-sample ring + `96`-sample scratch `vel`/`pos` arrays for per-step detrended double-integration VO (`[5.0, 13.0] cm`) and `8.0 Hz` LPF `0.10`-threshold sub-sample interpolated GCT (`140..400 ms`), strictly gated on `committedMode == RUN_WAIST_HIP` AND effective cadence `>= 130.0 spm`.
  * **Device Controller (`banalservice/devices/AttFusedRunningDynamicsController.kt`)**: Mirrors `AttFusedCadenceController.kt`. Owns `SmartphoneRunningDynamicsEstimator`, buffers pending `(voChanged, voValue, gctChanged, gctValue)` inside leaf lock `rdLock`, and flushes `MySensor<Double>` registrations/updates/unregistrations strictly outside `rdLock` via `host.applyOutputsSynchronized` (preserving `AttFusedDevice` 3-level lock order `this -> horizontal/cadence/rd -> vertical`). Reads `SmartphoneImuCadenceEstimator.latestCadence` safely via `@Volatile` (eliminating cross-thread data race with `cadenceLock`).
  * **Device Wiring (`AttFusedDeviceHardwareHelper.kt`, `AttFusedDevice.kt`, `SpeedAndLocationDevice_ATTFused.kt`)**: Add `RunningDynamicsSensorHostAdapter` + optional `runningDynamics: AttFusedRunningDynamicsController? = null` on `dispatchHorizontalImuEvent()` (preserving ABI). Forward `TYPE_ROTATION_VECTOR`/`TYPE_GAME_ROTATION_VECTOR` (with `nowMs`) and `TYPE_ACCELEROMETER` (with `mode`, `cadence.cadenceEstimator.latestCadence`). Wire `runningDynamicsController.onCarriageModeChanged(horizontalController.currentCarriageMode, timestampMs)` in **both** `onCarriageModeChanged(...)` AND `handleSportTypeChanged(...)` on both devices (covering concurrent `modeChanged && hintChanged` `RUN -> BIKE` exits where `AttFusedCarriageCoordinator.kt:248-253` skips `onCarriageModeChanged`). Preserve active RD sensors across `LocationUnavailable()`; call `runningDynamicsController.reset(clearSensors = true)` in `AttFusedDevice.removeAndUnregisterHorizontalSensors()` (when `!isPositionFusionEnabled`), `onAccumulatorsReset()`, and `shutDown()`.
  * **Arbitration & Attribution (`MySensorManager.java`, `DeviceType.java`)**: Add `RUNNING_DYNAMICS_PRIORITY = { RUN_SPEED, HRM, ATT_FUSED }` registered for `VERTICAL_OSCILLATION` & `GROUND_CONTACT_TIME` in constructor and `getPriorityArray()`; split `VERTICAL_OSCILLATION`/`GROUND_CONTACT_TIME` in `DeviceType.getDeviceTypeList()` to include `HRM` + `ATT_FUSED`.
  * **Living SWE.2 / SWE.3 / SYS.2 Docs (`REQ-PRO-114`)**: Update `docs/architecture.md`, `docs/architecture/detailed_design/fusion_ekf.md`, `docs/architecture/detailed_design/banal_service.md`, and `docs/system/sysreq_live_tracking.md` during Stage 4/5 once classes exist.

## 2. Target LoC Budgets & File Plan (`REQ-PRO-129.2`)
| File (`app/src/main/java/com/atrainingtracker/...`) | Current LoC | Target LoC Ceiling | Planned Responsibility |
| :--- | ---: | :--- | :--- |
| `banalservice/odometry/SmartphoneRunningDynamicsEstimator.kt` | `new` | `<= 420` (cap `1,500`) | Pure-Kotlin 100 Hz `ACC+ROTVEC` VO/GCT DSP core, zero-alloc hotpath, `RUN_WAIST_HIP` + `>= 130 spm` double gate |
| `banalservice/devices/AttFusedRunningDynamicsController.kt` | `new` | `<= 220` (cap `1,500`) | Leaf-locked controller & dynamic Rule-52 `VERTICAL_OSCILLATION`/`GROUND_CONTACT_TIME` sensor lifecycle |
| `banalservice/odometry/SmartphoneImuCadenceEstimator.kt` | `1,120` | `<= 1,125` (cap `1,500`) | Annotate `latestCadence` `@Volatile` for lock-free cross-thread visibility from 100 Hz RD hotpath |
| `banalservice/devices/AttFusedDeviceHardwareHelper.kt` | `494` | `<= 540` (cap `1,500`) | Add `RunningDynamicsSensorCallbacks`/`HostAdapter` & optional `runningDynamics` param in `dispatchHorizontalImuEvent` |
| `banalservice/devices/AttFusedDevice.kt` | `483` | `<= 530` (cap `1,500`) | Compose `runningDynamicsController`, preserve across `LocationUnavailable()`, wire mode/sport/toggle/reset/shutdown |
| `banalservice/devices/SpeedAndLocationDevice_ATTFused.kt` | `402` | `<= 440` (cap `1,500`) | Legacy shim parity wiring `runningDynamicsController` (incl. `handleSportTypeChanged`) |
| `banalservice/sensor/MySensorManager.java` | `739` | `<= 765` (cap `1,500`) | Add `RUNNING_DYNAMICS_PRIORITY` (`RUN_SPEED > HRM > ATT_FUSED`) + constructor & `getPriorityArray()` registration |
| `banalservice/devices/DeviceType.java` | `305` | `<= 315` (cap `1,500`) | Expose `ATT_FUSED` alongside `HRM` for `VERTICAL_OSCILLATION` & `GROUND_CONTACT_TIME` in `getDeviceTypeList()` |

* **UI Consistency (`docs/design_guidelines.md`)**: `N/A` — zero UI composables, layouts, or localized strings added or modified (`Localization Parity: N/A - 0 string changes`).

## 3. Atomic Step-by-Step Implementation Sequence (Stage 4 — Strictly Post-Gate-3 `PASS`)
1. **Step 1 (Pure-Kotlin DSP Core — `REQ-FIL-067.1`/`.2`)**: Create `SmartphoneRunningDynamicsEstimator.kt` reusing `ImuCadenceDsp`'s `BiquadBandPass`/`BiquadSection`. Implement 3- & 4-element `ROTVEC` quaternion world-Z projection (`qw = sqrt(max(0.0, 1.0 - (qx²+qy²+qz²)))`) with `> 2_000L` ms staleness fallback to 3D `0.25 Hz` gravity-LPF (clearing cached `ROTVEC` on `reset()`/`resetForGap()`), **pre-resample** `> 500 ms` gap & non-monotonic (`ts <= lastRawTsMs`) guard before `100 Hz` (`10 ms`) linear resampling (`avgDtMs <= 25.0 ms`), pre-allocated ring/scratch buffers, per-step VO, `8.0 Hz` LPF `0.10`-threshold sub-sample GCT, and strict `RUN_WAIST_HIP` + `>= 130.0 spm` double gate. Add `SmartphoneRunningDynamicsEstimatorTest.kt` (`TST-FIL-067.1`, `TST-FIL-067.2`).
2. **Step 2 (Thread-Safe Cadence Read, Leaf-Locked Controller & `ATT_FUSED` Wiring — `REQ-FIL-067.3`)**: Mark `SmartphoneImuCadenceEstimator.latestCadence` `@Volatile`; create `AttFusedRunningDynamicsController.kt`; extend `AttFusedDeviceHardwareHelper.kt` (`RunningDynamicsSensorHostAdapter`, optional `runningDynamics` param); wire into `AttFusedDevice.kt` and `SpeedAndLocationDevice_ATTFused.kt` across `onCarriageModeChanged(...)`, `handleSportTypeChanged(...)`, `LocationUnavailable()`, `removeAndUnregisterHorizontalSensors()` (`reset(clearSensors = true)`), `onAccumulatorsReset()`, and `shutDown()`. Add `AttFusedRunningDynamicsTest.kt` (`TST-FIL-067.3`).
3. **Step 3 (Arbitration & Attribution — `REQ-FIL-067.4`)**: Add `RUNNING_DYNAMICS_PRIORITY` (`RUN_SPEED > HRM > ATT_FUSED`) to `MySensorManager.java` and `DeviceType.ATT_FUSED` to `DeviceType.getDeviceTypeList()` for `VERTICAL_OSCILLATION`/`GROUND_CONTACT_TIME`. Add `MySensorManagerRunningDynamicsPriorityTest.kt` and update `DeviceTypeSensorMappingTest.kt`, `DevicesDatabaseManagerTest.kt:684-688` (`listOf(1L) -> listOf(1L, 8L)`), and `SensorSourceDialogPriorityTest.kt:541` (`listOf(1L, 2L, 7L)` confirming `HRM < ATT_FUSED`).
4. **Step 4 (Offline Replay Harness & Corpus Benchmarks — `REQ-FIL-067.4`)**: Wire `SmartphoneRunningDynamicsEstimator` into `OfflineTelemetryReplayHarness.kt` / `OfflineReplayModels.kt` (appending `phone_vo_cm,phone_gct_ms` to `OneHzReplayRow.CSV_HEADER`/`toCsvLine()`, updating `OfflineTelemetryReplayHarnessTest.kt:357` comma assertion `14 -> 16`, and clearing `lastPhoneVo = null` / `lastPhoneGct = null` on `null` callbacks to prevent stale latch). Add synthetic + conditional Pixel 10 corpus tests: `2026-11-26_162202` vs Polar H10 tolerances + walking-break suppression, and strictly `0` emissions on `2026-11-30_180637` (`RUN_HANDHELD`) + all archived walking/cycling sessions.
5. **Step 5 (SWE.2 / SWE.3 / SYS.2 Living Docs & Verification)**: Sync `docs/architecture.md`, `docs/architecture/detailed_design/fusion_ekf.md`, `docs/architecture/detailed_design/banal_service.md`, and `docs/system/sysreq_live_tracking.md`. Run Tier 1 Gradle suites (`--rerun`), `:app:detekt` / `:app:pmdMain`, `verify_requirement_governance.py`, and `tools/auto_gate.py --ticket ATT-9970 --tier tier-a --write-bundle`.

## 4. Invariants, Concurrency & Rollback Plan
* **Non-Negotiable Invariants**: `PolarH10RunningDynamicsEstimator` untouched; zero heap allocations on `100 Hz` hotpath; `@Volatile latestCadence` lock-free visibility; leaf `rdLock` never invokes `MySensorManager`/`MyDevice`; Rule 52 guarantees `0` phantom VO/GCT rows or extrema outside `RUN_WAIST_HIP` `>= 130 spm`; zero DB/string/UI changes.
* **Verification Commands**:
  ```bash
  ./gradlew :app:testDebugUnitTest --rerun \
    --tests "com.atrainingtracker.banalservice.odometry.SmartphoneRunningDynamicsEstimatorTest" \
    --tests "com.atrainingtracker.banalservice.devices.AttFusedRunningDynamicsTest" \
    --tests "com.atrainingtracker.banalservice.devices.AttFusedDeviceTest" \
    --tests "com.atrainingtracker.banalservice.devices.DeviceTypeSensorMappingTest" \
    --tests "com.atrainingtracker.banalservice.database.DevicesDatabaseManagerTest" \
    --tests "com.atrainingtracker.banalservice.sensor.MySensorManagerRunningDynamicsPriorityTest" \
    --tests "com.atrainingtracker.trainingtracker.ui.tracking.controltracking.SensorSourceDialogPriorityTest" \
    --tests "com.atrainingtracker.banalservice.replay.OfflineTelemetryReplayHarnessTest" \
    --tests "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest" \
    --tests "com.atrainingtracker.trainingtracker.build.DetailedDesignParityContractTest" \
    --tests "com.atrainingtracker.trainingtracker.build.InterfaceSignatureDriftContractTest"
  ```
* **Rollback**: Isolated on `feature/ATT-9970`; cleanly revertible before post-Stage-6 squash merge onto `sprint/2026-12-01_03_Nacht`.
