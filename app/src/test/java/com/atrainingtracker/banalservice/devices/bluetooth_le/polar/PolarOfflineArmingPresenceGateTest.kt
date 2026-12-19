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

package com.atrainingtracker.banalservice.devices.bluetooth_le.polar

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanRecord
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.ParcelUuid
import android.util.Log
import androidx.core.content.ContextCompat
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.DeviceManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.bluetooth_le.BleAddressTypeStore
import com.atrainingtracker.banalservice.devices.bluetooth_le.BleScanCoordinator
import com.atrainingtracker.banalservice.devices.bluetooth_le.MyBTLEDevice
import com.atrainingtracker.trainingtracker.testing.Tst
import com.polar.sdk.api.PolarBleApi
import com.polar.sdk.api.PolarH10OfflineExerciseApi
import com.polar.sdk.api.model.PolarDeviceInfo
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.LinkedList

/**
 * Unit tests for [PolarOfflineArmingPresenceGate], [PolarH10OfflineController], and
 * [PolarVeritySenseOfflineController] presence-gated startup & mid-workout arming (`ATT-10717`, `REQ-CON-080`, `TST-CON-081`).
 */
class PolarOfflineArmingPresenceGateTest {

    private val h10Mac = "24:AC:AC:25:0F:A6"
    private val h10Id = "250FA637"
    private val verityMac = "24:AC:AC:24:82:56"
    private val verityId = "24825632"
    private val speedMac = "D0:C6:37:33:82:33"

    private lateinit var mockContext: Context
    private lateinit var mockBtManager: BluetoothManager
    private lateinit var mockAdapter: BluetoothAdapter
    private lateinit var mockScanner: BluetoothLeScanner
    private lateinit var mockDb: DevicesDatabaseManager
    private lateinit var mockDeviceManager: DeviceManager
    private lateinit var mockH10Btle: MyBTLEDevice
    private lateinit var mockVerityBtle: MyBTLEDevice
    private lateinit var mockApi: PolarBleApi
    private var fakeClockMs = 100_000L

