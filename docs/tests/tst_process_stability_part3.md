# Living Test Specification: Engineering Process, Stability & Architecture (Part 3 of 3)

**Document ID**: `DOC-TST-PRO-P3`  
**Version**: 1.0.4  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  

**Domain**: `process_stability_part3`  
**Prefixes**: `ARC`, `BLD`, `BUG`, `INT`, `LIV`, `LOG`, `MAN`, `NFR`, `PRO`, `REG`, `SEC`, `STB`, `STR`, `TOOL`, `TST`  
**Scope**: ASPICE governance, infinite context, crash stability, build architecture, security, and developer tools.  
**Total Tests**: 3

---

### TST-PRO-193: **Stage 6 Resumed Bounce Outage-Probe Chronology, Isolated Heavy Replay `2400s` Timeout Floor & Parallel Lane Refill Verification Suite (`ATT-11028`)** [Verified]
- **Target Release**: `V5.0.1`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit, Review
- **Requirement(s)**: `REQ-PRO-193` (`REQ-PRO-193.1`, `REQ-PRO-193.2`, `REQ-PRO-193.3`)
- **Component**: `tools/test_jira_util.py`, `tools/test_auto_gate.py`, `tools/verify_skills.py`, `tools/verify_requirement_governance.py`
- **Jira**: `ATT-11028`
- **Test Description**:
  1. *Resumed Bounce Outage-Probe Chronology & First-Pass Guard Verification (`TST-PRO-193.1`, `tools/test_jira_util.py`)*:
     • Verify offline behavioral unit tests (`TestATT11028BounceOutageProbeChronology` with mocked Jira + `agentapi` resolver): (a) accept resumed reviewer `R` with prior `[FINAL REVIEW (AGENT) — BOUNCE 1/5]` (`conv_id=R`) when refreshed Sonnet `M405` + Opus `M402` probes (`0` steps) satisfy `p_dt > prior_bounce_dt` and `180s <= current_utc - p_dt <= 3600s` (including multi-bounce latest-timestamp matching and same-window pre-bounce circuit-breaker reuse); (b) reject first-time reviewer without prior bounce (`exit 1`), replacement reviewer `R2 != R` (`exit 1`), missing/unparseable bounce `created` (`exit 1`), pre-bounce probe `rev_dt < p_dt <= prior_bounce_dt` (`exit 1`), under-stalled refreshed probe (`current_utc - p_dt < 180s`, `exit 1`), future refreshed probe (`exit 1`), expired refreshed probe (`> 3600s`, `exit 1`), and asymmetric mixed probes where one probe violates chronology (`exit 1`). Tag `@tst("TST-PRO-193.1")`.
  2. *Isolated Heavy Replay `2400s` Timeout Floor & `TimeoutExpired` Handling Verification (`TST-PRO-193.2`, `tools/test_auto_gate.py`)*:
     • Verify offline behavioral unit tests (`TestATT11028IsolatedHeavySuiteTimeoutFloor` with mocked `_run_cmd`): (a) `resolve_android_batch_timeout()` raises default (`1800s`) and low `--cmd-timeout` (`1500s`) to `>= 2400s` exclusively for `ISOLATED_HEAVY_SUITES` (`OfflineTelemetryCorpusSlowReplayTest`) while retaining `1800s` / `1500s` for non-heavy batches; (b) higher `--cmd-timeout` (`3600s`) is preserved without capping down; (c) positive `ATT_ISOLATED_HEAVY_SUITE_MIN_TIMEOUT_SEC` overrides the heavy floor while malformed/non-positive env falls back safely to `2400s`; (d) `run_android_tests()` passes computed per-batch timeouts to `_run_cmd()`, converts `subprocess.TimeoutExpired` into a structured `rc = 124` failure, and CLI `--cmd-timeout` threads through `main()`/`run_automated_gates()` (rejecting `<= 0`). Tag `@tst("TST-PRO-193.2")`.
  3. *Skill & Governance Parity Verification (`TST-PRO-193.3`, `tools/verify_skills.py`, `tools/verify_requirement_governance.py`, `tools/test_jira_util.py`)*:
     • Verify `python3 tools/verify_skills.py`, `python3 tools/verify_requirement_governance.py`, and `python3 -m unittest tools/test_jira_util.py tools/test_auto_gate.py` pass `100%` (including `TestAtt10282JiraModularizationAndHygiene` enforcing `tools/_jira/stage_gates.py <= 1,500` LoC and zero silent `except: pass`), and review-verify parallel post-PASS `pack-sprint --lanes 3` + Author dispatch guidance across `.agents/skills/{sprint-planner,schicht-orchestrator,stage6-final-review}/SKILL.md` without adding brittle live-markdown assertions (`Rule 8.10` `tools/` Testing Policy). Tag `@tst("TST-PRO-193.3")`.

