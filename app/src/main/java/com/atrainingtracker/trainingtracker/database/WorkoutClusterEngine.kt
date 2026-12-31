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
import com.google.android.gms.maps.model.LatLng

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
    internal val storagePort: ClusterStoragePort get() = ClusterPersistencePorts.resolveStoragePort(appContext)
    private val clusterRepo get() = storagePort
    private val previewStationCache = ClusterPreviewStationCache()

    internal inner class ClusterDbGateway {
        fun getAllClusters(): List<WorkoutCluster> = clusterRepo.getAllClustersSync()
        fun getClusterById(id: Long): WorkoutCluster? = clusterRepo.getClusterByIdSync(id)
        fun getClusterByName(name: String): WorkoutCluster? = clusterRepo.getClusterByName(name)
        fun insertCluster(cluster: WorkoutCluster): Long =
            clusterRepo.insertCluster(cluster).also { id ->
                if (id > 0L) previewStationCache.invalidateCluster(id)
            }
        fun updateCluster(cluster: WorkoutCluster) {
            clusterRepo.updateClusterSync(cluster)
            previewStationCache.invalidateCluster(cluster.id)
        }
        fun deleteCluster(id: Long) {
            clusterRepo.deleteClusterSync(id)
            previewStationCache.invalidateCluster(id)
        }
        fun deleteClusterRowInTransaction(id: Long) {
            clusterRepo.deleteClusterRowInTransaction(id)
            previewStationCache.invalidateCluster(id)
        }
        fun deleteAllClusters() {
            clusterRepo.deleteAllClustersSync()
            previewStationCache.invalidateAll()
        }
        fun deleteAllClustersInTransaction() {
            clusterRepo.deleteAllClustersInTransaction()
            previewStationCache.invalidateAll()
        }
        fun isNameTaken(name: String, excludeId: Long = -1): Boolean = clusterRepo.isNameTaken(name, excludeId)
    }
    internal val dbGateway = ClusterDbGateway()
    private val dbManager get() = dbGateway
    internal val migrationLock = Any()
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
        private const val DEFAULT_TOL_ENDPOINTS_M = 500f
        private const val DEFAULT_TOL_APEX_M = 500f
        private const val DEFAULT_TOL_DISTANCE_RATIO = 0.25f
        private const val DEFAULT_TOL_ALT_M = 400f
        private val DEBUG = TrainingApplication.getDebug(true)
        const val MIN_VERTICAL_RELIEF_M = WorkoutClusterSimilarityMath.MIN_VERTICAL_RELIEF_M

        private fun safePositiveTolerance(raw: Float, fallback: Float): Float =
            if (raw.isFinite() && raw > 0f) raw else fallback

        @Volatile
        private var instance: WorkoutClusterEngine? = null

        @JvmStatic
        fun getInstance(context: Context): WorkoutClusterEngine {
            return instance ?: synchronized(this) {
                val appContext = context.applicationContext ?: context
                instance ?: WorkoutClusterEngine(appContext).also { instance = it }
            }
        }

        @JvmStatic
        @JvmOverloads
        @androidx.annotation.VisibleForTesting
        fun resetForTesting(newInstance: WorkoutClusterEngine? = null) {
            val previous = synchronized(this) {
                instance.also { instance = newInstance }
            }
            if (previous != null && previous !== newInstance) {
                previous.invalidatePreviewStationCache()
            }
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

    internal fun learnFromWorkoutInternal(
        start: LatLng, end: LatLng, apex: LatLng, distance: Double,
        userSpecifiedName: String, userSportId: Long, clusterIdOverride: Long = -1,
        minLat: Double? = null, minLng: Double? = null, maxLat: Double? = null, maxLng: Double? = null,
        minAltPos: LatLng? = null, maxAltPos: LatLng? = null,
        cachedClusters: MutableList<WorkoutCluster>? = null,
        minAltValue: Double? = null, maxAltValue: Double? = null, workoutPolyline: List<LatLng>? = null,
        deferredStartAnchors: MutableSet<LatLng>? = null
    ): Long = synchronized(clusterLock) {
        val workoutSportType = ClusterPersistencePorts.resolveSportTypePort(appContext).getBSportType(userSportId)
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
        val knownLocPort = ClusterPersistencePorts.resolveKnownLocationsPort(appContext)
        if (knownLocPort.getMyLocation(start) == null) {
            knownLocPort.recordWorkoutStart(start, null)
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

    internal fun recomputeAndPersistCluster(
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
    fun healAllClusterCentroidsAndPreviews(context: Context): Int =
        WorkoutClusterMigrationHelper.healAllClusterCentroidsAndPreviews(this, context)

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
        WorkoutClusterMutationHelper.recalculateClusterAnchors(this, context, cluster)
    }

    /**
     * One-time self-healing migration to recompute non-degenerate apex coordinates
     * for existing point-to-point (A->B) routes and update cluster centroids (REQ-DAT-039, ATT-6319, ATT-6686).
     *
     * @return Number of healed workout apex records.
     */
    fun healLegacyPointToPointApexes(context: Context): Int =
        WorkoutClusterMigrationHelper.healLegacyPointToPointApexes(this, context)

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
        val clusterId = WorkoutClusterMigrationHelper.learnFromRouteInternal(this, route, deferredStartAnchors = null)
        if (clusterId > 0L) {
            ensureStartingLocationAnchor(start)
        }
        return clusterId
    }

    /**
     * Read-only check returning `true` iff at least one valid route (`path.size >= 2`) or eligible
     * GPS workout (`distance > 100 m` with `START`/`END`/`APEX` extrema) lacks a valid cluster ID
     * present in `RouteClusters.db` (`REQ-STB-062.3`).
     */
    fun hasPendingHistoryMigration(context: Context): Boolean =
        WorkoutClusterHistoryMigrator.hasPendingHistoryMigration(context, this)

    /**
     * Non-monolithic, resumable chunked sync pass for cluster history (`REQ-STB-062.1`–`.2`, `REQ-STB-048.2`).
     */
    @JvmOverloads
    fun migrateHistory(context: Context, listener: ClusterMigrationListener? = null) {
        migrateHistoryInternal(context, listener, clearExistingClusters = false)
    }

    internal fun migrateHistoryInternal(
        context: Context,
        listener: ClusterMigrationListener?,
        clearExistingClusters: Boolean,
        batchSize: Int = WorkoutClusterHistoryMigrator.MIGRATION_BATCH_SIZE
    ) {
        WorkoutClusterHistoryMigrator.migrateHistory(context, this, listener, clearExistingClusters, batchSize)
    }

    internal fun getAllClustersSync(): List<WorkoutCluster> = dbManager.getAllClusters()
    internal fun insertClusterSync(cluster: WorkoutCluster): Long = dbManager.insertCluster(cluster)
    internal fun updateClusterSync(cluster: WorkoutCluster) = dbManager.updateCluster(cluster)
    internal fun deleteAllClustersSync() = dbManager.deleteAllClusters()
    internal fun deleteAllClustersInTransaction() = dbManager.deleteAllClustersInTransaction()
    internal fun <T> runClusterTransaction(block: () -> T): T = clusterRepo.runInTransaction(block)
    internal fun getWorkoutExtremaValueSync(
        workoutId: Long,
        sensorType: SensorType,
        extremaType: ExtremaType
    ): Double? = clusterRepo.getWorkoutExtremaValue(workoutId, sensorType, extremaType)

    internal fun assignClusterForMigration(
        context: Context,
        workoutId: Long,
        clusterId: Long,
        ignorePreviousCluster: Boolean = false
    ) {
        assignClusterToWorkoutInternal(
            context = context,
            workoutId = workoutId,
            clusterId = clusterId,
            skipTargetRecompute = true,
            ignorePreviousCluster = ignorePreviousCluster
        )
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

    internal fun assignClusterToWorkoutInternal(
        context: Context,
        workoutId: Long,
        clusterId: Long,
        forceIdentity: Boolean = false,
        customWorkoutName: String? = null,
        explicitPreviousClusterId: Long? = null,
        skipTargetRecompute: Boolean = false,
        ignorePreviousCluster: Boolean = false
    ) {
        synchronized(clusterLock) {
            if (clusterId <= 0L) {
                unassignClusterFromWorkout(context, workoutId)
                return
            }
            val workoutRepo = ClusterWorkoutDataPortRegistry.resolve(context)
            val previousClusterId = if (ignorePreviousCluster) {
                -1L
            } else {
                explicitPreviousClusterId?.takeIf { it > 0L }
                    ?: workoutRepo.getWorkoutClusterId(workoutId)
            }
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
        ClusterPersistencePorts.resolveStoragePort(context).refreshClustersAsync()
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
                val startLoc = ClusterPersistencePorts.resolveKnownLocationsPort(context).getMyLocation(start)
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
            bSportType = ClusterPersistencePorts.resolveSportTypePort(context).getBSportType(sportId),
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
                    val startLoc = ClusterPersistencePorts.resolveKnownLocationsPort(context).getMyLocation(start)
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

            val resolvedSportType = ClusterPersistencePorts.resolveSportTypePort(appContext).getBSportType(sportId)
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

        val tolEndpoints = safePositiveTolerance(TrainingApplication.getClusterTolEndpoints(), DEFAULT_TOL_ENDPOINTS_M)
        val tolApex = safePositiveTolerance(TrainingApplication.getClusterTolApex(), DEFAULT_TOL_APEX_M)
        val tolDistance = safePositiveTolerance(TrainingApplication.getClusterTolDistance(), DEFAULT_TOL_DISTANCE_RATIO)
        val distRatio = WorkoutClusterSimilarityMath.computeDistanceRatio(
            distance, cluster.refDistance, tolDistance.toDouble()
        )
        var totalScore = if (useAlt) {
            val rawTolAlt = try {
                TrainingApplication.getClusterTolAltitudePos()
            } catch (e: Exception) {
                DEFAULT_TOL_ALT_M
            }
            val tolAlt = safePositiveTolerance(rawTolAlt, DEFAULT_TOL_ALT_M)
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
    fun mergeClusters(context: Context, sourceId: Long, targetId: Long): Boolean =
        WorkoutClusterMutationHelper.mergeClusters(this, context, sourceId, targetId)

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
    ): List<Long> =
        WorkoutClusterMutationHelper.splitCluster(this, context, primaryClusterId, variantsToSplit, renameWorkouts)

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
    ): Long =
        WorkoutClusterMutationHelper.manuallyCreateCluster(this, appContext, name, sportId, start, end, apex, distance)

    private fun isDefaultName(name: String): Boolean =
        WorkoutClusterMutationHelper.isDefaultName(appContext, name)
}
