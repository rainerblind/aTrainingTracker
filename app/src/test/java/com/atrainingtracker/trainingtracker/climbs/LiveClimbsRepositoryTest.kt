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

package com.atrainingtracker.trainingtracker.climbs

import android.content.Context
import android.location.Location
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.database.ClimbsDatabaseManager
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.SphericalUtil
import io.mockk.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import kotlin.math.*

/**
 * Unit tests verifying real-time tracking, state transitions, and climb telemetry
 * in [LiveClimbsRepository] (REQ-MAP-027, TST-MAP-029 Group 3).
 */
@OptIn(ExperimentalCoroutinesApi::class)
// Linked test specs: TST-MAP-069, TST-NAV-056
class LiveClimbsRepositoryTest {

    private lateinit var mockContext: Context
    private lateinit var mockBanalRepo: BANALServiceRepository
    private lateinit var mockRoutesRepo: RoutesRepository
    private lateinit var mockClimbsDb: ClimbsDatabaseManager

    private val currentLocationFlow = MutableStateFlow<LatLng?>(null)
    private val currentBearingFlow = MutableStateFlow<Double?>(0.0)
    private val activeNavigatedRouteIdFlow = MutableStateFlow<Long?>(null)

    private val testDispatcher = UnconfinedTestDispatcher()
    private val testScope = TestScope(testDispatcher)

    private lateinit var repository: LiveClimbsRepository

    private val sampleClimb = Climb(
        id = 1L,
        name = "Test Alp",
        routeId = 100L,
        startLat = 47.0,
        startLng = 10.0,
        endLat = 47.01,
        endLng = 10.0,
        distanceMeters = 1000.0,
        elevationGainMeters = 100.0,
        avgGradePercent = 10.0,
        maxGradePercent = 12.0,
        category = ClimbCategory.CAT_4,
        pathPoints = listOf(
            PathPoint(distance = 0.0, latLng = LatLng(47.0, 10.0), altitude = 500.0),
            PathPoint(distance = 500.0, latLng = LatLng(47.005, 10.0), altitude = 550.0),
            PathPoint(distance = 1000.0, latLng = LatLng(47.01, 10.0), altitude = 600.0)
        )
    )

    @Before
    fun setUp() {
        mockContext = mockk(relaxed = true)
        mockBanalRepo = mockk(relaxed = true)
        mockRoutesRepo = mockk(relaxed = true)
        mockClimbsDb = mockk(relaxed = true)

        every { mockBanalRepo.currentLocation } returns currentLocationFlow
        every { mockBanalRepo.currentBearing } returns currentBearingFlow
        every { mockRoutesRepo.activeNavigatedRouteId } returns activeNavigatedRouteIdFlow

        mockkStatic(Location::class)
        every { Location.distanceBetween(any(), any(), any(), any(), any()) } answers {
            val startLat = arg<Double>(0)
            val startLng = arg<Double>(1)
            val endLat = arg<Double>(2)
            val endLng = arg<Double>(3)
            val results = arg<FloatArray>(4)
            // Equirectangular approximation for testing
            val latDiff = (endLat - startLat) * 111139.0
            val lngDiff = (endLng - startLng) * 111139.0 * cos(Math.toRadians(startLat))
            results[0] = sqrt(latDiff * latDiff + lngDiff * lngDiff).toFloat()
        }

        mockkStatic(SphericalUtil::class)
        every { SphericalUtil.computeHeading(any(), any()) } returns 0.0 // North heading

        coEvery { mockClimbsDb.getAllClimbsOverview(any()) } returns listOf(sampleClimb)
        coEvery { mockClimbsDb.getClimbsForRoute(any()) } returns listOf(sampleClimb)

        val mockTuningDataStore = mockk<TuningPreferencesDataStore>(relaxed = true)
        every { mockTuningDataStore.tuningConfigFlow } returns MutableStateFlow(TuningConfig())
        coEvery { mockTuningDataStore.getTuningConfig() } returns TuningConfig()
        TuningPreferencesDataStore.setInstanceForTesting(mockTuningDataStore)
        SettingsDataStore.setInstanceForTesting(mockk(relaxed = true))

        // Instantiate repository using reflection or test constructor
        val constructor = LiveClimbsRepository::class.java.getDeclaredConstructor(
            Context::class.java,
            BANALServiceRepository::class.java,
            RoutesRepository::class.java,
            ClimbsDatabaseManager::class.java,
            kotlinx.coroutines.CoroutineScope::class.java
        )
        constructor.isAccessible = true
        repository = constructor.newInstance(
            mockContext,
            mockBanalRepo,
            mockRoutesRepo,
            mockClimbsDb,
            testScope
        )
    }

    @After
    fun tearDown() {
        repository.cancelScope()
        unmockkStatic(Location::class)
        unmockkStatic(SphericalUtil::class)
        TuningPreferencesDataStore.setInstanceForTesting(null)
        SettingsDataStore.setInstanceForTesting(null)
    }

