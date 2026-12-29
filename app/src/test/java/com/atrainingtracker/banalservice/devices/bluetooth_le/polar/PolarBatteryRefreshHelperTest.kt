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

import com.atrainingtracker.trainingtracker.testing.Tst
import com.polar.androidcommunications.api.ble.BleDeviceListener
import com.polar.androidcommunications.api.ble.exceptions.BleCharacteristicNotFound
import com.polar.androidcommunications.api.ble.exceptions.BleGattNotInitialized
import com.polar.androidcommunications.api.ble.exceptions.BleServiceNotFound
import com.polar.androidcommunications.api.ble.model.BleDeviceSession
import com.polar.androidcommunications.api.ble.model.gatt.BleGattTxInterface
import com.polar.androidcommunications.api.ble.model.gatt.client.BleBattClient
import com.polar.sdk.api.PolarBleApi
import com.polar.sdk.impl.BDBleApiImpl
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Pure-JVM unit tests for [PolarBatteryRefreshHelper] covering R8/ProGuard-resilient GATT `0x2A19`
 * active read triggering, strictly read-only `deviceSessions()` lookup, concurrent multi-sensor
 * sibling isolation, and deterministic virtual-time 5-minute polling (`ATT-10015`, `REQ-CON-067`,
 * `TST-CON-067.1`, `TST-CON-067.2`).
 */
class PolarBatteryRefreshHelperTest {

    @Before
    fun setUp() {
        PolarOfflineGattCoordinator.resetForTesting()
    }

    @After
    fun tearDown() {
        PolarOfflineGattCoordinator.resetForTesting()
    }

    private abstract class BaseApiWithListener : PolarBleApi(emptySet()) {
        @Suppress("unused")
        private var listener: BleDeviceListener? = null
    }

    private abstract class SubclassApiWithInheritedListener : BaseApiWithListener()

    private abstract class ObfuscatedApiWithRenamedListener : PolarBleApi(emptySet()) {
        @Suppress("unused")
        private var a: BleDeviceListener? = null
    }

    private fun injectField(target: Any, declaringClass: Class<*>, name: String, value: Any?) {
        val field = declaringClass.getDeclaredField(name)
        field.isAccessible = true
        field.set(target, value)
    }

    private fun mockOpenSession(
        polarId: String,
        address: String,
        tx: BleGattTxInterface,
        serviceDiscovered: Boolean = true,
        state: BleDeviceSession.DeviceSessionState = BleDeviceSession.DeviceSessionState.SESSION_OPEN
    ): Pair<BleDeviceSession, BleBattClient> {
        val battClient = BleBattClient(tx).apply { setServiceDiscovered(serviceDiscovered) }
        val session = mockk<BleDeviceSession>(relaxed = true)
        every { session.sessionState } returns state
        every { session.polarDeviceId } returns polarId
        every { session.address } returns address
        every { session.fetchClient(BleBattClient.BATTERY_SERVICE) } returns battClient
        return session to battClient
    }

