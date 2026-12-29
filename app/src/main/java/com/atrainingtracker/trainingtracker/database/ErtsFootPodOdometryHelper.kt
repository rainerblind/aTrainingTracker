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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.trainingtracker.database

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.odometry.ErtsWheelSpeedSanitizer
import com.atrainingtracker.banalservice.odometry.ExtendedRtsOdometrySmoother
import com.atrainingtracker.banalservice.odometry.FootPodCalibrator
import com.atrainingtracker.banalservice.odometry.FootPodSpeedFreshnessTracker
import com.atrainingtracker.banalservice.odometry.SmoothedAltitudeSlopePoint
import com.atrainingtracker.banalservice.odometry.SmoothedOdometryPoint
import com.atrainingtracker.banalservice.odometry.WheelSpeedFreshnessTracker
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.repositories.FootPodCalibrationSessionCoordinator
import com.atrainingtracker.trainingtracker.repositories.WorkoutPauseStore
import java.util.Locale
import kotlin.math.abs

/**
 * Wheel, running foot-pod (`DeviceType.RUN_SPEED`), and raw GNSS (`GPS` / `Google Fused`) ERTS
 * column discovery, calibration timeline re-scaling, and bounded Pass-2 refinement helper
 * (`REQ-FIL-086.3`, `REQ-FIL-086.4`, `REQ-FIL-088.3`, `ATT-10478`, `ATT-10545`).
 */
@Suppress("TooManyFunctions")
internal object ErtsFootPodOdometryHelper {

    internal const val PASS2_MIN_FACTOR_DELTA = 0.005
    private const val NON_TRIVIAL_FACTOR_EPS = 1e-4
    private const val MAX_FOOTPOD_STEP_DELTA_MPS = 15.0
    private const val ONE_SECOND_MS = 1_000L
    private val EXCLUDED_WHEEL_TOKENS = listOf("RADAR", "YAW", "CADENCE", "ATT", "GPS", "Google")

    internal fun isWheelSpeedColumn(colName: String, knownWheelDeviceNames: Set<String> = emptySet()): Boolean {
        val prefix = "${SensorType.SPEED_mps.name} ("
        if (!colName.startsWith(prefix, ignoreCase = true) || !colName.endsWith(")")) return false
        val devName = colName.substring(prefix.length, colName.length - 1).trim()
        val matchedKnown = knownWheelDeviceNames.any { it.equals(devName, ignoreCase = true) }
        val matchedFallback = !EXCLUDED_WHEEL_TOKENS.any { colName.contains(it, ignoreCase = true) } &&
            (colName.contains("Rad", ignoreCase = true) || colName.contains("Wheel", ignoreCase = true))
        return matchedKnown || matchedFallback
    }

