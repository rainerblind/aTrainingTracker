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

import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests for [PowerOutlierClassifier] (`REQ-DAT-053.5`, `REQ-DAT-053.6`, `TST-DAT-053.6`, `ATT-10641`).
 */
class PowerOutlierClassifierTest {

    @Test
    @Tst("TST-DAT-053.6")
    fun tenXCorruptedTcxRide_bike2home38_classifiedAsHardOutlierWithAllReasons() {
        // Real-world beta evidence: 10x corrupted TCX (mean ~1667W, max 4153W, WP 2516W @ 134 bpm,
        // with 5s peak inside [1500, 2500]W that previously survived isPlausiblePrPower(5, ...))
        val samples = buildList<Double?> {
            repeat(600) { add(2480.0) } // 10x samples surviving <= 2500 W cap
            repeat(600) { add(3200.0) } // > 2500 W contamination
            add(4153.0)
        }
        val peaks = PowerPhysiologyCalculator.computeMmpPeakPowers(samples)
        assertTrue(
            "Corrupted 5s peak (~2480 W) survives per-sample 2500 W cap in isolation",
            (peaks[SensorType.POWER_PEAK_5S] ?: 0.0) in 2400.0..2500.0
        )

        val result = PowerOutlierClassifier.classifyHardOutlier(
            PowerOutlierInput(
                powerSamplesWatts = samples,
                peak1mWatts = peaks[SensorType.POWER_PEAK_1M],
                peak5mWatts = peaks[SensorType.POWER_PEAK_5M],
                peak20mWatts = peaks[SensorType.POWER_PEAK_20M],
                activeDurationSec = samples.size,
                avgPowerWatts = 1667.0,
                normalizedPowerWatts = 2516.0,
                avgHrBpm = 134.0
            )
        )

        assertTrue("10x corrupted workout MUST be classified as Hard Outlier", result.isHardOutlier)
        assertTrue(HardOutlierReason.PEAK_1M_EXCEEDED in result.reasons)
        assertTrue(HardOutlierReason.PEAK_5M_EXCEEDED in result.reasons)
        assertTrue(HardOutlierReason.AVG_POWER_EXCEEDED in result.reasons)
        assertTrue(HardOutlierReason.RAW_SAMPLE_CONTAMINATION in result.reasons)
        assertTrue(HardOutlierReason.EFFICIENCY_FACTOR_IMPOSSIBLE in result.reasons)
        assertEquals(601, result.aboveCeilingSampleCount)
        assertEquals(1201, result.nonZeroPowerSampleCount)
    }

    @Test
    @Tst("TST-DAT-053.6")
    fun eliteTrackSprinterAndWorldTourClimber_notFlaggedAsHardOutlier() {
        val trackSprinter = PowerOutlierClassifier.classifyHardOutlier(
            PowerOutlierInput(
                peak1mWatts = 950.0,
                peak5mWatts = 480.0,
                peak20mWatts = 360.0,
                activeDurationSec = 1800,
                avgPowerWatts = 340.0,
                normalizedPowerWatts = 416.0,
                avgHrBpm = 160.0 // EF = 2.6 W/bpm
            )
        )
        assertFalse("Elite track sprinter MUST NOT be flagged", trackSprinter.isHardOutlier)
        assertTrue(trackSprinter.reasons.isEmpty())

        val worldTourClimber = PowerOutlierClassifier.classifyHardOutlier(
            PowerOutlierInput(
                peak1mWatts = 780.0,
                peak5mWatts = 580.0,
                peak20mWatts = 490.0,
                activeDurationSec = 3600,
                avgPowerWatts = 440.0,
                normalizedPowerWatts = 496.0,
                avgHrBpm = 160.0 // EF = 3.1 W/bpm
            )
        )
        assertFalse("World-Tour climber MUST NOT be flagged", worldTourClimber.isHardOutlier)
        assertTrue(worldTourClimber.reasons.isEmpty())
    }

