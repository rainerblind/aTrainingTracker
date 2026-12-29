/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.atrainingtracker.trainingtracker.database

import android.content.Context
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.google.android.gms.maps.model.LatLng

/**
 * Authoritative single-pass cluster centroid, altitude extrema, bounds, majority sport, and
 * `previewPaths` reconciler backed by `WorkoutSummaries.db` via [ClusterWorkoutDataPort]
 * (`REQ-SET-139`, `ATT-9789`). Resides in `database/` with zero `.ui.*` imports.
 */
internal object WorkoutClusterReconciler {
    const val MAX_PREVIEW_PATHS = 5
    private const val WORKOUT_REPOSITORY_FQCN =
        "com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository"

    data class RecomputeResult(val cluster: WorkoutCluster, val memberCount: Int, val hasSurvivingRows: Boolean)

    private class MemberAccumulator {
        var memberCount = 0; var spatialCount = 0
        var sumStartLat = 0.0; var sumStartLng = 0.0; var sumEndLat = 0.0; var sumEndLng = 0.0
        var sumApexLat = 0.0; var sumApexLng = 0.0
        var minAltCount = 0; var sumMinAltLat = 0.0; var sumMinAltLng = 0.0
        var maxAltCount = 0; var sumMaxAltLat = 0.0; var sumMaxAltLng = 0.0
        var minLat: Double? = null; var maxLat: Double? = null; var minLng: Double? = null; var maxLng: Double? = null
        val distancesDesc = ArrayList<Double>()
        val previews = ArrayList<String>(MAX_PREVIEW_PATHS)
        val sportCounts = HashMap<Long, Int>()
    }

    /** Authoritatively recomputes [cluster] from surviving rows in `WorkoutSummaries.db`. */
    fun recomputeClusterFromMembers(
        context: Context, workoutRepo: ClusterWorkoutDataPort, cluster: WorkoutCluster,
        preserveLifetimeHitCount: Boolean = false, removedCount: Int = 1
    ): RecomputeResult {
        val candidates = ArrayList<ClusterWorkoutCandidateDto>()
        workoutRepo.forEachRemainingWorkoutForClusterDesc(cluster.id) { candidates.add(it) }
        if (candidates.isEmpty()) {
            return buildZeroRowResult(workoutRepo, cluster, preserveLifetimeHitCount, removedCount)
        }
        val allInline = candidates.all { it.hasInlineMetadata }
        val batchedExtrema = if (allInline) {
            resolveBatchedExtrema(context, workoutRepo, candidates.map { it.workoutId })
        } else {
            null
        }
        val acc = MemberAccumulator()
        for (candidate in candidates) {
            accumulateMember(workoutRepo, candidate, batchedExtrema, acc)
        }
        val hit = if (preserveLifetimeHitCount) maxOf(cluster.hitCount, acc.memberCount)
        else maxOf(acc.memberCount, cluster.hitCount - removedCount)
        return RecomputeResult(buildCluster(context, workoutRepo, cluster, acc, hit), acc.memberCount, true)
    }

    /** Reconciles [targetCluster] after assigning [workoutId], preserving `ATT-296` & `TST-SET-026`. */
    fun recomputeTargetCluster(
        context: Context, workoutRepo: ClusterWorkoutDataPort, targetCluster: WorkoutCluster,
        workoutId: Long, isSameCluster: Boolean, skipTargetRecompute: Boolean
    ): WorkoutCluster {
        val poly = workoutRepo.getWorkoutPolyline(workoutId)
        return if (skipTargetRecompute) {
            val rc = workoutRepo.getWorkoutCountForCluster(targetCluster.id)
            val hit = if (rc > 0) rc else targetCluster.hitCount + if (isSameCluster) 0 else 1
            targetCluster.copy(hitCount = hit, previewPaths = prependPreviewPath(targetCluster.previewPaths, poly))
        } else {
            val rec = recomputeClusterFromMembers(context, workoutRepo, targetCluster, true, 0)
            reconcileTargetFromMembers(context, workoutRepo, targetCluster, rec, workoutId, isSameCluster, poly)
        }
    }

