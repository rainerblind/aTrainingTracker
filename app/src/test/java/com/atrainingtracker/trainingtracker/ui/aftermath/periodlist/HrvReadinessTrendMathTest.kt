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

package com.atrainingtracker.trainingtracker.ui.aftermath.periodlist

import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.database.hrv.HrvSensorModality
import com.atrainingtracker.trainingtracker.database.hrv.ReadinessStatus
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.sqrt

/**
 * Unit tests for [HrvReadinessTrendMath] verifying posture filtering, daily deduplication,
 * rolling 7-day average, Bessel-corrected 60-day SWC corridor calculation, training load alignment,
 * Rule 48 outlier Y-clamping, and touch hit resolution (`REQ-PER-033`, `TST-PER-041.1`..`TST-PER-041.3`).
 */
class HrvReadinessTrendMathTest {

    private fun createEntry(
        id: Long = 1L,
        dateIso: String,
        timestampMs: Long = 1730419200000L,
        posture: HrvPosture = HrvPosture.SUPINE,
        rmssdMs: Double = 50.0,
        lnRmssd: Double = 3.91,
        artifactRatePct: Double? = 1.0,
        isPrimaryForDay: Boolean = true
    ): HrvReadinessEntry {
        return HrvReadinessEntry(
            id = id,
            timestampMs = timestampMs,
            dateIso = dateIso,
            timezoneId = "UTC",
            restingHrBpm = 55,
            rmssdMs = rmssdMs,
            lnRmssd = lnRmssd,
            hrvScore100 = 20.0 * lnRmssd,
            sdnnMs = 60.0,
            artifactRatePct = artifactRatePct,
            durationSec = 60,
            posture = posture,
            isPrimaryForDay = isPrimaryForDay
        )
    }

    @Test
    fun testResolveAvailablePostures_picksPostureWithMaxValidCount() {
        val entries = listOf(
            createEntry(id = 1, dateIso = "2026-11-01", posture = HrvPosture.SEATED),
            createEntry(id = 2, dateIso = "2026-11-02", posture = HrvPosture.SEATED),
            createEntry(id = 3, dateIso = "2026-11-03", posture = HrvPosture.SEATED),
            createEntry(id = 4, dateIso = "2026-11-01", posture = HrvPosture.SUPINE),
            createEntry(id = 5, dateIso = "2026-11-02", posture = HrvPosture.SUPINE, artifactRatePct = 8.5) // Excluded!
        )

        val (defaultPosture, available) = HrvReadinessTrendMath.resolveAvailablePostures(entries)
        assertEquals(HrvPosture.SEATED, defaultPosture)
        assertEquals(listOf(HrvPosture.SEATED, HrvPosture.SUPINE), available)
    }

    @Test
    fun testCalculateTrendSeries_deduplicatesDailyReadingsAndFiltersArtifacts() {
        val entries = listOf(
            // Duplicate day 2026-11-01: primary=false at 07:00, primary=true at 08:00
            createEntry(id = 1, dateIso = "2026-11-01", timestampMs = 1000L, rmssdMs = 40.0, lnRmssd = 3.68, isPrimaryForDay = false),
            createEntry(id = 2, dateIso = "2026-11-01", timestampMs = 2000L, rmssdMs = 60.0, lnRmssd = 4.09, isPrimaryForDay = true),
            // High artifact rate (> 5.0%) -> must be skipped
            createEntry(id = 3, dateIso = "2026-11-02", artifactRatePct = 6.5, rmssdMs = 30.0, lnRmssd = 3.40),
            // Different posture -> must be skipped when SUPINE selected
            createEntry(id = 4, dateIso = "2026-11-03", posture = HrvPosture.STANDING, rmssdMs = 35.0, lnRmssd = 3.55)
        )

        val series = HrvReadinessTrendMath.calculateTrendSeries(
            entries = entries,
            selectedPosture = HrvPosture.SUPINE,
            metricMode = HrvTrendMetricMode.LN_RMSSD
        )

        assertEquals(1, series.points.size)
        val point = series.points.first()
        assertEquals("2026-11-01", point.dateIso)
        assertEquals(4.09, point.rawValue!!, 0.001)
        assertEquals(ReadinessStatus.CALIBRATING, point.status)
    }

    @Test
    fun testCalculateTrendSeries_7dRollingAverageRequiresAtLeast3Days() {
        val entries = listOf(
            createEntry(id = 1, dateIso = "2026-11-01", lnRmssd = 4.0),
            createEntry(id = 2, dateIso = "2026-11-02", lnRmssd = 4.2),
            createEntry(id = 3, dateIso = "2026-11-03", lnRmssd = 4.4)
        )

        val series = HrvReadinessTrendMath.calculateTrendSeries(
            entries = entries,
            selectedPosture = HrvPosture.SUPINE,
            metricMode = HrvTrendMetricMode.LN_RMSSD
        )

        assertEquals(3, series.points.size)
        // Day 1: only 1 day in 7d window -> null
        assertNull(series.points[0].mu7d)
        // Day 2: only 2 days in 7d window -> null
        assertNull(series.points[1].mu7d)
        // Day 3: 3 days in 7d window -> average (4.0 + 4.2 + 4.4) / 3 = 4.2
        assertNotNull(series.points[2].mu7d)
        assertEquals(4.2, series.points[2].mu7d!!, 0.001)
    }

    @Test
    fun testCalculateTrendSeries_60dSwcCorridorEvaluatesBesselSampleSdAndClassifiesStatus() {
        val entries = mutableListOf<HrvReadinessEntry>()
        // Generate 14 days of baseline readings with known mean and variance
        val baseValues = listOf(
            4.00, 4.10, 3.90, 4.05, 3.95, 4.15, 3.85,
            4.02, 3.98, 4.08, 3.92, 4.12, 3.88, 4.00
        )
        baseValues.forEachIndexed { i, v ->
            val day = String.format(java.util.Locale.US, "%02d", i + 1)
            entries.add(createEntry(id = i.toLong(), dateIso = "2026-11-$day", lnRmssd = v))
        }

        val series = HrvReadinessTrendMath.calculateTrendSeries(
            entries = entries,
            selectedPosture = HrvPosture.SUPINE,
            metricMode = HrvTrendMetricMode.LN_RMSSD
        )

        val lastPoint = series.points.last()
        assertNotNull(lastPoint.swcLower)
        assertNotNull(lastPoint.swcUpper)

        // Calculate expected Bessel sample SD over 14 points
        val expectedMean = baseValues.average()
        val sumSq = baseValues.sumOf { (it - expectedMean) * (it - expectedMean) }
        val expectedSampleSd = sqrt(sumSq / 13.0)
        val expectedSwc = 0.5 * expectedSampleSd

        assertEquals(expectedMean - expectedSwc, lastPoint.swcLower!!, 0.001)
        assertEquals(expectedMean + expectedSwc, lastPoint.swcUpper!!, 0.001)
        assertEquals(ReadinessStatus.OPTIMAL, lastPoint.status)
    }

    @Test
    fun testCalculateTrendSeries_alignsDailyTrainingLoads() {
        val entries = listOf(
            createEntry(id = 1, dateIso = "2026-11-01", lnRmssd = 4.0),
            createEntry(id = 2, dateIso = "2026-11-02", lnRmssd = 4.1)
        )
        val loads = mapOf(
            "2026-11-01" to 85.0,
            "2026-11-02" to 120.0
        )

        val series = HrvReadinessTrendMath.calculateTrendSeries(
            entries = entries,
            selectedPosture = HrvPosture.SUPINE,
            metricMode = HrvTrendMetricMode.LN_RMSSD,
            dailyTrainingLoads = loads
        )

        assertEquals(85.0, series.points[0].trainingLoad!!, 0.01)
        assertEquals(120.0, series.points[1].trainingLoad!!, 0.01)
        assertEquals(120.0, series.maxTrainingLoad, 0.01)
    }

