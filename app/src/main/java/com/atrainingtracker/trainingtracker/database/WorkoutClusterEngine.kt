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
 */

package com.atrainingtracker.trainingtracker.database

import android.content.Context
import android.util.Log
import com.atrainingtracker.trainingtracker.routes.AndroidGeoDistance
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.util.safeEnumValueOf
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.repositories.KnownLocationsRepository
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.util.StreamSummaryCalculator
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.PolyUtil

/**
 * The core logic engine for discovery and management of recurring route families (Workout Clusters).
 *
 * This engine implements the spatial fingerprinting algorithm used to group similar workouts
 * together. It maintains the "Favorite Tracks" knowledge base by:
 * 1. **Similarity Scoring**: Calculating a weighted mathematical score based on Start, End, Apex, and Distance.
 * 2. **Sport-Aware Grouping**: Optionally isolating different activities (e.g., Run vs. Bike) on the same path.
 * 3. **Identity Learning**: Reactively updating cluster centroids and probable sport/names from user feedback.
 *
 * Architectural Role: Business logic layer for spatial pattern recognition.
 * Threading: Operations should be executed on background threads due to database intensity.
 */
class WorkoutClusterEngine private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val clusterRepo get() = WorkoutClusterRepository.getInstance(appContext)
    private val previewStationCache = ClusterPreviewStationCache()
    private val dbManager = object {
        fun getAllClusters(): List<WorkoutCluster> = clusterRepo.getAllClustersSync()
        fun getClusterById(id: Long): WorkoutCluster? = clusterRepo.getClusterByIdSync(id)
        fun getClusterByName(name: String): WorkoutCluster? = clusterRepo.getClusterByName(name)
        fun insertCluster(cluster: WorkoutCluster): Long = clusterRepo.insertCluster(cluster).also { id -> if (id > 0L) previewStationCache.invalidateCluster(id) }
        fun updateCluster(cluster: WorkoutCluster) { clusterRepo.updateClusterSync(cluster); previewStationCache.invalidateCluster(cluster.id) }
        fun deleteCluster(id: Long) { clusterRepo.deleteClusterSync(id); previewStationCache.invalidateCluster(id) }
        fun deleteAllClusters() { clusterRepo.deleteAllClustersSync(); previewStationCache.invalidateAll() }
        fun isNameTaken(name: String, excludeId: Long = -1): Boolean = clusterRepo.isNameTaken(name, excludeId)
    }
    internal val clusterLock = Any()

    /** Invalidates cached decoded corridor stations for [clusterId] or all clusters (`REQ-MIG-062.2`). */
    fun invalidatePreviewStationCache(clusterId: Long? = null) {
        if (clusterId == null) previewStationCache.invalidateAll() else previewStationCache.invalidateCluster(clusterId)
    }

    companion object {
        private const val TAG = "WorkoutClusterEngine"
        private val DEBUG = TrainingApplication.getDebug(true)
        const val MIN_VERTICAL_RELIEF_M = WorkoutClusterSimilarityMath.MIN_VERTICAL_RELIEF_M

        @Volatile
        private var instance: WorkoutClusterEngine? = null

        @JvmStatic
        fun getInstance(context: Context): WorkoutClusterEngine {
            return instance ?: synchronized(this) {
                instance ?: WorkoutClusterEngine(context.applicationContext).also { instance = it }
            }
        }

        @androidx.annotation.VisibleForTesting
        fun resetForTesting(newInstance: WorkoutClusterEngine? = null) {
            instance?.invalidatePreviewStationCache()
            instance = newInstance
        }

        internal fun invalidatePreviewStationCacheIfInitialized(clusterId: Long? = null) {
            instance?.invalidatePreviewStationCache(clusterId)
        }

        /**
         * Formats the user-facing workout name derived from a WorkoutCluster (REQ-SET-066, REQ-SET-067, ATT-785, ATT-714).
         *
         * If [hasCounter] is false or [hitCount] <= 1, returns the clean [clusterName] without any numerical suffix.
         * If [hasCounter] is true and [hitCount] >= 2, formats the name with the localized cluster_autoname_format (e.g., "%s #%d").
         *
         * @param context Application context for string resource resolution.
         * @param clusterName Base name of the workout cluster.
         * @param hitCount 1-based sequential display count of the workout within this cluster.
         * @param hasCounter Whether the cluster has sequential numbering enabled (defaults to true).
         * @return Formatted workout name string.
         */
        @JvmStatic
        @JvmOverloads
        fun formatClusterWorkoutName(
            context: Context,
            clusterName: String,
            hitCount: Int,
            hasCounter: Boolean = true
        ): String {
            val cleanName = clusterName.trim()
            return if (!hasCounter || hitCount <= 1) {
                cleanName
            } else {
                context.getString(R.string.cluster_autoname_format, cleanName, hitCount)
            }
        }

        /**
         * Resolves a collision-free cluster name from trimmed [baseName] using [isTaken] (REQ-PER-041).
         */
        internal fun resolveUniqueClusterName(
            baseName: String,
            isTaken: (String) -> Boolean
        ): String {
            val cleanBase = baseName.trim()
            if (cleanBase.isEmpty()) return ""
            var candidate = cleanBase
            var counter = 2
            while (isTaken(candidate)) {
                candidate = "$cleanBase var $counter"
                counter++
            }
            return candidate
        }

        @JvmStatic
        fun stripHitCount(name: String): String = name.replace(Regex(" #\\d+$"), "").trim()

        fun distanceBetween(p1: LatLng, p2: LatLng): Float {
            return AndroidGeoDistance.ellipsoidalDistanceMeters(
                p1.latitude, p1.longitude,
                p2.latitude, p2.longitude
            ).toFloat()
        }
    }

    fun distanceBetween(p1: LatLng, p2: LatLng): Float = Companion.distanceBetween(p1, p2)

    /**
     * Finds the best matching WorkoutCluster candidate evaluating against a set of candidate sport types (ATT-773, REQ-SET-064)
     * and optional 3D altitude extrema coordinates (ATT-502, REQ-SET-065).
     * Lossless candidate evaluation ensures 100% parity with scoreClusters() and prevents false-negative pruning (ATT-1133, REQ-MIG-029).
     */
    @JvmOverloads
    fun suggestCluster(
        start: LatLng, end: LatLng, apex: LatLng, distance: Double,
        workoutName: String? = null, candidateSportTypes: Set<BSportType>,
        minAltPos: LatLng? = null, maxAltPos: LatLng? = null,
        cachedClusters: List<WorkoutCluster>? = null,
        scoreThreshold: Double = runCatching { TrainingApplication.getClusterScoreThreshold().toDouble() }.getOrDefault(1.2),
        workoutPolyline: List<LatLng>? = null, minAltValue: Double? = null, maxAltValue: Double? = null
    ): WorkoutCluster? {
        val allClusters = cachedClusters ?: dbManager.getAllClusters()
        if (DEBUG) Log.d(TAG, "Evaluating ${allClusters.size} clusters for shape [start=$start, dist=$distance, name=$workoutName, sports=$candidateSportTypes, minAlt=$minAltPos, maxAlt=$maxAltPos, threshold=$scoreThreshold, hasPoly=${workoutPolyline != null}]")

        return scoreClusters(
            allClusters, start, end, apex, distance, workoutName, candidateSportTypes,
            minAltPos, maxAltPos, workoutPolyline, minAltValue, maxAltValue
        ).firstOrNull { it.second < scoreThreshold }?.first
    }

    /** Backward-compatible overload for single sport type. */
    @JvmOverloads
    fun suggestCluster(
        start: LatLng, end: LatLng, apex: LatLng, distance: Double,
        workoutName: String? = null, workoutSportType: BSportType = BSportType.UNKNOWN,
        minAltPos: LatLng? = null, maxAltPos: LatLng? = null,
        cachedClusters: List<WorkoutCluster>? = null,
        scoreThreshold: Double = runCatching { TrainingApplication.getClusterScoreThreshold().toDouble() }.getOrDefault(1.2),
        workoutPolyline: List<LatLng>? = null, minAltValue: Double? = null, maxAltValue: Double? = null
    ): WorkoutCluster? {
        val candidateSports = if (workoutSportType != BSportType.UNKNOWN) setOf(workoutSportType) else emptySet()
        return suggestCluster(
            start, end, apex, distance, workoutName, candidateSports,
            minAltPos, maxAltPos, cachedClusters, scoreThreshold, workoutPolyline, minAltValue, maxAltValue
        )
    }

    /**
     * Records user feedback (name/sport edit) or route seeding to update or create clusters.
     */
    @JvmOverloads
    fun learnFromWorkout(
        start: LatLng, end: LatLng, apex: LatLng, distance: Double,
        userSpecifiedName: String, userSportId: Long, clusterIdOverride: Long = -1,
        minLat: Double? = null, minLng: Double? = null, maxLat: Double? = null, maxLng: Double? = null,
        minAltPos: LatLng? = null, maxAltPos: LatLng? = null,
        cachedClusters: MutableList<WorkoutCluster>? = null,
        minAltValue: Double? = null, maxAltValue: Double? = null, workoutPolyline: List<LatLng>? = null
    ): Long {
        synchronized(clusterLock) {
            val workoutSportType = SportTypesRepository.getInstance(appContext).getBSportType(userSportId)
            val normalizedInputName = stripHitCount(userSpecifiedName).trim()
            val existingMatch = if (clusterIdOverride != -1L) {
                cachedClusters?.find { it.id == clusterIdOverride } ?: dbManager.getClusterById(clusterIdOverride)
            } else {
                (suggestCluster(
                    start, end, apex, distance, userSpecifiedName,
                    workoutSportType, minAltPos, maxAltPos, cachedClusters,
                    workoutPolyline = workoutPolyline, minAltValue = minAltValue, maxAltValue = maxAltValue
                )
                    ?: cachedClusters?.find { it.name.trim() == normalizedInputName }
                    ?: dbManager.getClusterByName(normalizedInputName))
            }

        return if (existingMatch != null) {
            val uniqueName = if (clusterIdOverride != -1L && !isDefaultName(existingMatch.name)) {
                existingMatch.name.trim()
            } else {
                if (existingMatch.name == normalizedInputName) normalizedInputName
                else findUniqueClusterName(normalizedInputName, existingMatch.id, cachedClusters)
            }

            val updatedCluster = existingMatch.withAddedWorkout(
                start = start,
                end = end,
                apex = apex,
                distance = distance,
                minLat = minLat,
                minLng = minLng,
                maxLat = maxLat,
                maxLng = maxLng,
                minAltPos = minAltPos,
                maxAltPos = maxAltPos
            ).copy(
                name = uniqueName,
                probableSportId = userSportId,
                bSportType = SportTypesRepository.getInstance(appContext).getBSportType(userSportId)
            )
            dbManager.updateCluster(updatedCluster)
            if (cachedClusters != null) {
                val idx = cachedClusters.indexOfFirst { it.id == updatedCluster.id }
                if (idx != -1) cachedClusters[idx] = updatedCluster else cachedClusters.add(updatedCluster)
            }
            ensureStartingLocationAnchor(start)
            updatedCluster.id
        } else {
            val baseNewName = stripHitCount(userSpecifiedName).trim()
                .ifEmpty { appContext.getString(R.string.cluster_default_name_format, "Workout") }
            val uniqueName = findUniqueClusterName(baseNewName, -1, cachedClusters)
            val newCluster = WorkoutCluster(
                name = uniqueName,
                probableSportId = userSportId,
                startLat = start.latitude,
                startLng = start.longitude,
                endLat = end.latitude,
                endLng = end.longitude,
                maxDispLat = apex.latitude,
                maxDispLng = apex.longitude,
                refDistance = distance,
                hitCount = 0,
                bSportType = SportTypesRepository.getInstance(appContext).getBSportType(userSportId),
                // ATT-371: Initialize bounds
                minLat = minLat, minLng = minLng, maxLat = maxLat, maxLng = maxLng,
                // ATT-502
                minAltLat = minAltPos?.latitude,
                minAltLng = minAltPos?.longitude,
                maxAltLat = maxAltPos?.latitude,
                maxAltLng = maxAltPos?.longitude
            )
            val insertedId = dbManager.insertCluster(newCluster)
            if (cachedClusters != null) {
                cachedClusters.add(newCluster.copy(id = insertedId))
            }
            ensureStartingLocationAnchor(start)
            insertedId
        }
        }
    }

    /**
     * Mandatory starting location invariant (REQ-UI-186, ATT-1402):
     * Guarantees that every route cluster originates at a recognized KnownLocation in StartLocation2Altitude.db.
     * If no location exists within the geofence radius of [start], automatically seeds a new location.
     */
    fun ensureStartingLocationAnchor(start: LatLng) {
        val knownLocManager = KnownLocationsRepository.getInstance(appContext)
        if (knownLocManager.getMyLocation(start) == null) {
            knownLocManager.recordWorkoutStart(start, null)
        }
    }

    /**
     * Identifies the coordinate among the given points that defines the route's spatial apex (REQ-SET-063, REQ-SET-097).
     *
     * - For point-to-point routes (end != null and distanceBetween(start, end) >= 150m):
     *   Maximizes the bipolar product P(p) = d(start, p) * d(p, end) (REQ-SET-097.1, ATT-6686).
     *   At both endpoints (p = start or p = end), the product is 0, mathematically preventing
     *   longitudinal overshoots from winning. On straight A->B routes it peaks at the exact
     *   midpoint (D/2), and on curved detours it peaks at the true detour apex.
     * - For closed-loop routes (end == null or distanceBetween(start, end) < 150m):
     *   Maximizes geodesic distance from start alone (since for closed loops A ≈ B,
     *   d(start, P) + d(P, end) ≡ 2 * d(start, P)), preserving legacy behavior 100%.
     */
    @JvmOverloads
    fun findApexFromPoints(start: LatLng, points: List<LatLng>, end: LatLng? = null): LatLng {
        if (points.isEmpty()) return start
        if (points.size == 1) return points.first()

        val directEndDist = if (end != null) distanceBetween(start, end) else 0f
        val isPointToPoint = end != null && directEndDist >= 150f

        if (!isPointToPoint) {
            // Legacy closed loop or unconstrained: maximize distance from start
            var maxDist = -1.0
            var apex = points.first()
            for (pt in points) {
                val d = distanceBetween(start, pt).toDouble()
                if (d > maxDist) {
                    maxDist = d
                    apex = pt
                }
            }
            return apex
        }

        // Point-to-point (A -> B) route: evaluate bipolar distance product d(start, P) * d(P, end)
        var maxBipolarProduct = -1.0
        var bipolarApex = points.first()
        for (pt in points) {
            val dStart = distanceBetween(start, pt).toDouble()
            val dEnd = distanceBetween(end, pt).toDouble()
            val product = dStart * dEnd
            if (product > maxBipolarProduct) {
                maxBipolarProduct = product
                bipolarApex = pt
            }
        }

        return bipolarApex
    }

    fun onWorkoutFinished(context: Context, w: ClusterWorkoutSnapshot) {
        synchronized(clusterLock) {
            // REQ-MIG-025: Strictly respect unclustered status and never auto-create fallback clusters
            if (w.clusterId == -1L) return
            if (w.startLatLng == null || w.endLatLng == null) return // Ignore non-spatial
            
            val currentMatch = dbManager.getClusterById(w.clusterId) ?: return
            val apex = w.maxDisplacementLatLng ?: w.endLatLng
            val dataPort = ClusterWorkoutDataPortRegistry.resolve(context)
            val minAltPos = w.minAltitudeLatLng ?: dataPort.getExtremaPosition(w.id, SensorType.ALTITUDE, ExtremaType.MIN)
            val maxAltPos = w.maxAltitudeLatLng ?: dataPort.getExtremaPosition(w.id, SensorType.ALTITUDE, ExtremaType.MAX)

            val updated = currentMatch.withAddedWorkout(
                start = w.startLatLng,
                end = w.endLatLng,
                apex = apex,
                distance = w.totalDistance,
                minLat = w.minLat,
                minLng = w.minLng,
                maxLat = w.maxLat,
                maxLng = w.maxLng,
                minAltPos = minAltPos,
                maxAltPos = maxAltPos
            )
            dbManager.updateCluster(updated)
        }
    }

    /**
     * O(1) Surgical removal of a workout's influence from its cluster (ATT-354).
     */
    fun onWorkoutDeleted(context: Context, w: ClusterWorkoutSnapshot) {
        synchronized(clusterLock) {
            val clusterId = w.clusterId
            if (clusterId == -1L) return
            
            val cluster = dbManager.getClusterById(clusterId) ?: return
            
            val wApex = w.maxDisplacementLatLng ?: w.endLatLng ?: w.startLatLng
            val updated = cluster.withRemovedWorkout(
                start = w.startLatLng,
                end = w.endLatLng,
                apex = wApex,
                distance = w.totalDistance,
                minAltPos = w.minAltitudeLatLng,
                maxAltPos = w.maxAltitudeLatLng,
                decrementHitCount = true
            )
            if (cluster.hitCount <= 1) {
                dbManager.updateCluster(updated)
                return
            }

            val isAnchor = w.minLat == cluster.minLat || w.maxLat == cluster.maxLat ||
                           w.minLng == cluster.minLng || w.maxLng == cluster.maxLng

            if (isAnchor) {
                Log.i(TAG, "Surgical Recalc: Deleting spatial anchor ${w.id} from cluster ${cluster.name}. Recalculating family envelope.")
                recalculateClusterAnchors(context, updated)
            } else {
                dbManager.updateCluster(updated)
            }
        }
    }

    /**
     * Re-evaluates cluster metadata when a workout's sport changes (ATT-354).
     */
    fun onWorkoutSportChanged(newW: ClusterWorkoutSnapshot, oldW: ClusterWorkoutSnapshot) {
        // Since sport is part of the majority re-evaluation, we just process the new state.
        // The old state's influence on centroids is already handled by standard moving average update in finished logic.
        onWorkoutFinished(appContext, newW)
    }

    /**
     * Surgically recalculates the spatial anchors (Bounds) for a single cluster (ATT-354/371).
     */
    fun recalculateClusterAnchors(context: Context, cluster: WorkoutCluster) {
        synchronized(clusterLock) {
            val workoutRepo = ClusterWorkoutDataPortRegistry.resolve(context)
            var minLat = 90.0; var maxLat = -90.0; var minLng = 180.0; var maxLng = -180.0
            var hasPoints = false

            workoutRepo.forEachWorkoutBoundsForCluster(cluster.id) { bounds ->
                val wMinLat = bounds.minLat
                val wMinLng = bounds.minLng
                val wMaxLat = bounds.maxLat
                val wMaxLng = bounds.maxLng

                if (wMinLat != null && wMinLat < minLat) minLat = wMinLat
                if (wMaxLat != null && wMaxLat > maxLat) maxLat = wMaxLat
                if (wMinLng != null && wMinLng < minLng) minLng = wMinLng
                if (wMaxLng != null && wMaxLng > maxLng) maxLng = wMaxLng
                if (wMinLat != null) hasPoints = true
            }

            val refreshed = cluster.copy(
                minLat = if (hasPoints) minLat else null,
                minLng = if (hasPoints) minLng else null,
                maxLat = if (hasPoints) maxLat else null,
                maxLng = if (hasPoints) maxLng else null
            )
            dbManager.updateCluster(refreshed)
            
            val mostFrequentSport = workoutRepo.getMostFrequentSportIdForCluster(refreshed.id)
            if (mostFrequentSport != -1L) {
                val bSport = SportTypesRepository.getInstance(context).getBSportType(mostFrequentSport)
                dbManager.updateCluster(refreshed.copy(probableSportId = mostFrequentSport, bSportType = bSport))
            }
        }
    }

    /**
     * One-time self-healing migration to recompute non-degenerate apex coordinates
     * for existing point-to-point (A->B) routes and update cluster centroids (REQ-DAT-039, ATT-6319, ATT-6686).
     *
     * @return Number of healed workout apex records.
     */
    fun healLegacyPointToPointApexes(context: Context): Int {
        return synchronized(clusterLock) {
            val workoutRepo = ClusterWorkoutDataPortRegistry.resolve(context)
            val affectedClusterIds = mutableSetOf<Long>()
            var healedCount = 0

            try {
                workoutRepo.forEachWorkoutPolylineCandidate { candidate ->
                    val workoutId = candidate.workoutId
                    val clusterId = candidate.clusterId
                    val polyline = candidate.polyline ?: return@forEachWorkoutPolylineCandidate

                    val start = workoutRepo.getExtremaPosition(workoutId, SensorType.LATITUDE, ExtremaType.START) ?: return@forEachWorkoutPolylineCandidate
                    val end = workoutRepo.getExtremaPosition(workoutId, SensorType.LATITUDE, ExtremaType.END) ?: return@forEachWorkoutPolylineCandidate

                    val directDist = distanceBetween(start, end)
                    // REQ-DAT-039.5: Preserve closed-loop routes (< 150m) 100%
                    if (directDist < 150f) return@forEachWorkoutPolylineCandidate

                    val recordedApex = workoutRepo.getExtremaPosition(workoutId, SensorType.LINE_DISTANCE_m, ExtremaType.MAX)

                    // A->B workout: evaluate bipolar product true apex without premature distance-to-end skip filter (ATT-6686)
                    val points = PolyUtil.decode(polyline)
                    if (points.isNotEmpty()) {
                        val trueApex = findApexFromPoints(start, points, end)
                        val trueDisp = distanceBetween(start, trueApex).toDouble()

                        if (recordedApex == null || distanceBetween(recordedApex, trueApex) > 25f) {
                            workoutRepo.updateExtremaValue(
                                workoutId,
                                SensorType.LINE_DISTANCE_m,
                                ExtremaType.MAX,
                                trueDisp,
                                trueApex
                            )
                            healedCount++
                            if (clusterId > 0L) {
                                affectedClusterIds.add(clusterId)
                            }
                        }
                    }
                }

                // Recalculate centroids for all affected clusters
                for (clusterId in affectedClusterIds) {
                    val cluster = dbManager.getClusterById(clusterId) ?: continue
                    var count = 0
                    var sumStartLat = 0.0
                    var sumStartLng = 0.0
                    var sumEndLat = 0.0
                    var sumEndLng = 0.0
                    var sumApexLat = 0.0
                    var sumApexLng = 0.0
                    var sumDist = 0.0

                    workoutRepo.forEachWorkoutDistanceCandidateForCluster(clusterId) { candidate ->
                        val wId = candidate.workoutId
                        val dist = candidate.distance
                        val s = workoutRepo.getExtremaPosition(wId, SensorType.LATITUDE, ExtremaType.START)
                        val e = workoutRepo.getExtremaPosition(wId, SensorType.LATITUDE, ExtremaType.END)
                        val a = workoutRepo.getExtremaPosition(wId, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) ?: e
                        if (s != null && e != null && a != null) {
                            sumStartLat += s.latitude
                            sumStartLng += s.longitude
                            sumEndLat += e.latitude
                            sumEndLng += e.longitude
                            sumApexLat += a.latitude
                            sumApexLng += a.longitude
                            sumDist += dist
                            count++
                        }
                    }

                    if (count > 0) {
                        val updatedCluster = cluster.copy(
                            startLat = sumStartLat / count,
                            startLng = sumStartLng / count,
                            endLat = sumEndLat / count,
                            endLng = sumEndLng / count,
                            maxDispLat = sumApexLat / count,
                            maxDispLng = sumApexLng / count,
                            refDistance = sumDist / count
                        )
                        dbManager.updateCluster(updatedCluster)
                    }
                }
            } catch (e: Exception) {
                Log.e("WorkoutClusterEngine", "Failed to heal legacy point-to-point apexes", e)
            }
            healedCount
        }
    }

    /**
     * Non-destructive enrichment of all existing clusters with full spatial bounds (ATT-371).
     */
    fun enrichAllClusterMetadata(context: Context, listener: ClusterMigrationListener? = null) {
        synchronized(clusterLock) {
            val clusters = dbManager.getAllClusters()
            clusters.forEachIndexed { index, cluster ->
                listener?.onPhase2Progress(index + 1, clusters.size)
                recalculateClusterAnchors(context, cluster)
            }
        }
    }

    /**
     * Updates a linked cluster's name from a route rename after trimming and uniqueness checks (REQ-PER-041.1).
     */
    fun syncRouteNameChange(clusterId: Long, newName: String) {
        val trimmedName = newName.trim()
        if (clusterId == -1L || trimmedName.isEmpty()) return
        synchronized(clusterLock) {
            val match = dbManager.getClusterById(clusterId)
            if (match != null) {
                val uniqueName = findUniqueClusterName(trimmedName, match.id)
                if (uniqueName.isNotEmpty()) {
                    dbManager.updateCluster(match.copy(name = uniqueName))
                }
            }
        }
    }

    fun learnFromRoute(route: RouteWithPath): Long {
        synchronized(clusterLock) {
            val path = route.path
            if (path.size < 2) return -1L
            val start = path.first().latLng
            val end = path.last().latLng
            val distance = route.summary.distance
            
            var minLat = 90.0; var maxLat = -90.0; var minLng = 180.0; var maxLng = -180.0
            val pathPoints = path.map { it.latLng }
            val apex = findApexFromPoints(start, pathPoints, end)
            path.forEach { point ->
                val lat = point.latLng.latitude
                val lon = point.latLng.longitude
                if (lat < minLat) minLat = lat
                if (lat > maxLat) maxLat = lat
                if (lon < minLng) minLng = lon
                if (lon > maxLng) maxLng = lon
            }
            val sportId = SportTypesRepository.getSportTypeId(route.summary.bSportType)
            return learnFromWorkout(
                start, end, apex, distance, route.summary.name, sportId,
                minLat = minLat, minLng = minLng, maxLat = maxLat, maxLng = maxLng, workoutPolyline = pathPoints
            )
        }
    }

    /**
     * O(1) Hierarchical sync pass for history (ATT-371/392).
     */
    @JvmOverloads
    fun migrateHistory(context: Context, listener: ClusterMigrationListener? = null) {
        synchronized(clusterLock) {
        val routesRepo = RoutesRepository.getInstance(context)
        val routes = routesRepo.getAllRoutesFromDb()
        
        routesRepo.runInTransaction {
            routes.forEachIndexed { index, routeWithPath ->
                listener?.onPhase1Progress(index + 1, routes.size)
                val clusterId = learnFromRoute(routeWithPath)
                if (clusterId != -1L) {
                    routesRepo.updateRouteSummarySync(routeWithPath.summary.copy(clusterId = clusterId))
                }
            }
        }
        
        // Ensure Phase 1 hits 100% if no routes existed
        if (routes.isEmpty()) {
            listener?.onPhase1Progress(0, 0)
        }

        val workoutRepo = ClusterWorkoutDataPortRegistry.resolve(context)
        val localClusters = dbManager.getAllClusters().toMutableList()

        workoutRepo.runInTransaction {
            clusterRepo.runInTransaction {
                workoutRepo.forEachWorkoutAscWithProgress { candidate, count, total ->
                    if (count % 5 == 0 || count == total) {
                        listener?.onPhase2Progress(count, total)
                    }

                    val workoutId = candidate.workoutId
                    val workoutName = candidate.workoutName
                    val fileBaseName = candidate.fileBaseName
                    val sportId = candidate.sportId
                    val distance = candidate.distance

                    val start = workoutRepo.getExtremaPosition(workoutId, SensorType.LATITUDE, ExtremaType.START)
                    val end = workoutRepo.getExtremaPosition(workoutId, SensorType.LATITUDE, ExtremaType.END)
                    val apex = workoutRepo.getExtremaPosition(workoutId, SensorType.LINE_DISTANCE_m, ExtremaType.MAX)
                    val minAltPos = workoutRepo.getExtremaPosition(workoutId, SensorType.ALTITUDE, ExtremaType.MIN)
                    val maxAltPos = workoutRepo.getExtremaPosition(workoutId, SensorType.ALTITUDE, ExtremaType.MAX)
                    val minAltVal = if (minAltPos != null && maxAltPos != null) {
                        clusterRepo.getWorkoutExtremaValue(workoutId, SensorType.ALTITUDE, ExtremaType.MIN)
                    } else null
                    val maxAltVal = if (minAltPos != null && maxAltPos != null) {
                        clusterRepo.getWorkoutExtremaValue(workoutId, SensorType.ALTITUDE, ExtremaType.MAX)
                    } else null

                    if (start != null && end != null && apex != null && distance > 100.0) {
                        val isDefault = workoutName.isNullOrEmpty() || workoutName == fileBaseName
                        val normalizedName = if (!isDefault) stripHitCount(workoutName) else null
                        val workoutSportType = SportTypesRepository.getInstance(context).getBSportType(sportId)
                        
                        val workoutPolyline = StreamSummaryCalculator.decodePolylineOrNull(
                            workoutRepo.getWorkoutPolyline(workoutId)
                        )
                        val match = suggestCluster(
                            start, end, apex, distance, normalizedName, workoutSportType,
                            minAltPos, maxAltPos, localClusters, workoutPolyline = workoutPolyline,
                            minAltValue = minAltVal, maxAltValue = maxAltVal
                        )
                        val wBounds = workoutRepo.getWorkoutRouteBounds(workoutId)
                        val wMinLat = wBounds.minLat; val wMinLng = wBounds.minLng
                        val wMaxLat = wBounds.maxLat; val wMaxLng = wBounds.maxLng

                        if (match != null) {
                            val rawName = normalizedName ?: match.name
                            val finalName = if (match.name == rawName) rawName else findUniqueClusterName(rawName, match.id, localClusters)
                            val finalSport = if (!isDefault) sportId else match.probableSportId

                            val updated = match.withAddedWorkout(
                                start = start,
                                end = end,
                                apex = apex,
                                distance = distance,
                                minLat = wMinLat,
                                minLng = wMinLng,
                                maxLat = wMaxLat,
                                maxLng = wMaxLng,
                                minAltPos = minAltPos,
                                maxAltPos = maxAltPos
                            ).copy(
                                name = finalName,
                                probableSportId = finalSport,
                                bSportType = SportTypesRepository.getInstance(context).getBSportType(finalSport)
                            )
                            dbManager.updateCluster(updated)
                            assignClusterToWorkout(context, workoutId, updated.id)
                            val refreshed = dbManager.getClusterById(updated.id) ?: updated
                            val idx = localClusters.indexOfFirst { it.id == refreshed.id }
                            if (idx != -1) localClusters[idx] = refreshed else localClusters.add(refreshed)
                        } else {
                            val clusterName = if (!isDefault) {
                                normalizedName!!
                            } else {
                                val seedName = try {
                                    val startLoc = KnownLocationsRepository.getInstance(context).getMyLocation(start)
                                    WorkoutAutoNamingHelper.generateClusterSeedName(context, startLoc)
                                } catch (e: Exception) {
                                    null
                                }
                                seedName ?: context.getString(R.string.cluster_default_name_format, fileBaseName?.take(10) ?: "Workout")
                            }

                            val newId = learnFromWorkout(
                                start, end, apex, distance, clusterName, sportId,
                                minLat = wMinLat, minLng = wMinLng, maxLat = wMaxLat, maxLng = wMaxLng,
                                minAltPos = minAltPos, maxAltPos = maxAltPos,
                                cachedClusters = localClusters,
                                minAltValue = minAltVal, maxAltValue = maxAltVal, workoutPolyline = workoutPolyline
                            )
                            assignClusterToWorkout(context, workoutId, newId)
                            val refreshed = dbManager.getClusterById(newId)
                            if (refreshed != null) {
                                val idx = localClusters.indexOfFirst { it.id == refreshed.id }
                                if (idx != -1) localClusters[idx] = refreshed else localClusters.add(refreshed)
                            }
                        }
                    }
                }
            }
        }
        }
    }

    internal fun findUniqueClusterName(
        baseName: String,
        excludeId: Long = -1,
        cachedClusters: List<WorkoutCluster>? = null
    ): String {
        val isTaken: (String) -> Boolean = if (cachedClusters != null) {
            { name -> cachedClusters.any { it.name.trim() == name && it.id != excludeId } }
        } else {
            { name -> dbManager.isNameTaken(name, excludeId) }
        }
        return resolveUniqueClusterName(baseName, isTaken)
    }

    @JvmOverloads
    fun assignClusterToWorkout(
        context: Context,
        workoutId: Long,
        clusterId: Long,
        forceIdentity: Boolean = false,
        customWorkoutName: String? = null
    ) {
        synchronized(clusterLock) {
            if (clusterId <= 0L) {
                unassignClusterFromWorkout(context, workoutId)
                return
            }
            val workoutRepo = ClusterWorkoutDataPortRegistry.resolve(context)
            val previousClusterId = workoutRepo.getWorkoutClusterId(workoutId)
            val cluster = dbManager.getClusterById(clusterId) ?: return

            // 1. Update WorkoutSummaries first so it remains the authoritative single source of truth
            val values = android.content.ContentValues().apply {
                put("clusterId", clusterId)
                val currentName = workoutRepo.getWorkoutName(workoutId)
                val fileBaseName = workoutRepo.getWorkoutFileBaseName(workoutId)
                if (customWorkoutName != null) {
                    put("exportName", customWorkoutName)
                } else if (forceIdentity || currentName.isNullOrEmpty() || currentName == fileBaseName) {
                    val displayCount = if (previousClusterId == clusterId) cluster.hitCount else cluster.hitCount + 1
                    put("exportName", formatClusterWorkoutName(context, cluster.name, displayCount, cluster.hasCounter))
                }
            }
            workoutRepo.updateWorkoutSummary(workoutId, values)

            // 2. Decrement/reconcile the old cluster if changed (ATT-318)
            if (previousClusterId != -1L && previousClusterId != clusterId) {
                reconcileRemovedClusterHitCount(workoutRepo, previousClusterId)
            }

            // 3. Increment/reconcile new cluster hitCount from authoritative WorkoutSummaries (ATT-318)
            val polyline = workoutRepo.getWorkoutPolyline(workoutId)
            val realCount = workoutRepo.getWorkoutCountForCluster(clusterId)
            val newHitCount = if (realCount > 0) realCount else (if (previousClusterId != clusterId) cluster.hitCount + 1 else cluster.hitCount)
            val newPreviews = if (!polyline.isNullOrEmpty() && !cluster.previewPaths.contains(polyline)) {
                (listOf(polyline) + cluster.previewPaths).take(5)
            } else cluster.previewPaths
            
            val refreshedCluster = cluster.copy(hitCount = newHitCount, previewPaths = newPreviews)
            dbManager.updateCluster(refreshedCluster)

            val sportStr = workoutRepo.getWorkoutSportString(workoutId)
            val currentBSport = safeEnumValueOf(sportStr, BSportType.UNKNOWN, TAG)
            val avgSpeed = workoutRepo.getWorkoutAvgSpeed(workoutId) ?: 0.0
            val discoveryManager = EquipmentAndSportTypeDiscoveryManager.getInstance(context)
            val hardwareIdentity = discoveryManager.resolveIdentity(workoutId, currentBSport, avgSpeed)
            if (!forceIdentity && hardwareIdentity.isHighConfidence) {
                workoutRepo.applyInferredIdentity(workoutId, hardwareIdentity)
            } else if (cluster.probableSportId > 0) {
                workoutRepo.applyInferredIdentity(workoutId, discoveryManager.inferIdentityFromSport(cluster.probableSportId))
            } else if (hardwareIdentity.sportId > 0) {
                workoutRepo.applyInferredIdentity(workoutId, hardwareIdentity)
            }
        }
    }

    /**
     * Unassigns a workout from its workout cluster, atomically decrementing the cluster's hit count (REQ-SET-059, ATT-318).
     */
    fun unassignClusterFromWorkout(context: Context, workoutId: Long) {
        synchronized(clusterLock) {
            val workoutRepo = ClusterWorkoutDataPortRegistry.resolve(context)
            val previousClusterId = workoutRepo.getWorkoutClusterId(workoutId)
            
            val values = android.content.ContentValues().apply {
                put("clusterId", -1L)
            }
            workoutRepo.updateWorkoutSummary(workoutId, values)

            if (previousClusterId > 0L) {
                reconcileRemovedClusterHitCount(workoutRepo, previousClusterId)
            }
        }
        WorkoutClusterRepository.getInstance(context).refreshClustersAsync()
    }

    private fun reconcileRemovedClusterHitCount(workoutRepo: ClusterWorkoutDataPort, clusterId: Long) {
        val oldCluster = dbManager.getClusterById(clusterId) ?: return
        val realOldCount = workoutRepo.getWorkoutCountForCluster(clusterId)
        val newOldHitCount = if (realOldCount >= 0) realOldCount else (oldCluster.hitCount - 1).coerceAtLeast(0)
        val updatedOld = oldCluster.copy(
            hitCount = newOldHitCount,
            previewPaths = if (newOldHitCount == 0) emptyList() else oldCluster.previewPaths
        )
        dbManager.updateCluster(updatedOld)
    }

    /**
     * Creates a new workout cluster from the workout's spatial fingerprint and assigns the workout to it (REQ-SET-059, REQ-SET-072).
     */
    @JvmOverloads
    fun createNewClusterFromWorkout(
        context: Context,
        workout: ClusterWorkoutSnapshot,
        customName: String? = null,
        hasCounter: Boolean = true,
        customWorkoutName: String? = null
    ): Long {
        synchronized(clusterLock) {
            val workoutRepo = ClusterWorkoutDataPortRegistry.resolve(context)
            val start = workoutRepo.getExtremaPosition(workout.id, SensorType.LATITUDE, ExtremaType.START) ?: workout.startLatLng ?: return -1L
            val end = workoutRepo.getExtremaPosition(workout.id, SensorType.LATITUDE, ExtremaType.END) ?: workout.endLatLng ?: return -1L
            val apex = workoutRepo.getExtremaPosition(workout.id, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) ?: workout.maxDisplacementLatLng ?: end
            val minAltPos = workoutRepo.getExtremaPosition(workout.id, SensorType.ALTITUDE, ExtremaType.MIN) ?: workout.minAltitudeLatLng
            val maxAltPos = workoutRepo.getExtremaPosition(workout.id, SensorType.ALTITUDE, ExtremaType.MAX) ?: workout.maxAltitudeLatLng

            return createClusterFromMetadata(
                context = context,
                workoutId = workout.id,
                start = start,
                end = end,
                apex = apex,
                distance = workout.totalDistance,
                sportId = workout.sportId,
                workoutName = workout.workoutName,
                minLat = workout.minLat,
                minLng = workout.minLng,
                maxLat = workout.maxLat,
                maxLng = workout.maxLng,
                minAltPos = minAltPos,
                maxAltPos = maxAltPos,
                customName = customName,
                hasCounter = hasCounter,
                customWorkoutName = customWorkoutName
            )
        }
    }

    /**
     * Creates a new workout cluster from raw database metadata and assigns the workout to it (REQ-SET-059, REQ-SET-072).
     */
    @JvmOverloads
    fun createNewClusterFromWorkout(
        context: Context,
        workoutId: Long,
        customName: String? = null,
        hasCounter: Boolean = true,
        customWorkoutName: String? = null
    ): Long {
        synchronized(clusterLock) {
            val workoutRepo = ClusterWorkoutDataPortRegistry.resolve(context)
            val start = workoutRepo.getExtremaPosition(workoutId, SensorType.LATITUDE, ExtremaType.START) ?: return -1L
            val end = workoutRepo.getExtremaPosition(workoutId, SensorType.LATITUDE, ExtremaType.END) ?: return -1L
            val apex = workoutRepo.getExtremaPosition(workoutId, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) ?: end
            val distance = workoutRepo.getWorkoutDistance(workoutId) ?: 0.0
            val sportId = workoutRepo.getWorkoutSportId(workoutId)
            val wBounds = workoutRepo.getWorkoutRouteBounds(workoutId)
            val workoutName = workoutRepo.getWorkoutName(workoutId)
            val minAltPos = workoutRepo.getExtremaPosition(workoutId, SensorType.ALTITUDE, ExtremaType.MIN)
            val maxAltPos = workoutRepo.getExtremaPosition(workoutId, SensorType.ALTITUDE, ExtremaType.MAX)

            return createClusterFromMetadata(
                context = context,
                workoutId = workoutId,
                start = start,
                end = end,
                apex = apex,
                distance = distance,
                sportId = sportId,
                workoutName = workoutName,
                minLat = wBounds.minLat,
                minLng = wBounds.minLng,
                maxLat = wBounds.maxLat,
                maxLng = wBounds.maxLng,
                minAltPos = minAltPos,
                maxAltPos = maxAltPos,
                customName = customName,
                hasCounter = hasCounter,
                customWorkoutName = customWorkoutName
            )
        }
    }

    private fun createClusterFromMetadata(
        context: Context,
        workoutId: Long,
        start: LatLng,
        end: LatLng,
        apex: LatLng,
        distance: Double,
        sportId: Long,
        workoutName: String?,
        minLat: Double?,
        minLng: Double?,
        maxLat: Double?,
        maxLng: Double?,
        minAltPos: LatLng?,
        maxAltPos: LatLng?,
        customName: String?,
        hasCounter: Boolean,
        customWorkoutName: String?
    ): Long {
        val trimmedCustomName = customName?.trim()
        val clusterName = if (!trimmedCustomName.isNullOrEmpty()) {
            trimmedCustomName
        } else if (!workoutName.isNullOrBlank()) {
            workoutName.trim()
        } else {
            val seedName = try {
                val startLoc = KnownLocationsRepository.getInstance(context).getMyLocation(start)
                WorkoutAutoNamingHelper.generateClusterSeedName(context, startLoc)
            } catch (e: Exception) {
                null
            }
            seedName ?: context.getString(R.string.cluster_default_name_format, "Workout")
        }

        val uniqueName = findUniqueClusterName(stripHitCount(clusterName).trim())
        val newCluster = WorkoutCluster(
            name = uniqueName,
            probableSportId = sportId,
            startLat = start.latitude,
            startLng = start.longitude,
            endLat = end.latitude,
            endLng = end.longitude,
            maxDispLat = apex.latitude,
            maxDispLng = apex.longitude,
            refDistance = distance,
            hitCount = 0,
            bSportType = SportTypesRepository.getInstance(context).getBSportType(sportId),
            minLat = minLat, minLng = minLng, maxLat = maxLat, maxLng = maxLng,
            minAltLat = minAltPos?.latitude,
            minAltLng = minAltPos?.longitude,
            maxAltLat = maxAltPos?.latitude,
            maxAltLng = maxAltPos?.longitude,
            hasCounter = hasCounter
        )
        val newClusterId = dbManager.insertCluster(newCluster)
        assignClusterToWorkout(
            context,
            workoutId,
            newClusterId,
            forceIdentity = true,
            customWorkoutName = customWorkoutName
        )
        return newClusterId
    }

    /**
     * Silently seeds a genuinely new [WorkoutCluster] during workout import without falling back
     * to [learnFromWorkout]'s name-based merge lookup (`REQ-MIG-060`).
     *
     * Strips any `#N` hit-count suffix from [workoutName], resolves collisions via
     * [findUniqueClusterName], falls back to [KnownLocationsRepository] / date only when untitled,
     * preserves [ensureStartingLocationAnchor], and assigns with `forceIdentity = false` so
     * existing imported workout titles remain untouched.
     */
    @JvmOverloads
    fun createAutoClusterFromImport(
        context: Context,
        workoutId: Long,
        start: LatLng,
        end: LatLng,
        apex: LatLng,
        distance: Double,
        sportId: Long,
        workoutName: String?,
        baseFileName: String,
        firstTime: String? = null,
        minLat: Double? = null,
        minLng: Double? = null,
        maxLat: Double? = null,
        maxLng: Double? = null,
        minAltPos: LatLng? = null,
        maxAltPos: LatLng? = null
    ): Long {
        synchronized(clusterLock) {
            val rawTitle = workoutName?.trim()?.takeIf { it.isNotEmpty() && it != baseFileName }
            val strippedTitle = if (rawTitle != null) stripHitCount(rawTitle).trim() else ""
            val baseClusterName = if (strippedTitle.isNotEmpty()) {
                strippedTitle
            } else {
                val seedName = try {
                    val startLoc = KnownLocationsRepository.getInstance(context).getMyLocation(start)
                    WorkoutAutoNamingHelper.generateClusterSeedName(context, startLoc)
                } catch (_: Exception) {
                    null
                }
                val dateFallback = firstTime?.take(10)?.takeIf { it.isNotBlank() }
                    ?: baseFileName.take(10).ifEmpty { "Workout" }
                seedName ?: context.getString(R.string.cluster_default_name_format, dateFallback)
            }

            val uniqueName = findUniqueClusterName(baseClusterName)
                .ifEmpty { context.getString(R.string.cluster_default_name_format, "Workout") }

            val resolvedSportType = SportTypesRepository.getInstance(appContext).getBSportType(sportId)
            val newCluster = WorkoutCluster(
                name = uniqueName,
                probableSportId = sportId,
                startLat = start.latitude,
                startLng = start.longitude,
                endLat = end.latitude,
                endLng = end.longitude,
                maxDispLat = apex.latitude,
                maxDispLng = apex.longitude,
                refDistance = distance,
                hitCount = 0,
                bSportType = resolvedSportType,
                minLat = minLat,
                minLng = minLng,
                maxLat = maxLat,
                maxLng = maxLng,
                minAltLat = minAltPos?.latitude,
                minAltLng = minAltPos?.longitude,
                maxAltLat = maxAltPos?.latitude,
                maxAltLng = maxAltPos?.longitude
            )
            val newClusterId = dbManager.insertCluster(newCluster)
            ensureStartingLocationAnchor(start)
            assignClusterToWorkout(
                context = context,
                workoutId = workoutId,
                clusterId = newClusterId,
                forceIdentity = false
            )
            return newClusterId
        }
    }

    /**
     * Calculates similarity between a spatial signature and a WorkoutCluster,
     * supporting multi-sport candidate evaluation (ATT-773, REQ-SET-064)
     * and optional 3D altitude extrema coordinates (ATT-502, REQ-SET-065).
     */
    @JvmOverloads
    fun calculateSimilarity(
        start: LatLng, end: LatLng, apex: LatLng, distance: Double,
        cluster: WorkoutCluster,
        workoutName: String? = null,
        candidateSportTypes: Set<BSportType>,
        minAltPos: LatLng? = null,
        maxAltPos: LatLng? = null,
        workoutPolyline: List<LatLng>? = null,
        minAltValue: Double? = null, maxAltValue: Double? = null
    ): Double = calculateSimilarityInternal(
        start, end, apex, distance, cluster, workoutName, candidateSportTypes, minAltPos, maxAltPos,
        WorkoutClusterCorridorDetector.samplePolylineStationsOrNull(workoutPolyline, cluster.previewPaths.isNotEmpty()),
        minAltValue, maxAltValue
    )

    private fun calculateSimilarityInternal(
        start: LatLng, end: LatLng, apex: LatLng, distance: Double, cluster: WorkoutCluster,
        workoutName: String?, candidateSportTypes: Set<BSportType>,
        minAltPos: LatLng?, maxAltPos: LatLng?, preSampledWorkoutStations: List<LatLng>?,
        minAltValue: Double? = null, maxAltValue: Double? = null
    ): Double {
        val useAlt = minAltPos != null && maxAltPos != null &&
            cluster.minAltLatLng != null && cluster.maxAltLatLng != null &&
            WorkoutClusterSimilarityMath.hasSufficientVerticalRelief(minAltValue, maxAltValue) &&
            try { TrainingApplication.useAltitudePosForClustering() } catch (e: Exception) { true }

        val tolEndpoints = TrainingApplication.getClusterTolEndpoints()
        val tolApex = TrainingApplication.getClusterTolApex()
        val tolDistance = TrainingApplication.getClusterTolDistance()
        val distRatio = WorkoutClusterSimilarityMath.computeDistanceRatio(
            distance, cluster.refDistance, tolDistance.toDouble()
        )
        var totalScore = if (useAlt) {
            val tolAlt = try { TrainingApplication.getClusterTolAltitudePos() } catch (e: Exception) { 400f }
            val s1 = (distanceBetween(start, LatLng(cluster.startLat, cluster.startLng)) / tolEndpoints) * 0.20
            val s2 = (distanceBetween(end, LatLng(cluster.endLat, cluster.endLng)) / tolEndpoints) * 0.20
            val s3 = (distanceBetween(apex, LatLng(cluster.maxDispLat, cluster.maxDispLng)) / tolApex) * 0.20
            val s4 = distRatio * 0.20
            val sMinAlt = (distanceBetween(minAltPos, cluster.minAltLatLng!!) / tolAlt) * 0.10
            val sMaxAlt = (distanceBetween(maxAltPos, cluster.maxAltLatLng!!) / tolAlt) * 0.10
            s1 + s2 + s3 + s4 + sMinAlt + sMaxAlt
        } else {
            val s1 = (distanceBetween(start, LatLng(cluster.startLat, cluster.startLng)) / tolEndpoints) * 0.25
            val s2 = (distanceBetween(end, LatLng(cluster.endLat, cluster.endLng)) / tolEndpoints) * 0.25
            val s3 = (distanceBetween(apex, LatLng(cluster.maxDispLat, cluster.maxDispLng)) / tolApex) * 0.25
            val s4 = distRatio * 0.25
            s1 + s2 + s3 + s4
        }

        // Corridor deviation tie-breaking (REQ-SET-097.3, REQ-MIG-062.2, ATT-5899, ATT-9019)
        if (preSampledWorkoutStations != null && cluster.previewPaths.isNotEmpty()) {
            try {
                totalScore += previewStationCache.computeCorridorCost(cluster.id, cluster.previewPaths, preSampledWorkoutStations)
            } catch (e: Exception) {
                if (DEBUG) Log.w(TAG, "Failed to compute corridor deviation for cluster ${cluster.name}", e)
            }
        }
        // ATT-412 / ATT-773: Tiered Sport Type Awareness with Multi-Sport Candidate Evaluation
        if (TrainingApplication.useSportTypeForClustering()) {
            if (cluster.bSportType in candidateSportTypes) {
                // Zero penalty if cluster matches any candidate sport supported by speed/hardware
            } else if (candidateSportTypes.isEmpty()) {
                if (cluster.bSportType != BSportType.UNKNOWN) {
                    totalScore += 2.0
                }
            } else {
                val penalty = if (cluster.bSportType != BSportType.UNKNOWN) 5.0 else 2.0
                totalScore += penalty
            }
        }

        return WorkoutClusterSimilarityMath.applyTieBreakerAndNameBonus(
            totalScore, cluster.hitCount, workoutName, cluster.name
        )
    }

    @Suppress("UnusedPrivateMember") private fun normalizeName(name: String): String =
        WorkoutClusterSimilarityMath.normalizeComparisonName(name)

    /**
     * Backward-compatible single sport type overload.
     */
    @JvmOverloads
    fun calculateSimilarity(
        start: LatLng, end: LatLng, apex: LatLng, distance: Double, 
        cluster: WorkoutCluster, workoutName: String? = null,
        workoutSportType: BSportType = BSportType.UNKNOWN,
        minAltPos: LatLng? = null, maxAltPos: LatLng? = null,
        workoutPolyline: List<LatLng>? = null, minAltValue: Double? = null, maxAltValue: Double? = null
    ): Double = calculateSimilarity(
        start, end, apex, distance, cluster, workoutName,
        if (workoutSportType != BSportType.UNKNOWN) setOf(workoutSportType) else emptySet(),
        minAltPos, maxAltPos, workoutPolyline, minAltValue, maxAltValue
    )

    @JvmOverloads
    fun recalculateHistory(context: Context, listener: ClusterMigrationListener? = null) { 
        dbManager.deleteAllClusters()
        migrateHistory(context, listener) 
    }

    @JvmOverloads
    fun getClusterScores(
        start: LatLng, end: LatLng, apex: LatLng, distance: Double,
        workoutName: String? = null, candidateSportTypes: Set<BSportType>,
        minAltPos: LatLng? = null, maxAltPos: LatLng? = null,
        workoutPolyline: List<LatLng>? = null, minAltValue: Double? = null, maxAltValue: Double? = null
    ): List<Pair<WorkoutCluster, Double>> {
        val actualCounts = ClusterWorkoutDataPortRegistry.resolve(appContext).getWorkoutCountsForAllClusters()
        val clusters = dbManager.getAllClusters().map { cluster ->
            val realCount = actualCounts[cluster.id] ?: 0
            // Read-only scoring projection: reflect authoritative counts in-memory without
            // performing hidden SQLite writes during read queries (REQ-GEO-003, ATT-8133).
            if (cluster.hitCount != realCount) {
                val paths = if (realCount == 0) emptyList() else cluster.previewPaths
                cluster.copy(hitCount = realCount, previewPaths = paths)
            } else cluster
        }
        return scoreClusters(
            clusters, start, end, apex, distance, workoutName, candidateSportTypes,
            minAltPos, maxAltPos, workoutPolyline, minAltValue, maxAltValue
        )
    }

    @JvmOverloads
    fun getClusterScores(
        start: LatLng, end: LatLng, apex: LatLng, distance: Double,
        workoutName: String? = null, workoutSportType: BSportType = BSportType.UNKNOWN,
        minAltPos: LatLng? = null, maxAltPos: LatLng? = null,
        workoutPolyline: List<LatLng>? = null, minAltValue: Double? = null, maxAltValue: Double? = null
    ): List<Pair<WorkoutCluster, Double>> = getClusterScores(
        start, end, apex, distance, workoutName,
        if (workoutSportType != BSportType.UNKNOWN) setOf(workoutSportType) else emptySet(),
        minAltPos, maxAltPos, workoutPolyline, minAltValue, maxAltValue
    )

    @JvmOverloads
    fun scoreClusters(
        clusters: List<WorkoutCluster>, start: LatLng, end: LatLng, apex: LatLng, distance: Double,
        workoutName: String? = null, candidateSportTypes: Set<BSportType>,
        minAltPos: LatLng? = null, maxAltPos: LatLng? = null,
        workoutPolyline: List<LatLng>? = null, minAltValue: Double? = null, maxAltValue: Double? = null
    ): List<Pair<WorkoutCluster, Double>> {
        val preSampled = WorkoutClusterCorridorDetector.samplePolylineStationsOrNull(
            workoutPolyline, clusters.any { it.previewPaths.isNotEmpty() }
        )
        return clusters.map {
            it to calculateSimilarityInternal(
                start, end, apex, distance, it, workoutName, candidateSportTypes,
                minAltPos, maxAltPos, preSampled, minAltValue, maxAltValue
            )
        }.sortedBy { it.second }
    }

    @JvmOverloads
    fun scoreClusters(
        clusters: List<WorkoutCluster>, start: LatLng, end: LatLng, apex: LatLng, distance: Double,
        workoutName: String? = null, workoutSportType: BSportType = BSportType.UNKNOWN,
        minAltPos: LatLng? = null, maxAltPos: LatLng? = null,
        workoutPolyline: List<LatLng>? = null, minAltValue: Double? = null, maxAltValue: Double? = null
    ): List<Pair<WorkoutCluster, Double>> = scoreClusters(
        clusters, start, end, apex, distance, workoutName,
        if (workoutSportType != BSportType.UNKNOWN) setOf(workoutSportType) else emptySet(),
        minAltPos, maxAltPos, workoutPolyline, minAltValue, maxAltValue
    )

    fun moveWorkoutToCluster(context: Context, workoutId: Long, currentClusterId: Long, newClusterId: Long) {
        synchronized(clusterLock) {
            val workoutRepo = ClusterWorkoutDataPortRegistry.resolve(context)
            val start = workoutRepo.getExtremaPosition(workoutId, SensorType.LATITUDE, ExtremaType.START)
            val end = workoutRepo.getExtremaPosition(workoutId, SensorType.LATITUDE, ExtremaType.END)
            val apex = workoutRepo.getExtremaPosition(workoutId, SensorType.LINE_DISTANCE_m, ExtremaType.MAX)
            val distance = workoutRepo.getWorkoutDistance(workoutId)
            if (start == null || end == null || apex == null || distance == null) return

            val minAltPos = workoutRepo.getExtremaPosition(workoutId, SensorType.ALTITUDE, ExtremaType.MIN)
            val maxAltPos = workoutRepo.getExtremaPosition(workoutId, SensorType.ALTITUDE, ExtremaType.MAX)
            val wBounds = workoutRepo.getWorkoutRouteBounds(workoutId)

            // 1. Compute and persist updated weighted centroids & altitude extrema using pre-move hitCount
            val oldCluster = dbManager.getClusterById(currentClusterId)
            if (oldCluster != null && oldCluster.hitCount > 1) {
                dbManager.updateCluster(
                    oldCluster.withRemovedWorkout(
                        start = start,
                        end = end,
                        apex = apex,
                        distance = distance,
                        minAltPos = minAltPos,
                        maxAltPos = maxAltPos,
                        decrementHitCount = false
                    )
                )
            }
            val newCluster = dbManager.getClusterById(newClusterId)
            if (newCluster != null) {
                dbManager.updateCluster(
                    newCluster.withAddedWorkout(
                        start = start,
                        end = end,
                        apex = apex,
                        distance = distance,
                        minLat = wBounds.minLat,
                        minLng = wBounds.minLng,
                        maxLat = wBounds.maxLat,
                        maxLng = wBounds.maxLng,
                        minAltPos = minAltPos,
                        maxAltPos = maxAltPos
                    )
                )
            }

            // 2. Reassign workout in WorkoutSummaries and reconcile hitCount / previews
            assignClusterToWorkout(context, workoutId, newClusterId)

            // 3. Recompute source bounds & sport distribution from surviving workouts, and refresh target sport
            val refreshedOld = dbManager.getClusterById(currentClusterId)
            if (refreshedOld != null) {
                recalculateClusterAnchors(context, refreshedOld)
            }
            val refreshedNew = dbManager.getClusterById(newClusterId)
            if (refreshedNew != null) {
                val mostFrequentSport = workoutRepo.getMostFrequentSportIdForCluster(refreshedNew.id)
                if (mostFrequentSport != -1L && mostFrequentSport != refreshedNew.probableSportId) {
                    dbManager.updateCluster(refreshedNew.copy(
                        probableSportId = mostFrequentSport,
                        bSportType = SportTypesRepository.getInstance(context).getBSportType(mostFrequentSport)
                    ))
                }
            }
        }
    }

    /**
     * Atomically merges a source cluster into a target cluster (ATT-5666 / REQ-SET-089).
     *
     * 1. Reassigns all workouts and routes with clusterId = sourceId to targetId.
     * 2. Synthesizes combined weighted centroid, bounds, hit count, and probable sport.
     * 3. Updates targetCluster and deletes sourceCluster from database.
     *
     * @return true if merge succeeded, false if either cluster was not found
     */
    fun mergeClusters(context: Context, sourceId: Long, targetId: Long): Boolean {
        synchronized(clusterLock) {
            val sourceCluster = dbManager.getClusterById(sourceId) ?: return false
            val targetCluster = dbManager.getClusterById(targetId) ?: return false

            // 1. Reassign workouts & routes
            val workoutPort = ClusterWorkoutDataPortRegistry.resolve(context)
            workoutPort.reassignClusterWorkouts(sourceId, targetId)
            RoutesRepository.getInstance(context).reassignClusterRoutes(sourceId, targetId)

            // 2. Synthesize combined weighted centroid & statistics
            val nSource = sourceCluster.hitCount
            val nTarget = targetCluster.hitCount
            val totalHits = nSource + nTarget

            val updatedCluster = if (totalHits > 0) {
                val weightSource = nSource.toDouble() / totalHits
                val weightTarget = nTarget.toDouble() / totalHits

                val newStartLat = targetCluster.startLat * weightTarget + sourceCluster.startLat * weightSource
                val newStartLng = targetCluster.startLng * weightTarget + sourceCluster.startLng * weightSource
                val newEndLat = targetCluster.endLat * weightTarget + sourceCluster.endLat * weightSource
                val newEndLng = targetCluster.endLng * weightTarget + sourceCluster.endLng * weightSource
                val newMaxDispLat = targetCluster.maxDispLat * weightTarget + sourceCluster.maxDispLat * weightSource
                val newMaxDispLng = targetCluster.maxDispLng * weightTarget + sourceCluster.maxDispLng * weightSource
                val newRefDistance = targetCluster.refDistance * weightTarget + sourceCluster.refDistance * weightSource

                val newMinAltLat = when {
                    targetCluster.minAltLat != null && sourceCluster.minAltLat != null ->
                        targetCluster.minAltLat * weightTarget + sourceCluster.minAltLat * weightSource
                    else -> targetCluster.minAltLat ?: sourceCluster.minAltLat
                }
                val newMinAltLng = when {
                    targetCluster.minAltLng != null && sourceCluster.minAltLng != null ->
                        targetCluster.minAltLng * weightTarget + sourceCluster.minAltLng * weightSource
                    else -> targetCluster.minAltLng ?: sourceCluster.minAltLng
                }
                val newMaxAltLat = when {
                    targetCluster.maxAltLat != null && sourceCluster.maxAltLat != null ->
                        targetCluster.maxAltLat * weightTarget + sourceCluster.maxAltLat * weightSource
                    else -> targetCluster.maxAltLat ?: sourceCluster.maxAltLat
                }
                val newMaxAltLng = when {
                    targetCluster.maxAltLng != null && sourceCluster.maxAltLng != null ->
                        targetCluster.maxAltLng * weightTarget + sourceCluster.maxAltLng * weightSource
                    else -> targetCluster.maxAltLng ?: sourceCluster.maxAltLng
                }

                val newMinLat = listOfNotNull(targetCluster.minLat, sourceCluster.minLat).minOrNull()
                val newMaxLat = listOfNotNull(targetCluster.maxLat, sourceCluster.maxLat).maxOrNull()
                val newMinLng = listOfNotNull(targetCluster.minLng, sourceCluster.minLng).minOrNull()
                val newMaxLng = listOfNotNull(targetCluster.maxLng, sourceCluster.maxLng).maxOrNull()

                val combinedPreviewPaths = (targetCluster.previewPaths + sourceCluster.previewPaths).distinct().take(10)

                val mostFrequentSport = workoutPort.getMostFrequentSportIdForCluster(targetId)
                val sportId = if (mostFrequentSport != -1L) mostFrequentSport else targetCluster.probableSportId
                val bSport = SportTypesRepository.getInstance(context).getBSportType(sportId)

                targetCluster.copy(
                    hitCount = totalHits,
                    startLat = newStartLat,
                    startLng = newStartLng,
                    endLat = newEndLat,
                    endLng = newEndLng,
                    maxDispLat = newMaxDispLat,
                    maxDispLng = newMaxDispLng,
                    refDistance = newRefDistance,
                    minAltLat = newMinAltLat,
                    minAltLng = newMinAltLng,
                    maxAltLat = newMaxAltLat,
                    maxAltLng = newMaxAltLng,
                    minLat = newMinLat,
                    maxLat = newMaxLat,
                    minLng = newMinLng,
                    maxLng = newMaxLng,
                    previewPaths = combinedPreviewPaths,
                    probableSportId = sportId,
                    bSportType = bSport
                )
            } else {
                targetCluster
            }

            dbManager.updateCluster(updatedCluster)
            dbManager.deleteCluster(sourceId)

            return true
        }
    }

    /**
     * Splits a cluster into one or more newly created clusters and reconciles the original cluster (REQ-SET-096.5, ATT-5900).
     *
     * @param context Application context.
     * @param primaryClusterId Database ID of the cluster being split.
     * @param variantsToSplit List of pairs mapping suggested/custom cluster names to member [ClusterWorkoutSnapshot] lists.
     * @param renameWorkouts Whether to rename member workouts according to the new cluster name and sequential numbering.
     * @return List of newly created cluster IDs.
     */
    fun splitCluster(
        context: Context,
        primaryClusterId: Long,
        variantsToSplit: List<Pair<String, List<ClusterWorkoutSnapshot>>>,
        renameWorkouts: Boolean = true
    ): List<Long> {
        synchronized(clusterLock) {
            val primaryCluster = dbManager.getClusterById(primaryClusterId) ?: return emptyList()
            if (variantsToSplit.isEmpty()) return emptyList()

            val workoutRepo = ClusterWorkoutDataPortRegistry.resolve(context)
            val createdClusterIds = mutableListOf<Long>()
            val allSplitWorkoutIds = mutableSetOf<Long>()

            workoutRepo.runInTransaction {
                for ((rawName, workouts) in variantsToSplit) {
                    if (workouts.isEmpty()) continue
                    val cleanBase = stripHitCount(rawName).trim()
                    if (cleanBase.isEmpty()) continue
                    val uniqueName = findUniqueClusterName(cleanBase)
                    val mCount = workouts.size

                    val startLat = workouts.mapNotNull { it.startLatLng?.latitude }.average().takeIf { !it.isNaN() } ?: primaryCluster.startLat
                    val startLng = workouts.mapNotNull { it.startLatLng?.longitude }.average().takeIf { !it.isNaN() } ?: primaryCluster.startLng
                    val endLat = workouts.mapNotNull { it.endLatLng?.latitude }.average().takeIf { !it.isNaN() } ?: primaryCluster.endLat
                    val endLng = workouts.mapNotNull { it.endLatLng?.longitude }.average().takeIf { !it.isNaN() } ?: primaryCluster.endLng
                    val maxDispLat = workouts.mapNotNull { (it.maxDisplacementLatLng ?: it.endLatLng)?.latitude }.average().takeIf { !it.isNaN() } ?: primaryCluster.maxDispLat
                    val maxDispLng = workouts.mapNotNull { (it.maxDisplacementLatLng ?: it.endLatLng)?.longitude }.average().takeIf { !it.isNaN() } ?: primaryCluster.maxDispLng
                    val refDist = workouts.map { it.totalDistance }.average().takeIf { !it.isNaN() } ?: primaryCluster.refDistance

                    val minLat = workouts.mapNotNull { it.minLat }.minOrNull()
                    val maxLat = workouts.mapNotNull { it.maxLat }.maxOrNull()
                    val minLng = workouts.mapNotNull { it.minLng }.minOrNull()
                    val maxLng = workouts.mapNotNull { it.maxLng }.maxOrNull()

                    val minAltLat = workouts.mapNotNull { it.minAltitudeLatLng?.latitude }.average().takeIf { !it.isNaN() }
                    val minAltLng = workouts.mapNotNull { it.minAltitudeLatLng?.longitude }.average().takeIf { !it.isNaN() }
                    val maxAltLat = workouts.mapNotNull { it.maxAltitudeLatLng?.latitude }.average().takeIf { !it.isNaN() }
                    val maxAltLng = workouts.mapNotNull { it.maxAltitudeLatLng?.longitude }.average().takeIf { !it.isNaN() }

                    val previewPaths = workouts.mapNotNull { it.mapPolyline.takeIf { p -> p.isNotEmpty() } }.distinct().take(5)
                    val mostFrequentSport = workouts.groupBy { it.sportId }.maxByOrNull { it.value.size }?.key ?: primaryCluster.probableSportId
                    val bSport = SportTypesRepository.getInstance(context).getBSportType(mostFrequentSport)

                    val newCluster = WorkoutCluster(
                        name = uniqueName,
                        probableSportId = mostFrequentSport,
                        startLat = startLat,
                        startLng = startLng,
                        endLat = endLat,
                        endLng = endLng,
                        maxDispLat = maxDispLat,
                        maxDispLng = maxDispLng,
                        refDistance = refDist,
                        hitCount = mCount,
                        bSportType = bSport,
                        minLat = minLat,
                        minLng = minLng,
                        maxLat = maxLat,
                        maxLng = maxLng,
                        minAltLat = minAltLat,
                        minAltLng = minAltLng,
                        maxAltLat = maxAltLat,
                        maxAltLng = maxAltLng,
                        previewPaths = previewPaths,
                        hasCounter = primaryCluster.hasCounter
                    )

                    val newClusterId = dbManager.insertCluster(newCluster)
                    createdClusterIds.add(newClusterId)

                    // Reassign workouts and optionally rename
                    workouts.sortedBy { it.startTimeS }.forEachIndexed { index, w ->
                        allSplitWorkoutIds.add(w.id)
                        val values = android.content.ContentValues().apply {
                            put("clusterId", newClusterId)
                            if (renameWorkouts) {
                                put("exportName", formatClusterWorkoutName(context, uniqueName, index + 1, newCluster.hasCounter))
                            }
                        }
                        workoutRepo.updateWorkoutSummary(w.id, values)
                    }
                }

                // Recalculate remaining primary cluster
                val remainingCount = workoutRepo.getWorkoutCountForCluster(primaryClusterId)
                if (remainingCount > 0) {
                    var remStartLat = 0.0; var remStartLng = 0.0
                    var remEndLat = 0.0; var remEndLng = 0.0
                    var remMaxDispLat = 0.0; var remMaxDispLng = 0.0
                    var remRefDist = 0.0
                    var remMinLat: Double? = null; var remMaxLat: Double? = null
                    var remMinLng: Double? = null; var remMaxLng: Double? = null
                    val remPreviews = mutableListOf<String>()
                    var count = 0

                    workoutRepo.forEachRemainingWorkoutForClusterDesc(primaryClusterId) { candidate ->
                        val wId = candidate.workoutId
                        val dist = candidate.distance
                        val start = workoutRepo.getExtremaPosition(wId, SensorType.LATITUDE, ExtremaType.START)
                        val end = workoutRepo.getExtremaPosition(wId, SensorType.LATITUDE, ExtremaType.END)
                        val wBounds = workoutRepo.getWorkoutRouteBounds(wId)
                        val wMinLat = wBounds.minLat
                        val wMinLng = wBounds.minLng
                        val wMaxLat = wBounds.maxLat
                        val wMaxLng = wBounds.maxLng
                        val poly = workoutRepo.getWorkoutPolyline(wId)

                        if (start != null && end != null) {
                            val apex = workoutRepo.getExtremaPosition(wId, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) ?: end
                            remStartLat += start.latitude
                            remStartLng += start.longitude
                            remEndLat += end.latitude
                            remEndLng += end.longitude
                            remMaxDispLat += apex.latitude
                            remMaxDispLng += apex.longitude
                            remRefDist += dist
                            count++

                            if (wMinLat != null) remMinLat = minOf(remMinLat ?: 90.0, wMinLat)
                            if (wMaxLat != null) remMaxLat = maxOf(remMaxLat ?: -90.0, wMaxLat)
                            if (wMinLng != null) remMinLng = minOf(remMinLng ?: 180.0, wMinLng)
                            if (wMaxLng != null) remMaxLng = maxOf(remMaxLng ?: -180.0, wMaxLng)
                            if (!poly.isNullOrEmpty() && remPreviews.size < 5 && !remPreviews.contains(poly)) {
                                remPreviews.add(poly)
                            }
                        }
                    }

                    if (count > 0) {
                        val updatedPrimary = primaryCluster.copy(
                            hitCount = remainingCount,
                            startLat = remStartLat / count,
                            startLng = remStartLng / count,
                            endLat = remEndLat / count,
                            endLng = remEndLng / count,
                            maxDispLat = remMaxDispLat / count,
                            maxDispLng = remMaxDispLng / count,
                            refDistance = remRefDist / count,
                            minLat = remMinLat ?: primaryCluster.minLat,
                            maxLat = remMaxLat ?: primaryCluster.maxLat,
                            minLng = remMinLng ?: primaryCluster.minLng,
                            maxLng = remMaxLng ?: primaryCluster.maxLng,
                            previewPaths = remPreviews
                        )
                        dbManager.updateCluster(updatedPrimary)
                    }
                } else {
                    dbManager.updateCluster(primaryCluster.copy(hitCount = 0, previewPaths = emptyList()))
                }
            }

            return createdClusterIds
        }
    }

    /**
     * Manually creates a cluster after trimming and validating non-blank [name] (REQ-PER-041.1).
     */
    fun manuallyCreateCluster(
        name: String,
        sportId: Long,
        start: LatLng,
        end: LatLng,
        apex: LatLng,
        distance: Double
    ): Long {
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) return -1L
        return synchronized(clusterLock) {
            val uniqueName = findUniqueClusterName(trimmedName)
            if (uniqueName.isEmpty()) {
                -1L
            } else {
                dbManager.insertCluster(
                    WorkoutCluster(
                        name = uniqueName,
                        probableSportId = sportId,
                        startLat = start.latitude,
                        startLng = start.longitude,
                        endLat = end.latitude,
                        endLng = end.longitude,
                        maxDispLat = apex.latitude,
                        maxDispLng = apex.longitude,
                        refDistance = distance,
                        hitCount = 0,
                        bSportType = SportTypesRepository.getInstance(appContext).getBSportType(sportId)
                    )
                )
            }
        }
    }

    private fun isDefaultName(name: String): Boolean {
        val format = appContext.getString(R.string.cluster_default_name_format)
        val parts = format.split("%s")
        if (parts.size < 2) return name.contains(appContext.getString(R.string.unknown_manufacturer))
        val prefix = parts[0]; val suffix = parts[1]
        val isMatch = when {
            prefix.isNotEmpty() && suffix.isNotEmpty() -> name.startsWith(prefix) && name.endsWith(suffix)
            prefix.isNotEmpty() -> name.startsWith(prefix)
            suffix.isNotEmpty() -> name.endsWith(suffix)
            else -> false
        }
        return isMatch || name.contains(appContext.getString(R.string.unknown_manufacturer))
    }
}
