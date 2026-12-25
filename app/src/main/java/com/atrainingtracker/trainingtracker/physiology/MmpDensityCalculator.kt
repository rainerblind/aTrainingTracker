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

package com.atrainingtracker.trainingtracker.physiology

import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Interpolated readout at an inspected duration along an [MmpDensityGrid] (`REQ-REV-024.3`).
 */
data class MmpDensityReadout(
    val durationSeconds: Int,
    val maxWatts: Double,
    val medianWatts: Double?,
    val sampleCount: Int
)

/**
 * Per-column vertical power density distribution computed from discrete power samples
 * (e.g., per-workout peaks in Fitness & Physiology longitudinal MMP density, `ATT-9821`).
 */
data class MmpColumnDensityResult(
    val normalizedIntensity: FloatArray,
    val maxWatts: Double,
    val medianWatts: Double,
    val sampleCount: Int,
    val isAvailable: Boolean
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MmpColumnDensityResult) return false
        return normalizedIntensity.contentEquals(other.normalizedIntensity) &&
            maxWatts == other.maxWatts &&
            medianWatts == other.medianWatts &&
            sampleCount == other.sampleCount &&
            isAvailable == other.isAvailable
    }

    override fun hashCode(): Int {
        var result = normalizedIntensity.contentHashCode()
        result = 31 * result + maxWatts.hashCode()
        result = 31 * result + medianWatts.hashCode()
        result = 31 * result + sampleCount
        result = 31 * result + isAvailable.hashCode()
        return result
    }
}

/**
 * Immutable 2D Power-Duration density grid shared by Workout Details single-workout density
 * (`ATT-9819`, `REQ-REV-024`) and Fitness & Physiology longitudinal peak density (`ATT-9821`).
 *
 * @property durationsSec Ordered strictly ascending duration columns in seconds.
 * @property powerBinEdgesW Uniformly spaced bin boundary edges in Watts
 *   (length = `binCount + 1`, covering `[0, maxPowerGridW]`).
 * @property normalizedIntensity Per-duration vertical density columns
 *   (each length `binCount`, normalized to `[0f, 1f]`).
 * @property maxWatts Exact maximum power in Watts for each duration column.
 * @property medianWatts Exact P50 median positive pedaling power in Watts for each duration column.
 * @property isAvailable `true` when at least one duration column contains valid density data.
 * @property sampleCounts Number of valid positive samples/windows contributing to each duration column.
 */
