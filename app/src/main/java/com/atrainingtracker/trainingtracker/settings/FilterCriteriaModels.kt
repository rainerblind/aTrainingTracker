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

package com.atrainingtracker.trainingtracker.settings

import androidx.compose.runtime.Immutable
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.RouteSource
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.database.WorkoutSource
import com.atrainingtracker.trainingtracker.segments.SegmentWithPath
import com.atrainingtracker.util.safeEnumValueOfOrNull
import com.google.android.gms.maps.model.LatLng
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime

private const val DEFAULT_START_LOCATION_RADIUS_M = 200.0

/**
 * Domain projection of a workout session used by [WorkoutFilterCriteria.matches] without
 * coupling `settings/` upward to `ui.aftermath.WorkoutData` (`REQ-ARC-012.2`).
 */
interface FilterableWorkout {
    val id: Long
    val workoutName: String
    val description: String?
    val goal: String?
    val method: String?
    val sportName: String
    val equipmentName: String?
    val localDateTime: LocalDateTime
    val startTimeS: Long
    val bSportType: BSportType
    val sportId: Long
    val equipmentId: Long
    val commute: Boolean
    val trainer: Boolean
    val race: Boolean
    val epic: Boolean
    val mapPolyline: String
    val totalDistance: Double
    val activeTimeSec: Long
    val ascentMeters: Long
    val startLatLng: LatLng?
    val clusterId: Long
    val source: WorkoutSource
}

/**
 * Immutable domain model representing multi-dimensional filter criteria for workout lists (`REQ-ARC-012.2`).
 */
