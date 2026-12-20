# System Requirements Specification: Live Tracking with Sensors

**Document ID**: `DOC-SYS-TRK`  
**Version**: 2.0.72  
**ASPICE Process Areas**: SYS.2 (System Requirements Analysis, BP1–BP5)  
**Requirement Reference**: `REQ-PRO-054` (`REQ-PRO-054.1`, `REQ-PRO-054.2`), `REQ-PRO-152` (`REQ-PRO-152.2`)  
**Test Reference**: `TST-PRO-054` (`TST-PRO-054.1`–`TST-PRO-054.3`), `TST-PRO-152` (`TST-PRO-152.2`)  
**Stakeholder Baseline**: [`docs/system/stakeholder_requirements.md`](stakeholder_requirements.md) (`DOC-SYS-STK`, `STK-001`–`STK-012`)  
**Author**: Antigravity Autonomous Engineering Pair  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  
**Last-Approved-Baseline**: 2026-KW50 @ 8589c9ef  
**Working-Tip-State**: Reviewed (delta since 8589c9ef)  

---

## 1. Scope & Operational Context

This document establishes the formal, **black-box system requirements** (`SYSREQ-TRK-001` through `SYSREQ-TRK-013`) for endurance sports tracking in **aTrainingTracker**. Statements specify exclusively observable system behavior, external protocol boundaries, and measurable timing/quality criteria; software component realizations are separated cleanly into `* **Traced Software Components**:` and Section 3/4 traceability matrices.

These requirements satisfy ASPICE 4.0 **SYS.2 (System Requirements Analysis)** Base Practices:
* **SYS.2 BP1**: *Specify system requirements* – Define pure black-box functional, non-functional, timing, and external interface requirements.
* **SYS.2 BP2**: *Structure system requirements* – Organize requirements by domain capability, priority, and stakeholder origin.
* **SYS.2 BP3**: *Analyze system requirements* – Document feasibility, technical risk, and interdependencies for every system requirement.
* **SYS.2 BP5**: *Ensure consistency and bilateral traceability* – Trace upward to `STK-*` (`DOC-SYS-STK`) and downward to semantically pruned `REQ-*` software requirements.

> [!NOTE]
> `SystemLiveTrackingRequirementsContractTest.kt` is a **document consistency & black-box purity check**, not a system behavioral verification measure. Behavioral verification is performed via **SYS.4** (`SYS-INT-001`..`SYS-INT-006`) and **SYS.5** (`SYS-VRF-001`..`SYS-VRF-006`, `SYS-VRF-009`) (`ATT-9520` / `REQ-PRO-140.3`).

---

## 2. System Requirements Catalog

### SYSREQ-TRK-001: Multi-Sensor Acquisition & Profile Interoperability
* **Title**: Multi-Sensor Telemetry Acquisition & Standard Profile Interoperability
* **Stakeholder Requirement(s)**: `STK-001`
* **Statement**: The system SHALL discover, pair, connect, and concurrently acquire live telemetry from multiple external Bluetooth Low Energy (BLE) and ANT+ sports sensors with `<= 1.0%` sample loss across active streams. Supported external sensor profiles SHALL include:
  1. *Heart Rate*: Standard BLE GATT Heart Rate Service (`0x180D`, Measurement `0x2A37`, including RR intervals) and ANT+ Heart Rate profile.
  2. *Cycling Speed & Cadence*: BLE Cycling Speed & Cadence Service (`0x1816`, Measurement `0x2A5B`) and ANT+ Bike Speed & Cadence profiles.
  3. *Cycling Power*: BLE Cycling Power Service (`0x1818`, Measurement `0x2A63`, including power balance) and ANT+ Bike Power profile.
  4. *Running Speed & Cadence*: BLE Running Speed & Cadence Service (`0x1814`, Measurement `0x2A53`) and ANT+ Stride profile.
  5. *Peripheral Battery & Device Information*: BLE Battery Service (`0x180F`, Level `0x2A19`) polled periodically (every 5 minutes) and BLE Device Information Service (`0x180A`, sanitized against trailing NUL bytes).
  6. *Rear-Facing Radar*: BLE Garmin Varia Radar service (`6a4e3200-667b-11e3-949a-0800200c9a66`, characteristics `6a4e3203` V1 / `6a4e3204` V2) and ANT+ Bike Radar (`0x28`) reporting approaching vehicle range, velocity, and threat level.
* **Rationale**: Endurance athletes combine heterogeneous multisport sensors (chest strap, power meter, wheel sensor, rearview radar) simultaneously during training and racing.
* **Analysis**:
  - *Feasibility*: High — standard Bluetooth SIG GATT profiles, documented Garmin Varia services, and Android ANT+ Plugin Service IPC are mature on Android 8–17.
  - *Risk*: Medium — 2.4 GHz RF coexistence and vendor-specific GATT quirks (e.g., silent HR drops, malformed DIS strings) can disrupt multi-sensor sessions.
  - *Interdependencies*: Feeds `SYSREQ-TRK-003` (1-Hz sampling), `SYSREQ-TRK-006` (cockpit alerts), `SYSREQ-TRK-007` (radar actuation), and `SYSREQ-TRK-012` (HRV streaming); relies on `SYSREQ-TRK-002` for link resilience.
* **Priority**: High
* **Verification Method**: SYS.4 (`SYS-INT-001`, `SYS-INT-002`, `SystemInterfaceIntegrationAndroidTest.kt`, `INT-SWE-04` `HardwareHalIngestionIntegrationTest.kt`) & SYS.5 (`SYS-VRF-001`)
* **Traced Software Components**: `BANALService.java`, `MyBTLEDevice.java`, `BluetoothConstants.java`, `BTLERadarDevice.java`, `ANTBikeRadarDevice.kt`, `RadarRawTelemetryRecorder.kt`, `RadarRawSidecarRecovery.kt`, `RadarRawTelemetryRow.kt`, `MySensorManager.java`, `DeviceType.java`, `HrmSensorCapabilityHelper.kt`, `BleDisStringSanitizer.kt`, `BleDisReconnectBackfillHelper.kt`

### SYSREQ-TRK-002: Automatic Reconnection & Exponential Backoff Resilience
* **Title**: Automatic Reconnection & Exponential Backoff Resilience
* **Stakeholder Requirement(s)**: `STK-002`, `STK-004`
* **Statement**: When a paired wireless sensor experiences unexpected RF signal loss or link disconnection during an active session, the system SHALL:
  1. Continue active workout recording uninterrupted without stalling the 1-Hz telemetry timeline.
  2. Initiate automatic reconnection with an initial retry delay of `1,000 ms`, doubling exponentially on consecutive failures up to a maximum retry interval of `16,000 ms`.
  3. Enforce an autonomous `3,500 ms` packet-starvation watchdog on safety-critical rearview radar telemetry, transitioning the radar indicator to a disconnected warning state if valid frames cease.
  4. Automatically restore telemetry streaming and cockpit updates within `10 s` once the sensor returns to RF range without requiring manual re-pairing or app restart.
* **Rationale**: Brief RF dropouts from body shadowing, urban interference, or mid-ride stops are routine outdoors; autonomous, energy-bounded recovery prevents silent data gaps and unsafe radar blind spots.
* **Analysis**:
  - *Feasibility*: High — exponential backoff timers and packet-age watchdogs are deterministic and lightweight.
  - *Risk*: High (safety-adjacent for radar) — aggressive reconnect loops drain host battery, whereas an undetected silent radar freeze exposes cyclists to unannounced rear traffic.
  - *Interdependencies*: Protects `SYSREQ-TRK-001` (sensor links), triggers disconnected warnings under `SYSREQ-TRK-006`, and coordinates GATT arbitration with `SYSREQ-DEX-007` (Polar offline sync).
* **Priority**: High
* **Verification Method**: SYS.4 (`SYS-INT-001`, `SystemInterfaceIntegrationAndroidTest.kt`, `INT-SWE-04` `HardwareHalIngestionIntegrationTest.kt`) & SYS.5 (`SYS-VRF-002`)
* **Traced Software Components**: `MyBTLEDevice.java`, `BTLERadarDevice.java`, `BTLEHeartRateDevice.java`, `BleHrmSilentConnectionWatchdog.kt`, `DeviceSearchPeriodicRetryCoordinator.kt`, `FilterManager.kt`, `BANALService.java`, `PolarOfflineGattCoordinator.kt`, `PolarStopCleanupGattHoldCoordinator.kt`, `PolarOfflineArmingPresenceGate.kt`, `PolarOnlineStreamingBridge.kt`, `PolarPmdStreamCoordinator.kt`

### SYSREQ-TRK-003: Deterministic 1-Hz Technical Sampling Loop & Time-Series Recording
* **Title**: Deterministic 1-Hz Technical Sampling Loop & Time-Series Recording
* **Stakeholder Requirement(s)**: `STK-009`, `STK-012`
* **Statement**: During active workout recording, the system SHALL record a discrete time-series sample at a deterministic `1 Hz` (`1,000 ms +/- 50 ms`) cadence with `<= 1.0%` cumulative sample loss:
  1. Snapshot instantaneous readings across all active telemetry channels (speed, cadence, heart rate, power, position, altitude, and derived metrics) with strictly monotonic timestamps.
  2. Compute derived lap, rolling-window, and physiological zone metrics consistently across live display and recorded workout summaries.
  3. Persist all recorded time-series samples durably to local on-device storage without causing observable user-interface stutter or delaying subsequent 1-Hz ticks.
* **Rationale**: Reproducible endurance analytics (power duration curves, normalized power, pacing splits) and lossless open-format exports depend on a uniform 1-Hz discrete time base stored offline.
* **Analysis**:
  - *Feasibility*: High — fixed-rate 1-Hz sampling and asynchronous local persistence are well within mobile CPU/flash I/O budgets.
  - *Risk*: Medium — synchronous disk I/O contention or OS Doze throttling can introduce jitter or dropped samples if unisolated from UI work.
  - *Interdependencies*: Consumes streams from `SYSREQ-TRK-001`, `SYSREQ-TRK-004`, `SYSREQ-TRK-008`, `SYSREQ-TRK-010`, `SYSREQ-TRK-012`; depends on `SYSREQ-TRK-005` for background continuity and feeds `SYSREQ-DEX-001`/`SYSREQ-DEX-005`.
* **Priority**: High
* **Verification Method**: SYS.4 (`SYS-INT-003`, `SYS-INT-006`, `SystemInterfaceIntegrationAndroidTest.kt`, `TrackerServiceIntegrationTest.kt`) & SYS.5 (`SYS-VRF-003`)
* **Traced Software Components**: `TrackerService.java`, `FilterManager.kt`, `WorkoutSamplesDatabaseManager.java`, `WorkoutSummariesDatabaseManager.java`

### SYSREQ-TRK-004: Multi-Source GNSS Acquisition & Position Telemetry
* **Title**: Multi-Source GNSS Acquisition & Position Telemetry
* **Stakeholder Requirement(s)**: `STK-003`, `STK-009`
* **Statement**: The system SHALL acquire geographic position, velocity, and bearing from host platform location providers at a 1-Hz target cadence:
  1. Support direct hardware satellite positioning for fully autonomous offline operation and platform fused location services for battery-efficient urban positioning.
  2. Reject invalid null-island coordinates (`0.0, 0.0`), duplicate stale callbacks, and low-accuracy fixes (`horizontal accuracy >= 50 m`) prior to distance accumulation and trajectory recording.
  3. Suppress stationary GNSS drift while accurately distinguishing genuine standstill from temporary signal occlusion (e.g., tunnels or urban canyons).
* **Rationale**: Reliable coordinate acquisition and outlier filtering are foundational for accurate workout distance, speed, route progress, and geospatial tracks.
* **Analysis**:
  - *Feasibility*: High — Android hardware GNSS and Google Play Services fused location providers are standard across target Android devices (`minSdk 26`–`targetSdk 37`).
  - *Risk*: Medium — urban multipath, cold-start position jumps, and stationary GPS wander can inflate distance or distort tracks without strict plausibility gating.
  - *Interdependencies*: Supplies position/velocity to `SYSREQ-TRK-003` (1-Hz recording), `SYSREQ-TRK-008` (altitude/climb fusion), `SYSREQ-TRK-009` (navigation), `SYSREQ-TRK-010` (fused odometry/iTPMS), and `SYSREQ-DEX-008` (DEM lookup).
* **Priority**: High
* **Verification Method**: SYS.4 (`SYS-INT-003`, `SystemInterfaceIntegrationAndroidTest.kt`, `INT-SWE-04` `HardwareHalIngestionIntegrationTest.kt`) & SYS.5 (`SYS-VRF-004`)
* **Traced Software Components**: `SpeedAndLocationDevice_GPS.java`, `SpeedAndLocationDevice_GoogleFused.java`, `MapDetailViewportMath.kt`, `TrackerService.java`

### SYSREQ-TRK-005: Background Foreground Service Execution & Power Management
* **Title**: Background Foreground Service Execution & Power Management
* **Stakeholder Requirement(s)**: `STK-002`, `STK-011`, `STK-012`
* **Statement**: The system SHALL sustain uninterrupted workout recording when the display is turned off or the athlete switches to another application:
  1. Execute active tracking inside an Android Foreground Service displaying a persistent notification updated with live elapsed time and distance, requesting strictly the minimal `location` foreground service capability (and short-lived post-workout finalization service without additional Play-declarable FGS permissions).
  2. Prevent CPU suspension during active recording while reliably releasing power locks immediately upon workout stop, discard, or unexpected teardown.
  3. Provide a direct guided system prompt allowing the athlete to exempt the application from OS battery optimization throttling.
  4. Maintain endurance battery drain within `<= 8.0%/h` mixed outdoor tracking (`< 5.0%/h` screen-off background, `<= 12.0%/h` continuous screen-on cockpit).