    internal fun resolveKnownWheelDeviceNames(context: Context): Set<String> = runCatching {
        DevicesDatabaseManager.getInstance(context).allDevicesForCache.asSequence()
            .filter { MySensorManager.isWheelDevice(it.type) && !it.name.isNullOrBlank() }
            .map { it.name.trim() }.toSet()
    }.getOrDefault(emptySet())
    internal class WheelColumnsCapture(
        private val colPairs: List<Pair<Int, Int>>,
        private val speedLists: List<MutableList<Double>>,
        private val distLists: List<MutableList<Double>?>
    ) {
        val isNotEmpty: Boolean get() = colPairs.isNotEmpty()
        fun captureRow(cursor: Cursor) {
            for (wIdx in colPairs.indices) {
                val (sIdx, dIdx) = colPairs[wIdx]
                speedLists[wIdx].add(readDoubleOrNaN(cursor, sIdx))
                if (dIdx >= 0) distLists[wIdx]?.add(readDoubleOrNaN(cursor, dIdx))
            }
        }
        fun aggregate(
            ts: LongArray, gnss: DoubleArray, pause: BooleanArray
        ): WheelSpeedFreshnessTracker.ErtsWheelSanitizationResult? {
            if (colPairs.isEmpty() || ts.isEmpty()) return null
            val series = colPairs.indices.map { i ->
                WheelSpeedFreshnessTracker.ErtsWheelSeries(speedLists[i].toDoubleArray(), distLists[i]?.toDoubleArray())
            }
            return WheelSpeedFreshnessTracker.aggregateErtsWheelSeries(ts, series, gnss, pause)
        }
    }
    internal fun discoverWheelColumns(
        context: Context,
        colNames: Set<String>,
        cursor: Cursor,
        preResolvedKnownWheelNames: Set<String>? = null
    ): WheelColumnsCapture {
        val known = preResolvedKnownWheelNames ?: resolveKnownWheelDeviceNames(context)
        val prefix = "${SensorType.SPEED_mps.name} ("
        val pairs = colNames.filter { isWheelSpeedColumn(it, known) }.map { spdCol ->
            val suf = spdCol.substring(prefix.length)
            val dCol = colNames.firstOrNull { it.equals("${SensorType.DISTANCE_m.name} ($suf", ignoreCase = true) }
            cursor.getColumnIndex(spdCol) to (if (dCol != null) cursor.getColumnIndex(dCol) else -1)
        }
        return WheelColumnsCapture(
            pairs, List(pairs.size) { mutableListOf() }, pairs.map { (_, d) -> if (d >= 0) mutableListOf() else null }
        )
    }
    internal data class FootPodDeviceCapture(
        val deviceId: Long, val deviceName: String, val speedIdx: Int, val distIdx: Int, val cadenceIdx: Int,
        val speeds: MutableList<Double> = mutableListOf(),
        val distances: MutableList<Double>? = null, val cadences: MutableList<Double>? = null
    ) {
        fun captureRow(cursor: Cursor) {
            speeds.add(readDoubleOrNaN(cursor, speedIdx))
            if (distIdx >= 0) distances?.add(readDoubleOrNaN(cursor, distIdx))
            if (cadenceIdx >= 0) cadences?.add(readDoubleOrNaN(cursor, cadenceIdx))
        }
        fun toDeviceSampleSeries(): FootPodPostWorkoutCalibrator.DeviceSampleSeries =
            FootPodPostWorkoutCalibrator.DeviceSampleSeries(
                List(speeds.size) { i -> distances?.getOrNull(i)?.takeIf { it.isFinite() } },
                List(speeds.size) { i -> speeds[i].takeIf { it.isFinite() } },
                List(speeds.size) { i -> cadences?.getOrNull(i)?.takeIf { it.isFinite() } }
            )
    }
    internal data class FootPodDeviceCalibrationPlan(
        val capture: FootPodDeviceCapture, val timeline: List<FootPodPostWorkoutCalibrator.FactorTimelineEntry>,
        val preWorkoutFallback: Double, val activeTargetFactor: Double, val hasConvergedCalibration: Boolean
    )
    internal data class FootPodPass1Result(
        val aggregation: FootPodSpeedFreshnessTracker.ErtsFootPodSanitizationResult?,
        val plans: List<FootPodDeviceCalibrationPlan>,
        val aggregatedDistancesM: DoubleArray? = null
    )

    private data class AggregatedFootPodOdometry(
        val sanitization: FootPodSpeedFreshnessTracker.ErtsFootPodSanitizationResult,
        val aggregatedDistancesM: DoubleArray?
    )

    internal fun resolveFootPodDevicesForWorkout(
        context: Context,
        workoutId: Long,
        sportType: BSportType
    ): List<Pair<Long, String>> {
        if (sportType != BSportType.RUN) return emptyList()
        val appContext = context.applicationContext ?: context
        val devicesDb = DevicesDatabaseManager.getInstance(appContext)
        return resolveFootPodDevices(appContext, devicesDb, workoutId)
    }

    internal fun discoverFootPodColumns(
        context: Context,
        workoutId: Long,
        sportType: BSportType,
        hasWheelColumns: Boolean,
        colNames: Set<String>,
        cursor: Cursor,
        preResolvedFootPodDevices: List<Pair<Long, String>>? = null
    ): List<FootPodDeviceCapture> {
        if (sportType != BSportType.RUN || hasWheelColumns) return emptyList()
        val devices = preResolvedFootPodDevices ?: resolveFootPodDevicesForWorkout(context, workoutId, sportType)
        return devices.mapNotNull { (deviceId, devName) ->
            matchFootPodCapture(deviceId, devName, colNames, cursor)
        }
    }