    @Before
    fun setUp() {
        BleScanCoordinator.resetForTesting()
        BleAddressTypeStore.clearForTesting()
        PolarOfflineCapabilityStore.resetForTesting()
        PolarOfflineGattCoordinator.resetForTesting()
        PolarH10OfflineController.resetForTesting()
        PolarVeritySenseOfflineController.resetForTesting()
        PolarOfflineArmingPresenceGate.resetForTesting()

        fakeClockMs = 100_000L
        BleScanCoordinator.clockMsProvider = { fakeClockMs }

        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any()) } returns 0

        mockkStatic(ContextCompat::class)
        every { ContextCompat.checkSelfPermission(any(), any()) } returns PackageManager.PERMISSION_GRANTED

        mockkConstructor(ScanFilter.Builder::class)
        every { anyConstructed<ScanFilter.Builder>().setDeviceAddress(any()) } answers { self as ScanFilter.Builder }
        every { anyConstructed<ScanFilter.Builder>().setServiceUuid(any()) } answers { self as ScanFilter.Builder }
        every { anyConstructed<ScanFilter.Builder>().build() } returns mockk(relaxed = true)
        mockkConstructor(ScanSettings.Builder::class)
        every { anyConstructed<ScanSettings.Builder>().setScanMode(any()) } answers { self as ScanSettings.Builder }
        every { anyConstructed<ScanSettings.Builder>().build() } returns mockk(relaxed = true)
        mockkConstructor(ParcelUuid::class)

        mockContext = mockk(relaxed = true)
        every { mockContext.applicationContext } returns mockContext
        mockBtManager = mockk(relaxed = true)
        mockAdapter = mockk(relaxed = true)
        mockScanner = mockk(relaxed = true)
        every { mockContext.getSystemService(Context.BLUETOOTH_SERVICE) } returns mockBtManager
        every { mockBtManager.adapter } returns mockAdapter
        every { mockAdapter.isEnabled } returns true
        every { mockAdapter.bluetoothLeScanner } returns mockScanner

        mockDb = mockk(relaxed = true)
        val h10Item = DevicesDatabaseManager.RemoteDeviceUIDataCacheItem(
            1L, "Polar H10 $h10Id", DeviceType.HRM, Protocol.BLUETOOTH_LE
        )
        val verityItem = DevicesDatabaseManager.RemoteDeviceUIDataCacheItem(
            2L, "Polar Sense $verityId", DeviceType.HRM, Protocol.BLUETOOTH_LE
        )
        mockkStatic(DevicesDatabaseManager::class)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDb
        every { mockDb.allDevicesForCache } returns listOf(h10Item, verityItem)
        every { mockDb.isPaired(1L) } returns true
        every { mockDb.isPaired(2L) } returns true
        every { mockDb.isPolarH10OfflineRecordingEnabled(1L) } returns true
        every { mockDb.isPolarH10OfflineRecordingEnabled(2L) } returns true
        every { mockDb.getBluetoothMACAddress(1L) } returns h10Mac
        every { mockDb.getBluetoothMACAddress(2L) } returns verityMac

        mockDeviceManager = mockk(relaxed = true)
        mockH10Btle = mockk(relaxed = true)
        mockVerityBtle = mockk(relaxed = true)
        every { mockH10Btle.deviceId } returns 1L
        every { mockH10Btle.deviceType } returns DeviceType.HRM
        every { mockH10Btle.protocol } returns Protocol.BLUETOOTH_LE
        every { mockH10Btle.address } returns h10Mac
        every { mockH10Btle.isReceivingData } returns false
        every { mockVerityBtle.deviceId } returns 2L
        every { mockVerityBtle.deviceType } returns DeviceType.HRM
        every { mockVerityBtle.protocol } returns Protocol.BLUETOOTH_LE
        every { mockVerityBtle.address } returns verityMac
        every { mockVerityBtle.isReceivingData } returns false
        every { mockDeviceManager.remoteDeviceList } returns LinkedList(listOf(mockH10Btle, mockVerityBtle))
        every { mockDeviceManager.getBtleDeviceByAddress(h10Mac) } returns mockH10Btle
        every { mockDeviceManager.getBtleDeviceByAddress(verityMac) } returns mockVerityBtle

        mockkStatic(BANALService::class)
        every { BANALService.getDeviceManager() } returns mockDeviceManager
        PolarOfflineGattCoordinator.deviceManagerProvider = { mockDeviceManager }

        mockApi = mockk(relaxed = true)
        PolarH10OfflineController.sdkIntOverride = 34
        PolarVeritySenseOfflineController.sdkIntOverride = 34
        PolarH10OfflineController.dispatcher = Dispatchers.Unconfined
        PolarVeritySenseOfflineController.dispatcher = Dispatchers.Unconfined
        PolarOfflineArmingPresenceGate.dispatcher = Dispatchers.Unconfined
        PolarOfflineArmingPresenceGate.sdkIntProvider = { 34 }
        PolarOfflineArmingPresenceGate.presenceScanTimeoutMs = 120L
        PolarOfflineArmingPresenceGate.pairedSearchCoalesceDelayMs = 0L
        PolarOfflineArmingPresenceGate.startSearchWhenTrackingStartsProvider = { false }
    }

    @After
    fun tearDown() {
        PolarOfflineArmingPresenceGate.resetForTesting()
        PolarH10OfflineController.resetForTesting()
        PolarVeritySenseOfflineController.resetForTesting()
        PolarOfflineGattCoordinator.resetForTesting()
        PolarOfflineCapabilityStore.resetForTesting()
        BleAddressTypeStore.clearForTesting()
        BleScanCoordinator.resetForTesting()
        unmockkAll()
    }

    private fun stubSuccessfulArmingOnManagedApi(api: PolarBleApi) {
        every { api.isFeatureReady(any(), any()) } returns true
        every { api.connectToDevice(any()) } answers {
            val id = firstArg<String>()
            val mac = if (id.equals(h10Id, ignoreCase = true)) h10Mac else verityMac
            PolarOfflineGattCoordinator.getMultiplexerCallbackForTesting()
                .deviceConnected(PolarDeviceInfo(id, mac, -55, "Polar $id", true))
        }
        coEvery { api.waitForConnection(any()) } just Runs
        coEvery { api.setLocalTime(any(), any()) } just Runs
        coEvery { api.requestRecordingStatus(any()) } returns
            PolarH10OfflineExerciseApi.PolarRecordingStatus(ongoing = false, entryId = "", supported = true)
        every { api.listExercises(any()) } returns emptyFlow()
        coEvery { api.startRecording(any(), any(), any(), any()) } just Runs
        coEvery { api.isFtuDone(any()) } returns true
        coEvery { api.getOfflineRecordingStatus(any()) } returns emptyList()
        coEvery { api.startOfflineRecording(any(), any(), any(), any()) } just Runs
        coEvery { api.disconnectFromDevice(any()) } just Runs
    }

    private fun fakeScanResult(mac: String, advertisedName: String): ScanResult {
        val dev = mockk<BluetoothDevice>(relaxed = true)
        every { dev.address } returns mac
        every { dev.name } returns advertisedName
        val rec = mockk<ScanRecord>(relaxed = true)
        every { rec.deviceName } returns advertisedName
        val res = mockk<ScanResult>(relaxed = true)
        every { res.device } returns dev
        every { res.scanRecord } returns rec
        return res
    }

    @Test
    @Tst("TST-CON-081.1")
    fun absentStrapsAtWorkoutStart_skipPolarSdkConnectWithoutGattContention_tstCon081_1() = runBlocking {
        var apiFactoryCalls = 0
        PolarOfflineGattCoordinator.apiFactoryForTesting = { _, _ -> apiFactoryCalls++; mockApi }

        // Open shared paired BLE scan for cycling speed sensor + both absent Polar straps
        val started = BleScanCoordinator.beginPairedSearchSession(
            mockContext,
            listOf(
                BleScanCoordinator.TargetSpec(speedMac),
                BleScanCoordinator.TargetSpec(h10Mac),
                BleScanCoordinator.TargetSpec(verityMac)
            ),
            adapterOverride = mockAdapter,
            sdkInt = 34
        )
        assertTrue("Shared paired scan should start once", started)

        // When neither H10 nor Verity Sense is connected or advertising at workout start (apiOverride == null)
        val h10Armed = PolarH10OfflineController.armForActiveWorkout(mockContext)
        val verityArmed = PolarVeritySenseOfflineController.armForActiveWorkout(mockContext)

        // Then: zero 15s Polar SDK GATT connects, zero pauseGattOperations, zero extra OS scans, bike scan undisturbed
        assertFalse("Absent Polar H10 must not arm", h10Armed)
        assertFalse("Absent Polar Verity Sense must not arm", verityArmed)
        assertFalse(PolarH10OfflineController.isRecordingArmed())
        assertFalse(PolarVeritySenseOfflineController.isRecordingArmed())
        assertEquals(
            PolarVeritySenseOfflineController.ArmingOutcome.SKIPPED_NOT_PRESENT,
            PolarVeritySenseOfflineController.getLastArmingOutcome()
        )
        assertEquals("Must not instantiate PolarBleApi when straps are absent", 0, apiFactoryCalls)
        verify(exactly = 0) { mockApi.connectToDevice(any()) }
        verify(exactly = 0) { mockApi.disconnectFromDevice(any()) }
        verify(exactly = 0) { mockH10Btle.pauseGattOperations() }
        verify(exactly = 0) { mockVerityBtle.pauseGattOperations() }
        assertTrue("Bike paired BLE scan must remain active", BleScanCoordinator.isOsScanning())
        assertTrue("Paired session must stay active", BleScanCoordinator.isPairedSessionActive())
        verify(exactly = 1) { mockScanner.startScan(any<List<ScanFilter>>(), any<ScanSettings>(), any<ScanCallback>()) }

        // Also verify THROTTLED (interactive discovery) & UNAVAILABLE (Bluetooth OFF) fail fast with 0 GATT connects
        val interactiveToken = BleScanCoordinator.beginInteractiveDiscovery()
        assertFalse(PolarH10OfflineController.armForActiveWorkout(mockContext))
        BleScanCoordinator.endInteractiveDiscovery(interactiveToken)
        every { mockAdapter.isEnabled } returns false
        assertFalse(PolarVeritySenseOfflineController.armForActiveWorkout(mockContext))
        assertEquals(0, apiFactoryCalls)
    }

    @Test
    @Tst("TST-CON-081.2")
    fun connectedOrAdvertisingPolarStraps_armCleanlyAtWorkoutStart_tstCon081_2() = runBlocking {
        stubSuccessfulArmingOnManagedApi(mockApi)
        PolarOfflineGattCoordinator.apiFactoryForTesting = { _, _ -> mockApi }

        // 1. Already-connected H10 (via shared PolarBleApi) arms immediately with 0 BLE scans
        val mux = PolarOfflineGattCoordinator.getMultiplexerCallbackForTesting()
        mux.deviceConnected(PolarDeviceInfo(h10Id, h10Mac, -50, "Polar H10 $h10Id", true))
        assertTrue(PolarH10OfflineController.armForActiveWorkout(mockContext))
        assertTrue(PolarH10OfflineController.isRecordingArmed())
        coVerify(exactly = 1) {
            mockApi.startRecording(
                h10Id, any(),
                PolarH10OfflineExerciseApi.RecordingInterval.INTERVAL_1S,
                PolarH10OfflineExerciseApi.SampleType.RR
            )
        }
        verify(exactly = 0) { mockScanner.startScan(any<List<ScanFilter>>(), any<ScanSettings>(), any<ScanCallback>()) }

        // 2. Actively receiving Verity Sense (via DeviceManager) arms immediately with 0 BLE scans
        every { mockVerityBtle.isReceivingData } returns true
        assertTrue(PolarVeritySenseOfflineController.armForActiveWorkout(mockContext))
        assertTrue(PolarVeritySenseOfflineController.isRecordingArmed())
        assertEquals(
            PolarVeritySenseOfflineController.ArmingOutcome.ARMED,
            PolarVeritySenseOfflineController.getLastArmingOutcome()
        )
        coVerify(exactly = 1) {
            mockApi.startOfflineRecording(verityId, PolarBleApi.PolarDeviceDataType.HR, null, null)
        }
        verify(exactly = 0) { mockScanner.startScan(any<List<ScanFilter>>(), any<ScanSettings>(), any<ScanCallback>()) }

        // 3. Reset controllers & test CACHE_HIT + live advertising detection on shared paired scan
        PolarH10OfflineController.resetForTesting()
        PolarVeritySenseOfflineController.resetForTesting()
        PolarOfflineGattCoordinator.resetForTesting()
        PolarOfflineGattCoordinator.deviceManagerProvider = { mockDeviceManager }
        PolarOfflineGattCoordinator.apiFactoryForTesting = { _, _ -> mockApi }
        PolarH10OfflineController.sdkIntOverride = 34
        PolarVeritySenseOfflineController.sdkIntOverride = 34
        PolarOfflineArmingPresenceGate.sdkIntProvider = { 34 }
        PolarOfflineArmingPresenceGate.presenceScanTimeoutMs = 1_000L
        PolarOfflineArmingPresenceGate.pairedSearchCoalesceDelayMs = 0L
        PolarOfflineArmingPresenceGate.startSearchWhenTrackingStartsProvider = { false }
        every { mockVerityBtle.isReceivingData } returns false

        val scanCbSlot = slot<ScanCallback>()
        every { mockScanner.startScan(any<List<ScanFilter>>(), any<ScanSettings>(), capture(scanCbSlot)) } just Runs
        BleScanCoordinator.beginPairedSearchSession(
            mockContext,
            listOf(
                BleScanCoordinator.TargetSpec(speedMac),
                BleScanCoordinator.TargetSpec(h10Mac),
                BleScanCoordinator.TargetSpec(verityMac)
            ),
            adapterOverride = mockAdapter,
            sdkInt = 34
        )

        // 3a. H10 advertisement cached before arming -> instant CACHE_HIT without stopping bike scan
        scanCbSlot.captured.onScanResult(1, fakeScanResult(h10Mac, "Polar H10 $h10Id"))
        assertTrue("Cached H10 ad must arm cleanly", PolarH10OfflineController.armForActiveWorkout(mockContext))
        assertTrue(PolarH10OfflineController.isRecordingArmed())
        assertTrue("Shared paired scan must stay running after CACHE_HIT", BleScanCoordinator.isOsScanning())

        // 3b. Verity Sense advertises live during bounded presence window -> arms immediately without stopping scan
        val verityDeferred = async(Dispatchers.Default) {
            PolarVeritySenseOfflineController.armForActiveWorkout(mockContext)
        }
        delay(40L)
        scanCbSlot.captured.onScanResult(1, fakeScanResult(verityMac, "Polar Sense $verityId"))
        assertTrue("Live advertising Verity Sense must arm cleanly", verityDeferred.await())
        assertTrue(PolarVeritySenseOfflineController.isRecordingArmed())
        assertTrue("Shared paired scan must remain active for cycling sensors", BleScanCoordinator.isOsScanning())
        verify(exactly = 1) { mockScanner.startScan(any<List<ScanFilter>>(), any<ScanSettings>(), any<ScanCallback>()) }
    }

    @Test
    @Tst("TST-CON-081.3")
    fun midWorkoutPolarConnectAndWorkoutStop_singleShotDeferredArmingWithoutLoops_tstCon081_3() = runBlocking {
        stubSuccessfulArmingOnManagedApi(mockApi)
        PolarOfflineGattCoordinator.apiFactoryForTesting = { _, _ -> mockApi }
        PolarOfflineArmingPresenceGate.presenceScanTimeoutMs = 40L

        // 1. Start workout while both straps are absent (Bluetooth scan emits nothing)
        PolarH10OfflineController.setSessionStartTimeMs(1_000L)
        PolarH10OfflineController.onWorkoutStarted(mockContext)
        PolarVeritySenseOfflineController.setSessionStartTimeMs(1_000L)
        PolarVeritySenseOfflineController.onWorkoutStarted(mockContext)
        delay(120L)
        assertFalse(PolarH10OfflineController.isRecordingArmed())
        assertFalse(PolarVeritySenseOfflineController.isRecordingArmed())
        verify(exactly = 0) { mockApi.connectToDevice(any()) }

        // 2. Polar H10 connects mid-workout -> ONLY H10 arms; absent Verity Sense untouched
        PolarOfflineGattCoordinator.getMultiplexerCallbackForTesting()
            .deviceConnected(PolarDeviceInfo(h10Id, h10Mac, -48, "Polar H10 $h10Id", true))
        delay(60L)
        assertTrue("Mid-workout H10 connect must arm H10", PolarH10OfflineController.isRecordingArmed())
        assertFalse("Absent Verity Sense must stay unarmed", PolarVeritySenseOfflineController.isRecordingArmed())
        coVerify(exactly = 1) { mockApi.startRecording(h10Id, any(), any(), any()) }
        verify(exactly = 0) { mockApi.connectToDevice(verityId) }

        // Duplicate mid-workout reconnect preserves fringe-flap invariance
        PolarOfflineGattCoordinator.getMultiplexerCallbackForTesting()
            .deviceConnected(PolarDeviceInfo(h10Id, h10Mac, -48, "Polar H10 $h10Id", true))
        delay(40L)
        coVerify(exactly = 1) { mockApi.startRecording(h10Id, any(), any(), any()) }

        // 3. Failed mid-workout PFTP on BTLEHeartRateDevice must NOT loop on subsequent reconnects
        PolarH10OfflineController.onWorkoutStopped(mockContext)
        PolarVeritySenseOfflineController.onWorkoutStopped(mockContext)
        PolarH10OfflineController.setArmedForTesting(false)
        PolarVeritySenseOfflineController.setArmedForTesting(false)
        fakeClockMs += 60_000L // Advance beyond 30s scan-quota window for Workout #2
        val failApi = mockk<PolarBleApi>(relaxed = true)
        every { failApi.isFeatureReady(any(), any()) } returns true
        every { failApi.connectToDevice(any()) } answers {
            PolarOfflineGattCoordinator.getMultiplexerCallbackForTesting()
                .deviceConnected(PolarDeviceInfo(verityId, verityMac, -50, "Polar Sense $verityId", true))
        }
        coEvery { failApi.waitForConnection(any()) } just Runs
        coEvery { failApi.isFtuDone(any()) } returns true
        coEvery { failApi.setLocalTime(any(), any()) } just Runs
        coEvery { failApi.getOfflineRecordingStatus(any()) } returns emptyList()
        coEvery { failApi.startOfflineRecording(any(), any(), any(), any()) } throws RuntimeException("PFTP_ERR")
        coEvery { failApi.disconnectFromDevice(any()) } just Runs
        PolarOfflineGattCoordinator.apiFactoryForTesting = { _, _ -> failApi }

        PolarVeritySenseOfflineController.setSessionStartTimeMs(2_000L)
        PolarVeritySenseOfflineController.onWorkoutStarted(mockContext)
        delay(100L)
        assertFalse(PolarVeritySenseOfflineController.isRecordingArmed())

        // Simulate 4 BTLEHeartRateDevice.configureServices() reconnect callbacks -> strictly 1 arming attempt
        repeat(4) {
            PolarOfflineArmingPresenceGate.onPolarDeviceConnected(verityMac, null)
            delay(40L)
        }
        verify(exactly = 1) { failApi.connectToDevice(verityId) }
        assertFalse(PolarVeritySenseOfflineController.isRecordingArmed())

        // 4. Outside active workout, onPolarDeviceConnected performs 0 arming attempts
        PolarVeritySenseOfflineController.onWorkoutStopped(mockContext)
        PolarH10OfflineController.onWorkoutStopped(mockContext)
        PolarOfflineArmingPresenceGate.onPolarDeviceConnected(h10Mac, h10Id)
        delay(40L)
        verify(exactly = 0) { failApi.connectToDevice(h10Id) }

        // 5. onWorkoutStopped() immediately cancels an in-flight 3s presence wait (< 500ms)
        PolarOfflineArmingPresenceGate.presenceScanTimeoutMs = 3_000L
        val gen = PolarOfflineArmingPresenceGate.onWorkoutStarted(mockContext, 3_000L)
        val target = PolarOfflineGattCoordinator.PolarTargetDevice(1L, "Polar H10 $h10Id", h10Mac, h10Id)
        val startMs = System.currentTimeMillis()
        val waitDeferred = async(Dispatchers.Default) {
            PolarOfflineArmingPresenceGate.awaitTargetPresence(mockContext, target, expectedGeneration = gen)
        }
        delay(50L)
        PolarOfflineArmingPresenceGate.onWorkoutStopped()
        assertFalse("Stopped workout must cancel in-flight presence wait", waitDeferred.await())
        val elapsedMs = System.currentTimeMillis() - startMs
        assertTrue("Wait must abort promptly on workout stop (was ${elapsedMs}ms)", elapsedMs < 1_000L)
    }

    @Test
    @Tst("TST-CON-081.3")
    fun onPolarDeviceConnectedRacingWithArmingInFlight_doesNotPoisonAndArmsOnce_tstCon081_3() = runBlocking {
        stubSuccessfulArmingOnManagedApi(mockApi)
        PolarOfflineGattCoordinator.apiFactoryForTesting = { _, _ -> mockApi }
        PolarOfflineArmingPresenceGate.presenceScanTimeoutMs = 40L

        // Window 1a: onPolarDeviceConnected() fires during findEnabledPolarDevice() SQLite lookup while
        // isArmingInFlight == true and before inFlightWaiters has registered the waiter.
        val h10Item = DevicesDatabaseManager.RemoteDeviceUIDataCacheItem(
            1L, "Polar H10 $h10Id", DeviceType.HRM, Protocol.BLUETOOTH_LE
        )
        val verityItem = DevicesDatabaseManager.RemoteDeviceUIDataCacheItem(
            2L, "Polar Sense $verityId", DeviceType.HRM, Protocol.BLUETOOTH_LE
        )
        var firedDuringDbLookup = false
        every { mockDb.allDevicesForCache } answers {
            if (!firedDuringDbLookup) {
                firedDuringDbLookup = true
                // Simulates mid-workout BTLEHeartRateDevice.configureServices() racing before waiter registration
                PolarOfflineArmingPresenceGate.onPolarDeviceConnected(h10Mac, null)
            }
            listOf(h10Item, verityItem)
        }

        PolarH10OfflineController.setSessionStartTimeMs(10_000L)
        PolarH10OfflineController.onWorkoutStarted(mockContext)
        delay(80L)
        assertTrue("Racing onPolarDeviceConnected during DB lookup must not poison H10 arming", PolarH10OfflineController.isRecordingArmed())
        coVerify(exactly = 1) { mockApi.startRecording(h10Id, any(), any(), any()) }

        // Window 1b: onPolarDeviceConnected() fires inside BleScanCoordinator.unsubscribe() stopScan() IPC
        // after timeout removed the waiter while isArmingInFlight is STILL true.
        every { mockDb.allDevicesForCache } returns listOf(h10Item, verityItem)
        var firedDuringStopScan = false
        every { mockScanner.stopScan(any<ScanCallback>()) } answers {
            if (!firedDuringStopScan) {
                firedDuringStopScan = true
                PolarOfflineArmingPresenceGate.onPolarDeviceConnected(verityMac, null)
            }
        }

        PolarVeritySenseOfflineController.setSessionStartTimeMs(10_000L)
        PolarVeritySenseOfflineController.onWorkoutStarted(mockContext)
        delay(120L)
        assertTrue("stopScan() callback must have triggered the unwind race", firedDuringStopScan)
        assertTrue(
            "Racing onPolarDeviceConnected during stopScan() unwind must not poison Verity Sense arming",
            PolarVeritySenseOfflineController.isRecordingArmed()
        )
        coVerify(exactly = 1) { mockApi.startOfflineRecording(verityId, PolarBleApi.PolarDeviceDataType.HR, null, null) }

        // Window 1c: Direct Dekker deferral when controller reports busy (isArmingInFlight == true),
        // then transitions idle -> pending target drains and arms strictly once.
        PolarH10OfflineController.onWorkoutStopped(mockContext)
        PolarH10OfflineController.setArmedForTesting(false)
        fakeClockMs += 60_000L // Advance beyond 30s scan-quota window for Workout #2
        val gen2 = PolarOfflineArmingPresenceGate.onWorkoutStarted(mockContext, 20_000L)
        val h10Target = PolarOfflineGattCoordinator.PolarTargetDevice(1L, "Polar H10 $h10Id", h10Mac, h10Id)
        PolarOfflineArmingPresenceGate.deferMidWorkoutTargetIfBusy(mockContext, true, gen2, h10Target) { true }
        assertFalse("Busy deferral must not arm prematurely", PolarH10OfflineController.isRecordingArmed())
        PolarOfflineArmingPresenceGate.onControllerArmingIdle(mockContext, gen2, isH10 = true)
        delay(60L)
        assertTrue("Deferred target must arm cleanly once controller transitions idle", PolarH10OfflineController.isRecordingArmed())
        coVerify(exactly = 2) { mockApi.startRecording(h10Id, any(), any(), any()) }
    }

    @Test
    @Tst("TST-CON-081.3")
    fun workoutStoppedRacingWithCacheHitOrTimeoutFallback_abortsPresenceWithZeroConnects_tstCon081_3() = runBlocking {
        stubSuccessfulArmingOnManagedApi(mockApi)
        var apiFactoryCalls = 0
        PolarOfflineGattCoordinator.apiFactoryForTesting = { _, _ -> apiFactoryCalls++; mockApi }

        // Seed BleScanCoordinator's 20s ad cache with H10 so subscribe() returns SubscribeStatus.CACHE_HIT
        val scanCbSlot = slot<ScanCallback>()
        every { mockScanner.startScan(any<List<ScanFilter>>(), any<ScanSettings>(), capture(scanCbSlot)) } just Runs
        BleScanCoordinator.beginPairedSearchSession(
            mockContext,
            listOf(BleScanCoordinator.TargetSpec(speedMac), BleScanCoordinator.TargetSpec(h10Mac)),
            adapterOverride = mockAdapter,
            sdkInt = 34
        )
        scanCbSlot.captured.onScanResult(1, fakeScanResult(h10Mac, "Polar H10 $h10Id"))

        // 1. Trigger onWorkoutStopped() strictly inside BleScanCoordinator.subscribe() before CACHE_HIT returns
        var stopInjectedOnSubscribe = false
        BleScanCoordinator.clockMsProvider = {
            if (!stopInjectedOnSubscribe) {
                stopInjectedOnSubscribe = true
                PolarOfflineArmingPresenceGate.onWorkoutStopped()
            }
            fakeClockMs
        }
        val gen = PolarOfflineArmingPresenceGate.onWorkoutStarted(mockContext, 30_000L)
        val h10Target = PolarOfflineGattCoordinator.PolarTargetDevice(1L, "Polar H10 $h10Id", h10Mac, h10Id)
        val cacheHitAfterStop = PolarOfflineArmingPresenceGate.awaitTargetPresence(
            mockContext, h10Target, timeoutMs = 500L, expectedGeneration = gen
        )
        assertTrue("Race hook must have fired inside BleScanCoordinator.subscribe()", stopInjectedOnSubscribe)
        assertFalse("CACHE_HIT after concurrent onWorkoutStopped() must return false", cacheHitAfterStop)

        // End-to-end controller check: concurrent stop during CACHE_HIT opens 0 Polar SDK GATT connections
        stopInjectedOnSubscribe = false
        PolarH10OfflineController.setSessionStartTimeMs(31_000L)
        PolarH10OfflineController.onWorkoutStarted(mockContext)
        delay(80L)
        assertFalse(PolarH10OfflineController.isRecordingArmed())
        assertEquals("Stopped workout must not instantiate PolarBleApi", 0, apiFactoryCalls)
        verify(exactly = 0) { mockApi.connectToDevice(any()) }

        // 2. Timeout fallback with live-present flag after onWorkoutStopped() must also return false
        BleScanCoordinator.clockMsProvider = { fakeClockMs }
        val gen2 = PolarOfflineArmingPresenceGate.onWorkoutStarted(mockContext, 32_000L)
        val verityTarget = PolarOfflineGattCoordinator.PolarTargetDevice(2L, "Polar Sense $verityId", verityMac, verityId)
        val waitDeferred = async(Dispatchers.Default) {
            PolarOfflineArmingPresenceGate.awaitTargetPresence(
                mockContext, verityTarget, timeoutMs = 150L, expectedGeneration = gen2
            )
        }
        delay(30L)
        every { mockVerityBtle.isReceivingData } returns true
        PolarOfflineArmingPresenceGate.onWorkoutStopped()
        assertFalse("Timeout fallback after onWorkoutStopped() must return false even if live", waitDeferred.await())
        verify(exactly = 0) { mockApi.connectToDevice(any()) }
    }
}
