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

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.repositories.runRecoverableSql
import com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val PERCENT_SCALE = 100.0
private const val PERCENT_MAX = 100
private const val MIN_VALID_HR_BPM = 30.0
private const val MAX_VALID_HR_BPM = 240.0
private const val MIN_VALID_RESTING_HR_BPM = 30
private const val MAX_VALID_RESTING_HR_BPM = 120
private const val MAX_VALID_POWER_WATTS = 2500.0
private const val MAX_VALID_CADENCE_RPM = 250.0
private const val MIN_VALID_ALTITUDE_M = -500.0
private const val MAX_VALID_ALTITUDE_M = 9000.0
private const val MAX_VALID_APPROACH_SPEED_MPS = 70.0
private const val MIN_VALID_SPEED_MPS = 0.3
private const val MAX_VALID_SPEED_MPS = 30.0
private const val MIN_VALID_EF = 0.15
private const val MAX_VALID_EF = 5.5
private const val MIN_VALID_DECOUPLING_PCT = -25.0
private const val MAX_VALID_DECOUPLING_PCT = 50.0
private const val MIN_VALID_RMSSD_MS = 5.0
private const val MAX_VALID_RMSSD_MS = 300.0
private const val MAX_VALID_HRV_ARTIFACT_PCT = 5.0
private const val MIN_VALID_YEAR = 1990
private const val MONTHS_IN_YEAR = 12
private const val ISO_DATE_MIN_LEN = 7
private const val ISO_MONTH_START = 5
private const val ISO_MONTH_END = 7
private const val ISO_YEAR_LEN = 4
private const val MULTI_SENSOR_MIN_CHANNELS = 2
private const val MIN_SAMPLES_FOR_SPLIT_DELTA = 4
private const val IQR_MIN_SAMPLE_COUNT = 4
private const val IQR_LOWER_QUANTILE = 0.25
private const val IQR_UPPER_QUANTILE = 0.75
private const val IQR_WHISKER_MULTIPLIER = 1.5
private const val BOUNDS_PADDING_FRACTION = 0.12
private const val FLAT_SERIES_DEFAULT_PAD_FRACTION = 0.10
private const val FLAT_SERIES_MIN_PAD = 0.5
private const val MIN_AXIS_SPAN_EPSILON = 1e-6

private data class ChannelAndRadarSnapshot(
    val channelCoverage: List<SensorChannelCoverage> = emptyList(),
    val multiSensorWorkoutsCount: Int = 0,
    val multiSensorCoveragePct: Int = 0,
    val averageChannelsPerSession: Double = 0.0,
    val radarTelemetry: RadarSafetyTelemetry? = null
)

private data class PhysiologyExtremaSnapshot(
    val aerobicEfficiency: AerobicEfficiencyEvolution? = null,
    val cardioOutput: CardioOutputSummary? = null
)

private data class WorkoutEfRecord(
    val bucketKey: Int,
    val isPowerBased: Boolean,
    val efValue: Double,
    val decouplingPct: Double?
)

/**
 * Pure read-only SQLite query and statistical aggregation helpers for Technical Sensor Telemetry
 * and Longitudinal Physiology Evolution (`REQ-SPT-009`, `ATT-10077`).
 *
 * Strictly decoupled from persistence singletons (`REQ-PRO-050.1`): receives `SQLiteDatabase` and
 * pure metadata DTOs from [SportingJourneyRepository]. Every cursor is closed via `.use {}`.
 */
internal object SportingJourneyTelemetryQueries {

    fun loadSensorTelemetry(
        db: SQLiteDatabase,
        schema: InsightQuerySchema,
        filter: InsightQueryFilter,
        totalWorkouts: Int,
        filteredWorkoutIds: Set<Long>,
        activeDeviceLinks: List<ActiveDeviceLink>,
        deviceMetaById: Map<Long, DeviceProtocolMeta>
    ): SportingSensorTelemetry {
        if (totalWorkouts <= 0) return SportingSensorTelemetry()
        val protocolBreakdown = buildProtocolBreakdown(
            filteredWorkoutIds = filteredWorkoutIds,
            activeDeviceLinks = activeDeviceLinks,
            deviceMetaById = deviceMetaById
        )
        val fidelityAndRadar = queryChannelFidelityAndRadar(db, schema, filter, totalWorkouts)
        return SportingSensorTelemetry(
            totalWorkouts = totalWorkouts,
            protocolBreakdown = protocolBreakdown,
            channelCoverage = fidelityAndRadar.channelCoverage,
            multiSensorWorkoutsCount = fidelityAndRadar.multiSensorWorkoutsCount,
            multiSensorCoveragePct = fidelityAndRadar.multiSensorCoveragePct,
            averageChannelsPerSession = fidelityAndRadar.averageChannelsPerSession,
            radarTelemetry = fidelityAndRadar.radarTelemetry
        )
    }