    @Test
    fun testComputeOutlierResilientYDomain_clampsExtremesWhenNAtLeast4() {
        val points = listOf(
            HrvTrendPoint("2026-11-01", 1L, 4.0, null, null, null, ReadinessStatus.CALIBRATING),
            HrvTrendPoint("2026-11-02", 2L, 4.1, null, null, null, ReadinessStatus.CALIBRATING),
            HrvTrendPoint("2026-11-03", 3L, 4.2, null, null, null, ReadinessStatus.CALIBRATING),
            HrvTrendPoint("2026-11-04", 4L, 4.05, null, null, null, ReadinessStatus.CALIBRATING),
            HrvTrendPoint("2026-11-05", 5L, 12.0, null, null, null, ReadinessStatus.CALIBRATING) // Extreme outlier
        )

        val (yMin, yMax) = HrvReadinessTrendMath.computeOutlierResilientYDomain(points, HrvTrendMetricMode.LN_RMSSD)
        // Ensure yMax did not expand all the way to 12.0 + pad
        assertTrue("yMax ($yMax) must be clamped below raw outlier 12.0", yMax < 10.0)
        assertTrue("yMin ($yMin) must be non-negative and close to ~3.5", yMin >= 0.0 && yMin < 4.0)
    }

    @Test
    fun testFindNearestPoint_projectsTouchCoordinateCorrectly() {
        val points = listOf(
            HrvTrendPoint("2026-11-01", 1L, 4.0, null, null, null, ReadinessStatus.CALIBRATING),
            HrvTrendPoint("2026-11-02", 2L, 4.1, null, null, null, ReadinessStatus.CALIBRATING),
            HrvTrendPoint("2026-11-03", 3L, 4.2, null, null, null, ReadinessStatus.CALIBRATING)
        )

        val leftPad = 40f
        val plotW = 200f

        // Near start -> point 0
        val p0 = HrvReadinessTrendMath.findNearestPoint(50f, leftPad, plotW, points)
        assertEquals("2026-11-01", p0?.dateIso)

        // Near middle (leftPad + 100f = 140f) -> point 1
        val p1 = HrvReadinessTrendMath.findNearestPoint(140f, leftPad, plotW, points)
        assertEquals("2026-11-02", p1?.dateIso)

        // Near end (leftPad + 200f = 240f) -> point 2
        val p2 = HrvReadinessTrendMath.findNearestPoint(235f, leftPad, plotW, points)
        assertEquals("2026-11-03", p2?.dateIso)
    }

    @Test
    fun testCalculateTrendSeries_preservesNonHrvWorkoutDaysWithNullRawValueAndLoad() {
        val entries = listOf(
            createEntry(id = 1, dateIso = "2026-11-01", lnRmssd = 4.0),
            createEntry(id = 2, dateIso = "2026-11-03", lnRmssd = 4.2)
        )
        val loads = mapOf(
            "2026-11-02" to 95.0 // Non-HRV workout day in between
        )

        val series = HrvReadinessTrendMath.calculateTrendSeries(
            entries = entries,
            selectedPosture = HrvPosture.SUPINE,
            metricMode = HrvTrendMetricMode.LN_RMSSD,
            dailyTrainingLoads = loads
        )

        assertEquals(3, series.points.size)
        // Day 1: HRV reading
        assertEquals("2026-11-01", series.points[0].dateIso)
        assertEquals(4.0, series.points[0].rawValue!!, 0.001)
        assertNull(series.points[0].trainingLoad)

        // Day 2: Workout only, rawValue is null, load is 95.0
        assertEquals("2026-11-02", series.points[1].dateIso)
        assertNull(series.points[1].rawValue)
        assertEquals(95.0, series.points[1].trainingLoad!!, 0.01)

        // Day 3: HRV reading
        assertEquals("2026-11-03", series.points[2].dateIso)
        assertEquals(4.2, series.points[2].rawValue!!, 0.001)
        assertNull(series.points[2].trainingLoad)

        assertEquals(95.0, series.maxTrainingLoad, 0.01)
    }

    @Test
    fun testFindNearestPoint_calendarEpochDayProjectionWithMultiDayGaps() {
        // Multi-day gap: Nov 01 (day 0) and Nov 05 (day 4) -> 4 day span
        val points = listOf(
            HrvTrendPoint("2026-11-01", 1L, 4.0, null, null, null, ReadinessStatus.CALIBRATING),
            HrvTrendPoint("2026-11-05", 2L, 4.2, null, null, null, ReadinessStatus.CALIBRATING)
        )

        val leftPad = 40f
        val plotW = 200f

        // Touch at 20% along width: targetEpoch = 0 + 0.2 * 4 = 0.8 -> closer to day 0 (dist 0.8) than day 4 (dist 3.2)
        val pStart = HrvReadinessTrendMath.findNearestPoint(leftPad + 40f, leftPad, plotW, points)
        assertEquals("2026-11-01", pStart?.dateIso)

        // Touch at 80% along width: targetEpoch = 0 + 0.8 * 4 = 3.2 -> closer to day 4 (dist 0.8) than day 0 (dist 3.2)
        val pEnd = HrvReadinessTrendMath.findNearestPoint(leftPad + 160f, leftPad, plotW, points)
        assertEquals("2026-11-05", pEnd?.dateIso)
    }

    @Test
    fun testNotesPreservedInTrendPointsAndProvenanceBadgeParsing() {
        val entryWithNotes = createEntry(
            id = 10L,
            dateIso = "2026-11-01",
            posture = HrvPosture.OVERNIGHT_WEARABLE
        ).copy(notes = "HealthConnect:com.ouraring.oura:12345")

        val series = HrvReadinessTrendMath.calculateTrendSeries(
            entries = listOf(entryWithNotes),
            selectedPosture = HrvPosture.OVERNIGHT_WEARABLE,
            metricMode = HrvTrendMetricMode.LN_RMSSD,
            dailyTrainingLoads = emptyMap()
        )

        assertEquals(1, series.points.size)
        assertEquals("HealthConnect:com.ouraring.oura:12345", series.points[0].notes)

        // Test parseProvenanceBadge (REQ-PER-033.1)
        assertEquals("Health Connect (Oura)", parseProvenanceBadge("HealthConnect:com.ouraring.oura:12345"))
        assertEquals("Health Connect (Fitbit)", parseProvenanceBadge("HealthConnect:com.fitbit.FitbitMobile"))
        assertEquals("Health Connect (Whoop)", parseProvenanceBadge("HealthConnect:com.whoop.client"))
        assertEquals("Health Connect (Garmin)", parseProvenanceBadge("HealthConnect:com.garmin.android.apps.connectmobile"))
        assertEquals("Health Connect (Samsung Health)", parseProvenanceBadge("HealthConnect:com.sec.android.app.shealth"))
        assertEquals("Health Connect (Google Fit)", parseProvenanceBadge("HealthConnect:com.google.android.apps.fitness"))
        assertEquals("Health Connect", parseProvenanceBadge("HealthConnect"))
        assertEquals("Health Connect", parseProvenanceBadge(null))
    }