data class MmpDensityGrid(
    val durationsSec: List<Int>,
    val powerBinEdgesW: List<Double>,
    val normalizedIntensity: List<FloatArray>,
    val maxWatts: List<Double>,
    val medianWatts: List<Double>,
    val isAvailable: Boolean,
    val sampleCounts: List<Int> = emptyList()
) {
    val binCount: Int
        get() = (powerBinEdgesW.size - 1).coerceAtLeast(0)

    val minDurationSec: Int
        get() = durationsSec.firstOrNull() ?: 0

    val maxDurationSec: Int
        get() = durationsSec.lastOrNull() ?: 0

    val maxPowerGridW: Double
        get() = powerBinEdgesW.lastOrNull() ?: 0.0

    /**
     * Evaluates an interpolated [MmpDensityReadout] at [durationSec] using log-duration
     * interpolation between adjacent columns. Returns `null` when [isAvailable] is `false`.
     */
    fun lookupAtDuration(durationSec: Double): MmpDensityReadout? {
        val validQuery = isAvailable && durationsSec.isNotEmpty() && durationSec.isFinite() && durationSec > 0.0
        if (!validQuery) return null

        val firstDur = durationsSec.first()
        val lastDur = durationsSec.last()
        val clampedDur = durationSec.coerceIn(firstDur.toDouble(), lastDur.toDouble())

        return when {
            durationsSec.size == 1 || clampedDur <= firstDur.toDouble() -> anchorReadout(0)
            clampedDur >= lastDur.toDouble() -> anchorReadout(durationsSec.lastIndex)
            else -> interpolateReadout(clampedDur, clampedDur.roundToInt().coerceIn(firstDur, lastDur))
        }
    }

    private fun anchorReadout(index: Int): MmpDensityReadout = MmpDensityReadout(
        durationSeconds = durationsSec[index],
        maxWatts = maxWatts[index],
        medianWatts = medianWatts.getOrNull(index)?.takeIf { it.isFinite() && it > 0.0 },
        sampleCount = sampleCounts.getOrNull(index) ?: 0
    )

    private fun interpolateReadout(clampedDur: Double, snappedDur: Int): MmpDensityReadout {
        val (lo, hi, t) = findLogDurationBracket(clampedDur)
        val effectiveT = when {
            t <= ANCHOR_SNAP_LOW_FRACTION -> 0.0
            t >= ANCHOR_SNAP_HIGH_FRACTION -> 1.0
            else -> t
        }
        val resolvedDuration = when {
            t <= ANCHOR_SNAP_LOW_FRACTION -> durationsSec[lo]
            t >= ANCHOR_SNAP_HIGH_FRACTION -> durationsSec[hi]
            else -> snappedDur
        }

        val interpMax = maxWatts[lo] + effectiveT * (maxWatts[hi] - maxWatts[lo])
        val medLo = medianWatts.getOrNull(lo)?.takeIf { it.isFinite() && it > 0.0 }
        val medHi = medianWatts.getOrNull(hi)?.takeIf { it.isFinite() && it > 0.0 }
        val interpMed = if (medLo != null && medHi != null) {
            medLo + effectiveT * (medHi - medLo)
        } else {
            medLo ?: medHi
        }
        val countLo = sampleCounts.getOrNull(lo) ?: 0
        val countHi = sampleCounts.getOrNull(hi) ?: 0
        val interpCount = (countLo + effectiveT * (countHi - countLo)).roundToInt()

        return MmpDensityReadout(
            durationSeconds = resolvedDuration,
            maxWatts = interpMax,
            medianWatts = interpMed,
            sampleCount = interpCount
        )
    }

    private data class DurationBracket(val lo: Int, val hi: Int, val t: Double)

    private fun findLogDurationBracket(clampedDur: Double): DurationBracket {
        if (durationsSec.size == 1) return DurationBracket(0, 0, 0.0)
        var lo = 0
        var hi = durationsSec.lastIndex
        while (hi - lo > 1) {
            val mid = (lo + hi) ushr 1
            if (durationsSec[mid].toDouble() <= clampedDur) lo = mid else hi = mid
        }
        val logLo = ln(durationsSec[lo].toDouble())
        val logHi = ln(durationsSec[hi].toDouble())
        val t = if (logHi > logLo) {
            ((ln(clampedDur) - logLo) / (logHi - logLo)).coerceIn(0.0, 1.0)
        } else {
            0.0
        }
        return DurationBracket(lo, hi, t)
    }

    /**
     * Bilinearly samples the normalized density intensity in `[0f, 1f]` at any `(durationSec, watts)`
     * coordinate in log-duration × linear-power space. Strictly returns `0f` outside the column range
     * or above the interpolated max power envelope so heatmap glow stays beneath the solid MMP curve.
     */
    fun sampleIntensity(durationSec: Double, watts: Double): Float {
        val gridMaxW = maxPowerGridW
        if (!isInsideSampleDomain(durationSec, watts, gridMaxW)) return 0f
        return sampleBilinearWithinEnvelope(durationSec, watts, gridMaxW)
    }

    private fun isInsideSampleDomain(durationSec: Double, watts: Double, gridMaxW: Double): Boolean {
        val basicValid = isAvailable && durationsSec.isNotEmpty() && binCount > 0 && gridMaxW > 0.0
        if (!basicValid) return false
        val finitePositive = durationSec.isFinite() && watts.isFinite() && watts > 0.0 && watts <= gridMaxW
        val firstDur = durationsSec.first().toDouble()
        val lastDur = durationsSec.last().toDouble()
        val inDurationSpan = durationSec >= firstDur - DURATION_RANGE_EPSILON &&
            durationSec <= lastDur + DURATION_RANGE_EPSILON
        return finitePositive && inDurationSpan
    }

    private fun sampleBilinearWithinEnvelope(durationSec: Double, watts: Double, gridMaxW: Double): Float {
        val firstDur = durationsSec.first().toDouble()
        val lastDur = durationsSec.last().toDouble()
        val (lo, hi, tDouble) = findLogDurationBracket(durationSec.coerceIn(firstDur, lastDur))
        val tx = tDouble.toFloat()
        val envelopeMaxW = maxWatts[lo] + tx.toDouble() * (maxWatts[hi] - maxWatts[lo])
        val featherWidth = (gridMaxW / binCount.toDouble()) * ENVELOPE_FEATHER_BIN_FRACTION
        return if (watts > envelopeMaxW + featherWidth) {
            0f
        } else {
            val wLo = if (envelopeMaxW > 0.0) watts * (maxWatts[lo] / envelopeMaxW) else watts
            val wHi = if (envelopeMaxW > 0.0) watts * (maxWatts[hi] / envelopeMaxW) else watts
            val vLo = sampleColumnAtWatts(normalizedIntensity[lo], wLo, gridMaxW)
            val vHi = sampleColumnAtWatts(normalizedIntensity[hi], wHi, gridMaxW)
            val raw = (vLo + tx * (vHi - vLo)).coerceIn(0f, 1f)
            if (watts > envelopeMaxW) {
                val fade = (1.0 - (watts - envelopeMaxW) / featherWidth).toFloat().coerceIn(0f, 1f)
                raw * fade
            } else {
                raw
            }
        }
    }

    private fun sampleColumnAtWatts(col: FloatArray, targetWatts: Double, gridMaxW: Double): Float {
        if (targetWatts <= 0.0 || targetWatts > gridMaxW) return 0f
        val binCoord = ((targetWatts / gridMaxW) * binCount.toDouble() - HALF_BIN_OFFSET)
            .coerceIn(0.0, (binCount - 1).toDouble())
        val b0 = floor(binCoord).toInt().coerceIn(0, binCount - 1)
        val b1 = ceil(binCoord).toInt().coerceIn(0, binCount - 1)
        val ty = (binCoord - b0.toDouble()).toFloat().coerceIn(0f, 1f)
        return col[b0] + ty * (col[b1] - col[b0])
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MmpDensityGrid) return false
        val metadataMatch = durationsSec == other.durationsSec &&
            powerBinEdgesW == other.powerBinEdgesW &&
            normalizedIntensity.size == other.normalizedIntensity.size &&
            maxWatts == other.maxWatts &&
            medianWatts == other.medianWatts &&
            isAvailable == other.isAvailable &&
            sampleCounts == other.sampleCounts
        if (!metadataMatch) return false
        return normalizedIntensity.indices.all { i ->
            normalizedIntensity[i].contentEquals(other.normalizedIntensity[i])
        }
    }

    override fun hashCode(): Int {
        var result = durationsSec.hashCode()
        result = 31 * result + powerBinEdgesW.hashCode()
        var intensityHash = 1
        for (arr in normalizedIntensity) {
            intensityHash = 31 * intensityHash + arr.contentHashCode()
        }
        result = 31 * result + intensityHash
        result = 31 * result + maxWatts.hashCode()
        result = 31 * result + medianWatts.hashCode()
        result = 31 * result + isAvailable.hashCode()
        result = 31 * result + sampleCounts.hashCode()
        return result
    }

    companion object {
        private const val ANCHOR_SNAP_LOW_FRACTION = 0.03
        private const val ANCHOR_SNAP_HIGH_FRACTION = 0.97
        private const val DURATION_RANGE_EPSILON = 1e-6
        private const val ENVELOPE_FEATHER_BIN_FRACTION = 0.25
        private const val HALF_BIN_OFFSET = 0.5

        val EMPTY = MmpDensityGrid(
            durationsSec = emptyList(),
            powerBinEdgesW = emptyList(),
            normalizedIntensity = emptyList(),
            maxWatts = emptyList(),
            medianWatts = emptyList(),
            isAvailable = false,
            sampleCounts = emptyList()
        )
    }
}