    fun loadPhysiologyEvolution(
        db: SQLiteDatabase,
        schema: InsightQuerySchema,
        filter: InsightQueryFilter,
        speedAvgCol: String,
        totalWorkouts: Int,
        hrvSamples: List<HrvReadinessSample>
    ): SportingPhysiologyEvolution {
        if (totalWorkouts <= 0) return SportingPhysiologyEvolution()
        val hrv = buildHrvReadinessEvolution(hrvSamples, filter.horizon)
        val combined = queryAerobicEfficiencyAndCardioOutput(db, schema, filter, speedAvgCol)
        return SportingPhysiologyEvolution(
            hrvReadiness = hrv,
            aerobicEfficiency = combined.aerobicEfficiency,
            cardioOutput = combined.cardioOutput
        )
    }

    fun queryFilteredWorkoutIds(
        db: SQLiteDatabase,
        schema: InsightQuerySchema,
        filter: InsightQueryFilter
    ): Set<Long> {
        val query = "SELECT ${schema.idCol} AS wid FROM ${schema.table} WHERE ${filter.whereSql}"
        return runRecoverableSql(emptySet()) {
            db.rawQuery(query, filter.argsArray).use { cursor -> readWorkoutIdsCursor(cursor) }
        }
    }

    private fun readWorkoutIdsCursor(cursor: Cursor): Set<Long> {
        val idx = cursor.getColumnIndex("wid")
        if (idx < 0) return emptySet()
        val ids = LinkedHashSet<Long>()
        while (cursor.moveToNext()) {
            ids.add(cursor.getLong(idx))
        }
        return ids
    }

    fun buildProtocolBreakdown(
        filteredWorkoutIds: Set<Long>,
        activeDeviceLinks: List<ActiveDeviceLink>,
        deviceMetaById: Map<Long, DeviceProtocolMeta>
    ): SensorProtocolBreakdown {
        if (filteredWorkoutIds.isEmpty() || activeDeviceLinks.isEmpty() || deviceMetaById.isEmpty()) {
            return SensorProtocolBreakdown()
        }
        val antIds = HashSet<Long>()
        val bleIds = HashSet<Long>()
        val fusedIds = HashSet<Long>()
        val devicesPerWorkout = HashMap<Long, HashSet<Long>>()
        for (link in activeDeviceLinks) {
            val meta = if (link.workoutId in filteredWorkoutIds) deviceMetaById[link.deviceId] else null
            if (meta != null) {
                when (meta.protocolBucket) {
                    SensorProtocolBucket.ANT_PLUS -> antIds.add(meta.deviceId)
                    SensorProtocolBucket.BLUETOOTH_LE -> bleIds.add(meta.deviceId)
                    SensorProtocolBucket.ATT_FUSED -> fusedIds.add(meta.deviceId)
                }
                devicesPerWorkout.getOrPut(link.workoutId) { HashSet() }.add(meta.deviceId)
            }
        }
        val totalDevices = antIds.size + bleIds.size + fusedIds.size
        val sessions = devicesPerWorkout.size
        val avgSensors = if (sessions > 0) {
            devicesPerWorkout.values.sumOf { it.size }.toDouble() / sessions.toDouble()
        } else {
            0.0
        }
        return SensorProtocolBreakdown(
            antPlusDevices = antIds.size,
            bleDevices = bleIds.size,
            attFusedDevices = fusedIds.size,
            totalActiveDevices = totalDevices,
            trackedDeviceSessions = sessions,
            averageSensorsPerSession = avgSensors
        )
    }

