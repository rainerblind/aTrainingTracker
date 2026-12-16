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

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.util.DisplayMetrics
import androidx.compose.ui.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.database.WorkoutPhotoEntry
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseType
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.LapData
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineOsmPreviewMarker
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineOsmPreviewProjection
import com.atrainingtracker.trainingtracker.ui.map.offline.buildPreparedMarker
import com.atrainingtracker.trainingtracker.ui.map.offline.buildPreparedPath
import com.google.android.gms.maps.model.BitmapDescriptor
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.maps.android.PolyUtil
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

/**
 * Targeted regression suite for `ATT-10234` (`REQ-STB-053` / `TST-STB-053.1`–`.3`):
 * Follow-Me O(1) angle wrapping & NaN safety (`G-11`), §5.9 Null-Island/antimeridian/0x0/polar/OOM
 * geometry & tile guards (`G-12`), and native-heap bitmap & bounded LRU cache reclamation (`G-13`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MapStabilityAndGeometryResilienceTest {

    @Before
    fun setUp() {
        RadarPassMarkerIconCache.clear()
        WorkoutPausePillIconCache.clear()
        clearClusterLatLngCache()
    }

    @After
    fun tearDown() {
        RadarPassMarkerIconCache.clear()
        WorkoutPausePillIconCache.clear()
        clearClusterLatLngCache()
    }

    @Tst("TST-STB-053.1")
    @Test
    fun followMeSmoothing_extremeAndNonFiniteInputs_terminateInO1AndHoldSanitizedState() {
        assertEquals(0f, normalizeFollowMeBearingDegrees(-1e-7f), 1e-6f)
        assertEquals(0f, normalizeFollowMeBearingDegrees(Float.NaN), 1e-6f)
        assertEquals(0f, wrapAngleDeltaDegrees(Float.POSITIVE_INFINITY), 1e-6f)

        val extremeStep = stepFollowMeSmoothing(
            currentFilteredSpeed = 5f,
            currentFilteredBearing = 10f,
            currentActiveZoom = 17f,
            targetSpeed = 8f,
            targetBearing = 1e20f
        )
        assertTrue(extremeStep.filteredBearing.isFinite() && extremeStep.filteredBearing in 0f..<360f)
        assertTrue(extremeStep.filteredSpeed.isFinite() && extremeStep.filteredSpeed >= 0f)
        assertTrue(extremeStep.activeZoom.isFinite())

        val negExtremeStep = stepFollowMeSmoothing(
            currentFilteredSpeed = 5f,
            currentFilteredBearing = 10f,
            currentActiveZoom = 17f,
            targetSpeed = 8f,
            targetBearing = -1e20f
        )
        assertTrue(negExtremeStep.filteredBearing.isFinite() && negExtremeStep.filteredBearing in 0f..<360f)

        // Non-finite target bearing/speed must hold sanitized current bearing/speed (not snap to 0f North)
        val nanTargetStep = stepFollowMeSmoothing(
            currentFilteredSpeed = 6.5f,
            currentFilteredBearing = 142f,
            currentActiveZoom = 16.5f,
            targetSpeed = Float.NaN,
            targetBearing = Float.POSITIVE_INFINITY
        )
        assertEquals(142f, nanTargetStep.filteredBearing, 0.01f)
        assertEquals(6.5f, nanTargetStep.filteredSpeed, 0.01f)
        assertTrue(nanTargetStep.activeZoom.isFinite())
        assertTrue(nanTargetStep.isConverged)

        // Inverted minZoom/maxZoom and non-finite speed/zoom inputs
        val invertedZoom = calculateFollowMeTargetZoom(
            speedMps = Float.NaN,
            baseZoom = 18f,
            speedZoomEnabled = true,
            cruisingZoom = 16f,
            minZoom = 20f,
            maxZoom = 12f
        )
        assertTrue(invertedZoom.isFinite() && invertedZoom in 12f..20f)
        val overflowSpeedZoom = calculateFollowMeTargetZoom(speedMps = Float.MAX_VALUE, minZoom = 13f, maxZoom = 21f)
        assertEquals(13f, overflowSpeedZoom, 0.01f)

        val munich = LatLng(48.137, 11.576)
        assertEquals(munich, calculateFollowMeCameraTarget(munich, Float.NaN, 17f, 30f, 600f, Float.NaN))
        assertEquals(munich, calculateFollowMeCameraTarget(munich, 90f, Float.POSITIVE_INFINITY, 30f, 600f, 45f))
    }

    @Tst("TST-STB-053.1")
    @Test
    fun runMapCameraEffectSafely_propagatesCancellationAndSwallowsPreLayoutException() {
        val state = mockk<com.google.maps.android.compose.CameraPositionState>(relaxed = true)
        io.mockk.coEvery { state.animate(any(), any()) } throws CancellationException("cancelled")

        var caughtCancel = false
        try {
            runBlocking {
                runMapCameraEffectSafely("FollowMeController", "Error updating camera position") {
                    state.animate(mockk(relaxed = true), 400)
                }
            }
        } catch (_: CancellationException) {
            caughtCancel = true
        }
        assertTrue("CancellationException must propagate uncaught from runMapCameraEffectSafely", caughtCancel)

        val recovered = runMapCameraEffectSafely {
            throw IllegalStateException("Map size can't be 0")
        }
        assertFalse("Non-cancellation pre-layout Exception must return false safely", recovered)
    }

    @Tst("TST-STB-053.2")
    @Test
    fun scrubberAndExplicitBoundsAndLapAndResolver_enforceNullIslandAntimeridianPolarAnd0x0Guards() {
        // Antimeridian visible bounds: SW=(-18, 179), NE=(-17, -179) -> 2 deg span centered at 180
        val antimeridianBounds = LatLngBounds(LatLng(-18.0, 179.0), LatLng(-17.0, -179.0))
        assertTrue(isPointWithinSafeViewport(LatLng(-17.5, 179.9), antimeridianBounds))
        assertTrue(isPointWithinSafeViewport(LatLng(-17.5, -179.9), antimeridianBounds))
        assertFalse(isPointWithinSafeViewport(LatLng(-17.5, 0.0), antimeridianBounds))

        // ATrainingTrackerMap explicit bounds pre-layout 0x0 guard & Null-Island rejection
        val validBounds = LatLngBounds(LatLng(48.1, 11.5), LatLng(48.2, 11.6))
        assertFalse(
            tryMoveExplicitBoundsOnMap(validBounds, 40) { _, _ ->
                throw IllegalStateException("Map size can't be 0")
            }
        )
        assertFalse(
            tryMoveExplicitBoundsOnMap(LatLngBounds(LatLng(0.0, 0.0), LatLng(0.0, 0.0)), 40) { _, _ -> }
        )

        // LapSegmentUtils NaN/Infinity/Null-Island/polar safety
        val laps = listOf(
            LapData(workoutId = 1L, lapNr = 1L, timeTotalS = 60, distanceTotalM = Double.NaN, speedAverageMps = 0.0),
            LapData(workoutId = 1L, lapNr = 2L, timeTotalS = 60, distanceTotalM = 500.0, speedAverageMps = 8.0)
        )
        val range = LapSegmentUtils.calculateLapDistanceRange(laps, 2L)
        assertEquals(0.0, range.first, 1e-6)
        assertEquals(500.0, range.second, 1e-6)
        assertTrue(LapSegmentUtils.sliceLapSegment(listOf(LatLng(48.1, 11.5)), listOf(0.0), Double.NaN, 100.0).isEmpty())
        assertNull(LapSegmentUtils.calculateLapBounds(listOf(LatLng(0.0, 0.0), LatLng(1e-6, -1e-6))))
        val polarBounds = LapSegmentUtils.calculateLapBounds(listOf(LatLng(90.0, 179.9995)))
        assertNotNull(polarBounds)
        assertTrue(polarBounds!!.northeast.latitude <= 90.0 && polarBounds.southwest.latitude < polarBounds.northeast.latitude)

        // MapInitialLocationResolver delegates to GeoUtils (§5.9 1e-5 Null-Island epsilon)
        assertFalse(MapInitialLocationResolver.isValidCoordinate(1e-6, -1e-6))
        assertFalse(MapInitialLocationResolver.isValidCoordinate(Double.POSITIVE_INFINITY, 11.5))
        assertTrue(MapInitialLocationResolver.isValidCoordinate(0.0, 10.0))

        // PathPreviewMap & MapScreenWithTrack bounds helpers reject Null-Island & clamp poles
        assertNull(buildValidatedBounds(0.0, 0.0, 0.0, 0.0))
        assertNull(buildValidatedBounds(1e-6, 1e-6, 48.2, 11.6))
        assertNull(resolveKnownLocationInitialBounds(LatLng(0.0, 0.0)))
        val knownPolar = resolveKnownLocationInitialBounds(LatLng(90.0, 179.999))
        assertNotNull(knownPolar)
        assertTrue(knownPolar!!.northeast.latitude <= 90.0)
        assertNull(resolveClusterMapBounds(0.0, 0.0, 0.0, 0.0, listOf(LatLng(0.0, 0.0))))
        val clusterFallback = resolveClusterMapBounds(
            minLat = 48.5, minLng = 11.5, maxLat = 48.1, maxLng = 11.6,
            latLngs = listOf(LatLng(0.0, 0.0), LatLng(48.1, 11.5), LatLng(48.2, 11.6))
        )
        assertNotNull(clusterFallback)
        assertEquals(48.1, clusterFallback!!.southwest.latitude, 1e-6)
    }

    @Tst("TST-STB-053.2")
    @Test
    fun offlineCanvasHeatmapMapUtilsAndPhotoLayer_enforceGeometryOverflowPolarAndAntimeridianSafety() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        // OfflineOsmPreviewCanvas skips Null-Island, requires >= 1 drawn segment, and handles antimeridian wrap
        val viewport = OfflineOsmPreviewProjection.computeViewportForBounds(
            LatLngBounds(LatLng(48.1, 11.5), LatLng(48.2, 11.6)), 320, 180, 16, 2f
        )!!
        assertNull(
            buildPreparedPath(
                viewport,
                PreviewPolyline(listOf(LatLng(0.0, 0.0), LatLng(48.15, 11.55), LatLng(0.0, 0.0)), Color.Blue),
                2f,
                Color.White
            )
        )
        assertNull(
            buildPreparedMarker(
                viewport,
                OfflineOsmPreviewMarker.CompactDot(LatLng(0.0, 0.0), Color.Green, Color.White),
                context,
                2f
            )
        )
        assertNotNull(
            buildPreparedPath(
                viewport,
                PreviewPolyline(listOf(LatLng(48.12, 11.52), LatLng(48.18, 11.58)), Color.Blue),
                2f,
                Color.White
            )
        )

        // PolylineHeatmapTileProvider: off-tile AABB short-circuits BEFORE clamping; NaN/strokeWidthPx guarded
        val heatmap = PolylineHeatmapTileProvider(
            allPaths = listOf(listOf(LatLng(0.0, 0.0), LatLng(0.0, 0.0))),
            strokeWidthPx = Float.NaN,
            dynamicStrokeScaling = false
        )
        assertEquals(5.0f, heatmap.calculateEffectiveStrokeWidth(14), 1e-4f)
        val scratch = FloatArray(256 * 256)
        val dirty = intArrayOf(256, 256, -1, -1)
        assertFalse(heatmap.rasterizeSegment(-1000f, -1000f, -500f, -500f, 3f, scratch, dirty))
        assertEquals(0f, scratch[0], 0f)
        assertFalse(heatmap.rasterizeSegment(Float.NaN, 10f, 20f, 20f, 3f, scratch, dirty))
        assertEquals(1, PolylineHeatmapTileProvider.estimateMaxCorridorPassCount(listOf(listOf(LatLng(0.0, 0.0), LatLng(0.0, 0.0)))))

        // MapUtils: zero-density/sizeDp clamping, polar calculateOrthogonalLine, capped densifyPath
        val zeroDensityCtx = mockk<Context>(relaxed = true)
        val zeroRes = mockk<Resources>(relaxed = true)
        val zeroMetrics = DisplayMetrics().apply { density = 0f }
        every { zeroDensityCtx.resources } returns zeroRes
        every { zeroRes.displayMetrics } returns zeroMetrics
        every { zeroDensityCtx.getDrawable(any()) } returns null
        assertTrue(calculateOrthogonalLine(LatLng(90.0, 10.0), LatLng(90.0, 11.0)).isEmpty())
        val cappedZeroStep = densifyPath(listOf(LatLng(48.1, 11.5), LatLng(48.2, 11.6)), 0.0)
        assertEquals(2, cappedZeroStep.size)
        val cappedHugeJump = densifyPath(listOf(LatLng(48.1, 11.5), LatLng(-33.8, 151.2)), 5.0)
        assertTrue("densifyPath must cap huge gaps to prevent OOM (got ${cappedHugeJump.size})", cappedHugeJump.size <= 502)

        // WorkoutPhotoMapLayer: antimeridian lerp & circular-mean centroid
        val mid = lerpLatLng(LatLng(-17.5, 179.9), LatLng(-17.5, -179.9), 0.5)
        assertTrue("Expected antimeridian midpoint near ±180°, got ${mid.longitude}", abs(mid.longitude) > 179.9)
        val p1 = ResolvedWorkoutPhotoLocation(
            photo = WorkoutPhotoEntry(id = 1L, workoutId = 10L, filePath = "/tmp/1.jpg", takenAtMs = 1000L, latitude = -17.5, longitude = 179.9999),
            position = LatLng(-17.5, 179.9999),
            isInterpolated = false
        )
        val p2 = ResolvedWorkoutPhotoLocation(
            photo = WorkoutPhotoEntry(id = 2L, workoutId = 10L, filePath = "/tmp/2.jpg", takenAtMs = 2000L, latitude = -17.5, longitude = -179.9999),
            position = LatLng(-17.5, -179.9999),
            isInterpolated = false
        )
        val groups = groupColocatedWorkoutPhotos(listOf(p1, p2), clusterRadiusMeters = 100.0)
        assertEquals(1, groups.size)
        assertTrue("Cluster centroid must stay near ±180°, got ${groups.first().position.longitude}", abs(groups.first().position.longitude) > 179.9)
    }

    @Tst("TST-STB-053.3")
    @Test
    fun iconCachesAndClusterLruCache_recycleIntermediateBitmapsPreventDensityRaceAndTrimOnMemoryPressure() {
        val fakeDescriptor = mockk<BitmapDescriptor>(relaxed = true)
        val mockCtx = mockk<Context>(relaxed = true)
        val mockRes = mockk<Resources>(relaxed = true)
        val metrics = DisplayMetrics().apply { density = 2f; densityDpi = 320 }
        every { mockCtx.resources } returns mockRes
        every { mockRes.displayMetrics } returns metrics

        // 1. WorkoutPausePillIconCache recycles intermediate Bitmap on both success and failure
        var capturedPauseBmp: Bitmap? = null
        val pauseDesc = WorkoutPausePillIconCache.getOrCreate(
            context = mockCtx,
            pauseType = WorkoutPauseType.AUTO,
            durationLabel = "1:20",
            isDark = false,
            isSelected = false,
            descriptorFactory = { bmp ->
                capturedPauseBmp = bmp
                fakeDescriptor
            }
        )
        assertNotNull(pauseDesc)
        assertTrue("Pause pill intermediate Bitmap must be recycled after fromBitmap", capturedPauseBmp!!.isRecycled)

        // 2. RadarPassMarkerIconCache recycles intermediate Bitmap and blocks stale-density insert race
        var capturedRadarBmp: Bitmap? = null
        val staleDescriptor = mockk<BitmapDescriptor>(relaxed = true)
        val freshDescriptor = mockk<BitmapDescriptor>(relaxed = true)
        RadarPassMarkerIconCache.getOrCreate(
            context = mockCtx,
            colorCategory = RadarPassColorCategory.CLOSE_PASS,
            isLargeVehicle = false,
            zoomBucket = 2,
            descriptorFactory = { bmp ->
                capturedRadarBmp = bmp
                // Simulate concurrent density change while bitmap was rendering!
                metrics.densityDpi = 480
                RadarPassMarkerIconCache.getOrCreate(
                    context = mockCtx,
                    colorCategory = RadarPassColorCategory.LOW_SPEED,
                    isLargeVehicle = false,
                    zoomBucket = 1,
                    descriptorFactory = { freshDescriptor }
                )
                staleDescriptor
            }
        )
        assertTrue("Radar intermediate Bitmap must be recycled after fromBitmap", capturedRadarBmp!!.isRecycled)
        // Stale-density descriptor (320dpi) must NOT have been inserted into the 480dpi cache
        assertEquals(1, RadarPassMarkerIconCache.size())

        // 3. ClusterLatLngCache enforces <= 128 LRU cap and clears on MapMemoryTrimHelper trim/lowMemory
        for (i in 0 until 150) {
            val poly = PolyUtil.encode(listOf(LatLng(48.0 + i * 0.001, 11.0), LatLng(48.001 + i * 0.001, 11.001)))
            val cluster = WorkoutCluster(
                id = i.toLong(),
                name = "C$i",
                probableSportId = 1L,
                startLat = 48.0,
                startLng = 11.0,
                endLat = 48.001,
                endLng = 11.001,
                maxDispLat = 48.001,
                maxDispLng = 11.001,
                refDistance = 1000.0,
                hitCount = 2,
                bSportType = BSportType.BIKE,
                routePolyline = poly
            )
            assertNotNull(cluster.toMapCluster())
        }
        assertEquals(ClusterLatLngCache.MAX_ENTRIES, ClusterLatLngCache.size())

        MapMemoryTrimHelper.trimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        assertEquals(0, ClusterLatLngCache.size())
    }
}
