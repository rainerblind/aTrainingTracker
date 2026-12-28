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

package com.atrainingtracker.trainingtracker.ui.athleteprofile

import com.atrainingtracker.trainingtracker.testing.Tst

import com.atrainingtracker.trainingtracker.database.CardioPowerDynamicsRecord
import com.atrainingtracker.trainingtracker.database.CardioPowerTrendSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [CardioPowerTrendsPlotMath] (REQ-REV-011 / TST-REV-012.3).
 */
class CardioPowerTrendsPlotMathTest {

    private fun createSample(
        workoutId: Long,
        timestampMs: Long,
        hr200: Double,
        tau: Double,
        k: Double,
        r2: Double = 0.85
    ): CardioPowerTrendSample {
        val record = CardioPowerDynamicsRecord(
            workoutId = workoutId,
            tauStart = tau,
            hr0Start = hr200 - 200.0 * k,
            kStart = k,
            hr200Start = hr200,
            r2Start = r2,
            rmseStart = 3.0
        )
        return CardioPowerTrendSample(workoutId, timestampMs, record)
    }

    @Test
    @Tst("TST-REV-012.3")
    fun testConvertSamplesToPoints() {
        val baseMs = 1700000000000L
        val s1 = createSample(1L, baseMs + 2000, 145.0, 35.0, 0.20)
        val s2 = createSample(2L, baseMs + 1000, 140.0, 32.0, 0.25)

        val hrPoints = CardioPowerTrendsPlotMath.convertSamplesToPoints(listOf(s1, s2), CardioTrendMetric.HR_200W)
        assertEquals(2, hrPoints.size)
        // Check sorting by timestamp
        assertEquals(2L, hrPoints[0].workoutId)
        assertEquals(140.0, hrPoints[0].value, 0.01)
        assertEquals(1L, hrPoints[1].workoutId)
        assertEquals(145.0, hrPoints[1].value, 0.01)

        val tauPoints = CardioPowerTrendsPlotMath.convertSamplesToPoints(listOf(s1, s2), CardioTrendMetric.TAU)
        assertEquals(32.0, tauPoints[0].value, 0.01)
        assertEquals(35.0, tauPoints[1].value, 0.01)

        val slopePoints = CardioPowerTrendsPlotMath.convertSamplesToPoints(listOf(s1, s2), CardioTrendMetric.SLOPE)
        assertEquals(4.0, slopePoints[0].value, 0.01) // 1 / 0.25 = 4.0 W/bpm
        assertEquals(5.0, slopePoints[1].value, 0.01) // 1 / 0.20 = 5.0 W/bpm
    }

    @Test
    @Tst("TST-REV-012.3")
    fun testRollingTrendCalculation() {
        val baseMs = 1700000000000L
        val dayMs = CardioPowerTrendsPlotMath.MILLIS_PER_DAY
        val p1 = CardioPlotPoint(baseMs, 150.0, 1L)
        val p2 = CardioPlotPoint(baseMs + 10 * dayMs, 140.0, 2L)
        val p3 = CardioPlotPoint(baseMs + 45 * dayMs, 130.0, 3L)

        val rolling = CardioPowerTrendsPlotMath.computeRollingTrend(listOf(p1, p2, p3), windowDays = 30)
        assertEquals(3, rolling.size)
        assertEquals(150.0, rolling[0].value, 0.01)
        // p2 is 10 days after p1, so window includes p1 and p2 -> avg(150, 140) = 145.0
        assertEquals(145.0, rolling[1].value, 0.01)
        // p3 is 35 days after p2, so window [15d, 45d] only includes p3 -> 130.0
        assertEquals(130.0, rolling[2].value, 0.01)
    }

    @Test
    @Tst("TST-REV-012.3")
    fun testFilterPointsByTimeRange() {
        val nowMs = 1700000000000L
        val dayMs = CardioPowerTrendsPlotMath.MILLIS_PER_DAY
        val pRecent = CardioPlotPoint(nowMs - 10 * dayMs, 140.0, 1L)
        val pMid = CardioPlotPoint(nowMs - 80 * dayMs, 145.0, 2L)
        val pOld = CardioPlotPoint(nowMs - 200 * dayMs, 150.0, 3L)

        val allPoints = listOf(pOld, pMid, pRecent)

        val filtered1M = CardioPowerTrendsPlotMath.filterPointsByTimeRange(allPoints, MetricsTimeRange.ONE_MONTH, nowMs)
        assertEquals(listOf(pRecent), filtered1M)

        val filtered3M = CardioPowerTrendsPlotMath.filterPointsByTimeRange(allPoints, MetricsTimeRange.THREE_MONTHS, nowMs)
        assertEquals(listOf(pMid, pRecent), filtered3M)

        val filtered6M = CardioPowerTrendsPlotMath.filterPointsByTimeRange(allPoints, MetricsTimeRange.SIX_MONTHS, nowMs)
        assertEquals(listOf(pMid, pRecent), filtered6M)

        val filteredAll = CardioPowerTrendsPlotMath.filterPointsByTimeRange(allPoints, MetricsTimeRange.ALL, nowMs)
        assertEquals(allPoints, filteredAll)
    }

