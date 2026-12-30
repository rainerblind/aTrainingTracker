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

import android.util.Log
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.BarometricAltitudeFilter
import com.atrainingtracker.banalservice.odometry.ExtendedRtsAltitudeSlopeSmoother
import com.atrainingtracker.banalservice.odometry.ExtendedRtsOdometrySmoother
import com.atrainingtracker.banalservice.odometry.PhoneCarriageMode
import com.atrainingtracker.banalservice.odometry.SmoothedOdometryPoint
import com.atrainingtracker.trainingtracker.database.ErtsPostWorkoutRecomputer.RawSampleRow
import com.atrainingtracker.trainingtracker.database.ErtsPostWorkoutRecomputer.ReconstructedTiming
import com.atrainingtracker.trainingtracker.routes.GeoUtils
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Sample timestamp reconstruction, carriage-mode inference, barometric reset compensation, and pause
 * displacement calculation extracted from [ErtsPostWorkoutRecomputer].
 */
internal object ErtsSampleTimingReconstructor {
    private const val TAG = "ErtsPostWorkoutRecomp"
    private const val ONE_HZ_MS = 1_000L
    private const val MS_PER_SEC = 1000.0
    private const val PAUSE_GAP_THRESHOLD_MS = 5_000L
    private const val PAUSE_TIME_TOTAL_GAP_SEC = 5L
    private const val PAUSE_TIME_DIFF_THRESHOLD_SEC = 2L
    private const val BARO_STEP_MIN_SAMPLES = 4
    private const val BARO_STEP_MIN_REF_SPEED_MPS = 2.0
    private const val BARO_STEP_MAX_DT_SEC = 15.0
    private const val BARO_STEP_MARGIN_M = 3.0
    private const val BARO_STEP_PRE_WINDOW = 5
    private const val BARO_STEP_POST_WINDOW = 4
    private const val BARO_STEP_MIN_SUSTAINED = 3
    private const val HALF_FACTOR = 0.5
    private const val STATIONARY_SPEED_MPS = 0.05
    private const val LEGACY_WINDOW_RADIUS = 3
    private const val LEGACY_WINDOW_MAX_DT_MS = 4_000L
    private const val BARO_DIFF_MIN_DT_SEC = 0.5
    private const val BARO_DIFF_MAX_DT_SEC = 3.0
    private const val WALK_MIN_SPEED_MPS = 0.35
    private const val WALK_MAX_SPEED_MPS = 2.05
    private const val WALK_MIN_YAW_RMS = 0.08
    private const val WALK_MAX_YAW_RMS = 0.45
    private const val POCKET_BARO_JITTER_RMS = 0.65
    private const val CYCLING_MIN_WHEEL_MPS = 0.5
    private const val CYCLING_MIN_SPEED_MPS = 2.2
    private const val POCKET_YAW_RMS = 0.35
    private const val JERSEY_MAX_YAW_RMS = 0.28
    private const val JERSEY_MIN_BARO_JITTER = 0.22
    private const val JERSEY_MAX_BARO_JITTER = 0.50
    private const val HANDLEBAR_MAX_YAW_RMS = 0.06
    private const val HANDLEBAR_MAX_BARO_JITTER = 0.16

    fun isPauseBoundary(rows: List<RawSampleRow>, idx: Int): Boolean =
        idx > 0 && (
            rows[idx].isPauseGap ||
                ExtendedRtsOdometrySmoother.isTimestampPauseGap(rows[idx - 1].timestampMs, rows[idx].timestampMs)
            )

    fun reconstructTimestamps(
        samples: List<Pair<Long?, Long?>>,
        fallbackStartMs: Long = System.currentTimeMillis(),
    ): LongArray = reconstructTimingWithPauses(
        parsedWallTsMs = samples.map { it.first },
        timeTotalSecs = samples.map { it.second },
        timeActiveSecs = emptyList(),
        fallbackStartMs = fallbackStartMs,
    ).timestampsMs

