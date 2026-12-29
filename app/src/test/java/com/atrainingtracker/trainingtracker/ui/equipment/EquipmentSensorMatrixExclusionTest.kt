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

package com.atrainingtracker.trainingtracker.ui.equipment

import android.app.Application
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceUiData
import com.atrainingtracker.banalservice.ui.devices.devicedata.SimpleSensorInfo
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.WheelPosition
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutStatsSummary
import com.atrainingtracker.trainingtracker.ui.components.stats.StatsData
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Robolectric Compose UI and ViewModel tests verifying that built-in Smartphone
 * sensors and body-worn HR sensors ([DeviceType.HRM]) are excluded from
 * [EquipmentSensorMatrixScreen], [EquipmentSportSensorMatrix], [EditEquipmentDialog], and
 * [EquipmentViewModel] persistence (`REQ-UI-2808`, `TST-UI-2808`, `ATT-10039`).
 */
// Linked test specs: TST-UI-2808
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class EquipmentSensorMatrixExclusionTest {

    @Suppress("DEPRECATION")
    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
    }

    private fun emptyStats(name: String) = StatsData(
        primaryTitle = name,
        secondaryTitle = "Total",
        totalWorkouts = 0,
        totalDistanceWithUnits = "0 km",
        timeWithUnits = "0 h",
        totalAscentWithUnits = "0 m"
    )

    private fun sampleBike() = EquipmentItem(
        id = 1L,
        name = "Canyon Endurace",
        linkedDeviceIds = emptyList(),
        linkedDeviceNames = "",
        linkedSportTypeIds = emptyList(),
        linkedSportTypeNames = "",
        frameType = 3,
        stravaName = null,
        stravaId = null,
        isRetired = false,
        firstUsed = null,
        lastUsed = null,
        statsData = emptyStats("Canyon Endurace"),
        sportType = BSportType.BIKE
    )

    private fun sampleShoe() = EquipmentItem(
        id = 2L,
        name = "Asics Novablast",
        linkedDeviceIds = emptyList(),
        linkedDeviceNames = "",
        linkedSportTypeIds = emptyList(),
        linkedSportTypeNames = "",
        frameType = 0,
        stravaName = null,
        stravaId = null,
        isRetired = false,
        firstUsed = null,
        lastUsed = null,
        statsData = emptyStats("Asics Novablast"),
        sportType = BSportType.RUN
    )

    private fun mixedSensorsList(): List<SimpleSensorInfo> = listOf(
        SimpleSensorInfo(101L, "ATT Fused", DeviceType.ATT_FUSED),
        SimpleSensorInfo(102L, "Google Fused", DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED),
        SimpleSensorInfo(103L, "Phone GPS", DeviceType.SPEED_AND_LOCATION_GPS),
        SimpleSensorInfo(104L, "Polar H10 HR", DeviceType.HRM),
        SimpleSensorInfo(105L, "Stages Power", DeviceType.BIKE_POWER),
        SimpleSensorInfo(106L, "HRM-Pro Footpod", DeviceType.RUN_SPEED),
        SimpleSensorInfo(107L, "Garmin Tempe", DeviceType.ENVIRONMENT)
    )

    @Test
    @Tst("TST-UI-2808.3")
    fun equipmentSensorMatrixScreen_omitsSmartphoneAndHrmSensors_inBikesAndShoesTables() {
        val mixed = mixedSensorsList()
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface {
                    EquipmentSensorMatrixScreen(
                        bikes = listOf(sampleBike()),
                        shoes = listOf(sampleShoe()),
                        sensors = mixed,
                        onToggleLink = { _, _, _ -> },
                        appBarOffsetPx = 0,
                        headerHeightPx = 0f
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Excluded sensors MUST never appear
        composeTestRule.onNodeWithText("ATT Fused").assertDoesNotExist()
        composeTestRule.onNodeWithText("Google Fused").assertDoesNotExist()
        composeTestRule.onNodeWithText("Phone GPS").assertDoesNotExist()
        composeTestRule.onNodeWithText("Polar H10 HR").assertDoesNotExist()

        // Linkable sensors MUST appear
        composeTestRule.onNodeWithText("Stages Power").assertIsDisplayed()
        composeTestRule.onNodeWithText("HRM-Pro Footpod").assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-2808.3")
    fun equipmentSportSensorMatrix_filtersOutSmartphoneAndHrmEvenIfPassedDirectly() {
        val mixed = mixedSensorsList()
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface {
                    EquipmentSportSensorMatrix(
                        items = listOf(sampleBike()),
                        sensors = mixed,
                        isBike = true,
                        onToggleLink = { _, _, _ -> },
                        appBarOffsetPx = 0,
                        headerHeightPx = 0f
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("ATT Fused").assertDoesNotExist()
        composeTestRule.onNodeWithText("Google Fused").assertDoesNotExist()
        composeTestRule.onNodeWithText("Phone GPS").assertDoesNotExist()
        composeTestRule.onNodeWithText("Polar H10 HR").assertDoesNotExist()
        composeTestRule.onNodeWithText("Stages Power").assertIsDisplayed()
        composeTestRule.onNodeWithText("Garmin Tempe").assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-2808.3")
    fun editEquipmentDialog_omitsHrmAndSmartphoneSensorsFromSpinner() {
        val mixed = mixedSensorsList()
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                EditEquipmentDialog(
                    item = sampleBike(),
                    availableSensors = mixed,
                    availableSportTypes = emptyList(),
                    onConfirm = {},
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("edit_equipment_sensor_field").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("edit_equipment_sensor_row_101").assertDoesNotExist()
        composeTestRule.onNodeWithTag("edit_equipment_sensor_row_102").assertDoesNotExist()
        composeTestRule.onNodeWithTag("edit_equipment_sensor_row_103").assertDoesNotExist()
        composeTestRule.onNodeWithTag("edit_equipment_sensor_row_104").assertDoesNotExist()
        composeTestRule.onNodeWithTag("edit_equipment_sensor_row_105").assertIsDisplayed()
        composeTestRule.onNodeWithTag("edit_equipment_sensor_row_107").assertIsDisplayed()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @Tst("TST-UI-2808.4")
    fun equipmentViewModel_ignoresStaleExcludedLinksAndBlocksNewLinksWhileAllowingUnlink() {
        val testDispatcher = StandardTestDispatcher()
        Dispatchers.setMain(testDispatcher)

        val mockEqRepo = mockk<EquipmentRepository>(relaxed = true)
        val mockSportRepo = mockk<SportTypesRepository>(relaxed = true)
        val mockDevRepo = mockk<DeviceDataRepository>(relaxed = true)
        val mockWorkoutRepo = mockk<WorkoutRepository>(relaxed = true)
        every { mockWorkoutRepo.workoutMutationEvents } returns MutableSharedFlow()
        every { mockWorkoutRepo.getEquipmentStats(any()) } returns WorkoutStatsSummary()

        val bikeData = EquipmentDbHelper.EquipmentData(1L, "Road Bike", BSportType.BIKE, 3, null, null, false)
        every { mockEqRepo.getEquipmentItems(BSportType.BIKE) } returns listOf(bikeData)
        every { mockEqRepo.getEquipmentItems(BSportType.RUN) } returns emptyList()
        // Simulate legacy DB still holding ATT Fused (101) & HRM (104) alongside Stages Power (105)
        every { mockEqRepo.getDeviceIdsForEquipment(1L) } returns listOf(101L, 104L, 105L)
        every { mockDevRepo.getDeviceName(101L) } returns "ATT Fused"
        every { mockDevRepo.getDeviceName(104L) } returns "Polar H10"
        every { mockDevRepo.getDeviceName(105L) } returns "Stages Power"
        every { mockDevRepo.allRemoteSensors } returns mixedSensorsList()

        val cachedDevices = listOf(
            uiDevice(101L, Protocol.SMARTPHONE, DeviceType.ATT_FUSED, "ATT Fused"),
            uiDevice(104L, Protocol.BLUETOOTH_LE, DeviceType.HRM, "Polar H10"),
            uiDevice(105L, Protocol.BLUETOOTH_LE, DeviceType.BIKE_POWER, "Stages Power")
        )
        every { mockDevRepo.allDevices } returns MutableStateFlow(cachedDevices)

        val vm = EquipmentViewModel(
            application = app,
            ioDispatcher = testDispatcher,
            equipmentRepository = mockEqRepo,
            sportTypesRepository = mockSportRepo,
            deviceDataRepository = mockDevRepo,
            workoutRepository = mockWorkoutRepo,
            syncStatusFlow = MutableStateFlow(false)
        )
        testDispatcher.scheduler.advanceUntilIdle()

        // Stale links 101 & 104 are suppressed from loaded EquipmentItem
        assertEquals(listOf(105L), vm.bikes.value[0].linkedDeviceIds)
        assertEquals("Stages Power", vm.bikes.value[0].linkedDeviceNames)

        // Linking ATT Fused or HRM is blocked
        vm.setSensorLink(1L, 101L, true)
        vm.setSensorLink(1L, 104L, true)
        testDispatcher.scheduler.advanceUntilIdle()
        verify(exactly = 0) { mockEqRepo.setDeviceLink(1L, 101L, true) }
        verify(exactly = 0) { mockEqRepo.setDeviceLink(1L, 104L, true) }

        // Unlinking stale HRM link (isLinked = false) remains permitted
        vm.setSensorLink(1L, 104L, false)
        testDispatcher.scheduler.advanceUntilIdle()
        verify(exactly = 1) { mockEqRepo.setDeviceLink(1L, 104L, false) }
    }

    @Test
    @Tst("TST-UI-2808.3")
    fun equipmentSensorMatrixScreen_showsNoSensorsPlaceholderWhenOnlyExcludedSensorsExist() {
        val excludedOnly = listOf(
            SimpleSensorInfo(101L, "ATT Fused", DeviceType.ATT_FUSED),
            SimpleSensorInfo(103L, "Phone GPS", DeviceType.SPEED_AND_LOCATION_GPS),
            SimpleSensorInfo(104L, "Polar H10 HR", DeviceType.HRM)
        )
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface {
                    EquipmentSensorMatrixScreen(
                        bikes = listOf(sampleBike()),
                        shoes = emptyList(),
                        sensors = excludedOnly,
                        onToggleLink = { _, _, _ -> },
                        appBarOffsetPx = 0,
                        headerHeightPx = 0f
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(app.getString(R.string.equipment_matrix_no_sensors)).assertIsDisplayed()
        composeTestRule.onNodeWithText("ATT Fused").assertDoesNotExist()
        composeTestRule.onNodeWithText("Polar H10 HR").assertDoesNotExist()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @Tst("TST-UI-2808.4")
    fun equipmentViewModel_coldStartEmptyAllDevices_filtersStaleLinksAndGuardsMutations() {
        val testDispatcher = StandardTestDispatcher()
        Dispatchers.setMain(testDispatcher)
        try {
            val mockEqRepo = mockk<EquipmentRepository>(relaxed = true)
            val mockSportRepo = mockk<SportTypesRepository>(relaxed = true)
            val mockDevRepo = mockk<DeviceDataRepository>(relaxed = true)
            val mockWorkoutRepo = mockk<WorkoutRepository>(relaxed = true)
            every { mockWorkoutRepo.workoutMutationEvents } returns MutableSharedFlow()
            every { mockWorkoutRepo.getEquipmentStats(any()) } returns WorkoutStatsSummary()

            val bikeData = EquipmentDbHelper.EquipmentData(1L, "Road Bike", BSportType.BIKE, 3, null, null, false)
            every { mockEqRepo.getEquipmentItems(BSportType.BIKE) } returns listOf(bikeData)
            every { mockEqRepo.getEquipmentItems(BSportType.RUN) } returns emptyList()
            every { mockEqRepo.getDeviceIdsForEquipment(1L) } returns listOf(101L, 104L, 105L)
            every { mockEqRepo.getDeviceWheelPositionsForEquipment(1L) } returns mapOf(
                104L to WheelPosition.FRONT,
                105L to WheelPosition.REAR
            )
            // Cold start: both allDevices and allRemoteSensors are empty
            every { mockDevRepo.allDevices } returns MutableStateFlow(emptyList())
            every { mockDevRepo.allRemoteSensors } returns emptyList()
            every { mockDevRepo.getDeviceName(101L) } returns "ATT Fused"
            every { mockDevRepo.getDeviceName(104L) } returns "Polar H10"
            every { mockDevRepo.getDeviceName(105L) } returns "Stages Power"
            every { mockDevRepo.getProtocol(101L) } returns Protocol.SMARTPHONE
            every { mockDevRepo.getDeviceType(101L) } returns DeviceType.ATT_FUSED
            every { mockDevRepo.getProtocol(104L) } returns Protocol.BLUETOOTH_LE
            every { mockDevRepo.getDeviceType(104L) } returns DeviceType.HRM
            every { mockDevRepo.getProtocol(105L) } returns Protocol.BLUETOOTH_LE
            every { mockDevRepo.getDeviceType(105L) } returns DeviceType.BIKE_POWER

            val vm = EquipmentViewModel(
                application = app,
                ioDispatcher = testDispatcher,
                equipmentRepository = mockEqRepo,
                sportTypesRepository = mockSportRepo,
                deviceDataRepository = mockDevRepo,
                workoutRepository = mockWorkoutRepo,
                syncStatusFlow = MutableStateFlow(false)
            )
            testDispatcher.scheduler.advanceUntilIdle()

            // Cold-start load suppresses 101L & 104L via repository fallback on ioDispatcher
            val loadedBike = vm.bikes.value.single()
            assertEquals(listOf(105L), loadedBike.linkedDeviceIds)
            assertEquals("Stages Power", loadedBike.linkedDeviceNames)
            assertEquals(mapOf(105L to WheelPosition.REAR), loadedBike.linkedDeviceWheelPositions)

            // Cold-start link toggles & wheel link writes are blocked for 101L & 104L
            vm.setSensorLink(1L, 101L, true)
            vm.setSensorLink(1L, 104L, true, WheelPosition.FRONT)
            vm.setWheelSensorLink(1L, 104L, WheelPosition.FRONT)
            testDispatcher.scheduler.advanceUntilIdle()
            verify(exactly = 0) { mockEqRepo.setDeviceLink(1L, 101L, true) }
            verify(exactly = 0) { mockEqRepo.setDeviceLink(1L, 104L, true, WheelPosition.FRONT) }
            verify(exactly = 0) { mockEqRepo.setWheelSensorLink(1L, 104L, WheelPosition.FRONT, any()) }

            // updateEquipment strips 101L & 104L from linkedDeviceIds & wheel positions
            vm.updateEquipment(
                loadedBike.copy(
                    linkedDeviceIds = listOf(101L, 104L, 105L),
                    linkedDeviceWheelPositions = mapOf(
                        101L to WheelPosition.FRONT,
                        105L to WheelPosition.REAR
                    )
                )
            )
            testDispatcher.scheduler.advanceUntilIdle()
            verify(exactly = 1) {
                mockEqRepo.updateEquipment(
                    1L,
                    "Road Bike",
                    3,
                    listOf(105L),
                    false,
                    mapOf(105L to WheelPosition.REAR)
                )
            }

            // addEquipment strips 101L & 104L from linkedDeviceIds & wheel positions
            vm.addEquipment(
                name = "New Bike",
                frameType = 2,
                linkedDeviceIds = listOf(101L, 104L, 105L),
                linkedSportTypes = emptyList(),
                linkedDeviceWheelPositions = mapOf(
                    104L to WheelPosition.FRONT,
                    105L to WheelPosition.REAR
                )
            )
            testDispatcher.scheduler.advanceUntilIdle()
            verify(exactly = 1) {
                mockEqRepo.addEquipment(
                    "New Bike",
                    2,
                    listOf(105L),
                    mapOf(105L to WheelPosition.REAR)
                )
            }
        } finally {
            Dispatchers.resetMain()
            unmockkAll()
        }
    }

    private fun uiDevice(id: Long, protocol: Protocol, type: DeviceType, name: String) = DeviceUiData(
        id = id,
        protocol = protocol,
        deviceType = type,
        lastSeen = null,
        manufacturer = "",
        deviceName = name,
        isPaired = true,
        linkedEquipment = emptyList(),
        availableEquipment = emptyList(),
        powerFeaturesFlags = null,
        batteryPercentage = 90,
        deviceTypeIconRes = 0,
        batteryStatusIconRes = 0,
        onEquipmentResId = 0,
        wheelCircumference = null,
        calibrationFactor = null,
        powerFeatures = null,
        isConnected = false,
        mainValue = null,
        allValues = null
    )
}
