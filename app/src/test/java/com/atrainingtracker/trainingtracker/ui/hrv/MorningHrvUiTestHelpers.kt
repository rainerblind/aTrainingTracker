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

package com.atrainingtracker.trainingtracker.ui.hrv

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityStatus
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.database.hrv.CalibrationProgressState
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessResult
import com.atrainingtracker.trainingtracker.database.hrv.HrvSensorModality
import com.atrainingtracker.trainingtracker.database.hrv.ReadinessStatus
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.HrvTrendMetricMode
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.HrvTrendPoint
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.formatHrvTrendTooltipLines
import com.atrainingtracker.trainingtracker.ui.athleteprofile.AthleteProfileContent
import com.atrainingtracker.trainingtracker.ui.athleteprofile.AthleteProfileUiState
import com.atrainingtracker.trainingtracker.ui.athleteprofile.resolveFitnessHubTabs
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln

private const val PREVIEW_BG_HEX = 0xFF888888L
private const val COMPACT_WIDTH_DP = 840
private const val PREVIEW_SPACING_DP = 8
private const val DEFAULT_HRV_DURATION_SEC = 60
private const val DAY_MS = 86_400_000L
private const val BASE_EPOCH_MS = 1_730_419_200_000L
private const val SAMPLE_EPOCH_MS = 1_732_080_000_000L
private const val HEIGHT_TOLERANCE_PX = 2f
private const val WIDTH_TOLERANCE_DP = 1
private const val PORTION_ONE = 1
private const val PORTION_TWO = 2
private const val PORTION_THREE = 3
private const val PORTION_FOUR = 4
private const val OPTICAL_ID_OFFSET = 100
private const val ECG_HR = 50
private const val ECG_RMSSD = 64.0
private const val ECG_SCORE = 83.0
private const val OPTICAL_COHORT_HR = 54
private const val OPTICAL_COHORT_RMSSD = 46.0
private const val OPTICAL_COHORT_SCORE = 76.5
private const val SAMPLE_HR = 53
private const val SAMPLE_RMSSD = 58.4
private const val SAMPLE_LN_RMSSD = 4.067
private const val SAMPLE_SCORE = 81.3
private const val SAMPLE_SDNN = 66.2
private const val SAMPLE_ARTIFACT_PCT = 1.4
private const val SAMPLE_CAL_DAYS = 3

/**
 * Shared Compose UI test fixtures and verification helpers for `ui/hrv` tests (`ATT-9847`).
 */
internal object MorningHrvUiTestHelpers {

    val CONTEXT_TAG_RESOURCES = listOf(
        "Sick" to R.string.morning_hrv_tag_sick,
        "Injured" to R.string.morning_hrv_tag_injured,
        "Alcohol" to R.string.morning_hrv_tag_alcohol,
        "Travel" to R.string.morning_hrv_tag_travel,
        "Rest" to R.string.morning_hrv_tag_rest
    )

    val POSTURE_LABEL_RESOURCES = listOf(
        R.string.morning_hrv_posture_supine,
        R.string.morning_hrv_posture_seated,
        R.string.morning_hrv_posture_standing
    )

    @Composable
    fun SideBySideLightDarkPreview(
        tag: String,
        panelHeight: Dp,
        lightState: MorningHrvUiState,
        darkState: MorningHrvUiState,
        forceFullHrv: Boolean = false
    ) {
        Row(
            modifier = Modifier
                .width(COMPACT_WIDTH_DP.dp)
                .background(Color(PREVIEW_BG_HEX))
                .padding(PREVIEW_SPACING_DP.dp)
                .testTag(tag),
            horizontalArrangement = Arrangement.spacedBy(PREVIEW_SPACING_DP.dp)
        ) {
            ATrainingTrackerTheme(darkTheme = false) {
                Box(modifier = Modifier.weight(1f).height(panelHeight)) {
                    MorningHrvCheckContent(
                        uiState = lightState,
                        onNavigateBack = {},
                        forceFullHrv = forceFullHrv
                    )
                }
            }
            ATrainingTrackerTheme(darkTheme = true) {
                Box(modifier = Modifier.weight(1f).height(panelHeight)) {
                    MorningHrvCheckContent(
                        uiState = darkState,
                        onNavigateBack = {},
                        forceFullHrv = forceFullHrv
                    )
                }
            }
        }
    }

