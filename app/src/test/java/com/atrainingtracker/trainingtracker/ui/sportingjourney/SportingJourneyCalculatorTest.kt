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

package com.atrainingtracker.trainingtracker.ui.sportingjourney

import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * Unit verification suite for [SportingJourneyCalculator] (REQ-SPT-002, TST-SPT-005).
 */
class SportingJourneyCalculatorTest {

    @Test
    fun testEquatorPercentage() {
        assertEquals(0.0, SportingJourneyCalculator.calculateEquatorPercentage(0.0), 0.001)
        assertEquals(0.0, SportingJourneyCalculator.calculateEquatorPercentage(-100.0), 0.001)
        assertEquals(100.0, SportingJourneyCalculator.calculateEquatorPercentage(40_075.0), 0.001)
        assertEquals(50.0, SportingJourneyCalculator.calculateEquatorPercentage(20_037.5), 0.001)
        // 20,529 km from prototype: 51.2%
        assertEquals(51.226, SportingJourneyCalculator.calculateEquatorPercentage(20_529.0), 0.01)
    }

    @Test
    fun testEverestMultiplier() {
        assertEquals(0.0, SportingJourneyCalculator.calculateEverestMultiplier(0.0), 0.001)
        assertEquals(1.0, SportingJourneyCalculator.calculateEverestMultiplier(8_848.0), 0.001)
        // 88,450 m climb -> ~10.0x Mt. Everest
        assertEquals(9.996, SportingJourneyCalculator.calculateEverestMultiplier(88_450.0), 0.01)
        // 15,207 m climb -> ~1.72x Mt. Everest
        assertEquals(1.719, SportingJourneyCalculator.calculateEverestMultiplier(15_207.0), 0.01)
    }

    @Test
    fun testNonstopDays() {
        assertEquals(0.0, SportingJourneyCalculator.calculateNonstopDays(0.0), 0.001)
        assertEquals(1.0, SportingJourneyCalculator.calculateNonstopDays(24.0), 0.001)
        // 1,322 hours -> ~55.08 days
        assertEquals(55.08, SportingJourneyCalculator.calculateNonstopDays(1322.0), 0.01)
    }

    @Test
    fun testPedalRevolutions() {
        assertEquals(0L, SportingJourneyCalculator.calculateRevolutions(0.0, 3600L))
        assertEquals(0L, SportingJourneyCalculator.calculateRevolutions(80.0, 0L))
        // 85 RPM for 1 hour (3600s) = 5100 revs
        assertEquals(5100L, SportingJourneyCalculator.calculateRevolutions(85.0, 3600L))
        // 90 RPM for 30 minutes (1800s) = 2700 revs
        assertEquals(2700L, SportingJourneyCalculator.calculateRevolutions(90.0, 1800L))
    }

    @Test
    fun testHeartbeats() {
        assertEquals(0L, SportingJourneyCalculator.calculateHeartbeats(0.0, 3600L))
        assertEquals(0L, SportingJourneyCalculator.calculateHeartbeats(140.0, 0L))
        // 140 BPM for 1 hour (3600s) = 8400 beats
        assertEquals(8400L, SportingJourneyCalculator.calculateHeartbeats(140.0, 3600L))
    }

    @Test
    fun testKwhFromKjAndPower() {
        assertEquals(0.0, SportingJourneyCalculator.calculateKwhFromKj(0.0), 0.001)
        // 3600 kJ = 1.0 kWh
        assertEquals(1.0, SportingJourneyCalculator.calculateKwhFromKj(3600.0), 0.001)
        // 243,207 kJ = 67.5575 kWh
        assertEquals(67.56, SportingJourneyCalculator.calculateKwhFromKj(243_207.0), 0.01)

        // 200 W for 1 hour (3600s) = 0.2 kWh
        assertEquals(0.2, SportingJourneyCalculator.calculateKwhFromPower(200.0, 3600L), 0.001)
    }

    @Test
    fun testPhysicalEquivalents() {
        val kwh = 67.6
        // E-bike range at 10 Wh/km: 67.6 kWh * 100 = 6,760 km
        assertEquals(6760.0, SportingJourneyCalculator.calculateEbikeKm(kwh), 0.1)

        // Espressos at 25 Wh: 67.6 / 0.025 = 2704 espressos
        assertEquals(2704, SportingJourneyCalculator.calculateEspressoCount(kwh))

        // Smartphone charges at 15 Wh: 67.6 / 0.015 = 4506.67 -> 4507 charges
        assertEquals(4507, SportingJourneyCalculator.calculateSmartphoneCharges(kwh))
    }

