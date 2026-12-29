# Stage 3 Implementation Plan: `ATT-9834`

**Ticket**: `ATT-9834` (`5 SP`, `tier-a`) | **Requirements**: `REQ-FIL-059` | **Tests**: `TST-FIL-059` | **Base**: `sprint/2026-11-28_03_Nacht` (`c26b51d1`) | **Rev**: 2 (Gate 3 `ATT-9885` Revisions)

## 1. SWE.2 Architectural Decomposition & LoC Budgets (`Rule 8.8`, `REQ-PRO-114`, `REQ-PRO-129.2`)
- **Pure-JVM Engine**: New `VehicleDrivingDetector.kt` in `com.atrainingtracker.banalservice.odometry` (zero Android/UI/Play-Services/SQLite coupling) paired with `VehicleDrivingBridge.kt` (package-scoped intent codec, MSL-preferring location forwarders, and non-blocking O(1) 1-Hz clock-tick bridge).
- **Universal Default-User Wiring (`Rule 8.7`, Finding 1)**: **`BANALService`** owns `mVehicleDrivingDetector`, drives it via `cDeviceManager.addClockTickListener(...)` (`DeviceManager.java:677`, `+0` LoC to `DeviceManager.java`), loads priors via `SportSpeedPriorsLoader.loadAsync()`, ingests raw GNSS from BOTH `SpeedAndLocationDevice.onNewLocation()` (`GPS`/`GoogleFused`, `!recordsRawLocationDirectly()`) and `SpeedAndLocationDevice_ATTFused.onLocationChanged()` pre-EKF (before `updateCarriageClassification()`), and optionally reads carriage/footstrike/IMU cues via `DeviceManager.getSpeedAndLocationDevice_ATTFused()` (`DeviceManager.java:1121`) with graceful degradation when unpaired.
- **File Scope & Target LoC Budgets** (machine-checked by `tools/auto_gate.py` `loc_budgets` & `ArchitectureConformanceContractTest`):

| Target Production File | Role / Key Symbols | Target LoC Budget |
| :--- | :--- | :--- |
| `VehicleDrivingDetector.kt` (`odometry/`) | New pure-JVM 1-Hz state machine, `AltitudeSource`, `VehicleDrivingTriggerReason`, `VehicleDrivingEvent`, `VehicleDrivingTelemetry`, `establishedPreDriveSport` latch, datum-safe `dh/ds` grade ring (`|dh/dt| <= 15 m/s`), `5 s` GNSS staleness, `60 s` post-stop recency, pre-drive anchor | `<= 520` |
| `VehicleDrivingBridge.kt` (`odometry/`) | New Intent codec (`toIntent`/`fromIntent`, mandatory `setPackage`, `EXTRA_VD_*`), `forwardLocationSample()` / `forwardAttFusedGnssSample()` (MSL via `LocationCompat.getMslAltitudeMeters` + `AltitudeSource`), & non-blocking `evaluateOnClockTick()` pulling optional `ATTFused` cues | `<= 260` |
| `KinematicSportTypeDiscriminator.kt` (`odometry/`) | Add read-only `@Synchronized latestGyroRmsRadPerSec(nowMs)` & `latestImpactRmsMps2(nowMs)` (`611 -> ~626`) | `<= 660` |
| `SpeedAndLocationDevice.java` (`devices/`) | 1–2 line call `VehicleDrivingBridge.forwardLocationSample(mContext, location)` inside `if (!recordsRawLocationDirectly())` in `onNewLocation()` (`867 -> ~870`) | `<= 890` |
| `SpeedAndLocationDevice_ATTFused.kt` (`devices/`) | 1–2 line pre-EKF forwarder `VehicleDrivingBridge.forwardAttFusedGnssSample(...)` in `onLocationChanged()` BEFORE `updateCarriageClassification()` (`1,495 -> <= 1,498`) | `<= 1,500` |
| `BANALService.java` (`banalservice/`) | Own `mVehicleDrivingDetector`, register/unregister `mVehicleDrivingClockTickListener` via `cDeviceManager.addClockTickListener`/`removeClockTickListener`, async `SportSpeedPriorsLoader.loadAsync`, `VEHICLE_DRIVING_DETECTED_INTENT`, `onConfirmedVehicleDriving()`, synchronized `dismissVehicleDrivingAlertForCurrentWorkout()` + `BANALServiceComm` + reset in `clearInferredSportTelemetry()` (`1,135 -> ~1,195`) | `<= 1,240` |