    private fun matchFootPodCapture(
        deviceId: Long, devName: String, colNames: Set<String>, cursor: Cursor
    ): FootPodDeviceCapture? {
        val spdCol = colNames.firstOrNull { it.equals("${SensorType.SPEED_mps.name} ($devName)", ignoreCase = true) }
        val sIdx = if (spdCol != null) cursor.getColumnIndex(spdCol) else -1
        if (sIdx < 0) return null
        val dCol = colNames.firstOrNull { it.equals("${SensorType.DISTANCE_m.name} ($devName)", ignoreCase = true) }
        val cCol = colNames.firstOrNull { it.equals("${SensorType.CADENCE.name} ($devName)", ignoreCase = true) }
        val dIdx = if (dCol != null) cursor.getColumnIndex(dCol) else -1
        val cIdx = if (cCol != null) cursor.getColumnIndex(cCol) else -1
        return FootPodDeviceCapture(
            deviceId, devName, sIdx, dIdx, cIdx,
            distances = if (dIdx >= 0) mutableListOf() else null, cadences = if (cIdx >= 0) mutableListOf() else null
        )
    }

    internal fun buildPass1FootPodAggregation(
        context: Context, workoutId: Long, captures: List<FootPodDeviceCapture>,
        timestampsMs: LongArray, gnssSpeeds: DoubleArray, pauseGapMask: BooleanArray
    ): FootPodPass1Result {
        if (captures.isEmpty() || timestampsMs.isEmpty()) return FootPodPass1Result(null, emptyList())
        val app = context.applicationContext ?: context
        val devicesDb = DevicesDatabaseManager.getInstance(app)
        val equipRepo = EquipmentRepository.getInstance(app)
        val verifiedShoe = if (workoutId > 0L) {
            WorkoutSummariesDatabaseManager.getInstance(app).getLong(workoutId, WorkoutSummaries.EQUIPMENT_ID)
                ?.takeIf { it > 0L && equipRepo.isRunShoeEquipment(it) }
        } else null
        val startMs = timestampsMs.first(); val endMs = timestampsMs.last()
        val plans = captures.map {
            buildCalibrationPlan(it, workoutId, verifiedShoe, startMs, endMs, devicesDb, equipRepo)
        }
        val calSeries = plans.filter { it.hasConvergedCalibration }.map {
            rescaleCapturedSeries(it.capture, timestampsMs, it.timeline, it.preWorkoutFallback, it.activeTargetFactor)
        }
        val agg = if (calSeries.isNotEmpty()) {
            aggregateFootPodSeriesWithDistance(timestampsMs, calSeries, gnssSpeeds, pauseGapMask)
        } else null
        return FootPodPass1Result(agg?.sanitization, plans, agg?.aggregatedDistancesM)
    }

    @Suppress("LongParameterList")
    private fun buildCalibrationPlan(
        cap: FootPodDeviceCapture, workoutId: Long, verifiedShoeId: Long?,
        startMs: Long, endMs: Long, devicesDb: DevicesDatabaseManager, equipmentRepo: EquipmentRepository
    ): FootPodDeviceCalibrationPlan {
        val liveShoeId = equipmentRepo.resolveUniqueActiveRunShoeForDevice(cap.deviceId)?.id
        val targetShoeId = verifiedShoeId ?: liveShoeId
        val allHistory = equipmentRepo.getFootPodCalibrationHistoryForDevice(cap.deviceId)
        val liveHistory = allHistory.filter { it.equipmentId == liveShoeId }
        val devFactor = sanitizeFactor(devicesDb.getCalibrationFactor(cap.deviceId))
        val preFallback = resolveLivePreWorkoutFallback(
            equipmentRepo, cap.deviceId, workoutId, liveShoeId, startMs, devFactor
        )
        val timeline = FootPodPostWorkoutCalibrator.buildFactorTimeline(liveHistory, startMs, endMs, preFallback)
        val shoeRow = targetShoeId?.let { equipmentRepo.getFootPodShoeCalibrationFactor(cap.deviceId, it) }
        val targetFactor = sanitizeFactor(shoeRow?.calibrationFactor ?: devFactor)
        val hasCalib = shoeRow != null || allHistory.isNotEmpty() || abs(targetFactor - 1.0) > NON_TRIVIAL_FACTOR_EPS
        return FootPodDeviceCalibrationPlan(cap, timeline, preFallback, targetFactor, hasCalib)
    }

