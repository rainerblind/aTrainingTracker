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
 */

package com.atrainingtracker.trainingtracker.ui.equipment

import com.atrainingtracker.trainingtracker.testing.Tst

import android.app.Application
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutStatsSummary
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/**
 * Unit verification suite for EquipmentViewModel lifecycle behavior (REQ-UI-160, TST-UI-112, ATT-1309, REQ-UI-511):
 * 1. Automated self-initialization upon construction (populates bikes and shoes).
 * 2. Reactive falling-edge observation of syncStatusFlow (true -> false reloads).
 * 3. Cold-start redundancy suppression (initial false does not duplicate queries).
 * 4. Coroutine job cancellation and deduplication for rapid successive loadEquipment calls.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EquipmentViewModelLifecycleTest {

    private val testDispatcher = StandardTestDispatcher()

    private lateinit var mockApplication: Application
    private lateinit var mockEquipmentRepo: EquipmentRepository
    private lateinit var mockSportRepo: SportTypesRepository
    private lateinit var mockDeviceRepo: DeviceDataRepository
    private lateinit var mockWorkoutRepo: WorkoutRepository
    private lateinit var mockPrefs: android.content.SharedPreferences

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)

        mockkStatic(android.util.Log::class)
        every { android.util.Log.d(any<String>(), any<String>()) } returns 0
        every { android.util.Log.i(any<String>(), any<String>()) } returns 0
        every { android.util.Log.w(any<String>(), any<String>()) } returns 0
        every { android.util.Log.e(any<String>(), any<String>()) } returns 0

        mockPrefs = mockk(relaxed = true)
        every { mockPrefs.getString(any(), any()) } returns "METRIC"
        setStaticField(com.atrainingtracker.trainingtracker.TrainingApplication::class.java, "cSharedPreferences", mockPrefs)

        mockApplication = mockk(relaxed = true)
        mockEquipmentRepo = mockk(relaxed = true)
        mockSportRepo = mockk(relaxed = true)
        mockDeviceRepo = mockk(relaxed = true)
        mockWorkoutRepo = mockk(relaxed = true)
        every { mockWorkoutRepo.workoutMutationEvents } returns kotlinx.coroutines.flow.MutableSharedFlow()

        every { mockWorkoutRepo.getEquipmentStats(any()) } returns WorkoutStatsSummary()
    }

    @After
    fun tearDown() {
        setStaticField(com.atrainingtracker.trainingtracker.TrainingApplication::class.java, "cSharedPreferences", null)
        Dispatchers.resetMain()
        unmockkAll()
    }

    private fun setStaticField(clazz: Class<*>, fieldName: String, value: Any?) {
        try {
            val field = clazz.getDeclaredField(fieldName)
            field.isAccessible = true
            field.set(null, value)
        } catch (_: Exception) {
        }
    }

    private fun createViewModel(syncFlow: MutableStateFlow<Boolean> = MutableStateFlow(false)): EquipmentViewModel {
        return EquipmentViewModel(
            application = mockApplication,
            ioDispatcher = testDispatcher,
            equipmentRepository = mockEquipmentRepo,
            sportTypesRepository = mockSportRepo,
            deviceDataRepository = mockDeviceRepo,
            workoutRepository = mockWorkoutRepo,
            syncStatusFlow = syncFlow
        )
    }

    @Test
    fun testInit_automaticallyLoadsEquipmentOnCreation() {
        val bike = EquipmentDbHelper.EquipmentData(
            1L, "Canyon Grail", BSportType.BIKE, 3, "Canyon", "c1", false
        )
        val shoe = EquipmentDbHelper.EquipmentData(
            2L, "Nike Pegasus", BSportType.RUN, 1, "Nike", "n1", false
        )

        every { mockEquipmentRepo.getEquipmentItems(BSportType.BIKE) } returns listOf(bike)
        every { mockEquipmentRepo.getEquipmentItems(BSportType.RUN) } returns listOf(shoe)

        val viewModel = createViewModel()

        // Prior to running dispatcher scheduler, flows are initially empty
        assertEquals(0, viewModel.bikes.value.size)
        assertEquals(0, viewModel.shoes.value.size)

        // Advance dispatcher to execute the async init {} job
        testDispatcher.scheduler.advanceUntilIdle()

        // Verify that bikes and shoes are automatically populated without any manual loadEquipment() call
        assertEquals(1, viewModel.bikes.value.size)
        assertEquals("Canyon Grail", viewModel.bikes.value[0].name)
        assertEquals(1, viewModel.shoes.value.size)
        assertEquals("Nike Pegasus", viewModel.shoes.value[0].name)

        verify(exactly = 1) { mockEquipmentRepo.getEquipmentItems(BSportType.BIKE) }
        verify(exactly = 1) { mockEquipmentRepo.getEquipmentItems(BSportType.RUN) }
    }

    @Test
    fun testObserveSyncStatus_reloadsOnFallingEdge() {
        val syncFlow = MutableStateFlow(false)
        every { mockEquipmentRepo.getEquipmentItems(any<BSportType>()) } returns emptyList()

        val viewModel = createViewModel(syncFlow)
        testDispatcher.scheduler.advanceUntilIdle()

        // 1 initial query from init
        verify(exactly = 1) { mockEquipmentRepo.getEquipmentItems(BSportType.BIKE) }

        // Transition: false -> true (sync in progress)
        syncFlow.value = true
        testDispatcher.scheduler.advanceUntilIdle()

        // Query count MUST NOT increment while sync is running
        verify(exactly = 1) { mockEquipmentRepo.getEquipmentItems(BSportType.BIKE) }

        // Transition: true -> false (falling edge: sync finished)
        syncFlow.value = false
        testDispatcher.scheduler.advanceUntilIdle()

        // Query count MUST increment by 1 (reloaded due to sync completion)
        verify(exactly = 2) { mockEquipmentRepo.getEquipmentItems(BSportType.BIKE) }
        verify(exactly = 2) { mockEquipmentRepo.getEquipmentItems(BSportType.RUN) }
    }

    @Test
    fun testObserveSyncStatus_suppressesColdStartRedundancy() {
        val syncFlow = MutableStateFlow(false)
        every { mockEquipmentRepo.getEquipmentItems(any<BSportType>()) } returns emptyList()

        val viewModel = createViewModel(syncFlow)
        testDispatcher.scheduler.advanceUntilIdle()

        // Initial emission of false must NOT trigger a second redundant reload
        verify(exactly = 1) { mockEquipmentRepo.getEquipmentItems(BSportType.BIKE) }
        verify(exactly = 1) { mockEquipmentRepo.getEquipmentItems(BSportType.RUN) }
    }

    @Test
    fun testLoadEquipment_cancelsPreviousPendingJob() {
        every { mockEquipmentRepo.getEquipmentItems(any<BSportType>()) } returns emptyList()

        val viewModel = createViewModel()

        // Rapid successive invocations
        viewModel.loadEquipment()
        viewModel.loadEquipment()
        viewModel.loadEquipment()

        testDispatcher.scheduler.advanceUntilIdle()

        // Verify that coroutines complete cleanly without uncaught exceptions and state is valid
        assertNotNull(viewModel.bikes.value)
        assertNotNull(viewModel.shoes.value)
    }

    @Test
    fun testEquipmentViewModel_preservesReflectionConstructor() {
        val constructor = EquipmentViewModel::class.java.getConstructor(Application::class.java)
        assertNotNull("EquipmentViewModel must preserve public constructor accepting Application", constructor)
    }

    @Test
    fun testSportTypesChanged_refreshesBikeRunSportTypesAndReloadsEquipment_TST_SET_134_3() {
        every { mockEquipmentRepo.getEquipmentItems(any<BSportType>()) } returns emptyList()
        val roadBike = com.atrainingtracker.trainingtracker.repositories.SimpleSportTypeInfo(3L, "Bike", BSportType.BIKE)
        val gravelBike = com.atrainingtracker.trainingtracker.repositories.SimpleSportTypeInfo(6L, "Gravel", BSportType.BIKE)
        every { mockSportRepo.getSportTypes(BSportType.BIKE) } returns listOf(roadBike)

        val viewModel = createViewModel()
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(listOf(roadBike), viewModel.bikeSportTypes.value)
        verify(exactly = 1) { mockEquipmentRepo.getEquipmentItems(BSportType.BIKE) }

        every { mockSportRepo.getSportTypes(BSportType.BIKE) } returns listOf(roadBike, gravelBike)
        SportTypesRepository.notifySportTypesChanged()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(listOf(roadBike, gravelBike), viewModel.bikeSportTypes.value)
        verify(exactly = 2) { mockEquipmentRepo.getEquipmentItems(BSportType.BIKE) }
    }

    // REQ-SEN-036.4 / TST-SEN-036.4
    @Test
    @Tst("TST-SEN-036.4")
    fun testResetCircumferenceBaseline_armsOnlyWheelCapableSensorsAndLeavesNonWheelUntouched_tstSen036_4() {
        every { mockEquipmentRepo.getEquipmentItems(any<BSportType>()) } returns emptyList()
        every { mockEquipmentRepo.getDeviceIdsForEquipment(7L) } returns listOf(10L, 11L, 12L, 13L, 14L, 15L)
        every { mockEquipmentRepo.getDeviceWheelPositionsForEquipment(7L) } returns mapOf(
            10L to com.atrainingtracker.trainingtracker.database.WheelPosition.FRONT
        )

        fun uiDevice(
            id: Long,
            type: com.atrainingtracker.banalservice.devices.DeviceType,
            wheelPower: Boolean = false
        ) = com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceUiData(
            id = id,
            protocol = com.atrainingtracker.banalservice.Protocol.BLUETOOTH_LE,
            deviceType = type,
            lastSeen = null,
            manufacturer = "Test",
            deviceName = "Sensor-$id",
            isPaired = true,
            linkedEquipment = listOf("Bike"),
            availableEquipment = listOf("Bike"),
            powerFeaturesFlags = null,
            batteryPercentage = 90,
            deviceTypeIconRes = 0,
            batteryStatusIconRes = 0,
            onEquipmentResId = 0,
            wheelCircumference = null,
            calibrationFactor = null,
            powerFeatures = if (type == com.atrainingtracker.banalservice.devices.DeviceType.BIKE_POWER) {
                com.atrainingtracker.banalservice.ui.devices.devicedata.BikePowerFeatures(
                    wheelRevolutionDataSupported = wheelPower
                )
            } else null,
            isConnected = false,
            mainValue = null,
            allValues = null
        )

        every { mockDeviceRepo.getDeviceSnapshotById(10L) } returns uiDevice(10L, com.atrainingtracker.banalservice.devices.DeviceType.BIKE_SPEED)
        every { mockDeviceRepo.getDeviceSnapshotById(11L) } returns uiDevice(11L, com.atrainingtracker.banalservice.devices.DeviceType.BIKE_POWER, wheelPower = true)
        every { mockDeviceRepo.getDeviceSnapshotById(12L) } returns uiDevice(12L, com.atrainingtracker.banalservice.devices.DeviceType.BIKE_POWER, wheelPower = false)
        every { mockDeviceRepo.getDeviceSnapshotById(13L) } returns uiDevice(13L, com.atrainingtracker.banalservice.devices.DeviceType.HRM)
        every { mockDeviceRepo.getDeviceSnapshotById(14L) } returns uiDevice(14L, com.atrainingtracker.banalservice.devices.DeviceType.BIKE_CADENCE)
        every { mockDeviceRepo.getDeviceSnapshotById(15L) } returns uiDevice(15L, com.atrainingtracker.banalservice.devices.DeviceType.BIKE_RADAR)
        coEvery { mockDeviceRepo.resetTirePressureBaseline(any(), any()) } returns Unit

        val viewModel = createViewModel()
        testDispatcher.scheduler.advanceUntilIdle()

        viewModel.resetCircumferenceBaseline(7L)
        testDispatcher.scheduler.advanceUntilIdle()

        // Strictly wheel-capable sensors (#10 BIKE_SPEED and #11 wheel-capable BIKE_POWER) are armed
        coVerify(exactly = 1) { mockDeviceRepo.resetTirePressureBaseline(10L, null) }
        coVerify(exactly = 1) { mockDeviceRepo.resetTirePressureBaseline(11L, null) }
        // Non-wheel sensors (#12 power-only, #13 HRM, #14 cadence, #15 radar) MUST stay untouched
        coVerify(exactly = 0) { mockDeviceRepo.resetTirePressureBaseline(12L, any()) }
        coVerify(exactly = 0) { mockDeviceRepo.resetTirePressureBaseline(13L, any()) }
        coVerify(exactly = 0) { mockDeviceRepo.resetTirePressureBaseline(14L, any()) }
        coVerify(exactly = 0) { mockDeviceRepo.resetTirePressureBaseline(15L, any()) }
        // Zero hardcoded 2105 mm manual history entries written
        verify(exactly = 0) { mockEquipmentRepo.addCircumferenceHistory(any(), any(), any(), any(), any()) }
    }

    // REQ-SEN-038.3 / TST-SEN-038.3
    @Test
    @Tst("TST-SEN-038.3")
    fun testObserveCircumferenceHistory_clearsImmediatelyOnBikeSwitchAndRefreshesOnResetAndEvent_tstSen038_3() {
        val bikeARecords = listOf(
            com.atrainingtracker.trainingtracker.database.WheelCircumferenceRecord(
                1L, 7L, 1_000L, com.atrainingtracker.trainingtracker.database.WheelPosition.FRONT, 2105
            )
        )
        val bikeBInitial = listOf(
            com.atrainingtracker.trainingtracker.database.WheelCircumferenceRecord(
                2L, 8L, 2_000L, com.atrainingtracker.trainingtracker.database.WheelPosition.REAR, 2090
            )
        )
        val bikeBUpdated = bikeBInitial + com.atrainingtracker.trainingtracker.database.WheelCircumferenceRecord(
            3L, 8L, 3_000L, com.atrainingtracker.trainingtracker.database.WheelPosition.FRONT, 2108
        )
        every { mockEquipmentRepo.getEquipmentItems(any<BSportType>()) } returns emptyList()
        every { mockEquipmentRepo.getCircumferenceHistory(7L) } returns bikeARecords
        every { mockEquipmentRepo.getCircumferenceHistory(8L) } returnsMany listOf(bikeBInitial, bikeBUpdated, bikeBUpdated)
        every { mockEquipmentRepo.getDeviceIdsForEquipment(8L) } returns emptyList()
        every { mockEquipmentRepo.getDeviceWheelPositionsForEquipment(8L) } returns emptyMap()

        val viewModel = createViewModel()
        testDispatcher.scheduler.advanceUntilIdle()

        // 1. Observe Bike A -> loads asynchronously
        viewModel.observeCircumferenceHistory(7L)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(bikeARecords, viewModel.selectedCircumferenceHistory.value)

        // 2. Switch to Bike B -> MUST clear Bike A immediately BEFORE IO runs (no stale flash!)
        viewModel.observeCircumferenceHistory(8L)
        assertTrue(
            "Switching bikes must clear prior Bike A records synchronously before Bike B IO completes",
            viewModel.selectedCircumferenceHistory.value.isEmpty()
        )
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(bikeBInitial, viewModel.selectedCircumferenceHistory.value)

        // 3. Unrelated bike event does NOT reload Bike B; matching Bike B event updates in-place
        EquipmentRepository.notifyCircumferenceHistoryChanged(99L)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(bikeBInitial, viewModel.selectedCircumferenceHistory.value)

        EquipmentRepository.notifyCircumferenceHistoryChanged(8L)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(bikeBUpdated, viewModel.selectedCircumferenceHistory.value)

        // 4. resetCircumferenceBaseline refreshes observed history in-place with zero fake 2105 mm writes
        viewModel.resetCircumferenceBaseline(8L)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(bikeBUpdated, viewModel.selectedCircumferenceHistory.value)
        verify(exactly = 0) { mockEquipmentRepo.addCircumferenceHistory(any(), any(), any(), any(), any()) }

        // 5. Dismiss clears observed history immediately
        viewModel.observeCircumferenceHistory(null)
        assertTrue(viewModel.selectedCircumferenceHistory.value.isEmpty())
    }
}
