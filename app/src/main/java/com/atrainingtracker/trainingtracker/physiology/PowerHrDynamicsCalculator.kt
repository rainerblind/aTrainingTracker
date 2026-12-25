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

package com.atrainingtracker.trainingtracker.physiology

import com.atrainingtracker.trainingtracker.database.CardioPowerDynamicsRecord
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 1st-Order Dynamical Power-to-Heart-Rate System Identification Engine (REQ-REV-009 / ATT-3904).
 *
 * Models mechanical cycling power P(t) to heart rate HR(t) via a 1st-order Output-Error (OE)
 * low-pass dynamical model:
 * ```
 * tau * dHR(t)/dt + HR(t) = HR_0 + K * P(t)
 * x_k(tau) = exp(-dt / tau) * x_{k-1}(tau) + (1 - exp(-dt / tau)) * P_k
 * HR_hat_k = HR_0 + K * x_k(tau)
 * ```
 * Extracts steady-state reference HR@200W (HR_0 + 200*K), time constant tau, aerobic gain K
 * (and slope 1/K), and cardiac drift delta_HR@200W between fresh and fatigued windows.
 */
object PowerHrDynamicsCalculator {

    const val MIN_QUALIFYING_DURATION_SEC = 1200 // 20 minutes
    const val FRESH_WINDOW_START_SEC = 480      // Minute 8 (post warm-up)
    const val FRESH_WINDOW_END_SEC = 3300       // Minute 55
    const val END_WINDOW_DURATION_SEC = 2700     // Final 45 minutes
    const val MIN_WINDOW_DURATION_SEC = 600     // 10 minutes minimum for window fitting
    const val MIN_POWER_VARIANCE = 1.0          // Minimum 1 W^2 active power variance
    const val MIN_ACTIVE_PEDALING_SEC = 900     // 15 minutes active pedaling (P > 0)
    const val MIN_R2_START = 0.25               // Minimum fresh coupling coefficient
    const val MIN_K = 0.01                      // 100 W/bpm upper aerobic limit
    const val MAX_K = 0.45                      // ~2.2 W/bpm lower aerobic limit
    const val MIN_HR0 = 30.0                    // Physiological minimum basal HR
    const val MAX_HR0 = 125.0                   // Physiological maximum basal HR

    private const val MIN_DT_SEC = 0.5
    private const val MAX_DT_SEC = 60.0
    private const val MAX_STEP_DT_SEC = 60L
    private const val MIN_WINDOW_SAMPLE_FLOOR = 10
    private const val DEFAULT_SEED_HR_BPM = 100.0
    private const val MAX_VALID_HR_BPM = 240.0
    private const val LONG_RIDE_THRESHOLD_SEC = 6000
    private const val END_WINDOW_MIN_RIDE_SEC = 1800
    private const val DEFAULT_TAU_MIN = 8
    private const val DEFAULT_TAU_MAX = 180
    private const val MIN_TSS_HR = 1e-4
    private const val MIN_VAR_X = 1e-9
    private const val REFERENCE_POWER_WATTS = 200.0

    data class FitResult(
        val tau: Double,
        val hr0: Double,
        val k: Double,
        val hr200: Double,
        val r2: Double,
        val rmse: Double
    )

    private data class CleanedStreams(
        val power: DoubleArray,
        val hr: DoubleArray,
        val validPairs: Int,
        val activePedalingSec: Double
    )

    /**
     * Identifies 1st-order OE dynamical parameters from paired Power and Heart Rate telemetry streams.
     */
    private data class QualifiedDynamicsInput(
        val cleaned: CleanedStreams,
        val sampleCount: Int,
        val effectiveDt: Double
    )

    @JvmStatic
    @JvmOverloads
    fun calculate(
        powerSamples: List<Double?>?,
        hrSamples: List<Double?>?,
        workoutId: Long = 0L,
        dt: Double = 1.0,
        timestampsSec: List<Long>? = null
    ): CardioPowerDynamicsRecord? {
        val input = qualifyInputStreams(powerSamples, hrSamples, dt, timestampsSec) ?: return null
        return fitDynamicsRecord(input, workoutId)
    }

