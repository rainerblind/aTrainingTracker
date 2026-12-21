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
import com.atrainingtracker.trainingtracker.monetization.ProFeatureManager
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import com.atrainingtracker.trainingtracker.monetization.SupporterTierOverride
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Real-SQLite Robolectric verification suite for Pioneer cutoff evaluation
 * (`PIONEER_CUTOFF_TIMESTAMP = "2027-01-31 23:59:59"`), blank-timestamp SQL guards,
 * and `getEarliestWorkoutYear()` parity (REQ-SET-085, TST-SET-085.6, ATT-6291).
 */
// Linked test specs: TST-SET-085
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WorkoutSummariesDatabaseManagerPioneerTest {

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

    private fun insertSummary(timeStart: String?, suffix: String) {
        val cv = ContentValues().apply {
            put(WorkoutSummaries.WORKOUT_NAME, "Workout $suffix")
            put(WorkoutSummaries.FILE_BASE_NAME, "file_$suffix")
            put(WorkoutSummaries.B_SPORT, BSportType.BIKE.name)
            if (timeStart != null) {
                put(WorkoutSummaries.TIME_START, timeStart)
            } else {
                putNull(WorkoutSummaries.TIME_START)
            }
            put(WorkoutSummaries.FINISHED, 1)
        }
        manager.database.insertOrThrow(WorkoutSummaries.TABLE, null, cv)
    }

    @Test
    @Tst("TST-SET-085", "TST-SET-085.6")
    fun emptyDatabase_returnsFalseAndNullEarliestYear() {
        assertEquals("2027-01-31 23:59:59", WorkoutSummariesDatabaseManager.PIONEER_CUTOFF_TIMESTAMP)
        assertFalse(manager.hasPioneerEarlyAdopterWorkout())
        assertNull(manager.getEarliestWorkoutYear())
    }

    @Test
    @Tst("TST-SET-085", "TST-SET-085.6")
    fun cutoffBoundary_includesExactCutoffTimestampAndExcludesPostCutoff() {
        insertSummary("2027-02-01 00:00:00", "post")
        assertFalse(manager.hasPioneerEarlyAdopterWorkout())
        assertEquals(2027, manager.getEarliestWorkoutYear())

        insertSummary("2027-01-31 23:59:59", "exact")
        assertTrue(manager.hasPioneerEarlyAdopterWorkout())
        assertEquals(2027, manager.getEarliestWorkoutYear())
    }

    @Test
    @Tst("TST-SET-085", "TST-SET-085.6")
    fun blankAndWhitespaceTimestamps_neverGrantPioneerOrPoisonEarliestYear() {
        insertSummary("", "empty")
        insertSummary("   ", "spaces")
        insertSummary(null, "null_ts")

        assertFalse("Blank/whitespace TIME_START must not qualify as Pioneer", manager.hasPioneerEarlyAdopterWorkout())
        assertNull("Blank/whitespace TIME_START must not poison earliest year", manager.getEarliestWorkoutYear())

        // Adding a genuine historical workout alongside blank rows resolves authentic 2018 year
        insertSummary("2024-05-12 09:00:00", "y2024")
        insertSummary("2018-07-04 07:30:00", "y2018")

        assertTrue(manager.hasPioneerEarlyAdopterWorkout())
        assertEquals(2018, manager.getEarliestWorkoutYear())
    }

    @Test
    @Tst("TST-SET-085", "TST-SET-085.7")
    fun workoutRepository_firstPreCutoffWorkoutPersistsPermanentPioneerAndYear_TST_SET_085_7() {
        val app = context as Application
        val isPioneerFlow = MutableStateFlow(false)
        val pioneerYearFlow = MutableStateFlow<Int?>(null)
        val mockSettings = mockk<SettingsDataStore>(relaxed = true) {
            every { isPioneerEarlyAdopter } returns isPioneerFlow
            every { pioneerSinceYear } returns pioneerYearFlow
            every { supporterTierOverride } returns flowOf(SupporterTierOverride.AUTO)
            every { supporterTier } returns flowOf(SupporterTier.FREE)
            coEvery { setIsPioneerEarlyAdopter(true) } coAnswers { isPioneerFlow.value = true }
            coEvery { setPioneerSinceYear(2026) } coAnswers { pioneerYearFlow.value = 2026 }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val proManager = ProFeatureManager.createForTesting(
            context = app,
            settingsDataStore = mockSettings,
            workoutSummariesDatabaseManager = manager,
            coroutineScope = scope,
            isDebugBuild = false,
            ioDispatcher = Dispatchers.Unconfined,
            isOpenSourceBuild = false,
            nowMillisProvider = { 1801439999_000L }
        )
        ProFeatureManager.setInstanceForTesting(proManager)
        val repo = WorkoutRepository(app, ioDispatcher = Dispatchers.Unconfined, defaultDispatcher = Dispatchers.Unconfined)

        try {
            assertFalse(isPioneerFlow.value)
            assertNull(proManager.pioneerSinceYear.value)

            val workoutId = repo.insertImportedWorkout(
                fileBaseName = "2026-12-21_100000",
                workoutName = "First Ride",
                timeStart = "2026-12-21 10:00:00",
                sportId = 1L,
                bSportType = BSportType.BIKE,
                equipmentId = -1L,
                workoutNotes = null,
                goal = null,
                isCommute = false,
                source = "IMPORT",
                uploadToStrava = false
            )
            assertTrue(workoutId > 0L)
            assertTrue(isPioneerFlow.value)
            assertEquals(2026, proManager.pioneerSinceYear.value)
            coVerify(atLeast = 1) { mockSettings.setIsPioneerEarlyAdopter(true) }
            coVerify(atLeast = 1) { mockSettings.setPioneerSinceYear(2026) }
        } finally {
            scope.cancel()
            WorkoutRepository.resetForTesting(null)
            ProFeatureManager.setInstanceForTesting(null)
        }
    }
}
