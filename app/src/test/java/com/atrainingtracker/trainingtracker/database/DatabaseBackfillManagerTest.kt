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
import android.provider.BaseColumns
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.testutil.RealSqliteTestHelper
import com.atrainingtracker.trainingtracker.database.WorkoutClusterDatabaseManager.WorkoutClusterContract
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.dataStore
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.PolyUtil
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Verification suite for DatabaseBackfillManager (TST-MIG-043.5, TST-MIG-043.6, REQ-MIG-046.2, REQ-MIG-046.3).
 * Verifies off-upgrade idempotent convergence, interruption safety, and DAL graceful fallback.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DatabaseBackfillManagerTest {

    private lateinit var context: Context
    private lateinit var summariesDb: SQLiteDatabase
    private lateinit var clusterDb: SQLiteDatabase

    private var testDataStoreFile: java.io.File? = null

    private fun resetAndDeleteDatabases() {
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        WorkoutClusterDatabaseManager.resetForTesting(null)
        com.atrainingtracker.trainingtracker.settings.SettingsDataStore.setInstanceForTesting(null)
        context.deleteDatabase(WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper.DB_NAME)
        context.deleteDatabase(WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.DB_NAME)
        context.deleteDatabase(WorkoutClusterDatabaseManager.DB_NAME)
        testDataStoreFile?.delete()
        testDataStoreFile = null
        DatabaseBackfillManager.getPowerPeakBackfillAfterRestoreMarkerFile(context)?.delete()
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit()
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        resetAndDeleteDatabases()

        val dsFile = java.io.File(context.cacheDir, "backfill_test_${java.util.UUID.randomUUID()}.preferences_pb")
        testDataStoreFile = dsFile
        val isolatedDataStore = androidx.datastore.preferences.core.PreferenceDataStoreFactory.create(
            produceFile = { dsFile }
        )
        com.atrainingtracker.trainingtracker.settings.SettingsDataStore.setInstanceForTesting(
            com.atrainingtracker.trainingtracker.settings.SettingsDataStore.createForTesting(
                context = context,
                dataStore = isolatedDataStore
            )
        )

        summariesDb = WorkoutSummariesDatabaseManager.getInstance(context).database
        clusterDb = WorkoutClusterDatabaseManager.getInstance(context).getDatabase()

        // Clean tables
        summariesDb.delete(WorkoutSummaries.TABLE, null, null)
        summariesDb.delete(WorkoutSummaries.TABLE_EXTREMA_VALUES, null, null)
        clusterDb.delete(WorkoutClusterContract.TABLE_NAME, null, null)
    }

    @After
    fun tearDown() {
        resetAndDeleteDatabases()
    }

    @Test
    fun testHasPendingBackfillsDetectsUnpopulatedData() {
        // When tables are empty, hasPendingSpatialBounds is false
        assertFalse(DatabaseBackfillManager.hasPendingSpatialBounds(summariesDb))

        // Insert workout with mapPolyline but missing spatial bounds
        val points = listOf(LatLng(48.137, 11.575), LatLng(48.140, 11.580))
        val polyline = PolyUtil.encode(points)

        val cv = ContentValues().apply {
            put(WorkoutSummaries.WORKOUT_NAME, "Test Polyline Workout")
            put(WorkoutSummaries.MAP_POLYLINE, polyline)
            putNull(WorkoutSummaries.BOUND_MIN_LAT)
            putNull(WorkoutSummaries.BOUND_MIN_LNG)
            putNull(WorkoutSummaries.BOUND_MAX_LAT)
            putNull(WorkoutSummaries.BOUND_MAX_LNG)
        }
        summariesDb.insertOrThrow(WorkoutSummaries.TABLE, null, cv)

        assertTrue("hasPendingSpatialBounds must detect missing bounding box", DatabaseBackfillManager.hasPendingSpatialBounds(summariesDb))
        assertTrue("hasPendingBackfills must return true when unpopulated data exists", DatabaseBackfillManager.hasPendingBackfills(context))
    }

    @Test
    fun testExecutePendingBackfillsConvergesAndIsIdempotent() = runBlocking {
        // Insert 2 workouts:
        // Workout 1 has polyline, missing spatial bounds
        val points = listOf(LatLng(48.100, 11.500), LatLng(48.200, 11.600))
        val polyline = PolyUtil.encode(points)

        val cv1 = ContentValues().apply {
            put(WorkoutSummaries.WORKOUT_NAME, "Workout With Polyline")
            put(WorkoutSummaries.MAP_POLYLINE, polyline)
            putNull(WorkoutSummaries.BOUND_MIN_LAT)
            putNull(WorkoutSummaries.BOUND_MAX_LAT)
        }
        val id1 = summariesDb.insertOrThrow(WorkoutSummaries.TABLE, null, cv1)

        // Workout 2 has null polyline (e.g. indoor workout)
        val cv2 = ContentValues().apply {
            put(WorkoutSummaries.WORKOUT_NAME, "Indoor Workout")
            put(WorkoutSummaries.MAP_POLYLINE, "")
        }
        summariesDb.insertOrThrow(WorkoutSummaries.TABLE, null, cv2)

        assertTrue(DatabaseBackfillManager.hasPendingSpatialBounds(summariesDb))

        // Execute backfill
        DatabaseBackfillManager.executePendingBackfills(context)

        // Verify Workout 1 spatial bounds were populated
        summariesDb.query(WorkoutSummaries.TABLE, null, "${WorkoutSummaries.C_ID} = ?", arrayOf(id1.toString()), null, null, null).use { cursor ->
            assertTrue(cursor.moveToFirst())
            val minLatIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.BOUND_MIN_LAT)
            val maxLatIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.BOUND_MAX_LAT)
            val minLngIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.BOUND_MIN_LNG)
            val maxLngIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.BOUND_MAX_LNG)

            assertFalse("boundMinLat should be populated", cursor.isNull(minLatIdx))
            assertFalse("boundMaxLat should be populated", cursor.isNull(maxLatIdx))
            assertEquals(48.100, cursor.getDouble(minLatIdx), 0.001)
            assertEquals(48.200, cursor.getDouble(maxLatIdx), 0.001)
            assertEquals(11.500, cursor.getDouble(minLngIdx), 0.001)
            assertEquals(11.600, cursor.getDouble(maxLngIdx), 0.001)
        }

        // Verify spatial bounds pending state is now false
        assertFalse(DatabaseBackfillManager.hasPendingSpatialBounds(summariesDb))

        // Idempotency: execute backfill a second time - must not crash or alter values
        DatabaseBackfillManager.executePendingBackfills(context)

        summariesDb.query(WorkoutSummaries.TABLE, null, "${WorkoutSummaries.C_ID} = ?", arrayOf(id1.toString()), null, null, null).use { cursor ->
            assertTrue(cursor.moveToFirst())
            val minLatIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.BOUND_MIN_LAT)
            assertEquals(48.100, cursor.getDouble(minLatIdx), 0.001)
        }
    }

    @Test
    fun testDalGracefulFallbackOnUnmigratedRows() {
        // Insert workout with null spatial bounds and empty streams
        val cv = ContentValues().apply {
            put(WorkoutSummaries.WORKOUT_NAME, "Unmigrated Workout")
            putNull(WorkoutSummaries.BOUND_MIN_LAT)
            putNull(WorkoutSummaries.BOUND_MAX_LAT)
            putNull(WorkoutSummaries.DISTANCE_STREAM)
            putNull(WorkoutSummaries.ALTITUDE_STREAM)
        }
        val id = summariesDb.insertOrThrow(WorkoutSummaries.TABLE, null, cv)

        val manager = WorkoutSummariesDatabaseManager.getInstance(context)

        // Reading summary row via internally-closed queryWorkoutById must not throw NPE or crash
        val readResult = manager.queryWorkoutById(id) { cursor ->
            val name = cursor.getString(cursor.getColumnIndexOrThrow(WorkoutSummaries.WORKOUT_NAME))
            val minLatIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.BOUND_MIN_LAT)
            name to cursor.isNull(minLatIdx)
        }
        assertNotNull("Workout query result should not be null", readResult)
        assertEquals("Unmigrated Workout", readResult!!.first)
        assertTrue("boundMinLat should be null for unmigrated workout", readResult.second)
    }

    @Test
    fun testSingletonResetClosesDatabaseHandleAndReopensCleanly() {
        val firstSummariesManager = WorkoutSummariesDatabaseManager.getInstance(context)
        val firstClusterManager = WorkoutClusterDatabaseManager.getInstance(context)
        assertTrue(firstSummariesManager.isDatabaseOpen())
        assertTrue(firstClusterManager.getDatabase().isOpen)

        // Resetting singletons must close previously held SQLite handles without throwing on reopen
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        WorkoutClusterDatabaseManager.resetForTesting(null)

        assertFalse("Old WorkoutSummariesDatabaseManager handle must be closed on singleton reset", firstSummariesManager.isDatabaseOpen())

        val reopenedSummariesManager = WorkoutSummariesDatabaseManager.getInstance(context)
        val reopenedClusterManager = WorkoutClusterDatabaseManager.getInstance(context)
        assertNotSame(firstSummariesManager, reopenedSummariesManager)
        assertNotSame(firstClusterManager, reopenedClusterManager)
        assertTrue(reopenedSummariesManager.database.isOpen)
        assertTrue(reopenedClusterManager.getDatabase().isOpen)
    }

    private fun seedPowerWorkout(
        baseFileName: String,
        powerSamples: List<Double?>,
        createSamplesTable: Boolean = true,
        preSeedPowerPeak5s: Double? = null
    ): Long {
        val cv = ContentValues().apply {
            put(WorkoutSummaries.WORKOUT_NAME, "Power $baseFileName")
            put(WorkoutSummaries.FILE_BASE_NAME, baseFileName)
            put(WorkoutSummaries.FINISHED, 1)
            put(WorkoutSummaries.B_SPORT, "BIKE")
        }
        val workoutId = summariesDb.insertOrThrow(WorkoutSummaries.TABLE, null, cv)
        val summariesMgr = WorkoutSummariesDatabaseManager.getInstance(context)
        summariesMgr.updateExtremaValue(summariesDb, workoutId, com.atrainingtracker.banalservice.sensor.SensorType.POWER, ExtremaType.MAX, 500.0, null)
        if (preSeedPowerPeak5s != null) {
            summariesMgr.updateExtremaValue(
                summariesDb,
                workoutId,
                com.atrainingtracker.banalservice.sensor.SensorType.POWER_PEAK_5S,
                ExtremaType.MAX,
                preSeedPowerPeak5s,
                null
            )
        }
        if (createSamplesTable) {
            val samplesMgr = WorkoutSamplesDatabaseManager.getInstance(context)
            samplesMgr.createNewTable(baseFileName, listOf(com.atrainingtracker.banalservice.sensor.SensorType.POWER))
            val samplesDb = samplesMgr.database
            val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
            val startEpoch = 1_730_000_000L
            val fmt = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(java.time.ZoneOffset.UTC)
            samplesDb.beginTransaction()
            try {
                for (i in powerSamples.indices) {
                    val row = ContentValues().apply {
                        put(WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.TIME, fmt.format(java.time.Instant.ofEpochSecond(startEpoch + i)))
                        val p = powerSamples[i]
                        if (p != null) put(com.atrainingtracker.banalservice.sensor.SensorType.POWER.name, p)
                    }
                    samplesDb.insertOrThrow(tableName, null, row)
                }
                samplesDb.setTransactionSuccessful()
            } finally {
                samplesDb.endTransaction()
            }
        }
        return workoutId
    }

    @Test
    fun testHistoricalPowerPeakBackfill_batchesIdempotentlyHonorsFlagAndRestoreRetrigger_TST_DAT_052_4() = runBlocking {
        // Seed 27 historical power workouts (> BATCH_SIZE = 25):
        // - 25 short 60s rides (200W + index*5W)
        // - 1 long 1205s ride with a 15126W glitch spike at index 5 alongside 310W pedaling
        // - 1 workout missing its samples table (must skip cleanly without failing batch)
        // - 1 already-backfilled workout (simulating mid-run crash resume via NOT EXISTS)
        for (i in 1..25) {
            seedPowerWorkout("hist_short_$i", List(60) { 200.0 + i * 5.0 })
        }
        val longSamples = (0 until 1205).map { idx -> if (idx == 5) 15_126.0 else 310.0 }
        val longId = seedPowerWorkout("hist_long", longSamples)
        seedPowerWorkout("hist_missing_table", emptyList(), createSamplesTable = false)
        val alreadyDoneId = seedPowerWorkout("hist_preseeded", List(10) { 450.0 }, preSeedPowerPeak5s = 444.0)

        assertTrue(DatabaseBackfillManager.hasPendingHistoricalPowerPeaks(summariesDb))

        var callbackCount = 0
        val updatedFirst = DatabaseBackfillManager.backfillHistoricalPowerPeaksIfPending(context) { callbackCount++ }
        assertEquals(26, updatedFirst)
        assertEquals(1, callbackCount)

        val settings = com.atrainingtracker.trainingtracker.settings.SettingsDataStore.getInstance(context)
        assertTrue("DataStore completion flag must be persisted", settings.isHistoricalPowerPeakBackfillCompleted())

        val summariesMgr = WorkoutSummariesDatabaseManager.getInstance(context)
        val benchmarks = summariesMgr.historicalPowerBenchmarks
        assertEquals(444.0, benchmarks[5]!!, 0.01) // pre-seeded workout preserved untouched (crash-resume idempotency)
        assertEquals(325.0, benchmarks[60]!!, 0.01) // 200 + 25*5 = 325W
        assertEquals(310.0, benchmarks[300]!!, 0.5)
        assertEquals(310.0, benchmarks[1200]!!, 0.5)

        // AccumulatedSensors 3-way parity on backfilled workout
        val acc = summariesMgr.getAccumulatedSensorTypes(longId)
        assertTrue(
            acc.containsAll(
                listOf(
                    com.atrainingtracker.banalservice.sensor.SensorType.POWER_PEAK_5S,
                    com.atrainingtracker.banalservice.sensor.SensorType.POWER_PEAK_1M,
                    com.atrainingtracker.banalservice.sensor.SensorType.POWER_PEAK_5M,
                    com.atrainingtracker.banalservice.sensor.SensorType.POWER_PEAK_20M
                )
            )
        )
        assertEquals(444.0, summariesMgr.getExtremaValue(alreadyDoneId, com.atrainingtracker.banalservice.sensor.SensorType.POWER_PEAK_5S, ExtremaType.MAX)!!, 0.01)

        // Second run: O(1) DataStore flag skip, zero updates, zero duplicate rows
        val countBefore = summariesDb.rawQuery(
            "SELECT COUNT(*) FROM ${WorkoutSummaries.TABLE_EXTREMA_VALUES} WHERE ${WorkoutSummaries.SENSOR_TYPE} LIKE 'POWER_PEAK_%'",
            null
        ).use { c -> c.moveToFirst(); c.getInt(0) }
        val updatedSecond = DatabaseBackfillManager.backfillHistoricalPowerPeaksIfPending(context) { callbackCount++ }
        assertEquals(0, updatedSecond)
        assertEquals(1, callbackCount)
        val countAfter = summariesDb.rawQuery(
            "SELECT COUNT(*) FROM ${WorkoutSummaries.TABLE_EXTREMA_VALUES} WHERE ${WorkoutSummaries.SENSOR_TYPE} LIKE 'POWER_PEAK_%'",
            null
        ).use { c -> c.moveToFirst(); c.getInt(0) }
        assertEquals(countBefore, countAfter)

        // Post-.attbackup restore marker re-triggers backfill for a newly restored legacy workout even while DataStore flag is true
        seedPowerWorkout("hist_restored_legacy", List(10) { 615.0 })
        DatabaseBackfillManager.markHistoricalPowerPeakBackfillRequiredAfterRestore(context)
        val updatedAfterRestore = DatabaseBackfillManager.backfillHistoricalPowerPeaksIfPending(context) { callbackCount++ }
        assertEquals(1, updatedAfterRestore)
        assertEquals(2, callbackCount)
        assertEquals(615.0, summariesMgr.historicalPowerBenchmarks[5]!!, 0.01)
    }

    @Test
    fun testGetHistoricalPowerBenchmarks_filtersCorruptedSpikesAndNonMaxWithoutShadowingValidPr_TST_DAT_052_5() {
        val summariesMgr = WorkoutSummariesDatabaseManager.getInstance(context)
        for (id in 1L..5L) {
            summariesDb.execSQL(
                "INSERT INTO ${WorkoutSummaries.TABLE} (${WorkoutSummaries.C_ID}, ${WorkoutSummaries.FILE_BASE_NAME}, " +
                    "${WorkoutSummaries.FINISHED}) VALUES ($id, 'mmp_bench_$id', 1)"
            )
        }
        summariesMgr.updateExtremaValue(summariesDb, 1L, com.atrainingtracker.banalservice.sensor.SensorType.POWER_PEAK_5S, ExtremaType.MAX, 15_126.0, null)
        summariesMgr.updateExtremaValue(summariesDb, 2L, com.atrainingtracker.banalservice.sensor.SensorType.POWER_PEAK_5S, ExtremaType.MIN, 1_100.0, null)
        summariesMgr.updateExtremaValue(summariesDb, 3L, com.atrainingtracker.banalservice.sensor.SensorType.POWER_PEAK_5S, ExtremaType.MAX, 920.0, null)
        val sensor1m = com.atrainingtracker.banalservice.sensor.SensorType.POWER_PEAK_1M
        val sensor5m = com.atrainingtracker.banalservice.sensor.SensorType.POWER_PEAK_5M
        summariesMgr.updateExtremaValue(summariesDb, 4L, sensor1m, ExtremaType.MAX, 1_200.0, null)
        summariesMgr.updateExtremaValue(summariesDb, 5L, sensor5m, ExtremaType.MAX, 700.1, null)

        val benchmarks = summariesMgr.historicalPowerBenchmarks
        assertEquals(920.0, benchmarks[5]!!, 0.001)
        assertEquals(1_200.0, benchmarks[60]!!, 0.001)
        assertFalse("Corrupt 700.1W 5m row above REQ-DAT-053.1 ceiling must be excluded", benchmarks.containsKey(300))
    }

    @Test
    fun testPostRestoreMarkerFile_preservesSwappedSharedPrefsXmlAndPersistsMarker_TST_DAT_052_4() {
        // 1. Prime cached in-memory DefaultSharedPreferences with stale pre-restore state
        val stalePrefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
        assertTrue(stalePrefs.edit().putString("athlete_unit_pref", "pre_restore_stale").commit())

        // 2. Simulate MigrationEngine swapping shared_prefs/<pkg>_preferences.xml on disk
        val sharedPrefsDir = java.io.File(context.applicationInfo.dataDir, "shared_prefs")
        sharedPrefsDir.mkdirs()
        val defaultPrefsXml = java.io.File(sharedPrefsDir, "${context.packageName}_preferences.xml")
        val restoredXmlContent = """<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <string name="athlete_unit_pref">restored_from_backup</string>
</map>
"""
        defaultPrefsXml.writeText(restoredXmlContent, Charsets.UTF_8)

        // 3. Write post-restore backfill marker (must write dedicated filesDir flag, NEVER touch SharedPreferences)
        DatabaseBackfillManager.markHistoricalPowerPeakBackfillRequiredAfterRestore(context)

        val markerFile = DatabaseBackfillManager.getPowerPeakBackfillAfterRestoreMarkerFile(context)
        assertNotNull(markerFile)
        assertTrue("Dedicated marker file must exist synchronously on disk", markerFile!!.exists())
        val onDiskXmlAfter = defaultPrefsXml.readText(Charsets.UTF_8)
        assertTrue(
            "Restored shared_prefs XML must remain intact (not clobbered by stale in-memory prefs)",
            onDiskXmlAfter.contains("restored_from_backup")
        )
        assertFalse(
            "Stale pre-restore value must NOT be flushed back over restored shared_prefs XML",
            onDiskXmlAfter.contains("pre_restore_stale")
        )
    }

    @Test
    fun testBackfillBatchRollback_doesNotInflateUpdatedWorkoutsOrInvokeCallback_TST_DAT_052_4() {
        seedPowerWorkout("hist_rollback", List(60) { 305.0 })
        // Force a SQLite failure inside the batch commit after updateExtremaValue by dropping AccumulatedSensors
        summariesDb.execSQL("DROP TABLE ${WorkoutSummaries.TABLE_ACCUMULATED_SENSORS}")

        var callbackCount = 0
        val samplesDb = WorkoutSamplesDatabaseManager.getInstance(context).database
        val updated = DatabaseBackfillManager.backfillHistoricalPowerPeaksSynchronous(
            context = context,
            summariesDb = summariesDb,
            samplesDb = samplesDb,
            onBenchmarksUpdated = { callbackCount++ }
        )

        assertEquals("Rolled-back batch must report 0 updated workouts", 0, updated)
        assertEquals("Rolled-back batch must NOT invoke onBenchmarksUpdated", 0, callbackCount)
        val persistedPeakRows = summariesDb.rawQuery(
            "SELECT COUNT(*) FROM ${WorkoutSummaries.TABLE_EXTREMA_VALUES} WHERE ${WorkoutSummaries.SENSOR_TYPE} LIKE 'POWER_PEAK_%'",
            null
        ).use { c -> c.moveToFirst(); c.getInt(0) }
        assertEquals("Rolled-back batch must leave 0 POWER_PEAK_* rows committed", 0, persistedPeakRows)
    }

    @Test
    fun testV2Backfill_healsMissingSummaryPowerExtremaUnfinishedPartialPeaksLongFileNamesAndCaseMismatch_ATT9911() = runBlocking {
        // 1. Pre-populate V1 completion flag only (simulating Pixel 10 upgraded from ATT-9720/ATT-9817)
        context.dataStore.edit { prefs ->
            prefs[SettingsDataStore.KEY_HISTORICAL_POWER_PEAK_BACKFILL_V1] = true
        }
        val settings = SettingsDataStore.getInstance(context)
        assertFalse("V2 flag must still be false when only V1 is set", settings.isHistoricalPowerPeakBackfillCompleted())

        val summariesMgr = WorkoutSummariesDatabaseManager.getInstance(context)
        val samplesMgr = WorkoutSamplesDatabaseManager.getInstance(context)
        val samplesDb = samplesMgr.database
        val startEpoch = 1_730_000_000L
        val fmt = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(java.time.ZoneOffset.UTC)

        fun insertSamples(tableName: String, powerSamples: List<Double?>) {
            samplesDb.beginTransaction()
            try {
                for (i in powerSamples.indices) {
                    val row = ContentValues().apply {
                        put(WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.TIME, fmt.format(java.time.Instant.ofEpochSecond(startEpoch + i)))
                        val p = powerSamples[i]
                        if (p != null) put(SensorType.POWER.name, p)
                    }
                    samplesDb.insertOrThrow(tableName, null, row)
                }
                samplesDb.setTransactionSuccessful()
            } finally {
                samplesDb.endTransaction()
            }
        }

        // 2. Workout with > 64-char fileBaseName (must NOT throw uncaught IllegalArgumentException and abort scan!)
        summariesDb.insertOrThrow(
            WorkoutSummaries.TABLE,
            null,
            ContentValues().apply {
                put(WorkoutSummaries.WORKOUT_NAME, "Overlong Base Name")
                put(WorkoutSummaries.FILE_BASE_NAME, "x".repeat(70))
                put(WorkoutSummaries.FINISHED, 1)
                put(WorkoutSummaries.B_SPORT, "BIKE")
            }
        )

        // 3. Unfinished workout (finished = 0) with NO POWER/NORMALIZED_POWER summary extrema and mixed-case table name
        val mixedBaseName = "LegacyCase_Ride"
        val unfinishedNoPowerSummaryId = summariesDb.insertOrThrow(
            WorkoutSummaries.TABLE,
            null,
            ContentValues().apply {
                put(WorkoutSummaries.WORKOUT_NAME, "No Summary Power Ride")
                put(WorkoutSummaries.FILE_BASE_NAME, mixedBaseName)
                put(WorkoutSummaries.FINISHED, 0)
                put(WorkoutSummaries.B_SPORT, "BIKE")
            }
        )
        samplesMgr.createNewTable(mixedBaseName.lowercase(java.util.Locale.ROOT), listOf(SensorType.POWER))
        insertSamples(
            WorkoutSamplesDatabaseManager.getTableName(mixedBaseName.lowercase(java.util.Locale.ROOT)),
            List(1210) { 462.0 }
        )

        // 4. Partial-peak workout holding POWER_PEAK_5S/1M/5M MAX + non-MAX AVG 20m row, missing POWER_PEAK_20M MAX
        val partialId = seedPowerWorkout(
            baseFileName = "partial_peaks_ride",
            powerSamples = List(1210) { 478.0 },
            preSeedPowerPeak5s = 710.0
        )
        summariesMgr.updateExtremaValue(summariesDb, partialId, SensorType.POWER_PEAK_1M, ExtremaType.MAX, 520.0, null)
        summariesMgr.updateExtremaValue(summariesDb, partialId, SensorType.POWER_PEAK_5M, ExtremaType.MAX, 490.0, null)
        summariesMgr.updateExtremaValue(summariesDb, partialId, SensorType.POWER_PEAK_20M, ExtremaType.AVG, 350.0, null)

        assertTrue(DatabaseBackfillManager.hasPendingHistoricalPowerPeaks(summariesDb))

        var callbackCount = 0
        val updated = DatabaseBackfillManager.backfillHistoricalPowerPeaksIfPending(context) { callbackCount++ }
        assertEquals(2, updated)
        assertEquals(1, callbackCount)
        assertTrue(settings.isHistoricalPowerPeakBackfillCompleted())

        // Existing MAX peaks preserved idempotently, missing POWER_PEAK_20M healed on both workouts
        assertEquals(710.0, summariesMgr.getExtremaValue(partialId, SensorType.POWER_PEAK_5S, ExtremaType.MAX)!!, 0.01)
        assertEquals(478.0, summariesMgr.getExtremaValue(partialId, SensorType.POWER_PEAK_20M, ExtremaType.MAX)!!, 0.5)
        assertEquals(462.0, summariesMgr.getExtremaValue(unfinishedNoPowerSummaryId, SensorType.POWER_PEAK_20M, ExtremaType.MAX)!!, 0.5)
        assertEquals(478.0, summariesMgr.historicalPowerBenchmarks[1200]!!, 0.5)
        assertTrue(
            summariesMgr.getAccumulatedSensorTypes(unfinishedNoPowerSummaryId)
                .contains(SensorType.POWER_PEAK_20M)
        )

        // Subsequent launch skips O(1) via V2 flag
        assertEquals(0, DatabaseBackfillManager.backfillHistoricalPowerPeaksIfPending(context) { callbackCount++ })
        assertEquals(1, callbackCount)
    }
}
