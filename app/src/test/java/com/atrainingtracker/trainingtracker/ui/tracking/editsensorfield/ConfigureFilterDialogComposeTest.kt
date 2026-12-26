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

package com.atrainingtracker.trainingtracker.ui.tracking.editsensorfield

import android.graphics.Bitmap
import com.atrainingtracker.testing.GoldenScreenshotOutput
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.filters.FilterType
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Robolectric Compose UI tests for [ConfigureFilterDialogContent] verifying
 * backspace-to-empty without `"1"` snapping, European comma decimals in `[0.01, 1.0]` without
 * cursor/separator snapping, mode/type unconditional resync, and Save button gating
 * (`REQ-TRK-101.2`, `TST-TRK-101.2`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ConfigureFilterDialogComposeTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-TRK-101.2")
    fun movingAverageInput_allowsBackspaceToEmptyAndEntering10Without110Bug_tstTrk101_2() {
        val uiState = mutableStateOf(
            EditDialogUiState(
                selectedFilterType = FilterType.MOVING_AVERAGE_TIME,
                filterConstant = 3.0,
                movingAverageUnit = "sec",
                isCustomFilterExpanded = true
            )
        )
        val emittedConstants = mutableListOf<Double>()

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                ConfigureFilterDialogContent(
                    uiState = uiState.value,
                    onModeChanged = { uiState.value = uiState.value.copy(isCustomFilterExpanded = it) },
                    onPresetSelected = {},
                    onFilterTypeChanged = { uiState.value = uiState.value.copy(selectedFilterType = it) },
                    onFilterConstantChanged = { v ->
                        emittedConstants.add(v)
                        uiState.value = uiState.value.copy(filterConstant = v)
                    },
                    onUnitChanged = {},
                    onDismissRequest = {},
                    onSave = {}
                )
            }
        }

        val saveLabel = RuntimeEnvironment.getApplication().getString(R.string.save)
        val input = composeTestRule.onNodeWithTag("filter_moving_average_input")
        input.assertTextContains("3")
        composeTestRule.onNodeWithText(saveLabel).assertIsEnabled()

        // Clearing field must stay empty (never snap back to "1") and disable Save
        input.performTextClearance()
        composeTestRule.waitForIdle()
        assertTrue("Clearing field must not emit 1.0", emittedConstants.isEmpty())
        composeTestRule.onNodeWithText(saveLabel).assertIsNotEnabled()

        // Typing "10" into cleared field must produce 10.0 (never "110")
        input.performTextInput("10")
        composeTestRule.waitForIdle()
        input.assertTextContains("10")
        assertEquals(10.0, uiState.value.filterConstant, 1e-6)
        composeTestRule.onNodeWithText(saveLabel).assertIsEnabled()
    }

    @Test
    @Tst("TST-TRK-101.2")
    fun exponentialSmoothingInput_acceptsCommaDecimalIn001To100WithoutSnappingAndRejectsOutOfRange_tstTrk101_2() {
        val uiState = mutableStateOf(
            EditDialogUiState(
                selectedFilterType = FilterType.EXPONENTIAL_SMOOTHING,
                filterConstant = 0.8,
                isCustomFilterExpanded = true
            )
        )
        val emittedConstants = mutableListOf<Double>()

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                ConfigureFilterDialogContent(
                    uiState = uiState.value,
                    onModeChanged = { uiState.value = uiState.value.copy(isCustomFilterExpanded = it) },
                    onPresetSelected = {},
                    onFilterTypeChanged = { uiState.value = uiState.value.copy(selectedFilterType = it) },
                    onFilterConstantChanged = { v ->
                        emittedConstants.add(v)
                        uiState.value = uiState.value.copy(filterConstant = v.coerceIn(0.01, 1.0))
                    },
                    onUnitChanged = {},
                    onDismissRequest = {},
                    onSave = {}
                )
            }
        }

        val saveLabel = RuntimeEnvironment.getApplication().getString(R.string.save)
        val input = composeTestRule.onNodeWithTag("filter_exponential_smoothing_input")

        // External filterConstant update when lastEmittedExpConstant is null resyncs text cleanly
        composeTestRule.runOnUiThread {
            uiState.value = uiState.value.copy(filterConstant = 0.5)
        }
        composeTestRule.waitForIdle()
        input.assertTextContains("0.5")

        // Type "0,25" -> commits 0.25 and preserves comma without snapping to "0.25"
        input.performTextReplacement("0,25")
        composeTestRule.waitForIdle()
        input.assertTextContains("0,25")
        assertEquals(0.25, uiState.value.filterConstant, 1e-6)
        composeTestRule.onNodeWithText(saveLabel).assertIsEnabled()

        // Boundaries 0,01 and 1,0 are valid
        input.performTextReplacement("0,01")
        composeTestRule.waitForIdle()
        assertEquals(0.01, uiState.value.filterConstant, 1e-6)
        composeTestRule.onNodeWithText(saveLabel).assertIsEnabled()

        input.performTextReplacement("1,0")
        composeTestRule.waitForIdle()
        assertEquals(1.0, uiState.value.filterConstant, 1e-6)
        composeTestRule.onNodeWithText(saveLabel).assertIsEnabled()

        // Invalid values (< 0.01 such as "0,005", "0", "1,5", "NaN", "") disable Save without overwriting text
        for (invalid in listOf("0,005", "0", "1,5", "NaN", "Infinity", "")) {
            val countBefore = emittedConstants.size
            input.performTextReplacement(invalid)
            composeTestRule.waitForIdle()
            assertEquals("Invalid alpha '$invalid' must not emit", countBefore, emittedConstants.size)
            composeTestRule.onNodeWithText(saveLabel).assertIsNotEnabled()
            if (invalid.isNotEmpty()) {
                input.assertTextContains(invalid)
            }
        }
    }

    @Test
    @Tst("TST-TRK-101.2")
    fun modeAndFilterTypeTransitions_resyncUnconditionallyAndKeepPresetsAndNonNumericSaveEnabled_tstTrk101_2() {
        val uiState = mutableStateOf(
            EditDialogUiState(
                selectedFilterType = FilterType.MOVING_AVERAGE_TIME,
                filterConstant = 3.0,
                movingAverageUnit = "sec",
                isCustomFilterExpanded = true
            )
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                ConfigureFilterDialogContent(
                    uiState = uiState.value,
                    onModeChanged = { uiState.value = uiState.value.copy(isCustomFilterExpanded = it) },
                    onPresetSelected = {},
                    onFilterTypeChanged = { uiState.value = uiState.value.copy(selectedFilterType = it) },
                    onFilterConstantChanged = { uiState.value = uiState.value.copy(filterConstant = it) },
                    onUnitChanged = {},
                    onDismissRequest = {},
                    onSave = {}
                )
            }
        }

        val saveLabel = RuntimeEnvironment.getApplication().getString(R.string.save)
        val maInput = composeTestRule.onNodeWithTag("filter_moving_average_input")

        // Clear custom input -> Save disabled
        maInput.performTextClearance()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(saveLabel).assertIsNotEnabled()

        // Switch to Presets mode -> Save MUST be enabled even though custom text was cleared
        composeTestRule.runOnUiThread {
            uiState.value = uiState.value.copy(isCustomFilterExpanded = false, filterConstant = 30.0)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(saveLabel).assertIsEnabled()

        // Switch back to Custom mode -> text unconditionally resyncs to "30" and Save is enabled
        composeTestRule.runOnUiThread {
            uiState.value = uiState.value.copy(isCustomFilterExpanded = true)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("filter_moving_average_input").assertTextContains("30")
        composeTestRule.onNodeWithText(saveLabel).assertIsEnabled()

        // Switch to non-numeric types (INSTANTANEOUS, AVERAGE, MAX_VALUE) -> Save always enabled
        for (nonNumeric in listOf(FilterType.INSTANTANEOUS, FilterType.AVERAGE, FilterType.MAX_VALUE)) {
            composeTestRule.runOnUiThread {
                uiState.value = uiState.value.copy(selectedFilterType = nonNumeric)
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithText(saveLabel).assertIsEnabled()
        }

        // Switch to EXPONENTIAL_SMOOTHING -> text unconditionally resyncs to "0.8"
        composeTestRule.runOnUiThread {
            uiState.value = uiState.value.copy(
                selectedFilterType = FilterType.EXPONENTIAL_SMOOTHING,
                filterConstant = 0.8
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("filter_exponential_smoothing_input").assertTextContains("0.8")
        composeTestRule.onNodeWithText(saveLabel).assertIsEnabled()
    }

    @Test
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h780dp")
    @Tst("TST-TRK-101.2")
    fun captureConfigureFilterDialogGermanCommaDecimalScreenshot_tstTrk101_2() {
        val uiState = mutableStateOf(
            EditDialogUiState(
                selectedFilterType = FilterType.EXPONENTIAL_SMOOTHING,
                filterConstant = 0.8,
                isCustomFilterExpanded = true
            )
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(color = MaterialTheme.colorScheme.surface) {
                    ConfigureFilterDialogContent(
                        uiState = uiState.value,
                        onModeChanged = { uiState.value = uiState.value.copy(isCustomFilterExpanded = it) },
                        onPresetSelected = {},
                        onFilterTypeChanged = {},
                        onFilterConstantChanged = { uiState.value = uiState.value.copy(filterConstant = it) },
                        onUnitChanged = {},
                        onDismissRequest = {},
                        onSave = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("filter_exponential_smoothing_input").performTextReplacement("0,25")
        composeTestRule.waitForIdle()
        assertEquals(0.25, uiState.value.filterConstant, 1e-6)

        val bmp = composeTestRule.onRoot().captureToImage().asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-10148_configure_filter_de.png"
        )
        assertTrue("Screenshot must exist", outFile.exists())
        assertTrue("Screenshot must be non-empty", outFile.length() > 0)
    }
}
