package com.atrainingtracker.trainingtracker.physiology

import com.atrainingtracker.banalservice.BSportType
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Pure calculation unit for Critical Power (CP) / Skiba $W'_{\text{bal}}$, Coggan 30-second
 * Normalized Power (NP), and Aerobic Efficiency / Decoupling (`REQ-UI-399`, `REQ-UI-400`,
 * `REQ-GEO-004.3`, `ATT-10231`).
 */
internal object WPrimeAndAerobicEfficiencyCalculator {

    private const val JOULES_PER_KJ = 1000.0
    private const val PERCENT_SCALE = 100.0
    private const val SECONDS_PER_MINUTE = 60.0
    private const val MIN_CP_WATTS = 50.0
    private const val MAX_CP_WATTS = 1000.0
    private const val MIN_W_PRIME_KJ = 1.0
    private const val MAX_W_PRIME_KJ = 100.0
    private const val SKIBA_TAU_COEFF = 546.0
    private const val SKIBA_TAU_EXP_FACTOR = -0.01
    private const val SKIBA_TAU_OFFSET = 316.0
    private const val NP_WINDOW_SECONDS = 30.0
    private const val FOURTH_POWER = 4.0
    private const val FOURTH_ROOT = 0.25

    fun estimateCpAndWPrime(
        p1Watts: Double,
        t1Seconds: Int,
        p2Watts: Double,
        t2Seconds: Int
    ): CpWPrimeEstimate? {
        val inputsValid = p1Watts.isFinite() &&
            p2Watts.isFinite() &&
            t1Seconds > 0 &&
            t2Seconds > 0 &&
            t1Seconds != t2Seconds
        if (!inputsValid) return null

        val pair = if (t1Seconds < t2Seconds) {
            EffortPair(p1Watts, t1Seconds, p2Watts, t2Seconds)
        } else {
            EffortPair(p2Watts, t2Seconds, p1Watts, t1Seconds)
        }
        val validPowers = pair.shortP > 0.0 && pair.longP > 0.0 && pair.shortP > pair.longP
        return if (!validPowers) {
            null
        } else {
            val w1Joules = pair.shortP * pair.shortT.toDouble()
            val w2Joules = pair.longP * pair.longT.toDouble()
            val cpWatts = (w2Joules - w1Joules) / (pair.longT - pair.shortT).toDouble()
            val wPrimeJoules = w1Joules - cpWatts * pair.shortT.toDouble()
            val wPrimeKj = wPrimeJoules / JOULES_PER_KJ
            val inBounds = cpWatts in MIN_CP_WATTS..MAX_CP_WATTS && wPrimeKj in MIN_W_PRIME_KJ..MAX_W_PRIME_KJ
            if (inBounds) {
                CpWPrimeEstimate(cpWatts = cpWatts, wPrimeJoules = wPrimeJoules, wPrimeKj = wPrimeKj)
            } else {
                null
            }
        }
    }

    private data class EffortPair(val shortP: Double, val shortT: Int, val longP: Double, val longT: Int)

    fun calculateSkibaTauSeconds(powerWatts: Double, cpWatts: Double): Double {
        val dcp = max(0.0, cpWatts - max(0.0, powerWatts))
        return SKIBA_TAU_COEFF * exp(SKIBA_TAU_EXP_FACTOR * dcp) + SKIBA_TAU_OFFSET
    }

