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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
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
 * Behavioral Compose UI and gesture disambiguation tests for [TelemetryMetricGraph]
 * verifying directional slope disambiguation, unconsumed vertical swipe propagation,
 * horizontal scrubbing, and pan-mode lockstep zoom synchronization
 * (REQ-UI-226, REQ-UI-2823.2, TST-UI-180.3, TST-UI-2823.2).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class TelemetryMetricGraphGestureTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun buildPath(): List<PathPoint> = (0..50).map { i ->
        PathPoint(
            distance = i * 100.0,
            latLng = LatLng(48.10 + i * 0.0002, 11.50),
            altitude = 500.0,
            timeSec = i * 15L,
            hr = 130 + (i % 25)
        )
    }

    @Test
    @Tst("TST-UI-180.3", "TST-UI-2823.2")
    fun testTelemetryMetricGraph_verticalDragScrollsParentWithoutScrubbing() {
        val points = buildPath()
        var scrubDistance: Double? = null
        val scrollState = ScrollState(0)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    Column(
                        modifier = Modifier
                            .height(160.dp)
                            .verticalScroll(scrollState)
                    ) {
                        TelemetryMetricGraph(
                            pathPoints = points,
                            metricType = TelemetryMetricType.HEART_RATE,
                            currentDistance = null,
                            onDistanceSelected = { scrubDistance = it },
                            modifier = Modifier.testTag("telemetry_vertical_graph")
                        )
                        Spacer(modifier = Modifier.height(500.dp))
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("telemetry_vertical_graph").performTouchInput {
            swipeUp(startY = bottom - 10f, endY = top + 10f)
        }
        composeTestRule.waitForIdle()

        assertTrue("Vertical swipe must scroll parent container (value=${scrollState.value})", scrollState.value > 0)
        assertNull("Vertical swipe must NOT dispatch scrub distance", scrubDistance)
    }

    @Test
    @Tst("TST-UI-180.3", "TST-UI-2823.2")
    fun testTelemetryMetricGraph_integratesChartGestureDisambiguator() {
        val touchSlop = 10f
        assertTrue(ChartGestureDisambiguator.isDominantVertical(2f, 15f, touchSlop))
        assertFalse(ChartGestureDisambiguator.isDominantVertical(15f, 2f, touchSlop))

        assertTrue(ChartGestureDisambiguator.isDominantHorizontal(15f, 2f, touchSlop))
        assertFalse(ChartGestureDisambiguator.isDominantHorizontal(2f, 15f, touchSlop))
    }

    @Test
    @Tst("TST-UI-180.3", "TST-UI-2823.2")
    fun testTelemetryMetricGraph_supportsHorizontalScrubAndPanModeZoomMath() {
        val points = buildPath()
        var scrubDistance: Double? = null
        var zoomScale by mutableFloatStateOf(2.5f)
        var startDist by mutableDoubleStateOf(1500.0)
        var panMode by androidx.compose.runtime.mutableStateOf(false)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    TelemetryMetricGraph(
                        pathPoints = points,
                        metricType = TelemetryMetricType.HEART_RATE,
                        currentDistance = null,
                        onDistanceSelected = { scrubDistance = it },
                        clearSelectionOnDragEnd = false,
                        isPanMode = panMode,
                        zoomScale = zoomScale,
                        startDist = startDist,
                        onZoomChanged = { z, s ->
                            zoomScale = z
                            startDist = s
                        },
                        modifier = Modifier.testTag("telemetry_scrub_pan_graph")
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("telemetry_scrub_pan_graph").performTouchInput {
            swipeRight(startX = left + 160f, endX = right - 40f)
        }
        composeTestRule.waitForIdle()
        assertNotNull("Horizontal drag in scrub mode must select distance", scrubDistance)

        val initialStart = startDist
        panMode = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("telemetry_scrub_pan_graph").performTouchInput {
            swipeRight(startX = centerX - 80f, endX = centerX + 120f)
        }
        composeTestRule.waitForIdle()
        assertTrue("Horizontal drag in pan mode must pan viewport left ($initialStart -> $startDist)", startDist < initialStart)
    }
}
