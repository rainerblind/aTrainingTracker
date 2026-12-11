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

package com.atrainingtracker.banalservice.devices.bluetooth_le

import android.Manifest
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
import android.os.Build
import android.os.ParcelUuid
import android.util.Log
import androidx.core.content.ContextCompat
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.MyRemoteDevice
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOnlineStreamingBridge
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit tests for [BleScanCoordinator] (`REQ-CON-070.1`, `TST-CON-071.1`, `ATT-10433`).
 */
class BleScanCoordinatorTest {

    private lateinit var mockContext: Context
    private lateinit var mockBtManager: BluetoothManager
    private lateinit var mockAdapter: BluetoothAdapter
    private lateinit var mockScanner: BluetoothLeScanner
    private var fakeClockMs = 100_000L

    @Before
    fun setUp() {
        BleScanCoordinator.resetForTesting()
        BleAddressTypeStore.clearForTesting()
        fakeClockMs = 100_000L
        BleScanCoordinator.clockMsProvider = { fakeClockMs }

        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0

        mockkStatic(ContextCompat::class)
        every {
            ContextCompat.checkSelfPermission(any(), any())
        } returns PackageManager.PERMISSION_GRANTED

        mockkConstructor(ScanFilter.Builder::class)
        every { anyConstructed<ScanFilter.Builder>().setDeviceAddress(any()) } answers {
            self as ScanFilter.Builder
        }
        every { anyConstructed<ScanFilter.Builder>().setServiceUuid(any()) } answers {
            self as ScanFilter.Builder
        }
        every { anyConstructed<ScanFilter.Builder>().build() } returns mockk(relaxed = true)

        mockkConstructor(ScanSettings.Builder::class)
        every { anyConstructed<ScanSettings.Builder>().setScanMode(any()) } answers {
            self as ScanSettings.Builder
        }
        every { anyConstructed<ScanSettings.Builder>().build() } returns mockk(relaxed = true)

        mockkConstructor(ParcelUuid::class)

        mockContext = mockk(relaxed = true)
        mockBtManager = mockk(relaxed = true)
        mockAdapter = mockk(relaxed = true)
        mockScanner = mockk(relaxed = true)
        every { mockContext.getSystemService(Context.BLUETOOTH_SERVICE) } returns mockBtManager
        every { mockBtManager.adapter } returns mockAdapter
        every { mockAdapter.isEnabled } returns true
        every { mockAdapter.bluetoothLeScanner } returns mockScanner
    }

    @After
    fun tearDown() {
        BleScanCoordinator.resetForTesting()
        BleAddressTypeStore.clearForTesting()
        unmockkAll()
    }

    private fun buildScanResult(address: String, deviceName: String? = null): ScanResult {
        val result = mockk<ScanResult>(relaxed = true)
        val dev = mockk<BluetoothDevice>(relaxed = true)
        val record = mockk<ScanRecord>(relaxed = true)
        every { dev.address } returns address
        every { dev.name } returns deviceName
        every { record.deviceName } returns deviceName
        every { result.device } returns dev
        every { result.scanRecord } returns record
        return result
    }

