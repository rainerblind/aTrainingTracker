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

import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import org.junit.Assert.*
import org.junit.Test

// Linked test specs: TST-UI-382, TST-UI-383, TST-UI-443
class TelemetryHistogramCalculatorTest {

    private val hrThresholds = HeartRateZoneThresholds(
        z1Max = 130,
        z2Max = 150,
        z3Max = 165,
        z4Max = 180
    )

    private val pwrThresholds = PowerZoneThresholds(
        z1Max = 150,
        z2Max = 200,
        z3Max = 250,
        z4Max = 300,
        z5Max = 350,
        z6Max = 450
    )

    @Test
    fun testCalculateHeartRateHistogram_binsCorrectlyAt2Bpm() {
        // Samples at 140 bpm for 4 seconds, 142 bpm for 6 seconds
        val samples = listOf(
            ZoneSample(timeActiveSec = 0L, value = 140),
            ZoneSample(timeActiveSec = 4L, value = 142),
            ZoneSample(timeActiveSec = 9L, value = 142) // dt=5s, plus last sample default 1s = 6s
        )

        val result = TelemetryHistogramCalculator.calculateHeartRateHistogram(samples, hrThresholds)
        assertNotNull(result)
        val data = result!!

        assertEquals(2, data.binWidth)
        assertEquals(140, data.dataMin)
        assertEquals(144, data.dataMax)
        assertEquals(2, data.bins.size)
        assertEquals(10L, data.totalActiveTimeSec) // 4s + 5s + 1s = 10s

        val bin0 = data.bins[0]
        assertEquals(140, bin0.rangeMin)
        assertEquals(142, bin0.rangeMax)
        assertEquals(4L, bin0.durationSec)
        assertEquals(2, bin0.zoneIndex) // Midpoint 141 -> Z2 (131..150)
        assertEquals(TTColor.Zone2, bin0.color)

        val bin1 = data.bins[1]
        assertEquals(142, bin1.rangeMin)
        assertEquals(144, bin1.rangeMax)
        assertEquals(6L, bin1.durationSec)
        assertEquals(2, bin1.zoneIndex) // Midpoint 143 -> Z2 (131..150)
        assertEquals(TTColor.Zone2, bin1.color)

        // Percentage sum
        val totalPct = data.bins.sumOf { it.percentage.toDouble() }
        assertEquals(100.0, totalPct, 0.1)
    }

    @Test
    fun testCalculatePowerHistogram_binsCorrectlyAt10W() {
        val samples = listOf(
            ZoneSample(timeActiveSec = 0L, value = 185), // bin 180..190 (Z2)
            ZoneSample(timeActiveSec = 5L, value = 265), // bin 260..270 (Z4)
            ZoneSample(timeActiveSec = 8L, value = 265)  // 3s + 1s = 4s
        )

        val result = TelemetryHistogramCalculator.calculatePowerHistogram(samples, pwrThresholds)
        assertNotNull(result)
        val data = result!!

        assertEquals(10, data.binWidth)
        assertEquals(180, data.dataMin)
        assertEquals(270, data.dataMax)
        assertEquals(9, data.bins.size) // 180..190, 190..200, ... 260..270
        assertEquals(9L, data.totalActiveTimeSec)

        val firstBin = data.bins[0]
        assertEquals(180, firstBin.rangeMin)
        assertEquals(190, firstBin.rangeMax)
        assertEquals(5L, firstBin.durationSec)
        assertEquals(2, firstBin.zoneIndex) // Midpoint 185 -> Z2 (151..200)
        assertEquals(TTColor.Zone2, firstBin.color)

        val lastBin = data.bins.last()
        assertEquals(260, lastBin.rangeMin)
        assertEquals(270, lastBin.rangeMax)
        assertEquals(4L, lastBin.durationSec)
        assertEquals(4, lastBin.zoneIndex) // Midpoint 265 -> Z4 (251..300)
        assertEquals(TTColor.Zone4, lastBin.color)
    }

