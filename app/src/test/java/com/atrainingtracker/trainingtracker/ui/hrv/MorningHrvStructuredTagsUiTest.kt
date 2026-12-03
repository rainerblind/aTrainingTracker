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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.database.hrv.HrvContextTagCodec
import com.atrainingtracker.trainingtracker.database.hrv.StructuredHrvTagDetails
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Robolectric Compose UI tests for progressive-disclosure `Injured` & `Sick` context
 * tag panels, compact badge formatting, and `360.dp @ 1.3x` `de`/`pl` stress-locale ergonomics
 * (`REQ-HRV-054`, `TST-HRV-054.6`, `Rule 8.5`, `ATT-9978`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MorningHrvStructuredTagsUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    @Tst("TST-HRV-054.6")
    fun testProgressiveDisclosure_injuredAndSickPanelsExpandSelectAndCollapse_TST_HRV_054_6() {
        var uiState by mutableStateOf(
            MorningHrvUiState(
                phase = MorningHrvPhase.READY,
                showMorningCheckOnStartScreen = false,
                enableMorningSleepAndWellness = true,
                enableSleepDurationAndQuality = false,
                enableMorningEnergy = false,
                enableMuscleSoreness = false,
                enableContextTags = true
            )
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(
                    uiState = uiState,
                    onNavigateBack = {},
                    onToggleContextTag = { tag ->
                        val nextTags = if (tag in uiState.selectedContextTags) {
                            uiState.selectedContextTags - tag
                        } else {
                            uiState.selectedContextTags + tag
                        }
                        uiState = uiState.copy(
                            selectedContextTags = nextTags,
                            injuredDetails = if (HrvContextTagCodec.TAG_INJURED in nextTags) {
                                uiState.injuredDetails ?: StructuredHrvTagDetails()
                            } else {
                                null
                            },
                            sickDetails = if (HrvContextTagCodec.TAG_SICK in nextTags) {
                                uiState.sickDetails ?: StructuredHrvTagDetails()
                            } else {
                                null
                            }
                        )
                    },
                    onStructuredTagDetailsChange = { tag, details ->
                        uiState = when (tag) {
                            HrvContextTagCodec.TAG_INJURED -> uiState.copy(injuredDetails = details)
                            HrvContextTagCodec.TAG_SICK -> uiState.copy(sickDetails = details)
                            else -> uiState
                        }
                    }
                )
            }
        }

        // Healthy day: all 5 context chips visible, both detail panels hidden
        for (tagKey in listOf("Sick", "Injured", "Alcohol", "Travel", "Rest")) {
            composeTestRule.onNodeWithTag("morning_hrv_context_tag_$tagKey").assertIsDisplayed()
        }
        composeTestRule.onNodeWithTag("morning_hrv_injured_details_panel").assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_sick_details_panel").assertDoesNotExist()

        // Tap Injured -> expands panel with Mild selected by default
        composeTestRule.onNodeWithTag("morning_hrv_context_tag_Injured").performClick()
        composeTestRule.onNodeWithTag("morning_hrv_injured_details_panel").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_injured_severity_1").assertIsSelected()
        composeTestRule.onNodeWithTag("morning_hrv_injured_severity_2").assertIsNotSelected()

        // Select Moderate, Knee, Other, and enter note with comma
        composeTestRule.onNodeWithTag("morning_hrv_injured_severity_2").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("morning_hrv_injured_detail_knee").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("morning_hrv_injured_detail_other").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("morning_hrv_injured_note_field")
            .performScrollTo()
            .performTextInput("left outer knee, stairs")

        assertEquals(HrvContextTagCodec.SEVERITY_MODERATE, uiState.effectiveInjuredDetails?.severity)
        assertEquals(
            setOf(HrvContextTagCodec.REGION_KNEE, HrvContextTagCodec.DETAIL_OTHER),
            uiState.effectiveInjuredDetails?.detailKeys
        )
        assertEquals("left outer knee, stairs", uiState.effectiveInjuredDetails?.note)
        composeTestRule.onNodeWithTag("morning_hrv_context_tag_Injured")
            .performScrollTo()
            .assertTextContains("Injured (Moderate)")

        // Tap Sick -> expands illness panel with Mild default and all 7 symptom chips
        composeTestRule.onNodeWithTag("morning_hrv_context_tag_Sick").performClick()
        composeTestRule.onNodeWithTag("morning_hrv_sick_details_panel").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_sick_severity_1").assertIsSelected()
        composeTestRule.onNodeWithTag("morning_hrv_sick_detail_fever").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("morning_hrv_sick_detail_other").performScrollTo().performClick()
        assertEquals(
            setOf(HrvContextTagCodec.SYMPTOM_FEVER, HrvContextTagCodec.DETAIL_OTHER),
            uiState.effectiveSickDetails?.detailKeys
        )

        // Deselecting Injured collapses injury panel while Sick stays open
        composeTestRule.onNodeWithTag("morning_hrv_context_tag_Injured").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("morning_hrv_injured_details_panel").assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_sick_details_panel").performScrollTo().assertIsDisplayed()
    }

    @Test
    @Tst("TST-HRV-054.6")
    fun testHrvContextTagFormatterAndBadgesRow_formatsStructuredAndLegacyTagsCleanly_TST_HRV_054_6() {
        val raw = "Alcohol:2,Injured:s=2;d=knee|other;n=left%20outer%20knee%2C%20stairs,Sick:s=1;d=fever,Travel"
        val summary = HrvContextTagFormatter.formatSummary(raw, context)
        assertEquals("Alcohol (2), Injured (Moderate), Sick (Mild), Travel", summary)

        // Legacy plain Sick stays "Sick" without synthetic severity
        val legacySummary = HrvContextTagFormatter.formatSummary("Alcohol,Sick,Rest", context)
        assertEquals("Alcohol, Sick, Rest", legacySummary)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface {
                    Column(modifier = Modifier.padding(16.dp)) {
                        HrvContextTagBadgesRow(contextTags = raw)
                    }
                }
            }
        }
        composeTestRule.onNodeWithText("Alcohol (2)").assertIsDisplayed()
        composeTestRule.onNodeWithText("Injured (Moderate)").assertIsDisplayed()
        composeTestRule.onNodeWithText("Sick (Mild)").assertIsDisplayed()
        composeTestRule.onNodeWithText("Travel").assertIsDisplayed()
    }

    @Test
    @Tst("TST-HRV-054.6")
    fun testStructuredTagPanels_stressLocalesDeAndPl_360dp_fontScale1_3_zeroMidWordWrap_TST_HRV_054_6() {
        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeTestRule,
            baseContext = context,
            locales = listOf("de", "pl"),
            content = { _, _ ->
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
                            selectedContextTags = setOf(
                                HrvContextTagCodec.TAG_INJURED,
                                HrvContextTagCodec.TAG_SICK
                            ),
                            injuredDetails = StructuredHrvTagDetails(
                                severity = HrvContextTagCodec.SEVERITY_MODERATE,
                                detailKeys = setOf(HrvContextTagCodec.REGION_KNEE, HrvContextTagCodec.REGION_FOOT_ANKLE),
                                note = "Knie außen"
                            ),
                            sickDetails = StructuredHrvTagDetails(
                                severity = HrvContextTagCodec.SEVERITY_SEVERE,
                                detailKeys = setOf(HrvContextTagCodec.SYMPTOM_SORE_THROAT, HrvContextTagCodec.SYMPTOM_FEVER),
                                note = "Halsschmerzen"
                            )
                        ),
                        onNavigateBack = {}
                    )
                }
            },
            verify = { localeTag, localizedContext ->
                // Check severity segmented buttons in BOTH Injured & Sick panels (single line, no overflow)
                for (prefix in listOf("injured", "sick")) {
                    for (level in HrvContextTagCodec.SEVERITY_OPTIONS) {
                        val expected = localizedContext.getString(hrvTagSeverityLabelRes(level))
                        val node = composeTestRule.onNodeWithTag("morning_hrv_${prefix}_severity_$level")
                        node.performScrollTo()
                        StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                            node = node,
                            label = "$localeTag/$prefix/severity_$level",
                            expectedText = expected
                        )
                    }
                }
                // Check all 10 injured region chips
                for (regionKey in HrvContextTagCodec.INJURED_REGION_KEYS) {
                    val expected = localizedContext.getString(injuredRegionLabelRes(regionKey))
                    val node = composeTestRule.onNodeWithTag("morning_hrv_injured_detail_$regionKey")
                    node.performScrollTo()
                    StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                        node = node,
                        label = "$localeTag/injured_detail_$regionKey",
                        expectedText = expected
                    )
                }
                // Check all 7 sick symptom chips
                for (symptomKey in HrvContextTagCodec.SICK_SYMPTOM_KEYS) {
                    val expected = localizedContext.getString(sickSymptomLabelRes(symptomKey))
                    val node = composeTestRule.onNodeWithTag("morning_hrv_sick_detail_$symptomKey")
                    node.performScrollTo()
                    StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                        node = node,
                        label = "$localeTag/sick_detail_$symptomKey",
                        expectedText = expected
                    )
                }
                // Check selected Injured & Sick context chips themselves
                val injuredChipLabel = localizedContext.getString(
                    R.string.morning_hrv_tag_with_severity,
                    localizedContext.getString(R.string.morning_hrv_tag_injured),
                    localizedContext.getString(R.string.morning_hrv_tag_severity_moderate)
                )
                val injuredNode = composeTestRule.onNodeWithTag("morning_hrv_context_tag_Injured")
                injuredNode.performScrollTo()
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = injuredNode,
                    label = "$localeTag/context_tag_Injured",
                    expectedText = injuredChipLabel
                )
            }
        )
    }
}
