# System Requirements Specification: Data Exchange and Cloud Integration

**Document ID**: `DOC-SYS-DEX`  
**Version**: 2.0.31  
**ASPICE Process Areas**: SYS.2 (System Requirements Analysis, BP1–BP5)  
**Requirement Reference**: `REQ-PRO-055` (`REQ-PRO-055.1`, `REQ-PRO-055.2`), `REQ-PRO-152` (`REQ-PRO-152.2`)  
**Test Reference**: `TST-PRO-055` (`TST-PRO-055.1`–`TST-PRO-055.3`), `TST-PRO-152` (`TST-PRO-152.2`)  
**Stakeholder Baseline**: [`docs/system/stakeholder_requirements.md`](stakeholder_requirements.md) (`DOC-SYS-STK`, `STK-001`–`STK-012`)  
**Author**: Antigravity Autonomous Engineering Pair  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  
**Last-Approved-Baseline**: 2026-KW52 @ 5c891d1c  
**Working-Tip-State**: Reviewed (delta since 5c891d1c)  

---

## 1. Scope & Operational Context

This document establishes the formal, **black-box system requirements** (`SYSREQ-DEX-001` through `SYSREQ-DEX-008`) for data exchange, open-format telemetry export/import, Polar BLE PFTP/PMD offline backfill, external DEM elevation queries, cloud synchronization, atomic backup/recovery, and privacy/security boundaries in **aTrainingTracker**. Statements specify exclusively observable behavior, external protocols/formats, and measurable criteria; software realization bindings reside strictly in `* **Traced Software Components**:` and Section 3/4 traceability matrices.

These requirements satisfy ASPICE 4.0 **SYS.2 (System Requirements Analysis)** Base Practices:
* **SYS.2 BP1**: *Specify system requirements* – Define pure black-box functional, non-functional, security, and external data-exchange requirements.
* **SYS.2 BP2**: *Structure system requirements* – Organize requirements by capability domain, priority, and stakeholder origin.
* **SYS.2 BP3**: *Analyze system requirements* – Document feasibility, technical risk, and interdependencies for every system requirement.
* **SYS.2 BP5**: *Ensure consistency and bilateral traceability* – Trace upward to `STK-*` (`DOC-SYS-STK`) and downward to semantically aligned `REQ-*` software requirements.

> [!NOTE]
> `SystemDataExchangeRequirementsContractTest.kt` is a **document consistency & black-box purity check**, not a system behavioral verification measure. Behavioral verification is performed via **SYS.4** (`SYS-INT-001`, `SYS-INT-005`, `SYS-INT-006`) and **SYS.5** (`SYS-VRF-007`, `SYS-VRF-008`, `SYS-VRF-010`) (`ATT-9520` / `REQ-PRO-140.3`).

---

## 2. System Requirements Catalog

### SYSREQ-DEX-001: Multi-Format Telemetry Export Interoperability
* **Title**: Multi-Format Telemetry Export Interoperability
* **Stakeholder Requirement(s)**: `STK-007`
* **Statement**: The system SHALL export completed endurance workouts into standard open formats without loss of captured metric fidelity:
  1. *Flexible & Interoperable Data Transfer (FIT)*: Garmin FIT 2.0 binary container (`.fit`, MIME `application/vnd.ant.fit`) with valid file header, device info, 1-Hz record messages (timestamp, coordinates, distance, speed, heart rate, cadence, power, temperature, elevation), lap messages, session summary, and 16-bit CRC checksum.
  2. *Garmin Training Center XML (TCX)*: Standard XML schema (`.tcx`, MIME `application/vnd.garmin.tcx+xml`) including trackpoint extensions (`TPX`).
  3. *GPS Exchange Format (GPX)*: Open geospatial standard (`.gpx`, MIME `application/gpx+xml`) containing trackpoints, elevation, and Garmin TrackPointExtension elements.
  4. *Tabular Plaintext (CSV)*: Comma-separated values (`.csv`, MIME `text/csv`) exporting discrete 1-Hz telemetry rows for external spreadsheet or scientific analysis, alongside optional raw diagnostic sensor sidecars.
  5. Exported distance, elevation, speed, and pace values SHALL use consistent canonical metric/imperial unit formatting across all export pathways.
* **Rationale**: Athletes require vendor-neutral mobility of their training data across desktop analytics tools (e.g., GoldenCheetah), third-party ecosystems, and long-term offline archives.
* **Analysis**:
  - *Feasibility*: High — FIT 2.0 binary specification and TCX/GPX/CSV schemas are well-established open formats.
  - *Risk*: Medium — malformed FIT CRC checksums or inconsistent units would cause third-party parsers (Strava, GoldenCheetah) to reject or misread workouts.
  - *Interdependencies*: Consumes 1-Hz persisted records from `SYSREQ-TRK-003` and post-workout backfill from `SYSREQ-DEX-007`; supplies payload files to `SYSREQ-DEX-003` and `SYSREQ-DEX-004`.
* **Priority**: High
* **Verification Method**: SYS.4 (`SYS-INT-006`, `SystemInterfaceIntegrationAndroidTest.kt`, `INT-SWE-07` `FileExportersIntegrationTest.kt`) & SYS.5 (`SYS-VRF-007`)
* **Traced Software Components**: `ExportManager.java`, `FileFormat.java`, `FitFileWriter.kt`, `TCXFileWriter.kt`, `GPXFileWriter.java`, `CSVFileWriter.java`, `RawSensorFileExporter.kt`, `RawSensorSidecarFiles.kt`, `PolarRawTelemetryReader.kt`, `RadarRawTelemetryRecorder.kt`, `RadarRawSidecarRecovery.kt`, `RadarRawTelemetryRow.kt`

### SYSREQ-DEX-002: Multi-Format Workout Ingestion & Collision Deduplication
* **Title**: Multi-Format Workout Ingestion & Collision Deduplication
* **Stakeholder Requirement(s)**: `STK-007`
* **Statement**: The system SHALL ingest historical workout recordings in standard open formats (`.fit`, `.tcx`, `.gpx`) and bulk export metadata manifests (`activities.csv`):
  1. Parse discrete trackpoints, lap markers, sensor telemetry, and activity metadata into durable on-device storage while executing batch imports non-blockingly in the background.
  2. Detect collisions against existing recorded sessions using start timestamp, duration, and trajectory spatial bounding box so re-imported files do not create duplicate workouts (while optionally merging missing sensor streams when matching duplicates are detected).
* **Rationale**: Athletes migrating from other tracking devices or restoring historical platform archives must be able to import multi-year logs cleanly without duplicate entries.
* **Analysis**:
  - *Feasibility*: High — streaming XML/binary parsers handle multi-thousand-workout archives within mobile heap bounds.
  - *Risk*: Medium — timezone offsets or cold-start outlier timestamps in third-party GPX/FIT exports can defeat naive duplicate checks unless bounded tolerances and timestamp sanitization are applied.
  - *Interdependencies*: Complements `SYSREQ-DEX-001` (round-trip format parity) and feeds local history protected by `SYSREQ-DEX-005`.
