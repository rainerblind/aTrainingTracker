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
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.os.PowerManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.atrainingtracker.banalservice.BANALService.BANALServiceComm
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.devices.ClockTickSnapshot
import com.atrainingtracker.banalservice.sensor.SensorData
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.tracker.autopause.AutoPauseConfig
import com.atrainingtracker.trainingtracker.tracker.autopause.AutoPauseState
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Modifier
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Unit tests verifying Android 14+ (API 34+) Foreground Service resilience and 1 Hz sampling loop
 * fault isolation for TrackerService (REQ-STB-002, TST-STB-002, ATT-622; REQ-TRK-027, TST-TRK-019, ATT-3981).
 */
class TrackerServiceResilienceTest {

    private class TestableTrackerService : TrackerService() {
        var stoppedSelf = false
        var notificationShown = false
        var bgLocationGranted = false
        var fgLocationGranted = true
        var startForegroundException: Exception? = null
        var startForegroundCalled = false
        var capturedForegroundNotification: Notification? = null
        var fallbackNotification: Notification? = mockk(relaxed = true)
        var fallbackException: RuntimeException? = null
        var fakePowerManager: PowerManager? = null
        val unregisteredReceivers = mutableListOf<BroadcastReceiver>()
        var endWorkoutCalled = false
        var testPackageName = "com.atrainingtracker"

        override fun hasBackgroundLocationPermission(): Boolean = bgLocationGranted
        override fun hasLocationPermission(): Boolean = fgLocationGranted

        override fun createFallbackForegroundNotification(): Notification? {
            fallbackException?.let { throw it }
            return fallbackNotification
        }

        override fun showTrackingInterruptedNotification() {
            notificationShown = true
        }

        override fun performStopSelf() {
            stoppedSelf = true
        }

        override fun performStopForeground() {
            // No-op in unit tests
        }

        override fun performStartForeground(id: Int, notification: Notification?, foregroundServiceType: Int) {
            startForegroundCalled = true
            capturedForegroundNotification = notification
            startForegroundException?.let { throw it }
        }

        override fun getSystemService(name: String): Any? =
            if (name == Context.POWER_SERVICE) fakePowerManager else null

        override fun bindService(service: Intent, conn: ServiceConnection, flags: Int): Boolean = true

        override fun onSearchingFinished() {
            // No-op in unit tests to isolate onServiceConnected auto-pause handling
        }

        public override fun registerTransientReceivers() = super.registerTransientReceivers()
        public override fun unregisterTransientReceivers() = super.unregisterTransientReceivers()
        public override fun acquireWakeLock() = super.acquireWakeLock()
        public override fun releaseWakeLock() = super.releaseWakeLock()

        override fun endWorkout() {
            endWorkoutCalled = true
        }

        override fun endWorkout(
            snapshot: BanalFinalizationSnapshot?,
            workoutId: Long,
            baseFileName: String?,
            liveSession: LiveWorkoutSession?
        ) {
            endWorkoutCalled = true
        }

        override fun sendBroadcast(intent: Intent?) {
            // No-op in unit tests
        }

        override fun getPackageName(): String = testPackageName

        override fun notifyTrackingStarted(workoutId: Long) {
            // No-op in unit tests
        }

        override fun performSuperOnDestroy() {
            // No-op in unit tests
        }

        override fun unregisterReceiver(receiver: BroadcastReceiver?) {
            if (receiver != null) {
                unregisteredReceivers.add(receiver)
            }
        }

        override fun unbindService(conn: ServiceConnection) {
            // No-op in unit tests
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

        TrackerService.resetFgsStartStateForTesting()
        service = TestableTrackerService()
    }

    @After
    fun tearDown() {
        TrackerService.resetFgsStartStateForTesting()
        service.setTrackingInterruptedForTesting(true)
        service.onDestroy()
        unmockkAll()
    }

