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
import com.atrainingtracker.trainingtracker.testing.Tst
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral tests verifying unified Follow-Me viewport anchor math ([calculateFollowMeCameraTarget]),
 * tilt compensation, invalid-input fail-safety, and [SavedMapCameraState] persistence / validation
 * under Rule 33 (REQ-MAP-046 / TST-MAP-048.2; REQ-UI-2824.2).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class FollowMeUnifiedAnchorContractTest {

    @Test
    @Tst("TST-UI-2824.2")
    fun testMapBehaviors_followMeController_usesCalculateFollowMeCameraTarget() {
        val loc = LatLng(48.0, 11.0)
        // With 0 viewport height, target is unchanged
        val targetZero = calculateFollowMeCameraTarget(
            currentLocation = loc,
            bearing = 0f,
            zoom = 15f,
            viewportHeightDp = 0f
        )
        assertEquals(loc, targetZero)

        // With positive viewport height, offset is projected forward along bearing
        val targetNorth = calculateFollowMeCameraTarget(
            currentLocation = loc,
            bearing = 0f,
            zoom = 15f,
            lookaheadPaddingPercent = 30f,
            viewportHeightDp = 400f,
            tiltAngle = 45f
        )
        assertTrue(targetNorth.latitude > loc.latitude)

        // Eastward bearing (90 deg) increases longitude
        val targetEast = calculateFollowMeCameraTarget(
            currentLocation = loc,
            bearing = 90f,
            zoom = 15f,
            lookaheadPaddingPercent = 30f,
            viewportHeightDp = 400f,
            tiltAngle = 0f
        )
        assertTrue(targetEast.longitude > loc.longitude)

        // Non-finite bearing safely falls back to currentLocation
        val targetNaN = calculateFollowMeCameraTarget(
            currentLocation = loc,
            bearing = Float.NaN,
            zoom = 15f,
            lookaheadPaddingPercent = 30f,
            viewportHeightDp = 400f
        )
        assertEquals(loc, targetNaN)
    }

    @Test
    @Tst("TST-UI-2824.2")
    fun testCalculateFollowMeCameraTarget_tiltIncreasesLookaheadOffsetAndResolvesRestoredPose() {
        val loc = LatLng(48.0, 11.0)
        val flatTarget = calculateFollowMeCameraTarget(
            currentLocation = loc,
            bearing = 0f,
            zoom = 15f,
            lookaheadPaddingPercent = 30f,
            viewportHeightDp = 400f,
            tiltAngle = 0f
        )
        val tiltedTarget = calculateFollowMeCameraTarget(
            currentLocation = loc,
            bearing = 0f,
            zoom = 15f,
            lookaheadPaddingPercent = 30f,
            viewportHeightDp = 400f,
            tiltAngle = 45f
        )
        assertTrue(
            "45-deg map tilt must project target farther north than flat 0-deg camera",
            (tiltedTarget.latitude - loc.latitude) > (flatTarget.latitude - loc.latitude)
        )

        val validCamera = CameraPosition.Builder()
            .target(LatLng(48.1351, 11.5820))
            .zoom(16.5f)
            .bearing(45f)
            .tilt(30f)
            .build()
        assertTrue(isPersistableCameraPosition(validCamera))
        assertFalse(isPersistableCameraPosition(CameraPosition(LatLng(0.0, 0.0), 15f, 0f, 0f)))
        assertFalse(isPersistableCameraPosition(CameraPosition(loc, 0f, 0f, 0f)))

        val savedState = SavedMapCameraState(
            cameraPosition = validCamera,
            lastFollowMeLocation = LatLng(48.1351, 11.5820),
            lastFollowMeBearing = 45f,
            lastFollowMeSpeed = 6f
        )

        // When live Follow-Me inputs are unchanged, exact saved camera position is restored
        val restoredUnchanged = resolveInitialCameraPosition(
            zoomFocus = MapZoomFocus.FOLLOW_ME,
            initialBounds = null,
            initialLocation = loc,
            currentLocation = LatLng(48.1351, 11.5820),
            userBearing = 45f,
            userSpeed = 6f,
            savedCameraState = savedState
        )
        assertNotNull("Valid SavedMapCameraState must restore Follow-Me initial CameraPosition", restoredUnchanged)
        assertEquals(48.1351, requireNotNull(restoredUnchanged).target.latitude, 1e-4)

        // When live fix moved, camera shifts target to new location while preserving saved zoom & tilt
        val restoredMoved = resolveInitialCameraPosition(
            zoomFocus = MapZoomFocus.FOLLOW_ME,
            initialBounds = null,
            initialLocation = loc,
            currentLocation = loc,
            userBearing = 90f,
            userSpeed = 5f,
            savedCameraState = savedState
        )
        assertNotNull(restoredMoved)
        assertEquals(48.0, requireNotNull(restoredMoved).target.latitude, 1e-4)
        assertEquals(16.5f, restoredMoved.zoom, 1e-4f)
        assertEquals(30f, restoredMoved.tilt, 1e-4f)
        assertEquals(90f, restoredMoved.bearing, 1e-4f)

        assertNull(
            resolveInitialCameraPosition(
                zoomFocus = MapZoomFocus.EXPLICIT_BOUNDS,
                initialBounds = com.google.android.gms.maps.model.LatLngBounds(loc, LatLng(48.1, 11.1)),
                initialLocation = loc,
                currentLocation = null,
                userBearing = 0f,
                userSpeed = 0f,
                savedCameraState = null
            )
        )
    }
}