/**
 * Pure-Kotlin Power-Duration Density Calculator (`REQ-REV-024.1`, `ATT-9819`).
 *
 * Threading: Completely stateless with zero Android or UI framework dependencies.
 */
object MmpDensityCalculator {

    const val MIN_DURATION_SEC: Int = 5
    const val MAX_SINGLE_WORKOUT_DURATION_SEC: Int = 3600
    const val DEFAULT_POWER_BIN_COUNT: Int = 40
    const val DEFAULT_TARGET_DURATION_COUNT: Int = 22
    const val MIN_POWER_GRID_CEILING_W: Double = 100.0
    const val MAX_PLAUSIBLE_POWER_WATTS: Double = PowerPhysiologyCalculator.MAX_PLAUSIBLE_POWER_WATTS
    const val DEFAULT_MAX_GAP_SECONDS: Long = PowerPhysiologyCalculator.DEFAULT_MMP_MAX_GAP_SECONDS

    private const val MIN_POWER_BIN_COUNT = 16
    private const val MAX_POWER_BIN_COUNT = 64
    private const val MIN_TARGET_DURATION_COUNT = 8
    private const val MAX_TARGET_DURATION_COUNT = 32
    private const val GRID_CEILING_HEADROOM_FACTOR = 1.02
    private const val HALF_FACTOR = 0.5
    private const val SILVERMAN_COEFF = 1.06
    private const val SILVERMAN_EXPONENT = -0.2
    private const val SILVERMAN_FALLBACK_BIN_MULTIPLIER = 1.15
    private const val SILVERMAN_MIN_BINS = 1.0
    private const val SILVERMAN_MAX_BINS = 2.5

    /** Canonical MMP benchmark anchor durations always included when covered by ride duration. */
    @JvmField
    val ANCHOR_DURATIONS_SEC: IntArray = intArrayOf(5, 60, 300, 1200)

    /** Light 3-tap vertical Gaussian smoothing weights (sum = 1.0) preserving narrow & bimodal bands. */
    private val VERTICAL_SMOOTH_KERNEL = floatArrayOf(0.20f, 0.60f, 0.20f)

    private data class SegmentStats(
        val maxSegmentLen: Int,
        val totalSamples: Int,
        val totalPositiveSamples: Int
    )

    private data class MaxScanResult(
        val colMaxRaw: DoubleArray,
        val overallMaxWatts: Double
    )

    /**
     * Computes a 2D power-duration rolling-window density grid from a single workout's 1-Hz power stream.
     */
    @JvmOverloads
    @Suppress("LongParameterList")
    fun computeSingleWorkoutDensity(
        powerSamplesWatts: List<Double?>,
        timestampsSec: List<Long?> = emptyList(),
        binCount: Int = DEFAULT_POWER_BIN_COUNT,
        targetDurationCount: Int = DEFAULT_TARGET_DURATION_COUNT,
        maxDurationCapSec: Int = MAX_SINGLE_WORKOUT_DURATION_SEC,
        explicitMaxPowerW: Double? = null,
        maxGapSec: Long = DEFAULT_MAX_GAP_SECONDS
    ): MmpDensityGrid {
        if (powerSamplesWatts.size < MIN_DURATION_SEC) return MmpDensityGrid.EMPTY

        val safeBinCount = binCount.coerceIn(MIN_POWER_BIN_COUNT, MAX_POWER_BIN_COUNT)
        val segments = buildContiguousSegments(powerSamplesWatts, timestampsSec, maxGapSec)
        val stats = summarizeSegments(segments)
        return if (stats.maxSegmentLen < MIN_DURATION_SEC || stats.totalPositiveSamples == 0) {
            MmpDensityGrid.EMPTY
        } else {
            buildSingleWorkoutGridFromSegments(
                segments = segments,
                stats = stats,
                safeBinCount = safeBinCount,
                targetDurationCount = targetDurationCount,
                maxDurationCapSec = maxDurationCapSec,
                explicitMaxPowerW = explicitMaxPowerW
            )
        }
    }

