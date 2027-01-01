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
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseType
import com.atrainingtracker.trainingtracker.migration.DatabaseSchemaRegistry
import com.atrainingtracker.trainingtracker.migration.ImportEngine
import com.atrainingtracker.trainingtracker.repositories.WorkoutPauseRepository
import com.atrainingtracker.trainingtracker.repositories.WorkoutPauseStore
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Robolectric SQLite tests verifying `WorkoutSummaries.db` v34 -> v35 migration, `.attbackup`
 * incremental merge (`ImportEngine.copyWorkoutPauses`), `deleteWorkout` cascade, and `cropWorkout`
 * pause clamping + `-startSample.distanceTotalM` shift (`TST-WKO-042.1`, `ATT-9895`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WorkoutSummariesPauseMigrationTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        context.deleteDatabase(WorkoutSummariesDbHelper.DB_NAME)
    }

    @After
    fun tearDown() {
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        context.deleteDatabase(WorkoutSummariesDbHelper.DB_NAME)
    }

    @Test
    fun testDbVersion35_onUpgradeCreatesWorkoutPausesAndRegistryMatches_TST_WKO_042_1() {
        assertTrue("DB_VERSION must be >= 35", WorkoutSummariesDbHelper.DB_VERSION >= 35)
        assertEquals(
            WorkoutSummariesDbHelper.DB_VERSION,
            DatabaseSchemaRegistry.getMaxSupportedVersion(WorkoutSummariesDbHelper.DB_NAME)
        )

        val helper = WorkoutSummariesDbHelper(context)
        val db = SQLiteDatabase.create(null)
        try {
            helper.onCreate(db)
            db.execSQL("DROP INDEX IF EXISTS ${WorkoutPauseSchema.INDEX_WORKOUT_START}")
            db.execSQL("DROP TABLE IF EXISTS ${WorkoutPauseSchema.TABLE}")

            helper.onUpgrade(db, 34, 35)

            val hasTable = db.rawQuery(
                "SELECT 1 FROM sqlite_master WHERE type='table' AND name=?",
                arrayOf(WorkoutPauseSchema.TABLE)
            ).use { it.moveToFirst() }
            val hasIndex = db.rawQuery(
                "SELECT 1 FROM sqlite_master WHERE type='index' AND name=?",
                arrayOf(WorkoutPauseSchema.INDEX_WORKOUT_START)
            ).use { it.moveToFirst() }
            assertTrue("workout_pauses table must exist after v34->v35 upgrade", hasTable)
            assertTrue("idx_workout_pauses_workout_start index must exist after upgrade", hasIndex)
        } finally {
            db.close()
        }
    }

    @Test
    fun testDeleteWorkout_cascadesWorkoutPausesRows_TST_WKO_042_1() {
        val manager = WorkoutSummariesDatabaseManager.getInstance(context)
        val db = manager.database
        val workoutId = db.insert(
            WorkoutSummaries.TABLE,
            null,
            ContentValues().apply {
                put(WorkoutSummaries.FILE_BASE_NAME, "2026-11-30_040000")
                put(WorkoutSummaries.FINISHED, 1)
            }
        )
        val store = WorkoutPauseStore { manager }
        val pauseId = store.insertOpenPause(workoutId, WorkoutPauseType.AUTO, 10_000L, 48.77, 9.18, 250.0)
        assertTrue(store.closePause(pauseId, 10_000L, 40_000L))
        assertEquals(1, store.getClosedPausesForWorkout(workoutId).size)

        manager.deleteWorkout(workoutId)

        assertTrue(store.getClosedPausesForWorkout(workoutId).isEmpty())
    }

    @Test
    fun testPruneOrClampPausesToWindow_shiftsDistanceAndDropsSubSecondStubs_TST_WKO_042_1() {
        val manager = WorkoutSummariesDatabaseManager.getInstance(context)
        val store = WorkoutPauseStore { manager }
        val workoutId = 101L
        // Pause 1: completely before cropped start -> deleted
        val p1 = store.insertOpenPause(workoutId, WorkoutPauseType.AUTO, 1_000L, 48.77, 9.18, 50.0)
        store.closePause(p1, 1_000L, 5_000L)
        // Pause 2: overlaps start boundary by 500ms (< 1s stub) -> deleted
        val p2 = store.insertOpenPause(workoutId, WorkoutPauseType.MANUAL, 8_000L, 48.77, 9.18, 90.0)
        store.closePause(p2, 8_000L, 10_500L)
        // Pause 3: inside retained window [10_000, 100_000] -> kept with distance shifted by -100m
        val p3 = store.insertOpenPause(workoutId, WorkoutPauseType.AUTO, 30_000L, 48.78, 9.19, 350.0)
        store.closePause(p3, 30_000L, 55_000L)
        // Pause 4: overlaps tail boundary -> clamped to [90_000, 100_000] (10s) and shifted
        val p4 = store.insertOpenPause(workoutId, WorkoutPauseType.MANUAL, 90_000L, 48.79, 9.20, 900.0)
        store.closePause(p4, 90_000L, 120_000L)
        // Pause 5: completely after tail -> deleted
        val p5 = store.insertOpenPause(workoutId, WorkoutPauseType.AUTO, 130_000L, 48.80, 9.21, 1200.0)
        store.closePause(p5, 130_000L, 150_000L)

        store.pruneOrClampPausesToWindow(
            workoutId = workoutId,
            retainedStartMs = 10_000L,
            retainedEndMs = 100_000L,
            distanceShiftM = 100.0
        )

        val remaining = store.getClosedPausesForWorkout(workoutId)
        assertEquals(2, remaining.size)
        assertEquals(25L, remaining[0].durationSec)
        assertEquals(250.0, remaining[0].distanceM!!, 1e-6)
        assertEquals(10L, remaining[1].durationSec)
        assertEquals(100_000L, remaining[1].endTimeMs)
        assertEquals(800.0, remaining[1].distanceM!!, 1e-6)
    }

    @Test
    fun testImportEngineCopyWorkoutPauses_copiesRemappedV35AndSkipsLegacyV34_TST_WKO_042_1() {
        val helper = WorkoutSummariesDbHelper(context)
        val srcV35 = SQLiteDatabase.create(null)
        val srcV34 = SQLiteDatabase.create(null)
        val target = SQLiteDatabase.create(null)
        try {
            helper.onCreate(srcV35)
            helper.onCreate(srcV34)
            srcV34.execSQL("DROP TABLE IF EXISTS ${WorkoutPauseSchema.TABLE}")
            helper.onCreate(target)

            insertSampleAutoPause(srcV35, workoutId = 77L)
            IncrementalBackupImportStore.copyWorkoutPauses(srcV34, target, oldId = 77L, newId = 500L)
            IncrementalBackupImportStore.copyWorkoutPauses(srcV35, target, oldId = 77L, newId = 501L)

            val where = "${WorkoutPauseSchema.WORKOUT_ID} = ?"
            target.query(WorkoutPauseSchema.TABLE, null, where, arrayOf("501"), null, null, null).use { cursor ->
                assertEquals(1, cursor.count)
                assertTrue(cursor.moveToFirst())
                assertEquals("AUTO", cursor.getString(cursor.getColumnIndexOrThrow(WorkoutPauseSchema.PAUSE_TYPE)))
                assertEquals(45L, cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutPauseSchema.DURATION_SEC)))
                val distCol = cursor.getColumnIndexOrThrow(WorkoutPauseSchema.DISTANCE_M)
                assertEquals(1234.5, cursor.getDouble(distCol), 1e-6)
            }
            target.query(WorkoutPauseSchema.TABLE, null, where, arrayOf("500"), null, null, null).use { cursor ->
                assertEquals(0, cursor.count)
            }
        } finally {
            srcV35.close()
            srcV34.close()
            target.close()
        }
    }

    private fun insertSampleAutoPause(db: SQLiteDatabase, workoutId: Long) {
        db.insert(
            WorkoutPauseSchema.TABLE,
            null,
            ContentValues().apply {
                put(WorkoutPauseSchema.WORKOUT_ID, workoutId)
                put(WorkoutPauseSchema.PAUSE_TYPE, WorkoutPauseType.AUTO.name)
                put(WorkoutPauseSchema.START_TIME_MS, 50_000L)
                put(WorkoutPauseSchema.END_TIME_MS, 95_000L)
                put(WorkoutPauseSchema.DURATION_SEC, 45L)
                put(WorkoutPauseSchema.LATITUDE, 48.7758)
                put(WorkoutPauseSchema.LONGITUDE, 9.1829)
                put(WorkoutPauseSchema.DISTANCE_M, 1234.5)
            }
        )
    }

    @Test
    fun testWorkoutPauseStore_nullIslandSanitizedToNullOnInsert_TST_WKO_042_1() {
        val manager = WorkoutSummariesDatabaseManager.getInstance(context)
        val store = WorkoutPauseStore { manager }
        val pauseId = store.insertOpenPause(202L, WorkoutPauseType.MANUAL, 1_000L, 0.0, 0.0, 10.0)
        store.closePause(pauseId, 1_000L, 15_000L)

        val rows = store.getClosedPausesForWorkout(202L)
        assertEquals(1, rows.size)
        assertNull(rows[0].latitude)
        assertNull(rows[0].longitude)
    }

    @Test
    fun testUnfinishedFinalizationPaths_closeOpenWorkoutPausesRows_TST_WKO_042_1() = runBlocking {
        WorkoutRepository.resetForTesting()
        WorkoutPauseRepository.setInstanceForTesting(null)
        val app = context as Application
        val manager = WorkoutSummariesDatabaseManager.getInstance(context)
        val store = WorkoutPauseStore { manager }
        val repo = WorkoutRepository.getInstance(app)
        val pauseRepo = WorkoutPauseRepository.getInstance(app)

        val w1 = insertUnfinishedSummary(manager.database, "unfinished_discard_path")
        val w2 = insertUnfinishedSummary(manager.database, "unfinished_mark_finished_path")
        store.insertOpenPause(w1, WorkoutPauseType.AUTO, 100_000L, 48.77, 9.18, 500.0)
        store.insertOpenPause(w2, WorkoutPauseType.MANUAL, 200_000L, 48.78, 9.19, 900.0)

        // 1. markWorkoutFinished(w2) must close w2's open pause before marking finished
        val finalizedEvent = async(start = CoroutineStart.UNDISPATCHED) {
            withTimeout(5_000L) { repo.workoutMutationEvents.first() }
        }
        repo.markWorkoutFinished(w2)
        finalizedEvent.await()
        val w2Pauses = pauseRepo.getPausesForWorkout(w2).pauses
        assertEquals(1, w2Pauses.size)
        assertEquals(WorkoutPauseType.MANUAL, w2Pauses[0].pauseType)

        // 2. discardOrFinishUnfinishedWorkout() must close w1's open pause too
        repo.discardOrFinishUnfinishedWorkout()
        val w1Pauses = pauseRepo.getPausesForWorkout(w1).pauses
        assertEquals(1, w1Pauses.size)
        assertEquals(WorkoutPauseType.AUTO, w1Pauses[0].pauseType)
        WorkoutRepository.resetForTesting()
        WorkoutPauseRepository.setInstanceForTesting(null)
    }

    private fun insertUnfinishedSummary(db: SQLiteDatabase, baseName: String): Long = db.insertOrThrow(
        WorkoutSummaries.TABLE,
        null,
        ContentValues().apply {
            put(WorkoutSummaries.WORKOUT_NAME, baseName)
            put(WorkoutSummaries.FILE_BASE_NAME, baseName)
            put(WorkoutSummaries.TIME_START, "2026-11-30 07:00:00")
            put(WorkoutSummaries.FINISHED, 0)
        }
    )
}
