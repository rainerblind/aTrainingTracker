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

package com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.atrainingtracker.trainingtracker.testing.Tst
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Robolectric Compose UI test verifying optimistic state rollback and cancellation
 * handling in [SwimWorkoutAdjustCard] (`REQ-STB-038.3`, `TST-STB-038.3`, `REQ-PRO-132`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SwimWorkoutAdjustCardRollbackUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-STB-038.3")
    fun testOnAdjustReturnsFalse_revertsLengthsAndPoolLengthAndClearsSpinner() {
        var calls = 0
        composeTestRule.setContent {
            MaterialTheme {
                SwimWorkoutAdjustCard(
                    workoutId = 42L,
                    currentPoolLengthM = 25.0,
                    currentLengthCount = 20,
                    onAdjust = { _, _ ->
                        calls++
                        false
                    }
                )
            }
        }

        composeTestRule.onNodeWithTag("swim_adjust_lengths_value").assertTextEquals("20")
        composeTestRule.onNodeWithTag("swim_adjust_increment_button").performClick()
        composeTestRule.waitForIdle()

        assertEquals(1, calls)
        composeTestRule.onNodeWithTag("swim_adjust_lengths_value").assertTextEquals("20")
        composeTestRule.onNodeWithTag("swim_adjust_progress_indicator").assertDoesNotExist()

        // Selecting 50 m preset when onAdjust fails must revert back to 25 m
        composeTestRule.onNodeWithText("50 m").performClick()
        composeTestRule.waitForIdle()
        assertEquals(2, calls)
        composeTestRule.onNodeWithText("25 m").assertIsSelected()
        composeTestRule.onNodeWithTag("swim_adjust_progress_indicator").assertDoesNotExist()
    }

    @Test
    @Tst("TST-STB-038.3")
    fun testOnAdjustThrowsNonCancellationAndCancellation_revertsStateAndClearsSpinner() {
        var shouldCancel = false
        composeTestRule.setContent {
            MaterialTheme {
                SwimWorkoutAdjustCard(
                    workoutId = 43L,
                    currentPoolLengthM = 25.0,
                    currentLengthCount = 10,
                    onAdjust = { _, _ ->
                        if (shouldCancel) {
                            throw CancellationException("simulated cancellation")
                        } else {
                            throw IllegalStateException("disk write failed")
                        }
                    }
                )
            }
        }

        composeTestRule.onNodeWithTag("swim_adjust_increment_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("swim_adjust_lengths_value").assertTextEquals("10")
        composeTestRule.onNodeWithTag("swim_adjust_progress_indicator").assertDoesNotExist()

        shouldCancel = true
        composeTestRule.onNodeWithTag("swim_adjust_decrement_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("swim_adjust_lengths_value").assertTextEquals("10")
        composeTestRule.onNodeWithTag("swim_adjust_progress_indicator").assertDoesNotExist()
    }

    @Test
    @Tst("TST-STB-038.3")
    fun testOnAdjustReturnsTrue_retainsUpdatedLengths() {
        var lastLength = 0.0
        var lastCount = 0
        composeTestRule.setContent {
            MaterialTheme {
                SwimWorkoutAdjustCard(
                    workoutId = 44L,
                    currentPoolLengthM = 25.0,
                    currentLengthCount = 12,
                    onAdjust = { length, count ->
                        lastLength = length
                        lastCount = count
                        true
                    }
                )
            }
        }

        composeTestRule.onNodeWithTag("swim_adjust_increment_button").performClick()
        composeTestRule.waitForIdle()

        assertEquals(25.0, lastLength, 0.001)
        assertEquals(13, lastCount)
        composeTestRule.onNodeWithTag("swim_adjust_lengths_value").assertIsDisplayed().assertTextEquals("13")
    }
}
