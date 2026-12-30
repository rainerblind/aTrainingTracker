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

package com.atrainingtracker.trainingtracker.ui.athleteprofile

import com.atrainingtracker.trainingtracker.testing.Tst

import com.atrainingtracker.testutil.MockCursorFactory
import com.atrainingtracker.trainingtracker.database.AthleteMetricEntry
import com.atrainingtracker.trainingtracker.database.AthleteMetricType
import com.atrainingtracker.trainingtracker.database.AthleteMetricsDbHelper
import com.atrainingtracker.trainingtracker.database.ZoneSnapshotEntry
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/**
 * Unit tests for [AthleteMetricEntry] DTO cursor symmetry (Rule 20), [AthleteMetricType] bounds,
 * and [AthleteMetricsPlotMath] derived `W/kg` time-series calculation (`REQ-UI-391.2`, `REQ-UI-391.4`, `TST-UI-354.1`).
 */
class AthleteMetricsDtoAndMathTest {

    @Test
    @Tst("TST-UI-354.1")
    fun `fromCursor and fromCursorBatch map columns symmetrically without closing cursor`() {
        val columns = listOf(
            AthleteMetricsDbHelper.C_ID,
            AthleteMetricsDbHelper.TIMESTAMP_MS,
            AthleteMetricsDbHelper.METRIC_TYPE,
            AthleteMetricsDbHelper.VALUE
        )
        val rows = listOf(
            listOf<Any?>(11L, 1_700_000_000_000L, "WEIGHT_KG", 72.4),
            listOf<Any?>(12L, 1_700_086_400_000L, "HR_REST_BPM", 49.0),
            listOf<Any?>(13L, 1_700_172_800_000L, "FTP_WATTS", 290.0)
        )

        val cursorSingle = MockCursorFactory.create(columns, rows)
        assertTrue(cursorSingle.moveToFirst())
        val firstFromSingle = AthleteMetricEntry.fromCursor(cursorSingle)
        verify(exactly = 0) { cursorSingle.close() }

        val cursorBatch = MockCursorFactory.create(columns, rows)
        val batchList = AthleteMetricEntry.fromCursorBatch(cursorBatch)
        verify(exactly = 0) { cursorBatch.close() }

        assertEquals(3, batchList.size)
        assertEquals(firstFromSingle, batchList[0])
        assertEquals(AthleteMetricType.WEIGHT_KG, batchList[0].metricType)
        assertEquals(72.4, batchList[0].value, 1e-6)
        assertEquals(AthleteMetricType.HR_REST_BPM, batchList[1].metricType)
        assertEquals(49.0, batchList[1].value, 1e-6)
        assertEquals(AthleteMetricType.FTP_WATTS, batchList[2].metricType)
        assertEquals(290.0, batchList[2].value, 1e-6)
    }

    @Test
    @Tst("TST-UI-354.1")
    fun `ZoneSnapshotEntry fromCursor and fromCursorBatch map columns symmetrically without closing cursor`() {
        val columns = listOf(
            AthleteMetricsDbHelper.C_ID,
            AthleteMetricsDbHelper.TIMESTAMP_MS,
            AthleteMetricsDbHelper.ZONE_TYPE,
            AthleteMetricsDbHelper.BOUNDARIES
        )
        val rows = listOf(
            listOf<Any?>(1L, 1_700_000_000_000L, "HR_RUN", "130,145,160,175"),
            listOf<Any?>(2L, 1_700_086_400_000L, "HR_BIKE", "125,140,155,170"),
            listOf<Any?>(3L, 1_700_172_800_000L, "PWR_BIKE", "150,200,250,300,350,400")
        )

        val cursorSingle = MockCursorFactory.create(columns, rows)
        assertTrue(cursorSingle.moveToFirst())
        val firstFromSingle = ZoneSnapshotEntry.fromCursor(cursorSingle)
        verify(exactly = 0) { cursorSingle.close() }

        val cursorBatch = MockCursorFactory.create(columns, rows)
        val batchList = ZoneSnapshotEntry.fromCursorBatch(cursorBatch)
        verify(exactly = 0) { cursorBatch.close() }

        assertEquals(3, batchList.size)
        assertEquals(firstFromSingle, batchList[0])
        assertEquals(SettingsDataStore.ZoneType.HR_RUN, batchList[0].zoneType)
        assertEquals(listOf(130, 145, 160, 175), batchList[0].boundaries)
        assertEquals(SettingsDataStore.ZoneType.HR_BIKE, batchList[1].zoneType)
        assertEquals(listOf(125, 140, 155, 170), batchList[1].boundaries)
        assertEquals(SettingsDataStore.ZoneType.PWR_BIKE, batchList[2].zoneType)
        assertEquals(listOf(150, 200, 250, 300, 350, 400), batchList[2].boundaries)
    }