    @Test
    fun testApproachingClimb_detectsClimbWithinThresholdAndAlignedHeading() = runTest(testDispatcher) {
        repository.refreshClimbs(null)
        assertEquals(1, repository.allClimbs.value.size)

        // Position 100 meters south of start, heading North (0 deg)
        // 1 deg lat ~ 111139m -> 100m ~ 0.0009 deg
        val athletePos = LatLng(47.0 - 0.0009, 10.0)
        repository.updateTracking(athletePos, bearing = 0.0)

        val live = repository.activeLiveClimb.value
        assertNotNull("Should detect approaching climb", live)
        assertEquals(LiveClimbStatus.APPROACHING, live!!.status)
        assertTrue("Distance to start should be ~100m", live.distanceToStart in 80.0..120.0)
    }

    @Test
    fun testApproachingClimb_ignoresWhenHeadingDivergesBeyond45Degrees() = runTest(testDispatcher) {
        repository.refreshClimbs(null)

        // Position 100 meters south of start, but heading South (180 deg)
        val athletePos = LatLng(47.0 - 0.0009, 10.0)
        repository.updateTracking(athletePos, bearing = 180.0)

        val live = repository.activeLiveClimb.value
        assertNull("Should ignore climb when heading diverges beyond 45 deg", live)
    }

    @Test
    fun testStartGate_transitionsToOnClimbWhenWithin30Meters() = runTest(testDispatcher) {
        repository.refreshClimbs(null)

        // Position 10 meters from start
        val athletePos = LatLng(47.0 - 0.00008, 10.0)
        repository.updateTracking(athletePos, bearing = 0.0)

        val live = repository.activeLiveClimb.value
        assertNotNull(live)
        assertEquals(LiveClimbStatus.ON_CLIMB, live!!.status)
        assertEquals(0.0, live.distanceToStart, 0.01)
    }

    @Test
    fun testOnClimb_calculatesProgressAndRemainingElevationCorrectly() = runTest(testDispatcher) {
        repository.refreshClimbs(null)

        // First enter climb
        repository.updateTracking(LatLng(47.0, 10.0), bearing = 0.0)
        assertEquals(LiveClimbStatus.ON_CLIMB, repository.activeLiveClimb.value?.status)

        // Move to middle point (500m along climb, altitude 550m, summit is 600m)
        repository.updateTracking(LatLng(47.005, 10.0), bearing = 0.0)

        val live = repository.activeLiveClimb.value
        assertNotNull(live)
        assertEquals(LiveClimbStatus.ON_CLIMB, live!!.status)
        assertEquals(0.5f, live.currentProgressFraction, 0.05f)
        assertEquals(500.0, live.distanceToSummit, 50.0)
        assertEquals(50.0, live.remainingElevationGain, 5.0)
    }

    @Test
    fun testSummitGate_transitionsToFinished() = runTest(testDispatcher) {
        repository.refreshClimbs(null)

        // Start climb
        repository.updateTracking(LatLng(47.0, 10.0), bearing = 0.0)
        assertEquals(LiveClimbStatus.ON_CLIMB, repository.activeLiveClimb.value?.status)

        // Reach summit (within 35m of summit: 47.01, 10.0)
        repository.updateTracking(LatLng(47.01, 10.0), bearing = 0.0)

        val live = repository.activeLiveClimb.value
        assertNotNull(live)
        assertEquals(LiveClimbStatus.FINISHED, live!!.status)
        assertEquals(0.0, live.distanceToSummit, 0.01)
        assertEquals(0.0, live.remainingElevationGain, 0.01)
        assertEquals(1.0f, live.currentProgressFraction, 0.01f)
    }

    @Test
    fun testOffRoute_clearsActiveClimbWhenRiderDeviatesBeyond100Meters() = runTest(testDispatcher) {
        repository.refreshClimbs(null)

        // Start climb
        repository.updateTracking(LatLng(47.0, 10.0), bearing = 0.0)
        assertEquals(LiveClimbStatus.ON_CLIMB, repository.activeLiveClimb.value?.status)

        // Move 500m east off-route (lng diff ~ 0.005 deg)
        val offRoutePos = LatLng(47.005, 10.008)
        repository.updateTracking(offRoutePos, bearing = 0.0)

        val live = repository.activeLiveClimb.value
        assertNull("Should clear climb when off-route beyond 100m", live)
    }

    @Test
    fun testRouteContext_providesRouteClimbIndexAndTotal() = runTest(testDispatcher) {
        activeNavigatedRouteIdFlow.value = 100L
        repository.refreshClimbs(100L)

        repository.updateTracking(LatLng(47.0, 10.0), bearing = 0.0)

        val live = repository.activeLiveClimb.value
        assertNotNull(live)
        assertEquals(1, live!!.routeIndex)
        assertEquals(1, live.totalRouteClimbs)
    }