    @Test
    @Tst("TST-STB-036.1")
    fun testRecreationWithoutBackgroundLocationStopsSelfAndReturnsNotSticky() {
        // Given: The service is being recreated by Android OS after process death (intent == null)
        // and ACCESS_BACKGROUND_LOCATION is NOT granted.
        service.bgLocationGranted = false

        // When: onStartCommand is invoked with a null intent
        val result = service.onStartCommand(null, 0, 1)

        // Then:
        // 1. Fatal startup abort returns START_NOT_STICKY so AMS does not enter a restart loop (REQ-STB-036.1)
        assertEquals(Service.START_NOT_STICKY, result)
        // 2. Service immediately stops itself to avoid fatal background FGS violation on Android 14+
        assertTrue("stopSelf() must be called when recreated in background without permission", service.stoppedSelf)
        // 3. User is notified that tracking was interrupted with a tap-to-resume banner
        assertTrue("Tracking interrupted notification must be shown to user", service.notificationShown)
        // 4. startForeground must NOT be called
        assertFalse("startForeground must not be attempted when background permission is missing", service.startForegroundCalled)
        // 5. Interrupted flag is set
        assertTrue("mTrackingInterrupted flag must be set to true", service.isTrackingInterrupted)
    }

    @Test
    @Tst("TST-STB-036.1")
    fun testSecurityExceptionDuringStartForegroundCaughtGracefully() {
        // Given: startForeground will throw a SecurityException (e.g. Android 14+ FGS location restriction)
        service.bgLocationGranted = true
        service.startForegroundException = SecurityException("Starting FGS with type location requires ACCESS_BACKGROUND_LOCATION")

        val mockApp = mockk<TrainingApplication>(relaxed = true)
        val mockNotification = mockk<Notification>(relaxed = true)
        every { mockApp.searchingAndTrackingNotification } returns mockNotification

        // Inject mock application into service
        val appField = TrackerService::class.java.getDeclaredField("mTrainingApplication")
        appField.isAccessible = true
        appField.set(service, mockApp)

        val intent = mockk<Intent>(relaxed = true)
        every { intent.getStringExtra(TrackerService.START_TYPE) } returns TrackerService.StartType.RESUME_SERVICE_RECREATION.name

        // When: onStartCommand is called
        val result = service.onStartCommand(intent, 0, 1)

        // Then:
        // 1. Fatal FGS failure is caught and returns START_NOT_STICKY (REQ-STB-036.1)
        assertEquals(Service.START_NOT_STICKY, result)
        // 2. Service stops itself
        assertTrue("stopSelf() must be called when startForeground fails", service.stoppedSelf)
        // 3. User notification is displayed
        assertTrue("User must be notified about tracking interruption", service.notificationShown)
        // 4. Tracking interrupted flag is true
        assertTrue("isTrackingInterrupted must be true", service.isTrackingInterrupted)
    }

    @Test
    @Tst("TST-STB-036.1")
    fun testIllegalStateExceptionDuringStartForegroundCaughtGracefully() {
        // Given: startForeground throws IllegalStateException (e.g. ForegroundServiceStartNotAllowedException)
        service.bgLocationGranted = true
        service.startForegroundException = IllegalStateException("ForegroundServiceStartNotAllowedException: Service.startForeground() not allowed due to mAllowStartForeground false")

        val mockApp = mockk<TrainingApplication>(relaxed = true)
        val mockNotification = mockk<Notification>(relaxed = true)
        every { mockApp.searchingAndTrackingNotification } returns mockNotification

        val appField = TrackerService::class.java.getDeclaredField("mTrainingApplication")
        appField.isAccessible = true
        appField.set(service, mockApp)

        val intent = mockk<Intent>(relaxed = true)
        every { intent.getStringExtra(TrackerService.START_TYPE) } returns TrackerService.StartType.RESUME_SERVICE_RECREATION.name

        // When: onStartCommand is called
        val result = service.onStartCommand(intent, 0, 1)

        // Then:
        assertEquals(Service.START_NOT_STICKY, result)
        assertTrue("stopSelf() must be called when IllegalStateException is thrown", service.stoppedSelf)
        assertTrue("Notification must be shown", service.notificationShown)
        assertTrue("isTrackingInterrupted must be true", service.isTrackingInterrupted)
    }