    /** Evaluates bounded Pass-2 foot-pod refinement (`REQ-FIL-086.3`). Zero SQLite writes. */
    @Suppress("LongParameterList")
    internal fun maybeBuildPass2Rows(
        context: Context, workoutId: Long, plans: List<FootPodDeviceCalibrationPlan>,
        rawRows: List<ErtsPostWorkoutRecomputer.RawSampleRow>,
        pass1Odometry: List<SmoothedOdometryPoint>?,
        pass1Altitude: List<SmoothedAltitudeSlopePoint>?,
        pauseMask: BooleanArray
    ): List<ErtsPostWorkoutRecomputer.RawSampleRow>? {
        val invalidInput = plans.isEmpty() || pass1Odometry == null || rawRows.size < 2
        if (invalidInput || pass1Odometry.size != rawRows.size) return null
        val timestampsMs = LongArray(rawRows.size) { rawRows[it].timestampMs }
        val gnssSpeeds = DoubleArray(rawRows.size) { rawRows[it].speedMps ?: Double.NaN }
        val (triggered, seriesList) = collectPass2Series(
            context, workoutId, plans, rawRows, pass1Odometry, pass1Altitude, pauseMask, timestampsMs
        )
        return if (!triggered || seriesList.isEmpty()) null else {
            val agg = aggregateFootPodSeriesWithDistance(timestampsMs, seriesList, gnssSpeeds, pauseMask)
            rawRows.mapIndexed { i, row ->
                row.copy(
                    footPodSpeedMps = agg.sanitization.sanitizedSpeeds[i].takeIf { it.isFinite() },
                    footPodStoppedConfirmed = agg.sanitization.confirmedStoppedMask[i],
                    footPodDistanceM = agg.aggregatedDistancesM?.get(i)?.takeIf { it.isFinite() }
                )
            }
        }
    }

    @Suppress("LongParameterList")
    private fun collectPass2Series(
        context: Context, workoutId: Long, plans: List<FootPodDeviceCalibrationPlan>,
        rawRows: List<ErtsPostWorkoutRecomputer.RawSampleRow>, pass1Odometry: List<SmoothedOdometryPoint>,
        pass1Altitude: List<SmoothedAltitudeSlopePoint>?, pauseMask: BooleanArray, timestampsMs: LongArray
    ): Pair<Boolean, List<FootPodSpeedFreshnessTracker.ErtsFootPodSeries>> {
        var anyTriggered = false
        val out = mutableListOf<FootPodSpeedFreshnessTracker.ErtsFootPodSeries>()
        for (plan in plans) {
            val est = runCatching {
                FootPodPostWorkoutCalibrator.estimateRefinedFactorInMemory(
                    context, workoutId, plan.capture.deviceId, plan.capture.toDeviceSampleSeries(),
                    rawRows, pass1Odometry, pass1Altitude, pauseMask
                )
            }.getOrNull()
            val shifted = est != null && !est.isStale && (!plan.hasConvergedCalibration ||
                abs(est.refinedFactor - plan.activeTargetFactor) >= PASS2_MIN_FACTOR_DELTA)
            val chosen = when {
                shifted -> { anyTriggered = true; est.refinedFactor }
                plan.hasConvergedCalibration -> plan.activeTargetFactor
                else -> null
            }
            if (chosen != null) {
                out.add(
                    rescaleCapturedSeries(plan.capture, timestampsMs, plan.timeline, plan.preWorkoutFallback, chosen)
                )
            }
        }
        return anyTriggered to out
    }
    /** Re-scales recorded foot-pod speed & cumulative distance from live applied timeline to [targetFactor]. */
    internal fun rescaleCapturedSeries(
        capture: FootPodDeviceCapture, timestampsMs: LongArray,
        timeline: List<FootPodPostWorkoutCalibrator.FactorTimelineEntry>,
        fallbackFactor: Double, targetFactor: Double
    ): FootPodSpeedFreshnessTracker.ErtsFootPodSeries {
        val n = minOf(timestampsMs.size, capture.speeds.size)
        val safeTarget = sanitizeFactor(targetFactor)
        val outSpeeds = DoubleArray(n) { Double.NaN }
        val outDistances = capture.distances?.let { DoubleArray(n) { Double.NaN } }
        val outCadences = capture.cadences?.let { DoubleArray(n) { i -> it.getOrNull(i) ?: Double.NaN } }
        var prevRecordedDist = Double.NaN
        var rescaledCumDist = 0.0
        for (i in 0 until n) {
            val ratio = safeTarget / FootPodPostWorkoutCalibrator.resolveFactorAt(
                timeline, timestampsMs[i], fallbackFactor
            )
            val spd = capture.speeds[i]
            if (spd.isFinite() && spd >= 0.0) outSpeeds[i] = spd * ratio
            val d = capture.distances?.getOrNull(i) ?: Double.NaN
            if (outDistances != null && d.isFinite() && d >= 0.0) {
                val delta = if (prevRecordedDist.isFinite()) d - prevRecordedDist else -1.0
                rescaledCumDist = if (delta >= 0.0) rescaledCumDist + delta * ratio else d * ratio
                prevRecordedDist = d
                outDistances[i] = rescaledCumDist
            }
        }
        return FootPodSpeedFreshnessTracker.ErtsFootPodSeries(outSpeeds, outDistances, outCadences)
    }
    private fun resolveFootPodDevices(
        appContext: Context, devicesDb: DevicesDatabaseManager, workoutId: Long
    ): List<Pair<Long, String>> {
        val fromActive = if (workoutId > 0L) {
            runCatching { ActiveDevicesDbHelper.getInstance(appContext).getDatabaseIdsOfActiveDevices(workoutId) }
                .getOrDefault(emptyList()).distinct()
                .filter { it > 0L && devicesDb.getDeviceType(it) == DeviceType.RUN_SPEED }
                .mapNotNull { id -> devicesDb.getDeviceName(id)?.trim()?.takeIf { it.isNotEmpty() }?.let { id to it } }
        } else emptyList()
        if (fromActive.isNotEmpty()) return fromActive
        return runCatching {
            devicesDb.allDevicesForCache.filter { MySensorManager.isFootPodDevice(it.type) && !it.name.isNullOrBlank() }
                .map { it.id to it.name.trim() }
        }.getOrDefault(emptyList())
    }
    private fun resolveLivePreWorkoutFallback(
        equipmentRepo: EquipmentRepository, deviceId: Long, workoutId: Long,
        liveShoeId: Long?, workoutStartMs: Long, deviceFallback: Double
    ): Double {
        val sessionInit = if (workoutId > 0L) {
            FootPodCalibrationSessionCoordinator.getExistingInstanceOrNull()
                ?.getWorkoutInitialLiveFactor(workoutId, deviceId)
        } else null
        val shoeInit = if (sessionInit == null && liveShoeId != null) {
            equipmentRepo.getFootPodShoeCalibrationFactor(deviceId, liveShoeId)
                ?.takeIf { it.updatedAtMs <= workoutStartMs }?.calibrationFactor
        } else null
        return sanitizeFactor(sessionInit ?: shoeInit ?: deviceFallback)
    }