- **Explicitly Untouched Monoliths & Schemas**: `PhoneCarriageClassifier.kt` (`1,496`), `DeviceManager.java` (`1,695`), `TrackerService.java`, `SportSpeedPriorsLoader.kt`, `PhoneCarriageMode.kt`, `WorkoutSamples.db`, `strings*.xml` (`0` edits).

## 2. Atomic Implementation Steps (Execute Strictly After Gate 3 `PASS`)
1. **Step 1 — Verify Gate 3 Sign-Off (`Rule 4.1`)**: Run `python3 /home/rainer/AndroidStudioProjects/aTrainingTracker/tools/jira_util.py check-gate ATT-9885` and confirm `exit 0` (`GATE_PASSED`) before modifying `app/src/`.
2. **Step 2 — Expose Read-Only IMU Quietness in `KinematicSportTypeDiscriminator.kt`**:
   - Add `@Synchronized fun latestGyroRmsRadPerSec(nowMs: Long): Double?` (`gyroRingSize >= 5`, fresh `<= IMU_STALE_MS`) and `@Synchronized fun latestImpactRmsMps2(nowMs: Long): Double?` (`impactRing.size >= 25`, fresh). Zero changes to sport-classification logic.
3. **Step 3 — Implement Pure-JVM `VehicleDrivingDetector.kt` (`REQ-FIL-059.1`–`.3`)**:
   - Models: `AltitudeSource` (`NONE`, `FUSED_OR_BARO_MSL`, `GNSS_MSL`, `GNSS_WGS84`), `VehicleDrivingTriggerReason`, `VehicleDrivingEvent`, `VehicleDrivingTelemetry`.
   - Key physics & safety invariants:
     - `MAX_GNSS_STALENESS_MS = 5_000L`, `MAX_TRUSTED_GNSS_ACCURACY_M = 25.0`, `MAX_PLAUSIBLE_VEHICLE_SPEED_MPS = 70.0`, `MAX_PLAUSIBLE_VERTICAL_SPEED_MPS = 15.0`, `POST_STOP_ACCEL_RECENCY_MS = 60_000L`, `DEFAULT_CONFIRMATION_WINDOW_MS = 18_000L`, `CORROBORATED_CONFIRMATION_WINDOW_MS = 15_000L`.
     - `establishedPreDriveSport` latch on corroborated non-motorized sport so passive kinematic `BIKE` coasting (`!hasActiveBikeHardware && !isUserSportLocked`) cannot overwrite `BSportType.RUN` mid-dwell.
     - Datum-tagged sliding `dh/ds` ring (`<= 30` ticks, `>= 60 m` span): clears immediately on `AltitudeSource` change or pause/resume; drops `|dh/dt| > 15.0 m/s` or `deltaDist/dt > 70.0 m/s` spikes; `fusedSlopePercent` fallback only when ring lacks span.
     - Pause freezes `lastCandidateTickMs = timestampMs`, clamps `dt <= 5_000L`, clears grade ring, preserves `preDriveExitAnchor`; `!isTracking` calls full `reset()`; `dismissForCurrentSession()` latches suppression until `reset()`.