    fun stepWPrimeBalanceJoules(
        prevWPrimeBalJoules: Double,
        powerWatts: Double,
        cpWatts: Double,
        wPrimeJoules: Double,
        deltaTimeSec: Double = 1.0
    ): Double = when {
        wPrimeJoules <= 0.0 || cpWatts <= 0.0 || !prevWPrimeBalJoules.isFinite() -> max(0.0, wPrimeJoules)
        !powerWatts.isFinite() || deltaTimeSec <= 0.0 -> prevWPrimeBalJoules.coerceIn(0.0, wPrimeJoules)
        else -> {
            val clampedPrev = prevWPrimeBalJoules.coerceIn(0.0, wPrimeJoules)
            val safePower = max(0.0, powerWatts)
            if (safePower > cpWatts) {
                max(0.0, clampedPrev - (safePower - cpWatts) * deltaTimeSec)
            } else {
                val tau = calculateSkibaTauSeconds(safePower, cpWatts)
                val recharged = wPrimeJoules - (wPrimeJoules - clampedPrev) * exp(-deltaTimeSec / tau)
                recharged.coerceIn(0.0, wPrimeJoules)
            }
        }
    }

    fun calculateWPrimeBalancePct(wPrimeBal: Double, wPrimeTotal: Double): Double? {
        if (!wPrimeBal.isFinite() || !wPrimeTotal.isFinite() || wPrimeTotal <= 0.0) return null
        return ((wPrimeBal / wPrimeTotal) * PERCENT_SCALE).coerceIn(0.0, PERCENT_SCALE)
    }

    private data class WPrimeAccumulator(
        val series: List<Float?>,
        val hasValidPower: Boolean,
        val minKj: Double,
        val sumKj: Double,
        val validCount: Int,
        val lastKj: Double?
    )

    fun computeWPrimeBalanceSeries(
        powerSamplesWatts: List<Double?>,
        cpWatts: Double,
        wPrimeKj: Double,
        sampleIntervalSec: Double = 1.0
    ): WPrimeSummaryResult {
        val wPrimeJoules = wPrimeKj * JOULES_PER_KJ
        if (powerSamplesWatts.isEmpty() || cpWatts <= 0.0 || wPrimeJoules <= 0.0) {
            return emptyWPrimeSummary(List(powerSamplesWatts.size) { null })
        }

        val acc = accumulateWPrimeSeries(powerSamplesWatts, cpWatts, wPrimeJoules, sampleIntervalSec)
        val hasResult = acc.hasValidPower && acc.validCount > 0 && acc.minKj.isFinite()
        return if (!hasResult) {
            emptyWPrimeSummary(acc.series)
        } else {
            val minPct = calculateWPrimeBalancePct(acc.minKj, wPrimeKj)
            WPrimeSummaryResult(
                seriesKj = acc.series,
                minWPrimeBalKj = acc.minKj,
                avgWPrimeBalKj = acc.sumKj / acc.validCount.toDouble(),
                endWPrimeBalKj = acc.lastKj,
                minWPrimeBalPct = minPct,
                isEmptyTankWarning = minPct != null &&
                    minPct < PowerPhysiologyCalculator.EMPTY_TANK_WARNING_THRESHOLD_PCT
            )
        }
    }

    private fun accumulateWPrimeSeries(
        powerSamplesWatts: List<Double?>,
        cpWatts: Double,
        wPrimeJoules: Double,
        sampleIntervalSec: Double
    ): WPrimeAccumulator {
        var currentJoules = wPrimeJoules
        var hasValidPower = false
        var minKj = Double.POSITIVE_INFINITY
        var sumKj = 0.0
        var validCount = 0
        var lastKj: Double? = null
        val series = ArrayList<Float?>(powerSamplesWatts.size)

        for (rawPower in powerSamplesWatts) {
            val validPower = rawPower?.takeIf { it.isFinite() && it >= 0.0 }
            if (validPower == null && !hasValidPower) {
                series.add(null)
            } else {
                if (validPower != null) hasValidPower = true
                currentJoules = stepWPrimeBalanceJoules(
                    prevWPrimeBalJoules = currentJoules,
                    powerWatts = validPower ?: 0.0,
                    cpWatts = cpWatts,
                    wPrimeJoules = wPrimeJoules,
                    deltaTimeSec = sampleIntervalSec
                )
                val currentKj = currentJoules / JOULES_PER_KJ
                if (currentKj < minKj) minKj = currentKj
                sumKj += currentKj
                validCount++
                lastKj = currentKj
                series.add(currentKj.toFloat())
            }
        }
        return WPrimeAccumulator(series, hasValidPower, minKj, sumKj, validCount, lastKj)
    }