    fun buildSampleOpticalUiState(
        artifactRatePct: Double = SAMPLE_ARTIFACT_PCT,
        highArtifactWarning: Boolean = false,
        signalQualityStatus: HrvSignalQualityStatus = HrvSignalQualityStatus.VALID,
        calibrationDaysCount: Int = SAMPLE_CAL_DAYS
    ): MorningHrvUiState {
        val entry = HrvReadinessEntry(
            timestampMs = SAMPLE_EPOCH_MS,
            dateIso = "2026-11-20",
            timezoneId = "UTC",
            restingHrBpm = SAMPLE_HR,
            rmssdMs = SAMPLE_RMSSD,
            lnRmssd = SAMPLE_LN_RMSSD,
            hrvScore100 = SAMPLE_SCORE,
            sdnnMs = SAMPLE_SDNN,
            artifactRatePct = artifactRatePct,
            durationSec = DEFAULT_HRV_DURATION_SEC,
            posture = HrvPosture.SEATED,
            sensorModality = HrvSensorModality.OPTICAL_PPI
        )
        val readiness = HrvReadinessResult(
            targetDateIso = "2026-11-20",
            posture = HrvPosture.SEATED,
            status = ReadinessStatus.CALIBRATING,
            mu7d = null,
            n7d = calibrationDaysCount,
            mu60d = null,
            sigma60d = null,
            n60d = calibrationDaysCount,
            swcLower = null,
            swcUpper = null,
            calibrationDaysCount = calibrationDaysCount,
            calibrationProgressMessage = "Day $calibrationDaysCount of 14 baseline calibration",
            todayEntry = entry,
            calibrationState = CalibrationProgressState.BASELINE_60D
        )
        return MorningHrvUiState(
            phase = MorningHrvPhase.COMPLETED,
            posture = HrvPosture.SEATED,
            currentHeartRateBpm = SAMPLE_HR,
            isOpticalPpiSession = true,
            artifactRatePct = artifactRatePct,
            highArtifactWarning = highArtifactWarning,
            signalQualityStatus = signalQualityStatus,
            computedEntry = entry,
            readinessResult = readiness
        )
    }

    fun buildMixedModalityCohortEntries(baseDate: LocalDate, totalDays: Int): List<HrvReadinessEntry> {
        val ecgEntries = (0 until totalDays).map { i ->
            HrvReadinessEntry(
                id = (i + 1).toLong(),
                timestampMs = BASE_EPOCH_MS + i * DAY_MS,
                dateIso = baseDate.plusDays(i.toLong()).toString(),
                timezoneId = "UTC",
                restingHrBpm = ECG_HR,
                rmssdMs = ECG_RMSSD,
                lnRmssd = ln(ECG_RMSSD),
                hrvScore100 = ECG_SCORE,
                durationSec = DEFAULT_HRV_DURATION_SEC,
                posture = HrvPosture.SUPINE,
                isPrimaryForDay = true,
                sensorModality = HrvSensorModality.ECG
            )
        }
        val opticalEntries = (OPTICAL_COHORT_START until totalDays).map { i ->
            HrvReadinessEntry(
                id = (OPTICAL_ID_OFFSET + i).toLong(),
                timestampMs = BASE_EPOCH_MS + 1000L + i * DAY_MS,
                dateIso = baseDate.plusDays(i.toLong()).toString(),
                timezoneId = "UTC",
                restingHrBpm = OPTICAL_COHORT_HR,
                rmssdMs = OPTICAL_COHORT_RMSSD,
                lnRmssd = ln(OPTICAL_COHORT_RMSSD),
                hrvScore100 = OPTICAL_COHORT_SCORE,
                durationSec = DEFAULT_HRV_DURATION_SEC,
                posture = HrvPosture.SUPINE,
                isPrimaryForDay = true,
                sensorModality = HrvSensorModality.OPTICAL_PPI
            )
        }
        return ecgEntries + opticalEntries
    }

