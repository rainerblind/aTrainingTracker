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

package com.atrainingtracker.trainingtracker.ui.aftermath

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.AndroidTestHarness
import com.atrainingtracker.trainingtracker.ComposeLayoutAuditHelper
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.SwimWorkoutAdjustCard
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented Compose semantics, interaction, and screenshot verification rendering
 * [SwimWorkoutAdjustCard] on an Android emulator (`ATT-8001`, `REQ-SET-111.3`,
 * `TST-SET-113.5`, `REQ-PRO-183.3`).
 */
@RunWith(AndroidJUnit4::class)
class SwimWorkoutAdjustCardAndroidTest {

    @get:Rule(order = 0)
    val permissionRule: GrantPermissionRule = AndroidTestHarness.createDefaultPermissionRule()

    @get:Rule(order = 1)
    val composeRule = createEmptyComposeRule()

    @Test
    @Tst("TST-SET-113.5", "TST-PRO-183.3")
    fun testRenderSwimWorkoutAdjustCardAndCaptureScreenshot() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val appContext = instrumentation.targetContext

        val cardTitle = appContext.getString(R.string.swim_adjust_card_title)
        val poolLengthLabel = appContext.getString(R.string.swim_adjust_pool_length_label)
        val lengthsLabel = appContext.getString(R.string.swim_adjust_lengths_label)
        assertTrue(cardTitle.isNotBlank())
        assertTrue(poolLengthLabel.isNotBlank())
        assertTrue(lengthsLabel.isNotBlank())

        val recordedAdjustments = mutableListOf<Pair<Double, Int>>()

        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    ATrainingTrackerTheme(setWindowColors = false) {
                        Surface(color = MaterialTheme.colorScheme.background) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .statusBarsPadding()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                SwimWorkoutAdjustCard(
                                    workoutId = 100L,
                                    currentPoolLengthM = 25.0,
                                    currentLengthCount = 32,
                                    onAdjust = { poolM, count ->
                                        recordedAdjustments.add(poolM to count)
                                        true
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }

            composeRule.waitUntil(timeoutMillis = 5_000L) {
                ComposeLayoutAuditHelper.hasVisibleTextNodes(composeRule)
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("swim_workout_adjust_card").assertIsDisplayed()
            composeRule.onNodeWithTag("swim_adjust_pool_length_selector").assertIsDisplayed()
            composeRule.onNodeWithTag("swim_adjust_lengths_value").assertTextEquals("32")
            composeRule.onNodeWithText(cardTitle, useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithText(poolLengthLabel, useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithText(lengthsLabel, useUnmergedTree = true).assertIsDisplayed()

            ComposeLayoutAuditHelper.assertComposeScreenHealthy(
                composeRule = composeRule,
                screenLabel = "SwimWorkoutAdjustCard"
            )

            // Verify interactive length increment callback & displayed counter update
            composeRule.onNodeWithTag("swim_adjust_increment_button").performClick()
            composeRule.waitUntil(timeoutMillis = 4_000L) {
                recordedAdjustments.isNotEmpty()
            }
            composeRule.waitForIdle()
            assertEquals("Increment must invoke onAdjust(25.0, 33)", listOf(25.0 to 33), recordedAdjustments)
            composeRule.onNodeWithTag("swim_adjust_lengths_value").assertTextEquals("33")

            val savedFile = ComposeLayoutAuditHelper.captureScreenshot(
                instrumentation = instrumentation,
                context = appContext,
                fileName = "ATT-8001_swim_adjust_card.png"
            )
            try {
                assertTrue("Expected cache screenshot file ${savedFile.absolutePath}", savedFile.exists() && savedFile.length() > 1000L)
            } finally {
                if (savedFile.exists()) savedFile.delete()
            }
        }
    }
}
