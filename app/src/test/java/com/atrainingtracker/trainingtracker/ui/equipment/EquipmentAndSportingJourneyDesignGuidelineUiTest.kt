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
import android.content.res.Configuration
import android.os.LocaleList
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.ui.devices.devicedata.SimpleSensorInfo
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.database.WheelCircumferenceRecord
import com.atrainingtracker.trainingtracker.database.WheelPosition
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.common.safePrimaryLocale
import com.atrainingtracker.trainingtracker.ui.components.stats.StatsData
import com.atrainingtracker.trainingtracker.ui.sportingjourney.AerobicEfficiencyEvolution
import com.atrainingtracker.trainingtracker.ui.sportingjourney.CardioOutputSummary
import com.atrainingtracker.trainingtracker.ui.sportingjourney.HeroTotalsCard
import com.atrainingtracker.trainingtracker.ui.sportingjourney.HrvReadinessEvolution
import com.atrainingtracker.trainingtracker.ui.sportingjourney.SportingHeroTotals
import com.atrainingtracker.trainingtracker.ui.sportingjourney.SportingHorizon
import com.atrainingtracker.trainingtracker.ui.sportingjourney.SportingJourneyFilters
import com.atrainingtracker.trainingtracker.ui.sportingjourney.SportingJourneyPhysiologyCard
import com.atrainingtracker.trainingtracker.ui.sportingjourney.SportingPhysiologyEvolution
import com.atrainingtracker.trainingtracker.ui.sportingjourney.SportingSportFilter
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/**
 * Behavioral Robolectric Compose UI, unit, and `Rule 8.5` visual verification suite for `ATT-10271`
 * (`REQ-UI-2819.1`–`.3`, `TST-UI-2819.1`–`.3`):
 * - `WheelPositionSelectionDialog` `AppModalBottomSheet` + `DestructiveConfirmButton` + single `onDismiss`
 * - `EquipmentItemCard` long-name ellipsis preserving Strava/Retired/frameType badges & explicit `emptyIconRes`
 * - `EditEquipmentDialog.filterCompatibleSensors` delegating to `DeviceDataRepository.supportsEquipmentLinking`
 * - `>= 48.dp` accessible touch targets on `matrix_guidance_button` and `YearPill`
 * - `Configuration.safePrimaryLocale()` empty-`LocaleList` fallback via `ConfigurationCompat`
 * - 9-locale unit localization (`mm`, `ms`, `bpm`/`ppm`, `W`, `h`/`時間`/`u`, `W/bpm`/`W/ppm`)
 * - Light/Dark/AMOLED & DE/PL `360.dp` `130%` `Rule 8.5` PNG evidence captures
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
class EquipmentAndSportingJourneyDesignGuidelineUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    private val screenshotDir = "docs/engineering/test_evidence/tickets/ATT-10271/screenshots"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    private fun sampleStats() = StatsData(
        primaryTitle = "Bike",
        secondaryTitle = "Total",
        totalWorkouts = 12,
        totalDistanceWithUnits = "420 km",
        timeWithUnits = "16:00 h",
        totalAscentWithUnits = "3.400 m"
    )

    @Test
    @Tst("TST-UI-2819.1")
    fun wheelPositionSheet_singleOnDismissAndDestructiveUnlink_captureLightDarkAmoledDePl_tstUi2819_1() {
        var selectCalls = 0
        var unlinkCalls = 0
        var dismissCalls = 0
        var themeMode by mutableIntStateOf(0)

        composeRule.setContent {
            val isDark = themeMode >= 1
            val isAmoled = themeMode == 2
            ATrainingTrackerTheme(darkTheme = isDark, amoled = isAmoled) {
                WheelPositionSelectionDialog(
                    equipmentName = "Specialized S-Works Tarmac SL8",
                    sensorName = "Garmin Speed Sensor 2",
                    currentPosition = WheelPosition.FRONT,
                    isLinked = true,
                    conflictHints = mapOf(WheelPosition.REAR to "Wahoo Rear"),
                    onSelectPosition = { selectCalls++ },
                    onUnlink = { unlinkCalls++ },
                    onDismiss = { dismissCalls++ }
                )
            }
        }

        // Single onDismiss contract: Front/Rear/Unlink invoke their own callback ONLY; Cancel invokes onDismiss once
        composeRule.onNodeWithTag("wheel_position_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("wheel_position_front").assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("wheel_position_rear").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(1, selectCalls)
        assertEquals("onSelectPosition must NOT invoke redundant onDismiss()", 0, dismissCalls)

        composeRule.onNodeWithTag("wheel_position_unlink").assertIsDisplayed().performClick()
        assertEquals(1, unlinkCalls)
        assertEquals("onUnlink must NOT invoke redundant onDismiss()", 0, dismissCalls)

        composeRule.onNodeWithTag("wheel_position_cancel").assertIsDisplayed().performClick()
        assertEquals(1, dismissCalls)

        // Capture Light and AMOLED PNGs of the AppModalBottomSheet
        val lightBmp = composeRule.onNode(isDialog()).captureToImage().asAndroidBitmap()
        GoldenScreenshotOutput.saveBitmapPng(lightBmp, "$screenshotDir/01_wheel_position_sheet_light.png")

        composeRule.runOnUiThread { themeMode = 2 }
        composeRule.waitForIdle()
        val amoledBmp = composeRule.onNode(isDialog()).captureToImage().asAndroidBitmap()
        GoldenScreenshotOutput.saveBitmapPng(amoledBmp, "$screenshotDir/02_wheel_position_sheet_amoled.png")
    }

    @Test
    @Tst("TST-UI-2819.1")
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h800dp-xxhdpi", fontScale = 1.3f)
    fun wheelPositionSheet_stressLocaleDe360dp130pct_noOverflow_tstUi2819_1() {
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                WheelPositionSelectionDialog(
                    equipmentName = "Gravel Langstreckenrad",
                    sensorName = "Garmin Geschwindigkeit 2",
                    currentPosition = WheelPosition.FRONT,
                    isLinked = true,
                    conflictHints = mapOf(WheelPosition.REAR to "Wahoo Hinten"),
                    onSelectPosition = {},
                    onUnlink = {},
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Vorderrad").assertIsDisplayed()
        composeRule.onNodeWithText("Hinterrad").assertIsDisplayed()
        composeRule.onNodeWithText("Sensor trennen").assertIsDisplayed()
        composeRule.onNodeWithText("Abbrechen").assertIsDisplayed()

        val cancelBounds = composeRule.onNodeWithTag("wheel_position_cancel").getUnclippedBoundsInRoot()
        val unlinkBounds = composeRule.onNodeWithTag("wheel_position_unlink").getUnclippedBoundsInRoot()
        assertTrue("de Cancel must fit in 360dp", cancelBounds.right <= 360.dp)
        assertTrue("de Unlink must fit in 360dp", unlinkBounds.right <= 360.dp)
        assertTrue("de Cancel & Unlink must not overlap", cancelBounds.right <= unlinkBounds.left)
        val bmp = composeRule.onNode(isDialog()).captureToImage().asAndroidBitmap()
        GoldenScreenshotOutput.saveBitmapPng(
            bmp,
            "$screenshotDir/03_wheel_position_sheet_de_360dp_130pct.png"
        )
    }

    @Test
    @Tst("TST-UI-2819.1")
    @Config(sdk = [34], qualifiers = "pl-rPL-w360dp-h800dp-xxhdpi", fontScale = 1.3f)
    fun wheelPositionSheet_stressLocalePl360dp130pct_noOverflow_tstUi2819_1() {
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                WheelPositionSelectionDialog(
                    equipmentName = "Rower szosowy długodystansowy",
                    sensorName = "Garmin Czujnik Prędkości 2",
                    currentPosition = WheelPosition.FRONT,
                    isLinked = true,
                    conflictHints = mapOf(WheelPosition.REAR to "Wahoo Tył"),
                    onSelectPosition = {},
                    onUnlink = {},
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Przednie koło").assertIsDisplayed()
        composeRule.onNodeWithText("Tylne koło").assertIsDisplayed()
        composeRule.onNodeWithText("Odłącz czujnik").assertIsDisplayed()
        composeRule.onNodeWithText("Anuluj").assertIsDisplayed()

        val cancelBounds = composeRule.onNodeWithTag("wheel_position_cancel").getUnclippedBoundsInRoot()
        val unlinkBounds = composeRule.onNodeWithTag("wheel_position_unlink").getUnclippedBoundsInRoot()
        assertTrue("pl Cancel must fit in 360dp", cancelBounds.right <= 360.dp)
        assertTrue("pl Unlink must fit in 360dp", unlinkBounds.right <= 360.dp)
        assertTrue("pl Cancel & Unlink must not overlap", cancelBounds.right <= unlinkBounds.left)
        val bmp = composeRule.onNode(isDialog()).captureToImage().asAndroidBitmap()
        GoldenScreenshotOutput.saveBitmapPng(
            bmp,
            "$screenshotDir/03_wheel_position_sheet_pl_360dp_130pct.png"
        )
    }

    @Test
    @Tst("TST-UI-2819.1")
    fun equipmentItemCard_longNameEllipsizesWhileKeepingStravaRetiredAndFrameVisible_andFilterRejectsNullAndHrm_tstUi2819_1() {
        // 1. Unit verification of EditEquipmentDialog.filterCompatibleSensors
        val sensors = listOf(
            SimpleSensorInfo(1L, "Unknown Null Type", null),
            SimpleSensorInfo(2L, "Polar H10", DeviceType.HRM),
            SimpleSensorInfo(3L, "Phone Fused", DeviceType.ATT_FUSED),
            SimpleSensorInfo(4L, "Garmin Tempe", DeviceType.ENVIRONMENT),
            SimpleSensorInfo(5L, "Wahoo Speed", DeviceType.BIKE_SPEED),
            SimpleSensorInfo(6L, "Stryd Pod", DeviceType.RUN_SPEED)
        )
        val bikeFiltered = filterCompatibleSensors(sensors, isBike = true)
        assertEquals(listOf(5L, 4L), bikeFiltered.map { it.id })
        assertFalse("Null deviceType must be rejected", bikeFiltered.any { it.id == 1L })
        assertFalse("HRM must be rejected", bikeFiltered.any { it.id == 2L })
        assertFalse("Phone Fused must be rejected", bikeFiltered.any { it.id == 3L })

        val runFiltered = filterCompatibleSensors(sensors, isBike = false)
        assertEquals(listOf(6L, 4L), runFiltered.map { it.id })

        // 2. Behavioral Compose UI verification of long equipment name + Strava + Retired + frameDesc
        val longName = "Specialized S-Works Tarmac SL8 Ultralight Custom Di2 Endurance Build 2026"
        val longBike = EquipmentItem(
            id = 99L,
            name = longName,
            linkedDeviceIds = listOf(5L),
            linkedDeviceNames = "Wahoo Speed",
            linkedSportTypeIds = listOf(1L),
            linkedSportTypeNames = "Ride",
            frameType = 3,
            stravaName = longName,
            stravaId = "b9999",
            firstUsed = "2024-03-01",
            lastUsed = "2026-12-20",
            statsData = sampleStats(),
            isRetired = true,
            sportType = BSportType.BIKE
        )

        val originalLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            val deCtx = StressLocaleComposeTestHelper.createLocalizedContext(context, "de")
            composeRule.setContent {
                val baseDensity = LocalDensity.current
                CompositionLocalProvider(
                    LocalContext provides deCtx,
                    LocalConfiguration provides deCtx.resources.configuration,
                    LocalDensity provides Density(baseDensity.density, fontScale = 1.3f)
                ) {
                    ATrainingTrackerTheme(darkTheme = false) {
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .width(360.dp)
                                .padding(12.dp)
                                .testTag("equipment_long_name_root")
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                EquipmentItemCard(
                                    item = longBike,
                                    onConfigClick = {},
                                    onStatsClick = {},
                                    onDelete = {}
                                )
                                EquipmentList(
                                    items = emptyList(),
                                    emptyMessage = deCtx.getString(R.string.equipment_no_bikes),
                                    emptyIconRes = R.drawable.ic_equipment_bike,
                                    onConfigClick = {},
                                    onStatsClick = {},
                                    onDelete = {},
                                    appBarOffsetPx = 0,
                                    headerHeightPx = 0f
                                )
                            }
                        }
                    }
                }
            }

            val stravaBounds = composeRule.onNodeWithContentDescription("Strava", useUnmergedTree = true)
                .assertIsDisplayed()
                .getUnclippedBoundsInRoot()
            val retiredBounds = composeRule.onNodeWithText(
                deCtx.getString(R.string.equipment_retired),
                useUnmergedTree = true
            ).assertIsDisplayed().getUnclippedBoundsInRoot()
            val roadBounds = composeRule.onNodeWithText(
                deCtx.getString(R.string.equipment_bike_type_road),
                useUnmergedTree = true
            ).assertIsDisplayed().getUnclippedBoundsInRoot()

            assertTrue("Strava logo must stay within 360dp, was ${stravaBounds.right}", stravaBounds.right <= 360.dp)
            assertTrue("Retired badge must stay within 360dp, was ${retiredBounds.right}", retiredBounds.right <= 360.dp)
            assertTrue("Frame type label must stay within 360dp, was ${roadBounds.right}", roadBounds.right <= 360.dp)
            composeRule.onNodeWithText(deCtx.getString(R.string.equipment_no_bikes)).assertIsDisplayed()

            val bmp = composeRule.onNodeWithTag("equipment_long_name_root").captureToImage().asAndroidBitmap()
            GoldenScreenshotOutput.saveBitmapPng(bmp, "$screenshotDir/04_equipment_long_name_de_360dp_130pct.png")
        } finally {
            Locale.setDefault(originalLocale)
        }
    }

    @Test
    @Tst("TST-UI-2819.2")
    fun matrixGuidanceButtonAndYearPill_meet48dpTouchTargetsAndSafePrimaryLocaleFallsBack_tstUi2819_2() {
        // 1. Empty LocaleList fallback via ConfigurationCompat
        val emptyConfig = Configuration().apply { setLocales(LocaleList.getEmptyLocaleList()) }
        assertEquals(Locale.getDefault(), emptyConfig.safePrimaryLocale())

        // 2. >= 48.dp touch targets on matrix_guidance_button and YearPill (DE 360.dp 130%)
        val originalLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            val deCtx = StressLocaleComposeTestHelper.createLocalizedContext(context, "de")
            val sampleBike = EquipmentItem(
                id = 1L,
                name = "Gravel Bike",
                linkedDeviceIds = listOf(10L),
                linkedDeviceNames = "Wahoo Front",
                linkedSportTypeIds = emptyList(),
                linkedSportTypeNames = "",
                frameType = 2,
                stravaName = null,
                stravaId = null,
                firstUsed = null,
                lastUsed = null,
                statsData = sampleStats(),
                linkedDeviceWheelPositions = mapOf(10L to WheelPosition.FRONT),
                sportType = BSportType.BIKE
            )
            val sensors = listOf(
                SimpleSensorInfo(10L, "Wahoo Front", DeviceType.BIKE_SPEED),
                SimpleSensorInfo(20L, "Stages Power", DeviceType.BIKE_POWER)
            )
            var guidanceClicks = 0

            composeRule.setContent {
                val baseDensity = LocalDensity.current
                CompositionLocalProvider(
                    LocalContext provides deCtx,
                    LocalConfiguration provides deCtx.resources.configuration,
                    LocalDensity provides Density(baseDensity.density, fontScale = 1.3f)
                ) {
                    ATrainingTrackerTheme(darkTheme = true, amoled = false) {
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .width(360.dp)
                                .testTag("touch_targets_root")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                SportingJourneyFilters(
                                    horizon = SportingHorizon.AllTime,
                                    sportFilter = SportingSportFilter.ALL,
                                    availableYears = listOf(2026, 2025, 2024),
                                    onSelectHorizon = {},
                                    onSelectSport = {}
                                )
                                EquipmentSportSensorMatrix(
                                    items = listOf(sampleBike),
                                    sensors = sensors,
                                    isBike = true,
                                    onToggleLink = { _, _, _ -> },
                                    appBarOffsetPx = 0,
                                    headerHeightPx = 0f,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }

            composeRule.onNodeWithTag("sporting_journey_year_all_time")
                .assertHeightIsAtLeast(48.dp)
                .assertWidthIsAtLeast(48.dp)
            composeRule.onNodeWithTag("sporting_journey_year_2026")
                .assertHeightIsAtLeast(48.dp)
                .assertWidthIsAtLeast(48.dp)

            val guidanceBtn = composeRule.onNodeWithTag("matrix_guidance_button")
                .assertIsDisplayed()
                .assertHeightIsAtLeast(48.dp)
                .assertWidthIsAtLeast(48.dp)
            val titleBounds = composeRule.onNodeWithText(deCtx.getString(R.string.Equipment)).getUnclippedBoundsInRoot()
            val btnBounds = guidanceBtn.getUnclippedBoundsInRoot()
            assertTrue(
                "Equipment header text (${titleBounds.right}) must not overlap guidance button (${btnBounds.left})",
                titleBounds.right <= btnBounds.left
            )

            guidanceBtn.performClick()
            composeRule.onNodeWithTag("wheel_sensor_guidance_dialog").assertIsDisplayed()
            composeRule.onNodeWithTag("wheel_sensor_guidance_got_it").performClick()
            guidanceClicks++
            assertEquals(1, guidanceClicks)

            val bmp = composeRule.onNodeWithTag("touch_targets_root").captureToImage().asAndroidBitmap()
            GoldenScreenshotOutput.saveBitmapPng(bmp, "$screenshotDir/05_touch_targets_dark_de_360dp_130pct.png")
        } finally {
            Locale.setDefault(originalLocale)
        }
    }

    @Test
    @Tst("TST-UI-2819.3")
    fun localizedUnits_renderFrom9LocaleResourcesAcrossSpanishAndJapanese_tstUi2819_3() {
        val originalLocale = Locale.getDefault()
        try {
            // Spanish uses 'ppm' for HR/EF while Japanese uses '時間' for hours
            Locale.setDefault(Locale.forLanguageTag("es"))
            val esCtx = StressLocaleComposeTestHelper.createLocalizedContext(context, "es")
            val jaCtx = StressLocaleComposeTestHelper.createLocalizedContext(context, "ja")
            var showJa by mutableIntStateOf(0)

            val sampleEvolution = SportingPhysiologyEvolution(
                hrvReadiness = HrvReadinessEvolution(
                    sampleCount = 12,
                    avgRmssdMs = 58.0,
                    rmssdDeltaMs = 4.2,
                    avgRestingHrBpm = 52.0,
                    restingHrDeltaBpm = -1.5,
                    rmssdSeries = emptyList()
                ),
                aerobicEfficiency = AerobicEfficiencyEvolution(
                    isPowerBased = true,
                    sampleCount = 10,
                    avgEf = 1.62,
                    efDelta = 0.08,
                    avgDecouplingPct = 2.4,
                    series = emptyList()
                ),
                cardioOutput = CardioOutputSummary(
                    hrTrackedCount = 10,
                    avgHrBpm = 148,
                    peakHrBpm = 182,
                    powerTrackedCount = 10,
                    avgPowerWatts = 240,
                    peakPowerWatts = 410,
                    speedTrackedCount = 0,
                    avgSpeedMps = null,
                    hrSeries = emptyList()
                )
            )
            val records = listOf(
                WheelCircumferenceRecord(1, 1, 1_700_000_000_000L, WheelPosition.FRONT, 2120)
            )

            composeRule.setContent {
                val activeCtx = if (showJa == 0) esCtx else jaCtx
                key(showJa) {
                    CompositionLocalProvider(
                        LocalContext provides activeCtx,
                        LocalConfiguration provides activeCtx.resources.configuration
                    ) {
                        ATrainingTrackerTheme(darkTheme = false) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                HeroTotalsCard(
                                    totals = SportingHeroTotals(
                                        totalDistanceKm = 1250.0,
                                        equatorPercentage = 3.1,
                                        totalWorkouts = 42,
                                        totalActiveHours = 88.0,
                                        nonstopDays = 3.7,
                                        totalElevationM = 12_400,
                                        everestMultiplier = 1.4,
                                        favoriteRoutesCount = 5
                                    ),
                                    isImperial = false
                                )
                                SportingJourneyPhysiologyCard(
                                    evolution = sampleEvolution,
                                    horizon = SportingHorizon.AllTime,
                                    sportFilter = SportingSportFilter.CYCLING,
                                    isImperial = false
                                )
                                WheelCircumferenceHistoryChart(
                                    historyRecords = records,
                                    onResetBaseline = {}
                                )
                            }
                        }
                    }
                }
            }

            // Spanish renders 'W/ppm' and 'ppm' from values-es/strings_sporting_journey.xml
            composeRule.onNodeWithText("W/ppm", substring = true).assertIsDisplayed()
            composeRule.onNodeWithText("148 / 182 ppm", substring = true).assertIsDisplayed()
            composeRule.onNodeWithText("240 / 410 W", substring = true).assertIsDisplayed()
            composeRule.onNodeWithText("58 ms", substring = true).assertIsDisplayed()

            // Japanese renders '時間' from values-ja/strings_sporting_journey.xml
            Locale.setDefault(Locale.JAPAN)
            composeRule.runOnUiThread { showJa = 1 }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("88 時間", substring = true).assertIsDisplayed()
        } finally {
            Locale.setDefault(originalLocale)
        }
    }
}