    @Tst("TST-CON-067.1")
    @Test
    fun testTriggerGattBatteryRead_resolvesExactSuperclassAndR8FieldAndIsolatesSiblings_TST_CON_067_1() = runTest {
        val verityTx = mockk<BleGattTxInterface>(relaxed = true)
        val h10Tx = mockk<BleGattTxInterface>(relaxed = true)
        every { verityTx.isConnected() } returns true
        every { h10Tx.isConnected() } returns true
        every { verityTx.readValue(any(), any()) } just runs
        every { h10Tx.readValue(any(), any()) } just runs

        val (veritySession, verityBattClient) = mockOpenSession("24825632", "24:AC:AC:24:82:56", verityTx)
        val (h10Session, _) = mockOpenSession("AABB1122", "AA:BB:CC:DD:00:01", h10Tx)

        val listener = mockk<BleDeviceListener>(relaxed = true)
        every { listener.deviceSessions() } returns linkedSetOf(h10Session, veritySession)

        // 1) Superclass walk resolves private "listener" field; concurrent H10 + Verity Sense sibling isolation
        val api = mockk<SubclassApiWithInheritedListener>(relaxed = true)
        injectField(api, BaseApiWithListener::class.java, "listener", listener)
        assertTrue(
            "Matching Verity Sense session must trigger active 0x2A19 read",
            PolarBatteryRefreshHelper.triggerGattBatteryRead(api, listOf("24825632", "24:AC:AC:24:82:56"))
        )
        verify(exactly = 1) {
            verityTx.readValue(BleBattClient.BATTERY_SERVICE, BleBattClient.BATTERY_LEVEL_CHARACTERISTIC)
        }
        verify(exactly = 0) { h10Tx.readValue(any(), any()) }
        verify(exactly = 0) { listener.sessionByAddress(any()) }

        // 2) R8-renamed fallback field ("a") resolves BleDeviceListener by type and matches H10 by MAC only
        val obfuscatedApi = mockk<ObfuscatedApiWithRenamedListener>(relaxed = true)
        injectField(obfuscatedApi, ObfuscatedApiWithRenamedListener::class.java, "a", listener)
        assertTrue(
            "R8-renamed BleDeviceListener field must resolve and target matching H10 sibling only",
            PolarBatteryRefreshHelper.triggerGattBatteryRead(obfuscatedApi, listOf("AA:BB:CC:DD:00:01"))
        )
        verify(exactly = 1) {
            h10Tx.readValue(BleBattClient.BATTERY_SERVICE, BleBattClient.BATTERY_LEVEL_CHARACTERISTIC)
        }
        verify(exactly = 1) { verityTx.readValue(any(), any()) }
        verify(exactly = 0) { listener.sessionByAddress(any()) }

        // 3) Real polar-ble-sdk BDBleApiImpl declares private BleDeviceListener listener field
        val sdkField = BDBleApiImpl::class.java.getDeclaredField("listener")
        assertTrue(BleDeviceListener::class.java.isAssignableFrom(sdkField.type))

        // 4) End-to-end real BleBattClient.processServiceData(0x2A19, [73], 0, false) updates cache and emits 73
        var emittedLevel = -1
        val collectJob = launch {
            emittedLevel = verityBattClient.monitorBatteryStatus(true).first()
        }
        testScheduler.runCurrent()
        verityBattClient.processServiceData(
            BleBattClient.BATTERY_LEVEL_CHARACTERISTIC,
            byteArrayOf(73),
            0,
            false
        )
        testScheduler.runCurrent()
        collectJob.join()
        assertEquals(73, verityBattClient.getBatteryLevel())
        assertEquals(73, emittedLevel)

        // 5) ProGuard keep rule guards BDBleApiImpl.listener in Release builds
        val proguardFile = listOf(File("proguard-rules.pro"), File("app/proguard-rules.pro")).first { it.exists() }
        val rules = proguardFile.readText()
        assertTrue(
            "proguard-rules.pro must preserve BDBleApiImpl.listener",
            rules.contains("com.polar.sdk.impl.BDBleApiImpl") &&
                rules.contains("com.polar.androidcommunications.api.ble.BleDeviceListener listener")
        )
    }

    @Tst("TST-CON-067.1")
    @Test
    fun testTriggerGattBatteryRead_nonThrowingGuardsForClosedUndiscoveredDisconnectedAndExceptions_TST_CON_067_1() {
        val relaxedApi = mockk<PolarBleApi>(relaxed = true)
        assertFalse(PolarBatteryRefreshHelper.triggerGattBatteryRead(relaxedApi, emptyList()))
        assertFalse(PolarBatteryRefreshHelper.triggerGattBatteryRead(relaxedApi, listOf(" ", "")))
        assertFalse(PolarBatteryRefreshHelper.triggerGattBatteryRead(relaxedApi, listOf("24825632")))

        // Closed session -> false, zero readValue, zero sessionByAddress
        val closedTx = mockk<BleGattTxInterface>(relaxed = true)
        every { closedTx.isConnected() } returns true
        val (closedSession, _) = mockOpenSession(
            "24825632", "24:AC:AC:24:82:56", closedTx,
            state = BleDeviceSession.DeviceSessionState.SESSION_CLOSED
        )
        val listener = mockk<BleDeviceListener>(relaxed = true)
        every { listener.deviceSessions() } returns setOf(closedSession)
        val api = mockk<BaseApiWithListener>(relaxed = true)
        injectField(api, BaseApiWithListener::class.java, "listener", listener)
        assertFalse(PolarBatteryRefreshHelper.triggerGattBatteryRead(api, listOf("24825632")))
        verify(exactly = 0) { closedTx.readValue(any(), any()) }
        verify(exactly = 0) { listener.sessionByAddress(any()) }

        // Undiscovered BAS -> false
        val undiscTx = mockk<BleGattTxInterface>(relaxed = true)
        every { undiscTx.isConnected() } returns true
        val (undiscSession, _) = mockOpenSession("24825632", "24:AC:AC:24:82:56", undiscTx, serviceDiscovered = false)
        every { listener.deviceSessions() } returns setOf(undiscSession)
        assertFalse(PolarBatteryRefreshHelper.triggerGattBatteryRead(api, listOf("24825632")))
        verify(exactly = 0) { undiscTx.readValue(any(), any()) }

        // Disconnected txInterface -> false
        val disconnTx = mockk<BleGattTxInterface>(relaxed = true)
        every { disconnTx.isConnected() } returns false
        val (disconnSession, _) = mockOpenSession("24825632", "24:AC:AC:24:82:56", disconnTx, serviceDiscovered = true)
        every { listener.deviceSessions() } returns setOf(disconnSession)
        assertFalse(PolarBatteryRefreshHelper.triggerGattBatteryRead(api, listOf("24825632")))
        verify(exactly = 0) { disconnTx.readValue(any(), any()) }

        // Throwing readValue exceptions are caught cleanly without crashing
        val throwingTx = mockk<BleGattTxInterface>(relaxed = true)
        every { throwingTx.isConnected() } returns true
        val (throwingSession, _) = mockOpenSession("24825632", "24:AC:AC:24:82:56", throwingTx)
        every { listener.deviceSessions() } returns setOf(throwingSession)
        for (ex in listOf(
            BleGattNotInitialized(),
            BleServiceNotFound(),
            BleCharacteristicNotFound(),
            SecurityException("BLUETOOTH_CONNECT revoked")
        )) {
            every { throwingTx.readValue(any(), any()) } throws ex
            assertFalse(
                "Exception ${ex.javaClass.simpleName} must be caught and return false",
                PolarBatteryRefreshHelper.triggerGattBatteryRead(api, listOf("24825632"))
            )
        }
        verify(exactly = 0) { listener.sessionByAddress(any()) }
    }

