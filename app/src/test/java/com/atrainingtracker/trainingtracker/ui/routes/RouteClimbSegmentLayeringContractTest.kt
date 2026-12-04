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
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.atrainingtracker.trainingtracker.ui.routes

import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.MapCluster
import com.atrainingtracker.trainingtracker.ui.map.MapRoute
import com.atrainingtracker.trainingtracker.ui.map.MapSegment
import com.atrainingtracker.trainingtracker.ui.map.MapStyle
import com.atrainingtracker.trainingtracker.ui.map.MapTrack
import com.atrainingtracker.trainingtracker.ui.map.MapVisualization
import com.atrainingtracker.trainingtracker.ui.map.OFFLINE_BASE_TILE_Z_INDEX
import com.atrainingtracker.trainingtracker.ui.map.TrackType
import com.atrainingtracker.trainingtracker.ui.map.resolveMappablePathStrokeStyle
import com.google.android.gms.maps.model.Dash
import com.google.android.gms.maps.model.Gap
import com.google.android.gms.maps.model.PatternItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Modifier

/**
 * Architectural and behavioral contract tests for multi-tier map polyline layering:
 * solid climb overlay above route line and two-layer X-Ray z-index sandwich for Strava segments
 * across Google Maps & Offline OpenStreetMap with anti-double-darkening alpha handling
 * (`REQ-UI-319`, `TST-UI-279`, `ATT-2864`, `ATT-10019`).
 */
class RouteClimbSegmentLayeringContractTest {