    @Test
    fun testDurationAccumulation_capsIntervalAt5Seconds() {
        val samples = listOf(
            ZoneSample(timeActiveSec = 0L, value = 150),
            ZoneSample(timeActiveSec = 20L, value = 150), // gap of 20s -> capped at 5s
            ZoneSample(timeActiveSec = 22L, value = 150)  // 2s + 1s = 3s
        )

        val result = TelemetryHistogramCalculator.calculateHeartRateHistogram(samples, hrThresholds)
        assertNotNull(result)
        // total should be 5s + 2s + 1s = 8s
        assertEquals(8L, result!!.totalActiveTimeSec)
    }

    @Test
    fun testDegenerateInputs_emptyOrSingleSample() {
        // Empty
        val emptyResult = TelemetryHistogramCalculator.calculateHeartRateHistogram(emptyList(), hrThresholds)
        assertNull(emptyResult)

        // Non-positive values
        val zeroResult = TelemetryHistogramCalculator.calculateHeartRateHistogram(
            listOf(ZoneSample(0L, 0), ZoneSample(1L, -5)),
            hrThresholds
        )
        assertNull(zeroResult)

        // Single sample
        val singleSampleResult = TelemetryHistogramCalculator.calculateHeartRateHistogram(
            listOf(ZoneSample(10L, 160)),
            hrThresholds
        )
        assertNotNull(singleSampleResult)
        assertEquals(1, singleSampleResult!!.bins.size)
        assertEquals(1L, singleSampleResult.totalActiveTimeSec)
        assertEquals(1L, singleSampleResult.bins[0].durationSec)
        assertEquals(100f, singleSampleResult.bins[0].percentage, 0.01f)
    }

    @Test
    fun testBinZoneColorAssignment_evaluatesBinMidpoint() {
        // Thresholds: Z1 <= 130, Z2 <= 150, Z3 <= 165, Z4 <= 180, Z5 > 180
        val samples = listOf(
            ZoneSample(timeActiveSec = 0L, value = 129), // bin 128..130 -> midpoint 129 <= 130 -> Z1
            ZoneSample(timeActiveSec = 2L, value = 131), // bin 130..132 -> midpoint 131 > 130 -> Z2
            ZoneSample(timeActiveSec = 4L, value = 165), // bin 164..166 -> midpoint 165 <= 165 -> Z3
            ZoneSample(timeActiveSec = 6L, value = 181), // bin 180..182 -> midpoint 181 > 180 -> Z5
            ZoneSample(timeActiveSec = 8L, value = 181)
        )

        val result = TelemetryHistogramCalculator.calculateHeartRateHistogram(samples, hrThresholds)
        assertNotNull(result)
        val data = result!!

        val z1Bin = data.bins.first { it.rangeMin == 128 }
        assertEquals(1, z1Bin.zoneIndex)
        assertEquals(TTColor.Zone1, z1Bin.color)

        val z2Bin = data.bins.first { it.rangeMin == 130 }
        assertEquals(2, z2Bin.zoneIndex)
        assertEquals(TTColor.Zone2, z2Bin.color)

        val z3Bin = data.bins.first { it.rangeMin == 164 }
        assertEquals(3, z3Bin.zoneIndex)
        assertEquals(TTColor.Zone3, z3Bin.color)

        val z5Bin = data.bins.first { it.rangeMin == 180 }
        assertEquals(5, z5Bin.zoneIndex)
        assertEquals(TTColor.Zone5, z5Bin.color)
    }

