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
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI contract tests for [TelemetryMetricGraph] verifying `enableGestures`
 * default-true touch dispatch and complete gesture suppression when `enableGestures = false`
 * (REQ-UI-247, REQ-UI-2823.2, TST-UI-206.1, TST-UI-2823.2).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class TelemetryMetricGraphGesturesContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun buildPath(): List<PathPoint> = (0..20).map { i ->
        PathPoint(
            distance = i * 100.0,
            latLng = LatLng(48.10 + i * 0.0002, 11.50),
            altitude = 500.0,
            timeSec = i * 15L,
            hr = 135 + i
        )
    }

    @Test
    @Tst("TST-UI-206.1", "TST-UI-2823.2")
    fun testTelemetryMetricGraph_enableGesturesDefaultTrueDispatchesScrubEvents() {
        val points = buildPath()
        var selectedDist: Double? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    TelemetryMetricGraph(
                        pathPoints = points,
                        metricType = TelemetryMetricType.HEART_RATE,
                        currentDistance = null,
                        onDistanceSelected = { selectedDist = it },
                        clearSelectionOnDragEnd = false,
                        modifier = Modifier.testTag("gestures_enabled_graph")
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("gestures_enabled_graph").performTouchInput {
            swipeRight(startX = left + 160f, endX = right - 40f)
        }
        composeTestRule.waitForIdle()

        assertNotNull("Default enableGestures = true must dispatch scrubbing selection", selectedDist)
    }

    @Test
    @Tst("TST-UI-206.1", "TST-UI-2823.2")
    fun testTelemetryMetricGraph_enableGesturesFalseSuppressesTapAndDrag() {
        val points = buildPath()
        var selectedDist: Double? = null
        var selectedPoint: PathPoint? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    Column {
                        TelemetryMetricGraph(
                            pathPoints = points,
                            metricType = TelemetryMetricType.HEART_RATE,
                            currentDistance = null,
                            onDistanceSelected = { selectedDist = it },
                            onPointSelected = { selectedPoint = it },
                            enableGestures = false,
                            modifier = Modifier.testTag("gestures_disabled_graph")
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("gestures_disabled_graph").performTouchInput {
            click(center)
            swipeRight(startX = left + 160f, endX = right - 40f)
        }
        composeTestRule.waitForIdle()

        assertNull("enableGestures = false must not dispatch distance selection", selectedDist)
        assertNull("enableGestures = false must not dispatch point selection", selectedPoint)
    }
}
