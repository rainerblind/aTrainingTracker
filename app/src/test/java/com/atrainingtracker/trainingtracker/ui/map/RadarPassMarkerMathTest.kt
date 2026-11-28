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

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.maps.model.BitmapDescriptor
import com.google.android.gms.maps.model.LatLng
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Unit & Robolectric verification suite for aftermarket radar map pass icons (`REQ-RAD-006`,
 * `REQ-TRK-073.5`, `TST-RAD-006`, `ATT-8735`, `ATT-9812`):
 * - Priority color resolution (Brown close pass -> Red -> Amber -> Green) & centralized [TTColor] tokens
 * - Zoom-out suppression (`currentZoom < 14.5f` -> `0` markers) & ~2x 5-bucket scaling (`16..36 dp`)
 * - Road/track heading `bearingDeg` computation, normalization, and `O(1)` streaming tangent tracker
 * - 1,500-pass viewport culling, antimeridian bounds safety & hysteresis stability
 * - Strictly bounded `O(1)` [RadarPassMarkerIconCache] reuse (`<= 40` bitmaps total; GPU rotation)
 * - Cockpit-aligned top-down sedan & articulated truck rendering (headlights top, taillights bottom,
 *   dual-contrast Light/Dark rims) & gitignored `Rule 8.5` visual preview PNG export
 */
