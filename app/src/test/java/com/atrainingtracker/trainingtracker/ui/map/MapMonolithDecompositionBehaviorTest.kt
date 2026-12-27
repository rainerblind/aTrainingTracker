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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.odometry.PhoneCarriageMode
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.ActivityCarriageModeSummary
import com.atrainingtracker.trainingtracker.ui.aftermath.ActivityCarriageSegment
import com.atrainingtracker.trainingtracker.ui.aftermath.ActivityCarriageTimeline
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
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
 * Authentic behavioral Robolectric Compose UI and pure-JVM verification suite for `ATT-10950`
 * (`REQ-UI-2822`, `TST-UI-2822.1`..`TST-UI-2822.3`):
 * - Grouped canonical [MapDetailLayout], shared [Modifier.resetInteractiveCanvasTouchOnPress],
 *   and pure-Compose [MapDetailHeaderSnapshotSlot] (`TST-UI-2822.1`).
 * - Decomposed [ElevationProfile], live [buildCachedElevationCurveGeometry] coalescing,
 *   [PathPreviewMap] inspection rendering, and [ActivityCarriageBarMath] projection (`TST-UI-2822.2`).
 * - Detekt burn-down behavioral invariants across [ElevationProfileZoomMath],
 *   [ElevationSmoothingMath], and [MappablePath.resolveViewportBounds] (`TST-UI-2822.3`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class MapMonolithDecompositionBehaviorTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleElevationPath(): List<PathPoint> = listOf(
        PathPoint(distance = 0.0, latLng = LatLng(48.1350, 11.5800), altitude = 520.0, timeSec = 0L, hr = 135),
        PathPoint(distance = 200.0, latLng = LatLng(48.1365, 11.5820), altitude = 532.0, timeSec = 60L, hr = 144),
        PathPoint(distance = 400.0, latLng = LatLng(48.1380, 11.5840), altitude = 548.0, timeSec = 120L, hr = 152),
        PathPoint(distance = 600.0, latLng = LatLng(48.1395, 11.5860), altitude = 540.0, timeSec = 180L, hr = 148)
    )

    @Tst("TST-UI-2822.1")
    @Test
    fun mapDetailLayout_sharedTouchResetAndPureComposeHeaderSnapshotSlot_workBehaviorally_tstUi2822_1() {
        var triggerSnapshot by mutableStateOf(false)
        var headerDrawCount = 0
        var headerClicks = 0
        var canvasTouchResets = 0

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false, setWindowColors = false) {
                MapDetailLayout(
                    bSportType = BSportType.BIKE,
                    zoomFocus = MapZoomFocus.FIT_PRIMARY,
                    activeScrubPath = sampleElevationPath(),
                    displayOptions = MapDetailDisplayOptions(
                        showHeader = false,
                        showMap = false,
                        showElevationProfile = true,
                        showTelemetryCharts = false
                    ),
                    callbacks = MapDetailInteractionCallbacks(
                        onInteractiveCanvasTouch = { _ -> canvasTouchResets++ }
                    ),
                    externalSnapshotTrigger = triggerSnapshot,
                    header = {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(96.dp)
                                .clickable { headerClicks++ }
                                .drawWithContent {
                                    headerDrawCount++
                                    drawContent()
                                }
                        ) {
                            Text("Offscreen Share Header")
                        }
                    }
                )
            }
        }
        composeRule.waitForIdle()

        assertEquals(
            "Pure-Compose snapshot header slot must not draw while idle (showHeader=false)",
            0,
            headerDrawCount
        )

        // Pressing the ElevationProfile invokes shared Modifier.resetInteractiveCanvasTouchOnPress
        composeRule.onRoot().performTouchInput {
            click(Offset(centerX, centerY))
        }
        composeRule.waitForIdle()
        assertTrue(
            "Shared resetInteractiveCanvasTouchOnPress must fire on interactive canvas press",
            canvasTouchResets > 0
        )

        // Activating snapshot composes the zero-size pure-Compose header slot without intercepting clicks
        triggerSnapshot = true
        composeRule.waitForIdle()
        composeRule.onRoot().captureToImage()
        composeRule.waitForIdle()
        assertTrue("Snapshot trigger must draw header into graphicsLayer", headerDrawCount > 0)

        composeRule.onRoot().performTouchInput {
            click(Offset(centerX, 40.dp.toPx()))
        }
        composeRule.waitForIdle()
        assertEquals("Snapshot header slot must never intercept foreground taps", 0, headerClicks)
    }

    @Tst("TST-UI-2822.2")
    @Test
    fun decomposedElevationCurvePathPreviewAndCarriageMath_behaveDeterministically_tstUi2822_2() {
        // 1. Live buildCachedElevationCurveGeometry coalescing across two distinct color runs
        val segments = (0 until 40).map { idx ->
            ElevationSegment(
                dist1 = idx * 25.0,
                timeSec1 = idx * 5L,
                altNorm1 = idx / 40f,
                dist2 = (idx + 1) * 25.0,
                timeSec2 = (idx + 1) * 5L,
                altNorm2 = (idx + 1) / 40f,
                color = if (idx < 20) TTColor.Zone2 else TTColor.Zone4
            )
        }
        val cached = buildCachedElevationCurveGeometry(
            segments = segments,
            isTimeDomain = false,
            currentStartDist = 0.0,
            visibleSpan = 1000.0,
            minAlt = 500.0,
            altRange = 100.0,
            width = 320f,
            height = 140f,
            densityPxPerDp = 2f,
            activeOverlaySeries = emptyList(),
            allOverlaySeries = emptyList()
        )
        assertEquals("40 segments across 2 colors must coalesce into exactly 2 runs", 2, cached.runs.size)

        // 2. Extracted ActivityCarriageBarMath projection & lookup
        val timeline = ActivityCarriageTimeline(
            segments = listOf(
                ActivityCarriageSegment(
                    mode = PhoneCarriageMode.BIKE_HANDLEBAR,
                    startSec = 0L,
                    endSec = 100L,
                    durationSeconds = 100L,
                    distanceMeters = 500.0,
                    durationPercentage = 50f,
                    distancePercentage = 50f
                ),
                ActivityCarriageSegment(
                    mode = PhoneCarriageMode.BIKE_JERSEY_BACK,
                    startSec = 100L,
                    endSec = 200L,
                    durationSeconds = 100L,
                    distanceMeters = 500.0,
                    durationPercentage = 50f,
                    distancePercentage = 50f
                )
            ),
            modeSummaries = listOf(
                ActivityCarriageModeSummary(PhoneCarriageMode.BIKE_HANDLEBAR, 100L, 500.0, 50f, 50f, 1),
                ActivityCarriageModeSummary(PhoneCarriageMode.BIKE_JERSEY_BACK, 100L, 500.0, 50f, 50f, 1)
            ),
            startSec = 0L,
            endSec = 200L,
            totalDurationSeconds = 200L,
            totalDistanceMeters = 1000.0
        )
        val projected = ActivityCarriageBarMath.projectSegmentsToDomain(
            timeline = timeline,
            isTimeDomain = false,
            totalSpan = 1000.0
        )
        assertEquals(2, projected.size)
        assertEquals(
            PhoneCarriageMode.BIKE_HANDLEBAR,
            ActivityCarriageBarMath.resolveModeAtDomainPosition(projected, 250.0)
        )
        assertEquals(
            PhoneCarriageMode.BIKE_JERSEY_BACK,
            ActivityCarriageBarMath.resolveModeAtDomainPosition(projected, 750.0)
        )

        // 3. Decomposed PathPreviewMap + PathPreviewInspectionCanvas live Compose rendering
        val previewTrack = MapTrack(
            id = 77L,
            type = TrackType.BEST,
            bSportType = BSportType.BIKE,
            path = sampleElevationPath(),
            minLat = 48.1350,
            minLng = 11.5800,
            maxLat = 48.1395,
            maxLng = 11.5860
        )
        composeRule.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                ATrainingTrackerTheme(darkTheme = false, amoled = false, setWindowColors = false) {
                    PathPreviewMap(
                        path = previewTrack,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                            .testTag("decomposed_path_preview_map")
                    )
                }
            }
        }
        composeRule.waitForIdle()
        val bounds = composeRule.onNodeWithTag("decomposed_path_preview_map")
            .assertIsDisplayed()
            .getBoundsInRoot()
        assertTrue("PathPreviewMap width must be positive", bounds.width > 0.dp)
        assertTrue("PathPreviewMap height must be positive", bounds.height > 0.dp)
    }

    @Tst("TST-UI-2822.3")
    @Test
    fun detektBurnDownMathHelpers_preserveZoomSmoothingAndViewportBoundsInvariants_tstUi2822_3() {
        // 1. ElevationProfileZoomMath coordinate round-trip and clamped zoom step
        val xPx = ElevationProfileZoomMath.distanceToCanvasX(
            dist = 400.0,
            startDist = 200.0,
            visibleDist = 400.0,
            canvasWidth = 200f
        )
        assertEquals(100f, xPx, 0.01f)
        assertEquals(
            400.0,
            ElevationProfileZoomMath.canvasXToDistance(xPx, 200.0, 400.0, 200f),
            0.01
        )
        val zoomed = ElevationProfileZoomMath.applyZoomAtCentroid(
            totalDist = 1000.0,
            currentZoom = 1.0f,
            targetZoom = 2.0f,
            centroidX = 100f,
            canvasWidth = 200f,
            currentStartDist = 0.0
        )
        assertEquals(2.0f, zoomed.first, 0.01f)
        assertEquals(250.0, zoomed.second, 0.5)

        // 2. ElevationSmoothingMath preserves finite monotone trend
        val smoothed = ElevationSmoothingMath.smoothAltitudes(sampleElevationPath())
        assertEquals(4, smoothed.size)
        assertTrue("All smoothed altitudes must be finite", smoothed.all { it.isFinite() })
        assertTrue("Smoothed peak exceeds start altitude", smoothed[2] > smoothed[0])

        // 3. MapModels.resolveViewportBounds rejects Null-Island sentinel and keeps valid stored bounds
        val validTrack = MapTrack(
            id = 1L,
            type = TrackType.BEST,
            bSportType = BSportType.BIKE,
            path = emptyList(),
            minLat = 48.10,
            minLng = 11.50,
            maxLat = 48.20,
            maxLng = 11.60
        )
        val storedBounds = validTrack.resolveViewportBounds()
        assertNotNull(storedBounds)
        assertEquals(48.10, storedBounds!!.south, 1e-6)
        assertEquals(11.60, storedBounds.east, 1e-6)

        val nullIslandTrack = MapTrack(
            id = 2L,
            type = TrackType.BEST,
            bSportType = BSportType.BIKE,
            path = emptyList(),
            minLat = 0.0,
            minLng = 0.0,
            maxLat = 48.20,
            maxLng = 11.60
        )
        assertNull(
            "Null-Island stored bounds without fallback points must resolve to null",
            nullIslandTrack.resolveViewportBounds()
        )
    }
}