    /**
     * Consolidates per-workout channel coverage/fidelity and radar safety aggregates into a single
     * `ExtremumValues` JOIN scan (`REQ-SPT-009.1`, `REQ-SPT-010.3`).
     */
    private fun queryChannelFidelityAndRadar(
        db: SQLiteDatabase,
        schema: InsightQuerySchema,
        filter: InsightQueryFilter,
        totalWorkouts: Int
    ): ChannelAndRadarSnapshot {
        val st = "e.${schema.extremaSensorTypeCol}"
        val et = "e.${schema.extremaTypeCol}"
        val v = "e.${schema.extremaValueCol}"
        val query = """
            SELECT
                w.${schema.idCol} AS wid,
                MAX(CASE WHEN $st = '${SensorType.HR.name}'
                         AND $et IN ('${ExtremaType.AVG.name}', '${ExtremaType.MAX.name}')
                         AND $v >= $MIN_VALID_HR_BPM AND $v <= $MAX_VALID_HR_BPM THEN 1 ELSE 0 END) AS has_hr,
                MAX(CASE WHEN $st = '${SensorType.POWER.name}'
                         AND $et IN ('${ExtremaType.AVG.name}', '${ExtremaType.MAX.name}')
                         AND $v > 0 AND $v <= $MAX_VALID_POWER_WATTS THEN 1 ELSE 0 END) AS has_pwr,
                MAX(CASE WHEN $st = '${SensorType.CADENCE.name}'
                         AND $et IN ('${ExtremaType.AVG.name}', '${ExtremaType.MAX.name}')
                         AND $v > 0 AND $v <= $MAX_VALID_CADENCE_RPM THEN 1 ELSE 0 END) AS has_cad,
                MAX(CASE WHEN $st = '${SensorType.ALTITUDE.name}'
                         AND $et IN ('${ExtremaType.MIN.name}', '${ExtremaType.MAX.name}', '${ExtremaType.AVG.name}')
                         AND $v >= $MIN_VALID_ALTITUDE_M AND $v <= $MAX_VALID_ALTITUDE_M THEN 1 ELSE 0 END) AS has_baro,
                MAX(CASE WHEN $st IN ('${SensorType.RADAR_VEHICLE_COUNT.name}', '${SensorType.RADAR_THREAT_COUNT.name}',
                                      '${SensorType.RADAR_APPROACH_SPEED_mps.name}')
                         AND $v >= 0 THEN 1 ELSE 0 END) AS has_radar,
                COALESCE(
                    MAX(CASE WHEN $st = '${SensorType.RADAR_VEHICLE_COUNT.name}'
                             AND $et = '${ExtremaType.MAX.name}' AND $v >= 0 THEN $v END),
                    MAX(CASE WHEN $st = '${SensorType.RADAR_VEHICLE_COUNT.name}'
                             AND $et = '${ExtremaType.END.name}' AND $v >= 0 THEN $v END)
                ) AS veh_count,
                COALESCE(
                    MAX(CASE WHEN $st = '${SensorType.RADAR_LARGE_VEHICLE_COUNT.name}'
                             AND $et = '${ExtremaType.MAX.name}' AND $v >= 0 THEN $v END),
                    MAX(CASE WHEN $st = '${SensorType.RADAR_LARGE_VEHICLE_COUNT.name}'
                             AND $et = '${ExtremaType.END.name}' AND $v >= 0 THEN $v END),
                    0
                ) AS large_veh_count,
                MAX(CASE WHEN $st = '${SensorType.RADAR_APPROACH_SPEED_mps.name}'
                         AND $et = '${ExtremaType.MAX.name}'
                         AND $v > 0 AND $v <= $MAX_VALID_APPROACH_SPEED_MPS THEN $v END) AS max_approach_mps
            FROM ${schema.table} w
            INNER JOIN ${schema.extremaTable} e ON w.${schema.idCol} = e.${schema.extremaWorkoutIdCol}
            WHERE ${filter.whereSqlJoined}
            GROUP BY w.${schema.idCol}
        """.trimIndent()
        return runRecoverableSql(ChannelAndRadarSnapshot()) {
            db.rawQuery(query, filter.argsArray).use { cursor ->
                parseChannelAndRadarCursor(cursor, totalWorkouts)
            }
        }
    }

    private class ChannelRadarIndices(cursor: Cursor) {
        val hr = cursor.getColumnIndexOrThrow("has_hr")
        val pwr = cursor.getColumnIndexOrThrow("has_pwr")
        val cad = cursor.getColumnIndexOrThrow("has_cad")
        val baro = cursor.getColumnIndexOrThrow("has_baro")
        val radar = cursor.getColumnIndexOrThrow("has_radar")
        val veh = cursor.getColumnIndexOrThrow("veh_count")
        val largeVeh = cursor.getColumnIndexOrThrow("large_veh_count")
        val speed = cursor.getColumnIndexOrThrow("max_approach_mps")
    }

    private fun parseChannelAndRadarCursor(cursor: Cursor, totalWorkouts: Int): ChannelAndRadarSnapshot {
        val idx = ChannelRadarIndices(cursor)
        val counts = IntArray(CHANNEL_KINDS_COUNT)
        var multiSensorCnt = 0
        var totalChannelsAccum = 0
        var sessionsWithAnyChannel = 0
        var radarWorkouts = 0
        var totalVehicles = 0.0
        var totalLargeVehicles = 0.0
        var peakApproachMps: Double? = null
        while (cursor.moveToNext()) {
            val h = cursor.getInt(idx.hr)
            val p = cursor.getInt(idx.pwr)
            val c = cursor.getInt(idx.cad)
            val b = cursor.getInt(idx.baro)
            val r = cursor.getInt(idx.radar)
            val channelSum = h + p + c + b + r
            if (channelSum > 0) {
                sessionsWithAnyChannel++
                totalChannelsAccum += channelSum
            }
            if (channelSum >= MULTI_SENSOR_MIN_CHANNELS) multiSensorCnt++
            counts[IDX_HR] += h
            counts[IDX_PWR] += p
            counts[IDX_CAD] += c
            counts[IDX_BARO] += b
            counts[IDX_RADAR] += r
            val vehCount = getNullableDouble(cursor, idx.veh)
            val maxSpeed = getNullableDouble(cursor, idx.speed)?.takeIf { it > 0.0 }
            if (vehCount != null || maxSpeed != null) {
                radarWorkouts++
                if (vehCount != null) totalVehicles += vehCount
                totalLargeVehicles += getNullableDouble(cursor, idx.largeVeh) ?: 0.0
                peakApproachMps = updateNullableMax(peakApproachMps, maxSpeed)
            }
        }
        return ChannelAndRadarSnapshot(
            channelCoverage = buildChannelCoverageList(counts, totalWorkouts),
            multiSensorWorkoutsCount = multiSensorCnt,
            multiSensorCoveragePct = toClampedPct(multiSensorCnt, totalWorkouts),
            averageChannelsPerSession = if (sessionsWithAnyChannel > 0) {
                totalChannelsAccum.toDouble() / sessionsWithAnyChannel.toDouble()
            } else {
                0.0
            },
            radarTelemetry = buildRadarSafetyTelemetry(
                radarWorkouts, totalVehicles, totalLargeVehicles, peakApproachMps
            )
        )
    }