    @Test
    fun calculateTrendSeries_isolatesEcgAndOpticalCohortsAndDefaultsOpticalOnlyAthletes_TST_HRV_049() {
        // REQ-HRV-049.4 / TST-HRV-049.4: Isolated ECG vs Optical PPI cohorts and optical-only default selection
        val baseDate = java.time.LocalDate.of(2026, 11, 1)
        val ecgEntries = (0 until 15).map { i ->
            createEntry(
                id = (i + 1).toLong(),
                dateIso = baseDate.plusDays(i.toLong()).toString(),
                posture = HrvPosture.SUPINE,
                lnRmssd = 4.20 + (i % 2) * 0.04,
                rmssdMs = 66.0
            ).copy(sensorModality = com.atrainingtracker.trainingtracker.database.hrv.HrvSensorModality.ECG)
        }
        val opticalEntries = (10 until 15).map { i ->
            createEntry(
                id = (100 + i).toLong(),
                dateIso = baseDate.plusDays(i.toLong()).toString(),
                posture = HrvPosture.SUPINE,
                lnRmssd = 3.10,
                rmssdMs = 22.0
            ).copy(sensorModality = com.atrainingtracker.trainingtracker.database.hrv.HrvSensorModality.OPTICAL_PPI)
        }

        val pureEcg = HrvReadinessTrendMath.calculateTrendSeries(ecgEntries, HrvPosture.SUPINE)
        val mixed = HrvReadinessTrendMath.calculateTrendSeries(ecgEntries + opticalEntries, HrvPosture.SUPINE)

        assertEquals(com.atrainingtracker.trainingtracker.database.hrv.HrvSensorModality.ECG, mixed.sensorModality)
        assertEquals(
            listOf(
                com.atrainingtracker.trainingtracker.database.hrv.HrvSensorModality.ECG,
                com.atrainingtracker.trainingtracker.database.hrv.HrvSensorModality.OPTICAL_PPI
            ),
            mixed.availableModalities
        )
        assertEquals("ECG SWC lower bound must be untouched by optical readings", pureEcg.points.last().swcLower!!, mixed.points.last().swcLower!!, 1e-9)
        val opticalSub = mixed.seriesByModality[com.atrainingtracker.trainingtracker.database.hrv.HrvSensorModality.OPTICAL_PPI]
        assertNotNull(opticalSub)
        assertEquals(5, opticalSub!!.points.size)
        assertNull("Optical cohort with 5 days must not inherit ECG 60d SWC", opticalSub.points.last().swcLower)

        val opticalOnly = HrvReadinessTrendMath.calculateTrendSeries(opticalEntries, HrvPosture.SUPINE)
        assertEquals(com.atrainingtracker.trainingtracker.database.hrv.HrvSensorModality.OPTICAL_PPI, opticalOnly.sensorModality)
        assertEquals(5, opticalOnly.points.size)
        assertEquals(listOf(com.atrainingtracker.trainingtracker.database.hrv.HrvSensorModality.OPTICAL_PPI), opticalOnly.availableModalities)

        // REQ-HRV-049.4 / TST-HRV-049.4: Equal ECG vs Optical PPI counts must deterministically tie-break to ECG
        val tiedSeries = HrvReadinessTrendMath.calculateTrendSeries(
            ecgEntries.take(5) + opticalEntries,
            HrvPosture.SUPINE
        )
        assertEquals(
            "Tie between equal ECG and Optical PPI counts must default deterministically to ECG",
            com.atrainingtracker.trainingtracker.database.hrv.HrvSensorModality.ECG,
            tiedSeries.sensorModality
        )
    }

    @Test
    fun calculateTrendSeries_preservesQuantifiedAndLegacyContextTagsOnPoints_TST_HRV_054_1() {
        val entries = listOf(
            createEntry(id = 1L, dateIso = "2026-11-25", posture = HrvPosture.SUPINE)
                .copy(contextTags = "Alcohol:2,Travel"),
            createEntry(id = 2L, dateIso = "2026-11-26", posture = HrvPosture.SUPINE)
                .copy(contextTags = "Alcohol"),
            createEntry(id = 3L, dateIso = "2026-11-27", posture = HrvPosture.SUPINE)
                .copy(contextTags = null)
        )

        val series = HrvReadinessTrendMath.calculateTrendSeries(
            entries = entries,
            selectedPosture = HrvPosture.SUPINE,
            metricMode = HrvTrendMetricMode.LN_RMSSD
        )

        assertEquals(3, series.points.size)
        assertEquals("Alcohol:2,Travel", series.points[0].contextTags)
        assertEquals("Alcohol", series.points[1].contextTags)
        assertNull(series.points[2].contextTags)
    }

    @Test
    fun testResolveAvailablePostures_excludesStandaloneWellnessRowsWithoutHrvMetrics_TST_PER_041() {
        val standaloneSupine1 = HrvReadinessEntry(
            id = 1L,
            timestampMs = 1730419200000L,
            dateIso = "2026-11-01",
            timezoneId = "UTC",
            posture = HrvPosture.SUPINE,
            sleepDurationMin = 450,
            sleepQuality1To5 = 4
        )
        val standaloneSupine2 = HrvReadinessEntry(
            id = 2L,
            timestampMs = 1730505600000L,
            dateIso = "2026-11-02",
            timezoneId = "UTC",
            posture = HrvPosture.SUPINE,
            morningEnergy1To5 = 4
        )
        val validSeated = createEntry(
            id = 3L,
            dateIso = "2026-11-03",
            posture = HrvPosture.SEATED,
            rmssdMs = 58.0,
            lnRmssd = 4.06
        )

        val (defaultPosture, available) = HrvReadinessTrendMath.resolveAvailablePostures(
            listOf(standaloneSupine1, standaloneSupine2, validSeated)
        )
        assertEquals(HrvPosture.SEATED, defaultPosture)
        assertEquals(listOf(HrvPosture.SEATED), available)
    }

    @Test
    @Tst("TST-PER-041.3")
    fun testComputeXAxisGeometry_trainingLoadCenteredAtExactHalfDayMidpointBetweenConsecutiveDays_TST_PER_041() {
        val points = listOf(
            HrvTrendPoint("2026-11-01", 1L, 4.10, 4.05, 3.85, 4.25, ReadinessStatus.OPTIMAL, 65.0),
            HrvTrendPoint("2026-11-02", 2L, 4.22, 4.10, 3.85, 4.25, ReadinessStatus.OPTIMAL, 40.0),
            HrvTrendPoint("2026-11-03", 3L, 3.78, 4.02, 3.85, 4.25, ReadinessStatus.FATIGUED_LOW, 110.0),
            HrvTrendPoint("2026-11-04", 4L, 4.15, 4.06, 3.85, 4.25, ReadinessStatus.OPTIMAL, 25.0),
            HrvTrendPoint("2026-11-05", 5L, 4.35, 4.12, 3.85, 4.25, ReadinessStatus.ABOVE_NORMAL, 50.0)
        )

        val geometry = HrvReadinessTrendMath.computeXAxisGeometry(
            points = points,
            plotLeft = 48f,
            plotWidth = 300f,
            showTrainingLoad = true,
            minBarWidthPx = 9f,
            maxBarWidthPx = 42f
        )

        for (i in 0 until points.size - 1) {
            val dayD = points[i].epochDay
            val dayNext = points[i + 1].epochDay
            val xHrvD = geometry.hrvPointX(dayD)
            val xHrvNext = geometry.hrvPointX(dayNext)
            val xLoadD = geometry.trainingLoadCenterX(dayD)

            assertEquals(
                "Day ${points[i].dateIso} training load must sit at exact midpoint between Day D and Day D+1 morning HRV",
                0.5f * (xHrvD + xHrvNext),
                xLoadD,
                1e-3f
            )
            assertTrue("Morning HRV(D) < Load(D) < Morning HRV(D+1)", xHrvD < xLoadD && xLoadD < xHrvNext)
        }
    }