### TST-STB-066: **`database/` Cross-DB Cluster Atomicity, Non-Blocking Geocoder, Wheel-Position/Location Corruption Guards & Managed Backfill Executors Suite (`ATT-10975`)** [Verified]
- **Target Release**: `V5.0.1`
- **Priority**: Critical
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / Review
- **Requirement(s)**: `REQ-STB-066` (`REQ-STB-066.1.1`, `REQ-STB-066.1.2`, `REQ-STB-066.2`, `REQ-STB-066.3.1`, `REQ-STB-066.3.2`, `REQ-STB-066.4.1`, `REQ-STB-066.4.2`)
- **Component**: `WorkoutClusterRepository.kt`, `WorkoutClusterEngine.kt`, `WorkoutClusterMutationHelper.kt`, `WorkoutClusterHistoryMigrator.kt`, `ClusterPersistencePorts.kt`, `ClusterWorkoutDataPort.kt`, `RoutesDatabaseManager.kt`, `KnownLocationsDatabaseManager.java`, `LocationNameResolver.kt`, `EquipmentDbHelper.java`, `DatabaseBackfillManager.kt`
- **Jira**: `ATT-10975`
- **Test Description**:
  1. *Synchronized Cluster Mutations, Bulk/Single Sync Unlink Parity & Referencing-First Merge/Split Compensation (`TST-STB-066.1`, `DatabaseClusterAtomicityGeocoderAndCorruptionHardeningTest`, `DatabaseResourceLockAndAtomicityTest`, `WorkoutClusterDeleteTest`)*:
     • Verify `WorkoutClusterRepository` and `DirectSqliteClusterStoragePort` `deleteCluster`/`deleteClusterSync`/`deleteAllClustersSync` acquire `WorkoutClusterEngine.clusterLock`, unlink `WorkoutSummaries.db` and `Routes.db` before deleting from `RouteClusters.db`, and restore exact `(id -> oldClusterId)` snapshots on Phase 2/3 failure (with both overriding `deleteClusterRowInTransaction`/`deleteAllClustersInTransaction`); verify `refreshClusters` Phase 2 runs `WorkoutSummaries`/`Routes` TOCTOU re-checks under `clusterLock` strictly before opening the `RouteClusters.db` tx and re-reads live rows; verify `healUntrimmedClusterNames` batches writes under `clusterLock` without self-invalidating `clusterStateVersion`.
     • Verify `WorkoutClusterMutationHelper.mergeClusters` and `splitCluster` execute non-nested Referencing-First transactions (`!inTransaction()` on outer DBs during inner phases) and restore strictly migrated `sourceWorkoutIds`/`sourceRouteIds` (preserving pre-existing `targetId` members) or delete newly created split clusters on Phase 2/3 abort.
  2. *Non-Blocking Placeholder-First & Non-Wedging Bounded Geocoding Off `TrackerService.mDbExecutor` (`TST-STB-066.2`, `DatabaseClusterAtomicityGeocoderAndCorruptionHardeningTest`, `DatabaseResourceLockAndAtomicityTest`, `TrackerServiceWorkoutStartTest`, `DataStoreHotPathContractTest`)*:
     • Block geocoder lookup on a `CountDownLatch`; assert `KnownLocationsDatabaseManager.recordWorkoutStart`, `learnLocation`, and `WorkoutClusterEngine.ensureStartingLocationAnchor` return in `< 100 ms` with the coordinate placeholder persisted so queued `TrackerService.mDbExecutor` tasks complete unblocked.
     • Verify API 33+ `Geocoder.GeocodeListener` + `withTimeoutOrNull` / API < 33 detached lookup `Future.get(5_000L)` + `cancel(true)` returns fallback cleanly without wedging `"KnownLocationsBg"` (`@WorkerThread` retained on `resolveLocationNameBlocking`), and verify async upgrade honors `cInstance == this && isDatabaseOpen()` (`§5.5`) and unlocked/placeholder TOCTOU guard.
  3. *`EquipmentDbHelper` Wheel-Position Read Rollback & `upsertLocationByGeofence` Placeholder Guard (`TST-STB-066.3`, `DatabaseClusterAtomicityGeocoderAndCorruptionHardeningTest`, `EquipmentDbHelperMigrationTest`, `EquipmentDbHelperRetiredTest`, `KnownLocationsDatabaseManagerTest`, `KnownLocationsManualCalibrationTest`)*:
     • Simulate `SQLiteException` while querying `existingPositions` in `EquipmentDbHelper.updateEquipment` and `setEquipmentLinks`; assert the exception propagates, `setTransactionSuccessful()` is never invoked, `LINKS` is not deleted, and `FRONT`/`REAR` wheel positions survive intact.
     • Verify `KnownLocationsDatabaseManager.upsertLocationByGeofence` preserves `"Home"` on both unlocked (`isLocked = false`) and locked (`isLocked = true`) rows when the incoming name is a coordinate placeholder (`"Startort (48.13, 11.57)"`), while permitting real-to-real renames and placeholder-to-real upgrades.
  4. *Managed Daemon Executors, Retryable `LEGACY_RAW`/`AUTO_LEARNED` Healing & Contract Parity (`TST-STB-066.4`, `DatabaseClusterAtomicityGeocoderAndCorruptionHardeningTest`, `DatabaseBackfillManagerTest`, `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`)*:
     • Verify `KnownLocationsDatabaseManager.healLegacyLocationsAsync` runs on a managed daemon executor, coalesces overlapping calls, retries cleanly after `ElevationResult.Error` or an unlocked `LEGACY_RAW`/`AUTO_LEARNED` insert/upsert (`addNewLocation`, `upsertLocationByGeofence`), resets healing flags & test executor cleanly in `resetForTesting(...)`/`resetHealingDispatchedForTesting()`, and short-circuits once all legacy rows are healed.
     • Verify `DatabaseBackfillManager.reconcileEquipmentDuplicatesAsync` serializes on a managed daemon executor without raw `Thread` instantiation, and verify `persistence_managers.md` & `tracker_service.md` SWE.3 parity, LoC ceilings (`TrackerService.java <= 3,342`, `WorkoutRepository.kt <= 5,117`, `WorkoutSummariesDatabaseManager.java <= 2,145`), and `0` `strings*.xml` edits (`Localization Parity: N/A - 0 UI string changes`).

