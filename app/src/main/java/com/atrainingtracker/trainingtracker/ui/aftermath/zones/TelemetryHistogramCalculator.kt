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

package com.atrainingtracker.trainingtracker.ui.aftermath.zones

import androidx.compose.ui.graphics.Color
import com.atrainingtracker.trainingtracker.ui.map.getElevationGradeColor
import com.atrainingtracker.trainingtracker.ui.theme.DarkOutline
import com.atrainingtracker.trainingtracker.ui.theme.TTColor

/**
 * Pure calculation engine for fine-grained telemetry frequency histograms.
 *
 * Divides continuous metric ranges into narrow bins (e.g. 2 bpm for Heart Rate, 10 W for Power),
 * accumulates active duration spent in each bin, and maps each bin's midpoint to the athlete's
 * active training zone thresholds with matching color shading.
 *
 * For Cycling Power histograms, automatically identifies heavy right-tailed distributions and
 * folds rare sprint spikes above a statistical 99th percentile cutoff (P99, floored at Zone 4
 * upper boundary and rounded to 50 W) into an overflow bar with a linked Sprint Tail dataset (REQ-UI-419).
 */
object TelemetryHistogramCalculator {

    const val DEFAULT_HR_BIN_WIDTH = 2
    const val DEFAULT_POWER_BIN_WIDTH = 10
    const val DEFAULT_GRADE_BIN_WIDTH = 1
    const val MAX_HISTOGRAM_BINS = 1_000
    private const val MAX_FINITE_GRADE_PCT = 1_000_000.0
    private const val MAX_DELTA_T_SEC = 5L
    private const val DEFAULT_LAST_SAMPLE_DURATION_SEC = 1L

    private const val MIN_TAIL_BINS = 10
    private const val MIN_TAIL_RATIO = 1.25f
    private const val CUTOFF_ROUNDING_W = 50
    private const val TAIL_PERCENTILE_RATIO = 0.985

    private val ZONE_COLORS = arrayOf(
        TTColor.Zone1,
        TTColor.Zone2,
        TTColor.Zone3,
        TTColor.Zone4,
        TTColor.Zone5,
        TTColor.Zone6,
        TTColor.Zone7
    )

    /**
     * Calculates a fine-grained frequency histogram for Heart Rate telemetry.
     *
     * @param samples Timestamped heart rate telemetry samples.
     * @param thresholds Athlete HR thresholds for Zones 1 through 4.
     * @param binWidth Width of each frequency bin in BPM (default: 2 BPM).
     * @return [TelemetryHistogramData] or null if insufficient valid samples.
     */
    fun calculateHeartRateHistogram(
        samples: List<ZoneSample>,
        thresholds: HeartRateZoneThresholds,
        binWidth: Int = DEFAULT_HR_BIN_WIDTH
    ): TelemetryHistogramData? {
        return calculateHistogram(
            samples = samples,
            binWidth = binWidth.coerceAtLeast(1)
        ) { hr ->
            when {
                hr <= thresholds.z1Max -> 0
                hr <= thresholds.z2Max -> 1
                hr <= thresholds.z3Max -> 2
                hr <= thresholds.z4Max -> 3
                else -> 4
            }
        }
    }

