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

import android.content.Context
import android.util.Log
import com.atrainingtracker.trainingtracker.testing.Tst
import com.polar.sdk.api.PolarBleApi
import com.polar.sdk.api.PolarBleApiCallback
import com.polar.sdk.api.model.PolarDeviceInfo
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PolarStopCleanupGattHoldCoordinatorTest {

    private lateinit var context: Context
    private lateinit var sharedApi: PolarBleApi

    private val verityId = "24825632"
    private val verityMac = "AA:BB:CC:DD:82:56"
    private val h10Id = "ABCD1234"
    private val h10Mac = "11:22:33:44:55:66"

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.d(any(), any()) } returns 0
        every { Log.i(any(), any()) } returns 0
        every { Log.w(any(), any<String>()) } returns 0
        every { Log.w(any(), any<String>(), any()) } returns 0
        every { Log.e(any(), any<String>()) } returns 0
        every { Log.e(any(), any<String>(), any()) } returns 0

        PolarOfflineGattCoordinator.resetForTesting()
        PolarStopCleanupGattHoldCoordinator.resetForTesting()

        context = mockk(relaxed = true)
        every { context.applicationContext } returns context

        sharedApi = mockk(relaxed = true)
        every { sharedApi.setApiCallback(any()) } just Runs
        every { sharedApi.disconnectFromDevice(any()) } just Runs
        every { sharedApi.shutDown() } just Runs
        PolarOfflineGattCoordinator.apiFactoryForTesting = { _, _ -> sharedApi }
        PolarOfflineGattCoordinator.bleLoggerDisabler = {}
    }

    @After
    fun tearDown() {
        PolarOfflineGattCoordinator.resetForTesting()
        PolarStopCleanupGattHoldCoordinator.resetForTesting()
        unmockkAll()
    }

    @Test
    @Tst("TST-CON-082.1")
    fun bridgeShutdownDuringStopCleanupHoldAndSequentialH10ThenVerity_defersDisconnectUntilCleanupCompletes_tstCon082_1() =
        runTest {
            val testDispatcher = StandardTestDispatcher(testScheduler)
            PolarStopCleanupGattHoldCoordinator.watchdogDispatcher = testDispatcher

            // Blank/null identifiers return 0L before retaining any PolarBleApi lease
            val bridgeCb = mockk<PolarBleApiCallback>(relaxed = true)
            val api = PolarOfflineGattCoordinator.acquirePersistentSession(context, verityId, verityMac, bridgeCb)
            assertEquals(1, PolarOfflineGattCoordinator.getActiveLeaseCountForTesting())
            assertEquals(0L, PolarStopCleanupGattHoldCoordinator.acquireStopCleanupHold(context, "  ", null))
            assertEquals(1, PolarOfflineGattCoordinator.getActiveLeaseCountForTesting())

            // Simulate dual-Polar H10 + Verity Sense stop: both controllers acquire stop-cleanup holds
            val h10Cb = mockk<PolarBleApiCallback>(relaxed = true)
            PolarOfflineGattCoordinator.acquirePersistentSession(context, h10Id, h10Mac, h10Cb)
            PolarOfflineGattCoordinator.getMultiplexerCallbackForTesting()
                .deviceConnected(PolarDeviceInfo(verityId, verityMac, -50, "Polar Sense $verityId", true))
            PolarOfflineGattCoordinator.getMultiplexerCallbackForTesting()
                .deviceConnected(PolarDeviceInfo(h10Id, h10Mac, -50, "Polar H10 $h10Id", true))

            val h10Hold = PolarStopCleanupGattHoldCoordinator.acquireStopCleanupHold(context, h10Id, h10Mac)
            val verityHold = PolarStopCleanupGattHoldCoordinator.acquireStopCleanupHold(context, verityId, verityMac)
            assertEquals(4, PolarOfflineGattCoordinator.getActiveLeaseCountForTesting())

            // Simulate BANALService.onDestroy() shutting down both bridges BEFORE Verity starts cleanup
            PolarOfflineGattCoordinator.unregisterActiveSession(h10Id, api, h10Mac, h10Cb)
            assertTrue(PolarStopCleanupGattHoldCoordinator.disconnectOrDeferForTeardown(context, h10Mac, h10Id))
            PolarOfflineGattCoordinator.releasePolarApi(api)

            // Also test MAC-only BTLEHeartRateDevice.shutDown() resolving persisted Polar ID via store
            mockkObject(PolarOfflineCapabilityStore)
            every { PolarOfflineCapabilityStore.getPolarDeviceId(context, verityMac) } returns verityId
            PolarOfflineGattCoordinator.unregisterActiveSession(verityId, api, verityMac, bridgeCb)
            assertTrue(PolarStopCleanupGattHoldCoordinator.disconnectOrDeferForTeardown(context, verityMac, null))
            PolarOfflineGattCoordinator.releasePolarApi(api)

            // Neither strap disconnected yet; sharedApi still alive and Verity remains connected!
            verify(exactly = 0) { sharedApi.disconnectFromDevice(any()) }
            verify(exactly = 0) { sharedApi.shutDown() }
            assertTrue(PolarOfflineGattCoordinator.isDeviceConnected(verityId))
            assertEquals(2, PolarOfflineGattCoordinator.getActiveLeaseCountForTesting())

            // H10 finishes first -> only H10 disconnects; Verity stays connected for its turn!
            PolarStopCleanupGattHoldCoordinator.releaseStopCleanupHold(h10Hold)
            verify(atLeast = 1) { sharedApi.disconnectFromDevice(h10Id) }
            verify(exactly = 0) { sharedApi.disconnectFromDevice(verityId) }
            verify(exactly = 0) { sharedApi.shutDown() }
            assertTrue(PolarOfflineGattCoordinator.isDeviceConnected(verityId))
            assertEquals(1, PolarOfflineGattCoordinator.getActiveLeaseCountForTesting())

            // Verity finishes -> deferred disconnect executes and final lease shuts down sharedApi
            PolarStopCleanupGattHoldCoordinator.releaseStopCleanupHold(verityHold)
            verify(atLeast = 1) { sharedApi.disconnectFromDevice(verityId) }
            verify(exactly = 1) { sharedApi.shutDown() }
            assertEquals(0, PolarOfflineGattCoordinator.getActiveLeaseCountForTesting())
            assertEquals(0, PolarStopCleanupGattHoldCoordinator.getActiveHoldCountForTesting())
        }

    @Test
    @Tst("TST-CON-082.1")
    fun explicitUnpairForceDisconnect_cancelsStopHoldImmediately_tstCon082_1() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        PolarStopCleanupGattHoldCoordinator.watchdogDispatcher = testDispatcher
        PolarStopCleanupGattHoldCoordinator.stopPftpOpTimeoutMs = 8_000L

        val api = PolarOfflineGattCoordinator.acquirePolarApi(context)
        PolarOfflineGattCoordinator.getMultiplexerCallbackForTesting()
            .deviceConnected(PolarDeviceInfo(verityId, verityMac, -50, "Polar Sense $verityId", true))
        val holdToken = PolarStopCleanupGattHoldCoordinator.acquireStopCleanupHold(context, verityId, verityMac)
        assertEquals(2, PolarOfflineGattCoordinator.getActiveLeaseCountForTesting())

        // Start a hung PFTP call, then trigger explicit user unpair/delete (forceDisconnectDevice)
        val started = CompletableDeferred<Unit>()
        val pftpJob = async {
            runCatching {
                PolarStopCleanupGattHoldCoordinator.runDisconnectAwarePftpCall(
                    api = api,
                    polarId = verityId,
                    macAddress = verityMac,
                    opName = "stopActiveHr"
                ) {
                    started.complete(Unit)
                    delay(30_000L)
                    "never"
                }
            }
        }
        started.await()
        runCurrent()

        PolarOfflineGattCoordinator.forceDisconnectDevice(context, verityMac, verityId, clearRegistrations = true)
        val thrown = pftpJob.await().exceptionOrNull()

        // Explicit unpair cancels hold, aborts PFTP immediately (0 ms virtual advance), releases hold lease
        assertTrue(
            "Expected PolarLinkDisconnectedException on explicit unpair, got $thrown",
            thrown is PolarLinkDisconnectedException
        )
        assertFalse(PolarStopCleanupGattHoldCoordinator.hasActiveHold(verityId, verityMac))
        verify(atLeast = 1) { sharedApi.disconnectFromDevice(verityId) }
        assertEquals(1, PolarOfflineGattCoordinator.getActiveLeaseCountForTesting())

        // Releasing already-cancelled hold token is an idempotent no-op
        PolarStopCleanupGattHoldCoordinator.releaseStopCleanupHold(holdToken)
        PolarOfflineGattCoordinator.releasePolarApi(api)
        assertEquals(0, PolarOfflineGattCoordinator.getActiveLeaseCountForTesting())
    }

    @Test
    @Tst("TST-CON-082.2")
    fun midPftpDeviceDisconnectedAndBlePowerOff_abortsImmediatelyWithout30sHang_tstCon082_2() = runTest {
        val api = PolarOfflineGattCoordinator.acquirePolarApi(context)
        PolarStopCleanupGattHoldCoordinator.stopPftpOpTimeoutMs = 2_000L

        // 1. Mid-PFTP deviceDisconnected aborts in-flight call immediately without waiting for timeout
        PolarOfflineGattCoordinator.getMultiplexerCallbackForTesting()
            .deviceConnected(PolarDeviceInfo(verityId, verityMac, -50, "Polar Sense $verityId", true))
        val started1 = CompletableDeferred<Unit>()
        val job1 = async {
            runCatching {
                PolarStopCleanupGattHoldCoordinator.runDisconnectAwarePftpCall(api, verityId, verityMac, "getStatus") {
                    started1.complete(Unit)
                    delay(30_000L)
                    "hung"
                }
            }
        }
        started1.await()
        runCurrent()
        PolarOfflineGattCoordinator.getMultiplexerCallbackForTesting()
            .deviceDisconnected(PolarDeviceInfo(verityId, verityMac, -50, "Polar Sense $verityId", true))
        val err1 = job1.await().exceptionOrNull()
        assertTrue("Expected PolarLinkDisconnectedException on deviceDisconnected, got $err1", err1 is PolarLinkDisconnectedException)
        assertTrue(PolarStopCleanupGattHoldCoordinator.isDisconnectThrowable(err1!!))
        assertEquals(
            PolarSyncFailureReason.SENSOR_UNREACHABLE,
            PolarSyncFailureClassifier.classifyThrowable(err1, connected = true).failureReason
        )

        // 2. Mid-PFTP blePowerStateChanged(false) aborts immediately
        PolarOfflineGattCoordinator.getMultiplexerCallbackForTesting()
            .deviceConnected(PolarDeviceInfo(verityId, verityMac, -50, "Polar Sense $verityId", true))
        val started2 = CompletableDeferred<Unit>()
        val job2 = async {
            runCatching {
                PolarStopCleanupGattHoldCoordinator.runDisconnectAwarePftpCall(api, verityId, verityMac, "listOffline") {
                    started2.complete(Unit)
                    delay(30_000L)
                    "hung"
                }
            }
        }
        started2.await()
        runCurrent()
        PolarOfflineGattCoordinator.getMultiplexerCallbackForTesting().blePowerStateChanged(false)
        val err2 = job2.await().exceptionOrNull()
        assertTrue("Expected PolarLinkDisconnectedException on BT power off, got $err2", err2 is PolarLinkDisconnectedException)

        // 3. Pre-existing disconnected state fails fast immediately (0 ms)
        val err3 = runCatching {
            PolarStopCleanupGattHoldCoordinator.runDisconnectAwarePftpCall(api, verityId, verityMac, "preCheck") {
                "unreachable"
            }
        }.exceptionOrNull()
        assertTrue(err3 is PolarLinkDisconnectedException)

        // 4. Bounded per-op timeout aborts silent hang well under 30 s
        PolarOfflineGattCoordinator.getMultiplexerCallbackForTesting()
            .deviceConnected(PolarDeviceInfo(verityId, verityMac, -50, "Polar Sense $verityId", true))
        val job4 = async {
            runCatching {
                PolarStopCleanupGattHoldCoordinator.runDisconnectAwarePftpCall(api, verityId, verityMac, "silentHang") {
                    delay(30_000L)
                    "never"
                }
            }
        }
        advanceTimeBy(2_100L)
        runCurrent()
        val err4 = job4.await().exceptionOrNull()
        assertTrue("Expected TimeoutCancellationException at 2s op timeout, got $err4", err4 is TimeoutCancellationException)

        PolarOfflineGattCoordinator.releasePolarApi(api)
    }

    @Test
    @Tst("TST-CON-082.3")
    fun holdReleaseAndWatchdogExpiry_executesDeferredDisconnectOrSkipsWhenLiveBridgeReattached_tstCon082_3() =
        runTest {
            assertEquals(210_000L, PolarStopCleanupGattHoldCoordinator.DEFAULT_MAX_HOLD_DURATION_MS)
            val testDispatcher = StandardTestDispatcher(testScheduler)
            PolarStopCleanupGattHoldCoordinator.watchdogDispatcher = testDispatcher
            PolarStopCleanupGattHoldCoordinator.maxHoldDurationMs = 10_000L

            // 1. BANALService stays alive (shutDown never fires), no live bridge on Verity, sibling H10 active:
            //    withGattYieldAndPolarApi exit atomically attaches deferred disconnect via deferDisconnectOnActiveHoldIfHeld
            val h10Cb = mockk<PolarBleApiCallback>(relaxed = true)
            val api = PolarOfflineGattCoordinator.acquirePersistentSession(context, h10Id, h10Mac, h10Cb)
            val verityHold = PolarStopCleanupGattHoldCoordinator.acquireStopCleanupHold(context, verityId, verityMac)

            coEvery { sharedApi.isFeatureReady(any(), any()) } returns true
            PolarOfflineGattCoordinator.withGattYieldAndPolarApi(
                context = context,
                macAddress = verityMac,
                polarId = verityId,
                features = emptySet(),
                timeoutMs = 5_000L
            ) {
                true
            }
            // Still held until stop hold releases (allows multi-phase cleanup)
            verify(exactly = 0) { sharedApi.disconnectFromDevice(verityId) }

            // Refresh watchdog at t = 7 s -> survives past original 10 s deadline!
            advanceTimeBy(7_000L)
            runCurrent()
            PolarStopCleanupGattHoldCoordinator.refreshStopCleanupHoldWatchdog(verityHold)
            advanceTimeBy(5_000L)
            runCurrent()
            assertTrue("Refreshed hold must survive past original 10 s expiry", PolarStopCleanupGattHoldCoordinator.hasActiveHold(verityId))
            verify(exactly = 0) { sharedApi.disconnectFromDevice(verityId) }

            // Watchdog expiry at t = 17 s executes deferred disconnect for Verity ONLY (sibling H10 untouched!)
            advanceTimeBy(6_000L)
            runCurrent()
            assertFalse(PolarStopCleanupGattHoldCoordinator.hasActiveHold(verityId))
            verify(atLeast = 1) { sharedApi.disconnectFromDevice(verityId) }
            verify(exactly = 0) { sharedApi.disconnectFromDevice(h10Id) }
            verify(exactly = 0) { sharedApi.shutDown() }

            // 2. If a live bridge re-attaches before hold release, stale deferred disconnect is discarded
            val hold2 = PolarStopCleanupGattHoldCoordinator.acquireStopCleanupHold(context, verityId, verityMac)
            assertTrue(PolarStopCleanupGattHoldCoordinator.disconnectOrDeferForTeardown(context, verityMac, verityId))
            val newBridgeCb = mockk<PolarBleApiCallback>(relaxed = true)
            PolarOfflineGattCoordinator.registerActiveSession(verityId, api, newBridgeCb, verityMac)
            io.mockk.clearMocks(sharedApi, answers = false, recordedCalls = true)

            PolarStopCleanupGattHoldCoordinator.releaseStopCleanupHold(hold2)
            verify(exactly = 0) { sharedApi.disconnectFromDevice(verityId) }

            // Clean up remaining bridge sessions
            PolarOfflineGattCoordinator.unregisterActiveSession(verityId, api, verityMac, newBridgeCb)
            PolarOfflineGattCoordinator.releasePersistentSession(h10Id, h10Mac, api, h10Cb)
            assertEquals(0, PolarOfflineGattCoordinator.getActiveLeaseCountForTesting())
            verify(exactly = 1) { sharedApi.shutDown() }
        }
}