    private fun qualifyInputStreams(
        powerSamples: List<Double?>?,
        hrSamples: List<Double?>?,
        dt: Double,
        timestampsSec: List<Long>?
    ): QualifiedDynamicsInput? {
        val n = if (powerSamples != null && hrSamples != null) min(powerSamples.size, hrSamples.size) else 0
        if (n < 2) return null

        val effectiveDt = resolveEffectiveDt(n, dt, timestampsSec)
        val minQualifyingSamples = (MIN_QUALIFYING_DURATION_SEC / effectiveDt).toInt()
            .coerceAtLeast(MIN_WINDOW_SAMPLE_FLOOR)
        val cleaned = if (n >= minQualifyingSamples) {
            cleanAndImputeStreams(powerSamples!!, hrSamples!!, n, effectiveDt, timestampsSec)
        } else {
            null
        }
        val qualified = cleaned != null &&
            cleaned.validPairs >= minQualifyingSamples &&
            cleaned.activePedalingSec >= MIN_ACTIVE_PEDALING_SEC
        return if (qualified) QualifiedDynamicsInput(cleaned, n, effectiveDt) else null
    }

    private fun fitDynamicsRecord(input: QualifiedDynamicsInput, workoutId: Long): CardioPowerDynamicsRecord? {
        val n = input.sampleCount
        val effectiveDt = input.effectiveDt
        val minWindowSamples = (MIN_WINDOW_DURATION_SEC / effectiveDt).toInt()
            .coerceAtLeast(MIN_WINDOW_SAMPLE_FLOOR)
        val freshStart = (FRESH_WINDOW_START_SEC / effectiveDt).toInt()
            .coerceIn(0, (n - minWindowSamples).coerceAtLeast(0))
        val freshEndMax = (FRESH_WINDOW_END_SEC / effectiveDt).toInt()
        val thresholdLongRide = (LONG_RIDE_THRESHOLD_SEC / effectiveDt).toInt()
        val freshEnd = if (n >= thresholdLongRide) {
            freshEndMax.coerceAtMost(n)
        } else {
            min(freshEndMax, max(freshStart + minWindowSamples, n / 2)).coerceAtMost(n)
        }

        val freshFit = fitWindow(input.cleaned.power, input.cleaned.hr, freshStart, freshEnd, dt = effectiveDt)
        if (freshFit == null || freshFit.r2 < MIN_R2_START) return null

        val endFit = computeEndWindowFit(
            cleaned = input.cleaned,
            n = n,
            freshEnd = freshEnd,
            effectiveDt = effectiveDt,
            minWindowSamples = minWindowSamples,
            thresholdLongRide = thresholdLongRide
        )

        return CardioPowerDynamicsRecord(
            workoutId = workoutId,
            tauStart = freshFit.tau,
            hr0Start = freshFit.hr0,
            kStart = freshFit.k,
            hr200Start = freshFit.hr200,
            r2Start = freshFit.r2,
            rmseStart = freshFit.rmse,
            tauEnd = endFit?.tau,
            hr0End = endFit?.hr0,
            kEnd = endFit?.k,
            hr200End = endFit?.hr200,
            r2End = endFit?.r2,
            rmseEnd = endFit?.rmse
        )
    }

    private fun resolveEffectiveDt(n: Int, dt: Double, timestampsSec: List<Long>?): Double {
        return if (timestampsSec != null && timestampsSec.size >= 2) {
            val lastIdx = min(n, timestampsSec.size) - 1
            val span = (timestampsSec[lastIdx] - timestampsSec[0]).coerceAtLeast(1L)
            (span.toDouble() / lastIdx.coerceAtLeast(1)).coerceIn(MIN_DT_SEC, MAX_DT_SEC)
        } else {
            dt.coerceIn(MIN_DT_SEC, MAX_DT_SEC)
        }
    }

