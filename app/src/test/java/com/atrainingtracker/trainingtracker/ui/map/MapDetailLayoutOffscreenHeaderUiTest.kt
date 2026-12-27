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
import android.content.ContextWrapper
import android.graphics.Bitmap
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneThresholds
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.maps.model.LatLng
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
import java.time.LocalDateTime
import kotlin.math.abs

/**
 * Behavioral Robolectric Compose UI verification for [MapDetailLayout] `showHeader = false`
 * offscreen snapshot header isolation and frame-synchronized capture (`REQ-REV-015`, `TST-REV-016`, `ATT-9168`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class MapDetailLayoutOffscreenHeaderUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun sampleRunningPath(): List<PathPoint> = listOf(
        PathPoint(
            distance = 0.0,
            latLng = LatLng(48.1371, 11.5754),
            timeSec = 0L,
            hr = 142,
            speedMps = 3.2
        ),
        PathPoint(
            distance = 120.0,
            latLng = LatLng(48.1380, 11.5764),
            timeSec = 36L,
            hr = 148,
            speedMps = 3.4
        ),
        PathPoint(
            distance = 240.0,
            latLng = LatLng(48.1390, 11.5774),
            timeSec = 72L,
            hr = 152,
            speedMps = 3.3
        )
    )

    private fun sampleSpeedOverlays(): Map<TelemetryMetricType, List<TelemetrySourceSeries>> = mapOf(
        TelemetryMetricType.SPEED to listOf(
            TelemetrySourceSeries(
                metricType = TelemetryMetricType.SPEED,
                sourceName = "GPS",
                columnName = "SPEED_mps (GPS)",
                points = listOf(
                    TelemetrySourcePoint(0.0, 0L, 3.1),
                    TelemetrySourcePoint(120.0, 36L, 3.3),
                    TelemetrySourcePoint(240.0, 72L, 3.2)
                ),
                meanValue = 3.2
            ),
            TelemetrySourceSeries(
                metricType = TelemetryMetricType.SPEED,
                sourceName = "ATT Fused",
                columnName = "SPEED_mps (ATT Fused)",
                points = listOf(
                    TelemetrySourcePoint(0.0, 0L, 3.2),
                    TelemetrySourcePoint(120.0, 36L, 3.4),
                    TelemetrySourcePoint(240.0, 72L, 3.3)
                ),
                meanValue = 3.3
            )
        )
    )

    // REQ-REV-015 / TST-REV-016
    @Test
    fun idleShowHeaderFalse_allowsTempoLayersClickAndSuppressesDuplicateHeaderSemantics_tstRev016_1() {
        var headerClicks = 0
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                MapDetailLayout(
                    bSportType = BSportType.RUN,
                    zoomFocus = MapZoomFocus.FIT_PRIMARY,
                    activeScrubPath = sampleRunningPath(),
                    displayOptions = MapDetailDisplayOptions(
                        showHeader = false,
                        showMap = false,
                        showElevationProfile = false,
                        showTelemetryCharts = true
                    ),
                    analyticsOptions = MapDetailAnalyticsOptions(multiSensorOverlays = sampleSpeedOverlays()),
                    header = {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp)
                                .clickable { headerClicks++ }
                                .testTag("snapshot_header_node")
                        ) {
                            Text("Snapshot Header Title")
                        }
                    }
                )
            }
        }
        composeTestRule.waitForIdle()

        // Invisible snapshot header must NOT exist in accessibility/semantics tree while idle
        composeTestRule.onNodeWithTag("snapshot_header_node").assertDoesNotExist()
        composeTestRule.onNodeWithText("Snapshot Header Title").assertDoesNotExist()

        // Tapping Tempo multi-source layers icon in top viewport opens source selector cleanly
        composeTestRule.onNodeWithTag("multi_source_layers_button_PACE").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("GPS", substring = true).assertIsDisplayed()
        assertEquals(0, headerClicks)
    }

    // REQ-REV-015 / TST-REV-016
    @Test
    fun idleShowHeaderFalse_allowsSichtbareDiagrammeClick_tstRev016_1() {
        var headerClicks = 0
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                MapDetailLayout(
                    bSportType = BSportType.RUN,
                    zoomFocus = MapZoomFocus.FIT_PRIMARY,
                    activeScrubPath = sampleRunningPath(),
                    displayOptions = MapDetailDisplayOptions(
                        showHeader = false,
                        showMap = false,
                        showElevationProfile = false,
                        showTelemetryCharts = true
                    ),
                    analyticsOptions = MapDetailAnalyticsOptions(multiSensorOverlays = sampleSpeedOverlays()),
                    header = {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp)
                                .clickable { headerClicks++ }
                                .testTag("snapshot_header_node")
                        ) {
                            Text("Snapshot Header Title")
                        }
                    }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("charts_visibility_button").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("charts_visibility_menu_item_SPEED_PACE").assertIsDisplayed()
        assertEquals(0, headerClicks)
    }

    // REQ-REV-015 / TST-REV-016
    @Test
    fun onDemandSnapshotTrigger_recordsFullWidthHeaderInsideClippedContainerWithoutSemanticsLeak_tstRev016_2() {
        var triggerSnapshot by mutableStateOf(false)
        var measuredHeaderSize: IntSize? = null
        var headerDrawCount = 0
        var headerClicks = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                // Clipped container simulates HorizontalPager bounds
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clipToBounds()
                ) {
                    MapDetailLayout(
                        bSportType = BSportType.RUN,
                        zoomFocus = MapZoomFocus.FIT_PRIMARY,
                        activeScrubPath = sampleRunningPath(),
                        displayOptions = MapDetailDisplayOptions(
                            showHeader = false,
                            showMap = false,
                            showElevationProfile = false,
                            showTelemetryCharts = true
                        ),
                        externalSnapshotTrigger = triggerSnapshot,
                        header = {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(120.dp)
                                    .onGloballyPositioned { measuredHeaderSize = it.size }
                                    .drawWithContent {
                                        headerDrawCount++
                                        drawContent()
                                    }
                                    .clickable { headerClicks++ }
                                    .testTag("snapshot_header_node")
                            ) {
                                Text("Snapshot Header Title")
                            }
                        }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        assertNull("Offscreen header must not be composed while idle", measuredHeaderSize)
        composeTestRule.onNodeWithTag("snapshot_header_node").assertDoesNotExist()

        triggerSnapshot = true
        composeTestRule.waitForIdle()
        // Robolectric GraphicsMode.Mode.NATIVE executes the actual View draw pass on captureToImage()
        composeTestRule.onRoot().captureToImage()
        composeTestRule.waitForIdle()

        assertNotNull("Offscreen header must compose and lay out on snapshot trigger", measuredHeaderSize)
        assertTrue("Header width must match full device width (> 0)", (measuredHeaderSize?.width ?: 0) > 0)
        assertTrue("Header height must be > 0", (measuredHeaderSize?.height ?: 0) > 0)
        assertTrue("headerLayer.record must draw offscreen header inside clipped container", headerDrawCount > 0)
        // Semantics must remain completely suppressed even while offscreen snapshotHeader is active
        composeTestRule.onNodeWithTag("snapshot_header_node").assertDoesNotExist()
        composeTestRule.onNodeWithText("Snapshot Header Title").assertDoesNotExist()
        // Foreground Sichtbare Diagramme button remains clickable even while offscreen header is active
        composeTestRule.onNodeWithTag("charts_visibility_button").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("charts_visibility_menu_item_SPEED_PACE").assertIsDisplayed()
        assertEquals(0, headerClicks)
    }

    // REQ-REV-015 / TST-REV-016
    @Test
    fun activeSnapshotWithTransparentForeground_blocksPointerClicksOnOffscreenHeader_tstRev016_2() {
        var measuredHeaderSize: IntSize? = null
        var headerDrawCount = 0
        var headerClicks = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    MapDetailLayout(
                        bSportType = BSportType.RUN,
                        zoomFocus = MapZoomFocus.FIT_PRIMARY,
                        activeScrubPath = sampleRunningPath(),
                        displayOptions = MapDetailDisplayOptions(
                            showHeader = false,
                            showMap = false,
                            showElevationProfile = false,
                            showTelemetryCharts = false
                        ),
                        externalSnapshotTrigger = true,
                        header = {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(120.dp)
                                    .onGloballyPositioned { measuredHeaderSize = it.size }
                                    .drawWithContent {
                                        headerDrawCount++
                                        drawContent()
                                    }
                                    .clickable { headerClicks++ }
                                    .testTag("snapshot_header_node")
                            ) {
                                Text("Snapshot Header Title")
                            }
                        }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureToImage()
        composeTestRule.waitForIdle()

        assertNotNull("Offscreen header must lay out when snapshot is active", measuredHeaderSize)
        assertTrue("Header width must be > 0", (measuredHeaderSize?.width ?: 0) > 0)
        assertTrue("Header height must be > 0", (measuredHeaderSize?.height ?: 0) > 0)
        assertTrue("Offscreen header must draw into headerLayer", headerDrawCount > 0)

        // Tap directly at the center of header()'s (0..width, 0..120.dp) region over transparent foreground
        composeTestRule.onRoot().performTouchInput {
            click(Offset(centerX, 60.dp.toPx()))
        }
        composeTestRule.waitForIdle()
        assertEquals("Offscreen header must never receive clicks even over transparent foreground", 0, headerClicks)
    }

    private fun bitmapContainsColorNear(bitmap: Bitmap, target: Color, tolerance: Int = 28): Boolean {
        val targetArgb = target.toArgb()
        val tr = android.graphics.Color.red(targetArgb)
        val tg = android.graphics.Color.green(targetArgb)
        val tb = android.graphics.Color.blue(targetArgb)
        for (y in 0 until bitmap.height) {
            for (x in 0 until bitmap.width) {
                val px = bitmap.getPixel(x, y)
                if (android.graphics.Color.alpha(px) < 180) continue
                if (abs(android.graphics.Color.red(px) - tr) <= tolerance &&
                    abs(android.graphics.Color.green(px) - tg) <= tolerance &&
                    abs(android.graphics.Color.blue(px) - tb) <= tolerance
                ) {
                    return true
                }
            }
        }
        return false
    }

    private fun sampleWorkoutData(): WorkoutData {
        val now = LocalDateTime.of(2026, 12, 16, 12, 0)
        val start = LatLng(48.1371, 11.5754)
        val end = LatLng(48.1390, 11.5774)
        return WorkoutData(
            id = 42L,
            finished = true,
            fileBaseName = "workout_42",
            workoutName = "Sample Ride",
            sportId = 1L,
            sportName = BSportType.BIKE.name,
            bSportType = BSportType.BIKE,
            startTimeS = 1_700_000_000L,
            formattedDate = "2026-12-16",
            formattedTime = "12:00",
            localDateTime = now,
            equipmentName = null,
            equipmentId = 0L,
            commute = false,
            trainer = false,
            mapPolyline = "",
            encodedAltitudes = "",
            encodedDistances = "",
            uploadToStrava = 0,
            totalDistance = 240.0,
            maxDisplacement = 200.0,
            activeTimeSec = 72L,
            totalTimeSec = 72L,
            avgSpeedMps = 3.3,
            ascentMeters = 10L,
            descentMeters = 10L,
            minAltitude = 500.0,
            maxAltitude = 510.0,
            maxAltitudeLatLng = start,
            maxDisplacementLatLng = end,
            startLatLng = start,
            endLatLng = end,
            description = null,
            goal = null,
            method = null,
            stravaSportName = null,
            stravaActivityData = null,
            clusterId = 0L,
            clusterName = null
        )
    }

    @Tst("TST-STB-052.4")
    @Test
    fun asyncLoadedZoneThresholds_updateMapDetailLayoutAndConsecutiveSnapshotsRemainPure_tstStb052_4() {
        var asyncHrThresholds by mutableStateOf<HeartRateZoneThresholds?>(null)
        var asyncPowerThresholds by mutableStateOf<PowerZoneThresholds?>(null)
        var triggerSnapshot by mutableStateOf(false)
        var headerDrawCount = 0

        // HR 142..152 bpm and Power 220..240 W sit below Z5 under default/null thresholds,
        // then move cleanly into Z5 Dark Violet (TTColor.Zone5) once async thresholds arrive.
        val pathWithPower = sampleRunningPath().mapIndexed { idx, pt ->
            pt.copy(power = 220 + idx * 10)
        }

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false, setWindowColors = false) {
                MapDetailLayout(
                    bSportType = BSportType.BIKE,
                    zoomFocus = MapZoomFocus.FIT_PRIMARY,
                    activeScrubPath = pathWithPower,
                    displayOptions = MapDetailDisplayOptions(
                        showHeader = false,
                        showMap = false,
                        showElevationProfile = false,
                        showTelemetryCharts = true
                    ),
                    analyticsOptions = MapDetailAnalyticsOptions(
                        hrZoneThresholds = asyncHrThresholds,
                        powerZoneThresholds = asyncPowerThresholds
                    ),
                    externalSnapshotTrigger = triggerSnapshot,
                    header = {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(100.dp)
                                .drawWithContent {
                                    headerDrawCount++
                                    drawContent()
                                }
                        ) { Text("Header") }
                    }
                )
            }
        }
        composeTestRule.waitForIdle()

        val hrBeforeBmp = composeTestRule.onNodeWithTag("telemetry_chart_section_HEART_RATE")
            .captureToImage().asAndroidBitmap()
        val pwrBeforeBmp = composeTestRule.onNodeWithTag("telemetry_chart_section_POWER")
            .captureToImage().asAndroidBitmap()
        assertFalse(
            "Before async HR thresholds arrive, 142..152 bpm must NOT render with Zone 5 violet stroke",
            bitmapContainsColorNear(hrBeforeBmp, TTColor.Zone5, tolerance = 28)
        )
        assertFalse(
            "Before async Power thresholds arrive, 220..240 W must NOT render with Zone 5 violet stroke",
            bitmapContainsColorNear(pwrBeforeBmp, TTColor.Zone5, tolerance = 28)
        )

        // Async-loaded historical HR and Power zone thresholds arrive after initial composition
        composeTestRule.runOnIdle {
            asyncHrThresholds = HeartRateZoneThresholds(90, 100, 110, 120)
            asyncPowerThresholds = PowerZoneThresholds(80, 110, 140, 180, 300, 360)
        }
        composeTestRule.waitForIdle()

        val hrAfterBmp = composeTestRule.onNodeWithTag("telemetry_chart_section_HEART_RATE")
            .captureToImage().asAndroidBitmap()
        val pwrAfterBmp = composeTestRule.onNodeWithTag("telemetry_chart_section_POWER")
            .captureToImage().asAndroidBitmap()
        assertTrue(
            "After async HR thresholds (z4Max=120) arrive, remember must recompute and render Zone 5 violet stroke",
            bitmapContainsColorNear(hrAfterBmp, TTColor.Zone5, tolerance = 28)
        )
        assertTrue(
            "After async Power thresholds arrive, remember must recompute and render Zone 5 violet stroke",
            bitmapContainsColorNear(pwrAfterBmp, TTColor.Zone5, tolerance = 28)
        )

        // Trigger consecutive offscreen snapshots without MutableState mutation during drawWithContent
        triggerSnapshot = true
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureToImage()
        composeTestRule.waitForIdle()
        val firstCount = headerDrawCount
        assertTrue("First snapshot must draw offscreen header", firstCount > 0)

        triggerSnapshot = false
        composeTestRule.waitForIdle()
        triggerSnapshot = true
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureToImage()
        composeTestRule.waitForIdle()
        assertTrue("Second consecutive snapshot must re-draw offscreen header cleanly", headerDrawCount > firstCount)
    }

    @Tst("TST-STB-052.4")
    @Test
    fun shareSheetWithNonApplicationContextWrapper_degradesPhotoLookupWithoutClassCastException_tstStb052_4() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()

        GoogleMapsAvailabilityGuard.resetForTesting()
        GoogleMapsAvailabilityGuard.setReadyForTesting(false)
        try {
            composeTestRule.setContent {
                val registryOwner = LocalActivityResultRegistryOwner.current
                val hostContext = LocalContext.current
                val wrappedContext = remember(hostContext) {
                    object : ContextWrapper(hostContext) {
                        override fun getApplicationContext(): Context = this
                    }
                }
                assertFalse(
                    "Wrapped applicationContext must NOT be an Application instance",
                    wrappedContext.applicationContext is Application
                )
                ATrainingTrackerTheme(darkTheme = false, amoled = false, setWindowColors = false) {
                    CompositionLocalProvider(
                        LocalContext provides wrappedContext,
                        LocalActivityResultRegistryOwner provides requireNotNull(registryOwner)
                    ) {
                        MapDetailLayout(
                            bSportType = BSportType.BIKE,
                            zoomFocus = MapZoomFocus.FIT_PRIMARY,
                            activeScrubPath = sampleRunningPath(),
                            displayOptions = MapDetailDisplayOptions(
                                showHeader = false,
                                showMap = true,
                                showElevationProfile = false,
                                showTelemetryCharts = false,
                                showFloatingShareButton = true
                            ),
                            analyticsOptions = MapDetailAnalyticsOptions(workoutData = sampleWorkoutData()),
                            header = {}
                        )
                    }
                }
            }
            composeTestRule.waitForIdle()

            // Tapping Share sets showShareModeSheet = true, executing MapDetailLayout's produceState photo loader
            composeTestRule.onNodeWithContentDescription(baseContext.getString(R.string.share))
                .assertIsDisplayed()
                .performClick()
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithText(baseContext.getString(R.string.share_workout_title))
                .assertIsDisplayed()
        } finally {
            GoogleMapsAvailabilityGuard.resetForTesting()
        }
    }
}
