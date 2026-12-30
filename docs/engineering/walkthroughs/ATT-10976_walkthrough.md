# Stage 5 Walkthrough: ATT-10976 - Fix WorkoutSummaries Finalization Swallow, Crop NULL Baseline Rebasing, WorkoutSamplesColumnCache Drift & Query Integrity Bugs

**Ticket**: [ATT-10976](https://atrainingtracker.atlassian.net/browse/ATT-10976) | **Parent Epic**: [ATT-8119](https://atrainingtracker.atlassian.net/browse/ATT-8119) | **Gate 3**: [ATT-11044](https://atrainingtracker.atlassian.net/browse/ATT-11044) (`GATE_PASSED`) | **Target Release**: `V5.0.0`  
**Requirements & Tests**: `REQ-STB-064` (`.1`–`.5`) $\leftrightarrow$ `TST-STB-064` (`.1`–`.5`) (`[Verified]`) | **Branch**: `feature/ATT-10976` | **Author**: Lane 1/3 Author (`--as agent1`) | **Date**: 2026-12-30

---

## 1. Summary of Implemented Changes (All 4 Gate 3 Guardrails Honored)
1. **`M-2` Workout Finalization Error Propagation & Active-Recording Exclusion (`REQ-STB-064.1`)**:
   - `WorkoutSummariesDatabaseManager.java` (`2,133 / 2,145` LoC): `setWorkoutFinished(long)` returns `boolean` (`false` on `<= 0` or missing row, throws `IllegalStateException` on closed/null DB, logs & rethrows `RuntimeException`); `discardOrFinishUnfinishedWorkout(@Nullable Long excludeWorkoutId)` (+ delegating 0-arg overload) returns `int`, excludes active recording `_id != ?` when `> 0`, preserves exact 0-arg SQL when `null`, and propagates DB errors.
   - `WorkoutPauseStore.kt` & `WorkoutPauseRepository.kt`: added `excludeWorkoutId: Long? = null` to open-pause finalization queries.
   - `WorkoutRepository.kt` (`5,111 / 5,117` LoC): `markWorkoutFinishedBlocking` returns `Boolean` and gates `LiveWorkoutCardStateStore.Default.clearIfMatches(workoutId)` + `ProFeatureManager.notifyWorkoutPersisted` on `finished == true`; async `markWorkoutFinished` moves `clearIfMatches(workoutId)` behind the post-DB-success `finished == true` gate with `CancellationException`-safe `try/catch` (Gate 3 Guardrail #3); explicit 0-arg `discardOrFinishUnfinishedWorkout(): Int` preserves MockK ABI while passing active recording ID when `TrainingApplication.isTracking()`.
   - `MainActivityWithNavigation.kt`: `chooseStart()` guards `discardOrFinishUnfinishedWorkout()` with `CancellationException`-safe `try/catch`.
2. **`M-6` / `G-15` Crop NULL/Missing Baselines, Bind Args, Non-GPS `LINE_DISTANCE_m` & Post-Conditions (`REQ-STB-064.2`)**:
   - Extracted `WorkoutSamplesCropHelper.kt` (`328 / 1,500` LoC) delegated from `WorkoutSamplesDatabaseManager.pruneAndShiftSamples` (`1,106 / 1,200` LoC): keeps single `PRAGMA table_info` read (`TST-DAT-044.2`), aborts via `check(cursor.moveToFirst())` if `startRowId` is absent, resolves 6 cumulative baselines via `!isNull` + first non-null finite retained fallback, binds numeric baselines/`lapOffset` via `?` with `CASE WHEN col IS NULL THEN NULL ELSE MAX(0, col - ?) END`, clears stale `LINE_DISTANCE_m = NULL` on non-GPS rows when `newStartLatLng != null`, and enforces post-conditions (`COUNT(*)`, `MIN(_id)`, `MAX(_id)`, rebased `MIN == 0`, `MIN(LAP_NR) >= 1`) before `setTransactionSuccessful()`.
3. **`G-03` / `G-08` Cache-Synced `WorkoutSamples.db` Dynamic DDL & Sorted HRV Anchor (`REQ-STB-064.3`)**:
   - `WorkoutSamplesDatabaseManager.ensureColumnExists` returns `true` when verified present (newly added OR already present, updating `mColumnCache.recordColumnAdded`) and `false` only on DDL exception (invalidating cache, Gate 3 Guardrail #1).
   - Wired through `WorkoutSamplesHrRrBackfillHelper`, `WorkoutSamplesSwimAndStatsHelper`, `ErtsPostWorkoutRecomputer` (`619 / 950` LoC; explicit 6-arg `updateSamplesDatabase` overload delegating to 7-arg with 0 Kotlin compiler warnings) $\rightarrow$ `ErtsSummaryPersistenceHelper` $\rightarrow$ `ErtsRunningDynamicsRecomputer` (Gate 3 Guardrail #2, default fallback retained for direct tests), and `hrv/HrvPostWorkoutRecomputer` (gating `UPDATE` on verified columns and anchoring unparseable timestamps to `sortedBeats.first().beatTimestampMs`).
4. **`G-06` & `G-08` Integrity Hardening (`REQ-STB-064.4`–`.5`)**:
   - Checked `insert() == -1L` rollback/null guards in `RoutesDatabaseManager.kt` (`1,274 / 1,280` LoC), `KnownLocationsDatabaseManager.java`, `TrackingViewsDefaultLayoutSeeder.kt`, `TrackingViewsGridMutationHelper.kt`, and `hrv/WorkoutRrDatabaseManager.kt`.
   - Fixed SQL `NULL` `cluster_id -> -1L` (`RoutesDatabaseManager`), `safeDecodePolyline` (`WorkoutClusterCorridorDetector`), null-safe `COLUMN_NAME` (`WorkoutClusterDatabaseManager`), positive finite tolerance guards (`WorkoutClusterEngine`, `WorkoutClusterSimilarityMath`), antipodal geodesic guard (`KnownLocationsGeometryMath`), and verified `RrBeatTimestampReconstructor` overflow clamp (`ATT-10139`).
   - Hardened `TrackingViewsGridMutationHelper.moveSensorField` (`targetRow >= 1`, `targetCol == -1 || >= 1`, collision-safe two-pass negative-temp `SECTION_DIVIDERS_TABLE` shifts via `@JvmStatic` `shiftSectionDividersCollisionSafe` across `moveSensorField`, `normalizeGrid`/`remapSectionDividers`, and `TrackingViewsDatabaseManager.insertSensorFieldAt(colNr = -1)`, Gate 3 Guardrail #4 & Bounce 1/5), `WorkoutSummariesClusterStatsQueries` (`MAX(CAST(strftime('%s', timeStart) AS INTEGER))`), `WorkoutMmpBenchmarkQueries` (`INNER JOIN`), `EquipmentDbHelper` (`Retired IS NULL`, `long equipmentId`, `EquipmentMutationNotifier` on retire/unlink), and DB-first `deletePhotosForWorkout`.
5. **SWE.3 Living Design Docs**: Updated `persistence_managers.md` (`v1.0.36`) and `workout_repository.md` (`v1.0.30`). Zero `DB_VERSION` bumps, `0` `strings*.xml` edits, `0` UI/Compose edits.

---

## 2. Verification Evidence & Test Results
- **Tier-1 Targeted Unit/Robolectric/Contract Verification (`--rerun`, `--max-workers=2`)**: **`216/216 PASS`** across `18` classes (`0` failed, `0` errors, `0` skipped).
- **Static Analysis & Safety Linters**: `:app:detekt` **PASS** (`0` unbaselined issues; `detekt-baseline.xml = 5,377`, `lint-baseline.xml = 128`, `pmd-baseline.xml = 50` untouched post-rebase onto `860b22ea`); `lint_cursor_safety.py`, `lint_lifecycle_safety.py`, `lint_safe_enum.py`, `check_secrets_hygiene.py` **4/4 PASS**.
- **Machine-Generated Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10976/manifest.json`](../test_evidence/tickets/ATT-10976/manifest.json).

| Test Suite | Result | Verified Requirements / Invariants |
| :--- | :---: | :--- |
| `DatabaseFinalizationCropAndIntegrityHardeningTest` | `11/11 PASS` | `@Tst("TST-STB-064.1"`–`.5")`: Real-SQLite & JVM proof for `M-2`, `M-6`/`G-15`, `G-03`, `G-06`, `G-08` incl. all 4 Gate 3 guardrails |
| `WorkoutSummariesDatabaseManagerTest` & `WorkoutSummariesPauseMigrationTest` | `16/16 PASS` | Summary/pause finalization parity & zero migration regressions |
| `WorkoutSamplesDatabaseManagerTest`, `ColumnCacheTest` & `HrBackfillTest` | `28/28 PASS` | Single-`PRAGMA` crop (`TST-DAT-044.2`), column cache sync & HR/RR backfill |
| `ErtsRunningDynamicsRecomputerTest`, `HrvPostWorkoutRecomputerTest` & `RrBeatTimestampReconstructionTest` | `32/32 PASS` | ERTS RD DDL wiring, HRV recomputation & `ATT-10139` 32-bit overflow clamp |
| `TrackingViewsDatabaseManagerTest` & `WorkoutMmpBenchmarkQueriesTest` | `43/43 PASS` | Grid mutations, divider shifts & `INNER JOIN` MMP PRs |
| `MainActivityLifecycleTest` & `ControlTrackingViewModelTest` | `55/55 PASS` | `chooseStart()` error handling & active-recording exclusion callers |
| `DatabaseBackfillManagerTest` & `DatabaseResourceLockAndAtomicityTest` | `PASS` | `INNER JOIN` MMP PR benchmarks with valid summary rows & explicit 6-arg `ErtsPostWorkoutRecomputer.updateSamplesDatabase` overload parity (0 Kotlin compiler warnings) |
| `ArchitectureConformance`, `DetailedDesignParity`, `InterfaceSignatureDrift`, `TryWithResourcesCursor` & `SafeEnum` Audit Tests | `31/31 PASS` | LoC budgets, SWE.3 symbol parity, ABI stability, cursor & enum safety |

---

## 3. Hardware / Visual Verification (`emulator-5554`)
- Installed `app-play-debug.apk` on `emulator-5554`, cold-booted `MainActivityWithNavigation` (`Status: ok`, `FATAL_CRASH_LINES=0`), and visually inspected `img/ATT-10976_emulator_smoke.png` (`540×1200`, `64.6 KB <= 250 KB`) via `read_file` (`Rule 8.5`): Start tab, sensor action bar, sport selectors, and Select Route card render cleanly with zero UI regressions (`Localization Parity: N/A - 0 UI string changes`).

![ATT-10976 Emulator Smoke](img/ATT-10976_emulator_smoke.png)