    @Test
    @Tst("TST-PER-041.3")
    fun testComputeXAxisGeometry_rightEdgePaddingPreventsClippingOnFinalDayLoadBar_TST_PER_041() {
        val leftPad = 48f
        val plotW = 300f
        val plotRight = leftPad + plotW

        // 1. Standard 5-day window with load on final day
        val shortPoints = (1..5).map { d ->
            val day = String.format(java.util.Locale.US, "%02d", d)
            HrvTrendPoint("2026-11-$day", d.toLong(), 4.1, 4.1, 3.9, 4.3, ReadinessStatus.OPTIMAL, 75.0)
        }
        val shortGeom = HrvReadinessTrendMath.computeXAxisGeometry(
            points = shortPoints,
            plotLeft = leftPad,
            plotWidth = plotW,
            showTrainingLoad = true,
            minBarWidthPx = 9f,
            maxBarWidthPx = 42f
        )
        val lastShort = shortPoints.last().epochDay
        assertTrue(
            "Last day load center must lie strictly right of last morning HRV",
            shortGeom.trainingLoadCenterX(lastShort) > shortGeom.hrvPointX(lastShort)
        )
        shortPoints.forEach { p ->
            assertTrue("Bar left must not clip left edge", shortGeom.trainingLoadBarLeftX(p.epochDay) >= leftPad - 1e-3f)
            assertTrue("Bar right must not clip right edge", shortGeom.trainingLoadBarRightX(p.epochDay) <= plotRight + 1e-3f)
        }

        // 2. Ultra-dense 180-day window where minBarWidthPx > pxPerDay: still zero left/right clipping
        val baseDate = java.time.LocalDate.of(2026, 6, 1)
        val densePoints = (0 until 180).map { offset ->
            HrvTrendPoint(
                dateIso = baseDate.plusDays(offset.toLong()).toString(),
                timestampMs = offset.toLong(),
                rawValue = 4.0,
                mu7d = 4.0,
                swcLower = 3.8,
                swcUpper = 4.2,
                status = ReadinessStatus.OPTIMAL,
                trainingLoad = 60.0
            )
        }
        val denseGeom = HrvReadinessTrendMath.computeXAxisGeometry(
            points = densePoints,
            plotLeft = leftPad,
            plotWidth = plotW,
            showTrainingLoad = true,
            minBarWidthPx = 9f,
            maxBarWidthPx = 42f
        )
        assertTrue(
            "Dense first bar left must stay within plotLeft",
            denseGeom.trainingLoadBarLeftX(densePoints.first().epochDay) >= leftPad - 1e-3f
        )
        assertTrue(
            "Dense final bar right must stay within plotRight",
            denseGeom.trainingLoadBarRightX(densePoints.last().epochDay) <= plotRight + 1e-3f
        )
    }

    @Test
    @Tst("TST-PER-041.3")
    fun testComputeXAxisGeometry_multiDayGapPreservesCalendarHalfDayOffset_TST_PER_041() {
        // Multi-day gap: Nov 01 and Nov 05 (Nov 02..04 missing)
        val points = listOf(
            HrvTrendPoint("2026-11-01", 1L, 4.0, null, null, null, ReadinessStatus.CALIBRATING, 85.0),
            HrvTrendPoint("2026-11-05", 5L, 4.2, null, null, null, ReadinessStatus.CALIBRATING, 40.0)
        )

        val geometry = HrvReadinessTrendMath.computeXAxisGeometry(
            points = points,
            plotLeft = 40f,
            plotWidth = 250f,
            showTrainingLoad = true,
            minBarWidthPx = 6f,
            maxBarWidthPx = 28f
        )

        val day1 = points[0].epochDay
        val virtualDay2 = day1 + 1L
        val day5 = points[1].epochDay

        // Nov 01 load must be halfway to virtual Nov 02, NOT halfway across the 4-day gap to Nov 05
        val expectedNov1LoadX = 0.5f * (geometry.hrvPointX(day1) + geometry.hrvPointX(virtualDay2))
        val gapMidpointX = 0.5f * (geometry.hrvPointX(day1) + geometry.hrvPointX(day5))
        assertEquals(expectedNov1LoadX, geometry.trainingLoadCenterX(day1), 1e-3f)
        assertTrue(
            "Nov 01 load must sit at D+0.5 rather than collapsing to multi-day gap midpoint",
            geometry.trainingLoadCenterX(day1) < gapMidpointX - 10f
        )
        assertTrue(
            "Final day load bar on Nov 05 must stay inside plotRight",
            geometry.trainingLoadBarRightX(day5) <= geometry.plotRight + 1e-3f
        )
    }

    @Test
    @Tst("TST-PER-041.3")
    fun testComputeXAxisGeometry_singleDayWithAndWithoutLoad_TST_PER_041() {
        val leftPad = 48f
        val plotW = 200f
        val singleWithLoad = listOf(
            HrvTrendPoint("2026-11-01", 1L, 4.1, null, null, null, ReadinessStatus.CALIBRATING, 90.0)
        )

        val geomWithLoad = HrvReadinessTrendMath.computeXAxisGeometry(
            points = singleWithLoad,
            plotLeft = leftPad,
            plotWidth = plotW,
            showTrainingLoad = true,
            minBarWidthPx = 6f,
            maxBarWidthPx = 28f
        )
        val day = singleWithLoad.first().epochDay
        assertEquals(leftPad + plotW * 0.25f, geomWithLoad.hrvPointX(day), 1e-3f)
        assertEquals(leftPad + plotW * 0.75f, geomWithLoad.trainingLoadCenterX(day), 1e-3f)
        assertTrue(geomWithLoad.trainingLoadBarLeftX(day) >= leftPad - 1e-3f)
        assertTrue(geomWithLoad.trainingLoadBarRightX(day) <= leftPad + plotW + 1e-3f)

        val geomWithoutLoad = HrvReadinessTrendMath.computeXAxisGeometry(
            points = singleWithLoad,
            plotLeft = leftPad,
            plotWidth = plotW,
            showTrainingLoad = false
        )
        assertEquals(leftPad + plotW * 0.5f, geomWithoutLoad.hrvPointX(day), 1e-3f)
    }

    @Test
    @Tst("TST-PER-041.3")
    fun testFindNearestPoint_withTrainingLoadAssociatesDayDLoadBarWithDayD_TST_PER_041() {
        val points = listOf(
            HrvTrendPoint("2026-11-01", 1L, 4.0, null, null, null, ReadinessStatus.OPTIMAL, 80.0),
            HrvTrendPoint("2026-11-02", 2L, 4.1, null, null, null, ReadinessStatus.OPTIMAL, 95.0),
            HrvTrendPoint("2026-11-03", 3L, 4.2, null, null, null, ReadinessStatus.OPTIMAL, 50.0)
        )
        val geometry = HrvReadinessTrendMath.computeXAxisGeometry(
            points = points,
            plotLeft = 48f,
            plotWidth = 300f,
            showTrainingLoad = true,
            minBarWidthPx = 9f,
            maxBarWidthPx = 42f
        )

        // Tapping Day 1 load bar center (D1 + 0.5) and right side (D1 + 0.65) must resolve to Day 1
        assertEquals(
            "2026-11-01",
            HrvReadinessTrendMath.findNearestPoint(geometry.trainingLoadCenterX(points[0].epochDay), geometry, points)?.dateIso
        )
        assertEquals(
            "2026-11-01",
            HrvReadinessTrendMath.findNearestPoint(geometry.epochToX(points[0].epochDay + 0.65), geometry, points)?.dateIso
        )
        // Tapping just left of Day 2 morning HRV (D2 - 0.15) must resolve to Day 2
        assertEquals(
            "2026-11-02",
            HrvReadinessTrendMath.findNearestPoint(geometry.epochToX(points[1].epochDay - 0.15), geometry, points)?.dateIso
        )
        // Tapping final day's load bar (D3 + 0.5) must resolve to Day 3
        assertEquals(
            "2026-11-03",
            HrvReadinessTrendMath.findNearestPoint(geometry.trainingLoadCenterX(points[2].epochDay), geometry, points)?.dateIso
        )

        // Workout-only day (rawValue == null) between HRV days: tapping its load bar resolves to it & anchors cursor to bar
        val workoutOnlyPoints = listOf(
            HrvTrendPoint("2026-11-01", 1L, 4.0, null, null, null, ReadinessStatus.OPTIMAL, null),
            HrvTrendPoint("2026-11-02", 2L, null, null, null, null, ReadinessStatus.OPTIMAL, 95.0),
            HrvTrendPoint("2026-11-03", 3L, 4.2, null, null, null, ReadinessStatus.OPTIMAL, null)
        )
        val woGeometry = HrvReadinessTrendMath.computeXAxisGeometry(
            points = workoutOnlyPoints,
            plotLeft = 48f,
            plotWidth = 300f,
            showTrainingLoad = true
        )
        val woHit = HrvReadinessTrendMath.findNearestPoint(
            woGeometry.trainingLoadCenterX(workoutOnlyPoints[1].epochDay),
            woGeometry,
            workoutOnlyPoints
        )
        assertEquals("2026-11-02", woHit?.dateIso)
        assertEquals(
            woGeometry.trainingLoadCenterX(workoutOnlyPoints[1].epochDay),
            HrvReadinessTrendMath.scrubCursorX(workoutOnlyPoints[1], woGeometry),
            1e-3f
        )
        assertEquals(
            woGeometry.hrvPointX(workoutOnlyPoints[0].epochDay),
            HrvReadinessTrendMath.scrubCursorX(workoutOnlyPoints[0], woGeometry),
            1e-3f
        )
    }