    @Test
    @Tst("TST-UI-354.1")
    fun `ZoneSnapshotEntry validates monotonic boundaries and counts`() {
        // Valid HR_RUN (4 boundaries, strictly ascending)
        val validHr = ZoneSnapshotEntry(1L, 1000L, SettingsDataStore.ZoneType.HR_RUN, listOf(120, 140, 160, 175))
        assertTrue(validHr.isMonotonic())

        // Non-monotonic HR_RUN
        val nonMonotonicHr = ZoneSnapshotEntry(2L, 1000L, SettingsDataStore.ZoneType.HR_RUN, listOf(120, 140, 135, 175))
        assertFalse(nonMonotonicHr.isMonotonic())

        // Equal consecutive values (non-strictly monotonic)
        val equalConsecutive = ZoneSnapshotEntry(3L, 1000L, SettingsDataStore.ZoneType.HR_RUN, listOf(120, 140, 140, 175))
        assertFalse(equalConsecutive.isMonotonic())

        // Invalid count for HR_RUN (5 boundaries instead of 4)
        val invalidCountHr = ZoneSnapshotEntry(4L, 1000L, SettingsDataStore.ZoneType.HR_RUN, listOf(120, 140, 160, 175, 190))
        assertFalse(invalidCountHr.isMonotonic())

        // Valid PWR_BIKE (6 boundaries, strictly ascending)
        val validPwr = ZoneSnapshotEntry(5L, 1000L, SettingsDataStore.ZoneType.PWR_BIKE, listOf(150, 200, 250, 300, 350, 400))
        assertTrue(validPwr.isMonotonic())

        // Invalid count for PWR_BIKE (5 boundaries instead of 6)
        val invalidCountPwr = ZoneSnapshotEntry(6L, 1000L, SettingsDataStore.ZoneType.PWR_BIKE, listOf(150, 200, 250, 300, 350))
        assertFalse(invalidCountPwr.isMonotonic())

        // CSV parsing and formatting roundtrip
        val csv = ZoneSnapshotEntry.serializeBoundaries(validPwr.boundaries)
        assertEquals("150,200,250,300,350,400", csv)
        val parsed = ZoneSnapshotEntry.parseBoundaries(csv)
        assertEquals(validPwr.boundaries, parsed)
    }

    @Test
    @Tst("TST-UI-354.1")
    fun `AthleteMetricType validates canonical bounds`() {
        assertTrue(AthleteMetricType.WEIGHT_KG.isValidMetricValue(30.0))
        assertTrue(AthleteMetricType.WEIGHT_KG.isValidMetricValue(72.5))
        assertTrue(AthleteMetricType.WEIGHT_KG.isValidMetricValue(300.0))
        assertFalse(AthleteMetricType.WEIGHT_KG.isValidMetricValue(29.9))
        assertFalse(AthleteMetricType.WEIGHT_KG.isValidMetricValue(300.1))

        assertTrue(AthleteMetricType.HR_REST_BPM.isValidMetricValue(30.0))
        assertTrue(AthleteMetricType.HR_REST_BPM.isValidMetricValue(50.0))
        assertTrue(AthleteMetricType.HR_REST_BPM.isValidMetricValue(120.0))
        assertFalse(AthleteMetricType.HR_REST_BPM.isValidMetricValue(29.0))
        assertFalse(AthleteMetricType.HR_REST_BPM.isValidMetricValue(121.0))

        assertTrue(AthleteMetricType.FTP_WATTS.isValidMetricValue(50.0))
        assertTrue(AthleteMetricType.FTP_WATTS.isValidMetricValue(280.0))
        assertTrue(AthleteMetricType.FTP_WATTS.isValidMetricValue(600.0))
        assertFalse(AthleteMetricType.FTP_WATTS.isValidMetricValue(49.0))
        assertFalse(AthleteMetricType.FTP_WATTS.isValidMetricValue(601.0))

        assertTrue(AthleteMetricType.CP_WATTS.isValidMetricValue(50.0))
        assertTrue(AthleteMetricType.CP_WATTS.isValidMetricValue(285.0))
        assertTrue(AthleteMetricType.CP_WATTS.isValidMetricValue(1000.0))
        assertFalse(AthleteMetricType.CP_WATTS.isValidMetricValue(49.0))
        assertFalse(AthleteMetricType.CP_WATTS.isValidMetricValue(1001.0))

        assertTrue(AthleteMetricType.W_PRIME_KJ.isValidMetricValue(5.0))
        assertTrue(AthleteMetricType.W_PRIME_KJ.isValidMetricValue(21.6))
        assertTrue(AthleteMetricType.W_PRIME_KJ.isValidMetricValue(60.0))
        assertFalse(AthleteMetricType.W_PRIME_KJ.isValidMetricValue(4.9))
        assertFalse(AthleteMetricType.W_PRIME_KJ.isValidMetricValue(60.1))
    }