---

### TST-ARC-011: **`repositories/` Upward `ui.*` Decoupling, `§2.5`/Thread-Confinement & `CoroutineScope` Closure, Monolith Decomposition & Hygiene Verification Suite (`ATT-10145`)** [Verified]
- **Target Release**: `V5.0.1`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit, Review
- **Requirement(s)**: `REQ-ARC-011` (`REQ-ARC-011.1`, `REQ-ARC-011.2`, `REQ-ARC-011.3`, `REQ-ARC-011.4`)
- **Component**: `ArchitectureConformanceContractTest.kt`, `RepositoriesArchitectureHardeningTest.kt`, `BANALServiceRepositoryItpmsWiringTest.kt`, `ItpmsSessionCoordinatorResilienceTest.kt`, `KnownLocationsRepositoryTest.kt`, `RoutesRepositorySyncTest.kt`, `WorkoutSensorMergeRepositoryTest.kt`, `MultisportLapCoordinatorTest.kt`
- **Jira**: `ATT-10145`
- **Test Description**:
  1. *Upward `ui.*` Layer Decoupling & Domain TPMS Alert Bridging Verification (`TST-ARC-011.1`, `ArchitectureConformanceContractTest.kt`, `RepositoriesArchitectureHardeningTest.kt`)*:
     • Verify via `ArchitectureConformanceContractTest` that none of the target `repositories/` files import `com.atrainingtracker.*.ui.*` (with `WorkoutDeletionCoordinator.kt` explicitly bounded to the single `WorkoutMutationEvent` sealed-class import pending Slice 2 `ATT-11040` / `KT-34281`) and `ItpmsSessionCoordinator.kt` contains zero `R.string` / `Locale.US` UI alert formatting; verify via JVM unit tests in `RepositoriesArchitectureHardeningTest` that emitting `TpmsAlertEvent` on `TpmsAlertEventBus` bridges cleanly to `WorkoutNavigationEvents.tpmsAlert` using `Locale.getDefault()` formatting and clears symmetrically on `consumeTpmsAlert()`, while legacy `ui/` `typealias` shims and `DeletableWorkoutSnapshot` remain binary/source compatible. Tag `@Tst("TST-ARC-011.1")`.
  2. *Thread Confinement, `§2.5` DB Encapsulation & `CoroutineScope` Removal Verification (`TST-ARC-011.2`, `ArchitectureConformanceContractTest.kt`, `RepositoriesArchitectureHardeningTest.kt`, `RoutesRepositorySyncTest.kt`)*:
     • Verify via reflection/contract assertions that `EquipmentRepository` and `SportTypesRepository` do not implement `CoroutineScope`, `RoutesRepository.kt` has zero `.getDatabase()` calls and is removed from `BASELINE_ALLOWED_EXTERNAL_GET_DATABASE_CALLERS` (`13 -> 12`), `RoutesRepository.runInTransaction` delegates to `RoutesDatabaseManager.runInTransaction` with rollback on exception, Strava sync timestamps match deterministic `yyyy-MM-dd HH:mm` (`Locale.ROOT`), and `KnownLocationsRepository` `suspend` `KnownLocationItem` APIs + compatibility bridges execute confined on `effectiveDbDispatcher`/`KnownLocationsDB-Thread` without test-dispatcher deadlock. Tag `@Tst("TST-ARC-011.2")`.
  3. *Monolith Decomposition & Collaborator Parity Verification (`TST-ARC-011.3`, `ArchitectureConformanceContractTest.kt`, `RepositoriesArchitectureHardeningTest.kt`, `BANALServiceRepository*Test.kt`, `WorkoutSensorMerge*Test.kt`)*:
     • Verify `BANALServiceRepository.kt` (`943 <= 950 LoC`, `0` semicolon-packed lines) and `WorkoutSensorMergeRepository.kt` (`789 <= 800 LoC`) stay strictly `< 1,000 LoC`; verify `LiveSparklineRegistry`, `LiveTrackRehydrationCoordinator`, `ActiveWheelPositionCache`, `BanalServiceBroadcastBridge`, and `WorkoutSensorMergeSummaryRecomputer` preserve registration/backfill, retroactive altitude drift, generation-guarded wheel-position caching, broadcast bridging, and post-merge summary/extrema/export invalidation behavior across all existing and new unit suites. Tag `@Tst("TST-ARC-011.3")`.
  4. *Production Hygiene, SQL Identifier Quoting & Detekt Baseline Ratchet Verification (`TST-ARC-011.4`, `RepositoriesArchitectureHardeningTest.kt`, `MultisportLapCoordinatorTest.kt`, `:app:detekt`, `check_static_analysis_baselines.py`)*:
     • Verify `EquipmentRepository.equipmentList` returns `List<EquipmentDbHelper.EquipmentData>` with zero unchecked cast warnings; verify `MultisportLapSamplesRepositoryHelper` propagates `CancellationException` and `Error` out of `queryLastFiniteAltitude` (returning `Double.NaN` only on `Exception`) and executes idempotently quoted SQLite table identifiers across `ALTER TABLE` / `UPDATE` transitions (including hyphenated/special table names and pre-quoted `getTableName` outputs in Robolectric SQLite); verify `:app:detekt` passes (`0` unbaselined issues) with strictly reduced `app/detekt-baseline.xml` (`5,050 -> 5,028`, `-22` pruned) and `check_static_analysis_baselines.py --require-pmd` exit `0`. Tag `@Tst("TST-ARC-011.4")`.

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-12-30 | Lane 3 Author (`ATT-11028`, `--as agent1`) | `ATT-11028` | Created `tst_process_stability_part3.md` (since `tst_process_stability_part2.md` reached `3,999 / 4,000` lines) and added `[Verified]` `TST-PRO-193` (`TST-PRO-193.1`–`.3`, symmetric with `REQ-PRO-193` `v1.0.172`, `@tst`-linked in `tools/test_jira_util.py` & `tools/test_auto_gate.py`) after `215/215` targeted Python tests PASS (`0` failed, `0` skipped), `verify_skills.py` `13/13` PASS, and `auto_gate.py --write-bundle`. |
| `1.0.1` | 2026-12-30 | Lane 3 Author (`ATT-10975`, `--as agent1`) | `ATT-10975` | Added `[Planned]` `TST-STB-066` (`.1`–`.4`, Gate 3 `ATT-11065` Rev 1 hardened, symmetric with `REQ-STB-066` `v1.0.173`, preserving `REQ-PRO-120.2` net-new header without `Last-Approved-Baseline`/`Working-Tip-State`). |
| `1.0.2` | 2026-12-30 | Lane 3 Author (`ATT-10975`, `--as agent1`) | `ATT-10975` | Promoted `TST-STB-066` (`.1`–`.4`, symmetric with `REQ-STB-066` `v1.0.174`, target `V5.0.1`) to `[Verified]` after `365/365` Tier-1 targeted/contract unit tests PASS across `73` suites (`DatabaseClusterAtomicityGeocoderAndCorruptionHardeningTest` `11/11` `@Tst("TST-STB-066.1"`–`.4")`), live `emulator-5554` smoke (`0` crashes), and `auto_gate.py --write-bundle`. |
| `1.0.3` | 2026-12-30 | Lane 1 Author (`ATT-10145`, `--as agent1`) | `ATT-10145` | Added `[Planned]` `TST-ARC-011` (`TST-ARC-011.1`–`.4`, symmetric with `REQ-ARC-011` in `req_process_stability_part3.md` `v1.0.175`) verifying `repositories/` upward `ui.*` decoupling, `KnownLocationsRepository` confinement & `RoutesRepository` `§2.5` closure, `EquipmentRepository`/`SportTypesRepository` `CoroutineScope` removal, `BANALServiceRepository`/`WorkoutSensorMergeRepository` `< 1,000 LoC` decomposition, and `MultisportLapSamplesRepositoryHelper` / Detekt baseline hygiene. |
| `1.0.4` | 2026-12-31 | Lane 1 Author (`ATT-10145`, `--as agent1`) | `ATT-10145` | Promoted `TST-ARC-011` (`TST-ARC-011.1`–`.4`, symmetric with `REQ-ARC-011` `v1.0.176`) to `[Verified]` after Stage 6 Bounce 1/5 heal (dynamic `CrankLengthPersistencePort` resolution & atomic `TpmsAlertEventBus` tests added in `RepositoriesArchitectureHardeningTest`, `13 -> 12` baseline spec parity), `:app:detekt` `0` unbaselined issues (`app/detekt-baseline.xml` `5,050 -> 5,028`, `-22` pruned), and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10145/`. |
