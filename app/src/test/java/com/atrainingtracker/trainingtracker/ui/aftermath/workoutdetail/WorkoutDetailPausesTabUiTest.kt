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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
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
import com.atrainingtracker.trainingtracker.domain.pauses.PauseDurationBucket
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPause
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseSource
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseType
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailSectionAvailability
import com.atrainingtracker.trainingtracker.ui.aftermath.fromWorkoutState
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailSectionType
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabConfig
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabbedContent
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
 * Behavioral Robolectric Compose UI & stress-locale visual verification tests for the
 * Workout Details Pauses tab, summary KPIs, quasi-logarithmic distribution chart, and
 * chronological pause list (`REQ-WKO-043`, `TST-WKO-043.3`–`TST-WKO-043.5`, `ATT-9904`, `Rule 8.5`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "en-w360dp-h800dp-xxhdpi")
class WorkoutDetailPausesTabUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val baseEpochMs = 1_760_000_000_000L

    private fun sampleWorkout(): WorkoutData = WorkoutData(
        id = 9904L,
        finished = true,
        fileBaseName = "ride_9904.tcx",
        workoutName = "City Commute Ride",
        sportId = 1L,
        sportName = "Road Bike",
        bSportType = BSportType.BIKE,
        startTimeS = baseEpochMs / 1_000L,
        formattedDate = "30.11.2026",
        formattedTime = "08:00",
        localDateTime = LocalDateTime.of(2026, 11, 30, 8, 0),
        equipmentName = "Road Bike",
        equipmentId = 1L,
        commute = true,
        trainer = false,
        mapPolyline = "",
        encodedAltitudes = "",
        encodedDistances = "",
        uploadToStrava = 0,
        totalDistance = 28_400.0,
        maxDisplacement = 12_000.0,
        activeTimeSec = 3_926L,
        totalTimeSec = 5_400L,
        avgSpeedMps = 7.2,
        ascentMeters = 240L,
        descentMeters = 240L,
        minAltitude = 260.0,
        maxAltitude = 390.0,
        description = null,
        goal = null,
        method = null,
        stravaSportName = null
    )

    private fun sampleExplicitPauses(): List<WorkoutPause> = listOf(
        WorkoutPause(1L, 9904L, WorkoutPauseType.AUTO, baseEpochMs + 300_000L, baseEpochMs + 312_000L, 12L, 48.77, 9.18, 1_400.0),
        WorkoutPause(2L, 9904L, WorkoutPauseType.AUTO, baseEpochMs + 700_000L, baseEpochMs + 722_000L, 22L, 48.78, 9.19, 3_600.0),
        WorkoutPause(3L, 9904L, WorkoutPauseType.AUTO, baseEpochMs + 1_100_000L, baseEpochMs + 1_145_000L, 45L, 48.79, 9.20, 6_800.0),
        WorkoutPause(4L, 9904L, WorkoutPauseType.MANUAL, baseEpochMs + 1_900_000L, baseEpochMs + 2_095_000L, 195L, 48.80, 9.21, 12_400.0),
        WorkoutPause(5L, 9904L, WorkoutPauseType.MANUAL, baseEpochMs + 3_200_000L, baseEpochMs + 4_400_000L, 1_200L, 48.81, 9.22, 24_100.0)
    )

    private fun sampleRetroactivePauses(): List<WorkoutPause> = listOf(
        WorkoutPause(
            id = 10L,
            workoutId = 9904L,
            pauseType = WorkoutPauseType.UNKNOWN,
            startTimeMs = baseEpochMs + 600_000L,
            endTimeMs = baseEpochMs + 625_000L,
            durationSec = 25L,
            distanceM = null,
            source = WorkoutPauseSource.RETROACTIVE_SAMPLES
        ),
        WorkoutPause(
            id = 11L,
            workoutId = 9904L,
            pauseType = WorkoutPauseType.UNKNOWN,
            startTimeMs = baseEpochMs + 1_800_000L,
            endTimeMs = baseEpochMs + 2_160_000L,
            durationSec = 360L,
            distanceM = 11_200.0,
            source = WorkoutPauseSource.RETROACTIVE_SAMPLES
        )
    )

    private fun assertNodeSingleLineNoEllipsis(tagOrText: String, isTag: Boolean = false) {
        val node = if (isTag) {
            composeTestRule.onNodeWithTag(tagOrText).fetchSemanticsNode()
        } else {
            composeTestRule.onNodeWithText(tagOrText).fetchSemanticsNode()
        }
        val layouts = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        assertTrue("Expected layout result for '$tagOrText'", layouts.isNotEmpty())
        val layout = layouts.first()
        assertEquals("'$tagOrText' must render on 1 line (Rule 8.5)", 1, layout.lineCount)
        assertFalse("'$tagOrText' must not ellipsize", layout.isLineEllipsized(0))
    }

    private fun saveScreenshot(tag: String, fileName: String) {
        val outDir = File(System.getProperty("att9904.screenshotDir") ?: "/tmp/att9904_screenshots")
        val outFile = File(outDir, fileName)
        outFile.parentFile?.mkdirs()
        val bitmap = composeTestRule.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
        FileOutputStream(outFile).use { fos ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
        assertTrue("Screenshot $fileName must exist and be non-empty", outFile.exists() && outFile.length() > 1_000L)
    }

    @Test
    fun testWorkoutWithExplicitPauses_showsPausesTabKpisChartToggleAndList_TST_WKO_043_4() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val pausesTabTitle = context.getString(R.string.workout_detail_tab_pauses)
        val pauses = sampleExplicitPauses()
        val workout = sampleWorkout()
        val availability = WorkoutDetailSectionAvailability.fromWorkoutState(
            workoutData = workout,
            showMap = false,
            hasGpsTrack = false,
            hasTracklessAltitude = false,
            hasAltitudeData = false,
            hasTelemetrySeries = false,
            hasZonesData = false,
            hasLapsData = false,
            hasPhotos = false,
            hasPauses = pauses.isNotEmpty()
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                CompositionLocalProvider(LocalInspectionMode provides true) {
                    Box(modifier = Modifier.fillMaxSize().testTag("att9904_pauses_tab_en")) {
                        WorkoutDetailTabbedContent(
                            workoutData = workout,
                            tabs = WorkoutDetailTabConfig.DEFAULT_TABS,
                            availability = availability,
                            detailPreferences = WorkoutDetailPreferences(),
                            tuningConfig = TuningConfig(),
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
                            pauses = pauses
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Dedicated Pauses tab is visible and single-line
        composeTestRule.onNodeWithText(pausesTabTitle).assertIsDisplayed()
        assertNodeSingleLineNoEllipsis(pausesTabTitle)
        composeTestRule.onNodeWithText(pausesTabTitle).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(pausesTabTitle).assertIsSelected()
        composeTestRule.onNodeWithTag("workout_detail_section_PAUSES").assertIsDisplayed()
        composeTestRule.onNodeWithTag(WorkoutPausesTestTags.SUMMARY_CARD).assertIsDisplayed()
        composeTestRule.onNodeWithTag(WorkoutPausesTestTags.SUMMARY_TOTAL_COUNT).assertTextContains("5")
        composeTestRule.onNodeWithTag(WorkoutPausesTestTags.SUMMARY_AUTO_MANUAL_SPLIT).assertIsDisplayed()
        composeTestRule.onNodeWithTag(WorkoutPausesTestTags.SUMMARY_TOTAL_TIME).assertTextContains("24:34")
        composeTestRule.onNodeWithTag(WorkoutPausesTestTags.SUMMARY_ELAPSED_SHARE)
            .assertTextContains("27.3%", substring = true)
        composeTestRule.onNodeWithTag(WorkoutPausesTestTags.SUMMARY_MIN).assertTextContains("12s")
        composeTestRule.onNodeWithTag(WorkoutPausesTestTags.SUMMARY_MEDIAN).assertTextContains("45s")
        composeTestRule.onNodeWithTag(WorkoutPausesTestTags.SUMMARY_AVG).assertTextContains("4:55")
        composeTestRule.onNodeWithTag(WorkoutPausesTestTags.SUMMARY_MAX).assertTextContains("20:00")

        // Distribution chart: Count mode by default -> short 22s in S15_TO_30 and long 20m in OVER_15M
        composeTestRule.onNodeWithTag(WorkoutPausesTestTags.DISTRIBUTION_CARD).assertIsDisplayed()
        composeTestRule.onNodeWithTag(WorkoutPausesTestTags.bucketValue(PauseDurationBucket.S15_TO_30))
            .assertTextContains("1")
        composeTestRule.onNodeWithTag(WorkoutPausesTestTags.bucketValue(PauseDurationBucket.OVER_15M))
            .assertTextContains("1")

        // Toggle to Time mode -> shows formatted durations per bucket
        composeTestRule.onNodeWithTag(WorkoutPausesTestTags.MODE_TIME_BUTTON).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(WorkoutPausesTestTags.bucketValue(PauseDurationBucket.S15_TO_30))
            .assertTextContains("22s")
        composeTestRule.onNodeWithTag(WorkoutPausesTestTags.bucketValue(PauseDurationBucket.OVER_15M))
            .assertTextContains("20:00")

        // All 7 bucket labels are single-line without ellipsis
        PauseDurationBucket.entries.forEach { bucket ->
            assertNodeSingleLineNoEllipsis(WorkoutPausesTestTags.bucketLabel(bucket), isTag = true)
        }

        // Scroll to chronological list and verify all 5 rows exist
        composeTestRule.onNodeWithTag(WorkoutPausesTestTags.LIST_CARD).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag(WorkoutPausesTestTags.listRow(0)).assertIsDisplayed()
        composeTestRule.onNodeWithTag(WorkoutPausesTestTags.listRow(4)).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun testWorkoutWithZeroPauses_hidesPausesTabAndMovedSection_TST_WKO_043_3() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val pausesTabTitle = context.getString(R.string.workout_detail_tab_pauses)
        val workout = sampleWorkout()
        val availability = WorkoutDetailSectionAvailability.fromWorkoutState(
            workoutData = workout,
            showMap = false,
            hasGpsTrack = false,
            hasTracklessAltitude = false,
            hasAltitudeData = false,
            hasTelemetrySeries = false,
            hasZonesData = false,
            hasLapsData = false,
            hasPhotos = false,
            hasPauses = false
        )
        // Also place PAUSES inside Overview to verify moved section stays hidden when 0 pauses
        val movedTabs = WorkoutDetailTabConfig.toggleSectionInTab(
            WorkoutDetailTabConfig.DEFAULT_TABS,
            0,
            WorkoutDetailSectionType.PAUSES
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                CompositionLocalProvider(LocalInspectionMode provides true) {
                    WorkoutDetailTabbedContent(
                        workoutData = workout,
                        tabs = movedTabs,
                        availability = availability,
                        detailPreferences = WorkoutDetailPreferences(),
                        tuningConfig = TuningConfig(),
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
                        pauses = emptyList()
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(pausesTabTitle).assertDoesNotExist()
        composeTestRule.onNodeWithTag("workout_detail_section_PAUSES").assertDoesNotExist()
        composeTestRule.onNodeWithTag(WorkoutPausesTestTags.SECTION_ROOT).assertDoesNotExist()
    }

    @Test
    fun testRetroactiveUnknownPauses_omitsAutoManualSplitAndHandlesNullDistance_TST_WKO_043_4() {
        val pauses = sampleRetroactivePauses()
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                Surface {
                    Box(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        WorkoutPausesSection(
                            pauses = pauses,
                            totalElapsedTimeSec = 3_600L,
                            activeTimeSec = 3_215L
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(WorkoutPausesTestTags.SUMMARY_TOTAL_COUNT).assertTextContains("2")
        composeTestRule.onNodeWithTag(WorkoutPausesTestTags.SUMMARY_AUTO_MANUAL_SPLIT).assertDoesNotExist()
        composeTestRule.onNodeWithTag(WorkoutPausesTestTags.listRow(0)).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag(WorkoutPausesTestTags.listRow(1)).performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(sdk = [34], application = Application::class, qualifiers = "de-w360dp-h800dp-xxhdpi")
    fun testGerman360dpStressLocale_zeroWrappingAndCapturesLightDarkPng_TST_WKO_043_5() {
        val pauses = sampleExplicitPauses()
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                Surface(modifier = Modifier.testTag("att9904_de_360dp_light")) {
                    WorkoutPausesSection(
                        pauses = pauses,
                        totalElapsedTimeSec = 5_400L,
                        activeTimeSec = 3_926L
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        val context = ApplicationProvider.getApplicationContext<Application>()
        PauseDurationBucket.entries.forEach { bucket ->
            assertNodeSingleLineNoEllipsis(WorkoutPausesTestTags.bucketLabel(bucket), isTag = true)
        }
        assertNodeSingleLineNoEllipsis(context.getString(R.string.workout_pauses_mode_count))
        assertNodeSingleLineNoEllipsis(context.getString(R.string.workout_pauses_mode_time))
        assertNodeSingleLineNoEllipsis(context.getString(R.string.workout_pauses_min))
        assertNodeSingleLineNoEllipsis(context.getString(R.string.workout_pauses_median))
        assertNodeSingleLineNoEllipsis(context.getString(R.string.workout_pauses_avg))
        assertNodeSingleLineNoEllipsis(context.getString(R.string.workout_pauses_max))
        saveScreenshot("att9904_de_360dp_light", "ATT-9904_pauses_de_360dp_light.png")
    }

    @Test
    @Config(sdk = [34], application = Application::class, qualifiers = "pl-w360dp-h800dp-xxhdpi")
    fun testPolish360dpStressLocale_zeroWrappingAndCapturesDarkPng_TST_WKO_043_5() {
        val pauses = sampleExplicitPauses()
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
                Surface(modifier = Modifier.testTag("att9904_pl_360dp_dark")) {
                    WorkoutPausesSection(
                        pauses = pauses,
                        totalElapsedTimeSec = 5_400L,
                        activeTimeSec = 3_926L
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        val context = ApplicationProvider.getApplicationContext<Application>()
        PauseDurationBucket.entries.forEach { bucket ->
            assertNodeSingleLineNoEllipsis(WorkoutPausesTestTags.bucketLabel(bucket), isTag = true)
        }
        assertNodeSingleLineNoEllipsis(context.getString(R.string.workout_pauses_mode_count))
        assertNodeSingleLineNoEllipsis(context.getString(R.string.workout_pauses_mode_time))
        assertNodeSingleLineNoEllipsis(context.getString(R.string.workout_pauses_min))
        assertNodeSingleLineNoEllipsis(context.getString(R.string.workout_pauses_median))
        assertNodeSingleLineNoEllipsis(context.getString(R.string.workout_pauses_avg))
        assertNodeSingleLineNoEllipsis(context.getString(R.string.workout_pauses_max))
        saveScreenshot("att9904_pl_360dp_dark", "ATT-9904_pauses_pl_360dp_dark.png")
    }
}