    @Test
    @Tst("TST-REV-012.3")
    fun testFindNearestPoint_resolvesAccurately() {
        val baseMs = 1700000000000L
        val dayMs = CardioPowerTrendsPlotMath.MILLIS_PER_DAY
        val p1 = CardioPlotPoint(baseMs, 150.0, 1L)
        val p2 = CardioPlotPoint(baseMs + 20 * dayMs, 140.0, 2L)
        val p3 = CardioPlotPoint(baseMs + 100 * dayMs, 130.0, 3L)
        val points = listOf(p1, p2, p3)

        val leftPad = 50f
        val plotW = 500f

        // Touch near start -> p1
        val nearStart = CardioPowerTrendsPlotMath.findNearestPoint(55f, leftPad, plotW, points)
        assertEquals(p1, nearStart)

        // Touch near 20% (day 20) -> p2
        val near20Pct = CardioPowerTrendsPlotMath.findNearestPoint(leftPad + 0.20f * plotW, leftPad, plotW, points)
        assertEquals(p2, near20Pct)

        // Touch near 95% -> p3
        val nearEnd = CardioPowerTrendsPlotMath.findNearestPoint(leftPad + 0.95f * plotW, leftPad, plotW, points)
        assertEquals(p3, nearEnd)

        // Empty list returns null
        assertEquals(null, CardioPowerTrendsPlotMath.findNearestPoint(100f, leftPad, plotW, emptyList()))
    }

    @Test
    @Tst("TST-REV-012.3")
    fun testOutlierResilientDomainClamping() {
        // Test normal points + 1 extreme outlier
        val normalValues = listOf(130.0, 132.0, 135.0, 133.0, 134.0, 136.0, 131.0, 135.0)
        val withOutlier = normalValues + listOf(240.0) // 240 is massive outlier

        val (yMin, yMax) = CardioPowerTrendsPlotMath.computeOutlierResilientDomain(withOutlier, CardioTrendMetric.HR_200W)
        // Upper domain bound should be clamped by IQR fence (around 145) rather than 240
        assertTrue("yMax ($yMax) should be well below 200 due to IQR clamping", yMax < 180.0)
        assertTrue("yMin ($yMin) should be around 125", yMin > 115.0 && yMin < 135.0)
    }

    @Test
    @Tst("TST-REV-012.3")
    fun testRule48Formatting() {
        val hrFormatted = CardioPowerTrendsPlotMath.formatYAxisValue(132.4, CardioTrendMetric.HR_200W)
        assertEquals("132 bpm", hrFormatted)

        val tauFormatted = CardioPowerTrendsPlotMath.formatYAxisValue(34.8, CardioTrendMetric.TAU)
        assertEquals("35 s", tauFormatted)

        val slopeFormatted = CardioPowerTrendsPlotMath.formatYAxisValue(4.82, CardioTrendMetric.SLOPE)
        assertTrue(slopeFormatted.contains("W/bpm") && (slopeFormatted.contains("4.8") || slopeFormatted.contains("4,8")))
    }

    @Test
    @Tst("TST-REV-012.3", "TST-UI-2825.2")
    fun testNonFiniteValues_rejectedInSamplesDomainAndFormatters_tstUi2825_2() {
        val baseMs = 1_700_000_000_000L
        val valid = createSample(1L, baseMs, 142.0, 34.0, 0.25)
        val infHr = createSample(2L, baseMs + 1000L, Double.POSITIVE_INFINITY, Double.NaN, 0.0)
        val negInf = createSample(3L, baseMs + 2000L, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY, Double.NaN)

        val hrPts = CardioPowerTrendsPlotMath.convertSamplesToPoints(listOf(valid, infHr, negInf), CardioTrendMetric.HR_200W)
        assertEquals(1, hrPts.size)
        assertEquals(1L, hrPts.single().workoutId)

        val tauPts = CardioPowerTrendsPlotMath.convertSamplesToPoints(listOf(valid, infHr, negInf), CardioTrendMetric.TAU)
        assertEquals(1, tauPts.size)

        val slopePts = CardioPowerTrendsPlotMath.convertSamplesToPoints(listOf(valid, infHr, negInf), CardioTrendMetric.SLOPE)
        assertEquals(1, slopePts.size)

        val domain = CardioPowerTrendsPlotMath.computeOutlierResilientDomain(
            listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY),
            CardioTrendMetric.HR_200W
        )
        assertEquals(110.0 to 170.0, domain)

