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
        assertFalse("suspendForNewDeviceDiscovery must NOT insert an unreleasable interactive token", BleScanCoordinator.isInteractiveDiscoveryActive())
        assertFalse("suspendForNewDeviceDiscovery must stop active OS scan", BleScanCoordinator.isOsScanning())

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

    @Tst("TST-CON-074.1")
    @Test
    fun twoTierPriorityQuota_reservesSlotForInteractiveFencesBackgroundAndComputesExactExpiry_tstCon074_1() {
        // 1) Background capped at 3/30s while slot #4 remains reserved for INTERACTIVE
        val bgSlots = (0 until 3).map {
            BleScanCoordinator.tryAcquireQuotaSlot(fakeClockMs + it * 1_000L, BleScanCoordinator.ScanPriority.BACKGROUND)
        }
        assertTrue("3 background slots must succeed", bgSlots.all { it != null })
        assertNull(
            "4th background slot must be throttled to reserve slot #4 for interactive discovery",
            BleScanCoordinator.tryAcquireQuotaSlot(fakeClockMs + 3_000L, BleScanCoordinator.ScanPriority.BACKGROUND)
        )
        val interactiveSlot = BleScanCoordinator.tryAcquireQuotaSlot(
            fakeClockMs + 3_000L, BleScanCoordinator.ScanPriority.INTERACTIVE
        )
        assertNotNull("INTERACTIVE must acquire reserved slot #4 even at 3/3 background", interactiveSlot)
        assertNull(
            "5th total scan must be denied even for INTERACTIVE",
            BleScanCoordinator.tryAcquireQuotaSlot(fakeClockMs + 4_000L, BleScanCoordinator.ScanPriority.INTERACTIVE)
        )

        // 2) Exact nextAvailableSlotDelayMs(): strict '>' (+1L) & size==4 BACKGROUND uses index 1 (ts=101_000)
        val evalNow = fakeClockMs + 5_000L
        assertEquals(
            "INTERACTIVE at size==4 expires on index 0 (100_000 + 30_001 - 105_000 = 25_001)",
            25_001L,
            BleScanCoordinator.nextAvailableSlotDelayMs(BleScanCoordinator.ScanPriority.INTERACTIVE, evalNow)
        )
        assertEquals(
            "BACKGROUND at size==4 must wait for index 1 (101_000 + 30_001 - 105_000 = 26_001)",
            26_001L,
            BleScanCoordinator.nextAvailableSlotDelayMs(BleScanCoordinator.ScanPriority.BACKGROUND, evalNow)
        )
        // Verify exact reopening at evalNow + 26_001 (NOT at +26_000)
        assertNull(
            BleScanCoordinator.tryAcquireQuotaSlot(evalNow + 26_000L, BleScanCoordinator.ScanPriority.BACKGROUND)
        )
        assertNotNull(
            BleScanCoordinator.tryAcquireQuotaSlot(evalNow + 26_001L, BleScanCoordinator.ScanPriority.BACKGROUND)
        )

        // 3) Token-scoped interactive fence, non-zero yield delay, waiting-subscriber resume, and BT-off cleanup
        BleScanCoordinator.resetForTesting()
        BleScanCoordinator.clockMsProvider = { fakeClockMs }
        val callbacks = mutableListOf<ScanCallback>()
        every { mockScanner.startScan(any<List<ScanFilter>>(), any<ScanSettings>(), capture(callbacks)) } returns Unit
        val sub = object : BleScanCoordinator.ScanSubscriber {
            override val stopUnderlyingScanOnMatch = false
            override fun matches(result: ScanResult, normalizedMac: String?, advertisedName: String?) = false
            override fun onTargetMatched(result: ScanResult, normalizedMac: String?, advertisedName: String?) {}
            override fun onScanFailed(errorCode: Int) {}
        }
        val bgHandle = BleScanCoordinator.subscribe(
            mockContext, mockAdapter, BleScanCoordinator.TargetSpec("C6:CC:E3:F5:F0:37"),
            sub, Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )
        assertEquals(BleScanCoordinator.SubscribeStatus.STARTED_NEW, bgHandle.status)
        assertEquals(1, callbacks.size)

        val tok1 = BleScanCoordinator.beginInteractiveDiscovery()
        assertTrue(BleScanCoordinator.isInteractiveDiscoveryActive())
        assertFalse("Interactive fence must stop active background OS scan", BleScanCoordinator.isOsScanning())
        assertEquals(
            "Fenced background caller must receive non-zero bounded yield delay",
            BleScanCoordinator.BACKGROUND_INTERACTIVE_YIELD_MS,
            BleScanCoordinator.nextAvailableSlotDelayMs(BleScanCoordinator.ScanPriority.BACKGROUND, fakeClockMs)
        )
        val throttledSub = BleScanCoordinator.subscribe(
            mockContext, mockAdapter, BleScanCoordinator.TargetSpec("D0:C6:37:33:67:AA"),
            sub, Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )
        assertEquals(BleScanCoordinator.SubscribeStatus.THROTTLED, throttledSub.status)

        // Stale/older engine releasing tok1 MUST NOT clear tok2's fence
        val tok2 = BleScanCoordinator.beginInteractiveDiscovery()
        BleScanCoordinator.endInteractiveDiscovery(tok1)
        assertTrue("Releasing tok1 must keep tok2 fence active", BleScanCoordinator.isInteractiveDiscoveryActive())
        assertEquals(1, callbacks.size)

        // Final token release clears fence AND resumes coalesced scan for still-registered bgHandle subscriber
        BleScanCoordinator.endInteractiveDiscovery(tok2)
        assertFalse(BleScanCoordinator.isInteractiveDiscoveryActive())
        assertTrue("Releasing final interactive token must resume waiting subscriber scan", BleScanCoordinator.isOsScanning())
        assertEquals(2, callbacks.size)
        BleScanCoordinator.unsubscribe(bgHandle.token)

        // 4) Concurrent interactive preemption during startScan removes subscriber and returns THROTTLED
        BleScanCoordinator.resetForTesting()
        BleScanCoordinator.clockMsProvider = { fakeClockMs }
        var preemptToken: BleScanCoordinator.InteractiveDiscoveryToken? = null
        every { mockScanner.startScan(any<List<ScanFilter>>(), any<ScanSettings>(), any<ScanCallback>()) } answers {
            preemptToken = BleScanCoordinator.beginInteractiveDiscovery()
        }
        val preempted = BleScanCoordinator.subscribe(
            mockContext, mockAdapter, BleScanCoordinator.TargetSpec("C6:CC:E3:F5:F0:37"),
            sub, Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )
        assertEquals(BleScanCoordinator.SubscribeStatus.THROTTLED, preempted.status)
        assertNull(preempted.token)
        assertNotNull(preemptToken)
        BleScanCoordinator.onBluetoothAdapterOff()
        assertFalse("BT-off must clear all interactive tokens", BleScanCoordinator.isInteractiveDiscoveryActive())

        // 5) Fresh ad cache MUST NOT bypass active interactive fence (Stage 6 Bounce 1/5 Finding 3)
        BleScanCoordinator.resetForTesting()
        BleScanCoordinator.clockMsProvider = { fakeClockMs }
        val cacheCb = slot<ScanCallback>()
        every { mockScanner.startScan(any<List<ScanFilter>>(), any<ScanSettings>(), capture(cacheCb)) } returns Unit
        assertTrue(
            BleScanCoordinator.beginPairedSearchSession(
                mockContext, listOf(BleScanCoordinator.TargetSpec("A0:9E:1A:11:22:33", "0C1234AB", requireHrmServiceUuid = true)),
                mockAdapter, Build.VERSION_CODES.UPSIDE_DOWN_CAKE
            )
        )
        cacheCb.captured.onScanResult(0, buildScanResult("A0:9E:1A:11:22:33", "Polar H10 0C1234AB"))
        val cacheFence = BleScanCoordinator.beginInteractiveDiscovery()
        var cacheHits = 0
        val fencedCacheHandle = BleScanCoordinator.subscribe(
            mockContext, mockAdapter,
            BleScanCoordinator.TargetSpec("A0:9E:1A:11:22:33", "0C1234AB", requireHrmServiceUuid = true),
            object : BleScanCoordinator.ScanSubscriber {
                override val stopUnderlyingScanOnMatch = true
                override fun matches(result: ScanResult, normalizedMac: String?, advertisedName: String?) = true
                override fun onTargetMatched(result: ScanResult, normalizedMac: String?, advertisedName: String?) { cacheHits++ }
                override fun onScanFailed(errorCode: Int) {}
            },
            Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )
        assertEquals("Interactive fence must throttle even on fresh ad cache", BleScanCoordinator.SubscribeStatus.THROTTLED, fencedCacheHandle.status)
        assertEquals("Fenced subscribe must invoke 0 onTargetMatched callbacks", 0, cacheHits)
        BleScanCoordinator.endInteractiveDiscovery(cacheFence)

        // 6) Concurrent unsubscribe during endInteractiveDiscovery resume aborts with 0 orphan scans & quota rollback (Finding 4)
        BleScanCoordinator.resetForTesting()
        BleScanCoordinator.clockMsProvider = { fakeClockMs }
        var startCount = 0
        every { mockScanner.startScan(any<List<ScanFilter>>(), any<ScanSettings>(), any<ScanCallback>()) } answers { startCount++ }
        val waitHandle = BleScanCoordinator.subscribe(
            mockContext, mockAdapter, BleScanCoordinator.TargetSpec("C6:CC:E3:F5:F0:37"),
            sub, Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )
        assertEquals(1, startCount)
        val raceFence = BleScanCoordinator.beginInteractiveDiscovery()
        // Simulate subscriber unsubscribing right inside getBluetoothLeScanner() between endInteractiveDiscovery() and publishAndLaunchScan()
        every { mockAdapter.bluetoothLeScanner } answers {
            BleScanCoordinator.unsubscribe(waitHandle.token)
            mockScanner
        }
        BleScanCoordinator.endInteractiveDiscovery(raceFence)
        assertEquals("Orphan resume with 0 subscribers must NOT start OS scan", 1, startCount)
        assertFalse("No orphan activeScan may remain", BleScanCoordinator.isOsScanning())
        assertEquals("Aborted resume must roll back quota slot", 1, BleScanCoordinator.getQuotaCountForTesting())
    }

    @Tst("TST-CON-074.3")
    @Test
    fun compatibleSessionCoalescingAndPlatformRejectionBackoff_reusesActiveScanAndBacksOffBackgroundOnly_tstCon074_3() {
        val callbacks = mutableListOf<ScanCallback>()
        every { mockScanner.startScan(any<List<ScanFilter>>(), any<ScanSettings>(), capture(callbacks)) } returns Unit
        val targets = listOf(
            BleScanCoordinator.TargetSpec("A0:9E:1A:11:22:33", "0C1234AB", requireHrmServiceUuid = true),
            BleScanCoordinator.TargetSpec("C6:CC:E3:F5:F0:37")
        )
        assertTrue(
            BleScanCoordinator.beginPairedSearchSession(
                mockContext, targets, mockAdapter, Build.VERSION_CODES.UPSIDE_DOWN_CAKE
            )
        )
        assertEquals(1, callbacks.size)

        // Saturate remaining 2 background slots (total 3/3 background usage)
        assertNotNull(BleScanCoordinator.tryAcquireQuotaSlot(fakeClockMs + 100L, BleScanCoordinator.ScanPriority.BACKGROUND))
        assertNotNull(BleScanCoordinator.tryAcquireQuotaSlot(fakeClockMs + 200L, BleScanCoordinator.ScanPriority.BACKGROUND))
        assertEquals(3, BleScanCoordinator.getQuotaCountForTesting())

        // Pre-quota coalescing: redundant beginPairedSearchSession for subset/same targets succeeds at 0 quota cost!
        assertTrue(
            "Covering active scan must coalesce before quota check even at 3/3 background usage",
            BleScanCoordinator.beginPairedSearchSession(
                mockContext, listOf(BleScanCoordinator.TargetSpec("C6:CC:E3:F5:F0:37")),
                mockAdapter, Build.VERSION_CODES.UPSIDE_DOWN_CAKE
            )
        )
        assertEquals("Coalesced session must not restart OS scan", 1, callbacks.size)
        assertEquals("Coalesced session must consume 0 quota", 3, BleScanCoordinator.getQuotaCountForTesting())

        // Platform scan-rejection backoff: codes {2, 5, 6} trigger 5s -> 10s -> 20s -> 30s without blocking INTERACTIVE
        BleScanCoordinator.resetForTesting()
        BleScanCoordinator.clockMsProvider = { fakeClockMs }
        assertFalse(BleScanCoordinator.isQuotaRejectionError(ScanCallback.SCAN_FAILED_INTERNAL_ERROR))
        assertTrue(BleScanCoordinator.isQuotaRejectionError(ScanCallback.SCAN_FAILED_APPLICATION_REGISTRATION_FAILED))
        assertTrue(BleScanCoordinator.isQuotaRejectionError(BleScanCoordinator.SCAN_FAILED_OUT_OF_HARDWARE_RESOURCES))
        assertTrue(BleScanCoordinator.isQuotaRejectionError(BleScanCoordinator.SCAN_FAILED_SCANNING_TOO_FREQUENTLY))

        assertTrue(BleScanCoordinator.recordPlatformScanRejection(ScanCallback.SCAN_FAILED_APPLICATION_REGISTRATION_FAILED, fakeClockMs))
        assertEquals(5_000L, BleScanCoordinator.nextAvailableSlotDelayMs(BleScanCoordinator.ScanPriority.BACKGROUND, fakeClockMs))
        assertNull(BleScanCoordinator.tryAcquireQuotaSlot(fakeClockMs + 4_999L, BleScanCoordinator.ScanPriority.BACKGROUND))
        assertNotNull(
            "Interactive discovery must NOT be blocked by background rejection backoff",
            BleScanCoordinator.tryAcquireQuotaSlot(fakeClockMs + 100L, BleScanCoordinator.ScanPriority.INTERACTIVE)
        )

        assertTrue(BleScanCoordinator.recordPlatformScanRejection(BleScanCoordinator.SCAN_FAILED_OUT_OF_HARDWARE_RESOURCES, fakeClockMs))
        assertEquals(10_000L, BleScanCoordinator.nextAvailableSlotDelayMs(BleScanCoordinator.ScanPriority.BACKGROUND, fakeClockMs))
        assertTrue(BleScanCoordinator.recordPlatformScanRejection(BleScanCoordinator.SCAN_FAILED_SCANNING_TOO_FREQUENTLY, fakeClockMs))
        assertEquals(20_000L, BleScanCoordinator.nextAvailableSlotDelayMs(BleScanCoordinator.ScanPriority.BACKGROUND, fakeClockMs))
        assertTrue(BleScanCoordinator.recordPlatformScanRejection(BleScanCoordinator.SCAN_FAILED_SCANNING_TOO_FREQUENTLY, fakeClockMs))
        assertEquals(30_000L, BleScanCoordinator.nextAvailableSlotDelayMs(BleScanCoordinator.ScanPriority.BACKGROUND, fakeClockMs))

        BleScanCoordinator.clearPlatformRejectionBackoff()
        assertEquals(0L, BleScanCoordinator.nextAvailableSlotDelayMs(BleScanCoordinator.ScanPriority.BACKGROUND, fakeClockMs))

        // End-to-end async subscribe() -> startScan() -> onScanFailed(6) escalation: 5s -> 10s -> 20s -> 30s,
        // 30s quiet-window decay, and confirmed onScanResult() reset (Stage 6 Bounce 2/5 Finding 1)
        BleScanCoordinator.resetForTesting()
        var now = 100_000L
        BleScanCoordinator.clockMsProvider = { now }
        val asyncCallbacks = mutableListOf<ScanCallback>()
        every { mockScanner.startScan(any<List<ScanFilter>>(), any<ScanSettings>(), capture(asyncCallbacks)) } returns Unit
        val dummySub = object : BleScanCoordinator.ScanSubscriber {
            override val stopUnderlyingScanOnMatch = false
            override fun matches(result: ScanResult, normalizedMac: String?, advertisedName: String?) = false
            override fun onTargetMatched(result: ScanResult, normalizedMac: String?, advertisedName: String?) {}
            override fun onScanFailed(errorCode: Int) {}
        }
        val expectedBackoffs = listOf(5_000L, 10_000L, 20_000L, 30_000L)
        for (expectedMs in expectedBackoffs) {
            val h = BleScanCoordinator.subscribe(
                mockContext, mockAdapter, BleScanCoordinator.TargetSpec("C6:CC:E3:F5:F0:37"),
                dummySub, Build.VERSION_CODES.UPSIDE_DOWN_CAKE
            )
            assertEquals("subscribe() after cooldown must launch scan", BleScanCoordinator.SubscribeStatus.STARTED_NEW, h.status)
            now += 3L // Android delivers onScanFailed(6) asynchronously ~3 ms after startScan() returns
            asyncCallbacks.last().onScanFailed(BleScanCoordinator.SCAN_FAILED_SCANNING_TOO_FREQUENTLY)
            assertEquals(
                "Async onScanFailed(6) must escalate backoff without synchronous startScan() wipe",
                expectedMs,
                BleScanCoordinator.nextAvailableSlotDelayMs(BleScanCoordinator.ScanPriority.BACKGROUND, now)
            )
            now += expectedMs
        }

        // Quiet window > 30s decays streak back to 5s initial cooldown
        now += 1L // now - lastPlatformRejectionMs == 30_001L > SCAN_QUOTA_WINDOW_MS
        val decayedHandle = BleScanCoordinator.subscribe(
            mockContext, mockAdapter, BleScanCoordinator.TargetSpec("C6:CC:E3:F5:F0:37"),
            dummySub, Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )
        assertEquals(BleScanCoordinator.SubscribeStatus.STARTED_NEW, decayedHandle.status)
        now += 3L
        asyncCallbacks.last().onScanFailed(BleScanCoordinator.SCAN_FAILED_SCANNING_TOO_FREQUENTLY)
        assertEquals(
            "Rejection after >30s quiet window must decay streak back to 5_000 ms",
            5_000L,
            BleScanCoordinator.nextAvailableSlotDelayMs(BleScanCoordinator.ScanPriority.BACKGROUND, now)
        )

        // Confirmed advertisement receipt (onScanResult) resets streak cleanly back to 5_000 ms on next rejection
        now += 5_000L
        val healthyHandle = BleScanCoordinator.subscribe(
            mockContext, mockAdapter, BleScanCoordinator.TargetSpec("C6:CC:E3:F5:F0:37"),
            dummySub, Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )
        assertEquals(BleScanCoordinator.SubscribeStatus.STARTED_NEW, healthyHandle.status)
        now += 50L
        asyncCallbacks.last().onScanResult(0, buildScanResult("C6:CC:E3:F5:F0:37", "Wahoo TICKR"))
        assertEquals(0L, BleScanCoordinator.nextAvailableSlotDelayMs(BleScanCoordinator.ScanPriority.BACKGROUND, now))
        BleScanCoordinator.unsubscribe(healthyHandle.token)
        assertTrue(BleScanCoordinator.recordPlatformScanRejection(BleScanCoordinator.SCAN_FAILED_SCANNING_TOO_FREQUENTLY, now))
        assertEquals(
            "Next rejection after confirmed onScanResult must restart streak at 5_000 ms",
            5_000L,
            BleScanCoordinator.nextAvailableSlotDelayMs(BleScanCoordinator.ScanPriority.BACKGROUND, now)
        )
    }
}
