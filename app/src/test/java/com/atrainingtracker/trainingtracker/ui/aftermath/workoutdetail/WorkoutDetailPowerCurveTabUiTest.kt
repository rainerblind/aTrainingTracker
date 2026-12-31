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
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.WorkoutDetailPreferences
import com.atrainingtracker.trainingtracker.database.WorkoutMmpBenchmarkQueries
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailSectionAvailability
import com.atrainingtracker.trainingtracker.ui.aftermath.fromWorkoutState
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailSectionType
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabConfig
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabbedContent
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabsConfigSheet
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabsConfigTestTags
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneCardDisplayMode
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDateTime

/**
 * Behavioral Robolectric Compose UI & stress-locale visual verification tests for promoting
 * [WorkoutMmpCurveCard] out of [WorkoutDetailSectionType.DETAILS] into its own dedicated,
 * configurable, auto-hiding [WorkoutDetailSectionType.POWER_CURVE] tab
 * (`REQ-REV-023`, `TST-REV-023`, `ATT-9765`, `Rule 8.5`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "en-w412dp-h915dp-xxhdpi")
class WorkoutDetailPowerCurveTabUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val breakthroughSnapshot = WorkoutMmpBenchmarkQueries.Snapshot(
        workoutId = 9765L,
        sessionPeaks = mapOf(
            5 to 892.0,
            60 to 465.0,
            300 to 352.0,
            1200 to 308.0
        ),
        allTimePrExcludingCurrent = mapOf(
            5 to 860.0,
            60 to 485.0,
            300 to 340.0,
            1200 to 308.0
        ),
        rolling42DayPrExcludingCurrent = mapOf(
            5 to 810.0,
            60 to 450.0,
            300 to 325.0,
            1200 to 295.0
        )
    )

    private fun samplePowerWorkout(): WorkoutData = WorkoutData(
        id = 9765L,
        finished = true,
        fileBaseName = "ride_9765.tcx",
        workoutName = "Interval PR Ride",
        sportId = 1L,
        sportName = "Road Bike",
        bSportType = BSportType.BIKE,
        startTimeS = 1_760_000_000L,
        formattedDate = "27.11.2026",
        formattedTime = "08:00",
        localDateTime = LocalDateTime.of(2026, 11, 27, 8, 0),
        equipmentName = "Road Bike",
        equipmentId = 1L,
        commute = false,
        trainer = false,
        mapPolyline = "",
        encodedAltitudes = "",
        encodedDistances = "",
        uploadToStrava = 0,
        totalDistance = 42_500.0,
        maxDisplacement = 18_000.0,
        activeTimeSec = 4_200L,
        totalTimeSec = 4_260L,
        avgSpeedMps = 10.1,
        ascentMeters = 520L,
        descentMeters = 520L,
        minAltitude = 480.0,
        maxAltitude = 740.0,
        description = null,
        goal = null,
        method = null,
        stravaSportName = null,
        normalizedPowerWatts = 262.0,
        intensityFactor = 0.89,
        tss = 92.0,
        variabilityIndex = 1.07
    )

    private fun sampleRunningWorkout(): WorkoutData = samplePowerWorkout().copy(
        id = 9766L,
        workoutName = "Morning Easy Run",
        sportName = "Running",
        bSportType = BSportType.RUN,
        normalizedPowerWatts = null,
        intensityFactor = null,
        tss = null,
        variabilityIndex = null
    )

    private fun assertTabLabelSingleLine(label: String) {
        val node = composeTestRule.onNodeWithText(label).fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        val action = node.config[SemanticsActions.GetTextLayoutResult].action
        action?.invoke(layouts)
        assertTrue("Expected layout result for tab '$label'", layouts.isNotEmpty())
        val layout = layouts.first()
        assertEquals(
            "Tab label '$label' must render on a single line without mid-word wrapping (Rule 8.5)",
            1,
            layout.lineCount
        )
        assertFalse(
            "Tab label '$label' must not ellipsize (size=${layout.size})",
            layout.isLineEllipsized(0)
        )
        val renderedLineWidth = layout.getLineRight(0) - layout.getLineLeft(0)
        assertTrue(
            "Tab label '$label' rendered line width ($renderedLineWidth) must fit within layout width (${layout.size.width})",
            renderedLineWidth <= layout.size.width + 1f
        )
    }

    private fun saveScreenshot(tag: String, fileName: String) {
        val outDir = File(System.getProperty("att9765.screenshotDir") ?: "/tmp/att9765_screenshots")
        val outFile = File(outDir, fileName)
        outFile.parentFile?.mkdirs()
        val bitmap = composeTestRule.onNodeWithTag(tag)
            .captureToImage()
            .asAndroidBitmap()
        FileOutputStream(outFile).use { fos ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
        assertTrue("Screenshot $fileName must exist and be non-empty", outFile.exists() && outFile.length() > 1_000L)
    }

    @Test
    fun powerWorkout_showsDedicatedPowerCurveTab_andRemovesCardFromOverviewDetails() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val powerCurveTabTitle = context.getString(R.string.workout_detail_tab_power_curve)
        val availability = WorkoutDetailSectionAvailability.fromWorkoutState(
            workoutData = samplePowerWorkout(),
            showMap = true,
            hasGpsTrack = true,
            hasTracklessAltitude = false,
            hasAltitudeData = true,
            hasTelemetrySeries = true,
            hasZonesData = true,
            hasLapsData = true,
            hasPhotos = false,
            hasPowerCurve = breakthroughSnapshot.hasSessionPeaks
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                CompositionLocalProvider(LocalInspectionMode provides true) {
                    Box(modifier = Modifier.fillMaxSize().testTag("att9765_power_tab_en_root")) {
                        WorkoutDetailTabbedContent(
                            workoutData = samplePowerWorkout(),
                            tabs = WorkoutDetailTabConfig.DEFAULT_TABS,
                            availability = availability,
                            detailPreferences = WorkoutDetailPreferences(),
                            tuningConfig = TuningConfig(enableCogganPowerMetrics = true),
                            activeScrubPath = null,
                            hasAltitudeData = true,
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
                            workoutMmpSnapshot = breakthroughSnapshot,
                            athleteWeightKg = 74.0
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // 1. Default Overview tab shows DETAILS, and NO LONGER embeds WorkoutMmpCurveCard
        composeTestRule.onNodeWithTag("workout_detail_section_DETAILS").assertIsDisplayed()
        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.CARD).assertDoesNotExist()

        // 2. Dedicated Power Curve tab exists, has clean single-line label, and opens WorkoutMmpCurveCard
        composeTestRule.onNodeWithText(powerCurveTabTitle).assertIsDisplayed()
        assertTabLabelSingleLine(powerCurveTabTitle)
        composeTestRule.onNodeWithText(powerCurveTabTitle).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(powerCurveTabTitle).assertIsSelected()
        composeTestRule.onNodeWithTag("workout_detail_section_POWER_CURVE").assertIsDisplayed()
        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.CARD).assertIsDisplayed()
        composeTestRule.onNodeWithText("5s PR +32 W").assertIsDisplayed()
        composeTestRule.onNodeWithText("5m PR +12 W").assertIsDisplayed()
        composeTestRule.onNodeWithText("20m PR").assertIsDisplayed()

        // Capture English visual evidence of the Workout Details tab bar + dedicated Power Curve tab
        saveScreenshot("att9765_power_tab_en_root", "att9765_power_curve_tab_en.png")
    }

    @Test
    fun nonPowerWorkout_hidesPowerCurveTabCompletely() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val powerCurveTabTitle = context.getString(R.string.workout_detail_tab_power_curve)
        val emptySnapshot = WorkoutMmpBenchmarkQueries.Snapshot(workoutId = 9766L)
        val availability = WorkoutDetailSectionAvailability.fromWorkoutState(
            workoutData = sampleRunningWorkout(),
            showMap = true,
            hasGpsTrack = true,
            hasTracklessAltitude = false,
            hasAltitudeData = true,
            hasTelemetrySeries = true,
            hasZonesData = true,
            hasLapsData = true,
            hasPhotos = false,
            hasPowerCurve = emptySnapshot.hasSessionPeaks
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                CompositionLocalProvider(LocalInspectionMode provides true) {
                    WorkoutDetailTabbedContent(
                        workoutData = sampleRunningWorkout(),
                        tabs = WorkoutDetailTabConfig.DEFAULT_TABS,
                        availability = availability,
                        detailPreferences = WorkoutDetailPreferences(),
                        tuningConfig = TuningConfig(),
                        activeScrubPath = null,
                        hasAltitudeData = true,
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
                        workoutMmpSnapshot = emptySnapshot,
                        athleteWeightKg = 74.0,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("workout_detail_section_DETAILS").assertIsDisplayed()
        composeTestRule.onNodeWithText(powerCurveTabTitle).assertDoesNotExist()
        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.CARD).assertDoesNotExist()
    }

    @Test
    fun configureDetailTabs_allowsFocusingAndMovingPowerCurveSection() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val sectionLabel = context.getString(R.string.workout_mmp_card_title)
        var tabs by mutableStateOf(WorkoutDetailTabConfig.DEFAULT_TABS)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                WorkoutDetailTabsConfigSheet(
                    tabs = tabs,
                    initialSelectedTabId = "tab_power_curve",
                    onTabsChange = { tabs = it },
                    onResetDefaults = { tabs = WorkoutDetailTabConfig.DEFAULT_TABS },
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // Pre-focused on dedicated Power Curve tab
        composeTestRule.onNodeWithTag(WorkoutDetailTabsConfigTestTags.tabPill("tab_power_curve"))
            .assertIsSelected()
        composeTestRule.onNodeWithText(sectionLabel).assertIsDisplayed()

        // Switch to Overview tab and toggle Power Curve (MMP) ON inside Overview
        composeTestRule.onNodeWithTag(WorkoutDetailTabsConfigTestTags.tabPill("tab_overview"))
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(sectionLabel)
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        assertTrue(
            "POWER_CURVE must be movable into tab_overview via Configure Detail Tabs",
            WorkoutDetailSectionType.POWER_CURVE in tabs.first { it.id == "tab_overview" }.sections
        )

        // Round-trip through v7| serialization preserves the user's configuration
        val serialized = WorkoutDetailTabConfig.serializeTabs(tabs)
        assertTrue(serialized.startsWith("v7|"))
        val restored = WorkoutDetailTabConfig.deserializeTabs(serialized)
        assertTrue(WorkoutDetailSectionType.POWER_CURVE in restored.first { it.id == "tab_overview" }.sections)
    }

    @Test
    @Config(sdk = [34], application = Application::class, qualifiers = "de-w412dp-h915dp-xxhdpi")
    fun germanStressLocale_rendersSingleLineTabLabelsWithoutOrphanWrapping_andCapturesScreenshot() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val overviewTitle = context.getString(R.string.workout_detail_tab_overview)
        val mapGraphsTitle = context.getString(R.string.workout_detail_tab_map_graphs)
        val zonesTitle = context.getString(R.string.workout_detail_tab_zones)
        val powerCurveTitle = context.getString(R.string.workout_detail_tab_power_curve)
        val availability = WorkoutDetailSectionAvailability.fromWorkoutState(
            workoutData = samplePowerWorkout(),
            showMap = true,
            hasGpsTrack = true,
            hasTracklessAltitude = false,
            hasAltitudeData = true,
            hasTelemetrySeries = true,
            hasZonesData = true,
            hasLapsData = true,
            hasPhotos = false,
            hasPowerCurve = true
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    CompositionLocalProvider(LocalInspectionMode provides true) {
                        Box(modifier = Modifier.fillMaxSize().testTag("att9765_power_tab_de_root")) {
                            WorkoutDetailTabbedContent(
                                workoutData = samplePowerWorkout(),
                                tabs = WorkoutDetailTabConfig.DEFAULT_TABS,
                                availability = availability,
                                detailPreferences = WorkoutDetailPreferences(),
                                tuningConfig = TuningConfig(enableCogganPowerMetrics = true),
                                activeScrubPath = null,
                                hasAltitudeData = true,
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
                                initialSection = WorkoutDetailSectionType.POWER_CURVE,
                                workoutMmpSnapshot = breakthroughSnapshot,
                                athleteWeightKg = 74.0
                            )
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Rule 8.5 German stress-locale verification: every visible tab label renders on 1 single line with zero overflow
        assertEquals("Leistungskurve", powerCurveTitle)
        assertTabLabelSingleLine(overviewTitle)
        assertTabLabelSingleLine(mapGraphsTitle)
        assertTabLabelSingleLine(zonesTitle)
        assertTabLabelSingleLine(powerCurveTitle)

        composeTestRule.onNodeWithText(powerCurveTitle).assertIsSelected()
        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.CARD).assertIsDisplayed()

        // Capture German Dark Mode visual evidence of the Workout Details tab bar + dedicated Power Curve tab
        saveScreenshot("att9765_power_tab_de_root", "att9765_power_curve_tab_de.png")
    }
}
