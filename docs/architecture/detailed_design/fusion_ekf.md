# Detailed Design: Sensor Fusion, Phone Carriage & EKF/ERTS Engines (ASPICE SWE.3)

**Document ID**: `DOC-ARC-DD-FUSION`  
**Version**: 1.0.8  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  

**Units**: `AttFusedDevice` (`app/src/main/java/com/atrainingtracker/banalservice/devices/AttFusedDevice.kt`, 480 LOC), `AttFusedHorizontalController` (`AttFusedHorizontalController.kt`, 757 LOC), `AttFusedCarriageCoordinator` (`AttFusedCarriageCoordinator.kt`, 318 LOC), `AttFusedCadenceController` (`AttFusedCadenceController.kt`, 267 LOC), `AttFusedVerticalController` (`AttFusedVerticalController.kt`, 487 LOC), `AttFusedDemResolver` (`AttFusedDemResolver.kt`, 177 LOC), `AttFusedDeviceHardwareHelper` (`AttFusedDeviceHardwareHelper.kt`, 494 LOC), `SpeedAndLocationDevice_ATTFused` (`SpeedAndLocationDevice_ATTFused.kt`, 402 LOC legacy shim), `AltitudeAndSlopeDevice_ATTFused` (`AltitudeAndSlopeDevice_ATTFused.kt`, 253 LOC legacy shim), `PhoneCarriageClassifier` (`app/src/main/java/com/atrainingtracker/banalservice/odometry/PhoneCarriageClassifier.kt`, 1,498 LOC), `PhoneCarriageMode` (`PhoneCarriageMode.kt`), `UnicycleOdometryEkf` (`UnicycleOdometryEkf.kt`, 888 LOC), `KinematicAltitudeSlopeEkf` (`KinematicAltitudeSlopeEkf.kt`, 812 LOC), `ExtendedRtsOdometrySmoother` (`ExtendedRtsOdometrySmoother.kt`, 1,042 LOC), `ExtendedRtsAltitudeSlopeSmoother` (`ExtendedRtsAltitudeSlopeSmoother.kt`, <= 980 LOC)  
**Collaborators**: `BarometricAltitudeFilter`, `BarometricBucketDispersion`, `QuaternionGyroProjector`, `AttFusedTimestampNormalizer`, `WheelCircumferenceCalibrator`, `SmartphoneImuCadenceEstimator`, `ImuCadenceDsp`, `KinematicSportTypeDiscriminator`, `MultisportTransitionDetector`, `VehicleDrivingDetector`, `VehicleDrivingBridge`, `AttFusedPreferences`, `AttFusedAltitudePreferences`, `ElevationCacheDatabaseManager`, `ElevationService`, `MySensorManager`, `DeviceManager`, `DevicesDatabaseMigrationV17Helper`, `ErtsPostWorkoutRecomputer`, `GeoUtils`  
**SWE.2 Alignment**: `docs/architecture.md` §2, §3.2, §3.5, §4.8, §4.9 (`IF-SWE-04`, `IF-SWE-05`)  
**Requirement Trace**: `REQ-FIL-007`, `REQ-FIL-009`, `REQ-FIL-016`, `REQ-FIL-017`, `REQ-FIL-020`, `REQ-FIL-023`, `REQ-FIL-026`, `REQ-FIL-028`, `REQ-FIL-029`, `REQ-FIL-030`, `REQ-FIL-031`, `REQ-FIL-032`, `REQ-FIL-033`, `REQ-FIL-037`, `REQ-FIL-040`, `REQ-FIL-041`, `REQ-FIL-042`, `REQ-FIL-045`, `REQ-FIL-046`, `REQ-FIL-048`, `REQ-FIL-054`, `REQ-FIL-057`, `REQ-FIL-058`, `REQ-FIL-059`, `REQ-FIL-060`, `REQ-FIL-061`, `REQ-FIL-062`, `REQ-FIL-063`, `REQ-FIL-064`, `REQ-FIL-065`, `REQ-FIL-068`, `REQ-STB-023`, `REQ-STB-025`, `REQ-PRO-114`

---