    @Test
    fun testOnDestroySkipsEndWorkoutWhenTrackingInterrupted() {
        // Given: Tracking was marked as interrupted
        service.setTrackingInterruptedForTesting(true)

        // When: onDestroy is invoked
        service.onDestroy()
        service.finalizationFuture.get(2, TimeUnit.SECONDS)

        // Then: endWorkout must NOT be called so the unfinished workout data is preserved
        assertFalse("endWorkout() must NOT be called if tracking was interrupted", service.endWorkoutCalled)
        assertTrue("mScheduler must be shut down in onDestroy()", service.isSchedulerShutdownForTesting)
        assertTrue("mDbExecutor must be shut down in onDestroy()", service.isDbExecutorShutdownForTesting)
    }

    @Test
    fun testOnDestroyCallsEndWorkoutWhenTrackingNotInterrupted() {
        // Given: Tracking was NOT interrupted (normal stop)
        service.setTrackingInterruptedForTesting(false)

        // When: onDestroy is invoked
        service.onDestroy()
        service.finalizationFuture.get(2, TimeUnit.SECONDS)

        // Then: endWorkout() must be called to properly finalize and export the workout
        assertTrue("endWorkout() must be called when service stops normally", service.endWorkoutCalled)
        assertTrue("mScheduler must be shut down in onDestroy()", service.isSchedulerShutdownForTesting)
        assertTrue("mDbExecutor must be shut down in onDestroy()", service.isDbExecutorShutdownForTesting)
    }

