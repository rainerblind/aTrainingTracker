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

package com.atrainingtracker.trainingtracker.database

import android.app.Application
import android.content.ContentValues
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/**
 * Real SQLite Robolectric tests for [WorkoutSummariesDatabaseManager.hasWorkoutOnDate]
 * verifying UTC `timeStart` conversion against local-midnight calendar boundaries and `finished = 1`
 * gating (`ATT-9798`, `REQ-UI-525.3`, `TST-UI-525.3`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WorkoutSummariesDateQueryTest {

    private lateinit var context: Context
    private lateinit var manager: WorkoutSummariesDatabaseManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        context.deleteDatabase(WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper.DB_NAME)
        manager = WorkoutSummariesDatabaseManager.getInstance(context)
    }

    @After
    fun tearDown() {
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        context.deleteDatabase(WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper.DB_NAME)
    }

    private fun insertSummaryRow(timeStartUtc: String, finished: Int?): Long {
        val cv = ContentValues().apply {
            put(WorkoutSummaries.WORKOUT_NAME, "Session $timeStartUtc")
            put(WorkoutSummaries.FILE_BASE_NAME, "file_$timeStartUtc")
            put(WorkoutSummaries.B_SPORT, BSportType.RUN.name)
            put(WorkoutSummaries.TIME_START, timeStartUtc)
            if (finished != null) {
                put(WorkoutSummaries.FINISHED, finished)
            }
        }
        return manager.database.insertOrThrow(WorkoutSummaries.TABLE, null, cv)
    }

    @Test
    fun hasWorkoutOnDate_respectsUtcToLocalMidnightBoundaries_TST_UI_525_3() {
        val berlin = ZoneId.of("Europe/Berlin") // UTC+1 in November
        val utc = ZoneId.of("UTC")
        val targetDay = LocalDate.of(2026, 11, 28)
        val priorDay = LocalDate.of(2026, 11, 27)

        assertFalse("Empty DB must return false", manager.hasWorkoutOnDate(targetDay, berlin))

        // 2026-11-27 22:59:59 UTC == 2026-11-27 23:59:59+01:00 (prior local day in Berlin)
        val latePriorId = insertSummaryRow("2026-11-27 22:59:59", finished = 1)
        assertTrue(latePriorId > 0)
        assertFalse("23:59:59 local yesterday must not match today", manager.hasWorkoutOnDate(targetDay, berlin))
        assertTrue("23:59:59 local yesterday must match yesterday", manager.hasWorkoutOnDate(priorDay, berlin))

        // 2026-11-27 23:30:00 UTC == 2026-11-28 00:30:00+01:00 (today in Berlin, yesterday in UTC!)
        val earlyTodayUtcId = insertSummaryRow("2026-11-27 23:30:00", finished = 1)
        assertTrue("00:30 local in Berlin must match 2026-11-28", manager.hasWorkoutOnDate(targetDay, berlin))
        assertFalse("23:30 UTC must not match 2026-11-28 in UTC", manager.hasWorkoutOnDate(targetDay, utc))

        // Deleting today's sole workout restores false
        manager.deleteWorkout(earlyTodayUtcId)
        assertFalse("Deleting today's sole workout must restore false", manager.hasWorkoutOnDate(targetDay, berlin))
    }

    @Test
    fun hasWorkoutOnDate_handlesNegativeUtcOffsetAndUnfinishedWorkouts_TST_UI_525_3() {
        val newYork = ZoneId.of("America/New_York") // UTC-5 in November
        val targetDay = LocalDate.of(2026, 11, 28)
        val priorDay = LocalDate.of(2026, 11, 27)

        // 2026-11-28 03:00:00 UTC == 2026-11-27 22:00:00-05:00 (still yesterday in New York)
        insertSummaryRow("2026-11-28 03:00:00", finished = 1)
        assertFalse("22:00-05:00 prior evening must not count as Nov 28 in New York", manager.hasWorkoutOnDate(targetDay, newYork))
        assertTrue("22:00-05:00 prior evening must count as Nov 27 in New York", manager.hasWorkoutOnDate(priorDay, newYork))

        // Unfinished workout (finished = 0 or NULL) on Nov 28 morning must not count until finalized
        val unfinishedId = insertSummaryRow("2026-11-28 12:00:00", finished = 0)
        insertSummaryRow("2026-11-28 12:30:00", finished = null)
        assertFalse("Unfinished workouts must not hide morning check", manager.hasWorkoutOnDate(targetDay, newYork))

        // Finalizing flips result to true
        manager.setWorkoutFinished(unfinishedId)
        assertTrue("Finalized workout on target local day must return true", manager.hasWorkoutOnDate(targetDay, newYork))
    }
}