## 1. Composite State Model
The sensor fusion subsystem pairs two Android sensor-fusion virtual devices (`SpeedAndLocationDevice_ATTFused` and `AltitudeAndSlopeDevice_ATTFused`, extending `MyDevice`) with pure-Kotlin EKF, classification, and post-workout Extended Rauch-Tung-Striebel (ERTS) engines:
1. **5-State Unicycle Odometry EKF (`UnicycleOdometryEkf`)**:
   - State vector $x = [E, N, v, \psi, b_{\omega_z}]^T$ (East/North meters in local ENU frame, forward speed $v$, world yaw heading $\psi$, vertical gyroscope bias $b_{\omega_z}$) with $5 \times 5$ covariance `p`.
   - Controlled by `recordSnapshots` (`false` in live `SpeedAndLocationDevice_ATTFused` to avoid heap churn; `true` in `ExtendedRtsOdometrySmoother` bounded by `MAX_SNAPSHOTS = 4096`), `postPauseDecoupleRemainingFixes` (`POST_PAUSE_DECOUPLE_FIXES = 3`), and stationary cluster / GNSS outage tracking (`MAX_GNSS_ACCURACY_METERS = 20.0`, `MIN_DOPPLER_SPEED_MPS = 3.0`).
2. **2/3-State Coupled Kinematic Altitude & Slope EKF (`KinematicAltitudeSlopeEkf`)**:
   - Coupled kinematics $h_k = h_{k-1} + g_{k-1} \cdot \Delta s_k$ (`is3StateMode`: `[h, g]` unanchored 2-State vs `[h, g, b_baro]` anchored 3-State).
   - Lifecycle flags: `isInitialized`, `hasReferenceAnchor`, `hasBarometerSample`, `standstillDurationSec`, `adaptiveBaroJitterVar`, `demChatterVarM2`, plus `AltitudeAndSlopeDevice_ATTFused` preference flags (`isEffectiveBarometer`, `isEffectiveDem`, `isEffectiveGps`, `isEffectiveSpeed`).
3. **Phone Carriage & Activity Regime (`PhoneCarriageMode` & `SportContextHint`)**:
   - `PhoneCarriageMode`: `UNKNOWN` (`-1`), `STATIONARY` (`0`), `WALKING_TRANSITION` (`1`), `BIKE_HANDLEBAR` (`2`), `BIKE_JERSEY_BACK` (`3`), `BIKE_FRONT_POCKET` (`4`), `RUN_WAIST_HIP` (`5`), `RUN_BICEP_ARM` (`6`), `RUN_HANDHELD` (`7`), each carrying a centralized `CarriageFilterProfile`.
   - `SportContextHint`: `UNKNOWN`, `CYCLING`, `RUNNING`, `OTHER` (`fromBSportType()`).

---

## 2. Dynamic State Machine (`stateDiagram-v2`)

### 2.1 Live Altitude EKF & Reference Anchor Lifecycle
```mermaid
stateDiagram-v2
    [*] --> UNINITIALIZED: reset() [isInitialized=false]
    UNINITIALIZED --> TWO_STATE_ACTIVE: updateBarometer() [!is3StateMode]
    UNINITIALIZED --> THREE_STATE_UNANCHORED: updateBarometer() [is3StateMode && !hasReferenceAnchor]
    THREE_STATE_UNANCHORED --> THREE_STATE_ANCHORED: updateReferenceAltitude(DEM or GPS) [hasReferenceAnchor=true]
    TWO_STATE_ACTIVE --> THREE_STATE_UNANCHORED: setMode(true)
    THREE_STATE_ANCHORED --> TWO_STATE_ACTIVE: setMode(false)
    THREE_STATE_UNANCHORED --> THREE_STATE_ANCHORED: reanchorOnResume(lastAltitudeM) [REQ-STB-025.3]
    THREE_STATE_ANCHORED --> STANDSTILL_CLAMPED: speedMps < standstillSpeedThresholdMps [standstillDurationSec >= STANDSTILL_SLOPE_GRACE_SEC]
    STANDSTILL_CLAMPED --> THREE_STATE_ANCHORED: speedMps >= standstillSpeedThresholdMps
```

