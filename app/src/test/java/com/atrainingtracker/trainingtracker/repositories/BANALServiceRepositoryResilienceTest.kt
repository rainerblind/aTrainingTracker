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

package com.atrainingtracker.trainingtracker.repositories

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.util.Log
import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import com.atrainingtracker.banalservice.ActivityType
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.filters.FilterData
import com.atrainingtracker.banalservice.filters.FilterType
import com.atrainingtracker.banalservice.filters.FilteredSensorData
import com.atrainingtracker.banalservice.sensor.SensorData
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.WheelPosition
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesRepository
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutTelemetrySample
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.google.android.gms.maps.model.LatLng
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * Behavioral regression tests for `REQ-STB-045.1`–`.3` (`TST-STB-045.1`–`.3`, `ATT-10141`):
 * - 1-Hz observation loop error isolation, `pendingFilters` retry, non-spinning delay & reconnect recovery
 * - Atomic `isRehydrating` CAS, session-generation/mode rehydration guard, track overlap deduplication
 * - `bindReferenceCount` rollback on false/throw and `connectionLock`-serialized `unbindService`
 * - Atomic wheel-cache reference swaps, generation-fenced refreshes, `CancellationException` propagation
 * - Null-Island & non-finite GPS guard, structural sparkline matching + finiteness, Case B `[t0Ms, t1Ms]` drift
 * - Off-Main thread-safe `clearLapEvent()` via `postValue(null)`
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BANALServiceRepositoryResilienceTest {

    private lateinit var mockContext: Context

    @Before
    fun setUp() {
        ArchTaskExecutor.getInstance().setDelegate(object : TaskExecutor() {
            override fun executeOnDiskIO(runnable: Runnable) = runnable.run()
            override fun postToMainThread(runnable: Runnable) = runnable.run()
            override fun isMainThread(): Boolean = true
        })

        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any<Throwable>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any<Throwable>()) } returns 0

        mockContext = mockk(relaxed = true)
        every { mockContext.applicationContext } returns mockContext

        BANALServiceRepository.resetForTesting(null)
        EquipmentRepository.resetForTesting(null)
    }

    @After
    fun tearDown() {
        BANALServiceRepository.resetForTesting(null)
        EquipmentRepository.resetForTesting(null)
        ArchTaskExecutor.getInstance().setDelegate(null)
        Dispatchers.resetMain()
        unmockkAll()
    }

    @Suppress("UNCHECKED_CAST")
    private fun binderFlow(repo: BANALServiceRepository): MutableStateFlow<BANALService.BANALServiceComm?> {
        val f = BANALServiceRepository::class.java.getDeclaredField("_serviceBinder")
        f.isAccessible = true
        return f.get(repo) as MutableStateFlow<BANALService.BANALServiceComm?>
    }

    @Suppress("UNCHECKED_CAST")
    private fun pendingFiltersMap(repo: BANALServiceRepository): ConcurrentHashMap<String, FilterData> {
        val f = BANALServiceRepository::class.java.getDeclaredField("pendingFilters")
        f.isAccessible = true
        return f.get(repo) as ConcurrentHashMap<String, FilterData>
    }

    @Suppress("UNCHECKED_CAST")
    private fun currentTrackFlow(repo: BANALServiceRepository): MutableStateFlow<List<LatLng>> {
        val f = BANALServiceRepository::class.java.getDeclaredField("_currentTrack")
        f.isAccessible = true
        return f.get(repo) as MutableStateFlow<List<LatLng>>
    }

    @Suppress("UNCHECKED_CAST")
    private fun currentPathPointsFlow(repo: BANALServiceRepository): MutableStateFlow<List<PathPoint>> {
        val f = BANALServiceRepository::class.java.getDeclaredField("_currentPathPoints")
        f.isAccessible = true
        return f.get(repo) as MutableStateFlow<List<PathPoint>>
    }

    private fun bindRefCount(repo: BANALServiceRepository): Int {
        val f = BANALServiceRepository::class.java.getDeclaredField("bindReferenceCount")
        f.isAccessible = true
        return f.getInt(repo)
    }

    private fun isBindingFlag(repo: BANALServiceRepository): Boolean {
        val f = BANALServiceRepository::class.java.getDeclaredField("isBinding")
        f.isAccessible = true
        return f.getBoolean(repo)
    }

    @Suppress("UNCHECKED_CAST")
    private fun cachedActiveWheelPositions(repo: BANALServiceRepository): Map<Long, WheelPosition> {
        val f = BANALServiceRepository::class.java.getDeclaredField("cachedActiveWheelPositions")
        f.isAccessible = true
        return f.get(repo) as Map<Long, WheelPosition>
    }

    private fun activeEquipmentIdField(repo: BANALServiceRepository): Long? {
        val f = BANALServiceRepository::class.java.getDeclaredField("activeEquipmentId")
        f.isAccessible = true
        return f.get(repo) as Long?
    }

    @Suppress("UNCHECKED_CAST")
    private fun backgroundIoJobsSet(repo: BANALServiceRepository): Set<Job> {
        val f = BANALServiceRepository::class.java.getDeclaredField("backgroundIoJobs")
        f.isAccessible = true
        return (f.get(repo) as MutableSet<Job>).toSet()
    }

    private fun invokeRefreshActiveSportTypeId(
        repo: BANALServiceRepository,
        binder: BANALService.BANALServiceComm,
        force: Boolean
    ) {
        val m = BANALServiceRepository::class.java.getDeclaredMethod(
            "refreshActiveSportTypeId",
            BANALService.BANALServiceComm::class.java,
            Boolean::class.javaPrimitiveType
        )
        m.isAccessible = true
        m.invoke(repo, binder, force)
    }

    // -------------------------------------------------------------------------
    // TST-STB-045.1: 1-Hz Loop Error Isolation, Pending Filters Retry & Rehydration
    // -------------------------------------------------------------------------

    @Test
    @Tst("TST-STB-045.1")
    fun observationLoop_isolatesBinderTickException_noSpin_recoversOnNextTickAndReconnect() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(testDispatcher)
        BANALServiceRepository.setDispatcherForTesting(testDispatcher)

        val repo = BANALServiceRepository.getInstance(mockContext)
        val pollCount = AtomicInteger(0)
        val sample = FilteredSensorData(SensorType.HR, 152.0, "152", null, FilterType.INSTANTANEOUS, 1.0)

        val binder1 = mockk<BANALService.BANALServiceComm>(relaxed = true)
        every { binder1.activityType } returns ActivityType.BIKE_POWER
        every { binder1.bSportType } returns BSportType.BIKE
        every { binder1.allFilteredSensorData } answers {
            if (pollCount.incrementAndGet() == 1) throw IllegalStateException("Transient IPC failure")
            listOf(sample)
        }

        val binder2Polls = AtomicInteger(0)
        val sample2 = FilteredSensorData(SensorType.HR, 164.0, "164", null, FilterType.INSTANTANEOUS, 1.0)
        val binder2 = mockk<BANALService.BANALServiceComm>(relaxed = true)
        every { binder2.activityType } returns ActivityType.getDefaultActivityType()
        every { binder2.bSportType } returns BSportType.RUN
        every { binder2.allFilteredSensorData } answers {
            binder2Polls.incrementAndGet()
            listOf(sample2)
        }

        try {
            binderFlow(repo).value = binder1
            runCurrent()
            assertEquals("Tick 1 threw once", 1, pollCount.get())
            assertTrue("Data must still be empty after tick 1 failure", repo.allFilteredSensorData.value.isEmpty())

            // Halfway through 1000ms delay: must NOT spin on error
            advanceTimeBy(500L)
            runCurrent()
            assertEquals("Error must NOT spin before 1000ms delay completes", 1, pollCount.get())

            // Next tick recovers cleanly
            advanceTimeBy(500L)
            runCurrent()
            assertEquals(2, pollCount.get())
            assertEquals(listOf(sample), repo.allFilteredSensorData.value)

            // Unbind cancels polling cleanly
            binderFlow(repo).value = null
            runCurrent()
            assertFalse(repo.isServiceConnected.value)
            advanceTimeBy(3000L)
            runCurrent()
            assertEquals("Unbound loop must stop polling", 2, pollCount.get())

            // Reconnect with new binder proves collectLatest is still alive
            binderFlow(repo).value = binder2
            runCurrent()
            assertTrue(repo.isServiceConnected.value)
            assertEquals(1, binder2Polls.get())
            assertEquals(listOf(sample2), repo.allFilteredSensorData.value)
        } finally {
            binderFlow(repo).value = null
            runCurrent()
        }
    }

    @Test
    @Tst("TST-STB-045.1")
    fun observationLoop_pendingFiltersRetriesFailedEntryOnNextTickAndRemovesSucceededEntry() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(testDispatcher)
        BANALServiceRepository.setDispatcherForTesting(testDispatcher)

        val repo = BANALServiceRepository.getInstance(mockContext)
        val filterA = FilterData(null, SensorType.POWER, FilterType.MOVING_AVERAGE_TIME, 5.0)
        val filterB = FilterData(null, SensorType.HR, FilterType.INSTANTANEOUS, 1.0)
        repo.createFilter(filterA)
        repo.createFilter(filterB)
        assertEquals(2, pendingFiltersMap(repo).size)

        val filterAAttempts = AtomicInteger(0)
        val filterBAttempts = AtomicInteger(0)
        val binder = mockk<BANALService.BANALServiceComm>(relaxed = true)
        every { binder.activityType } returns ActivityType.BIKE_POWER
        every { binder.bSportType } returns BSportType.BIKE
        every { binder.allFilteredSensorData } returns emptyList()
        every { binder.createFilter(any()) } answers {
            val f = firstArg<FilterData>()
            if (f.sensorType == SensorType.POWER) {
                if (filterAAttempts.incrementAndGet() == 1) throw IllegalStateException("Transient filter error")
            } else if (f.sensorType == SensorType.HR) {
                filterBAttempts.incrementAndGet()
            }
        }

        try {
            binderFlow(repo).value = binder
            runCurrent()
            assertEquals(1, filterAAttempts.get())
            assertEquals(1, filterBAttempts.get())
            assertEquals("Failed filter must stay queued for retry", 1, pendingFiltersMap(repo).size)
            assertTrue(pendingFiltersMap(repo).containsKey(filterA.hashKey))

            advanceTimeBy(1000L)
            runCurrent()
            assertEquals("Failed filter must retry on tick 2", 2, filterAAttempts.get())
            assertEquals("Succeeded filter must NOT be re-created", 1, filterBAttempts.get())
            assertTrue("All pending filters drained after retry", pendingFiltersMap(repo).isEmpty())
        } finally {
            binderFlow(repo).value = null
            runCurrent()
        }
    }

    @Test
    @Tst("TST-STB-045.1")
    fun checkAndTriggerRehydration_atomicCasDeduplicatesConcurrentCallsAndDiscardsStaleSessionOnClear() {
        mockkStatic(TrainingApplication::class)
        val modeRef = AtomicReference(TrackingMode.TRACKING)
        every { TrainingApplication.getTrackingMode() } answers { modeRef.get() }
        every { TrainingApplication.getActiveWorkoutID() } returns 42L
        every { TrainingApplication.wasAutoPaused() } returns false

        val mockSummaries = mockk<WorkoutSummariesDatabaseManager>(relaxed = true)
        every { mockSummaries.getBaseFileName(42L) } returns "workout_42"
        mockkStatic(WorkoutSummariesDatabaseManager::class)
        every { WorkoutSummariesDatabaseManager.getInstance(any()) } returns mockSummaries

        val ioEntered = CountDownLatch(1)
        val releaseIo = CountDownLatch(1)
        val fetchCount = AtomicInteger(0)
        val mockSamplesRepo = mockk<WorkoutSamplesRepository>(relaxed = true)
        coEvery { mockSamplesRepo.getSamples("workout_42") } answers {
            fetchCount.incrementAndGet()
            ioEntered.countDown()
            releaseIo.await(5, TimeUnit.SECONDS)
            listOf(
                WorkoutTelemetrySample(
                    sampleIdx = 1L,
                    timeString = "2026-12-08 05:00:00",
                    latitude = 48.1351,
                    longitude = 11.5820,
                    altitude = 520.0,
                    distanceMeters = 100.0,
                    heartRate = 148,
                    powerWatts = 210.0,
                    speedMps = 7.5,
                    cadenceRpm = 88.0
                )
            )
        }

        val repo = BANALServiceRepository.getInstance(mockContext)
        repo.setWorkoutSamplesRepositoryForTesting(mockSamplesRepo)
        repo.registerSparklineBuffer(
            sensorFieldId = 99L,
            horizonSeconds = 60,
            sensorType = SensorType.HR,
            filterType = FilterType.INSTANTANEOUS,
            filterConstant = 1.0,
            sourceDeviceName = null
        )

        // Trigger multiple concurrent rehydration attempts while IO is blocked
        repo.checkAndTriggerRehydration()
        assertTrue("Rehydration IO must start", ioEntered.await(5, TimeUnit.SECONDS))
        repo.checkAndTriggerRehydration()
        repo.checkAndTriggerRehydration()
        assertEquals("AtomicBoolean CAS must allow strictly one concurrent fetch", 1, fetchCount.get())

        // While IO is in flight, workout stops -> clearBreadcrumbs() bumps generation & mode becomes READY
        modeRef.set(TrackingMode.READY)
        repo.clearBreadcrumbs()

        // Release stale IO and wait for background IO job completion
        releaseIo.countDown()
        kotlinx.coroutines.runBlocking {
            kotlinx.coroutines.withTimeout(5_000L) {
                backgroundIoJobsSet(repo).forEach { it.join() }
            }
        }

        assertTrue("Stale rehydration must NOT resurrect cleared track", repo.currentTrack.value.isEmpty())
        assertTrue("Stale rehydration must NOT resurrect cleared path points", repo.currentPathPoints.value.isEmpty())
        assertTrue("Stale rehydration must NOT resurrect cleared sparklines", repo.getSparklineSamples(99L).isEmpty())

        // Verify isRehydrating flag was reset in finally by starting a fresh TRACKING session
        modeRef.set(TrackingMode.TRACKING)
        val freshFetched = CountDownLatch(1)
        coEvery { mockSamplesRepo.getSamples("workout_42") } answers {
            fetchCount.incrementAndGet()
            freshFetched.countDown()
            emptyList()
        }
        repo.checkAndTriggerRehydration()
        assertTrue("Subsequent rehydration must proceed after finally resets CAS flag", freshFetched.await(5, TimeUnit.SECONDS))
        assertEquals(2, fetchCount.get())
    }

    @Test
    @Tst("TST-STB-045.1")
    fun rehydrateActiveWorkoutTelemetry_deduplicatesOverlapAndRejectsNullIsland() = runTest {
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.getTrackingMode() } returns TrackingMode.TRACKING
        every { TrainingApplication.wasAutoPaused() } returns false

        val repo = BANALServiceRepository.getInstance(mockContext)
        val p1 = LatLng(48.1350, 11.5810)
        val p2 = LatLng(48.1351, 11.5820)
        val p3 = LatLng(48.1352, 11.5830)
        val p4 = LatLng(48.1353, 11.5840)

        // Simulate live points [p2, p3, p4] collected while rehydration was about to merge
        currentTrackFlow(repo).value = listOf(p2, p3, p4)

        val mockSamplesRepo = mockk<WorkoutSamplesRepository>(relaxed = true)
        coEvery { mockSamplesRepo.getSamples("workout_dedup") } returns listOf(
            WorkoutTelemetrySample(1L, "2026-12-08 05:00:00", 0.0, 0.0, 500.0, 0.0, 140, 180.0, 5.0, 80.0),
            WorkoutTelemetrySample(2L, "2026-12-08 05:00:01", Double.NaN, 11.58, 501.0, 10.0, 141, 180.0, 5.0, 80.0),
            WorkoutTelemetrySample(3L, "2026-12-08 05:00:02", p1.latitude, p1.longitude, 502.0, 20.0, 142, 180.0, 5.0, 80.0),
            WorkoutTelemetrySample(4L, "2026-12-08 05:00:03", p2.latitude, p2.longitude, 503.0, 30.0, 143, 180.0, 5.0, 80.0),
            WorkoutTelemetrySample(5L, "2026-12-08 05:00:04", p3.latitude, p3.longitude, 504.0, 40.0, 144, 180.0, 5.0, 80.0)
        )
        repo.setWorkoutSamplesRepositoryForTesting(mockSamplesRepo)

        repo.rehydrateActiveWorkoutTelemetry("workout_dedup")

        assertEquals(
            "Null-Island/NaN filtered and [p2, p3] suffix-prefix overlap deduplicated",
            listOf(p1, p2, p3, p4),
            repo.currentTrack.value
        )
        assertEquals(3, repo.currentPathPoints.value.size)

        // Direct check on mergeRehydratedTrack for consecutive tail duplicates
        assertEquals(
            listOf(p1, p2, p3),
            mergeRehydratedTrack(listOf(p1, p2), listOf(p2, p2, p3))
        )
    }

    // -------------------------------------------------------------------------
    // TST-STB-045.2: Bind Reference Count Rollback & connectionLock Unbind Serialization
    // -------------------------------------------------------------------------

    @Test
    @Tst("TST-STB-045.2")
    fun bindToBANALService_rollsBackReferenceCountOnFalseAndThrow_andPreservesSyncConnect() {
        val repo = BANALServiceRepository.getInstance(mockContext)

        // Case 1: bindService returns false
        every { mockContext.bindService(any<Intent>(), any<ServiceConnection>(), any<Int>()) } returns false
        repo.bindToBANALService()
        assertEquals("Reference count must roll back on false bindService", 0, bindRefCount(repo))
        assertFalse("isBinding must reset on false bindService", isBindingFlag(repo))

        // Case 2: bindService throws SecurityException
        every {
            mockContext.bindService(any<Intent>(), any<ServiceConnection>(), any<Int>())
        } throws SecurityException("Bind denied")
        try {
            repo.bindToBANALService()
            fail("SecurityException should propagate")
        } catch (_: SecurityException) {
            // Expected
        }
        assertEquals("Reference count must roll back on throwing bindService", 0, bindRefCount(repo))
        assertFalse("isBinding must reset on throwing bindService", isBindingFlag(repo))

        // Case 3: synchronous re-entrant onServiceConnected preserves reference count even if bindService returns false
        val mockBinder = mockk<BANALService.BANALServiceComm>(relaxed = true)
        every { mockContext.bindService(any<Intent>(), any<ServiceConnection>(), any<Int>()) } answers {
            secondArg<ServiceConnection>().onServiceConnected(ComponentName("pkg", "cls"), mockBinder)
            false
        }
        repo.bindToBANALService()
        assertEquals("Synchronous connect must retain bindReferenceCount", 1, bindRefCount(repo))
        assertTrue(repo.isServiceConnected.value || binderFlow(repo).value === mockBinder)

        // Cleanup
        repo.forceUnbindFromBANALService()
        assertEquals(0, bindRefCount(repo))
    }

    @Test
    @Tst("TST-STB-045.2")
    fun unbindFromBANALService_holdsConnectionLockAcrossUnbindPreventingConcurrentRebindDetach() {
        val connSlot = slot<ServiceConnection>()
        val callOrder = Collections.synchronizedList(mutableListOf<String>())
        val unbindEntered = CountDownLatch(1)
        val releaseUnbind = CountDownLatch(1)
        val bindCount = AtomicInteger(0)

        every { mockContext.bindService(any<Intent>(), capture(connSlot), any<Int>()) } answers {
            val n = bindCount.incrementAndGet()
            callOrder.add("bind#$n")
            true
        }
        every { mockContext.unbindService(any<ServiceConnection>()) } answers {
            callOrder.add("unbind_start")
            unbindEntered.countDown()
            releaseUnbind.await(5, TimeUnit.SECONDS)
            callOrder.add("unbind_end")
        }

        val repo = BANALServiceRepository.getInstance(mockContext)
        repo.bindToBANALService()
        val mockBinder = mockk<BANALService.BANALServiceComm>(relaxed = true)
        connSlot.captured.onServiceConnected(ComponentName("pkg", "cls"), mockBinder)

        val unbindThread = Thread { repo.unbindFromBANALService() }
        unbindThread.start()
        assertTrue("unbindService must be entered", unbindEntered.await(5, TimeUnit.SECONDS))

        val rebindStarted = CountDownLatch(1)
        val rebindFinished = CountDownLatch(1)
        val rebindThread = Thread {
            rebindStarted.countDown()
            repo.bindToBANALService()
            rebindFinished.countDown()
        }
        rebindThread.start()
        assertTrue(rebindStarted.await(5, TimeUnit.SECONDS))
        assertFalse(
            "Concurrent re-bind MUST wait while unbindService holds connectionLock",
            rebindFinished.await(150, TimeUnit.MILLISECONDS)
        )

        releaseUnbind.countDown()
        unbindThread.join(5_000L)
        rebindThread.join(5_000L)
        assertTrue("Re-bind must finish cleanly once unbind releases connectionLock", rebindFinished.await(5, TimeUnit.SECONDS))

        assertEquals(listOf("bind#1", "unbind_start", "unbind_end", "bind#2"), callOrder)
        assertEquals(1, bindRefCount(repo))
        assertTrue(isBindingFlag(repo))
    }

    @Test
    @Tst("TST-STB-045.2")
    fun resetForTesting_isSafeForObjenesisMockInstance() {
        val mockRepo = mockk<BANALServiceRepository>(relaxed = true)
        BANALServiceRepository.resetForTesting(mockRepo)
        BANALServiceRepository.resetForTesting(null)
    }

    // -------------------------------------------------------------------------
    // TST-STB-045.3: Atomic Wheel Cache, Generation Guards, Cancellation, GPS, Sparklines, Case B, clearLapEvent
    // -------------------------------------------------------------------------

    @Test
    @Tst("TST-STB-045.3")
    fun refreshWheelPositionsCache_generationFenceRejectsStaleIoAndNeverExposesEmptyWindow() {
        val initDone = CountDownLatch(1)
        val slowEntered = CountDownLatch(1)
        val releaseSlow = CountDownLatch(1)
        val callIndex = AtomicInteger(0)

        val bike10 = EquipmentDbHelper.EquipmentData(10L, "Road Bike", BSportType.BIKE, 0, null, null, false)
        val bike20 = EquipmentDbHelper.EquipmentData(20L, "Gravel Bike", BSportType.BIKE, 0, null, null, false)

        val mockEqRepo = mockk<EquipmentRepository>(relaxed = true)
        every { mockEqRepo.equipmentList } answers {
            val idx = callIndex.incrementAndGet()
            if (idx == 1) {
                initDone.countDown()
                listOf(bike20)
            } else if (idx == 2) {
                // Slow refresh #1 (idx == 1 is init() refresh)
                slowEntered.countDown()
                releaseSlow.await(5, TimeUnit.SECONDS)
                listOf(bike10)
            } else {
                listOf(bike20)
            }
        }
        every { mockEqRepo.getDeviceWheelPositionsForEquipment(10L) } returns mapOf(101L to WheelPosition.FRONT)
        every { mockEqRepo.getDeviceWheelPositionsForEquipment(20L) } returns mapOf(202L to WheelPosition.REAR)
        every { mockEqRepo.getDeviceIdsForEquipment(10L) } returns listOf(101L)
        every { mockEqRepo.getDeviceIdsForEquipment(20L) } returns listOf(202L)
        EquipmentRepository.resetForTesting(mockEqRepo)

        val repo = BANALServiceRepository.getInstance(mockContext)
        // Wait for init refresh to settle
        assertTrue("Init refresh must run", initDone.await(3, TimeUnit.SECONDS))

        // Seed wheel position and verify concurrent reader never sees empty map during swaps
        repo.setCachedWheelPosition(202L, WheelPosition.REAR, 20L)
        val sawEmpty = AtomicBoolean(false)
        val stopReader = AtomicBoolean(false)
        val readerThread = Thread {
            while (!stopReader.get()) {
                if (cachedActiveWheelPositions(repo).isEmpty()) sawEmpty.set(true)
            }
        }
        readerThread.start()

        // Launch slow refresh #1 (will resolve bike10)
        repo.refreshWheelPositionsCache()
        assertTrue("Slow refresh must enter IO", slowEntered.await(5, TimeUnit.SECONDS))

        // While slow refresh #1 is in flight, seed newer position (bumps generation)
        repo.setCachedWheelPosition(303L, WheelPosition.FRONT, 30L)
        assertEquals(WheelPosition.FRONT, cachedActiveWheelPositions(repo)[303L])
        assertEquals(30L, activeEquipmentIdField(repo))

        // Release slow refresh #1 — stale generation MUST NOT overwrite seeded 303L / bike 30L
        releaseSlow.countDown()
        kotlinx.coroutines.runBlocking {
            kotlinx.coroutines.withTimeout(5_000L) {
                backgroundIoJobsSet(repo).forEach { it.join() }
            }
        }
        stopReader.set(true)
        readerThread.join(2_000L)

        assertFalse("Atomic immutable map swap must NEVER expose an empty-map window", sawEmpty.get())
        assertEquals(WheelPosition.FRONT, cachedActiveWheelPositions(repo)[303L])
        assertEquals(30L, activeEquipmentIdField(repo))
        assertNull("Stale refresh must not overwrite cache with bike 10's wheel", cachedActiveWheelPositions(repo)[101L])
    }

    @Test
    @Tst("TST-STB-045.3")
    fun refreshActiveSportTypeId_generationGuardRejectsStaleIoAfterSynchronousUserLock() {
        val ioEntered = CountDownLatch(1)
        val releaseIo = CountDownLatch(1)
        val mockDiscovery = mockk<EquipmentAndSportTypeDiscoveryManager>(relaxed = true)
        every { mockDiscovery.resolveLiveLinkedSportTypeId(any(), any()) } answers {
            ioEntered.countDown()
            releaseIo.await(5, TimeUnit.SECONDS)
            42L
        }
        mockkObject(EquipmentAndSportTypeDiscoveryManager.Companion)
        every { EquipmentAndSportTypeDiscoveryManager.getInstance(any()) } returns mockDiscovery

        val repo = BANALServiceRepository.getInstance(mockContext)

        val autoBinder = mockk<BANALService.BANALServiceComm>(relaxed = true)
        every { autoBinder.userSelectedBSportType } returns null
        every { autoBinder.databaseIdsOfActiveRemoteDevices } returns listOf(10L)
        every { autoBinder.bSportType } returns BSportType.BIKE

        val lockedBinder = mockk<BANALService.BANALServiceComm>(relaxed = true)
        every { lockedBinder.userSelectedBSportType } returns BSportType.RUN
        every { lockedBinder.explicitUserSelectedSportTypeId } returns 7L
        every { lockedBinder.sportTypeId } returns 7L
        every { lockedBinder.databaseIdsOfActiveRemoteDevices } returns listOf(10L)
        every { lockedBinder.bSportType } returns BSportType.RUN

        // Launch slow async sport-type discovery (will resolve 42L)
        invokeRefreshActiveSportTypeId(repo, autoBinder, force = true)
        assertTrue("Async discovery must start", ioEntered.await(5, TimeUnit.SECONDS))

        // User synchronously locks sport type to 7L (bumps generation BEFORE early return)
        invokeRefreshActiveSportTypeId(repo, lockedBinder, force = true)
        assertEquals(7L, repo.activeSportTypeId.value)

        // Release slow IO — stale 42L MUST NOT overwrite 7L
        releaseIo.countDown()
        kotlinx.coroutines.runBlocking {
            kotlinx.coroutines.withTimeout(5_000L) {
                backgroundIoJobsSet(repo).forEach { it.join() }
            }
        }
        assertEquals("Stale IO must not overwrite synchronous user-locked sport type", 7L, repo.activeSportTypeId.value)
    }

    @Test
    @Tst("TST-TRK-104.3")
    fun setUserSelectedSportTypeId_andBaseOnlySensorRefinement_respectExplicitVsBasePrecedence_tstTrk104_3() {
        val mockDiscovery = mockk<EquipmentAndSportTypeDiscoveryManager>(relaxed = true)
        every { mockDiscovery.resolveLiveLinkedSportTypeId(setOf(20L), BSportType.BIKE, true) } returns 5L
        mockkObject(EquipmentAndSportTypeDiscoveryManager.Companion)
        every { EquipmentAndSportTypeDiscoveryManager.getInstance(any()) } returns mockDiscovery

        val repo = BANALServiceRepository.getInstance(mockContext)
        val binder = mockk<BANALService.BANALServiceComm>(relaxed = true)
        val binderField = BANALServiceRepository::class.java.getDeclaredField("_serviceBinder").apply {
            isAccessible = true
        }
        @Suppress("UNCHECKED_CAST")
        (binderField.get(repo) as kotlinx.coroutines.flow.MutableStateFlow<BANALService.BANALServiceComm?>).value = binder

        // 1. Explicit detailed selection locks activeSportTypeId + explicitUserSportTypeId & calls binder
        repo.setUserSelectedSportTypeId(6L)
        assertEquals(6L, repo.explicitUserSportTypeId.value)
        assertEquals(6L, repo.activeSportTypeId.value)
        assertTrue(repo.isUserSportLocked.value)
        io.mockk.verify(exactly = 1) { binder.setUserSelectedSportTypeId(6L) }

        // 2. Base-only BIKE lock with connected MTB sensor refines activeSportTypeId to 5L via 3-arg resolver
        every { binder.userSelectedBSportType } returns BSportType.BIKE
        every { binder.explicitUserSelectedSportTypeId } returns -1L
        every { binder.databaseIdsOfActiveRemoteDevices } returns listOf(20L)
        every { binder.bSportType } returns BSportType.BIKE
        repo.setUserSelectedSportType(BSportType.BIKE)
        assertNull(repo.explicitUserSportTypeId.value)

        invokeRefreshActiveSportTypeId(repo, binder, force = true)
        kotlinx.coroutines.runBlocking {
            kotlinx.coroutines.withTimeout(5_000L) {
                backgroundIoJobsSet(repo).forEach { it.join() }
            }
        }
        assertEquals(5L, repo.activeSportTypeId.value)

        // 3. Base-only BIKE lock without connected sensors leaves activeSportTypeId == null (Tier-2 BIKE)
        every { binder.databaseIdsOfActiveRemoteDevices } returns emptyList()
        invokeRefreshActiveSportTypeId(repo, binder, force = true)
        assertNull(repo.activeSportTypeId.value)
    }

    @Test
    @Tst("TST-STB-045.3")
    fun refreshWheelPositionsCache_andRefreshActiveSportTypeId_rethrowCancellationException() {
        val initWheelDone = CountDownLatch(1)
        val wheelEntered = CountDownLatch(1)
        val wheelRelease = CountDownLatch(1)
        val wheelCall = AtomicInteger(0)
        val mockEqRepo = mockk<EquipmentRepository>(relaxed = true)
        every { mockEqRepo.equipmentList } answers {
            if (wheelCall.incrementAndGet() >= 2) {
                wheelEntered.countDown()
                wheelRelease.await(5, TimeUnit.SECONDS)
                throw CancellationException("Wheel refresh cancelled")
            }
            initWheelDone.countDown()
            emptyList()
        }
        EquipmentRepository.resetForTesting(mockEqRepo)

        val repo = BANALServiceRepository.getInstance(mockContext)
        assertTrue("Init wheel call must complete", initWheelDone.await(3, TimeUnit.SECONDS))

        val wheelCancelled = AtomicBoolean(false)
        val wheelDone = CountDownLatch(1)
        repo.refreshWheelPositionsCache()
        assertTrue("Wheel refresh must enter IO", wheelEntered.await(5, TimeUnit.SECONDS))
        val wheelJob = backgroundIoJobsSet(repo).first { it.isActive }
        wheelJob.invokeOnCompletion { cause ->
            if (cause is CancellationException) wheelCancelled.set(true)
            wheelDone.countDown()
        }
        wheelRelease.countDown()
        assertTrue(wheelDone.await(5, TimeUnit.SECONDS))
        assertTrue("Wheel cache refresh must rethrow CancellationException", wheelCancelled.get())

        val sportEntered = CountDownLatch(1)
        val sportRelease = CountDownLatch(1)
        val sportCancelled = AtomicBoolean(false)
        val sportDone = CountDownLatch(1)
        val mockDiscovery = mockk<EquipmentAndSportTypeDiscoveryManager>(relaxed = true)
        every { mockDiscovery.resolveLiveLinkedSportTypeId(any(), any()) } answers {
            sportEntered.countDown()
            sportRelease.await(5, TimeUnit.SECONDS)
            throw CancellationException("Sport discovery cancelled")
        }
        mockkObject(EquipmentAndSportTypeDiscoveryManager.Companion)
        every { EquipmentAndSportTypeDiscoveryManager.getInstance(any()) } returns mockDiscovery

        val autoBinder = mockk<BANALService.BANALServiceComm>(relaxed = true)
        every { autoBinder.userSelectedBSportType } returns null
        every { autoBinder.databaseIdsOfActiveRemoteDevices } returns listOf(15L)
        every { autoBinder.bSportType } returns BSportType.BIKE

        invokeRefreshActiveSportTypeId(repo, autoBinder, force = true)
        assertTrue("Sport discovery must enter IO", sportEntered.await(5, TimeUnit.SECONDS))
        val sportJob = backgroundIoJobsSet(repo).first { it.isActive }
        sportJob.invokeOnCompletion { cause ->
            if (cause is CancellationException) sportCancelled.set(true)
            sportDone.countDown()
        }
        sportRelease.countDown()
        assertTrue(sportDone.await(5, TimeUnit.SECONDS))
        assertTrue("Sport type refresh must rethrow CancellationException", sportCancelled.get())
    }

    @Test
    @Tst("TST-STB-045.3")
    fun pollBinderTick_rejectsNullIslandNaNInfinityAndOutOfRangeGpsCoordinates() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(testDispatcher)
        BANALServiceRepository.setDispatcherForTesting(testDispatcher)

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.getTrackingMode() } returns TrackingMode.TRACKING
        every { TrainingApplication.wasAutoPaused() } returns false

        val repo = BANALServiceRepository.getInstance(mockContext)
        val coords = listOf(
            0.0 to 0.0,
            1e-6 to -1e-6,
            Double.NaN to 11.58,
            48.13 to Double.POSITIVE_INFINITY,
            95.0 to 11.58,
            48.13 to -185.0,
            48.1351 to 11.5820
        )
        val idx = AtomicInteger(0)
        val latSensor = mockk<SensorData<Double>>(relaxed = true)
        val lonSensor = mockk<SensorData<Double>>(relaxed = true)
        every { latSensor.value } answers { coords[idx.get().coerceAtMost(coords.lastIndex)].first }
        every { lonSensor.value } answers { coords[idx.get().coerceAtMost(coords.lastIndex)].second }

        val binder = mockk<BANALService.BANALServiceComm>(relaxed = true)
        every { binder.activityType } returns ActivityType.BIKE_POWER
        every { binder.bSportType } returns BSportType.BIKE
        every { binder.allFilteredSensorData } returns emptyList()
        every { binder.getBestSensorData(SensorType.LATITUDE) } returns latSensor
        every { binder.getBestSensorData(SensorType.LONGITUDE) } returns lonSensor

        try {
            binderFlow(repo).value = binder
            runCurrent()
            // First 6 coordinates are all invalid (Null-Island, NaN, Infinity, out-of-range)
            for (step in 1 until 6) {
                assertNull("Invalid coord ${coords[step - 1]} must be rejected", repo.currentLocation.value)
                assertTrue("Invalid coord must not enter track", repo.currentTrack.value.isEmpty())
                idx.set(step)
                advanceTimeBy(1000L)
                runCurrent()
            }
            assertNull(repo.currentLocation.value)
            assertTrue(repo.currentTrack.value.isEmpty())

            // 7th coordinate is authentic Munich GPS fix
            idx.set(6)
            advanceTimeBy(1000L)
            runCurrent()
            assertEquals(LatLng(48.1351, 11.5820), repo.currentLocation.value)
            assertEquals(listOf(LatLng(48.1351, 11.5820)), repo.currentTrack.value)
        } finally {
            binderFlow(repo).value = null
            runCurrent()
        }
    }

    @Test
    @Tst("TST-STB-045.3")
    fun sparklineMatching_prevents32BitHashCollisionAndRejectsNonFiniteValues() {
        val repo = BANALServiceRepository.getInstance(mockContext)
        // Classic Java 32-bit hashCode collision pair: "Aa".hashCode() == "BB".hashCode() == 2112
        assertEquals("Aa".hashCode(), "BB".hashCode())

        val bufAa = repo.registerSparklineBuffer(
            sensorFieldId = 1L,
            horizonSeconds = 60,
            sensorType = SensorType.HR,
            filterType = FilterType.INSTANTANEOUS,
            filterConstant = 1.0,
            sourceDeviceName = "Aa"
        )
        val bufBb = repo.registerSparklineBuffer(
            sensorFieldId = 2L,
            horizonSeconds = 60,
            sensorType = SensorType.HR,
            filterType = FilterType.INSTANTANEOUS,
            filterConstant = 1.0,
            sourceDeviceName = "BB"
        )

        // Incoming sample for "Aa" must NOT bleed into colliding-hash buffer "BB"
        val updated = repo.updateSparklineBuffers(
            listOf(FilteredSensorData(SensorType.HR, 155.0, "155", "Aa", FilterType.INSTANTANEOUS, 1.0))
        )
        assertTrue(updated)
        assertEquals(listOf(155f), repo.getSparklineSamples(1L))
        assertTrue("Colliding hash device 'BB' must NOT receive 'Aa' sample", repo.getSparklineSamples(2L).isEmpty())

        // Re-registering fieldId=1L with colliding name "BB" must create a fresh buffer (no cross-device reuse)
        val replaced = repo.registerSparklineBuffer(
            sensorFieldId = 1L,
            horizonSeconds = 60,
            sensorType = SensorType.HR,
            filterType = FilterType.INSTANTANEOUS,
            filterConstant = 1.0,
            sourceDeviceName = "BB"
        )
        assertNotSame("Colliding hash with different deviceName must NOT reuse old buffer", bufAa, replaced)
        assertTrue(repo.getSparklineSamples(1L).isEmpty())

        // Non-finite values (NaN, +Inf, -Inf) must be ignored and return false
        val nanUpdated = repo.updateSparklineBuffers(
            listOf(
                FilteredSensorData(SensorType.HR, Double.NaN, "--", "BB", FilterType.INSTANTANEOUS, 1.0),
                FilteredSensorData(SensorType.HR, Double.POSITIVE_INFINITY, "--", "BB", FilterType.INSTANTANEOUS, 1.0),
                FilteredSensorData(SensorType.HR, Double.NEGATIVE_INFINITY, "--", "BB", FilterType.INSTANTANEOUS, 1.0)
            )
        )
        assertFalse("Non-finite values must return false (no spurious _sparklineTick)", nanUpdated)
        assertTrue(repo.getSparklineSamples(2L).isEmpty())
        assertSame(bufBb, repo.getSparklineBuffer(2L))

        // NaN filterConstant structural parity
        val nanReg1 = repo.registerSparklineBuffer(
            sensorFieldId = 3L,
            horizonSeconds = 60,
            sensorType = SensorType.SLOPE,
            filterType = FilterType.EXPONENTIAL_SMOOTHING,
            filterConstant = Double.NaN,
            sourceDeviceName = null
        )
        val nanReg2 = repo.registerSparklineBuffer(
            sensorFieldId = 3L,
            horizonSeconds = 60,
            sensorType = SensorType.SLOPE,
            filterType = FilterType.EXPONENTIAL_SMOOTHING,
            filterConstant = Double.NaN,
            sourceDeviceName = null
        )
        assertSame("NaN filterConstant must match structurally on re-registration", nanReg1, nanReg2)
        assertTrue(
            repo.updateSparklineBuffers(
                listOf(FilteredSensorData(SensorType.SLOPE, 6.5, "6.5", null, FilterType.EXPONENTIAL_SMOOTHING, Double.NaN))
            )
        )
        assertEquals(listOf(6.5f), repo.getSparklineSamples(3L))
    }

    @Test
    @Tst("TST-STB-045.3")
    fun applyRetroactiveAltitudeCorrection_caseBRespectsT0MsAndT1MsAndRejectsInvalidDeltas() {
        val repo = BANALServiceRepository.getInstance(mockContext)
        currentPathPointsFlow(repo).value = listOf(
            PathPoint(distance = 0.0, latLng = LatLng(48.0, 11.0), altitude = 500.0, timeSec = 0L),
            PathPoint(distance = 100.0, latLng = LatLng(48.001, 11.0), altitude = 500.0, timeSec = 10L),
            PathPoint(distance = 200.0, latLng = LatLng(48.002, 11.0), altitude = 500.0, timeSec = 20L),
            PathPoint(distance = 300.0, latLng = LatLng(48.003, 11.0), altitude = 500.0, timeSec = 30L),
            PathPoint(distance = 400.0, latLng = LatLng(48.004, 11.0), altitude = 500.0, timeSec = 40L)
        )
        repo.recordPathPointTimestampForTesting(0.0, 1_000L)
        repo.recordPathPointTimestampForTesting(100.0, 2_000L)
        repo.recordPathPointTimestampForTesting(200.0, 2_500L)
        repo.recordPathPointTimestampForTesting(300.0, 3_000L)
        repo.recordPathPointTimestampForTesting(400.0, 4_000L)

        // Reject NaN, Infinity, and > 500m offsets
        repo.applyRetroactiveAltitudeCorrection(Double.NaN, 2_000L, 3_000L)
        repo.applyRetroactiveAltitudeCorrection(Double.POSITIVE_INFINITY, 2_000L, 3_000L)
        repo.applyRetroactiveAltitudeCorrection(501.0, 2_000L, 3_000L)
        assertEquals(listOf(500.0, 500.0, 500.0, 500.0, 500.0), repo.currentPathPoints.value.map { it.altitude })

        // Case B piecewise-linear drift strictly across [2_000L, 3_000L]
        repo.applyRetroactiveAltitudeCorrection(deltaOffset = 20.0, t0Ms = 2_000L, t1Ms = 3_000L)
        val afterCaseB = repo.currentPathPoints.value.map { it.altitude!! }
        assertEquals(500.0, afterCaseB[0], 0.001) // t=1000 <= t0 -> 0%
        assertEquals(500.0, afterCaseB[1], 0.001) // t=2000 == t0 -> 0%
        assertEquals(510.0, afterCaseB[2], 0.001) // t=2500 midpoint -> 50% (+10m)
        assertEquals(520.0, afterCaseB[3], 0.001) // t=3000 == t1 -> 100% (+20m)
        assertEquals(520.0, afterCaseB[4], 0.001) // t=4000 >= t1 -> 100% (+20m)

        // Verify SQLite UTC timestamp parser
        assertTrue(parseWorkoutSampleTimeMs("2026-12-08 05:00:00") > 0L)
        assertEquals(
            parseWorkoutSampleTimeMs("2026-12-08 05:00:00"),
            parseWorkoutSampleTimeMs("2026-12-08T05:00:00Z")
        )
        assertEquals(0L, parseWorkoutSampleTimeMs(null))
        assertEquals(0L, parseWorkoutSampleTimeMs("invalid"))
    }

    @Test
    @Tst("TST-STB-045.3")
    fun clearLapEvent_usesPostValueSafelyFromBackgroundThread() {
        val postedCount = AtomicInteger(0)
        val onMain = ThreadLocal.withInitial { false }
        ArchTaskExecutor.getInstance().setDelegate(object : TaskExecutor() {
            override fun executeOnDiskIO(runnable: Runnable) = runnable.run()
            override fun postToMainThread(runnable: Runnable) {
                postedCount.incrementAndGet()
                val prev = onMain.get()
                onMain.set(true)
                try {
                    runnable.run()
                } finally {
                    onMain.set(prev)
                }
            }
            override fun isMainThread(): Boolean = onMain.get() == true
        })

        val repo = BANALServiceRepository.getInstance(mockContext)
        val failure = AtomicReference<Throwable?>(null)
        val bgThread = Thread {
            try {
                repo.clearLapEvent()
            } catch (t: Throwable) {
                failure.set(t)
            }
        }
        bgThread.start()
        bgThread.join(5_000L)

        assertNull("clearLapEvent() must not throw when invoked off Main thread", failure.get())
        assertTrue("clearLapEvent() must route through postValue(null)", postedCount.get() >= 1)
        assertNull(repo.lapEvent.value)
    }

    // -------------------------------------------------------------------------
    // TST-STB-054.1 / .2 / .3: Foreground Host Lease, Bound-Only, Background Stop & Floor (ATT-10622)
    // -------------------------------------------------------------------------

    @Test
    @Tst("TST-STB-054.1", "TST-STB-054.2")
    fun acquireForegroundHostBinding_isIdempotent_rollsBackOnFailure_andNeverCallsStartService() {
        val repo = BANALServiceRepository.getInstance(mockContext)
        every { mockContext.bindService(any<Intent>(), any<ServiceConnection>(), any<Int>()) } returns true

        // 5 repeated foreground resumes must keep refCount == 1 (count=5 regression guard)
        repeat(5) { repo.acquireForegroundHostBinding() }
        assertEquals("Idempotent foreground host lease must stay at 1", 1, bindRefCount(repo))
        verify(exactly = 0) { mockContext.startService(any()) }

        // Release brings refCount to 0 and stops BANALService defensively when idle
        repo.releaseForegroundHostBinding()
        assertEquals(0, bindRefCount(repo))
        verify(atLeast = 1) { mockContext.stopService(any()) }

        // Failed bindService rolls back foregroundHostLeaseActive so next acquire retries cleanly
        every { mockContext.bindService(any<Intent>(), any<ServiceConnection>(), any<Int>()) } returns false
        repo.acquireForegroundHostBinding()
        assertEquals(0, bindRefCount(repo))

        every { mockContext.bindService(any<Intent>(), any<ServiceConnection>(), any<Int>()) } returns true
        repo.acquireForegroundHostBinding()
        assertEquals("Retry after rollback must acquire lease", 1, bindRefCount(repo))
    }

    @Test
    @Tst("TST-STB-054.1", "TST-STB-054.3")
    fun backgroundNotificationStop_resetsLeaseAndSearchFlows_andAllowsForegroundRebind_andEnforcesCrossEpochFloor() {
        val connSlot = slot<ServiceConnection>()
        every { mockContext.bindService(any<Intent>(), capture(connSlot), any<Int>()) } returns true
        val mockBinder = mockk<BANALService.BANALServiceComm>(relaxed = true)

        val repo = BANALServiceRepository.getInstance(mockContext)
        TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
        try {
            repo.acquireForegroundHostBinding()
            connSlot.captured.onServiceConnected(ComponentName("pkg", "cls"), mockBinder)

            // Seed stale searching flows to prove synchronous reset inside releaseServiceConnectionLocked
            val isNewField = BANALServiceRepository::class.java.getDeclaredField("_isSearchingForNewDevices").apply { isAccessible = true }
            val devField = BANALServiceRepository::class.java.getDeclaredField("_searchingForDevice").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            (isNewField.get(repo) as MutableStateFlow<Boolean>).value = true
            @Suppress("UNCHECKED_CAST")
            (devField.get(repo) as MutableStateFlow<String?>).value = "Polar H10"

            // App moves to background while tracking -> remains bound
            repo.onActivityStopped()
            assertEquals(1, bindRefCount(repo))

            // 2a: Notification ACTION_STOP transitions TrackingMode -> READY while backgrounded
            TrainingApplication.setTrackingModeForTesting(TrackingMode.READY)
            val readyIntent = mockk<Intent>(relaxed = true)
            repo.trackingModeReceiver.onReceive(mockContext, readyIntent)

            assertEquals("Background READY must reset bindReferenceCount to 0", 0, bindRefCount(repo))
            assertNull("Binder must be cleared immediately", binderFlow(repo).value)
            assertFalse("isSearchingForNewDevices must reset synchronously on release", repo.isSearchingForNewDevices.value)
            assertNull("searchingForDevice must reset synchronously on release", repo.searchingForDevice.value)

            // Returning to foreground rebinds cleanly because forceUnbind reset foregroundHostLeaseActive
            repo.onActivityStarted()
            repo.acquireForegroundHostBinding()
            assertEquals("Foreground resume after background stop must rebind cleanly (2a)", 1, bindRefCount(repo))
            assertTrue(isBindingFlag(repo))

            // 2b: Cross-epoch HRV ViewModel onCleared() calling unbindFromBANALService() clamps at minCount = 1
            repo.unbindFromBANALService()
            assertEquals("Cross-epoch unbind must clamp at 1 while foregroundHostLeaseActive is true (2b)", 1, bindRefCount(repo))
            assertTrue("Foreground binding must remain alive after stale ViewModel onCleared", isBindingFlag(repo))
        } finally {
            TrainingApplication.setTrackingModeForTesting(TrackingMode.READY)
        }
    }

    @Test
    @Tst("TST-STB-054.2")
    fun unbindWhileTracking_neverCallsStopService() {
        every { mockContext.bindService(any<Intent>(), any<ServiceConnection>(), any<Int>()) } returns true
        TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
        try {
            val repo = BANALServiceRepository.getInstance(mockContext)
            repo.bindToBANALService()
            repo.unbindFromBANALService()
            verify(exactly = 0) { mockContext.stopService(any()) }
        } finally {
            TrainingApplication.setTrackingModeForTesting(TrackingMode.READY)
        }
    }
}
