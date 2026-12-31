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
 */

package com.atrainingtracker.trainingtracker.ui.aftermath.editworkout

import android.app.Application
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.HealthConnectClient
import androidx.lifecycle.MutableLiveData
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectManager
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.exporter.FileFormat
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.repositories.SimpleSportTypeInfo
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDateTime
import kotlin.math.abs

/**
 * Behavioral Compose UI contract tests verifying [EditWorkoutScreen] classification toggle tiles,
 * grouped Cloud Sync card, disabled Strava state, and ViewModel Health Connect sync delegation
 * pursuant to REQ-REV-013.1, REQ-REV-013.3, TST-REV-014.2, and REQ-UI-2829.1 (`ATT-10158`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class EditWorkoutClassificationLayoutContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var application: Application
    private lateinit var mockWorkoutRepository: WorkoutRepository
    private lateinit var mockEquipmentRepository: EquipmentRepository
    private lateinit var mockSportTypesRepository: SportTypesRepository
    private lateinit var mockDiscoveryManager: EquipmentAndSportTypeDiscoveryManager
    private lateinit var mockClusterEngine: WorkoutClusterEngine
    private lateinit var initialWorkoutLoadedLiveData: MutableLiveData<WorkoutData>
    private lateinit var allWorkoutsFlow: MutableStateFlow<List<WorkoutData>>
    private var directSyncCalls = 0

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        initialWorkoutLoadedLiveData = MutableLiveData()
        allWorkoutsFlow = MutableStateFlow(emptyList())

        mockWorkoutRepository = mockk(relaxed = true)
        mockEquipmentRepository = mockk(relaxed = true)
        mockSportTypesRepository = mockk(relaxed = true)
        mockDiscoveryManager = mockk(relaxed = true)
        mockClusterEngine = mockk(relaxed = true)

        every { mockWorkoutRepository.initialWorkoutLoaded } returns initialWorkoutLoadedLiveData
        every { mockWorkoutRepository.allWorkouts } returns allWorkoutsFlow
        every { mockEquipmentRepository.equipmentList } returns emptyList()
        every { mockSportTypesRepository.sportTypesList } returns listOf(
            SimpleSportTypeInfo(1L, "Running", BSportType.RUN)
        )
        every { mockSportTypesRepository.getBSportType(1L) } returns BSportType.RUN
        every { mockSportTypesRepository.getStravaName(1L) } returns "Run"
        every { mockDiscoveryManager.getSpeedBasedSportTypeNames(any(), any()) } returns setOf("Running")
        every { mockDiscoveryManager.getEquipmentNamesForSport(any()) } returns emptySet()
        every { mockDiscoveryManager.getLinkedSportTypeIds(any<Long>()) } returns emptySet()
        every { mockDiscoveryManager.getCandidateBSportTypes(any(), any()) } returns setOf(BSportType.RUN)

        WorkoutRepository.resetForTesting(mockWorkoutRepository)
        EquipmentRepository.resetForTesting(mockEquipmentRepository)
        SportTypesRepository.resetForTesting(mockSportTypesRepository)
        EquipmentAndSportTypeDiscoveryManager.resetForTesting(mockDiscoveryManager)
        WorkoutClusterEngine.resetForTesting(mockClusterEngine)

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.uploadToCommunity(FileFormat.STRAVA) } returns true
        every { TrainingApplication.syncToHealthConnect() } returns true

        HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_AVAILABLE
        directSyncCalls = 0
        HealthConnectManager.syncWorkoutAsyncDelegate = { _, _, _ -> directSyncCalls++ }
    }

    @After
    fun tearDown() {
        HealthConnectManager.syncWorkoutAsyncDelegate = null
        HealthConnectManager.sdkStatusOverride = null
        WorkoutRepository.resetForTesting(null)
        EquipmentRepository.resetForTesting(null)
        SportTypesRepository.resetForTesting(null)
        EquipmentAndSportTypeDiscoveryManager.resetForTesting(null)
        WorkoutClusterEngine.resetForTesting(null)
        unmockkAll()
    }

    private fun sampleWorkout(
        id: Long = 101L,
        stravaSportName: String? = "Run",
        commute: Boolean = false,
        trainer: Boolean = false,
        race: Boolean = false,
        epic: Boolean = false,
        syncToHealthConnect: Boolean? = false
    ): WorkoutData = WorkoutData(
        id = id,
        finished = true,
        fileBaseName = "2026-12-30_run_$id",
        workoutName = "Morning Tempo",
        sportId = 1L,
        sportName = "Running",
        bSportType = BSportType.RUN,
        startTimeS = 1767000000L,
        formattedDate = "30.12.2026",
        formattedTime = "08:00",
        localDateTime = LocalDateTime.of(2026, 12, 30, 8, 0),
        equipmentName = null,
        equipmentId = -1L,
        commute = commute,
        trainer = trainer,
        race = race,
        epic = epic,
        mapPolyline = "",
        encodedAltitudes = "",
        encodedDistances = "",
        uploadToStrava = 1,
        totalDistance = 10000.0,
        maxDisplacement = 3000.0,
        activeTimeSec = 2400L,
        totalTimeSec = 2410L,
        avgSpeedMps = 4.16,
        ascentMeters = 40L,
        descentMeters = 40L,
        minAltitude = 120.0,
        maxAltitude = 160.0,
        description = "",
        goal = "",
        method = "",
        stravaSportName = stravaSportName,
        syncToHealthConnect = syncToHealthConnect
    )

    private fun createViewModel(workout: WorkoutData): EditWorkoutViewModel {
        coEvery { mockWorkoutRepository.loadWorkout(workout.id) } coAnswers {
            initialWorkoutLoadedLiveData.postValue(workout)
        }
        return EditWorkoutViewModel(application, workout.id)
    }

    @Test
    @Tst("TST-UI-2829.1")
    fun testClassificationTagTiles_renderEqualWidthToggleableTilesWithMinTouchHeight() {
        val viewModel = createViewModel(sampleWorkout())

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                EditWorkoutScreen(viewModel = viewModel, onBack = {})
            }
        }
        composeTestRule.waitForIdle()

        val commuteNode = composeTestRule.onNodeWithTag(EditWorkoutClassificationTestTags.COMMUTE_TILE)
        val indoorNode = composeTestRule.onNodeWithTag(EditWorkoutClassificationTestTags.INDOOR_TILE)
        val raceNode = composeTestRule.onNodeWithTag(EditWorkoutClassificationTestTags.RACE_TILE)
        val epicNode = composeTestRule.onNodeWithTag(EditWorkoutClassificationTestTags.EPIC_TILE)

        commuteNode.performScrollTo()
            .assertIsDisplayed()
            .assert(isToggleable())
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
            .assertIsOff()
            .assertHeightIsAtLeast(42.dp)

        indoorNode.performScrollTo()
            .assertIsDisplayed()
            .assert(isToggleable())
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
            .assertIsOff()
            .assertHeightIsAtLeast(42.dp)

        composeTestRule.onNodeWithText(application.getString(R.string.indoor_short)).assertIsDisplayed()

        raceNode.performScrollTo()
            .assertIsDisplayed()
            .assert(isToggleable())
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
            .assertIsOff()
            .assertHeightIsAtLeast(46.dp)

        epicNode.performScrollTo()
            .assertIsDisplayed()
            .assert(isToggleable())
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
            .assertIsOff()
            .assertHeightIsAtLeast(46.dp)

        val commuteWidth = commuteNode.getUnclippedBoundsInRoot().let { it.right - it.left }
        val indoorWidth = indoorNode.getUnclippedBoundsInRoot().let { it.right - it.left }
        assertTrue(
            "Routine tiles must share equal weight(1f) width: commute=$commuteWidth, indoor=$indoorWidth",
            abs(commuteWidth.value - indoorWidth.value) <= 2f
        )

        commuteNode.performScrollTo().performClick()
        raceNode.performScrollTo().performClick()
        composeTestRule.waitForIdle()

        commuteNode.performScrollTo().assertIsOn()
        raceNode.performScrollTo().assertIsOn()
        assertEquals(true, viewModel.workoutData.value?.commute)
        assertEquals(true, viewModel.workoutData.value?.race)
    }

    @Test
    @Tst("TST-UI-2829.1")
    fun testGroupedCloudSyncCard_rendersStravaAndHealthConnectAndDelegatesToggleWithoutDirectSync() {
        val viewModel = createViewModel(sampleWorkout(stravaSportName = "Run", syncToHealthConnect = false))

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                EditWorkoutScreen(viewModel = viewModel, onBack = {})
            }
        }
        composeTestRule.waitForIdle()

        val stravaLabel = application.getString(R.string.stravaUpload)
        val hcLabel = application.getString(R.string.health_connect_sync_manual)

        composeTestRule.onNodeWithText(stravaLabel)
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()

        val hcRow = composeTestRule.onNode(hasText(hcLabel) and isToggleable())
        hcRow.performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
            .assertIsOff()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))

        hcRow.performClick()
        composeTestRule.waitForIdle()

        hcRow.assertIsOn()
        assertEquals(true, viewModel.workoutData.value?.syncToHealthConnect)
        assertEquals("EditWorkoutScreen must never invoke HealthConnectManager.syncWorkoutAsync directly", 0, directSyncCalls)

        composeTestRule.onNodeWithText(application.getString(R.string.save)).performClick()
        composeTestRule.waitForIdle()
        verify(exactly = 1) { mockWorkoutRepository.saveWorkoutWithRaceResult(any(), any(), any()) }
        assertEquals("Save path must delegate to WorkoutRepository without direct UI Health Connect sync", 0, directSyncCalls)
    }

    @Test
    @Tst("TST-UI-2829.1")
    fun testGroupedCloudSyncCard_disablesStravaRowWhenMappingUnavailableWhileKeepingHealthConnectEnabled() {
        val viewModel = createViewModel(sampleWorkout(id = 102L, stravaSportName = null, syncToHealthConnect = false))

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                EditWorkoutScreen(viewModel = viewModel, onBack = {})
            }
        }
        composeTestRule.waitForIdle()

        val stravaLabel = application.getString(R.string.stravaUpload)
        val hcLabel = application.getString(R.string.health_connect_sync_manual)

        composeTestRule.onNode(hasText(stravaLabel) and isToggleable())
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsNotEnabled()
            .assertIsOff()

        composeTestRule.onNode(hasText(hcLabel) and isToggleable())
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
    }
}
