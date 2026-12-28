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
import android.database.sqlite.SQLiteDatabase
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.trainingtracker.climbs.ClimbCategory
import com.atrainingtracker.trainingtracker.database.ActiveDevicesDbHelper
import com.atrainingtracker.trainingtracker.database.ClimbsDatabaseManager
import com.atrainingtracker.trainingtracker.database.ClimbsDbHelper
import com.atrainingtracker.trainingtracker.database.KnownLocationsDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutClusterDatabaseManager
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessDatabaseManager
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessRepository
import com.atrainingtracker.trainingtracker.ui.sportingjourney.ActiveDeviceLink
import com.atrainingtracker.trainingtracker.ui.sportingjourney.ClimbMeta
import com.atrainingtracker.trainingtracker.ui.sportingjourney.ClusterMeta
import com.atrainingtracker.trainingtracker.ui.sportingjourney.DeviceProtocolMeta
import com.atrainingtracker.trainingtracker.ui.sportingjourney.EquipmentMeta
import com.atrainingtracker.trainingtracker.ui.sportingjourney.HrvReadinessSample
import com.atrainingtracker.trainingtracker.ui.sportingjourney.KnownLocationMeta
import com.atrainingtracker.trainingtracker.ui.sportingjourney.SensorProtocolBucket
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

private const val ACTIVE_DEVICES_SQL_CHUNK_SIZE = 500

/**
 * Clean domain repository port decoupling [SportingJourneyRepository] from direct secondary
 * SQLite database managers and helpers (`docs/coding_standards.md` §2.5, `REQ-UI-2827.1`).
 */
internal interface SportingJourneyDataPorts {
    fun loadEquipmentMeta(): Map<Long, EquipmentMeta>
    fun loadCategorizedClimbsMeta(): List<ClimbMeta>
    fun loadKnownLocationsMeta(): List<KnownLocationMeta>
    fun loadClusterMeta(): Map<Long, ClusterMeta>
    fun loadDeviceProtocolMeta(): Map<Long, DeviceProtocolMeta>
    suspend fun loadActiveDeviceLinks(filteredWorkoutIds: Set<Long>): List<ActiveDeviceLink>
    suspend fun loadHrvReadinessSamples(): List<HrvReadinessSample>
}

/**
 * Default production implementation of [SportingJourneyDataPorts] delegating to domain
 * repositories where available and encapsulating secondary SQLite table reads inside the
 * `repositories` layer (`REQ-PRO-050.1`, `REQ-UI-2827.1`).
 */