    /**
     * TST-UI-279.1: Complete Z-Index sandwich hierarchy across Offline OSM tiles, Heatmaps/Geofences,
     * Segment Base, Routes, Tracks, Clusters, Climbs, Segment Overlay, Track Overlay, and User Location.
     */
    @Test
    fun testMapVisualizationAndStyleConstants_zIndexHierarchy() {
        assertTrue(
            "OFFLINE_BASE_TILE_Z_INDEX ($OFFLINE_BASE_TILE_Z_INDEX) must be strictly less than Heatmap/Geofence (0f)",
            OFFLINE_BASE_TILE_Z_INDEX < 0f
        )
        assertTrue(
            "Heatmap/Geofence (0f) must be strictly less than SEGMENT_BASE_Z_INDEX (${MapVisualization.SEGMENT_BASE_Z_INDEX})",
            0f < MapVisualization.SEGMENT_BASE_Z_INDEX
        )
        assertTrue(
            "SEGMENT_BASE_Z_INDEX (${MapVisualization.SEGMENT_BASE_Z_INDEX}) must be strictly less than ROUTE_UNSELECTED_Z_INDEX (${MapVisualization.ROUTE_UNSELECTED_Z_INDEX})",
            MapVisualization.SEGMENT_BASE_Z_INDEX < MapVisualization.ROUTE_UNSELECTED_Z_INDEX
        )
        assertTrue(
            "ROUTE_UNSELECTED_Z_INDEX (${MapVisualization.ROUTE_UNSELECTED_Z_INDEX}) must be strictly less than TRACK_BASE_Z_INDEX (${MapVisualization.TRACK_BASE_Z_INDEX})",
            MapVisualization.ROUTE_UNSELECTED_Z_INDEX < MapVisualization.TRACK_BASE_Z_INDEX
        )
        assertTrue(
            "TRACK_BASE_Z_INDEX (${MapVisualization.TRACK_BASE_Z_INDEX}) must be strictly less than CLUSTER_Z_INDEX (${MapVisualization.CLUSTER_Z_INDEX})",
            MapVisualization.TRACK_BASE_Z_INDEX < MapVisualization.CLUSTER_Z_INDEX
        )
        assertTrue(
            "CLUSTER_Z_INDEX (${MapVisualization.CLUSTER_Z_INDEX}) must be strictly less than ROUTE_BASE_Z_INDEX (${MapVisualization.ROUTE_BASE_Z_INDEX})",
            MapVisualization.CLUSTER_Z_INDEX < MapVisualization.ROUTE_BASE_Z_INDEX
        )
        assertTrue(
            "ROUTE_BASE_Z_INDEX (${MapVisualization.ROUTE_BASE_Z_INDEX}) must be strictly less than ROUTE_OVERLAY_Z_INDEX (${MapVisualization.ROUTE_OVERLAY_Z_INDEX})",
            MapVisualization.ROUTE_BASE_Z_INDEX < MapVisualization.ROUTE_OVERLAY_Z_INDEX
        )
        assertTrue(
            "ROUTE_OVERLAY_Z_INDEX (${MapVisualization.ROUTE_OVERLAY_Z_INDEX}) must be strictly less than ROUTE_ACTIVE_BASE_Z_INDEX (${MapVisualization.ROUTE_ACTIVE_BASE_Z_INDEX})",
            MapVisualization.ROUTE_OVERLAY_Z_INDEX < MapVisualization.ROUTE_ACTIVE_BASE_Z_INDEX
        )
        assertTrue(
            "ROUTE_ACTIVE_BASE_Z_INDEX (${MapVisualization.ROUTE_ACTIVE_BASE_Z_INDEX}) must be strictly less than ROUTE_ACTIVE_OVERLAY_Z_INDEX (${MapVisualization.ROUTE_ACTIVE_OVERLAY_Z_INDEX})",
            MapVisualization.ROUTE_ACTIVE_BASE_Z_INDEX < MapVisualization.ROUTE_ACTIVE_OVERLAY_Z_INDEX
        )
        assertTrue(
            "ROUTE_ACTIVE_OVERLAY_Z_INDEX (${MapVisualization.ROUTE_ACTIVE_OVERLAY_Z_INDEX}) must be strictly less than CLIMB_Z_INDEX (${MapVisualization.CLIMB_Z_INDEX})",
            MapVisualization.ROUTE_ACTIVE_OVERLAY_Z_INDEX < MapVisualization.CLIMB_Z_INDEX
        )
        assertTrue(
            "CLIMB_Z_INDEX (${MapVisualization.CLIMB_Z_INDEX}) must be strictly less than SEGMENT_Z_INDEX (${MapVisualization.SEGMENT_Z_INDEX})",
            MapVisualization.CLIMB_Z_INDEX < MapVisualization.SEGMENT_Z_INDEX
        )
        assertTrue(
            "SEGMENT_Z_INDEX (${MapVisualization.SEGMENT_Z_INDEX}) must be strictly less than TRACK_OVERLAY_Z_INDEX (${MapVisualization.TRACK_OVERLAY_Z_INDEX})",
            MapVisualization.SEGMENT_Z_INDEX < MapVisualization.TRACK_OVERLAY_Z_INDEX
        )
        assertTrue(
            "TRACK_OVERLAY_Z_INDEX (${MapVisualization.TRACK_OVERLAY_Z_INDEX}) must be strictly less than USER_LOCATION_Z_INDEX (${MapVisualization.USER_LOCATION_Z_INDEX})",
            MapVisualization.TRACK_OVERLAY_Z_INDEX < MapVisualization.USER_LOCATION_Z_INDEX
        )

        assertEquals("SEGMENT_BASE_Z_INDEX must be 4.0f", 4.0f, MapVisualization.SEGMENT_BASE_Z_INDEX, 0.001f)
        assertEquals("ROUTE_BASE_Z_INDEX must be 20.0f", 20.0f, MapVisualization.ROUTE_BASE_Z_INDEX, 0.001f)
        assertEquals("ROUTE_OVERLAY_Z_INDEX must be 22.0f", 22.0f, MapVisualization.ROUTE_OVERLAY_Z_INDEX, 0.001f)
        assertEquals("ROUTE_ACTIVE_BASE_Z_INDEX must be 24.0f", 24.0f, MapVisualization.ROUTE_ACTIVE_BASE_Z_INDEX, 0.001f)
        assertEquals("ROUTE_ACTIVE_OVERLAY_Z_INDEX must be 26.0f", 26.0f, MapVisualization.ROUTE_ACTIVE_OVERLAY_Z_INDEX, 0.001f)
        assertEquals("CLIMB_Z_INDEX must be 28.0f", 28.0f, MapVisualization.CLIMB_Z_INDEX, 0.001f)
        assertEquals("CLIMB_WIDTH must be 10.0f", 10.0f, MapVisualization.CLIMB_WIDTH, 0.001f)
        assertEquals("SEGMENT_Z_INDEX must be 30.0f", 30.0f, MapVisualization.SEGMENT_Z_INDEX, 0.001f)
        assertEquals("SEGMENT_DASH_LENGTH must be 20.0f", 20.0f, MapVisualization.SEGMENT_DASH_LENGTH, 0.001f)
        assertEquals("SEGMENT_GAP_LENGTH must be 15.0f", 15.0f, MapVisualization.SEGMENT_GAP_LENGTH, 0.001f)

        // MapStyle defaults
        val defaultStyle = MapStyle()
        assertEquals("MapStyle segmentBaseZIndex must be 4f", 4f, defaultStyle.segmentBaseZIndex, 0.001f)
        assertEquals("MapStyle routeOverlayZIndex must be 22f", 22f, defaultStyle.routeOverlayZIndex, 0.001f)
        assertEquals("MapStyle routeActiveBaseZIndex must be 24f", 24f, defaultStyle.routeActiveBaseZIndex, 0.001f)
        assertEquals("MapStyle routeActiveOverlayZIndex must be 26f", 26f, defaultStyle.routeActiveOverlayZIndex, 0.001f)
        assertEquals("MapStyle climbZIndex must be 28f", 28f, defaultStyle.climbZIndex, 0.001f)
        assertEquals("MapStyle climbWidth must be 10f", 10f, defaultStyle.climbWidth, 0.001f)
        assertEquals("MapStyle segmentZIndex must be 30f", 30f, defaultStyle.segmentZIndex, 0.001f)
        assertEquals("MapStyle segmentDashLength must be 20f", 20f, defaultStyle.segmentDashLength, 0.001f)
        assertEquals("MapStyle segmentGapLength must be 15f", 15f, defaultStyle.segmentGapLength, 0.001f)
    }

