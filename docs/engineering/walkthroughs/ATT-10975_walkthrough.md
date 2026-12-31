# Stage 5 Walkthrough: ATT-10975 - Fix `database/` Cross-DB Cluster Atomicity, Blocking Geocoder Off `mDbExecutor` & Equipment/KnownLocations Corruption

**Ticket**: [ATT-10975](https://atrainingtracker.atlassian.net/browse/ATT-10975) | **Parent Epic**: [ATT-8119](https://atrainingtracker.atlassian.net/browse/ATT-8119) | **Gate 3**: [ATT-11065](https://atrainingtracker.atlassian.net/browse/ATT-11065) (`GATE_PASSED`) | **Target Release**: `V5.0.1`  
**Requirements & Tests**: `REQ-STB-066` (`.1.1`, `.1.2`, `.2`, `.3.1`, `.3.2`, `.4.1`, `.4.2`) $\leftrightarrow$ `TST-STB-066` (`.1`–`.4`) (`[Verified]`) | **Branch**: `feature/ATT-10975` | **Author**: Lane 3 Author (`--as agent1`) | **Date**: 2026-12-30

---

## 1. Summary of Implemented Changes (All Gate 3 Rev 1 Invariants Honored)
1. **`G-01` / `m-13` Synchronized Cluster Mutations & Referencing-First Cross-DB Compensation (`REQ-STB-066.1.1`, `.1.2`)**:
   - Extracted `ClusterCrossDbDeleteHelper.kt` (`105 / 1,500` LoC) and extended `ClusterPersistencePorts.kt` (`257` LoC), `ClusterWorkoutDataPort.kt` (`576` LoC), and `RoutesDatabaseManager.kt` (`1,355 / 1,500` LoC) with exact `(id -> oldClusterId)` snapshot and `deleteClusterRowInTransaction` / `deleteAllClustersInTransaction` port methods.
   - `WorkoutClusterRepository.kt` (`1,195 / 1,500` LoC), `WorkoutClusterRefreshMutationHelper.kt` (`219 / 1,500` LoC) & `DirectSqliteClusterStoragePort` serialize all `RouteClusters.db` mutations (`deleteCluster`, `deleteClusterSync`, `deleteAllClustersSync`, `refreshClusters` Phase 2, `healUntrimmedClusterNames`, `updateCluster`, `insertCluster`, `updateClusterSync`) under `WorkoutClusterEngine.clusterLock` inside non-nested SQLite transactions (resolving ports via `ClusterWorkoutDataPortRegistry` / `ClusterPersistencePorts`), unlinking `WorkoutSummaries.db` $\rightarrow$ `Routes.db` before deleting `RouteClusters.db` with exact compensation on Phase 2/3 abort; `refreshClusters` Phase 2 runs pre-tx TOCTOU orphan/count checks, persists `hitCount = 0` & `previewPaths = emptyList()` for route-linked zero-workout clusters, and drops concurrently deleted clusters; `persistHealedClusterNames` re-reads each live row under `clusterLock` and merges only `name` without clobbering concurrent updates/renames or self-invalidating `clusterStateVersion`.
   - `WorkoutClusterMutationHelper.kt` (`432 / 440` LoC), `WorkoutClusterEngine.kt` (`1,162` LoC), and `WorkoutClusterHistoryMigrator.kt` (`298 / 350` LoC) replace nested 3-DB transactions in `mergeClusters` & `splitCluster` with non-nested Referencing-First phases and exact snapshot rollback preserving pre-existing target cluster members.
2. **`M-1` Non-Blocking Workout-Start & Non-Wedging Bounded Geocoder (`REQ-STB-066.2`)**:
   - `KnownLocationsDatabaseManager.java` (`1,129 / 1,500` LoC): `recordWorkoutStart` & `learnLocation` persist a local coordinate placeholder immediately in a short SQLite tx (zero blocking RPCs on `TrackerService.mDbExecutor`) and schedule async name resolution on managed single-thread daemon `"KnownLocationsBg"` (`isActiveForBackgroundWork()` allowing cold-start lazy `mDatabase == null` while aborting on explicit `closeDatabase()`/`resetForTesting()` + unlocked/placeholder TOCTOU guard).
   - `LocationNameResolver.kt` (`320 / 1,500` LoC): enforces non-wedging `5,000 ms` timeout via API 33+ `Geocoder.GeocodeListener` + `withTimeoutOrNull` and API < 33 detached 2-thread daemon lookup `Future.get(5_000L, MILLISECONDS)` + `cancel(true)` while retaining `@WorkerThread` on `resolveLocationNameBlocking`.
3. **`G-02` Equipment Rollback & KnownLocations Placeholder Guard (`REQ-STB-066.3.1`, `.3.2`)**:
   - `EquipmentDbHelper.java` (`1,427 / 1,500` LoC): removed `catch (Throwable)` around `existingPositions` in `updateEquipment` & `setEquipmentLinks` so read errors propagate and roll back the SQLite tx without wiping `FRONT`/`REAR` wheel positions.
   - `KnownLocationsDatabaseManager.java`: hardened `upsertLocationByGeofence` so incoming coordinate placeholders never overwrite existing real/geocoded names regardless of `existing.isLocked`.
4. **`G-05` / `m-10` Managed Daemon Executors & Retryable Healing (`REQ-STB-066.4.1`, `.4.2`)**:
   - Replaced raw `Thread` allocations in `KnownLocationsDatabaseManager.healLegacyLocationsAsync` (`"KnownLocationsBg"`) and `DatabaseBackfillManager.kt` (`936 / 1,500` LoC, `"EquipmentReconcileBackfill"`), replacing one-shot `sHealingDispatched` with in-flight + clean-completion tracking reset on unlocked `LEGACY_RAW`/`AUTO_LEARNED` inserts/upserts and `resetForTesting(...)` / `resetHealingDispatchedForTesting()`.
5. **SWE.3 Living Design & Monolith Guardrails**: Synced `persistence_managers.md` & `tracker_service.md`. Zero `DB_VERSION` bumps, `0` UI/`strings*.xml` edits, `0` compiler warnings in touched files; `TrackerService.java` (`3,342 / 3,342`), `WorkoutSummariesDatabaseManager.java` (`2,133 / 2,145`), and `WorkoutRepository` untouched.

---

## 2. Verification Evidence & Test Results
- **Tier-1 Targeted Unit/Robolectric/Contract Verification (`--verify-warm`, `:app:testDebugUnitTest --rerun`)**: **`365/365 PASS`** (`73` suites initial Stage 5) + Bounce 1/5 targeted re-verification (`10` suites incl. `14/14` `DatabaseClusterAtomicityGeocoderAndCorruptionHardeningTest`, `0` failed, `0` warnings); `auto_gate.py` dependent suite fan-out **`580/580` Android unit tests (`80` suites) + `19/19` Python tests PASS**, `:app:detekt` **`0` findings** across `13` modified `.kt` files.
- **Automated Quality Gate & Evidence Bundle (`tools/auto_gate.py --ticket ATT-10975 --tier tier-a --base-ref sprint/2026-12-30_03_Nacht --write-bundle --advance-jira`)**: [`docs/engineering/test_evidence/tickets/ATT-10975/manifest.json`](../test_evidence/tickets/ATT-10975/manifest.json).

| Test Suite Scope | Result | Verified Requirements / Invariants |
| :--- | :---: | :--- |
| `DatabaseClusterAtomicityGeocoderAndCorruptionHardeningTest` | `14/14 PASS` | `@Tst("TST-STB-066.1"`–`.4")`: 3-DB real-SQLite unlink/merge/split compensation, route-linked zero-workout reset & ghost drop, `persistHealedClusterNames` TOCTOU merge, non-blocking `mDbExecutor` geocoding + `5,000 ms` timeout, `EquipmentDbHelper` rollback, placeholder guard & cold-start/retryable daemon healing |
| `DatabaseResourceLockAndAtomicityTest` & `DatabaseBackfillManagerTest` | `20/20 PASS` | Lock-free geocoder atomicity (`TST-STB-048.2`) & daemon equipment reconciliation |
| `WorkoutCluster*Test` & `repositories/*Cluster*` (`32` suites) | `180/180 PASS` | Cluster delete/merge/split/refresh/migration/reconciler & route sync parity |
| `Equipment*Test` (`12` suites) & `KnownLocations*Test` (`4` suites) | `84/84 PASS` | Wheel-position calibration/retirement/migration & known-location geofence/home parity |
| `TrackerServiceWorkoutStartTest` & adjacent `database/` suites (`18` suites) | `38/38 PASS` | Live workout start unblocked, schema parity & deletion cascades |
| `ArchitectureConformance`, `DetailedDesignParity`, `InterfaceSignatureDrift`, `StaticTestHygiene` Contract Tests | `32/32 PASS` | LoC caps, SWE.3 parity, ABI stability & `@Tst` hygiene (`StaticTestHygieneContractTest`) |

---

## 3. On-Device / Emulator Smoke Verification (`emulator-5554`)
- `device_testing/agent_emulator.py check-install-required` returned `INSTALL_REQUIRED=true` (`11` Android runtime files in `database/` & `location/`).
- Executed locked emulator verification (`agent_emulator.py exec --ensure` $\rightarrow$ `parallel_sprint_lock.py --verify-warm --ref feature/ATT-10975 -- ./gradlew :app:installPlayDebug`): installed `app-play-debug.apk` on `Pixel_8_Android_15`, cold-launched `com.atrainingtracker.debug/...MainActivityWithNavigation` (`Status: ok`, `LaunchState: COLD`, `TotalTime: 8591 ms`, `FATAL_CRASH_LINES=0`), and visually inspected `img/ATT-10975_emulator_smoke.png` (`720×1600`, `109 KB <= 250 KB`) via `read_file` (`Rule 8.5`): Start cockpit, sensor bar, sport selectors, and Select Route card render cleanly (`Localization Parity: N/A - 0 UI string changes`).

![ATT-10975 Emulator Smoke](img/ATT-10975_emulator_smoke.png)
