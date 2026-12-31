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
import android.provider.BaseColumns
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.CardioPowerDynamicsRecord
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesRepositoryDao
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.ExtremaUpdateRecord
import com.atrainingtracker.trainingtracker.physiology.PowerHrDynamicsCalculator
import com.atrainingtracker.trainingtracker.physiology.PowerOutlierClassifier
import com.atrainingtracker.trainingtracker.physiology.PowerOutlierInput
import com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator
import com.atrainingtracker.trainingtracker.physiology.PowerTrainingMetricsResult
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper
import com.google.android.gms.maps.model.LatLng
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

/**
 * Pre-commit retained-sample summary & extrema recomputer for `WorkoutRepository.cropWorkout()`
 * (`REQ-WKO-041.3`, `ATT-9837`). Dynamically scans ALL numeric [SensorType] columns present in
 * `[startRowId..endRowId]` (speed, HR, power, cadence, radar, W'bal, pedal/running dynamics, etc.).
 */
object WorkoutCropExtremaRecomputer {

    private const val MS_PER_SEC = 1_000L
    private const val NULL_ISLAND_EPSILON = 1e-5
    private const val MAX_LATITUDE = 90.0
    private const val MAX_LONGITUDE = 180.0
    private val UTC_FMT = ThreadLocal.withInitial {
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    }

    /**
     * Rejects non-finite, out-of-range, and Null-Island `(0.0, 0.0)` coordinates
     * (`REQ-WKO-041.7`, `docs/coding_standards.md` §5.9).
     */
    fun isValidRetainedCoordinate(lat: Double, lng: Double): Boolean =
        lat.isFinite() &&
            lng.isFinite() &&
            lat in -MAX_LATITUDE..MAX_LATITUDE &&
            lng in -MAX_LONGITUDE..MAX_LONGITUDE &&
            !(abs(lat) < NULL_ISLAND_EPSILON && abs(lng) < NULL_ISLAND_EPSILON)

    /**
     * Rejects `null`, non-finite, out-of-range, and Null-Island `(0.0, 0.0)` coordinates
     * (`REQ-WKO-041.7`, `docs/coding_standards.md` §5.9).
     */
    fun isValidRetainedCoordinate(latLng: LatLng?): Boolean =
        latLng != null && isValidRetainedCoordinate(latLng.latitude, latLng.longitude)

    /** Resolved retained GPS endpoints & extrema records for [WorkoutRepository.cropWorkout]. */
    data class RetainedGeoExtrema(
        val validLatLngs: List<LatLng>,
        val startLatLng: LatLng?,
        val endLatLng: LatLng?,
        val apexLatLng: LatLng?,
        val maxDisplacementMeters: Double?,
        val extremaRecords: List<ExtremaUpdateRecord>,
        val clearedSensors: Set<SensorType>
    )

    /**
     * Resolves valid retained coordinates, `START`/`END` endpoints, and `LINE_DISTANCE_m` `MAX`/`END`
     * extrema strictly from [rawLatLngs], ignoring `null`, non-finite, out-of-range, and Null-Island
     * samples even when sample `0` and/or `endIndex` lack a GPS fix (`REQ-WKO-041.7`).
     */
    fun computeRetainedGeoExtrema(rawLatLngs: List<LatLng?>): RetainedGeoExtrema {
        val validLatLngs = rawLatLngs.mapNotNull { it?.takeIf(::isValidRetainedCoordinate) }
        val start = validLatLngs.firstOrNull()
        val end = validLatLngs.lastOrNull()
        if (start == null || end == null) {
            return RetainedGeoExtrema(
                validLatLngs = emptyList(),
                startLatLng = null,
                endLatLng = null,
                apexLatLng = null,
                maxDisplacementMeters = null,
                extremaRecords = emptyList(),
                clearedSensors = setOf(SensorType.LATITUDE, SensorType.LONGITUDE, SensorType.LINE_DISTANCE_m)
            )
        }
        val records = mutableListOf(
            ExtremaUpdateRecord(SensorType.LATITUDE, ExtremaType.START, start.latitude, start),
            ExtremaUpdateRecord(SensorType.LONGITUDE, ExtremaType.START, start.longitude, start),
            ExtremaUpdateRecord(SensorType.LATITUDE, ExtremaType.END, end.latitude, end),
            ExtremaUpdateRecord(SensorType.LONGITUDE, ExtremaType.END, end.longitude, end)
        )
        val apex = WorkoutClusterEngine.findApexFromPoints(start, validLatLngs, end)
        val maxDisp = WorkoutClusterEngine.distanceBetween(start, apex).toDouble()
        val endDisp = WorkoutClusterEngine.distanceBetween(start, end).toDouble()
        records.add(ExtremaUpdateRecord(SensorType.LINE_DISTANCE_m, ExtremaType.MAX, maxDisp, apex))
        records.add(ExtremaUpdateRecord(SensorType.LINE_DISTANCE_m, ExtremaType.END, endDisp, end))
        return RetainedGeoExtrema(
            validLatLngs = validLatLngs,
            startLatLng = start,
            endLatLng = end,
            apexLatLng = apex,
            maxDisplacementMeters = maxDisp,
            extremaRecords = records,
            clearedSensors = emptySet()
        )
    }