    /**
     * TST-TRK-019.1: Verifies that an unchecked exception thrown during a 1 Hz sampling tick
     * in TrackerService.tracker.run() is caught, logged, and counted without terminating
     * subsequent ticks on a ScheduledExecutorService.scheduleAtFixedRate loop (REQ-TRK-027.1).
     */
    @Test
    @Tst("TST-PRO-142.3")
    fun testSamplingLoopContinuesAfterTransientUncheckedException() {
        mockkStatic(TrainingApplication::class)
        mockkStatic(SettingsDataStoreJavaHelper::class)
        mockkStatic(SportTypeDatabaseManager::class)
        mockkConstructor(ContentValues::class)
        every { anyConstructed<ContentValues>().put(any<String>(), any<Int>()) } just Runs
        every { anyConstructed<ContentValues>().put(any<String>(), any<Double>()) } just Runs
        every { anyConstructed<ContentValues>().put(any<String>(), any<String>()) } just Runs

        val mockAutoPauseConfig = mockk<AutoPauseConfig>(relaxed = true)
        every { TrainingApplication.isPaused() } returns false
        every { TrainingApplication.isManualPauseLocked() } returns false
        every { TrainingApplication.getUnit() } returns MyUnits.METRIC
        every { SettingsDataStoreJavaHelper.getAutoPauseConfig(any()) } returns mockAutoPauseConfig

        val mockSportDbManager = mockk<SportTypeDatabaseManager>(relaxed = true)
        every { SportTypeDatabaseManager.getInstance(any()) } returns mockSportDbManager
        every { mockSportDbManager.getUIName(any()) } returns "Run"

        val mockApp = mockk<TrainingApplication>(relaxed = true)
        val appField = TrackerService::class.java.getDeclaredField("mTrainingApplication")
        appField.isAccessible = true
        appField.set(service, mockApp)

        // Set incomplete table initialization future so async DB callback doesn't touch real SQLite in this test
        val initFutureField = TrackerService::class.java.getDeclaredField("mTableInitializationFuture")
        initFutureField.isAccessible = true
        initFutureField.set(service, CompletableFuture<Void>())

        val tickCounter = AtomicInteger(0)
        val threeTicksLatch = CountDownLatch(3)

        every { mockApp.updateTimeAndDistanceToNotification(any(), any(), any()) } answers {
            threeTicksLatch.countDown()
        }

        val mockBanal = mockk<BANALServiceComm>(relaxed = true)
        every { mockBanal.databaseIdsOfActiveRemoteDevices } returns emptyList()
        every { mockBanal.bSportType } returns BSportType.RUN
        every { mockBanal.sportTypeId } returns 1L

        every { mockBanal.getBestSensorData(SensorType.SPEED_mps) } answers {
            val tick = tickCounter.incrementAndGet()
            if (tick == 1) {
                threeTicksLatch.countDown()
                throw IllegalStateException("Simulated transient sensor fault on tick 1")
            }
            null
        }
        every { mockBanal.getBestSensorData(SensorType.LATITUDE) } returns null
        every { mockBanal.getBestSensorData(SensorType.LONGITUDE) } returns null
        every { mockBanal.getBestSensorData(SensorType.DISTANCE_m) } returns SensorData(SensorType.DISTANCE_m, 100.0, "100.0", "gps")
        every { mockBanal.allSensorData } answers {
            val currentTick = tickCounter.get()
            listOf(
                SensorData<Number>(SensorType.TIME_TOTAL, currentTick, "$currentTick", "clock"),
                SensorData<Number>(SensorType.TIME_ACTIVE, currentTick, "$currentTick", "clock")
            )
        }

        service.mBanalService = mockBanal

        val scheduler = Executors.newSingleThreadScheduledExecutor()
        val dispatchedSeq = AtomicInteger(0)
        try {
            val future = scheduler.scheduleAtFixedRate({
                val seq = dispatchedSeq.incrementAndGet()
                val snapshot = ClockTickSnapshot(
                    tickSequence = seq.toLong(),
                    timeTotalSeconds = seq,
                    timeActiveSeconds = seq,
                    timeLapSeconds = seq,
                    lapNr = 1,
                    activeAtTick = true,
                    timeOfDayFormatted = "12:00:0$seq",
                    sampleUtcTimestamp = "2026-11-30 12:00:0$seq",
                    tickWallTimeMs = 1_700_000_000_000L + seq * 1000L,
                    tickElapsedRealtimeMs = seq * 1000L
                )
                service.runSamplingTick(snapshot)
            }, 0L, 10L, TimeUnit.MILLISECONDS)
            assertTrue("Expected at least 3 ClockTickSnapshot ticks to execute despite tick 1 throwing RuntimeException", threeTicksLatch.await(2, TimeUnit.SECONDS))
            future.cancel(false)
        } finally {
            scheduler.shutdownNow()
        }

        // Verify tick 1 error was caught and logged, and subsequent ClockTickSnapshot ticks (tick >= 3) succeeded and updated state
        assertEquals(1, service.samplingErrorCount)
        assertTrue("Expected mTimeTotal_s to advance on subsequent ticks after tick 1 exception", service.getTimeTotal_s() >= 3)
        assertTrue("Expected mTimeActive_s to advance on subsequent ticks after tick 1 exception", service.getTimeActive_s() >= 3)
        verify(atLeast = 1) { Log.e("TrackerService", any<String>(), any<Throwable>()) }
    }

