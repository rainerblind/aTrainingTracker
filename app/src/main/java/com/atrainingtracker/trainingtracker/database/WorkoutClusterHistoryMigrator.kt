/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 * GPL v3 or later. See https://www.gnu.org/licenses/gpl-3.0
 */

package com.atrainingtracker.trainingtracker.database

import android.content.Context
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.google.android.gms.maps.model.LatLng

/**
 * Non-monolithic, resumable history migrator and crash-safe recalculation planner for
 * [WorkoutClusterEngine] (`REQ-STB-062.1`–`.3`, `REQ-STB-048.2.2`, `REQ-STB-048.4.1`).
 *
 * Scans, extrema preloads, polyline decodes, and `suggestCluster()` scoring execute outside
 * `clusterLock` and SQLite write transactions; commits run in bounded chunks obeying
 * `migrationLock -> clusterLock -> WorkoutSummaries.db -> Routes.db -> RouteClusters.db`.
 */
internal object WorkoutClusterHistoryMigrator {
    internal const val MIGRATION_BATCH_SIZE = 15
    private const val INITIAL_TEMP_ID = -2L
    private const val PROGRESS_STRIDE = 5

    private data class PlannedAction(
        val seed: MigrationSpatialSeed,
        val isMatch: Boolean,
        val targetId: Long,
        val routeSummary: RouteSummary? = null,
        val workoutId: Long = -1L
    )

    private class PlanningState(
        val clusters: MutableList<WorkoutCluster>,
        var nextTempId: Long = INITIAL_TEMP_ID
    )

    private class MigrationRun(
        val context: Context,
        val engine: WorkoutClusterEngine,
        val routesRepo: RoutesRepository,
        val workoutRepo: ClusterWorkoutDataPort,
        val listener: ClusterMigrationListener?,
        val batchSize: Int,
        val deferredAnchors: MutableSet<LatLng>
    )

    fun hasPendingHistoryMigration(context: Context, engine: WorkoutClusterEngine): Boolean =
        WorkoutClusterMigrationSeedLoader.hasPendingHistoryMigration(context, engine)

    fun migrateHistory(
        context: Context,
        engine: WorkoutClusterEngine,
        listener: ClusterMigrationListener?,
        clearExistingClusters: Boolean,
        batchSize: Int = MIGRATION_BATCH_SIZE
    ) {
        val deferred = LinkedHashSet<LatLng>()
        synchronized(engine.migrationLock) {
            val run = MigrationRun(
                context, engine, RoutesRepository.getInstance(context),
                ClusterWorkoutDataPortRegistry.resolve(context), listener,
                batchSize.coerceAtLeast(1), deferred
            )
            if (clearExistingClusters) {
                runRecalculate(run)
            } else {
                migrateIncrementalRoutes(run)
                migrateIncrementalWorkouts(run)
            }
        }
        deferred.forEach { engine.ensureStartingLocationAnchor(it) }
    }

    private fun migrateIncrementalRoutes(run: MigrationRun) {
        val routes = run.routesRepo.getAllRoutesFromDb()
        if (routes.isEmpty()) {
            run.listener?.onPhase1Progress(0, 0)
            return
        }
        var processed = 0
        routes.chunked(run.batchSize).forEach { chunk ->
            val snapshot = run.engine.getAllClustersSync()
            val existingIds = snapshot.mapTo(HashSet()) { it.id }
            val state = PlanningState(snapshot.toMutableList())
            val planned = chunk.mapNotNull { route ->
                run.listener?.onPhase1Progress(++processed, routes.size)
                val valid = route.summary.clusterId > 0L && route.summary.clusterId in existingIds
                if (valid) null else WorkoutClusterMigrationSeedLoader.prepareRouteSeed(run.context, route)
                    ?.let { planSeedAction(run, it, state, routeSummary = route.summary) }
            }
            if (planned.isNotEmpty()) {
                inCommitTx(run.engine, { run.routesRepo.runInTransaction(it) }) {
                    val commitClusters = run.engine.getAllClustersSync().toMutableList()
                    val tempToReal = HashMap<Long, Long>()
                    planned.forEach { action ->
                        val cid = commitSingleSeed(run, action, commitClusters, tempToReal)
                        val summary = action.routeSummary
                        if (cid > 0L && summary != null) {
                            run.routesRepo.updateRouteSummarySync(summary.copy(clusterId = cid))
                        }
                    }
                }
            }
        }
    }