    /** Serializes ephemeral crop recovery metadata via [org.json.JSONObject] (`REQ-STB-039.2`). */
    fun serializeCropBackupJson(workoutId: Long, fileBaseName: String, startIndex: Int, endIndex: Int): String =
        org.json.JSONObject().apply {
            put("workoutId", workoutId); put("fileBaseName", fileBaseName)
            put("startIndex", startIndex); put("endIndex", endIndex)
        }.toString()

    /** Derived power/MMP sensors cleared prior to upsert so shortened crops drop disqualified peaks. */
    val STALE_DERIVED_POWER_SENSORS: Set<SensorType> = setOf(
        SensorType.NORMALIZED_POWER, SensorType.INTENSITY_FACTOR, SensorType.TSS, SensorType.WORK_KJ,
        SensorType.POWER_TO_WEIGHT, SensorType.POWER_PEAK_5S, SensorType.POWER_PEAK_1M,
        SensorType.POWER_PEAK_5M, SensorType.POWER_PEAK_20M
    )

    private val CUMULATIVE_COUNTER_SENSORS: Set<SensorType> = setOf(
        SensorType.RADAR_VEHICLE_COUNT, SensorType.RADAR_LARGE_VEHICLE_COUNT
    )
    private val END_VALUE_SENSORS: Set<SensorType> = setOf(SensorType.W_PRIME_BAL)
    private val POSITIVE_ONLY_SENSORS: Set<SensorType> = setOf(
        SensorType.HR, SensorType.CADENCE, SensorType.RADAR_PASSING_DISTANCE_m,
        SensorType.RADAR_APPROACH_SPEED_mps, SensorType.GROUND_CONTACT_TIME,
        SensorType.VERTICAL_OSCILLATION, SensorType.GROUND_CONTACT_BALANCE,
        SensorType.STEP_LENGTH, SensorType.VERTICAL_RATIO,
        SensorType.PEDAL_SMOOTHNESS_L, SensorType.PEDAL_SMOOTHNESS_R,
        SensorType.TORQUE_EFFECTIVENESS_L, SensorType.TORQUE_EFFECTIVENESS_R
    )
    private val SKIP_DYNAMIC_SENSORS: Set<SensorType> = setOf(
        SensorType.LATITUDE, SensorType.LONGITUDE, SensorType.ALTITUDE, SensorType.DISTANCE_m,
        SensorType.LINE_DISTANCE_m, SensorType.TIME_TOTAL, SensorType.TIME_ACTIVE, SensorType.TIME_LAP,
        SensorType.TIME_OF_DAY, SensorType.LAP_NR, SensorType.CALORIES, SensorType.ACTIVITY_AND_CARRIAGE_MODE
    )

    /** Input window parameters for pre-commit retained-sample summary & extrema recomputation. */
    data class RetainedCropRequest(
        val tableName: String, val workoutId: Long, val startRowId: Long,
        val endRowId: Long, val retainedActiveTimeS: Int, val bSportType: BSportType
    )