    @Test
    @Tst("TST-DAT-053.6")
    fun sustainedDurationAndAvgPowerAndEfBoundaries_exactThresholdSemantics() {
        // Exact at ceiling -> NOT flagged
        val atCeilings = PowerOutlierClassifier.classifyHardOutlier(
            PowerOutlierInput(
                peak1mWatts = 1200.0,
                peak5mWatts = 700.0,
                peak20mWatts = 600.0,
                activeDurationSec = 600,
                avgPowerWatts = 600.0,
                normalizedPowerWatts = 600.0,
                avgHrBpm = 120.0 // EF = 5.0 exactly
            )
        )
        assertFalse("Exact ceilings must remain valid", atCeilings.isHardOutlier)

        // Strictly above each ceiling -> flagged
        assertTrue(
            HardOutlierReason.PEAK_1M_EXCEEDED in PowerOutlierClassifier.classifyHardOutlier(
                PowerOutlierInput(peak1mWatts = 1200.1)
            ).reasons
        )
        assertTrue(
            HardOutlierReason.PEAK_5M_EXCEEDED in PowerOutlierClassifier.classifyHardOutlier(
                PowerOutlierInput(peak5mWatts = 700.1)
            ).reasons
        )
        assertTrue(
            HardOutlierReason.PEAK_20M_EXCEEDED in PowerOutlierClassifier.classifyHardOutlier(
                PowerOutlierInput(peak20mWatts = 600.1)
            ).reasons
        )

        // Avg power > 600 W gated on activeDurationSec >= 600
        assertFalse(
            PowerOutlierClassifier.classifyHardOutlier(
                PowerOutlierInput(activeDurationSec = 599, avgPowerWatts = 650.0)
            ).isHardOutlier
        )
        assertTrue(
            HardOutlierReason.AVG_POWER_EXCEEDED in PowerOutlierClassifier.classifyHardOutlier(
                PowerOutlierInput(activeDurationSec = 600, avgPowerWatts = 600.1)
            ).reasons
        )

        // EF > 5.0 gated on activeDurationSec >= 600 AND avgHrBpm >= 100
        assertFalse(
            PowerOutlierClassifier.classifyHardOutlier(
                PowerOutlierInput(activeDurationSec = 599, normalizedPowerWatts = 550.0, avgHrBpm = 100.0)
            ).isHardOutlier
        )
        assertFalse(
            PowerOutlierClassifier.classifyHardOutlier(
                PowerOutlierInput(activeDurationSec = 600, normalizedPowerWatts = 550.0, avgHrBpm = 99.9)
            ).isHardOutlier
        )
        assertTrue(
            HardOutlierReason.EFFICIENCY_FACTOR_IMPOSSIBLE in PowerOutlierClassifier.classifyHardOutlier(
                PowerOutlierInput(activeDurationSec = 600, normalizedPowerWatts = 501.0, avgHrBpm = 100.0)
            ).reasons
        )
    }