    private fun buildChannelCoverageList(counts: IntArray, totalWorkouts: Int): List<SensorChannelCoverage> =
        buildList {
            addChannelIfPresent(SensorChannelKind.HEART_RATE, counts[IDX_HR], totalWorkouts)
            addChannelIfPresent(SensorChannelKind.POWER, counts[IDX_PWR], totalWorkouts)
            addChannelIfPresent(SensorChannelKind.CADENCE, counts[IDX_CAD], totalWorkouts)
            addChannelIfPresent(SensorChannelKind.BAROMETER, counts[IDX_BARO], totalWorkouts)
            addChannelIfPresent(SensorChannelKind.RADAR, counts[IDX_RADAR], totalWorkouts)
        }

    private fun buildRadarSafetyTelemetry(
        radarWorkouts: Int,
        totalVehicles: Double,
        totalLargeVehicles: Double,
        peakApproachMps: Double?
    ): RadarSafetyTelemetry? = if (radarWorkouts > 0) {
        val safeTotalVehicles = totalVehicles.takeIf { it.isFinite() }?.roundToInt()?.coerceAtLeast(0) ?: 0
        val safeLargeVehicles = totalLargeVehicles.takeIf { it.isFinite() }?.roundToInt()?.coerceAtLeast(0) ?: 0
        RadarSafetyTelemetry(
            radarWorkoutsCount = radarWorkouts,
            totalVehiclesTracked = safeTotalVehicles,
            largeVehiclesTracked = safeLargeVehicles,
            maxApproachSpeedMps = peakApproachMps?.takeIf { it.isFinite() }
        ).takeIf { it.hasContent }
    } else {
        null
    }

    private const val CHANNEL_KINDS_COUNT = 5
    private const val IDX_HR = 0
    private const val IDX_PWR = 1
    private const val IDX_CAD = 2
    private const val IDX_BARO = 3
    private const val IDX_RADAR = 4

    private fun MutableList<SensorChannelCoverage>.addChannelIfPresent(
        kind: SensorChannelKind,
        count: Int,
        totalWorkouts: Int
    ) {
        if (count > 0 && totalWorkouts > 0) {
            add(SensorChannelCoverage(kind, count, toClampedPct(count, totalWorkouts)))
        }
    }

    fun buildHrvReadinessEvolution(
        samples: List<HrvReadinessSample>,
        horizon: SportingHorizon
    ): HrvReadinessEvolution? {
        val isMonthly = horizon is SportingHorizon.Year
        val targetYearPrefix = (horizon as? SportingHorizon.Year)?.let { "${it.year}-" }
        val valid = samples
            .filter { sample ->
                val artifactOk = sample.artifactRatePct == null ||
                    sample.artifactRatePct <= MAX_VALID_HRV_ARTIFACT_PCT
                val rmssdOk = sample.rmssdMs != null &&
                    sample.rmssdMs.isFinite() &&
                    sample.rmssdMs in MIN_VALID_RMSSD_MS..MAX_VALID_RMSSD_MS
                val horizonOk = targetYearPrefix == null || sample.dateIso.startsWith(targetYearPrefix)
                artifactOk && rmssdOk && horizonOk
            }
            .sortedBy { it.dateIso }
        val rmssdValues = valid.mapNotNull { it.rmssdMs }
        val avgRmssd = rmssdValues.takeIf { it.isNotEmpty() }?.average()?.takeIf { it.isFinite() }
            ?: return null
        val rmssdBuckets = aggregateSamplesIntoBuckets(valid, isMonthly) { it.rmssdMs }
        val rmssdDelta = computeSeriesOrHalfDelta(rmssdBuckets, rmssdValues)?.takeIf { it.isFinite() }

        val validRhrSamples = valid.filter {
            val rhr = it.restingHrBpm
            rhr != null && rhr in MIN_VALID_RESTING_HR_BPM..MAX_VALID_RESTING_HR_BPM
        }
        val avgRhr = if (validRhrSamples.isNotEmpty()) {
            validRhrSamples.mapNotNull { it.restingHrBpm?.toDouble() }.average().takeIf { it.isFinite() }
        } else {
            null
        }
        val rhrBuckets = aggregateSamplesIntoBuckets(validRhrSamples, isMonthly) { it.restingHrBpm?.toDouble() }
        val rhrDelta = if (validRhrSamples.isNotEmpty()) {
            computeSeriesOrHalfDelta(rhrBuckets, validRhrSamples.mapNotNull { it.restingHrBpm?.toDouble() })
                ?.takeIf { it.isFinite() }
        } else {
            null
        }
        return HrvReadinessEvolution(
            sampleCount = valid.size,
            avgRmssdMs = avgRmssd,
            rmssdDeltaMs = rmssdDelta,
            avgRestingHrBpm = avgRhr,
            restingHrDeltaBpm = rhrDelta,
            rmssdSeries = rmssdBuckets
        ).takeIf { it.hasContent }
    }