    @Test
    fun testProcessLocation_sparsePath_interpolatesProgressAndAltitudeContinuously() = runTest(testDispatcher) {
        // REQ-MAP-047 / TST-MAP-049.1: Continuous linear projection on sparse geometry
        repository.refreshClimbs(null)

        // Enter climb at P0
        repository.updateTracking(LatLng(47.0, 10.0), bearing = 0.0)
        assertEquals(LiveClimbStatus.ON_CLIMB, repository.activeLiveClimb.value?.status)

        // 1. Move to 25% along first 500m segment (lat 47.00125, lng 10.0 -> 125m along climb)
        repository.updateTracking(LatLng(47.00125, 10.0), bearing = 0.0)
        val live25 = repository.activeLiveClimb.value
        assertNotNull(live25)
        assertEquals(LiveClimbStatus.ON_CLIMB, live25!!.status)
        assertEquals(0.125f, live25.currentProgressFraction, 0.01f)
        assertEquals(875.0, live25.distanceToSummit, 5.0)
        assertEquals(512.5, live25.climb.pathPoints.first().altitude!! + (live25.climb.pathPoints[1].altitude!! - live25.climb.pathPoints.first().altitude!!) * 0.25, 0.1)
        assertEquals(87.5, live25.remainingElevationGain, 1.0)
        assertEquals(10.0, live25.currentGradePercent, 0.1)

        // 2. Move to 50% along first 500m segment (lat 47.0025, lng 10.0 -> 250m along climb)
        repository.updateTracking(LatLng(47.0025, 10.0), bearing = 0.0)
        val live50 = repository.activeLiveClimb.value
        assertNotNull(live50)
        assertEquals(0.25f, live50!!.currentProgressFraction, 0.01f)
        assertEquals(750.0, live50.distanceToSummit, 5.0)
        assertEquals(75.0, live50.remainingElevationGain, 1.0)
        assertEquals(10.0, live50.currentGradePercent, 0.1)

        // 3. Move to 75% along first 500m segment (lat 47.00375, lng 10.0 -> 375m along climb)
        repository.updateTracking(LatLng(47.00375, 10.0), bearing = 0.0)
        val live75 = repository.activeLiveClimb.value
        assertNotNull(live75)
        assertEquals(0.375f, live75!!.currentProgressFraction, 0.01f)
        assertEquals(625.0, live75.distanceToSummit, 5.0)
        assertEquals(62.5, live75.remainingElevationGain, 1.0)
        assertEquals(10.0, live75.currentGradePercent, 0.1)
    }

    @Test
    fun testProcessLocation_midSegmentSparseTrack_preventsFalseOffRoute() = runTest(testDispatcher) {
        // REQ-MAP-047 / TST-MAP-049.2: Verify that an athlete between sparse vertices (250m from nearest vertex)
        // with 10m cross-track distance is NOT falsely dismissed as off-route.
        repository.refreshClimbs(null)

        // Enter climb at P0
        repository.updateTracking(LatLng(47.0, 10.0), bearing = 0.0)
        assertEquals(LiveClimbStatus.ON_CLIMB, repository.activeLiveClimb.value?.status)

        // Midpoint of segment 0 is lat 47.0025 (250m from P0 and 250m from P1).
        // In the legacy code, distance to nearest vertex was 250m > 100m threshold -> falsely cancelled!
        // Offset 10m East: at lat 47 deg, 1 deg lng ~ 111139 * cos(47 deg) ~ 75794m.
        // 10m ~ 0.000132 deg lng.
        val lngOffset10m = 10.0 / (111139.0 * cos(Math.toRadians(47.0)))
        val midPointWith10mOffset = LatLng(47.0025, 10.0 + lngOffset10m)

        repository.updateTracking(midPointWith10mOffset, bearing = 0.0)

        val live = repository.activeLiveClimb.value
        assertNotNull("Should NOT dismiss climb when cross-track distance is only 10m", live)
        assertEquals(LiveClimbStatus.ON_CLIMB, live!!.status)
        assertEquals(0.25f, live.currentProgressFraction, 0.02f)
    }

    @Test
    fun testProcessLocation_trueOffRoute_dismissesClimb() = runTest(testDispatcher) {
        // REQ-MAP-047 / TST-MAP-049.3: True off-route (> 100m perpendicular) dismisses climb.
        repository.refreshClimbs(null)

        repository.updateTracking(LatLng(47.0, 10.0), bearing = 0.0)
        assertEquals(LiveClimbStatus.ON_CLIMB, repository.activeLiveClimb.value?.status)

        // 120m East offset at lat 47.0025
        val lngOffset120m = 120.0 / (111139.0 * cos(Math.toRadians(47.0)))
        val offRoutePos = LatLng(47.0025, 10.0 + lngOffset120m)

        repository.updateTracking(offRoutePos, bearing = 0.0)

        val live = repository.activeLiveClimb.value
        assertNull("Should dismiss climb when cross-track distance exceeds 100m", live)
    }

