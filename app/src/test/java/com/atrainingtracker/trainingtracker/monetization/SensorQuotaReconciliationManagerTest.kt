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

package com.atrainingtracker.trainingtracker.monetization

import android.content.Context
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceUiData
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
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
 * Unit tests for [SensorQuotaReconciliationManager] verifying external-only Free Core quota
 * classification, downgrade reconciliation (> 1 external BLE/ANT+ sensor), internal smartphone
 * sensor exclusion, active tracking suppression, UTC timestamp ranking, and confirmation/dismissal
 * pruning (REQ-SET-083, REQ-SET-084.2, REQ-SET-084.5, TST-SET-083, TST-SET-084.9, ATT-9931).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SensorQuotaReconciliationManagerTest {

    private val testDispatcher = StandardTestDispatcher()

    private val mockContext = mockk<Context>(relaxed = true)
    private val mockDeviceRepo = mockk<DeviceDataRepository>(relaxed = true)
    private val mockProFeatureManager = mockk<ProFeatureManager>(relaxed = true)

    private val isProActiveFlow = MutableStateFlow(false)

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        every { mockProFeatureManager.isProActive } returns isProActiveFlow
        SensorQuotaReconciliationManager.setInstanceForTesting(null)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        SensorQuotaReconciliationManager.setInstanceForTesting(null)
    }

    private fun createUiDevice(
        id: Long,
        deviceType: DeviceType,
        protocol: Protocol = if (deviceType == DeviceType.SPEED_AND_LOCATION_GPS ||
            deviceType == DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED ||
            deviceType == DeviceType.ATT_FUSED ||
            deviceType == DeviceType.ALTITUDE_FROM_PRESSURE ||
            deviceType == DeviceType.ALTITUDE_FROM_POSITION
        ) Protocol.SMARTPHONE else Protocol.BLUETOOTH_LE,
        isPaired: Boolean = true,
        isConnected: Boolean = false,
        lastSeen: String? = null
    ): DeviceUiData {
        return DeviceUiData(
            id = id,
            protocol = protocol,
            deviceType = deviceType,
            lastSeen = lastSeen,
            manufacturer = "Polar",
            deviceName = "Test ${deviceType.name}",
            isPaired = isPaired,
            linkedEquipment = emptyList(),
            availableEquipment = emptyList(),
            powerFeaturesFlags = null,
            batteryPercentage = 90,
            linkedSportTypes = emptyList(),
            deviceTypeIconRes = 0,
            batteryStatusIconRes = 0,
            onEquipmentResId = 0,
            wheelCircumference = null,
            calibrationFactor = null,
            powerFeatures = null,
            isConnected = isConnected,
            mainValue = null,
            allValues = null,
            isNewlyDiscovered = false
        )
    }

    @Test
    fun testIsExternalProtocol_positiveAllowlist_TST_SET_083() {
        assertEquals(1, SensorQuotaReconciliationManager.MAX_FREE_EXTERNAL_PAIRED_DEVICES)
        assertTrue(SensorQuotaReconciliationManager.isExternalProtocol(Protocol.BLUETOOTH_LE))
        assertTrue(SensorQuotaReconciliationManager.isExternalProtocol(Protocol.ANT_PLUS))
        assertFalse(SensorQuotaReconciliationManager.isExternalProtocol(Protocol.SMARTPHONE))
        assertFalse(SensorQuotaReconciliationManager.isExternalProtocol(Protocol.ALL))
        assertFalse(SensorQuotaReconciliationManager.isExternalProtocol(null))

        assertTrue(SensorQuotaReconciliationManager.isExternalDevice(createUiDevice(1L, DeviceType.BIKE_SPEED_AND_CADENCE, Protocol.ANT_PLUS)))
        assertFalse(SensorQuotaReconciliationManager.isExternalDevice(createUiDevice(2L, DeviceType.ATT_FUSED, Protocol.SMARTPHONE)))
    }

    @Test
    fun testCheckDowngradeReconciliation_triggers_whenFreeTierAndPairedExternalGreaterThanOne_TST_SET_084_9() = runTest(testDispatcher) {
        val pairedGps = createUiDevice(1L, DeviceType.SPEED_AND_LOCATION_GPS)
        val pairedBaro = createUiDevice(2L, DeviceType.ALTITUDE_FROM_PRESSURE)
        val pairedHrm = createUiDevice(3L, DeviceType.HRM, Protocol.BLUETOOTH_LE, isConnected = true)
        val pairedPwr = createUiDevice(4L, DeviceType.BIKE_POWER, Protocol.ANT_PLUS, isConnected = false)

        // Even if repo mock returns mixed devices, manager filters strictly to external BLE/ANT+ devices
        every { mockDeviceRepo.getPairedExternalDevices() } returns listOf(pairedGps, pairedBaro, pairedHrm, pairedPwr)
        isProActiveFlow.value = false

        val manager = SensorQuotaReconciliationManager(
            context = mockContext,
            devicesDBRepository = mockDeviceRepo,
            proFeatureManager = mockProFeatureManager,
            isTrackingProvider = { false }
        )

        val triggered = manager.checkDowngradeReconciliation()
        assertTrue("Reconciliation must trigger when paired external > 1 on Free tier", triggered)

        val event = manager.keepExternalSensorDialogEvent.value
        assertNotNull(event)
        // Internal smartphone sensors (GPS, Barometer) MUST NEVER be included
        assertEquals(listOf(3L, 4L), event?.currentlyPairedDevices?.map { it.id })
        // Default must be connected external HRM (3L) only
        assertEquals(setOf(3L), event?.defaultKeepDeviceIds)
    }

    @Test
    fun testCheckDowngradeReconciliation_doesNotTrigger_withManyInternalAndOneExternal_TST_SET_084_9() = runTest(testDispatcher) {
        val pairedHrm = createUiDevice(5L, DeviceType.HRM, Protocol.BLUETOOTH_LE)

        every { mockDeviceRepo.getPairedExternalDevices() } returns listOf(pairedHrm)
        isProActiveFlow.value = false

        val manager = SensorQuotaReconciliationManager(
            context = mockContext,
            devicesDBRepository = mockDeviceRepo,
            proFeatureManager = mockProFeatureManager,
            isTrackingProvider = { false }
        )

        val triggered = manager.checkDowngradeReconciliation()
        assertFalse("Reconciliation must NOT trigger when paired external <= 1 (regardless of internal sensors)", triggered)
        assertNull(manager.keepExternalSensorDialogEvent.value)
    }

    @Test
    fun testCheckDowngradeReconciliation_suppressed_duringActiveTracking_TST_SET_084_9() = runTest(testDispatcher) {
        val pairedHrm = createUiDevice(3L, DeviceType.HRM, Protocol.BLUETOOTH_LE)
        val pairedPwr = createUiDevice(4L, DeviceType.BIKE_POWER, Protocol.ANT_PLUS)

        every { mockDeviceRepo.getPairedExternalDevices() } returns listOf(pairedHrm, pairedPwr)
        isProActiveFlow.value = false

        val manager = SensorQuotaReconciliationManager(
            context = mockContext,
            devicesDBRepository = mockDeviceRepo,
            proFeatureManager = mockProFeatureManager,
            isTrackingProvider = { true }
        )

        val triggered = manager.checkDowngradeReconciliation()
        assertFalse("Reconciliation MUST NOT trigger during active workout tracking", triggered)
        assertNull(manager.keepExternalSensorDialogEvent.value)
    }

    @Test
    fun testCheckDowngradeReconciliation_doesNotTrigger_whenProTierActive_TST_SET_084_9() = runTest(testDispatcher) {
        val pairedHrm = createUiDevice(3L, DeviceType.HRM, Protocol.BLUETOOTH_LE)
        val pairedPwr = createUiDevice(4L, DeviceType.BIKE_POWER, Protocol.ANT_PLUS)

        every { mockDeviceRepo.getPairedExternalDevices() } returns listOf(pairedHrm, pairedPwr)
        isProActiveFlow.value = true

        val manager = SensorQuotaReconciliationManager(
            context = mockContext,
            devicesDBRepository = mockDeviceRepo,
            proFeatureManager = mockProFeatureManager,
            isTrackingProvider = { false }
        )

        val triggered = manager.checkDowngradeReconciliation()
        assertFalse("Reconciliation must not trigger when athlete is Pro active", triggered)
        assertNull(manager.keepExternalSensorDialogEvent.value)
    }

    @Test
    fun testConfirmKeepExternalSensor_clampsToSingleId_andClearsEvent_TST_SET_084_9() = runTest(testDispatcher) {
        val pairedHrm = createUiDevice(3L, DeviceType.HRM, Protocol.BLUETOOTH_LE)
        val pairedPwr = createUiDevice(4L, DeviceType.BIKE_POWER, Protocol.ANT_PLUS)

        every { mockDeviceRepo.getPairedExternalDevices() } returns listOf(pairedHrm, pairedPwr)
        isProActiveFlow.value = false

        val manager = SensorQuotaReconciliationManager(
            context = mockContext,
            devicesDBRepository = mockDeviceRepo,
            proFeatureManager = mockProFeatureManager,
            isTrackingProvider = { false }
        )

        manager.checkDowngradeReconciliation()
        assertNotNull(manager.keepExternalSensorDialogEvent.value)

        // Passing > 1 ID defensively clamps to MAX_FREE_EXTERNAL_PAIRED_DEVICES (1)
        manager.confirmKeepExternalSensor(setOf(4L, 3L))
        advanceUntilIdle()

        coVerify(exactly = 1) { mockDeviceRepo.reconcilePairedDevices(setOf(4L)) }
        assertNull("Event must be cleared after confirmation", manager.keepExternalSensorDialogEvent.value)
    }

    @Test
    fun testDismissKeepExternalSensor_reconcilesSingleDefaultId_toPreventBypass_TST_SET_084_9() = runTest(testDispatcher) {
        val pairedHrm = createUiDevice(3L, DeviceType.HRM, Protocol.BLUETOOTH_LE, isConnected = false, lastSeen = "2026-11-06 08:00:00")
        val pairedPwr = createUiDevice(4L, DeviceType.BIKE_POWER, Protocol.ANT_PLUS, isConnected = true, lastSeen = "2026-11-06 07:00:00")

        every { mockDeviceRepo.getPairedExternalDevices() } returns listOf(pairedHrm, pairedPwr)
        isProActiveFlow.value = false

        val manager = SensorQuotaReconciliationManager(
            context = mockContext,
            devicesDBRepository = mockDeviceRepo,
            proFeatureManager = mockProFeatureManager,
            isTrackingProvider = { false }
        )

        manager.checkDowngradeReconciliation()
        assertNotNull(manager.keepExternalSensorDialogEvent.value)

        manager.dismissKeepExternalSensor()
        advanceUntilIdle()

        coVerify(exactly = 1) { mockDeviceRepo.reconcilePairedDevices(setOf(4L)) }
        assertNull("Event must be cleared after dismissal", manager.keepExternalSensorDialogEvent.value)
    }

    @Test
    fun testDetermineDefaultKeepDeviceIds_selectsSingleMostActiveExternalIgnoringInternal_TST_SET_084_9() {
        val manager = SensorQuotaReconciliationManager(
            context = mockContext,
            devicesDBRepository = mockDeviceRepo,
            proFeatureManager = mockProFeatureManager,
            isTrackingProvider = { false }
        )

        val pairedGps = createUiDevice(1L, DeviceType.SPEED_AND_LOCATION_GPS, isConnected = true)
        val pairedFused = createUiDevice(2L, DeviceType.ATT_FUSED, isConnected = true)
        val pairedHrm = createUiDevice(3L, DeviceType.HRM, isConnected = false, lastSeen = "2026-11-06 10:00:00")
        val pairedPwr = createUiDevice(4L, DeviceType.BIKE_POWER, isConnected = true, lastSeen = "2026-11-06 09:00:00")

        // Connected external BIKE_POWER (4L) wins; internal sensors never included
        assertEquals(setOf(4L), manager.determineDefaultKeepDeviceIds(listOf(pairedGps, pairedFused, pairedHrm, pairedPwr)))

        // Between disconnected externals, newer lastSeen HRM (3L) wins
        val disconnectedPwr = createUiDevice(4L, DeviceType.BIKE_POWER, isConnected = false, lastSeen = "2026-11-06 08:00:00")
        assertEquals(setOf(3L), manager.determineDefaultKeepDeviceIds(listOf(pairedGps, disconnectedPwr, pairedHrm)))

        // Internal-only list returns empty set
        assertEquals(emptySet<Long>(), manager.determineDefaultKeepDeviceIds(listOf(pairedGps, pairedFused)))
    }

    @Test
    fun testDetermineRecommendedUnpairDeviceId_externalOnlyAndLeastActiveFirst_TST_SET_084() {
        val manager = SensorQuotaReconciliationManager(
            context = mockContext,
            devicesDBRepository = mockDeviceRepo,
            proFeatureManager = mockProFeatureManager,
            isTrackingProvider = { false }
        )

        val pairedFused = createUiDevice(1L, DeviceType.ATT_FUSED, isConnected = false)
        val pairedBaro = createUiDevice(2L, DeviceType.ALTITUDE_FROM_PRESSURE, isConnected = false)
        val connectedHrm = createUiDevice(3L, DeviceType.HRM, isConnected = true, lastSeen = "2026-11-06 10:00:00")
        val disconnectedPwr = createUiDevice(4L, DeviceType.BIKE_POWER, isConnected = false, lastSeen = "2026-11-06 11:00:00")
        val olderCad = createUiDevice(5L, DeviceType.BIKE_CADENCE, isConnected = false, lastSeen = "2026-11-06 08:00:00")

        // Disconnected external preferred over connected external; Barometer/ATT_FUSED ignored
        assertEquals(4L, manager.determineRecommendedUnpairDeviceId(listOf(pairedFused, pairedBaro, connectedHrm, disconnectedPwr)))

        // Between disconnected externals, oldest lastSeen preferred
        assertEquals(5L, manager.determineRecommendedUnpairDeviceId(listOf(pairedFused, disconnectedPwr, olderCad)))

        // Internal-only list yields -1L (never recommends an internal smartphone sensor)
        assertEquals(-1L, manager.determineRecommendedUnpairDeviceId(listOf(pairedFused, pairedBaro)))
    }

    @Test
    fun testParseLastSeenTimestamp_underNonUtcTimezoneRanksUtcIsoStrictlyAboveOlderLegacyLocal_TST_DAT_044_3() {
        val originalLocale = java.util.Locale.getDefault()
        val originalTz = java.util.TimeZone.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.GERMANY)
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Europe/Berlin"))

            val manager = SensorQuotaReconciliationManager(
                context = mockContext,
                devicesDBRepository = mockDeviceRepo,
                proFeatureManager = mockProFeatureManager,
                isTrackingProvider = { false }
            )

            val olderMillis = java.time.Instant.parse("2026-07-15T12:00:00Z").toEpochMilli()
            val newerMillis = java.time.Instant.parse("2026-07-15T12:30:00Z").toEpochMilli()

            val legacyLocalOlder = java.text.DateFormat.getDateTimeInstance().format(java.util.Date(olderMillis))
            val utcIsoNewer = com.atrainingtracker.banalservice.database.LastActiveDateFormatter.formatEpochMillis(newerMillis)
            assertEquals("2026-07-15T12:30:00Z", utcIsoNewer)

            val parsedOlder = manager.parseLastSeenTimestamp(legacyLocalOlder)
            val parsedNewer = manager.parseLastSeenTimestamp(utcIsoNewer)

            assertEquals(olderMillis, parsedOlder)
            assertEquals(newerMillis, parsedNewer)
            assertTrue(
                "UTC 'Z' timestamp (12:30Z = 14:30 CEST) must strictly outrank older legacy local timestamp (14:00 CEST)",
                parsedNewer > parsedOlder
            )

            val pairedFused = createUiDevice(1L, DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED)
            val olderLegacyHrm = createUiDevice(2L, DeviceType.HRM, isConnected = false, lastSeen = legacyLocalOlder)
            val newerUtcPower = createUiDevice(3L, DeviceType.BIKE_POWER, isConnected = false, lastSeen = utcIsoNewer)

            // Only the newer external sensor (3L) is selected to keep; older external (2L) is recommended to unpair
            assertEquals(setOf(3L), manager.determineDefaultKeepDeviceIds(listOf(pairedFused, olderLegacyHrm, newerUtcPower)))
            assertEquals(2L, manager.determineRecommendedUnpairDeviceId(listOf(pairedFused, olderLegacyHrm, newerUtcPower)))
        } finally {
            java.util.Locale.setDefault(originalLocale)
            java.util.TimeZone.setDefault(originalTz)
        }
    }
}
