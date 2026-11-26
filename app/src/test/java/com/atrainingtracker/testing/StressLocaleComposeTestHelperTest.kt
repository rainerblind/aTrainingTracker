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

package com.atrainingtracker.testing

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Robolectric verification for [StressLocaleComposeTestHelper] (`REQ-LOC-004.2`, `TST-LOC-004.2`):
 * proves deterministic failure when 4 localized `FilterChip`s (`Krank`, `Alkohol`, `Reise`, `Ruhetag`)
 * sit in a fixed non-wrapping `Row` at `360.dp` in `de`/`pl`, and verifies passing behavior for
 * `FlowRow`, segmented buttons, and tabs across `de`, `pl`, `es`, `fr` at `fontScale = 1.3f`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xhdpi")
class StressLocaleComposeTestHelperTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val baseContext: Context
        get() = ApplicationProvider.getApplicationContext()

    private val contextTagResources = listOf(
        "sick" to R.string.morning_hrv_tag_sick,
        "alcohol" to R.string.morning_hrv_tag_alcohol,
        "travel" to R.string.morning_hrv_tag_travel,
        "rest" to R.string.morning_hrv_tag_rest
    )

    @Test
    fun negativeTest_fixedRowWithFourLocalizedFilterChips_failsDeterministicallyInDePlAt360dp() {
        assertThrows(AssertionError::class.java) {
            StressLocaleComposeTestHelper.runAcrossStressLocales(
                composeRule = composeRule,
                baseContext = baseContext,
                locales = listOf("de", "pl"),
                widthDp = 360.dp,
                fontScale = 1.3f,
                content = { _, _ ->
                    ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp)
                                    .testTag("broken_fixed_chip_row"),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                contextTagResources.forEach { (key, resId) ->
                                    FilterChip(
                                        selected = false,
                                        onClick = {},
                                        label = { Text(text = stringResource(resId)) },
                                        modifier = Modifier.testTag("broken_chip_$key")
                                    )
                                }
                            }
                        }
                    }
                },
                verify = { localeTag, localizedContext ->
                    val rowBounds = composeRule.onNodeWithTag("broken_fixed_chip_row")
                        .getUnclippedBoundsInRoot()
                    val nodes = contextTagResources.map { (key, resId) ->
                        StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                            node = composeRule.onNodeWithTag("broken_chip_$key"),
                            label = "$localeTag/$key",
                            expectedText = localizedContext.getString(resId),
                            containerBounds = rowBounds
                        )
                    }
                    StressLocaleComposeTestHelper.assertNodesUniformSingleLineHeight(
                        nodes = nodes,
                        label = "$localeTag/broken_fixed_chip_row"
                    )
                }
            )
        }
    }

    @Test
    fun positiveTest_flowRowWithFourLocalizedFilterChips_passesAcrossAllStressLocalesAt360dpFontScale1_3() {
        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeRule,
            baseContext = baseContext,
            locales = StressLocaleComposeTestHelper.DEFAULT_STRESS_LOCALES,
            widthDp = 360.dp,
            fontScale = 1.3f,
            content = { _, _ ->
                ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("compliant_chip_flow_row"),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        contextTagResources.forEach { (key, resId) ->
                            FilterChip(
                                selected = false,
                                onClick = {},
                                label = {
                                    Text(
                                        text = stringResource(resId),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                },
                                modifier = Modifier.testTag("compliant_chip_$key")
                            )
                        }
                    }
                }
            },
            verify = { localeTag, localizedContext ->
                val flowBounds = composeRule.onNodeWithTag("compliant_chip_flow_row")
                    .getUnclippedBoundsInRoot()
                val nodes = contextTagResources.map { (key, resId) ->
                    StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                        node = composeRule.onNodeWithTag("compliant_chip_$key"),
                        label = "$localeTag/$key",
                        expectedText = localizedContext.getString(resId),
                        containerBounds = flowBounds
                    )
                }
                StressLocaleComposeTestHelper.assertNodesUniformSingleLineHeight(
                    nodes = nodes,
                    label = "$localeTag/compliant_chip_flow_row"
                )
            }
        )
    }

    @Test
    fun helperAssertsSegmentedButtonAndTabOverflowDetectionsDeterministically() {
        @Composable
        fun TwoTabOverflowProbe() {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                PrimaryTabRow(
                    selectedTabIndex = 0,
                    modifier = Modifier.fillMaxWidth().testTag("probe_tabs")
                ) {
                    Tab(
                        selected = true,
                        onClick = {},
                        text = {
                            Text(
                                text = "Sehr langer deutscher Tabtitel",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        modifier = Modifier.testTag("probe_tab_long")
                    )
                    Tab(
                        selected = false,
                        onClick = {},
                        text = { Text(text = "OK", maxLines = 1) },
                        modifier = Modifier.testTag("probe_tab_short")
                    )
                }
            }
        }

        assertThrows(AssertionError::class.java) {
            StressLocaleComposeTestHelper.runAcrossStressLocales(
                composeRule = composeRule,
                baseContext = baseContext,
                locales = listOf("de"),
                widthDp = 240.dp,
                fontScale = 1.3f,
                content = { _, _ -> TwoTabOverflowProbe() },
                verify = { _, _ ->
                    StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                        node = composeRule.onNodeWithTag("probe_tab_long"),
                        label = "de/probe_tab_long"
                    )
                }
            )
        }
    }

    @Test
    fun positiveTest_segmentedButtonsPassSingleLineAcrossStressLocales() {
        val options = listOf(
            "google" to R.string.offline_map_source_google,
            "osm" to R.string.offline_map_source_osm
        )
        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeRule,
            baseContext = baseContext,
            content = { _, _ ->
                ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier.fillMaxWidth().testTag("segmented_row")
                    ) {
                        options.forEachIndexed { idx, (key, resId) ->
                            SegmentedButton(
                                selected = idx == 0,
                                onClick = {},
                                shape = SegmentedButtonDefaults.itemShape(idx, options.size),
                                icon = {},
                                modifier = Modifier.testTag("segmented_$key")
                            ) {
                                Text(
                                    text = stringResource(resId),
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            },
            verify = { localeTag, localizedContext ->
                val rowBounds = composeRule.onNodeWithTag("segmented_row").getUnclippedBoundsInRoot()
                options.forEach { (key, resId) ->
                    StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                        node = composeRule.onNodeWithTag("segmented_$key"),
                        label = "$localeTag/$key",
                        expectedText = localizedContext.getString(resId),
                        containerBounds = rowBounds
                    )
                }
            }
        )
    }
}
