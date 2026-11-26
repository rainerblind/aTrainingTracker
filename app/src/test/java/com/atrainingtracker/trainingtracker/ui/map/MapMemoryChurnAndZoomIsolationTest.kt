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

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.atrainingtracker.banalservice.BSportType
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.MarkerState
import com.google.maps.android.compose.rememberUpdatedMarkerState
import org.junit.Assert.assertEquals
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
 * Behavioral Compose and JVM regression tests for map camera-animation recomposition isolation,
 * decoration geometry memoization, and in-place user-location marker state updates
 * (`REQ-STB-027.1`, `REQ-STB-027.2`, `TST-STB-027.1`, `TST-STB-027.2`, `ATT-9734`).
 */
// Linked test specs: TST-STB-027, TST-STB-027.1, TST-STB-027.2
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MapMemoryChurnAndZoomIsolationTest {

    @get:Rule
    val composeRule = createComposeRule()

    // Linked test specs: TST-STB-027.1
    @Test
    fun quantizeMapZoomForLayers_preservesThresholdsAndGuardsNonFiniteValues() {
        assertEquals(0f, quantizeMapZoomForLayers(Float.NaN), 0f)
        assertEquals(0f, quantizeMapZoomForLayers(Float.POSITIVE_INFINITY), 0f)
        assertEquals(0f, quantizeMapZoomForLayers(Float.NEGATIVE_INFINITY), 0f)

        // Exact 0.25f step quantization preserves every MapLayers and radar zoom threshold.
        assertEquals(13.0f, quantizeMapZoomForLayers(13.0f), 0f)
        assertEquals(13.25f, quantizeMapZoomForLayers(13.26f), 0f)
        assertTrue(quantizeMapZoomForLayers(13.26f) > 13f)
        assertEquals(14.5f, quantizeMapZoomForLayers(14.62f), 0f)
        assertEquals(0, resolveRadarPassZoomBucket(quantizeMapZoomForLayers(14.62f)))
        assertEquals(15.5f, quantizeMapZoomForLayers(15.5f), 0f)
        assertEquals(15.75f, quantizeMapZoomForLayers(15.80f), 0f)
        assertTrue(quantizeMapZoomForLayers(15.80f) > 15.5f)
        assertEquals(16.25f, quantizeMapZoomForLayers(16.49f), 0f)
        assertTrue(quantizeMapZoomForLayers(16.49f) > 16f)
        assertEquals(17.25f, quantizeMapZoomForLayers(17.30f), 0f)
        assertTrue(quantizeMapZoomForLayers(17.30f) > 17f)
        assertEquals(16, quantizeMapZoomForLayers(16.99f).toInt())
    }

    // Linked test specs: TST-STB-027.1
    @Test
    fun derivedQuantizedZoom_triggersZeroRecompositionsAcross100ConstantZoomPanFrames() {
        var cameraPosition by mutableStateOf(
            CameraPosition.Builder()
                .target(LatLng(48.1351, 11.5820))
                .zoom(16.0f)
                .bearing(0f)
                .build()
        )
        var recompositionCount = 0
        var lastObservedZoom = -1f

        composeRule.setContent {
            val currentZoom by remember {
                derivedStateOf { quantizeMapZoomForLayers(cameraPosition.zoom) }
            }
            recompositionCount++
            lastObservedZoom = currentZoom
        }

        composeRule.waitForIdle()
        assertEquals(1, recompositionCount)
        assertEquals(16.0f, lastObservedZoom, 0f)

        // Simulate 100 Follow-Me VSync animation frames panning & rotating at constant zoom 16.0f
        // (including sub-step micro-jitter within [16.0f, 16.24f)).
        for (frame in 1..100) {
            composeRule.runOnIdle {
                cameraPosition = CameraPosition.Builder()
                    .target(LatLng(48.1351 + frame * 0.0001, 11.5820 + frame * 0.0001))
                    .zoom(16.0f + (frame % 20) * 0.01f)
                    .bearing((frame * 3.5f) % 360f)
                    .build()
            }
        }
        composeRule.waitForIdle()
        assertEquals(
            "Constant-zoom pan/bearing frames must trigger zero recompositions",
            1,
            recompositionCount
        )

        // Crossing a 0.25f zoom boundary recomposes exactly once.
        composeRule.runOnIdle {
            cameraPosition = CameraPosition.Builder()
                .target(LatLng(48.15, 11.60))
                .zoom(16.30f)
                .bearing(90f)
                .build()
        }
        composeRule.waitForIdle()
        assertEquals(2, recompositionCount)
        assertEquals(16.25f, lastObservedZoom, 0f)
    }

    // Linked test specs: TST-STB-027.1
    @Test
    fun computeDirectionArrowsAndSegmentEndLines_memoizeCleanlyAndHandleShortPaths() {
        assertTrue(computeDirectionArrows(emptyList(), 10).isEmpty())
        assertTrue(computeDirectionArrows(listOf(PathPoint(0.0, LatLng(48.0, 11.0), 500.0)), 10).isEmpty())
        assertTrue(computeDirectionArrows(listOf(PathPoint(0.0, LatLng(48.0, 11.0), 500.0), PathPoint(10.0, LatLng(48.001, 11.0), 500.0)), 0).isEmpty())
        assertNull(computeSegmentEndLines(List(5) { i -> PathPoint(i * 10.0, LatLng(48.0 + i * 0.0001, 11.0), 500.0) }))

        val path = List(45) { i ->
            PathPoint(i * 10.0, LatLng(48.10 + i * 0.0002, 11.50 + i * 0.0001), 520.0)
        }
        val arrowsStep20 = computeDirectionArrows(path, 20)
        assertEquals(3, arrowsStep20.size) // indices 0, 20, 40
        assertEquals((path[0].latLng.latitude + path[1].latLng.latitude) / 2.0, arrowsStep20[0].position.latitude, 1e-9)

        val endLines = computeSegmentEndLines(path)
        assertNotNull(endLines)
        assertEquals(path.first().latLng, endLines!!.startPoint)
        assertEquals(path.last().latLng, endLines.endPoint)
        assertEquals(2, endLines.startLine.size)
        assertEquals(2, endLines.endLine.size)

        // Verify Compose remember(path, step) reuses identical geometry across parent recompositions.
        var tick by mutableStateOf(0)
        var computeCalls = 0
        var lastArrowsRef: List<DirectionArrowPlacement>? = null
        var firstArrowsRef: List<DirectionArrowPlacement>? = null

        composeRule.setContent {
            val ignoredTick = tick
            val arrows = remember(path, 20) {
                computeCalls++
                computeDirectionArrows(path, 20)
            }
            if (firstArrowsRef == null) firstArrowsRef = arrows
            lastArrowsRef = arrows
            assertTrue(ignoredTick >= 0)
        }

        for (i in 1..25) {
            composeRule.runOnIdle { tick = i }
        }
        composeRule.waitForIdle()
        assertEquals(1, computeCalls)
        assertSame(firstArrowsRef, lastArrowsRef)
    }

    // Linked test specs: TST-STB-027.2
    @Test
    fun rememberUpdatedMarkerState_mutatesPositionInPlaceAcross1HzGpsUpdatesWithoutChurningRevision() {
        var currentLocation by mutableStateOf(LatLng(48.1351, 11.5820))
        val observedStates = mutableListOf<MarkerState>()

        composeRule.setContent {
            val markerState = rememberUpdatedMarkerState(position = currentLocation)
            observedStates.add(markerState)
        }

        composeRule.waitForIdle()
        assertEquals(1, observedStates.size)
        val initialInstance = observedStates.first()

        // Simulate 30 sequential 1-Hz GPS updates.
        for (sec in 1..30) {
            val nextLoc = LatLng(48.1351 + sec * 0.0001, 11.5820 + sec * 0.00005)
            composeRule.runOnIdle { currentLocation = nextLoc }
            composeRule.waitForIdle()
            assertSame(
                "1-Hz GPS ticks must mutate the same MarkerState instance in place",
                initialInstance,
                observedStates.last()
            )
            assertEquals(nextLoc, initialInstance.position)
        }

        // Verify MapContentScopeImpl contentRevision only advances when collect() is actually invoked.
        val scope = MapContentScopeImpl(
            zoomFocus = MapZoomFocus.FOLLOW_ME,
            primaryColor = androidx.compose.ui.graphics.Color.Cyan,
            context = androidx.test.core.app.ApplicationProvider.getApplicationContext(),
            directionIcons = Triple(null, null, null),
            bSportType = BSportType.BIKE
        )
        val rev1 = scope.collect { liveTrack(listOf(LatLng(48.1351, 11.5820))) }
        assertEquals(1L, rev1)
    }
}
