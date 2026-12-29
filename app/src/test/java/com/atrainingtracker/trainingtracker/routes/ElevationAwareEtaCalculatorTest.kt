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

package com.atrainingtracker.trainingtracker.routes

import android.content.Context
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.google.android.gms.maps.model.LatLng
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.util.Locale

class ElevationAwareEtaCalculatorTest {

    @Test
    fun calcEta_flatTerrain_durationEqualsDistanceOverSpeed() {
        val distMeters = 10000.0 // 10 km
        val climbMeters = 0.0

        // Cycling default: 20 km/h = 10000m / (20/3.6) = 1800 seconds (30 mins)
        val result = ElevationAwareEtaCalculator.calculateEta(
            remainingDistanceMeters = distMeters,
            remainingClimbMeters = climbMeters,
            sportType = BSportType.BIKE
        )

        assertEquals(1800.0, result.durationSeconds, 0.5)
        assertEquals("~30 min", result.formattedDuration)
    }

    @Test
    fun calcEta_climbingTerrain_addsClimbPenaltyAccurately() {
        val distMeters = 5000.0 // 5 km
        val climbMeters = 300.0 // 300m climb

        // Flat time: 5000 / (20/3.6) = 900 seconds (15 mins)
        // Climb penalty at 500 m/h: 300 / (500/3600) = 2160 seconds (36 mins)
        // Total duration: 900 + 2160 = 3060 seconds (51 mins)
        val result = ElevationAwareEtaCalculator.calculateEta(
            remainingDistanceMeters = distMeters,
            remainingClimbMeters = climbMeters,
            sportType = BSportType.BIKE
        )

        assertEquals(3060.0, result.durationSeconds, 0.5)
        assertEquals("~51 min", result.formattedDuration)
    }

    @Test
    fun calcEta_withCurrentSpeed_usesSmoothedSpeed() {
        val distMeters = 6000.0
        val climbMeters = 0.0
        val speedMps = 6.0 // 21.6 km/h

        val result = ElevationAwareEtaCalculator.calculateEta(
            remainingDistanceMeters = distMeters,
            remainingClimbMeters = climbMeters,
            currentSpeedMps = speedMps,
            sportType = BSportType.BIKE
        )

        // 6000 / 6.0 = 1000 seconds (~17 mins)
        assertEquals(1000.0, result.durationSeconds, 0.5)
        assertEquals("~17 min", result.formattedDuration)
    }

    @Test
    fun calculateClimbAlongPath_sumsOnlyPositiveAscents() {
        val p1 = PathPoint(0.0, LatLng(48.0, 9.0), 300.0)
        val p2 = PathPoint(100.0, LatLng(48.01, 9.0), 350.0) // +50
        val p3 = PathPoint(200.0, LatLng(48.02, 9.0), 320.0) // -30 (descent ignored)
        val p4 = PathPoint(300.0, LatLng(48.03, 9.0), 380.0) // +60
        val path = listOf(p1, p2, p3, p4)

        val climb = ElevationAwareEtaCalculator.calculateClimbAlongPath(path, 0, 0.0)
        assertEquals(110.0, climb, 0.01) // 50 + 60 = 110m
    }

    @Test
    fun calculateReverseClimbAlongPath_sumsInvertedAscents() {
        val p1 = PathPoint(0.0, LatLng(48.0, 9.0), 300.0)
        val p2 = PathPoint(100.0, LatLng(48.01, 9.0), 350.0)
        val p3 = PathPoint(200.0, LatLng(48.02, 9.0), 320.0)
        val p4 = PathPoint(300.0, LatLng(48.03, 9.0), 380.0)
        val path = listOf(p1, p2, p3, p4)

        // Moving in reverse from p4 (380m) to p3 (320m): descent -60 (0 gain)
        // From p3 (320m) to p2 (350m): ascent +30m!
        // From p2 (350m) to p1 (300m): descent -50 (0 gain)
        // Total reverse climb: 30m
        val reverseClimb = ElevationAwareEtaCalculator.calculateReverseClimbAlongPath(path, 2, 0.0)
        assertEquals(30.0, reverseClimb, 0.01)
    }

    @Test
    fun formatDuration_variousThresholds() {
        assertEquals("< 1 min", ElevationAwareEtaCalculator.formatDuration(20.0))
        assertEquals("~5 min", ElevationAwareEtaCalculator.formatDuration(300.0))
        assertEquals("~1 h", ElevationAwareEtaCalculator.formatDuration(3600.0))
        assertEquals("~1 h 15 min", ElevationAwareEtaCalculator.formatDuration(4500.0))
    }

    @Test
    @Tst("TST-MAP-086.4")
    fun calculateClimb_outOfBoundsAndTerminalReverseIndex_handledSafely() {
        val path = listOf(
            PathPoint(0.0, LatLng(48.0, 9.0), 300.0),
            PathPoint(100.0, LatLng(48.01, 9.0), 400.0),
            PathPoint(200.0, LatLng(48.02, 9.0), 350.0)
        )

        assertEquals(0.0, ElevationAwareEtaCalculator.calculateClimbAlongPath(path, -1, 0.0), 0.01)
        assertEquals(0.0, ElevationAwareEtaCalculator.calculateClimbAlongPath(path, path.size, 0.0), 0.01)
        assertEquals(0.0, ElevationAwareEtaCalculator.calculateReverseClimbAlongPath(path, -1, 0.0), 0.01)
        assertEquals(0.0, ElevationAwareEtaCalculator.calculateReverseClimbAlongPath(path, path.size, 0.0), 0.01)

        // Terminal vertex endIndex == path.size - 1 remains valid and climbs 350 -> 400 (+50 m)
        assertEquals(50.0, ElevationAwareEtaCalculator.calculateReverseClimbAlongPath(path, path.size - 1, 0.0), 0.01)
        // NaN tFraction degrades safely to 0.0
        assertEquals(100.0, ElevationAwareEtaCalculator.calculateClimbAlongPath(path, 0, Double.NaN), 0.01)
    }