@Immutable
data class WorkoutFilterCriteria(
    val query: String = "",
    val year: Int? = null,
    val month: Int? = null,
    val startDateS: Long? = null,
    val endDateS: Long? = null,
    val sportTypeId: Long? = null,
    val equipmentId: Long? = null,
    val isCommute: Boolean? = null,
    val isTrainer: Boolean? = null,
    val isRace: Boolean? = null,
    val isEpic: Boolean? = null,
    val hasGpsTrack: Boolean? = null,
    val minDistanceMeters: Double? = null,
    val maxDistanceMeters: Double? = null,
    val minDurationSec: Long? = null,
    val maxDurationSec: Long? = null,
    val minElevationGainMeters: Double? = null,
    val maxElevationGainMeters: Double? = null,
    val startLocationName: String? = null,
    val startLocationLat: Double? = null,
    val startLocationLng: Double? = null,
    val startLocationRadiusM: Double? = null,
    val clusterId: Long? = null,
    val clusterName: String? = null,
    val source: WorkoutSource? = null,
    val bSportType: BSportType? = null,
    val workoutIds: Set<Long>? = null,
    val workoutIdsLabel: String? = null
) {
    val activeFilterCount: Int
        get() = listOf(
            query.isNotBlank(),
            year != null || month != null || startDateS != null || endDateS != null,
            bSportType != null,
            sportTypeId != null,
            equipmentId != null,
            isCommute != null,
            isTrainer != null,
            isRace != null,
            isEpic != null,
            hasGpsTrack == true,
            minDistanceMeters != null || maxDistanceMeters != null,
            minDurationSec != null || maxDurationSec != null,
            minElevationGainMeters != null || maxElevationGainMeters != null,
            startLocationLat != null && startLocationLng != null,
            clusterId != null,
            source != null,
            !workoutIds.isNullOrEmpty()
        ).count { it }

    val isEmpty: Boolean
        get() = activeFilterCount == 0

    val isNotEmpty: Boolean
        get() = !isEmpty

    fun matches(workout: FilterableWorkout): Boolean =
        matchesTextQuery(workout) &&
            matchesTemporalAndIdentity(workout) &&
            matchesFlags(workout) &&
            matchesMetricsAndGeofence(workout)

    private fun matchesTextQuery(workout: FilterableWorkout): Boolean {
        if (query.isBlank()) return true
        val q = query.trim().lowercase()
        return workout.workoutName.lowercase().contains(q) ||
            workout.description?.lowercase()?.contains(q) == true ||
            workout.goal?.lowercase()?.contains(q) == true ||
            workout.method?.lowercase()?.contains(q) == true ||
            workout.sportName.lowercase().contains(q) ||
            workout.equipmentName?.lowercase()?.contains(q) == true
    }

    private fun matchesTemporalAndIdentity(workout: FilterableWorkout): Boolean =
        matchesDateRange(workout) && matchesIdentity(workout)

    private fun matchesDateRange(workout: FilterableWorkout): Boolean =
        (year == null || workout.localDateTime.year == year) &&
            (month == null || workout.localDateTime.monthValue == month) &&
            (startDateS == null || workout.startTimeS >= startDateS) &&
            (endDateS == null || workout.startTimeS <= endDateS)

    private fun matchesIdentity(workout: FilterableWorkout): Boolean =
        (bSportType == null || workout.bSportType == bSportType) &&
            (sportTypeId == null || workout.sportId == sportTypeId) &&
            (equipmentId == null || workout.equipmentId == equipmentId) &&
            (clusterId == null || workout.clusterId == clusterId) &&
            (source == null || workout.source == source) &&
            (workoutIds.isNullOrEmpty() || workout.id in workoutIds)

    private fun matchesFlags(workout: FilterableWorkout): Boolean =
        (isCommute == null || workout.commute == isCommute) &&
            (isTrainer == null || workout.trainer == isTrainer) &&
            (isRace == null || workout.race == isRace) &&
            (isEpic == null || workout.epic == isEpic) &&
            (hasGpsTrack != true || workout.mapPolyline.isNotEmpty())

    private fun matchesMetricsAndGeofence(workout: FilterableWorkout): Boolean =
        matchesMetrics(workout) && matchesStartGeofence(workout)

    private fun matchesMetrics(workout: FilterableWorkout): Boolean =
        (minDistanceMeters == null || workout.totalDistance >= minDistanceMeters) &&
            (maxDistanceMeters == null || workout.totalDistance <= maxDistanceMeters) &&
            (minDurationSec == null || workout.activeTimeSec >= minDurationSec) &&
            (maxDurationSec == null || workout.activeTimeSec <= maxDurationSec) &&
            (minElevationGainMeters == null || workout.ascentMeters >= minElevationGainMeters) &&
            (maxElevationGainMeters == null || workout.ascentMeters <= maxElevationGainMeters)

    private fun matchesStartGeofence(workout: FilterableWorkout): Boolean {
        val lat = startLocationLat
        val lng = startLocationLng
        if (lat == null || lng == null) return true
        val start = workout.startLatLng
        val radius = startLocationRadiusM ?: DEFAULT_START_LOCATION_RADIUS_M
        return start != null && WorkoutClusterEngine.distanceBetween(start, LatLng(lat, lng)) <= radius
    }

    fun toJson(): String {
        val json = JSONObject()
        writeTemporalAndIdentityToJson(json)
        writeMetricsAndGeoToJson(json)
        return json.toString()
    }

    private fun writeTemporalAndIdentityToJson(json: JSONObject) {
        if (query.isNotBlank()) json.put("query", query)
        json.putIfNotNull("year", year)
        json.putIfNotNull("month", month)
        json.putIfNotNull("startDateS", startDateS)
        json.putIfNotNull("endDateS", endDateS)
        json.putIfNotNull("sportTypeId", sportTypeId)
        json.putIfNotNull("equipmentId", equipmentId)
        json.putIfNotNull("isCommute", isCommute)
        json.putIfNotNull("isTrainer", isTrainer)
        json.putIfNotNull("isRace", isRace)
        json.putIfNotNull("isEpic", isEpic)
        json.putIfNotNull("hasGpsTrack", hasGpsTrack)
        json.putIfNotNull("clusterId", clusterId)
        json.putIfNotNull("clusterName", clusterName)
        json.putIfNotNull("source", source?.name)
        json.putIfNotNull("bSportType", bSportType?.name)
    }

    private fun writeMetricsAndGeoToJson(json: JSONObject) {
        json.putIfNotNull("minDistanceMeters", minDistanceMeters)
        json.putIfNotNull("maxDistanceMeters", maxDistanceMeters)
        json.putIfNotNull("minDurationSec", minDurationSec)
        json.putIfNotNull("maxDurationSec", maxDurationSec)
        json.putIfNotNull("minElevationGainMeters", minElevationGainMeters)
        json.putIfNotNull("maxElevationGainMeters", maxElevationGainMeters)
        json.putIfNotNull("startLocationName", startLocationName)
        json.putIfNotNull("startLocationLat", startLocationLat)
        json.putIfNotNull("startLocationLng", startLocationLng)
        json.putIfNotNull("startLocationRadiusM", startLocationRadiusM)
        val ids = workoutIds?.takeIf { it.isNotEmpty() } ?: return
        json.put("workoutIds", JSONArray().apply { ids.forEach { put(it) } })
        json.putIfNotNull("workoutIdsLabel", workoutIdsLabel?.trim()?.takeIf { it.isNotEmpty() })
    }

    companion object {
        @Suppress("TooGenericExceptionCaught")
        fun fromJson(jsonStr: String?): WorkoutFilterCriteria {
            if (jsonStr.isNullOrBlank()) return WorkoutFilterCriteria()
            return try {
                val json = JSONObject(jsonStr)
                val parsedWorkoutIds = json.optJSONArray("workoutIds")?.let { arr ->
                    buildSet {
                        for (i in 0 until arr.length()) {
                            val id = arr.optLong(i, -1L)
                            if (id > 0L) add(id)
                        }
                    }.takeIf { it.isNotEmpty() }
                }
                val parsedWorkoutIdsLabel = if (parsedWorkoutIds != null && json.has("workoutIdsLabel")) {
                    json.optString("workoutIdsLabel").trim().takeIf { it.isNotEmpty() }
                } else {
                    null
                }
                WorkoutFilterCriteria(
                    query = json.optString("query", ""),
                    year = json.optIntOrNull("year"),
                    month = json.optIntOrNull("month"),
                    startDateS = json.optLongOrNull("startDateS"),
                    endDateS = json.optLongOrNull("endDateS"),
                    sportTypeId = json.optLongOrNull("sportTypeId"),
                    equipmentId = json.optLongOrNull("equipmentId"),
                    isCommute = json.optBoolOrNull("isCommute"),
                    isTrainer = json.optBoolOrNull("isTrainer"),
                    isRace = json.optBoolOrNull("isRace"),
                    isEpic = json.optBoolOrNull("isEpic"),
                    hasGpsTrack = json.optBoolOrNull("hasGpsTrack"),
                    minDistanceMeters = json.optDoubleOrNull("minDistanceMeters"),
                    maxDistanceMeters = json.optDoubleOrNull("maxDistanceMeters"),
                    minDurationSec = json.optLongOrNull("minDurationSec"),
                    maxDurationSec = json.optLongOrNull("maxDurationSec"),
                    minElevationGainMeters = json.optDoubleOrNull("minElevationGainMeters"),
                    maxElevationGainMeters = json.optDoubleOrNull("maxElevationGainMeters"),
                    startLocationName = json.optStringOrNull("startLocationName"),
                    startLocationLat = json.optDoubleOrNull("startLocationLat"),
                    startLocationLng = json.optDoubleOrNull("startLocationLng"),
                    startLocationRadiusM = json.optDoubleOrNull("startLocationRadiusM"),
                    clusterId = json.optLongOrNull("clusterId"),
                    clusterName = json.optStringOrNull("clusterName"),
                    source = json.optStringOrNull("source")?.let {
                        safeEnumValueOfOrNull<WorkoutSource>(it.trim().uppercase(), "WorkoutFilterCriteria")
                    },
                    bSportType = json.optStringOrNull("bSportType")?.let {
                        safeEnumValueOfOrNull<BSportType>(it.trim().uppercase(), "WorkoutFilterCriteria")
                    },
                    workoutIds = parsedWorkoutIds,
                    workoutIdsLabel = parsedWorkoutIdsLabel
                )
            } catch (_: Exception) {
                WorkoutFilterCriteria()
            }
        }
    }
}