    @Test
    @Tst("TST-UI-354.1")
    fun `computeDerivedPowerToWeightSeries pairs active FTP and Weight chronologically and formats to 2 decimals`() {
        val t1 = 1_700_000_000_000L
        val t2 = t1 + 86_400_000L
        val t3 = t2 + 86_400_000L
        val t4 = t3 + 86_400_000L

        val entries = listOf(
            AthleteMetricEntry(1L, t1, AthleteMetricType.WEIGHT_KG, 75.0),
            AthleteMetricEntry(2L, t2, AthleteMetricType.FTP_WATTS, 300.0),
            AthleteMetricEntry(3L, t3, AthleteMetricType.WEIGHT_KG, 72.0),
            AthleteMetricEntry(4L, t4, AthleteMetricType.FTP_WATTS, 310.0)
        )

        val derived = AthleteMetricsPlotMath.computeDerivedPowerToWeightSeries(entries)
        // At t1 only weight exists -> no W/kg point yet. Points emitted at t2, t3, t4.
        assertEquals(3, derived.size)

        assertEquals(t2, derived[0].timestampMs)
        assertEquals(300.0 / 75.0, derived[0].value, 1e-6)
        assertEquals("4.00", AthleteMetricsPlotMath.formatPowerToWeightValue(derived[0].value, Locale.US))

        assertEquals(t3, derived[1].timestampMs)
        assertEquals(300.0 / 72.0, derived[1].value, 1e-6)
        assertEquals("4.17", AthleteMetricsPlotMath.formatPowerToWeightValue(derived[1].value, Locale.US))

        assertEquals(t4, derived[2].timestampMs)
        assertEquals(310.0 / 72.0, derived[2].value, 1e-6)
        assertEquals("4.31", AthleteMetricsPlotMath.formatPowerToWeightValue(derived[2].value, Locale.US))

        assertNull(AthleteMetricsPlotMath.computeCurrentPowerToWeight(null, 72.0))
        assertNull(AthleteMetricsPlotMath.computeCurrentPowerToWeight(300.0, null))
        assertNotNull(AthleteMetricsPlotMath.computeCurrentPowerToWeight(300.0, 72.0))
    }

    @Test
    @Tst("TST-UI-354.1")
    fun `filterAndConvertSeries filters by MetricsTimeRange and converts weight for Imperial units`() {
        val dayMs = 86_400_000L
        val nowMs = 1_760_000_000_000L
        val entries = listOf(
            AthleteMetricEntry(1L, nowMs - 400 * dayMs, AthleteMetricType.WEIGHT_KG, 76.0),
            AthleteMetricEntry(2L, nowMs - 100 * dayMs, AthleteMetricType.WEIGHT_KG, 74.0),
            AthleteMetricEntry(3L, nowMs - 10 * dayMs, AthleteMetricType.WEIGHT_KG, 72.0),
            AthleteMetricEntry(4L, nowMs - 5 * dayMs, AthleteMetricType.CP_WATTS, 285.0),
            AthleteMetricEntry(5L, nowMs - 5 * dayMs, AthleteMetricType.W_PRIME_KJ, 21.6)
        )

        val oneMonth = AthleteMetricsPlotMath.filterAndConvertSeries(
            entries = entries,
            metricType = PlotMetricType.WEIGHT,
            timeRange = MetricsTimeRange.ONE_MONTH,
            nowMs = nowMs,
            isImperial = false
        )
        assertEquals(1, oneMonth.size)
        assertEquals(72.0, oneMonth[0].value, 1e-6)

        val sixMonthsImperial = AthleteMetricsPlotMath.filterAndConvertSeries(
            entries = entries,
            metricType = PlotMetricType.WEIGHT,
            timeRange = MetricsTimeRange.SIX_MONTHS,
            nowMs = nowMs,
            isImperial = true
        )
        assertEquals(2, sixMonthsImperial.size)
        assertEquals(74.0 * SettingsDataStore.LBS_PER_KG, sixMonthsImperial[0].value, 1e-3)
        assertEquals(72.0 * SettingsDataStore.LBS_PER_KG, sixMonthsImperial[1].value, 1e-3)

        val allPoints = AthleteMetricsPlotMath.filterAndConvertSeries(
            entries = entries,
            metricType = PlotMetricType.WEIGHT,
            timeRange = MetricsTimeRange.ALL,
            nowMs = nowMs,
            isImperial = false
        )
        assertEquals(3, allPoints.size)

        val cpPoints = AthleteMetricsPlotMath.filterAndConvertSeries(
            entries = entries,
            metricType = PlotMetricType.CP,
            timeRange = MetricsTimeRange.ALL,
            nowMs = nowMs,
            isImperial = false
        )
        assertEquals(1, cpPoints.size)
        assertEquals("285", AthleteMetricsPlotMath.formatCpValue(cpPoints[0].value))

        val wPrimePoints = AthleteMetricsPlotMath.filterAndConvertSeries(
            entries = entries,
            metricType = PlotMetricType.W_PRIME,
            timeRange = MetricsTimeRange.ALL,
            nowMs = nowMs,
            isImperial = false
        )
        assertEquals(1, wPrimePoints.size)
        assertEquals("21.6", AthleteMetricsPlotMath.formatWPrimeValue(wPrimePoints[0].value, Locale.US))
    }