    @Test
    fun testProcessLocation_singlePointPath_safeFallback() = runTest(testDispatcher) {
        // REQ-MAP-047 / TST-MAP-049.4: Safe fallback for single-point geometry
        val singlePointClimb = sampleClimb.copy(
            id = 2L,
            pathPoints = listOf(
                PathPoint(distance = 0.0, latLng = LatLng(47.0, 10.0), altitude = 500.0)
            )
        )
        coEvery { mockClimbsDb.getAllClimbsOverview(any()) } returns listOf(singlePointClimb)
        repository.refreshClimbs(null)

        // Enter climb
        repository.updateTracking(LatLng(47.0, 10.0), bearing = 0.0)

        val live = repository.activeLiveClimb.value
        assertNotNull(live)
        assertEquals(LiveClimbStatus.ON_CLIMB, live!!.status)
        assertEquals(0f, live.currentProgressFraction, 0.001f)
    }

    @Test
    fun testLiveClimb_lastSegmentIndex_propagatesAndAdvancesOnClimb() = runTest(testDispatcher) {
        repository.refreshClimbs(null)

        // 1. Enter climb at start (47.0, 10.0)
        repository.updateTracking(LatLng(47.0, 10.0), bearing = 0.0)
        val onClimb = repository.activeLiveClimb.value
        assertNotNull(onClimb)
        assertEquals(LiveClimbStatus.ON_CLIMB, onClimb!!.status)
        assertEquals("lastSegmentIndex should initialize to 0 on entering climb", 0, onClimb.lastSegmentIndex)

        // 2. Advance past midpoint to segment 1 (e.g. lat 47.006, between 47.005 and 47.01)
        repository.updateTracking(LatLng(47.006, 10.0), bearing = 0.0)
        val advanced = repository.activeLiveClimb.value
        assertNotNull(advanced)
        assertEquals(LiveClimbStatus.ON_CLIMB, advanced!!.status)
        assertEquals("lastSegmentIndex should advance to 1", 1, advanced.lastSegmentIndex)
        assertTrue(advanced.currentProgressFraction > 0.5f)
    }

    @Test
    fun testLiveClimb_summitReached_resetsLastSegmentIndexToNull() = runTest(testDispatcher) {
        repository.refreshClimbs(null)

        // Start and advance
        repository.updateTracking(LatLng(47.0, 10.0), bearing = 0.0)
        repository.updateTracking(LatLng(47.006, 10.0), bearing = 0.0)
        assertEquals(1, repository.activeLiveClimb.value?.lastSegmentIndex)

        // Reach summit at 47.01
        repository.updateTracking(LatLng(47.01, 10.0), bearing = 0.0)
        val finished = repository.activeLiveClimb.value
        assertNotNull(finished)
        assertEquals(LiveClimbStatus.FINISHED, finished!!.status)
        assertNull("lastSegmentIndex must reset to null on climb finish", finished.lastSegmentIndex)
    }

    @Test
    fun testAllStoredClimbs_emitsStoredClimbs_andUpdatesOnRefresh() = runTest(testDispatcher) {
        coEvery { mockClimbsDb.getAllClimbsOverview(any()) } returns listOf(sampleClimb)
        repository.refreshClimbs(null)

        assertEquals(listOf(sampleClimb), repository.allStoredClimbs.value)

        val climb2Path = listOf(
            PathPoint(distance = 0.0, latLng = LatLng(48.0, 11.0), altitude = 500.0),
            PathPoint(distance = 500.0, latLng = LatLng(48.005, 11.0), altitude = 550.0),
            PathPoint(distance = 1000.0, latLng = LatLng(48.01, 11.0), altitude = 600.0)
        )
        val climb2 = sampleClimb.copy(
            id = 2L,
            name = "Climb 2",
            startLat = 48.0,
            startLng = 11.0,
            endLat = 48.01,
            endLng = 11.0,
            pathPoints = climb2Path
        )
        val updatedClimbs = listOf(sampleClimb, climb2)
        coEvery { mockClimbsDb.getAllClimbsOverview(any()) } returns updatedClimbs

        repository.refreshClimbs(null)
        assertEquals(updatedClimbs, repository.allStoredClimbs.value)
    }

    @Test
    fun testAllStoredClimbs_deduplicatesOverlappingClimbsOnRefresh() = runTest(testDispatcher) {
        // REQ-CLM-011.3: LiveClimbsRepository publishes single pre-deduplicated allStoredClimbs list
        val duplicateClimb = sampleClimb.copy(
            id = 200L,
            name = "Sample Climb Duplicate",
            startLat = sampleClimb.startLat + 0.0005,
            startLng = sampleClimb.startLng + 0.0005,
            endLat = sampleClimb.endLat + 0.0005,
            endLng = sampleClimb.endLng + 0.0005
        )
        coEvery { mockClimbsDb.getAllClimbsOverview(any()) } returns listOf(sampleClimb, duplicateClimb)

        repository.refreshClimbs(null)
        assertEquals("allStoredClimbs must deduplicate overlapping climb rows on refresh", 1, repository.allStoredClimbs.value.size)
        assertEquals(sampleClimb.id, repository.allStoredClimbs.value[0].id)
    }

