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

package com.atrainingtracker.trainingtracker.ui.map

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.climbs.ClimbCategory
import com.atrainingtracker.trainingtracker.climbs.LiveClimbsRepository
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.repositories.WorkoutClusterRepository
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.KnownLocationsRepository
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.segments.SegmentsRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.clusters.ClusterMapState
import com.atrainingtracker.trainingtracker.ui.clusters.ClusterMarkerType
import com.atrainingtracker.trainingtracker.ui.clusters.WorkoutClustersViewModel
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import io.mockk.clearAllMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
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

/**
 * Behavioral unit & Robolectric Compose UI contract tests for General Map Layer Visibility
 * Controls, Dynamic Decluttering Menu ([MapScreenLayersMenuButton]), and [ClusterOnMapSheet]
 * (REQ-UI-322, TST-UI-282, ATT-2931; REQ-UI-2824.2).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class GeneralMapLayersContractTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var mockApplication: Application
    private lateinit var mockKnownLocationsRepository: KnownLocationsRepository
    private lateinit var mockBanalRepository: BANALServiceRepository
    private lateinit var mockSegmentsRepository: SegmentsRepository
    private lateinit var mockRoutesRepository: RoutesRepository
    private lateinit var mockWorkoutClusterRepository: WorkoutClusterRepository
    private lateinit var mockLiveClimbsRepo: LiveClimbsRepository
    private lateinit var mockPrefs: SharedPreferences
    private lateinit var mockEditor: SharedPreferences.Editor

    @Before
    fun setUp() {
        mockApplication = mockk(relaxed = true)
        mockKnownLocationsRepository = mockk(relaxed = true)
        mockBanalRepository = mockk(relaxed = true)
        mockSegmentsRepository = mockk(relaxed = true)
        mockRoutesRepository = mockk(relaxed = true)
        mockWorkoutClusterRepository = mockk(relaxed = true)
        mockLiveClimbsRepo = mockk(relaxed = true)
        mockPrefs = mockk(relaxed = true)
        mockEditor = mockk(relaxed = true)

        every { mockKnownLocationsRepository.locationsFlow } returns MutableStateFlow(emptyList())
        every { mockBanalRepository.bSportType } returns MutableStateFlow(BSportType.UNKNOWN)
        every { mockBanalRepository.currentTrack } returns MutableStateFlow(emptyList())
        every { mockBanalRepository.currentLocation } returns MutableStateFlow(null)
        every { mockSegmentsRepository.allSegmentsWithPath } returns MutableStateFlow(emptyList())
        every { mockRoutesRepository.allRoutes } returns MutableStateFlow(emptyList())
        every { mockRoutesRepository.activeNavigatedRouteId } returns MutableStateFlow(null)
        every { mockWorkoutClusterRepository.allClusters } returns MutableStateFlow(emptyList())
        every { mockWorkoutClusterRepository.clusterStats } returns MutableStateFlow(emptyMap())
        every { mockLiveClimbsRepo.allStoredClimbs } returns MutableStateFlow(emptyList())

        every { mockPrefs.edit() } returns mockEditor
        every { mockEditor.putStringSet(any(), any()) } returns mockEditor
    }

    @After
    fun tearDown() {
        clearAllMocks()
    }

    private fun runWithTestMain(block: suspend TestScope.() -> Unit) = runTest(testDispatcher) {
        Dispatchers.setMain(testDispatcher)
        try {
            block()
        } finally {
            Dispatchers.resetMain()
        }
    }

    private fun createViewModel(prefs: SharedPreferences? = mockPrefs): MapFragmentWithTrackViewModel {
        return MapFragmentWithTrackViewModel(
            application = mockApplication,
            knownLocationsRepository = mockKnownLocationsRepository,
            banalRepo = mockBanalRepository,
            segmentsRepo = mockSegmentsRepository,
            routesRepo = mockRoutesRepository,
            workoutClusterRepo = mockWorkoutClusterRepository,
            liveClimbsRepo = mockLiveClimbsRepo,
            prefs = prefs,
            defaultDispatcher = testDispatcher
        )
    }

    @Test
    @Tst("TST-UI-2824.2")
    fun testGeneralMapLayer_enumEntries() {
        val entries = GeneralMapLayer.entries
        assertEquals("GeneralMapLayer must have exactly 6 entries", 6, entries.size)
        assertTrue(entries.contains(GeneralMapLayer.ROUTES))
        assertTrue(entries.contains(GeneralMapLayer.SEGMENTS))
        assertTrue(entries.contains(GeneralMapLayer.KNOWN_LOCATIONS))
        assertTrue(entries.contains(GeneralMapLayer.TRACK))
        assertTrue(entries.contains(GeneralMapLayer.CLUSTERS))
        assertTrue(entries.contains(GeneralMapLayer.CLIMBS))
    }

    @Test
    @Tst("TST-UI-2824.2")
    fun testGeneralMapLayer_defaultEnabledEntries() {
        val defaults = GeneralMapLayer.DEFAULT_ENABLED
        assertEquals("DEFAULT_ENABLED must have exactly 4 entries", 4, defaults.size)
        assertTrue(defaults.contains(GeneralMapLayer.ROUTES))
        assertTrue(defaults.contains(GeneralMapLayer.SEGMENTS))
        assertTrue(defaults.contains(GeneralMapLayer.KNOWN_LOCATIONS))
        assertTrue(defaults.contains(GeneralMapLayer.TRACK))
        assertFalse("DEFAULT_ENABLED must strictly exclude CLUSTERS", defaults.contains(GeneralMapLayer.CLUSTERS))
        assertFalse("DEFAULT_ENABLED must strictly exclude CLIMBS", defaults.contains(GeneralMapLayer.CLIMBS))
    }

    @Test
    @Tst("TST-UI-2824.2")
    fun testDefaultEnabledLayers_excludesClustersWhenPrefsNull() = runWithTestMain {
        every { mockPrefs.getStringSet(MapFragmentWithTrackViewModel.PREF_GENERAL_MAP_ENABLED_LAYERS, null) } returns null

        val viewModel = createViewModel()
        assertEquals(GeneralMapLayer.DEFAULT_ENABLED, viewModel.enabledLayers.value)
        assertFalse(GeneralMapLayer.CLUSTERS in viewModel.enabledLayers.value)
    }

    @Test
    @Tst("TST-UI-2824.2")
    fun testToggleLayer_persistsAndUpdatesFlow() = runWithTestMain {
        every { mockPrefs.getStringSet(MapFragmentWithTrackViewModel.PREF_GENERAL_MAP_ENABLED_LAYERS, null) } returns null

        val viewModel = createViewModel()
        assertTrue(GeneralMapLayer.ROUTES in viewModel.enabledLayers.value)

        viewModel.toggleLayer(GeneralMapLayer.ROUTES)
        assertFalse(GeneralMapLayer.ROUTES in viewModel.enabledLayers.value)
        verify {
            mockEditor.putStringSet(
                MapFragmentWithTrackViewModel.PREF_GENERAL_MAP_ENABLED_LAYERS,
                match { set -> !set.contains("ROUTES") && set.contains("SEGMENTS") && set.contains("TRACK") && set.contains("KNOWN_LOCATIONS") && !set.contains("CLUSTERS") && !set.contains("CLIMBS") }
            )
            mockEditor.apply()
        }

        viewModel.toggleLayer(GeneralMapLayer.ROUTES)
        assertTrue(GeneralMapLayer.ROUTES in viewModel.enabledLayers.value)
        verify {
            mockEditor.putStringSet(
                MapFragmentWithTrackViewModel.PREF_GENERAL_MAP_ENABLED_LAYERS,
                match { set -> set.contains("ROUTES") && set.contains("SEGMENTS") && set.contains("TRACK") && set.contains("KNOWN_LOCATIONS") && !set.contains("CLUSTERS") && !set.contains("CLIMBS") }
            )
            mockEditor.apply()
        }
    }

    @Test
    @Tst("TST-UI-2824.2")
    fun testToggleClusterLayer_persistsAndUpdatesFlow() = runWithTestMain {
        every { mockPrefs.getStringSet(MapFragmentWithTrackViewModel.PREF_GENERAL_MAP_ENABLED_LAYERS, null) } returns null

        val viewModel = createViewModel()
        assertFalse(GeneralMapLayer.CLUSTERS in viewModel.enabledLayers.value)

        viewModel.toggleLayer(GeneralMapLayer.CLUSTERS)
        assertTrue(GeneralMapLayer.CLUSTERS in viewModel.enabledLayers.value)
        verify {
            mockEditor.putStringSet(
                MapFragmentWithTrackViewModel.PREF_GENERAL_MAP_ENABLED_LAYERS,
                match { set -> set.contains("CLUSTERS") && set.contains("ROUTES") && set.contains("SEGMENTS") && set.contains("TRACK") && set.contains("KNOWN_LOCATIONS") && !set.contains("CLIMBS") }
            )
            mockEditor.apply()
        }

        viewModel.toggleLayer(GeneralMapLayer.CLUSTERS)
        assertFalse(GeneralMapLayer.CLUSTERS in viewModel.enabledLayers.value)
        verify {
            mockEditor.putStringSet(
                MapFragmentWithTrackViewModel.PREF_GENERAL_MAP_ENABLED_LAYERS,
                match { set -> !set.contains("CLUSTERS") && set.contains("ROUTES") && set.contains("SEGMENTS") && set.contains("TRACK") && set.contains("KNOWN_LOCATIONS") && !set.contains("CLIMBS") }
            )
            mockEditor.apply()
        }
    }

    @Test
    @Tst("TST-UI-2824.2")
    fun testToggleClimbsLayer_persistsAndUpdatesFlow() = runWithTestMain {
        every { mockPrefs.getStringSet(MapFragmentWithTrackViewModel.PREF_GENERAL_MAP_ENABLED_LAYERS, null) } returns null

        val viewModel = createViewModel()
        assertFalse(GeneralMapLayer.CLIMBS in viewModel.enabledLayers.value)

        viewModel.toggleLayer(GeneralMapLayer.CLIMBS)
        assertTrue(GeneralMapLayer.CLIMBS in viewModel.enabledLayers.value)
        verify {
            mockEditor.putStringSet(
                MapFragmentWithTrackViewModel.PREF_GENERAL_MAP_ENABLED_LAYERS,
                match { set -> set.contains("CLIMBS") && set.contains("ROUTES") && set.contains("SEGMENTS") && set.contains("TRACK") && set.contains("KNOWN_LOCATIONS") && !set.contains("CLUSTERS") }
            )
            mockEditor.apply()
        }

        viewModel.toggleLayer(GeneralMapLayer.CLIMBS)
        assertFalse(GeneralMapLayer.CLIMBS in viewModel.enabledLayers.value)
        verify {
            mockEditor.putStringSet(
                MapFragmentWithTrackViewModel.PREF_GENERAL_MAP_ENABLED_LAYERS,
                match { set -> !set.contains("CLIMBS") && set.contains("ROUTES") && set.contains("SEGMENTS") && set.contains("TRACK") && set.contains("KNOWN_LOCATIONS") && !set.contains("CLUSTERS") }
            )
            mockEditor.apply()
        }
    }

    @Test
    @Tst("TST-UI-2824.2")
    fun testMapClustersFlow_gatedByClusterLayer() = runWithTestMain {
        val testCluster = WorkoutCluster(
            id = 42L,
            name = "Morning Ridge",
            probableSportId = 1L,
            startLat = 48.0,
            startLng = 9.0,
            endLat = 48.1,
            endLng = 9.1,
            maxDispLat = 48.2,
            maxDispLng = 9.2,
            refDistance = 5000.0,
            hitCount = 10,
            bSportType = BSportType.BIKE,
            routePolyline = "_p~iF~ps|U_ulLnnqC_mqNvxq`@"
        )
        every { mockWorkoutClusterRepository.allClusters } returns MutableStateFlow(listOf(testCluster))
        every { mockPrefs.getStringSet(MapFragmentWithTrackViewModel.PREF_GENERAL_MAP_ENABLED_LAYERS, null) } returns null

        val viewModel = createViewModel()
        backgroundScope.launch(kotlinx.coroutines.test.UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect()
        }
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(emptyList<MapCluster>(), viewModel.uiState.value.clusters)

        viewModel.toggleLayer(GeneralMapLayer.CLUSTERS)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(1, viewModel.uiState.value.clusters.size)
        assertEquals("Morning Ridge", viewModel.uiState.value.clusters.first().name)
    }

    @Test
    @Tst("TST-UI-2824.2")
    fun testMapClimbsFlow_gatedByClimbLayer() = runWithTestMain {
        val testClimb = Climb(
            id = 7L,
            name = "Alpe d'Huez Test",
            startLat = 45.0,
            startLng = 6.0,
            endLat = 45.1,
            endLng = 6.1,
            distanceMeters = 13800.0,
            elevationGainMeters = 1060.0,
            avgGradePercent = 8.1,
            maxGradePercent = 11.5,
            category = ClimbCategory.CAT_1
        )
        every { mockLiveClimbsRepo.allStoredClimbs } returns MutableStateFlow(listOf(testClimb))
        every { mockPrefs.getStringSet(MapFragmentWithTrackViewModel.PREF_GENERAL_MAP_ENABLED_LAYERS, null) } returns null

        val viewModel = createViewModel()
        backgroundScope.launch(kotlinx.coroutines.test.UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect()
        }
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(emptyList<Climb>(), viewModel.uiState.value.climbs)

        viewModel.toggleLayer(GeneralMapLayer.CLIMBS)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(1, viewModel.uiState.value.climbs.size)
        assertEquals("Alpe d'Huez Test", viewModel.uiState.value.climbs.first().name)
    }

    @Test
    @Tst("TST-UI-2824.2")
    fun testLoadEnabledLayers_fromExistingPreferences() = runWithTestMain {
        every {
            mockPrefs.getStringSet(MapFragmentWithTrackViewModel.PREF_GENERAL_MAP_ENABLED_LAYERS, null)
        } returns setOf("ROUTES", "TRACK")

        val viewModel = createViewModel()
        assertEquals(setOf(GeneralMapLayer.ROUTES, GeneralMapLayer.TRACK), viewModel.enabledLayers.value)
    }

    @Test
    @Tst("TST-UI-2824.2")
    fun testLoadEnabledLayers_ignoresUnknownEntries() = runWithTestMain {
        every {
            mockPrefs.getStringSet(MapFragmentWithTrackViewModel.PREF_GENERAL_MAP_ENABLED_LAYERS, null)
        } returns setOf("ROUTES", "UNKNOWN_FUTURE_LAYER")

        val viewModel = createViewModel()
        assertEquals(setOf(GeneralMapLayer.ROUTES), viewModel.enabledLayers.value)
    }

    @Test
    @Tst("TST-UI-2824.2")
    fun testMapScreenLayersMenuButton_rendersAllLayerTogglesAndDispatchesClicks() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val layersCd = context.getString(R.string.map_layers)
        val toggled = mutableListOf<GeneralMapLayer>()

        composeRule.setContent {
            ATrainingTrackerTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    MapScreenLayersMenuButton(
                        enabledLayers = GeneralMapLayer.DEFAULT_ENABLED,
                        resolvedRenderTheme = null,
                        onSelectRenderTheme = {},
                        onToggleLayer = { toggled.add(it) },
                        onOpenOfflineMaps = null
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription(layersCd).assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(context.getString(R.string.map_layer_clusters)).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(GeneralMapLayer.CLUSTERS), toggled)
    }

    @Test
    @Tst("TST-UI-2824.2")
    fun testClusterOnMapSheet_rendersIdentityAndMetadataViaMapDetailLayout() {
        val mapCluster = MapCluster(
            id = 42L,
            name = "Morning Ridge",
            latLngs = listOf(LatLng(48.0, 9.0), LatLng(48.1, 9.1)),
            refDistance = 5000.0,
            hitCount = 10,
            bSportType = BSportType.BIKE
        )
        val rawCluster = WorkoutCluster(
            id = 42L,
            name = "Morning Ridge",
            probableSportId = 1L,
            startLat = 48.0,
            startLng = 9.0,
            endLat = 48.1,
            endLng = 9.1,
            maxDispLat = 48.05,
            maxDispLng = 9.05,
            refDistance = 5000.0,
            hitCount = 10,
            bSportType = BSportType.BIKE
        )
        val clustersVm = mockk<WorkoutClustersViewModel>(relaxed = true)
        every { clustersVm.linkedRoute } returns MutableStateFlow(null)
        every { clustersVm.mapState } returns MutableStateFlow(ClusterMapState())
        every { clustersVm.enabledMarkerTypes } returns MutableStateFlow(ClusterMarkerType.entries.toSet())
        every { clustersVm.sportMetadataById } returns MutableStateFlow(emptyMap())
        every { clustersVm.clusterLocationNames } returns MutableStateFlow(emptyMap())
        every { clustersVm.clusterStats } returns MutableStateFlow(emptyMap())

        composeRule.setContent {
            ATrainingTrackerTheme {
                ClusterOnMapSheet(
                    cluster = mapCluster,
                    rawCluster = rawCluster,
                    clustersViewModel = clustersVm
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Morning Ridge").assertIsDisplayed()
        verify { clustersVm.selectCluster(rawCluster) }
    }
}