    private fun migrateIncrementalWorkouts(run: MigrationRun) {
        forEachCandidateChunk(run) { chunk ->
            val snapshot = run.engine.getAllClustersSync()
            val existingIds = snapshot.mapTo(HashSet()) { it.id }
            val cids = WorkoutClusterMigrationSeedLoader.loadClusterIds(run.context, run.workoutRepo, chunk)
            val eligible = chunk.filter {
                it.distance > WorkoutClusterMigrationSeedLoader.MIN_CLUSTER_DISTANCE_M &&
                    (cids[it.workoutId] ?: -1L).let { id -> id <= 0L || id !in existingIds }
            }
            val prepared = WorkoutClusterMigrationSeedLoader.prepareWorkoutSeeds(
                run.context, run.engine, run.workoutRepo, eligible
            )
            if (prepared.isEmpty()) return@forEachCandidateChunk
            val state = PlanningState(snapshot.toMutableList())
            val planned = prepared.map { (wId, seed) -> planSeedAction(run, seed, state, workoutId = wId) }
            inCommitTx(run.engine, { run.workoutRepo.runInTransaction(it) }) {
                val commitClusters = run.engine.getAllClustersSync().toMutableList()
                val tempToReal = HashMap<Long, Long>()
                for (action in planned) {
                    val liveCid = run.workoutRepo.getWorkoutClusterId(action.workoutId)
                    if (liveCid > 0L && commitClusters.any { it.id == liveCid }) continue
                    val cid = commitSingleSeed(run, action, commitClusters, tempToReal)
                    if (cid > 0L) {
                        run.engine.assignClusterForMigration(run.context, action.workoutId, cid)
                        run.engine.getClusterById(cid)?.let { upsertCluster(commitClusters, it) }
                    }
                }
            }
        }
    }

    private fun runRecalculate(run: MigrationRun) {
        val routes = run.routesRepo.getAllRoutesFromDb()
        val state = PlanningState(mutableListOf())
        val plannedRoutes = ArrayList<Pair<RouteSummary, Long>>(routes.size)
        val plannedWorkouts = ArrayList<Pair<Long, Long>>()
        if (routes.isEmpty()) run.listener?.onPhase1Progress(0, 0) else {
            routes.forEachIndexed { i, route ->
                run.listener?.onPhase1Progress(i + 1, routes.size)
                WorkoutClusterMigrationSeedLoader.prepareRouteSeed(run.context, route)?.let { seed ->
                    run.deferredAnchors.add(seed.start)
                    val target = planSeedAction(run, seed, state, routeSummary = route.summary).targetId
                    plannedRoutes.add(route.summary to target)
                }
            }
        }
        forEachCandidateChunk(run) { chunk ->
            val eligible = chunk.filter { it.distance > WorkoutClusterMigrationSeedLoader.MIN_CLUSTER_DISTANCE_M }
            val prepared = WorkoutClusterMigrationSeedLoader.prepareWorkoutSeeds(
                run.context, run.engine, run.workoutRepo, eligible
            )
            prepared.forEach { (wId, seed) ->
                run.deferredAnchors.add(seed.start)
                plannedWorkouts.add(wId to planSeedAction(run, seed, state, workoutId = wId).targetId)
            }
            Thread.yield()
        }
        val tempToReal = HashMap<Long, Long>(state.clusters.size)
        inCommitTx(run.engine, { run.routesRepo.runInTransaction(it) }) {
            run.engine.deleteAllClustersSync()
            state.clusters.forEach { cluster ->
                val id = run.engine.insertClusterSync(cluster.copy(id = 0L, hitCount = 0, previewPaths = emptyList()))
                check(id > 0L) { "Failed to insert recalculated cluster '${cluster.name}'" }
                tempToReal[cluster.id] = id
            }
            plannedRoutes.forEach { (summary, tempId) ->
                tempToReal[tempId]?.takeIf { it > 0L }
                    ?.let { run.routesRepo.updateRouteSummarySync(summary.copy(clusterId = it)) }
            }
        }
        plannedWorkouts.chunked(run.batchSize).forEach { chunk ->
            inCommitTx(run.engine, { run.workoutRepo.runInTransaction(it) }) {
                chunk.forEach { (wId, tempId) ->
                    tempToReal[tempId]?.let {
                        run.engine.assignClusterForMigration(run.context, wId, it, ignorePreviousCluster = true)
                    }
                }
            }
        }
    }

    private fun planSeedAction(
        run: MigrationRun, seed: MigrationSpatialSeed, state: PlanningState,
        routeSummary: RouteSummary? = null, workoutId: Long = -1L
    ): PlannedAction {
        val normSeed = WorkoutClusterEngine.stripHitCount(seed.seedName).trim()
        val match = run.engine.suggestCluster(
            seed.start, seed.end, seed.apex, seed.distance, seed.normalizedName, seed.sportType,
            seed.minAltPos, seed.maxAltPos, state.clusters, workoutPolyline = seed.polyline,
            minAltValue = seed.minAltVal, maxAltValue = seed.maxAltVal
        ) ?: if (normSeed.isNotEmpty()) state.clusters.find { it.name.trim() == normSeed } else null
        if (match != null) {
            upsertCluster(state.clusters, applySeedToCluster(run, match, seed, state.clusters, forPlanning = true))
            return PlannedAction(seed, isMatch = true, targetId = match.id, routeSummary, workoutId)
        }
        val base = normSeed.ifEmpty { run.context.getString(R.string.cluster_default_name_format, "Workout") }
        val tempId = state.nextTempId--
        val previews = if (seed.incrementHitCount) {
            WorkoutClusterReconciler.prependPreviewPath(emptyList(), seed.rawPolyline)
        } else emptyList()
        val unique = run.engine.findUniqueClusterName(base, -1L, state.clusters)
        state.clusters.add(buildNewCluster(tempId, unique, seed, if (seed.incrementHitCount) 1 else 0, previews))
        return PlannedAction(seed, isMatch = false, targetId = tempId, routeSummary, workoutId)
    }