### 2.2 Phone Carriage Classification & Hysteresis Lifecycle
```mermaid
stateDiagram-v2
    [*] --> UNKNOWN: reset() [committedMode=UNKNOWN]
    UNKNOWN --> STATIONARY: speed <= 0.15 m/s and quiet IMU
    UNKNOWN --> BIKE_HANDLEBAR: rigid handlebar gravity/gyro signature [mountHysteresisMs=4000ms]
    UNKNOWN --> BIKE_JERSEY_BACK: cycling priors + low-impact torso IMU
    UNKNOWN --> BIKE_FRONT_POCKET: cycling pedal crank cadence + pocket oscillation
    UNKNOWN --> WALKING_TRANSITION: footstrike step detector 0.35..2.50 m/s
    WALKING_TRANSITION --> RUN_WAIST_HIP: running cadence + low glance/handling variance
    WALKING_TRANSITION --> RUN_BICEP_ARM: arm-swing periodicity + running speed
    WALKING_TRANSITION --> RUN_HANDHELD: high gyro/orientation glance bursts
    BIKE_HANDLEBAR --> WALKING_TRANSITION: dismountHysteresisMs=2000ms + footstrikes
    RUN_WAIST_HIP --> STATIONARY: standstill dwell
```

---

## 3. Events, Guards & Transitions

| Trigger / Event | Pre-State & Guard | Transition / Side Effect | Target State |
| :--- | :--- | :--- | :--- |
| `SpeedAndLocationDevice_ATTFused.onSensorChanged` | `!mIsShuttingDown`, `SensorEvent` (`ACCELEROMETER`, `GYROSCOPE`, `GAME_ROTATION_VECTOR`, `PRESSURE`, `STEP_DETECTOR`) | Normalize timestamp via `AttFusedTimestampNormalizer.resolveSensorEventTimestampMs()`; project world yaw via `QuaternionGyroProjector`; feed `PhoneCarriageClassifier` (`ingestAccelerometer`, `ingestGyro`, `ingestRotationVector`, `ingestStepEvent`, `ingestBarometerAltitude`); update `SmartphoneImuCadenceEstimator`; advance `UnicycleOdometryEkf.predict()` | Live 5-State EKF updated |
| `SpeedAndLocationDevice_ATTFused.onLocationChanged` | `!mIsShuttingDown`, valid non-NaN fix | Normalize timestamp via `AttFusedTimestampNormalizer.resolveLocationTimestampMs()`; update `PhoneCarriageClassifier.ingestGnssSpeed()`; run `UnicycleOdometryEkf.updateGnssPosition()` (`<= 20.0 m`), `updateDopplerHeading()` (`> 3.0 m/s`), `updateSpeed()`, and `WheelCircumferenceCalibrator`; publish fused `LATITUDE`, `LONGITUDE`, `SPEED_mps`, `BEARING`, `ACCURACY` | `UnicycleOdometryEkf` updated |
| `AltitudeAndSlopeDevice_ATTFused.handlePressureMeasurement` | `isEffectiveBarometer && rawAlt.isFinite()` | Seed `mFirstBaroTimestampMs` / `mStartupGraceStartTimestampMs` strictly while `isActivelyRecording()`; buffer into `BarometricBucketDispersion` (`BARO_AGGREGATION_WINDOW_MS = 950L`, resetting across pause gaps `> MULTI_SECOND_WINDOW_MS`); flush through `BarometricAltitudeFilter.filterSlewOnly()`; invoke `KinematicAltitudeSlopeEkf.updateBarometer()` with `CarriageFilterProfile.rBaroM2` + dispersion variance; when unanchored 3-State, invoke causal `checkReferenceAltitudeFromSensors(timestampMs, maxRefTimestampMs = timestampMs)` before `publishAltitudeAndMetrics()` (`REQ-FIL-063`) | `THREE_STATE_*` / `TWO_STATE_ACTIVE` |
| `AltitudeAndSlopeDevice_ATTFused.calculateMetrics` (1-Hz) | `!TrainingApplication.isPaused() && !isAutoPaused()` | Refresh `AttFusedAltitudePreferences`; flush pending `mBaroBucket`; sync adaptive `PhoneCarriageMode` parameters; check DEM (`ALTITUDE_FROM_POSITION`, `DEFAULT_VAR_DEM = 25.0`, `DEM_STALENESS_THRESHOLD_MS = 15_000L`) before GPS (`DEFAULT_VAR_GPS = 64.0`, deferred via `shouldDeferGpsForStartupDemGrace()` during `!isActivelyRecording()` or `5 s` startup DEM grace); run `ekf.predict(dtSec, speed)`; publish `ALTITUDE` (gated via `shouldDeferUnanchoredPublication()` while unanchored 3-State and `!isActivelyRecording()` or `< STARTUP_REFERENCE_GRACE_MS = 5_000L`), `ASCENT`/`DESCENT` (`2.0 m` hysteresis), `SLOPE` (`STANDSTILL_SLOPE_CLEAR_DELAY_MS = 10_000L`), `VERTICAL_SPEED` | 1-Hz telemetry emitted |
| `AltitudeAndSlopeDevice_ATTFused.onAccumulatorsReset` | `BANALService.RESET_ACCUMULATORS_INTENT` | Call `super.onAccumulatorsReset()` and `resetAscentDescentAnchor()`; when unanchored 3-State (`ekf.is3StateMode && !ekf.hasReferenceAnchor`), reset `mFirstBaroTimestampMs` / `mStartupGraceStartTimestampMs` to `-1L` and clear non-null unanchored `mAltitudeSensor` (`null`) while preserving any valid reference anchor (`REQ-FIL-063.1`) | Session boundary clean |
| `reanchorOnResume(lastAltitudeM)` | Crash/service resume with valid `-500 < alt < 9000` | Reset `mBaroBucket`; call `KinematicAltitudeSlopeEkf.reanchorOnResume(lastAltitudeM)` absorbing ISA pressure offset into `baroBias`; reset `mAscentDescentAnchorAltitude` without phantom climb | `THREE_STATE_ANCHORED` |
| Post-workout ERTS (`ExtendedRtsOdometrySmoother` / `ExtendedRtsAltitudeSlopeSmoother`) | Workout finished & ERTS enabled (`ErtsPostWorkoutRecomputer`) | Replay 1-Hz `RawOdometrySample` / `RawAltitudeSample` forward through `UnicycleOdometryEkf` / `KinematicAltitudeSlopeEkf` and execute backward RTS Rauch-Tung-Striebel pass (`SmoothedOdometryPoint`, `SmoothedAltitudeSlopePoint`); across same-location pauses (`pauseDisplacementMeters <= 100 m` via `GeoUtils.haversineDistanceMeters` & `|Δref| <= 10 m` within `10 s`), preserve pre-pause altitude prior (`SAME_LOCATION_PAUSE_ALT_VAR = 0.25`), activate `180 s`-windowed DEM-cliff-gated & reset-safe bias equilibration (`computePostPauseBaroBiasDriftM` > `2.0 m`) symmetrically in standstill/moving passes, and carry hysteresis anchor (`REQ-FIL-060`) | Smoothed track & profile |

