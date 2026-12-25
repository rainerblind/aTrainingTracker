package com.atrainingtracker.trainingtracker.physiology

import com.atrainingtracker.banalservice.sensor.SensorType
import kotlin.math.roundToInt

/**
 * Pure calculation unit for Mean Maximal Power (MMP) benchmark peak extraction and
 * duration-dependent physiological PR ceilings (`REQ-DAT-052.1`, `REQ-DAT-053.1`,
 * `REQ-GEO-004.3`, `ATT-10231`).
 */
internal object MmpPeakPowerCalculator {

    private const val PR_CEILING_DURATION_5S_SEC: Int = 5
    private const val PR_CEILING_DURATION_1M_SEC: Int = 60
    private const val PR_CEILING_DURATION_5M_SEC: Int = 300
    private const val DURATION_EPSILON_SEC: Double = 1e-9

    fun maxPlausiblePrWatts(durationSec: Int): Double = when {
        durationSec <= PR_CEILING_DURATION_5S_SEC -> PowerPhysiologyCalculator.MAX_PLAUSIBLE_PR_5S_WATTS
        durationSec <= PR_CEILING_DURATION_1M_SEC -> PowerPhysiologyCalculator.MAX_PLAUSIBLE_PR_1M_WATTS
        durationSec <= PR_CEILING_DURATION_5M_SEC -> PowerPhysiologyCalculator.MAX_PLAUSIBLE_PR_5M_WATTS
        else -> PowerPhysiologyCalculator.MAX_PLAUSIBLE_PR_20M_WATTS
    }

    fun isPlausiblePrPower(durationSec: Int, watts: Double): Boolean =
        durationSec > 0 && watts.isFinite() && watts > 0.0 && watts <= maxPlausiblePrWatts(durationSec)

    fun computeMmpPeakPowers(
        powerSamplesWatts: List<Double?>,
        sampleIntervalSec: Double = 1.0,
        timestampsSec: List<Long?> = emptyList(),
        maxGapSec: Long = PowerPhysiologyCalculator.DEFAULT_MMP_MAX_GAP_SECONDS
    ): Map<SensorType, Double> {
        val n = powerSamplesWatts.size
        if (n == 0) return emptyMap()

        val useTimestamps = timestampsSec.size == n &&
            maxGapSec > 0L &&
            timestampsSec.count { it != null } >= 2
        return if (useTimestamps) {
            computeMmpPeakPowersTimestampAware(powerSamplesWatts, timestampsSec, maxGapSec)
        } else {
            computeMmpPeakPowersFixedRate(powerSamplesWatts, sampleIntervalSec)
        }
    }

    private fun isValidPlausibleSample(raw: Double?): Boolean =
        raw != null && raw.isFinite() && raw >= 0.0 && raw <= PowerPhysiologyCalculator.MAX_PLAUSIBLE_POWER_WATTS

    private fun computeMmpPeakPowersFixedRate(
        powerSamplesWatts: List<Double?>,
        sampleIntervalSec: Double
    ): Map<SensorType, Double> {
        if (!sampleIntervalSec.isFinite() || sampleIntervalSec <= 0.0) return emptyMap()
        val n = powerSamplesWatts.size
        val sumPrefix = DoubleArray(n + 1)
        val posPrefix = IntArray(n + 1)
        for (i in 0 until n) {
            val raw = powerSamplesWatts[i]
            val validPower = if (isValidPlausibleSample(raw)) raw else null
            sumPrefix[i + 1] = sumPrefix[i] + (validPower ?: 0.0)
            posPrefix[i + 1] = posPrefix[i] + if (validPower != null && validPower > 0.0) 1 else 0
        }
        val result = if (posPrefix[n] == 0) {
            emptyMap()
        } else {
            val map = LinkedHashMap<SensorType, Double>(PowerPhysiologyCalculator.MMP_BENCHMARK_WINDOWS.size)
            for ((sensorType, durationSec) in PowerPhysiologyCalculator.MMP_BENCHMARK_WINDOWS) {
                val windowSamples = maxOf(1, (durationSec.toDouble() / sampleIntervalSec).roundToInt())
                val best = bestFixedWindowMean(n, windowSamples, sumPrefix, posPrefix)
                if (best.isFinite() && best > 0.0 && best <= PowerPhysiologyCalculator.MAX_PLAUSIBLE_POWER_WATTS) {
                    map[sensorType] = best
                }
            }
            map
        }
        return result
    }

    private fun bestFixedWindowMean(
        n: Int,
        windowSamples: Int,
        sumPrefix: DoubleArray,
        posPrefix: IntArray
    ): Double {
        if (n < windowSamples) return 0.0
        var best = 0.0
        for (end in windowSamples..n) {
            val start = end - windowSamples
            if (posPrefix[end] - posPrefix[start] <= 0) continue
            val mean = (sumPrefix[end] - sumPrefix[start]) / windowSamples.toDouble()
            if (mean > best) best = mean
        }
        return best
    }