    /**
     * TST-TRK-019.2: Verifies that mBanalService is declared volatile and snapshotted into a local
     * variable so concurrent unbinding (mBanalService = null on main thread) mid-tick does not cause
     * a NullPointerException in tracker.run() or sampleAndWriteToDb() (REQ-TRK-027.3).
     */
    @Test
    @Tst("TST-PRO-142.3")
    fun testVolatileBanalServiceAndLocalSnapshotPreventsMidTickNullPointerException() {
        // 1. Assert mBanalService field has the volatile modifier
        val banalField = TrackerService::class.java.getDeclaredField("mBanalService")
        assertTrue(
            "mBanalService must be declared volatile for cross-thread visibility",
            Modifier.isVolatile(banalField.modifiers)
        )

        mockkStatic(TrainingApplication::class)
        mockkStatic(SettingsDataStoreJavaHelper::class)
        mockkStatic(SportTypeDatabaseManager::class)
        mockkConstructor(ContentValues::class)
        every { anyConstructed<ContentValues>().put(any<String>(), any<Int>()) } just Runs
        every { anyConstructed<ContentValues>().put(any<String>(), any<Double>()) } just Runs
        every { anyConstructed<ContentValues>().put(any<String>(), any<String>()) } just Runs

        val mockAutoPauseConfig = mockk<AutoPauseConfig>(relaxed = true)
        every { TrainingApplication.isPaused() } returns false
        every { TrainingApplication.isManualPauseLocked() } returns false
        every { TrainingApplication.getUnit() } returns MyUnits.METRIC
        every { SettingsDataStoreJavaHelper.getAutoPauseConfig(any()) } returns mockAutoPauseConfig

        val mockSportDbManager = mockk<SportTypeDatabaseManager>(relaxed = true)
        every { SportTypeDatabaseManager.getInstance(any()) } returns mockSportDbManager
        every { mockSportDbManager.getUIName(any()) } returns "Bike"

        val mockApp = mockk<TrainingApplication>(relaxed = true)
        val appField = TrackerService::class.java.getDeclaredField("mTrainingApplication")
        appField.isAccessible = true
        appField.set(service, mockApp)

        val initFutureField = TrackerService::class.java.getDeclaredField("mTableInitializationFuture")
        initFutureField.isAccessible = true
        initFutureField.set(service, CompletableFuture<Void>())

        val mockBanal = mockk<BANALServiceComm>(relaxed = true)
        every { mockBanal.databaseIdsOfActiveRemoteDevices } returns emptyList()
        every { mockBanal.bSportType } returns BSportType.BIKE
        every { mockBanal.sportTypeId } returns 2L

        // Simulate onServiceDisconnected setting service.mBanalService = null right in the middle of the ClockTickSnapshot tick!
        every { mockBanal.getBestSensorData(SensorType.SPEED_mps) } answers {
            service.mBanalService = null
            null
        }
        every { mockBanal.getBestSensorData(SensorType.LATITUDE) } returns null
        every { mockBanal.getBestSensorData(SensorType.LONGITUDE) } returns null
        every { mockBanal.getBestSensorData(SensorType.DISTANCE_m) } returns SensorData(SensorType.DISTANCE_m, 500.0, "500.0", "gps")
        every { mockBanal.allSensorData } returns listOf(
            SensorData<Number>(SensorType.TIME_TOTAL, 42, "42", "clock"),
            SensorData<Number>(SensorType.TIME_ACTIVE, 40, "40", "clock"),
            SensorData<Number>(SensorType.DISTANCE_m, 500.0, "500.0", "gps")
        )

        service.mBanalService = mockBanal

        val snapshot = ClockTickSnapshot(
            tickSequence = 42L,
            timeTotalSeconds = 42,
            timeActiveSeconds = 40,
            timeLapSeconds = 40,
            lapNr = 1,
            activeAtTick = true,
            timeOfDayFormatted = "12:00:42",
            sampleUtcTimestamp = "2026-11-30 12:00:42",
            tickWallTimeMs = 1_700_000_042_000L,
            tickElapsedRealtimeMs = 42_000L
        )

        // When: runSamplingTick(ClockTickSnapshot) executes while mBanalService becomes null mid-tick
        service.runSamplingTick(snapshot)

        // Then: Zero exceptions were thrown (error count == 0) because the local snapshot remained non-null
        assertEquals("Mid-tick mBanalService = null must not throw NPE when snapshotted locally", 0, service.samplingErrorCount)
        assertEquals(42, service.getTimeTotal_s())
        assertEquals(40, service.getTimeActive_s())
        assertEquals(500.0, service.getDistanceTotal_m(), 1e-6)
    }

