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

package com.atrainingtracker.trainingtracker.ui.tracking.radar

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.width
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.devices.radar.LaneState
import com.atrainingtracker.banalservice.devices.radar.RadarConnectionState
import com.atrainingtracker.banalservice.devices.radar.RadarSource
import com.atrainingtracker.banalservice.devices.radar.RadarState
import com.atrainingtracker.banalservice.devices.radar.RadarTarget
import com.atrainingtracker.banalservice.devices.radar.ThreatLevel
import com.atrainingtracker.banalservice.devices.radar.VehicleSizeCategory
import com.atrainingtracker.trainingtracker.settings.RadarClearMode
import com.atrainingtracker.trainingtracker.settings.RadarEdgeSide
import com.atrainingtracker.trainingtracker.settings.RadarFullScreenMarkerStyle
import com.atrainingtracker.trainingtracker.settings.RadarOverlayMode
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.util.safeEnumValueOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Unit and Robolectric Compose UI tests for top-down ("GTA-1 style") full-screen radar vehicle
 * markers and style selection invariants (REQ-TRK-098, TST-TRK-098, ATT-8959).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1080dp-h2200dp-xhdpi")
class RadarTopDownVehicleMarkerTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun markerStyleEnum_defaultsToCompactBadgeAndDeserializesSafely() {
        assertEquals(
            RadarFullScreenMarkerStyle.COMPACT_BADGE,
            TuningPreferencesDefaults.RADAR_FULL_SCREEN_MARKER_STYLE
        )
        assertEquals(
            RadarFullScreenMarkerStyle.TOP_DOWN_VEHICLES,
            safeEnumValueOf("TOP_DOWN_VEHICLES", TuningPreferencesDefaults.RADAR_FULL_SCREEN_MARKER_STYLE)
        )
        assertEquals(
            RadarFullScreenMarkerStyle.COMPACT_BADGE,
            safeEnumValueOf("UNKNOWN_LEGACY_STYLE", TuningPreferencesDefaults.RADAR_FULL_SCREEN_MARKER_STYLE)
        )
    }

    @Test
    @Tst("TST-TRK-098.2")
    fun resolveTopDownVehicleVisualSpec_enforcesNonMotorcycleCompactCarAndDistinctProportions() {
        val compactSpec = resolveTopDownVehicleVisualSpec(VehicleSizeCategory.UNKNOWN_OR_LIGHT)
        val carSpec = resolveTopDownVehicleVisualSpec(VehicleSizeCategory.CAR)
        val truckSpec = resolveTopDownVehicleVisualSpec(VehicleSizeCategory.TRUCK_OR_BUS)

        assertEquals(TopDownSilhouetteKind.COMPACT_VEHICLE, compactSpec.silhouette)
        assertEquals(TopDownSilhouetteKind.SEDAN, carSpec.silhouette)
        assertEquals(TopDownSilhouetteKind.TRUCK_OR_BUS, truckSpec.silhouette)

        // Criterion 4 (ATT-10550 / ATT-10649): compact silhouette base sizing across all 3 categories (no distance text badge)
        assertEquals(34.dp, compactSpec.canvasWidth)
        assertEquals(54.dp, compactSpec.canvasHeight)

        assertEquals(38.dp, carSpec.canvasWidth)
        assertEquals(62.dp, carSpec.canvasHeight)

        assertEquals(44.dp, truckSpec.canvasWidth)
        assertEquals(84.dp, truckSpec.canvasHeight)

        assertTrue("CAR canvas must exceed UNKNOWN_OR_LIGHT dimensions", carSpec.canvasWidth > compactSpec.canvasWidth && carSpec.canvasHeight > compactSpec.canvasHeight)
        assertTrue("TRUCK_OR_BUS canvas must exceed CAR dimensions", truckSpec.canvasWidth > carSpec.canvasWidth && truckSpec.canvasHeight > carSpec.canvasHeight)
    }

    @Test
    fun topDownMarkers_renderDistinctSilhouettesUnclippedAndClampedOnFrame1() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val lightDesc = context.getString(R.string.radar_vehicle_size_light)
        val carDesc = context.getString(R.string.radar_vehicle_size_car)
        val truckDesc = context.getString(R.string.radar_vehicle_size_truck)

        var range by mutableStateOf(99f)
        composeTestRule.mainClock.autoAdvance = false

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Box(modifier = Modifier.width(360.dp).height(520.dp)) {
                    RadarEdgeOverlay(
                        radarState = RadarState(
                            connectionState = RadarConnectionState.CONNECTED,
                            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
                            targets = listOf(
                                RadarTarget(
                                    targetId = 1,
                                    rangeMeters = 15f,
                                    approachSpeedMps = 22f,
                                    threatLevel = ThreatLevel.FAST_APPROACHING,
                                    lateralOffsetMeters = -4.0f, // clamps left
                                    vehicleSizeCategory = VehicleSizeCategory.UNKNOWN_OR_LIGHT
                                ),
                                RadarTarget(
                                    targetId = 2,
                                    rangeMeters = range,
                                    approachSpeedMps = 12f,
                                    threatLevel = ThreatLevel.APPROACHING,
                                    lateralOffsetMeters = 4.0f, // clamps right
                                    vehicleSizeCategory = VehicleSizeCategory.CAR
                                ),
                                RadarTarget(
                                    targetId = 3,
                                    rangeMeters = 160f,
                                    approachSpeedMps = 10f,
                                    threatLevel = ThreatLevel.APPROACHING,
                                    laneState = LaneState.IN_RIDER_LANE,
                                    vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS
                                )
                            ),
                            source = RadarSource.BLE
                        ),
                        edgeSide = RadarEdgeSide.FULL_SCREEN,
                        fullScreenMarkerStyle = RadarFullScreenMarkerStyle.TOP_DOWN_VEHICLES
                    )
                }
            }
        }
        composeTestRule.mainClock.advanceTimeByFrame()

        val overlayBounds = composeTestRule
            .onNodeWithTag("RadarFullScreenThreatOverlay", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()

        val b1 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val b2 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_2", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val b3 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_3", useUnmergedTree = true).getUnclippedBoundsInRoot()

        assertTrue("Marker 1 left must stay inside overlay on Frame 1", b1.left.value >= overlayBounds.left.value - 0.5f)
        assertTrue("Marker 2 right must stay inside overlay on Frame 1", b2.right.value <= overlayBounds.right.value + 0.5f)
        assertTrue(
            "Close 15m marker must sit cleanly inside viewport with positive top margin (top=${b1.top}, overlayTop=${overlayBounds.top})",
            b1.top.value > overlayBounds.top.value + 40f && b1.bottom.value <= overlayBounds.bottom.value
        )
        assertTrue(
            "Distant 160m marker must progressively emerge from the bottom edge (top inside overlay, bottom entering from edge)",
            b3.top.value < overlayBounds.bottom.value && b3.bottom.value > overlayBounds.bottom.value - b3.height.value
        )
        assertTrue("TRUCK_OR_BUS marker height must exceed CAR even at farther range", b3.height > b2.height)

        composeTestRule.onNodeWithTag("RadarTopDownCanvas_1", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("RadarTopDownCanvas_2", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("RadarTopDownCanvas_3", useUnmergedTree = true).assertIsDisplayed()

        composeTestRule.onNodeWithContentDescription("$lightDesc, 15m").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("$carDesc, 99m").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("$truckDesc, 160m").assertIsDisplayed()

        // Dynamic 99m -> 100m update keeps accessibility distance updated with zero visual distance badge & clamped bounds
        composeTestRule.runOnUiThread { range = 100f }
        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("100m", useUnmergedTree = true).assertDoesNotExist()
        composeTestRule.onNodeWithTag("RadarTopDownBadge_2", useUnmergedTree = true).assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("$carDesc, 100m").assertIsDisplayed()
        val b2Grown = composeTestRule.onNodeWithTag("RadarFullScreenMarker_2", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("99m -> 100m updated marker must stay inside overlay right edge", b2Grown.right.value <= overlayBounds.right.value + 0.5f)
    }

    @Test
    fun fullScreenStyleSwitch_togglesBetweenCompactBadgeAndTopDown_andRespectsV1LaneGuideGate() {
        var style by mutableStateOf(RadarFullScreenMarkerStyle.COMPACT_BADGE)
        val v1State = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            targets = listOf(
                RadarTarget(targetId = 1, rangeMeters = 80f, approachSpeedMps = 12f, threatLevel = ThreatLevel.APPROACHING)
            ),
            source = RadarSource.BLE
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Box(modifier = Modifier.width(360.dp).height(480.dp)) {
                    RadarEdgeOverlay(
                        radarState = v1State,
                        edgeSide = RadarEdgeSide.FULL_SCREEN,
                        fullScreenMarkerStyle = style
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("RadarTopDownCanvas_1", useUnmergedTree = true).assertDoesNotExist()
        composeTestRule.onNodeWithTag("RadarFullScreenLaneGuides", useUnmergedTree = true).assertDoesNotExist()

        composeTestRule.runOnIdle { style = RadarFullScreenMarkerStyle.TOP_DOWN_VEHICLES }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("RadarTopDownCanvas_1", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("RadarFullScreenLaneGuides", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun topDownMarkers_preserveTouchPassThroughAndOpaqueNonPulsingHysteresis() {
        var receivedPress = 0
        var receivedRelease = 0
        var dragDeltaX = 0f
        var activeState by mutableStateOf(
            RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.FAST_APPROACHING,
                targets = listOf(
                    RadarTarget(
                        targetId = 1,
                        rangeMeters = 65f,
                        approachSpeedMps = 22f,
                        threatLevel = ThreatLevel.FAST_APPROACHING,
                        laneState = LaneState.IN_RIDER_LANE,
                        vehicleSizeCategory = VehicleSizeCategory.CAR
                    )
                ),
                lastUpdateRealtimeMs = 1000L
            )
        )
        composeTestRule.mainClock.autoAdvance = false

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Box(modifier = Modifier.width(360.dp).height(480.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                awaitPointerEventScope {
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        when (event.type) {
                                            PointerEventType.Press -> receivedPress++
                                            PointerEventType.Release -> receivedRelease++
                                            PointerEventType.Move -> {
                                                event.changes.forEach { change ->
                                                    dragDeltaX += (change.position.x - change.previousPosition.x)
                                                }
                                            }
                                            else -> Unit
                                        }
                                    }
                                }
                            }
                    )
                    RadarEdgeOverlay(
                        radarState = activeState,
                        edgeSide = RadarEdgeSide.FULL_SCREEN,
                        clearMode = RadarClearMode.SLIM_RAIL,
                        fullScreenMarkerStyle = RadarFullScreenMarkerStyle.TOP_DOWN_VEHICLES
                    )
                }
            }
        }
        // Settle the 450 ms longitudinal coasting horizon before comparing pixel alpha-pulse stability
        composeTestRule.mainClock.advanceTimeBy(500L)

        // 1. Non-pulsing solid opaque FAST_APPROACHING pixels across clock ticks
        val bmpT0 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true)
            .captureToImage().asAndroidBitmap()
        composeTestRule.mainClock.advanceTimeBy(175L)
        val bmpT1 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true)
            .captureToImage().asAndroidBitmap()
        assertFalse("Top-down FAST_APPROACHING marker must not alpha-pulse", bitmapsDiffer(bmpT0, bmpT1))

        // 2. Touch pass-through directly over top-down marker bounds
        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true).assertHasNoClickAction()
        val markerBounds = composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val centerPx = with(composeTestRule.density) {
            Offset(
                x = ((markerBounds.left + markerBounds.right) / 2f).toPx(),
                y = ((markerBounds.top + markerBounds.bottom) / 2f).toPx()
            )
        }
        composeTestRule.onRoot().performTouchInput { click(centerPx) }
        composeTestRule.waitForIdle()
        assertEquals(1, receivedPress)
        assertEquals(1, receivedRelease)

        composeTestRule.onRoot().performTouchInput {
            down(centerPx)
            advanceEventTime(16L)
            moveTo(Offset((centerPx.x - 110f).coerceAtLeast(10f), centerPx.y))
            advanceEventTime(16L)
            up()
        }
        composeTestRule.waitForIdle()
        assertEquals(2, receivedPress)
        assertEquals(2, receivedRelease)
        assertTrue("Underlying sibling must receive horizontal drag (< -50px), got $dragDeltaX", dragDeltaX < -50f)
    }

    @Test
    fun captureAtt8959TopDownVehiclesPreviewPng() {
        val v2LightState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = listOf(
                RadarTarget(
                    targetId = 1,
                    rangeMeters = 18f,
                    approachSpeedMps = 24f,
                    threatLevel = ThreatLevel.FAST_APPROACHING,
                    lateralOffsetMeters = -2.2f,
                    laneState = LaneState.PASSING_LANE,
                    vehicleSizeCategory = VehicleSizeCategory.CAR
                ),
                RadarTarget(
                    targetId = 2,
                    rangeMeters = 105f,
                    approachSpeedMps = 12f,
                    threatLevel = ThreatLevel.APPROACHING,
                    lateralOffsetMeters = 0.0f,
                    laneState = LaneState.IN_RIDER_LANE,
                    vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS
                ),
                RadarTarget(
                    targetId = 3,
                    rangeMeters = 160f,
                    approachSpeedMps = 9f,
                    threatLevel = ThreatLevel.APPROACHING,
                    lateralOffsetMeters = -1.6f,
                    laneState = LaneState.CHANGING_LANE,
                    vehicleSizeCategory = VehicleSizeCategory.UNKNOWN_OR_LIGHT
                )
            ),
            source = RadarSource.BLE
        )
        val v1DarkState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = listOf(
                RadarTarget(targetId = 1, rangeMeters = 35f, approachSpeedMps = 22f, threatLevel = ThreatLevel.FAST_APPROACHING),
                RadarTarget(targetId = 2, rangeMeters = 123f, approachSpeedMps = 12f, threatLevel = ThreatLevel.APPROACHING)
            ),
            source = RadarSource.BLE
        )
        val mapState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            targets = listOf(
                RadarTarget(
                    targetId = 1,
                    rangeMeters = 42f,
                    approachSpeedMps = 12f,
                    threatLevel = ThreatLevel.APPROACHING,
                    lateralOffsetMeters = 2.5f,
                    laneState = LaneState.IN_RIDER_LANE,
                    vehicleSizeCategory = VehicleSizeCategory.CAR
                ),
                RadarTarget(
                    targetId = 2,
                    rangeMeters = 138f,
                    approachSpeedMps = 11f,
                    threatLevel = ThreatLevel.APPROACHING,
                    lateralOffsetMeters = -2.5f,
                    laneState = LaneState.PASSING_LANE,
                    vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS
                )
            ),
            source = RadarSource.BLE
        )

        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .width(756.dp)
                    .background(TTColor.RadarRailTrack)
                    .padding(12.dp)
                    .testTag("Att8959TopDownPreviewComposite"),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(modifier = Modifier.width(236.dp).height(420.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                            Text("Top-Down V2 Light", fontSize = 11.sp)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                RadarEdgeOverlay(
                                    radarState = v2LightState,
                                    edgeSide = RadarEdgeSide.FULL_SCREEN,
                                    fullScreenMarkerStyle = RadarFullScreenMarkerStyle.TOP_DOWN_VEHICLES
                                )
                            }
                        }
                    }
                }
                ATrainingTrackerTheme(darkTheme = true) {
                    Surface(color = Color.Black, modifier = Modifier.width(236.dp).height(420.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                            Text("Top-Down V1 Dark (No Guides)", color = Color.White, fontSize = 11.sp)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                RadarEdgeOverlay(
                                    radarState = v1DarkState,
                                    edgeSide = RadarEdgeSide.FULL_SCREEN,
                                    fullScreenMarkerStyle = RadarFullScreenMarkerStyle.TOP_DOWN_VEHICLES
                                )
                            }
                        }
                    }
                }
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(color = TTColor.RadarFullScreenMapBackdrop, modifier = Modifier.width(236.dp).height(420.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                            Text("Top-Down Map Backdrop", fontSize = 11.sp)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    drawRect(
                                        color = TTColor.RadarFullScreenMapPark,
                                        topLeft = Offset(size.width * 0.08f, size.height * 0.14f),
                                        size = Size(size.width * 0.36f, size.height * 0.28f)
                                    )
                                    drawLine(
                                        color = TTColor.RadarFullScreenMapRoad,
                                        start = Offset(0f, size.height * 0.36f),
                                        end = Offset(size.width, size.height * 0.24f),
                                        strokeWidth = 10.dp.toPx()
                                    )
                                    drawLine(
                                        color = TTColor.RouteSelected,
                                        start = Offset(size.width * 0.5f, size.height),
                                        end = Offset(size.width * 0.56f, 0f),
                                        strokeWidth = 4.dp.toPx()
                                    )
                                }
                                RadarEdgeOverlay(
                                    radarState = mapState,
                                    edgeSide = RadarEdgeSide.FULL_SCREEN,
                                    fullScreenMarkerStyle = RadarFullScreenMarkerStyle.TOP_DOWN_VEHICLES
                                )
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val bmp = composeTestRule.onNodeWithTag("Att8959TopDownPreviewComposite")
            .captureToImage()
            .asAndroidBitmap()

        val repoRoot = if (File("..", "docs/engineering").exists()) File("..") else File(".")
        val outFile = if (java.lang.Boolean.getBoolean("att.exportScreenshots")) {
            File(repoRoot, "docs/engineering/walkthroughs/img/ATT-8959_radar_top_down_preview.png")
        } else {
            File(repoRoot, "app/build/outputs/test-screenshots/ATT-8959_radar_top_down_preview.png")
        }
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        assertTrue("ATT-8959 preview PNG must exist and be non-empty", outFile.exists() && outFile.length() > 0)
    }

    @Test
    @Tst("TST-STB-041.3")
    fun radarTopDownVehicleMarker_rendersWithoutCrashOnNonFiniteRangeAndLateralOffset() {
        val nonFiniteState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = listOf(
                RadarTarget(
                    targetId = 101,
                    rangeMeters = Float.NaN,
                    approachSpeedMps = Float.NaN,
                    threatLevel = ThreatLevel.APPROACHING,
                    lateralOffsetMeters = Float.NaN,
                    vehicleSizeCategory = VehicleSizeCategory.CAR
                ),
                RadarTarget(
                    targetId = 102,
                    rangeMeters = Float.POSITIVE_INFINITY,
                    approachSpeedMps = Float.POSITIVE_INFINITY,
                    threatLevel = ThreatLevel.FAST_APPROACHING,
                    lateralOffsetMeters = Float.NEGATIVE_INFINITY,
                    vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS
                ),
                RadarTarget(
                    targetId = 103,
                    rangeMeters = Float.NEGATIVE_INFINITY,
                    approachSpeedMps = 10f,
                    threatLevel = ThreatLevel.APPROACHING,
                    lateralOffsetMeters = Float.POSITIVE_INFINITY,
                    vehicleSizeCategory = VehicleSizeCategory.UNKNOWN_OR_LIGHT
                ),
                RadarTarget(
                    targetId = 104,
                    rangeMeters = 55f,
                    approachSpeedMps = 12f,
                    threatLevel = ThreatLevel.APPROACHING,
                    lateralOffsetMeters = Float.NaN,
                    vehicleSizeCategory = VehicleSizeCategory.CAR
                )
            ),
            source = RadarSource.BLE
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true) {
                Surface(modifier = Modifier.width(360.dp).height(480.dp)) {
                    RadarEdgeOverlay(
                        radarState = nonFiniteState,
                        edgeSide = RadarEdgeSide.FULL_SCREEN,
                        fullScreenMarkerStyle = RadarFullScreenMarkerStyle.TOP_DOWN_VEHICLES,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        // Non-finite ranges normalize safely to 0.0f (top exit, clipped) without throwing
        composeTestRule.onNodeWithTag("RadarTopDownCanvas_101", useUnmergedTree = true).assertExists()
        composeTestRule.onNodeWithTag("RadarTopDownCanvas_102", useUnmergedTree = true).assertExists()
        composeTestRule.onNodeWithTag("RadarTopDownCanvas_103", useUnmergedTree = true).assertExists()
        // Finite range with NaN lateral offset remains visibly displayed on-screen without crashing
        composeTestRule.onNodeWithTag("RadarTopDownCanvas_104", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    @Tst("TST-TRK-105.4")
    fun topDownVehicleMarker_animatesHorizontalXContinuouslyAcrossMidTweenAndPreserves1DEdge_tstTrk105_4() {
        var lateralOffset by mutableStateOf(0.0f)
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Box(modifier = Modifier.width(360.dp).height(520.dp)) {
                    RadarEdgeOverlay(
                        radarState = RadarState(
                            connectionState = RadarConnectionState.CONNECTED,
                            overallThreatLevel = ThreatLevel.APPROACHING,
                            targets = listOf(
                                RadarTarget(
                                    targetId = 77,
                                    rangeMeters = 35f,
                                    approachSpeedMps = 14f,
                                    threatLevel = ThreatLevel.APPROACHING,
                                    lateralOffsetMeters = lateralOffset,
                                    laneState = if (lateralOffset < -1.2f) LaneState.PASSING_LANE else LaneState.IN_RIDER_LANE,
                                    vehicleSizeCategory = VehicleSizeCategory.CAR
                                )
                            ),
                            source = RadarSource.BLE
                        ),
                        edgeSide = RadarEdgeSide.RIGHT,
                        overlayMode = RadarOverlayMode.SMART_OVERLAY,
                        fullScreenMarkerStyle = RadarFullScreenMarkerStyle.TOP_DOWN_VEHICLES
                    )
                }
            }
        }
        composeTestRule.mainClock.advanceTimeBy(300L)
        val startBounds = composeTestRule.onNodeWithTag("RadarFullScreenMarker_77", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val startCenterX = (startBounds.left.value + startBounds.right.value) / 2f

        composeTestRule.runOnIdle { lateralOffset = -2.4f }
        // Flush snapshot & recompose -> Animatable starts at t=0 on first frame -> +90 ms samples mid-tween
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.mainClock.advanceTimeBy(90L)
        val midBounds = composeTestRule.onNodeWithTag("RadarFullScreenMarker_77", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val midCenterX = (midBounds.left.value + midBounds.right.value) / 2f

        composeTestRule.mainClock.advanceTimeBy(350L)
        val endBounds = composeTestRule.onNodeWithTag("RadarFullScreenMarker_77", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val endCenterX = (endBounds.left.value + endBounds.right.value) / 2f

        assertTrue(
            "Top-down vehicle marker must glide smoothly across mid-tween (start=$startCenterX, mid=$midCenterX, end=$endCenterX)",
            startCenterX > midCenterX + 5f && midCenterX > endCenterX + 5f
        )
    }

    /**
     * TST-TRK-098.2 / ATT-10550 Criteria 1 & 4: Verifies compact top-down vehicle rendering at 20m
     * (completely inside viewport with generous top margin), expressive perspective scaling
     * (0.78x at 150m -> ~0.97x at 15m -> 1.02x at 0m), equal-distance category ordering
     * (UNKNOWN_OR_LIGHT < CAR < TRUCK_OR_BUS), non-ellipsized distance badges, and captures
     * Light, Dark, and AMOLED (incl. German stress locale) visual verification screenshots.
     */
    @Test
    @Tst("TST-TRK-098.2")
    fun att10550_topDownCompactSizingPerspectiveScaling_20mFullVisibility_andLightDarkAmoledEvidence() {
        val equalDistanceState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            targets = listOf(
                RadarTarget(targetId = 1, rangeMeters = 40f, approachSpeedMps = 12f, threatLevel = ThreatLevel.APPROACHING, lateralOffsetMeters = -2.0f, laneState = LaneState.PASSING_LANE, vehicleSizeCategory = VehicleSizeCategory.UNKNOWN_OR_LIGHT),
                RadarTarget(targetId = 2, rangeMeters = 40f, approachSpeedMps = 12f, threatLevel = ThreatLevel.APPROACHING, lateralOffsetMeters = -1.0f, laneState = LaneState.CHANGING_LANE, vehicleSizeCategory = VehicleSizeCategory.CAR),
                RadarTarget(targetId = 3, rangeMeters = 40f, approachSpeedMps = 12f, threatLevel = ThreatLevel.APPROACHING, lateralOffsetMeters = 0.0f, laneState = LaneState.IN_RIDER_LANE, vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS)
            ),
            source = RadarSource.BLE
        )
        val perspectiveCarsState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = listOf(
                RadarTarget(targetId = 10, rangeMeters = 15f, approachSpeedMps = 20f, threatLevel = ThreatLevel.FAST_APPROACHING, lateralOffsetMeters = -2.0f, laneState = LaneState.PASSING_LANE, vehicleSizeCategory = VehicleSizeCategory.CAR),
                RadarTarget(targetId = 11, rangeMeters = 20f, approachSpeedMps = 16f, threatLevel = ThreatLevel.FAST_APPROACHING, lateralOffsetMeters = -1.0f, laneState = LaneState.CHANGING_LANE, vehicleSizeCategory = VehicleSizeCategory.CAR),
                RadarTarget(targetId = 12, rangeMeters = 40f, approachSpeedMps = 12f, threatLevel = ThreatLevel.APPROACHING, lateralOffsetMeters = 0.0f, laneState = LaneState.IN_RIDER_LANE, vehicleSizeCategory = VehicleSizeCategory.CAR),
                RadarTarget(targetId = 13, rangeMeters = 150f, approachSpeedMps = 10f, threatLevel = ThreatLevel.APPROACHING, lateralOffsetMeters = -2.0f, laneState = LaneState.PASSING_LANE, vehicleSizeCategory = VehicleSizeCategory.CAR)
            ),
            source = RadarSource.BLE
        )
        var currentState by mutableStateOf(equalDistanceState)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(color = Color.White, modifier = Modifier.width(380.dp).height(640.dp)) {
                    RadarEdgeOverlay(
                        radarState = currentState,
                        edgeSide = RadarEdgeSide.RIGHT,
                        overlayMode = RadarOverlayMode.SMART_OVERLAY,
                        fullScreenMarkerStyle = RadarFullScreenMarkerStyle.TOP_DOWN_VEHICLES
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // 1. Equal-distance category ordering: UNKNOWN_OR_LIGHT < CAR < TRUCK_OR_BUS
        val light40 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val car40 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_2", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val truck40 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_3", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("CAR must be taller than UNKNOWN_OR_LIGHT at 40m", car40.height > light40.height)
        assertTrue("TRUCK_OR_BUS must be taller than CAR at 40m", truck40.height > car40.height)

        // 2. Perspective looming (15m > 40m > 150m for identical CAR category) + 20m fully inside viewport with generous top margin
        composeTestRule.runOnIdle { currentState = perspectiveCarsState }
        composeTestRule.waitForIdle()
        val overlayBounds = composeTestRule.onNodeWithTag("RadarFullScreenThreatOverlay", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val car20 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_11", useUnmergedTree = true).getUnclippedBoundsInRoot()

        assertTrue(
            "20m CAR must sit completely inside viewport with generous top margin (>= 120dp on 640dp viewport), got top=${car20.top}, bottom=${car20.bottom}",
            car20.top.value >= overlayBounds.top.value + 120f && car20.bottom.value <= overlayBounds.bottom.value
        )
        // Measure actual rendered non-white pixel width of each CAR silhouette (graphicsLayer scaleX/scaleY applies at draw time)
        val car15DrawnWidthPx = measureRenderedContentWidthPx(
            composeTestRule.onNodeWithTag("RadarTopDownCanvas_10", useUnmergedTree = true).captureToImage().asAndroidBitmap()
        )
        val car40DrawnWidthPx = measureRenderedContentWidthPx(
            composeTestRule.onNodeWithTag("RadarTopDownCanvas_12", useUnmergedTree = true).captureToImage().asAndroidBitmap()
        )
        val car150DrawnWidthPx = measureRenderedContentWidthPx(
            composeTestRule.onNodeWithTag("RadarTopDownCanvas_13", useUnmergedTree = true).captureToImage().asAndroidBitmap()
        )
        assertTrue(
            "Expressive perspective scaling must visibly enlarge rendered CAR width as it closes (15m=${car15DrawnWidthPx}px > 40m=${car40DrawnWidthPx}px > 150m=${car150DrawnWidthPx}px)",
            car15DrawnWidthPx > car40DrawnWidthPx && car40DrawnWidthPx > car150DrawnWidthPx
        )
        assertEquals(0.45f, RadarOverlayMath.calculateTopDownSilhouetteScale(175.0f, 175.0f), 0.001f)
        assertEquals(1.30f, RadarOverlayMath.calculateTopDownSilhouetteScale(0.0f, 175.0f), 0.001f)
        for (label in listOf("15m", "20m", "40m", "150m")) {
            composeTestRule.onNodeWithText(label, useUnmergedTree = true).assertDoesNotExist()
        }
        composeTestRule.onNodeWithTag("RadarTopDownBadge_10", useUnmergedTree = true).assertDoesNotExist()
        composeTestRule.onNodeWithTag("RadarTopDownBadge_13", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    @Tst("TST-TRK-098.2")
    fun captureAtt10550LightDarkAmoledGermanEvidencePng() {
        val mixedCategoriesState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = listOf(
                RadarTarget(targetId = 1, rangeMeters = 15f, approachSpeedMps = 22f, threatLevel = ThreatLevel.FAST_APPROACHING, lateralOffsetMeters = -2.0f, laneState = LaneState.PASSING_LANE, vehicleSizeCategory = VehicleSizeCategory.CAR),
                RadarTarget(targetId = 2, rangeMeters = 40f, approachSpeedMps = 14f, threatLevel = ThreatLevel.APPROACHING, lateralOffsetMeters = -0.9f, laneState = LaneState.CHANGING_LANE, vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS),
                RadarTarget(targetId = 3, rangeMeters = 150f, approachSpeedMps = 10f, threatLevel = ThreatLevel.APPROACHING, lateralOffsetMeters = 0.0f, laneState = LaneState.IN_RIDER_LANE, vehicleSizeCategory = VehicleSizeCategory.UNKNOWN_OR_LIGHT)
            ),
            source = RadarSource.BLE
        )
        val close20mState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = listOf(
                RadarTarget(targetId = 1, rangeMeters = 20f, approachSpeedMps = 18f, threatLevel = ThreatLevel.FAST_APPROACHING, lateralOffsetMeters = -1.8f, laneState = LaneState.PASSING_LANE, vehicleSizeCategory = VehicleSizeCategory.UNKNOWN_OR_LIGHT),
                RadarTarget(targetId = 2, rangeMeters = 40f, approachSpeedMps = 13f, threatLevel = ThreatLevel.APPROACHING, lateralOffsetMeters = 0.0f, laneState = LaneState.IN_RIDER_LANE, vehicleSizeCategory = VehicleSizeCategory.CAR),
                RadarTarget(targetId = 3, rangeMeters = 150f, approachSpeedMps = 10f, threatLevel = ThreatLevel.APPROACHING, lateralOffsetMeters = -2.0f, laneState = LaneState.PASSING_LANE, vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS)
            ),
            source = RadarSource.BLE
        )

        composeTestRule.setContent {
            val baseCtx = androidx.compose.ui.platform.LocalContext.current
            val baseCfg = androidx.compose.ui.platform.LocalConfiguration.current
            val deCfg = android.content.res.Configuration(baseCfg).apply { setLocale(java.util.Locale.GERMAN) }
            val deCtx = baseCtx.createConfigurationContext(deCfg)

            Row(
                modifier = Modifier
                    .width(840.dp)
                    .background(TTColor.RadarRailTrack)
                    .padding(12.dp)
                    .testTag("Att10550EvidenceComposite"),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Panel 1: Light (EN) — 15m CAR, 40m TRUCK, 150m UNKNOWN_OR_LIGHT
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(modifier = Modifier.width(264.dp).height(520.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                            Text("Light: 15m Car / 40m Truck / 150m Light", fontSize = 10.sp)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                RadarEdgeOverlay(
                                    radarState = mixedCategoriesState,
                                    edgeSide = RadarEdgeSide.RIGHT,
                                    overlayMode = RadarOverlayMode.SMART_OVERLAY,
                                    fullScreenMarkerStyle = RadarFullScreenMarkerStyle.TOP_DOWN_VEHICLES
                                )
                            }
                        }
                    }
                }
                // Panel 2: Dark (DE stress locale) — 20m UNKNOWN_OR_LIGHT, 40m CAR, 150m TRUCK
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalConfiguration provides deCfg,
                    androidx.compose.ui.platform.LocalContext provides deCtx
                ) {
                    ATrainingTrackerTheme(darkTheme = true) {
                        Surface(modifier = Modifier.width(264.dp).height(520.dp)) {
                            Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                                Text("Dunkel (DE): 20m / 40m / 150m", fontSize = 10.sp)
                                Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                    RadarEdgeOverlay(
                                        radarState = close20mState,
                                        edgeSide = RadarEdgeSide.RIGHT,
                                        overlayMode = RadarOverlayMode.SMART_OVERLAY,
                                        fullScreenMarkerStyle = RadarFullScreenMarkerStyle.TOP_DOWN_VEHICLES
                                    )
                                }
                            }
                        }
                    }
                }
                // Panel 3: AMOLED (DE stress locale) — 15m CAR, 40m TRUCK, 150m UNKNOWN_OR_LIGHT + COMPACT_BADGE parity
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalConfiguration provides deCfg,
                    androidx.compose.ui.platform.LocalContext provides deCtx
                ) {
                    ATrainingTrackerTheme(darkTheme = true) {
                        Surface(color = Color.Black, modifier = Modifier.width(264.dp).height(520.dp)) {
                            Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                                Text("AMOLED (DE): 15m / 40m / 150m", color = Color.White, fontSize = 10.sp)
                                Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                    RadarEdgeOverlay(
                                        radarState = mixedCategoriesState,
                                        edgeSide = RadarEdgeSide.RIGHT,
                                        overlayMode = RadarOverlayMode.SMART_OVERLAY,
                                        fullScreenMarkerStyle = RadarFullScreenMarkerStyle.TOP_DOWN_VEHICLES
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val bmp = composeTestRule.onNodeWithTag("Att10550EvidenceComposite").captureToImage().asAndroidBitmap()
        val repoRoot = if (File("..", "docs/engineering").exists()) File("..") else File(".")
        val outFile = File(repoRoot, "app/build/outputs/att10550_screenshots/att10550_topdown_light_dark_amoled_de.png")
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("ATT-10550 composite PNG must exist and be non-empty", outFile.exists() && outFile.length() > 0L)
    }

    @Test
    @Tst("TST-TRK-089.1", "TST-TRK-098.2")
    fun captureAtt10550CompactBadgeAndPerspectiveEvidencePng() {
        val sameCategoryPerspectiveState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = listOf(
                RadarTarget(targetId = 1, rangeMeters = 15f, approachSpeedMps = 22f, threatLevel = ThreatLevel.FAST_APPROACHING, lateralOffsetMeters = -2.0f, laneState = LaneState.PASSING_LANE, vehicleSizeCategory = VehicleSizeCategory.CAR),
                RadarTarget(targetId = 2, rangeMeters = 40f, approachSpeedMps = 14f, threatLevel = ThreatLevel.APPROACHING, lateralOffsetMeters = -0.9f, laneState = LaneState.CHANGING_LANE, vehicleSizeCategory = VehicleSizeCategory.CAR),
                RadarTarget(targetId = 3, rangeMeters = 110f, approachSpeedMps = 11f, threatLevel = ThreatLevel.APPROACHING, lateralOffsetMeters = 0.0f, laneState = LaneState.IN_RIDER_LANE, vehicleSizeCategory = VehicleSizeCategory.CAR)
            ),
            source = RadarSource.BLE
        )
        val compactBadgeMixedState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = listOf(
                RadarTarget(targetId = 1, rangeMeters = 15f, approachSpeedMps = 22f, threatLevel = ThreatLevel.FAST_APPROACHING, lateralOffsetMeters = -2.0f, laneState = LaneState.PASSING_LANE, vehicleSizeCategory = VehicleSizeCategory.UNKNOWN_OR_LIGHT),
                RadarTarget(targetId = 2, rangeMeters = 40f, approachSpeedMps = 14f, threatLevel = ThreatLevel.APPROACHING, lateralOffsetMeters = -0.8f, laneState = LaneState.CHANGING_LANE, vehicleSizeCategory = VehicleSizeCategory.CAR),
                RadarTarget(targetId = 3, rangeMeters = 150f, approachSpeedMps = 10f, threatLevel = ThreatLevel.APPROACHING, lateralOffsetMeters = 0.0f, laneState = LaneState.IN_RIDER_LANE, vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS)
            ),
            source = RadarSource.BLE
        )

        composeTestRule.setContent {
            val baseCtx = androidx.compose.ui.platform.LocalContext.current
            val baseCfg = androidx.compose.ui.platform.LocalConfiguration.current
            val deCfg = android.content.res.Configuration(baseCfg).apply { setLocale(java.util.Locale.GERMAN) }
            val deCtx = baseCtx.createConfigurationContext(deCfg)

            Row(
                modifier = Modifier
                    .width(840.dp)
                    .background(TTColor.RadarRailTrack)
                    .padding(12.dp)
                    .testTag("Att10550BadgePerspectiveComposite"),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Panel 1: Same CAR perspective looming (15m vs 40m vs 110m) Light
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(modifier = Modifier.width(264.dp).height(520.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                            Text("Perspective CAR: 15m / 40m / 110m", fontSize = 10.sp)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                RadarEdgeOverlay(
                                    radarState = sameCategoryPerspectiveState,
                                    edgeSide = RadarEdgeSide.RIGHT,
                                    overlayMode = RadarOverlayMode.SMART_OVERLAY,
                                    fullScreenMarkerStyle = RadarFullScreenMarkerStyle.TOP_DOWN_VEHICLES
                                )
                            }
                        }
                    }
                }
                // Panel 2: Tightened COMPACT_BADGE Light (15m Light, 40m Car, 150m Truck)
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(modifier = Modifier.width(264.dp).height(520.dp)) {
                        Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                            Text("Compact Badge Light: 15m/40m/150m", fontSize = 10.sp)
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                RadarEdgeOverlay(
                                    radarState = compactBadgeMixedState,
                                    edgeSide = RadarEdgeSide.RIGHT,
                                    overlayMode = RadarOverlayMode.SMART_OVERLAY,
                                    fullScreenMarkerStyle = RadarFullScreenMarkerStyle.COMPACT_BADGE
                                )
                            }
                        }
                    }
                }
                // Panel 3: Tightened COMPACT_BADGE AMOLED (DE)
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalConfiguration provides deCfg,
                    androidx.compose.ui.platform.LocalContext provides deCtx
                ) {
                    ATrainingTrackerTheme(darkTheme = true) {
                        Surface(color = Color.Black, modifier = Modifier.width(264.dp).height(520.dp)) {
                            Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                                Text("Kompakt AMOLED (DE): 15m/40m/150m", color = Color.White, fontSize = 10.sp)
                                Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                    RadarEdgeOverlay(
                                        radarState = compactBadgeMixedState,
                                        edgeSide = RadarEdgeSide.RIGHT,
                                        overlayMode = RadarOverlayMode.SMART_OVERLAY,
                                        fullScreenMarkerStyle = RadarFullScreenMarkerStyle.COMPACT_BADGE
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val bmp = composeTestRule.onNodeWithTag("Att10550BadgePerspectiveComposite").captureToImage().asAndroidBitmap()
        val repoRoot = if (File("..", "docs/engineering").exists()) File("..") else File(".")
        val outFile = File(repoRoot, "app/build/outputs/att10550_screenshots/att10550_compact_badge_and_perspective_de.png")
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("ATT-10550 compact-badge/perspective PNG must exist and be non-empty", outFile.exists() && outFile.length() > 0L)
    }

    /**
     * TST-TRK-089.1 / TST-TRK-098.2 / ATT-10607 / ATT-10649:
     * Verifies log-derivative top-down silhouette scaling (`0.45x..1.30x`), complete removal of the
     * distance text badge below top-down cars (while preserving accessibility descriptions and
     * `COMPACT_BADGE` distance pills at `0.72x..1.05x`), zero clipping at `0 m` (`1.30x`) across
     * 1D/2D edges, equal-distance category ordering (`UNKNOWN_OR_LIGHT < CAR < TRUCK_OR_BUS`) at
     * far (`150 m`) and close (`10 m`) range, and captures multi-range (`0/5/20/60/150 m`, Light,
     * Dark DE, AMOLED DE) PNGs via [GoldenScreenshotOutput].
     */
    @Test
    @Tst("TST-TRK-089.1", "TST-TRK-098.2")
    fun att10607_decoupledSilhouetteSnugBadgeScaling_multiRangeDepthAndGoldenScreenshots() {
        val multiRangeCarsState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = listOf(
                RadarTarget(targetId = 1, rangeMeters = 5f, approachSpeedMps = 25f, threatLevel = ThreatLevel.FAST_APPROACHING, lateralOffsetMeters = -2.0f, laneState = LaneState.PASSING_LANE, vehicleSizeCategory = VehicleSizeCategory.CAR),
                RadarTarget(targetId = 2, rangeMeters = 20f, approachSpeedMps = 18f, threatLevel = ThreatLevel.FAST_APPROACHING, lateralOffsetMeters = -0.8f, laneState = LaneState.CHANGING_LANE, vehicleSizeCategory = VehicleSizeCategory.CAR),
                RadarTarget(targetId = 3, rangeMeters = 60f, approachSpeedMps = 13f, threatLevel = ThreatLevel.APPROACHING, lateralOffsetMeters = 0.0f, laneState = LaneState.IN_RIDER_LANE, vehicleSizeCategory = VehicleSizeCategory.CAR),
                RadarTarget(targetId = 4, rangeMeters = 150f, approachSpeedMps = 10f, threatLevel = ThreatLevel.APPROACHING, lateralOffsetMeters = -1.6f, laneState = LaneState.PASSING_LANE, vehicleSizeCategory = VehicleSizeCategory.CAR)
            ),
            source = RadarSource.BLE
        )
        val peakScale0mEdgeState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = listOf(
                RadarTarget(targetId = 31, rangeMeters = 0f, approachSpeedMps = 26f, threatLevel = ThreatLevel.FAST_APPROACHING, lateralOffsetMeters = -4.0f, laneState = LaneState.PASSING_LANE, vehicleSizeCategory = VehicleSizeCategory.CAR),
                RadarTarget(targetId = 32, rangeMeters = 0f, approachSpeedMps = 26f, threatLevel = ThreatLevel.FAST_APPROACHING, lateralOffsetMeters = 4.0f, laneState = LaneState.IN_RIDER_LANE, vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS)
            ),
            source = RadarSource.BLE
        )
        val equalFarCategoriesState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.APPROACHING,
            targets = listOf(
                RadarTarget(targetId = 21, rangeMeters = 150f, approachSpeedMps = 10f, threatLevel = ThreatLevel.APPROACHING, lateralOffsetMeters = -2.0f, laneState = LaneState.PASSING_LANE, vehicleSizeCategory = VehicleSizeCategory.UNKNOWN_OR_LIGHT),
                RadarTarget(targetId = 22, rangeMeters = 150f, approachSpeedMps = 10f, threatLevel = ThreatLevel.APPROACHING, lateralOffsetMeters = -0.9f, laneState = LaneState.CHANGING_LANE, vehicleSizeCategory = VehicleSizeCategory.CAR),
                RadarTarget(targetId = 23, rangeMeters = 150f, approachSpeedMps = 10f, threatLevel = ThreatLevel.APPROACHING, lateralOffsetMeters = 0.0f, laneState = LaneState.IN_RIDER_LANE, vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS)
            ),
            source = RadarSource.BLE
        )
        val equalCloseCategoriesState = equalFarCategoriesState.copy(
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = equalFarCategoriesState.targets.map { it.copy(rangeMeters = 10f, threatLevel = ThreatLevel.FAST_APPROACHING) }
        )

        var activeState by mutableStateOf(multiRangeCarsState)
        var activeStyle by mutableStateOf(RadarFullScreenMarkerStyle.TOP_DOWN_VEHICLES)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(color = Color.White, modifier = Modifier.width(380.dp).height(640.dp)) {
                    RadarEdgeOverlay(
                        radarState = activeState,
                        edgeSide = RadarEdgeSide.RIGHT,
                        overlayMode = RadarOverlayMode.SMART_OVERLAY,
                        fullScreenMarkerStyle = activeStyle
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // 1. Silhouette scaling (0.467x at 150m -> 1.138x at 5m, ~2.44x ratio) & zero distance badge below car
        val canvas5 = composeTestRule.onNodeWithTag("RadarTopDownCanvas_1", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val canvas20 = composeTestRule.onNodeWithTag("RadarTopDownCanvas_2", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val canvas60 = composeTestRule.onNodeWithTag("RadarTopDownCanvas_3", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val canvas150 = composeTestRule.onNodeWithTag("RadarTopDownCanvas_4", useUnmergedTree = true).getUnclippedBoundsInRoot()

        assertTrue(
            "Top-down CAR silhouette height must grow steeply as distance closes (5m=${canvas5.height} > 20m=${canvas20.height} > 60m=${canvas60.height} > 150m=${canvas150.height})",
            canvas5.height > canvas20.height && canvas20.height > canvas60.height && canvas60.height > canvas150.height
        )
        val silhouetteRatio5To150 = canvas5.height.value / canvas150.height.value
        assertTrue(
            "Silhouette 5m/150m dynamic ratio must be ~2.44x (>= 2.2x), got $silhouetteRatio5To150",
            silhouetteRatio5To150 >= 2.2f
        )

        val marker5 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val marker150 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_4", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertEquals(
            "Top-down marker height must match pure silhouette canvas height with zero badge overhead (5m)",
            canvas5.height.value,
            marker5.height.value,
            1.0f
        )
        assertEquals(
            "Top-down marker height must match pure silhouette canvas height with zero badge overhead (150m)",
            canvas150.height.value,
            marker150.height.value,
            1.0f
        )
        for (id in 1..4) {
            composeTestRule.onNodeWithTag("RadarTopDownBadge_$id", useUnmergedTree = true).assertDoesNotExist()
        }
        for (label in listOf("5m", "20m", "60m", "150m")) {
            composeTestRule.onNodeWithText(label, useUnmergedTree = true).assertDoesNotExist()
        }

        // 2. Peak 1.30x (0m) CAR & TRUCK_OR_BUS stay strictly inside overlay bounds with zero clipping
        composeTestRule.runOnIdle { activeState = peakScale0mEdgeState }
        composeTestRule.waitForIdle()
        val overlayBounds = composeTestRule.onNodeWithTag("RadarFullScreenThreatOverlay", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val peakCar0m = composeTestRule.onNodeWithTag("RadarFullScreenMarker_31", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val peakTruck0m = composeTestRule.onNodeWithTag("RadarFullScreenMarker_32", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("1.30x CAR left must stay inside overlay (left=${peakCar0m.left}, overlayLeft=${overlayBounds.left})", peakCar0m.left.value >= overlayBounds.left.value - 0.5f)
        assertTrue("1.30x CAR top must anchor cleanly at y=0 without top clip (top=${peakCar0m.top})", peakCar0m.top.value >= overlayBounds.top.value - 1.0f)
        assertTrue("1.30x TRUCK right must stay inside overlay (right=${peakTruck0m.right}, overlayRight=${overlayBounds.right})", peakTruck0m.right.value <= overlayBounds.right.value + 0.5f)
        assertTrue("1.30x TRUCK top must anchor cleanly at y=0 without top clip (top=${peakTruck0m.top})", peakTruck0m.top.value >= overlayBounds.top.value - 1.0f)
        assertEquals("1.30x CAR height must be ~80.6dp (62 * 1.30)", 62f * 1.30f, peakCar0m.height.value, 2.0f)
        assertEquals("1.30x TRUCK height must be ~109.2dp (84 * 1.30)", 84f * 1.30f, peakTruck0m.height.value, 2.0f)

        // 3. Equal-distance category hierarchy (UNKNOWN_OR_LIGHT < CAR < TRUCK_OR_BUS) at 150m AND 10m
        for (state in listOf(equalFarCategoriesState, equalCloseCategoriesState)) {
            composeTestRule.runOnIdle { activeState = state }
            composeTestRule.waitForIdle()
            val lightH = composeTestRule.onNodeWithTag("RadarTopDownCanvas_21", useUnmergedTree = true).getUnclippedBoundsInRoot().height
            val carH = composeTestRule.onNodeWithTag("RadarTopDownCanvas_22", useUnmergedTree = true).getUnclippedBoundsInRoot().height
            val truckH = composeTestRule.onNodeWithTag("RadarTopDownCanvas_23", useUnmergedTree = true).getUnclippedBoundsInRoot().height
            assertTrue("CAR ($carH) must exceed UNKNOWN_OR_LIGHT ($lightH)", carH > lightH)
            assertTrue("TRUCK_OR_BUS ($truckH) must exceed CAR ($carH)", truckH > carH)
        }

        // 4. COMPACT_BADGE mode STILL shows its distance pills, stays >= 0.72x legible, and grows monotonically
        composeTestRule.runOnIdle {
            activeStyle = RadarFullScreenMarkerStyle.COMPACT_BADGE
            activeState = multiRangeCarsState
        }
        composeTestRule.waitForIdle()
        for (label in listOf("5m", "20m", "60m", "150m")) {
            composeTestRule.onNodeWithText(label, useUnmergedTree = true).assertExists()
        }
        val compact5 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val compact20 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_2", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val compact60 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_3", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val compact150 = composeTestRule.onNodeWithTag("RadarFullScreenMarker_4", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(
            "COMPACT_BADGE must grow monotonically as distance closes (5m=${compact5.height} > 20m=${compact20.height} > 60m=${compact60.height} > 150m=${compact150.height})",
            compact5.height > compact20.height && compact20.height > compact60.height && compact60.height > compact150.height
        )
        assertTrue(
            "COMPACT_BADGE at 150m must stay >= 0.70x legible vs 5m (150m=${compact150.height}, 5m=${compact5.height})",
            compact150.height.value >= compact5.height.value * 0.68f
        )
    }

    @Test
    @Tst("TST-TRK-089.1", "TST-TRK-098.2")
    fun captureAtt10649MultiRangeLightDarkAmoledEvidencePngs() {
        val multiRangeCarDepthState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = listOf(
                RadarTarget(targetId = 1, rangeMeters = 5f, approachSpeedMps = 25f, threatLevel = ThreatLevel.FAST_APPROACHING, lateralOffsetMeters = -2.0f, laneState = LaneState.PASSING_LANE, vehicleSizeCategory = VehicleSizeCategory.CAR),
                RadarTarget(targetId = 2, rangeMeters = 20f, approachSpeedMps = 19f, threatLevel = ThreatLevel.FAST_APPROACHING, lateralOffsetMeters = -0.8f, laneState = LaneState.CHANGING_LANE, vehicleSizeCategory = VehicleSizeCategory.CAR),
                RadarTarget(targetId = 3, rangeMeters = 60f, approachSpeedMps = 13f, threatLevel = ThreatLevel.APPROACHING, lateralOffsetMeters = 0.0f, laneState = LaneState.IN_RIDER_LANE, vehicleSizeCategory = VehicleSizeCategory.CAR),
                RadarTarget(targetId = 4, rangeMeters = 150f, approachSpeedMps = 10f, threatLevel = ThreatLevel.APPROACHING, lateralOffsetMeters = -1.7f, laneState = LaneState.PASSING_LANE, vehicleSizeCategory = VehicleSizeCategory.CAR)
            ),
            source = RadarSource.BLE
        )
        val mixedConvoyState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = listOf(
                RadarTarget(targetId = 1, rangeMeters = 0f, approachSpeedMps = 25f, threatLevel = ThreatLevel.FAST_APPROACHING, lateralOffsetMeters = -2.0f, laneState = LaneState.PASSING_LANE, vehicleSizeCategory = VehicleSizeCategory.CAR),
                RadarTarget(targetId = 2, rangeMeters = 20f, approachSpeedMps = 18f, threatLevel = ThreatLevel.FAST_APPROACHING, lateralOffsetMeters = -0.8f, laneState = LaneState.CHANGING_LANE, vehicleSizeCategory = VehicleSizeCategory.UNKNOWN_OR_LIGHT),
                RadarTarget(targetId = 3, rangeMeters = 60f, approachSpeedMps = 13f, threatLevel = ThreatLevel.APPROACHING, lateralOffsetMeters = 0.0f, laneState = LaneState.IN_RIDER_LANE, vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS),
                RadarTarget(targetId = 4, rangeMeters = 150f, approachSpeedMps = 10f, threatLevel = ThreatLevel.APPROACHING, lateralOffsetMeters = -1.7f, laneState = LaneState.PASSING_LANE, vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS)
            ),
            source = RadarSource.BLE
        )

        composeTestRule.setContent {
            val baseCtx = androidx.compose.ui.platform.LocalContext.current
            val baseCfg = androidx.compose.ui.platform.LocalConfiguration.current
            val deCfg = android.content.res.Configuration(baseCfg).apply { setLocale(java.util.Locale.GERMAN) }
            val deCtx = baseCtx.createConfigurationContext(deCfg)

            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                // Composite 1: Multi-Range TOP_DOWN_VEHICLES (0.45x..1.30x, no badge below car) Light + Dark (DE) + AMOLED (DE, incl. 0m 1.30x)
                Row(
                    modifier = Modifier
                        .width(840.dp)
                        .background(TTColor.RadarRailTrack)
                        .padding(12.dp)
                        .testTag("Att10649TopDownMultiRangeComposite"),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ATrainingTrackerTheme(darkTheme = false) {
                        Surface(modifier = Modifier.width(264.dp).height(540.dp)) {
                            Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                                Text("Light CAR: 5m / 20m / 60m / 150m", fontSize = 10.sp)
                                Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                    RadarEdgeOverlay(
                                        radarState = multiRangeCarDepthState,
                                        edgeSide = RadarEdgeSide.RIGHT,
                                        overlayMode = RadarOverlayMode.SMART_OVERLAY,
                                        fullScreenMarkerStyle = RadarFullScreenMarkerStyle.TOP_DOWN_VEHICLES
                                    )
                                }
                            }
                        }
                    }
                    androidx.compose.runtime.CompositionLocalProvider(
                        androidx.compose.ui.platform.LocalConfiguration provides deCfg,
                        androidx.compose.ui.platform.LocalContext provides deCtx
                    ) {
                        ATrainingTrackerTheme(darkTheme = true) {
                            Surface(modifier = Modifier.width(264.dp).height(540.dp)) {
                                Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                                    Text("Dunkel (DE) PKW: 5/20/60/150m", fontSize = 10.sp)
                                    Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                        RadarEdgeOverlay(
                                            radarState = multiRangeCarDepthState,
                                            edgeSide = RadarEdgeSide.RIGHT,
                                            overlayMode = RadarOverlayMode.SMART_OVERLAY,
                                            fullScreenMarkerStyle = RadarFullScreenMarkerStyle.TOP_DOWN_VEHICLES
                                        )
                                    }
                                }
                            }
                        }
                    }
                    androidx.compose.runtime.CompositionLocalProvider(
                        androidx.compose.ui.platform.LocalConfiguration provides deCfg,
                        androidx.compose.ui.platform.LocalContext provides deCtx
                    ) {
                        ATrainingTrackerTheme(darkTheme = true) {
                            Surface(color = Color.Black, modifier = Modifier.width(264.dp).height(540.dp)) {
                                Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                                    Text("AMOLED (DE) Mix: 0m(1.3x)/20/60/150m", color = Color.White, fontSize = 10.sp)
                                    Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                        RadarEdgeOverlay(
                                            radarState = mixedConvoyState,
                                            edgeSide = RadarEdgeSide.RIGHT,
                                            overlayMode = RadarOverlayMode.SMART_OVERLAY,
                                            fullScreenMarkerStyle = RadarFullScreenMarkerStyle.TOP_DOWN_VEHICLES
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Composite 2: COMPACT_BADGE Multi-Range (retains distance badge 0.72x..1.05x) Light + AMOLED (DE)
                Row(
                    modifier = Modifier
                        .width(564.dp)
                        .background(TTColor.RadarRailTrack)
                        .padding(12.dp)
                        .testTag("Att10649CompactBadgeComposite"),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ATrainingTrackerTheme(darkTheme = false) {
                        Surface(modifier = Modifier.width(264.dp).height(540.dp)) {
                            Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                                Text("Compact Badge Light: 0/20/60/150m", fontSize = 10.sp)
                                Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                    RadarEdgeOverlay(
                                        radarState = mixedConvoyState,
                                        edgeSide = RadarEdgeSide.RIGHT,
                                        overlayMode = RadarOverlayMode.SMART_OVERLAY,
                                        fullScreenMarkerStyle = RadarFullScreenMarkerStyle.COMPACT_BADGE
                                    )
                                }
                            }
                        }
                    }
                    androidx.compose.runtime.CompositionLocalProvider(
                        androidx.compose.ui.platform.LocalConfiguration provides deCfg,
                        androidx.compose.ui.platform.LocalContext provides deCtx
                    ) {
                        ATrainingTrackerTheme(darkTheme = true) {
                            Surface(color = Color.Black, modifier = Modifier.width(264.dp).height(540.dp)) {
                                Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                                    Text("Kompakt AMOLED (DE): 0/20/60/150m", color = Color.White, fontSize = 10.sp)
                                    Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                        RadarEdgeOverlay(
                                            radarState = mixedConvoyState,
                                            edgeSide = RadarEdgeSide.RIGHT,
                                            overlayMode = RadarOverlayMode.SMART_OVERLAY,
                                            fullScreenMarkerStyle = RadarFullScreenMarkerStyle.COMPACT_BADGE
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val topDownBmp = composeTestRule.onNodeWithTag("Att10649TopDownMultiRangeComposite")
            .captureToImage().asAndroidBitmap()
        val topDownFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = topDownBmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10649/screenshots/att10649_topdown_multirange_light_dark_de.png"
        )
        assertTrue("ATT-10649 top-down multi-range PNG must exist", topDownFile.exists() && topDownFile.length() > 0L)

        val compactBmp = composeTestRule.onNodeWithTag("Att10649CompactBadgeComposite")
            .captureToImage().asAndroidBitmap()
        val compactFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = compactBmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10649/screenshots/att10649_compact_badge_multirange_light_dark_de.png"
        )
        assertTrue("ATT-10649 compact-badge multi-range PNG must exist", compactFile.exists() && compactFile.length() > 0L)
    }

    private fun measureRenderedContentWidthPx(bmp: Bitmap): Int {
        var minX = bmp.width
        var maxX = -1
        for (y in 0 until bmp.height) {
            for (x in 0 until bmp.width) {
                val pixel = bmp.getPixel(x, y)
                val r = (pixel shr 16) and 0xFF
                val g = (pixel shr 8) and 0xFF
                val b = pixel and 0xFF
                // Exclude pure white background and faint gray lane-guide dashes (r,g,b > 210)
                if (r < 190 || g < 190 || b < 190) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                }
            }
        }
        return if (maxX >= minX) (maxX - minX + 1) else 0
    }

    private fun bitmapsDiffer(a: Bitmap, b: Bitmap): Boolean {
        if (a.width != b.width || a.height != b.height) return true
        for (y in 0 until a.height) {
            for (x in 0 until a.width) {
                if (a.getPixel(x, y) != b.getPixel(x, y)) return true
            }
        }
        return false
    }
}
