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

@file:Suppress("PackageNaming")

package com.atrainingtracker.banalservice.devices.ant_plus

import android.content.Context
import android.content.Intent
import android.hardware.SensorManager
import android.hardware.usb.UsbManager
import android.location.LocationManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.BatteryDevice
import com.atrainingtracker.banalservice.devices.ClockDevice
import com.atrainingtracker.banalservice.devices.DeviceManager
import com.atrainingtracker.banalservice.devices.DeviceRegistryGateway
import com.atrainingtracker.banalservice.devices.DeviceSearchPeriodicRetryCoordinator
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.MyRemoteDevice
import com.atrainingtracker.banalservice.devices.PairedRemoteDeviceRecord
import com.atrainingtracker.banalservice.devices.ant_plus.search_new.ANTSearchForNewDevicesEngineMultiDeviceSearch
import com.atrainingtracker.banalservice.devices.bluetooth_le.BleScanCoordinator
import com.atrainingtracker.banalservice.devices.bluetooth_le.MyBTLEDevice
import com.atrainingtracker.banalservice.helpers.HavePressureSensor
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.monetization.ProFeatureManager
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.settings.SensorSearchSettings
import com.atrainingtracker.trainingtracker.testing.Tst
import com.dsi.ant.AntService
import com.dsi.ant.plugins.antplus.pcc.defines.DeviceState
import com.dsi.ant.plugins.antplus.pcc.defines.RequestAccessResult
import com.dsi.ant.plugins.antplus.pccbase.AntPluginPcc
import com.dsi.ant.plugins.antplus.pccbase.AntPlusCommonPcc
import com.dsi.ant.plugins.antplus.pccbase.PccReleaseHandle
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Unit tests verifying session-scoped ANT+ adapter-absent latching, at-most-once
 * `ADAPTER_NOT_DETECTED` broadcast deduplication, and USB OTG / manual-search / teardown reset
 * (`REQ-CON-079`, `TST-CON-080`, `ATT-10706`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AntAdapterAvailabilityTrackerTest {

    private lateinit var appContext: Context
    private lateinit var mockSensorManager: MySensorManager

    private class HarnessAntDevice(
        context: Context,
        sensorManager: MySensorManager,
        deviceId: Long,
        antDeviceNumber: Int
    ) : MyANTDevice(context, sensorManager, DeviceType.HRM, deviceId, antDeviceNumber) {

        val requestAccessCalls = AtomicInteger(0)
        var nextHandle: PccReleaseHandle<*>? = null

        override fun addSensors() {}
        override fun setSpecificPcc(antPluginPcc: AntPluginPcc?) {}
        override fun subscribeSpecificEvents() {}
        override fun subscribeCommonEvents() {}

        override fun requestAccess(): PccReleaseHandle<*>? {
            requestAccessCalls.incrementAndGet()
            return nextHandle
        }

        fun createResultReceiver(): MyResultReceiver<AntPlusCommonPcc> = MyResultReceiver()
    }

    @Before
    fun setUp() {
        AntAdapterAvailabilityTracker.reset()
        BleScanCoordinator.resetForTesting()
        appContext = RuntimeEnvironment.getApplication()
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).clearBroadcastIntents()

        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any()) } returns 0

        mockkStatic(DevicesDatabaseManager::class)
        val mockDb = mockk<DevicesDatabaseManager>(relaxed = true)
        every { mockDb.getDeviceName(any()) } returns "ANT Sensor"
        every { mockDb.getCalibrationFactor(any()) } returns 1.0
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDb

        mockkStatic(AntPluginPcc::class)
        every { AntPluginPcc.getMissingDependencyName() } returns "ANT+ Plugins Service"
        every { AntPluginPcc.getMissingDependencyPackageName() } returns "com.dsi.ant.plugins.antplus"

        mockSensorManager = mockk(relaxed = true)
    }

    @After
    fun tearDown() {
        AntAdapterAvailabilityTracker.reset()
        BleScanCoordinator.resetForTesting()
        unmockkAll()
    }

    private fun countAdapterNotDetectedBroadcasts(): Int =
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).broadcastIntents
            .count { it.action == "com.atrainingtracker.ADAPTER_NOT_DETECTED" }

    private fun createMockedDeviceManager(registry: DeviceRegistryGateway): Pair<DeviceManager, BANALService> {
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.startSearchWhenAppStarts() } returns false
        every { TrainingApplication.getDebug(any()) } returns false
        every { TrainingApplication.havePermission(any()) } returns false
        every { TrainingApplication.searchOnlyForSportSpecificDevices() } returns false
        every { TrainingApplication.getNumberOfSearchTries() } returns 3
        every { TrainingApplication.getTrackingMode() } returns TrackingMode.READY
        every { TrainingApplication.isAutoPaused() } returns false

        mockkStatic(HavePressureSensor::class)
        every { HavePressureSensor.havePressureSensor(any()) } returns false

        mockkConstructor(ClockDevice::class)
        mockkConstructor(BatteryDevice::class)

        val mockBanal = mockk<BANALService>(relaxed = true)
        every { mockBanal.getSystemService(Context.LOCATION_SERVICE) } returns mockk<LocationManager>(relaxed = true)
        val mockSysSensorMgr = mockk<SensorManager>(relaxed = true)
        every { mockSysSensorMgr.getDefaultSensor(any()) } returns null
        every { mockBanal.getSystemService(Context.SENSOR_SERVICE) } returns mockSysSensorMgr
        every { mockBanal.getSystemService(Context.BLUETOOTH_SERVICE) } returns appContext.getSystemService(Context.BLUETOOTH_SERVICE)
        every { mockBanal.packageName } returns appContext.packageName
        every { mockBanal.mainLooper } returns android.os.Looper.getMainLooper()
        every { mockBanal.userSelectedBSportType } returns null

        val dm = DeviceManager(mockBanal, mockSensorManager, registry)
        return dm to mockBanal
    }

    @Suppress("UNCHECKED_CAST")
    private fun DeviceManager.remoteDevicesMap(): MutableMap<Long, MyRemoteDevice> =
        DeviceManager::class.java.getDeclaredField("mMyRemoteDevices").apply { isAccessible = true }.get(this) as MutableMap<Long, MyRemoteDevice>

    @Suppress("UNCHECKED_CAST")
    private fun DeviceManager.remoteDeviceTriesMap(): MutableMap<MyRemoteDevice, Int> =
        DeviceManager::class.java.getDeclaredField("mMyRemoteDeviceTries").apply { isAccessible = true }.get(this) as MutableMap<MyRemoteDevice, Int>

    private fun DeviceManager.setCurrentlySearching(dev: MyRemoteDevice?) {
        DeviceManager::class.java.getDeclaredField("cMyRemoteDeviceCurrentlySearchingFor").apply { isAccessible = true }.set(this, dev)
    }

    private fun DeviceManager.searchingStoppedReceiver(): android.content.BroadcastReceiver =
        DeviceManager::class.java.getDeclaredField("mSearchingStoppedForOneReceiver").apply { isAccessible = true }.get(this) as android.content.BroadcastReceiver

    @Test
    @Tst("TST-CON-080.1")
    fun adapterNotDetected_suppressesSubsequentRequestAccessAndQueueRetriesAcrossStartAndResume_tstCon080_1() {
        val ant1 = HarnessAntDevice(appContext, mockSensorManager, 101L, 11111)
        val ant2 = HarnessAntDevice(appContext, mockSensorManager, 102L, 22222)

        // Initial search invokes requestAccess once
        ant1.startSearching()
        assertEquals(1, ant1.requestAccessCalls.get())
        assertFalse(AntAdapterAvailabilityTracker.isAdapterAbsent())

        // ANT+ plugin reports ADAPTER_NOT_DETECTED -> latch engages immediately
        ant1.createResultReceiver().onResultReceived(null, RequestAccessResult.ADAPTER_NOT_DETECTED, DeviceState.DEAD)
        assertTrue("ADAPTER_NOT_DETECTED must latch adapter-absent state", AntAdapterAvailabilityTracker.isAdapterAbsent())

        // Subsequent startSearching() on ant1 and sibling ant2 must NOT invoke requestAccess()
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).clearBroadcastIntents()
        ant1.startSearching()
        ant2.startSearching()
        assertEquals("Latched ant1 must not call requestAccess() again", 1, ant1.requestAccessCalls.get())
        assertEquals("Latched sibling ant2 must not call requestAccess()", 0, ant2.requestAccessCalls.get())
        val stoppedIntents = Shadows.shadowOf(RuntimeEnvironment.getApplication()).broadcastIntents
            .filter { it.action == BANALService.SEARCHING_STOPPED_FOR_ONE_INTENT }
        assertEquals(
            "Short-circuited ANT+ startSearching() must emit SEARCHING_STOPPED_FOR_ONE so queue never stalls",
            2,
            stoppedIntents.size
        )

        // ANTBikeRadarDevice must also short-circuit without binding AntService while latched absent
        mockkStatic(AntService::class)
        val radar = ANTBikeRadarDevice(appContext, mockSensorManager, 103L, 33333)
        radar.startSearching()
        verify(exactly = 0) { AntService.bindService(any(), any()) }

        // DeviceManager & DeviceSearchPeriodicRetryCoordinator: immediate give-up + skip ANT+ across start & auto-pause resume while keeping BLE active
        val antRecord = PairedRemoteDeviceRecord(201L, true, DeviceType.HRM, 44444, null)
        val bleRecord = PairedRemoteDeviceRecord(202L, true, DeviceType.BIKE_POWER, 0, "AA:BB:CC:DD:EE:01")
        val registry = mockk<DeviceRegistryGateway>(relaxed = true)
        every { registry.getPairedRemoteDeviceRecords(Protocol.ANT_PLUS) } returns listOf(antRecord)
        every { registry.getPairedRemoteDeviceRecords(Protocol.BLUETOOTH_LE) } returns listOf(bleRecord)
        every { registry.getSpeedAndLocationGPSDeviceId() } returns -1L
        every { registry.getSpeedAndLocationGoogleFusedDeviceId() } returns -1L
        every { registry.getAttFusedDeviceId() } returns -1L

        val (dm, _) = createMockedDeviceManager(registry)
        val antInQueue = mockk<MyANTDevice>(relaxed = true)
        every { antInQueue.protocol } returns Protocol.ANT_PLUS
        every { antInQueue.deviceId } returns 301L
        every { antInQueue.deviceType } returns DeviceType.HRM
        val bleInQueue = mockk<MyBTLEDevice>(relaxed = true)
        every { bleInQueue.protocol } returns Protocol.BLUETOOTH_LE
        every { bleInQueue.deviceId } returns 302L
        every { bleInQueue.deviceType } returns DeviceType.BIKE_POWER

        // Latch adapter absent, verify retry coordinator gives up immediately (no re-enqueue for tries=3)
        // and skipped queued sibling ANT+ device is fully evicted & shut down (no zombie leak or Free-tier BLE starvation)
        val antSibling = mockk<MyANTDevice>(relaxed = true)
        every { antSibling.protocol } returns Protocol.ANT_PLUS
        every { antSibling.deviceId } returns 303L
        every { antSibling.deviceType } returns DeviceType.BIKE_CADENCE
        every { antSibling.isSearching } returns false
        every { antSibling.isReceivingData } returns false

        AntAdapterAvailabilityTracker.onAdapterNotDetected()
        dm.remoteDevicesMap()[301L] = antInQueue
        dm.remoteDevicesMap()[303L] = antSibling
        dm.remoteDeviceTriesMap()[antInQueue] = 3
        dm.remoteDeviceTriesMap()[antSibling] = 3
        dm.setCurrentlySearching(antInQueue)
        dm.searchQueue.addLast(antSibling)
        dm.searchQueue.addLast(bleInQueue)

        val stopIntent = Intent(BANALService.SEARCHING_STOPPED_FOR_ONE_INTENT)
            .putExtra(BANALService.DEVICE_ID, 301L)
            .putExtra(BANALService.SEARCHING_FINISHED_SUCCESS, false)
        dm.searchingStoppedReceiver().onReceive(appContext, stopIntent)

        verify(exactly = 1) { antInQueue.shutDown() }
        verify(exactly = 1) { antSibling.shutDown() }
        verify(exactly = 0) { antSibling.startSearching() }
        assertFalse("Failed ANT+ device must not be re-enqueued when adapter is absent", dm.searchQueue.contains(antInQueue))
        assertFalse("Skipped sibling ANT+ device must be evicted from mMyRemoteDevices", dm.remoteDevicesMap().containsKey(303L))
        assertFalse("Skipped sibling ANT+ device must be evicted from mMyRemoteDeviceTries", dm.remoteDeviceTriesMap().containsKey(antSibling))
        assertSame("Search queue must advance directly to BLE device", bleInQueue, dm.currentlySearchingForRemoteDevice)
        verify(exactly = 1) { bleInQueue.startSearching() }

        // Free-tier quota (MAX_FREE_EXTERNAL_PAIRED_DEVICES == 1): evicted ANT+ siblings must NOT starve paired BLE creation
        mockkObject(ProFeatureManager.Companion)
        val mockPro = mockk<ProFeatureManager>(relaxed = true)
        every { mockPro.isProActive } returns kotlinx.coroutines.flow.MutableStateFlow(false)
        every { ProFeatureManager.getInstance(any()) } returns mockPro

        // Clear active search slot (without manually clearing mMyRemoteDevices — both ANT+ devices must already be evicted),
        // then simulate workout start and later auto-pause resume paired-search triggers under Free-tier quota (limit == 1)
        dm.setCurrentlySearching(null)
        assertTrue("mMyRemoteDevices must already be empty after ANT+ eviction (no manual clear)", dm.remoteDevicesMap().isEmpty())
        every { TrainingApplication.getTrackingMode() } returns TrackingMode.TRACKING
        dm.startSearchForPairedDevices()
        assertFalse("Paired ANT+ device must not be created on workout start while latched", dm.remoteDevicesMap().containsKey(201L))
        assertTrue("Free-tier paired BLE device must still be created when ANT+ siblings were evicted", dm.remoteDevicesMap().containsKey(202L))
        assertFalse("Evicted ANT+ sibling must never re-appear in searchQueue", dm.searchQueue.contains(antSibling))

        dm.setCurrentlySearching(null)
        every { TrainingApplication.getTrackingMode() } returns TrackingMode.PAUSED
        every { TrainingApplication.isAutoPaused() } returns true
        every { TrainingApplication.getTrackingMode() } returns TrackingMode.TRACKING
        every { TrainingApplication.isAutoPaused() } returns false
        dm.startSearchForPairedDevices()
        assertFalse("Paired ANT+ device must not be created on auto-pause resume while latched", dm.remoteDevicesMap().containsKey(201L))
        verify(exactly = 0) { registry.getPairedRemoteDeviceRecords(Protocol.ANT_PLUS) }

        // Zero zombie ANT+ re-enqueue, zero startSearching(), zero DB ANT+ queries, zero BLE OS scans, and zero ADAPTER_NOT_DETECTED spam
        // when only ANT+ sensors are paired and latched absent (REQ-CON-076 still emits immediate STARTED->FINISHED_FOR_ALL completion)
        val antOnlyRegistry = mockk<DeviceRegistryGateway>(relaxed = true)
        every { antOnlyRegistry.getPairedRemoteDeviceRecords(Protocol.ANT_PLUS) } returns listOf(antRecord)
        every { antOnlyRegistry.getPairedRemoteDeviceRecords(Protocol.BLUETOOTH_LE) } returns emptyList()
        every { antOnlyRegistry.getSpeedAndLocationGPSDeviceId() } returns -1L
        every { antOnlyRegistry.getSpeedAndLocationGoogleFusedDeviceId() } returns -1L
        every { antOnlyRegistry.getAttFusedDeviceId() } returns -1L
        val (antOnlyDm, antOnlyBanal) = createMockedDeviceManager(antOnlyRegistry)
        val antOnlyHead = mockk<MyANTDevice>(relaxed = true)
        every { antOnlyHead.protocol } returns Protocol.ANT_PLUS
        every { antOnlyHead.deviceId } returns 311L
        val antOnlySibling = mockk<MyANTDevice>(relaxed = true)
        every { antOnlySibling.protocol } returns Protocol.ANT_PLUS
        every { antOnlySibling.deviceId } returns 312L
        every { antOnlySibling.isSearching } returns false
        every { antOnlySibling.isReceivingData } returns false
        AntAdapterAvailabilityTracker.onAdapterNotDetected()
        antOnlyDm.remoteDevicesMap()[311L] = antOnlyHead
        antOnlyDm.remoteDevicesMap()[312L] = antOnlySibling
        antOnlyDm.remoteDeviceTriesMap()[antOnlyHead] = 3
        antOnlyDm.remoteDeviceTriesMap()[antOnlySibling] = 3
        antOnlyDm.setCurrentlySearching(antOnlyHead)
        antOnlyDm.searchQueue.addLast(antOnlySibling)
        antOnlyDm.searchingStoppedReceiver().onReceive(
            appContext,
            Intent(BANALService.SEARCHING_STOPPED_FOR_ONE_INTENT)
                .putExtra(BANALService.DEVICE_ID, 311L)
                .putExtra(BANALService.SEARCHING_FINISHED_SUCCESS, false)
        )
        verify(exactly = 1) { antOnlySibling.shutDown() }
        assertTrue("ANT-only sibling must be evicted from mMyRemoteDevices", antOnlyDm.remoteDevicesMap().isEmpty())
        assertTrue("ANT-only sibling must be evicted from mMyRemoteDeviceTries", antOnlyDm.remoteDeviceTriesMap().isEmpty())
        io.mockk.clearMocks(antOnlyBanal, antOnlyRegistry, answers = false, recordedCalls = true)
        antOnlyDm.startSearchForPairedDevices()
        assertTrue("No zombie ANT+ device should remain in mMyRemoteDevices", antOnlyDm.remoteDevicesMap().isEmpty())
        assertTrue("No zombie ANT+ device should remain in mMyRemoteDeviceTries", antOnlyDm.remoteDeviceTriesMap().isEmpty())
        assertTrue("No zombie ANT+ device should remain in searchQueue", antOnlyDm.searchQueue.isEmpty())
        assertEquals("No device should enter searching state", null, antOnlyDm.currentlySearchingForRemoteDevice)
        verify(exactly = 0) { antOnlySibling.startSearching() }
        verify(exactly = 0) { antOnlyRegistry.getPairedRemoteDeviceRecords(Protocol.ANT_PLUS) }
        verify(exactly = 0) { antOnlyBanal.sendBroadcast(match { it.action == "com.atrainingtracker.ADAPTER_NOT_DETECTED" }) }
        antOnlyDm.shutDown()

        // DeviceSearchPeriodicRetryCoordinator: scheduled periodic retry for previously connected ANT+ sensor gives up immediately once latched absent
        SensorSearchSettings.setPeriodicResearchEnabled(appContext, true)
        SensorSearchSettings.setPeriodicResearchFinalPeriodSec(appContext, 60)
        val scheduledCallbacks = mutableListOf<Runnable>()
        val coordinator = DeviceSearchPeriodicRetryCoordinator(
            context = appContext,
            initialScheduleDelayed = { _, r -> scheduledCallbacks.add(r) },
            initialCancelScheduled = { r -> scheduledCallbacks.remove(r) }
        )
        val miaAnt = mockk<MyANTDevice>(relaxed = true)
        every { miaAnt.protocol } returns Protocol.ANT_PLUS
        every { miaAnt.deviceId } returns 309L
        every { miaAnt.hasConnectedInSession() } returns true
        every { miaAnt.isReceivingData } returns false
        val coordDevices = mutableMapOf<Long, MyRemoteDevice>(309L to miaAnt)
        val coordTries = mutableMapOf<MyRemoteDevice, Int>(miaAnt to 1)
        val coordQueue = java.util.ArrayDeque<MyRemoteDevice>()
        var giveUpCount = 0
        var searchNextCount = 0

        AntAdapterAvailabilityTracker.reset()
        val immediateGiveUp = coordinator.handleSearchStoppedForCurrentDevice(
            miaAnt, 309L, false, coordDevices, coordTries, coordQueue,
            { null }, { giveUpCount++ }, { searchNextCount++ }
        )
        assertEquals("Before latch, previously-connected ANT+ MIA schedules periodic retry", null, immediateGiveUp)
        assertEquals(1, scheduledCallbacks.size)

        // Latch ADAPTER_NOT_DETECTED before the scheduled timer fires -> timer must give up immediately without re-enqueueing
        AntAdapterAvailabilityTracker.onAdapterNotDetected()
        scheduledCallbacks.first().run()
        assertEquals("Periodic retry timer must give up MIA ANT+ device when adapter is absent", 1, giveUpCount)
        assertEquals("Periodic retry timer must NOT trigger searchNext when giving up", 0, searchNextCount)
        assertFalse("MIA ANT+ device must be evicted from remoteDevices", coordDevices.containsKey(309L))
        assertFalse("MIA ANT+ device must NOT be re-enqueued into searchQueue", coordQueue.contains(miaAnt))
        coordinator.shutDown()

        dm.shutDown()
        ant1.shutDown()
        ant2.shutDown()
        radar.shutDown()
    }

    @Test
    @Tst("TST-CON-080.2")
    fun multiplePairedAntDevices_emitAdapterNotDetectedBroadcastAtMostOncePerSession_tstCon080_2() {
        val devices = (1..4).map { idx ->
            HarnessAntDevice(appContext, mockSensorManager, 400L + idx, 50000 + idx)
        }

        // Fire concurrent ADAPTER_NOT_DETECTED callbacks across 4 paired ANT+ devices simultaneously
        val startGate = CountDownLatch(1)
        val doneGate = CountDownLatch(devices.size)
        val pool = Executors.newFixedThreadPool(devices.size)
        try {
            for (dev in devices) {
                pool.execute {
                    try {
                        startGate.await(5, TimeUnit.SECONDS)
                        dev.createResultReceiver().onResultReceived(
                            null,
                            RequestAccessResult.ADAPTER_NOT_DETECTED,
                            DeviceState.DEAD
                        )
                    } finally {
                        doneGate.countDown()
                    }
                }
            }
            startGate.countDown()
            assertTrue(doneGate.await(5, TimeUnit.SECONDS))
        } finally {
            pool.shutdownNow()
        }

        // Additional sequential repeats across simulated start & resume must emit 0 more broadcasts
        for (round in 1..6) {
            for (dev in devices) {
                dev.startSearching()
                dev.createResultReceiver().onResultReceived(
                    null,
                    RequestAccessResult.ADAPTER_NOT_DETECTED,
                    DeviceState.DEAD
                )
            }
        }

        assertTrue(AntAdapterAvailabilityTracker.isAdapterAbsent())
        assertEquals(
            "com.atrainingtracker.ADAPTER_NOT_DETECTED must be emitted strictly once per session",
            1,
            countAdapterNotDetectedBroadcasts()
        )
        for (dev in devices) {
            assertEquals("No startSearching() call after latch should invoke requestAccess()", 0, dev.requestAccessCalls.get())
            dev.shutDown()
        }
    }

    @Test
    @Tst("TST-CON-080.3")
    fun usbAttachManualSearchAndSessionTeardown_clearLatchAndAllowRequestAccess_tstCon080_3() {
        // 1) UsbAttachMonitor: sdkInt == 0 skips registration; API 34 uses RECEIVER_EXPORTED
        val mockCtx = mockk<Context>(relaxed = true)
        mockkStatic(ContextCompat::class)
        val flagsSlot = slot<Int>()
        every { ContextCompat.registerReceiver(any(), any(), any(), capture(flagsSlot)) } returns null

        var usbCallbackCount = 0
        val jvmMonitor = AntAdapterAvailabilityTracker.UsbAttachMonitor(
            context = mockCtx,
            onUsbAdapterAttached = Runnable { usbCallbackCount++ },
            sdkIntProvider = { 0 }
        )
        jvmMonitor.register()
        verify(exactly = 0) { ContextCompat.registerReceiver(any(), any(), any(), any()) }

        val monitor = AntAdapterAvailabilityTracker.UsbAttachMonitor(
            context = mockCtx,
            onUsbAdapterAttached = Runnable { usbCallbackCount++ },
            sdkIntProvider = { Build.VERSION_CODES.UPSIDE_DOWN_CAKE }
        )
        monitor.register()
        verify(exactly = 1) { ContextCompat.registerReceiver(mockCtx, monitor.receiver, any(), ContextCompat.RECEIVER_EXPORTED) }
        assertEquals(ContextCompat.RECEIVER_EXPORTED, flagsSlot.captured)

        // USB attach when NOT latched absent does not fire unnecessary recovery callback
        monitor.receiver.onReceive(mockCtx, Intent(UsbManager.ACTION_USB_DEVICE_ATTACHED))
        assertEquals(0, usbCallbackCount)

        // Latch adapter absent via ADAPTER_NOT_DETECTED
        val antDev = HarnessAntDevice(appContext, mockSensorManager, 501L, 61111)
        antDev.createResultReceiver().onResultReceived(null, RequestAccessResult.ADAPTER_NOT_DETECTED, DeviceState.DEAD)
        assertTrue(AntAdapterAvailabilityTracker.isAdapterAbsent())
        assertEquals(1, countAdapterNotDetectedBroadcasts())

        // USB ANT+ OTG attach clears latch, invokes recovery callback, and allows requestAccess() again
        monitor.receiver.onReceive(mockCtx, Intent(UsbManager.ACTION_USB_DEVICE_ATTACHED))
        assertFalse("USB attach must clear adapter-absent latch", AntAdapterAvailabilityTracker.isAdapterAbsent())
        assertEquals("USB attach while latched must trigger recovery callback once", 1, usbCallbackCount)
        antDev.startSearching()
        assertEquals("requestAccess() must proceed normally after USB attach", 1, antDev.requestAccessCalls.get())

        // If USB peripheral was non-ANT+ and ADAPTER_NOT_DETECTED fires again, latch re-engages without broadcast spam
        antDev.createResultReceiver().onResultReceived(null, RequestAccessResult.ADAPTER_NOT_DETECTED, DeviceState.DEAD)
        assertTrue(AntAdapterAvailabilityTracker.isAdapterAbsent())
        assertEquals("Non-ANT+ USB attach re-probe must not re-spam ADAPTER_NOT_DETECTED", 1, countAdapterNotDetectedBroadcasts())

        // RequestAccessResult.SUCCESS self-heals both latch and broadcast dedup
        AntAdapterAvailabilityTracker.onAdapterAvailable()
        assertFalse(AntAdapterAvailabilityTracker.isAdapterAbsent())
        assertTrue("Post-SUCCESS absence should be able to notify once again", AntAdapterAvailabilityTracker.onAdapterNotDetected())

        monitor.shutDown()
        verify(exactly = 1) { mockCtx.unregisterReceiver(monitor.receiver) }
        assertFalse("UsbAttachMonitor.shutDown() must reset session latch", AntAdapterAvailabilityTracker.isAdapterAbsent())

        // 2) Manual ANT+ new-device search in DeviceManager clears latch
        mockkConstructor(ANTSearchForNewDevicesEngineMultiDeviceSearch::class)
        every { anyConstructed<ANTSearchForNewDevicesEngineMultiDeviceSearch>().startAsyncSearch() } returns Unit
        every { anyConstructed<ANTSearchForNewDevicesEngineMultiDeviceSearch>().stopAsyncSearch() } returns Unit
        val registry = mockk<DeviceRegistryGateway>(relaxed = true)
        every { registry.getSpeedAndLocationGPSDeviceId() } returns -1L
        every { registry.getSpeedAndLocationGoogleFusedDeviceId() } returns -1L
        every { registry.getAttFusedDeviceId() } returns -1L
        val (dm, _) = createMockedDeviceManager(registry)

        AntAdapterAvailabilityTracker.onAdapterNotDetected()
        assertTrue(AntAdapterAvailabilityTracker.isAdapterAbsent())
        dm.startSearchForNewRemoteDevices(Protocol.ANT_PLUS, DeviceType.HRM)
        assertFalse("Manual ANT+ new-device search must clear adapter-absent latch", AntAdapterAvailabilityTracker.isAdapterAbsent())
        antDev.startSearching()
        assertEquals("requestAccess() must proceed after manual ANT+ search", 2, antDev.requestAccessCalls.get())

        // 3) Manual paired search extra (BANALServiceRepository zero-arg -> EXTRA_MANUAL_SEARCH=true) vs automatic broadcast
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).clearBroadcastIntents()
        BANALServiceRepository.getInstance(appContext).startSearchingForPairedDevices()
        val manualIntent = Shadows.shadowOf(RuntimeEnvironment.getApplication()).broadcastIntents
            .last { it.action == TrainingApplication.REQUEST_START_SEARCH_FOR_PAIRED_DEVICES }
        assertTrue("Zero-arg manual paired search must tag EXTRA_MANUAL_SEARCH=true", manualIntent.getBooleanExtra(BANALService.EXTRA_MANUAL_SEARCH, false))

        AntAdapterAvailabilityTracker.onAdapterNotDetected()
        val banal = BANALService()
        val receiverField = BANALService::class.java.getDeclaredField("mStartSearchForPairedDevices").apply { isAccessible = true }
        val startSearchReceiver = receiverField.get(banal) as android.content.BroadcastReceiver
        // Automatic broadcast (no EXTRA_MANUAL_SEARCH) preserves latch
        startSearchReceiver.onReceive(appContext, Intent(TrainingApplication.REQUEST_START_SEARCH_FOR_PAIRED_DEVICES))
        assertTrue("Automatic paired search broadcast must keep latch active", AntAdapterAvailabilityTracker.isAdapterAbsent())
        // Manual broadcast (EXTRA_MANUAL_SEARCH=true) clears latch
        startSearchReceiver.onReceive(appContext, manualIntent)
        assertFalse("Manual paired search broadcast must clear latch", AntAdapterAvailabilityTracker.isAdapterAbsent())

        // 4) DeviceManager.shutDown() (BANALService.onDestroy()) resets session latch cleanly
        AntAdapterAvailabilityTracker.onAdapterNotDetected()
        assertTrue(AntAdapterAvailabilityTracker.isAdapterAbsent())
        dm.shutDown()
        assertFalse("DeviceManager.shutDown() must reset adapter-absent latch for next session", AntAdapterAvailabilityTracker.isAdapterAbsent())
        assertTrue("Next session after teardown must be able to broadcast once again", AntAdapterAvailabilityTracker.onAdapterNotDetected())

        // 5) Constructor startup ordering: stale latch is reset BEFORE startSearchWhenAppStarts(), and latch set during startup search is NOT wiped
        AntAdapterAvailabilityTracker.onAdapterNotDetected()
        assertTrue(AntAdapterAvailabilityTracker.isAdapterAbsent())
        var observedAbsentDuringStartupSearch: Boolean? = null
        val startupRegistry = mockk<DeviceRegistryGateway>(relaxed = true)
        every { startupRegistry.getSpeedAndLocationGPSDeviceId() } returns -1L
        every { startupRegistry.getSpeedAndLocationGoogleFusedDeviceId() } returns -1L
        every { startupRegistry.getAttFusedDeviceId() } returns -1L
        every { startupRegistry.getPairedRemoteDeviceRecords(Protocol.BLUETOOTH_LE) } returns emptyList()
        every { startupRegistry.getPairedRemoteDeviceRecords(Protocol.ANT_PLUS) } answers {
            observedAbsentDuringStartupSearch = AntAdapterAvailabilityTracker.isAdapterAbsent()
            // Simulate ADAPTER_NOT_DETECTED latching synchronously during initial startup search
            AntAdapterAvailabilityTracker.onAdapterNotDetected()
            emptyList()
        }
        every { TrainingApplication.startSearchWhenAppStarts() } returns true
        val mockStartupBanal = mockk<BANALService>(relaxed = true)
        every { mockStartupBanal.getSystemService(Context.LOCATION_SERVICE) } returns mockk<LocationManager>(relaxed = true)
        val mockStartupSensorMgr = mockk<SensorManager>(relaxed = true)
        every { mockStartupSensorMgr.getDefaultSensor(any()) } returns null
        every { mockStartupBanal.getSystemService(Context.SENSOR_SERVICE) } returns mockStartupSensorMgr
        every { mockStartupBanal.getSystemService(Context.BLUETOOTH_SERVICE) } returns appContext.getSystemService(Context.BLUETOOTH_SERVICE)
        every { mockStartupBanal.packageName } returns appContext.packageName
        every { mockStartupBanal.mainLooper } returns android.os.Looper.getMainLooper()
        every { mockStartupBanal.userSelectedBSportType } returns null
        val startupDm = DeviceManager(mockStartupBanal, mockSensorManager, startupRegistry)
        assertEquals("Stale pre-session latch must be reset BEFORE startup search runs", false, observedAbsentDuringStartupSearch)
        assertTrue("Latch set during startup search must NOT be wiped by late constructor reset", AntAdapterAvailabilityTracker.isAdapterAbsent())
        startupDm.shutDown()

        antDev.shutDown()
    }
}