/**
 * Immutable domain model representing multi-dimensional filter criteria for route lists (`REQ-UI-417.1`).
 */
@Immutable
data class RouteFilterCriteria(
    val query: String = "",
    val source: RouteSource? = null,
    val isSelected: Boolean? = null,
    val minDistanceMeters: Double? = null,
    val maxDistanceMeters: Double? = null,
    val minElevationGainMeters: Double? = null,
    val maxElevationGainMeters: Double? = null
) {
    val activeFilterCount: Int
        get() = listOf(
            query.isNotBlank(),
            source != null,
            isSelected != null,
            minDistanceMeters != null || maxDistanceMeters != null,
            minElevationGainMeters != null || maxElevationGainMeters != null
        ).count { it }

    val isEmpty: Boolean get() = activeFilterCount == 0
    val isNotEmpty: Boolean get() = !isEmpty

    fun matches(route: RouteWithPath): Boolean =
        matchesTextAndFlags(route) && matchesDimensions(route)

    private fun matchesTextAndFlags(route: RouteWithPath): Boolean {
        val textOk = if (query.isNotBlank()) {
            val q = query.trim().lowercase()
            route.summary.name.lowercase().contains(q) || route.summary.description.lowercase().contains(q)
        } else {
            true
        }
        return textOk &&
            (source == null || route.summary.source == source) &&
            (isSelected == null || route.summary.isSelected == isSelected)
    }

    private fun matchesDimensions(route: RouteWithPath): Boolean =
        (minDistanceMeters == null || route.summary.distance >= minDistanceMeters) &&
            (maxDistanceMeters == null || route.summary.distance <= maxDistanceMeters) &&
            (minElevationGainMeters == null || route.summary.elevationGain >= minElevationGainMeters) &&
            (maxElevationGainMeters == null || route.summary.elevationGain <= maxElevationGainMeters)

    fun toJson(): String {
        val json = JSONObject()
        if (query.isNotBlank()) json.put("query", query)
        source?.let { json.put("source", it.name) }
        isSelected?.let { json.put("isSelected", it) }
        minDistanceMeters?.let { json.put("minDistanceMeters", it) }
        maxDistanceMeters?.let { json.put("maxDistanceMeters", it) }
        minElevationGainMeters?.let { json.put("minElevationGainMeters", it) }
        maxElevationGainMeters?.let { json.put("maxElevationGainMeters", it) }
        return json.toString()
    }

    companion object {
        @Suppress("TooGenericExceptionCaught")
        fun fromJson(jsonStr: String?): RouteFilterCriteria {
            if (jsonStr.isNullOrBlank()) return RouteFilterCriteria()
            return try {
                val json = JSONObject(jsonStr)
                RouteFilterCriteria(
                    query = json.optString("query", ""),
                    source = if (json.has("source")) RouteSource.fromString(json.getString("source")) else null,
                    isSelected = if (json.has("isSelected")) json.getBoolean("isSelected") else null,
                    minDistanceMeters = json.optDoubleOrNull("minDistanceMeters"),
                    maxDistanceMeters = json.optDoubleOrNull("maxDistanceMeters"),
                    minElevationGainMeters = if (json.has("minElevationGainMeters")) {
                        json.getDouble("minElevationGainMeters")
                    } else {
                        null
                    },
                    maxElevationGainMeters = if (json.has("maxElevationGainMeters")) {
                        json.getDouble("maxElevationGainMeters")
                    } else {
                        null
                    }
                )
            } catch (_: Exception) {
                RouteFilterCriteria()
            }
        }
    }
}

