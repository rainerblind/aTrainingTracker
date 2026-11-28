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

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.atrainingtracker.banalservice.BSportType
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral JVM & Compose verification tests for viewport culling, Null-Island coordinate guards,
 * direction-arrow capping, and Compose `key(arrow.position)` slot stability
 * (`REQ-STB-028.2`, `TST-STB-028.2`, `ATT-9827`).
 */
// Linked test specs: TST-STB-028, TST-STB-028.2
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MapOverlayViewportCullingTest {

    @get:Rule
    val composeRule = createComposeRule()

    // Linked test specs: TST-STB-028.2
    @Test
    fun mapViewportBoundsIntersects_handlesStandardDisjointTouchingAntimeridianAndNonFinite() {
        val munich = MapViewportBounds(south = 48.0, west = 11.4, north = 48.3, east = 11.8)

        // Overlapping
        assertTrue(munich.intersects(48.1, 11.5, 48.2, 11.7))
        // Touching edge
        assertTrue(munich.intersects(48.3, 11.8, 48.5, 12.0))
        // Disjoint north/south/east/west
        assertFalse(munich.intersects(49.0, 11.5, 49.5, 11.7))
        assertFalse(munich.intersects(47.0, 11.5, 47.5, 11.7))
        assertFalse(munich.intersects(48.1, 12.0, 48.2, 12.5))
        assertFalse(munich.intersects(48.1, 10.0, 48.2, 11.0))

        // Antimeridian viewport (west=170 -> east=-170)
        val pacific = MapViewportBounds(south = -20.0, west = 170.0, north = 20.0, east = -170.0)
        assertTrue(pacific.intersects(-5.0, 175.0, 5.0, 179.0))
        assertTrue(pacific.intersects(-5.0, -178.0, 5.0, -172.0))
        assertTrue(pacific.intersects(-5.0, 178.0, 5.0, -178.0))
        assertFalse(pacific.intersects(-5.0, 10.0, 5.0, 20.0))

        // Non-finite fallback returns true safely
        assertTrue(munich.intersects(Double.NaN, 11.5, 48.2, 11.7))
    }

    // Linked test specs: TST-STB-028.2
    @Test
    fun resolveViewportBounds_rejectsNullIslandAndInvertedBoundsAndFallsBackToLatLngs() {
        // 1. Valid O(1) bounds are returned directly without scanning points
        val fastSegment = MapSegment(
            stravaId = 1L,
            name = "Fast Bounds",
            bSportType = BSportType.BIKE,
            path = emptyList(),
            minLat = 48.10,
            minLng = 11.50,
            maxLat = 48.20,
            maxLng = 11.60
        )
        assertEquals(MapViewportBounds(48.10, 11.50, 48.20, 11.60), fastSegment.resolveViewportBounds())

        // 2. Null-Island (0.0, 0.0) stored bounds fall back to valid latLngs (skipping Null-Island vertices)
        val nullIslandSegment = MapSegment(
            stravaId = 2L,
            name = "Corrupt Null-Island",
            bSportType = BSportType.BIKE,
            path = listOf(
                PathPoint(0.0, LatLng(0.0, 0.0), 0.0),
                PathPoint(100.0, LatLng(48.12, 11.52), 520.0),
                PathPoint(200.0, LatLng(48.14, 11.55), 540.0)
            ),
            minLat = 0.0,
            minLng = 0.0,
            maxLat = 0.0,
            maxLng = 0.0
        )
        assertEquals(MapViewportBounds(48.12, 11.52, 48.14, 11.55), nullIslandSegment.resolveViewportBounds())

        // 3. Inverted minLat > maxLat falls back to latLngs
        val invertedSegment = MapSegment(
            stravaId = 3L,
            name = "Inverted",
            bSportType = BSportType.BIKE,
            path = listOf(PathPoint(0.0, LatLng(47.5, 10.5), 700.0)),
            minLat = 49.0,
            minLng = 11.0,
            maxLat = 47.0,
            maxLng = 12.0
        )
        assertEquals(MapViewportBounds(47.5, 10.5, 47.5, 10.5), invertedSegment.resolveViewportBounds())

        // 4. Legitimate equator (0.0, 11.5) and prime-meridian (48.0, 0.0) coordinates are NOT rejected
        val equatorRoute = MapRoute(
            id = 4L,
            name = "Equator",
            isSelected = false,
            bSportType = BSportType.BIKE,
            path = listOf(PathPoint(0.0, LatLng(0.0, 11.5), 100.0)),
            minLat = 0.0,
            minLng = 11.5,
            maxLat = 0.0,
            maxLng = 11.5
        )
        assertNotNull(equatorRoute.resolveViewportBounds())

        // 5. All Null-Island vertices yield null (triggering safe render fallback)
        val allZeroSegment = MapSegment(
            stravaId = 5L,
            name = "Only Null Island",
            bSportType = BSportType.BIKE,
            path = listOf(PathPoint(0.0, LatLng(0.0, 0.0), 0.0))
        )
        assertNull(allZeroSegment.resolveViewportBounds())
    }

    // Linked test specs: TST-STB-028.2
    @Test
    fun shouldRenderPathAndClimbHighlight_cullsOffScreenButKeepsActiveRouteAndNullBoundsFallback() {
        val viewport = MapViewportBounds(south = 48.10, west = 11.50, north = 48.20, east = 11.65)

        val localSegment = MapSegment(
            stravaId = 10L,
            name = "Local",
            bSportType = BSportType.BIKE,
            path = listOf(PathPoint(0.0, LatLng(48.15, 11.55), 500.0)),
            minLat = 48.15,
            minLng = 11.55,
            maxLat = 48.16,
            maxLng = 11.56
        )
        val distantSegment = MapSegment(
            stravaId = 11L,
            name = "Berlin",
            bSportType = BSportType.BIKE,
            path = listOf(PathPoint(0.0, LatLng(52.52, 13.40), 50.0)),
            minLat = 52.50,
            minLng = 13.38,
            maxLat = 52.55,
            maxLng = 13.45
        )
        val distantInactiveRoute = MapRoute(
            id = 20L,
            name = "Far Route",
            isSelected = true,
            bSportType = BSportType.BIKE,
            path = listOf(PathPoint(0.0, LatLng(52.52, 13.40), 50.0)),
            minLat = 52.50,
            minLng = 13.38,
            maxLat = 52.55,
            maxLng = 13.45,
            isActiveNavigation = false
        )
        val distantActiveRoute = distantInactiveRoute.copy(id = 21L, isActiveNavigation = true)

        assertTrue(shouldRenderPathInViewport(localSegment, viewport))
        assertFalse(shouldRenderPathInViewport(distantSegment, viewport))
        assertFalse(shouldRenderPathInViewport(distantInactiveRoute, viewport))
        assertTrue(
            "Active navigated route must never be culled",
            shouldRenderPathInViewport(distantActiveRoute, viewport)
        )

        // null visibleBounds falls back to rendering everything
        assertTrue(shouldRenderPathInViewport(distantSegment, null))
        assertTrue(shouldRenderPathInViewport(distantInactiveRoute, null))

        // Climb highlights
        assertTrue(shouldRenderClimbHighlightInViewport(listOf(LatLng(48.12, 11.52), LatLng(48.14, 11.58)), viewport))
        assertFalse(shouldRenderClimbHighlightInViewport(listOf(LatLng(46.0, 9.0), LatLng(46.1, 9.1)), viewport))
        assertTrue(shouldRenderClimbHighlightInViewport(listOf(LatLng(46.0, 9.0), LatLng(46.1, 9.1)), null))
    }

    // Linked test specs: TST-STB-028.2
    @Test
    fun filterVisibleDirectionArrows_cullsOffScreenAndCapsAt30PerPath() {
        val arrows = List(200) { i ->
            DirectionArrowPlacement(
                position = LatLng(48.0 + i * 0.002, 11.5),
                bearing = 0f
            )
        }

        // Viewport covers first 100 arrows -> thinned to <= 30
        val viewport = MapViewportBounds(south = 48.0, west = 11.4, north = 48.20, east = 11.6)
        val filtered = filterVisibleDirectionArrows(arrows, viewport)
        assertTrue("Filtered arrow count must be <= 30 (was ${filtered.size})", filtered.size <= 30)
        assertTrue(
            "Every filtered arrow must lie inside visibleBounds",
            filtered.all { viewport.contains(it.position) }
        )

        // Even with null bounds, arrow count is capped at <= 30
        val uncappedBoundsResult = filterVisibleDirectionArrows(arrows, null)
        assertTrue(uncappedBoundsResult.size <= MAX_VISIBLE_DIRECTION_ARROWS_PER_PATH)
        assertTrue(uncappedBoundsResult.isNotEmpty())
    }

    // Linked test specs: TST-STB-028.2
    @Test
    fun keyedDirectionArrows_preserveSurvivingMarkerSlotsWhenLeadingArrowsPanOut() {
        val allArrows = List(6) { i ->
            DirectionArrowPlacement(position = LatLng(48.10 + i * 0.01, 11.55), bearing = i * 10f)
        }
        var activeBounds by mutableStateOf(
            MapViewportBounds(south = 48.09, west = 11.50, north = 48.16, east = 11.60)
        )
        val createdCount = mutableMapOf<LatLng, Int>()
        val disposedCount = mutableMapOf<LatLng, Int>()

        composeRule.setContent {
            val visible = filterVisibleDirectionArrows(allArrows, activeBounds)
            visible.forEach { arrow ->
                key(arrow.position) {
                    DisposableEffect(arrow.position) {
                        createdCount[arrow.position] = (createdCount[arrow.position] ?: 0) + 1
                        onDispose {
                            disposedCount[arrow.position] = (disposedCount[arrow.position] ?: 0) + 1
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()
        assertEquals(6, createdCount.size)

        // Pan north so leading arrows 0 and 1 leave viewport, while 2..5 remain inside
        composeRule.runOnIdle {
            activeBounds = MapViewportBounds(south = 48.115, west = 11.50, north = 48.18, east = 11.60)
        }
        composeRule.waitForIdle()

        // Leading arrows 0 and 1 were disposed
        assertEquals(1, disposedCount[allArrows[0].position])
        assertEquals(1, disposedCount[allArrows[1].position])

        // Surviving arrows 2..5 were NEVER recreated or disposed during pan!
        for (i in 2..5) {
            assertEquals("Surviving arrow $i must stay created once", 1, createdCount[allArrows[i].position])
            assertNull("Surviving arrow $i must not be disposed on pan", disposedCount[allArrows[i].position])
        }
    }
}
