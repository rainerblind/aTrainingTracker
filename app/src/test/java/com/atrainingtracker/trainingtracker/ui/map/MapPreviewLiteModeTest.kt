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
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.GoogleMapOptions
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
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
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Robolectric Compose UI & unit tests verifying Google Maps Lite Mode configuration
 * ([createLiteModeMapOptions]), camera estimation ([estimateInitialCameraPosition]), safe bounds
 * padding/application ([resolveSafeBoundsPaddingPx], [applyPreviewBoundsToMap]), and interactive
 * [PathPreviewMap] click/long-click dispatch (REQ-STB-010, TST-STB-010, ATT-1246; REQ-UI-2824.2).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class MapPreviewLiteModeTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    @Tst("TST-UI-2824.2")
    fun testGoogleMapOptions_liteModeFlagAndHelper() {
        val options = GoogleMapOptions().liteMode(true)
        assertEquals(true, options.liteMode)

        val interactiveOptions = GoogleMapOptions()
        assertFalse(interactiveOptions.liteMode == true)

        val cam = CameraPosition.fromLatLngZoom(LatLng(48.1351, 11.5820), 14f)
        val helperOptions = createLiteModeMapOptions(cam)
        assertEquals(true, helperOptions.liteMode)
        assertEquals(cam, helperOptions.camera)

        val noCamOptions = createLiteModeMapOptions(null)
        assertEquals(true, noCamOptions.liteMode)
        assertNull(noCamOptions.camera)
    }

    @Test
    @Tst("TST-UI-2824.2")
    fun testPathPreviewMap_rendersInspectionCanvasAndDispatchesClickAndLongClick() {
        val sampleTrack = MapTrack(
            id = 1L,
            type = TrackType.BEST,
            bSportType = BSportType.BIKE,
            path = listOf(
                PathPoint(0.0, LatLng(48.1351, 11.5820), 520.0),
                PathPoint(400.0, LatLng(48.1390, 11.5860), 535.0)
            )
        )
        var clickCount = 0
        var longClickCount = 0

        composeRule.setContent {
            ATrainingTrackerTheme {
                CompositionLocalProvider(LocalInspectionMode provides true) {
                    PathPreviewMap(
                        path = sampleTrack,
                        modifier = Modifier
                            .size(180.dp, 120.dp)
                            .testTag("lite_preview_map"),
                        onMapClick = { clickCount++ },
                        onMapLongClick = { longClickCount++ }
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("lite_preview_map").performTouchInput {
            click(Offset(width * 0.5f, height * 0.5f))
        }
        composeRule.waitForIdle()
        assertEquals(1, clickCount)

        composeRule.onNodeWithTag("lite_preview_map").performTouchInput {
            longClick(Offset(width * 0.5f, height * 0.5f))
        }
        composeRule.waitForIdle()
        assertEquals(1, longClickCount)
    }

    @Test
    @Tst("TST-UI-2824.2")
    fun testPreviewBoundsAndCameraEstimation_clampZoomAndPaddingSafely() {
        val bounds = LatLngBounds(LatLng(48.1300, 11.5750), LatLng(48.1400, 11.5900))
        val cam = estimateInitialCameraPosition(bounds, widthDp = 320f, heightDp = 180f, paddingPx = 20, density = 2f)
        assertTrue("Estimated zoom (${cam.zoom}) must stay within [1f, 17f]", cam.zoom in MIN_ESTIMATED_ZOOM..MAX_ESTIMATED_ZOOM)
        assertTrue("Estimated center must lie inside bounds", bounds.contains(cam.target))

        // Single-point bounds resolve to SINGLE_POINT_DEFAULT_ZOOM (15f)
        val singleBounds = LatLngBounds(LatLng(48.1351, 11.5820), LatLng(48.1351, 11.5820))
        val singleCam = estimateInitialCameraPosition(singleBounds)
        assertEquals(SINGLE_POINT_DEFAULT_ZOOM, singleCam.zoom, 1e-4f)

        // Padding clamps safely to < half of smallest container dimension
        assertEquals(9, resolveSafeBoundsPaddingPx(widthPx = 20, heightPx = 100, requestedPaddingPx = 40))
        assertEquals(0, resolveSafeBoundsPaddingPx(widthPx = 0, heightPx = 100, requestedPaddingPx = 40))

        // applyPreviewBoundsToMap dispatches moveBounds for multi-point and moveCamera for single-point
        var movedBoundsPadding = -1
        val multiApplied = applyPreviewBoundsToMap(
            resolvedBounds = bounds,
            initialCameraPosition = cam,
            containerSize = IntSize(200, 120),
            boundsPaddingPx = 20,
            moveBounds = { _, _, _, pad -> movedBoundsPadding = pad },
            moveCamera = {}
        )
        assertTrue(multiApplied)
        assertEquals(20, movedBoundsPadding)

        var movedSingleZoom = -1f
        val singleApplied = applyPreviewBoundsToMap(
            resolvedBounds = singleBounds,
            initialCameraPosition = singleCam,
            containerSize = IntSize(200, 120),
            boundsPaddingPx = 20,
            moveBounds = { _, _, _, _ -> },
            moveCamera = { movedSingleZoom = it.zoom }
        )
        assertTrue(singleApplied)
        assertEquals(SINGLE_POINT_DEFAULT_ZOOM, movedSingleZoom, 1e-4f)
    }

    @Test
    @Tst("TST-UI-2824.2")
    fun testBoundsBuilder_forLiteModePreviewCamera() {
        val start = LatLng(48.1351, 11.5820)
        val apex = LatLng(48.1400, 11.5900)
        val end = LatLng(48.1300, 11.5750)

        val boundsBuilder = LatLngBounds.Builder()
        boundsBuilder.include(start)
        boundsBuilder.include(apex)
        boundsBuilder.include(end)

        val bounds = boundsBuilder.build()
        assertNotNull(bounds)
        assertTrue(bounds.southwest.latitude <= 48.1300)
        assertTrue(bounds.northeast.latitude >= 48.1400)
        assertTrue(bounds.southwest.longitude <= 11.5750)
        assertTrue(bounds.northeast.longitude >= 11.5900)
    }
}
