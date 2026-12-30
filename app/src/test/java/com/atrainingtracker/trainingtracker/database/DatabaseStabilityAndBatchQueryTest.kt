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
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.filters.FilterType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.WorkoutClusterDatabaseManager.WorkoutClusterContract
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.database.hrv.HrvPostWorkoutRecomputer
import com.atrainingtracker.trainingtracker.database.hrv.WorkoutRrRepository
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.tracking.ViewSize
import com.google.android.gms.maps.model.LatLng
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.spyk
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Regression suite for `REQ-STB-046` / `TST-STB-046` (`ATT-10138`, Findings `G-09` & `G-14`):
 * - `TST-STB-046.1`: `CancellationException` propagation in `database/` `suspend fun`s, removal of
 *   dead `recomputeWorkoutBlocking` wrappers, non-blocking `MilestoneAutoNamingManager`, and
 *   singleton `WorkoutClusterRepository` scope reuse.
 * - `TST-STB-046.2`: Chunked `<= 500`-arg SQLite `IN (?, ...)` queries for `> 1,000` IDs across
 *   `getExtremaForWorkouts`, `getCardioPowerDynamicsForWorkouts`, and `getClusterNamesForIds`.
 * - `TST-STB-046.3`: Hot-path `PRAGMA table_info` caching in `TrackingViewsDatabaseManager` and
 *   `WorkoutMmpBenchmarkQueries` plus collapsed single-scan MMP benchmarks.
 * - `TST-STB-046.4`: Batched query-count reduction in `ClusterWorkoutDataPort`,
 *   `WorkoutClusterReconciler`, and `WorkoutClusterRepository.refreshClusters` Phase 2, plus
 *   `SportTypeEquipmentLinkManager` `CONFLICT_IGNORE` and `equipment_id` index.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DatabaseStabilityAndBatchQueryTest {

    private lateinit var context: Context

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
        unmockkAll()
        setStaticField(TrainingApplication::class.java, "cAppContext", null)
        setStaticField(TrainingApplication::class.java, "cSharedPreferences", null)
    }

    private fun resetSingletons() {
        WorkoutClusterRepository.resetForTesting(null)
        WorkoutClusterDatabaseManager.resetForTesting(null)
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        RoutesDatabaseManager.resetForTesting(null)
        TrackingViewsDatabaseManager.resetForTesting()
        SportTypeEquipmentLinkManager.resetForTesting()
        WorkoutRrRepository.resetForTesting(null)
        WorkoutMmpBenchmarkQueries.clearSchemaCacheForTesting()
        SportTypesRepository.resetForTesting(null)
        listOf(
            WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper.DB_NAME,
            WorkoutClusterDatabaseManager.DB_NAME,
            RoutesDatabaseManager.RoutesDbHelper.DB_NAME,
            TrackingViewsDatabaseManager.TrackingViewsDbHelper.DB_NAME,
            SportTypeEquipmentLinkManager.DB_NAME
        ).forEach { runCatching { context.deleteDatabase(it) } }
    }

    private fun setStaticField(clazz: Class<*>, fieldName: String, value: Any?) {
        runCatching {
            val field = clazz.getDeclaredField(fieldName)
            field.isAccessible = true
            field.set(null, value)
        }
    }

    // -------------------------------------------------------------------------
    // TST-STB-046.1: CancellationException propagation, zero dead runBlocking & singleton scope reuse
    // -------------------------------------------------------------------------

    @Tst("TST-STB-046.1")
    @Test
    fun databaseSuspendFunctions_propagateCancellationExceptionUnswallowed() {
        // 1. WorkoutSamplesRepository.getSamples
        val cancellingDb = mockk<SQLiteDatabase>(relaxed = true)
        every { cancellingDb.isOpen } returns true
        every { cancellingDb.query(any<String>(), any(), any(), any(), any(), any(), any()) } throws
            CancellationException("samples cancelled")
        val mockSamplesMgr = mockk<WorkoutSamplesDatabaseManager>(relaxed = true)
        every { mockSamplesMgr.database } returns cancellingDb
        val samplesRepo = WorkoutSamplesRepository(context) { mockSamplesMgr }
        assertThrows(CancellationException::class.java) {
            runBlocking { samplesRepo.getSamples("2026_12_08_test") }
        }

        // 2. WorkoutPhotoManager.addPhoto
        val cancellingContext = mockk<Context>(relaxed = true)
        every { cancellingContext.filesDir } returns context.filesDir
        every { cancellingContext.contentResolver } throws CancellationException("photo cancelled")
        assertThrows(CancellationException::class.java) {
            runBlocking { WorkoutPhotoManager.addPhoto(cancellingContext, 42L, Uri.parse("content://photo/1")) }
        }

        // 3. ErtsPostWorkoutRecomputer.recomputeWorkout
        val mockSummaries = mockk<WorkoutSummariesDatabaseManager>(relaxed = true)
        every { mockSummaries.getBaseFileName(42L) } throws CancellationException("erts cancelled")
        WorkoutSummariesDatabaseManager.setInstanceForTesting(mockSummaries)
        assertThrows(CancellationException::class.java) {
            runBlocking { ErtsPostWorkoutRecomputer.recomputeWorkout(context, 42L) }
        }

        // 4. HrvPostWorkoutRecomputer.recomputeWorkout
        every { mockSummaries.getBaseFileName(99L) } returns "hrv_99"
        val mockRrRepo = mockk<WorkoutRrRepository>(relaxed = true)
        coEvery { mockRrRepo.getIntervalsForWorkout(99L) } throws CancellationException("hrv cancelled")
        WorkoutRrRepository.resetForTesting(mockRrRepo)
        assertThrows(CancellationException::class.java) {
            runBlocking { HrvPostWorkoutRecomputer.recomputeWorkout(context, 99L) }
        }

        // 5. WorkoutClusterRepository.loadAllClustersLightweight
        val mockClusterDb = mockk<WorkoutClusterDatabaseManager>(relaxed = true)
        every { mockClusterDb.getAllClusters() } returns listOf(
            WorkoutCluster(
                id = 1L,
                name = "Loop",
                probableSportId = 1L,
                startLat = 48.0,
                startLng = 11.0,
                endLat = 48.1,
                endLng = 11.1,
                maxDispLat = 48.05,
                maxDispLng = 11.05,
                refDistance = 10_000.0,
                hitCount = 1,
                bSportType = BSportType.BIKE
            )
        )
        WorkoutClusterDatabaseManager.resetForTesting(mockClusterDb)
        every { mockSummaries.getWorkoutClusterStatsForAllClusters() } throws CancellationException("stats cancelled")
        val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val clusterRepo = WorkoutClusterRepository(context, testScope, Dispatchers.Unconfined)
            assertThrows(CancellationException::class.java) {
                runBlocking { clusterRepo.loadAllClustersLightweight() }
            }
        } finally {
            testScope.cancel()
        }
    }

    @Tst("TST-STB-046.1")
    @Test
    fun deadRunBlockingWrappers_removedAndClusterRepositoryReusesSingletonScope() {
        val ertsMethods = ErtsPostWorkoutRecomputer::class.java.declaredMethods.map { it.name }
        val hrvMethods = HrvPostWorkoutRecomputer::class.java.declaredMethods.map { it.name }
        assertFalse("ErtsPostWorkoutRecomputer must not declare dead recomputeWorkoutBlocking", "recomputeWorkoutBlocking" in ertsMethods)
        assertFalse("HrvPostWorkoutRecomputer must not declare dead recomputeWorkoutBlocking", "recomputeWorkoutBlocking" in hrvMethods)

        val first = WorkoutClusterRepository.getInstance(context)
        val firstScope = first.getRepositoryScopeForTesting()
        assertTrue("Owned repository scope must be active", firstScope.isActive)

        repeat(5) {
            val again = WorkoutClusterRepository.getInstance(context)
            assertSame("getInstance(context) must return singleton instance", first, again)
            assertSame("getInstance(context) must reuse singleton CoroutineScope", firstScope, again.getRepositoryScopeForTesting())
        }

        WorkoutClusterRepository.resetForTesting(null)
        assertFalse("resetForTesting(null) must cancel owned CoroutineScope", firstScope.isActive)
    }

    // -------------------------------------------------------------------------
    // TST-STB-046.2: Chunked <= 500-arg SQLite IN queries for > 1,000 IDs
    // -------------------------------------------------------------------------

    @Tst("TST-STB-046.2")
    @Test
    fun chunkedInQueries_handleOver1000IdsWithoutSqliteExceptionOrDuplicates() {
        val totalIds = 1_250
        val idListWithDuplicates = (1L..totalIds.toLong()).toList() + listOf(1L, 500L, 501L, 1_000L, 1_250L)

        // Verify chunker bounds strictly at <= 500 and deduplicates
        val chunks = SqliteSchemaUtils.chunkLongIdsAsStrings(idListWithDuplicates)
        assertEquals("1,250 unique IDs must split into 3 chunks of <= 500", 3, chunks.size)
        assertEquals(500, chunks[0].size)
        assertEquals(500, chunks[1].size)
        assertEquals(250, chunks[2].size)
        assertTrue(chunks.all { it.size <= SqliteSchemaUtils.MAX_SQL_IN_CLAUSE_ARGS })
        assertTrue(SqliteSchemaUtils.chunkLongIdsAsStrings(emptyList()).isEmpty())

        // Seed WorkoutSummaries.db with 1,250 extrema & cardio_power_dynamics rows
        val summariesMgr = WorkoutSummariesDatabaseManager.getInstance(context)
        val summariesDb = summariesMgr.database
        summariesDb.beginTransaction()
        try {
            for (id in 1L..totalIds.toLong()) {
                val extCv = ContentValues().apply {
                    put(WorkoutSummaries.WORKOUT_ID, id)
                    put(WorkoutSummaries.SENSOR_TYPE, SensorType.HR.name)
                    put(WorkoutSummaries.EXTREMA_TYPE, ExtremaType.MAX.name)
                    put(WorkoutSummaries.VALUE, 120.0 + (id % 60))
                }
                summariesDb.insertOrThrow(WorkoutSummaries.TABLE_EXTREMA_VALUES, null, extCv)

                val cpdCv = ContentValues().apply {
                    put(WorkoutSummaries.CPD_WORKOUT_ID, id)
                    put(WorkoutSummaries.CPD_TAU_START, 30.0)
                    put(WorkoutSummaries.CPD_HR0_START, 95.0)
                    put(WorkoutSummaries.CPD_K_START, 0.25)
                    put(WorkoutSummaries.CPD_HR200_START, 145.0)
                    put(WorkoutSummaries.CPD_R2_START, 0.92)
                    put(WorkoutSummaries.CPD_RMSE_START, 2.1)
                }
                summariesDb.insertOrThrow(WorkoutSummaries.TABLE_CARDIO_POWER_DYNAMICS, null, cpdCv)
            }
            summariesDb.setTransactionSuccessful()
        } finally {
            summariesDb.endTransaction()
        }

        // Empty-input fast-path
        assertTrue(summariesMgr.getExtremaForWorkouts(emptyList()).isEmpty())
        assertTrue(summariesMgr.getCardioPowerDynamicsForWorkouts(emptyList()).isEmpty())

        // > 1,000 IDs with duplicates -> exact count, zero duplicates, zero SQLiteException
        val extrema = summariesMgr.getExtremaForWorkouts(idListWithDuplicates)
        assertEquals("Every seeded workout must return exactly 1 extrema row", totalIds, extrema.size)
        assertEquals(totalIds, extrema.map { it.workoutId }.toSet().size)

        val cpd = summariesMgr.getCardioPowerDynamicsForWorkouts(idListWithDuplicates)
        assertEquals("Every seeded workout must return a CardioPowerDynamicsRecord", totalIds, cpd.size)
        assertNotNull(cpd[1L])
        assertNotNull(cpd[501L])
        assertNotNull(cpd[1_250L])

        // Seed WorkoutClusters.db with 1,250 clusters
        val clusterMgr = WorkoutClusterDatabaseManager.getInstance(context)
        val clusterDb = clusterMgr.getDatabase()
        val insertedClusterIds = ArrayList<Long>(totalIds)
        clusterDb.beginTransaction()
        try {
            for (i in 1..totalIds) {
                val cv = ContentValues().apply {
                    put(WorkoutClusterContract.COLUMN_NAME, "Cluster $i")
                    put(WorkoutClusterContract.COLUMN_START_LAT, 48.0)
                    put(WorkoutClusterContract.COLUMN_START_LNG, 11.0)
                    put(WorkoutClusterContract.COLUMN_END_LAT, 48.1)
                    put(WorkoutClusterContract.COLUMN_END_LNG, 11.1)
                    put(WorkoutClusterContract.COLUMN_MAX_DISP_LAT, 48.05)
                    put(WorkoutClusterContract.COLUMN_MAX_DISP_LNG, 11.05)
                    put(WorkoutClusterContract.COLUMN_REF_DISTANCE, 10_000.0)
                    put(WorkoutClusterContract.COLUMN_HIT_COUNT, 1)
                }
                insertedClusterIds.add(clusterDb.insertOrThrow(WorkoutClusterContract.TABLE_NAME, null, cv))
            }
            clusterDb.setTransactionSuccessful()
        } finally {
            clusterDb.endTransaction()
        }

        assertTrue(clusterMgr.getClusterNamesForIds(emptyList()).isEmpty())
        val names = clusterMgr.getClusterNamesForIds(insertedClusterIds + insertedClusterIds.take(10))
        assertEquals(totalIds, names.size)
        assertEquals("Cluster 1", names[insertedClusterIds.first()])
        assertEquals("Cluster 1250", names[insertedClusterIds.last()])
    }

    // -------------------------------------------------------------------------
    // TST-STB-046.3: PRAGMA table_info caching & collapsed MMP snapshot queries
    // -------------------------------------------------------------------------

    @Tst("TST-STB-046.3")
    @Test
    fun trackingViewsAndMmpBenchmarkQueries_cachePragmaAndReduceScanCount() {
        // Part A: TrackingViewsDatabaseManager caches PRAGMA table_info(Rows) across repeated tile edits
        val tvMgr = TrackingViewsDatabaseManager.getInstance(context)
        val realTvDb = tvMgr.database
        val tabId = realTvDb.rawQuery(
            "SELECT ${TrackingViewsDatabaseManager.TrackingViewsDbHelper.C_ID} FROM ${TrackingViewsDatabaseManager.TrackingViewsDbHelper.VIEWS_TABLE} LIMIT 1",
            null
        ).use { c ->
            assertTrue(c.moveToFirst())
            c.getLong(0)
        }

        var pragmaCount = 0
        mockkStatic(SqliteSchemaUtils::class)
        every { SqliteSchemaUtils.getTableColumnNames(any(), any()) } answers {
            pragmaCount++
            callOriginal()
        }
        every { SqliteSchemaUtils.hasColumn(any(), any(), any()) } answers {
            callOriginal()
        }

        tvMgr.insertSensorFieldAt(tabId, 1, 1, SensorType.HR, ViewSize.NORMAL, null, FilterType.INSTANTANEOUS, 1.0)
        tvMgr.insertSensorFieldAt(tabId, 2, 1, SensorType.SPEED_mps, ViewSize.NORMAL, null, FilterType.INSTANTANEOUS, 1.0)
        tvMgr.updateSensorView(1L, SensorType.POWER, ViewSize.NORMAL, null, FilterType.INSTANTANEOUS, 1.0)
        assertEquals("3 tile edits must issue at most 1 PRAGMA table_info(Rows) call", 1, pragmaCount)

        // Resetting invalidates the cache cleanly
        TrackingViewsDatabaseManager.resetForTesting()
        val tvMgrAfterReset = TrackingViewsDatabaseManager.getInstance(context)
        tvMgrAfterReset.updateSensorView(1L, SensorType.HR, ViewSize.NORMAL, null, FilterType.INSTANTANEOUS, 1.0)
        assertEquals("Cache must refresh after resetForTesting()", 2, pragmaCount)

        // Part B: WorkoutMmpBenchmarkQueries caches excludeFromPrs PRAGMA and uses 1 combined benchmark scan
        val summariesMgr = WorkoutSummariesDatabaseManager.getInstance(context)
        val realSummariesDb = summariesMgr.database
        val nowSec = 1_760_000_000L

        fun insertRide(id: Long, epochSec: Long, peak5s: Double, peak1m: Double) {
            val iso = java.time.Instant.ofEpochSecond(epochSec)
                .atOffset(java.time.ZoneOffset.UTC)
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
            val wCv = ContentValues().apply {
                put(WorkoutSummaries.C_ID, id)
                put(WorkoutSummaries.FILE_BASE_NAME, "ride_$id")
                put(WorkoutSummaries.TIME_START, iso)
                put(WorkoutSummaries.EXCLUDE_FROM_PRS, 0)
            }
            realSummariesDb.insertOrThrow(WorkoutSummaries.TABLE, null, wCv)
            listOf(SensorType.POWER_PEAK_5S to peak5s, SensorType.POWER_PEAK_1M to peak1m).forEach { (sensor, watts) ->
                val eCv = ContentValues().apply {
                    put(WorkoutSummaries.WORKOUT_ID, id)
                    put(WorkoutSummaries.SENSOR_TYPE, sensor.name)
                    put(WorkoutSummaries.EXTREMA_TYPE, ExtremaType.MAX.name)
                    put(WorkoutSummaries.VALUE, watts)
                }
                realSummariesDb.insertOrThrow(WorkoutSummaries.TABLE_EXTREMA_VALUES, null, eCv)
            }
        }

        insertRide(1L, nowSec - 10L * 86_400L, 900.0, 480.0)   // within 42d
        insertRide(2L, nowSec - 60L * 86_400L, 950.0, 500.0)   // within 90d
        insertRide(3L, nowSec - 200L * 86_400L, 1_000.0, 520.0) // within 12m
        insertRide(4L, nowSec - 500L * 86_400L, 1_100.0, 550.0) // all-time only
        insertRide(5L, nowSec, 850.0, 460.0)                    // current ride

        val dbSpy = spyk(realSummariesDb)
        val rawQueries = mutableListOf<String>()
        every { dbSpy.rawQuery(any<String>(), any()) } answers {
            rawQueries.add(firstArg())
            callOriginal()
        }

        val snap1 = WorkoutMmpBenchmarkQueries.loadWorkoutMmpSnapshot(dbSpy, null, 5L, nowSec)
        assertEquals(850.0, snap1.sessionPeaks[5]!!, 0.01)
        assertEquals(900.0, snap1.rolling42DayPrExcludingCurrent[5]!!, 0.01)
        assertEquals(950.0, snap1.rolling90DayPrExcludingCurrent[5]!!, 0.01)
        assertEquals(1_000.0, snap1.rolling12MonthPrExcludingCurrent[5]!!, 0.01)
        assertEquals(1_100.0, snap1.allTimePrExcludingCurrent[5]!!, 0.01)

        val pragmaCalls1 = rawQueries.count { it.startsWith("PRAGMA table_info", ignoreCase = true) }
        val joinScans1 = rawQueries.count { it.contains("INNER JOIN ${WorkoutSummaries.TABLE}", ignoreCase = true) }
        assertEquals("First snapshot must run at most 1 PRAGMA table_info", 1, pragmaCalls1)
        assertEquals("First snapshot must run 1 combined benchmark JOIN scan (not 4)", 1, joinScans1)

        rawQueries.clear()
        val snap2 = WorkoutMmpBenchmarkQueries.loadWorkoutMmpSnapshot(dbSpy, null, 5L, nowSec)
        assertEquals(snap1.allTimePrExcludingCurrent, snap2.allTimePrExcludingCurrent)
        assertTrue(WorkoutPowerOutlierQueries.hasPowerOutlierStateColumn(dbSpy))
        WorkoutPowerOutlierQueries.queryPowerOutlierState(dbSpy, 5L)
        val pragmaCalls2 = rawQueries.count { it.startsWith("PRAGMA table_info", ignoreCase = true) }
        assertEquals("Second snapshot and shared outlier checks on same (db, version) must run 0 PRAGMA table_info calls", 0, pragmaCalls2)

        WorkoutPowerOutlierQueries.clearSchemaCacheForTesting()
        rawQueries.clear()
        WorkoutMmpBenchmarkQueries.loadWorkoutMmpSnapshot(dbSpy, null, 5L, nowSec)
        val pragmaCallsAfterClear = rawQueries.count { it.startsWith("PRAGMA table_info", ignoreCase = true) }
        assertEquals("Shared cache reset must refresh with exactly 1 PRAGMA table_info call", 1, pragmaCallsAfterClear)
    }

    @Tst("TST-STB-046.3")
    @Test
    fun trackingViews_unversionedDbRefreshesCapabilitiesAfterAlterTable() {
        val unversionedDb = SQLiteDatabase.create(null)
        assertEquals("In-memory DB must start unversioned (version == 0)", 0, unversionedDb.version)
        val rowsTable = TrackingViewsDatabaseManager.TrackingViewsDbHelper.ROWS_TABLE
        val rowIdCol = TrackingViewsDatabaseManager.TrackingViewsDbHelper.ROW_ID
        val colWeightCol = TrackingViewsDatabaseManager.TrackingViewsDbHelper.COL_WEIGHT
        try {
            unversionedDb.execSQL(
                "CREATE TABLE $rowsTable (" +
                    "$rowIdCol INTEGER PRIMARY KEY, " +
                    "${TrackingViewsDatabaseManager.TrackingViewsDbHelper.VIEW_ID} INTEGER, " +
                    "${TrackingViewsDatabaseManager.TrackingViewsDbHelper.ROW_NR} INTEGER, " +
                    "${TrackingViewsDatabaseManager.TrackingViewsDbHelper.COL_NR} INTEGER, " +
                    "${TrackingViewsDatabaseManager.TrackingViewsDbHelper.SENSOR_TYPE} TEXT, " +
                    "${TrackingViewsDatabaseManager.TrackingViewsDbHelper.VIEW_SIZE} TEXT, " +
                    "${TrackingViewsDatabaseManager.TrackingViewsDbHelper.SOURCE_DEVICE_ID} INTEGER, " +
                    "${TrackingViewsDatabaseManager.TrackingViewsDbHelper.FILTER_TYPE} TEXT, " +
                    "${TrackingViewsDatabaseManager.TrackingViewsDbHelper.FILTER_CONSTANT} REAL)"
            )
            unversionedDb.execSQL(
                "INSERT INTO $rowsTable ($rowIdCol, ${TrackingViewsDatabaseManager.TrackingViewsDbHelper.VIEW_ID}, " +
                    "${TrackingViewsDatabaseManager.TrackingViewsDbHelper.ROW_NR}, " +
                    "${TrackingViewsDatabaseManager.TrackingViewsDbHelper.COL_NR}) VALUES (1, 1, 1, 1)"
            )

            val tvMgr = TrackingViewsDatabaseManager.getInstance(context)
            tvMgr.setDatabaseForTesting(unversionedDb)

            // First edit on unversioned DB missing ColWeight must NOT freeze negative capability flags
            tvMgr.updateSensorView(1L, SensorType.HR, ViewSize.NORMAL, null, FilterType.INSTANTANEOUS, 1.0, true, false, 1.75f, false, 60, null)

            // Add ColWeight via ALTER TABLE without bumping DB version (still version == 0)
            unversionedDb.execSQL("ALTER TABLE $rowsTable ADD COLUMN $colWeightCol REAL DEFAULT 1.0")

            // Subsequent edit must refresh schema capabilities and persist ColWeight = 1.75f
            tvMgr.updateSensorView(1L, SensorType.POWER, ViewSize.NORMAL, null, FilterType.INSTANTANEOUS, 1.0, true, false, 1.75f, false, 60, null)
            val storedWeight = unversionedDb.rawQuery("SELECT $colWeightCol FROM $rowsTable WHERE $rowIdCol = 1", null).use { c ->
                assertTrue(c.moveToFirst())
                c.getFloat(0)
            }
            assertEquals("Unversioned DB must refresh PRAGMA capabilities after ALTER TABLE", 1.75f, storedWeight, 1e-4f)

            // Once all capability columns exist even on version == 0, repeated edits hit the cache
            unversionedDb.execSQL("ALTER TABLE $rowsTable ADD COLUMN ${TrackingViewsDatabaseManager.TrackingViewsDbHelper.SHOW_VALUE} INTEGER DEFAULT 1")
            unversionedDb.execSQL("ALTER TABLE $rowsTable ADD COLUMN ${TrackingViewsDatabaseManager.TrackingViewsDbHelper.SHOW_BAR} INTEGER DEFAULT 0")
            unversionedDb.execSQL("ALTER TABLE $rowsTable ADD COLUMN ${TrackingViewsDatabaseManager.TrackingViewsDbHelper.SHOW_GRAPH} INTEGER DEFAULT 0")
            unversionedDb.execSQL("ALTER TABLE $rowsTable ADD COLUMN ${TrackingViewsDatabaseManager.TrackingViewsDbHelper.GRAPH_HORIZON_S} INTEGER DEFAULT 60")
            unversionedDb.execSQL("ALTER TABLE $rowsTable ADD COLUMN ${TrackingViewsDatabaseManager.TrackingViewsDbHelper.GRAPH_COLOR} TEXT DEFAULT 'default'")

            var pragmaCount = 0
            mockkStatic(SqliteSchemaUtils::class)
            every { SqliteSchemaUtils.getTableColumnNames(any(), any()) } answers {
                pragmaCount++
                callOriginal()
            }
            tvMgr.updateSensorView(1L, SensorType.HR, ViewSize.NORMAL, null, FilterType.INSTANTANEOUS, 1.0, true, true, 1.5f, true, 120, "accent")
            tvMgr.updateSensorView(1L, SensorType.POWER, ViewSize.NORMAL, null, FilterType.INSTANTANEOUS, 1.0, true, true, 1.25f, true, 120, "accent")
            assertEquals("Once all capability columns exist on version == 0, cache must serve repeat edits with 1 PRAGMA", 1, pragmaCount)
        } finally {
            TrackingViewsDatabaseManager.resetForTesting()
            unversionedDb.close()
        }
    }

    // -------------------------------------------------------------------------
    // TST-STB-046.4: Batched cluster queries & SportTypeEquipmentLinkManager index/CONFLICT_IGNORE
    // -------------------------------------------------------------------------

    @Tst("TST-STB-046.4")
    @Test
    fun clusterReconcilerAndBoundsAndRefresh_reduceQueryCountAndLinkManagerHandlesDuplicates() {
        // 1. Seed 10 member workouts for cluster 77 in real WorkoutSummaries.db
        val summariesMgr = WorkoutSummariesDatabaseManager.getInstance(context)
        val realSummariesDb = summariesMgr.database
        val clusterId = 77L
        val memberCount = 10
        realSummariesDb.beginTransaction()
        try {
            for (i in 1..memberCount) {
                val wId = i.toLong()
                val wCv = ContentValues().apply {
                    put(WorkoutSummaries.C_ID, wId)
                    put(WorkoutSummaries.WORKOUT_NAME, "Ride $i")
                    put(WorkoutSummaries.FILE_BASE_NAME, "ride_$i")
                    put(WorkoutSummaries.SPORT_ID, 2L)
                    put(WorkoutSummaries.CLUSTER_ID, clusterId)
                    put(WorkoutSummaries.DISTANCE_TOTAL_m, 10_000.0 + i * 100.0)
                    put(WorkoutSummaries.TIME_START, "2026-12-0${(i % 9) + 1} 08:00:0$i")
                    put(WorkoutSummaries.MAP_POLYLINE, "poly_$i")
                    put(WorkoutSummaries.BOUND_MIN_LAT, 48.0 - i * 0.001)
                    put(WorkoutSummaries.BOUND_MIN_LNG, 11.0 - i * 0.001)
                    put(WorkoutSummaries.BOUND_MAX_LAT, 48.1 + i * 0.001)
                    put(WorkoutSummaries.BOUND_MAX_LNG, 11.1 + i * 0.001)
                }
                realSummariesDb.insertOrThrow(WorkoutSummaries.TABLE, null, wCv)

                fun addPos(sensor: SensorType, type: ExtremaType, lat: Double, lng: Double) {
                    val cv = ContentValues().apply {
                        put(WorkoutSummaries.WORKOUT_ID, wId)
                        put(WorkoutSummaries.SENSOR_TYPE, sensor.name)
                        put(WorkoutSummaries.EXTREMA_TYPE, type.name)
                        put(WorkoutSummaries.VALUE, lat)
                        put(WorkoutSummaries.LATITUDE, lat)
                        put(WorkoutSummaries.LONGITUDE, lng)
                    }
                    realSummariesDb.insertOrThrow(WorkoutSummaries.TABLE_EXTREMA_VALUES, null, cv)
                }
                addPos(SensorType.LATITUDE, ExtremaType.START, 48.0, 11.0)
                addPos(SensorType.LATITUDE, ExtremaType.END, 48.1, 11.1)
                addPos(SensorType.LINE_DISTANCE_m, ExtremaType.MAX, 48.05, 11.05)
                addPos(SensorType.ALTITUDE, ExtremaType.MIN, 48.01, 11.01)
                addPos(SensorType.ALTITUDE, ExtremaType.MAX, 48.09, 11.09)
            }
            realSummariesDb.setTransactionSuccessful()
        } finally {
            realSummariesDb.endTransaction()
        }

        val dbSpy = spyk(realSummariesDb)
        var queryCount = 0
        every { dbSpy.query(any<String>(), any(), any(), any(), any(), any(), any()) } answers {
            queryCount++
            callOriginal()
        }
        every { dbSpy.query(any<String>(), any(), any(), any(), any(), any(), any(), any()) } answers {
            queryCount++
            callOriginal()
        }
        summariesMgr.setDatabaseForTesting(dbSpy)

        // 1a. getWorkoutRouteBounds executes exactly 1 query (not 4)
        val port = SummariesManagerClusterWorkoutDataPort(context)
        val bounds = port.getWorkoutRouteBounds(1L)
        assertEquals(47.999, bounds.minLat!!, 0.0001)
        assertEquals(10.999, bounds.minLng!!, 0.0001)
        assertEquals(48.101, bounds.maxLat!!, 0.0001)
        assertEquals(11.101, bounds.maxLng!!, 0.0001)
        assertEquals("getWorkoutRouteBounds must execute strictly 1 SQL query", 1, queryCount)

        // 1b. WorkoutClusterReconciler.recomputeClusterFromMembers executes <= 2 queries for 10 members (not 70+)
        queryCount = 0
        val baseCluster = WorkoutCluster(
            id = clusterId,
            name = "Loop 77",
            probableSportId = 2L,
            startLat = 0.0,
            startLng = 0.0,
            endLat = 0.0,
            endLng = 0.0,
            maxDispLat = 0.0,
            maxDispLng = 0.0,
            refDistance = 0.0,
            hitCount = 10,
            bSportType = BSportType.BIKE
        )
        val rec = WorkoutClusterReconciler.recomputeClusterFromMembers(context, port, baseCluster)
        assertEquals(memberCount, rec.memberCount)
        assertEquals(48.0, rec.cluster.startLat, 0.0001)
        assertEquals(48.1, rec.cluster.endLat, 0.0001)
        assertEquals(48.05, rec.cluster.maxDispLat, 0.0001)
        assertEquals(48.01, rec.cluster.minAltLat!!, 0.0001)
        assertEquals(48.09, rec.cluster.maxAltLat!!, 0.0001)
        assertEquals(5, rec.cluster.previewPaths.size)
        assertEquals(48.0 - 10 * 0.001, rec.cluster.minLat!!, 0.0001)
        assertEquals(48.1 + 10 * 0.001, rec.cluster.maxLat!!, 0.0001)
        assertTrue("Reconciling 10 members must execute <= 2 SQL queries (was $queryCount)", queryCount <= 2)

        // 2. RoutesDatabaseManager batch helpers + WorkoutClusterRepository Phase 2 zero N+1 getRouteByClusterId
        val routesMgr = spyk(RoutesDatabaseManager.getInstance(context))
        RoutesDatabaseManager.resetForTesting(routesMgr)
        val routeId = routesMgr.insertRoute(
            RouteSummary(
                id = 0L,
                externalId = "local_77",
                name = "Linked Loop",
                description = "Test route",
                isSelected = false,
                distance = 10_000.0,
                elevationGain = 100.0,
                bSportType = BSportType.BIKE,
                source = RouteSource.LOCAL_GPX,
                clusterId = clusterId
            ),
            listOf(
                PathPoint(distance = 0.0, latLng = LatLng(48.0, 11.0), altitude = 500.0),
                PathPoint(distance = 10_000.0, latLng = LatLng(48.1, 11.1), altitude = 550.0)
            )
        )
        assertTrue(routeId > 0L)
        assertTrue(clusterId in routesMgr.getLinkedClusterIds())
        val batchedPaths = routesMgr.getRoutePathsForClusterIds(listOf(clusterId, 999L))
        assertEquals(2, batchedPaths[clusterId]?.size)

        val clusterDb = WorkoutClusterDatabaseManager.getInstance(context)
        val c1Id = clusterDb.insertCluster(baseCluster.copy(id = 0L, name = "Phase2 Linked", previewPaths = emptyList()))
        val c2Id = clusterDb.insertCluster(baseCluster.copy(id = 0L, name = "Phase2 Unlinked", previewPaths = emptyList()))
        assertTrue(c1Id > 0L && c2Id > 0L)
        val phase2Scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val phase2Repo = WorkoutClusterRepository(context, phase2Scope, Dispatchers.Unconfined)
            runBlocking { phase2Repo.refreshClusters(forceShowProgress = false, forceCheckIntegrity = true) }
            verify(exactly = 0) { routesMgr.getRouteByClusterId(any()) }
            verify(atLeast = 1) { routesMgr.getLinkedClusterIds() }
        } finally {
            phase2Scope.cancel()
        }

        // 3. SportTypeEquipmentLinkManager: CONFLICT_IGNORE on duplicate IDs + equipment_id index present
        val linkMgr = SportTypeEquipmentLinkManager.getInstance(context)
        linkMgr.updateLinksForSportType(1L, listOf(10L, 10L, 20L, 10L))
        assertEquals(setOf(10L, 20L), linkMgr.getEquipmentIdsForSport(1L).toSet())

        linkMgr.updateLinksForEquipment(10L, listOf(1L, 2L, 2L, 1L))
        assertEquals(setOf(1L, 2L), linkMgr.getSportTypeIdsForEquipment(10L).toSet())

        val hasIndex = linkMgr.getDatabase().rawQuery(
            "SELECT name FROM sqlite_master WHERE type='index' AND name=?",
            arrayOf(SportTypeEquipmentLinkManager.INDEX_EQUIP_ID)
        ).use { c -> c.moveToFirst() }
        assertTrue("SportTypeLinks.db must create ${SportTypeEquipmentLinkManager.INDEX_EQUIP_ID}", hasIndex)
    }
}