    /**
     * Calculates a fine-grained frequency histogram for Cycling Power telemetry across all 7
     * Coggan power zones (Z1–Z7, REQ-UI-420), with optional sprint tail folding (REQ-UI-419).
     *
     * If the workout exhibits an extended high-power tail (P99 <= tailCutoff and spikes >= 1.25 * cutoff),
     * rare sprint spikes are folded into a rightmost overflow bar in the Main View (dynamically reflecting
     * the peak sprint zone) and an interactive Sprint Tail View dataset is generated. Otherwise, returns
     * a standard uniform linear histogram.
     *
     * @param samples Timestamped power telemetry samples.
     * @param thresholds Athlete power thresholds for Zones 1 through 6.
     * @param binWidth Width of each frequency bin in Watts (default: 10 W).
     * @return [TelemetryHistogramData] or null if insufficient valid samples.
     */
    fun calculatePowerHistogram(
        samples: List<ZoneSample>,
        thresholds: PowerZoneThresholds,
        binWidth: Int = DEFAULT_POWER_BIN_WIDTH
    ): TelemetryHistogramData? {
        val linearData = calculateHistogram(
            samples = samples,
            binWidth = binWidth.coerceAtLeast(1)
        ) { pwr ->
            when {
                pwr <= thresholds.z1Max -> 0
                pwr <= thresholds.z2Max -> 1
                pwr <= thresholds.z3Max -> 2
                pwr <= thresholds.z4Max -> 3
                pwr <= thresholds.z5Max -> 4
                pwr <= thresholds.z6Max -> 5
                else -> 6
            }
        } ?: return null

        val tailCutoff = calculateTailCutoff(
            bins = linearData.bins,
            totalDuration = linearData.totalActiveTimeSec,
            thresholds = thresholds,
            binWidth = linearData.binWidth,
            dataMax = linearData.dataMax
        ) ?: return linearData

        val regularBins = linearData.bins.filter { it.rangeMax <= tailCutoff }
        val tailBins = linearData.bins.filter { it.rangeMin >= tailCutoff }
        val tailDuration = tailBins.sumOf { it.durationSec }
        val regularDuration = regularBins.sumOf { it.durationSec }
        val totalDuration = linearData.totalActiveTimeSec

        // Rightmost Overflow Bin for Main View
        val peakTailBin = tailBins.maxByOrNull { it.zoneIndex }
        val overflowBin = TelemetryHistogramBin(
            binIndex = regularBins.size,
            rangeMin = tailCutoff,
            rangeMax = linearData.dataMax,
            durationSec = tailDuration,
            percentage = if (totalDuration > 0L) (tailDuration.toFloat() / totalDuration) * 100f else 0f,
            zoneIndex = peakTailBin?.zoneIndex ?: 7,
            color = peakTailBin?.color ?: TTColor.Zone7,
            isOverflow = true,
            isReturn = false
        )

        // Leftmost Return Bin for Sprint Tail View
        val returnBin = TelemetryHistogramBin(
            binIndex = 0,
            rangeMin = linearData.dataMin,
            rangeMax = tailCutoff,
            durationSec = regularDuration,
            percentage = if (totalDuration > 0L) (regularDuration.toFloat() / totalDuration) * 100f else 0f,
            zoneIndex = 1,
            color = DarkOutline,
            isOverflow = false,
            isReturn = true
        )

        val sprintBins = tailBins.mapIndexed { idx, bin ->
            bin.copy(
                binIndex = idx + 1,
                isOverflow = false,
                isReturn = false
            )
        }

        val sprintTailData = TelemetryHistogramData(
            binWidth = linearData.binWidth,
            dataMin = tailCutoff,
            dataMax = linearData.dataMax,
            totalActiveTimeSec = totalDuration,
            bins = listOf(returnBin) + sprintBins,
            tailCutoff = tailCutoff,
            sprintTail = null
        )

        return linearData.copy(
            bins = regularBins + overflowBin,
            tailCutoff = tailCutoff,
            sprintTail = sprintTailData
        )
    }

    private data class BoundedBinDomain(val dataMinL: Long, val binWidthL: Long, val numBins: Int) {
        val effectiveBinWidth: Int get() = binWidthL.coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
        val dataMin: Int get() = dataMinL.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
        val dataMax: Int get() = (dataMinL + numBins.toLong() * binWidthL)
            .coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
    }

    private fun resolveBoundedGradeDomain(minGrade: Double, maxGrade: Double, requestedWidth: Int): BoundedBinDomain {
        var widthL = requestedWidth.coerceAtLeast(1).toLong()
        var minL = kotlin.math.floor(minGrade / widthL).toLong() * widthL
        var maxL = (kotlin.math.floor(maxGrade / widthL).toLong() + 1L) * widthL
        if (((maxL - minL) / widthL).coerceAtLeast(1L) > MAX_HISTOGRAM_BINS) {
            val span = (maxGrade - minGrade).coerceAtLeast(1.0)
            widthL = kotlin.math.ceil(span / (MAX_HISTOGRAM_BINS - 1)).toLong().coerceAtLeast(widthL)
            minL = kotlin.math.floor(minGrade / widthL).toLong() * widthL
            maxL = (kotlin.math.floor(maxGrade / widthL).toLong() + 1L) * widthL
        }
        val numBins = ((maxL - minL) / widthL).coerceIn(1L, MAX_HISTOGRAM_BINS.toLong()).toInt()
        return BoundedBinDomain(minL, widthL, numBins)
    }

