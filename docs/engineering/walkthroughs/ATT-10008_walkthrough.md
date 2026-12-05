# Stage 5 Walkthrough: ATT-10008 — Preserve Non-Empty Live `.polar_raw.csv.gz` Sidecar on Polar H10 Offline RR Backfill

**Ticket**: [ATT-10008](https://atrainingtracker.atlassian.net/browse/ATT-10008) | **Parent Epic**: [ATT-5910](https://atrainingtracker.atlassian.net/browse/ATT-5910) | **Target Release**: `V5.0.0` | **Sprint**: `2026-12-04_03_Nacht` (509) | **Branch**: `feature/ATT-10008` | **Preserved Requirements (`Bug`)**: `REQ-SET-105`, `REQ-SET-117`, `REQ-EXP-053` | **Tests**: `TST-SET-143` | **Date**: 2026-12-04

---

## 1. Implementation Summary
* **O(1)-Memory Pure-JVM Sidecar Probe (`PolarRawTelemetryReader.kt`, `228/230` LoC)**:
  * Added `PolarRawSidecarProbe(hasValidDataRow, streamMode)` (`isNonEmptyLiveSidecar = hasValidDataRow && !streamMode.equals("OFFLINE", ignoreCase = true)`) plus `@JvmStatic probeFile()` / `probeStream()` sharing `forEachGzipLine()` (`512 B` `GZIPInputStream` chunked reads, `\r` stripped identically to `readStream()`, tolerant of truncated GZIP EOF/ZipException).
  * Short-circuits immediately upon the first valid `RawTelemetryRow` (`~1 KB` read, zero `ArrayList` allocation), treating missing/corrupt `# metadata:` with valid rows fail-safe as live while classifying absent, 0-byte, corrupt, header-only, and `"OFFLINE"` files as `isNonEmptyLiveSidecar == false`.
* **Non-Destructive Offline Write Guard & Concurrency (`PolarRawTelemetryRecorder.kt`, `988/990` LoC)**:
  * Annotated `@JvmStatic recordOfflineExercise()` with `@Synchronized` on `Companion` (serializing safely against `stopActiveSession()` with zero lock inversion) and preserved its exact public JVM signature.
  * Guards early returns (`false`, zero disk I/O): `fileBaseName.isBlank()`, `hrSamples.none { it > 0 }`, `RawSensorRetentionPolicy.OFF`, `!hasUsableFilesDir(context)` (`filesDir?.path.isNullOrBlank()`), `activeRecorder?.fileBaseName == fileBaseName` (without blocking deferred sync for another workout), `probeFile(targetFile).isNonEmptyLiveSidecar`, and read-only `probeFile(liveTempFile).isNonEmptyLiveSidecar`.
  * Isolated legitimate `"OFFLINE"` writes onto `.offline.tmp` (`OFFLINE_TMP_EXTENSION`) with `rr > 0` filtering, `.use` stream closing, atomic rename to `targetFile`, and unconditional `finally` cleanup (zero `.offline.tmp` orphans, never clobbering live `.tmp`).
* **Deferred Aftermath Sync Parity (`PolarH10OfflineController.kt`, `1,030/1,045` LoC)**:
  * Wired `try/catch`-isolated `PolarRawTelemetryRecorder.recordOfflineExercise()` into `syncPendingWorkout()` (when `!baseFileName.isNullOrBlank()`) symmetrically with `stopAndBackfillWorkout()`, keeping `PolarOfflineGattCoordinator.kt` (`1,497`), `PolarOnlineStreamingBridge.kt` (`1,473`), and `MyBTLEDevice.java` (`1,498`) untouched.
* **Living Documentation**: Promoted `TST-SET-143` -> `[Verified]` in `docs/tests/tst_settings_profiles.md` (`v1.0.95`) and synced `docs/tests.md`; preserved existing `[Verified]` `REQ-SET-105`, `REQ-SET-117`, and `REQ-EXP-053` unchanged (`0` DB schema migrations, `0` UI/string edits).

---

## 2. Verification Evidence (`Tier-1 Targeted + Auto Gate`)
* **Targeted Incremental Unit & Contract Suites (`289/289 PASS`, `0` fail, `0` err, `0` skip across `25` suites, `0` new compiler warnings)**:

| Test Suite | Result | Verified Scope |
| :--- | :---: | :--- |
| `PolarRawTelemetryReaderTest` | **9/9 PASS** | `TST-SET-143.1`: v1/v2 `"LIVE"` (incl. `\r\n`), crash-truncated `.tmp`, fail-safe missing metadata, `"OFFLINE"`, missing/0-byte/corrupt/header-only probes, and O(1) short-circuiting on 15k-row archive |
| `PolarRawTelemetryRecorderTest` | **17/17 PASS** | `TST-SET-143.2`: byte-for-byte live `.polar_raw.csv.gz` & salvageable `.tmp` preservation + salvage recovery, active-recorder same-vs-different workout guard, concurrent `stopActiveSession()` race, degenerate/offline overwrite + zero `.offline.tmp` orphans, `rr <= 0` / blank / `OFF` / blank-`filesDir` guards |
| `PolarH10OfflineControllerTest` | **31/31 PASS** | `TST-SET-143.3`: stop-time `stopAndBackfillWorkout()` (AC 1 live preserved + RR/samples/flash committed; AC 2 offline written) & deferred `syncPendingWorkout()` (AC 3 live preserved; AC 2 offline parity) |
| `PolarRawTelemetryPrunerTest`, `PolarDualImuBoundedHeapStressTest`, `RawSensorFileExporterTest`, `WorkoutPostProcessingCoordinatorTest`, 15 sibling `polar.*` suites | **212/212 PASS** | `TST-SET-143.4`: pruner, 60-min bounded-heap stress, exporter, post-workout coordinator, and Polar GATT/PMD coexistence regressions |
| `ArchitectureConformanceContractTest`, `InterfaceSignatureDriftContractTest`, `DetailedDesignParityContractTest` | **20/20 PASS** | `TST-SET-143.4`: LoC ceilings (`<= 1,500`), pinned `PolarH10OfflineController` ABI, and SWE.3 parity (`Localization Parity: N/A - 0 string edits`) |

* **Live Emulator Smoke (`emulator-5554`, `Pixel_8_Android_15`)**: Installed `com.atrainingtracker.debug` via `agent_emulator.py exec --ensure -- ./gradlew :app:installDebug`, launched `MainActivityWithNavigation` (`Status: ok`, `CRASH_COUNT=0`), and visually verified [`ATT-10008_emulator_smoke.png`](img/ATT-10008_emulator_smoke.png) via `read_file` (`Rule 8.5`; `0` UI/string edits).
* **Machine Evidence Bundle & Automated Gate**: `docs/engineering/test_evidence/tickets/ATT-10008/` generated by `python3 tools/auto_gate.py --ticket ATT-10008 --tier tier-a --base-ref sprint/2026-12-04_03_Nacht --reuse-junit-xmls --write-bundle --advance-jira` (JUnit summary + diff-scoped Detekt + safety linters + SHA-256 `manifest.json`) and `python3 tools/verify_requirement_governance.py` (`exit 0`).

---

## 3. Acceptance Criteria Sign-Off (`ATT-10008`)
* **AC 1 (Preserve Non-Empty Live Sidecar on Stop Backfill)**: **PASS** — `stopAndBackfillWorkout()` preserves finalized live `.polar_raw.csv.gz` byte-for-byte untouched while committing all offline RR beats to `WorkoutRr.db`, patching `WorkoutSamples.db`, and removing strap flash (`TST-SET-143.2`, `TST-SET-143.3`).
* **AC 2 (Write Offline Sidecar When No Live Sidecar Exists)**: **PASS** — Pure offline sessions (absent, 0-byte, corrupt, or header-only sidecar) write valid Schema v2 `"OFFLINE"` `.polar_raw.csv.gz` with filtered positive RR rows and zero `.offline.tmp` orphans across both stop-time and deferred sync (`TST-SET-143.2`, `TST-SET-143.3`).
* **AC 3 (Deferred Aftermath Sync Safety)**: **PASS** — `syncPendingWorkout()` preserves existing non-empty live `.polar_raw.csv.gz` (and salvageable live `.tmp`) byte-for-byte untouched across deferred backfill and export refresh (`TST-SET-143.2`, `TST-SET-143.3`).