    /** Reconciles [currentMatch] on high-confidence live session finish (`REQ-SET-139.2`). */
    fun reconcileLiveFinish(
        context: Context, workoutRepo: ClusterWorkoutDataPort,
        currentMatch: WorkoutCluster, w: ClusterWorkoutSnapshot
    ): WorkoutCluster {
        val rec = recomputeClusterFromMembers(context, workoutRepo, currentMatch, true, 0)
        val start = w.startLatLng; val end = w.endLatLng
        return when {
            rec.memberCount > currentMatch.hitCount -> rec.cluster.copy(hitCount = rec.memberCount)
            start == null || end == null -> currentMatch
            else -> applyLiveFinishSnapshot(workoutRepo, currentMatch, w, start, end, rec.memberCount)
        }
    }

    internal fun replayRefDistance(distancesDesc: List<Double>): Double? {
        if (distancesDesc.isEmpty()) return null
        var ref = distancesDesc.last()
        var count = 1
        for (i in distancesDesc.lastIndex - 1 downTo 0) {
            ref = WorkoutClusterSimilarityMath.computeUpdatedRefDistance(ref, count, distancesDesc[i])
            count++
        }
        return ref
    }

    internal fun prependPreviewPath(existing: List<String>, polyline: String?): List<String> =
        if (polyline.isNullOrEmpty() || existing.contains(polyline)) existing
        else (listOf(polyline) + existing).take(MAX_PREVIEW_PATHS)

    private fun buildCluster(
        context: Context, workoutRepo: ClusterWorkoutDataPort,
        cluster: WorkoutCluster, acc: MemberAccumulator, hitCount: Int
    ): WorkoutCluster {
        val sportId = resolveMajoritySportId(acc.sportCounts, workoutRepo, cluster)
        val bSport = SportTypesRepository.getInstance(context).getBSportType(sportId)
        return applySpatialAverages(cluster, acc).copy(
            hitCount = hitCount, refDistance = replayRefDistance(acc.distancesDesc) ?: cluster.refDistance,
            minAltLat = avgOrNull(acc.sumMinAltLat, acc.minAltCount),
            minAltLng = avgOrNull(acc.sumMinAltLng, acc.minAltCount),
            maxAltLat = avgOrNull(acc.sumMaxAltLat, acc.maxAltCount),
            maxAltLng = avgOrNull(acc.sumMaxAltLng, acc.maxAltCount),
            previewPaths = acc.previews, probableSportId = sportId, bSportType = bSport
        )
    }

    private fun applySpatialAverages(cluster: WorkoutCluster, acc: MemberAccumulator): WorkoutCluster =
        if (acc.spatialCount > 0) cluster.copy(
            startLat = acc.sumStartLat / acc.spatialCount, startLng = acc.sumStartLng / acc.spatialCount,
            endLat = acc.sumEndLat / acc.spatialCount, endLng = acc.sumEndLng / acc.spatialCount,
            maxDispLat = acc.sumApexLat / acc.spatialCount, maxDispLng = acc.sumApexLng / acc.spatialCount,
            minLat = acc.minLat, minLng = acc.minLng, maxLat = acc.maxLat, maxLng = acc.maxLng
        ) else cluster

    private fun avgOrNull(sum: Double, count: Int): Double? = if (count > 0) sum / count else null

    private fun reconcileTargetFromMembers(
        context: Context, workoutRepo: ClusterWorkoutDataPort, target: WorkoutCluster,
        rec: RecomputeResult, workoutId: Long, isSameCluster: Boolean, poly: String?
    ): WorkoutCluster {
        val m = rec.memberCount; val h = target.hitCount
        val rc = workoutRepo.getWorkoutCountForCluster(target.id)
        val mergedPreviews = prependPreviewPath(target.previewPaths, poly)
        return when {
            isSameCluster -> {
                val hit = maxOf(h, maxOf(m, rc.coerceAtLeast(0)))
                if (m > 0 && m >= h) rec.cluster.copy(hitCount = hit)
                else target.copy(hitCount = hit, previewPaths = mergedPreviews)
            }
            m > h -> rec.cluster.copy(hitCount = maxOf(m, h + 1))
            else -> {
                val targetHit = maxOf(if (m > 0) m else rc.coerceAtLeast(0), h + 1)
                val added = applyWorkoutFromPort(workoutRepo, target, workoutId)
                val maj = workoutRepo.getMostFrequentSportIdForCluster(target.id)
                val sportId = if (maj > 0L) maj else added.probableSportId
                val bSport = if (sportId != added.probableSportId) {
                    SportTypesRepository.getInstance(context).getBSportType(sportId)
                } else added.bSportType
                added.copy(
                    hitCount = targetHit, previewPaths = mergedPreviews,
                    probableSportId = sportId, bSportType = bSport
                )
            }
        }
    }