    @Test
    @Tst("TST-PER-041.3")
    fun testComputeYAxisSpec_narrowLnRmssdSpanProducesUniqueTwoDecimalLocaleTicks_TST_PER_041() {
        // Exact Pixel 10 narrow-span case (2.44 & 2.55 -> raw bounds 2.38..2.61, span 0.23 < 0.4)
        val pixel10De = HrvReadinessTrendMath.computeYAxisSpec(
            rawMin = 2.38,
            rawMax = 2.61,
            metricMode = HrvTrendMetricMode.LN_RMSSD,
            locale = java.util.Locale.GERMAN
        )
        assertTrue("Y-axis must enclose rawMin", pixel10De.yMin <= 2.38 + 1e-9)
        assertTrue("Y-axis must enclose rawMax", pixel10De.yMax >= 2.61 - 1e-9)
        assertEquals(2, pixel10De.decimalPlaces)
        assertEquals(
            "All formatted tick labels must be strictly unique",
            pixel10De.ticks.size,
            pixel10De.ticks.map { it.label }.distinct().size
        )
        assertTrue(
            "German locale labels must use decimal comma: ${pixel10De.ticks.map { it.label }}",
            pixel10De.ticks.all { it.label.contains(",") }
        )

        // Exact 0.20 span -> clean 0.05 nice steps: 2,40 / 2,45 / 2,50 / 2,55 / 2,60
        val exactDe = HrvReadinessTrendMath.computeYAxisSpec(
            rawMin = 2.40,
            rawMax = 2.60,
            metricMode = HrvTrendMetricMode.LN_RMSSD,
            locale = java.util.Locale.GERMAN
        )
        assertEquals(listOf("2,40", "2,45", "2,50", "2,55", "2,60"), exactDe.ticks.map { it.label })

        val exactEn = HrvReadinessTrendMath.computeYAxisSpec(
            rawMin = 2.40,
            rawMax = 2.60,
            metricMode = HrvTrendMetricMode.LN_RMSSD,
            locale = java.util.Locale.US
        )
        assertEquals(listOf("2.40", "2.45", "2.50", "2.55", "2.60"), exactEn.ticks.map { it.label })

        // Degenerate zero span and ultra-narrow 0.02 span still produce strictly unique ticks
        val flatSpec = HrvReadinessTrendMath.computeYAxisSpec(
            rawMin = 2.50,
            rawMax = 2.50,
            metricMode = HrvTrendMetricMode.LN_RMSSD,
            locale = java.util.Locale.GERMAN
        )
        assertTrue(flatSpec.ticks.size >= 2)
        assertEquals(flatSpec.ticks.size, flatSpec.ticks.map { it.label }.distinct().size)

        val ultraNarrow = HrvReadinessTrendMath.computeYAxisSpec(
            rawMin = 2.49,
            rawMax = 2.51,
            metricMode = HrvTrendMetricMode.LN_RMSSD,
            locale = java.util.Locale.GERMAN
        )
        assertEquals(ultraNarrow.ticks.size, ultraNarrow.ticks.map { it.label }.distinct().size)
    }

    @Test
    @Tst("TST-PER-041.3")
    fun testComputeYAxisSpec_wideLnRmssdAndRmssdSpansProduceCleanUniqueNiceSteps_TST_PER_041() {
        // Wide ln(rMSSD) span uses 1 decimal place and clean nice steps
        val wideLn = HrvReadinessTrendMath.computeYAxisSpec(
            rawMin = 3.60,
            rawMax = 4.50,
            metricMode = HrvTrendMetricMode.LN_RMSSD,
            locale = java.util.Locale.US
        )
        assertEquals(1, wideLn.decimalPlaces)
        assertEquals(wideLn.ticks.size, wideLn.ticks.map { it.label }.distinct().size)
        assertTrue(wideLn.yMin <= 3.60 + 1e-9 && wideLn.yMax >= 4.50 - 1e-9)

        // Narrow rMSSD (ms) span (Pixel 10 11.5 ms & 12.8 ms -> 9.7..14.6) uses clean integer steps
        val narrowRmssd = HrvReadinessTrendMath.computeYAxisSpec(
            rawMin = 9.7,
            rawMax = 14.6,
            metricMode = HrvTrendMetricMode.RMSSD,
            locale = java.util.Locale.GERMAN
        )
        assertEquals(0, narrowRmssd.decimalPlaces)
        assertEquals(listOf("8", "10", "12", "14", "16"), narrowRmssd.ticks.map { it.label })

        // Sub-1 ms rMSSD span automatically adopts 1 decimal place so labels stay unique
        val tinyRmssd = HrvReadinessTrendMath.computeYAxisSpec(
            rawMin = 11.1,
            rawMax = 11.9,
            metricMode = HrvTrendMetricMode.RMSSD,
            locale = java.util.Locale.GERMAN
        )
        assertEquals(1, tinyRmssd.decimalPlaces)
        assertEquals(tinyRmssd.ticks.size, tinyRmssd.ticks.map { it.label }.distinct().size)

        // Wide rMSSD span (20..115 ms) and extreme dynamic fallback (> 500 ms) stay unique and enclosing
        val wideRmssd = HrvReadinessTrendMath.computeYAxisSpec(
            rawMin = 20.0,
            rawMax = 115.0,
            metricMode = HrvTrendMetricMode.RMSSD,
            locale = java.util.Locale.US
        )
        assertEquals(0, wideRmssd.decimalPlaces)
        assertEquals(wideRmssd.ticks.size, wideRmssd.ticks.map { it.label }.distinct().size)
        assertTrue(wideRmssd.yMin <= 20.0 && wideRmssd.yMax >= 115.0)
    }