    /**
     * TST-UI-279.2: MapSegment defaults to the two-layer X-Ray sandwich (`baseZ = 4f`, `overlayZ = 30f`,
     * singleton `SEGMENT_DASH_PATTERN`), while explicit `isDashed = false` stays single-layer solid.
     */
    @Test
    fun testMapSegment_twoLayerXRaySandwichAndComplementaryPatternContract() {
        val defaultSegment = MapSegment(
            stravaId = 1001L,
            name = "Default X-Ray Segment",
            bSportType = BSportType.BIKE,
            path = emptyList()
        )
        assertTrue("isDashed must default to true for universal two-layer X-Ray sandwich", defaultSegment.isDashed)
        assertEquals(
            "Default X-Ray segment base zIndex must sit at SEGMENT_BASE_Z_INDEX (4f)",
            MapVisualization.SEGMENT_BASE_Z_INDEX,
            defaultSegment.zIndex,
            0.001f
        )
        assertEquals(
            "Default X-Ray segment overlayZIndex must sit at SEGMENT_Z_INDEX (30f)",
            MapVisualization.SEGMENT_Z_INDEX,
            defaultSegment.overlayZIndex ?: -1f,
            0.001f
        )
        val pattern = defaultSegment.pattern
        assertSame("Dashed segment pattern must reuse singleton SEGMENT_DASH_PATTERN", MapVisualization.SEGMENT_DASH_PATTERN, pattern)
        assertNotNull(pattern)
        assertEquals(2, pattern!!.size)
        assertEquals(MapVisualization.SEGMENT_DASH_LENGTH, (pattern[0] as Dash).length, 0.001f)
        assertEquals(MapVisualization.SEGMENT_GAP_LENGTH, (pattern[1] as Gap).length, 0.001f)

        // Complementary inverse-dash pattern matches exact period (20f + 15f = 35f)
        val inversePattern = MapVisualization.SEGMENT_INVERSE_DASH_PATTERN
        assertEquals(2, inversePattern.size)
        val invGap = inversePattern[0] as? Gap
        val invDash = inversePattern[1] as? Dash
        assertNotNull("First inverse pattern item must be Gap", invGap)
        assertNotNull("Second inverse pattern item must be Dash", invDash)
        assertEquals(MapVisualization.SEGMENT_DASH_LENGTH, invGap!!.length, 0.001f)
        assertEquals(MapVisualization.SEGMENT_GAP_LENGTH, invDash!!.length, 0.001f)

        // Explicit solid-only fallback (`isDashed = false`)
        val solidOnlySegment = MapSegment(
            stravaId = 1002L,
            name = "Explicit Solid Segment",
            bSportType = BSportType.BIKE,
            path = emptyList(),
            isDashed = false
        )
        assertFalse(solidOnlySegment.isDashed)
        assertNull("Explicit solid-only segment must have null pattern", solidOnlySegment.pattern)
        assertNull("Explicit solid-only segment must have null overlayZIndex", solidOnlySegment.overlayZIndex)
        assertEquals(MapVisualization.SEGMENT_Z_INDEX, solidOnlySegment.zIndex, 0.001f)
    }