    @Tst("TST-CON-071.1")
    @Test
    fun pairedSearchSession_reusesSingleOsScanReplaysCacheAndLazilyResumesAfterPolarMatch_tstCon071_1() {
        val callbacks = mutableListOf<ScanCallback>()
        every { mockScanner.startScan(any<List<ScanFilter>>(), any<ScanSettings>(), capture(callbacks)) } returns Unit

        val targets = listOf(
            BleScanCoordinator.TargetSpec("A0:9E:1A:11:22:33", "0C1234AB", requireHrmServiceUuid = true),
            BleScanCoordinator.TargetSpec("A0:9E:1A:44:55:66", "0D5678CD", requireHrmServiceUuid = true),
            BleScanCoordinator.TargetSpec("C6:CC:E3:F5:F0:37"),
            BleScanCoordinator.TargetSpec("E8:4D:74:07:F4:DD"),
            BleScanCoordinator.TargetSpec("d0:c6:37:33:67:aa")
        )

        assertTrue(
            BleScanCoordinator.beginPairedSearchSession(
                mockContext, targets, mockAdapter, Build.VERSION_CODES.UPSIDE_DOWN_CAKE
            )
        )
        assertEquals(1, callbacks.size)
        assertEquals(1, BleScanCoordinator.getQuotaCountForTesting())

        // Subscribe 3 non-Polar sensors sequentially across 3 retries -> still 1 OS scan!
        val matchedPwr = mutableListOf<String?>()
        val pwrSub = object : BleScanCoordinator.ScanSubscriber {
            override val stopUnderlyingScanOnMatch: Boolean = false
            override fun matches(result: ScanResult, normalizedMac: String?, advertisedName: String?): Boolean =
                normalizedMac.equals("D0:C6:37:33:67:AA", ignoreCase = true)
            override fun onTargetMatched(result: ScanResult, normalizedMac: String?, advertisedName: String?) {
                matchedPwr.add(normalizedMac)
            }
            override fun onScanFailed(errorCode: Int) {}
        }

        // First sensor (wheel 1) subscribes -> attaches to existing scan
        val wheel1Handle = BleScanCoordinator.subscribe(
            mockContext, mockAdapter, BleScanCoordinator.TargetSpec("C6:CC:E3:F5:F0:37"),
            object : BleScanCoordinator.ScanSubscriber {
                override val stopUnderlyingScanOnMatch = false
                override fun matches(result: ScanResult, normalizedMac: String?, advertisedName: String?) = false
                override fun onTargetMatched(result: ScanResult, normalizedMac: String?, advertisedName: String?) {}
                override fun onScanFailed(errorCode: Int) {}
            },
            Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )
        assertEquals(BleScanCoordinator.SubscribeStatus.STARTED_SHARED, wheel1Handle.status)
        assertEquals(1, callbacks.size)

        // While wheel 1 is searching, ATT-Pwr advertises -> cached in recentResults
        callbacks.last().onScanResult(0, buildScanResult("D0:C6:37:33:67:AA", "ATT-Pwr"))
        BleScanCoordinator.unsubscribe(wheel1Handle.token)

        // Polar H10 subscribes -> matches -> stops underlying OS scan (stopUnderlyingScanOnMatch = true)
        var polarMatched = false
        val polarHandle = BleScanCoordinator.subscribe(
            mockContext, mockAdapter,
            BleScanCoordinator.TargetSpec("A0:9E:1A:11:22:33", "0C1234AB", requireHrmServiceUuid = true),
            object : BleScanCoordinator.ScanSubscriber {
                override val stopUnderlyingScanOnMatch = true
                override fun matches(result: ScanResult, normalizedMac: String?, advertisedName: String?) =
                    normalizedMac == "A0:9E:1A:11:22:33"
                override fun onTargetMatched(result: ScanResult, normalizedMac: String?, advertisedName: String?) {
                    polarMatched = true
                }
                override fun onScanFailed(errorCode: Int) {}
            },
            Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )
        assertEquals(BleScanCoordinator.SubscribeStatus.STARTED_SHARED, polarHandle.status)
        callbacks.last().onScanResult(0, buildScanResult("A0:9E:1A:11:22:33", "Polar H10 0C1234AB"))
        assertTrue(polarMatched)
        assertFalse("Polar match must stop underlying OS scan", BleScanCoordinator.isOsScanning())
        assertTrue("Paired session must stay active for remaining sensors", BleScanCoordinator.isPairedSessionActive())

        // ATT-Pwr subscribes within 20 s -> replayed from cache with 0 new OS scans!
        fakeClockMs += 5_000L
        val pwrHandle = BleScanCoordinator.subscribe(
            mockContext, mockAdapter, BleScanCoordinator.TargetSpec("D0:C6:37:33:67:AA"),
            pwrSub, Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )
        assertEquals(BleScanCoordinator.SubscribeStatus.CACHE_HIT, pwrHandle.status)
        assertEquals(listOf("D0:C6:37:33:67:AA"), matchedPwr)
        assertEquals("Cache hit must not start another OS scan", 1, callbacks.size)

        // Remaining uncached sensor (wheel 2) subscribes after Polar stopped scan -> lazily resumes session scan!
        val wheel2Handle = BleScanCoordinator.subscribe(
            mockContext, mockAdapter, BleScanCoordinator.TargetSpec("E8:4D:74:07:F4:DD"),
            object : BleScanCoordinator.ScanSubscriber {
                override val stopUnderlyingScanOnMatch = false
                override fun matches(result: ScanResult, normalizedMac: String?, advertisedName: String?) = false
                override fun onTargetMatched(result: ScanResult, normalizedMac: String?, advertisedName: String?) {}
                override fun onScanFailed(errorCode: Int) {}
            },
            Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )
        assertEquals(BleScanCoordinator.SubscribeStatus.STARTED_NEW, wheel2Handle.status)
        assertEquals("Lazy resume should start 1 fresh session scan", 2, callbacks.size)
        assertTrue(BleScanCoordinator.isOsScanning())

        // Cache expires after > 20 s
        fakeClockMs += 21_000L
        val latePwrHandle = BleScanCoordinator.subscribe(
            mockContext, mockAdapter, BleScanCoordinator.TargetSpec("D0:C6:37:33:67:AA"),
            pwrSub, Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )
        assertEquals("Expired cache entry must attach to active shared scan", BleScanCoordinator.SubscribeStatus.STARTED_SHARED, latePwrHandle.status)

        BleScanCoordinator.unsubscribe(wheel2Handle.token)
        BleScanCoordinator.unsubscribe(latePwrHandle.token)
        BleScanCoordinator.endPairedSearchSession()
        assertFalse(BleScanCoordinator.isOsScanning())
        assertFalse(BleScanCoordinator.isPairedSessionActive())
    }