4. **Step 4 — Implement `VehicleDrivingBridge.kt` & Wire `BANALService.java` + Location Devices (`REQ-FIL-059.4`)**:
   - `VehicleDrivingBridge`: `toIntent(event, packageName)` (always sets `setPackage(packageName)` when non-blank; rejects blank/null in `BANALService`), `fromIntent(intent)`, `forwardLocationSample(context, location)` & `forwardAttFusedGnssSample(context, location, speedMps, accM, monoMs)` (preferring `LocationCompat.getMslAltitudeMeters` -> `GNSS_MSL` else `GNSS_WGS84`, safe on plain JVM), and non-blocking `evaluateOnClockTick(service, snapshot)` reading `TrainingApplication.isTracking()/isPaused()/isAutoPaused()`, `MultisportTransitionBridge.inspectHardwareSignals()`, `SensorType.DISTANCE_m`/`ALTITUDE`/`SLOPE`, optional `DeviceManager.getSpeedAndLocationDevice_ATTFused()` cues, and `BANALService.isVehicleDrivingAlertDismissed()`.
   - `BANALService.java`: Instantiate `mVehicleDrivingDetector`, register `mVehicleDrivingClockTickListener` in `onCreate()` (remove in `onDestroy()`), call `SportSpeedPriorsLoader.loadAsync(this)` on `onCreate()` & `clearInferredSportTelemetry()`, wire `VEHICLE_DRIVING_DETECTED_INTENT` + `onConfirmedVehicleDriving()` (`setPackage(getPackageName())`), synchronize `dismissVehicleDrivingAlertForCurrentWorkout()` with `mVehicleDrivingDetector.dismissForCurrentSession()`, and reset both in `clearInferredSportTelemetry()` & `onDestroy()`.
   - Forward raw GNSS in `SpeedAndLocationDevice.onNewLocation()` (`!recordsRawLocationDirectly()`) and `SpeedAndLocationDevice_ATTFused.onLocationChanged()` pre-EKF BEFORE `updateCarriageClassification()` (`<= 1,498/1,500` LoC).
5. **Step 5 — Wire `OfflineTelemetryReplayHarness.kt` & Author `TST-FIL-059.1`–`.5` + SWE.2/SWE.3 Sync (`Rule 8.8`, `REQ-PRO-114`)**:
   - Wire `VehicleDrivingDetector` at 1 Hz in `OfflineTelemetryReplayHarness.kt` (passing `AltitudeSource.FUSED_OR_BARO_MSL` vs `GNSS_WGS84` + `hasActiveRunFootstrike` + `sportDiscriminator` RMS) and expose `vehicleDrivingDetectedCount` / `vehicleDrivingEvents` on `OfflineReplayScorecard`.
   - Author `VehicleDrivingDetectorTest.kt` (`TST-FIL-059.1`–`.3`), `VehicleDrivingBridgeAndServiceTest.kt` (`TST-FIL-059.4`), and `OfflineTelemetryReplayHarnessTest.kt` (`TST-FIL-059.5`, incl. live `RUN -> BIKE` coasting flip & alpine descent).
   - Synchronize `docs/architecture.md`, `docs/architecture/detailed_design/fusion_ekf.md`, and `docs/architecture/detailed_design/banal_service.md`.

## 3. Invariants, Verification Commands & Rollback
- **Invariants**: Non-blocking O(1) `ClockTickListener`; `SpeedAndLocationDevice_ATTFused.kt <= 1,500` LoC (`<= 1,498`); `0` edits to `PhoneCarriageClassifier.kt`/`DeviceManager.java`/`TrackerService.java`/`PhoneCarriageMode.kt`/`WorkoutSamples.db`/`strings*.xml`; `0` Play Services/`ACTIVITY_RECOGNITION`; `0` new Detekt/compiler warnings.
- **Stage 4/5 Verification Commands** (`--verify-warm`, NEVER `--rerun-tasks`):
  - `python3 tools/parallel_sprint_lock.py --verify-warm --ref feature/ATT-9834 -- ./gradlew -Pkotlin.daemon.jvmargs=-Xmx3072m -Dorg.gradle.jvmargs=-Xmx4096m :app:testDebugUnitTest --rerun --tests "*VehicleDriving*" --tests "*OfflineTelemetryReplayHarnessTest*" --tests "*SpeedAndLocationDevice*" --tests "*KinematicSportTypeDiscriminatorTest*" --tests "*MultisportTransition*" --tests "*BANALService*" --tests "*ArchitectureConformanceContractTest*" --tests "*InterfaceSignatureDriftContractTest*" --tests "*DetailedDesignParityContractTest*"`
  - `python3 tools/auto_gate.py --ticket ATT-9834 --tier tier-a --write-bundle --advance-jira`
- **Rollback**: Single atomic `git revert` on `feature/ATT-9834`; zero DB migration risk.