    private fun emptyWPrimeSummary(series: List<Float?>) = WPrimeSummaryResult(
        seriesKj = series,
        minWPrimeBalKj = null,
        avgWPrimeBalKj = null,
        endWPrimeBalKj = null,
        minWPrimeBalPct = null,
        isEmptyTankWarning = false
    )

    fun calculateNormalizedPower(
        powerSamplesWatts: List<Double?>,
        sampleIntervalSec: Double = 1.0
    ): Double? {
        val validSamples = powerSamplesWatts.mapNotNull { p ->
            if (p != null && p.isFinite() && p >= 0.0) p else null
        }
        if (validSamples.isEmpty() || validSamples.all { it <= 0.0 }) return null

        val windowSize = maxOf(1, (NP_WINDOW_SECONDS / sampleIntervalSec).roundToInt())
        val window = ArrayDeque<Double>(windowSize)
        var windowSum = 0.0
        var sumFourthPowers = 0.0

        for (p in validSamples) {
            window.addLast(p)
            windowSum += p
            if (window.size > windowSize) {
                windowSum -= window.removeFirst()
            }
            val rollingAvg = windowSum / window.size.toDouble()
            sumFourthPowers += rollingAvg.pow(FOURTH_POWER)
        }

        val np = (sumFourthPowers / validSamples.size.toDouble()).pow(FOURTH_ROOT)
        return np.takeIf { it.isFinite() && it > 0.0 }
    }

    fun calculateEfficiencyFactorPower(normalizedPowerWatts: Double, avgHeartRateBpm: Double): Double? {
        val valid = normalizedPowerWatts.isFinite() &&
            avgHeartRateBpm.isFinite() &&
            normalizedPowerWatts > 0.0 &&
            avgHeartRateBpm > 0.0
        if (!valid) return null
        return (normalizedPowerWatts / avgHeartRateBpm).takeIf { it.isFinite() && it > 0.0 }
    }

    fun calculateEfficiencyFactorSpeed(avgSpeedMps: Double, avgHeartRateBpm: Double): Double? {
        val valid = avgSpeedMps.isFinite() &&
            avgHeartRateBpm.isFinite() &&
            avgSpeedMps > 0.0 &&
            avgHeartRateBpm > 0.0
        if (!valid) return null
        return ((avgSpeedMps * SECONDS_PER_MINUTE) / avgHeartRateBpm).takeIf { it.isFinite() && it > 0.0 }
    }

    fun calculateAerobicDecouplingFromEf(efFirstHalf: Double, efSecondHalf: Double): Double? {
        val valid = efFirstHalf.isFinite() &&
            efSecondHalf.isFinite() &&
            efFirstHalf > 0.0 &&
            efSecondHalf > 0.0
        if (!valid) return null
        return (((efFirstHalf - efSecondHalf) / efFirstHalf) * PERCENT_SCALE).takeIf { it.isFinite() }
    }

