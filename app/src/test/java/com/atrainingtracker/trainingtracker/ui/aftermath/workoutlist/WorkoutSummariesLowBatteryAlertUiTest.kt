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
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.MutableLiveData
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.WorkoutCardSectionPreferences
import com.atrainingtracker.trainingtracker.activities.MainActivityWithNavigation
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
import com.atrainingtracker.trainingtracker.database.MilestoneAutoNamingManager
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.migration.AutoImportManager
import com.atrainingtracker.trainingtracker.monetization.GarageNudgeEvent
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
import com.atrainingtracker.trainingtracker.ui.ant.AntDialogState
import com.atrainingtracker.trainingtracker.ui.map.AftermathMapUIState
import com.atrainingtracker.trainingtracker.ui.map.TrackOnMapAftermathViewModel
import com.atrainingtracker.trainingtracker.ui.navigation.NavigationDrawerController
import com.atrainingtracker.trainingtracker.ui.navigation.SettingsBottomSheetType
import com.atrainingtracker.trainingtracker.ui.navigation.hasActiveExternalModal
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.getBatterySnackbarColors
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
 * Behavioral Robolectric Compose UI tests verifying modal-deferred post-workout low-battery
 * snackbar presentation, cancellation-safe non-consumption, immediate unobstructed display,
 * CRITICAL preemption, and external modal coverage (`REQ-UI-356.20`–`.22`, `TST-UI-316`, `ATT-10754`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "de-rDE-w412dp-h915dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WorkoutSummariesLowBatteryAlertUiTest {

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
        val rideWorkout = buildRideWorkout(8505L, "Metzger und Bäcker #4")
        allWorkoutsFlow = MutableStateFlow(listOf(rideWorkout))
        deletionProgressLiveData = MutableLiveData(DeletionProgress.Idle)

        mockWorkoutRepository = mockk(relaxed = true)
        mockEquipmentRepository = mockk(relaxed = true)
        mockSportTypesRepository = mockk(relaxed = true)
        mockDiscoveryManager = mockk(relaxed = true)
        mockClusterEngine = mockk(relaxed = true)

        every { mockWorkoutRepository.initialWorkoutLoaded } returns initialWorkoutLoadedLiveData
        every { mockWorkoutRepository.allWorkouts } returns allWorkoutsFlow
        coEvery { mockWorkoutRepository.loadWorkout(8505L) } coAnswers {
            initialWorkoutLoadedLiveData.postValue(rideWorkout)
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
        every { mockSummariesViewModel.sortOrder } returns MutableStateFlow(WorkoutSortOrder.DATE)
        every { mockSummariesViewModel.isCompactView } returns MutableStateFlow(false)
        every { mockSummariesViewModel.workoutCardPreferences } returns MutableStateFlow(WorkoutCardSectionPreferences())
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

    private fun buildRideWorkout(id: Long, name: String): WorkoutData = WorkoutData(
        id = id,
        finished = true,
        fileBaseName = "2026-12-19_085437",
        workoutName = name,
        sportId = 1L,
        sportName = "Radfahren",
        bSportType = BSportType.BIKE,
        startTimeS = 1797666877L,
        formattedDate = "19.12.2026",
        formattedTime = "08:54",
        localDateTime = LocalDateTime.of(2026, 12, 19, 8, 54),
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

    private fun latestAlert(): WorkoutNavigationEvents.LowBatteryAlert? =
        WorkoutNavigationEvents.lowBatteryAlert.replayCache.lastOrNull()

    private fun buildRearVueAlert(
        batteryPct: Int = 13,
        severity: WorkoutNavigationEvents.BatteryAlertSeverity = WorkoutNavigationEvents.BatteryAlertSeverity.WARNING
    ): WorkoutNavigationEvents.LowBatteryAlert {
        val message = application.getString(R.string.sensor_battery_snackbar_single, "RearVue8", batteryPct)
        return WorkoutNavigationEvents.LowBatteryAlert(
            message = message,
            deviceNames = listOf("RearVue8"),
            severity = severity,
            lowestBatteryPercentage = batteryPct
        )
    }

    @Test
    @Tst("TST-UI-316")
    fun editWorkoutDialogOpenOver15s_defersLowBatteryAlertUntilCancelCloseAndCapturesScreenshot_TST_UI_316() {
        val alert = buildRearVueAlert(13, WorkoutNavigationEvents.BatteryAlertSeverity.WARNING)
        val cancelLabel = application.getString(R.string.cancel)
        val viewSensorsLabel = application.getString(R.string.sensor_battery_action_view_sensors)

        // Post-workout race: both EditWorkout trigger and LowBatteryAlert arrive together
        WorkoutNavigationEvents.triggerEdit(8505L)
        WorkoutNavigationEvents.triggerLowBatteryAlert(alert)

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag(TAG_ROOT)
                ) {
                    WorkoutSummariesTabbedScreen(
                        viewModel = mockSummariesViewModel,
                        trackOnMapViewModel = mockTrackOnMapViewModel,
                        isExternalModalActive = false
                    )
                }
            }
        }
        composeTestRule.mainClock.advanceTimeBy(500L)
        composeTestRule.waitForIdle()

        // EditWorkoutDialog is open above Scaffold
        composeTestRule.onNodeWithText(cancelLabel).assertIsDisplayed()

        // Athlete spends > 15 s editing the workout -> snackbar MUST stay hidden and unconsumed
        composeTestRule.mainClock.advanceTimeBy(16_000L)
        composeTestRule.waitForIdle()

        composeTestRule.onAllNodesWithText(alert.message).assertCountEquals(0)
        assertEquals(
            "LowBatteryAlert must NOT be consumed while EditWorkoutDialog stays open > 15s",
            alert,
            latestAlert()
        )

        // Athlete dismisses EditWorkoutDialog via Cancel -> snackbar displays cleanly on unobstructed Scaffold
        composeTestRule.onNodeWithText(cancelLabel).performClick()
        composeTestRule.mainClock.advanceTimeBy(500L)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(alert.message).assertIsDisplayed()
        composeTestRule.onNodeWithText(viewSensorsLabel).assertIsDisplayed()
        assertEquals(
            "LowBatteryAlert must remain unconsumed while snackbar is still displayed",
            alert,
            latestAlert()
        )

        // Capture visual verification PNG routed safely via GoldenScreenshotOutput
        val bitmap = composeTestRule.onNodeWithTag(TAG_ROOT).captureToImage().asAndroidBitmap()
        val scaled = scaleBitmapToMaxWidth(bitmap, 720)
        val saved = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = scaled,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10754/screenshots/ATT-10754_post_modal_low_battery_snackbar_de.png"
        )
        assertTrue("Screenshot must exist and be non-empty: ${saved.path}", saved.exists() && saved.length() > 1_000L)

        // After SnackbarDuration.Long (10 s) finishes cleanly -> alert is consumed
        composeTestRule.mainClock.advanceTimeBy(11_000L)
        composeTestRule.waitForIdle()

        composeTestRule.onAllNodesWithText(alert.message).assertCountEquals(0)
        assertNull("LowBatteryAlert must be consumed after unobstructed snackbar dismissal", latestAlert())
    }

    @Test
    @Tst("TST-UI-316")
    fun editWorkoutDialogOpenOver15s_saveClose_displaysDeferredAlertAndActionConsumes_TST_UI_316() {
        val alert = buildRearVueAlert(13, WorkoutNavigationEvents.BatteryAlertSeverity.WARNING)
        val saveLabel = application.getString(R.string.save)
        val viewSensorsLabel = application.getString(R.string.sensor_battery_action_view_sensors)

        WorkoutNavigationEvents.triggerEdit(8505L)
        WorkoutNavigationEvents.triggerLowBatteryAlert(alert)

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                WorkoutSummariesTabbedScreen(
                    viewModel = mockSummariesViewModel,
                    trackOnMapViewModel = mockTrackOnMapViewModel,
                    isExternalModalActive = false
                )
            }
        }
        composeTestRule.mainClock.advanceTimeBy(500L)
        composeTestRule.waitForIdle()

        // Spend > 15 s in EditWorkoutDialog before saving
        composeTestRule.mainClock.advanceTimeBy(16_000L)
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithText(alert.message).assertCountEquals(0)
        assertEquals(alert, latestAlert())

        // Tap Save -> EditWorkoutDialog persists & closes -> deferred snackbar appears
        composeTestRule.onNodeWithText(saveLabel).performClick()
        composeTestRule.mainClock.advanceTimeBy(500L)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(alert.message).assertIsDisplayed()
        composeTestRule.onNodeWithText(viewSensorsLabel).assertIsDisplayed()

        // Tap action button -> snackbar dismisses and alert is consumed immediately
        composeTestRule.onNodeWithText(viewSensorsLabel).performClick()
        composeTestRule.mainClock.advanceTimeBy(500L)
        composeTestRule.waitForIdle()

        composeTestRule.onAllNodesWithText(alert.message).assertCountEquals(0)
        assertNull("Tapping action button must consume LowBatteryAlert", latestAlert())
    }

    @Test
    @Tst("TST-UI-316")
    fun noBlockingModal_lowBatteryAlertDisplaysPromptlyAndActionNavigates_TST_UI_316() {
        val alert = buildRearVueAlert(13, WorkoutNavigationEvents.BatteryAlertSeverity.WARNING)
        val viewSensorsLabel = application.getString(R.string.sensor_battery_action_view_sensors)
        var viewSensorsClicks = 0
        var consumeCalls = 0
        val alertFlow = MutableStateFlow<WorkoutNavigationEvents.LowBatteryAlert?>(alert)

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                val snackbarHostState = remember { SnackbarHostState() }
                LowBatterySnackbarEffect(
                    snackbarHostState = snackbarHostState,
                    isBlockingModalActive = false,
                    onViewSensors = { viewSensorsClicks++ },
                    alertFlow = alertFlow,
                    onConsumeAlert = {
                        consumeCalls++
                        alertFlow.value = null
                    }
                )
                Scaffold(
                    snackbarHost = {
                        SnackbarHost(hostState = snackbarHostState) { data ->
                            val visuals = data.visuals as WorkoutNavigationEvents.BatterySnackbarVisuals
                            val colors = getBatterySnackbarColors(visuals.severity)
                            Snackbar(
                                snackbarData = data,
                                containerColor = colors.containerColor,
                                contentColor = colors.contentColor,
                                actionColor = colors.actionColor
                            )
                        }
                    }
                ) { padding ->
                    Box(Modifier.padding(padding)) {
                        Text("Workouts")
                    }
                }
            }
        }
        composeTestRule.mainClock.advanceTimeBy(250L)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(alert.message).assertIsDisplayed()
        composeTestRule.onNodeWithText(viewSensorsLabel).assertIsDisplayed()
        assertEquals(0, consumeCalls)

        composeTestRule.onNodeWithText(viewSensorsLabel).performClick()
        composeTestRule.mainClock.advanceTimeBy(250L)
        composeTestRule.waitForIdle()

        assertEquals("Action click must navigate to sensors", 1, viewSensorsClicks)
        assertEquals("Action click must consume alert exactly once", 1, consumeCalls)
        assertNull(alertFlow.value)
    }

    @Test
    @Tst("TST-UI-316")
    fun externalModalActiveOver15s_defersAlertUntilModalCloses_TST_UI_316() {
        val alert = buildRearVueAlert(8, WorkoutNavigationEvents.BatteryAlertSeverity.CRITICAL)
        val viewSensorsLabel = application.getString(R.string.sensor_battery_action_view_sensors)
        val externalModalOpenFlow = MutableStateFlow(true)

        WorkoutNavigationEvents.triggerLowBatteryAlert(alert)

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            val externalModalOpen by externalModalOpenFlow.collectAsState()
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                WorkoutSummariesTabbedScreen(
                    viewModel = mockSummariesViewModel,
                    trackOnMapViewModel = mockTrackOnMapViewModel,
                    isExternalModalActive = externalModalOpen
                )
            }
        }
        composeTestRule.mainClock.advanceTimeBy(16_000L)
        composeTestRule.waitForIdle()

        composeTestRule.onAllNodesWithText(alert.message).assertCountEquals(0)
        assertEquals("External modal (Jubilee/Quota/Garage) must defer consumption", alert, latestAlert())

        // External modal closes -> alert appears immediately
        externalModalOpenFlow.value = false
        composeTestRule.mainClock.advanceTimeBy(500L)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(alert.message).assertIsDisplayed()
        composeTestRule.onNodeWithText(viewSensorsLabel).assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-316")
    fun tabSwitchWhileSnackbarVisible_preservesUnobstructedSnackbar_TST_UI_316() {
        val alert = buildRearVueAlert(13, WorkoutNavigationEvents.BatteryAlertSeverity.WARNING)
        val bikeTabLabel = application.getString(R.string.workout_summaries_tab_bike)
        val viewSensorsLabel = application.getString(R.string.sensor_battery_action_view_sensors)

        WorkoutNavigationEvents.triggerLowBatteryAlert(alert)

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                WorkoutSummariesTabbedScreen(
                    viewModel = mockSummariesViewModel,
                    trackOnMapViewModel = mockTrackOnMapViewModel,
                    isExternalModalActive = false
                )
            }
        }
        composeTestRule.mainClock.advanceTimeBy(500L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(alert.message).assertIsDisplayed()

        // Switch from All tab to Bike tab -> Scaffold-hosted snackbar remains visible
        composeTestRule.onNodeWithText(bikeTabLabel).performClick()
        composeTestRule.mainClock.advanceTimeBy(500L)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(alert.message).assertIsDisplayed()
        composeTestRule.onNodeWithText(viewSensorsLabel).assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-316")
    fun modalOpensMidDisplay_cancelsOccludedSnackbarWithoutConsumingAndReDisplaysOnClose_TST_UI_316() {
        val alert = buildRearVueAlert(13, WorkoutNavigationEvents.BatteryAlertSeverity.WARNING)
        val alertFlow = MutableStateFlow<WorkoutNavigationEvents.LowBatteryAlert?>(alert)
        val modalOpenFlow = MutableStateFlow(false)
        var consumeCalls = 0
        lateinit var capturedHostState: SnackbarHostState

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            val modalOpen by modalOpenFlow.collectAsState()
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                val snackbarHostState = remember { SnackbarHostState() }
                capturedHostState = snackbarHostState
                LowBatterySnackbarEffect(
                    snackbarHostState = snackbarHostState,
                    isBlockingModalActive = modalOpen,
                    onViewSensors = {},
                    alertFlow = alertFlow,
                    onConsumeAlert = {
                        consumeCalls++
                        alertFlow.value = null
                    }
                )
                Scaffold(snackbarHost = { SnackbarHost(hostState = snackbarHostState) }) { padding ->
                    Box(Modifier.padding(padding)) { Text("Workouts") }
                }
            }
        }

        // Initially unobstructed -> snackbar starts displaying
        composeTestRule.mainClock.advanceTimeBy(500L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(alert.message).assertIsDisplayed()
        assertNotNull(capturedHostState.currentSnackbarData)
        assertEquals(0, consumeCalls)

        // Blocking modal opens mid-display -> occluded snackbar is cancelled WITHOUT consuming alert
        modalOpenFlow.value = true
        composeTestRule.mainClock.advanceTimeBy(100L)
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(16_000L)
        composeTestRule.waitForIdle()

        assertNull("Occluded snackbar must be dismissed when modal opens", capturedHostState.currentSnackbarData)
        assertEquals("Cancelled showSnackbar must NEVER consume an unseen alert", 0, consumeCalls)
        assertEquals(alert, alertFlow.value)

        // Modal closes -> pending alert re-displays cleanly and consumes once after full duration
        modalOpenFlow.value = false
        composeTestRule.mainClock.advanceTimeBy(500L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(alert.message).assertIsDisplayed()
        assertEquals(0, consumeCalls)

        composeTestRule.mainClock.advanceTimeBy(11_000L)
        composeTestRule.waitForIdle()
        assertEquals(1, consumeCalls)
        assertNull(alertFlow.value)
    }

    @Test
    @Tst("TST-UI-316")
    fun criticalAlertPreemptsActiveWarningWithoutWipingCriticalAlert_TST_UI_316() {
        val warning = buildRearVueAlert(15, WorkoutNavigationEvents.BatteryAlertSeverity.WARNING)
        val critical = buildRearVueAlert(8, WorkoutNavigationEvents.BatteryAlertSeverity.CRITICAL)
        val alertFlow = MutableStateFlow<WorkoutNavigationEvents.LowBatteryAlert?>(warning)
        var consumeCalls = 0

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                val snackbarHostState = remember { SnackbarHostState() }
                LowBatterySnackbarEffect(
                    snackbarHostState = snackbarHostState,
                    isBlockingModalActive = false,
                    onViewSensors = {},
                    alertFlow = alertFlow,
                    onConsumeAlert = {
                        consumeCalls++
                        alertFlow.value = null
                    }
                )
                Scaffold(snackbarHost = { SnackbarHost(hostState = snackbarHostState) }) { padding ->
                    Box(Modifier.padding(padding)) { Text("Workouts") }
                }
            }
        }

        composeTestRule.mainClock.advanceTimeBy(500L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(warning.message).assertIsDisplayed()

        // Critical alert arrives mid-WARNING -> immediately replaces WARNING without consuming CRITICAL
        alertFlow.value = critical
        composeTestRule.mainClock.advanceTimeBy(500L)
        composeTestRule.waitForIdle()

        composeTestRule.onAllNodesWithText(warning.message).assertCountEquals(0)
        composeTestRule.onNodeWithText(critical.message).assertIsDisplayed()
        assertEquals("Preempted WARNING must not consume incoming CRITICAL alert", 0, consumeCalls)
        assertEquals(critical, alertFlow.value)

        composeTestRule.mainClock.advanceTimeBy(11_000L)
        composeTestRule.waitForIdle()
        assertEquals(1, consumeCalls)
        assertNull(alertFlow.value)
    }

    @Test
    @Tst("TST-UI-316")
    fun blockingModalPredicates_coverAllActivityAndWorkoutListOverlays_TST_UI_316() {
        val activity = mockk<MainActivityWithNavigation>(relaxed = true)
        every { activity.firstJubileeCelebrationState } returns null
        every { activity.garageNudgeState } returns null
        every { activity.antDialogState } returns null
        every { activity.showAntStatusSheet } returns false
        every { activity.showStartOrResumeDialogState } returns false
        every { activity.showGpsDisabledDialog } returns false
        every { activity.showHealthConnectRationaleSheet } returns false

        val drawerController = NavigationDrawerController(R.id.drawer_workouts, R.string.Start)
        assertFalse(hasActiveExternalModal(activity, drawerController, hasQuotaReconciliationEvent = false))

        assertTrue(hasActiveExternalModal(activity, drawerController, hasQuotaReconciliationEvent = true))

        every { activity.firstJubileeCelebrationState } returns MilestoneAutoNamingManager.MilestoneCelebrationData(8505L, 100, "Radfahren")
        assertTrue(hasActiveExternalModal(activity, drawerController, hasQuotaReconciliationEvent = false))
        every { activity.firstJubileeCelebrationState } returns null

        every { activity.garageNudgeState } returns mockk<GarageNudgeEvent>(relaxed = true)
        assertTrue(hasActiveExternalModal(activity, drawerController, hasQuotaReconciliationEvent = false))
        every { activity.garageNudgeState } returns null

        drawerController.activeBottomSheet = SettingsBottomSheetType.DISPLAY
        assertTrue(hasActiveExternalModal(activity, drawerController, hasQuotaReconciliationEvent = false))
        drawerController.activeBottomSheet = null

        every { activity.antDialogState } returns AntDialogState.MissingAdapter
        assertTrue(hasActiveExternalModal(activity, drawerController, hasQuotaReconciliationEvent = false))
        every { activity.antDialogState } returns null

        every { activity.showAntStatusSheet } returns true
        assertTrue(hasActiveExternalModal(activity, drawerController, hasQuotaReconciliationEvent = false))
        every { activity.showAntStatusSheet } returns false

        every { activity.showStartOrResumeDialogState } returns true
        assertTrue(hasActiveExternalModal(activity, drawerController, hasQuotaReconciliationEvent = false))
        every { activity.showStartOrResumeDialogState } returns false

        every { activity.showGpsDisabledDialog } returns true
        assertTrue(hasActiveExternalModal(activity, drawerController, hasQuotaReconciliationEvent = false))
        every { activity.showGpsDisabledDialog } returns false

        every { activity.showHealthConnectRationaleSheet } returns true
        assertTrue(hasActiveExternalModal(activity, drawerController, hasQuotaReconciliationEvent = false))
        every { activity.showHealthConnectRationaleSheet } returns false

        // Local workout-list modal predicate coverage
        assertFalse(isBlockingWorkoutListModalActive(false, null, DeletionProgress.Idle, false))
        assertTrue(isBlockingWorkoutListModalActive(true, null, DeletionProgress.Idle, false))
        assertTrue(isBlockingWorkoutListModalActive(false, 8505L, DeletionProgress.Idle, false))
        assertTrue(isBlockingWorkoutListModalActive(false, null, DeletionProgress.InProgress("Test", 8505L), false))
        assertTrue(isBlockingWorkoutListModalActive(false, null, DeletionProgress.Idle, true))
    }

    private fun scaleBitmapToMaxWidth(source: Bitmap, maxWidth: Int): Bitmap {
        if (source.width <= maxWidth) return source
        val targetHeight = (source.height.toFloat() * maxWidth / source.width.toFloat()).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, maxWidth, targetHeight, true)
    }

    companion object {
        private const val TAG_ROOT = "workout_summaries_low_battery_root"
    }
}