    private fun cleanAndImputeStreams(
        powerSamples: List<Double?>,
        hrSamples: List<Double?>,
        n: Int,
        effectiveDt: Double,
        timestampsSec: List<Long>?
    ): CleanedStreams {
        val cleanPower = DoubleArray(n)
        val cleanHr = DoubleArray(n)
        var validPairs = 0
        var activePedalingSec = 0.0
        var lastP = 0.0
        var lastHr = DEFAULT_SEED_HR_BPM

        for (i in 0 until n) {
            val p = powerSamples[i]
            val h = hrSamples[i]
            val stepDt = if (timestampsSec != null && i > 0 && i < timestampsSec.size) {
                (timestampsSec[i] - timestampsSec[i - 1]).coerceIn(1L, MAX_STEP_DT_SEC).toDouble()
            } else {
                effectiveDt
            }

            if (p != null && p >= 0.0) lastP = p
            if (h != null && h > MIN_HR0 && h < MAX_VALID_HR_BPM) {
                lastHr = h
                if (p != null && p >= 0.0) validPairs++
            }
            if (lastP > 0.0) {
                activePedalingSec += stepDt
            }
            cleanPower[i] = lastP
            cleanHr[i] = lastHr
        }
        return CleanedStreams(cleanPower, cleanHr, validPairs, activePedalingSec)
    }

    @Suppress("LongParameterList")
    private fun computeEndWindowFit(
        cleaned: CleanedStreams,
        n: Int,
        freshEnd: Int,
        effectiveDt: Double,
        minWindowSamples: Int,
        thresholdLongRide: Int
    ): FitResult? {
        val endThresholdSamples = (END_WINDOW_MIN_RIDE_SEC / effectiveDt).toInt()
        if (n < endThresholdSamples) return null
        val endDurationSamples = (END_WINDOW_DURATION_SEC / effectiveDt).toInt()
        val endStart = if (n >= thresholdLongRide) {
            (n - endDurationSamples).coerceAtLeast(freshEnd)
        } else {
            max(freshEnd, n - endDurationSamples)
        }
        return if (n - endStart >= minWindowSamples) {
            fitWindow(cleaned.power, cleaned.hr, endStart, n, dt = effectiveDt)
        } else {
            null
        }
    }

    /**
     * Fits 1st-order Output-Error model over a discrete sample interval [startIndex, endIndex).
     *
     * Performs grid search over tau in [tauMin, tauMax] with Ordinary Least Squares estimation
     * of (HR_0, K) minimizing RSS.
     */
    @JvmStatic
    @JvmOverloads
    @Suppress("LongParameterList")
    fun fitWindow(
        power: DoubleArray,
        hr: DoubleArray,
        startIndex: Int,
        endIndex: Int,
        tauMin: Int = DEFAULT_TAU_MIN,
        tauMax: Int = DEFAULT_TAU_MAX,
        dt: Double = 1.0
    ): FitResult? {
        val n = endIndex - startIndex
        val minWindowSamples = (MIN_WINDOW_DURATION_SEC / dt.coerceIn(MIN_DT_SEC, MAX_DT_SEC)).toInt()
            .coerceAtLeast(MIN_WINDOW_SAMPLE_FLOOR)
        val invalidRange = n < minWindowSamples || startIndex < 0 || endIndex > power.size || endIndex > hr.size
        if (invalidRange || computeVariance(power, startIndex, endIndex) < MIN_POWER_VARIANCE) return null

        val meanHr = computeMean(hr, startIndex, endIndex)
        val tssHr = computeSumSquaredDeviations(hr, startIndex, endIndex, meanHr)
        return if (tssHr <= MIN_TSS_HR) {
            null
        } else {
            gridSearchTau(power, hr, startIndex, n, meanHr, tssHr, tauMin, tauMax, dt)
        }
    }