/**
 * Immutable domain model representing multi-dimensional filter criteria for starred segment lists.
 */
@Immutable
data class SegmentFilterCriteria(
    val query: String = "",
    val minClimbCategory: Int? = null,
    val minDistanceMeters: Double? = null,
    val minElevationGainMeters: Double? = null,
    val hasPR: Boolean? = null
) {
    val activeFilterCount: Int
        get() = listOf(
            query.isNotBlank(),
            minClimbCategory != null,
            minDistanceMeters != null,
            minElevationGainMeters != null,
            hasPR != null
        ).count { it }

    val isEmpty: Boolean get() = activeFilterCount == 0
    val isNotEmpty: Boolean get() = !isEmpty

    fun matches(segment: SegmentWithPath): Boolean {
        val textOk = if (query.isNotBlank()) {
            val q = query.trim().lowercase()
            segment.summary.name.lowercase().contains(q) || segment.summary.city.lowercase().contains(q)
        } else {
            true
        }
        val climbOk = minClimbCategory == null ||
            (segment.summary.climbCategory_raw != 0 && segment.summary.climbCategory_raw >= minClimbCategory)
        return textOk &&
            climbOk &&
            (minDistanceMeters == null || segment.summary.distance_raw >= minDistanceMeters) &&
            (minElevationGainMeters == null || segment.summary.elevationGain_raw >= minElevationGainMeters) &&
            (hasPR != true || segment.summary.prTime_raw > 0)
    }

    fun toJson(): String {
        val json = JSONObject()
        if (query.isNotBlank()) json.put("query", query)
        minClimbCategory?.let { json.put("minClimbCategory", it) }
        minDistanceMeters?.let { json.put("minDistanceMeters", it) }
        minElevationGainMeters?.let { json.put("minElevationGainMeters", it) }
        hasPR?.let { json.put("hasPR", it) }
        return json.toString()
    }

    companion object {
        @Suppress("TooGenericExceptionCaught")
        fun fromJson(jsonStr: String?): SegmentFilterCriteria {
            if (jsonStr.isNullOrBlank()) return SegmentFilterCriteria()
            return try {
                val json = JSONObject(jsonStr)
                SegmentFilterCriteria(
                    query = json.optString("query", ""),
                    minClimbCategory = if (json.has("minClimbCategory")) json.getInt("minClimbCategory") else null,
                    minDistanceMeters = json.optDoubleOrNull("minDistanceMeters"),
                    minElevationGainMeters = if (json.has("minElevationGainMeters")) {
                        json.getDouble("minElevationGainMeters")
                    } else {
                        null
                    },
                    hasPR = if (json.has("hasPR")) json.getBoolean("hasPR") else null
                )
            } catch (_: Exception) {
                SegmentFilterCriteria()
            }
        }
    }
}