* **Priority**: High
* **Verification Method**: SYS.4 (`SYS-INT-006`, `SystemInterfaceIntegrationAndroidTest.kt`, `INT-SWE-07` `FileExportersIntegrationTest.kt`) & SYS.5 (`SYS-VRF-007`)
* **Traced Software Components**: `LegacyImportEngine.kt`, `StravaBulkExportImporter.kt`, `WorkoutDataMapper.kt`, `WorkoutSamplesDatabaseManager.java`, `StravaCsvParser.kt`, `FitWorkoutParser.kt`, `GpxWorkoutParser.kt`, `TcxWorkoutParser.kt`

### SYSREQ-DEX-003: Cloud Activity Synchronization & Rate Governance
* **Title**: Cloud Activity Synchronization & Rate Governance (Strava)
* **Stakeholder Requirement(s)**: `STK-008`
* **Statement**: The system SHALL support optional cloud workout, equipment, route, and segment synchronization with the Strava v3 REST API:
  1. Authorize athlete access via OAuth2 authorization code flow with secure token refresh and build-variant-isolated callback URI redirection.
  2. Perform asynchronous multipart `.fit` workout uploads (`/api/v3/uploads`) with background status polling until remote processing confirmation.
  3. Respect Strava API 15-minute and 24-hour rate limits by classifying HTTP `429`/`5xx` responses as retryable with exponential backoff rather than dropping uploads.
  4. Synchronize athlete equipment (bikes, shoes), starred routes, and starred segments asynchronously in the background.
* **Rationale**: Social sharing, route/segment discovery, and gear mileage tracking on Strava are core athlete workflows that must remain resilient to transient network and API quota limits.
* **Analysis**:
  - *Feasibility*: High — Strava v3 REST and OAuth2 specifications are stable and verified via mocked HTTP integration tests.
  - *Risk*: Medium — exceeding API rate quotas or leaking OAuth tokens across build variants can break sync or expose credentials.
  - *Interdependencies*: Consumes `.fit` exports from `SYSREQ-DEX-001`, feeds routes/segments to `SYSREQ-TRK-008`/`SYSREQ-TRK-009`, and relies on `SYSREQ-DEX-006` for credential protection.
* **Priority**: High
* **Verification Method**: SYS.4 (`SYS-INT-005`, `SystemInterfaceIntegrationAndroidTest.kt`, `INT-SWE-08` `CloudHealthConnectIntegrationTest.kt`) & SYS.5 (`SYS-VRF-008`)
* **Traced Software Components**: `StravaUploader.kt`, `StravaHelper.kt`, `StravaUploadDbHelper.java`, `StravaEquipmentSyncWorker.kt`, `StravaRoutesSyncWorker.kt`, `StravaSegmentsSyncWorker.kt`, `AuthCredentialsStore.kt`

### SYSREQ-DEX-004: Cloud Storage Synchronization & Automatic Backup
* **Title**: Cloud Storage Synchronization & Automatic Backup (Dropbox & Google Drive)
* **Stakeholder Requirement(s)**: `STK-008`
* **Statement**: The system SHALL support automated and manual off-device cloud archiving of completed workout files and full application backups:
  1. *Dropbox*: Authorize via OAuth2 PKCE against Dropbox API v2, uploading exported workout files to user-configured folders and periodic `.attbackup` archives to `/Backups/`.
  2. *Google Drive*: Authorize via Google Sign-In against Google Drive REST API v3, uploading workout files and synchronizing application backups to `aTrainingTracker/Backups/`.
  3. Execute all cloud transfers asynchronously in the background with automatic retry on transient network unavailability without impacting live tracking.
* **Rationale**: Automated off-device cloud replication safeguards years of athlete training history against phone loss, theft, or hardware failure.
* **Analysis**:
  - *Feasibility*: High — Dropbox API v2 and Google Drive REST v3 SDK/HTTP interfaces are mature and support resumable/background execution.
  - *Risk*: Medium — large multi-hundred-megabyte backup archives over unstable mobile connections require resilient background retry and non-blocking scheduling.
  - *Interdependencies*: Uploads artifacts produced by `SYSREQ-DEX-001` and `SYSREQ-DEX-005`; relies on `SYSREQ-DEX-006` for token protection.
* **Priority**: High
* **Verification Method**: SYS.4 (`SYS-INT-005`, `SystemInterfaceIntegrationAndroidTest.kt`, `INT-SWE-08` `CloudHealthConnectIntegrationTest.kt`) & SYS.5 (`SYS-VRF-008`)
* **Traced Software Components**: `DropboxUploader.java`, `DropboxBackupManager.kt`, `GoogleDriveUploader.kt`, `GoogleDriveBackupManager.kt`, `GoogleDriveClient.kt`, `BackupWorker.kt`, `RawSensorSidecarFiles.kt`

### SYSREQ-DEX-005: Full Application State Backup & Atomic Recovery Pipeline
* **Title**: Full Application State Backup & Atomic Recovery Pipeline (`.attbackup`)
* **Stakeholder Requirement(s)**: `STK-009`, `STK-010`
* **Statement**: The system SHALL provide a self-contained, atomic full-application backup and restoration pipeline:
  1. Package all local workout databases, user configuration preferences (excluding sensitive credentials), and workout photo attachments into a single compressed archive (`aTrainingTracker_backup.attbackup`).
  2. Verify at least `1.5x` the uncompressed backup size in available destination storage before starting archive creation.
  3. Flush pending transactional database logs to a consistent ACID snapshot, write to a temporary staging archive, and atomically rename upon completion to prevent partial/corrupted backups.
  4. Validate every archive entry path during restoration to reject path-traversal attacks (Zip Slip) before writing any file to disk.
* **Rationale**: Complete disaster recovery and phone-to-phone migration require an airtight, tamper-safe, atomic local snapshot of all athlete history.
* **Analysis**:
  - *Feasibility*: High — standard ZIP archiving with WAL checkpointing, pre-flight free-space checks, and canonical path validation is deterministic and fast.
  - *Risk*: High (data integrity & security) — partial writes during low storage or unvalidated ZIP paths could corrupt all historical workouts or overwrite arbitrary app files.
  - *Interdependencies*: Protects all local state produced by `SYSREQ-TRK-003` and `SYSREQ-DEX-002`; enforces credential exclusion from `SYSREQ-DEX-006` and supplies archives to `SYSREQ-DEX-004`.
* **Priority**: High
* **Verification Method**: SYS.4 (`SYS-INT-006`, `SystemInterfaceIntegrationAndroidTest.kt`, `INT-SWE-06` `PersistenceSqliteIntegrationTest.kt`) & SYS.5 (`SYS-VRF-008`)
* **Traced Software Components**: `BackupManager.kt`, `SecureZipExtractor.kt`, `BackupRestoreViewModel.kt`, `DatabaseConnectionManager.kt`, `DatabaseSchemaRegistry.kt`

