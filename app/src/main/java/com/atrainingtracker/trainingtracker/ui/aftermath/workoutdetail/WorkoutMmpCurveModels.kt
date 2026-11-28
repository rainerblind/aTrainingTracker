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

package com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail

import androidx.compose.runtime.Immutable
import com.atrainingtracker.trainingtracker.database.MmpPrReferenceWindow
import com.atrainingtracker.trainingtracker.database.WorkoutMmpBenchmarkQueries
import com.atrainingtracker.trainingtracker.physiology.MmpDensityCalculator
import com.atrainingtracker.trainingtracker.physiology.MmpDensityGrid
import com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator
import com.atrainingtracker.trainingtracker.ui.tracking.MmpCurveChartMath
import com.atrainingtracker.trainingtracker.ui.tracking.MmpTick
import com.atrainingtracker.trainingtracker.ui.tracking.MmpXAxisBounds
import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Reference curve selector for the per-workout MMP Curve Card (`REQ-REV-023.2`, `REQ-DAT-053.4`).
 */
enum class MmpReferenceMode {
    ALL_TIME,
    ROLLING_42_DAYS,
    ROLLING_90_DAYS,
    ROLLING_12_MONTHS;

    companion object {
        fun fromPrReferenceWindow(window: MmpPrReferenceWindow): MmpReferenceMode = when (window) {
            MmpPrReferenceWindow.LAST_42_DAYS -> ROLLING_42_DAYS
            MmpPrReferenceWindow.LAST_90_DAYS -> ROLLING_90_DAYS
            MmpPrReferenceWindow.LAST_12_MONTHS -> ROLLING_12_MONTHS
            MmpPrReferenceWindow.ALL_TIME -> ALL_TIME
        }
    }
}

/**
 * Personal Record comparison outcome for a single MMP benchmark duration relative to
 * prior historical workouts (strictly excluding the current workout, `REQ-REV-023.2`).
 */
enum class MmpPrStatus {
    /** Session peak strictly surpassed the prior All-Time PR (`deltaRoundedWatts > 0`). */
    NEW_PR,

    /** Session peak matched the prior All-Time PR (`deltaRoundedWatts == 0`, no `+0 W` delta). */
    TIED_PR,

    /** Session peak remained below the prior All-Time PR (`deltaRoundedWatts < 0`). */
    BELOW_PR,

    /** No prior historical workout recorded this duration (first power baseline, no breakthrough badge). */
    FIRST_BASELINE
}

/**
 * Canonical benchmark duration definition for the Workout Details MMP curve (`5s..20m`,
 * eliminating the unused `20m..2h` dead zone).
 */
enum class WorkoutMmpDuration(val durationSeconds: Int, val label: String) {
    SPRINT_5S(5, "5s"),
    ANAEROBIC_1M(60, "1m"),
    VO2MAX_5M(300, "5m"),
    FTP_20M(1200, "20m");

    companion object {
        const val MIN_DURATION_SEC = 5
        const val MAX_DURATION_SEC = 1200

        /**
         * Maps a benchmark duration in seconds onto `[0.0, 1.0]` using a logarithmic scale
         * strictly bounded to `[5s, 20m]` (`5..1200` seconds).
         */
        fun durationToLogFraction(seconds: Int): Float {
            val clamped = seconds.coerceIn(MIN_DURATION_SEC, MAX_DURATION_SEC).toDouble()
            val logMin = ln(MIN_DURATION_SEC.toDouble())
            val logMax = ln(MAX_DURATION_SEC.toDouble())
            return ((ln(clamped) - logMin) / (logMax - logMin)).toFloat().coerceIn(0f, 1f)
        }
    }
}

/**
 * Per-duration metrics rendered in the Workout Details MMP curve and 4-column summary table.
 */
@Immutable
data class WorkoutMmpDurationRow(
    val duration: WorkoutMmpDuration,
    val sessionWatts: Double?,
    val sessionWPerKg: Double?,
    val allTimeRefWatts: Double?,
    val rolling42dRefWatts: Double?,
    val activeRefWatts: Double?,
    val pctOfActiveRef: Int?,
    val allTimePrStatus: MmpPrStatus?,
    val allTimeDeltaRoundedWatts: Int?
) {
    val sessionRoundedWatts: Int?
        get() = sessionWatts?.roundToInt()

    val isAllTimePrBreakthrough: Boolean
        get() = allTimePrStatus == MmpPrStatus.NEW_PR || allTimePrStatus == MmpPrStatus.TIED_PR
}

