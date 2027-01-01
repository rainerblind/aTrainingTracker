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

package com.atrainingtracker.trainingtracker.migration

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.LapsDatabaseManager
import com.atrainingtracker.trainingtracker.database.LapsDatabaseManager.LapsDbHelper
import com.atrainingtracker.trainingtracker.database.RaceResultsSchema
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceDistanceCategory
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceResult
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceSportType
import com.atrainingtracker.trainingtracker.ui.aftermath.TriathlonSplits
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipFile

/**
 * Robolectric integration tests verifying the full `.attbackup` backup/restore migration cycle,
 * state locking during active operations, and incremental backup deduplication by `FILE_BASE_NAME`
 * (REQ-MIG-001, REQ-MIG-002, REQ-MIG-004, REQ-MIG-006, TST-MIG-001; REQ-MIG-005, TST-MIG-002).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BackupMigrationCycleTest {

    private lateinit var context: Context
    private lateinit var originalRestarter: (Context) -> Unit

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        originalRestarter = MigrationEngine.appRestarter
        setStaticField(TrainingApplication::class.java, "cAppContext", context)
        setStaticField(
            TrainingApplication::class.java,
            "cSharedPreferences",
            androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
        )
        DatabaseConnectionManager.quiesceAllDatabases(context, closeConnections = true)
        WorkoutRepository.resetForTesting(null)
        com.atrainingtracker.trainingtracker.repositories.WorkoutClusterRepository.resetForTesting(null)
        com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine.resetForTesting(null)
        com.atrainingtracker.trainingtracker.repositories.SportTypesRepository.resetForTesting(null)
        com.atrainingtracker.trainingtracker.repositories.EquipmentRepository.resetForTesting(null)
        com.atrainingtracker.trainingtracker.repositories.KnownLocationsRepository.resetForTesting(null)
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        LapsDatabaseManager.resetForTesting(null)
        SportTypeDatabaseManager.resetForTesting(null)
        EquipmentDbHelper.resetForTesting(null)
        com.atrainingtracker.trainingtracker.database.WorkoutClusterDatabaseManager.resetForTesting(null)
        setStaticField(com.atrainingtracker.trainingtracker.database.KnownLocationsDatabaseManager::class.java, "cInstance", null)
        com.atrainingtracker.trainingtracker.database.DatabaseBackfillManager
            .getPowerPeakBackfillAfterRestoreMarkerFile(context)?.delete()
        cleanupDatabases()
    }

    @After
    fun tearDown() {
        MigrationEngine.appRestarter = originalRestarter
        DatabaseConnectionManager.quiesceAllDatabases(context, closeConnections = true)
        WorkoutRepository.resetForTesting(null)
        com.atrainingtracker.trainingtracker.repositories.WorkoutClusterRepository.resetForTesting(null)
        com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine.resetForTesting(null)
        com.atrainingtracker.trainingtracker.repositories.SportTypesRepository.resetForTesting(null)
        com.atrainingtracker.trainingtracker.repositories.EquipmentRepository.resetForTesting(null)
        com.atrainingtracker.trainingtracker.repositories.KnownLocationsRepository.resetForTesting(null)
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        LapsDatabaseManager.resetForTesting(null)
        SportTypeDatabaseManager.resetForTesting(null)
        EquipmentDbHelper.resetForTesting(null)
        com.atrainingtracker.trainingtracker.database.RoutesDatabaseManager.resetForTesting(null)
        com.atrainingtracker.trainingtracker.database.WorkoutClusterDatabaseManager.resetForTesting(null)
        com.atrainingtracker.trainingtracker.exporter.db.ExportStatusDatabaseManager.resetForTesting(null)
        setStaticField(com.atrainingtracker.trainingtracker.database.KnownLocationsDatabaseManager::class.java, "cInstance", null)
        setStaticField(com.atrainingtracker.trainingtracker.database.SportTypeEquipmentLinkManager::class.java, "instance", null)
        cleanupDatabases()
        setStaticField(TrainingApplication::class.java, "cAppContext", null)
        setStaticField(TrainingApplication::class.java, "cSharedPreferences", null)
        File(context.filesDir, "backups").deleteRecursively()
        com.atrainingtracker.trainingtracker.database.DatabaseBackfillManager
            .getPowerPeakBackfillAfterRestoreMarkerFile(context)?.delete()
        val dataDir = File(context.applicationInfo.dataDir)
        File(dataDir, "shared_prefs").deleteRecursively()
        File(dataDir, "restore_staging").deleteRecursively()
        File(dataDir, "backup_rollback").deleteRecursively()
    }

    private fun setStaticField(clazz: Class<*>, fieldName: String, value: Any?) {
        try {
            val field = clazz.getDeclaredField(fieldName)
            field.isAccessible = true
            field.set(null, value)
        } catch (_: Exception) {
        }
    }

    private fun cleanupDatabases() {
        DatabaseSchemaRegistry.getSupportedDatabases().forEach { context.deleteDatabase(it) }
    }

    private fun insertSampleWorkout(summariesDb: SQLiteDatabase, baseName: String, workoutName: String): Long {
        val values = ContentValues().apply {
            put(WorkoutSummaries.FILE_BASE_NAME, baseName)
            put(WorkoutSummaries.WORKOUT_NAME, workoutName)
            put(WorkoutSummaries.TIME_START, "2026-08-01 10:00:00")
            put(WorkoutSummaries.TIME_TOTAL_s, 1800)
            put(WorkoutSummaries.TIME_ACTIVE_s, 1750)
            put(WorkoutSummaries.DISTANCE_TOTAL_m, 10000.0)
            put(WorkoutSummaries.SPORT_ID, 1L)
            put(WorkoutSummaries.B_SPORT, "BIKE")
            put(WorkoutSummaries.FINISHED, 1)
        }
        return summariesDb.insertOrThrow(WorkoutSummaries.TABLE, null, values)
    }

    @Test
    fun testFullBackupWipeAndRestoreCycle_bundlesAndRestoresState_TST_MIG_001() {
        // 1. Seed SQLite state across all previously schema-drifted/missing DBs + SharedPreferences (REQ-MIG-057 / TST-MIG-057.3)
        val summariesMgr = WorkoutSummariesDatabaseManager.getInstance(context)
        val workoutId = insertSampleWorkout(summariesMgr.database, "2026-08-01_10-00-00", "Alpine Ride")
        assertTrue(workoutId > 0L)
        WorkoutSamplesDatabaseManager.getInstance(context).database
        LapsDatabaseManager.getInstance(context).database
        com.atrainingtracker.trainingtracker.database.RoutesDatabaseManager.getInstance(context).getDatabase()
        com.atrainingtracker.trainingtracker.exporter.db.ExportStatusDatabaseManager.getInstance(context).database
        com.atrainingtracker.trainingtracker.database.KnownLocationsDatabaseManager.getInstance(context).database
        com.atrainingtracker.trainingtracker.database.WorkoutClusterDatabaseManager.getInstance(context).getDatabase()
        com.atrainingtracker.trainingtracker.database.SportTypeEquipmentLinkManager.getInstance(context).getDatabase()
        context.getSharedPreferences("cycle_prefs", Context.MODE_PRIVATE)
            .edit().putString("athlete_alias", "Rainer").commit()

        // 2. Bundle into portable .attbackup archive (no DB exclusions needed after ATT-8122)
        val backupFile = BackupManager.createBackup(context)
        assertNotNull("BackupManager.createBackup must produce an archive", backupFile)
        assertTrue(backupFile!!.exists())

        val entryNames = ZipFile(backupFile).use { zip -> zip.entries().asSequence().map { it.name }.toSet() }
        assertTrue("Archive must bundle WorkoutSummaries.db", entryNames.any { it.endsWith("databases/WorkoutSummaries.db") })
        assertTrue("Archive must bundle Laps.db (v3)", entryNames.any { it.endsWith("databases/Laps.db") })
        assertTrue("Archive must bundle Routes.db (v11)", entryNames.any { it.endsWith("databases/Routes.db") })
        assertTrue("Archive must bundle ExportStatus.db (v2)", entryNames.any { it.endsWith("databases/ExportStatus.db") })
        assertTrue("Archive must bundle StartLocation2Altitude.db", entryNames.any { it.endsWith("databases/StartLocation2Altitude.db") })
        assertTrue("Archive must bundle RouteClusters.db", entryNames.any { it.endsWith("databases/RouteClusters.db") })
        assertTrue("Archive must bundle SportTypeLinks.db", entryNames.any { it.endsWith("databases/SportTypeLinks.db") })
        assertTrue("Archive must bundle shared_prefs", entryNames.any { it.startsWith("shared_prefs/") })

        // Copy unmodified backup outside filesDir/backups before wiping local state
        val unmodifiedArchive = File(context.cacheDir, "cycle_restore_unmodified.attbackup")
        backupFile.copyTo(unmodifiedArchive, overwrite = true)

        // 3. Quiesce and wipe local DBs and prefs (preserving singleton instance to also verify ATT-289 reopen)
        DatabaseConnectionManager.quiesceAllDatabases(context, closeConnections = true)
        cleanupDatabases()
        File(context.applicationInfo.dataDir, "shared_prefs").deleteRecursively()

        // 4. Full restore directly from unmodified backup archive with restarter capture
        var restarted = false
        MigrationEngine.appRestarter = { restarted = true }
        val restored = MigrationEngine.performFullRestore(context, unmodifiedArchive)
        assertTrue("MigrationEngine.performFullRestore must succeed on unmodified current-app backup", restored)
        assertTrue("Full restore must trigger app restart callback", restarted)

        // 5. Verify restored SQLite row via existing singleton (proves ATT-289 transparent reopen without singleton reset)
        val reopenedDb = summariesMgr.database
        assertTrue("Singleton must transparently reopen after quiescence and restore (ATT-289)", reopenedDb.isOpen)
        reopenedDb.query(
            WorkoutSummaries.TABLE,
            arrayOf(WorkoutSummaries.FILE_BASE_NAME, WorkoutSummaries.WORKOUT_NAME),
            "${WorkoutSummaries.FILE_BASE_NAME} = ?",
            arrayOf("2026-08-01_10-00-00"),
            null, null, null
        ).use { cursor ->
            assertTrue("Restored workout must exist in WorkoutSummaries", cursor.moveToFirst())
            assertEquals("Alpine Ride", cursor.getString(1))
        }
        val restoredPref = context.getSharedPreferences("cycle_prefs", Context.MODE_PRIVATE)
            .getString("athlete_alias", null)
        assertEquals("Rainer", restoredPref)
    }

    @Test
    fun testBackupLock_preventsConcurrentReentryDuringActiveMigration_TST_MIG_001() {
        val lock = BackupManager.acquireLock(context)
        assertNotNull("Initial lock acquisition must succeed", lock)
        try {
            assertNull("Second concurrent lock must be denied while active", BackupManager.acquireLock(context))
        } finally {
            lock?.close()
        }
    }

    @Test
    fun testIncrementalImport_deduplicatesExistingWorkoutByFileBaseName_TST_MIG_002() {
        val summariesMgr = WorkoutSummariesDatabaseManager.getInstance(context)
        insertSampleWorkout(summariesMgr.database, "2026-08-02_09-00-00", "Morning Loop")
        WorkoutSamplesDatabaseManager.getInstance(context).database
        LapsDatabaseManager.getInstance(context).database
        SportTypeDatabaseManager.getInstance(context).database
        EquipmentDbHelper(context).writableDatabase.close()

        val backupFile = BackupManager.createBackup(context)!!
        val mergeArchive = File(context.cacheDir, "merge_dedup.attbackup")
        backupFile.copyTo(mergeArchive, overwrite = true)

        val imported = ImportEngine.performIncrementalImport(
            context = context,
            backupFile = mergeArchive,
            sportTypeMapping = emptyMap(),
            equipmentMapping = emptyMap()
        )
        assertEquals("Existing FILE_BASE_NAME workout must be deduplicated (0 inserted)", 0, imported)

        summariesMgr.database.rawQuery("SELECT COUNT(*) FROM ${WorkoutSummaries.TABLE}", null).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Total rows must remain 1 after duplicate merge", 1, cursor.getInt(0))
        }
    }

    @Test
    fun testFullBackupRestoreAndIncrementalMerge_preservesRaceResultsAndHandlesPreV33Backups_TST_DAT_051_3() {
        val summariesMgr = WorkoutSummariesDatabaseManager.getInstance(context)
        val repo = WorkoutRepository.getInstance(context)
        val w1 = insertSampleWorkout(summariesMgr.database, "2026-09-20_09-00-00", "City Marathon")
        val w2 = insertSampleWorkout(summariesMgr.database, "2026-09-21_10-00-00", "Null Sport Race")
        WorkoutSamplesDatabaseManager.getInstance(context).database
        LapsDatabaseManager.getInstance(context).database
        SportTypeDatabaseManager.getInstance(context).database
        EquipmentDbHelper(context).writableDatabase.close()

        repo.upsertRaceResult(
            RaceResult(
                workoutId = w1,
                bSport = "RUN",
                sportId = 1L,
                raceDate = "2026-09-20 09:00:00",
                eventName = "City Marathon",
                distanceCategory = RaceDistanceCategory.CAT_MARATHON,
                officialDistanceM = 42195.0,
                officialTimeMs = 10_800_250L,
                placeOverall = 99,
                totalFinishers = 5000,
                ageGroup = "M40",
                placeAgeGroup = 12,
                totalAgeGroupFinishers = 600,
                bibNumber = "A101",
                resultsUrl = "https://results.example.org/city-marathon"
            )
        )
        repo.upsertRaceResult(
            RaceResult(
                workoutId = w2,
                bSport = "RUN",
                sportId = null,
                raceDate = "2026-09-21 10:00:00",
                eventName = "Null Sport Race",
                distanceCategory = RaceDistanceCategory.CAT_10K,
                officialDistanceM = 10000.0,
                officialTimeMs = 2_400_000L
            )
        )

        val backupFile = BackupManager.createBackup(context)!!
        val fullRestoreArchive = File(context.cacheDir, "race_full_restore.attbackup")
        val incrementalArchive = File(context.cacheDir, "race_incremental.attbackup")
        backupFile.copyTo(fullRestoreArchive, overwrite = true)
        backupFile.copyTo(incrementalArchive, overwrite = true)

        // 1. Full wipe & restore preserves RaceResults intact inside WorkoutSummaries.db
        DatabaseConnectionManager.quiesceAllDatabases(context, closeConnections = true)
        cleanupDatabases()
        MigrationEngine.appRestarter = {}
        assertTrue(MigrationEngine.performFullRestore(context, fullRestoreArchive))
        val restoredW1 = repo.getRaceResultForWorkout(w1)
        assertNotNull("Full restore must preserve RaceResults", restoredW1)
        assertEquals(42195.0, restoredW1!!.officialDistanceM!!, 0.001)
        assertEquals(10_800_250L, restoredW1.officialTimeMs)
        assertEquals("A101", restoredW1.bibNumber)
        assertNull("Full restore must preserve SQL NULL sportId", repo.getRaceResultForWorkout(w2)?.sportId)

        // 2. Wipe summaries and test incremental ImportEngine merge with sportId remapping & NULL sportId preservation
        summariesMgr.database.delete(RaceResultsSchema.TABLE, null, null)
        summariesMgr.database.delete(WorkoutSummaries.TABLE, null, null)
        val imported = ImportEngine.performIncrementalImport(
            context = context,
            backupFile = incrementalArchive,
            sportTypeMapping = mapOf(1L to 7L),
            equipmentMapping = emptyMap()
        )
        assertEquals(
            "Both workouts must import incrementally (logs=${org.robolectric.shadows.ShadowLog.getLogsForTag("ImportEngine").map { "${it.msg}:${it.throwable}" }})",
            2,
            imported
        )

        val mergedAll = repo.getAllRaceResults()
        assertEquals("Both linked RaceResults must merge incrementally", 2, mergedAll.size)
        val mergedCity = mergedAll.first { it.eventName == "City Marathon" }
        val mergedNullSport = mergedAll.first { it.eventName == "Null Sport Race" }
        assertEquals("sportId must remap via sportTypeMapping", 7L, mergedCity.sportId)
        assertEquals(99, mergedCity.placeOverall)
        assertNull("SQL NULL sportId must stay NULL during incremental merge", mergedNullSport.sportId)
        assertEquals(2_400_000L, mergedNullSport.officialTimeMs)

        // 3. Pre-v33 source DB lacking RaceResults table skips copyRaceResultRow without error
        val legacySrcDb = context.openOrCreateDatabase("legacy_pre_v33_src.db", Context.MODE_PRIVATE, null)
        try {
            com.atrainingtracker.trainingtracker.database.IncrementalBackupImportStore
                .copyLinkedRaceResultRow(legacySrcDb, summariesMgr.database, 1L, mergedCity.workoutId!!, emptyMap())
        } finally {
            legacySrcDb.close()
            context.deleteDatabase("legacy_pre_v33_src.db")
        }
        WorkoutRepository.resetForTesting(null)
    }

    @Test
    fun testFullRestoreAndRepeatedIncrementalMerge_roundTripsStandaloneRaceResultsWithoutDuplicates_TST_REV_026_3() {
        val summariesMgr = WorkoutSummariesDatabaseManager.getInstance(context)
        val repo = WorkoutRepository.getInstance(context)
        WorkoutSamplesDatabaseManager.getInstance(context).database
        LapsDatabaseManager.getInstance(context).database
        SportTypeDatabaseManager.getInstance(context).database
        EquipmentDbHelper(context).writableDatabase.close()

        val standalone1Id = repo.upsertRaceResult(
            RaceResult(
                workoutId = null,
                bSport = "RUN",
                raceDate = "2018-09-16",
                eventName = "Berlin Marathon 2018",
                distanceCategory = RaceDistanceCategory.CAT_MARATHON,
                officialDistanceM = 42_195.0,
                officialTimeMs = 11_340_000L,
                placeOverall = 210,
                totalFinishers = 40_000,
                ageGroup = "M35-39",
                placeAgeGroup = 3,
                totalAgeGroupFinishers = 4_200,
                bibNumber = "12890",
                resultsUrl = "https://results.example.org/2018/12890",
                notes = "First sub-3:10 marathon"
            )
        )
        val standalone2Id = repo.upsertRaceResult(
            RaceResult(
                workoutId = null,
                bSport = "BIKE",
                raceDate = "2019-06-09",
                eventName = "Alpen Gran Fondo",
                distanceCategory = RaceDistanceCategory.CAT_CUSTOM,
                officialDistanceM = 135_000.0,
                officialTimeMs = 15_600_000L,
                notes = "Rain over the final pass"
            )
        )
        assertTrue(standalone1Id > 0L && standalone2Id > 0L)

        val backupFile = BackupManager.createBackup(context)!!
        val fullRestoreArchive = File(context.cacheDir, "standalone_race_full.attbackup")
        val incrementalArchive = File(context.cacheDir, "standalone_race_merge.attbackup")
        backupFile.copyTo(fullRestoreArchive, overwrite = true)
        backupFile.copyTo(incrementalArchive, overwrite = true)

        // 1. Full restore preserves both standalone workout_id IS NULL rows and notes intact
        DatabaseConnectionManager.quiesceAllDatabases(context, closeConnections = true)
        cleanupDatabases()
        MigrationEngine.appRestarter = {}
        assertTrue(MigrationEngine.performFullRestore(context, fullRestoreArchive))
        val afterFullRestore = repo.getAllRaceResults()
        assertEquals(2, afterFullRestore.size)
        assertTrue(afterFullRestore.all { it.workoutId == null })
        val restoredBerlin = afterFullRestore.first { it.eventName == "Berlin Marathon 2018" }
        assertEquals("First sub-3:10 marathon", restoredBerlin.notes)
        assertEquals(42_195.0, restoredBerlin.officialDistanceM!!, 0.001)
        assertEquals(210, restoredBerlin.placeOverall)

        // 2. Wipe RaceResults and merge incrementally -> imports both standalone rows cleanly
        summariesMgr.database.delete(RaceResultsSchema.TABLE, null, null)
        assertTrue(repo.getAllRaceResults().isEmpty())

        ImportEngine.performIncrementalImport(
            context = context,
            backupFile = incrementalArchive,
            sportTypeMapping = emptyMap(),
            equipmentMapping = emptyMap()
        )
        val afterFirstMerge = repo.getAllRaceResults()
        assertEquals("First incremental merge must import both standalone RaceResults", 2, afterFirstMerge.size)
        assertTrue(afterFirstMerge.all { it.workoutId == null })
        assertEquals(
            "First sub-3:10 marathon",
            afterFirstMerge.first { it.eventName == "Berlin Marathon 2018" }.notes
        )
        assertEquals(
            "Rain over the final pass",
            afterFirstMerge.first { it.eventName == "Alpen Gran Fondo" }.notes
        )

        // 3. Re-running incremental merge against the same archive MUST insert 0 duplicates
        ImportEngine.performIncrementalImport(
            context = context,
            backupFile = incrementalArchive,
            sportTypeMapping = emptyMap(),
            equipmentMapping = emptyMap()
        )
        val afterSecondMerge = repo.getAllRaceResults()
        assertEquals("Repeated incremental merge must deduplicate standalone RaceResults (0 duplicates)", 2, afterSecondMerge.size)
        WorkoutRepository.resetForTesting(null)
    }

    @Test
    fun testFullRestoreAndIncrementalImport_preservesRestoredPrefsAndBackfillsPowerPeaksInSession_TST_DAT_052_4() {
        val summariesMgr = WorkoutSummariesDatabaseManager.getInstance(context)
        val samplesMgr = WorkoutSamplesDatabaseManager.getInstance(context)
        val baseName = "2026-10-05_08-00-00"
        val workoutId = insertSampleWorkout(summariesMgr.database, baseName, "Legacy Power Ride")
        summariesMgr.updateExtremaValue(
            summariesMgr.database,
            workoutId,
            com.atrainingtracker.banalservice.sensor.SensorType.POWER,
            com.atrainingtracker.trainingtracker.database.ExtremaType.MAX,
            400.0,
            null
        )
        samplesMgr.createNewTable(baseName, listOf(com.atrainingtracker.banalservice.sensor.SensorType.POWER))
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseName)
        val samplesDb = samplesMgr.database
        val startEpoch = 1_760_000_000L
        val fmt = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(java.time.ZoneOffset.UTC)
        samplesDb.beginTransaction()
        try {
            for (i in 0 until 60) {
                val row = ContentValues().apply {
                    put(WorkoutSamplesDbHelper.TIME, fmt.format(java.time.Instant.ofEpochSecond(startEpoch + i)))
                    put(com.atrainingtracker.banalservice.sensor.SensorType.POWER.name, 340.0)
                }
                samplesDb.insertOrThrow(tableName, null, row)
            }
            samplesDb.setTransactionSuccessful()
        } finally {
            samplesDb.endTransaction()
        }
        LapsDatabaseManager.getInstance(context).database
        SportTypeDatabaseManager.getInstance(context).database
        EquipmentDbHelper(context).writableDatabase.close()

        // Seed a restored preference file in backup to verify full restore does not clobber restored prefs
        // and does not inject any power-peak marker key into SharedPreferences XML.
        val userPrefs = context.getSharedPreferences("cycle_power_prefs", Context.MODE_PRIVATE)
        assertTrue(userPrefs.edit().putString("restored_metric_key", "metric_v2").commit())

        val backupFile = BackupManager.createBackup(context)!!
        val fullRestoreArchive = File(context.cacheDir, "power_full_restore.attbackup")
        val incrementalArchive = File(context.cacheDir, "power_incremental.attbackup")
        backupFile.copyTo(fullRestoreArchive, overwrite = true)
        backupFile.copyTo(incrementalArchive, overwrite = true)

        // 1. Mutate live in-memory prefs to stale value before full restore
        assertTrue(userPrefs.edit().putString("restored_metric_key", "stale_pre_restore").commit())
        DatabaseConnectionManager.quiesceAllDatabases(context, closeConnections = true)
        cleanupDatabases()
        File(context.applicationInfo.dataDir, "shared_prefs").deleteRecursively()

        MigrationEngine.appRestarter = {}
        assertTrue(MigrationEngine.performFullRestore(context, fullRestoreArchive))

        val markerFile = com.atrainingtracker.trainingtracker.database.DatabaseBackfillManager
            .getPowerPeakBackfillAfterRestoreMarkerFile(context)
        assertNotNull(markerFile)
        assertTrue("Full restore must synchronously persist dedicated marker file in filesDir", markerFile!!.exists())

        val sharedPrefsDir = File(context.applicationInfo.dataDir, "shared_prefs")
        val restoredUserPrefsXml = File(sharedPrefsDir, "cycle_power_prefs.xml")
        assertTrue("Restored shared_prefs XML must exist", restoredUserPrefsXml.exists())
        val xmlText = restoredUserPrefsXml.readText(Charsets.UTF_8)
        assertTrue("Restored shared_prefs XML must preserve backup value", xmlText.contains("metric_v2"))
        assertTrue("Restored shared_prefs XML must not be clobbered by stale value", !xmlText.contains("stale_pre_restore"))
        val defaultPrefsXml = File(sharedPrefsDir, "${context.packageName}_preferences.xml")
        if (defaultPrefsXml.exists()) {
            assertTrue(
                "Default shared_prefs XML must not contain any power-peak backfill marker key",
                !defaultPrefsXml.readText(Charsets.UTF_8).contains("power_peak_backfill")
            )
        }

        // 2. Wipe local summaries/samples and perform incremental merge (no app restart)
        summariesMgr.database.delete(WorkoutSummaries.TABLE_EXTREMA_VALUES, null, null)
        summariesMgr.database.delete(WorkoutSummaries.TABLE_ACCUMULATED_SENSORS, null, null)
        summariesMgr.database.delete(WorkoutSummaries.TABLE, null, null)
        samplesMgr.deleteWorkout(baseName)
        markerFile.delete()

        val repo = WorkoutRepository.getInstance(context)
        val emittedEvents = java.util.concurrent.CopyOnWriteArrayList<com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutMutationEvent>()
        val collectJob = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined).launch {
            repo.workoutMutationEvents.collect { emittedEvents.add(it) }
        }
        try {
            val imported = ImportEngine.performIncrementalImport(
                context = context,
                backupFile = incrementalArchive,
                sportTypeMapping = emptyMap(),
                equipmentMapping = emptyMap()
            )
            assertEquals("Legacy power workout must merge incrementally", 1, imported)

            val benchmarks = summariesMgr.historicalPowerBenchmarks
            assertNotNull("5s PR must be backfilled immediately in-session", benchmarks[5])
            assertEquals("5s PR must be backfilled immediately in-session", 340.0, benchmarks[5]!!, 0.01)
            assertEquals("1m PR must be backfilled immediately in-session", 340.0, benchmarks[60]!!, 0.01)
            assertTrue(
                "Incremental merge backfill must emit WorkoutMutationEvent.Finalized for live cockpit refresh",
                emittedEvents.any { it is com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutMutationEvent.Finalized }
            )
            assertTrue("Marker file must be cleared after clean in-session backfill", !markerFile.exists())
        } finally {
            collectJob.cancel()
            WorkoutRepository.resetForTesting(null)
        }
    }

    @Tst("TST-REV-027.1")
    @Test
    fun testTriathlonSplitsFullRestoreAndIncrementalImportRoundTrip_tstRev027_1() {
        val summariesMgr = WorkoutSummariesDatabaseManager.getInstance(context)
        val repo = WorkoutRepository.getInstance(context)
        val linkedWorkoutId = insertSampleWorkout(
            summariesMgr.database,
            "2026-07-05_07-00-00",
            "Challenge Roth 2026"
        )
        WorkoutSamplesDatabaseManager.getInstance(context).database
        LapsDatabaseManager.getInstance(context).database
        SportTypeDatabaseManager.getInstance(context).database
        EquipmentDbHelper(context).writableDatabase.close()

        val fullSplits = TriathlonSplits(
            swimTimeMs = 3_900_000L,
            swimDistanceM = 3_800.0,
            t1TimeMs = 240_000L,
            bikeTimeMs = 18_900_000L,
            bikeDistanceM = 180_000.0,
            t2TimeMs = 180_000L,
            runTimeMs = 12_600_000L,
            runDistanceM = 42_200.0
        )
        val partialSplits = TriathlonSplits(
            swimTimeMs = 840_000L,
            swimDistanceM = 750.0,
            runTimeMs = 1_320_000L
        )
        repo.upsertRaceResult(
            RaceResult(
                workoutId = linkedWorkoutId,
                bSport = RaceSportType.TRIATHLON.storageKey,
                raceDate = "2026-07-05 07:00:00",
                eventName = "Challenge Roth 2026",
                distanceCategory = RaceDistanceCategory.CAT_TRI_FULL,
                officialDistanceM = RaceDistanceCategory.DIST_TRI_FULL_TOTAL_M,
                officialTimeMs = 35_820_000L,
                triathlonSplits = fullSplits
            )
        )
        repo.upsertRaceResult(
            RaceResult(
                workoutId = null,
                bSport = RaceSportType.TRIATHLON.storageKey,
                raceDate = "2025-06-15",
                eventName = "City Sprint Tri",
                distanceCategory = RaceDistanceCategory.CAT_TRI_SPRINT,
                officialDistanceM = RaceDistanceCategory.DIST_TRI_SPRINT_TOTAL_M,
                officialTimeMs = 4_200_000L,
                triathlonSplits = partialSplits
            )
        )

        val backupFile = BackupManager.createBackup(context)!!
        val fullRestoreArchive = File(context.cacheDir, "triathlon_full_restore.attbackup")
        val incrementalArchive = File(context.cacheDir, "triathlon_incremental.attbackup")
        backupFile.copyTo(fullRestoreArchive, overwrite = true)
        backupFile.copyTo(incrementalArchive, overwrite = true)

        // 1. Full restore preserves linked & standalone Triathlon rows + all 8 split columns
        DatabaseConnectionManager.quiesceAllDatabases(context, closeConnections = true)
        cleanupDatabases()
        MigrationEngine.appRestarter = {}
        assertTrue(MigrationEngine.performFullRestore(context, fullRestoreArchive))

        val afterFullRestore = repo.getAllRaceResults()
        assertEquals(2, afterFullRestore.size)
        val restoredLinked = afterFullRestore.single { it.eventName == "Challenge Roth 2026" }
        assertEquals(RaceSportType.TRIATHLON.storageKey, restoredLinked.bSport)
        assertEquals(fullSplits, restoredLinked.triathlonSplits)
        val restoredStandalone = afterFullRestore.single { it.eventName == "City Sprint Tri" }
        assertNull(restoredStandalone.workoutId)
        assertEquals(partialSplits, restoredStandalone.triathlonSplits)

        // 2. Wipe local tables and verify incremental merge + repeat deduplication
        summariesMgr.database.delete(RaceResultsSchema.TABLE, null, null)
        summariesMgr.database.delete(WorkoutSummaries.TABLE, null, null)
        assertTrue(repo.getAllRaceResults().isEmpty())

        ImportEngine.performIncrementalImport(
            context = context,
            backupFile = incrementalArchive,
            sportTypeMapping = emptyMap(),
            equipmentMapping = emptyMap()
        )
        val afterFirstMerge = repo.getAllRaceResults()
        assertEquals(2, afterFirstMerge.size)
        assertEquals(fullSplits, afterFirstMerge.single { it.eventName == "Challenge Roth 2026" }.triathlonSplits)
        assertEquals(partialSplits, afterFirstMerge.single { it.eventName == "City Sprint Tri" }.triathlonSplits)

        ImportEngine.performIncrementalImport(
            context = context,
            backupFile = incrementalArchive,
            sportTypeMapping = emptyMap(),
            equipmentMapping = emptyMap()
        )
        assertEquals(
            "Repeat incremental merge must deduplicate both linked and standalone Triathlon rows",
            2,
            repo.getAllRaceResults().size
        )
        WorkoutRepository.resetForTesting(null)
    }

    @Tst("TST-SET-144.1")
    @Test
    fun testFullBackupRestore_preservesConfiguredGcSubSport_tstSet144_1() {
        val summariesMgr = WorkoutSummariesDatabaseManager.getInstance(context)
        assertTrue(insertSampleWorkout(summariesMgr.database, "2026-08-03_09-00-00", "SubSport Ride") > 0L)
        WorkoutSamplesDatabaseManager.getInstance(context).database
        LapsDatabaseManager.getInstance(context).database
        EquipmentDbHelper(context).writableDatabase.close()
        val sportMgr = SportTypeDatabaseManager.getInstance(context)
        assertTrue(sportMgr.updateGcSubSport(3L, "Road"))
        assertTrue(sportMgr.updateGcSubSport(1L, "Indoor Rowing"))

        val backupFile = BackupManager.createBackup(context)!!
        val archiveCopy = File(context.cacheDir, "gc_subsport_restore.attbackup")
        backupFile.copyTo(archiveCopy, overwrite = true)

        DatabaseConnectionManager.quiesceAllDatabases(context, closeConnections = true)
        cleanupDatabases()
        MigrationEngine.appRestarter = {}
        assertTrue(MigrationEngine.performFullRestore(context, archiveCopy))

        assertEquals("Road", sportMgr.getGcSubSport(3L))
        assertEquals("Indoor Rowing", sportMgr.getGcSubSport(1L))
        assertEquals("Mountain", sportMgr.getGcSubSport(5L))
        assertEquals("Gravel Cycling", sportMgr.getGcSubSport(6L))
        assertEquals("Hiking", sportMgr.getGcSubSport(7L))
    }
}
