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

package com.atrainingtracker.trainingtracker.ui.knownlocations

import android.app.Application
import com.atrainingtracker.testing.GoldenScreenshotOutput
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.common.filters.FilterBottomSheetBody
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Robolectric `createComposeRule()` behavioral UI tests & Rule 8.5 PNG screenshot verification
 * for [KnownLocationsFilterSheetBody] and [ActiveKnownLocationsFilterChipsRow] (`REQ-UI-466`, `TST-UI-466`, `ATT-10333`).
 */
// Linked test specs: TST-UI-466
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
class KnownLocationsFilterUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Tst("TST-UI-466")
    @Test
    fun filterBottomSheet_retainsConfiguredPresetAndTogglesAlwaysShowManual_en() {
        val context: Context = ApplicationProvider.getApplicationContext()
        var applied: KnownLocationsFilterCriteria? = null
        var cleared = false
        var dismissed = false

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface {
                    KnownLocationsFilterSheetBody(
                        criteria = KnownLocationsFilterCriteria(
                            query = "",
                            minStarts = null,
                            alwaysShowManualLocations = false
                        ),
                        configuredMinStarts = 8,
                        onApplyCriteria = { applied = it },
                        onClearAll = { cleared = true },
                        onDismissRequest = { dismissed = true }
                    )
                }
            }
        }

        // Custom Expert Settings threshold (8) stays selectable even after clearing criteria.minStarts
        composeTestRule.onNodeWithTag("known_locations_filter_preset_8").assertIsDisplayed()
        composeTestRule.onNodeWithTag("known_locations_filter_manual_switch")
            .assertIsDisplayed()
            .assertIsOff()

        // Select configured >= 8 preset and toggle "Always show manually added locations" ON
        composeTestRule.onNodeWithTag("known_locations_filter_preset_8").performClick()
        composeTestRule.onNodeWithTag("known_locations_filter_manual_switch").performClick()
        composeTestRule.onNodeWithTag("known_locations_filter_manual_switch").assertIsOn()

        // Apply via OK button
        composeTestRule.onNodeWithText(context.getString(R.string.OK)).performClick()

        assertTrue("Sheet should dismiss on apply", dismissed)
        assertFalse("Clear all should not have been triggered", cleared)
        assertEquals(
            KnownLocationsFilterCriteria(query = "", minStarts = 8, alwaysShowManualLocations = true),
            applied
        )
    }

    @Tst("TST-UI-466", "TST-STB-058.1")
    @Test
    fun filterBottomSheet_resetAllClearsStartsAndManualToggle() {
        val context: Context = ApplicationProvider.getApplicationContext()
        var cleared = false
        var applied: KnownLocationsFilterCriteria? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface {
                    KnownLocationsFilterSheetBody(
                        criteria = KnownLocationsFilterCriteria(
                            query = "Alps",
                            minStarts = 8,
                            alwaysShowManualLocations = true
                        ),
                        configuredMinStarts = 8,
                        onApplyCriteria = { applied = it },
                        onClearAll = { cleared = true },
                        onDismissRequest = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("known_locations_filter_manual_switch").assertIsOn()
        composeTestRule.onNodeWithText(context.getString(R.string.filter_reset)).performClick()
        composeTestRule.onNodeWithTag("known_locations_filter_manual_switch").assertIsOff()
        assertTrue("Reset all callback must fire", cleared)

        composeTestRule.onNodeWithText(context.getString(R.string.OK)).performClick()
        assertEquals("", applied?.query)
        assertNull(applied?.minStarts)
        assertEquals(false, applied?.alwaysShowManualLocations)
    }

    @Tst("TST-STB-058.1")
    @Test
    fun knownLocationsFilterBottomSheet_clearAllResetsMinStartsToNull_regressionLock() {
        val context: Context = ApplicationProvider.getApplicationContext()
        var cleared = false
        var applied: KnownLocationsFilterCriteria? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                KnownLocationsFilterBottomSheet(
                    criteria = KnownLocationsFilterCriteria(query = "Home", minStarts = 5, alwaysShowManualLocations = true),
                    onApplyCriteria = { applied = it },
                    onClearAll = { cleared = true },
                    onDismissRequest = {},
                    configuredMinStarts = 5
                )
            }
        }

        composeTestRule.onNodeWithText(context.getString(R.string.filter_reset)).performClick()
        assertTrue("Clear All must invoke onClearAll", cleared)
        composeTestRule.onNodeWithText(context.getString(R.string.OK)).performClick()
        assertEquals("", applied?.query)
        assertNull("Draft minStarts must reset to null (not default 5) on Clear All", applied?.minStarts)
        assertEquals(false, applied?.alwaysShowManualLocations)
    }

    @Tst("TST-UI-466")
    @Test
    fun activeFilterChipsRow_rendersAndDismissesManualToggleChip() {
        var removedManual = false
        var removedStarts = false

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface {
                    ActiveKnownLocationsFilterChipsRow(
                        criteria = KnownLocationsFilterCriteria(
                            query = "",
                            minStarts = 8,
                            alwaysShowManualLocations = true
                        ),
                        onRemoveQuery = {},
                        onRemoveMinStarts = { removedStarts = true },
                        onRemoveAlwaysShowManual = { removedManual = true },
                        onClearAll = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("known_locations_filter_chip_starts").assertIsDisplayed()
        composeTestRule.onNodeWithTag("known_locations_filter_chip_manual").assertIsDisplayed().performClick()
        assertTrue("Tapping manual chip must invoke onRemoveAlwaysShowManual", removedManual)
        assertFalse("Starts chip callback must not fire when dismissing manual chip", removedStarts)
    }

    @Tst("TST-UI-466")
    @Test
    @Config(sdk = [34], application = Application::class, qualifiers = "en-w740dp-h640dp-xxhdpi")
    fun captureVisualEvidence_en360dpLightAndDark_Rule8_5() {
        captureFilterSheetEvidence("ATT-10333_filter_sheet_en.png")
    }

    @Tst("TST-UI-466")
    @Test
    @Config(sdk = [34], application = Application::class, qualifiers = "de-w740dp-h640dp-xxhdpi")
    fun captureVisualEvidence_deStress360dpLightAndDark_Rule8_5() {
        captureFilterSheetEvidence("ATT-10333_filter_sheet_de.png")
    }

    private fun captureFilterSheetEvidence(fileName: String) {
        val activeCriteria = KnownLocationsFilterCriteria(
            query = "",
            minStarts = 8,
            alwaysShowManualLocations = true
        )

        composeTestRule.setContent {
            Row(modifier = Modifier.testTag("att10333_evidence_root")) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.width(360.dp)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            ActiveKnownLocationsFilterChipsRow(
                                criteria = activeCriteria,
                                onRemoveQuery = {},
                                onRemoveMinStarts = {},
                                onRemoveAlwaysShowManual = {},
                                onClearAll = {}
                            )
                            HorizontalDivider()
                            KnownLocationsFilterSheetBody(
                                criteria = activeCriteria,
                                configuredMinStarts = 8,
                                onApplyCriteria = {},
                                onClearAll = {},
                                onDismissRequest = {}
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.width(8.dp).height(460.dp).background(MaterialTheme.colorScheme.outline))
                ATrainingTrackerTheme(darkTheme = true) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.width(360.dp)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            ActiveKnownLocationsFilterChipsRow(
                                criteria = activeCriteria,
                                onRemoveQuery = {},
                                onRemoveMinStarts = {},
                                onRemoveAlwaysShowManual = {},
                                onClearAll = {}
                            )
                            HorizontalDivider()
                            KnownLocationsFilterSheetBody(
                                criteria = activeCriteria,
                                configuredMinStarts = 8,
                                onApplyCriteria = {},
                                onClearAll = {},
                                onDismissRequest = {}
                            )
                        }
                    }
                }
            }
        }

        composeTestRule.onNodeWithTag("att10333_evidence_root").assertIsDisplayed()
        val bitmap = composeTestRule.onNodeWithTag("att10333_evidence_root")
            .captureToImage()
            .asAndroidBitmap()

        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bitmap,
            trackedRelativePath = "docs/engineering/walkthroughs/img/$fileName"
        )
        assertTrue(
            "Captured screenshot ${outFile.absolutePath} must exist and be non-empty",
            outFile.exists() && outFile.length() > 1000L
        )
    }

    @Composable
    private fun KnownLocationsFilterSheetBody(
        criteria: KnownLocationsFilterCriteria,
        configuredMinStarts: Int,
        onApplyCriteria: (KnownLocationsFilterCriteria) -> Unit,
        onClearAll: () -> Unit,
        onDismissRequest: () -> Unit
    ) {
        var draft by remember(criteria) { mutableStateOf(criteria) }
        FilterBottomSheetBody(
            title = stringResource(R.string.filter_known_locations_title),
            onDismissRequest = onDismissRequest,
            onClearAll = {
                draft = KnownLocationsFilterCriteria(
                    query = "",
                    minStarts = null,
                    alwaysShowManualLocations = false
                )
                onClearAll()
            },
            onApply = {
                onApplyCriteria(draft.copy(query = draft.query.trim()))
                onDismissRequest()
            }
        ) {
            KnownLocationsFilterFields(
                draft = draft,
                configuredMinStarts = configuredMinStarts,
                activeMinStarts = criteria.minStarts,
                onDraftChange = { draft = it }
            )
        }
    }
}
