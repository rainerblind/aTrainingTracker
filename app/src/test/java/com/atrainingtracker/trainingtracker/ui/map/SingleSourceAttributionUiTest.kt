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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.trainingtracker.settings.ProfileXAxisDomain
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutMultiSourceSampleDiscovery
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
 * Behavioral Robolectric Compose UI and Rule 8.5 screenshot verification for single-source sensor
 * attribution pills on Aftermath telemetry graphs (`REQ-PER-044.6`, `TST-PER-052.6`, `ATT-10484`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "en-rUS-w360dp-h1100dp-xxhdpi")
class SingleSourceAttributionUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun allRunningDynamicsEnabledConfig(): TuningConfig = TuningConfig(
        showStepLength = true,
        showVerticalOscillation = true,
        showGroundContactTime = true,
        showVerticalRatio = true,
        showGroundContactBalance = true
    )

    private fun buildSampleRunPath(): List<PathPoint> {
        val origin = LatLng(48.137, 11.575)
        return (0..24).map { i ->
            val progress = i / 24.0
            PathPoint(
                distance = i * 100.0,
                latLng = LatLng(origin.latitude + progress * 0.01, origin.longitude + progress * 0.01),
                timeSec = i * 30L,
                altitude = 510.0 + kotlin.math.sin(progress * Math.PI) * 18.0,
                speedMps = 3.15 + kotlin.math.sin(progress * Math.PI * 2) * 0.2,
                hr = 148 + (i % 8),
                cadence = 86 + (i % 4),
                groundContactTimeMs = 242.0 + kotlin.math.sin(progress * Math.PI * 2) * 8.0,
                stepLengthM = 1.12 + kotlin.math.cos(progress * Math.PI) * 0.05,
                verticalRatioPct = 7.4 + kotlin.math.sin(progress * Math.PI) * 0.4,
                groundContactBalancePct = 50.2 + kotlin.math.sin(progress * Math.PI * 2) * 0.6
            )
        }
    }

    private fun buildMultiSourceGctOverlays(path: List<PathPoint>): Map<TelemetryMetricType, List<TelemetrySourceSeries>> =
        mapOf(
            TelemetryMetricType.GROUND_CONTACT_TIME to listOf(
                TelemetrySourceSeries(
                    metricType = TelemetryMetricType.GROUND_CONTACT_TIME,
                    sourceName = "Polar H10",
                    columnName = "GROUND_CONTACT_TIME (Polar H10)",
                    points = path.map { TelemetrySourcePoint(it.distance, it.timeSec, (it.groundContactTimeMs ?: 242.0) - 2.0) },
                    meanValue = 240.0
                ),
                TelemetrySourceSeries(
                    metricType = TelemetryMetricType.GROUND_CONTACT_TIME,
                    sourceName = "ATT Fused",
                    columnName = "GROUND_CONTACT_TIME_att_fused",
                    points = path.map { TelemetrySourcePoint(it.distance, it.timeSec, (it.groundContactTimeMs ?: 242.0) + 3.0) },
                    meanValue = 245.0
                )
            )
        )

    @Test
    @Tst("TST-PER-052.6")
    fun singleSourceAttribution_rendersNonInteractivePillsAndKeepsMultiSourceUnchanged() {
        val path = buildSampleRunPath()
        val multiOverlays = buildMultiSourceGctOverlays(path)
        val singleSources = mapOf(
            TelemetryMetricType.HEART_RATE to "Polar H10",
            TelemetryMetricType.GROUND_CONTACT_BALANCE to "Polar H10",
            TelemetryMetricType.STEP_LENGTH to "ATT Fused",
            TelemetryMetricType.VERTICAL_RATIO to "ATT Fused"
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                CompositionLocalProvider(LocalSingleSourceNames provides singleSources) {
                    Surface {
                        TelemetryChartStack(
                            path = path,
                            bSportType = BSportType.RUN,
                            tuningConfig = allRunningDynamicsEnabledConfig(),
                            selectedDistance = null,
                            onDistanceSelected = {},
                            activeTelemetryDomain = ProfileXAxisDomain.DISTANCE,
                            isTrackless = false,
                            zoomScale = 1.0f,
                            startDist = 0.0,
                            isPanMode = false,
                            onZoomChanged = { _, _ -> },
                            chartModifier = Modifier.fillMaxWidth(),
                            showVisibilitySelector = false,
                            hiddenCharts = setOf(TelemetryChartKind.SPEED_PACE, TelemetryChartKind.CADENCE),
                            multiSensorOverlays = multiOverlays
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Single-source GROUND_CONTACT_BALANCE displays non-interactive "Polar H10" pill, zero Layers button
        composeTestRule.onNodeWithTag("single_source_attribution_GROUND_CONTACT_BALANCE")
            .assertIsDisplayed()
            .assertContentDescriptionEquals("Data source: Polar H10")
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick))
        composeTestRule.onNodeWithTag("multi_source_layers_button_GROUND_CONTACT_BALANCE").assertDoesNotExist()

        // Single-source STEP_LENGTH & VERTICAL_RATIO display normalized "ATT Fused" pill
        composeTestRule.onNodeWithTag("single_source_attribution_STEP_LENGTH")
            .assertIsDisplayed()
            .assertContentDescriptionEquals("Data source: ATT Fused")
        composeTestRule.onNodeWithTag("single_source_attribution_VERTICAL_RATIO")
            .assertIsDisplayed()
            .assertContentDescriptionEquals("Data source: ATT Fused")

        // Single-source HEART_RATE displays "Polar H10" pill
        composeTestRule.onNodeWithTag("single_source_attribution_HEART_RATE")
            .assertIsDisplayed()
            .assertContentDescriptionEquals("Data source: Polar H10")

        // Multi-source GROUND_CONTACT_TIME keeps interactive Layers button and hides single-source pill
        composeTestRule.onNodeWithTag("single_source_attribution_GROUND_CONTACT_TIME").assertDoesNotExist()
        composeTestRule.onNodeWithTag("multi_source_layers_button_GROUND_CONTACT_TIME")
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Polar H10 (Ø 240 ms)").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNode(
            hasTestTag("multi_source_mean_legend_GROUND_CONTACT_TIME") and
                hasAnyDescendant(hasText("Polar H10", substring = true))
        ).assertIsDisplayed()
    }

    @Test
    @Tst("TST-PER-052.6")
    fun paceChart_resolvesSingleSourceAttributionFromSpeedChannelAndHelper() {
        val path = buildSampleRunPath()
        val speedSourceMap = mapOf(TelemetryMetricType.SPEED to "ATT Fused")

        // Direct helper contract: PACE falls back to SPEED, prefers explicit PACE when present, and hides on >= 2 overlays
        assertEquals(
            "ATT Fused",
            resolveSingleSourceNameForMetric(TelemetryMetricType.PACE, speedSourceMap, emptyList())
        )
        assertEquals(
            "Stryd",
            resolveSingleSourceNameForMetric(
                TelemetryMetricType.PACE,
                mapOf(TelemetryMetricType.SPEED to "GPS", TelemetryMetricType.PACE to "Stryd"),
                emptyList()
            )
        )
        val twoSpeedOverlays = listOf(
            TelemetrySourceSeries(TelemetryMetricType.SPEED, "GPS", "SPEED_mps_gps", emptyList(), 3.1),
            TelemetrySourceSeries(TelemetryMetricType.SPEED, "ATT Fused", "SPEED_mps_att_fused", emptyList(), 3.2)
        )
        assertNull(resolveSingleSourceNameForMetric(TelemetryMetricType.PACE, speedSourceMap, twoSpeedOverlays))

        // Behavioral Compose UI: Running TelemetryChartStack with SPEED_PACE visible renders Pace attribution pill
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                CompositionLocalProvider(LocalSingleSourceNames provides speedSourceMap) {
                    Surface {
                        TelemetryChartStack(
                            path = path,
                            bSportType = BSportType.RUN,
                            tuningConfig = allRunningDynamicsEnabledConfig(),
                            selectedDistance = null,
                            onDistanceSelected = {},
                            activeTelemetryDomain = ProfileXAxisDomain.DISTANCE,
                            isTrackless = false,
                            zoomScale = 1.0f,
                            startDist = 0.0,
                            isPanMode = false,
                            onZoomChanged = { _, _ -> },
                            chartModifier = Modifier.fillMaxWidth(),
                            showVisibilitySelector = false,
                            hiddenCharts = setOf(
                                TelemetryChartKind.CADENCE,
                                TelemetryChartKind.HEART_RATE,
                                TelemetryChartKind.GROUND_CONTACT_TIME,
                                TelemetryChartKind.STEP_LENGTH,
                                TelemetryChartKind.VERTICAL_RATIO,
                                TelemetryChartKind.GROUND_CONTACT_BALANCE
                            ),
                            multiSensorOverlays = emptyMap()
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("single_source_attribution_PACE")
            .assertIsDisplayed()
            .assertContentDescriptionEquals("Data source: ATT Fused")
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick))
        composeTestRule.onNodeWithTag("multi_source_layers_button_PACE").assertDoesNotExist()
    }

    @Test
    @Tst("TST-PER-052.6")
    fun zeroSourceLegacyWorkout_rendersNoAttributionPillAndNoUnknownLabel() {
        val path = buildSampleRunPath()

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface {
                    TelemetryChartStack(
                        path = path,
                        bSportType = BSportType.RUN,
                        tuningConfig = allRunningDynamicsEnabledConfig(),
                        selectedDistance = null,
                        onDistanceSelected = {},
                        activeTelemetryDomain = ProfileXAxisDomain.DISTANCE,
                        isTrackless = false,
                        zoomScale = 1.0f,
                        startDist = 0.0,
                        isPanMode = false,
                        onZoomChanged = { _, _ -> },
                        chartModifier = Modifier.fillMaxWidth(),
                        showVisibilitySelector = false,
                        hiddenCharts = setOf(TelemetryChartKind.SPEED_PACE, TelemetryChartKind.CADENCE),
                        multiSensorOverlays = emptyMap()
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("single_source_attribution_HEART_RATE").assertDoesNotExist()
        composeTestRule.onNodeWithTag("single_source_attribution_GROUND_CONTACT_BALANCE").assertDoesNotExist()
        composeTestRule.onNodeWithTag("single_source_attribution_STEP_LENGTH").assertDoesNotExist()
        composeTestRule.onNodeWithText("Unknown", substring = true, ignoreCase = true).assertDoesNotExist()
    }

    @Test
    @Tst("TST-PER-052.6")
    fun elevationProfile_singleSourceAttribution_alignsWithoutOverlappingInfoIcon() {
        val path = buildSampleRunPath()

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                CompositionLocalProvider(
                    LocalSingleSourceNames provides mapOf(TelemetryMetricType.ALTITUDE to "ATT Fused (Alt/Slope)")
                ) {
                    Surface {
                        ElevationProfile(
                            pathPoints = path,
                            currentDistance = null,
                            showZoomControls = true,
                            showScrubbingBadge = false,
                            bSportType = BSportType.RUN,
                            overlaySeries = emptyList(),
                            headerTitle = "Elevation Profile"
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val pillBounds = composeTestRule.onNodeWithTag("single_source_attribution_ALTITUDE")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val infoBounds = composeTestRule.onNodeWithTag("elevation_profile_legend_button")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()

        assertTrue(
            "Single-source pill must not overlap Elevation (i) icon (pill.right=${pillBounds.right}, info.left=${infoBounds.left})",
            pillBounds.right <= infoBounds.left + 0.5.dp
        )
        composeTestRule.onNodeWithTag("multi_source_layers_button_ALTITUDE").assertDoesNotExist()
    }

    @Test
    @Tst("TST-PER-052.6")
    fun captureEn360dpLightAndDarkScreenshots() {
        val path = buildSampleRunPath()
        val multiOverlays = buildMultiSourceGctOverlays(path)
        val singleSources = mapOf(
            TelemetryMetricType.ALTITUDE to "ATT Fused (Alt/Slope)",
            TelemetryMetricType.HEART_RATE to "Polar H10",
            TelemetryMetricType.GROUND_CONTACT_BALANCE to "Polar H10",
            TelemetryMetricType.STEP_LENGTH to "ATT Fused"
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                CompositionLocalProvider(LocalSingleSourceNames provides singleSources) {
                    Surface {
                        Column(
                            modifier = Modifier
                                .width(360.dp)
                                .padding(vertical = 8.dp)
                                .testTag("single_source_capture_root")
                        ) {
                            ElevationProfile(
                                pathPoints = path,
                                currentDistance = null,
                                showZoomControls = true,
                                showScrubbingBadge = false,
                                bSportType = BSportType.RUN,
                                headerTitle = "Elevation Profile"
                            )
                            TelemetryChartStack(
                                path = path,
                                bSportType = BSportType.RUN,
                                tuningConfig = allRunningDynamicsEnabledConfig(),
                                selectedDistance = null,
                                onDistanceSelected = {},
                                activeTelemetryDomain = ProfileXAxisDomain.DISTANCE,
                                isTrackless = false,
                                zoomScale = 1.0f,
                                startDist = 0.0,
                                isPanMode = false,
                                onZoomChanged = { _, _ -> },
                                chartModifier = Modifier.fillMaxWidth(),
                                showVisibilitySelector = false,
                                hiddenCharts = setOf(
                                    TelemetryChartKind.SPEED_PACE,
                                    TelemetryChartKind.CADENCE,
                                    TelemetryChartKind.VERTICAL_RATIO
                                ),
                                multiSensorOverlays = multiOverlays
                            )
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val bmp = composeTestRule.onNodeWithTag("single_source_capture_root").captureToImage().asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10484/screenshots/01_single_source_en_360dp_100pct.png"
        )
        assertTrue("Expected non-empty EN screenshot: ${outFile.absolutePath}", outFile.length() > 1_000L)
    }

    @Test
    @Tst("TST-PER-052.6")
    @Config(sdk = [34], application = Application::class, qualifiers = "de-rDE-w360dp-h1200dp-xxhdpi", fontScale = 1.3f)
    fun captureDe360dp130PctStressLocaleScreenshotAndAssertBounds() {
        val path = buildSampleRunPath()
        val multiOverlays = buildMultiSourceGctOverlays(path)
        val singleSources = mapOf(
            TelemetryMetricType.ALTITUDE to "ATT Fused (Alt/Slope)",
            TelemetryMetricType.HEART_RATE to "Polar H10",
            TelemetryMetricType.GROUND_CONTACT_BALANCE to "Polar H10",
            TelemetryMetricType.STEP_LENGTH to "ATT Fused"
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true) {
                CompositionLocalProvider(LocalSingleSourceNames provides singleSources) {
                    Surface {
                        Column(
                            modifier = Modifier
                                .width(360.dp)
                                .padding(vertical = 8.dp)
                                .testTag("single_source_de_capture_root")
                        ) {
                            ElevationProfile(
                                pathPoints = path,
                                currentDistance = null,
                                showZoomControls = true,
                                showScrubbingBadge = false,
                                bSportType = BSportType.RUN,
                                headerTitle = "Höhenprofil"
                            )
                            TelemetryChartStack(
                                path = path,
                                bSportType = BSportType.RUN,
                                tuningConfig = allRunningDynamicsEnabledConfig(),
                                selectedDistance = null,
                                onDistanceSelected = {},
                                activeTelemetryDomain = ProfileXAxisDomain.DISTANCE,
                                isTrackless = false,
                                zoomScale = 1.0f,
                                startDist = 0.0,
                                isPanMode = false,
                                onZoomChanged = { _, _ -> },
                                chartModifier = Modifier.fillMaxWidth(),
                                showVisibilitySelector = false,
                                hiddenCharts = setOf(
                                    TelemetryChartKind.SPEED_PACE,
                                    TelemetryChartKind.CADENCE,
                                    TelemetryChartKind.VERTICAL_RATIO
                                ),
                                multiSensorOverlays = multiOverlays
                            )
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val rootBounds = composeTestRule.onNodeWithTag("single_source_de_capture_root").getUnclippedBoundsInRoot()
        for (tag in listOf(
            "single_source_attribution_ALTITUDE",
            "single_source_attribution_HEART_RATE",
            "single_source_attribution_GROUND_CONTACT_BALANCE",
            "single_source_attribution_STEP_LENGTH"
        )) {
            val pillBounds = composeTestRule.onNodeWithTag(tag).assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue(
                "Pill $tag must stay inside 360dp viewport (pill.right=${pillBounds.right}, root.right=${rootBounds.right})",
                pillBounds.right <= rootBounds.right + 0.5.dp
            )
        }
        val elevPillBounds = composeTestRule.onNodeWithTag("single_source_attribution_ALTITUDE").getUnclippedBoundsInRoot()
        val elevInfoBounds = composeTestRule.onNodeWithTag("elevation_profile_legend_button").getUnclippedBoundsInRoot()
        assertTrue(
            "DE 130% Elevation pill must not overlap (i) icon (pill.right=${elevPillBounds.right}, info.left=${elevInfoBounds.left})",
            elevPillBounds.right <= elevInfoBounds.left + 0.5.dp
        )
        composeTestRule.onNodeWithTag("single_source_attribution_GROUND_CONTACT_BALANCE")
            .assertContentDescriptionEquals("Datenquelle: Polar H10")
        composeTestRule.onNodeWithTag("single_source_attribution_ALTITUDE")
            .assertContentDescriptionEquals("Datenquelle: ATT Fused (Höhe/Steigung)")

        val bmp = composeTestRule.onNodeWithTag("single_source_de_capture_root").captureToImage().asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10484/screenshots/02_single_source_de_360dp_130pct.png"
        )
        assertTrue("Expected non-empty DE 130% screenshot: ${outFile.absolutePath}", outFile.length() > 1_000L)
    }

    private fun buildSampleHrvRunPath(): List<PathPoint> {
        val origin = LatLng(48.137, 11.575)
        return (0..24).map { i ->
            val progress = i / 24.0
            PathPoint(
                distance = i * 100.0,
                latLng = LatLng(origin.latitude + progress * 0.01, origin.longitude + progress * 0.01),
                timeSec = i * 30L,
                altitude = 510.0 + kotlin.math.sin(progress * Math.PI) * 18.0,
                hr = 145 + (i % 6),
                hrvDfaA1 = 0.88 - progress * 0.28,
                hrvRmssd = 46.0 - progress * 10.0,
                hrvArtifactRate = 0.5
            )
        }
    }

    private fun buildMultiSourceHrvOverlays(path: List<PathPoint>): Map<TelemetryMetricType, List<TelemetrySourceSeries>> =
        mapOf(
            TelemetryMetricType.HRV_DFA_A1 to listOf(
                TelemetrySourceSeries(
                    metricType = TelemetryMetricType.HRV_DFA_A1,
                    sourceName = "Polar H10",
                    columnName = "HRV_DFA_A1 (Polar H10)",
                    points = path.map { TelemetrySourcePoint(it.distance, it.timeSec, it.hrvDfaA1 ?: 0.8) },
                    meanValue = 0.74
                ),
                TelemetrySourceSeries(
                    metricType = TelemetryMetricType.HRV_DFA_A1,
                    sourceName = "Polar Verity Sense",
                    columnName = "HRV_DFA_A1 (Polar Verity Sense)",
                    points = path.map { TelemetrySourcePoint(it.distance, it.timeSec, (it.hrvDfaA1 ?: 0.8) + 0.06) },
                    meanValue = 0.80
                )
            ),
            TelemetryMetricType.HRV_RMSSD to listOf(
                TelemetrySourceSeries(
                    metricType = TelemetryMetricType.HRV_RMSSD,
                    sourceName = "Polar H10",
                    columnName = "HRV_RMSSD (Polar H10)",
                    points = path.map { TelemetrySourcePoint(it.distance, it.timeSec, it.hrvRmssd ?: 40.0) },
                    meanValue = 41.0
                ),
                TelemetrySourceSeries(
                    metricType = TelemetryMetricType.HRV_RMSSD,
                    sourceName = "Polar Verity Sense",
                    columnName = "HRV_RMSSD (Polar Verity Sense)",
                    points = path.map { TelemetrySourcePoint(it.distance, it.timeSec, (it.hrvRmssd ?: 40.0) + 5.0) },
                    meanValue = 46.0
                )
            )
        )

    @Test
    @Tst("TST-PER-052.6")
    fun hrvCharts_singleSourceRendersPills_andCanonicalOnlyOmitsPills() {
        val path = buildSampleHrvRunPath()
        val singleSources = mapOf(
            TelemetryMetricType.HRV_DFA_A1 to "Polar H10",
            TelemetryMetricType.HRV_RMSSD to "Polar H10"
        )
        val hrvOnlyHidden = setOf(TelemetryChartKind.SPEED_PACE, TelemetryChartKind.HEART_RATE)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                CompositionLocalProvider(LocalSingleSourceNames provides singleSources) {
                    Surface {
                        TelemetryChartStack(
                            path = path,
                            bSportType = BSportType.RUN,
                            tuningConfig = TuningConfig(),
                            selectedDistance = null,
                            onDistanceSelected = {},
                            activeTelemetryDomain = ProfileXAxisDomain.DISTANCE,
                            isTrackless = false,
                            zoomScale = 1.0f,
                            startDist = 0.0,
                            isPanMode = false,
                            onZoomChanged = { _, _ -> },
                            chartModifier = Modifier.fillMaxWidth(),
                            showVisibilitySelector = false,
                            hiddenCharts = hrvOnlyHidden,
                            multiSensorOverlays = emptyMap()
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // AC #1: Single-source HRV_DFA_A1 and HRV_RMSSD render non-interactive [● Polar H10] pills
        for (metric in listOf(TelemetryMetricType.HRV_DFA_A1, TelemetryMetricType.HRV_RMSSD)) {
            composeTestRule.onNodeWithTag("single_source_attribution_${metric.name}")
                .assertIsDisplayed()
                .assertContentDescriptionEquals("Data source: Polar H10")
                .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick))
            composeTestRule.onNodeWithTag("multi_source_layers_button_${metric.name}").assertDoesNotExist()
        }
    }

    @Test
    @Tst("TST-PER-052.6")
    fun hrvCharts_multiSourceSupportsLayersOverlays_andCanonicalOnlyEmitsZeroPills() {
        val path = buildSampleHrvRunPath()
        val multiOverlays = buildMultiSourceHrvOverlays(path)
        val hrvOnlyHidden = setOf(TelemetryChartKind.SPEED_PACE, TelemetryChartKind.HEART_RATE)

        // AC #2: >= 2 HRV sources -> Layers toggle & mean legend without single-source pill
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface {
                    TelemetryChartStack(
                        path = path,
                        bSportType = BSportType.RUN,
                        tuningConfig = TuningConfig(),
                        selectedDistance = null,
                        onDistanceSelected = {},
                        activeTelemetryDomain = ProfileXAxisDomain.DISTANCE,
                        isTrackless = false,
                        zoomScale = 1.0f,
                        startDist = 0.0,
                        isPanMode = false,
                        onZoomChanged = { _, _ -> },
                        chartModifier = Modifier.fillMaxWidth(),
                        showVisibilitySelector = false,
                        hiddenCharts = hrvOnlyHidden,
                        multiSensorOverlays = multiOverlays
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("single_source_attribution_HRV_DFA_A1").assertDoesNotExist()
        composeTestRule.onNodeWithTag("single_source_attribution_HRV_RMSSD").assertDoesNotExist()

        composeTestRule.onNodeWithTag("multi_source_layers_button_HRV_DFA_A1")
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Polar Verity Sense (Ø 0.80)").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNode(
            hasTestTag("multi_source_mean_legend_HRV_DFA_A1") and
                hasAnyDescendant(hasText("Polar Verity Sense", substring = true))
        ).assertIsDisplayed()

        composeTestRule.onNodeWithTag("multi_source_layers_button_HRV_RMSSD")
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Polar Verity Sense (Ø 46.0 ms)").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNode(
            hasTestTag("multi_source_mean_legend_HRV_RMSSD") and
                hasAnyDescendant(hasText("Polar Verity Sense", substring = true))
        ).assertIsDisplayed()
    }

    @Test
    @Tst("TST-PER-052.6")
    fun hrvCharts_canonicalOnlyLegacyWorkout_omitsAttributionPills() {
        val path = buildSampleHrvRunPath()
        val hrvOnlyHidden = setOf(TelemetryChartKind.SPEED_PACE, TelemetryChartKind.HEART_RATE)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface {
                    TelemetryChartStack(
                        path = path,
                        bSportType = BSportType.RUN,
                        tuningConfig = TuningConfig(),
                        selectedDistance = null,
                        onDistanceSelected = {},
                        activeTelemetryDomain = ProfileXAxisDomain.DISTANCE,
                        isTrackless = false,
                        zoomScale = 1.0f,
                        startDist = 0.0,
                        isPanMode = false,
                        onZoomChanged = { _, _ -> },
                        chartModifier = Modifier.fillMaxWidth(),
                        showVisibilitySelector = false,
                        hiddenCharts = hrvOnlyHidden,
                        multiSensorOverlays = emptyMap()
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("single_source_attribution_HRV_DFA_A1").assertDoesNotExist()
        composeTestRule.onNodeWithTag("single_source_attribution_HRV_RMSSD").assertDoesNotExist()
        composeTestRule.onNodeWithTag("multi_source_layers_button_HRV_DFA_A1").assertDoesNotExist()
        composeTestRule.onNodeWithTag("multi_source_layers_button_HRV_RMSSD").assertDoesNotExist()
        composeTestRule.onNodeWithText("Unknown", substring = true, ignoreCase = true).assertDoesNotExist()
    }

    @Test
    @Tst("TST-PER-052.6")
    fun captureHrvSingleSourceEn360dpScreenshot() {
        val path = buildSampleHrvRunPath()
        val singleSources = mapOf(
            TelemetryMetricType.HRV_DFA_A1 to "Polar H10",
            TelemetryMetricType.HRV_RMSSD to "Polar H10"
        )
        val hrvOnlyHidden = setOf(TelemetryChartKind.SPEED_PACE, TelemetryChartKind.HEART_RATE)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                CompositionLocalProvider(LocalSingleSourceNames provides singleSources) {
                    Surface {
                        Column(
                            modifier = Modifier
                                .width(360.dp)
                                .padding(vertical = 8.dp)
                                .testTag("hrv_single_source_capture_root")
                        ) {
                            TelemetryChartStack(
                                path = path,
                                bSportType = BSportType.RUN,
                                tuningConfig = TuningConfig(),
                                selectedDistance = null,
                                onDistanceSelected = {},
                                activeTelemetryDomain = ProfileXAxisDomain.DISTANCE,
                                isTrackless = false,
                                zoomScale = 1.0f,
                                startDist = 0.0,
                                isPanMode = false,
                                onZoomChanged = { _, _ -> },
                                chartModifier = Modifier.fillMaxWidth(),
                                showVisibilitySelector = false,
                                hiddenCharts = hrvOnlyHidden,
                                multiSensorOverlays = emptyMap()
                            )
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val rootBounds = composeTestRule.onNodeWithTag("hrv_single_source_capture_root").getUnclippedBoundsInRoot()
        for (metric in listOf(TelemetryMetricType.HRV_DFA_A1, TelemetryMetricType.HRV_RMSSD)) {
            val pillBounds = composeTestRule.onNodeWithTag("single_source_attribution_${metric.name}")
                .assertIsDisplayed()
                .getUnclippedBoundsInRoot()
            assertTrue(
                "HRV pill ${metric.name} must stay inside 360dp viewport (pill.right=${pillBounds.right}, root.right=${rootBounds.right})",
                pillBounds.right <= rootBounds.right + 0.5.dp
            )
        }

        val bmp = composeTestRule.onNodeWithTag("hrv_single_source_capture_root").captureToImage().asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10581/screenshots/01_hrv_single_source_en_360dp.png"
        )
        assertTrue("Expected non-empty HRV screenshot: ${outFile.absolutePath}", outFile.length() > 1_000L)
    }

    @Test
    @Tst("TST-PER-052.6")
    fun hrvCharts_suppressVirtualHrvMetricsAlongsidePolarH10_andCaptureVerificationScreenshot_ATT10834() {
        val existingColumns = listOf(
            SensorType.HRV_DFA_A1.name,
            "${SensorType.HRV_DFA_A1.name} (Polar H10)",
            "${SensorType.HRV_DFA_A1.name} (HRV metrics)",
            SensorType.HRV_RMSSD.name,
            "${SensorType.HRV_RMSSD.name} (Polar H10)",
            "${SensorType.HRV_RMSSD.name} (HRV metrics)"
        )
        val multiOverlays = emptyMap<TelemetryMetricType, List<TelemetrySourceSeries>>()
        assertTrue(
            "Discovery must emit 0 multi-source overlays when only Polar H10 + virtual HRV metrics exist",
            WorkoutMultiSourceSampleDiscovery.discoverMultiSourceOverlayColumns(existingColumns).isEmpty()
        )
        val singleSources = WorkoutMultiSourceSampleDiscovery.resolveSingleSourceNames(existingColumns, multiOverlays)
        assertEquals("Polar H10", singleSources[TelemetryMetricType.HRV_DFA_A1])
        assertEquals("Polar H10", singleSources[TelemetryMetricType.HRV_RMSSD])

        val path = buildSampleHrvRunPath()
        val hrvOnlyHidden = setOf(TelemetryChartKind.SPEED_PACE, TelemetryChartKind.HEART_RATE)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                CompositionLocalProvider(LocalSingleSourceNames provides singleSources) {
                    Surface {
                        Column(
                            modifier = Modifier
                                .width(360.dp)
                                .padding(vertical = 8.dp)
                                .testTag("hrv_dedup_capture_root_att10834")
                        ) {
                            TelemetryChartStack(
                                path = path,
                                bSportType = BSportType.RUN,
                                tuningConfig = TuningConfig(),
                                selectedDistance = null,
                                onDistanceSelected = {},
                                activeTelemetryDomain = ProfileXAxisDomain.DISTANCE,
                                isTrackless = false,
                                zoomScale = 1.0f,
                                startDist = 0.0,
                                isPanMode = false,
                                onZoomChanged = { _, _ -> },
                                chartModifier = Modifier.fillMaxWidth(),
                                showVisibilitySelector = false,
                                hiddenCharts = hrvOnlyHidden,
                                multiSensorOverlays = multiOverlays
                            )
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        for (metric in listOf(TelemetryMetricType.HRV_DFA_A1, TelemetryMetricType.HRV_RMSSD)) {
            composeTestRule.onNodeWithTag("single_source_attribution_${metric.name}")
                .assertIsDisplayed()
                .assertContentDescriptionEquals("Data source: Polar H10")
            composeTestRule.onNodeWithTag("multi_source_layers_button_${metric.name}").assertDoesNotExist()
        }
        composeTestRule.onNodeWithText("HRV metrics", substring = true, ignoreCase = true).assertDoesNotExist()

        val bmp = composeTestRule.onNodeWithTag("hrv_dedup_capture_root_att10834").captureToImage().asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10834/screenshots/01_hrv_dedup_single_source_en_360dp.png"
        )
        assertTrue("Expected non-empty ATT-10834 HRV screenshot: ${outFile.absolutePath}", outFile.length() > 1_000L)
    }
}