    /** Enriches parsed [rows] with timing, wall-clock anchor, baro sidecar, and wheel/foot-pod series. */
    @Suppress("LongParameterList")
    internal fun applyTimingAndExternalSensors(
        rows: MutableList<ErtsPostWorkoutRecomputer.RawSampleRow>,
        timing: ErtsPostWorkoutRecomputer.ReconstructedTiming,
        parsedWallTsList: List<Long?>,
        wheelAgg: WheelSpeedFreshnessTracker.ErtsWheelSanitizationResult?,
        podPass1: FootPodPass1Result,
        sidecarBaro: DoubleArray?
    ) {
        for (i in rows.indices) {
            rows[i] = rows[i].copy(
                timestampMs = timing.timestampsMs[i],
                parsedWallTsMs = parsedWallTsList.getOrNull(i),
                rawBaroAltitude = sidecarBaro?.get(i)?.takeIf { it.isFinite() } ?: rows[i].rawBaroAltitude,
                isPauseGap = timing.pauseGapMask[i],
                wheelSpeedMps = wheelAgg?.sanitizedSpeeds?.get(i)?.takeIf { it.isFinite() },
                wheelStoppedConfirmed = wheelAgg?.confirmedStoppedMask?.get(i) == true,
                wheelDistanceM = wheelAgg?.aggregatedDistancesM?.get(i)?.takeIf { it.isFinite() },
                footPodSpeedMps = podPass1.aggregation?.sanitizedSpeeds?.get(i)?.takeIf { it.isFinite() },
                footPodStoppedConfirmed = podPass1.aggregation?.confirmedStoppedMask?.get(i) == true,
                footPodDistanceM = podPass1.aggregatedDistancesM?.get(i)?.takeIf { it.isFinite() }
            )
        }
    }