    @Test
    @Tst("TST-DAT-053.6")
    fun isolatedAntPlusSpikes_neverTaintWorkout_whileSustainedContaminationDoes() {
        // AC-3: 1 isolated 3000 W spike out of 3600 normal 200 W samples
        val single3000Spike = MutableList<Double?>(3600) { 200.0 }.apply { this[100] = 3000.0 }
        val rSingle3000 = PowerOutlierClassifier.classifyHardOutlier(
            PowerOutlierInput(
                powerSamplesWatts = single3000Spike,
                activeDurationSec = 3600,
                avgPowerWatts = 200.8,
                avgHrBpm = 133.3 // EF = 1.5
            )
        )
        assertFalse("Single 3000 W spike MUST NOT taint workout", rSingle3000.isHardOutlier)

        // Extreme single 65535 W ANT+ spike out of 600 samples must also stay immune in avg/EF checks
        val single65535Spike = MutableList<Double?>(600) { 200.0 }.apply { this[10] = 65535.0 }
        val rSingle65535 = PowerOutlierClassifier.classifyHardOutlier(
            PowerOutlierInput(
                powerSamplesWatts = single65535Spike,
                activeDurationSec = 600,
                avgPowerWatts = 308.9,
                normalizedPowerWatts = 8000.0, // raw unclipped NP would have poisoned EF without plausible-sample guard
                avgHrBpm = 135.0
            )
        )
        assertFalse("Single 65535 W glitch MUST NOT poison avgPower or EF", rSingle65535.isHardOutlier)

        // 4 samples > 2500 W out of 100 (4% > 0.5%, but count 4 < 5) -> NOT contaminated
        val fourSpikes = MutableList<Double?>(100) { 200.0 }.apply { repeat(4) { this[it] = 3000.0 } }
        assertFalse(
            PowerOutlierClassifier.classifyHardOutlier(
                PowerOutlierInput(powerSamplesWatts = fourSpikes, activeDurationSec = 100)
            ).isHardOutlier
        )

        // 5 samples > 2500 W out of 1000 non-zero (exact 0.500%, not strictly > 0.5%) -> NOT contaminated
        val exactHalfPct = MutableList<Double?>(1000) { 200.0 }.apply { repeat(5) { this[it] = 2600.0 } }
        assertFalse(
            PowerOutlierClassifier.classifyHardOutlier(
                PowerOutlierInput(powerSamplesWatts = exactHalfPct, activeDurationSec = 1000, avgHrBpm = 140.0)
            ).isHardOutlier
        )

        // 5 samples > 2500 W out of 999 non-zero (0.5005% > 0.5% AND count >= 5) -> CONTAMINATED
        val overHalfPct = MutableList<Double?>(999) { 200.0 }.apply { repeat(5) { this[it] = 2600.0 } }
        val rContaminated = PowerOutlierClassifier.classifyHardOutlier(
            PowerOutlierInput(powerSamplesWatts = overHalfPct, activeDurationSec = 999, avgHrBpm = 140.0)
        )
        assertTrue(rContaminated.isHardOutlier)
        assertTrue(HardOutlierReason.RAW_SAMPLE_CONTAMINATION in rContaminated.reasons)
    }

    @Test
    @Tst("TST-DAT-053.6")
    fun softPersonalBaselineAnomaly_medianEfThresholdAndMinimumHistoryCount() {
        // < 5 baseline rides -> never flagged
        val tooFew = PowerOutlierClassifier.evaluateSoftAnomaly(
            workoutEf = 3.6,
            activeDurationSec = 1800,
            avgHrBpm = 140.0,
            historicalBaselineEfs = listOf(1.4, 1.5, 1.5, 1.6)
        )
        assertFalse(tooFew.isSoftAnomaly)
        assertEquals(4, tooFew.baselineSampleCount)

        // AC-5: >= 5 baseline rides with median 1.5; workout EF = 3.6 (2.4x) -> SOFT_ANOMALY
        val flagged = PowerOutlierClassifier.evaluateSoftAnomaly(
            workoutEf = 3.6,
            activeDurationSec = 1800,
            avgHrBpm = 140.0,
            historicalBaselineEfs = listOf(1.3, 1.4, 1.5, 1.6, 1.7)
        )
        assertTrue(flagged.isSoftAnomaly)
        assertEquals(1.5, flagged.baselineMedianEf!!, 1e-6)
        assertEquals(5, flagged.baselineSampleCount)

        // Exact 2.2x boundary (3.30) -> NOT flagged
        val atBoundary = PowerOutlierClassifier.evaluateSoftAnomaly(
            workoutEf = 3.3,
            activeDurationSec = 1800,
            avgHrBpm = 140.0,
            historicalBaselineEfs = listOf(1.3, 1.4, 1.5, 1.6, 1.7)
        )
        assertFalse(atBoundary.isSoftAnomaly)

        // Even-length baseline median: [1.4, 1.5, 1.6, 1.7, 1.8, 2.0] -> median = 1.65, 2.2*1.65 = 3.63
        val evenBelow = PowerOutlierClassifier.evaluateSoftAnomaly(
            workoutEf = 3.6,
            activeDurationSec = 1800,
            avgHrBpm = 140.0,
            historicalBaselineEfs = listOf(2.0, 1.4, 1.8, 1.5, 1.7, 1.6)
        )
        assertFalse(evenBelow.isSoftAnomaly)
        assertEquals(1.65, evenBelow.baselineMedianEf!!, 1e-6)

        val evenAbove = PowerOutlierClassifier.evaluateSoftAnomaly(
            workoutEf = 3.7,
            activeDurationSec = 1800,
            avgHrBpm = 140.0,
            historicalBaselineEfs = listOf(2.0, 1.4, 1.8, 1.5, 1.7, 1.6)
        )
        assertTrue(evenAbove.isSoftAnomaly)

        // Single-spike-safe EF helper ignores isolated 65535 W sample
        val spikeSamples = MutableList<Double?>(100) { 200.0 }.apply { this[5] = 65535.0 }
        val safeEf = PowerOutlierClassifier.computePlausiblePowerEf(spikeSamples, avgHrBpm = 133.3333)
        assertNotNull(safeEf)
        assertEquals(1.5, safeEf!!, 0.05)

        // PowerOutlierState unknown DB code falls back safely to NONE
        assertEquals(PowerOutlierState.NONE, PowerOutlierState.fromDbCode(99))
    }

