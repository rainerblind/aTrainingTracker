# Stage 3: Implementation Plan - ATT-10007: Polar H10 Offline Multi-Column Backfill (Rev 1)

**Ticket**: [ATT-10007](https://atrainingtracker.atlassian.net/browse/ATT-10007) | **Sub-task**: [ATT-10030](https://atrainingtracker.atlassian.net/browse/ATT-10030) (`[Impl-Plan]`) | **Parent Epic**: [ATT-5910](https://atrainingtracker.atlassian.net/browse/ATT-5910) | **Target Release**: `V5.0.0` | **Sprint**: `2026-12-03_02_Spät` (505) | **Requirement**: `REQ-SET-141` (`SYSREQ-DEX-007`) | **Test Mapping**: `TST-SET-141` | **Branch**: `feature/ATT-10007` | **Author**: AI Agent 1 | **Date**: 2026-12-03

## 1. Problem Description & Background
`WorkoutSamplesDatabaseManager.patchMissingHeartRateSamples()` only patches main `HR` (`WHERE HR IS NULL OR HR <= 0`), leaving main `RR_INTERVAL`, per-device `"HR (<H10>)"`, `"RR_INTERVAL (<H10>)"`, and `"HRV_* (<H10>)"` `NULL` across Polar H10 BLE dropouts (especially dual-HRM workouts where Verity Sense keeps main `HR` non-null). Additionally, `shouldBackfill()` misses dual-HRM tail dropouts, `syncPendingWorkout()` omits H10 `deviceName`, and `HrvPostWorkoutRecomputer` skips composite `HRV_SDNN` and per-device `"HRV_* (<H10>)"`.

## 2. Traceability & Requirements Mapping
* **Requirement**: `REQ-SET-141` (`.1`–`.4`, refining `REQ-SET-105.3`/`.4` under `SYSREQ-DEX-007`, preserving `REQ-SET-130.2`, `REQ-PER-034.3`, `REQ-TRK-084.4`, `REQ-TRK-029.1`).
* **Test Mapping**: `TST-SET-141` (`.1`–`.4` across `WorkoutSamplesHrBackfillTest`, `PolarH10OfflineControllerTest`, `HrvPostWorkoutRecomputerTest`, and `build.*ContractTest`).

## 3. System Invariants & Preserved Behavior
1. **Non-Null Live Sample & Non-H10 Protection**: Existing positive `HR`/`RR_INTERVAL` (e.g., Verity Sense) and non-H10 per-device columns are never overwritten; absent per-device columns are never fabricated; `0` never overwrites `NULL`.
2. **Bounded Alignment & Idempotency**: `MAX_HR_MATCH_TOLERANCE_MS = 5_000L` enforced; re-running backfill or HRV recompute is 100% idempotent (`0` modified rows on re-backfill).
3. **ABI & Concurrency Stability**: Preserve `patchMissingHeartRateSamples()` ABI (`PolarVeritySenseOfflineController`), `PolarH10OfflineController.buildAnchoredSamples()` signature, 3-arg `shouldBackfill()` ABI via `@JvmOverloads`, 2/3-arg `HrvPostWorkoutRecomputer.recomputeWorkout()` signature (`Rule 75`), `Dispatchers.IO` execution, commit-before-`removeExercise()`, `Cursor.use` / `SQLiteStatement.use` leak safety, and `0` DB schema migrations.
4. **Human Decision Gate**: Parent ticket terminates at `Final Review (Human)` post-Stage 6.

## 4. Proposed Architectural Changes & Target LoC Budgets
* **Living Detailed Design & SYS.2 Impact (Scheduled in Stage 4 per `Rule 81`)**: Update `docs/architecture/detailed_design/persistence_managers.md` (`WorkoutSamplesHrRrBackfillHelper` + `WorkoutSamplesDatabaseManager` LoC) and `docs/system/sysreq_data_exchange.md` (`SYSREQ-DEX-007` traceability for `REQ-SET-141`) once production files exist.

| File | Current LoC | Budget / Cap | Action |
| :--- | :---: | :---: | :--- |
| `WorkoutSamplesHrRrBackfillHelper.kt` | `0` | `<= 350` | Create (`database/`) |
| `WorkoutSamplesDatabaseManager.java` | `1,481` | `<= 1,450` | Update (delegate to helper) |
| `PolarH10OfflineController.kt` | `946` | `<= 1,050` | Update (stop & deferred parity) |
| `HrvPostWorkoutRecomputer.kt` | `496` | `<= 620` | Update (composite SDNN + H10 per-device) |
| `PolarOfflineGattCoordinator.kt` | `1,497` | `<= 1,497` | Untouched |

* **UI Consistency (Rule 23)**: No UI changes (`0` edits to Compose/XML/`strings*.xml`).

## 5. Step-by-Step Implementation Sequence (Stage 4 Construction, Strictly Post-Gate-3 `PASS`)
1. **Step 1 — Create `WorkoutSamplesHrRrBackfillHelper.kt`** (`app/src/main/java/com/atrainingtracker/trainingtracker/database/WorkoutSamplesHrRrBackfillHelper.kt`):
   * Define `HrRrSample(timestampMs, hrBpm, rrMs)` and `BackfillPatchResult(patchedRowCount, hrCellsPatched, rrCellsPatched)`, `quoteSqlIdentifier()` (`"` -> `""`), `perDeviceColumnName()`, and `PRAGMA table_info` lookup via `SqliteSchemaUtils.getTableColumnNames(db, table)`.
   * Implement `patchMissingHrAndRrSamples()` in one `db.inTransaction` block: ensure main `HR` (`int`) and (strictly when `hasRrData`) main `RR_INTERVAL` (`int`; omit RR columns entirely when `!hasRrData`); resolve existing per-device `"HR (<dev>)"` / `"RR_INTERVAL (<dev>)"` by exact `deviceName` first, evaluating unique `isPolarH10Name` fallback over **distinct device names (`Set<String>`)** strictly ONLY when exact `deviceName` matched zero columns in `PRAGMA table_info` (never fabricating absent per-device columns).
   * In candidate `SELECT`, project per-target-column missingness flags (`CASE WHEN <col> IS NULL OR <col> <= 0 THEN 1 ELSE 0 END`) so rows with zero patchable cells for the matched sample are skipped cleanly (avoiding SQLite `executeUpdateDelete() == 1` on `ELSE <col>` no-ops) and exact `patchedRowCount`, `hrCellsPatched`, and `rrCellsPatched` are tallied accurately (including on `totalRows == 0` empty-table insert path).
   * Match nearest `TreeMap` beat within `<= 5_000 ms`; update strictly missing cells via compiled `UPDATE <table> SET <col> = CASE WHEN <col> IS NULL OR <col> <= 0 THEN COALESCE(?, <col>) ELSE <col> END ... WHERE _id = ?` (binding `NULL` when a sample lacks a positive value so `0` never overwrites `NULL`), closing all `Cursor`/`SQLiteStatement` via `.use`.
   * Implement `hasMissingPerDeviceOrRrSamples(db, table, deviceName)`: inspect strictly **existing** `RR_INTERVAL` and matching H10 per-device `HR`/`RR_INTERVAL` columns in `PRAGMA table_info` and return `false` when none exist (preserving Zero-Gap Fast Path).
2. **Step 2 — Delegate `WorkoutSamplesDatabaseManager.java`**:
   * Replace inline `patchMissingHeartRateSamples()` body with delegation to `WorkoutSamplesHrRrBackfillHelper` (shrinking LoC `<= 1,450`, preserving exact JVM signature & `MAX_HR_MATCH_TOLERANCE_MS = 5_000L`); add thin delegates `patchMissingHrAndRrSamples(...)` and `hasMissingPerDeviceOrRrSamples(...)`.
3. **Step 3 — Wire `PolarH10OfflineController.kt` (Stop-Time & Deferred Parity)**:
   * Preserve `buildAnchoredSamples()` signature; add `@JvmOverloads` `deviceName: String? = null` to `shouldBackfill(context, baseFileName, workoutId, deviceName = null)` (preserving 3-arg ABI) checking `hasMissingPerDeviceOrRrSamples(baseFileName, deviceName)` and pass `targetDevice.name` from `stopAndBackfillWorkout()`.
   * Add `resolveDeviceNameForPolarId(context, polarId)` and shared `patchSamplesAndRecordSensors(...)` invoking `patchMissingHrAndRrSamples(...)` and conditionally recording `SensorType.HR` (`hrCellsPatched > 0`) / `SensorType.RR_INTERVAL` (`rrCellsPatched > 0`) via `PolarOfflineGattCoordinator.recordBackfilledSensorTypes(...)`; wire symmetrically into `stopAndBackfillWorkout()` and `syncPendingWorkout()`.
4. **Step 4 — Extend `HrvPostWorkoutRecomputer.kt`**:
   * Preserve 2/3-arg `recomputeWorkout()` signature and whole-session `sessionSdnn` extrema. Inspect `PRAGMA table_info` (`SqliteSchemaUtils.getTableColumnNames`), ensure composite `HRV_DFA_A1`, `HRV_RMSSD`, `HRV_ARTIFACT_RATE`, `HRV_SDNN` (`real`) exist, and resolve distinct `<colDev>` names from existing `"HRV_* (<colDev>)"` columns (never fabricating absent per-device columns): if `<colDev>` exists in `DevicesDatabaseManager`, trust `PolarOfflineGattCoordinator.isPolarH10Device()` authoritatively (if `false`, EXCLUDE without falling back to `isPolarH10Name`); use `isPolarH10Name` fallback strictly when `<colDev>` is absent from `Devices.db` or DB lookup fails.
   * Require `matchingH10DeviceNames.size == 1` in `PRAGMA table_info` (`2` paired H10s in `Devices.db` with `1` in table updates that `1`; `>= 2` distinct H10s in the *same* table logs a warning and updates composite `HRV_*` only). Compute centered 120s unbiased `HRV_SDNN` (`>= 10` valid beats, artifact-gated) on the 5s grid; execute one compiled `UPDATE` with `quoteSqlIdentifier()` escaping inside `samplesDb.inTransaction`, closing `SQLiteStatement` via `.use`.
5. **Step 5 — Update SWE.3 / SYS.2 Docs & Write Unit/Integration Tests**:
   * Update `docs/architecture/detailed_design/persistence_managers.md` & `docs/system/sysreq_data_exchange.md` (`SYSREQ-DEX-007`).
   * Add `TST-SET-141.1`..`.3` tests to `WorkoutSamplesHrBackfillTest.kt`, `PolarH10OfflineControllerTest.kt` (updating existing mocks while preserving `buildAnchoredSamples()` signature), and `HrvPostWorkoutRecomputerTest.kt` (incl. multi-H10, confirmed non-H10 GATT exclusion, and `CSVFileWriter` export check).

## 6. Verification & Rollback Plan
* **Verification**: `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.banalservice.devices.bluetooth_le.polar.*" --tests "com.atrainingtracker.trainingtracker.database.hrv.HrvPostWorkoutRecomputerTest" --tests "com.atrainingtracker.trainingtracker.database.WorkoutSamples*" --tests "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest" --tests "com.atrainingtracker.trainingtracker.build.InterfaceSignatureDriftContractTest" --tests "com.atrainingtracker.trainingtracker.build.DetailedDesignParityContractTest" --tests "com.atrainingtracker.trainingtracker.build.TryWithResourcesCursorAuditTest" --tests "com.atrainingtracker.trainingtracker.build.SystemDataExchangeRequirementsContractTest"`, followed by `tools/auto_gate.py --ticket ATT-10007 --tier tier-a --write-bundle`.
* **Rollback**: Isolated on `feature/ATT-10007`; `git revert` / branch drop restores `sprint/2026-12-03_02_Spät` cleanly with zero DB schema changes.