    @Suppress("CyclomaticComplexMethod", "LongMethod")
    fun reconstructTimingWithPauses(
        parsedWallTsMs: List<Long?>,
        timeTotalSecs: List<Long?>,
        timeActiveSecs: List<Long?>,
        fallbackStartMs: Long = System.currentTimeMillis(),
    ): ReconstructedTiming {
        val n = parsedWallTsMs.size
        val result = LongArray(n)
        val pauseGapMask = BooleanArray(n)
        var prevTs = 0L
        var prevTimeTotalSec: Long? = null
        var prevTimeTotalIdx = -1
        var prevPairTotalSec: Long? = null
        var prevPairActiveSec: Long? = null
        var prevPairIdx = -1

        for (i in 0 until n) {
            val parsedTs = parsedWallTsMs[i]
            val timeTotalSec = timeTotalSecs.getOrNull(i)
            val timeActiveSec = timeActiveSecs.getOrNull(i)
            val ts: Long
            if (i == 0) {
                ts = parsedTs ?: fallbackStartMs
                pauseGapMask[0] = false
            } else {
                val oneHzTs = prevTs + ONE_HZ_MS
                val wallPauseTs = resolveWallPauseTs(parsedTs, oneHzTs)
                val timeTotalPauseTs = resolveTimeTotalPauseTs(
                    timeTotalSec,
                    prevTimeTotalSec,
                    i - prevTimeTotalIdx,
                    oneHzTs,
                )
                val timeActivePauseTs = resolveTimeActivePauseTs(
                    timeTotalSec,
                    timeActiveSec,
                    prevPairTotalSec,
                    prevPairActiveSec,
                    i - prevPairIdx,
                    oneHzTs,
                )
                val resolvedPauseTs = listOfNotNull(wallPauseTs, timeTotalPauseTs, timeActivePauseTs).maxOrNull()
                ts = resolvedPauseTs ?: oneHzTs
                pauseGapMask[i] = resolvedPauseTs != null ||
                    ExtendedRtsOdometrySmoother.isTimestampPauseGap(prevTs, ts)
            }

            result[i] = ts
            prevTs = ts
            if (timeTotalSec != null) {
                prevTimeTotalSec = timeTotalSec
                prevTimeTotalIdx = i
            } else if (i > 0 && ts > result[i - 1] + ONE_HZ_MS) {
                prevTimeTotalSec = null
                prevTimeTotalIdx = -1
            }
            if (timeTotalSec != null && timeActiveSec != null) {
                prevPairTotalSec = timeTotalSec
                prevPairActiveSec = timeActiveSec
                prevPairIdx = i
            } else if (pauseGapMask[i]) {
                prevPairTotalSec = null
                prevPairActiveSec = null
                prevPairIdx = -1
            }
        }
        return ReconstructedTiming(result, pauseGapMask)
    }

    private fun resolveWallPauseTs(parsedTs: Long?, oneHzTs: Long): Long? {
        val hasSafeHeadroom = oneHzTs <= Long.MAX_VALUE - PAUSE_GAP_THRESHOLD_MS
        val exceedsThreshold = parsedTs != null && hasSafeHeadroom && parsedTs > oneHzTs + PAUSE_GAP_THRESHOLD_MS
        return if (exceedsThreshold) parsedTs else null
    }

    private fun resolveTimeTotalPauseTs(
        timeTotalSec: Long?,
        prevTimeTotalSec: Long?,
        idxDelta: Int,
        oneHzTs: Long,
    ): Long? {
        if (timeTotalSec == null || prevTimeTotalSec == null) return null
        val extraGapSec = (timeTotalSec - prevTimeTotalSec) - idxDelta.toLong()
        return if (extraGapSec >= PAUSE_TIME_TOTAL_GAP_SEC) oneHzTs + extraGapSec * ONE_HZ_MS else null
    }

