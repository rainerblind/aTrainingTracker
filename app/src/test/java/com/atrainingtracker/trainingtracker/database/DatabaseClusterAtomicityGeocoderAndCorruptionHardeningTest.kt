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

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.location.Geocoder
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.testutil.RealSqliteTestHelper
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.elevation.ElevationResult
import com.atrainingtracker.trainingtracker.elevation.ElevationService
import com.atrainingtracker.trainingtracker.elevation.ElevationSource
import com.atrainingtracker.trainingtracker.location.LocationNameResolver
import com.atrainingtracker.trainingtracker.repositories.KnownLocationsRepository
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.repositories.WorkoutClusterRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.google.android.gms.maps.model.LatLng
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.spyk
import io.mockk.unmockkAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * Behavioral regression verification suite for `ATT-10975` (`REQ-STB-066`, `TST-STB-066.1`–`.4`):
 * - `TST-STB-066.1`: Synchronized cluster repository mutations, bulk/single sync unlink parity,
 *   Referencing-First merge/split compensation, and `refreshClusters`/`healUntrimmedClusterNames` safety.
 * - `TST-STB-066.2`: Non-blocking placeholder-first `recordWorkoutStart`/`learnLocation` off
 *   `TrackerService.mDbExecutor`, TOCTOU/closed-instance async upgrade guard, and non-wedging
 *   API 33+ / API < 33 bounded geocoder timeout.
 * - `TST-STB-066.3`: `EquipmentDbHelper` wheel-position rollback on `LINKS` read error and
 *   `KnownLocationsDatabaseManager.upsertLocationByGeofence` placeholder overwrite protection.
 * - `TST-STB-066.4`: Managed daemon executors and retryable `LEGACY_RAW`/`AUTO_LEARNED` healing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DatabaseClusterAtomicityGeocoderAndCorruptionHardeningTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        resetAllSingletons()
        PreferenceManager.getDefaultSharedPreferences(context).edit()
            .putInt("last_cluster_bounds_repair_v5", 5)
            .putInt(WorkoutClusterRepository.SP_KEY_LAST_APEX_REPAIR, 2)
            .putInt(WorkoutClusterRepository.SP_KEY_LAST_CENTROID_PREVIEW_REPAIR, 1)
            .commit()
    }

    @After
    fun tearDown() {
        LocationNameResolver.resetForTesting()
        DatabaseBackfillManager.setEquipmentReconcileExecutorForTesting(null)
        DatabaseBackfillManager.getEquipmentReconciliationMarkerFile(context)?.delete()
        unmockkAll()
        resetAllSingletons()
    }

    private fun resetAllSingletons() {
        KnownLocationsDatabaseManager.resetForTesting(null)
        KnownLocationsRepository.resetForTesting(null)
        WorkoutClusterRepository.resetForTesting(null)
        WorkoutClusterDatabaseManager.resetForTesting(null)
        WorkoutClusterEngine.resetForTesting(null)
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        RoutesDatabaseManager.resetForTesting(null)
        RoutesRepository.resetForTesting(null)
        EquipmentDbHelper.resetForTesting(null)
        SportTypeDatabaseManager.resetForTesting(null)
        SportTypesRepository.resetForTesting(null)
        ClusterWorkoutDataPortRegistry.resetForTesting()
        ClusterPersistencePorts.registerStoragePortProvider(null)
        ClusterPersistencePorts.registerRoutesPortProvider(null)
        ClusterPersistencePorts.registerKnownLocationsPortProvider(null)
        ClusterPersistencePorts.registerSportTypePortProvider(null)
    }

    private fun sampleCluster(name: String, hitCount: Int = 1): WorkoutCluster = WorkoutCluster(
        name = name,
        probableSportId = 1L,
        startLat = 48.1,
        startLng = 11.5,
        endLat = 48.2,
        endLng = 11.6,
        maxDispLat = 48.15,
        maxDispLng = 11.55,
        refDistance = 10_000.0,
        hitCount = hitCount,
        bSportType = BSportType.BIKE
    )

    private fun insertRouteRow(rDb: SQLiteDatabase, id: Long, name: String, clusterId: Long) {
        val rc = RoutesDatabaseManager.RouteContract
        rDb.execSQL(
            "INSERT INTO ${rc.TABLE_ROUTES} " +
                "(${rc.COLUMN_ID}, ${rc.COLUMN_NAME}, ${rc.COLUMN_SOURCE}, " +
                "${rc.COLUMN_DISTANCE}, ${rc.COLUMN_CLUSTER_ID}) " +
                "VALUES ($id, '$name', 'GPX_IMPORT', 5000.0, $clusterId)"
        )
    }

    private fun queryWorkoutClusterId(sDb: SQLiteDatabase, workoutId: Long): Long =
        sDb.rawQuery(
            "SELECT ${WorkoutSummariesDatabaseManager.WorkoutSummaries.CLUSTER_ID} " +
                "FROM ${WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE} WHERE _id = $workoutId",
            null
        ).use { c -> if (c.moveToFirst()) c.getLong(0) else Long.MIN_VALUE }

    private fun queryRouteClusterId(rDb: SQLiteDatabase, routeId: Long): Long {
        val rc = RoutesDatabaseManager.RouteContract
        return rDb.rawQuery(
            "SELECT ${rc.COLUMN_CLUSTER_ID} FROM ${rc.TABLE_ROUTES} " +
                "WHERE ${rc.COLUMN_ID} = $routeId",
            null
        ).use { c -> if (c.moveToFirst()) c.getLong(0) else Long.MIN_VALUE }
    }

    private fun setupThreeClusterDatabases(): Triple<SQLiteDatabase, SQLiteDatabase, SQLiteDatabase> {
        context.deleteDatabase(WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper.DB_NAME)
        context.deleteDatabase(RoutesDatabaseManager.RoutesDbHelper.DB_NAME)
        context.deleteDatabase("RouteClusters.db")
        val sDb = WorkoutSummariesDatabaseManager.getInstance(context).database
        val rDb = RoutesDatabaseManager.getInstance(context).getDatabase()
        val cDb = WorkoutClusterDatabaseManager.getInstance(context).getDatabase()
        val mockSportDb = mockk<SportTypeDatabaseManager>(relaxed = true)
        every { mockSportDb.getBSportType(any()) } returns BSportType.BIKE
        SportTypeDatabaseManager.resetForTesting(mockSportDb)
        return Triple(sDb, rDb, cDb)
    }

    private fun cleanupThreeClusterDatabases() {
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        RoutesDatabaseManager.resetForTesting(null)
        WorkoutClusterDatabaseManager.resetForTesting(null)
        context.deleteDatabase(WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper.DB_NAME)
        context.deleteDatabase(RoutesDatabaseManager.RoutesDbHelper.DB_NAME)
        context.deleteDatabase("RouteClusters.db")
    }

    // =========================================================================
    // TST-STB-066.1: Synchronized cluster mutations & Referencing-First compensation
    // =========================================================================

    @Test
    @Tst("TST-STB-066.1")
    fun testDeleteClusterAndSyncUnlinkAtomicity_clearsAndCompensatesOnFailure() {
        val (sDb, rDb, cDb) = setupThreeClusterDatabases()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val clusterMgr = WorkoutClusterDatabaseManager.getInstance(context)
            val c1 = clusterMgr.insertCluster(sampleCluster("Alpha", 2))
            val c2 = clusterMgr.insertCluster(sampleCluster("Beta", 1))
            sDb.execSQL("INSERT INTO WorkoutSummaries (_id, fileBaseName, clusterId, sportId) VALUES (1, 'w1', $c1, 1)")
            sDb.execSQL("INSERT INTO WorkoutSummaries (_id, fileBaseName, clusterId, sportId) VALUES (2, 'w2', $c2, 1)")
            insertRouteRow(rDb, 10L, "R1", c1)
            insertRouteRow(rDb, 20L, "R2", c2)

            val repo = WorkoutClusterRepository(context, scope, Dispatchers.Unconfined)

            // 1. Trigger failure in RouteClusters.db during deleteClusterSync must compensate BOTH referencing DBs
            cDb.execSQL("CREATE TRIGGER fail_del_c1 BEFORE DELETE ON RouteClusters BEGIN SELECT RAISE(ABORT, 'c_del_fail'); END;")
            val delFail = runCatching { repo.deleteClusterSync(c1) }
            assertTrue("deleteClusterSync must propagate RouteClusters failure", delFail.isFailure)
            cDb.execSQL("DROP TRIGGER fail_del_c1")
            assertEquals("Workout w1 must be compensated back to c1", c1, queryWorkoutClusterId(sDb, 1L))
            assertEquals("Route R1 must be compensated back to c1", c1, queryRouteClusterId(rDb, 10L))
            assertNotNull("Cluster c1 must survive failed delete", clusterMgr.getClusterById(c1))

            // 2. Clean deleteClusterSync unlinks BOTH WorkoutSummaries & Routes and deletes c1
            repo.deleteClusterSync(c1)
            assertNull("Cluster c1 must be deleted", clusterMgr.getClusterById(c1))
            assertEquals("Workout w1 must be unlinked to -1L", -1L, queryWorkoutClusterId(sDb, 1L))
            assertEquals("Route R1 must be unlinked to -1L", -1L, queryRouteClusterId(rDb, 10L))
            assertEquals("Unrelated workout w2 must remain linked to c2", c2, queryWorkoutClusterId(sDb, 2L))
            assertEquals("Unrelated route R2 must remain linked to c2", c2, queryRouteClusterId(rDb, 20L))

            // 3. deleteAllClustersSync failure compensates exact per-row cluster links (c2 preserved, w1 stays -1L)
            cDb.execSQL("CREATE TRIGGER fail_del_all BEFORE DELETE ON RouteClusters BEGIN SELECT RAISE(ABORT, 'c_del_all'); END;")
            val delAllFail = runCatching { repo.deleteAllClustersSync() }
            assertTrue("deleteAllClustersSync must propagate failure", delAllFail.isFailure)
            cDb.execSQL("DROP TRIGGER fail_del_all")
            assertEquals("Workout w2 must be compensated back to c2", c2, queryWorkoutClusterId(sDb, 2L))
            assertEquals("Route R2 must be compensated back to c2", c2, queryRouteClusterId(rDb, 20L))
            assertEquals("Unlinked w1 must remain -1L", -1L, queryWorkoutClusterId(sDb, 1L))

            // 4. DirectSqliteClusterStoragePort.deleteAllClustersSync unlinks BOTH DBs and deletes all clusters
            val directPort = DirectSqliteClusterStoragePort(context)
            directPort.deleteAllClustersSync()
            assertTrue("All clusters must be deleted", clusterMgr.getAllClusters().isEmpty())
            assertEquals("Workout w2 must be unlinked to -1L", -1L, queryWorkoutClusterId(sDb, 2L))
            assertEquals("Route R2 must be unlinked to -1L", -1L, queryRouteClusterId(rDb, 20L))
        } finally {
            scope.cancel()
            cleanupThreeClusterDatabases()
        }
    }

    @Test
    @Tst("TST-STB-066.1")
    fun testMergeClustersReferencingFirstCompensation_nonNestedAndPreservesTargetMembers() {
        val (sDb, rDb, cDb) = setupThreeClusterDatabases()
        try {
            val clusterMgr = WorkoutClusterDatabaseManager.getInstance(context)
            val cSrc = clusterMgr.insertCluster(sampleCluster("Source", 1))
            val cTgt = clusterMgr.insertCluster(sampleCluster("Target", 2))
            sDb.execSQL("INSERT INTO WorkoutSummaries (_id, fileBaseName, clusterId, sportId) VALUES (1, 'w_src', $cSrc, 1)")
            sDb.execSQL("INSERT INTO WorkoutSummaries (_id, fileBaseName, clusterId, sportId) VALUES (2, 'w_tgt', $cTgt, 1)")
            insertRouteRow(rDb, 11L, "RouteSrc", cSrc)
            insertRouteRow(rDb, 22L, "RouteTgt", cTgt)

            // Observe non-nesting: when RouteClusters runs its tx, neither WorkoutSummaries nor Routes may be inTransaction
            val nestedOuterTxDetected = AtomicBoolean(false)
            val basePort = DirectSqliteClusterStoragePort(context)
            ClusterPersistencePorts.registerStoragePortProvider {
                object : ClusterStoragePort by basePort {
                    override fun <T> runInTransaction(block: () -> T): T {
                        if (sDb.inTransaction() || rDb.inTransaction()) {
                            nestedOuterTxDetected.set(true)
                        }
                        return basePort.runInTransaction(block)
                    }
                }
            }
            val engine = WorkoutClusterEngine.getInstance(context)

            // 1. Phase 3 (RouteClusters) failure compensates ONLY source rows without clobbering target's original rows
            cDb.execSQL("CREATE TRIGGER fail_merge_del BEFORE DELETE ON RouteClusters BEGIN SELECT RAISE(ABORT, 'merge_p3_fail'); END;")
            assertTrue(runCatching { engine.mergeClusters(context, cSrc, cTgt) }.isFailure)
            cDb.execSQL("DROP TRIGGER fail_merge_del")
            assertFalse("mergeClusters must execute non-nested single-DB transactions", nestedOuterTxDetected.get())
            assertEquals("Source workout must be restored to cSrc", cSrc, queryWorkoutClusterId(sDb, 1L))
            assertEquals("Target workout must remain on cTgt (not clobbered)", cTgt, queryWorkoutClusterId(sDb, 2L))
            assertEquals("Source route must be restored to cSrc", cSrc, queryRouteClusterId(rDb, 11L))
            assertEquals("Target route must remain on cTgt (not clobbered)", cTgt, queryRouteClusterId(rDb, 22L))
            assertEquals(2, clusterMgr.getAllClusters().size)

            // 2. Phase 2 (Routes) failure compensates Phase 1 (WorkoutSummaries) cleanly
            rDb.execSQL("CREATE TRIGGER fail_merge_route BEFORE UPDATE ON routes BEGIN SELECT RAISE(ABORT, 'merge_p2_fail'); END;")
            assertTrue(runCatching { engine.mergeClusters(context, cSrc, cTgt) }.isFailure)
            rDb.execSQL("DROP TRIGGER fail_merge_route")
            assertEquals("Source workout must be restored after Routes failure", cSrc, queryWorkoutClusterId(sDb, 1L))
            assertEquals("Target workout must stay on cTgt", cTgt, queryWorkoutClusterId(sDb, 2L))

            // 3. Clean merge succeeds and preserves non-nesting
            assertTrue(engine.mergeClusters(context, cSrc, cTgt))
            assertFalse(nestedOuterTxDetected.get())
            assertNull(clusterMgr.getClusterById(cSrc))
            assertEquals(cTgt, queryWorkoutClusterId(sDb, 1L))
            assertEquals(cTgt, queryWorkoutClusterId(sDb, 2L))
            assertEquals(cTgt, queryRouteClusterId(rDb, 11L))
            assertEquals(cTgt, queryRouteClusterId(rDb, 22L))
        } finally {
            cleanupThreeClusterDatabases()
        }
    }

    @Test
    @Tst("TST-STB-066.1")
    fun testSplitClusterCompensation_nonNestedAndRestoresSnapshotsOnPhase2AndPhase3Failure() {
        val (sDb, _, cDb) = setupThreeClusterDatabases()
        try {
            val clusterMgr = WorkoutClusterDatabaseManager.getInstance(context)
            val cPrimary = clusterMgr.insertCluster(sampleCluster("Primary", 2))
            sDb.execSQL(
                "INSERT INTO WorkoutSummaries (_id, fileBaseName, exportName, clusterId, sportId) " +
                    "VALUES (1, 'w1', 'Primary #1', $cPrimary, 1)"
            )
            sDb.execSQL(
                "INSERT INTO WorkoutSummaries (_id, fileBaseName, exportName, clusterId, sportId) " +
                    "VALUES (2, 'w2', 'Primary #2', $cPrimary, 1)"
            )
            val splitSnap = ClusterWorkoutSnapshot(
                id = 2L, workoutName = "Primary #2", sportId = 1L,
                totalDistance = 10_000.0, startTimeS = 2_000L, clusterId = cPrimary,
                startLatLng = LatLng(48.1, 11.5), endLatLng = LatLng(48.2, 11.6),
                maxDisplacementLatLng = LatLng(48.15, 11.55), mapPolyline = ""
            )
            val engine = WorkoutClusterEngine.getInstance(context)

            // 1. Phase 2 (WorkoutSummaries) failure compensates Phase 1 by deleting newly created split cluster
            sDb.execSQL("CREATE TRIGGER fail_split_w BEFORE UPDATE ON WorkoutSummaries BEGIN SELECT RAISE(ABORT, 'split_p2_fail'); END;")
            assertTrue(runCatching { engine.splitCluster(context, cPrimary, listOf("VariantA" to listOf(splitSnap)), true) }.isFailure)
            sDb.execSQL("DROP TRIGGER fail_split_w")
            assertEquals("Phase 1 split cluster must be compensated/deleted on Phase 2 failure", 1, clusterMgr.getAllClusters().size)
            assertEquals(cPrimary, queryWorkoutClusterId(sDb, 2L))

            // 2. Phase 3 (RouteClusters primary update) failure compensates BOTH Phase 2 (clusterId + exportName) and Phase 1
            cDb.execSQL("CREATE TRIGGER fail_split_upd BEFORE UPDATE ON RouteClusters BEGIN SELECT RAISE(ABORT, 'split_p3_fail'); END;")
            assertTrue(runCatching { engine.splitCluster(context, cPrimary, listOf("VariantB" to listOf(splitSnap)), true) }.isFailure)
            cDb.execSQL("DROP TRIGGER fail_split_upd")
            assertEquals("Split cluster must be deleted on Phase 3 failure", 1, clusterMgr.getAllClusters().size)
            assertEquals("Split workout clusterId must be restored", cPrimary, queryWorkoutClusterId(sDb, 2L))
            val restoredName = sDb.rawQuery("SELECT exportName FROM WorkoutSummaries WHERE _id = 2", null).use { c ->
                c.moveToFirst()
                c.getString(0)
            }
            assertEquals("Split workout exportName must be restored", "Primary #2", restoredName)
        } finally {
            cleanupThreeClusterDatabases()
        }
    }

    @Test
    @Tst("TST-STB-066.1")
    fun testRefreshPhase2ToctouAndHealUntrimmedClusterNames_lockSafeAndNoSelfInvalidation() = runBlocking {
        val (sDb, _, _) = setupThreeClusterDatabases()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            mockkStatic(TrainingApplication::class)
            every { TrainingApplication.getAppContext() } returns context

            val clusterMgr = WorkoutClusterDatabaseManager.getInstance(context)
            val cTrim = clusterMgr.insertCluster(sampleCluster("  Morning Loop  ", 1))
            val cOrphan = clusterMgr.insertCluster(sampleCluster("OrphanZero", 0))
            sDb.execSQL("INSERT INTO WorkoutSummaries (_id, fileBaseName, clusterId, sportId) VALUES (1, 'w1', $cTrim, 1)")

            val repo = WorkoutClusterRepository(context, scope, Dispatchers.Unconfined)

            // 1. Lightweight load heals untrimmed name under clusterLock without self-invalidating clusterStateVersion
            val loaded = repo.loadAllClustersLightweight()
            assertTrue("Lightweight load must publish healed list immediately", loaded.isNotEmpty())
            assertEquals("Morning Loop", clusterMgr.getClusterById(cTrim)?.name)
            assertEquals("Morning Loop", repo.allClusters.value.find { it.id == cTrim }?.name)

            // 2. Forced integrity refresh purges verified unlinked orphan under clusterLock + tx and keeps linked cluster
            repo.refreshClusters(forceShowProgress = false, forceCheckIntegrity = true)
            assertNull("Verified orphan cluster must be purged", clusterMgr.getClusterById(cOrphan))
            assertNotNull("Linked cluster must survive integrity refresh", clusterMgr.getClusterById(cTrim))
        } finally {
            scope.cancel()
            cleanupThreeClusterDatabases()
        }
    }

    // =========================================================================
    // TST-STB-066.2: Non-blocking workout-start geocoding & non-wedging timeout
    // =========================================================================

    @Test
    @Tst("TST-STB-066.2")
    fun testRecordWorkoutStartAndLearnLocation_neverBlockCallerOnGeocoder() {
        val dbName = "att10975_nonblocking_geo.db"
        context.deleteDatabase(dbName)
        val realDb = context.openOrCreateDatabase(dbName, Context.MODE_PRIVATE, null)
        val bgExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "TestGeoBg").apply { isDaemon = true } }
        val dbExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "TestTrackerDbExec").apply { isDaemon = true } }
        try {
            KnownLocationsDatabaseManager.KnownLocationsDbHelper(context).onCreate(realDb)
            val mgr = KnownLocationsDatabaseManager.getInstance(context)
            mgr.setDatabaseForTesting(realDb)
            KnownLocationsDatabaseManager.setBackgroundExecutorForTesting(bgExecutor)

            val geoEntered = CountDownLatch(1)
            val releaseGeo = CountDownLatch(1)
            val resolvedCount = AtomicInteger(0)
            mockkStatic(LocationNameResolver::class)
            mockkObject(LocationNameResolver)
            every { LocationNameResolver.resolveLocationNameBlocking(any(), any(), any()) } answers {
                geoEntered.countDown()
                releaseGeo.await(5, TimeUnit.SECONDS)
                resolvedCount.incrementAndGet()
                "Isar Trailhead"
            }
            every { LocationNameResolver.resolveLocationNameBlocking(any(), any(), any(), any()) } answers {
                geoEntered.countDown()
                releaseGeo.await(5, TimeUnit.SECONDS)
                resolvedCount.incrementAndGet()
                "Isar Trailhead"
            }

            // Simulate TrackerService.mDbExecutor executing recordWorkoutStart followed by a 1 Hz sample write
            val sampleWriteCompleted = CountDownLatch(1)
            val pos1 = LatLng(48.137, 11.576)
            val startNanos = System.nanoTime()
            dbExecutor.execute { mgr.recordWorkoutStart(pos1, 520.0) }
            dbExecutor.execute { sampleWriteCompleted.countDown() }

            assertTrue("Geocoder must start on background executor", geoEntered.await(2, TimeUnit.SECONDS))
            assertTrue(
                "Subsequent mDbExecutor 1 Hz task must NOT be blocked by hung Geocoder",
                sampleWriteCompleted.await(500, TimeUnit.MILLISECONDS)
            )
            val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos)
            assertTrue("recordWorkoutStart + follow-up task must finish quickly (was ${elapsedMs}ms)", elapsedMs < 500L)

            val immediatelyPersisted = mgr.getMyLocation(pos1)
            assertNotNull("Placeholder row must be immediately persisted", immediatelyPersisted)
            assertTrue(
                "Initial persisted name must be a coordinate placeholder",
                LocationNameResolver.isPlaceholderName(immediatelyPersisted!!.name)
            )

            // Also verify learnLocation returns immediately while geocoder is blocked
            val pos2 = LatLng(47.800, 11.200)
            val learnStart = System.nanoTime()
            mgr.learnLocation(pos2, 610.0, ExtremaType.START)
            assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - learnStart) < 500L)
            assertNotNull(mgr.getMyLocation(pos2))

            // Release geocoder latch and verify background upgrade completes cleanly
            releaseGeo.countDown()
            val bgDrained = CountDownLatch(1)
            bgExecutor.execute { bgDrained.countDown() }
            assertTrue(bgDrained.await(3, TimeUnit.SECONDS))
            assertEquals("Isar Trailhead", mgr.getMyLocation(pos1)?.name)
            assertEquals("Isar Trailhead", mgr.getMyLocation(pos2)?.name)
            assertEquals(2, resolvedCount.get())
        } finally {
            bgExecutor.shutdownNow()
            dbExecutor.shutdownNow()
            RealSqliteTestHelper.cleanupDatabase(realDb, dbName)
        }
    }

    @Test
    @Tst("TST-STB-066.2")
    fun testAsyncNameUpgradeToctouGuard_preservesConcurrentLockAndRename() {
        val dbName = "att10975_async_toctou.db"
        context.deleteDatabase(dbName)
        val realDb = context.openOrCreateDatabase(dbName, Context.MODE_PRIVATE, null)
        val bgExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "TestToctouBg").apply { isDaemon = true } }
        try {
            KnownLocationsDatabaseManager.KnownLocationsDbHelper(context).onCreate(realDb)
            val mgr = KnownLocationsDatabaseManager.getInstance(context)
            mgr.setDatabaseForTesting(realDb)
            KnownLocationsDatabaseManager.setBackgroundExecutorForTesting(bgExecutor)

            val geoEntered = CountDownLatch(1)
            val releaseGeo = CountDownLatch(1)
            mockkStatic(LocationNameResolver::class)
            mockkObject(LocationNameResolver)
            every { LocationNameResolver.resolveLocationNameBlocking(any(), any(), any()) } answers {
                geoEntered.countDown()
                releaseGeo.await(5, TimeUnit.SECONDS)
                "Slow Geocoded Name"
            }
            every { LocationNameResolver.resolveLocationNameBlocking(any(), any(), any(), any()) } answers {
                geoEntered.countDown()
                releaseGeo.await(5, TimeUnit.SECONDS)
                "Slow Geocoded Name"
            }

            val pos = LatLng(48.500, 11.900)
            mgr.recordWorkoutStart(pos, 500.0)
            assertTrue(geoEntered.await(2, TimeUnit.SECONDS))

            // Concurrently rename & lock while geocoder is in-flight
            val created = mgr.getMyLocation(pos)!!
            mgr.updateLocation(created.id, "My Custom Peak", 505.0, ElevationSource.MANUAL_USER, true)
            releaseGeo.countDown()

            val bgDrained = CountDownLatch(1)
            bgExecutor.execute { bgDrained.countDown() }
            assertTrue(bgDrained.await(3, TimeUnit.SECONDS))
            assertEquals("Concurrent custom name must NEVER be overwritten", "My Custom Peak", mgr.getMyLocation(created.id)?.name)
        } finally {
            bgExecutor.shutdownNow()
            RealSqliteTestHelper.cleanupDatabase(realDb, dbName)
        }
    }

    @Test
    @Tst("TST-STB-066.2")
    fun testLocationNameResolverNonWedgingTimeout_api33AndLegacyFallback() {
        val hangLatch = CountDownLatch(1)
        try {
            LocationNameResolver.setTimeoutMsForTesting(80L)

            // 1. API 33+ async Geocoder.GeocodeListener that never invokes callback -> times out cleanly
            val mockGeocoder33 = mockk<Geocoder>(relaxed = true)
            LocationNameResolver.setSdkIntForTesting(33)
            LocationNameResolver.setGeocoderFactoryForTesting { _, _ -> mockGeocoder33 }
            val start33 = System.nanoTime()
            val fallback33 = LocationNameResolver.resolveLocationNameBlocking(context, 48.137, 11.576)
            val elapsed33 = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start33)
            assertTrue("API 33+ timeout must return placeholder", LocationNameResolver.isPlaceholderName(fallback33))
            assertTrue("API 33+ timeout must complete quickly (was ${elapsed33}ms)", elapsed33 < 1_000L)

            // 2. API < 33 blocking Geocoder.getFromLocation() that hangs -> detached lookup times out & cancels cleanly
            val mockGeocoder30 = mockk<Geocoder>()
            @Suppress("DEPRECATION")
            every { mockGeocoder30.getFromLocation(any(), any(), any()) } answers {
                hangLatch.await(10, TimeUnit.SECONDS)
                null
            }
            LocationNameResolver.setSdkIntForTesting(30)
            LocationNameResolver.setGeocoderFactoryForTesting { _, _ -> mockGeocoder30 }
            val start30 = System.nanoTime()
            val fallback30 = LocationNameResolver.resolveLocationNameBlocking(context, 48.137, 11.576)
            val elapsed30 = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start30)
            assertTrue("API < 33 timeout must return placeholder", LocationNameResolver.isPlaceholderName(fallback30))
            assertTrue("API < 33 timeout must complete quickly (was ${elapsed30}ms)", elapsed30 < 1_000L)
        } finally {
            hangLatch.countDown()
            LocationNameResolver.resetForTesting()
        }
    }

    // =========================================================================
    // TST-STB-066.3: EquipmentDbHelper read rollback & upsert placeholder guard
    // =========================================================================

    @Test
    @Tst("TST-STB-066.3")
    fun testEquipmentDbHelper_abortsAndPreservesWheelPositionsOnReadError() {
        val dbName = "att10975_equip_rollback.db"
        context.deleteDatabase(dbName)
        val realDb = context.openOrCreateDatabase(dbName, Context.MODE_PRIVATE, null)
        try {
            val baseHelper = EquipmentDbHelper(context)
            baseHelper.onCreate(realDb)

            val bikeId = realDb.insert(
                EquipmentDbHelper.EQUIPMENT,
                null,
                ContentValues().apply {
                    put(EquipmentDbHelper.NAME, "Road Bike")
                    put(EquipmentDbHelper.FRAME_TYPE, 3)
                }
            )
            realDb.insert(
                EquipmentDbHelper.LINKS,
                null,
                ContentValues().apply {
                    put(EquipmentDbHelper.EQUIPMENT_ID, bikeId)
                    put(EquipmentDbHelper.ANT_DEVICE_ID, 101L)
                    put(EquipmentDbHelper.WHEEL_POSITION, WheelPosition.FRONT.name)
                }
            )
            realDb.insert(
                EquipmentDbHelper.LINKS,
                null,
                ContentValues().apply {
                    put(EquipmentDbHelper.EQUIPMENT_ID, bikeId)
                    put(EquipmentDbHelper.ANT_DEVICE_ID, 102L)
                    put(EquipmentDbHelper.WHEEL_POSITION, WheelPosition.REAR.name)
                }
            )

            val spyDb = spyk(realDb)
            every {
                spyDb.query(
                    EquipmentDbHelper.LINKS,
                    any(),
                    any(),
                    any(),
                    isNull(),
                    isNull(),
                    isNull()
                )
            } throws SQLiteException("simulated_links_read_error")

            val helper = object : EquipmentDbHelper(context) {
                override fun getWritableDatabase(): SQLiteDatabase = spyDb
                override fun getReadableDatabase(): SQLiteDatabase = realDb
            }

            // 1. updateEquipment must abort/roll back without wiping FRONT/REAR positions or updating name
            val updResult = runCatching { helper.updateEquipment(bikeId, "Renamed Bike", 3, listOf(101L, 102L), false) }
            assertTrue("updateEquipment must propagate LINKS read error", updResult.isFailure)
            assertEquals(WheelPosition.FRONT, helper.getWheelPosition(bikeId, 101L))
            assertEquals(WheelPosition.REAR, helper.getWheelPosition(bikeId, 102L))
            val persistedName = realDb.rawQuery(
                "SELECT ${EquipmentDbHelper.NAME} FROM ${EquipmentDbHelper.EQUIPMENT} WHERE _id = $bikeId",
                null
            ).use { c -> c.moveToFirst(); c.getString(0) }
            assertEquals("Equipment name update must roll back on LINKS read error", "Road Bike", persistedName)

            // 2. setEquipmentLinks must abort/roll back without wiping FRONT/REAR positions
            val setResult = runCatching { helper.setEquipmentLinks(101, listOf("Road Bike")) }
            assertTrue("setEquipmentLinks must propagate LINKS read error", setResult.isFailure)
            assertEquals(WheelPosition.FRONT, helper.getWheelPosition(bikeId, 101L))
            assertEquals(WheelPosition.REAR, helper.getWheelPosition(bikeId, 102L))
        } finally {
            RealSqliteTestHelper.cleanupDatabase(realDb, dbName)
        }
    }

    @Test
    @Tst("TST-STB-066.3")
    fun testUpsertLocationByGeofence_neverOverwritesRealNameWithPlaceholder() {
        val dbName = "att10975_upsert_guard.db"
        context.deleteDatabase(dbName)
        val realDb = context.openOrCreateDatabase(dbName, Context.MODE_PRIVATE, null)
        try {
            KnownLocationsDatabaseManager.KnownLocationsDbHelper(context).onCreate(realDb)
            val mgr = KnownLocationsDatabaseManager.getInstance(context)
            mgr.setDatabaseForTesting(realDb)

            // 1. Unlocked real name MUST NOT be overwritten by coordinate placeholder
            val homePos = LatLng(48.137, 11.576)
            mgr.addNewLocation("Home", 520.0, 200, homePos.latitude, homePos.longitude, ExtremaType.START, false, ElevationSource.AUTO_LEARNED)
            val afterPlaceholderOnUnlocked = mgr.upsertLocationByGeofence(
                homePos, 525.0, "Startort (48.1370, 11.5760)", ExtremaType.START, ElevationSource.MANUAL_USER, true
            )
            assertEquals("Unlocked real name must survive offline placeholder upsert", "Home", afterPlaceholderOnUnlocked?.name)
            assertEquals(525.0, afterPlaceholderOnUnlocked!!.altitude, 1e-6)

            // 2. Locked real name MUST NOT be overwritten by coordinate placeholder even with MANUAL_USER
            val afterPlaceholderOnLocked = mgr.upsertLocationByGeofence(
                homePos, 530.0, "Start location (48.1370, 11.5760)", ExtremaType.START, ElevationSource.MANUAL_USER, true
            )
            assertEquals("Locked real name must survive placeholder upsert", "Home", afterPlaceholderOnLocked?.name)

            // 3. Real-to-real rename still succeeds
            val afterRealRename = mgr.upsertLocationByGeofence(
                homePos, 530.0, "Munich Base", ExtremaType.START, ElevationSource.MANUAL_USER, true
            )
            assertEquals("Munich Base", afterRealRename?.name)

            // 4. Placeholder-to-real upgrade still succeeds
            val trailPos = LatLng(47.500, 11.000)
            mgr.addNewLocation("Startort (47.5000, 11.0000)", 600.0, 200, trailPos.latitude, trailPos.longitude, ExtremaType.START, false, ElevationSource.LEGACY_RAW)
            val upgraded = mgr.upsertLocationByGeofence(
                trailPos, 610.0, "Alpine Trailhead", ExtremaType.START, ElevationSource.MANUAL_USER, false
            )
            assertEquals("Alpine Trailhead", upgraded?.name)
        } finally {
            RealSqliteTestHelper.cleanupDatabase(realDb, dbName)
        }
    }

    // =========================================================================
    // TST-STB-066.4: Managed daemon executors & retryable healing guard
    // =========================================================================

    @Test
    @Tst("TST-STB-066.4")
    fun testHealLegacyLocationsAsync_retriesAfterOfflineFailureAndNewLegacyOrAutoLearnedRow() {
        val dbName = "att10975_heal_retry.db"
        context.deleteDatabase(dbName)
        val realDb = context.openOrCreateDatabase(dbName, Context.MODE_PRIVATE, null)
        try {
            KnownLocationsDatabaseManager.KnownLocationsDbHelper(context).onCreate(realDb)
            val mgr = KnownLocationsDatabaseManager.getInstance(context)
            mgr.setDatabaseForTesting(realDb)

            mgr.addNewLocation("Valley", 0.0, 200, 48.10, 11.10, ExtremaType.START, false, ElevationSource.LEGACY_RAW)

            val capturedThreadName = AtomicReference<String>()
            val capturedDaemon = AtomicBoolean(false)
            val callCount = AtomicInteger(0)
            val failFirst = AtomicBoolean(true)
            val mockElev = mockk<ElevationService>()
            val attemptLatch = AtomicReference(CountDownLatch(1))

            every { mockElev.fetchBatchElevations(any()) } answers {
                capturedThreadName.set(Thread.currentThread().name)
                capturedDaemon.set(Thread.currentThread().isDaemon)
                callCount.incrementAndGet()
                val res = if (failFirst.get()) {
                    ElevationResult.CircuitBreakerOpen
                } else {
                    val coords = firstArg<List<LatLng>>()
                    ElevationResult.BatchSuccess(List(coords.size) { 540.0 })
                }
                attemptLatch.get().countDown()
                res
            }

            // 1. Offline failure on default managed daemon executor must NOT permanently latch
            mgr.healLegacyLocationsAsync(mockElev)
            assertTrue(attemptLatch.get().await(3, TimeUnit.SECONDS))
            assertEquals("KnownLocationsBg", capturedThreadName.get())
            assertTrue("KnownLocations background executor must use daemon thread", capturedDaemon.get())

            // Wait for sHealingInFlight reset via direct executor swap after drain
            val syncDrain = CountDownLatch(1)
            KnownLocationsDatabaseManager.setBackgroundExecutorForTesting(Executor { r -> r.run(); syncDrain.countDown() })
            // Ensure previous task finished finally block before retry
            val retryDeadline = System.currentTimeMillis() + 3_000L
            failFirst.set(false)
            while (callCount.get() < 2 && System.currentTimeMillis() < retryDeadline) {
                attemptLatch.set(CountDownLatch(1))
                mgr.healLegacyLocationsAsync(mockElev)
                if (callCount.get() < 2) Thread.yield()
            }
            assertEquals("Retry after offline failure must execute and succeed", 2, callCount.get())
            assertEquals(ElevationSource.INTERNET_DEM, mgr.getMyLocation(LatLng(48.10, 11.10))?.source)

            // 2. Clean completion short-circuits subsequent redundant calls
            mgr.healLegacyLocationsAsync(mockElev)
            assertEquals("Cleanly healed state must short-circuit redundant calls", 2, callCount.get())

            // 3. Adding a new unlocked AUTO_LEARNED row resets completion guard so healing retries
            mgr.addNewLocation("Ridge", 700.0, 200, 47.70, 11.30, ExtremaType.START, false, ElevationSource.AUTO_LEARNED)
            mgr.healLegacyLocationsAsync(mockElev)
            assertEquals("New AUTO_LEARNED row must re-arm healing", 3, callCount.get())
            assertEquals(ElevationSource.INTERNET_DEM, mgr.getMyLocation(LatLng(47.70, 11.30))?.source)

            // 4. Upserting an unlocked AUTO_LEARNED row also resets completion guard
            mgr.upsertLocationByGeofence(LatLng(47.70, 11.30), 705.0, "Ridge", ExtremaType.START, ElevationSource.AUTO_LEARNED, false)
            mgr.healLegacyLocationsAsync(mockElev)
            assertEquals("Upserted unlocked AUTO_LEARNED row must re-arm healing", 4, callCount.get())
        } finally {
            RealSqliteTestHelper.cleanupDatabase(realDb, dbName)
        }
    }

    @Test
    @Tst("TST-STB-066.4")
    fun testEquipmentReconcileAsync_usesManagedDaemonExecutor() {
        val executedThreadName = AtomicReference<String>()
        val executedIsDaemon = AtomicBoolean(false)
        val latch = CountDownLatch(1)
        DatabaseBackfillManager.markEquipmentReconciliationRequired(context)
        assertTrue(DatabaseBackfillManager.hasPendingEquipmentReconciliation(context))

        val singleDaemon = Executors.newSingleThreadExecutor { r ->
            Thread(r, "EquipmentReconcileBackfill").apply { isDaemon = true }
        }
        try {
            DatabaseBackfillManager.setEquipmentReconcileExecutorForTesting { runnable ->
                singleDaemon.execute {
                    executedThreadName.set(Thread.currentThread().name)
                    executedIsDaemon.set(Thread.currentThread().isDaemon)
                    try {
                        runnable.run()
                    } finally {
                        latch.countDown()
                    }
                }
            }
            DatabaseBackfillManager.reconcileEquipmentDuplicatesAsync(context)
            assertTrue("Reconciliation must run on managed daemon executor", latch.await(3, TimeUnit.SECONDS))
            assertEquals("EquipmentReconcileBackfill", executedThreadName.get())
            assertTrue(executedIsDaemon.get())
            assertFalse("Marker must be cleared after clean reconciliation", DatabaseBackfillManager.hasPendingEquipmentReconciliation(context))
        } finally {
            DatabaseBackfillManager.setEquipmentReconcileExecutorForTesting(null)
            singleDaemon.shutdownNow()
        }
    }

    @Test
    @Tst("TST-STB-066.4")
    fun testHealLegacyLocationsAsync_coldStartLazyOpenHealsAndExplicitCloseAborts() {
        val dbName = KnownLocationsDatabaseManager.KnownLocationsDbHelper.DB_NAME
        context.deleteDatabase(dbName)
        try {
            // Seed a persisted LEGACY_RAW row on disk, then reset singleton so cold start has mDatabase == null.
            val seedMgr = KnownLocationsDatabaseManager.getInstance(context)
            seedMgr.addNewLocation(
                "ColdStartPeak",
                0.0,
                200,
                47.55,
                10.75,
                ExtremaType.START,
                false,
                ElevationSource.LEGACY_RAW,
            )
            KnownLocationsDatabaseManager.resetForTesting(null)

            val coldMgr = KnownLocationsDatabaseManager.getInstance(context)
            assertFalse("Cold-start singleton must begin with unopened lazy DB", coldMgr.isDatabaseOpen())

            val calls = AtomicInteger(0)
            val mockElev = mockk<ElevationService>()
            every { mockElev.fetchBatchElevations(any()) } answers {
                calls.incrementAndGet()
                val coords = firstArg<List<LatLng>>()
                ElevationResult.BatchSuccess(List(coords.size) { 812.0 })
            }
            KnownLocationsDatabaseManager.setBackgroundExecutorForTesting(Executor { it.run() })

            // 1. Cold-start lazy open must succeed and heal persisted LEGACY_RAW row
            coldMgr.healLegacyLocationsAsync(mockElev)
            assertEquals("Cold-start healing must execute on unopened lazy DB", 1, calls.get())
            assertTrue("Lazy DB must open cleanly during cold-start healing", coldMgr.isDatabaseOpen())
            val healed = coldMgr.getMyLocation(LatLng(47.55, 10.75))
            assertNotNull(healed)
            assertEquals(ElevationSource.INTERNET_DEM, healed!!.source)
            assertEquals(812.0, healed.altitude, 0.01)

            // 2. Explicit closeDatabase() must abort background healing without reopening the DB
            coldMgr.addNewLocation(
                "ClosedRow",
                0.0,
                200,
                47.60,
                10.80,
                ExtremaType.START,
                false,
                ElevationSource.LEGACY_RAW,
            )
            coldMgr.closeDatabase()
            assertFalse(coldMgr.isDatabaseOpen())
            coldMgr.healLegacyLocationsAsync(mockElev)
            assertEquals("Explicitly closed manager must abort healing", 1, calls.get())
            assertFalse("Explicitly closed manager must not reopen DB during aborted heal", coldMgr.isDatabaseOpen())

            // 3. After resetForTesting(null), stale singleton reference must also abort cleanly
            KnownLocationsDatabaseManager.resetForTesting(null)
            KnownLocationsDatabaseManager.setBackgroundExecutorForTesting(Executor { it.run() })
            coldMgr.healLegacyLocationsAsync(mockElev)
            assertEquals("Disposed singleton must abort healing", 1, calls.get())
        } finally {
            KnownLocationsDatabaseManager.resetForTesting(null)
            context.deleteDatabase(dbName)
        }
    }

    @Test
    @Tst("TST-STB-066.1")
    fun testRefreshClusters_routeLinkedZeroWorkoutsPersistsResetAndDropsDeletedClusters() = runBlocking {
        val (_, rDb, _) = setupThreeClusterDatabases()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val clusterDb = WorkoutClusterDatabaseManager.getInstance(context)
            val summariesMgr = WorkoutSummariesDatabaseManager.getInstance(context)
            val routesDb = RoutesDatabaseManager.getInstance(context)

            // Route-linked cluster with stale hitCount=3 & previewPaths, but 0 workouts in WorkoutSummaries.db
            val routeClusterId = clusterDb.insertCluster(
                sampleCluster("Route Linked Zero", hitCount = 3).copy(
                    previewPaths = listOf("stale_preview_poly"),
                    routePolyline = "encoded_route_poly",
                )
            )
            insertRouteRow(rDb, 501L, "Route Zero", routeClusterId)

            val repo = WorkoutClusterRepository(context, scope, Dispatchers.Unconfined)
            WorkoutClusterRepository.resetForTesting(repo)
            repo.refreshClusters(forceShowProgress = false, forceCheckIntegrity = true)

            val persisted = clusterDb.getClusterById(routeClusterId)
            assertNotNull("Route-linked cluster must survive refresh", persisted)
            assertEquals("Route-linked cluster with 0 workouts must persist hitCount=0", 0, persisted!!.hitCount)
            assertTrue("Route-linked cluster with 0 workouts must clear previewPaths in SQLite", persisted.previewPaths.isEmpty())
            val inMemory = repo.allClusters.value.firstOrNull { it.id == routeClusterId }
            assertNotNull(inMemory)
            assertEquals(0, inMemory!!.hitCount)
            assertTrue(inMemory.previewPaths.isEmpty())

            // Concurrently deleted cluster in pendingUpdates/enriched must be dropped (never resurrected)
            val ghostId = clusterDb.insertCluster(sampleCluster("Ghost Candidate", hitCount = 2))
            val ghostCluster = clusterDb.getClusterById(ghostId)!!
            clusterDb.deleteCluster(ghostId)
            val result = WorkoutClusterRefreshMutationHelper.applyPhase2RefreshMutations(
                context = context,
                clusterDb = clusterDb,
                summariesManager = summariesMgr,
                routesDb = routesDb,
                clusterStateVersion = java.util.concurrent.atomic.AtomicLong(0L),
                orphanCandidates = emptyList(),
                pendingUpdates = listOf(ghostCluster.copy(hitCount = 3)),
                enriched = listOf(persisted, ghostCluster.copy(hitCount = 3)),
                debug = false,
            )
            assertFalse("Deleted cluster must not be resurrected in returned list", result.any { it.id == ghostId })
            assertTrue("Surviving cluster must remain in returned list", result.any { it.id == routeClusterId })
        } finally {
            scope.cancel()
            cleanupThreeClusterDatabases()
        }
    }

    @Test
    @Tst("TST-STB-066.1")
    fun testPersistHealedClusterNames_reReadsLiveRowAndPreservesConcurrentUpdatesAndRenames() {
        val (_, _, cDb) = setupThreeClusterDatabases()
        try {
            val clusterDb = WorkoutClusterDatabaseManager.getInstance(context)
            val idAlpha = clusterDb.insertCluster(sampleCluster("Alpha", hitCount = 1))
            val idBeta = clusterDb.insertCluster(sampleCluster("Beta", hitCount = 1))
            val idGamma = clusterDb.insertCluster(sampleCluster("Gamma", hitCount = 1))
            val tbl = WorkoutClusterDatabaseManager.WorkoutClusterContract.TABLE_NAME
            val colName = WorkoutClusterDatabaseManager.WorkoutClusterContract.COLUMN_NAME
            // Seed legacy untrimmed names directly in SQLite (bypassing insertCluster().trim())
            cDb.execSQL("UPDATE $tbl SET $colName = '  Alpha  ' WHERE _id = $idAlpha")
            cDb.execSQL("UPDATE $tbl SET $colName = '  Beta  ' WHERE _id = $idBeta")
            cDb.execSQL("UPDATE $tbl SET $colName = '  Gamma  ' WHERE _id = $idGamma")

            // Stale snapshots captured before concurrent mutations (mimics refreshClusters shouldAbortWrite = { false })
            val staleAlpha = clusterDb.getClusterById(idAlpha)!!.copy(name = "Alpha")
            val staleBeta = clusterDb.getClusterById(idBeta)!!.copy(name = "Beta")
            val staleGamma = clusterDb.getClusterById(idGamma)!!.copy(name = "Gamma")

            // Concurrent mutations committed before persistHealedClusterNames acquires clusterLock:
            // Alpha receives hitCount & previewPaths update while name stays untrimmed; Beta is renamed cleanly; Gamma deleted.
            val liveAlphaBefore = clusterDb.getClusterById(idAlpha)!!
            clusterDb.updateCluster(liveAlphaBefore.copy(hitCount = 9, previewPaths = listOf("live_preview")))
            cDb.execSQL("UPDATE $tbl SET $colName = '  Alpha  ' WHERE _id = $idAlpha")
            val liveBetaBefore = clusterDb.getClusterById(idBeta)!!
            clusterDb.updateCluster(liveBetaBefore.copy(name = "User Renamed Beta", hitCount = 4))
            clusterDb.deleteCluster(idGamma)

            val persistedIds = WorkoutClusterRefreshMutationHelper.persistHealedClusterNames(
                context = context,
                clusterDb = clusterDb,
                pendingPersist = listOf(staleAlpha, staleBeta, staleGamma),
                shouldAbortWrite = { false },
                debug = false,
            )

            assertEquals("Only still-untrimmed live cluster must be persisted", setOf(idAlpha), persistedIds)
            val finalAlpha = clusterDb.getClusterById(idAlpha)!!
            assertEquals("Alpha", finalAlpha.name)
            assertEquals("Concurrent hitCount must not be clobbered", 9, finalAlpha.hitCount)
            assertEquals("Concurrent previewPaths must not be clobbered", listOf("live_preview"), finalAlpha.previewPaths)

            val finalBeta = clusterDb.getClusterById(idBeta)!!
            assertEquals("Concurrent clean rename must not be overwritten", "User Renamed Beta", finalBeta.name)
            assertEquals(4, finalBeta.hitCount)

            assertNull("Concurrently deleted cluster must not be resurrected", clusterDb.getClusterById(idGamma))
        } finally {
            cleanupThreeClusterDatabases()
        }
    }
}
