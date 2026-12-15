# Stage 2 Requirement & Test Specification: ATT-10547 — Raw Cycling Radar Telemetry Sidecars (`.radar_raw.csv.gz`)

**Ticket**: [ATT-10547](https://atrainingtracker.atlassian.net/browse/ATT-10547) | **Parent Epic**: [ATT-1286](https://atrainingtracker.atlassian.net/browse/ATT-1286) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Reserved IDs**: `REQ-EXP-056` (`.1`–`.4`), `TST-EXP-056` (`.1`–`.4`) | **Localization Parity**: `N/A — 0 string changes`  
**Author**: AI Agent 1 (Lane 1 Author) | **Date**: 2026-12-14

---

## 1. Formal Requirement Specification (`REQ-EXP-056`)
- **Title**: Opt-In Synchronized Raw Cycling Radar Telemetry Sidecars (`.radar_raw.csv.gz`) for Offline Analysis (`ATT-10547`) `[Planned]`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-DEX-001`, `SYSREQ-DEX-004`
- **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration
- **Implementation**: `RadarRawTelemetryRecorder.kt`, `RadarRawSidecarRecovery.kt`, `RadarRawTelemetryRow.kt`, `RawSensorSidecarFiles.kt`, `BTLERadarDevice.java`, `ANTBikeRadarDevice.kt`, `TrackerService.java`, `SensorDiagnosticBundlePackager.kt`

### Normative Clauses (`REQ-PRO-161` `Q1`–`Q5` Compliant)
1. **Zero-Overhead Opt-In Guard & Bounded Lazy Session Recording (`REQ-EXP-056.1`)**: The radar sidecar recorder SHALL allocate zero background writer resources and create zero `.radar_raw.csv.gz` or `.tmp` files while `recordSmartphoneRawTelemetryEnabled` is `false` (default), and when enabled during an active workout lazily open `files/raw_sensor/<fileBaseName>.radar_raw.csv.gz.tmp` strictly upon the first radar frame (or salvaged resume rows), buffer frames non-blockingly under drop-oldest backpressure with dropped-frame accounting, flush compressed output periodically (`<= 256` rows / `<= 5 s`), and atomically finalize `.tmp` to `.radar_raw.csv.gz` on stop while discarding zero-row sessions cleanly.
2. **Synchronized Multi-Transport Wire & Target Schema (`REQ-EXP-056.2`)**: During active opt-in workout recording, the system SHALL capture incoming cycling radar frames from BLE V2 (`6a4e3204`), BLE V1 (`6a4e3203`), and ANT+ (`0x28` Pages `0x30`/`0x31`) asynchronously without blocking transport callbacks, writing a `# metadata:` header followed by an 18-column CSV schema containing unified `CLOCK_BOOTTIME` (`elapsedRealtimeNs`), wall-clock `epochMs`, monotonic `frameSeq`, protocol tag (`BLE_V2`, `BLE_V1`, `ANT_PLUS`), sanitized `sourceId`, raw wire `payloadHex`, `targetCount`, `targetIndex`, and decoded per-target fields (`targetId`, `rangeMeters`, `lateralOffsetMeters`, `approachSpeedMps`, `lateralSpeedMps`, `widthMeters`, `lengthMeters`, `vehicleSizeCategory`, `threatLevel`, `laneState`).
3. **Crash Salvage, Export, Retention & Cascade Deletion Parity (`REQ-EXP-056.3`)**: Across workout resume, `FileFormat.RAW_SENSOR` export (Local Downloads, Dropbox, Google Drive), diagnostic bundle packaging, rolling retention pruning, and single/bulk workout cascade deletion, the system SHALL salvage intact validated CSV rows from crash-truncated `.radar_raw.csv.gz.tmp` archives (discarding partial trailing bytes), export finalized `.radar_raw.csv.gz` archives alongside `.polar_raw.csv.gz` and `.phone_raw.csv.gz`, and delete or prune all radar sidecar, `.tmp`, and `.salvage` artifacts symmetrically.
4. **Mid-Workout Disconnect, Reconnect & Transport-Switch Resilience (`REQ-EXP-056.4`)**: When a cycling radar disconnects and reconnects mid-workout or switches between BLE and ANT+ transports during an active recording session, the workout-scoped radar sidecar session SHALL remain open without crashing or losing the active writer, continue appending subsequent frames with monotonic `frameSeq` and per-frame protocol/source attribution, and finalize a valid RFC-1952 gzip archive upon workout end.

### Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-EXP-056` extending `REQ-EXP-045` (`ATT-9348`) and `REQ-EXP-044` (`ATT-8020`) across `banalservice/devices/raw/`, `BTLERadarDevice.java`, `ANTBikeRadarDevice.kt`, `TrackerService.java`, `RawSensorSidecarFiles.kt`, and `SensorDiagnosticBundlePackager.kt`.
2. **Historical Origin & Commit Trace**: `ATT-8019`/`ATT-8020` established `files/raw_sensor/` & `FileFormat.RAW_SENSOR`; `ATT-9348` added `CLOCK_BOOTTIME` `.phone_raw.csv.gz` sidecars & `RawSensorSidecarFiles`; `ATT-9578` made opt-in lookup O(1) non-blocking; `ATT-10115` added `RawSidecarAtomicFileMover` & outside-lock draining.
3. **Root Reason for Existing Formulation**: High-rate raw streams stay in gzipped sidecars outside SQLite to avoid `WorkoutSamples.db` bloat while protecting live sensor callbacks via opt-in gating and drop-oldest bounded queues.
4. **Preservation of Core Invariants**: Zero SQLite schema changes; zero alterations to `.polar_raw.csv.gz` / `.phone_raw.csv.gz` schemas, `FileFormat.RAW_SENSOR` enum, `includeGps` privacy gating for `.phone_raw.csv.gz`, or live radar alerts/overlay/1-Hz scalar sensors.

---

## 2. 9-Language Localization Parity Audit
`N/A — 0 string changes` (piggybacks on existing `recordSmartphoneRawTelemetryEnabled` opt-in preference; zero UI or string resource modifications across all 9 canonical locales).

---

## 3. Acceptance Criteria Mapping (AC 1–4) & Traceability Matrix (`TST-EXP-056`)
| Test ID | Target Suite (`app/src/test/...`) | Verification Scope (`@Tst` Methods & ACs) | Maps To |
| :--- | :--- | :--- | :--- |
| `TST-EXP-056.1` | `RadarRawTelemetryRecorderTest.kt` | Disabled (`false`) creates `0` files/coroutines/allocations (**AC-1**); enabled empty session leaves `0` files; bounded `DROP_OLDEST` backpressure increments `getDroppedFrameCount()` without blocking; periodic `syncFlush`, atomic `.tmp -> .radar_raw.csv.gz` move, private scope cancel on `stop()`/`stopBlocking()`, and concurrent stop-start latch/generation fencing. | `REQ-EXP-056.1` |
| `TST-EXP-056.2` | `RadarRawTelemetryRecorderTest.kt`, `BTLERadarDeviceTest.kt`, `ANTBikeRadarDeviceTest.kt` | Pure-JVM 18-col CSV + hex zero-`String.format` serialization (`frameSeqOverride`) & strict `fromCsvLine` / `RadarRawMetadata` round-trip; `BTLERadarDevice` BLE V2 (`6a4e3204` multi-target, 2B heartbeat, 5/6B status) & BLE V1 (`6a4e3203` threat, 1B heartbeat, 6B sector, unparsed) capture; `ANTBikeRadarDevice` `isRecordingActive()` zero-overhead opt-out (`@JvmOverloads`) & ANT+ `0x30`/`0x31` page-scoped target/clear capture (**AC-2**). | `REQ-EXP-056.2` |
| `TST-EXP-056.3` | `RadarRawSidecarRecoveryTest.kt`, `RawSensorSidecarFilesTest.kt`, `PolarRawTelemetryPrunerTest.kt`, `RawSensorFileExporterTest.kt`, `SensorDiagnosticBundlePackagerTest.kt` | Truncated `.radar_raw.csv.gz.tmp` salvage dropping partial tail & applying IO-thread `salvagedFrameSeqOffset` under concurrent early-frame resume; `isSessionActiveOrDraining` guard preventing export/bundle `.tmp` races; `RawSensorSidecarFiles` 3-sidecar `resolveExportableSidecars`, `resolveRadarRawSidecar`, `hasAnySidecar`, 15-path `getAllSidecarAndTmpFiles` (incl. `.recovered.tmp`), `.salvage`/`.recovered.tmp` `isManagedSidecarFile`/`extractFileBaseName`; retention pruning, cascade deletion, `RAW_SENSOR` export, and GPS-safe diagnostic ZIP bundling (**AC-3**). | `REQ-EXP-056.3` |
| `TST-EXP-056.4` | `RadarRawTelemetryRecorderTest.kt`, `BTLERadarDeviceTest.kt`, `ANTBikeRadarDeviceTest.kt`, `ArchitectureConformanceContractTest.kt`, `DetailedDesignParityContractTest.kt` | Mid-workout BLE disconnect/watchdog/reconnect & BLE $\leftrightarrow$ ANT+ transport switch within one active session (**AC-4**); valid RFC-1952 gzip decompression with monotonic `frameSeq`; LoC ceilings (`BTLERadarDevice.java <= 1,500`, `TrackerService.java <= 3,220`, new files `<= 1,500`) & SWE.3 parity. | `REQ-EXP-056.4` |
