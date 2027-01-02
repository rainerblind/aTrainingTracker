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
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.filters.FilterType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesRepository
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutTelemetrySample
import com.atrainingtracker.trainingtracker.geo.PathPoint
import com.atrainingtracker.trainingtracker.testing.Tst
import com.google.android.gms.maps.model.LatLng
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.Runs
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Pure-JVM behavioral unit tests for [BANALServiceRepository] covering breadcrumb purging,
 * force-unbind & reference-counted disconnect lifecycle, immediate sport-type sync,
 * and mid-workout telemetry/sparkline rehydration
 * (`REQ-TRK-049`, `REQ-TRK-080`, `REQ-MAP-045`, `REQ-ARC-014.1`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BANALServiceRepositoryTest {

    private lateinit var mockContext: Context

    @Before
    fun setUp() {
        ArchTaskExecutor.getInstance().setDelegate(object : TaskExecutor() {
            override fun executeOnDiskIO(runnable: Runnable) = runnable.run()
            override fun postToMainThread(runnable: Runnable) = runnable.run()
            override fun isMainThread(): Boolean = true
        })

        mockkStatic(Log::class)
        every { Log.v(any<String>(), any<String>()) } returns 0
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any<Throwable>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any<Throwable>()) } returns 0

        mockContext = mockk(relaxed = true)
        every { mockContext.applicationContext } returns mockContext

        TrainingApplication.setTrackingModeForTesting(TrackingMode.READY)
        BANALServiceRepository.resetForTesting(null)
        EquipmentRepository.resetForTesting(null)
    }

    @After
    fun tearDown() {
        BANALServiceRepository.resetForTesting(null)
        EquipmentRepository.resetForTesting(null)
        TrainingApplication.setTrackingModeForTesting(TrackingMode.READY)
        TrainingApplication.setActiveWorkoutIdForTesting(-1L)
        ArchTaskExecutor.getInstance().setDelegate(null)
        Dispatchers.resetMain()
        unmockkAll()
    }

    @Test
    @Tst("TST-TRK-049.1", "TST-ARC-014.1")
    fun testClearBreadcrumbs_clearsTrackPathPointsSparklinesAndRehydrationCache() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(testDispatcher)
        BANALServiceRepository.setDispatcherForTesting(testDispatcher)

        TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
        val repo = BANALServiceRepository.getInstance(mockContext)
        val mockSamplesRepo = mockk<WorkoutSamplesRepository>(relaxed = true)
        coEvery { mockSamplesRepo.getSamples("workout_clear_cache") } returns listOf(
            WorkoutTelemetrySample(
                sampleIdx = 1L,
                timeString = "2026-12-31 10:00:00",
                latitude = 48.137,
                longitude = 11.575,
                altitude = 510.0,
                distanceMeters = 0.0
            )
        )
        repo.setWorkoutSamplesRepositoryForTesting(mockSamplesRepo)
        runBlocking { repo.rehydrateActiveWorkoutTelemetry("workout_clear_cache") }
        assertNotNull(
            "rehydration cache must be populated prior to clearBreadcrumbs",
            repo.trackRehydrationCoordinator.getCachedRehydrationSamples()
        )

        repo._currentTrack.value = listOf(LatLng(48.137, 11.575), LatLng(48.138, 11.576))
        repo._currentPathPoints.value = listOf(
            PathPoint(0.0, LatLng(48.137, 11.575), 510.0),
            PathPoint(120.0, LatLng(48.138, 11.576), 515.0)
        )
        val buffer = repo.registerSparklineBuffer(
            sensorFieldId = 11L,
            horizonSeconds = 60,
            sensorType = SensorType.HR,
            filterType = FilterType.INSTANTANEOUS,
            filterConstant = 1.0,
            sourceDeviceName = null
        )
        buffer.addSample(142f)

        repo.clearBreadcrumbs()

        assertTrue("clearBreadcrumbs must empty currentTrack", repo.currentTrack.value.isEmpty())
        assertTrue("clearBreadcrumbs must empty currentPathPoints", repo.currentPathPoints.value.isEmpty())
        assertTrue("clearBreadcrumbs must clear sparklines", repo.getSparklineSamples(11L).isEmpty())
        assertNull("clearBreadcrumbs must clear rehydration cache", repo.trackRehydrationCoordinator.getCachedRehydrationSamples())
    }

    @Test
    @Tst("TST-TRK-049.1", "TST-ARC-014.1")
    fun testTrackingModeReceiver_clearsBreadcrumbsAndUpdatesModeOnReady() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(testDispatcher)
        BANALServiceRepository.setDispatcherForTesting(testDispatcher)

        TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
        val repo = BANALServiceRepository.getInstance(mockContext)
        repo._currentTrack.value = listOf(LatLng(48.137, 11.575))
        repo._currentPathPoints.value = listOf(PathPoint(0.0, LatLng(48.137, 11.575), 510.0))

        TrainingApplication.setTrackingModeForTesting(TrackingMode.READY)
        val readyIntent = mockk<Intent>(relaxed = true)
        every { readyIntent.getBooleanExtra(TrainingApplication.EXTRA_WAS_AUTO_PAUSED, false) } returns false
        repo.trackingModeReceiver.onReceive(mockContext, readyIntent)

        assertEquals(TrackingMode.READY, repo.trackingMode.value)
        assertTrue("READY broadcast must clear breadcrumbs", repo.currentTrack.value.isEmpty())
        assertTrue("READY broadcast must clear elevation path points", repo.currentPathPoints.value.isEmpty())
    }

    @Test
    @Tst("TST-TRK-049.2", "TST-ARC-014.1")
    fun testForceUnbindFromBANALService_resetsReferenceCountClearsBinderAndUnbinds() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(testDispatcher)
        BANALServiceRepository.setDispatcherForTesting(testDispatcher)

        val connSlot = slot<ServiceConnection>()
        every { mockContext.bindService(any<Intent>(), capture(connSlot), any<Int>()) } returns true
        every { mockContext.unbindService(any<ServiceConnection>()) } just Runs

        val repo = BANALServiceRepository.getInstance(mockContext)
        repo.bindToBANALService()
        repo.bindToBANALService()
        assertEquals(2, repo.bindReferenceCount)

        val mockBinder = mockk<BANALService.BANALServiceComm>(relaxed = true)
        connSlot.captured.onServiceConnected(ComponentName("pkg", "cls"), mockBinder)
        runCurrent()
        assertTrue(repo.isServiceConnected.value)

        repo.forceUnbindFromBANALService()
        runCurrent()

        assertEquals("forceUnbind must reset bindReferenceCount to 0", 0, repo.bindReferenceCount)
        assertNull("forceUnbind must clear binder flow", repo._serviceBinder.value)
        assertFalse("forceUnbind must mark service disconnected", repo.isServiceConnected.value)
        verify(exactly = 1) { mockContext.unbindService(connSlot.captured) }
    }

    @Test
    @Tst("TST-TRK-049.2", "TST-ARC-014.1")
    fun testUnbindFromBANALService_referenceCountsAndStopsServiceOnlyWhenLastCallerUnbinds() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(testDispatcher)
        BANALServiceRepository.setDispatcherForTesting(testDispatcher)

        val connSlot = slot<ServiceConnection>()
        every { mockContext.bindService(any<Intent>(), capture(connSlot), any<Int>()) } returns true
        every { mockContext.unbindService(any<ServiceConnection>()) } just Runs
        every { mockContext.stopService(any<Intent>()) } returns true

        val repo = BANALServiceRepository.getInstance(mockContext)
        repo.bindToBANALService()
        repo.bindToBANALService()
        connSlot.captured.onServiceConnected(
            ComponentName("pkg", "cls"),
            mockk<BANALService.BANALServiceComm>(relaxed = true)
        )
        runCurrent()

        repo.unbindFromBANALService()
        assertEquals(1, repo.bindReferenceCount)
        assertTrue("Service must stay connected while 1 reference remains", repo.isServiceConnected.value)
        verify(exactly = 0) { mockContext.unbindService(any()) }

        repo.unbindFromBANALService()
        runCurrent()
        assertEquals(0, repo.bindReferenceCount)
        assertFalse("Last unbind must disconnect service", repo.isServiceConnected.value)
        verify(exactly = 1) { mockContext.unbindService(connSlot.captured) }
        verify(exactly = 1) { mockContext.stopService(any()) }
    }

    @Test
    @Tst("TST-MAP-047", "TST-ARC-014.1")
    fun testSetUserSelectedSportType_updatesBSportTypeImmediatelyAndForwardsToBinder() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(testDispatcher)
        BANALServiceRepository.setDispatcherForTesting(testDispatcher)

        val repo = BANALServiceRepository.getInstance(mockContext)
        val mockBinder = mockk<BANALService.BANALServiceComm>(relaxed = true)
        every { mockBinder.bSportType } returns BSportType.UNKNOWN
        repo._serviceBinder.value = mockBinder
        runCurrent()

        repo.setUserSelectedSportType(BSportType.BIKE)
        assertEquals(BSportType.BIKE, repo.bSportType.value)
        assertTrue(repo.isUserSportLocked.value)
        assertNull(repo.explicitUserSportTypeId.value)
        verify(exactly = 1) { mockBinder.setUserSelectedSportType(BSportType.BIKE) }

        repo.setUserSelectedSportType(BSportType.RUN)
        assertEquals(BSportType.RUN, repo.bSportType.value)
        verify(exactly = 1) { mockBinder.setUserSelectedSportType(BSportType.RUN) }

        repo.clearUserSelectedSportType()
        assertFalse(repo.isUserSportLocked.value)
        assertEquals(BSportType.UNKNOWN, repo.bSportType.value)
        verify(exactly = 1) { mockBinder.clearUserSelectedSportType() }

        repo._serviceBinder.value = null
        runCurrent()
    }

    @Test
    @Tst("TST-TRK-080.1", "TST-ARC-014.1")
    fun testRehydrationGating_skipsReadyOrPopulatedTrack_andTriggersOnceWhenActiveAndEmpty() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(testDispatcher)
        BANALServiceRepository.setDispatcherForTesting(testDispatcher)

        mockkStatic(WorkoutSummariesDatabaseManager::class)
        val mockSummaries = mockk<WorkoutSummariesDatabaseManager>(relaxed = true)
        every { WorkoutSummariesDatabaseManager.getInstance(any()) } returns mockSummaries
        every { mockSummaries.getBaseFileName(55L) } returns "workout_55"

        val mockSamplesRepo = mockk<WorkoutSamplesRepository>(relaxed = true)
        val fetchedLatch = CountDownLatch(1)
        coEvery { mockSamplesRepo.getSamples("workout_55") } answers {
            fetchedLatch.countDown()
            listOf(
                WorkoutTelemetrySample(
                    sampleIdx = 1L,
                    timeString = "2026-12-31 10:00:00",
                    latitude = 48.137,
                    longitude = 11.575,
                    altitude = 520.0,
                    distanceMeters = 50.0,
                    heartRate = 140,
                    powerWatts = 200.0,
                    speedMps = 6.5,
                    cadenceRpm = 85.0
                )
            )
        }

        // 1. READY mode must never trigger DB rehydration
        TrainingApplication.setTrackingModeForTesting(TrackingMode.READY)
        val repo = BANALServiceRepository.getInstance(mockContext)
        repo.setWorkoutSamplesRepositoryForTesting(mockSamplesRepo)
        repo.checkAndTriggerRehydration()
        coVerify(exactly = 0) { mockSamplesRepo.getSamples(any()) }

        // 2. Populated currentTrack during TRACKING must skip rehydration
        TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
        TrainingApplication.setActiveWorkoutIdForTesting(55L)
        repo._currentTrack.value = listOf(LatLng(48.1, 11.5))
        repo.checkAndTriggerRehydration()
        coVerify(exactly = 0) { mockSamplesRepo.getSamples(any()) }

        // 3. Empty track in PAUSED mode triggers async rehydration and caches samples
        repo._currentTrack.value = emptyList()
        TrainingApplication.setTrackingModeForTesting(TrackingMode.PAUSED)
        repo.checkAndTriggerRehydration()
        assertTrue("Rehydration query must run in PAUSED mode with empty track", fetchedLatch.await(5, TimeUnit.SECONDS))
        BANALServiceRepository.resetForTesting(null)
        coVerify(exactly = 1) { mockSamplesRepo.getSamples("workout_55") }

        // 4. clearSparklinesAndCache resets cached samples
        val repo2 = BANALServiceRepository.getInstance(mockContext)
        repo2.setWorkoutSamplesRepositoryForTesting(mockSamplesRepo)
        TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
        runBlocking { repo2.rehydrateActiveWorkoutTelemetry("workout_55") }
        assertNotNull(repo2.trackRehydrationCoordinator.getCachedRehydrationSamples())
        repo2.clearSparklineBuffers()
        assertNull(repo2.trackRehydrationCoordinator.getCachedRehydrationSamples())
    }

    @Test
    @Tst("TST-TRK-080.2", "TST-ARC-014.1")
    fun testRehydrateActiveWorkoutTelemetry_filtersNullIslandAndMergesMonotonically() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(testDispatcher)
        BANALServiceRepository.setDispatcherForTesting(testDispatcher)

        TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
        val repo = BANALServiceRepository.getInstance(mockContext)
        val mockSamplesRepo = mockk<WorkoutSamplesRepository>(relaxed = true)
        coEvery { mockSamplesRepo.getSamples("workout_80_2") } returns listOf(
            WorkoutTelemetrySample(
                sampleIdx = 1L,
                timeString = "2026-12-31 10:00:00",
                latitude = 0.0,
                longitude = 0.0,
                altitude = 500.0,
                distanceMeters = 0.0
            ),
            WorkoutTelemetrySample(
                sampleIdx = 2L,
                timeString = "2026-12-31 10:00:05",
                latitude = 48.135,
                longitude = 11.580,
                altitude = 520.0,
                distanceMeters = 50.0
            ),
            WorkoutTelemetrySample(
                sampleIdx = 3L,
                timeString = "2026-12-31 10:00:10",
                latitude = 48.136,
                longitude = 11.581,
                altitude = Double.NaN,
                distanceMeters = 100.0
            )
        )
        repo.setWorkoutSamplesRepositoryForTesting(mockSamplesRepo)

        // Pre-seed live tail point with overlap at distance=100m and newer point at 150m
        repo._currentTrack.value = listOf(LatLng(48.136, 11.581), LatLng(48.137, 11.582))
        repo._currentPathPoints.value = listOf(
            PathPoint(distance = 100.0, latLng = LatLng(48.136, 11.581), altitude = 525.0),
            PathPoint(distance = 150.0, latLng = LatLng(48.137, 11.582), altitude = 530.0)
        )

        runBlocking {
            repo.rehydrateActiveWorkoutTelemetry("workout_80_2")
        }

        // Null-Island (0.0, 0.0) excluded; boundary duplicate (48.136, 11.581) deduplicated
        assertEquals(
            listOf(LatLng(48.135, 11.580), LatLng(48.136, 11.581), LatLng(48.137, 11.582)),
            repo.currentTrack.value
        )
        val distances = repo.currentPathPoints.value.map { it.distance }
        assertEquals(listOf(50.0, 100.0, 150.0), distances)
        assertNull("Non-finite altitude must map to null", repo.currentPathPoints.value[1].altitude)
    }

    @Test
    @Tst("TST-TRK-080.4", "TST-ARC-014.1")
    fun testSparklineRehydration_backfillsRegisteredAndLateBuffersSynchronized() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(testDispatcher)
        BANALServiceRepository.setDispatcherForTesting(testDispatcher)

        TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
        val repo = BANALServiceRepository.getInstance(mockContext)
        val mockSamplesRepo = mockk<WorkoutSamplesRepository>(relaxed = true)
        coEvery { mockSamplesRepo.getSamples("workout_80_4") } returns listOf(
            WorkoutTelemetrySample(
                sampleIdx = 1L,
                timeString = "2026-12-31 10:00:00",
                latitude = 48.135,
                longitude = 11.580,
                altitude = 520.0,
                distanceMeters = 50.0,
                heartRate = 135,
                powerWatts = 190.0
            ),
            WorkoutTelemetrySample(
                sampleIdx = 2L,
                timeString = "2026-12-31 10:00:01",
                latitude = 48.136,
                longitude = 11.581,
                altitude = 521.0,
                distanceMeters = 60.0,
                heartRate = 145,
                powerWatts = 210.0
            )
        )
        repo.setWorkoutSamplesRepositoryForTesting(mockSamplesRepo)

        // Buffer registered BEFORE rehydration
        repo.registerSparklineBuffer(
            sensorFieldId = 1L,
            horizonSeconds = 60,
            sensorType = SensorType.HR,
            filterType = FilterType.INSTANTANEOUS,
            filterConstant = 1.0,
            sourceDeviceName = null
        )

        runBlocking {
            repo.rehydrateActiveWorkoutTelemetry("workout_80_4")
        }

        assertEquals(listOf(135f, 145f), repo.getSparklineSamples(1L))

        // Buffer registered AFTER rehydration must backfill from cachedRehydrationSamples
        repo.registerSparklineBuffer(
            sensorFieldId = 2L,
            horizonSeconds = 60,
            sensorType = SensorType.POWER,
            filterType = FilterType.INSTANTANEOUS,
            filterConstant = 1.0,
            sourceDeviceName = null
        )
        assertEquals(listOf(190f, 210f), repo.getSparklineSamples(2L))
    }

    @Test
    @Tst("TST-FIL-104.2")
    fun testCurrentDemAltitude_pollsBinderForCurrentLocationAndClearsOnNullOrDisconnect_tstFil104_2() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(testDispatcher)
        BANALServiceRepository.setDispatcherForTesting(testDispatcher)

        val repo = BANALServiceRepository.getInstance(mockContext)
        val mockBinder = mockk<BANALService.BANALServiceComm>(relaxed = true)
        every { mockBinder.bSportType } returns BSportType.UNKNOWN
        every { mockBinder.getBestSensorData(SensorType.LATITUDE) } returns null
        every { mockBinder.getBestSensorData(SensorType.LONGITUDE) } returns null
        every { mockBinder.getCurrentDemAltitude(48.66, 9.07) } returns 451.5

        // 1. Binder connected with null location -> currentDemAltitude remains null
        repo._serviceBinder.value = mockBinder
        runCurrent()
        assertNull("Null location must keep currentDemAltitude null", repo.currentDemAltitude.value)

        // 2. Valid location arrives on next 1-Hz poll tick -> currentDemAltitude populates from binder
        val latData = mockk<com.atrainingtracker.banalservice.sensor.SensorData<Double>>(relaxed = true)
        val lonData = mockk<com.atrainingtracker.banalservice.sensor.SensorData<Double>>(relaxed = true)
        every { latData.value } returns 48.66
        every { lonData.value } returns 9.07
        every { mockBinder.getBestSensorData(SensorType.LATITUDE) } returns latData
        every { mockBinder.getBestSensorData(SensorType.LONGITUDE) } returns lonData
        testScheduler.advanceTimeBy(1_001L)
        runCurrent()
        assertEquals(451.5, repo.currentDemAltitude.value!!, 1e-6)

        // 3. Binder disconnect clears currentDemAltitude back to null
        repo._serviceBinder.value = null
        runCurrent()
        assertNull("Binder disconnect must clear currentDemAltitude to null", repo.currentDemAltitude.value)
    }
}