    @Suppress("LongParameterList")
    private fun resolveTimeActivePauseTs(
        timeTotalSec: Long?,
        timeActiveSec: Long?,
        prevPairTotalSec: Long?,
        prevPairActiveSec: Long?,
        idxDelta: Int,
        oneHzTs: Long,
    ): Long? {
        val deltaTotal = if (timeTotalSec != null && prevPairTotalSec != null) {
            timeTotalSec - prevPairTotalSec
        } else {
            null
        }
        val deltaActive = if (timeActiveSec != null && prevPairActiveSec != null) {
            timeActiveSec - prevPairActiveSec
        } else {
            null
        }
        if (deltaTotal == null || deltaActive == null) return null
        val pauseDiffSec = deltaTotal - deltaActive
        val extraPairGapSec = deltaTotal - idxDelta.toLong()
        val hasPositiveSpan = deltaTotal > 0L && deltaActive >= 0L
        val hasPauseGap = pauseDiffSec > PAUSE_TIME_DIFF_THRESHOLD_SEC &&
            extraPairGapSec >= PAUSE_TIME_DIFF_THRESHOLD_SEC
        return if (hasPositiveSpan && hasPauseGap) oneHzTs + extraPairGapSec * ONE_HZ_MS else null
    }

    fun resolveCarriageModesAndFilterBaro(
        rows: List<RawSampleRow>,
        sportType: BSportType = BSportType.UNKNOWN,
        usedSidecarRawBaro: Boolean = false,
    ): List<RawSampleRow> {
        if (rows.isEmpty()) return rows
        val inputRows = if (usedSidecarRawBaro) rows.map { it.copy(rawAltitude = null) } else rows
        val (compensatedBaro, resetStepIndices) = detectAndCompensateBaroResetSteps(inputRows)
        val hasPersistedModes = inputRows.any {
            it.recordedCarriageMode != null && it.recordedCarriageMode != PhoneCarriageMode.UNKNOWN
        }
        val baroFilter = BarometricAltitudeFilter()
        val resolved = ArrayList<RawSampleRow>(inputRows.size)
        for (i in inputRows.indices) {
            val row = inputRows[i]
            if (isPauseBoundary(inputRows, i)) {
                baroFilter.reset()
            }
            val mode = row.recordedCarriageMode?.takeIf { it != PhoneCarriageMode.UNKNOWN }
                ?: inferLegacyCarriageModeAt(inputRows, i, sportType, hasPersistedModes)
            val epochSpeedMps = resolveEpochSpeedMps(row)
            val baroInput = compensatedBaro[i]
            val filteredAlt = if (baroInput != null) {
                baroFilter.setFilterParameters(mode.profile.baroMaxSlewRateMps, mode.profile.baroMedianWindowSize)
                baroFilter.filterSlewOnly(baroInput, row.timestampMs, epochSpeedMps).takeIf { it.isFinite() }
            } else {
                row.rawAltitude
            }
            resolved.add(
                row.copy(
                    rawAltitude = filteredAlt,
                    effectiveCarriageMode = mode,
                    baroResetStep = resetStepIndices.contains(i),
                ),
            )
        }
        return resolved
    }

    private fun resolveEpochSpeedMps(row: RawSampleRow): Double =
        row.wheelSpeedMps?.takeIf { it.isFinite() && it >= 0.0 }
            ?: row.speedMps?.takeIf { it.isFinite() && it >= 0.0 }
            ?: 0.0

    fun detectAndCompensateBaroResetSteps(rows: List<RawSampleRow>): Pair<List<Double?>, Set<Int>> {
        val compensated = rows.map { it.rawBaroAltitude }.toMutableList()
        val resetIndices = mutableSetOf<Int>()
        val n = rows.size
        var segStart = 0

        while (segStart < n) {
            var segEnd = segStart + 1
            while (segEnd < n && !isPauseBoundary(rows, segEnd)) {
                segEnd++
            }
            val validIndices = (segStart until segEnd).filter { rows[it].rawBaroAltitude?.isFinite() == true }
            if (validIndices.size >= BARO_STEP_MIN_SAMPLES) {
                compensateSegmentBaroSteps(rows, validIndices, compensated, resetIndices)
            }
            segStart = segEnd
        }
        return compensated to resetIndices
    }

