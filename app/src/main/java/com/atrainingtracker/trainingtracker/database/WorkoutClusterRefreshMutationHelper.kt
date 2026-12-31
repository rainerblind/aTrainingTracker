/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see https://www.gnu.org/licenses/gpl-3.0
 */

package com.atrainingtracker.trainingtracker.database

import android.content.Context
import android.util.Log
import com.atrainingtracker.database.inTransaction
import com.atrainingtracker.trainingtracker.util.runCatchingCancellable
import java.util.concurrent.atomic.AtomicLong

/**
 * Synchronized SQLite refresh, name-healing, and cross-DB delete helpers for cluster storage
 * (`REQ-STB-066.1.1`).
 */
internal object WorkoutClusterRefreshMutationHelper {

    private const val TAG = "WorkoutClusterRepo"

    fun deleteClusterSync(
        context: Context,
        clusterDb: WorkoutClusterDatabaseManager,
        id: Long,
    ) {
        ClusterCrossDbDeleteHelper.deleteClusterReferencingFirst(
            context = context,
            clusterDb = clusterDb,
            id = id,
            workoutPort = ClusterWorkoutDataPortRegistry.resolve(context),
            routesPort = ClusterPersistencePorts.resolveRoutesPort(context),
        )
        WorkoutClusterEngine.invalidatePreviewStationCacheIfInitialized(id)
    }

    fun deleteAllClustersSync(
        context: Context,
        clusterDb: WorkoutClusterDatabaseManager,
    ) {
        ClusterCrossDbDeleteHelper.deleteAllClustersReferencingFirst(
            context = context,
            clusterDb = clusterDb,
            workoutPort = ClusterWorkoutDataPortRegistry.resolve(context),
            routesPort = ClusterPersistencePorts.resolveRoutesPort(context),
        )
        WorkoutClusterEngine.invalidatePreviewStationCacheIfInitialized(null)
    }

    /**
     * Persists healed untrimmed cluster names atomically under `clusterLock` without bumping
     * `clusterStateVersion` so `loadAllClustersLightweight()` does not self-invalidate
     * (`REQ-STB-066.1.1`). Re-reads each live row inside `clusterLock` and merges only `name`
     * when still untrimmed/blank so concurrent updates or renames are never clobbered.
     *
     * @return set of cluster IDs persisted, or `null` if [shouldAbortWrite] triggered abort.
     */
    fun persistHealedClusterNames(
        context: Context,
        clusterDb: WorkoutClusterDatabaseManager,
        pendingPersist: List<WorkoutCluster>,
        shouldAbortWrite: () -> Boolean,
        debug: Boolean,
    ): Set<Long>? {
        if (pendingPersist.isEmpty()) return emptySet()
        return synchronized(WorkoutClusterEngine.getInstance(context).clusterLock) {
            if (shouldAbortWrite()) return@synchronized null
            val persistedIds = mutableSetOf<Long>()
            runCatchingCancellable {
                val liveById = clusterDb.getAllClusters().associateBy { it.id }
                clusterDb.getDatabase().inTransaction {
                    for (updated in pendingPersist) {
                        val live = liveById[updated.id]
                        if (live != null && (live.name.trim() != live.name || live.name.isBlank())) {
                            clusterDb.updateCluster(live.copy(name = updated.name))
                            persistedIds.add(live.id)
                        }
                    }
                }
            }.onFailure { t ->
                if (debug) {
                    val msg = "Failed to heal cluster names: ${t.message}"
                    runCatching { Log.w(TAG, msg) }
                }
            }
            persistedIds
        }
    }