    @Test
    fun testCalculatePowerHistogram_zoneBoundaryCutoffSnappingAndFallback_tst_ui_382_1() {
        // Dataset A: 99% of duration spent <= 380 W (falls in Zone 6: 350..450 W), spikes up to 940 W
        val samplesA = mutableListOf<ZoneSample>()
        var t = 0L
        // 180 samples at 200 W (900s)
        repeat(180) {
            samplesA.add(ZoneSample(timeActiveSec = t, value = 200))
            t += 5L
        }
        // 18 samples at 375 W (bin 370..380 -> rangeMax 380 W, 90s -> reaches 990s = 99.0%)
        repeat(18) {
            samplesA.add(ZoneSample(timeActiveSec = t, value = 375))
            t += 5L
        }
        // Spikes at 940 W (10s -> total 1000s)
        samplesA.add(ZoneSample(timeActiveSec = t, value = 940))
        t += 5L
        samplesA.add(ZoneSample(timeActiveSec = t, value = 940))
        t += 5L
        samplesA.add(ZoneSample(timeActiveSec = t, value = 940))

        val dataA = TelemetryHistogramCalculator.calculatePowerHistogram(samplesA, pwrThresholds)
        assertNotNull(dataA)
        // Candidate 380 W falls in Zone 6 (350 < 380 <= 450) -> snaps to z6Max = 450 W (REQ-UI-419.1)
        assertEquals(450, dataA!!.tailCutoff)

        // Dataset B: 99% of duration spent <= 220 W, spikes up to 800 W (floored at z4Max = 300)
        val samplesB = mutableListOf<ZoneSample>()
        t = 0L
        repeat(180) {
            samplesB.add(ZoneSample(timeActiveSec = t, value = 150))
            t += 5L
        }
        repeat(18) {
            samplesB.add(ZoneSample(timeActiveSec = t, value = 215)) // bin 210..220 -> rangeMax 220
            t += 5L
        }
        samplesB.add(ZoneSample(timeActiveSec = t, value = 800))
        t += 5L
        samplesB.add(ZoneSample(timeActiveSec = t, value = 800))
        t += 5L
        samplesB.add(ZoneSample(timeActiveSec = t, value = 800))

        val dataB = TelemetryHistogramCalculator.calculatePowerHistogram(samplesB, pwrThresholds)
        assertNotNull(dataB)
        // Candidate 220 W floored at z4Max = 300 W -> snaps to z4Max = 300 W
        assertEquals(300, dataB!!.tailCutoff)

        // Dataset C: 99% of duration spent in Zone 5 (320 W, where z4Max=300, z5Max=350)
        val samplesC = mutableListOf<ZoneSample>()
        t = 0L
        repeat(180) {
            samplesC.add(ZoneSample(timeActiveSec = t, value = 200))
            t += 5L
        }
        repeat(18) {
            samplesC.add(ZoneSample(timeActiveSec = t, value = 315)) // bin 310..320 -> rangeMax 320
            t += 5L
        }
        samplesC.add(ZoneSample(timeActiveSec = t, value = 800))
        t += 5L
        samplesC.add(ZoneSample(timeActiveSec = t, value = 800))
        t += 5L
        samplesC.add(ZoneSample(timeActiveSec = t, value = 800))

        val dataC = TelemetryHistogramCalculator.calculatePowerHistogram(samplesC, pwrThresholds)
        assertNotNull(dataC)
        // Candidate 320 W falls in Zone 5 (300 < 320 <= 350) -> snaps to z5Max = 350 W
        assertEquals(350, dataC!!.tailCutoff)

        // Dataset D: Candidate exceeds z6Max (450 W) -> falls back to 50 W multiple rounding
        val samplesD = mutableListOf<ZoneSample>()
        t = 0L
        repeat(180) {
            samplesD.add(ZoneSample(timeActiveSec = t, value = 200))
            t += 5L
        }
        repeat(18) {
            samplesD.add(ZoneSample(timeActiveSec = t, value = 515)) // bin 510..520 -> rangeMax 520 W
            t += 5L
        }
        samplesD.add(ZoneSample(timeActiveSec = t, value = 1000))
        t += 5L
        samplesD.add(ZoneSample(timeActiveSec = t, value = 1000))
        t += 5L
        samplesD.add(ZoneSample(timeActiveSec = t, value = 1000))

        val dataD = TelemetryHistogramCalculator.calculatePowerHistogram(samplesD, pwrThresholds)
        assertNotNull(dataD)
        // Candidate 520 W > z6Max (450 W) -> rounds up to 550 W (nearest 50 W multiple)
        assertEquals(550, dataD!!.tailCutoff)

        // Dataset E: Bin width alignment with non-round zone boundary
        val customThresholds = pwrThresholds.copy(z5Max = 336)
        val dataE = TelemetryHistogramCalculator.calculatePowerHistogram(samplesC, customThresholds, binWidth = 10)
        assertNotNull(dataE)
        // Snaps to z5Max = 336 W, aligned to binWidth 10 W -> 340 W
        assertEquals(340, dataE!!.tailCutoff)
    }