/**
 * Interactive tap/scrub inspection readout for [WorkoutMmpCurveCard] (`REQ-REV-024.3`).
 */
@Immutable
data class WorkoutMmpScrubReadout(
    val durationSeconds: Int,
    val durationLabel: String,
    val maxWatts: Double,
    val maxWPerKg: Double?,
    val medianWatts: Double?,
    val medianWPerKg: Double?
) {
    val maxRoundedWatts: Int
        get() = maxWatts.roundToInt()

    val medianRoundedWatts: Int?
        get() = medianWatts?.roundToInt()
}

/**
 * Pure-JVM presentation model for [WorkoutMmpCurveCard] (`REQ-REV-023.2`, `REQ-REV-024`).
 */
@Immutable
data class WorkoutMmpCurveUiModel(
    val referenceMode: MmpReferenceMode,
    val rows: List<WorkoutMmpDurationRow>,
    val hasWeight: Boolean,
    val hasAllTimeReference: Boolean,
    val hasRolling42dReference: Boolean,
    val hasActiveReference: Boolean,
    val yAxisMaxWatts: Double,
    val densityGrid: MmpDensityGrid? = null,
    val xAxisBounds: MmpXAxisBounds = MmpXAxisBounds(
        minDurationSec = WorkoutMmpDuration.MIN_DURATION_SEC,
        maxDurationSec = WorkoutMmpDuration.MAX_DURATION_SEC
    ),
    val axisTicks: List<MmpTick> = MmpCurveChartMath.resolveAxisTicks(
        MmpXAxisBounds(WorkoutMmpDuration.MIN_DURATION_SEC, WorkoutMmpDuration.MAX_DURATION_SEC)
    ),
    val athleteWeightKg: Double? = null,
    val isExcludedFromPrs: Boolean = false
) {
    val breakthroughs: List<WorkoutMmpDurationRow>
        get() = if (isExcludedFromPrs) emptyList() else rows.filter { it.isAllTimePrBreakthrough }

    val hasDensityGrid: Boolean
        get() = densityGrid?.isAvailable == true
}

/**
 * Pure-JVM builder transforming a raw [WorkoutMmpBenchmarkQueries.Snapshot] and optional
 * athlete weight into a render-ready [WorkoutMmpCurveUiModel].
 *
 * Returns `null` when the workout contains zero valid positive power peaks (strictly hiding
 * the card for running, HR-only, or `< 5s` workouts per `REQ-REV-023.3`).
 */
object WorkoutMmpCurveMath {

    private const val MAX_WATTS = PowerPhysiologyCalculator.MAX_PLAUSIBLE_POWER_WATTS

    fun sanitizePower(watts: Double?): Double? =
        watts?.takeIf { it.isFinite() && it > 0.0 && it <= MAX_WATTS }

    fun sanitizeReferencePrPower(durationSec: Int, watts: Double?): Double? =
        watts?.takeIf { PowerPhysiologyCalculator.isPlausiblePrPower(durationSec, it) }