---

## 4. Interfaces, Threading, Resource Constraints & Error Handling

### 4.1 Interfaces (`IF-SWE-04`, `IF-SWE-05`)
| Interface | Direction | Contract / Symbols |
| :--- | :--- | :--- |
| `IF-SWE-04` | Android Sensor HAL / LocationManager -> `ATTFused` Devices | `SensorEventListener.onSensorChanged` (`50 Hz` accel/gyro/rotvec, barometer, step detector) & `LocationListener.onLocationChanged` (`1 Hz` GNSS) ingested into `SpeedAndLocationDevice_ATTFused` and `AltitudeAndSlopeDevice_ATTFused` |
| `IF-SWE-04` | `ATTFused` Devices -> `MySensorManager` | Publishes `LATITUDE`, `LONGITUDE`, `SPEED_mps`, `BEARING`, `ACCURACY`, `WORLD_YAW_RATE_radps`, `ACTIVITY_AND_CARRIAGE_MODE`, `CADENCE`, `STRIDES` (`SpeedAndLocationDevice_ATTFused`) and `ALTITUDE`, `SLOPE`, `VERTICAL_SPEED`, `ASCENT`, `DESCENT` (`AltitudeAndSlopeDevice_ATTFused`) |
| `IF-SWE-05` | Post-Workout Recompute -> Pure-JVM ERTS | `ErtsPostWorkoutRecomputer` invokes `ExtendedRtsOdometrySmoother` and `ExtendedRtsAltitudeSlopeSmoother` (`Pure JVM`) off main thread |