    /**
     * Synchronizes persisted `workout_pauses` rows on the caller's open [summariesDb] transaction
     * against a monotonic parsed-`TIME` wall-clock timeline, skipping unanchored workouts and
     * gating coordinates on [hasOutputGnssFix] (`REQ-FIL-095.1`, `REQ-FIL-019.3`, `ATT-10624`).
     */
    @Suppress("LongParameterList")
    internal fun syncPausesIfAnchored(
        summariesDbManager: WorkoutSummariesDatabaseManager,
        summariesDb: SQLiteDatabase,
        workoutId: Long,
        rawRows: List<ErtsPostWorkoutRecomputer.RawSampleRow>,
        smoothedOdometry: List<SmoothedOdometryPoint>?,
        cumulativeDistances: List<Double>?,
        hasOutputGnssFix: (ErtsPostWorkoutRecomputer.RawSampleRow) -> Boolean
    ) {
        val n = rawRows.size
        val valid = smoothedOdometry != null && cumulativeDistances != null &&
            n > 0 && smoothedOdometry.size == n && cumulativeDistances.size == n
        if (!valid) return
        val firstAnchorIdx = rawRows.indexOfFirst { it.parsedWallTsMs != null }
        if (firstAnchorIdx < 0) return
        val wallTsMs = buildMonotonicWallClockTimeline(rawRows, firstAnchorIdx)
        val distArr = DoubleArray(n) { cumulativeDistances!![it] }
        val latArr = DoubleArray(n) { i ->
            if (hasOutputGnssFix(rawRows[i])) smoothedOdometry!![i].latitude else Double.NaN
        }
        val lonArr = DoubleArray(n) { i ->
            if (hasOutputGnssFix(rawRows[i])) smoothedOdometry!![i].longitude else Double.NaN
        }
        WorkoutPauseStore { summariesDbManager }
            .syncPausesWithSmoothedTimeline(summariesDb, workoutId, wallTsMs, distArr, latArr, lonArr)
    }

    private fun buildMonotonicWallClockTimeline(
        rawRows: List<ErtsPostWorkoutRecomputer.RawSampleRow>,
        firstAnchorIdx: Int
    ): LongArray {
        val n = rawRows.size
        val wallTs = LongArray(n)
        val anchorMs = rawRows[firstAnchorIdx].parsedWallTsMs!!
        for (k in 0 until firstAnchorIdx) {
            wallTs[k] = anchorMs - (firstAnchorIdx - k).toLong() * ONE_SECOND_MS
        }
        wallTs[firstAnchorIdx] = anchorMs
        for (k in (firstAnchorIdx + 1) until n) {
            val raw = rawRows[k].parsedWallTsMs
            wallTs[k] = if (raw != null) {
                maxOf(wallTs[k - 1], raw)
            } else {
                wallTs[k - 1] + maxOf(0L, rawRows[k].timestampMs - rawRows[k - 1].timestampMs)
            }
        }
        return wallTs
    }

    @Suppress("CyclomaticComplexMethod", "NestedBlockDepth", "LongMethod")
    private fun aggregateFootPodSeriesWithDistance(
        ts: LongArray, seriesList: List<FootPodSpeedFreshnessTracker.ErtsFootPodSeries>,
        gnss: DoubleArray, pause: BooleanArray
    ): AggregatedFootPodOdometry {
        val n = ts.size; val outSpd = DoubleArray(n) { Double.NaN }; val outStop = BooleanArray(n)
        val perPod = seriesList.map { s ->
            FootPodSpeedFreshnessTracker.sanitizeErtsFootPodSeries(
                ts, s.speedsMps, s.distancesM, s.cadencesSpm, gnss, pause
            )
        }
        val zeroThr = FootPodSpeedFreshnessTracker.SPEED_ZERO_THRESHOLD_MPS
        for (i in 0 until n) {
            var sum = 0.0; var cnt = 0; var anyStop = false
            for (r in perPod) {
                val v = r.sanitizedSpeeds[i]
                if (v.isFinite() && v > zeroThr) { sum += v; cnt++ } else if (r.confirmedStoppedMask[i]) anyStop = true
            }
            if (cnt > 0) outSpd[i] = sum / cnt else if (anyStop) { outSpd[i] = 0.0; outStop[i] = true }
        }
        val aggDist = ErtsWheelSpeedSanitizer.aggregateDistanceSeries(
            ts, seriesList.map { it.distancesM }, null, pause, MAX_FOOTPOD_STEP_DELTA_MPS
        )
        return AggregatedFootPodOdometry(
            FootPodSpeedFreshnessTracker.ErtsFootPodSanitizationResult(outSpd, outStop),
            aggDist
        )
    }
    internal fun hasAttFusedColumns(colNames: Set<String>): Boolean = colNames.any { col ->
        val lower = col.lowercase(Locale.US)
        val isTarget = lower.startsWith("latitude") || lower.startsWith("longitude") ||
            lower.startsWith("speed_mps") || lower.startsWith("distance_m")
        isTarget && (lower.endsWith("_att_fused") || lower.contains("(att_fused)") || lower.contains("(att fused)"))
    }