    private fun aggregateSamplesIntoBuckets(
        samples: List<HrvReadinessSample>,
        isMonthly: Boolean,
        valueSelector: (HrvReadinessSample) -> Double?
    ): List<PhysiologyTrendPoint> {
        val grouped = LinkedHashMap<Int, MutableList<Double>>()
        for (sample in samples) {
            val key = extractBucketKeyFromIso(sample.dateIso, isMonthly)
            val value = valueSelector(sample)
            if (key != null && value != null) {
                grouped.getOrPut(key) { mutableListOf() }.add(value)
            }
        }
        return grouped.entries
            .sortedBy { it.key }
            .map { (bucketKey, values) ->
                PhysiologyTrendPoint(
                    bucketKey = bucketKey,
                    isMonthly = isMonthly,
                    value = values.average(),
                    sampleCount = values.size
                )
            }
    }

    /**
     * Consolidates Aerobic Efficiency (`EF`) and Cardio/Output baselines into a single `LEFT JOIN`
     * pass ordered chronologically (`w.timeStart ASC`) so workouts with zero `ExtremumValues` rows
     * still contribute `SPEED_AVERAGE_mps` (`REQ-SPT-009.2`, `REQ-SPT-010.3`).
     */
    private fun queryAerobicEfficiencyAndCardioOutput(
        db: SQLiteDatabase,
        schema: InsightQuerySchema,
        filter: InsightQueryFilter,
        speedAvgCol: String
    ): PhysiologyExtremaSnapshot {
        val isMonthly = filter.horizon is SportingHorizon.Year
        val bucketExpr = bucketSqlExpr(schema.timeStartCol, isMonthly)
        val st = "e.${schema.extremaSensorTypeCol}"
        val et = "e.${schema.extremaTypeCol}"
        val v = "e.${schema.extremaValueCol}"
        val query = """
            SELECT
                $bucketExpr AS bkt,
                w.$speedAvgCol AS avg_spd,
                MAX(CASE WHEN $st = '${SensorType.POWER.name}'
                         AND $et = '${ExtremaType.EFFICIENCY_FACTOR.name}' THEN $v END) AS stored_pwr_ef,
                MAX(CASE WHEN $st = '${SensorType.SPEED_mps.name}'
                         AND $et = '${ExtremaType.EFFICIENCY_FACTOR.name}' THEN $v END) AS stored_spd_ef,
                MAX(CASE WHEN $st = '${SensorType.POWER.name}'
                         AND $et = '${ExtremaType.AEROBIC_DECOUPLING.name}' THEN $v END) AS pwr_dec,
                MAX(CASE WHEN $st = '${SensorType.SPEED_mps.name}'
                         AND $et = '${ExtremaType.AEROBIC_DECOUPLING.name}' THEN $v END) AS spd_dec,
                MAX(CASE WHEN $st = '${SensorType.POWER.name}' AND $et = '${ExtremaType.AVG.name}'
                         AND $v > 0 AND $v <= $MAX_VALID_POWER_WATTS THEN $v END) AS avg_pwr,
                MAX(CASE WHEN $st = '${SensorType.POWER.name}' AND $et = '${ExtremaType.MAX.name}'
                         AND $v > 0 AND $v <= $MAX_VALID_POWER_WATTS THEN $v END) AS max_pwr,
                MAX(CASE WHEN $st = '${SensorType.HR.name}' AND $et = '${ExtremaType.AVG.name}'
                         AND $v >= $MIN_VALID_HR_BPM AND $v <= $MAX_VALID_HR_BPM THEN $v END) AS avg_hr,
                MAX(CASE WHEN $st = '${SensorType.HR.name}' AND $et = '${ExtremaType.MAX.name}'
                         AND $v >= $MIN_VALID_HR_BPM AND $v <= $MAX_VALID_HR_BPM THEN $v END) AS max_hr
            FROM ${schema.table} w
            LEFT JOIN ${schema.extremaTable} e ON w.${schema.idCol} = e.${schema.extremaWorkoutIdCol}
            WHERE ${filter.whereSqlJoined} AND w.${schema.timeStartCol} IS NOT NULL
            GROUP BY w.${schema.idCol}
            ORDER BY w.${schema.timeStartCol} ASC
        """.trimIndent()
        return runRecoverableSql(PhysiologyExtremaSnapshot()) {
            db.rawQuery(query, filter.argsArray).use { cursor ->
                parseEfAndCardioCursor(cursor, filter.sportFilter, isMonthly)
            }
        }
    }

