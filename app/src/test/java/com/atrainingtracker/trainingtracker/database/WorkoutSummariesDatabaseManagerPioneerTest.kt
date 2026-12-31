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
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.migration.BackupManager
import com.atrainingtracker.trainingtracker.migration.ImportEngine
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
import io.mockk.spyk
import io.mockk.verify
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
import java.io.File

/**
 * Real-SQLite Robolectric verification suite for Pioneer cutoff evaluation
 * (`PIONEER_CUTOFF_TIMESTAMP = "2027-01-31 23:59:59"`), blank-timestamp SQL guards,
 * native `TRACKED`-only `SOURCE` filtering, import path decoupling, legacy pre-v24 `NULL`/blank
 * `SOURCE` compatibility, and `.attbackup` incremental merge reconciliation
 * (REQ-SET-085, TST-SET-085.6, TST-SET-085.7, TST-SET-085.9, ATT-6291, ATT-10826, ATT-11052).
 */
// Linked test specs: TST-SET-085
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WorkoutSummariesDatabaseManagerPioneerTest {

    companion object {
        private const val BEFORE_CUTOFF_MILLIS = 1801439999_000L
        private const val AFTER_CUTOFF_MILLIS = 1801440000_000L
    }

    private lateinit var context: Context
    private lateinit var manager: WorkoutSummariesDatabaseManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        resetAllDatabases()
        manager = WorkoutSummariesDatabaseManager.getInstance(context)
    }

    @After
    fun tearDown() {
        WorkoutRepository.resetForTesting(null)
        ProFeatureManager.setInstanceForTesting(null)
        resetAllDatabases()
    }

    private fun resetAllDatabases() {
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        LapsDatabaseManager.resetForTesting(null)
        context.deleteDatabase(WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper.DB_NAME)
        context.deleteDatabase(WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.DB_NAME)
        context.deleteDatabase(LapsDatabaseManager.LapsDbHelper.DB_NAME)
    }

    private fun insertSummary(
        timeStart: String?,
        suffix: String,
        source: String? = WorkoutSource.TRACKED.name,
        omitSourceColumn: Boolean = false
    ): Long {
        val cv = ContentValues().apply {
            put(WorkoutSummaries.WORKOUT_NAME, "Workout $suffix")
            put(WorkoutSummaries.FILE_BASE_NAME, "file_$suffix")
            put(WorkoutSummaries.B_SPORT, BSportType.BIKE.name)
            put(WorkoutSummaries.SPORT_ID, 1L)
            put(WorkoutSummaries.EQUIPMENT_ID, -1L)
            if (timeStart != null) {
                put(WorkoutSummaries.TIME_START, timeStart)
            } else {
                putNull(WorkoutSummaries.TIME_START)
            }
            if (!omitSourceColumn) {
                if (source != null) {
                    put(WorkoutSummaries.SOURCE, source)
                } else {
                    putNull(WorkoutSummaries.SOURCE)
                }
            }
            put(WorkoutSummaries.FINISHED, 1)
        }
        return manager.database.insertOrThrow(WorkoutSummaries.TABLE, null, cv)
    }

    private fun createMockSettings(
        isPioneerFlow: MutableStateFlow<Boolean>,
        pioneerYearFlow: MutableStateFlow<Int?>
    ): SettingsDataStore = mockk(relaxed = true) {
        every { isPioneerEarlyAdopter } returns isPioneerFlow
        every { pioneerSinceYear } returns pioneerYearFlow
        every { supporterTierOverride } returns flowOf(SupporterTierOverride.AUTO)
        every { supporterTier } returns flowOf(SupporterTier.FREE)
        coEvery { setIsPioneerEarlyAdopter(true) } coAnswers { isPioneerFlow.value = true }
        coEvery { setPioneerSinceYear(any()) } coAnswers { pioneerYearFlow.value = firstArg() }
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
    @Tst("TST-SET-085", "TST-SET-085.9")
    fun importedSourcesExcludedFromCutoffAndEarliestYear_TST_SET_085_9() {
        insertSummary("2015-03-10 08:00:00", "fit_2015", source = WorkoutSource.FIT.name)
        insertSummary("2018-06-12 09:00:00", "tcx_2018", source = WorkoutSource.TCX.name)
        insertSummary("2020-09-14 10:00:00", "gpx_2020", source = WorkoutSource.GPX.name)
        insertSummary("2023-11-01 11:00:00", "import_2023", source = "IMPORT")
        insertSummary("2026-01-15 12:00:00", "strava_2026", source = "STRAVA")

        assertFalse(
            "Imported FIT/TCX/GPX/Strava workouts must NOT qualify as Pioneer",
            manager.hasPioneerEarlyAdopterWorkout()
        )
        assertNull(
            "Import-only database must return null earliest Pioneer year",
            manager.getEarliestWorkoutYear()
        )

        // Adding a genuine 2022 TRACKED workout qualifies and resolves 2022 (ignoring the 2015 FIT import)
        insertSummary("2022-05-20 07:30:00", "tracked_2022", source = WorkoutSource.TRACKED.name)
        assertTrue(manager.hasPioneerEarlyAdopterWorkout())
        assertEquals(2022, manager.getEarliestWorkoutYear())
    }

    @Test
    @Tst("TST-SET-085", "TST-SET-085.9")
    fun legacyNullAndBlankSourceRowsRemainEligible_TST_SET_085_9() {
        // 1. Explicit NULL source (legacy pre-v24 / unmigrated row)
        insertSummary("2019-04-01 08:00:00", "null_src", source = null)
        assertTrue(manager.hasPioneerEarlyAdopterWorkout())
        assertEquals(2019, manager.getEarliestWorkoutYear())

        // 2. Empty string source
        manager.database.delete(WorkoutSummaries.TABLE, null, null)
        insertSummary("2020-05-02 08:00:00", "empty_src", source = "")
        assertTrue(manager.hasPioneerEarlyAdopterWorkout())
        assertEquals(2020, manager.getEarliestWorkoutYear())

        // 3. Whitespace-only source
        manager.database.delete(WorkoutSummaries.TABLE, null, null)
        insertSummary("2021-06-03 08:00:00", "ws_src", source = "   ")
        assertTrue(manager.hasPioneerEarlyAdopterWorkout())
        assertEquals(2021, manager.getEarliestWorkoutYear())

        // 4. Omitted source column (SQLite DEFAULT 'TRACKED')
        manager.database.delete(WorkoutSummaries.TABLE, null, null)
        insertSummary("2024-07-04 08:00:00", "default_src", omitSourceColumn = true)
        assertTrue(manager.hasPioneerEarlyAdopterWorkout())
        assertEquals(2024, manager.getEarliestWorkoutYear())

        // 5. Simulated pre-v24 table upgraded via WorkoutSummariesMigrationHelper (adds source DEFAULT 'TRACKED')
        val legacyDb = SQLiteDatabase.create(null)
        try {
            legacyDb.execSQL(
                "CREATE TABLE ${WorkoutSummaries.TABLE} (" +
                    "${WorkoutSummaries.C_ID} INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "${WorkoutSummaries.FILE_BASE_NAME} text, " +
                    "${WorkoutSummaries.CLUSTER_ID} int DEFAULT -1, " +
                    "${WorkoutSummaries.TIME_START} DATETIME DEFAULT CURRENT_TIMESTAMP)"
            )
            legacyDb.execSQL(WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper.CREATE_TABLE_EXTREMA_VALUES)
            legacyDb.execSQL(WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper.CREATE_TABLE_ACCUMULATED_SENSORS)
            legacyDb.execSQL(
                "INSERT INTO ${WorkoutSummaries.TABLE} (${WorkoutSummaries.FILE_BASE_NAME}, ${WorkoutSummaries.TIME_START}) " +
                    "VALUES ('legacy_2017', '2017-08-09 10:00:00')"
            )
            WorkoutSummariesMigrationHelper.upgrade(legacyDb, 23)
            val prevDb = manager.database
            manager.setDatabaseForTesting(legacyDb)
            try {
                assertTrue(manager.hasPioneerEarlyAdopterWorkout())
                assertEquals(2017, manager.getEarliestWorkoutYear())
            } finally {
                manager.setDatabaseForTesting(prevDb)
            }
        } finally {
            legacyDb.close()
        }
    }

    @Test
    @Tst("TST-SET-085", "TST-SET-085.7")
    fun workoutRepository_firstPreCutoffWorkoutPersistsPermanentPioneerAndYear_TST_SET_085_7() {
        val app = context as Application
        val isPioneerFlow = MutableStateFlow(false)
        val pioneerYearFlow = MutableStateFlow<Int?>(null)
        val mockSettings = createMockSettings(isPioneerFlow, pioneerYearFlow)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val proManager = ProFeatureManager.createForTesting(
            context = app,
            settingsDataStore = mockSettings,
            workoutSummariesDatabaseManager = manager,
            coroutineScope = scope,
            isDebugBuild = false,
            ioDispatcher = Dispatchers.Unconfined,
            isOpenSourceBuild = false,
            nowMillisProvider = { BEFORE_CUTOFF_MILLIS }
        )
        ProFeatureManager.setInstanceForTesting(proManager)
        val repo = WorkoutRepository(app, ioDispatcher = Dispatchers.Unconfined, defaultDispatcher = Dispatchers.Unconfined)

        try {
            assertFalse(isPioneerFlow.value)
            assertNull(proManager.pioneerSinceYear.value)

            // Native TRACKED workout via createNewTrackedWorkout + deterministic pre-cutoff TIME_START + markWorkoutFinishedBlocking
            val workoutId = repo.createNewTrackedWorkout(
                baseFileName = "2026-12-21_100000",
                sportTypeId = 1L,
                bSportType = BSportType.BIKE,
                isTrainer = false
            )
            assertTrue(workoutId > 0L)
            val tsFix = ContentValues().apply {
                put(WorkoutSummaries.TIME_START, "2026-12-21 10:00:00")
            }
            repo.updateWorkoutSummary(workoutId, tsFix)
            assertTrue(repo.markWorkoutFinishedBlocking(workoutId))

            assertTrue(isPioneerFlow.value)
            assertEquals(2026, proManager.pioneerSinceYear.value)
            assertTrue(proManager.isPermanentPioneer.value)
            coVerify(atLeast = 1) { mockSettings.setIsPioneerEarlyAdopter(true) }
            coVerify(atLeast = 1) { mockSettings.setPioneerSinceYear(2026) }
        } finally {
            scope.cancel()
        }
    }

    @Test
    @Tst("TST-SET-085", "TST-SET-085.9")
    fun postCutoffHistoricalImport_doesNotUnlockPioneerOrNotify_TST_SET_085_9() {
        val app = context as Application
        val isPioneerFlow = MutableStateFlow(false)
        val pioneerYearFlow = MutableStateFlow<Int?>(null)
        val mockSettings = createMockSettings(isPioneerFlow, pioneerYearFlow)
        val dbSpy = spyk(manager)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val proManager = ProFeatureManager.createForTesting(
            context = app,
            settingsDataStore = mockSettings,
            workoutSummariesDatabaseManager = dbSpy,
            coroutineScope = scope,
            isDebugBuild = false,
            ioDispatcher = Dispatchers.Unconfined,
            isOpenSourceBuild = false,
            nowMillisProvider = { AFTER_CUTOFF_MILLIS }
        )
        ProFeatureManager.setInstanceForTesting(proManager)
        val repo = WorkoutRepository(app, ioDispatcher = Dispatchers.Unconfined, defaultDispatcher = Dispatchers.Unconfined)

        try {
            // Initial boot check ran once on empty DB -> FREE
            verify(exactly = 1) { dbSpy.hasPioneerEarlyAdopterWorkout() }
            assertEquals(SupporterTier.FREE, proManager.effectiveTier.value)
            assertFalse(isPioneerFlow.value)

            // Import historical FIT, TCX, GPX, and Strava workouts dated <= 2027-01-31 23:59:59
            listOf(WorkoutSource.FIT.name, WorkoutSource.TCX.name, WorkoutSource.GPX.name, "STRAVA").forEachIndexed { i, src ->
                val id = repo.insertImportedWorkout(
                    fileBaseName = "2024-06-0${i + 1}_090000_$src",
                    workoutName = "Imported $src",
                    timeStart = "2024-06-0${i + 1} 09:00:00",
                    sportId = 1L,
                    bSportType = BSportType.BIKE,
                    equipmentId = -1L,
                    workoutNotes = null,
                    goal = null,
                    isCommute = false,
                    source = src,
                    uploadToStrava = false
                )
                assertTrue(id > 0L)
            }

            // Direct insertWorkoutSummary with explicit non-TRACKED source must also not notify
            val directFitCv = ContentValues().apply {
                put(WorkoutSummaries.FILE_BASE_NAME, "2023-05-01_080000_direct_fit")
                put(WorkoutSummaries.WORKOUT_NAME, "Direct FIT")
                put(WorkoutSummaries.TIME_START, "2023-05-01 08:00:00")
                put(WorkoutSummaries.B_SPORT, BSportType.RUN.name)
                put(WorkoutSummaries.SOURCE, WorkoutSource.FIT.name)
                put(WorkoutSummaries.FINISHED, 1)
            }
            assertTrue(repo.insertWorkoutSummary(directFitCv) > 0L)

            // Zero additional notifyWorkoutPersisted triggers occurred from imports
            verify(exactly = 1) { dbSpy.hasPioneerEarlyAdopterWorkout() }

            // Even after explicit re-evaluation (e.g. next cold boot), Pioneer stays false and tier stays FREE
            proManager.checkAndPersistPioneerEligibility()
            assertFalse(manager.hasPioneerEarlyAdopterWorkout())
            assertNull(manager.getEarliestWorkoutYear())
            assertFalse(isPioneerFlow.value)
            assertNull(proManager.pioneerSinceYear.value)
            assertEquals(SupporterTier.FREE, proManager.effectiveTier.value)
            coVerify(exactly = 0) { mockSettings.setIsPioneerEarlyAdopter(true) }
            coVerify(exactly = 0) { mockSettings.setPioneerSinceYear(any()) }
        } finally {
            scope.cancel()
        }
    }

    @Test
    @Tst("TST-SET-085", "TST-SET-085.9")
    fun preCutoffImportKeepsTemporaryPioneerUntilNativeTrackedWorkout_TST_SET_085_9() {
        val app = context as Application
        val isPioneerFlow = MutableStateFlow(false)
        val pioneerYearFlow = MutableStateFlow<Int?>(null)
        val mockSettings = createMockSettings(isPioneerFlow, pioneerYearFlow)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val proManager = ProFeatureManager.createForTesting(
            context = app,
            settingsDataStore = mockSettings,
            workoutSummariesDatabaseManager = manager,
            coroutineScope = scope,
            isDebugBuild = false,
            ioDispatcher = Dispatchers.Unconfined,
            isOpenSourceBuild = false,
            nowMillisProvider = { BEFORE_CUTOFF_MILLIS }
        )
        ProFeatureManager.setInstanceForTesting(proManager)
        val repo = WorkoutRepository(app, ioDispatcher = Dispatchers.Unconfined, defaultDispatcher = Dispatchers.Unconfined)

        try {
            // 1. Pre-cutoff historical FIT import from 2020 must keep temporary Pioneer without persisting permanent status
            val importedId = repo.insertImportedWorkout(
                fileBaseName = "2020-05-01_090000_fit",
                workoutName = "Old Garmin Ride",
                timeStart = "2020-05-01 09:00:00",
                sportId = 1L,
                bSportType = BSportType.BIKE,
                equipmentId = -1L,
                workoutNotes = null,
                goal = null,
                isCommute = false,
                source = WorkoutSource.FIT.name,
                uploadToStrava = false
            )
            assertTrue(importedId > 0L)
            proManager.checkAndPersistPioneerEligibility()

            assertTrue("Temporary pre-cutoff Pioneer must remain active", proManager.isPioneerActive.value)
            assertEquals(false, proManager.hydratedIsPermanentPioneer.value)
            assertFalse(proManager.isPermanentPioneer.value)
            assertFalse(isPioneerFlow.value)
            assertNull(proManager.pioneerSinceYear.value)
            coVerify(exactly = 0) { mockSettings.setIsPioneerEarlyAdopter(true) }

            // 2. Native TRACKED workout with deterministic 2026 timestamp persists permanent Pioneer & year 2026 (not 2020!)
            val nativeCv = ContentValues().apply {
                put(WorkoutSummaries.FILE_BASE_NAME, "2026-12-21_100000_native")
                put(WorkoutSummaries.WORKOUT_NAME, "Native Ride")
                put(WorkoutSummaries.TIME_START, "2026-12-21 10:00:00")
                put(WorkoutSummaries.SPORT_ID, 1L)
                put(WorkoutSummaries.B_SPORT, BSportType.BIKE.name)
                put(WorkoutSummaries.SOURCE, WorkoutSource.TRACKED.name)
                put(WorkoutSummaries.FINISHED, 0)
            }
            val nativeId = repo.insertWorkoutSummary(nativeCv)
            assertTrue(nativeId > 0L)
            assertTrue(repo.markWorkoutFinishedBlocking(nativeId))

            assertTrue(isPioneerFlow.value)
            assertEquals(true, proManager.hydratedIsPermanentPioneer.value)
            assertTrue(proManager.isPermanentPioneer.value)
            assertEquals(2026, proManager.pioneerSinceYear.value)
            coVerify(atLeast = 1) { mockSettings.setIsPioneerEarlyAdopter(true) }
            coVerify(atLeast = 1) { mockSettings.setPioneerSinceYear(2026) }
        } finally {
            scope.cancel()
        }
    }

    @Test
    @Tst("TST-SET-085", "TST-SET-085.9")
    fun attbackupIncrementalMerge_reconcilesTrackedOnlyPioneer_TST_SET_085_9() {
        val app = context as Application
        // Prepare companion DBs required by BackupManager + ImportEngine
        WorkoutSamplesDatabaseManager.getInstance(context).database
        LapsDatabaseManager.getInstance(context).database
        SportTypeDatabaseManager.getInstance(context).database
        EquipmentDbHelper(context).writableDatabase.close()

        // Archive 1: Import-only .attbackup (2020 FIT row)
        insertSummary("2020-04-10 08:00:00", "backup_fit_only", source = WorkoutSource.FIT.name)
        val fitOnlyArchive = File(context.cacheDir, "pioneer_fit_only.attbackup")
        BackupManager.createBackup(context)!!.copyTo(fitOnlyArchive, overwrite = true)

        // Archive 2: Native TRACKED (2019) + legacy NULL-source (2018) .attbackup
        manager.database.delete(WorkoutSummaries.TABLE, null, null)
        insertSummary("2019-06-15 08:00:00", "backup_tracked_2019", source = WorkoutSource.TRACKED.name)
        insertSummary("2018-03-20 07:00:00", "backup_legacy_null_2018", source = null)
        val nativeArchive = File(context.cacheDir, "pioneer_native.attbackup")
        BackupManager.createBackup(context)!!.copyTo(nativeArchive, overwrite = true)

        // Clean post-cutoff install (0 workouts)
        manager.database.delete(WorkoutSummaries.TABLE, null, null)
        val isPioneerFlow = MutableStateFlow(false)
        val pioneerYearFlow = MutableStateFlow<Int?>(null)
        val mockSettings = createMockSettings(isPioneerFlow, pioneerYearFlow)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val proManager = ProFeatureManager.createForTesting(
            context = app,
            settingsDataStore = mockSettings,
            workoutSummariesDatabaseManager = manager,
            coroutineScope = scope,
            isDebugBuild = false,
            ioDispatcher = Dispatchers.Unconfined,
            isOpenSourceBuild = false,
            nowMillisProvider = { AFTER_CUTOFF_MILLIS }
        )
        ProFeatureManager.setInstanceForTesting(proManager)

        try {
            assertEquals(SupporterTier.FREE, proManager.effectiveTier.value)

            // 1. Merging FIT-only .attbackup post-cutoff does NOT unlock Pioneer
            val importedFitCount = ImportEngine.performIncrementalImport(
                context = context,
                backupFile = fitOnlyArchive,
                sportTypeMapping = emptyMap(),
                equipmentMapping = emptyMap()
            )
            assertEquals(1, importedFitCount)
            assertFalse(isPioneerFlow.value)
            assertEquals(SupporterTier.FREE, proManager.effectiveTier.value)
            assertNull(proManager.pioneerSinceYear.value)

            // 2. Merging native TRACKED + legacy NULL .attbackup post-cutoff reconciles Pioneer in-session
            val importedNativeCount = ImportEngine.performIncrementalImport(
                context = context,
                backupFile = nativeArchive,
                sportTypeMapping = emptyMap(),
                equipmentMapping = emptyMap()
            )
            assertEquals(2, importedNativeCount)
            assertTrue(isPioneerFlow.value)
            assertEquals(SupporterTier.PIONEER, proManager.effectiveTier.value)
            assertEquals(2018, proManager.pioneerSinceYear.value)
            coVerify(atLeast = 1) { mockSettings.setIsPioneerEarlyAdopter(true) }
            coVerify(atLeast = 1) { mockSettings.setPioneerSinceYear(2018) }
        } finally {
            scope.cancel()
            fitOnlyArchive.delete()
            nativeArchive.delete()
        }
    }
}