    internal data class RawGnssSourceCols(
        val latIdx: Int, val lonIdx: Int, val speedIdx: Int,
        val bearingIdx: Int, val accIdx: Int, val distIdx: Int
    ) {
        val hasPositionPair: Boolean get() = latIdx >= 0 && lonIdx >= 0
    }

    private class RawGnssSourceBuffer(val cols: RawGnssSourceCols) {
        val lat = mutableListOf<Double>(); val lon = mutableListOf<Double>()
        val spd = mutableListOf<Double>(); val bear = mutableListOf<Double>()
        val acc = mutableListOf<Double>(); val dist = mutableListOf<Double>()
        var validPos = 0; var validSpd = 0; var validBear = 0; var validAcc = 0; var validDist = 0
        fun capture(cursor: Cursor) {
            if (cols.hasPositionPair) {
                val la = readDoubleOrNaN(cursor, cols.latIdx); val lo = readDoubleOrNaN(cursor, cols.lonIdx)
                lat.add(la); lon.add(lo); if (ExtendedRtsOdometrySmoother.hasValidGnssFix(la, lo)) validPos++
            }
            if (cols.speedIdx >= 0 && captureScalar(cursor, cols.speedIdx, spd) { it >= 0.0 }) validSpd++
            if (cols.bearingIdx >= 0 && captureScalar(cursor, cols.bearingIdx, bear) { true }) validBear++
            if (cols.accIdx >= 0 && captureScalar(cursor, cols.accIdx, acc) { it > 0.0 }) validAcc++
            if (cols.distIdx >= 0 && captureScalar(cursor, cols.distIdx, dist) { it >= 0.0 }) validDist++
        }
        private inline fun captureScalar(
            c: Cursor, idx: Int, out: MutableList<Double>, ok: (Double) -> Boolean
        ): Boolean { val v = readDoubleOrNaN(c, idx); out.add(v); return v.isFinite() && ok(v) }
    }

    internal class RawGnssColumnsCapture(
        val gpsCols: RawGnssSourceCols, val fusedCols: RawGnssSourceCols
    ) {
        private val gps = RawGnssSourceBuffer(gpsCols); private val fused = RawGnssSourceBuffer(fusedCols)
        fun captureRow(cursor: Cursor) { gps.capture(cursor); fused.capture(cursor) }

        /** Applies raw GNSS (`GPS -> Google Fused -> null` per row once active, `REQ-FIL-088.3` / `G1`). */
        @Suppress("CyclomaticComplexMethod")
        fun applyToRows(
            rows: MutableList<ErtsPostWorkoutRecomputer.RawSampleRow>,
            useRawPosition: Boolean, useRawSpeed: Boolean
        ) {
            val activePos = useRawPosition && (gps.validPos > 0 || fused.validPos > 0)
            val activeSpd = useRawSpeed && (gps.validSpd > 0 || fused.validSpd > 0)
            val activeBear = useRawPosition && (gps.validBear > 0 || fused.validBear > 0)
            val activeAcc = useRawPosition && (gps.validAcc > 0 || fused.validAcc > 0)
            val activeDist = useRawPosition && (gps.validDist > 0 || fused.validDist > 0)
            val anyActive = activePos || activeSpd || activeBear
            if (!anyActive && !activeAcc && !activeDist) return
            for (i in rows.indices) {
                val r = rows[i]; var lat = r.latitude; var lon = r.longitude
                if (activePos) {
                    val gOk = gpsCols.hasPositionPair &&
                        ExtendedRtsOdometrySmoother.hasValidGnssFix(gps.lat.getOrNull(i), gps.lon.getOrNull(i))
                    val fOk = !gOk && fusedCols.hasPositionPair &&
                        ExtendedRtsOdometrySmoother.hasValidGnssFix(fused.lat.getOrNull(i), fused.lon.getOrNull(i))
                    lat = when { gOk -> gps.lat[i]; fOk -> fused.lat[i]; else -> null }
                    lon = when { gOk -> gps.lon[i]; fOk -> fused.lon[i]; else -> null }
                }
                rows[i] = r.copy(
                    latitude = lat, longitude = lon,
                    speedMps = if (activeSpd) pick(gps.spd, fused.spd, i) { it >= 0.0 } else r.speedMps,
                    bearingDeg = if (activeBear) pick(gps.bear, fused.bear, i) { true } else r.bearingDeg,
                    accuracyM = if (activeAcc) pick(gps.acc, fused.acc, i) { it > 0.0 } else r.accuracyM,
                    rawDistanceM = if (activeDist) pick(gps.dist, fused.dist, i) { it >= 0.0 } else r.rawDistanceM
                )
            }
        }
        private inline fun pick(a: List<Double>, b: List<Double>, i: Int, ok: (Double) -> Boolean): Double? =
            a.getOrNull(i)?.takeIf { it.isFinite() && ok(it) } ?: b.getOrNull(i)?.takeIf { it.isFinite() && ok(it) }
    }