### 4.2 Threading & Synchronization
* **Strict 3-Level Lock Hierarchy (`REQ-FIL-064.2`)**: `AttFusedDevice` enforces global lock acquisition order **`AttFusedDevice (this)` -> `AttFusedHorizontalController` (`yawRateLock` / `cadenceLock` / `ekf`) -> `AttFusedVerticalController`**. `AttFusedVerticalController` protects all EKF/barometer state via `@Synchronized` on `handlePressureMeasurement`, `handleReferenceAltitude`, `bufferDirectDemReference`, `bufferDirectGpsReference`, `calculateMetrics`, `reanchorOnResume`, `onAccumulatorsReset`, and `shutDown()`/`reset()`, NEVER invokes `@Synchronized` host/`MyDevice` callbacks while holding its monitor (returning `EffectiveState` flags applied outside its lock), and reads horizontal `currentCarriageMode`/`currentFusedSpeedMps` via lock-free `@Volatile` snapshots. `AttFusedDemResolver` executes `ElevationCacheDatabaseManager` / `ElevationService` strictly on a single-thread background executor (`0` SQLite/network on 50-Hz IMU/main threads), gates callbacks on `@Volatile isShutDown`, and stops non-blockingly without `awaitTermination()` under lock.
* **Lock-Free Hot-Path Reads**: `AttFusedHorizontalController` / `AttFusedCadenceController` read `BANALService.getAuthoritativeActiveBSportType()` / `getEffectiveActiveBSportType()` via volatile caches (`0` SQLite queries on 50-Hz IMU callbacks); `KinematicAltitudeSlopeEkf` exposes `@Volatile` telemetry snapshots (`altitude`, `slope`, `baroBias`, `isInitialized`).
* **Pure-JVM Replay**: `UnicycleOdometryEkf`, `PhoneCarriageClassifier`, `ExtendedRtsOdometrySmoother`, and `ExtendedRtsAltitudeSlopeSmoother` have zero Android framework dependencies in core math and run deterministically in `:app:replayRawTelemetry` and JVM unit tests.

### 4.3 Error Handling & Fault Recovery
* **Non-Finite & Outlier Guards**: Non-finite baro/speed/GNSS inputs are rejected before state mutation; Huber innovation weighting (`HUBER_THRESHOLD_GAMMA = 2.5`, `GNSS_HUBER_GAMMA = 3.0`, `DEFAULT_HUBER_K = 3.0`) prevents single-fix GNSS multipath spikes or pocket-pressure bumps from corrupting state.
* **DEM Step & Chatter Gating**: `KinematicAltitudeSlopeEkf` applies `DEM_STEP_GATE_THRESHOLD_M = 3.0`, `DEM_ABRUPT_STEP_THRESHOLD_M = 8.0`, and `DEM_CHATTER_SCORE_THRESHOLD = 1.3` (bounded by `MAX_DEM_CHATTER_VAR = 2_500.0`) so noisy DEM grid jumps are down-weighted while genuine pressure drift is corrected.
* **Sensor Degradation**: `PhoneCarriageClassifier` degrades deterministically when `TYPE_STEP_DETECTOR`, `TYPE_GAME_ROTATION_VECTOR`, `TYPE_GYROSCOPE`, or `TYPE_PRESSURE` are unavailable; `SpeedAndLocationDevice_ATTFused` guards 50-Hz gyroscope propagation with `dtSec in 0.0001..0.5`, `UnicycleOdometryEkf` rejects non-positive `dtSec <= 0.0` and decouples post-pause fixes (`POST_PAUSE_DECOUPLE_FIXES = 3`), and `KinematicAltitudeSlopeEkf` / `AltitudeAndSlopeDevice_ATTFused` clamp barometric prediction gaps via `MAX_DT_SEC = 5.0`.

### 4.4 Resource Constraints
* **EKF Snapshot & Heap Ceiling (`REQ-STB-023.1`)**: Live `SpeedAndLocationDevice_ATTFused` instantiates `UnicycleOdometryEkf(recordSnapshots = false)` (`0` retained live snapshots); offline `UnicycleOdometryEkf` caps snapshot ring size at `MAX_SNAPSHOTS = 4096` (`ArrayDeque` drop-oldest).
* **CPU & Latency Ceilings**: 50-Hz IMU updates use closed-form $5 \times 5$ and $3 \times 3$ scalar/Joseph algebra with zero external matrix allocations; `ExtendedRtsOdometrySmoother` executes 14,400 samples (4-hour workout) in `< 50 ms`; `BarometricBucketDispersion` aggregates sub-second barometer bursts into `950 ms` (`BARO_AGGREGATION_WINDOW_MS`) buckets.
* **Unit LoC Ceilings**: `AttFusedDevice.kt` (`480 / 1,500` LoC), `AttFusedHorizontalController.kt` (`757 / 1,500` LoC), `AttFusedCarriageCoordinator.kt` (`318 / 1,500` LoC), `AttFusedCadenceController.kt` (`267 / 1,500` LoC), `AttFusedVerticalController.kt` (`487 / 1,500` LoC), `AttFusedDemResolver.kt` (`177 / 1,500` LoC), `AttFusedDeviceHardwareHelper.kt` (`494 / 1,500` LoC), `SpeedAndLocationDevice_ATTFused.kt` (`402 / 1,500` LoC), `AltitudeAndSlopeDevice_ATTFused.kt` (`253 / 1,500` LoC), `PhoneCarriageClassifier.kt` (`1,498 / 1,500` LoC), `UnicycleOdometryEkf.kt` (`888 / 1,500` LoC), `KinematicAltitudeSlopeEkf.kt` (`812 / 1,500` LoC), `ExtendedRtsOdometrySmoother.kt` (`1,042 / 1,500` LoC), `ExtendedRtsAltitudeSlopeSmoother.kt` (`<= 980 / 1,500` LoC), `VehicleDrivingDetector.kt` (`<= 520 / 1,500` LoC), `VehicleDrivingBridge.kt` (`<= 260 / 1,500` LoC) (`ArchitectureConformanceContractTest`).

