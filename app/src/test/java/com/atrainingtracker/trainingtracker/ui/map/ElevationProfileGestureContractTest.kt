/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.atrainingtracker.trainingtracker.ui.map

import android.app.Application
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.click
import androidx.compose.ui.unit.dp
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI gesture contract tests for [ElevationProfile] verifying pointerInput
 * key stability across state updates, `rememberUpdatedState` callback capture, smooth pan-mode
 * dragging, vertical scroll yield, and tap suppression in pan mode
 * (REQ-UI-232, REQ-UI-234, REQ-UI-2823.1, TST-UI-190, TST-UI-193, TST-UI-2823.1).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class ElevationProfileGestureContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun buildPath(): List<PathPoint> = (0..60).map { i ->
        PathPoint(
            distance = i * 100.0,
            latLng = LatLng(48.10 + i * 0.0002, 11.50),
            altitude = 500.0 + (i % 15) * 4.0,
            timeSec = i * 15L
        )
    }

    @Test
    @Tst("TST-UI-190", "TST-UI-193", "TST-UI-2823.1")
    fun testElevationProfile_pinchZoomMaintainsCoroutineAcrossMutableStateUpdates() {
        val points = buildPath()
        var zoomScale by mutableFloatStateOf(1.0f)
        var startDist by mutableDoubleStateOf(0.0)
        var zoomCallbacks = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    ElevationProfile(
                        pathPoints = points,
                        currentDistance = null,
                        showZoomControls = true,
                        zoomScale = zoomScale,
                        startDist = startDist,
                        onZoomChanged = { z, s ->
                            zoomScale = z
                            startDist = s
                            zoomCallbacks++
                        },
                        smoothingSigma = 0.0,
                        modifier = Modifier.testTag("gesture_contract_pinch_profile")
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("gesture_contract_pinch_profile").performTouchInput {
            val y = centerY
            pinch(
                start0 = Offset(centerX - 30f, y),
                end0 = Offset(centerX - 130f, y),
                start1 = Offset(centerX + 30f, y),
                end1 = Offset(centerX + 130f, y)
            )
        }
        composeTestRule.waitForIdle()

        assertTrue("Continuous pinch must invoke onZoomChanged multiple times (got $zoomCallbacks)", zoomCallbacks >= 2)
        assertTrue("Pinch zoom must increase zoomScale above 1.2f (got $zoomScale)", zoomScale > 1.2f)
    }

    @Test
    @Tst("TST-UI-190", "TST-UI-193", "TST-UI-2823.1")
    fun testElevationProfile_panModeHorizontalDragUpdatesStartDistAndSuppressesSingleTap() {
        val points = buildPath()
        var zoomScale by mutableFloatStateOf(2.5f)
        var startDist by mutableDoubleStateOf(1500.0)
        var selectedDist: Double? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    ElevationProfile(
                        pathPoints = points,
                        currentDistance = null,
                        showZoomControls = true,
                        isPanMode = true,
                        zoomScale = zoomScale,
                        startDist = startDist,
                        onZoomChanged = { z, s ->
                            zoomScale = z
                            startDist = s
                        },
                        onDistanceSelected = { selectedDist = it },
                        smoothingSigma = 0.0,
                        modifier = Modifier.testTag("gesture_contract_pan_profile")
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("gesture_contract_pan_profile").performTouchInput {
            click(center)
        }
        composeTestRule.waitForIdle()
        assertNull("Single tap in pan mode must NOT trigger scrubbing selection", selectedDist)

        val initialStart = startDist
        composeTestRule.onNodeWithTag("gesture_contract_pan_profile").performTouchInput {
            swipeRight(startX = centerX - 80f, endX = centerX + 120f)
        }
        composeTestRule.waitForIdle()

        assertTrue("Swiping right in pan mode must pan viewport left (startDist $initialStart -> $startDist)", startDist < initialStart)
        assertNull("Panning drag must NOT trigger scrubbing selection", selectedDist)
    }

    @Test
    @Tst("TST-UI-193", "TST-UI-2823.1")
    fun testElevationProfile_verticalSwipeYieldsToParentScrollWithoutScrubbing() {
        val points = buildPath()
        var selectedDist: Double? = null
        lateinit var scrollState: ScrollState

        composeTestRule.setContent {
            scrollState = rememberScrollState()
            ATrainingTrackerTheme {
                Surface {
                    Column(
                        modifier = Modifier
                            .height(220.dp)
                            .verticalScroll(scrollState)
                            .testTag("parent_scroll_column")
                    ) {
                        ElevationProfile(
                            pathPoints = points,
                            currentDistance = null,
                            showZoomControls = true,
                            onDistanceSelected = { selectedDist = it },
                            smoothingSigma = 0.0,
                            modifier = Modifier.testTag("gesture_contract_scroll_profile")
                        )
                        androidx.compose.foundation.layout.Spacer(modifier = Modifier.height(600.dp))
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        assertEquals(0, scrollState.value)

        composeTestRule.onNodeWithTag("gesture_contract_scroll_profile").performTouchInput {
            swipeUp(startY = bottom - 20f, endY = top + 10f)
        }
        composeTestRule.waitForIdle()

        assertNull("Dominant vertical drag must yield to parent scroll and not dispatch scrub selection", selectedDist)
        assertTrue(
            "Dominant vertical drag on ElevationProfile must scroll the parent ScrollState (got ${scrollState.value})",
            scrollState.value > 0
        )
    }
}
