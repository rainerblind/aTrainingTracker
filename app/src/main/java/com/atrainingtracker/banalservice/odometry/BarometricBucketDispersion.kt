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

package com.atrainingtracker.banalservice.odometry

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin intra-bucket barometric dispersion estimator & multi-second anti-aliasing aggregator
 * (`REQ-FIL-040.1`, `ATT-9602`).
 *
 * Detects high-amplitude cyclic pocket-compression pressure waves whose intra-second interquartile
 * range (`IQR`) exceeds the speed-aware physical elevation envelope while imposing zero extra lag
 * and `0.0 m^2` dispersion variance on calm handlebar rides, climbs, and fast alpine descents.
 *
 * Not thread-safe on its own; callers invoke all methods under the owning device's `@Synchronized` lock.
 */
@Suppress("MagicNumber")
class BarometricBucketDispersion {

    companion object {
        const val MULTI_SECOND_WINDOW_MS = 3_000L
        const val MAX_ROLLING_SAMPLES = 128
        const val BASE_PHYSICAL_SPAN_M = 2.5
        const val SPEED_SPAN_FACTOR = 0.20
        const val DISPERSION_VAR_SCALE = 2.0
        const val MAX_DISPERSION_VAR_M2 = 2_500.0
        const val DECAY_RETENTION = 0.65
        const val DECAY_FLOOR_M2 = 0.05
        /**
         * Variance-reduction factor mapping raw single-sample intra-bucket dispersion variance to the
         * effective EKF variance of the 3-second IQ-trimmed mean (`REQ-FIL-054.2`, `ATT-9749`).
         */
        const val TRIMMED_MEAN_VAR_SCALE = 0.15

        private const val MIN_OUTLIER_BUCKET_SIZE = 5
        private const val MIN_CLEAN_INLIERS = 3
        private const val QUIET_HALF_FLOOR_M = 0.25
        private const val QUIET_CORE_MAX_M = 0.8
        private const val SPIKE_QUIET_MULTIPLIER = 3.0
        private const val TAIL_QUIET_MULTIPLIER = 2.5
        private const val EXTREME_SPAN_MULTIPLIER = 2.0
        private const val EXTREME_TAIL_WEIGHT = 0.35
        private const val SYM_BAND_FLOOR_M = 0.5
        private const val ASYM_WINDOW_RATIO = 1.8

        /**
         * Converts raw intra-bucket [rawDispersionVarM2] into the effective EKF measurement variance
         * increment for the 3-second IQ-trimmed mean (`REQ-FIL-054.2`, `ATT-9749`).
         */
        @JvmStatic
        fun ekfEffectiveDispersionVarM2(rawDispersionVarM2: Double): Double {
            return if (rawDispersionVarM2.isFinite() && rawDispersionVarM2 > 0.0) {
                rawDispersionVarM2 * TRIMMED_MEAN_VAR_SCALE
            } else {
                0.0
            }
        }
    }

    data class FlushResult(
        val representativeAltitudeM: Double,
        val dispersionVarM2: Double,
        val bucketIqrM: Double,
        val bucketSpanM: Double
    )

    private data class Sample(
        val timestampMs: Long,
        val altitudeM: Double
    )

    private val bucketSamples: MutableList<Double> = mutableListOf()
    private val rollingWindow: ArrayDeque<Sample> = ArrayDeque()
    private var lastTimestampMs: Long = Long.MIN_VALUE

    var dispersionVarM2: Double = 0.0
        private set

    val isBucketEmpty: Boolean
        get() = bucketSamples.isEmpty()

    /**
     * Records a raw barometric altitude sample at deterministic [timestampMs].
     * Ignores non-finite samples and resets state on backward timestamps or pause/resume gaps
     * exceeding [MULTI_SECOND_WINDOW_MS].
     */
    fun addSample(rawAltM: Double, timestampMs: Long) {
        if (!rawAltM.isFinite()) return

        if (lastTimestampMs != Long.MIN_VALUE &&
            (timestampMs < lastTimestampMs || timestampMs - lastTimestampMs > MULTI_SECOND_WINDOW_MS)
        ) {
            reset()
        }

        lastTimestampMs = timestampMs
        bucketSamples.add(rawAltM)
        rollingWindow.addLast(Sample(timestampMs, rawAltM))
        pruneRollingWindow(timestampMs)
    }