* **Rationale**: Modern Android power management (Doze/App Standby) and Google Play FGS policies require strict minimal foreground-service typing and disciplined WakeLock lifecycle control to avoid OS termination or store rejection.
* **Analysis**:
  - *Feasibility*: High — validated across Android 8–17 with minimal `location` + `shortService` declarations.
  - *Risk*: High — missing FGS promotion timing or leaked WakeLocks cause fatal OS exceptions or excessive battery drain on multi-hour rides.
  - *Interdependencies*: Enabler for `SYSREQ-TRK-003` (1-Hz recording), `SYSREQ-TRK-004` (background GNSS), `SYSREQ-TRK-013` (recovery), and `SYSREQ-DEX-007` (post-workout backfill).
* **Priority**: High
* **Verification Method**: SYS.4 (`SYS-INT-004`, `SystemInterfaceIntegrationAndroidTest.kt`, `AppSmokeAndroidTest.kt`, `MergedManifestFgsAuditTest.kt`) & SYS.5 (`SYS-VRF-005`)
* **Traced Software Components**: `TrackerService.java`, `WorkoutPostProcessingCoordinator.kt`, `WorkoutPostProcessingService.kt`, `WorkoutPostProcessingNotificationManager.kt`, `TrainingApplication.java`, `AndroidManifest.xml`

### SYSREQ-TRK-006: Real-Time Sensory Alerts & Cockpit Feedback
* **Title**: Real-Time Sensory Alerts & Cockpit Feedback
* **Stakeholder Requirement(s)**: `STK-004`, `STK-012`
* **Statement**: The system SHALL deliver glanceable real-time visual telemetry and unmistakable acoustic safety alerts to the athlete:
  1. Render customizable live cockpit telemetry tiles updating synchronously with incoming 1-Hz telemetry (`<= 1,000 ms` visual refresh latency).
  2. Emit outdoor safety audio alerts (rearview radar warnings, navigation turn cues, bike bell) over media/alarm audio routing so warnings remain audible when the device ringer is in silent or vibrate mode, within `<= 500 ms` end-to-end from threat detection to audible playback.
  3. Surface multi-target rearview radar warnings with distinct visual threat states (clear/green, approaching/amber, high-speed threat/red) and distinct acoustic chirps.
  4. Notify the athlete of GPS fix acquisition, auto-pause/auto-resume transitions, and low peripheral battery capacity.
* **Rationale**: Outdoor athletes traveling at speed need immediate peripheral visual and audible awareness of overtaking traffic and tracking state without looking away from the road.
* **Analysis**:
  - *Feasibility*: High — warm PCM audio synthesis and reactive UI overlays reliably achieve `<= 500 ms` end-to-end latency on target devices.
  - *Risk*: High (road safety) — routing safety alerts to ringer streams or experiencing AudioFlinger cold-start clipping would silence urgent traffic warnings.
  - *Interdependencies*: Consumes threats from `SYSREQ-TRK-001`/`SYSREQ-TRK-002` (radar & watchdog), route cues from `SYSREQ-TRK-009`, and coordinates with `SYSREQ-TRK-007` (light actuation).
* **Priority**: High
* **Verification Method**: SYS.4 (`SYS-INT-004`, `SystemInterfaceIntegrationAndroidTest.kt`, `INT-SWE-01` `UiPresentationIntegrationTest.kt`, `BikeBellAudioSynthesizerTest.kt`, `NavigationAudioAlertManagerTest.kt`) & SYS.5 (`SYS-VRF-006`)
* **Traced Software Components**: `SensorGridScreen.kt`, `RadarEdgeOverlay.kt`, `BikeBellAudioSynthesizer.kt`, `RadarAlertManager.kt`, `RadarAudioSynthesizer.kt`, `NavigationAudioAlertManager.kt`, `LocaleNumberParser.kt`

### SYSREQ-TRK-007: Bidirectional BLE & ANT+ Radar / Tail-Light Actuation & Smart Braking
* **Title**: Bidirectional BLE & ANT+ Radar / Tail-Light Actuation & Smart Braking
* **Stakeholder Requirement(s)**: `STK-001`, `STK-004`
* **Statement**: The system SHALL transmit bidirectional control commands to compatible BLE and ANT+ rearview radar and bicycle tail-light peripherals within `<= 500 ms` of command or braking trigger:
  1. Support BLE Garmin Varia Light Control (`6a4e3202-667b-11e3-949a-0800200c9a66`), Garmin Varia RearVue Control (`6a4e2f00-667b-11e3-949a-0800200c9a66`, write `6a4e2f11`, notify `6a4e2f14`), and ANT+ Bike Lights (`0x23`) / Radar (`0x28`).
  2. Support both manual cockpit tail-light mode selection and autonomous smart-lighting/brake-light actuation driven by solar elevation, ambient light, proximity, and detected deceleration.
* **Rationale**: Automated daylight/night mode switching and rapid deceleration brake-light signaling improve cyclist visibility across BLE and ANT+ radar/light ecosystems without requiring handlebar hand-off.
* **Analysis**:
  - *Feasibility*: High — verified across Varia RTL515/516/RearVue BLE GATT profiles and ANT+ Bike Light standard pages.
  - *Risk*: Medium — conflicting manual vs. automated mode transitions or unthrottled GATT writes can confuse peripheral state machines.
  - *Interdependencies*: Extends `SYSREQ-TRK-001` (radar/light links), consumes deceleration cues from `SYSREQ-TRK-010`, and aligns with `SYSREQ-TRK-006` cockpit indicators.
* **Priority**: High
* **Verification Method**: SYS.4 (`SYS-INT-001`, `SYS-INT-002`, `SYS-INT-004`, `SystemInterfaceIntegrationAndroidTest.kt`) & SYS.5 (`SYS-VRF-009`)
* **Traced Software Components**: `BluetoothConstants.java`, `BTLERadarDevice.java`, `ANTBikeRadarDevice.kt`, `ANTBikeLightDevice.kt`, `RadarLightController.kt`, `RadarLightDeviceClient.kt`, `SmartRadarLightEngine.kt`, `SmartBrakeLightDetector.kt`, `RadarLightQuickSwitchSheet.kt`

### SYSREQ-TRK-008: Barometric Pressure, EKF Altitude/Slope Fusion, Live Climbs & Segments
* **Title**: Barometric Pressure, EKF Altitude/Slope Fusion, Live Climbs & Segments
* **Stakeholder Requirement(s)**: `STK-003`
* **Statement**: The system SHALL fuse onboard barometric pressure measurements with GNSS and reference terrain elevation to deliver smooth altitude, instantaneous grade, and live climb/segment tracking:
  1. Compensate barometric weather drift and pocket-compression spikes using terrain/known-location reference calibration so cumulative climb matches barometric delta within `+/- 5%`.
  2. Automatically detect approaching and active climbs (both along planned routes and free-riding) as well as live starred segments, displaying remaining ascent, distance, and gradient profile in real time.
* **Rationale**: Raw satellite altitude exhibits excessive vertical noise for instantaneous road gradient and climb pacing; barometric-terrain fusion provides responsive, accurate elevation profiling.
* **Analysis**:
  - *Feasibility*: High — MEMS barometers are standard on reference smartphones and gracefully fall back to GNSS/DEM on devices without barometers.
  - *Risk*: Medium — uncalibrated sea-level pressure offsets or noisy DEM tile boundaries can introduce elevation steps if unguarded.
  - *Interdependencies*: Combines `SYSREQ-TRK-004` (GNSS position), `SYSREQ-DEX-008` (DEM elevation), and `SYSREQ-TRK-003` (1-Hz persistence); surfaces live sheets under `SYSREQ-TRK-006`.
* **Priority**: High
* **Verification Method**: SYS.4 (`SYS-INT-003`, `SYS-INT-004`, `SYS-INT-006`, `SystemInterfaceIntegrationAndroidTest.kt`, `INT-SWE-05` `DomainCalculatorsIntegrationTest.kt`) & SYS.5 (`SYS-VRF-009`)
* **Traced Software Components**: `AttFusedDevice.kt`, `HavePressureSensor.java`, `KinematicAltitudeSlopeEkf.kt`, `ClimbDetector.kt`, `ClimbDeduplicator.kt`, `LiveClimbsRepository.kt`, `LiveClimbSheet.kt`, `LiveSegmentsRepository.kt`, `ClimbsDatabaseManager.kt`

### SYSREQ-TRK-009: Map Route Following, Offline Vector Maps & Turn-by-Turn Audio Navigation
* **Title**: Map Route Following, Offline Vector Maps & Turn-by-Turn Audio Navigation
* **Stakeholder Requirement(s)**: `STK-003`
* **Statement**: The system SHALL import standard GPX/TCX route files and provide interactive online/offline map guidance with hands-free turn-by-turn navigation during active workouts:
  1. Render active route trajectories, waypoints/POIs, and follow-me speed/bearing-adaptive map views across both online map tiles and downloaded offline regional vector maps.
  2. Continuously track progress along the active route, detect off-course divergence and route forks, compute remaining distance and elevation-aware ETA, and emit audible/visual turn and off-course alerts.
* **Rationale**: Endurance athletes exploring unfamiliar trails or remote areas without cellular coverage need reliable offline map rendering and hands-free turn/off-course alerts synchronized with workout recording.
* **Analysis**:
  - *Feasibility*: High — Google Maps SDK and on-device Mapsforge vector rendering operate cleanly within mobile memory budgets.
  - *Risk*: Medium — high-memory map layers or inaccurate polyline projection at overlapping out-and-back intersections can misreport route progress.
  - *Interdependencies*: Relies on `SYSREQ-TRK-004` (GNSS), `SYSREQ-TRK-006` (audio alerts), `SYSREQ-DEX-003` (synced Strava routes), and `SYSREQ-DEX-008` (route DEM enrichment).
* **Priority**: High
* **Verification Method**: SYS.4 (`SYS-INT-003`, `SYS-INT-004`, `SystemInterfaceIntegrationAndroidTest.kt`, `INT-SWE-05` `DomainCalculatorsIntegrationTest.kt`) & SYS.5 (`SYS-VRF-009`)
* **Traced Software Components**: `GpxRouteImporter.kt`, `TurnByTurnNavigationEngine.kt`, `TurnByTurnNavigationRepository.kt`, `RouteDivergenceDetector.kt`, `NavigationAudioAlertManager.kt`, `ATrainingTrackerMap.kt`, `ElevationAwareEtaCalculator.kt`, `GeoMath.kt`

### SYSREQ-TRK-010: Smartphone IMU Kinematics, Carriage Classification, Cadence, Odometry & Indirect TPMS
* **Title**: Smartphone IMU Kinematics, Carriage Classification, Cadence, Odometry & Indirect TPMS
* **Stakeholder Requirement(s)**: `STK-001`, `STK-005`
* **Statement**: The system SHALL leverage onboard smartphone inertial sensors (accelerometer, gyroscope, gravity, linear acceleration, rotation vector, and opportunistic step detector) to enrich tracking without mandatory external hardware:
  1. Fuse inertial kinematics with GNSS/wheel speed for smooth odometry, dead reckoning through brief GNSS outages, stationary pinning, and deceleration detection for smart brake lights.
  2. Classify active phone carriage regime (e.g., handlebar, front pocket, jersey pocket, hip belt, handheld) at 1 Hz to adapt filtering parameters, estimate cycling crank and running stride cadence (strictly subordinate to dedicated external sensors), and estimate hip-belt running dynamics (vertical oscillation and ground contact time when running `>= 130 spm`).
  3. Infer sport identity (`Bike` vs. `Run`) during sensorless sessions while respecting explicit user selection and external sensor precedence, and detect sustained triathlon/duathlon/brick macro-sport transitions with automatic named transition laps.
  4. Monitor relative wheel-circumference ratios against GNSS/reference wheels to detect gradual tire pressure loss or punctures (indirect TPMS), gating warnings until baseline calibration converges.
* **Rationale**: Athletes frequently ride or run without full external sensor suites; inertial fusion improves trajectory fidelity, enables zero-extra-hardware cadence/running dynamics/multisport laps, and warns of tire deflation early.
* **Analysis**:
  - *Feasibility*: High — pure-math DSP and EKF/ERTS algorithms execute within `<< 5%` CPU overhead at 50–100 Hz IMU sampling.
  - *Risk*: Medium — false cadence/running-dynamics estimates from handlebar vibrations or uncalibrated iTPMS false alarms would erode user trust unless strictly carriage- and confidence-gated.
  - *Interdependencies*: Feeds `SYSREQ-TRK-003` (1-Hz metrics), `SYSREQ-TRK-007` (deceleration brake lights), `SYSREQ-TRK-008` (fused altitude/slope), and `SYSREQ-DEX-001` (raw sidecars & FIT export).
* **Priority**: Medium
* **Verification Method**: SYS.4 (`SYS-INT-004`, `SYS-INT-006`, `SystemInterfaceIntegrationAndroidTest.kt`, `INT-SWE-05` `DomainCalculatorsIntegrationTest.kt`) & SYS.5 (`SYS-VRF-009`)
* **Traced Software Components**: `AttFusedDevice.kt`, `AttFusedRunningDynamicsController.kt`, `ImpactGatedAttitudeEstimator.kt`, `PocketWalkingPdrEstimator.kt`, `RawSidecarPdrRtsRefiner.kt`, `TridiagonalHuberRtsSolver.kt`, `QuaternionGyroProjector.kt`, `PhoneCarriageClassifier.kt`, `PhoneCarriageMode.kt`, `ImuCadenceDsp.kt`, `SmartphoneImuCadenceEstimator.kt`, `SmartphoneRunningDynamicsEstimator.kt`, `SmartphoneRunningDynamicsDsp.kt`, `KinematicSportTypeDiscriminator.kt`, `MultisportTransitionDetector.kt`, `MultisportTransitionBridge.kt`, `MultisportLapCoordinator.kt`, `PolarLiveRunningCadenceEstimator.kt`, `MySensorManager.java`, `DeviceType.java`, `BarometricAltitudeFilter.kt`, `ErtsPostWorkoutRecomputer.kt`, `SmartBrakeLightDetector.kt`, `SpeedAndLocationDevice.java`, `IndirectTpmsEstimator.kt`, `DualWheelTpmsEstimator.kt`, `ItpmsSessionCoordinator.kt`, `WheelDistanceSynchronizer.kt`, `ItpmsLocationBridge.kt`, `ItpmsCalibrationCarryOverStore.kt`, `UnicycleOdometryEkf.kt`, `SmartphoneRawTelemetryRecorder.kt`, `SmartphoneRawSensorCapture.kt`, `PhoneRawSidecarRecovery.kt`, `PhoneRawTelemetryReader.kt`