    @Test
    @Tst("TST-MAP-086.4")
    fun calculateClimb_hysteresisSuppressesSubTwoMeterGpsJitter() {
        val jitteryPath = (0..10).map { i ->
            val alt = if (i % 2 == 0) 300.0 else 301.2
            PathPoint(i * 50.0, LatLng(48.0 + i * 0.0005, 9.0), alt)
        }

        assertEquals(0.0, ElevationAwareEtaCalculator.calculateClimbAlongPath(jitteryPath, 0, 0.0), 0.01)
        assertEquals(0.0, ElevationAwareEtaCalculator.calculateReverseClimbAlongPath(jitteryPath, jitteryPath.lastIndex, 0.0), 0.01)
    }

    @Test
    @Tst("TST-MAP-086.4")
    fun calculateEtaAndFormatDuration_nonFiniteAndOverflowInputs_neverThrow() {
        val nanEta = ElevationAwareEtaCalculator.calculateEta(
            remainingDistanceMeters = Double.NaN,
            remainingClimbMeters = Double.POSITIVE_INFINITY,
            currentSpeedMps = Double.NaN,
            currentTimeMillis = 1_700_000_000_000L,
            zoneId = ZoneId.of("UTC")
        )
        assertEquals(0.0, nanEta.remainingDistanceMeters, 0.01)
        assertEquals(0.0, nanEta.remainingElevationGainMeters, 0.01)
        assertEquals(0.0, nanEta.durationSeconds, 0.01)
        assertEquals("< 1 min", nanEta.formattedDuration)

        val infEta = ElevationAwareEtaCalculator.calculateEta(
            remainingDistanceMeters = Double.POSITIVE_INFINITY,
            remainingClimbMeters = Double.NEGATIVE_INFINITY,
            currentSpeedMps = Double.POSITIVE_INFINITY,
            currentTimeMillis = Long.MAX_VALUE - 500L,
            zoneId = ZoneId.of("UTC")
        )
        assertTrue(infEta.durationSeconds.isFinite())
        assertTrue(infEta.formattedClockTime.isNotBlank())

        assertEquals("< 1 min", ElevationAwareEtaCalculator.formatDuration(Double.NaN))
        assertEquals("< 1 min", ElevationAwareEtaCalculator.formatDuration(Double.NEGATIVE_INFINITY))
        assertEquals("< 1 min", ElevationAwareEtaCalculator.formatDuration(Double.POSITIVE_INFINITY))
    }

    @Test
    @Tst("TST-MAP-086.4")
    fun calculateEta_honors12hAnd24hClockPreferenceAndLocalizedDuration() {
        // 2026-06-15T14:00:00Z + 30 min = 14:30 UTC (2:30 PM in 12h US)
        val baseMillis = 1_781_532_000_000L
        val utc = ZoneId.of("UTC")

        val eta24 = ElevationAwareEtaCalculator.calculateEta(
            remainingDistanceMeters = 10_000.0,
            remainingClimbMeters = 0.0,
            sportType = BSportType.BIKE,
            currentTimeMillis = baseMillis,
            is24HourFormat = true,
            zoneId = utc,
            locale = Locale.US
        )
        assertEquals("14:30", eta24.formattedClockTime)

        val eta12 = ElevationAwareEtaCalculator.calculateEta(
            remainingDistanceMeters = 10_000.0,
            remainingClimbMeters = 0.0,
            sportType = BSportType.BIKE,
            currentTimeMillis = baseMillis,
            is24HourFormat = false,
            zoneId = utc,
            locale = Locale.US
        )
        assertTrue("12h clock must format 2:30 PM, got '${eta12.formattedClockTime}'", eta12.formattedClockTime.startsWith("2:30"))
        assertTrue("12h clock must include PM marker, got '${eta12.formattedClockTime}'", eta12.formattedClockTime.contains("PM"))

        val germanContext = mockk<Context>()
        every { germanContext.getString(R.string.nav_eta_less_than_min) } returns "< 1 Min."
        every { germanContext.getString(R.string.nav_eta_minutes, 30L) } returns "~30 Min."
        every { germanContext.getString(R.string.nav_eta_hours, 1L) } returns "~1 Std."
        every { germanContext.getString(R.string.nav_eta_hours_minutes, 1L, 15L) } returns "~1 Std. 15 Min."

        assertEquals("< 1 Min.", ElevationAwareEtaCalculator.formatDuration(10.0, germanContext))
        assertEquals("~30 Min.", ElevationAwareEtaCalculator.formatDuration(1800.0, germanContext))
        assertEquals("~1 Std.", ElevationAwareEtaCalculator.formatDuration(3600.0, germanContext))
        assertEquals("~1 Std. 15 Min.", ElevationAwareEtaCalculator.formatDuration(4500.0, germanContext))
    }
}
