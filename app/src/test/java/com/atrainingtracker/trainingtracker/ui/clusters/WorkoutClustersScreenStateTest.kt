/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.atrainingtracker.trainingtracker.ui.clusters

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.database.WorkoutClusterStats
import com.atrainingtracker.trainingtracker.repositories.SimpleSportTypeInfo
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist.WorkoutSummariesViewModel
import com.atrainingtracker.trainingtracker.ui.map.TrackOnMapAftermathViewModel
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Compose UI tests verifying ATT-10274 fixes across `WorkoutClusterIdentityRow`,
 * `WorkoutClusterSelectionDialog`, `EditWorkoutClusterIdentityDialog`, `WorkoutClustersScreen`,
 * and `WorkoutClusterHeatmapScreen` (`REQ-STB-057`, `TST-STB-057.2`, `.4`, `.5`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class WorkoutClustersScreenStateTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        TrainingApplication.setUnitForTesting(com.atrainingtracker.trainingtracker.MyUnits.METRIC)
    }

    @After
    fun tearDown() {
        SportTypesRepository.resetForTesting(null)
        unmockkAll()
    }

    private fun sampleCluster(
        id: Long,
        name: String,
        sportId: Long = 1L,
        bSportType: BSportType = BSportType.BIKE,
        hitCount: Int = 5
    ) = WorkoutCluster(
        id = id,
        name = name,
        probableSportId = sportId,
        startLat = 48.10,
        startLng = 11.50,
        endLat = 48.12,
        endLng = 11.52,
        maxDispLat = 48.15,
        maxDispLng = 11.55,
        refDistance = 15_000.0,
        hitCount = hitCount,
        bSportType = bSportType
    )

    @Tst("TST-STB-057.2")
    @Test
    fun workoutClusterIdentityRow_frame0EmptyMetadata_fallsBackWithoutSyncDbCall() {
        val cluster = sampleCluster(id = 1L, name = "Isar Loop", bSportType = BSportType.RUN)
        val vm = mockk<WorkoutClustersViewModel>(relaxed = true).apply {
            every { sportMetadataById } returns MutableStateFlow(emptyMap())
        }

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                WorkoutClusterIdentityRow(cluster = cluster, viewModel = vm)
            }
        }

        composeTestRule.onNodeWithText("Isar Loop").assertIsDisplayed()
        verify(exactly = 0) { vm.getBSportType(any()) }
        verify(exactly = 0) { vm.getSportName(any()) }
    }

    @Tst("TST-STB-057.2")
    @Test
    fun workoutClusterSelectionDialog_rendersAsyncLoadingStateThenCandidates() {
        var loading by mutableStateOf(true)
        var candidates by mutableStateOf<List<Pair<WorkoutCluster, Double>>>(emptyList())
        val candidate = sampleCluster(id = 42L, name = "Starnberg Loop", hitCount = 8)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                WorkoutClusterSelectionDialog(
                    title = context.getString(R.string.cluster_menu_merge),
                    candidates = candidates,
                    isLoadingCandidates = loading,
                    onSelect = {},
                    onDismiss = {},
                    sportNameResolver = { "Road Bike" },
                    bSportTypeResolver = { BSportType.BIKE }
                )
            }
        }

        composeTestRule.onNodeWithText("Starnberg Loop").assertDoesNotExist()

        candidates = listOf(candidate to 0.42)
        loading = false
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Starnberg Loop").assertIsDisplayed()
        composeTestRule.onNodeWithText("Road Bike").assertIsDisplayed()
    }

    @Tst("TST-STB-057.5")
    @Test
    fun editWorkoutClusterIdentityDialog_rekeysStateWhenClusterChanges() {
        val mockSportRepo = mockk<SportTypesRepository>(relaxed = true)
        every { mockSportRepo.sportTypesList } returns listOf(
            SimpleSportTypeInfo(1L, "Road Bike", BSportType.BIKE),
            SimpleSportTypeInfo(2L, "Trail Run", BSportType.RUN)
        )
        SportTypesRepository.resetForTesting(mockSportRepo)

        var activeCluster by mutableStateOf(
            sampleCluster(id = 10L, name = "Alpha Bike", sportId = 1L, bSportType = BSportType.BIKE)
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                EditWorkoutClusterIdentityDialog(
                    cluster = activeCluster,
                    onConfirm = { _, _, _ -> },
                    onDismiss = {}
                )
            }
        }

        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule.onAllNodesWithText("Road Bike").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("Alpha Bike").assertIsDisplayed()
        composeTestRule.onNodeWithText("Road Bike").assertIsDisplayed()

        // Switch active cluster -> keyed state must reset name and hydrate new sport
        activeCluster = sampleCluster(id = 20L, name = "Beta Run", sportId = 2L, bSportType = BSportType.RUN)
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule.onAllNodesWithText("Trail Run").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("Beta Run").assertIsDisplayed()
        composeTestRule.onNodeWithText("Trail Run").assertIsDisplayed()
    }

    @Tst("TST-STB-057.5")
    @Test
    fun workoutClustersScreen_rekeysTargetClusterIdWhenInitialClusterIdChanges() {
        val clustersVm = mockk<WorkoutClustersViewModel>(relaxed = true).apply {
            every { selectedCluster } returns MutableStateFlow(null)
            every { allClusters } returns MutableStateFlow(emptyList())
            every { clusterWorkouts } returns MutableStateFlow(emptyList())
            every { unclusteredWorkouts } returns MutableStateFlow(emptyList())
            every { sportMetadataById } returns MutableStateFlow(emptyMap())
            every { linkedEquipmentBySport } returns MutableStateFlow(emptyMap())
            every { availableEquipment } returns MutableStateFlow(emptyList())
            every { clusterLocationNames } returns MutableStateFlow(emptyMap())
            every { clusterStats } returns MutableStateFlow(emptyMap())
            every { filterCriteria } returns MutableStateFlow(ClusterFilterCriteria())
            every { sortOrder } returns MutableStateFlow(ClusterSortOrder.RECORDINGS)
            every { currentLocation } returns MutableStateFlow(null)
            every { isLocationAvailable } returns MutableStateFlow(false)
            every { knownLocations } returns MutableStateFlow(emptyList())
            every { migrationStatus } returns MutableStateFlow(null)
        }
        val summariesVm = mockk<WorkoutSummariesViewModel>(relaxed = true).apply {
            every { workouts } returns MutableStateFlow(emptyList())
        }
        val trackVm = mockk<TrackOnMapAftermathViewModel>(relaxed = true)

        var targetId by mutableStateOf<Long?>(10L)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                WorkoutClustersScreen(
                    viewModel = clustersVm,
                    summariesViewModel = summariesVm,
                    trackOnMapViewModel = trackVm,
                    initialClusterId = targetId
                )
            }
        }
        composeTestRule.waitForIdle()
        verify(exactly = 1) { clustersVm.selectClusterById(10L) }

        targetId = 20L
        composeTestRule.waitForIdle()
        verify(exactly = 1) { clustersVm.selectClusterById(20L) }
    }

    @Tst("TST-STB-057.4")
    @Test
    fun workoutClusterHeatmapScreen_tappingSplitOpensSheetAndInvokesOpenSplitPreviewOnce() {
        val cluster = sampleCluster(id = 7L, name = "Split Candidate", hitCount = 5)
        val clustersVm = mockk<WorkoutClustersViewModel>(relaxed = true).apply {
            every { linkedRoute } returns MutableStateFlow(null)
            every { peekedWorkoutDataWithTrack } returns MutableStateFlow(null)
            every { mapState } returns MutableStateFlow(ClusterMapState())
            every { enabledMarkerTypes } returns MutableStateFlow(ClusterMarkerType.entries.toSet())
            every { isSplitPreviewActive } returns MutableStateFlow(false)
            every { splitVariantPaths } returns MutableStateFlow(emptyList())
            every { splitCorridorThreshold } returns MutableStateFlow(500.0)
            every { detectedVariants } returns MutableStateFlow(emptyList())
            every { sportMetadataById } returns MutableStateFlow(
                mapOf(1L to ClusterSportMetadata("Road Bike", BSportType.BIKE, emptyList()))
            )
            every { clusterStats } returns MutableStateFlow(mapOf(7L to WorkoutClusterStats.EMPTY))
            every { clusterWorkouts } returns MutableStateFlow(emptyList())
        }

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                WorkoutClusterHeatmapScreen(
                    cluster = cluster,
                    viewModel = clustersVm,
                    onBack = {},
                    onHitCountClick = {}
                )
            }
        }

        composeTestRule.onNodeWithContentDescription(context.getString(R.string.cluster_split_action))
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()

        // Must invoke openSplitPreview(cluster) strictly once via WorkoutClusterSplitSheet (zero duplicate no-arg call)
        verify(exactly = 0) { clustersVm.openSplitPreview(null) }
        verify(exactly = 1) { clustersVm.openSplitPreview(cluster) }
    }
}