    private fun computeMean(values: DoubleArray, start: Int, end: Int): Double {
        var sum = 0.0
        for (i in start until end) sum += values[i]
        return sum / (end - start)
    }

    private fun computeSumSquaredDeviations(values: DoubleArray, start: Int, end: Int, mean: Double): Double {
        var sumSq = 0.0
        for (i in start until end) {
            val d = values[i] - mean
            sumSq += d * d
        }
        return sumSq
    }

    private fun computeVariance(values: DoubleArray, start: Int, end: Int): Double {
        val mean = computeMean(values, start, end)
        return computeSumSquaredDeviations(values, start, end, mean) / (end - start)
    }

    @Suppress("LongParameterList")
    private fun gridSearchTau(
        power: DoubleArray,
        hr: DoubleArray,
        startIndex: Int,
        n: Int,
        meanHr: Double,
        tssHr: Double,
        tauMin: Int,
        tauMax: Int,
        dt: Double
    ): FitResult? {
        val xBuffer = DoubleArray(n)
        var bestRss = Double.MAX_VALUE
        var bestTau = 0.0
        var bestHr0 = 0.0
        var bestK = 0.0
        var found = false

        for (tauCandidate in tauMin..tauMax) {
            val tau = tauCandidate.toDouble()
            val meanX = fillFilteredPowerBuffer(power, startIndex, n, dt, tau, xBuffer)
            val candidate = evaluateOlsCandidate(xBuffer, hr, startIndex, n, meanX, meanHr) ?: continue
            if (candidate.rss < bestRss) {
                bestRss = candidate.rss
                bestTau = tau
                bestHr0 = candidate.hr0
                bestK = candidate.k
                found = true
            }
        }
        if (!found) return null

        return FitResult(
            tau = bestTau,
            hr0 = bestHr0,
            k = bestK,
            hr200 = bestHr0 + REFERENCE_POWER_WATTS * bestK,
            r2 = max(0.0, 1.0 - (bestRss / tssHr)),
            rmse = sqrt(bestRss / n)
        )
    }

    private data class OlsCandidate(val hr0: Double, val k: Double, val rss: Double)

    @Suppress("LongParameterList")
    private fun fillFilteredPowerBuffer(
        power: DoubleArray,
        startIndex: Int,
        n: Int,
        dt: Double,
        tau: Double,
        xBuffer: DoubleArray
    ): Double {
        val alpha = exp(-dt / tau)
        val oneMinusAlpha = 1.0 - alpha
        var xWarm = power[0]
        for (w in 1 until startIndex) {
            xWarm = alpha * xWarm + oneMinusAlpha * power[w]
        }
        xBuffer[0] = if (startIndex > 0) alpha * xWarm + oneMinusAlpha * power[startIndex] else power[0]
        var sumX = xBuffer[0]
        for (i in 1 until n) {
            xBuffer[i] = alpha * xBuffer[i - 1] + oneMinusAlpha * power[startIndex + i]
            sumX += xBuffer[i]
        }
        return sumX / n
    }

    @Suppress("LongParameterList")
    private fun evaluateOlsCandidate(
        xBuffer: DoubleArray,
        hr: DoubleArray,
        startIndex: Int,
        n: Int,
        meanX: Double,
        meanHr: Double
    ): OlsCandidate? {
        var cov = 0.0
        var varX = 0.0
        for (i in 0 until n) {
            val dx = xBuffer[i] - meanX
            val dy = hr[startIndex + i] - meanHr
            cov += dx * dy
            varX += dx * dx
        }
        if (varX < MIN_VAR_X) return null
        val k = cov / varX
        val hr0 = meanHr - k * meanX
        val plausible = k in MIN_K..MAX_K && hr0 in MIN_HR0..MAX_HR0
        return if (!plausible) {
            null
        } else {
            var rss = 0.0
            for (i in 0 until n) {
                val err = hr[startIndex + i] - (hr0 + k * xBuffer[i])
                rss += err * err
            }
            OlsCandidate(hr0 = hr0, k = k, rss = rss)
        }
    }