    private fun commitSingleSeed(
        run: MigrationRun, action: PlannedAction,
        commitClusters: MutableList<WorkoutCluster>, tempToReal: MutableMap<Long, Long>
    ): Long {
        val live = if (action.isMatch) run.engine.getClusterById(tempToReal[action.targetId] ?: action.targetId)
        else null
        return if (live != null) {
            val updated = applySeedToCluster(run, live, action.seed, commitClusters, forPlanning = false)
            run.engine.updateClusterSync(updated)
            upsertCluster(commitClusters, updated)
            if (action.routeSummary != null) run.deferredAnchors.add(action.seed.start)
            updated.id
        } else {
            val base = WorkoutClusterEngine.stripHitCount(action.seed.seedName).trim()
                .ifEmpty { run.context.getString(R.string.cluster_default_name_format, "Workout") }
            val unique = run.engine.findUniqueClusterName(base, -1L, commitClusters)
            val newCluster = buildNewCluster(0L, unique, action.seed, hitCount = 0, previewPaths = emptyList())
            val id = run.engine.insertClusterSync(newCluster)
            if (id > 0L) {
                tempToReal[action.targetId] = id
                run.deferredAnchors.add(action.seed.start)
                commitClusters.add(newCluster.copy(id = id))
            }
            if (id > 0L) id else -1L
        }
    }

    private fun applySeedToCluster(
        run: MigrationRun, target: WorkoutCluster, seed: MigrationSpatialSeed,
        clusters: List<WorkoutCluster>, forPlanning: Boolean
    ): WorkoutCluster {
        val raw = seed.normalizedName?.trim()?.ifBlank { null } ?: target.name
        val name = if (target.name == raw) raw else run.engine.findUniqueClusterName(raw, target.id, clusters)
        val sport = if (!seed.isDefault) seed.sportId else target.probableSportId
        val added = target.withAddedWorkout(
            seed.start, seed.end, seed.apex, seed.distance, seed.bounds.minLat,
            seed.bounds.minLng, seed.bounds.maxLat, seed.bounds.maxLng, seed.minAltPos, seed.maxAltPos
        )
        val bump = forPlanning && seed.incrementHitCount
        val previews = if (bump) WorkoutClusterReconciler.prependPreviewPath(target.previewPaths, seed.rawPolyline)
        else added.previewPaths
        return added.copy(
            name = name, probableSportId = sport,
            bSportType = SportTypesRepository.getInstance(run.context).getBSportType(sport),
            hitCount = if (bump) target.hitCount + 1 else added.hitCount, previewPaths = previews
        )
    }

    private fun buildNewCluster(
        id: Long, name: String, s: MigrationSpatialSeed, hitCount: Int, previewPaths: List<String>
    ): WorkoutCluster = WorkoutCluster(
        id = id, name = name, probableSportId = s.sportId, startLat = s.start.latitude,
        startLng = s.start.longitude, endLat = s.end.latitude, endLng = s.end.longitude,
        maxDispLat = s.apex.latitude, maxDispLng = s.apex.longitude, refDistance = s.distance,
        hitCount = hitCount, bSportType = s.sportType, previewPaths = previewPaths,
        minLat = s.bounds.minLat, minLng = s.bounds.minLng, maxLat = s.bounds.maxLat, maxLng = s.bounds.maxLng,
        minAltLat = s.minAltPos?.latitude, minAltLng = s.minAltPos?.longitude,
        maxAltLat = s.maxAltPos?.latitude, maxAltLng = s.maxAltPos?.longitude
    )

    private inline fun inCommitTx(
        engine: WorkoutClusterEngine, outerTx: (() -> Unit) -> Unit, crossinline block: () -> Unit
    ) {
        synchronized(engine.clusterLock) { outerTx { engine.runClusterTransaction { block() } } }
        Thread.yield()
    }

    private inline fun forEachCandidateChunk(run: MigrationRun, action: (List<ClusterWorkoutCandidateDto>) -> Unit) {
        val all = WorkoutClusterMigrationSeedLoader.collectCandidates(run.workoutRepo)
        var processed = 0
        all.chunked(run.batchSize).forEach { chunk ->
            repeat(chunk.size) {
                if (++processed % PROGRESS_STRIDE == 0 || processed == all.size) {
                    run.listener?.onPhase2Progress(processed, all.size)
                }
            }
            action(chunk)
        }
    }

    private fun upsertCluster(list: MutableList<WorkoutCluster>, cluster: WorkoutCluster) {
        val idx = list.indexOfFirst { it.id == cluster.id }
        if (idx != -1) list[idx] = cluster else list.add(cluster)
    }
}