    @Test
    fun testCalculatePowerHistogram_gatingAndHeartRateParity_tst_ui_382_2() {
        // Gating 1 Violation: < 100 W in tail (P99 = 300, dataMax = 370 -> tailWidth = 70 < 100)
        val samplesGating1 = mutableListOf<ZoneSample>()
        var t = 0L
        repeat(180) {
            samplesGating1.add(ZoneSample(timeActiveSec = t, value = 200))
            t += 5L
        }
        repeat(18) {
            samplesGating1.add(ZoneSample(timeActiveSec = t, value = 295)) // bin 290..300 -> rangeMax 300
            t += 5L
        }
        samplesGating1.add(ZoneSample(timeActiveSec = t, value = 370))
        t += 5L
        samplesGating1.add(ZoneSample(timeActiveSec = t, value = 370))

        val dataGating1 = TelemetryHistogramCalculator.calculatePowerHistogram(samplesGating1, pwrThresholds)
        assertNotNull(dataGating1)
        assertNull(dataGating1!!.tailCutoff)
        assertNull(dataGating1.sprintTail)

        // Gating 2 Violation: < 25% tail excess (P99 = 380 -> tailCutoff = 450, dataMax = 560 -> 560 / 450 = 1.244 < 1.25)
        val samplesGating2 = mutableListOf<ZoneSample>()
        t = 0L
        repeat(150) {
            samplesGating2.add(ZoneSample(timeActiveSec = t, value = 250))
            t += 5L
        }
        repeat(47) {
            samplesGating2.add(ZoneSample(timeActiveSec = t, value = 375)) // bin 370..380 -> rangeMax 380 -> tailCutoff = 450
            t += 5L
        }
        samplesGating2.add(ZoneSample(timeActiveSec = t, value = 555)) // maxVal = 555 -> dataMax = 560. tailWidth = 560 - 450 = 110 >= 100, but 560 < 450 * 1.25 (562.5)
        t += 5L
        samplesGating2.add(ZoneSample(timeActiveSec = t, value = 555))

        val dataGating2 = TelemetryHistogramCalculator.calculatePowerHistogram(samplesGating2, pwrThresholds)
        assertNotNull(dataGating2)
        assertNull(dataGating2!!.tailCutoff)
        assertNull(dataGating2.sprintTail)

        // Heart Rate Parity: Heart Rate telemetry never folds into sprint tail
        val hrSamples = listOf(
            ZoneSample(timeActiveSec = 0L, value = 90),
            ZoneSample(timeActiveSec = 100L, value = 140),
            ZoneSample(timeActiveSec = 200L, value = 180)
        )
        val hrData = TelemetryHistogramCalculator.calculateHeartRateHistogram(hrSamples, hrThresholds)
        assertNotNull(hrData)
        assertNull(hrData!!.tailCutoff)
        assertNull(hrData.sprintTail)
    }