    private fun applyLiveFinishSnapshot(
        repo: ClusterWorkoutDataPort, match: WorkoutCluster, w: ClusterWorkoutSnapshot,
        start: LatLng, end: LatLng, memberCount: Int
    ): WorkoutCluster {
        val minAlt = w.minAltitudeLatLng ?: repo.getExtremaPosition(w.id, SensorType.ALTITUDE, ExtremaType.MIN)
        val maxAlt = w.maxAltitudeLatLng ?: repo.getExtremaPosition(w.id, SensorType.ALTITUDE, ExtremaType.MAX)
        val added = match.withAddedWorkout(
            start, end, w.maxDisplacementLatLng ?: end, w.totalDistance,
            w.minLat, w.minLng, w.maxLat, w.maxLng, minAlt, maxAlt
        )
        return if (memberCount == 0) added else {
            val poly = w.mapPolyline.ifEmpty { repo.getWorkoutPolyline(w.id).orEmpty() }
            added.copy(hitCount = match.hitCount + 1, previewPaths = prependPreviewPath(match.previewPaths, poly))
        }
    }

    private fun resolveBatchedExtrema(
        context: Context,
        workoutRepo: ClusterWorkoutDataPort,
        workoutIds: List<Long>
    ): Map<Long, WorkoutClusterExtremaPositions>? = when {
        workoutRepo is BatchedClusterWorkoutDataPort ->
            workoutRepo.getClusterExtremaPositionsForWorkouts(workoutIds)
        workoutRepo.javaClass.name == WORKOUT_REPOSITORY_FQCN ->
            SummariesManagerClusterWorkoutDataPort(context).getClusterExtremaPositionsForWorkouts(workoutIds)
        else -> null
    }

    private fun accumulateMember(
        repo: ClusterWorkoutDataPort,
        c: ClusterWorkoutCandidateDto,
        batchedExtrema: Map<Long, WorkoutClusterExtremaPositions>?,
        acc: MemberAccumulator
    ) {
        acc.memberCount++
        if (c.sportId > 0L) acc.sportCounts[c.sportId] = (acc.sportCounts[c.sportId] ?: 0) + 1
        if (c.distance.isFinite() && c.distance > 0.0) acc.distancesDesc.add(c.distance)
        val poly = if (c.hasInlineMetadata) c.mapPolyline else repo.getWorkoutPolyline(c.workoutId)
        if (!poly.isNullOrEmpty() && acc.previews.size < MAX_PREVIEW_PATHS && !acc.previews.contains(poly)) {
            acc.previews.add(poly)
        }
        val extrema = batchedExtrema?.get(c.workoutId)
        if (batchedExtrema != null) {
            accumulateSpatialFromBatch(extrema, acc)
            accumulateAltitudeAndBoundsFromBatch(extrema, c.bounds ?: WorkoutBoundsDto(null, null, null, null), acc)
        } else {
            accumulateSpatial(repo, c.workoutId, acc)
            accumulateAltitudeAndBounds(repo, c.workoutId, c.bounds, c.hasInlineMetadata, acc)
        }
    }

    private fun accumulateSpatialFromBatch(extrema: WorkoutClusterExtremaPositions?, acc: MemberAccumulator) {
        val start = extrema?.start
        val end = extrema?.end
        if (start != null && end != null) {
            val apex = extrema.apex ?: end
            acc.sumStartLat += start.latitude; acc.sumStartLng += start.longitude
            acc.sumEndLat += end.latitude; acc.sumEndLng += end.longitude
            acc.sumApexLat += apex.latitude; acc.sumApexLng += apex.longitude; acc.spatialCount++
        }
    }

    private fun accumulateAltitudeAndBoundsFromBatch(
        extrema: WorkoutClusterExtremaPositions?,
        b: WorkoutBoundsDto,
        acc: MemberAccumulator
    ) {
        extrema?.minAlt?.let { acc.sumMinAltLat += it.latitude; acc.sumMinAltLng += it.longitude; acc.minAltCount++ }
        extrema?.maxAlt?.let { acc.sumMaxAltLat += it.latitude; acc.sumMaxAltLng += it.longitude; acc.maxAltCount++ }
        acc.minLat = mergeBound(acc.minLat, b.minLat, ::minOf)
        acc.maxLat = mergeBound(acc.maxLat, b.maxLat, ::maxOf)
        acc.minLng = mergeBound(acc.minLng, b.minLng, ::minOf)
        acc.maxLng = mergeBound(acc.maxLng, b.maxLng, ::maxOf)
    }

