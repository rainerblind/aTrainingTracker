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

package com.atrainingtracker.banalservice.devices

import android.content.Context
import android.content.Intent
import android.hardware.SensorManager
import android.location.LocationManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.bluetooth_le.BleAddressTypeStore
import com.atrainingtracker.banalservice.devices.bluetooth_le.BleScanCoordinator
import com.atrainingtracker.banalservice.helpers.HavePressureSensor
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.*
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit test suite verifying search queue integrity and isolation against alien device stop intents
 * in DeviceManager (REQ-CON-020.3, TST-CON-012.3).
 */
class DeviceManagerSearchQueueTest {

    private lateinit var mockBanalService: BANALService
    private lateinit var mockSensorManager: MySensorManager
    private lateinit var mockAndroidSensorManager: SensorManager
    private lateinit var mockLocationManager: LocationManager
    private lateinit var mockDevicesDbManager: DevicesDatabaseManager

    @Before
    fun setUp() {
        BleScanCoordinator.resetForTesting()
        BleAddressTypeStore.clearForTesting()
        mockkStatic(Log::class)
        every { Log.d(any(), any()) } returns 0
        every { Log.i(any(), any()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.e(any(), any()) } returns 0

        mockkStatic(ContextCompat::class)
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null

        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().setPackage(any()) } answers { self as Intent }

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.startSearchWhenAppStarts() } returns false
        every { TrainingApplication.getDebug(any()) } returns false
        every { TrainingApplication.havePermission(any()) } returns false
        every { TrainingApplication.searchOnlyForSportSpecificDevices() } returns false
        every { TrainingApplication.isAutoPaused() } returns false

        mockkStatic(HavePressureSensor::class)
        every { HavePressureSensor.havePressureSensor(any()) } returns false

        mockDevicesDbManager = mockk(relaxed = true)
        mockkStatic(DevicesDatabaseManager::class)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDevicesDbManager

        mockLocationManager = mockk(relaxed = true)
        mockSensorManager = mockk(relaxed = true)
        mockAndroidSensorManager = mockk(relaxed = true)
        every { mockAndroidSensorManager.getDefaultSensor(any()) } returns null

        mockBanalService = mockk(relaxed = true)
        every { mockBanalService.getSystemService(Context.LOCATION_SERVICE) } returns mockLocationManager
        every { mockBanalService.getSystemService(Context.SENSOR_SERVICE) } returns mockAndroidSensorManager
        every { mockBanalService.packageName } returns "com.atrainingtracker"
        every { mockBanalService.userSelectedBSportType } returns null