    /** Aggregated retained-sample metrics computed strictly from `[startRowId..endRowId]`. */
    data class RetainedCropStats(
        val calories: Long?, val extremaRecords: List<ExtremaUpdateRecord>,
        val cardioPowerDynamics: CardioPowerDynamicsRecord?, val retainedEndTimestampMs: Long?,
        val emptyColumnSensors: Set<SensorType> = emptySet(),
        val isHardPowerOutlier: Boolean = false
    )

    private class Series(val positiveOnly: Boolean) {
        var min = Double.POSITIVE_INFINITY; var max = Double.NEGATIVE_INFINITY
        var sum = 0.0; var count = 0
        var first: Double? = null; var last: Double? = null
        var minPos: LatLng? = null; var maxPos: LatLng? = null

        private fun isAcceptable(value: Double?): Boolean =
            value != null && value.isFinite() && (!positiveOnly || value > 0.0)

        fun add(value: Double?, pos: LatLng?) {
            if (!isAcceptable(value)) return
            val v = value!!
            if (first == null) first = v
            last = v
            if (v < min) { min = v; minPos = pos }
            if (v > max) { max = v; maxPos = pos }
            sum += v; count++
        }

        fun appendStandard(out: MutableList<ExtremaUpdateRecord>, sensor: SensorType) {
            if (count <= 0) return
            out.add(ExtremaUpdateRecord(sensor, ExtremaType.MIN, min, minPos))
            out.add(ExtremaUpdateRecord(sensor, ExtremaType.MAX, max, maxPos))
            if (sensor != SensorType.SPEED_mps) {
                out.add(ExtremaUpdateRecord(sensor, ExtremaType.AVG, sum / count, null, count))
            }
            if (sensor in END_VALUE_SENSORS) {
                last?.let { out.add(ExtremaUpdateRecord(sensor, ExtremaType.END, it, null)) }
            }
        }

        fun appendCumulative(out: MutableList<ExtremaUpdateRecord>, sensor: SensorType) {
            val endVal = last ?: return
            val delta = first?.let { (endVal - it).coerceAtLeast(0.0) } ?: endVal.coerceAtLeast(0.0)
            out.add(ExtremaUpdateRecord(sensor, ExtremaType.MAX, delta, maxPos))
            out.add(ExtremaUpdateRecord(sensor, ExtremaType.END, delta, null))
        }
    }

    private class Acc {
        val dynamicSeries = LinkedHashMap<SensorType, Series>()
        val powerList = mutableListOf<Double?>(); val speedList = mutableListOf<Double?>()
        val hrList = mutableListOf<Double?>(); val tsSec = mutableListOf<Long?>()
        var firstCal: Long? = null; var lastCal: Long? = null
        var firstEpochSec: Long? = null; var lastEpochMs: Long? = null
    }

    /** Queries retained `[startRowId..endRowId]` rows and recomputes all dynamic extrema, calories & physiology. */
    fun computeRetainedStats(
        context: Context,
        samplesDb: SQLiteDatabase,
        request: RetainedCropRequest
    ): RetainedCropStats = finalizeRetainedStats(
        context = context,
        request = request,
        acc = scanRetainedSamples(samplesDb, request.tableName, request.startRowId, request.endRowId)
    )