    @Test
    @Tst("TST-UI-354.1")
    fun `format functions use default locale and support German comma and US dot (REQ-UI-495_2, TST-UI-495_2)`() {
        // Test German comma formatting
        assertEquals("80,0", AthleteMetricsPlotMath.formatWeightValue(80.0, isImperial = false, locale = Locale.GERMANY))
        assertEquals("21,6", AthleteMetricsPlotMath.formatWPrimeValue(21.6, locale = Locale.GERMANY))
        assertEquals("3,44", AthleteMetricsPlotMath.formatPowerToWeightValue(3.442, locale = Locale.GERMANY))

        // Test US dot formatting
        assertEquals("80.0", AthleteMetricsPlotMath.formatWeightValue(80.0, isImperial = false, locale = Locale.US))
        assertEquals("21.6", AthleteMetricsPlotMath.formatWPrimeValue(21.6, locale = Locale.US))
        assertEquals("3.44", AthleteMetricsPlotMath.formatPowerToWeightValue(3.442, locale = Locale.US))

        // Verify default parameter delegates to Locale.getDefault()
        val origLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            assertEquals("80,0", AthleteMetricsPlotMath.formatWeightValue(80.0, isImperial = false))
            assertEquals("21,6", AthleteMetricsPlotMath.formatWPrimeValue(21.6))
            assertEquals("3,44", AthleteMetricsPlotMath.formatPowerToWeightValue(3.442))

            Locale.setDefault(Locale.US)
            assertEquals("80.0", AthleteMetricsPlotMath.formatWeightValue(80.0, isImperial = false))
            assertEquals("21.6", AthleteMetricsPlotMath.formatWPrimeValue(21.6))
            assertEquals("3.44", AthleteMetricsPlotMath.formatPowerToWeightValue(3.442))
        } finally {
            Locale.setDefault(origLocale)
        }
    }

    @Test
    @Tst("TST-UI-354.1")
    fun `computePmcYAxisScale produces clean rounded ticks including single explicit zero across ranges (TST-UI-2791_1)`() {
        // 1. Pixel 10 zero-CTL / negative-TSB spanning range (-21..+25) -> clean multiples with single 0
        val pixelScale = AthleteMetricsPlotMath.computePmcYAxisScale(-21f, 25f)
        assertEquals(-30f, pixelScale.yMin, 1e-4f)
        assertEquals(30f, pixelScale.yMax, 1e-4f)
        assertEquals(listOf(-30f, -15f, 0f, 15f, 30f), pixelScale.ticks)
        assertEquals("0 must appear strictly once", 1, pixelScale.ticks.count { it == 0f })

        // 2. Flat all-zero series -> clean 0..10 scale with explicit 0
        val flatZero = AthleteMetricsPlotMath.computePmcYAxisScale(0f, 0f)
        assertEquals(0f, flatZero.yMin, 1e-4f)
        assertEquals(10f, flatZero.yMax, 1e-4f)
        assertEquals(listOf(0f, 5f, 10f), flatZero.ticks)

        // 3. All-positive series (10..85) -> rounded bounds & clean step multiples
        val positive = AthleteMetricsPlotMath.computePmcYAxisScale(10f, 85f)
        assertTrue(positive.yMin <= 10f && positive.yMax >= 85f)
        assertTrue("Ticks must be strictly ascending", positive.ticks.zipWithNext().all { (a, b) -> b > a })
        assertTrue("Tick count must stay readable (3..6)", positive.ticks.size in 3..6)
        assertEquals(listOf(0f, 20f, 40f, 60f, 80f, 100f), positive.ticks)

        // 4. Negative-dominant series (-45..5) -> spans zero with explicit 0 tick
        val negDominant = AthleteMetricsPlotMath.computePmcYAxisScale(-45f, 5f)
        assertTrue(negDominant.yMin <= -45f && negDominant.yMax >= 5f)
        assertEquals(1, negDominant.ticks.count { it == 0f })
        assertEquals(listOf(-45f, -30f, -15f, 0f, 15f), negDominant.ticks)

        // 5. Wide elite range (-60..140) -> clean 50-unit multiples including 0
        val elite = AthleteMetricsPlotMath.computePmcYAxisScale(-60f, 140f)
        assertTrue(elite.yMin <= -60f && elite.yMax >= 140f)
        assertEquals(1, elite.ticks.count { it == 0f })
        assertEquals(listOf(-100f, -50f, 0f, 50f, 100f, 150f), elite.ticks)

        // 6. All-negative degenerate range (-40..-10) -> strictly ascending rounded ticks
        val allNeg = AthleteMetricsPlotMath.computePmcYAxisScale(-40f, -10f)
        assertEquals(listOf(-40f, -30f, -20f, -10f), allNeg.ticks)
    }

    @Test
    @Tst("TST-UI-354.1")
    fun `computePmcYAxisScale synchronizes yMin and yMax with tick bounds for narrow ranges (TST-UI-2791_1)`() {
        val narrowCases = listOf(
            Triple(0f, 2.86f, true),
            Triple(0f, 5f, true),
            Triple(-4f, 0f, true),
            Triple(21f, 24f, false)
        )
        for ((minVal, maxVal, touchesZero) in narrowCases) {
            val scale = AthleteMetricsPlotMath.computePmcYAxisScale(minVal, maxVal)
            assertTrue("Expected at least 3 ticks for $minVal..$maxVal, got ${scale.ticks}", scale.ticks.size >= 3)
            assertEquals("yMin must equal ticks.first() for $minVal..$maxVal", scale.ticks.first(), scale.yMin, 1e-4f)
            assertEquals("yMax must equal ticks.last() for $minVal..$maxVal", scale.ticks.last(), scale.yMax, 1e-4f)
            assertTrue("Bounds must cover input [$minVal, $maxVal]: ${scale.yMin}..${scale.yMax}", scale.yMin <= minVal && scale.yMax >= maxVal)
            assertTrue(
                "Ticks must be strictly increasing and unique for $minVal..$maxVal: ${scale.ticks}",
                scale.ticks.zipWithNext().all { (a, b) -> b > a }
            )
            if (touchesZero) {
                assertEquals("0f must appear strictly once for $minVal..$maxVal: ${scale.ticks}", 1, scale.ticks.count { it == 0f })
            }
        }
        assertEquals(listOf(0f, 5f, 10f), AthleteMetricsPlotMath.computePmcYAxisScale(0f, 2.86f).ticks)
        assertEquals(listOf(0f, 5f, 10f), AthleteMetricsPlotMath.computePmcYAxisScale(0f, 5f).ticks)
        assertEquals(listOf(-10f, -5f, 0f), AthleteMetricsPlotMath.computePmcYAxisScale(-4f, 0f).ticks)
        assertEquals(listOf(20f, 25f, 30f), AthleteMetricsPlotMath.computePmcYAxisScale(21f, 24f).ticks)
    }

    @Test
    @Tst("TST-UI-354.1")
    fun `computePmcZeroBaselineY clamps CTL area baseline to zeroY or plot bounds (TST-UI-2791_1)`() {
        val topPad = 12f
        val plotH = 160f

        // Spanning zero symmetrically (-30..30) -> zeroY sits exactly at vertical midpoint
        val midZeroY = AthleteMetricsPlotMath.computePmcZeroBaselineY(-30f, 30f, topPad, plotH)
        assertEquals(topPad + plotH * 0.5f, midZeroY, 1e-3f)

        // All-positive (yMin >= 0) -> baseline clamps to bottom of plot (topPad + plotH)
        val bottomZeroY = AthleteMetricsPlotMath.computePmcZeroBaselineY(0f, 100f, topPad, plotH)
        assertEquals(topPad + plotH, bottomZeroY, 1e-3f)
        val strictlyPositiveZeroY = AthleteMetricsPlotMath.computePmcZeroBaselineY(20f, 80f, topPad, plotH)
        assertEquals(topPad + plotH, strictlyPositiveZeroY, 1e-3f)

        // All-negative (yMax <= 0) -> baseline clamps safely to topPad (guarding LinearGradient)
        val topZeroY = AthleteMetricsPlotMath.computePmcZeroBaselineY(-40f, -10f, topPad, plotH)
        assertEquals(topPad, topZeroY, 1e-3f)
    }

    @Test
    @Tst("TST-UI-354.1")
    fun `computeAcwrPlotY and computePmcYAxisScale with chronicLoad28d obey bounds and ticks (TST-UI-2814_1)`() {
        assertEquals(listOf(0.8f, 1.3f, 1.5f, 2.0f), AthleteMetricsPlotMath.ACWR_CHART_Y_TICKS)

        val topPad = 10f
        val plotH = 110f
        // 0.0 -> bottom edge; 2.2 -> top edge; 1.1 -> exact vertical midpoint
        assertEquals(topPad + plotH, AthleteMetricsPlotMath.computeAcwrPlotY(0.0, topPad, plotH), 1e-3f)
        assertEquals(topPad, AthleteMetricsPlotMath.computeAcwrPlotY(2.2, topPad, plotH), 1e-3f)
        assertEquals(topPad + plotH * 0.5f, AthleteMetricsPlotMath.computeAcwrPlotY(1.1, topPad, plotH), 1e-3f)

        // Day-1 Aufbauphase spike (4.0) clamps to topPad; negative/NaN clamps to bottom edge
        assertEquals(topPad, AthleteMetricsPlotMath.computeAcwrPlotY(4.0, topPad, plotH), 1e-3f)
        assertEquals(topPad + plotH, AthleteMetricsPlotMath.computeAcwrPlotY(-0.5, topPad, plotH), 1e-3f)
        assertEquals(topPad + plotH, AthleteMetricsPlotMath.computeAcwrPlotY(Double.NaN, topPad, plotH), 1e-3f)

        // Monotonic tick order: y(2.0) < y(1.5) < y(1.3) < y(0.8)
        val tickYs = AthleteMetricsPlotMath.ACWR_CHART_Y_TICKS.map {
            AthleteMetricsPlotMath.computeAcwrPlotY(it.toDouble(), topPad, plotH)
        }
        assertTrue("Higher ACWR ticks must map to smaller Y coordinates: $tickYs", tickYs.zipWithNext().all { (a, b) -> b < a })

        // includeChronic28d expands PMC Y-axis when chronicLoad28d exceeds ctl/atl/tsb
        val samplePoint = com.atrainingtracker.trainingtracker.physiology.PmcDailyPoint(
            dayEpochIndex = 20_000L,
            dayStartTimestampMs = 1_728_000_000_000L,
            dailyTss = 0.0,
            ctl = 20.0,
            atl = 15.0,
            tsb = 5.0,
            acwr = 0.3,
            rampRate7d = 0.0,
            tsbZone = com.atrainingtracker.trainingtracker.physiology.TsbReadinessZone.FRESH_RACE_READY,
            acwrZone = com.atrainingtracker.trainingtracker.physiology.AcwrZone.UNDER_TRAINING,
            isAggressiveRampUp = false,
            chronicLoad28d = 55.0,
            rawAcwr = 0.3
        )
        val without28d = AthleteMetricsPlotMath.computePmcYAxisScale(listOf(samplePoint), includeChronic28d = false)
        val with28d = AthleteMetricsPlotMath.computePmcYAxisScale(listOf(samplePoint), includeChronic28d = true)
        assertTrue("yMax without 28d (${without28d.yMax}) should be below 55", without28d.yMax < 55f)
        assertTrue("yMax with 28d (${with28d.yMax}) must cover chronicLoad28d=55", with28d.yMax >= 55f)
    }

    @Test
    @Tst("TST-UI-354.1")
    fun `sport-specific AthleteMetricType bounds and unknown token batch skip (TST-SET-135_1)`() {
        assertTrue(AthleteMetricType.HR_MAX_RUN_BPM.isValidMetricValue(80.0))
        assertTrue(AthleteMetricType.HR_MAX_RUN_BPM.isValidMetricValue(240.0))
        assertFalse(AthleteMetricType.HR_MAX_RUN_BPM.isValidMetricValue(79.9))
        assertFalse(AthleteMetricType.HR_MAX_RUN_BPM.isValidMetricValue(240.1))

        assertTrue(AthleteMetricType.HR_MAX_BIKE_BPM.isValidMetricValue(188.0))
        assertFalse(AthleteMetricType.HR_MAX_BIKE_BPM.isValidMetricValue(Double.NaN))

        assertTrue(AthleteMetricType.LTHR_RUN_BPM.isValidMetricValue(80.0))
        assertTrue(AthleteMetricType.LTHR_RUN_BPM.isValidMetricValue(230.0))
        assertFalse(AthleteMetricType.LTHR_RUN_BPM.isValidMetricValue(79.0))
        assertFalse(AthleteMetricType.LTHR_BIKE_BPM.isValidMetricValue(231.0))

        assertTrue(AthleteMetricType.LT1_HR_RUN_BPM.isValidMetricValue(60.0))
        assertTrue(AthleteMetricType.LT1_HR_BIKE_BPM.isValidMetricValue(220.0))
        assertFalse(AthleteMetricType.LT1_HR_RUN_BPM.isValidMetricValue(59.0))
        assertFalse(AthleteMetricType.LT1_HR_BIKE_BPM.isValidMetricValue(221.0))

        assertTrue(AthleteMetricType.LT1_PWR_BIKE_WATTS.isValidMetricValue(30.0))
        assertTrue(AthleteMetricType.LT1_PWR_BIKE_WATTS.isValidMetricValue(500.0))
        assertFalse(AthleteMetricType.LT1_PWR_BIKE_WATTS.isValidMetricValue(29.0))
        assertFalse(AthleteMetricType.LT1_PWR_BIKE_WATTS.isValidMetricValue(501.0))

        assertNull(AthleteMetricType.fromNameOrNull("FUTURE_VO2MAX_ML_KG"))
        assertEquals(AthleteMetricType.LTHR_RUN_BPM, AthleteMetricType.fromNameOrNull("LTHR_RUN_BPM"))

        val columns = listOf(
            AthleteMetricsDbHelper.C_ID,
            AthleteMetricsDbHelper.TIMESTAMP_MS,
            AthleteMetricsDbHelper.METRIC_TYPE,
            AthleteMetricsDbHelper.VALUE
        )
        val rows = listOf(
            listOf<Any?>(1L, 1_700_000_000_000L, "LTHR_RUN_BPM", 172.0),
            listOf<Any?>(2L, 1_700_000_001_000L, "FUTURE_UNKNOWN_THRESHOLD", 99.0),
            listOf<Any?>(3L, 1_700_000_002_000L, "LT1_PWR_BIKE_WATTS", 215.0)
        )
        val batch = AthleteMetricEntry.fromCursorBatch(MockCursorFactory.create(columns, rows))
        assertEquals(2, batch.size)
        assertEquals(AthleteMetricType.LTHR_RUN_BPM, batch[0].metricType)
        assertEquals(AthleteMetricType.LT1_PWR_BIKE_WATTS, batch[1].metricType)
    }

    @Test
    @Tst("TST-UI-354.1", "TST-UI-2825.2")
    fun `formatters and derived math safely guard NaN and Infinity without throwing (TST-UI-2825_2)`() {
        val nonFinite = listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)
        for (v in nonFinite) {
            assertNull(AthleteMetricsPlotMath.safeRoundToIntOrNull(v))
            assertEquals(AthleteMetricsPlotMath.NON_FINITE_FALLBACK, AthleteMetricsPlotMath.formatHrRestValue(v))
            assertEquals(AthleteMetricsPlotMath.NON_FINITE_FALLBACK, AthleteMetricsPlotMath.formatFtpValue(v))
            assertEquals(AthleteMetricsPlotMath.NON_FINITE_FALLBACK, AthleteMetricsPlotMath.formatCpValue(v))
            assertEquals(AthleteMetricsPlotMath.NON_FINITE_FALLBACK, AthleteMetricsPlotMath.formatWeightValue(v, isImperial = false))
            assertEquals(AthleteMetricsPlotMath.NON_FINITE_FALLBACK, AthleteMetricsPlotMath.formatWeightValue(v, isImperial = true))
            assertEquals(AthleteMetricsPlotMath.NON_FINITE_FALLBACK, AthleteMetricsPlotMath.formatWPrimeValue(v))
            assertEquals(AthleteMetricsPlotMath.NON_FINITE_FALLBACK, AthleteMetricsPlotMath.formatPowerToWeightValue(v))
            assertNull(AthleteMetricsPlotMath.computeCurrentPowerToWeight(v, 70.0))
            assertNull(AthleteMetricsPlotMath.computeCurrentPowerToWeight(280.0, v))
        }
        val series = AthleteMetricsPlotMath.computeDerivedPowerToWeightSeries(
            listOf(
                AthleteMetricEntry(1L, 1_700_000_000_000L, AthleteMetricType.WEIGHT_KG, Double.POSITIVE_INFINITY),
                AthleteMetricEntry(2L, 1_700_000_001_000L, AthleteMetricType.FTP_WATTS, Double.NaN)
            )
        )
        assertTrue(series.isEmpty())
    }

    @Test
    @Tst("TST-UI-2826.2")
    fun `cached formatShortDate and formatMediumDate react to locale and default timezone changes`() {
        // 2026-06-15T02:00:00Z -> June 15 in UTC vs June 14 in Pacific/Honolulu (UTC-10)
        val tsMs = 1_781_488_800_000L
        val originalTz = java.util.TimeZone.getDefault()
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"))
            val shortUtcUs = AthleteMetricsPlotMath.formatShortDate(tsMs, Locale.US)
            val shortUtcDe = AthleteMetricsPlotMath.formatShortDate(tsMs, Locale.GERMANY)
            val medUtcUs = AthleteMetricsPlotMath.formatMediumDate(tsMs, Locale.US)
            assertTrue("Expected June 15 in UTC US short date: $shortUtcUs", shortUtcUs.contains("15"))
            assertTrue("Expected June 15 in UTC DE short date: $shortUtcDe", shortUtcDe.contains("15"))
            assertTrue("Expected June 15 in UTC US medium date: $medUtcUs", medUtcUs.contains("15"))
            assertTrue("Locale US vs DE must format differently: $shortUtcUs vs $shortUtcDe", shortUtcUs != shortUtcDe)

            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Pacific/Honolulu"))
            val shortHstUs = AthleteMetricsPlotMath.formatShortDate(tsMs, Locale.US)
            val medHstUs = AthleteMetricsPlotMath.formatMediumDate(tsMs, Locale.US)
            assertTrue("Expected June 14 in HST US short date: $shortHstUs", shortHstUs.contains("14"))
            assertTrue("Expected June 14 in HST US medium date: $medHstUs", medHstUs.contains("14"))
        } finally {
            java.util.TimeZone.setDefault(originalTz)
        }
    }

    @Test
    @Tst("TST-DAT-055.5")
    fun `ZoneSnapshotEntry and AthleteMetricEntry fromCursorOrNull return null on unknown enum without silent HR_RUN coercion`() {
        val zoneColumns = listOf(
            AthleteMetricsDbHelper.C_ID,
            AthleteMetricsDbHelper.TIMESTAMP_MS,
            AthleteMetricsDbHelper.ZONE_TYPE,
            AthleteMetricsDbHelper.BOUNDARIES
        )
        val zoneRows = listOf(
            listOf<Any?>(1L, 1_700_000_000_000L, "FUTURE_ZONE_TYPE_V99", "120,140,160,180"),
            listOf<Any?>(2L, 1_700_000_001_000L, "PWR_BIKE", "150,200,250,300,350,400")
        )
        val zoneCursor = MockCursorFactory.create(zoneColumns, zoneRows)

        assertTrue(zoneCursor.moveToFirst())
        assertNull(
            "Unknown ZoneType must return null rather than silently coercing to HR_RUN (REQ-DAT-055.6)",
            ZoneSnapshotEntry.fromCursorOrNull(zoneCursor)
        )
        assertTrue(zoneCursor.moveToNext())
        val validZone = ZoneSnapshotEntry.fromCursorOrNull(zoneCursor)
        assertNotNull(validZone)
        assertEquals(SettingsDataStore.ZoneType.PWR_BIKE, validZone!!.zoneType)
        assertEquals(validZone, ZoneSnapshotEntry.fromCursor(zoneCursor))

        val zoneBatchCursor = MockCursorFactory.create(zoneColumns, zoneRows)
        assertEquals(listOf(validZone), ZoneSnapshotEntry.fromCursorBatch(zoneBatchCursor))

        val metricColumns = listOf(
            AthleteMetricsDbHelper.C_ID,
            AthleteMetricsDbHelper.TIMESTAMP_MS,
            AthleteMetricsDbHelper.METRIC_TYPE,
            AthleteMetricsDbHelper.VALUE
        )
        val metricRows = listOf(
            listOf<Any?>(10L, 1_700_000_000_000L, "UNKNOWN_METRIC_V99", 99.0),
            listOf<Any?>(11L, 1_700_000_001_000L, "WEIGHT_KG", 72.5)
        )
        val metricCursor = MockCursorFactory.create(metricColumns, metricRows)

        assertTrue(metricCursor.moveToFirst())
        assertNull("Unknown AthleteMetricType must return null", AthleteMetricEntry.fromCursorOrNull(metricCursor))
        assertTrue(metricCursor.moveToNext())
        val validMetric = AthleteMetricEntry.fromCursorOrNull(metricCursor)
        assertNotNull(validMetric)
        assertEquals(validMetric, AthleteMetricEntry.fromCursor(metricCursor))

        val metricBatchCursor = MockCursorFactory.create(metricColumns, metricRows)
        assertEquals(listOf(validMetric), AthleteMetricEntry.fromCursorBatch(metricBatchCursor))
    }
}
