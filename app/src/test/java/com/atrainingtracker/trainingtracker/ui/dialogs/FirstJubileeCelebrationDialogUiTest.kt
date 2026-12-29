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

package com.atrainingtracker.trainingtracker.ui.dialogs

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI tests for [FirstJubileeCelebrationDialog] verifying Open Source Edition
 * suppression of Google Play Store review and financial support appeal sections (REQ-UI-2811.2).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h900dp-xhdpi")
class FirstJubileeCelebrationDialogUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-UI-2811.2")
    fun firstJubileeDialog_openSourceTier_omitsPlayReviewAndFinancialSupportCtas_tstUi2811_2() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                FirstJubileeCelebrationDialog(
                    count = 100,
                    sportName = "Cycling",
                    supporterTier = SupporterTier.OPEN_SOURCE,
                    onRequestInAppReview = {},
                    onSendFeedbackEmail = {},
                    onNavigateToSupporter = {},
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(context.getString(R.string.jubilee_action_email_feedback))
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.jubilee_action_review))
            .assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.jubilee_review_prompt))
            .assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.jubilee_supporter_appeal_title))
            .assertDoesNotExist()
    }

    @Test
    @Tst("TST-UI-2811.2")
    fun firstJubileeDialog_freeTier_displaysEmailReviewAndFinancialSupportCtas_tstUi2811_2() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                FirstJubileeCelebrationDialog(
                    count = 100,
                    sportName = "Cycling",
                    supporterTier = SupporterTier.FREE,
                    onRequestInAppReview = {},
                    onSendFeedbackEmail = {},
                    onNavigateToSupporter = {},
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(context.getString(R.string.jubilee_action_email_feedback))
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.jubilee_action_review))
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.jubilee_supporter_appeal_message))
            .performScrollTo()
            .assertIsDisplayed()
    }
}