    /**
     * Queries retained `[startRowId..endRowId]` rows via [samplesDao] so callers outside `database/`
     * never touch raw `SQLiteDatabase` or `Cursor` instances (`REQ-DAT-057.3`).
     */
    fun computeRetainedStatsFromDao(
        context: Context,
        samplesDao: WorkoutSamplesRepositoryDao,
        request: RetainedCropRequest
    ): RetainedCropStats {
        val acc = Acc()
        samplesDao.streamRetainedCropSamples(
            tableName = request.tableName,
            startRowId = request.startRowId,
            endRowId = request.endRowId,
            skipDynamicSensors = SKIP_DYNAMIC_SENSORS,
            onDynamicSensorsDiscovered = { sensors ->
                for (sensor in sensors) {
                    acc.dynamicSeries[sensor] = Series(sensor in POSITIVE_ONLY_SENSORS)
                }
            },
            onRow = { row ->
                val pos = if (row.lat != null && row.lon != null && isValidRetainedCoordinate(row.lat, row.lon)) {
                    LatLng(row.lat, row.lon)
                } else {
                    null
                }
                val powerVal = row.power?.takeIf { it.isFinite() }
                for ((sensor, rawVal) in row.dynamicSensorValues) {
                    if (sensor == SensorType.PEDAL_POWER_BALANCE &&
                        !com.atrainingtracker.trainingtracker.ui.tracking.PedalPowerBalanceMath
                            .isValidActiveBalanceSample(rawVal, powerVal, row.hasPowerColumn)
                    ) {
                        continue
                    }
                    acc.dynamicSeries[sensor]?.add(rawVal, pos)
                }
                acc.speedList.add(row.speed?.takeIf { it.isFinite() })
                acc.hrList.add(row.hr?.takeIf { it.isFinite() })
                acc.powerList.add(powerVal)
                row.calories?.let { cal ->
                    if (acc.firstCal == null) acc.firstCal = cal
                    acc.lastCal = cal
                }
                val ms = parseUtcMillis(row.timeStr)
                if (ms != null) {
                    acc.lastEpochMs = ms
                    val sec = ms / MS_PER_SEC
                    val base = acc.firstEpochSec ?: sec.also { acc.firstEpochSec = it }
                    acc.tsSec.add((sec - base).coerceAtLeast(0L))
                } else {
                    acc.tsSec.add(null)
                }
            }
        )
        return finalizeRetainedStats(context, request, acc)
    }

    private fun finalizeRetainedStats(
        context: Context,
        request: RetainedCropRequest,
        acc: Acc
    ): RetainedCropStats {
        val extrema = mutableListOf<ExtremaUpdateRecord>()
        val emptyColumnSensors = mutableSetOf<SensorType>()
        for ((sensor, series) in acc.dynamicSeries) {
            if (sensor in CUMULATIVE_COUNTER_SENSORS) {
                if (series.last != null) series.appendCumulative(extrema, sensor) else emptyColumnSensors.add(sensor)
            } else {
                if (series.count > 0) series.appendStandard(extrema, sensor) else emptyColumnSensors.add(sensor)
            }
        }
        val (dynamics, isHardOutlier) = appendPhysiology(context, request, acc, extrema)
        val calories = acc.firstCal?.let { first -> acc.lastCal?.let { (it - first).coerceAtLeast(0L) } }
        return RetainedCropStats(calories, extrema, dynamics, acc.lastEpochMs, emptyColumnSensors, isHardOutlier)
    }

    private fun scanRetainedSamples(db: SQLiteDatabase, table: String, startId: Long, endId: Long): Acc {
        val acc = Acc()
        db.query(
            table, null, "${BaseColumns._ID} >= ? AND ${BaseColumns._ID} <= ?",
            arrayOf(startId.toString(), endId.toString()), null, null, "${BaseColumns._ID} ASC"
        ).use { c ->
            val cols = Cols.from(c)
            for ((sensor, _) in cols.sensorCols) {
                acc.dynamicSeries[sensor] = Series(sensor in POSITIVE_ONLY_SENSORS)
            }
            while (c.moveToNext()) readRow(c, cols, acc)
        }
        return acc
    }