    @Test
    @Tst("TST-STB-036.1")
    fun testPromoteForeground_nullOrThrowingPrimaryUsesFallbackAndReturnsSticky_tstStb036_1() {
        val fallbackNotif = mockk<Notification>(relaxed = true)
        service.fallbackNotification = fallbackNotif
        val intent = mockk<Intent>(relaxed = true)
        every { intent.getStringExtra(TrackerService.START_TYPE) } returns TrackerService.StartType.RESUME_BY_USER.name

        // Case A: mTrainingApplication == null -> still calls performStartForeground with fallback
        TrackerService.markForegroundStartRequested()
        val resNullApp = service.onStartCommand(intent, 0, 1)
        assertEquals("Healthy start must retain START_STICKY", Service.START_STICKY, resNullApp)
        assertTrue("performStartForeground MUST be called even when mTrainingApplication is null", service.startForegroundCalled)
        assertEquals(fallbackNotif, service.capturedForegroundNotification)
        assertFalse("sFgsStartPending must be cleared after promotion", TrackerService.requestStopIfForegroundStartPending())

        // Case B: getSearchingAndTrackingNotification() throws RuntimeException -> falls back cleanly
        val mockApp = mockk<TrainingApplication>(relaxed = true)
        every { mockApp.searchingAndTrackingNotification } throws RuntimeException("Builder failed")
        TrackerService::class.java.getDeclaredField("mTrainingApplication").apply { isAccessible = true }.set(service, mockApp)
        service.startForegroundCalled = false
        service.capturedForegroundNotification = null
        val resThrowing = service.onStartCommand(intent, 0, 2)
        assertEquals(Service.START_STICKY, resThrowing)
        assertTrue("performStartForeground MUST be called when primary builder throws", service.startForegroundCalled)
        assertEquals(fallbackNotif, service.capturedForegroundNotification)

        // Case C: Fallback itself returns null -> aborts cleanly with START_NOT_STICKY
        service.fallbackNotification = null
        service.startForegroundCalled = false
        service.stoppedSelf = false
        service.notificationShown = false
        val resFallbackNull = service.onStartCommand(intent, 0, 3)
        assertEquals(Service.START_NOT_STICKY, resFallbackNull)
        assertFalse(service.startForegroundCalled)
        assertTrue(service.stoppedSelf)
        assertTrue(service.notificationShown)
        assertTrue(service.isTrackingInterrupted)
    }

    @Test
    @Tst("TST-STB-036.4")
    fun testRegisterTransientReceivers_partialFailureRollsBackInReverseOrderAndRetriesCleanly_tstStb036_4() {
        mockkConstructor(IntentFilter::class)
        mockkStatic(ContextCompat::class)
        val registered = mutableListOf<BroadcastReceiver>()
        var failOnThird = true
        every {
            ContextCompat.registerReceiver(any(), any(), any(), any())
        } answers {
            val receiver = secondArg<BroadcastReceiver>()
            if (failOnThird && registered.size == 2) {
                throw IllegalStateException("Simulated OEM receiver limit on 3rd registration")
            }
            registered.add(receiver)
            null
        }

        // First attempt fails at receiver #3 -> rolls back #2 then #1 in reverse order
        service.registerTransientReceivers()
        val regField = TrackerService::class.java.getDeclaredField("mReceiversRegistered").apply { isAccessible = true }
        assertFalse("mReceiversRegistered must remain false on partial failure", regField.getBoolean(service))
        assertEquals(2, registered.size)
        assertEquals(
            "Partial registrations must roll back in reverse order",
            listOf(registered[1], registered[0]),
            service.unregisteredReceivers
        )

        // Retry succeeds atomically for all 5 receivers
        failOnThird = false
        registered.clear()
        service.unregisteredReceivers.clear()
        service.registerTransientReceivers()
        assertTrue("Retry must set mReceiversRegistered = true", regField.getBoolean(service))
        assertEquals(5, registered.size)

        // Mismatched array sizes in helper return false safely
        assertFalse(
            TrackerServiceLifecycleHelper.registerReceiversAtomically(
                service,
                arrayOf(registered[0]),
                emptyArray(),
                "TrackerService"
            )
        )
    }