    private class EfCardioCursorIndices(cursor: Cursor) {
        val bkt = cursor.getColumnIndexOrThrow("bkt")
        val spd = cursor.getColumnIndexOrThrow("avg_spd")
        val pwrEf = cursor.getColumnIndexOrThrow("stored_pwr_ef")
        val spdEf = cursor.getColumnIndexOrThrow("stored_spd_ef")
        val pwrDec = cursor.getColumnIndexOrThrow("pwr_dec")
        val spdDec = cursor.getColumnIndexOrThrow("spd_dec")
        val pwr = cursor.getColumnIndexOrThrow("avg_pwr")
        val maxPwr = cursor.getColumnIndexOrThrow("max_pwr")
        val hr = cursor.getColumnIndexOrThrow("avg_hr")
        val maxHr = cursor.getColumnIndexOrThrow("max_hr")
    }

    private fun parseEfAndCardioCursor(
        cursor: Cursor,
        sportFilter: SportingSportFilter,
        isMonthly: Boolean
    ): PhysiologyExtremaSnapshot {
        val idx = EfCardioCursorIndices(cursor)
        val efRecords = mutableListOf<WorkoutEfRecord>()
        val hrValues = mutableListOf<Double>()
        var peakHr: Double? = null
        val pwrValues = mutableListOf<Double>()
        var peakPwr: Double? = null
        val speedValues = mutableListOf<Double>()
        val hrByBucket = LinkedHashMap<Int, MutableList<Double>>()
        while (cursor.moveToNext()) {
            parseSingleEfRow(cursor, idx, sportFilter, isMonthly)?.let { efRecords.add(it) }
            val bkt = if (!cursor.isNull(idx.bkt)) cursor.getInt(idx.bkt) else null
            getNullableDouble(cursor, idx.hr)?.let { hr ->
                hrValues.add(hr)
                if (bkt != null && isValidBucketKey(bkt, isMonthly)) {
                    hrByBucket.getOrPut(bkt) { mutableListOf() }.add(hr)
                }
            }
            peakHr = updateNullableMax(peakHr, getNullableDouble(cursor, idx.maxHr))
            getNullableDouble(cursor, idx.pwr)?.let { pwrValues.add(it) }
            peakPwr = updateNullableMax(peakPwr, getNullableDouble(cursor, idx.maxPwr))
            getNullableDouble(cursor, idx.spd)
                ?.takeIf { it in MIN_VALID_SPEED_MPS..MAX_VALID_SPEED_MPS }
                ?.let { speedValues.add(it) }
        }
        val hrSeries = hrByBucket.entries
            .sortedBy { it.key }
            .map { (k, list) -> PhysiologyTrendPoint(k, isMonthly, list.average(), list.size) }
        val cardio = CardioOutputSummary(
            hrTrackedCount = hrValues.size,
            avgHrBpm = hrValues.takeIf { it.isNotEmpty() }?.average()?.takeIf { it.isFinite() }?.roundToInt(),
            peakHrBpm = peakHr?.takeIf { it.isFinite() }?.roundToInt(),
            powerTrackedCount = pwrValues.size,
            avgPowerWatts = pwrValues.takeIf { it.isNotEmpty() }?.average()?.takeIf { it.isFinite() }?.roundToInt(),
            peakPowerWatts = peakPwr?.takeIf { it.isFinite() }?.roundToInt(),
            speedTrackedCount = speedValues.size,
            avgSpeedMps = speedValues.takeIf { it.isNotEmpty() }?.average()?.takeIf { it.isFinite() },
            hrSeries = hrSeries
        ).takeIf { it.hasContent }
        return PhysiologyExtremaSnapshot(
            aerobicEfficiency = aggregateEfRecords(efRecords, isMonthly),
            cardioOutput = cardio
        )
    }