    @Test
    fun testApproachingClimb_rejectedWhenBearingIsNull() = runTest(testDispatcher) {
        // REQ-CLM-008.1 / TST-CLM-008.1: Stationary rider with null bearing must not trigger false APPROACHING
        repository.refreshClimbs(null)

        // Position 100 meters south of start, heading North (climb initial bearing is 0 deg)
        val athletePos = LatLng(47.0 - 0.0009, 10.0)
        repository.updateTracking(athletePos, bearing = null)

        val live = repository.activeLiveClimb.value
        assertNull("Should NOT detect approaching climb when movement bearing is null (stationary/idle)", live)
    }

    @Test
    fun testOnClimb_retainsTrackingDuringMidClimbPauseWithNullBearing() = runTest(testDispatcher) {
        // REQ-CLM-008.2 / TST-CLM-008.2: Pausing mid-climb (bearing = null) must retain ON_CLIMB and polyline projection
        repository.refreshClimbs(null)

        // Enter climb at start (bearing 0 deg)
        repository.updateTracking(LatLng(47.0, 10.0), bearing = 0.0)
        val liveStart = repository.activeLiveClimb.value
        assertNotNull(liveStart)
        assertEquals(LiveClimbStatus.ON_CLIMB, liveStart!!.status)

        // Rider stops mid-climb (bearing becomes null) at lat 47.005 (500m along climb)
        repository.updateTracking(LatLng(47.005, 10.0), bearing = null)
        val livePaused = repository.activeLiveClimb.value
        assertNotNull("Should retain active climb during stationary pause mid-climb", livePaused)
        assertEquals(LiveClimbStatus.ON_CLIMB, livePaused!!.status)
        assertEquals(0.5f, livePaused.currentProgressFraction, 0.05f)
        assertEquals(500.0, livePaused.distanceToSummit, 50.0)
    }

    @Test
    fun testRefreshClimbs_clearsActiveLiveClimbIfDeletedFromDatabase() = runTest(testDispatcher) {
        // REQ-CLM-008.3 / TST-CLM-008.3: If active climb is deleted from Climbs.db, refreshClimbs resets active climb
        coEvery { mockClimbsDb.getAllClimbsOverview(any()) } returns listOf(sampleClimb)
        repository.refreshClimbs(null)

        // Start tracking climb (sampleClimb has id = 1L)
        repository.updateTracking(LatLng(47.0, 10.0), bearing = 0.0)
        assertNotNull(repository.activeLiveClimb.value)
        assertEquals(1L, repository.activeLiveClimb.value?.climb?.id)

        // Climbs database reloaded after climb deletion (empty list or different climb)
        coEvery { mockClimbsDb.getAllClimbsOverview(any()) } returns emptyList()
        repository.refreshClimbs(null)

        assertNull("Active live climb must be cleared when no longer present in refreshed database", repository.activeLiveClimb.value)
    }

    @Test
    fun testRefreshClimbs_freeRideSharesStoredReferenceAndSkipsUnchangedCopies() = runTest(testDispatcher) {
        // TST-STB-021.2: When activeRouteId is null, allClimbs and allStoredClimbs share the same
        // pre-deduplicated List<Climb> instance, and unchanged Climb instances are not re-allocated.
        val matchingCategoryClimb = sampleClimb.copy(
            id = 10L,
            category = sampleClimb.resolveCategory(ClimbScoringFormula.FIETS)
        )
        coEvery { mockClimbsDb.getAllClimbsOverview(any()) } returns listOf(matchingCategoryClimb)

        repository.refreshClimbs(null)

        assertTrue(
            "Free-ride allClimbs and allStoredClimbs must share the same List instance",
            repository.allClimbs.value === repository.allStoredClimbs.value
        )
        assertTrue(
            "Unchanged Climb category must retain the original Climb instance without .copy()",
            repository.allStoredClimbs.value.single() === matchingCategoryClimb
        )

        // applyFormula must likewise preserve shared reference when free-riding
        repository.applyFormula(ClimbScoringFormula.STRAVA_GARMIN)
        assertTrue(
            "applyFormula must keep free-ride allClimbs and allStoredClimbs sharing one List reference",
            repository.allClimbs.value === repository.allStoredClimbs.value
        )
    }

