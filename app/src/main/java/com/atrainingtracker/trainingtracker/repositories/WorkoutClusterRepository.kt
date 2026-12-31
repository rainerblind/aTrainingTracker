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

package com.atrainingtracker.trainingtracker.repositories

import android.content.Context
import android.database.Cursor
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.database.inTransaction
import com.atrainingtracker.trainingtracker.database.ClusterMigrationListener
import com.atrainingtracker.trainingtracker.database.ClusterPersistencePorts
import com.atrainingtracker.trainingtracker.database.ClusterStoragePort
import com.atrainingtracker.trainingtracker.database.ClusterWorkoutSnapshot
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.RoutesDatabaseManager
import com.atrainingtracker.trainingtracker.database.SummariesManagerClusterWorkoutDataPort
import com.atrainingtracker.trainingtracker.database.WorkoutBatchKeys
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.database.WorkoutClusterDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.database.WorkoutClusterRefreshMutationHelper
import com.atrainingtracker.trainingtracker.database.WorkoutClusterReconciler
import com.atrainingtracker.trainingtracker.database.WorkoutClusterStats
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.exporter.db.StravaUploadDbHelper
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDataMapper
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.toClusterWorkoutSnapshot
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.map.TrackType
import com.atrainingtracker.trainingtracker.ui.util.MigrationStatus
import com.atrainingtracker.trainingtracker.ui.util.ProgressPhase
import com.atrainingtracker.trainingtracker.util.StreamSummaryCalculator
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import com.atrainingtracker.trainingtracker.util.runCatchingCancellable
import com.google.maps.android.PolyUtil
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

/**
 * Domain events emitted after any persistent RouteCluster mutation completes (REQ-PER-040.1).
 */
sealed class ClusterMutationEvent {
    data class Renamed(val clusterId: Long, val newName: String) : ClusterMutationEvent()
    data class Deleted(val clusterId: Long) : ClusterMutationEvent()
    data class Merged(val sourceId: Long, val targetId: Long, val targetName: String) : ClusterMutationEvent()
    data class Split(
        val primaryClusterId: Long,
        val createdClusterIds: List<Long>,
        val affectedWorkoutIds: List<Long>
    ) : ClusterMutationEvent()
}

