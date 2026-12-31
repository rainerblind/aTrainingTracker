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

package com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.WorkoutDetailPreferences
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.RunningDynamicsMetricRange
import com.atrainingtracker.trainingtracker.ui.aftermath.RunningDynamicsSummary
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailSectionAvailability
import com.atrainingtracker.trainingtracker.ui.aftermath.fromWorkoutState
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailSectionType
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabConfig
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabPreset
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabbedContent
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneCardDisplayMode
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.AmoledDarkColorScheme
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDateTime
import java.util.Locale

/**
 * Behavioral unit & Robolectric Compose UI verification suite for Aftermath [RunningDynamicsSummary],
 * [RunningDynamicsSummaryCard], `v6| -> v7|` tab config migration, strict cycling/zero-data gating,
 * and Rule 8.5 Light/Dark/AMOLED & `en`/`de`/`pl` stress-locale screenshots (`ATT-8194`, `REQ-REV-029`,
 * `TST-REV-029.1`..`TST-REV-029.3`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class RunningDynamicsSummaryCardUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun sampleWorkoutData(
        id: Long = 101L,
        bSportType: BSportType = BSportType.RUN,
        rdSummary: RunningDynamicsSummary? = null
    ): WorkoutData = WorkoutData(
        id = id,
        finished = true,
        fileBaseName = "run_rd_test",
        workoutName = "Morning Tempo Run",
        sportId = 1L,
        sportName = if (bSportType == BSportType.BIKE) "Bike" else "Run",
        bSportType = bSportType,
        startTimeS = 1796000000L,
        formattedDate = "2026-12-11",
        formattedTime = "07:30",
        localDateTime = LocalDateTime.of(2026, 12, 11, 7, 30),
        equipmentName = "Vaporfly",
        equipmentId = 1L,
        commute = false,
        trainer = false,
        mapPolyline = "",
        encodedAltitudes = "",
        encodedDistances = "",
        uploadToStrava = 0,
        totalDistance = 10_000.0,
        maxDisplacement = 4_500.0,
        activeTimeSec = 2700L,
        totalTimeSec = 2760L,
        avgSpeedMps = 3.70,
        ascentMeters = 85L,
        descentMeters = 82L,
        minAltitude = 510.0,
        maxAltitude = 555.0,
        description = null,
        goal = null,
        method = null,
        stravaSportName = if (bSportType == BSportType.BIKE) "Ride" else "Run",
        runningDynamicsSummary = rdSummary
    )

    private fun fullSampleSummary(): RunningDynamicsSummary = RunningDynamicsSummary(
        stepLengthM = RunningDynamicsMetricRange(avg = 1.18, min = 0.94, max = 1.34),
        verticalOscillationCm = RunningDynamicsMetricRange(avg = 7.6, min = 6.2, max = 9.1),
        verticalRatioPct = RunningDynamicsMetricRange(avg = 6.4, min = 5.4, max = 8.1),
        groundContactTimeMs = RunningDynamicsMetricRange(avg = 232.0, min = 204.0, max = 268.0),
        groundContactBalancePct = RunningDynamicsMetricRange(avg = 51.8, min = 49.4, max = 52.6)
    )

    @Test
    @Tst("TST-REV-029.1")
    fun summaryResolution_extractsValidBoundsAndStrictlySuppressesCyclingAndEmptyWorkouts() {
        val extrema = mapOf(
            (SensorType.STEP_LENGTH to ExtremaType.AVG) to 1.20,
            (SensorType.STEP_LENGTH to ExtremaType.MIN) to 0.95,
            (SensorType.STEP_LENGTH to ExtremaType.MAX) to 1.38,
            (SensorType.VERTICAL_OSCILLATION to ExtremaType.AVG) to 7.8,
            (SensorType.VERTICAL_OSCILLATION to ExtremaType.MIN) to 6.5,
            (SensorType.VERTICAL_OSCILLATION to ExtremaType.MAX) to 9.0,
            (SensorType.GROUND_CONTACT_TIME to ExtremaType.AVG) to 235.0,
            (SensorType.GROUND_CONTACT_TIME to ExtremaType.MIN) to 210.0,
            (SensorType.GROUND_CONTACT_TIME to ExtremaType.MAX) to 265.0,
            (SensorType.GROUND_CONTACT_BALANCE to ExtremaType.AVG) to 51.7,
            (SensorType.GROUND_CONTACT_BALANCE to ExtremaType.MIN) to 49.8,
            (SensorType.GROUND_CONTACT_BALANCE to ExtremaType.MAX) to 52.5
        )
        val runSummary = RunningDynamicsSummary.fromExtrema(BSportType.RUN) { s, t -> extrema[s to t] }
        assertNotNull(runSummary)
        assertEquals(1.20, runSummary!!.stepLengthM!!.avg!!, 0.001)
        assertEquals(7.8, runSummary.verticalOscillationCm!!.avg!!, 0.001)
        // Automatic Vertical Ratio derivation when explicit VR extrema is absent: 7.8 / 1.20 = 6.5%
        assertNotNull(runSummary.verticalRatioPct)
        assertEquals(6.5, runSummary.verticalRatioPct!!.avg!!, 0.01)
        assertEquals(235.0, runSummary.groundContactTimeMs!!.avg!!, 0.001)
        assertEquals(51.7, runSummary.groundContactBalancePct!!.avg!!, 0.001)

        // Cycling workout MUST return null even if rogue RD extrema exist
        assertNull(RunningDynamicsSummary.fromExtrema(BSportType.BIKE) { s, t -> extrema[s to t] })

        // Running workout with zero/invalid RD data MUST return null
        assertNull(RunningDynamicsSummary.fromExtrema(BSportType.RUN) { _, _ -> null })
        assertNull(RunningDynamicsSummary.fromExtrema(BSportType.RUN) { _, _ -> Double.NaN })

        // PathPoint fallback derives valid summary on RUN, returns null on BIKE
        val rdPath = listOf(
            PathPoint(
                distance = 0.0, latLng = LatLng(48.1, 11.5), timeSec = 0L,
                verticalOscillationCm = 7.4, groundContactTimeMs = 228.0,
                stepLengthM = 1.15, verticalRatioPct = 6.4, groundContactBalancePct = 50.2
            ),
            PathPoint(
                distance = 500.0, latLng = LatLng(48.104, 11.5), timeSec = 130L,
                verticalOscillationCm = 8.2, groundContactTimeMs = 244.0,
                stepLengthM = 1.21, verticalRatioPct = 6.8, groundContactBalancePct = 51.6
            )
        )
        val pathSummary = RunningDynamicsSummary.fromPathPoints(BSportType.RUN, rdPath)
        assertNotNull(pathSummary)
        val pathVo = requireNotNull(pathSummary?.verticalOscillationCm)
        assertEquals(7.8, requireNotNull(pathVo.avg), 0.001)
        assertEquals(7.4, requireNotNull(pathVo.min), 0.001)
        assertEquals(8.2, requireNotNull(pathVo.max), 0.001)
        assertNull(RunningDynamicsSummary.fromPathPoints(BSportType.BIKE, rdPath))
    }

    @Test
    @Tst("TST-REV-029.2")
    fun tabConfigV7Migration_injectsRunningDynamicsAndHonorsRemovalAndAutoHiding() {
        // Legacy v6| config auto-migrates RUNNING_DYNAMICS right after DETAILS in tab_overview
        val legacyV6 = "v6|tab_overview:OVERVIEW::RPE_AND_FEEL,DETAILS,PHOTOS,DESCRIPTION,EXTREMA,EXPORT_STATUS;tab_map_graphs:MAP_AND_GRAPHS::MAP,CHARTS"
        val migrated = WorkoutDetailTabConfig.deserializeTabs(legacyV6)
        val overviewSections = migrated.first { it.id == "tab_overview" }.sections
        assertEquals(WorkoutDetailSectionType.DETAILS, overviewSections[1])
        assertEquals(WorkoutDetailSectionType.RUNNING_DYNAMICS, overviewSections[2])

        // Removing RUNNING_DYNAMICS and serializing under v7| persists user removal
        val removed = WorkoutDetailTabConfig.toggleSectionInTab(migrated, 0, WorkoutDetailSectionType.RUNNING_DYNAMICS)
        val wireV7 = WorkoutDetailTabConfig.serializeTabs(removed)
        assertTrue("Expected v7| prefix", wireV7.startsWith("v7|"))
        val reloaded = WorkoutDetailTabConfig.deserializeTabs(wireV7)
        assertFalse(reloaded.any { WorkoutDetailSectionType.RUNNING_DYNAMICS in it.sections })

        // Custom tab holding only RUNNING_DYNAMICS hides when hasRunningDynamics == false
        val customTabs = listOf(
            WorkoutDetailTabConfig("tab_overview", WorkoutDetailTabPreset.OVERVIEW, "", listOf(WorkoutDetailSectionType.DETAILS)),
            WorkoutDetailTabConfig("tab_rd", WorkoutDetailTabPreset.CUSTOM, "Biomechanics", listOf(WorkoutDetailSectionType.RUNNING_DYNAMICS))
        )
        val noRdAvailability = WorkoutDetailSectionAvailability(hasDetails = true, hasRunningDynamics = false)
        assertEquals(
            listOf("tab_overview"),
            WorkoutDetailTabConfig.filterVisibleWorkoutDetailTabs(customTabs, noRdAvailability).map { it.id }
        )
        val withRdAvailability = WorkoutDetailSectionAvailability(hasDetails = true, hasRunningDynamics = true)
        assertEquals(
            listOf("tab_overview", "tab_rd"),
            WorkoutDetailTabConfig.filterVisibleWorkoutDetailTabs(customTabs, withRdAvailability).map { it.id }
        )
    }

    @Test
    @Tst("TST-REV-029.3")
    fun aftermathTabbedContent_showsCardForRdRunAndHidesCompletelyForCyclingAndNonRdRun() {
        val rdRun = sampleWorkoutData(id = 201L, bSportType = BSportType.RUN, rdSummary = fullSampleSummary())
        val plainRun = sampleWorkoutData(id = 202L, bSportType = BSportType.RUN, rdSummary = null)
        val bikeWithRogueRd = sampleWorkoutData(id = 203L, bSportType = BSportType.BIKE, rdSummary = fullSampleSummary())

        var activeWorkout by mutableStateOf(rdRun)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                val availability = WorkoutDetailSectionAvailability.fromWorkoutState(
                    workoutData = activeWorkout,
                    showMap = false,
                    hasGpsTrack = false,
                    hasTracklessAltitude = false,
                    hasAltitudeData = false,
                    hasTelemetrySeries = false,
                    hasZonesData = false,
                    hasLapsData = false,
                    hasPhotos = false
                )
                WorkoutDetailTabbedContent(
                    workoutData = activeWorkout,
                    tabs = WorkoutDetailTabConfig.DEFAULT_TABS,
                    availability = availability,
                    detailPreferences = WorkoutDetailPreferences(showPhotoAddButton = false),
                    tuningConfig = TuningConfig(
                        showStepLength = true,
                        showVerticalOscillation = true,
                        showGroundContactTime = true,
                        showVerticalRatio = true,
                        showGroundContactBalance = true
                    ),
                    activeScrubPath = null,
                    hasAltitudeData = false,
                    splitChartData = null,
                    selectedLapNr = null,
                    onSelectLapNr = {},
                    hrZoneDistribution = null,
                    powerZoneDistribution = null,
                    effectiveHrZoneDisplayMode = ZoneCardDisplayMode.COLUMNS,
                    effectivePowerZoneDisplayMode = ZoneCardDisplayMode.COLUMNS,
                    onHrZoneDisplayModeChange = {},
                    onPowerZoneDisplayModeChange = {},
                    useStatusBarsPadding = false,
                    onClusterClick = null,
                    onEditWorkout = null,
                    headerActions = {},
                    onOpenTabsConfig = {},
                    mapContent = {},
                    mapOverlay = {},
                    photosOverride = emptyList()
                )
            }
        }
        composeTestRule.waitForIdle()

        // 1. Running workout WITH Running Dynamics -> card visible + collapsible
        composeTestRule.onNodeWithTag("running_dynamics_summary_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("running_dynamics_summary_body").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rd_tile_step_length").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rd_tile_vertical_oscillation").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rd_tile_vertical_ratio").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rd_tile_ground_contact_time").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rd_gct_balance_section").assertIsDisplayed()

        // Collapse and expand toggle works interactively
        composeTestRule.onNodeWithTag("running_dynamics_toggle_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("running_dynamics_summary_body").assertDoesNotExist()
        composeTestRule.onNodeWithTag("running_dynamics_toggle_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("running_dynamics_summary_body").assertIsDisplayed()

        // 2. Running workout WITHOUT Running Dynamics -> completely hidden
        composeTestRule.runOnIdle { activeWorkout = plainRun }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("running_dynamics_summary_card").assertDoesNotExist()

        // 3. Cycling workout (even if summary object passed) -> strictly hidden
        composeTestRule.runOnIdle { activeWorkout = bikeWithRogueRd }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("running_dynamics_summary_card").assertDoesNotExist()
    }

    @Test
    @Tst("TST-REV-029.3")
    fun summaryCard_rendersCrisplyAcrossLightDarkAmoledAndStressLocales() {
        val summary = fullSampleSummary()

        @Composable
        fun SummaryCardHarness(
            locale: Locale,
            fontScale: Float,
            darkTheme: Boolean,
            amoled: Boolean,
            unit: MyUnits,
            rootTag: String
        ) {
            val baseConfig = LocalConfiguration.current
            val localizedConfig = Configuration(baseConfig).apply {
                setLocales(LocaleList(locale))
            }
            val baseDensity = LocalDensity.current
            val baseContext = ApplicationProvider.getApplicationContext<Context>()
            val localizedContext = baseContext.createConfigurationContext(localizedConfig)
            CompositionLocalProvider(
                LocalConfiguration provides localizedConfig,
                LocalDensity provides Density(baseDensity.density, fontScale),
                androidx.compose.ui.platform.LocalContext provides localizedContext
            ) {
                val content: @Composable () -> Unit = {
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier
                            .width(360.dp)
                            .testTag(rootTag)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp)
                        ) {
                            RunningDynamicsSummaryCard(
                                summary = summary,
                                workoutId = 1L,
                                unitOverride = unit
                            )
                        }
                    }
                }
                if (amoled) {
                    MaterialTheme(colorScheme = AmoledDarkColorScheme, content = content)
                } else {
                    ATrainingTrackerTheme(darkTheme = darkTheme, content = content)
                }
            }
        }

        var mode by mutableStateOf("en_light")
        composeTestRule.setContent {
            when (mode) {
                "en_light" -> SummaryCardHarness(Locale.US, 1.0f, darkTheme = false, amoled = false, unit = MyUnits.METRIC, rootTag = "rd_card_en_light")
                "de_dark" -> SummaryCardHarness(Locale.GERMANY, 1.3f, darkTheme = true, amoled = false, unit = MyUnits.METRIC, rootTag = "rd_card_de_dark")
                "pl_amoled" -> SummaryCardHarness(Locale.forLanguageTag("pl-PL"), 1.3f, darkTheme = true, amoled = true, unit = MyUnits.IMPERIAL, rootTag = "rd_card_pl_amoled")
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Running Dynamics").assertIsDisplayed()
        composeTestRule.onNodeWithText("1.18 m").assertIsDisplayed()
        composeTestRule.onNodeWithText("7.6 cm").assertIsDisplayed()
        composeTestRule.onNodeWithText("6.4 %").assertIsDisplayed()
        composeTestRule.onNodeWithText("232 ms").assertIsDisplayed()
        composeTestRule.onNodeWithText("51.8% L").assertIsDisplayed()
        composeTestRule.onNodeWithText("48.2% R").assertIsDisplayed()
        val f1 = GoldenScreenshotOutput.saveBitmapPng(
            composeTestRule.onNodeWithTag("rd_card_en_light").captureToImage().asAndroidBitmap(),
            "ATT-8194_04_aftermath_rd_card_en_light.png"
        )
        assertTrue(f1.exists() && f1.length() > 5_000L)

        composeTestRule.runOnIdle { mode = "de_dark" }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Laufeffizienz").assertIsDisplayed()
        composeTestRule.onNodeWithText("51,8% L").assertIsDisplayed()
        val f2 = GoldenScreenshotOutput.saveBitmapPng(
            composeTestRule.onNodeWithTag("rd_card_de_dark").captureToImage().asAndroidBitmap(),
            "ATT-8194_05_aftermath_rd_card_de_dark_130pct.png"
        )
        assertTrue(f2.exists() && f2.length() > 5_000L)

        composeTestRule.runOnIdle { mode = "pl_amoled" }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Dynamika biegu").assertIsDisplayed()
        composeTestRule.onNodeWithText("48,2% P").assertIsDisplayed()
        val f3 = GoldenScreenshotOutput.saveBitmapPng(
            composeTestRule.onNodeWithTag("rd_card_pl_amoled").captureToImage().asAndroidBitmap(),
            "ATT-8194_06_aftermath_rd_card_pl_amoled_130pct.png"
        )
        assertTrue(f3.exists() && f3.length() > 5_000L)
    }
}