    private fun parseSingleEfRow(
        cursor: Cursor,
        idx: EfCardioCursorIndices,
        sportFilter: SportingSportFilter,
        isMonthly: Boolean
    ): WorkoutEfRecord? {
        val bucketKey = if (!cursor.isNull(idx.bkt)) cursor.getInt(idx.bkt) else null
        if (bucketKey == null || !isValidBucketKey(bucketKey, isMonthly)) return null
        val avgHr = getNullableDouble(cursor, idx.hr)
        val avgPwr = getNullableDouble(cursor, idx.pwr)
        val avgSpd = getNullableDouble(cursor, idx.spd)?.takeIf { it in MIN_VALID_SPEED_MPS..MAX_VALID_SPEED_MPS }
        val powerEf = resolveValidEf(
            stored = getNullableDouble(cursor, idx.pwrEf),
            computed = if (avgPwr != null && avgHr != null) {
                PowerPhysiologyCalculator.calculateEfficiencyFactorPower(avgPwr, avgHr)
            } else {
                null
            }
        )
        val speedEf = resolveValidEf(
            stored = getNullableDouble(cursor, idx.spdEf),
            computed = if (avgSpd != null && avgHr != null) {
                PowerPhysiologyCalculator.calculateEfficiencyFactorSpeed(avgSpd, avgHr)
            } else {
                null
            }
        )
        val pwrDec = getNullableDouble(cursor, idx.pwrDec)
            ?.takeIf { it in MIN_VALID_DECOUPLING_PCT..MAX_VALID_DECOUPLING_PCT }
        val spdDec = getNullableDouble(cursor, idx.spdDec)
            ?.takeIf { it in MIN_VALID_DECOUPLING_PCT..MAX_VALID_DECOUPLING_PCT }
        val preferSpeed = sportFilter == SportingSportFilter.RUNNING
        return selectWorkoutEfRecord(bucketKey, preferSpeed, powerEf, pwrDec, speedEf, spdDec)
    }

    private fun resolveValidEf(stored: Double?, computed: Double?): Double? =
        stored?.takeIf { it in MIN_VALID_EF..MAX_VALID_EF }
            ?: computed?.takeIf { it in MIN_VALID_EF..MAX_VALID_EF }

    private fun selectWorkoutEfRecord(
        bucketKey: Int,
        preferSpeed: Boolean,
        powerEf: Double?,
        pwrDec: Double?,
        speedEf: Double?,
        spdDec: Double?
    ): WorkoutEfRecord? = when {
        preferSpeed && speedEf != null -> WorkoutEfRecord(bucketKey, false, speedEf, spdDec)
        powerEf != null -> WorkoutEfRecord(bucketKey, true, powerEf, pwrDec)
        speedEf != null -> WorkoutEfRecord(bucketKey, false, speedEf, spdDec)
        else -> null
    }

    private fun aggregateEfRecords(
        records: List<WorkoutEfRecord>,
        isMonthly: Boolean
    ): AerobicEfficiencyEvolution? {
        val powerRecords = records.filter { it.isPowerBased && it.efValue.isFinite() }
        val speedRecords = records.filter { !it.isPowerBased && it.efValue.isFinite() }
        val powerCohort = buildEfCohort(powerRecords, isPowerBased = true, isMonthly = isMonthly)
        val speedCohort = buildEfCohort(speedRecords, isPowerBased = false, isMonthly = isMonthly)
        val usePower = powerCohort != null && (speedCohort == null || powerRecords.size >= speedRecords.size)
        val primary = if (usePower) powerCohort else speedCohort
        val secondary = if (usePower) speedCohort else powerCohort
        return primary?.copy(secondaryCohort = secondary)
    }

    private fun buildEfCohort(
        cohort: List<WorkoutEfRecord>,
        isPowerBased: Boolean,
        isMonthly: Boolean
    ): AerobicEfficiencyEvolution? {
        val allVals = cohort.map { it.efValue }
        val avgEf = allVals.takeIf { it.isNotEmpty() }?.average()?.takeIf { it.isFinite() } ?: return null
        val grouped = LinkedHashMap<Int, MutableList<Double>>()
        for (rec in cohort) {
            grouped.getOrPut(rec.bucketKey) { mutableListOf() }.add(rec.efValue)
        }
        val series = grouped.entries
            .sortedBy { it.key }
            .mapNotNull { (bkt, vals) ->
                val mean = vals.average()
                if (mean.isFinite()) PhysiologyTrendPoint(bkt, isMonthly, mean, vals.size) else null
            }
        val decouplingVals = cohort.mapNotNull { it.decouplingPct?.takeIf { pct -> pct.isFinite() } }
        val avgDecoupling = decouplingVals.takeIf { it.isNotEmpty() }?.average()?.takeIf { it.isFinite() }
        return AerobicEfficiencyEvolution(
            isPowerBased = isPowerBased,
            sampleCount = cohort.size,
            avgEf = avgEf,
            efDelta = computeSeriesOrHalfDelta(series, allVals)?.takeIf { it.isFinite() },
            avgDecouplingPct = avgDecoupling,
            series = series
        ).takeIf { it.hasContent }
    }

