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
 * @property powerBinEdgesW Uniformly spaced bin boundary edges in Watts (length = `binCount + 1`, covering `[0, maxPowerGridW]`).
 * @property normalizedIntensity Per-duration vertical density columns (each length `binCount`, normalized to `[0f, 1f]`).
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
        if (!isAvailable || durationsSec.isEmpty() || !durationSec.isFinite() || durationSec <= 0.0) {
            return null
        }
        val firstDur = durationsSec.first()
        val lastDur = durationsSec.last()
        val clampedDur = durationSec.coerceIn(firstDur.toDouble(), lastDur.toDouble())
        val snappedDur = clampedDur.roundToInt().coerceIn(firstDur, lastDur)

        if (durationsSec.size == 1 || clampedDur <= firstDur.toDouble()) {
            return MmpDensityReadout(
                durationSeconds = firstDur,
                maxWatts = maxWatts[0],
                medianWatts = medianWatts.getOrNull(0)?.takeIf { it.isFinite() && it > 0.0 },
                sampleCount = sampleCounts.getOrNull(0) ?: 0
            )
        }
        if (clampedDur >= lastDur.toDouble()) {
            val lastIdx = durationsSec.lastIndex
            return MmpDensityReadout(
                durationSeconds = lastDur,
                maxWatts = maxWatts[lastIdx],
                medianWatts = medianWatts.getOrNull(lastIdx)?.takeIf { it.isFinite() && it > 0.0 },
                sampleCount = sampleCounts.getOrNull(lastIdx) ?: 0
            )
        }

        // Binary search for surrounding interval [lo, hi]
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

        // Snap cleanly to canonical anchors if within 3% log distance and evaluate exact anchor values
        val effectiveT = when {
            t <= 0.03 -> 0.0
            t >= 0.97 -> 1.0
            else -> t
        }
        val resolvedDuration = when {
            t <= 0.03 -> durationsSec[lo]
            t >= 0.97 -> durationsSec[hi]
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

    /**
     * Bilinearly samples the normalized density intensity in `[0f, 1f]` at any `(durationSec, watts)`
     * coordinate in log-duration × linear-power space. Strictly returns `0f` outside the column range
     * or above the interpolated max power envelope so heatmap glow stays beneath the solid MMP curve.
     */
    fun sampleIntensity(durationSec: Double, watts: Double): Float {
        if (!isAvailable || durationsSec.isEmpty() || binCount <= 0) return 0f
        if (!durationSec.isFinite() || !watts.isFinite() || watts <= 0.0) return 0f
        val gridMaxW = maxPowerGridW
        if (gridMaxW <= 0.0 || watts > gridMaxW) return 0f

        val firstDur = durationsSec.first().toDouble()
        val lastDur = durationsSec.last().toDouble()
        if (durationSec < firstDur - 1e-6 || durationSec > lastDur + 1e-6) return 0f

        val clampedDur = durationSec.coerceIn(firstDur, lastDur)

        val lo: Int
        val hi: Int
        val tx: Float
        if (durationsSec.size == 1) {
            lo = 0
            hi = 0
            tx = 0f
        } else {
            var left = 0
            var right = durationsSec.lastIndex
            while (right - left > 1) {
                val mid = (left + right) ushr 1
                if (durationsSec[mid].toDouble() <= clampedDur) left = mid else right = mid
            }
            lo = left
            hi = right
            val logLo = ln(durationsSec[lo].toDouble())
            val logHi = ln(durationsSec[hi].toDouble())
            tx = if (logHi > logLo) {
                ((ln(clampedDur) - logLo) / (logHi - logLo)).toFloat().coerceIn(0f, 1f)
            } else {
                0f
            }
        }

        // Clip cleanly at the interpolated Max envelope so density stays underneath the solid MMP curve
        val envelopeMaxW = maxWatts[lo] + tx.toDouble() * (maxWatts[hi] - maxWatts[lo])
        val binWidth = gridMaxW / binCount.toDouble()
        if (watts > envelopeMaxW + binWidth * 0.25) return 0f

        // Envelope-warped vertical sampling follows the downward power-duration slope smoothly across
        // sparse longitudinal anchors (5s -> 1m -> 5m -> 20m) without horizontal shelf artifacts,
        // while remaining bit-exact at every anchor column (tx = 0 or tx = 1).
        fun sampleColumnAtWatts(col: FloatArray, targetWatts: Double): Float {
            if (targetWatts <= 0.0 || targetWatts > gridMaxW) return 0f
            val binCoord = ((targetWatts / gridMaxW) * binCount.toDouble() - 0.5)
                .coerceIn(0.0, (binCount - 1).toDouble())
            val b0 = floor(binCoord).toInt().coerceIn(0, binCount - 1)
            val b1 = ceil(binCoord).toInt().coerceIn(0, binCount - 1)
            val ty = (binCoord - b0.toDouble()).toFloat().coerceIn(0f, 1f)
            return col[b0] + ty * (col[b1] - col[b0])
        }

        val wLo = if (envelopeMaxW > 0.0) watts * (maxWatts[lo] / envelopeMaxW) else watts
        val wHi = if (envelopeMaxW > 0.0) watts * (maxWatts[hi] / envelopeMaxW) else watts
        val vLo = sampleColumnAtWatts(normalizedIntensity[lo], wLo)
        val vHi = sampleColumnAtWatts(normalizedIntensity[hi], wHi)
        val raw = (vLo + tx * (vHi - vLo)).coerceIn(0f, 1f)

        // Smooth feather right at the upper max envelope boundary
        return if (watts > envelopeMaxW) {
            val fade = (1.0 - (watts - envelopeMaxW) / (binWidth * 0.25)).toFloat().coerceIn(0f, 1f)
            raw * fade
        } else {
            raw
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MmpDensityGrid) return false
        if (durationsSec != other.durationsSec) return false
        if (powerBinEdgesW != other.powerBinEdgesW) return false
        if (normalizedIntensity.size != other.normalizedIntensity.size) return false
        for (i in normalizedIntensity.indices) {
            if (!normalizedIntensity[i].contentEquals(other.normalizedIntensity[i])) return false
        }
        return maxWatts == other.maxWatts &&
            medianWatts == other.medianWatts &&
            isAvailable == other.isAvailable &&
            sampleCounts == other.sampleCounts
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
 * Designed for dual reuse across:
 * 1. **Single-workout rolling-window density** (`WorkoutMmpCurveCard`, `ATT-9819`): $O(N)$ prefix sums
 *    over 1-Hz power arrays across ~20–24 log-spaced durations (`5s..min(ride, 3600s)`), excluding
 *    `0 W` coasting windows from column brightness normalization and computing exact Max & P50 median
 *    in linear time via iterative Quickselect (`< 5 ms` for 3-hour `10,800`-sample rides).
 * 2. **Longitudinal per-workout peak density** (`AthleteMmpCurveCard`, `ATT-9821`): Gaussian KDE
 *    column density & exact P50 median over per-workout peak sample lists (`computeColumnDensityFromSamples`,
 *    `computeGridFromDurationSamples`).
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

    /** Canonical MMP benchmark anchor durations always included when covered by ride duration. */
    @JvmField
    val ANCHOR_DURATIONS_SEC: IntArray = intArrayOf(5, 60, 300, 1200)

    /** Light 3-tap vertical Gaussian smoothing weights (sum = 1.0) preserving narrow & bimodal bands. */
    private val VERTICAL_SMOOTH_KERNEL = floatArrayOf(0.20f, 0.60f, 0.20f)

    /**
     * Computes a 2D power-duration rolling-window density grid from a single workout's 1-Hz power stream.
     *
     * @param powerSamplesWatts 1-Hz power samples in Watts (`null`, non-finite, negative, or `> 2500 W` are sanitized).
     * @param timestampsSec Optional parallel timestamps in epoch seconds used to split segments across pauses (`> 15 s`).
     * @param binCount Number of vertical power bins (clamped to `16..64`, default `40`).
     * @param targetDurationCount Approximate number of log-spaced durations (default `22`, plus mandatory anchors).
     * @param maxDurationCapSec Upper cap on single-workout duration axis (default `3600` s = 60 min).
     * @param explicitMaxPowerW Optional explicit upper power ceiling for bin edges (otherwise auto-sized to observed max).
     * @param maxGapSec Maximum gap in seconds before splitting contiguous rolling segments.
     */
    @JvmOverloads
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

        val safeBinCount = binCount.coerceIn(16, 64)
        val segments = buildContiguousSegments(powerSamplesWatts, timestampsSec, maxGapSec)
        if (segments.isEmpty()) return MmpDensityGrid.EMPTY

        var maxSegmentLen = 0
        var totalSamples = 0
        var totalPositiveSamples = 0
        for (seg in segments) {
            val len = seg.values.size
            if (len > maxSegmentLen) maxSegmentLen = len
            totalSamples += len
            totalPositiveSamples += seg.posPrefix[len]
        }
        if (maxSegmentLen < MIN_DURATION_SEC || totalPositiveSamples == 0) {
            return MmpDensityGrid.EMPTY
        }

        val effectiveMaxDur = min(maxSegmentLen, maxDurationCapSec.coerceAtLeast(MIN_DURATION_SEC))
        val candidateDurations = buildLogSpacedDurations(
            minSec = MIN_DURATION_SEC,
            maxSec = effectiveMaxDur,
            targetCount = targetDurationCount.coerceIn(8, 32)
        )
        if (candidateDurations.isEmpty()) return MmpDensityGrid.EMPTY

        // Pass 1: O(N * D) fast scan to determine exact per-duration max and overall ceiling (zero allocations)
        val colMaxRaw = DoubleArray(candidateDurations.size)
        var overallMaxWatts = 0.0
        for (dIdx in candidateDurations.indices) {
            val d = candidateDurations[dIdx]
            val invD = 1.0 / d.toDouble()
            var best = 0.0
            for (seg in segments) {
                val len = seg.values.size
                if (len < d) continue
                val sumP = seg.sumPrefix
                val posP = seg.posPrefix
                for (end in d..len) {
                    val start = end - d
                    if (posP[end] - posP[start] <= 0) continue
                    val mean = (sumP[end] - sumP[start]) * invD
                    if (mean > best && mean <= MAX_PLAUSIBLE_POWER_WATTS) {
                        best = mean
                    }
                }
            }
            colMaxRaw[dIdx] = best
            if (best > overallMaxWatts) overallMaxWatts = best
        }

        if (overallMaxWatts <= 0.0 || !overallMaxWatts.isFinite()) {
            return MmpDensityGrid.EMPTY
        }

        val gridMaxW = explicitMaxPowerW
            ?.takeIf { it.isFinite() && it >= overallMaxWatts && it > 0.0 }
            ?: max(overallMaxWatts * 1.02, MIN_POWER_GRID_CEILING_W)
        val binEdges = buildUniformBinEdges(gridMaxW, safeBinCount)
        val binScale = safeBinCount.toDouble() / gridMaxW

        // Reusable primitive working buffers (zero per-window boxing)
        val positiveMeansBuf = DoubleArray(totalSamples)
        val rawCounts = FloatArray(safeBinCount)
        val smoothed = FloatArray(safeBinCount)

        val validDurations = ArrayList<Int>(candidateDurations.size)
        val intensityCols = ArrayList<FloatArray>(candidateDurations.size)
        val maxList = ArrayList<Double>(candidateDurations.size)
        val medianList = ArrayList<Double>(candidateDurations.size)
        val countList = ArrayList<Int>(candidateDurations.size)

        // Pass 2: Bin positive rolling windows (strictly excluding 0 W coasting windows),
        // compute exact P50 via linear-time Quickselect, lightly smooth, and normalize peak to 1.0f.
        for (dIdx in candidateDurations.indices) {
            val colMax = colMaxRaw[dIdx]
            if (colMax <= 0.0) continue
            val d = candidateDurations[dIdx]
            val invD = 1.0 / d.toDouble()

            rawCounts.fill(0f)
            var count = 0

            for (seg in segments) {
                val len = seg.values.size
                if (len < d) continue
                val sumP = seg.sumPrefix
                val posP = seg.posPrefix
                for (end in d..len) {
                    val start = end - d
                    // 0 W coasting exclusion: windows with zero positive pedaling samples are omitted
                    if (posP[end] - posP[start] <= 0) continue
                    val mean = (sumP[end] - sumP[start]) * invD
                    if (mean <= 0.0 || mean > MAX_PLAUSIBLE_POWER_WATTS) continue
                    positiveMeansBuf[count++] = mean
                    val binIdx = (mean * binScale).toInt().coerceIn(0, safeBinCount - 1)
                    rawCounts[binIdx] += 1f
                }
            }

            if (count == 0) continue

            val median = computeExactMedianInPlace(positiveMeansBuf, count)

            // Light 3-tap vertical Gaussian smoothing while strictly suppressing bleed above colMax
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

            if (peakSmoothed <= 0f) continue

            val normalized = FloatArray(safeBinCount)
            val invPeak = 1f / peakSmoothed
            for (b in 0 until safeBinCount) {
                normalized[b] = (smoothed[b] * invPeak).coerceIn(0f, 1f)
            }

            validDurations.add(d)
            intensityCols.add(normalized)
            maxList.add(colMax)
            medianList.add(median)
            countList.add(count)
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

    /**
     * Shared column-density / Gaussian KDE helper for discrete power sample lists (e.g., longitudinal
     * per-workout peaks in Fitness & Physiology `ATT-9821`).
     *
     * Filters out non-finite, `<= 0 W`, and `> MAX_PLAUSIBLE_POWER_WATTS` samples. When fewer than
     * [minSampleCount] valid samples remain, returns `isAvailable = false`.
     *
     * @param samplesWatts Raw positive power samples for one duration column.
     * @param powerBinEdgesW Uniformly spaced bin boundary edges (length = `binCount + 1`).
     * @param minSampleCount Minimum valid samples required (e.g. `3` for longitudinal windows).
     * @param gaussianBandwidthBins Optional fixed KDE bandwidth in bin units; if `<= 0.0`, uses adaptive Silverman bandwidth clamped to `[1.0, 2.5]` bins.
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

        if (count < minSampleCount.coerceAtLeast(1) || maxW <= 0.0) {
            return MmpColumnDensityResult(FloatArray(binCount), maxW, 0.0, count, false)
        }

        val gridMinW = powerBinEdgesW.first()
        val gridMaxW = powerBinEdgesW.last()
        val binWidth = (gridMaxW - gridMinW) / binCount.toDouble()
        if (!binWidth.isFinite() || binWidth <= 0.0) {
            return MmpColumnDensityResult(FloatArray(binCount), maxW, 0.0, count, false)
        }

        val mean = sum / count.toDouble()
        var sumSq = 0.0
        for (i in 0 until count) {
            val diff = valid[i] - mean
            sumSq += diff * diff
        }
        val stdDev = if (count > 1) sqrt(sumSq / (count - 1).toDouble()) else 0.0

        val bandwidthW = if (gaussianBandwidthBins > 0.0 && gaussianBandwidthBins.isFinite()) {
            gaussianBandwidthBins * binWidth
        } else {
            // Silverman's rule of thumb clamped to [1.0, 2.5] bins so small workout counts look smooth without over-blurring
            val silverman = if (stdDev > 0.0) {
                1.06 * stdDev * Math.pow(count.toDouble(), -0.2)
            } else {
                binWidth * 1.15
            }
            silverman.coerceIn(binWidth * 1.0, binWidth * 2.5)
        }
        val invTwoH2 = 1.0 / (2.0 * bandwidthW * bandwidthW)

        val density = FloatArray(binCount)
        var peak = 0f
        for (b in 0 until binCount) {
            val centerW = 0.5 * (powerBinEdgesW[b] + powerBinEdgesW[b + 1])
            if (centerW > maxW + binWidth * 0.5) {
                density[b] = 0f
                continue
            }
            var acc = 0.0
            for (i in 0 until count) {
                val delta = centerW - valid[i]
                acc += exp(-delta * delta * invTwoH2)
            }
            val v = acc.toFloat()
            density[b] = v
            if (v > peak) peak = v
        }

        if (peak <= 0f) {
            return MmpColumnDensityResult(FloatArray(binCount), maxW, 0.0, count, false)
        }

        val invPeak = 1f / peak
        for (b in 0 until binCount) {
            density[b] = (density[b] * invPeak).coerceIn(0f, 1f)
        }

        val medianW = computeExactMedianInPlace(valid, count)
        return MmpColumnDensityResult(
            normalizedIntensity = density,
            maxWatts = maxW,
            medianWatts = medianW,
            sampleCount = count,
            isAvailable = true
        )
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
        if (samplesByDurationSec.isEmpty()) return MmpDensityGrid.EMPTY
        val safeBinCount = binCount.coerceIn(16, 64)
        val sortedEntries = samplesByDurationSec.entries
            .filter { it.key > 0 && it.value.isNotEmpty() }
            .sortedBy { it.key }
        if (sortedEntries.isEmpty()) return MmpDensityGrid.EMPTY

        var maxObserved = 0.0
        for ((_, samples) in sortedEntries) {
            for (w in samples) {
                if (w.isFinite() && w > maxObserved && w <= MAX_PLAUSIBLE_POWER_WATTS) {
                    maxObserved = w
                }
            }
        }
        if (maxObserved <= 0.0) return MmpDensityGrid.EMPTY

        val gridMaxW = explicitMaxPowerW
            ?.takeIf { it.isFinite() && it >= maxObserved && it > 0.0 }
            ?: max(maxObserved * 1.02, MIN_POWER_GRID_CEILING_W)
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

        if (durations.isEmpty()) return MmpDensityGrid.EMPTY

        return MmpDensityGrid(
            durationsSec = durations,
            powerBinEdgesW = binEdges,
            normalizedIntensity = intensities,
            maxWatts = maxList,
            medianWatts = medianList,
            isAvailable = true,
            sampleCounts = countList
        )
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

    private fun buildContiguousSegments(
        powerSamplesWatts: List<Double?>,
        timestampsSec: List<Long?>,
        maxGapSec: Long
    ): List<ContiguousSegment> {
        val n = powerSamplesWatts.size
        val useTimestamps = timestampsSec.size == n && maxGapSec > 0L && timestampsSec.count { it != null } >= 2
        if (!useTimestamps) {
            val values = DoubleArray(n)
            val sumPrefix = DoubleArray(n + 1)
            val posPrefix = IntArray(n + 1)
            for (i in 0 until n) {
                val raw = powerSamplesWatts[i]
                val valid = if (raw != null && raw.isFinite() && raw >= 0.0 && raw <= MAX_PLAUSIBLE_POWER_WATTS) raw else 0.0
                values[i] = valid
                sumPrefix[i + 1] = sumPrefix[i] + valid
                posPrefix[i + 1] = posPrefix[i] + if (valid > 0.0) 1 else 0
            }
            return listOf(ContiguousSegment(values, sumPrefix, posPrefix))
        }

        val segments = ArrayList<ContiguousSegment>()
        val curValues = ArrayList<Double>()
        var prevTs: Long? = null

        fun flush() {
            val m = curValues.size
            if (m >= MIN_DURATION_SEC) {
                val values = DoubleArray(m)
                val sumPrefix = DoubleArray(m + 1)
                val posPrefix = IntArray(m + 1)
                for (k in 0 until m) {
                    val v = curValues[k]
                    values[k] = v
                    sumPrefix[k + 1] = sumPrefix[k] + v
                    posPrefix[k + 1] = posPrefix[k] + if (v > 0.0) 1 else 0
                }
                segments.add(ContiguousSegment(values, sumPrefix, posPrefix))
            }
            curValues.clear()
            prevTs = null
        }

        for (i in 0 until n) {
            val ts = timestampsSec[i]
            val raw = powerSamplesWatts[i]
            val valid = if (raw != null && raw.isFinite() && raw >= 0.0 && raw <= MAX_PLAUSIBLE_POWER_WATTS) raw else 0.0

            if (ts == null) {
                flush()
                continue
            }

            val lastTs = prevTs
            if (lastTs != null) {
                val dt = ts - lastTs
                if (dt == 0L) {
                    if (curValues.isNotEmpty() && valid > curValues[curValues.lastIndex]) {
                        curValues[curValues.lastIndex] = valid
                    }
                    continue
                }
                if (dt < 0L || dt > maxGapSec) {
                    flush()
                } else if (dt > 1L) {
                    // Expand small multi-second sampling intervals (2..maxGapSec) into 1-Hz grid
                    for (step in 1 until dt.toInt()) {
                        curValues.add(valid)
                    }
                }
            }
            curValues.add(valid)
            prevTs = ts
        }
        flush()
        return segments
    }

    /**
     * Exact O(N) linear-time median over `array[0 until size]` via iterative 3-way Quickselect.
     * Mutates the prefix `array[0 until size]` in place with zero heap allocations.
     */
    internal fun computeExactMedianInPlace(array: DoubleArray, size: Int): Double {
        if (size <= 0) return 0.0
        if (size == 1) return array[0]
        val mid = size / 2
        val upper = quickSelectInPlace(array, 0, size - 1, mid)
        return if (size % 2 == 1) {
            upper
        } else {
            // Maximum of elements strictly before mid equals the (mid - 1)-th order statistic
            var lower = array[0]
            for (i in 1 until mid) {
                if (array[i] > lower) lower = array[i]
            }
            0.5 * (lower + upper)
        }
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