    @Test
    fun testRitualPercentage() {
        assertEquals(0, SportingJourneyCalculator.calculateRitualPercentage(0, 100))
        assertEquals(0, SportingJourneyCalculator.calculateRitualPercentage(50, 0))
        assertEquals(100, SportingJourneyCalculator.calculateRitualPercentage(100, 100))
        // 1606 ritual out of 1777 total = ~90%
        assertEquals(90, SportingJourneyCalculator.calculateRitualPercentage(1606, 1777))
    }

    @Tst("TST-SPT-005")
    @Test
    fun testDeriveAthleteArchetype_zeroWorkoutsReturnsNull() {
        val result = SportingJourneyCalculator.deriveAthleteArchetype(
            AthleteArchetypeInput(
                totalWorkouts = 0,
                totalDistanceKm = 0.0,
                totalElevationM = 0,
                earlyMorningWorkoutsCount = 0,
                winterWorkoutsCount = 0,
                ritualPercentage = 0,
                longestWorkoutKm = 0.0,
                mechanicalKwh = 0.0,
                powerTrackedWorkoutsCount = 0
            )
        )
        assertNull(result)
    }

    @Tst("TST-SPT-005")
    @Test
    fun testDeriveAthleteArchetype_dawnClimber() {
        val result = SportingJourneyCalculator.deriveAthleteArchetype(
            AthleteArchetypeInput(
                totalWorkouts = 40,
                totalDistanceKm = 1_200.0,
                totalElevationM = 18_000, // 15.0 m/km
                earlyMorningWorkoutsCount = 14, // 35%
                winterWorkoutsCount = 4,
                ritualPercentage = 40,
                longestWorkoutKm = 90.0,
                mechanicalKwh = 20.0,
                powerTrackedWorkoutsCount = 12
            )
        )
        assertNotNull(result)
        assertEquals(AthleteArchetypeId.DAWN_CLIMBER, result!!.id)
        assertEquals(35, result.evidence.earlyMorningPct)
        assertEquals(15.0, result.evidence.elevationMetersPerKm, 0.01)
    }

    @Tst("TST-SPT-005")
    @Test
    fun testDeriveAthleteArchetype_wattEngine() {
        val result = SportingJourneyCalculator.deriveAthleteArchetype(
            AthleteArchetypeInput(
                totalWorkouts = 50,
                totalDistanceKm = 2_000.0,
                totalElevationM = 10_000, // 5.0 m/km
                earlyMorningWorkoutsCount = 2,
                winterWorkoutsCount = 5,
                ritualPercentage = 45,
                longestWorkoutKm = 70.0,
                mechanicalKwh = 24.5,
                powerTrackedWorkoutsCount = 22
            )
        )
        assertNotNull(result)
        assertEquals(AthleteArchetypeId.WATT_ENGINE, result!!.id)
        assertEquals(24.5, result.evidence.mechanicalKwh, 0.01)
        assertEquals(22, result.evidence.powerTrackedWorkoutsCount)
    }

    @Tst("TST-SPT-005")
    @Test
    fun testDeriveAthleteArchetype_allWeatherExplorer() {
        val result = SportingJourneyCalculator.deriveAthleteArchetype(
            AthleteArchetypeInput(
                totalWorkouts = 40,
                totalDistanceKm = 800.0,
                totalElevationM = 4_000,
                earlyMorningWorkoutsCount = 4,
                winterWorkoutsCount = 16, // 40%
                ritualPercentage = 30, // 70% explorer
                longestWorkoutKm = 45.0,
                mechanicalKwh = 0.0,
                powerTrackedWorkoutsCount = 0
            )
        )
        assertNotNull(result)
        assertEquals(AthleteArchetypeId.ALL_WEATHER_EXPLORER, result!!.id)
        assertEquals(70, result.evidence.explorerPct)
        assertEquals(40, result.evidence.winterPct)
    }

    @Tst("TST-SPT-005")
    @Test
    fun testDeriveAthleteArchetype_ritualCenturion() {
        val result = SportingJourneyCalculator.deriveAthleteArchetype(
            AthleteArchetypeInput(
                totalWorkouts = 30,
                totalDistanceKm = 1_500.0,
                totalElevationM = 8_000,
                earlyMorningWorkoutsCount = 3,
                winterWorkoutsCount = 2,
                ritualPercentage = 65,
                longestWorkoutKm = 128.4,
                mechanicalKwh = 0.0,
                powerTrackedWorkoutsCount = 0
            )
        )
        assertNotNull(result)
        assertEquals(AthleteArchetypeId.RITUAL_CENTURION, result!!.id)
        assertEquals(65, result.evidence.ritualPct)
        assertEquals(128.4, result.evidence.longestWorkoutKm, 0.01)
    }