// Linked test specs: TST-RAD-006
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "xxhdpi")
class RadarPassMarkerMathTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        RadarPassMarkerIconCache.clearForTesting()
    }

    @After
    fun tearDown() {
        RadarPassMarkerIconCache.clearForTesting()
    }

    @Test
    fun resolveRadarPassColorCategory_enforcesStrictPriorityAndThresholdBoundaries() {
        // 1. Close pass (Brown) takes strict highest priority over all speed tiers
        assertEquals(
            RadarPassColorCategory.CLOSE_PASS,
            resolveRadarPassColorCategory(approachSpeedMps = 3.0, passingDistanceM = 1.49, closePassThresholdM = 1.5f)
        )
        assertEquals(
            RadarPassColorCategory.CLOSE_PASS,
            resolveRadarPassColorCategory(approachSpeedMps = 10.0, passingDistanceM = 1.2, closePassThresholdM = 1.5f)
        )
        assertEquals(
            RadarPassColorCategory.CLOSE_PASS,
            resolveRadarPassColorCategory(approachSpeedMps = 25.0, passingDistanceM = 0.8, closePassThresholdM = 1.5f)
        )

        // Exact threshold equality (1.5 == 1.5) is NOT a close pass -> falls through to speed
        assertEquals(
            RadarPassColorCategory.HIGH_SPEED,
            resolveRadarPassColorCategory(approachSpeedMps = 15.0, passingDistanceM = 1.5, closePassThresholdM = 1.5f)
        )

        // 2. High closing speed (>= 15.0 m/s = 54 km/h) -> Red
        assertEquals(
            RadarPassColorCategory.HIGH_SPEED,
            resolveRadarPassColorCategory(approachSpeedMps = 15.0, passingDistanceM = null, closePassThresholdM = 1.5f)
        )
        assertEquals(
            RadarPassColorCategory.HIGH_SPEED,
            resolveRadarPassColorCategory(approachSpeedMps = 28.5, passingDistanceM = 2.4, closePassThresholdM = 1.5f)
        )

        // 3. Moderate closing speed ([7.0, 15.0) m/s) -> Orange / Amber
        assertEquals(
            RadarPassColorCategory.MODERATE_SPEED,
            resolveRadarPassColorCategory(approachSpeedMps = 7.0, passingDistanceM = null, closePassThresholdM = 1.5f)
        )
        assertEquals(
            RadarPassColorCategory.MODERATE_SPEED,
            resolveRadarPassColorCategory(approachSpeedMps = 14.99, passingDistanceM = 1.8, closePassThresholdM = 1.5f)
        )

        // 4. Low closing speed (< 7.0 m/s or null) -> Green
        assertEquals(
            RadarPassColorCategory.LOW_SPEED,
            resolveRadarPassColorCategory(approachSpeedMps = 6.99, passingDistanceM = null, closePassThresholdM = 1.5f)
        )
        assertEquals(
            RadarPassColorCategory.LOW_SPEED,
            resolveRadarPassColorCategory(approachSpeedMps = 0.0, passingDistanceM = 2.0, closePassThresholdM = 1.5f)
        )
        assertEquals(
            RadarPassColorCategory.LOW_SPEED,
            resolveRadarPassColorCategory(approachSpeedMps = null, passingDistanceM = null, closePassThresholdM = 1.5f)
        )

        // Centralized TTColor mapping & severity z-index hierarchy
        assertEquals(TTColor.RadarClosePassBrown, resolveRadarPassColor(RadarPassColorCategory.CLOSE_PASS))
        assertEquals(TTColor.RadarThreatRed, resolveRadarPassColor(RadarPassColorCategory.HIGH_SPEED))
        assertEquals(TTColor.RadarThreatAmber, resolveRadarPassColor(RadarPassColorCategory.MODERATE_SPEED))
        assertEquals(TTColor.RadarClearGreen, resolveRadarPassColor(RadarPassColorCategory.LOW_SPEED))

        assertTrue(
            resolveRadarPassZIndex(RadarPassColorCategory.LOW_SPEED) <
                resolveRadarPassZIndex(RadarPassColorCategory.MODERATE_SPEED)
        )
        assertTrue(
            resolveRadarPassZIndex(RadarPassColorCategory.MODERATE_SPEED) <
                resolveRadarPassZIndex(RadarPassColorCategory.HIGH_SPEED)
        )
        assertTrue(
            resolveRadarPassZIndex(RadarPassColorCategory.HIGH_SPEED) <
                resolveRadarPassZIndex(RadarPassColorCategory.CLOSE_PASS)
        )
    }

    @Test
    fun resolveRadarPassZoomBucket_hidesBelowThresholdAndScalesMonotonicallyDoubledSizes() {
        // Zoomed-out overview levels must return null (0 markers)
        listOf(-1f, 0f, 10f, 12f, 14.0f, 14.49f, Float.NaN, Float.NEGATIVE_INFINITY).forEach { z ->
            assertNull("Zoom $z must hide radar car icons", resolveRadarPassZoomBucket(z))
        }

        // Quantized buckets 0..4 across street-level zooms
        assertEquals(0, resolveRadarPassZoomBucket(14.5f))
        assertEquals(0, resolveRadarPassZoomBucket(15.49f))
        assertEquals(1, resolveRadarPassZoomBucket(15.5f))
        assertEquals(2, resolveRadarPassZoomBucket(16.5f))
        assertEquals(3, resolveRadarPassZoomBucket(17.5f))
        assertEquals(4, resolveRadarPassZoomBucket(18.5f))
        assertEquals(4, resolveRadarPassZoomBucket(21.0f))

        // ATT-9812: ~2x doubled sizes across 5 zoom buckets (16, 20, 24, 30, 36 dp)
        val sizes = (0 until RADAR_ZOOM_BUCKET_COUNT).map { resolveRadarPassIconSizeDp(it) }
        assertEquals(listOf(16, 20, 24, 30, 36), sizes)
        for (i in 1 until sizes.size) {
            assertTrue("Bucket $i size (${sizes[i]}dp) must exceed bucket ${i - 1} (${sizes[i - 1]}dp)", sizes[i] > sizes[i - 1])
        }

        // Top-down vehicle proportions: cars are taller than wide; trucks are longer & wider than cars
        sizes.forEach { sizeDp ->
            val carDims = resolveRadarPassIconDimensionsDp(sizeDp, isLargeVehicle = false)
            val truckDims = resolveRadarPassIconDimensionsDp(sizeDp, isLargeVehicle = true)
            assertEquals("Car height must match bucket sizeDp", sizeDp, carDims.heightDp)
            assertTrue("Car must be taller than wide (overhead perspective)", carDims.heightDp > carDims.widthDp)
            assertTrue("Truck must be longer than car", truckDims.heightDp > carDims.heightDp)
            assertTrue("Truck must be wider than car", truckDims.widthDp > carDims.widthDp)
        }
    }

    @Test
    fun computeRadarPassBearingDeg_andStreamTracker_orientAlongRoadAndFallbackDeterministically() {
        // Normalization edge cases
        assertEquals(0f, normalizeRadarPassBearingDeg(Float.NaN), 0.001f)
        assertEquals(0f, normalizeRadarPassBearingDeg(Float.POSITIVE_INFINITY), 0.001f)
        assertEquals(0f, normalizeRadarPassBearingDeg(-0.0f), 0.001f)
        assertEquals(0f, normalizeRadarPassBearingDeg(360f), 0.001f)
        assertEquals(270f, normalizeRadarPassBearingDeg(-90f), 0.001f)
        assertEquals(45f, normalizeRadarPassBearingDeg(405f), 0.001f)

        val origin = LatLng(48.1370, 11.5760)
        val north = LatLng(48.1380, 11.5760)
        val south = LatLng(48.1360, 11.5760)
        val east = LatLng(48.1370, 11.5775)
        val west = LatLng(48.1370, 11.5745)

        // Cardinal bearings (0° N, 90° E, 180° S, 270° W)
        assertEquals(0f, computeRadarPassBearingDeg(south, origin, north), 1.5f)
        assertEquals(90f, computeRadarPassBearingDeg(west, origin, east), 1.5f)
        assertEquals(180f, computeRadarPassBearingDeg(north, origin, south), 1.5f)
        assertEquals(270f, computeRadarPassBearingDeg(east, origin, west), 1.5f)

        // Single-sided fallbacks (first or last point of workout)
        assertEquals(90f, computeRadarPassBearingDeg(behind = null, current = origin, ahead = east), 1.5f)
        assertEquals(180f, computeRadarPassBearingDeg(behind = north, current = origin, ahead = null), 1.5f)

        // Sharp 180° U-turn where behind == ahead falls back to behind -> current rather than degenerate 0°
        assertEquals(90f, computeRadarPassBearingDeg(behind = west, current = origin, ahead = west), 1.5f)

        // Missing or identical adjacent GPS points -> deterministic 0f fallback
        assertEquals(0f, computeRadarPassBearingDeg(null, origin, null), 0.001f)
        assertEquals(0f, computeRadarPassBearingDeg(origin, origin, origin), 0.001f)

        // Streaming tracker resolves FIFO order, lookahead on first sample, behind on last sample, and ignores sub-meter jitter
        val resolved = mutableListOf<Pair<Int, Float>>()
        val tracker = RadarPassBearingStreamTracker<Int> { passId, bearingDeg ->
            resolved.add(passId to bearingDeg)
        }
        val track = listOf(
            LatLng(48.1370, 11.5760), // 0: start heading North
            LatLng(48.137001, 11.576001), // 1: stationary sub-meter GPS jitter
            LatLng(48.1372, 11.5760), // 2: North (~22m)
            LatLng(48.1374, 11.5760), // 3: North -> corner
            LatLng(48.1374, 11.5764), // 4: East (~30m)
            LatLng(48.1374, 11.5768)  // 5: East (end)
        )
        track.forEachIndexed { idx, pt ->
            if (idx == 0) tracker.recordPass(pt, 1) // First point -> needs lookahead (North ~0°)
            if (idx == 4) tracker.recordPass(pt, 2) // Mid Eastbound -> centered chord (East ~90°)
            if (idx == 5) tracker.recordPass(pt, 3) // Last point -> needs behind anchor (East ~90°)
            tracker.onGpsSample(pt)
        }
        tracker.finish()

        assertEquals(listOf(1, 2, 3), resolved.map { it.first })
        assertTrue("First pass should align North (~0°), actual=${resolved[0].second}", resolved[0].second < 5f || resolved[0].second > 355f)
        assertEquals(90f, resolved[1].second, 2.0f)
        assertEquals(90f, resolved[2].second, 2.0f)
    }

    @Test
    fun cullRadarPassMarkers_1500SyntheticPasses_emitsZeroWhenZoomedOutAndCullsToViewportWhenZoomedIn() {
        val passes = buildSyntheticRadarPasses(1500)

        // Zoomed-out overview levels emit strictly 0 markers
        assertEquals(0, cullRadarPassMarkers(passes, currentZoom = 12.0f, visibleBounds = null).size)
        assertEquals(0, cullRadarPassMarkers(passes, currentZoom = 14.0f, visibleBounds = null).size)
        assertEquals(0, cullRadarPassMarkers(passes, currentZoom = 14.49f, visibleBounds = null).size)

        // Zoomed-in with null pre-layout bounds enforces defensive cap (never dumps 1,500 unculled markers)
        assertEquals(0, cullRadarPassMarkers(passes, currentZoom = 16.5f, visibleBounds = null).size)

        // Zoomed-in street viewport (~1.5 km slice of 60 km route) culls > 90% of passes
        val streetBounds = MapViewportBounds(
            south = 48.200,
            west = 9.000,
            north = 48.215,
            east = 9.030
        )
        val culled = cullRadarPassMarkers(passes, currentZoom = 16.5f, visibleBounds = streetBounds, marginFraction = 0.25)
        assertTrue("Zoomed-in viewport must include passes on visible street", culled.isNotEmpty())
        assertTrue(
            "Viewport culling must drastically reduce 1,500 passes (actual=${culled.size})",
            culled.size < 120
        )
        val expanded = streetBounds.expandBy(0.25)
        assertTrue("Every culled marker must lie within expanded viewport", culled.all { expanded.contains(it.position) })

        // Antimeridian crossing viewport works cleanly (contains & containsBounds regression for Stage 6 Bounce 1)
        val antimeridian = MapViewportBounds(south = -10.0, west = 170.0, north = 10.0, east = -170.0)
        assertTrue(antimeridian.contains(LatLng(0.0, 179.8)))
        assertTrue(antimeridian.contains(LatLng(0.0, -179.8)))
        assertFalse(antimeridian.contains(LatLng(0.0, 0.0)))

        assertTrue(antimeridian.containsBounds(MapViewportBounds(-5.0, 175.0, 5.0, -175.0)))
        assertTrue(antimeridian.containsBounds(MapViewportBounds(-5.0, 172.0, 5.0, 178.0)))
        assertTrue(antimeridian.containsBounds(MapViewportBounds(-5.0, -178.0, 5.0, -172.0)))
        assertFalse(antimeridian.containsBounds(MapViewportBounds(-5.0, -175.0, 5.0, 175.0)))
        assertFalse(antimeridian.containsBounds(MapViewportBounds(-5.0, 165.0, 5.0, -175.0)))
        val nonCrossing = MapViewportBounds(south = -10.0, west = -175.0, north = 10.0, east = 175.0)
        assertFalse(nonCrossing.containsBounds(antimeridian))
        val fullGlobe = MapViewportBounds(south = -10.0, west = -180.0, north = 10.0, east = 180.0)
        assertTrue(fullGlobe.containsBounds(antimeridian))
    }

    @Test
    fun resolveBufferedViewportBounds_preservesIdentityOnMinorPanAndUpdatesOnEdgeOrZoomIn() {
        val initial = MapViewportBounds(48.10, 9.00, 48.12, 9.02)
        val buffered = resolveBufferedViewportBounds(null, initial, marginFraction = 0.25)
        assertNotNull(buffered)
        assertTrue(buffered!!.containsBounds(initial))

        // Small pan inside margin returns exact same instance (Compose Strong Skipping stays clean)
        val minorPan = MapViewportBounds(48.102, 9.002, 48.122, 9.022)
        val afterMinorPan = resolveBufferedViewportBounds(buffered, minorPan, marginFraction = 0.25)
        assertSame("Minor pan inside buffer must preserve bounds instance", buffered, afterMinorPan)

        // Pan beyond buffer refreshes bounds
        val farPan = MapViewportBounds(48.20, 9.10, 48.22, 9.12)
        val afterFarPan = resolveBufferedViewportBounds(buffered, farPan, marginFraction = 0.25)
        assertTrue(afterFarPan!!.containsBounds(farPan))
        assertFalse(afterFarPan == buffered)

        // Deep zoom-in (> 2.5x smaller span) tightens culling bounds immediately
        val zoomedIn = MapViewportBounds(48.108, 9.008, 48.112, 9.012)
        val afterZoomIn = resolveBufferedViewportBounds(buffered, zoomedIn, marginFraction = 0.25)
        assertTrue("Zoom-in must tighten oversized buffered bounds", afterZoomIn!!.latSpan < buffered.latSpan * 0.5)
    }

    @Test
    fun radarPassMarkerIconCache_1500PassesAcrossAllZoomsAndAngles_strictlyBoundedO1WithInstanceReuse() {
        val allocations = AtomicInteger(0)
        val factory: (Bitmap) -> BitmapDescriptor = {
            allocations.incrementAndGet()
            mockk(relaxed = true)
        }

        // Phase 1: 1,500 V1 car-only passes across all 4 color categories & 5 zoom buckets -> <= 20 bitmaps
        val firstCarDescriptor = RadarPassMarkerIconCache.getOrCreate(
            context, RadarPassColorCategory.LOW_SPEED, isLargeVehicle = false, zoomBucket = 2, descriptorFactory = factory
        )
        assertNotNull(firstCarDescriptor)

        for (i in 0 until 1500) {
            val category = RadarPassColorCategory.entries[i % RadarPassColorCategory.entries.size]
            val bucket = i % RADAR_ZOOM_BUCKET_COUNT
            val descriptor = RadarPassMarkerIconCache.getOrCreate(
                context, category, isLargeVehicle = false, zoomBucket = bucket, descriptorFactory = factory
            )
            assertNotNull(descriptor)
            if (category == RadarPassColorCategory.LOW_SPEED && bucket == 2) {
                assertSame("Cache must reuse identical BitmapDescriptor instance", firstCarDescriptor, descriptor)
            }
        }
        assertEquals("V1 car-only cache must allocate at most 4 * 5 = 20 bitmaps", 20, allocations.get())
        assertEquals(20, RadarPassMarkerIconCache.size())

        // Phase 2: Add V2 trucks across all colors & zoom buckets -> <= 40 bitmaps total (MAX_ENTRIES)
        for (i in 0 until 500) {
            val category = RadarPassColorCategory.entries[i % RadarPassColorCategory.entries.size]
            val bucket = i % RADAR_ZOOM_BUCKET_COUNT
            val descriptor = RadarPassMarkerIconCache.getOrCreate(
                context, category, isLargeVehicle = true, zoomBucket = bucket, descriptorFactory = factory
            )
            assertNotNull(descriptor)
        }
        assertEquals(RadarPassMarkerIconCache.MAX_ENTRIES, allocations.get())
        assertEquals(RadarPassMarkerIconCache.MAX_ENTRIES, RadarPassMarkerIconCache.size())
        assertTrue("Total cache ceiling must stay <= 40", RadarPassMarkerIconCache.size() <= 40)
    }

    @Test
    fun resolveStandardMarkerIdentityKey_preventsDuplicateTitleCollisionAndKeepsDragStable() {
        val m1 = LocationMarker(LatLng(48.137, 11.576), R.drawable.ic_place, title = "Vehicle Pass (36.0 km/h)", draggable = false)
        val m2 = LocationMarker(LatLng(48.138, 11.577), R.drawable.ic_place, title = "Vehicle Pass (36.0 km/h)", draggable = false)
        val m3SamePos = LocationMarker(LatLng(48.137, 11.576), R.drawable.ic_place, title = "Vehicle Pass (36.0 km/h)", draggable = false)

        val k1 = resolveStandardMarkerIdentityKey(m1, 0)
        val k2 = resolveStandardMarkerIdentityKey(m2, 1)
        val k3 = resolveStandardMarkerIdentityKey(m3SamePos, 2)

        assertFalse("Markers with identical title at different positions must have distinct keys", k1 == k2)
        assertFalse("Markers with identical title and position must still have distinct keys by index", k1 == k3)

        // Draggable marker preserves identity key across position updates during drag
        val dragBefore = LocationMarker(LatLng(48.137, 11.576), R.drawable.control_start, title = "Start", draggable = true)
        val dragAfter = dragBefore.copy(position = LatLng(48.140, 11.580))
        assertEquals(
            "Draggable marker identity key must stay stable across drag position changes",
            resolveStandardMarkerIdentityKey(dragBefore, 0),
            resolveStandardMarkerIdentityKey(dragAfter, 0)
        )
    }

    @Test
    fun renderRadarPassMarkerBitmap_topDownCarsAndTrucks_rendersCrispForwardAlignedIconsAndPreviewPng() {
        val density = context.resources.displayMetrics.density
        assertTrue("xxhdpi Robolectric test density expected >= 2.0", density >= 2f)

        val carDims24 = resolveRadarPassIconDimensionsDp(sizeDp = 24, isLargeVehicle = false)
        val truckDims24 = resolveRadarPassIconDimensionsDp(sizeDp = 24, isLargeVehicle = true)

        for (category in RadarPassColorCategory.entries) {
            val targetColor = resolveRadarPassColor(category).toArgb()
            val carBmp = renderRadarPassMarkerBitmap(context, category, isLargeVehicle = false, sizeDp = 24)
            val truckBmp = renderRadarPassMarkerBitmap(context, category, isLargeVehicle = true, sizeDp = 24)

            assertEquals((carDims24.widthDp * density).roundToInt(), carBmp.width)
            assertEquals((carDims24.heightDp * density).roundToInt(), carBmp.height)
            assertEquals((truckDims24.widthDp * density).roundToInt(), truckBmp.width)
            assertEquals((truckDims24.heightDp * density).roundToInt(), truckBmp.height)
            assertTrue("Truck bitmap must be taller than car bitmap", truckBmp.height > carBmp.height)

            assertTrue("Car ($category) must contain colored body pixels", countMatchingPixels(carBmp, targetColor) > 120)
            assertTrue("Truck ($category) must contain colored body pixels", countMatchingPixels(truckBmp, targetColor) > 200)
            assertTrue("Car ($category) must contain white halo pixels", countMatchingPixels(carBmp, TTColor.RadarMapIconOutlineLight.toArgb()) > 60)
            assertTrue("Truck ($category) must contain white halo pixels", countMatchingPixels(truckBmp, TTColor.RadarMapIconOutlineLight.toArgb()) > 90)
            assertTrue("Car ($category) must contain dark windshield pixels", countMatchingPixels(carBmp, TTColor.RadarTopDownWindshield.toArgb()) > 80)
            assertTrue("Truck ($category) must contain dark windshield pixels", countMatchingPixels(truckBmp, TTColor.RadarTopDownWindshield.toArgb()) > 30)

            // Verify forward-UP orientation (0 deg North): headlights concentrated in top half, taillights in bottom half
            val carHeadTop = countMatchingPixelsInRange(carBmp, TTColor.RadarTopDownHeadlight.toArgb(), 0, carBmp.height / 2, tolerance = 12)
            val carHeadBottom = countMatchingPixelsInRange(carBmp, TTColor.RadarTopDownHeadlight.toArgb(), carBmp.height / 2, carBmp.height, tolerance = 12)
            assertTrue(
                "Car ($category) headlights must be in top half (front=North, top=$carHeadTop, bottom=$carHeadBottom)",
                carHeadTop > 6 && carHeadTop > carHeadBottom * 3
            )
            if (category == RadarPassColorCategory.LOW_SPEED) {
                assertEquals("Green car bottom half must have zero headlight pixels", 0, carHeadBottom)
            }

            val carTailBottom = countMatchingPixelsInRange(carBmp, TTColor.RadarTopDownTaillight.toArgb(), carBmp.height / 2, carBmp.height, tolerance = 16)
            assertTrue("Car ($category) taillights must be in bottom half (rear=South, bottom=$carTailBottom)", carTailBottom > 6)

            val truckHeadTop = countMatchingPixelsInRange(truckBmp, TTColor.RadarTopDownHeadlight.toArgb(), 0, truckBmp.height / 3, tolerance = 12)
            val truckTailBottom = countMatchingPixelsInRange(truckBmp, TTColor.RadarTopDownTaillight.toArgb(), truckBmp.height * 2 / 3, truckBmp.height, tolerance = 16)
            assertTrue("Truck ($category) headlights must be in cab front (top third, top=$truckHeadTop)", truckHeadTop > 6)
            assertTrue("Truck ($category) taillights must be in trailer rear (bottom third, bottom=$truckTailBottom)", truckTailBottom > 6)
        }

        // Export Rule 8.5 visual preview PNG strictly to gitignored app/build/outputs/test-screenshots/
        val previewPng = generateVisualVerificationSheet(context, density)
        assertTrue("Visual preview PNG must exist and be non-empty", previewPng.exists() && previewPng.length() > 10_000L)
    }

    private fun buildSyntheticRadarPasses(count: Int): List<LocationMarker> {
        val list = ArrayList<LocationMarker>(count)
        for (i in 0 until count) {
            val lat = 48.000 + (i.toDouble() / count) * 0.54
            val lng = 9.000 + (i.toDouble() / count) * 0.08
            val category = RadarPassColorCategory.entries[i % RadarPassColorCategory.entries.size]
            val isLarge = i % 10 == 0
            list.add(
                LocationMarker(
                    position = LatLng(lat, lng),
                    iconResId = if (isLarge) R.drawable.ic_radar_map_truck else R.drawable.ic_radar_map_car,
                    title = "Vehicle Pass (36.0 km/h)",
                    rotation = 12f,
                    flat = true,
                    anchor = Offset(0.5f, 0.5f),
                    radarPass = RadarPassMarkerData(
                        passIndex = i + 1,
                        colorCategory = category,
                        isLargeVehicle = isLarge,
                        approachSpeedMps = 10.0,
                        bearingDeg = 12f
                    )
                )
            )
        }
        return list
    }

    private fun countMatchingPixels(bitmap: Bitmap, targetArgb: Int, tolerance: Int = 24): Int =
        countMatchingPixelsInRange(bitmap, targetArgb, 0, bitmap.height, tolerance)

    private fun countMatchingPixelsInRange(
        bitmap: Bitmap,
        targetArgb: Int,
        yStart: Int,
        yEnd: Int,
        tolerance: Int = 24
    ): Int {
        val tr = (targetArgb shr 16) and 0xFF
        val tg = (targetArgb shr 8) and 0xFF
        val tb = targetArgb and 0xFF
        var count = 0
        for (y in yStart.coerceAtLeast(0) until yEnd.coerceAtMost(bitmap.height)) {
            for (x in 0 until bitmap.width) {
                val p = bitmap.getPixel(x, y)
                val a = (p ushr 24) and 0xFF
                if (a < 200) continue
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                if (kotlin.math.abs(r - tr) <= tolerance &&
                    kotlin.math.abs(g - tg) <= tolerance &&
                    kotlin.math.abs(b - tb) <= tolerance
                ) {
                    count++
                }
            }
        }
        return count
    }

    /**
     * Generates a multi-panel visual verification PNG in gitignored
     * `app/build/outputs/test-screenshots/ATT-9812_radar_map_icons_preview.png` for `Rule 8.5`
     * inspection via `read_file`:
     * 1. Enlarged top-down sedan & articulated truck across all 4 color states on Light & Dark tiles.
     * 2. Road-heading rotation verification (`0°, 45°, 90°, 135°, 180°, 225°, 270°, 315°`) showing
     *    flat top-down cars & trucks aligned cleanly with road travel direction on Light & Dark tiles.
     * 3. True-to-scale (1:1 xxhdpi) ~2x doubled zoom buckets (`Zoom 13 [Hidden]` through `Zoom 19 [36 dp]`).
     */
    private fun generateVisualVerificationSheet(context: Context, density: Float): File {
        var dir = File(System.getProperty("user.dir") ?: ".")
        while (!File(dir, "app").exists() && dir.parentFile != null) {
            dir = dir.parentFile!!
        }
        val outFile = File(dir, "app/build/outputs/test-screenshots/ATT-9812_radar_map_icons_preview.png")
        outFile.parentFile?.mkdirs()

        val width = 1360
        val height = 1480
        val sheet = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(0xFFF6F7F9.toInt())

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF1B1B1F.toInt()
            textSize = 28f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF44474F.toInt()
            textSize = 18f
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF1B1B1F.toInt()
            textSize = 16f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val darkLabelPaint = Paint(labelPaint).apply { color = 0xFFE3E2E6.toInt() }
        val darkSub = Paint(subPaint).apply { color = 0xFFC4C6D0.toInt() }

        canvas.drawText("ATT-9812: Top-Down Cockpit Radar Map Icons (~2x Scale + Road-Heading Rotation)", 36f, 48f, titlePaint)
        canvas.drawText("Priority: 1. Brown Close Pass  |  2. Red >= 54 km/h  |  3. Amber 25-54 km/h  |  4. Green < 25 km/h  |  GPU flat=true rotation", 36f, 78f, subPaint)

        val categories = listOf(
            RadarPassColorCategory.LOW_SPEED to "Green (< 7 m/s)",
            RadarPassColorCategory.MODERATE_SPEED to "Amber (7-15 m/s)",
            RadarPassColorCategory.HIGH_SPEED to "Red (>= 15 m/s)",
            RadarPassColorCategory.CLOSE_PASS to "Brown (Close Pass)"
        )

        // Panel 1: Light & Dark Top-Down Car & Truck Enlarged Gallery
        drawGalleryPanel(canvas, context, RectF(36f, 102f, 666f, 512f), categories, isDark = false, subPaint, labelPaint)
        drawGalleryPanel(canvas, context, RectF(694f, 102f, 1324f, 512f), categories, isDark = true, darkSub, darkLabelPaint)

        // Panel 2: Road-Heading Rotation Panel (8 bearings across 360 deg on Light & Dark)
        canvas.drawText("Road-Heading Rotation Verification (flat = true, rotation = bearingDeg, nose aligned with road arrow)", 36f, 558f, titlePaint)
        drawRotationPanel(canvas, context, RectF(36f, 578f, 666f, 898f), isDark = false, subPaint, labelPaint)
        drawRotationPanel(canvas, context, RectF(694f, 578f, 1324f, 898f), isDark = true, darkSub, darkLabelPaint)

        // Panel 3: True-to-Scale (~2x Doubled) Zoom Buckets on Light & Dark Eastbound Road (rotation = 90 deg)
        canvas.drawText("True-to-Scale (xxhdpi 1:1) Doubled Zoom Buckets (16–36 dp Car / 21–47 dp Truck, Eastbound 90°)", 36f, 944f, titlePaint)
        val zoomSamples = listOf(
            Triple(13.0f, 10f, "Zoom 13\nHidden (0)"),
            Triple(15.0f, 18f, "Zoom 15\n16 dp car"),
            Triple(16.0f, 24f, "Zoom 16\n20 dp car"),
            Triple(17.0f, 30f, "Zoom 17\n24 dp car"),
            Triple(18.0f, 38f, "Zoom 18\n30 dp car"),
            Triple(19.0f, 48f, "Zoom 19\n36 dp car")
        )
        val colW = 208f
        zoomSamples.forEachIndexed { idx, (zoom, roadDp, caption) ->
            val left = 36f + idx * (colW + 8f)
            val lightRect = RectF(left, 966f, left + colW, 1176f)
            val darkRect = RectF(left, 1190f, left + colW, 1400f)
            drawZoomRoadStrip(canvas, context, lightRect, zoom, roadDp * density, isDark = false)
            drawZoomRoadStrip(canvas, context, darkRect, zoom, roadDp * density, isDark = true)
            val lines = caption.split("\n")
            canvas.drawText(lines[0], left + colW / 2f, 1432f, labelPaint)
            canvas.drawText(lines[1], left + colW / 2f, 1456f, subPaint.apply { textAlign = Paint.Align.CENTER })
            subPaint.textAlign = Paint.Align.LEFT
        }

        FileOutputStream(outFile).use { fos ->
            sheet.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
        return outFile
    }

    private fun drawGalleryPanel(
        canvas: Canvas,
        context: Context,
        rect: RectF,
        categories: List<Pair<RadarPassColorCategory, String>>,
        isDark: Boolean,
        headerPaint: Paint,
        captionPaint: Paint
    ) {
        drawMapTileBackdrop(canvas, rect, isDark)
        val modeName = if (isDark) "Dark / AMOLED Map Tile" else "Light Map Tile"
        canvas.drawText("$modeName — Top-Down Car (top) & Articulated Truck (bottom)", rect.left + 20f, rect.top + 30f, headerPaint)
        categories.forEachIndexed { idx, (cat, label) ->
            val cx = rect.left + 86f + idx * 152f
            val carBmp = renderRadarPassMarkerBitmap(context, cat, isLargeVehicle = false, sizeDp = 36)
            val truckBmp = renderRadarPassMarkerBitmap(context, cat, isLargeVehicle = true, sizeDp = 36)
            val carW = (carBmp.width * 0.92f).roundToInt()
            val carH = (carBmp.height * 0.92f).roundToInt()
            val truckW = (truckBmp.width * 0.92f).roundToInt()
            val truckH = (truckBmp.height * 0.92f).roundToInt()
            canvas.drawBitmap(carBmp, null, Rect((cx - carW / 2f).roundToInt(), (rect.top + 56f).roundToInt(), (cx + carW / 2f).roundToInt(), (rect.top + 56f + carH).roundToInt()), null)
            canvas.drawBitmap(truckBmp, null, Rect((cx - truckW / 2f).roundToInt(), (rect.top + 190f).roundToInt(), (cx + truckW / 2f).roundToInt(), (rect.top + 190f + truckH).roundToInt()), null)
            canvas.drawText(label, cx, rect.bottom - 18f, captionPaint)
        }
    }

    private fun drawRotationPanel(
        canvas: Canvas,
        context: Context,
        rect: RectF,
        isDark: Boolean,
        headerPaint: Paint,
        captionPaint: Paint
    ) {
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDark) 0xFF14181F.toInt() else 0xFFEAECEF.toInt()
        }
        canvas.drawRoundRect(rect, 16f, 16f, bg)
        canvas.drawText(if (isDark) "Dark Mode — 8 Compass Road Bearings" else "Light Mode — 8 Compass Road Bearings", rect.left + 20f, rect.top + 28f, headerPaint)

        val roadCasing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDark) 0xFF232830.toInt() else 0xFFD0D5DD.toInt()
            strokeWidth = 46f
            strokeCap = Paint.Cap.ROUND
        }
        val roadFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDark) 0xFF343B46.toInt() else 0xFFFFFFFF.toInt()
            strokeWidth = 42f
            strokeCap = Paint.Cap.ROUND
        }
        val routePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDark) TTColor.DarkMapTrackCyan.toArgb() else TTColor.RouteSelected.toArgb()
            strokeWidth = 6f
            strokeCap = Paint.Cap.ROUND
        }

        val samples = listOf(
            Triple(0f, RadarPassColorCategory.LOW_SPEED, false),
            Triple(45f, RadarPassColorCategory.MODERATE_SPEED, false),
            Triple(90f, RadarPassColorCategory.HIGH_SPEED, false),
            Triple(135f, RadarPassColorCategory.CLOSE_PASS, true),
            Triple(180f, RadarPassColorCategory.LOW_SPEED, false),
            Triple(225f, RadarPassColorCategory.MODERATE_SPEED, true),
            Triple(270f, RadarPassColorCategory.HIGH_SPEED, false),
            Triple(315f, RadarPassColorCategory.CLOSE_PASS, false)
        )

        samples.forEachIndexed { idx, (bearing, cat, isTruck) ->
            val col = idx % 4
            val row = idx / 4
            val cx = rect.left + 82f + col * 154f
            val cy = rect.top + 104f + row * 136f
            val rad = Math.toRadians(bearing.toDouble())
            val dx = sin(rad).toFloat() * 44f
            val dy = -cos(rad).toFloat() * 44f

            canvas.drawLine(cx - dx, cy - dy, cx + dx, cy + dy, roadCasing)
            canvas.drawLine(cx - dx, cy - dy, cx + dx, cy + dy, roadFill)
            canvas.drawLine(cx - dx, cy - dy, cx + dx, cy + dy, routePaint)

            // Small forward direction arrowhead at leading tip of road segment
            val tipX = cx + dx
            val tipY = cy + dy
            val backX = -sin(rad).toFloat()
            val backY = cos(rad).toFloat()
            val perpX = cos(rad).toFloat()
            val perpY = sin(rad).toFloat()
            canvas.drawLine(tipX, tipY, tipX + backX * 10f + perpX * 6f, tipY + backY * 10f + perpY * 6f, routePaint)
            canvas.drawLine(tipX, tipY, tipX + backX * 10f - perpX * 6f, tipY + backY * 10f - perpY * 6f, routePaint)

            val bmp = renderRadarPassMarkerBitmap(context, cat, isLargeVehicle = isTruck, sizeDp = 24)
            canvas.save()
            canvas.translate(cx, cy)
            canvas.rotate(bearing)
            canvas.drawBitmap(bmp, -bmp.width / 2f, -bmp.height / 2f, null)
            canvas.restore()

            val tag = if (isTruck) "${bearing.toInt()}° Truck" else "${bearing.toInt()}° Car"
            canvas.drawText(tag, cx, cy + 62f, captionPaint)
        }
    }

    private fun drawMapTileBackdrop(canvas: Canvas, rect: RectF, isDark: Boolean) {
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDark) 0xFF1B2028.toInt() else 0xFFEAECEF.toInt()
        }
        canvas.drawRoundRect(rect, 16f, 16f, bg)

        val roadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDark) 0xFF343B46.toInt() else 0xFFFFFFFF.toInt()
            strokeWidth = 68f
        }
        val roadCasingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDark) 0xFF232830.toInt() else 0xFFD0D5DD.toInt()
            strokeWidth = 72f
        }
        val routePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDark) TTColor.DarkMapTrackCyan.toArgb() else TTColor.RouteSelected.toArgb()
            strokeWidth = 10f
        }

        // Vertical Northbound roads under each column so front-UP vehicles sit cleanly on the road
        for (idx in 0 until 4) {
            val cx = rect.left + 86f + idx * 152f
            canvas.drawLine(cx, rect.top + 44f, cx, rect.bottom - 44f, roadCasingPaint)
            canvas.drawLine(cx, rect.top + 44f, cx, rect.bottom - 44f, roadPaint)
            canvas.drawLine(cx, rect.top + 44f, cx, rect.bottom - 44f, routePaint)
        }
    }

    private fun drawZoomRoadStrip(
        canvas: Canvas,
        context: Context,
        rect: RectF,
        zoom: Float,
        roadWidthPx: Float,
        isDark: Boolean
    ) {
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDark) 0xFF181C22.toInt() else 0xFFECEFF1.toInt()
        }
        canvas.drawRoundRect(rect, 12f, 12f, bg)

        val cy = rect.centerY()
        val laneOffset = rect.height() * 0.24f
        val laneYs = floatArrayOf(cy - laneOffset, cy + laneOffset)
        val casingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDark) 0xFF262B34.toInt() else 0xFFCFD8DC.toInt()
            strokeWidth = roadWidthPx + 4f
        }
        val roadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDark) 0xFF374151.toInt() else 0xFFFFFFFF.toInt()
            strokeWidth = roadWidthPx
        }
        val routePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDark) TTColor.DarkMapTrackCyan.toArgb() else TTColor.RouteSelected.toArgb()
            strokeWidth = 6f
        }
        laneYs.forEach { laneY ->
            canvas.drawLine(rect.left + 6f, laneY, rect.right - 6f, laneY, casingPaint)
            canvas.drawLine(rect.left + 6f, laneY, rect.right - 6f, laneY, roadPaint)
            canvas.drawLine(rect.left + 6f, laneY, rect.right - 6f, laneY, routePaint)
        }

        val bucket = resolveRadarPassZoomBucket(zoom)
        if (bucket == null) {
            val hiddenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (isDark) 0xFF9E9E9E.toInt() else 0xFF616161.toInt()
                textSize = 15f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("(0 radar icons)", rect.centerX(), rect.bottom - 12f, hiddenPaint)
            return
        }

        val sizeDp = resolveRadarPassIconSizeDp(bucket)
        val lanes = listOf(
            Triple(RadarPassColorCategory.HIGH_SPEED, false, laneYs[0]),
            Triple(RadarPassColorCategory.CLOSE_PASS, true, laneYs[1])
        )
        lanes.forEach { (cat, isTruck, laneY) ->
            val bmp = renderRadarPassMarkerBitmap(context, cat, isLargeVehicle = isTruck, sizeDp = sizeDp)
            canvas.save()
            canvas.translate(rect.centerX(), laneY)
            canvas.rotate(90f)
            canvas.drawBitmap(bmp, -bmp.width / 2f, -bmp.height / 2f, null)
            canvas.restore()
        }
    }
}