    private fun resolveBoundedIntDomain(minVal: Long, maxVal: Long, requestedWidth: Int): BoundedBinDomain {
        var widthL = requestedWidth.coerceAtLeast(1).toLong()
        var minL = (minVal / widthL) * widthL
        var maxL = ((maxVal / widthL) + 1L) * widthL
        if (((maxL - minL) / widthL).coerceAtLeast(1L) > MAX_HISTOGRAM_BINS) {
            val span = (maxVal - minVal).coerceAtLeast(1L)
            widthL = ((span + (MAX_HISTOGRAM_BINS - 2L)) / (MAX_HISTOGRAM_BINS - 1L)).coerceAtLeast(widthL)
            minL = (minVal / widthL) * widthL
            maxL = ((maxVal / widthL) + 1L) * widthL
        }
        val numBins = ((maxL - minL) / widthL).coerceIn(1L, MAX_HISTOGRAM_BINS.toLong()).toInt()
        return BoundedBinDomain(minL, widthL, numBins)
    }

    private fun computeSampleDeltaSec(samples: List<ZoneSample>, index: Int, isDegenerate: Boolean): Long = when {
        isDegenerate -> 1L
        index >= samples.size - 1 -> DEFAULT_LAST_SAMPLE_DURATION_SEC
        else -> (samples[index + 1].timeActiveSec - samples[index].timeActiveSec).coerceIn(0L, MAX_DELTA_T_SEC)
    }

    /**
     * Calculates a fine-grained frequency histogram for slope / grade telemetry (REQ-UI-453).
     *
     * @param gradeSegments List of grade percent and duration in seconds pairs.
     * @param binWidth Width of each frequency bin in percent (default: 1%).
     * @return [TelemetryHistogramData] or null if insufficient valid samples.
     */
    fun calculateGradeHistogram(
        gradeSegments: List<Pair<Double, Long>>,
        binWidth: Int = DEFAULT_GRADE_BIN_WIDTH
    ): TelemetryHistogramData? {
        val validSegments = gradeSegments.mapNotNull { (grade, dt) ->
            if (grade.isFinite() && dt > 0L) grade.coerceIn(-MAX_FINITE_GRADE_PCT, MAX_FINITE_GRADE_PCT) to dt else null
        }
        if (validSegments.isEmpty()) return null

        val domain = resolveBoundedGradeDomain(
            validSegments.minOf { it.first },
            validSegments.maxOf { it.first },
            binWidth
        )
        val binDurations = LongArray(domain.numBins)
        for ((grade, dt) in validSegments) {
            val binIdx = kotlin.math.floor((grade - domain.dataMinL) / domain.binWidthL)
                .toLong().coerceIn(0L, (domain.numBins - 1).toLong()).toInt()
            binDurations[binIdx] += dt
        }
        val totalDuration = binDurations.sum()
        if (totalDuration <= 0L) return null

        val bins = (0 until domain.numBins).map { idx ->
            val rangeMinL = domain.dataMinL + idx.toLong() * domain.binWidthL
            val rangeMaxL = rangeMinL + domain.binWidthL
            val duration = binDurations[idx]
            val midpoint = rangeMinL + (domain.binWidthL / 2.0)
            TelemetryHistogramBin(
                binIndex = idx,
                rangeMin = rangeMinL.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt(),
                rangeMax = rangeMaxL.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt(),
                durationSec = duration,
                percentage = (duration.toFloat() / totalDuration.toFloat()) * 100f,
                zoneIndex = ZoneDistributionCalculator.determineGradeZone(midpoint) + 1,
                color = getElevationGradeColor(midpoint)
            )
        }
        return TelemetryHistogramData(domain.effectiveBinWidth, domain.dataMin, domain.dataMax, totalDuration, bins)
    }

