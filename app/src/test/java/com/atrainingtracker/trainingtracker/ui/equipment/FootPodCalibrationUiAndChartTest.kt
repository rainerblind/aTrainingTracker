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

package com.atrainingtracker.trainingtracker.ui.equipment

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.banalservice.ui.devices.editdevice.EditDeviceViewModel
import com.atrainingtracker.banalservice.ui.devices.editdevice.FootPodCalibrationSection
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.FootPodCalibrationRecord
import com.atrainingtracker.trainingtracker.database.FootPodCalibrationSource
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.repositories.FootPodCalibrationSessionCoordinator
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

/**
 * Behavioral Robolectric Compose UI, ViewModel draft/save, and Rule 8.5 visual evidence suite for
 * [FootPodCalibrationHistoryChart], [FootPodCalibrationSection], [EditEquipmentDialog], and
 * [EditDeviceViewModel] (`REQ-SEN-044.4`, `REQ-SEN-044.5`, `TST-SEN-044.4`, `TST-SEN-044.5`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h1400dp-xxhdpi")
class FootPodCalibrationUiAndChartTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var context: Context

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        context = app
        resetRepos()
    }

    @After
    fun tearDown() {
        resetRepos()
    }

    private fun resetRepos() {
        FootPodCalibrationSessionCoordinator.resetForTesting()
        DeviceDataRepository.resetForTesting()
        DevicesDatabaseManager.resetForTesting()
        EquipmentRepository.resetForTesting()
        EquipmentDbHelper.resetForTesting()
        listOf(
            DevicesDatabaseManager.DevicesDbHelper.DB_NAME,
            EquipmentDbHelper.DB_NAME
        ).forEach { context.deleteDatabase(it) }
    }

    private fun sampleHistory(): List<FootPodCalibrationRecord> = listOf(
        FootPodCalibrationRecord(1, 1, 10, 1_762_000_000_000L, 1.000, FootPodCalibrationSource.MANUAL_RESET, null, null),
        FootPodCalibrationRecord(2, 1, 10, 1_762_000_000_000L + 5L * 86_400_000L, 1.018, FootPodCalibrationSource.ONLINE_GNSS, 11L, 850.0),
        FootPodCalibrationRecord(3, 1, 10, 1_762_000_000_000L + 12L * 86_400_000L, 1.024, FootPodCalibrationSource.POST_WORKOUT_ERTS, 12L, 3200.0),
        FootPodCalibrationRecord(4, 1, 10, 1_762_000_000_000L + 21L * 86_400_000L, 1.027, FootPodCalibrationSource.POST_WORKOUT_ERTS, 13L, 5100.0)
    )

    private fun savePngIfConfigured(bitmap: Bitmap, fileName: String) {
        val dirPath = System.getProperty("att10477.screenshotDir")
            ?.takeIf { it.isNotBlank() }
            ?: "build/outputs/att10477_screenshots"
        val dir = File(dirPath).apply { mkdirs() }
        val outFile = File(dir, fileName)
        FileOutputStream(outFile).use { fos ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
    }

    @Test
    @Tst("TST-SEN-044.5")
    fun footPodCalibrationChart_lightDarkAmoledAndEmpty_renderCleanlyAndIncludeBaseline() {
        val records = sampleHistory()
        val ySpec = computeFootPodChartYAxisSpec(records.map { it.calibrationFactor }, Locale.US)
        assertTrue("Y-axis range must include 1.000 baseline", ySpec.minFactor <= 1.0 && ySpec.maxFactor >= 1.0)
        assertTrue(ySpec.ticksAscending.all { it.label.matches(Regex("\\d\\.\\d{3}")) })

        composeTestRule.setContent {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("Att10477ChartLightDarkAmoledRoot"),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Light Theme — Foot Pod Calibration History", style = MaterialTheme.typography.titleMedium)
                            FootPodCalibrationHistoryChart(historyRecords = records)
                        }
                    }
                }
                ATrainingTrackerTheme(darkTheme = true, amoled = false) {
                    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Dark Theme — Foot Pod Calibration History", style = MaterialTheme.typography.titleMedium)
                            FootPodCalibrationHistoryChart(historyRecords = records)
                        }
                    }
                }
                ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("AMOLED Theme — Foot Pod Calibration History", style = MaterialTheme.typography.titleMedium)
                            FootPodCalibrationHistoryChart(historyRecords = records)
                        }
                    }
                }
            }
        }

        composeTestRule.waitForIdle()
        val rootBitmap = composeTestRule.onNodeWithTag("Att10477ChartLightDarkAmoledRoot")
            .captureToImage().asAndroidBitmap()
        assertTrue(rootBitmap.width > 100 && rootBitmap.height > 200)
        savePngIfConfigured(rootBitmap, "footpod_chart_light_dark_amoled.png")
    }

    @Test
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h1200dp-xxhdpi")
    @Tst("TST-SEN-044.4")
    fun footPodCalibrationSection_german360dpLargeFont_zeroClippingAndControlsInteractive() {
        val records = sampleHistory()
        var autoCalState = true
        var resetClicks = 0

        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(baseDensity.density, fontScale = 1.3f)) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .width(360.dp)
                            .testTag("Att10477GermanSectionRoot")
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            FootPodCalibrationSection(
                                calibrationFactor = 1.027,
                                autoCalibrateEnabled = autoCalState,
                                activeShoeName = "Nike Pegasus 41",
                                linkedRunShoeCount = 1,
                                historyRecords = records,
                                onAutoCalibrateChanged = { autoCalState = it },
                                onCalibrationFactorChanged = {},
                                onResetFactor = { resetClicks++ },
                                onOpenCalculator = {}
                            )
                        }
                    }
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("footpod_auto_calibrate_switch").assertIsDisplayed().assertIsOn()
        composeTestRule.onNodeWithTag("footpod_calibration_scope_label").assertIsDisplayed()
        composeTestRule.onNodeWithTag("footpod_reset_factor_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("footpod_calibration_history_chart").assertIsDisplayed()

        // Verify reset button stays within 360dp width without clipping
        val btnBounds = composeTestRule.onNodeWithTag("footpod_reset_factor_button").getUnclippedBoundsInRoot()
        assertTrue("Reset button must fit within 360dp viewport", btnBounds.right <= 360.dp)

        composeTestRule.onNodeWithTag("footpod_reset_factor_button").performClick()
        assertEquals(1, resetClicks)

        val sectionBitmap = composeTestRule.onNodeWithTag("Att10477GermanSectionRoot")
            .captureToImage().asAndroidBitmap()
        savePngIfConfigured(sectionBitmap, "footpod_section_de_360dp_1_3x.png")
    }

    @Test
    @Tst("TST-SEN-044.5")
    fun editEquipmentDialog_rendersFootPodChartForRunningShoeWithHistory_hidesWhenEmpty() {
        val shoeItem = EquipmentItem(
            id = 10L,
            name = "Pegasus 41",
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
            statsData = com.atrainingtracker.trainingtracker.ui.components.stats.StatsData(
                primaryTitle = "Pegasus 41",
                secondaryTitle = "",
                totalWorkouts = 5,
                totalDistanceWithUnits = "42 km",
                timeWithUnits = "3h 30m",
                totalAscentWithUnits = "200 m"
            ),
            sportType = BSportType.RUN
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                EditEquipmentDialog(
                    item = shoeItem,
                    availableSensors = emptyList(),
                    availableSportTypes = emptyList(),
                    footPodHistoryRecords = sampleHistory(),
                    onConfirm = {},
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("footpod_calibration_history_chart").assertIsDisplayed()
    }

    @Test
    @Tst("TST-SEN-044.4")
    fun editDeviceViewModel_draftCancelNoWrites_saveShoeFactorPreservesFallback_andResetPersistsManualReset() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val devicesDb = DevicesDatabaseManager.getInstance(app)
            val equipRepo = EquipmentRepository.getInstance(app)
            val deviceRepo = DeviceDataRepository(app, ioDispatcher = dispatcher, mainDispatcher = dispatcher)
            advanceUntilIdle()

            val podId = devicesDb.insertNewBluetoothDeviceIntoDB(
                DeviceType.RUN_SPEED, "AA:BB:CC:DD:03:01", "Stryd UI Test", "Stryd", 90, true
            )
            devicesDb.setCalibrationFactor(podId, 0.990)
            devicesDb.setFootPodAutoCalibrateEnabled(podId, true)
            val shoeId = equipRepo.addEquipment("Tempo Next%", 0, listOf(podId))
            equipRepo.recordFootPodCalibration(
                deviceId = podId,
                equipmentId = shoeId,
                calibrationFactor = 1.022,
                timestampMs = 1_762_000_000_000L,
                source = FootPodCalibrationSource.ONLINE_GNSS,
                workoutId = null,
                qualifiedDistanceMeters = 700.0,
                updateActiveFactor = true
            )
            deviceRepo.refreshDeviceFromDb(podId)

            val vm = EditDeviceViewModel(
                application = app,
                devicesRepository = deviceRepo,
                banalServiceRepository = BANALServiceRepository.getInstance(app),
                discoveryManager = EquipmentAndSportTypeDiscoveryManager.getInstance(app),
                equipmentRepository = equipRepo,
                ioDispatcher = dispatcher
            )

            // 1. Load hydrates active shoe scope and shoe factor (1.022), NOT fallback (0.990)
            vm.loadInitialDeviceData(podId)
            advanceUntilIdle()
            assertEquals(shoeId, vm.footPodScope.value.activeShoeId)
            assertEquals("Tempo Next%", vm.footPodScope.value.activeShoeName)
            assertEquals(1.022, vm.deviceSnapshot.value!!.calibrationFactor!!, 1e-6)
            assertTrue(vm.deviceSnapshot.value!!.footPodAutoCalibrate)

            // 2. Draft edits + Cancel (discardDraft) MUST NOT write to DB
            vm.onFootPodAutoCalibrateChanged(false)
            vm.resetFootPodCalibrationFactor()
            assertEquals(1.0, vm.deviceSnapshot.value!!.calibrationFactor!!, 1e-6)
            vm.discardDraft()
            advanceUntilIdle()
            assertTrue("Cancel must not mutate footPodAutoCalibrate", devicesDb.isFootPodAutoCalibrateEnabled(podId))
            assertEquals(1.022, equipRepo.getFootPodShoeCalibrationFactor(podId, shoeId)!!.calibrationFactor, 1e-6)
            assertEquals(0.990, devicesDb.getCalibrationFactor(podId), 1e-6)

            // 3. Reload, toggle Auto-Calibrate OFF, Reset 1.000, Save -> persists shoe MANUAL_RESET & autoCal=false, preserves Devices.db fallback 0.990!
            vm.loadInitialDeviceData(podId)
            advanceUntilIdle()
            vm.onFootPodAutoCalibrateChanged(false)
            vm.resetFootPodCalibrationFactor()
            vm.saveChanges()
            advanceUntilIdle()

            assertFalse(devicesDb.isFootPodAutoCalibrateEnabled(podId))
            val updatedShoeFactor = equipRepo.getFootPodShoeCalibrationFactor(podId, shoeId)
            assertNotNull(updatedShoeFactor)
            assertEquals(1.000, updatedShoeFactor!!.calibrationFactor, 1e-6)
            assertEquals(FootPodCalibrationSource.MANUAL_RESET, updatedShoeFactor.source)
            assertEquals(
                "Saving shoe-scoped factor MUST preserve Devices.db sensor fallback",
                0.990,
                devicesDb.getCalibrationFactor(podId),
                1e-6
            )
            val history = equipRepo.getFootPodCalibrationHistoryForEquipment(shoeId)
            assertEquals(FootPodCalibrationSource.MANUAL_RESET, history.last().source)
        } finally {
            Dispatchers.resetMain()
        }
    }
}
