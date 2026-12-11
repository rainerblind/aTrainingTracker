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

package com.atrainingtracker.banalservice.devices.bluetooth_le.polar

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanRecord
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.ParcelUuid
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.bluetooth_le.BluetoothConstants
import com.atrainingtracker.banalservice.devices.bluetooth_le.BleScanCoordinator
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Unit tests for [PolarSearchPreScanCoordinator] (`ATT-10056`, `REQ-CON-069`, `TST-CON-069`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PolarSearchPreScanCoordinatorTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PolarSearchPreScanCoordinator.resetScanQuotaForTesting()
    }

    @After
    fun tearDown() {
        PolarSearchPreScanCoordinator.resetScanQuotaForTesting()
    }

    @Test
    @Tst("TST-CON-069.1")
    fun testMatchesTarget_matchesExactMacAndMultiTokenSanitizedPolarNameAndRejectsSiblings_TST_CON_069_1() {
        assertTrue(PolarSearchPreScanCoordinator.isValidBluetoothMac("24:ac:ac:24:82:56"))
        assertFalse(PolarSearchPreScanCoordinator.isValidBluetoothMac("not-a-mac"))
        assertFalse(PolarSearchPreScanCoordinator.isValidBluetoothMac(null))

        // Exact case-insensitive MAC match even with null advertised name
        assertTrue(PolarSearchPreScanCoordinator.matchesTarget("24:ac:ac:24:82:56", null, "24:AC:AC:24:82:56", "24825632"))
        // Multi-token sanitized advertised name match (findAll checks every 8-hex token, NUL-stripped)
        assertTrue(
            PolarSearchPreScanCoordinator.matchesTarget(
                "FF:EE:DD:CC:BB:AA",
                "Polar Sense DEADBEEF 24825632\u0000",
                "24:AC:AC:24:82:56",
                "24825632"
            )
        )
        assertTrue(
            PolarSearchPreScanCoordinator.matchesTarget(
                "FF:EE:DD:CC:BB:AA",
                "polar h10 abcd1234",
                "AA:BB:CC:DD:EE:01",
                "ABCD1234"
            )
        )
        // Sibling Polar sensor with different MAC and different 8-hex ID MUST NOT match
        assertFalse(
            PolarSearchPreScanCoordinator.matchesTarget(
                "11:22:33:44:55:66",
                "Polar H10 DEADBEEF",
                "24:AC:AC:24:82:56",
                "24825632"
            )
        )
        // Non-Polar HRM carrying coincident 8-hex token MUST NOT match
        assertFalse(
            PolarSearchPreScanCoordinator.matchesTarget(
                "11:22:33:44:55:66",
                "Garmin HRM 24825632",
                "24:AC:AC:24:82:56",
                "24825632"
            )
        )
        assertEquals(
            "24825632",
            PolarSearchPreScanCoordinator.extractMatchingPolarId("Polar Sense 11111111 24825632\u0000", "24825632")
        )
    }

    @Test
    @Tst("TST-CON-069.1")
    fun testStartPreScan_buildsHrmAndMacFiltersEnforcesPermissionsQuotaRollbackReentrantAndOnScanFailed_TST_CON_069_1() = runTest {
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob())
        var nowMs = 1_000L
        val coordinator = PolarSearchPreScanCoordinator(context, scope, { 34 }, { nowMs })
        val sibling = PolarSearchPreScanCoordinator(context, scope, { 34 }, { nowMs })
        val scanner = mockk<BluetoothLeScanner>(relaxed = true)
        try {
            // 1) Missing BLUETOOTH_SCAN permission -> UNAVAILABLE (0 startScan calls)
            coordinator.scannerProvider = { scanner }
            coordinator.hasScanPermissionProvider = { false }
            val genPerm = coordinator.armPreScanWatchdog(5_000L, { true }) { _, _ -> }!!
            assertEquals(
                PolarSearchPreScanCoordinator.StartResult.UNAVAILABLE,
                coordinator.startPreScan(genPerm, "24:AC:AC:24:82:56", "24825632", { _, _ -> }, {})
            )
            verify(exactly = 0) { scanner.startScan(any(), any(), any<ScanCallback>()) }

            // 2) Null scanner -> UNAVAILABLE
            coordinator.hasScanPermissionProvider = { true }
            coordinator.scannerProvider = { null }
            val genNull = coordinator.armPreScanWatchdog(5_000L, { true }) { _, _ -> }!!
            assertEquals(
                PolarSearchPreScanCoordinator.StartResult.UNAVAILABLE,
                coordinator.startPreScan(genNull, "24:AC:AC:24:82:56", "24825632", { _, _ -> }, {})
            )

            // 3) Valid startPreScan builds MAC + BluetoothConstants.getServiceUUID(DeviceType.HRM) filters
            coordinator.scannerProvider = { scanner }
            sibling.scannerProvider = { scanner }
            sibling.hasScanPermissionProvider = { true }
            val capturedFilters = slot<List<ScanFilter>>()
            val capturedCallback = slot<ScanCallback>()
            every { scanner.startScan(capture(capturedFilters), any<ScanSettings>(), capture(capturedCallback)) } just runs

            val gen1 = coordinator.armPreScanWatchdog(5_000L, { true }) { _, _ -> }!!
            assertEquals(
                PolarSearchPreScanCoordinator.StartResult.STARTED,
                coordinator.startPreScan(gen1, "24:ac:ac:24:82:56", "24825632", { _, _ -> }, {})
            )
            assertTrue(coordinator.isScanning())
            assertEquals(2, capturedFilters.captured.size)
            assertEquals("24:AC:AC:24:82:56", capturedFilters.captured[0].deviceAddress)
            assertEquals(
                ParcelUuid(BluetoothConstants.getServiceUUID(DeviceType.HRM)),
                capturedFilters.captured[1].serviceUuid
            )
            val firstCallback = capturedCallback.captured

            // 4) Re-entrant startPreScan stops prior callback cleanly outside lock
            val gen2 = coordinator.armPreScanWatchdog(5_000L, { true }) { _, _ -> }!!
            assertEquals(
                PolarSearchPreScanCoordinator.StartResult.STARTED,
                coordinator.startPreScan(gen2, "24:AC:AC:24:82:56", "24825632", { _, _ -> }, {})
            )
            verify(exactly = 1) { scanner.stopScan(firstCallback) }

            // 5) startScan() throwing rolls back isScanning() AND rolls back quota slot
            every { scanner.startScan(any(), any(), any<ScanCallback>()) } throws SecurityException("denied")
            val gen3 = coordinator.armPreScanWatchdog(5_000L, { true }) { _, _ -> }!!
            assertEquals(
                PolarSearchPreScanCoordinator.StartResult.UNAVAILABLE,
                coordinator.startPreScan(gen3, "24:AC:AC:24:82:56", "24825632", { _, _ -> }, {})
            )
            assertFalse("Failed startScan must clear isScanning()", coordinator.isScanning())

            // 6) Process-wide background quota (3 in 30s, reserving slot #4 for interactive discovery per REQ-CON-073.1):
            //    2 already consumed above; 1 more background pre-scan succeeds, 4th returns THROTTLED while INTERACTIVE gets slot #4
            val failedCallbacks = mutableListOf<Int>()
            every { scanner.startScan(any(), any(), capture(capturedCallback)) } just runs
            val sibGen1 = sibling.armPreScanWatchdog(5_000L, { true }) { _, _ -> }!!
            assertEquals(
                PolarSearchPreScanCoordinator.StartResult.STARTED,
                sibling.startPreScan(sibGen1, "AA:BB:CC:DD:EE:10", "ABCDEF01", { _, _ -> }, { failedCallbacks.add(it) })
            )
            val genQuota = coordinator.armPreScanWatchdog(5_000L, { true }) { _, _ -> }!!
            assertEquals(
                PolarSearchPreScanCoordinator.StartResult.THROTTLED,
                coordinator.startPreScan(genQuota, "24:AC:AC:24:82:56", "24825632", { _, _ -> }, {})
            )
            assertNotNull(
                "Slot #4 must remain reserved for INTERACTIVE discovery",
                BleScanCoordinator.tryAcquireQuotaSlot(nowMs, BleScanCoordinator.ScanPriority.INTERACTIVE)
            )

            // 7) onScanFailed clears isScanning() atomically and dispatches strictly once
            val activeSiblingCb = capturedCallback.captured
            activeSiblingCb.onScanFailed(ScanCallback.SCAN_FAILED_APPLICATION_REGISTRATION_FAILED)
            activeSiblingCb.onScanFailed(ScanCallback.SCAN_FAILED_APPLICATION_REGISTRATION_FAILED)
            assertFalse("onScanFailed must clear isScanning()", sibling.isScanning())
            assertEquals(listOf(ScanCallback.SCAN_FAILED_APPLICATION_REGISTRATION_FAILED), failedCallbacks)

            // 8) After 30s window elapses (clearing quota & rejection backoff), onBatchScanResults matches via scanRecord.deviceName
            //    (preferred over device.name) and stops scan STRICTLY BEFORE invoking onTargetDetected (at-most-once)
            nowMs += 31_000L
            BleScanCoordinator.clockMsProvider = { nowMs }
            val events = mutableListOf<String>()
            coordinator.hasConnectPermissionProvider = { false } // device.name blocked; scanRecord.deviceName must still work
            every { scanner.stopScan(any<ScanCallback>()) } answers { events.add("stopScan") }
            val genBatch = coordinator.armPreScanWatchdog(5_000L, { true }) { _, _ -> }!!
            assertEquals(
                PolarSearchPreScanCoordinator.StartResult.STARTED,
                coordinator.startPreScan(
                    attemptGen = genBatch,
                    macAddress = "24:AC:AC:24:82:56",
                    polarId = "24825632",
                    onTargetDetected = { addr, id -> events.add("detected:$addr:$id") },
                    onScanFailed = {}
                )
            )
            val batchCb = capturedCallback.captured
            val mockDevice = mockk<BluetoothDevice>(relaxed = true) { every { address } returns "11:22:33:44:55:99" }
            val mockRecord = mockk<ScanRecord>(relaxed = true) { every { deviceName } returns "Polar Sense 24825632\u0000" }
            val scanResult = mockk<ScanResult>(relaxed = true) {
                every { device } returns mockDevice
                every { scanRecord } returns mockRecord
            }
            batchCb.onBatchScanResults(mutableListOf(scanResult, scanResult))
            assertFalse(coordinator.isScanning())
            assertEquals(listOf("stopScan", "detected:11:22:33:44:55:99:24825632"), events)
        } finally {
            scope.cancel()
        }
    }

    @Test
    @Tst("TST-CON-069.2")
    fun testWatchdogStateMachine_advancesGenerationOnPreScanDetectionAndConnectingGraceRejectingStaleOldGenTimer_TST_CON_069_2() = runTest {
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob())
        val coordinator = PolarSearchPreScanCoordinator(context, scope, { 34 })
        try {
            // 1) !shouldArm() returns null and leaves no active watchdog job
            assertNull(coordinator.armPreScanWatchdog(5_000L, { false }) { _, _ -> })
            assertNull(coordinator.currentTimeoutJob())

            // 2) Boundary race: gen=1 armed for 5s; consumePreScanDetection advances to gen=2 for 15s;
            //    concurrently woken old gen=1 timer MUST return Stale and never kill gen=2!
            val timeouts = mutableListOf<Pair<Long, Long>>()
            val gen1 = coordinator.armPreScanWatchdog(5_000L, { true }) { g, ms -> timeouts.add(g to ms) }
            assertNotNull(gen1)
            val gen2 = coordinator.consumePreScanDetection(gen1!!, 15_000L, { true }) { g, ms -> timeouts.add(g to ms) }
            assertNotNull(gen2)
            assertTrue("consumePreScanDetection must advance generation", gen2!! > gen1)
            assertFalse(coordinator.isWatchdogGenerationCurrent(gen1))
            assertTrue(coordinator.isWatchdogGenerationCurrent(gen2))
            assertEquals(
                PolarSearchPreScanCoordinator.TimeoutOutcome.Stale,
                coordinator.consumeTimeoutIfCurrent(gen1)
            )
            // Single-shot guard: subsequent extendForConnectingHandshakeIfEligible returns null
            assertNull(coordinator.extendForConnectingHandshakeIfEligible(15_000L, { true }) { _, _ -> })
            // gen2 fires cleanly at 15s with shouldDisconnectSdk=true
            testScheduler.advanceTimeBy(15_001L)
            testScheduler.runCurrent()
            assertEquals(listOf(gen2 to 15_000L), timeouts)
            assertEquals(
                PolarSearchPreScanCoordinator.TimeoutOutcome.TimedOut(shouldDisconnectSdk = true),
                coordinator.consumeTimeoutIfCurrent(gen2)
            )

            // 3) Direct-connect extendForConnectingHandshakeIfEligible also advances generation (rejects oldGen)
            val directGen = coordinator.armDirectConnectWatchdog(5_000L, { true }) { _, _ -> }!!
            val graceGen = coordinator.extendForConnectingHandshakeIfEligible(15_000L, { true }) { _, _ -> }
            assertNotNull(graceGen)
            assertTrue(graceGen!! > directGen)
            assertEquals(PolarSearchPreScanCoordinator.TimeoutOutcome.Stale, coordinator.consumeTimeoutIfCurrent(directGen))
            coordinator.cancelWatchdogOnly()
            assertNull(coordinator.currentTimeoutJob())
        } finally {
            scope.cancel()
        }
    }

    @Test
    @Tst("TST-CON-069.1")
    fun testStartPreScan_staleAttemptPreCheckConcurrentCancelDuringStartScanAndSyncCallback_TST_CON_069_1() = runTest {
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob())
        var nowMs = 10_000L
        val coordinator = PolarSearchPreScanCoordinator(context, scope, { 34 }, { nowMs })
        val scanner = mockk<BluetoothLeScanner>(relaxed = true)
        coordinator.scannerProvider = { scanner }
        coordinator.hasScanPermissionProvider = { true }
        try {
            // 1) Stale attemptGen pre-check skips startScan AND consumes 0 quota
            val staleGen = coordinator.armPreScanWatchdog(5_000L, { true }) { _, _ -> }!!
            coordinator.cancelWatchdogOnly()
            assertEquals(
                PolarSearchPreScanCoordinator.StartResult.UNAVAILABLE,
                coordinator.startPreScan(staleGen, "24:AC:AC:24:82:56", "24825632", { _, _ -> }, {})
            )
            verify(exactly = 0) { scanner.startScan(any(), any(), any<ScanCallback>()) }

            // 2) Concurrent cancelWatchdogAndStopScan() during scanner.startScan() triggers post-check stopScan(cb)
            val stoppedCallbacks = mutableListOf<ScanCallback>()
            every { scanner.stopScan(any<ScanCallback>()) } answers { stoppedCallbacks.add(firstArg()) }
            var racingCb: ScanCallback? = null
            every { scanner.startScan(any(), any(), any<ScanCallback>()) } answers {
                racingCb = thirdArg()
                coordinator.cancelWatchdogAndStopScan()
            }
            val raceGen1 = coordinator.armPreScanWatchdog(5_000L, { true }) { _, _ -> }!!
            assertEquals(
                PolarSearchPreScanCoordinator.StartResult.UNAVAILABLE,
                coordinator.startPreScan(raceGen1, "24:AC:AC:24:82:56", "24825632", { _, _ -> }, {})
            )
            assertFalse("Post-check must leave isScanning()==false", coordinator.isScanning())
            assertTrue(
                "Post-check must call stopScan(cb) after startScan() returns to prevent Android BLE scanner leak",
                stoppedCallbacks.count { it === racingCb } >= 2
            )

            // 3) Concurrent cancelWatchdogOnly() during startScan() (without stopScan) still triggers post-check stopScan(cb)
            stoppedCallbacks.clear()
            every { scanner.startScan(any(), any(), any<ScanCallback>()) } answers {
                racingCb = thirdArg()
                coordinator.cancelWatchdogOnly()
            }
            val raceGen2 = coordinator.armPreScanWatchdog(5_000L, { true }) { _, _ -> }!!
            assertEquals(
                PolarSearchPreScanCoordinator.StartResult.UNAVAILABLE,
                coordinator.startPreScan(raceGen2, "24:AC:AC:24:82:56", "24825632", { _, _ -> }, {})
            )
            assertFalse(coordinator.isScanning())
            assertEquals(1, stoppedCallbacks.count { it === racingCb })

            // 4) Fast synchronous onScanResult() inside scanner.startScan() keeps StartResult.STARTED & fires detection once
            stoppedCallbacks.clear()
            val detected = mutableListOf<Pair<String?, String?>>()
            val mockDevice = mockk<BluetoothDevice>(relaxed = true) { every { address } returns "24:AC:AC:24:82:56" }
            val scanResult = mockk<ScanResult>(relaxed = true) { every { device } returns mockDevice }
            every { scanner.startScan(any(), any(), any<ScanCallback>()) } answers {
                val cb = thirdArg<ScanCallback>()
                racingCb = cb
                cb.onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, scanResult)
            }
            val syncGen = coordinator.armPreScanWatchdog(5_000L, { true }) { _, _ -> }!!
            assertEquals(
                PolarSearchPreScanCoordinator.StartResult.STARTED,
                coordinator.startPreScan(
                    syncGen, "24:AC:AC:24:82:56", "24825632",
                    onTargetDetected = { a, id -> detected.add(a to id) },
                    onScanFailed = {}
                )
            )
            assertFalse(coordinator.isScanning())
            assertEquals(1, detected.size)
            assertEquals(1, stoppedCallbacks.count { it === racingCb })
        } finally {
            scope.cancel()
        }
    }

    @Test
    @Tst("TST-CON-071.1")
    fun testStartPreScan_attachesToSharedPairedSessionZeroExtraStartScan_tstCon071_1() = runTest {
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob())
        val coordinator = PolarSearchPreScanCoordinator(context, scope, { 34 })
        val mockAdapter = mockk<BluetoothAdapter>(relaxed = true)
        val mockScanner = mockk<BluetoothLeScanner>(relaxed = true)
        val capturedCb = slot<ScanCallback>()
        every { mockAdapter.isEnabled } returns true
        every { mockAdapter.bluetoothLeScanner } returns mockScanner
        every { mockScanner.startScan(any<List<ScanFilter>>(), any<ScanSettings>(), capture(capturedCb)) } returns Unit
        org.robolectric.Shadows.shadowOf(context as android.app.Application).grantPermissions(
            android.Manifest.permission.BLUETOOTH_SCAN,
            android.Manifest.permission.BLUETOOTH_CONNECT
        )
        coordinator.hasScanPermissionProvider = { true }

        try {
            assertTrue(
                BleScanCoordinator.beginPairedSearchSession(
                    context,
                    listOf(BleScanCoordinator.TargetSpec("24:AC:AC:24:82:56", "24825632", requireHrmServiceUuid = true)),
                    mockAdapter,
                    34
                )
            )
            val detected = mutableListOf<Pair<String?, String?>>()
            val gen = coordinator.armPreScanWatchdog(5_000L, { true }) { _, _ -> }!!
            assertEquals(
                PolarSearchPreScanCoordinator.StartResult.STARTED,
                coordinator.startPreScan(
                    gen, "24:AC:AC:24:82:56", "24825632",
                    onTargetDetected = { addr, id -> detected.add(addr to id) },
                    onScanFailed = {}
                )
            )
            // Must reuse the shared paired scan -> strictly 1 OS startScan() total!
            verify(exactly = 1) { mockScanner.startScan(any(), any(), any<ScanCallback>()) }
            assertTrue(coordinator.isScanning())

            val dev = mockk<BluetoothDevice>(relaxed = true) { every { address } returns "24:AC:AC:24:82:56" }
            val rec = mockk<ScanRecord>(relaxed = true) { every { deviceName } returns "Polar Sense 24825632" }
            val res = mockk<ScanResult>(relaxed = true) {
                every { device } returns dev
                every { scanRecord } returns rec
            }
            capturedCb.captured.onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, res)
            assertFalse(coordinator.isScanning())
            assertEquals(listOf("24:AC:AC:24:82:56" to "24825632"), detected)
            verify(exactly = 1) { mockScanner.stopScan(capturedCb.captured) }
        } finally {
            BleScanCoordinator.resetForTesting()
            scope.cancel()
        }
    }

    @Test
    @Tst("TST-CON-074.3")
    fun standaloneProductionPreScan_routesThroughSharedCoordinatorReusingCacheAndReturningThrottled_tstCon074_3() = runTest {
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob())
        var nowMs = 80_000L
        BleScanCoordinator.clockMsProvider = { nowMs }
        val coordinator = PolarSearchPreScanCoordinator(context, scope, { 34 }, { nowMs })
        val mockAdapter = mockk<BluetoothAdapter>(relaxed = true)
        val mockScanner = mockk<BluetoothLeScanner>(relaxed = true)
        val capturedCb = slot<ScanCallback>()
        every { mockAdapter.isEnabled } returns true
        every { mockAdapter.bluetoothLeScanner } returns mockScanner
        every { mockScanner.startScan(any<List<ScanFilter>>(), any<ScanSettings>(), capture(capturedCb)) } returns Unit
        org.robolectric.Shadows.shadowOf(context as android.app.Application).grantPermissions(
            android.Manifest.permission.BLUETOOTH_SCAN,
            android.Manifest.permission.BLUETOOTH_CONNECT
        )
        coordinator.hasScanPermissionProvider = { true }

        try {
            // 1) Seed BleScanCoordinator cache via an earlier scan, then end paired session (pairedSessionActive == false)
            assertTrue(
                BleScanCoordinator.beginPairedSearchSession(
                    context,
                    listOf(BleScanCoordinator.TargetSpec("24:AC:AC:24:82:56", "24825632", requireHrmServiceUuid = true)),
                    mockAdapter, 34
                )
            )
            val dev = mockk<BluetoothDevice>(relaxed = true) { every { address } returns "24:AC:AC:24:82:56" }
            val rec = mockk<ScanRecord>(relaxed = true) { every { deviceName } returns "Polar Sense 24825632" }
            val res = mockk<ScanResult>(relaxed = true) {
                every { device } returns dev
                every { scanRecord } returns rec
            }
            capturedCb.captured.onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, res)
            BleScanCoordinator.endPairedSearchSession()
            assertFalse("Paired session must be inactive", BleScanCoordinator.isPairedSessionActive())

            // Standalone production pre-scan (scannerProvider == null) MUST route through BleScanCoordinator & hit 20s cache!
            val detected = mutableListOf<Pair<String?, String?>>()
            val genCache = coordinator.armPreScanWatchdog(5_000L, { true }) { _, _ -> }!!
            assertEquals(
                PolarSearchPreScanCoordinator.StartResult.STARTED,
                coordinator.startPreScan(genCache, "24:AC:AC:24:82:56", "24825632", { a, id -> detected.add(a to id) }, {})
            )
            assertEquals(listOf("24:AC:AC:24:82:56" to "24825632"), detected)
            verify(exactly = 1) { mockScanner.startScan(any(), any(), any<ScanCallback>()) }

            // 2) Active interactive discovery fence -> returns StartResult.THROTTLED (not UNAVAILABLE) with 0 OS scans
            nowMs += 25_000L // expire 20s cache
            val fenceToken = BleScanCoordinator.beginInteractiveDiscovery()
            val genFenced = coordinator.armPreScanWatchdog(5_000L, { true }) { _, _ -> }!!
            assertEquals(
                PolarSearchPreScanCoordinator.StartResult.THROTTLED,
                coordinator.startPreScan(genFenced, "24:AC:AC:24:82:56", "24825632", { _, _ -> }, {})
            )
            verify(exactly = 1) { mockScanner.startScan(any(), any(), any<ScanCallback>()) }
            BleScanCoordinator.endInteractiveDiscovery(fenceToken)
        } finally {
            BleScanCoordinator.resetForTesting()
            scope.cancel()
        }
    }
}
