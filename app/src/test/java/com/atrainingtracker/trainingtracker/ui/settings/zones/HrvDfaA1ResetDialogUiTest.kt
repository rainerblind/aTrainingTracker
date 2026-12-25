/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.atrainingtracker.trainingtracker.ui.settings.zones

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.atrainingtracker.trainingtracker.settings.ZoneDisplayOptions
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Robolectric Compose UI test verifying canonical red factory-reset confirmation
 * in [HrvDfaA1SettingsContent] (`REQ-SET-157.3`, `TST-SET-157.3`, `ATT-10254`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-rUS-w412dp-h900dp-xhdpi")
class HrvDfaA1ResetDialogUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-SET-157.3")
    fun resetToDefaults_showsConfirmationDialog_cancelPreservesThresholdsAndConfirmResets_tstSet157_3() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val t1Flow = MutableStateFlow(0.85f)
        val t2Flow = MutableStateFlow(0.60f)
        val mockTuningStore = mockk<TuningPreferencesDataStore>(relaxed = true) {
            every { dfaA1ThresholdT1Flow } returns t1Flow
            every { dfaA1ThresholdT2Flow } returns t2Flow
            coEvery { setDfaA1Thresholds(any(), any()) } coAnswers {
                t1Flow.value = firstArg()
                t2Flow.value = secondArg()
            }
        }
        val mockSettingsStore = mockk<SettingsDataStore>(relaxed = true) {
            every { hrvZoneDisplayOptionsFlow } returns MutableStateFlow(ZoneDisplayOptions())
            every { getHrvZoneDisplayOptionsSync() } returns ZoneDisplayOptions()
        }

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                HrvDfaA1SettingsContent(
                    tuningPreferencesDataStore = mockTuningStore,
                    settingsDataStore = mockSettingsStore
                )
            }
        }
        composeTestRule.waitForIdle()

        val resetLabel = context.getString(R.string.reset_to_defaults)
        val dialogTitle = context.getString(R.string.hrv_dfa_a1_reset_defaults_dialog_title)

        // Tap Reset -> confirmation dialog opens, zero writes yet
        composeTestRule.onNodeWithText(resetLabel).performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(dialogTitle).assertIsDisplayed()
        coVerify(exactly = 0) { mockTuningStore.setDfaA1Thresholds(any(), any()) }

        // Tap Cancel -> dialog dismisses and custom thresholds stay untouched
        composeTestRule.onNodeWithTag("factory_reset_cancel_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(dialogTitle).assertDoesNotExist()
        coVerify(exactly = 0) { mockTuningStore.setDfaA1Thresholds(any(), any()) }

        // Tap Reset -> Confirm -> defaults restored
        composeTestRule.onNodeWithText(resetLabel).performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("factory_reset_confirm_button").performClick()
        composeTestRule.waitForIdle()

        coVerify(exactly = 1) {
            mockTuningStore.setDfaA1Thresholds(
                TuningPreferencesDefaults.DEFAULT_DFA_A1_THRESHOLD_T1,
                TuningPreferencesDefaults.DEFAULT_DFA_A1_THRESHOLD_T2
            )
        }
    }
}
