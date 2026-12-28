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

package com.atrainingtracker.trainingtracker.ui.athleteprofile

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.testing.LocalizationTestCache
import com.atrainingtracker.trainingtracker.physiology.PmcDailyPoint
import com.atrainingtracker.trainingtracker.physiology.PmcSummaryResult
import com.atrainingtracker.trainingtracker.physiology.TsbReadinessZone
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.components.workoutextrema.ExtremaDataRow
import com.atrainingtracker.trainingtracker.ui.navigation.NavRoutes
import com.atrainingtracker.trainingtracker.ui.navigation.createDrawerGroups
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI, localization parity, vector geometry, and chart scrubbing verification
 * suite for Fitness & Physiology (`REQ-UI-391`, `REQ-UI-495`, `REQ-UI-513.4`, `REQ-UI-2826`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class AthleteProfileContractAndLocalizationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun resolveModuleRoot(): File {
        val userDir = File(System.getProperty("user.dir") ?: ".")
        return if (File(userDir, "src/main/res").exists()) userDir else File(userDir, "app")
    }

    @Test
    @Tst("TST-UI-513.1")
    fun `NavRoutes and AppNavigationDrawer map drawer_athlete_profile bidirectionally`() {
        assertEquals(NavRoutes.ATHLETE_PROFILE, NavRoutes.fromDrawerItemId(R.id.drawer_athlete_profile))
        assertEquals(R.id.drawer_athlete_profile, NavRoutes.toDrawerItemId(NavRoutes.ATHLETE_PROFILE))

        val groups = createDrawerGroups(R.string.tab_start)
        val trainingGroup = groups.first { it.titleRes == R.string.drawer__training }
        assertTrue(
            "drawer__training group must contain drawer_athlete_profile as its 4th item above drawer_races_epics",
            trainingGroup.items.getOrNull(3)?.let {
                it.id == R.id.drawer_athlete_profile &&
                    it.iconRes == R.drawable.ic_athlete_profile &&
                    it.titleRes == R.string.drawer_athlete_profile
            } == true
        )
    }

    @Test
    @Tst("TST-UI-354.3")
    fun `ic_athlete_profile vector drawable uses curved geometric primitives via XML DOM`() {
        val drawableFile = File(resolveModuleRoot(), "src/main/res/drawable/ic_athlete_profile.xml")
        assertTrue("ic_athlete_profile.xml must exist", drawableFile.exists())
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(drawableFile)
        assertEquals("vector", doc.documentElement.tagName)
        val paths = doc.getElementsByTagName("path")
        assertTrue("ic_athlete_profile.xml must declare path elements", paths.length > 0)
        val hasCurve = (0 until paths.length).any { idx ->
            val pathData = paths.item(idx).attributes.getNamedItem("android:pathData")?.nodeValue.orEmpty()
            Regex("""[ACac]\s*[\d.-]""").containsMatchIn(pathData)
        }
        assertTrue("ic_athlete_profile.xml must use curved SVG primitives (A or C) per Rule 37", hasCurve)
    }

    @Test
    @Tst("TST-UI-354.3", "TST-UI-359", "TST-UI-368")
    fun `all 9 locales contain Athlete Profile strings with matching positional format specifiers`() {
        val locales = listOf(
            "values", "values-de", "values-es", "values-fr", "values-it",
            "values-ja", "values-nl", "values-pl", "values-pt"
        )
        val requiredKeys = listOf(
            "drawer_athlete_profile", "drawer_fitness_physiology",
            "fitness_tab_pmc", "fitness_tab_hrv", "fitness_tab_body", "fitness_tab_cardio_power",
            "pmc_disabled_guidance", "athlete_profile_title", "athlete_profile_tab_profile",
            "athlete_profile_add_entry", "athlete_profile_edit_entry",
            "athlete_profile_metric_weight", "athlete_profile_metric_hr_rest",
            "athlete_profile_metric_ftp", "athlete_profile_metric_w_per_kg",
            "athlete_profile_chart_title",
            "athlete_profile_range_1m", "athlete_profile_range_3m",
            "athlete_profile_range_6m", "athlete_profile_range_1y", "athlete_profile_range_all",
            "athlete_profile_history_title", "athlete_profile_filter_all",
            "athlete_profile_empty_chart", "athlete_profile_empty_history",
            "athlete_profile_date_label", "athlete_profile_value_label",
            "athlete_profile_delete_title", "athlete_profile_delete_message",
            "w_prime_bal", "w_prime_bal_short",
            "athlete_profile_metric_cp", "athlete_profile_metric_w_prime",
            "athlete_profile_cp_estimator_title", "athlete_profile_cp_estimator_short_power",
            "athlete_profile_cp_estimator_short_sec", "athlete_profile_cp_estimator_long_power",
            "athlete_profile_cp_estimator_long_sec", "athlete_profile_cp_estimator_apply",
            "workout_w_prime_bal_min_format", "workout_w_prime_empty_tank",
            "efficiency_factor_short", "aerobic_decoupling_short",
            "workout_ef_pwhr_format", "workout_ef_pahr_format",
            "workout_ef_only_pw_format", "workout_ef_only_pa_format",
            "workout_decoupling_coupled", "workout_decoupling_drift",
            "athlete_profile_pmc_title", "athlete_profile_pmc_ctl_label",
            "athlete_profile_pmc_atl_label", "athlete_profile_pmc_tsb_label",
            "athlete_profile_pmc_acwr_label", "athlete_profile_pmc_ramp_label",
            "athlete_profile_pmc_ramp_format", "athlete_profile_pmc_ramp_warning",
            "athlete_profile_pmc_zone_fresh", "athlete_profile_pmc_zone_neutral",
            "athlete_profile_pmc_zone_optimal", "athlete_profile_pmc_zone_fatigue",
            "athlete_profile_pmc_acwr_under", "athlete_profile_pmc_acwr_sweet_spot",
            "athlete_profile_pmc_acwr_caution", "athlete_profile_pmc_acwr_danger",
            "athlete_profile_pmc_acwr_building_base", "athlete_profile_pmc_empty",
            "workout_power_metrics_np_format", "workout_power_metrics_if_format",
            "workout_power_metrics_tss_format", "workout_power_metrics_work_format",
            "workout_power_metrics_wkg_format", "workout_power_metrics_vi_format"
        )
        val requiredHrvKeys = listOf(
            "hrv_measure_morning_cta", "hrv_empty_onboarding_title", "hrv_empty_onboarding_desc",
            "hrv_delete_entry_title", "hrv_delete_entry_confirm", "hrv_history_title",
            "fitness_tab_wellness", "wellness_log_morning_cta", "wellness_trend_title",
            "wellness_range_7d", "wellness_range_14d", "wellness_range_28d"
        )

        for (locale in locales) {
            val strings = LocalizationTestCache.getStrings(locale, "strings.xml")
            for (key in requiredKeys) {
                assertTrue("Missing '$key' in $locale/strings.xml", strings.containsKey(key))
            }
            val deleteMsg = strings["athlete_profile_delete_message"].orEmpty()
            assertTrue("$locale athlete_profile_delete_message missing %1\$s", deleteMsg.contains("%1\$s"))
            assertTrue("$locale athlete_profile_delete_message missing %2\$s", deleteMsg.contains("%2\$s"))
            assertTrue("$locale athlete_profile_delete_message missing %3\$s", deleteMsg.contains("%3\$s"))

            val wPrimeFmt = strings["workout_w_prime_bal_min_format"].orEmpty()
            assertTrue("$locale workout_w_prime_bal_min_format missing %1\$.1f", wPrimeFmt.contains("%1\$.1f"))
            assertTrue("$locale workout_w_prime_bal_min_format missing %2\$.0f", wPrimeFmt.contains("%2\$.0f"))

            for (efKey in listOf("workout_ef_pwhr_format", "workout_ef_pahr_format")) {
                val efText = strings[efKey].orEmpty()
                assertTrue("$locale $efKey missing %1\$.2f", efText.contains("%1\$.2f"))
                assertTrue("$locale $efKey missing %2\$.1f", efText.contains("%2\$.1f"))
            }
            assertTrue(
                "$locale athlete_profile_pmc_ramp_format missing %1\$+.1f",
                strings["athlete_profile_pmc_ramp_format"].orEmpty().contains("%1\$+.1f")
            )

            val hrvStrings = LocalizationTestCache.getStrings(locale, "strings_hrv.xml")
            for (key in requiredHrvKeys) {
                assertTrue("Missing '$key' in $locale/strings_hrv.xml", hrvStrings.containsKey(key))
            }
            val thresholdStrings = LocalizationTestCache.getStrings(locale, "strings_athlete_thresholds.xml")
            assertTrue(
                "Missing 'fitness_tab_mmp' in $locale/strings_athlete_thresholds.xml",
                thresholdStrings.containsKey("fitness_tab_mmp")
            )
        }
    }

    @Test
    @Tst("TST-UI-513.3")
    fun `resolveFitnessHubTabs resolves exact tab ordering and conditional presence for all permutations`() {
        assertEquals(
            listOf(
                R.string.fitness_tab_pmc, R.string.fitness_tab_hrv, R.string.fitness_tab_wellness,
                R.string.fitness_tab_body, R.string.fitness_tab_cardio_power
            ),
            resolveFitnessHubTabs(enablePmcModel = true, enableCardioPowerDynamics = true)
        )
        assertEquals(
            listOf(
                R.string.fitness_tab_hrv, R.string.fitness_tab_wellness,
                R.string.fitness_tab_body, R.string.fitness_tab_cardio_power
            ),
            resolveFitnessHubTabs(enablePmcModel = false, enableCardioPowerDynamics = true)
        )
        assertEquals(
            listOf(
                R.string.fitness_tab_pmc, R.string.fitness_tab_hrv,
                R.string.fitness_tab_wellness, R.string.fitness_tab_body
            ),
            resolveFitnessHubTabs(enablePmcModel = true, enableCardioPowerDynamics = false)
        )
        assertEquals(
            listOf(R.string.fitness_tab_hrv, R.string.fitness_tab_wellness, R.string.fitness_tab_body),
            resolveFitnessHubTabs(enablePmcModel = false, enableCardioPowerDynamics = false)
        )
        assertEquals(
            listOf(
                R.string.fitness_tab_pmc, R.string.fitness_tab_hrv, R.string.fitness_tab_wellness,
                R.string.fitness_tab_body, R.string.fitness_tab_mmp, R.string.fitness_tab_cardio_power
            ),
            resolveFitnessHubTabs(enablePmcModel = true, enableCardioPowerDynamics = true, hasMmpBenchmarks = true)
        )
    }

    @Test
    @Tst("TST-UI-495", "TST-UI-513.3", "TST-UI-2826.4")
    fun `AthleteProfileContent renders all 6 hub tabs and shows Add button strictly on Body tab`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val defaultUiState = AthleteProfileUiState(
            enablePmcModel = true,
            enableCardioPowerDynamics = true,
            hasMmpBenchmarks = true,
            hasLoadedTuningConfig = true
        )
        assertEquals(MetricsTimeRange.THREE_MONTHS, defaultUiState.selectedPmcTimeRange)
        assertEquals(MetricsTimeRange.THREE_MONTHS, AthletePmcTabUiState().selectedPmcTimeRange)
        assertEquals(MetricsTimeRange.ALL, defaultUiState.selectedTimeRange)
        assertEquals(MetricsTimeRange.ALL, defaultUiState.selectedCardioTimeRange)

        composeRule.setContent {
            ATrainingTrackerTheme {
                AthleteProfileContent(
                    uiState = defaultUiState,
                    onSelectPlotMetric = {},
                    onSelectTimeRange = {},
                    onSelectHistoryFilter = {},
                    onAddEntry = { _, _, _ -> },
                    onUpdateEntry = { _, _, _, _ -> },
                    onDeleteEntry = { _, _ -> }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("fitness_hub_tab_pmc").assertIsDisplayed()
        composeRule.onNodeWithTag("fitness_hub_tab_hrv").assertIsDisplayed()
        composeRule.onNodeWithTag("fitness_hub_tab_wellness").assertIsDisplayed()
        composeRule.onNodeWithTag("fitness_hub_tab_body").assertExists()
        composeRule.onNodeWithTag("fitness_hub_tab_mmp").assertExists()
        composeRule.onNodeWithTag("fitness_hub_tab_cardio_power").assertExists()
        val addEntryDescription = context.getString(R.string.athlete_profile_add_entry)
        composeRule.onNodeWithContentDescription(addEntryDescription)
            .assertDoesNotExist()

        // Navigate to HRV tab and confirm onboarding CTA is displayed and Add action stays hidden
        composeRule.onNodeWithTag("fitness_hub_tab_hrv").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(context.getString(R.string.hrv_measure_morning_cta)).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(addEntryDescription)
            .assertDoesNotExist()

        // Navigate to Body tab and confirm Body list + Add action(s) appear
        composeRule.onNodeWithTag("fitness_hub_tab_body").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("body_thresholds_list").assertIsDisplayed()
        composeRule.onAllNodesWithContentDescription(addEntryDescription)
            .onFirst()
            .assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-2826.2")
    fun `PerformanceManagementChartCard and AthleteMetricTimeSeriesChart compute intermediate ticks and scrub safely`() {
        val baseMs = 1_760_000_000_000L
        val dayMs = 86_400_000L
        val pmcPoints = List(90) { idx ->
            PmcDailyPoint(
                dayEpochIndex = (baseMs / dayMs) + idx,
                dayStartTimestampMs = baseMs + idx * dayMs,
                dailyTss = 55.0,
                ctl = 40.0 + idx * 0.2,
                atl = 45.0 + idx * 0.15,
                tsb = -5.0 + idx * 0.05,
                acwr = 1.1,
                rampRate7d = 2.0,
                tsbZone = TsbReadinessZone.OPTIMAL_OVERLOAD,
                acwrZone = null,
                isAggressiveRampUp = false,
                chronicLoad28d = 42.0,
                rawAcwr = 1.07
            )
        }
        val metricPoints = listOf(
            MetricPlotPoint(baseMs, 74.0),
            MetricPlotPoint(baseMs + 30 * dayMs, 73.2),
            MetricPlotPoint(baseMs + 60 * dayMs, 72.5),
            MetricPlotPoint(baseMs + 89 * dayMs, 71.8)
        )

        // Intermediate X-axis ticks (> 2 ticks for 90-day span on wide plot)
        val ticks = computeTimeSeriesXAxisTicks(
            minTs = baseMs,
            maxTs = baseMs + 89 * dayMs,
            pointCount = 90,
            plotW = 600f,
            sampleLabelW = 60f,
            minGapPx = 12f,
            locale = Locale.US
        )
        assertEquals("90d span should produce 4 evenly spaced ticks (start, 2 intermediate, end)", 4, ticks.size)
        assertNotNull(findNearestPmcPoint(touchX = 200f, leftPad = 40f, plotW = 400f, points = pmcPoints))
        assertNotNull(findNearestMetricPlotPoint(touchX = 200f, leftPad = 48f, plotW = 400f, points = metricPoints))

        composeRule.setContent {
            ATrainingTrackerTheme {
                Surface(modifier = Modifier.width(360.dp).testTag("att10267_capture_root")) {
                    Box(modifier = Modifier.padding(8.dp)) {
                        PerformanceManagementChartCard(
                            pmcSummary = PmcSummaryResult(
                                dailyPoints = pmcPoints,
                                currentCtl = 58.0,
                                currentAtl = 58.5,
                                currentTsb = -0.5,
                                currentAcwr = 1.1,
                                currentRampRate7d = 2.0,
                                currentTsbZone = TsbReadinessZone.NEUTRAL,
                                currentAcwrZone = null,
                                isAggressiveRampUp = false
                            ),
                            pmcPlotPoints = pmcPoints,
                            selectedPmcTimeRange = MetricsTimeRange.THREE_MONTHS
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("pmc_chart_canvas").assertIsDisplayed().performTouchInput {
            down(Offset(width * 0.25f, height * 0.5f))
            moveBy(Offset(width * 0.35f, 0f))
        }
        composeRule.waitForIdle()
        maybeSaveScreenshot("ATT-10267_pmc_scrub_light.png")
        composeRule.onNodeWithTag("pmc_chart_canvas").performTouchInput { up() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("pmc_chart_canvas").assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-2826.2")
    fun `AthleteMetricTimeSeriesChart scrubs smoothly on narrow viewport without crash`() {
        val baseMs = 1_760_000_000_000L
        val dayMs = 86_400_000L
        val points = listOf(
            MetricPlotPoint(baseMs, 74.0),
            MetricPlotPoint(baseMs + 20 * dayMs, 73.1),
            MetricPlotPoint(baseMs + 45 * dayMs, 72.4),
            MetricPlotPoint(baseMs + 70 * dayMs, 71.9)
        )

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                Surface(modifier = Modifier.width(320.dp).testTag("att10267_capture_root")) {
                    Box(modifier = Modifier.padding(12.dp)) {
                        AthleteMetricTimeSeriesChart(
                            points = points,
                            metricType = PlotMetricType.WEIGHT,
                            isImperial = false,
                            modifier = Modifier.fillMaxWidth().height(190.dp)
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("athlete_metric_time_series_canvas").assertIsDisplayed().performTouchInput {
            down(Offset(width * 0.25f, height * 0.5f))
            moveTo(Offset(width * 0.65f, height * 0.5f))
        }
        composeRule.waitForIdle()
        maybeSaveScreenshot("ATT-10267_body_timeseries_scrub_amoled.png")
        composeRule.onNodeWithTag("athlete_metric_time_series_canvas").performTouchInput { up() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("athlete_metric_time_series_canvas").assertIsDisplayed()
    }

    private fun maybeSaveScreenshot(fileName: String) {
        val outDir = System.getenv("ATT_10267_SCREENSHOT_DIR")
        if (outDir.isNullOrBlank()) return
        val dir = File(outDir).apply { mkdirs() }
        val bmp = composeRule.onNodeWithTag("att10267_capture_root").captureToImage().asAndroidBitmap()
        FileOutputStream(File(dir, fileName)).use { fos ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
    }

    @Test
    @Tst("TST-UI-2826.1")
    fun `toFinishedSyncKey prefers typed ExtremaDataRow sensorType ahead of icon and localized label`() {
        val workout = WorkoutData(
            id = 42L,
            finished = true,
            fileBaseName = "2026-12-27_080000",
            workoutName = "Tempo Ride",
            sportId = 1L,
            sportName = "Cycling",
            bSportType = BSportType.BIKE,
            startTimeS = 1_760_000_000L,
            formattedDate = "2026-12-27",
            formattedTime = "08:00",
            localDateTime = java.time.LocalDateTime.of(2026, 12, 27, 8, 0),
            equipmentName = "Road Bike",
            equipmentId = 1L,
            commute = false,
            trainer = false,
            mapPolyline = "",
            encodedAltitudes = "",
            encodedDistances = "",
            uploadToStrava = 0,
            totalDistance = 30_000.0,
            maxDisplacement = 5_000.0,
            activeTimeSec = 3_600L,
            totalTimeSec = 3_600L,
            avgSpeedMps = 8.33,
            ascentMeters = 200L,
            descentMeters = 200L,
            minAltitude = 100.0,
            maxAltitude = 300.0,
            description = null,
            goal = null,
            method = null,
            stravaSportName = "Ride",
            extremaRows = listOf(
                ExtremaDataRow(
                    sensorLabel = "Localized-Non-Matching-HR",
                    unitLabel = "bpm",
                    minValue = "110",
                    avgValue = "148",
                    maxValue = "174",
                    iconResId = null,
                    sensorType = SensorType.HR
                ),
                ExtremaDataRow(
                    sensorLabel = "Localized-Non-Matching-PWR",
                    unitLabel = "W",
                    minValue = "90",
                    avgValue = "235",
                    maxValue = "520",
                    iconResId = null,
                    sensorType = SensorType.POWER
                )
            )
        )

        val key = workout.toFinishedSyncKey(hrShortLabel = "HF", powerShortLabel = "Leistung")
        assertEquals("148", key.hrAvg)
        assertEquals("235", key.powerAvg)
    }
}