    @Tst("TST-SPT-005")
    @Test
    fun testDeriveAthleteArchetype_enduranceVoyagerFallback() {
        val result = SportingJourneyCalculator.deriveAthleteArchetype(
            AthleteArchetypeInput(
                totalWorkouts = 15,
                totalDistanceKm = 320.0,
                totalElevationM = 2_400,
                earlyMorningWorkoutsCount = 1,
                winterWorkoutsCount = 1,
                ritualPercentage = 20,
                longestWorkoutKm = 35.0,
                mechanicalKwh = 0.0,
                powerTrackedWorkoutsCount = 0
            )
        )
        assertNotNull(result)
        assertEquals(AthleteArchetypeId.ENDURANCE_VOYAGER, result!!.id)
        assertEquals(15, result.evidence.totalWorkouts)
        assertEquals(320.0, result.evidence.totalDistanceKm, 0.01)
    }

    @Tst("TST-SPT-008")
    @Test
    fun testProgressFractionAndPercent_everest7000Of8848AndBoundaries() {
        val fraction = SportingJourneyCalculator.calculateProgressFraction(
            7_000.0,
            SportingJourneyCalculator.MOUNT_EVEREST_METERS
        )
        assertEquals(0.7911f, fraction, 0.001f)
        assertEquals(79, SportingJourneyCalculator.calculateProgressPercent(fraction))
        assertEquals(0f, SportingJourneyCalculator.calculateProgressFraction(-50.0, 100.0), 0.0001f)
        assertEquals(1f, SportingJourneyCalculator.calculateProgressFraction(15_000.0, 8_848.0), 0.0001f)
        assertEquals(0, SportingJourneyCalculator.calculateProgressPercent(0f))
        assertEquals(100, SportingJourneyCalculator.calculateProgressPercent(1.5f))
    }

    @Tst("TST-SPT-008")
    @Test
    fun testLongestConsecutiveWeeks_handlesYearBoundaryDuplicatesAndGaps() {
        val start = LocalDate.of(2025, 11, 3)
        // 12 consecutive weeks crossing 2025 -> 2026 + duplicate day in week 0 + gap + 3-week run
        val dates = (0 until 12).map { start.plusWeeks(it.toLong()) } +
            listOf(start.plusDays(2)) +
            (15 until 18).map { start.plusWeeks(it.toLong()) }
        val epochWeeks = dates.map { it.with(DayOfWeek.MONDAY).toEpochDay() / 7L }

        assertEquals(12, SportingJourneyCalculator.calculateLongestConsecutiveWeeks(epochWeeks))
        assertEquals(0, SportingJourneyCalculator.calculateLongestConsecutiveWeeks(emptyList()))
    }

    @Tst("TST-SPT-008")
    @Test
    fun testOfficialPodiumOrTopTen_evaluatesOverallAgeGroupAndBoundaries() {
        assertTrue(SportingJourneyCalculator.isOfficialPodiumOrTopTen(1, 500, null, null))
        assertTrue(SportingJourneyCalculator.isOfficialPodiumOrTopTen(3, 120, null, null))
        assertTrue(SportingJourneyCalculator.isOfficialPodiumOrTopTen(45, 500, 2, 40))
        assertTrue(SportingJourneyCalculator.isOfficialPodiumOrTopTen(10, 100, null, null))
        assertTrue(SportingJourneyCalculator.isOfficialPodiumOrTopTen(80, 500, 5, 50))
        assertFalse(SportingJourneyCalculator.isOfficialPodiumOrTopTen(11, 100, null, null))
        assertFalse(SportingJourneyCalculator.isOfficialPodiumOrTopTen(0, 100, 0, 50))
        assertFalse(SportingJourneyCalculator.isOfficialPodiumOrTopTen(null, 100, null, null))
    }

