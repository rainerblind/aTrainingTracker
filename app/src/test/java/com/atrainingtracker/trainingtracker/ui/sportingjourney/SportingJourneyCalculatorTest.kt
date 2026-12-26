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

    @Tst("TST-SPT-010")
    @Test
    fun testComputeDayPeriodSplit_partitions24HoursDeterministically() {
        val buckets = listOf(
            SportingHourlyBucket(hour = 4, workoutCount = 2),  // Night
            SportingHourlyBucket(hour = 5, workoutCount = 3),  // Dawn
            SportingHourlyBucket(hour = 8, workoutCount = 4),  // Dawn
            SportingHourlyBucket(hour = 9, workoutCount = 5),  // Day
            SportingHourlyBucket(hour = 16, workoutCount = 6), // Day
            SportingHourlyBucket(hour = 17, workoutCount = 7), // Dusk
            SportingHourlyBucket(hour = 20, workoutCount = 1), // Dusk
            SportingHourlyBucket(hour = 21, workoutCount = 2), // Night
            SportingHourlyBucket(hour = 23, workoutCount = 1)  // Night
        )
        val split = SportingJourneyCalculator.computeDayPeriodSplit(buckets)
        assertEquals(7, split.dawnCount)
        assertEquals(11, split.dayCount)
        assertEquals(8, split.duskCount)
        assertEquals(5, split.nightCount)
        assertEquals(31, split.totalCount)
    }

    @Tst("TST-SPT-010")
    @Test
    fun testBuildElevationProfileData_scalesAcrossAllFiveTiersAndOmitsZero() {
        assertNull(SportingJourneyCalculator.buildElevationProfileData(0))
        assertNull(SportingJourneyCalculator.buildElevationProfileData(-250))

        // Tier 1 (< 6,000 m): Mont Blanc ahead
        val t1 = requireNotNull(SportingJourneyCalculator.buildElevationProfileData(2_400))
        assertTrue(t1.hasContent)
        assertEquals(listOf(ElevationLandmarkKind.MONT_BLANC), t1.landmarks.map { it.kind })
        assertFalse(t1.landmarks.first().reached)

        // Tier 2 (6,000..12,999 m): Mont Blanc + Mt. Everest reached, Commercial Cruise ahead
        val t2 = requireNotNull(SportingJourneyCalculator.buildElevationProfileData(9_640))
        assertEquals(
            listOf(
                ElevationLandmarkKind.MONT_BLANC,
                ElevationLandmarkKind.MT_EVEREST,
                ElevationLandmarkKind.COMMERCIAL_CRUISE
            ),
            t2.landmarks.map { it.kind }
        )
        assertTrue(t2.landmarks[0].reached)
        assertTrue(t2.landmarks[1].reached)
        assertFalse(t2.landmarks[2].reached)

        // Tier 3 (13,000..24,999 m): Everest reached, Stratosphere ahead
        val t3 = requireNotNull(SportingJourneyCalculator.buildElevationProfileData(18_000))
        assertEquals(
            listOf(ElevationLandmarkKind.MT_EVEREST, ElevationLandmarkKind.STRATOSPHERE),
            t3.landmarks.map { it.kind }
        )
        assertTrue(t3.landmarks[0].reached)
        assertFalse(t3.landmarks[1].reached)

        // Tier 4 (25,000..114,999 m): Stratosphere + 5x Everest reached, Karman Line ahead
        val t4 = requireNotNull(SportingJourneyCalculator.buildElevationProfileData(55_000))
        assertTrue(t4.landmarks.any { it.kind == ElevationLandmarkKind.KARMAN_LINE && !it.reached })
        assertTrue(t4.landmarks.any { it.kind == ElevationLandmarkKind.EVEREST_MULTIPLE && it.everestMultiple == 5 && it.reached })

        // Tier 5 (>= 115,000 m): Karman Line + multi-Everest auto-scaled with >= 15% vertical separation
        val t5 = requireNotNull(SportingJourneyCalculator.buildElevationProfileData(285_450))
        assertTrue(t5.everestMultiplier > 32.0)
        assertTrue(t5.landmarks.any { it.kind == ElevationLandmarkKind.KARMAN_LINE && it.reached })
        assertTrue(t5.landmarks.any { it.kind == ElevationLandmarkKind.EVEREST_MULTIPLE })
        for (i in 1 until t5.landmarks.size) {
            val prevFrac = t5.landmarks[i - 1].altitudeMeters / t5.scaleMaxMeters
            val curFrac = t5.landmarks[i].altitudeMeters / t5.scaleMaxMeters
            assertTrue("Expected >= 0.15 spacing between landmarks, got ${curFrac - prevFrac}", (curFrac - prevFrac) >= 0.149)
        }
    }

    @Tst("TST-SPT-010")
    @Test
    fun testComputeNiceAxisMax_andGeometryHelpers() {
        assertEquals(1.0, SportingJourneyCalculator.computeNiceAxisMax(0.0), 0.001)
        assertEquals(1.0, SportingJourneyCalculator.computeNiceAxisMax(Double.NaN), 0.001)
        assertEquals(20.0, SportingJourneyCalculator.computeNiceAxisMax(14.5), 0.001)
        assertEquals(500.0, SportingJourneyCalculator.computeNiceAxisMax(412.0), 0.001)
        assertEquals(5000.0, SportingJourneyCalculator.computeNiceAxisMax(4210.0), 0.001)

        // Dial tap geometry: top = 00, right = 06, bottom = 12, left = 18, center = null
        val c = androidx.compose.ui.geometry.Offset(100f, 100f)
        assertNull(resolveTappedClockHour(androidx.compose.ui.geometry.Offset(105f, 105f), c, innerRadius = 30f))
        assertEquals(0, resolveTappedClockHour(androidx.compose.ui.geometry.Offset(100f, 20f), c, innerRadius = 30f))
        assertEquals(6, resolveTappedClockHour(androidx.compose.ui.geometry.Offset(180f, 100f), c, innerRadius = 30f))
        assertEquals(12, resolveTappedClockHour(androidx.compose.ui.geometry.Offset(100f, 180f), c, innerRadius = 30f))
        assertEquals(18, resolveTappedClockHour(androidx.compose.ui.geometry.Offset(20f, 100f), c, innerRadius = 30f))

        // Rhythm X-axis label thinning for 13 years keeps first & last without crowding
        val years = (2014..2026).map { SportingRhythmBucket(key = it, isMonthly = false, distanceKm = 1000.0) }
        val visible = resolveVisibleXLabelIndices(years)
        assertTrue(0 in visible)
        assertTrue(years.lastIndex in visible)
        assertTrue("Expected <= 5 visible year labels for 13 years, got ${visible.size}", visible.size <= 5)
    }

    @Tst("TST-SPT-010")
    @Test
    fun testComputeDayPeriodPercentages_hamiltonLargestRemainderInvariants() {
        // (1, 1, 1, 0): zero night bucket stays 0%, total sums to 100%
        val threeWay = SportingJourneyCalculator.computeDayPeriodPercentages(
            SportingDayPeriodSplit(dawnCount = 1, dayCount = 1, duskCount = 1, nightCount = 0)
        )
        assertEquals(SportingDayPeriodPercentages(dawnPct = 34, dayPct = 33, duskPct = 33, nightPct = 0), threeWay)
        assertEquals(100, threeWay.totalPct)

        // (1, 1, 4, 0): never sums to 101% and never bleeds into zero night bucket
        val oneOneFour = SportingJourneyCalculator.computeDayPeriodPercentages(
            SportingDayPeriodSplit(dawnCount = 1, dayCount = 1, duskCount = 4, nightCount = 0)
        )
        assertEquals(SportingDayPeriodPercentages(dawnPct = 17, dayPct = 17, duskPct = 66, nightPct = 0), oneOneFour)
        assertEquals(100, oneOneFour.totalPct)

        // (1, 1, 5, 0): largest fractional part (5/7 -> 71.43%) gets the +1, night stays 0%
        val oneOneFive = SportingJourneyCalculator.computeDayPeriodPercentages(
            SportingDayPeriodSplit(dawnCount = 1, dayCount = 1, duskCount = 5, nightCount = 0)
        )
        assertEquals(SportingDayPeriodPercentages(dawnPct = 14, dayPct = 14, duskPct = 72, nightPct = 0), oneOneFive)
        assertEquals(100, oneOneFive.totalPct)

        // (2, 2, 3, 7): exact 7/14 = 50% stays 50% (never 51%), remainder goes to Dusk (3/14 = 21.43%)
        val twoTwoThreeSeven = SportingJourneyCalculator.computeDayPeriodPercentages(
            SportingDayPeriodSplit(dawnCount = 2, dayCount = 2, duskCount = 3, nightCount = 7)
        )
        assertEquals(
            SportingDayPeriodPercentages(dawnPct = 14, dayPct = 14, duskPct = 22, nightPct = 50),
            twoTwoThreeSeven
        )
        assertEquals(100, twoTwoThreeSeven.totalPct)

        // (3, 2, 2, 7): exact 7/14 = 50% stays 50%, remainder goes to Dawn (3/14 = 21.43%)
        val threeTwoTwoSeven = SportingJourneyCalculator.computeDayPeriodPercentages(
            SportingDayPeriodSplit(dawnCount = 3, dayCount = 2, duskCount = 2, nightCount = 7)
        )
        assertEquals(
            SportingDayPeriodPercentages(dawnPct = 22, dayPct = 14, duskPct = 14, nightPct = 50),
            threeTwoTwoSeven
        )
        assertEquals(100, threeTwoTwoSeven.totalPct)

        // (7, 0, 0, 7): exact 50/50 split with zero intermediate buckets
        val halfAndHalf = SportingJourneyCalculator.computeDayPeriodPercentages(
            SportingDayPeriodSplit(dawnCount = 7, dayCount = 0, duskCount = 0, nightCount = 7)
        )
        assertEquals(SportingDayPeriodPercentages(dawnPct = 50, dayPct = 0, duskPct = 0, nightPct = 50), halfAndHalf)

        // All-zero split returns all zeros
        val empty = SportingJourneyCalculator.computeDayPeriodPercentages(SportingDayPeriodSplit())
        assertEquals(SportingDayPeriodPercentages(0, 0, 0, 0), empty)
        assertEquals(0, empty.totalPct)
    }

    @Tst("TST-SPT-010")
    @Test
    fun testComputeRhythmAxisMaxAndTicks_workoutsEvenAndExactMidpoints() {
        // WORKOUTS mode: always even integer >= 2 so [0, max/2, max] ticks are distinct exact integers
        assertEquals(2.0, computeRhythmAxisMax(0.0, SportingRhythmMetric.WORKOUTS), 0.001)
        assertEquals(2.0, computeRhythmAxisMax(1.0, SportingRhythmMetric.WORKOUTS), 0.001)
        assertEquals(6.0, computeRhythmAxisMax(5.0, SportingRhythmMetric.WORKOUTS), 0.001)
        assertEquals(30.0, computeRhythmAxisMax(25.0, SportingRhythmMetric.WORKOUTS), 0.001)

        for (raw in listOf(1, 2, 3, 5, 9, 10, 14, 21, 25, 30, 50, 125)) {
            val axisMax = computeRhythmAxisMax(raw.toDouble(), SportingRhythmMetric.WORKOUTS)
            val intMax = axisMax.toInt()
            assertTrue("Expected even ceiling >= 2 for raw=$raw, got $axisMax", intMax >= 2 && intMax % 2 == 0)
            assertTrue("Expected ceiling >= raw ($raw), got $axisMax", axisMax >= raw.toDouble())
            val t0 = formatYAxisTick(0.0, false, SportingRhythmMetric.WORKOUTS, false, java.util.Locale.US)
            val tMid = formatYAxisTick(axisMax / 2.0, false, SportingRhythmMetric.WORKOUTS, false, java.util.Locale.US)
            val tTop = formatYAxisTick(axisMax, true, SportingRhythmMetric.WORKOUTS, false, java.util.Locale.US)
            assertEquals("0", t0)
            assertEquals((intMax / 2).toString(), tMid)
            assertEquals(intMax.toString(), tTop)
        }

        // DISTANCE / HOURS fractional midpoints (e.g. 2.5 for axisMax=5, 12.5 for axisMax=25) stay exact
        assertEquals("2.5", formatYAxisTick(2.5, false, SportingRhythmMetric.DISTANCE, false, java.util.Locale.US))
        assertEquals("12.5", formatYAxisTick(12.5, false, SportingRhythmMetric.DISTANCE, false, java.util.Locale.US))
        assertEquals("25km", formatYAxisTick(25.0, true, SportingRhythmMetric.DISTANCE, false, java.util.Locale.US))
        assertEquals("12.5", formatYAxisTick(12.5, false, SportingRhythmMetric.HOURS, false, java.util.Locale.US))
        assertEquals("25h", formatYAxisTick(25.0, true, SportingRhythmMetric.HOURS, false, java.util.Locale.US))
    }

    @Tst("TST-SPT-010")
    @Test
    fun testFindRhythmPeakIndex_omitsAllZeroMetricAndPicksPositivePeak() {
        val indoorZeroDistance = (1..12).map { month ->
            SportingRhythmBucket(
                key = month,
                isMonthly = true,
                distanceKm = 0.0,
                activeHours = if (month == 4) 6.5 else 0.0,
                workoutCount = if (month == 4) 5 else if (month == 1) 2 else 0
            )
        }
        assertNull(findRhythmPeakIndex(indoorZeroDistance, SportingRhythmMetric.DISTANCE))
        assertEquals(3, findRhythmPeakIndex(indoorZeroDistance, SportingRhythmMetric.HOURS))
        assertEquals(3, findRhythmPeakIndex(indoorZeroDistance, SportingRhythmMetric.WORKOUTS))
        assertNull(findRhythmPeakIndex(emptyList(), SportingRhythmMetric.DISTANCE))
    }

    @Tst("TST-SPT-015.1")
    @Test
    fun testEvaluateRacePlacement_sharedRankingPriorityAndTieBreaking_tstSpt015_1() {
        val ovr1 = evaluateRacePlacement(null, "City Marathon", 1, 500, 1, 50)
        val ovr2 = evaluateRacePlacement(10L, "River Half", 2, 300, 1, 40)
        val ag1 = evaluateRacePlacement(null, "Alpine Fondo", 8, 500, 1, 80)
        val top4 = evaluateRacePlacement(11L, "Fast 10K", 4, 100, 4, 40)
        val top9 = evaluateRacePlacement(12L, "Local 10K", 9, 100, 9, 40)
        val agTop = evaluateRacePlacement(null, "Trail Race", 30, 200, 5, 60)
        val none = evaluateRacePlacement(13L, "Fun Run", 50, 100, 20, 40)

        assertEquals(PodiumPlacement(PodiumPlacementKind.OVERALL_PODIUM, 1), ovr1!!.placement)
        assertNull(ovr1.workoutId)
        assertEquals(PodiumPlacement(PodiumPlacementKind.AGE_GROUP_PODIUM, 1), ag1!!.placement)
        assertEquals(PodiumPlacement(PodiumPlacementKind.OVERALL_TOP_TEN_PERCENT, 4), top4!!.placement)
        assertEquals(PodiumPlacement(PodiumPlacementKind.AGE_GROUP_TOP_TEN_PERCENT, 9), agTop!!.placement)
        assertNull(none)

        assertTrue(isBetterRacePlacement(ovr1, ovr2!!))
        assertTrue(isBetterRacePlacement(ovr2, ag1))
        assertTrue(isBetterRacePlacement(ag1, top4))
        assertTrue(isBetterRacePlacement(top4, top9!!))
        assertFalse(isBetterRacePlacement(top9, top4))
    }

    @Tst("TST-SPT-015.2")
    @Test
    fun testCalculatorFunctions_nonFiniteInputsReturnSafeFallbacksWithoutCrash_tstSpt015_2() {
        val badDoubles = listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)
        for (bad in badDoubles) {
            assertEquals(0.0, SportingJourneyCalculator.calculateEquatorPercentage(bad), 0.0)
            assertEquals(0.0, SportingJourneyCalculator.calculateEverestMultiplier(bad), 0.0)
            assertEquals(0.0, SportingJourneyCalculator.calculateNonstopDays(bad), 0.0)
            assertEquals(0L, SportingJourneyCalculator.calculateRevolutions(bad, 3600L))
            assertEquals(0L, SportingJourneyCalculator.calculateHeartbeats(bad, 3600L))
            assertEquals(0.0, SportingJourneyCalculator.calculateKwhFromKj(bad), 0.0)
            assertEquals(0.0, SportingJourneyCalculator.calculateKwhFromPower(bad, 3600L), 0.0)
            assertEquals(0.0, SportingJourneyCalculator.calculateEbikeKm(bad), 0.0)
            assertEquals(0, SportingJourneyCalculator.calculateEspressoCount(bad))
            assertEquals(0, SportingJourneyCalculator.calculateSmartphoneCharges(bad))
            assertEquals(0f, SportingJourneyCalculator.calculateProgressFraction(bad, 100.0), 0f)
            assertEquals(0f, SportingJourneyCalculator.calculateProgressFraction(50.0, bad), 0f)
            assertEquals(0.0, SportingJourneyCalculator.calculateHaversineKm(bad, 11.0, 48.0, 11.5), 0.0)
            assertEquals("0", formatYAxisTick(bad, false, SportingRhythmMetric.DISTANCE, false, java.util.Locale.US))
            assertEquals("0km", formatYAxisTick(bad, true, SportingRhythmMetric.DISTANCE, false, java.util.Locale.US))
            assertEquals("0mi", formatYAxisTick(bad, true, SportingRhythmMetric.DISTANCE, true, java.util.Locale.US))
        }
        // Overflow product guard before roundToLong / roundToInt
        assertEquals(0L, SportingJourneyCalculator.calculateRevolutions(Double.MAX_VALUE, Long.MAX_VALUE))
        assertEquals(0L, SportingJourneyCalculator.calculateHeartbeats(Double.MAX_VALUE, Long.MAX_VALUE))
        assertEquals(0, SportingJourneyCalculator.calculateEspressoCount(Double.MAX_VALUE))
        assertEquals(0, SportingJourneyCalculator.calculateSmartphoneCharges(Double.MAX_VALUE))

        for (badF in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) {
            assertEquals(0, SportingJourneyCalculator.calculateProgressPercent(badF))
        }

        val badSpanPoints = listOf(
            SportingFootprintPoint(Double.NaN, 11.5),
            SportingFootprintPoint(48.1, Double.POSITIVE_INFINITY),
            SportingFootprintPoint(48.2, 11.6)
        )
        assertEquals(0.0, SportingJourneyCalculator.calculateGeographicSpanKm(badSpanPoints), 0.0)

        val archetype = SportingJourneyCalculator.deriveAthleteArchetype(
            AthleteArchetypeInput(
                totalWorkouts = 10,
                totalDistanceKm = Double.NaN,
                totalElevationM = 1000,
                earlyMorningWorkoutsCount = 5,
                winterWorkoutsCount = 2,
                ritualPercentage = 40,
                longestWorkoutKm = Double.POSITIVE_INFINITY,
                mechanicalKwh = Double.NaN,
                powerTrackedWorkoutsCount = 10
            )
        )
        assertEquals(AthleteArchetypeId.ENDURANCE_VOYAGER, archetype?.id)
        assertEquals(0.0, archetype!!.evidence.elevationMetersPerKm, 0.0)
    }
}
