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

    private val appContext = context.applicationContext ?: context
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
    private val recentTargetAssignments = LinkedHashMap<Long, Long>(RECENT_ASSIGNMENTS_CAPACITY, 0.75f, true)

    private fun recordRecentTargetAssignment(workoutId: Long, clusterId: Long) {
        recentTargetAssignments[workoutId] = clusterId
        if (recentTargetAssignments.size > RECENT_ASSIGNMENTS_CAPACITY) {
            val eldest = recentTargetAssignments.keys.firstOrNull()
            if (eldest != null) recentTargetAssignments.remove(eldest)
        }
    }

    /** Invalidates cached decoded corridor stations for [clusterId] or all clusters (`REQ-MIG-062.2`). */
    fun invalidatePreviewStationCache(clusterId: Long? = null) {
        if (clusterId == null) {
            previewStationCache.invalidateAll()
            synchronized(clusterLock) { recentTargetAssignments.clear() }
        } else {
            previewStationCache.invalidateCluster(clusterId)
        }
    }

    companion object {
        private const val TAG = "WorkoutClusterEngine"
        private const val RECENT_ASSIGNMENTS_CAPACITY = 32
        private val DEBUG = TrainingApplication.getDebug(true)
        const val MIN_VERTICAL_RELIEF_M = WorkoutClusterSimilarityMath.MIN_VERTICAL_RELIEF_M

        @Volatile
        private var instance: WorkoutClusterEngine? = null

        @JvmStatic
        fun getInstance(context: Context): WorkoutClusterEngine {
            return instance ?: synchronized(this) {
                val appContext = context.applicationContext ?: context
                instance ?: WorkoutClusterEngine(appContext).also { instance = it }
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

        private const val POINT_TO_POINT_MIN_DISTANCE_M = 150f

        /**
         * Identifies the coordinate among [points] that defines the route's spatial apex (REQ-SET-063, REQ-SET-097).
         * Pure companion helper shared across live, import, and crop paths (`§2.4`, `REQ-STB-039.2`).
         */
        @JvmOverloads
        fun findApexFromPoints(start: LatLng, points: List<LatLng>, end: LatLng? = null): LatLng = when {
            points.isEmpty() -> start
            points.size == 1 -> points.first()
            end == null || !(distanceBetween(start, end) >= POINT_TO_POINT_MIN_DISTANCE_M) ->
                points.maxBy { distanceBetween(start, it).toDouble().takeIf(Double::isFinite) ?: -1.0 }
            else -> points.maxBy { pt ->
                (distanceBetween(start, pt).toDouble() * distanceBetween(end, pt).toDouble())
                    .takeIf(Double::isFinite) ?: -1.0
            }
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
        val clusterId = learnFromWorkoutInternal(
            start, end, apex, distance, userSpecifiedName, userSportId, clusterIdOverride,
            minLat, minLng, maxLat, maxLng, minAltPos, maxAltPos, cachedClusters,
            minAltValue, maxAltValue, workoutPolyline, deferredStartAnchors = null
        )
        if (clusterId > 0L) {
            ensureStartingLocationAnchor(start)
        }
        return clusterId
    }

    private fun learnFromWorkoutInternal(
        start: LatLng, end: LatLng, apex: LatLng, distance: Double,
        userSpecifiedName: String, userSportId: Long, clusterIdOverride: Long = -1,
        minLat: Double? = null, minLng: Double? = null, maxLat: Double? = null, maxLng: Double? = null,
        minAltPos: LatLng? = null, maxAltPos: LatLng? = null,
        cachedClusters: MutableList<WorkoutCluster>? = null,
        minAltValue: Double? = null, maxAltValue: Double? = null, workoutPolyline: List<LatLng>? = null,
        deferredStartAnchors: MutableSet<LatLng>? = null
    ): Long = synchronized(clusterLock) {
        val workoutSportType = SportTypesRepository.getInstance(appContext).getBSportType(userSportId)
        val normalizedInputName = stripHitCount(userSpecifiedName).trim()
        val existingMatch = if (clusterIdOverride != -1L) {
            cachedClusters?.find { it.id == clusterIdOverride } ?: dbManager.getClusterById(clusterIdOverride)
        } else {
            suggestCluster(
                start, end, apex, distance, userSpecifiedName, workoutSportType, minAltPos, maxAltPos,
                cachedClusters, workoutPolyline = workoutPolyline, minAltValue = minAltValue, maxAltValue = maxAltValue
            ) ?: cachedClusters?.find { it.name.trim() == normalizedInputName }
                ?: dbManager.getClusterByName(normalizedInputName)
        }
        if (existingMatch != null) {
            val uniqueName = if (clusterIdOverride != -1L && !isDefaultName(existingMatch.name)) {
                existingMatch.name.trim()
            } else if (existingMatch.name == normalizedInputName) {
                normalizedInputName
            } else {
                findUniqueClusterName(normalizedInputName, existingMatch.id, cachedClusters)
            }
            val updated = existingMatch.withAddedWorkout(
                start = start, end = end, apex = apex, distance = distance,
                minLat = minLat, minLng = minLng, maxLat = maxLat, maxLng = maxLng,
                minAltPos = minAltPos, maxAltPos = maxAltPos
            ).copy(name = uniqueName, probableSportId = userSportId, bSportType = workoutSportType)
            dbManager.updateCluster(updated)
            if (cachedClusters != null) {
                val idx = cachedClusters.indexOfFirst { it.id == updated.id }
                if (idx != -1) cachedClusters[idx] = updated else cachedClusters.add(updated)
            }
            deferredStartAnchors?.add(start)
            updated.id
        } else {
            val baseNewName = stripHitCount(userSpecifiedName).trim()
                .ifEmpty { appContext.getString(R.string.cluster_default_name_format, "Workout") }
            val newCluster = WorkoutCluster(
                name = findUniqueClusterName(baseNewName, -1, cachedClusters),
                probableSportId = userSportId, startLat = start.latitude, startLng = start.longitude,
                endLat = end.latitude, endLng = end.longitude, maxDispLat = apex.latitude, maxDispLng = apex.longitude,
                refDistance = distance, hitCount = 0, bSportType = workoutSportType,
                minLat = minLat, minLng = minLng, maxLat = maxLat, maxLng = maxLng,
                minAltLat = minAltPos?.latitude, minAltLng = minAltPos?.longitude,
                maxAltLat = maxAltPos?.latitude, maxAltLng = maxAltPos?.longitude
            )
            val insertedId = dbManager.insertCluster(newCluster)
            if (insertedId <= 0L) return -1L
            cachedClusters?.add(newCluster.copy(id = insertedId))
            deferredStartAnchors?.add(start)
            insertedId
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
    fun findApexFromPoints(start: LatLng, points: List<LatLng>, end: LatLng? = null): LatLng =
        Companion.findApexFromPoints(start, points, end)

    fun onWorkoutFinished(context: Context, w: ClusterWorkoutSnapshot) {
        synchronized(clusterLock) {
            // REQ-MIG-025: Strictly respect unclustered status and never auto-create fallback clusters
            val alreadyHandled = w.clusterId == -1L || recentTargetAssignments.remove(w.id) == w.clusterId
            val hasEndpoints = w.startLatLng != null && w.endLatLng != null
            val currentMatch = if (!alreadyHandled && hasEndpoints) dbManager.getClusterById(w.clusterId) else null
            if (currentMatch != null) {
                val dataPort = ClusterWorkoutDataPortRegistry.resolve(context)
                val updated = WorkoutClusterReconciler.reconcileLiveFinish(context, dataPort, currentMatch, w)
                dbManager.updateCluster(updated)
            }
        }
    }

    /**
     * Authoritatively recomputes the former cluster's centroid, bounds, altitude extrema, sport,
     * and `previewPaths` from surviving `WorkoutSummaries.db` rows after workout deletion
     * (`REQ-SET-139.2`, `ATT-9789`).
     */
    fun onWorkoutDeleted(context: Context, w: ClusterWorkoutSnapshot) {
        synchronized(clusterLock) {
            val clusterId = w.clusterId
            if (clusterId <= 0L) return
            recentTargetAssignments.remove(w.id)
            val workoutRepo = ClusterWorkoutDataPortRegistry.resolve(context)
            recomputeAndPersistCluster(
                context = context,
                workoutRepo = workoutRepo,
                clusterId = clusterId,
                preserveLifetimeHitCount = false,
                removedCount = 1
            )
        }
    }

    private fun recomputeAndPersistCluster(
        context: Context,
        workoutRepo: ClusterWorkoutDataPort,
        clusterId: Long,
        preserveLifetimeHitCount: Boolean = false,
        removedCount: Int = 1
    ) {
        val cluster = dbManager.getClusterById(clusterId) ?: return
        val recomputed = WorkoutClusterReconciler.recomputeClusterFromMembers(
            context = context,
            workoutRepo = workoutRepo,
            cluster = cluster,
            preserveLifetimeHitCount = preserveLifetimeHitCount,
            removedCount = removedCount
        )
        dbManager.updateCluster(recomputed.cluster)
    }

    /**
     * One-time idempotent repair scanning all persisted clusters against surviving `WorkoutSummaries.db`
     * members under [clusterLock], then committing strictly modified rows in a single `RouteClusters.db`
     * transaction (`REQ-SET-139.3`, `ATT-9789`).
     */
    fun healAllClusterCentroidsAndPreviews(context: Context): Int {
        return synchronized(clusterLock) {
            val workoutRepo = ClusterWorkoutDataPortRegistry.resolve(context)
            val allClusters = dbManager.getAllClusters()
            val modified = ArrayList<WorkoutCluster>()
            for (cluster in allClusters) {
                val recomputed = WorkoutClusterReconciler.recomputeClusterFromMembers(
                    context = context,
                    workoutRepo = workoutRepo,
                    cluster = cluster,
                    preserveLifetimeHitCount = true,
                    removedCount = 0
                ).cluster
                if (recomputed != cluster) {
                    modified.add(recomputed)
                }
            }
            if (modified.isNotEmpty()) {
                clusterRepo.runInTransaction {
                    modified.forEach { dbManager.updateCluster(it) }
                }
            }
            modified.size
        }
    }

    /**
     * Re-evaluates cluster metadata when a workout's sport changes (`ATT-354`, `REQ-SET-139.2`),
     * updating majority sport without inflating `hitCount` or drifting centroids.
     */
    fun onWorkoutSportChanged(newW: ClusterWorkoutSnapshot, oldW: ClusterWorkoutSnapshot) {
        synchronized(clusterLock) {
            if (oldW.clusterId <= 0L && newW.clusterId <= 0L) return
            val workoutRepo = ClusterWorkoutDataPortRegistry.resolve(appContext)
            if (oldW.clusterId > 0L && oldW.clusterId != newW.clusterId) {
                recomputeAndPersistCluster(appContext, workoutRepo, oldW.clusterId, false, 1)
            }
            if (newW.clusterId > 0L) {
                recomputeAndPersistCluster(appContext, workoutRepo, newW.clusterId, true, 0)
            }
        }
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
        val start = route.path.firstOrNull()?.latLng ?: return -1L
        val clusterId = learnFromRouteInternal(route, deferredStartAnchors = null)
        if (clusterId > 0L) {
            ensureStartingLocationAnchor(start)
        }
        return clusterId
    }

    private fun learnFromRouteInternal(
        route: RouteWithPath,
        deferredStartAnchors: MutableSet<LatLng>? = null
    ): Long {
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
            return learnFromWorkoutInternal(
                start, end, apex, distance, route.summary.name, sportId,
                minLat = minLat, minLng = minLng, maxLat = maxLat, maxLng = maxLng,
                workoutPolyline = pathPoints, deferredStartAnchors = deferredStartAnchors
            )
        }
    }

    /**
     * O(1) Hierarchical sync pass for history (ATT-371/392, REQ-STB-048.2/REQ-STB-048.4).
     */
    @JvmOverloads
    fun migrateHistory(context: Context, listener: ClusterMigrationListener? = null) {
        migrateHistoryInternal(context, listener, clearExistingClusters = false)
    }

    private fun migrateHistoryInternal(
        context: Context,
        listener: ClusterMigrationListener?,
        clearExistingClusters: Boolean
    ) {
        val deferredStartAnchors = LinkedHashSet<LatLng>()
        synchronized(clusterLock) {
            val routesRepo = RoutesRepository.getInstance(context)
            val routes = routesRepo.getAllRoutesFromDb()
            val workoutRepo = ClusterWorkoutDataPortRegistry.resolve(context)

            // Canonical tx order: clusterLock -> WorkoutSummaries -> Routes -> RouteClusters (REQ-STB-048.4)
            workoutRepo.runInTransaction {
                routesRepo.runInTransaction {
                    clusterRepo.runInTransaction {
                        if (clearExistingClusters) {
                            dbManager.deleteAllClusters()
                        }
                        routes.forEachIndexed { index, routeWithPath ->
                            listener?.onPhase1Progress(index + 1, routes.size)
                            val clusterId = learnFromRouteInternal(routeWithPath, deferredStartAnchors)
                            if (clusterId > 0L) {
                                routesRepo.updateRouteSummarySync(routeWithPath.summary.copy(clusterId = clusterId))
                            }
                        }
                        if (routes.isEmpty()) {
                            listener?.onPhase1Progress(0, 0)
                        }

                        val localClusters = dbManager.getAllClusters().toMutableList()
                        workoutRepo.forEachWorkoutAscWithProgress { candidate, count, total ->
                            if (count % 5 == 0 || count == total) {
                                listener?.onPhase2Progress(count, total)
                            }
                            migrateSingleWorkoutCandidate(
                                context, workoutRepo, localClusters, deferredStartAnchors, candidate
                            )
                        }
                    }
                }
            }
        }
        // Defer KnownLocations + Geocoder seeding strictly after locks & DB tx commit (REQ-STB-048.2).
        for (start in deferredStartAnchors) {
            ensureStartingLocationAnchor(start)
        }
    }

    private data class MigrationWorkoutContext(
        val candidate: ClusterWorkoutCandidateDto,
        val start: LatLng,
        val end: LatLng,
        val apex: LatLng,
        val bounds: WorkoutBoundsDto,
        val minAltPos: LatLng?,
        val maxAltPos: LatLng?,
        val minAltVal: Double?,
        val maxAltVal: Double?,
        val polyline: List<LatLng>?,
        val isDefault: Boolean,
        val normalizedName: String?
    )

    private fun migrateSingleWorkoutCandidate(
        context: Context,
        workoutRepo: ClusterWorkoutDataPort,
        localClusters: MutableList<WorkoutCluster>,
        deferredStartAnchors: MutableSet<LatLng>,
        candidate: ClusterWorkoutCandidateDto
    ) {
        val workoutId = candidate.workoutId
        val start = workoutRepo.getExtremaPosition(workoutId, SensorType.LATITUDE, ExtremaType.START)
        val end = workoutRepo.getExtremaPosition(workoutId, SensorType.LATITUDE, ExtremaType.END)
        val apex = workoutRepo.getExtremaPosition(workoutId, SensorType.LINE_DISTANCE_m, ExtremaType.MAX)
        val hasEndpoints = start != null && end != null && apex != null
        if (!hasEndpoints || candidate.distance <= 100.0) return

        val minAltPos = workoutRepo.getExtremaPosition(workoutId, SensorType.ALTITUDE, ExtremaType.MIN)
        val maxAltPos = workoutRepo.getExtremaPosition(workoutId, SensorType.ALTITUDE, ExtremaType.MAX)
        val hasAltPair = minAltPos != null && maxAltPos != null
        val minAltVal = if (hasAltPair) {
            clusterRepo.getWorkoutExtremaValue(workoutId, SensorType.ALTITUDE, ExtremaType.MIN)
        } else null
        val maxAltVal = if (hasAltPair) {
            clusterRepo.getWorkoutExtremaValue(workoutId, SensorType.ALTITUDE, ExtremaType.MAX)
        } else null

        val isDefault = candidate.workoutName.isNullOrEmpty() || candidate.workoutName == candidate.fileBaseName
        val normalizedName = if (!isDefault) stripHitCount(candidate.workoutName) else null
        val sportType = SportTypesRepository.getInstance(context).getBSportType(candidate.sportId)
        val polyline = StreamSummaryCalculator.decodePolylineOrNull(workoutRepo.getWorkoutPolyline(workoutId))
        val match = suggestCluster(
            start, end, apex, candidate.distance, normalizedName, sportType,
            minAltPos, maxAltPos, localClusters, workoutPolyline = polyline,
            minAltValue = minAltVal, maxAltValue = maxAltVal
        )
        val ctx = MigrationWorkoutContext(
            candidate, start, end, apex, workoutRepo.getWorkoutRouteBounds(workoutId),
            minAltPos, maxAltPos, minAltVal, maxAltVal, polyline, isDefault, normalizedName
        )
        if (match != null) {
            applyMigrationClusterMatch(context, localClusters, match, ctx)
        } else {
            applyMigrationNewCluster(context, localClusters, deferredStartAnchors, ctx)
        }
    }

    private fun applyMigrationClusterMatch(
        context: Context,
        localClusters: MutableList<WorkoutCluster>,
        match: WorkoutCluster,
        ctx: MigrationWorkoutContext
    ) {
        val rawName = ctx.normalizedName ?: match.name
        val finalName = if (match.name == rawName) rawName else findUniqueClusterName(rawName, match.id, localClusters)
        val finalSport = if (!ctx.isDefault) ctx.candidate.sportId else match.probableSportId
        val updated = match.withAddedWorkout(
            start = ctx.start, end = ctx.end, apex = ctx.apex, distance = ctx.candidate.distance,
            minLat = ctx.bounds.minLat, minLng = ctx.bounds.minLng,
            maxLat = ctx.bounds.maxLat, maxLng = ctx.bounds.maxLng,
            minAltPos = ctx.minAltPos, maxAltPos = ctx.maxAltPos
        ).copy(
            name = finalName,
            probableSportId = finalSport,
            bSportType = SportTypesRepository.getInstance(context).getBSportType(finalSport)
        )
        dbManager.updateCluster(updated)
        assignClusterToWorkoutInternal(context, ctx.candidate.workoutId, updated.id, skipTargetRecompute = true)
        upsertLocalClusterCache(localClusters, dbManager.getClusterById(updated.id) ?: updated)
    }

    private fun applyMigrationNewCluster(
        context: Context,
        localClusters: MutableList<WorkoutCluster>,
        deferredStartAnchors: MutableSet<LatLng>,
        ctx: MigrationWorkoutContext
    ) {
        val clusterName = if (!ctx.isDefault) {
            ctx.normalizedName!!
        } else {
            resolveMigrationSeedName(context, ctx.start, ctx.candidate.fileBaseName)
        }
        val newId = learnFromWorkoutInternal(
            ctx.start, ctx.end, ctx.apex, ctx.candidate.distance, clusterName, ctx.candidate.sportId,
            minLat = ctx.bounds.minLat, minLng = ctx.bounds.minLng,
            maxLat = ctx.bounds.maxLat, maxLng = ctx.bounds.maxLng,
            minAltPos = ctx.minAltPos, maxAltPos = ctx.maxAltPos, cachedClusters = localClusters,
            minAltValue = ctx.minAltVal, maxAltValue = ctx.maxAltVal, workoutPolyline = ctx.polyline,
            deferredStartAnchors = deferredStartAnchors
        )
        if (newId > 0L) {
            assignClusterToWorkoutInternal(context, ctx.candidate.workoutId, newId, skipTargetRecompute = true)
            dbManager.getClusterById(newId)?.let { upsertLocalClusterCache(localClusters, it) }
        }
    }

    private fun resolveMigrationSeedName(context: Context, start: LatLng, fileBaseName: String?): String {
        val seedName = try {
            val startLoc = KnownLocationsRepository.getInstance(context).getMyLocation(start)
            WorkoutAutoNamingHelper.generateClusterSeedName(context, startLoc)
        } catch (_: Exception) { null }
        return seedName ?: context.getString(R.string.cluster_default_name_format, fileBaseName?.take(10) ?: "Workout")
    }

    private fun upsertLocalClusterCache(localClusters: MutableList<WorkoutCluster>, cluster: WorkoutCluster) {
        val idx = localClusters.indexOfFirst { it.id == cluster.id }
        if (idx != -1) localClusters[idx] = cluster else localClusters.add(cluster)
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

    internal fun getClusterById(clusterId: Long): WorkoutCluster? = dbManager.getClusterById(clusterId)

    @JvmOverloads
    fun assignClusterToWorkout(
        context: Context,
        workoutId: Long,
        clusterId: Long,
        forceIdentity: Boolean = false,
        customWorkoutName: String? = null
    ) {
        assignClusterToWorkoutInternal(
            context = context,
            workoutId = workoutId,
            clusterId = clusterId,
            forceIdentity = forceIdentity,
            customWorkoutName = customWorkoutName,
            explicitPreviousClusterId = null,
            skipTargetRecompute = false
        )
    }

    private fun assignClusterToWorkoutInternal(
        context: Context,
        workoutId: Long,
        clusterId: Long,
        forceIdentity: Boolean = false,
        customWorkoutName: String? = null,
        explicitPreviousClusterId: Long? = null,
        skipTargetRecompute: Boolean = false
    ) {
        synchronized(clusterLock) {
            if (clusterId <= 0L) {
                unassignClusterFromWorkout(context, workoutId)
                return
            }
            val workoutRepo = ClusterWorkoutDataPortRegistry.resolve(context)
            val previousClusterId = explicitPreviousClusterId?.takeIf { it > 0L }
                ?: workoutRepo.getWorkoutClusterId(workoutId)
            val cluster = dbManager.getClusterById(clusterId) ?: return

            // 1. Update WorkoutSummaries first so it remains the authoritative single source of truth
            val values = android.content.ContentValues().apply {
                put("clusterId", clusterId)
                val currentName = workoutRepo.getWorkoutName(workoutId)
                val fileBaseName = workoutRepo.getWorkoutFileBaseName(workoutId)
                if (customWorkoutName != null) {
                    put("exportName", customWorkoutName)
                } else if (forceIdentity || currentName.isNullOrBlank() || currentName.trim() == fileBaseName?.trim()) {
                    val displayCount = if (previousClusterId == clusterId) cluster.hitCount else cluster.hitCount + 1
                    put("exportName", formatClusterWorkoutName(context, cluster.name, displayCount, cluster.hasCounter))
                }
            }
            workoutRepo.updateWorkoutSummary(workoutId, values)

            // 2. Authoritatively recompute the former cluster when moving out (REQ-SET-139.1, ATT-9789)
            if (previousClusterId > 0L && previousClusterId != clusterId) {
                recomputeAndPersistCluster(context, workoutRepo, previousClusterId, removedCount = 1)
            }

            // 3. Reconcile target cluster centroid, hitCount, sport, and previewPaths
            val refreshedCluster = WorkoutClusterReconciler.recomputeTargetCluster(
                context = context,
                workoutRepo = workoutRepo,
                targetCluster = cluster,
                workoutId = workoutId,
                isSameCluster = previousClusterId == clusterId,
                skipTargetRecompute = skipTargetRecompute
            )
            dbManager.updateCluster(refreshedCluster)
            recordRecentTargetAssignment(workoutId, clusterId)
            applyIdentityAfterAssignment(context, workoutRepo, workoutId, cluster, forceIdentity)
        }
    }

    private fun applyIdentityAfterAssignment(
        context: Context,
        workoutRepo: ClusterWorkoutDataPort,
        workoutId: Long,
        cluster: WorkoutCluster,
        forceIdentity: Boolean
    ) {
        val sportStr = workoutRepo.getWorkoutSportString(workoutId)
        val currentBSport = safeEnumValueOf(sportStr, BSportType.UNKNOWN, TAG)
        val avgSpeed = workoutRepo.getWorkoutAvgSpeed(workoutId) ?: 0.0
        val discoveryManager = EquipmentAndSportTypeDiscoveryManager.getInstance(context)
        val hardwareIdentity = discoveryManager.resolveIdentity(workoutId, currentBSport, avgSpeed)
        when {
            !forceIdentity && hardwareIdentity.isHighConfidence -> {
                val effectiveIdentity = if (hardwareIdentity.canRefineWithCluster(cluster)) {
                    discoveryManager.refineIdentityWithCluster(hardwareIdentity, cluster)
                } else {
                    hardwareIdentity
                }
                workoutRepo.applyInferredIdentity(workoutId, effectiveIdentity)
            }
            cluster.probableSportId > 0 ->
                workoutRepo.applyInferredIdentity(workoutId, discoveryManager.inferIdentityFromSport(cluster.probableSportId))
            hardwareIdentity.sportId > 0 ->
                workoutRepo.applyInferredIdentity(workoutId, hardwareIdentity)
        }
    }

    /**
     * Unassigns a workout from its workout cluster, authoritatively recomputing the former
     * cluster's centroid, bounds, altitude extrema, sport, `hitCount`, and `previewPaths`
     * from surviving members (`REQ-SET-059`, `REQ-SET-139.2`, `ATT-9789`).
     */
    fun unassignClusterFromWorkout(context: Context, workoutId: Long) {
        synchronized(clusterLock) {
            val workoutRepo = ClusterWorkoutDataPortRegistry.resolve(context)
            val previousClusterId = workoutRepo.getWorkoutClusterId(workoutId)
            recentTargetAssignments.remove(workoutId)

            val values = android.content.ContentValues().apply {
                put("clusterId", -1L)
            }
            workoutRepo.updateWorkoutSummary(workoutId, values)

            if (previousClusterId > 0L) {
                recomputeAndPersistCluster(context, workoutRepo, previousClusterId, removedCount = 1)
            }
        }
        WorkoutClusterRepository.getInstance(context).refreshClustersAsync()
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
        if (newClusterId <= 0L) return -1L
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
        val newClusterId = synchronized(clusterLock) {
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
                name = uniqueName, probableSportId = sportId,
                startLat = start.latitude, startLng = start.longitude,
                endLat = end.latitude, endLng = end.longitude,
                maxDispLat = apex.latitude, maxDispLng = apex.longitude,
                refDistance = distance, hitCount = 0, bSportType = resolvedSportType,
                minLat = minLat, minLng = minLng, maxLat = maxLat, maxLng = maxLng,
                minAltLat = minAltPos?.latitude, minAltLng = minAltPos?.longitude,
                maxAltLat = maxAltPos?.latitude, maxAltLng = maxAltPos?.longitude
            )
            val insertedId = dbManager.insertCluster(newCluster)
            if (insertedId <= 0L) return -1L
            assignClusterToWorkout(
                context = context,
                workoutId = workoutId,
                clusterId = insertedId,
                forceIdentity = false
            )
            insertedId
        }
        ensureStartingLocationAnchor(start)
        return newClusterId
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
        migrateHistoryInternal(context, listener, clearExistingClusters = true)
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
            if (newClusterId <= 0L) {
                unassignClusterFromWorkout(context, workoutId)
                return
            }
            val workoutRepo = ClusterWorkoutDataPortRegistry.resolve(context)
            val effectiveSourceId = currentClusterId.takeIf { it > 0L } ?: workoutRepo.getWorkoutClusterId(workoutId)
            assignClusterToWorkoutInternal(
                context = context,
                workoutId = workoutId,
                clusterId = newClusterId,
                forceIdentity = false,
                customWorkoutName = null,
                explicitPreviousClusterId = effectiveSourceId,
                skipTargetRecompute = false
            )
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
        if (sourceId <= 0L || targetId <= 0L || sourceId == targetId) return false
        synchronized(clusterLock) {
            val sourceCluster = dbManager.getClusterById(sourceId) ?: return false
            val targetCluster = dbManager.getClusterById(targetId) ?: return false

            val workoutPort = ClusterWorkoutDataPortRegistry.resolve(context)
            val routesRepo = RoutesRepository.getInstance(context)
            // Canonical tx order: clusterLock -> WorkoutSummaries -> Routes -> RouteClusters (REQ-STB-048.4)
            workoutPort.runInTransaction {
                routesRepo.runInTransaction {
                    clusterRepo.runInTransaction {
                        // 1. Reassign workouts & routes
                        workoutPort.reassignClusterWorkouts(sourceId, targetId)
                        routesRepo.reassignClusterRoutes(sourceId, targetId)

                        // 2. Synthesize combined weighted centroid & statistics
                        val nSource = sourceCluster.hitCount
                        val nTarget = targetCluster.hitCount
                        val totalHits = nSource + nTarget

                        val updatedCluster = if (totalHits > 0) {
                            val wSrc = nSource.toDouble() / totalHits
                            val wTgt = nTarget.toDouble() / totalHits
                            val newMinAltLat = when {
                                targetCluster.minAltLat != null && sourceCluster.minAltLat != null ->
                                    targetCluster.minAltLat * wTgt + sourceCluster.minAltLat * wSrc
                                else -> targetCluster.minAltLat ?: sourceCluster.minAltLat
                            }
                            val newMinAltLng = when {
                                targetCluster.minAltLng != null && sourceCluster.minAltLng != null ->
                                    targetCluster.minAltLng * wTgt + sourceCluster.minAltLng * wSrc
                                else -> targetCluster.minAltLng ?: sourceCluster.minAltLng
                            }
                            val newMaxAltLat = when {
                                targetCluster.maxAltLat != null && sourceCluster.maxAltLat != null ->
                                    targetCluster.maxAltLat * wTgt + sourceCluster.maxAltLat * wSrc
                                else -> targetCluster.maxAltLat ?: sourceCluster.maxAltLat
                            }
                            val newMaxAltLng = when {
                                targetCluster.maxAltLng != null && sourceCluster.maxAltLng != null ->
                                    targetCluster.maxAltLng * wTgt + sourceCluster.maxAltLng * wSrc
                                else -> targetCluster.maxAltLng ?: sourceCluster.maxAltLng
                            }
                            val mostFrequentSport = workoutPort.getMostFrequentSportIdForCluster(targetId)
                            val sportId = if (mostFrequentSport != -1L) {
                                mostFrequentSport
                            } else {
                                targetCluster.probableSportId
                            }
                            val bSport = SportTypesRepository.getInstance(context).getBSportType(sportId)

                            targetCluster.copy(
                                hitCount = totalHits,
                                startLat = targetCluster.startLat * wTgt + sourceCluster.startLat * wSrc,
                                startLng = targetCluster.startLng * wTgt + sourceCluster.startLng * wSrc,
                                endLat = targetCluster.endLat * wTgt + sourceCluster.endLat * wSrc,
                                endLng = targetCluster.endLng * wTgt + sourceCluster.endLng * wSrc,
                                maxDispLat = targetCluster.maxDispLat * wTgt + sourceCluster.maxDispLat * wSrc,
                                maxDispLng = targetCluster.maxDispLng * wTgt + sourceCluster.maxDispLng * wSrc,
                                refDistance = targetCluster.refDistance * wTgt + sourceCluster.refDistance * wSrc,
                                minAltLat = newMinAltLat, minAltLng = newMinAltLng,
                                maxAltLat = newMaxAltLat, maxAltLng = newMaxAltLng,
                                minLat = listOfNotNull(targetCluster.minLat, sourceCluster.minLat).minOrNull(),
                                maxLat = listOfNotNull(targetCluster.maxLat, sourceCluster.maxLat).maxOrNull(),
                                minLng = listOfNotNull(targetCluster.minLng, sourceCluster.minLng).minOrNull(),
                                maxLng = listOfNotNull(targetCluster.maxLng, sourceCluster.maxLng).maxOrNull(),
                                previewPaths = (targetCluster.previewPaths + sourceCluster.previewPaths)
                                    .distinct().take(10),
                                probableSportId = sportId,
                                bSportType = bSport
                            )
                        } else {
                            targetCluster
                        }

                        dbManager.updateCluster(updatedCluster)
                        dbManager.deleteCluster(sourceId)
                    }
                }
            }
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
                clusterRepo.runInTransaction {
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
                            name = uniqueName, probableSportId = mostFrequentSport,
                            startLat = startLat, startLng = startLng, endLat = endLat, endLng = endLng,
                            maxDispLat = maxDispLat, maxDispLng = maxDispLng, refDistance = refDist,
                            hitCount = mCount, bSportType = bSport,
                            minLat = minLat, minLng = minLng, maxLat = maxLat, maxLng = maxLng,
                            minAltLat = minAltLat, minAltLng = minAltLng, maxAltLat = maxAltLat, maxAltLng = maxAltLng,
                            previewPaths = previewPaths, hasCounter = primaryCluster.hasCounter
                        )

                        val newClusterId = dbManager.insertCluster(newCluster)
                        check(newClusterId > 0L) { "Failed to insert split cluster '$uniqueName'" }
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

                    // Recalculate remaining primary cluster authoritatively (REQ-SET-139.2, ATT-9789)
                    recomputeAndPersistCluster(
                        context = context,
                        workoutRepo = workoutRepo,
                        clusterId = primaryClusterId,
                        preserveLifetimeHitCount = false,
                        removedCount = allSplitWorkoutIds.size
                    )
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