    private fun updateNullableMax(current: Double?, candidate: Double?): Double? = when {
        candidate == null -> current
        current == null -> candidate
        else -> max(current, candidate)
    }

    /**
     * Computes outlier-resilient Y-axis domain bounds using IQR clamping (`Q1 - 1.5*IQR .. Q3 + 1.5*IQR`)
     * when `values.size >= 4` (`design_guidelines.md §2.6`, Rule 48).
     */
    fun computeOutlierResilientBounds(values: List<Double>): PhysiologyYAxisBounds {
        val finite = values.filter { it.isFinite() }.sorted()
        if (finite.isEmpty()) return PhysiologyYAxisBounds(0.0, 1.0)
        val rawMin: Double
        val rawMax: Double
        if (finite.size >= IQR_MIN_SAMPLE_COUNT) {
            val q1 = linearPercentile(finite, IQR_LOWER_QUANTILE)
            val q3 = linearPercentile(finite, IQR_UPPER_QUANTILE)
            val iqr = (q3 - q1).coerceAtLeast(0.0)
            if (iqr > MIN_AXIS_SPAN_EPSILON) {
                val lowerFence = q1 - IQR_WHISKER_MULTIPLIER * iqr
                val upperFence = q3 + IQR_WHISKER_MULTIPLIER * iqr
                val inliers = finite.filter { it in lowerFence..upperFence }
                rawMin = inliers.firstOrNull() ?: finite.first()
                rawMax = inliers.lastOrNull() ?: finite.last()
            } else {
                rawMin = finite.first()
                rawMax = finite.last()
            }
        } else {
            rawMin = finite.first()
            rawMax = finite.last()
        }
        val span = rawMax - rawMin
        val pad = if (span > MIN_AXIS_SPAN_EPSILON) {
            span * BOUNDS_PADDING_FRACTION
        } else {
            max(kotlin.math.abs(rawMax) * FLAT_SERIES_DEFAULT_PAD_FRACTION, FLAT_SERIES_MIN_PAD)
        }
        return PhysiologyYAxisBounds(
            minValue = (rawMin - pad).coerceAtLeast(0.0),
            maxValue = rawMax + pad
        )
    }

    private fun linearPercentile(sorted: List<Double>, fraction: Double): Double {
        if (sorted.size == 1) return sorted[0]
        val pos = fraction * (sorted.size - 1)
        val lower = floor(pos).toInt().coerceIn(0, sorted.lastIndex)
        val upper = ceil(pos).toInt().coerceIn(0, sorted.lastIndex)
        val weight = pos - lower
        return sorted[lower] + weight * (sorted[upper] - sorted[lower])
    }

    private fun computeSeriesOrHalfDelta(
        series: List<PhysiologyTrendPoint>,
        chronologicalValues: List<Double>
    ): Double? = when {
        series.size >= 2 -> series.last().value - series.first().value
        chronologicalValues.size >= MIN_SAMPLES_FOR_SPLIT_DELTA -> {
            val mid = chronologicalValues.size / 2
            chronologicalValues.subList(mid, chronologicalValues.size).average() -
                chronologicalValues.subList(0, mid).average()
        }
        else -> null
    }

    private fun extractBucketKeyFromIso(dateIso: String, isMonthly: Boolean): Int? {
        if (dateIso.length < ISO_DATE_MIN_LEN) return null
        val key = if (isMonthly) {
            dateIso.substring(ISO_MONTH_START, ISO_MONTH_END).toIntOrNull()
        } else {
            dateIso.substring(0, ISO_YEAR_LEN).toIntOrNull()
        }
        return key?.takeIf { isValidBucketKey(it, isMonthly) }
    }

    private fun bucketSqlExpr(timeStartCol: String, isMonthly: Boolean): String = if (isMonthly) {
        "CAST(strftime('%m', w.$timeStartCol, 'localtime') AS INTEGER)"
    } else {
        "CAST(strftime('%Y', w.$timeStartCol, 'localtime') AS INTEGER)"
    }

    private fun isValidBucketKey(key: Int, isMonthly: Boolean): Boolean = if (isMonthly) {
        key in 1..MONTHS_IN_YEAR
    } else {
        key > MIN_VALID_YEAR
    }

    private fun getNullableDouble(cursor: Cursor, colIndex: Int): Double? =
        if (!cursor.isNull(colIndex)) cursor.getDouble(colIndex).takeIf { it.isFinite() } else null

    private fun toClampedPct(count: Int, total: Int): Int {
        if (total <= 0) return 0
        val pct = (count.toDouble() / total.toDouble()) * PERCENT_SCALE
        return if (pct.isFinite()) min(PERCENT_MAX, pct.roundToInt().coerceAtLeast(0)) else 0
    }
}