    /**
     * Determines whether cycling power telemetry exhibits an extended sprint tail eligible for folding.
     *
     * Computes the 99th percentile active duration threshold (P99), enforces athlete Zone 4 upper boundary
     * ([PowerZoneThresholds.z4Max]) as a floor, snaps upward to the enclosing upper Power Zone boundary
     * ([PowerZoneThresholds.z4Max], [PowerZoneThresholds.z5Max], or [PowerZoneThresholds.z6Max]), falling back
     * to the nearest 50 W boundary if above Zone 6, and aligns to [binWidth] (REQ-UI-419.1). Evaluates three gating
     * conditions:
     * 1. `dataMax - tailCutoff >= MIN_TAIL_BINS * binWidth` (at least 100 W in tail);
     * 2. `dataMax >= tailCutoff * MIN_TAIL_RATIO` (tail exceeds cutoff by at least 25%);
     * 3. Active duration in bins >= tailCutoff is strictly > 0.
     *
     * @param bins Raw frequency bins covering the workout power range.
     * @param totalDuration Total active workout duration across all bins.
     * @param thresholds Athlete power zone thresholds.
     * @param binWidth Width of each bin in Watts.
     * @param dataMax Maximum power value recorded in the workout.
     * @return The zone-aligned tail cutoff Wattage, or null if gating conditions are not met.
     */
    fun calculateTailCutoff(
        bins: List<TelemetryHistogramBin>,
        totalDuration: Long,
        thresholds: PowerZoneThresholds,
        binWidth: Int,
        dataMax: Int
    ): Int? {
        if (bins.isEmpty() || totalDuration <= 0L) return null

        val targetDuration = TAIL_PERCENTILE_RATIO * totalDuration.toDouble()
        var accumulatedDuration = 0L
        var p99Candidate = bins.first().rangeMin

        for (bin in bins) {
            accumulatedDuration += bin.durationSec
            if (accumulatedDuration.toDouble() >= targetDuration) {
                p99Candidate = bin.rangeMax
                break
            }
        }

        // Floor at athlete's Zone 4 upper boundary (thresholds.z4Max)
        val candidate = maxOf(p99Candidate, thresholds.z4Max)

        // Snap upward to enclosing upper Power Zone boundary, falling back to 50 W multiple if > z6Max
        val rawCutoffL = when {
            candidate <= thresholds.z4Max -> thresholds.z4Max.toLong()
            candidate <= thresholds.z5Max -> thresholds.z5Max.toLong()
            candidate <= thresholds.z6Max -> thresholds.z6Max.toLong()
            else -> ((candidate.toLong() + CUTOFF_ROUNDING_W - 1L) / CUTOFF_ROUNDING_W) * CUTOFF_ROUNDING_W
        }

        // Align to histogram bin width (e.g. 10 W) using Long arithmetic to avoid Int overflow on widened bins
        val binWidthL = binWidth.coerceAtLeast(1).toLong()
        val tailCutoffL = if (binWidthL > 1L) {
            ((rawCutoffL + binWidthL - 1L) / binWidthL) * binWidthL
        } else {
            rawCutoffL
        }
        if (tailCutoffL > Int.MAX_VALUE.toLong() || tailCutoffL >= dataMax.toLong()) {
            return null
        }

        // Gating Condition 1: At least MIN_TAIL_BINS (10 bins = 100 W) in the tail
        val tailWidthL = dataMax.toLong() - tailCutoffL
        if (tailWidthL < MIN_TAIL_BINS.toLong() * binWidthL) {
            return null
        }

        // Gating Condition 2: dataMax >= tailCutoff * 1.25
        if (dataMax.toDouble() < tailCutoffL.toDouble() * MIN_TAIL_RATIO) {
            return null
        }

        val tailCutoff = tailCutoffL.toInt()
        // Gating Condition 3: Active duration in tail is strictly > 0
        val tailDuration = bins.filter { it.rangeMin >= tailCutoff }.sumOf { it.durationSec }
        if (tailDuration <= 0L) {
            return null
        }

        return tailCutoff
    }