    private fun readRow(c: Cursor, cols: Cols, acc: Acc) {
        val pos = cols.latLng(c)
        val powerVal = cols.dbl(c, cols.power)?.takeIf { it.isFinite() }
        val hasPowerCol = cols.power != -1
        for ((sensor, colIdx) in cols.sensorCols) {
            val rawVal = cols.dbl(c, colIdx)
            if (sensor == SensorType.PEDAL_POWER_BALANCE &&
                !com.atrainingtracker.trainingtracker.ui.tracking.PedalPowerBalanceMath
                    .isValidActiveBalanceSample(rawVal, powerVal, hasPowerCol)
            ) {
                continue
            }
            acc.dynamicSeries[sensor]?.add(rawVal, pos)
        }
        acc.speedList.add(cols.dbl(c, cols.speed)?.takeIf { it.isFinite() })
        acc.hrList.add(cols.dbl(c, cols.hr)?.takeIf { it.isFinite() })
        acc.powerList.add(powerVal)
        cols.lng(c, cols.calories)?.let { cal ->
            if (acc.firstCal == null) acc.firstCal = cal
            acc.lastCal = cal
        }
        val ms = parseUtcMillis(cols.str(c, cols.time))
        if (ms != null) {
            acc.lastEpochMs = ms
            val sec = ms / MS_PER_SEC
            val base = acc.firstEpochSec ?: sec.also { acc.firstEpochSec = it }
            acc.tsSec.add((sec - base).coerceAtLeast(0L))
        } else {
            acc.tsSec.add(null)
        }
    }

    private fun appendPhysiology(
        context: Context,
        request: RetainedCropRequest,
        acc: Acc,
        extrema: MutableList<ExtremaUpdateRecord>
    ): Pair<CardioPowerDynamicsRecord?, Boolean> {
        if (acc.powerList.all { it == null } && acc.speedList.all { it == null } && acc.hrList.all { it == null }) {
            return null to false
        }
        val aero = PowerPhysiologyCalculator.computeAerobicEfficiencyAndDecoupling(
            acc.powerList, acc.speedList, acc.hrList, request.bSportType
        )
        val aeroSensor = if (aero.isPowerBased) SensorType.POWER else SensorType.SPEED_mps
        aero.efficiencyFactor?.let {
            extrema.add(ExtremaUpdateRecord(aeroSensor, ExtremaType.EFFICIENCY_FACTOR, it, null))
        }
        aero.decouplingPct?.let {
            extrema.add(ExtremaUpdateRecord(aeroSensor, ExtremaType.AEROBIC_DECOUPLING, it, null))
        }
        val tsMs = acc.lastEpochMs ?: System.currentTimeMillis()
        val ftp = runCatching { SettingsDataStoreJavaHelper.resolveEffectiveFtpAt(context, tsMs) }
            .getOrNull()?.takeIf { it > 0 }?.toDouble()
        val wt = runCatching { SettingsDataStoreJavaHelper.resolveEffectiveWeightKgAt(context, tsMs) }
            .getOrNull()?.takeIf { it > 0.0f }?.toDouble()
        val pm = PowerPhysiologyCalculator.computePowerTrainingMetrics(
            acc.powerList, request.retainedActiveTimeS, ftp, wt
        )
        appendPowerMetrics(pm, extrema)
        val mmpPeaks = PowerPhysiologyCalculator.computeMmpPeakPowers(acc.powerList, timestampsSec = acc.tsSec)
        for ((peakSensor, watts) in mmpPeaks) extrema.add(ExtremaUpdateRecord(peakSensor, ExtremaType.MAX, watts, null))
        val avgHrBpm = acc.hrList.mapNotNull { it?.takeIf { hr -> hr.isFinite() && hr > 0.0 } }
            .takeIf { it.isNotEmpty() }?.average()
        val isHardOutlier = PowerOutlierClassifier.classifyHardOutlier(
            PowerOutlierInput(
                powerSamplesWatts = acc.powerList,
                peak1mWatts = mmpPeaks[SensorType.POWER_PEAK_1M],
                peak5mWatts = mmpPeaks[SensorType.POWER_PEAK_5M],
                peak20mWatts = mmpPeaks[SensorType.POWER_PEAK_20M],
                activeDurationSec = request.retainedActiveTimeS,
                avgPowerWatts = pm.avgPowerWatts,
                normalizedPowerWatts = pm.normalizedPowerWatts,
                avgHrBpm = avgHrBpm,
                precomputedPowerEf = if (aero.isPowerBased) aero.efficiencyFactor else null
            )
        ).isHardOutlier
        val nonNullTs = acc.tsSec.filterNotNull().takeIf { it.size == acc.tsSec.size }
        val dynamics = PowerHrDynamicsCalculator.calculate(
            acc.powerList, acc.hrList, request.workoutId, 1.0, nonNullTs
        )
        return dynamics to isHardOutlier
    }

