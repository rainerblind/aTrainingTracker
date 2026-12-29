# System Requirements Specification Index (ASPICE SYS.2)

**Document Version**: 2.0.0  
**ASPICE Process Area**: SYS.1 / SYS.2 (Stakeholder & System Requirements Analysis, BP1–BP5)  
**Parent Epic**: ATT-6142 / ATT-8138 / ATT-9494 (ASPICE CL2 – System Level & Remediation)  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  

---

## 1. System Requirements Overview & Architecture

aTrainingTracker specifies formal, **black-box** system requirements (`SYSREQ-*`) traced upward to Product-Owner-aligned stakeholder requirements (`STK-*`) and separated cleanly from internal software design across the following authoritative specifications:

* **[Stakeholder Requirements Specification](system/stakeholder_requirements.md)** (`DOC-SYS-STK`, `REQ-PRO-152.1`, `TST-PRO-152.1`, ATT-9521): Defines Product Owner goals, primary endurance athlete use cases, offline/privacy/Google-Play constraints, and quality expectations (`STK-001` through `STK-012`).
* **[System Context and External Interfaces](system/system_context.md)** (`REQ-PRO-053`, `TST-PRO-053`, ATT-6158): Defines system boundaries, external element taxonomy across 5 domains, and operational assumptions.
* **[Live Tracking with Sensors System Requirements](system/sysreq_live_tracking.md)** (`REQ-PRO-054`, `TST-PRO-054`, `REQ-PRO-131`, `REQ-PRO-152`, ATT-6160, ATT-8201, ATT-9521): Defines black-box end-to-end multi-sensor acquisition, 1-Hz sampling, GNSS positioning, foreground power management, real-time alerts, bidirectional radar/light actuation, barometer/EKF climbs, map/GPX audio navigation, smartphone IMU/iTPMS, swimming, HRV/DFA alpha-1, and process-death recovery (`SYSREQ-TRK-001` through `SYSREQ-TRK-013`).
* **[Data Exchange and Cloud Integration System Requirements](system/sysreq_data_exchange.md)** (`REQ-PRO-055`, `TST-PRO-055`, `REQ-PRO-131`, `REQ-PRO-152`, ATT-6161, ATT-8201, ATT-9521): Defines black-box multi-format export/import, cloud synchronization (Strava, Dropbox, Google Drive), atomic backup archiving (`.attbackup`), security/privacy boundaries, Polar PFTP/PMD offline backfill, and Open-Meteo/offline DEM enrichment (`SYSREQ-DEX-001` through `SYSREQ-DEX-008`).

---

## 2. Live Tracking with Sensors System Requirements (Summary)

