/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 * GPL v3 or later. See https://www.gnu.org/licenses/gpl-3.0
 */

package com.atrainingtracker.trainingtracker.database

import android.content.Context
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.util.StreamSummaryCalculator
import com.google.android.gms.maps.model.LatLng

internal data class MigrationSpatialSeed(
    val start: LatLng, val end: LatLng, val apex: LatLng, val distance: Double,
    val bounds: WorkoutBoundsDto, val sportId: Long, val sportType: BSportType,
    val isDefault: Boolean, val normalizedName: String?, val seedName: String,
    val rawPolyline: String? = null, val polyline: List<LatLng>? = null,
    val minAltPos: LatLng? = null, val maxAltPos: LatLng? = null,
    val minAltVal: Double? = null, val maxAltVal: Double? = null,
    val incrementHitCount: Boolean = true
)

/**
 * Lock-free, transaction-free reader and spatial-seed loader supporting
 * [WorkoutClusterHistoryMigrator] (`REQ-STB-062.1`–`.3`).
 */
internal object WorkoutClusterMigrationSeedLoader {
    internal const val MIN_CLUSTER_DISTANCE_M = 100.0
    private const val SEED_PREFIX_LEN = 10

    fun hasPendingHistoryMigration(context: Context, engine: WorkoutClusterEngine): Boolean {
        val existingIds = engine.getAllClustersSync().mapTo(HashSet()) { it.id }
        val pendingRoute = ClusterPersistencePorts.resolveRoutesPort(context).getAllRoutesFromDb().any {
            it.path.size >= 2 && (it.summary.clusterId <= 0L || it.summary.clusterId !in existingIds)
        }
        if (pendingRoute) return true
        val repo = ClusterWorkoutDataPortRegistry.resolve(context)
        val distEligible = collectCandidates(repo).filter { it.distance > MIN_CLUSTER_DISTANCE_M }
        val cids = if (distEligible.isEmpty()) emptyMap() else loadClusterIds(repo, distEligible)
        val unclustered = distEligible.filter {
            val cid = cids[it.workoutId] ?: -1L
            cid <= 0L || cid !in existingIds
        }
        return unclustered.chunked(WorkoutClusterHistoryMigrator.MIGRATION_BATCH_SIZE).any { chunk ->
            val batched = (repo as? BatchedClusterWorkoutDataPort)
                ?.getClusterExtremaPositionsForWorkouts(chunk.map { it.workoutId })
            chunk.any { readExtrema(repo, it.workoutId, batched, includeAlt = false) != null }
        }
    }

    fun prepareRouteSeed(context: Context, route: RouteWithPath): MigrationSpatialSeed? {
        if (route.path.size < 2) return null
        val pts = route.path.map { it.latLng }
        val bounds = WorkoutBoundsDto(
            pts.minOf { it.latitude }, pts.minOf { it.longitude },
            pts.maxOf { it.latitude }, pts.maxOf { it.longitude }
        )
        val sportId = SportTypeDatabaseManager.getSportTypeId(route.summary.bSportType)
        val norm = WorkoutClusterEngine.stripHitCount(route.summary.name).trim().ifBlank { null }
        return MigrationSpatialSeed(
            pts.first(), pts.last(), WorkoutClusterEngine.findApexFromPoints(pts.first(), pts, pts.last()),
            route.summary.distance, bounds, sportId,
            ClusterPersistencePorts.resolveSportTypePort(context).getBSportType(sportId),
            isDefault = false, normalizedName = norm, seedName = norm ?: "", polyline = pts, incrementHitCount = false
        )
    }

