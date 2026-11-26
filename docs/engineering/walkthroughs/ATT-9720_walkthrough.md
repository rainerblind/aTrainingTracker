# Walkthrough: ATT-9720 — Persist & Backfill Historical MMP PR Benchmarks (`POWER_PEAK_5S/1M/5M/20M`)

- **Ticket**: `ATT-9720` (`tier-a`, `3 SP`, `severity-major`, Target Release `V5.0.0`)
- **Gate 3 Audit**: `ATT-9736` (`Erledigt` / `GATE_PASSED`); **Stage 6 Bounce 1/5 Healed**
- **Requirements / Tests**: `REQ-DAT-052` (`.1`–`.5`) / `TST-DAT-052` (`.1`–`.5`) `[Verified]`
- **Evidence Bundle**: [docs/engineering/test_evidence/tickets/ATT-9720/](../test_evidence/tickets/ATT-9720/)

## What Was Built
1. **Gap-Safe & Timestamp-Aware Full-Window MMP Peak Extractor (`REQ-DAT-052.1`)**:
   - Added `PowerPhysiologyCalculator.computeMmpPeakPowers(...)`, `MAX_PLAUSIBLE_POWER_WATTS = 2500.0`, `DEFAULT_MMP_MAX_GAP_SECONDS = 15L`, and `MMP_BENCHMARK_WINDOWS` (`5s/1m/5m/20m`) in pure-JVM `physiology/` (`0` Kotlin compiler warnings).
   - Preserves slot positions on `null`/negative/`> 2500 W` dropouts (preventing gap-stitching of non-adjacent sprints), keeps `0 W` coasting in-place, and supports $O(N)$ segment-wise two-pointer timestamp-aware integration for variable-interval Garmin Smart Recording (`3–9 s`), auto-pause gaps (`dt > 15 s`), and corrupt timestamps without unbounded memory allocation.
   - Added `timestampsSec: List<Long?> = emptyList()` to `PowerSpeedHrSamples` (`WorkoutExportHeader.kt`) and `ORDER BY _id ASC` + `parseTimestampOffset(...)` relative-second extraction in `WorkoutRepository.getPowerSpeedHrSamples(...)` (while `DatabaseBackfillManager` projects `CAST(strftime('%s', time) AS INTEGER)` with `!cursor.isNull(0)`).
2. **Live Finalization & Import Persistence (`REQ-DAT-052.2`, `REQ-DAT-052.3`)**:
   - Wired `PostWorkoutFinalizer.finalizeLiveSession()` Stage 3 and `LegacyImportEngine.recalculateStats()` to compute `computeMmpPeakPowers`, persist `ExtremaType.MAX` rows for `POWER_PEAK_5S/1M/5M/20M`, register `AccumulatedSensors` parity, and notify `WorkoutRepository.notifyHistoricalPowerBenchmarksUpdated(workoutId)`.
3. **Idempotent Batched Backfill, Crash-Safe Restore Marker & In-Session Incremental Merge (`REQ-DAT-052.4`)**:
   - Added `KEY_HISTORICAL_POWER_PEAK_BACKFILL_V1` in `SettingsDataStore`.
   - Implemented `DatabaseBackfillManager.backfillHistoricalPowerPeaksIfPending(...)` (`Dispatchers.IO`, `AtomicBoolean` re-entry guard, `CancellationException` rethrow, O(1) DataStore bypass, `onBenchmarksUpdated` callback with zero `database -> ui` imports) and `backfillHistoricalPowerPeaksSynchronous(...)` (SQLite `NOT EXISTS` filter, `SqliteSchemaUtils.hasColumn`, `!cursor.isNull(0)`, `.use {}` cursors, batched transactions of `25`, explicit `summariesManager.saveAccumulatedSensorTypes(summariesDb, ...)` overload, and rollback-safe `updatedWorkouts += batchResults.size` strictly after `setTransactionSuccessful()`).
   - Replaced `DefaultSharedPreferences` restore flag with a dedicated synchronous marker file `File(filesDir, "power_peak_backfill_after_restore.flag")` (`FileOutputStream` + `fd.sync()`, deleted only after clean scan) completely outside `shared_prefs/` and `datastore/`, eliminating pre-`exit(0)` preference XML clobbering in `MigrationEngine.performFullRestore`.
   - Wired `DatabaseBackfillManager.backfillHistoricalPowerPeaksAfterIncrementalImport(...)` in `ImportEngine.performIncrementalImport` when `importedCount > 0` so incremental `.attbackup` merges (which do not restart the app) immediately persist peaks and emit `WorkoutMutationEvent.Finalized(-1L)` in-session.
   - Triggered startup backfill from `MainActivityWithNavigation.onCreate()` via `WorkoutRepository.triggerHistoricalPowerPeakBackfillIfPending()` (`WorkoutRepository.resetForTesting()` cancels `INSTANCE?.job`).
   - Updated `TrackingViewModel.refreshHistoricalPowerBenchmarks()` (`1,482 / 1,500` LoC) to immediately push refreshed `mmpReferencePoints` and `mmpCurveData.referencePoints` into `_uiState`.
4. **Defense-in-Depth SQL Outlier Guard (`REQ-DAT-052.5`)**:
   - Hardened `WorkoutSummariesDatabaseManager.getHistoricalPowerBenchmarks()` with `AND extremumType = 'MAX' AND value > 0 AND value <= 2500` before `GROUP BY sensorType` plus Java `Double.isFinite` range validation.

## Verification Results
- **Compiler Cleanliness**: `:app:compileDebugKotlin` verified `0` new warnings across all `ATT-9720` files (all 5 Bounce 1/5 warnings in `DatabaseBackfillManager.kt` & `PowerPhysiologyCalculator.kt` eliminated).
- **Targeted Tier-1 Unit, Robolectric & Contract Tests + `auto_gate.py` Evidence Bundle**:
  - `124 / 124` targeted Bounce 1/5 tests PASS across `11` suites (`PowerPhysiologyCalculatorTest`, `DatabaseBackfillManagerTest` incl. marker-file XML-preservation & rollback accounting tests, `BackupMigrationCycleTest` incl. full-restore marker + in-session incremental merge backfill test, `WorkoutSummariesDatabaseManagerTest`, `PostWorkoutFinalizerTest`, `TrackerServiceFinalizationTest`, `LegacyImportEnginePowerPeakTest`, `TrackingViewModelMmpTest`, `MainActivityLifecycleTest`, `ArchitectureConformanceContractTest`, `TryWithResourcesCursorAuditTest`) plus authentic `auto_gate.py` JUnit XMLs bundled in `docs/engineering/test_evidence/tickets/ATT-9720/`.
- **Live Emulator Verification (`emulator-5554`, Pixel 8 Android 15 AVD)**:
  - `:app:installDebug` + cold launch `MainActivityWithNavigation` (`Status: ok`, `CRASH_LOGCAT_CLEAN`); visually inspected [ATT-9720_startup_verify.png](img/ATT-9720_startup_verify.png) (`Rule 8.5`).
- **Invariants Preserved**: `WorkoutSummaries.db` `DB_VERSION = 33`; `TrackingViewModel.kt` `1,482 / 1,500` LoC; `WorkoutSummariesDatabaseManager.java` `3,142 / 3,148` LoC; `SlidingWindowPowerAccumulator` warm-up semantics unchanged.