    private const val OPTICAL_COHORT_START = 10

    fun assertContextTagChipsSingleLineAtCompactWidth(
        composeTestRule: ComposeContentTestRule,
        context: Context,
        localeTag: String,
        expectedRestLabel: String
    ) {
        assertEquals(
            "Expected localized Rest tag for locale '$localeTag'",
            expectedRestLabel,
            context.getString(R.string.morning_hrv_tag_rest)
        )
        var selectedTags by mutableStateOf(emptySet<String>())
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(
                    uiState = MorningHrvUiState(
                        phase = MorningHrvPhase.READY,
                        showMorningCheckOnStartScreen = false,
                        enableMorningSleepAndWellness = true,
                        enableSleepDurationAndQuality = true,
                        enableMorningEnergy = true,
                        enableMuscleSoreness = true,
                        enableContextTags = true,
                        selectedContextTags = selectedTags
                    ),
                    onNavigateBack = {},
                    onToggleContextTag = { key ->
                        selectedTags = if (key in selectedTags) selectedTags - key else selectedTags + key
                    }
                )
            }
        }
        val flowRowBounds = composeTestRule.onNodeWithTag("morning_hrv_context_tags_flow_row")
            .performScrollTo()
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()

        assertAllTagsSingleLine(composeTestRule, context, localeTag, "unselected", flowRowBounds)
        composeTestRule.onNodeWithTag("morning_hrv_context_tag_Rest").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertTrue("[$localeTag] Clicking Rest chip must toggle selection", selectedTags.contains("Rest"))
        assertAllTagsSingleLine(composeTestRule, context, localeTag, "rest-selected", flowRowBounds)
    }

    private fun assertAllTagsSingleLine(
        composeTestRule: ComposeContentTestRule,
        context: Context,
        localeTag: String,
        stateLabel: String,
        flowRowBounds: DpRect
    ) {
        val chipHeights = CONTEXT_TAG_RESOURCES.map { (tagKey, strRes) ->
            assertSingleTagChip(composeTestRule, context, tagKey, strRes, "$localeTag/$stateLabel", flowRowBounds)
        }
        val baselineHeight = chipHeights.first()
        chipHeights.forEachIndexed { idx, h ->
            assertTrue(
                "[$localeTag/$stateLabel] Chips must keep uniform height: $chipHeights (idx=$idx)",
                abs(h - baselineHeight) <= HEIGHT_TOLERANCE_PX
            )
        }
    }

    private fun assertSingleTagChip(
        composeTestRule: ComposeContentTestRule,
        context: Context,
        tagKey: String,
        strRes: Int,
        scopeLabel: String,
        flowRowBounds: DpRect
    ): Float {
        val expectedText = context.getString(strRes)
        val interaction = composeTestRule.onNodeWithTag("morning_hrv_context_tag_$tagKey")
            .performScrollTo()
            .assertIsDisplayed()
        val chipBounds = interaction.getUnclippedBoundsInRoot()
        assertTrue(
            "[$scopeLabel] Chip '$expectedText' left overflow",
            chipBounds.left >= flowRowBounds.left - WIDTH_TOLERANCE_DP.dp
        )
        assertTrue(
            "[$scopeLabel] Chip '$expectedText' right overflow",
            chipBounds.right <= flowRowBounds.right + WIDTH_TOLERANCE_DP.dp
        )
        val chipNode = interaction.fetchSemanticsNode()
        val layoutAction = chipNode.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action
        assertNotNull("[$scopeLabel] Missing GetTextLayoutResult for '$expectedText'", layoutAction)
        val layouts = mutableListOf<TextLayoutResult>()
        assertTrue(layoutAction?.invoke(layouts) == true && layouts.isNotEmpty())
        val layout = layouts.first()
        assertEquals(expectedText, layout.layoutInput.text.text)
        assertEquals("[$scopeLabel] Chip '$expectedText' must stay on 1 line", 1, layout.lineCount)
        val lineWidth = layout.getLineRight(0) - layout.getLineLeft(0)
        assertTrue(lineWidth <= layout.layoutInput.constraints.maxWidth + 1f)
        assertTrue(lineWidth <= layout.size.width + 1f)
        assertFalse(layout.didOverflowHeight)
        assertFalse(layout.isLineEllipsized(0))
        assertEquals(expectedText.length, layout.getLineEnd(0, visibleEnd = true))
        return chipNode.boundsInRoot.height
    }

    fun verifyStressLocaleContextAndPostureChips(
        composeTestRule: ComposeContentTestRule,
        localeTag: String,
        localizedContext: Context
    ) {
        val flowRowBounds = composeTestRule.onNodeWithTag("morning_hrv_context_tags_flow_row")
            .performScrollTo()
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val chipNodes = CONTEXT_TAG_RESOURCES.map { (tagKey, strRes) ->
            val node = composeTestRule.onNodeWithTag("morning_hrv_context_tag_$tagKey")
                .performScrollTo()
                .assertIsDisplayed()
            StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                node = node,
                label = "$localeTag/contextTag/$tagKey",
                expectedText = localizedContext.getString(strRes),
                containerBounds = flowRowBounds
            )
        }
        StressLocaleComposeTestHelper.assertNodesUniformSingleLineHeight(
            nodes = chipNodes,
            label = "$localeTag/contextTags"
        )
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_summary")
            .performScrollTo()
            .assertIsDisplayed()
        val summaryNode = composeTestRule.onNodeWithTag(
            "morning_hrv_posture_duration_summary_text",
            useUnmergedTree = true
        ).assertIsDisplayed()
        val expectedSummary = localizedContext.getString(
            R.string.morning_hrv_posture_duration_summary_fmt,
            localizedContext.getString(R.string.morning_hrv_posture_supine),
            DEFAULT_HRV_DURATION_SEC
        )
        StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
            node = summaryNode,
            label = "$localeTag/postureSummary",
            expectedText = expectedSummary
        )
        if (composeTestRule.onAllNodesWithTag("morning_hrv_posture_duration_expanded").fetchSemanticsNodes().isEmpty()) {
            composeTestRule.onNodeWithTag("morning_hrv_posture_duration_summary").performScrollTo().performClick()
            composeTestRule.waitForIdle()
        }
        POSTURE_LABEL_RESOURCES.forEach { postureRes ->
            val expectedLabel = localizedContext.getString(postureRes)
            val postureNode = composeTestRule.onNodeWithText(expectedLabel)
                .performScrollTo()
                .assertIsDisplayed()
            StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                node = postureNode,
                label = "$localeTag/posture/$expectedLabel",
                expectedText = expectedLabel
            )
        }
    }

    fun verifyStressLocaleAlcoholPortionSelector(
        composeTestRule: ComposeContentTestRule,
        localeTag: String,
        localizedContext: Context
    ) {
        val flowRowBounds = composeTestRule.onNodeWithTag("morning_hrv_context_tags_flow_row")
            .performScrollTo()
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val expectedAlcoholChip = localizedContext.getString(R.string.morning_hrv_tag_alcohol_with_portions, "4+")
        val alcoholChipNode = composeTestRule.onNodeWithTag("morning_hrv_context_tag_Alcohol")
            .performScrollTo()
            .assertIsDisplayed()
        StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
            node = alcoholChipNode,
            label = "$localeTag/alcoholChip4Plus",
            expectedText = expectedAlcoholChip,
            containerBounds = flowRowBounds
        )
        val selectorBounds = composeTestRule.onNodeWithTag("morning_hrv_alcohol_portions_selector")
            .performScrollTo()
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val labelNode = composeTestRule.onNodeWithTag("morning_hrv_alcohol_portions_label")
            .performScrollTo()
            .assertIsDisplayed()
        StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
            node = labelNode,
            label = "$localeTag/alcoholPortionsLabel",
            expectedText = localizedContext.getString(R.string.morning_hrv_alcohol_portions_label)
        )
        val options = listOf(PORTION_ONE to "1", PORTION_TWO to "2", PORTION_THREE to "3", PORTION_FOUR to "4+")
        options.forEach { (option, expectedText) ->
            val segNode = composeTestRule.onNodeWithTag("morning_hrv_alcohol_portion_$option")
                .performScrollTo()
                .assertIsDisplayed()
            StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                node = segNode,
                label = "$localeTag/portionSegment/$expectedText",
                expectedText = expectedText,
                containerBounds = selectorBounds
            )
        }
    }

    fun setContentScreen(
        composeTestRule: ComposeContentTestRule,
        uiState: MorningHrvUiState,
        forceFullHrv: Boolean = false,
        onStart: () -> Unit = {},
        onSaveStandaloneWellness: () -> Unit = {}
    ) {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(
                    uiState = uiState,
                    onNavigateBack = {},
                    forceFullHrv = forceFullHrv,
                    onStart = onStart,
                    onSaveStandaloneWellness = onSaveStandaloneWellness
                )
            }
        }
    }

    fun verifyGermanCompactNoRrLayout(composeTestRule: ComposeContentTestRule, context: Context) {
        val expectedPill = context.getString(R.string.morning_hrv_pinned_phase_waiting_rr)
        assertEquals("Warte auf RR…", expectedPill)
        val expectedTitle = context.getString(R.string.morning_hrv_state_no_rr)
        assertEquals("Kein RR/PPI-Signal", expectedTitle)
        StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
            node = composeTestRule.onNodeWithText(expectedPill).assertIsDisplayed(),
            label = "de/360dp/waitingRrPill",
            expectedText = expectedPill
        )
        val slotBounds = composeTestRule.onNodeWithTag("morning_hrv_active_info_slot")
            .performScrollTo()
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
            node = composeTestRule.onNodeWithTag("morning_hrv_active_info_slot_title").assertIsDisplayed(),
            label = "de/360dp/noRrSlotTitle",
            expectedText = expectedTitle,
            containerBounds = slotBounds
        )
        composeTestRule.onNodeWithTag("morning_hrv_start_button")
            .assertIsDisplayed().assertIsNotEnabled()
        composeTestRule.onNodeWithTag("morning_hrv_save_wellness_secondary_button")
            .performScrollTo().assertIsDisplayed().assertIsEnabled()
    }

    fun verifyAlcoholPortionDisclosure(composeTestRule: ComposeContentTestRule, context: Context) {
        var selectedTags by mutableStateOf(emptySet<String>())
        var portions by mutableStateOf<Int?>(null)
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(
                    uiState = MorningHrvUiState(
                        phase = MorningHrvPhase.READY,
                        showMorningCheckOnStartScreen = false,
                        enableMorningSleepAndWellness = true,
                        enableSleepDurationAndQuality = false,
                        enableMorningEnergy = false,
                        enableMuscleSoreness = false,
                        enableContextTags = true,
                        selectedContextTags = selectedTags,
                        alcoholPortions = portions
                    ),
                    onNavigateBack = {},
                    onToggleContextTag = { key ->
                        val removing = selectedTags.contains(key)
                        selectedTags = if (removing) selectedTags - key else selectedTags + key
                        if (key == "Alcohol") portions = if (removing) null else PORTION_ONE
                    },
                    onAlcoholPortionsChange = { newPortions ->
                        if ("Alcohol" in selectedTags) portions = newPortions
                    }
                )
            }
        }
        composeTestRule.onNodeWithTag("morning_hrv_alcohol_portions_selector").assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_tag_alcohol)).assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_context_tag_Alcohol").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(PORTION_ONE, portions)
        assertAlcoholChipPortion(composeTestRule, context, "1")
        composeTestRule.onNodeWithTag("morning_hrv_alcohol_portion_2").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(PORTION_TWO, portions)
        assertAlcoholChipPortion(composeTestRule, context, "2")
        composeTestRule.onNodeWithTag("morning_hrv_alcohol_portion_4").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(PORTION_FOUR, portions)
        assertAlcoholChipPortion(composeTestRule, context, "4+")
        composeTestRule.onNodeWithTag("morning_hrv_context_tag_Alcohol").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertNull(portions)
        composeTestRule.onNodeWithTag("morning_hrv_alcohol_portions_selector").assertDoesNotExist()
    }

    private fun assertAlcoholChipPortion(
        composeTestRule: ComposeContentTestRule,
        context: Context,
        portionLabel: String
    ) {
        composeTestRule.onNodeWithTag("morning_hrv_alcohol_portions_selector").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(
            context.getString(R.string.morning_hrv_tag_alcohol_with_portions, portionLabel)
        ).assertIsDisplayed()
    }

    fun verifyContextTagHistoryBadgesAndTooltip(composeTestRule: ComposeContentTestRule, context: Context) {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                androidx.compose.foundation.layout.Column {
                    HrvContextTagBadgesRow(
                        contextTags = "Alcohol:2,Travel",
                        modifier = Modifier.testTag("quantified_badges")
                    )
                    HrvContextTagBadgesRow(
                        contextTags = "Alcohol,Rest",
                        modifier = Modifier.testTag("legacy_badges")
                    )
                }
            }
        }
        composeTestRule.onNodeWithText(
            context.getString(R.string.morning_hrv_tag_alcohol_with_portions, "2")
        ).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_tag_travel)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_tag_alcohol)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_tag_rest)).assertIsDisplayed()

        val quantifiedPoint = HrvTrendPoint(
            dateIso = "2026-11-27",
            timestampMs = 1L,
            rawValue = 4.12,
            mu7d = 4.10,
            swcLower = 3.90,
            swcUpper = 4.30,
            status = ReadinessStatus.OPTIMAL,
            contextTags = "Alcohol:2,Travel"
        )
        val quantifiedLines = formatHrvTrendTooltipLines(
            point = quantifiedPoint,
            metricMode = HrvTrendMetricMode.LN_RMSSD,
            locale = Locale.ENGLISH,
            context = context
        )
        assertEquals(PORTION_TWO, quantifiedLines.size)
        val expectedAlcohol2 = context.getString(R.string.morning_hrv_tag_alcohol_with_portions, "2")
        val expectedTravel = context.getString(R.string.morning_hrv_tag_travel)
        assertEquals("$expectedAlcohol2, $expectedTravel", quantifiedLines[1])
        val legacyLines = formatHrvTrendTooltipLines(
            point = quantifiedPoint.copy(contextTags = "Alcohol"),
            metricMode = HrvTrendMetricMode.LN_RMSSD,
            locale = Locale.ENGLISH,
            context = context
        )
        assertEquals(PORTION_TWO, legacyLines.size)
        assertEquals(context.getString(R.string.morning_hrv_tag_alcohol), legacyLines[1])
        val noTagLines = formatHrvTrendTooltipLines(
            point = quantifiedPoint.copy(contextTags = null),
            metricMode = HrvTrendMetricMode.LN_RMSSD,
            locale = Locale.ENGLISH,
            context = context
        )
        assertEquals(1, noTagLines.size)
    }

    fun verifyAthleteProfileHrvHistoryRow(composeTestRule: ComposeContentTestRule, context: Context) {
        val quantifiedEntry = HrvReadinessEntry(
            id = 101L,
            timestampMs = 1_732_694_400_000L,
            dateIso = "2026-11-27",
            timezoneId = "Europe/Berlin",
            restingHrBpm = 54,
            rmssdMs = 56.2,
            lnRmssd = 4.03,
            posture = HrvPosture.SUPINE,
            contextTags = "Alcohol:2,Travel"
        )
        val legacyEntry = HrvReadinessEntry(
            id = 102L,
            timestampMs = 1_732_608_000_000L,
            dateIso = "2026-11-26",
            timezoneId = "Europe/Berlin",
            restingHrBpm = 50,
            rmssdMs = 64.0,
            lnRmssd = 4.16,
            posture = HrvPosture.SUPINE,
            contextTags = "Alcohol"
        )
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                AthleteProfileContent(
                    uiState = AthleteProfileUiState(
                        enablePmcModel = false,
                        enableCardioPowerDynamics = false,
                        hasHrvReadings = true,
                        hrvReadinessEntries = listOf(quantifiedEntry, legacyEntry)
                    ),
                    onSelectPlotMetric = {},
                    onSelectTimeRange = {},
                    onSelectHistoryFilter = {},
                    onAddEntry = { _, _, _ -> },
                    onUpdateEntry = { _, _, _, _ -> },
                    onDeleteEntry = { _, _ -> },
                    initialTab = resolveFitnessHubTabs(
                        enablePmcModel = false,
                        enableCardioPowerDynamics = false
                    ).indexOf(R.string.fitness_tab_hrv)
                )
            }
        }
        composeTestRule.onNodeWithTag("hrv_history_entry_tags_101").assertIsDisplayed()
        composeTestRule.onNodeWithText(
            context.getString(R.string.morning_hrv_tag_alcohol_with_portions, "2")
        ).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_tag_travel)).assertIsDisplayed()
        composeTestRule.onNodeWithTag("hrv_history_entry_tags_102").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_tag_alcohol)).assertIsDisplayed()
    }

    fun verifyNoRrGuidanceAndStandaloneWellness(composeTestRule: ComposeContentTestRule, context: Context) {
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_pinned_phase_waiting_rr))
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("58 bpm").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_active_info_slot").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_state_no_rr)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_active_slot_no_rr_body))
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_pinned_phase_ready))
            .assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_active_slot_no_sensor_title))
            .assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_start_button")
            .assertIsDisplayed().assertIsNotEnabled().performClick()
        composeTestRule.onNodeWithTag("morning_hrv_save_wellness_secondary_button")
            .performScrollTo().assertIsDisplayed().assertIsEnabled().performClick()
    }

    fun verifyFullHrvLayoutOrder(composeTestRule: ComposeContentTestRule) {
        val pinnedBarBounds = composeTestRule.onNodeWithTag("morning_hrv_pinned_live_bar").getUnclippedBoundsInRoot()
        val startBtnBounds = composeTestRule.onNodeWithTag("morning_hrv_start_button").getUnclippedBoundsInRoot()
        val protocolBounds = composeTestRule.onNodeWithTag("morning_hrv_protocol_card").getUnclippedBoundsInRoot()
        val postureBounds =
            composeTestRule.onNodeWithTag("morning_hrv_posture_duration_card").getUnclippedBoundsInRoot()
        val infoSlotBounds = composeTestRule.onNodeWithTag("morning_hrv_active_info_slot").getUnclippedBoundsInRoot()
        val wellnessBounds = composeTestRule.onNodeWithTag("morning_hrv_wellness_card").getUnclippedBoundsInRoot()
        val saveWellnessBounds =
            composeTestRule.onNodeWithTag("morning_hrv_save_wellness_secondary_button").getUnclippedBoundsInRoot()
        assertTrue(pinnedBarBounds.bottom <= protocolBounds.top)
        assertTrue(startBtnBounds.bottom <= wellnessBounds.top)
        assertTrue(protocolBounds.bottom <= postureBounds.top)
        assertTrue(postureBounds.bottom <= infoSlotBounds.top)
        assertTrue(infoSlotBounds.bottom <= wellnessBounds.top)
        assertTrue(wellnessBounds.bottom <= saveWellnessBounds.top)
    }
}
