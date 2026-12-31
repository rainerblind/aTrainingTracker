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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewModelScope
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.ActivityType
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.filters.FilteredSensorData
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.segments.LiveSegment
import com.atrainingtracker.trainingtracker.segments.LiveSegmentsRepository
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.atrainingtracker.trainingtracker.settings.ZoneDisplayOptions
import com.atrainingtracker.trainingtracker.ui.tracking.TrackingViewInfo
import com.atrainingtracker.trainingtracker.repositories.TrackingViewsRepository
import com.atrainingtracker.trainingtracker.ui.tracking.tracking.TrackingViewModel
import com.google.android.gms.maps.CameraUpdate
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.maps.android.compose.CameraPositionState
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.spyk
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral unit and Robolectric Compose tests for Map tab camera persistence across
 * [CleanupMapView] teardowns (`REQ-STB-032`, `TST-STB-032.1`–`TST-STB-032.4`, `ATT-9907`).
 */
// Linked test specs: TST-STB-032, TST-STB-032.1, TST-STB-032.2, TST-STB-032.3, TST-STB-032.4
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MapCameraPersistenceTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val createdViewModels = mutableListOf<TrackingViewModel>()

    @After
    fun tearDown() {
        createdViewModels.forEach { it.viewModelScope.cancel() }
        createdViewModels.clear()
        SettingsDataStore.setInstanceForTesting(null)
        unmockkAll()
    }

    // Linked test specs: TST-STB-032.1
    @Test
    fun isPersistableCameraPosition_rejectsInvalidAndAcceptsValidCameras() {
        assertFalse(isPersistableCameraPosition(null))
        assertFalse(isPersistableCameraPosition(CameraPosition.fromLatLngZoom(LatLng(0.0, 0.0), 0f)))
        assertFalse(isPersistableCameraPosition(CameraPosition.fromLatLngZoom(LatLng(0.0, 0.0), 16f)))
        assertFalse(isPersistableCameraPosition(CameraPosition.fromLatLngZoom(LatLng(48.137, 11.576), 0f)))
        assertFalse(
            isPersistableCameraPosition(
                CameraPosition(LatLng(48.137, 11.576), Float.NaN, 0f, 0f)
            )
        )
        assertFalse(
            isPersistableCameraPosition(
                CameraPosition(LatLng(48.137, 11.576), 18f, 0f, Float.POSITIVE_INFINITY)
            )
        )

        val valid = CameraPosition.Builder()
            .target(LatLng(48.137154, 11.576124))
            .zoom(18.5f)
            .tilt(70f)
            .bearing(142f)
            .build()
        assertTrue(isPersistableCameraPosition(valid))
    }

    // Linked test specs: TST-STB-032.1
    @Test
    fun resolveInitialCameraPosition_restoresSavedCameraStationaryAndMoved() {
        val munich = LatLng(48.137154, 11.576124)
        val movedPos = LatLng(48.145, 11.582)
        val manualPos = CameraPosition.Builder()
            .target(LatLng(48.150, 11.600)).zoom(15.5f).tilt(0f).bearing(25f).build()
        val saved = SavedMapCameraState(
            cameraPosition = manualPos,
            lastFollowMeLocation = munich,
            lastFollowMeBearing = 90f,
            lastFollowMeSpeed = 0f
        )

        val restoredStationary = resolveInitialCameraPosition(
            zoomFocus = MapZoomFocus.FOLLOW_ME,
            initialBounds = null,
            initialLocation = munich,
            currentLocation = munich,
            userBearing = 90f,
            userSpeed = 0f,
            savedCameraState = saved
        )
        assertEquals(manualPos, restoredStationary)
        assertEquals(manualPos, createInitialGoogleMapOptions(restoredStationary).camera)

        val restoredMoved = resolveInitialCameraPosition(
            zoomFocus = MapZoomFocus.FOLLOW_ME,
            initialBounds = null,
            initialLocation = munich,
            currentLocation = movedPos,
            userBearing = 180f,
            userSpeed = 7.5f,
            savedCameraState = saved
        )
        assertNotNull(restoredMoved)
        assertEquals(movedPos, restoredMoved!!.target)
        assertEquals(15.5f, restoredMoved.zoom, 0.001f)
        assertEquals(0f, restoredMoved.tilt, 0.001f)
        assertEquals(180f, restoredMoved.bearing, 0.001f)
    }

    // Linked test specs: TST-STB-032.1
    @Test
    fun resolveInitialCameraPosition_seedsFreshFollowMeAndPreservesExplicitBounds() {
        val munich = LatLng(48.137154, 11.576124)
        val freshFollowMe = resolveInitialCameraPosition(
            zoomFocus = MapZoomFocus.FOLLOW_ME,
            initialBounds = null,
            initialLocation = munich,
            currentLocation = munich,
            userBearing = -15f,
            userSpeed = 0f,
            savedCameraState = null
        )
        assertNotNull(freshFollowMe)
        assertEquals(munich, freshFollowMe!!.target)
        assertEquals(TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_INITIAL_ZOOM, freshFollowMe.zoom, 0.001f)
        assertEquals(TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_TILT_ANGLE, freshFollowMe.tilt, 0.001f)
        assertEquals(345f, freshFollowMe.bearing, 0.001f)

        val freshNoGps = resolveInitialCameraPosition(
            zoomFocus = MapZoomFocus.FOLLOW_ME,
            initialBounds = null,
            initialLocation = munich,
            currentLocation = null,
            savedCameraState = null
        )
        assertEquals(MapInitialLocationResolver.DEFAULT_INITIAL_ZOOM, freshNoGps!!.zoom, 0.001f)

        val bounds = LatLngBounds(LatLng(48.1, 11.5), LatLng(48.2, 11.6))
        assertNull(
            resolveInitialCameraPosition(
                zoomFocus = MapZoomFocus.EXPLICIT_BOUNDS,
                initialBounds = bounds,
                initialLocation = munich,
                currentLocation = munich,
                savedCameraState = SavedMapCameraState(CameraPosition.fromLatLngZoom(munich, 16f))
            )
        )
        assertNull(createInitialGoogleMapOptions(null).camera)
    }

    private fun createMapTrackingViewModel(
        testDispatcher: kotlinx.coroutines.CoroutineDispatcher
    ): TrackingViewModel {
        val mockApp = mockk<Application>(relaxed = true)
        val mockViewsRepo = mockk<TrackingViewsRepository>(relaxed = true)
        val mockBanalRepo = mockk<BANALServiceRepository>(relaxed = true)
        val mockSegmentsRepo = mockk<LiveSegmentsRepository>(relaxed = true)
        val mockRoutesRepo = mockk<RoutesRepository>(relaxed = true)

        mockkStatic(PreferenceManager::class)
        every { PreferenceManager.getDefaultSharedPreferences(any()) } returns mockk<SharedPreferences>(relaxed = true)
        mockkStatic(ContextCompat::class)
        every { ContextCompat.getColor(any(), any()) } returns 0xFF00FF

        val mockSettings = mockk<SettingsDataStore>(relaxed = true)
        every { mockSettings.getZoneDisplayOptionsFlow(any()) } returns flowOf(ZoneDisplayOptions())
        SettingsDataStore.setInstanceForTesting(mockSettings)

        every { mockApp.applicationContext } returns mockk<Context>(relaxed = true)
        every { mockApp.getString(any()) } returns "Start"
        every { mockSegmentsRepo.liveSegments } returns MutableStateFlow(emptyList<LiveSegment>())
        every { mockBanalRepo.bSportType } returns MutableStateFlow(BSportType.BIKE)
        every { mockBanalRepo.activityType } returns MutableStateFlow(ActivityType.getDefaultActivityType())
        every { mockBanalRepo.currentTrack } returns MutableStateFlow(emptyList<LatLng>())
        every { mockBanalRepo.currentSpeed } returns MutableStateFlow<Double?>(0.0)
        every { mockBanalRepo.currentBearing } returns MutableStateFlow<Double?>(0.0)
        every { mockBanalRepo.allFilteredSensorData } returns MutableStateFlow(emptyList<FilteredSensorData<*>>())
        every { mockBanalRepo.currentPathPoints } returns MutableStateFlow(emptyList<PathPoint>())
        every { mockRoutesRepo.allRoutes } returns MutableStateFlow(emptyList<RouteWithPath>())
        every { mockRoutesRepo.activeNavigatedRouteId } returns MutableStateFlow<Long?>(null)
        coEvery { mockViewsRepo.getActivityTypeForView(any()) } returns ActivityType.getDefaultActivityType()
        every { mockViewsRepo.getTrackingViewInfoFlow(any()) } returns flowOf(
            TrackingViewInfo(
                tabViewId = 7L,
                name = "Map",
                showLapButton = false,
                showMap = true,
                showLiveSegments = false,
                showElevationProfile = false
            )
        )
        every { mockViewsRepo.getSensorFieldConfigsForView(any()) } returns flowOf(emptyList())

        return TrackingViewModel(
            application = mockApp,
            trackingViewsRepository = mockViewsRepo,
            banalServiceRepository = mockBanalRepo,
            liveSegmentsRepository = mockSegmentsRepo,
            routesRepository = mockRoutesRepo,
            viewId = 7L,
            defaultDispatcher = testDispatcher
        ).also { createdViewModels.add(it) }
    }

    // Linked test specs: TST-STB-032.2
    @Test
    fun trackingViewModel_persistsCameraStateAcrossInactiveCyclesWithoutRecompositionOrCorruption() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        val vm = createMapTrackingViewModel(testDispatcher)
        testDispatcher.scheduler.advanceUntilIdle()

        val initialUiState = vm.uiState.value
        val initialMapState = vm.mapState.value
        val validSnapshot = SavedMapCameraState(
            cameraPosition = CameraPosition.Builder()
                .target(LatLng(48.137, 11.576)).zoom(19.2f).tilt(70f).bearing(110f).build(),
            lastFollowMeLocation = LatLng(48.137, 11.576),
            lastFollowMeBearing = 110f,
            lastFollowMeSpeed = 3.0f
        )

        vm.updateSavedMapCameraState(validSnapshot)
        assertEquals(validSnapshot, vm.savedMapCameraState)
        assertSame(initialUiState, vm.uiState.value)
        assertSame(initialMapState, vm.mapState.value)

        vm.setUiActive(false)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(validSnapshot, vm.savedMapCameraState)

        vm.updateSavedMapCameraState(
            SavedMapCameraState(cameraPosition = CameraPosition.fromLatLngZoom(LatLng(0.0, 0.0), 0f))
        )
        assertEquals(validSnapshot, vm.savedMapCameraState)

        vm.setUiActive(true)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(validSnapshot, vm.savedMapCameraState)
    }

    // Linked test specs: TST-STB-032.3
    @Test
    fun matchesFollowMeInputs_handlesBearingWraparoundAndDetectsMovement() {
        val baseLoc = LatLng(48.137154, 11.576124)
        val snapshot = SavedMapCameraState(
            cameraPosition = CameraPosition.fromLatLngZoom(baseLoc, 18f),
            lastFollowMeLocation = baseLoc,
            lastFollowMeBearing = 359.995f,
            lastFollowMeSpeed = 5.0f
        )
        assertTrue(snapshot.matchesFollowMeInputs(baseLoc, 0.002f, 5.0f))
        assertFalse(snapshot.matchesFollowMeInputs(LatLng(48.138, 11.576124), 0.002f, 5.0f))
        assertFalse(snapshot.matchesFollowMeInputs(baseLoc, 45f, 5.0f))
        assertFalse(snapshot.matchesFollowMeInputs(baseLoc, 0.002f, 8.0f))
        assertFalse(snapshot.matchesFollowMeInputs(null, 0f, 0f))
        assertFalse(
            SavedMapCameraState(cameraPosition = CameraPosition.fromLatLngZoom(baseLoc, 18f))
                .matchesFollowMeInputs(baseLoc, 0f, 0f)
        )
    }

    // Linked test specs: TST-STB-032.3
    @Test
    fun followMeController_skipsRedundantAnimationWhenRestoredInputsMatchAndAnimatesOnNextTick() {
        mockkStatic(CameraUpdateFactory::class)
        val mockUpdate = mockk<CameraUpdate>(relaxed = true)
        every { CameraUpdateFactory.newCameraPosition(any()) } returns mockUpdate

        val loc = LatLng(48.137, 11.576)
        val restored = SavedMapCameraState(
            cameraPosition = CameraPosition.Builder().target(loc).zoom(16f).tilt(0f).bearing(45f).build(),
            lastFollowMeLocation = loc,
            lastFollowMeBearing = 45f,
            lastFollowMeSpeed = 0f
        )
        val cameraState = spyk(CameraPositionState(position = restored.cameraPosition))
        every { cameraState.move(any()) } returns Unit
        coEvery { cameraState.animate(any(), any()) } returns Unit

        val currentLocState = mutableStateOf<LatLng?>(loc)
        val bearingState = mutableFloatStateOf(45f)
        val speedState = mutableFloatStateOf(0f)

        composeRule.setContent {
            followMeController(
                zoomFocus = MapZoomFocus.FOLLOW_ME,
                bearing = bearingState.floatValue,
                speed = speedState.floatValue,
                currentLocation = currentLocState.value,
                cameraPositionState = cameraState,
                restoredCameraState = restored
            )
        }
        composeRule.waitForIdle()

        // Restored snapshot matches live stationary inputs -> zero camera moves/animations!
        verify(exactly = 0) { cameraState.move(any()) }
        coVerify(exactly = 0) { cameraState.animate(any(), any()) }

        // Next live GPS fix arrives -> smoothly animates (400 ms)
        composeRule.runOnIdle {
            currentLocState.value = LatLng(48.138, 11.577)
        }
        composeRule.waitForIdle()
        verify(exactly = 0) { cameraState.move(any()) }
        coVerify(atLeast = 1) { cameraState.animate(any(), 400) }
    }

    // Linked test specs: TST-STB-032.3
    @Test
    fun followMeController_snapsWithMoveOnFirstLiveSyncThenAnimatesSubsequentTicks() {
        mockkStatic(CameraUpdateFactory::class)
        val mockUpdate = mockk<CameraUpdate>(relaxed = true)
        every { CameraUpdateFactory.newCameraPosition(any()) } returns mockUpdate

        val startLoc = LatLng(48.137, 11.576)
        val cameraState = spyk(
            CameraPositionState(position = CameraPosition.fromLatLngZoom(startLoc, 20f))
        )
        every { cameraState.move(any()) } returns Unit
        coEvery { cameraState.animate(any(), any()) } returns Unit

        val currentLocState = mutableStateOf<LatLng?>(startLoc)

        composeRule.setContent {
            followMeController(
                zoomFocus = MapZoomFocus.FOLLOW_ME,
                bearing = 0f,
                speed = 0f,
                currentLocation = currentLocState.value,
                cameraPositionState = cameraState,
                restoredCameraState = null
            )
        }
        composeRule.waitForIdle()

        // First Follow-Me sync uses instantaneous move() — zero zoom-in animation!
        verify(exactly = 1) { cameraState.move(any()) }
        coVerify(exactly = 0) { cameraState.animate(any(), any()) }

        // Subsequent 1-Hz GPS tick smoothly animates
        composeRule.runOnIdle {
            currentLocState.value = LatLng(48.1375, 11.5765)
        }
        composeRule.waitForIdle()
        verify(exactly = 1) { cameraState.move(any()) }
        coVerify(atLeast = 1) { cameraState.animate(any(), 400) }
    }

    // Linked test specs: TST-STB-032.4
    @Test
    fun mapBoundsController_skipsInitialAutoFitWhenCameraPositionWasRestored() {
        mockkStatic(CameraUpdateFactory::class)
        val mockUpdate = mockk<CameraUpdate>(relaxed = true)
        every { CameraUpdateFactory.newLatLngZoom(any(), any()) } returns mockUpdate

        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val loc = LatLng(48.137, 11.576)
        val restoredPos = CameraPosition.fromLatLngZoom(loc, 17.5f)
        val cameraState = spyk(CameraPositionState(position = restoredPos))
        every { cameraState.move(any()) } returns Unit

        composeRule.setContent {
            MapBoundsController(
                tracks = emptyList(),
                markers = emptyList(),
                segments = emptyList(),
                routes = emptyList(),
                zoomFocus = MapZoomFocus.TRACK_AND_MARKERS,
                initialBounds = null,
                currentLocation = loc,
                cameraPositionState = cameraState,
                isMapLoaded = true,
                context = ctx,
                initialLocation = loc,
                skipInitialAutoFit = true
            )
        }
        composeRule.waitForIdle()

        verify(exactly = 0) { cameraState.move(any()) }
    }
}