    @Test
    fun testCalculatePowerHistogram_mainAndSprintTailAggregation_tst_ui_382_3() {
        val samples = mutableListOf<ZoneSample>()
        var t = 0L

        // Sample 0 at 5 W (so dataMin = 0 W)
        samples.add(ZoneSample(timeActiveSec = 0L, value = 5))
        t = 5L

        // 679 samples at 200 W (3395s) + 20 samples at 375 W (100s) = 3500s in 0..450 W
        // P99 will fall in bin 370..380 (rangeMax 380 -> rawCutoff in Zone 6 -> snaps to z6Max 450)
        repeat(679) {
            samples.add(ZoneSample(timeActiveSec = t, value = 200))
            t += 5L
        }
        repeat(20) {
            samples.add(ZoneSample(timeActiveSec = t, value = 375))
            t += 5L
        }

        // Tail: 450..940 W for 50s
        // 9 samples at 850 W with dt = 5s (45s)
        repeat(9) {
            samples.add(ZoneSample(timeActiveSec = t, value = 850))
            t += 5L
        }
        // 1 sample at 935 W with dt = 4s
        samples.add(ZoneSample(timeActiveSec = t, value = 935))
        t += 4L
        // 1 last sample at 935 W with default 1s
        samples.add(ZoneSample(timeActiveSec = t, value = 935))

        val result = TelemetryHistogramCalculator.calculatePowerHistogram(samples, pwrThresholds)
        assertNotNull(result)
        val data = result!!

        assertEquals(3550L, data.totalActiveTimeSec)
        assertEquals(450, data.tailCutoff)

        // 1. Inspect Main View Dataset
        // Regular bins span 0..450 W (45 bins) + 1 overflow bin = 46 bins
        assertEquals(46, data.bins.size)
        val overflowBin = data.bins.last()
        assertTrue(overflowBin.isOverflow)
        assertFalse(overflowBin.isReturn)
        assertEquals(45, overflowBin.binIndex)
        assertEquals(450, overflowBin.rangeMin)
        assertEquals(940, overflowBin.rangeMax)
        assertEquals(50L, overflowBin.durationSec)
        assertEquals(7, overflowBin.zoneIndex)
        assertEquals(TTColor.Zone7, overflowBin.color)

        // Conservation of duration & percentage in Main View
        val mainDurationSum = data.bins.sumOf { it.durationSec }
        assertEquals(3550L, mainDurationSum)
        val mainPctSum = data.bins.sumOf { it.percentage.toDouble() }
        assertEquals(100.0, mainPctSum, 0.1)

        // 2. Inspect Sprint Tail Dataset
        val sprintTail = data.sprintTail
        assertNotNull(sprintTail)
        assertEquals(450, sprintTail!!.dataMin)
        assertEquals(940, sprintTail.dataMax)

        // Bin 0 is the Return Bin
        val returnBin = sprintTail.bins.first()
        assertTrue(returnBin.isReturn)
        assertFalse(returnBin.isOverflow)
        assertEquals(0, returnBin.binIndex)
        assertEquals(0, returnBin.rangeMin)
        assertEquals(450, returnBin.rangeMax)
        assertEquals(3500L, returnBin.durationSec)
        assertEquals((3500.0 / 3550.0) * 100.0, returnBin.percentage.toDouble(), 0.1)

        // Remaining bins are 10 W sprint bins from 450 to 940 W (49 bins) -> total 50 bins
        assertEquals(50, sprintTail.bins.size)
        val sprintBins = sprintTail.bins.drop(1)
        assertEquals(49, sprintBins.size)
        assertEquals(450, sprintBins.first().rangeMin)
        assertEquals(940, sprintBins.last().rangeMax)

        // Conservation of duration & percentage in Sprint Tail View
        val tailDurationSum = sprintTail.bins.sumOf { it.durationSec }
        assertEquals(3550L, tailDurationSum)
        val tailPctSum = sprintTail.bins.sumOf { it.percentage.toDouble() }
        assertEquals(100.0, tailPctSum, 0.1)
    }