### SYSREQ-TRK-011: Pool & Open-Water Swimming Telemetry & Lap Adjustment
* **Title**: Pool & Open-Water Swimming Telemetry & Lap Adjustment
* **Stakeholder Requirement(s)**: `STK-005`
* **Statement**: The system SHALL support dedicated pool and open-water swimming tracking, post-workout pool-length/lap correction, and swimming-compliant export:
  1. Provide configurable swimming sport profiles and pool-length presets, ingest offline optical swim sensor backfill after water sessions, and export valid swimming activity summaries in standard FIT format.
  2. Allow athletes to adjust recorded pool length and lap counts post-workout with immediate distance and pace recalculation.
* **Rationale**: Underwater RF attenuation prevents live BLE telemetry during swimming; dedicated pool presets, offline optical sensor backfill, and post-swim lap correction ensure accurate swim logs.
* **Analysis**:
  - *Feasibility*: High — integrates cleanly with existing Polar Verity Sense offline backfill and FIT swimming session schemas.
  - *Risk*: Low — miscalculated pool-length updates must remain atomic and reversible on cancellation.
  - *Interdependencies*: Depends on `SYSREQ-DEX-007` (Verity Sense offline backfill) and `SYSREQ-DEX-001` (FIT swimming export).
* **Priority**: Medium
* **Verification Method**: SYS.4 (`SYS-INT-001`, `SYS-INT-006`, `SystemInterfaceIntegrationAndroidTest.kt`, `INT-SWE-07` `FileExportersIntegrationTest.kt`) & SYS.5 (`SYS-VRF-009`)
* **Traced Software Components**: `SwimWorkoutAdjustCard.kt`, `SwimmingSection.kt`, `PolarVeritySenseOfflineController.kt`, `FitFileWriter.kt`, `WorkoutRepository.kt`

### SYSREQ-TRK-012: Live HRV / RR-Interval Streaming & DFA Alpha-1 Threshold Estimation
* **Title**: Live HRV / RR-Interval Streaming & DFA Alpha-1 Threshold Estimation
* **Stakeholder Requirement(s)**: `STK-006`
* **Statement**: The system SHALL acquire beat-to-beat RR intervals and compute real-time heart rate variability (HRV) and Detrended Fluctuation Analysis (DFA alpha-1) aerobic threshold indicators while isolating optical pulse intervals from exercise DFA analytics:
  1. Filter RR-interval artifacts, compute rolling DFA alpha-1 and zone indicators in real time, and support guided aerobic-threshold ramp tests and post-workout threshold/durability estimation.
  2. Support optical pulse-to-pulse interval (PPI) streaming over Polar PMD with skin-contact/motion gating strictly for resting readiness checks while suppressing live workout DFA alpha-1 calculation and excluding optical PPI from workout ECG RR persistence.
* **Rationale**: Real-time ECG-derived DFA alpha-1 enables non-invasive aerobic threshold pacing, while isolating optical PPI enables convenient morning readiness checks without contaminating exercise HRV analytics.
* **Analysis**:
  - *Feasibility*: High — deterministic rolling DFA alpha-1 computation runs smoothly on 1-Hz updates without blocking live tracking.
  - *Risk*: Medium — motion-corrupted optical PPI streams can produce plausible-looking but physiologically invalid DFA alpha-1 values if not strictly gated out of workout RR records.
  - *Interdependencies*: Consumes RR/PPI streams from `SYSREQ-TRK-001` / `SYSREQ-DEX-007`, displays live indicators via `SYSREQ-TRK-006`, and complements Health Connect biometric sync in `SYSREQ-DEX-006`.
* **Priority**: Medium
* **Verification Method**: SYS.4 (`SYS-INT-001`, `SYS-INT-004`, `SYS-INT-006`, `SystemInterfaceIntegrationAndroidTest.kt`, `INT-SWE-05` `DomainCalculatorsIntegrationTest.kt`) & SYS.5 (`SYS-VRF-009`)
* **Traced Software Components**: `DfaCalculator.kt`, `HrvRollingEngine.kt`, `HRVMetricsDevice.kt`, `PolarOnlineStreamingBridge.kt`, `PolarPpiStreamProcessor.kt`, `HrvSignalQualityAnalyzer.kt`, `HrvRampTestScreen.kt`, `HrvRampTestViewModel.kt`, `HrvThresholdEstimator.kt`, `HrvDurabilityCalculator.kt`, `HrvPostWorkoutRecomputer.kt`, `HrvZoneIndicator.kt`, `TrackerService.java`

### SYSREQ-TRK-013: Three-Tier Process-Death Session Recovery & State Restoration
* **Title**: Three-Tier Process-Death Session Recovery & State Restoration
* **Stakeholder Requirement(s)**: `STK-002`, `STK-012`
* **Statement**: The system SHALL detect and recover interrupted unfinished workout sessions across OS process termination or service recreation without losing previously recorded telemetry:
  1. Persist live session state and accumulated baselines (elapsed time, distance, lap splits, pause state) so interrupted sessions can resume cleanly across manual-paused, auto-paused, and active-recording tiers.
  2. Upon application restart when an unfinished session exists, prompt the athlete explicitly to resume or discard the interrupted workout rather than silently overwriting or deleting recorded data.
* **Rationale**: Aggressive vendor memory killers or unexpected phone reboots must never silently destroy multi-hour workout recordings already saved on disk.
* **Analysis**:
  - *Feasibility*: High — durable SQLite sample tables plus unfinished-session markers allow deterministic reconstruction on restart.
  - *Risk*: High (data-loss domain) — race conditions between stop finalization and restart recovery could duplicate or truncate sessions if state transitions are not atomic.
  - *Interdependencies*: Relies on `SYSREQ-TRK-003` (1-Hz durable storage) and `SYSREQ-TRK-005` (foreground lifecycle); directly modeled by the `SYS.3` operating mode state machine (`CRASH_RECOVERY_PENDING`).
* **Priority**: High
* **Verification Method**: SYS.4 (`SYS-INT-004`, `SYS-INT-006`, `SystemInterfaceIntegrationAndroidTest.kt`, `TrackerServiceIntegrationTest.kt`) & SYS.5 (`SYS-VRF-009`)
* **Traced Software Components**: `TrackerService.java`, `StartOrResumeDialog.kt`, `MainActivityWithNavigation.kt`, `WorkoutSamplesDatabaseManager.java`, `WorkoutSummariesDatabaseManager.java`

---

## 3. External Interface & Grounded Implementation Reference Matrix

This reference table links each black-box system requirement above to its verified external protocols, measurable thresholds, and concrete software/platform bindings (kept outside black-box `* **Statement**:` text per `SYS.2 BP1`):