    fun prepareWorkoutSeeds(
        context: Context,
        engine: WorkoutClusterEngine,
        workoutRepo: ClusterWorkoutDataPort,
        candidates: List<ClusterWorkoutCandidateDto>
    ): List<Pair<Long, MigrationSpatialSeed>> {
        if (candidates.isEmpty()) return emptyList()
        val batched = (workoutRepo as? BatchedClusterWorkoutDataPort)
            ?.getClusterExtremaPositionsForWorkouts(candidates.map { it.workoutId })
        val sportPort = ClusterPersistencePorts.resolveSportTypePort(context)
        return candidates.mapNotNull { c ->
            val wId = c.workoutId
            val ex = readExtrema(workoutRepo, wId, batched, includeAlt = true) ?: return@mapNotNull null
            val hasAlt = ex.minAlt != null && ex.maxAlt != null
            val minA = if (hasAlt) engine.getWorkoutExtremaValueSync(wId, SensorType.ALTITUDE, ExtremaType.MIN)
            else null
            val maxA = if (hasAlt) engine.getWorkoutExtremaValueSync(wId, SensorType.ALTITUDE, ExtremaType.MAX)
            else null
            val rawName = c.workoutName
            val normName = if (!rawName.isNullOrBlank() && rawName != c.fileBaseName) {
                WorkoutClusterEngine.stripHitCount(rawName).trim().ifBlank { null }
            } else null
            val isDefault = normName == null
            val rawPoly = if (c.hasInlineMetadata) c.mapPolyline else workoutRepo.getWorkoutPolyline(wId)
            val bounds = if (c.hasInlineMetadata && c.bounds != null) c.bounds
            else workoutRepo.getWorkoutRouteBounds(wId)
            val seedName = normName ?: resolveSeedName(context, ex.start!!, c.fileBaseName)
            wId to MigrationSpatialSeed(
                ex.start!!, ex.end!!, ex.apex!!, c.distance, bounds, c.sportId,
                sportPort.getBSportType(c.sportId), isDefault, normName, seedName, rawPoly,
                StreamSummaryCalculator.decodePolylineOrNull(rawPoly),
                ex.minAlt, ex.maxAlt, minA, maxA, incrementHitCount = true
            )
        }
    }

    fun collectCandidates(repo: ClusterWorkoutDataPort): List<ClusterWorkoutCandidateDto> =
        ArrayList<ClusterWorkoutCandidateDto>().also { out ->
            repo.forEachWorkoutAscWithProgress { c, _, _ -> out.add(c) }
        }

    fun loadClusterIds(
        repo: ClusterWorkoutDataPort,
        candidates: List<ClusterWorkoutCandidateDto>
    ): Map<Long, Long> = (repo as? BatchedClusterWorkoutDataPort)?.getWorkoutClusterIds(candidates.map { it.workoutId })
        ?: candidates.associate { it.workoutId to repo.getWorkoutClusterId(it.workoutId) }

    private fun readExtrema(
        repo: ClusterWorkoutDataPort, wId: Long,
        batched: Map<Long, WorkoutClusterExtremaPositions>?, includeAlt: Boolean
    ): WorkoutClusterExtremaPositions? {
        if (batched != null) return batched[wId]?.takeIf { it.start != null && it.end != null && it.apex != null }
        val s = repo.getExtremaPosition(wId, SensorType.LATITUDE, ExtremaType.START)
        val e = if (s != null) repo.getExtremaPosition(wId, SensorType.LATITUDE, ExtremaType.END) else null
        val a = if (e != null) repo.getExtremaPosition(wId, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) else null
        return if (s == null || e == null || a == null) null else WorkoutClusterExtremaPositions(
            s, e, a,
            if (includeAlt) repo.getExtremaPosition(wId, SensorType.ALTITUDE, ExtremaType.MIN) else null,
            if (includeAlt) repo.getExtremaPosition(wId, SensorType.ALTITUDE, ExtremaType.MAX) else null
        )
    }

    @Suppress("TooGenericExceptionCaught")
    private fun resolveSeedName(context: Context, start: LatLng, fileBaseName: String?): String {
        val seedName = try {
            val loc = ClusterPersistencePorts.resolveKnownLocationsPort(context).getMyLocation(start)
            WorkoutAutoNamingHelper.generateClusterSeedName(context, loc)
        } catch (_: Exception) { null }
        val fallback = fileBaseName?.take(SEED_PREFIX_LEN) ?: "Workout"
        return seedName ?: context.getString(R.string.cluster_default_name_format, fallback)
    }
}