    @Suppress("LongParameterList")
    private fun buildSingleWorkoutGridFromSegments(
        segments: List<ContiguousSegment>,
        stats: SegmentStats,
        safeBinCount: Int,
        targetDurationCount: Int,
        maxDurationCapSec: Int,
        explicitMaxPowerW: Double?
    ): MmpDensityGrid {
        val effectiveMaxDur = min(stats.maxSegmentLen, maxDurationCapSec.coerceAtLeast(MIN_DURATION_SEC))
        val candidateDurations = buildLogSpacedDurations(
            minSec = MIN_DURATION_SEC,
            maxSec = effectiveMaxDur,
            targetCount = targetDurationCount.coerceIn(MIN_TARGET_DURATION_COUNT, MAX_TARGET_DURATION_COUNT)
        )
        val scan = scanMaxPowerPerDuration(segments, candidateDurations)
        return if (scan.overallMaxWatts <= 0.0 || !scan.overallMaxWatts.isFinite()) {
            MmpDensityGrid.EMPTY
        } else {
            val gridMaxW = explicitMaxPowerW
                ?.takeIf { it.isFinite() && it >= scan.overallMaxWatts && it > 0.0 }
                ?: max(scan.overallMaxWatts * GRID_CEILING_HEADROOM_FACTOR, MIN_POWER_GRID_CEILING_W)
            assembleSingleWorkoutGrid(
                segments = segments,
                candidateDurations = candidateDurations,
                colMaxRaw = scan.colMaxRaw,
                gridMaxW = gridMaxW,
                safeBinCount = safeBinCount,
                totalSamples = stats.totalSamples
            )
        }
    }

    private fun summarizeSegments(segments: List<ContiguousSegment>): SegmentStats {
        var maxSegmentLen = 0
        var totalSamples = 0
        var totalPositiveSamples = 0
        for (seg in segments) {
            val len = seg.values.size
            if (len > maxSegmentLen) maxSegmentLen = len
            totalSamples += len
            totalPositiveSamples += seg.posPrefix[len]
        }
        return SegmentStats(maxSegmentLen, totalSamples, totalPositiveSamples)
    }

    private fun scanMaxPowerPerDuration(
        segments: List<ContiguousSegment>,
        candidateDurations: List<Int>
    ): MaxScanResult {
        val colMaxRaw = DoubleArray(candidateDurations.size)
        var overallMaxWatts = 0.0
        for (dIdx in candidateDurations.indices) {
            val best = findMaxWindowMeanForDuration(segments, candidateDurations[dIdx])
            colMaxRaw[dIdx] = best
            if (best > overallMaxWatts) overallMaxWatts = best
        }
        return MaxScanResult(colMaxRaw, overallMaxWatts)
    }

    private fun findMaxWindowMeanForDuration(segments: List<ContiguousSegment>, durationSec: Int): Double {
        val invD = 1.0 / durationSec.toDouble()
        var best = 0.0
        for (seg in segments) {
            val len = seg.values.size
            if (len < durationSec) continue
            val sumP = seg.sumPrefix
            val posP = seg.posPrefix
            for (end in durationSec..len) {
                val start = end - durationSec
                if (posP[end] - posP[start] <= 0) continue
                val mean = (sumP[end] - sumP[start]) * invD
                if (mean > best && mean <= MAX_PLAUSIBLE_POWER_WATTS) {
                    best = mean
                }
            }
        }
        return best
    }