    private fun appendPowerMetrics(m: PowerTrainingMetricsResult, out: MutableList<ExtremaUpdateRecord>) {
        m.normalizedPowerWatts?.let {
            out.add(ExtremaUpdateRecord(SensorType.NORMALIZED_POWER, ExtremaType.AVG, it, null))
            out.add(ExtremaUpdateRecord(SensorType.NORMALIZED_POWER, ExtremaType.END, it, null))
        }
        m.intensityFactor?.let {
            out.add(ExtremaUpdateRecord(SensorType.INTENSITY_FACTOR, ExtremaType.AVG, it, null))
            out.add(ExtremaUpdateRecord(SensorType.INTENSITY_FACTOR, ExtremaType.END, it, null))
        }
        m.tss?.let {
            out.add(ExtremaUpdateRecord(SensorType.TSS, ExtremaType.AVG, it, null))
            out.add(ExtremaUpdateRecord(SensorType.TSS, ExtremaType.MAX, it, null))
            out.add(ExtremaUpdateRecord(SensorType.TSS, ExtremaType.END, it, null))
        }
        m.workKj?.let {
            out.add(ExtremaUpdateRecord(SensorType.WORK_KJ, ExtremaType.AVG, it, null))
            out.add(ExtremaUpdateRecord(SensorType.WORK_KJ, ExtremaType.MAX, it, null))
            out.add(ExtremaUpdateRecord(SensorType.WORK_KJ, ExtremaType.END, it, null))
        }
        m.avgPowerToWeight?.let { out.add(ExtremaUpdateRecord(SensorType.POWER_TO_WEIGHT, ExtremaType.AVG, it, null)) }
        m.maxPowerToWeight?.let { out.add(ExtremaUpdateRecord(SensorType.POWER_TO_WEIGHT, ExtremaType.MAX, it, null)) }
    }

    internal fun parseUtcMillis(timeStr: String?): Long? {
        if (timeStr.isNullOrBlank()) return null
        return com.atrainingtracker.trainingtracker.migration.parsers.WorkoutTimestampParser
            .parseIsoToEpochMillis(timeStr)
            ?: runCatching { UTC_FMT.get()?.parse(timeStr.trim())?.time }.getOrNull()
    }

    private data class Cols(
        val time: Int, val lat: Int, val lon: Int, val speed: Int,
        val hr: Int, val power: Int, val calories: Int, val sensorCols: List<Pair<SensorType, Int>>
    ) {
        fun dbl(c: Cursor, i: Int): Double? = if (i != -1 && !c.isNull(i)) c.getDouble(i) else null
        fun lng(c: Cursor, i: Int): Long? = if (i != -1 && !c.isNull(i)) c.getLong(i) else null
        fun str(c: Cursor, i: Int): String? = if (i != -1 && !c.isNull(i)) c.getString(i) else null
        fun latLng(c: Cursor): LatLng? =
            dbl(c, lat)?.let { la ->
                dbl(c, lon)?.takeIf { lo -> isValidRetainedCoordinate(la, lo) }?.let { LatLng(la, it) }
            }

        companion object {
            fun from(c: Cursor): Cols {
                val dynamicCols = (0 until c.columnCount).mapNotNull { i ->
                    runCatching { SensorType.valueOf(c.getColumnName(i)) }.getOrNull()
                        ?.takeIf { it !in SKIP_DYNAMIC_SENSORS }?.let { it to i }
                }
                return Cols(
                    c.getColumnIndex(WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.TIME),
                    c.getColumnIndex(SensorType.LATITUDE.name), c.getColumnIndex(SensorType.LONGITUDE.name),
                    c.getColumnIndex(SensorType.SPEED_mps.name), c.getColumnIndex(SensorType.HR.name),
                    c.getColumnIndex(SensorType.POWER.name), c.getColumnIndex(SensorType.CALORIES.name),
                    dynamicCols
                )
            }
        }
    }
}