    internal fun discoverRawGnssColumns(colNames: Set<String>, cursor: Cursor): RawGnssColumnsCapture =
        RawGnssColumnsCapture(
            resolveRawGnssSourceCols(colNames, cursor, isGps = true),
            resolveRawGnssSourceCols(colNames, cursor, isGps = false)
        )

    private fun resolveRawGnssSourceCols(colNames: Set<String>, cursor: Cursor, isGps: Boolean): RawGnssSourceCols {
        val pair = resolvePairedLatLon(colNames, isGps)
        val suf = pair?.first?.removePrefix(SensorType.LATITUDE.name)
        val idxOf: (SensorType) -> Int = { t ->
            resolveScalarGnssCol(colNames, t, suf, isGps)?.let(cursor::getColumnIndex) ?: -1
        }
        return RawGnssSourceCols(
            pair?.first?.let(cursor::getColumnIndex) ?: -1, pair?.second?.let(cursor::getColumnIndex) ?: -1,
            idxOf(SensorType.SPEED_mps), idxOf(SensorType.BEARING),
            idxOf(SensorType.ACCURACY), idxOf(SensorType.DISTANCE_m)
        )
    }

    private fun resolvePairedLatLon(colNames: Set<String>, isGps: Boolean): Pair<String, String>? {
        val exact = if (isGps) listOf(" (GPS)", "_gps") else listOf(" (Google Fused)", "_google_fused")
        for (suf in exact) {
            val la = "${SensorType.LATITUDE.name}$suf"; val lo = "${SensorType.LONGITUDE.name}$suf"
            if (la in colNames && lo in colNames) return la to lo
        }
        val prefix = "${SensorType.LATITUDE.name} ("
        return colNames.asSequence()
            .filter { it.startsWith(prefix) && it.endsWith(")") }
            .mapNotNull { la ->
                val alias = la.substring(prefix.length, la.length - 1).trim()
                val lo = "${SensorType.LONGITUDE.name} ($alias)"
                if (lo in colNames && matchesRawGnssAlias(alias, isGps)) la to lo else null
            }.sortedBy { it.first.lowercase(Locale.US) }.firstOrNull()
    }

    private fun resolveScalarGnssCol(
        colNames: Set<String>, type: SensorType, preferredSuffix: String?, isGps: Boolean
    ): String? {
        val direct = preferredSuffix?.let { "${type.name}$it" }?.takeIf { it in colNames }
        val exact = if (isGps) listOf(" (GPS)", "_gps") else listOf(" (Google Fused)", "_google_fused")
        val byExact = direct ?: exact.firstNotNullOfOrNull { suf -> "${type.name}$suf".takeIf { it in colNames } }
        val prefix = "${type.name} ("
        return byExact ?: colNames.asSequence()
            .filter { it.startsWith(prefix) && it.endsWith(")") }
            .filter { matchesRawGnssAlias(it.substring(prefix.length, it.length - 1).trim(), isGps) }
            .sortedBy { it.lowercase(Locale.US) }.firstOrNull()
    }

    private fun matchesRawGnssAlias(alias: String, isGps: Boolean): Boolean {
        val lower = alias.lowercase(Locale.US)
        return if (isGps) (lower.contains("gps") || lower.contains("satellit")) &&
            !lower.contains("fused") && !lower.contains("att")
        else lower.contains("google") && lower.contains("fused") && !lower.contains("att")
    }

    private fun readDoubleOrNaN(cursor: Cursor, idx: Int): Double =
        if (idx >= 0 && !cursor.isNull(idx)) cursor.getDouble(idx) else Double.NaN
    private fun sanitizeFactor(raw: Double): Double =
        if (raw.isFinite() && raw > 0.0) {
            raw.coerceIn(FootPodCalibrator.MIN_CALIBRATION_FACTOR, FootPodCalibrator.MAX_CALIBRATION_FACTOR)
        } else 1.0
}