    private fun compensateSegmentBaroSteps(
        rows: List<RawSampleRow>,
        validIndices: List<Int>,
        compensated: MutableList<Double?>,
        resetIndices: MutableSet<Int>,
    ) {
        var cumulativeShift = 0.0
        for (pos in 1 until validIndices.size) {
            val prevIdx = validIndices[pos - 1]
            val currIdx = validIndices[pos]
            val prevRaw = rows[prevIdx].rawBaroAltitude
            val currRaw = rows[currIdx].rawBaroAltitude
            if (prevRaw == null || currRaw == null) continue

            val dtSec = max(1.0, (rows[currIdx].timestampMs - rows[prevIdx].timestampMs) / MS_PER_SEC)
            val refSpeed = max(
                max(resolveEpochSpeedMps(rows[prevIdx]), resolveEpochSpeedMps(rows[currIdx])),
                BARO_STEP_MIN_REF_SPEED_MPS,
            )
            val stepThresholdM = max(
                ExtendedRtsAltitudeSlopeSmoother.BARO_RESET_STEP_MIN_M,
                ExtendedRtsAltitudeSlopeSmoother.MAX_PHYSICAL_SLOPE * refSpeed *
                    min(dtSec, BARO_STEP_MAX_DT_SEC) + BARO_STEP_MARGIN_M,
            )

            val jump = currRaw - prevRaw
            if (abs(jump) >= stepThresholdM) {
                val stepOffset = detectSustainedStepOffset(rows, validIndices, pos, prevRaw, jump, stepThresholdM)
                if (stepOffset != null) {
                    cumulativeShift += stepOffset
                    resetIndices.add(currIdx)
                    Log.i(
                        TAG,
                        "Compensated sustained barometric reset step of ${"%.2f".format(Locale.US, stepOffset)} m " +
                            "at row=${rows[currIdx].rowId} (dt=${"%.1f".format(Locale.US, dtSec)} s)",
                    )
                }
            }
            compensated[currIdx] = currRaw - cumulativeShift
        }
    }

    @Suppress("LongParameterList")
    private fun detectSustainedStepOffset(
        rows: List<RawSampleRow>,
        validIndices: List<Int>,
        pos: Int,
        prevRaw: Double,
        jump: Double,
        stepThresholdM: Double,
    ): Double? {
        val preStart = max(0, pos - BARO_STEP_PRE_WINDOW)
        val preVals = (preStart until pos).mapNotNull { rows[validIndices[it]].rawBaroAltitude }.sorted()
        val postEnd = min(validIndices.size, pos + BARO_STEP_POST_WINDOW)
        val postVals = (pos until postEnd).mapNotNull { rows[validIndices[it]].rawBaroAltitude }
        if (preVals.isEmpty() || postVals.size < BARO_STEP_MIN_SUSTAINED) return null

        val preMedian = medianOfSorted(preVals)
        val preStableCount = preVals.count { abs(it - preMedian) <= HALF_FACTOR * stepThresholdM }
        val preBaselineStable = preStableCount >= min(BARO_STEP_MIN_SUSTAINED, preVals.size) &&
            abs(prevRaw - preMedian) <= HALF_FACTOR * stepThresholdM
        val postMedian = medianOfSorted(postVals.sorted())
        val stepOffset = postMedian - preMedian
        val sustainedCount = postVals.count { v ->
            (v - preMedian) * stepOffset > 0.0 && abs(v - preMedian) >= HALF_FACTOR * abs(stepOffset)
        }
        val isSustainedStep = preBaselineStable &&
            abs(stepOffset) >= stepThresholdM &&
            stepOffset * jump > 0.0 &&
            sustainedCount >= BARO_STEP_MIN_SUSTAINED
        return stepOffset.takeIf { isSustainedStep }
    }

    private fun medianOfSorted(sorted: List<Double>): Double =
        (sorted[(sorted.size - 1) / 2] + sorted[sorted.size / 2]) / 2.0

    private fun isBorrowableCarriageMode(mode: PhoneCarriageMode, sportType: BSportType): Boolean = when (sportType) {
        BSportType.RUN -> mode.isRunningMode() || mode == PhoneCarriageMode.WALKING_TRANSITION
        BSportType.BIKE -> mode.isCyclingMode()
        BSportType.UNKNOWN, BSportType.CONFLICT -> mode.isRunningMode() || mode.isCyclingMode()
    }

