# Stage 1: Problem Domain & Gap Analysis — ATT-10547: Raw Cycling Radar Telemetry Sidecars (`.radar_raw.csv.gz`)

**Ticket**: `ATT-10547` (`5 SP`, `Feature`, `tier-a`) | **Epic**: `ATT-1286` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-14_02_Spät` | **Branch**: `feature/ATT-10547` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-14

---

## 1. Domain Gap & Motivation
1. **No Raw Radar Frame Capture**: `SmartphoneRawTelemetryRecorder.kt` (`files/raw_sensor/<fileBaseName>.phone_raw.csv.gz`) and `PolarRawTelemetryRecorder.kt` (`.polar_raw.csv.gz`) capture high-rate IMU/GNSS/Polar streams synchronized to `CLOCK_BOOTTIME` (`SystemClock.elapsedRealtimeNanos()`), while `BTLERadarDevice.java` (BLE V2 `6a4e3204`, BLE V1 `6a4e3203`) and `ANTBikeRadarDevice.kt` (ANT+ Pages `0x30`/`0x31`) discard raw wire payloads and 4–8 Hz multi-target trajectories after publishing to `RadarStateRepository` and 1-Hz `RadarWindowAggregator`.
2. **Offline Correlation Gap**: Without a `CLOCK_BOOTTIME`-synchronized `.radar_raw.csv.gz` sidecar paired with `.phone_raw.csv.gz`, real-world rides (curves, weaves, overtakes) cannot be deterministically replayed against 50 Hz EKF/gyro/GNSS trajectories for latency measurement, curve-compensation tuning, or mount-angle calibration.

---

## 2. Independent Peer Review & Verification (4-Augen-Prinzip — Rules 69 & 70)
Audited `SmartphoneRawTelemetryRecorder.kt` (`875` LoC), `PhoneRawSidecarRecovery.kt` (`225`), `PhoneRawTelemetryRow.kt` (`169`), `PhoneRawMetadata.kt` (`132`), `RawSensorSidecarFiles.kt` (`162`), `RawSidecarAtomicFileMover.kt` (`60`), `PolarRawTelemetryRecorder.kt` (`1,054`), `PolarRawTelemetryPruner.kt` (`176`), `BTLERadarDevice.java` (`1,495`), `ANTBikeRadarDevice.kt` (`702`), `RadarState.kt` (`148`), `TrackerService.java` (`3,202`), `RawSensorFileExporter.kt` (`51`), `DropboxUploader.java` (`118`), `GoogleDriveUploader.kt` (`170`), `SensorDiagnosticBundlePackager.kt` (`230`), `ArchitectureConformanceContractTest.kt` (`830`), and `full_backup_content.xml` / `data_extraction_rules.xml`:
1. **Code-Grounding Correction (`Rule 8.7`)**: The ANT+ radar driver is Kotlin **`ANTBikeRadarDevice.kt`** (`702` LoC), not `.java`.
2. **Critical LoC Headroom Discovery (`REQ-PRO-129.2`)**: `BTLERadarDevice.java` stands at **`1,495 / 1,500` LoC** (non-monolith ceiling = `1,500` LoC -> only `5` lines headroom!). Hook calls must be ultra-compact 1-liners into `RadarRawTelemetryRecorder` with trivial brace compaction keeping `BTLERadarDevice.java <= 1,498 / 1,500` LoC. `TrackerService.java` stands at `3,202 / 3,220` LoC (`18` lines headroom -> `+3` single-line calls keep it `<= 3,206 / 3,220`).
3. **Session-Owned Lifecycle Enables Disconnect/Transport-Switch Resilience**: Binding `RadarRawTelemetryRecorder` start/resume/stop to `TrackerService` (`createNewWorkout`, `restoreResumedRrAndRecordersOnDb`, `endWorkout`) alongside `SmartphoneRawTelemetryRecorder` — rather than to individual BLE/ANT+ device instances — guarantees mid-ride BLE disconnects/reconnects and BLE $\leftrightarrow$ ANT+ switches continue writing uninterrupted into one gzip archive. Lazy `.tmp` opening on first frame guarantees non-radar rides create `0` files even when opted in.
4. **Per-Transport Wire-vs-Target Fidelity**:
   * *BLE V2 (`6a4e3204`)*: 2B heartbeats, 5/6B status frames, and unparsed frames record raw hex with `targetCount = 0`; `2 + 9*N` frames record 1 row per target (`targetIndex = 0..N-1`) sharing monotonic `frameSeq`.
   * *BLE V1 (`6a4e3203`)*: 1B heartbeats and 6B sector amplitude frames (`isV1SectorPacket`, which carry no target triplets in wire bytes) record raw hex with `targetCount = 0` so stale carried-over tracks are never duplicated; threat frames record parsed targets.
   * *ANT+ (`0x30`/`0x31`)*: `parseTargetsPage` updates one 4-target bank in shared `activeTargets`; recording strictly the targets decoded from *that* page (or `targetCount = 0` on clear page) keeps wire hex and target rows 1:1.
5. **Rule 68 Side-Effect Audit**: Extending `RawSensorSidecarFiles` (`resolveExportableSidecars`, `resolveRadarRawSidecar`, `hasAnySidecar`, `getAllSidecarAndTmpFiles`, `isManagedSidecarFile`, `extractFileBaseName`) automatically covers `RawSensorFileExporter`, `DropboxUploader`, `GoogleDriveUploader`, and `PolarRawTelemetryPruner` (retention pruning + `WorkoutDeletionCoordinator` cascade delete). `full_backup_content.xml` and `data_extraction_rules.xml` already exclude the entire `files/raw_sensor` directory. Updating `SensorDiagnosticBundlePackager.kt` to bundle `.radar_raw.csv.gz` (zero GPS coords) alongside `.polar_raw.csv.gz` prevents empty diagnostic ZIPs when `hasAnySidecar` is `true` for radar-only sidecars.

---

## 3. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-EXP-056` extending `REQ-EXP-045` (`ATT-9348`, smartphone raw sidecars) and `REQ-EXP-044` (`ATT-8020`, `RAW_SENSOR` export & diagnostic ZIP) across `banalservice/devices/raw/`, `BTLERadarDevice.java`, `ANTBikeRadarDevice.kt`, `TrackerService.java`, `RawSensorSidecarFiles.kt`, and `SensorDiagnosticBundlePackager.kt`.
2. **Historical Origin & Commit Trace**: `ATT-8019`/`ATT-8020` established `files/raw_sensor/`, `FileFormat.RAW_SENSOR`, and `PolarRawTelemetryPruner`; `ATT-9348` generalized `RawSensorSidecarFiles` for multi-sidecar `.phone_raw.csv.gz` capture on `CLOCK_BOOTTIME`; `ATT-9578` (`REQ-SET-131`) made `isRecordSmartphoneRawTelemetryEnabled` O(1) lock-free; `ATT-10115` (`REQ-SET-147.3`) introduced `RawSidecarAtomicFileMover` and outside-lock session draining.
3. **Root Reason for Existing Formulation**: Keeping high-rate raw telemetry in gzipped sidecars outside SQLite prevents `WorkoutSamples.db` bloat, while strict opt-in + lazy open + bounded `DROP_OLDEST` channels protect real-time BLE/ANT+ callbacks and heap budgets.
4. **Preservation of Core Invariants**: Zero changes to SQLite schemas, `FileFormat.RAW_SENSOR` enum, existing `.polar_raw.csv.gz`/`.phone_raw.csv.gz` schemas, `includeGps` privacy gating for `.phone_raw.csv.gz`, or live radar alerts/overlay/1-Hz scalar metrics.

