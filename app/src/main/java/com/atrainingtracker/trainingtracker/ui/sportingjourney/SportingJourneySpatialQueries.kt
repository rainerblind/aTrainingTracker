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

package com.atrainingtracker.trainingtracker.ui.sportingjourney

import android.database.sqlite.SQLiteDatabase
import com.atrainingtracker.trainingtracker.climbs.ClimbCategory
import com.atrainingtracker.trainingtracker.routes.GeoUtils

private const val SPATIAL_METERS_PER_KM = 1000.0
private const val SPATIAL_MARGIN_DEG = 0.002 // ~220 m tolerance for bounding-box containment
private const val MAX_TOP_LOCATIONS = 3
private const val METERS_PER_LAT_DEG = 111_000.0
private const val MIN_LOCATION_RADIUS_M = 200
private const val CLUSTER_MERGE_RATIO = 0.18
private const val CLUSTER_MIN_MERGE_KM = 2.0
private const val CLUSTER_MAX_MERGE_KM = 250.0
private const val MAX_CLUSTERS_PER_ZONE = 40
private const val NO_CLUSTER_ID = -1L
private const val RANK_HC = 0
private const val RANK_CAT_1 = 1
private const val RANK_CAT_2 = 2
private const val RANK_CAT_3 = 3
private const val RANK_CAT_4 = 4
private const val RANK_UNCATEGORIZED = 5

internal data class WorkoutSpatialEnvelope(
    val workoutId: Long,
    val workoutName: String,
    val ascendingM: Int,
    val minLat: Double,
    val minLng: Double,
    val maxLat: Double,
    val maxLng: Double,
    val clusterId: Long = NO_CLUSTER_ID
) {
    val centerLat: Double get() = (minLat + maxLat) / 2.0
    val centerLng: Double get() = (minLng + maxLng) / 2.0

    fun containsPoint(lat: Double, lng: Double, marginDeg: Double = SPATIAL_MARGIN_DEG): Boolean =
        lat in (minLat - marginDeg)..(maxLat + marginDeg) &&
            lng in (minLng - marginDeg)..(maxLng + marginDeg)
}

internal data class ClimbMeta(
    val name: String,
    val category: ClimbCategory,
    val startLat: Double,
    val startLng: Double,
    val endLat: Double,
    val endLng: Double,
    val distanceMeters: Double,
    val elevationGainMeters: Double,
    val avgGradePercent: Double
)

internal data class KnownLocationMeta(
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Int,
    val hitCount: Int,
    val isHome: Boolean
)

internal data class ClusterMeta(
    val id: Long,
    val name: String,
    val refDistanceMeters: Double
)

/**
 * Spatial & cross-database aggregation queries for Categorized Climbs Conquered (Pillar 4)
 * and Geographic Footprint & Home Turf (Pillar 5) (`REQ-SPT-007.4`, `REQ-SPT-007.5`, `ATT-9840`).
 *
 * Strictly decoupled from persistence manager singletons (`REQ-PRO-050.1`).
 */
internal object SportingJourneySpatialQueries {