    fun computeAerobicEfficiencyAndDecoupling(
        powerSamplesWatts: List<Double?>,
        speedSamplesMps: List<Double?>,
        hrSamplesBpm: List<Double?>,
        bSportType: BSportType = BSportType.UNKNOWN
    ): AerobicEfficiencyResult {
        val maxLen = maxOf(powerSamplesWatts.size, speedSamplesMps.size, hrSamplesBpm.size)
        if (maxLen == 0 || hrSamplesBpm.isEmpty()) {
            return emptyAerobicResult(bSportType != BSportType.RUN)
        }

        val (pairedPower, pairedPowerHr) = collectPairedHrSamples(powerSamplesWatts, hrSamplesBpm) { it >= 0.0 }
        val (pairedSpeed, pairedSpeedHr) = collectPairedHrSamples(speedSamplesMps, hrSamplesBpm) { it > 0.0 }
        val hasValidPowerPairs = pairedPower.isNotEmpty() && pairedPower.any { it > 0.0 }
        val hasValidSpeedPairs = pairedSpeed.isNotEmpty() && pairedSpeed.any { it > 0.0 }

        val usePower = when {
            bSportType == BSportType.RUN && hasValidSpeedPairs && !hasValidPowerPairs -> false
            hasValidPowerPairs -> true
            hasValidSpeedPairs -> false
            else -> null
        }

        return when (usePower) {
            null -> emptyAerobicResult(bSportType != BSportType.RUN)
            true -> evaluateAerobicMetric(
                pairedMetrics = pairedPower,
                pairedHr = pairedPowerHr,
                isPowerBased = true,
                aggregateMetric = ::calculateNormalizedPower,
                computeEf = ::calculateEfficiencyFactorPower
            )
            false -> evaluateAerobicMetric(
                pairedMetrics = pairedSpeed,
                pairedHr = pairedSpeedHr,
                isPowerBased = false,
                aggregateMetric = { it.average() },
                computeEf = ::calculateEfficiencyFactorSpeed
            )
        }
    }

    private fun emptyAerobicResult(isPowerBased: Boolean) = AerobicEfficiencyResult(
        efficiencyFactor = null,
        decouplingPct = null,
        efFirstHalf = null,
        efSecondHalf = null,
        isPowerBased = isPowerBased,
        isHighDrift = false
    )

    private inline fun collectPairedHrSamples(
        metricSamples: List<Double?>,
        hrSamplesBpm: List<Double?>,
        isValidMetric: (Double) -> Boolean
    ): Pair<List<Double>, List<Double>> {
        val pairedMetrics = ArrayList<Double>()
        val pairedHr = ArrayList<Double>()
        val limit = minOf(metricSamples.size, hrSamplesBpm.size)
        for (i in 0 until limit) {
            val m = metricSamples[i]
            val hr = hrSamplesBpm[i]
            val isPairValid = m != null && m.isFinite() && isValidMetric(m) &&
                hr != null && hr.isFinite() && hr > 0.0
            if (isPairValid) {
                pairedMetrics.add(m)
                pairedHr.add(hr)
            }
        }
        return pairedMetrics to pairedHr
    }

    private inline fun evaluateAerobicMetric(
        pairedMetrics: List<Double>,
        pairedHr: List<Double>,
        isPowerBased: Boolean,
        aggregateMetric: (List<Double>) -> Double?,
        computeEf: (Double, Double) -> Double?
    ): AerobicEfficiencyResult {
        val totalMetric = aggregateMetric(pairedMetrics)
        val totalEf = totalMetric?.let { computeEf(it, pairedHr.average()) }

        var ef1: Double? = null
        var ef2: Double? = null
        var decouplingPct: Double? = null
        if (pairedMetrics.size >= 2) {
            val mid = pairedMetrics.size / 2
            val m1 = aggregateMetric(pairedMetrics.subList(0, mid))
            val m2 = aggregateMetric(pairedMetrics.subList(mid, pairedMetrics.size))
            if (m1 != null && m2 != null) {
                ef1 = computeEf(m1, pairedHr.subList(0, mid).average())
                ef2 = computeEf(m2, pairedHr.subList(mid, pairedHr.size).average())
                if (ef1 != null && ef2 != null) {
                    decouplingPct = calculateAerobicDecouplingFromEf(ef1, ef2)
                }
            }
        }
        val isDrift = decouplingPct != null &&
            decouplingPct >= PowerPhysiologyCalculator.AEROBIC_DECOUPLING_DRIFT_THRESHOLD_PCT
        return AerobicEfficiencyResult(
            efficiencyFactor = totalEf,
            decouplingPct = decouplingPct,
            efFirstHalf = ef1,
            efSecondHalf = ef2,
            isPowerBased = isPowerBased,
            isHighDrift = isDrift
        )
    }
}