    /**
     * TST-UI-279.3: ClimbHighlightData z-index and MapContentScope climb rendering.
     */
    @Test
    fun testClimbHighlightData_zIndexAndMapContentScopeContract() {
        val clazz = Class.forName("com.atrainingtracker.trainingtracker.ui.map.MapContentScopeImpl\$ClimbHighlightData")
        assertNotNull("MapContentScopeImpl\$ClimbHighlightData class must exist", clazz)

        val fieldNames = clazz.declaredFields.map { it.name }
        assertTrue("ClimbHighlightData must declare zIndex field", fieldNames.contains("zIndex"))
        assertTrue("ClimbHighlightData must declare width field", fieldNames.contains("width"))
        assertTrue("ClimbHighlightData must declare path field", fieldNames.contains("path"))
        assertTrue("ClimbHighlightData must declare color field", fieldNames.contains("color"))

        assertEquals("CLIMB_Z_INDEX must be 28.0f", 28.0f, MapVisualization.CLIMB_Z_INDEX, 0.001f)
        assertEquals("CLIMB_WIDTH must be 10.0f", 10.0f, MapVisualization.CLIMB_WIDTH, 0.001f)
    }

    /**
     * TST-UI-279.4: Anti-double-darkening stroke style resolution & Porter-Duff pixel compositing
     * proof for opaque (`1.0f`) and semi-transparent contextual (`0.5f`, `0.2f`) segments across both
     * bare stretches and stretches overlapping a route, climb, or workout track.
     */
    @Tst("TST-UI-279")
    @Test
    fun testMapLayers_twoLayerXRaySandwichAndAntiDoubleDarkeningContract() {
        val mapLayersClass = Class.forName("com.atrainingtracker.trainingtracker.ui.map.MapLayersKt")
        assertNotNull("MapLayersKt class must exist", mapLayersClass)
        assertNotNull(
            "XRayPolyline composable must be declared in MapLayersKt",
            mapLayersClass.declaredMethods.find { it.name.startsWith("XRayPolyline") }
        )

        val routeScreenClass = Class.forName("com.atrainingtracker.trainingtracker.ui.routes.RouteOnMapScreenKt")
        assertNotNull(
            "RouteOnMapScreen composable must be declared and public",
            routeScreenClass.declaredMethods.find {
                it.name.startsWith("RouteOnMapScreen") && Modifier.isPublic(it.modifiers)
            }
        )

        val xRaySegment = MapSegment(
            stravaId = 2001L,
            name = "Partial-Overlap Segment",
            bSportType = BSportType.BIKE,
            path = emptyList()
        )
        val solidOnlySegment = xRaySegment.copy(stravaId = 2002L, isDashed = false)

        // 1. Opaque segment (alpha = 1.0f): solid base (4f) + dashed overlay (30f) -> zero seams, zero double-darkening
        val opaqueStyle = resolveMappablePathStrokeStyle(xRaySegment, alpha = 1.0f)
        assertTrue("Opaque X-Ray segment must render base layer", opaqueStyle.hasSolidBase)
        assertNull("Opaque X-Ray segment must use continuous solid base (null pattern)", opaqueStyle.basePattern)
        assertSame(MapVisualization.SEGMENT_DASH_PATTERN, opaqueStyle.overlayPattern)

        // 2. Semi-transparent contextual segments (alpha = 0.5f and 0.2f): complementary inverse-dash base + dashed overlay
        for (contextualAlpha in listOf(0.5f, 0.2f)) {
            val ctxStyle = resolveMappablePathStrokeStyle(xRaySegment, alpha = contextualAlpha)
            assertTrue("Contextual X-Ray segment must render base layer", ctxStyle.hasSolidBase)
            assertSame(
                "Contextual X-Ray segment (alpha=$contextualAlpha) must use SEGMENT_INVERSE_DASH_PATTERN on base to prevent double-darkening",
                MapVisualization.SEGMENT_INVERSE_DASH_PATTERN,
                ctxStyle.basePattern
            )
            assertSame(
                "Contextual X-Ray segment (alpha=$contextualAlpha) must use SEGMENT_DASH_PATTERN on overlay",
                MapVisualization.SEGMENT_DASH_PATTERN,
                ctxStyle.overlayPattern
            )

            // Verify Porter-Duff SrcOver pixel compositing across every pixel in a full 35px period:
            // - Over bare map (nothing between 4f and 30f): EVERY pixel composites to exact opacity `contextualAlpha` (never 0.75f!)
            // - Over an opaque Route (20f) / Climb (28f) / Track (12f): dash pixels [0..20) show overlay, gap pixels [20..35) show 0% orange (100% pure underlying path)
            val periodPx = (MapVisualization.SEGMENT_DASH_LENGTH + MapVisualization.SEGMENT_GAP_LENGTH).toInt()
            for (px in 0 until periodPx) {
                val basePainted = isPixelPainted(ctxStyle.basePattern, px.toFloat() + 0.5f)
                val overlayPainted = isPixelPainted(ctxStyle.overlayPattern, px.toFloat() + 0.5f)
                assertTrue(
                    "Base and overlay must be strictly complementary (XOR) at px=$px",
                    basePainted xor overlayPainted
                )

                // Bare stretch compositing: SrcOver of base then overlay
                var bareAlpha = 0f
                if (basePainted) bareAlpha = srcOverAlpha(contextualAlpha, bareAlpha)
                if (overlayPainted) bareAlpha = srcOverAlpha(contextualAlpha, bareAlpha)
                assertEquals(
                    "Bare pixel px=$px must have exact uniform opacity $contextualAlpha (zero double-darkening)",
                    contextualAlpha,
                    bareAlpha,
                    1e-5f
                )

                // Overlapping stretch compositing: base (4f) is occluded by opaque route/climb/track (10f..28f)
                val overlapSegmentAlpha = if (overlayPainted) contextualAlpha else 0f
                if (px < MapVisualization.SEGMENT_DASH_LENGTH.toInt()) {
                    assertEquals("Dash pixel px=$px over route must show overlay", contextualAlpha, overlapSegmentAlpha, 1e-5f)
                } else {
                    assertEquals("Gap pixel px=$px over route must expose 100% pure underlying path", 0f, overlapSegmentAlpha, 1e-5f)
                }
            }
        }

        // 3. Explicit solid-only segment (`isDashed = false`) renders solid base with null overlay pattern
        val solidPrimary = resolveMappablePathStrokeStyle(solidOnlySegment, alpha = 1.0f)
        assertTrue(solidPrimary.hasSolidBase)
        assertNull(solidPrimary.basePattern)
        assertNull(solidPrimary.overlayPattern)

        // 4. Non-segment paths (MapRoute, MapTrack, MapCluster) preserve solid base and alpha-gated pattern
        val route = MapRoute(id = 1L, name = "R", isSelected = true, bSportType = BSportType.BIKE, path = emptyList())
        val routePrimary = resolveMappablePathStrokeStyle(route, alpha = 1.0f)
        assertTrue(routePrimary.hasSolidBase)
        assertNull(routePrimary.basePattern)
        assertSame(MapVisualization.ROUTE_DASH_PATTERN, routePrimary.overlayPattern)
        assertNull(resolveMappablePathStrokeStyle(route, alpha = 0.5f).overlayPattern)

        val track = MapTrack(id = 1L, type = TrackType.BEST, bSportType = BSportType.BIKE, path = emptyList())
        assertTrue(resolveMappablePathStrokeStyle(track, alpha = 1.0f).hasSolidBase)
        assertNull(resolveMappablePathStrokeStyle(track, alpha = 1.0f).basePattern)
        assertSame(MapVisualization.TRACK_BEST_PATTERN, resolveMappablePathStrokeStyle(track, alpha = 1.0f).overlayPattern)

        val cluster = MapCluster(id = 1L, name = "C", bSportType = BSportType.BIKE, hitCount = 3, refDistance = 1000.0)
        assertTrue(resolveMappablePathStrokeStyle(cluster, alpha = 1.0f).hasSolidBase)
        assertNull(resolveMappablePathStrokeStyle(cluster, alpha = 1.0f).basePattern)
        assertNull(resolveMappablePathStrokeStyle(cluster, alpha = 1.0f).overlayPattern)
    }