    @Test
    fun testCalculatePowerHistogram_mapsZone6AndZone7Correctly_tst_ui_383_1() {
        // Power thresholds: Z1<=150, Z2<=200, Z3<=250, Z4<=300, Z5<=350, Z6<=450, Z7>450
        val samples = listOf(
            ZoneSample(timeActiveSec = 0L, value = 140), // Z1 (midpoint 145)
            ZoneSample(timeActiveSec = 2L, value = 180), // Z2 (midpoint 185)
            ZoneSample(timeActiveSec = 4L, value = 220), // Z3 (midpoint 225)
            ZoneSample(timeActiveSec = 6L, value = 280), // Z4 (midpoint 285)
            ZoneSample(timeActiveSec = 8L, value = 330), // Z5 (midpoint 335)
            ZoneSample(timeActiveSec = 10L, value = 380), // Z6 (midpoint 385 -> 351..450 -> Z6)
            ZoneSample(timeActiveSec = 12L, value = 520), // Z7 (midpoint 525 -> >450 -> Z7)
            ZoneSample(timeActiveSec = 14L, value = 520)  // 2s + 1s = 3s
        )

        val result = TelemetryHistogramCalculator.calculatePowerHistogram(samples, pwrThresholds)
        assertNotNull(result)
        val data = result!!

        // Find bin for 380 W (380..390, midpoint 385)
        val z6Bin = data.bins.first { it.rangeMin == 380 }
        assertEquals(6, z6Bin.zoneIndex)
        assertEquals(TTColor.Zone6, z6Bin.color)

        // Find bin for 520 W (520..530, midpoint 525)
        val z7Bin = data.bins.first { it.rangeMin == 520 }
        assertEquals(7, z7Bin.zoneIndex)
        assertEquals(TTColor.Zone7, z7Bin.color)

        // Conservation of duration and percentage
        val totalDuration = data.bins.sumOf { it.durationSec }
        assertEquals(15L, totalDuration)
        val totalPct = data.bins.sumOf { it.percentage.toDouble() }
        assertEquals(100.0, totalPct, 0.1)
    }

    @Test
    fun testCalculatePowerHistogram_overflowBinReflectsPeakSprintZone_tst_ui_383_1() {
        // Case A: Tail with samples reaching Zone 6 only (e.g. 440 W, where z5Max=350, z6Max=450)
        val samplesZone6Tail = mutableListOf<ZoneSample>()
        var t = 0L
        repeat(180) {
            samplesZone6Tail.add(ZoneSample(timeActiveSec = t, value = 200))
            t += 5L
        }
        repeat(18) {
            samplesZone6Tail.add(ZoneSample(timeActiveSec = t, value = 300)) // z4Max = 300 -> tailCutoff = 350
            t += 5L
        }
        // Tail samples at 440 W (Zone 6, <= 450 W)
        samplesZone6Tail.add(ZoneSample(timeActiveSec = t, value = 440))
        t += 5L
        samplesZone6Tail.add(ZoneSample(timeActiveSec = t, value = 440))
        t += 5L
        samplesZone6Tail.add(ZoneSample(timeActiveSec = t, value = 440))

        val dataZ6 = TelemetryHistogramCalculator.calculatePowerHistogram(samplesZone6Tail, pwrThresholds)
        assertNotNull(dataZ6)
        if (dataZ6!!.tailCutoff != null) {
            val overflow = dataZ6.bins.last()
            assertTrue(overflow.isOverflow)
            assertEquals(6, overflow.zoneIndex)
            assertEquals(TTColor.Zone6, overflow.color)
        }

        // Case B: Tail with samples reaching Zone 7 (e.g. 600 W > 450 W)
        val samplesZone7Tail = mutableListOf<ZoneSample>()
        t = 0L
        repeat(180) {
            samplesZone7Tail.add(ZoneSample(timeActiveSec = t, value = 200))
            t += 5L
        }
        repeat(18) {
            samplesZone7Tail.add(ZoneSample(timeActiveSec = t, value = 300))
            t += 5L
        }
        // Tail samples at 600 W (Zone 7, > 450 W)
        samplesZone7Tail.add(ZoneSample(timeActiveSec = t, value = 600))
        t += 5L
        samplesZone7Tail.add(ZoneSample(timeActiveSec = t, value = 600))
        t += 5L
        samplesZone7Tail.add(ZoneSample(timeActiveSec = t, value = 600))

        val dataZ7 = TelemetryHistogramCalculator.calculatePowerHistogram(samplesZone7Tail, pwrThresholds)
        assertNotNull(dataZ7)
        assertNotNull(dataZ7!!.tailCutoff)
        val overflowZ7 = dataZ7.bins.last()
        assertTrue(overflowZ7.isOverflow)
        assertEquals(7, overflowZ7.zoneIndex)
        assertEquals(TTColor.Zone7, overflowZ7.color)
    }

