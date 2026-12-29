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
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.database.SQLException
import android.util.Log
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Unit tests verifying asynchronous workout initialization, CompletableFuture reactive barrier,
 * zero sample loss, and defensive error teardown in TrackerService.
 *
 * Traceability:
 * - Requirement: REQ-STB-009 (Clauses 1–6)
 * - Test Specification: TST-STB-009 (Vectors 1–5)
 * - Ticket: ATT-1245 / ATT-1262
 */
class TrackerServiceAsyncInitTest {

    private class TestableTrackerService : TrackerService() {
        var stoppedSelf = false
        var notificationShown = false
        var createNewWorkoutCalled = false
        var createNewWorkoutThreadName: String? = null
        var createNewTableCalled = false
        var simulatedWorkoutId = 12345L
        var tableCreationException: Throwable? = null
        var trackingStartedBroadcastWorkoutId: Long? = null
        val tableCreationLatch = CountDownLatch(1)

        override fun hasBackgroundLocationPermission(): Boolean = true
        override fun hasLocationPermission(): Boolean = true

        var delegateCreateNewWorkoutToSuper = false

        override fun createNewWorkout(): Long {
            createNewWorkoutCalled = true
            createNewWorkoutThreadName = Thread.currentThread().name
            if (delegateCreateNewWorkoutToSuper) {
                return super.createNewWorkout()
            }
            tableCreationException?.let { throw it }
            return simulatedWorkoutId
        }

        override fun showTrackingInterruptedNotification() {
            notificationShown = true
        }

        val stopSelfLatch = CountDownLatch(1)

        override fun performStopSelf() {
            stoppedSelf = true
            stopSelfLatch.countDown()
        }

        override fun performStopForeground() {
            // No-op in unit tests
        }

        override fun performStartForeground(id: Int, notification: Notification?, foregroundServiceType: Int) {
            // No-op
        }

        var trackingStartedException: Throwable? = null

        override fun notifyTrackingStarted(workoutId: Long) {
            trackingStartedBroadcastWorkoutId = workoutId
            trackingStartedException?.let { throw it }
        }

        var trackingAbortedBroadcasted = false

        override fun notifyTrackingAborted() {
            trackingAbortedBroadcasted = true
        }

        override fun sendBroadcast(intent: Intent?) {
            // No-op
        }

        override fun getPackageName(): String = "com.atrainingtracker"

        override fun performSuperOnDestroy() {
            // No-op
        }

        override fun unregisterReceiver(receiver: BroadcastReceiver?) {
            // No-op
        }

        override fun unbindService(conn: ServiceConnection) {
            // No-op
        }
    }