    private data class ImpulseAnalysis(val cleanMedian: Double, val tailExcess: Double)

    /**
     * Flushes the current 1-Hz bucket using deterministic [flushTimestampMs] and horizontal [speedMps].
     *
     * Applies symmetric quiet-half impulse rejection, tail-spike dispersion inflation, trailing-bucket
     * rolling-window outlier eviction, and symmetric-band skew trimming (`REQ-FIL-097.1`, `ATT-10750`)
     * while preserving zero-lag calm/alpine pass-through and symmetric wave response (`REQ-FIL-040.1`).
     *
     * Returns `null` if no samples were accumulated in the current bucket.
     */
    fun flushBucket(flushTimestampMs: Long, speedMps: Double): FlushResult? {
        if (bucketSamples.isEmpty()) return null

        val bucketCount = bucketSamples.size
        val sortedBucket = bucketSamples.sorted()
        bucketSamples.clear()

        val bucketMedian = computeMedianSorted(sortedBucket)
        val bucketSpan = sortedBucket.last() - sortedBucket.first()
        val bucketIqr = computeIqrSorted(sortedBucket)

        val safeSpeed = if (speedMps.isFinite() && speedMps > 0.0) speedMps else 0.0
        val physicalSpan = max(BASE_PHYSICAL_SPAN_M, SPEED_SPAN_FACTOR * safeSpeed)
        val iqrExcess = max(0.0, bucketIqr - physicalSpan)
        val impulse = evaluateBucketImpulseOutliers(sortedBucket, bucketMedian, physicalSpan, bucketCount)
        val effectiveExcess = max(iqrExcess, impulse.tailExcess)
        val targetDispVar = if (effectiveExcess > 0.0) {
            min(MAX_DISPERSION_VAR_M2, DISPERSION_VAR_SCALE * effectiveExcess * effectiveExcess)
        } else {
            0.0
        }

        dispersionVarM2 = if (targetDispVar >= dispersionVarM2) {
            targetDispVar
        } else {
            val decayed = targetDispVar + DECAY_RETENTION * (dispersionVarM2 - targetDispVar)
            if (decayed < DECAY_FLOOR_M2) 0.0 else decayed
        }

        val referenceTs = if (lastTimestampMs != Long.MIN_VALUE && flushTimestampMs < lastTimestampMs) {
            lastTimestampMs
        } else {
            flushTimestampMs
        }
        pruneRollingWindow(referenceTs)

        val representativeAlt = if (effectiveExcess == 0.0 && dispersionVarM2 == 0.0) {
            impulse.cleanMedian
        } else if (rollingWindow.isEmpty()) {
            impulse.cleanMedian
        } else {
            val sortedWindow = rollingWindow.map { it.altitudeM }.sorted()
            computeInterquartileTrimmedMeanSorted(sortedWindow, physicalSpan)
        }

        return FlushResult(
            representativeAltitudeM = representativeAlt,
            dispersionVarM2 = dispersionVarM2,
            bucketIqrM = bucketIqr,
            bucketSpanM = bucketSpan
        )
    }