    private fun findNearestPersistedCarriageMode(
        rows: List<RawSampleRow>,
        idx: Int,
        sportType: BSportType,
    ): PhoneCarriageMode? {
        val rowTs = rows[idx].timestampMs
        val back = scanCarriageModeDirection(rows, idx - 1 downTo 0, rowTs, sportType, pauseAtNext = true)
        val fwd = scanCarriageModeDirection(rows, idx + 1 until rows.size, rowTs, sportType, pauseAtNext = false)
        return chooseCloserCarriageMode(back, fwd, sportType)
    }

    private fun scanCarriageModeDirection(
        rows: List<RawSampleRow>,
        indices: IntProgression,
        rowTs: Long,
        sportType: BSportType,
        pauseAtNext: Boolean,
    ): Pair<PhoneCarriageMode, Long>? {
        var found: Pair<PhoneCarriageMode, Long>? = null
        var stopped = false
        for (j in indices) {
            val pauseIdx = if (pauseAtNext) j + 1 else j
            val dt = abs(rows[j].timestampMs - rowTs)
            if (isPauseBoundary(rows, pauseIdx) || dt > ErtsPostWorkoutRecomputer.MAX_CARRIAGE_BORROW_WINDOW_MS) {
                stopped = true
            } else {
                val candidate = rows[j].recordedCarriageMode
                    ?.takeIf { it != PhoneCarriageMode.UNKNOWN && isBorrowableCarriageMode(it, sportType) }
                if (candidate != null) {
                    found = candidate to dt
                    stopped = true
                }
            }
            if (stopped) break
        }
        return found
    }

    private fun chooseCloserCarriageMode(
        back: Pair<PhoneCarriageMode, Long>?,
        fwd: Pair<PhoneCarriageMode, Long>?,
        sportType: BSportType,
    ): PhoneCarriageMode? = when {
        back == null -> fwd?.first
        fwd == null -> back.first
        fwd.second < back.second -> fwd.first
        back.second < fwd.second -> back.first
        sportType == BSportType.RUN && !back.first.isRunningMode() && fwd.first.isRunningMode() -> fwd.first
        else -> back.first
    }

    @Suppress("ReturnCount", "CyclomaticComplexMethod")
    fun inferLegacyCarriageModeAt(
        rows: List<RawSampleRow>,
        idx: Int,
        sportType: BSportType = BSportType.UNKNOWN,
        hasPersistedModes: Boolean = true,
    ): PhoneCarriageMode {
        if (idx !in rows.indices) return PhoneCarriageMode.UNKNOWN
        val row = rows[idx]
        val speed = row.speedMps?.takeIf { it.isFinite() }
        val wheel = row.wheelSpeedMps?.takeIf { it.isFinite() }

        if (isStationarySpeed(speed, wheel)) {
            return PhoneCarriageMode.STATIONARY
        }

        val (yawRms, baroJitterRms) = computeWindowKinematics(rows, idx, row.timestampMs)

        if (isWalkingTransitionKinematics(wheel, speed, yawRms, baroJitterRms)) {
            return PhoneCarriageMode.WALKING_TRANSITION
        }

        if (sportType == BSportType.RUN) {
            return if (speed != null && speed > WALK_MAX_SPEED_MPS) {
                val borrowed = if (hasPersistedModes) findNearestPersistedCarriageMode(rows, idx, sportType) else null
                borrowed ?: PhoneCarriageMode.RUN_WAIST_HIP
            } else {
                PhoneCarriageMode.UNKNOWN
            }
        }

        return inferCyclingCarriageMode(rows, idx, sportType, hasPersistedModes, wheel, speed, yawRms, baroJitterRms)
    }

    private fun isStationarySpeed(speed: Double?, wheel: Double?): Boolean {
        val speedStopped = speed != null && speed <= STATIONARY_SPEED_MPS
        val wheelStopped = wheel == null || wheel <= STATIONARY_SPEED_MPS
        return speedStopped && wheelStopped
    }

