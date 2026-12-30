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
 */

package com.atrainingtracker.trainingtracker.database

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.testutil.RealSqliteTestHelper
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.repositories.KnownLocationsRepository
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.repositories.WorkoutClusterRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.PolyUtil
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Real Robolectric SQLite verification for non-monolithic short-batch cluster history migration,
 * incremental resumability, crash-safe recalculation, and startup short-circuit guard
 * (`REQ-STB-062.1`–`.3`, `TST-STB-062.1`–`.3`, `ATT-11015`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WorkoutClusterMigrationBatchingAndResumabilityTest {

    private lateinit var context: Context
    private lateinit var prefs: SharedPreferences
    private lateinit var sDb: SQLiteDatabase
    private lateinit var rDb: SQLiteDatabase
    private lateinit var cDb: SQLiteDatabase
    private lateinit var summariesMgr: WorkoutSummariesDatabaseManager
    private lateinit var routesMgr: RoutesDatabaseManager
    private lateinit var clusterMgr: WorkoutClusterDatabaseManager

    private val sDbName = "att11015_summaries.db"
    private val rDbName = "att11015_routes.db"
    private val cDbName = "att11015_clusters.db"

    private val loopAStart = LatLng(48.1000, 11.5000)
    private val loopAApex = LatLng(48.1400, 11.5400)
    private val loopBStart = LatLng(48.2000, 11.6000)
    private val loopBApex = LatLng(48.2400, 11.6400)
    private val loopCStart = LatLng(48.3000, 11.7000)
    private val loopCApex = LatLng(48.3400, 11.7400)

    private class InstrumentedBatchedPort(
        private val delegate: BatchedClusterWorkoutDataPort,
        private val clusterLock: Any,
        private val sDb: SQLiteDatabase,
        private val onBeforeExtremaBatch: (() -> Unit)? = null
    ) : BatchedClusterWorkoutDataPort by delegate {
        val txCount = AtomicInteger(0)
        val lockViolation = AtomicBoolean(false)
        val txViolation = AtomicBoolean(false)
        val extremaRequestedIds = CopyOnWriteArrayList<Long>()
        val updatedWorkoutIds = CopyOnWriteArrayList<Long>()
        val txBatchWriteCounts = CopyOnWriteArrayList<Int>()
        private val currentTxWrites = AtomicInteger(0)

        private fun checkOutsideLockAndTx() {
            if (Thread.holdsLock(clusterLock)) lockViolation.set(true)
            if (sDb.inTransaction()) txViolation.set(true)
        }

        override fun <T> runInTransaction(block: () -> T): T {
            txCount.incrementAndGet()
            currentTxWrites.set(0)
            return delegate.runInTransaction(block).also {
                txBatchWriteCounts.add(currentTxWrites.get())
            }
        }

        override fun forEachWorkoutAscWithProgress(
            block: (candidate: ClusterWorkoutCandidateDto, count: Int, total: Int) -> Unit
        ) {
            checkOutsideLockAndTx()
            delegate.forEachWorkoutAscWithProgress(block)
        }

        override fun getWorkoutClusterIds(workoutIds: Collection<Long>): Map<Long, Long> {
            checkOutsideLockAndTx()
            return delegate.getWorkoutClusterIds(workoutIds)
        }

        override fun getClusterExtremaPositionsForWorkouts(
            workoutIds: Collection<Long>
        ): Map<Long, WorkoutClusterExtremaPositions> {
            checkOutsideLockAndTx()
            extremaRequestedIds.addAll(workoutIds)
            onBeforeExtremaBatch?.invoke()
            return delegate.getClusterExtremaPositionsForWorkouts(workoutIds)
        }

        override fun updateWorkoutSummary(workoutId: Long, values: ContentValues): Int {
            updatedWorkoutIds.add(workoutId)
            currentTxWrites.incrementAndGet()
            return delegate.updateWorkoutSummary(workoutId, values)
        }
    }

    private class TestableMigrationApp(private val base: Context) : TrainingApplication() {
        override fun attachBaseContext(baseContext: Context?) {
            super.attachBaseContext(baseContext)
        }

        init {
            attachBaseContext(base)
        }

        override fun getApplicationContext(): Context = base

        fun runMigrationIfPending(): Boolean = executeWorkoutClusterMigrationIfPending()
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        prefs = context.getSharedPreferences("att11015_test_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        TrainingApplication.setAppContextForTesting(context)
        TrainingApplication.setSharedPreferencesForTesting(prefs)

        resetSingletons()
        context.deleteDatabase(sDbName)
        context.deleteDatabase(rDbName)
        context.deleteDatabase(cDbName)
        sDb = context.openOrCreateDatabase(sDbName, Context.MODE_PRIVATE, null)
        rDb = context.openOrCreateDatabase(rDbName, Context.MODE_PRIVATE, null)
        cDb = context.openOrCreateDatabase(cDbName, Context.MODE_PRIVATE, null)
        WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper(context).onCreate(sDb)
        RoutesDatabaseManager.RoutesDbHelper(context).onCreate(rDb)
        WorkoutClusterDatabaseManager.WorkoutClusterDbHelper(context).onCreate(cDb)

        summariesMgr = WorkoutSummariesDatabaseManager.getInstance(context).also { it.setDatabaseForTesting(sDb) }
        routesMgr = RoutesDatabaseManager.getInstance(context).also { injectDb(it, rDb) }
        clusterMgr = WorkoutClusterDatabaseManager.getInstance(context).also { injectDb(it, cDb) }

        val mockSportDb = mockk<SportTypeDatabaseManager>(relaxed = true)
        every { mockSportDb.getBSportType(any()) } returns BSportType.BIKE
        SportTypeDatabaseManager.resetForTesting(mockSportDb)
        SportTypesRepository.resetForTesting(null)

        val mockKnownRepo = mockk<KnownLocationsRepository>(relaxed = true)
        every { mockKnownRepo.getMyLocation(any<LatLng>()) } returns null
        KnownLocationsRepository.resetForTesting(mockKnownRepo)
        EquipmentAndSportTypeDiscoveryManager.resetForTesting(mockk(relaxed = true))
    }

    @After
    fun tearDown() {
        resetSingletons()
        RealSqliteTestHelper.cleanupDatabase(sDb, sDbName)
        RealSqliteTestHelper.cleanupDatabase(rDb, rDbName)
        RealSqliteTestHelper.cleanupDatabase(cDb, cDbName)
        TrainingApplication.setAppContextForTesting(null)
        TrainingApplication.setSharedPreferencesForTesting(null)
        unmockkAll()
    }

    private fun resetSingletons() {
        ClusterWorkoutDataPortRegistry.resetForTesting()
        WorkoutClusterEngine.resetForTesting(null)
        WorkoutClusterRepository.resetForTesting(null)
        WorkoutClusterDatabaseManager.resetForTesting(null)
        RoutesRepository.resetForTesting()
        RoutesDatabaseManager.resetForTesting(null)
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        SportTypeDatabaseManager.resetForTesting(null)
        SportTypesRepository.resetForTesting(null)
        KnownLocationsRepository.resetForTesting(null)
        EquipmentAndSportTypeDiscoveryManager.resetForTesting(null)
    }

    private fun injectDb(target: Any, db: SQLiteDatabase) {
        val field = target.javaClass.getDeclaredField("mDatabase").apply { isAccessible = true }
        field.set(target, db)
    }

    private fun insertGpsWorkout(
        id: Long,
        start: LatLng,
        apex: LatLng,
        distance: Double = 10_000.0,
        clusterId: Long = -1L,
        workoutName: String? = null
    ) {
        val poly = PolyUtil.encode(listOf(start, apex, start))
        val fbn = "workout_$id"
        val cv = ContentValues().apply {
            put(WorkoutSummaries.C_ID, id)
            put(WorkoutSummaries.FILE_BASE_NAME, fbn)
            put(WorkoutSummaries.WORKOUT_NAME, workoutName ?: fbn)
            put(WorkoutSummaries.SPORT_ID, 1L)
            put(WorkoutSummaries.B_SPORT, BSportType.BIKE.name)
            put(WorkoutSummaries.DISTANCE_TOTAL_m, distance)
            put(WorkoutSummaries.TIME_START, "2026-12-01 %02d:%02d:00".format((id / 60).toInt(), (id % 60).toInt()))
            put(WorkoutSummaries.CLUSTER_ID, clusterId)
            put(WorkoutSummaries.MAP_POLYLINE, poly)
            put(WorkoutSummaries.BOUND_MIN_LAT, minOf(start.latitude, apex.latitude))
            put(WorkoutSummaries.BOUND_MAX_LAT, maxOf(start.latitude, apex.latitude))
            put(WorkoutSummaries.BOUND_MIN_LNG, minOf(start.longitude, apex.longitude))
            put(WorkoutSummaries.BOUND_MAX_LNG, maxOf(start.longitude, apex.longitude))
        }
        sDb.insertOrThrow(WorkoutSummaries.TABLE, null, cv)
        insertExtrema(id, SensorType.LATITUDE, ExtremaType.START, start)
        insertExtrema(id, SensorType.LATITUDE, ExtremaType.END, start)
        insertExtrema(id, SensorType.LINE_DISTANCE_m, ExtremaType.MAX, apex)
    }

    private fun insertIndoorWorkout(id: Long, distance: Double = 8_000.0) {
        val cv = ContentValues().apply {
            put(WorkoutSummaries.C_ID, id)
            put(WorkoutSummaries.FILE_BASE_NAME, "indoor_$id")
            put(WorkoutSummaries.WORKOUT_NAME, "Indoor $id")
            put(WorkoutSummaries.SPORT_ID, 1L)
            put(WorkoutSummaries.B_SPORT, BSportType.BIKE.name)
            put(WorkoutSummaries.DISTANCE_TOTAL_m, distance)
            put(WorkoutSummaries.TIME_START, "2026-12-02 08:%02d:00".format((id % 60).toInt()))
            put(WorkoutSummaries.CLUSTER_ID, -1L)
        }
        sDb.insertOrThrow(WorkoutSummaries.TABLE, null, cv)
    }

    private fun insertExtrema(workoutId: Long, sensor: SensorType, type: ExtremaType, pos: LatLng) {
        val cv = ContentValues().apply {
            put(WorkoutSummaries.WORKOUT_ID, workoutId)
            put(WorkoutSummaries.SENSOR_TYPE, sensor.name)
            put(WorkoutSummaries.EXTREMA_TYPE, type.name)
            put(WorkoutSummaries.VALUE, 1.0)
            put(WorkoutSummaries.LATITUDE, pos.latitude)
            put(WorkoutSummaries.LONGITUDE, pos.longitude)
        }
        sDb.insertOrThrow(WorkoutSummaries.TABLE_EXTREMA_VALUES, null, cv)
    }

    private fun queryWorkoutClusterId(workoutId: Long): Long =
        sDb.rawQuery("SELECT ${WorkoutSummaries.CLUSTER_ID} FROM ${WorkoutSummaries.TABLE} WHERE _id = ?", arrayOf(workoutId.toString()))
            .use { c -> if (c.moveToFirst()) c.getLong(0) else -1L }

    private fun queryWorkoutName(workoutId: Long): String =
        sDb.rawQuery("SELECT ${WorkoutSummaries.WORKOUT_NAME} FROM ${WorkoutSummaries.TABLE} WHERE _id = ?", arrayOf(workoutId.toString()))
            .use { c -> if (c.moveToFirst()) c.getString(0) ?: "" else "" }

    @Test
    @Tst("TST-STB-062.1")
    fun migrateHistory_commitsShortBoundedBatchesOutsideLockAndAllowsConcurrentReads() {
        val loops = listOf(loopAStart to loopAApex, loopBStart to loopBApex, loopCStart to loopCApex)
        for (i in 1L..32L) {
            val (start, apex) = loops[((i - 1) % loops.size).toInt()]
            insertGpsWorkout(i, start, apex, workoutName = "Loop ${((i - 1) % loops.size) + 1}")
        }

        val engine = WorkoutClusterEngine.getInstance(context)
        val instrumented = InstrumentedBatchedPort(
            SummariesManagerClusterWorkoutDataPort(context), engine.clusterLock, sDb
        )
        ClusterWorkoutDataPortRegistry.setTestOverride(instrumented)

        val anchorLockHeld = AtomicBoolean(false)
        val anchorTxActive = AtomicBoolean(false)
        val seededAnchors = AtomicInteger(0)
        val mockKnown = mockk<KnownLocationsRepository>(relaxed = true)
        every { mockKnown.getMyLocation(any<LatLng>()) } returns null
        every { mockKnown.recordWorkoutStart(any(), any()) } answers {
            if (Thread.holdsLock(engine.clusterLock)) anchorLockHeld.set(true)
            if (sDb.inTransaction() || rDb.inTransaction() || cDb.inTransaction()) anchorTxActive.set(true)
            seededAnchors.incrementAndGet()
        }
        KnownLocationsRepository.resetForTesting(mockKnown)

        val progressViolation = AtomicBoolean(false)
        val concurrentReadOk = AtomicBoolean(false)
        val listener = object : ClusterMigrationListener {
            override fun onPhase1Progress(current: Int, total: Int) {
                if (Thread.holdsLock(engine.clusterLock) || sDb.inTransaction()) progressViolation.set(true)
            }

            override fun onPhase2Progress(current: Int, total: Int) {
                if (Thread.holdsLock(engine.clusterLock) || sDb.inTransaction()) progressViolation.set(true)
                if (current == 15) {
                    val latch = CountDownLatch(1)
                    Thread {
                        sDb.rawQuery("SELECT COUNT(*) FROM ${WorkoutSummaries.TABLE}", null).use { c ->
                            if (c.moveToFirst() && c.getInt(0) == 32) concurrentReadOk.set(true)
                        }
                        latch.countDown()
                    }.start()
                    assertTrue("Concurrent WorkoutSummaries read must not starve", latch.await(3, TimeUnit.SECONDS))
                }
            }
        }

        engine.migrateHistory(context, listener)

        assertTrue("32 workouts at batchSize=15 must commit >= 3 short transactions, got ${instrumented.txCount.get()}", instrumented.txCount.get() >= 3)
        assertTrue(
            "Each batch transaction must update <= 15 workouts: ${instrumented.txBatchWriteCounts}",
            instrumented.txBatchWriteCounts.all { it <= WorkoutClusterHistoryMigrator.MIGRATION_BATCH_SIZE }
        )
        assertFalse("Must NOT hold clusterLock during read/decode/scoring", instrumented.lockViolation.get())
        assertFalse("Must NOT hold WorkoutSummaries tx during read/decode/scoring", instrumented.txViolation.get())
        assertFalse("Must NOT hold clusterLock/tx during listener callbacks", progressViolation.get())
        assertTrue("Concurrent reader must succeed cleanly between batches", concurrentReadOk.get())
        assertFalse("ensureStartingLocationAnchor must run outside clusterLock", anchorLockHeld.get())
        assertFalse("ensureStartingLocationAnchor must run outside transactions", anchorTxActive.get())
        assertEquals("Exactly 3 distinct clusters must be created", 3, clusterMgr.getAllClusters().size)
        assertTrue("Anchors must be seeded post-commit", seededAnchors.get() >= 3)
        val validIds = clusterMgr.getAllClusters().map { it.id }.toSet()
        for (i in 1L..32L) {
            assertTrue("Workout $i must have valid clusterId", queryWorkoutClusterId(i) in validIds)
        }
    }

    @Test
    @Tst("TST-STB-062.1")
    fun recalculateHistory_plansOutsideTransactionsPreservesSequentialNamingAndSurvivesPhase2Crash() {
        val preExisting1 = clusterMgr.insertCluster(
            WorkoutCluster(
                name = "Existing A", probableSportId = 1L,
                startLat = loopAStart.latitude, startLng = loopAStart.longitude,
                endLat = loopAStart.latitude, endLng = loopAStart.longitude,
                maxDispLat = loopAApex.latitude, maxDispLng = loopAApex.longitude,
                refDistance = 10_000.0, hitCount = 2, bSportType = BSportType.BIKE
            )
        )
        val preExisting2 = clusterMgr.insertCluster(
            WorkoutCluster(
                name = "Existing B", probableSportId = 1L,
                startLat = loopBStart.latitude, startLng = loopBStart.longitude,
                endLat = loopBStart.latitude, endLng = loopBStart.longitude,
                maxDispLat = loopBApex.latitude, maxDispLng = loopBApex.longitude,
                refDistance = 10_000.0, hitCount = 2, bSportType = BSportType.BIKE
            )
        )
        for (i in 1L..20L) {
            val isLoopA = i % 2L == 1L
            insertGpsWorkout(
                id = i,
                start = if (isLoopA) loopAStart else loopBStart,
                apex = if (isLoopA) loopAApex else loopBApex,
                clusterId = if (isLoopA) preExisting1 else preExisting2,
                workoutName = null
            )
        }

        val engine = WorkoutClusterEngine.getInstance(context)
        val crashingListener = object : ClusterMigrationListener {
            override fun onPhase1Progress(current: Int, total: Int) = Unit
            override fun onPhase2Progress(current: Int, total: Int) {
                if (current >= 10) throw IllegalStateException("phase2_boom")
            }
        }
        val crashResult = runCatching { engine.recalculateHistory(context, crashingListener) }
        assertTrue(crashResult.isFailure)
        assertEquals(
            "Phase 2 crash during recalculateHistory must NOT wipe pre-existing clusters",
            setOf(preExisting1, preExisting2),
            clusterMgr.getAllClusters().map { it.id }.toSet()
        )

        val instrumented = InstrumentedBatchedPort(
            SummariesManagerClusterWorkoutDataPort(context), engine.clusterLock, sDb
        )
        ClusterWorkoutDataPortRegistry.setTestOverride(instrumented)
        engine.recalculateHistory(context)

        assertTrue("20 workouts must commit in >= 2 bounded transactions", instrumented.txCount.get() >= 2)
        assertFalse(instrumented.lockViolation.get())
        assertFalse(instrumented.txViolation.get())
        val rebuilt = clusterMgr.getAllClusters()
        assertEquals(2, rebuilt.size)
        assertTrue(
            "Each rebuilt cluster must have hitCount == 10, got ${rebuilt.map { it.id to it.hitCount }}",
            rebuilt.all { it.hitCount == 10 }
        )
        assertTrue("Each rebuilt cluster must populate previewPaths", rebuilt.all { it.previewPaths.isNotEmpty() })
        assertTrue("Sequential workout naming (#2..#10) must be preserved", queryWorkoutName(19L).endsWith("#10"))
    }

    @Test
    @Tst("TST-STB-062.2")
    fun migrateHistory_skipsValidlyClusteredWorkoutsResumesAfterInterruptionPreservesRenamesAndHealsOrphans() {
        val c1 = clusterMgr.insertCluster(
            WorkoutCluster(
                name = "Saved Home Loop", probableSportId = 1L,
                startLat = loopAStart.latitude, startLng = loopAStart.longitude,
                endLat = loopAStart.latitude, endLng = loopAStart.longitude,
                maxDispLat = loopAApex.latitude, maxDispLng = loopAApex.longitude,
                refDistance = 10_000.0, hitCount = 10, bSportType = BSportType.BIKE
            )
        )
        for (i in 1L..10L) {
            insertGpsWorkout(i, loopAStart, loopAApex, clusterId = c1, workoutName = "Saved Home Loop")
        }
        for (i in 11L..15L) {
            insertGpsWorkout(i, loopAStart, loopAApex, clusterId = -1L, workoutName = null)
        }
        for (i in 16L..20L) {
            insertGpsWorkout(i, loopBStart, loopBApex, clusterId = -1L, workoutName = "River Loop")
        }

        val engine = WorkoutClusterEngine.getInstance(context)
        val renamedOnce = AtomicBoolean(false)
        val instrumented = InstrumentedBatchedPort(
            delegate = SummariesManagerClusterWorkoutDataPort(context),
            clusterLock = engine.clusterLock,
            sDb = sDb,
            onBeforeExtremaBatch = {
                if (renamedOnce.compareAndSet(false, true)) {
                    val live = clusterMgr.getClusterById(c1)!!
                    clusterMgr.updateCluster(live.copy(name = "Renamed Concurrently"))
                }
            }
        )
        ClusterWorkoutDataPortRegistry.setTestOverride(instrumented)

        engine.migrateHistory(context)

        val decodedPreClustered = instrumented.extremaRequestedIds.filter { it in 1L..10L }
        assertTrue(
            "Already-clustered workouts 1..10 must NOT load extrema or decode polylines: $decodedPreClustered",
            decodedPreClustered.isEmpty()
        )
        assertTrue(
            "Unclustered workouts 11..20 must be loaded in extrema batches",
            instrumented.extremaRequestedIds.containsAll((11L..20L).toList())
        )
        val touchedPreClustered = instrumented.updatedWorkoutIds.filter { it in 1L..10L }
        assertTrue("Already-clustered workouts 1..10 must NOT be updated: $touchedPreClustered", touchedPreClustered.isEmpty())
        assertEquals(
            "Concurrent cluster rename before commit must be preserved (Guardrail 2)",
            "Renamed Concurrently",
            clusterMgr.getClusterById(c1)?.name
        )
        assertEquals("Resumed migration must yield exactly 2 clusters without duplicates", 2, clusterMgr.getAllClusters().size)
        for (i in 11L..15L) {
            assertEquals("Unclustered Loop A workout $i must join existing cluster c1", c1, queryWorkoutClusterId(i))
        }
        val c2 = queryWorkoutClusterId(16L)
        assertTrue(c2 > 0L && c2 != c1)

        // Already-migrated DB + indoor/short workouts -> 0 write transactions
        insertIndoorWorkout(21L, distance = 8_000.0)
        insertIndoorWorkout(22L, distance = 5_000.0)
        insertGpsWorkout(23L, loopCStart, loopCApex, distance = 50.0, clusterId = -1L)
        val noOpPort = InstrumentedBatchedPort(SummariesManagerClusterWorkoutDataPort(context), engine.clusterLock, sDb)
        ClusterWorkoutDataPortRegistry.setTestOverride(noOpPort)
        engine.migrateHistory(context)
        assertEquals("Already-migrated DB (+ indoor/short) must open 0 write transactions", 0, noOpPort.txCount.get())

        // Orphaned clusterId (9999L absent from RouteClusters.db) -> self-heals
        sDb.execSQL("UPDATE ${WorkoutSummaries.TABLE} SET ${WorkoutSummaries.CLUSTER_ID} = 9999 WHERE _id = 1")
        engine.migrateHistory(context)
        assertEquals("Orphaned clusterId must be healed back to valid cluster c1", c1, queryWorkoutClusterId(1L))
    }

    @Test
    @Tst("TST-STB-062.3")
    fun startupShortCircuitGuard_skipsMigratedDbRunsPendingAndPreservesFlagOnFailure() {
        val engine = WorkoutClusterEngine.getInstance(context)
        val app = TestableMigrationApp(context)

        // Empty DB -> no pending migration, short-circuits and marks pref true
        assertFalse(engine.hasPendingHistoryMigration(context))
        assertFalse(app.runMigrationIfPending())
        assertTrue(prefs.getBoolean("migration_workout_clusters_v2", false))

        // Already-migrated DB + indoor + short workout -> hasPendingHistoryMigration == false & short-circuits
        prefs.edit().putBoolean("migration_workout_clusters_v2", false).commit()
        val c1 = clusterMgr.insertCluster(
            WorkoutCluster(
                name = "Migrated Loop", probableSportId = 1L,
                startLat = loopAStart.latitude, startLng = loopAStart.longitude,
                endLat = loopAStart.latitude, endLng = loopAStart.longitude,
                maxDispLat = loopAApex.latitude, maxDispLng = loopAApex.longitude,
                refDistance = 10_000.0, hitCount = 1, bSportType = BSportType.BIKE
            )
        )
        insertGpsWorkout(1L, loopAStart, loopAApex, clusterId = c1)
        insertIndoorWorkout(2L, distance = 12_000.0)
        insertGpsWorkout(3L, loopBStart, loopBApex, distance = 60.0, clusterId = -1L)
        assertFalse("Migrated DB with indoor/short workouts must report no pending migration", engine.hasPendingHistoryMigration(context))

        val noWritePort = InstrumentedBatchedPort(SummariesManagerClusterWorkoutDataPort(context), engine.clusterLock, sDb)
        ClusterWorkoutDataPortRegistry.setTestOverride(noWritePort)
        assertFalse(app.runMigrationIfPending())
        assertEquals(0, noWritePort.txCount.get())
        assertTrue(prefs.getBoolean("migration_workout_clusters_v2", false))

        // Unclustered valid route -> pending == true
        val routeId = routesMgr.insertRoute(
            RouteSummary(
                id = 0L, externalId = "r1", name = "Unclustered Route", description = "",
                isSelected = false, distance = 9_000.0, elevationGain = 50.0,
                bSportType = BSportType.BIKE, source = RouteSource.LOCAL_GPX, clusterId = -1L
            ),
            listOf(PathPoint(0.0, loopCStart, 500.0), PathPoint(9_000.0, loopCApex, 520.0))
        )
        assertTrue(routeId > 0L)
        assertTrue(engine.hasPendingHistoryMigration(context))

        // Failure during migration leaves pref false so next launch resumes cleanly
        prefs.edit().putBoolean("migration_workout_clusters_v2", false).commit()
        val failingPort = mockk<ClusterWorkoutDataPort>(relaxed = true)
        every { failingPort.forEachWorkoutAscWithProgress(any()) } throws IllegalStateException("transient_db_err")
        ClusterWorkoutDataPortRegistry.setTestOverride(failingPort)
        assertFalse(app.runMigrationIfPending())
        assertFalse("Pref must remain false after migration failure", prefs.getBoolean("migration_workout_clusters_v2", false))

        // Recovery run succeeds and sets pref true
        ClusterWorkoutDataPortRegistry.setTestOverride(null)
        insertGpsWorkout(4L, loopBStart, loopBApex, clusterId = -1L, workoutName = "New Loop")
        assertTrue(engine.hasPendingHistoryMigration(context))
        assertTrue(app.runMigrationIfPending())
        assertTrue(prefs.getBoolean("migration_workout_clusters_v2", false))
        assertTrue(queryWorkoutClusterId(4L) > 0L)

        // Null cSharedPreferences guard returns safely without NPE
        TrainingApplication.setSharedPreferencesForTesting(null)
        assertFalse(app.runMigrationIfPending())
    }

    @Test
    @Tst("TST-STB-062.2")
    fun migrateHistory_concurrentClusterSkipAndClusterDeleteDoNotExplodeDuplicateClusters() {
        val anchorCluster = clusterMgr.insertCluster(
            WorkoutCluster(
                name = "Anchor Loop", probableSportId = 1L,
                startLat = loopCStart.latitude, startLng = loopCStart.longitude,
                endLat = loopCStart.latitude, endLng = loopCStart.longitude,
                maxDispLat = loopCApex.latitude, maxDispLng = loopCApex.longitude,
                refDistance = 10_000.0, hitCount = 1, bSportType = BSportType.BIKE
            )
        )
        val deletedCluster = clusterMgr.insertCluster(
            WorkoutCluster(
                name = "Doomed Loop B", probableSportId = 1L,
                startLat = loopBStart.latitude, startLng = loopBStart.longitude,
                endLat = loopBStart.latitude, endLng = loopBStart.longitude,
                maxDispLat = loopBApex.latitude, maxDispLng = loopBApex.longitude,
                refDistance = 10_000.0, hitCount = 1, bSportType = BSportType.BIKE
            )
        )
        // w1..w4 plan a brand-new temp cluster (-2L) for Loop A; w5..w8 plan matches against deletedCluster (Loop B)
        for (i in 1L..4L) {
            insertGpsWorkout(i, loopAStart, loopAApex, clusterId = -1L, workoutName = "Loop A")
        }
        for (i in 5L..8L) {
            insertGpsWorkout(i, loopBStart, loopBApex, clusterId = -1L, workoutName = "Loop B")
        }

        val engine = WorkoutClusterEngine.getInstance(context)
        val racedOnce = AtomicBoolean(false)
        val basePort = SummariesManagerClusterWorkoutDataPort(context)
        val racingPort = object : BatchedClusterWorkoutDataPort by basePort {
            override fun <T> runInTransaction(block: () -> T): T {
                if (racedOnce.compareAndSet(false, true)) {
                    // Race A: w1 (isMatch=false, targetId=-2L) is concurrently clustered before commit
                    sDb.execSQL(
                        "UPDATE ${WorkoutSummaries.TABLE} SET ${WorkoutSummaries.CLUSTER_ID} = ? WHERE _id = 1",
                        arrayOf(anchorCluster)
                    )
                    // Race B: existing cluster matched by w5..w8 is concurrently deleted before commit
                    clusterMgr.deleteCluster(deletedCluster)
                }
                return basePort.runInTransaction(block)
            }
        }
        ClusterWorkoutDataPortRegistry.setTestOverride(racingPort)

        engine.migrateHistory(context)

        assertEquals("Concurrently clustered w1 must retain anchorCluster", anchorCluster, queryWorkoutClusterId(1L))
        val loopAClusters = (2L..4L).map { queryWorkoutClusterId(it) }.toSet()
        assertEquals(
            "w2..w4 must share 1 single new cluster (no N-way duplicates): $loopAClusters",
            1,
            loopAClusters.size
        )
        val loopBClusters = (5L..8L).map { queryWorkoutClusterId(it) }.toSet()
        assertEquals(
            "w5..w8 after concurrent delete must share 1 single replacement cluster: $loopBClusters",
            1,
            loopBClusters.size
        )
        assertEquals("Total clusters must be 3 (anchor + 1 Loop A + 1 Loop B)", 3, clusterMgr.getAllClusters().size)
    }

    @Test
    @Tst("TST-STB-062.2")
    fun migrateHistory_blankRouteAndWorkoutNamesPreserveExistingClusterName() {
        val existingId = clusterMgr.insertCluster(
            WorkoutCluster(
                name = "Preserved Scenic Loop", probableSportId = 1L,
                startLat = loopAStart.latitude, startLng = loopAStart.longitude,
                endLat = loopAStart.latitude, endLng = loopAStart.longitude,
                maxDispLat = loopAApex.latitude, maxDispLng = loopAApex.longitude,
                refDistance = 10_000.0, hitCount = 3, bSportType = BSportType.BIKE
            )
        )
        routesMgr.insertRoute(
            RouteSummary(
                id = 0L, externalId = "blank_route", name = "   ", description = "",
                isSelected = false, distance = 10_000.0, elevationGain = 50.0,
                bSportType = BSportType.BIKE, source = RouteSource.LOCAL_GPX, clusterId = -1L
            ),
            listOf(
                PathPoint(0.0, loopAStart, 500.0),
                PathPoint(5_000.0, loopAApex, 520.0),
                PathPoint(10_000.0, loopAStart, 500.0)
            )
        )
        insertGpsWorkout(1L, loopAStart, loopAApex, clusterId = -1L, workoutName = "   ")
        insertGpsWorkout(2L, loopAStart, loopAApex, clusterId = -1L, workoutName = " #1")

        WorkoutClusterEngine.getInstance(context).migrateHistory(context)

        assertEquals(
            "Blank route/workout names must NOT wipe existing cluster name",
            "Preserved Scenic Loop",
            clusterMgr.getClusterById(existingId)?.name
        )
        assertEquals(existingId, queryWorkoutClusterId(1L))
        assertEquals(existingId, queryWorkoutClusterId(2L))
    }
}
