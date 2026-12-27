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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.unit.dp
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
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
 * Behavioral Compose UI and disambiguation tests for [ElevationProfile] verifying directional
 * slope disambiguation, unconsumed vertical drag propagation, multi-touch pinch zoom,
 * and tap suppression during vertical scrolling
 * (REQ-UI-226, REQ-UI-2823.1, TST-UI-180.2, TST-UI-2823.1).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class ElevationProfileGestureTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun buildPath(): List<PathPoint> = (0..50).map { i ->
        PathPoint(
            distance = i * 100.0,
            latLng = LatLng(48.10 + i * 0.0002, 11.50),
            altitude = 500.0 + (i % 10) * 5.0,
            timeSec = i * 12L
        )
    }

    @Test
    @Tst("TST-UI-180.2", "TST-UI-2823.1")
    fun testChartGestureDisambiguator_directionalSlopeThresholds() {
        val touchSlop = 12f
        assertTrue(ChartGestureDisambiguator.isDominantVertical(diffX = 4f, diffY = 25f, touchSlop = touchSlop))
        assertFalse(ChartGestureDisambiguator.isDominantVertical(diffX = 25f, diffY = 4f, touchSlop = touchSlop))
        assertTrue(ChartGestureDisambiguator.isDominantHorizontal(diffX = 25f, diffY = 4f, touchSlop = touchSlop))
        assertFalse(ChartGestureDisambiguator.isDominantHorizontal(diffX = 4f, diffY = 25f, touchSlop = touchSlop))
        assertFalse(ChartGestureDisambiguator.isDominantVertical(diffX = 1f, diffY = 8f, touchSlop = touchSlop))
    }

    @Test
    @Tst("TST-UI-180.2", "TST-UI-2823.1")
    fun testElevationProfile_verticalDragScrollsParentAndSuppressesTap() {
        val points = buildPath()
        var selectedDist: Double? = null
        val scrollState = androidx.compose.foundation.ScrollState(0)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    Column(
                        modifier = Modifier
                            .height(180.dp)
                            .verticalScroll(scrollState)
                    ) {
                        ElevationProfile(
                            pathPoints = points,
                            currentDistance = null,
                            showZoomControls = true,
                            onDistanceSelected = { selectedDist = it },
                            smoothingSigma = 0.0,
                            modifier = Modifier.testTag("gesture_vertical_profile")
                        )
                        Spacer(modifier = Modifier.height(500.dp))
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("gesture_vertical_profile").performTouchInput {
            swipeUp(startY = bottom - 15f, endY = top + 10f)
        }
        composeTestRule.waitForIdle()

        assertTrue("Vertical swipe must propagate to parent ScrollState (value=${scrollState.value})", scrollState.value > 0)
        assertNull("Vertical scroll must suppress tap/scrub callback", selectedDist)
    }

    @Test
    @Tst("TST-UI-180.2", "TST-UI-2823.1")
    fun testElevationProfile_horizontalDragScrubsWithLatestPathPoints() {
        val points = buildPath()
        var selectedDist: Double? = null
        var selectedPoint: PathPoint? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    ElevationProfile(
                        pathPoints = points,
                        currentDistance = null,
                        showZoomControls = true,
                        clearSelectionOnDragEnd = false,
                        onDistanceSelected = { selectedDist = it },
                        onPointSelected = { selectedPoint = it },
                        smoothingSigma = 0.0,
                        modifier = Modifier.testTag("gesture_horizontal_scrub_profile")
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("gesture_horizontal_scrub_profile").performTouchInput {
            swipeRight(startX = left + 160f, endX = right - 40f)
        }
        composeTestRule.waitForIdle()

        assertNotNull("Horizontal drag must dispatch selected distance", selectedDist)
        assertNotNull("Horizontal drag must dispatch selected PathPoint", selectedPoint)
        assertTrue("Selected distance near right edge must exceed midpoint", (selectedDist ?: 0.0) > 2500.0)
    }

    @Test
    @Tst("TST-UI-180.2", "TST-UI-2823.1")
    fun testElevationProfile_multiTouchPinchZoomPreserved() {
        val points = buildPath()
        var zoomScale by mutableFloatStateOf(1.0f)
        var startDist by mutableDoubleStateOf(0.0)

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
                        },
                        smoothingSigma = 0.0,
                        modifier = Modifier.testTag("gesture_pinch_profile")
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("gesture_pinch_profile").performTouchInput {
            val y = centerY
            pinch(
                start0 = Offset(centerX - 30f, y),
                end0 = Offset(centerX - 110f, y),
                start1 = Offset(centerX + 30f, y),
                end1 = Offset(centerX + 110f, y)
            )
        }
        composeTestRule.waitForIdle()

        assertTrue("Two-finger pinch must zoom ElevationProfile above 1.2f (got $zoomScale)", zoomScale > 1.2f)
    }
}
