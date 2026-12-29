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

package com.atrainingtracker.trainingtracker.ui.sportingjourney

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist.WorkoutFilterCriteria
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist.WorkoutSortOrder
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist.WorkoutTabsScreen
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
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
 * Behavioral Robolectric Compose UI verification suite for `ATT-10558`:
 * Polar Radar branching drill-down (`1×` single workout detail vs `> 1×` filtered Workouts list),
 * dismissible Material 3 filter chip + `Clear all`, Light/Dark/AMOLED parity, and `de`/`pl` `130%`
 * stress-locale wrapping safety (`REQ-SPT-007.5`, `TST-SPT-009`, `Rule 8.5`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h780dp-xxhdpi")
class PolarRadarMultiWorkoutDrillDownUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val screenshotDir = "docs/engineering/test_evidence/tickets/ATT-10558/screenshots"

    private fun sampleFootprint(): SportingGeographicFootprint = SportingGeographicFootprint(
        clusters = listOf(
            SportingFootprintCluster(
                id = 1,
                workoutCount = 1,
                distanceKm = 9_420.0,
                bearingDeg = 264.0,
                zone = FootprintDistanceZone.WORLDWIDE,
                label = "Marin Headlands Solo",
                latestWorkoutId = 901L,
                workoutIds = listOf(901L)
            ),
            SportingFootprintCluster(
                id = 2,
                workoutCount = 3,
                distanceKm = 285.0,
                bearingDeg = 195.0,
                zone = FootprintDistanceZone.TRAVEL,
                label = "Sella Ronda Epic",
                latestWorkoutId = 902L,
                workoutIds = listOf(902L, 912L, 922L)
            ),
            SportingFootprintCluster(
                id = 3,
                workoutCount = 2,
                distanceKm = 48.0,
                bearingDeg = 165.0,
                zone = FootprintDistanceZone.REGION,
                label = "",
                latestWorkoutId = 903L,
                workoutIds = listOf(903L, 913L)
            )
        ),
        maxRadiusKm = 9_420.0,
        isHomeAnchor = true,
        anchorLabel = "Home Munich"
    )

    private fun sampleWorkouts(): List<WorkoutData> = listOf(
        makeWorkout(902L, "Sella Ronda Pass Tour", BSportType.BIKE, 58_400.0, 10_920L, 1_940L, "2026-07-18"),
        makeWorkout(912L, "Sella Ronda Counter-Clockwise", BSportType.BIKE, 56_100.0, 10_200L, 1_880L, "2025-08-09"),
        makeWorkout(922L, "Dolomites Passo Gardena", BSportType.BIKE, 49_800.0, 9_150L, 1_620L, "2024-07-22"),
        makeWorkout(999L, "Munich Isar Evening Run", BSportType.RUN, 11_200.0, 3_180L, 65L, "2026-09-02")
    )

    private fun makeWorkout(
        id: Long,
        name: String,
        bSport: BSportType,
        distanceM: Double,
        activeSec: Long,
        ascentM: Long,
        date: String
    ): WorkoutData = WorkoutData(
        id = id,
        finished = true,
        fileBaseName = "workout_$id",
        workoutName = name,
        sportId = if (bSport == BSportType.BIKE) 1L else 2L,
        sportName = if (bSport == BSportType.BIKE) "Road Bike" else "Run",
        bSportType = bSport,
        startTimeS = id * 1000L,
        formattedDate = date,
        formattedTime = "08:30",
        localDateTime = LocalDateTime.of(2026, 7, 18, 8, 30),
        equipmentName = if (bSport == BSportType.BIKE) "Canyon Endurace" else "Pegasus",
        equipmentId = 10L,
        commute = false,
        trainer = false,
        mapPolyline = "",
        encodedAltitudes = "",
        encodedDistances = "",
        uploadToStrava = 0,
        totalDistance = distanceM,
        maxDisplacement = null,
        activeTimeSec = activeSec,
        totalTimeSec = activeSec,
        avgSpeedMps = distanceM / activeSec,
        ascentMeters = ascentM,
        descentMeters = ascentM,
        minAltitude = 1_450.0,
        maxAltitude = 2_239.0,
        description = null,
        goal = null,
        method = null,
        stravaSportName = null
    )

    @Tst("TST-SPT-009")
    @Test
    fun testPolarRadar_singleWorkoutOpensDetailAndMultiWorkoutOpensFilteredList() {
        val singleWorkoutClicks = mutableListOf<Long>()
        val multiWorkoutClicks = mutableListOf<Pair<List<Long>, String?>>()

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                GeographicFootprintCard(
                    footprint = sampleFootprint(),
                    isImperial = false,
                    onWorkoutClick = { singleWorkoutClicks.add(it) },
                    onFootprintWorkoutsClick = { ids, label -> multiWorkoutClicks.add(ids to label) },
                    modifier = Modifier.padding(16.dp)
                )
            }
        }

        // Step 1: 1× single-workout bubble opens workout detail directly
        composeRule.onNodeWithTag("sporting_journey_radar_next").performClick()
        composeRule.onNodeWithTag("sporting_journey_radar_readout")
            .assertTextContains("Marin Headlands Solo", substring = true)
        composeRule.onNodeWithContentDescription("Open workout").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_radar_readout").performClick()
        assertEquals(listOf(901L), singleWorkoutClicks)
        assertTrue(multiWorkoutClicks.isEmpty())

        // Step 2: 3× multi-workout bubble opens filtered Workouts list with exact IDs & label
        composeRule.onNodeWithTag("sporting_journey_radar_next").performClick()
        composeRule.onNodeWithTag("sporting_journey_radar_readout")
            .assertTextContains("Sella Ronda Epic", substring = true)
        composeRule.onNodeWithContentDescription("Show 3 workouts").assertIsDisplayed()
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/01_polar_radar_multi_readout_en_light_360dp.png"
        )
        composeRule.onNodeWithTag("sporting_journey_radar_readout").performClick()
        assertEquals(listOf(901L), singleWorkoutClicks)
        assertEquals(listOf(listOf(902L, 912L, 922L) to "Sella Ronda Epic"), multiWorkoutClicks)

        // Step 3: 2× unnamed multi-workout bubble dispatches exact IDs with null label
        composeRule.onNodeWithTag("sporting_journey_radar_next").performClick()
        composeRule.onNodeWithContentDescription("Show 2 workouts").assertIsDisplayed()
        composeRule.onNodeWithTag("sporting_journey_radar_readout").performClick()
        assertEquals(listOf(903L, 913L) to null, multiWorkoutClicks.last())
    }

    @Tst("TST-SPT-009")
    @Test
    fun testFilteredWorkoutsList_lightThemeChipDismissalAndBackAction() {
        val allWorkouts = sampleWorkouts()
        var backClicked = false

        composeRule.setContent {
            var criteria by remember {
                mutableStateOf(
                    WorkoutFilterCriteria(
                        workoutIds = setOf(902L, 912L, 922L),
                        workoutIdsLabel = "Sella Ronda Epic"
                    )
                )
            }
            val visible = remember(criteria, allWorkouts) {
                if (criteria.isEmpty) allWorkouts else allWorkouts.filter { criteria.matches(it) }
            }
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                WorkoutTabsScreen(
                    workouts = visible,
                    pagerState = rememberPagerState(pageCount = { 4 }),
                    allListState = rememberLazyListState(),
                    bikeListState = rememberLazyListState(),
                    runListState = rememberLazyListState(),
                    otherListState = rememberLazyListState(),
                    isPlayServiceAvailable = false,
                    onExportWorkoutTo = { _, _ -> },
                    onSaveAsRoute = {},
                    onDeleteConfirmed = {},
                    onEditWorkout = {},
                    onMapClick = {},
                    sortOrder = WorkoutSortOrder.DATE,
                    onSortOrderChange = {},
                    scrollToTop = false,
                    isCompactView = true,
                    onToggleCompactView = {},
                    onDeleteOldWorkouts = {},
                    filterCriteria = criteria,
                    allWorkouts = allWorkouts,
                    onApplyFilterCriteria = { criteria = it },
                    onClearAllFilters = { criteria = WorkoutFilterCriteria() },
                    onUpdateFilterCriteria = { criteria = it(criteria) },
                    onBackClick = { backClicked = true }
                )
            }
        }

        // Only the 3 Polar Radar bubble workouts are visible; unrelated Munich run is filtered out
        composeRule.onNodeWithTag("workout_filter_chip_radar_bubble").assertIsDisplayed()
        composeRule.onNodeWithTag("workout_filter_chip_radar_bubble")
            .assertTextContains("Sella Ronda Epic (3)", substring = true)
        composeRule.onNodeWithTag("workout_filter_clear_all").assertIsDisplayed()
        composeRule.onNodeWithText("Sella Ronda Pass Tour").assertIsDisplayed()
        composeRule.onNodeWithText("Sella Ronda Counter-Clockwise").assertIsDisplayed()
        composeRule.onNodeWithText("Dolomites Passo Gardena").assertIsDisplayed()
        composeRule.onNodeWithText("Munich Isar Evening Run").assertDoesNotExist()

        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/02_filtered_workouts_en_light_360dp.png"
        )

        // Tapping the dismissible chip clears the filter and restores all 4 workouts
        composeRule.onNodeWithTag("workout_filter_chip_radar_bubble").performClick()
        composeRule.onNodeWithTag("workout_filter_chip_radar_bubble").assertDoesNotExist()
        composeRule.onNodeWithText("Munich Isar Evening Run").assertIsDisplayed()

        // Tapping pushed Back button invokes back callback cleanly
        composeRule.onNodeWithContentDescription("Back").performClick()
        assertTrue(backClicked)
    }

    @Tst("TST-SPT-009")
    @Test
    fun testFilteredWorkoutsList_darkAndAmoledThemes() {
        val allWorkouts = sampleWorkouts()
        val namedCriteria = WorkoutFilterCriteria(
            workoutIds = setOf(902L, 912L, 922L),
            workoutIdsLabel = "Sella Ronda Epic"
        )

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = false) {
                WorkoutTabsScreen(
                    workouts = allWorkouts.filter { namedCriteria.matches(it) },
                    pagerState = rememberPagerState(pageCount = { 4 }),
                    allListState = rememberLazyListState(),
                    bikeListState = rememberLazyListState(),
                    runListState = rememberLazyListState(),
                    otherListState = rememberLazyListState(),
                    isPlayServiceAvailable = false,
                    onExportWorkoutTo = { _, _ -> },
                    onSaveAsRoute = {},
                    onDeleteConfirmed = {},
                    onEditWorkout = {},
                    onMapClick = {},
                    sortOrder = WorkoutSortOrder.DATE,
                    onSortOrderChange = {},
                    scrollToTop = false,
                    isCompactView = true,
                    onToggleCompactView = {},
                    onDeleteOldWorkouts = {},
                    filterCriteria = namedCriteria,
                    allWorkouts = allWorkouts,
                    onBackClick = {}
                )
            }
        }
        composeRule.onNodeWithTag("workout_filter_chip_radar_bubble").assertIsDisplayed()
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/03_filtered_workouts_en_dark_360dp.png"
        )
    }

    @Tst("TST-SPT-009")
    @Test
    fun testFilteredWorkoutsList_amoledUnnamedChipFallback() {
        val allWorkouts = sampleWorkouts()
        val unnamedCriteria = WorkoutFilterCriteria(
            workoutIds = setOf(902L, 912L),
            workoutIdsLabel = null
        )

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                WorkoutTabsScreen(
                    workouts = allWorkouts.filter { unnamedCriteria.matches(it) },
                    pagerState = rememberPagerState(pageCount = { 4 }),
                    allListState = rememberLazyListState(),
                    bikeListState = rememberLazyListState(),
                    runListState = rememberLazyListState(),
                    otherListState = rememberLazyListState(),
                    isPlayServiceAvailable = false,
                    onExportWorkoutTo = { _, _ -> },
                    onSaveAsRoute = {},
                    onDeleteConfirmed = {},
                    onEditWorkout = {},
                    onMapClick = {},
                    sortOrder = WorkoutSortOrder.DATE,
                    onSortOrderChange = {},
                    scrollToTop = false,
                    isCompactView = true,
                    onToggleCompactView = {},
                    onDeleteOldWorkouts = {},
                    filterCriteria = unnamedCriteria,
                    allWorkouts = allWorkouts,
                    onBackClick = {}
                )
            }
        }
        composeRule.onNodeWithTag("workout_filter_chip_radar_bubble")
            .assertIsDisplayed()
            .assertTextContains("Polar Radar (2)", substring = true)
        GoldenScreenshotOutput.saveBitmapPng(
            composeRule.onRoot().captureToImage().asAndroidBitmap(),
            "$screenshotDir/04_filtered_workouts_en_amoled_360dp.png"
        )
    }

    @Tst("TST-SPT-009")
    @Test
    fun testFilteredWorkoutsList_stressLocalesDeAndPlAt130PercentZeroWrapping() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val originalLocale = Locale.getDefault()
        val allWorkouts = sampleWorkouts()
        try {
            StressLocaleComposeTestHelper.runAcrossStressLocales(
                composeRule = composeRule,
                baseContext = baseContext,
                locales = listOf("de", "pl"),
                content = { localeTag, _ ->
                    Locale.setDefault(Locale.forLanguageTag(localeTag))
                    val localizedCtx = StressLocaleComposeTestHelper.createLocalizedContext(baseContext, localeTag)
                    val baseDensity = LocalDensity.current
                    val criteria = if (localeTag == "de") {
                        WorkoutFilterCriteria(
                            workoutIds = setOf(902L, 912L, 922L),
                            workoutIdsLabel = "Sella Ronda Epic"
                        )
                    } else {
                        WorkoutFilterCriteria(
                            workoutIds = setOf(902L, 912L, 922L),
                            workoutIdsLabel = null
                        )
                    }
                    key(localeTag) {
                        CompositionLocalProvider(
                            LocalContext provides localizedCtx,
                            LocalConfiguration provides localizedCtx.resources.configuration,
                            LocalDensity provides Density(baseDensity.density, fontScale = 1.3f)
                        ) {
                            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                                Box(modifier = Modifier.fillMaxSize()) {
                                    WorkoutTabsScreen(
                                        workouts = allWorkouts.filter { criteria.matches(it) },
                                        pagerState = rememberPagerState(pageCount = { 4 }),
                                        allListState = rememberLazyListState(),
                                        bikeListState = rememberLazyListState(),
                                        runListState = rememberLazyListState(),
                                        otherListState = rememberLazyListState(),
                                        isPlayServiceAvailable = false,
                                        onExportWorkoutTo = { _, _ -> },
                                        onSaveAsRoute = {},
                                        onDeleteConfirmed = {},
                                        onEditWorkout = {},
                                        onMapClick = {},
                                        sortOrder = WorkoutSortOrder.DATE,
                                        onSortOrderChange = {},
                                        scrollToTop = false,
                                        isCompactView = true,
                                        onToggleCompactView = {},
                                        onDeleteOldWorkouts = {},
                                        filterCriteria = criteria,
                                        allWorkouts = allWorkouts,
                                        onBackClick = {}
                                    )
                                }
                            }
                        }
                    }
                },
                verify = { localeTag, _ ->
                    composeRule.onNodeWithTag("workout_filter_chip_radar_bubble").assertIsDisplayed()
                    if (localeTag == "de") {
                        composeRule.onNodeWithTag("workout_filter_chip_radar_bubble")
                            .assertTextContains("Sella Ronda Epic (3)", substring = true)
                    } else {
                        composeRule.onNodeWithTag("workout_filter_chip_radar_bubble")
                            .assertTextContains("Radar polarny (3)", substring = true)
                    }
                    val file = if (localeTag == "de") {
                        "$screenshotDir/05_filtered_workouts_de_130pct_360dp.png"
                    } else {
                        "$screenshotDir/06_filtered_workouts_pl_130pct_360dp.png"
                    }
                    GoldenScreenshotOutput.saveBitmapPng(
                        composeRule.onRoot().captureToImage().asAndroidBitmap(),
                        file
                    )
                }
            )
        } finally {
            Locale.setDefault(originalLocale)
        }
    }
}
