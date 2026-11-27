# Stage 5 Walkthrough & Verification: ATT-9752 - Multi-Device Polar Stream Isolation, Hardware Clock Anchors & Metadata Enrichment

**Ticket**: [ATT-9752](https://rainerblind.atlassian.net/browse/ATT-9752) | **Gate 3**: [ATT-9768](https://rainerblind.atlassian.net/browse/ATT-9768) (`Erledigt`) | **Parent Epic**: [ATT-5910](https://rainerblind.atlassian.net/browse/ATT-5910) (*Equipment, Sensors, Sport Types & Athlete Profile*)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-11-26_03_Nacht` | **Branch**: `feature/ATT-9752` | **Date**: 2026-11-26  
**Requirements & Tests**: `REQ-EXP-053` (`req_data_migration_export_part2.md` `v1.0.71`) $\leftrightarrow$ `TST-EXP-053` (`tst_data_migration_export.md` `v1.0.71`) -> **`[Verified]`**  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-9752/`](../test_evidence/tickets/ATT-9752/)

---

## 1. Implementation Summary
1. **Per-Device Hardware Clock Anchors & Discontinuity Re-Anchoring (`PolarRawTelemetryRecorder.kt`, `937/1,500` LoC, `REQ-EXP-053.1`)**:
   - Replaced 4 global `AtomicLong` clock anchors with `ConcurrentHashMap<String, DeviceClockState>` holding 4 atomic `ChannelClockAnchor`s (`acc`, `gyro`, `hr`, `rr`).
   - Added overflow-safe ms step discontinuity detection (`hwNs < lastHwNs`, `stepHwMs - stepWallMs > 5_000 ms` with `stepWallMs >= 0` NTP clamp, `stepWallMs - stepHwMs > 15_000 ms`) re-anchoring monotonically to `maxOf(lastElapsedMs, wallElapsedMs)` across Polar SDK `setLocalTime` +7.9-year jumps/72-step ramps while preserving normal BLE bursts and synthetic fast-forward stress tests.
   - *Stage 6 Bounce 1/5 Heal*: Re-anchored `anchorElapsedMs = floorMs` and `anchorHwNs = lastHwNs` in `ChannelClockAnchor.seedFloorElapsedMs()` when `initialized == true` (eliminating async pre-salvage flatlines); propagated salvaged legacy v1 wildcard (`"" to channel`) floors via `wildcardChannelFloors` to all existing & future named device clocks; flushed trailing dirty `# metadata:` snapshots after the channel drain loop before closing `writer` on `stop()`.
2. **Schema v2 `deviceId` Attribution & Pure-JVM v1/v2 Reader (`RawTelemetryRow.kt`, `PolarRawMetadata.kt`, `PolarRawTelemetryReader.kt`, `REQ-EXP-053.2`)**:
   - Added `deviceId: String = ""`, `CSV_HEADER_V2` (`12` columns), `sanitizeDeviceId()`, and `appendCsvLine(sb, includeDeviceIdColumn = deviceId.isNotEmpty())` (keeping 11-column parity when `deviceId == ""` and zero `String.format`).
   - Added `PolarRawDeviceMetadata` + `devices[]` on pure-JVM `PolarRawMetadata` (zero `android.*`/`org.json.*`, omitted when empty, balanced JSON parser isolating nested keys); `PolarRawTelemetryReader` parses both 11-col v1 and 12-col v2 losslessly and applies the latest valid `# metadata:` snapshot.
3. **DIS `0x2A26` Firmware Capture, Lazy Open & Live Metadata Enrichment (`BluetoothConstants.java`, `PolarOfflineCapabilityStore.kt`, `PolarPmdStreamCoordinator.kt`, `PolarOnlineStreamingBridge.kt`, `REQ-EXP-053.3`)**:
   - Persisted DIS `0x2A26` firmware revision, tracked `activeGyroSampleRateHz`, added `ImuFrameListener.onRrSample(polarId, event)` (removing raw `RrBeatListener` recorder wiring; `PolarOnlineStreamingBridge.kt` reduced to `1,474 / 1,500` LoC), and pushed live `PolarRawDeviceMetadata` into `PolarRawTelemetryRecorder` (lazy open + `GZIPOutputStream(..., syncFlush = true)` + periodic flush + inline `# metadata:` updates).
4. **Crash Recovery, Dual-Device Replay & `DropboxUploader` Parity (`PolarRawSidecarRecovery.kt`, `OfflineTelemetryReplayHarness.kt`, `DropboxUploader.java`, `REQ-EXP-053.4`/`.5`)**:
   - Normalized salvaged v1/v2 `.tmp` rows into uniform 12-column v2 CSV, preserved mid-stream `# metadata:`, and seeded `maxElapsedMsByDeviceChannel` monotonicity floors; routed v2 H10 + Verity Sense streams per `deviceId` in `OfflineTelemetryReplayHarness`; reported all uploaded `RAW_SENSOR` paths joined by `", "` in `DropboxUploader`; synced `docs/architecture.md` (`v1.0.51`) & `docs/architecture/detailed_design/my_btle_device.md`.

---

## 2. Tier-1 Targeted Verification Matrix (`273/273` PASS across `24` suites; Bounce 1/5 re-run `146/146` across `9` core suites + `auto_gate.py` `487/487` across `45` suites)
*Scope: Tier-1 incremental `--rerun` (`-Pkotlin.daemon.jvmargs=-Xmx3072m`; `0` fail/err/skip; refreshed JUnit XMLs & SHA-256 manifest archived in `docs/engineering/test_evidence/tickets/ATT-9752/`).*

| Test Suite (`app/src/test/...`) | Count | Result | Verified `TST-EXP-053` Scope |
| :--- | :---: | :---: | :--- |
| `PolarRawTelemetryRecorderTest` | `15/15` | **PASS** | `TST-EXP-053.1`–`.4` (+7.9 yr 72-step ramp, backward reset, NTP clamp, `>15 s` stall, H10 CET + Verity UTC isolation, lazy/inline metadata, Bounce 1/5 pre-salvage anchor re-anchor, v1 wildcard floor -> named devices, trailing dirty `# metadata:` flush on `stop()`) |
| `PolarRawTelemetryReaderTest` | `7/7` | **PASS** | `TST-EXP-053.2`/`.3` (pure-JVM v1/v2 round-trip, `devices[]` key isolation, corrupt inline metadata resilience, `sanitizeDeviceId`) |
| `PolarOnlineStreamingBridgeTest` | `64/64` | **PASS** | `TST-EXP-053.2`/`.3` (DIS `0x2A26` + ACC/GYRO rate push, `onRrSample` per-device RR attribution, streaming regression) |
| `PolarPmdStreamCoordinatorTest` & `PolarOfflineCapabilityStoreTest` | `25/25` | **PASS** | `TST-EXP-053.3` (`16/16` + `9/9`: DIS `0x2A26` firmware capture, sanitization, persistence across cache reset) |
| `OfflineTelemetryReplayHarnessTest` | `19/19` | **PASS** | `TST-EXP-053.4` (single Schema v2 H10 + Verity Sense sidecar isolated cadence & H10 vertical oscillation + v1 parity) |
| `DropboxUploaderRawSensorTest`, `GoogleDriveUploaderRawSensorTest`, `RawSensorFileExporterTest` | `14/14` | **PASS** | `TST-EXP-053.4`/`.5` (`4/4` + `4/4` + `6/6`: multi-sidecar Dropbox summary parity & export recovery) |
| `PolarDualImuBoundedHeapStressTest` & `PolarRawTelemetryPrunerTest` | `7/7` | **PASS** | `TST-EXP-053.5` (`1/1` 60-min flat heap `< 32 MB` + `6/6` pruner compatibility) |
| Remaining 10 `banalservice.devices.bluetooth_le.polar.*` suites | `105/105` | **PASS** | Full Polar BLE package regression (`PolarVeritySenseOfflineControllerTest`, `PolarH10OfflineControllerTest`, `PolarOfflineGattCoordinatorCoexistenceTest`, etc.) |
| `ArchitectureConformanceContractTest`, `InterfaceSignatureDriftContractTest`, `DetailedDesignParityContractTest` | `17/17` | **PASS** | `TST-EXP-053.5` (`11/11` + `3/3` + `3/3`: `PolarOnlineStreamingBridge.kt` `1,474/1,500` LoC, `0` signature drift, SWE.3 parity) |

---

## 3. Invariants & Governance Verification
- **UI Consistency**: `No UI changes.` (Non-UI BLE telemetry & export backend ticket; emulator APK deploy skipped per `stage5-verification/SKILL.md` & `Rule 3.3`). | **Localization Parity**: `N/A - 0 string changes`.
- **Governance & Branch Hygiene**: `verify_requirement_governance.py --sync-indexes` exit `0`; `tools/auto_gate.py --ticket ATT-9752 --tier tier-a --base sprint/2026-11-26_03_Nacht --write-bundle --advance-jira` PASS; zero SQLite schema changes; `feature/ATT-9752` preserved intact for Stage 6 Cold Review.