### SYSREQ-DEX-006: Credential Protection, Security Isolation & Decommissioned Boundaries
* **Title**: Credential Protection, Security Isolation & Decommissioned Platform Boundaries
* **Stakeholder Requirement(s)**: `STK-006`, `STK-008`, `STK-010`, `STK-011`
* **Statement**: The system SHALL enforce strict athlete privacy, credential isolation, consent gating, and decommissioned-interface boundaries:
  1. *Credential Exclusion*: Sensitive authentication tokens and OAuth refresh secrets SHALL be sequestered in isolated credential storage strictly excluded from `.attbackup` archives and Android OS cloud/device-transfer backups, with automatic migration and purging of any legacy credential keys.
  2. *Health Connect Consent Gating*: Exporting exercise/heart-rate records to and importing HRV/resting-heart-rate biometrics from Android Health Connect SHALL require explicit runtime user permission consent prior to any read or write.
  3. *Decommissioned Platform Boundaries*: Permanently retired third-party cloud interfaces (Runkeeper HealthGraph API, TrainingPeaks API, and PebbleKit) SHALL execute zero external network/SDK communication while preserving inert historical database columns for backward migration stability.
* **Rationale**: Backup files and OS cloud transfers must never expose OAuth secrets, health data must remain strictly opt-in, and retired third-party platforms must never cause runtime errors or break legacy upgrades.
* **Analysis**:
  - *Feasibility*: High — declarative OS backup exclusion rules, dedicated credential storage, and runtime Health Connect permission checks are natively supported on Android.
  - *Risk*: High (security & privacy) — accidental inclusion of OAuth tokens in shared `.attbackup` files or unauthorized health data access would cause severe privacy/policy violations.
  - *Interdependencies*: Constrains `SYSREQ-DEX-003`, `SYSREQ-DEX-004`, and `SYSREQ-DEX-005`, and interfaces with biometric recovery in `SYSREQ-TRK-012`.
* **Priority**: High
* **Verification Method**: SYS.4 (`SYS-INT-005`, `SYS-INT-006`, `SystemInterfaceIntegrationAndroidTest.kt`, `INT-SWE-08` `CloudHealthConnectIntegrationTest.kt`) & SYS.5 (`SYS-VRF-008`)
* **Traced Software Components**: `AuthCredentialsStore.kt`, `full_backup_content.xml`, `data_extraction_rules.xml`, `HealthConnectManager.kt`, `HealthConnectHrvImporter.kt`, `WorkoutSummariesDatabaseManager.java`

### SYSREQ-DEX-007: Polar BLE PFTP/PMD Offline Recording, Clock Sync & Post-Workout Backfill
* **Title**: Polar BLE PFTP/PMD Offline Recording, Clock Sync & Post-Workout Backfill
* **Stakeholder Requirement(s)**: `STK-001`, `STK-002`, `STK-009`
* **Statement**: The system SHALL manage on-sensor offline flash recording and post-workout telemetry backfill with compatible Polar BLE sensors over Polar File Transfer Protocol (`0000feee-0000-1000-8000-00805f9b34fb`) and Polar Measurement Data (`fb005c80-02e7-f387-1cad-8acd2d8df0c8`):
  1. Synchronize sensor clocks, arbitrate concurrent BLE GATT access, and arm/stop internal flash recording on Polar H10 and Verity Sense sensors.
  2. Upon workout completion, pause contending live high-rate inertial streams during offline file transfer and execute foreground-protected post-workout stop and backfill bounded by a `<= 5 s` stop-time connection timeout and `<= 120 s` exercise download timeout for Polar H10 (decoupled from post-fetch local storage patching and export) and `<= 45 s` for Polar Verity Sense prior to final workout export generation, merging aligned HR/RR/swim telemetry into local storage and optionally retaining raw diagnostic telemetry sidecars.
* **Rationale**: Athletes routinely lose live BLE connectivity during swimming or gym sessions; sensor-side flash recording and bounded post-workout backfill ensure gap-free workout exports.
* **Analysis**:
  - *Feasibility*: High — Polar BLE SDK `8.6.0` supports PFTP/PMD offline recording and backfill over standard Android BLE stacks.
  - *Risk*: Medium — concurrent live BLE GATT subscriptions and PFTP transfers can deadlock or time out if GATT arbitration and bounded timeouts are not strictly enforced.
  - *Interdependencies*: Coordinates GATT access with `SYSREQ-TRK-002`, executes under short-lived foreground protection (`SYSREQ-TRK-005`), supplies swim/HRV backfill for `SYSREQ-TRK-011`/`SYSREQ-TRK-012`, and completes before `SYSREQ-DEX-001` export.
* **Priority**: High
* **Verification Method**: SYS.4 (`SYS-INT-001`, `SYS-INT-006`, `SystemInterfaceIntegrationAndroidTest.kt`, `TrackerServiceIntegrationTest.kt`) & SYS.5 (`SYS-VRF-010`)
* **Traced Software Components**: `PolarH10OfflineController.kt`, `PolarVeritySenseOfflineController.kt`, `PolarOfflineHrTimestampAligner.kt`, `PolarOfflineGattCoordinator.kt`, `PolarStopCleanupGattHoldCoordinator.kt`, `PolarOfflineArmingPresenceGate.kt`, `PolarOnlineStreamingBridge.kt`, `PolarOfflineCapabilityStore.kt`, `PolarRawTelemetryRecorder.kt`, `WorkoutSamplesDatabaseManager.java`, `WorkoutSamplesHrRrBackfillHelper.kt`, `HrvPostWorkoutRecomputer.kt`, `WorkoutPostProcessingCoordinator.kt`, `WorkoutPostProcessingService.kt`, `TrackerService.java`, `BluetoothConstants.java`

### SYSREQ-DEX-008: External Elevation Model (Open-Meteo DEM) & Offline DEM Enrichment
* **Title**: External Elevation Model (Open-Meteo DEM) & Offline DEM Enrichment
* **Stakeholder Requirement(s)**: `STK-003`, `STK-008`, `STK-009`
* **Statement**: The system SHALL retrieve Digital Elevation Model (DEM) reference terrain altitudes from external HTTP services (`https://api.open-meteo.com/v1/elevation`) and optional local offline DEM elevation packs with graceful offline degradation:
  1. Query reference terrain elevations for active calibration, planned routes, and corrupted historical tracks, caching retrieved elevation tiles locally for offline reuse.
  2. When network connectivity is unavailable, degrade gracefully to cached or local offline DEM data without blocking live 1-Hz tracking or crashing background workers.