    @Suppress("LongParameterList")
    private fun assembleSingleWorkoutGrid(
        segments: List<ContiguousSegment>,
        candidateDurations: List<Int>,
        colMaxRaw: DoubleArray,
        gridMaxW: Double,
        safeBinCount: Int,
        totalSamples: Int
    ): MmpDensityGrid {
        val binEdges = buildUniformBinEdges(gridMaxW, safeBinCount)
        val binScale = safeBinCount.toDouble() / gridMaxW
        val positiveMeansBuf = DoubleArray(totalSamples)
        val rawCounts = FloatArray(safeBinCount)
        val smoothed = FloatArray(safeBinCount)

        val validDurations = ArrayList<Int>(candidateDurations.size)
        val intensityCols = ArrayList<FloatArray>(candidateDurations.size)
        val maxList = ArrayList<Double>(candidateDurations.size)
        val medianList = ArrayList<Double>(candidateDurations.size)
        val countList = ArrayList<Int>(candidateDurations.size)

        for (dIdx in candidateDurations.indices) {
            val col = computeSingleDurationColumn(
                segments = segments,
                durationSec = candidateDurations[dIdx],
                colMax = colMaxRaw[dIdx],
                binScale = binScale,
                safeBinCount = safeBinCount,
                positiveMeansBuf = positiveMeansBuf,
                rawCounts = rawCounts,
                smoothed = smoothed
            ) ?: continue
            validDurations.add(candidateDurations[dIdx])
            intensityCols.add(col.normalizedIntensity)
            maxList.add(col.maxWatts)
            medianList.add(col.medianWatts)
            countList.add(col.sampleCount)
        }

        if (validDurations.isEmpty()) return MmpDensityGrid.EMPTY
        return MmpDensityGrid(
            durationsSec = validDurations,
            powerBinEdgesW = binEdges,
            normalizedIntensity = intensityCols,
            maxWatts = maxList,
            medianWatts = medianList,
            isAvailable = true,
            sampleCounts = countList
        )
    }

    @Suppress("LongParameterList")
    private fun computeSingleDurationColumn(
        segments: List<ContiguousSegment>,
        durationSec: Int,
        colMax: Double,
        binScale: Double,
        safeBinCount: Int,
        positiveMeansBuf: DoubleArray,
        rawCounts: FloatArray,
        smoothed: FloatArray
    ): MmpColumnDensityResult? {
        if (colMax <= 0.0) return null
        val count = binRollingWindows(segments, durationSec, binScale, safeBinCount, positiveMeansBuf, rawCounts)
        val normalized = if (count > 0) {
            smoothAndNormalizeColumn(rawCounts, smoothed, colMax, binScale, safeBinCount)
        } else {
            null
        }
        return normalized?.let {
            MmpColumnDensityResult(
                normalizedIntensity = it,
                maxWatts = colMax,
                medianWatts = computeExactMedianInPlace(positiveMeansBuf, count),
                sampleCount = count,
                isAvailable = true
            )
        }
    }

    @Suppress("LongParameterList")
    private fun binRollingWindows(
        segments: List<ContiguousSegment>,
        durationSec: Int,
        binScale: Double,
        safeBinCount: Int,
        positiveMeansBuf: DoubleArray,
        rawCounts: FloatArray
    ): Int {
        val invD = 1.0 / durationSec.toDouble()
        rawCounts.fill(0f)
        var count = 0
        for (seg in segments) {
            if (seg.values.size >= durationSec) {
                count = binSegmentRollingWindows(
                    seg = seg,
                    durationSec = durationSec,
                    invD = invD,
                    binScale = binScale,
                    safeBinCount = safeBinCount,
                    positiveMeansBuf = positiveMeansBuf,
                    rawCounts = rawCounts,
                    startCount = count
                )
            }
        }
        return count
    }

    @Suppress("LongParameterList")
    private fun binSegmentRollingWindows(
        seg: ContiguousSegment,
        durationSec: Int,
        invD: Double,
        binScale: Double,
        safeBinCount: Int,
        positiveMeansBuf: DoubleArray,
        rawCounts: FloatArray,
        startCount: Int
    ): Int {
        var count = startCount
        val sumP = seg.sumPrefix
        val posP = seg.posPrefix
        for (end in durationSec..seg.values.size) {
            val start = end - durationSec
            if (posP[end] - posP[start] <= 0) continue
            val mean = (sumP[end] - sumP[start]) * invD
            if (mean > 0.0 && mean <= MAX_PLAUSIBLE_POWER_WATTS) {
                positiveMeansBuf[count++] = mean
                val binIdx = (mean * binScale).toInt().coerceIn(0, safeBinCount - 1)
                rawCounts[binIdx] += 1f
            }
        }
        return count
    }

    private fun smoothAndNormalizeColumn(
        rawCounts: FloatArray,
        smoothed: FloatArray,
        colMax: Double,
        binScale: Double,
        safeBinCount: Int
    ): FloatArray? {
        val maxAllowedBin = (colMax * binScale).toInt().coerceIn(0, safeBinCount - 1)
        var peakSmoothed = 0f
        for (b in 0 until safeBinCount) {
            if (b > maxAllowedBin) {
                smoothed[b] = 0f
                continue
            }
            val leftVal = if (b > 0) rawCounts[b - 1] else rawCounts[b]
            val centerVal = rawCounts[b]
            val rightVal = if (b + 1 <= maxAllowedBin) rawCounts[b + 1] else 0f
            val valSmoothed = VERTICAL_SMOOTH_KERNEL[0] * leftVal +
                VERTICAL_SMOOTH_KERNEL[1] * centerVal +
                VERTICAL_SMOOTH_KERNEL[2] * rightVal
            smoothed[b] = valSmoothed
            if (valSmoothed > peakSmoothed) peakSmoothed = valSmoothed
        }
        if (peakSmoothed <= 0f) return null

        val normalized = FloatArray(safeBinCount)
        val invPeak = 1f / peakSmoothed
        for (b in 0 until safeBinCount) {
            normalized[b] = (smoothed[b] * invPeak).coerceIn(0f, 1f)
        }
        return normalized
    }