    @Test
    fun testLinearBins_unfoldsSprintTailSequenceCorrectly_tst_ui_443_1() {
        // Case A: Linear histogram without sprint tail (sprintTail == null)
        val linearBinsList = listOf(
            TelemetryHistogramBin(
                binIndex = 0,
                rangeMin = 100,
                rangeMax = 110,
                durationSec = 20L,
                percentage = 50f,
                zoneIndex = 1,
                color = TTColor.Zone1
            ),
            TelemetryHistogramBin(
                binIndex = 1,
                rangeMin = 110,
                rangeMax = 120,
                durationSec = 20L,
                percentage = 50f,
                zoneIndex = 1,
                color = TTColor.Zone1
            )
        )
        val linearData = TelemetryHistogramData(
            binWidth = 10,
            dataMin = 100,
            dataMax = 120,
            totalActiveTimeSec = 40L,
            bins = linearBinsList,
            sprintTail = null
        )
        assertEquals("linearBins must return bins unchanged when sprintTail is null",
            linearBinsList, linearData.linearBins)

        // Case B: Power histogram with folded sprint tail (sprintTail != null)
        val samplesZone7Tail = mutableListOf<ZoneSample>()
        var t = 0L
        repeat(180) {
            samplesZone7Tail.add(ZoneSample(timeActiveSec = t, value = 200))
            t += 5L
        }
        repeat(18) {
            samplesZone7Tail.add(ZoneSample(timeActiveSec = t, value = 300))
            t += 5L
        }
        // Sprint tail samples reaching 600 W (rare spikes < 1.5% of workout time)
        repeat(3) {
            samplesZone7Tail.add(ZoneSample(timeActiveSec = t, value = 600))
            t += 5L
        }

        val foldedData = TelemetryHistogramCalculator.calculatePowerHistogram(samplesZone7Tail, pwrThresholds)
        assertNotNull(foldedData)
        assertNotNull("Sprint tail must be present", foldedData!!.sprintTail)
        assertTrue("Main bins must include overflow bin", foldedData.bins.any { it.isOverflow })
        assertTrue("Sprint tail must include return bin", foldedData.sprintTail!!.bins.any { it.isReturn })

        val linearBins = foldedData.linearBins
        assertTrue("linearBins must have more elements than folded main bins",
            linearBins.size > foldedData.bins.size)
        assertTrue("linearBins must NOT contain any overflow bins",
            linearBins.none { it.isOverflow })
        assertTrue("linearBins must NOT contain any return bins",
            linearBins.none { it.isReturn })

        // Check continuity across [dataMin, dataMax]
        assertEquals(foldedData.dataMin, linearBins.first().rangeMin)
        assertEquals(foldedData.dataMax, linearBins.last().rangeMax)
        for (i in 0 until linearBins.size - 1) {
            assertEquals("Bins must be contiguous", linearBins[i].rangeMax, linearBins[i + 1].rangeMin)
        }

        // Duration conservation across linearBins
        val totalDurationLinear = linearBins.sumOf { it.durationSec }
        assertEquals(foldedData.totalActiveTimeSec, totalDurationLinear)

        // Percentage conservation
        val totalPctLinear = linearBins.sumOf { it.percentage.toDouble() }
        assertEquals(100.0, totalPctLinear, 0.1)
    }