---

## 4. Scope Bounding & Complexity Assessment (`ATT-1250`, `REQ-PRO-029`)
* **In Scope (`5 SP`, `tier-a`, no split)**: Pure-JVM `RadarRawTelemetryRow.kt` (`RadarRawProtocol`, `RadarRawMetadata`, 18-col CSV + hex), `RadarRawSidecarRecovery.kt`, `RadarRawTelemetryRecorder.kt`, opt-in `TrackerService` session hooks, `BTLERadarDevice` (V2/V1) & `ANTBikeRadarDevice` (`0x30`/`0x31`) non-blocking hooks, `RawSensorSidecarFiles` + `SensorDiagnosticBundlePackager` parity, SWE.2/SWE.3 living doc updates, and full unit/contract test suite.
* **Out of Scope**: SQLite schema changes, new UI settings toggles (`0` string changes), offline radar replay CLI/visualization, and live radar alert/overlay behavior changes.

---

## Change-Request Impact Analysis
* **Affected Requirements**: Reserves net-new `REQ-EXP-056` (`.1`–`.4`) & `TST-EXP-056` (`.1`–`.4`) in `docs/requirements/req_data_migration_export_part2.md` & `docs/tests/tst_data_migration_export.md`. **SYS.2/SYS.3 Impact (`REQ-PRO-131.4`)**: Taps existing BLE V1/V2 (`6a4e3203`/`6a4e3204`) and ANT+ (`0x28` pages `0x30`/`0x31`) radar streams with zero new manifest permissions/RF profiles; updates `SYSREQ-TRK-001`, `SYSREQ-DEX-001`, and `SYSREQ-DEX-004` traceability rows in `docs/system/sysreq_live_tracking.md`, `docs/system/sysreq_data_exchange.md`, and `docs/system/system_software_traceability.md` (deferring net-new `.kt` filenames in `docs/system/` & `docs/architecture.md` until Stage 4 per `Rule 8.7`).
* **Affected Architecture Elements**: New `RadarRawTelemetryRow.kt`, `RadarRawSidecarRecovery.kt`, `RadarRawTelemetryRecorder.kt` (`banalservice/devices/raw/`); updates to `RawSensorSidecarFiles.kt`, `BTLERadarDevice.java` (`<= 1,500` LoC), `ANTBikeRadarDevice.kt`, `TrackerService.java` (`<= 3,220` LoC), `SensorDiagnosticBundlePackager.kt`; SWE.2 `docs/architecture.md` & SWE.3 `docs/architecture/detailed_design/{tracker_service.md, banal_service.md}`.
* **Verification Impact & Test Surface**: Net-new `RadarRawTelemetryRecorderTest`, `RadarRawSidecarRecoveryTest`, `RawSensorSidecarFilesTest`; extensions to `BTLERadarDeviceTest`, `ANTBikeRadarDeviceTest`, `PolarRawTelemetryPrunerTest`, `RawSensorFileExporterTest`, `SensorDiagnosticBundlePackagerTest`, plus `ArchitectureConformanceContractTest` and `DetailedDesignParityContractTest`.
* **Risk Assessment & Invariants**: **HIGH (`tier-a`)** — touches BLE/ANT+ radar drivers, concurrent async gzip I/O, crash salvage, and `TrackerService` lifecycle. Mitigated by lock-free `activeRecorder == null` fast-path, bounded `Channel(8192, DROP_OLDEST)`, outside-lock `stopBlocking` with `CountDownLatch`/`sessionGeneration` fencing, `RawSidecarAtomicFileMover`, strict LoC ceilings, and Gate 3 review before any `app/src/` edits.
