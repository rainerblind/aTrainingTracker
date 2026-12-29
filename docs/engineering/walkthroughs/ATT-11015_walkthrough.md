# Stage 5 Walkthrough: ATT-11015 - Fix WorkoutClusterEngine Monolithic SQLite Transaction Starvation & Infinite Startup Loop

**Ticket**: [ATT-11015](https://atrainingtracker.atlassian.net/browse/ATT-11015) | **Parent Epic**: [ATT-235](https://atrainingtracker.atlassian.net/browse/ATT-235) | **Target Release**: `V5.0.0` (backport `release/V5.0.0__276`)  
**Requirements & Tests**: `REQ-STB-062` (`.1`–`.3`) $\leftrightarrow$ `TST-STB-062` (`.1`–`.3`) (`[Verified]`) | **Branch**: `feature/ATT-11015` | **Author**: Lane 1 Author (`--as agent1`) | **Date**: 2026-12-29

---

## 1. Summary of Implemented Changes
1. **Batch `clusterId` Lookup Preserving `REQ-STB-061.3` (`ClusterWorkoutDataPort.kt`, `479 / 480` LoC)**:
   - Added chunked `getWorkoutClusterIds(workoutIds)` (`<= 500` args via `SqliteSchemaUtils`) to `BatchedClusterWorkoutDataPort` and `SummariesManagerClusterWorkoutDataPort`, resolving `clusterId`s in `< 2 ms` while keeping `WorkoutSummariesDatabaseManager.java` and its 10-column `CLUSTER_CANDIDATE_COLUMNS` projection completely untouched (`0` cherry-pick conflicts on `release/V5.0.0__276`).
2. **Non-Monolithic Chunked Migrator, Lock-Free Scoring & Crash-Safe Recalculation (`WorkoutClusterEngine.kt` `1,494 / 1,500` LoC, `WorkoutClusterHistoryMigrator.kt` `300 / 350` LoC, `WorkoutClusterMigrationSeedLoader.kt` `153 / 1,500` LoC, `WorkoutClusterRepository.kt` `1,254 / 1,500` LoC)**:
   - Eliminated the monolithic 3-DB transaction in `WorkoutClusterEngine.migrateHistoryInternal()`. All candidate scans (cursor closed immediately), batched extrema preloads, inline `mapPolyline`/`bounds` reads, `PolyUtil.decode()`, and `suggestCluster()` similarity evaluations execute strictly outside `clusterLock` and SQLite write transactions.
   - Commits run strictly in bounded `MIGRATION_BATCH_SIZE = 15` chunks obeying canonical non-inverting order (`migrationLock -> clusterLock -> WorkoutSummaries.db -> Routes.db -> RouteClusters.db`) with `Thread.yield()` between chunks and strictly post-commit `ensureStartingLocationAnchor()` (`REQ-STB-048.2.2`).
   - Incremental resumability (`clearExistingClusters == false`) skips routes/workouts carrying valid `clusterId > 0L` present in `RouteClusters.db` (zero extrema/polyline loads), re-fetches authoritative clusters under `clusterLock` before commit, self-heals orphaned `clusterId`s, unconditionally records `tempToReal[action.targetId] = id` on insert (preventing N-way duplicate clusters on concurrent workout skip or cluster deletion), and normalizes blank route/workout/`stripHitCount` names to `null` with defensive fallback in `applySeedToCluster()` (preserving existing cluster names).
   - Crash-safe `recalculateHistory` (`clearExistingClusters == true`) plans Phase 1 & Phase 2 in memory (preserving existing clusters on Phase 1/2 failure per `TST-STB-048.4`), commits newly inserted clusters with `hitCount = 0` & `previewPaths = emptyList()`, and links workouts chronologically in `15`-item chunks (`ignorePreviousCluster = true`).
   - Guarded `WorkoutClusterRepository.runInTransaction()` (bumping `clusterStateVersion` at entry and `finally`) and `loadAllClustersLightweight()` (`healZeroHitCountIfStillCurrent()` under `clusterLock`) so concurrent init-time hydration can never overwrite multi-batch `recalculateHistory()` `hitCount` or `previewPaths`.
3. **Startup Short-Circuit Guard, Background Thread Priority & Failure Resilience (`TrainingApplication.java`, `2,073 / 2,075` LoC)**:
   - Added single-arg read-only `WorkoutClusterEngine.hasPendingHistoryMigration(context)` (ignoring validly clustered rows and ineligible indoor/short `<= 100 m` workouts).
   - Hardened `TrainingApplication.runWorkoutClusterMigration()` to short-circuit fresh installs where neither `WorkoutSummaries.db` nor `Routes.db` exists on disk, otherwise spawning named thread `"WorkoutClusterMigration"` with `Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)` invoking `@VisibleForTesting protected boolean executeWorkoutClusterMigrationIfPending()`: snapshots `cSharedPreferences` locally, short-circuits immediately persisting `migration_workout_clusters_v2 = true` when already migrated, and wraps both pending check and migration in `try/catch (Exception)` so transient errors leave the flag `false` for clean resume on next launch.
4. **SWE.3 Detailed Design & Integration Test Hygiene (`docs/architecture/detailed_design/persistence_managers.md` `v1.0.34` `158 / 170` LoC, `FileExportersIntegrationTest.kt`)**:
   - Updated threading/locking invariants, collaborators, LoC ceilings, and test traceability for `WorkoutClusterHistoryMigrator` / `WorkoutClusterMigrationSeedLoader` (`REQ-PRO-114`).
   - Added missing `WorkoutSummariesDatabaseManager.setInstanceForTesting(null)` / `LapsDatabaseManager.resetForTesting(null)` / `WorkoutSamplesDatabaseManager.resetForTesting(null)` calls prior to `cleanupAll()` (`deleteDatabase`) in `FileExportersIntegrationTest` so WAL-backed SQLite handles (`ATT-10977`) are closed before unlinking DB files.

---

## 2. Verification Evidence & Test Results
- **Scope**: `tools/auto_gate.py --ticket ATT-11015 --tier tier-a --base-ref sprint/2026-12-29_01_Früh --max-android-suites 24 --write-bundle --advance-jira` **PASS (12/12 checks)** on `b29f40ae` (`25` Tier-0 Android suites, `151/151 PASS`; `15/15` Python tests PASS; `:app:detekt` `0` unbaselined findings across all 7 `.kt` files; `10/10` LoC budgets PASS; `0` new PMD/lint baseline regressions; `0` semicolon-packed lines), plus extended Tier-1 targeted run (`32` suites, `210/210 PASS`). Non-UI persistence/startup fix (`0` UI/Compose/resource edits).
- **Machine-Generated Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-11015/manifest.json`](../test_evidence/tickets/ATT-11015/manifest.json) (commit `b29f40ae`, `25` Android suites / `151` tests + `1` Python suite / `15` tests).

| Test Suite | Result | Verified Requirements / Invariants |
| :--- | :---: | :--- |
| `WorkoutClusterMigrationBatchingAndResumabilityTest` | `6/6 PASS` | `@Tst("TST-STB-062.1"`–`.3")`: `>= 3` bounded short tx for 32 workouts, lock/tx-free scan/extrema, concurrent read non-starvation, Phase-2 crash-safe `recalculateHistory` + sequential `#N` naming, resumable zero-extrema/zero-update skip of `1..10` + concurrent rename preservation + orphan healing, concurrent skip/delete N-way duplicate prevention, blank route/workout name preservation, startup short-circuit + indoor/short skip + failure flag preservation + null prefs guard |
| `WorkoutClusterRepositoryTest` | `14/14 PASS` | `loadAllClustersLightweight()` stale-version guard & `runInTransaction()` version bumping |
| `WorkoutCluster*` (25 existing suites) | `141/141 PASS` | Zero regressions across cluster scoring, corridor detection, auto-naming, counters, splits, merges, imports, SQLite migrations & repository flows |
| `DatabaseResourceLockAndAtomicityTest` | `11/11 PASS` | `TST-STB-048.1`–`.4`: post-commit start anchors, canonical lock/tx order, `recalculateHistory` rollback safety, `insertCluster > 0L` guards |
| `DatabaseContextExceptionAndHygieneHardeningTest` | `9/9 PASS` | `TST-STB-061.1`–`.3`: `10`-column `CLUSTER_CANDIDATE_COLUMNS` untouched, context normalization & cancellation safety |
| `TrainingApplicationTrackingTest` & `TcxImportStravaToggleTest` | `28/28 PASS` | `TrainingApplication` lifecycle parity & import `UPLOAD_TO_STRAVA` opt-out preservation |
| `ArchitectureConformanceContractTest` & `DetailedDesignParityContractTest` | `21/21 PASS` | `0` `.ui.*` imports in `database/`, LoC budgets & `0` semicolon-packed lines (`ATT-10656`), `persistence_managers.md` SWE.3 symbol parity |
| `:app:detekt` | `PASS` | `0` unbaselined Kotlin issues across all touched/new files |

---

## 3. Release Backport Readiness (`release/V5.0.0__276`)
- Surgical diff confined to `ClusterWorkoutDataPort.kt`, `WorkoutClusterHistoryMigrator.kt` *(new)*, `WorkoutClusterMigrationSeedLoader.kt` *(new)*, `WorkoutClusterEngine.kt`, `WorkoutClusterRepository.kt` (minimal `runInTransaction` / `loadAllClustersLightweight` guard), `TrainingApplication.java`, `WorkoutClusterMigrationBatchingAndResumabilityTest.kt` *(new)*, and `FileExportersIntegrationTest.kt`; `WorkoutSummariesDatabaseManager.java` untouched (`0` `DB_VERSION` bumps, `0` `strings*.xml` edits) for direct cherry-pick onto `release/V5.0.0__276`.
