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

package com.atrainingtracker.trainingtracker.tracker

import android.app.Application
import android.app.Notification
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Looper
import android.os.StrictMode
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.BANALService.BANALServiceComm
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorData
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.hrv.WorkoutRrRepository
import com.atrainingtracker.trainingtracker.repositories.MultisportLapSamplesRepositoryHelper
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.tracker.model.ResumedWorkoutState
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Robolectric Main-Looper & StrictMode regression suite verifying zero Main-Thread SQLite I/O
 * across `TrackerService` receivers/resume/start/sport callbacks, `mIsResumingState` 1-Hz seeding
 * gating, FIFO `SampleClockSynchronizer.enqueueAfterInit` ordering, and bounded `LIMIT 300`
 * `queryLastFiniteAltitude` scans (`REQ-WKO-044.1`, `TST-WKO-044.1`, `ATT-9943`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TrackerServiceMainThreadSqlOffloadTest {

    private lateinit var appContext: Application
    private lateinit var bgExecutor: ExecutorService
    private val mainThreadSqlViolations = CopyOnWriteArrayList<String>()

    private fun recordSqlCall(op: String) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            mainThreadSqlViolations.add(op)
        }
    }

    private inner class OffloadTestableTrackerService(
        private val repo: WorkoutRepository,
        private val sportRepo: SportTypesRepository,
        private val rrRepo: WorkoutRrRepository
    ) : TrackerService() {
        val createNewLapThreads = CopyOnWriteArrayList<String>()

        init {
            attachBaseContext(appContext)
            WorkoutRepository.resetForTesting(repo)
            SportTypesRepository.resetForTesting(sportRepo)
            WorkoutRrRepository.resetForTesting(rrRepo)
        }

        override fun hasLocationPermission(): Boolean = true
        override fun hasBackgroundLocationPermission(): Boolean = true
        override fun performStartForeground(id: Int, notification: Notification?, foregroundServiceType: Int) {}
        override fun performStopSelf() {}
        override fun performSuperOnDestroy() {}
        override fun sendBroadcast(intent: Intent?) {}
        override fun unregisterReceiver(receiver: BroadcastReceiver?) {}
        override fun unbindService(conn: ServiceConnection) {}
        override fun bindService(service: Intent, conn: ServiceConnection, flags: Int): Boolean = true
        override fun endWorkout() {}

        override fun createNewLap() {
            createNewLapThreads.add(Thread.currentThread().name)
        }

        fun invokeUserSelectedSportChanged() {
            val m = TrackerService::class.java.getDeclaredMethod("onUserSelectedSportTypeChanged")
            m.isAccessible = true
            m.invoke(this)
        }

        fun setBanalComm(comm: BANALServiceComm?) {
            val f = TrackerService::class.java.getDeclaredField("mBanalService")
            f.isAccessible = true
            f.set(this, comm)
        }

        fun setLiveSessionForTest(session: LiveWorkoutSession?) {
            val f = TrackerService::class.java.getDeclaredField("mLiveSession")
            f.isAccessible = true
            f.set(this, session)
        }

        fun setTableInitFutureForTest(future: CompletableFuture<Void>) {
            val f = TrackerService::class.java.getDeclaredField("mTableInitializationFuture")
            f.isAccessible = true
            f.set(this, future)
        }

        fun getBanalConnection(): ServiceConnection {
            val f = TrackerService::class.java.getDeclaredField("mBanalConnection")
            f.isAccessible = true
            return f.get(this) as ServiceConnection
        }

        fun setCreateNewLapOnConnect(flag: Boolean) {
            val f = TrackerService::class.java.getDeclaredField("mCreateNewLapWhenConnectedToBanalService")
            f.isAccessible = true
            f.setBoolean(this, flag)
        }

        fun setResumingStateForTest(flag: Boolean) {
            val f = TrackerService::class.java.getDeclaredField("mIsResumingState")
            f.isAccessible = true
            f.setBoolean(this, flag)
        }

        fun setWorkoutIdForTest(id: Long) {
            val f = TrackerService::class.java.getDeclaredField("mWorkoutID")
            f.isAccessible = true
            f.setLong(this, id)
        }
    }

    @Before
    fun setUp() {
        TrackerService.resetFgsStartStateForTesting()
        appContext = ApplicationProvider.getApplicationContext()
        bgExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "test-db-worker") }
        mainThreadSqlViolations.clear()
        WorkoutRepository.resetForTesting()
        SportTypesRepository.resetForTesting(null)
        WorkoutRrRepository.resetForTesting(null)
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        WorkoutSamplesDatabaseManager.resetForTesting(null)
    }

    @After
    fun tearDown() {
        TrackerService.resetFgsStartStateForTesting()
        bgExecutor.shutdownNow()
        unmockkAll()
        WorkoutRepository.resetForTesting()
        SportTypesRepository.resetForTesting(null)
        WorkoutRrRepository.resetForTesting(null)
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.LAX)
    }

    private fun awaitDbExecutor() {
        val latch = CountDownLatch(1)
        bgExecutor.execute { latch.countDown() }
        assertTrue("mDbExecutor did not drain within 5 s", latch.await(5, TimeUnit.SECONDS))
    }

    @Test
    @Tst("TST-WKO-044.1")
    fun testReceiversAndSportAndResumeCallbacks_performZeroMainThreadSqliteIo_TST_WKO_044_1() {
        val mockRepo = mockk<WorkoutRepository>(relaxed = true)
        val mockSportRepo = mockk<SportTypesRepository>(relaxed = true)
        val mockRrRepo = mockk<WorkoutRrRepository>(relaxed = true)
        val mockDiscovery = mockk<EquipmentAndSportTypeDiscoveryManager>(relaxed = true)
        mockkObject(EquipmentAndSportTypeDiscoveryManager.Companion)
        every { EquipmentAndSportTypeDiscoveryManager.getInstance(any()) } returns mockDiscovery
        every { mockDiscovery.resolveSportType(any(), any(), any()) } answers {
            recordSqlCall("resolveSportType(3)")
            2L
        }
        every { mockDiscovery.resolveSportType(any(), any()) } answers {
            recordSqlCall("resolveSportType(2)")
            2L
        }
        every { mockSportRepo.getBSportType(any()) } answers {
            recordSqlCall("getBSportType")
            BSportType.BIKE
        }
        every { mockSportRepo.isIndoorSportType(any()) } answers {
            recordSqlCall("isIndoorSportType")
            false
        }
        every { mockRrRepo.getMaxBeatIndexBlocking(any()) } answers {
            recordSqlCall("getMaxBeatIndexBlocking")
            7
        }
        every { mockRepo.getResumedWorkoutState() } answers {
            recordSqlCall("getResumedWorkoutState")
            ResumedWorkoutState("2026-11-30_100000", 55L, 600, 580, 120, 2, 4200.0)
        }
        every { mockRepo.saveLap(any(), any(), any(), any(), any(), any(), any(), any()) } answers {
            recordSqlCall("saveLap")
        }
        every { mockRepo.updateWorkoutSportAndGcData(any(), any(), any(), any()) } answers {
            recordSqlCall("updateWorkoutSportAndGcData")
        }
        every { mockRepo.updateWorkoutSport(any(), any(), any(), any()) } answers {
            recordSqlCall("updateWorkoutSport")
        }

        val service = OffloadTestableTrackerService(mockRepo, mockSportRepo, mockRrRepo)
        TrackerService::class.java.getDeclaredField("mDbExecutor").apply {
            isAccessible = true
            set(service, bgExecutor)
        }
        val mockBanal = mockk<BANALServiceComm>(relaxed = true)
        every { mockBanal.getBSportType() } returns BSportType.BIKE
        every { mockBanal.getUserSelectedBSportType() } returns null
        every { mockBanal.getGCDataString() } returns "gc"
        every { mockBanal.getDatabaseIdsOfActiveRemoteDevices() } returns emptyList()
        service.setBanalComm(mockBanal)
        service.setWorkoutIdForTest(55L)

        // 1. Live-reuse path in applyResumedState() (RESUME_BY_USER early-return) must offload RR/sport to mDbExecutor
        val liveSession = LiveWorkoutSession(55L, TrackerService.IMPORTANT_SENSOR_TYPES)
        service.setLiveSessionForTest(liveSession)
        val liveReuseFuture = CompletableFuture<Void>()
        service.setTableInitFutureForTest(liveReuseFuture)
        service.applyResumedState(
            ResumedWorkoutState("2026-11-30_100000", 55L, 600, 580, 120, 2, 4200.0)
        )
        assertTrue("live-reuse future must complete on mDbExecutor", liveReuseFuture.get(5, TimeUnit.SECONDS) == null)
        verify(atLeast = 1) { mockRrRepo.getMaxBeatIndexBlocking(55L) }

        // 2. Cold-rehydrate path via recreateValuesWhenResuming()
        service.setLiveSessionForTest(null)
        service.recreateValuesWhenResuming()
        service.tableInitializationFuture.get(5, TimeUnit.SECONDS)
        awaitDbExecutor()
        verify(atLeast = 1) { mockRepo.getResumedWorkoutState() }

        // 3. mLapSummaryReceiver on Main Looper
        val lapIntent = Intent(BANALService.LAP_SUMMARY)
            .putExtra(BANALService.IS_PAUSE, false)
            .putExtra(BANALService.PREV_LAP_NR, 2)
            .putExtra(BANALService.PREV_LAP_TIME_S, 120)
            .putExtra(BANALService.PREV_LAP_DISTANCE_m, 600.0)
            .putExtra(BANALService.PREV_LAP_SPEED_mps, 5.0)
        service.mLapSummaryReceiver.onReceive(appContext, lapIntent)

        // 4. onSearchingFinished & onUserSelectedSportTypeChanged on Main Looper
        service.onSearchingFinished()
        service.invokeUserSelectedSportChanged()

        // 5. onServiceConnected deferred createNewLap must execute off Main Thread via enqueueAfterInit
        service.setCreateNewLapOnConnect(true)
        service.getBanalConnection().onServiceConnected(ComponentName("pkg", "cls"), mockBanal)

        service.tableInitializationFuture.get(5, TimeUnit.SECONDS)
        awaitDbExecutor()

        assertEquals(
            "Expected zero SQLite calls on Main Looper, got: $mainThreadSqlViolations",
            emptyList<String>(),
            mainThreadSqlViolations.toList()
        )
        assertTrue(
            "Deferred createNewLap must run on mDbExecutor thread, got: ${service.createNewLapThreads}",
            service.createNewLapThreads.isNotEmpty() && service.createNewLapThreads.all { it == "test-db-worker" }
        )
        verify(atLeast = 1) { mockRepo.saveLap(55L, 2L, any(), 120, 600.0, 5.0, null, null) }
        verify(atLeast = 1) { mockRepo.updateWorkoutSportAndGcData(55L, 2L, BSportType.BIKE, "gc") }
        verify(atLeast = 1) { mockRepo.updateWorkoutSport(55L, 2L, BSportType.BIKE, false) }
    }

    @Test
    @Tst("TST-WKO-044.1")
    fun testIsResumingStateGate_blocksUnseededOneHzTicksUntilSeedingFinishes_TST_WKO_044_1() {
        val mockRepo = mockk<WorkoutRepository>(relaxed = true)
        val mockSportRepo = mockk<SportTypesRepository>(relaxed = true)
        val mockRrRepo = mockk<WorkoutRrRepository>(relaxed = true)
        val service = OffloadTestableTrackerService(mockRepo, mockSportRepo, mockRrRepo)
        TrackerService::class.java.getDeclaredField("mDbExecutor").apply {
            isAccessible = true
            set(service, bgExecutor)
        }
        val mockBanal = mockk<BANALServiceComm>(relaxed = true)
        val sensorReads = AtomicInteger(0)
        every { mockBanal.getBestSensorData(any()) } answers {
            sensorReads.incrementAndGet()
            SensorData<Number>(SensorType.TIME_TOTAL, 0, "0", null)
        }
        service.setBanalComm(mockBanal)

        // While mIsResumingState is true, 1-Hz tick must skip completely before reading 0-valued accumulators
        service.setResumingStateForTest(true)
        service.sampleAndWriteToDb(mockBanal)
        assertEquals("Unseeded 1-Hz tick must be gated while mIsResumingState=true", 0, sensorReads.get())
    }

    @Test
    @Tst("TST-WKO-044.1")
    fun testQueryLastFiniteAltitude_boundsScanTo300RowsAndSkipsNonFiniteTail_TST_WKO_044_1() {
        val samplesMgr = WorkoutSamplesDatabaseManager.getInstance(appContext)
        val baseFile = "2026-11-30_alt_bound"
        samplesMgr.createNewTable(baseFile, listOf(SensorType.ALTITUDE))
        val table = WorkoutSamplesDatabaseManager.getTableName(baseFile)
        val db = samplesMgr.database

        // Row 1 has altitude 412.5, followed by 350 NULL rows -> outside 300-row tail window (no full scan!)
        db.beginTransaction()
        try {
            db.execSQL("INSERT INTO $table (${SensorType.ALTITUDE.name}) VALUES (?)", arrayOf<Any>(412.5))
            repeat(350) {
                db.execSQL("INSERT INTO $table (${SensorType.ALTITUDE.name}) VALUES (NULL)")
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        val outOfWindow = MultisportLapSamplesRepositoryHelper.queryLastFiniteAltitude(samplesMgr, baseFile)
        assertTrue("Altitude older than 300 NULL rows must not force a full-table scan", outOfWindow.isNaN())

        // Insert valid finite 523.75 followed by NaN/NULL within last 300 rows -> must return 523.75
        db.execSQL("INSERT INTO $table (${SensorType.ALTITUDE.name}) VALUES (?)", arrayOf<Any>(523.75))
        db.execSQL("INSERT INTO $table (${SensorType.ALTITUDE.name}) VALUES (?)", arrayOf<Any>(Double.NaN))
        db.execSQL("INSERT INTO $table (${SensorType.ALTITUDE.name}) VALUES (NULL)")
        val inWindow = MultisportLapSamplesRepositoryHelper.queryLastFiniteAltitude(samplesMgr, baseFile)
        assertEquals(523.75, inWindow, 1e-6)
        assertFalse(inWindow.isNaN())
    }

    @Test
    @Tst("TST-WKO-044.1")
    fun testOnStartCommand_offloadsSqliteAndPreservesExplicitExtraIndoorOverride_TST_WKO_044_1() {
        val mockRepo = mockk<WorkoutRepository>(relaxed = true)
        val mockSportRepo = mockk<SportTypesRepository>(relaxed = true)
        val mockRrRepo = mockk<WorkoutRrRepository>(relaxed = true)
        val mockDiscovery = mockk<EquipmentAndSportTypeDiscoveryManager>(relaxed = true)
        mockkObject(EquipmentAndSportTypeDiscoveryManager.Companion)
        every { EquipmentAndSportTypeDiscoveryManager.getInstance(any()) } returns mockDiscovery
        every { mockDiscovery.resolveSportType(any(), any(), any()) } answers {
            recordSqlCall("resolveSportType(3)")
            2L
        }
        every { mockDiscovery.resolveSportType(any(), any()) } answers {
            recordSqlCall("resolveSportType(2)")
            2L
        }
        every { mockSportRepo.getBSportType(any()) } answers {
            recordSqlCall("getBSportType")
            BSportType.BIKE
        }
        every { mockSportRepo.isIndoorSportType(any()) } answers {
            recordSqlCall("isIndoorSportType")
            false
        }
        every { mockRepo.createNewTrackedWorkout(any(), any(), any(), any()) } answers {
            recordSqlCall("createNewTrackedWorkout")
            777L
        }
        every { mockRepo.createSamplesTable(any(), any()) } answers {
            recordSqlCall("createSamplesTable")
        }

        val service = OffloadTestableTrackerService(mockRepo, mockSportRepo, mockRrRepo)
        TrackerService::class.java.getDeclaredField("mDbExecutor").apply {
            isAccessible = true
            set(service, bgExecutor)
        }
        val indoorModesSet = CopyOnWriteArrayList<Boolean>()
        val mockBanal = mockk<BANALServiceComm>(relaxed = true)
        every { mockBanal.getBSportType() } returns BSportType.BIKE
        every { mockBanal.getBestSensorData(any()) } returns null
        every { mockBanal.setIndoorMode(any()) } answers {
            indoorModesSet.add(firstArg())
        }
        service.setBanalComm(mockBanal)

        val startIntent = Intent(appContext, TrackerService::class.java).apply {
            putExtra(TrackerService.START_TYPE, TrackerService.StartType.START_NORMAL.name)
            putExtra(TrackerService.EXTRA_INDOOR, true)
        }
        service.onStartCommand(startIntent, 0, 1)
        service.tableInitializationFuture.get(5, TimeUnit.SECONDS)
        // Re-firing onServiceConnected must also preserve explicit EXTRA_INDOOR=true without DB clobber
        service.getBanalConnection().onServiceConnected(ComponentName("pkg", "cls"), mockBanal)
        awaitDbExecutor()

        assertEquals("Zero SQLite calls on Main Looper during onStartCommand", emptyList<String>(), mainThreadSqlViolations.toList())
        assertTrue("Explicit EXTRA_INDOOR=true must be applied and never clobbered to false: $indoorModesSet", indoorModesSet.isNotEmpty() && indoorModesSet.all { it })
        verify(atLeast = 1) { mockRepo.createNewTrackedWorkout(any(), any(), BSportType.BIKE, true) }
    }

    @Test
    @Tst("TST-WKO-044.1")
    fun testApplyResumedState_liveReuseExecutorRejectionCompletesFutureExceptionally_TST_WKO_044_1() {
        val mockRepo = mockk<WorkoutRepository>(relaxed = true)
        val mockSportRepo = mockk<SportTypesRepository>(relaxed = true)
        val mockRrRepo = mockk<WorkoutRrRepository>(relaxed = true)
        val service = OffloadTestableTrackerService(mockRepo, mockSportRepo, mockRrRepo)
        val rejectingExec = mockk<ExecutorService>(relaxed = true)
        every { rejectingExec.isShutdown } returns false
        every { rejectingExec.execute(any()) } throws java.util.concurrent.RejectedExecutionException("concurrent shutdown")
        TrackerService::class.java.getDeclaredField("mDbExecutor").apply {
            isAccessible = true
            set(service, rejectingExec)
        }
        service.setWorkoutIdForTest(55L)
        service.setLiveSessionForTest(LiveWorkoutSession(55L, TrackerService.IMPORTANT_SENSOR_TYPES))
        val pendingFuture = CompletableFuture<Void>()
        service.setTableInitFutureForTest(pendingFuture)
        service.setResumingStateForTest(true)

        service.applyResumedState(
            ResumedWorkoutState("2026-11-30_100000", 55L, 600, 580, 120, 2, 4200.0)
        )

        assertTrue(
            "Rejected live-reuse resume must complete mTableInitializationFuture exceptionally rather than hanging",
            pendingFuture.isCompletedExceptionally
        )
        val resumingField = TrackerService::class.java.getDeclaredField("mIsResumingState").apply { isAccessible = true }
        assertFalse("mIsResumingState must clear on live-reuse rejection", resumingField.getBoolean(service))
    }

    @Test
    @Tst("TST-FIL-031.6")
    fun testColdStartSportEstablished_preservesExplicitIndoorOverrideAndSyncsNormalSportOffMainThread_tstFil031_6() {
        val mockRepo = mockk<WorkoutRepository>(relaxed = true)
        val mockSportRepo = mockk<SportTypesRepository>(relaxed = true)
        val mockRrRepo = mockk<WorkoutRrRepository>(relaxed = true)
        val mockDiscovery = mockk<EquipmentAndSportTypeDiscoveryManager>(relaxed = true)
        mockkObject(EquipmentAndSportTypeDiscoveryManager.Companion)
        every { EquipmentAndSportTypeDiscoveryManager.getInstance(any()) } returns mockDiscovery
        every { mockDiscovery.resolveSportType(any(), any(), any()) } answers {
            recordSqlCall("resolveSportType(3)")
            2L
        }
        every { mockDiscovery.resolveSportType(any(), any()) } answers {
            recordSqlCall("resolveSportType(2)")
            2L
        }
        every { mockSportRepo.getBSportType(2L) } answers {
            recordSqlCall("getBSportType")
            BSportType.BIKE
        }
        every { mockSportRepo.isIndoorSportType(2L) } answers {
            recordSqlCall("isIndoorSportType")
            false
        }
        every { mockRepo.updateWorkoutSport(any(), any(), any(), any()) } answers {
            recordSqlCall("updateWorkoutSport")
        }

        val service = OffloadTestableTrackerService(mockRepo, mockSportRepo, mockRrRepo)
        TrackerService::class.java.getDeclaredField("mDbExecutor").apply {
            isAccessible = true
            set(service, bgExecutor)
        }
        val indoorModesSet = CopyOnWriteArrayList<Boolean>()
        val mockBanal = mockk<BANALServiceComm>(relaxed = true)
        every { mockBanal.getBSportType() } returns BSportType.BIKE
        every { mockBanal.getUserSelectedBSportType() } returns null
        every { mockBanal.getExplicitUserSelectedSportTypeId() } returns 0L
        every { mockBanal.getDatabaseIdsOfActiveRemoteDevices() } returns emptyList()
        every { mockBanal.isUserSportLocked() } returns false
        every { mockBanal.setIndoorMode(any()) } answers {
            indoorModesSet.add(firstArg())
        }
        service.setBanalComm(mockBanal)
        service.setWorkoutIdForTest(55L)
        service.setTableInitFutureForTest(CompletableFuture.completedFuture(null))

        val explicitIndoorField = TrackerService::class.java.getDeclaredField("mExplicitIndoorOverride").apply {
            isAccessible = true
        }

        // 1. Explicit indoor override active (EXTRA_INDOOR = true) -> preserve indoor mode & TRAINER column (isTrainer = null)
        explicitIndoorField.set(service, true)
        service.mColdStartSportEstablishedReceiver.onReceive(
            appContext,
            Intent(BANALService.COLD_START_SPORT_ESTABLISHED_INTENT)
        )
        awaitDbExecutor()

        assertEquals(emptyList<String>(), mainThreadSqlViolations.toList())
        assertTrue("Cold-start sync must NOT clobber explicit indoor mode: $indoorModesSet", indoorModesSet.isEmpty())
        verify(exactly = 1) { mockRepo.updateWorkoutSport(55L, 2L, BSportType.BIKE, null) }

        // 2. Normal Auto-sport without explicit override -> resolves sport indoor flag & updates TRAINER = false
        io.mockk.clearMocks(mockRepo, mockBanal, answers = false, recordedCalls = true)
        explicitIndoorField.set(service, null)
        service.mColdStartSportEstablishedReceiver.onReceive(
            appContext,
            Intent(BANALService.COLD_START_SPORT_ESTABLISHED_INTENT)
        )
        awaitDbExecutor()

        assertEquals(emptyList<String>(), mainThreadSqlViolations.toList())
        assertEquals(listOf(false), indoorModesSet.toList())
        verify(exactly = 1) { mockRepo.updateWorkoutSport(55L, 2L, BSportType.BIKE, false) }

        // 3. Tier 1 user sport lock active -> cold-start receiver must skip DB updates
        io.mockk.clearMocks(mockRepo, answers = false, recordedCalls = true)
        every { mockBanal.isUserSportLocked() } returns true
        service.mColdStartSportEstablishedReceiver.onReceive(
            appContext,
            Intent(BANALService.COLD_START_SPORT_ESTABLISHED_INTENT)
        )
        awaitDbExecutor()

        verify(exactly = 0) { mockRepo.updateWorkoutSport(any(), any(), any(), any()) }
    }
}