/**
 * Immutable domain model representing multi-dimensional filter criteria for Favorite Tracks / Workout Clusters.
 */
@Immutable
data class ClusterFilterCriteria(
    val query: String = "",
    val equipmentName: String? = null,
    val minDistanceMeters: Double? = null,
    val maxDistanceMeters: Double? = null,
    val minElevationGainMeters: Double? = null,
    val maxElevationGainMeters: Double? = null,
    val minHitCount: Int? = null,
    val startLocationName: String? = null,
    val startLocationLat: Double? = null,
    val startLocationLng: Double? = null,
    val startLocationRadiusM: Double? = null
) {
    val activeFilterCount: Int
        get() = listOf(
            query.isNotBlank(),
            equipmentName != null,
            minDistanceMeters != null || maxDistanceMeters != null,
            minElevationGainMeters != null || maxElevationGainMeters != null,
            minHitCount != null,
            startLocationLat != null && startLocationLng != null
        ).count { it }

    val isEmpty: Boolean get() = activeFilterCount == 0
    val isNotEmpty: Boolean get() = !isEmpty

    fun matches(
        cluster: WorkoutCluster,
        linkedEquipment: Set<String> = emptySet(),
        elevationGainMeters: Double? = null
    ): Boolean = matchesMetadata(cluster, linkedEquipment) &&
        matchesDistanceAndElevation(cluster, elevationGainMeters) &&
        matchesGeofence(cluster)

    private fun matchesMetadata(cluster: WorkoutCluster, linkedEquipment: Set<String>): Boolean {
        val textOk = query.isBlank() || cluster.name.lowercase().contains(query.trim().lowercase())
        val equipOk = equipmentName == null || linkedEquipment.contains(equipmentName)
        val hitsOk = minHitCount == null || cluster.hitCount >= minHitCount
        return textOk && equipOk && hitsOk
    }

    private fun matchesDistanceAndElevation(cluster: WorkoutCluster, elevationGainMeters: Double?): Boolean {
        val distOk = (minDistanceMeters == null || cluster.refDistance >= minDistanceMeters) &&
            (maxDistanceMeters == null || cluster.refDistance <= maxDistanceMeters)
        val hasElevBounds = minElevationGainMeters != null || maxElevationGainMeters != null
        val elev = elevationGainMeters ?: 0.0
        val elevOk = !hasElevBounds || (
            (minElevationGainMeters == null || elev >= minElevationGainMeters) &&
                (maxElevationGainMeters == null || elev <= maxElevationGainMeters)
            )
        return distOk && elevOk
    }

    private fun matchesGeofence(cluster: WorkoutCluster): Boolean {
        val lat = startLocationLat
        val lng = startLocationLng
        if (lat == null || lng == null) return true
        val radius = startLocationRadiusM ?: DEFAULT_START_LOCATION_RADIUS_M
        val distance = WorkoutClusterEngine.distanceBetween(
            LatLng(cluster.startLat, cluster.startLng),
            LatLng(lat, lng)
        )
        return distance <= radius
    }

    fun toJson(): String {
        val json = JSONObject()
        if (query.isNotBlank()) json.put("query", query)
        equipmentName?.let { json.put("equipmentName", it) }
        minDistanceMeters?.let { json.put("minDistanceMeters", it) }
        maxDistanceMeters?.let { json.put("maxDistanceMeters", it) }
        minElevationGainMeters?.let { json.put("minElevationGainMeters", it) }
        maxElevationGainMeters?.let { json.put("maxElevationGainMeters", it) }
        minHitCount?.let { json.put("minHitCount", it) }
        startLocationName?.let { json.put("startLocationName", it) }
        startLocationLat?.let { json.put("startLocationLat", it) }
        startLocationLng?.let { json.put("startLocationLng", it) }
        startLocationRadiusM?.let { json.put("startLocationRadiusM", it) }
        return json.toString()
    }

    companion object {
        @Suppress("TooGenericExceptionCaught")
        fun fromJson(jsonStr: String?): ClusterFilterCriteria {
            if (jsonStr.isNullOrBlank()) return ClusterFilterCriteria()
            return try {
                val json = JSONObject(jsonStr)
                ClusterFilterCriteria(
                    query = json.optString("query", ""),
                    equipmentName = if (json.has("equipmentName")) json.getString("equipmentName") else null,
                    minDistanceMeters = json.optDoubleOrNull("minDistanceMeters"),
                    maxDistanceMeters = json.optDoubleOrNull("maxDistanceMeters"),
                    minElevationGainMeters = if (json.has("minElevationGainMeters")) {
                        json.getDouble("minElevationGainMeters")
                    } else {
                        null
                    },
                    maxElevationGainMeters = if (json.has("maxElevationGainMeters")) {
                        json.getDouble("maxElevationGainMeters")
                    } else {
                        null
                    },
                    minHitCount = if (json.has("minHitCount")) json.getInt("minHitCount") else null,
                    startLocationName = if (json.has("startLocationName")) {
                        json.getString("startLocationName")
                    } else {
                        null
                    },
                    startLocationLat = if (json.has("startLocationLat")) json.getDouble("startLocationLat") else null,
                    startLocationLng = if (json.has("startLocationLng")) json.getDouble("startLocationLng") else null,
                    startLocationRadiusM = if (json.has("startLocationRadiusM")) {
                        json.getDouble("startLocationRadiusM")
                    } else {
                        null
                    }
                )
            } catch (_: Exception) {
                ClusterFilterCriteria()
            }
        }
    }
}

private fun JSONObject.putIfNotNull(key: String, value: Any?) {
    if (value != null) put(key, value)
}

private fun JSONObject.optIntOrNull(key: String): Int? = if (has(key)) optInt(key) else null
private fun JSONObject.optLongOrNull(key: String): Long? = if (has(key)) optLong(key) else null
private fun JSONObject.optDoubleOrNull(key: String): Double? = if (has(key)) optDouble(key) else null
private fun JSONObject.optBoolOrNull(key: String): Boolean? = if (has(key)) optBoolean(key) else null
private fun JSONObject.optStringOrNull(key: String): String? = if (has(key)) optString(key) else null
