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

package com.atrainingtracker.banalservice.ui.devices.devicelist

import android.app.Application
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceUiData
import com.atrainingtracker.trainingtracker.monetization.ProFeatureManager
import com.atrainingtracker.trainingtracker.monetization.SensorQuotaReconciliationManager
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/**
 * Unit and contract tests for external-only Free Core quota interception, pre-swap reconciliation
 * ordering, and downgrade reconciliation (TST-SET-083, TST-SET-084, ATT-9931).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DeviceListViewModelQuotaTest {

    private val testDispatcher = StandardTestDispatcher()

    private val mockApplication = mockk<Application>(relaxed = true)
    private val mockDeviceRepo = mockk<DeviceDataRepository>(relaxed = true)
    private val mockBanalRepo = mockk<BANALServiceRepository>(relaxed = true)
    private val mockSettingsDataStore = mockk<SettingsDataStore>(relaxed = true)
    private val mockProFeatureManager = mockk<ProFeatureManager>(relaxed = true)
    private val mockGarageLeagueDetector = mockk<com.atrainingtracker.trainingtracker.monetization.GarageLeagueDetector>(relaxed = true)

    private val allDevicesFlow = MutableStateFlow<List<DeviceUiData>>(emptyList())
    private val newlyFoundIdsFlow = MutableStateFlow<List<Long>>(emptyList())
    private val activeTelemetryFlow = MutableStateFlow<List<com.atrainingtracker.trainingtracker.repositories.DeviceTelemetry>>(emptyList())

    @Before
    fun setUp() {
        SettingsDataStore.setInstanceForTesting(mockSettingsDataStore)
        ProFeatureManager.setInstanceForTesting(mockProFeatureManager)
        SensorQuotaReconciliationManager.setInstanceForTesting(null)
        Dispatchers.setMain(testDispatcher)
        mockkObject(DeviceDataRepository.Companion)
        mockkObject(BANALServiceRepository.Companion)
        mockkObject(ProFeatureManager.Companion)

        every { DeviceDataRepository.getInstance(any()) } returns mockDeviceRepo
        every { BANALServiceRepository.getInstance(any()) } returns mockBanalRepo
        every { ProFeatureManager.getInstance(any()) } returns mockProFeatureManager

        every { mockDeviceRepo.allDevices } returns allDevicesFlow
        every { mockBanalRepo.newlyFoundDevicesIds } returns newlyFoundIdsFlow
        every { mockBanalRepo.allActiveDevicesTelemetry } returns activeTelemetryFlow
        every { mockSettingsDataStore.isHrZonesConfigured } returns flowOf(true)
        every { mockSettingsDataStore.isPwrZonesConfigured } returns flowOf(true)
        every { mockProFeatureManager.isProActive } returns MutableStateFlow(false)
        every { mockProFeatureManager.hydratedEffectiveTier } returns MutableStateFlow(SupporterTier.FREE)
        coEvery { mockProFeatureManager.awaitHydratedIsProActive() } returns false
        every { mockDeviceRepo.getPairedExternalDevices() } returns emptyList()
        coEvery { mockGarageLeagueDetector.evaluateNudge() } returns null
    }

    @After
    fun tearDown() {
        try {
            SettingsDataStore.setInstanceForTesting(null)
            ProFeatureManager.setInstanceForTesting(null)
            SensorQuotaReconciliationManager.setInstanceForTesting(null)
        } finally {
            Dispatchers.resetMain()
            unmockkAll()
        }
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
        isPaired: Boolean = false,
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

    private fun createViewModel(isTracking: Boolean = false): DeviceListViewModel = DeviceListViewModel(
        application = mockApplication,
        settingsDataStore = mockSettingsDataStore,
        devicesDBRepository = mockDeviceRepo,
        banalServiceRepository = mockBanalRepo,
        proFeatureManager = mockProFeatureManager,
        garageLeagueDetector = mockGarageLeagueDetector,
        isTrackingProvider = { isTracking },
        reconciliationManager = SensorQuotaReconciliationManager(
            context = mockApplication,
            devicesDBRepository = mockDeviceRepo,
            proFeatureManager = mockProFeatureManager,
            isTrackingProvider = { isTracking },
            coroutineScope = CoroutineScope(SupervisorJob() + testDispatcher),
            ioDispatcher = testDispatcher
        )
    )

    @Test
    fun testInternalSmartphoneSensorsAndFirstExternalSensor_pairFreelyWithoutDialog_TST_SET_083() = runTest(testDispatcher) {
        val candidateAttFused = createUiDevice(1L, DeviceType.ATT_FUSED, Protocol.SMARTPHONE, isPaired = false)
        val candidateCombo = createUiDevice(2L, DeviceType.BIKE_SPEED_AND_CADENCE, Protocol.ANT_PLUS, isPaired = false)

        every { mockDeviceRepo.getDeviceSnapshotById(1L) } returns candidateAttFused
        every { mockDeviceRepo.getDeviceSnapshotById(2L) } returns candidateCombo
        every { mockDeviceRepo.getPairedExternalDevices() } returns emptyList()
        every { mockProFeatureManager.isDevicePairingAllowed(0) } returns true

        val viewModel = createViewModel()

        // Toggling internal smartphone sensor succeeds without quota interception
        viewModel.onPairedChanged(1L, true)
        advanceUntilIdle()
        assertNull(viewModel.swapOrUpgradeDialogEvent.value)
        coVerify(exactly = 1) { mockDeviceRepo.updateDevice(match { it.id == 1L && it.isPaired }) }

        // Pairing 1st external combo sensor succeeds even when multiple internal sensors are paired
        viewModel.onPairedChanged(2L, true)
        advanceUntilIdle()
        assertNull(viewModel.swapOrUpgradeDialogEvent.value)
        coVerify(exactly = 1) { mockDeviceRepo.updateDevice(match { it.id == 2L && it.isPaired }) }
    }

    @Test
    fun testInternalSensorToggle_neverIntercepted_evenWhenExternalQuotaFull_TST_SET_084() = runTest(testDispatcher) {
        val pairedHrm = createUiDevice(10L, DeviceType.HRM, Protocol.BLUETOOTH_LE, isPaired = true)
        val candidateBaro = createUiDevice(2L, DeviceType.ALTITUDE_FROM_PRESSURE, Protocol.SMARTPHONE, isPaired = false)

        every { mockDeviceRepo.getDeviceSnapshotById(2L) } returns candidateBaro
        every { mockDeviceRepo.getPairedExternalDevices() } returns listOf(pairedHrm)
        every { mockProFeatureManager.isDevicePairingAllowed(1) } returns false

        val viewModel = createViewModel()
        viewModel.onPairedChanged(2L, true)
        advanceUntilIdle()

        assertNull("Internal smartphone sensor must NEVER trigger SwapOrUpgradeDialog", viewModel.swapOrUpgradeDialogEvent.value)
        coVerify(exactly = 1) { mockDeviceRepo.updateDevice(match { it.id == 2L && it.isPaired }) }
    }

    @Test
    fun testQuotaInterception_emitsSwapOrUpgradeDialogEvent_onSecondExternalSensorEvenIndoors_TST_SET_084() = runTest(testDispatcher) {
        // 0 internal sensors (indoor cyclist) + 1 external HRM -> 2nd external Power triggers SwapOrUpgradeDialog
        val pairedHrm = createUiDevice(3L, DeviceType.HRM, Protocol.BLUETOOTH_LE, isPaired = true)
        val candidatePower = createUiDevice(4L, DeviceType.BIKE_POWER, Protocol.ANT_PLUS, isPaired = false)

        every { mockDeviceRepo.getDeviceSnapshotById(4L) } returns candidatePower
        every { mockDeviceRepo.getPairedExternalDevices() } returns listOf(pairedHrm)
        every { mockProFeatureManager.isDevicePairingAllowed(1) } returns false

        val viewModel = createViewModel()

        viewModel.onPairedChanged(4L, true)
        advanceUntilIdle()

        coVerify(exactly = 0) { mockDeviceRepo.updateDevice(match { it.id == 4L && it.isPaired }) }

        val event = viewModel.swapOrUpgradeDialogEvent.value
        assertNotNull("SwapOrUpgradeDialogEvent must be emitted on 2nd external sensor", event)
        assertEquals(4L, event?.candidateDevice?.id)
        assertEquals(listOf(3L), event?.currentlyPairedDevices?.map { it.id })
        assertEquals(3L, event?.recommendedUnpairDeviceId)
    }

    @Test
    fun testExecuteSwapAndPair_invokesRepositorySwap_andClearsDialogEvent_TST_SET_084() = runTest(testDispatcher) {
        val pairedHrm = createUiDevice(2L, DeviceType.HRM, Protocol.BLUETOOTH_LE, isPaired = true)
        val candidate = createUiDevice(3L, DeviceType.BIKE_POWER, Protocol.ANT_PLUS, isPaired = false)
        every { mockDeviceRepo.getDeviceSnapshotById(3L) } returns candidate
        every { mockDeviceRepo.getPairedExternalDevices() } returns listOf(pairedHrm)

        val viewModel = createViewModel()

        viewModel.executeSwapAndPair(unpairDeviceId = 2L, candidateDeviceId = 3L)
        advanceUntilIdle()

        coVerify(exactly = 0) { mockDeviceRepo.reconcilePairedDevices(any()) }
        coVerify(exactly = 1) { mockDeviceRepo.swapPairedDevice(2L, 3L) }
        assertNull("Event must be cleared after swap", viewModel.swapOrUpgradeDialogEvent.value)
    }

    @Test
    fun testDismissSwapOrUpgradeDialog_clearsEvent() = runTest(testDispatcher) {
        val viewModel = createViewModel()
        viewModel.dismissSwapOrUpgradeDialog()
        assertNull(viewModel.swapOrUpgradeDialogEvent.value)
    }

    @Test
    fun testProUser_bypassesQuotaInterception() = runTest(testDispatcher) {
        val pairedHrm = createUiDevice(3L, DeviceType.HRM, Protocol.BLUETOOTH_LE, isPaired = true)
        val candidate = createUiDevice(4L, DeviceType.BIKE_POWER, Protocol.ANT_PLUS, isPaired = false)

        every { mockDeviceRepo.getDeviceSnapshotById(4L) } returns candidate
        every { mockDeviceRepo.getPairedExternalDevices() } returns listOf(pairedHrm)
        every { mockProFeatureManager.isDevicePairingAllowed(1) } returns true

        val viewModel = createViewModel()

        viewModel.onPairedChanged(4L, true)
        advanceUntilIdle()

        assertNull("Dialog must not be shown for Pro user", viewModel.swapOrUpgradeDialogEvent.value)
        coVerify(exactly = 1) { mockDeviceRepo.updateDevice(match { it.id == 4L && it.isPaired }) }
    }

    @Test
    fun testDowngradeDetection_triggersReconciliationWithSingleExternalDefault_TST_SET_084_9() = runTest(testDispatcher) {
        val pairedHrm = createUiDevice(3L, DeviceType.HRM, Protocol.BLUETOOTH_LE, isPaired = true, isConnected = true)
        val pairedPower = createUiDevice(4L, DeviceType.BIKE_POWER, Protocol.ANT_PLUS, isPaired = true, isConnected = false)

        every { mockDeviceRepo.getPairedExternalDevices() } returns listOf(pairedHrm, pairedPower)
        every { mockProFeatureManager.isProActive } returns MutableStateFlow(false)

        val viewModel = createViewModel(isTracking = false)
        viewModel.checkDowngradeReconciliation()
        advanceUntilIdle()

        val event = viewModel.keepExternalSensorDialogEvent.value
        assertNotNull("Reconciliation dialog must be triggered when paired external > 1 on Free tier", event)
        assertEquals(listOf(3L, 4L), event?.currentlyPairedDevices?.map { it.id })
        assertEquals(setOf(3L), event?.defaultKeepDeviceIds)
    }

    @Test
    fun testDowngradeDetection_doesNotTrigger_whenActiveTracking_TST_SET_084_9() = runTest(testDispatcher) {
        val pairedHrm = createUiDevice(3L, DeviceType.HRM, Protocol.BLUETOOTH_LE, isPaired = true)
        val pairedPower = createUiDevice(4L, DeviceType.BIKE_POWER, Protocol.ANT_PLUS, isPaired = true)

        every { mockDeviceRepo.getPairedExternalDevices() } returns listOf(pairedHrm, pairedPower)
        every { mockProFeatureManager.isProActive } returns MutableStateFlow(false)

        val viewModel = createViewModel(isTracking = true)
        viewModel.checkDowngradeReconciliation()
        advanceUntilIdle()

        assertNull("Reconciliation dialog must NOT trigger during active workout recording", viewModel.keepExternalSensorDialogEvent.value)
    }

    @Test
    fun testConfirmKeepExternalSensor_invokesRepositoryReconcile_andClearsEvent_TST_SET_084_9() = runTest(testDispatcher) {
        val pairedHrm = createUiDevice(3L, DeviceType.HRM, Protocol.BLUETOOTH_LE, isPaired = true)
        val pairedPower = createUiDevice(4L, DeviceType.BIKE_POWER, Protocol.ANT_PLUS, isPaired = true)

        every { mockDeviceRepo.getPairedExternalDevices() } returns listOf(pairedHrm, pairedPower)
        every { mockProFeatureManager.isProActive } returns MutableStateFlow(false)

        val viewModel = createViewModel(isTracking = false)
        viewModel.checkDowngradeReconciliation()
        advanceUntilIdle()
        assertNotNull(viewModel.keepExternalSensorDialogEvent.value)

        viewModel.confirmKeepExternalSensor(setOf(4L))
        advanceUntilIdle()

        coVerify(exactly = 1) { mockDeviceRepo.reconcilePairedDevices(setOf(4L)) }
        assertNull("Event must be cleared after confirmation", viewModel.keepExternalSensorDialogEvent.value)
    }

    @Test
    fun testDismissKeepExternalSensor_appliesSingleDefault_andClearsEvent_TST_SET_084_9() = runTest(testDispatcher) {
        val pairedHrm = createUiDevice(3L, DeviceType.HRM, Protocol.BLUETOOTH_LE, isPaired = true, isConnected = true)
        val pairedPower = createUiDevice(4L, DeviceType.BIKE_POWER, Protocol.ANT_PLUS, isPaired = true, isConnected = false)

        every { mockDeviceRepo.getPairedExternalDevices() } returns listOf(pairedHrm, pairedPower)
        every { mockProFeatureManager.isProActive } returns MutableStateFlow(false)

        val viewModel = createViewModel(isTracking = false)
        viewModel.checkDowngradeReconciliation()
        advanceUntilIdle()
        assertNotNull(viewModel.keepExternalSensorDialogEvent.value)

        viewModel.dismissKeepExternalSensor()
        advanceUntilIdle()

        coVerify(exactly = 1) { mockDeviceRepo.reconcilePairedDevices(setOf(3L)) }
        assertNull("Event must be cleared after dismissal", viewModel.keepExternalSensorDialogEvent.value)
    }

    @Test
    fun testMultiSensorSwap_reconcilesExcessExternalStrictlyBeforeSwap_coVerifyOrder_TST_SET_084() = runTest(testDispatcher) {
        val pairedHrm = createUiDevice(3L, DeviceType.HRM, Protocol.BLUETOOTH_LE, isPaired = true)
        val pairedCadence = createUiDevice(4L, DeviceType.BIKE_CADENCE, Protocol.ANT_PLUS, isPaired = true)
        val candidatePower = createUiDevice(5L, DeviceType.BIKE_POWER, Protocol.ANT_PLUS, isPaired = false)

        every { mockDeviceRepo.getDeviceSnapshotById(5L) } returns candidatePower
        every { mockDeviceRepo.getPairedExternalDevices() } returns listOf(pairedHrm, pairedCadence)
        every { mockProFeatureManager.isProActive } returns MutableStateFlow(false)

        val viewModel = createViewModel(isTracking = false)

        // Swapping HRM (3L) with Power (5L) while excess external Cadence (4L) is also paired
        viewModel.executeSwapAndPair(unpairDeviceId = 3L, candidateDeviceId = 5L)
        advanceUntilIdle()

        // CRITICAL ordering invariant (Gate 3 ATT-9988): excess external sensors MUST be pruned BEFORE swap
        coVerifyOrder {
            mockDeviceRepo.reconcilePairedDevices(setOf(3L, 5L))
            mockDeviceRepo.swapPairedDevice(3L, 5L)
        }
        assertNull(viewModel.swapOrUpgradeDialogEvent.value)
    }
}
