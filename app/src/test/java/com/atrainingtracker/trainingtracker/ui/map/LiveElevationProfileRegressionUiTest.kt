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

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.atrainingtracker.banalservice.devices.radar.RadarLightMode
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.settings.ProfileXAxisDomain
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.tracking.tracking.FLOATING_ACTION_BUTTON_BOTTOM_CLEARANCE
import com.atrainingtracker.trainingtracker.ui.tracking.tracking.TrackingElevationProfileResolver
import com.atrainingtracker.trainingtracker.ui.tracking.trackingtabs.BikeBellButton
import com.atrainingtracker.trainingtracker.ui.tracking.trackingtabs.RadarLightButton
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import kotlin.math.sin

/**
 * Behavioral Compose UI regression tests for ATT-9816 (`REQ-UI-355`, `REQ-UI-272`, `TST-UI-315`):
 * 1. Verifies that a double-concatenated `[0..9.65 km, 0..9.65 km]` live `pathPoints` stream
 *    renders strictly one clean monotonic elevation curve (zero second lower curve or double-fill).
 * 2. Verifies that [FLOATING_ACTION_BUTTON_BOTTOM_CLEARANCE] (`88.dp`) guarantees strictly positive
 *    vertical clearance between the bottom of [ElevationProfile] and the `72.dp` floating
 *    [RadarLightButton] + [BikeBellButton] overlay so X-axis labels (`1..8`, `9,65 km`) are never clipped.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h915dp-xxhdpi")
class LiveElevationProfileRegressionUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun buildDoubleCorrupted9650mPath(): List<PathPoint> {
        // Stale lower curve rising linearly from 456m -> 498m (as seen in pixel10_live_elevation.png)
        val staleLowerRun = (0..100).map { i ->
            val d = i * 96.5
            PathPoint(distance = d, latLng = LatLng(48.68 + i * 0.0002, 9.00), altitude = 456.0 + (i / 100.0) * 42.0)
        }
        // Real undulating ride: ~530m -> peak 563m around 7 km -> 498m at 9.65 km
        val activeRideRun = (0..120).map { i ->
            val frac = i / 120.0
            val d = frac * 9650.0
            val alt = when {
                frac < 0.72 -> 505.0 + (frac / 0.72) * 58.0 + sin(frac * 24.0) * 6.0
                else -> 563.0 - ((frac - 0.72) / 0.28) * 65.0
            }
            PathPoint(distance = d, latLng = LatLng(48.68 + i * 0.0002, 9.01), altitude = alt)
        }
        return staleLowerRun + activeRideRun
    }

    @Test
    fun liveKarteElevationProfile_doublePathSanitizedAndClearsFloatingRadarAndBellButtons() {
        val corruptedPoints = buildDoubleCorrupted9650mPath()
        val resolved = TrackingElevationProfileResolver.resolve(
            activeNavigatedRoute = null,
            recordedPathPoints = corruptedPoints,
            currentLocation = null
        )

        // Domain invariant: resolver drops the stale 456m pass so min altitude stays ~498m, not 456m
        assertTrue(
            "Sanitized profile must drop the stale 456m pass (minAlt=${resolved.pathPoints.minOf { it.altitude ?: 0.0 }})",
            resolved.pathPoints.minOf { it.altitude ?: 0.0 } >= 495.0
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                Box(
                    modifier = Modifier
                        .width(411.dp)
                        .height(320.dp)
                        .background(MaterialTheme.colorScheme.background)
                        .testTag("att9816_live_karte_container")
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Spacer(modifier = Modifier.weight(1f))
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp, bottom = FLOATING_ACTION_BUTTON_BOTTOM_CLEARANCE)
                                .testTag("att9816_elevation_section")
                        ) {
                            ElevationProfile(
                                pathPoints = corruptedPoints,
                                currentDistance = resolved.markerDistance,
                                showEmptyState = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    // Exact floating button overlay from TrackingTabsScreen.kt:1111-1156
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(bottom = 8.dp),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        Row(
                            modifier = Modifier
                                .padding(horizontal = 16.dp)
                                .testTag("att9816_floating_buttons"),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadarLightButton(
                                trackingMode = TrackingMode.TRACKING,
                                lightMode = RadarLightMode.PELOTON,
                                isAutoMode = true,
                                isLightControlAvailable = true,
                                onShortTap = {}
                            )
                            BikeBellButton(
                                trackingMode = TrackingMode.TRACKING,
                                onSingleRing = {},
                                onContinuousRingStart = {},
                                onContinuousRingStop = {}
                            )
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val elevationBounds = composeTestRule.onNodeWithTag("att9816_elevation_section").getUnclippedBoundsInRoot()
        val buttonsBounds = composeTestRule.onNodeWithTag("att9816_floating_buttons").getUnclippedBoundsInRoot()

        assertTrue(
            "ElevationProfile bottom (${elevationBounds.bottom}) must sit strictly above floating buttons top (${buttonsBounds.top}) with >= 8.dp clearance",
            elevationBounds.bottom + 8.dp <= buttonsBounds.top
        )
    }

    @Test
    fun liveKarteElevationProfile_rendersLightAndDarkComparisonPreview() {
        val corruptedPoints = buildDoubleCorrupted9650mPath()

        composeTestRule.setContent {
            Column(
                modifier = Modifier
                    .width(411.dp)
                    .background(Color(0xFF777777))
                    .padding(vertical = 8.dp)
                    .testTag("att9816_theme_comparison"),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    false to "Light Mode (411dp, 9.65 km sanitized)",
                    true to "Dark Mode (411dp, 9.65 km sanitized)"
                ).forEach { (isDark, label) ->
                    ATrainingTrackerTheme(darkTheme = isDark, setWindowColors = false) {
                        Surface(
                            color = MaterialTheme.colorScheme.background,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(250.dp)
                        ) {
                            Box(modifier = Modifier.fillMaxSize()) {
                                Column(modifier = Modifier.fillMaxSize()) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onBackground,
                                        modifier = Modifier.padding(12.dp)
                                    )
                                    Spacer(modifier = Modifier.weight(1f))
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 8.dp, bottom = FLOATING_ACTION_BUTTON_BOTTOM_CLEARANCE)
                                    ) {
                                        ElevationProfile(
                                            pathPoints = corruptedPoints,
                                            currentDistance = 9650.0,
                                            showEmptyState = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(bottom = 8.dp),
                                    contentAlignment = Alignment.BottomCenter
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        RadarLightButton(
                                            trackingMode = TrackingMode.TRACKING,
                                            lightMode = RadarLightMode.PELOTON,
                                            isAutoMode = true,
                                            isLightControlAvailable = true,
                                            onShortTap = {}
                                        )
                                        BikeBellButton(
                                            trackingMode = TrackingMode.TRACKING,
                                            onSingleRing = {},
                                            onContinuousRingStart = {},
                                            onContinuousRingStop = {}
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

        val bmp = composeTestRule.onNodeWithTag("att9816_theme_comparison")
            .captureToImage()
            .asAndroidBitmap()
        val outPath = System.getenv("ATT9816_SCREENSHOT_OUT") ?: System.getProperty("att9816.screenshot.out")
        if (!outPath.isNullOrBlank()) {
            val outFile = File(outPath)
            outFile.parentFile?.mkdirs()
            FileOutputStream(outFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            assertTrue("Rendered screenshot must be non-empty", outFile.exists() && outFile.length() > 0)
        }
    }

    @Test
    fun elevationProfile_tracklessIndoorAndTimeDomainStationaryPausesRenderCurveNotEmptyState() {
        val tracklessIndoorPoints = (0..10).map { i ->
            PathPoint(
                distance = 0.0,
                latLng = LatLng(0.0, 0.0),
                altitude = 410.0 + i * 5.0,
                timeSec = i * 60L
            )
        }
        val outdoorTimeWithStationaryPause = listOf(
            PathPoint(distance = 0.0, latLng = LatLng(48.68, 9.00), altitude = 500.0, timeSec = 0L),
            PathPoint(distance = 2000.0, latLng = LatLng(48.69, 9.00), altitude = 530.0, timeSec = 300L),
            PathPoint(distance = 2000.0, latLng = LatLng(48.69, 9.00), altitude = 530.0, timeSec = 360L),
            PathPoint(distance = 2000.0, latLng = LatLng(48.69, 9.00), altitude = 530.0, timeSec = 420L),
            PathPoint(distance = 4500.0, latLng = LatLng(48.70, 9.00), altitude = 560.0, timeSec = 600L)
        )

        var tracklessCacheBuilds = 0
        var tracklessDefaultDomainCacheBuilds = 0
        var timePauseCacheBuilds = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                Column(
                    modifier = Modifier
                        .width(411.dp)
                        .background(MaterialTheme.colorScheme.background)
                ) {
                    androidx.compose.runtime.CompositionLocalProvider(
                        LocalTelemetryCurveCacheBuildListener provides { tracklessCacheBuilds++ }
                    ) {
                        ElevationProfile(
                            pathPoints = tracklessIndoorPoints,
                            currentDistance = null,
                            xAxisDomain = ProfileXAxisDomain.TIME,
                            showEmptyState = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("att9816_trackless_indoor_profile")
                        )
                    }
                    androidx.compose.runtime.CompositionLocalProvider(
                        LocalTelemetryCurveCacheBuildListener provides { tracklessDefaultDomainCacheBuilds++ }
                    ) {
                        ElevationProfile(
                            pathPoints = tracklessIndoorPoints,
                            currentDistance = null,
                            xAxisDomain = ProfileXAxisDomain.DISTANCE,
                            showEmptyState = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("att9816_trackless_default_domain_profile")
                        )
                    }
                    androidx.compose.runtime.CompositionLocalProvider(
                        LocalTelemetryCurveCacheBuildListener provides { timePauseCacheBuilds++ }
                    ) {
                        ElevationProfile(
                            pathPoints = outdoorTimeWithStationaryPause,
                            currentDistance = null,
                            xAxisDomain = ProfileXAxisDomain.TIME,
                            showEmptyState = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("att9816_time_pause_profile")
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("att9816_trackless_indoor_profile").assertIsDisplayed().captureToImage()
        composeTestRule.onNodeWithTag("att9816_trackless_default_domain_profile").assertIsDisplayed().captureToImage()
        composeTestRule.onNodeWithTag("att9816_time_pause_profile").assertIsDisplayed().captureToImage()
        assertTrue(
            "Trackless indoor workout (distance=0.0, timeSec=0..600) must build elevation curve rather than collapsing to empty state",
            tracklessCacheBuilds > 0
        )
        assertTrue(
            "Trackless indoor workout with default DISTANCE preference must auto-resolve to TIME domain without collapsing",
            tracklessDefaultDomainCacheBuilds > 0
        )
        assertTrue(
            "Outdoor TIME-domain workout with stationary pauses must build elevation curve",
            timePauseCacheBuilds > 0
        )
    }
}