    /**
     * TST-UI-279.5: RouteOnMapScreen background path filtering suppresses hidden/matched/disabled
     * segments while preserving two-layer X-Ray sandwich segments (`zIndex = 4f`, `overlayZIndex = 30f`).
     */
    @Test
    fun testRouteOnMapScreen_backgroundSegmentFilteringPreservesTwoLayerXRaySandwich() {
        val matchedSeg = MapSegment(stravaId = 101L, name = "Matched", bSportType = BSportType.BIKE, path = emptyList())
        val unmatchedSeg = MapSegment(stravaId = 102L, name = "Partial / Off-Route", bSportType = BSportType.BIKE, path = emptyList())
        val hiddenSeg = MapSegment(stravaId = 103L, name = "Hidden", bSportType = BSportType.BIKE, path = emptyList())
        val bgRoute = MapRoute(id = 201L, name = "Nearby Route", isSelected = false, bSportType = BSportType.BIKE, path = emptyList())

        val visible = resolveRouteVisibleBackgroundPaths(
            backgroundPaths = listOf(matchedSeg, unmatchedSeg, hiddenSeg, bgRoute),
            isSegmentsLayerEnabled = true,
            hiddenSegmentIds = setOf(103L),
            matchedSegmentIds = setOf(101L)
        )
        assertEquals(listOf(unmatchedSeg, bgRoute), visible)
        val renderedBgSeg = visible.filterIsInstance<MapSegment>().single()
        assertTrue(renderedBgSeg.isDashed)
        assertEquals(MapVisualization.SEGMENT_BASE_Z_INDEX, renderedBgSeg.zIndex, 0.001f)
        assertEquals(MapVisualization.SEGMENT_Z_INDEX, renderedBgSeg.overlayZIndex ?: -1f, 0.001f)

        val segmentsDisabled = resolveRouteVisibleBackgroundPaths(
            backgroundPaths = listOf(matchedSeg, unmatchedSeg, hiddenSeg, bgRoute),
            isSegmentsLayerEnabled = false,
            hiddenSegmentIds = emptySet(),
            matchedSegmentIds = setOf(101L)
        )
        assertEquals(listOf(bgRoute), segmentsDisabled)
    }

    private fun isPixelPainted(pattern: List<PatternItem>?, posPx: Float): Boolean {
        if (pattern == null) return true
        var period = 0f
        for (item in pattern) {
            period += when (item) {
                is Dash -> item.length
                is Gap -> item.length
                else -> 0f
            }
        }
        if (period <= 0f) return true
        var cursor = posPx % period
        for (item in pattern) {
            val len = when (item) {
                is Dash -> item.length
                is Gap -> item.length
                else -> 0f
            }
            if (cursor < len) return item is Dash
            cursor -= len
        }
        return false
    }

    private fun srcOverAlpha(srcAlpha: Float, dstAlpha: Float): Float =
        srcAlpha + dstAlpha * (1f - srcAlpha)
}