    @Test
    @Tst("TST-PER-041.3")
    fun testComputeXAxisGeometry_sparseTwoPointHorizontalPaddingPreservesHalfDayLoadCentering_TST_PER_041() {
        val plotLeft = 48f
        val plotWidth = 300f
        val plotRight = plotLeft + plotWidth

        // Exact 2-point sparse scenario (28 Nov, 29 Nov) without training load
        val twoPointsNoLoad = listOf(
            HrvTrendPoint("2026-11-28", 1L, 2.44, null, null, null, ReadinessStatus.CALIBRATING, null),
            HrvTrendPoint("2026-11-29", 2L, 2.55, null, null, null, ReadinessStatus.CALIBRATING, null)
        )
        val noLoadGeom = HrvReadinessTrendMath.computeXAxisGeometry(
            points = twoPointsNoLoad,
            plotLeft = plotLeft,
            plotWidth = plotWidth,
            showTrainingLoad = false,
            horizontalPlotPaddingPx = 12f
        )
        val xFirst = noLoadGeom.hrvPointX(twoPointsNoLoad[0].epochDay)
        val xLast = noLoadGeom.hrvPointX(twoPointsNoLoad[1].epochDay)
        assertTrue(
            "First sparse point ($xFirst) must have subtle left breathing room inside plotLeft ($plotLeft)",
            xFirst >= plotLeft + plotWidth * 0.08f - 1e-3f
        )
        assertTrue(
            "Last sparse point ($xLast) must have subtle right breathing room inside plotRight ($plotRight)",
            xLast <= plotRight - plotWidth * 0.08f + 1e-3f
        )
        assertEquals(
            "Sparse horizontal padding must be symmetric when load is off",
            xFirst - plotLeft,
            plotRight - xLast,
            1e-3f
        )

        // Same 2-point series with training load ON preserves ATT-9909 D + 0.5 midpoint & trailing clearance
        val twoPointsWithLoad = listOf(
            HrvTrendPoint("2026-11-28", 1L, 2.44, null, null, null, ReadinessStatus.CALIBRATING, 75.0),
            HrvTrendPoint("2026-11-29", 2L, 2.55, null, null, null, ReadinessStatus.CALIBRATING, 90.0)
        )
        val loadGeom = HrvReadinessTrendMath.computeXAxisGeometry(
            points = twoPointsWithLoad,
            plotLeft = plotLeft,
            plotWidth = plotWidth,
            showTrainingLoad = true,
            minBarWidthPx = 9f,
            maxBarWidthPx = 42f,
            horizontalPlotPaddingPx = 12f
        )
        val d1 = twoPointsWithLoad[0].epochDay
        val d2 = twoPointsWithLoad[1].epochDay
        assertTrue("First point must stay inset from plotLeft", loadGeom.hrvPointX(d1) > plotLeft + 12f)
        assertEquals(
            "Day 1 training load must remain dead-center between Day 1 and Day 2 morning HRV",
            0.5f * (loadGeom.hrvPointX(d1) + loadGeom.hrvPointX(d2)),
            loadGeom.trainingLoadCenterX(d1),
            1e-3f
        )
        assertTrue(
            "Final day training load bar (D2 + 0.5) must stay inside plotRight",
            loadGeom.trainingLoadBarRightX(d2) <= plotRight + 1e-3f
        )
    }

    @Test
    @Tst("TST-HRV-057")
    fun testCalculateTrendSeries_propagatesRestingHrBpmWithPostureAndModalityIsolation_TST_HRV_057() {
        val entries = listOf(
            createEntry(id = 1, dateIso = "2026-11-01", posture = HrvPosture.SUPINE, rmssdMs = 60.0, lnRmssd = 4.09)
                .copy(restingHrBpm = 50, sensorModality = HrvSensorModality.ECG),
            createEntry(id = 2, dateIso = "2026-11-03", posture = HrvPosture.SUPINE, rmssdMs = 52.0, lnRmssd = 3.95)
                .copy(restingHrBpm = 56, sensorModality = HrvSensorModality.ECG),
            createEntry(id = 3, dateIso = "2026-11-04", posture = HrvPosture.SUPINE, rmssdMs = 58.0, lnRmssd = 4.06)
                .copy(restingHrBpm = 0, sensorModality = HrvSensorModality.ECG),
            // Different modality (OPTICAL_PPI) on same posture must stay isolated
            createEntry(id = 4, dateIso = "2026-11-01", posture = HrvPosture.SUPINE, rmssdMs = 45.0, lnRmssd = 3.81)
                .copy(restingHrBpm = 62, sensorModality = HrvSensorModality.OPTICAL_PPI),
            // Different posture must stay isolated
            createEntry(id = 5, dateIso = "2026-11-01", posture = HrvPosture.SEATED, rmssdMs = 42.0, lnRmssd = 3.74)
                .copy(restingHrBpm = 68, sensorModality = HrvSensorModality.ECG)
        )

        val ecgSeries = HrvReadinessTrendMath.calculateTrendSeries(
            entries = entries,
            selectedPosture = HrvPosture.SUPINE,
            metricMode = HrvTrendMetricMode.LN_RMSSD,
            dailyTrainingLoads = mapOf("2026-11-02" to 90.0),
            selectedModality = HrvSensorModality.ECG
        )
        assertTrue("ECG series must report hasRestingHr == true", ecgSeries.hasRestingHr)
        assertEquals(4, ecgSeries.points.size)
        assertEquals(50, ecgSeries.points[0].restingHrBpm)
        assertNull("Workout-only day must not invent a restingHrBpm", ecgSeries.points[1].restingHrBpm)
        assertEquals(56, ecgSeries.points[2].restingHrBpm)
        assertNull("Non-positive restingHrBpm (0) must normalize to null", ecgSeries.points[3].restingHrBpm)

        val opticalSeries = ecgSeries.seriesByModality[HrvSensorModality.OPTICAL_PPI]
        assertNotNull(opticalSeries)
        assertEquals(1, opticalSeries!!.points.size)
        assertEquals(62, opticalSeries.points.first().restingHrBpm)

        val seatedSeries = HrvReadinessTrendMath.calculateTrendSeries(
            entries = entries,
            selectedPosture = HrvPosture.SEATED,
            metricMode = HrvTrendMetricMode.LN_RMSSD
        )
        assertEquals(68, seatedSeries.points.first().restingHrBpm)
    }

    @Test
    @Tst("TST-HRV-057")
    fun testComputeRhrYAxisSpec_uniqueIntegerNiceStepTicksAcrossNarrowWideSingleAndOutlierSpans_TST_HRV_057() {
        // 1. Empty or all-null RHR -> null
        val noRhrPoints = listOf(
            HrvTrendPoint("2026-11-01", 1L, 4.10, null, null, null, ReadinessStatus.CALIBRATING, restingHrBpm = null),
            HrvTrendPoint("2026-11-02", 2L, 4.20, null, null, null, ReadinessStatus.CALIBRATING, restingHrBpm = 0)
        )
        assertNull(HrvReadinessTrendMath.computeRhrYAxisSpec(noRhrPoints, java.util.Locale.ENGLISH))

        // 2. Single-day & flat RHR (52 bpm) -> clean integer ticks enclosing 52 with >= 2 unique ticks
        val singleDayRhr = listOf(
            HrvTrendPoint("2026-11-01", 1L, 4.10, null, null, null, ReadinessStatus.CALIBRATING, restingHrBpm = 52)
        )
        val singleSpec = HrvReadinessTrendMath.computeRhrYAxisSpec(singleDayRhr, java.util.Locale.GERMAN)
        assertNotNull(singleSpec)
        assertEquals(0, singleSpec!!.decimalPlaces)
        assertTrue("Single-day RHR axis must enclose 52 bpm", singleSpec.yMin < 52.0 && singleSpec.yMax > 52.0)
        assertTrue(singleSpec.ticks.size in 2..6)
        assertEquals(singleSpec.ticks.size, singleSpec.ticks.map { it.label }.distinct().size)
        singleSpec.ticks.forEach { tick ->
            assertEquals("RHR tick must be exact integer", kotlin.math.round(tick.value), tick.value, 1e-9)
            assertFalse("Integer bpm label must have no decimal separator: ${tick.label}", tick.label.contains(".") || tick.label.contains(","))
        }

        // 3. Realistic narrow endurance RHR range (47..56 bpm)
        val normalRhr = listOf(50, 48, 56, 51, 47).mapIndexed { idx, bpm ->
            HrvTrendPoint("2026-11-0${idx + 1}", idx.toLong(), 4.1, null, null, null, ReadinessStatus.OPTIMAL, restingHrBpm = bpm)
        }
        val normalSpec = HrvReadinessTrendMath.computeRhrYAxisSpec(normalRhr, java.util.Locale.ENGLISH)
        assertNotNull(normalSpec)
        assertTrue("Normal RHR axis must enclose 47..56 bpm", normalSpec!!.yMin <= 47.0 && normalSpec.yMax >= 56.0)
        assertTrue(normalSpec.ticks.size in 2..6)
        assertEquals(normalSpec.ticks.size, normalSpec.ticks.map { it.label }.distinct().size)
        for (i in 1 until normalSpec.ticks.size) {
            assertTrue("RHR ticks must be strictly ascending", normalSpec.ticks[i].value > normalSpec.ticks[i - 1].value)
        }

        // 4. Wide RHR range (42..88 bpm)
        val wideRhr = listOf(42, 55, 70, 88).mapIndexed { idx, bpm ->
            HrvTrendPoint("2026-11-0${idx + 1}", idx.toLong(), 4.0, null, null, null, ReadinessStatus.OPTIMAL, restingHrBpm = bpm)
        }
        val wideSpec = HrvReadinessTrendMath.computeRhrYAxisSpec(wideRhr, java.util.Locale.US)
        assertNotNull(wideSpec)
        assertTrue(wideSpec!!.yMin <= 42.0 && wideSpec.yMax >= 88.0)
        assertTrue(wideSpec.ticks.size in 2..6)
        assertEquals(wideSpec.ticks.size, wideSpec.ticks.map { it.label }.distinct().size)

        // 5. Rule 48 IQR outlier clamping: single anomalous 140 bpm reading must not compress normal 48..54 bpm range
        val outlierRhr = listOf(48, 50, 51, 52, 53, 54, 140).mapIndexed { idx, bpm ->
            HrvTrendPoint("2026-11-0${idx + 1}", idx.toLong(), 4.1, null, null, null, ReadinessStatus.OPTIMAL, restingHrBpm = bpm)
        }
        val outlierSpec = HrvReadinessTrendMath.computeRhrYAxisSpec(outlierRhr, java.util.Locale.ENGLISH)
        assertNotNull(outlierSpec)
        assertTrue(
            "Outlier 140 bpm must be clamped so normal 48..54 bpm range stays readable (yMax=${outlierSpec!!.yMax})",
            outlierSpec.yMax < 75.0 && outlierSpec.yMin <= 48.0 && outlierSpec.yMax >= 54.0
        )
    }

