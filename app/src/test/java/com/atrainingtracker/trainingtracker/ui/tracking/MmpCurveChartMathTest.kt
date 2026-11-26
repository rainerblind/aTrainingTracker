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

package com.atrainingtracker.trainingtracker.ui.tracking

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for shared pure-Kotlin [MmpCurveChartMath] logarithmic X-axis bounds,
 * tick resolution, Y-axis headroom/finite guards, and point projection (REQ-TRK-058.4, TST-TRK-058.4, ATT-9719).
 */
class MmpCurveChartMathTest {

    @Test
    fun defaultLiveDomain_eliminates20mTo2hDeadZone() {
        val bounds = MmpCurveChartMath.resolveXAxisBounds(listOf(5, 60, 300, 1200))
        assertEquals(5, bounds.minDurationSec)
        assertEquals(1200, bounds.maxDurationSec)

        assertEquals(0.0f, MmpCurveChartMath.durationToLogFraction(5, bounds.minDurationSec, bounds.maxDurationSec), 0.0001f)
        assertEquals(1.0f, MmpCurveChartMath.durationToLogFraction(1200, bounds.minDurationSec, bounds.maxDurationSec), 0.0001f)

        val f1m = MmpCurveChartMath.durationToLogFraction(60, bounds.minDurationSec, bounds.maxDurationSec)
        val f5m = MmpCurveChartMath.durationToLogFraction(300, bounds.minDurationSec, bounds.maxDurationSec)
        assertTrue("1m strictly between 5s and 5m", f1m > 0.0f && f1m < f5m)
        assertTrue("5m strictly between 1m and 20m", f5m < 1.0f)
    }

    @Test
    fun resolveXAxisBounds_expandsCleanlyForExtendedDurations() {
        val bounds = MmpCurveChartMath.resolveXAxisBounds(listOf(1, 5, 60, 300, 1200, 3600))
        assertEquals(1, bounds.minDurationSec)
        assertEquals(3600, bounds.maxDurationSec)

        val ticks = MmpCurveChartMath.resolveAxisTicks(bounds)
        assertEquals(listOf(1, 5, 60, 300, 1200, 3600), ticks.map { it.durationSeconds })
        assertEquals(listOf("1s", "5s", "1m", "5m", "20m", "1h"), ticks.map { it.label })
    }

    @Test
    fun resolveXAxisBounds_handlesEmptyAndNonPositiveDurations() {
        val bounds = MmpCurveChartMath.resolveXAxisBounds(listOf(-10, 0))
        assertEquals(MmpCurveChartMath.DEFAULT_LIVE_MIN_DURATION_SEC, bounds.minDurationSec)
        assertEquals(MmpCurveChartMath.DEFAULT_LIVE_MAX_DURATION_SEC, bounds.maxDurationSec)
    }

    @Test
    fun logFractionToDuration_invertsDurationToLogFraction() {
        val durations = listOf(5, 15, 60, 300, 1200)
        for (d in durations) {
            val frac = MmpCurveChartMath.durationToLogFraction(d, 5, 1200)
            val roundTrip = MmpCurveChartMath.logFractionToDuration(frac, 5, 1200)
            assertEquals("Round-trip failed for ${d}s", d.toDouble(), roundTrip, 0.01)
        }
    }

    @Test
    fun resolveYAxisMaxWatts_guardsNonFiniteAndRespectsFloorAndInstantaneous() {
        val withBadData = MmpCurveChartMath.resolveYAxisMaxWatts(
            listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, -50.0, 200.0),
            instantaneousPower = Double.NaN
        )
        assertEquals(400.0, withBadData, 0.001)

        val withHighInstant = MmpCurveChartMath.resolveYAxisMaxWatts(
            listOf(250.0),
            instantaneousPower = 900.0
        )
        assertEquals(900.0 * 1.15, withHighInstant, 0.001)
    }

    @Test
    fun mapSeriesToNormalizedPoints_supportsSinglePointFirstMinuteAndFiltersInvalidEntries() {
        val bounds = MmpXAxisBounds(5, 1200)
        val points = MmpCurveChartMath.mapSeriesToNormalizedPoints(
            series = mapOf(
                0 to 300.0,
                5 to 420.0,
                60 to Double.NaN,
                300 to 0.0,
                1200 to Double.POSITIVE_INFINITY
            ),
            bounds = bounds,
            maxWatts = 500.0
        )

        assertEquals(1, points.size)
        assertEquals(5, points[0].durationSeconds)
        assertEquals(420.0, points[0].watts, 0.001)
        assertEquals(0.0f, points[0].normX, 0.0001f)
        assertEquals(0.84f, points[0].normY, 0.001f)
    }

    @Test
    fun formatDurationLabel_formatsSecondsMinutesAndHours() {
        assertEquals("1s", MmpCurveChartMath.formatDurationLabel(1))
        assertEquals("5s", MmpCurveChartMath.formatDurationLabel(5))
        assertEquals("1m", MmpCurveChartMath.formatDurationLabel(60))
        assertEquals("1m30s", MmpCurveChartMath.formatDurationLabel(90))
        assertEquals("5m", MmpCurveChartMath.formatDurationLabel(300))
        assertEquals("20m", MmpCurveChartMath.formatDurationLabel(1200))
        assertEquals("1h", MmpCurveChartMath.formatDurationLabel(3600))
        assertEquals("1h30m", MmpCurveChartMath.formatDurationLabel(5400))
        assertEquals("2h", MmpCurveChartMath.formatDurationLabel(7200))
    }
}
