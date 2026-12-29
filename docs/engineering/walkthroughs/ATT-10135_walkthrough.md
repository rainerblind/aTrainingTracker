# Stage 5 Walkthrough: ATT-10135 - Fix SQLiteStatement Leaks, Blocking Geocoder RPC in SQLite Locks & Non-Atomic Cross-DB Mutations (G-03, G-04, G-06, G-10)

**Ticket**: [ATT-10135](https://atrainingtracker.atlassian.net/browse/ATT-10135) | **Gate 3**: [ATT-10336](https://atrainingtracker.atlassian.net/browse/ATT-10336) (`PASS`) | **Epic**: [ATT-235](https://atrainingtracker.atlassian.net/browse/ATT-235)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-12-09_01_Früh` | **Branch**: `feature/ATT-10135`  
**Requirement / Test Trace**: `REQ-STB-048` (`.1`–`.4`) $\leftrightarrow$ `TST-STB-048` (`.1`–`.4`) `[Verified]` | **Date**: 2026-12-09

---

## 1. Summary of Implemented Changes
1. **G-03 Deterministic `SQLiteStatement` Closure (`REQ-STB-048.1`)**:
   - `WorkoutSamplesDatabaseManager.java` (`1,467 / 1,500` LoC): wrapped all 5 compiled statements in Java `try (SQLiteStatement stmt = db.compileStatement(...))` (`incrementLapNumbersFromSample`, `decrementLapNumbersAbove`, `updateLapNumberForSampleRange`, and both update & insert branches of `applySwimKinematicsIntervals`).
   - `ErtsPostWorkoutRecomputer.kt` (`1,479 / 1,500` LoC) & `WorkoutRrDatabaseManager.kt` (`221 / 1,500` LoC): wrapped `db.compileStatement(sql).use { stmt -> ... }` in `updateSamplesDatabase` and `insertIntervals`.
2. **G-04 Lock-Free & Transaction-Free Geocoder RPCs and Broken 3-DB Lock Chain (`REQ-STB-048.2`)**:
   - `KnownLocationsDatabaseManager.java` (`922 / 1,500` LoC): refactored `learnLocation` and `recordWorkoutStart` into a 3-phase flow (single-read fast path under `synchronized (this)` for existing named locations with 0 Geocoder RPCs; lock/tx-free `LocationNameResolver.resolveLocationNameBlocking(...)` in Phase 2; TOCTOU re-check + fast write tx in Phase 3; `healLegacyLocationsAsync()` dispatched post-lock/post-tx); moved chunk placeholder name resolution in `healLegacyLocations` outside `synchronized (this)` and SQLite transactions while re-reading `getMyLocation(loc.id)` inside the write tx to protect concurrent altitude locks (`isLocked`), custom renames, and deletes from TOCTOU clobbering.
   - `WorkoutClusterEngine.kt` (`1,606 / 1,635` LoC): added private `learnFromWorkoutInternal` / `learnFromRouteInternal` preserving all public ABIs and deferred all `ensureStartingLocationAnchor(start)` calls strictly after `clusterLock` and all DB transactions commit across `learnFromWorkout`, `learnFromRoute`, `migrateHistory`, `recalculateHistory`, and `createAutoClusterFromImport`.
3. **G-06 Off-Upgrade Equipment Reconciliation, `WHEEL_POSITION` & `WheelCircumferenceHistory` Preservation & Referencing-First Compensation (`REQ-STB-048.3`)**:
   - `EquipmentDbHelper.java` (`1,313 / 1,500` LoC) + `DatabaseBackfillManager.kt` (`756 / 1,500` LoC) + `TrainingApplication.java` (`2,008 / 2,050` LoC): replaced synchronous cross-DB reconciliation in `onUpgrade(oldVersion < 3)` with durable `equipment_reconciliation_pending.flag` marker (null/empty-`filesDir` safe) plus `AtomicBoolean` post-commit `onOpen()` off-thread dispatch (`!db.isReadOnly()`) so reconciliation runs during the first upgrade session while `TrainingApplication.onCreate()` serves as crash-recovery fallback, serialized via generation-fenced `reconcileEquipmentDuplicatesIfPending` / `reconcileEquipmentDuplicatesAsync` under `markerLock`.
   - `EquipmentReconciliationHelper.kt` (`537 / 1,500` LoC): implemented pre-flight secondary-DB open guard and strictly non-nested Referencing-First transactions (`SportTypeLinks.db` Phase 1a $\rightarrow$ `WorkoutSummaries.db` Phase 1b $\rightarrow$ `Equipment.db` Phase 2 final commit) capturing pre-group snapshots atomically inside each phase's `inTransaction` block with exact compensation on Phase 1b/2 failure, schema-guarded `WHEEL_POSITION` preservation/upgrade, `WheelCircumferenceHistory.equipment_id` migration, and `EquipmentRepository.notifyCircumferenceHistoryChanged(null)`.
4. **G-10 Canonical Cluster Transactions, `insertCluster > 0` Guards & Single-Tx ERTS Summary (`REQ-STB-048.4`)**:
   - `WorkoutClusterEngine.kt`: enforced canonical non-inverting transaction order `clusterLock` $\rightarrow$ `WorkoutSummaries.db` $\rightarrow$ `Routes.db` $\rightarrow$ `RouteClusters.db` across `migrateHistory`, `recalculateHistory` (moving `deleteAllClusters()` inside the atomic tx), `mergeClusters` (with `sourceId <= 0L || targetId <= 0L || sourceId == targetId` guard), and `splitCluster` (`workoutRepo` $\rightarrow$ `clusterRepo` + `check(newClusterId > 0L)`); guarded `insertedId > 0L` across all `insertCluster` call sites.
   - `ErtsPostWorkoutRecomputer.kt` + `ErtsRunningDynamicsRecomputer.kt` (`295 / 1,500` LoC): split `persistSummaryExtrema` & `syncLaps` (preserving `updateSummariesAndLaps` ABI), committed map/streams, scalar summary totals, extrema, and RD summary extrema in one `summariesDb.inTransaction`, and executed `Laps.db` syncs strictly post-commit.
   - Synced SWE.3 living detailed design in `docs/architecture/detailed_design/persistence_managers.md`.

## 2. Verification & Evidence
* **Machine Evidence Bundle (`ATT-9544`)**: `docs/engineering/test_evidence/tickets/ATT-10135/evidence_summary.json` (SHA-256 `manifest.json`, `junit_summary.json`, dependency-selected `auto_gate.py` run).
* **Tier 1 Targeted Unit, Robolectric SQLite & Contract Scope (`18 suites`, `166/166 PASS`, `0 fail`, `0 skip`, `0` compiler warnings on modified files)**:

| Verification Scope | Suites / Classes | Result |
| :--- | :--- | :---: |
| `TST-STB-048.1`–`.4` (G-03/G-04/G-06/G-10 + Bounce 1/5) | `DatabaseResourceLockAndAtomicityTest` (`11/11`, `@Tst("TST-STB-048.1"`–`.4")`) | **11/11 PASS** |
| Statement Closure & ERTS Persistence | `WorkoutSamplesDatabaseManagerTest` (`12/12`), `WorkoutRrDatabaseManagerTest` (`8/8`), `ErtsPostWorkoutRecomputerTest` (`30/30`), `ErtsRunningDynamicsRecomputerTest` (`7/7`) | **57/57 PASS** |
| Geocoder Lock-Free & Cluster Atomicity | `KnownLocationsDatabaseManagerTest` (`18/18`), `WorkoutClusterMergeTest` (`2/2`), `WorkoutClusterSplitTest` (`4/4`), `WorkoutClusterEngineLocationSeedTest` (`2/2`), `WorkoutClusterEngineOptimizationTest` (`4/4`), `WorkoutClusterRepositoryTest` (`14/14`) | **44/44 PASS** |
| Equipment Reconciliation, Backfill & Schema | `EquipmentDeduplicationMigrationTest` (`3/3`), `DatabaseBackfillManagerTest` (`9/9`), `DatabaseIntegrityConcurrencyAndLocaleTest` (`13/13`), `SqliteSchemaParityContractTest` (`9/9`) | **34/34 PASS** |
| Architecture, SWE.3 & ABI Parity Contracts | `ArchitectureConformanceContractTest` (`14/14`), `DetailedDesignParityContractTest` (`3/3`), `InterfaceSignatureDriftContractTest` (`3/3`) | **20/20 PASS** |

* **Static Analysis & Governance**: `:app:detekt` **PASS** (`0` findings across modified `.kt` files); `:app:pmdMain` `0` findings on modified files (4 pre-existing unrelated findings in `TrackingViewsDatabaseManager.java`); `verify_requirement_governance.py --sync-indexes` exit `0`; `0` UI/Compose/string changes (`UI Consistency: N/A`); `agent_emulator.py check-install-required` reported `INSTALL_REQUIRED=true` (`TrainingApplication.java` + `database/` runtime files for Stage 6 Cold Review).