    @Test
    @Tst("TST-HRV-057")
    fun testRestingHrDayDAlignment_preservesHalfDayTrainingLoadGeometryAndRightPadInvariance_TST_HRV_057() {
        // ATT-10072: Reclaimed horizontal left/right padding at 1.0x and 1.3x font scale
        assertEquals(30, resolveHrvCanvasLeftPadDp(fontScale = 1.0f))
        assertEquals(38, resolveHrvCanvasLeftPadDp(fontScale = 1.3f))
        assertEquals(8, resolveHrvCanvasRightPadDp(showRestingHr = false, hasRestingHr = true, fontScale = 1.0f))
        assertEquals(8, resolveHrvCanvasRightPadDp(showRestingHr = true, hasRestingHr = false, fontScale = 1.0f))
        assertEquals(29, resolveHrvCanvasRightPadDp(showRestingHr = true, hasRestingHr = true, fontScale = 1.0f))
        assertEquals(37, resolveHrvCanvasRightPadDp(showRestingHr = true, hasRestingHr = true, fontScale = 1.3f))
        // Reclaimed plot width is strictly wider than legacy 48dp left + 42dp/16dp right pads
        assertTrue(
            resolveHrvCanvasLeftPadDp(1.0f) + resolveHrvCanvasRightPadDp(true, true, 1.0f) < 48 + 42
        )
        assertTrue(
            resolveHrvCanvasLeftPadDp(1.0f) + resolveHrvCanvasRightPadDp(false, true, 1.0f) < 48 + 16
        )

        val points = listOf(
            HrvTrendPoint("2026-11-01", 1L, 4.10, 4.05, 3.85, 4.25, ReadinessStatus.OPTIMAL, 65.0, restingHrBpm = 50),
            HrvTrendPoint("2026-11-02", 2L, 4.22, 4.10, 3.85, 4.25, ReadinessStatus.OPTIMAL, 40.0, restingHrBpm = 48),
            HrvTrendPoint("2026-11-03", 3L, 3.78, 4.02, 3.85, 4.25, ReadinessStatus.FATIGUED_LOW, 110.0, restingHrBpm = 56)
        )
        val leftPad = resolveHrvCanvasLeftPadDp(1.0f).toFloat()
        val rhrRightPad = resolveHrvCanvasRightPadDp(showRestingHr = true, hasRestingHr = true, fontScale = 1.0f).toFloat()
        val plotW = 360f - leftPad - rhrRightPad
        val geometry = HrvReadinessTrendMath.computeXAxisGeometry(
            points = points,
            plotLeft = leftPad,
            plotWidth = plotW,
            showTrainingLoad = true
        )

        val d1 = points[0].epochDay
        val d2 = points[1].epochDay
        val d3 = points[2].epochDay
        // Day D morning RHR shares x(hrv, D), strictly preceding Day D training load at D + 0.5
        assertTrue(geometry.hrvPointX(d1) < geometry.trainingLoadCenterX(d1))
        assertEquals(
            "ATT-9909 half-day load midpoint invariance must hold with right RHR Y-axis active",
            0.5f * (geometry.hrvPointX(d1) + geometry.hrvPointX(d2)),
            geometry.trainingLoadCenterX(d1),
            1e-3f
        )
        assertTrue(
            "Final Day D3 + 0.5 bar must stay strictly inside narrowed plotRight",
            geometry.trainingLoadBarRightX(d3) <= geometry.plotRight + 1e-3f
        )
    }