    private fun computeMmpPeakPowersTimestampAware(
        powerSamplesWatts: List<Double?>,
        timestampsSec: List<Long?>,
        maxGapSec: Long
    ): Map<SensorType, Double> {
        val windows = PowerPhysiologyCalculator.MMP_BENCHMARK_WINDOWS
        val bestPerSensor = DoubleArray(windows.size)
        val segT = ArrayList<Long>()
        val segP = ArrayList<Double>()
        val segPos = ArrayList<Boolean>()

        for (i in powerSamplesWatts.indices) {
            val t = timestampsSec[i]
            val raw = powerSamplesWatts[i]
            val validPower = if (isValidPlausibleSample(raw)) raw else null
            val p = validPower ?: 0.0
            val pos = validPower != null && validPower > 0.0

            if (t == null) {
                flushSegment(segT, segP, segPos, bestPerSensor)
            } else if (!handleDuplicateOrGap(t, p, pos, maxGapSec, segT, segP, segPos, bestPerSensor)) {
                segT.add(t)
                segP.add(p)
                segPos.add(pos)
            }
        }
        flushSegment(segT, segP, segPos, bestPerSensor)

        val result = LinkedHashMap<SensorType, Double>(windows.size)
        for (bIdx in windows.indices) {
            val best = bestPerSensor[bIdx]
            if (best.isFinite() && best > 0.0 && best <= PowerPhysiologyCalculator.MAX_PLAUSIBLE_POWER_WATTS) {
                result[windows[bIdx].first] = best
            }
        }
        return result
    }

    @Suppress("LongParameterList")
    private fun handleDuplicateOrGap(
        t: Long,
        p: Double,
        pos: Boolean,
        maxGapSec: Long,
        segT: ArrayList<Long>,
        segP: ArrayList<Double>,
        segPos: ArrayList<Boolean>,
        bestPerSensor: DoubleArray
    ): Boolean {
        if (segT.isEmpty()) return false
        val dt = t - segT[segT.size - 1]
        var mergedDuplicate = false
        if (dt == 0L) {
            mergeDuplicatePowerSample(p, pos, segP, segPos)
            mergedDuplicate = true
        } else if (dt < 0L || dt > maxGapSec) {
            flushSegment(segT, segP, segPos, bestPerSensor)
        }
        return mergedDuplicate
    }

    private fun mergeDuplicatePowerSample(
        p: Double,
        pos: Boolean,
        segP: ArrayList<Double>,
        segPos: ArrayList<Boolean>
    ) {
        if (p > segP[segP.size - 1]) {
            segP[segP.size - 1] = p
            if (pos) segPos[segPos.size - 1] = true
        }
    }

    private fun flushSegment(
        segT: ArrayList<Long>,
        segP: ArrayList<Double>,
        segPos: ArrayList<Boolean>,
        bestPerSensor: DoubleArray
    ) {
        val m = segT.size
        if (m == 0) return

        val cumT = DoubleArray(m + 1)
        val cumE = DoubleArray(m + 1)
        val cumPos = IntArray(m + 1)
        for (k in 0 until m) {
            val dt = if (k == 0) 1.0 else (segT[k] - segT[k - 1]).toDouble()
            cumT[k + 1] = cumT[k] + dt
            cumE[k + 1] = cumE[k] + segP[k] * dt
            cumPos[k + 1] = cumPos[k] + if (segPos[k]) 1 else 0
        }

        if (cumPos[m] > 0) {
            evaluateSegmentWindows(m, segP, cumT, cumE, cumPos, bestPerSensor)
        }
        segT.clear()
        segP.clear()
        segPos.clear()
    }

    @Suppress("LongParameterList")
    private fun evaluateSegmentWindows(
        m: Int,
        segP: List<Double>,
        cumT: DoubleArray,
        cumE: DoubleArray,
        cumPos: IntArray,
        bestPerSensor: DoubleArray
    ) {
        val totalDuration = cumT[m]
        val windows = PowerPhysiologyCalculator.MMP_BENCHMARK_WINDOWS
        for (bIdx in windows.indices) {
            val w = windows[bIdx].second.toDouble()
            if (totalDuration + DURATION_EPSILON_SEC < w) continue
            var best = bestPerSensor[bIdx]
            best = maxOf(best, bestRightAlignedWindow(m, w, segP, cumT, cumE, cumPos))
            best = maxOf(best, bestLeftAlignedWindow(m, w, totalDuration, segP, cumT, cumE, cumPos))
            bestPerSensor[bIdx] = best
        }
    }

    @Suppress("LongParameterList")
    private fun bestRightAlignedWindow(
        m: Int,
        w: Double,
        segP: List<Double>,
        cumT: DoubleArray,
        cumE: DoubleArray,
        cumPos: IntArray
    ): Double {
        var best = 0.0
        var l = 0
        for (r in 0 until m) {
            val endTime = cumT[r + 1]
            if (endTime + DURATION_EPSILON_SEC < w) continue
            val startTime = (endTime - w).coerceAtLeast(0.0)
            while (l < r && cumT[l + 1] <= startTime) l++
            if (cumPos[r + 1] - cumPos[l] > 0) {
                val startEnergy = cumE[l] + (startTime - cumT[l]) * segP[l]
                val mean = (cumE[r + 1] - startEnergy) / w
                if (mean > best) best = mean
            }
        }
        return best
    }

    @Suppress("LongParameterList")
    private fun bestLeftAlignedWindow(
        m: Int,
        w: Double,
        totalDuration: Double,
        segP: List<Double>,
        cumT: DoubleArray,
        cumE: DoubleArray,
        cumPos: IntArray
    ): Double {
        var best = 0.0
        var r = 0
        for (lIdx in 0 until m) {
            val endTime = cumT[lIdx] + w
            if (endTime > totalDuration + DURATION_EPSILON_SEC) break
            val clampedEnd = endTime.coerceAtMost(totalDuration)
            while (r < m - 1 && cumT[r + 1] < clampedEnd) r++
            if (cumPos[r + 1] - cumPos[lIdx] > 0) {
                val endEnergy = cumE[r] + (clampedEnd - cumT[r]) * segP[r]
                val mean = (endEnergy - cumE[lIdx]) / w
                if (mean > best) best = mean
            }
        }
        return best
    }
}
