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

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import kotlin.math.abs
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.database.AthleteMetricEntry
import com.atrainingtracker.trainingtracker.database.AthleteMetricType
import com.atrainingtracker.trainingtracker.database.AthleteMmpBenchmark
import com.atrainingtracker.trainingtracker.database.MmpTimeWindow
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.physiology.MmpDensityGrid
import com.atrainingtracker.trainingtracker.physiology.PmcSummaryResult
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.common.DateTimeUtils
import com.atrainingtracker.trainingtracker.ui.common.safePrimaryLocale
import com.atrainingtracker.trainingtracker.ui.components.core.AppBottomSheetContent
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

/**
 * Behavioral JVM + Robolectric Compose UI verification for `ATT-10266` (`REQ-UI-2818.2`–`.4`,
 * `TST-UI-2818.2`–`.4`): `AppModalBottomSheet` `AthleteMetricEntryDialog` with draft-key reset,
 * timezone-safe UTC `DatePicker` conversions, `>= 48.dp` accessible hit targets across Athlete
 * Profile cards, `safePainterResource`, empty `LocaleList` guard, and localized HRV history
 * summary & `OVERNIGHT_WEARABLE` posture.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class AthleteProfileDesignGuidelineComplianceUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    @Tst("TST-UI-2818.2")
    fun dateTimeUtils_utcDatePickerConversion_preservesExactCalendarDayAcrossTimezones_tstUi2818_2() {
        val zones = listOf(
            ZoneId.of("America/Los_Angeles"),
            ZoneId.of("America/New_York"),
            ZoneId.of("UTC"),
            ZoneId.of("Europe/Berlin"),
            ZoneId.of("Asia/Tokyo")
        )
        val dates = listOf(
            LocalDate.of(2026, 1, 1),
            LocalDate.of(2026, 3, 29),
            LocalDate.of(2026, 6, 15),
            LocalDate.of(2026, 10, 25),
            LocalDate.of(2026, 12, 31)
        )
        val times = listOf(LocalTime.of(0, 5), LocalTime.of(12, 0), LocalTime.of(23, 55))

        for (zone in zones) {
            for (date in dates) {
                for (time in times) {
                    val originalLocalMs = date.atTime(time).atZone(zone).toInstant().toEpochMilli()
                    val utcPickerMs = DateTimeUtils.localEpochMillisToUtcDatePickerMillis(originalLocalMs, zone)
                    val roundTrippedLocalMs = DateTimeUtils.utcDatePickerMillisToLocalEpochMillis(utcPickerMs, zone)
                    val roundTrippedDate = Instant.ofEpochMilli(roundTrippedLocalMs).atZone(zone).toLocalDate()
                    assertEquals(
                        "Calendar date must round-trip without +/-1 day shift in $zone at $date $time",
                        date,
                        roundTrippedDate
                    )
                }
            }
        }
    }

    @Test
    @Tst("TST-UI-2818.2")
    fun athleteMetricEntryDialog_rendersInAppModalBottomSheetAndResetsDraftOnEntrySwitch_tstUi2818_2() {
        var initialVal by mutableStateOf<Double?>(285.0)
        var initialTs by mutableStateOf(1_760_000_000_000L)
        var savedValue: Double? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                AthleteMetricEntryDialog(
                    isEditMode = true,
                    initialMetricType = AthleteMetricType.CP_WATTS,
                    initialCanonicalValue = initialVal,
                    initialTimestampMs = initialTs,
                    isImperial = false,
                    enableCriticalPowerModel = true,
                    onDismiss = {},
                    onSave = { _, canonical, _ -> savedValue = canonical }
                )
            }
        }

        composeTestRule.onNodeWithTag("athlete_metric_entry_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("athlete_metric_cp_estimator_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("athlete_metric_entry_value_input").assertTextContains("285")

        // Mutate draft, then switch to a second entry of the SAME metric with different value & timestamp
        composeTestRule.onNodeWithTag("athlete_metric_entry_value_input").performTextClearance()
        composeTestRule.onNodeWithTag("athlete_metric_entry_value_input").performTextInput("999")
        initialVal = 305.0
        initialTs = 1_760_864_000_000L
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("athlete_metric_entry_value_input").assertTextContains("305")
        composeTestRule.onNodeWithTag("athlete_metric_entry_save").performClick()
        assertEquals(305.0, savedValue ?: -1.0, 0.01)
    }

    @Test
    @Tst("TST-UI-2818.2")
    fun athleteProfileContent_addMetricEntrySheet_preservesTypedValueAndTimestampAcrossParentRecomposition_tstUi2818_2() {
        val now = 1_760_000_000_000L
        var uiState by mutableStateOf(
            AthleteProfileUiState(
                enablePmcModel = false,
                latestWeightEntry = AthleteMetricEntry(1L, now, AthleteMetricType.WEIGHT_KG, 72.0),
                selectedTimeRange = MetricsTimeRange.ALL
            )
        )
        var savedValue: Double? = null
        var savedTimestampMs: Long? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                AthleteProfileContent(
                    uiState = uiState,
                    initialTab = 2,
                    onSelectPlotMetric = {},
                    onSelectTimeRange = {},
                    onSelectHistoryFilter = {},
                    onAddEntry = { _, canonical, ts ->
                        savedValue = canonical
                        savedTimestampMs = ts
                    },
                    onUpdateEntry = { _, _, _, _ -> },
                    onDeleteEntry = { _, _ -> },
                    onNavigateToZones = {}
                )
            }
        }

        // Open Add Entry bottom sheet for Weight
        composeTestRule.onNode(
            hasAnyAncestor(hasTestTag("summary_card_weight")) and
                hasContentDescription(context.getString(R.string.athlete_profile_add_entry))
        ).performScrollTo().performClick()
        composeTestRule.onNodeWithTag("athlete_metric_entry_sheet").assertIsDisplayed()

        // Type custom value, then force multiple parent recompositions after wall-clock advances
        composeTestRule.onNodeWithTag("athlete_metric_entry_value_input").performTextClearance()
        composeTestRule.onNodeWithTag("athlete_metric_entry_value_input").performTextInput("73.4")
        val beforeRecomposeMs = System.currentTimeMillis()
        Thread.sleep(25L)
        uiState = uiState.copy(selectedTimeRange = MetricsTimeRange.THREE_MONTHS)
        composeTestRule.waitForIdle()
        Thread.sleep(25L)
        uiState = uiState.copy(selectedTimeRange = MetricsTimeRange.ONE_YEAR)
        composeTestRule.waitForIdle()

        // Draft input must survive parent recomposition intact and save with the anchored timestamp
        composeTestRule.onNodeWithTag("athlete_metric_entry_value_input").assertTextContains("73.4")
        composeTestRule.onNodeWithTag("athlete_metric_entry_save").performClick()
        assertEquals(73.4, savedValue ?: -1.0, 0.01)
        assertTrue(
            "Anchored initialTimestampMs must not reset on parent recomposition (saved=$savedTimestampMs, beforeRecompose=$beforeRecomposeMs)",
            (savedTimestampMs ?: Long.MAX_VALUE) <= beforeRecomposeMs
        )
    }

    @Test
    @Tst("TST-UI-2818.2")
    @Config(sdk = [34], qualifiers = "w360dp-h1200dp-xhdpi")
    fun captureRule85_athleteMetricEntryBottomSheetGerman360dp130pct_tstUi2818_2() {
        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeTestRule,
            baseContext = context,
            locales = listOf("de"),
            widthDp = 360.dp,
            fontScale = 1.3f,
            content = { _, _ ->
                ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                    AppBottomSheetContent(
                        title = stringResource(R.string.athlete_profile_edit_entry),
                        icon = Icons.Default.Edit,
                        onDismissRequest = {},
                        scrollable = false,
                        modifier = Modifier.testTag("athlete_metric_entry_sheet_content"),
                        actions = {
                            AthleteMetricEntrySheetActions(
                                onDismiss = {},
                                onSaveClick = {}
                            )
                        }
                    ) {
                        AthleteMetricEntrySheetBody(
                            isEditMode = true,
                            selectedMetric = AthleteMetricType.CP_WATTS,
                            isImperial = false,
                            enableCriticalPowerModel = true,
                            textValue = "285",
                            hasValidationError = false,
                            selectedTimestampMs = 1_760_000_000_000L,
                            onTextChange = {},
                            onOpenDatePicker = {}
                        )
                    }
                }
            },
            verify = { _, _ ->
                composeTestRule.onNodeWithTag("athlete_metric_entry_sheet_content").assertIsDisplayed()
                composeTestRule.onNodeWithTag("athlete_metric_entry_value_input").assertIsDisplayed()
                composeTestRule.onNodeWithTag("athlete_metric_cp_estimator_card").assertIsDisplayed()
                val applyNode = composeTestRule.onNodeWithTag("athlete_metric_cp_estimator_apply").assertIsDisplayed()
                applyNode.assertTextContains("W", substring = true)
                applyNode.assertTextContains("kJ", substring = true)
                val layoutResults = mutableListOf<TextLayoutResult>()
                applyNode.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layoutResults)
                assertTrue(
                    "German CP/W' apply button must render computed W/kJ without visual overflow at 360dp/130% " +
                        "(count=${layoutResults.size}, overflows=${layoutResults.map { it.hasVisualOverflow }}, " +
                        "wOver=${layoutResults.map { it.didOverflowWidth }}, hOver=${layoutResults.map { it.didOverflowHeight }}, " +
                        "lines=${layoutResults.map { it.lineCount }}, text=${layoutResults.map { it.layoutInput.text.text }})",
                    layoutResults.isNotEmpty() && layoutResults.none { it.hasVisualOverflow }
                )
                composeTestRule.onNodeWithTag("athlete_metric_entry_date_button").assertIsDisplayed()
                composeTestRule.onNodeWithTag("athlete_metric_entry_cancel").assertIsDisplayed()
                composeTestRule.onNodeWithTag("athlete_metric_entry_save").assertIsDisplayed()

                val bmp = composeTestRule.onNodeWithTag("athlete_metric_entry_sheet_content")
                    .captureToImage()
                    .asAndroidBitmap()
                GoldenScreenshotOutput.saveBitmapPng(
                    bitmap = bmp,
                    trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10266/screenshots/ATT-10266_metric_entry_sheet_amoled_de.png"
                )
            }
        )
    }

    @Test
    @Tst("TST-UI-2818.3")
    fun athleteProfileInteractiveTargets_meet48dpMinimumAndCardioUsesSafePainter_tstUi2818_3() {
        val now = 1_760_000_000_000L
        val benchmarks = listOf(
            AthleteMmpBenchmark(5, 920.0, 1L, "Sprint", now),
            AthleteMmpBenchmark(60, 480.0, 1L, "1m", now),
            AthleteMmpBenchmark(300, 365.0, 1L, "5m", now),
            AthleteMmpBenchmark(1200, 310.0, 1L, "20m", now)
        )
        val densityGrid = MmpDensityGrid(
            durationsSec = listOf(5, 60, 300, 1200),
            powerBinEdgesW = listOf(0.0, 250.0, 500.0, 750.0, 1000.0),
            normalizedIntensity = List(4) { FloatArray(4) { 0.4f } },
            maxWatts = listOf(920.0, 480.0, 365.0, 310.0),
            medianWatts = listOf(750.0, 410.0, 320.0, 275.0),
            isAvailable = true,
            sampleCounts = listOf(12, 12, 12, 12)
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Column(
                    modifier = Modifier
                        .width(360.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    CardioPowerTrendsCard(
                        points = emptyList(),
                        rollingPoints = emptyList(),
                        selectedMetric = CardioTrendMetric.HR_200W,
                        selectedTimeRange = MetricsTimeRange.ALL,
                        yDomain = 100.0 to 180.0,
                        onSelectMetric = {},
                        onSelectTimeRange = {},
                        onInfoClick = {}
                    )
                    PerformanceManagementChartCard(
                        pmcSummary = PmcSummaryResult(),
                        pmcPlotPoints = emptyList()
                    )
                    HrvHistoryDayCard(
                        dayGroup = HrvHistoryDayGroup(
                            dateIso = "2026-12-26",
                            entries = listOf(
                                HrvReadinessEntry(
                                    id = 42L,
                                    dateIso = "2026-12-26",
                                    timestampMs = now,
                                    timezoneId = "UTC",
                                    posture = HrvPosture.SUPINE,
                                    rmssdMs = 54.0,
                                    lnRmssd = 3.99,
                                    restingHrBpm = 51
                                )
                            )
                        ),
                        onEditEntry = {},
                        onDeleteEntry = {}
                    )
                    AthleteMmpCurveCard(
                        selectedWindow = MmpTimeWindow.LAST_42_DAYS,
                        selectedBenchmarks = benchmarks,
                        allTimeBenchmarks = benchmarks,
                        athleteWeightKg = 72.0,
                        enableCriticalPowerModel = false,
                        cpWatts = null,
                        wPrimeKj = null,
                        onSelectWindow = {},
                        onBenchmarkClick = {},
                        densityGrid = densityGrid
                    )
                }
            }
        }

        val cardioInfoBounds = composeTestRule.onNodeWithTag("cardio_power_info_button")
            .performScrollTo()
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        assertTrue("Cardio info button >= 48dp (was ${cardioInfoBounds.width}x${cardioInfoBounds.height})", cardioInfoBounds.width >= 47.5.dp && cardioInfoBounds.height >= 47.5.dp)

        val pmcInfoBounds = composeTestRule.onNodeWithTag("pmc_info_button")
            .performScrollTo()
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        assertTrue("PMC info button >= 48dp (was ${pmcInfoBounds.width}x${pmcInfoBounds.height})", pmcInfoBounds.width >= 47.5.dp && pmcInfoBounds.height >= 47.5.dp)

        val deleteBounds = composeTestRule.onNodeWithTag("hrv_history_delete_42")
            .performScrollTo()
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        assertTrue("HRV history delete button >= 48dp (was ${deleteBounds.width}x${deleteBounds.height})", deleteBounds.width >= 47.5.dp && deleteBounds.height >= 47.5.dp)

        val densityToggleBounds = composeTestRule.onNode(
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)
        ).performScrollTo().getUnclippedBoundsInRoot()
        assertTrue("MMP density toggle height >= 48dp (was ${densityToggleBounds.height})", densityToggleBounds.height >= 47.5.dp)

        // Tap MMP canvas to reveal scrub dismiss button and verify >= 48dp target
        composeTestRule.onNodeWithTag("athlete_mmp_chart_canvas").performScrollTo().performTouchInput {
            click(Offset(width * 0.5f, height * 0.5f))
        }
        val dismissBounds = composeTestRule.onNodeWithTag("athlete_mmp_scrub_dismiss")
            .performScrollTo()
            .getUnclippedBoundsInRoot()
        assertTrue("MMP scrub dismiss button >= 48dp (was ${dismissBounds.width}x${dismissBounds.height})", dismissBounds.width >= 47.5.dp && dismissBounds.height >= 47.5.dp)
    }

    @Test
    @Tst("TST-UI-2818.3")
    fun metricSummaryCardIconButtons_meet48dpMinimumTouchTarget_tstUi2818_3() {
        val now = 1_760_000_000_000L
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                AthleteProfileContent(
                    uiState = AthleteProfileUiState(
                        enablePmcModel = false,
                        latestWeightEntry = AthleteMetricEntry(1L, now, AthleteMetricType.WEIGHT_KG, 72.0),
                        latestHrRestEntry = AthleteMetricEntry(2L, now, AthleteMetricType.HR_REST_BPM, 49.0)
                    ),
                    initialTab = 2,
                    onSelectPlotMetric = {},
                    onSelectTimeRange = {},
                    onSelectHistoryFilter = {},
                    onAddEntry = { _, _, _ -> },
                    onUpdateEntry = { _, _, _, _ -> },
                    onDeleteEntry = { _, _ -> },
                    onNavigateToZones = {}
                )
            }
        }

        val addBounds = composeTestRule.onNode(
            hasAnyAncestor(hasTestTag("summary_card_weight")) and
                hasContentDescription(context.getString(R.string.athlete_profile_add_entry))
        ).performScrollTo().getUnclippedBoundsInRoot()
        assertTrue("MetricSummaryCard add button >= 48dp (was ${addBounds.width}x${addBounds.height})", addBounds.width >= 47.5.dp && addBounds.height >= 47.5.dp)

        val zonesBounds = composeTestRule.onNode(
            hasAnyAncestor(hasTestTag("summary_card_hr_rest")) and
                hasContentDescription(context.getString(R.string.athlete_profile_edit_in_zones))
        ).performScrollTo().getUnclippedBoundsInRoot()
        assertTrue("MetricSummaryCard edit-in-zones button >= 48dp (was ${zonesBounds.width}x${zonesBounds.height})", zonesBounds.width >= 47.5.dp && zonesBounds.height >= 47.5.dp)

        // Paired FTP (with 48dp icon) and W/kg (without icon) cards must match height symmetrically
        val ftpCardBounds = composeTestRule.onNodeWithTag("summary_card_ftp")
            .performScrollTo()
            .getUnclippedBoundsInRoot()
        val wPerKgCardBounds = composeTestRule.onNodeWithTag("summary_card_w_per_kg")
            .performScrollTo()
            .getUnclippedBoundsInRoot()
        assertTrue(
            "Paired FTP (${ftpCardBounds.height}) and W/kg (${wPerKgCardBounds.height}) summary cards must have symmetric heights",
            abs(ftpCardBounds.height.value - wPerKgCardBounds.height.value) <= 1.0f
        )
    }

    @Test
    @Tst("TST-UI-2818.4")
    fun safePrimaryLocale_fallsBackToDefaultWhenLocaleListEmpty_andOvernightPostureLocalized_tstUi2818_4() {
        val emptyConfig = Configuration().apply {
            setLocales(LocaleList.getEmptyLocaleList())
        }
        assertEquals(Locale.getDefault(), emptyConfig.safePrimaryLocale())

        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeTestRule,
            baseContext = context,
            locales = listOf("de"),
            widthDp = 360.dp,
            fontScale = 1.0f,
            content = { _, _ ->
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(modifier = Modifier.width(360.dp).padding(8.dp)) {
                        HrvHistoryDayCard(
                            dayGroup = HrvHistoryDayGroup(
                                dateIso = "2026-12-26",
                                entries = listOf(
                                    HrvReadinessEntry(
                                        id = 99L,
                                        dateIso = "2026-12-26",
                                        timestampMs = 1_766_736_000_000L,
                                        timezoneId = "UTC",
                                        posture = HrvPosture.OVERNIGHT_WEARABLE,
                                        rmssdMs = 62.5,
                                        lnRmssd = 4.14,
                                        restingHrBpm = 47
                                    )
                                )
                            ),
                            onEditEntry = {},
                            onDeleteEntry = {}
                        )
                    }
                }
            },
            verify = { _, localizedContext ->
                val expectedPosture = localizedContext.getString(R.string.morning_hrv_posture_overnight_wearable)
                composeTestRule.onNodeWithText(expectedPosture).assertIsDisplayed()
                composeTestRule.onNodeWithText("HF:", substring = true).assertIsDisplayed()
            }
        )
    }
}