    @Test
    @Tst("TST-HRV-057")
    fun testComputeHrvWeekendBands_shadesSatSunClampedToPlotAcrossMonthYearAndMultiWeekSpans_TST_HRV_057() {
        val plotLeft = 30f
        val plotWidth = 300f
        val plotRight = plotLeft + plotWidth

        // 1. Pure weekday span (Mon 2026-11-30 .. Fri 2026-12-04) -> 0 weekend bands
        val weekdayPoints = listOf("2026-11-30", "2026-12-02", "2026-12-04").mapIndexed { idx, iso ->
            HrvTrendPoint(iso, idx.toLong(), 3.0, null, null, null, ReadinessStatus.OPTIMAL)
        }
        val weekdayGeom = HrvReadinessTrendMath.computeXAxisGeometry(
            points = weekdayPoints,
            plotLeft = plotLeft,
            plotWidth = plotWidth,
            showTrainingLoad = false,
            horizontalPlotPaddingPx = 6f
        )
        assertTrue(
            "Pure weekday range must not produce weekend bands",
            computeHrvWeekendBands(weekdayGeom).isEmpty()
        )

        // 2. PO screenshot span (Sat 2026-11-28 .. Fri 2026-12-04) -> 1 exact Sat–Mon band enclosing Sat & Sun load bars
        val poPoints = listOf(
            HrvTrendPoint("2026-11-28", 1L, 2.44, null, null, null, ReadinessStatus.CALIBRATING, 65.0, restingHrBpm = 73),
            HrvTrendPoint("2026-11-29", 2L, 2.55, null, null, null, ReadinessStatus.CALIBRATING, 80.0, restingHrBpm = 77),
            HrvTrendPoint("2026-11-30", 3L, 3.07, 2.69, null, null, ReadinessStatus.CALIBRATING, 40.0, restingHrBpm = 75),
            HrvTrendPoint("2026-12-04", 4L, 2.38, 2.61, null, null, ReadinessStatus.CALIBRATING, null, restingHrBpm = 77)
        )
        val poGeom = HrvReadinessTrendMath.computeXAxisGeometry(
            points = poPoints,
            plotLeft = plotLeft,
            plotWidth = plotWidth,
            showTrainingLoad = true,
            horizontalPlotPaddingPx = 6f
        )
        val poBands = computeHrvWeekendBands(poGeom)
        assertEquals(1, poBands.size)
        val satEpoch = java.time.LocalDate.parse("2026-11-28").toEpochDay()
        val sunEpoch = java.time.LocalDate.parse("2026-11-29").toEpochDay()
        val monEpoch = java.time.LocalDate.parse("2026-11-30").toEpochDay()
        assertEquals(satEpoch, poBands[0].startEpochDay)
        assertEquals(monEpoch, poBands[0].endEpochDay)
        assertEquals(poGeom.hrvPointX(satEpoch), poBands[0].leftX, 1e-3f)
        assertEquals(poGeom.hrvPointX(monEpoch), poBands[0].rightX, 1e-3f)
        assertTrue(poBands[0].leftX >= plotLeft && poBands[0].rightX <= plotRight)
        assertTrue(
            "Saturday training load bar (Sat+0.5) must sit inside weekend band",
            poGeom.trainingLoadCenterX(satEpoch) > poBands[0].leftX &&
                poGeom.trainingLoadCenterX(satEpoch) < poBands[0].rightX
        )
        assertTrue(
            "Sunday training load bar (Sun+0.5) must sit inside weekend band",
            poGeom.trainingLoadCenterX(sunEpoch) > poBands[0].leftX &&
                poGeom.trainingLoadCenterX(sunEpoch) < poBands[0].rightX
        )

        // 3. Series starting on Sunday (2026-11-29 .. 2026-12-03) -> left edge clamped cleanly to plotLeft
        val sunStartPoints = listOf("2026-11-29", "2026-12-01", "2026-12-03").mapIndexed { idx, iso ->
            HrvTrendPoint(iso, idx.toLong(), 3.2, null, null, null, ReadinessStatus.OPTIMAL)
        }
        val sunStartGeom = HrvReadinessTrendMath.computeXAxisGeometry(
            points = sunStartPoints,
            plotLeft = plotLeft,
            plotWidth = plotWidth,
            showTrainingLoad = false,
            horizontalPlotPaddingPx = 6f
        )
        val sunBands = computeHrvWeekendBands(sunStartGeom)
        assertEquals(1, sunBands.size)
        assertEquals(plotLeft, sunBands[0].leftX, 1e-3f)
        assertEquals(sunStartGeom.hrvPointX(monEpoch), sunBands[0].rightX, 1e-3f)

        // 4. Month boundary (Fri 2026-10-30 .. Tue 2026-11-03) -> Sat 2026-10-31 .. Mon 2026-11-02
        val monthPoints = listOf("2026-10-30", "2026-11-03").mapIndexed { idx, iso ->
            HrvTrendPoint(iso, idx.toLong(), 3.8, null, null, null, ReadinessStatus.OPTIMAL)
        }
        val monthBands = computeHrvWeekendBands(
            HrvReadinessTrendMath.computeXAxisGeometry(monthPoints, plotLeft, plotWidth, false, horizontalPlotPaddingPx = 6f)
        )
        assertEquals(1, monthBands.size)
        assertEquals(java.time.LocalDate.parse("2026-10-31").toEpochDay(), monthBands[0].startEpochDay)
        assertEquals(java.time.LocalDate.parse("2026-11-02").toEpochDay(), monthBands[0].endEpochDay)

        // 5. Year-crossing weekend (Fri 2022-12-30 .. Tue 2023-01-03 -> Sat 2022-12-31 .. Mon 2023-01-02)
        val yearCrossPoints = listOf("2022-12-30", "2023-01-03").mapIndexed { idx, iso ->
            HrvTrendPoint(iso, idx.toLong(), 3.9, null, null, null, ReadinessStatus.OPTIMAL)
        }
        val yearCrossBands = computeHrvWeekendBands(
            HrvReadinessTrendMath.computeXAxisGeometry(yearCrossPoints, plotLeft, plotWidth, false, horizontalPlotPaddingPx = 6f)
        )
        assertEquals(1, yearCrossBands.size)
        assertEquals(java.time.LocalDate.parse("2022-12-31").toEpochDay(), yearCrossBands[0].startEpochDay)
        assertEquals(java.time.LocalDate.parse("2023-01-02").toEpochDay(), yearCrossBands[0].endEpochDay)

        // 6. Multi-week span across year change (Thu 2026-12-24 .. Wed 2027-01-06 -> 2 full weekends)
        val multiWeekPoints = listOf("2026-12-24", "2027-01-06").mapIndexed { idx, iso ->
            HrvTrendPoint(iso, idx.toLong(), 4.0, null, null, null, ReadinessStatus.OPTIMAL)
        }
        val multiWeekBands = computeHrvWeekendBands(
            HrvReadinessTrendMath.computeXAxisGeometry(multiWeekPoints, plotLeft, plotWidth, false, horizontalPlotPaddingPx = 6f)
        )
        assertEquals(2, multiWeekBands.size)
        assertEquals(java.time.LocalDate.parse("2026-12-26").toEpochDay(), multiWeekBands[0].startEpochDay)
        assertEquals(java.time.LocalDate.parse("2027-01-02").toEpochDay(), multiWeekBands[1].startEpochDay)
        multiWeekBands.forEach { band ->
            assertTrue(band.leftX >= plotLeft && band.rightX <= plotRight && band.rightX > band.leftX)
        }

        // 7. Single-day edge cases: Saturday shaded, Sunday shaded, Wednesday unshaded
        val singleSat = computeHrvWeekendBands(
            HrvReadinessTrendMath.computeXAxisGeometry(
                listOf(HrvTrendPoint("2026-11-28", 1L, 3.0, null, null, null, ReadinessStatus.OPTIMAL)),
                plotLeft, plotWidth, false
            )
        )
        assertEquals(1, singleSat.size)
        assertTrue(singleSat[0].leftX >= plotLeft && singleSat[0].rightX <= plotRight)

        val singleWed = computeHrvWeekendBands(
            HrvReadinessTrendMath.computeXAxisGeometry(
                listOf(HrvTrendPoint("2026-12-02", 1L, 3.0, null, null, null, ReadinessStatus.OPTIMAL)),
                plotLeft, plotWidth, false
            )
        )
        assertTrue(singleWed.isEmpty())
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-PER-039.4")
    fun testNullZeroAndNonFiniteOvernightRowsOmittedFromTrend_andMultiPackageProvenanceBadge_tstPer039_4() {
        val entries = listOf(
            createEntry(id = 1L, dateIso = "2026-12-01", posture = HrvPosture.SUPINE, rmssdMs = 60.0, lnRmssd = 4.09),
            HrvReadinessEntry(
                id = 2L,
                timestampMs = 1_764_650_000_000L,
                dateIso = "2026-12-01",
                timezoneId = "UTC",
                restingHrBpm = 50,
                rmssdMs = null,
                lnRmssd = null,
                posture = HrvPosture.OVERNIGHT_WEARABLE,
                isPrimaryForDay = true,
                notes = "HealthConnect:fi.polar.polarflow",
                sleepDurationMin = 450
            ),
            HrvReadinessEntry(
                id = 3L,
                timestampMs = 1_764_736_400_000L,
                dateIso = "2026-12-02",
                timezoneId = "UTC",
                restingHrBpm = 51,
                rmssdMs = 0.0,
                lnRmssd = Double.NaN,
                posture = HrvPosture.OVERNIGHT_WEARABLE,
                isPrimaryForDay = true,
                notes = "HealthConnect:fi.polar.polarflow"
            )
        )

        val (defaultPosture, availablePostures) = HrvReadinessTrendMath.resolveAvailablePostures(entries)
        assertEquals(HrvPosture.SUPINE, defaultPosture)
        assertEquals(listOf(HrvPosture.SUPINE), availablePostures)

        val overnightOnlySeries = HrvReadinessTrendMath.calculateTrendSeries(
            entries = entries.filter { it.posture == HrvPosture.OVERNIGHT_WEARABLE },
            selectedPosture = HrvPosture.OVERNIGHT_WEARABLE,
            metricMode = HrvTrendMetricMode.RMSSD
        )
        assertTrue("Null/zero/NaN OVERNIGHT_WEARABLE rows must not plot synthetic 0.0 ms points", overnightOnlySeries.points.isEmpty())
        assertTrue(overnightOnlySeries.availablePostures.isEmpty())

        assertEquals("Health Connect (Polar)", parseProvenanceBadge("HealthConnect:fi.polar.polarflow"))
        assertEquals(
            "Health Connect (Oura / Polar)",
            parseProvenanceBadge("HealthConnect:com.ouraring.oura,fi.polar.polarflow")
        )
    }
}