    private fun accumulateSpatial(repo: ClusterWorkoutDataPort, wId: Long, acc: MemberAccumulator) {
        val start = repo.getExtremaPosition(wId, SensorType.LATITUDE, ExtremaType.START)
        val end = repo.getExtremaPosition(wId, SensorType.LATITUDE, ExtremaType.END)
        if (start != null && end != null) {
            val apex = repo.getExtremaPosition(wId, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) ?: end
            acc.sumStartLat += start.latitude; acc.sumStartLng += start.longitude
            acc.sumEndLat += end.latitude; acc.sumEndLng += end.longitude
            acc.sumApexLat += apex.latitude; acc.sumApexLng += apex.longitude; acc.spatialCount++
        }
    }

    private fun accumulateAltitudeAndBounds(
        repo: ClusterWorkoutDataPort,
        wId: Long,
        inlineBounds: WorkoutBoundsDto?,
        hasInlineMetadata: Boolean,
        acc: MemberAccumulator
    ) {
        repo.getExtremaPosition(wId, SensorType.ALTITUDE, ExtremaType.MIN)?.let {
            acc.sumMinAltLat += it.latitude; acc.sumMinAltLng += it.longitude; acc.minAltCount++
        }
        repo.getExtremaPosition(wId, SensorType.ALTITUDE, ExtremaType.MAX)?.let {
            acc.sumMaxAltLat += it.latitude; acc.sumMaxAltLng += it.longitude; acc.maxAltCount++
        }
        val b = if (hasInlineMetadata && inlineBounds != null) inlineBounds else repo.getWorkoutRouteBounds(wId)
        acc.minLat = mergeBound(acc.minLat, b.minLat, ::minOf)
        acc.maxLat = mergeBound(acc.maxLat, b.maxLat, ::maxOf)
        acc.minLng = mergeBound(acc.minLng, b.minLng, ::minOf)
        acc.maxLng = mergeBound(acc.maxLng, b.maxLng, ::maxOf)
    }

    private fun mergeBound(cur: Double?, next: Double?, op: (Double, Double) -> Double): Double? =
        if (next == null) cur else if (cur == null) next else op(cur, next)

    private fun buildZeroRowResult(
        repo: ClusterWorkoutDataPort, cluster: WorkoutCluster, preserveLifetimeHitCount: Boolean, removedCount: Int
    ): RecomputeResult {
        val rc = repo.getWorkoutCountForCluster(cluster.id)
        val updated = when {
            rc == 0 -> cluster.copy(hitCount = 0, previewPaths = emptyList())
            rc > 0 -> cluster.copy(hitCount = if (preserveLifetimeHitCount) maxOf(cluster.hitCount, rc) else rc)
            else -> {
                val hit = (cluster.hitCount - removedCount).coerceAtLeast(0)
                cluster.copy(hitCount = hit, previewPaths = if (hit == 0) emptyList() else cluster.previewPaths)
            }
        }
        return RecomputeResult(updated, memberCount = 0, hasSurvivingRows = false)
    }

    private fun resolveMajoritySportId(
        sportCounts: Map<Long, Int>, repo: ClusterWorkoutDataPort, cluster: WorkoutCluster
    ): Long = sportCounts.maxByOrNull { it.value }?.key?.takeIf { it > 0L }
        ?: repo.getMostFrequentSportIdForCluster(cluster.id).takeIf { it > 0L }
        ?: cluster.probableSportId

    private fun applyWorkoutFromPort(repo: ClusterWorkoutDataPort, cluster: WorkoutCluster, wId: Long): WorkoutCluster {
        val start = repo.getExtremaPosition(wId, SensorType.LATITUDE, ExtremaType.START)
        val end = repo.getExtremaPosition(wId, SensorType.LATITUDE, ExtremaType.END)
        val dist = repo.getWorkoutDistance(wId)
        return if (start == null || end == null || dist == null) cluster else {
            val apex = repo.getExtremaPosition(wId, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) ?: end
            val b = repo.getWorkoutRouteBounds(wId)
            cluster.withAddedWorkout(
                start, end, apex, dist, b.minLat, b.minLng, b.maxLat, b.maxLng,
                repo.getExtremaPosition(wId, SensorType.ALTITUDE, ExtremaType.MIN),
                repo.getExtremaPosition(wId, SensorType.ALTITUDE, ExtremaType.MAX)
            )
        }
    }
}