    private data class FilteredSampleStats(
        val valid: DoubleArray,
        val count: Int,
        val maxW: Double,
        val sum: Double
    )

    /**
     * Shared column-density / Gaussian KDE helper for discrete power sample lists (e.g., longitudinal
     * per-workout peaks in Fitness & Physiology `ATT-9821`).
     */
    @JvmOverloads
    fun computeColumnDensityFromSamples(
        samplesWatts: List<Double>,
        powerBinEdgesW: List<Double>,
        minSampleCount: Int = 1,
        gaussianBandwidthBins: Double = 0.0
    ): MmpColumnDensityResult {
        val binCount = (powerBinEdgesW.size - 1).coerceAtLeast(0)
        if (binCount == 0 || samplesWatts.isEmpty()) {
            return MmpColumnDensityResult(FloatArray(binCount), 0.0, 0.0, 0, false)
        }

        val stats = filterPlausibleSamples(samplesWatts)
        val binWidth = (powerBinEdgesW.last() - powerBinEdgesW.first()) / binCount.toDouble()
        val hasEnoughSamples = stats.count >= minSampleCount.coerceAtLeast(1) && stats.maxW > 0.0
        val density = if (hasEnoughSamples && binWidth.isFinite() && binWidth > 0.0) {
            val bandwidthW = resolveKdeBandwidth(stats, binWidth, gaussianBandwidthBins)
            evaluateGaussianKdeColumn(stats, powerBinEdgesW, binCount, binWidth, bandwidthW)
        } else {
            null
        }
        return if (density == null) {
            MmpColumnDensityResult(FloatArray(binCount), stats.maxW, 0.0, stats.count, false)
        } else {
            MmpColumnDensityResult(
                normalizedIntensity = density,
                maxWatts = stats.maxW,
                medianWatts = computeExactMedianInPlace(stats.valid, stats.count),
                sampleCount = stats.count,
                isAvailable = true
            )
        }
    }

    private fun filterPlausibleSamples(samplesWatts: List<Double>): FilteredSampleStats {
        val valid = DoubleArray(samplesWatts.size)
        var count = 0
        var maxW = 0.0
        var sum = 0.0
        for (raw in samplesWatts) {
            if (raw.isFinite() && raw > 0.0 && raw <= MAX_PLAUSIBLE_POWER_WATTS) {
                valid[count++] = raw
                sum += raw
                if (raw > maxW) maxW = raw
            }
        }
        return FilteredSampleStats(valid, count, maxW, sum)
    }

    private fun resolveKdeBandwidth(
        stats: FilteredSampleStats,
        binWidth: Double,
        gaussianBandwidthBins: Double
    ): Double {
        if (gaussianBandwidthBins > 0.0 && gaussianBandwidthBins.isFinite()) {
            return gaussianBandwidthBins * binWidth
        }
        val mean = stats.sum / stats.count.toDouble()
        var sumSq = 0.0
        for (i in 0 until stats.count) {
            val diff = stats.valid[i] - mean
            sumSq += diff * diff
        }
        val stdDev = if (stats.count > 1) sqrt(sumSq / (stats.count - 1).toDouble()) else 0.0
        val silverman = if (stdDev > 0.0) {
            SILVERMAN_COEFF * stdDev * Math.pow(stats.count.toDouble(), SILVERMAN_EXPONENT)
        } else {
            binWidth * SILVERMAN_FALLBACK_BIN_MULTIPLIER
        }
        return silverman.coerceIn(binWidth * SILVERMAN_MIN_BINS, binWidth * SILVERMAN_MAX_BINS)
    }

    private fun evaluateGaussianKdeColumn(
        stats: FilteredSampleStats,
        powerBinEdgesW: List<Double>,
        binCount: Int,
        binWidth: Double,
        bandwidthW: Double
    ): FloatArray? {
        val invTwoH2 = 1.0 / (2.0 * bandwidthW * bandwidthW)
        val density = FloatArray(binCount)
        var peak = 0f
        for (b in 0 until binCount) {
            val centerW = HALF_FACTOR * (powerBinEdgesW[b] + powerBinEdgesW[b + 1])
            if (centerW > stats.maxW + binWidth * HALF_FACTOR) {
                density[b] = 0f
                continue
            }
            var acc = 0.0
            for (i in 0 until stats.count) {
                val delta = centerW - stats.valid[i]
                acc += exp(-delta * delta * invTwoH2)
            }
            val v = acc.toFloat()
            density[b] = v
            if (v > peak) peak = v
        }
        if (peak <= 0f) return null
        val invPeak = 1f / peak
        for (b in 0 until binCount) {
            density[b] = (density[b] * invPeak).coerceIn(0f, 1f)
        }
        return density
    }

