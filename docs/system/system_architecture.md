# System Architectural Design Specification (ASPICE SYS.3)

**Document ID**: `DOC-SYS-ARC`  
**Version**: 1.3.3  
**ASPICE Process Areas**: SYS.3 (System Architectural Design, BP1–BP6)  
**Parent Epic**: [ATT-6142](https://atrainingtracker.atlassian.net/browse/ATT-6142) / [ATT-8138](https://atrainingtracker.atlassian.net/browse/ATT-8138) / [ATT-9494](https://atrainingtracker.atlassian.net/browse/ATT-9494) (*ASPICE CL2 – System Level & Remediation*)  
**Requirement Reference**: `REQ-PRO-056` (`REQ-PRO-056.1`, `REQ-PRO-056.2`), `REQ-PRO-152` (`REQ-PRO-152.4`)  
**Test Reference**: `TST-PRO-056` (`TST-PRO-056.1`–`TST-PRO-056.4`), `TST-PRO-152` (`TST-PRO-152.4`)  
**Status**: Reviewed  
**Approver**: Rainer Blind (PO)  
**Last-Approved-Baseline**: 2026-KW49 @ 01b17236  
**Working-Tip-State**: Clean  

---

## 1. Executive Summary & Purpose

This document establishes the formal **System Architectural Design (ASPICE SYS.3)** for **aTrainingTracker**. In accordance with ASPICE 4.0 SYS.3 (Base Practices BP1 through BP6), this specification:
1. Decomposes the complete system into bounded, coherent **System Elements** (`SYS-EL-01` through `SYS-EL-05`) spanning mobile device software, wireless sports peripherals, operating system platform services, and external cloud ecosystems (SYS.3 BP1).
2. Defines all internal and external **System Interfaces** (`SYS-IF-01` through `SYS-IF-06`), detailing protocol stacks, data payload schemas, and timing/rate constraints (SYS.3 BP3).
3. Models dynamic system behavior via formal Mermaid sequence diagrams for real-time telemetry processing and post-workout cloud synchronization (SYS.3 BP4).
4. Establishes a 100% complete **System Requirements Allocation Matrix** allocating all 21 system requirements across live tracking and cloud data exchange to designated system elements and interfaces (SYS.3 BP2, BP6).
5. Documents architectural design evaluation against real-time latency, battery efficiency, and privacy invariants (SYS.3 BP5).

---

## 2. System Elements Decomposition (SYS.3 BP1)

The aTrainingTracker system is partitioned into 5 primary System Elements across physical, wireless, OS platform, and cloud boundaries:

| Element ID | System Element Name | Physical Execution Boundary | Primary Roles & Capabilities |
| :--- | :--- | :--- | :--- |
| **`SYS-EL-01`** | **Android Smartphone Host Application** | Android Application Process (`com.atrainingtracker`, debug: `com.atrainingtracker.debug`) | Core mobile runtime containing foreground services (`TrackerService`, `BANALService`), background executors (`mDbExecutor`), local SQLite databases (`WorkoutSummaries.db`, `WorkoutSamples.db`), Jetpack Compose UI cockpit (`SensorGridScreen`, `RadarEdgeOverlay`), and domain viewmodels. |
| **`SYS-EL-02`** | **BLE Peripheral Sports Sensors** | External Wireless Hardware (Bluetooth Low Energy Peripherals) | External physical telemetry & actuation peripherals communicating over Bluetooth Smart GATT: Heart Rate Monitors, Cycling Speed/Cadence, Cycling Power Meters, Running Speed/Cadence, Device Information (`0x180A`), Peripheral Battery (`0x180F`), Garmin Varia Radar & Light Control (`6a4e3200`/`6a4e3202`/`6a4e2f00`), and Polar H10 / Verity Sense PFTP/PMD offline flash & IMU streaming (`0000feee`/`fb005c80`). |
| **`SYS-EL-03`** | **ANT+ Wireless Sensors & Radio IPC** | External ANT+ Hardware & Radio Transceiver Subsystem | External physical sensors transmitting/receiving over 2.4-GHz ANT-FS RF channels, bridged via Android ANT+ Wireless Transport and ANT+ Plugin Service IPC (`com.dsi.ant.plugins.antplus`) delivering Heart Rate, Bike Power, Speed/Cadence, ANT+ Radar (`0x28`, `ANTBikeRadarDevice.kt`), and bidirectional ANT+ Bike Lights (`0x23`, `ANTBikeLightDevice.kt`). |
| **`SYS-EL-04`** | **Android OS Platform Services** | Android System Server & Hardware Abstraction Layer (HAL) | Operating system platform services: Hardware GNSS provider (`LocationManager.GPS_PROVIDER`), Google Play Services Location (`SpeedAndLocationDevice_GoogleFused` via `GoogleApiClient` / `LocationListener`), Google Maps Android SDK v2 (`play-services-maps`, `ATrainingTrackerMap.kt`), On-Board Barometer (`Sensor.TYPE_PRESSURE`), Proximity (`Sensor.TYPE_PROXIMITY`), Ambient Light (`Sensor.TYPE_LIGHT`), Smartphone IMU (`Sensor.TYPE_ACCELEROMETER`, `Sensor.TYPE_GYROSCOPE`, `Sensor.TYPE_LINEAR_ACCELERATION`, `Sensor.TYPE_GRAVITY`, `Sensor.TYPE_ROTATION_VECTOR`, `Sensor.TYPE_GAME_ROTATION_VECTOR`), Power Management (`PowerManager.PARTIAL_WAKE_LOCK`), Foreground Service lifecycles, Audio Subsystem (`AudioAttributes`), and Scoped Storage VFS. |
| **`SYS-EL-05`** | **External Cloud Platforms & Storage** | Remote SaaS Cloud Infrastructure | Third-party cloud REST endpoints, platform aggregators, and telemetry services accessed via HTTPS / SDK: Strava API v3, Dropbox API v2, Google Drive REST API v3, Open-Meteo Elevation API (`api.open-meteo.com/v1/elevation`, `ElevationService.kt`), standalone Firebase Crashlytics (`firebase-bom:34.18.0`, analytics omitted), Google Play Services Auth, Billing & In-App Review (`play-services-auth`, `billing-ktx:9.1.0`, `play:review-ktx`), and Android Health Connect on-device aggregator (`HealthConnectHrvImporter.kt`). |

### 2.1 Host Smartphone Hardware vs. OS Platform Boundary (`SYS-EL-04a` / `SYS-EL-04b`)
Because Android sandboxes user-space applications (`SYS-EL-01`) from direct register-level hardware access, `SYS-EL-04` is logically partitioned across two layers:
* **`SYS-EL-04a` — Host Device Physical Hardware & HAL**: Multi-GNSS receiver (L1/L5), Bluetooth 5.x radio, optional ANT+ transceiver, MEMS barometer (`Sensor.TYPE_PRESSURE`), 6-channel IMU (`ACCELEROMETER`, `GYROSCOPE`, `LINEAR_ACCELERATION`, `GRAVITY`, `ROTATION_VECTOR`, `GAME_ROTATION_VECTOR`), proximity (`Sensor.TYPE_PROXIMITY`), ambient light (`Sensor.TYPE_LIGHT`), audio DAC/SmartPA, and flash storage.
* **`SYS-EL-04b` — Android OS Framework & Platform Services**: `LocationManager`, Google Play Services Location & Maps SDK, `SensorManager`, `ActivityManager` Foreground Service lifecycle (`location` / `shortService`), `PowerManager` WakeLocks & Doze scheduler, `AudioManager` / AudioFlinger, `WorkManager`, and Linux VFS / SQLite engine.

---

## 3. System Interface Specifications (SYS.3 BP3)

Six authoritative System Interfaces interconnect the System Elements, defining communication protocols, data schemas, and timing bounds:

```mermaid
graph LR
    subgraph Sensors ["Sensors & Hardware"]
        SYS_EL_02["SYS-EL-02<br/>BLE Sensors"]
        SYS_EL_03["SYS-EL-03<br/>ANT+ Sensors"]
    end

    subgraph Host ["Mobile Host Device"]
        SYS_EL_01["SYS-EL-01<br/>aTrainingTracker App Core"]
        SYS_EL_04["SYS-EL-04<br/>Android OS Platform"]
    end

    subgraph Cloud ["Cloud Ecosystem"]
        SYS_EL_05["SYS-EL-05<br/>Cloud Platforms"]
    end

    SYS_EL_02 <-->|"SYS-IF-01 (BLE GATT & Control)"| SYS_EL_01
    SYS_EL_03 <-->|"SYS-IF-02 (ANT+ IPC & Control)"| SYS_EL_01
    SYS_EL_04 <-->|"SYS-IF-03 (GNSS / Location)"| SYS_EL_01
    SYS_EL_04 <-->|"SYS-IF-04 (Power / Audio / FGS)"| SYS_EL_01
    SYS_EL_01 <-->|"SYS-IF-05 (Cloud REST APIs)"| SYS_EL_05
    SYS_EL_01 <-->|"SYS-IF-06 (Storage & SQLite VFS)"| SYS_EL_04
```

### SYS-IF-01: BLE GATT Telemetry & Peripheral Control Interface (Bidirectional)
* **Source / Target Elements**: Bidirectional between `SYS-EL-02` (BLE Peripheral Sports Sensors) and `SYS-EL-01` (Host Application via `BANALService`, `PolarOfflineGattCoordinator.kt`, `RadarLightDeviceClient.kt`)
* **Transport / Protocol**: Bluetooth 4.0/5.0 Low Energy, Generic Attribute Profile (GATT) ATT Notifications, Indications, Reads & Control Writes over ACL link.
* **Payload Schema**:
  - Heart Rate (`0x180D` / `0x2A37`): 8-bit/16-bit BPM value, RR-intervals, sensor contact flag.
  - Cycling Speed & Cadence (`0x1816` / `0x2A5B`): Cumulative wheel revolutions, last wheel event time, cumulative crank revolutions, last crank event time.
  - Cycling Power (`0x1818` / `0x2A63`): Instantaneous power (Watts), pedal power balance, accumulated torque.
  - Running Speed & Cadence (`0x1814` / `0x2A53`): Instantaneous speed (m/s), cadence (RPM), stride length.
  - Peripheral Battery (`0x180F` / `0x2A19`): Battery state-of-charge percentage (0–100%).
  - Device Information (`0x180A`): Manufacturer name, model number, firmware/hardware revision (`0x2A24`/`0x2A25`).
  - Garmin Varia Radar & Light Control (`6a4e3200-667b-11e3-949a-0800200c9a66` / `6a4e3203` V1, `6a4e3204` V2, `6a4e3202` Light Control; RearVue `6a4e2f00-667b-11e3-949a-0800200c9a66` write `6a4e2f11`, notify `6a4e2f14`): Target count, threat levels, relative distance/velocity, and bidirectional tail-light mode/brake actuation commands.
  - Polar BLE PFTP (`0000feee-0000-1000-8000-00805f9b34fb`) & PMD (`fb005c80-02e7-f387-1cad-8acd2d8df0c8`): Clock sync, flash recording arm/stop, post-workout backfill (H10 `120_000L` ms / `120s` `FETCH_EXERCISE_TIMEOUT_MS` decoupled from `5s` connect & post-yield DB/export with PMD quiescence, Verity Sense `45_000L` ms / `45s` `BACKFILL_TIMEOUT_MS`), and live IMU/PPG streaming (`PolarH10OfflineController.kt`, `PolarVeritySenseOfflineController.kt`, `PolarPmdStreamCoordinator.kt`).
* **Timing & Rate Bounds**: Periodic notifications at 1–4 Hz; autonomous 3,500 ms radar watchdog (`WATCHDOG_TIMEOUT_MS`); reconnection retry with exponential backoff (1s initial to 16s cap); synchronous Polar PFTP stop/backfill bounded by `5s` connect / `120s` H10 `FETCH_EXERCISE_TIMEOUT_MS` (`120_000L` ms) and `45s` Verity Sense `BACKFILL_TIMEOUT_MS` (`45_000L` ms).

### SYS-IF-02: ANT+ Wireless IPC & Device Control Interface (Bidirectional)
* **Source / Target Elements**: Bidirectional between `SYS-EL-03` (ANT+ Wireless Sensors & Radio IPC) and `SYS-EL-01` (Host Application via `BANALService`, `ANTBikeRadarDevice.kt`, `ANTBikeLightDevice.kt`)
* **Transport / Protocol**: Android AIDL / Intent IPC to ANT+ Plugin Service (`com.dsi.ant.plugins.antplus`) over 2.4-GHz ANT RF channel.
* **Payload Schema**: Standard ANT+ device broadcast frames (instantaneous HR, wheel/crank ticks, power/torque), ANT+ Bike Radar (`0x28`) target threat frames, and bidirectional ANT+ Bike Lights (`0x23`) mode/brake-light control commands.
* **Timing & Rate Bounds**: Channel transmission period 4 Hz (245.76 ms interval per ANT+ channel standard); asynchronous non-blocking dispatch to application sampling filters and light controllers.

### SYS-IF-03: GNSS & Location Provider Interface
* **Source Element**: `SYS-EL-04` (Android OS Platform Services)
* **Target Element**: `SYS-EL-01` (Host Application via `SpeedAndLocationDevice_GPS` / `SpeedAndLocationDevice_GoogleFused`)
* **Transport / Protocol**: Android Framework Callback APIs (`android.location.LocationListener` / `com.google.android.gms.location.LocationListener`).
* **Payload Schema**: `android.location.Location` containing WGS-84 latitude/longitude, altitude (meters MSL), horizontal accuracy (meters), speed (m/s), bearing (degrees), and epoch UTC timestamp.
* **Timing & Rate Bounds**: Continuous 1-Hz cadence (`minTime = 1000ms`, `minDistance = 0m`); null-island filter (`lat=0.0, lng=0.0` rejected); horizontal accuracy threshold filtering (< 50m).

### SYS-IF-04: Platform Lifecycle, Onboard Sensors, Maps, Power & Audio Interface
* **Source / Target**: Bidirectional between `SYS-EL-01` (Host App) and `SYS-EL-04` (Android OS)
* **Transport / Protocol**: Android System Services (`PowerManager`, `NotificationManager`, `AudioManager`, `SensorManager`, `Service`) and Google Maps SDK v2 (`play-services-maps`).
* **Timing & Rate Bounds**: WakeLock held exclusively during active/paused recording states; foreground notification updated at 1-Hz tick; end-to-end acoustic safety alert latency `<= 500 ms` from radar threat detection to audible output (reconciled with `SYSREQ-TRK-006` and `SYS-VRF-006`; local warm static-PCM playback dispatch `< 100 ms` after threat classification).
* **Payload Schema**:
  - Power & FGS: `PARTIAL_WAKE_LOCK` tokens; `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`; `Notification` parcel with strictly `FOREGROUND_SERVICE_TYPE_LOCATION` (`TrackerService.java`) and post-workout `FOREGROUND_SERVICE_TYPE_SHORT_SERVICE` (`WorkoutPostProcessingService.kt`, `WorkoutPostProcessingCoordinator.kt`, `WorkoutPostProcessingNotificationManager.kt`; API 34+, zero Play-declarable FGS permissions); standard non-FGS `WorkManager` offline map/DEM downloads (`OfflineMapDownloadWorker.kt`, `OfflineMapPartialDownloadStore.kt`, `OfflineDemDownloadWorker.kt`, direct `NotificationManagerCompat` progress + `finally` cancellation, `REQ-MAP-072.5`, `REQ-MAP-081.6`, `ATT-10168`).
  - Onboard Sensors: Barometer (`Sensor.TYPE_PRESSURE`), Proximity (`Sensor.TYPE_PROXIMITY`), Ambient Light (`Sensor.TYPE_LIGHT`), Smartphone IMU (`Sensor.TYPE_ACCELEROMETER`, `Sensor.TYPE_GYROSCOPE`, `Sensor.TYPE_LINEAR_ACCELERATION`, `Sensor.TYPE_GRAVITY`, `Sensor.TYPE_ROTATION_VECTOR`, `Sensor.TYPE_GAME_ROTATION_VECTOR`), and opportunistically permission-gated Step Detector (`Sensor.TYPE_STEP_DETECTOR`).
  - Maps & Audio: Vector/lite-mode map polylines (`ATrainingTrackerMap.kt`) and `AudioAttributes.USAGE_ALARM`/`USAGE_MEDIA`.

### SYS-IF-05: Cloud REST, DEM Elevation, Health Connect & Telemetry Services Interface
* **Source / Target Elements**: Bidirectional between `SYS-EL-01` (Host Application via `StravaUploader`, `DropboxBackupManager`, `GoogleDriveBackupManager`, `ElevationService.kt`, `HealthConnectHrvImporter.kt`) and `SYS-EL-05` (External Cloud Platforms & On-Device Health Connect)
* **Transport / Protocol**: HTTPS REST over TLS 1.3 (OAuth2 Bearer) and Android Health Connect / Play Services / Firebase SDK IPC.
* **Payload Schema**:
  - Cloud Sync & Backup: Strava multipart `.fit` upload (`/api/v3/uploads`), gear/routes/segments JSON; Dropbox `/2/files/upload`; Google Drive multipart upload (`/upload/drive/v3/files`).
  - DEM, Health & Telemetry: Open-Meteo DEM (`api.open-meteo.com/v1/elevation`), Health Connect (`ExerciseSessionRecord`, HRV/RHR permissions), Firebase (`Crashlytics` standalone), Google Play Auth & In-App Review.
* **Timing & Rate Bounds**: Triggered asynchronously post-workout or via `WorkManager` with offline-first fallback and exponential retry backoff on HTTP 429/5xx.

### SYS-IF-06: Persistent Storage & SQLite VFS Interface
* **Source / Target**: Bidirectional between `SYS-EL-01` (Host App) and `SYS-EL-04` (OS Linux VFS & SQLite Engine)
* **Transport / Protocol**: Android SQLite C-library interface & Scoped Storage File I/O APIs.
* **Payload Schema**:
  - SQLite Relational Tables: `WorkoutSummaries.db` (session summaries, sport types, lap metrics), `WorkoutSamples.db` (1-Hz time-series records: timestamp, speed, cadence, HR, power, lat, lng, altitude).
  - Archive Files: Compressed `.attbackup` ZIP containers, exported `.fit`, `.tcx`, `.gpx`, and `.csv` files.
* **Timing & Rate Bounds**: 1-Hz batch insertions serialized onto dedicated background `mDbExecutor` thread without UI looper contention; backup pre-flight verification of 1.5x disk space; Zip Slip path traversal validation.

---

## 4. Dynamic Behavior Models (SYS.3 BP2, BP4)

### 4.1 System Operating Modes & State Model (`SYS.3 BP2`)

The system operates across eight well-defined lifecycle modes governing sensor subscriptions, foreground-service promotion, WakeLock acquisition, local SQLite recording, post-workout finalization, and deferred cloud synchronization:

```mermaid
stateDiagram-v2
    [*] --> IDLE
    IDLE --> PRE_WORKOUT_ARMED : Open Cockpit / Arm Sensors
    IDLE --> CRASH_RECOVERY_PENDING : App Restart with FINISHED=0 Session
    PRE_WORKOUT_ARMED --> IDLE : Leave Cockpit / Stop Search
    PRE_WORKOUT_ARMED --> ACTIVE_RECORDING : Start Workout (FGS location + WakeLock)
    ACTIVE_RECORDING --> AUTO_PAUSED : Speed Below Auto-Pause Threshold
    AUTO_PAUSED --> ACTIVE_RECORDING : Motion Resumed (Auto-Resume)
    ACTIVE_RECORDING --> MANUAL_PAUSED : Athlete Taps Pause
    MANUAL_PAUSED --> ACTIVE_RECORDING : Athlete Taps Resume
    ACTIVE_RECORDING --> CRASH_RECOVERY_PENDING : OS Process Kill (FINISHED=0)
    AUTO_PAUSED --> CRASH_RECOVERY_PENDING : OS Process Kill (FINISHED=0)
    MANUAL_PAUSED --> CRASH_RECOVERY_PENDING : OS Process Kill (FINISHED=0)
    CRASH_RECOVERY_PENDING --> ACTIVE_RECORDING : Athlete Selects Resume (TRACKING)
    CRASH_RECOVERY_PENDING --> AUTO_PAUSED : Athlete Selects Resume (AUTO_PAUSED)
    CRASH_RECOVERY_PENDING --> MANUAL_PAUSED : Athlete Selects Resume (MANUAL_PAUSED)
    CRASH_RECOVERY_PENDING --> IDLE : Athlete Selects Discard
    ACTIVE_RECORDING --> POST_PROCESSING_FINALIZATION : Athlete Taps Stop
    AUTO_PAUSED --> POST_PROCESSING_FINALIZATION : Athlete Taps Stop
    MANUAL_PAUSED --> POST_PROCESSING_FINALIZATION : Athlete Taps Stop
    POST_PROCESSING_FINALIZATION --> IDLE : Local Finalization & Online Sync Complete
    POST_PROCESSING_FINALIZATION --> OFFLINE_SYNC_DEFERRED : Network Unavailable / HTTP 429-5xx
    OFFLINE_SYNC_DEFERRED --> IDLE : Connectivity Restored & WorkManager Sync Complete
```

| Operating Mode | Active Foreground Service & Power State | Sensor / GNSS / Storage Activity | Entry / Exit Triggers |
| :--- | :--- | :--- | :--- |
| **`IDLE`** | No FGS; WakeLock released | Zero background recording; sensors dormant except on-demand pairing | App launch without unfinished session; completion of finalization/discard |
| **`PRE_WORKOUT_ARMED`** | Bound `BANALService`; no FGS WakeLock yet | BLE/ANT+ discovery & GNSS warm-up; live preview values without DB sample writes | Cockpit opened prior to Start; Polar offline capability check |
| **`ACTIVE_RECORDING`** | `TrackerService` (`FOREGROUND_SERVICE_TYPE_LOCATION`) + `PARTIAL_WAKE_LOCK` | 1-Hz sampling (`ScheduledExecutorService` -> `mDbExecutor` -> `WorkoutSamples.db`), live radar/nav alerts | Athlete taps Start or resumes from pause/recovery |
| **`AUTO_PAUSED`** | `TrackerService` (`location` FGS) + `PARTIAL_WAKE_LOCK` retained | Active distance/sample accumulation suspended; speed/GNSS monitored for motion resume | Speed drops below sport auto-pause threshold; exits on motion or manual Stop |
| **`MANUAL_PAUSED`** | `TrackerService` (`location` FGS) + `PARTIAL_WAKE_LOCK` retained | Recording paused until explicit athlete action | Athlete taps Pause; exits on explicit Resume or Stop |
| **`CRASH_RECOVERY_PENDING`** | No active recording until user decision | Unfinished session (`FINISHED = 0`) detected on restart; `StartOrResumeDialog` presented (`SYSREQ-TRK-013`) | Process recreation with open workout; exits to resumed state or `IDLE` on Discard |
| **`POST_PROCESSING_FINALIZATION`** | `WorkoutPostProcessingService` (`FOREGROUND_SERVICE_TYPE_SHORT_SERVICE`); `TrackerService` WakeLock released | Atomic `FINISHED = 1`, synchronous Polar PFTP backfill (`<= 30 s`/`45 s`), HRV/ERTS recompute, `.fit`/`.tcx`/`.gpx`/`.csv` export | Athlete taps Stop; transitions to `IDLE` or `OFFLINE_SYNC_DEFERRED` |
| **`OFFLINE_SYNC_DEFERRED`** | No FGS; standard non-FGS `WorkManager` retry queue | Workout durably stored offline; Strava/Dropbox/GDrive/Open-Meteo DEM jobs retry with exponential backoff | Network absent or HTTP `429`/`5xx`; returns to `IDLE` when queue drains |

### 4.2 1-Hz Live Telemetry Acquisition & Sampling Loop

The sequence below illustrates the deterministic 1-Hz telemetry acquisition and recording cycle during active workouts:

```mermaid
sequenceDiagram
    autonumber
    participant Sensors as SYS-EL-02 / SYS-EL-03<br/>BLE & ANT+ Sensors
    participant OS as SYS-EL-04<br/>Android OS & GNSS
    participant BANAL as SYS-EL-01<br/>BANALService
    participant Tracker as SYS-EL-01<br/>TrackerService (1-Hz)
    participant DB as SYS-EL-01<br/>WorkoutSamples.db
    participant UI as SYS-EL-01<br/>Compose UI Cockpit

    Sensors->>BANAL: SYS-IF-01 / SYS-IF-02: Sensor Notification (HR, Power, Cadence, Radar)
    BANAL->>BANAL: Parse characteristic / ANT message into FilteredSensorData
    OS->>Tracker: SYS-IF-03: onLocationChanged(Location fix)
    Tracker->>Tracker: Periodic 1-Hz ScheduledExecutor tick fires
    Tracker->>BANAL: Fetch instantaneous sensor readings
    Tracker->>Tracker: Compute derived metrics (laps, rolling power, HR zones)
    Tracker->>DB: SYS-IF-06: Async serialize sample to mDbExecutor
    Tracker->>UI: Emit LiveData / StateFlow metrics update
    UI->>UI: Refresh Cockpit Grid & RadarEdgeOverlay (< 16ms render)
```

### 4.3 Post-Workout Cloud Synchronization & Backup Pipeline

The sequence below illustrates activity finalization, multi-format export, cloud activity synchronization, and disaster recovery archiving:

```mermaid
sequenceDiagram
    autonumber
    participant Athlete as User / Athlete
    participant UI as SYS-EL-01<br/>ControlTrackingScreen / Notification
    participant Tracker as SYS-EL-01<br/>TrackerService (mDbExecutor)
    participant Polar as SYS-EL-02<br/>Polar H10 / Verity Sense (PFTP)
    participant Storage as SYS-EL-04 / 01<br/>Storage VFS
    participant Export as SYS-EL-01<br/>ExportManager / FitFileWriter
    participant CloudSync as SYS-EL-01<br/>StravaUploader
    participant Backup as SYS-EL-01<br/>BackupManager
    participant Cloud as SYS-EL-05<br/>Strava / Dropbox / GDrive

    Athlete->>UI: Tap "Stop Workout"
    UI->>Tracker: Intent(ACTION_STOP) / sendBroadcast(REQUEST_STOP_TRACKING)
    Tracker->>Tracker: handleActionStop(): dispatch finalizationTask to mDbExecutor
    Tracker->>Storage: SYS-IF-06: endWorkout() runs createNewLap(), markWorkoutFinishedBlocking() (FINISHED=1), and updateWorkoutAuxiliaryMetadata() in WorkoutSummaries.db
    Tracker->>Polar: SYS-IF-01: Synchronous stopAndBackfillWorkoutBlocking() (<= 120s H10 FETCH_EXERCISE_TIMEOUT_MS / <= 45s Verity Sense BACKFILL_TIMEOUT_MS)
    Polar-->>Tracker: Backfilled HR/RR/swim telemetry persisted to WorkoutSamples.db
    Tracker->>Tracker: HrvPostWorkoutRecomputer & ErtsPostWorkoutRecomputer + WorkoutRepository.refreshWorkout() on mDbExecutor
    Tracker->>Export: Instantiate ExportManager(this).workoutFinished(baseFileName)
    Export->>Storage: SYS-IF-06: Write .fit / .tcx / .gpx / .csv containers
    Export->>CloudSync: Enqueue cloud activity upload
    CloudSync->>Cloud: SYS-IF-05: HTTPS POST /api/v3/uploads (Multipart FIT)
    Cloud-->>CloudSync: HTTP 201 Created (Upload ID)
    CloudSync->>Cloud: SYS-IF-05: Poll upload processing status
    Cloud-->>CloudSync: Activity Processed (Strava Activity ID)
    Backup->>Backup: Trigger automatic cloud backup if enabled
    Backup->>Storage: SYS-IF-06: Check 1.5x storage space & build .attbackup
    Backup->>Cloud: SYS-IF-05: HTTPS PUT /files/upload to Dropbox / Google Drive
    Cloud-->>Backup: HTTP 200 OK (Sync confirmed)
```

---

## 5. System Requirements Allocation Matrix (SYS.3 BP2, BP6)

Every system requirement across both functional domains is allocated to designated System Elements (`SYS-EL-*`) and System Interfaces (`SYS-IF-*`) with complete forward and backward traceability:

### 5.1 Domain 1: Tracking Loop & Session Lifecycle (SYSREQ-TRK-001..013)

| Requirement ID | Requirement Title | Allocated Elements | Allocated Interfaces | Software Component Realization | Verification Method |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **`SYSREQ-TRK-001`** | Multi-Sensor Profile Interoperability | `SYS-EL-01`, `SYS-EL-02`, `SYS-EL-03` | `SYS-IF-01`, `SYS-IF-02` | `BANALService`, `BluetoothConstants`, `MySensorManager`, `DeviceType.java`, `BTLERadarDevice`, `SensorBatteryNotificationManager`, `MyANTDevice` subclasses | SYS.4 (`SYS-INT-001`, `SYS-INT-002`) & SYS.5 (`SYS-VRF-001`) |
| **`SYSREQ-TRK-002`** | Connection Resilience & Watchdog | `SYS-EL-01`, `SYS-EL-02` | `SYS-IF-01` | `MyBTLEDevice` (`INITIAL_RECONNECT_DELAY_MS`, `MAX_RECONNECT_DELAY_MS`), `BTLERadarDevice.WATCHDOG_TIMEOUT_MS`, `FilterManager` | SYS.4 (`SYS-INT-001`) & SYS.5 (`SYS-VRF-002`) |
| **`SYSREQ-TRK-003`** | Deterministic 1-Hz Sampling Loop | `SYS-EL-01`, `SYS-EL-04` | `SYS-IF-06` | `TrackerService`, `ScheduledExecutorService`, `WorkoutSamplesDatabaseManager` | SYS.4 (`SYS-INT-003`, `SYS-INT-006`) & SYS.5 (`SYS-VRF-003`) |
| **`SYSREQ-TRK-004`** | Multi-Source GNSS Positioning | `SYS-EL-01`, `SYS-EL-04` | `SYS-IF-03` | `SpeedAndLocationDevice_GPS` (`LocationManager.GPS_PROVIDER`), `SpeedAndLocationDevice_GoogleFused` (`GoogleApiClient`, `LocationListener`) | SYS.4 (`SYS-INT-003`) & SYS.5 (`SYS-VRF-004`) |
| **`SYSREQ-TRK-005`** | Foreground Service & Power Management | `SYS-EL-01`, `SYS-EL-04` | `SYS-IF-04` | `TrackerService`, `TrainingApplication`, `PowerManager.PARTIAL_WAKE_LOCK`, `FOREGROUND_SERVICE_TYPE_LOCATION`, `FOREGROUND_SERVICE_TYPE_SHORT_SERVICE` | SYS.4 (`SYS-INT-004`) & SYS.5 (`SYS-VRF-005`) |
| **`SYSREQ-TRK-006`** | Real-Time Alerts & Cockpit Feedback | `SYS-EL-01`, `SYS-EL-04` | `SYS-IF-04` | `SensorGridScreen`, `RadarEdgeOverlay`, `RadarAlertManager`, `RadarAudioSynthesizer`, `NavigationAudioAlertManager`, `BikeBellAudioSynthesizer` | SYS.4 (`SYS-INT-004`) & SYS.5 (`SYS-VRF-006`) |
| **`SYSREQ-TRK-007`** | Bidirectional Radar & Light Actuation | `SYS-EL-01`, `SYS-EL-02`, `SYS-EL-03`, `SYS-EL-04` | `SYS-IF-01`, `SYS-IF-02`, `SYS-IF-04` | `RadarLightController.kt`, `RadarLightDeviceClient.kt`, `SmartRadarLightEngine.kt`, `SmartBrakeLightDetector.kt`, `ANTBikeRadarDevice.kt`, `ANTBikeLightDevice.kt` | SYS.4 (`SYS-INT-001`, `SYS-INT-002`, `SYS-INT-004`) & SYS.5 (`SYS-VRF-009`) |
| **`SYSREQ-TRK-008`** | Barometer, EKF & Climb/Segment Fusion | `SYS-EL-01`, `SYS-EL-04` | `SYS-IF-03`, `SYS-IF-04`, `SYS-IF-06` | `AttFusedDevice.kt`, `KinematicAltitudeSlopeEkf.kt`, `ClimbDetector.kt`, `LiveClimbsRepository.kt`, `LiveClimbSheet.kt`, `LiveSegmentsRepository.kt` | SYS.4 (`SYS-INT-003`, `SYS-INT-004`, `SYS-INT-006`) & SYS.5 (`SYS-VRF-009`) |
| **`SYSREQ-TRK-009`** | GPX Follow-Me & Turn Audio Navigation | `SYS-EL-01`, `SYS-EL-04` | `SYS-IF-03`, `SYS-IF-04` | `GpxRouteImporter.kt`, `TurnByTurnNavigationEngine.kt`, `RouteDivergenceDetector.kt`, `NavigationAudioAlertManager.kt`, `ATrainingTrackerMap.kt` | SYS.4 (`SYS-INT-003`, `SYS-INT-004`) & SYS.5 (`SYS-VRF-009`) |
| **`SYSREQ-TRK-010`** | Smartphone IMU Kinematics, Carriage Classification, Cadence & iTPMS | `SYS-EL-01`, `SYS-EL-04` | `SYS-IF-04`, `SYS-IF-06` | `AttFusedDevice.kt`, `PhoneCarriageMode.kt`, `PhoneCarriageClassifier.kt`, `ImuCadenceDsp.kt`, `SmartphoneImuCadenceEstimator.kt`, `KinematicSportTypeDiscriminator.kt`, `MultisportTransitionDetector.kt`, `MultisportTransitionBridge.kt`, `MultisportLapCoordinator.kt`, `PolarLiveRunningCadenceEstimator.kt`, `MySensorManager.java`, `DeviceType.java`, `QuaternionGyroProjector.kt`, `BarometricAltitudeFilter.kt`, `ErtsPostWorkoutRecomputer.kt`, `SpeedAndLocationDevice.java`, `IndirectTpmsEstimator.kt`, `DualWheelTpmsEstimator.kt` | SYS.4 (`SYS-INT-004`, `SYS-INT-006`) & SYS.5 (`SYS-VRF-009`) |
| **`SYSREQ-TRK-011`** | Swimming Telemetry & Lap Adjustment | `SYS-EL-01`, `SYS-EL-02` | `SYS-IF-01`, `SYS-IF-06` | `SwimWorkoutAdjustCard.kt`, `SwimmingSection.kt`, `PolarVeritySenseOfflineController.kt`, `FitFileWriter.kt` | SYS.4 (`SYS-INT-001`, `SYS-INT-006`) & SYS.5 (`SYS-VRF-009`) |
| **`SYSREQ-TRK-012`** | Live HRV & DFA Alpha-1 Thresholds | `SYS-EL-01`, `SYS-EL-02` | `SYS-IF-01`, `SYS-IF-04`, `SYS-IF-06` | `DfaCalculator.kt`, `HRVMetricsDevice.kt`, `HrvSignalQualityAnalyzer.kt`, `HrvRampTestScreen.kt`, `HrvThresholdEstimator.kt`, `HrvPostWorkoutRecomputer.kt` | SYS.4 (`SYS-INT-001`, `SYS-INT-004`, `SYS-INT-006`) & SYS.5 (`SYS-VRF-009`) |
| **`SYSREQ-TRK-013`** | Process-Death Session Recovery | `SYS-EL-01`, `SYS-EL-04` | `SYS-IF-04`, `SYS-IF-06` | `TrackerService.java`, `StartOrResumeDialog.kt`, `MainActivityWithNavigation.kt`, `WorkoutSamplesDatabaseManager.java` | SYS.4 (`SYS-INT-004`, `SYS-INT-006`) & SYS.5 (`SYS-VRF-009`) |

### 5.2 Domain 2: Data Exchange & Cloud Sync (SYSREQ-DEX-001..008)

| Requirement ID | Requirement Title | Allocated Elements | Allocated Interfaces | Software Component Realization | Verification Method |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **`SYSREQ-DEX-001`** | Multi-Format Telemetry Export | `SYS-EL-01`, `SYS-EL-04` | `SYS-IF-06` | `ExportManager`, `FitFileWriter`, `TCXFileWriter`, `GPXFileWriter`, `CSVFileWriter` | SYS.4 (`SYS-INT-006`) & SYS.5 (`SYS-VRF-007`) |
| **`SYSREQ-DEX-002`** | Multi-Format Workout Ingestion | `SYS-EL-01`, `SYS-EL-04` | `SYS-IF-06` | `LegacyImportEngine`, `StravaBulkExportImporter`, `WorkoutDataMapper` | SYS.4 (`SYS-INT-006`) & SYS.5 (`SYS-VRF-007`) |
| **`SYSREQ-DEX-003`** | Cloud Activity Sync (Strava) | `SYS-EL-01`, `SYS-EL-05` | `SYS-IF-05` | `StravaUploader`, `StravaEquipmentSyncWorker`, OAuth2 Bearer token | SYS.4 (`SYS-INT-005`) & SYS.5 (`SYS-VRF-008`) |
| **`SYSREQ-DEX-004`** | Cloud Storage Sync (Dropbox & GDrive) | `SYS-EL-01`, `SYS-EL-05` | `SYS-IF-05` | `DropboxBackupManager`, `GoogleDriveBackupManager` | SYS.4 (`SYS-INT-005`) & SYS.5 (`SYS-VRF-008`) |
| **`SYSREQ-DEX-005`** | Full State Backup & Atomic Recovery | `SYS-EL-01`, `SYS-EL-04` | `SYS-IF-06` | `BackupManager`, `SecureZipExtractor` (1.5x space check, Zip Slip protection) | SYS.4 (`SYS-INT-006`) & SYS.5 (`SYS-VRF-008`) |
| **`SYSREQ-DEX-006`** | Security Isolation & Credentials Shield | `SYS-EL-01`, `SYS-EL-04` | `SYS-IF-06` | `AuthCredentialsStore`, `full_backup_content.xml` (exclude credentials from OS backup) | SYS.4 (`SYS-INT-005`, `SYS-INT-006`) & SYS.5 (`SYS-VRF-008`) |
| **`SYSREQ-DEX-007`** | Polar BLE PFTP/PMD Offline Backfill | `SYS-EL-01`, `SYS-EL-02`, `SYS-EL-04` | `SYS-IF-01`, `SYS-IF-06` | `PolarH10OfflineController.kt`, `PolarVeritySenseOfflineController.kt`, `PolarOfflineGattCoordinator.kt`, `TrackerService.java` | SYS.4 (`SYS-INT-001`, `SYS-INT-006`) & SYS.5 (`SYS-VRF-010`) |
| **`SYSREQ-DEX-008`** | External Elevation Model (Open-Meteo DEM) | `SYS-EL-01`, `SYS-EL-04`, `SYS-EL-05` | `SYS-IF-05`, `SYS-IF-06` | `ElevationService.kt`, `ElevationCacheDatabaseManager.kt`, `ElevationResult.kt` | SYS.4 (`SYS-INT-005`, `SYS-INT-006`) & SYS.5 (`SYS-VRF-010`) |

---

## 6. Architecture Evaluation, Design Rationale & Invariants (SYS.3 BP3, BP5, BP6)

### 6.1 Architectural Quality Attributes
1. **Deterministic Latency**: The 1-Hz sampling loop (`TrackerService`) runs with guaranteed periodic precision by delegating SQLite disk I/O to a dedicated single-threaded executor (`mDbExecutor`), preventing Android UI main thread jank.
2. **Energy Efficiency**: Peripheral reconnections utilize exponential backoff (1 s up to 16 s) to prevent radio frequency thrashing; partial WakeLocks are acquired exclusively during active/paused recording states and released on teardown (`<= 8.0%/h` mixed `E5`, `< 5.0%/h` screen-off, `<= 12.0%/h` screen-on).
3. **Safety & Fail-Safe Operation**: Rearview radar sensors employ an autonomous `3,500 ms` packet watchdog and `<= 500 ms` end-to-end threat-to-audio alert budget (`USAGE_MEDIA`/`USAGE_ALARM`). If vehicle telemetry ceases, the sensor immediately transitions to a warning state and triggers acoustic alerts to prevent silent failure.
4. **Data Integrity & Security**: Backup restorations enforce pre-flight free space checks (`1.5x` archive size) and strict Zip Slip canonical path validation. OAuth tokens are sequestered in dedicated storage excluded from `.attbackup` and Android cloud backups (`full_backup_content.xml`, `data_extraction_rules.xml`).

### 6.2 Architectural Design Rationale & Alternatives Considered (`SYS.3 BP3`)

| Architectural Decision | Chosen Design | Alternatives Considered | Rationale & Trade-Offs |
| :--- | :--- | :--- | :--- |
| **Single-Process Host + Dedicated `mDbExecutor`** | Keep UI, `BANALService`, and `TrackerService` in one process (`com.atrainingtracker`) with serialized single-thread SQLite executor | Multi-process services with Binder AIDL serialization | Eliminates cross-process parceling overhead on 1-Hz sensor snapshots and simplifies crash-recovery transactions while preventing UI looper jank via `mDbExecutor`. |
| **ANT+ via External Plugin IPC (`SYS-IF-02`)** | Delegate ANT+ RF framing to external Android ANT+ Plugin & Radio Services (`com.dsi.ant.plugins.antplus`) | Bundle raw native USB/ANT drivers in-app | Avoids hardware-specific USB/firmware fragmentation and leverages OS-shared ANT radio arbitration across apps at the cost of requiring external plugin installation. |
| **Offline-First SQLite + Deferred `WorkManager` (`SYS-IF-05`/`06`)** | Persist all 1-Hz samples locally in SQLite first; upload to Strava/Dropbox/GDrive asynchronously post-workout | Live cloud telemetry streaming during workouts | Guarantees zero data loss in cellular dead zones (`STK-009`), reduces radio battery drain, and shields active recording from HTTP `429`/`5xx` latency. |
| **Minimal FGS Surface (`location` + `shortService`)** | Declare only `FOREGROUND_SERVICE_TYPE_LOCATION` on `TrackerService` and `shortService` on post-processing (`ATT-10168`) | Declare broad `health`, `dataSync`, and `connectedDevice` FGS types | Satisfies Google Play FGS minimization policy (`STK-011`) and avoids unnecessary runtime permission rejections (`SecurityException`) while retaining full Doze resilience. |
| **Warm Static PCM Audio (`USAGE_MEDIA`/`USAGE_ALARM`)** | Pre-synthesize static PCM tracks replayed via `pause()` + head reset on media/alarm streams | `USAGE_ASSISTANCE_SONIFICATION` notifications or TTS-only alerts | Prevents silent-mode suppression and eliminates 200–385 ms SmartPA cold-start clipping so urgent radar alerts meet the `<= 500 ms` end-to-end budget (`STK-004`). |
| **Host HW/HAL Encapsulation in `SYS-EL-04a`/`04b`** | Access phone MEMS sensors, GNSS, and radios strictly via Android HAL/OS APIs (`SYS-EL-04`) | Direct NDK/vendor sensor SDK bindings | Guarantees portability across Android 8–17 devices (`minSdk 26`–`targetSdk 37`) without OEM-specific binary dependencies. |

### 6.3 Bidirectional Traceability Verification (SYS.3 BP6)
* **To Stakeholder Requirements (SYS.1)**: All 21 `SYSREQ-*` allocated in Section 5 trace upward to `STK-001`–`STK-012` in [`docs/system/stakeholder_requirements.md`](stakeholder_requirements.md) (`DOC-SYS-STK`).
* **To System Requirements (SYS.2)**: 100% of all 21 `SYSREQ-*` requirements map to $\ge 1$ system element and interface (`declaredSysreqs == allocatedSysreqs`).
* **To Software Architecture (SWE.2)**: System Elements `SYS-EL-01` through `SYS-EL-05` trace directly to SWE.2 component definitions in `docs/architecture.md`.
* **To SYS.4 / SYS.5 Verification Measures**: Every system interface (`SYS-IF-01`..`SYS-IF-06`) is verified on the debug APK (`com.atrainingtracker.debug`) via `SYS-INT-001`..`SYS-INT-006` (`SystemInterfaceIntegrationAndroidTest.kt`, `docs/system/sys_integration_tests.md`) and physical hardware-in-the-loop `SYS-VRF-001`..`SYS-VRF-010` (`docs/system/sys_verification_protocol.md`).
* **Document Consistency Checks**: Structural completeness, state-model presence, latency consistency, and bidirectional `SYS.2` $\leftrightarrow$ `SYS.3` allocation parity are checked by automated document consistency tests under `app/src/test/.../build/` (`SystemArchitectureDesignContractTest.kt`, zero production source-text reading per `ATT-6186`).

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-11-16 | AI Agent | `ATT-6142` | Prior system specification baseline. |
| `1.1.0` | 2026-11-17 | AI Agent (`ATT-8164`) | `ATT-8164` | Standardized `DOC-SYS-ARC` header, bumped version, reset status to `Reviewed` (`Pending PO Sign-Off`). |
| `1.2.0` | 2026-11-18 | AI Agent (`ATT-8201`) | `ATT-8201` | Synchronized `SYS-EL-01..05` and `SYS-IF-01/02/04/05` with `system_context.md` (IMU, Polar PFTP/PMD, Varia RearVue/Light Control, ANT+ `0x28`/`0x23`, Open-Meteo, Maps v2, Firebase, Play Auth/Review, PebbleKit), modeled synchronous Polar backfill in §4.2, and allocated all `21` `SYSREQ-*` items in §5. |
| `1.2.1` | 2026-11-18 | AI Agent (`ATT-8201`) | `ATT-8201` | Cold Stage 6 heal: added `Sensor.TYPE_LIGHT`, distinguished H10 `30_000L` vs. Verity Sense `45_000L` `BACKFILL_TIMEOUT_MS`, aligned §4.2 `endWorkout()` sequence (`FINISHED=1` before Polar backfill, then HRV/ERTS recompute & `ExportManager.workoutFinished()`), and removed nonexistent `autoExport()`. |
| `1.2.2` | 2026-11-18 | AI Agent (`ATT-8890`, `--as agent1`) | `ATT-8890` | Added optional `Sensor.TYPE_STEP_DETECTOR` in `SYS-IF-04` and allocated `PhoneCarriageMode.kt`, `PhoneCarriageClassifier.kt`, `BarometricAltitudeFilter.kt`, retired legacy AltitudeAndSlopeDevice_ATTFused, and `ErtsPostWorkoutRecomputer.kt` under `SYSREQ-TRK-010` (`REQ-FIL-028`). |
| `1.2.3` | 2026-11-18 | AI Agent (`ATT-8895`, `--as agent1`) | `ATT-8895` | Allocated `ImuCadenceDsp.kt`, `SmartphoneImuCadenceEstimator.kt`, `PolarLiveRunningCadenceEstimator.kt`, `MySensorManager.java`, and `DeviceType.java` under `SYSREQ-TRK-001` and `SYSREQ-TRK-010` (`REQ-FIL-029`). |
| `1.2.4` | 2026-11-19 | AI Agent (`ATT-8891`, `--as agent1`) | `ATT-8891` | Allocated `KinematicSportTypeDiscriminator.kt` under `SYSREQ-TRK-010` (`REQ-FIL-030`). |
| `1.2.5` | 2026-11-19 | AI Agent (`ATT-8917`, `--as agent1`) | `ATT-8917` | Allocated `MultisportTransitionDetector.kt`, `MultisportTransitionBridge.kt`, and `MultisportLapCoordinator.kt` under `SYSREQ-TRK-010` (`REQ-FIL-031`). |
| `1.2.6` | 2026-11-20 | Lane A Author (`ATT-9154`, `--as agent1`) | `ATT-9154` | Updated `SYS-IF-04` FGS payload schema to include post-workout `FOREGROUND_SERVICE_TYPE_SHORT_SERVICE` (API 34+, zero new manifest permissions; `REQ-TRK-091`, new `.kt` filenames deferred until Stage 4 per `Rule 81`). |
| `1.2.7` | 2026-11-22 | Lane 1 Author (`ATT-8129`, `--as agent1`) | `ATT-8129` | Replaced excised `StartOrResumeInterface` with `MainActivityWithNavigation.kt` under `SYSREQ-TRK-013` (`Rule 8.7` code-grounding) and reset `Status` to `Reviewed` (`Pending PO Sign-Off`) per `REQ-PRO-120.2`. |
| `1.2.8` | 2026-11-22 | Lane 1 Author (`ATT-8130`, `--as agent1`) | `ATT-8130` | Removed decommissioned PebbleKit (`pebblekit:4.0.1`) from active `SYS-EL-04` and `SYS-IF-04` in sync with `system_context.md` v1.3.3 (`REQ-UI-2802`). |
| `1.2.9` | 2026-11-27 | Lane 2 Author (`ATT-9770`, `--as agent1`) | `ATT-9770` | Updated `SYS-IF-04` FGS payload schema to document `WorkManager` `FOREGROUND_SERVICE_TYPE_DATA_SYNC` (`OfflineMapDownloadWorker.kt`, `OfflineMapPartialDownloadStore.kt`, `SystemForegroundService` `dataSync` merge + `FOREGROUND_SERVICE_DATA_SYNC`, `REQ-MAP-072.5`). |
| `1.2.10` | 2026-11-27 | Lane 2 Author (`ATT-9520`, `--as agent1`) | `ATT-9520` | Re-anchored all 21 `SYSREQ-*` Verification Method entries in §5 to real `SYS.4` (`SYS-INT-001`..`006`) and `SYS.5` (`SYS-VRF-001`..`010`) measures and reclassified `System*ContractTest` in §6.2 as document consistency checks (`REQ-PRO-140.3`). |
| `1.2.11` | 2026-12-06 | Lane 1 Author (`ATT-10168`, `--as agent1`) | `ATT-10168` | Minimized `SYS-IF-04`, `SYS-IF-05`, and `SYSREQ-TRK-005` allocation to `FOREGROUND_SERVICE_TYPE_LOCATION` + `shortService`, non-FGS `WorkManager` offline map/DEM downloads, and standalone Firebase Crashlytics (`REQ-TRK-022`, `REQ-MAP-072.5`, `REQ-MAP-081.6`, `REQ-BLD-003.6`). |
| `1.3.0` | 2026-12-07 | Lane 1 Author (`ATT-9521`, `--as agent1`) | `ATT-9521` | Added `SYS.3 BP2` Operating Modes & State Model (`stateDiagram-v2` + transition table in §4.1), `SYS-EL-04a`/`04b` host HW/HAL vs. OS boundary (§2.1), `SYS.3 BP3` Architectural Design Rationale & Alternatives Considered (§6.2), resolved acoustic safety alert latency contradiction (`<= 500 ms` end-to-end matching `SYSREQ-TRK-006` & `SYS-VRF-006`), and cleared stale Firebase Analytics mention in `SYS-EL-05` (Finding `C-07`). |
| `1.3.1` | 2026-12-10 | Lane 3 Author (`ATT-10383`, `--as agent1`) | `ATT-10383` | Updated `SYS-IF-01` & §4.2 sequence for Polar PMD quiescence and Polar H10's decoupled `120_000L` ms (`120 s`) `FETCH_EXERCISE_TIMEOUT_MS` (`5 s` stop connect, post-yield SQLite/export; `REQ-SET-148`). |
| `1.3.2` | 2026-12-11 | Sprint Coordinator (`ATT-10452`) | `ATT-10116` | Replaced removed legacy barometer and ATT-Fused driver component references in §5 with `AttFusedDevice.kt`. |
