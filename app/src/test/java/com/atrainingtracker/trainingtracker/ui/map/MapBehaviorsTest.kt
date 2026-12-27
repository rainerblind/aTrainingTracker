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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.testing.Tst
import com.google.android.gms.maps.CameraUpdate
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.maps.android.compose.CameraPositionState
import io.mockk.coJustRun
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.spyk
import io.mockk.unmockkAll
import kotlinx.coroutines.CancellationException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Robolectric Compose UI & unit tests for [MapBehaviors] camera lifecycle,
 * [MapBoundsController] composition, safe-viewport margins, bearing wrap math, and Follow-Me
 * speed-dependent zoom calculation (REQ-MAP-059.2 / TST-MAP-061.3 / TST-MAP-062; REQ-UI-2824.2).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MapBehaviorsTest {

    @get:Rule
    val composeRule = createComposeRule()

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    @Tst("TST-UI-2824.2", "TST-MAP-062")
    fun testMapBoundsController_ignoresNullIslandAndFitsExplicitBoundsViaMoveAndAnimate() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        mockkStatic(CameraUpdateFactory::class)
        val dummyUpdate = mockk<CameraUpdate>(relaxed = true)
        every { CameraUpdateFactory.newLatLngBounds(any(), any()) } returns dummyUpdate

        val cameraState = spyk(CameraPositionState())
        coJustRun { cameraState.move(any()) }
        coJustRun { cameraState.animate(any(), any()) }
        val munich = LatLng(48.1371, 11.5754)

        var zoomFocus by mutableStateOf(MapZoomFocus.LOCAL_ROUTES)
        var initialBounds by mutableStateOf<LatLngBounds?>(null)
        var currentLocation by mutableStateOf<LatLng?>(null)
        var boundsFocusTrigger by mutableStateOf(0L)

        composeRule.setContent {
            MapBoundsController(
                tracks = emptyList(),
                markers = emptyList(),
                segments = emptyList(),
                routes = emptyList(),
                zoomFocus = zoomFocus,
                initialBounds = initialBounds,
                currentLocation = currentLocation,
                cameraPositionState = cameraState,
                isMapLoaded = true,
                context = context,
                boundsFocusTrigger = boundsFocusTrigger,
                initialLocation = munich,
                skipInitialAutoFit = false
            )
        }
        composeRule.waitForIdle()
        // Without a live currentLocation or local routes, controller must NOT jump camera to (0.0, 0.0)
        assertEquals(0.0, cameraState.position.target.latitude, 1e-6)
        coVerify(exactly = 0) { cameraState.move(any()) }

        // Switching to EXPLICIT_BOUNDS applies initial move via CameraUpdateFactory
        val explicitBounds = LatLngBounds(LatLng(48.10, 11.50), LatLng(48.18, 11.60))
        composeRule.runOnUiThread {
            zoomFocus = MapZoomFocus.EXPLICIT_BOUNDS
            initialBounds = explicitBounds
            currentLocation = munich
            boundsFocusTrigger = 1L
        }
        composeRule.waitForIdle()
        coVerify(exactly = 1) { cameraState.move(dummyUpdate) }

        // Subsequent boundsFocusTrigger increment animates to the explicit bounds
        composeRule.runOnUiThread {
            boundsFocusTrigger = 2L
        }
        composeRule.waitForIdle()
        coVerify(exactly = 1) { cameraState.animate(dummyUpdate, any()) }
    }

    @Test
    @Tst("TST-UI-2824.2")
    fun testIsPointWithinSafeViewport_checksMarginsAndAntimeridian() {
        val bounds = LatLngBounds(LatLng(48.0, 11.0), LatLng(49.0, 12.0))
        assertTrue(
            "Center point must be inside 20% safe margin",
            isPointWithinSafeViewport(LatLng(48.5, 11.5), bounds, marginFraction = 0.2)
        )
        assertFalse(
            "Boundary point within outer 20% margin must trigger recenter",
            isPointWithinSafeViewport(LatLng(48.05, 11.5), bounds, marginFraction = 0.2)
        )
        assertTrue(
            "Invalid point must fail safe to true",
            isPointWithinSafeViewport(LatLng(0.0, 0.0), bounds, marginFraction = 0.2)
        )

        val antimeridian = LatLngBounds(LatLng(-10.0, 175.0), LatLng(10.0, -175.0))
        assertTrue(
            "Antimeridian midpoint (180 deg) must sit inside safe viewport",
            isPointWithinSafeViewport(LatLng(0.0, 179.9), antimeridian, marginFraction = 0.2)
        )
    }

    @Test
    @Tst("TST-UI-2824.2")
    fun testBearingWrapAndCameraEffectSafety() {
        assertEquals(10f, normalizeFollowMeBearingDegrees(370f), 1e-4f)
        assertEquals(330f, normalizeFollowMeBearingDegrees(-30f), 1e-4f)
        assertEquals(0f, normalizeFollowMeBearingDegrees(Float.NaN), 1e-4f)

        assertEquals(20f, wrapAngleDeltaDegrees(20f), 1e-4f)
        assertEquals(-20f, wrapAngleDeltaDegrees(340f), 1e-4f)
        assertEquals(0f, wrapAngleDeltaDegrees(Float.POSITIVE_INFINITY), 1e-4f)

        assertFalse(runMapCameraEffectSafely { throw IllegalStateException("map not laid out") })
        try {
            runMapCameraEffectSafely { throw CancellationException("cancelled") }
            fail("CancellationException must be rethrown")
        } catch (_: CancellationException) {
            // Expected
        }
    }

    @Test
    @Tst("TST-UI-2824.2")
    fun testCalculateFollowMeTargetZoom_preservesSpeedZoomCalculations() {
        val cruisingMps = 20.0f / 3.6f
        val cruisingZoom = calculateFollowMeTargetZoom(
            speedMps = cruisingMps,
            baseZoom = 17.5f,
            speedZoomEnabled = true,
            cruisingZoom = 15.0f,
            minZoom = 13.0f
        )
        assertEquals(15.0f, cruisingZoom, 0.05f)

        val stationaryZoom = calculateFollowMeTargetZoom(
            speedMps = 0.0f,
            baseZoom = 17.5f,
            speedZoomEnabled = true,
            cruisingZoom = 15.0f,
            minZoom = 13.0f
        )
        assertEquals(17.5f, stationaryZoom, 0.01f)

        val lockedZoom = calculateFollowMeTargetZoom(
            speedMps = 50.0f / 3.6f,
            baseZoom = 16.0f,
            speedZoomEnabled = false
        )
        assertEquals(16.0f, lockedZoom, 0.01f)
    }
}