    /**
     * Simulates the 1st-order Output-Error heart rate trajectory HR_fresh(t) from input power.
     */
    @JvmStatic
    @JvmOverloads
    fun simulateTrajectory(
        power: DoubleArray,
        tau: Double,
        hr0: Double,
        k: Double,
        dt: Double = 1.0
    ): DoubleArray {
        if (power.isEmpty() || tau <= 0.0) return DoubleArray(0)
        val n = power.size
        val result = DoubleArray(n)
        val alpha = exp(-dt / tau)
        val oneMinusAlpha = 1.0 - alpha

        var x = power[0]
        result[0] = hr0 + k * x
        for (i in 1 until n) {
            x = alpha * x + oneMinusAlpha * power[i]
            result[i] = hr0 + k * x
        }
        return result
    }

    /**
     * Timestamp-aware primitive simulation overload across non-uniform trackpoints (ATT-6723 / REQ-REV-010.3).
     */
    @JvmStatic
    fun simulateTrajectory(
        power: DoubleArray,
        timestampsSec: LongArray,
        tau: Double,
        hr0: Double,
        k: Double
    ): DoubleArray {
        if (power.isEmpty() || tau <= 0.0) return DoubleArray(0)
        val n = power.size
        val result = DoubleArray(n)

        var x = power[0]
        result[0] = hr0 + k * x
        for (i in 1 until n) {
            val dt = if (i < timestampsSec.size) {
                (timestampsSec[i] - timestampsSec[i - 1]).coerceIn(1L, MAX_STEP_DT_SEC).toDouble()
            } else {
                1.0
            }
            val alpha = exp(-dt / tau)
            val oneMinusAlpha = 1.0 - alpha
            x = alpha * x + oneMinusAlpha * power[i]
            result[i] = hr0 + k * x
        }
        return result
    }

    /**
     * List-based simulation overload for UI chart overlays (ATT-3905).
     */
    @JvmStatic
    @JvmOverloads
    fun simulateTrajectory(
        powerSamples: List<Double?>,
        tau: Double,
        hr0: Double,
        k: Double,
        dt: Double = 1.0
    ): List<Double?> {
        if (powerSamples.isEmpty() || tau <= 0.0) return emptyList()
        val n = powerSamples.size
        val alpha = exp(-dt / tau)
        val oneMinusAlpha = 1.0 - alpha

        val result = ArrayList<Double?>(n)
        var x = (powerSamples[0] ?: 0.0).coerceAtLeast(0.0)
        result.add(hr0 + k * x)

        for (i in 1 until n) {
            val p = (powerSamples[i] ?: 0.0).coerceAtLeast(0.0)
            x = alpha * x + oneMinusAlpha * p
            result.add(hr0 + k * x)
        }
        return result
    }

    /**
     * Timestamp-aware simulation overload for UI chart overlays across decimated trackpoints (ATT-6723).
     */
    @JvmStatic
    fun simulateTrajectory(
        powerSamples: List<Double?>,
        timestampsSec: List<Long>,
        tau: Double,
        hr0: Double,
        k: Double
    ): List<Double?> {
        if (powerSamples.isEmpty() || tau <= 0.0) return emptyList()
        val n = powerSamples.size
        val result = ArrayList<Double?>(n)
        var x = (powerSamples[0] ?: 0.0).coerceAtLeast(0.0)
        result.add(hr0 + k * x)

        for (i in 1 until n) {
            val dt = if (i < timestampsSec.size) {
                (timestampsSec[i] - timestampsSec[i - 1]).coerceIn(1L, MAX_STEP_DT_SEC).toDouble()
            } else {
                1.0
            }
            val alpha = exp(-dt / tau)
            val oneMinusAlpha = 1.0 - alpha
            val p = (powerSamples[i] ?: 0.0).coerceAtLeast(0.0)
            x = alpha * x + oneMinusAlpha * p
            result.add(hr0 + k * x)
        }
        return result
    }
}