    @Test
    @Tst("TST-STB-036.4")
    fun testAcquireWakeLock_isSynchronizedUsesBoundedTimeoutAndNullAppAutoPauseSafe_tstStb036_4() {
        val acquireMethod = TrackerService::class.java.getDeclaredMethod("acquireWakeLock")
        assertTrue(
            "acquireWakeLock() must be synchronized symmetrically with releaseWakeLock()",
            Modifier.isSynchronized(acquireMethod.modifiers)
        )

        val mockPm = mockk<PowerManager>(relaxed = true)
        val mockWakeLock = mockk<PowerManager.WakeLock>(relaxed = true)
        every { mockPm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "aTrainingTracker:TrackingLock") } returns mockWakeLock
        every { mockWakeLock.isHeld } returnsMany listOf(true, false)
        service.fakePowerManager = mockPm

        service.acquireWakeLock()
        verify(exactly = 1) { mockWakeLock.setReferenceCounted(false) }
        verify(exactly = 1) { mockWakeLock.acquire(TrackerServiceLifecycleHelper.WAKE_LOCK_TIMEOUT_MS) }
        assertEquals(24L * 60L * 60L * 1000L, TrackerServiceLifecycleHelper.WAKE_LOCK_TIMEOUT_MS)

        // Second call while already held (isHeld == true) is a no-op
        service.acquireWakeLock()
        verify(exactly = 1) { mockWakeLock.acquire(any<Long>()) }

        // Third call after WakeLock expired (isHeld == false) refreshes without creating a new WakeLock
        service.acquireWakeLock()
        verify(exactly = 1) { mockPm.newWakeLock(any(), any()) }
        verify(exactly = 2) { mockWakeLock.acquire(TrackerServiceLifecycleHelper.WAKE_LOCK_TIMEOUT_MS) }

        // onServiceConnected with mTrainingApplication == null and shouldStartInAutoPause == true must not NPE
        mockkStatic(TrainingApplication::class)
        mockkStatic(SettingsDataStoreJavaHelper::class)
        every { TrainingApplication.isAutoPaused() } returns false
        every { SettingsDataStoreJavaHelper.getAutoPauseConfig(any()) } returns AutoPauseConfig(
            bikeEnabled = true,
            startInAutoPauseEnabled = true,
            bikeSpeedThreshold = 5
        )
        val mockBanal = mockk<BANALServiceComm>(relaxed = true)
        every { mockBanal.bSportType } returns BSportType.BIKE
        every { mockBanal.getBestSensorData(SensorType.SPEED_mps) } returns SensorData(SensorType.SPEED_mps, 0.0, "0.0", "gps")
        TrackerService::class.java.getDeclaredField("mStartType").apply { isAccessible = true }.set(service, TrackerService.StartType.START_NORMAL)
        TrackerService::class.java.getDeclaredField("mTrainingApplication").apply { isAccessible = true }.set(service, null)

        val connField = TrackerService::class.java.getDeclaredField("mBanalConnection").apply { isAccessible = true }
        val conn = connField.get(service) as ServiceConnection
        conn.onServiceConnected(ComponentName("com.atrainingtracker", "BANALService"), mockBanal)

        val apField = TrackerService::class.java.getDeclaredField("mAutoPauseManager").apply { isAccessible = true }
        val apManager = apField.get(service) as com.atrainingtracker.trainingtracker.tracker.autopause.AutoPauseManager
        assertEquals(AutoPauseState.AUTO_PAUSED, apManager.currentState)
    }
}
