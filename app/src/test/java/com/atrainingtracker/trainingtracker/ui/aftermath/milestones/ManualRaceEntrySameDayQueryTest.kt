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

package com.atrainingtracker.trainingtracker.ui.aftermath.milestones

import android.app.Application
import android.content.ContentValues
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceDistanceCategory
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceResult
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/**
 * Robolectric SQLite verification for [WorkoutRepository.findSameDayRaceCandidates] and
 * [WorkoutRepository.linkRaceResultToWorkout]: direct `WorkoutSummaries` day-window queries
 * independent of `_allWorkouts` streaming state, unfinished workout exclusion, DST/midnight
 * local-day boundaries, and `_allWorkouts` sync when linking historical workouts
 * (`REQ-REV-026.2`, `TST-REV-026.2`, `ATT-9866`).
 */
// Linked test specs: TST-REV-026
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ManualRaceEntrySameDayQueryTest {

    private lateinit var app: Application
    private lateinit var summariesDb: WorkoutSummariesDatabaseManager
    private lateinit var workoutRepo: WorkoutRepository

    private fun setTrainingAppStaticField(fieldName: String, value: Any?) {
        val field = TrainingApplication::class.java.getDeclaredField(fieldName)
        field.isAccessible = true
        field.set(null, value)
    }

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        setTrainingAppStaticField("cAppContext", app)
        setTrainingAppStaticField("cSharedPreferences", PreferenceManager.getDefaultSharedPreferences(app))
        resetSingletons()
        summariesDb = WorkoutSummariesDatabaseManager.getInstance(app)
        workoutRepo = WorkoutRepository.getInstance(app)
    }

    @After
    fun tearDown() {
        resetSingletons()
        setTrainingAppStaticField("cSharedPreferences", null)
        setTrainingAppStaticField("cAppContext", null)
    }

    private fun resetSingletons() {
        WorkoutRepository.resetForTesting(null)
        SportTypeDatabaseManager.resetForTesting(null)
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
    }

    private fun seedWorkout(
        baseFileName: String,
        workoutName: String,
        utcTimeStart: String,
        sportType: BSportType = BSportType.RUN,
        finished: Boolean = true,
        race: Boolean = false
    ): Long {
        val values = ContentValues().apply {
            put(WorkoutSummaries.FILE_BASE_NAME, baseFileName)
            put(WorkoutSummaries.WORKOUT_NAME, workoutName)
            put(WorkoutSummaries.TIME_START, utcTimeStart)
            put(WorkoutSummaries.B_SPORT, sportType.name)
            put(WorkoutSummaries.SPORT_ID, if (sportType == BSportType.RUN) 2L else 1L)
            put(WorkoutSummaries.TIME_TOTAL_s, 2_400)
            put(WorkoutSummaries.TIME_ACTIVE_s, 2_380)
            put(WorkoutSummaries.DISTANCE_TOTAL_m, 10_000.0)
            put(WorkoutSummaries.FINISHED, if (finished) 1 else 0)
            put(WorkoutSummaries.RACE, if (race) 1 else 0)
        }
        val id = summariesDb.database.insert(WorkoutSummaries.TABLE, null, values)
        assertTrue("Inserted workout ID must be positive", id > 0L)
        return id
    }

    @Test
    fun findSameDayRaceCandidates_queriesSqliteDirectlyWhenAllWorkoutsEmptyAndExcludesUnfinished_tstRev026_2() = runBlocking {
        val berlin = ZoneId.of("Europe/Berlin")
        val bikeSameDayId = seedWorkout(
            baseFileName = "2019-04-07_06-00-00",
            workoutName = "Warmup Ride",
            utcTimeStart = "2019-04-07 06:00:00",
            sportType = BSportType.BIKE,
            finished = true
        )
        val runSameDayId = seedWorkout(
            baseFileName = "2019-04-07_08-00-00",
            workoutName = "Running",
            utcTimeStart = "2019-04-07 08:00:00",
            sportType = BSportType.RUN,
            finished = true
        )
        seedWorkout(
            baseFileName = "2019-04-07_09-00-00",
            workoutName = "Live Recording In Progress",
            utcTimeStart = "2019-04-07 09:00:00",
            sportType = BSportType.RUN,
            finished = false
        )
        seedWorkout(
            baseFileName = "2026-05-10_08-00-00",
            workoutName = "Different Year Run",
            utcTimeStart = "2026-05-10 08:00:00",
            sportType = BSportType.RUN,
            finished = true
        )

        // _allWorkouts has NOT been loaded yet (simulates empty/in-flight/partial-50 cache state)
        assertTrue(workoutRepo.allWorkouts.value.isEmpty())

        val candidates = workoutRepo.findSameDayRaceCandidates(
            date = LocalDate.of(2019, 4, 7),
            preferredSport = BSportType.RUN,
            zoneId = berlin
        )

        // Preferred sport (RUN) first, then same-day BIKE; unfinished and other-date workouts excluded
        assertEquals(listOf(runSameDayId, bikeSameDayId), candidates.map { it.id })
        assertTrue(candidates.all { it.finished })
    }

    @Test
    fun findSameDayRaceCandidates_respectsDstSpringForwardFallBackAndMidnightBoundaries_tstRev026_2() = runBlocking {
        val berlin = ZoneId.of("Europe/Berlin")

        // DST Spring-Forward day: 2026-03-29 in Europe/Berlin is 23h long
        // [2026-03-28 23:00:00 UTC, 2026-03-29 22:00:00 UTC)
        seedWorkout(
            baseFileName = "dst_spring_before",
            workoutName = "1s Before Spring Midnight",
            utcTimeStart = "2026-03-28 22:59:59"
        )
        val springStartId = seedWorkout(
            baseFileName = "dst_spring_start",
            workoutName = "Exact Spring Midnight",
            utcTimeStart = "2026-03-28 23:00:00"
        )
        val springEndId = seedWorkout(
            baseFileName = "dst_spring_end",
            workoutName = "Last Second Spring Day",
            utcTimeStart = "2026-03-29 21:59:59"
        )
        seedWorkout(
            baseFileName = "dst_spring_after",
            workoutName = "Next Day Midnight After 23h Day",
            utcTimeStart = "2026-03-29 22:00:00"
        )

        val springCandidates = workoutRepo.findSameDayRaceCandidates(
            date = LocalDate.of(2026, 3, 29),
            preferredSport = BSportType.RUN,
            zoneId = berlin
        )
        assertEquals(listOf(springStartId, springEndId), springCandidates.map { it.id })

        // DST Fall-Back day: 2026-10-25 in Europe/Berlin is 25h long
        // [2026-10-24 22:00:00 UTC, 2026-10-25 23:00:00 UTC)
        seedWorkout(
            baseFileName = "dst_fall_before",
            workoutName = "1s Before Fall Midnight",
            utcTimeStart = "2026-10-24 21:59:59"
        )
        val fallStartId = seedWorkout(
            baseFileName = "dst_fall_start",
            workoutName = "Exact Fall Midnight",
            utcTimeStart = "2026-10-24 22:00:00"
        )
        val fall25thHourId = seedWorkout(
            baseFileName = "dst_fall_25th_hour",
            workoutName = "25th Hour Late Night Run",
            utcTimeStart = "2026-10-25 22:30:00"
        )
        seedWorkout(
            baseFileName = "dst_fall_after",
            workoutName = "Next Day Midnight After 25h Day",
            utcTimeStart = "2026-10-25 23:00:00"
        )

        val fallCandidates = workoutRepo.findSameDayRaceCandidates(
            date = LocalDate.of(2026, 10, 25),
            preferredSport = BSportType.RUN,
            zoneId = berlin
        )
        assertEquals(listOf(fallStartId, fall25thHourId), fallCandidates.map { it.id })
    }

    @Test
    fun linkRaceResultToWorkout_syncsHistoricalWorkoutIntoAllWorkoutsAndPreventsRelink_tstRev026_2() = runBlocking {
        val berlin = ZoneId.of("Europe/Berlin")
        val historicId = seedWorkout(
            baseFileName = "2018-09-16_07-15-00",
            workoutName = "Running",
            utcTimeStart = "2018-09-16 07:15:00",
            sportType = BSportType.RUN,
            finished = true,
            race = false
        )
        assertTrue(workoutRepo.allWorkouts.value.isEmpty())

        val candidate = workoutRepo.findSameDayRaceCandidates(
            date = LocalDate.of(2018, 9, 16),
            preferredSport = BSportType.RUN,
            zoneId = berlin
        ).single()
        assertEquals(historicId, candidate.id)

        val updatedWorkout = applyLinkedRaceMetadataToWorkout(
            workout = candidate,
            eventName = "Berlin Marathon 2018",
            notes = "Fast negative split"
        )
        val linkedResult = RaceResult(
            id = -1L,
            workoutId = historicId,
            bSport = BSportType.RUN.name,
            sportId = candidate.sportId,
            raceDate = "2018-09-16 09:15:00",
            eventName = "Berlin Marathon 2018",
            distanceCategory = RaceDistanceCategory.CAT_MARATHON,
            officialDistanceM = 42_195.0,
            officialTimeMs = 11_100_000L,
            notes = "Fast negative split"
        )

        val savedId = workoutRepo.linkRaceResultToWorkout(updatedWorkout, linkedResult)
        assertTrue(savedId > 0L)

        // _allWorkouts must include the newly linked historical workout immediately
        val inMemory = workoutRepo.allWorkouts.value.firstOrNull { it.id == historicId }
        assertTrue("Linked historical workout must be synced into _allWorkouts", inMemory != null)
        assertTrue(inMemory!!.race)
        assertEquals("Berlin Marathon 2018", inMemory.workoutName)

        // Subsequent overlap queries must exclude the already-linked workout
        val remainingCandidates = workoutRepo.findSameDayRaceCandidates(
            date = LocalDate.of(2018, 9, 16),
            preferredSport = BSportType.RUN,
            zoneId = berlin
        )
        assertTrue(remainingCandidates.isEmpty())
    }
}