    @Tst("TST-CON-071.1")
    @Test
    fun unifiedQuota_enforcesFourInThirtySecondsFilterCoverageAndZeroScanEmptyEligibleSet_tstCon071_1() {
        // 1) Empty eligible BLE set (already receiving data, ANT+ non-BLE, wrong sport, API < 33 Polar) -> 0 scans
        val connectedBtle = mockk<MyBTLEDevice>(relaxed = true)
        every { connectedBtle.isReceivingData } returns true
        every { connectedBtle.address } returns "C6:CC:E3:F5:F0:37"
        every { connectedBtle.deviceType } returns DeviceType.BIKE_SPEED

        val antOnly = mockk<MyRemoteDevice>(relaxed = true)
        every { antOnly.isReceivingData } returns false
        every { antOnly.deviceType } returns DeviceType.HRM

        val wrongSportBtle = mockk<MyBTLEDevice>(relaxed = true)
        every { wrongSportBtle.isReceivingData } returns false
        every { wrongSportBtle.address } returns "D0:C6:37:33:67:AA"
        every { wrongSportBtle.deviceType } returns DeviceType.BIKE_POWER

        val polarBridge = mockk<PolarOnlineStreamingBridge>(relaxed = true)
        every { polarBridge.isReceivingData } returns false
        every { polarBridge.deviceType } returns DeviceType.HRM
        every { polarBridge.getAddress() } returns "A0:9E:1A:11:22:33"
        every { polarBridge.polarId } returns "0C1234AB"

        val startedEmpty = BleScanCoordinator.beginPairedSearchSessionForDevices(
            context = mockContext,
            devices = listOf(connectedBtle, antOnly, wrongSportBtle, polarBridge),
            userSportType = BSportType.RUN,
            searchOnlySportSpecific = true,
            sdkInt = Build.VERSION_CODES.S, // API 31 (< 33) excludes PolarOnlineStreamingBridge
            adapterOverride = mockAdapter
        )
        assertFalse("Ineligible device set must open 0 scans", startedEmpty)
        verify(exactly = 0) { mockScanner.startScan(any<List<ScanFilter>>(), any<ScanSettings>(), any<ScanCallback>()) }

        // 2) Target coverage check: mid-session uncovered MAC restarts with merged filter instead of silently missing ads
        val callbacks = mutableListOf<ScanCallback>()
        every { mockScanner.startScan(any<List<ScanFilter>>(), any<ScanSettings>(), capture(callbacks)) } returns Unit
        assertTrue(
            BleScanCoordinator.beginPairedSearchSession(
                mockContext, listOf(BleScanCoordinator.TargetSpec("C6:CC:E3:F5:F0:37")),
                mockAdapter, Build.VERSION_CODES.UPSIDE_DOWN_CAKE
            )
        )
        assertTrue(BleScanCoordinator.hasActivePairedSessionCovering("C6:CC:E3:F5:F0:37", null, false))
        assertFalse(BleScanCoordinator.hasActivePairedSessionCovering("D0:C6:37:33:67:AA", null, false))

        val uncoveredHandle = BleScanCoordinator.subscribe(
            mockContext, mockAdapter, BleScanCoordinator.TargetSpec("D0:C6:37:33:67:AA"),
            object : BleScanCoordinator.ScanSubscriber {
                override val stopUnderlyingScanOnMatch = false
                override fun matches(result: ScanResult, normalizedMac: String?, advertisedName: String?) = false
                override fun onTargetMatched(result: ScanResult, normalizedMac: String?, advertisedName: String?) {}
                override fun onScanFailed(errorCode: Int) {}
            },
            Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )
        assertEquals("Uncovered target must launch merged scan", BleScanCoordinator.SubscribeStatus.STARTED_NEW, uncoveredHandle.status)
        assertEquals(2, callbacks.size)
        BleScanCoordinator.suspendForNewDeviceDiscovery()
        assertFalse("suspendForNewDeviceDiscovery must clear pairedSessionActive", BleScanCoordinator.isPairedSessionActive())

        // 3) Unified 4-in-30s quota across all callers + rollback + window expiry
        BleScanCoordinator.resetForTesting()
        BleScanCoordinator.clockMsProvider = { fakeClockMs }
        val slots = (1..4).map { BleScanCoordinator.tryAcquireQuotaSlot(fakeClockMs + it * 100L) }
        assertTrue(slots.all { it != null })
        assertNull("5th scan within 30s must be denied", BleScanCoordinator.tryAcquireQuotaSlot(fakeClockMs + 500L))
        BleScanCoordinator.rollbackQuotaSlot(slots.last()!!)
        assertNotNull("Rollback must free slot", BleScanCoordinator.tryAcquireQuotaSlot(fakeClockMs + 600L))
        assertNull(BleScanCoordinator.tryAcquireQuotaSlot(fakeClockMs + 700L))
        assertNotNull("Slot must reopen after 30s window", BleScanCoordinator.tryAcquireQuotaSlot(fakeClockMs + 31_000L))
    }

