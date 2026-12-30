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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.trainingtracker.database

import com.atrainingtracker.trainingtracker.repositories.WorkoutClusterRepository

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.ActivityType
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.odometry.ExtendedRtsAltitudeSlopeSmoother
import com.atrainingtracker.banalservice.odometry.ExtendedRtsOdometrySmoother
import com.atrainingtracker.banalservice.odometry.SmoothedAltitudeSlopePoint
import com.atrainingtracker.banalservice.odometry.SmoothedOdometryPoint
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.database.SqliteConnectionConfig
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.LapsDatabaseManager.LapsDbHelper
import com.atrainingtracker.trainingtracker.database.RoutesDatabaseManager.RouteContract
import com.atrainingtracker.trainingtracker.database.RoutesDatabaseManager.RoutesDbHelper
import com.atrainingtracker.trainingtracker.database.TrackingViewsDatabaseManager.TrackingViewsDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutClusterDatabaseManager.WorkoutClusterContract
import com.atrainingtracker.trainingtracker.database.WorkoutClusterDatabaseManager.WorkoutClusterDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper
import com.atrainingtracker.trainingtracker.database.hrv.HrvPostWorkoutRecomputer
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessDbHelper
import com.atrainingtracker.trainingtracker.exporter.db.StravaUploadDbHelper
import com.atrainingtracker.trainingtracker.migration.DatabaseConnectionManager
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.segments.SegmentsRepository
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper
import com.atrainingtracker.trainingtracker.settings.ZoneDisplayOptions
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.util.NumericalEncodingUtils
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * Behavioral regression suite verifying fail-fast idempotent `onUpgrade`, schema parity,
 * fail-closed `onDowngrade`, explicit WAL + `PRAGMA busy_timeout = 5000` across `ATT-289`
 * quiesce/reopen, backfill lock/marker/batch-reopen durability, and TOCTOU/lock/dispatcher/
 * UTC-parser/FootPod dual-DB rollback hardening (`ATT-10977`, `REQ-STB-060.1`–`.4.6`,
 * `TST-STB-060.1`–`.4`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DatabaseMigrationWalAndConcurrencyHardeningTest {

    private lateinit var context: Context
    private val createdDbNames = mutableListOf<String>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        setStaticField(TrainingApplication::class.java, "cAppContext", context)
        setStaticField(
            TrainingApplication::class.java,
            "cSharedPreferences",
            androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
        )
        resetSingletons()
    }

    @After
    fun tearDown() {
        resetSingletons()
        setStaticField(TrainingApplication::class.java, "cAppContext", null)
        setStaticField(TrainingApplication::class.java, "cSharedPreferences", null)
        createdDbNames.forEach { name -> runCatching { context.deleteDatabase(name) } }
        createdDbNames.clear()
        cleanupMarkerFiles()
    }

    private fun resetSingletons() {
        SettingsDataStore.setInstanceForTesting(null)
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        LapsDatabaseManager.resetForTesting(null)
        WorkoutClusterDatabaseManager.resetForTesting()
        WorkoutClusterRepository.resetForTesting(null)
        WorkoutClusterEngine.resetForTesting(null)
        ClusterWorkoutDataPortRegistry.resetForTesting()
        RoutesDatabaseManager.resetForTesting()
        RoutesRepository.resetForTesting(null)
        EquipmentDbHelper.resetForTesting()
        TrackingViewsDatabaseManager.resetForTesting()
        ElevationCacheDatabaseManager.resetForTesting()
        DevicesDatabaseManager.resetForTesting()
        SportTypeDatabaseManager.resetForTesting(null)
        ActiveDevicesDbHelper.resetForTesting()
        EquipmentRepository.resetForTesting(null)
        FootPodPostWorkoutCalibrator.resetForTesting()
    }

    private fun cleanupMarkerFiles() {
        val dir = context.filesDir ?: return
        listOf(
            "distance_offset_backfill_v1.done",
            "distance_offset_backfill_after_restore.flag",
            "power_outlier_backfill_v1.done",
            "power_outlier_backfill_after_restore.flag",
            "power_peak_backfill_after_restore.flag"
        ).forEach { name ->
            File(dir, name).deleteRecursively()
        }
    }

    private fun setStaticField(clazz: Class<*>, fieldName: String, value: Any?) {
        runCatching {
            val field = clazz.getDeclaredField(fieldName)
            field.isAccessible = true
            field.set(null, value)
        }
    }

    private fun openRawDb(name: String): SQLiteDatabase {
        createdDbNames.add(name)
        context.deleteDatabase(name)
        return context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null)
    }

    private fun queryPragmaString(db: SQLiteDatabase, pragma: String): String {
        return db.rawQuery("PRAGMA $pragma", null).use { c ->
            if (c.moveToFirst()) c.getString(0) ?: "" else ""
        }
    }

    private fun queryPragmaInt(db: SQLiteDatabase, pragma: String): Int {
        return db.rawQuery("PRAGMA $pragma", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else -1
        }
    }

    // -------------------------------------------------------------------------
    // TST-STB-060.1: Fail-fast idempotent onUpgrade, schema parity, aligned
    // stream migration, single-pass GROUP BY route bounds & fail-closed onDowngrade
    // -------------------------------------------------------------------------

    @Test
    @Tst("TST-STB-060.1")
    fun failFastUpgrade_schemaParity_alignedStreams_andFailClosedDowngrade() {
        // 1. WorkoutClusterDbHelper fails fast (no Lenient suppression) and keeps user_version intact on broken table
        val brokenClusterName = "broken_cluster_upgrade.db"
        createdDbNames.add(brokenClusterName)
        context.deleteDatabase(brokenClusterName)
        context.openOrCreateDatabase(brokenClusterName, Context.MODE_PRIVATE, null).use { db ->
            db.version = 1
        }
        val failingClusterHelper = object : com.atrainingtracker.database.TrackingSQLiteOpenHelper(
            context, brokenClusterName, null, WorkoutClusterDatabaseManager.DB_VERSION
        ) {
            private val delegate = WorkoutClusterDbHelper(context)
            override fun onCreate(db: SQLiteDatabase) = delegate.onCreate(db)
            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) =
                delegate.onUpgrade(db, oldVersion, newVersion)
        }
        try {
            failingClusterHelper.writableDatabase
            fail("Expected SQLiteException when RouteClusters table is missing during onUpgrade")
        } catch (_: SQLiteException) {
            // expected fail-fast propagation
        } finally {
            failingClusterHelper.close()
        }
        context.openOrCreateDatabase(brokenClusterName, Context.MODE_PRIVATE, null).use { db ->
            assertEquals("user_version must stay rolled back on failure", 1, db.version)
        }

        // 2. RouteClusters.b_sport_type DEFAULT 'UNKNOWN' parity between onCreate and onUpgrade + idempotent re-run
        val clusterFresh = openRawDb("cluster_fresh_parity.db")
        val clusterUpgraded = openRawDb("cluster_upgraded_parity.db")
        try {
            val helper = WorkoutClusterDbHelper(context)
            helper.onCreate(clusterFresh)
            val freshSportCol = SqliteSchemaUtils.getTableColumnInfos(clusterFresh, WorkoutClusterContract.TABLE_NAME)
                .first { it.name == WorkoutClusterContract.COLUMN_SPORT_TYPE }
            assertEquals("'UNKNOWN'", freshSportCol.defaultValue)

            clusterUpgraded.execSQL(
                "CREATE TABLE ${WorkoutClusterContract.TABLE_NAME} (" +
                    "_id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT, probable_sport_id INTEGER, " +
                    "start_lat REAL, start_lng REAL, end_lat REAL, end_lng REAL, " +
                    "max_disp_lat REAL, max_disp_lng REAL, ref_distance REAL, hit_count INTEGER)"
            )
            helper.onUpgrade(clusterUpgraded, 1, WorkoutClusterDatabaseManager.DB_VERSION)
            // Idempotent re-run must not fail when columns already exist
            helper.onUpgrade(clusterUpgraded, 1, WorkoutClusterDatabaseManager.DB_VERSION)
            val upSportCol = SqliteSchemaUtils.getTableColumnInfos(clusterUpgraded, WorkoutClusterContract.TABLE_NAME)
                .first { it.name == WorkoutClusterContract.COLUMN_SPORT_TYPE }
            assertEquals("'UNKNOWN'", upSportCol.defaultValue)
        } finally {
            clusterFresh.close()
            clusterUpgraded.close()
        }

        // 3. EquipmentDbHelper & HrvReadinessDbHelper idempotent re-run via addColumnIfNotExists
        val equipDb = openRawDb("equip_idempotent.db")
        val hrvDb = openRawDb("hrv_idempotent.db")
        try {
            val equipHelper = EquipmentDbHelper(context)
            equipHelper.onCreate(equipDb)
            equipHelper.onUpgrade(equipDb, 1, EquipmentDbHelper.DB_VERSION)
            assertTrue(SqliteSchemaUtils.hasColumn(equipDb, EquipmentDbHelper.EQUIPMENT, EquipmentDbHelper.RETIRED))
            assertTrue(SqliteSchemaUtils.hasColumn(equipDb, EquipmentDbHelper.LINKS, EquipmentDbHelper.WHEEL_POSITION))

            val hrvHelper = HrvReadinessDbHelper(context)
            hrvHelper.onCreate(hrvDb)
            hrvHelper.onUpgrade(hrvDb, 2, HrvReadinessDbHelper.DB_VERSION)
            assertTrue(SqliteSchemaUtils.hasColumn(hrvDb, HrvReadinessDbHelper.TABLE_HRV_READINESS, HrvReadinessDbHelper.COLUMN_SENSOR_MODALITY))
            assertTrue(SqliteSchemaUtils.hasColumn(hrvDb, HrvReadinessDbHelper.TABLE_HRV_READINESS, HrvReadinessDbHelper.COLUMN_SLEEP_BEDTIME_MIN))
        } finally {
            equipDb.close()
            hrvDb.close()
        }

        // 4. WorkoutSummariesDbHelper oldVersion == 8 adds counter when legacy WorkoutNamePatterns exists
        val summariesLegacy = openRawDb("summaries_v8_patterns.db")
        try {
            val helper = WorkoutSummariesDbHelper(context)
            helper.onCreate(summariesLegacy)
            summariesLegacy.execSQL("CREATE TABLE WorkoutNamePatterns (_id INTEGER PRIMARY KEY AUTOINCREMENT, sport TEXT)")
            summariesLegacy.execSQL("INSERT INTO WorkoutNamePatterns (_id, sport) VALUES (1, 'RUN')")
            helper.onUpgrade(summariesLegacy, 8, WorkoutSummariesDbHelper.DB_VERSION)
            assertTrue(
                "oldVersion < 10 must add counter when WorkoutNamePatterns exists",
                SqliteSchemaUtils.hasColumn(summariesLegacy, "WorkoutNamePatterns", "counter")
            )
            // Fail-fast v11 check: corrupt WorkoutSummaries triggers error instead of being swallowed
            val failingV11 = openRawDb("summaries_v11_failfast.db")
            try {
                failingV11.execSQL(
                    "CREATE TABLE ${WorkoutSummaries.TABLE} (_id INTEGER PRIMARY KEY AUTOINCREMENT, sport TEXT)"
                )
                failingV11.execSQL(
                    "CREATE TRIGGER fail_v11_update BEFORE UPDATE ON ${WorkoutSummaries.TABLE} " +
                        "BEGIN SELECT RAISE(ABORT, 'forced v11 failure'); END;"
                )
                failingV11.execSQL("INSERT INTO ${WorkoutSummaries.TABLE} (_id, sport) VALUES (1, 'BIKE')")
                try {
                    helper.onUpgrade(failingV11, 10, 11)
                    fail("Expected v11 migration SQLiteException to propagate without being swallowed")
                } catch (_: SQLiteException) {
                    // expected
                }
            } finally {
                failingV11.close()
            }
        } finally {
            summariesLegacy.close()
        }

        // 5. migrateOneWorkout pairs only non-null finite (altitude, distance) entries so streams stay aligned
        val summariesMgr = WorkoutSummariesDatabaseManager.getInstance(context)
        val samplesMgr = WorkoutSamplesDatabaseManager.getInstance(context)
        val baseFileName = "2026-12-28_120000_aligned"
        val workoutId = summariesMgr.database.insertOrThrow(
            WorkoutSummaries.TABLE,
            null,
            ContentValues().apply {
                put(WorkoutSummaries.FILE_BASE_NAME, baseFileName)
                put(WorkoutSummaries.MAP_POLYLINE, "")
                put(WorkoutSummaries.ALTITUDE_STREAM, "")
                put(WorkoutSummaries.DISTANCE_STREAM, "")
            }
        )
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        samplesMgr.database.execSQL(
            "CREATE TABLE $tableName (_id INTEGER PRIMARY KEY AUTOINCREMENT, time TEXT, LATITUDE REAL, LONGITUDE REAL, ALTITUDE REAL, DISTANCE_m REAL)"
        )
        // Row 0: both present; Row 20: altitude NULL, distance present (must be skipped so lengths stay equal); Row 40: both present
        for (i in 0..40) {
            val cv = ContentValues().apply {
                put("time", "2026-12-28 12:00:%02d".format(i))
                put("LATITUDE", 48.10 + i * 0.0001)
                put("LONGITUDE", 11.50 + i * 0.0001)
                if (i != 20) put("ALTITUDE", 500.0 + i)
                put("DISTANCE_m", i * 10.0)
            }
            samplesMgr.database.insertOrThrow(tableName, null, cv)
        }
        WorkoutSummariesDbHelper.migrateOneWorkout(context, summariesMgr.database, workoutId, baseFileName)
        summariesMgr.database.query(
            WorkoutSummaries.TABLE,
            arrayOf(WorkoutSummaries.ALTITUDE_STREAM, WorkoutSummaries.DISTANCE_STREAM),
            "${WorkoutSummaries.C_ID}=?",
            arrayOf(workoutId.toString()),
            null, null, null
        ).use { c ->
            assertTrue(c.moveToFirst())
            val alts = NumericalEncodingUtils.decodeDoubles(c.getString(0))
            val dists = NumericalEncodingUtils.decodeDoubles(c.getString(1))
            assertEquals("Paired altitude and distance streams must have equal length", 2, alts.size)
            assertEquals(alts.size, dists.size)
            assertEquals(500.0, alts[0], 0.5)
            assertEquals(540.0, alts[1], 0.5)
            assertEquals(0.0, dists[0], 0.5)
            assertEquals(400.0, dists[1], 0.5)
        }

        // 6. Fail-closed onDowngrade across helpers while StravaUploadDbHelper stays dual-format compatible
        val dummyDb = openRawDb("downgrade_check.db")
        try {
            val helpers = listOf(
                WorkoutSummariesDbHelper(context),
                WorkoutSamplesDbHelper(context),
                LapsDbHelper(context),
                KnownLocationsDatabaseManager.KnownLocationsDbHelper(context),
                TrackingViewsDbHelper(context),
                WorkoutClusterDbHelper(context),
                RoutesDbHelper(context),
                EquipmentDbHelper(context),
                HrvReadinessDbHelper(context)
            )
            for (h in helpers) {
                try {
                    h.onDowngrade(dummyDb, 99, 1)
                    fail("Expected SQLiteException on downgrade for ${h.javaClass.simpleName}")
                } catch (_: SQLiteException) {
                    // expected
                }
            }
            // StravaUploadDbHelper preserves intentional dual-format downgrade compatibility
            StravaUploadDbHelper(context).onDowngrade(dummyDb, 6, 5)
        } finally {
            dummyDb.close()
        }
    }

    // -------------------------------------------------------------------------
    // TST-STB-060.2: Explicit WAL + PRAGMA busy_timeout = 5000 across open & ATT-289 reopen
    // -------------------------------------------------------------------------

    @Test
    @Tst("TST-STB-060.2")
    fun explicitWalAndBusyTimeout_enabledOnOpenAndPreservedAfterAtt289QuiesceReopen() {
        val summariesMgr = WorkoutSummariesDatabaseManager.getInstance(context)
        val samplesMgr = WorkoutSamplesDatabaseManager.getInstance(context)
        val lapsMgr = LapsDatabaseManager.getInstance(context)
        val clusterMgr = WorkoutClusterDatabaseManager.getInstance(context)
        val routesMgr = RoutesDatabaseManager.getInstance(context)
        val equipHelper = EquipmentDbHelper.getInstance(context)

        val openedDbs = listOf(
            "WorkoutSummaries" to summariesMgr.database,
            "WorkoutSamples" to samplesMgr.database,
            "Laps" to lapsMgr.database,
            "RouteClusters" to clusterMgr.getDatabase(),
            "Routes" to routesMgr.getDatabase(),
            "Equipment" to equipHelper.writableDatabase
        )
        for ((label, db) in openedDbs) {
            assertEquals("$label must run in WAL mode", "wal", queryPragmaString(db, "journal_mode").lowercase())
            assertEquals(
                "$label must configure busy_timeout=5000",
                SqliteConnectionConfig.DEFAULT_BUSY_TIMEOUT_MS,
                queryPragmaInt(db, "busy_timeout")
            )
        }
        // WorkoutSummaries.db must keep PRAGMA foreign_keys off (explicit transactional deleteWorkout cascade)
        assertEquals(0, queryPragmaInt(summariesMgr.database, "foreign_keys"))

        // Quiesce & close via ATT-289 DatabaseConnectionManager, then reopen and verify WAL + busy_timeout persist
        DatabaseConnectionManager.quiesceAllDatabases(context, closeConnections = true)
        assertFalse(summariesMgr.isDatabaseOpen())
        val reopenedSummaries = summariesMgr.database
        val reopenedClusters = clusterMgr.getDatabase()
        assertTrue(reopenedSummaries.isOpen)
        assertEquals("wal", queryPragmaString(reopenedSummaries, "journal_mode").lowercase())
        assertEquals(SqliteConnectionConfig.DEFAULT_BUSY_TIMEOUT_MS, queryPragmaInt(reopenedSummaries, "busy_timeout"))
        assertEquals("wal", queryPragmaString(reopenedClusters, "journal_mode").lowercase())
        assertEquals(SqliteConnectionConfig.DEFAULT_BUSY_TIMEOUT_MS, queryPragmaInt(reopenedClusters, "busy_timeout"))
    }

    // -------------------------------------------------------------------------
    // TST-STB-060.3: Backfill shared-lock exclusion, durable marker ordering &
    // mid-loop ATT-289 quiesce handle refresh
    // -------------------------------------------------------------------------

    @Test
    @Tst("TST-STB-060.3")
    fun backfillHelpers_serializeSynchronousCalls_preserveRestoreOnDoneFailure_andReopenAcrossBatches() {
        val summariesMgr = WorkoutSummariesDatabaseManager.getInstance(context)
        val samplesMgr = WorkoutSamplesDatabaseManager.getInstance(context)
        val lapsMgr = LapsDatabaseManager.getInstance(context)

        // 1. Shared lock exclusion: backfillSynchronous returns emptyList while isRunning == true
        val distLockField = DistanceOffsetBackfillHelper::class.java.getDeclaredField("isRunning").apply { isAccessible = true }
        val pwrLockField = PowerOutlierBackfillHelper::class.java.getDeclaredField("isRunning").apply { isAccessible = true }
        try {
            distLockField.setBoolean(DistanceOffsetBackfillHelper, true)
            assertTrue(
                "DistanceOffsetBackfillHelper.backfillSynchronous must skip when already running",
                DistanceOffsetBackfillHelper.backfillSynchronous(summariesMgr.database, samplesMgr.database, lapsMgr.database).isEmpty()
            )
            pwrLockField.setBoolean(PowerOutlierBackfillHelper, true)
            assertTrue(
                "PowerOutlierBackfillHelper.backfillSynchronous must skip when already running",
                PowerOutlierBackfillHelper.backfillSynchronous(summariesMgr.database, samplesMgr.database).isEmpty()
            )
        } finally {
            distLockField.setBoolean(DistanceOffsetBackfillHelper, false)
            pwrLockField.setBoolean(PowerOutlierBackfillHelper, false)
        }

        // 2. Marker durability + non-spinning loop exit when doneFile write fails (occupied by non-empty dir)
        val filesDir = context.filesDir
        val distDoneAsDir = File(filesDir, "distance_offset_backfill_v1.done").apply {
            deleteRecursively()
            mkdirs()
            File(this, "blocker").writeText("block")
        }
        DistanceOffsetBackfillHelper.markBackfillRequiredAfterRestore(context)
        val distRestore = File(filesDir, "distance_offset_backfill_after_restore.flag")
        assertTrue(distRestore.exists())
        runBlocking { DistanceOffsetBackfillHelper.backfillIfPending(context) }
        assertTrue("restoreFile must be preserved when doneFile write fails", distRestore.exists())
        assertFalse("isRunning must be released after failed doneFile write", distLockField.getBoolean(DistanceOffsetBackfillHelper))
        distDoneAsDir.deleteRecursively()

        val pwrDoneAsDir = File(filesDir, "power_outlier_backfill_v1.done").apply {
            deleteRecursively()
            mkdirs()
            File(this, "blocker").writeText("block")
        }
        PowerOutlierBackfillHelper.markBackfillRequiredAfterRestore(context)
        val pwrRestore = File(filesDir, "power_outlier_backfill_after_restore.flag")
        assertTrue(pwrRestore.exists())
        runBlocking { PowerOutlierBackfillHelper.backfillIfPending(context) }
        assertTrue("power restoreFile must be preserved when doneFile write fails", pwrRestore.exists())
        assertFalse("power isRunning must be released after failed doneFile write", pwrLockField.getBoolean(PowerOutlierBackfillHelper))
        pwrDoneAsDir.deleteRecursively()

        // 3. Per-batch handle re-fetch survives ATT-289 quiesce between batches
        val db = summariesMgr.database
        db.beginTransaction()
        try {
            for (i in 1..60) {
                val base = "2026-12-28_batch_$i"
                db.insertOrThrow(
                    WorkoutSummaries.TABLE,
                    null,
                    ContentValues().apply {
                        put(WorkoutSummaries.FILE_BASE_NAME, base)
                        put(WorkoutSummaries.DISTANCE_TOTAL_m, 1000.0)
                        put(WorkoutSummaries.TIME_ACTIVE_s, 300)
                        put(WorkoutSummaries.POWER_OUTLIER_STATE, 0)
                    }
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        val batchesSeen = AtomicInteger(0)
        val runScanMethod = DistanceOffsetBackfillHelper::class.java.getDeclaredMethod(
            "runScan",
            Function0::class.java,
            Function0::class.java,
            Function0::class.java
        ).apply { isAccessible = true }
        val summariesProvider: () -> SQLiteDatabase = {
            if (batchesSeen.incrementAndGet() == 2) {
                DatabaseConnectionManager.quiesceAllDatabases(context, closeConnections = true)
            }
            summariesMgr.database
        }
        val result = runScanMethod.invoke(
            DistanceOffsetBackfillHelper,
            summariesProvider,
            { samplesMgr.database },
            { lapsMgr.database }
        )
        val completedField = result.javaClass.getDeclaredField("completedCleanly").apply { isAccessible = true }
        assertTrue("Per-batch DB handle re-fetch must survive mid-loop quiesce", completedField.getBoolean(result))
        assertTrue(batchesSeen.get() >= 3)
    }

    // -------------------------------------------------------------------------
    // TST-STB-060.4: TOCTOU transactions, onConfigure v18 pre-load (!inTransaction),
    // closed-cursor/chunked ElevationCache seeding, ioDispatcher repair, non-nested
    // ERTS + static UTC parser & FootPod dual-DB rollback
    // -------------------------------------------------------------------------

    @Test
    @Tst("TST-STB-060.4")
    fun transactionScope_v18OnConfigurePreload_elevationSeeding_ioDispatcher_ertsAndFootPodRollback() {
        // 1. TrackingViewsDatabaseManager moveTabView & copyTabViewToActivityTypes atomic rollback + success
        val tvMgr = TrackingViewsDatabaseManager.getInstance(context)
        val tabIds = mutableListOf<Long>()
        tvMgr.database.query(
            TrackingViewsDbHelper.VIEWS_TABLE,
            arrayOf(TrackingViewsDbHelper.C_ID),
            "${TrackingViewsDbHelper.ACTIVITY_TYPE}=?",
            arrayOf(ActivityType.BIKE_POWER.name),
            null, null,
            "${TrackingViewsDbHelper.LAYOUT_NR} ASC, ${TrackingViewsDbHelper.C_ID} ASC"
        ).use { c ->
            while (c.moveToNext()) {
                tabIds.add(c.getLong(0))
            }
        }
        assertTrue("BIKE_POWER must have >= 2 default tabs", tabIds.size >= 2)
        val movedIdx = tvMgr.moveTabView(tabIds[0], false)
        assertEquals(1, movedIdx)
        val copiedIds = tvMgr.copyTabViewToActivityTypes(tabIds[0], listOf(ActivityType.RUN_SPEED_AND_CADENCE))
        assertEquals(1, copiedIds.size)

        // 2. TrackingViewsDbHelper v18 loads DataStore zone options in onConfigure while !db.inTransaction() (0 calls on v >= 18)
        val v17DbName = "tracking_views_v17_onconfigure.db"
        createdDbNames.add(v17DbName)
        context.deleteDatabase(v17DbName)
        context.openOrCreateDatabase(v17DbName, Context.MODE_PRIVATE, null).use { seedDb ->
            seedDb.execSQL(
                "CREATE TABLE ${TrackingViewsDbHelper.VIEWS_TABLE} (" +
                    "${TrackingViewsDbHelper.C_ID} INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "${TrackingViewsDbHelper.ACTIVITY_TYPE} TEXT, ${TrackingViewsDbHelper.NAME} TEXT, " +
                    "${TrackingViewsDbHelper.LAYOUT_NR} INT, ${TrackingViewsDbHelper.SHOW_LAP_BUTTON} INT, " +
                    "${TrackingViewsDbHelper.SHOW_MAP} INT, ${TrackingViewsDbHelper.SHOW_LIVE_SEGMENTS} INT, " +
                    "${TrackingViewsDbHelper.SHOW_ELEVATION_PROFILE} INT, ${TrackingViewsDbHelper.SHOW_LIVE_CLIMBS} INT, " +
                    "${TrackingViewsDbHelper.SHOW_NAVIGATION_HINTS} INT, ${TrackingViewsDbHelper.ELEVATION_PROFILE_SCOPE} INT, " +
                    "${TrackingViewsDbHelper.ELEVATION_PROFILE_LOOKAHEAD} INT, ${TrackingViewsDbHelper.SHOW_BIKE_BELL} INT)"
            )
            seedDb.execSQL(
                "CREATE TABLE ${TrackingViewsDbHelper.ROWS_TABLE} (" +
                    "${TrackingViewsDbHelper.ROW_ID} INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "${TrackingViewsDbHelper.VIEW_ID} INT, ${TrackingViewsDbHelper.ROW_NR} INT, " +
                    "${TrackingViewsDbHelper.COL_NR} INT, ${TrackingViewsDbHelper.SENSOR_TYPE} TEXT, " +
                    "${TrackingViewsDbHelper.VIEW_SIZE} TEXT, ${TrackingViewsDbHelper.SOURCE_DEVICE_ID} INT, " +
                    "${TrackingViewsDbHelper.FILTER_TYPE} TEXT, ${TrackingViewsDbHelper.FILTER_CONSTANT} REAL, " +
                    "${TrackingViewsDbHelper.SHOW_VALUE} INT DEFAULT 1, ${TrackingViewsDbHelper.SHOW_BAR} INT DEFAULT 0, " +
                    "${TrackingViewsDbHelper.COL_WEIGHT} REAL DEFAULT 1.0)"
            )
            seedDb.execSQL(
                "CREATE TABLE ${TrackingViewsDbHelper.SECTION_DIVIDERS_TABLE} (" +
                    "${TrackingViewsDbHelper.C_ID} INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "${TrackingViewsDbHelper.VIEW_ID} INT, ${TrackingViewsDbHelper.ROW_NR} INT, ${TrackingViewsDbHelper.TITLE} TEXT)"
            )
            seedDb.version = 17
        }
        val calledInTransaction = AtomicBoolean(false)
        val dataStoreCallCount = AtomicInteger(0)
        var activeDbRef: SQLiteDatabase? = null
        mockkStatic(SettingsDataStoreJavaHelper::class)
        try {
            every { SettingsDataStoreJavaHelper.getZoneDisplayOptions(any(), any()) } answers {
                dataStoreCallCount.incrementAndGet()
                if (activeDbRef?.inTransaction() == true) {
                    calledInTransaction.set(true)
                }
                ZoneDisplayOptions(showGauge = true)
            }
            val v17Helper = object : TrackingViewsDbHelper(context) {
                override fun onConfigure(db: SQLiteDatabase) {
                    activeDbRef = db
                    super.onConfigure(db)
                }
            }
            // Open directly on the v17 file via a helper pointing to v17DbName by running onConfigure + onUpgrade
            context.openOrCreateDatabase(v17DbName, Context.MODE_PRIVATE, null).use { db17 ->
                v17Helper.onConfigure(db17)
                assertFalse("DataStore pre-load must run strictly outside any SQLite transaction", calledInTransaction.get())
                assertEquals("onConfigure(v17) must load 3 zone options", 3, dataStoreCallCount.get())
                db17.beginTransaction()
                try {
                    v17Helper.onUpgrade(db17, 17, TrackingViewsDbHelper.DB_VERSION)
                    db17.version = TrackingViewsDbHelper.DB_VERSION
                    db17.setTransactionSuccessful()
                } finally {
                    db17.endTransaction()
                }
                assertEquals("onUpgrade must consume pre-loaded values with 0 in-tx DataStore calls", 3, dataStoreCallCount.get())
                // Steady-state v >= 18 must perform 0 DataStore calls in onConfigure
                v17Helper.onConfigure(db17)
                assertEquals("onConfigure(v >= 18) must execute 0 DataStore calls", 3, dataStoreCallCount.get())
            }
            v17Helper.close()
        } finally {
            unmockkStatic(SettingsDataStoreJavaHelper::class)
        }

        // 3. WorkoutSummariesDatabaseManager.applyInferredIdentity & reassignWorkoutsToCluster transactional integrity
        val summariesMgr = WorkoutSummariesDatabaseManager.getInstance(context)
        val wid1 = summariesMgr.database.insertOrThrow(
            WorkoutSummaries.TABLE,
            null,
            ContentValues().apply {
                put(WorkoutSummaries.FILE_BASE_NAME, "2026-12-28_inferred_1")
                put(WorkoutSummaries.UPLOAD_TO_STRAVA, 0)
                put(WorkoutSummaries.CLUSTER_ID, -1L)
            }
        )
        val wid2 = summariesMgr.database.insertOrThrow(
            WorkoutSummaries.TABLE,
            null,
            ContentValues().apply {
                put(WorkoutSummaries.FILE_BASE_NAME, "2026-12-28_inferred_2")
                put(WorkoutSummaries.UPLOAD_TO_STRAVA, -1)
                put(WorkoutSummaries.CLUSTER_ID, -1L)
            }
        )
        val identity = EquipmentAndSportTypeDiscoveryManager.InferredIdentity(
            sportId = 3L,
            bSportType = BSportType.BIKE,
            equipmentId = -1L,
            stravaSportName = "Ride",
            uploadToStrava = 1,
            isHighConfidence = true
        )
        summariesMgr.applyInferredIdentity(wid1, identity)
        summariesMgr.applyInferredIdentity(wid2, identity)
        assertEquals("Explicit opt-out 0 must be preserved", 0, summariesMgr.getInt(wid1, WorkoutSummaries.UPLOAD_TO_STRAVA))
        assertEquals("Undecided -1 must receive inferred value 1", 1, summariesMgr.getInt(wid2, WorkoutSummaries.UPLOAD_TO_STRAVA))
        assertEquals(2, summariesMgr.reassignWorkoutsToCluster(listOf(wid1, wid2), 42L))
        assertEquals(42L, summariesMgr.getLong(wid1, WorkoutSummaries.CLUSTER_ID))
        assertEquals(42L, summariesMgr.getLong(wid2, WorkoutSummaries.CLUSTER_ID))

        // 4. ElevationCacheDatabaseManager.seedFromSegments closes source pass before chunked <= 500 writes
        val elevMgr = ElevationCacheDatabaseManager.getInstance(context)
        val mockSegmentsRepo = mockk<SegmentsRepository>()
        every { mockSegmentsRepo.forEachSegmentElevationPoint(any()) } answers {
            val consumer = firstArg<(Double, Double, Double) -> Unit>()
            for (i in 0 until 620) {
                consumer(48.0 + i * 0.0001, 11.0 + i * 0.0001, 500.0 + i)
            }
        }
        val seeded = elevMgr.seedFromSegments(mockSegmentsRepo)
        assertEquals(620, seeded)

        // 5. WorkoutClusterRepository.repairClusterMetadata executes on injected ioDispatcher
        val ioThreadName = "att10977-custom-io-thread"
        val customExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, ioThreadName) }
        val customDispatcher: CoroutineDispatcher = customExecutor.asCoroutineDispatcher()
        val observedThread = AtomicReference<String>("")
        val repoScope = CoroutineScope(SupervisorJob() + customDispatcher)
        try {
            val repo = WorkoutClusterRepository(context, repoScope, customDispatcher, ownsRepositoryScope = false)
            val repairMethod = WorkoutClusterRepository::class.java.getDeclaredMethod(
                "repairClusterMetadata",
                kotlin.coroutines.Continuation::class.java
            ).apply { isAccessible = true }
            runBlocking {
                val engineField = WorkoutClusterEngine::class.java.getDeclaredField("instance").apply { isAccessible = true }
                val prevEngine = engineField.get(null)
                val probeEngine = mockk<WorkoutClusterEngine>(relaxed = true)
                every { probeEngine.enrichAllClusterMetadata(any(), any()) } answers {
                    observedThread.set(Thread.currentThread().name)
                }
                engineField.set(null, probeEngine)
                try {
                    kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn<Any?> { cont ->
                        repairMethod.invoke(repo, cont)
                    }
                } finally {
                    engineField.set(null, prevEngine)
                }
            }
            assertTrue(
                "repairClusterMetadata must run on injected ioDispatcher (observed=${observedThread.get()})",
                observedThread.get()?.startsWith(ioThreadName) == true
            )
        } finally {
            customExecutor.shutdownNow()
        }

        // 6. ErtsPostWorkoutRecomputer.parseTimestampMs delegates to static DateTimeFormatter parser
        assertEquals(
            HrvPostWorkoutRecomputer.parseTimestampMs("2026-12-28 15:30:45"),
            ErtsPostWorkoutRecomputer.parseTimestampMs("2026-12-28 15:30:45")
        )
        assertEquals(
            HrvPostWorkoutRecomputer.parseTimestampMs("2026-12-28T15:30:45Z"),
            ErtsPostWorkoutRecomputer.parseTimestampMs("2026-12-28T15:30:45Z")
        )
        assertEquals(
            HrvPostWorkoutRecomputer.parseTimestampMs("2026-12-28_153045"),
            ErtsPostWorkoutRecomputer.parseTimestampMs("2026-12-28_153045")
        )
        assertNull(ErtsPostWorkoutRecomputer.parseTimestampMs("invalid"))

        // 7. FootPodPostWorkoutCalibrator restores Devices.db factor & skips broadcast when Equipment.db insert fails or throws
        val devicesDb = DevicesDatabaseManager.getInstance(context)
        val podName = "FootPod Rollback"
        val podId = devicesDb.insertNewAntDeviceIntoDB(
            DeviceType.RUN_SPEED, podName, 99123, true, "Garmin", 90
        )
        assertTrue(podId > 0L)
        devicesDb.setCalibrationFactor(podId, 1.000)
        devicesDb.setFootPodAutoCalibrateEnabled(podId, true)
        ActiveDevicesDbHelper.getInstance(context).addActiveDevice(777L, podId)

        val broadcastSent = AtomicBoolean(false)
        val failingEquipRepo = mockk<EquipmentRepository>(relaxed = true)
        every { failingEquipRepo.isRunShoeEquipment(any()) } returns false
        every { failingEquipRepo.resolveUniqueActiveRunShoeForDevice(podId) } returns null
        every { failingEquipRepo.getFootPodCalibrationHistoryForDevice(podId) } returns emptyList()
        every { failingEquipRepo.getFootPodFallbackHistoryForDevice(podId) } returns emptyList()
        every { failingEquipRepo.hasPostWorkoutFootPodCalibration(podId, 777L) } returns false
        every {
            failingEquipRepo.recordFootPodCalibration(any(), any(), any(), any(), any(), any(), any(), any())
        } returns -1L

        val durationSec = 360
        val startWallMs = 1_760_000_000_000L
        val speedMps = 3.6
        val trueFactor = 1.05
        val metersPerDegLat = 111_132.0
        val fpTable = "WorkoutSamples_fp_rollback"
        val fpSamplesDb = SQLiteDatabase.create(null)
        try {
            fpSamplesDb.execSQL(
                "CREATE TABLE $fpTable (_id INTEGER PRIMARY KEY AUTOINCREMENT, DISTANCE_m REAL, " +
                    "\"DISTANCE_m ($podName)\" REAL, \"SPEED_mps ($podName)\" REAL, \"CADENCE ($podName)\" REAL)"
            )
            val rawRows = ArrayList<ErtsPostWorkoutRecomputer.RawSampleRow>(durationSec + 1)
            val smoothedOdometry = ArrayList<SmoothedOdometryPoint>(durationSec + 1)
            val smoothedAltitude = ArrayList<SmoothedAltitudeSlopePoint>(durationSec + 1)
            val pauseMask = BooleanArray(durationSec + 1)
            var lat = 48.10
            var gpsDist = 0.0
            var podDist = 0.0
            for (sec in 0..durationSec) {
                val ts = startWallMs + sec * 1_000L
                if (sec > 0) {
                    lat += speedMps / metersPerDegLat
                    gpsDist += speedMps
                    podDist += speedMps / trueFactor
                }
                val rowId = fpSamplesDb.insertOrThrow(
                    fpTable,
                    null,
                    ContentValues().apply {
                        put("DISTANCE_m", gpsDist)
                        put("\"DISTANCE_m ($podName)\"", podDist)
                        put("\"SPEED_mps ($podName)\"", speedMps / trueFactor)
                        put("\"CADENCE ($podName)\"", 175.0)
                    }
                )
                rawRows.add(
                    ErtsPostWorkoutRecomputer.RawSampleRow(
                        rowId = rowId, timestampMs = ts, latitude = lat, longitude = 11.50,
                        speedMps = speedMps, bearingDeg = 0.0, accuracyM = 8.0, yawRateRadPerSec = 0.0,
                        rawAltitude = 500.0, referenceAltitude = 500.0, wheelSpeedMps = null,
                        rawDistanceM = gpsDist, lapNr = 1L
                    )
                )
                smoothedOdometry.add(
                    SmoothedOdometryPoint(
                        timestampMs = ts, eastMeters = 0.0, northMeters = gpsDist, speedMps = speedMps,
                        headingRad = 0.0, gyroBiasRadPerSec = 0.0, latitude = lat, longitude = 11.50,
                        bearingDeg = 0.0, deltaDistanceMeters = if (sec == 0) 0.0 else speedMps
                    )
                )
                smoothedAltitude.add(
                    SmoothedAltitudeSlopePoint(
                        timestampMs = ts, altitudeM = 500.0, slopePercent = 0.0,
                        verticalSpeedMps = 0.0, ascentM = 0.0, descentM = 0.0
                    )
                )
            }

            EquipmentRepository.resetForTesting(failingEquipRepo)
            FootPodPostWorkoutCalibrator.broadcastDispatcher = { _, _ -> broadcastSent.set(true) }

            // (a) recordFootPodCalibration returns -1L
            val updatedOnNegOne = FootPodPostWorkoutCalibrator.calibratePostWorkout(
                context = context, workoutId = 777L, samplesDb = fpSamplesDb, tableName = fpTable,
                rawRows = rawRows, smoothedOdometry = smoothedOdometry,
                smoothedAltitude = smoothedAltitude, pauseMask = pauseMask
            )
            assertEquals("Returning -1L from recordFootPodCalibration must abort calibration", 0, updatedOnNegOne)
            verify(exactly = 1) {
                failingEquipRepo.recordFootPodCalibration(podId, null, any(), any(), any(), 777L, any(), false)
            }
            assertEquals(
                "Devices.db calibrationFactor must be restored to prior 1.000 on -1L return",
                1.000, devicesDb.getCalibrationFactor(podId), 1e-6
            )
            assertFalse("CALIBRATION_FACTOR_CHANGED broadcast must be skipped on -1L rollback", broadcastSent.get())

            // (b) recordFootPodCalibration throws exception
            every {
                failingEquipRepo.recordFootPodCalibration(any(), any(), any(), any(), any(), any(), any(), any())
            } throws IllegalStateException("Equipment.db disk full")
            val updatedOnThrow = FootPodPostWorkoutCalibrator.calibratePostWorkout(
                context = context, workoutId = 777L, samplesDb = fpSamplesDb, tableName = fpTable,
                rawRows = rawRows, smoothedOdometry = smoothedOdometry,
                smoothedAltitude = smoothedAltitude, pauseMask = pauseMask
            )
            assertEquals("Throwing recordFootPodCalibration must abort calibration", 0, updatedOnThrow)
            assertEquals(
                "Devices.db calibrationFactor must be restored to prior 1.000 on exception",
                1.000, devicesDb.getCalibrationFactor(podId), 1e-6
            )
            assertFalse("CALIBRATION_FACTOR_CHANGED broadcast must be skipped on throw rollback", broadcastSent.get())
        } finally {
            if (fpSamplesDb.isOpen) fpSamplesDb.close()
            EquipmentRepository.resetForTesting(null)
            FootPodPostWorkoutCalibrator.resetForTesting()
        }
    }
}