    /**
     * Convenience grid builder assembling a multi-duration [MmpDensityGrid] from discrete per-duration
     * sample lists via [computeColumnDensityFromSamples] (designed for `ATT-9821` longitudinal peak density).
     */
    @JvmOverloads
    fun computeGridFromDurationSamples(
        samplesByDurationSec: Map<Int, List<Double>>,
        binCount: Int = DEFAULT_POWER_BIN_COUNT,
        minSamplesPerColumn: Int = 3,
        explicitMaxPowerW: Double? = null,
        gaussianBandwidthBins: Double = 0.0
    ): MmpDensityGrid {
        val safeBinCount = binCount.coerceIn(MIN_POWER_BIN_COUNT, MAX_POWER_BIN_COUNT)
        val sortedEntries = samplesByDurationSec.entries
            .filter { it.key > 0 && it.value.isNotEmpty() }
            .sortedBy { it.key }
        val maxObserved = findMaxObservedPlausiblePower(sortedEntries)
        if (maxObserved <= 0.0) return MmpDensityGrid.EMPTY

        val gridMaxW = explicitMaxPowerW
            ?.takeIf { it.isFinite() && it >= maxObserved && it > 0.0 }
            ?: max(maxObserved * GRID_CEILING_HEADROOM_FACTOR, MIN_POWER_GRID_CEILING_W)
        val binEdges = buildUniformBinEdges(gridMaxW, safeBinCount)

        val durations = ArrayList<Int>(sortedEntries.size)
        val intensities = ArrayList<FloatArray>(sortedEntries.size)
        val maxList = ArrayList<Double>(sortedEntries.size)
        val medianList = ArrayList<Double>(sortedEntries.size)
        val countList = ArrayList<Int>(sortedEntries.size)

        for ((durationSec, samples) in sortedEntries) {
            val col = computeColumnDensityFromSamples(
                samplesWatts = samples,
                powerBinEdgesW = binEdges,
                minSampleCount = minSamplesPerColumn,
                gaussianBandwidthBins = gaussianBandwidthBins
            )
            if (col.isAvailable) {
                durations.add(durationSec)
                intensities.add(col.normalizedIntensity)
                maxList.add(col.maxWatts)
                medianList.add(col.medianWatts)
                countList.add(col.sampleCount)
            }
        }

        return if (durations.isEmpty()) {
            MmpDensityGrid.EMPTY
        } else {
            MmpDensityGrid(
                durationsSec = durations,
                powerBinEdgesW = binEdges,
                normalizedIntensity = intensities,
                maxWatts = maxList,
                medianWatts = medianList,
                isAvailable = true,
                sampleCounts = countList
            )
        }
    }

    private fun findMaxObservedPlausiblePower(sortedEntries: List<Map.Entry<Int, List<Double>>>): Double {
        var maxObserved = 0.0
        for ((_, samples) in sortedEntries) {
            for (w in samples) {
                if (w.isFinite() && w > maxObserved && w <= MAX_PLAUSIBLE_POWER_WATTS) {
                    maxObserved = w
                }
            }
        }
        return maxObserved
    }

    /**
     * Generates sorted unique log-spaced duration columns spanning `[minSec..maxSec]`,
     * always including all covered canonical anchor points (`5s`, `1m`, `5m`, `20m`).
     */
    fun buildLogSpacedDurations(
        minSec: Int,
        maxSec: Int,
        targetCount: Int = DEFAULT_TARGET_DURATION_COUNT
    ): List<Int> {
        val safeMin = minSec.coerceAtLeast(1)
        val safeMax = maxSec.coerceAtLeast(safeMin)
        if (safeMax == safeMin) return listOf(safeMin)

        val set = LinkedHashSet<Int>(targetCount + ANCHOR_DURATIONS_SEC.size + 2)
        set.add(safeMin)
        set.add(safeMax)
        for (anchor in ANCHOR_DURATIONS_SEC) {
            if (anchor in safeMin..safeMax) {
                set.add(anchor)
            }
        }

        val logMin = ln(safeMin.toDouble())
        val logMax = ln(safeMax.toDouble())
        val steps = (targetCount - 1).coerceAtLeast(1)
        for (i in 0..steps) {
            val frac = i.toDouble() / steps.toDouble()
            val sec = exp(logMin + frac * (logMax - logMin)).roundToInt().coerceIn(safeMin, safeMax)
            set.add(sec)
        }
        return set.sorted()
    }

    /**
     * Builds `binCount + 1` uniform power bin boundary edges covering `[0.0, maxPowerW]`.
     */
    fun buildUniformBinEdges(maxPowerW: Double, binCount: Int): List<Double> {
        val safeMax = if (maxPowerW.isFinite() && maxPowerW > 0.0) maxPowerW else MIN_POWER_GRID_CEILING_W
        val safeBins = binCount.coerceAtLeast(1)
        val step = safeMax / safeBins.toDouble()
        return List(safeBins + 1) { idx -> if (idx == safeBins) safeMax else idx * step }
    }

    private class ContiguousSegment(
        val values: DoubleArray,
        val sumPrefix: DoubleArray,
        val posPrefix: IntArray
    )

    private fun sanitizePlausiblePower(raw: Double?): Double =
        if (raw != null && raw.isFinite() && raw in 0.0..MAX_PLAUSIBLE_POWER_WATTS) raw else 0.0

