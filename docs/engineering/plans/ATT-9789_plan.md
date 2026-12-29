# Stage 3 Implementation Plan: ATT-9789 - Authoritative Workout Cluster Centroid & `preview_paths` Reconciliation

**Ticket**: [ATT-9789](https://rainerblind.atlassian.net/browse/ATT-9789) | **Parent Epic**: [ATT-176](https://rainerblind.atlassian.net/browse/ATT-176)  
**Target Release**: `V5.0.0` | **Risk Tier**: `tier-a` (`3 SP`) | **Branch**: `feature/ATT-9789` | **Date**: 2026-11-27  
**Traceability**: `REQ-SET-139` (`req_settings_profiles.md` `v1.0.72`) $\leftrightarrow$ `TST-SET-139` (`tst_settings_profiles.md` `v1.0.72`)  
**SWE.3 Living Detailed Design**: Updates `docs/architecture/detailed_design/workout_repository.md` (`assignClusterToWorkout` & `createNewClusterFromWorkout` cluster repo refresh; `persistence_managers.md` unaffected — zero schema/manager changes).

---

## 1. Architecture & Machine-Checkable Target LoC Budgets (`auto_gate.py:214` `cols[2]`)

| File | Role & Current LoC | Target Budget |
| :--- | :--- | :---: |
| `database/WorkoutClusterReconciler.kt` | New pure-DB single-pass member reconciler (`0` `.ui.*` imports, current `0`) | `<= 250` |
| `database/WorkoutClusterEngine.kt` | Unified reassignment/delete/finish/split/heal engine (current `1,635`; if `<= 1,500`, remove from `ArchitectureConformanceContractTest.MAX_MONOLITH_FILE_LOC_BASELINE` to avoid `:513` stale-baseline fail) | `<= 1,635` |
| `database/WorkoutClusterRepository.kt` | `SP_KEY_LAST_CENTROID_PREVIEW_REPAIR`, `centroidRepairMutex`, `triggerDriftedClusterHealIfPending()`, Step `0.15` (current `1,043`) | `<= 1,120` |
| `ui/aftermath/WorkoutRepository.kt` | Refresh `WorkoutClusterRepository` in `assignClusterToWorkout()` & both `createNewClusterFromWorkout()` overloads (current `5,113`, ceiling `5,117`) | `<= 5,117` |
| `activities/MainActivityWithNavigation.kt` | Non-blocking startup call `WorkoutClusterRepository.getInstance(applicationContext).triggerDriftedClusterHealIfPending()` (current `1,220`) | `<= 1,225` |

### Core Design (`WorkoutClusterReconciler.kt` + `WorkoutClusterEngine.kt` + `WorkoutClusterRepository.kt`)
1. **`WorkoutClusterReconciler.recomputeClusterFromMembers(context, workoutRepo, cluster, preserveLifetimeHitCount, removedCount)`**:
   - Streams `workoutRepo.forEachRemainingWorkoutForClusterDesc(cluster.id)` (`TIME_START DESC`) accumulating independent counters: `memberCount`, `spatialCount` (`start/end/apex` means), independent `minAltCount` (`minAltLat/Lng` mean, `null` if `0`), independent `maxAltCount` (`maxAltLat/Lng` mean, `null` if `0`), `distancesDesc` (positive finite distances -> chronological replay via `WorkoutClusterSimilarityMath.computeUpdatedRefDistance`; preserves `cluster.refDistance` when `distancesDesc` is empty), bounds (`minLat..maxLng` envelope), `previewPaths` (first 5 distinct non-empty polylines), and `sportCounts` filtered strictly to `candidate.sportId > 0L` (fallback `getMostFrequentSportIdForCluster().takeIf { it > 0L } ?: cluster.probableSportId`).
   - **Zero-row branches (`memberCount == 0`)**: query `realCount = workoutRepo.getWorkoutCountForCluster(cluster.id)`:
     * `realCount == 0`: return `cluster.copy(hitCount = 0, previewPaths = emptyList())` (never auto-delete per `REQ-SET-037`/`REQ-SET-062`).
     * `realCount > 0` (mocked cursor with stubbed count): preserve centroid/bounds/alt/sport/`previewPaths`, set `hitCount = if (preserveLifetimeHitCount) maxOf(cluster.hitCount, realCount) else realCount`.
     * `realCount < 0` (legacy unstubbed mock): `newHit = (cluster.hitCount - removedCount).coerceAtLeast(0)`, clear `previewPaths` iff `newHit == 0`.
   - **Surviving-row `hitCount` (`memberCount > 0`)**: `if (preserveLifetimeHitCount) maxOf(cluster.hitCount, memberCount) else maxOf(memberCount, cluster.hitCount - removedCount)` — preserves `ATT-296` retention-pruned lifetime counts (`63 -> 62` on delete/move-out, `63` on repair) while giving exact `memberCount` on normal clusters (`2 -> 1`, `1 -> 1` high-conf desync fix).
2. **`WorkoutClusterEngine.kt` Unification (all under `synchronized(clusterLock)`)**:
   - Bounded `recentTargetAssignments = LinkedHashMap<Long, Long>(32, 0.75f, true)` (evicting `> 32`, cleared in `resetForTesting()`).
   - **`assignClusterToWorkoutInternal(..., explicitPreviousClusterId, skipTargetRecompute)`**: Updates `WorkoutSummaries` first; reconciles `previousClusterId` (`> 0L && != clusterId`) via `recomputeAndPersistCluster(removedCount = 1)`; reconciles target `clusterId`:
     * If `skipTargetRecompute` (`migrateHistory` only): preserves current $O(1)$ `hitCount` + prepended preview cap-5.
     * Else: computes `targetHitCount = maxOf(M, H + 1)`. When `M > H` (`M > 0`), runs authoritative recomputation; when `M in 1..H` (`ATT-296` / `TST-SET-026`), applies `withAddedWorkout` (when spatial extrema present) + prepends distinct polyline capped at 5; when `M == 0`, preserves centroid + prepends polyline capped at 5. Records `recentTargetAssignments[workoutId] = clusterId`.
   - **`moveWorkoutToCluster()`**: Delegates directly to `assignClusterToWorkoutInternal(..., explicitPreviousClusterId = effectiveSourceId, skipTargetRecompute = false)` (removes null-extrema abort, `hitCount <= 1` skip, and `withRemovedWorkout`).
   - **`unassignClusterFromWorkout()`**, **`onWorkoutDeleted()`**, **`splitCluster()`**: Delegate to `recomputeAndPersistCluster(removedCount = 1` or `allSplitWorkoutIds.size)`.
   - **`onWorkoutFinished(context, w)`**: If `recentTargetAssignments.remove(w.id) == w.clusterId`, returns immediately (zero double-counting on low-confidence finish). Otherwise (high-confidence `PostWorkoutFinalizer`): scans surviving members — if `M > H`, runs authoritative recomputation (`hitCount = M`, exact centroid & `previewPaths`); if `M in 1..H` (`ATT-296`), applies `withAddedWorkout` + `hitCount = H + 1` (`63 -> 64`) + prepends distinct polyline capped at 5; if `M == 0` (mocked tests), applies `withAddedWorkout`.
   - **`healAllClusterCentroidsAndPreviews(context): Int`**: Under `clusterLock`, Phase 1 scans all clusters against `WorkoutSummaries.db` (`preserveLifetimeHitCount = true`) into `modifiedClusters`; Phase 2 opens `clusterRepo.runInTransaction` strictly for writing `modifiedClusters` (zero cross-DB nested transaction!).
3. **`WorkoutClusterRepository.kt` + `MainActivityWithNavigation.kt` Self-Healing**:
   - `const val SP_KEY_LAST_CENTROID_PREVIEW_REPAIR = "last_cluster_centroid_preview_repair_v1"`, `private val centroidRepairMutex = Mutex()`.
   - `fun triggerDriftedClusterHealIfPending(): Job = repositoryScope.launch(ioDispatcher) { runCatching { healDriftedClustersIfPending() } }` (mirrors `WorkoutRepository.triggerHistoricalPowerPeakBackfillIfPending()`, survives Activity destruction).
   - `suspend fun healDriftedClustersIfPending(): Int = withContext(ioDispatcher)`: fast-returns `0` if pref `>= 1`; under `centroidRepairMutex.withLock`, re-checks pref `>= 1`, returns `0` without setting pref if `clusterDb.getAllClusters().isEmpty()`, runs `engine.healAllClusterCentroidsAndPreviews(context)`, sets pref `1` strictly on clean completion, and when `healed > 0` updates `_allClusters` (when non-empty) + increments `clusterStateVersion` under `statePublishLock`.
   - Invoked from `MainActivityWithNavigation.onCreate()` AND as Step `0.15` in `refreshClusters()` (awaiting `centroidRepairMutex` so concurrent `refreshClusters()` never publishes unhealed rows).

---

## 2. Atomic Implementation & Verification Steps (Post-Gate 3 PASS Only)
1. **Rule 4.1 Gate Check**: Run `python3 tools/jira_util.py check-gate ATT-9826` and confirm `GATE_PASSED` (exit `0`).
2. **Create `WorkoutClusterReconciler.kt`**: Implement authoritative member & target reconciliation with independent `minAltCount`/`maxAltCount`, empty-distance guard, `sportId > 0L` filter, `ATT-296` hit-count formula, and zero `.ui.*` imports (`<= 250` LoC).
3. **Update `WorkoutClusterEngine.kt`**: Wire unified `assignClusterToWorkout`, `moveWorkoutToCluster`, `unassignClusterFromWorkout`, `onWorkoutDeleted`, `onWorkoutFinished` (`recentTargetAssignments`), `splitCluster`, and two-phase `healAllClusterCentroidsAndPreviews`. Verify `wc -l <= 1,635` (if `<= 1,500`, remove from `ArchitectureConformanceContractTest.MAX_MONOLITH_FILE_LOC_BASELINE`).
4. **Update `WorkoutClusterRepository.kt`, `WorkoutRepository.kt` (`+3` LoC -> `5,116 / 5,117`), `MainActivityWithNavigation.kt` (`+1` LoC), and `docs/architecture/detailed_design/workout_repository.md`**: Wire `centroidRepairMutex`, `triggerDriftedClusterHealIfPending()`, Step `0.15`, and `WorkoutRepository` cluster refresh parity.
5. **Author & Align Unit Tests**: Add `WorkoutClusterCentroidReconciliationTest.kt` (`TST-SET-139.1`–`.3`); seed `SP_KEY_LAST_CENTROID_PREVIEW_REPAIR = 1` in `WorkoutClusterPreviewPersistenceTest.kt` & `WorkoutClusterDeleteTest.kt`; mock/reset `WorkoutClusterRepository` in `MainActivityLifecycleTest.kt`; update legacy MockK fixtures in `EditWorkoutClusterTest.kt` & `WorkoutClusterApexTest.kt` (preserving `testWithRemovedWorkout_*`).
6. **Verification (`parallel_sprint_lock.py --verify-warm`)**: Run `:app:detekt`, Tier-1 `:app:testDebugUnitTest --rerun` across all 27 suites in `ATT-9789_test_spec.md` §3, `agent_emulator.py check-install-required` (`emulator-5554` smoke if required), `tools/auto_gate.py --ticket ATT-9789 --tier tier-a --base-ref sprint/2026-11-27_03_Nacht --write-bundle`, promote `REQ-SET-139`/`TST-SET-139` to `[Verified]`, run `verify_requirement_governance.py --sync-indexes`, author `ATT-9789_walkthrough.md`, and advance to `Final Review (Agent)` (leaving `feature/ATT-9789` unmerged for Stage 6 Cold Review).

---

## 3. Risks & Mitigations
- **Upgrade Path (`coding_standards.md` §5.6)**: Existing drifted DBs heal once off-Main with preserved `ATT-296` lifetime `hitCount`s and zero UI disruption; `v1` pref writes strictly after clean commit.
- **Deadlock / Contention Prevention**: `centroidRepairMutex` wraps `healAllClusterCentroidsAndPreviews()` (outside `statePublishLock`); inside `clusterLock`, summaries are read before `clusterRepo.runInTransaction` opens — zero cross-DB nested write transactions.
- **Test Isolation (`coding_standards.md` §5.5)**: `MainActivityLifecycleTest` mocks/resets `WorkoutClusterRepository`; `WorkoutClusterPreviewPersistenceTest` & `WorkoutClusterDeleteTest` seed `SP_KEY_LAST_CENTROID_PREVIEW_REPAIR = 1` to isolate `TST-PERF-010`/`TST-SET-024`.