* **Rationale**: Smartphone barometers require accurate reference altitude anchoring and GPX routes lacking elevation tags benefit from authoritative terrain DEM enrichment both online and offline.
* **Analysis**:
  - *Feasibility*: High — Open-Meteo REST queries and local SRTM/Sonny `.hgt` elevation tile lookups are lightweight and cache-friendly.
  - *Risk*: Low — transient API outages or grid-step boundaries between adjacent DEM tiles must be smoothed/gated so they do not inject artificial altitude jumps.
  - *Interdependencies*: Supplies reference altitude to `SYSREQ-TRK-004` (priority ordering), `SYSREQ-TRK-008` (barometric calibration & climb validation), and `SYSREQ-TRK-009` (route elevation profiles & hillshading).
* **Priority**: Medium
* **Verification Method**: SYS.4 (`SYS-INT-005`, `SYS-INT-006`, `SystemInterfaceIntegrationAndroidTest.kt`, `INT-SWE-08` `CloudHealthConnectIntegrationTest.kt`) & SYS.5 (`SYS-VRF-010`)
* **Traced Software Components**: `ElevationService.kt`, `ElevationCacheDatabaseManager.kt`, `ElevationResult.kt`

---

## 3. External Interface & Grounded Implementation Reference Matrix

This reference table maps each black-box data-exchange requirement to its verified external standards, thresholds, and grounded software/configuration artifacts (kept outside black-box `* **Statement**:` text per `SYS.2 BP1`):

| System Requirement | Stakeholder Origin | External Format / Protocol / Threshold | Grounded Software / Configuration Binding |
| :--- | :--- | :--- | :--- |
| `SYSREQ-DEX-001` | `STK-007` | `.fit` (FIT 2.0 + CRC), `.tcx`, `.gpx`, `.csv` | `ExportManager.java`, `FileFormat.java`, `FitFileWriter.kt`, `TCXFileWriter.kt`, `GPXFileWriter.java`, `CSVFileWriter.java` |
| `SYSREQ-DEX-002` | `STK-007` | FIT/TCX/GPX track import, Strava `activities.csv`, collision dedup | `LegacyImportEngine.kt`, `StravaBulkExportImporter.kt`, `StravaCsvParser.kt`, `FitWorkoutParser.kt`, `GpxWorkoutParser.kt`, `TcxWorkoutParser.kt` |
| `SYSREQ-DEX-003` | `STK-008` | Strava API v3 `/api/v3/uploads`, OAuth2, `strava.${applicationId}`, 15m/24h rate limits | `StravaUploader.kt`, `StravaEquipmentSyncWorker.kt`, `StravaRoutesSyncWorker.kt`, `StravaSegmentsSyncWorker.kt` |
| `SYSREQ-DEX-004` | `STK-008` | Dropbox API v2 (`dropbox-core-sdk:8.0.2`, `/Backups/`); Google Drive REST v3 (`aTrainingTracker/Backups/`) | `DropboxUploader.java`, `DropboxBackupManager.kt`, `GoogleDriveUploader.kt`, `GoogleDriveBackupManager.kt`, `BackupWorker.kt` |
| `SYSREQ-DEX-005` | `STK-009`, `STK-010` | `aTrainingTracker_backup.attbackup`, `1.5x` free space, WAL flush, atomic rename, Zip Slip defense | `BackupManager.kt`, `SecureZipExtractor.kt`, `DatabaseConnectionManager.kt`, `DatabaseSchemaRegistry.kt` |
| `SYSREQ-DEX-006` | `STK-006`, `STK-008`, `STK-010`, `STK-011` | Excluded credential prefs, Health Connect consent, inert Runkeeper/TrainingPeaks/Pebble | `AuthCredentialsStore.kt`, `auth_credentials_prefs.xml`, `full_backup_content.xml`, `data_extraction_rules.xml`, `HealthConnectManager.kt`, `HealthConnectHrvImporter.kt` |
| `SYSREQ-DEX-007` | `STK-001`, `STK-002`, `STK-009` | Polar PFTP (`0000feee-...`) / PMD (`fb005c80-...`), `5 s` connect / `120 s` H10 fetch / `45 s` Verity Sense timeout | `PolarH10OfflineController.kt`, `PolarVeritySenseOfflineController.kt`, `PolarOfflineGattCoordinator.kt`, `PolarPmdStreamCoordinator.kt`, `WorkoutPostProcessingCoordinator.kt` |
| `SYSREQ-DEX-008` | `STK-003`, `STK-008`, `STK-009` | `https://api.open-meteo.com/v1/elevation`, local cache & offline `.hgt` DEM fallback | `ElevationService.kt`, `ElevationCacheDatabaseManager.kt`, `ElevationResult.kt` |

---

## 4. System-to-Software Requirement Traceability Matrix (SYS.2 BP5 -> SWE.1 BP5)

Generated deterministically from authoritative `- **System Requirement(s)**:` fields across `docs/requirements/req_*.md` (`100%` bidirectional parity with [`docs/system/system_software_traceability.md`](system_software_traceability.md)):

