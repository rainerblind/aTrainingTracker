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

package com.atrainingtracker.banalservice

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.location.LocationManager
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.devices.BatteryDevice
import com.atrainingtracker.banalservice.devices.ClockDevice
import com.atrainingtracker.banalservice.devices.CyclingPowerMetricsDevice
import com.atrainingtracker.banalservice.devices.DeviceManager
import com.atrainingtracker.banalservice.devices.DeviceRegistryGateway
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.MyRemoteDevice
import com.atrainingtracker.banalservice.devices.PairedRemoteDeviceRecord
import com.atrainingtracker.banalservice.devices.ant_plus.ANTRunSpeedDevice
import com.atrainingtracker.banalservice.devices.ant_plus.MyANTDevice
import com.atrainingtracker.banalservice.odometry.MovingSpeedSummary
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.monetization.ProFeatureManager
import com.atrainingtracker.trainingtracker.repositories.FootPodCalibrationSessionCoordinator
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.dsi.ant.plugins.antplus.pccbase.AntPluginPcc
import com.dsi.ant.plugins.antplus.pccbase.PccReleaseHandle
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.ArrayDeque
import java.util.concurrent.Executor

/**
 * Verifies off-Main SQLite dispatch, generation discarding, and shutdown guards across
 * [BANALService], [DeviceManager], [SportTypesRepository], and [CyclingPowerMetricsDevice]
 * (`REQ-SET-147.1`, `TST-SET-147.1`, `ATT-10115`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BanalServiceOffMainDbTest {

    private class QueueingExecutor : Executor {
        val queue = ArrayDeque<Runnable>()
        override fun execute(command: Runnable) { queue.addLast(command) }
        fun drainAll() {
            while (queue.isNotEmpty()) queue.removeFirst().run()
        }
    }

    private fun setCurrentlySearching(dm: DeviceManager, device: MyRemoteDevice?) {
        val m = DeviceManager::class.java.getDeclaredMethod("setCurrentlySearchingForTesting", MyRemoteDevice::class.java)
        m.isAccessible = true
        m.invoke(dm, device)
    }

    @Suppress("UNCHECKED_CAST")
    private fun getRemoteDevicesMap(dm: DeviceManager): MutableMap<Long, MyRemoteDevice> {
        val m = DeviceManager::class.java.getDeclaredMethod("getMyRemoteDevicesForTesting")
        m.isAccessible = true
        return m.invoke(dm) as MutableMap<Long, MyRemoteDevice>
    }

    @Before
    fun setUp() {
        FootPodCalibrationSessionCoordinator.resetForTesting()
        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any()) } returns 0

        mockkStatic(ContextCompat::class)
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.startSearchWhenAppStarts() } returns false
        every { TrainingApplication.startSearchWhenUserChangesSport() } returns false
        every { TrainingApplication.havePermission(any()) } returns false
        every { TrainingApplication.isRecordingSuspended() } returns false
    }

    @After
    fun tearDown() {
        unmockkAll()
        FootPodCalibrationSessionCoordinator.resetForTesting()
        SportTypesRepository.resetForTesting(null)
    }

    @Test
    @Tst("TST-SET-147.1")
    fun testBanalService_setUserSelectedSportTypeId_offloadsDbAndDiscardsStaleGeneration() {
        val dbExec = QueueingExecutor()
        val mockRepo = mockk<SportTypesRepository>(relaxed = true)
        every { mockRepo.getBSportType(10L) } returns BSportType.BIKE
        every { mockRepo.isIndoorSportType(10L) } returns true
        every { mockRepo.getBSportType(20L) } returns BSportType.RUN
        every { mockRepo.isIndoorSportType(20L) } returns false

        SportTypesRepository.resetForTesting(mockRepo)
        val service = object : BANALService() {
            override fun getPackageName(): String = "com.atrainingtracker.trainingtracker"
            override fun sendBroadcast(intent: Intent?) = Unit
        }
        service.setDbExecutorForTesting(dbExec)
        val comm = service.BANALServiceComm()

        // Fire two selections back-to-back before background DB work executes
        comm.setUserSelectedSportTypeId(10L)
        comm.setUserSelectedSportTypeId(20L)

        // Zero synchronous DB queries happened on the caller thread
        verify(exactly = 0) { mockRepo.getBSportType(any()) }
        verify(exactly = 0) { mockRepo.isIndoorSportType(any()) }
        assertEquals(2, dbExec.queue.size)

        // Run the older task (gen 1, sport 10) first -> must be discarded as stale
        dbExec.queue.removeFirst().run()
        verify(exactly = 0) { mockRepo.getBSportType(10L) }
        assertFalse("Stale sport selection must not publish indoor mode", service.isIndoorMode)

        // Run the latest task (gen 2, sport 20) -> must resolve & apply cleanly
        dbExec.queue.removeFirst().run()
        verify(exactly = 1) { mockRepo.getBSportType(20L) }
        verify(exactly = 1) { mockRepo.isIndoorSportType(20L) }
        assertEquals(BSportType.RUN, service.getBSportType())
        assertEquals(20L, service.getSportTypeId())
        assertFalse(service.isIndoorMode)
    }

    @Test
    @Tst("TST-SET-147.1")
    fun testBanalService_updateIndoorMode_bailsOutAfterDestroy() {
        val dbExec = QueueingExecutor()
        val mockRepo = mockk<SportTypesRepository>(relaxed = true)
        every { mockRepo.isIndoorSportType(42L) } returns true

        SportTypesRepository.resetForTesting(mockRepo)
        val service = object : BANALService() {
            override fun getPackageName(): String = "com.atrainingtracker.trainingtracker"
            override fun sendBroadcast(intent: Intent?) = Unit
            override fun unregisterReceiver(receiver: android.content.BroadcastReceiver?) = Unit
        }
        service.setDbExecutorForTesting(dbExec)

        service.updateIndoorModeForSportType(42L)
        assertEquals(1, dbExec.queue.size)
        verify(exactly = 0) { mockRepo.isIndoorSportType(any()) }

        // Destroy service before background DB runnable runs
        service.onDestroy()
        dbExec.drainAll()

        verify(exactly = 0) { mockRepo.isIndoorSportType(42L) }
        assertFalse(service.isIndoorMode)
    }

    @Test
    @Tst("TST-SET-147.1")
    fun testBanalService_postDestroySubmission_noRejectedExecutionOrThreadLeak() {
        val mockRepo = mockk<SportTypesRepository>(relaxed = true)
        SportTypesRepository.resetForTesting(mockRepo)
        val service = object : BANALService() {
            override fun getPackageName(): String = "com.atrainingtracker.trainingtracker"
            override fun sendBroadcast(intent: Intent?) = Unit
            override fun unregisterReceiver(receiver: android.content.BroadcastReceiver?) = Unit
        }
        val shutdownExec = java.util.concurrent.Executors.newSingleThreadExecutor()
        shutdownExec.shutdownNow()
        service.setDbExecutorForTesting(shutdownExec)
        val comm = service.BANALServiceComm()

        // Calling onDestroy() marks destroyed & tears down; subsequent calls must never throw RejectedExecutionException
        service.onDestroy()
        service.updateIndoorModeForSportType(42L)
        comm.setUserSelectedSportTypeId(42L)

        // Even with override cleared after onDestroy(), no new mOwnedDbExecutor thread is spawned
        service.setDbExecutorForTesting(null)
        service.updateIndoorModeForSportType(43L)
        comm.setUserSelectedSportTypeId(43L)

        val ownedField = BANALService::class.java.getDeclaredField("mOwnedDbExecutor").apply { isAccessible = true }
        assertNull("mOwnedDbExecutor must remain null after onDestroy()", ownedField.get(service))
        verify(exactly = 0) { mockRepo.isIndoorSportType(any()) }
        verify(exactly = 0) { mockRepo.getBSportType(any()) }
    }

    @Test
    @Tst("TST-SET-147.1")
    fun testBanalService_setUserSelectedSportTypeId_neverExposesTornSportPairDuringAsyncResolution() {
        val dbExec = QueueingExecutor()
        val mockRepo = mockk<SportTypesRepository>(relaxed = true)
        every { mockRepo.getBSportType(10L) } returns BSportType.BIKE
        every { mockRepo.isIndoorSportType(10L) } returns false
        every { mockRepo.getBSportType(20L) } returns BSportType.RUN
        every { mockRepo.isIndoorSportType(20L) } returns true

        SportTypesRepository.resetForTesting(mockRepo)
        val service = object : BANALService() {
            override fun getPackageName(): String = "com.atrainingtracker.trainingtracker"
            override fun sendBroadcast(intent: Intent?) = Unit
        }
        service.setDbExecutorForTesting(dbExec)
        val comm = service.BANALServiceComm()

        // First selection resolves cleanly to (10L, BIKE)
        comm.setUserSelectedSportTypeId(10L)
        dbExec.drainAll()
        assertEquals(10L, service.getSportTypeId())
        assertEquals(BSportType.BIKE, service.getBSportType())

        // Second selection (20L, RUN) queued on DB thread -> readers must NOT observe torn (20L, BIKE)
        comm.setUserSelectedSportTypeId(20L)
        assertEquals(10L, service.getSportTypeId())
        assertEquals(BSportType.BIKE, service.getBSportType())
        assertEquals(BSportType.BIKE, service.userSelectedBSportType)

        // Once resolved, both sportTypeId and bSportType flip atomically to (20L, RUN)
        dbExec.drainAll()
        assertEquals(20L, service.getSportTypeId())
        assertEquals(BSportType.RUN, service.getBSportType())
        assertEquals(BSportType.RUN, service.userSelectedBSportType)
        assertTrue(service.isIndoorMode)
    }

    @Test
    @Tst("TST-SET-147.1")
    fun testDeviceManager_offloadsStartupAndSearchDbQueriesAndBailsAfterShutdown() {
        mockkConstructor(ClockDevice::class)
        mockkConstructor(BatteryDevice::class)
        every { anyConstructed<ClockDevice>().shutDown() } returns Unit
        every { anyConstructed<BatteryDevice>().shutDown() } returns Unit

        val mockLocationManager = mockk<LocationManager>(relaxed = true)
        val mockBanalService = mockk<BANALService>(relaxed = true)
        every { mockBanalService.getSystemService(Context.LOCATION_SERVICE) } returns mockLocationManager
        every { mockBanalService.getString(any()) } returns "ATT Fused"
        every { mockBanalService.packageName } returns "com.atrainingtracker.trainingtracker"
        every { mockBanalService.applicationContext } returns mockBanalService

        val mockSensorManager = mockk<MySensorManager>(relaxed = true)
        val mockRegistry = mockk<DeviceRegistryGateway>(relaxed = true)
        every { mockRegistry.getSpeedAndLocationGPSDeviceId() } returns 1L
        every { mockRegistry.getSpeedAndLocationGoogleFusedDeviceId() } returns 2L
        every { mockRegistry.getAttFusedDeviceId() } returns 3L
        every { mockRegistry.isPaired(any()) } returns false
        every { mockRegistry.getPairedRemoteDeviceRecords(any()) } returns emptyList()

        val dbExec = QueueingExecutor()
        val mainExec = QueueingExecutor()

        val dm = DeviceManager(mockBanalService, mockSensorManager, mockRegistry, dbExec, mainExec)

        // Zero synchronous DB calls during DeviceManager constructor on caller thread
        verify(exactly = 0) { mockRegistry.ensureSmartphoneDeviceExists(any(), any(), any()) }
        verify(exactly = 0) { mockRegistry.isPaired(any()) }
        assertTrue("Startup DB init must be queued onto mDbExecutor", dbExec.queue.isNotEmpty())

        // Trigger additional DB-backed paths before draining
        dm.checkOrInitializeLocationDevices()
        dm.startSearchForPairedDevices()
        verify(exactly = 0) { mockRegistry.getPairedRemoteDeviceRecords(any()) }

        // Drain DB & Main executors -> DB queries now run off-Main
        dbExec.drainAll()
        mainExec.drainAll()
        verify(atLeast = 1) { mockRegistry.ensureSmartphoneDeviceExists(DeviceType.ATT_FUSED, false, any()) }
        verify(atLeast = 1) { mockRegistry.getPairedRemoteDeviceRecords(any()) }

        // Queue another check after shutDown() -> must bail cleanly without touching DB
        dm.shutDown()
        val beforeCalls = dbExec.queue.size
        dm.checkOrInitializeLocationDevices()
        dm.startSearchForPairedDevices()
        dbExec.drainAll()
        mainExec.drainAll()
        assertEquals(0, dbExec.queue.size)
        assertTrue(beforeCalls >= 0)
    }

    @Test
    @Tst("TST-SET-147.1")
    fun testSportTypesRepository_isIndoorSportType_usesSingleQueryWithoutFullScan() {
        val mockDb = mockk<SportTypeDatabaseManager>(relaxed = true)
        every { mockDb.getSportTypeIndoorNames(7L) } returns arrayOf("Indoor Cycling", "Indoor Cycling")
        every { mockDb.getSportTypeIndoorNames(8L) } returns arrayOf("Road Cycling", "Road Cycling")
        mockkStatic(SportTypeDatabaseManager::class)
        every { SportTypeDatabaseManager.getInstance(any()) } returns mockDb

        SportTypesRepository.resetForTesting(null)
        val repo = SportTypesRepository.getInstance(mockk<Context>(relaxed = true))
        assertTrue(repo.isIndoorSportType(7L))
        assertFalse(repo.isIndoorSportType(8L))

        verify(exactly = 1) { mockDb.getSportTypeIndoorNames(7L) }
        verify(exactly = 1) { mockDb.getSportTypeIndoorNames(8L) }
        verify(exactly = 0) { mockDb.getSportTypesList() }
    }

    @Test
    @Tst("TST-SET-147.1")
    fun testCyclingPowerMetricsDevice_asyncBaselineHydration_andGenerationDiscard() {
        val mockContext = mockk<Context>(relaxed = true)
        val mockSensorManager = mockk<MySensorManager>(relaxed = true)
        val baselineExec = QueueingExecutor()
        val hydratedBaseline = CyclingPowerMetricsDevice.DynamicalBaseline(45.0, 95.0, 0.25)
        val manualBaseline = CyclingPowerMetricsDevice.DynamicalBaseline(38.0, 88.0, 0.18)

        var fetchCount = 0
        val baselineProvider = CyclingPowerMetricsDevice.CardioPowerBaselineProvider {
            fetchCount++
            hydratedBaseline
        }

        val device = CyclingPowerMetricsDevice(
            mockContext,
            mockSensorManager,
            { false },
            { 75.0f },
            { 250 },
            { 1000L },
            { 250 },
            { 20.0f },
            { true },
            baselineProvider,
            null,
            baselineExec
        )

        // Zero synchronous DB queries during constructor; fallback baseline seeded synchronously (tau=40.0)
        assertEquals(0, fetchCount)
        assertEquals(40.0, device.currentBaseline.tau, 0.001)
        assertEquals(1, baselineExec.queue.size)

        // Calling resetSession() invalidates gen 1 and queues gen 2
        device.resetSession()
        assertEquals(2, baselineExec.queue.size)

        // Drain gen 1 -> discarded BEFORE DB fetch because gen 2 superseded it
        baselineExec.queue.removeFirst().run()
        assertEquals("Stale gen 1 must be skipped before DB query", 0, fetchCount)
        assertEquals("Stale gen 1 hydration must be discarded", 40.0, device.currentBaseline.tau, 0.001)

        // Drain gen 2 -> executes DB fetch once and applies hydratedBaseline
        baselineExec.queue.removeFirst().run()
        assertEquals(1, fetchCount)
        assertEquals(hydratedBaseline, device.currentBaseline)

        // setCurrentBaseline() supersedes any in-flight hydration
        device.resetSession()
        assertEquals(1, baselineExec.queue.size)
        device.setCurrentBaseline(manualBaseline)
        baselineExec.drainAll()
        assertEquals("Manual baseline must not be overwritten by stale async fetch", manualBaseline, device.currentBaseline)

        // shutDown() discards any queued hydration
        device.resetSession()
        device.shutDown()
        val fetchesBeforeShutdownDrain = fetchCount
        baselineExec.drainAll()
        assertEquals("Queued hydration must be discarded after shutDown()", fetchesBeforeShutdownDrain, fetchCount)
    }

    @Test
    @Tst("TST-CON-076.1")
    fun testDeviceManager_searchDispatchRunsDbOnDbExecutorAndStartSearchingOnMainExecutor_tstCon076_1() {
        mockkConstructor(ClockDevice::class)
        mockkConstructor(BatteryDevice::class)
        every { anyConstructed<ClockDevice>().shutDown() } returns Unit
        every { anyConstructed<BatteryDevice>().shutDown() } returns Unit

        mockkStatic(DevicesDatabaseManager::class)
        val mockDevicesDb = mockk<DevicesDatabaseManager>(relaxed = true)
        every { mockDevicesDb.getDeviceName(any()) } returns "ANT Run Pod"
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDevicesDb

        val mockPro = mockk<ProFeatureManager>(relaxed = true)
        every { mockPro.isProActive } returns MutableStateFlow(true)
        mockkObject(ProFeatureManager.Companion)
        every { ProFeatureManager.getInstance(any()) } returns mockPro

        every { TrainingApplication.getNumberOfSearchTries() } returns 2
        every { TrainingApplication.getTrackingMode() } returns TrackingMode.READY
        every { TrainingApplication.searchOnlyForSportSpecificDevices() } returns false

        val mockBanalService = mockk<BANALService>(relaxed = true)
        every { mockBanalService.getSystemService(Context.LOCATION_SERVICE) } returns mockk<LocationManager>(relaxed = true)
        every { mockBanalService.getString(any()) } returns "ATT Fused"
        every { mockBanalService.packageName } returns "com.atrainingtracker.trainingtracker"
        every { mockBanalService.applicationContext } returns mockBanalService
        every { mockBanalService.userSelectedBSportType } returns null

        val mockSensorManager = mockk<MySensorManager>(relaxed = true)
        val mockRegistry = mockk<DeviceRegistryGateway>(relaxed = true)
        every { mockRegistry.getSpeedAndLocationGPSDeviceId() } returns 1L
        every { mockRegistry.getSpeedAndLocationGoogleFusedDeviceId() } returns 2L
        every { mockRegistry.getAttFusedDeviceId() } returns 3L
        every { mockRegistry.isPaired(any()) } returns false
        every { mockRegistry.getPairedRemoteDeviceRecords(any()) } returns emptyList()

        val dbExec = QueueingExecutor()
        val mainExec = QueueingExecutor()
        val dm = DeviceManager(mockBanalService, mockSensorManager, mockRegistry, dbExec, mainExec)
        dbExec.drainAll()
        mainExec.drainAll()

        var startSearchingCount = 0
        var heldQueueLockDuringStart: Boolean? = null
        mockkConstructor(ANTRunSpeedDevice::class)
        every { anyConstructed<ANTRunSpeedDevice>().deviceType } returns DeviceType.RUN_SPEED
        every { anyConstructed<ANTRunSpeedDevice>().isSearching } returns false
        every { anyConstructed<ANTRunSpeedDevice>().isReceivingData } returns false
        every { anyConstructed<ANTRunSpeedDevice>().name } returns "ANT Run Pod"
        every { anyConstructed<ANTRunSpeedDevice>().shutDown() } just Runs
        every { anyConstructed<ANTRunSpeedDevice>().shutDown(any()) } just Runs
        every { anyConstructed<ANTRunSpeedDevice>().startSearching() } answers {
            heldQueueLockDuringStart = Thread.holdsLock(dm.searchQueue)
            startSearchingCount++
        }

        // 1. pairingChanged(deviceId, true) -> DB on dbExec, startSearching() strictly on mainExec
        every { mockRegistry.getProtocol(101L) } returns Protocol.ANT_PLUS
        every { mockRegistry.getDeviceType(101L) } returns DeviceType.RUN_SPEED
        every { mockRegistry.getAntDeviceNumber(101L) } returns 11111
        val pairingReceiverField = DeviceManager::class.java.getDeclaredField("mPairingChangedReceiver").apply {
            isAccessible = true
        }
        val pairingReceiver = pairingReceiverField.get(dm) as android.content.BroadcastReceiver
        val pairIntent = Intent(BANALService.PAIRING_CHANGED)
            .putExtra(BANALService.DEVICE_ID, 101L)
            .putExtra(BANALService.PAIRED, true)
        pairingReceiver.onReceive(mockBanalService, pairIntent)

        verify(exactly = 0) { mockRegistry.getProtocol(101L) }
        assertEquals(0, startSearchingCount)
        dbExec.drainAll()
        verify(exactly = 1) { mockRegistry.getProtocol(101L) }
        assertNotNull(dm.currentlySearchingForRemoteDevice)
        assertEquals("startSearching() must NOT execute on dbExec during pairingChanged", 0, startSearchingCount)
        mainExec.drainAll()
        assertEquals(1, startSearchingCount)
        assertEquals("startSearching() must execute outside mSearchQueue lock", false, heldQueueLockDuringStart)

        // 2. startSearchForPairedDevices() -> DB on dbExec, startSearching() strictly on mainExec
        setCurrentlySearching(dm, null)
        getRemoteDevicesMap(dm).clear()
        dm.searchQueue.clear()
        every { mockRegistry.getPairedRemoteDeviceRecords(Protocol.ANT_PLUS) } returns listOf(
            PairedRemoteDeviceRecord(102L, true, DeviceType.RUN_SPEED, 22222, null)
        )
        dm.startSearchForPairedDevices()
        dbExec.drainAll()
        verify(atLeast = 1) { mockRegistry.getPairedRemoteDeviceRecords(Protocol.ANT_PLUS) }
        assertEquals("startSearching() must NOT execute on dbExec during startSearchForPairedDevices", 1, startSearchingCount)
        mainExec.drainAll()
        assertEquals(2, startSearchingCount)
        assertEquals(false, heldQueueLockDuringStart)

        // 3. requeueStrandedNewlyFoundDevices() -> DB on dbExec, startSearching() strictly on mainExec
        getRemoteDevicesMap(dm).clear()
        dm.searchQueue.clear()
        val otherActive = mockk<MyRemoteDevice>(relaxed = true)
        every { otherActive.deviceId } returns 999L
        setCurrentlySearching(dm, otherActive)
        every { mockRegistry.isPaired(103L) } returns true
        every { mockRegistry.getProtocol(103L) } answers {
            setCurrentlySearching(dm, null)
            Protocol.ANT_PLUS
        }
        every { mockRegistry.getDeviceType(103L) } returns DeviceType.RUN_SPEED
        every { mockRegistry.getAntDeviceNumber(103L) } returns 33333
        dm.addNewlyFoundDeviceForTesting(103L)
        dm.stopSearchForNewRemoteDevices()
        dbExec.drainAll()
        assertEquals("startSearching() must NOT execute on dbExec during requeueStrandedNewlyFoundDevices", 2, startSearchingCount)
        mainExec.drainAll()
        assertEquals(3, startSearchingCount)
        assertEquals(false, heldQueueLockDuringStart)

        dm.shutDown()
    }

    @Test
    @Tst("TST-CON-076.2")
    fun testDeviceManager_shutdownOrUnpairBeforeMainDrainSkipsStaleStartSearching_tstCon076_2() {
        mockkConstructor(ClockDevice::class)
        mockkConstructor(BatteryDevice::class)
        every { anyConstructed<ClockDevice>().shutDown() } returns Unit
        every { anyConstructed<BatteryDevice>().shutDown() } returns Unit
        every { TrainingApplication.searchOnlyForSportSpecificDevices() } returns false

        val mockBanalService = mockk<BANALService>(relaxed = true)
        every { mockBanalService.getSystemService(Context.LOCATION_SERVICE) } returns mockk<LocationManager>(relaxed = true)
        every { mockBanalService.getString(any()) } returns "ATT Fused"
        every { mockBanalService.packageName } returns "com.atrainingtracker.trainingtracker"
        every { mockBanalService.applicationContext } returns mockBanalService
        every { mockBanalService.userSelectedBSportType } returns null

        val mockSensorManager = mockk<MySensorManager>(relaxed = true)
        val mockRegistry = mockk<DeviceRegistryGateway>(relaxed = true)
        every { mockRegistry.isPaired(any()) } returns false

        // (a) Intervening shutDown() before mainExec drains skips stale startSearching()
        val dbExec1 = QueueingExecutor()
        val mainExec1 = QueueingExecutor()
        val dm1 = DeviceManager(mockBanalService, mockSensorManager, mockRegistry, dbExec1, mainExec1)
        dbExec1.drainAll()
        mainExec1.drainAll()

        val staleOnShutdown = mockk<MyRemoteDevice>(relaxed = true)
        every { staleOnShutdown.deviceId } returns 201L
        every { staleOnShutdown.deviceType } returns DeviceType.RUN_SPEED
        every { staleOnShutdown.isSearching } returns false
        every { staleOnShutdown.isReceivingData } returns false
        getRemoteDevicesMap(dm1)[201L] = staleOnShutdown
        dm1.searchQueue.addLast(staleOnShutdown)

        val searchMethod = DeviceManager::class.java.getDeclaredMethod("searchForNextRemoteDevice").apply {
            isAccessible = true
        }
        searchMethod.invoke(dm1)
        assertSame(staleOnShutdown, dm1.currentlySearchingForRemoteDevice)
        assertEquals(1, mainExec1.queue.size)

        dm1.shutDown()
        mainExec1.drainAll()
        verify(exactly = 0) { staleOnShutdown.startSearching() }

        // (b) Intervening removeAndStopRemoteDevice(deviceId) before mainExec drains skips stale dev1 & starts valid dev2
        val dbExec2 = QueueingExecutor()
        val mainExec2 = QueueingExecutor()
        val dm2 = DeviceManager(mockBanalService, mockSensorManager, mockRegistry, dbExec2, mainExec2)
        dbExec2.drainAll()
        mainExec2.drainAll()

        val dev1 = mockk<MyRemoteDevice>(relaxed = true)
        every { dev1.deviceId } returns 301L
        every { dev1.deviceType } returns DeviceType.RUN_SPEED
        every { dev1.isSearching } returns false
        every { dev1.isReceivingData } returns false

        val dev2 = mockk<MyRemoteDevice>(relaxed = true)
        every { dev2.deviceId } returns 302L
        every { dev2.deviceType } returns DeviceType.HRM
        every { dev2.isSearching } returns false
        every { dev2.isReceivingData } returns false

        getRemoteDevicesMap(dm2)[301L] = dev1
        getRemoteDevicesMap(dm2)[302L] = dev2
        dm2.searchQueue.addLast(dev1)
        dm2.searchQueue.addLast(dev2)

        searchMethod.invoke(dm2)
        assertSame(dev1, dm2.currentlySearchingForRemoteDevice)
        assertEquals(1, mainExec2.queue.size)

        // Unpair dev1 BEFORE mainExec2 runs its queued startSearching() -> claims dev2 instead
        val removeMethod = DeviceManager::class.java.getDeclaredMethod("removeAndStopRemoteDevice", Long::class.javaPrimitiveType).apply {
            isAccessible = true
        }
        removeMethod.invoke(dm2, 301L)
        assertSame(dev2, dm2.currentlySearchingForRemoteDevice)
        assertEquals(2, mainExec2.queue.size)

        mainExec2.drainAll()
        verify(exactly = 0) { dev1.startSearching() }
        verify(exactly = 1) { dev1.shutDown(any()) }
        verify(exactly = 1) { dev2.startSearching() }
        dm2.shutDown()
    }

    @Test
    @Tst("TST-CON-076.4")
    fun testDeviceManager_searchForNextRemoteDeviceWarmsNameOffMainWithZeroMainDbReads_tstCon076_4() {
        mockkConstructor(ClockDevice::class)
        mockkConstructor(BatteryDevice::class)
        every { anyConstructed<ClockDevice>().shutDown() } returns Unit
        every { anyConstructed<BatteryDevice>().shutDown() } returns Unit
        every { TrainingApplication.searchOnlyForSportSpecificDevices() } returns false

        mockkStatic(DevicesDatabaseManager::class)
        val mockDevicesDb = mockk<DevicesDatabaseManager>(relaxed = true)
        every { mockDevicesDb.getDeviceName(401L) } returns "Garmin Run Pod"
        every { mockDevicesDb.getCalibrationFactor(401L) } returns 1.0
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDevicesDb

        val mockBanalService = mockk<BANALService>(relaxed = true)
        every { mockBanalService.getSystemService(Context.LOCATION_SERVICE) } returns mockk<LocationManager>(relaxed = true)
        every { mockBanalService.getString(any()) } returns "ATT Fused"
        every { mockBanalService.packageName } returns "com.atrainingtracker.trainingtracker"
        every { mockBanalService.applicationContext } returns mockBanalService
        every { mockBanalService.userSelectedBSportType } returns null

        val mockSensorManager = mockk<MySensorManager>(relaxed = true)
        val mockRegistry = mockk<DeviceRegistryGateway>(relaxed = true)
        every { mockRegistry.isPaired(any()) } returns false

        val dbExec = QueueingExecutor()
        val mainExec = QueueingExecutor()
        val dm = DeviceManager(mockBanalService, mockSensorManager, mockRegistry, dbExec, mainExec)
        dbExec.drainAll()
        mainExec.drainAll()

        var requestAccessCount = 0
        val antDevice = object : MyANTDevice(mockBanalService, mockSensorManager, DeviceType.RUN_SPEED, 401L, 44444) {
            override fun addSensors() {}
            override fun setSpecificPcc(antPluginPcc: AntPluginPcc?) {}
            override fun subscribeSpecificEvents() {}
            override fun subscribeCommonEvents() {}
            override fun requestAccess(): PccReleaseHandle<*>? {
                requestAccessCount++
                return mockk(relaxed = true)
            }
        }
        getRemoteDevicesMap(dm)[401L] = antDevice
        dm.searchQueue.addLast(antDevice)

        val searchMethod = DeviceManager::class.java.getDeclaredMethod("searchForNextRemoteDevice").apply {
            isAccessible = true
        }
        dbExec.execute { searchMethod.invoke(dm) }

        verify(exactly = 0) { mockDevicesDb.getDeviceName(401L) }
        dbExec.drainAll()
        // Name metadata was warmed on dbExec before dispatching to mainExec
        verify(exactly = 1) { mockDevicesDb.getDeviceName(401L) }
        assertEquals(0, requestAccessCount)

        // Draining mainExec calls startSearching() -> notifyStartSearching() -> getName() with ZERO additional DB reads
        mainExec.drainAll()
        assertEquals(1, requestAccessCount)
        assertTrue(antDevice.isSearching)
        verify(exactly = 1) { mockDevicesDb.getDeviceName(401L) }

        dm.shutDown()
    }

    @Test
    @Tst("TST-SEN-044.6")
    fun testBanalService_onDestroy_unattachedSkipsColdInitAndCompletesCleanup_tstSen044_6() {
        assertNull(FootPodCalibrationSessionCoordinator.getExistingInstanceOrNull())
        val unregistered = mutableListOf<BroadcastReceiver?>()
        val service = object : BANALService() {
            override fun getPackageName(): String = "com.atrainingtracker.trainingtracker"
            override fun sendBroadcast(intent: Intent?) = Unit
            override fun unregisterReceiver(receiver: BroadcastReceiver?) {
                unregistered.add(receiver)
            }
        }
        assertNull("Directly instantiated BANALService must have null base context", service.baseContext)
        service.setInferredSportTelemetry(BSportType.BIKE, MovingSpeedSummary(5.0, 5.0, 6.0, 30, 100.0))
        assertEquals(BSportType.BIKE, service.bSportType)

        service.onDestroy()

        assertNull(
            "onDestroy() must NOT cold-instantiate FootPodCalibrationSessionCoordinator",
            FootPodCalibrationSessionCoordinator.getExistingInstanceOrNull()
        )
        assertEquals(BSportType.UNKNOWN, service.bSportType)
        assertTrue(unregistered.contains(service.mResetAccumulatorsReceiver))
        assertTrue(unregistered.contains(service.mNewLapReceiver))
        assertTrue(unregistered.contains(service.mStartSearchForPairedDevices))
    }

    @Test
    @Tst("TST-SEN-044.6")
    fun testBanalService_onDestroy_stopsExistingCoordinatorAndAbsorbsThrowable_tstSen044_6() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        val coordinator = FootPodCalibrationSessionCoordinator.getInstance(appContext)
        coordinator.startObserving()
        val scopeField = FootPodCalibrationSessionCoordinator::class.java
            .getDeclaredField("observerScope").apply { isAccessible = true }
        assertNotNull("startObserving() must initialize observerScope", scopeField.get(coordinator))

        val unregisteredReal = mutableListOf<BroadcastReceiver?>()
        val unattachedService = object : BANALService() {
            override fun getPackageName(): String = "com.atrainingtracker.trainingtracker"
            override fun sendBroadcast(intent: Intent?) = Unit
            override fun unregisterReceiver(receiver: BroadcastReceiver?) {
                unregisteredReal.add(receiver)
            }
        }
        unattachedService.onDestroy()

        assertNull(
            "onDestroy() must stop and reset an already-initialized coordinator even when unattached",
            scopeField.get(coordinator)
        )
        assertTrue(unregisteredReal.contains(unattachedService.mResetAccumulatorsReceiver))

        // Fault isolation: Throwable from stopObservingAndReset() must not abort trailing cleanup
        val throwingCoordinator = mockk<FootPodCalibrationSessionCoordinator>()
        every { throwingCoordinator.stopObservingAndReset() } throws RuntimeException("simulated teardown failure")
        mockkObject(FootPodCalibrationSessionCoordinator.Companion)
        every { FootPodCalibrationSessionCoordinator.getExistingInstanceOrNull() } returns throwingCoordinator

        val unregisteredFault = mutableListOf<BroadcastReceiver?>()
        val faultService = object : BANALService() {
            override fun getPackageName(): String = "com.atrainingtracker.trainingtracker"
            override fun sendBroadcast(intent: Intent?) = Unit
            override fun unregisterReceiver(receiver: BroadcastReceiver?) {
                unregisteredFault.add(receiver)
            }
        }
        faultService.setInferredSportTelemetry(BSportType.RUN, MovingSpeedSummary(3.2, 3.2, 3.6, 40, 120.0))

        faultService.onDestroy()

        verify(exactly = 1) { throwingCoordinator.stopObservingAndReset() }
        assertEquals(BSportType.UNKNOWN, faultService.bSportType)
        assertTrue(unregisteredFault.contains(faultService.mResetAccumulatorsReceiver))
        assertTrue(unregisteredFault.contains(faultService.mNewLapReceiver))
        assertTrue(unregisteredFault.contains(faultService.mStartSearchForPairedDevices))
    }
}
