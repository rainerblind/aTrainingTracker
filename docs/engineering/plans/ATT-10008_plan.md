# Stage 3: Implementation Plan - ATT-10008: Preserve Non-Empty Live `.polar_raw.csv.gz` Sidecar on Offline RR Backfill

**Ticket**: [ATT-10008](https://atrainingtracker.atlassian.net/browse/ATT-10008) | **Parent Epic**: [ATT-5910](https://atrainingtracker.atlassian.net/browse/ATT-5910) | **Target Release**: `V5.0.0` | **Sprint**: `2026-12-04_03_Nacht` | **Requirements Preserved (`Bug`)**: `REQ-SET-105`, `REQ-SET-117`, `REQ-EXP-053` | **Test Mapping**: `TST-SET-143` | **Branch**: `feature/ATT-10008` | **Author**: AI Agent 1 | **Date**: 2026-12-04

## 1. Problem Description & Background
`PolarRawTelemetryRecorder.writeOfflineExerciseFile()` unconditionally truncates `<fileBaseName>.polar_raw.csv.gz.tmp`, deletes `<fileBaseName>.polar_raw.csv.gz`, and replaces it with an RR-only `"OFFLINE"` archive whenever `PolarH10OfflineController.stopAndBackfillWorkout()` executes. In dual-mode workouts with mid-run BLE dropouts (`2026-12-02_190618`), this permanently wipes hundreds of thousands of finalized live `200 Hz` `ACC`/`GYRO`/`HR`/`RR` frames even though `WorkoutRr.db` already stores all backfilled RR intervals.

## 2. Traceability & Requirements Mapping
* **Preserved Requirements (`Bug`, unchanged)**: `REQ-SET-105` (zero-data-loss H10 backfill), `REQ-SET-117` (`REQ-SET-117.1`/`.2` GZIP sidecar persistence), `REQ-EXP-053` (Schema v2 multi-device live sidecars).
* **Test Mapping**: `TST-SET-143` (`.1`–`.4` in `docs/tests/tst_settings_profiles.md`, bidirectionally linked to `REQ-SET-117`), verified across `PolarRawTelemetryReaderTest`, `PolarRawTelemetryRecorderTest`, `PolarH10OfflineControllerTest`, and `build.*ContractTest`.

## 3. System Invariants & Preserved Behavior
1. **Zero Live Data Loss (Fail-Safe)**: Existing valid non-empty live `.polar_raw.csv.gz` (v1 or v2, `"LIVE"` or missing metadata) and salvageable live `.polar_raw.csv.gz.tmp` files are never truncated, renamed, or replaced by offline RR backfill.
2. **Pure-Offline Preservation**: When no active live recorder, non-empty live `.polar_raw.csv.gz`, or salvageable live `.tmp` exists (absent, 0-byte, corrupt, header-only, or existing `"OFFLINE"`), offline backfill writes a valid Schema v2 `"OFFLINE"` sidecar via isolated `.offline.tmp` with `finally` cleanup (zero orphan files).
3. **O(1) Memory & Lock-Safe Concurrency**: Sidecar probing stops on the first valid `RawTelemetryRow` (`~1 KB` read, zero full-file `ArrayList` allocation). `@Synchronized` on `PolarRawTelemetryRecorder.Companion.recordOfflineExercise()` serializes against `stopActiveSession()` with zero lock inversion (`finalizeFile()` and lock-free `@Volatile getActiveRecorder()` never take the `Companion` monitor) and checks `activeRecorder?.fileBaseName == fileBaseName` so deferred sync for workout A is never blocked by live recording of workout B.
4. **ABI, Pure-JVM & Backfill Continuity**: Preserve exact `@JvmStatic` signature of `PolarRawTelemetryRecorder.recordOfflineExercise(...)`, pinned `PolarH10OfflineController` signatures (`InterfaceSignatureDriftContractTest`), pure-JVM `PolarRawTelemetryReader` (zero `android.*`/`org.json.*`), `WorkoutRr.db`/`WorkoutSamples.db` commit + post-commit `removeExercise()`, `0` DB schema migrations, `0` UI/string edits, and Human Decision Gate (`Final Review (Human)`).

## 4. Proposed Architectural Changes & Target LoC Budgets
* **Living Detailed Design (`REQ-PRO-114`)**: `PolarRawTelemetryRecorder` / `PolarRawTelemetryReader` / `PolarH10OfflineController` do not modify `MyBTLEDevice`, `PolarOnlineStreamingBridge`, `PolarOfflineGattCoordinator`, or `TrackerService` state machines; `DetailedDesignParityContractTest` will be run in Stage 4 to confirm 100% SWE.3 parity (`docs/architecture/detailed_design/my_btle_device.md` untouched unless test table sync needed).

| File | Current LoC | Budget / Cap | Action |
| :--- | :---: | :---: | :--- |
| `PolarRawTelemetryReader.kt` | `147` | `<= 230` (`<= 1,500`) | Update (add `PolarRawSidecarProbe`, `probeFile`, `probeStream`) |
| `PolarRawTelemetryRecorder.kt` | `937` | `<= 990` (`<= 1,500`) | Update (guard & `@Synchronized` `recordOfflineExercise`, `.offline.tmp`, `rr > 0`) |
| `PolarH10OfflineController.kt` | `1,021` | `<= 1,045` (`<= 1,500`) | Update (wire guarded `recordOfflineExercise` in `syncPendingWorkout`) |
| `PolarOfflineGattCoordinator.kt` | `1,497` | `<= 1,497` | Untouched |
| `PolarOnlineStreamingBridge.kt` | `1,473` | `<= 1,473` | Untouched |
| `MyBTLEDevice.java` | `1,498` | `<= 1,498` | Untouched |

* **UI Consistency**: N/A — `0` UI, Compose, XML, or `strings*.xml` edits.

## 5. Step-by-Step Implementation Sequence (Stage 4 Construction, Strictly Post-Gate-3 `PASS`)
1. **Step 1 — Add O(1) Pure-JVM Streaming Probe to `PolarRawTelemetryReader.kt`**:
   * Define `data class PolarRawSidecarProbe(val hasValidDataRow: Boolean, val streamMode: String? = null)` with computed property `val isNonEmptyLiveSidecar: Boolean get() = hasValidDataRow && !streamMode.equals("OFFLINE", ignoreCase = true)`.
   * Add `@JvmStatic fun probeFile(file: File): PolarRawSidecarProbe` and `@JvmStatic fun probeStream(inputStream: InputStream): PolarRawSidecarProbe` using the existing `512 B` `GZIPInputStream` chunked line parser (`EOFException`/`ZipException`/`IOException` tolerant for crash-truncated `.tmp` streams), tracking `# metadata:` `streamMode` and **returning immediately** upon the first line where `RawTelemetryRow.fromCsvLine(trimmed) != null` (zero `ArrayList` allocation).
2. **Step 2 — Guard & Synchronize `PolarRawTelemetryRecorder.recordOfflineExercise()` (`PolarRawTelemetryRecorder.kt`)**:
   * Add constant `OFFLINE_TMP_EXTENSION = ".offline.tmp"`.
   * Annotate `recordOfflineExercise(context, fileBaseName, sensorModel, startTimeMs, hrSamples)` with `@Synchronized` (preserving exact `@JvmStatic` signature).
   * Guard early returns (`return false` with zero disk writes): `fileBaseName.isBlank()`, `hrSamples.isEmpty()`, `policy == RawSensorRetentionPolicy.OFF`, `filesDir?.path.isNullOrBlank()` (safe under relaxed MockK contexts), and `activeRecorder?.fileBaseName == fileBaseName`.
   * Resolve `targetFile = getSidecarFile(context, fileBaseName)` and `liveTempFile = File(getRawSensorDir(context), "$fileBaseName$SIDECAR_EXTENSION$TMP_EXTENSION")`.
   * If `PolarRawTelemetryReader.probeFile(targetFile).isNonEmptyLiveSidecar`, log preservation and return `false` without touching disk.
   * If `PolarRawTelemetryReader.probeFile(liveTempFile).isNonEmptyLiveSidecar`, log preservation of salvageable live `.tmp` and return `false` without touching disk.
   * In `writeOfflineExerciseFile()`: filter `rr <= 0` (returning `false` without creating files if `writtenRows == 0`), write via `stagingFile = File(getRawSensorDir(context), "$fileBaseName$SIDECAR_EXTENSION$OFFLINE_TMP_EXTENSION")` using `.use` streams, atomically replace `targetFile` (`if (targetFile.exists()) targetFile.delete(); stagingFile.renameTo(targetFile)`), and delete `stagingFile` in `finally` if still present.
3. **Step 3 — Wire Deferred Aftermath Parity in `PolarH10OfflineController.syncPendingWorkout()` (`PolarH10OfflineController.kt`)**:
   * Inside `syncPendingWorkout()` after `rrRepo.insertIntervals(intervals)` (when `!baseFileName.isNullOrBlank()`), invoke `PolarRawTelemetryRecorder.recordOfflineExercise(appContext, baseFileName, targetId, anchorMs, hrSamples)` inside `try/catch (e: Exception)` (matching `stopAndBackfillWorkout()` at line 590) so pure-offline deferred sync writes `"OFFLINE"` before `ExportManager.exportWorkout()` while existing live sidecars remain preserved untouched.
4. **Step 4 — Author Regression Tests (`TST-SET-143.1`..`.3`, annotated with `@Tst("TST-SET-143.*")`)**:
   * `PolarRawTelemetryReaderTest.kt`: `probeFile`/`probeStream` across live v1/v2, truncated `.tmp`, missing metadata, `"OFFLINE"`, 0-byte, corrupt, header-only, and short-circuiting on large streams (`TST-SET-143.1`).
   * `PolarRawTelemetryRecorderTest.kt`: live `.polar_raw.csv.gz` byte-for-byte preservation, salvageable `.tmp` preservation + `recoverAbandonedTmpToFinal()` verification, active-recorder same-vs-different `fileBaseName` + concurrent `stopActiveSession()` race, absent/0-byte/corrupt/header-only/offline overwrite + zero `.offline.tmp` orphans, `rr <= 0` & blank-input guards (`TST-SET-143.2`).
   * `PolarH10OfflineControllerTest.kt`: stop-time `stopAndBackfillWorkout()` (AC 1 live preserved + RR/samples/flash committed; AC 2 pure-offline writes sidecar) and deferred `syncPendingWorkout()` (AC 3 live preserved across backfill + export refresh; AC 2 pure-offline writes sidecar) with real temp `filesDir` (`TST-SET-143.3`).

## 6. Verification & Rollback Plan
* **Tier-1 Verification**: `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.banalservice.devices.bluetooth_le.polar.*" --tests "com.atrainingtracker.trainingtracker.exporter.RawSensorFileExporterTest" --tests "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest" --tests "com.atrainingtracker.trainingtracker.build.InterfaceSignatureDriftContractTest" --tests "com.atrainingtracker.trainingtracker.build.DetailedDesignParityContractTest"`, followed by `python3 tools/auto_gate.py --ticket ATT-10008 --tier tier-a --write-bundle` and `python3 tools/verify_requirement_governance.py`.
* **Rollback**: Isolated on `feature/ATT-10008`; dropping branch / `git revert` cleanly restores `sprint/2026-12-04_03_Nacht` with zero DB schema or resource impact.
