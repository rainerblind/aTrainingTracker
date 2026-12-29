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
import android.location.Location
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.AthleteMetricEntry
import com.atrainingtracker.trainingtracker.database.AthleteMetricType
import com.atrainingtracker.trainingtracker.database.AthleteMetricsDatabaseManager
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.KnownLocationsDatabaseManager
import com.atrainingtracker.trainingtracker.database.LapsDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutAutoNamingHelper
import com.atrainingtracker.trainingtracker.database.WorkoutClusterDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.exporter.db.StravaUploadDbHelper
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDataMapper
import com.google.android.gms.maps.model.LatLng
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt

/**
 * Shared batch metadata loader for [WorkoutDataMapper] (ATT-6038 / REQ-DAT-045.3).
 * Eliminates N+1 per-workout SQLite queries across [WorkoutRepository],
 * [WorkoutClusterRepository], and single-item [WorkoutDataMapper.fromCursor] delegation without
 * exposing raw database managers or cursors outside the data layer.
 */
class BatchMetadataLoader(
    private val context: Context,
    private val summariesManagerProvider: () -> WorkoutSummariesDatabaseManager = {
        WorkoutSummariesDatabaseManager.getInstance(context)
    },
    private val sportTypeDbProvider: () -> SportTypeDatabaseManager = {
        SportTypeDatabaseManager.getInstance(context)
    },
    private val equipmentDbProvider: () -> EquipmentDbHelper = {
        EquipmentDbHelper.getInstance(context)
    },
    private val stravaUploadDbProvider: () -> StravaUploadDbHelper = {
        StravaUploadDbHelper.getInstance(context)
    },
    private val clusterDbProvider: () -> WorkoutClusterDatabaseManager? = {
        safeCall { WorkoutClusterDatabaseManager.getInstance(context) }
    },
    private val lapsDbProvider: () -> LapsDatabaseManager? = {
        safeCall { LapsDatabaseManager.getInstance(context) }
    },
    private val knownLocationsDbProvider: () -> KnownLocationsDatabaseManager? = {
        safeCall { KnownLocationsDatabaseManager.getInstance(context) }
    },
    private val knownLocationsRepoProvider: () -> KnownLocationsRepository? = {
        safeCall { KnownLocationsRepository.getInstance(context) }
    },
    private val athleteMetricsDbProvider: () -> AthleteMetricsDatabaseManager? = {
        safeCall { AthleteMetricsDatabaseManager.getInstance(context) }
    },
    private val fallbackFtpProvider: () -> Double = {
        safeCall { SettingsDataStoreJavaHelper.getFtp(context)?.takeIf { it > 0 }?.toDouble() } ?: 0.0
    },
    private val fallbackWeightKgProvider: () -> Double = {
        safeCall { SettingsDataStoreJavaHelper.getAthleteWeightKg(context).toDouble() } ?: 0.0
    },
    private val fallbackHrThresholdsProvider: () -> HrThresholdFallbacks = {
        TrainingLoadThresholdResolver.readSettingsFallbacks(context)
    }
) {

    /**
     * Loads all 9 [WorkoutDataMapper.BatchMetadata] maps in O(1) batch SQLite queries for [snapshots],
     * chunking `IN (...)` arguments to at most [SQLITE_IN_CHUNK_SIZE] items (`REQ-STB-042.1`).
     */
    fun loadForSnapshots(snapshots: List<WorkoutDataMapper.RawCursorSnapshot>): WorkoutDataMapper.BatchMetadata {
        if (snapshots.isEmpty()) {
            return WorkoutDataMapper.BatchMetadata(
                extrema = emptyMap(),
                stravaData = emptyMap()
            )
        }

        val summariesManager = summariesManagerProvider()
        val chunkIds = snapshots.map { it.workoutId }.distinct()
        val chunkNames = snapshots.mapNotNull { it.fileBaseName }.distinct()
        val chunkClusterIds = snapshots.mapNotNull { if (it.clusterId != -1L) it.clusterId else null }.distinct()
        val sportTypes = resolveSportTypes(snapshots.map { it.sportId }.toSet())
        val extremaList = chunkIds.chunked(SQLITE_IN_CHUNK_SIZE).flatMap { summariesManager.getExtremaForWorkouts(it) }
        val stravaDataMap = loadStravaDataBatch(chunkNames)
        val clusterNamesMap = loadClusterNamesBatch(chunkClusterIds)
        val lapsMap = loadLapsBatch(chunkIds)
        val cardioPowerMap = loadCardioPowerBatch(summariesManager, chunkIds)

        return WorkoutDataMapper.BatchMetadata(
            extrema = extremaList.groupBy { it.workoutId },
            stravaData = stravaDataMap,
            clusterNames = clusterNamesMap,
            laps = lapsMap,
            sportTypes = sportTypes,
            equipmentNames = resolveEquipmentNames(),
            locationNames = resolveLocationNamesBatch(extremaList),
            athleteMetrics = resolveAthleteMetricsBatch(snapshots, sportTypes),
            cardioPowerDynamics = cardioPowerMap,
            hasEquipmentNames = true,
            hasLocationNames = true,
            hasCardioPowerDynamics = true
        )
    }

    private fun loadStravaDataBatch(chunkNames: List<String>): Map<String, String> =
        if (chunkNames.isEmpty()) emptyMap() else {
            val stravaUploadDb = stravaUploadDbProvider()
            chunkNames.chunkedIntoMap(SQLITE_IN_CHUNK_SIZE) { stravaUploadDb.getStravaActivityDataForWorkouts(it) }
        }

    private fun loadClusterNamesBatch(chunkClusterIds: List<Long>): Map<Long, String> =
        if (chunkClusterIds.isEmpty()) emptyMap() else {
            safeCall {
                val db = clusterDbProvider() ?: return@safeCall emptyMap()
                chunkClusterIds.chunkedIntoMap(SQLITE_IN_CHUNK_SIZE) { db.getClusterNamesForIds(it.toSet()) }
            } ?: emptyMap()
        }

    private fun loadLapsBatch(
        chunkIds: List<Long>
    ): Map<Long, List<com.atrainingtracker.trainingtracker.ui.aftermath.LapData>> =
        safeCall {
            val db = lapsDbProvider() ?: return@safeCall emptyMap()
            chunkIds.chunkedIntoMap(SQLITE_IN_CHUNK_SIZE) { db.getLapsForWorkouts(it) }
        } ?: emptyMap()

    private fun loadCardioPowerBatch(
        summariesManager: WorkoutSummariesDatabaseManager,
        chunkIds: List<Long>
    ): Map<Long, com.atrainingtracker.trainingtracker.database.CardioPowerDynamicsRecord> =
        safeCall {
            chunkIds.chunkedIntoMap(SQLITE_IN_CHUNK_SIZE) { summariesManager.getCardioPowerDynamicsForWorkouts(it) }
        } ?: emptyMap()

    /**
     * Loads a complete [WorkoutDataMapper.BatchMetadata] for a single workout [snapshot]
     * symmetrically with [loadForSnapshots] across all 9 maps (`REQ-DAT-045.4`, `REQ-STB-042.1`).
     */
    fun loadForSingleWorkout(snapshot: WorkoutDataMapper.RawCursorSnapshot): WorkoutDataMapper.BatchMetadata {
        val summariesManager = summariesManagerProvider()
        val workoutId = snapshot.workoutId

        val extremaList = summariesManager.getExtremaForWorkouts(listOf(workoutId))
        val stravaData = snapshot.fileBaseName?.let { fileBaseName ->
            safeCall { stravaUploadDbProvider().getStravaActivityData(fileBaseName) }
                ?.let { mapOf(fileBaseName to it) }
        } ?: emptyMap()

        val clusterNames = if (snapshot.clusterId != -1L) {
            safeCall { clusterDbProvider()?.getClusterNameById(snapshot.clusterId) }
                ?.let { mapOf(snapshot.clusterId to it) }
                ?: emptyMap()
        } else {
            emptyMap()
        }

        val laps = safeCall { lapsDbProvider()?.getLaps(workoutId) }
            ?.takeIf { it.isNotEmpty() }
            ?.let { mapOf(workoutId to it) }
            ?: emptyMap()

        val cardioPowerDynamics = safeCall { summariesManager.getCardioPowerDynamics(workoutId) }
            ?.let { mapOf(workoutId to it) }
            ?: emptyMap()

        val sportTypes = resolveSportTypes(setOf(snapshot.sportId))
        return WorkoutDataMapper.BatchMetadata(
            extrema = extremaList.groupBy { it.workoutId },
            stravaData = stravaData,
            clusterNames = clusterNames,
            laps = laps,
            sportTypes = sportTypes,
            equipmentNames = resolveEquipmentNames(fallbackEquipmentId = snapshot.equipmentId),
            locationNames = resolveLocationNamesBatch(extremaList, allowSingleFallback = true),
            athleteMetrics = resolveAthleteMetricsBatch(listOf(snapshot), sportTypes),
            cardioPowerDynamics = cardioPowerDynamics,
            hasEquipmentNames = true,
            hasLocationNames = true,
            hasCardioPowerDynamics = true
        )
    }

    private fun resolveSportTypes(sportIds: Set<Long>): Map<Long, WorkoutDataMapper.SportTypeInfo> {
        val sportTypeDb = safeCall { sportTypeDbProvider() } ?: return emptyMap()
        return sportIds.associateWith { id ->
            WorkoutDataMapper.SportTypeInfo(
                bSportType = sportTypeDb.getBSportType(id),
                sportName = sportTypeDb.getUIName(id),
                stravaSportName = sportTypeDb.getStravaName(id)
            )
        }
    }

    private fun resolveEquipmentNames(fallbackEquipmentId: Long? = null): Map<Long, String> {
        val equipmentDb = safeCall { equipmentDbProvider() }
        val items = equipmentDb?.let { db -> safeCall { db.getEquipmentItems() } }.orEmpty()
        return when {
            items.isNotEmpty() -> items.associate { it.id to it.name }
            equipmentDb != null && fallbackEquipmentId != null && fallbackEquipmentId > 0L ->
                safeCall { equipmentDb.getEquipmentNameFromId(fallbackEquipmentId) }
                    ?.let { mapOf(fallbackEquipmentId to it) }
                    ?: emptyMap()
            else -> emptyMap()
        }
    }

    private fun resolveLocationNamesBatch(
        extremaList: List<WorkoutSummariesDatabaseManager.ExtremaRecord>,
        allowSingleFallback: Boolean = false
    ): Map<LatLng, String> {
        val knownLocs = safeCall {
            knownLocationsDbProvider()?.allLocations
                ?: knownLocationsRepoProvider()?.allLocations
        }.orEmpty()
        if (knownLocs.isEmpty()) {
            return if (allowSingleFallback) resolveLocationNamesSingleFallback(extremaList) else emptyMap()
        }

        val locationNamesMap = mutableMapOf<LatLng, String>()
        val startLoc = Location("")
        val candidateLoc = Location("")
        for (pos in extractDistinctPositions(extremaList)) {
            findNearestLocationName(pos, knownLocs, startLoc, candidateLoc)?.let { name ->
                locationNamesMap[pos] = name
            }
        }
        return locationNamesMap
    }

    private fun extractDistinctPositions(
        extremaList: List<WorkoutSummariesDatabaseManager.ExtremaRecord>
    ): Set<LatLng> = extremaList
        .asSequence()
        .filter { it.sensorType == SensorType.LATITUDE }
        .mapNotNull { it.position }
        .toCollection(LinkedHashSet())

    private fun findNearestLocationName(
        pos: LatLng,
        knownLocs: List<KnownLocationsDatabaseManager.MyLocation>,
        startLoc: Location,
        candidateLoc: Location
    ): String? {
        candidateLoc.latitude = pos.latitude
        candidateLoc.longitude = pos.longitude
        var minDistance = Double.MAX_VALUE
        var bestLoc: KnownLocationsDatabaseManager.MyLocation? = null
        for (loc in knownLocs) {
            startLoc.latitude = loc.latLng.latitude
            startLoc.longitude = loc.latLng.longitude
            val d = candidateLoc.distanceTo(startLoc)
            if (d < loc.radius && d < minDistance) {
                minDistance = d.toDouble()
                bestLoc = loc
            }
        }
        return bestLoc?.let { WorkoutAutoNamingHelper.getDisplayName(context, it) }
    }

    private fun resolveLocationNamesSingleFallback(
        extremaList: List<WorkoutSummariesDatabaseManager.ExtremaRecord>
    ): Map<LatLng, String> {
        val locationNamesMap = mutableMapOf<LatLng, String>()
        for (pos in extractDistinctPositions(extremaList)) {
            val loc = safeCall {
                knownLocationsDbProvider()?.getMyLocation(pos)
                    ?: knownLocationsRepoProvider()?.getMyLocation(pos)
            }
            loc?.let { WorkoutAutoNamingHelper.getDisplayName(context, it) }?.let { name ->
                locationNamesMap[pos] = name
            }
        }
        return locationNamesMap
    }

    private fun resolveAthleteMetricsBatch(
        snapshots: List<WorkoutDataMapper.RawCursorSnapshot>,
        sportTypes: Map<Long, WorkoutDataMapper.SportTypeInfo>
    ): Map<Long, WorkoutDataMapper.AthleteMetricsInfo> {
        val db = athleteMetricsDbProvider()
        val ftpEntries = safeCall { db?.getEntriesByType(AthleteMetricType.FTP_WATTS) } ?: emptyList()
        val weightEntries = safeCall { db?.getEntriesByType(AthleteMetricType.WEIGHT_KG) } ?: emptyList()
        val hrEntries = TrainingLoadThresholdResolver.loadHrMetricEntries(db)
        val fallbackFtp = fallbackFtpProvider()
        val fallbackWeight = fallbackWeightKgProvider()
        val hrFallbacks = fallbackHrThresholdsProvider()

        return snapshots.associate { snapshot ->
            val timestampMs = snapshot.startTimeS * 1000L
            val bSportType = sportTypes[snapshot.sportId]?.bSportType ?: BSportType.UNKNOWN
            val hrThresholds = TrainingLoadThresholdResolver.resolveHrThresholdsAt(
                entries = hrEntries,
                bSportType = bSportType,
                timestampMs = timestampMs,
                fallbacks = hrFallbacks
            )
            snapshot.workoutId to WorkoutDataMapper.AthleteMetricsInfo(
                effectiveFtpWatts = resolveEffectiveFtp(ftpEntries, timestampMs, fallbackFtp),
                effectiveWeightKg = resolveEffectiveWeight(weightEntries, timestampMs, fallbackWeight),
                effectiveHrRestBpm = hrThresholds.hrRestBpm,
                effectiveHrMaxBpm = hrThresholds.hrMaxBpm,
                effectiveLthrBpm = hrThresholds.lthrBpm
            )
        }
    }

    private fun findEffectivePositiveValue(
        entriesDesc: List<AthleteMetricEntry>,
        timestampMs: Long
    ): Double? {
        if (entriesDesc.isEmpty() || timestampMs <= 0L) return null
        val entry = entriesDesc.firstOrNull { it.timestampMs <= timestampMs } ?: entriesDesc.firstOrNull()
        return entry?.value?.takeIf { it.isFinite() && it > 0.0 }
    }

    private fun resolveEffectiveFtp(
        entriesDesc: List<AthleteMetricEntry>,
        timestampMs: Long,
        fallbackFtp: Double
    ): Double {
        val validWatts = findEffectivePositiveValue(entriesDesc, timestampMs)
            ?.takeIf { it <= Int.MAX_VALUE.toDouble() }
        val rounded = validWatts?.roundToInt()?.takeIf { it > 0 }?.toDouble()
        return rounded ?: fallbackFtp.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
    }

    private fun resolveEffectiveWeight(
        entriesDesc: List<AthleteMetricEntry>,
        timestampMs: Long,
        fallbackWeight: Double
    ): Double {
        val weightKg = findEffectivePositiveValue(entriesDesc, timestampMs)
            ?.toFloat()
            ?.toDouble()
            ?.takeIf { it.isFinite() && it > 0.0 }
        return weightKg ?: fallbackWeight.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
    }

    companion object {
        internal const val SQLITE_IN_CHUNK_SIZE = 500

        private inline fun <T, K, V> List<T>.chunkedIntoMap(
            chunkSize: Int,
            query: (List<T>) -> Map<K, V>
        ): Map<K, V> {
            val merged = LinkedHashMap<K, V>()
            for (chunk in chunked(chunkSize)) {
                merged.putAll(query(chunk))
            }
            return merged
        }

        private inline fun <T> safeCall(block: () -> T?): T? {
            return try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
    }
}
