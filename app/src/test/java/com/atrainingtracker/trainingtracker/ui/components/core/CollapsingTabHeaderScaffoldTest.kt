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

package com.atrainingtracker.trainingtracker.ui.components.core

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.milestones.MilestoneTestTags
import com.atrainingtracker.trainingtracker.ui.aftermath.milestones.RacesAndEpicsContent
import com.atrainingtracker.trainingtracker.ui.aftermath.milestones.RacesAndEpicsUiState
import com.atrainingtracker.trainingtracker.ui.aftermath.milestones.calculateMilestoneAggregateStats
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist.WorkoutSortOrder
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist.WorkoutTabsScreen
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.LayoutConstants
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.lang.reflect.Field
import java.time.LocalDateTime

/**
 * Behavioral Robolectric Compose UI and pixel tests for [CollapsingTabHeaderScaffold] and
 * [WorkoutTabsScreen] <-> [RacesAndEpicsContent] scroll/status-bar parity (`REQ-REV-026`, `TST-REV-026`, `ATT-10029`).
 */
// Linked test specs: TST-REV-026
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xhdpi")
class CollapsingTabHeaderScaffoldTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    private fun setTrainingAppStaticField(fieldName: String, value: Any?) {
        val field: Field = TrainingApplication::class.java.getDeclaredField(fieldName)
        field.isAccessible = true
        field.set(null, value)
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        setTrainingAppStaticField("cAppContext", context)
        setTrainingAppStaticField("cSharedPreferences", prefs)
    }

    @After
    fun tearDown() {
        setTrainingAppStaticField("cSharedPreferences", null)
        setTrainingAppStaticField("cAppContext", null)
    }

    private fun buildSampleWorkout(id: Long, race: Boolean = true): WorkoutData = WorkoutData(
        id = id,
        finished = true,
        fileBaseName = "parity_$id",
        workoutName = "Parity Workout #$id",
        sportId = 1L,
        sportName = "Running",
        bSportType = BSportType.RUN,
        startTimeS = 1_760_000_000L + id * 100L,
        formattedDate = "12.10.2026",
        formattedTime = "09:00",
        localDateTime = LocalDateTime.of(2026, 10, 12, 9, 0),
        equipmentName = null,
        equipmentId = -1L,
        commute = false,
        trainer = false,
        race = race,
        epic = false,
        mapPolyline = "",
        encodedAltitudes = "",
        encodedDistances = "",
        uploadToStrava = 0,
        totalDistance = 21_100.0,
        maxDisplacement = null,
        activeTimeSec = 5_400L,
        totalTimeSec = 5_400L,
        avgSpeedMps = 4.0,
        ascentMeters = 150L,
        descentMeters = 150L,
        minAltitude = null,
        maxAltitude = null,
        description = "Parity verification workout #$id for status-bar scroll-away test.",
        goal = null,
        method = null,
        stravaSportName = "Run"
    )

    @Test
    @Tst("TST-REV-026", "TST-REV-026.4")
    fun scaffold_includesStatusBarHeightScrollsAwayTransparentlyAcrossThemesAndReExpandsOnKeyChange() {
        val statusBarDp = 48.dp
        val themes = listOf(
            false to false, // Light
            true to false,  // Dark
            true to true    // AMOLED
        )
        var themeIndex by mutableIntStateOf(0)
        var expandKey by mutableIntStateOf(0)
        var capturedPrimaryContainer = Color.Unspecified
        var capturedSurface = Color.Unspecified
        var capturedMaxHeightPx = 0

        composeTestRule.setContent {
            val (dark, amoled) = themes[themeIndex]
            key(themeIndex) {
                ATrainingTrackerTheme(darkTheme = dark, amoled = amoled, setWindowColors = false) {
                    capturedPrimaryContainer = MaterialTheme.colorScheme.primaryContainer
                    capturedSurface = MaterialTheme.colorScheme.surface
                    CompositionLocalProvider(
                        LocalCollapsingHeaderStatusBarInsets provides WindowInsets(top = statusBarDp)
                    ) {
                        CollapsingTabHeaderScaffold(
                            modifier = Modifier.testTag("scaffold_root"),
                            headerContentHeight = LayoutConstants.COMPACT_HEADER_CONTENT_HEIGHT,
                            expandHeaderKey = expandKey,
                            header = {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(LayoutConstants.COMPACT_HEADER_CONTENT_HEIGHT)
                                        .testTag("scaffold_header_body"),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Header")
                                }
                            }
                        ) { headerState ->
                            capturedMaxHeightPx = headerState.appBarMaxHeightPx
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("scaffold_list"),
                                contentPadding = PaddingValues(
                                    top = headerState.visibleHeaderHeightDp + 12.dp,
                                    bottom = 24.dp
                                )
                            ) {
                                items(20) { index ->
                                    Text(
                                        text = "Row #$index",
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(72.dp)
                                            .padding(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        val expectedStatusBarPx = with(composeTestRule.density) { statusBarDp.roundToPx() }
        val expectedContentPx = with(composeTestRule.density) { LayoutConstants.COMPACT_HEADER_CONTENT_HEIGHT.roundToPx() }
        val expectedTotalPx = expectedStatusBarPx + expectedContentPx
        val statusBarSampleY = (expectedStatusBarPx / 2).coerceAtLeast(2)

        themes.indices.forEach { idx ->
            val (dark, amoled) = themes[idx]
            themeIndex = idx
            expandKey = 0
            composeTestRule.waitForIdle()

            val headerBoundsExpanded = composeTestRule.onNodeWithTag(CollapsingTabHeaderTestTags.HEADER)
                .fetchSemanticsNode().boundsInRoot
            val bodyBoundsExpanded = composeTestRule.onNodeWithTag("scaffold_header_body")
                .fetchSemanticsNode().boundsInRoot

            assertEquals("Expanded header must start at y=0 (covering status bar)", 0f, headerBoundsExpanded.top, 2f)
            assertEquals("Header content must sit below statusBarHeight", expectedStatusBarPx.toFloat(), bodyBoundsExpanded.top, 2f)
            assertEquals("appBarMaxHeightPx must include statusBarHeight", expectedTotalPx, capturedMaxHeightPx)
            assertEquals("Expanded header bottom must equal statusBar + content", expectedTotalPx.toFloat(), headerBoundsExpanded.bottom, 2f)

            // Expanded pixel check: top status-bar band is primaryContainer
            val expandedBmp = composeTestRule.onNodeWithTag("scaffold_root").captureToImage().asAndroidBitmap()
            assertEquals(
                "Expanded status-bar strip must use primaryContainer (dark=$dark, amoled=$amoled)",
                capturedPrimaryContainer.toArgb(),
                expandedBmp.getPixel(expandedBmp.width / 2, statusBarSampleY)
            )

            // Swipe up past full header height: ENTIRE header (including status bar) scrolls away
            composeTestRule.onNodeWithTag("scaffold_list").performTouchInput {
                swipeUp(startY = bottom * 0.8f, endY = top + 60f, durationMillis = 300)
            }
            composeTestRule.waitForIdle()

            val headerBoundsCollapsed = composeTestRule.onNodeWithTag(CollapsingTabHeaderTestTags.HEADER)
                .fetchSemanticsNode().boundsInRoot
            assertTrue(
                "Header + status bar must fully scroll off-screen (bottom=${headerBoundsCollapsed.bottom})",
                headerBoundsCollapsed.bottom <= 2f
            )

            // Collapsed pixel check: top status-bar band exposes screen surface (never a pinned primaryContainer scrim)
            val collapsedBmp = composeTestRule.onNodeWithTag("scaffold_root").captureToImage().asAndroidBitmap()
            val collapsedStatusPixel = collapsedBmp.getPixel(collapsedBmp.width / 2, statusBarSampleY)
            if (capturedPrimaryContainer != capturedSurface) {
                assertNotEquals(
                    "Collapsed status-bar area must NOT remain pinned primaryContainer (dark=$dark, amoled=$amoled)",
                    capturedPrimaryContainer.toArgb(),
                    collapsedStatusPixel
                )
            }
            assertEquals(
                "Collapsed status-bar area must expose transparent screen surface (dark=$dark, amoled=$amoled)",
                capturedSurface.toArgb(),
                collapsedStatusPixel
            )

            // Key change re-expands collapsed header cleanly
            expandKey += 1
            composeTestRule.waitForIdle()
            val headerBoundsReExpanded = composeTestRule.onNodeWithTag(CollapsingTabHeaderTestTags.HEADER)
                .fetchSemanticsNode().boundsInRoot
            assertEquals(
                "Changing expandHeaderKey must restore full header including status bar",
                expectedTotalPx.toFloat(),
                headerBoundsReExpanded.bottom,
                2f
            )

            // Collapse again and verify downward Quick Return restores header
            composeTestRule.onNodeWithTag("scaffold_list").performTouchInput {
                swipeUp(startY = bottom * 0.8f, endY = top + 60f, durationMillis = 300)
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("scaffold_list").performTouchInput {
                swipeDown(startY = top + 120f, endY = bottom * 0.8f, durationMillis = 300)
            }
            composeTestRule.waitForIdle()
            val headerBoundsQuickReturned = composeTestRule.onNodeWithTag(CollapsingTabHeaderTestTags.HEADER)
                .fetchSemanticsNode().boundsInRoot
            assertEquals(
                "Downward Quick Return must restore header height including status bar",
                expectedTotalPx.toFloat(),
                headerBoundsQuickReturned.bottom,
                2f
            )
        }
    }

    @Test
    @Tst("TST-REV-026", "TST-REV-026.4")
    fun racesAndEpics_matchesWorkoutTabsScreen_headerHeightAndStatusBarScrollAwayParity() {
        val statusBarDp = 48.dp
        val sampleWorkouts = (1L..6L).map { buildSampleWorkout(it, race = true) }
        val racesUiState = RacesAndEpicsUiState(
            raceWorkouts = sampleWorkouts,
            raceStats = calculateMilestoneAggregateStats(sampleWorkouts)
        )
        var screenMode by mutableIntStateOf(0) // 0 = WorkoutTabsScreen, 1 = RacesAndEpicsContent
        var capturedPrimaryContainer = Color.Unspecified

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false, setWindowColors = false) {
                capturedPrimaryContainer = MaterialTheme.colorScheme.primaryContainer
                CompositionLocalProvider(
                    LocalCollapsingHeaderStatusBarInsets provides WindowInsets(top = statusBarDp)
                ) {
                    key(screenMode) {
                        if (screenMode == 0) {
                            WorkoutTabsScreen(
                                workouts = sampleWorkouts,
                                pagerState = rememberPagerState(initialPage = 0, pageCount = { 4 }),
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
                                onMenuClick = {}
                            )
                        } else {
                            RacesAndEpicsContent(
                                uiState = racesUiState,
                                isPlayServiceAvailable = false,
                                onWorkoutClick = {},
                                onAddManualRace = {},
                                onMenuClick = {}
                            )
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // 1. Measure WorkoutTabsScreen reference behavior with 48.dp status bar
        val workoutHeaderExpanded = composeTestRule.onNodeWithTag(CollapsingTabHeaderTestTags.HEADER)
            .fetchSemanticsNode().boundsInRoot
        composeTestRule.onRoot().performTouchInput {
            swipeUp(startY = bottom * 0.85f, endY = top + 60f, durationMillis = 300)
        }
        composeTestRule.waitForIdle()
        val workoutHeaderCollapsed = composeTestRule.onNodeWithTag(CollapsingTabHeaderTestTags.HEADER)
            .fetchSemanticsNode().boundsInRoot
        val workoutCollapsedBmp = composeTestRule.onRoot().captureToImage().asAndroidBitmap()

        // 2. Switch to RacesAndEpicsContent under identical 48.dp status bar
        screenMode = 1
        composeTestRule.waitForIdle()

        val racesHeaderExpanded = composeTestRule.onNodeWithTag(MilestoneTestTags.COLLAPSING_HEADER)
            .fetchSemanticsNode().boundsInRoot
        val racesTitleExpanded = composeTestRule.onNodeWithTag(MilestoneTestTags.HEADER_TITLE_ROW)
            .fetchSemanticsNode().boundsInRoot
        composeTestRule.onNodeWithTag(MilestoneTestTags.RACES_LIST).performTouchInput {
            swipeUp(startY = bottom * 0.85f, endY = top + 60f, durationMillis = 300)
        }
        composeTestRule.waitForIdle()
        val racesHeaderCollapsed = composeTestRule.onNodeWithTag(MilestoneTestTags.COLLAPSING_HEADER)
            .fetchSemanticsNode().boundsInRoot
        val racesCollapsedBmp = composeTestRule.onRoot().captureToImage().asAndroidBitmap()

        val expectedStatusBarPx = with(composeTestRule.density) { statusBarDp.roundToPx() }
        val statusBarSampleY = (expectedStatusBarPx / 2).coerceAtLeast(2)

        // Direct 1:1 parity assertions between WorkoutTabsScreen and RacesAndEpicsContent
        assertEquals("Both screens start collapsing header at y=0", workoutHeaderExpanded.top, racesHeaderExpanded.top, 2f)
        assertEquals(
            "Both screens include identical statusBarHeight + header height",
            workoutHeaderExpanded.bottom,
            racesHeaderExpanded.bottom,
            4f
        )
        assertEquals(
            "Races title row starts cleanly below statusBarHeight",
            expectedStatusBarPx.toFloat(),
            racesTitleExpanded.top,
            2f
        )
        assertTrue(
            "WorkoutTabsScreen collapses completely off-screen (bottom=${workoutHeaderCollapsed.bottom})",
            workoutHeaderCollapsed.bottom <= 2f
        )
        assertTrue(
            "RacesAndEpicsScreen collapses completely off-screen (bottom=${racesHeaderCollapsed.bottom})",
            racesHeaderCollapsed.bottom <= 2f
        )
        assertNotEquals(
            "WorkoutTabsScreen has no pinned primaryContainer status-bar scrim after upward scroll",
            capturedPrimaryContainer.toArgb(),
            workoutCollapsedBmp.getPixel(workoutCollapsedBmp.width / 2, statusBarSampleY)
        )
        assertNotEquals(
            "RacesAndEpicsScreen has no pinned primaryContainer status-bar scrim after upward scroll",
            capturedPrimaryContainer.toArgb(),
            racesCollapsedBmp.getPixel(racesCollapsedBmp.width / 2, statusBarSampleY)
        )
    }

    @Test
    @Tst("TST-REV-026.4", "TST-UI-209")
    fun collapsedStatusBarFadeScrim_appearsStrictlyWhenScrolledUp_softensDarkContent_andPreservesQuickReturn() {
        val statusBarDp = 48.dp
        var capturedPrimaryContainer = Color.Unspecified
        var capturedDarkContent = Color.Unspecified

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false, setWindowColors = false) {
                capturedPrimaryContainer = MaterialTheme.colorScheme.primaryContainer
                capturedDarkContent = MaterialTheme.colorScheme.onSurface
                CompositionLocalProvider(
                    LocalCollapsingHeaderStatusBarInsets provides WindowInsets(top = statusBarDp)
                ) {
                    CollapsingTabHeaderScaffold(
                        modifier = Modifier.testTag("scrim_root"),
                        headerContentHeight = LayoutConstants.COMPACT_HEADER_CONTENT_HEIGHT,
                        header = {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(LayoutConstants.COMPACT_HEADER_CONTENT_HEIGHT),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Header")
                            }
                        }
                    ) { headerState ->
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("scrim_list"),
                            contentPadding = PaddingValues(top = headerState.visibleHeaderHeightDp)
                        ) {
                            items(20) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(80.dp)
                                        .background(capturedDarkContent)
                                )
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Expanded (appBarOffsetPx == 0): scrim MUST NOT be composed
        composeTestRule.onNodeWithTag(CollapsingTabHeaderTestTags.STATUS_BAR_SCRIM).assertDoesNotExist()

        // Collapse header by swiping up: scrim MUST appear and soften dark scrolled card behind status bar
        composeTestRule.onNodeWithTag("scrim_list").performTouchInput {
            swipeUp(startY = bottom * 0.8f, endY = top + 60f, durationMillis = 300)
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(CollapsingTabHeaderTestTags.STATUS_BAR_SCRIM).assertExists()
        val scrimBounds = composeTestRule.onNodeWithTag(CollapsingTabHeaderTestTags.STATUS_BAR_SCRIM)
            .fetchSemanticsNode().boundsInRoot
        val expectedStatusBarPx = with(composeTestRule.density) { statusBarDp.roundToPx() }
        val expectedScrimPx = with(composeTestRule.density) {
            (statusBarDp + STATUS_BAR_SCRIM_FEATHER_DP).roundToPx()
        }
        assertEquals(
            "Scrim must cover statusBarHeight + 16.dp feather",
            expectedScrimPx.toFloat(),
            scrimBounds.height,
            2f
        )

        val collapsedBmp = composeTestRule.onNodeWithTag("scrim_root").captureToImage().asAndroidBitmap()
        val sampleX = collapsedBmp.width / 2
        val midBarY = expectedStatusBarPx / 2
        val lowerBarY = (expectedStatusBarPx * 0.75f).toInt()
        for ((label, sampleY) in listOf("mid status bar (50%)" to midBarY, "lower status bar (75%)" to lowerBarY)) {
            val pixel = collapsedBmp.getPixel(sampleX, sampleY)
            assertNotEquals(
                "Collapsed status-bar scrim at $label must NOT be pinned primaryContainer",
                capturedPrimaryContainer.toArgb(),
                pixel
            )
            assertNotEquals(
                "Collapsed status-bar scrim at $label must shield clock/icons from raw dark content",
                capturedDarkContent.toArgb(),
                pixel
            )
            val blendedRed = android.graphics.Color.red(pixel)
            assertTrue(
                "Status-bar clock/icon band at $label must stay strongly veiled toward Light surface (red=$blendedRed)",
                blendedRed >= 235
            )
        }
        val featherEdgeRed = android.graphics.Color.red(collapsedBmp.getPixel(sampleX, expectedScrimPx - 2))
        assertTrue(
            "Bottom edge of 16.dp feather must smoothly fade back toward scrolled content (red=$featherEdgeRed)",
            featherEdgeRed < 120
        )

        // Downward Quick Return restores header cleanly and removes the collapsed scrim
        composeTestRule.onNodeWithTag("scrim_list").performTouchInput {
            swipeDown(startY = top + 120f, endY = bottom * 0.8f, durationMillis = 300)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(CollapsingTabHeaderTestTags.STATUS_BAR_SCRIM).assertDoesNotExist()
        val expandedTopPixel = composeTestRule.onNodeWithTag("scrim_root").captureToImage().asAndroidBitmap()
            .getPixel(collapsedBmp.width / 2, expectedStatusBarPx / 2)
        assertEquals(capturedPrimaryContainer.toArgb(), expandedTopPixel)
    }
}