    private fun isWalkingTransitionKinematics(
        wheel: Double?,
        speed: Double?,
        yawRms: Double?,
        baroJitterRms: Double?,
    ): Boolean {
        val walkSpeed = wheel == null && speed != null && speed in WALK_MIN_SPEED_MPS..WALK_MAX_SPEED_MPS
        val walkYaw = yawRms == null || yawRms in WALK_MIN_YAW_RMS..WALK_MAX_YAW_RMS
        val lowJitter = baroJitterRms == null || baroJitterRms < POCKET_BARO_JITTER_RMS
        return walkSpeed && walkYaw && lowJitter
    }

    private fun computeWindowKinematics(
        rows: List<RawSampleRow>,
        idx: Int,
        centerTs: Long,
    ): Pair<Double?, Double?> {
        val (lo, hi) = findKinematicsWindowBounds(rows, idx)
        var yawSumSq = 0.0
        var yawCount = 0
        val baros = mutableListOf<Pair<Long, Double>>()
        for (j in lo..hi) {
            if (abs(rows[j].timestampMs - centerTs) > LEGACY_WINDOW_MAX_DT_MS) continue
            val y = rows[j].yawRateRadPerSec?.takeIf { it.isFinite() }
            if (y != null) {
                yawSumSq += y * y
                yawCount++
            }
            val b = (rows[j].rawBaroAltitude ?: rows[j].rawAltitude)?.takeIf { it.isFinite() }
            if (b != null) baros.add(rows[j].timestampMs to b)
        }
        val yawRms = if (yawCount > 0) sqrt(yawSumSq / yawCount) else null
        return yawRms to computeBaroJitterRms(baros)
    }

    private fun findKinematicsWindowBounds(rows: List<RawSampleRow>, idx: Int): Pair<Int, Int> {
        var lo = idx
        while (lo > max(0, idx - LEGACY_WINDOW_RADIUS) && !isPauseBoundary(rows, lo)) {
            lo--
        }
        var hi = idx
        while (hi < min(rows.size - 1, idx + LEGACY_WINDOW_RADIUS) && !isPauseBoundary(rows, hi + 1)) {
            hi++
        }
        return lo to hi
    }

    private fun computeBaroJitterRms(baros: List<Pair<Long, Double>>): Double? {
        var baroSecondDiffSq = 0.0
        var baroDiffCount = 0
        for (k in 2 until baros.size) {
            val dt1 = (baros[k - 1].first - baros[k - 2].first) / MS_PER_SEC
            val dt2 = (baros[k].first - baros[k - 1].first) / MS_PER_SEC
            val validDt = dt1 in BARO_DIFF_MIN_DT_SEC..BARO_DIFF_MAX_DT_SEC &&
                dt2 in BARO_DIFF_MIN_DT_SEC..BARO_DIFF_MAX_DT_SEC
            if (validDt) {
                val vz1 = (baros[k - 1].second - baros[k - 2].second) / dt1
                val vz2 = (baros[k].second - baros[k - 1].second) / dt2
                val d2 = vz2 - vz1
                baroSecondDiffSq += d2 * d2
                baroDiffCount++
            }
        }
        return if (baroDiffCount > 0) sqrt(baroSecondDiffSq / baroDiffCount) else null
    }

    @Suppress("LongParameterList", "ReturnCount")
    private fun inferCyclingCarriageMode(
        rows: List<RawSampleRow>,
        idx: Int,
        sportType: BSportType,
        hasPersistedModes: Boolean,
        wheel: Double?,
        speed: Double?,
        yawRms: Double?,
        baroJitterRms: Double?,
    ): PhoneCarriageMode {
        val isMovingCycling = (wheel != null && wheel > CYCLING_MIN_WHEEL_MPS) ||
            (speed != null && speed > CYCLING_MIN_SPEED_MPS)
        if (!isMovingCycling) return PhoneCarriageMode.UNKNOWN

        val borrowed = if (hasPersistedModes) findNearestPersistedCarriageMode(rows, idx, sportType) else null
        return borrowed ?: classifyCyclingCarriageKinematics(yawRms, baroJitterRms)
    }