    fun queryWorkoutEnvelopes(
        db: SQLiteDatabase,
        schema: InsightQuerySchema,
        filter: InsightQueryFilter
    ): List<WorkoutSpatialEnvelope> {
        val query = """
            SELECT ${schema.idCol},
                   ${schema.nameCol},
                   ${schema.ascendingCol},
                   ${schema.boundMinLatCol},
                   ${schema.boundMinLngCol},
                   ${schema.boundMaxLatCol},
                   ${schema.boundMaxLngCol},
                   ${schema.clusterIdCol}
            FROM ${schema.table}
            WHERE ${filter.whereSql}
              AND ${schema.boundMinLatCol} IS NOT NULL
              AND ${schema.boundMinLngCol} IS NOT NULL
              AND ${schema.boundMaxLatCol} IS NOT NULL
              AND ${schema.boundMaxLngCol} IS NOT NULL
            ORDER BY ${schema.timeStartCol} DESC
        """.trimIndent()
        return try {
            db.rawQuery(query, filter.argsArray).use { cursor -> readEnvelopesCursor(cursor, schema) }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun readEnvelopesCursor(
        cursor: android.database.Cursor,
        schema: InsightQuerySchema
    ): List<WorkoutSpatialEnvelope> {
        val result = mutableListOf<WorkoutSpatialEnvelope>()
        val idIdx = cursor.getColumnIndexOrThrow(schema.idCol)
        val nameIdx = cursor.getColumnIndexOrThrow(schema.nameCol)
        val ascIdx = cursor.getColumnIndexOrThrow(schema.ascendingCol)
        val minLatIdx = cursor.getColumnIndexOrThrow(schema.boundMinLatCol)
        val minLngIdx = cursor.getColumnIndexOrThrow(schema.boundMinLngCol)
        val maxLatIdx = cursor.getColumnIndexOrThrow(schema.boundMaxLatCol)
        val maxLngIdx = cursor.getColumnIndexOrThrow(schema.boundMaxLngCol)
        val clusterIdIdx = cursor.getColumnIndex(schema.clusterIdCol)
        while (cursor.moveToNext()) {
            val minLat = cursor.getDouble(minLatIdx)
            val minLng = cursor.getDouble(minLngIdx)
            val maxLat = cursor.getDouble(maxLatIdx)
            val maxLng = cursor.getDouble(maxLngIdx)
            if (isValidEnvelope(minLat, minLng, maxLat, maxLng)) {
                val rawName = if (!cursor.isNull(nameIdx)) cursor.getString(nameIdx).orEmpty().trim() else ""
                val clusterId = if (clusterIdIdx >= 0 && !cursor.isNull(clusterIdIdx)) {
                    cursor.getLong(clusterIdIdx)
                } else {
                    NO_CLUSTER_ID
                }
                result.add(
                    WorkoutSpatialEnvelope(
                        workoutId = cursor.getLong(idIdx),
                        workoutName = rawName,
                        ascendingM = cursor.getInt(ascIdx).coerceAtLeast(0),
                        minLat = minOf(minLat, maxLat),
                        minLng = minOf(minLng, maxLng),
                        maxLat = maxOf(minLat, maxLat),
                        maxLng = maxOf(minLng, maxLng),
                        clusterId = clusterId
                    )
                )
            }
        }
        return result
    }

    fun buildClimbsSummary(
        allClimbs: List<ClimbMeta>,
        envelopes: List<WorkoutSpatialEnvelope>,
        filter: InsightQueryFilter,
        totalWorkouts: Int
    ): SportingClimbsSummary? {
        val matchedPairs = matchCategorizedClimbs(allClimbs, envelopes, filter, totalWorkouts)
        return if (matchedPairs.isEmpty()) {
            null
        } else {
            aggregateClimbsSummary(matchedPairs)
        }
    }

    private fun matchCategorizedClimbs(
        allClimbs: List<ClimbMeta>,
        envelopes: List<WorkoutSpatialEnvelope>,
        filter: InsightQueryFilter,
        totalWorkouts: Int
    ): List<Pair<ClimbMeta, WorkoutSpatialEnvelope?>> {
        val categorized = if (totalWorkouts > 0) {
            allClimbs.filter { it.category != ClimbCategory.UNCATEGORIZED }
        } else {
            emptyList()
        }
        return when {
            categorized.isEmpty() -> emptyList()
            envelopes.isNotEmpty() -> categorized.mapNotNull { climb ->
                val matchingWorkout = envelopes
                    .filter { env ->
                        env.containsPoint(climb.startLat, climb.startLng) &&
                            env.containsPoint(climb.endLat, climb.endLng)
                    }
                    .maxByOrNull { it.ascendingM }
                matchingWorkout?.let { climb to it }
            }
            filter.horizon is SportingHorizon.AllTime && filter.sportFilter != SportingSportFilter.RUNNING ->
                categorized.map { it to null }
            else -> emptyList()
        }
    }

    private fun aggregateClimbsSummary(
        matchedPairs: List<Pair<ClimbMeta, WorkoutSpatialEnvelope?>>
    ): SportingClimbsSummary {
        val hardestPair = matchedPairs.minWithOrNull(
            compareBy<Pair<ClimbMeta, WorkoutSpatialEnvelope?>>(
                { climbDifficultyRank(it.first.category) },
                { -it.first.elevationGainMeters },
                { -it.first.distanceMeters }
            )
        )
        val spotlight = hardestPair?.let { (climb, workout) ->
            SportingClimbSpotlight(
                name = climb.name,
                category = climb.category,
                distanceMeters = climb.distanceMeters,
                elevationGainMeters = climb.elevationGainMeters,
                avgGradePercent = climb.avgGradePercent,
                workoutId = workout?.workoutId,
                workoutName = workout?.workoutName?.takeIf { it.isNotBlank() }
            )
        }
        return SportingClimbsSummary(
            totalCategorizedClimbs = matchedPairs.size,
            hcCount = matchedPairs.count { it.first.category == ClimbCategory.HC },
            cat1Count = matchedPairs.count { it.first.category == ClimbCategory.CAT_1 },
            cat2Count = matchedPairs.count { it.first.category == ClimbCategory.CAT_2 },
            cat3Count = matchedPairs.count { it.first.category == ClimbCategory.CAT_3 },
            cat4Count = matchedPairs.count { it.first.category == ClimbCategory.CAT_4 },
            spotlightClimb = spotlight
        )
    }

    fun buildGeographicFootprint(
        db: SQLiteDatabase,
        schema: InsightQuerySchema,
        filter: InsightQueryFilter,
        envelopes: List<WorkoutSpatialEnvelope>,
        knownLocations: List<KnownLocationMeta>,
        clusterLookup: (Long) -> ClusterMeta?,
        totalWorkouts: Int
    ): SportingGeographicFootprint? {
        if (totalWorkouts <= 0) return null
        val topLocations = rankTopKnownLocations(knownLocations, envelopes, filter)
        val favoriteRoute = queryFavoriteRouteCluster(db, schema, filter, clusterLookup)
        val radarResult = buildAdaptiveFootprintClusters(envelopes, knownLocations, clusterLookup)

        val footprint = SportingGeographicFootprint(
            topLocations = topLocations,
            favoriteRoute = favoriteRoute,
            clusters = radarResult.clusters,
            maxRadiusKm = radarResult.maxRadiusKm,
            isHomeAnchor = radarResult.isHomeAnchor,
            anchorLabel = radarResult.anchorLabel,
            geographicSpanKm = radarResult.maxRadiusKm
        )
        return footprint.takeIf { it.hasContent }
    }

    private fun rankTopKnownLocations(
        locations: List<KnownLocationMeta>,
        envelopes: List<WorkoutSpatialEnvelope>,
        filter: InsightQueryFilter
    ): List<SportingLocationSpotlight> {
        val validLocations = locations.filter {
            it.name.isNotBlank() && GeoUtils.isValidGpsCoordinate(it.latitude, it.longitude)
        }
        if (validLocations.isEmpty()) return emptyList()

        val ranked = if (envelopes.isNotEmpty()) {
            validLocations.mapNotNull { loc ->
                val radiusDeg = (loc.radiusMeters.coerceAtLeast(MIN_LOCATION_RADIUS_M) / METERS_PER_LAT_DEG)
                    .coerceAtLeast(SPATIAL_MARGIN_DEG)
                val visits = envelopes.count { env -> env.containsPoint(loc.latitude, loc.longitude, radiusDeg) }
                if (visits > 0) {
                    SportingLocationSpotlight(name = loc.name.trim(), visitCount = visits, isHome = loc.isHome)
                } else {
                    null
                }
            }
        } else if (filter.horizon is SportingHorizon.AllTime && filter.sportFilter == SportingSportFilter.ALL) {
            validLocations
                .filter { it.hitCount > 0 }
                .map { SportingLocationSpotlight(name = it.name.trim(), visitCount = it.hitCount, isHome = it.isHome) }
        } else {
            emptyList()
        }

        return ranked
            .sortedWith(compareByDescending<SportingLocationSpotlight> { it.visitCount }.thenBy { it.name })
            .take(MAX_TOP_LOCATIONS)
    }

    private fun queryFavoriteRouteCluster(
        db: SQLiteDatabase,
        schema: InsightQuerySchema,
        filter: InsightQueryFilter,
        clusterLookup: (Long) -> ClusterMeta?
    ): SportingRouteSpotlight? {
        val query = """
            SELECT ${schema.clusterIdCol} AS c_id,
                   COUNT(*) AS visits,
                   AVG(${schema.distanceCol}) AS avg_dist
            FROM ${schema.table}
            WHERE ${filter.whereSql} AND ${schema.clusterIdCol} > 0
            GROUP BY ${schema.clusterIdCol}
            ORDER BY visits DESC, avg_dist DESC
        """.trimIndent()
        return try {
            db.rawQuery(query, filter.argsArray).use { cursor ->
                readFavoriteRouteCursor(cursor, db, schema, filter, clusterLookup)
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun readFavoriteRouteCursor(
        cursor: android.database.Cursor,
        db: SQLiteDatabase,
        schema: InsightQuerySchema,
        filter: InsightQueryFilter,
        clusterLookup: (Long) -> ClusterMeta?
    ): SportingRouteSpotlight? {
        val cIdIdx = cursor.getColumnIndexOrThrow("c_id")
        val visitsIdx = cursor.getColumnIndexOrThrow("visits")
        val avgDistIdx = cursor.getColumnIndexOrThrow("avg_dist")
        while (cursor.moveToNext()) {
            val clusterId = cursor.getLong(cIdIdx)
            val meta = clusterLookup(clusterId)
            if (meta != null && meta.name.isNotBlank()) {
                val distanceMeters = if (meta.refDistanceMeters > 0.0) {
                    meta.refDistanceMeters
                } else {
                    cursor.getDouble(avgDistIdx)
                }
                return SportingRouteSpotlight(
                    clusterId = clusterId,
                    name = meta.name.trim(),
                    visitCount = cursor.getInt(visitsIdx),
                    distanceKm = distanceMeters / SPATIAL_METERS_PER_KM,
                    latestWorkoutId = queryLatestWorkoutIdForCluster(db, schema, filter, clusterId)
                )
            }
        }
        return null
    }

    private fun queryLatestWorkoutIdForCluster(
        db: SQLiteDatabase,
        schema: InsightQuerySchema,
        filter: InsightQueryFilter,
        clusterId: Long
    ): Long? {
        val query = """
            SELECT ${schema.idCol}
            FROM ${schema.table}
            WHERE ${filter.whereSql} AND ${schema.clusterIdCol} = ?
            ORDER BY ${schema.timeStartCol} DESC
            LIMIT 1
        """.trimIndent()
        val combinedArgs = (filter.argsArray?.toList().orEmpty() + clusterId.toString()).toTypedArray()
        return try {
            db.rawQuery(query, combinedArgs).use { cursor ->
                if (cursor.moveToFirst()) cursor.getLong(0) else null
            }
        } catch (_: Throwable) {
            null
        }
    }

    internal fun buildAdaptiveFootprintClusters(
        envelopes: List<WorkoutSpatialEnvelope>,
        knownLocations: List<KnownLocationMeta>,
        clusterLookup: (Long) -> ClusterMeta? = { null }
    ): FootprintClusterResult {
        val validEnvelopes = envelopes.filter { GeoUtils.isValidGpsCoordinate(it.centerLat, it.centerLng) }
        if (validEnvelopes.isEmpty()) return FootprintClusterResult()

        val origin = resolveOriginAnchor(knownLocations, validEnvelopes)
        val routeClusterBuckets = LinkedHashMap<Long, MutableFootprintCluster>()
        val unlinkedBucketsByZone = FootprintDistanceZone.entries.associateWith {
            mutableListOf<MutableFootprintCluster>()
        }
        var maxRadiusKm = 0.0

        for (env in validEnvelopes) {
            val distFromOriginKm = SportingJourneyCalculator.calculateHaversineKm(
                origin.latitude,
                origin.longitude,
                env.centerLat,
                env.centerLng
            )
            if (distFromOriginKm > maxRadiusKm) {
                maxRadiusKm = distFromOriginKm
            }
            val linkedMeta = resolveValidClusterMeta(env.clusterId, clusterLookup)
            if (linkedMeta != null) {
                addEnvelopeToRouteCluster(env, linkedMeta, routeClusterBuckets)
            } else {
                val zone = SportingJourneyPolarRadarMath.classifyFootprintZone(distFromOriginKm)
                val mergeRadiusKm = (distFromOriginKm * CLUSTER_MERGE_RATIO)
                    .coerceIn(CLUSTER_MIN_MERGE_KM, CLUSTER_MAX_MERGE_KM)
                mergeEnvelopeIntoZone(env, unlinkedBucketsByZone.getValue(zone), mergeRadiusKm)
            }
        }

        val clusters = finalizeFootprintClusters(routeClusterBuckets, unlinkedBucketsByZone, origin)
        return FootprintClusterResult(
            clusters = clusters,
            maxRadiusKm = maxRadiusKm,
            isHomeAnchor = origin.isHome,
            anchorLabel = origin.label
        )
    }

    private fun resolveValidClusterMeta(
        clusterId: Long,
        clusterLookup: (Long) -> ClusterMeta?
    ): ClusterMeta? = if (clusterId > 0L) {
        clusterLookup(clusterId)?.takeIf { it.name.isNotBlank() }
    } else {
        null
    }

    private fun addEnvelopeToRouteCluster(
        env: WorkoutSpatialEnvelope,
        meta: ClusterMeta,
        routeClusterBuckets: MutableMap<Long, MutableFootprintCluster>
    ) {
        val existing = routeClusterBuckets[env.clusterId]
        if (existing != null) {
            existing.addEnvelope(env)
        } else {
            routeClusterBuckets[env.clusterId] = MutableFootprintCluster(
                first = env,
                routeClusterId = env.clusterId,
                fixedLabel = meta.name.trim()
            )
        }
    }

    private fun resolveOriginAnchor(
        knownLocations: List<KnownLocationMeta>,
        validEnvelopes: List<WorkoutSpatialEnvelope>
    ): FootprintOriginAnchor {
        val homeLocation = knownLocations
            .filter { it.isHome && GeoUtils.isValidGpsCoordinate(it.latitude, it.longitude) }
            .maxByOrNull { it.hitCount }
        return if (homeLocation != null) {
            FootprintOriginAnchor(
                latitude = homeLocation.latitude,
                longitude = homeLocation.longitude,
                isHome = true,
                label = homeLocation.name.trim().takeIf { it.isNotBlank() }
            )
        } else {
            val sortedLats = validEnvelopes.map { it.centerLat }.sorted()
            val sortedLngs = validEnvelopes.map { it.centerLng }.sorted()
            FootprintOriginAnchor(
                latitude = computeMedian(sortedLats),
                longitude = computeMedian(sortedLngs),
                isHome = false,
                label = null
            )
        }
    }

    private fun computeMedian(sorted: List<Double>): Double {
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) {
            sorted[mid]
        } else {
            (sorted[mid - 1] + sorted[mid]) / 2.0
        }
    }

    private fun mergeEnvelopeIntoZone(
        env: WorkoutSpatialEnvelope,
        zoneBuckets: MutableList<MutableFootprintCluster>,
        mergeRadiusKm: Double
    ) {
        var bestBucket: MutableFootprintCluster? = null
        var bestDistKm = Double.POSITIVE_INFINITY
        for (bucket in zoneBuckets) {
            val dKm = SportingJourneyCalculator.calculateHaversineKm(
                bucket.centroidLat,
                bucket.centroidLng,
                env.centerLat,
                env.centerLng
            )
            if (dKm < bestDistKm) {
                bestDistKm = dKm
                bestBucket = bucket
            }
        }
        if (bestBucket != null && (bestDistKm <= mergeRadiusKm || zoneBuckets.size >= MAX_CLUSTERS_PER_ZONE)) {
            bestBucket.addEnvelope(env)
        } else {
            zoneBuckets.add(MutableFootprintCluster(env))
        }
    }

    private fun finalizeFootprintClusters(
        routeClusterBuckets: Map<Long, MutableFootprintCluster>,
        unlinkedBucketsByZone: Map<FootprintDistanceZone, MutableList<MutableFootprintCluster>>,
        origin: FootprintOriginAnchor
    ): List<SportingFootprintCluster> {
        val finalized = mutableListOf<SportingFootprintCluster>()
        var nextId = 1
        for (bucket in routeClusterBuckets.values) {
            finalized.add(buildFinalizedCluster(nextId++, bucket, forcedZone = null, origin = origin))
        }
        for (zone in FootprintDistanceZone.entries) {
            for (bucket in unlinkedBucketsByZone[zone].orEmpty()) {
                finalized.add(buildFinalizedCluster(nextId++, bucket, forcedZone = zone, origin = origin))
            }
        }
        return finalized.sortedWith(
            compareByDescending<SportingFootprintCluster> { it.distanceKm }
                .thenByDescending { it.workoutCount }
                .thenByDescending { it.isRouteCluster }
                .thenBy { it.label }
        )
    }

    private fun buildFinalizedCluster(
        id: Int,
        bucket: MutableFootprintCluster,
        forcedZone: FootprintDistanceZone?,
        origin: FootprintOriginAnchor
    ): SportingFootprintCluster {
        val cLat = bucket.centroidLat
        val cLng = bucket.centroidLng
        val distKm = SportingJourneyCalculator.calculateHaversineKm(
            origin.latitude,
            origin.longitude,
            cLat,
            cLng
        )
        val bearingDeg = SportingJourneyPolarRadarMath.calculateFlatMapBearingDeg(
            origin.latitude,
            origin.longitude,
            cLat,
            cLng
        )
        val resolvedZone = forcedZone ?: SportingJourneyPolarRadarMath.classifyFootprintZone(distKm)
        return SportingFootprintCluster(
            id = id,
            workoutCount = bucket.workoutCount,
            distanceKm = distKm,
            bearingDeg = bearingDeg,
            zone = resolvedZone,
            label = bucket.fixedLabel ?: bucket.resolveRepresentativeLabel(),
            latestWorkoutId = bucket.latestWorkoutId,
            workoutIds = bucket.workoutIds,
            routeClusterId = bucket.routeClusterId
        )
    }

    private fun isValidEnvelope(minLat: Double, minLng: Double, maxLat: Double, maxLng: Double): Boolean =
        GeoUtils.isValidGpsCoordinate(minLat, minLng) && GeoUtils.isValidGpsCoordinate(maxLat, maxLng)

    private fun climbDifficultyRank(category: ClimbCategory): Int = when (category) {
        ClimbCategory.HC -> RANK_HC
        ClimbCategory.CAT_1 -> RANK_CAT_1
        ClimbCategory.CAT_2 -> RANK_CAT_2
        ClimbCategory.CAT_3 -> RANK_CAT_3
        ClimbCategory.CAT_4 -> RANK_CAT_4
        ClimbCategory.UNCATEGORIZED -> RANK_UNCATEGORIZED
    }
}

internal data class FootprintClusterResult(
    val clusters: List<SportingFootprintCluster> = emptyList(),
    val maxRadiusKm: Double = 0.0,
    val isHomeAnchor: Boolean = false,
    val anchorLabel: String? = null
)

private data class FootprintOriginAnchor(
    val latitude: Double,
    val longitude: Double,
    val isHome: Boolean,
    val label: String?
)

private class MutableFootprintCluster(
    first: WorkoutSpatialEnvelope,
    val routeClusterId: Long? = null,
    val fixedLabel: String? = null
) {
    var workoutCount: Int = 1
        private set
    private var sumLat: Double = first.centerLat
    private var sumLng: Double = first.centerLng
    val latestWorkoutId: Long = first.workoutId
    private val _workoutIds = LinkedHashSet<Long>().apply { add(first.workoutId) }
    private val nameCounts = LinkedHashMap<String, Int>()

    val workoutIds: List<Long> get() = _workoutIds.toList()
    val centroidLat: Double get() = sumLat / workoutCount.toDouble()
    val centroidLng: Double get() = sumLng / workoutCount.toDouble()

    init {
        recordName(first.workoutName)
    }

    fun addEnvelope(env: WorkoutSpatialEnvelope) {
        workoutCount++
        sumLat += env.centerLat
        sumLng += env.centerLng
        _workoutIds.add(env.workoutId)
        recordName(env.workoutName)
    }

    fun resolveRepresentativeLabel(): String {
        var bestName = ""
        var bestCount = 0
        for ((name, count) in nameCounts) {
            if (count > bestCount) {
                bestCount = count
                bestName = name
            }
        }
        return bestName
    }

    private fun recordName(rawName: String) {
        val trimmed = rawName.trim()
        if (trimmed.isNotEmpty()) {
            nameCounts[trimmed] = (nameCounts[trimmed] ?: 0) + 1
        }
    }
}