See [`docs/system/sysreq_live_tracking.md`](system/sysreq_live_tracking.md) for full black-box specifications, stakeholder traces, and `SYS.2 BP3` analysis:
* **`SYSREQ-TRK-001`**: Multi-Sensor Telemetry Acquisition & Standard Profile Interoperability (BLE GATT + ANT+).
* **`SYSREQ-TRK-002`**: Automatic Reconnection & Exponential Backoff Resilience (`1,000 ms` initial, `16,000 ms` max backoff, `3,500 ms` radar watchdog).
* **`SYSREQ-TRK-003`**: Deterministic 1-Hz Technical Sampling Loop & Time-Series Recording (`1,000 ms +/- 50 ms`, `<= 1.0%` loss).
* **`SYSREQ-TRK-004`**: Multi-Source GNSS Acquisition & Position Telemetry (hardware satellite + platform fused location, null-island & accuracy filtering).
* **`SYSREQ-TRK-005`**: Background Foreground Service Execution & Power Management (minimal `location` + `shortService` FGS, WakeLock conservation, endurance battery budget).
* **`SYSREQ-TRK-006`**: Real-Time Sensory Alerts & Cockpit Feedback (1-Hz cockpit tiles, `<= 500 ms` end-to-end radar threat audio/visual warnings audible in silent mode).
* **`SYSREQ-TRK-007`**: Bidirectional BLE & ANT+ Radar / Tail-Light Actuation & Smart Braking (`6a4e3202`, `6a4e2f00`, ANT+ `0x28`/`0x23`, `<= 500 ms` actuation).
* **`SYSREQ-TRK-008`**: Barometric Pressure, EKF Altitude/Slope Fusion, Live Climbs & Segments (`+/- 5%` climb accuracy).
* **`SYSREQ-TRK-009`**: Map Route Following, Offline Vector Maps & Turn-by-Turn Audio Navigation (GPX/TCX import, offline maps, fork/off-course cues).
* **`SYSREQ-TRK-010`**: Smartphone IMU Kinematics, Carriage Classification, Cadence, Odometry & Indirect TPMS (6-channel IMU fusion, hip-belt running dynamics, multisport transitions, tire-pressure drift warnings).
* **`SYSREQ-TRK-011`**: Pool & Open-Water Swimming Telemetry & Lap Adjustment (pool presets, optical swim backfill, post-swim lap/distance recalculation).
* **`SYSREQ-TRK-012`**: Live HRV / RR-Interval Streaming & DFA Alpha-1 Threshold Estimation (live ECG DFA alpha-1 & ramp tests, isolated resting optical PPI).
* **`SYSREQ-TRK-013`**: Three-Tier Process-Death Session Recovery & State Restoration (explicit resume/discard across active, auto-paused, and manual-paused tiers).

---

## 3. Data Exchange and Cloud Integration System Requirements (SYSREQ-DEX-001..008)

See [`docs/system/sysreq_data_exchange.md`](system/sysreq_data_exchange.md) for full black-box specifications, stakeholder traces, and `SYS.2 BP3` analysis:
* **`SYSREQ-DEX-001`**: Multi-Format Telemetry Export Interoperability (`.fit`, `.tcx`, `.gpx`, `.csv`).
* **`SYSREQ-DEX-002`**: Multi-Format Workout Ingestion & Collision Deduplication (FIT, TCX, GPX tracks and Strava bulk `activities.csv` metadata).
* **`SYSREQ-DEX-003`**: Cloud Activity Synchronization & Rate Governance (Strava OAuth2 multipart upload, rate-limit backoff, gear, routes & segments sync).
* **`SYSREQ-DEX-004`**: Cloud Storage Synchronization & Automatic Backup (Dropbox API v2 & Google Drive REST API v3 workout & backup sync).
* **`SYSREQ-DEX-005`**: Full Application State Backup & Atomic Recovery Pipeline (`aTrainingTracker_backup.attbackup`, `1.5x` free space check, atomic staging, Zip Slip defense).
* **`SYSREQ-DEX-006`**: Credential Protection, Security Isolation & Decommissioned Boundaries (credential exclusion from local/OS backups, Health Connect consent gating, inert Runkeeper/TrainingPeaks/Pebble boundaries).
* **`SYSREQ-DEX-007`**: Polar BLE PFTP/PMD Offline Recording, Clock Sync & Post-Workout Backfill (`0000feee`, `fb005c80`, `<= 30 s` H10 / `<= 45 s` Verity Sense timeout).
* **`SYSREQ-DEX-008`**: External Elevation Model (Open-Meteo DEM) & Offline DEM Enrichment (`https://api.open-meteo.com/v1/elevation` with local cache & offline fallback).

---

## 4. Complete System Requirements Traceability Matrix

> [!NOTE]
> Automated tests under `app/src/test/.../build/System*ContractTest.kt` serve strictly as **document consistency & black-box purity checks** (verifying mandatory sections, constant parity, black-box statements, and bidirectional `SYS.1 <-> SYS.2 <-> SYS.3` parity). Behavioral system verification is anchored exclusively in **SYS.4** real-APK interface integration measures (`SYS-INT-001`..`SYS-INT-006` in [`docs/system/sys_integration_tests.md`](system/sys_integration_tests.md)) and **SYS.5** physical hardware verification cases (`SYS-VRF-001`..`SYS-VRF-010` in [`docs/system/sys_verification_protocol.md`](system/sys_verification_protocol.md)) (`ATT-9520` / `REQ-PRO-140.3`).

