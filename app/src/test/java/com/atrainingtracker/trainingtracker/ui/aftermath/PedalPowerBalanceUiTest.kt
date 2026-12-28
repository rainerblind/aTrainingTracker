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

package com.atrainingtracker.trainingtracker.ui.aftermath

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assert
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.trainingtracker.settings.ProfileXAxisDomain
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.components.workoutdetails.WorkoutDetails
import com.atrainingtracker.trainingtracker.ui.components.workoutdetails.WorkoutDetailsData
import com.atrainingtracker.trainingtracker.ui.components.workoutdetails.WorkoutDetailsPedalBalanceTestTags
import com.atrainingtracker.trainingtracker.ui.components.workoutextrema.ExtremaData
import com.atrainingtracker.trainingtracker.ui.components.workoutextrema.ExtremaDataRow
import com.atrainingtracker.trainingtracker.ui.components.workoutextrema.WorkoutExtrema
import com.atrainingtracker.trainingtracker.ui.map.FullScreenScrubberMetric
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.map.TelemetryChartKind
import com.atrainingtracker.trainingtracker.ui.map.TelemetryChartStack
import com.atrainingtracker.trainingtracker.ui.map.TelemetryChartsConfigTestTags
import com.atrainingtracker.trainingtracker.ui.map.resolveAvailableScrubberMetrics
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/**
 * Behavioral Robolectric Compose UI verification and `Rule 8.5` screenshot audit suite for
 * Aftermath L/R Pedal Power Balance (`REQ-REV-030.2`, `REQ-REV-030.3`, `REQ-REV-030.4`,
 * `TST-REV-030.2`..`TST-REV-030.4`, `ATT-10993`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h1200dp-xxhdpi")
class PedalPowerBalanceUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun sampleCyclingPath(withBalance: Boolean): List<PathPoint> = listOf(
        PathPoint(0.0, LatLng(48.137, 11.575), altitude = 520.0, timeSec = 0L, power = 215, pedalPowerBalancePct = if (withBalance) 48.0 else null),
        PathPoint(2500.0, LatLng(48.145, 11.585), altitude = 545.0, timeSec = 300L, power = 240, pedalPowerBalancePct = if (withBalance) 52.0 else null),
        PathPoint(5000.0, LatLng(48.152, 11.595), altitude = 562.0, timeSec = 600L, power = 0, pedalPowerBalancePct = if (withBalance) 50.0 else null),
        PathPoint(7500.0, LatLng(48.160, 11.605), altitude = 548.0, timeSec = 900L, power = 265, pedalPowerBalancePct = if (withBalance) 56.0 else null),
        PathPoint(10000.0, LatLng(48.168, 11.615), altitude = 532.0, timeSec = 1200L, power = 225, pedalPowerBalancePct = if (withBalance) 52.0 else null)
    )

    private fun sampleDetailsData(summary: PedalPowerBalanceSummary?): WorkoutDetailsData = WorkoutDetailsData(
        totalDistance = 28500.0,
        activeTimeSec = 3420L,
        totalTimeSec = 3540L,
        avgSpeedMps = 8.33,
        ascentMeters = 380L,
        descentMeters = 375L,
        bSportType = BSportType.BIKE,
        maxDisplacement = 12400.0,
        pedalPowerBalanceSummary = summary
    )

    @Test
    @Tst("TST-REV-030.2")
    fun workoutDetails_displaysPedalBalanceBarWhenPresent_andAutoHidesWhenAbsent() {
        var balanceSummary by mutableStateOf<PedalPowerBalanceSummary?>(
            PedalPowerBalanceSummary(avgRightPct = 52.0, minRightPct = 46.0, maxRightPct = 56.0)
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface {
                    WorkoutDetails(data = sampleDetailsData(balanceSummary))
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(WorkoutDetailsPedalBalanceTestTags.SECTION).assertIsDisplayed()
        composeTestRule.onNodeWithTag("pedal_balance_bar_container").assertIsDisplayed()
        composeTestRule.onNodeWithText("48% L / 52% R").assertIsDisplayed()
        composeTestRule.onNodeWithText("54/46 – 44/56").assertIsDisplayed()

        // Switch to absent balance => section & bar must completely auto-hide
        composeTestRule.runOnIdle { balanceSummary = null }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(WorkoutDetailsPedalBalanceTestTags.SECTION).assertDoesNotExist()
        composeTestRule.onNodeWithTag("pedal_balance_bar_container").assertDoesNotExist()
    }

    @Test
    @Tst("TST-REV-030.3")
    fun telemetryChartStack_configSheet_andMapScrubber_renderAndTogglePedalPowerBalance() {
        val path = sampleCyclingPath(withBalance = true)
        var selectedMetric by mutableStateOf(FullScreenScrubberMetric.POWER)
        var hiddenCharts by mutableStateOf(emptySet<TelemetryChartKind>())
        val availableMetrics = resolveAvailableScrubberMetrics(path)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        TelemetryChartStack(
                            path = path,
                            bSportType = BSportType.BIKE,
                            tuningConfig = TuningConfig(),
                            selectedDistance = 2500.0,
                            onDistanceSelected = {},
                            activeTelemetryDomain = ProfileXAxisDomain.DISTANCE,
                            isTrackless = false,
                            zoomScale = 1.0f,
                            startDist = 0.0,
                            isPanMode = false,
                            onZoomChanged = { _, _ -> },
                            chartModifier = Modifier.fillMaxWidth(),
                            hiddenCharts = hiddenCharts,
                            onToggleChartVisibility = { kind ->
                                hiddenCharts = if (kind in hiddenCharts) hiddenCharts - kind else hiddenCharts + kind
                            }
                        )
                        FullScreenWorkoutMapScrubberPanel(
                            path = path,
                            bSportType = BSportType.BIKE,
                            availableMetrics = availableMetrics,
                            selectedMetric = selectedMetric,
                            onSelectMetric = { selectedMetric = it },
                            isCollapsed = false,
                            onCollapsedChange = {},
                            selectedDistance = 2500.0,
                            activeScrubPoint = path[1],
                            onDistanceSelected = {}
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // 1. Telemetry chart renders PEDAL_POWER_BALANCE section
        composeTestRule.onNodeWithTag("telemetry_chart_section_PEDAL_POWER_BALANCE").assertIsDisplayed()

        // 2. Scrubber chip selects PEDAL_POWER_BALANCE and shows "48% L / 52% R" readout pill
        composeTestRule.onNodeWithTag(
            FullScreenWorkoutScrubberTestTags.metricChip(FullScreenScrubberMetric.PEDAL_POWER_BALANCE)
        ).assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(
            FullScreenWorkoutScrubberTestTags.activeMetricGraph(FullScreenScrubberMetric.PEDAL_POWER_BALANCE)
        ).assertIsDisplayed()
        composeTestRule.onNodeWithTag(FullScreenWorkoutScrubberTestTags.READOUT_PILL)
            .assertIsDisplayed()
            .assert(hasAnyDescendant(hasText("48% L / 52% R", substring = true)))
        composeTestRule.onAllNodesWithText("48% L / 52% R", substring = true).assertCountEquals(2)

        // 3. Open Charts Config Sheet and toggle PEDAL_POWER_BALANCE off
        composeTestRule.onNodeWithTag("charts_visibility_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(
            TelemetryChartsConfigTestTags.chartRow(TelemetryChartKind.PEDAL_POWER_BALANCE)
        ).assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("telemetry_chart_section_PEDAL_POWER_BALANCE").assertDoesNotExist()
    }

    @Test
    @Tst("TST-REV-030.4")
    fun captureRule85VisualAuditScreenshots_enAndDeLightDark() {
        val baseContext: Context = ApplicationProvider.getApplicationContext()
        val path = sampleCyclingPath(withBalance = true)
        val summary = PedalPowerBalanceSummary(avgRightPct = 52.0, minRightPct = 46.0, maxRightPct = 56.0)
        val availableMetrics = resolveAvailableScrubberMetrics(path)

        @Composable
        fun ShowcaseHarness(
            locale: Locale,
            fontScale: Float,
            darkTheme: Boolean,
            rootTag: String
        ) {
            val localizedConfig = Configuration(baseContext.resources.configuration).apply {
                setLocales(LocaleList(locale))
                this.fontScale = fontScale
            }
            val localizedContext = baseContext.createConfigurationContext(localizedConfig)
            val balanceLabel = localizedContext.getString(R.string.pedal_power_balance_extrema_label)
            val powerLabel = localizedContext.getString(R.string.power)
            val extremaData = ExtremaData(
                workoutId = 99L,
                dataRows = listOf(
                    ExtremaDataRow(
                        sensorLabel = powerLabel,
                        unitLabel = "W",
                        minValue = "140",
                        avgValue = "236",
                        maxValue = "410",
                        iconResId = R.drawable.ic_power,
                        isMinRelevant = false,
                        boldAvg = true,
                        boldMax = true,
                        sensorType = SensorType.POWER
                    ),
                    ExtremaDataRow(
                        sensorLabel = balanceLabel,
                        unitLabel = "% L/R",
                        minValue = "54/46",
                        avgValue = "48/52",
                        maxValue = "44/56",
                        iconResId = R.drawable.ic_power,
                        isMinRelevant = true,
                        boldAvg = true,
                        sensorType = SensorType.PEDAL_POWER_BALANCE
                    )
                )
            )
            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalConfiguration provides localizedConfig,
                LocalDensity provides Density(density = 2.0f, fontScale = fontScale)
            ) {
                ATrainingTrackerTheme(darkTheme = darkTheme) {
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier
                            .width(360.dp)
                            .testTag(rootTag)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            WorkoutDetails(data = sampleDetailsData(summary))
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            WorkoutExtrema(data = extremaData)
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            TelemetryChartStack(
                                path = path,
                                bSportType = BSportType.BIKE,
                                tuningConfig = TuningConfig(),
                                selectedDistance = 2500.0,
                                onDistanceSelected = {},
                                activeTelemetryDomain = ProfileXAxisDomain.DISTANCE,
                                isTrackless = false,
                                zoomScale = 1.0f,
                                startDist = 0.0,
                                isPanMode = false,
                                onZoomChanged = { _, _ -> },
                                chartModifier = Modifier.fillMaxWidth(),
                                showVisibilitySelector = false,
                                hiddenCharts = setOf(TelemetryChartKind.POWER)
                            )
                            FullScreenWorkoutMapScrubberPanel(
                                path = path,
                                bSportType = BSportType.BIKE,
                                availableMetrics = availableMetrics,
                                selectedMetric = FullScreenScrubberMetric.PEDAL_POWER_BALANCE,
                                onSelectMetric = {},
                                isCollapsed = false,
                                onCollapsedChange = {},
                                selectedDistance = 2500.0,
                                activeScrubPoint = path[1],
                                onDistanceSelected = {}
                            )
                        }
                    }
                }
            }
        }

        var mode by mutableStateOf("en_light")
        composeTestRule.setContent {
            when (mode) {
                "en_light" -> ShowcaseHarness(Locale.US, 1.0f, darkTheme = false, rootTag = "att10993_en_light")
                "de_light" -> ShowcaseHarness(Locale.GERMANY, 1.3f, darkTheme = false, rootTag = "att10993_de_light")
                "de_dark" -> ShowcaseHarness(Locale.GERMANY, 1.3f, darkTheme = true, rootTag = "att10993_de_dark")
                "en_dark" -> ShowcaseHarness(Locale.US, 1.0f, darkTheme = true, rootTag = "att10993_en_dark")
            }
        }
        composeTestRule.waitForIdle()

        val f1 = GoldenScreenshotOutput.saveBitmapPng(
            composeTestRule.onNodeWithTag("att10993_en_light").captureToImage().asAndroidBitmap(),
            "ATT-10993_01_pedal_balance_en_light.png"
        )
        assertTrue(f1.exists() && f1.length() > 5_000L)

        composeTestRule.runOnIdle { mode = "de_light" }
        composeTestRule.waitForIdle()
        val f2 = GoldenScreenshotOutput.saveBitmapPng(
            composeTestRule.onNodeWithTag("att10993_de_light").captureToImage().asAndroidBitmap(),
            "ATT-10993_02_pedal_balance_de_light_130pct.png"
        )
        assertTrue(f2.exists() && f2.length() > 5_000L)

        composeTestRule.runOnIdle { mode = "de_dark" }
        composeTestRule.waitForIdle()
        val f3 = GoldenScreenshotOutput.saveBitmapPng(
            composeTestRule.onNodeWithTag("att10993_de_dark").captureToImage().asAndroidBitmap(),
            "ATT-10993_03_pedal_balance_de_dark_130pct.png"
        )
        assertTrue(f3.exists() && f3.length() > 5_000L)

        composeTestRule.runOnIdle { mode = "en_dark" }
        composeTestRule.waitForIdle()
        val f4 = GoldenScreenshotOutput.saveBitmapPng(
            composeTestRule.onNodeWithTag("att10993_en_dark").captureToImage().asAndroidBitmap(),
            "ATT-10993_04_pedal_balance_en_dark.png"
        )
        assertTrue(f4.exists() && f4.length() > 5_000L)
    }
}
