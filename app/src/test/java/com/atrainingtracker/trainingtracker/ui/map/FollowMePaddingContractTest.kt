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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral tests verifying forward lookahead camera offset scaling, canonical
 * [TuningPreferencesDefaults] parameter defaults in [calculateFollowMeCameraTarget] /
 * [stepFollowMeSmoothing], and [ATrainingTrackerMap] Follow-Me composition
 * (REQ-MAP-042 / TST-MAP-044.2; REQ-UI-2824.2).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class FollowMePaddingContractTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    @Tst("TST-UI-2824.2")
    fun testCalculateFollowMeCameraTarget_scalesProportionalToLookaheadPaddingAndViewport() {
        val origin = LatLng(48.1351, 11.5820)
        val defaultPct = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_LOOKAHEAD_PADDING_PERCENT

        val targetDefault = calculateFollowMeCameraTarget(
            currentLocation = origin,
            bearing = 0f,
            zoom = 16f,
            viewportHeightDp = 400f
        )
        val targetExplicitDefault = calculateFollowMeCameraTarget(
            currentLocation = origin,
            bearing = 0f,
            zoom = 16f,
            lookaheadPaddingPercent = defaultPct,
            viewportHeightDp = 400f
        )
        assertEquals(targetExplicitDefault.latitude, targetDefault.latitude, 1e-9)
        assertTrue("Northward lookahead must shift target north of origin", targetDefault.latitude > origin.latitude)

        val targetDoubled = calculateFollowMeCameraTarget(
            currentLocation = origin,
            bearing = 0f,
            zoom = 16f,
            lookaheadPaddingPercent = defaultPct * 2f,
            viewportHeightDp = 400f
        )
        val deltaSingle = targetDefault.latitude - origin.latitude
        val deltaDouble = targetDoubled.latitude - origin.latitude
        assertEquals("Doubling lookahead padding must double latitude offset", deltaSingle * 2.0, deltaDouble, 1e-5)
    }

    @Test
    @Tst("TST-UI-2824.2")
    fun testFollowMeSmoothing_usesCanonicalTuningDefaultsAndConverges() {
        val step = stepFollowMeSmoothing(
            currentFilteredSpeed = 0f,
            currentFilteredBearing = 0f,
            currentActiveZoom = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_INITIAL_ZOOM,
            targetSpeed = 6.0f,
            targetBearing = 90f
        )
        assertTrue("Filtered speed must advance positively toward target", step.filteredSpeed > 0f && step.filteredSpeed <= 6.0f)
        assertTrue("Filtered bearing must advance clockwise toward 90 deg", step.filteredBearing > 0f && step.filteredBearing <= 90f)
    }

    @Test
    @Tst("TST-UI-2824.2")
    fun testCalculateFollowMeCameraTarget_scalesInverselyWithZoomAndRespectsCardinalBearings() {
        val origin = LatLng(48.1351, 11.5820)
        val z16Target = calculateFollowMeCameraTarget(
            currentLocation = origin,
            bearing = 0f,
            zoom = 16f,
            lookaheadPaddingPercent = 30f,
            viewportHeightDp = 400f
        )
        val z15Target = calculateFollowMeCameraTarget(
            currentLocation = origin,
            bearing = 0f,
            zoom = 15f,
            lookaheadPaddingPercent = 30f,
            viewportHeightDp = 400f
        )
        val z16Delta = z16Target.latitude - origin.latitude
        val z15Delta = z15Target.latitude - origin.latitude
        assertEquals(
            "Zooming out by 1 level must double forward lookahead latitude shift",
            z16Delta * 2.0,
            z15Delta,
            1e-5
        )

        val southTarget = calculateFollowMeCameraTarget(origin, bearing = 180f, zoom = 16f, viewportHeightDp = 400f)
        assertTrue("Southward bearing must shift camera south of origin", southTarget.latitude < origin.latitude)
        val westTarget = calculateFollowMeCameraTarget(origin, bearing = 270f, zoom = 16f, viewportHeightDp = 400f)
        assertTrue("Westward bearing must shift camera west of origin", westTarget.longitude < origin.longitude)
    }

    @Test
    @Tst("TST-UI-2824.2")
    fun testATrainingTrackerMap_rendersUnavailablePlaceholderInInspectionMode() {
        composeRule.setContent {
            ATrainingTrackerTheme {
                CompositionLocalProvider(LocalInspectionMode provides true) {
                    ATrainingTrackerMap(
                        zoomFocus = MapZoomFocus.FOLLOW_ME,
                        currentLocationFlow = MutableStateFlow(null)
                    ) {}
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Map Singleton (Renders on Device)").assertIsDisplayed()
    }
}