    @Test
    fun testRefreshClimbs_serializesConcurrentCallsWithMutex() = runTest(testDispatcher) {
        // TST-STB-021.2: Overlapping refreshClimbs invocations must not execute DB loads concurrently.
        val inFlight = java.util.concurrent.atomic.AtomicInteger(0)
        val maxConcurrent = java.util.concurrent.atomic.AtomicInteger(0)

        coEvery { mockClimbsDb.getAllClimbsOverview(any()) } coAnswers {
            val current = inFlight.incrementAndGet()
            maxConcurrent.updateAndGet { prev -> maxOf(prev, current) }
            kotlinx.coroutines.yield()
            inFlight.decrementAndGet()
            listOf(sampleClimb)
        }

        coroutineScope {
            val job1 = launch { repository.refreshClimbs(null) }
            val job2 = launch { repository.refreshClimbs(null) }
            job1.join()
            job2.join()
        }

        assertEquals(
            "refreshClimbs calls must be serialized cleanly via Mutex",
            1,
            maxConcurrent.get()
        )
    }

    @Test
    @Tst("TST-CLM-012.3")
    fun evaluateClimbProgress_zeroNegativeAndNaNDistance_returnsFiniteProgressAndNonNegativeRemaining() = runTest(testDispatcher) {
        for (badDistance in listOf(0.0, -25.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            // 1. Empty path fallback
            val emptyPathClimb = sampleClimb.copy(
                id = 100L,
                distanceMeters = badDistance,
                elevationGainMeters = Double.NaN,
                avgGradePercent = Double.NaN,
                pathPoints = emptyList()
            )
            coEvery { mockClimbsDb.getAllClimbsOverview(any()) } returns listOf(emptyPathClimb)
            repository.refreshClimbs(null)

            repository.updateTracking(LatLng(47.0, 10.0), bearing = 0.0)
            repository.updateTracking(LatLng(47.005, 10.0), bearing = 0.0)
            val emptyLive = repository.activeLiveClimb.value!!
            assertTrue("Empty-path progress must be finite for dist=$badDistance", emptyLive.currentProgressFraction.isFinite())
            assertTrue("Empty-path progress must be in [0,1]", emptyLive.currentProgressFraction in 0f..1f)
            assertTrue(emptyLive.distanceToSummit.isFinite() && emptyLive.distanceToSummit >= 0.0)
            assertTrue(emptyLive.remainingElevationGain.isFinite() && emptyLive.remainingElevationGain >= 0.0)

            // 2. Multi-point polyline projection
            val polyClimb = sampleClimb.copy(
                id = 101L,
                distanceMeters = badDistance,
                elevationGainMeters = Double.NaN,
                avgGradePercent = Double.NaN
            )
            coEvery { mockClimbsDb.getAllClimbsOverview(any()) } returns listOf(polyClimb)
            repository.refreshClimbs(null)

            repository.updateTracking(LatLng(47.0, 10.0), bearing = 0.0)
            repository.updateTracking(LatLng(47.005, 10.0), bearing = 0.0)
            val polyLive = repository.activeLiveClimb.value!!
            assertTrue("Polyline progress must be finite for dist=$badDistance", polyLive.currentProgressFraction.isFinite())
            assertTrue("Polyline progress must be in [0,1]", polyLive.currentProgressFraction in 0f..1f)
            assertTrue(polyLive.distanceToSummit.isFinite() && polyLive.distanceToSummit >= 0.0)
            assertTrue(polyLive.remainingElevationGain.isFinite() && polyLive.remainingElevationGain >= 0.0)
            assertTrue(polyLive.currentGradePercent.isFinite())
        }
    }

    @Test
    @Tst("TST-CLM-012.3")
    fun updateTracking_rejectsNullIslandAndNonFiniteCoordinatesWithoutMutatingActiveClimb() = runTest(testDispatcher) {
        repository.refreshClimbs(null)
        repository.updateTracking(LatLng(47.0, 10.0), bearing = 0.0)
        repository.updateTracking(LatLng(47.005, 10.0), bearing = 0.0)
        val before = repository.activeLiveClimb.value
        assertNotNull(before)
        assertEquals(LiveClimbStatus.ON_CLIMB, before!!.status)

        val invalidLocations = listOf(
            LatLng(0.0, 0.0),
            LatLng(1e-6, -1e-6),
            LatLng(Double.NaN, 10.0),
            LatLng(47.0, Double.NaN),
            LatLng(47.0, Double.POSITIVE_INFINITY),
            LatLng(47.0, Double.NEGATIVE_INFINITY)
        )
        for (badLoc in invalidLocations) {
            repository.updateTracking(badLoc, bearing = 0.0)
            assertEquals("Invalid location $badLoc must not mutate active climb", before, repository.activeLiveClimb.value)
        }
    }

    @Test
    @Tst("TST-CLM-012.4")
    fun approachingClimb_within35mOfSummit_neverJumpsDirectlyToFinished() = runTest(testDispatcher) {
        // Loop climb whose summit (47.0008, 10.0) is ~89m north of start (47.0, 10.0)
        val loopClimb = sampleClimb.copy(
            id = 55L,
            startLat = 47.0,
            startLng = 10.0,
            endLat = 47.0008,
            endLng = 10.0,
            distanceMeters = 600.0,
            pathPoints = listOf(
                PathPoint(0.0, LatLng(47.0, 10.0), 500.0),
                PathPoint(300.0, LatLng(47.0004, 10.003), 530.0),
                PathPoint(600.0, LatLng(47.0008, 10.0), 560.0)
            )
        )
        coEvery { mockClimbsDb.getAllClimbsOverview(any()) } returns listOf(loopClimb)
        repository.refreshClimbs(null)

        // 1. Approach 150m south of start -> APPROACHING
        repository.updateTracking(LatLng(47.0 - 0.00135, 10.0), bearing = 0.0)
        assertEquals(LiveClimbStatus.APPROACHING, repository.activeLiveClimb.value?.status)

        // 2. Pass ~11m from summit while ~78m from start -> MUST remain APPROACHING (never jump to FINISHED!)
        repository.updateTracking(LatLng(47.0007, 10.0), bearing = 0.0)
        assertEquals(
            "APPROACHING rider passing within 35m of summit must NOT jump directly to FINISHED",
            LiveClimbStatus.APPROACHING,
            repository.activeLiveClimb.value?.status
        )

        // 3. Cross start gate (<= 30m from start) -> ON_CLIMB
        repository.updateTracking(LatLng(47.0001, 10.0), bearing = 0.0)
        assertEquals(LiveClimbStatus.ON_CLIMB, repository.activeLiveClimb.value?.status)

        // 4. Now reach summit from ON_CLIMB -> FINISHED
        repository.updateTracking(LatLng(47.0008, 10.0), bearing = 0.0)
        assertEquals(LiveClimbStatus.FINISHED, repository.activeLiveClimb.value?.status)
    }

    @Test
    @Tst("TST-CLM-012.5")
    fun routeSwitch_atomicSnapshotPreventsStaleRouteIndexBeforeRefreshCompletes() = runTest(testDispatcher) {
        val climb2 = sampleClimb.copy(
            id = 2L,
            name = "Second Free-Ride Climb",
            startLat = 48.0,
            startLng = 11.0,
            endLat = 48.01,
            endLng = 11.0
        )
        coEvery { mockClimbsDb.getAllClimbsOverview(any()) } returns listOf(sampleClimb, climb2)
        repository.refreshClimbs(null)

        // Suspend route-500 refresh while activeNavigatedRouteId switches to 500L
        val routeGate = CompletableDeferred<List<Climb>>()
        coEvery { mockClimbsDb.getClimbsForRoute(500L) } coAnswers { routeGate.await() }
        activeNavigatedRouteIdFlow.value = 500L

        // Tick fires BEFORE route-500 DB load completes -> candidates are still free-ride (routeId = null)
        repository.updateTracking(LatLng(47.0, 10.0), bearing = 0.0)
        val liveDuringSwitch = repository.activeLiveClimb.value!!
        assertNull("routeIndex must remain null while snapshot still holds free-ride climbs", liveDuringSwitch.routeIndex)
        assertNull("totalRouteClimbs must remain null while snapshot still holds free-ride climbs", liveDuringSwitch.totalRouteClimbs)

        // Complete route-500 load with 1 climb -> routeIndex / totalRouteClimbs now match route 500
        val routeClimb = sampleClimb.copy(id = 500L, routeId = 500L)
        routeGate.complete(listOf(routeClimb))
        repository.updateTracking(LatLng(47.0, 10.0), bearing = 0.0)
        val liveAfterSwitch = repository.activeLiveClimb.value!!
        assertEquals(1, liveAfterSwitch.routeIndex)
        assertEquals(1, liveAfterSwitch.totalRouteClimbs)
    }

    @Test
    @Tst("TST-CLM-012.5")
    fun applyFormula_serializesWithRefreshAndPreservesCategoryAcrossUpdateTracking() = runTest(testDispatcher) {
        // Climb where FIETS != STRAVA_GARMIN: dist=2000m, gain=160m, avgGrade=8%, summitAlt=1660m
        // FIETS = 1.94 (CAT_4), STRAVA_GARMIN = 16000 (CAT_3)
        val dualCategoryClimb = sampleClimb.copy(
            id = 300L,
            distanceMeters = 2000.0,
            elevationGainMeters = 160.0,
            avgGradePercent = 8.0,
            category = ClimbCategory.CAT_4,
            pathPoints = listOf(
                PathPoint(0.0, LatLng(47.0, 10.0), 1500.0),
                PathPoint(1000.0, LatLng(47.009, 10.0), 1580.0),
                PathPoint(2000.0, LatLng(47.018, 10.0), 1660.0)
            )
        )
        coEvery { mockClimbsDb.getAllClimbsOverview(any()) } returns listOf(dualCategoryClimb)
        coEvery { mockClimbsDb.getClimbById(300L) } returns dualCategoryClimb
        repository.refreshClimbs(null)

        repository.updateTracking(LatLng(47.0, 10.0), bearing = 0.0)
        assertEquals(ClimbCategory.CAT_4, repository.activeLiveClimb.value?.climb?.category)

        // Concurrent refreshClimbs suspended on gate while applyFormula runs -> serialized via refreshMutex
        val refreshGate = CompletableDeferred<List<Climb>>()
        coEvery { mockClimbsDb.getAllClimbsOverview(any()) } coAnswers { refreshGate.await() }
        val refreshJob = launch { repository.refreshClimbs(null) }
        val formulaJob = launch { repository.applyFormula(ClimbScoringFormula.STRAVA_GARMIN) }

        // Complete refresh -> applyFormula acquires mutex after refresh and updates to CAT_3
        refreshGate.complete(listOf(dualCategoryClimb))
        refreshJob.join()
        formulaJob.join()
        assertEquals(ClimbCategory.CAT_3, repository.activeLiveClimb.value?.climb?.category)
        assertEquals(ClimbCategory.CAT_3, repository.allClimbs.value.single().category)
        assertTrue(repository.allClimbs.value === repository.allStoredClimbs.value)

        // Subsequent tracking ticks MUST NOT revert category back to CAT_4
        repository.updateTracking(LatLng(47.009, 10.0), bearing = 0.0)
        assertEquals(ClimbCategory.CAT_3, repository.activeLiveClimb.value?.climb?.category)
    }

    @Test
    @Tst("TST-CLM-012.6")
    fun finishedHold_usesNullableMonotonicClockAcrossNegativeAndZeroTimestamps() = runTest(testDispatcher) {
        var fakeElapsedMs = -10_000L
        val clockRepo = LiveClimbsRepository(
            context = mockContext,
            banalRepository = mockBanalRepo,
            routesRepository = mockRoutesRepo,
            climbsDb = mockClimbsDb,
            scope = TestScope(testDispatcher),
            elapsedRealtimeMsProvider = { fakeElapsedMs }
        )
        try {
            clockRepo.refreshClimbs(null)
            // Start at negative monotonic timestamp (-10_000L)
            clockRepo.updateTracking(LatLng(47.0, 10.0), bearing = 0.0)
            assertEquals(LiveClimbStatus.ON_CLIMB, clockRepo.activeLiveClimb.value?.status)

            // Finish at exact 0L monotonic timestamp (tests nullable Long? sentinel!)
            fakeElapsedMs = 0L
            clockRepo.updateTracking(LatLng(47.01, 10.0), bearing = 0.0)
            assertEquals(LiveClimbStatus.FINISHED, clockRepo.activeLiveClimb.value?.status)

            // At +4,999 ms -> still held in FINISHED
            fakeElapsedMs = 4_999L
            clockRepo.updateTracking(LatLng(47.02, 10.0), bearing = 0.0)
            assertEquals(LiveClimbStatus.FINISHED, clockRepo.activeLiveClimb.value?.status)

            // At +5,000 ms -> hold expires and clears to null
            fakeElapsedMs = 5_000L
            clockRepo.updateTracking(LatLng(47.02, 10.0), bearing = 0.0)
            assertNull("FINISHED climb must clear at >= 5,000 ms monotonic elapsed time", clockRepo.activeLiveClimb.value)
        } finally {
            clockRepo.cancelScope()
        }
    }

    @Test
    @Tst("TST-CLM-012.6")
    fun exceptionHygiene_propagatesJvmErrorAndCancellationInsteadOfSwallowingThrowable() = runTest(testDispatcher) {
        val mockTuning = mockk<TuningPreferencesDataStore>(relaxed = true)
        every { mockTuning.tuningConfigFlow } returns MutableStateFlow(TuningConfig())
        coEvery { mockTuning.getTuningConfig() } throws AssertionError("fatal-tuning-error")
        TuningPreferencesDataStore.setInstanceForTesting(mockTuning)

        val errorRepo = LiveClimbsRepository(
            context = mockContext,
            banalRepository = mockBanalRepo,
            routesRepository = mockRoutesRepo,
            climbsDb = mockClimbsDb,
            scope = TestScope(testDispatcher)
        )
        try {
            try {
                errorRepo.refreshClimbs(null)
                fail("refreshClimbs must propagate JVM Error instead of swallowing Throwable")
            } catch (_: AssertionError) {
                // Expected
            }

            coEvery { mockTuning.getTuningConfig() } throws CancellationException("cancel-tuning")
            try {
                errorRepo.refreshClimbs(null)
                fail("refreshClimbs must propagate CancellationException")
            } catch (_: CancellationException) {
                // Expected
            }
        } finally {
            errorRepo.cancelScope()
        }
    }
}
