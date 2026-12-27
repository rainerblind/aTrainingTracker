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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

/**
 * Behavioral Robolectric Compose UI verification for `ATT-9714` (`REQ-PER-044.3` / `TST-PER-052.3`):
 * Verifies single-row inline header alignment of `ElevationProfile` (`Höhenprofil` + `Layers` + `(i)`)
 * and `TelemetryMetricGraph` (`Heading` + `Layers`), matched button geometry, right-edge parity,
 * compact vertical gap above graph canvases, German long-label wrapping safety, and landscape/dark modes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class ChartHeaderInlineAlignmentUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun buildSamplePath(): List<PathPoint> = listOf(
        PathPoint(distance = 0.0, latLng = LatLng(48.660, 9.060), altitude = 435.0, timeSec = 0L, speedMps = 5.2, hr = 132),
        PathPoint(distance = 500.0, latLng = LatLng(48.665, 9.065), altitude = 448.0, timeSec = 95L, speedMps = 6.1, hr = 148),
        PathPoint(distance = 1000.0, latLng = LatLng(48.670, 9.070), altitude = 432.0, timeSec = 180L, speedMps = 5.8, hr = 142),
        PathPoint(distance = 1890.0, latLng = LatLng(48.675, 9.075), altitude = 438.0, timeSec = 374L, speedMps = 0.8, hr = 124)
    )

    private fun buildMultiSourceOverlays(): Map<TelemetryMetricType, List<TelemetrySourceSeries>> = mapOf(
        TelemetryMetricType.ALTITUDE to listOf(
            TelemetrySourceSeries(
                metricType = TelemetryMetricType.ALTITUDE,
                sourceName = "ATT Fused (Alt/Slope)",
                columnName = "ALTITUDE (att_fused_altitude_slope)",
                points = listOf(
                    TelemetrySourcePoint(0.0, 0L, 435.0),
                    TelemetrySourcePoint(500.0, 95L, 449.0),
                    TelemetrySourcePoint(1890.0, 374L, 438.0)
                ),
                meanValue = 441.0
            ),
            TelemetrySourceSeries(
                metricType = TelemetryMetricType.ALTITUDE,
                sourceName = "Barometer",
                columnName = "ALTITUDE (Barometer)",
                points = listOf(
                    TelemetrySourcePoint(0.0, 0L, 433.0),
                    TelemetrySourcePoint(500.0, 95L, 447.0),
                    TelemetrySourcePoint(1890.0, 374L, 437.0)
                ),
                meanValue = 439.0
            )
        ),
        TelemetryMetricType.SPEED to listOf(
            TelemetrySourceSeries(
                metricType = TelemetryMetricType.SPEED,
                sourceName = "GPS",
                columnName = "SPEED_mps_gps",
                points = listOf(
                    TelemetrySourcePoint(0.0, 0L, 5.1),
                    TelemetrySourcePoint(500.0, 95L, 6.0),
                    TelemetrySourcePoint(1890.0, 374L, 0.8)
                ),
                meanValue = 5.0
            ),
            TelemetrySourceSeries(
                metricType = TelemetryMetricType.SPEED,
                sourceName = "ATT Fused",
                columnName = "SPEED_mps_att_fused",
                points = listOf(
                    TelemetrySourcePoint(0.0, 0L, 5.3),
                    TelemetrySourcePoint(500.0, 95L, 6.2),
                    TelemetrySourcePoint(1890.0, 374L, 0.8)
                ),
                meanValue = 5.2
            )
        )
    )

    @Test
    fun mapDetailLayout_alignsElevationAndTelemetryHeaderIconsInlineWithCompactGap() {
        // ATT-9714 / REQ-PER-044.3 / TST-PER-052.3
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface {
                    MapDetailLayout(
                        bSportType = BSportType.BIKE,
                        zoomFocus = MapZoomFocus.FIT_PRIMARY,
                        activeScrubPath = buildSamplePath(),
                        header = { Text("Zum Bäcker #61") },
                        displayOptions = MapDetailDisplayOptions(
                            showMap = false,
                            showZoomControls = true,
                            showElevationProfile = true,
                            showTelemetryCharts = true
                        ),
                        analyticsOptions = MapDetailAnalyticsOptions(
                            externalScrubDistance = 1890.0,
                            multiSensorOverlays = buildMultiSourceOverlays()
                        )
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        val elevTitleBounds = composeTestRule.onNodeWithTag("elevation_profile_header_title").getUnclippedBoundsInRoot()
        val elevLayersBounds = composeTestRule.onNodeWithTag("multi_source_layers_button_ALTITUDE").getUnclippedBoundsInRoot()
        val elevInfoBounds = composeTestRule.onNodeWithTag("elevation_profile_legend_button").getUnclippedBoundsInRoot()
        val elevHeaderRowBounds = composeTestRule.onNodeWithTag("elevation_profile_header_row").getUnclippedBoundsInRoot()
        val elevCanvasBounds = composeTestRule.onNodeWithTag("elevation_profile_canvas_container").getUnclippedBoundsInRoot()

        // 1. Elevation Profile: Title, Layers, and (i) share the same horizontal center line
        val elevTitleCenterY = (elevTitleBounds.top + elevTitleBounds.bottom) / 2f
        val elevLayersCenterY = (elevLayersBounds.top + elevLayersBounds.bottom) / 2f
        val elevInfoCenterY = (elevInfoBounds.top + elevInfoBounds.bottom) / 2f
        assertTrue(
            "Elevation Layers icon must align vertically with heading (title=$elevTitleCenterY, layers=$elevLayersCenterY)",
            abs((elevTitleCenterY - elevLayersCenterY).value) <= 2f
        )
        assertTrue(
            "Elevation (i) icon must align vertically with Layers icon (layers=$elevLayersCenterY, info=$elevInfoCenterY)",
            abs((elevLayersCenterY - elevInfoCenterY).value) <= 2f
        )
        // Layers sits cleanly left of (i) without overlap
        assertTrue(
            "Elevation Layers button must sit strictly left of (i) button (layers.right=${elevLayersBounds.right}, info.left=${elevInfoBounds.left})",
            elevLayersBounds.right <= elevInfoBounds.left + 0.5.dp
        )
        // Matched button dimensions (36.dp x 36.dp)
        assertEquals(CHART_HEADER_ACTION_BUTTON_SIZE.value, (elevLayersBounds.right - elevLayersBounds.left).value, 1f)
        assertEquals(CHART_HEADER_ACTION_BUTTON_SIZE.value, (elevInfoBounds.right - elevInfoBounds.left).value, 1f)

        // 2. Elevation Profile: Compact gap directly from header row to canvas container (no extra rows in between)
        assertTrue(
            "Elevation canvas must sit immediately below header row (gap=${elevCanvasBounds.top - elevHeaderRowBounds.bottom})",
            (elevCanvasBounds.top - elevHeaderRowBounds.bottom) <= 2.dp
        )

        // 3. Telemetry Speed chart: Title and Layers icon share the same horizontal row & right-edge aligns with Elevation (i)
        val speedTitleBounds = composeTestRule.onNodeWithTag("telemetry_chart_header_title_SPEED").getUnclippedBoundsInRoot()
        val speedLayersBounds = composeTestRule.onNodeWithTag("multi_source_layers_button_SPEED").getUnclippedBoundsInRoot()
        val speedHeaderRowBounds = composeTestRule.onNodeWithTag("telemetry_chart_header_row_SPEED").getUnclippedBoundsInRoot()
        val speedCanvasBounds = composeTestRule.onNodeWithTag("telemetry_chart_canvas_SPEED").getUnclippedBoundsInRoot()

        val speedTitleCenterY = (speedTitleBounds.top + speedTitleBounds.bottom) / 2f
        val speedLayersCenterY = (speedLayersBounds.top + speedLayersBounds.bottom) / 2f
        assertTrue(
            "Speed Layers icon must align inline with heading (title=$speedTitleCenterY, layers=$speedLayersCenterY)",
            abs((speedTitleCenterY - speedLayersCenterY).value) <= 2f
        )
        assertTrue(
            "Speed Layers right edge must match Elevation (i) right edge (speed=${speedLayersBounds.right}, elev=${elevInfoBounds.right})",
            abs((speedLayersBounds.right - elevInfoBounds.right).value) <= 1.5f
        )
        assertTrue(
            "Speed canvas must sit immediately below header row (gap=${speedCanvasBounds.top - speedHeaderRowBounds.bottom})",
            (speedCanvasBounds.top - speedHeaderRowBounds.bottom) <= 2.dp
        )

        // 4. Independent interactive pickers still open & toggle mean legend cleanly
        composeTestRule.onNodeWithTag("multi_source_layers_button_SPEED").performClick()
        composeTestRule.onNodeWithText("GPS", substring = true).performClick()
        composeTestRule.onNodeWithTag("multi_source_mean_legend_SPEED").assertIsDisplayed()
        composeTestRule.onNodeWithTag("multi_source_mean_legend_ALTITUDE").assertDoesNotExist()
    }

    @Test
    fun elevationProfile_withoutMultiSourceOverlays_keepsInfoIconInlineRightAligned() {
        // ATT-9714: When overlaySeries.size < 2, (i) remains cleanly right-aligned on the heading row
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true) {
                Surface {
                    ElevationProfile(
                        pathPoints = buildSamplePath(),
                        currentDistance = 500.0,
                        showZoomControls = true,
                        showScrubbingBadge = false,
                        bSportType = BSportType.BIKE,
                        overlaySeries = emptyList(),
                        headerTitle = "Höhenprofil"
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("multi_source_layers_button_ALTITUDE").assertDoesNotExist()
        val titleBounds = composeTestRule.onNodeWithTag("elevation_profile_header_title").getUnclippedBoundsInRoot()
        val infoBounds = composeTestRule.onNodeWithTag("elevation_profile_legend_button").getUnclippedBoundsInRoot()
        val rowBounds = composeTestRule.onNodeWithTag("elevation_profile_header_row").getUnclippedBoundsInRoot()

        val titleCenterY = (titleBounds.top + titleBounds.bottom) / 2f
        val infoCenterY = (infoBounds.top + infoBounds.bottom) / 2f
        assertTrue(
            "Single-source (i) button must remain vertically centered with heading",
            abs((titleCenterY - infoCenterY).value) <= 2f
        )
        assertTrue(
            "Single-source (i) button must stay pinned near right edge of header row (info.right=${infoBounds.right}, row.right=${rowBounds.right})",
            (rowBounds.right - infoBounds.right) <= 12.dp
        )
    }

    @Test
    fun longGermanChartHeading_neverOverlapsInlineLayersIcon() {
        // ATT-9714 + Design Guidelines §4/§5.6: Long German scrub readouts wrap cleanly without colliding with trailing icon
        val speedOverlays = buildMultiSourceOverlays()[TelemetryMetricType.SPEED].orEmpty()
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true) {
                Surface {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        TelemetryMetricGraph(
                            pathPoints = buildSamplePath(),
                            metricType = TelemetryMetricType.SPEED,
                            currentDistance = 500.0,
                            onDistanceSelected = {},
                            bSportType = BSportType.BIKE,
                            overlaySeries = speedOverlays,
                            headerTitle = "Geschwindigkeit: 22,0 km/h • GPS: 21,6 km/h • ATT Fused: 22,3 km/h"
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val titleBounds = composeTestRule.onNodeWithTag("telemetry_chart_header_title_SPEED").getUnclippedBoundsInRoot()
        val layersBounds = composeTestRule.onNodeWithTag("multi_source_layers_button_SPEED").getUnclippedBoundsInRoot()
        val rowBounds = composeTestRule.onNodeWithTag("telemetry_chart_header_row_SPEED").getUnclippedBoundsInRoot()

        composeTestRule.onNodeWithTag("multi_source_layers_button_SPEED").assertIsDisplayed()
        assertTrue(
            "Heading text must not overlap trailing Layers icon (title.right=${titleBounds.right}, layers.left=${layersBounds.left})",
            titleBounds.right <= layersBounds.left + 0.5.dp
        )
        assertTrue(
            "Layers icon must stay completely inside row bounds (layers.right=${layersBounds.right}, row.right=${rowBounds.right})",
            layersBounds.right <= rowBounds.right + 0.5.dp
        )
    }

    @Test
    @Config(qualifiers = "w915dp-h412dp-land-xxhdpi")
    fun landscapeDarkMode_alignsElevationAndSpeedHeaderIconsInlineAndRightEdgesMatch() {
        // ATT-9714: Landscape + Dark mode inline header alignment & right-edge parity
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true) {
                Surface {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        ElevationProfile(
                            pathPoints = buildSamplePath(),
                            currentDistance = 500.0,
                            showZoomControls = true,
                            showScrubbingBadge = false,
                            bSportType = BSportType.BIKE,
                            alignWithTelemetryCharts = true,
                            overlaySeries = buildMultiSourceOverlays()[TelemetryMetricType.ALTITUDE].orEmpty(),
                            headerTitle = "Höhenprofil"
                        )
                        TelemetryMetricGraph(
                            pathPoints = buildSamplePath(),
                            metricType = TelemetryMetricType.SPEED,
                            currentDistance = 500.0,
                            onDistanceSelected = {},
                            bSportType = BSportType.BIKE,
                            overlaySeries = buildMultiSourceOverlays()[TelemetryMetricType.SPEED].orEmpty(),
                            headerTitle = "Geschwindigkeit: 22,0 km/h"
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val elevTitleBounds = composeTestRule.onNodeWithTag("elevation_profile_header_title").getUnclippedBoundsInRoot()
        val elevLayersBounds = composeTestRule.onNodeWithTag("multi_source_layers_button_ALTITUDE").getUnclippedBoundsInRoot()
        val elevInfoBounds = composeTestRule.onNodeWithTag("elevation_profile_legend_button").getUnclippedBoundsInRoot()
        val speedTitleBounds = composeTestRule.onNodeWithTag("telemetry_chart_header_title_SPEED").getUnclippedBoundsInRoot()
        val speedLayersBounds = composeTestRule.onNodeWithTag("multi_source_layers_button_SPEED").getUnclippedBoundsInRoot()

        assertTrue(
            "Landscape elevation Layers icon must align vertically with heading",
            abs((((elevTitleBounds.top + elevTitleBounds.bottom) / 2f) - ((elevLayersBounds.top + elevLayersBounds.bottom) / 2f)).value) <= 2f
        )
        assertTrue(
            "Landscape elevation (i) icon must align vertically with heading",
            abs((((elevTitleBounds.top + elevTitleBounds.bottom) / 2f) - ((elevInfoBounds.top + elevInfoBounds.bottom) / 2f)).value) <= 2f
        )
        assertTrue(
            "Landscape speed Layers icon must align vertically with heading",
            abs((((speedTitleBounds.top + speedTitleBounds.bottom) / 2f) - ((speedLayersBounds.top + speedLayersBounds.bottom) / 2f)).value) <= 2f
        )
        assertTrue(
            "Landscape right edges of Elevation (i) and Speed Layers must match",
            abs((elevInfoBounds.right - speedLayersBounds.right).value) <= 1.5f
        )
    }

    @Test
    @Config(qualifiers = "w915dp-h412dp-land-xxhdpi")
    fun landscapeMapDetailLayout_placesElevationHeaderIconsBelowZoomToolbarAndClickable() {
        // ATT-9714 Stage 6 Bounce 1: Landscape MapDetailLayout must reserve TOOLBAR_HEIGHT above
        // ElevationProfileSection when it is the top section so Layers and (i) stay unobstructed and clickable.
        val context = ApplicationProvider.getApplicationContext<Context>()
        val zoomInDesc = context.getString(R.string.zoom_in)
        val under2Label = context.getString(R.string.grade_legend_under_2)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface {
                    MapDetailLayout(
                        bSportType = BSportType.BIKE,
                        zoomFocus = MapZoomFocus.FIT_PRIMARY,
                        activeScrubPath = buildSamplePath(),
                        header = { Text("Landscape Ride") },
                        displayOptions = MapDetailDisplayOptions(
                            showHeader = false,
                            showMap = false,
                            showZoomControls = true,
                            showElevationProfile = true,
                            showTelemetryCharts = true
                        ),
                        analyticsOptions = MapDetailAnalyticsOptions(
                            multiSensorOverlays = buildMultiSourceOverlays()
                        )
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        val zoomInBounds = composeTestRule.onNodeWithContentDescription(zoomInDesc).getUnclippedBoundsInRoot()
        val elevLayersBounds = composeTestRule.onNodeWithTag("multi_source_layers_button_ALTITUDE").getUnclippedBoundsInRoot()
        val elevInfoBounds = composeTestRule.onNodeWithTag("elevation_profile_legend_button").getUnclippedBoundsInRoot()

        assertTrue(
            "Landscape Elevation Layers button must sit strictly below GlobalTelemetryZoomToolbar (layers.top=${elevLayersBounds.top}, toolbar.bottom=${zoomInBounds.bottom})",
            elevLayersBounds.top >= zoomInBounds.bottom - 1.dp
        )
        assertTrue(
            "Landscape Elevation (i) button must sit strictly below GlobalTelemetryZoomToolbar (info.top=${elevInfoBounds.top}, toolbar.bottom=${zoomInBounds.bottom})",
            elevInfoBounds.top >= zoomInBounds.bottom - 1.dp
        )

        // Verify both inline icons are unobstructed and interactively clickable in Landscape
        composeTestRule.onNodeWithTag("elevation_profile_legend_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(under2Label).assertIsDisplayed()
        composeTestRule.onNodeWithTag("elevation_profile_legend_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("multi_source_layers_button_ALTITUDE").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Barometer", substring = true).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("multi_source_mean_legend_ALTITUDE").assertIsDisplayed()
    }
}