    fun buildUiModel(
        snapshot: WorkoutMmpBenchmarkQueries.Snapshot?,
        referenceMode: MmpReferenceMode = MmpReferenceMode.ALL_TIME,
        athleteWeightKg: Double? = null
    ): WorkoutMmpCurveUiModel? {
        if (snapshot == null) return null

        val validWeightKg = athleteWeightKg?.takeIf { it.isFinite() && it > 0.0 }
        var hasAnySessionPeak = false
        var hasAnyAllTimeRef = false
        var hasAnyRolling42dRef = false
        var hasAnyActiveRef = false
        var maxObservedWatts = 0.0

        val rows = WorkoutMmpDuration.entries.map { duration ->
            val sec = duration.durationSeconds
            val session = sanitizePower(snapshot.sessionPeaks[sec])
            val allTimeRef = sanitizeReferencePrPower(sec, snapshot.allTimePrExcludingCurrent[sec])
            val rolling42dRef = sanitizeReferencePrPower(sec, snapshot.rolling42DayPrExcludingCurrent[sec])
            val rolling90dRef = sanitizeReferencePrPower(sec, snapshot.rolling90DayPrExcludingCurrent[sec])
            val rolling12mRef = sanitizeReferencePrPower(sec, snapshot.rolling12MonthPrExcludingCurrent[sec])
            val activeRef = when (referenceMode) {
                MmpReferenceMode.ALL_TIME -> allTimeRef
                MmpReferenceMode.ROLLING_42_DAYS -> rolling42dRef
                MmpReferenceMode.ROLLING_90_DAYS -> rolling90dRef
                MmpReferenceMode.ROLLING_12_MONTHS -> rolling12mRef
            }

            if (session != null) {
                hasAnySessionPeak = true
                maxObservedWatts = max(maxObservedWatts, session)
            }
            if (allTimeRef != null) hasAnyAllTimeRef = true
            if (rolling42dRef != null) hasAnyRolling42dRef = true
            if (activeRef != null) {
                hasAnyActiveRef = true
                maxObservedWatts = max(maxObservedWatts, activeRef)
            }

            val wPerKg = if (session != null && validWeightKg != null) {
                PowerPhysiologyCalculator.calculatePowerToWeight(session, validWeightKg)
            } else {
                null
            }

            val pctOfActiveRef = if (session != null && activeRef != null && activeRef > 0.0) {
                ((session / activeRef) * 100.0).roundToInt().coerceAtLeast(1)
            } else {
                null
            }

            val prStatus: MmpPrStatus?
            val deltaRounded: Int?
            val ineligibleForPr = session == null ||
                snapshot.isExcludedFromPrs ||
                !PowerPhysiologyCalculator.isPlausiblePrPower(sec, session)
            if (ineligibleForPr) {
                prStatus = null
                deltaRounded = null
            } else if (allTimeRef == null) {
                prStatus = MmpPrStatus.FIRST_BASELINE
                deltaRounded = null
            } else {
                val delta = session.roundToInt() - allTimeRef.roundToInt()
                deltaRounded = delta
                prStatus = when {
                    delta > 0 -> MmpPrStatus.NEW_PR
                    delta == 0 -> MmpPrStatus.TIED_PR
                    else -> MmpPrStatus.BELOW_PR
                }
            }

            WorkoutMmpDurationRow(
                duration = duration,
                sessionWatts = session,
                sessionWPerKg = wPerKg,
                allTimeRefWatts = allTimeRef,
                rolling42dRefWatts = rolling42dRef,
                activeRefWatts = activeRef,
                pctOfActiveRef = pctOfActiveRef,
                allTimePrStatus = prStatus,
                allTimeDeltaRoundedWatts = deltaRounded
            )
        }

        if (!hasAnySessionPeak) return null

        val validDensityGrid = snapshot.densityGrid?.takeIf { it.isAvailable }
        if (validDensityGrid != null) {
            val gridMax = validDensityGrid.maxWatts.maxOrNull() ?: 0.0
            if (gridMax.isFinite() && gridMax <= MAX_WATTS) {
                maxObservedWatts = max(maxObservedWatts, gridMax)
            }
        }

        val xAxisBounds = if (validDensityGrid != null && validDensityGrid.maxDurationSec > WorkoutMmpDuration.MAX_DURATION_SEC) {
            MmpXAxisBounds(
                minDurationSec = WorkoutMmpDuration.MIN_DURATION_SEC,
                maxDurationSec = validDensityGrid.maxDurationSec.coerceAtMost(MmpDensityCalculator.MAX_SINGLE_WORKOUT_DURATION_SEC)
            )
        } else {
            MmpXAxisBounds(
                minDurationSec = WorkoutMmpDuration.MIN_DURATION_SEC,
                maxDurationSec = WorkoutMmpDuration.MAX_DURATION_SEC
            )
        }
        val axisTicks = MmpCurveChartMath.resolveAxisTicks(xAxisBounds)

        return WorkoutMmpCurveUiModel(
            referenceMode = referenceMode,
            rows = rows,
            hasWeight = validWeightKg != null,
            hasAllTimeReference = hasAnyAllTimeRef,
            hasRolling42dReference = hasAnyRolling42dRef,
            hasActiveReference = hasAnyActiveRef,
            yAxisMaxWatts = computeNiceYAxisMaxWatts(maxObservedWatts),
            densityGrid = validDensityGrid,
            xAxisBounds = xAxisBounds,
            axisTicks = axisTicks,
            athleteWeightKg = validWeightKg,
            isExcludedFromPrs = snapshot.isExcludedFromPrs
        )
    }

