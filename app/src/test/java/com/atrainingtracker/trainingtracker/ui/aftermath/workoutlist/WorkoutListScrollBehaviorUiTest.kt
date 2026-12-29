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

package com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.lifecycle.MutableLiveData
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.WorkoutCardSectionPreferences
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.migration.AutoImportManager
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.repositories.SimpleSportTypeInfo
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.WorkoutNavigationEvents
import com.atrainingtracker.trainingtracker.ui.aftermath.DeletionProgress
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutSectionType
import com.atrainingtracker.trainingtracker.ui.components.workoutheader.WorkoutHeaderTestTags
import com.atrainingtracker.trainingtracker.ui.map.AftermathMapUIState
import com.atrainingtracker.trainingtracker.ui.map.TrackOnMapAftermathViewModel
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDateTime

/**
 * Behavioral Robolectric Compose UI tests for Workout List prepend top-anchoring and
 * post-tracking vs. manual `EditWorkoutScreen` dismissal scroll behavior
 * (`REQ-WKO-046`, `TST-WKO-046.1`–`TST-WKO-046.3`, `ATT-10871`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "de-rDE-w412dp-h915dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WorkoutListScrollBehaviorUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var application: Application
    private lateinit var mockWorkoutRepository: WorkoutRepository
    private lateinit var mockEquipmentRepository: EquipmentRepository
    private lateinit var mockSportTypesRepository: SportTypesRepository
    private lateinit var mockDiscoveryManager: EquipmentAndSportTypeDiscoveryManager
    private lateinit var mockClusterEngine: WorkoutClusterEngine
    private lateinit var mockSummariesViewModel: WorkoutSummariesViewModel
    private lateinit var mockTrackOnMapViewModel: TrackOnMapAftermathViewModel

    private lateinit var initialWorkoutLoadedLiveData: MutableLiveData<WorkoutData>
    private lateinit var allWorkoutsFlow: MutableStateFlow<List<WorkoutData>>
    private lateinit var sortOrderFlow: MutableStateFlow<WorkoutSortOrder>
    private lateinit var deletionProgressLiveData: MutableLiveData<DeletionProgress>

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        TrainingApplication.setAppContextForTesting(application)
        TrainingApplication.setSharedPreferencesForTesting(
            PreferenceManager.getDefaultSharedPreferences(application)
        )

        WorkoutNavigationEvents.reset()
        WorkoutNavigationEvents.consumeLowBatteryAlert()
        WorkoutNavigationEvents.resetNavigateToWorkout()

        runBlocking {
            TuningPreferencesDataStore.getInstance(application)
                .setHasDismissedBackgroundReliabilityPrompt(true)
        }

        initialWorkoutLoadedLiveData = MutableLiveData()
        allWorkoutsFlow = MutableStateFlow(emptyList())
        sortOrderFlow = MutableStateFlow(WorkoutSortOrder.DATE)
        deletionProgressLiveData = MutableLiveData(DeletionProgress.Idle)

        mockWorkoutRepository = mockk(relaxed = true)
        mockEquipmentRepository = mockk(relaxed = true)
        mockSportTypesRepository = mockk(relaxed = true)
        mockDiscoveryManager = mockk(relaxed = true)
        mockClusterEngine = mockk(relaxed = true)

        every { mockWorkoutRepository.initialWorkoutLoaded } returns initialWorkoutLoadedLiveData
        every { mockWorkoutRepository.allWorkouts } returns allWorkoutsFlow
        coEvery { mockWorkoutRepository.loadWorkout(any()) } coAnswers {
            val id = firstArg<Long>()
            val match = allWorkoutsFlow.value.find { it.id == id }
            if (match != null) {
                initialWorkoutLoadedLiveData.postValue(match)
            }
        }
        every { mockEquipmentRepository.equipmentList } returns emptyList()
        every { mockSportTypesRepository.sportTypesList } returns listOf(
            SimpleSportTypeInfo(1L, "Radfahren", BSportType.BIKE)
        )
        every { mockSportTypesRepository.getBSportType(1L) } returns BSportType.BIKE
        every { mockSportTypesRepository.getStravaName(1L) } returns "Ride"
        every { mockDiscoveryManager.getSpeedBasedSportTypeNames(any(), any()) } returns setOf("Radfahren")
        every { mockDiscoveryManager.getEquipmentNamesForSport(any()) } returns emptySet()
        every { mockDiscoveryManager.getLinkedSportTypeIds(any<Long>()) } returns emptySet()
        every { mockDiscoveryManager.getCandidateBSportTypes(any(), any()) } returns setOf(BSportType.BIKE)

        WorkoutRepository.resetForTesting(mockWorkoutRepository)
        EquipmentRepository.resetForTesting(mockEquipmentRepository)
        SportTypesRepository.resetForTesting(mockSportTypesRepository)
        EquipmentAndSportTypeDiscoveryManager.resetForTesting(mockDiscoveryManager)
        WorkoutClusterEngine.resetForTesting(mockClusterEngine)

        mockkObject(AutoImportManager)
        every { AutoImportManager.triggerSyncIfNeeded(any()) } returns Unit

        mockkStatic(GoogleApiAvailability::class)
        val mockApiAvailability = mockk<GoogleApiAvailability>(relaxed = true)
        every { GoogleApiAvailability.getInstance() } returns mockApiAvailability
        every { mockApiAvailability.isGooglePlayServicesAvailable(any()) } returns ConnectionResult.SERVICE_MISSING

        mockSummariesViewModel = mockk(relaxed = true)
        every { mockSummariesViewModel.workouts } returns allWorkoutsFlow
        every { mockSummariesViewModel.allWorkouts } returns allWorkoutsFlow
        every { mockSummariesViewModel.sortOrder } returns sortOrderFlow
        every { mockSummariesViewModel.isCompactView } returns MutableStateFlow(false)
        every { mockSummariesViewModel.workoutCardPreferences } returns MutableStateFlow(
            WorkoutCardSectionPreferences(
                showDetails = true,
                showExtrema = false,
                showLaps = false,
                showDescription = false,
                showMapPreview = false,
                showElevationProfile = false,
                showTelemetryCharts = false,
                showZoneAnalysis = false,
                showGradeDistribution = false,
                showStrava = false,
                showRpeAndFeel = false
            )
        )
        every { mockSummariesViewModel.workoutSectionsOrder } returns MutableStateFlow(WorkoutSectionType.DEFAULT_ORDER)
        every { mockSummariesViewModel.filterCriteria } returns MutableStateFlow(WorkoutFilterCriteria())
        every { mockSummariesViewModel.knownLocations } returns MutableStateFlow(emptyList())
        every { mockSummariesViewModel.availableClusters } returns MutableStateFlow(emptyList())
        every { mockSummariesViewModel.saveRouteStatus } returns MutableStateFlow(null)
        every { mockSummariesViewModel.deletionProgress } returns deletionProgressLiveData
        every { mockSummariesViewModel.shouldScrollToTop(any()) } returns false

        mockTrackOnMapViewModel = mockk(relaxed = true)
        every { mockTrackOnMapViewModel.uiState } returns MutableStateFlow(AftermathMapUIState())
        every { mockTrackOnMapViewModel.enabledTrackTypes } returns MutableStateFlow(emptySet())
    }

    @After
    fun tearDown() {
        WorkoutNavigationEvents.reset()
        WorkoutNavigationEvents.consumeLowBatteryAlert()
        WorkoutNavigationEvents.resetNavigateToWorkout()

        runBlocking {
            TuningPreferencesDataStore.getInstance(application)
                .setHasDismissedBackgroundReliabilityPrompt(true)
        }
        WorkoutRepository.resetForTesting(null)
        EquipmentRepository.resetForTesting(null)
        SportTypesRepository.resetForTesting(null)
        EquipmentAndSportTypeDiscoveryManager.resetForTesting(null)
        WorkoutClusterEngine.resetForTesting(null)
        unmockkAll()
    }

    private fun buildRideWorkout(
        id: Long,
        name: String,
        startTimeS: Long = 1797666877L + id
    ): WorkoutData = WorkoutData(
        id = id,
        finished = true,
        fileBaseName = "2026-12-23_$id",
        workoutName = name,
        sportId = 1L,
        sportName = "Radfahren",
        bSportType = BSportType.BIKE,
        startTimeS = startTimeS,
        formattedDate = "23.12.2026",
        formattedTime = "08:54",
        localDateTime = LocalDateTime.of(2026, 12, 23, 8, 54),
        equipmentName = "Gravel Bike",
        equipmentId = 2L,
        commute = false,
        trainer = false,
        race = false,
        mapPolyline = "",
        encodedAltitudes = "",
        encodedDistances = "",
        uploadToStrava = 1,
        totalDistance = 24850.0,
        maxDisplacement = 6200.0,
        activeTimeSec = 3620L,
        totalTimeSec = 3710L,
        avgSpeedMps = 6.86,
        ascentMeters = 285L,
        descentMeters = 285L,
        minAltitude = 410.0,
        maxAltitude = 540.0,
        description = null,
        goal = null,
        method = null,
        stravaSportName = "Ride"
    )

    @Test
    @Tst("TST-WKO-046.1")
    fun prependAtTop_underDateSort_keepsFirstVisibleItemIndexZeroAcrossTabs() {
        val w2 = buildRideWorkout(202L, "Second Most Recent Ride", startTimeS = 2000L)
        val w1 = buildRideWorkout(201L, "Older Base Ride", startTimeS = 1000L)
        val w3 = buildRideWorkout(203L, "Brand New Prepended Ride", startTimeS = 3000L)
        val workoutsState = MutableStateFlow(listOf(w2, w1))

        lateinit var allListState: LazyListState
        lateinit var bikeListState: LazyListState
        lateinit var pagerState: PagerState

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                val list by workoutsState.collectAsState()
                pagerState = rememberPagerState(pageCount = { 4 })
                allListState = rememberLazyListState()
                bikeListState = rememberLazyListState()
                WorkoutTabsScreen(
                    workouts = list,
                    pagerState = pagerState,
                    allListState = allListState,
                    bikeListState = bikeListState,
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
                    isCompactView = false,
                    onToggleCompactView = {},
                    onDeleteOldWorkouts = {}
                )
            }
        }
        awaitNodeDisplayed("Second Most Recent Ride")

        assertEquals(0, allListState.firstVisibleItemIndex)
        composeTestRule.onNodeWithText("Second Most Recent Ride").assertIsDisplayed()

        // Prepend newly finished workout at index 0 while viewport is at top
        workoutsState.value = listOf(w3, w2, w1)
        composeTestRule.waitForIdle()
        awaitNodeDisplayed("Brand New Prepended Ride")

        assertEquals(
            "Prepending at top under DATE sort must keep allListState at index 0",
            0,
            allListState.firstVisibleItemIndex
        )
        assertEquals(w3.id, allListState.layoutInfo.visibleItemsInfo.firstOrNull()?.key)
        composeTestRule.onNodeWithText("Brand New Prepended Ride").assertIsDisplayed()

        // Switching to the Bike tab must also display the prepended workout at index 0
        composeTestRule.runOnUiThread {
            runBlocking { pagerState.scrollToPage(1) }
        }
        composeTestRule.waitForIdle()
        awaitVisibleItems(bikeListState)
        assertEquals(0, bikeListState.firstVisibleItemIndex)
        assertEquals(w3.id, bikeListState.layoutInfo.visibleItemsInfo.firstOrNull()?.key)
        awaitNodeDisplayed("Brand New Prepended Ride")
    }

    @Test
    @Tst("TST-WKO-046.2")
    fun postTrackingEditDismissal_afterAsyncPrepend_scrollsToTopAndCapturesScreenshot() {
        val initialList = (5 downTo 1).map { idx ->
            buildRideWorkout(9000L + idx, "Prior Ride #$idx", startTimeS = 1000L + idx * 100L)
        }
        val newlyFinished = buildRideWorkout(9006L, "Newly Finished Evening Ride", startTimeS = 2000L)
        allWorkoutsFlow.value = initialList

        val cancelLabel = application.getString(R.string.cancel)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag(TAG_ROOT)
                ) {
                    WorkoutSummariesTabbedScreen(
                        viewModel = mockSummariesViewModel,
                        trackOnMapViewModel = mockTrackOnMapViewModel
                    )
                }
            }
        }
        awaitNodeDisplayed("Prior Ride #5")

        // Simulate user having scrolled down before starting tracking (index > 0)
        repeat(4) {
            composeTestRule.onNodeWithTag(TAG_ROOT).performTouchInput { swipeUp() }
            composeTestRule.waitForIdle()
        }
        composeTestRule.onAllNodesWithText("Prior Ride #5").assertCountEquals(0)

        // Tracking finishes -> post-tracking EditWorkoutScreen opens via WorkoutNavigationEvents
        WorkoutNavigationEvents.triggerEdit(newlyFinished.id)
        composeTestRule.waitForIdle()
        awaitNodeDisplayed(cancelLabel)
        composeTestRule.onNodeWithText(cancelLabel).assertIsDisplayed()

        // Repository async reloadWorkoutData prepends the newly finished workout at index 0 while EditWorkoutScreen is open
        allWorkoutsFlow.value = listOf(newlyFinished) + initialList
        composeTestRule.waitForIdle()

        // User closes EditWorkoutScreen -> Workout List must scroll to index 0 showing the newly finished workout
        composeTestRule.onNodeWithText(cancelLabel).performClick()
        composeTestRule.waitForIdle()
        awaitNodeDisplayed("Newly Finished Evening Ride")

        composeTestRule.onNodeWithText("Newly Finished Evening Ride").assertIsDisplayed()
        assertNull(
            "Sticky navigateToEdit event must be reset on EditWorkoutScreen dismissal",
            WorkoutNavigationEvents.navigateToEdit.replayCache.lastOrNull()
        )

        // Capture Rule 8.5 PNG verifying newly finished workout at top of Workout List
        val bitmap = composeTestRule.onNodeWithTag(TAG_ROOT).captureToImage().asAndroidBitmap()
        val scaled = scaleBitmapToMaxWidth(bitmap, 720)
        val saved = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = scaled,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10871/screenshots/ATT-10871_post_tracking_edit_top_workout_de.png"
        )
        assertTrue("Screenshot must exist and be non-empty: ${saved.path}", saved.exists() && saved.length() > 1_000L)
    }

    @Test
    @Tst("TST-WKO-046.2")
    fun postTrackingEditDismissal_whenStartedAtTop_doesNotShiftToSecondWorkout() {
        val prevTop = buildRideWorkout(9105L, "Previous Top Ride", startTimeS = 1500L)
        val older = buildRideWorkout(9104L, "Older Ride", startTimeS = 1400L)
        val newlyFinished = buildRideWorkout(9106L, "Freshly Completed Ride", startTimeS = 2000L)
        allWorkoutsFlow.value = listOf(prevTop, older)

        // Trigger post-tracking edit before screen mounts (exact TrainingApplication.trackingStopped flow)
        WorkoutNavigationEvents.triggerEdit(newlyFinished.id)
        val cancelLabel = application.getString(R.string.cancel)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                WorkoutSummariesTabbedScreen(
                    viewModel = mockSummariesViewModel,
                    trackOnMapViewModel = mockTrackOnMapViewModel
                )
            }
        }
        composeTestRule.waitForIdle()
        awaitNodeDisplayed(cancelLabel)
        composeTestRule.onNodeWithText(cancelLabel).assertIsDisplayed()

        // Async reloadWorkoutData prepends newlyFinished at index 0 while EditWorkoutScreen is open
        allWorkoutsFlow.value = listOf(newlyFinished, prevTop, older)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(cancelLabel).performClick()
        composeTestRule.waitForIdle()
        awaitNodeDisplayed("Freshly Completed Ride")

        val freshBounds = composeTestRule.onNodeWithText("Freshly Completed Ride")
            .assertIsDisplayed()
            .fetchSemanticsNode()
            .boundsInRoot
        val prevBounds = composeTestRule.onNodeWithText("Previous Top Ride")
            .fetchSemanticsNode()
            .boundsInRoot
        assertTrue(
            "Newly finished workout must appear above previous top workout (freshTop=${freshBounds.top}, prevTop=${prevBounds.top})",
            freshBounds.top < prevBounds.top
        )
    }

    @Test
    @Tst("TST-WKO-046.3")
    fun manualMidListEdit_preservesScrollPositionOnClose_andScrolledPrependStaysAnchored() {
        val initialList = (6 downTo 1).map { idx ->
            buildRideWorkout(9200L + idx, "MidList Ride #$idx", startTimeS = 1000L + idx * 100L)
        }
        allWorkoutsFlow.value = initialList
        val cancelLabel = application.getString(R.string.cancel)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag(TAG_ROOT)
                ) {
                    WorkoutSummariesTabbedScreen(
                        viewModel = mockSummariesViewModel,
                        trackOnMapViewModel = mockTrackOnMapViewModel
                    )
                }
            }
        }
        awaitNodeDisplayed("MidList Ride #6")

        // Scroll down until top item (#6) is off-screen and an older workout (#2) is visible
        repeat(4) {
            composeTestRule.onNodeWithTag(TAG_ROOT).performTouchInput { swipeUp() }
            composeTestRule.waitForIdle()
        }
        composeTestRule.onAllNodesWithText("MidList Ride #6").assertCountEquals(0)
        awaitNodeDisplayed("MidList Ride #2")
        composeTestRule.onNodeWithText("MidList Ride #2").assertIsDisplayed()

        // Open EditWorkoutScreen manually via a visible older card's Edit button
        val editButtons = composeTestRule.onAllNodes(hasTestTag(WorkoutHeaderTestTags.EDIT_BUTTON))
        val visibleEditIndex = (0 until editButtons.fetchSemanticsNodes().size).first { idx ->
            val bounds = editButtons[idx].fetchSemanticsNode().boundsInRoot
            bounds.top >= 250f && bounds.bottom <= 2000f
        }
        editButtons[visibleEditIndex].performClick()
        composeTestRule.waitForIdle()
        awaitNodeDisplayed(cancelLabel)
        composeTestRule.onNodeWithText(cancelLabel).assertIsDisplayed()

        // Dismiss manual EditWorkoutScreen -> must stay at scrolled position (NOT jump to index 0)
        composeTestRule.onNodeWithText(cancelLabel).performClick()
        composeTestRule.waitForIdle()
        awaitNodeDisplayed("MidList Ride #2")

        composeTestRule.onNodeWithText("MidList Ride #2").assertIsDisplayed()
        composeTestRule.onAllNodesWithText("MidList Ride #6").assertCountEquals(0)

        // Also verify prepend while scrolled down preserves the scrolled viewport
        val newTop = buildRideWorkout(9299L, "Background Strava Import", startTimeS = 5000L)
        allWorkoutsFlow.value = listOf(newTop) + initialList
        composeTestRule.waitForIdle()
        awaitNodeDisplayed("MidList Ride #2")

        composeTestRule.onNodeWithText("MidList Ride #2").assertIsDisplayed()
        composeTestRule.onAllNodesWithText("Background Strava Import").assertCountEquals(0)
    }

    /**
     * Synchronizes Compose UI assertions across `StandardTestDispatcher` frames, `LazyColumn`
     * prepend/layout passes, and `Dispatchers.IO`-backed `produceState` / DataStore emissions
     * under Kover instrumentation.
     */
    private fun awaitNodeDisplayed(text: String, timeoutMillis: Long = 5_000L) {
        composeTestRule.waitUntil(timeoutMillis = timeoutMillis) {
            runCatching {
                composeTestRule.onNodeWithText(text).assertIsDisplayed()
                true
            }.getOrDefault(false)
        }
        composeTestRule.waitForIdle()
    }

    /**
     * Waits until [listState] has completed at least one layout pass with visible items.
     */
    private fun awaitVisibleItems(listState: LazyListState, timeoutMillis: Long = 5_000L) {
        composeTestRule.waitUntil(timeoutMillis = timeoutMillis) {
            listState.layoutInfo.visibleItemsInfo.isNotEmpty()
        }
        composeTestRule.waitForIdle()
    }

    private fun scaleBitmapToMaxWidth(bitmap: Bitmap, maxWidthPx: Int): Bitmap {
        if (bitmap.width <= maxWidthPx) return bitmap
        val ratio = maxWidthPx.toFloat() / bitmap.width.toFloat()
        val targetHeight = (bitmap.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, maxWidthPx, targetHeight, true)
    }

    companion object {
        private const val TAG_ROOT = "workout_list_scroll_test_root"
    }
}
