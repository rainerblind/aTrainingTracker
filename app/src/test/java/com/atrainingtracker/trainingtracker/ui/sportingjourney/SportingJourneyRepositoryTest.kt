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
import android.content.res.Configuration
import android.database.sqlite.SQLiteException
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.ActiveDevicesDbHelper
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.RaceResultsSchema
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper
import com.atrainingtracker.trainingtracker.repositories.SportingJourneyRepository
import com.atrainingtracker.trainingtracker.repositories.loadActiveDeviceLinks
import com.atrainingtracker.trainingtracker.repositories.runRecoverableSql
import com.atrainingtracker.trainingtracker.testing.Tst
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Locale
import java.util.TimeZone

/**
 * Unit verification suite for [SportingJourneyRepository] across All-Time and Annual Wrapped horizons (REQ-SPT-002, TST-SPT-005).
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SportingJourneyRepositoryTest {

    private lateinit var context: Context
    private lateinit var dbManager: WorkoutSummariesDatabaseManager
    private lateinit var repository: SportingJourneyRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(WorkoutSummariesDbHelper.DB_NAME)
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        SportingJourneyRepository.resetForTesting(null)

        dbManager = WorkoutSummariesDatabaseManager.getInstance(context)
        repository = SportingJourneyRepository(context, dbManager)
    }

    @After
    fun tearDown() {
        try {
            if (dbManager.database.isOpen) {
                dbManager.database.close()
            }
        } catch (e: RuntimeException) {
            System.err.println("Ignored teardown database close error: ${e.message}")
        }
        context.deleteDatabase(WorkoutSummariesDbHelper.DB_NAME)
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        SportingJourneyRepository.resetForTesting(null)
    }

    private fun insertTestWorkout(
        name: String?,
        sport: String,
        timeStart: String,
        activeTimeS: Long,
        distanceM: Double,
        elevationM: Int,
        clusterId: Int,
        avgCadence: Double? = null,
        avgHr: Double? = null,
        avgPower: Double? = null,
        isRace: Boolean = false,
        isEpic: Boolean = false
    ): Long {
        val db = dbManager.database
        val values = ContentValues().apply {
            if (name == null) {
                putNull(WorkoutSummaries.WORKOUT_NAME)
            } else {
                put(WorkoutSummaries.WORKOUT_NAME, name)
            }
            put(WorkoutSummaries.B_SPORT, sport)
            put(WorkoutSummaries.TIME_START, timeStart)
            put(WorkoutSummaries.TIME_ACTIVE_s, activeTimeS)
            put(WorkoutSummaries.DISTANCE_TOTAL_m, distanceM)
            put(WorkoutSummaries.ASCENDING, elevationM)
            put(WorkoutSummaries.CLUSTER_ID, clusterId)
            put(WorkoutSummaries.RACE, if (isRace) 1 else 0)
            put(WorkoutSummaries.EPIC, if (isEpic) 1 else 0)
            put(WorkoutSummaries.FINISHED, 1)
        }
        val workoutId = db.insert(WorkoutSummaries.TABLE, null, values)
        assertTrue("Workout insert failed", workoutId > 0)

        if (avgCadence != null) {
            val extValues = ContentValues().apply {
                put(WorkoutSummaries.WORKOUT_ID, workoutId)
                put(WorkoutSummaries.SENSOR_TYPE, SensorType.CADENCE.name)
                put(WorkoutSummaries.EXTREMA_TYPE, ExtremaType.AVG.name)
                put(WorkoutSummaries.VALUE, avgCadence)
            }
            db.insert(WorkoutSummaries.TABLE_EXTREMA_VALUES, null, extValues)
        }

        if (avgHr != null) {
            val extValues = ContentValues().apply {
                put(WorkoutSummaries.WORKOUT_ID, workoutId)
                put(WorkoutSummaries.SENSOR_TYPE, SensorType.HR.name)
                put(WorkoutSummaries.EXTREMA_TYPE, ExtremaType.AVG.name)
                put(WorkoutSummaries.VALUE, avgHr)
            }
            db.insert(WorkoutSummaries.TABLE_EXTREMA_VALUES, null, extValues)
        }

        if (avgPower != null) {
            val extValues = ContentValues().apply {
                put(WorkoutSummaries.WORKOUT_ID, workoutId)
                put(WorkoutSummaries.SENSOR_TYPE, SensorType.POWER.name)
                put(WorkoutSummaries.EXTREMA_TYPE, ExtremaType.AVG.name)
                put(WorkoutSummaries.VALUE, avgPower)
            }
            db.insert(WorkoutSummaries.TABLE_EXTREMA_VALUES, null, extValues)
        }

        return workoutId
    }

    @Test
    fun testAllTimeHorizon_aggregatesBothWorkouts() = runTest {
        insertTestWorkout(
            name = "Morning Ride 2026",
            sport = "BIKE",
            timeStart = "2026-06-15 08:30:00",
            activeTimeS = 3600,
            distanceM = 30000.0,
            elevationM = 500,
            clusterId = 10,
            avgCadence = 85.0,
            avgHr = 145.0,
            avgPower = 200.0
        )

        insertTestWorkout(
            name = "Evening Run 2025",
            sport = "RUN",
            timeStart = "2025-05-10 18:15:00",
            activeTimeS = 1800,
            distanceM = 5000.0,
            elevationM = 50,
            clusterId = 0,
            avgHr = 160.0
        )

        val data = repository.loadJourneyData(SportingHorizon.AllTime, SportingSportFilter.ALL)

        assertEquals(2, data.heroTotals.totalWorkouts)
        assertEquals(35.0, data.heroTotals.totalDistanceKm, 0.01)
        assertEquals(1.5, data.heroTotals.totalActiveHours, 0.01)
        assertEquals(550, data.heroTotals.totalElevationM)
        // Singleton cluster (1 workout) is NOT a favorite recurring route (requires >= 3 visits)
        assertEquals(0, data.heroTotals.favoriteRoutesCount)
        assertEquals(0, data.hiddenGems.recurringRoutesCount)
        assertEquals(0, data.hiddenGems.ritualWorkoutsCount)
        assertEquals(2, data.hiddenGems.explorerWorkoutsCount)

        // Hidden Gems: Cadence revs from 2026 bike = 85 * 60 = 5100
        assertEquals(5100L, data.hiddenGems.pedalRevolutions)
        assertEquals(1, data.hiddenGems.cadenceTrackedRidesCount)

        // Heartbeats: (145 * 60) + (160 * 30) = 8700 + 4800 = 13500
        assertEquals(13500L, data.hiddenGems.estimatedHeartbeats)
        assertEquals(2, data.hiddenGems.hrTrackedWorkoutsCount)

        // Power kWh: 200W * 3600s = 720 kJ = 0.2 kWh
        assertEquals(0.2, data.hiddenGems.mechanicalKwh, 0.01)
        assertEquals(1, data.hiddenGems.powerTrackedWorkoutsCount)
    }

    @Test
    fun testYearHorizon_2026_filtersAnnualWrappedWithoutSqlError() = runTest {
        insertTestWorkout(
            name = "Morning Ride 2026",
            sport = "BIKE",
            timeStart = "2026-06-15 08:30:00",
            activeTimeS = 3600,
            distanceM = 30000.0,
            elevationM = 500,
            clusterId = 10,
            avgCadence = 85.0,
            avgHr = 145.0,
            avgPower = 200.0
        )

        insertTestWorkout(
            name = "Evening Run 2025",
            sport = "RUN",
            timeStart = "2025-05-10 18:15:00",
            activeTimeS = 1800,
            distanceM = 5000.0,
            elevationM = 50,
            clusterId = 0,
            avgHr = 160.0
        )

        // Annual Wrapped 2026: exercises the joined queries with year filter (no w.strftime syntax error)
        val data2026 = repository.loadJourneyData(SportingHorizon.Year(2026), SportingSportFilter.ALL)

        assertEquals(1, data2026.heroTotals.totalWorkouts)
        assertEquals(30.0, data2026.heroTotals.totalDistanceKm, 0.01)
        assertEquals(500, data2026.heroTotals.totalElevationM)

        // Cadence and Power from 2026 MUST be non-zero
        assertEquals(5100L, data2026.hiddenGems.pedalRevolutions)
        assertEquals(1, data2026.hiddenGems.cadenceTrackedRidesCount)
        assertEquals(0.2, data2026.hiddenGems.mechanicalKwh, 0.01)
        assertEquals(1, data2026.hiddenGems.powerTrackedWorkoutsCount)

        // 2025 HR must be excluded: only 145 * 60 = 8700
        assertEquals(8700L, data2026.hiddenGems.estimatedHeartbeats)
        assertEquals(1, data2026.hiddenGems.hrTrackedWorkoutsCount)
    }

    @Test
    fun testSportFilter_running_filtersCyclingOut() = runTest {
        insertTestWorkout(
            name = "Morning Ride 2026",
            sport = "BIKE",
            timeStart = "2026-06-15 08:30:00",
            activeTimeS = 3600,
            distanceM = 30000.0,
            elevationM = 500,
            clusterId = 10,
            avgCadence = 85.0
        )

        insertTestWorkout(
            name = "Evening Run 2026",
            sport = "RUN",
            timeStart = "2026-07-20 18:15:00",
            activeTimeS = 1800,
            distanceM = 5000.0,
            elevationM = 50,
            clusterId = 0,
            avgHr = 160.0
        )

        val runData = repository.loadJourneyData(SportingHorizon.Year(2026), SportingSportFilter.RUNNING)

        assertEquals(1, runData.heroTotals.totalWorkouts)
        assertEquals(5.0, runData.heroTotals.totalDistanceKm, 0.01)
        assertEquals(0L, runData.hiddenGems.pedalRevolutions)
        assertEquals(4800L, runData.hiddenGems.estimatedHeartbeats)
    }

    @Test
    fun testGetAvailableYears_returnsDistinctDescendingYears() = runTest {
        insertTestWorkout("W1", "BIKE", "2026-01-01 10:00:00", 100, 1000.0, 10, 0)
        insertTestWorkout("W2", "BIKE", "2026-05-01 10:00:00", 100, 1000.0, 10, 0)
        insertTestWorkout("W3", "RUN", "2024-03-01 10:00:00", 100, 1000.0, 10, 0)
        insertTestWorkout("W4", "RUN", "2025-08-01 10:00:00", 100, 1000.0, 10, 0)

        val years = repository.getAvailableYears()
        assertEquals(listOf(2026, 2025, 2024), years)
    }

    @Test
    fun testRecurringRouteClusterMath_onlyCountsClustersWithRepeatVisitsGte3() = runTest {
        // Cluster 10 has 3 repeat visits (qualifies as recurring route)
        insertTestWorkout("C10_1", "BIKE", "2026-01-01 10:00:00", 3600, 20000.0, 200, clusterId = 10)
        insertTestWorkout("C10_2", "BIKE", "2026-01-02 10:00:00", 3600, 20000.0, 200, clusterId = 10)
        insertTestWorkout("C10_3", "BIKE", "2026-01-03 10:00:00", 3600, 20000.0, 200, clusterId = 10)

        // Cluster 20 has only 2 visits (does NOT qualify)
        insertTestWorkout("C20_1", "BIKE", "2026-01-04 10:00:00", 3600, 15000.0, 150, clusterId = 20)
        insertTestWorkout("C20_2", "BIKE", "2026-01-05 10:00:00", 3600, 15000.0, 150, clusterId = 20)

        // Unclustered workout
        insertTestWorkout("Unclustered", "BIKE", "2026-01-06 10:00:00", 1800, 10000.0, 100, clusterId = -1)

        val data = repository.loadJourneyData(SportingHorizon.AllTime, SportingSportFilter.ALL)

        assertEquals(6, data.heroTotals.totalWorkouts)
        // Exactly 1 recurring route cluster (cluster 10)
        assertEquals(1, data.heroTotals.favoriteRoutesCount)
        assertEquals(1, data.hiddenGems.recurringRoutesCount)
        // 3 ritual workouts (from cluster 10), remaining 3 are explorer workouts
        assertEquals(3, data.hiddenGems.ritualWorkoutsCount)
        assertEquals(3, data.hiddenGems.explorerWorkoutsCount)
        assertEquals(50, data.hiddenGems.ritualPercentage)
    }

    @Test
    fun testSportFilterAll_includesAllSportsWithoutDroppingUnknownOrSwim() = runTest {
        insertTestWorkout("Bike", "BIKE", "2026-02-01 10:00:00", 3600, 20000.0, 100, 0, avgCadence = 80.0)
        insertTestWorkout("Run", "RUN", "2026-02-02 10:00:00", 1800, 5000.0, 50, 0, avgCadence = 160.0)
        insertTestWorkout("Swim", "SWIM", "2026-02-03 10:00:00", 2400, 2000.0, 0, 0)
        insertTestWorkout("UnknownSport", "UNKNOWN", "2026-02-04 10:00:00", 1200, 1000.0, 10, 0)

        val data = repository.loadJourneyData(SportingHorizon.AllTime, SportingSportFilter.ALL)

        // All 4 workouts MUST be included under SportingSportFilter.ALL
        assertEquals(4, data.heroTotals.totalWorkouts)
        assertEquals(28.0, data.heroTotals.totalDistanceKm, 0.01)

        // Pedal revolutions must only count from BIKE (80 rpm * 60 min = 4800), not RUN cadence
        assertEquals(4800L, data.hiddenGems.pedalRevolutions)
        assertEquals(1, data.hiddenGems.cadenceTrackedRidesCount)
    }

    @Test
    fun testGlobalLifetimeEvaluation_retainsHistoryAcrossYearsAndUnlocksPioneer() = runTest {
        // Historical workout from 2012 (> 10 years ago)
        insertTestWorkout("Old Pioneer Workout", "BIKE", "2012-05-01 10:00:00", 3600, 30000.0, 300, 0)
        // Workout from 2026
        insertTestWorkout("Recent Workout", "BIKE", "2026-06-01 10:00:00", 3600, 30000.0, 300, 0)

        // Query Annual Wrapped for 2026
        val data2026 = repository.loadJourneyData(SportingHorizon.Year(2026), SportingSportFilter.ALL)

        // Annual totals only contain the 2026 workout
        assertEquals(1, data2026.heroTotals.totalWorkouts)
        assertEquals(30.0, data2026.heroTotals.totalDistanceKm, 0.01)

        // BUT lifetime evaluation is global across all database records
        assertTrue("daysSinceFirstWorkout should be > 365 days across history", data2026.daysSinceFirstWorkout > 365)
        val pioneerBadge = data2026.achievements.find { it.id == "pioneer_athlete" }
        assertNotNull(pioneerBadge)
        assertTrue("Pioneer badge must be unlocked globally even in annual view", pioneerBadge!!.isUnlocked)
    }

    @Tst("TST-SPT-006")
    @Test
    fun testMilestones_imperialUnitsAndGermanLocaleFormatting() = runTest {
        insertTestWorkout("Early Spin", "BIKE", "2026-01-12 05:30:00", 3600, 16_093.44, 304, 0)
        insertTestWorkout("Alpine Epic", "BIKE", "2026-01-20 06:00:00", 14400, 160_934.4, 2_000, 0)

        val imperialGermanRepo = SportingJourneyRepository(
            context = context,
            dbManager = dbManager,
            isImperialProvider = { true },
            localeProvider = { Locale.GERMANY }
        )

        val data = imperialGermanRepo.loadJourneyData(SportingHorizon.AllTime, SportingSportFilter.ALL)

        val firstMilestone = data.milestones.first { it.id == "first_workout" }
        val longestMilestone = data.milestones.first { it.id == "longest_workout" }
        val climbMilestone = data.milestones.first { it.id == "highest_climb" }
        val busiestMilestone = data.milestones.first { it.id == "busiest_month" }

        assertEquals("10,0 mi", firstMilestone.value)
        assertEquals("100,0 mi", longestMilestone.value)
        // 2,000 m / 0.3048 m/ft = 6,562 ft -> German grouping "6.562 ft"
        assertEquals("6.562 ft", climbMilestone.value)
        assertEquals("110 mi", busiestMilestone.value)
    }

    @Tst("TST-SPT-006")
    @Test
    fun testMilestones_nullOrBlankWorkoutNameUsesLocalizedFormattedDate() = runTest {
        insertTestWorkout(null, "BIKE", "2026-01-20 06:00:00", 7200, 120_000.0, 500, 0)
        insertTestWorkout("   ", "BIKE", "2026-03-14 07:30:00", 5400, 40_000.0, 2_200, 0)

        val germanRepo = SportingJourneyRepository(
            context = context,
            dbManager = dbManager,
            isImperialProvider = { false },
            localeProvider = { Locale.GERMANY }
        )

        val data = germanRepo.loadJourneyData(SportingHorizon.AllTime, SportingSportFilter.ALL)

        val utcFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val expectedFormat = SimpleDateFormat("d MMM yyyy", Locale.GERMANY)
        val expectedLongestDate = expectedFormat.format(utcFormat.parse("2026-01-20 06:00:00")!!)
        val expectedClimbDate = expectedFormat.format(utcFormat.parse("2026-03-14 07:30:00")!!)

        val longestMilestone = data.milestones.first { it.id == "longest_workout" }
        val climbMilestone = data.milestones.first { it.id == "highest_climb" }

        assertEquals(expectedLongestDate, longestMilestone.subtitle)
        assertFalse(
            "Longest milestone subtitle must not fall back to raw UTC timestamp",
            longestMilestone.subtitle.contains("2026-01-20")
        )
        assertEquals(expectedClimbDate, climbMilestone.subtitle)
        assertFalse(
            "Highest climb subtitle must not fall back to raw UTC timestamp",
            climbMilestone.subtitle.contains("2026-03-14")
        )
    }

    @Tst("TST-SPT-005")
    @Test
    fun testArchetypeDerivation_endToEndFromSqlite() = runTest {
        // 2 early-morning climbing workouts (100% < 07:00, 20 m/km) -> DAWN_CLIMBER
        insertTestWorkout("Dawn Climb 1", "BIKE", "2026-05-01 04:30:00", 3600, 25_000.0, 500, 0)
        insertTestWorkout("Dawn Climb 2", "BIKE", "2026-05-03 04:45:00", 3600, 25_000.0, 500, 0)

        val data = repository.loadJourneyData(SportingHorizon.AllTime, SportingSportFilter.ALL)

        val archetype = requireNotNull(data.athleteArchetype)
        assertEquals(AthleteArchetypeId.DAWN_CLIMBER, archetype.id)
        assertEquals(100, archetype.evidence.earlyMorningPct)
        assertEquals(20.0, archetype.evidence.elevationMetersPerKm, 0.01)
    }

    @Tst("TST-SPT-008")
    @Test
    fun testEverestLockedProgress_7000Of8848Shows79PercentAndRemainingInMetricAndImperial() = runTest {
        insertTestWorkout("Mountain Block 1", "BIKE", "2026-04-10 08:00:00", 7200, 80_000.0, 4_000, 0)
        insertTestWorkout("Mountain Block 2", "BIKE", "2026-04-17 08:00:00", 7200, 70_000.0, 3_000, 0)

        val metricUsRepo = SportingJourneyRepository(
            context = context,
            dbManager = dbManager,
            isImperialProvider = { false },
            localeProvider = { Locale.US }
        )
        val imperialUsRepo = SportingJourneyRepository(
            context = context,
            dbManager = dbManager,
            isImperialProvider = { true },
            localeProvider = { Locale.US }
        )

        val metricEverest = metricUsRepo.loadJourneyData(SportingHorizon.AllTime, SportingSportFilter.ALL)
            .achievements.first { it.badgeType == SportingBadgeType.EVEREST_CLUB }
        assertFalse(metricEverest.isUnlocked)
        assertEquals(0.7911f, metricEverest.progressFraction, 0.002f)
        assertEquals("79% · 1,848 m to go", metricEverest.progressLabel)

        val imperialEverest = imperialUsRepo.loadJourneyData(SportingHorizon.AllTime, SportingSportFilter.ALL)
            .achievements.first { it.badgeType == SportingBadgeType.EVEREST_CLUB }
        assertFalse(imperialEverest.isUnlocked)
        assertEquals(0.7911f, imperialEverest.progressFraction, 0.002f)
        // 1,848 m / 0.3048 m/ft = 6,063 ft
        assertEquals("79% · 6,063 ft to go", imperialEverest.progressLabel)
    }

    @Tst("TST-SPT-008")
    @Test
    fun testSportAdaptiveAndRaceEpicBadges_runningExcludesCyclingAndUnlocksRunPodiumEpicWithDrillDown() = runTest {
        // Cycling-only workout that would unlock cycling badges if leaked into RUNNING
        insertTestWorkout(
            name = "Gran Fondo 150",
            sport = "BIKE",
            timeStart = "2026-05-01 07:30:00",
            activeTimeS = 18_000,
            distanceM = 150_000.0,
            elevationM = 2_000,
            clusterId = 0,
            avgCadence = 90.0,
            avgPower = 260.0
        )

        // 12 consecutive weekly runs including a Half-Marathon with official AG Podium & an Epic Marathon
        val startMonday = LocalDate.of(2026, 1, 5)
        for (week in 0 until 10) {
            val day = startMonday.plusWeeks(week.toLong())
            insertTestWorkout(
                name = "Weekly Run ${week + 1}",
                sport = "RUN",
                timeStart = "$day 08:00:00",
                activeTimeS = 3_000,
                distanceM = 10_000.0,
                elevationM = 100,
                clusterId = 0
            )
        }
        val podiumRaceId = insertTestWorkout(
            name = "City Half Marathon",
            sport = "RUN",
            timeStart = "${startMonday.plusWeeks(10)} 09:00:00",
            activeTimeS = 5_100,
            distanceM = 21_200.0,
            elevationM = 180,
            clusterId = 0,
            isRace = true
        )
        val raceValues = ContentValues().apply {
            put(RaceResultsSchema.WORKOUT_ID, podiumRaceId)
            put(RaceResultsSchema.B_SPORT, "RUN")
            put(RaceResultsSchema.RACE_DATE, "${startMonday.plusWeeks(10)} 09:00:00")
            put(RaceResultsSchema.EVENT_NAME, "City Half Marathon")
            put(RaceResultsSchema.PLACE_OVERALL, 18)
            put(RaceResultsSchema.TOTAL_FINISHERS, 420)
            put(RaceResultsSchema.PLACE_AGE_GROUP, 2)
            put(RaceResultsSchema.TOTAL_AGE_GROUP_FINISHERS, 65)
        }
        assertTrue(dbManager.database.insert(RaceResultsSchema.TABLE, null, raceValues) > 0)

        val epicMarathonId = insertTestWorkout(
            name = "Alpine Trail Marathon",
            sport = "RUN",
            timeStart = "${startMonday.plusWeeks(11)} 07:30:00",
            activeTimeS = 13_800,
            distanceM = 42_500.0,
            elevationM = 1_400,
            clusterId = 0,
            isEpic = true
        )

        val runData = repository.loadJourneyData(SportingHorizon.AllTime, SportingSportFilter.RUNNING)
        val runTypes = runData.achievements.map { it.badgeType }.toSet()

        // Cycling-only badges MUST be excluded under RUNNING
        assertFalse(SportingBadgeType.CENTURY_RIDER in runTypes)
        assertFalse(SportingBadgeType.MILLION_CRANKS in runTypes)
        assertFalse(SportingBadgeType.HUMAN_POWER_PLANT in runTypes)

        // Running, Consistency, and Race/Podium/Epic badges MUST unlock with workout drill-down
        val halfMarathon = runData.achievements.first { it.badgeType == SportingBadgeType.HALF_MARATHON_FINISHER }
        assertTrue(halfMarathon.isUnlocked)
        assertEquals(epicMarathonId, halfMarathon.workoutId)

        val marathon = runData.achievements.first { it.badgeType == SportingBadgeType.MARATHON_FINISHER }
        assertTrue(marathon.isUnlocked)
        assertEquals(epicMarathonId, marathon.workoutId)

        val streak = runData.achievements.first { it.badgeType == SportingBadgeType.CONSISTENCY_STREAK }
        assertTrue(streak.isUnlocked)

        val raceBadge = runData.achievements.first { it.badgeType == SportingBadgeType.RACE_COMPETITOR }
        assertTrue(raceBadge.isUnlocked)
        assertEquals(podiumRaceId, raceBadge.workoutId)

        val podiumBadge = runData.achievements.first { it.badgeType == SportingBadgeType.PODIUM_TOP_TEN }
        assertTrue(podiumBadge.isUnlocked)
        assertEquals(podiumRaceId, podiumBadge.workoutId)
        assertTrue(podiumBadge.storyText.contains("#2 AG"))

        val epicBadge = runData.achievements.first { it.badgeType == SportingBadgeType.EPIC_ADVENTURER }
        assertTrue(epicBadge.isUnlocked)
        assertEquals(epicMarathonId, epicBadge.workoutId)

        // Cycling filter excludes running-only badges while preserving Century Rider
        val cyclingTypes = repository.loadJourneyData(SportingHorizon.AllTime, SportingSportFilter.CYCLING)
            .achievements.map { it.badgeType }.toSet()
        assertTrue(SportingBadgeType.CENTURY_RIDER in cyclingTypes)
        assertFalse(SportingBadgeType.HALF_MARATHON_FINISHER in cyclingTypes)
        assertFalse(SportingBadgeType.MARATHON_FINISHER in cyclingTypes)

        // Every locked badge returned by the real catalog must never leak "Unlocked" in storyTitle
        runData.achievements.filter { !it.isUnlocked }.forEach { locked ->
            assertFalse(
                "Locked badge '${locked.id}' must not contain 'Unlocked' in storyTitle: '${locked.storyTitle}'",
                locked.storyTitle.contains("Unlocked", ignoreCase = true)
            )
            assertEquals(locked.name, locked.storyTitle)
        }
    }

    @Tst("TST-SPT-008")
    @Test
    fun testCenturyRiderUnderAll_ignores105KmRunAndHidesCyclingBadgesForPureRunner() = runTest {
        // Pure runner with a 105 km ultra run under SportingSportFilter.ALL
        insertTestWorkout(
            name = "Alpine Ultra 105K",
            sport = "RUN",
            timeStart = "2026-06-10 06:00:00",
            activeTimeS = 39_600,
            distanceM = 105_000.0,
            elevationM = 3_200,
            clusterId = 0
        )

        val pureRunnerAll = repository.loadJourneyData(SportingHorizon.AllTime, SportingSportFilter.ALL)
        val pureRunnerTypes = pureRunnerAll.achievements.map { it.badgeType }.toSet()
        assertFalse(
            "Pure runner under ALL must not see cycling-only Century Rider",
            SportingBadgeType.CENTURY_RIDER in pureRunnerTypes
        )
        assertFalse(SportingBadgeType.MILLION_CRANKS in pureRunnerTypes)
        assertFalse(SportingBadgeType.HUMAN_POWER_PLANT in pureRunnerTypes)
        assertTrue(pureRunnerAll.achievements.first { it.badgeType == SportingBadgeType.MARATHON_FINISHER }.isUnlocked)

        // Adding a 30 km BIKE ride surfaces cycling badges, but Century Rider MUST evaluate ONLY the 30 km ride
        insertTestWorkout(
            name = "Afternoon Spin",
            sport = "BIKE",
            timeStart = "2026-06-12 17:00:00",
            activeTimeS = 3_600,
            distanceM = 30_000.0,
            elevationM = 250,
            clusterId = 0
        )

        val metricUsRepo = SportingJourneyRepository(
            context = context,
            dbManager = dbManager,
            isImperialProvider = { false },
            localeProvider = { Locale.US }
        )
        val mixedAll = metricUsRepo.loadJourneyData(SportingHorizon.AllTime, SportingSportFilter.ALL)
        val century = mixedAll.achievements.first { it.badgeType == SportingBadgeType.CENTURY_RIDER }
        assertFalse("105 km RUN must NOT unlock Century Rider under ALL", century.isUnlocked)
        assertEquals(0.30f, century.progressFraction, 0.005f)
        assertEquals("30% · 70.0 km to go", century.progressLabel)
        assertEquals(null, century.workoutId)
        assertEquals(century.name, century.storyTitle)
    }

    @Tst("TST-SPT-008")
    @Test
    fun testPodiumPlacementLocalization_usesLocalizedResourcesAcrossLocales() = runTest {
        val podiumRaceId = insertTestWorkout(
            name = "München Halbmarathon",
            sport = "RUN",
            timeStart = "2026-05-10 09:00:00",
            activeTimeS = 5_100,
            distanceM = 21_200.0,
            elevationM = 120,
            clusterId = 0,
            isRace = true
        )
        val raceValues = ContentValues().apply {
            put(RaceResultsSchema.WORKOUT_ID, podiumRaceId)
            put(RaceResultsSchema.B_SPORT, "RUN")
            put(RaceResultsSchema.RACE_DATE, "2026-05-10 09:00:00")
            put(RaceResultsSchema.EVENT_NAME, "München Halbmarathon")
            put(RaceResultsSchema.PLACE_OVERALL, 18)
            put(RaceResultsSchema.TOTAL_FINISHERS, 420)
            put(RaceResultsSchema.PLACE_AGE_GROUP, 2)
            put(RaceResultsSchema.TOTAL_AGE_GROUP_FINISHERS, 65)
        }
        assertTrue(dbManager.database.insert(RaceResultsSchema.TABLE, null, raceValues) > 0)

        val deConfig = Configuration(context.resources.configuration).apply { setLocale(Locale.GERMANY) }
        val deContext = context.createConfigurationContext(deConfig)
        val deRepo = SportingJourneyRepository(
            context = deContext,
            dbManager = dbManager,
            isImperialProvider = { false },
            localeProvider = { Locale.GERMANY }
        )
        val dePodium = deRepo.loadJourneyData(SportingHorizon.AllTime, SportingSportFilter.RUNNING)
            .achievements.first { it.badgeType == SportingBadgeType.PODIUM_TOP_TEN }
        assertTrue("German podium story must localize AG as AK, was: ${dePodium.storyText}", dePodium.storyText.contains("#2 AK"))
        assertFalse("German podium story must not leak hardcoded English AG", dePodium.storyText.contains("#2 AG"))

        val jaConfig = Configuration(context.resources.configuration).apply { setLocale(Locale.JAPAN) }
        val jaContext = context.createConfigurationContext(jaConfig)
        assertEquals(
            "年代別上位8%",
            SportingJourneyBadgeCatalog.formatPodiumPlacement(
                jaContext,
                PodiumPlacement(PodiumPlacementKind.AGE_GROUP_TOP_TEN_PERCENT, 8),
                Locale.JAPAN
            )
        )
    }

    @Tst("TST-SPT-014.3")
    @Test
    fun testLoadJourneyData_respectsCancellationPropagatesErrorAndPreservesConsolidatedMetrics_tstSpt014_3() = runTest {
        // 1. Pre-cancelled scope must abort cooperatively via ensureActive()
        val preCancelled = Job().apply { cancel() }
        try {
            withContext(preCancelled) {
                repository.loadJourneyData(SportingHorizon.AllTime, SportingSportFilter.ALL)
            }
            fail("Pre-cancelled loadJourneyData must throw CancellationException")
        } catch (_: CancellationException) {
            // Expected
        }

        // 2. runRecoverableSql must return fallback on SQLiteException but propagate Error & CancellationException
        assertEquals(42, runRecoverableSql(42) { throw SQLiteException("Simulated lock") })
        try {
            runRecoverableSql(0) { throw OutOfMemoryError("Fatal JVM error") }
            fail("runRecoverableSql must never swallow JVM Error")
        } catch (_: OutOfMemoryError) {
            // Expected
        }
        try {
            runRecoverableSql(0) { throw CancellationException("Cancelled") }
            fail("runRecoverableSql must rethrow CancellationException")
        } catch (_: CancellationException) {
            // Expected
        }

        // 3. Chunked SQL WHERE workoutID IN (...) handles > 500 IDs and filters out unmatched workouts
        ActiveDevicesDbHelper.resetForTesting(null)
        context.deleteDatabase(ActiveDevicesDbHelper.DB_NAME)
        val activeDb = ActiveDevicesDbHelper.getInstance(context).writableDatabase
        activeDb.beginTransaction()
        try {
            for (wid in 1L..550L) {
                val cv = ContentValues().apply {
                    put(ActiveDevicesDbHelper.ActiveDevices.WORKOUT_ID, wid)
                    put(ActiveDevicesDbHelper.ActiveDevices.DEVICE_DB_ID, (wid % 5L) + 1L)
                }
                activeDb.insert(ActiveDevicesDbHelper.ActiveDevices.TABLE, null, cv)
            }
            // Extra workout outside filtered set must NOT be returned
            val extra = ContentValues().apply {
                put(ActiveDevicesDbHelper.ActiveDevices.WORKOUT_ID, 9999L)
                put(ActiveDevicesDbHelper.ActiveDevices.DEVICE_DB_ID, 77L)
            }
            activeDb.insert(ActiveDevicesDbHelper.ActiveDevices.TABLE, null, extra)
            activeDb.setTransactionSuccessful()
        } finally {
            activeDb.endTransaction()
        }
        val filteredIds = (1L..550L).toSet()
        val links = loadActiveDeviceLinks(context, filteredIds)
        assertEquals("Chunked IN query must return all 550 matching rows across batches", 550, links.size)
        assertTrue("Unmatched workout ID 9999 must be excluded by SQL WHERE", links.none { it.workoutId == 9999L })
        ActiveDevicesDbHelper.resetForTesting(null)
        context.deleteDatabase(ActiveDevicesDbHelper.DB_NAME)

        // 4. Consolidated EF+Cardio LEFT JOIN, Radar gating, and Temp Min+Max tie-breaker parity
        val db = dbManager.database
        // Workout with speedAverage = 8.5 and ZERO ExtremumValues rows -> MUST still populate CardioOutput!
        val speedOnlyId = db.insert(
            WorkoutSummaries.TABLE,
            null,
            ContentValues().apply {
                put(WorkoutSummaries.WORKOUT_NAME, "Speed Only Ride")
                put(WorkoutSummaries.B_SPORT, "BIKE")
                put(WorkoutSummaries.TIME_START, "2026-01-10 08:00:00")
                put(WorkoutSummaries.TIME_ACTIVE_s, 3600L)
                put(WorkoutSummaries.DISTANCE_TOTAL_m, 30_600.0)
                put(WorkoutSummaries.SPEED_AVERAGE_mps, 8.5)
                put(WorkoutSummaries.ASCENDING, 200)
                put(WorkoutSummaries.CLUSTER_ID, 0)
                put(WorkoutSummaries.FINISHED, 1)
            }
        )
        assertTrue(speedOnlyId > 0)

        // Two workouts tied at coldest MIN temp (-2.0°C) -> newer w.timeStart DESC MUST win
        val olderColdId = insertTestWorkout("Older Frost", "BIKE", "2026-01-05 07:00:00", 3600, 20_000.0, 100, 0)
        val newerColdId = insertTestWorkout("Newer Frost", "BIKE", "2026-02-05 07:00:00", 3600, 20_000.0, 100, 0)
        listOf(olderColdId, newerColdId).forEach { wid ->
            db.insert(
                WorkoutSummaries.TABLE_EXTREMA_VALUES,
                null,
                ContentValues().apply {
                    put(WorkoutSummaries.WORKOUT_ID, wid)
                    put(WorkoutSummaries.SENSOR_TYPE, SensorType.TEMPERATURE.name)
                    put(WorkoutSummaries.EXTREMA_TYPE, ExtremaType.MIN.name)
                    put(WorkoutSummaries.VALUE, -2.0)
                }
            )
        }
        // Radar large vehicle count WITHOUT veh_count or max_approach_mps must NOT count as a radar-tracked ride
        db.insert(
            WorkoutSummaries.TABLE_EXTREMA_VALUES,
            null,
            ContentValues().apply {
                put(WorkoutSummaries.WORKOUT_ID, olderColdId)
                put(WorkoutSummaries.SENSOR_TYPE, SensorType.RADAR_LARGE_VEHICLE_COUNT.name)
                put(WorkoutSummaries.EXTREMA_TYPE, ExtremaType.MAX.name)
                put(WorkoutSummaries.VALUE, 3.0)
            }
        )

        val data = repository.loadJourneyData(SportingHorizon.AllTime, SportingSportFilter.ALL)
        val cardio = requireNotNull(data.physiologyEvolution.cardioOutput) {
            "LEFT JOIN must preserve CardioOutput for speed-only workouts with zero ExtremumValues rows"
        }
        assertEquals(1, cardio.speedTrackedCount)
        assertEquals(8.5, requireNotNull(cardio.avgSpeedMps), 0.01)

        val coldest = requireNotNull(data.personalInsights.temperatureExtremes?.coldest)
        assertEquals("Tie-breaker must keep most recent workout (w.timeStart DESC)", newerColdId, coldest.workoutId)
        assertEquals("Newer Frost", coldest.workoutName)

        assertEquals(
            "Orphan RADAR_LARGE_VEHICLE_COUNT without veh_count/speed must NOT increment radar summary",
            null,
            data.sensorTelemetry.radarTelemetry
        )
    }

    @Tst("TST-SPT-015.1")
    @Test
    fun testRaceBadges_includeStandaloneRaceResultsWithHorizonAndSportParity_tstSpt015_1() = runTest {
        val db = dbManager.database

        // 1. Tagged 2025 bike race (no RaceResults row)
        val taggedBikeId = insertTestWorkout("Club Crit 2025", "BIKE", "2025-05-10 09:00:00", 3600, 45_000.0, 400, 0)
        db.update(
            WorkoutSummaries.TABLE,
            ContentValues().apply { put(WorkoutSummaries.RACE, 1) },
            "${WorkoutSummaries.C_ID} = ?",
            arrayOf(taggedBikeId.toString())
        )

        // 2. Linked 2025 run race (Top 10%: 12/150 = 8%)
        val linkedRunId = insertTestWorkout("Autumn 10K", "RUN", "2025-09-14 08:30:00", 2400, 10_000.0, 50, 0)
        db.insert(
            RaceResultsSchema.TABLE,
            null,
            ContentValues().apply {
                put(RaceResultsSchema.WORKOUT_ID, linkedRunId)
                put(RaceResultsSchema.B_SPORT, "RUN")
                put(RaceResultsSchema.EVENT_NAME, "Autumn 10K")
                put(RaceResultsSchema.RACE_DATE, "2025-09-14")
                put(RaceResultsSchema.PLACE_OVERALL, 12)
                put(RaceResultsSchema.TOTAL_FINISHERS, 150)
            }
        )

        // 3. Standalone 2026 run race (newest overall; #2 Overall podium, workout_id IS NULL)
        db.insert(
            RaceResultsSchema.TABLE,
            null,
            ContentValues().apply {
                putNull(RaceResultsSchema.WORKOUT_ID)
                put(RaceResultsSchema.B_SPORT, "RUN")
                put(RaceResultsSchema.EVENT_NAME, "Spring City Half")
                put(RaceResultsSchema.RACE_DATE, "2026-04-20")
                put(RaceResultsSchema.PLACE_OVERALL, 2)
                put(RaceResultsSchema.TOTAL_FINISHERS, 400)
            }
        )

        // 4. Standalone 2026 bike race (#1 AG podium, workout_id IS NULL — must NOT collapse with row 3)
        db.insert(
            RaceResultsSchema.TABLE,
            null,
            ContentValues().apply {
                putNull(RaceResultsSchema.WORKOUT_ID)
                put(RaceResultsSchema.B_SPORT, "BIKE")
                put(RaceResultsSchema.EVENT_NAME, "Gravel Fondo")
                put(RaceResultsSchema.RACE_DATE, "2026-03-01")
                put(RaceResultsSchema.PLACE_AGE_GROUP, 1)
                put(RaceResultsSchema.TOTAL_AGE_GROUP_FINISHERS, 80)
            }
        )

        // All-Time / ALL: 4 total races (1 tagged + 1 linked + 2 standalone), 3 podium/top-10%, newest = standalone Spring City Half
        val allTime = repository.loadJourneyData(SportingHorizon.AllTime, SportingSportFilter.ALL)
        val raceBadge = allTime.achievements.first { it.badgeType == SportingBadgeType.RACE_COMPETITOR }
        val podiumBadge = allTime.achievements.first { it.badgeType == SportingBadgeType.PODIUM_TOP_TEN }
        val spotlight = requireNotNull(allTime.personalInsights.racesAndEpics)

        assertTrue("Race Competitor must unlock across linked + standalone races", raceBadge.isUnlocked)
        assertTrue("Expected 4 races in story, got: ${raceBadge.storyText}", raceBadge.storyText.contains("4"))
        assertTrue(
            "Newest standalone race must not be overwritten by linked row: ${raceBadge.storyText}",
            raceBadge.storyText.contains("Spring City Half")
        )
        assertNull("Standalone latest race must keep nullable workoutId", raceBadge.workoutId)

        assertTrue("Podium badge must unlock from standalone results", podiumBadge.isUnlocked)
        assertTrue("Expected 3 podium/top-10 finishes: ${podiumBadge.storyText}", podiumBadge.storyText.contains("3"))
        assertTrue("Best podium must be standalone Spring City Half: ${podiumBadge.storyText}", podiumBadge.storyText.contains("Spring City Half"))
        assertNull("Standalone best podium must keep nullable workoutId", podiumBadge.workoutId)

        // Exact best-placement parity with Races & Epics Spotlight
        assertEquals(3, spotlight.totalRacesCount)
        assertEquals("Spring City Half", spotlight.bestPlacementEventName)
        assertEquals(PodiumPlacement(PodiumPlacementKind.OVERALL_PODIUM, 2), spotlight.bestPlacement)
        assertNull(spotlight.bestPlacementWorkoutId)

        // Year(2026) / CYCLING: strictly 1 standalone bike race ("Gravel Fondo")
        val bike2026 = repository.loadJourneyData(SportingHorizon.Year(2026), SportingSportFilter.CYCLING)
        val bikeRaceBadge = bike2026.achievements.first { it.badgeType == SportingBadgeType.RACE_COMPETITOR }
        val bikePodiumBadge = bike2026.achievements.first { it.badgeType == SportingBadgeType.PODIUM_TOP_TEN }
        assertTrue(bikeRaceBadge.isUnlocked)
        assertTrue("2026 cycling must include standalone Gravel Fondo: ${bikeRaceBadge.storyText}", bikeRaceBadge.storyText.contains("Gravel Fondo"))
        assertTrue("2026 cycling podium must include Gravel Fondo: ${bikePodiumBadge.storyText}", bikePodiumBadge.storyText.contains("Gravel Fondo"))
        assertNull(bikeRaceBadge.workoutId)

        // Year(2026) / RUNNING: strictly 1 standalone run race ("Spring City Half")
        val run2026 = repository.loadJourneyData(SportingHorizon.Year(2026), SportingSportFilter.RUNNING)
        val runRaceBadge = run2026.achievements.first { it.badgeType == SportingBadgeType.RACE_COMPETITOR }
        assertTrue(runRaceBadge.isUnlocked)
        assertTrue("2026 running must include standalone Spring City Half: ${runRaceBadge.storyText}", runRaceBadge.storyText.contains("Spring City Half"))
        assertFalse("2026 running must exclude 2025 Autumn 10K", runRaceBadge.storyText.contains("Autumn 10K"))
    }
}