        mockkConstructor(ClockDevice::class)
        mockkConstructor(BatteryDevice::class)
    }

    @After
    fun tearDown() {
        BleScanCoordinator.resetForTesting()
        BleAddressTypeStore.clearForTesting()
        try {
            unmockkAll()
        } catch (_: ConcurrentModificationException) {
            unmockkAll()
        }
    }

    private fun setCurrentlySearching(deviceManager: DeviceManager, device: MyRemoteDevice?) {
        deviceManager.setCurrentlySearchingForTesting(device)
    }

    private fun setDeviceTries(deviceManager: DeviceManager, device: MyRemoteDevice, tries: Int) {
        deviceManager.getMyRemoteDeviceTriesForTesting()[device] = tries
    }

    private fun getRemoteDevicesMap(deviceManager: DeviceManager): MutableMap<Long, MyRemoteDevice> =
        deviceManager.getMyRemoteDevicesForTesting()

    @Test
    fun testAlienDeviceEventIgnoredAndQueueNotPreempted() {
        val deviceManager = DeviceManager(mockBanalService, mockSensorManager)

        val deviceA = mockk<MyRemoteDevice>(relaxed = true)
        every { deviceA.deviceId } returns 101L
        every { deviceA.deviceType } returns DeviceType.HRM

        val deviceB = mockk<MyRemoteDevice>(relaxed = true)
        every { deviceB.deviceId } returns 102L
        every { deviceB.deviceType } returns DeviceType.BIKE_POWER
        every { deviceB.isSearching } returns false
        every { deviceB.isReceivingData } returns false

        setCurrentlySearching(deviceManager, deviceA)
        deviceManager.searchQueue.clear()
        deviceManager.searchQueue.addLast(deviceB)

        // Simulate alien device (ID = 999) firing SEARCHING_STOPPED_FOR_ONE_INTENT
        val alienIntent = mockk<Intent>()
        every { alienIntent.getLongExtra(BANALService.DEVICE_ID, -1) } returns 999L
        every { alienIntent.getBooleanExtra(BANALService.SEARCHING_FINISHED_SUCCESS, false) } returns false

        val receiver = deviceManager.searchingStoppedForOneReceiver
        receiver.onReceive(mockBanalService, alienIntent)

        // Verify Device A remains currently searching
        assertSame(deviceA, deviceManager.currentlySearchingForRemoteDevice)

        // Verify Device B is NOT popped from mSearchQueue
        assertEquals(1, deviceManager.searchQueue.size)
        assertSame(deviceB, deviceManager.searchQueue.peekFirst())

        // Verify Device B was NOT started
        verify(exactly = 0) { deviceB.startSearching() }
    }

    @Test
    fun testMatchingDeviceEventAdvancesQueueToNextDevice() {
        val deviceManager = DeviceManager(mockBanalService, mockSensorManager)

        val deviceA = mockk<MyRemoteDevice>(relaxed = true)
        every { deviceA.deviceId } returns 101L
        every { deviceA.deviceType } returns DeviceType.HRM

        val deviceB = mockk<MyRemoteDevice>(relaxed = true)
        every { deviceB.deviceId } returns 102L
        every { deviceB.deviceType } returns DeviceType.HRM
        every { deviceB.isSearching } returns false
        every { deviceB.isReceivingData } returns false

        setCurrentlySearching(deviceManager, deviceA)
        deviceManager.searchQueue.clear()
        deviceManager.searchQueue.addLast(deviceB)

        // Simulate matching device A firing stop intent
        val matchingIntent = mockk<Intent>()
        every { matchingIntent.getLongExtra(BANALService.DEVICE_ID, -1) } returns 101L
        every { matchingIntent.getBooleanExtra(BANALService.SEARCHING_FINISHED_SUCCESS, false) } returns true

        val receiver = deviceManager.searchingStoppedForOneReceiver
        receiver.onReceive(mockBanalService, matchingIntent)

        // Verify queue advanced to Device B
        assertSame(deviceB, deviceManager.currentlySearchingForRemoteDevice)
        assertTrue(deviceManager.searchQueue.isEmpty())
        verify(exactly = 1) { deviceB.startSearching() }
    }

    /**
     * TST-CON-051.1, TST-CON-051.2: Multi-sensor queue [HR1 -> offline BLE Radar -> HR2] during
     * active/paused workout advances immediately to HR2 on Radar timeout, clears isSearching() after
     * queue drain, and preserves the Radar in mMyRemoteDevices when tries <= 1.
     */
    @Test
    fun testMultiSensorQueue_radarTimeoutDuringWorkout_advancesToSecondHrAndPreservesRadarOnTriesExhausted() {
        val deviceManager = DeviceManager(mockBanalService, mockSensorManager)

        val hr1 = mockk<MyRemoteDevice>(relaxed = true)
        every { hr1.deviceId } returns 101L
        every { hr1.deviceType } returns DeviceType.HRM

        val offlineRadar = mockk<MyRemoteDevice>(relaxed = true)
        every { offlineRadar.deviceId } returns 102L
        every { offlineRadar.deviceType } returns DeviceType.BIKE_RADAR
        every { offlineRadar.isSearching } returns false
        every { offlineRadar.isReceivingData } returns false
        every { offlineRadar.shouldKeepAliveOnSearchTimeout() } returns true

        val hr2 = mockk<MyRemoteDevice>(relaxed = true)
        every { hr2.deviceId } returns 103L
        every { hr2.deviceType } returns DeviceType.HRM
        every { hr2.isSearching } returns false
        every { hr2.isReceivingData } returns false

        val devicesMap = getRemoteDevicesMap(deviceManager)
        devicesMap[101L] = hr1
        devicesMap[102L] = offlineRadar
        devicesMap[103L] = hr2

        setCurrentlySearching(deviceManager, hr1)
        setDeviceTries(deviceManager, offlineRadar, 1)
        setDeviceTries(deviceManager, hr2, 1)
        deviceManager.searchQueue.clear()
        deviceManager.searchQueue.addLast(offlineRadar)
        deviceManager.searchQueue.addLast(hr2)

        val receiver = deviceManager.searchingStoppedForOneReceiver

        // 1. HR1 found -> queue advances to offline Radar
        val hr1Found = mockk<Intent>()
        every { hr1Found.getLongExtra(BANALService.DEVICE_ID, -1) } returns 101L
        every { hr1Found.getBooleanExtra(BANALService.SEARCHING_FINISHED_SUCCESS, false) } returns true
        receiver.onReceive(mockBanalService, hr1Found)

        assertSame(offlineRadar, deviceManager.currentlySearchingForRemoteDevice)
        assertTrue(deviceManager.isSearchingForARemoteDevice())
        verify(exactly = 1) { offlineRadar.startSearching() }

        // 2. Radar times out (success=false, tries=1) -> must NOT shut down Radar, must advance to HR2
        val radarTimeout = mockk<Intent>()
        every { radarTimeout.getLongExtra(BANALService.DEVICE_ID, -1) } returns 102L
        every { radarTimeout.getBooleanExtra(BANALService.SEARCHING_FINISHED_SUCCESS, false) } returns false
        receiver.onReceive(mockBanalService, radarTimeout)

        verify(exactly = 0) { offlineRadar.shutDown() }
        assertTrue("Active-workout reconnecting device must stay registered", devicesMap.containsKey(102L))
        assertSame(hr2, deviceManager.currentlySearchingForRemoteDevice)
        verify(exactly = 1) { hr2.startSearching() }

        // 3. HR2 finishes -> queue drains and BANALService.isSearching() / DeviceManager.isSearchingForARemoteDevice() becomes false
        val hr2Found = mockk<Intent>()
        every { hr2Found.getLongExtra(BANALService.DEVICE_ID, -1) } returns 103L
        every { hr2Found.getBooleanExtra(BANALService.SEARCHING_FINISHED_SUCCESS, false) } returns true
        receiver.onReceive(mockBanalService, hr2Found)

        assertEquals(null, deviceManager.currentlySearchingForRemoteDevice)
        assertEquals(false, deviceManager.isSearchingForARemoteDevice())
        assertTrue(deviceManager.searchQueue.isEmpty())
    }

    /**
     * TST-CON-051.2 / TST-CON-052.2: When periodic re-search is disabled, shouldKeepAliveOnSearchTimeout() == false
     * preserves REQ-CON-036.1 offline startup battery bounding: tries <= 1 shuts down and removes device.
     */
    @Test
    fun testTriesExhausted_whenKeepAliveFalseAndPeriodicDisabled_shutsDownAndRemovesOfflineDevice() {
        val mockPrefs = mockk<android.content.SharedPreferences>(relaxed = true)
        mockkStatic(androidx.preference.PreferenceManager::class)
        every { androidx.preference.PreferenceManager.getDefaultSharedPreferences(mockBanalService) } returns mockPrefs
        every { mockPrefs.contains(com.atrainingtracker.trainingtracker.settings.SensorSearchSettings.SP_PERIODIC_RESEARCH_ENABLED) } returns true
        every { mockPrefs.getBoolean(com.atrainingtracker.trainingtracker.settings.SensorSearchSettings.SP_PERIODIC_RESEARCH_ENABLED, true) } returns false

        val deviceManager = DeviceManager(mockBanalService, mockSensorManager)

        val offlineSensor = mockk<MyRemoteDevice>(relaxed = true)
        every { offlineSensor.deviceId } returns 201L
        every { offlineSensor.deviceType } returns DeviceType.BIKE_RADAR
        every { offlineSensor.shouldKeepAliveOnSearchTimeout() } returns false

        val nextHr = mockk<MyRemoteDevice>(relaxed = true)
        every { nextHr.deviceId } returns 202L
        every { nextHr.deviceType } returns DeviceType.HRM
        every { nextHr.isSearching } returns false
        every { nextHr.isReceivingData } returns false

        val devicesMap = getRemoteDevicesMap(deviceManager)
        devicesMap[201L] = offlineSensor
        devicesMap[202L] = nextHr

        setCurrentlySearching(deviceManager, offlineSensor)
        setDeviceTries(deviceManager, offlineSensor, 1)
        deviceManager.searchQueue.clear()
        deviceManager.searchQueue.addLast(nextHr)

        val timeoutIntent = mockk<Intent>()
        every { timeoutIntent.getLongExtra(BANALService.DEVICE_ID, -1) } returns 201L
        every { timeoutIntent.getBooleanExtra(BANALService.SEARCHING_FINISHED_SUCCESS, false) } returns false

        deviceManager.searchingStoppedForOneReceiver.onReceive(mockBanalService, timeoutIntent)

        verify(exactly = 1) { offlineSensor.shutDown() }
        assertEquals(false, devicesMap.containsKey(201L))
        assertSame(nextHr, deviceManager.currentlySearchingForRemoteDevice)
        verify(exactly = 1) { nextHr.startSearching() }
    }

    /**
     * TST-CON-052.2: When periodic re-search is enabled (default), tries <= 1 exhaustion retains
     * a previously connected MIA sensor (hasConnectedInSession() == true) and schedules extended
     * backoff re-enqueue (32s -> 60s default) while advancing the active queue immediately (REQ-CON-051),
     * whereas a never-connected sensor gives up cleanly with 0 timers.
     */
    @Test
    fun testTriesExhausted_whenPeriodicResearchEnabled_retainsOnlyMiaDeviceAndGivesUpNeverConnected() {
        val deviceManager = DeviceManager(mockBanalService, mockSensorManager)
        val scheduled = mutableListOf<Pair<Long, Runnable>>()
        deviceManager.periodicRetryCoordinator.setSchedulerForTesting(
            scheduleDelayed = { delayMs, runnable -> scheduled.add(delayMs to runnable) },
            cancelScheduled = {}
        )

        val neverConnectedSensor = mockk<MyRemoteDevice>(relaxed = true)
        every { neverConnectedSensor.deviceId } returns 300L
        every { neverConnectedSensor.deviceType } returns DeviceType.HRM
        every { neverConnectedSensor.shouldKeepAliveOnSearchTimeout() } returns false
        every { neverConnectedSensor.hasConnectedInSession() } returns false
        every { neverConnectedSensor.isReceivingData } returns false
        every { neverConnectedSensor.isSearching } returns false

        val miaSensor = mockk<MyRemoteDevice>(relaxed = true)
        every { miaSensor.deviceId } returns 301L
        every { miaSensor.deviceType } returns DeviceType.HRM
        every { miaSensor.shouldKeepAliveOnSearchTimeout() } returns false
        every { miaSensor.hasConnectedInSession() } returns true
        every { miaSensor.isReceivingData } returns false
        every { miaSensor.isSearching } returns false

        val nextDevice = mockk<MyRemoteDevice>(relaxed = true)
        every { nextDevice.deviceId } returns 302L
        every { nextDevice.deviceType } returns DeviceType.BIKE_SPEED
        every { nextDevice.isReceivingData } returns false
        every { nextDevice.isSearching } returns false

        val devicesMap = getRemoteDevicesMap(deviceManager)
        devicesMap[300L] = neverConnectedSensor
        devicesMap[301L] = miaSensor
        devicesMap[302L] = nextDevice

        setCurrentlySearching(deviceManager, neverConnectedSensor)
        setDeviceTries(deviceManager, neverConnectedSensor, 1)
        setDeviceTries(deviceManager, miaSensor, 1)
        deviceManager.searchQueue.clear()
        deviceManager.searchQueue.addLast(miaSensor)
        deviceManager.searchQueue.addLast(nextDevice)

        // 1. Never-connected sensor A exhausts tries -> shuts down & removed with ZERO periodic timers
        val neverTimeout = mockk<Intent>()
        every { neverTimeout.getLongExtra(BANALService.DEVICE_ID, -1) } returns 300L
        every { neverTimeout.getBooleanExtra(BANALService.SEARCHING_FINISHED_SUCCESS, false) } returns false
        deviceManager.searchingStoppedForOneReceiver.onReceive(mockBanalService, neverTimeout)

        verify(exactly = 1) { neverConnectedSensor.shutDown() }
        assertEquals(false, devicesMap.containsKey(300L))
        assertEquals(0, scheduled.size)
        assertSame(miaSensor, deviceManager.currentlySearchingForRemoteDevice)

        // 2. MIA sensor B exhausts tries -> retained & schedules 32s retry while advancing to nextDevice
        val timeoutIntent = mockk<Intent>()
        every { timeoutIntent.getLongExtra(BANALService.DEVICE_ID, -1) } returns 301L
        every { timeoutIntent.getBooleanExtra(BANALService.SEARCHING_FINISHED_SUCCESS, false) } returns false
        deviceManager.searchingStoppedForOneReceiver.onReceive(mockBanalService, timeoutIntent)

        verify(exactly = 0) { miaSensor.shutDown() }
        assertTrue(devicesMap.containsKey(301L))
        assertSame(nextDevice, deviceManager.currentlySearchingForRemoteDevice)
        verify(exactly = 1) { nextDevice.startSearching() }

        assertEquals(1, scheduled.size)
        assertEquals(32_000L, scheduled[0].first)

        // Finish nextDevice search so queue becomes idle
        val nextDone = mockk<Intent>()
        every { nextDone.getLongExtra(BANALService.DEVICE_ID, -1) } returns 302L
        every { nextDone.getBooleanExtra(BANALService.SEARCHING_FINISHED_SUCCESS, false) } returns true
        deviceManager.searchingStoppedForOneReceiver.onReceive(mockBanalService, nextDone)
        assertEquals(null, deviceManager.currentlySearchingForRemoteDevice)

        // Fire periodic retry -> miaSensor is re-enqueued and started; next exhaustion steps to 60s (1m default)
        scheduled[0].second.run()
        assertSame(miaSensor, deviceManager.currentlySearchingForRemoteDevice)
        verify(exactly = 2) { miaSensor.startSearching() }

        deviceManager.searchingStoppedForOneReceiver.onReceive(mockBanalService, timeoutIntent)
        assertEquals(2, scheduled.size)
        assertEquals(60_000L, scheduled[1].first)
    }

    /**
     * ATT-8965 Bounce 2 / ATT-9178: If periodic re-search is disabled while a retry timer is pending
     * for a lost/MIA device, firing the runnable MUST clean up delay state, invoke shutDown(), and
     * remove the zombie device from mMyRemoteDevices.
     */
    @Test
    fun testTriesExhausted_whenDisabledWhileRetryPending_givesUpAndRemovesZombieDevice() {
        val mockPrefs = mockk<android.content.SharedPreferences>(relaxed = true)
        mockkStatic(androidx.preference.PreferenceManager::class)
        every { androidx.preference.PreferenceManager.getDefaultSharedPreferences(mockBanalService) } returns mockPrefs
        var enabled = true
        every { mockPrefs.contains(com.atrainingtracker.trainingtracker.settings.SensorSearchSettings.SP_PERIODIC_RESEARCH_ENABLED) } returns true
        every { mockPrefs.getBoolean(com.atrainingtracker.trainingtracker.settings.SensorSearchSettings.SP_PERIODIC_RESEARCH_ENABLED, true) } answers { enabled }

        val deviceManager = DeviceManager(mockBanalService, mockSensorManager)
        val scheduled = mutableListOf<Pair<Long, Runnable>>()
        deviceManager.periodicRetryCoordinator.setSchedulerForTesting(
            scheduleDelayed = { delayMs, runnable -> scheduled.add(delayMs to runnable) },
            cancelScheduled = {}
        )

        val miaSensor = mockk<MyRemoteDevice>(relaxed = true)
        every { miaSensor.deviceId } returns 401L
        every { miaSensor.deviceType } returns DeviceType.HRM
        every { miaSensor.shouldKeepAliveOnSearchTimeout() } returns false
        every { miaSensor.hasConnectedInSession() } returns true
        every { miaSensor.isReceivingData } returns false

        val devicesMap = getRemoteDevicesMap(deviceManager)
        devicesMap[401L] = miaSensor
        setCurrentlySearching(deviceManager, miaSensor)
        setDeviceTries(deviceManager, miaSensor, 1)

        val timeoutIntent = mockk<Intent>()
        every { timeoutIntent.getLongExtra(BANALService.DEVICE_ID, -1) } returns 401L
        every { timeoutIntent.getBooleanExtra(BANALService.SEARCHING_FINISHED_SUCCESS, false) } returns false
        deviceManager.searchingStoppedForOneReceiver.onReceive(mockBanalService, timeoutIntent)

        assertTrue(devicesMap.containsKey(401L))
        assertEquals(1, scheduled.size)

        // Toggle disabled before scheduled periodic retry executes -> MUST shut down and remove zombie device
        enabled = false
        scheduled[0].second.run()

        verify(exactly = 1) { miaSensor.shutDown() }
        assertEquals(false, devicesMap.containsKey(401L))
        verify(exactly = 0) { miaSensor.startSearching() }
    }

    /**
     * TST-CON-052.2 (ATT-9178): DeviceManager eagerly constructs mPeriodicRetryCoordinator capturing
     * mid-workout TRACKING mode; on TRACKING -> READY broadcast, pending retries cancel and
     * resetSessionConnectionState() runs strictly on disconnected MIA devices while live sensors remain untouched.
     */
    @Test
    fun testWorkoutEndTrackingStateChanged_constructedMidWorkout_resetsDisconnectedMiaAndPreservesConnected() {
        every { TrainingApplication.getTrackingMode() } returns com.atrainingtracker.trainingtracker.TrackingMode.TRACKING
        every { TrainingApplication.getNumberOfSearchTries() } returns 3
        val deviceManager = DeviceManager(mockBanalService, mockSensorManager)

        val disconnectedMia = mockk<MyRemoteDevice>(relaxed = true)
        every { disconnectedMia.deviceId } returns 501L
        every { disconnectedMia.isReceivingData } returns false
        val liveConnected = mockk<MyRemoteDevice>(relaxed = true)
        every { liveConnected.deviceId } returns 502L
        every { liveConnected.isReceivingData } returns true

        val devicesMap = getRemoteDevicesMap(deviceManager)
        devicesMap[501L] = disconnectedMia
        devicesMap[502L] = liveConnected

        // Trigger TRACKING -> READY via mTrackingStateChangedReceiver
        every { TrainingApplication.getTrackingMode() } returns com.atrainingtracker.trainingtracker.TrackingMode.READY
        val receiver = deviceManager.getTrackingStateChangedReceiverForTesting()
        setCurrentlySearching(deviceManager, liveConnected) // prevent startSearchForPairedDevices DB queries
        receiver.onReceive(mockBanalService, mockk(relaxed = true))

        verify(exactly = 1) { disconnectedMia.resetSessionConnectionState() }
        verify(exactly = 0) { liveConnected.resetSessionConnectionState() }
        setCurrentlySearching(deviceManager, null)
    }

    /**
     * TST-SET-125.3: 3 absent keep-alive paired BLE sensors during active workout with tries=3 each
     * execute strictly 1 search per device (3 total instead of 9), remove deviceTries entries without
     * re-enqueueing tries 2..3, stay registered in mMyRemoteDevices, and drain the queue cleanly.
     */
    @Test
    fun testThreeAbsentKeepAliveDevices_withTries3_searchedOnceAndDeviceTriesCleared_TST_SET_125_3() {
        val deviceManager = DeviceManager(mockBanalService, mockSensorManager)
        val devicesMap = getRemoteDevicesMap(deviceManager)
        val triesMap = deviceManager.getMyRemoteDeviceTriesForTesting()

        val d1 = mockk<MyRemoteDevice>(relaxed = true)
        val d2 = mockk<MyRemoteDevice>(relaxed = true)
        val d3 = mockk<MyRemoteDevice>(relaxed = true)
        listOf(101L to d1, 102L to d2, 103L to d3).forEach { (id, dev) ->
            every { dev.deviceId } returns id
            every { dev.deviceType } returns DeviceType.HRM
            every { dev.isSearching } returns false
            every { dev.isReceivingData } returns false
            every { dev.shouldKeepAliveOnSearchTimeout() } returns true
            devicesMap[id] = dev
            setDeviceTries(deviceManager, dev, 3)
        }

        setCurrentlySearching(deviceManager, d1)
        deviceManager.searchQueue.clear()
        deviceManager.searchQueue.addLast(d2)
        deviceManager.searchQueue.addLast(d3)

        val receiver = deviceManager.searchingStoppedForOneReceiver
        for (id in listOf(101L, 102L, 103L)) {
            val timeoutIntent = mockk<Intent>()
            every { timeoutIntent.getLongExtra(BANALService.DEVICE_ID, -1) } returns id
            every { timeoutIntent.getBooleanExtra(BANALService.SEARCHING_FINISHED_SUCCESS, false) } returns false
            receiver.onReceive(mockBanalService, timeoutIntent)
        }

        // d1 was already searching, d2 & d3 each started strictly once (zero tries 2..3 re-enqueues)
        verify(exactly = 0) { d1.startSearching() }
        verify(exactly = 1) { d2.startSearching() }
        verify(exactly = 1) { d3.startSearching() }
        listOf(d1, d2, d3).forEach { dev ->
            verify(exactly = 0) { dev.shutDown() }
            assertEquals("deviceTries entry must be cleaned for keep-alive device", false, triesMap.containsKey(dev))
        }
        assertTrue(devicesMap.containsKey(101L) && devicesMap.containsKey(102L) && devicesMap.containsKey(103L))
        assertTrue(deviceManager.searchQueue.isEmpty())
        assertEquals(null, deviceManager.currentlySearchingForRemoteDevice)
        assertEquals(false, deviceManager.isSearchingForARemoteDevice())
    }

    /**
     * TST-CON-069.2: When an offline Polar sensor ahead of a reachable BLE bike speed sensor finishes
     * searching at the user-configured timeout (5s instead of 15s) and emits SEARCHING_STOPPED_FOR_ONE_INTENT
     * with success=false, DeviceManager immediately advances mSearchQueue to search the next BLE sensor.
     */
    @Test
    @Tst("TST-CON-069.2")
    fun testOfflinePolarSearchTimeout_advancesQueueImmediatelyToNextBleSensor_TST_CON_069_2() {
        val deviceManager = DeviceManager(mockBanalService, mockSensorManager)
        val devicesMap = getRemoteDevicesMap(deviceManager)

        val offlinePolar = mockk<MyRemoteDevice>(relaxed = true)
        val reachableBikeSpeed = mockk<MyRemoteDevice>(relaxed = true)
        every { offlinePolar.deviceId } returns 201L
        every { offlinePolar.deviceType } returns DeviceType.HRM
        every { offlinePolar.isSearching } returns false
        every { offlinePolar.isReceivingData } returns false
        every { offlinePolar.hasConnectedInSession() } returns false
        every { offlinePolar.shouldKeepAliveOnSearchTimeout() } returns false

        every { reachableBikeSpeed.deviceId } returns 202L
        every { reachableBikeSpeed.deviceType } returns DeviceType.BIKE_SPEED
        every { reachableBikeSpeed.isSearching } returns false
        every { reachableBikeSpeed.isReceivingData } returns false

        devicesMap[201L] = offlinePolar
        devicesMap[202L] = reachableBikeSpeed
        setDeviceTries(deviceManager, offlinePolar, 1)
        setDeviceTries(deviceManager, reachableBikeSpeed, 1)
        setCurrentlySearching(deviceManager, offlinePolar)
        deviceManager.searchQueue.clear()
        deviceManager.searchQueue.addLast(reachableBikeSpeed)

        val timeoutIntent = mockk<Intent>()
        every { timeoutIntent.getLongExtra(BANALService.DEVICE_ID, -1) } returns 201L
        every { timeoutIntent.getBooleanExtra(BANALService.SEARCHING_FINISHED_SUCCESS, false) } returns false
        deviceManager.searchingStoppedForOneReceiver.onReceive(mockBanalService, timeoutIntent)

        verify(exactly = 1) { offlinePolar.shutDown() }
        verify(exactly = 1) { reachableBikeSpeed.startSearching() }
        assertSame(
            "Next BLE bike speed sensor must become active immediately after Polar timeout",
            reachableBikeSpeed,
            deviceManager.currentlySearchingForRemoteDevice
        )
        setCurrentlySearching(deviceManager, null)
    }

    @Test
    @Tst("TST-CON-071.3")
    fun pairedBleSearch_outsideLockDispatchSingleScanAndDuplicateStateOnSafety_tstCon071_3() {
        val deviceManager = DeviceManager(mockBanalService, mockSensorManager)
        var heldLockInStartSearching: Boolean? = null
        var heldLockInFinishedBroadcast: Boolean? = null

        val bleSensor = mockk<MyRemoteDevice>(relaxed = true)
        every { bleSensor.deviceId } returns 301L
        every { bleSensor.deviceType } returns DeviceType.BIKE_POWER
        every { bleSensor.isSearching } returns false
        every { bleSensor.isReceivingData } returns false
        every { bleSensor.startSearching() } answers {
            heldLockInStartSearching = Thread.holdsLock(deviceManager.searchQueue)
        }
        every { mockBanalService.sendBroadcast(any()) } answers {
            heldLockInFinishedBroadcast = Thread.holdsLock(deviceManager.searchQueue)
        }

        // 1) searchForNextRemoteDevice() must release mSearchQueue BEFORE calling next.startSearching()
        setCurrentlySearching(deviceManager, null)
        deviceManager.searchQueue.clear()
        deviceManager.searchQueue.addLast(bleSensor)
        deviceManager.searchForNextRemoteDevice()
        assertEquals(false, heldLockInStartSearching)
        assertSame(bleSensor, deviceManager.currentlySearchingForRemoteDevice)

        // 2) Duplicate BT STATE_ON while a search is already healthy must NOT clobber or restart search
        val onMethod = DeviceManager::class.java.getDeclaredMethod("onBluetoothAdapterTurnedOn").apply {
            isAccessible = true
        }
        onMethod.invoke(deviceManager)
        assertSame("Duplicate STATE_ON must preserve active searching device", bleSensor, deviceManager.currentlySearchingForRemoteDevice)
        verify(exactly = 1) { bleSensor.startSearching() }

        // 3) Queue drain releases mSearchQueue BEFORE endPairedSearchSession() & SEARCHING_FINISHED_FOR_ALL broadcast
        setCurrentlySearching(deviceManager, null)
        deviceManager.searchQueue.clear()
        deviceManager.searchForNextRemoteDevice()
        assertEquals(false, heldLockInFinishedBroadcast)
        assertEquals(false, BleScanCoordinator.isPairedSessionActive())

        setCurrentlySearching(deviceManager, null)
        deviceManager.shutDown()
    }

    @Test
    @Tst("TST-CON-073.4")
    fun pairedSearchQueueLockingDeduplicationPostLockShutdownAndInstanceIsolation_tstCon073_4() {
        // 1. Two DeviceManager instances have completely isolated cMyRemoteDeviceCurrentlySearchingFor / isSearchingForARemoteDevice()
        val dm1 = DeviceManager(mockBanalService, mockSensorManager)
        val dm2 = DeviceManager(mockBanalService, mockSensorManager)
        val dev1 = mockk<MyRemoteDevice>(relaxed = true)
        every { dev1.deviceId } returns 801L
        every { dev1.deviceType } returns DeviceType.HRM
        every { dev1.shouldKeepAliveOnSearchTimeout() } returns false
        every { dev1.hasConnectedInSession() } returns false

        setCurrentlySearching(dm1, dev1)
        assertTrue("dm1 must report searching", dm1.isSearchingForARemoteDevice())
        assertEquals("dm2 must NOT see dm1's searching device (instance-scoped)", false, dm2.isSearchingForARemoteDevice())
        assertEquals(null, dm2.currentlySearchingForRemoteDevice)

        // 2. Give-up shutDown() on SEARCHING_STOPPED_FOR_ONE executes strictly OUTSIDE synchronized(mSearchQueue)
        val heldLockDuringShutdown = java.util.concurrent.atomic.AtomicBoolean(true)
        every { dev1.shutDown() } answers { heldLockDuringShutdown.set(Thread.holdsLock(dm1.searchQueue)) }
        getRemoteDevicesMap(dm1)[801L] = dev1
        setDeviceTries(dm1, dev1, 1)

        val stopIntent = mockk<Intent>()
        every { stopIntent.getLongExtra(BANALService.DEVICE_ID, -1) } returns 801L
        every { stopIntent.getBooleanExtra(BANALService.SEARCHING_FINISHED_SUCCESS, false) } returns false
        dm1.searchingStoppedForOneReceiver.onReceive(mockBanalService, stopIntent)

        verify(exactly = 1) { dev1.shutDown() }
        assertEquals("Give-up shutDown() must execute outside synchronized(mSearchQueue)", false, heldLockDuringShutdown.get())
        assertEquals("Given-up device must be removed from mMyRemoteDevices", false, getRemoteDevicesMap(dm1).containsKey(801L))

        // 3. Dead field mLiveImuHandoffGenerations is removed from DeviceManager
        val hasDeadField = DeviceManager::class.java.declaredFields.any { it.name == "mLiveImuHandoffGenerations" }
        assertEquals("Dead write-only mLiveImuHandoffGenerations must be removed", false, hasDeadField)

        dm1.shutDown()
        dm2.shutDown()
    }

    @Test
    @Tst("TST-CON-077.2")
    fun startSearchForPairedDevices_hrmScoped_idleIsolatesHrmAndPreservesConnectedNonHrm_tstCon077_2() {
        every { TrainingApplication.getNumberOfSearchTries() } returns 3
        every { TrainingApplication.searchOnlyForSportSpecificDevices() } returns true
        every { TrainingApplication.getTrackingMode() } returns com.atrainingtracker.trainingtracker.TrackingMode.READY
        every { mockBanalService.userSelectedBSportType } returns com.atrainingtracker.banalservice.BSportType.BIKE

        val registry = mockk<DeviceRegistryGateway>(relaxed = true)
        every { registry.getPairedRemoteDeviceRecords(com.atrainingtracker.banalservice.Protocol.BLUETOOTH_LE) } returns listOf(
            PairedRemoteDeviceRecord(11L, true, DeviceType.BIKE_SPEED, 0, "AA:BB:CC:DD:EE:11"),
            PairedRemoteDeviceRecord(12L, true, DeviceType.BIKE_RADAR, 0, "AA:BB:CC:DD:EE:12"),
            PairedRemoteDeviceRecord(13L, true, DeviceType.HRM, 0, "AA:BB:CC:DD:EE:13")
        )
        every { registry.getPairedRemoteDeviceRecords(com.atrainingtracker.banalservice.Protocol.ANT_PLUS) } returns listOf(
            PairedRemoteDeviceRecord(21L, true, DeviceType.RUN_SPEED, 1001, null),
            PairedRemoteDeviceRecord(22L, true, DeviceType.HRM, 1002, null)
        )

        val dm = spyk(DeviceManager(mockBanalService, mockSensorManager, registry))
        every { dm.isFreeTierQuotaRestricted() } returns false
        val bleHrm = mockk<MyRemoteDevice>(relaxed = true).apply {
            every { deviceId } returns 13L; every { deviceType } returns DeviceType.HRM
            every { isSearching } returns false; every { isReceivingData } returns false
        }
        val antHrm = mockk<MyRemoteDevice>(relaxed = true).apply {
            every { deviceId } returns 22L; every { deviceType } returns DeviceType.HRM
            every { isSearching } returns false; every { isReceivingData } returns false
        }
        val connectedBike = mockk<MyRemoteDevice>(relaxed = true).apply {
            every { deviceId } returns 99L; every { deviceType } returns DeviceType.BIKE_POWER
            every { isReceivingData } returns true; every { hasConnectedInSession() } returns true
        }
        getRemoteDevicesMap(dm)[99L] = connectedBike

        every { dm.createNewBluetoothLEDevice(13L, DeviceType.HRM, "AA:BB:CC:DD:EE:13") } answers {
            getRemoteDevicesMap(dm)[13L] = bleHrm; dm.searchQueue.addFirst(bleHrm); bleHrm
        }
        every { dm.createNewANTDevice(22L, DeviceType.HRM, 1002) } answers {
            getRemoteDevicesMap(dm)[22L] = antHrm; dm.searchQueue.addFirst(antHrm); antHrm
        }

        dm.startSearchForPairedDevices(DeviceType.HRM)

        verify(exactly = 0) { dm.createNewBluetoothLEDevice(11L, any(), any()) }
        verify(exactly = 0) { dm.createNewBluetoothLEDevice(12L, any(), any()) }
        verify(exactly = 0) { dm.createNewANTDevice(21L, any(), any()) }
        verify(exactly = 1) { dm.createNewBluetoothLEDevice(13L, DeviceType.HRM, "AA:BB:CC:DD:EE:13") }
        verify(exactly = 1) { dm.createNewANTDevice(22L, DeviceType.HRM, 1002) }
        assertTrue("Connected non-HRM sensor must stay untouched", getRemoteDevicesMap(dm).containsKey(99L))
        verify(exactly = 0) { connectedBike.shutDown() }
        val activeOrQueued = listOfNotNull(dm.currentlySearchingForRemoteDevice) + dm.searchQueue.toList()
        assertEquals(setOf(bleHrm, antHrm), activeOrQueued.toSet())

        // Zero paired HRMs -> immediate SEARCHING_FINISHED_FOR_ALL_INTENT with 0 OS scans
        setCurrentlySearching(dm, null)
        dm.searchQueue.clear()
        getRemoteDevicesMap(dm).clear()
        every { registry.getPairedRemoteDeviceRecords(any()) } returns listOf(
            PairedRemoteDeviceRecord(31L, true, DeviceType.BIKE_SPEED, 0, "AA:BB:CC:DD:EE:31")
        )
        dm.startSearchForPairedDevices(DeviceType.HRM)
        assertEquals(null, dm.currentlySearchingForRemoteDevice)
        assertEquals(false, BleScanCoordinator.isOsScanning())
        dm.shutDown()
    }

    @Test
    @Tst("TST-CON-077.3")
    fun startSearchForPairedDevices_activeReprioritizationOutsideLockTeardownAndWidening_tstCon077_3() {
        every { TrainingApplication.getNumberOfSearchTries() } returns 3
        every { TrainingApplication.getTrackingMode() } returns com.atrainingtracker.trainingtracker.TrackingMode.READY

        val registry = mockk<DeviceRegistryGateway>(relaxed = true)
        val dm = spyk(DeviceManager(mockBanalService, mockSensorManager, registry))
        every { dm.isFreeTierQuotaRestricted() } returns false

        val bikeCur = mockk<MyRemoteDevice>(relaxed = true).apply {
            every { deviceId } returns 501L; every { deviceType } returns DeviceType.BIKE_SPEED
            every { isReceivingData } returns false; every { hasConnectedInSession() } returns false
        }
        val bikeQueued = mockk<MyRemoteDevice>(relaxed = true).apply {
            every { deviceId } returns 502L; every { deviceType } returns DeviceType.BIKE_POWER
            every { isReceivingData } returns false; every { hasConnectedInSession() } returns false
        }
        val hrm = mockk<MyRemoteDevice>(relaxed = true).apply {
            every { deviceId } returns 503L; every { deviceType } returns DeviceType.HRM
            every { isReceivingData } returns false; every { isSearching } returns false
        }
        val heldLockOnEvictShutdown = java.util.concurrent.atomic.AtomicBoolean(true)
        every { bikeQueued.shutDown() } answers { heldLockOnEvictShutdown.set(Thread.holdsLock(dm.searchQueue)) }

        getRemoteDevicesMap(dm)[501L] = bikeCur
        getRemoteDevicesMap(dm)[502L] = bikeQueued
        getRemoteDevicesMap(dm)[503L] = hrm
        setCurrentlySearching(dm, bikeCur)
        dm.searchQueue.clear()
        dm.searchQueue.addLast(bikeQueued)
        dm.searchQueue.addLast(hrm)
        setDeviceTries(dm, bikeCur, 3)
        setDeviceTries(dm, bikeQueued, 3)

        // 1. Active unscoped -> scoped HRM reprioritization
        dm.startSearchForPairedDevices(DeviceType.HRM)

        verify(exactly = 1) { bikeQueued.shutDown() }
        assertEquals("Evicted device shutDown() must execute outside mSearchQueue lock", false, heldLockOnEvictShutdown.get())
        assertEquals(false, getRemoteDevicesMap(dm).containsKey(502L))
        verify(exactly = 0) { bikeCur.shutDown() }
        assertEquals(1, dm.getMyRemoteDeviceTriesForTesting()[bikeCur])
        assertSame(hrm, dm.searchQueue.peekFirst())
        assertEquals(1, dm.searchQueue.size)

        // 2. Active scoped (HRM) -> unscoped widening must NOT early-return; queues newly paired bike sensor
        val bikeWidened = mockk<MyRemoteDevice>(relaxed = true).apply {
            every { deviceId } returns 504L; every { deviceType } returns DeviceType.BIKE_RADAR
            every { isReceivingData } returns false
        }
        every { registry.getPairedRemoteDeviceRecords(com.atrainingtracker.banalservice.Protocol.BLUETOOTH_LE) } returns listOf(
            PairedRemoteDeviceRecord(504L, true, DeviceType.BIKE_RADAR, 0, "AA:BB:CC:DD:EE:54")
        )
        every { dm.createNewBluetoothLEDevice(504L, DeviceType.BIKE_RADAR, "AA:BB:CC:DD:EE:54") } answers {
            getRemoteDevicesMap(dm)[504L] = bikeWidened; dm.searchQueue.addFirst(bikeWidened); bikeWidened
        }

        dm.startSearchForPairedDevices()

        verify(exactly = 1) { dm.createNewBluetoothLEDevice(504L, DeviceType.BIKE_RADAR, "AA:BB:CC:DD:EE:54") }
        assertEquals(listOf(hrm, bikeWidened), dm.searchQueue.toList())

        // 3. Subsequent unscoped -> unscoped (mActiveSearchDeviceTypeFilter == null) merges missing & newly re-instantiated sensors behind currentlySearching (REQ-CON-076.4, ATT-11072)
        val unqueuedLost = mockk<MyRemoteDevice>(relaxed = true).apply {
            every { deviceId } returns 505L; every { deviceType } returns DeviceType.BIKE_CADENCE
            every { isReceivingData } returns false; every { hasConnectedInSession() } returns true
        }
        val newlyRecreated = mockk<MyRemoteDevice>(relaxed = true).apply {
            every { deviceId } returns 506L; every { deviceType } returns DeviceType.RUN_SPEED
            every { isReceivingData } returns false
        }
        getRemoteDevicesMap(dm)[505L] = unqueuedLost
        every { registry.getPairedRemoteDeviceRecords(com.atrainingtracker.banalservice.Protocol.BLUETOOTH_LE) } returns listOf(
            PairedRemoteDeviceRecord(506L, true, DeviceType.RUN_SPEED, 0, "AA:BB:CC:DD:EE:56")
        )
        every { dm.createNewBluetoothLEDevice(506L, DeviceType.RUN_SPEED, "AA:BB:CC:DD:EE:56") } answers {
            getRemoteDevicesMap(dm)[506L] = newlyRecreated; newlyRecreated
        }
        dm.startSearchForPairedDevices()
        assertSame("In-flight currentlySearching must NOT be interrupted", bikeCur, dm.currentlySearchingForRemoteDevice)
        verify(exactly = 0) { bikeCur.shutDown() }
        assertTrue("Unqueued disconnected sensor must be merged into searchQueue", dm.searchQueue.contains(unqueuedLost))
        assertTrue("Newly re-instantiated sensor must NOT be dropped by pre-creation snapshot", dm.searchQueue.contains(newlyRecreated))
        assertEquals(3, dm.getMyRemoteDeviceTriesForTesting()[unqueuedLost])
        assertEquals(3, dm.getMyRemoteDeviceTriesForTesting()[newlyRecreated])

        // 4. Verify real BleScanCoordinator target refresh: 0 extra quota when already covered, fresh scan on uncovered BLE target
        every { ContextCompat.checkSelfPermission(any(), any()) } returns android.content.pm.PackageManager.PERMISSION_GRANTED
        mockkConstructor(android.bluetooth.le.ScanFilter.Builder::class)
        every { anyConstructed<android.bluetooth.le.ScanFilter.Builder>().setDeviceAddress(any()) } answers {
            self as android.bluetooth.le.ScanFilter.Builder
        }
        every { anyConstructed<android.bluetooth.le.ScanFilter.Builder>().setServiceUuid(any()) } answers {
            self as android.bluetooth.le.ScanFilter.Builder
        }
        every { anyConstructed<android.bluetooth.le.ScanFilter.Builder>().build() } returns mockk(relaxed = true)
        mockkConstructor(android.bluetooth.le.ScanSettings.Builder::class)
        every { anyConstructed<android.bluetooth.le.ScanSettings.Builder>().setScanMode(any()) } answers {
            self as android.bluetooth.le.ScanSettings.Builder
        }
        every { anyConstructed<android.bluetooth.le.ScanSettings.Builder>().build() } returns mockk(relaxed = true)

        val mockBtManager = mockk<android.bluetooth.BluetoothManager>(relaxed = true)
        val mockAdapter = mockk<android.bluetooth.BluetoothAdapter>(relaxed = true)
        val mockScanner = mockk<android.bluetooth.le.BluetoothLeScanner>(relaxed = true)
        every { mockBanalService.getSystemService(Context.BLUETOOTH_SERVICE) } returns mockBtManager
        every { mockBtManager.adapter } returns mockAdapter
        every { mockAdapter.isEnabled } returns true
        every { mockAdapter.bluetoothLeScanner } returns mockScanner

        BleScanCoordinator.resetForTesting()
        BleScanCoordinator.clockMsProvider = { 100_000L }

        val bleBike = mockk<com.atrainingtracker.banalservice.devices.bluetooth_le.MyBTLEDevice>(relaxed = true).apply {
            every { deviceId } returns 601L; every { deviceType } returns DeviceType.BIKE_SPEED
            every { address } returns "AA:BB:CC:DD:EE:61"; every { isReceivingData } returns false
            every { hasConnectedInSession() } returns false
        }
        val bleHrm = mockk<com.atrainingtracker.banalservice.devices.bluetooth_le.MyBTLEDevice>(relaxed = true).apply {
            every { deviceId } returns 602L; every { deviceType } returns DeviceType.HRM
            every { address } returns "AA:BB:CC:DD:EE:62"; every { isReceivingData } returns false
            every { hasConnectedInSession() } returns false
        }
        val bleWidened = mockk<com.atrainingtracker.banalservice.devices.bluetooth_le.MyBTLEDevice>(relaxed = true).apply {
            every { deviceId } returns 603L; every { deviceType } returns DeviceType.BIKE_POWER
            every { address } returns "AA:BB:CC:DD:EE:63"; every { isReceivingData } returns false
            every { hasConnectedInSession() } returns false
        }

        // Seed initial shared BLE scan covering [bleBike, bleHrm] (1 quota slot)
        assertTrue(BleScanCoordinator.beginPairedSearchSessionForDevices(mockBanalService, listOf(bleBike, bleHrm), null, false, 34))
        assertEquals(1, BleScanCoordinator.getQuotaCountForTesting())

        getRemoteDevicesMap(dm).clear()
        getRemoteDevicesMap(dm)[601L] = bleBike
        getRemoteDevicesMap(dm)[602L] = bleHrm
        setCurrentlySearching(dm, bleBike)
        dm.searchQueue.clear()
        dm.searchQueue.addLast(bleHrm)
        every { registry.getPairedRemoteDeviceRecords(any()) } returns emptyList()

        // Active scoped HRM reprioritization when already covered must coalesce with 0 extra 30s scan-quota slots
        dm.startSearchForPairedDevices(DeviceType.HRM)
        assertEquals("Already-covered BLE targets must not burn extra scan quota", 1, BleScanCoordinator.getQuotaCountForTesting())
        verify(exactly = 1) { mockScanner.startScan(any(), any(), any<android.bluetooth.le.ScanCallback>()) }
        assertTrue(BleScanCoordinator.hasActivePairedSessionCovering("AA:BB:CC:DD:EE:62", null, false))

        // Active scoped -> unscoped widening adds uncovered BLE power meter -> refreshes scan (+1 slot) covering all 3
        every { registry.getPairedRemoteDeviceRecords(com.atrainingtracker.banalservice.Protocol.BLUETOOTH_LE) } returns listOf(
            PairedRemoteDeviceRecord(603L, true, DeviceType.BIKE_POWER, 0, "AA:BB:CC:DD:EE:63")
        )
        every { dm.createNewBluetoothLEDevice(603L, DeviceType.BIKE_POWER, "AA:BB:CC:DD:EE:63") } answers {
            getRemoteDevicesMap(dm)[603L] = bleWidened; dm.searchQueue.addFirst(bleWidened); bleWidened
        }
        dm.startSearchForPairedDevices()
        assertEquals("Uncovered widened BLE target must refresh shared scan", 2, BleScanCoordinator.getQuotaCountForTesting())
        verify(exactly = 2) { mockScanner.startScan(any(), any(), any<android.bluetooth.le.ScanCallback>()) }
        assertTrue(BleScanCoordinator.hasActivePairedSessionCovering("AA:BB:CC:DD:EE:63", null, false))

        setCurrentlySearching(dm, null)
        dm.shutDown()
    }

    @Test
    @Tst("TST-CON-028.3")
    fun testTrackingStateChanged_propagatesPauseStateToRemoteDevices() {
        val dm = DeviceManager(mockBanalService, mockSensorManager)
        val radar = mockk<MyRemoteDevice>(relaxed = true)
        every { radar.deviceId } returns 901L
        every { radar.deviceType } returns DeviceType.BIKE_RADAR
        getRemoteDevicesMap(dm)[901L] = radar

        val receiver = dm.getTrackingStateChangedReceiverForTesting()
        every { TrainingApplication.getTrackingMode() } returns com.atrainingtracker.trainingtracker.TrackingMode.PAUSED
        every { TrainingApplication.isAutoPaused() } returns true
        receiver.onReceive(mockBanalService, mockk(relaxed = true))
        verify(exactly = 1) { radar.onTrackingModeChanged(com.atrainingtracker.trainingtracker.TrackingMode.PAUSED, true) }

        every { TrainingApplication.getTrackingMode() } returns com.atrainingtracker.trainingtracker.TrackingMode.TRACKING
        every { TrainingApplication.isAutoPaused() } returns false
        receiver.onReceive(mockBanalService, mockk(relaxed = true))
        verify(exactly = 1) { radar.onTrackingModeChanged(com.atrainingtracker.trainingtracker.TrackingMode.TRACKING, false) }

        dm.shutDown()
    }

    @Test
    @Tst("TST-CON-052.5")
    fun testAutoPauseResume_recoversSessionLostMiaDevicesAndZeroTrafficLightChurn_tstCon052_5() {
        every { TrainingApplication.getNumberOfSearchTries() } returns 3
        every { TrainingApplication.getTrackingMode() } returns com.atrainingtracker.trainingtracker.TrackingMode.PAUSED
        every { TrainingApplication.isAutoPaused() } returns true

        val registry = mockk<DeviceRegistryGateway>(relaxed = true)
        val dm = DeviceManager(mockBanalService, mockSensorManager, registry)
        val scheduledTimers = mutableListOf<Runnable>()
        val cancelledTimers = mutableListOf<Runnable>()
        dm.periodicRetryCoordinator.setSchedulerForTesting(
            scheduleDelayed = { _, r -> scheduledTimers.add(r) },
            cancelScheduled = { r -> cancelledTimers.add(r) }
        )

        val connectedHrm = mockk<MyRemoteDevice>(relaxed = true).apply {
            every { deviceId } returns 951L; every { deviceType } returns DeviceType.HRM
            every { isReceivingData } returns true; every { hasConnectedInSession() } returns true
            every { protocol } returns com.atrainingtracker.banalservice.Protocol.BLUETOOTH_LE
        }
        val homeSparePod = mockk<MyRemoteDevice>(relaxed = true).apply {
            every { deviceId } returns 952L; every { deviceType } returns DeviceType.RUN_SPEED
            every { isReceivingData } returns false; every { hasConnectedInSession() } returns false
            every { protocol } returns com.atrainingtracker.banalservice.Protocol.BLUETOOTH_LE
        }
        getRemoteDevicesMap(dm)[951L] = connectedHrm
        getRemoteDevicesMap(dm)[952L] = homeSparePod

        val receiver = dm.getTrackingStateChangedReceiverForTesting()
        val autoResumeIntent = mockk<Intent>(relaxed = true).apply {
            every { getBooleanExtra(TrainingApplication.EXTRA_WAS_AUTO_PAUSED, false) } returns true
        }

        // Null intent safety (Gate 3 pointer)
        receiver.onReceive(mockBanalService, null)

        // 1. Traffic light auto-pause finish with 0 MIA sensors -> 0 DB calls, 0 searches, 0 BLE scans
        clearMocks(registry, mockBanalService, answers = false, recordedCalls = true)
        every { mockBanalService.packageName } returns "com.atrainingtracker"
        every { mockBanalService.userSelectedBSportType } returns null
        every { TrainingApplication.getTrackingMode() } returns com.atrainingtracker.trainingtracker.TrackingMode.TRACKING
        every { TrainingApplication.isAutoPaused() } returns false
        receiver.onReceive(mockBanalService, autoResumeIntent)

        verify(exactly = 0) { registry.getPairedRemoteDeviceRecords(any()) }
        verify(exactly = 0) { homeSparePod.startSearching() }
        verify(exactly = 0) { mockBanalService.sendBroadcast(any()) }
        assertEquals(null, dm.currentlySearchingForRemoteDevice)
        assertEquals(false, BleScanCoordinator.isOsScanning())

        // 2. Shop-stop auto-pause finish with MIA power meter -> cancels pending retry timer, seeds tries, searches MIA immediately
        val miaPower = mockk<MyRemoteDevice>(relaxed = true).apply {
            every { deviceId } returns 953L; every { deviceType } returns DeviceType.BIKE_POWER
            every { isReceivingData } returns false; every { hasConnectedInSession() } returns true
            every { isSearching } returns false
            every { protocol } returns com.atrainingtracker.banalservice.Protocol.BLUETOOTH_LE
        }
        getRemoteDevicesMap(dm)[953L] = miaPower
        val pendingRetry = Runnable {}
        val pendingField = DeviceSearchPeriodicRetryCoordinator::class.java
            .getDeclaredField("pendingRunnablesByDeviceId").apply { isAccessible = true }
        val delayField = DeviceSearchPeriodicRetryCoordinator::class.java
            .getDeclaredField("lastScheduledDelayByDeviceId").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        (pendingField.get(dm.periodicRetryCoordinator) as MutableMap<Long, Runnable>)[953L] = pendingRetry
        @Suppress("UNCHECKED_CAST")
        (delayField.get(dm.periodicRetryCoordinator) as MutableMap<Long, Long>)[953L] = 120_000L

        every { TrainingApplication.getTrackingMode() } returns com.atrainingtracker.trainingtracker.TrackingMode.PAUSED
        every { TrainingApplication.isAutoPaused() } returns true
        receiver.onReceive(mockBanalService, mockk(relaxed = true))

        every { TrainingApplication.getTrackingMode() } returns com.atrainingtracker.trainingtracker.TrackingMode.TRACKING
        every { TrainingApplication.isAutoPaused() } returns false
        receiver.onReceive(mockBanalService, autoResumeIntent)

        assertTrue("Pending 120s retry timer must be cancelled on auto-pause resume", cancelledTimers.contains(pendingRetry))
        assertEquals(null, dm.periodicRetryCoordinator.getLastDelayMsForTesting(953L))
        assertEquals(3, dm.getMyRemoteDeviceTriesForTesting()[miaPower])
        assertSame(miaPower, dm.currentlySearchingForRemoteDevice)
        verify(exactly = 1) { miaPower.startSearching() }
        verify(exactly = 0) { homeSparePod.startSearching() }
        verify(exactly = 0) { registry.getPairedRemoteDeviceRecords(any()) }

        // 3. Active search running on another sensor when auto-pause finishes -> appends MIA power behind it without interrupting
        val otherCur = mockk<MyRemoteDevice>(relaxed = true).apply {
            every { deviceId } returns 954L; every { deviceType } returns DeviceType.BIKE_CADENCE
            every { isReceivingData } returns false; every { hasConnectedInSession() } returns false
        }
        setCurrentlySearching(dm, otherCur)
        dm.searchQueue.clear()
        dm.getMyRemoteDeviceTriesForTesting().remove(miaPower)

        every { TrainingApplication.getTrackingMode() } returns com.atrainingtracker.trainingtracker.TrackingMode.PAUSED
        every { TrainingApplication.isAutoPaused() } returns true
        receiver.onReceive(mockBanalService, mockk(relaxed = true))

        every { TrainingApplication.getTrackingMode() } returns com.atrainingtracker.trainingtracker.TrackingMode.TRACKING
        every { TrainingApplication.isAutoPaused() } returns false
        receiver.onReceive(mockBanalService, autoResumeIntent)

        assertSame("In-flight currentlySearching must NOT be interrupted by MIA merge", otherCur, dm.currentlySearchingForRemoteDevice)
        verify(exactly = 0) { otherCur.shutDown() }
        assertEquals(listOf(miaPower), dm.searchQueue.toList())
        assertEquals(3, dm.getMyRemoteDeviceTriesForTesting()[miaPower])

        setCurrentlySearching(dm, null)
        dm.shutDown()
    }
}