    @Tst("TST-CON-071.1")
    @Test
    fun polarTargetMatch_stopsUnderlyingScanOutsideLocksBeforeCallback_tstCon071_1() {
        val cbSlot = slot<ScanCallback>()
        val events = mutableListOf<String>()
        every { mockScanner.startScan(any<List<ScanFilter>>(), any<ScanSettings>(), capture(cbSlot)) } returns Unit
        every { mockScanner.stopScan(any<ScanCallback>()) } answers {
            events.add("stopScan")
        }

        assertTrue(
            BleScanCoordinator.beginPairedSearchSession(
                mockContext,
                listOf(BleScanCoordinator.TargetSpec("A0:9E:1A:11:22:33", "0C1234AB", requireHrmServiceUuid = true)),
                mockAdapter,
                Build.VERSION_CODES.UPSIDE_DOWN_CAKE
            )
        )
        val handle = BleScanCoordinator.subscribe(
            mockContext, mockAdapter,
            BleScanCoordinator.TargetSpec("A0:9E:1A:11:22:33", "0C1234AB", requireHrmServiceUuid = true),
            object : BleScanCoordinator.ScanSubscriber {
                override val stopUnderlyingScanOnMatch = true
                override fun matches(result: ScanResult, normalizedMac: String?, advertisedName: String?): Boolean =
                    normalizedMac == "A0:9E:1A:11:22:33"
                override fun onTargetMatched(result: ScanResult, normalizedMac: String?, advertisedName: String?) {
                    // Verify coordinator lock is NOT held by calling a scanStateLock-acquiring method inside callback
                    assertFalse(BleScanCoordinator.isOsScanning())
                    events.add("onTargetMatched")
                }
                override fun onScanFailed(errorCode: Int) {}
            },
            Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )
        assertEquals(BleScanCoordinator.SubscribeStatus.STARTED_SHARED, handle.status)

        cbSlot.captured.onScanResult(0, buildScanResult("A0:9E:1A:11:22:33", "Polar H10 0C1234AB"))
        assertEquals(listOf("stopScan", "onTargetMatched"), events)
    }
}
