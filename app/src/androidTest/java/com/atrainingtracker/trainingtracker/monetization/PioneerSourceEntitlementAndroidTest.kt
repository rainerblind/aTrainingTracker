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

package com.atrainingtracker.trainingtracker.monetization

import android.app.Application
import android.content.ContentValues
import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.LapsDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSource
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.migration.BackupManager
import com.atrainingtracker.trainingtracker.migration.ImportEngine
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Instrumented Android SQLite & `.attbackup` verification suite (`Rule 3.3` `G52-04`) confirming
 * `COALESCE(NULLIF(TRIM(source), ''), 'TRACKED') = 'TRACKED'` Pioneer filtering, import decoupling,
 * legacy `NULL`/blank `SOURCE` tolerance, and `.attbackup` incremental merge on real Android runtime
 * SQLite (REQ-SET-085.2, .5, .10, .14; TST-SET-085.9; ATT-11052).
 */
// Linked test specs: TST-SET-085
@RunWith(AndroidJUnit4::class)
class PioneerSourceEntitlementAndroidTest {

    private lateinit var context: Context
    private lateinit var manager: WorkoutSummariesDatabaseManager

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
        resetDatabases()
        manager = WorkoutSummariesDatabaseManager.getInstance(context)
    }

    @After
    fun tearDown() {
        WorkoutRepository.resetForTesting(null)
        ProFeatureManager.setInstanceForTesting(null)
        resetDatabases()
    }

    private fun resetDatabases() {
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        LapsDatabaseManager.resetForTesting(null)
        context.deleteDatabase(WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper.DB_NAME)
        context.deleteDatabase(WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.DB_NAME)
        context.deleteDatabase(LapsDatabaseManager.LapsDbHelper.DB_NAME)
    }

    private fun insertRow(timeStart: String, suffix: String, source: String?) {
        val cv = ContentValues().apply {
            put(WorkoutSummaries.WORKOUT_NAME, "AndroidTest $suffix")
            put(WorkoutSummaries.FILE_BASE_NAME, "android_pioneer_$suffix")
            put(WorkoutSummaries.B_SPORT, BSportType.BIKE.name)
            put(WorkoutSummaries.SPORT_ID, 1L)
            put(WorkoutSummaries.EQUIPMENT_ID, -1L)
            put(WorkoutSummaries.TIME_START, timeStart)
            if (source != null) {
                put(WorkoutSummaries.SOURCE, source)
            } else {
                putNull(WorkoutSummaries.SOURCE)
            }
            put(WorkoutSummaries.FINISHED, 1)
        }
        manager.database.insertOrThrow(WorkoutSummaries.TABLE, null, cv)
    }

    @Test
    @Tst("TST-SET-085", "TST-SET-085.9")
    fun androidSqlite_filtersImportedSourcesAndHonorsTrackedAndLegacyNullBlank_TST_SET_085_9() {
        val repo = WorkoutRepository.getInstance(context as Application)

        // 1. Historical imported FIT / TCX / GPX rows via WorkoutRepository.insertImportedWorkout
        assertTrue(
            repo.insertImportedWorkout(
                fileBaseName = "2016-04-01_090000_fit",
                workoutName = "Imported FIT",
                timeStart = "2016-04-01 09:00:00",
                sportId = 1L,
                bSportType = BSportType.BIKE,
                equipmentId = -1L,
                workoutNotes = null,
                goal = null,
                isCommute = false,
                source = WorkoutSource.FIT.name,
                uploadToStrava = false
            ) > 0L
        )
        insertRow("2018-05-01 09:00:00", "tcx", WorkoutSource.TCX.name)
        insertRow("2019-06-01 09:00:00", "gpx", WorkoutSource.GPX.name)

        assertFalse(manager.hasPioneerEarlyAdopterWorkout())
        assertNull(manager.getEarliestWorkoutYear())

        // 2. Native TRACKED row in 2023 qualifies with year 2023 (not 2016 FIT)
        insertRow("2023-07-01 09:00:00", "tracked_2023", WorkoutSource.TRACKED.name)
        assertTrue(manager.hasPioneerEarlyAdopterWorkout())
        assertEquals(2023, manager.getEarliestWorkoutYear())

        // 3. Legacy NULL and blank SOURCE rows remain eligible on real Android SQLite
        manager.database.delete(WorkoutSummaries.TABLE, null, null)
        insertRow("2020-08-01 09:00:00", "blank_src", "  ")
        assertTrue(manager.hasPioneerEarlyAdopterWorkout())
        assertEquals(2020, manager.getEarliestWorkoutYear())

        insertRow("2017-02-01 09:00:00", "null_src", null)
        assertTrue(manager.hasPioneerEarlyAdopterWorkout())
        assertEquals(2017, manager.getEarliestWorkoutYear())
    }

    @Test
    @Tst("TST-SET-085", "TST-SET-085.9")
    fun androidAttbackupIncrementalImport_distinguishesFitOnlyFromTrackedAndLegacyRows_TST_SET_085_9() {
        WorkoutSamplesDatabaseManager.getInstance(context).database
        LapsDatabaseManager.getInstance(context).database
        SportTypeDatabaseManager.getInstance(context).database
        EquipmentDbHelper(context).writableDatabase.close()

        // Create FIT-only backup archive
        insertRow("2020-05-01 08:00:00", "fit_backup", WorkoutSource.FIT.name)
        val fitArchive = File(context.cacheDir, "android_fit_only.attbackup")
        BackupManager.createBackup(context)!!.copyTo(fitArchive, overwrite = true)

        // Create TRACKED + legacy NULL backup archive
        manager.database.delete(WorkoutSummaries.TABLE, null, null)
        insertRow("2021-05-01 08:00:00", "tracked_backup", WorkoutSource.TRACKED.name)
        insertRow("2019-05-01 08:00:00", "legacy_backup", null)
        val nativeArchive = File(context.cacheDir, "android_native.attbackup")
        BackupManager.createBackup(context)!!.copyTo(nativeArchive, overwrite = true)

        try {
            // Reset to clean post-cutoff DB
            manager.database.delete(WorkoutSummaries.TABLE, null, null)

            // 1. FIT-only incremental .attbackup import does not unlock Pioneer
            val fitImported = ImportEngine.performIncrementalImport(
                context = context,
                backupFile = fitArchive,
                sportTypeMapping = emptyMap(),
                equipmentMapping = emptyMap()
            )
            assertEquals(1, fitImported)
            assertFalse(manager.hasPioneerEarlyAdopterWorkout())
            assertNull(manager.getEarliestWorkoutYear())

            // 2. Native TRACKED + legacy NULL incremental .attbackup import qualifies with earliest native year 2019
            val nativeImported = ImportEngine.performIncrementalImport(
                context = context,
                backupFile = nativeArchive,
                sportTypeMapping = emptyMap(),
                equipmentMapping = emptyMap()
            )
            assertEquals(2, nativeImported)
            assertTrue(manager.hasPioneerEarlyAdopterWorkout())
            assertEquals(2019, manager.getEarliestWorkoutYear())
        } finally {
            fitArchive.delete()
            nativeArchive.delete()
        }
    }
}
