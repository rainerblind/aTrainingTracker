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

private data class ChannelFidelitySnapshot(
    val channelCoverage: List<SensorChannelCoverage> = emptyList(),
    val multiSensorWorkoutsCount: Int = 0,
    val multiSensorCoveragePct: Int = 0,
    val averageChannelsPerSession: Double = 0.0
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
        val fidelity = queryChannelCoverageAndFidelity(db, schema, filter, totalWorkouts)
        val radar = queryRadarTelemetry(db, schema, filter)
        return SportingSensorTelemetry(
            totalWorkouts = totalWorkouts,
            protocolBreakdown = protocolBreakdown,
            channelCoverage = fidelity.channelCoverage,
            multiSensorWorkoutsCount = fidelity.multiSensorWorkoutsCount,
            multiSensorCoveragePct = fidelity.multiSensorCoveragePct,
            averageChannelsPerSession = fidelity.averageChannelsPerSession,
            radarTelemetry = radar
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
        val ef = queryAerobicEfficiencyEvolution(db, schema, filter, speedAvgCol)
        val cardio = queryCardioOutputSummary(db, schema, filter, speedAvgCol)
        return SportingPhysiologyEvolution(
            hrvReadiness = hrv,
            aerobicEfficiency = ef,
            cardioOutput = cardio
        )
    }

    fun queryFilteredWorkoutIds(
        db: SQLiteDatabase,
        schema: InsightQuerySchema,
        filter: InsightQueryFilter
    ): Set<Long> {
        val query = "SELECT ${schema.idCol} AS wid FROM ${schema.table} WHERE ${filter.whereSql}"
        return try {
            db.rawQuery(query, filter.argsArray).use { cursor -> readWorkoutIdsCursor(cursor) }
        } catch (_: Throwable) {
            emptySet()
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

    private fun queryChannelCoverageAndFidelity(
        db: SQLiteDatabase,
        schema: InsightQuerySchema,
        filter: InsightQueryFilter,
        totalWorkouts: Int
    ): ChannelFidelitySnapshot {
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
                         AND $v >= 0 THEN 1 ELSE 0 END) AS has_radar
            FROM ${schema.table} w
            INNER JOIN ${schema.extremaTable} e ON w.${schema.idCol} = e.${schema.extremaWorkoutIdCol}
            WHERE ${filter.whereSqlJoined}
            GROUP BY w.${schema.idCol}
        """.trimIndent()
        return try {
            db.rawQuery(query, filter.argsArray).use { cursor ->
                parseChannelFidelityCursor(cursor, totalWorkouts)
            }
        } catch (_: Throwable) {
            ChannelFidelitySnapshot()
        }
    }

    private fun parseChannelFidelityCursor(cursor: Cursor, totalWorkouts: Int): ChannelFidelitySnapshot {
        val hrIdx = cursor.getColumnIndexOrThrow("has_hr")
        val pwrIdx = cursor.getColumnIndexOrThrow("has_pwr")
        val cadIdx = cursor.getColumnIndexOrThrow("has_cad")
        val baroIdx = cursor.getColumnIndexOrThrow("has_baro")
        val radarIdx = cursor.getColumnIndexOrThrow("has_radar")
        var hrCnt = 0
        var pwrCnt = 0
        var cadCnt = 0
        var baroCnt = 0
        var radarCnt = 0
        var multiSensorCnt = 0
        var totalChannelsAccum = 0
        var sessionsWithAnyChannel = 0
        while (cursor.moveToNext()) {
            val h = cursor.getInt(hrIdx)
            val p = cursor.getInt(pwrIdx)
            val c = cursor.getInt(cadIdx)
            val b = cursor.getInt(baroIdx)
            val r = cursor.getInt(radarIdx)
            val channelSum = h + p + c + b + r
            if (channelSum > 0) {
                sessionsWithAnyChannel++
                totalChannelsAccum += channelSum
            }
            if (channelSum >= MULTI_SENSOR_MIN_CHANNELS) multiSensorCnt++
            hrCnt += h
            pwrCnt += p
            cadCnt += c
            baroCnt += b
            radarCnt += r
        }
        val coverage = buildList {
            addChannelIfPresent(SensorChannelKind.HEART_RATE, hrCnt, totalWorkouts)
            addChannelIfPresent(SensorChannelKind.POWER, pwrCnt, totalWorkouts)
            addChannelIfPresent(SensorChannelKind.CADENCE, cadCnt, totalWorkouts)
            addChannelIfPresent(SensorChannelKind.BAROMETER, baroCnt, totalWorkouts)
            addChannelIfPresent(SensorChannelKind.RADAR, radarCnt, totalWorkouts)
        }
        val multiPct = toClampedPct(multiSensorCnt, totalWorkouts)
        val avgChannels = if (sessionsWithAnyChannel > 0) {
            totalChannelsAccum.toDouble() / sessionsWithAnyChannel.toDouble()
        } else {
            0.0
        }
        return ChannelFidelitySnapshot(
            channelCoverage = coverage,
            multiSensorWorkoutsCount = multiSensorCnt,
            multiSensorCoveragePct = multiPct,
            averageChannelsPerSession = avgChannels
        )
    }

    private fun MutableList<SensorChannelCoverage>.addChannelIfPresent(
        kind: SensorChannelKind,
        count: Int,
        totalWorkouts: Int
    ) {
        if (count > 0 && totalWorkouts > 0) {
            add(SensorChannelCoverage(kind, count, toClampedPct(count, totalWorkouts)))
        }
    }

    private fun queryRadarTelemetry(
        db: SQLiteDatabase,
        schema: InsightQuerySchema,
        filter: InsightQueryFilter
    ): RadarSafetyTelemetry? {
        val st = "e.${schema.extremaSensorTypeCol}"
        val et = "e.${schema.extremaTypeCol}"
        val v = "e.${schema.extremaValueCol}"
        val query = """
            SELECT
                COUNT(*) AS radar_cnt,
                IFNULL(SUM(veh_count), 0) AS total_veh,
                IFNULL(SUM(large_veh_count), 0) AS total_large_veh,
                MAX(max_approach_mps) AS peak_approach_mps
            FROM (
                SELECT
                    w.${schema.idCol},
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
                  AND $st IN ('${SensorType.RADAR_VEHICLE_COUNT.name}', '${SensorType.RADAR_LARGE_VEHICLE_COUNT.name}',
                              '${SensorType.RADAR_APPROACH_SPEED_mps.name}')
                GROUP BY w.${schema.idCol}
                HAVING veh_count IS NOT NULL OR max_approach_mps IS NOT NULL
            )
        """.trimIndent()
        return try {
            db.rawQuery(query, filter.argsArray).use { cursor -> parseRadarCursor(cursor) }
        } catch (_: Throwable) {
            null
        }
    }

    private fun parseRadarCursor(cursor: Cursor): RadarSafetyTelemetry? {
        if (!cursor.moveToFirst()) return null
        val radarCnt = cursor.getInt(cursor.getColumnIndexOrThrow("radar_cnt"))
        val totalVeh = cursor.getDouble(cursor.getColumnIndexOrThrow("total_veh")).roundToInt().coerceAtLeast(0)
        val largeVeh = cursor.getDouble(cursor.getColumnIndexOrThrow("total_large_veh")).roundToInt().coerceAtLeast(0)
        val speedIdx = cursor.getColumnIndexOrThrow("peak_approach_mps")
        val maxSpeed = if (!cursor.isNull(speedIdx)) cursor.getDouble(speedIdx).takeIf { it > 0.0 } else null
        return RadarSafetyTelemetry(
            radarWorkoutsCount = radarCnt,
            totalVehiclesTracked = totalVeh,
            largeVehiclesTracked = largeVeh,
            maxApproachSpeedMps = maxSpeed
        ).takeIf { it.hasContent }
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
        if (valid.isEmpty()) return null

        val rmssdValues = valid.mapNotNull { it.rmssdMs }
        val avgRmssd = rmssdValues.average()
        val rmssdBuckets = aggregateSamplesIntoBuckets(valid, isMonthly) { it.rmssdMs }
        val rmssdDelta = computeSeriesOrHalfDelta(rmssdBuckets, rmssdValues)

        val validRhrSamples = valid.filter {
            val rhr = it.restingHrBpm
            rhr != null && rhr in MIN_VALID_RESTING_HR_BPM..MAX_VALID_RESTING_HR_BPM
        }
        val avgRhr = if (validRhrSamples.isNotEmpty()) {
            validRhrSamples.mapNotNull { it.restingHrBpm?.toDouble() }.average()
        } else {
            null
        }
        val rhrBuckets = aggregateSamplesIntoBuckets(validRhrSamples, isMonthly) { it.restingHrBpm?.toDouble() }
        val rhrDelta = if (validRhrSamples.isNotEmpty()) {
            computeSeriesOrHalfDelta(rhrBuckets, validRhrSamples.mapNotNull { it.restingHrBpm?.toDouble() })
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

    private fun queryAerobicEfficiencyEvolution(
        db: SQLiteDatabase,
        schema: InsightQuerySchema,
        filter: InsightQueryFilter,
        speedAvgCol: String
    ): AerobicEfficiencyEvolution? {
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
                MAX(CASE WHEN $st = '${SensorType.HR.name}' AND $et = '${ExtremaType.AVG.name}'
                         AND $v >= $MIN_VALID_HR_BPM AND $v <= $MAX_VALID_HR_BPM THEN $v END) AS avg_hr
            FROM ${schema.table} w
            INNER JOIN ${schema.extremaTable} e ON w.${schema.idCol} = e.${schema.extremaWorkoutIdCol}
            WHERE ${filter.whereSqlJoined} AND w.${schema.timeStartCol} IS NOT NULL
            GROUP BY w.${schema.idCol}
            ORDER BY w.${schema.timeStartCol} ASC
        """.trimIndent()
        val records = try {
            db.rawQuery(query, filter.argsArray).use { cursor ->
                parseEfRecordsCursor(cursor, filter.sportFilter, isMonthly)
            }
        } catch (_: Throwable) {
            return null
        }
        return aggregateEfRecords(records, isMonthly)
    }

    private class EfCursorIndices(cursor: Cursor) {
        val bkt = cursor.getColumnIndexOrThrow("bkt")
        val spd = cursor.getColumnIndexOrThrow("avg_spd")
        val pwrEf = cursor.getColumnIndexOrThrow("stored_pwr_ef")
        val spdEf = cursor.getColumnIndexOrThrow("stored_spd_ef")
        val pwrDec = cursor.getColumnIndexOrThrow("pwr_dec")
        val spdDec = cursor.getColumnIndexOrThrow("spd_dec")
        val pwr = cursor.getColumnIndexOrThrow("avg_pwr")
        val hr = cursor.getColumnIndexOrThrow("avg_hr")
    }

    private fun parseEfRecordsCursor(
        cursor: Cursor,
        sportFilter: SportingSportFilter,
        isMonthly: Boolean
    ): List<WorkoutEfRecord> {
        val idx = EfCursorIndices(cursor)
        val records = mutableListOf<WorkoutEfRecord>()
        while (cursor.moveToNext()) {
            parseSingleEfRow(cursor, idx, sportFilter, isMonthly)?.let { records.add(it) }
        }
        return records
    }

    private fun parseSingleEfRow(
        cursor: Cursor,
        idx: EfCursorIndices,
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
        val powerRecords = records.filter { it.isPowerBased }
        val speedRecords = records.filter { !it.isPowerBased }
        val usePower = powerRecords.size >= speedRecords.size && powerRecords.isNotEmpty()
        val cohort = if (usePower) powerRecords else speedRecords
        if (cohort.isEmpty()) return null

        val grouped = LinkedHashMap<Int, MutableList<Double>>()
        for (rec in cohort) {
            grouped.getOrPut(rec.bucketKey) { mutableListOf() }.add(rec.efValue)
        }
        val series = grouped.entries
            .sortedBy { it.key }
            .map { (bkt, vals) -> PhysiologyTrendPoint(bkt, isMonthly, vals.average(), vals.size) }
        val allVals = cohort.map { it.efValue }
        val decouplingVals = cohort.mapNotNull { it.decouplingPct }
        return AerobicEfficiencyEvolution(
            isPowerBased = usePower,
            sampleCount = cohort.size,
            avgEf = allVals.average(),
            efDelta = computeSeriesOrHalfDelta(series, allVals),
            avgDecouplingPct = if (decouplingVals.isNotEmpty()) decouplingVals.average() else null,
            series = series
        ).takeIf { it.hasContent }
    }

    private fun queryCardioOutputSummary(
        db: SQLiteDatabase,
        schema: InsightQuerySchema,
        filter: InsightQueryFilter,
        speedAvgCol: String
    ): CardioOutputSummary? {
        val isMonthly = filter.horizon is SportingHorizon.Year
        val bucketExpr = bucketSqlExpr(schema.timeStartCol, isMonthly)
        val st = "e.${schema.extremaSensorTypeCol}"
        val et = "e.${schema.extremaTypeCol}"
        val v = "e.${schema.extremaValueCol}"
        val query = """
            SELECT
                $bucketExpr AS bkt,
                w.$speedAvgCol AS avg_spd,
                MAX(CASE WHEN $st = '${SensorType.HR.name}' AND $et = '${ExtremaType.AVG.name}'
                         AND $v >= $MIN_VALID_HR_BPM AND $v <= $MAX_VALID_HR_BPM THEN $v END) AS avg_hr,
                MAX(CASE WHEN $st = '${SensorType.HR.name}' AND $et = '${ExtremaType.MAX.name}'
                         AND $v >= $MIN_VALID_HR_BPM AND $v <= $MAX_VALID_HR_BPM THEN $v END) AS max_hr,
                MAX(CASE WHEN $st = '${SensorType.POWER.name}' AND $et = '${ExtremaType.AVG.name}'
                         AND $v > 0 AND $v <= $MAX_VALID_POWER_WATTS THEN $v END) AS avg_pwr,
                MAX(CASE WHEN $st = '${SensorType.POWER.name}' AND $et = '${ExtremaType.MAX.name}'
                         AND $v > 0 AND $v <= $MAX_VALID_POWER_WATTS THEN $v END) AS max_pwr
            FROM ${schema.table} w
            LEFT JOIN ${schema.extremaTable} e ON w.${schema.idCol} = e.${schema.extremaWorkoutIdCol}
            WHERE ${filter.whereSqlJoined} AND w.${schema.timeStartCol} IS NOT NULL
            GROUP BY w.${schema.idCol}
        """.trimIndent()
        return try {
            db.rawQuery(query, filter.argsArray).use { cursor ->
                parseCardioOutputCursor(cursor, isMonthly)
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun parseCardioOutputCursor(cursor: Cursor, isMonthly: Boolean): CardioOutputSummary? {
        val bktIdx = cursor.getColumnIndexOrThrow("bkt")
        val spdIdx = cursor.getColumnIndexOrThrow("avg_spd")
        val avgHrIdx = cursor.getColumnIndexOrThrow("avg_hr")
        val maxHrIdx = cursor.getColumnIndexOrThrow("max_hr")
        val avgPwrIdx = cursor.getColumnIndexOrThrow("avg_pwr")
        val maxPwrIdx = cursor.getColumnIndexOrThrow("max_pwr")
        val hrValues = mutableListOf<Double>()
        var peakHr: Double? = null
        val pwrValues = mutableListOf<Double>()
        var peakPwr: Double? = null
        val speedValues = mutableListOf<Double>()
        val hrByBucket = LinkedHashMap<Int, MutableList<Double>>()
        while (cursor.moveToNext()) {
            val bkt = if (!cursor.isNull(bktIdx)) cursor.getInt(bktIdx) else null
            getNullableDouble(cursor, avgHrIdx)?.let { hr ->
                hrValues.add(hr)
                if (bkt != null && isValidBucketKey(bkt, isMonthly)) {
                    hrByBucket.getOrPut(bkt) { mutableListOf() }.add(hr)
                }
            }
            peakHr = updateNullableMax(peakHr, getNullableDouble(cursor, maxHrIdx))
            getNullableDouble(cursor, avgPwrIdx)?.let { pwrValues.add(it) }
            peakPwr = updateNullableMax(peakPwr, getNullableDouble(cursor, maxPwrIdx))
            getNullableDouble(cursor, spdIdx)
                ?.takeIf { it in MIN_VALID_SPEED_MPS..MAX_VALID_SPEED_MPS }
                ?.let { speedValues.add(it) }
        }
        val hrSeries = hrByBucket.entries
            .sortedBy { it.key }
            .map { (k, list) -> PhysiologyTrendPoint(k, isMonthly, list.average(), list.size) }
        return CardioOutputSummary(
            hrTrackedCount = hrValues.size,
            avgHrBpm = hrValues.takeIf { it.isNotEmpty() }?.average()?.roundToInt(),
            peakHrBpm = peakHr?.roundToInt(),
            powerTrackedCount = pwrValues.size,
            avgPowerWatts = pwrValues.takeIf { it.isNotEmpty() }?.average()?.roundToInt(),
            peakPowerWatts = peakPwr?.roundToInt(),
            speedTrackedCount = speedValues.size,
            avgSpeedMps = speedValues.takeIf { it.isNotEmpty() }?.average(),
            hrSeries = hrSeries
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

    private fun toClampedPct(count: Int, total: Int): Int = if (total > 0) {
        min(PERCENT_MAX, ((count.toDouble() / total.toDouble()) * PERCENT_SCALE).roundToInt().coerceAtLeast(0))
    } else {
        0
    }
}