internal class DefaultSportingJourneyDataPorts(
    private val context: Context
) : SportingJourneyDataPorts {

    override fun loadEquipmentMeta(): Map<Long, EquipmentMeta> = runRecoverableSql(emptyMap()) {
        EquipmentRepository(context)
            .equipmentItems
            .associate { item ->
                item.id to EquipmentMeta(
                    id = item.id,
                    name = item.name.orEmpty(),
                    sportType = item.sportType?.name
                )
            }
    }

    override fun loadCategorizedClimbsMeta(): List<ClimbMeta> = runRecoverableSql(emptyList()) {
        val climbsDb = ClimbsDatabaseManager.getInstance(context).database
        if (!climbsDb.isOpen) emptyList() else readCategorizedClimbsFromDb(climbsDb)
    }

    override fun loadKnownLocationsMeta(): List<KnownLocationMeta> = runRecoverableSql(emptyList()) {
        KnownLocationsDatabaseManager.getInstance(context)
            .allLocations
            .map { loc ->
                KnownLocationMeta(
                    name = loc.name.orEmpty(),
                    latitude = loc.latLng.latitude,
                    longitude = loc.latLng.longitude,
                    radiusMeters = loc.radius,
                    hitCount = loc.hitCount,
                    isHome = loc.isHome
                )
            }
    }

    override fun loadClusterMeta(): Map<Long, ClusterMeta> = runRecoverableSql(emptyMap()) {
        WorkoutClusterDatabaseManager.getInstance(context)
            .getAllClusters()
            .associate { cluster ->
                cluster.id to ClusterMeta(
                    id = cluster.id,
                    name = cluster.name,
                    refDistanceMeters = cluster.refDistance
                )
            }
    }

    override fun loadDeviceProtocolMeta(): Map<Long, DeviceProtocolMeta> = runRecoverableSql(emptyMap()) {
        val nonTelemetryTypes = setOf(
            DeviceType.DUMMY,
            DeviceType.ALL,
            DeviceType.CLOCK,
            DeviceType.BATTERY,
            DeviceType.SENSOR_MANAGER
        )
        DevicesDatabaseManager.getInstance(context)
            .allDevicesForCache
            .mapNotNull { device ->
                val bucket = when (device.protocol) {
                    Protocol.ANT_PLUS -> SensorProtocolBucket.ANT_PLUS
                    Protocol.BLUETOOTH_LE -> SensorProtocolBucket.BLUETOOTH_LE
                    Protocol.SMARTPHONE -> if (device.type !in nonTelemetryTypes) {
                        SensorProtocolBucket.ATT_FUSED
                    } else {
                        null
                    }
                    else -> null
                }
                bucket?.let { device.id to DeviceProtocolMeta(device.id, it) }
            }
            .toMap()
    }

    override suspend fun loadActiveDeviceLinks(
        filteredWorkoutIds: Set<Long>
    ): List<ActiveDeviceLink> {
        val links = mutableListOf<ActiveDeviceLink>()
        val activeDb = if (filteredWorkoutIds.isNotEmpty()) {
            runRecoverableSql(null) { ActiveDevicesDbHelper.getInstance(context).readableDatabase }
                ?.takeIf { it.isOpen }
        } else {
            null
        }
        if (activeDb != null) {
            for (chunk in filteredWorkoutIds.chunked(ACTIVE_DEVICES_SQL_CHUNK_SIZE)) {
                currentCoroutineContext().ensureActive()
                val placeholders = chunk.joinToString(",") { "?" }
                val query = "SELECT ${ActiveDevicesDbHelper.ActiveDevices.WORKOUT_ID}, " +
                    "${ActiveDevicesDbHelper.ActiveDevices.DEVICE_DB_ID} " +
                    "FROM ${ActiveDevicesDbHelper.ActiveDevices.TABLE} " +
                    "WHERE ${ActiveDevicesDbHelper.ActiveDevices.WORKOUT_ID} IN ($placeholders)"
                val args = Array(chunk.size) { idx -> chunk[idx].toString() }
                runRecoverableSql(Unit) {
                    activeDb.rawQuery(query, args).use { cursor ->
                        appendActiveDeviceLinks(cursor, links)
                    }
                }
            }
        }
        return links
    }

    override suspend fun loadHrvReadinessSamples(): List<HrvReadinessSample> =
        runRecoverableSql(emptyList()) {
            val hrvRepo = HrvReadinessRepository(
                databaseManager = HrvReadinessDatabaseManager.getInstance(context)
            )
            val entries = hrvRepo.getAllEntries()
            selectPrimaryHrvSamplesByDate(entries)
        }
}

internal suspend fun loadActiveDeviceLinks(
    context: Context,
    filteredWorkoutIds: Set<Long>
): List<ActiveDeviceLink> =
    DefaultSportingJourneyDataPorts(context).loadActiveDeviceLinks(filteredWorkoutIds)

private fun readCategorizedClimbsFromDb(climbsDb: SQLiteDatabase): List<ClimbMeta> {
    val columns = arrayOf(
        ClimbsDbHelper.COLUMN_NAME,
        ClimbsDbHelper.COLUMN_CATEGORY,
        ClimbsDbHelper.COLUMN_START_LAT,
        ClimbsDbHelper.COLUMN_START_LNG,
        ClimbsDbHelper.COLUMN_END_LAT,
        ClimbsDbHelper.COLUMN_END_LNG,
        ClimbsDbHelper.COLUMN_DISTANCE_M,
        ClimbsDbHelper.COLUMN_ELEVATION_GAIN_M,
        ClimbsDbHelper.COLUMN_AVG_GRADE
    )
    val result = mutableListOf<ClimbMeta>()
    climbsDb.query(
        ClimbsDbHelper.TABLE_CLIMBS,
        columns,
        null,
        null,
        null,
        null,
        null
    ).use { cursor ->
        appendCategorizedClimbs(cursor, result)
    }
    return result
}

