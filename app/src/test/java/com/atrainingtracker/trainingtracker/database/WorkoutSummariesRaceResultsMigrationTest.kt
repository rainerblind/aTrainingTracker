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

import com.atrainingtracker.trainingtracker.repositories.WorkoutClusterRepository

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper
import com.atrainingtracker.trainingtracker.migration.DatabaseSchemaRegistry
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceDistanceCategory
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceResult
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceSportType
import com.atrainingtracker.trainingtracker.ui.aftermath.TriathlonSplits
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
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

/**
 * Real Robolectric SQLite verification for `WorkoutSummaries.db` v32 -> v33 `RaceResults`
 * companion table migration, `onCreate`/`onUpgrade` parity, `DatabaseSchemaRegistry` v33 sync,
 * encapsulated `WorkoutRepository` CRUD & nullability, standalone historical entries, and
 * transactional cascade delete (`REQ-DAT-051.1`, `REQ-DAT-051.2`, `TST-DAT-051.1`, `TST-DAT-051.2`, `ATT-9025`).
 */
// Linked test specs: TST-DAT-051
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WorkoutSummariesRaceResultsMigrationTest {

    private lateinit var context: Context
    private val openedDbs = mutableListOf<SQLiteDatabase>()
    private val dbNames = mutableListOf<String>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        setStaticField(TrainingApplication::class.java, "cAppContext", context)
        setStaticField(
            TrainingApplication::class.java,
            "cSharedPreferences",
            androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
        )
        WorkoutRepository.resetForTesting(null)
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        context.deleteDatabase(WorkoutSummariesDbHelper.DB_NAME)
    }

    @After
    fun tearDown() {
        com.atrainingtracker.trainingtracker.migration.DatabaseConnectionManager.quiesceAllDatabases(context, closeConnections = true)
        openedDbs.forEach { db -> runCatching { if (db.isOpen) db.close() } }
        openedDbs.clear()
        dbNames.forEach { name -> runCatching { context.deleteDatabase(name) } }
        dbNames.clear()
        WorkoutRepository.resetForTesting(null)
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        LapsDatabaseManager.resetForTesting(null)
        WorkoutClusterRepository.resetForTesting(null)
        WorkoutClusterEngine.resetForTesting(null)
        WorkoutClusterDatabaseManager.resetForTesting(null)
        com.atrainingtracker.trainingtracker.repositories.SportTypesRepository.resetForTesting(null)
        com.atrainingtracker.trainingtracker.repositories.EquipmentRepository.resetForTesting(null)
        com.atrainingtracker.trainingtracker.repositories.KnownLocationsRepository.resetForTesting(null)
        com.atrainingtracker.banalservice.database.SportTypeDatabaseManager.resetForTesting(null)
        EquipmentDbHelper.resetForTesting(null)
        com.atrainingtracker.trainingtracker.exporter.db.ExportStatusDatabaseManager.resetForTesting(null)
        context.deleteDatabase(WorkoutSummariesDbHelper.DB_NAME)
        context.deleteDatabase(WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.DB_NAME)
        context.deleteDatabase(LapsDatabaseManager.LapsDbHelper.DB_NAME)
        setStaticField(TrainingApplication::class.java, "cAppContext", null)
        setStaticField(TrainingApplication::class.java, "cSharedPreferences", null)
    }

    private fun setStaticField(clazz: Class<*>, fieldName: String, value: Any?) {
        runCatching {
            val field = clazz.getDeclaredField(fieldName)
            field.isAccessible = true
            field.set(null, value)
        }
    }

    private fun openTestDb(name: String): SQLiteDatabase {
        dbNames.add(name)
        context.deleteDatabase(name)
        val db = context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null)
        openedDbs.add(db)
        return db
    }

    private fun collectColumns(db: SQLiteDatabase, table: String): Map<String, String> {
        val cols = sortedMapOf<String, String>()
        db.rawQuery("PRAGMA table_info(\"$table\")", null).use { cursor ->
            val nameIdx = cursor.getColumnIndexOrThrow("name")
            val typeIdx = cursor.getColumnIndexOrThrow("type")
            while (cursor.moveToNext()) {
                cols[cursor.getString(nameIdx)] = cursor.getString(typeIdx).uppercase().trim()
            }
        }
        return cols
    }

    private fun collectIndexes(db: SQLiteDatabase, table: String): Set<String> {
        val indexes = sortedSetOf<String>()
        db.rawQuery(
            "SELECT name FROM sqlite_master WHERE type='index' AND tbl_name=? AND name NOT LIKE 'sqlite_autoindex_%'",
            arrayOf(table)
        ).use { cursor ->
            while (cursor.moveToNext()) {
                indexes.add(cursor.getString(0))
            }
        }
        return indexes
    }

    private fun insertSummaryRow(db: SQLiteDatabase, baseName: String, race: Boolean = true): Long {
        val cv = ContentValues().apply {
            put(WorkoutSummaries.FILE_BASE_NAME, baseName)
            put(WorkoutSummaries.WORKOUT_NAME, "Race $baseName")
            put(WorkoutSummaries.B_SPORT, BSportType.RUN.name)
            put(WorkoutSummaries.SPORT_ID, 2L)
            put(WorkoutSummaries.TIME_START, "2026-10-18 09:00:00")
            put(WorkoutSummaries.TIME_ACTIVE_s, 10800)
            put(WorkoutSummaries.TIME_TOTAL_s, 10815)
            put(WorkoutSummaries.DISTANCE_TOTAL_m, 42410.0)
            put(WorkoutSummaries.FINISHED, 1)
            put(WorkoutSummaries.RACE, if (race) 1 else 0)
        }
        return db.insertOrThrow(WorkoutSummaries.TABLE, null, cv)
    }

    @Test
    fun testDbVersionAndSchemaRegistrySync_tstDat051_1() {
        val currentVersion = WorkoutSummariesDbHelper.DB_VERSION
        assertTrue("DB_VERSION must be >= 33", currentVersion >= 33)
        assertEquals(
            currentVersion,
            DatabaseSchemaRegistry.getMaxSupportedVersion(WorkoutSummariesDbHelper.DB_NAME)
        )
        assertTrue(DatabaseSchemaRegistry.isVersionSupported(WorkoutSummariesDbHelper.DB_NAME, 33))
        assertTrue(DatabaseSchemaRegistry.isVersionSupported(WorkoutSummariesDbHelper.DB_NAME, currentVersion))
        assertFalse(DatabaseSchemaRegistry.isVersionSupported(WorkoutSummariesDbHelper.DB_NAME, currentVersion + 1))
    }

    @Test
    fun testGenuinePreV33UpgradeToV33_createsRaceResultsIdenticalToOnCreateAndPreservesSummaries_tstDat051_1() {
        val helper = WorkoutSummariesDbHelper(context)

        // 1. Seed a genuine v32 database without RaceResults table or index
        val upgradedDb = openTestDb("race_upgrade_v32_to_v33.db")
        helper.onCreate(upgradedDb)
        upgradedDb.execSQL("DROP INDEX IF EXISTS ${RaceResultsSchema.INDEX_RACE_DATE}")
        upgradedDb.execSQL("DROP TABLE IF EXISTS ${RaceResultsSchema.TABLE}")
        upgradedDb.version = 32

        val preExistingId = insertSummaryRow(upgradedDb, "2026-10-11_090000", race = true)
        assertTrue(preExistingId > 0L)

        // Confirm table is absent pre-upgrade
        upgradedDb.rawQuery(
            "SELECT name FROM sqlite_master WHERE type='table' AND name=?",
            arrayOf(RaceResultsSchema.TABLE)
        ).use { assertFalse("Pre-v33 DB must lack RaceResults table", it.moveToFirst()) }

        // 2. Run v32 -> latest upgrade + verify idempotent second execution
        val latestVersion = WorkoutSummariesDbHelper.DB_VERSION
        helper.onUpgrade(upgradedDb, 32, latestVersion)
        helper.onUpgrade(upgradedDb, 32, latestVersion)
        upgradedDb.version = latestVersion

        // 3. Compare schema against a fresh onCreate DB
        val freshDb = openTestDb("race_fresh_v36.db")
        helper.onCreate(freshDb)

        val upgradedCols = collectColumns(upgradedDb, RaceResultsSchema.TABLE)
        val freshCols = collectColumns(freshDb, RaceResultsSchema.TABLE)
        assertEquals("RaceResults must have exactly 27 columns (including notes and 8 Triathlon split columns)", 27, freshCols.size)
        assertEquals("Upgraded v32->latest RaceResults columns must match fresh onCreate", freshCols, upgradedCols)
        assertEquals(
            "Upgraded v32->v33 RaceResults indexes must match fresh onCreate",
            collectIndexes(freshDb, RaceResultsSchema.TABLE),
            collectIndexes(upgradedDb, RaceResultsSchema.TABLE)
        )
        assertTrue(
            "idx_race_results_date must exist",
            collectIndexes(upgradedDb, RaceResultsSchema.TABLE).contains(RaceResultsSchema.INDEX_RACE_DATE)
        )

        // 4. Verify pre-existing WorkoutSummaries row is intact
        upgradedDb.query(
            WorkoutSummaries.TABLE,
            arrayOf(WorkoutSummaries.FILE_BASE_NAME, WorkoutSummaries.RACE),
            "${WorkoutSummaries.C_ID}=?",
            arrayOf(preExistingId.toString()),
            null, null, null
        ).use { cursor ->
            assertTrue("Pre-existing workout summary must survive upgrade", cursor.moveToFirst())
            assertEquals("2026-10-11_090000", cursor.getString(0))
            assertEquals(1, cursor.getInt(1))
        }
    }

    @Test
    fun testRepositoryCrudNullabilityInPlaceUpsertAndStandaloneRows_tstDat051_2() {
        val summariesMgr = WorkoutSummariesDatabaseManager.getInstance(context)
        val repo = WorkoutRepository.getInstance(context)

        val workoutId1 = insertSummaryRow(summariesMgr.database, "2026-09-27_091500", race = true)
        val workoutId2 = insertSummaryRow(summariesMgr.database, "2026-04-12_083000", race = true)

        assertNull("Unattached workout must return null RaceResult", repo.getRaceResultForWorkout(workoutId1))

        // 1. Insert full 18-field RaceResult
        val full = RaceResult(
            workoutId = workoutId1,
            bSport = BSportType.RUN.name,
            sportId = 2L,
            raceDate = "2026-09-27 09:15:00",
            eventName = "Berlin Marathon 2026",
            distanceCategory = RaceDistanceCategory.CAT_MARATHON,
            officialDistanceM = 42195.0,
            officialTimeMs = 10_725_450L,
            placeOverall = 412,
            totalFinishers = 47800,
            ageGroup = "M45",
            placeAgeGroup = 38,
            totalAgeGroupFinishers = 5210,
            placeGender = 365,
            totalGenderFinishers = 31200,
            bibNumber = "14207",
            resultsUrl = "https://results.example.org/2026/14207"
        )
        val insertedId = repo.upsertRaceResult(full)
        assertTrue("Inserted _id must be positive", insertedId > 0L)

        val loadedFull = repo.getRaceResultForWorkout(workoutId1)
        assertNotNull(loadedFull)
        assertEquals(full.copy(id = insertedId), loadedFull)

        // 2. In-place upsert preserves _id and clears optional fields to SQL NULL (never 0 or "")
        val clearedOptional = loadedFull!!.copy(
            totalFinishers = null,
            ageGroup = null,
            placeAgeGroup = null,
            totalAgeGroupFinishers = null,
            placeGender = null,
            totalGenderFinishers = null,
            bibNumber = null,
            resultsUrl = null,
            officialTimeMs = 10_724_900L
        )
        val updatedId = repo.upsertRaceResult(clearedOptional)
        assertEquals("In-place update by workout_id must preserve _id", insertedId, updatedId)

        val reloaded = repo.getRaceResultForWorkout(workoutId1)!!
        assertEquals(insertedId, reloaded.id)
        assertEquals(10_724_900L, reloaded.officialTimeMs)
        assertNull(reloaded.totalFinishers)
        assertNull(reloaded.ageGroup)
        assertNull(reloaded.placeAgeGroup)
        assertNull(reloaded.totalAgeGroupFinishers)
        assertNull(reloaded.placeGender)
        assertNull(reloaded.totalGenderFinishers)
        assertNull(reloaded.bibNumber)
        assertNull(reloaded.resultsUrl)

        // 3. Insert partial linked RaceResult + two standalone (workoutId == null) entries
        val partialId = repo.upsertRaceResult(
            RaceResult(
                workoutId = workoutId2,
                bSport = BSportType.RUN.name,
                raceDate = "2026-04-12 08:30:00",
                eventName = "Spring 10K",
                distanceCategory = RaceDistanceCategory.CAT_10K,
                officialDistanceM = 10000.0,
                officialTimeMs = 2_310_000L
            )
        )
        val standalone1Id = repo.upsertRaceResult(
            RaceResult(
                workoutId = null,
                bSport = BSportType.RUN.name,
                raceDate = "2025-10-05 09:00:00",
                eventName = "Historic Half 2025",
                distanceCategory = RaceDistanceCategory.CAT_HALF_MARATHON,
                officialDistanceM = 21097.5,
                officialTimeMs = 5_100_000L
            )
        )
        val standalone2Id = repo.upsertRaceResult(
            RaceResult(
                workoutId = null,
                bSport = BSportType.RUN.name,
                raceDate = "2024-05-01 10:00:00",
                eventName = "Historic 5K 2024",
                distanceCategory = RaceDistanceCategory.CAT_5K,
                officialDistanceM = 5000.0,
                officialTimeMs = 1_140_000L
            )
        )
        assertTrue(partialId > 0L && standalone1Id > 0L && standalone2Id > 0L)

        val all = repo.getAllRaceResults()
        assertEquals(4, all.size)
        assertEquals(
            listOf("Berlin Marathon 2026", "Spring 10K", "Historic Half 2025", "Historic 5K 2024"),
            all.map { it.eventName }
        )
        assertNull("Partial linked result must keep sportId null", all[1].sportId)

        // 4. Explicit deleteRaceResultForWorkout deletes only target linked row
        assertTrue(repo.deleteRaceResultForWorkout(workoutId2))
        assertNull(repo.getRaceResultForWorkout(workoutId2))
        assertFalse("Deleting non-existent race result returns false", repo.deleteRaceResultForWorkout(workoutId2))
        assertEquals(3, repo.getAllRaceResults().size)

        // 5. Cascade delete via summariesMgr.deleteWorkout removes workoutId1's RaceResult while preserving standalone rows
        assertTrue(summariesMgr.deleteWorkout(workoutId1))
        assertNull("Linked RaceResult must be cascade-deleted with its workout", repo.getRaceResultForWorkout(workoutId1))
        val remaining = repo.getAllRaceResults()
        assertEquals("Both standalone (workout_id IS NULL) RaceResults must survive", 2, remaining.size)
        assertTrue(remaining.all { it.workoutId == null })
    }

    @Test
    fun testFitExportAndLegacyImportEngine_roundTripsRaceResultIntoSqlite_tstDat051_3() {
        val summariesMgr = WorkoutSummariesDatabaseManager.getInstance(context)
        val samplesMgr = WorkoutSamplesDatabaseManager.getInstance(context)
        val repo = WorkoutRepository.getInstance(context)

        // 1. Seed a race workout + 2 GPS/HR samples + attached RaceResult
        val srcBase = "2026-10-25_080000"
        val srcWorkoutId = insertSummaryRow(summariesMgr.database, srcBase, race = true)
        val sampleCols = listOf(
            com.atrainingtracker.banalservice.sensor.SensorType.DISTANCE_m,
            com.atrainingtracker.banalservice.sensor.SensorType.SPEED_mps,
            com.atrainingtracker.banalservice.sensor.SensorType.HR
        )
        val s1 = ContentValues().apply {
            put("time", "2026-10-25 08:00:01")
            put(com.atrainingtracker.banalservice.sensor.SensorType.DISTANCE_m.name, 5.0)
            put(com.atrainingtracker.banalservice.sensor.SensorType.SPEED_mps.name, 4.1)
            put(com.atrainingtracker.banalservice.sensor.SensorType.HR.name, 160)
        }
        val s2 = ContentValues().apply {
            put("time", "2026-10-25 08:00:05")
            put(com.atrainingtracker.banalservice.sensor.SensorType.DISTANCE_m.name, 21.4)
            put(com.atrainingtracker.banalservice.sensor.SensorType.SPEED_mps.name, 4.1)
            put(com.atrainingtracker.banalservice.sensor.SensorType.HR.name, 162)
        }
        repo.insertWorkoutSamplesBatch(srcBase, sampleCols, listOf(s1, s2))
        repo.upsertRaceResult(
            RaceResult(
                workoutId = srcWorkoutId,
                bSport = BSportType.RUN.name,
                sportId = 2L,
                raceDate = "2026-10-25 08:00:00",
                eventName = "Frankfurt Marathon",
                distanceCategory = RaceDistanceCategory.CAT_MARATHON,
                officialDistanceM = 42195.0,
                officialTimeMs = 10_650_320L,
                placeOverall = 215,
                totalFinishers = 13400,
                ageGroup = "M45",
                placeAgeGroup = 21,
                totalAgeGroupFinishers = 1900,
                placeGender = 190,
                totalGenderFinishers = 9800,
                bibNumber = "F-8812"
            )
        )

        // 2. Export to binary FIT via FitFileWriter
        val exportInfo = com.atrainingtracker.trainingtracker.exporter.ExportInfo(
            srcBase,
            com.atrainingtracker.trainingtracker.exporter.FileFormat.FIT,
            com.atrainingtracker.trainingtracker.exporter.ExportType.FILE
        )
        val exportRes = com.atrainingtracker.trainingtracker.exporter.writer.FitFileWriter(context).doExport(exportInfo)
        assertTrue("FIT export must succeed: ${exportRes.answer()}", exportRes.success())
        val fitFile = java.io.File(context.filesDir, exportInfo.shortPath)
        assertTrue("FIT file must exist", fitFile.exists() && fitFile.length() > 0)

        // 3. Delete source workout (which also cascade-deletes RaceResult!) and re-import via LegacyImportEngine
        assertTrue(summariesMgr.deleteWorkout(srcWorkoutId))
        samplesMgr.deleteWorkout(srcBase)
        assertTrue("All RaceResults must be purged before re-import", repo.getAllRaceResults().isEmpty())

        val importResult = kotlinx.coroutines.runBlocking {
            com.atrainingtracker.trainingtracker.migration.LegacyImportEngine.importFromFitResult(
                context = context,
                fitFile = fitFile,
                listener = null,
                uploadToStrava = false
            )
        }
        assertEquals(
            com.atrainingtracker.trainingtracker.migration.LegacyImportEngine.ImportStatus.SUCCESS,
            importResult.status
        )

        val importedRaces = repo.getAllRaceResults()
        assertEquals("Re-imported FIT must persist exactly 1 RaceResult row", 1, importedRaces.size)
        val importedRace = importedRaces.first()
        assertNotNull("Imported RaceResult must link to new workoutId", importedRace.workoutId)
        assertEquals(42195.0, importedRace.officialDistanceM!!, 0.001)
        assertEquals(10_650_320L, importedRace.officialTimeMs)
        assertEquals(RaceDistanceCategory.CAT_MARATHON, importedRace.distanceCategory)
        assertEquals(215, importedRace.placeOverall)
        assertEquals(13400, importedRace.totalFinishers)
        assertEquals("M45", importedRace.ageGroup)
        assertEquals(21, importedRace.placeAgeGroup)
        assertEquals(1900, importedRace.totalAgeGroupFinishers)
        assertEquals(190, importedRace.placeGender)
        assertEquals(9800, importedRace.totalGenderFinishers)
        assertEquals("F-8812", importedRace.bibNumber)
    }

    @Test
    fun testV35ToV36NotesMigrationParity_andDeleteRaceResultById_tstRev026_2() {
        val helper = WorkoutSummariesDbHelper(context)

        // 1. Seed a genuine v35 RaceResults table lacking the `notes` column
        val upgradedDb = openTestDb("race_upgrade_v35_to_v36.db")
        helper.onCreate(upgradedDb)
        upgradedDb.execSQL("DROP INDEX IF EXISTS ${RaceResultsSchema.INDEX_RACE_DATE}")
        upgradedDb.execSQL("DROP TABLE IF EXISTS ${RaceResultsSchema.TABLE}")
        upgradedDb.execSQL(
            "CREATE TABLE ${RaceResultsSchema.TABLE} (" +
                "${RaceResultsSchema.C_ID} INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "${RaceResultsSchema.WORKOUT_ID} INTEGER UNIQUE, " +
                "${RaceResultsSchema.B_SPORT} TEXT, " +
                "${RaceResultsSchema.SPORT_ID} INTEGER, " +
                "${RaceResultsSchema.RACE_DATE} DATETIME, " +
                "${RaceResultsSchema.EVENT_NAME} TEXT, " +
                "${RaceResultsSchema.DISTANCE_CATEGORY} TEXT, " +
                "${RaceResultsSchema.OFFICIAL_DISTANCE_M} REAL, " +
                "${RaceResultsSchema.OFFICIAL_TIME_MS} INTEGER, " +
                "${RaceResultsSchema.PLACE_OVERALL} INTEGER, " +
                "${RaceResultsSchema.TOTAL_FINISHERS} INTEGER, " +
                "${RaceResultsSchema.AGE_GROUP} TEXT, " +
                "${RaceResultsSchema.PLACE_AGE_GROUP} INTEGER, " +
                "${RaceResultsSchema.TOTAL_AGE_GROUP_FINISHERS} INTEGER, " +
                "${RaceResultsSchema.PLACE_GENDER} INTEGER, " +
                "${RaceResultsSchema.TOTAL_GENDER_FINISHERS} INTEGER, " +
                "${RaceResultsSchema.BIB_NUMBER} TEXT, " +
                "${RaceResultsSchema.RESULTS_URL} TEXT)"
        )
        upgradedDb.execSQL(RaceResultsSchema.CREATE_INDEX_RACE_DATE_SQL)
        upgradedDb.version = 35
        assertFalse(collectColumns(upgradedDb, RaceResultsSchema.TABLE).containsKey(RaceResultsSchema.NOTES))

        // 2. Upgrade v35 -> v36 idempotently and compare against fresh onCreate
        helper.onUpgrade(upgradedDb, 35, WorkoutSummariesDbHelper.DB_VERSION)
        helper.onUpgrade(upgradedDb, 35, WorkoutSummariesDbHelper.DB_VERSION)
        upgradedDb.version = WorkoutSummariesDbHelper.DB_VERSION

        val freshDb = openTestDb("race_fresh_v36_parity.db")
        helper.onCreate(freshDb)
        assertEquals(
            collectColumns(freshDb, RaceResultsSchema.TABLE),
            collectColumns(upgradedDb, RaceResultsSchema.TABLE)
        )
        assertTrue(collectColumns(upgradedDb, RaceResultsSchema.TABLE).containsKey(RaceResultsSchema.NOTES))

        // 3. Verify notes round-trip & deleteRaceResultById on standalone rows
        val repo = WorkoutRepository.getInstance(context)
        val savedId = repo.upsertRaceResult(
            RaceResult(
                workoutId = null,
                bSport = BSportType.RUN.name,
                raceDate = "2019-04-07",
                eventName = "Berlin Half 2019",
                distanceCategory = RaceDistanceCategory.CAT_HALF_MARATHON,
                officialDistanceM = 21_097.5,
                officialTimeMs = 5_322_000L,
                notes = "Strong negative split!"
            )
        )
        assertTrue(savedId > 0L)
        val loaded = repo.getAllRaceResults().single { it.id == savedId }
        assertEquals("Strong negative split!", loaded.notes)

        assertTrue(repo.deleteRaceResultById(savedId))
        assertFalse(repo.deleteRaceResultById(savedId))
        assertTrue(repo.getAllRaceResults().none { it.id == savedId })
    }

    @Tst("TST-REV-027.1")
    @Test
    fun testV36ToV37TriathlonSplitsMigrationParity_legacyNullHydrationAndClearToNull_tstRev027_1() {
        val helper = WorkoutSummariesDbHelper(context)

        // 1. Seed a genuine 19-column v36 RaceResults table lacking the 8 Triathlon split columns
        val upgradedDb = openTestDb("race_upgrade_v36_to_v37.db")
        helper.onCreate(upgradedDb)
        upgradedDb.execSQL("DROP INDEX IF EXISTS ${RaceResultsSchema.INDEX_RACE_DATE}")
        upgradedDb.execSQL("DROP TABLE IF EXISTS ${RaceResultsSchema.TABLE}")
        upgradedDb.execSQL(
            "CREATE TABLE ${RaceResultsSchema.TABLE} (" +
                "${RaceResultsSchema.C_ID} INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "${RaceResultsSchema.WORKOUT_ID} INTEGER UNIQUE, " +
                "${RaceResultsSchema.B_SPORT} TEXT, " +
                "${RaceResultsSchema.SPORT_ID} INTEGER, " +
                "${RaceResultsSchema.RACE_DATE} DATETIME, " +
                "${RaceResultsSchema.EVENT_NAME} TEXT, " +
                "${RaceResultsSchema.DISTANCE_CATEGORY} TEXT, " +
                "${RaceResultsSchema.OFFICIAL_DISTANCE_M} REAL, " +
                "${RaceResultsSchema.OFFICIAL_TIME_MS} INTEGER, " +
                "${RaceResultsSchema.PLACE_OVERALL} INTEGER, " +
                "${RaceResultsSchema.TOTAL_FINISHERS} INTEGER, " +
                "${RaceResultsSchema.AGE_GROUP} TEXT, " +
                "${RaceResultsSchema.PLACE_AGE_GROUP} INTEGER, " +
                "${RaceResultsSchema.TOTAL_AGE_GROUP_FINISHERS} INTEGER, " +
                "${RaceResultsSchema.PLACE_GENDER} INTEGER, " +
                "${RaceResultsSchema.TOTAL_GENDER_FINISHERS} INTEGER, " +
                "${RaceResultsSchema.BIB_NUMBER} TEXT, " +
                "${RaceResultsSchema.RESULTS_URL} TEXT, " +
                "${RaceResultsSchema.NOTES} TEXT)"
        )
        upgradedDb.execSQL(RaceResultsSchema.CREATE_INDEX_RACE_DATE_SQL)
        upgradedDb.version = 36
        assertEquals("Genuine v36 RaceResults table must have 19 columns", 19, collectColumns(upgradedDb, RaceResultsSchema.TABLE).size)

        // Seed a legacy pre-v37 race row before upgrade
        val legacyRowId = upgradedDb.insertOrThrow(
            RaceResultsSchema.TABLE,
            null,
            ContentValues().apply {
                put(RaceResultsSchema.B_SPORT, BSportType.RUN.name)
                put(RaceResultsSchema.RACE_DATE, "2024-09-29")
                put(RaceResultsSchema.EVENT_NAME, "Legacy Pre-V37 Marathon")
                put(RaceResultsSchema.DISTANCE_CATEGORY, RaceDistanceCategory.CAT_MARATHON)
                put(RaceResultsSchema.OFFICIAL_DISTANCE_M, 42_195.0)
                put(RaceResultsSchema.OFFICIAL_TIME_MS, 10_800_000L)
                put(RaceResultsSchema.NOTES, "Pre-v37 note")
            }
        )
        assertTrue(legacyRowId > 0L)

        // 2. Run genuine v36 -> v37 upgrade twice to verify idempotency and exact onCreate parity
        helper.onUpgrade(upgradedDb, 36, WorkoutSummariesDbHelper.DB_VERSION)
        helper.onUpgrade(upgradedDb, 36, WorkoutSummariesDbHelper.DB_VERSION)
        upgradedDb.version = WorkoutSummariesDbHelper.DB_VERSION

        val freshDb = openTestDb("race_fresh_v37_parity.db")
        helper.onCreate(freshDb)
        val freshCols = collectColumns(freshDb, RaceResultsSchema.TABLE)
        val upgradedCols = collectColumns(upgradedDb, RaceResultsSchema.TABLE)
        assertEquals(27, freshCols.size)
        assertEquals("Upgraded v36->v37 RaceResults columns must match fresh onCreate", freshCols, upgradedCols)

        // Legacy pre-v37 row must hydrate with SQL NULL splits (not 0)
        val splitCols = arrayOf(
            RaceResultsSchema.SWIM_TIME_MS,
            RaceResultsSchema.SWIM_DISTANCE_M,
            RaceResultsSchema.T1_TIME_MS,
            RaceResultsSchema.BIKE_TIME_MS,
            RaceResultsSchema.BIKE_DISTANCE_M,
            RaceResultsSchema.T2_TIME_MS,
            RaceResultsSchema.RUN_TIME_MS,
            RaceResultsSchema.RUN_DISTANCE_M
        )
        upgradedDb.query(
            RaceResultsSchema.TABLE,
            arrayOf(RaceResultsSchema.EVENT_NAME, RaceResultsSchema.NOTES, *splitCols),
            "${RaceResultsSchema.C_ID}=?",
            arrayOf(legacyRowId.toString()),
            null, null, null
        ).use { cursor ->
            assertTrue("Legacy pre-v37 row must survive v36->v37 upgrade", cursor.moveToFirst())
            assertEquals("Legacy Pre-V37 Marathon", cursor.getString(0))
            assertEquals("Pre-v37 note", cursor.getString(1))
            for (idx in 2 until 2 + splitCols.size) {
                assertTrue("Legacy pre-v37 split column ${splitCols[idx - 2]} must be SQL NULL", cursor.isNull(idx))
            }
        }

        // 3. Full Triathlon CRUD + clear splits to SQL NULL via WorkoutRepository
        val repo = WorkoutRepository.getInstance(context)
        val splits = TriathlonSplits(
            swimTimeMs = 1_650_000L,
            swimDistanceM = 1_500.0,
            t1TimeMs = 145_000L,
            bikeTimeMs = 4_020_000L,
            bikeDistanceM = 40_000.0,
            t2TimeMs = 110_000L,
            runTimeMs = 2_580_000L,
            runDistanceM = 10_000.0
        )
        val triId = repo.upsertRaceResult(
            RaceResult(
                workoutId = null,
                bSport = RaceSportType.TRIATHLON.storageKey,
                raceDate = "2026-07-12",
                eventName = "Hamburg Olympic Triathlon",
                distanceCategory = RaceDistanceCategory.CAT_TRI_OLYMPIC,
                officialDistanceM = RaceDistanceCategory.DIST_TRI_OLYMPIC_TOTAL_M,
                officialTimeMs = 8_505_000L,
                triathlonSplits = splits
            )
        )
        assertTrue(triId > 0L)
        val loadedTri = repo.getAllRaceResults().single { it.id == triId }
        assertEquals(RaceSportType.TRIATHLON.storageKey, loadedTri.bSport)
        assertEquals(splits, loadedTri.triathlonSplits)

        // Clear all splits -> persisted as SQL NULL, normalized back to null TriathlonSplits
        repo.upsertRaceResult(loadedTri.copy(triathlonSplits = null))
        val clearedTri = repo.getAllRaceResults().single { it.id == triId }
        assertNull("Cleared Triathlon splits must persist as SQL NULL", clearedTri.triathlonSplits)
    }
}