class WorkoutClusterRepository internal constructor(
    private val context: Context,
    private val repositoryScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val ownsRepositoryScope: Boolean = false
) : ClusterStoragePort {

    @androidx.annotation.VisibleForTesting
    internal fun getRepositoryScopeForTesting(): CoroutineScope = repositoryScope

    private val clusterDb get() = WorkoutClusterDatabaseManager.getInstance(context)
    private val summariesManager get() = WorkoutSummariesDatabaseManager.getInstance(context)
    private val DEBUG = com.atrainingtracker.trainingtracker.TrainingApplication.getDebug(true)
    private val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
    private val isRecalculatingLock = AtomicBoolean(false)
    private val lightweightLoadMutex = Mutex()
    private val centroidRepairMutex = Mutex()
    // Declared above init {} so synchronous Dispatchers.Unconfined init never observes uninitialized state (REQ-PER-057.1/.2)
    private val hasCompletedFullRefresh = AtomicBoolean(false)
    private val clusterStateVersion = AtomicLong(0L)
    private val statePublishLock = Any()
    
    private val batchMetadataLoader by lazy {
        com.atrainingtracker.trainingtracker.repositories.BatchMetadataLoader(
            context = context,
            summariesManagerProvider = { summariesManager },
            clusterDbProvider = { clusterDb }
        )
    }

    private val mapper by lazy {
        WorkoutDataMapper(
            context,
            summariesManager,
            SportTypeDatabaseManager.getInstance(context),
            EquipmentDbHelper.getInstance(context),
            StravaUploadDbHelper.getInstance(context),
            batchMetadataLoader = batchMetadataLoader
        )
    }

    private val _allClusters = MutableStateFlow<List<WorkoutCluster>>(emptyList())
    val allClusters: StateFlow<List<WorkoutCluster>> = _allClusters.asStateFlow()

    private val _migrationStatus = MutableStateFlow<MigrationStatus?>(null)
    val migrationStatus: StateFlow<MigrationStatus?> = _migrationStatus.asStateFlow()

    private val _clusterStats = MutableStateFlow<Map<Long, WorkoutClusterStats>>(emptyMap())
    val clusterStats: StateFlow<Map<Long, WorkoutClusterStats>> = _clusterStats.asStateFlow()

    private val _clusterMutationEvents = MutableSharedFlow<ClusterMutationEvent>(extraBufferCapacity = 16)
    val clusterMutationEvents: SharedFlow<ClusterMutationEvent> = _clusterMutationEvents.asSharedFlow()

    @Suppress("TooGenericExceptionCaught")
    private suspend fun notifyWorkoutRepository(action: suspend (WorkoutRepository) -> Unit) {
        try {
            action(WorkoutRepository.getInstance(context))
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            if (DEBUG) {
                runCatching {
                    android.util.Log.w("WorkoutClusterRepo", "Failed to notify WorkoutRepository: ${e.message}")
                }
            }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun notifyRoutesRepository(action: suspend (RoutesRepository) -> Unit) {
        try {
            action(RoutesRepository.getInstance(context))
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            if (DEBUG) {
                runCatching {
                    android.util.Log.w("WorkoutClusterRepo", "Failed to notify RoutesRepository: ${e.message}")
                }
            }
        }
    }

    init {
        // Fast, non-blocking asynchronous hydration directly from RouteClusters table (ATT-5074 / REQ-UI-322.5).
        // Populates _allClusters without blocking on heavy WorkoutSummaries aggregation or member hydration.
        repositoryScope.launch(ioDispatcher) {
            @Suppress("TooGenericExceptionCaught")
            try {
                if (_allClusters.value.isEmpty() && !hasCompletedFullRefresh.get()) {
                    loadAllClustersLightweight()
                }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                if (DEBUG) {
                    runCatching {
                        android.util.Log.w("WorkoutClusterRepo", "Failed initial lightweight load: ${e.message}")
                    }
                }
            }
        }
    }

    /**
     * Fast, lightweight loading pathway from the SQLite RouteClusters table (REQ-UI-322.5, ATT-5074, ATT-5196, REQ-PER-057.2).
     * Populates [_allClusters] directly and hydrates companion [_clusterStats] if empty (REQ-UI-322.10, ATT-5196)
     * so initial map displays show complete metrics without waiting for cluster list screen visits.
     * Uses [clusterStateVersion] and [statePublishLock] so concurrent [refreshClusters], deletion, or rename
     * mutations are never clobbered in memory or SQLite, with a single bounded retry when [_allClusters] is still empty.
     */
    suspend fun loadAllClustersLightweight(): List<WorkoutCluster> = withContext(ioDispatcher) {
        lightweightLoadMutex.withLock {
            for (attempt in 0..1) {
                val startVersion = clusterStateVersion.get()
                val cached = clusterDb.getAllClusters()
                if (cached.isEmpty()) return@withLock emptyList()

                if (clusterStateVersion.get() != startVersion) {
                    if (attempt == 0 && _allClusters.value.isEmpty() && !hasCompletedFullRefresh.get()) {
                        continue
                    }
                    return@withLock _allClusters.value
                }

                val normalized = healUntrimmedClusterNames(cached) {
                    clusterStateVersion.get() != startVersion
                }

                if (clusterStateVersion.get() != startVersion) {
                    if (attempt == 0 && _allClusters.value.isEmpty() && !hasCompletedFullRefresh.get()) {
                        continue
                    }
                    return@withLock _allClusters.value
                }

                val stats = if (_clusterStats.value.isEmpty()) {
                    @Suppress("TooGenericExceptionCaught")
                    try {
                        summariesManager.getWorkoutClusterStatsForAllClusters().also { loadedStats ->
                            synchronized(statePublishLock) {
                                if (clusterStateVersion.get() == startVersion && _clusterStats.value.isEmpty()) {
                                    _clusterStats.value = loadedStats
                                }
                            }
                        }
                    } catch (e: Exception) {
                        e.rethrowIfCancellation()
                        if (DEBUG) {
                            runCatching {
                                android.util.Log.w("WorkoutClusterRepo", "Failed to hydrate stats: ${e.message}")
                            }
                        }
                        emptyMap()
                    }
                } else {
                    _clusterStats.value
                }

                // Self-heal clusters with desynchronized hitCount (REQ-UI-493.1, ATT-5846)
                val healed = ArrayList<WorkoutCluster>(normalized.size)
                var staleDuringHeal = false
                for (cluster in normalized) {
                    val statCount = stats[cluster.id]?.workoutCount ?: 0
                    if (cluster.hitCount == 0 && statCount > 0) {
                        val updated = healZeroHitCountIfStillCurrent(cluster, statCount, startVersion)
                        if (updated == null) {
                            staleDuringHeal = true
                            break
                        }
                        healed.add(updated)
                    } else {
                        healed.add(cluster)
                    }
                }

                if (staleDuringHeal) {
                    if (attempt == 0 && _allClusters.value.isEmpty() && !hasCompletedFullRefresh.get()) {
                        continue
                    }
                    return@withLock _allClusters.value
                }

                val sorted = healed.sortedByDescending { it.hitCount }
                val published = synchronized(statePublishLock) {
                    if (clusterStateVersion.get() == startVersion) {
                        _allClusters.value = sorted
                        true
                    } else {
                        false
                    }
                }
                if (published) {
                    return@withLock sorted
                }
                if (attempt == 0 && _allClusters.value.isEmpty() && !hasCompletedFullRefresh.get()) {
                    continue
                }
                return@withLock _allClusters.value
            }
            _allClusters.value
        }
    }

    companion object {
        private const val SP_KEY_LAST_BOUNDS_REPAIR = "last_cluster_bounds_repair_v5"
        const val SP_KEY_LAST_APEX_REPAIR = "last_apex_repair_v2"
        const val SP_KEY_LAST_CENTROID_PREVIEW_REPAIR = "last_cluster_centroid_preview_repair_v1"
        private const val CENTROID_PREVIEW_REPAIR_VERSION = 1
        @Volatile
        private var instance: WorkoutClusterRepository? = null

        init {
            PersistencePortBootstrap.registerClusterPorts()
        }

        @JvmStatic
        fun getInstance(context: Context): WorkoutClusterRepository {
            return instance ?: synchronized(this) {
                instance ?: WorkoutClusterRepository(
                    context = context.applicationContext ?: context,
                    repositoryScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
                    ownsRepositoryScope = true
                ).also { instance = it }
            }
        }

        /**
         * Test-only singleton factory accepting an injected [CoroutineScope] (`REQ-STB-061.1`).
         * Fails fast with [IllegalStateException] if the singleton is already initialized with a
         * different [CoroutineScope] instead of silently ignoring [scope].
         */
        @androidx.annotation.VisibleForTesting
        @JvmStatic
        fun getInstance(context: Context, scope: CoroutineScope): WorkoutClusterRepository {
            val existing = instance
            if (existing != null) {
                check(existing.repositoryScope === scope) {
                    "WorkoutClusterRepository singleton already initialized with a different CoroutineScope; " +
                        "call resetForTesting(null) before injecting a custom scope."
                }
                return existing
            }
            return synchronized(this) {
                val current = instance
                if (current != null) {
                    check(current.repositoryScope === scope) {
                        "WorkoutClusterRepository singleton already initialized with a different CoroutineScope; " +
                            "call resetForTesting(null) before injecting a custom scope."
                    }
                    current
                } else {
                    WorkoutClusterRepository(
                        context = context.applicationContext ?: context,
                        repositoryScope = scope,
                        ownsRepositoryScope = false
                    ).also { instance = it }
                }
            }
        }

        @androidx.annotation.VisibleForTesting
        fun resetForTesting(testInstance: WorkoutClusterRepository? = null) {
            val prev = synchronized(this) {
                instance.also { instance = testInstance }
            }
            if (testInstance != null) {
                ClusterPersistencePorts.registerStoragePortProvider { testInstance }
            } else {
                ClusterPersistencePorts.registerStoragePortProvider { ctx -> getInstance(ctx) }
            }
            val sameScope = testInstance != null && runCatching {
                prev?.repositoryScope === testInstance.repositoryScope
            }.getOrDefault(false)
            if (prev != null && !sameScope && prev.ownsRepositoryScope) {
                prev.repositoryScope.cancel()
            }
        }

        /**
         * Authoritative batch key extraction mapping open cursor to [WorkoutBatchKeys].
         * Delegates to [WorkoutClusterDatabaseManager.fromCursorBatchKeys].
         */
        @JvmStatic
        fun fromCursorBatchKeys(cursor: Cursor): WorkoutBatchKeys =
            WorkoutClusterDatabaseManager.fromCursorBatchKeys(cursor)
    }

    suspend fun refreshClusters(forceShowProgress: Boolean = false, forceCheckIntegrity: Boolean = false): Unit = withContext(ioDispatcher) {
        var currentClusters = clusterDb.getAllClusters()
        
        // --- SELF-HEALING BOOTSTRAPPER (ATT-392 Refinement) ---
        // If the DB is empty (e.g. after a destructive upgrade), automatically repopulate from history.
        if (currentClusters.isEmpty() && _migrationStatus.value == null) {
            if (DEBUG) android.util.Log.i("WorkoutClusterRepo", "Database empty. Triggering self-healing bootstrap...")
            recalculateClustersWithProgress()
            return@withContext
        }

        // 0. Informative Enrichment Pass (ATT-371/392 Refinement)
        val lastRepair = prefs.getInt(SP_KEY_LAST_BOUNDS_REPAIR, 0)
        if (lastRepair < 5 && currentClusters.isNotEmpty()) {
            repairClusterMetadata()
            currentClusters = clusterDb.getAllClusters()
        }

        // 0.1 Point-to-point Apex Self-Healing Migration (REQ-DAT-039, ATT-6319, ATT-6686)
        val lastApexRepair = prefs.getInt(SP_KEY_LAST_APEX_REPAIR, 0)
        if (lastApexRepair < 2 && currentClusters.isNotEmpty()) {
            val engine = WorkoutClusterEngine.getInstance(context)
            engine.healLegacyPointToPointApexes(context)
            prefs.edit().putInt(SP_KEY_LAST_APEX_REPAIR, 2).apply()
            currentClusters = clusterDb.getAllClusters()
        }

        // 0.15 Centroid & Preview Paths Self-Healing Migration (REQ-SET-139.3, ATT-9789)
        if (prefs.getInt(SP_KEY_LAST_CENTROID_PREVIEW_REPAIR, 0) < CENTROID_PREVIEW_REPAIR_VERSION &&
            currentClusters.isNotEmpty()
        ) {
            healDriftedClustersIfPending()
            currentClusters = clusterDb.getAllClusters()
        }

        // 0.2 Whitespace Self-Healing Pass (REQ-PER-041.2, ATT-7757)
        currentClusters = healUntrimmedClusterNames(currentClusters)

        // --- ATT-441 / ATT-9580: Optimized Refresh Logic (REQ-PER-057.1) ---
        // If data is already persistent and neither forced nor integrity-checked, load silently
        // BEFORE any _migrationStatus write.
        val needsEnrichment = currentClusters.any { it.previewPaths.isEmpty() && it.hitCount > 0 }
        if (!needsEnrichment && !forceShowProgress && !forceCheckIntegrity) {
            val stats = summariesManager.getWorkoutClusterStatsForAllClusters()
            val sorted = currentClusters.sortedByDescending { it.hitCount }
            synchronized(statePublishLock) {
                _clusterStats.value = stats
                _allClusters.value = sorted
                clusterStateVersion.incrementAndGet()
                hasCompletedFullRefresh.set(true)
            }
            return@withContext
        }

        val showProgress = forceShowProgress || (needsEnrichment && !hasCompletedFullRefresh.get())
        val title = context.getString(R.string.cluster_migration_title)

        try {
            if (showProgress) {
                _migrationStatus.value = MigrationStatus(
                    title,
                    listOf(ProgressPhase(1, context.getString(R.string.cluster_migration_loading), 0.0f))
                )
                yield()
            }

            // --- PHASE 1: INTEGRITY CHECK ---
            val msgHealing = context.getString(R.string.cluster_migration_healing)
            if (showProgress) {
                _migrationStatus.value = MigrationStatus(
                    title,
                    listOf(ProgressPhase(1, msgHealing, 0.1f))
                )
                yield()
            }
            val actualCounts = mutableMapOf<Long, Int>()
            summariesManager.database.query(
                WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE,
                arrayOf(WorkoutSummariesDatabaseManager.WorkoutSummaries.CLUSTER_ID, "COUNT(*)"),
                "${WorkoutSummariesDatabaseManager.WorkoutSummaries.CLUSTER_ID} != -1",
                null,
                WorkoutSummariesDatabaseManager.WorkoutSummaries.CLUSTER_ID,
                null, null
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    actualCounts[cursor.getLong(0)] = cursor.getInt(1)
                }
            }

            val rawClusters = clusterDb.getAllClusters()
            val routesDb = RoutesDatabaseManager.getInstance(context)

            // Phase 1 Complete
            val phase1Finished = ProgressPhase(1, msgHealing, 1.0f)

            // --- PHASE 2: PREVIEW PREPARATION (batched outside loop, REQ-STB-046.4) ---
            val phase2Batch = WorkoutClusterPreviewQueryHelper.loadPhase2RefreshBatch(
                rawClusters, actualCounts, routesDb, summariesManager.database
            )
            val linkedClusterIds = phase2Batch.linkedClusterIds
            val linkedRoutePathsByCluster = phase2Batch.linkedRoutePathsByCluster
            val recentPreviewsByCluster = phase2Batch.recentPreviewsByCluster

            val total = rawClusters.size
            val orphanCandidates = mutableListOf<WorkoutCluster>()
            val pendingUpdates = mutableListOf<WorkoutCluster>()
            val enriched = mutableListOf<WorkoutCluster>()
            for ((index, cluster) in rawClusters.withIndex()) {
                if (showProgress && index % 5 == 0) {
                    val msg = context.getString(R.string.cluster_migration_previews, index + 1, total)
                    _migrationStatus.value = MigrationStatus(
                        title,
                        listOf(
                            phase1Finished,
                            ProgressPhase(2, msg, index.toFloat() / total.toFloat())
                        )
                    )
                    yield()
                }

                // Check actual counts from WorkoutSummaries (surviving workouts)
                val realCount = actualCounts[cluster.id] ?: 0

                // Check for explicit route link to preserve imported/created routes (REQ-SET-062 Invariant)
                val isRouteLinked = cluster.id in linkedClusterIds || !cluster.routePolyline.isNullOrEmpty()

                if (realCount == 0 && !isRouteLinked) {
                    orphanCandidates.add(cluster)
                    continue
                }

                // For surviving workout clusters, keep counters untouched (ATT-296: bulk deletion preserves lifetime hitCount)
                val preservedHitCount = if (realCount > 0) maxOf(cluster.hitCount, realCount) else 0
                val updatedCluster = if (cluster.hitCount != preservedHitCount || (realCount == 0 && cluster.previewPaths.isNotEmpty())) {
                    if (DEBUG && cluster.hitCount != preservedHitCount) {
                        android.util.Log.i("WorkoutClusterRepo", "Updating hit count for ${cluster.name}: ${cluster.hitCount} -> $preservedHitCount")
                    }
                    cluster.copy(
                        hitCount = preservedHitCount,
                        previewPaths = if (realCount == 0) emptyList() else cluster.previewPaths
                    )
                } else cluster

                // --- POPULATE PREVIEW PATHS (SCRUM-224 / ATT-441) ---
                val previewPaths = updatedCluster.previewPaths.toMutableList()
                var routePolyline = updatedCluster.routePolyline

                if (previewPaths.isEmpty() && updatedCluster.hitCount > 0) {
                    val linkedPath = linkedRoutePathsByCluster[updatedCluster.id]
                    routePolyline = if (!linkedPath.isNullOrEmpty()) {
                        PolyUtil.encode(linkedPath.map { it.latLng })
                    } else null
                    recentPreviewsByCluster[updatedCluster.id]?.let { previewPaths.addAll(it) }
                }

                val finalCluster = updatedCluster.copy(
                    bSportType = getBSportType(updatedCluster.probableSportId),
                    previewPaths = previewPaths,
                    routePolyline = routePolyline
                )

                if (finalCluster != cluster) {
                    pendingUpdates.add(finalCluster)
                }
                enriched.add(finalCluster)
            }

            val finalClusters = WorkoutClusterRefreshMutationHelper.applyPhase2RefreshMutations(
                context = context,
                clusterDb = clusterDb,
                summariesManager = summariesManager,
                routesDb = routesDb,
                clusterStateVersion = clusterStateVersion,
                orphanCandidates = orphanCandidates,
                pendingUpdates = pendingUpdates,
                enriched = enriched,
                debug = DEBUG,
            )

            val stats = summariesManager.getWorkoutClusterStatsForAllClusters()
            val sorted = finalClusters.sortedByDescending { it.hitCount }
            synchronized(statePublishLock) {
                _clusterStats.value = stats
                _allClusters.value = sorted
                clusterStateVersion.incrementAndGet()
                hasCompletedFullRefresh.set(true)
            }
        } finally {
            if (showProgress) {
                _migrationStatus.value = null
            }
        }
    }

    /**
     * Triggers the one-time idempotent centroid and `preview_paths` self-healing repair pass
     * on the persistent [repositoryScope] so it survives Activity destruction/rotation
     * (`REQ-SET-139.3`, `ATT-9789`).
     */
    @Suppress("TooGenericExceptionCaught")
    fun triggerDriftedClusterHealIfPending(): kotlinx.coroutines.Job = repositoryScope.launch(ioDispatcher) {
        try {
            healDriftedClustersIfPending()
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            if (DEBUG) {
                runCatching { android.util.Log.w("WorkoutClusterRepo", "Drifted cluster heal failed: ${e.message}") }
            }
        }
    }

    /**
     * Mutex-serialized one-time repair reconciling drifted cluster centroids, altitude extrema,
     * bounds, sport, and `preview_paths` against `WorkoutSummaries.db` (`REQ-SET-139.3`, `ATT-9789`).
     * Persists [SP_KEY_LAST_CENTROID_PREVIEW_REPAIR] strictly upon clean completion and publishes
     * healed rows to [_allClusters] under [statePublishLock].
     */
    suspend fun healDriftedClustersIfPending(): Int = withContext(ioDispatcher) {
        if (prefs.getInt(SP_KEY_LAST_CENTROID_PREVIEW_REPAIR, 0) >= CENTROID_PREVIEW_REPAIR_VERSION) {
            return@withContext 0
        }
        centroidRepairMutex.withLock {
            if (prefs.getInt(SP_KEY_LAST_CENTROID_PREVIEW_REPAIR, 0) >= CENTROID_PREVIEW_REPAIR_VERSION) {
                return@withLock 0
            }
            val existing = clusterDb.getAllClusters()
            if (existing.isEmpty()) {
                return@withLock 0
            }
            val healedCount = WorkoutClusterEngine.getInstance(context).healAllClusterCentroidsAndPreviews(context)
            prefs.edit().putInt(SP_KEY_LAST_CENTROID_PREVIEW_REPAIR, CENTROID_PREVIEW_REPAIR_VERSION).apply()
            if (healedCount > 0) {
                val fresh = clusterDb.getAllClusters().sortedByDescending { it.hitCount }
                synchronized(statePublishLock) {
                    if (_allClusters.value.isNotEmpty()) {
                        _allClusters.value = fresh
                    }
                    clusterStateVersion.incrementAndGet()
                }
            }
            healedCount
        }
    }

    /**
     * Asynchronously refreshes clusters and stats on the repository scope ([ioDispatcher]) (ATT-7754 / REQ-SET-059).
     */
    override fun refreshClustersAsync() {
        repositoryScope.launch(ioDispatcher) {
            refreshClusters()
        }
    }

    suspend fun refreshClusterStats(): Unit = withContext(ioDispatcher) {
        val stats = summariesManager.getWorkoutClusterStatsForAllClusters()
        synchronized(statePublishLock) {
            _clusterStats.value = stats
        }
    }

    /**
     * Synchronously reconciles in-memory [_allClusters] and [_clusterStats] for [clusterId]
     * after a member workout is deleted and [WorkoutClusterEngine.onWorkoutDeleted] has updated
     * `WorkoutClusters.db` (`REQ-DAT-049.3`, `REQ-PER-057.2`).
     */
    @Suppress("TooGenericExceptionCaught")
    fun syncClusterAfterWorkoutDeletion(clusterId: Long) {
        if (clusterId <= 0L) return
        val updatedCluster = try {
            clusterDb.getClusterById(clusterId)
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            null
        }
        val updatedStats = if (updatedCluster != null && updatedCluster.hitCount > 0) {
            try {
                summariesManager.getWorkoutClusterStats(clusterId)
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                null
            }
        } else {
            null
        }
        synchronized(statePublishLock) {
            _allClusters.update { current ->
                if (updatedCluster == null) {
                    current.filterNot { it.id == clusterId }
                } else if (current.any { it.id == clusterId }) {
                    current.map { if (it.id == clusterId) updatedCluster else it }
                        .sortedByDescending { it.hitCount }
                } else {
                    current
                }
            }
            _clusterStats.update { current ->
                if (updatedStats == null || updatedStats.workoutCount <= 0) {
                    current - clusterId
                } else {
                    current + (clusterId to updatedStats)
                }
            }
            clusterStateVersion.incrementAndGet()
        }
    }

    suspend fun getStatsForCluster(clusterId: Long): WorkoutClusterStats = withContext(ioDispatcher) {
        _clusterStats.value[clusterId] ?: summariesManager.getWorkoutClusterStats(clusterId)
    }

    suspend fun getClusterById(clusterId: Long): WorkoutCluster? = withContext(ioDispatcher) {
        _allClusters.value.find { it.id == clusterId } ?: clusterDb.getClusterById(clusterId)
    }

    /**
     * Self-heals untrimmed or blank persisted cluster names in-place with collision resolution,
     * propagating healed names to linked routes, [WorkoutRepository], and [clusterMutationEvents]
     * (REQ-PER-041.2). Checks [shouldAbortWrite] prior to SQLite writeback to avoid clobbering
     * concurrent mutations (REQ-PER-057.2).
     */
    private suspend fun healUntrimmedClusterNames(
        clusters: List<WorkoutCluster>,
        shouldAbortWrite: () -> Boolean = { false }
    ): List<WorkoutCluster> {
        if (clusters.none { it.name != it.name.trim() || it.name.isBlank() }) return clusters

        val working = clusters.toMutableList()
        val pendingPersist = mutableListOf<WorkoutCluster>()
        val healedChanges = mutableListOf<Pair<Long, String>>()
        for (index in working.indices) {
            if (shouldAbortWrite()) return working
            val cluster = working[index]
            val trimmed = cluster.name.trim()
            if (trimmed == cluster.name && trimmed.isNotEmpty()) continue

            val baseName = trimmed.ifEmpty { "Cluster ${cluster.id}" }
            val otherNames = working.asSequence()
                .filter { it.id != cluster.id }
                .map { it.name.trim() }
                .filter { it.isNotEmpty() }
                .toSet()
            val uniqueName = WorkoutClusterEngine.resolveUniqueClusterName(baseName) { candidate ->
                candidate in otherNames
            }
            val updated = cluster.copy(name = uniqueName)
            pendingPersist.add(updated)
            working[index] = updated
            if (uniqueName != cluster.name) {
                healedChanges.add(cluster.id to uniqueName)
            }
        }

        val persistedIds = WorkoutClusterRefreshMutationHelper.persistHealedClusterNames(
            context, clusterDb, pendingPersist, shouldAbortWrite, DEBUG,
        ) ?: return working

        for ((clusterId, healedName) in healedChanges) {
            if (clusterId !in persistedIds) continue
            notifyRoutesRepository { it.syncClusterNameChange(clusterId, healedName) }
            notifyWorkoutRepository { it.onClusterRenamed(clusterId, healedName) }
            _clusterMutationEvents.emit(ClusterMutationEvent.Renamed(clusterId, healedName))
        }
        return working
    }

    /**
     * Unified lightweight rename propagation: updates [_allClusters] in-place, optionally syncs
     * the linked route's metadata without reloading `route_points`, updates [WorkoutRepository]
     * in-memory, and emits [ClusterMutationEvent.Renamed] without triggering full SQLite cluster
     * scans or recursive sync loops (REQ-PER-040, REQ-GEO-003, ATT-8133).
     */
    private suspend fun propagateClusterRename(
        clusterId: Long,
        newName: String,
        updatedCluster: WorkoutCluster? = null,
        syncLinkedRoute: Boolean
    ) {
        synchronized(statePublishLock) {
            _allClusters.update { current ->
                var found = false
                val updated = current.map { existing ->
                    if (existing.id == clusterId) {
                        found = true
                        updatedCluster ?: existing.copy(name = newName)
                    } else {
                        existing
                    }
                }
                if (found) updated.sortedByDescending { it.hitCount } else current
            }
            clusterStateVersion.incrementAndGet()
        }
        if (syncLinkedRoute) {
            notifyRoutesRepository { it.syncClusterNameChange(clusterId, newName) }
        }
        notifyWorkoutRepository { it.onClusterRenamed(clusterId, newName) }
        _clusterMutationEvents.emit(ClusterMutationEvent.Renamed(clusterId, newName))
    }

    /**
     * Updates a [WorkoutCluster] in SQLite after trimming its name, patches [_allClusters] in-place,
     * syncs linked route metadata without reloading `route_points`, updates cached [WorkoutRepository]
     * workouts, and emits [ClusterMutationEvent.Renamed] (REQ-PER-040.1, REQ-PER-040.4, REQ-PER-041.1, REQ-GEO-003).
     */
    suspend fun updateCluster(cluster: WorkoutCluster) = withContext(ioDispatcher) {
        val trimmedName = cluster.name.trim()
        if (trimmedName.isEmpty()) return@withContext
        val sanitized = cluster.copy(name = trimmedName)
        withClusterLockVersioned {
            clusterDb.getDatabase().inTransaction { clusterDb.updateCluster(sanitized) }
            WorkoutClusterEngine.invalidatePreviewStationCacheIfInitialized(sanitized.id)
        }
        propagateClusterRename(sanitized.id, sanitized.name, sanitized, syncLinkedRoute = true)
    }

    /**
     * Propagates a cluster rename that originated from a linked route rename in [RoutesRepository],
     * patching [_allClusters] in-place, updating [WorkoutRepository], and emitting
     * [ClusterMutationEvent.Renamed] without re-invoking [RoutesRepository] or running full
     * cluster SQLite reloads (REQ-PER-040.4, REQ-GEO-003).
     */
    suspend fun onRouteSyncedClusterRename(clusterId: Long) = withContext(ioDispatcher) {
        if (clusterId == -1L) return@withContext
        val updatedCluster = clusterDb.getClusterById(clusterId) ?: return@withContext
        propagateClusterRename(
            clusterId = clusterId,
            newName = updatedCluster.name,
            updatedCluster = updatedCluster,
            syncLinkedRoute = false
        )
    }

    private suspend fun repairClusterMetadata() = withContext(ioDispatcher) {
        val title = context.getString(R.string.cluster_migration_title)
        val engine = WorkoutClusterEngine.getInstance(context)
        
        val listener = object : ClusterMigrationListener {
            override fun onPhase1Progress(current: Int, total: Int) {
                // Not used in repair pass
            }

            override fun onPhase2Progress(current: Int, total: Int) {
                val msg = context.getString(R.string.cluster_migration_enriching, current, total)
                _migrationStatus.value = MigrationStatus(
                    title,
                    listOf(
                        ProgressPhase(1, context.getString(R.string.cluster_migration_healing), 1.0f),
                        ProgressPhase(2, msg, if (total > 0) current.toFloat() / total.toFloat() else 1.0f)
                    )
                )
            }
        }

        engine.enrichAllClusterMetadata(context, listener)
        
        prefs.edit().putInt(SP_KEY_LAST_BOUNDS_REPAIR, 5).apply()
        _migrationStatus.value = null
    }

    suspend fun recalculateClustersWithProgress(): Unit = withContext(Dispatchers.Default) {
        val title = context.getString(R.string.cluster_migration_title)
        val engine = WorkoutClusterEngine.getInstance(context)
        
        val listener = object : ClusterMigrationListener {
            override fun onPhase1Progress(current: Int, total: Int) {
                val msg = context.getString(R.string.cluster_migration_processing_routes)
                _migrationStatus.value = MigrationStatus(
                    title,
                    listOf(ProgressPhase(1, msg, if (total > 0) current.toFloat() / total.toFloat() else 1.0f))
                )
            }

            override fun onPhase2Progress(current: Int, total: Int) {
                val msg = context.getString(R.string.cluster_migration_processing_workouts, current, total)
                _migrationStatus.value = MigrationStatus(
                    title,
                    listOf(
                        ProgressPhase(1, context.getString(R.string.cluster_migration_processing_routes), 1.0f),
                        ProgressPhase(2, msg, if (total > 0) current.toFloat() / total.toFloat() else 1.0f)
                    )
                )
            }
        }

        withContext(ioDispatcher) {
            engine.recalculateHistory(context, listener)
        }
        
        refreshClusters()
        _migrationStatus.value = null
    }

    /**
     * Triggers asynchronous recalculation of clusters from history on the persistent repository scope (ATT-3452, REQ-SET-075).
     * Optionally updates and persists cluster tuning preferences prior to execution.
     * Enforces a domain-layer lock via [AtomicBoolean] to reject concurrent recalculations.
     * Decoupled from transient UI scopes to prevent cancellation if the user navigates away.
     */
    @Suppress("TooGenericExceptionCaught")
    fun recalculateClustersAsync(
        endpointTol: Float? = null,
        apexTol: Float? = null,
        distTol: Float? = null,
        altPosTol: Float? = null,
        useSport: Boolean? = null,
        useAlt: Boolean? = null,
        scoreThreshold: Float? = null
    ) {
        if (!isRecalculatingLock.compareAndSet(false, true)) {
            if (DEBUG) android.util.Log.w("WorkoutClusterRepo", "Recalculation already active. Rejecting concurrent trigger.")
            return
        }
        repositoryScope.launch {
            try {
                if (endpointTol != null || apexTol != null || distTol != null || altPosTol != null ||
                    useSport != null || useAlt != null || scoreThreshold != null
                ) {
                    com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
                        .getInstance(context)
                        .updateClusterTuning(
                            endpointTol = endpointTol,
                            apexTol = apexTol,
                            distTol = distTol,
                            altPosTol = altPosTol,
                            useSport = useSport,
                            useAlt = useAlt,
                            scoreThreshold = scoreThreshold
                        )
                }
                recalculateClustersWithProgress()
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                android.util.Log.e("WorkoutClusterRepo", "Error during cluster recalculation", e)
            } finally {
                isRecalculatingLock.set(false)
                _migrationStatus.value = null
            }
        }
    }

    /**
     * Deletes a [WorkoutCluster] atomically under `clusterLock` using non-nested Referencing-First
     * transactions (`WorkoutSummaries.db` -> `Routes.db` -> `RouteClusters.db`) with exact snapshot
     * compensation, refreshes caches, updates [WorkoutRepository], and emits [ClusterMutationEvent.Deleted]
     * (`REQ-PER-040.1`, `REQ-STB-066.1.1`).
     */
    suspend fun deleteCluster(clusterId: Long) = withContext(ioDispatcher) {
        deleteClusterSync(clusterId)

        // Refresh & propagate in-memory strictly outside clusterLock
        refreshClusters()
        notifyRoutesRepository { it.refreshRoutes() }
        notifyWorkoutRepository { it.onClusterDeleted(clusterId) }
        _clusterMutationEvents.emit(ClusterMutationEvent.Deleted(clusterId))
    }

    /**
     * Merges a source cluster into a target cluster, refreshes cluster and route flows,
     * updates [WorkoutRepository], and emits [ClusterMutationEvent.Merged] (ATT-5666 / REQ-SET-089 / REQ-PER-040.1).
     */
    suspend fun mergeClusters(sourceId: Long, targetId: Long): Boolean = withContext(ioDispatcher) {
        val engine = WorkoutClusterEngine.getInstance(context)
        val targetNameBeforeMerge = clusterDb.getClusterById(targetId)?.name
        val success = engine.mergeClusters(context, sourceId, targetId)
        if (success) {
            refreshClusters()
            val resolvedTargetName = clusterDb.getClusterById(targetId)?.name ?: targetNameBeforeMerge ?: ""
            notifyRoutesRepository { it.refreshRoutes() }
            notifyWorkoutRepository { it.onClusterMerged(sourceId, targetId, resolvedTargetName) }
            _clusterMutationEvents.emit(ClusterMutationEvent.Merged(sourceId, targetId, resolvedTargetName))
        }
        success
    }

    /**
     * Splits selected route variants out of [primaryClusterId], refreshes cluster caches, reloads
     * affected workouts in [WorkoutRepository], and emits [ClusterMutationEvent.Split] (REQ-PER-040.1).
     */
    suspend fun splitCluster(
        primaryClusterId: Long,
        variantsToSplit: List<Pair<String, List<WorkoutData>>>,
        renameWorkouts: Boolean = true
    ): List<Long> = withContext(ioDispatcher) {
        val snapshotVariants = variantsToSplit.map { (name, workouts) ->
            name to workouts.map { w ->
                ClusterWorkoutSnapshot(
                    id = w.id,
                    finished = w.finished,
                    clusterId = w.clusterId,
                    sportId = w.sportId,
                    workoutName = w.workoutName,
                    totalDistance = w.totalDistance,
                    startTimeS = w.startTimeS,
                    mapPolyline = w.mapPolyline,
                    startLatLng = w.startLatLng,
                    endLatLng = w.endLatLng,
                    maxDisplacementLatLng = w.maxDisplacementLatLng,
                    minLat = w.minLat,
                    minLng = w.minLng,
                    maxLat = w.maxLat,
                    maxLng = w.maxLng,
                    minAltitudeLatLng = w.minAltitudeLatLng,
                    maxAltitudeLatLng = w.maxAltitudeLatLng
                )
            }
        }
        val createdClusterIds = WorkoutClusterEngine.getInstance(context).splitCluster(
            context = context,
            primaryClusterId = primaryClusterId,
            variantsToSplit = snapshotVariants,
            renameWorkouts = renameWorkouts
        )
        refreshClusters()
        val affectedWorkoutIds = variantsToSplit.flatMap { it.second }.map { it.id }.distinct()
        if (createdClusterIds.isNotEmpty() && affectedWorkoutIds.isNotEmpty()) {
            notifyWorkoutRepository { it.reloadWorkouts(affectedWorkoutIds) }
            _clusterMutationEvents.emit(
                ClusterMutationEvent.Split(
                    primaryClusterId = primaryClusterId,
                    createdClusterIds = createdClusterIds,
                    affectedWorkoutIds = affectedWorkoutIds
                )
            )
        }
        createdClusterIds
    }

    suspend fun getWorkoutsForCluster(clusterId: Long): List<WorkoutData> = withContext(ioDispatcher) {
        val selection = "${WorkoutSummariesDatabaseManager.WorkoutSummaries.CLUSTER_ID} = ?"
        val args = arrayOf(clusterId.toString())
        
        loadWorkoutsWithBatchMetadata(selection, args)
    }

    suspend fun getUnclusteredWorkouts(): List<WorkoutData> = withContext(ioDispatcher) {
        val selection = "${WorkoutSummariesDatabaseManager.WorkoutSummaries.CLUSTER_ID} = -1"
        loadWorkoutsWithBatchMetadata(selection, null)
    }

    /**
     * Efficiently loads workouts and their associated metadata in batches (ATT-359).
     * Reduces hundreds of sequential DB queries to just 3 per batch.
     */
    private suspend fun loadWorkoutsWithBatchMetadata(selection: String, args: Array<String>?): List<WorkoutData> =
        withContext(ioDispatcher) {
            WorkoutClusterPreviewQueryHelper.loadClusterWorkoutsWithBatchMetadata(
                db = summariesManager.database,
                mapper = mapper,
                batchMetadataLoader = batchMetadataLoader,
                selection = selection,
                args = args
            )
        }

    suspend fun getWorkoutTrackPoints(workoutId: Long, trackType: TrackType): List<PathPoint> {
        return WorkoutRepository.getInstance(context).getWorkoutTrackPoints(workoutId, trackType)
    }

    fun getSportName(sportId: Long): String {
        return SportTypesRepository.getInstance(context).getUIName(sportId)
    }

    fun getBSportType(sportId: Long): com.atrainingtracker.banalservice.BSportType {
        return SportTypesRepository.getInstance(context).getBSportType(sportId)
    }

    /**
     * Returns whether [workout] has the spatial fingerprint endpoints required for
     * GPS similarity scoring and new-cluster creation (`REQ-UI-2786.3`).
     */
    fun hasSpatialFingerprint(workout: WorkoutData): Boolean =
        workout.startLatLng != null && workout.endLatLng != null && workout.maxDisplacementLatLng != null

    /**
     * Returns candidate route clusters for [workout], scoring by spatial similarity when GPS
     * extrema are present and falling back to all known clusters with [Double.NaN] scores
     * for indoor/non-GPS workouts (`REQ-UI-2786.3`).
     */
    fun getCandidateClustersForWorkout(workout: WorkoutData): List<Pair<WorkoutCluster, Double>> =
        WorkoutClusterPreviewQueryHelper.findCandidateClustersForWorkout(context, workout, ::getAllClustersSync)

    /**
     * Moves a GPS workout or assigns an indoor/non-GPS workout to [targetClusterId],
     * refreshing cluster state and syncing workout metadata with a single reload (`REQ-UI-2786.3`, `REQ-DAT-057.5`).
     */
    suspend fun moveOrAssignWorkoutToCluster(workout: WorkoutData, targetClusterId: Long): String? =
        withContext(ioDispatcher) {
            if (workout.clusterId == targetClusterId) return@withContext getClusterNameById(targetClusterId)
            val engine = WorkoutClusterEngine.getInstance(context)
            if (hasSpatialFingerprint(workout)) {
                engine.moveWorkoutToCluster(context, workout.id, workout.clusterId, targetClusterId)
            } else {
                engine.assignClusterToWorkout(context, workout.id, targetClusterId, forceIdentity = true)
            }
            refreshClusters()
            notifyWorkoutRepository { repo -> repo.reloadWorkoutData(workout.id) }
            getClusterNameById(targetClusterId)
        }

    /**
     * Creates a new favorite route cluster from [workout]'s spatial fingerprint and refreshes state
     * with a single workout reload (`REQ-UI-2786.3`, `REQ-DAT-057.5`).
     */
    suspend fun createNewClusterFromWorkout(workout: WorkoutData): Pair<Long, String?> =
        withContext(ioDispatcher) {
            val newClusterId = WorkoutClusterEngine.getInstance(context)
                .createNewClusterFromWorkout(context, workout.toClusterWorkoutSnapshot())
            if (newClusterId > 0L) {
                refreshClusters()
                notifyWorkoutRepository { repo -> repo.reloadWorkoutData(workout.id) }
                newClusterId to getClusterNameById(newClusterId)
            } else {
                -1L to null
            }
        }

    /**
     * Unassigns [workoutId] from its current favorite route cluster and refreshes state with a
     * single workout reload (`REQ-UI-2786.3`, `REQ-DAT-057.5`).
     */
    suspend fun unassignWorkoutFromCluster(workoutId: Long) = withContext(ioDispatcher) {
        WorkoutClusterEngine.getInstance(context)
            .unassignClusterFromWorkout(context, workoutId)
        refreshClusters()
        notifyWorkoutRepository { repo -> repo.reloadWorkoutData(workoutId) }
    }

    private val databaseManager: WorkoutClusterDatabaseManager get() = clusterDb
    override fun getAllClustersSync(): List<WorkoutCluster> = clusterDb.getAllClusters()
    override fun getClusterByIdSync(id: Long): WorkoutCluster? = clusterDb.getClusterById(id)
    override fun getClusterByName(name: String): WorkoutCluster? = clusterDb.getClusterByName(name)
    fun getClusterNameById(id: Long): String? = clusterDb.getClusterNameById(id)
    private inline fun <T> withClusterLockVersioned(block: () -> T): T =
        synchronized(WorkoutClusterEngine.getInstance(context).clusterLock) {
            clusterStateVersion.incrementAndGet()
            try {
                block()
            } finally {
                clusterStateVersion.incrementAndGet()
            }
        }

    override fun insertCluster(cluster: WorkoutCluster): Long = withClusterLockVersioned {
        clusterDb.getDatabase().inTransaction { clusterDb.insertCluster(cluster) }.also { id ->
            if (id > 0L) WorkoutClusterEngine.invalidatePreviewStationCacheIfInitialized(id)
        }
    }

    override fun updateClusterSync(cluster: WorkoutCluster) {
        val trimmedName = cluster.name.trim()
        if (trimmedName.isEmpty()) return
        withClusterLockVersioned {
            clusterDb.getDatabase().inTransaction { clusterDb.updateCluster(cluster.copy(name = trimmedName)) }
            WorkoutClusterEngine.invalidatePreviewStationCacheIfInitialized(cluster.id)
        }
    }

    override fun deleteClusterRowInTransaction(id: Long) {
        clusterDb.deleteCluster(id)
        WorkoutClusterEngine.invalidatePreviewStationCacheIfInitialized(id)
    }

    override fun deleteAllClustersInTransaction() {
        clusterDb.deleteAllClusters()
        WorkoutClusterEngine.invalidatePreviewStationCacheIfInitialized(null)
    }

    override fun deleteClusterSync(id: Long) = withClusterLockVersioned {
        WorkoutClusterRefreshMutationHelper.deleteClusterSync(context, clusterDb, id)
    }

    override fun deleteAllClustersSync() = withClusterLockVersioned {
        WorkoutClusterRefreshMutationHelper.deleteAllClustersSync(context, clusterDb)
    }

    override fun isNameTaken(name: String, excludeId: Long): Boolean = clusterDb.isNameTaken(name, excludeId)
    override fun getWorkoutExtremaValue(workoutId: Long, sensorType: SensorType, extremaType: ExtremaType): Double? =
        summariesManager.getExtremaValue(workoutId, sensorType, extremaType)

    private fun healZeroHitCountIfStillCurrent(
        cluster: WorkoutCluster,
        statCount: Int,
        startVersion: Long
    ): WorkoutCluster? = synchronized(WorkoutClusterEngine.getInstance(context).clusterLock) {
        if (clusterStateVersion.get() != startVersion) null
        else persistHealedHitCount(cluster.copy(hitCount = statCount))
    }

    @Suppress("TooGenericExceptionCaught")
    private fun persistHealedHitCount(updated: WorkoutCluster): WorkoutCluster {
        try {
            clusterDb.updateCluster(updated)
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            if (DEBUG) {
                runCatching {
                    android.util.Log.w("WorkoutClusterRepo", "Failed to heal hitCount: ${e.message}")
                }
            }
        }
        return updated
    }

    override fun <T> runInTransaction(block: () -> T): T {
        clusterStateVersion.incrementAndGet()
        return try {
            clusterDb.getDatabase().inTransaction { block() }
        } finally {
            clusterStateVersion.incrementAndGet()
        }
    }
}