| System Requirement | Stakeholder Origin | External Protocol / Measurable Threshold | Grounded Software / Platform Binding |
| :--- | :--- | :--- | :--- |
| `SYSREQ-TRK-001` | `STK-001` | BLE `0x180D`, `0x1816`, `0x1818`, `0x1814`, `0x180F`, `0x180A`, Radar `6a4e3200...`; ANT+ `0x28` | `BANALService.java`, `BluetoothConstants.java`, `MySensorManager.java`, `DeviceType.java` |
| `SYSREQ-TRK-002` | `STK-002`, `STK-004` | `1,000 ms` initial to `16,000 ms` max backoff; `3,500 ms` radar watchdog; `<= 10 s` reconnect | `MyBTLEDevice.java` (`INITIAL_RECONNECT_DELAY_MS`, `MAX_RECONNECT_DELAY_MS`), `BTLERadarDevice.java` (`WATCHDOG_TIMEOUT_MS`) |
| `SYSREQ-TRK-003` | `STK-009`, `STK-012` | `1 Hz` (`1,000 ms +/- 50 ms`) sampling; `<= 1.0%` loss; monotonic timestamps | `TrackerService.java` (`ScheduledExecutorService`, `mDbExecutor`), `WorkoutSamplesDatabaseManager.java` (`WorkoutSamples`) |
| `SYSREQ-TRK-004` | `STK-003`, `STK-009` | `1 Hz` GNSS/Fused location; null-island `(0,0)` & `>= 50 m` accuracy rejection | `SpeedAndLocationDevice_GPS.java` (`LocationManager.GPS_PROVIDER`), `SpeedAndLocationDevice_GoogleFused.java` (`GoogleApiClient`) |
| `SYSREQ-TRK-005` | `STK-002`, `STK-011`, `STK-012` | `<= 8.0%/h` mixed (`< 5.0%/h` screen-off, `<= 12.0%/h` screen-on); minimal FGS | `TrackerService.java`, `PowerManager.PARTIAL_WAKE_LOCK`, `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, `FOREGROUND_SERVICE_TYPE_LOCATION`, `FOREGROUND_SERVICE_TYPE_SHORT_SERVICE` |
| `SYSREQ-TRK-006` | `STK-004`, `STK-012` | `<= 500 ms` end-to-end threat-to-audio latency; audible in silent mode; 1-Hz UI | `SensorGridScreen.kt`, `RadarEdgeOverlay.kt`, `RadarAlertManager.kt`, `RadarAudioSynthesizer.kt` (`USAGE_ALARM`/`USAGE_MEDIA`) |
| `SYSREQ-TRK-007` | `STK-001`, `STK-004` | BLE `6a4e3202`, `6a4e2f00`/`6a4e2f11`/`6a4e2f14`; ANT+ `0x28`/`0x23`; `<= 500 ms` actuation | `RadarLightController.kt`, `SmartRadarLightEngine.kt`, `SmartBrakeLightDetector.kt`, `ANTBikeLightDevice.kt` |
| `SYSREQ-TRK-008` | `STK-003` | Onboard barometer + GNSS/DEM fusion; `+/- 5%` cumulative climb accuracy | `AttFusedDevice.kt`, `KinematicAltitudeSlopeEkf.kt`, `ClimbDetector.kt`, `LiveClimbsRepository.kt` |
| `SYSREQ-TRK-009` | `STK-003` | GPX/TCX import; online/offline map rendering; real-time turn/off-course alerts | `GpxRouteImporter.kt`, `TurnByTurnNavigationEngine.kt`, `RouteDivergenceDetector.kt`, `NavigationAudioAlertManager.kt`, `ATrainingTrackerMap.kt` |
| `SYSREQ-TRK-010` | `STK-001`, `STK-005` | 6-channel IMU + optional step detector; 1-Hz carriage mode; `>= 130 spm` hip-belt RD; iTPMS | `AttFusedDevice.kt`, `PhoneCarriageClassifier.kt`, `ImuCadenceDsp.kt`, `SmartphoneRunningDynamicsEstimator.kt`, `IndirectTpmsEstimator.kt` |
| `SYSREQ-TRK-011` | `STK-005` | Pool/open-water profiles; Verity Sense backfill; FIT swimming export & lap recalc | `SwimWorkoutAdjustCard.kt`, `SwimmingSection.kt`, `PolarVeritySenseOfflineController.kt`, `FitFileWriter.kt` |
| `SYSREQ-TRK-012` | `STK-006` | ECG RR DFA alpha-1 & ramp test; optical PMD PPI strictly isolated from workout RR | `DfaCalculator.kt`, `HrvRollingEngine.kt`, `HRVMetricsDevice.kt`, `PolarOnlineStreamingBridge.kt`, `PolarPpiStreamProcessor.kt` |
| `SYSREQ-TRK-013` | `STK-002`, `STK-012` | Unfinished session detection & 3-tier recovery (`MANUAL_PAUSED`/`AUTO_PAUSED`/`TRACKING`) | `TrackerService.java`, `StartOrResumeDialog.kt`, `MainActivityWithNavigation.kt`, `WorkoutSamplesDatabaseManager.java` |

---

## 4. System-to-Software Requirement Traceability Matrix (SYS.2 BP5 -> SWE.1 BP5)

Generated deterministically from authoritative `- **System Requirement(s)**:` fields across `docs/requirements/req_*.md` (`100%` bidirectional parity with [`docs/system/system_software_traceability.md`](system_software_traceability.md)):

| System Requirement | System Title | Refining Software Requirements (`REQ-*`) | Grounded Classes & Verification Measure |
| :--- | :--- | :--- | :--- |
| `SYSREQ-TRK-001` | Multi-Sensor Profile Interoperability | `REQ-CON-001`, `REQ-CON-002`, `REQ-CON-003`, `REQ-CON-004`, `REQ-CON-005`, `REQ-CON-006`, `REQ-CON-007`, `REQ-CON-009`, `REQ-CON-010`, `REQ-CON-011`, `REQ-CON-017`, `REQ-CON-028`, `REQ-CON-044`, `REQ-CON-045`, `REQ-CON-049`, `REQ-CON-050`, `REQ-CON-053`, `REQ-CON-054`, `REQ-CON-057`, `REQ-CON-058`, `REQ-CON-060`, `REQ-CON-062`, `REQ-CON-063`, `REQ-CON-064`, `REQ-CON-065`, `REQ-CON-066`, `REQ-CON-067`, `REQ-CON-068`, `REQ-CON-069`, `REQ-CON-070`, `REQ-CON-071`, `REQ-CON-072`, `REQ-CON-073`, `REQ-CON-074`, `REQ-CON-075`, `REQ-CON-076`, `REQ-CON-078`, `REQ-CON-079`, `REQ-DAT-048`, `REQ-EXP-053`, `REQ-EXP-056`, `REQ-FIL-029`, `REQ-FIL-046`, `REQ-FIL-067`, `REQ-FIL-072`, `REQ-FIL-075`, `REQ-FIL-079`, `REQ-FIL-080`, `REQ-FIL-086`, `REQ-FIL-087`, `REQ-FIL-088`, `REQ-FIL-089`, `REQ-SEN-020`, `REQ-SEN-021`, `REQ-SEN-025`, `REQ-SEN-026`, `REQ-SEN-027`, `REQ-SEN-028`, `REQ-SEN-029`, `REQ-SEN-030`, `REQ-SEN-031`, `REQ-SEN-032`, `REQ-SEN-033`, `REQ-SEN-035`, `REQ-SEN-043`, `REQ-SEN-044`, `REQ-SEN-045`, `REQ-SEN-046`, `REQ-SEN-047`, `REQ-TRK-083`, `REQ-TRK-085`, `REQ-TRK-088`, `REQ-TRK-104` | `BANALService.java`, `DeviceManager.java`, `MyANTDevice.java`, `ANTHeartRateDevice.java`, `BluetoothConstants.java`, `BleGattServiceValidator.kt`, `BTLERadarDevice.java`, `ANTBikeRadarDevice.kt`, `RadarRawTelemetryRecorder.kt`, `RadarRawSidecarRecovery.kt`, `RadarRawTelemetryRow.kt`, `MySensorManager.java`, `DeviceType.java`, `HrmSensorCapabilityHelper.kt`, `BleDisStringSanitizer.kt`, `BleDisReconnectBackfillHelper.kt`, `SYS-INT-001`, `SYS-INT-002`, `SYS-VRF-001` |
| `SYSREQ-TRK-002` | Reconnection Resilience & Watchdog | `REQ-CON-005`, `REQ-CON-012`, `REQ-CON-018`, `REQ-CON-019`, `REQ-CON-020`, `REQ-CON-023`, `REQ-CON-024`, `REQ-CON-025`, `REQ-CON-026`, `REQ-CON-027`, `REQ-CON-028`, `REQ-CON-029`, `REQ-CON-030`, `REQ-CON-031`, `REQ-CON-032`, `REQ-CON-033`, `REQ-CON-035`, `REQ-CON-036`, `REQ-CON-037`, `REQ-CON-038`, `REQ-CON-039`, `REQ-CON-040`, `REQ-CON-041`, `REQ-CON-042`, `REQ-CON-043`, `REQ-CON-044`, `REQ-CON-045`, `REQ-CON-046`, `REQ-CON-047`, `REQ-CON-048`, `REQ-CON-049`, `REQ-CON-050`, `REQ-CON-051`, `REQ-CON-052`, `REQ-CON-053`, `REQ-CON-054`, `REQ-CON-055`, `REQ-CON-061`, `REQ-CON-066`, `REQ-CON-067`, `REQ-CON-068`, `REQ-CON-069`, `REQ-CON-070`, `REQ-CON-071`, `REQ-CON-072`, `REQ-CON-073`, `REQ-CON-074`, `REQ-CON-075`, `REQ-CON-076`, `REQ-CON-077`, `REQ-CON-078`, `REQ-CON-079`, `REQ-CON-080`, `REQ-CON-081`, `REQ-SEN-042`, `REQ-TRK-013` | `MyBTLEDevice.java`, `DeviceManager.java`, `MyANTDevice.java`, `AntAdapterAvailabilityTracker.kt`, `BleGattTeardownCoordinator.kt`, `BleGattServiceValidator.kt`, `BleScanCoordinator.kt`, `BleAddressTypeStore.kt`, `BluetoothAdapterStateMonitor.kt`, `BTLEBikeDevice.java`, `BTLEBikePowerDevice.java`, `BlePowerStreamWatchdog.kt`, `CscRevolutionTracker.kt`, `DeviceSearchPeriodicRetryCoordinator.kt`, `PairedDeviceSearchQueuePlanner.kt`, `BTLEHeartRateDevice.java`, `BleHrmSilentConnectionWatchdog.kt`, `BTLERadarDevice.java`, `FilterManager.kt`, `PolarOfflineGattCoordinator.kt`, `PolarStopCleanupGattHoldCoordinator.kt`, `PolarOfflineArmingPresenceGate.kt`, `PolarOnlineStreamingBridge.kt`, `PolarPmdStreamCoordinator.kt`, `SYS-INT-001`, `SYS-VRF-002` |
| `SYSREQ-TRK-003` | Deterministic 1-Hz Sampling Loop | `REQ-FIL-001`, `REQ-FIL-002`, `REQ-FIL-003`, `REQ-FIL-004`, `REQ-FIL-005`, `REQ-FIL-006`, `REQ-FIL-007`, `REQ-FIL-008`, `REQ-FIL-009`, `REQ-FIL-010`, `REQ-FIL-011`, `REQ-FIL-012`, `REQ-FIL-013`, `REQ-FIL-014`, `REQ-FIL-015`, `REQ-FIL-016`, `REQ-FIL-017`, `REQ-FIL-018`, `REQ-FIL-019`, `REQ-FIL-020`, `REQ-FIL-021`, `REQ-FIL-022`, `REQ-FIL-023`, `REQ-FIL-024`, `REQ-FIL-025`, `REQ-FIL-026`, `REQ-FIL-027`, `REQ-FIL-028`, `REQ-FIL-029`, `REQ-FIL-030`, `REQ-FIL-031`, `REQ-FIL-032`, `REQ-FIL-033`, `REQ-FIL-034`, `REQ-FIL-035`, `REQ-FIL-036`, `REQ-FIL-037`, `REQ-FIL-039`, `REQ-FIL-044`, `REQ-FIL-045`, `REQ-FIL-046`, `REQ-FIL-047`, `REQ-FIL-048`, `REQ-FIL-049`, `REQ-FIL-050`, `REQ-FIL-052`, `REQ-FIL-053`, `REQ-FIL-054`, `REQ-FIL-055`, `REQ-FIL-056`, `REQ-FIL-057`, `REQ-FIL-058`, `REQ-FIL-059`, `REQ-FIL-060`, `REQ-FIL-061`, `REQ-FIL-062`, `REQ-FIL-063`, `REQ-FIL-064`, `REQ-FIL-065`, `REQ-FIL-066`, `REQ-FIL-067`, `REQ-FIL-068`, `REQ-FIL-069`, `REQ-FIL-070`, `REQ-FIL-071`, `REQ-FIL-073`, `REQ-FIL-074`, `REQ-FIL-075`, `REQ-FIL-076`, `REQ-FIL-077`, `REQ-FIL-078`, `REQ-FIL-079`, `REQ-FIL-080`, `REQ-FIL-081`, `REQ-FIL-082`, `REQ-FIL-083`, `REQ-FIL-084`, `REQ-FIL-085`, `REQ-FIL-086`, `REQ-FIL-087`, `REQ-FIL-088`, `REQ-FIL-089`, `REQ-FIL-090`, `REQ-FIL-091`, `REQ-FIL-092`, `REQ-FIL-093`, `REQ-FIL-094`, `REQ-SEN-020`, `REQ-SEN-021`, `REQ-SEN-025`, `REQ-SEN-028`, `REQ-SEN-029`, `REQ-SEN-031`, `REQ-SEN-032`, `REQ-SEN-035`, `REQ-SEN-043`, `REQ-SEN-045`, `REQ-SEN-047`, `REQ-TRK-001`, `REQ-TRK-002`, `REQ-TRK-004`, `REQ-TRK-007`, `REQ-TRK-009`, `REQ-TRK-010`, `REQ-TRK-029`, `REQ-TRK-030`, `REQ-TRK-032`, `REQ-TRK-042`, `REQ-TRK-052`, `REQ-TRK-055`, `REQ-TRK-066`, `REQ-TRK-069`, `REQ-TRK-075`, `REQ-TRK-076`, `REQ-TRK-083`, `REQ-TRK-088`, `REQ-TRK-090`, `REQ-TRK-096`, `REQ-TRK-099`, `REQ-TRK-102`, `REQ-TRK-104` | `TrackerService.java`, `WorkoutSamplesDatabaseManager.java`, `SYS-INT-003`, `SYS-INT-006`, `SYS-VRF-003` |
| `SYSREQ-TRK-004` | Multi-Source GNSS Positioning | `REQ-FIL-007`, `REQ-FIL-009`, `REQ-FIL-012`, `REQ-FIL-019`, `REQ-FIL-023`, `REQ-FIL-036`, `REQ-FIL-071`, `REQ-FIL-074`, `REQ-FIL-081`, `REQ-SEN-040`, `REQ-SEN-044`, `REQ-TRK-013`, `REQ-TRK-014`, `REQ-TRK-017`, `REQ-TRK-024`, `REQ-TRK-025`, `REQ-TRK-037`, `REQ-TRK-041`, `REQ-TRK-048`, `REQ-TRK-056`, `REQ-TRK-071`, `REQ-TRK-074`, `REQ-TRK-102` | `SpeedAndLocationDevice_GPS.java`, `SpeedAndLocationDevice_GoogleFused.java`, `SYS-INT-003`, `SYS-VRF-004` |
| `SYSREQ-TRK-005` | Foreground Service & Power Management | `REQ-DAT-052`, `REQ-DAT-053`, `REQ-FIL-025`, `REQ-FIL-027`, `REQ-FIL-045`, `REQ-TRK-003`, `REQ-TRK-005`, `REQ-TRK-008`, `REQ-TRK-015`, `REQ-TRK-016`, `REQ-TRK-022`, `REQ-TRK-023`, `REQ-TRK-028`, `REQ-TRK-033`, `REQ-TRK-034`, `REQ-TRK-039`, `REQ-TRK-045`, `REQ-TRK-046`, `REQ-TRK-049`, `REQ-TRK-051`, `REQ-TRK-053`, `REQ-TRK-058`, `REQ-TRK-059`, `REQ-TRK-063`, `REQ-TRK-064`, `REQ-TRK-079`, `REQ-TRK-091`, `REQ-TRK-093`, `REQ-TRK-094`, `REQ-TRK-095`, `REQ-TRK-096`, `REQ-TRK-099`, `REQ-TRK-109` | `TrackerService.java`, `WorkoutPostProcessingCoordinator.kt`, `WorkoutPostProcessingService.kt`, `WorkoutPostProcessingNotificationManager.kt`, `RawSidecarFinalizationHandle.kt`, `StoppingWorkoutStateCoordinator.kt`, `TrainingApplication.java`, `SYS-INT-004`, `SYS-VRF-005` |
| `SYSREQ-TRK-006` | Real-Time Alerts & Cockpit Feedback | `REQ-CON-013`, `REQ-CON-014`, `REQ-CON-015`, `REQ-CON-016`, `REQ-CON-021`, `REQ-CON-022`, `REQ-CON-028`, `REQ-CON-034`, `REQ-CON-056`, `REQ-CON-059`, `REQ-CON-077`, `REQ-FIL-031`, `REQ-FIL-044`, `REQ-FIL-047`, `REQ-FIL-049`, `REQ-FIL-050`, `REQ-FIL-052`, `REQ-FIL-053`, `REQ-FIL-056`, `REQ-FIL-057`, `REQ-FIL-059`, `REQ-FIL-061`, `REQ-FIL-062`, `REQ-FIL-068`, `REQ-FIL-073`, `REQ-FIL-079`, `REQ-FIL-080`, `REQ-FIL-087`, `REQ-FIL-089`, `REQ-GEO-001`, `REQ-GEO-002`, `REQ-MAP-028`, `REQ-MAP-031`, `REQ-MAP-086`, `REQ-NAV-043`, `REQ-NAV-056`, `REQ-RAD-005`, `REQ-SEN-043`, `REQ-TRK-018`, `REQ-TRK-019`, `REQ-TRK-020`, `REQ-TRK-021`, `REQ-TRK-027`, `REQ-TRK-035`, `REQ-TRK-038`, `REQ-TRK-040`, `REQ-TRK-043`, `REQ-TRK-044`, `REQ-TRK-054`, `REQ-TRK-060`, `REQ-TRK-061`, `REQ-TRK-062`, `REQ-TRK-065`, `REQ-TRK-067`, `REQ-TRK-068`, `REQ-TRK-070`, `REQ-TRK-073`, `REQ-TRK-081`, `REQ-TRK-082`, `REQ-TRK-084`, `REQ-TRK-085`, `REQ-TRK-086`, `REQ-TRK-087`, `REQ-TRK-089`, `REQ-TRK-097`, `REQ-TRK-098`, `REQ-TRK-100`, `REQ-TRK-101`, `REQ-TRK-102`, `REQ-TRK-105`, `REQ-TRK-107`, `REQ-TRK-108` | `SensorGridScreen.kt`, `RadarEdgeOverlay.kt`, `RadarOverlayMath.kt`, `RadarDisplayDropoutHoldSession.kt`, `RadarTopDownVehicleMarker.kt`, `RadarLateralStabilizer.kt`, `RadarAlertManager.kt`, `LocaleNumberParser.kt`, `SYS-INT-004`, `SYS-VRF-006` |
| `SYSREQ-TRK-007` | Bidirectional Radar & Light Actuation | `REQ-CON-035`, `REQ-CON-043`, `REQ-CON-046`, `REQ-CON-047`, `REQ-CON-048`, `REQ-CON-055`, `REQ-CON-056`, `REQ-CON-059`, `REQ-CON-065`, `REQ-CON-072`, `REQ-CON-077`, `REQ-RAD-005`, `REQ-TRK-064` | `RadarLightController.kt`, `RearVueSystemSettingsCodec.kt`, `RearVueSystemSettingsSession.kt`, `RadarHardwareCapabilityStore.kt`, `RadarLightEditDeviceExtras.kt`, `SmartBrakeLightDetector.kt`, `ANTBikeLightDevice.kt`, `SYS-INT-001`, `SYS-INT-002`, `SYS-INT-004`, `SYS-VRF-009` |
| `SYSREQ-TRK-008` | Barometer, EKF & Climb/Segment Fusion | `REQ-CLM-008`, `REQ-CLM-009`, `REQ-CLM-010`, `REQ-CLM-011`, `REQ-CLM-012`, `REQ-CON-017`, `REQ-FIL-003`, `REQ-FIL-004`, `REQ-FIL-006`, `REQ-FIL-016`, `REQ-FIL-018`, `REQ-FIL-020`, `REQ-FIL-021`, `REQ-FIL-022`, `REQ-FIL-024`, `REQ-FIL-026`, `REQ-FIL-033`, `REQ-FIL-037`, `REQ-FIL-040`, `REQ-FIL-048`, `REQ-FIL-051`, `REQ-FIL-054`, `REQ-FIL-058`, `REQ-FIL-060`, `REQ-FIL-063`, `REQ-FIL-064`, `REQ-FIL-065`, `REQ-FIL-066`, `REQ-FIL-072`, `REQ-FIL-076`, `REQ-FIL-077`, `REQ-FIL-078`, `REQ-FIL-092`, `REQ-FIL-093`, `REQ-FIL-094`, `REQ-MAP-027`, `REQ-MAP-055`, `REQ-MAP-061`, `REQ-MAP-064`, `REQ-MAP-065`, `REQ-MAP-066`, `REQ-MAP-067`, `REQ-MAP-080`, `REQ-SEN-025`, `REQ-SEN-026`, `REQ-TRK-047`, `REQ-TRK-057`, `REQ-TRK-101`, `REQ-TRK-106` | `KinematicAltitudeSlopeEkf.kt`, `ExtendedRtsAltitudeSlopeSmoother.kt`, `PhoneRawBaroSidecarExtractor.kt`, `ErtsDemReferenceResolver.kt`, `ClimbDetector.kt`, `LiveClimbsRepository.kt`, `LiveSegmentsRepository.kt`, `SYS-INT-003`, `SYS-INT-004`, `SYS-INT-006`, `SYS-VRF-009` |
| `SYSREQ-TRK-009` | Map Route Following & Turn Audio Nav | `REQ-GEO-001`, `REQ-GEO-002`, `REQ-GEO-003`, `REQ-MAP-003`, `REQ-MAP-004`, `REQ-MAP-005`, `REQ-MAP-008`, `REQ-MAP-009`, `REQ-MAP-022`, `REQ-MAP-023`, `REQ-MAP-024`, `REQ-MAP-025`, `REQ-MAP-026`, `REQ-MAP-028`, `REQ-MAP-029`, `REQ-MAP-031`, `REQ-MAP-033`, `REQ-MAP-034`, `REQ-MAP-038`, `REQ-MAP-039`, `REQ-MAP-041`, `REQ-MAP-042`, `REQ-MAP-044`, `REQ-MAP-045`, `REQ-MAP-046`, `REQ-MAP-047`, `REQ-MAP-048`, `REQ-MAP-049`, `REQ-MAP-050`, `REQ-MAP-052`, `REQ-MAP-053`, `REQ-MAP-054`, `REQ-MAP-055`, `REQ-MAP-071`, `REQ-MAP-072`, `REQ-MAP-073`, `REQ-MAP-074`, `REQ-MAP-078`, `REQ-MAP-081`, `REQ-MAP-082`, `REQ-MAP-083`, `REQ-MAP-084`, `REQ-MAP-085`, `REQ-MAP-086`, `REQ-MAP-087`, `REQ-NAV-043`, `REQ-NAV-056`, `REQ-TRK-104` | `GeoMath.kt`, `GpxRouteImporter.kt`, `TurnByTurnNavigationEngine.kt`, `NavigationAudioAlertManager.kt`, `SYS-INT-003`, `SYS-INT-004`, `SYS-VRF-009` |
| `SYSREQ-TRK-010` | Smartphone IMU, Carriage, Cadence & Indirect TPMS | `REQ-EXP-045`, `REQ-EXP-046`, `REQ-EXP-047`, `REQ-EXP-052`, `REQ-EXP-053`, `REQ-EXP-054`, `REQ-FIL-010`, `REQ-FIL-028`, `REQ-FIL-029`, `REQ-FIL-030`, `REQ-FIL-031`, `REQ-FIL-034`, `REQ-FIL-035`, `REQ-FIL-036`, `REQ-FIL-039`, `REQ-FIL-041`, `REQ-FIL-042`, `REQ-FIL-043`, `REQ-FIL-044`, `REQ-FIL-046`, `REQ-FIL-047`, `REQ-FIL-049`, `REQ-FIL-050`, `REQ-FIL-052`, `REQ-FIL-053`, `REQ-FIL-055`, `REQ-FIL-056`, `REQ-FIL-057`, `REQ-FIL-059`, `REQ-FIL-061`, `REQ-FIL-062`, `REQ-FIL-064`, `REQ-FIL-065`, `REQ-FIL-066`, `REQ-FIL-067`, `REQ-FIL-068`, `REQ-FIL-069`, `REQ-FIL-070`, `REQ-FIL-071`, `REQ-FIL-072`, `REQ-FIL-073`, `REQ-FIL-074`, `REQ-FIL-075`, `REQ-FIL-077`, `REQ-FIL-078`, `REQ-FIL-079`, `REQ-FIL-080`, `REQ-FIL-081`, `REQ-FIL-082`, `REQ-FIL-083`, `REQ-FIL-084`, `REQ-FIL-085`, `REQ-FIL-086`, `REQ-FIL-087`, `REQ-FIL-088`, `REQ-FIL-089`, `REQ-FIL-090`, `REQ-FIL-091`, `REQ-SEN-028`, `REQ-SEN-029`, `REQ-SEN-030`, `REQ-SEN-031`, `REQ-SEN-032`, `REQ-SEN-033`, `REQ-SEN-034`, `REQ-SEN-036`, `REQ-SEN-037`, `REQ-SEN-038`, `REQ-SEN-039`, `REQ-SEN-040`, `REQ-SEN-041`, `REQ-SEN-044`, `REQ-SEN-047`, `REQ-TRK-050`, `REQ-TRK-077`, `REQ-TRK-100`, `REQ-TRK-105` | `AttFusedDevice.kt`, `RadarPoseTrailBuffer.kt`, `CanopyHeadingRecoveryHelper.kt`, `SmartphoneGroundContactBalanceEstimator.kt`, `PhoneCarriageClassifier.kt`, `SmartphoneRawTelemetryRecorder.kt`, `SmartphoneRawSensorCapture.kt`, `PhoneRawSidecarRecovery.kt`, `PhoneRawTelemetryReader.kt`, `ImuCadenceDsp.kt`, `SmartphoneImuCadenceEstimator.kt`, `KinematicSportTypeDiscriminator.kt`, `PolarLiveRunningCadenceEstimator.kt`, `ImpactGatedAttitudeEstimator.kt`, `PocketWalkingPdrEstimator.kt`, `RawSidecarPdrRtsRefiner.kt`, `TridiagonalHuberRtsSolver.kt`, `QuaternionGyroProjector.kt`, `IndirectTpmsEstimator.kt`, `DualWheelTpmsEstimator.kt`, `ItpmsSessionCoordinator.kt`, `WheelDistanceSynchronizer.kt`, `ItpmsLocationBridge.kt`, `ItpmsCalibrationCarryOverStore.kt`, `FootPodCalibrator.kt`, `RawFootPodDistanceProvider.kt`, `FootPodCalibrationSessionCoordinator.kt`, `FootPodPostWorkoutCalibrator.kt`, `FootPodCalibrationStore.kt`, `FootPodCalibrationHistoryChart.kt`, `FootPodCalibrationSection.kt`, `FootPodSpeedFreshnessTracker.kt`, `AttFusedFootPodCoordinator.kt`, `ErtsFootPodOdometryHelper.kt`, `WorldYawRateLatchIntegrator.kt`, `SYS-INT-004`, `SYS-INT-006`, `SYS-VRF-009` |
| `SYSREQ-TRK-011` | Swimming Telemetry & Lap Adjust | `REQ-DAT-017`, `REQ-TRK-084` | `SwimWorkoutAdjustCard.kt`, `SwimmingSection.kt`, `PolarVeritySenseOfflineController.kt`, `FitFileWriter.kt`, `SYS-INT-001`, `SYS-INT-006`, `SYS-VRF-009` |
| `SYSREQ-TRK-012` | Live HRV & DFA Alpha-1 Thresholds | `REQ-CON-076`, `REQ-SEN-046`, `REQ-TRK-060`, `REQ-TRK-061`, `REQ-TRK-067`, `REQ-TRK-072`, `REQ-TRK-082`, `REQ-TRK-085` | `ANTHeartRateDevice.java`, `DfaCalculator.kt`, `HrvRollingEngine.kt`, `HRVMetricsDevice.kt`, `PolarOnlineStreamingBridge.kt`, `PolarPpiStreamProcessor.kt`, `HrvSignalQualityAnalyzer.kt`, `HrvThresholdEstimator.kt`, `SYS-INT-001`, `SYS-INT-004`, `SYS-INT-006`, `SYS-VRF-009` |
| `SYSREQ-TRK-013` | Process-Death Session Recovery | `REQ-TRK-005`, `REQ-TRK-018`, `REQ-TRK-026`, `REQ-TRK-031`, `REQ-TRK-033`, `REQ-TRK-036`, `REQ-TRK-078`, `REQ-TRK-080`, `REQ-TRK-095` | `TrackerService.java`, `StartOrResumeDialog.kt`, `WorkoutSamplesDatabaseManager.java`, `SYS-INT-004`, `SYS-INT-006`, `SYS-VRF-009` |

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-11-16 | AI Agent | `ATT-6142` | Prior system specification baseline. |
| `1.1.0` | 2026-11-17 | AI Agent (`ATT-8164`) | `ATT-8164` | Standardized `DOC-SYS-TRK` header, bumped version, reset status to `Reviewed` (`Pending PO Sign-Off`). |
| `1.2.0` | 2026-11-18 | AI Agent (`ATT-8201`) | `ATT-8201` | Added `SYSREQ-TRK-007` through `SYSREQ-TRK-013` (bidirectional radar/light actuation, barometer/EKF/climbs, GPX/audio nav, smartphone IMU/iTPMS, swimming, HRV/DFA alpha-1, 3-tier recovery) and updated matrices. |
| `1.2.1` | 2026-11-18 | AI Agent (`ATT-8201`) | `ATT-8201` | Cold Stage 6 heal: added `Sensor.TYPE_LIGHT` to `SYSREQ-TRK-007`, synchronized §3/§4 `REQ-*` links for `SYSREQ-TRK-001..006`, and updated pre-split shard references to `req_tracking_cockpit_part1/2.md`. |
| `1.2.2` | 2026-11-18 | AI Agent (`ATT-8890`, `--as agent1`) | `ATT-8890` | Updated `SYSREQ-TRK-010` for opportunistically gated `Sensor.TYPE_STEP_DETECTOR`, `PhoneCarriageMode`, `PhoneCarriageClassifier`, `SensorType.ACTIVITY_AND_CARRIAGE_MODE`, and adaptive EKF/ERTS filtering; added `REQ-FIL-028` to `SYSREQ-TRK-003`/`004`/`010` and `REQ-FIL-027` parity in §3/§4. |
| `1.2.3` | 2026-11-18 | AI Agent (`ATT-8895`, `--as agent1`) | `ATT-8895` | Updated `SYSREQ-TRK-010` for carriage-classified cycling/running smartphone IMU cadence (`ImuCadenceDsp.kt`, `SmartphoneImuCadenceEstimator.kt`, `PolarLiveRunningCadenceEstimator.kt`, `MySensorManager.java`, `DeviceType.java`), added `REQ-FIL-029` to `SYSREQ-TRK-001`/`003`/`010`, and synchronized §3/§4 parity. |
| `1.2.4` | 2026-11-19 | AI Agent (`ATT-8891`, `--as agent1`) | `ATT-8891` | Updated `SYSREQ-TRK-010` for kinematic `BSportType` discrimination and stop-filtered moving-speed identity (`KinematicSportTypeDiscriminator.kt`), added `REQ-FIL-030` to `SYSREQ-TRK-003`/`004`/`010`, and synchronized §3/§4 parity. |
| `1.2.5` | 2026-11-19 | AI Agent (`ATT-8917`, `--as agent1`) | `ATT-8917` | Updated `SYSREQ-TRK-010` for multisport transition detection, retroactive dismount/mount anchoring & automatic named laps (`MultisportTransitionDetector.kt`, `MultisportTransitionBridge.kt`, `MultisportLapCoordinator.kt`), added `REQ-FIL-031` to `SYSREQ-TRK-003`/`006`/`010`, and synchronized §3/§4 parity. |
| `1.2.6` | 2026-11-19 | AI Agent (`ATT-9064`, `--as agent1`) | `ATT-9064` | Linked `REQ-FIL-032` (`ErtsPostWorkoutRecomputer.kt`, `ExtendedRtsOdometrySmoother.kt`, `UnicycleOdometryEkf.kt`) under `SYSREQ-TRK-003` and `SYSREQ-TRK-004` in §3/§4 parity. |
| `1.2.7` | 2026-11-19 | AI Agent (`ATT-9063`, `--as agent1`) | `ATT-9063` | Linked `REQ-FIL-033` (`ExtendedRtsAltitudeSlopeSmoother.kt`, `BarometricAltitudeFilter.kt`, `ErtsPostWorkoutRecomputer.kt`) under `SYSREQ-TRK-003` and `SYSREQ-TRK-004` in §3/§4 parity. |
| `1.2.8` | 2026-11-20 | AI Agent (`ATT-9062`, `--as agent1`) | `ATT-9062` | Linked `REQ-FIL-034` (`PhoneCarriageClassifier.kt`, retired legacy SpeedAndLocationDevice_ATTFused) under `SYSREQ-TRK-003`, `SYSREQ-TRK-004`, and `SYSREQ-TRK-010` in §3/§4 parity. |
| `1.2.9` | 2026-11-20 | AI Agent (`ATT-9157`, `--as agent1`) | `ATT-9157` | Linked `REQ-FIL-035` (`PhoneCarriageClassifier.kt`) under `SYSREQ-TRK-003`, `SYSREQ-TRK-004`, and `SYSREQ-TRK-010` in §3/§4 parity. |
| `1.2.10` | 2026-11-20 | AI Agent (`ATT-9158`, `--as agent1`) | `ATT-9158` | Linked `REQ-FIL-036` (retired legacy SpeedAndLocationDevice_ATTFused, `SpeedAndLocationDevice.java`, `UnicycleOdometryEkf.kt`, `ExtendedRtsOdometrySmoother.kt`, `ErtsPostWorkoutRecomputer.kt`) under `SYSREQ-TRK-003`, `SYSREQ-TRK-004`, and `SYSREQ-TRK-010` in §3/§4 parity. |
| `1.2.11` | 2026-11-20 | AI Agent (`ATT-9156`, `--as agent1`) | `ATT-9156` | Linked `REQ-FIL-037` (`KinematicAltitudeSlopeEkf.kt`, retired legacy AltitudeAndSlopeDevice_ATTFused) under `SYSREQ-TRK-003`, `SYSREQ-TRK-004`, and `SYSREQ-TRK-008` in §3/§4 parity. |
| `1.2.12` | 2026-11-20 | AI Agent (`ATT-8422`, `--as agent1`) | `ATT-8422` | Linked `REQ-SEN-033` (`EditDeviceDialog.kt`, `EditDeviceViewModel.kt`, `EquipmentRepository.kt`, `WheelCircumferenceHistoryChart.kt`) under `SYSREQ-TRK-001` and `SYSREQ-TRK-010` in §3/§4 parity. |
| `1.2.13` | 2026-11-20 | Lane B Author (`ATT-9176`, `--as agent1`) | `ATT-9176` | Refined `SYSREQ-TRK-012` and linked `REQ-HRV-051` (`PolarOnlineStreamingBridge.kt`, `PolarPpiStreamProcessor.kt`, `HrvRollingEngine.kt`, `TrackerService.java`) for Polar Verity Sense optical PPI streaming & workout DFA alpha-1 isolation. |
| `1.2.14` | 2026-11-20 | AI Agent (`ATT-8421`, `--as agent1`) | `ATT-8421` | Linked `REQ-SEN-034` (`BANALServiceRepository.kt`, `DeviceDataRepository.kt`) under `SYSREQ-TRK-004` and `SYSREQ-TRK-010` in §3/§4 parity. |
| `1.2.16` | 2026-11-20 | Lane B2 Author (`ATT-9161`, `--as agent1`) | `ATT-9161` | Linked `REQ-CON-053` (`PolarOnlineStreamingBridge.kt`) under `SYSREQ-TRK-001` and `SYSREQ-TRK-002` in §3/§4 parity for atomic 4-stream start guards & PMD `ERROR_ALREADY_IN_STATE` recovery (`Rule 81`). |
| `1.2.16` | 2026-11-20 | Lane B2 Author (`ATT-9161`, `--as agent1`) | `ATT-9161` | Grounded new `PolarPmdStreamCoordinator.kt` under `SYSREQ-TRK-002` in §4 after Stage 4 construction (`Rule 81`). |
| `1.2.17` | 2026-11-20 | Lane B Author (`ATT-9155`, `--as agent1`) | `ATT-9155` | Linked `REQ-CON-054` and grounded `BleHrmSilentConnectionWatchdog.kt` / `BTLEHeartRateDevice.java` under `SYSREQ-TRK-001`/`SYSREQ-TRK-002` in §3/§4 parity (`Rule 81`). |
| `1.2.18` | 2026-11-20 | Lane A Author (`ATT-9154`, `--as agent1`) | `ATT-9154` | Refined `SYSREQ-TRK-005` for post-workout `FOREGROUND_SERVICE_TYPE_SHORT_SERVICE` execution (zero new manifest permissions) and linked `REQ-TRK-091` in §3/§4 (`Rule 81`: new `.kt` filenames deferred until Stage 4). |
| `1.2.19` | 2026-11-20 | Lane B Author (`ATT-9175`, `--as agent1`) | `ATT-9175` | Linked `REQ-SET-120` and grounded `PolarOfflineGattCoordinator.kt` under `SYSREQ-TRK-002` in §3/§4 parity (`Rule 81`). |
| `1.2.20` | 2026-11-21 | Lane B Author (`ATT-9347`, `--as agent1`) | `ATT-9347` | Linked `REQ-FIL-039` (`PhoneCarriageClassifier.kt`) under `SYSREQ-TRK-003`, `SYSREQ-TRK-004`, and `SYSREQ-TRK-010` in §3/§4 parity. |
| `1.2.21` | 2026-11-21 | Lane B Author (`ATT-9348`, `--as agent1`) | `ATT-9348` | Linked `REQ-EXP-045` (`SmartphoneRawTelemetryRecorder.kt`, `PhoneRawSidecarRecovery.kt`, `PhoneRawTelemetryReader.kt`) under `SYSREQ-TRK-010` in §3/§4 parity. |
| `1.2.22` | 2026-11-21 | Lane B Author (`ATT-9349`, `--as agent1`) | `ATT-9349` | Linked `REQ-EXP-046` (pure-JVM offline simulation replay over `PhoneRawTelemetryReader.kt` & `PolarRawTelemetryReader.kt`) under `SYSREQ-TRK-010` in §3/§4 parity. |
| `1.2.23` | 2026-11-21 | Single-Lane Author (`ATT-9243`, `--as agent1`) | `ATT-9243` | Linked `REQ-SET-123` and grounded `DeviceSearchPeriodicRetryCoordinator.kt` under `SYSREQ-TRK-002` in §3/§4 parity (`Rule 81`). |
| `1.2.24` | 2026-11-22 | Lane 1 Author (`ATT-8129`, `--as agent1`) | `ATT-8129` | Updated `SYSREQ-TRK-013` code grounding after removing legacy `StartOrResumeInterface` in favor of pure Compose `StartOrResumeAlertDialog` (`StartOrResumeDialog.kt`, `MainActivityWithNavigation.kt`). |
| `1.2.26` | 2026-11-23 | Lane 2 Author (`ATT-9612`, `--as agent1`) | `ATT-9612` | Linked `REQ-SET-129` under `SYSREQ-TRK-002` in §3/§4 parity for linearizable `PolarOnlineStreamingBridge` yield quiescence and disconnect-recovering `PolarOfflineGattCoordinator` connection arbitration (`Rule 8.7`). |
| `1.2.27` | 2026-11-23 | Sprint Coordinator (`ATT-9657`) | `ATT-9657` | Tier-2 SYSREQ traceability reconciliation: linked `REQ-EXP-047` (`ATT-9604`) under `SYSREQ-TRK-010` in §3/§4 parity. |
| `1.2.28` | 2026-11-23 | Lane 2 Author (`ATT-8991`, `--as agent1`) | `ATT-8991` | Linked `REQ-CON-057` under `SYSREQ-TRK-001` in §3/§4 parity for capability-gated Polar Live-IMU HRM source selection & `BIKE_POWER` slope/VAM cleanup (`Rule 8.7`: new helper filename deferred until Stage 4). |
| `1.2.29` | 2026-11-23 | Lane 2 Author (`ATT-8991`, `--as agent1`) | `ATT-8991` | Grounded `HrmSensorCapabilityHelper.kt` under `SYSREQ-TRK-001` in §4 after Stage 4 construction (`Rule 8.7`). |
| `1.2.30` | 2026-11-24 | Lane 2 Author (`ATT-8996`, `--as agent1`) | `ATT-8996` | Linked `REQ-CON-060` under `SYSREQ-TRK-001` in §3/§4 parity for BLE GATT/DIS NUL-byte sanitization & `Devices.db` v15 hygiene (`Rule 8.7`: new helper filename deferred until Stage 4). |
| `1.2.31` | 2026-11-24 | Lane 2 Author (`ATT-8996`, `--as agent1`) | `ATT-8996` | Grounded `BleDisStringSanitizer.kt` under `SYSREQ-TRK-001` in §4 after Stage 4 construction (`Rule 8.7`). |
| `1.2.32` | 2026-11-24 | Lane 2 Author (`ATT-8723`, `--as agent1`) | `ATT-8723` | Linked `REQ-CON-062` and grounded `BleDisReconnectBackfillHelper.kt` under `SYSREQ-TRK-001` in §3/§4 parity (`Rule 8.7`). |
| `1.2.33` | 2026-11-27 | Lane 2 Author (`ATT-9520`, `--as agent1`) | `ATT-9520` | Updated all 13 `SYSREQ-TRK-001`..`SYSREQ-TRK-013` Verification Method fields and §4 matrix to point to real `SYS.4` (`SYS-INT-001`..`006`) and `SYS.5` (`SYS-VRF-001`..`006`, `SYS-VRF-009`) measures instead of doc-lint `SystemLiveTrackingRequirementsContractTest` (`REQ-PRO-140.3`). |
| `1.2.34` | 2026-12-01 | Lane 2 Author (`ATT-9948`, `--as agent1`) | `ATT-9948` | Linked `REQ-SEN-036` under `SYSREQ-TRK-004` and `SYSREQ-TRK-010` in §3/§4 parity for calibration-gated iTPMS warning suppression & silent-learning baseline reset (`Rule 8.7`: new coordinator filename deferred until Stage 4). |
| `1.2.35` | 2026-12-01 | Lane 2 Author (`ATT-9948`, `--as agent1`) | `ATT-9948` | Grounded `ItpmsSessionCoordinator.kt` under `SYSREQ-TRK-010` in §4 after Stage 4 construction (`Rule 8.7`). |
| `1.2.36` | 2026-12-01 | Lane 2 Author (`ATT-9949`, `--as agent1`) | `ATT-9949` | Linked `REQ-SEN-037` under `SYSREQ-TRK-004` and `SYSREQ-TRK-010` in §3/§4 parity for `DualWheelTpmsEstimator` async delta conservation, quantization-safe disjoint CUSUM, and safe nullable yaw-rate/GNSS bearing-rate gating (`Rule 8.7`). |
| `1.2.37` | 2026-12-01 | Lane 2 Author (`ATT-9951`, `--as agent1`) | `ATT-9951` | Linked `REQ-SEN-038` under `SYSREQ-TRK-004` and `SYSREQ-TRK-010` in §3/§4 parity for stop-order wheel circumference persistence hardening, abort/Auto-Pause snapshot discard, reactive chart refresh, and centralized high-contrast Front/Rear palette (`Rule 8.7`). |
| `1.2.38` | 2026-12-02 | Lane 3 Author (`ATT-9989`, `--as agent1`) | `ATT-9989` | Linked `REQ-SEN-039` under `SYSREQ-TRK-004` and `SYSREQ-TRK-010` in §3/§4 parity for block-based 95% Student-t CI baseline calibration lock in `IndirectTpmsEstimator.kt` (`Rule 8.7`). |
| `1.2.39` | 2026-12-02 | Lane 2 Author (`ATT-9970`, `--as agent1`) | `ATT-9970` | Linked `REQ-FIL-067` under `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, and `SYSREQ-TRK-010` in §3/§4 parity and grounded `SmartphoneRunningDynamicsEstimator.kt`, `SmartphoneRunningDynamicsDsp.kt`, and `AttFusedRunningDynamicsController.kt` for 100 Hz `ACC+ROTVEC` smartphone hip-belt Running Dynamics (`Rule 8.7`). |
| `1.2.40` | 2026-12-03 | Lane 3 Author (`ATT-10034`, `--as agent1`) | `ATT-10034` | Linked `REQ-SEN-040` under `SYSREQ-TRK-004` and `SYSREQ-TRK-010` in §3/§4 parity for event-driven raw-GNSS iTPMS calibration, anchor-holding, wheel-capable `BIKE_POWER` inclusion, and multi-bike resolution (`Rule 8.7`: new helper `.kt` filenames deferred until Stage 4). |
| `1.2.41` | 2026-12-03 | Lane 3 Author (`ATT-10034`, `--as agent1`) | `ATT-10034` | Grounded `WheelDistanceSynchronizer.kt` and `ItpmsLocationBridge.kt` under `SYSREQ-TRK-010` in §3/§4 after Stage 4 construction (`Rule 8.7`). |
| `1.2.42` | 2026-12-04 | Lane 3 Author (`ATT-10035`, `--as agent1`) | `ATT-10035` | Linked `REQ-SEN-041` under `SYSREQ-TRK-004` and `SYSREQ-TRK-010` in §3/§4 parity for cross-ride partial iTPMS calibration block carry-over (`Rule 8.7`: new store `.kt` filename deferred until Stage 4). |
| `1.2.43` | 2026-12-04 | Lane 3 Author (`ATT-10035`, `--as agent1`) | `ATT-10035` | Grounded `ItpmsCalibrationCarryOverStore.kt` under `SYSREQ-TRK-010` in §4 after Stage 4 construction (`Rule 8.7`). |
| `1.2.44` | 2026-12-06 | Lane 2 Author (`ATT-10148`, `--as agent1`) | `ATT-10148` | Linked `REQ-TRK-101` under `SYSREQ-TRK-006` and `SYSREQ-TRK-008` in §3/§4 parity for live cockpit input resilience, locale decimal parsing, null-altitude route fallback, and `DYNAMIC_ZONE` capability parity (`Rule 8.7`: new helper `.kt` filename deferred until Stage 4). |
| `1.2.45` | 2026-12-06 | Lane 2 Author (`ATT-10148`, `--as agent1`) | `ATT-10148` | Grounded `LocaleNumberParser.kt` under `SYSREQ-TRK-006` in §4 after Stage 4 construction (`Rule 8.7`). |
| `1.2.46` | 2026-12-06 | Lane 1 Author (`ATT-10168`, `--as agent1`) | `ATT-10168` | Updated `SYSREQ-TRK-005` to `FOREGROUND_SERVICE_TYPE_LOCATION` + `FOREGROUND_SERVICE_TYPE_SHORT_SERVICE` (removing dead `FOREGROUND_SERVICE_TYPE_HEALTH` for Play permission minimization, `REQ-TRK-022`). |
| `2.0.0` | 2026-12-07 | Lane 1 Author (`ATT-9521`, `--as agent1`) | `ATT-9521` | Rewrote all 13 `SYSREQ-TRK-*` statements pure black-box (eliminating internal class/executor/constant leaks), added upward `STK-*` stakeholder traces (`DOC-SYS-STK`) and `SYS.2 BP3` Analysis (Feasibility, Risk, Interdependencies), reconciled `<= 500 ms` safety alert latency (`SYSREQ-TRK-006`), and synchronized §4 matrix 1:1 with semantically pruned reverse links (`SYSREQ-TRK-004`: `192 -> 20` REQs; `0` mismatches; Finding `C-07`). |
| `2.0.1` | 2026-12-08 | Lane 2 Author (`ATT-10322`, `--as agent1`) | `ATT-10322` | Linked `REQ-SEN-042` (`BTLEBikeDevice.java`, `BTLEBikePowerDevice.java`, `CscRevolutionTracker.kt`) under `SYSREQ-TRK-002` in §4 parity for incremental BLE wheel distance continuity across mid-workout GATT disconnects. |
| `2.0.2` | 2026-12-08 | Lane 3 Author (`ATT-10321`, `--as agent1`) | `ATT-10321` | Linked `REQ-FIL-076` under `SYSREQ-TRK-003` and `SYSREQ-TRK-008` in §4 parity (`MslAltitudeResolver.kt`, `Egm96GeoidModel.kt`, `ExtendedRtsAltitudeSlopeSmoother.kt`, `ExtendedRtsOdometrySmoother.kt`). |
| `2.0.3` | 2026-12-09 | Lane 3 Author (`ATT-10114`, `--as agent1`) | `ATT-10114` | Linked `REQ-TRK-102` under `SYSREQ-TRK-003`, `SYSREQ-TRK-004`, and `SYSREQ-TRK-006` in §4 parity (`MySensor.java`, `MyAccumulatorSensor.java`, `FilterManager.kt`, `TimedMovingAverageFilter.kt`, `SpeedAndLocationDevice.java`). |
| `2.0.4` | 2026-12-09 | Lane 3 Author (`ATT-10293`, `--as agent1`) | `ATT-10293` | Linked `REQ-FIL-077` under `SYSREQ-TRK-003`, `SYSREQ-TRK-008`, and `SYSREQ-TRK-010` in §4 parity (`ExtendedRtsOdometrySmoother.kt`, `ExtendedRtsAltitudeSlopeSmoother.kt`). |
| `2.0.5` | 2026-12-09 | Lane 3 Author (`ATT-10294`, `--as agent1`) | `ATT-10294` | Linked `REQ-FIL-078` under `SYSREQ-TRK-003`, `SYSREQ-TRK-008`, and `SYSREQ-TRK-010` in §4 parity (`Rule 8.7`: new helper `.kt` filename deferred until Stage 4). |
| `2.0.6` | 2026-12-09 | Lane 3 Author (`ATT-10294`, `--as agent1`) | `ATT-10294` | Grounded created `CanopyHeadingRecoveryHelper.kt` under `SYSREQ-TRK-010` in §4 (`Rule 8.7`). |
| `2.0.7` | 2026-12-10 | Lane 1 Author (`ATT-10361`, `--as agent1`) | `ATT-10361` | Linked `REQ-FIL-079` (`SmartphoneRunningDynamicsEstimator.kt`, `SmartphoneRunningDynamicsDsp.kt`, `PolarH10RunningDynamicsEstimator.kt`, `PhoneCarriageClassifier.kt`, `PhoneCarriageModeScorer.kt`) under `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, and `SYSREQ-TRK-010` in §4 parity. |
| `2.0.8` | 2026-12-10 | Lane 1 Author (`ATT-10360`, `--as agent1`) | `ATT-10360` | Linked `REQ-FIL-080` under `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, and `SYSREQ-TRK-010` in §4 parity (`Rule 8.7`: new helper `.kt` filename deferred until Stage 4). |
| `2.0.9` | 2026-12-10 | Lane 1 Author (`ATT-10360`, `--as agent1`) | `ATT-10360` | Grounded created `SmartphoneGroundContactBalanceEstimator.kt` under `SYSREQ-TRK-010` in §4 (`Rule 8.7`). |
| `2.0.10` | 2026-12-10 | Lane 1 Author (`ATT-10433`, `--as agent1`) | `ATT-10433` | Linked `REQ-CON-070` under `SYSREQ-TRK-001` and `SYSREQ-TRK-002` in §4 parity (`Rule 8.7`: new helper `.kt` filenames deferred until Stage 4). |
| `2.0.11` | 2026-12-10 | Lane 1 Author (`ATT-10433`, `--as agent1`) | `ATT-10433` | Grounded Stage 4 implementation components `BleScanCoordinator.kt`, `BleAddressTypeStore.kt`, and `BluetoothAdapterStateMonitor.kt` under `SYSREQ-TRK-002` in §4. |
| `2.0.12` | 2026-12-11 | Sprint Coordinator (`ATT-10442`) | `ATT-10442` | Reconciled bidirectional `SYSREQ-TRK-009` $\leftrightarrow$ `REQ-MAP-083` (`ATT-10429`) traceability parity in §4. |
| `2.0.13` | 2026-12-11 | Lane 1 Author (`ATT-10425`, `--as agent1`) | `ATT-10425` | Linked `REQ-CON-071` (`MyBTLEDevice.java`, `BTLERadarDevice.java`, `DeviceManager.java`) under `SYSREQ-TRK-001` and `SYSREQ-TRK-002` in §4 parity. |
| `2.0.14` | 2026-12-11 | Lane 2 Author (`ATT-10423`, `--as agent1`) | `ATT-10423` | Linked `REQ-CON-073` (`BleScanCoordinator.kt`, `PolarSearchPreScanCoordinator.kt`, `PolarOnlineStreamingBridge.kt`, `PolarOfflineGattCoordinator.kt`, `BTSearchForNewDevicesEngine.java`) under `SYSREQ-TRK-001` and `SYSREQ-TRK-002` in §4 parity. |
| `2.0.15` | 2026-12-11 | Lane 3 Author (`ATT-10112`, `--as agent1`) | `ATT-10112` | Linked `REQ-CON-072` under `SYSREQ-TRK-001`, `SYSREQ-TRK-002`, and `SYSREQ-TRK-007` in §4 parity (`Rule 8.7`: new helper `.kt` filename deferred until Stage 4). |
| `2.0.16` | 2026-12-11 | Lane 3 Author (`ATT-10112`, `--as agent1`) | `ATT-10112` | Grounded net-new `BleGattTeardownCoordinator.kt` under `SYSREQ-TRK-002` in §4 once created in Stage 4 (`Rule 8.7`). |
| `2.0.19` | 2026-12-11 | Sprint Coordinator (`ATT-10452`) | `ATT-10116` | Replaced removed legacy barometer and ATT-Fused driver references in §2/§4 with `AttFusedDevice.kt` (`SystemLiveTrackingRequirementsContractTest` parity). |
| `2.0.21` | 2026-12-12 | Lane 3 Author (`ATT-10054`, `--as agent1`) | `ATT-10054` | Linked `REQ-MAP-084` (`EditSportTypeDialog.kt`, `OfflineMapSportStylesSection.kt`, `OfflineMapsScreen.kt`, `OfflineMapsViewModel.kt`, `SportTypeViewModel.kt`) under `SYSREQ-TRK-009` in §4 parity. |
| `2.0.22` | 2026-12-12 | Lane 1 Author (`ATT-10463`, `--as agent1`) | `ATT-10463` | Linked `REQ-FIL-081` (`KinematicDistanceIntegrator.kt`, `AttFusedHorizontalController.kt`) under `SYSREQ-TRK-003`, `SYSREQ-TRK-004`, and `SYSREQ-TRK-010` in §4 parity. |
| `2.0.23` | 2026-12-12 | Lane 3 Author (`ATT-10055`, `--as agent1`) | `ATT-10055` | Linked `REQ-MAP-085` (`BoundedRenderThemePool.kt`, `OfflineOsmPreviewTileCache.kt`, `MapsforgeOfflineTileProvider.kt`, `OfflineMapTileProviderManager.kt`, `OfflineOsmPreviewCanvas.kt`, `PathPreviewMap.kt`) under `SYSREQ-TRK-009` in §4 parity. |
| `2.0.24` | 2026-12-12 | Lane 1 Author (`ATT-10462`, `--as agent1`) | `ATT-10462` | Linked `REQ-FIL-082` under `SYSREQ-TRK-003` and `SYSREQ-TRK-010` in §4 parity (`Rule 8.7`: net-new estimator `.kt` filename deferred until Stage 4). |
| `2.0.27` | 2026-12-12 | Lane 3 Author (`ATT-10471`, `--as agent1`) | `ATT-10471` | Linked `REQ-SEN-043` (`BANALService.java`, `MySensorManager.java`, `TrackerService.java`) under `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, and `SYSREQ-TRK-006` in §4 parity (`Rule 8.7`: zero net-new `.kt` filenames). |
| `2.0.28` | 2026-12-13 | Lane 1 Author (`ATT-10470`, `--as agent1`) | `ATT-10470` | Linked `REQ-CON-076` under `SYSREQ-TRK-001`, `SYSREQ-TRK-002`, and `SYSREQ-TRK-012` in §4 parity for HRM-scoped Morning HRV Check paired-device search (`Rule 8.7`: net-new planner `.kt` filename deferred until Stage 4). |
| `2.0.29` | 2026-12-13 | Lane 1 Author (`ATT-10470`, `--as agent1`) | `ATT-10470` | Grounded Stage 4 `PairedDeviceSearchQueuePlanner.kt` under `SYSREQ-TRK-002` in §4 (`Rule 8.7`). |
| `2.0.30` | 2026-12-13 | Lane 2 Author (`ATT-10461`, `--as agent1`) | `ATT-10461` | Linked `REQ-FIL-083` and grounded net-new `PocketWalkingPdrEstimator.kt` under `SYSREQ-TRK-003` and `SYSREQ-TRK-010` in §4 parity (`Rule 8.7`). |
| `2.0.31` | 2026-12-13 | Lane 3 Author (`ATT-10460`, `--as agent1`) | `ATT-10460` | Linked `REQ-FIL-084` under `SYSREQ-TRK-003` and `SYSREQ-TRK-010` in §4 parity (`Rule 8.7`: net-new refiner/solver `.kt` filenames deferred until Stage 4). |
| `2.0.32` | 2026-12-13 | Lane 3 Author (`ATT-10460`, `--as agent1`) | `ATT-10460` | Grounded created `RawSidecarPdrRtsRefiner.kt` and `TridiagonalHuberRtsSolver.kt` under `SYSREQ-TRK-010` in §2/§4 (`Rule 8.7`). |
| `2.0.33` | 2026-12-13 | Lane 1 Author (`ATT-10477`, `--as agent1`) | `ATT-10477` | Linked `REQ-SEN-044` under `SYSREQ-TRK-001`, `SYSREQ-TRK-004`, and `SYSREQ-TRK-010` in §4 parity (`Rule 8.7`: net-new `.kt` filenames deferred until Stage 4). |
| `2.0.34` | 2026-12-13 | Lane 1 Author (`ATT-10477`, `--as agent1`) | `ATT-10477` | Grounded Stage 4 foot pod auto-calibration components (`FootPodCalibrator.kt`, `RawFootPodDistanceProvider.kt`, `FootPodCalibrationSessionCoordinator.kt`, `FootPodPostWorkoutCalibrator.kt`, `FootPodCalibrationStore.kt`, `FootPodCalibrationHistoryChart.kt`, `FootPodCalibrationSection.kt`) under `SYSREQ-TRK-010` in §4 (`Rule 8.7`). |
| `2.0.35` | 2026-12-14 | Lane 2 Author (`ATT-10490`, `--as agent1`) | `ATT-10490` | Linked `REQ-TRK-104` under `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, and `SYSREQ-TRK-009` in §4 parity (`Rule 8.7`: zero net-new production filenames). |
| `2.0.36` | 2026-12-14 | Lane 2 Author (`ATT-10481`, `--as agent1`) | `ATT-10481` | Linked `REQ-FIL-085` (`DirectedGnssBaselineEstimator.kt`, `ExtendedRtsOdometrySmoother.kt`) under `SYSREQ-TRK-003` and `SYSREQ-TRK-010` in §4 parity (`Rule 8.7`: zero net-new `.kt` filenames). |
| `2.0.37` | 2026-12-14 | Lane 2 Author (`ATT-10478`, `--as agent1`) | `ATT-10478` | Linked `REQ-FIL-086` under `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, and `SYSREQ-TRK-010` in §4 parity (`Rule 8.7`: net-new helper `.kt` filenames deferred until Stage 4). |
| `2.0.38` | 2026-12-14 | Lane 2 Author (`ATT-10478`, `--as agent1`) | `ATT-10478` | Grounded Stage 4 foot-pod EKF/ERTS fusion components (`FootPodSpeedFreshnessTracker.kt`, `AttFusedFootPodCoordinator.kt`, `ErtsFootPodOdometryHelper.kt`) under `SYSREQ-TRK-010` in §4 (`Rule 8.7`). |
| `2.0.39` | 2026-12-14 | Lane 3 Author (`ATT-10482`, `--as agent1`) | `ATT-10482` | Linked `REQ-SEN-045` (`ANTRunSpeedDevice.java`) under `SYSREQ-TRK-001` and `SYSREQ-TRK-003` in §4 parity (`Rule 8.7`: zero net-new production filenames). |
| `2.0.40` | 2026-12-14 | Lane 1 Author (`ATT-10479`, `--as agent1`) | `ATT-10479` | Linked `REQ-SEN-046` (`ANTHeartRateDevice.java`) under `SYSREQ-TRK-001` and `SYSREQ-TRK-012` in §4 parity for ANT+ HRM Page 4 lossless single-packet RF drop (`deltaC == 2`) RR recovery (`Rule 8.7`: zero net-new production filenames). |
| `2.0.41` | 2026-12-14 | Lane 1 Author (`ATT-10547`, `--as agent1`) | `ATT-10547` | Linked `REQ-EXP-056` under `SYSREQ-TRK-001` in §4 parity for opt-in raw cycling radar sidecar capture across BLE V2/V1 and ANT+ (`Rule 8.7`: net-new `.kt` filenames deferred until Stage 4). |
| `2.0.42` | 2026-12-14 | Lane 1 Author (`ATT-10547`, `--as agent1`) | `ATT-10547` | Grounded Stage 4 raw cycling radar sidecar components (`ANTBikeRadarDevice.kt`, `RadarRawTelemetryRecorder.kt`, `RadarRawSidecarRecovery.kt`, `RadarRawTelemetryRow.kt`) under `SYSREQ-TRK-001` in §2/§4 (`Rule 8.7`). |
| `2.0.43` | 2026-12-14 | Lane 2 Author (`ATT-10480`, `--as agent1`) | `ATT-10480` | Linked `REQ-FIL-087` (`SmartphoneRunningDynamicsDsp.kt`, `SmartphoneRunningDynamicsEstimator.kt`) under `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, and `SYSREQ-TRK-010` in §4 parity (`Rule 8.7`: zero net-new `.kt` filenames). |
| `2.0.44` | 2026-12-15 | Lane 2 Author (`ATT-10546`, `--as agent1`) | `ATT-10546` | Linked `REQ-SEN-047` (`FootPodCalibrator.kt`, `PhoneCarriageMode.kt`, `ItpmsLocationBridge.kt`, `FootPodCalibrationSessionCoordinator.kt`, `FootPodPostWorkoutCalibrator.kt`) under `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, and `SYSREQ-TRK-010` in §4 parity (`Rule 8.7`: zero net-new `.kt` filenames). |
| `2.0.45` | 2026-12-15 | Lane 3 Author (`ATT-10548`, `--as agent1`) | `ATT-10548` | Linked `REQ-TRK-105` under `SYSREQ-TRK-006` and `SYSREQ-TRK-010` in §4 parity and grounded Stage 4 components (`RadarPoseTrailBuffer.kt`, `RadarLateralStabilizer.kt`, `RadarTopDownVehicleMarker.kt`) for continuous radar lateral stabilization (`Rule 8.7`). |
| `2.0.46` | 2026-12-15 | Lane 3 Author (`ATT-10545`, `--as agent1`) | `ATT-10545` | Linked `REQ-FIL-088` (`FootPodSpeedFreshnessTracker.kt`, `AttFusedFootPodCoordinator.kt`, `AttFusedHorizontalController.kt`, `ExtendedRtsOdometrySmoother.kt`, `ErtsFootPodOdometryHelper.kt`, `ErtsPostWorkoutRecomputer.kt`) under `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, and `SYSREQ-TRK-010` in §4 parity (`Rule 8.7`: zero net-new `.kt` filenames). |
| `2.0.47` | 2026-12-15 | Lane 3 Author (`ATT-10483`, `--as agent1`) | `ATT-10483` | Linked `REQ-FIL-089` (`SmartphoneGroundContactBalanceEstimator.kt`, `SmartphoneRunningDynamicsDsp.kt`, `SmartphoneRunningDynamicsEstimator.kt`) under `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, and `SYSREQ-TRK-010` in §4 parity (`Rule 8.7`: zero net-new `.kt` filenames). |
| `2.0.48` | 2026-12-16 | Lane 2 Author (`ATT-10566`, `--as agent1`) | `ATT-10566` | Linked `REQ-FIL-090` (`AttFusedCarriageCoordinator.kt`, `ExtendedRtsOdometrySmoother.kt`) under `SYSREQ-TRK-003` and `SYSREQ-TRK-010` in §4 parity (`Rule 8.7`: net-new pure-Kotlin yaw-latch helper `.kt` filename deferred until Stage 4). |
| `2.0.49` | 2026-12-16 | Lane 2 Author (`ATT-10566`, `--as agent1`) | `ATT-10566` | Grounded Stage 4 component `WorldYawRateLatchIntegrator.kt` under `SYSREQ-TRK-010` in §4 (`Rule 8.7`). |
| `2.0.50` | 2026-12-16 | Lane 2 Author (`ATT-10225`, `--as agent1`) | `ATT-10225` | Linked `REQ-MAP-086` (`ReturnNavigationRepository.kt`, `ReturnCorridorSnapper.kt`, `ReturnNavigationState.kt`, `ForkNavigationRepository.kt`, `ElevationAwareEtaCalculator.kt`) under `SYSREQ-TRK-006` and `SYSREQ-TRK-009` in §4 parity (`Rule 8.7`: net-new 9-locale return-navigation string resources deferred until Stage 4). |
| `2.0.51` | 2026-12-16 | Lane 3 Author (`ATT-10232`, `--as agent1`) | `ATT-10232` | Linked `REQ-MAP-087` under `SYSREQ-TRK-009` in §4 parity for offline map preferences hydration, chunked HTTP-200 downloads, non-destructive replace/ZIP/queue safety, redirect allowlisting, cancellation propagation, and Mapsforge FD/polar/theme-cache resilience (`Rule 8.7`: zero net-new production filenames). |
| `2.0.52` | 2026-12-16 | Lane 3 Author (`ATT-10250`, `--as agent1`) | `ATT-10250` | Linked `REQ-CLM-012` under `SYSREQ-TRK-008` in §4 parity for `LiveClimbsRepository` & `WorkoutClimbIngestionCoordinator` hardening (`Rule 8.7`: zero net-new production filenames). |
| `2.0.53` | 2026-12-16 | Lane 1 Author (`ATT-10249`, `--as agent1`) | `ATT-10249` | Linked `REQ-TRK-106` (`LiveSegmentsRepository.kt`) under `SYSREQ-TRK-008` in §4 parity (`Rule 8.7`: zero net-new production filenames). |
| `2.0.54` | 2026-12-16 | Lane 3 Author (`ATT-10630`, `--as agent1`) | `ATT-10630` | Linked `REQ-FIL-091` (`WheelSpeedFreshnessTracker.kt`, `ErtsWheelSpeedSanitizer.kt`, `AttFusedHorizontalController.kt`, `ExtendedRtsOdometrySmoother.kt`) under `SYSREQ-TRK-003` and `SYSREQ-TRK-010` in §4 parity (`Rule 8.7`: zero net-new production filenames). |
| `2.0.56` | 2026-12-17 | Lane 2 Author (`ATT-10606`, `--as agent1`) | `ATT-10606` | Linked `REQ-CON-077` under `SYSREQ-TRK-002`, `SYSREQ-TRK-006`, and `SYSREQ-TRK-007` in §4 parity for RearVue 820 BLE `0x04` hardware threat-flash policy, pause debounce flush & `EditDeviceDialog` UI (`Rule 8.7`: net-new helper `.kt` filenames deferred until Stage 4). |
| `2.0.55` | 2026-12-17 | Lane 2 Author (`ATT-10606`, `--as agent1`) | `ATT-10606` | Grounded Stage 4 components `RearVueSystemSettingsCodec.kt`, `RearVueSystemSettingsSession.kt`, `RadarHardwareCapabilityStore.kt`, and `RadarLightEditDeviceExtras.kt` under `SYSREQ-TRK-007` in §4 (`Rule 8.7`). |
| `2.0.57` | 2026-12-17 | Lane 2 Author (`ATT-10650`, `--as agent1`) | `ATT-10650` | Linked `REQ-FIL-092` (`VerticalSpeedAndSlopeDevice.java`) under `SYSREQ-TRK-003` and `SYSREQ-TRK-008` in §4 parity (`Rule 8.7`: zero net-new production filenames). |
| `2.0.58` | 2026-12-18 | Lane 3 Author (`ATT-10690`, `--as agent1`) | `ATT-10690` | Linked `REQ-CON-078` (`BTLEBikePowerDevice.java`, `BleHrmSilentConnectionWatchdog.kt`) under `SYSREQ-TRK-001` and `SYSREQ-TRK-002` in §4 parity (`Rule 8.7`: net-new watchdog helper `.kt` filename deferred until Stage 4). |
| `2.0.59` | 2026-12-18 | Lane 3 Author (`ATT-10690`, `--as agent1`) | `ATT-10690` | Grounded Stage 4 component `BlePowerStreamWatchdog.kt` under `SYSREQ-TRK-002` in §4 (`Rule 8.7`). |
| `2.0.60` | 2026-12-18 | Lane 1 Author (`ATT-10608`, `--as agent1`) | `ATT-10608` | Linked `REQ-TRK-107` (`RadarDisplayDropoutHoldSession.kt`) under `SYSREQ-TRK-006` in §4 parity (`Rule 8.7`). |
| `2.0.61` | 2026-12-18 | Lane 1 Author (`ATT-10631`, `--as agent1`) | `ATT-10631` | Linked `REQ-TRK-108` (`RadarOverlayMath.kt`, `RadarEdgeOverlay.kt`) under `SYSREQ-TRK-006` in §4 parity (`Rule 8.7`: zero net-new production filenames). |
| `2.0.62` | 2026-12-18 | Lane 3 Author (`ATT-10706`, `--as agent1`) | `ATT-10706` | Linked `REQ-CON-079` (`MyANTDevice.java`, `DeviceManager.java`, `DeviceSearchPeriodicRetryCoordinator.kt`) under `SYSREQ-TRK-001` and `SYSREQ-TRK-002` in §4 parity (`Rule 8.7`: net-new helper `.kt` filename deferred until Stage 4). |
| `2.0.63` | 2026-12-18 | Lane 3 Author (`ATT-10706`, `--as agent1`) | `ATT-10706` | Grounded Stage 4 component `AntAdapterAvailabilityTracker.kt` under `SYSREQ-TRK-002` in §4 (`Rule 8.7`). |
| `2.0.64` | 2026-12-18 | Lane 3 Author (`ATT-10717`, `--as agent1`) | `ATT-10717` | Linked `REQ-CON-080` (`PolarOfflineGattCoordinator.kt`, `BTLEHeartRateDevice.java`) under `SYSREQ-TRK-002` in §4 parity (`Rule 8.7`: net-new helper `.kt` filename deferred until Stage 4). |
| `2.0.65` | 2026-12-18 | Lane 2 Author (`ATT-10705`, `--as agent1`) | `ATT-10705` | Linked `REQ-FIL-093` (`ExtendedRtsAltitudeSlopeSmoother.kt`, `ErtsPostWorkoutRecomputer.kt`, `PhoneCarriageMode.kt`) under `SYSREQ-TRK-003` and `SYSREQ-TRK-008` in §4 parity (`Rule 8.7`: net-new pure-Kotlin sidecar baro helper `.kt` filename deferred until Stage 4). |
| `2.0.66` | 2026-12-18 | Lane 2 Author (`ATT-10705`, `--as agent1`) | `ATT-10705` | Grounded Stage 4 component `PhoneRawBaroSidecarExtractor.kt` alongside `ExtendedRtsAltitudeSlopeSmoother.kt` under `SYSREQ-TRK-008` (`REQ-FIL-093`) in §4 (`Rule 8.7`). |
| `2.0.67` | 2026-12-19 | Lane 3 Author (`ATT-10728`, `--as agent1`) | `ATT-10728` | Linked `REQ-TRK-109` (`TrackerService.java`, `WorkoutPostProcessingCoordinator.kt`, `TrainingApplication.java`) under `SYSREQ-TRK-005` in §4 parity (`Rule 8.7`: net-new helper `.kt` filename deferred until Stage 4). |
| `2.0.68` | 2026-12-19 | Lane 3 Author (`ATT-10728`, `--as agent1`) | `ATT-10728` | Grounded `RawSidecarFinalizationHandle.kt` and `StoppingWorkoutStateCoordinator.kt` under `SYSREQ-TRK-005` alongside `[Verified]` `REQ-TRK-109`. |
| `2.0.69` | 2026-12-19 | Lane 2 Author (`ATT-10729`, `--as agent1`) | `ATT-10729` | Linked `REQ-CON-081` (`PolarOfflineGattCoordinator.kt`, `PolarOnlineStreamingBridge.kt`, `BTLEHeartRateDevice.java`) under `SYSREQ-TRK-002` in §4 parity (`Rule 8.7`: net-new extracted hold coordinator `.kt` filename deferred until Stage 4). |
| `2.0.70` | 2026-12-19 | Lane 3 Author (`ATT-10729`, `--as agent1`) | `ATT-10729` | Grounded `PolarStopCleanupGattHoldCoordinator.kt` under `SYSREQ-TRK-002` in §4 parity (`Rule 8.7`, `REQ-CON-081`). |
| `2.0.71` | 2026-12-19 | Lane 1 Author (`ATT-10623`, `--as agent1`) | `ATT-10623` | Linked `REQ-FIL-094` (`KinematicAltitudeSlopeEkf.kt`, `AttFusedVerticalController.kt`, `ErtsPostWorkoutRecomputer.kt`) under `SYSREQ-TRK-003` and `SYSREQ-TRK-008` in §4 parity (`Rule 8.7`: net-new offline DEM resolver helper filename deferred until Stage 4). |
| `2.0.72` | 2026-12-19 | Lane 1 Author (`ATT-10623`, `--as agent1`) | `ATT-10623` | Grounded Stage 4 component `ErtsDemReferenceResolver.kt` alongside `KinematicAltitudeSlopeEkf.kt` under `SYSREQ-TRK-008` (`REQ-FIL-094`) in §4 (`Rule 8.7`). |