---

## 5. Verification & Unit Test Traceability

| Test Class (`app/src/test/...`) | Verified Behavior & Invariants |
| :--- | :--- |
| `UnicycleOdometryEkfTest` | 5-State unicycle kinematics, Huber speed/GNSS gating, ZUPT, post-pause velocity decoupling, `MAX_SNAPSHOTS = 4096` ring bound (`TST-FIL-007`, `TST-FIL-041`, `TST-STB-023`) |
| `KinematicAltitudeSlopeEkfTest` | Coupled $dh = g \cdot ds$ 2-State/3-State transitions, standstill slope clamping, `reanchorOnResume()`, DEM step/chatter gating (`TST-FIL-016`, `TST-FIL-037`, `TST-FIL-054`, `TST-STB-025`) |
| `PhoneCarriageClassifierTest`, `PhoneCarriageModeFormatterTest` | All 9 `PhoneCarriageMode` states, `SportContextHint` priors, hysteresis (`mountHysteresisMs`, `dismountHysteresisMs`, `6 s` `BIKE_JERSEY_BACK -> BIKE_FRONT_POCKET` bump dwell, `15 s` per-leg `POST_MOUNT_REFINEMENT_WINDOW_MS` via `cyclingRegimeSinceMs`), cycling road-vibration accel-ACF guard incl. post-pause `WALKING_TRANSITION` remounts (`isAccelOnlyFootstrikeBlocked`), 3D `rawGyroRms` & raised `swingSdDeg` floor `BIKE_JERSEY_BACK` vs `BIKE_FRONT_POCKET` separation with flat-handlebar guard & gyro-free fallback, aligned `BIKE_JERSEY_BACK.profile` (`7` / `0.85` / `1.5` / `1.5`), glance/handling suppression, graceful sensor absence (`TST-FIL-028`, `TST-FIL-057`, `TST-FIL-061`, `TST-FIL-062`, `TST-FIL-068`) |
| `SpeedAndLocationDevice_ATTFusedTest`, `SpeedAndLocationDevice_ATTFusedBANALServiceIntegrationTest` | 50-Hz IMU lifecycle, `AttFusedTimestampNormalizer`, dynamic `CADENCE`/`STRIDES` registration, carriage-gated cadence/strides, kinematic sport inference (`TST-FIL-029`, `TST-FIL-030`, `TST-FIL-042`) |
| `AltitudeAndSlopeDevice_ATTFusedTest` | Barometer bucket dispersion (`950 ms`), `STARTUP_REFERENCE_GRACE_MS = 5_000L`, startup DEM-over-GPS deferral, `isActivelyRecording()`-gated pre-start/auto-pause raw ISA suppression, causal pre-publish reference anchoring in `ingestFilteredBaroAltitude()`, `onAccumulatorsReset()` hygiene, `2.0 m` ascent/descent hysteresis, `STANDSTILL_SLOPE_CLEAR_DELAY_MS` (`TST-FIL-016`, `TST-FIL-040`, `TST-FIL-058`, `TST-FIL-063`) |
| `ExtendedRtsOdometrySmootherTest`, `ExtendedRtsAltitudeSlopeSmootherTest`, `ErtsPostWorkoutRecomputerTest`, `AttFusedTimestampNormalizerTest` | Post-workout forward/backward RTS smoothing, stationary covariance freeze, monotonic `elapsedRealtime` timestamp anchoring, same-location pause continuity & `180 s` post-pause bias equilibration (`TST-FIL-017`, `TST-FIL-032`, `TST-FIL-042`, `TST-FIL-045`, `TST-FIL-048`, `TST-FIL-060`) |
| `AttFusedDeviceTest`, `AttFusedDemResolverTest`, `AttFusedMasterTogglesTest` | Unified 3D `AttFusedDevice` composition, strictly single `TYPE_PRESSURE` listener dispatching unified monotonic barometer samples to both axes, pairing-free direct barometer & `ElevationCacheDatabaseManager`/`ElevationService` DEM anchoring (`REQ-SEN-025.7` seed upgrade, corrupt-zero/Null-Island guards, `@Volatile isShutDown` callback gating), `ATT-9854` causal pre-start/grace preservation, `managesOwnAltitudeSensor()` preventing raw GPS overwrite, `LocationUnavailable()` vertical preservation, independent horizontal/vertical master toggles, and zero-leak no-GPS `shutDown()` (`TST-FIL-064`) |
| `DevicesDatabaseManagerMigrationV17Test`, `DeviceManagerAttFusedLifecycleTest` | Canonical `DeviceType.ATT_FUSED`, 6-site legacy alias deserialization, `MySensorManager` priority cutover + `.canonical()` shim parity, `Devices.db` v16 -> v17 atomic row merge & partial-pairing master-toggle preservation, schema-guarded cross-DB ID remap (`FlexibleGenericView.db`/`TrackingViews.db` `LayoutRowsTable.SourceDeviceId`, `ActiveDevices.db`, `Equipment.db`), `.attbackup` v16 restore upgrade, single permission-free `DeviceManager.mAttFusedDevice` lifecycle, and `BANALService.reanchorBarometricAltitudeOnResume()` cutover (`TST-FIL-065`) |
| `VehicleDrivingDetectorTest`, `VehicleDrivingBridgeAndServiceTest`, `OfflineTelemetryReplayHarnessTest` | Pure-JVM 1-Hz motorized vehicle driving detection, `establishedPreDriveSport` coasting-flip latch, datum-safe `dh/ds` grade ring (`|dh/dt| <= 15 m/s`), alpine cycling descent/skiing/e-bike/GPS-spike immunity, pre-EKF GNSS forwarding, and offline replay parity (`TST-FIL-059`) |

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-11-17 | Lane 2 Author (`ATT-9523`, `--as agent1`) | `ATT-9523` | Initial SWE.3 living detailed design specification for Sensor Fusion, `PhoneCarriageClassifier`, live EKF (`UnicycleOdometryEkf`, `KinematicAltitudeSlopeEkf`), and post-workout ERTS smoothers (`ExtendedRtsOdometrySmoother`, `ExtendedRtsAltitudeSlopeSmoother`) (Finding C-09 AC 2). |
| `1.0.1` | 2026-11-28 | Lane 3 Author (`ATT-9834`, `--as agent1`) | `ATT-9834` | Added `VehicleDrivingDetector` & `VehicleDrivingBridge` collaborators, pre-EKF GNSS forwarding in `SpeedAndLocationDevice_ATTFused` (`1,498 / 1,500` LoC), read-only IMU RMS accessors in `KinematicSportTypeDiscriminator`, and `TST-FIL-059` traceability (`REQ-FIL-059`, `REQ-PRO-114`). |
| `1.0.2` | 2026-11-29 | Lane 3 Author (`ATT-9857`, `--as agent1`) | `ATT-9857` | Documented same-location pause altitude continuity, `180 s` DEM-cliff-gated & reset-safe post-pause bias equilibration, symmetric standstill/moving equilibration, hysteresis anchor carryover, DRY `GeoUtils` pause displacement wiring (`ErtsPostWorkoutRecomputer`), updated `ExtendedRtsAltitudeSlopeSmoother.kt` LoC ceiling (`<= 980 / 1,500`), and `REQ-FIL-060` / `TST-FIL-060` traceability (`REQ-PRO-114`). |
| `1.0.3` | 2026-11-29 | Lane 3 Author (`ATT-9856`, `--as agent1`) | `ATT-9856` | Documented kinematics-anchored `BIKE_JERSEY_BACK` vs `BIKE_FRONT_POCKET` scoring under clothing baro noise, per-leg `15 s` `POST_MOUNT_REFINEMENT_WINDOW_MS` (`cyclingRegimeSinceMs`) + `6 s` `JB -> FP` bump dwell in `PhoneCarriageClassifier.kt` (`1,494 / 1,500` LoC), aligned `BIKE_JERSEY_BACK.profile` baro parameters (`7` / `0.85` / `1.5` / `1.5`), and `REQ-FIL-061` / `TST-FIL-061` traceability (`REQ-PRO-114`). |
| `1.0.4` | 2026-11-29 | Lane 3 Author (`ATT-9855`, `--as agent1`) | `ATT-9855` | Extended `PhoneCarriageClassifier.isAccelOnlyFootstrikeBlocked()` cycling accel-ACF guard to cover post-pause `WALKING_TRANSITION` remounts (`PhoneCarriageClassifier.kt` `1,493 / 1,500` LoC) while preserving hardware-step, `RUNNING`/`UNKNOWN`, and permission-denied Triathlon T2 transitions, and added `REQ-FIL-057`/`REQ-FIL-062` & `TST-FIL-057`/`TST-FIL-062` traceability (`REQ-PRO-114`). |
| `1.0.5` | 2026-11-29 | Lane 3 Author (`ATT-9854`, `--as agent1`) | `ATT-9854` | Documented `isActivelyRecording()`-gated startup grace clocks (`shouldDeferUnanchoredPublication()`, `shouldDeferGpsForStartupDemGrace()`), causal pre-publish `checkReferenceAltitudeFromSensors()` in `ingestFilteredBaroAltitude()`, `@Synchronized onAccumulatorsReset()` hygiene, updated `AltitudeAndSlopeDevice_ATTFused.kt` LoC (`616 / 1,500`), and added `REQ-FIL-058`/`REQ-FIL-063` & `TST-FIL-058`/`TST-FIL-063` traceability (`REQ-PRO-114`). |
| `1.0.6` | 2026-11-29 | Lane 2 Author (`ATT-9859`, `--as agent1`) | `ATT-9859` | Decomposed horizontal (`AttFusedHorizontalController` 757 LoC, `AttFusedCarriageCoordinator` 318 LoC, `AttFusedCadenceController` 267 LoC) and vertical (`AttFusedVerticalController` 487 LoC, `AttFusedDemResolver` 177 LoC) engines behind unified 3D `AttFusedDevice` (`480 LoC`) + `AttFusedDeviceHardwareHelper` (`494 LoC`) with strictly single `TYPE_PRESSURE` listener, pairing-free direct barometer/DEM access, independent position/altitude master toggles, 3-level lock hierarchy (`this -> horizontal -> vertical`), delegated legacy shims (`SpeedAndLocationDevice_ATTFused` 402 LoC, `AltitudeAndSlopeDevice_ATTFused` 253 LoC), and `REQ-FIL-064`/`TST-FIL-064` traceability (`REQ-PRO-114`). |
| `1.0.7` | 2026-11-29 | Lane 2 Author (`ATT-9860`, `--as agent1`) | `ATT-9860` | Cut over `AttFusedDevice` default to canonical `DeviceType.ATT_FUSED`, replaced dual `DeviceManager` ATT-Fused fields with single permission-free `mAttFusedDevice`, updated `MySensorManager` priority arrays + `.canonical()` shim normalization, routed `BANALService.reanchorBarometricAltitudeOnResume()` to `getAttFusedDevice()`, added `Devices.db` v16 -> v17 migration (`DevicesDatabaseMigrationV17Helper.kt`) with schema-guarded cross-DB ID remap & `.attbackup` compatibility, and added `REQ-FIL-065`/`TST-FIL-065` traceability (`REQ-PRO-114`). |
| `1.0.8` | 2026-12-02 | Lane 3 Author (`ATT-9990`, `--as agent1`) | `ATT-9990` | Wired existing zero-allocation 3D `rawGyroRms` and a raised `swingSdDeg` floor (with zero-inflation ceiling & `< 18°` flat-handlebar corner guard plus graceful gyro-free fallback) into `PhoneCarriageClassifier.scoreBikeJerseyBack()` and `scoreBikeFrontPocket()` (`PhoneCarriageClassifier.kt` `1,498 / 1,500` LoC), adding `REQ-FIL-068`/`TST-FIL-068` traceability (`REQ-PRO-114`). |