private fun appendCategorizedClimbs(cursor: Cursor, outResult: MutableList<ClimbMeta>) {
    val nameIdx = cursor.getColumnIndexOrThrow(ClimbsDbHelper.COLUMN_NAME)
    val catIdx = cursor.getColumnIndexOrThrow(ClimbsDbHelper.COLUMN_CATEGORY)
    val sLatIdx = cursor.getColumnIndexOrThrow(ClimbsDbHelper.COLUMN_START_LAT)
    val sLngIdx = cursor.getColumnIndexOrThrow(ClimbsDbHelper.COLUMN_START_LNG)
    val eLatIdx = cursor.getColumnIndexOrThrow(ClimbsDbHelper.COLUMN_END_LAT)
    val eLngIdx = cursor.getColumnIndexOrThrow(ClimbsDbHelper.COLUMN_END_LNG)
    val distIdx = cursor.getColumnIndexOrThrow(ClimbsDbHelper.COLUMN_DISTANCE_M)
    val gainIdx = cursor.getColumnIndexOrThrow(ClimbsDbHelper.COLUMN_ELEVATION_GAIN_M)
    val gradeIdx = cursor.getColumnIndexOrThrow(ClimbsDbHelper.COLUMN_AVG_GRADE)
    while (cursor.moveToNext()) {
        val category = ClimbCategory.fromCode(cursor.getString(catIdx).orEmpty())
        if (category == ClimbCategory.UNCATEGORIZED) continue
        outResult.add(
            ClimbMeta(
                name = cursor.getString(nameIdx).orEmpty(),
                category = category,
                startLat = cursor.getDouble(sLatIdx),
                startLng = cursor.getDouble(sLngIdx),
                endLat = cursor.getDouble(eLatIdx),
                endLng = cursor.getDouble(eLngIdx),
                distanceMeters = cursor.getDouble(distIdx),
                elevationGainMeters = cursor.getDouble(gainIdx),
                avgGradePercent = cursor.getDouble(gradeIdx)
            )
        )
    }
}

private fun appendActiveDeviceLinks(cursor: Cursor, outLinks: MutableList<ActiveDeviceLink>) {
    val wIdx = cursor.getColumnIndex(ActiveDevicesDbHelper.ActiveDevices.WORKOUT_ID)
    val dIdx = cursor.getColumnIndex(ActiveDevicesDbHelper.ActiveDevices.DEVICE_DB_ID)
    if (wIdx < 0 || dIdx < 0) return
    while (cursor.moveToNext()) {
        outLinks.add(ActiveDeviceLink(cursor.getLong(wIdx), cursor.getLong(dIdx)))
    }
}

private fun selectPrimaryHrvSamplesByDate(
    entries: List<HrvReadinessEntry>
): List<HrvReadinessSample> {
    val byDate = LinkedHashMap<String, HrvReadinessSample>()
    val ordered = entries.sortedWith(
        compareBy<HrvReadinessEntry> { it.dateIso }
            .thenByDescending { it.isPrimaryForDay }
            .thenBy { it.timestampMs }
    )
    for (entry in ordered) {
        if (entry.rmssdMs == null) continue
        if (!byDate.containsKey(entry.dateIso)) {
            byDate[entry.dateIso] = HrvReadinessSample(
                dateIso = entry.dateIso,
                rmssdMs = entry.rmssdMs,
                restingHrBpm = entry.restingHrBpm,
                artifactRatePct = entry.artifactRatePct
            )
        }
    }
    return byDate.values.toList()
}