    @Tst("TST-SPT-009")
    @Test
    fun testConsistencyStreaks_leapYearMonthAndYearBoundariesAndActiveStatus() {
        val leapDaily = listOf(
            LocalDate.of(2024, 2, 27),
            LocalDate.of(2024, 2, 28),
            LocalDate.of(2024, 2, 29),
            LocalDate.of(2024, 2, 29), // duplicate same-day workout
            LocalDate.of(2024, 3, 1),
            LocalDate.of(2024, 3, 2)
        )
        val leapResult = SportingJourneyCalculator.calculateConsistencyStreaks(
            localDates = leapDaily,
            today = LocalDate.of(2024, 3, 3) // active yesterday
        )
        assertEquals(5, leapResult.longestDailyStreak)
        assertEquals(5, leapResult.currentDailyStreak)
        assertEquals(1, leapResult.longestWeekStreak)
        assertTrue(leapResult.hasActiveStreak)

        // Non-leap Feb 28 -> Mar 1 + Dec 31 -> Jan 1 year boundary
        val yearCrossing = listOf(
            LocalDate.of(2025, 2, 28),
            LocalDate.of(2025, 3, 1),
            LocalDate.of(2025, 12, 29),
            LocalDate.of(2025, 12, 30),
            LocalDate.of(2025, 12, 31),
            LocalDate.of(2026, 1, 1),
            LocalDate.of(2026, 1, 6), // next ISO week
            LocalDate.of(2026, 1, 13) // third consecutive ISO week
        )
        val yearResult = SportingJourneyCalculator.calculateConsistencyStreaks(
            localDates = yearCrossing,
            today = LocalDate.of(2026, 1, 18) // same ISO week as Jan 13, 5 days later -> daily broken, weekly active
        )
        assertEquals(4, yearResult.longestDailyStreak)
        assertEquals(0, yearResult.currentDailyStreak)
        assertEquals(3, yearResult.longestWeekStreak)
        assertEquals(3, yearResult.currentWeekStreak)
        assertTrue(yearResult.hasActiveStreak)

        // Empty history
        val empty = SportingJourneyCalculator.calculateConsistencyStreaks(emptyList())
        assertFalse(empty.hasContent)
        assertFalse(empty.hasActiveStreak)
    }

    @Tst("TST-SPT-009")
    @Test
    fun testConsistencyStreaks_futureDatedOutlierPreservesCurrentActiveStreak() {
        val today = LocalDate.of(2026, 2, 10)
        val datesWithFutureOutlier = listOf(
            LocalDate.of(2026, 1, 27), // week -2
            LocalDate.of(2026, 2, 3),  // week -1
            LocalDate.of(2026, 2, 8),
            LocalDate.of(2026, 2, 9),
            LocalDate.of(2026, 2, 10), // today (3-day daily streak, 3-week ISO streak)
            LocalDate.of(2026, 3, 15)  // future-dated outlier workout!
        )
        val result = SportingJourneyCalculator.calculateConsistencyStreaks(datesWithFutureOutlier, today)
        assertEquals(3, result.currentDailyStreak)
        assertEquals(3, result.currentWeekStreak)
        assertTrue(result.hasActiveStreak)
    }

    @Tst("TST-SPT-009")
    @Test
    fun testCommuteCo2TemperatureBoundsAndGeographicSpan() {
        assertEquals(16.0, SportingJourneyCalculator.calculateCommuteCo2AvoidedKg(100.0), 0.001)
        assertEquals(0.0, SportingJourneyCalculator.calculateCommuteCo2AvoidedKg(0.0), 0.001)
        assertEquals(0.0, SportingJourneyCalculator.calculateCommuteCo2AvoidedKg(-12.0), 0.001)
        assertEquals(0.0, SportingJourneyCalculator.calculateCommuteCo2AvoidedKg(Double.NaN), 0.001)

        assertEquals(32.0, SportingJourneyCalculator.celsiusToFahrenheit(0.0), 0.01)
        assertEquals(-22.0, SportingJourneyCalculator.celsiusToFahrenheit(-30.0), 0.01)
        assertEquals(95.0, SportingJourneyCalculator.celsiusToFahrenheit(35.0), 0.01)
        assertTrue(SportingJourneyCalculator.isPlausibleOutdoorTemperature(-30.0))
        assertTrue(SportingJourneyCalculator.isPlausibleOutdoorTemperature(55.0))
        assertFalse(SportingJourneyCalculator.isPlausibleOutdoorTemperature(-30.5))
        assertFalse(SportingJourneyCalculator.isPlausibleOutdoorTemperature(55.5))

        val spanKm = SportingJourneyCalculator.calculateGeographicSpanKm(
            listOf(
                SportingFootprintPoint(48.1351, 11.5820), // Munich
                SportingFootprintPoint(47.3769, 8.5417)   // Zurich
            )
        )
        assertTrue("Expected Munich–Zurich span ~240 km, got $spanKm", spanKm in 220.0..270.0)
        assertEquals(0.0, SportingJourneyCalculator.calculateGeographicSpanKm(listOf(SportingFootprintPoint(48.0, 11.0))), 0.001)
    }
}
