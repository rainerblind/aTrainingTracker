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

package com.atrainingtracker.banalservice.ui.devices.editdevice

import android.app.Application
import android.database.MatrixCursor
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceUiData
import com.atrainingtracker.banalservice.ui.devices.devicedata.RawDeviceDataProvider
import com.atrainingtracker.banalservice.ui.devices.devicelist.DeviceItem
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Robolectric Compose UI, repository, and hydration tests verifying that built-in
 * Smartphone devices ([Protocol.SMARTPHONE]) and Heart Rate sensors ([DeviceType.HRM]) hide
 * equipment linking in [EditDeviceDialog], ignore stale links in [RawDeviceDataProvider], and
 * reject link writes in [EditDeviceViewModel] & [DeviceDataRepository] (`REQ-UI-2808`, `TST-UI-2808`,
 * `ATT-10039`).
 */
// Linked test specs: TST-UI-2808
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class EditDeviceEquipmentExclusionUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        DeviceDataRepository.resetForTesting(null)
        EquipmentAndSportTypeDiscoveryManager.resetForTesting(null)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @After
    fun tearDown() {
        DeviceDataRepository.resetForTesting(null)
        EquipmentAndSportTypeDiscoveryManager.resetForTesting(null)
        Dispatchers.resetMain()
        unmockkAll()
    }

    private fun sampleDevice(
        id: Long,
        protocol: Protocol,
        deviceType: DeviceType,
        name: String,
        linkedEquipment: List<String> = listOf("Gravel Bike"),
        availableEquipment: List<String> = listOf("Gravel Bike", "Road Bike"),
        linkedSportTypes: List<String> = listOf("Cycling")
    ): DeviceUiData = DeviceUiData(
        id = id,
        protocol = protocol,
        deviceType = deviceType,
        lastSeen = "Now",
        manufacturer = if (protocol == Protocol.SMARTPHONE) "a Training Tracker" else "Garmin",
        deviceName = name,
        isPaired = true,
        linkedEquipment = linkedEquipment,
        availableEquipment = availableEquipment,
        powerFeaturesFlags = null,
        batteryPercentage = 92,
        linkedSportTypes = linkedSportTypes,
        deviceTypeIconRes = if (deviceType == DeviceType.ATT_FUSED) R.drawable.ic_att_fused else R.drawable.bt_hr,
        batteryStatusIconRes = R.drawable.ic_battery_full,
        onEquipmentResId = R.string.devices_on_equipment_text,
        wheelCircumference = null,
        calibrationFactor = null,
        powerFeatures = null,
        isConnected = false,
        mainValue = null,
        allValues = null
    )

    private fun createViewModelForSnapshots(snapshots: Map<Long, DeviceUiData>): EditDeviceViewModel {
        val mockRepo = mockk<DeviceDataRepository>(relaxed = true)
        DeviceDataRepository.resetForTesting(mockRepo)
        val mockBanalRepo = mockk<BANALServiceRepository>(relaxed = true)
        mockkObject(BANALServiceRepository.Companion)
        every { BANALServiceRepository.getInstance(any()) } returns mockBanalRepo
        every { mockBanalRepo.allActiveDevicesTelemetry } returns MutableStateFlow(emptyList())
        every { mockBanalRepo.newlyFoundDevicesIds } returns MutableStateFlow(emptyList())
        every { mockRepo.allDevices } returns MutableStateFlow(emptyList())
        snapshots.forEach { (id, snap) ->
            every { mockRepo.getDeviceSnapshotById(id) } returns snap
        }

        val mockDiscovery = mockk<EquipmentAndSportTypeDiscoveryManager>(relaxed = true)
        val mockEquipmentRepo = mockk<EquipmentRepository>(relaxed = true)
        every { mockEquipmentRepo.getCircumferenceHistoryForDevice(any()) } returns emptyList()

        return EditDeviceViewModel(
            application = app,
            devicesRepository = mockRepo,
            banalServiceRepository = mockBanalRepo,
            discoveryManager = mockDiscovery,
            equipmentRepository = mockEquipmentRepo
        )
    }

    @Test
    @Tst("TST-UI-2808.1")
    fun editDeviceDialog_hidesEquipmentLinking_forAttFusedGoogleFusedPhoneGpsAndHrm() {
        val excludedDevices = listOf(
            sampleDevice(1L, Protocol.SMARTPHONE, DeviceType.ATT_FUSED, "ATT Fused"),
            sampleDevice(2L, Protocol.SMARTPHONE, DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED, "Google Location (Fused)"),
            sampleDevice(3L, Protocol.SMARTPHONE, DeviceType.SPEED_AND_LOCATION_GPS, "Phone GPS (Satellite)"),
            sampleDevice(4L, Protocol.BLUETOOTH_LE, DeviceType.HRM, "Polar H10"),
            sampleDevice(5L, Protocol.ANT_PLUS, DeviceType.HRM, "Garmin HRM-Pro")
        )
        val vm = createViewModelForSnapshots(excludedDevices.associateBy { it.id })
        var activeDevice by mutableStateOf(excludedDevices.first())

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                key(activeDevice.id) {
                    EditDeviceDialog(
                        deviceId = activeDevice.id,
                        onDismiss = {},
                        viewModel = vm
                    )
                    EquipmentSectionContent(data = activeDevice, onEquipmentChanged = { _, _ -> })
                }
            }
        }

        for (device in excludedDevices) {
            composeTestRule.runOnUiThread { activeDevice = device }
            composeTestRule.waitForIdle()
            assertTrue(
                "Device title ${device.deviceName} must be rendered",
                composeTestRule.onAllNodesWithText(device.deviceName).fetchSemanticsNodes().isNotEmpty()
            )
            composeTestRule.onNodeWithTag("equipment_summary_field").assertDoesNotExist()
            composeTestRule.onNodeWithTag("equipment_summary_trigger").assertDoesNotExist()
        }
    }

    @Test
    @Tst("TST-UI-2808.1")
    fun editDeviceDialog_showsEquipmentLinking_forBikeRunFootpodAndEnvironmentSensors() {
        val linkableDevices = listOf(
            sampleDevice(10L, Protocol.BLUETOOTH_LE, DeviceType.BIKE_SPEED, "Speed 2"),
            sampleDevice(11L, Protocol.BLUETOOTH_LE, DeviceType.RUN_SPEED, "Garmin HRM-Pro Footpod"),
            sampleDevice(12L, Protocol.ANT_PLUS, DeviceType.ENVIRONMENT, "Garmin Tempe")
        )
        val vm = createViewModelForSnapshots(linkableDevices.associateBy { it.id })
        var activeDevice by mutableStateOf(linkableDevices.first())

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                key(activeDevice.id) {
                    EditDeviceDialog(
                        deviceId = activeDevice.id,
                        onDismiss = {},
                        viewModel = vm
                    )
                }
            }
        }

        for (device in linkableDevices) {
            composeTestRule.runOnUiThread { activeDevice = device }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("equipment_summary_field").assertIsDisplayed()
            composeTestRule.onNodeWithTag("equipment_summary_trigger").assertIsDisplayed()
        }
    }

    @Test
    @Tst("TST-UI-2808.2")
    fun rawDeviceDataProvider_ignoresStaleEquipmentLinks_forSmartphoneAndHrmWithoutCrashing() {
        val mockDevicesDb = mockk<DevicesDatabaseManager>(relaxed = true)
        val mockEqDb = mockk<EquipmentDbHelper>(relaxed = true)
        val mockDiscovery = mockk<EquipmentAndSportTypeDiscoveryManager>(relaxed = true)
        every { mockEqDb.getLinkedEquipmentFromDeviceId(any()) } returns listOf("Stale Legacy Bike")
        every { mockEqDb.getEquipment(any<com.atrainingtracker.banalservice.BSportType>(), true) } returns listOf("Stale Legacy Bike", "Stale Shoe")
        every { mockDiscovery.getLinkedSportTypeNames(any<Set<Long>>()) } returns setOf("Cycling")

        val provider = RawDeviceDataProvider(mockDevicesDb, mockEqDb, mockDiscovery)
        val cursor = MatrixCursor(
            arrayOf(
                DevicesDatabaseManager.DevicesDbHelper.C_ID,
                DevicesDatabaseManager.DevicesDbHelper.DEVICE_TYPE,
                DevicesDatabaseManager.DevicesDbHelper.PROTOCOL,
                DevicesDatabaseManager.DevicesDbHelper.LAST_ACTIVE,
                DevicesDatabaseManager.DevicesDbHelper.LAST_BATTERY_PERCENTAGE,
                DevicesDatabaseManager.DevicesDbHelper.MANUFACTURER_NAME,
                DevicesDatabaseManager.DevicesDbHelper.NAME,
                DevicesDatabaseManager.DevicesDbHelper.PAIRED
            )
        )
        cursor.addRow(arrayOf<Any?>(1L, DeviceType.ATT_FUSED.name, Protocol.SMARTPHONE.name, "", 100, "a Training Tracker", "ATT Fused", 1))
        cursor.addRow(arrayOf<Any?>(2L, DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED.name, Protocol.SMARTPHONE.name, "", 100, "Google", "Google Fused", 1))
        cursor.addRow(arrayOf<Any?>(3L, DeviceType.SPEED_AND_LOCATION_GPS.name, Protocol.SMARTPHONE.name, "", 100, "Phone", "GPS", 1))
        cursor.addRow(arrayOf<Any?>(4L, DeviceType.HRM.name, Protocol.BLUETOOTH_LE.name, "", 85, "Polar", "Polar H10", 1))
        cursor.addRow(arrayOf<Any?>(5L, DeviceType.RUN_SPEED.name, Protocol.BLUETOOTH_LE.name, "", 85, "Garmin", "HRM-Pro Footpod", 1))

        val rows = mutableListOf<com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceRawData>()
        cursor.use {
            while (it.moveToNext()) {
                rows.add(provider.getDeviceData(it))
            }
        }

        // Rows 0..3 (ATT_FUSED, GOOGLE_FUSED, GPS, HRM) must ignore stale links & sport predictions
        for (i in 0..3) {
            assertTrue("Row $i linkedEquipment must be empty", rows[i].linkedEquipment.isEmpty())
            assertTrue("Row $i availableEquipment must be empty", rows[i].availableEquipment.isEmpty())
            assertTrue("Row $i linkedSportTypes must be empty", rows[i].linkedSportTypes.isEmpty())
        }
        // Row 4 (RUN_SPEED footpod profile of multi-profile strap) preserves link hydration
        assertEquals(listOf("Stale Legacy Bike"), rows[4].linkedEquipment)
        assertEquals(listOf("Cycling"), rows[4].linkedSportTypes)

        // DeviceItem rendered for ATT_Fused raw2UiDeviceData does not show stale equipment
        val attFusedUi = com.atrainingtracker.banalservice.ui.devices.devicedata.raw2UiDeviceData(rows[0], app)
        assertTrue(attFusedUi.linkedEquipment.isEmpty())
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface {
                    DeviceItem(device = attFusedUi, onPairClick = {}, onItemClick = {}, onLongClick = {})
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Stale Legacy Bike", substring = true).assertDoesNotExist()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @Tst("TST-UI-2808.2")
    fun editDeviceViewModel_andRepository_guardAgainstSavingEquipmentLinksForExcludedDevices() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(testDispatcher)

        val mockDevicesDb = mockk<DevicesDatabaseManager>(relaxed = true)
        every { mockDevicesDb.database } returns mockk(relaxed = true)
        io.mockk.mockkStatic(DevicesDatabaseManager::class)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDevicesDb

        io.mockk.mockkConstructor(EquipmentDbHelper::class)
        val mockEqDb = io.mockk.mockk<EquipmentDbHelper>(relaxed = true)
        every { anyConstructed<EquipmentDbHelper>().setEquipmentLinks(any(), any()) } returns Unit

        val repo = DeviceDataRepository(app, testDispatcher)
        val hrmInitial = sampleDevice(
            id = 44L,
            protocol = Protocol.BLUETOOTH_LE,
            deviceType = DeviceType.HRM,
            name = "Polar H10",
            linkedEquipment = emptyList(),
            availableEquipment = emptyList(),
            linkedSportTypes = emptyList()
        )
        repo.seedDevicesForTesting(listOf(hrmInitial))

        val mockBanalRepo = mockk<BANALServiceRepository>(relaxed = true)
        mockkObject(BANALServiceRepository.Companion)
        every { BANALServiceRepository.getInstance(any()) } returns mockBanalRepo
        every { mockBanalRepo.allActiveDevicesTelemetry } returns MutableStateFlow(emptyList())
        every { mockBanalRepo.newlyFoundDevicesIds } returns MutableStateFlow(emptyList())
        val mockDiscovery = mockk<EquipmentAndSportTypeDiscoveryManager>(relaxed = true)
        val mockEquipmentRepo = mockk<EquipmentRepository>(relaxed = true)

        val vm = EditDeviceViewModel(
            application = app,
            devicesRepository = repo,
            banalServiceRepository = mockBanalRepo,
            discoveryManager = mockDiscovery,
            equipmentRepository = mockEquipmentRepo,
            ioDispatcher = testDispatcher
        )
        vm.loadInitialDeviceData(44L)
        testDispatcher.scheduler.advanceUntilIdle()

        // Programmatic attempt to stage equipment on HRM is rejected
        vm.onEquipmentChanged(listOf("Road Bike"))
        assertTrue(vm.deviceSnapshot.value?.linkedEquipment.orEmpty().isEmpty())

        // Direct repository update with fabricated linkedEquipment on SMARTPHONE/HRM never writes links
        repo.updateDevice(hrmInitial.copy(linkedEquipment = listOf("Road Bike")))
        testDispatcher.scheduler.advanceUntilIdle()
        verify(exactly = 0) { anyConstructed<EquipmentDbHelper>().setEquipmentLinks(any(), any()) }
        verify(exactly = 0) { mockEqDb.setEquipmentLinks(any(), any()) }
    }
}