    /**
     * Generic histogram calculation across numeric metric samples with duration accumulation.
     */
    private inline fun calculateHistogram(
        samples: List<ZoneSample>,
        binWidth: Int,
        getZoneForValue: (Int) -> Int
    ): TelemetryHistogramData? {
        val validSamples = samples.filter { it.value > 0 }
        if (validSamples.isEmpty()) return null

        val domain = resolveBoundedIntDomain(
            validSamples.minOf { it.value }.toLong(),
            validSamples.maxOf { it.value }.toLong(),
            binWidth
        )
        val isDegenerate = validSamples.size > 1 &&
            validSamples.first().timeActiveSec == validSamples.last().timeActiveSec
        val binDurations = LongArray(domain.numBins)
        for (i in validSamples.indices) {
            val dt = computeSampleDeltaSec(validSamples, i, isDegenerate)
            val binIdx = ((validSamples[i].value.toLong() - domain.dataMinL) / domain.binWidthL)
                .coerceIn(0L, (domain.numBins - 1).toLong()).toInt()
            binDurations[binIdx] += dt
        }
        val totalDuration = binDurations.sum()
        if (totalDuration <= 0L) return null

        val bins = (0 until domain.numBins).map { idx ->
            val rangeMinL = domain.dataMinL + idx.toLong() * domain.binWidthL
            val rangeMaxL = rangeMinL + domain.binWidthL
            val midpoint = ((rangeMinL + rangeMaxL) / 2L)
                .coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
            val zoneIdx = getZoneForValue(midpoint).coerceIn(0, ZONE_COLORS.lastIndex)
            val duration = binDurations[idx]
            TelemetryHistogramBin(
                binIndex = idx,
                rangeMin = rangeMinL.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt(),
                rangeMax = rangeMaxL.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt(),
                durationSec = duration,
                percentage = (duration.toFloat() / totalDuration) * 100f,
                zoneIndex = zoneIdx + 1,
                color = ZONE_COLORS[zoneIdx]
            )
        }
        return TelemetryHistogramData(domain.effectiveBinWidth, domain.dataMin, domain.dataMax, totalDuration, bins)
    }

    /**
     * Computes a uniform linear frequency histogram across [dataMin, dataMax] for non-zoned telemetry
     * and elevation graphs (Speed/Pace, W' Balance, Elevation Profile) (REQ-UI-446).
     *
     * Divides [dataMin, dataMax] into [numBins] uniform linear intervals, accumulates duration or
     * sample counts for points falling within each bin, and normalizes percentages to the total duration.
     *
     * @param values Continuous metric scalar samples (Speed, Pace, W'bal, Altitude).
     * @param timestamps Timestamp for each sample in seconds (or null if unweighted / sample count based).
     * @param dataMin Plotted domain lower bound.
     * @param dataMax Plotted domain upper bound.
     * @param numBins Number of uniform intervals across [dataMin, dataMax] (default: 20).
     * @param color Primary series color for histogram background and foreground bars.
     * @return List of [LinearHistogramBin] containing [numBins] continuous intervals.
     */
    fun computeLinearMarginalHistogram(
        values: List<Double?>,
        timestamps: List<Long>? = null,
        dataMin: Double,
        dataMax: Double,
        numBins: Int = 20,
        color: Color
    ): List<LinearHistogramBin> {
        val invalidBounds = !dataMin.isFinite() || !dataMax.isFinite() || dataMax <= dataMin
        if (values.isEmpty() || invalidBounds || numBins <= 0) {
            return emptyList()
        }

        val safeNumBins = numBins.coerceAtMost(MAX_HISTOGRAM_BINS)
        val span = dataMax - dataMin
        if (!span.isFinite() || span <= 0.0) return emptyList()
        val binWidth = span / safeNumBins
        if (!binWidth.isFinite() || binWidth <= 0.0) return emptyList()

        val binDurations = LongArray(safeNumBins)
        val hasTimestamps = timestamps != null && timestamps.size == values.size
        val isDegenerate = hasTimestamps && timestamps.first() == timestamps.last()

        for (i in values.indices) {
            val v = values[i] ?: continue
            if (!v.isFinite() || v < dataMin || v > dataMax) continue

            val dt = if (!hasTimestamps || isDegenerate) {
                1L
            } else if (i < values.size - 1) {
                val rawDt = timestamps[i + 1] - timestamps[i]
                when {
                    rawDt < 0L -> 0L
                    rawDt > MAX_DELTA_T_SEC -> MAX_DELTA_T_SEC
                    else -> rawDt
                }
            } else {
                DEFAULT_LAST_SAMPLE_DURATION_SEC
            }

            val rawIdx = ((v - dataMin) / span * safeNumBins).toInt()
            val binIdx = rawIdx.coerceIn(0, safeNumBins - 1)
            binDurations[binIdx] += dt
        }

        val totalDuration = binDurations.sum()

        return (0 until safeNumBins).map { idx ->
            val rangeMin = dataMin + idx * binWidth
            val rangeMax = rangeMin + binWidth
            val duration = binDurations[idx]
            val percentage = if (totalDuration > 0L) (duration.toFloat() / totalDuration) * 100f else 0f

            LinearHistogramBin(
                binIndex = idx,
                rangeMin = rangeMin,
                rangeMax = rangeMax,
                durationSec = duration,
                percentage = percentage,
                color = color
            )
        }
    }
}
