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

package com.atrainingtracker.trainingtracker.zones

import com.atrainingtracker.trainingtracker.testing.Tst

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import com.atrainingtracker.trainingtracker.ui.components.WPrimeBatteryGaugeBar
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore.ZoneType
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.settings.ZoneDisplayOptions
import com.atrainingtracker.trainingtracker.ui.athleteprofile.AthleteMetricsRepository
import com.atrainingtracker.trainingtracker.ui.settings.zones.WPrimeZoneDisplaySection
import com.atrainingtracker.trainingtracker.ui.settings.zones.ZoneProfileTabContent
import com.atrainingtracker.trainingtracker.ui.settings.zones.ZonesSettingsViewModel
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.tracking.ScreenMode
import com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldState
import com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldView
import com.atrainingtracker.trainingtracker.ui.tracking.ViewSize
import com.atrainingtracker.trainingtracker.ui.tracking.WPrimeBatteryMath
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.io.FileOutputStream

/**
 * Behavioral Robolectric Compose UI & Rule 8.5 screenshot verification for W'bal
 * [ZoneDisplayOptions] inside `Power (Bike)` Zones Settings and [SensorFieldView]
 * (`REQ-UI-2783.3`, `REQ-UI-416.4`, `TST-UI-2783`, `TST-UI-379`, `ATT-9727`).
 */