    @Tst("TST-CON-067.2")
    @Test
    fun testPeriodicPollingLoop_fiveMinuteCadenceTransientRecoveryUnsolicitedResetAndLockLinearizability_TST_CON_067_2() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val helperScope = CoroutineScope(dispatcher + SupervisorJob())
            val eligible = AtomicBoolean(true)
            val shutDown = AtomicBoolean(false)
            val lockInvocations = AtomicInteger(0)
            val pollCalls = AtomicInteger(0)
            val mockApi = mockk<PolarBleApi>(relaxed = true)

            val helper = PolarBatteryRefreshHelper(
                scope = helperScope,
                isShutDown = { shutDown.get() },
                isEligible = { eligible.get() },
                withGattActionLock = { action ->
                    lockInvocations.incrementAndGet()
                    action()
                },
                apiProvider = { mockApi },
                identifiersProvider = { extra -> collectBridgeIdentifiers(extra, "24825632") },
                cachedBatteryProvider = { null },
                currentBatteryProvider = { -1 },
                onBatteryLevel = {}
            )
            helper.readTrigger = { _, _ ->
                val count = pollCalls.incrementAndGet()
                if (count == 1) throw IllegalStateException("Transient GATT hiccup")
                true
            }

            try {
                assertEquals(5L * 60L * 1000L, helper.pollPeriodMs)
                helper.ensureStarted()
                val firstJob = helper.currentJob()
                assertNotNull(firstJob)

                // Duplicate ensureStarted mid-countdown must preserve countdown without resetting job
                testScheduler.advanceTimeBy(200_000L)
                testScheduler.runCurrent()
                helper.ensureStarted()
                assertEquals(firstJob, helper.currentJob())
                assertEquals(0, pollCalls.get())

                // At t = 300_000 ms (5 min): tick 1 fires and throws -> caught, and timer re-arms for next 5 min
                testScheduler.advanceTimeBy(100_000L)
                testScheduler.runCurrent()
                assertEquals(1, pollCalls.get())
                assertEquals(1, lockInvocations.get())
                assertNotNull("Transient failure must still re-arm next 5-minute poll", helper.currentJob())

                // Unsolicited battery update at t = 4 min into second window resets countdown
                testScheduler.advanceTimeBy(240_000L)
                testScheduler.runCurrent()
                helper.resetTimer()
                testScheduler.advanceTimeBy(60_000L)
                testScheduler.runCurrent()
                assertEquals("resetTimer at t+4m must defer poll past t+5m", 1, pollCalls.get())

                // 4 more minutes (total 5 min after resetTimer) -> tick 2 fires
                testScheduler.advanceTimeBy(240_000L)
                testScheduler.runCurrent()
                assertEquals(2, pollCalls.get())

                // Eligibility flip before gattActionLock prevents GATT read and stops re-arming
                eligible.set(false)
                testScheduler.advanceTimeBy(300_000L)
                testScheduler.runCurrent()
                assertEquals(2, pollCalls.get())
                assertNull(helper.currentJob())
            } finally {
                helper.cancel()
                helperScope.cancel()
            }
        }
}