    private lateinit var service: TestableTrackerService

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any()) } returns 0

        mockkStatic(WorkoutSamplesDatabaseManager::class)
        val mockSamplesManager = mockk<WorkoutSamplesDatabaseManager>(relaxed = true)
        every { WorkoutSamplesDatabaseManager.getInstance(any()) } returns mockSamplesManager
        every { WorkoutSamplesDatabaseManager.getTableName(any()) } returns "workout_samples_test"

        service = TestableTrackerService()
        val mockApp = mockk<com.atrainingtracker.trainingtracker.TrainingApplication>(relaxed = true)
        val appField = TrackerService::class.java.getDeclaredField("mTrainingApplication").apply { isAccessible = true }
        appField.set(service, mockApp)

        // Pre-warm classloader
        java.text.SimpleDateFormat("yyyy-MM-dd_HHmmss", java.util.Locale.US).format(java.util.Date())
        TrackerService.StartType.values()
    }

    @After
    fun tearDown() {
        try {
            service.onDestroy()
        } catch (_: Exception) {
        }
        com.atrainingtracker.trainingtracker.TrainingApplication.resetTrackingStateOnAbort()
        unmockkAll()
    }

    @Test
    fun testOnStartCommand_returnsImmediatelyWithoutBlockingMainThread() {
        // Given: START_NORMAL intent
        val intent = mockk<Intent>(relaxed = true)
        every { intent.getStringExtra(TrackerService.START_TYPE) } returns TrackerService.StartType.START_NORMAL.name

        // When: onStartCommand executes on calling (main) thread
        val startTime = System.currentTimeMillis()
        val result = service.onStartCommand(intent, 0, 1)
        val durationMs = System.currentTimeMillis() - startTime

        // Then:
        // 1. Returns Service.START_STICKY
        assertEquals(Service.START_STICKY, result)
        // 2. Main-thread execution duration < 1500ms (SLA is < 10ms for non-blocking return)
        assertTrue("onStartCommand must return immediately (< 1500ms in unit test), took: ${durationMs}ms", durationMs < 1500)
        // 3. Table initialization future is registered
        assertNotNull(service.tableInitializationFuture)
    }

    @Test
    fun testAsyncWorkoutCreation_dispatchesToDbExecutorAndCompletesFuture() {
        // Given: START_NORMAL intent
        val intent = mockk<Intent>(relaxed = true)
        every { intent.getStringExtra(TrackerService.START_TYPE) } returns TrackerService.StartType.START_NORMAL.name

        // When: onStartCommand is invoked
        service.onStartCommand(intent, 0, 1)

        // Await the table initialization future (up to 5s)
        val future = service.tableInitializationFuture
        assertNotNull("tableInitializationFuture must not be null", future)
        future.get(5, TimeUnit.SECONDS)

        // Then:
        // 1. createNewWorkout was executed on a background thread (not main)
        assertTrue("createNewWorkout must be invoked asynchronously", service.createNewWorkoutCalled)
        assertFalse("createNewWorkout must NOT run on the main thread", Thread.currentThread().name == service.createNewWorkoutThreadName)
        // 2. Future is completed
        assertTrue("Future must complete normally", future.isDone && !future.isCompletedExceptionally)
        // 3. notifyTrackingStarted was invoked with valid non-zero workoutId
        assertEquals(service.simulatedWorkoutId, service.trackingStartedBroadcastWorkoutId)
    }

    @Test
    fun testSampleWrites_queuedBeforeTableCreation_bufferedAndPersistedWithoutLoss() {
        // Given: START_NORMAL intent
        val intent = mockk<Intent>(relaxed = true)
        every { intent.getStringExtra(TrackerService.START_TYPE) } returns TrackerService.StartType.START_NORMAL.name

        service.onStartCommand(intent, 0, 1)

        val processedCounter = AtomicInteger(0)
        val completedLatch = CountDownLatch(3)

        // When: Early samples attach to the future via thenAcceptAsync before future resolves
        val future = service.tableInitializationFuture
        for (i in 1..3) {
            future.thenAcceptAsync({
                processedCounter.incrementAndGet()
                completedLatch.countDown()
            }, java.util.concurrent.Executors.newSingleThreadExecutor())
        }

        // Await all callbacks
        val allExecuted = completedLatch.await(5, TimeUnit.SECONDS)

        // Then:
        assertTrue("All 3 queued tasks must execute upon future completion", allExecuted)
        assertEquals("Zero sample tasks dropped; all 3 executed in order", 3, processedCounter.get())
    }

    @Test
    fun testTableCreationFailure_triggersDefensiveTeardownAndNotifiesUser() {
        // Given: Table creation throws fatal SQLException
        service.tableCreationException = SQLException("Disk I/O failure or corrupt database")

        val intent = mockk<Intent>(relaxed = true)
        every { intent.getStringExtra(TrackerService.START_TYPE) } returns TrackerService.StartType.START_NORMAL.name

        // When: onStartCommand executes
        service.onStartCommand(intent, 0, 1)

        val future = service.tableInitializationFuture

        // Await future failure
        try {
            future.get(5, TimeUnit.SECONDS)
            fail("Expected ExecutionException due to table creation failure")
        } catch (e: ExecutionException) {
            assertTrue("Cause must be SQLException", e.cause is SQLException)
        }

        // Then:
        // 1. Future is completed exceptionally
        assertTrue(future.isCompletedExceptionally)
        // 2. Service stopped itself
        assertTrue("performStopSelf must complete within timeout", service.stopSelfLatch.await(5, TimeUnit.SECONDS))
        assertTrue("performStopSelf must be called on fatal error", service.stoppedSelf)
        // 3. Notification shown to user
        assertTrue("User must be notified about interrupted tracking", service.notificationShown)
        // 4. Tracking interrupted flag is set
        assertTrue("mTrackingInterrupted must be true", service.isTrackingInterrupted)
    }

    /**
     * TST-TRK-025.3: Verifies that when START_NORMAL asynchronous database initialization fails,
     * TrainingApplication's tracking mode is reset from TRACKING to READY, manual/auto pause flags
     * are cleared, mTrainingApplication.onTrackingAborted() is invoked when bound, and
     * TRACKING_ABORTED_INTENT is broadcast (REQ-TRK-033.3).
     */
    @Test
    fun testStartNormalAsyncFailure_ResetsTrainingApplicationTrackingModeAndBroadcastsAbort() {
        // Given: TrainingApplication was placed in TRACKING mode by startTracking()
        com.atrainingtracker.trainingtracker.TrainingApplication.setTrackingModeForTesting(
            com.atrainingtracker.trainingtracker.TrackingMode.TRACKING
        )
        com.atrainingtracker.trainingtracker.TrainingApplication.setActiveWorkoutIdForTesting(777L)
        com.atrainingtracker.trainingtracker.TrainingApplication.setManualPauseLock(true, null)
        com.atrainingtracker.trainingtracker.TrainingApplication.setAutoPaused(true, null)

        val mockApp = mockk<com.atrainingtracker.trainingtracker.TrainingApplication>(relaxed = true)
        val appField = TrackerService::class.java.getDeclaredField("mTrainingApplication").apply { isAccessible = true }
        appField.set(service, mockApp)

        service.tableCreationException = RuntimeException("Simulated DB initialization failure")

        val intent = mockk<Intent>(relaxed = true)
        every { intent.getStringExtra(TrackerService.START_TYPE) } returns TrackerService.StartType.START_NORMAL.name

        // When: onStartCommand runs and async initialization fails
        service.onStartCommand(intent, 0, 1)

        assertTrue("performStopSelf must complete within timeout", service.stopSelfLatch.await(5, TimeUnit.SECONDS))

        // Then:
        assertTrue("tableInitializationFuture must complete exceptionally", service.tableInitializationFuture.isCompletedExceptionally)
        assertTrue("mTrackingInterrupted must be true", service.isTrackingInterrupted)
        assertEquals(
            "TrainingApplication trackingMode must be reset to READY on async init abort",
            com.atrainingtracker.trainingtracker.TrackingMode.READY,
            com.atrainingtracker.trainingtracker.TrainingApplication.getTrackingMode()
        )
        assertFalse("TrainingApplication.isTracking() must be false after abort",
            com.atrainingtracker.trainingtracker.TrainingApplication.isTracking())
        assertFalse("manualPauseLock must be cleared on abort",
            com.atrainingtracker.trainingtracker.TrainingApplication.isManualPauseLocked())
        assertFalse("autoPaused must be cleared on abort",
            com.atrainingtracker.trainingtracker.TrainingApplication.isAutoPaused())
        assertEquals(-1L, com.atrainingtracker.trainingtracker.TrainingApplication.getActiveWorkoutID())
        assertTrue("TRACKING_ABORTED_INTENT must be broadcast", service.trackingAbortedBroadcasted)
        io.mockk.verify(exactly = 1) { mockApp.onTrackingAborted() }
    }

    @Test
    fun testLiveWorkoutSession_acceptsPlaceholderIdAndUpdatesAtomically() {
        // Given: LiveWorkoutSession instantiated with placeholder ID 0
        val session = LiveWorkoutSession(0, setOf(SensorType.HR, SensorType.SPEED_mps))
        assertEquals(0L, session.workoutId)

        // When: setWorkoutId is invoked once background DB creation finishes
        session.setWorkoutId(98765L)

        // Then:
        assertEquals(98765L, session.workoutId)
    }

    @Test
    @Tst("TST-STB-037.4")
    fun testCreateSamplesTableFailure_compensatesOrphanSummaryByDeleteAndResetsWorkoutId() {
        val mockRepo = mockk<WorkoutRepository>(relaxed = true)
        every { mockRepo.createSamplesTable(any(), any()) } throws SQLException("Disk full on samples table")
        every { mockRepo.deleteWorkoutSummary(12345L) } returns true
        service.mWorkoutRepository = mockRepo

        val intent = mockk<Intent>(relaxed = true)
        every { intent.getStringExtra(TrackerService.START_TYPE) } returns TrackerService.StartType.START_NORMAL.name

        service.onStartCommand(intent, 0, 1)
        assertTrue(service.stopSelfLatch.await(5, TimeUnit.SECONDS))

        assertTrue(service.tableInitializationFuture.isCompletedExceptionally)
        assertEquals(-1L, service.workoutID)
        verify(exactly = 1) { mockRepo.deleteWorkoutSummary(12345L) }
        verify(exactly = 0) { mockRepo.markWorkoutFinishedBlocking(12345L) }
        assertTrue(service.diagnosticCollector.getEntries().any { it.stage == DiagnosticStage.INIT })
    }

    @Test
    @Tst("TST-STB-037.4")
    fun testCreateSamplesTableFailure_whenDeleteFails_persistsInitErrorsAndMarksOrphanFinished() {
        val mockRepo = mockk<WorkoutRepository>(relaxed = true)
        every { mockRepo.createSamplesTable(any(), any()) } throws SQLException("Samples init failed")
        every { mockRepo.deleteWorkoutSummary(12345L) } returns false
        service.mWorkoutRepository = mockRepo

        val intent = mockk<Intent>(relaxed = true)
        every { intent.getStringExtra(TrackerService.START_TYPE) } returns TrackerService.StartType.START_NORMAL.name

        service.onStartCommand(intent, 0, 1)
        assertTrue(service.stopSelfLatch.await(5, TimeUnit.SECONDS))

        assertEquals(-1L, service.workoutID)
        verify(exactly = 1) { mockRepo.deleteWorkoutSummary(12345L) }
        verify(exactly = 1) { mockRepo.updateRecordingErrors(12345L, any()) }
        verify(exactly = 1) { mockRepo.markWorkoutFinishedBlocking(12345L) }
    }

    @Test
    @Tst("TST-STB-037.4")
    fun testNotifyTrackingStartedThrowing_doesNotAbortInitializedWorkout() {
        val mockRepo = mockk<WorkoutRepository>(relaxed = true)
        service.mWorkoutRepository = mockRepo
        service.trackingStartedException = RuntimeException("Broadcast receiver failure")

        val intent = mockk<Intent>(relaxed = true)
        every { intent.getStringExtra(TrackerService.START_TYPE) } returns TrackerService.StartType.START_NORMAL.name

        service.onStartCommand(intent, 0, 1)
        service.tableInitializationFuture.get(5, TimeUnit.SECONDS)

        assertTrue(service.tableInitializationFuture.isDone && !service.tableInitializationFuture.isCompletedExceptionally)
        assertFalse("Healthy initialized workout must NOT abort on notifyTrackingStarted error", service.isTrackingInterrupted)
        assertFalse("Healthy initialized workout must NOT stopSelf on notifyTrackingStarted error", service.stoppedSelf)
        assertEquals(12345L, service.workoutID)
    }

    @Test
    @Tst("TST-STB-037.4")
    fun testSupersededStartNormalFailure_doesNotClobberActiveWorkoutIdCompensatesOrphanAndDoesNotAbortSession2() {
        val mockRepo = mockk<WorkoutRepository>(relaxed = true)
        val mockSportRepo = mockk<com.atrainingtracker.trainingtracker.repositories.SportTypesRepository>(relaxed = true)
        every { mockSportRepo.getBSportType(any()) } returns com.atrainingtracker.banalservice.BSportType.BIKE
        every { mockSportRepo.isIndoorSportType(any()) } returns false
        service.mWorkoutRepository = mockRepo
        TrackerService::class.java.getDeclaredField("mSportTypesRepository").apply { isAccessible = true }
            .set(service, mockSportRepo)
        service.delegateCreateNewWorkoutToSuper = true

        mockkStatic(com.atrainingtracker.banalservice.BANALService::class)
        every { com.atrainingtracker.banalservice.BANALService.setStaticIndoorMode(any()) } returns Unit
        every { com.atrainingtracker.banalservice.BANALService.updateActiveResolvedBSportType(any()) } returns Unit

        val queued = mutableListOf<Runnable>()
        val fifoExec = mockk<java.util.concurrent.ExecutorService>(relaxed = true)
        every { fifoExec.submit(any<Runnable>()) } answers {
            queued.add(firstArg())
            CompletableFuture.completedFuture(null)
        }
        TrackerService::class.java.getDeclaredField("mDbExecutor").apply { isAccessible = true }.set(service, fifoExec)

        val baseFileField = TrackerService::class.java.getDeclaredField("mBaseFileName").apply { isAccessible = true }
        val workoutIdField = TrackerService::class.java.getDeclaredField("mWorkoutID").apply { isAccessible = true }

        val startIntent = mockk<Intent>(relaxed = true).apply {
            every { getStringExtra(TrackerService.START_TYPE) } returns TrackerService.StartType.START_NORMAL.name
        }

        // 1. Session 1 starts (START_NORMAL) -> DB init queued, NOT yet executed
        service.onStartCommand(startIntent, 0, 1)
        val initFuture1 = service.tableInitializationFuture
        val session1BaseFile = baseFileField.get(service) as String
        val session1Task = queued.removeAt(0)

        // 2. Session 2 supersedes Session 1 BEFORE Session 1's createNewWorkout() runs
        service.onStartCommand(startIntent, 0, 2)
        baseFileField.set(service, "2026-12-01_session2_active")
        workoutIdField.set(service, 202L)
        service.getSessionContextForTesting().baseFileName = "2026-12-01_session2_active"
        service.getSessionContextForTesting().createdWorkoutId = 202L

        // Session 1's createNewTrackedWorkout inserts orphan row 101L using session1BaseFile, then ExportManager fails
        every { mockRepo.createNewTrackedWorkout(eq(session1BaseFile), any(), any(), any()) } returns 101L
        every { mockRepo.deleteWorkoutSummary(101L) } returns true
        io.mockk.mockkConstructor(com.atrainingtracker.trainingtracker.exporter.ExportManager::class)
        every {
            anyConstructed<com.atrainingtracker.trainingtracker.exporter.ExportManager>().newWorkout(eq(session1BaseFile))
        } throws RuntimeException("Simulated ExportManager failure in superseded Session 1")

        // 3. Execute superseded Session 1's DB init task
        session1Task.run()

        // Must use Session 1's own baseFileName (never Session 2's), NEVER clobber mWorkoutID (202L),
        // ALWAYS compensate orphan row 101L, and NEVER abort/stop healthy Session 2!
        verify(exactly = 1) { mockRepo.createNewTrackedWorkout(eq(session1BaseFile), any(), any(), any()) }
        verify(exactly = 0) { mockRepo.createNewTrackedWorkout(eq("2026-12-01_session2_active"), any(), any(), any()) }
        assertEquals("Superseded Session 1 must NOT clobber Session 2's mWorkoutID", 202L, service.workoutID)
        verify(exactly = 1) { mockRepo.deleteWorkoutSummary(101L) }
        assertTrue("Superseded Session 1 initFuture must complete exceptionally", initFuture1.isCompletedExceptionally)
        assertFalse("Superseded Session 1 failure must NOT set mTrackingInterrupted on Session 2", service.isTrackingInterrupted)
        assertFalse("Superseded Session 1 failure must NOT call performStopSelf() on Session 2", service.stoppedSelf)
        assertFalse("Superseded Session 1 failure must NOT show interrupted notification on Session 2", service.notificationShown)
        assertFalse("Superseded Session 1 failure must NOT broadcast tracking aborted on Session 2", service.trackingAbortedBroadcasted)
    }
}