    private fun buildSegmentFromValues(valuesList: List<Double>): ContiguousSegment {
        val m = valuesList.size
        val values = DoubleArray(m)
        val sumPrefix = DoubleArray(m + 1)
        val posPrefix = IntArray(m + 1)
        for (k in 0 until m) {
            val v = valuesList[k]
            values[k] = v
            sumPrefix[k + 1] = sumPrefix[k] + v
            posPrefix[k + 1] = posPrefix[k] + if (v > 0.0) 1 else 0
        }
        return ContiguousSegment(values, sumPrefix, posPrefix)
    }

    private fun buildContiguousSegments(
        powerSamplesWatts: List<Double?>,
        timestampsSec: List<Long?>,
        maxGapSec: Long
    ): List<ContiguousSegment> {
        val n = powerSamplesWatts.size
        val useTimestamps = timestampsSec.size == n && maxGapSec > 0L && timestampsSec.count { it != null } >= 2
        if (!useTimestamps) {
            return listOf(buildFixedRateSegment(powerSamplesWatts))
        }

        val segments = ArrayList<ContiguousSegment>()
        val curValues = ArrayList<Double>()
        var prevTs: Long? = null

        fun flush() {
            if (curValues.size >= MIN_DURATION_SEC) {
                segments.add(buildSegmentFromValues(curValues))
            }
            curValues.clear()
            prevTs = null
        }

        for (i in 0 until n) {
            val ts = timestampsSec[i]
            val valid = sanitizePlausiblePower(powerSamplesWatts[i])
            if (ts == null) {
                flush()
                continue
            }
            prevTs = appendTimestampedSample(ts, valid, prevTs, maxGapSec, curValues, ::flush)
        }
        flush()
        return segments
    }

    private fun buildFixedRateSegment(powerSamplesWatts: List<Double?>): ContiguousSegment {
        val n = powerSamplesWatts.size
        val values = DoubleArray(n)
        val sumPrefix = DoubleArray(n + 1)
        val posPrefix = IntArray(n + 1)
        for (i in 0 until n) {
            val valid = sanitizePlausiblePower(powerSamplesWatts[i])
            values[i] = valid
            sumPrefix[i + 1] = sumPrefix[i] + valid
            posPrefix[i + 1] = posPrefix[i] + if (valid > 0.0) 1 else 0
        }
        return ContiguousSegment(values, sumPrefix, posPrefix)
    }

    @Suppress("LongParameterList")
    private fun appendTimestampedSample(
        ts: Long,
        valid: Double,
        prevTs: Long?,
        maxGapSec: Long,
        curValues: ArrayList<Double>,
        flush: () -> Unit
    ): Long {
        if (prevTs != null) {
            val dt = ts - prevTs
            if (dt == 0L) {
                if (curValues.isNotEmpty() && valid > curValues[curValues.lastIndex]) {
                    curValues[curValues.lastIndex] = valid
                }
                return prevTs
            }
            if (dt < 0L || dt > maxGapSec) {
                flush()
            } else if (dt > 1L) {
                for (step in 1 until dt.toInt()) {
                    curValues.add(valid)
                }
            }
        }
        curValues.add(valid)
        return ts
    }

    /**
     * Exact O(N) linear-time median over `array[0 until size]` via iterative 3-way Quickselect.
     * Mutates the prefix `array[0 until size]` in place with zero heap allocations.
     */
    internal fun computeExactMedianInPlace(array: DoubleArray, size: Int): Double = when {
        size <= 0 -> 0.0
        size == 1 -> array[0]
        else -> {
            val mid = size / 2
            val upper = quickSelectInPlace(array, 0, size - 1, mid)
            if (size % 2 == 1) upper else HALF_FACTOR * (maxInPrefix(array, mid) + upper)
        }
    }

    private fun maxInPrefix(array: DoubleArray, exclusiveEnd: Int): Double {
        var maxVal = array[0]
        for (i in 1 until exclusiveEnd) {
            if (array[i] > maxVal) maxVal = array[i]
        }
        return maxVal
    }

    /**
     * Iterative 3-way Dutch National Flag Quickselect (handles heavy duplicate plateaus like steady
     * 200 W rides in strict O(N) without quadratic worst-case degradation).
     */
    private fun quickSelectInPlace(arr: DoubleArray, startIdx: Int, endIdx: Int, k: Int): Double {
        var left = startIdx
        var right = endIdx
        while (left < right) {
            val mid = (left + right) ushr 1
            // Median-of-three pivot selection
            val pivot = medianOfThree(arr[left], arr[mid], arr[right])
            var lt = left
            var i = left
            var gt = right
            while (i <= gt) {
                val v = arr[i]
                when {
                    v < pivot -> {
                        arr[i] = arr[lt]
                        arr[lt] = v
                        lt++
                        i++
                    }
                    v > pivot -> {
                        arr[i] = arr[gt]
                        arr[gt] = v
                        gt--
                    }
                    else -> i++
                }
            }
            when {
                k < lt -> right = lt - 1
                k > gt -> left = gt + 1
                else -> return pivot
            }
        }
        return arr[left]
    }

    private fun medianOfThree(a: Double, b: Double, c: Double): Double = when {
        (a <= b && b <= c) || (c <= b && b <= a) -> b
        (b <= a && a <= c) || (c <= a && a <= b) -> a
        else -> c
    }
}