    @Test
    @Tst("TST-DAT-053.6")
    fun allNullPowerSamplesList_fallsBackToSessionSummaryMetricsAndEf() {
        val allNullSamples = List<Double?>(900) { null }

        val avgFallback = PowerOutlierClassifier.classifyHardOutlier(
            PowerOutlierInput(
                powerSamplesWatts = allNullSamples,
                activeDurationSec = 900,
                avgPowerWatts = 650.0
            )
        )
        assertTrue("All-null samples MUST fall back to session avgPowerWatts", avgFallback.isHardOutlier)
        assertTrue(HardOutlierReason.AVG_POWER_EXCEEDED in avgFallback.reasons)

        val npEfFallback = PowerOutlierClassifier.classifyHardOutlier(
            PowerOutlierInput(
                powerSamplesWatts = allNullSamples,
                activeDurationSec = 900,
                avgPowerWatts = 450.0,
                normalizedPowerWatts = 750.0,
                avgHrBpm = 140.0 // EF = 5.36 > 5.0
            )
        )
        assertTrue("All-null samples MUST fall back to session normalizedPowerWatts for EF", npEfFallback.isHardOutlier)
        assertTrue(HardOutlierReason.EFFICIENCY_FACTOR_IMPOSSIBLE in npEfFallback.reasons)

        val precomputedEfFallback = PowerOutlierClassifier.classifyHardOutlier(
            PowerOutlierInput(
                powerSamplesWatts = allNullSamples,
                activeDurationSec = 900,
                avgHrBpm = 140.0,
                precomputedPowerEf = 5.4
            )
        )
        assertTrue(
            "All-null samples MUST fall back to precomputedPowerEf",
            precomputedEfFallback.isHardOutlier
        )
        assertTrue(HardOutlierReason.EFFICIENCY_FACTOR_IMPOSSIBLE in precomputedEfFallback.reasons)

        val fallbackEf = PowerOutlierClassifier.computePlausiblePowerEf(
            powerSamplesWatts = allNullSamples,
            avgHrBpm = 140.0,
            fallbackPowerWatts = 504.0
        )
        assertNotNull("computePlausiblePowerEf MUST fall back when all samples are null", fallbackEf)
        assertEquals(3.6, fallbackEf!!, 1e-6)
    }
}