    /**
     * Resolves an interactive tap/scrub readout at [durationSec] using [uiModel.densityGrid] when
     * available, or log-interpolating across the canonical session anchor rows (`5s..20m`) when
     * density data is absent (`REQ-REV-024.3`).
     */
    fun resolveScrubReadout(
        uiModel: WorkoutMmpCurveUiModel,
        durationSec: Double,
        includeMedian: Boolean
    ): WorkoutMmpScrubReadout? {
        if (!durationSec.isFinite() || durationSec <= 0.0) return null
        val weightKg = uiModel.athleteWeightKg
        val grid = uiModel.densityGrid?.takeIf { it.isAvailable }

        if (grid != null) {
            val lookup = grid.lookupAtDuration(durationSec) ?: return null
            // Snap exact persisted session peak if we landed directly on a canonical anchor
            val canonicalRow = uiModel.rows.firstOrNull { it.duration.durationSeconds == lookup.durationSeconds }
            val resolvedMax = canonicalRow?.sessionWatts ?: lookup.maxWatts
            val resolvedMedian = if (includeMedian) lookup.medianWatts else null
            return WorkoutMmpScrubReadout(
                durationSeconds = lookup.durationSeconds,
                durationLabel = MmpCurveChartMath.formatDurationLabel(lookup.durationSeconds),
                maxWatts = resolvedMax,
                maxWPerKg = weightKg?.let { PowerPhysiologyCalculator.calculatePowerToWeight(resolvedMax, it) },
                medianWatts = resolvedMedian,
                medianWPerKg = if (resolvedMedian != null && weightKg != null) {
                    PowerPhysiologyCalculator.calculatePowerToWeight(resolvedMedian, weightKg)
                } else {
                    null
                }
            )
        }

        // Fallback when sample-level density grid is unavailable: log-interpolate session anchors
        val anchors = uiModel.rows.mapNotNull { row ->
            val watts = row.sessionWatts ?: return@mapNotNull null
            row.duration.durationSeconds to watts
        }
        if (anchors.isEmpty()) return null

        val firstSec = anchors.first().first
        val lastSec = anchors.last().first
        val clamped = durationSec.coerceIn(firstSec.toDouble(), lastSec.toDouble())
        val (resolvedSec, resolvedMax) = if (anchors.size == 1 || clamped <= firstSec.toDouble()) {
            firstSec to anchors.first().second
        } else if (clamped >= lastSec.toDouble()) {
            lastSec to anchors.last().second
        } else {
            var lo = 0
            while (lo < anchors.lastIndex - 1 && anchors[lo + 1].first.toDouble() <= clamped) {
                lo++
            }
            val hi = lo + 1
            val logLo = ln(anchors[lo].first.toDouble())
            val logHi = ln(anchors[hi].first.toDouble())
            val t = ((ln(clamped) - logLo) / (logHi - logLo)).coerceIn(0.0, 1.0)
            val sec = when {
                t <= 0.04 -> anchors[lo].first
                t >= 0.96 -> anchors[hi].first
                else -> clamped.roundToInt().coerceIn(firstSec, lastSec)
            }
            val watts = anchors[lo].second + t * (anchors[hi].second - anchors[lo].second)
            sec to watts
        }

        return WorkoutMmpScrubReadout(
            durationSeconds = resolvedSec,
            durationLabel = MmpCurveChartMath.formatDurationLabel(resolvedSec),
            maxWatts = resolvedMax,
            maxWPerKg = weightKg?.let { PowerPhysiologyCalculator.calculatePowerToWeight(resolvedMax, it) },
            medianWatts = null,
            medianWPerKg = null
        )
    }

    /**
     * Rounds the Y-axis ceiling to a clean multiple of 3 grid steps (`step * 3`) with `>= 15%`
     * top headroom so Y-axis tick labels (`0W`, `1/3`, `2/3`, `max`) are always round integers.
     */
    fun computeNiceYAxisMaxWatts(maxObservedWatts: Double): Double {
        val target = max(300.0, maxObservedWatts * 1.15)
        val rawStep = target / 3.0
        val niceStep = when {
            rawStep <= 100.0 -> ceil(rawStep / 25.0) * 25.0
            rawStep <= 300.0 -> ceil(rawStep / 50.0) * 50.0
            else -> ceil(rawStep / 100.0) * 100.0
        }
        return (niceStep * 3.0).coerceAtLeast(300.0)
    }
}