    /**
     * Executes Phase 2 refresh orphan checks and live-row updates atomically under `clusterLock`
     * (`REQ-STB-066.1.1`). All `WorkoutSummaries.db` / `Routes.db` reads run strictly before
     * opening the `RouteClusters.db` transaction; concurrently deleted clusters (`liveRow == null`)
     * are dropped rather than resurrected into `_allClusters`.
     */
    @Suppress("LongParameterList")
    fun applyPhase2RefreshMutations(
        context: Context,
        clusterDb: WorkoutClusterDatabaseManager,
        summariesManager: WorkoutSummariesDatabaseManager,
        routesDb: RoutesDatabaseManager,
        clusterStateVersion: AtomicLong,
        orphanCandidates: List<WorkoutCluster>,
        pendingUpdates: List<WorkoutCluster>,
        enriched: List<WorkoutCluster>,
        debug: Boolean,
    ): List<WorkoutCluster> {
        if (orphanCandidates.isEmpty() && pendingUpdates.isEmpty()) return enriched
        return synchronized(WorkoutClusterEngine.getInstance(context).clusterLock) {
            val liveById = clusterDb.getAllClusters().associateBy { it.id }
            val (verifiedOrphanIds, survivingOrphans) = verifyOrphansBeforeClusterTx(
                liveById,
                summariesManager,
                routesDb,
                orphanCandidates,
            )
            val liveUpdates = resolveLiveClusterUpdates(liveById, summariesManager, pendingUpdates)
            commitPhase2Batch(clusterDb, clusterStateVersion, verifiedOrphanIds, liveUpdates, debug)
            val updatedById = liveUpdates.associateBy { it.id }
            val finalEnriched = enriched.mapNotNull { candidate ->
                updatedById[candidate.id] ?: liveById[candidate.id]
            }
            finalEnriched + survivingOrphans
        }
    }

    private fun verifyOrphansBeforeClusterTx(
        liveById: Map<Long, WorkoutCluster>,
        summariesManager: WorkoutSummariesDatabaseManager,
        routesDb: RoutesDatabaseManager,
        orphanCandidates: List<WorkoutCluster>,
    ): Pair<Set<Long>, List<WorkoutCluster>> {
        val verifiedOrphanIds = mutableSetOf<Long>()
        val survivingOrphans = mutableListOf<WorkoutCluster>()
        for (candidate in orphanCandidates) {
            val liveRow = liveById[candidate.id] ?: continue
            val isUnreferenced = summariesManager.getWorkoutCountForCluster(candidate.id) == 0 &&
                routesDb.getRouteIdsForCluster(candidate.id).isEmpty()
            val hasPolyline = !liveRow.routePolyline.isNullOrEmpty()
            if (isUnreferenced && !hasPolyline) {
                verifiedOrphanIds.add(candidate.id)
            } else {
                survivingOrphans.add(liveRow)
            }
        }
        return verifiedOrphanIds to survivingOrphans
    }

    private fun resolveLiveClusterUpdates(
        liveById: Map<Long, WorkoutCluster>,
        summariesManager: WorkoutSummariesDatabaseManager,
        pendingUpdates: List<WorkoutCluster>,
    ): List<WorkoutCluster> = pendingUpdates.mapNotNull { candidate ->
        val liveRow = liveById[candidate.id] ?: return@mapNotNull null
        val isVerifiedZeroReset = candidate.hitCount == 0 &&
            summariesManager.getWorkoutCountForCluster(candidate.id) == 0
        val resolvedHitCount = if (isVerifiedZeroReset) {
            0
        } else {
            maxOf(liveRow.hitCount, candidate.hitCount)
        }
        val resolvedPreviews = when {
            isVerifiedZeroReset -> emptyList()
            liveRow.previewPaths.isEmpty() -> candidate.previewPaths
            else -> liveRow.previewPaths
        }
        liveRow.copy(
            hitCount = resolvedHitCount,
            bSportType = candidate.bSportType,
            previewPaths = resolvedPreviews,
            routePolyline = liveRow.routePolyline ?: candidate.routePolyline,
        ).takeIf { it != liveRow }
    }

    private fun commitPhase2Batch(
        clusterDb: WorkoutClusterDatabaseManager,
        clusterStateVersion: AtomicLong,
        verifiedOrphanIds: Set<Long>,
        liveUpdates: List<WorkoutCluster>,
        debug: Boolean,
    ) {
        if (verifiedOrphanIds.isEmpty() && liveUpdates.isEmpty()) return
        clusterStateVersion.incrementAndGet()
        try {
            clusterDb.getDatabase().inTransaction {
                for (orphanId in verifiedOrphanIds) {
                    if (debug) {
                        Log.i(TAG, "Purging verified orphan cluster id=$orphanId")
                    }
                    clusterDb.deleteCluster(orphanId)
                }
                for (update in liveUpdates) {
                    clusterDb.updateCluster(update)
                }
            }
            for (orphanId in verifiedOrphanIds) {
                WorkoutClusterEngine.invalidatePreviewStationCacheIfInitialized(orphanId)
            }
            for (update in liveUpdates) {
                WorkoutClusterEngine.invalidatePreviewStationCacheIfInitialized(update.id)
            }
        } finally {
            clusterStateVersion.incrementAndGet()
        }
    }
}
