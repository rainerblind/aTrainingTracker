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
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.atrainingtracker.trainingtracker.database

import com.atrainingtracker.trainingtracker.repositories.WorkoutClusterRepository

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.database.MatrixCursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteStatement
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.odometry.SmoothedAltitudeSlopePoint
import com.atrainingtracker.banalservice.odometry.SmoothedOdometryPoint
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.testutil.RealSqliteTestHelper
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.database.hrv.WorkoutRrDatabaseManager
import com.atrainingtracker.trainingtracker.database.hrv.WorkoutRrInterval
import com.atrainingtracker.trainingtracker.elevation.ElevationResult
import com.atrainingtracker.trainingtracker.elevation.ElevationService
import com.atrainingtracker.trainingtracker.elevation.ElevationSource
import com.atrainingtracker.trainingtracker.location.LocationNameResolver
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.repositories.KnownLocationsRepository
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.google.android.gms.maps.model.LatLng
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Behavioral regression verification suite for `ATT-10135` (`REQ-STB-048.1`–`REQ-STB-048.4`):
 * - `TST-STB-048.1` (G-03): Deterministic `SQLiteStatement.close()` across all 7 sites (success & throw).
 * - `TST-STB-048.2` (G-04): Lock/tx-free Geocoder RPCs in `KnownLocationsDatabaseManager` & deferred cluster anchors.
 * - `TST-STB-048.3` (G-06): Off-upgrade `EquipmentDbHelper`, Referencing-First reconciliation + compensation,
 *   `WHEEL_POSITION` & `WheelCircumferenceHistory` preservation, and `DatabaseBackfillManager` generation fencing.
 * - `TST-STB-048.4` (G-10): Canonical 3-DB cluster transactions, `insertCluster > 0` guards, and single-tx ERTS summary.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class DatabaseResourceLockAndAtomicityTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        resetAllSingletons()
    }

    @After
    fun tearDown() {
        unmockkAll()
        resetAllSingletons()
        DatabaseBackfillManager.getEquipmentReconciliationMarkerFile(context)?.delete()
    }

    private fun resetKnownLocationsSingleton() {
        runCatching {
            val f = KnownLocationsDatabaseManager::class.java.getDeclaredField("cInstance")
            f.isAccessible = true
            f.set(null, null)
        }
    }

    private fun setSportTypeLinkManagerForTesting(instance: SportTypeEquipmentLinkManager?) {
        val f = SportTypeEquipmentLinkManager::class.java.getDeclaredField("instance")
        f.isAccessible = true
        f.set(null, instance)
    }

    private fun injectDatabaseField(target: Any, db: SQLiteDatabase) {
        val f = target.javaClass.getDeclaredField("mDatabase")
        f.isAccessible = true
        f.set(target, db)
    }

    private fun resetAllSingletons() {
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        WorkoutRrDatabaseManager.resetForTesting(null)
        LapsDatabaseManager.resetForTesting(null)
        resetKnownLocationsSingleton()
        KnownLocationsRepository.resetForTesting(null)
        WorkoutClusterDatabaseManager.resetForTesting(null)
        WorkoutClusterRepository.resetForTesting(null)
        WorkoutClusterEngine.resetForTesting(null)
        RoutesDatabaseManager.resetForTesting(null)
        RoutesRepository.resetForTesting(null)
        EquipmentDbHelper.resetForTesting(null)
        SportTypeEquipmentLinkManager.resetForTesting()
        SportTypeDatabaseManager.resetForTesting(null)
        SportTypesRepository.resetForTesting(null)
    }

    // =========================================================================
    // TST-STB-048.1 (G-03): Deterministic SQLiteStatement closure across 7 sites
    // =========================================================================

    @Test
    @Tst("TST-STB-048.1")
    fun workoutSamples_fiveStatementSites_closeDeterministicallyOnSuccessAndError() {
        val table = WorkoutSamplesDatabaseManager.getTableName("swim_stmt_test")
        val existingTablesCursor = {
            MatrixCursor(arrayOf("name")).apply { addRow(arrayOf("swim_stmt_test")) }
        }
        val columnsCursor = {
            MatrixCursor(arrayOf("cid", "name", "type", "notnull", "dflt_value", "pk")).apply {
                addRow(arrayOf<Any?>(0, "_id", "INTEGER", 0, null, 1))
                addRow(arrayOf<Any?>(1, "time", "TEXT", 0, null, 0))
                addRow(arrayOf<Any?>(2, SensorType.LAP_NR.name, "INTEGER", 0, null, 0))
                addRow(arrayOf<Any?>(3, SensorType.DISTANCE_m.name, "REAL", 0, null, 0))
                addRow(arrayOf<Any?>(4, SensorType.SPEED_mps.name, "REAL", 0, null, 0))
            }
        }

        fun runLapSites(shouldThrow: Boolean) {
            val mockDb = mockk<SQLiteDatabase>(relaxed = true)
            every { mockDb.isOpen } returns true
            every { mockDb.rawQuery(match { it.contains("sqlite_master") }, any()) } answers { existingTablesCursor() }
            every { mockDb.rawQuery(match { it.startsWith("PRAGMA table_info") }, any()) } answers { columnsCursor() }

            val stmts = mutableListOf<SQLiteStatement>()
            every { mockDb.compileStatement(any()) } answers {
                mockk<SQLiteStatement>(relaxed = true).also { s ->
                    if (shouldThrow) {
                        every { s.executeUpdateDelete() } throws SQLiteException("boom_update")
                        every { s.executeInsert() } throws SQLiteException("boom_insert")
                    } else {
                        every { s.executeUpdateDelete() } returns 1
                        every { s.executeInsert() } returns 1L
                    }
                    stmts.add(s)
                }
            }

            val mgr = WorkoutSamplesDatabaseManager.getInstance(context)
            mgr.setDatabaseForTesting(mockDb)

            runCatching { mgr.incrementLapNumbersFromSample("swim_stmt_test", 10L) }
            runCatching { mgr.decrementLapNumbersAbove("swim_stmt_test", 2L) }
            runCatching { mgr.updateLapNumberForSampleRange("swim_stmt_test", 1L, 5L, 3L) }

            // Branch 4: applySwimKinematicsIntervals update branch (non-empty rows)
            every { mockDb.rawQuery(match { it.startsWith("SELECT _id,") && it.contains(table) }, any()) } answers {
                MatrixCursor(arrayOf("_id", "time", "epoch")).apply {
                    addRow(arrayOf<Any?>(1L, "2026-12-09 00:00:01", 1L))
                }
            }
            runCatching { mgr.patchSwimKinematicsUniform("swim_stmt_test", 1_000L, 2_000L, 1, 25.0) }

            // Branch 5: applySwimKinematicsIntervals insert branch (empty rows)
            every { mockDb.rawQuery(match { it.startsWith("SELECT _id,") && it.contains(table) }, any()) } answers {
                MatrixCursor(arrayOf("_id", "time", "epoch"))
            }
            runCatching { mgr.patchSwimKinematicsUniform("swim_stmt_test", 1_000L, 2_000L, 1, 25.0) }

            assertEquals("All 5 WorkoutSamplesDatabaseManager statement sites must compile", 5, stmts.size)
            stmts.forEach { s -> verify(exactly = 1) { s.close() } }
        }

        runLapSites(shouldThrow = false)
        runLapSites(shouldThrow = true)
    }

    @Test
    @Tst("TST-STB-048.1")
    fun ertsAndWorkoutRr_statementSites_closeDeterministicallyOnSuccessAndError() {
        // Site 6: ErtsPostWorkoutRecomputer.updateSamplesDatabase
        val updateSamplesMethod = ErtsPostWorkoutRecomputer::class.java.getDeclaredMethod(
            "updateSamplesDatabase",
            SQLiteDatabase::class.java, String::class.java, List::class.java, List::class.java, List::class.java,
            ErtsRunningDynamicsRecomputer.ErtsRunningDynamicsPlan::class.java
        ).apply { isAccessible = true }
        listOf(false, true).forEach { shouldThrow ->
            val mockDb = mockk<SQLiteDatabase>(relaxed = true)
            val mockStmt = mockk<SQLiteStatement>(relaxed = true)
            if (shouldThrow) {
                every { mockStmt.executeUpdateDelete() } throws SQLiteException("erts_boom")
            } else {
                every { mockStmt.executeUpdateDelete() } returns 1
            }
            every { mockDb.compileStatement(any()) } returns mockStmt
            every { mockDb.query(any(), isNull(), eq("1=0"), isNull(), isNull(), isNull(), isNull()) } answers {
                MatrixCursor(arrayOf("_id", SensorType.SPEED_mps.name, SensorType.DISTANCE_m.name))
            }
            val rawRows = listOf(
                ErtsPostWorkoutRecomputer.RawSampleRow(
                    rowId = 1L, timestampMs = 1_000L, latitude = 48.0, longitude = 11.0,
                    speedMps = 3.0, bearingDeg = 0.0, accuracyM = 3.0, yawRateRadPerSec = 0.0,
                    rawAltitude = 500.0, referenceAltitude = 500.0, wheelSpeedMps = null
                )
            )
            val odom = listOf(
                SmoothedOdometryPoint(
                    timestampMs = 1_000L, eastMeters = 0.0, northMeters = 0.0,
                    speedMps = 3.0, headingRad = 0.0, gyroBiasRadPerSec = 0.0,
                    latitude = 48.0, longitude = 11.0, bearingDeg = 0.0, deltaDistanceMeters = 3.0
                )
            )
            runCatching {
                updateSamplesMethod.invoke(
                    ErtsPostWorkoutRecomputer, mockDb, "\"erts_stmt_table\"", rawRows, odom, null, null
                )
            }
            verify(exactly = 1) { mockStmt.close() }
        }

        // Site 7: WorkoutRrDatabaseManager.insertIntervals
        listOf(false, true).forEach { shouldThrow ->
            val mockDb = mockk<SQLiteDatabase>(relaxed = true)
            val mockStmt = mockk<SQLiteStatement>(relaxed = true)
            if (shouldThrow) {
                every { mockStmt.executeInsert() } throws SQLiteException("rr_boom")
            } else {
                every { mockStmt.executeInsert() } returns 1L
            }
            every { mockDb.compileStatement(any()) } returns mockStmt

            val mgr = WorkoutRrDatabaseManager.getInstance(context)
            val helperField = WorkoutRrDatabaseManager::class.java.getDeclaredField("dbHelper").apply {
                isAccessible = true
            }
            val mockHelper = mockk<com.atrainingtracker.trainingtracker.database.hrv.WorkoutRrDbHelper>(relaxed = true)
            every { mockHelper.writableDatabase } returns mockDb
            helperField.set(mgr, mockHelper)

            runCatching {
                mgr.insertIntervals(
                    listOf(WorkoutRrInterval(workoutId = 7L, beatIndex = 0, beatTimestampMs = 1_000L, rrMs = 800f))
                )
            }
            verify(exactly = 1) { mockStmt.close() }
            WorkoutRrDatabaseManager.resetForTesting(null)
        }
    }

    // =========================================================================
    // TST-STB-048.2 (G-04): Lock/tx-free Geocoder & deferred cluster anchors
    // =========================================================================

    @Test
    @Tst("TST-STB-048.2")
    fun knownLocations_geocoderRpcRunsStrictlyOutsideMonitorAndTransactions() {
        val dbName = "known_loc_lockfree_test.db"
        context.deleteDatabase(dbName)
        val realDb = context.openOrCreateDatabase(dbName, Context.MODE_PRIVATE, null)
        try {
            KnownLocationsDatabaseManager.KnownLocationsDbHelper(context).onCreate(realDb)
            val mgr = KnownLocationsDatabaseManager.getInstance(context)
            mgr.setDatabaseForTesting(realDb)

            mockkStatic(LocationNameResolver::class)
            mockkObject(LocationNameResolver)
            val rpcCount = AtomicInteger(0)
            val heldLockDuringRpc = AtomicBoolean(false)
            val inTxDuringRpc = AtomicBoolean(false)

            val assertLockAndTxFree: () -> String = {
                rpcCount.incrementAndGet()
                if (Thread.holdsLock(mgr)) heldLockDuringRpc.set(true)
                if (realDb.inTransaction()) inTxDuringRpc.set(true)
                "Munich Trailhead"
            }
            every { LocationNameResolver.resolveLocationNameBlocking(any(), any(), any()) } answers { assertLockAndTxFree() }
            every { LocationNameResolver.resolveLocationNameBlocking(any(), any(), any(), any()) } answers { assertLockAndTxFree() }

            // 1. New discovery via learnLocation
            val pos = LatLng(48.137, 11.576)
            mgr.learnLocation(pos, 520.0, ExtremaType.START)
            assertEquals(1, rpcCount.get())
            assertFalse("Must NOT hold synchronized(this) during learnLocation Geocoder RPC", heldLockDuringRpc.get())
            assertFalse("Must NOT hold SQLite tx during learnLocation Geocoder RPC", inTxDuringRpc.get())

            // 2. Existing non-placeholder location: fast path performs 0 Geocoder RPCs!
            mgr.learnLocation(pos, 521.0, ExtremaType.START)
            mgr.recordWorkoutStart(pos, 522.0)
            assertEquals("Existing named location must NOT invoke Geocoder RPC", 1, rpcCount.get())
            assertEquals(3, mgr.getMyLocation(pos)!!.hitCount)

            // 3. New discovery via recordWorkoutStart + placeholder upgrade via healLegacyLocations
            val pos2 = LatLng(47.800, 11.200)
            mgr.recordWorkoutStart(pos2, 610.0)
            assertEquals(2, rpcCount.get())

            // Insert a legacy placeholder row and heal via ElevationService
            mgr.addNewLocation("Startort (47.50, 11.00)", 0.0, 200, 47.50, 11.00, ExtremaType.START, false, ElevationSource.LEGACY_RAW)
            val mockElev = mockk<ElevationService>()
            every { mockElev.fetchBatchElevations(any()) } answers {
                val coords = firstArg<List<LatLng>>()
                ElevationResult.BatchSuccess(List(coords.size) { 645.0 })
            }
            val healed = mgr.healLegacyLocations(mockElev)
            assertTrue(healed >= 1)
            assertTrue(rpcCount.get() >= 3)
            assertFalse("Must NOT hold synchronized(this) during healLegacyLocations Geocoder RPC", heldLockDuringRpc.get())
            assertFalse("Must NOT hold SQLite tx during healLegacyLocations Geocoder RPC", inTxDuringRpc.get())
        } finally {
            RealSqliteTestHelper.cleanupDatabase(realDb, dbName)
        }
    }

    @Test
    @Tst("TST-STB-048.2")
    fun knownLocations_healLegacyLocations_defeatsToctouOnConcurrentLockRenameAndDelete() {
        val dbName = "known_loc_toctou_heal_test.db"
        context.deleteDatabase(dbName)
        val realDb = context.openOrCreateDatabase(dbName, Context.MODE_PRIVATE, null)
        try {
            KnownLocationsDatabaseManager.KnownLocationsDbHelper(context).onCreate(realDb)
            val mgr = KnownLocationsDatabaseManager.getInstance(context)
            mgr.setDatabaseForTesting(realDb)

            val locLocked = mgr.addNewLocation("Startort (48.10, 11.10)", 500.0, 200, 48.10, 11.10, ExtremaType.START, false, ElevationSource.LEGACY_RAW)!!
            val locRenamed = mgr.addNewLocation("Startort (48.20, 11.20)", 500.0, 200, 48.20, 11.20, ExtremaType.START, false, ElevationSource.LEGACY_RAW)!!
            val locDeleted = mgr.addNewLocation("Startort (48.30, 11.30)", 500.0, 200, 48.30, 11.30, ExtremaType.START, false, ElevationSource.LEGACY_RAW)!!
            val locNormal = mgr.addNewLocation("Startort (48.40, 11.40)", 500.0, 200, 48.40, 11.40, ExtremaType.START, false, ElevationSource.LEGACY_RAW)!!

            mockkStatic(LocationNameResolver::class)
            mockkObject(LocationNameResolver)
            val simulatedConcurrentEdits = AtomicBoolean(false)
            val simulateAndResolve: () -> String = {
                if (simulatedConcurrentEdits.compareAndSet(false, true)) {
                    // Simulate concurrent user edits occurring while Geocoder RPC runs outside lock/tx
                    mgr.updateLocation(locLocked.id, "Locked Peak", 777.0, ElevationSource.MANUAL_USER, true)
                    mgr.updateLocation(locRenamed.id, "Home Climb", 500.0, ElevationSource.LEGACY_RAW, false)
                    mgr.deleteId(locDeleted.id)
                }
                "Geocoded Place"
            }
            every { LocationNameResolver.resolveLocationNameBlocking(any(), any(), any()) } answers { simulateAndResolve() }
            every { LocationNameResolver.resolveLocationNameBlocking(any(), any(), any(), any()) } answers { simulateAndResolve() }

            val mockElev = mockk<ElevationService>()
            every { mockElev.fetchBatchElevations(any()) } answers {
                val coords = firstArg<List<LatLng>>()
                ElevationResult.BatchSuccess(List(coords.size) { 645.0 })
            }

            val healed = mgr.healLegacyLocations(mockElev)
            assertEquals("Only unlocked surviving rows (locRenamed + locNormal) may be healed", 2, healed)

            // 1. Concurrently locked row must retain locked altitude, source, and name
            val afterLocked = mgr.getMyLocation(locLocked.id)
            assertNotNull(afterLocked)
            assertTrue(afterLocked!!.isLocked)
            assertEquals(777.0, afterLocked.altitude, 1e-6)
            assertEquals(ElevationSource.MANUAL_USER, afterLocked.source)
            assertEquals("Locked Peak", afterLocked.name)

            // 2. Concurrently custom-renamed unlocked row heals DEM altitude without clobbering custom name
            val afterRenamed = mgr.getMyLocation(locRenamed.id)
            assertNotNull(afterRenamed)
            assertEquals(645.0, afterRenamed!!.altitude, 1e-6)
            assertEquals(ElevationSource.INTERNET_DEM, afterRenamed.source)
            assertEquals("Home Climb", afterRenamed.name)

            // 3. Concurrently deleted row stays deleted
            assertNull(mgr.getMyLocation(locDeleted.id))

            // 4. Untouched unlocked placeholder row receives both DEM altitude and Geocoded name
            val afterNormal = mgr.getMyLocation(locNormal.id)
            assertNotNull(afterNormal)
            assertEquals(645.0, afterNormal!!.altitude, 1e-6)
            assertEquals(ElevationSource.INTERNET_DEM, afterNormal.source)
            assertEquals("Geocoded Place", afterNormal.name)
        } finally {
            RealSqliteTestHelper.cleanupDatabase(realDb, dbName)
        }
    }

    @Test
    @Tst("TST-STB-048.2")
    fun clusterEngine_migrateHistoryAndLearn_deferStartAnchorsAfterLocksAndTransactions() {
        val summariesDbName = "cluster_anchor_summaries.db"
        val routesDbName = "cluster_anchor_routes.db"
        val clustersDbName = "cluster_anchor_clusters.db"
        context.deleteDatabase(summariesDbName)
        context.deleteDatabase(routesDbName)
        context.deleteDatabase(clustersDbName)
        val sDb = context.openOrCreateDatabase(summariesDbName, Context.MODE_PRIVATE, null)
        val rDb = context.openOrCreateDatabase(routesDbName, Context.MODE_PRIVATE, null)
        val cDb = context.openOrCreateDatabase(clustersDbName, Context.MODE_PRIVATE, null)
        try {
            WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper(context).onCreate(sDb)
            RoutesDatabaseManager.RoutesDbHelper(context).onCreate(rDb)
            WorkoutClusterDatabaseManager.WorkoutClusterDbHelper(context).onCreate(cDb)

            val summariesMgr = WorkoutSummariesDatabaseManager.getInstance(context).also { it.setDatabaseForTesting(sDb) }
            val routesMgr = RoutesDatabaseManager.getInstance(context).also { injectDatabaseField(it, rDb) }
            val clusterMgr = WorkoutClusterDatabaseManager.getInstance(context).also { injectDatabaseField(it, cDb) }

            val mockSportDb = mockk<SportTypeDatabaseManager>(relaxed = true)
            every { mockSportDb.getBSportType(any()) } returns BSportType.BIKE
            SportTypeDatabaseManager.resetForTesting(mockSportDb)

            val seededStarts = mutableListOf<LatLng>()
            val lockHeldDuringAnchor = AtomicBoolean(false)
            val txActiveDuringAnchor = AtomicBoolean(false)

            val engine = WorkoutClusterEngine.getInstance(context)
            val lockField = WorkoutClusterEngine::class.java.getDeclaredField("clusterLock").apply { isAccessible = true }
            val clusterLock = lockField.get(engine)!!

            val mockKnownRepo = mockk<KnownLocationsRepository>(relaxed = true)
            every { mockKnownRepo.getMyLocation(any<LatLng>()) } returns null
            every { mockKnownRepo.recordWorkoutStart(any(), any()) } answers {
                val start = firstArg<LatLng>()
                if (Thread.holdsLock(clusterLock)) lockHeldDuringAnchor.set(true)
                if (sDb.inTransaction() || rDb.inTransaction() || cDb.inTransaction()) txActiveDuringAnchor.set(true)
                seededStarts.add(start)
            }
            KnownLocationsRepository.resetForTesting(mockKnownRepo)

            // Seed one route in Routes.db
            routesMgr.insertRoute(
                RouteSummary(
                    id = 0L, externalId = "ext-isar", name = "Isar Loop", description = "",
                    isSelected = false, distance = 12_000.0, elevationGain = 100.0,
                    bSportType = BSportType.BIKE, source = RouteSource.LOCAL_GPX
                ),
                listOf(
                    PathPoint(0.0, LatLng(48.10, 11.50), 500.0),
                    PathPoint(6_000.0, LatLng(48.15, 11.55), 520.0),
                    PathPoint(12_000.0, LatLng(48.10, 11.50), 500.0)
                )
            )

            engine.migrateHistory(context)
            assertEquals("Deferred anchor must still be seeded post-commit", 1, seededStarts.size)
            assertFalse("clusterLock must NOT be held during ensureStartingLocationAnchor", lockHeldDuringAnchor.get())
            assertFalse("No DB transaction may be active during ensureStartingLocationAnchor", txActiveDuringAnchor.get())
            assertEquals(1, clusterMgr.getAllClusters().size)

            // Also verify direct learnFromWorkout & createAutoClusterFromImport release clusterLock before anchor
            val directId = engine.learnFromWorkout(
                LatLng(48.20, 11.60), LatLng(48.22, 11.62), LatLng(48.21, 11.61), 5_000.0, "Direct Ride", 1L
            )
            assertTrue(directId > 0L)
            assertEquals(2, seededStarts.size)
            assertFalse(lockHeldDuringAnchor.get())
            assertFalse(txActiveDuringAnchor.get())
            // Keep summariesMgr referenced
            assertTrue(summariesMgr.database.isOpen)
        } finally {
            RealSqliteTestHelper.cleanupDatabase(sDb, summariesDbName)
            RealSqliteTestHelper.cleanupDatabase(rDb, routesDbName)
            RealSqliteTestHelper.cleanupDatabase(cDb, clustersDbName)
        }
    }

    // =========================================================================
    // TST-STB-048.3 (G-06): Off-upgrade Equipment, Referencing-First & Marker
    // =========================================================================

    @Test
    @Tst("TST-STB-048.3")
    fun equipmentOnUpgradeV2ToV6_defersCrossDbReconciliationAndWritesMarker() {
        val dbName = "equip_onupgrade_v2_test.db"
        context.deleteDatabase(dbName)
        val eDb = context.openOrCreateDatabase(dbName, Context.MODE_PRIVATE, null)
        try {
            // Install failing singletons to prove onUpgrade NEVER opens WorkoutSummaries.db or SportTypeLinks.db
            val mockSummaries = mockk<WorkoutSummariesDatabaseManager>()
            every { mockSummaries.database } throws AssertionError("onUpgrade must NOT open WorkoutSummaries.db")
            WorkoutSummariesDatabaseManager.setInstanceForTesting(mockSummaries)
            val mockSportMgr = mockk<SportTypeEquipmentLinkManager>()
            every { mockSportMgr.getDatabase() } throws AssertionError("onUpgrade must NOT open SportTypeLinks.db")
            setSportTypeLinkManagerForTesting(mockSportMgr)

            eDb.execSQL(
                "CREATE TABLE ${EquipmentDbHelper.EQUIPMENT} (" +
                    "_id INTEGER PRIMARY KEY AUTOINCREMENT, Name text, SportType text, " +
                    "FrameType int, StravaName text, StravaId text, Retired int default 0)"
            )
            eDb.execSQL("CREATE TABLE ${EquipmentDbHelper.LINKS} (EquipmentId int, ANTDeviceId int)")
            eDb.execSQL("INSERT INTO ${EquipmentDbHelper.EQUIPMENT} (_id, Name, SportType, FrameType) VALUES (1, 'Road', 'BIKE', 3)")
            eDb.execSQL("INSERT INTO ${EquipmentDbHelper.EQUIPMENT} (_id, Name, SportType, FrameType) VALUES (2, 'road', 'BIKE', 3)")

            DatabaseBackfillManager.getEquipmentReconciliationMarkerFile(context)?.delete()
            assertFalse(DatabaseBackfillManager.hasPendingEquipmentReconciliation(context))

            val helper = EquipmentDbHelper(context)
            helper.onUpgrade(eDb, 2, EquipmentDbHelper.DB_VERSION)

            assertTrue("onUpgrade(<3) must write durable reconciliation marker", DatabaseBackfillManager.hasPendingEquipmentReconciliation(context))

            // Plain-JVM null/empty filesDir guard (§5.9)
            val emptyFilesCtx = mockk<Context>(relaxed = true)
            every { emptyFilesCtx.applicationContext } returns emptyFilesCtx
            every { emptyFilesCtx.filesDir } returns File("")
            DatabaseBackfillManager.markEquipmentReconciliationRequired(emptyFilesCtx)
            assertFalse(DatabaseBackfillManager.hasPendingEquipmentReconciliation(emptyFilesCtx))
        } finally {
            RealSqliteTestHelper.cleanupDatabase(eDb, dbName)
        }
    }

    @Test
    @Tst("TST-STB-048.3")
    fun equipmentReconciliation_referencingFirstPreservesWheelPosAndHistoryAndCompensatesOnFailure() {
        val eName = "eq_ref_first_e.db"
        val sName = "eq_ref_first_s.db"
        val wName = "eq_ref_first_w.db"
        context.deleteDatabase(eName); context.deleteDatabase(sName); context.deleteDatabase(wName)
        val eDb = context.openOrCreateDatabase(eName, Context.MODE_PRIVATE, null)
        val sDb = context.openOrCreateDatabase(sName, Context.MODE_PRIVATE, null)
        val wDb = context.openOrCreateDatabase(wName, Context.MODE_PRIVATE, null)
        try {
            EquipmentDbHelper(context).onCreate(eDb)
            sDb.execSQL("CREATE TABLE SportTypeEquipmentLink (sport_type_id INTEGER, equipment_id INTEGER, PRIMARY KEY (sport_type_id, equipment_id))")
            WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper(context).onCreate(wDb)

            // Seed canonical #13 + duplicate #20
            eDb.execSQL("INSERT INTO Equipment (_id, Name, SportType, FrameType, StravaId, Retired) VALUES (13, 'Gravel', 'BIKE', 3, NULL, 0)")
            eDb.execSQL("INSERT INTO Equipment (_id, Name, SportType, FrameType, StravaName, StravaId, Retired) VALUES (20, 'gravel', 'BIKE', 3, 'Gravel', 'b999', 0)")
            eDb.execSQL("INSERT INTO Links (EquipmentId, ANTDeviceId, wheel_position) VALUES (13, 100, 'UNSPECIFIED')")
            eDb.execSQL("INSERT INTO Links (EquipmentId, ANTDeviceId, wheel_position) VALUES (20, 100, 'FRONT')")
            eDb.execSQL("INSERT INTO Links (EquipmentId, ANTDeviceId, wheel_position) VALUES (20, 200, 'REAR')")
            eDb.execSQL("INSERT INTO WheelCircumferenceHistory (equipment_id, timestamp, wheel_position, circumference_mm, source) VALUES (13, 1000, 'FRONT', 2135, 'GNSS_AUTO')")
            eDb.execSQL("INSERT INTO WheelCircumferenceHistory (equipment_id, timestamp, wheel_position, circumference_mm, source) VALUES (20, 2000, 'REAR', 2140, 'GNSS_AUTO')")
            sDb.execSQL("INSERT INTO SportTypeEquipmentLink (sport_type_id, equipment_id) VALUES (1, 13)")
            sDb.execSQL("INSERT INTO SportTypeEquipmentLink (sport_type_id, equipment_id) VALUES (2, 20)")
            wDb.execSQL("INSERT INTO WorkoutSummaries (_id, EquipmentId, fileBaseName) VALUES (101, 13, 'w101')")
            wDb.execSQL("INSERT INTO WorkoutSummaries (_id, EquipmentId, fileBaseName) VALUES (102, 20, 'w102')")

            // 1. Pre-flight secondary DB open failure aborts cleanly without mutating Equipment.db
            val failingSportMgr = mockk<SportTypeEquipmentLinkManager>()
            every { failingSportMgr.getDatabase() } throws SQLiteException("sport_db_unavailable")
            setSportTypeLinkManagerForTesting(failingSportMgr)
            DatabaseBackfillManager.markEquipmentReconciliationRequired(context)
            val abortedPruned = DatabaseBackfillManager.reconcileEquipmentDuplicatesIfPending(
                context, equipmentDb = eDb, summariesDb = wDb, sportTypeDb = null
            )
            assertEquals(0, abortedPruned)
            assertTrue("Marker must be retained when secondary DB open fails", DatabaseBackfillManager.hasPendingEquipmentReconciliation(context))

            // 1b. Phase 1b (WorkoutSummaries.db) failure compensates SportTypeLinks.db while Equipment.db stays untouched
            wDb.execSQL(
                "CREATE TRIGGER fail_ws_update BEFORE UPDATE ON WorkoutSummaries " +
                    "BEGIN SELECT RAISE(ABORT, 'simulated_phase1b_failure'); END;"
            )
            val phase1bFailed = DatabaseBackfillManager.reconcileEquipmentDuplicatesIfPending(
                context, equipmentDb = eDb, summariesDb = wDb, sportTypeDb = sDb
            )
            wDb.execSQL("DROP TRIGGER fail_ws_update")
            assertEquals(0, phase1bFailed)
            assertTrue("Marker must be retained after Phase 1b failure", DatabaseBackfillManager.hasPendingEquipmentReconciliation(context))
            sDb.rawQuery("SELECT equipment_id FROM SportTypeEquipmentLink WHERE sport_type_id = 2", null).use { c ->
                c.moveToFirst(); assertEquals("Phase 1b failure must compensate SportTypeLinks.db", 20L, c.getLong(0))
            }
            eDb.rawQuery("SELECT COUNT(*) FROM Equipment", null).use { c -> c.moveToFirst(); assertEquals(2, c.getInt(0)) }

            // 2. Phase 2 (Equipment.db) failure triggers exact compensation of wDb & sDb while eDb rolls back natively!
            eDb.execSQL(
                "CREATE TRIGGER fail_eq_delete BEFORE DELETE ON Equipment " +
                    "BEGIN SELECT RAISE(ABORT, 'simulated_phase2_failure'); END;"
            )
            val failedPruned = DatabaseBackfillManager.reconcileEquipmentDuplicatesIfPending(
                context, equipmentDb = eDb, summariesDb = wDb, sportTypeDb = sDb
            )
            assertEquals(0, failedPruned)
            assertTrue("Marker must be retained after Phase 2 failure", DatabaseBackfillManager.hasPendingEquipmentReconciliation(context))
            // Verify Equipment.db rolled back (dup #20 still exists)
            eDb.rawQuery("SELECT COUNT(*) FROM Equipment", null).use { c -> c.moveToFirst(); assertEquals(2, c.getInt(0)) }
            // Verify WorkoutSummaries.db compensated (workout 102 back to 20, workout 101 stays 13)
            wDb.rawQuery("SELECT EquipmentId FROM WorkoutSummaries WHERE _id = 102", null).use { c -> c.moveToFirst(); assertEquals(20L, c.getLong(0)) }
            wDb.rawQuery("SELECT EquipmentId FROM WorkoutSummaries WHERE _id = 101", null).use { c -> c.moveToFirst(); assertEquals(13L, c.getLong(0)) }
            // Verify SportTypeLinks.db compensated ((2, 20) restored, (2, 13) removed)
            sDb.rawQuery("SELECT equipment_id FROM SportTypeEquipmentLink WHERE sport_type_id = 2", null).use { c -> c.moveToFirst(); assertEquals(20L, c.getLong(0)) }

            // 3. Drop trigger -> retry succeeds idempotently, preserves WHEEL_POSITION, migrates WheelCircumferenceHistory, emits event, clears marker!
            eDb.execSQL("DROP TRIGGER fail_eq_delete")
            val emittedHistoryChange = runBlocking {
                val deferred = async(start = CoroutineStart.UNDISPATCHED) {
                    withTimeout(2_000L) { EquipmentRepository.circumferenceHistoryChanged.first() }
                }
                val pruned = DatabaseBackfillManager.reconcileEquipmentDuplicatesIfPending(
                    context, equipmentDb = eDb, summariesDb = wDb, sportTypeDb = sDb
                )
                assertEquals(1, pruned)
                deferred.await()
            }
            assertEquals(null, emittedHistoryChange)
            assertFalse("Marker must be cleared after clean reconciliation", DatabaseBackfillManager.hasPendingEquipmentReconciliation(context))

            // Verify WHEEL_POSITION preserved & UNSPECIFIED upgraded to FRONT
            eDb.rawQuery("SELECT wheel_position FROM Links WHERE EquipmentId = 13 AND ANTDeviceId = 100", null).use { c ->
                assertTrue(c.moveToFirst()); assertEquals("FRONT", c.getString(0))
            }
            eDb.rawQuery("SELECT wheel_position FROM Links WHERE EquipmentId = 13 AND ANTDeviceId = 200", null).use { c ->
                assertTrue(c.moveToFirst()); assertEquals("REAR", c.getString(0))
            }
            // Verify WheelCircumferenceHistory migrated (0 rows for 20, 2 rows for 13)
            eDb.rawQuery("SELECT COUNT(*) FROM WheelCircumferenceHistory WHERE equipment_id = 13", null).use { c ->
                assertTrue(c.moveToFirst()); assertEquals(2, c.getInt(0))
            }
            eDb.rawQuery("SELECT COUNT(*) FROM WheelCircumferenceHistory WHERE equipment_id = 20", null).use { c ->
                assertTrue(c.moveToFirst()); assertEquals(0, c.getInt(0))
            }
            // Verify secondary DBs remapped to 13
            wDb.rawQuery("SELECT EquipmentId FROM WorkoutSummaries WHERE _id = 102", null).use { c -> c.moveToFirst(); assertEquals(13L, c.getLong(0)) }
            sDb.rawQuery("SELECT equipment_id FROM SportTypeEquipmentLink WHERE sport_type_id = 2", null).use { c -> c.moveToFirst(); assertEquals(13L, c.getLong(0)) }
        } finally {
            RealSqliteTestHelper.cleanupDatabase(eDb, eName)
            RealSqliteTestHelper.cleanupDatabase(sDb, sName)
            RealSqliteTestHelper.cleanupDatabase(wDb, wName)
        }
    }

    @Test
    @Tst("TST-STB-048.3")
    fun databaseBackfillManager_midRunReMarkLoopsWithoutDeletingNewerMarker() {
        val runs = AtomicInteger(0)
        mockkObject(EquipmentReconciliationHelper)
        every { EquipmentReconciliationHelper.reconcileDuplicatesDetailed(any(), any(), any(), any()) } answers {
            val n = runs.incrementAndGet()
            if (n == 1) {
                // Simulate a concurrent upgrade/restore re-marking while run #1 is executing
                DatabaseBackfillManager.markEquipmentReconciliationRequired(context)
            }
            EquipmentReconciliationHelper.ReconciliationResult(prunedCount = 1, hadFailures = false)
        }

        DatabaseBackfillManager.markEquipmentReconciliationRequired(context)
        val pruned = DatabaseBackfillManager.reconcileEquipmentDuplicatesIfPending(context)
        assertEquals("Generation fence must re-run when re-marked mid-run", 2, runs.get())
        assertEquals(2, pruned)
        assertFalse(DatabaseBackfillManager.hasPendingEquipmentReconciliation(context))
    }

    @Test
    @Tst("TST-STB-048.3")
    fun equipmentHelper_getWritableDatabaseV2ToV6_dispatchesFirstSessionReconciliationOnOpen() {
        val summariesDbName = WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper.DB_NAME
        resetAllSingletons()
        context.deleteDatabase(EquipmentDbHelper.DB_NAME)
        context.deleteDatabase(SportTypeEquipmentLinkManager.DB_NAME)
        context.deleteDatabase(summariesDbName)
        DatabaseBackfillManager.getEquipmentReconciliationMarkerFile(context)?.delete()
        try {
            // Seed a real v2 Equipment.db with duplicate rows on disk before opening via EquipmentDbHelper
            val rawV2 = context.openOrCreateDatabase(EquipmentDbHelper.DB_NAME, Context.MODE_PRIVATE, null)
            try {
                rawV2.execSQL(
                    "CREATE TABLE ${EquipmentDbHelper.EQUIPMENT} (" +
                        "_id INTEGER PRIMARY KEY AUTOINCREMENT, Name text, SportType text, " +
                        "FrameType int, StravaName text, StravaId text, Retired int default 0)"
                )
                rawV2.execSQL("CREATE TABLE ${EquipmentDbHelper.LINKS} (EquipmentId int, ANTDeviceId int)")
                rawV2.execSQL("INSERT INTO ${EquipmentDbHelper.EQUIPMENT} (_id, Name, SportType, FrameType) VALUES (1, 'Road', 'BIKE', 3)")
                rawV2.execSQL("INSERT INTO ${EquipmentDbHelper.EQUIPMENT} (_id, Name, SportType, FrameType) VALUES (2, 'road', 'BIKE', 3)")
                rawV2.version = 2
            } finally {
                rawV2.close()
            }

            // Seed referencing rows in SportTypeLinks.db and WorkoutSummaries.db pointing to duplicate #2
            val sportDb = SportTypeEquipmentLinkManager.getInstance(context).getDatabase()
            sportDb.execSQL("INSERT INTO SportTypeEquipmentLink (sport_type_id, equipment_id) VALUES (5, 2)")
            val summariesDb = WorkoutSummariesDatabaseManager.getInstance(context).database
            summariesDb.execSQL(
                "INSERT INTO ${WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE} " +
                    "(_id, ${WorkoutSummariesDatabaseManager.WorkoutSummaries.EQUIPMENT_ID}, " +
                    "${WorkoutSummariesDatabaseManager.WorkoutSummaries.FILE_BASE_NAME}) VALUES (77, 2, 'v2_upgrade_w77')"
            )

            // Act: open via real SQLiteOpenHelper.getWritableDatabase() (triggers onUpgrade(2->6) -> commit -> onOpen async dispatch)
            val upgradedDb = EquipmentDbHelper.getInstance(context).writableDatabase
            assertEquals(EquipmentDbHelper.DB_VERSION, upgradedDb.version)

            // Wait for off-thread first-session reconciliation dispatched from onOpen()
            val deadline = System.currentTimeMillis() + 5_000L
            while (System.currentTimeMillis() < deadline) {
                val count = upgradedDb.rawQuery("SELECT COUNT(*) FROM ${EquipmentDbHelper.EQUIPMENT}", null)
                    .use { c -> if (c.moveToFirst()) c.getInt(0) else -1 }
                if (!DatabaseBackfillManager.hasPendingEquipmentReconciliation(context) && count == 1) {
                    break
                }
                Thread.yield()
            }

            assertFalse("First-session onOpen reconciliation must clear pending marker", DatabaseBackfillManager.hasPendingEquipmentReconciliation(context))
            upgradedDb.rawQuery("SELECT COUNT(*) FROM ${EquipmentDbHelper.EQUIPMENT}", null).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("Duplicate equipment must be pruned during first upgrade session", 1, c.getInt(0))
            }
            sportDb.rawQuery("SELECT equipment_id FROM SportTypeEquipmentLink WHERE sport_type_id = 5", null).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(1L, c.getLong(0))
            }
            summariesDb.rawQuery(
                "SELECT ${WorkoutSummariesDatabaseManager.WorkoutSummaries.EQUIPMENT_ID} " +
                    "FROM ${WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE} WHERE _id = 77",
                null
            ).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(1L, c.getLong(0))
            }
        } finally {
            resetAllSingletons()
            context.deleteDatabase(EquipmentDbHelper.DB_NAME)
            context.deleteDatabase(SportTypeEquipmentLinkManager.DB_NAME)
            context.deleteDatabase(summariesDbName)
            DatabaseBackfillManager.getEquipmentReconciliationMarkerFile(context)?.delete()
        }
    }

    // =========================================================================
    // TST-STB-048.4 (G-10): Cluster transactions, insertCluster > 0, ERTS tx
    // =========================================================================

    @Test
    @Tst("TST-STB-048.4")
    fun clusterEngine_recalculateMergeSplitRollBackAtomicallyAndGuardInsertFailure() {
        val sName = "cluster_atom_s.db"
        val rName = "cluster_atom_r.db"
        val cName = "cluster_atom_c.db"
        context.deleteDatabase(sName); context.deleteDatabase(rName); context.deleteDatabase(cName)
        val sDb = context.openOrCreateDatabase(sName, Context.MODE_PRIVATE, null)
        val rDb = context.openOrCreateDatabase(rName, Context.MODE_PRIVATE, null)
        val cDb = context.openOrCreateDatabase(cName, Context.MODE_PRIVATE, null)
        try {
            WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper(context).onCreate(sDb)
            RoutesDatabaseManager.RoutesDbHelper(context).onCreate(rDb)
            WorkoutClusterDatabaseManager.WorkoutClusterDbHelper(context).onCreate(cDb)

            WorkoutSummariesDatabaseManager.getInstance(context).setDatabaseForTesting(sDb)
            RoutesDatabaseManager.getInstance(context).also { injectDatabaseField(it, rDb) }
            val clusterMgr = WorkoutClusterDatabaseManager.getInstance(context).also { injectDatabaseField(it, cDb) }

            val mockSportDb = mockk<SportTypeDatabaseManager>(relaxed = true)
            every { mockSportDb.getBSportType(any()) } returns BSportType.BIKE
            SportTypeDatabaseManager.resetForTesting(mockSportDb)

            val c1 = clusterMgr.insertCluster(
                WorkoutCluster(name = "Alpha", probableSportId = 1L, startLat = 48.0, startLng = 11.0, endLat = 48.1, endLng = 11.1, maxDispLat = 48.05, maxDispLng = 11.05, refDistance = 5_000.0, hitCount = 1, bSportType = BSportType.BIKE)
            )
            val c2 = clusterMgr.insertCluster(
                WorkoutCluster(name = "Beta", probableSportId = 1L, startLat = 48.2, startLng = 11.2, endLat = 48.3, endLng = 11.3, maxDispLat = 48.25, maxDispLng = 11.25, refDistance = 6_000.0, hitCount = 2, bSportType = BSportType.BIKE)
            )
            sDb.execSQL("INSERT INTO WorkoutSummaries (_id, fileBaseName, clusterId, sportId) VALUES (1, 'w1', $c1, 1)")
            val engine = WorkoutClusterEngine.getInstance(context)

            // 1. mergeClusters rejects sourceId == targetId
            assertFalse(engine.mergeClusters(context, c1, c1))

            // 2. mergeClusters rolls back ALL 3 DBs when RouteClusters delete fails mid-merge
            cDb.execSQL("CREATE TRIGGER fail_cluster_delete BEFORE DELETE ON RouteClusters BEGIN SELECT RAISE(ABORT, 'merge_fail'); END;")
            val mergeResult = runCatching { engine.mergeClusters(context, c1, c2) }
            assertTrue(mergeResult.isFailure)
            cDb.execSQL("DROP TRIGGER fail_cluster_delete")
            assertEquals("Existing clusters must survive rolled-back merge", 2, clusterMgr.getAllClusters().size)
            sDb.rawQuery("SELECT clusterId FROM WorkoutSummaries WHERE _id = 1", null).use { c ->
                c.moveToFirst(); assertEquals("Workout reassignment must roll back on merge error", c1, c.getLong(0))
            }

            // 3. recalculateHistory rolls back deleteAllClusters() on mid-rebuild failure
            val failingListener = object : ClusterMigrationListener {
                override fun onPhase1Progress(current: Int, total: Int) = throw IllegalStateException("rebuild_crash")
                override fun onPhase2Progress(current: Int, total: Int) = Unit
            }
            val recalcResult = runCatching { engine.recalculateHistory(context, failingListener) }
            assertTrue(recalcResult.isFailure)
            assertEquals("recalculateHistory crash must NOT wipe existing clusters", 2, clusterMgr.getAllClusters().size)

            // 4. splitCluster rolls back BOTH DBs when insertCluster fails (returns -1L via trigger)
            cDb.execSQL("CREATE TRIGGER fail_cluster_insert BEFORE INSERT ON RouteClusters BEGIN SELECT RAISE(ABORT, 'insert_fail'); END;")
            val splitSnap = ClusterWorkoutSnapshot(
                id = 1L, workoutName = "w1", sportId = 1L,
                totalDistance = 5_000.0, startTimeS = 1_000L, clusterId = c1,
                startLatLng = LatLng(48.0, 11.0), endLatLng = LatLng(48.1, 11.1),
                maxDisplacementLatLng = LatLng(48.05, 11.05), mapPolyline = ""
            )
            val splitResult = runCatching { engine.splitCluster(context, c1, listOf("SplitVariant" to listOf(splitSnap))) }
            assertTrue(splitResult.isFailure)
            cDb.execSQL("DROP TRIGGER fail_cluster_insert")
            assertEquals(2, clusterMgr.getAllClusters().size)
            sDb.rawQuery("SELECT clusterId FROM WorkoutSummaries WHERE _id = 1", null).use { c ->
                c.moveToFirst(); assertEquals(c1, c.getLong(0))
            }

            // 5. insertCluster == -1L guards in learnFromWorkout, createNewClusterFromWorkout & createAutoClusterFromImport
            val mockClusterDb = mockk<WorkoutClusterDatabaseManager>(relaxed = true)
            every { mockClusterDb.insertCluster(any()) } returns -1L
            every { mockClusterDb.getAllClusters() } returns emptyList()
            every { mockClusterDb.getClusterByName(any()) } returns null
            WorkoutClusterDatabaseManager.resetForTesting(mockClusterDb)
            WorkoutClusterEngine.resetForTesting(null)
            val guardedEngine = WorkoutClusterEngine.getInstance(context)
            val cached = mutableListOf<WorkoutCluster>()
            assertEquals(
                -1L,
                guardedEngine.learnFromWorkout(
                    LatLng(48.0, 11.0), LatLng(48.1, 11.1), LatLng(48.05, 11.05), 5_000.0, "Fail", 1L, cachedClusters = cached
                )
            )
            assertTrue("cachedClusters must NOT receive -1L sentinel", cached.isEmpty())
            assertEquals(-1L, guardedEngine.createNewClusterFromWorkout(context, splitSnap, customName = "Fail"))
            assertEquals(
                -1L,
                guardedEngine.createAutoClusterFromImport(
                    context, 1L, LatLng(48.0, 11.0), LatLng(48.1, 11.1), LatLng(48.05, 11.05), 5_000.0, 1L, "Fail", "w1"
                )
            )
            // Workout #1 clusterId must remain c1 (NEVER unassigned to -1L!)
            sDb.rawQuery("SELECT clusterId FROM WorkoutSummaries WHERE _id = 1", null).use { c ->
                c.moveToFirst(); assertEquals("insertCluster == -1L must NOT unassign workout", c1, c.getLong(0))
            }
        } finally {
            RealSqliteTestHelper.cleanupDatabase(sDb, sName)
            RealSqliteTestHelper.cleanupDatabase(rDb, rName)
            RealSqliteTestHelper.cleanupDatabase(cDb, cName)
        }
    }

    @Test
    @Tst("TST-STB-048.4")
    fun ertsUpdateWorkoutSummary_rollsBackAtomicallyWithoutMutatingLapsDbOnFailure() {
        val sName = "erts_atom_summaries.db"
        val lName = "erts_atom_laps.db"
        context.deleteDatabase(sName); context.deleteDatabase(lName)
        val sDb = context.openOrCreateDatabase(sName, Context.MODE_PRIVATE, null)
        val lDb = context.openOrCreateDatabase(lName, Context.MODE_PRIVATE, null)
        try {
            WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper(context).onCreate(sDb)
            LapsDatabaseManager.LapsDbHelper(context).onCreate(lDb)
            val summariesMgr = WorkoutSummariesDatabaseManager.getInstance(context).also { it.setDatabaseForTesting(sDb) }
            LapsDatabaseManager.getInstance(context).setDatabaseForTesting(lDb)

            val ws = WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE
            val distCol = WorkoutSummariesDatabaseManager.WorkoutSummaries.DISTANCE_TOTAL_m
            val ascCol = WorkoutSummariesDatabaseManager.WorkoutSummaries.ASCENDING
            val polyCol = WorkoutSummariesDatabaseManager.WorkoutSummaries.MAP_POLYLINE
            val timeCol = WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_ACTIVE_s
            val fileCol = WorkoutSummariesDatabaseManager.WorkoutSummaries.FILE_BASE_NAME
            val lapsTable = LapsDatabaseManager.Laps.TABLE
            val lapWCol = LapsDatabaseManager.Laps.WORKOUT_ID
            val lapNrCol = LapsDatabaseManager.Laps.LAP_NR
            val lapTimeCol = LapsDatabaseManager.Laps.TIME_TOTAL_s
            val lapDistCol = LapsDatabaseManager.Laps.DISTANCE_TOTAL_m
            val lapSpdCol = LapsDatabaseManager.Laps.SPEED_AVERAGE_mps

            sDb.execSQL(
                "INSERT INTO $ws (_id, $fileCol, $distCol, $ascCol, $polyCol, $timeCol) " +
                    "VALUES (55, 'erts_w55', 1000.0, 10.0, 'orig_poly', 100)"
            )
            lDb.execSQL(
                "INSERT INTO $lapsTable ($lapWCol, $lapNrCol, $lapTimeCol, $lapDistCol, $lapSpdCol) " +
                    "VALUES (55, 1, 100, 1000.0, 10.0)"
            )

            // Force updateExtrema to abort mid-summary
            sDb.execSQL("CREATE TRIGGER fail_extrema_write BEFORE INSERT ON ExtremumValues BEGIN SELECT RAISE(ABORT, 'extrema_fail'); END;")

            val rawRows = listOf(
                ErtsPostWorkoutRecomputer.RawSampleRow(
                    rowId = 1L, timestampMs = 1_000L, latitude = 48.0, longitude = 11.0,
                    speedMps = 5.0, bearingDeg = 0.0, accuracyM = 3.0, yawRateRadPerSec = 0.0,
                    rawAltitude = 500.0, referenceAltitude = 500.0, wheelSpeedMps = null, lapNr = 1L
                ),
                ErtsPostWorkoutRecomputer.RawSampleRow(
                    rowId = 2L, timestampMs = 2_000L, latitude = 48.001, longitude = 11.001,
                    speedMps = 5.0, bearingDeg = 0.0, accuracyM = 3.0, yawRateRadPerSec = 0.0,
                    rawAltitude = 510.0, referenceAltitude = 510.0, wheelSpeedMps = null, lapNr = 1L
                )
            )
            val odom = listOf(
                SmoothedOdometryPoint(1_000L, 0.0, 0.0, 5.0, 0.0, 0.0, 48.0, 11.0, 0.0, 0.0),
                SmoothedOdometryPoint(2_000L, 100.0, 100.0, 5.0, 0.0, 0.0, 48.001, 11.001, 0.0, 250.0)
            )
            val alt = listOf(
                SmoothedAltitudeSlopePoint(1_000L, 500.0, 0.0, 0.0, 0.0, 0.0),
                SmoothedAltitudeSlopePoint(2_000L, 510.0, 4.0, 0.0, 10.0, 0.0)
            )

            val method = ErtsPostWorkoutRecomputer::class.java.getDeclaredMethod(
                "updateWorkoutSummaries",
                Context::class.java, Long::class.javaPrimitiveType, List::class.java, List::class.java, List::class.java,
                ErtsRunningDynamicsRecomputer.ErtsRunningDynamicsPlan::class.java
            ).apply { isAccessible = true }

            val result = runCatching {
                method.invoke(ErtsPostWorkoutRecomputer, context, 55L, rawRows, odom, alt, null)
            }
            assertTrue("Expected transaction failure from ExtremumValues trigger", result.isFailure)

            // Verify mapPolyline AND distanceTotal rolled back completely!
            sDb.rawQuery("SELECT $distCol, $polyCol FROM $ws WHERE _id = 55", null).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("distanceTotal must roll back atomically", 1000.0, c.getDouble(0), 1e-6)
                assertEquals("mapPolyline must roll back atomically", "orig_poly", c.getString(1))
            }
            // Verify Laps.db was NEVER mutated
            lDb.rawQuery("SELECT $lapDistCol FROM $lapsTable WHERE $lapWCol = 55 AND $lapNrCol = 1", null).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("Laps.db must remain untouched on WorkoutSummaries rollback", 1000.0, c.getDouble(0), 1e-6)
            }
        } finally {
            RealSqliteTestHelper.cleanupDatabase(sDb, sName)
            RealSqliteTestHelper.cleanupDatabase(lDb, lName)
        }
    }
}