| Requirement ID | Stakeholder Origin | Domain | Title | Verification Method | Traced Software Realization |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `SYSREQ-TRK-001` | `STK-001` | Live Tracking | Multi-Sensor Acquisition & Profile Interoperability | SYS.4 (`SYS-INT-001`, `SYS-INT-002`) & SYS.5 (`SYS-VRF-001`) | `BANALService`, `BluetoothConstants` |
| `SYSREQ-TRK-002` | `STK-002`, `STK-004` | Live Tracking | Reconnection & Exponential Backoff Resilience | SYS.4 (`SYS-INT-001`) & SYS.5 (`SYS-VRF-002`) | `MyBTLEDevice`, `BTLERadarDevice` |
| `SYSREQ-TRK-003` | `STK-009`, `STK-012` | Live Tracking | Deterministic 1-Hz Sampling & Local Recording | SYS.4 (`SYS-INT-003`, `SYS-INT-006`) & SYS.5 (`SYS-VRF-003`) | `TrackerService`, `WorkoutSamplesDatabaseManager` |
| `SYSREQ-TRK-004` | `STK-003`, `STK-009` | Live Tracking | Multi-Source GNSS Acquisition & Position Telemetry | SYS.4 (`SYS-INT-003`) & SYS.5 (`SYS-VRF-004`) | `SpeedAndLocationDevice_GPS`, `SpeedAndLocationDevice_GoogleFused` |
| `SYSREQ-TRK-005` | `STK-002`, `STK-011`, `STK-012` | Live Tracking | Foreground Service Execution & Power Management | SYS.4 (`SYS-INT-004`) & SYS.5 (`SYS-VRF-005`) | `TrackerService`, `TrainingApplication` |
| `SYSREQ-TRK-006` | `STK-004`, `STK-012` | Live Tracking | Real-Time Sensory Alerts & Cockpit Feedback | SYS.4 (`SYS-INT-004`) & SYS.5 (`SYS-VRF-006`) | `SensorGridScreen`, `RadarEdgeOverlay` |
| `SYSREQ-TRK-007` | `STK-001`, `STK-004` | Live Tracking | Bidirectional BLE/ANT+ Radar & Light Actuation | SYS.4 (`SYS-INT-001`, `SYS-INT-002`, `SYS-INT-004`) & SYS.5 (`SYS-VRF-009`) | `RadarLightController`, `SmartBrakeLightDetector`, `ANTBikeLightDevice`, `ANTBikeRadarDevice` |
| `SYSREQ-TRK-008` | `STK-003` | Live Tracking | Barometric EKF Altitude/Slope, Climbs & Segments | SYS.4 (`SYS-INT-003`, `SYS-INT-004`, `SYS-INT-006`) & SYS.5 (`SYS-VRF-009`) | `KinematicAltitudeSlopeEkf`, `ClimbDetector`, `LiveClimbsRepository`, `LiveSegmentsRepository` |
| `SYSREQ-TRK-009` | `STK-003` | Live Tracking | Map Route Following & Turn Audio Nav | SYS.4 (`SYS-INT-003`, `SYS-INT-004`) & SYS.5 (`SYS-VRF-009`) | `GpxRouteImporter`, `TurnByTurnNavigationEngine`, `RouteDivergenceDetector`, `NavigationAudioAlertManager` |
| `SYSREQ-TRK-010` | `STK-001`, `STK-005` | Live Tracking | Smartphone IMU Kinematics, Odometry & iTPMS | SYS.4 (`SYS-INT-004`, `SYS-INT-006`) & SYS.5 (`SYS-VRF-009`) | `SpeedAndLocationDevice_ATTFused`, `QuaternionGyroProjector`, `IndirectTpmsEstimator`, `DualWheelTpmsEstimator` |
| `SYSREQ-TRK-011` | `STK-005` | Live Tracking | Pool & Open-Water Swimming Telemetry & Lap Adjust | SYS.4 (`SYS-INT-001`, `SYS-INT-006`) & SYS.5 (`SYS-VRF-009`) | `SwimWorkoutAdjustCard`, `SwimmingSection`, `PolarVeritySenseOfflineController` |
| `SYSREQ-TRK-012` | `STK-006` | Live Tracking | Live HRV / RR Streaming & DFA Alpha-1 Thresholds | SYS.4 (`SYS-INT-001`, `SYS-INT-004`, `SYS-INT-006`) & SYS.5 (`SYS-VRF-009`) | `DfaCalculator`, `HRVMetricsDevice`, `HrvSignalQualityAnalyzer`, `HrvThresholdEstimator` |
| `SYSREQ-TRK-013` | `STK-002`, `STK-012` | Live Tracking | Three-Tier Process-Death Session Recovery | SYS.4 (`SYS-INT-004`, `SYS-INT-006`) & SYS.5 (`SYS-VRF-009`) | `TrackerService`, `StartOrResumeDialog`, `MainActivityWithNavigation` |
| `SYSREQ-DEX-001` | `STK-007` | Data Exchange | Multi-Format Telemetry Export Interoperability | SYS.4 (`SYS-INT-006`) & SYS.5 (`SYS-VRF-007`) | `ExportManager`, `FileFormat`, `FitFileWriter` |
| `SYSREQ-DEX-002` | `STK-007` | Data Exchange | Multi-Format Workout Ingestion & Deduplication | SYS.4 (`SYS-INT-006`) & SYS.5 (`SYS-VRF-007`) | `LegacyImportEngine`, `StravaBulkExportImporter`, `StravaCsvParser` |
| `SYSREQ-DEX-003` | `STK-008` | Data Exchange | Cloud Activity Synchronization & Rate Governance | SYS.4 (`SYS-INT-005`) & SYS.5 (`SYS-VRF-008`) | `StravaUploader`, `StravaEquipmentSyncWorker`, `StravaRoutesSyncWorker`, `StravaSegmentsSyncWorker` |
| `SYSREQ-DEX-004` | `STK-008` | Data Exchange | Cloud Storage Synchronization & Automatic Backup | SYS.4 (`SYS-INT-005`) & SYS.5 (`SYS-VRF-008`) | `DropboxBackupManager`, `GoogleDriveBackupManager`, `GoogleDriveUploader` |
| `SYSREQ-DEX-005` | `STK-009`, `STK-010` | Data Exchange | Full State Backup & Atomic Recovery Pipeline | SYS.4 (`SYS-INT-006`) & SYS.5 (`SYS-VRF-008`) | `BackupManager`, `SecureZipExtractor` |
| `SYSREQ-DEX-006` | `STK-006`, `STK-008`, `STK-010`, `STK-011` | Data Exchange | Credential Protection & Decommissioned Boundaries | SYS.4 (`SYS-INT-005`, `SYS-INT-006`) & SYS.5 (`SYS-VRF-008`) | `AuthCredentialsStore`, `full_backup_content.xml`, `data_extraction_rules.xml` |
| `SYSREQ-DEX-007` | `STK-001`, `STK-002`, `STK-009` | Data Exchange | Polar BLE PFTP/PMD Offline Recording & 30s/45s Backfill | SYS.4 (`SYS-INT-001`, `SYS-INT-006`) & SYS.5 (`SYS-VRF-010`) | `PolarH10OfflineController`, `PolarVeritySenseOfflineController`, `PolarOfflineGattCoordinator`, `TrackerService` |
| `SYSREQ-DEX-008` | `STK-003`, `STK-008`, `STK-009` | Data Exchange | External Elevation Model (Open-Meteo DEM) & Cache | SYS.4 (`SYS-INT-005`, `SYS-INT-006`) & SYS.5 (`SYS-VRF-010`) | `ElevationService`, `ElevationCacheDatabaseManager`, `ElevationResult` |