    private fun classifyCyclingCarriageKinematics(yawRms: Double?, baroJitterRms: Double?): PhoneCarriageMode {
        val highYaw = yawRms != null && yawRms >= POCKET_YAW_RMS
        val highJitter = baroJitterRms != null && baroJitterRms >= POCKET_BARO_JITTER_RMS
        val midYaw = yawRms != null && yawRms in WALK_MIN_YAW_RMS..JERSEY_MAX_YAW_RMS
        val midJitter = baroJitterRms != null && baroJitterRms in JERSEY_MIN_BARO_JITTER..JERSEY_MAX_BARO_JITTER
        val lowYaw = yawRms != null && yawRms < HANDLEBAR_MAX_YAW_RMS
        val lowJitter = baroJitterRms == null || baroJitterRms < HANDLEBAR_MAX_BARO_JITTER
        return when {
            highYaw || highJitter -> PhoneCarriageMode.BIKE_FRONT_POCKET
            midYaw || midJitter -> PhoneCarriageMode.BIKE_JERSEY_BACK
            lowYaw && lowJitter -> PhoneCarriageMode.BIKE_HANDLEBAR
            else -> PhoneCarriageMode.UNKNOWN
        }
    }

    private fun resolveGnssFixAt(
        rawRows: List<RawSampleRow>,
        smoothedOdometry: List<SmoothedOdometryPoint>?,
        idx: Int,
    ): Pair<Double, Double>? {
        val row = rawRows[idx]
        val lat = row.latitude
        val lon = row.longitude
        if (!ExtendedRtsOdometrySmoother.hasValidGnssFix(lat, lon) || lat == null || lon == null) return null
        val odom = smoothedOdometry?.getOrNull(idx)
        return if (odom != null && ExtendedRtsOdometrySmoother.hasValidGnssFix(odom.latitude, odom.longitude)) {
            odom.latitude to odom.longitude
        } else {
            lat to lon
        }
    }

    fun computePauseDisplacementMeters(
        rawRows: List<RawSampleRow>,
        smoothedOdometry: List<SmoothedOdometryPoint>?,
        pauseIdx: Int,
    ): Double? {
        if (pauseIdx !in 1 until rawRows.size) return null
        val preFix = findPrePauseFix(rawRows, smoothedOdometry, pauseIdx)
        val postFix = if (preFix != null) findPostPauseFix(rawRows, smoothedOdometry, pauseIdx) else null
        return if (preFix != null && postFix != null) {
            GeoUtils.haversineDistanceMeters(preFix.first, preFix.second, postFix.first, postFix.second)
        } else {
            null
        }
    }

    private fun findPrePauseFix(
        rawRows: List<RawSampleRow>,
        smoothedOdometry: List<SmoothedOdometryPoint>?,
        pauseIdx: Int,
    ): Pair<Double, Double>? {
        var preFix: Pair<Double, Double>? = null
        var j = pauseIdx - 1
        while (j >= 0 && preFix == null) {
            if (j < pauseIdx - 1 && isPauseBoundary(rawRows, j + 1)) break
            preFix = resolveGnssFixAt(rawRows, smoothedOdometry, j)
            j--
        }
        return preFix
    }

    private fun findPostPauseFix(
        rawRows: List<RawSampleRow>,
        smoothedOdometry: List<SmoothedOdometryPoint>?,
        pauseIdx: Int,
    ): Pair<Double, Double>? {
        var postFix: Pair<Double, Double>? = null
        val pauseTs = rawRows[pauseIdx].timestampMs
        val winMs = ExtendedRtsAltitudeSlopeSmoother.SAME_LOCATION_REF_LOOKAHEAD_MS
        var k = pauseIdx
        while (k < rawRows.size && postFix == null) {
            val ts = rawRows[k].timestampMs
            val expired = ts > pauseTs && pauseTs <= Long.MAX_VALUE - winMs && ts > pauseTs + winMs
            if (expired || (k > pauseIdx && isPauseBoundary(rawRows, k))) break
            postFix = resolveGnssFixAt(rawRows, smoothedOdometry, k)
            k++
        }
        return postFix
    }
}
