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
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
 * Unit and contract tests for Free-tier quota interception and 1-tap swap flow (TST-SET-083, TST-SET-084).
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

    @Test
    fun testQuotaInterception_emitsSwapOrUpgradeDialogEvent_whenFreeQuotaReached() = runTest(testDispatcher) {
        val pairedGps = createUiDevice(1L, DeviceType.SPEED_AND_LOCATION_GPS, isPaired = true)
        val pairedBaro = createUiDevice(2L, DeviceType.ALTITUDE_FROM_PRESSURE, isPaired = true)
        val candidateSensor = createUiDevice(3L, DeviceType.HRM, isPaired = false)

        coEvery { mockDeviceRepo.getDeviceSnapshotById(3L) } returns candidateSensor
        coEvery { mockDeviceRepo.getPairedDevices() } returns listOf(pairedGps, pairedBaro)
        every { mockProFeatureManager.isDevicePairingAllowed(2) } returns false

        val viewModel = DeviceListViewModel(
            application = mockApplication,
            settingsDataStore = mockSettingsDataStore,
            devicesDBRepository = mockDeviceRepo,
            banalServiceRepository = mockBanalRepo,
            proFeatureManager = mockProFeatureManager,
            garageLeagueDetector = mockGarageLeagueDetector
        )

        // Attempt to pair candidate device 3
        viewModel.onPairedChanged(3L, true)
        advanceUntilIdle()

        // Verify updateDevice was NOT called for candidate
        coVerify(exactly = 0) { mockDeviceRepo.updateDevice(match { it.id == 3L && it.isPaired }) }

        // Verify SwapOrUpgradeDialogEvent was emitted
        val event = viewModel.swapOrUpgradeDialogEvent.value
        assertNotNull("SwapOrUpgradeDialogEvent must be emitted", event)
        assertEquals(3L, event?.candidateDevice?.id)
        assertEquals(2, event?.currentlyPairedDevices?.size)
        // Barometer is recommended to unpair first (outdoor default)
        assertEquals(2L, event?.recommendedUnpairDeviceId)
    }

    @Test
    fun testExecuteSwapAndPair_invokesRepositorySwap_andClearsDialogEvent() = runTest(testDispatcher) {
        val candidate = createUiDevice(3L, DeviceType.HRM, isPaired = false)
        coEvery { mockDeviceRepo.getDeviceSnapshotById(3L) } returns candidate

        val viewModel = DeviceListViewModel(
            application = mockApplication,
            settingsDataStore = mockSettingsDataStore,
            devicesDBRepository = mockDeviceRepo,
            banalServiceRepository = mockBanalRepo,
            proFeatureManager = mockProFeatureManager,
            garageLeagueDetector = mockGarageLeagueDetector
        )

        viewModel.executeSwapAndPair(unpairDeviceId = 2L, candidateDeviceId = 3L)
        advanceUntilIdle()

        coVerify(exactly = 1) { mockDeviceRepo.swapPairedDevice(2L, 3L) }
        assertNull("Event must be cleared after swap", viewModel.swapOrUpgradeDialogEvent.value)
    }

    @Test
    fun testDismissSwapOrUpgradeDialog_clearsEvent() = runTest(testDispatcher) {
        val viewModel = DeviceListViewModel(
            application = mockApplication,
            settingsDataStore = mockSettingsDataStore,
            devicesDBRepository = mockDeviceRepo,
            banalServiceRepository = mockBanalRepo,
            proFeatureManager = mockProFeatureManager,
            garageLeagueDetector = mockGarageLeagueDetector
        )

        viewModel.dismissSwapOrUpgradeDialog()
        assertNull(viewModel.swapOrUpgradeDialogEvent.value)
    }

    @Test
    fun testProUser_bypassesQuotaInterception() = runTest(testDispatcher) {
        val pairedGps = createUiDevice(1L, DeviceType.SPEED_AND_LOCATION_GPS, isPaired = true)
        val pairedBaro = createUiDevice(2L, DeviceType.ALTITUDE_FROM_PRESSURE, isPaired = true)
        val candidate = createUiDevice(3L, DeviceType.HRM, isPaired = false)

        coEvery { mockDeviceRepo.getDeviceSnapshotById(3L) } returns candidate
        coEvery { mockDeviceRepo.getPairedDevices() } returns listOf(pairedGps, pairedBaro)
        // Pro user allows pairing beyond 2 devices
        every { mockProFeatureManager.isDevicePairingAllowed(2) } returns true

        val viewModel = DeviceListViewModel(
            application = mockApplication,
            settingsDataStore = mockSettingsDataStore,
            devicesDBRepository = mockDeviceRepo,
            banalServiceRepository = mockBanalRepo,
            proFeatureManager = mockProFeatureManager,
            garageLeagueDetector = mockGarageLeagueDetector
        )

        viewModel.onPairedChanged(3L, true)
        advanceUntilIdle()

        // Dialog must NOT be shown
        assertNull("Dialog must not be shown for Pro user", viewModel.swapOrUpgradeDialogEvent.value)
        // Update device must be called
        coVerify(exactly = 1) { mockDeviceRepo.updateDevice(match { it.id == 3L && it.isPaired }) }
    }

    @Test
    fun testDowngradeDetection_triggersReconciliationWithDefaults() = runTest(testDispatcher) {
        val pairedGps = createUiDevice(1L, DeviceType.SPEED_AND_LOCATION_GPS, isPaired = true)
        val pairedBaro = createUiDevice(2L, DeviceType.ALTITUDE_FROM_PRESSURE, isPaired = true)
        val pairedHrm = createUiDevice(3L, DeviceType.HRM, isPaired = true)
        val pairedPower = createUiDevice(4L, DeviceType.BIKE_POWER, isPaired = true)

        coEvery { mockDeviceRepo.getPairedDevices() } returns listOf(pairedGps, pairedBaro, pairedHrm, pairedPower)
        every { mockProFeatureManager.isProActive } returns MutableStateFlow(false)

        val viewModel = DeviceListViewModel(
            application = mockApplication,
            settingsDataStore = mockSettingsDataStore,
            devicesDBRepository = mockDeviceRepo,
            banalServiceRepository = mockBanalRepo,
            proFeatureManager = mockProFeatureManager,
            garageLeagueDetector = mockGarageLeagueDetector,
            isTrackingProvider = { false }
        )

        viewModel.checkDowngradeReconciliation()
        advanceUntilIdle()

        val event = viewModel.keepTwoSensorsDialogEvent.value
        assertNotNull("Reconciliation dialog must be triggered when paired > 2 on Free tier", event)
        assertEquals(4, event?.currentlyPairedDevices?.size)
        // Defaults must be GPS (Slot 1) + HRM (Slot 2, remote sensor)
        assertEquals(setOf(1L, 3L), event?.defaultKeepDeviceIds)
    }

    @Test
    fun testDowngradeDetection_doesNotTrigger_whenActiveTracking() = runTest(testDispatcher) {
        val pairedGps = createUiDevice(1L, DeviceType.SPEED_AND_LOCATION_GPS, isPaired = true)
        val pairedBaro = createUiDevice(2L, DeviceType.ALTITUDE_FROM_PRESSURE, isPaired = true)
        val pairedHrm = createUiDevice(3L, DeviceType.HRM, isPaired = true)

        coEvery { mockDeviceRepo.getPairedDevices() } returns listOf(pairedGps, pairedBaro, pairedHrm)
        every { mockProFeatureManager.isProActive } returns MutableStateFlow(false)

        val viewModel = DeviceListViewModel(
            application = mockApplication,
            settingsDataStore = mockSettingsDataStore,
            devicesDBRepository = mockDeviceRepo,
            banalServiceRepository = mockBanalRepo,
            proFeatureManager = mockProFeatureManager,
            garageLeagueDetector = mockGarageLeagueDetector,
            isTrackingProvider = { true }
        )

        viewModel.checkDowngradeReconciliation()
        advanceUntilIdle()

        assertNull("Reconciliation dialog must NOT trigger during active workout recording", viewModel.keepTwoSensorsDialogEvent.value)
    }

    @Test
    fun testConfirmKeepTwoSensors_invokesRepositoryReconcile_andClearsEvent() = runTest(testDispatcher) {
        val pairedGps = createUiDevice(1L, DeviceType.SPEED_AND_LOCATION_GPS, isPaired = true)
        val pairedBaro = createUiDevice(2L, DeviceType.ALTITUDE_FROM_PRESSURE, isPaired = true)
        val pairedHrm = createUiDevice(3L, DeviceType.HRM, isPaired = true)

        coEvery { mockDeviceRepo.getPairedDevices() } returns listOf(pairedGps, pairedBaro, pairedHrm)
        every { mockProFeatureManager.isProActive } returns MutableStateFlow(false)

        val viewModel = DeviceListViewModel(
            application = mockApplication,
            settingsDataStore = mockSettingsDataStore,
            devicesDBRepository = mockDeviceRepo,
            banalServiceRepository = mockBanalRepo,
            proFeatureManager = mockProFeatureManager,
            garageLeagueDetector = mockGarageLeagueDetector,
            isTrackingProvider = { false }
        )

        viewModel.checkDowngradeReconciliation()
        advanceUntilIdle()
        assertNotNull(viewModel.keepTwoSensorsDialogEvent.value)

        viewModel.confirmKeepTwoSensors(setOf(1L, 3L))
        advanceUntilIdle()

        coVerify(exactly = 1) { mockDeviceRepo.reconcilePairedDevices(setOf(1L, 3L)) }
        assertNull("Event must be cleared after confirmation", viewModel.keepTwoSensorsDialogEvent.value)
    }

    @Test
    fun testDismissKeepTwoSensors_appliesDefaults_andClearsEvent() = runTest(testDispatcher) {
        val pairedGps = createUiDevice(1L, DeviceType.SPEED_AND_LOCATION_GPS, isPaired = true)
        val pairedBaro = createUiDevice(2L, DeviceType.ALTITUDE_FROM_PRESSURE, isPaired = true)
        val pairedHrm = createUiDevice(3L, DeviceType.HRM, isPaired = true)

        coEvery { mockDeviceRepo.getPairedDevices() } returns listOf(pairedGps, pairedBaro, pairedHrm)
        every { mockProFeatureManager.isProActive } returns MutableStateFlow(false)

        val viewModel = DeviceListViewModel(
            application = mockApplication,
            settingsDataStore = mockSettingsDataStore,
            devicesDBRepository = mockDeviceRepo,
            banalServiceRepository = mockBanalRepo,
            proFeatureManager = mockProFeatureManager,
            garageLeagueDetector = mockGarageLeagueDetector,
            isTrackingProvider = { false }
        )

        viewModel.checkDowngradeReconciliation()
        advanceUntilIdle()
        assertNotNull(viewModel.keepTwoSensorsDialogEvent.value)

        // Dismissal must apply the default keep IDs (1L and 3L) to prevent Free quota bypass
        viewModel.dismissKeepTwoSensors()
        advanceUntilIdle()

        coVerify(exactly = 1) { mockDeviceRepo.reconcilePairedDevices(setOf(1L, 3L)) }
        assertNull("Event must be cleared after dismissal", viewModel.keepTwoSensorsDialogEvent.value)
    }

    @Test
    fun testDetermineRecommendedUnpairDeviceId_delegatesCorrectly() {
        val viewModel = DeviceListViewModel(
            application = mockApplication,
            settingsDataStore = mockSettingsDataStore,
            devicesDBRepository = mockDeviceRepo,
            banalServiceRepository = mockBanalRepo,
            proFeatureManager = mockProFeatureManager,
            garageLeagueDetector = mockGarageLeagueDetector,
            isTrackingProvider = { false }
        )

        val pairedGps = createUiDevice(1L, DeviceType.SPEED_AND_LOCATION_GPS, isPaired = true)
        val pairedFused = createUiDevice(2L, DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED, isPaired = true)
        val pairedBaro = createUiDevice(3L, DeviceType.ALTITUDE_FROM_PRESSURE, isPaired = true)
        val pairedHrm = createUiDevice(4L, DeviceType.HRM, isPaired = true)

        // 1. Recommends Barometer if present
        assertEquals(3L, viewModel.determineRecommendedUnpairDeviceId(listOf(pairedGps, pairedFused, pairedBaro, pairedHrm)))

        // 2. Recommends GPS when both Fused and GPS are present without Barometer
        assertEquals(1L, viewModel.determineRecommendedUnpairDeviceId(listOf(pairedGps, pairedFused, pairedHrm)))

        // 3. Recommends remote sensor (HRM) over Google Fused (ATT-5657)
        assertEquals(4L, viewModel.determineRecommendedUnpairDeviceId(listOf(pairedFused, pairedHrm)))

        // 4. Recommends remote sensor (HRM) over sole GPS (ATT-5657)
        assertEquals(4L, viewModel.determineRecommendedUnpairDeviceId(listOf(pairedGps, pairedHrm)))
    }

    @Test
    fun testDetermineDefaultKeepDeviceIds_preselectsFusedAndActiveRemote() {
        val viewModel = DeviceListViewModel(
            application = mockApplication,
            settingsDataStore = mockSettingsDataStore,
            devicesDBRepository = mockDeviceRepo,
            banalServiceRepository = mockBanalRepo,
            proFeatureManager = mockProFeatureManager,
            garageLeagueDetector = mockGarageLeagueDetector,
            isTrackingProvider = { false }
        )

        val pairedGps = createUiDevice(1L, DeviceType.SPEED_AND_LOCATION_GPS, isPaired = true)
        val pairedFused = createUiDevice(2L, DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED, isPaired = true)
        val pairedHrm = createUiDevice(3L, DeviceType.HRM, isPaired = true, isConnected = true)
        val pairedPwr = createUiDevice(4L, DeviceType.BIKE_POWER, isPaired = true, isConnected = false)

        val keepIds = viewModel.determineDefaultKeepDeviceIds(listOf(pairedGps, pairedFused, pairedHrm, pairedPwr))
        assertEquals(setOf(2L, 3L), keepIds)
    }

    @Test
    fun testMultiSensorSwap_hardensExcessSensorsToStrictlyTwo() = runTest(testDispatcher) {
        val pairedGps = createUiDevice(1L, DeviceType.SPEED_AND_LOCATION_GPS, isPaired = true)
        val pairedBaro = createUiDevice(2L, DeviceType.ALTITUDE_FROM_PRESSURE, isPaired = true)
        val pairedHrm = createUiDevice(3L, DeviceType.HRM, isPaired = true)
        val candidatePower = createUiDevice(4L, DeviceType.BIKE_POWER, isPaired = false)

        coEvery { mockDeviceRepo.getDeviceSnapshotById(4L) } returns candidatePower
        coEvery { mockDeviceRepo.getPairedDevices() } returns listOf(pairedGps, pairedBaro, pairedHrm)
        every { mockProFeatureManager.isProActive } returns MutableStateFlow(false)

        val viewModel = DeviceListViewModel(
            application = mockApplication,
            settingsDataStore = mockSettingsDataStore,
            devicesDBRepository = mockDeviceRepo,
            banalServiceRepository = mockBanalRepo,
            proFeatureManager = mockProFeatureManager,
            garageLeagueDetector = mockGarageLeagueDetector,
            isTrackingProvider = { false }
        )

        // Swapping device 2 (Baro) with 4 (Power) when 3 devices were previously paired
        viewModel.executeSwapAndPair(unpairDeviceId = 2L, candidateDeviceId = 4L)
        advanceUntilIdle()

        coVerify(exactly = 1) { mockDeviceRepo.swapPairedDevice(2L, 4L) }
        // Hardening must reconcile so that candidate 4L plus at most 1 retained device are kept
        coVerify(exactly = 1) { mockDeviceRepo.reconcilePairedDevices(match { it.contains(4L) && it.size <= 2 }) }
        assertNull(viewModel.swapOrUpgradeDialogEvent.value)
    }
}
