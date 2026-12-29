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

package com.atrainingtracker.trainingtracker.database.hrv

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.migration.DatabaseSchemaRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * TST-PER-042.1: Automated unit tests verifying WorkoutRrDatabaseManager CRUD,
 * batch insertion, indexed lookup, cascade deletion, and DatabaseSchemaRegistry registration.
 */
@RunWith(RobolectricTestRunner::class)
class WorkoutRrDatabaseManagerTest {

    private lateinit var context: Context
    private lateinit var dbManager: WorkoutRrDatabaseManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        WorkoutRrDatabaseManager.resetForTesting(null)
        dbManager = WorkoutRrDatabaseManager.getInstance(context)
        dbManager.deleteAll()
    }

    @After
    fun tearDown() {
        dbManager.deleteAll()
        WorkoutRrDatabaseManager.resetForTesting(null)
    }

    @Test
    fun databaseSchemaRegistry_referencesWorkoutRrDbVersionDirectly_Rule62() {
        val supportedVersion = DatabaseSchemaRegistry.getMaxSupportedVersion(WorkoutRrDbHelper.DB_NAME)
        assertNotNull("WorkoutRr.db must be registered in DatabaseSchemaRegistry", supportedVersion)
        assertEquals(
            "DatabaseSchemaRegistry must match WorkoutRrDbHelper.DB_VERSION directly (Rule 62)",
            WorkoutRrDbHelper.DB_VERSION,
            supportedVersion
        )

        assertTrue(DatabaseSchemaRegistry.isVersionSupported(WorkoutRrDbHelper.DB_NAME, 1))
        assertTrue(DatabaseSchemaRegistry.isVersionSupported(WorkoutRrDbHelper.DB_NAME, 2))
        assertFalse(DatabaseSchemaRegistry.isVersionSupported(WorkoutRrDbHelper.DB_NAME, 3))
    }

    @Test
    fun getMaxBeatIndex_returnsExpectedCounter() {
        val workoutId = 88L
        assertEquals(-1, dbManager.getMaxBeatIndex(workoutId))

        dbManager.insertIntervals(listOf(
            WorkoutRrInterval(workoutId = workoutId, beatIndex = 0, beatTimestampMs = 1000L, rrMs = 800f),
            WorkoutRrInterval(workoutId = workoutId, beatIndex = 5, beatTimestampMs = 5000L, rrMs = 820f),
            WorkoutRrInterval(workoutId = workoutId, beatIndex = 3, beatTimestampMs = 3000L, rrMs = 810f)
        ))

        assertEquals(5, dbManager.getMaxBeatIndex(workoutId))
    }

    @Test
    fun uniqueConstraint_replacesDuplicateOnConflict() {
        val workoutId = 99L
        dbManager.insertIntervals(listOf(
            WorkoutRrInterval(workoutId = workoutId, beatIndex = 0, beatTimestampMs = 1000L, rrMs = 800f),
            WorkoutRrInterval(workoutId = workoutId, beatIndex = 1, beatTimestampMs = 1800L, rrMs = 820f)
        ))

        // Re-insert beatIndex 1 with new rrMs (should replace, not crash with UNIQUE constraint)
        dbManager.insertIntervals(listOf(
            WorkoutRrInterval(workoutId = workoutId, beatIndex = 1, beatTimestampMs = 1850L, rrMs = 850f)
        ))

        val intervals = dbManager.getIntervalsForWorkout(workoutId)
        assertEquals(2, intervals.size)
        val updatedBeat = intervals.first { it.beatIndex == 1 }
        assertEquals(850f, updatedBeat.rrMs, 0.001f)
        assertEquals(1850L, updatedBeat.beatTimestampMs)
    }

    @Test
    fun batchInsertAndQuery_preservesMonotonicOrderAndFields() {
        val workoutId = 42L
        val intervals = listOf(
            WorkoutRrInterval(workoutId = workoutId, beatIndex = 0, beatTimestampMs = 1000L, rrMs = 800f, artifactFlag = 0, gapBeats = 0),
            WorkoutRrInterval(workoutId = workoutId, beatIndex = 1, beatTimestampMs = 1800L, rrMs = 820f, artifactFlag = 0, gapBeats = 0),
            WorkoutRrInterval(workoutId = workoutId, beatIndex = 2, beatTimestampMs = 2620L, rrMs = 790f, artifactFlag = 1, gapBeats = 0),
            WorkoutRrInterval(workoutId = workoutId, beatIndex = 3, beatTimestampMs = 4500L, rrMs = 810f, artifactFlag = 5, gapBeats = 1)
        )

        val inserted = dbManager.insertIntervals(intervals)
        assertEquals(4, inserted)

        assertTrue(dbManager.hasIntervalsForWorkout(workoutId))
        assertFalse(dbManager.hasIntervalsForWorkout(999L))

        val queried = dbManager.getIntervalsForWorkout(workoutId)
        assertEquals(4, queried.size)

        for (i in intervals.indices) {
            val expected = intervals[i]
            val actual = queried[i]
            assertEquals(expected.workoutId, actual.workoutId)
            assertEquals(expected.beatIndex, actual.beatIndex)
            assertEquals(expected.beatTimestampMs, actual.beatTimestampMs)
            assertEquals(expected.rrMs, actual.rrMs, 0.001f)
            assertEquals(expected.artifactFlag, actual.artifactFlag)
            assertEquals(expected.gapBeats, actual.gapBeats)
        }
    }

    @Test
    fun deleteWorkout_removesOnlyTargetWorkoutIntervals() {
        val w1 = 101L
        val w2 = 102L

        dbManager.insertIntervals(listOf(
            WorkoutRrInterval(workoutId = w1, beatIndex = 0, beatTimestampMs = 1000L, rrMs = 800f)
        ))
        dbManager.insertIntervals(listOf(
            WorkoutRrInterval(workoutId = w2, beatIndex = 0, beatTimestampMs = 2000L, rrMs = 850f)
        ))

        assertEquals(1, dbManager.getIntervalsForWorkout(w1).size)
        assertEquals(1, dbManager.getIntervalsForWorkout(w2).size)

        val deletedCount = dbManager.deleteWorkout(w1)
        assertEquals(1, deletedCount)

        assertEquals(0, dbManager.getIntervalsForWorkout(w1).size)
        assertEquals(1, dbManager.getIntervalsForWorkout(w2).size)
    }

    @Test
    fun emptyListInsert_returnsZeroWithoutError() {
        val inserted = dbManager.insertIntervals(emptyList())
        assertEquals(0, inserted)
    }

    @Test
    fun updateBeatQualityFlags_updatesTargetBeatsTransactionallyAndCountsModifiedRows_TST_HRV_048() {
        // REQ-HRV-048 (REQ-HRV-048.2) / TST-HRV-048 (TST-HRV-048.2)
        val workoutId = 303L
        dbManager.insertIntervals(
            listOf(
                WorkoutRrInterval(workoutId = workoutId, beatIndex = 0, beatTimestampMs = 1000L, rrMs = 385f, artifactFlag = 0, gapBeats = 0),
                WorkoutRrInterval(workoutId = workoutId, beatIndex = 1, beatTimestampMs = 1385L, rrMs = 275.39f, artifactFlag = 0, gapBeats = 0),
                WorkoutRrInterval(workoutId = workoutId, beatIndex = 2, beatTimestampMs = 2164L, rrMs = 779.30f, artifactFlag = 0, gapBeats = 0),
                WorkoutRrInterval(workoutId = workoutId, beatIndex = 3, beatTimestampMs = 2549L, rrMs = 386f, artifactFlag = 1, gapBeats = 1)
            )
        )

        assertEquals(0, dbManager.updateBeatQualityFlags(workoutId, emptyList()))

        val updatedCount = dbManager.updateBeatQualityFlags(
            workoutId,
            listOf(
                BeatQualityFlagUpdate(beatIndex = 1, artifactFlag = 2, gapBeats = 0),
                BeatQualityFlagUpdate(beatIndex = 2, artifactFlag = 4, gapBeats = 1),
                BeatQualityFlagUpdate(beatIndex = 3, artifactFlag = 0, gapBeats = 0),
                BeatQualityFlagUpdate(beatIndex = 999, artifactFlag = 5, gapBeats = 2) // non-existent row
            )
        )
        assertEquals("Only 3 existing rows should report modified", 3, updatedCount)

        val rows = dbManager.getIntervalsForWorkout(workoutId)
        assertEquals(4, rows.size)
        assertEquals(0, rows[0].artifactFlag)
        assertEquals(2, rows[1].artifactFlag)
        assertEquals(0, rows[1].gapBeats)
        assertEquals(275.39f, rows[1].rrMs, 0.001f)
        assertEquals(1385L, rows[1].beatTimestampMs)
        assertEquals(4, rows[2].artifactFlag)
        assertEquals(1, rows[2].gapBeats)
        assertEquals(0, rows[3].artifactFlag)
        assertEquals(0, rows[3].gapBeats)
    }

    @Test
    fun deleteIntervalsAfterTimestamp_prunesTailOnlyForTargetWorkout_tstWko041_3() {
        val targetId = 404L
        val otherId = 405L
        dbManager.insertIntervals(
            listOf(
                WorkoutRrInterval(workoutId = targetId, beatIndex = 0, beatTimestampMs = 1_000L, rrMs = 800f),
                WorkoutRrInterval(workoutId = targetId, beatIndex = 1, beatTimestampMs = 2_000L, rrMs = 810f),
                WorkoutRrInterval(workoutId = targetId, beatIndex = 2, beatTimestampMs = 3_000L, rrMs = 820f),
                WorkoutRrInterval(workoutId = targetId, beatIndex = 3, beatTimestampMs = 4_000L, rrMs = 830f),
                WorkoutRrInterval(workoutId = otherId, beatIndex = 0, beatTimestampMs = 5_000L, rrMs = 840f)
            )
        )

        val deleted = dbManager.deleteIntervalsAfterTimestamp(targetId, 2_000L)
        assertEquals(2, deleted)

        val remainingTarget = dbManager.getIntervalsForWorkout(targetId)
        assertEquals(listOf(1_000L, 2_000L), remainingTarget.map { it.beatTimestampMs })
        assertEquals(1, dbManager.getIntervalsForWorkout(otherId).size)
    }
}