    @Test
    @Tst("TST-STB-039.3")
    fun testCalculateGradeHistogram_filtersNonFiniteAndCapsExtremeBins_TST_STB_039_3() {
        // Pure non-finite or non-positive dt segments return null safely
        val onlyBad = TelemetryHistogramCalculator.calculateGradeHistogram(
            listOf(
                Double.NaN to 10L,
                Double.POSITIVE_INFINITY to 5L,
                Double.NEGATIVE_INFINITY to 5L,
                4.0 to 0L,
                4.0 to -3L
            )
        )
        assertNull("Non-finite / non-positive-duration grade segments must yield null", onlyBad)

        // Mixed finite + extreme glitch values (-1e9, +1e9, Double.MAX_VALUE) must NEVER OOM or throw
        val extreme = TelemetryHistogramCalculator.calculateGradeHistogram(
            listOf(
                Double.NaN to 5L,
                Double.POSITIVE_INFINITY to 5L,
                -1e9 to 10L,
                0.0 to 20L,
                1e9 to 10L,
                Double.MAX_VALUE to 5L
            )
        )
        assertNotNull(extreme)
        assertTrue("Bins must stay <= MAX_HISTOGRAM_BINS", extreme!!.bins.size <= TelemetryHistogramCalculator.MAX_HISTOGRAM_BINS)
        assertEquals(45L, extreme.totalActiveTimeSec)
        assertEquals(45L, extreme.bins.sumOf { it.durationSec })
    }

    @Test
    @Tst("TST-STB-039.3")
    fun testComputeLinearMarginalHistogram_rejectsNaNAndCapsBins_TST_STB_039_3() {
        // NaN values must NOT slip into bin 0
        val bins = TelemetryHistogramCalculator.computeLinearMarginalHistogram(
            values = listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, 5.0),
            timestamps = listOf(0L, 1L, 2L, 3L),
            dataMin = 0.0,
            dataMax = 10.0,
            numBins = 10,
            color = TTColor.Zone2
        )
        assertEquals(10, bins.size)
        assertEquals("NaN must NEVER pollute bin 0", 0L, bins[0].durationSec)
        assertEquals("Only the valid finite sample (5.0) must be counted", 1L, bins.sumOf { it.durationSec })

        // Non-finite bounds or overflowed span return emptyList cleanly
        assertTrue(
            TelemetryHistogramCalculator.computeLinearMarginalHistogram(
                values = listOf(1.0),
                dataMin = Double.NaN,
                dataMax = 10.0,
                color = TTColor.Zone1
            ).isEmpty()
        )
        assertTrue(
            TelemetryHistogramCalculator.computeLinearMarginalHistogram(
                values = listOf(1.0),
                dataMin = -Double.MAX_VALUE,
                dataMax = Double.MAX_VALUE,
                color = TTColor.Zone1
            ).isEmpty()
        )

        // Huge numBins is capped cleanly at MAX_HISTOGRAM_BINS
        val capped = TelemetryHistogramCalculator.computeLinearMarginalHistogram(
            values = listOf(5.0),
            dataMin = 0.0,
            dataMax = 10.0,
            numBins = 1_000_000,
            color = TTColor.Zone3
        )
        assertEquals(TelemetryHistogramCalculator.MAX_HISTOGRAM_BINS, capped.size)
    }

    @Test
    @Tst("TST-STB-039.3")
    fun testCalculatePowerHistogram_extremeIntMaxSpikeCapsBinsWithoutOverflow_TST_STB_039_3() {
        val samples = listOf(
            ZoneSample(timeActiveSec = 0L, value = 200),
            ZoneSample(timeActiveSec = 5L, value = 250),
            ZoneSample(timeActiveSec = 10L, value = Int.MAX_VALUE)
        )
        val result = TelemetryHistogramCalculator.calculatePowerHistogram(samples, pwrThresholds)
        assertNotNull(result)
        assertTrue(
            "Power histogram bins must stay <= MAX_HISTOGRAM_BINS on Int.MAX_VALUE spike",
            result!!.bins.size <= TelemetryHistogramCalculator.MAX_HISTOGRAM_BINS
        )
        assertEquals(11L, result.totalActiveTimeSec)
    }
}
