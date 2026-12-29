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

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.database.sqlite.SQLiteException
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.database.ClimbsDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutClusterRepository
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.KnownLocationsRepository
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.segments.SegmentsRepository
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.MapFragmentWithTrackViewModel
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.map.hydrateClimbForDetailSafely
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.SphericalUtil
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.sin

/**
 * Robolectric & unit verification suite for bounded climb overview downsampling, extrema & switchback
 * deduplication parity, active-climb 1-Hz lazy hydration with `lastSegmentIndex = null` reset and
 * `hydratedClimbId` dedup, and `MapFragmentWithTrackViewModel.loadFullClimb(id)` hydration
 * (`REQ-STB-028.3`, `TST-STB-028.3`, `ATT-9827`).
 */
// Linked test specs: TST-STB-028, TST-STB-028.3
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LiveClimbsBoundedOverviewTest {

    private lateinit var context: Context
    private lateinit var dbManager: ClimbsDatabaseManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        ClimbsDatabaseManager.resetForTesting(null)
        dbManager = ClimbsDatabaseManager.getInstance(context)
    }

    @After
    fun tearDown() {
        ClimbsDatabaseManager.resetForTesting(null)
        TuningPreferencesDataStore.setInstanceForTesting(null)
        SettingsDataStore.setInstanceForTesting(null)
    }

    private fun buildSwitchbackPoints(count: Int = 240, lngOffsetDeg: Double = 0.0): List<PathPoint> {
        return List(count) { i ->
            val t = i.toDouble() / (count - 1).toDouble()
            // 4 switchback hairpins (~120m lateral swing) climbing 300m over 2.4km
            val lat = 47.20 + t * 0.015
            val lng = 11.40 + lngOffsetDeg + sin(t * 4.0 * Math.PI) * 0.0012
            // Dip mid-climb to 480m at i=30 and peak spike to 895m at i=210 before finishing at 860m
            val alt = when (i) {
                30 -> 480.0
                210 -> 895.0
                else -> 500.0 + t * 360.0
            }
            PathPoint(distance = i * 10.0, latLng = LatLng(lat, lng), altitude = alt)
        }
    }

    // Linked test specs: TST-STB-028.3
    @Test
    fun downsampleClimbPathForOverview_preservesAnchorsExtremaCategoryAndSwitchbackDedupParity() {
        val fullPoints = buildSwitchbackPoints(count = 300)
        val downsampled = ClimbsDatabaseManager.downsampleClimbPathForOverview(fullPoints, maxPoints = 24)

        assertTrue("Overview points must be <= 24 (was ${downsampled.size})", downsampled.size <= 24)
        assertEquals("First point must match exactly", fullPoints.first(), downsampled.first())
        assertEquals("Second point (heading anchor) must match exactly", fullPoints[1], downsampled[1])
        assertEquals("Summit point (altitude anchor) must match exactly", fullPoints.last(), downsampled.last())

        val minAltFull = fullPoints.mapNotNull { it.altitude }.min()
        val maxAltFull = fullPoints.mapNotNull { it.altitude }.max()
        val minAltDown = downsampled.mapNotNull { it.altitude }.min()
        val maxAltDown = downsampled.mapNotNull { it.altitude }.max()
        assertEquals("Exact minAlt must be preserved", minAltFull, minAltDown, 1e-6)
        assertEquals("Exact maxAlt must be preserved", maxAltFull, maxAltDown, 1e-6)

        // Monotonic distance order
        for (i in 1 until downsampled.size) {
            assertTrue(downsampled[i].distance > downsampled[i - 1].distance)
        }

        val fullClimb = Climb(
            id = 1L,
            name = "Switchback Col",
            routeId = null,
            startLat = fullPoints.first().latLng.latitude,
            startLng = fullPoints.first().latLng.longitude,
            endLat = fullPoints.last().latLng.latitude,
            endLng = fullPoints.last().latLng.longitude,
            distanceMeters = 3000.0,
            elevationGainMeters = 360.0,
            avgGradePercent = 12.0,
            maxGradePercent = 15.0,
            category = ClimbCategory.CAT_3,
            pathPoints = fullPoints
        )
        val overviewClimb = fullClimb.copy(pathPoints = downsampled)
        for (formula in ClimbScoringFormula.entries) {
            assertEquals(
                "Category must stay identical for $formula",
                fullClimb.resolveCategory(formula),
                overviewClimb.resolveCategory(formula)
            )
        }

        // Switchback deduplication parity (slightly offset duplicate within 15m corridor)
        val duplicateFullPoints = buildSwitchbackPoints(count = 300, lngOffsetDeg = 0.00012)
        val duplicateOverview = fullClimb.copy(
            id = 2L,
            startLat = duplicateFullPoints[20].latLng.latitude,
            startLng = duplicateFullPoints[20].latLng.longitude,
            endLat = duplicateFullPoints[280].latLng.latitude,
            endLng = duplicateFullPoints[280].latLng.longitude,
            pathPoints = ClimbsDatabaseManager.downsampleClimbPathForOverview(duplicateFullPoints, 24)
        )
        val deduped = ClimbDeduplicator.deduplicateForDisplay(listOf(overviewClimb, duplicateOverview))
        assertEquals(
            "Overlapping switchback climbs must still deduplicate on 24-pt overviews",
            1,
            deduped.size
        )
    }

    // Linked test specs: TST-STB-028.3
    @Test
    fun climbsDatabaseManager_getAllClimbsOverviewIsBoundedWhileGetAllAndGetByIdStayFullRes() = runTest {
        dbManager.deleteAll()
        val fullPoints = buildSwitchbackPoints(count = 200)
        val climb = Climb(
            id = 0L,
            name = "Alpe Test",
            routeId = null,
            startLat = fullPoints.first().latLng.latitude,
            startLng = fullPoints.first().latLng.longitude,
            endLat = fullPoints.last().latLng.latitude,
            endLng = fullPoints.last().latLng.longitude,
            distanceMeters = 2000.0,
            elevationGainMeters = 360.0,
            avgGradePercent = 18.0,
            maxGradePercent = 20.0,
            category = ClimbCategory.CAT_2,
            pathPoints = fullPoints
        )
        val insertedId = dbManager.insertClimb(climb)
        assertTrue(insertedId > 0L)

        val overview = dbManager.getAllClimbsOverview(maxPoints = 24)
        assertEquals(1, overview.size)
        assertTrue("Overview must hold <= 24 points", overview.single().pathPoints.size <= 24)

        val fullAll = dbManager.getAllClimbs()
        assertEquals(1, fullAll.size)
        assertEquals("getAllClimbs() must preserve all 200 points", 200, fullAll.single().pathPoints.size)

        val fullById = dbManager.getClimbById(insertedId)
        assertNotNull(fullById)
        assertEquals("getClimbById() must preserve all 200 points", 200, fullById!!.pathPoints.size)
    }

    private fun stubHeadingOnly() {
        // Use Robolectric's native Location.distanceBetween (mockkStatic(Location::class) inside
        // Robolectric corrupts Location.sBearingDistanceCache for sibling tests in the same fork).
        mockkStatic(SphericalUtil::class)
        every { SphericalUtil.computeHeading(any(), any()) } returns 0.0
    }

    private fun instantiateLiveClimbsRepo(
        mockBanal: BANALServiceRepository,
        mockRoutes: RoutesRepository,
        mockClimbsDb: ClimbsDatabaseManager,
        repoScope: TestScope
    ): LiveClimbsRepository {
        val ctor = LiveClimbsRepository::class.java.getDeclaredConstructor(
            Context::class.java,
            BANALServiceRepository::class.java,
            RoutesRepository::class.java,
            ClimbsDatabaseManager::class.java,
            kotlinx.coroutines.CoroutineScope::class.java
        )
        ctor.isAccessible = true
        return ctor.newInstance(context, mockBanal, mockRoutes, mockClimbsDb, repoScope)
    }

    private fun buildLongAndShortClimbs(): Triple<Climb, Climb, Climb> {
        val fullPoints = List(120) { i ->
            PathPoint(i * 10.0, LatLng(47.0 + i * 0.00009, 10.0), 500.0 + i * 1.0)
        }
        val overviewClimb = Climb(
            id = 77L,
            name = "Long Climb",
            routeId = null,
            startLat = fullPoints.first().latLng.latitude,
            startLng = fullPoints.first().latLng.longitude,
            endLat = fullPoints.last().latLng.latitude,
            endLng = fullPoints.last().latLng.longitude,
            distanceMeters = 1200.0,
            elevationGainMeters = 119.0,
            avgGradePercent = 9.9,
            maxGradePercent = 12.0,
            category = ClimbCategory.UNCATEGORIZED,
            pathPoints = ClimbsDatabaseManager.downsampleClimbPathForOverview(fullPoints, 24)
        )
        val fullClimb = overviewClimb.copy(pathPoints = fullPoints)
        val shortPoints = List(10) { i ->
            PathPoint(i * 20.0, LatLng(48.0 + i * 0.00018, 11.0), 400.0 + i * 5.0)
        }
        val shortClimb = overviewClimb.copy(
            id = 88L,
            name = "Short Climb",
            startLat = shortPoints.first().latLng.latitude,
            startLng = shortPoints.first().latLng.longitude,
            endLat = shortPoints.last().latLng.latitude,
            endLng = shortPoints.last().latLng.longitude,
            distanceMeters = 180.0,
            elevationGainMeters = 45.0,
            pathPoints = shortPoints
        )
        return Triple(overviewClimb, fullClimb, shortClimb)
    }

    // Linked test specs: TST-STB-028.3
    @Test
    fun liveClimbsRepository_hydratesActiveClimbOnceResetsLastSegmentIndexAndClearsHydratedState() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val repoScope = TestScope(dispatcher)
        val mockBanal = mockk<BANALServiceRepository>(relaxed = true)
        val mockRoutes = mockk<RoutesRepository>(relaxed = true)
        val mockClimbsDb = mockk<ClimbsDatabaseManager>(relaxed = true)
        val mockTuning = mockk<TuningPreferencesDataStore>(relaxed = true)
        val stravaConfig = TuningConfig(climbScoringFormula = ClimbScoringFormula.STRAVA_GARMIN)

        every { mockBanal.currentLocation } returns MutableStateFlow(null)
        every { mockBanal.currentBearing } returns MutableStateFlow(0.0)
        every { mockRoutes.activeNavigatedRouteId } returns MutableStateFlow(null)
        every { mockTuning.tuningConfigFlow } returns MutableStateFlow(stravaConfig)
        coEvery { mockTuning.getTuningConfig() } returns stravaConfig
        TuningPreferencesDataStore.setInstanceForTesting(mockTuning)
        stubHeadingOnly()

        try {
            val (overviewClimb, fullClimb, shortClimb) = buildLongAndShortClimbs()
            coEvery { mockClimbsDb.getAllClimbsOverview(any()) } returns listOf(overviewClimb, shortClimb)
            coEvery { mockClimbsDb.getClimbById(77L) } returns fullClimb
            coEvery { mockClimbsDb.getClimbById(88L) } returns shortClimb

            val repo = instantiateLiveClimbsRepo(mockBanal, mockRoutes, mockClimbsDb, repoScope)
            repo.refreshClimbs(null)
            assertTrue(repo.allStoredClimbs.value.first { it.id == 77L }.pathPoints.size <= 24)

            // 1. Enter climb 77 -> hydrates 120 pts once, resets lastSegmentIndex = null, resolves category
            repo.updateTracking(LatLng(47.0, 10.0), bearing = 0.0)
            val hydrated = repo.activeLiveClimb.value!!
            assertEquals(120, hydrated.climb.pathPoints.size)
            assertNull("Hydration swap must reset lastSegmentIndex to null", hydrated.lastSegmentIndex)
            assertEquals(fullClimb.resolveCategory(ClimbScoringFormula.STRAVA_GARMIN), hydrated.climb.category)

            // Subsequent 1-Hz ticks must not re-query getClimbById(77L)
            repo.updateTracking(LatLng(47.001, 10.0), bearing = 0.0)
            repo.updateTracking(LatLng(47.002, 10.0), bearing = 0.0)
            coVerify(exactly = 1) { mockClimbsDb.getClimbById(77L) }

            // 2. Dropping climb 77 via refreshClimbs clears active climb & hydratedClimbId
            coEvery { mockClimbsDb.getAllClimbsOverview(any()) } returns listOf(shortClimb)
            repo.refreshClimbs(null)
            assertNull(repo.activeLiveClimb.value)

            // 3. Short climb (<= 24 pts) hydrates once without 1-Hz re-queries
            repo.updateTracking(LatLng(48.0, 11.0), bearing = 0.0)
            repo.updateTracking(LatLng(48.0004, 11.0), bearing = 0.0)
            coVerify(exactly = 1) { mockClimbsDb.getClimbById(88L) }

            // 4. MapFragmentWithTrackViewModel.loadFullClimb(id) delegates to getFullClimbById
            val mockPrefs = mockk<SharedPreferences>(relaxed = true)
            every { mockPrefs.getStringSet(any(), any()) } returns null
            val vm = MapFragmentWithTrackViewModel(
                application = context.applicationContext as Application,
                knownLocationsRepository = mockk<KnownLocationsRepository>(relaxed = true),
                banalRepo = mockBanal,
                segmentsRepo = mockk<SegmentsRepository>(relaxed = true),
                routesRepo = mockRoutes,
                workoutClusterRepo = mockk<WorkoutClusterRepository>(relaxed = true),
                liveClimbsRepo = repo,
                prefs = mockPrefs,
                defaultDispatcher = dispatcher
            )
            val detailClimb = vm.loadFullClimb(77L)!!
            assertEquals(120, detailClimb.pathPoints.size)
            assertEquals(fullClimb.resolveCategory(ClimbScoringFormula.STRAVA_GARMIN), detailClimb.category)
            repo.cancelScope()
        } finally {
            unmockkStatic(SphericalUtil::class)
        }
    }

    // Linked test specs: TST-STB-028.3
    @Test
    fun liveClimbsRepository_atomicCasPreservesHydratedClimbAcrossConcurrentUpdateTracking() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val repoScope = TestScope(dispatcher)
        val mockBanal = mockk<BANALServiceRepository>(relaxed = true)
        val mockRoutes = mockk<RoutesRepository>(relaxed = true)
        val mockClimbsDb = mockk<ClimbsDatabaseManager>(relaxed = true)
        val mockTuning = mockk<TuningPreferencesDataStore>(relaxed = true)
        val config = TuningConfig(climbScoringFormula = ClimbScoringFormula.FIETS)

        every { mockBanal.currentLocation } returns MutableStateFlow(null)
        every { mockBanal.currentBearing } returns MutableStateFlow(0.0)
        every { mockRoutes.activeNavigatedRouteId } returns MutableStateFlow(null)
        every { mockTuning.tuningConfigFlow } returns MutableStateFlow(config)
        coEvery { mockTuning.getTuningConfig() } returns config
        TuningPreferencesDataStore.setInstanceForTesting(mockTuning)
        stubHeadingOnly()

        try {
            val (overviewClimb, fullClimb, _) = buildLongAndShortClimbs()
            val hydrationGate = CompletableDeferred<Climb?>()
            coEvery { mockClimbsDb.getAllClimbsOverview(any()) } returns listOf(overviewClimb)
            coEvery { mockClimbsDb.getClimbById(77L) } coAnswers { hydrationGate.await() }

            val repo = instantiateLiveClimbsRepo(mockBanal, mockRoutes, mockClimbsDb, repoScope)
            repo.refreshClimbs(null)

            // Enter climb 77 while DB hydration is suspended in-flight
            repo.updateTracking(LatLng(47.0, 10.0), bearing = 0.0)
            assertEquals(overviewClimb.pathPoints.size, repo.activeLiveClimb.value!!.climb.pathPoints.size)

            // Concurrent 1-Hz tick advances progress mid-flight while hydration is pending
            repo.updateTracking(LatLng(47.003, 10.0), bearing = 0.0)
            val progressBeforeSwap = repo.activeLiveClimb.value!!.currentProgressFraction
            assertTrue("Progress must advance before swap", progressBeforeSwap > 0.1f)
            coVerify(exactly = 1) { mockClimbsDb.getClimbById(77L) }

            // Hydration finishes -> atomic CAS swaps 120 pts, resets lastSegmentIndex, preserves progress
            hydrationGate.complete(fullClimb)
            val afterSwap = repo.activeLiveClimb.value!!
            assertEquals(120, afterSwap.climb.pathPoints.size)
            assertNull(afterSwap.lastSegmentIndex)
            assertEquals(progressBeforeSwap, afterSwap.currentProgressFraction, 1e-5f)

            // Subsequent tick keeps 120-pt climb without re-querying DB
            repo.updateTracking(LatLng(47.004, 10.0), bearing = 0.0)
            assertEquals(120, repo.activeLiveClimb.value!!.climb.pathPoints.size)
            coVerify(exactly = 1) { mockClimbsDb.getClimbById(77L) }
            repo.cancelScope()
        } finally {
            unmockkStatic(SphericalUtil::class)
        }
    }

    // Linked test specs: TST-STB-028.3
    @Test
    fun loadFullClimbAndDetailHydration_fallbackOnDbErrorAndRethrowCancellation() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val mockRepo = mockk<LiveClimbsRepository>(relaxed = true)
        val mockPrefs = mockk<SharedPreferences>(relaxed = true)
        every { mockPrefs.getStringSet(any(), any()) } returns null
        val vm = MapFragmentWithTrackViewModel(
            application = context.applicationContext as Application,
            knownLocationsRepository = mockk<KnownLocationsRepository>(relaxed = true),
            banalRepo = mockk<BANALServiceRepository>(relaxed = true),
            segmentsRepo = mockk<SegmentsRepository>(relaxed = true),
            routesRepo = mockk<RoutesRepository>(relaxed = true),
            workoutClusterRepo = mockk<WorkoutClusterRepository>(relaxed = true),
            liveClimbsRepo = mockRepo,
            prefs = mockPrefs,
            defaultDispatcher = dispatcher
        )
        val (overviewClimb, _, _) = buildLongAndShortClimbs()

        // 1. Transient SQLiteException returns null safely & detail helper keeps overview climb
        coEvery { mockRepo.getFullClimbById(77L) } throws SQLiteException("db locked")
        assertNull(vm.loadFullClimb(77L))
        assertSame(overviewClimb, hydrateClimbForDetailSafely(vm, overviewClimb))

        // 2. CancellationException must NEVER be swallowed by ViewModel or detail helper
        coEvery { mockRepo.getFullClimbById(77L) } throws CancellationException("sheet closed")
        try {
            vm.loadFullClimb(77L)
            fail("loadFullClimb must rethrow CancellationException")
        } catch (_: CancellationException) {
            // Expected
        }
        try {
            hydrateClimbForDetailSafely(vm, overviewClimb)
            fail("hydrateClimbForDetailSafely must rethrow CancellationException")
        } catch (_: CancellationException) {
            // Expected
        }
    }

    @Test
    @Tst("TST-CLM-012.5")
    fun liveClimbsRepository_formulaChangeDuringInFlightHydrationPreservesCategoryAndSegmentIndex() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val repoScope = TestScope(dispatcher)
        val mockBanal = mockk<BANALServiceRepository>(relaxed = true)
        val mockRoutes = mockk<RoutesRepository>(relaxed = true)
        val mockClimbsDb = mockk<ClimbsDatabaseManager>(relaxed = true)
        val mockTuning = mockk<TuningPreferencesDataStore>(relaxed = true)
        val fietsConfig = TuningConfig(climbScoringFormula = ClimbScoringFormula.FIETS)

        every { mockBanal.currentLocation } returns MutableStateFlow(null)
        every { mockBanal.currentBearing } returns MutableStateFlow(0.0)
        every { mockRoutes.activeNavigatedRouteId } returns MutableStateFlow(null)
        every { mockTuning.tuningConfigFlow } returns MutableStateFlow(fietsConfig)
        coEvery { mockTuning.getTuningConfig() } returns fietsConfig
        TuningPreferencesDataStore.setInstanceForTesting(mockTuning)
        stubHeadingOnly()

        try {
            val fullPoints = List(120) { i ->
                PathPoint(i * 16.6667, LatLng(47.0 + i * 0.00015, 10.0), 1500.0 + i * 1.3445)
            }
            val overviewClimb = Climb(
                id = 91L,
                name = "Alpine Pass",
                routeId = null,
                startLat = fullPoints.first().latLng.latitude,
                startLng = fullPoints.first().latLng.longitude,
                endLat = fullPoints.last().latLng.latitude,
                endLng = fullPoints.last().latLng.longitude,
                distanceMeters = 2000.0,
                elevationGainMeters = 160.0,
                avgGradePercent = 8.0,
                maxGradePercent = 10.0,
                category = ClimbCategory.CAT_4,
                pathPoints = ClimbsDatabaseManager.downsampleClimbPathForOverview(fullPoints, 24)
            )
            val fullClimb = overviewClimb.copy(category = ClimbCategory.CAT_4, pathPoints = fullPoints)
            val hydrationGate = CompletableDeferred<Climb?>()
            coEvery { mockClimbsDb.getAllClimbsOverview(any()) } returns listOf(overviewClimb)
            coEvery { mockClimbsDb.getClimbById(91L) } coAnswers { hydrationGate.await() }

            val repo = instantiateLiveClimbsRepo(mockBanal, mockRoutes, mockClimbsDb, repoScope)
            repo.refreshClimbs(null)

            // 1. Enter climb 91 while hydration is suspended
            repo.updateTracking(LatLng(47.0, 10.0), bearing = 0.0)
            assertEquals(ClimbCategory.CAT_4, repo.activeLiveClimb.value!!.climb.category)

            // 2. User switches formula to STRAVA_GARMIN mid-flight while DB hydration is pending
            repo.applyFormula(ClimbScoringFormula.STRAVA_GARMIN)
            assertEquals(ClimbCategory.CAT_3, repo.activeLiveClimb.value!!.climb.category)

            // 3. Hydration completes with stale CAT_4 -> mergeHydratedClimb must keep CAT_3 with 120 pts
            hydrationGate.complete(fullClimb)
            val hydrated = repo.activeLiveClimb.value!!
            assertEquals(120, hydrated.climb.pathPoints.size)
            assertEquals(ClimbCategory.CAT_3, hydrated.climb.category)

            // 4. Advance along hydrated polyline so lastSegmentIndex > 0, then toggle formula -> lastSegmentIndex preserved
            repo.updateTracking(LatLng(47.005, 10.0), bearing = 0.0)
            val segBeforeFormula = repo.activeLiveClimb.value!!.lastSegmentIndex
            assertNotNull("lastSegmentIndex must be populated on hydrated tick", segBeforeFormula)
            assertTrue("lastSegmentIndex must advance > 0", segBeforeFormula!! > 0)

            repo.applyFormula(ClimbScoringFormula.FIETS)
            val afterFormula = repo.activeLiveClimb.value!!
            assertEquals(ClimbCategory.CAT_4, afterFormula.climb.category)
            assertEquals("applyFormula must NOT reset lastSegmentIndex", segBeforeFormula, afterFormula.lastSegmentIndex)
            repo.cancelScope()
        } finally {
            unmockkStatic(SphericalUtil::class)
        }
    }
}
