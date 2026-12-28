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

import android.app.Application
import android.content.ContentValues
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper
import com.atrainingtracker.trainingtracker.repositories.SportingJourneyRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * SQLite aggregation verification suite for `ATT-9839` custom Canvas chart queries
 * (`REQ-SPT-008`, `TST-SPT-010`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SportingJourneyChartsRepositoryTest {

    private lateinit var context: Context
    private lateinit var dbManager: WorkoutSummariesDatabaseManager
    private lateinit var repository: SportingJourneyRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        resetDatabase()
        dbManager = WorkoutSummariesDatabaseManager.getInstance(context)
        repository = SportingJourneyRepository(
            context = context,
            dbManager = dbManager,
            isImperialProvider = { false },
            localeProvider = { Locale.US },
            todayProvider = { LocalDate.of(2026, 12, 2) }
        )
    }

    @After
    fun tearDown() {
        resetDatabase()
    }

    private fun localTimeToUtcSql(year: Int, month: Int, day: Int, hour: Int, minute: Int): String {
        val instant: Instant = LocalDateTime.of(year, month, day, hour, minute)
            .atZone(ZoneId.systemDefault())
            .toInstant()
        return DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
            .withZone(ZoneOffset.UTC)
            .format(instant)
    }

    private fun resetDatabase() {
        runCatching { WorkoutSummariesDatabaseManager.getInstance(context).database.close() }
        context.deleteDatabase(WorkoutSummariesDbHelper.DB_NAME)
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        SportingJourneyRepository.resetForTesting(null)
    }

    private fun insertWorkout(
        name: String,
        sport: String,
        timeStartUtc: String,
        distanceM: Double,
        activeSec: Long,
        ascendingM: Int,
        finished: Int = 1
    ): Long {
        val db = dbManager.database
        val cv = ContentValues().apply {
            put(WorkoutSummaries.WORKOUT_NAME, name)
            put(WorkoutSummaries.B_SPORT, sport)
            put(WorkoutSummaries.TIME_START, timeStartUtc)
            put(WorkoutSummaries.DISTANCE_TOTAL_m, distanceM)
            put(WorkoutSummaries.TIME_ACTIVE_s, activeSec)
            put(WorkoutSummaries.ASCENDING, ascendingM)
            put(WorkoutSummaries.FINISHED, finished)
        }
        return db.insertOrThrow(WorkoutSummaries.TABLE, null, cv)
    }

    private fun insertAltitudeMax(workoutId: Long, altitudeMeters: Double) {
        val cv = ContentValues().apply {
            put(WorkoutSummaries.WORKOUT_ID, workoutId)
            put(WorkoutSummaries.SENSOR_TYPE, SensorType.ALTITUDE.name)
            put(WorkoutSummaries.EXTREMA_TYPE, ExtremaType.MAX.name)
            put(WorkoutSummaries.VALUE, altitudeMeters)
        }
        dbManager.database.insertOrThrow(WorkoutSummaries.TABLE_EXTREMA_VALUES, null, cv)
    }

    @Tst("TST-SPT-010")
    @Test
    fun testCircadianHourlyAndWeekdayDistribution_respectsHorizonAndSportFilter() = runTest {
        // 2026 BIKE at local 06:15 (Sat), 06:45 (Sun), 18:10 (Mon)
        insertWorkout("Dawn Ride 1", "BIKE", localTimeToUtcSql(2026, 6, 6, 6, 15), 50_000.0, 5_400L, 650)
        insertWorkout("Dawn Ride 2", "BIKE", localTimeToUtcSql(2026, 6, 7, 6, 45), 40_000.0, 3_600L, 450)
        insertWorkout("Evening Spin", "BIKE", localTimeToUtcSql(2026, 6, 8, 18, 10), 30_000.0, 3_600L, 200)
        // 2026 RUN at local 12:00 (Tue)
        insertWorkout("Lunch Run", "RUN", localTimeToUtcSql(2026, 6, 9, 12, 0), 10_000.0, 2_700L, 80)
        // 2025 BIKE at local 22:00 (should be excluded in Year(2026))
        insertWorkout("Night Ride 2025", "BIKE", localTimeToUtcSql(2025, 7, 1, 22, 0), 25_000.0, 3_600L, 150)

        val yearBike = repository.loadJourneyData(
            horizon = SportingHorizon.Year(2026),
            sportFilter = SportingSportFilter.CYCLING
        )
        val circadian = yearBike.visualCharts.circadian
        assertTrue(circadian.hasContent)
        assertEquals(24, circadian.hourlyBuckets.size)
        assertEquals(7, circadian.weekdayBuckets.size)
        assertEquals(6, circadian.peakHour)
        assertEquals(2, circadian.peakHourCount)
        assertEquals(2, circadian.hourlyBuckets[6].workoutCount)
        assertEquals(2.5, circadian.hourlyBuckets[6].activeHours, 0.01)
        assertEquals(1, circadian.hourlyBuckets[18].workoutCount)
        assertEquals(0, circadian.hourlyBuckets[12].workoutCount)
        assertEquals(0, circadian.hourlyBuckets[22].workoutCount)
        assertEquals(2, circadian.dayPeriodSplit.dawnCount)
        assertEquals(1, circadian.dayPeriodSplit.duskCount)
        assertEquals(0, circadian.dayPeriodSplit.nightCount)
    }

    @Tst("TST-SPT-010")
    @Test
    fun testRhythmSeries_switchesBetween12MonthsInYearModeAndChronologicalYearsInAllTime() = runTest {
        insertWorkout("2024 Ride", "BIKE", "2024-05-10 08:00:00", 80_000.0, 10_800L, 900)
        insertWorkout("2025 Ride", "BIKE", "2025-08-12 09:00:00", 120_000.0, 14_400L, 1_400)
        insertWorkout("2026 Jan", "BIKE", "2026-01-15 07:30:00", 45_000.0, 5_400L, 300)
        insertWorkout("2026 Jul 1", "BIKE", "2026-07-04 06:00:00", 110_000.0, 14_400L, 1_800)
        insertWorkout("2026 Jul 2", "BIKE", "2026-07-18 07:00:00", 90_000.0, 10_800L, 1_200)

        // Year(2026) -> 12 monthly buckets (1..12)
        val yearData = repository.loadJourneyData(SportingHorizon.Year(2026), SportingSportFilter.ALL)
        val monthly = yearData.visualCharts.rhythm
        assertTrue(monthly.isMonthly)
        assertEquals(12, monthly.buckets.size)
        assertEquals(45.0, monthly.buckets[0].distanceKm, 0.01) // Jan
        assertEquals(1, monthly.buckets[0].workoutCount)
        assertEquals(200.0, monthly.buckets[6].distanceKm, 0.01) // Jul
        assertEquals(7.0, monthly.buckets[6].activeHours, 0.01)
        assertEquals(2, monthly.buckets[6].workoutCount)
        assertEquals(0, monthly.buckets[11].workoutCount) // Dec

        // AllTime -> chronological yearly buckets [2024, 2025, 2026]
        val allTimeData = repository.loadJourneyData(SportingHorizon.AllTime, SportingSportFilter.ALL)
        val yearly = allTimeData.visualCharts.rhythm
        assertFalse(yearly.isMonthly)
        assertEquals(listOf(2024, 2025, 2026), yearly.buckets.map { it.key })
        assertEquals(80.0, yearly.buckets[0].distanceKm, 0.01)
        assertEquals(120.0, yearly.buckets[1].distanceKm, 0.01)
        assertEquals(245.0, yearly.buckets[2].distanceKm, 0.01)
        assertEquals(3, yearly.buckets[2].workoutCount)
    }

    @Tst("TST-SPT-010")
    @Test
    fun testElevationProfile_queriesPlausibleMaxAltitudeAndOmitsZeroAscent() = runTest {
        // Case 1: Zero elevation gain -> elevation profile MUST be null (AC3)
        val flatId = insertWorkout("Indoor Track", "RUN", "2026-03-01 10:00:00", 10_000.0, 3_000L, 0)
        insertAltitudeMax(flatId, 520.0)
        val flatData = repository.loadJourneyData(SportingHorizon.Year(2026), SportingSportFilter.RUNNING)
        assertNull(flatData.visualCharts.elevation)

        // Case 2: Non-zero elevation + plausible & corrupted MAX(ALTITUDE) rows
        val passId = insertWorkout("Stelvio Pass", "BIKE", "2026-07-19 08:00:00", 112_000.0, 18_000L, 4_950)
        val glitchId = insertWorkout("Glitch Baro", "BIKE", "2026-07-20 08:00:00", 20_000.0, 3_600L, 200)
        insertAltitudeMax(passId, 2_758.4)
        insertAltitudeMax(glitchId, 45_000.0) // implausible outlier > 9,000 m must be ignored!

        val bikeData = repository.loadJourneyData(SportingHorizon.Year(2026), SportingSportFilter.CYCLING)
        val elevation = requireNotNull(bikeData.visualCharts.elevation)
        assertTrue(elevation.hasContent)
        assertEquals(5_150, elevation.totalElevationM)
        assertNotNull(elevation.highestAltitudePoint)
        val summit = requireNotNull(elevation.highestAltitudePoint)
        assertEquals(2_758, summit.altitudeMeters)
        assertEquals(passId, summit.workoutId)
        assertEquals("Stelvio Pass", summit.workoutName)
    }
}