// Traces to: REQ-UI-2783, REQ-UI-416, TST-UI-2783, TST-UI-379
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w420dp-h1800dp-xhdpi")
class ZonesSettingsWPrimeDisplayTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private val testScopes = mutableListOf<CoroutineScope>()

    @After
    fun tearDown() {
        testScopes.forEach { it.cancel() }
        testScopes.clear()
    }

    private fun createIsolatedViewModel(enableCriticalPower: Boolean): Pair<ZonesSettingsViewModel, SettingsDataStore> {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO).also { testScopes.add(it) }
        val settingsPb = tempFolder.newFile("settings_${System.nanoTime()}.preferences_pb")
        val settingsDs = SettingsDataStore.createForTesting(
            context = app,
            dataStore = PreferenceDataStoreFactory.create(scope = scope) { settingsPb },
            testScope = scope
        )
        val tuningPb = tempFolder.newFile("tuning_${System.nanoTime()}.preferences_pb")
        val tuningDs = TuningPreferencesDataStore.createForTesting(
            context = app,
            testScope = scope,
            dataStoreOverride = PreferenceDataStoreFactory.create(scope = scope) { tuningPb }
        )
        runBlocking(Dispatchers.IO) {
            tuningDs.saveTuningConfig(TuningConfig(enableCriticalPowerModel = enableCriticalPower))
        }
        val mockRepo = mockk<AthleteMetricsRepository>(relaxed = true)
        val vm = ZonesSettingsViewModel(
            application = app,
            savedStateHandle = SavedStateHandle(),
            dataStore = settingsDs,
            ioDispatcher = Dispatchers.IO,
            athleteMetricsRepository = mockRepo,
            tuningDataStoreOverride = tuningDs
        )
        // Wait for initial IO profile load BEFORE setContent so CircularProgressIndicator never spins during waitForIdle()
        runBlocking(Dispatchers.IO) {
            vm.allProfiles.first { it.isNotEmpty() }
        }
        return vm to settingsDs
    }

    @Test
    @Tst("TST-UI-2783")
    fun powerZonesTab_hidesWPrimeDisplaySection_whenCriticalPowerDisabled() {
        val (vm, _) = createIsolatedViewModel(enableCriticalPower = false)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                ZoneProfileTabContent(
                    zoneType = ZoneType.PWR_BIKE,
                    showCalculatorDialog = false,
                    onDismissCalculatorDialog = {},
                    viewModel = vm
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("WPrimeZoneDisplaySection").assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.w_prime_zone_display_title)).assertDoesNotExist()
    }

    @Test
    @Tst("TST-UI-2783")
    fun hrBikeTab_neverShowsWPrimeDisplaySection_evenWhenCriticalPowerEnabled() {
        val (vm, _) = createIsolatedViewModel(enableCriticalPower = true)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                ZoneProfileTabContent(
                    zoneType = ZoneType.HR_BIKE,
                    showCalculatorDialog = false,
                    onDismissCalculatorDialog = {},
                    viewModel = vm
                )
            }
        }
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            ShadowLooper.idleMainLooper()
            vm.tuningConfigFlow.value.enableCriticalPowerModel
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("WPrimeZoneDisplaySection").assertDoesNotExist()
    }

    @Test
    @Tst("TST-UI-2783")
    fun powerZonesTab_showsWPrimeDisplaySection_persistsTogglesAndApplyToAll_whenCriticalPowerEnabled() {
        val (vm, dataStore) = createIsolatedViewModel(enableCriticalPower = true)
        runBlocking(Dispatchers.IO) {
            dataStore.saveHrvZoneDisplayOptions(ZoneDisplayOptions(showGauge = true))
            dataStore.saveZoneDisplayOptions(ZoneType.PWR_BIKE, ZoneDisplayOptions(showThresholdMarkers = true))
        }

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                ZoneProfileTabContent(
                    zoneType = ZoneType.PWR_BIKE,
                    showCalculatorDialog = false,
                    onDismissCalculatorDialog = {},
                    viewModel = vm
                )
            }
        }
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            ShadowLooper.idleMainLooper()
            vm.tuningConfigFlow.value.enableCriticalPowerModel
        }
        composeTestRule.waitForIdle()

        // Section visible with W'bal title, 4 cue toggles (no gauge toggle), Apply to all, and 5 preview pills
        composeTestRule.onNodeWithTag("WPrimeZoneDisplaySection").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.w_prime_zone_display_title)).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.zone_display_gauge)).assertDoesNotExist()

        // 5 toggles in Power section + 4 toggles in W'bal section = 9 total switches
        val allSwitches = composeTestRule.onAllNodes(isToggleable())
        assertEquals(9, allSwitches.fetchSemanticsNodes().size)

        // Toggle W'bal Text Color (index 8 = 4th toggle of W'bal section)
        allSwitches[8].performScrollTo().performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            ShadowLooper.idleMainLooper()
            runBlocking(Dispatchers.IO) { dataStore.wPrimeZoneDisplayOptionsFlow.first().showTextColor }
        }
        assertTrue(runBlocking(Dispatchers.IO) { dataStore.wPrimeZoneDisplayOptionsFlow.first().showTextColor })
        assertFalse("PWR_BIKE must stay independent before Apply to all",
            runBlocking(Dispatchers.IO) { dataStore.getZoneDisplayOptionsFlow(ZoneType.PWR_BIKE).first().showTextColor })

        // Tap Apply to all in W'bal section -> syncs all 5 profiles while preserving HRV.showGauge & PWR threshold markers
        composeTestRule.onNodeWithTag("w_prime_zone_display_apply_all").performScrollTo().performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            ShadowLooper.idleMainLooper()
            runBlocking(Dispatchers.IO) { dataStore.snapshotFlow.first().hrRunDisplayOptions.showTextColor }
        }
        val synced = runBlocking(Dispatchers.IO) { dataStore.snapshotFlow.first() }
        assertTrue(synced.hrRunDisplayOptions.showTextColor)
        assertTrue(synced.hrBikeDisplayOptions.showTextColor)
        assertTrue(synced.pwrBikeDisplayOptions.showTextColor)
        assertTrue(synced.hrvDisplayOptions.showTextColor)
        assertTrue(synced.wPrimeDisplayOptions.showTextColor)
        assertTrue("HRV showGauge must stay preserved", synced.hrvDisplayOptions.showGauge)
        assertTrue("PWR_BIKE showThresholdMarkers must stay preserved", synced.pwrBikeDisplayOptions.showThresholdMarkers)
    }

    @Test
    @Tst("TST-UI-2783")
    fun sensorFieldView_wPrimeBal_respectsSideBarsAndClearsOnStale() {
        val activeBattery = WPrimeBatteryMath.calculateBatteryState(
            remainingKj = 3.5,
            totalKj = 20.0,
            timestampMs = 1_000L,
            nowMs = 1_000L
        )
        val staleBattery = WPrimeBatteryMath.calculateBatteryState(
            remainingKj = null,
            totalKj = 20.0,
            timestampMs = 0L,
            nowMs = 5_000L
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Active W'bal tile with both left and right bars enabled
                    SensorFieldView(
                        fieldState = SensorFieldState(
                            configHash = 1,
                            sensorFieldId = 1,
                            rowNr = 0,
                            colNr = 0,
                            viewSize = ViewSize.NORMAL,
                            label = "W'bal",
                            filterDescription = "",
                            value = "3.5",
                            units = "kJ",
                            zoneColor = activeBattery.batteryColor,
                            zoneDisplayOptions = ZoneDisplayOptions(
                                showBackground = true,
                                showLeftBar = true,
                                showRightBar = true,
                                showTextColor = true
                            ),
                            wPrimeBatteryState = activeBattery,
                            sensorType = SensorType.W_PRIME_BAL,
                            showValue = true,
                            showBar = true
                        ),
                        screenMode = ScreenMode.TRACKING,
                        modifier = Modifier.height(110.dp)
                    )
                    // Stale W'bal tile -> zoneColor = Color.Transparent -> zero side bars rendered
                    SensorFieldView(
                        fieldState = SensorFieldState(
                            configHash = 2,
                            sensorFieldId = 2,
                            rowNr = 1,
                            colNr = 0,
                            viewSize = ViewSize.NORMAL,
                            label = "W'bal",
                            filterDescription = "",
                            value = "--",
                            units = "kJ",
                            zoneColor = Color.Transparent,
                            zoneDisplayOptions = ZoneDisplayOptions(
                                showBackground = true,
                                showLeftBar = true,
                                showRightBar = true,
                                showTextColor = true
                            ),
                            wPrimeBatteryState = staleBattery,
                            sensorType = SensorType.W_PRIME_BAL,
                            showValue = true,
                            showBar = true
                        ),
                        screenMode = ScreenMode.TRACKING,
                        modifier = Modifier.height(110.dp)
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Strictly 1 left bar and 1 right bar (only from active tile; stale tile renders 0)
        assertEquals(1, composeTestRule.onAllNodesWithTag("sensor_field_left_zone_bar", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(1, composeTestRule.onAllNodesWithTag("sensor_field_right_zone_bar", useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    /**
     * Rule 8.5 Visual Self-Inspection Artifact: Light, Dark, and AMOLED Dark comparison of
     * `WPrimeZoneDisplaySection` (DE) alongside styled W'bal cockpit tiles (Normal, Critical Warning,
     * Depleted Warning, Stale fallback).
     */
    @Test
    @Tst("TST-UI-2783")
    @Config(sdk = [34], qualifiers = "de-rDE-w1280dp-h1400dp-xhdpi")
    fun captureWPrimeZoneDisplayAndCockpitPreview_LightDarkAmoled() {
        val sampleOpts = ZoneDisplayOptions(
            showBackground = true,
            showLeftBar = true,
            showRightBar = true,
            showTextColor = true
        )
        val normalBattery = WPrimeBatteryMath.calculateBatteryState(13.0, 20.0, 1_000L, 1_000L)
        val criticalBattery = WPrimeBatteryMath.calculateBatteryState(3.5, 20.0, 1_000L, 1_000L)
        val staleBattery = WPrimeBatteryMath.calculateBatteryState(null, 20.0, 0L, 5_000L)

        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .width(1200.dp)
                    .background(Color(0xFF777777))
                    .padding(12.dp)
                    .testTag("wprime_zone_display_theme_comparison"),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                listOf(
                    Triple(false, false, "Light Theme (DE)"),
                    Triple(true, false, "Dark Theme (DE)"),
                    Triple(true, true, "AMOLED Dark (DE)")
                ).forEach { (isDark, isAmoled, title) ->
                    ATrainingTrackerTheme(darkTheme = isDark, amoled = isAmoled, setWindowColors = false) {
                        Surface(
                            color = MaterialTheme.colorScheme.background,
                            modifier = Modifier.weight(1f)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                WPrimeZoneDisplaySection(
                                    displayOptions = sampleOpts,
                                    onUpdateDisplayOptions = {},
                                    onApplyToAll = {}
                                )
                                // Live cockpit parity: Critical (<25% warning border + Zone4 bars/tint/text)
                                SensorFieldView(
                                    fieldState = SensorFieldState(
                                        configHash = 10,
                                        sensorFieldId = 10,
                                        rowNr = 0,
                                        colNr = 0,
                                        viewSize = ViewSize.NORMAL,
                                        label = "W'bal",
                                        filterDescription = "Kritisch (18%)",
                                        value = "3.5",
                                        units = "kJ",
                                        zoneColor = criticalBattery.batteryColor,
                                        zoneDisplayOptions = sampleOpts,
                                        wPrimeBatteryState = criticalBattery,
                                        sensorType = SensorType.W_PRIME_BAL,
                                        showValue = true,
                                        showBar = true
                                    ),
                                    screenMode = ScreenMode.TRACKING,
                                    modifier = Modifier.height(112.dp)
                                )
                                // Live cockpit parity: Normal (65% Zone2 bars/tint, text default) + Stale side-by-side
                                Row(
                                    modifier = Modifier.fillMaxWidth().height(112.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    SensorFieldView(
                                        fieldState = SensorFieldState(
                                            configHash = 11,
                                            sensorFieldId = 11,
                                            rowNr = 1,
                                            colNr = 0,
                                            viewSize = ViewSize.NORMAL,
                                            label = "W'bal",
                                            filterDescription = "65%",
                                            value = "13.0",
                                            units = "kJ",
                                            zoneColor = normalBattery.batteryColor,
                                            zoneDisplayOptions = ZoneDisplayOptions(),
                                            wPrimeBatteryState = normalBattery,
                                            sensorType = SensorType.W_PRIME_BAL,
                                            showValue = true,
                                            showBar = true
                                        ),
                                        screenMode = ScreenMode.TRACKING,
                                        modifier = Modifier.weight(1f)
                                    )
                                    SensorFieldView(
                                        fieldState = SensorFieldState(
                                            configHash = 12,
                                            sensorFieldId = 12,
                                            rowNr = 1,
                                            colNr = 1,
                                            viewSize = ViewSize.NORMAL,
                                            label = "W'bal",
                                            filterDescription = "Stale",
                                            value = "--",
                                            units = "kJ",
                                            zoneColor = Color.Transparent,
                                            zoneDisplayOptions = sampleOpts,
                                            wPrimeBatteryState = staleBattery,
                                            sensorType = SensorType.W_PRIME_BAL,
                                            showValue = true,
                                            showBar = true
                                        ),
                                        screenMode = ScreenMode.TRACKING,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val bmp = composeTestRule.onNodeWithTag("wprime_zone_display_theme_comparison")
            .captureToImage()
            .asAndroidBitmap()
        val repoRoot = if (File("..", "docs/engineering/walkthroughs/img").exists()) File("..") else File(".")
        val outFile = File(repoRoot, "docs/engineering/walkthroughs/img/ATT-9727_wprime_cockpit_and_settings_preview.png")
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("Preview screenshot must exist and be non-empty", outFile.exists() && outFile.length() > 0)
    }

    @Test
    @Tst("TST-UI-2783")
    fun wPrimeBatteryGaugeBar_lightModeZone1_rendersCanonicalZone1Color() {
        // ATT-9794 / REQ-UI-416.2 / REQ-UI-416.3 / TST-UI-379.3:
        // Verify rendered Light-mode pixels at 90% W'bal use canonical TTColor.Zone1 (#7FFF00),
        // not darkened TTColor.Zone1StrokeLight (#4D9900).
        val zone1Battery = WPrimeBatteryMath.calculateBatteryState(
            remainingKj = 18.0,
            totalKj = 20.0,
            timestampMs = 1_000L,
            nowMs = 1_000L
        )
        assertEquals(TTColor.Zone1, zone1Battery.batteryColor)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    WPrimeBatteryGaugeBar(
                        state = zone1Battery,
                        modifier = Modifier
                            .width(240.dp)
                            .padding(8.dp)
                            .testTag("att9794_light_zone1_gauge")
                    )
                }
            }
        }
        composeTestRule.mainClock.advanceTimeBy(500L)
        composeTestRule.waitForIdle()

        val bitmap = composeTestRule.onNodeWithTag("att9794_light_zone1_gauge")
            .captureToImage()
            .asAndroidBitmap()

        val expectedZone1Argb = TTColor.Zone1.toArgb()
        val forbiddenLightStrokeArgb = androidx.compose.ui.graphics.Color(0xFF4D9900).toArgb()
        var zone1Pixels = 0
        var forbiddenStrokePixels = 0
        for (y in 0 until bitmap.height) {
            for (x in 0 until bitmap.width) {
                val pixel = bitmap.getPixel(x, y)
                if (pixel == expectedZone1Argb) {
                    zone1Pixels++
                } else if (pixel == forbiddenLightStrokeArgb) {
                    forbiddenStrokePixels++
                }
            }
        }

        assertTrue(
            "Light mode 90% W'bal gauge bar must render canonical TTColor.Zone1 (#7FFF00) pixels",
            zone1Pixels > 0
        )
        assertEquals(
            "Light mode 90% W'bal gauge bar must not render darkened Zone1StrokeLight (#4D9900)",
            0,
            forbiddenStrokePixels
        )
    }
}