        for (metric in CardioTrendMetric.entries) {
            assertEquals(AthleteMetricsPlotMath.NON_FINITE_FALLBACK, CardioPowerTrendsPlotMath.formatYAxisValue(Double.NaN, metric))
            assertEquals(AthleteMetricsPlotMath.NON_FINITE_FALLBACK, CardioPowerTrendsPlotMath.formatYAxisValue(Double.POSITIVE_INFINITY, metric))
            assertEquals(AthleteMetricsPlotMath.NON_FINITE_FALLBACK, CardioPowerTrendsPlotMath.formatYAxisValue(Double.NEGATIVE_INFINITY, metric))
        }
    }

    @Test
    @Tst("TST-REV-012.3", "TST-UI-2825.2")
    fun testComputeRollingTrend_linearSlidingWindowMatchesReferenceWithDuplicatesAndNonFinite_tstUi2825_2() {
        val baseMs = 1_700_000_000_000L
        val dayMs = CardioPowerTrendsPlotMath.MILLIS_PER_DAY
        // Unsorted + duplicate timestamps + non-finite outliers
        val raw = listOf(
            CardioPlotPoint(baseMs + 20 * dayMs, 140.0, 3L),
            CardioPlotPoint(baseMs, 150.0, 1L),
            CardioPlotPoint(baseMs + 20 * dayMs, 144.0, 4L),
            CardioPlotPoint(baseMs + 10 * dayMs, Double.POSITIVE_INFINITY, 99L),
            CardioPlotPoint(baseMs + 12 * dayMs, Double.NaN, 100L),
            CardioPlotPoint(baseMs + 55 * dayMs, 130.0, 5L)
        )
        val rolling = CardioPowerTrendsPlotMath.computeRollingTrend(raw, windowDays = 30)
        assertEquals(4, rolling.size)
        // Expected averages over sorted finite points [0d:150, 20d:140, 20d:144, 55d:130]
        assertEquals(150.0, rolling[0].value, 1e-6)
        assertEquals((150.0 + 140.0 + 144.0) / 3.0, rolling[1].value, 1e-6)
        assertEquals((150.0 + 140.0 + 144.0) / 3.0, rolling[2].value, 1e-6)
        assertEquals(130.0, rolling[3].value, 1e-6)

        // Negative windowDays clamps safely to 0 (same-timestamp average only)
        val zeroWin = CardioPowerTrendsPlotMath.computeRollingTrend(raw, windowDays = -5)
        assertEquals(4, zeroWin.size)
        assertEquals(142.0, zeroWin[1].value, 1e-6)
        assertEquals(142.0, zeroWin[2].value, 1e-6)

        // Large N=2000 linear scaling sanity check
        val large = (0 until 2000).map { i ->
            CardioPlotPoint(baseMs + i.toLong() * dayMs, 130.0 + (i % 20), i.toLong())
        }
        val largeRolling = CardioPowerTrendsPlotMath.computeRollingTrend(large, windowDays = 30)
        assertEquals(2000, largeRolling.size)
        assertTrue(largeRolling.all { it.value.isFinite() })
    }

    @Test
    @Tst("TST-UI-2826.2")
    fun testFormatAxisDate_cachedFormatterReactsToLocaleAndTimezoneChanges() {
        // 2026-06-15T02:00:00Z -> 15.06. in UTC vs 14.06. in Pacific/Honolulu (UTC-10)
        val tsMs = 1_781_488_800_000L
        val shortSpanMs = 14L * CardioPowerTrendsPlotMath.MILLIS_PER_DAY
        val longSpanMs = 200L * CardioPowerTrendsPlotMath.MILLIS_PER_DAY
        val originalTz = java.util.TimeZone.getDefault()
        val originalLocale = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.US)
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"))
            assertEquals("15.06.", CardioPowerTrendsPlotMath.formatAxisDate(tsMs, shortSpanMs))
            val longUs = CardioPowerTrendsPlotMath.formatAxisDate(tsMs, longSpanMs)
            assertTrue("Expected Jun 26 in US long span: $longUs", longUs.contains("Jun"))

            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Pacific/Honolulu"))
            assertEquals("14.06.", CardioPowerTrendsPlotMath.formatAxisDate(tsMs, shortSpanMs))

            // 2026-01-01T00:00:00Z is 2025-12-31 14:00 in Pacific/Honolulu -> "Dec 25" (US) vs "Dez. 25" (DE)
            val decUs = CardioPowerTrendsPlotMath.formatAxisDate(1_767_225_600_000L, longSpanMs)
            assertTrue("Expected Dec 25 in HST US long span: $decUs", decUs.contains("Dec"))

            java.util.Locale.setDefault(java.util.Locale.GERMANY)
            val decDe = CardioPowerTrendsPlotMath.formatAxisDate(1_767_225_600_000L, longSpanMs)
            assertTrue("Expected Dez in HST DE long span: $decDe", decDe.contains("Dez"))
        } finally {
            java.util.TimeZone.setDefault(originalTz)
            java.util.Locale.setDefault(originalLocale)
        }
    }
}
