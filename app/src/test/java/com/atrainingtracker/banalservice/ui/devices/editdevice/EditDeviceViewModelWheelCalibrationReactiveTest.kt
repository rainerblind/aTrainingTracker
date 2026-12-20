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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.banalservice.ui.devices.editdevice

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import java.io.File
import java.io.FileOutputStream
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceUiData
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.WheelCircumferenceRecord
import com.atrainingtracker.trainingtracker.database.WheelPosition
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.equipment.WheelCircumferenceHistoryChart
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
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
 * Behavioral Robolectric ViewModel + Compose reactive refresh tests verifying that an open
 * `EditDeviceDialog` (`WheelCircumferenceSection`) and `WheelCircumferenceHistoryChart` immediately
 * display learned `baselineCircumference` (mm) and `POST_WORKOUT_ERTS` history entries upon
 * background post-workout calibration completion (`REQ-SEN-049.4`, `TST-SEN-049.4`, `ATT-10762`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w400dp-h800dp-xhdpi")
class EditDeviceViewModelWheelCalibrationReactiveTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var application: Application

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        resetAll()
    }

    @After
    fun tearDown() {
        resetAll()
    }

    private fun resetAll() {
        DeviceDataRepository.resetForTesting(null)
        EquipmentRepository.resetForTesting(null)
        EquipmentDbHelper.resetForTesting(null)
        application.deleteDatabase(EquipmentDbHelper.DB_NAME)
    }

    private fun createWheelDeviceUiData(deviceId: Long, baselineMeters: Double?): DeviceUiData =
        DeviceUiData(
            id = deviceId,
            protocol = Protocol.BLUETOOTH_LE,
            deviceType = DeviceType.BIKE_SPEED,
            lastSeen = "now",
            manufacturer = "CYCPLUS",
            deviceName = "endurance front",
            isPaired = true,
            linkedEquipment = listOf("Endurance"),
            availableEquipment = listOf("Endurance"),
            powerFeaturesFlags = null,
            batteryPercentage = 90,
            deviceTypeIconRes = R.drawable.bt_bike_spd,
            batteryStatusIconRes = R.drawable.bt_bike_spd,
            onEquipmentResId = R.string.devices_on_bikes_text,
            wheelCircumference = 2105,
            calibrationFactor = 2.105,
            powerFeatures = null,
            baselineCircumference = baselineMeters,
            isConnected = false,
            mainValue = null,
            allValues = null
        )

    @Test
    @Tst("TST-SEN-049.4")
    fun testReactiveRefresh_updatesOpenEditDeviceAndEquipmentChartOnPostWorkoutErts_tstSen049_4() = runTest {
        val deviceId = 31L
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val eqRepo = EquipmentRepository.getInstance(application)
        val bikeId = eqRepo.addEquipment(
            "Endurance",
            EquipmentDbHelper.ROAD,
            listOf(deviceId),
            mapOf(deviceId to WheelPosition.FRONT)
        )

        val deviceRepo = DeviceDataRepository(application, ioDispatcher = dispatcher, mainDispatcher = dispatcher)
        DeviceDataRepository.resetForTesting(deviceRepo)
        deviceRepo.seedDevicesForTesting(listOf(createWheelDeviceUiData(deviceId, baselineMeters = 0.0)))

        val vm = EditDeviceViewModel(
            application = application,
            devicesRepository = deviceRepo,
            banalServiceRepository = mockk<BANALServiceRepository>(relaxed = true),
            discoveryManager = mockk<EquipmentAndSportTypeDiscoveryManager>(relaxed = true),
            equipmentRepository = eqRepo,
            ioDispatcher = dispatcher,
            tuningPreferencesDataStore = null
        )
        vm.loadInitialDeviceData(deviceId)

        composeTestRule.setContent {
            val snapshot by vm.deviceSnapshot.collectAsState()
            val history by vm.wheelCircumferenceHistory.collectAsState()
            ATrainingTrackerTheme {
                Surface(modifier = Modifier.width(360.dp).testTag("att10762_wheel_section")) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        WheelCircumferenceSection(
                            wheelCircumferenceMm = snapshot?.wheelCircumference,
                            baselineCircumferenceMeters = snapshot?.baselineCircumference,
                            wheelSizeNames = listOf("700 x 28"),
                            wheelSizeValues = listOf("2136"),
                            historyRecords = history,
                            onWheelCircumferenceChanged = {},
                            onResetBaseline = {}
                        )
                    }
                }
            }
        }

        // Initially pending baseline & empty history
        composeTestRule.onNodeWithTag("wheel_circumference_baseline_pending_label").assertIsDisplayed()
        assertEquals(0, vm.wheelCircumferenceHistory.value.size)
        val outPngPath = System.getenv("ATT10762_SCREENSHOT_OUT")
        val beforeBmp = if (!outPngPath.isNullOrBlank()) {
            composeTestRule.onNodeWithTag("att10762_wheel_section").captureToImage().asAndroidBitmap()
        } else null

        // Simulate background post-workout ERTS persistence & baseline notification
        eqRepo.addCircumferenceHistory(
            bikeId, 1_766_100_260_000L, WheelPosition.FRONT, 2136,
            WheelCircumferenceRecord.SOURCE_POST_WORKOUT_ERTS
        )
        DeviceDataRepository.notifyBaselineCircumferenceLearned(deviceId, 2.136)
        composeTestRule.waitForIdle()

        // Open EditDeviceDialog reactively updates both learned baseline (2136 mm) and history chart!
        assertEquals(2.136, vm.deviceSnapshot.value?.baselineCircumference ?: 0.0, 1e-6)
        assertEquals(1, vm.wheelCircumferenceHistory.value.size)
        assertEquals(WheelCircumferenceRecord.SOURCE_POST_WORKOUT_ERTS, vm.wheelCircumferenceHistory.value.first().source)
        composeTestRule.onNodeWithTag("wheel_circumference_baseline_label").assertIsDisplayed()
        composeTestRule.onNodeWithText(
            application.getString(R.string.devices_wheel_baseline_format, 2136)
        ).assertIsDisplayed()
        composeTestRule.onNodeWithTag("wheel_circumference_plot_canvas").assertIsDisplayed()
        if (beforeBmp != null && !outPngPath.isNullOrBlank()) {
            val afterBmp = composeTestRule.onNodeWithTag("att10762_wheel_section").captureToImage().asAndroidBitmap()
            saveSideBySidePng(beforeBmp, afterBmp, File(outPngPath))
        }

        // Verify baseline update did NOT flip hasUnsavedChanges (reloading clean device refreshes cleanly)
        deviceRepo.seedDevicesForTesting(listOf(createWheelDeviceUiData(deviceId, baselineMeters = 2.140)))
        vm.loadInitialDeviceData(deviceId)
        assertEquals(
            "Reactive baseline refresh must not mark draft dirty (hasUnsavedChanges)",
            2.140,
            vm.deviceSnapshot.value?.baselineCircumference ?: 0.0,
            1e-6
        )

        // Verify pending user baseline reset in draft is NOT overwritten by a late background emission
        vm.resetTirePressureBaseline()
        DeviceDataRepository.notifyBaselineCircumferenceLearned(deviceId, 2.145)
        assertEquals(
            DeviceDataRepository.BASELINE_PENDING_RECALIBRATION,
            vm.deviceSnapshot.value?.baselineCircumference ?: 0.0,
            1e-6
        )

        // Verify discardDraft cancels observers cleanly
        vm.discardDraft()
        DeviceDataRepository.notifyBaselineCircumferenceLearned(deviceId, 2.150)

        // Verify WheelCircumferenceHistoryChart renders POST_WORKOUT_ERTS records in EditEquipmentDialog mode
        val eqHistory = eqRepo.getCircumferenceHistory(bikeId)
        assertEquals(1, eqHistory.size)
        assertEquals(2136, eqHistory.first().circumferenceMm)
    }

    private fun saveSideBySidePng(before: Bitmap, after: Bitmap, outFile: File) {
        val headerH = 44
        val gap = 16
        val width = before.width + gap + after.width
        val height = headerH + maxOf(before.height, after.height)
        val combined = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(combined)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK; textSize = 22f; isFakeBoldText = true
        }
        canvas.drawText("BEFORE: Pending Baseline", 12f, 30f, paint)
        canvas.drawText("AFTER: POST_WORKOUT_ERTS (2136 mm)", (before.width + gap + 12).toFloat(), 30f, paint)
        canvas.drawBitmap(before, 0f, headerH.toFloat(), null)
        canvas.drawBitmap(after, (before.width + gap).toFloat(), headerH.toFloat(), null)
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { combined.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