    private fun evaluateBucketImpulseOutliers(
        sortedBucket: List<Double>,
        bucketMedian: Double,
        physicalSpan: Double,
        bucketCount: Int
    ): ImpulseAnalysis {
        var analysis = ImpulseAnalysis(bucketMedian, 0.0)
        if (sortedBucket.size >= MIN_OUTLIER_BUCKET_SIZE) {
            val q1 = computePercentileSorted(sortedBucket, 0.25)
            val q3 = computePercentileSorted(sortedBucket, 0.75)
            val quietHalf = max(QUIET_HALF_FLOOR_M, min(bucketMedian - q1, q3 - bucketMedian))
            if (quietHalf <= min(QUIET_CORE_MAX_M, physicalSpan)) {
                val spikeThreshold = max(physicalSpan, SPIKE_QUIET_MULTIPLIER * quietHalf)
                val inliers = sortedBucket.filter { abs(it - bucketMedian) <= spikeThreshold }
                if (inliers.size in MIN_CLEAN_INLIERS until sortedBucket.size) {
                    val cleanMedian = computeMedianSorted(inliers)
                    val p10 = computePercentileSorted(sortedBucket, 0.10)
                    val p90 = computePercentileSorted(sortedBucket, 0.90)
                    val p10p90Tail = max(cleanMedian - p10, p90 - cleanMedian)
                    val extremeTail = max(cleanMedian - sortedBucket.first(), sortedBucket.last() - cleanMedian)
                    val p10p90Excess = max(0.0, p10p90Tail - max(physicalSpan, TAIL_QUIET_MULTIPLIER * quietHalf))
                    val extremeMargin = extremeTail - EXTREME_SPAN_MULTIPLIER * physicalSpan
                    val extremeExcess = max(0.0, extremeMargin) * EXTREME_TAIL_WEIGHT
                    evictTrailingBucketOutliers(bucketCount, bucketMedian, spikeThreshold)
                    analysis = ImpulseAnalysis(cleanMedian, max(p10p90Excess, extremeExcess))
                }
            }
        }
        return analysis
    }

    private fun evictTrailingBucketOutliers(bucketCount: Int, bucketMedian: Double, spikeThreshold: Double) {
        val tailCount = min(bucketCount, rollingWindow.size)
        if (tailCount <= 0) return
        val keptTail = ArrayList<Sample>(tailCount)
        repeat(tailCount) {
            val sample = rollingWindow.removeLast()
            if (abs(sample.altitudeM - bucketMedian) <= spikeThreshold) {
                keptTail.add(sample)
            }
        }
        for (i in keptTail.lastIndex downTo 0) {
            rollingWindow.addLast(keptTail[i])
        }
    }

    fun reset() {
        bucketSamples.clear()
        rollingWindow.clear()
        dispersionVarM2 = 0.0
        lastTimestampMs = Long.MIN_VALUE
    }

    private fun pruneRollingWindow(referenceTimestampMs: Long) {
        while (rollingWindow.isNotEmpty() &&
            referenceTimestampMs - rollingWindow.first().timestampMs > MULTI_SECOND_WINDOW_MS
        ) {
            rollingWindow.removeFirst()
        }
        while (rollingWindow.size > MAX_ROLLING_SAMPLES) {
            rollingWindow.removeFirst()
        }
    }

    private fun computeMedianSorted(sorted: List<Double>): Double {
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else 0.5 * (sorted[mid - 1] + sorted[mid])
    }

    private fun computePercentileSorted(sorted: List<Double>, q: Double): Double {
        val pos = q * (sorted.size - 1)
        val lo = pos.toInt()
        val hi = min(sorted.size - 1, lo + 1)
        val frac = pos - lo
        return sorted[lo] + frac * (sorted[hi] - sorted[lo])
    }

    private fun computeIqrSorted(sorted: List<Double>): Double {
        return when {
            sorted.size < 2 -> 0.0
            sorted.size < 4 -> 0.5 * (sorted.last() - sorted.first())
            else -> max(0.0, computePercentileSorted(sorted, 0.75) - computePercentileSorted(sorted, 0.25))
        }
    }

    private fun computeInterquartileTrimmedMeanSorted(sorted: List<Double>, physicalSpan: Double): Double {
        if (sorted.size < 4) return computeMedianSorted(sorted)
        val q1 = computePercentileSorted(sorted, 0.25)
        val med = computeMedianSorted(sorted)
        val q3 = computePercentileSorted(sorted, 0.75)
        val quietHalf = min(med - q1, q3 - med)
        val noisyHalf = max(med - q1, q3 - med)
        val symBand = max(SYM_BAND_FLOOR_M, quietHalf)
        val useSymBand = quietHalf <= min(QUIET_CORE_MAX_M, physicalSpan) && noisyHalf > ASYM_WINDOW_RATIO * symBand
        val lo = if (useSymBand) med - symBand else q1
        val hi = if (useSymBand) med + symBand else q3
        var sum = 0.0
        var count = 0
        for (v in sorted) {
            if (v >= lo && v <= hi) {
                sum += v
                count++
            }
        }
        return if (count > 0) sum / count else med
    }
}