| System Requirement | System Title | Refining Software Requirements (`REQ-*`) | Grounded Classes & Verification Measure |
| :--- | :--- | :--- | :--- |
| `SYSREQ-DEX-001` | Multi-Format Telemetry Export | `REQ-DAT-012`, `REQ-DAT-013`, `REQ-DAT-017`, `REQ-DAT-018`, `REQ-DAT-023`, `REQ-DAT-027`, `REQ-DAT-028`, `REQ-DAT-030`, `REQ-DAT-031`, `REQ-DAT-032`, `REQ-DAT-037`, `REQ-DAT-038`, `REQ-DAT-039`, `REQ-DAT-040`, `REQ-DAT-041`, `REQ-DAT-042`, `REQ-DAT-043`, `REQ-DAT-050`, `REQ-DAT-051`, `REQ-EXP-001`, `REQ-EXP-022`, `REQ-EXP-042`, `REQ-EXP-044`, `REQ-EXP-045`, `REQ-EXP-046`, `REQ-EXP-047`, `REQ-EXP-048`, `REQ-EXP-051`, `REQ-EXP-052`, `REQ-EXP-053`, `REQ-EXP-054`, `REQ-EXP-056`, `REQ-EXP-059`, `REQ-EXP-060`, `REQ-FIL-075`, `REQ-MIG-058` | `ExportManager.java`, `FitFileWriter.kt`, `TCXFileWriter.kt`, `GPXFileWriter.java`, `CSVFileWriter.java`, `RawSensorFileExporter.kt`, `RawSensorSidecarFiles.kt`, `PolarRawTelemetryReader.kt`, `RadarRawTelemetryRecorder.kt`, `RadarRawSidecarRecovery.kt`, `RadarRawTelemetryRow.kt`, `SYS-INT-006`, `SYS-VRF-007` |
| `SYSREQ-DEX-002` | Multi-Format Workout Ingestion & Deduplication | `REQ-DAT-001`, `REQ-DAT-014`, `REQ-DAT-019`, `REQ-DAT-021`, `REQ-DAT-025`, `REQ-DAT-034`, `REQ-DAT-050`, `REQ-DAT-051`, `REQ-DAT-052`, `REQ-DAT-053`, `REQ-EXP-054`, `REQ-MIG-018`, `REQ-MIG-022`, `REQ-MIG-024`, `REQ-MIG-033`, `REQ-MIG-037`, `REQ-MIG-039`, `REQ-MIG-046`, `REQ-MIG-051`, `REQ-MIG-053`, `REQ-MIG-058`, `REQ-MIG-060`, `REQ-MIG-061`, `REQ-MIG-062`, `REQ-MIG-063`, `REQ-MIG-064`, `REQ-MIG-067`, `REQ-MIG-068`, `REQ-MIG-073` | `LegacyImportEngine.kt`, `StravaBulkExportImporter.kt`, `StravaCsvParser.kt`, `TcxParser.kt`, `LegacyTcxLapRepairInputStream.kt`, `TcxWorkoutParser.kt`, `GpxWorkoutParser.kt`, `FitWorkoutParser.kt`, `WorkoutDistanceNormalizer.kt`, `WorkoutSamplesDatabaseManager.java`, `SYS-INT-006`, `SYS-VRF-007` |
| `SYSREQ-DEX-003` | Cloud Activity Sync (Strava) | `REQ-EXP-002`, `REQ-EXP-003`, `REQ-EXP-005`, `REQ-EXP-006`, `REQ-EXP-007`, `REQ-EXP-008`, `REQ-EXP-009`, `REQ-EXP-010`, `REQ-EXP-011`, `REQ-EXP-012`, `REQ-EXP-013`, `REQ-EXP-014`, `REQ-EXP-015`, `REQ-EXP-016`, `REQ-EXP-017`, `REQ-EXP-019`, `REQ-EXP-021`, `REQ-EXP-023`, `REQ-EXP-043`, `REQ-EXP-050`, `REQ-EXP-051`, `REQ-EXP-055`, `REQ-EXP-057`, `REQ-EXT-001`, `REQ-EXT-002`, `REQ-EXT-003`, `REQ-EXT-004`, `REQ-EXT-005`, `REQ-EXT-006`, `REQ-EXT-007`, `REQ-EXT-008`, `REQ-EXT-010`, `REQ-MAP-005`, `REQ-MAP-061`, `REQ-RAD-007` | `StravaUploader.kt`, `StravaEquipmentSyncWorker.kt`, `StravaRoutesSyncWorker.kt`, `StravaSegmentsSyncWorker.kt`, `SegmentsRepository.kt`, `SYS-INT-005`, `SYS-VRF-008` |
| `SYSREQ-DEX-004` | Cloud Storage Sync (Dropbox & GDrive) | `REQ-DAT-020`, `REQ-DAT-022`, `REQ-DAT-024`, `REQ-DAT-029`, `REQ-EXP-018`, `REQ-EXP-044`, `REQ-EXP-045`, `REQ-EXP-048`, `REQ-EXP-053`, `REQ-EXP-056`, `REQ-EXP-058`, `REQ-EXP-060`, `REQ-MIG-002`, `REQ-MIG-003`, `REQ-MIG-007`, `REQ-MIG-008`, `REQ-MIG-009`, `REQ-MIG-010`, `REQ-MIG-019`, `REQ-MIG-028`, `REQ-MIG-030`, `REQ-MIG-031`, `REQ-MIG-034`, `REQ-MIG-035`, `REQ-MIG-036`, `REQ-MIG-038`, `REQ-MIG-040`, `REQ-MIG-049`, `REQ-MIG-050`, `REQ-MIG-052`, `REQ-MIG-054`, `REQ-MIG-055`, `REQ-MIG-056`, `REQ-MIG-060`, `REQ-MIG-061`, `REQ-MIG-062`, `REQ-MIG-063`, `REQ-MIG-064`, `REQ-MIG-065`, `REQ-MIG-067`, `REQ-MIG-070`, `REQ-MIG-074` | `DropboxBackupManager.kt`, `GoogleDriveBackupManager.kt`, `DropboxUploader.java`, `GoogleDriveUploader.kt`, `AutoImportManager.kt`, `AutoImportSyncStateStore.kt`, `AutoImportForegroundObserver.kt`, `CloudWorkoutSourceScanner.kt`, `RawSensorSidecarFiles.kt`, `BackupWorker.kt`, `SYS-INT-005`, `SYS-VRF-008` |
| `SYSREQ-DEX-005` | Full State Backup & Atomic Recovery | `REQ-DAT-004`, `REQ-DAT-005`, `REQ-DAT-006`, `REQ-DAT-007`, `REQ-DAT-008`, `REQ-DAT-009`, `REQ-DAT-011`, `REQ-DAT-015`, `REQ-DAT-016`, `REQ-DAT-020`, `REQ-DAT-026`, `REQ-DAT-033`, `REQ-DAT-035`, `REQ-DAT-036`, `REQ-DAT-044`, `REQ-DAT-048`, `REQ-DAT-050`, `REQ-DAT-051`, `REQ-DAT-052`, `REQ-DAT-053`, `REQ-DAT-056`, `REQ-EXP-054`, `REQ-MAP-066`, `REQ-MIG-001`, `REQ-MIG-004`, `REQ-MIG-005`, `REQ-MIG-006`, `REQ-MIG-011`, `REQ-MIG-012`, `REQ-MIG-013`, `REQ-MIG-014`, `REQ-MIG-015`, `REQ-MIG-016`, `REQ-MIG-017`, `REQ-MIG-020`, `REQ-MIG-021`, `REQ-MIG-023`, `REQ-MIG-025`, `REQ-MIG-026`, `REQ-MIG-027`, `REQ-MIG-029`, `REQ-MIG-032`, `REQ-MIG-041`, `REQ-MIG-042`, `REQ-MIG-043`, `REQ-MIG-044`, `REQ-MIG-045`, `REQ-MIG-047`, `REQ-MIG-048`, `REQ-MIG-057`, `REQ-MIG-061`, `REQ-MIG-065`, `REQ-MIG-066`, `REQ-MIG-067`, `REQ-MIG-069`, `REQ-MIG-071`, `REQ-MIG-072`, `REQ-MIG-073`, `REQ-MIG-074` | `BackupManager.kt`, `BackupOrchestrator.kt`, `MigrationEngine.kt`, `ImportEngine.kt`, `DatabaseBackfillManager.kt`, `DistanceOffsetBackfillHelper.kt`, `RestoreJournalManager.kt`, `SecureZipExtractor.kt`, `BackupRestoreViewModel.kt`, `ImportMappingDialog.kt`, `StravaBulkExportGuideBottomSheet.kt`, `StravaBulkExportBrowserLauncher.kt`, `DatabaseConnectionManager.kt`, `DatabaseSchemaRegistry.kt`, `SYS-INT-006`, `SYS-VRF-008` |
| `SYSREQ-DEX-006` | Security Isolation & Credentials Shield | `REQ-DAT-024`, `REQ-DAT-056`, `REQ-EXP-020`, `REQ-EXT-009`, `REQ-EXT-011`, `REQ-EXT-012`, `REQ-MIG-061`, `REQ-MIG-066`, `REQ-MIG-067`, `REQ-MIG-069`, `REQ-MIG-072` | `AuthCredentialsStore.kt`, `full_backup_content.xml`, `data_extraction_rules.xml`, `HealthConnectHrvImporter.kt`, `SYS-INT-005`, `SYS-INT-006`, `SYS-VRF-008` |
| `SYSREQ-DEX-007` | Polar BLE PFTP/PMD Offline Backfill (120s H10 / 45s Verity) | `REQ-CON-045`, `REQ-CON-049`, `REQ-CON-050`, `REQ-CON-066`, `REQ-CON-067`, `REQ-CON-069`, `REQ-CON-070`, `REQ-CON-073`, `REQ-CON-080`, `REQ-CON-081`, `REQ-EXP-044`, `REQ-TRK-084`, `REQ-TRK-091`, `REQ-TRK-093`, `REQ-TRK-109` | `PolarH10OfflineController.kt`, `PolarVeritySenseOfflineController.kt`, `PolarOfflineHrTimestampAligner.kt`, `PolarOfflineGattCoordinator.kt`, `PolarStopCleanupGattHoldCoordinator.kt`, `PolarOfflineArmingPresenceGate.kt`, `PolarOnlineStreamingBridge.kt`, `PolarPmdStreamCoordinator.kt`, `WorkoutSamplesDatabaseManager.java`, `WorkoutSamplesHrRrBackfillHelper.kt`, `HrvPostWorkoutRecomputer.kt`, `WorkoutPostProcessingCoordinator.kt`, `RawSidecarFinalizationHandle.kt`, `TrackerService.java`, `SYS-INT-001`, `SYS-INT-006`, `SYS-VRF-010` |
| `SYSREQ-DEX-008` | External Elevation Model (Open-Meteo DEM) | `REQ-CLM-009`, `REQ-CLM-012`, `REQ-DAT-014`, `REQ-FIL-072`, `REQ-MAP-025`, `REQ-MAP-080`, `REQ-MAP-081`, `REQ-MAP-087`, `REQ-SEN-025`, `REQ-TRK-024` | `ElevationService.kt`, `ElevationCacheDatabaseManager.kt`, `ElevationResult.kt`, `SYS-INT-005`, `SYS-INT-006`, `SYS-VRF-010` |

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-11-16 | AI Agent | `ATT-6142` | Prior system specification baseline. |
| `1.1.0` | 2026-11-17 | AI Agent (`ATT-8164`) | `ATT-8164` | Standardized `DOC-SYS-DEX` header, bumped version, reset status to `Reviewed` (`Pending PO Sign-Off`). |
| `1.2.0` | 2026-11-18 | AI Agent (`ATT-8201`) | `ATT-8201` | Added `SYSREQ-DEX-007` (Polar BLE PFTP/PMD offline recording & 30s backfill) and `SYSREQ-DEX-008` (Open-Meteo DEM elevation & spatial cache healing) and updated matrices. |
| `1.2.1` | 2026-11-18 | AI Agent (`ATT-8201`) | `ATT-8201` | Cold Stage 6 heal: distinguished Polar H10 `30_000L` (`30s`) vs. Verity Sense `45_000L` (`45s`) `BACKFILL_TIMEOUT_MS` in `SYSREQ-DEX-007` and updated pre-split shard references to `req_data_migration_export_part1/2.md`. |
| `1.2.2` | 2026-11-20 | Lane A Author (`ATT-9154`, `--as agent1`) | `ATT-9154` | Refined `SYSREQ-DEX-007` for asynchronous foreground-protected post-workout Polar backfill prior to `ExportManager` export generation and linked `REQ-TRK-091` in §3/§4 (`Rule 81`: new `.kt` filenames deferred until Stage 4). |
| `1.2.3` | 2026-11-20 | Lane B Author (`ATT-9175`, `--as agent1`) | `ATT-9175` | Linked `REQ-SET-120` and grounded `PolarOfflineGattCoordinator.kt` / `PolarOnlineStreamingBridge.kt` under `SYSREQ-DEX-007` in §3/§4 parity (`Rule 81`). |
| `1.2.4` | 2026-11-21 | Lane B Author (`ATT-9348`, `--as agent1`) | `ATT-9348` | Linked `REQ-EXP-045` (`RawSensorSidecarFiles.kt`, `RawSensorFileExporter.kt`, `DropboxUploader.java`, `GoogleDriveUploader.kt`) under `SYSREQ-DEX-001` and `SYSREQ-DEX-004` in §3/§4 parity. |
| `1.2.5` | 2026-11-21 | Lane B Author (`ATT-9349`, `--as agent1`) | `ATT-9349` | Linked `REQ-EXP-046` (`PolarRawTelemetryReader.kt`, `PolarRawMetadata.kt`) under `SYSREQ-DEX-001` in §3/§4 parity. |
| `1.2.6` | 2026-11-23 | Lane 2 Author (`ATT-9612`, `--as agent1`) | `ATT-9612` | Linked `REQ-SET-129` under `SYSREQ-DEX-007` in §3/§4 parity for Polar retry sync GATT quiescence, mid-wait disconnect recovery, and mid-discovery feature readiness (`Rule 8.7`). |
| `1.2.7` | 2026-11-23 | Sprint Coordinator (`ATT-9657`) | `ATT-9657` | Tier-2 SYSREQ traceability reconciliation: linked `REQ-EXP-047` (`ATT-9604`) under `SYSREQ-DEX-001` and `REQ-EXP-048` (`ATT-9613`) under `SYSREQ-DEX-001`/`SYSREQ-DEX-004` in §3/§4 parity. |
| `1.2.8` | 2026-11-23 | Lane 2 Author (`ATT-9611`, `--as agent1`) | `ATT-9611` | Linked `REQ-SET-130` and grounded `PolarOfflineHrTimestampAligner.kt` / `WorkoutSamplesDatabaseManager.java` under `SYSREQ-DEX-007` in §2/§3/§4 parity (`Rule 8.7`). |
| `1.2.9` | 2026-11-27 | Lane 2 Author (`ATT-9520`, `--as agent1`) | `ATT-9520` | Updated all 8 `SYSREQ-DEX-001`..`SYSREQ-DEX-008` Verification Method fields and §4 matrix to point to real `SYS.4` (`SYS-INT-001`, `SYS-INT-005`, `SYS-INT-006`) and `SYS.5` (`SYS-VRF-007`, `SYS-VRF-008`, `SYS-VRF-010`) measures instead of doc-lint `SystemDataExchangeRequirementsContractTest` (`REQ-PRO-140.3`). |
| `1.2.10` | 2026-12-03 | Lane 3 Author (`ATT-10007`, `--as agent1`) | `ATT-10007` | Linked `REQ-SET-141` and grounded `WorkoutSamplesHrRrBackfillHelper.kt` & `HrvPostWorkoutRecomputer.kt` under `SYSREQ-DEX-007` in §2/§3/§4 parity (`Rule 8.7`). |
| `2.0.0` | 2026-12-07 | Lane 1 Author (`ATT-9521`, `--as agent1`) | `ATT-9521` | Rewrote all 8 `SYSREQ-DEX-*` statements pure black-box (eliminating internal class/file/constant leaks), added upward `STK-*` stakeholder traces (`DOC-SYS-STK`) and `SYS.2 BP3` Analysis (Feasibility, Risk, Interdependencies), and synchronized §4 matrix 1:1 with authoritative reverse links (`0` mismatches; Finding `C-07`). |
| `2.0.1` | 2026-12-10 | Lane 3 Author (`ATT-10383`, `--as agent1`) | `ATT-10383` | Updated `SYSREQ-DEX-007` (black-box statement + §3/§4 reference tables) to reflect Polar PMD quiescence during offline PFTP transfer and Polar H10's decoupled `<= 5 s` connect / `<= 120 s` download budget with post-yield local storage patching (`REQ-SET-148`). |
| `2.0.2` | 2026-12-10 | Lane 1 Author (`ATT-10433`, `--as agent1`) | `ATT-10433` | Linked `REQ-CON-070` under `SYSREQ-DEX-007` in §4 parity (`Rule 8.7`: new helper `.kt` filenames deferred until Stage 4). |
| `2.0.3` | 2026-12-11 | Lane 2 Author (`ATT-10423`, `--as agent1`) | `ATT-10423` | Linked `REQ-CON-073` (`BleScanCoordinator.kt`, `PolarSearchPreScanCoordinator.kt`, `PolarOnlineStreamingBridge.kt`, `PolarOfflineGattCoordinator.kt`, `BTSearchForNewDevicesEngine.java`) under `SYSREQ-DEX-007` in §4 parity and reset `Approver` to `Pending PO Sign-Off` per §5.13. |
| `2.0.4` | 2026-12-11 | Lane 1 Author (`ATT-10193`, `--as agent1`) | `ATT-10193` | Linked `REQ-EXP-055` (`StravaUploader.kt`, `StravaEquipmentSyncWorker.kt`) under `SYSREQ-DEX-003` in §4 parity. |
| `2.0.5` | 2026-12-11 | Lane 2 Author (`ATT-10198`, `--as agent1`) | `ATT-10198` | Linked `REQ-MIG-065` (`BackupManager.kt`, `BackupOrchestrator.kt`, `DropboxBackupManager.kt`, `GoogleDriveBackupManager.kt`, `BackupWorker.kt`) under `SYSREQ-DEX-004` and `SYSREQ-DEX-005` in §4 parity. |
| `2.0.6` | 2026-12-11 | Lane 1 Author (`ATT-10199`, `--as agent1`) | `ATT-10199` | Linked `REQ-MIG-066` (`MigrationEngine.kt`, `RestoreJournalManager.kt`, `DatabaseSchemaRegistry.kt`, `SecureZipExtractor.kt`, `AuthCredentialsStore.kt`) under `SYSREQ-DEX-005` and `SYSREQ-DEX-006` in §4 parity. |
| `2.0.7` | 2026-12-12 | Lane 2 Author (`ATT-10200`, `--as agent1`) | `ATT-10200` | Linked `REQ-MIG-067` (`BackupRestoreViewModel.kt`, `SafDirectoryScanner.kt`, `ImportBackupTabsScreen.kt`, `AutoImportTabContent.kt`, `BackupTabContent.kt`, `SecureZipExtractor.kt`) under `SYSREQ-DEX-002`, `SYSREQ-DEX-004`, `SYSREQ-DEX-005`, and `SYSREQ-DEX-006` in §4 parity (`Rule 8.7`: extracted `.kt` filename deferred until Stage 4). |
| `2.0.8` | 2026-12-12 | Lane 2 Author (`ATT-10200`, `--as agent1`) | `ATT-10200` | Grounded extracted `ImportMappingDialog.kt` under `SYSREQ-DEX-005` in §4 after Stage 4 construction (`Rule 8.7`). |
| `2.0.9` | 2026-12-14 | Lane 1 Author (`ATT-10547`, `--as agent1`) | `ATT-10547` | Linked `REQ-EXP-056` under `SYSREQ-DEX-001` and `SYSREQ-DEX-004` in §4 parity for `.radar_raw.csv.gz` sidecar export, salvage, and cloud upload (`Rule 8.7`: net-new `.kt` filenames deferred until Stage 4). |
| `2.0.10` | 2026-12-14 | Lane 1 Author (`ATT-10547`, `--as agent1`) | `ATT-10547` | Grounded Stage 4 raw cycling radar sidecar components (`RadarRawTelemetryRecorder.kt`, `RadarRawSidecarRecovery.kt`, `RadarRawTelemetryRow.kt`) under `SYSREQ-DEX-001` in §2/§4 (`Rule 8.7`). |
| `2.0.11` | 2026-12-16 | Lane 3 Author (`ATT-10232`, `--as agent1`) | `ATT-10232` | Linked `REQ-MAP-087` under `SYSREQ-DEX-008` in §4 parity for Skadi DEM redirect host allowlisting and cancellation/error propagation (`Rule 8.7`: zero net-new production filenames). |
| `2.0.12` | 2026-12-16 | Lane 1 Author (`ATT-10247`, `--as agent1`) | `ATT-10247` | Linked `REQ-EXP-057` (`SegmentsRepository.kt`, `StravaSegmentsSyncWorker.kt`) under `SYSREQ-DEX-003` in §4 parity (`Rule 8.7`: zero net-new production filenames). |
| `2.0.13` | 2026-12-16 | Lane 3 Author (`ATT-10250`, `--as agent1`) | `ATT-10250` | Linked `REQ-CLM-012` under `SYSREQ-DEX-008` in §4 parity for DEM-calibrated FIETS categorization, title regeneration, and memory-bounded cleanup (`Rule 8.7`: zero net-new production filenames). |
| `2.0.14` | 2026-12-17 | Lane 1 Author (`ATT-10626`, `--as agent1`) | `ATT-10626` | Linked `REQ-EXP-058` (`DropboxUploader.java`) under `SYSREQ-DEX-004` in §4 parity (`Rule 8.7`: zero net-new production filenames). |
| `2.0.15` | 2026-12-17 | Lane 1 Author (`ATT-10625`, `--as agent1`) | `ATT-10625` | Linked `REQ-EXP-059` (`PolarRawMetadata.kt`, `PolarRawTelemetryRecorder.kt`, `PhoneRawMetadata.kt`, `SmartphoneRawTelemetryRecorder.kt`) under `SYSREQ-DEX-001` in §4 parity (`Rule 8.7`: zero net-new production filenames). |
| `2.0.16` | 2026-12-18 | Lane 2 Author (`ATT-10640`, `--as agent1`) | `ATT-10640` | Linked `REQ-MIG-068` (`TcxParser.kt`, `LegacyTcxLapRepairInputStream.kt`, `TcxWorkoutParser.kt`) under `SYSREQ-DEX-002` in §4 parity (`Rule 8.7`). |
| `2.0.17` | 2026-12-18 | Lane 3 Author (`ATT-10717`, `--as agent1`) | `ATT-10717` | Linked `REQ-CON-080` (`PolarH10OfflineController.kt`, `PolarVeritySenseOfflineController.kt`, `PolarOfflineGattCoordinator.kt`) under `SYSREQ-DEX-007` in §4 parity (`Rule 8.7`: net-new helper `.kt` filename deferred until Stage 4). |
| `2.0.18` | 2026-12-19 | Lane 3 Author (`ATT-10728`, `--as agent1`) | `ATT-10728` | Linked `REQ-TRK-109` (`WorkoutPostProcessingCoordinator.kt`, `TrackerService.java`) under `SYSREQ-DEX-007` in §4 parity (`Rule 8.7`: net-new helper `.kt` filename deferred until Stage 4). |
| `2.0.19` | 2026-12-19 | Lane 3 Author (`ATT-10728`, `--as agent1`) | `ATT-10728` | Grounded `RawSidecarFinalizationHandle.kt` under `SYSREQ-DEX-007` alongside `[Verified]` `REQ-TRK-109`. |
| `2.0.20` | 2026-12-19 | Lane 2 Author (`ATT-10729`, `--as agent1`) | `ATT-10729` | Linked `REQ-CON-081` (`PolarVeritySenseOfflineController.kt`, `PolarH10OfflineController.kt`, `PolarOfflineGattCoordinator.kt`, `PolarOnlineStreamingBridge.kt`) under `SYSREQ-DEX-007` in §4 parity (`Rule 8.7`: net-new extracted hold coordinator `.kt` filename deferred until Stage 4). |
| `2.0.21` | 2026-12-19 | Lane 3 Author (`ATT-10729`, `--as agent1`) | `ATT-10729` | Grounded `PolarStopCleanupGattHoldCoordinator.kt` under `SYSREQ-DEX-007` in §4 parity (`Rule 8.7`, `REQ-CON-081`). |
| `2.0.22` | 2026-12-21 | Lane 2 Author (`ATT-10678`, `--as agent1`) | `ATT-10678` | Linked `REQ-MIG-069` (`DatabaseSchemaRegistry.kt`, `BackupManager.kt`, `MigrationEngine.kt`) under `SYSREQ-DEX-005` and `SYSREQ-DEX-006` in §4 parity (`Rule 8.7`: zero net-new production filenames). |
| `2.0.23` | 2026-12-22 | Lane 3 Author (`ATT-10859`, `--as agent1`) | `ATT-10859` | Linked `REQ-MIG-070` (`AutoImportManager.kt`, `CloudWorkoutSourceScanner.kt`, `GoogleDriveClient.kt`) under `SYSREQ-DEX-004` in §4 parity (`Rule 8.7`: net-new helper `.kt` filenames deferred until Stage 4). |
| `2.0.24` | 2026-12-22 | Lane 3 Author (`ATT-10859`, `--as agent1`) | `ATT-10859` | Grounded Stage 4 components `AutoImportManager.kt`, `AutoImportSyncStateStore.kt`, `AutoImportForegroundObserver.kt`, and `CloudWorkoutSourceScanner.kt` under `SYSREQ-DEX-004` in §4 (`Rule 8.7`, `REQ-MIG-070`). |
| `2.0.25` | 2026-12-23 | Lane 3 Author (`ATT-10637`, `--as agent1`) | `ATT-10637` | Linked `REQ-MIG-071` and grounded `StravaBulkExportGuideBottomSheet.kt` and `StravaBulkExportBrowserLauncher.kt` under `SYSREQ-DEX-005` in §4 parity (`Rule 8.7`). |
| `2.0.26` | 2026-12-23 | Lane 3 Author (`ATT-10677`, `--as agent1`) | `ATT-10677` | Linked `REQ-MIG-072` (`SecureZipExtractor.kt`) under `SYSREQ-DEX-005` and `SYSREQ-DEX-006` in §4 parity (`Rule 8.7`: zero net-new production filenames). |
| `2.0.27` | 2026-12-23 | Lane 3 Author (`ATT-10735`, `--as agent1`) | `ATT-10735` | Linked `REQ-MIG-073` (`TcxWorkoutParser.kt`, `GpxWorkoutParser.kt`, `FitWorkoutParser.kt`, `LegacyImportEngine.kt`, `DatabaseBackfillManager.kt`, `MigrationEngine.kt`, `ImportEngine.kt`) under `SYSREQ-DEX-002` and `SYSREQ-DEX-005` in §4 parity (`Rule 8.7`: net-new helper `.kt` filenames deferred until Stage 4). |
| `2.0.28` | 2026-12-23 | Lane 3 Author (`ATT-10735`, `--as agent1`) | `ATT-10735` | Grounded Stage 4 components `WorkoutDistanceNormalizer.kt` (`SYSREQ-DEX-002`) and `DistanceOffsetBackfillHelper.kt` (`SYSREQ-DEX-005`) in §4 (`Rule 8.7`, `REQ-MIG-073`). |
| `2.0.29` | 2026-12-25 | Lane 1 Author (`ATT-10258`, `--as agent1`) | `ATT-10258` | Linked `[Planned]` `REQ-EXP-060` (`ExportManager.java`, `ExportStatusGroup.kt`, `ExportStatusDataProvider.kt`, `ExportStatusRepository.kt`, `ExportNotificationManager.kt`) under `SYSREQ-DEX-001` and `SYSREQ-DEX-004` in §4 parity (`Rule 8.7`: zero net-new production filenames). |
| `2.0.30` | 2026-12-29 | Lane 1 Author (`ATT-11014`, `--as agent1`) | `ATT-11014` | Linked `[Planned]` `REQ-DAT-056` (`MigrationEngine.kt`, `AuthCredentialsStore.kt`) under `SYSREQ-DEX-005` and `SYSREQ-DEX-006` in §4 parity (`Rule 8.7`: zero net-new production filenames). |
| `2.0.31` | 2027-01-01 | Lane 1 Author (`ATT-11023`, `--as agent1`) | `ATT-11023` | Linked `[Verified]` `REQ-MIG-074` (`DropboxBackupManager.kt`) under `SYSREQ-DEX-004` and `SYSREQ-DEX-005` in §4 parity (`Rule 8.7`: zero net-new production filenames). |
| `2.0.31` | 2027-01-01 | Lane 3 Author (`ATT-11119`, `--as agent1`) | `ATT-11119` | Retroactive monotonic `**Version**` header bump (`2.0.30` -> `2.0.31`) for `ATT-11023` (`e7ba8125`) chunked Dropbox Upload Sessions (`REQ-PRO-120.2`). |
