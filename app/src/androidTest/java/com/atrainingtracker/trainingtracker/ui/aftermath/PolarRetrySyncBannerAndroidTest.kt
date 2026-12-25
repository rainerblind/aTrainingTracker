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
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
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
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented Compose semantics, interaction, and screenshot verification rendering
 * [PolarH10RetrySyncBanner] in Polar Verity Sense modes (`ATT-7924`, `REQ-SET-109.3`,
 * `TST-SET-111.5`, `REQ-PRO-183.3`).
 */
@RunWith(AndroidJUnit4::class)
class PolarRetrySyncBannerAndroidTest {

    @get:Rule(order = 0)
    val permissionRule: GrantPermissionRule = AndroidTestHarness.createDefaultPermissionRule()

    @get:Rule(order = 1)
    val composeRule = createEmptyComposeRule()

    @Test
    @Tst("TST-SET-111.5", "TST-PRO-183.3")
    fun testRenderPolarVerityRetryBannerAndCaptureScreenshot() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val appContext = instrumentation.targetContext

        val verityTitle = appContext.getString(R.string.polar_verity_retry_sync_title)
        val verityDesc = appContext.getString(R.string.polar_verity_retry_sync_desc)
        val h10Title = appContext.getString(R.string.polar_h10_retry_sync_title)
        val h10Desc = appContext.getString(R.string.polar_h10_retry_sync_desc)
        val swimBusyTitle = appContext.getString(R.string.polar_verity_swim_busy_title)
        val retryFailedText = appContext.getString(R.string.polar_verity_retry_sync_failed)
        val syncNowLabel = appContext.getString(R.string.polar_h10_retry_sync_action)
        val dismissLabel = appContext.getString(R.string.polar_h10_retry_sync_dismiss)
        assertTrue(verityTitle.contains("Verity Sense"))
        assertTrue(verityDesc.isNotBlank() && verityDesc != h10Desc)
        assertTrue(verityTitle != h10Title)

        var syncClicks = 0
        var dismissClicks = 0

        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    ATrainingTrackerTheme(setWindowColors = false) {
                        Surface(color = MaterialTheme.colorScheme.background) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .statusBarsPadding()
                                    .padding(vertical = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                PolarH10RetrySyncBanner(
                                    onSyncNow = { syncClicks++ },
                                    onDismiss = { dismissClicks++ },
                                    isVeritySense = true
                                )
                                PolarH10RetrySyncBanner(
                                    onSyncNow = {},
                                    onDismiss = {},
                                    isVeritySense = true,
                                    isSwimBusy = true
                                )
                                PolarH10RetrySyncBanner(
                                    onSyncNow = {},
                                    onDismiss = {},
                                    isVeritySense = true,
                                    errorMessage = retryFailedText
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

            composeRule.onAllNodesWithText(verityTitle, useUnmergedTree = true).assertCountEquals(2)
            composeRule.onAllNodesWithText(verityDesc, useUnmergedTree = true).assertCountEquals(2)
            composeRule.onNodeWithText(swimBusyTitle, useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithText(retryFailedText, useUnmergedTree = true).assertIsDisplayed()

            ComposeLayoutAuditHelper.assertComposeScreenHealthy(
                composeRule = composeRule,
                screenLabel = "PolarRetrySyncBanner"
            )

            // Verify interactive Sync Now and Dismiss button callbacks fire
            composeRule.onAllNodesWithText(syncNowLabel, useUnmergedTree = true)[0].performClick()
            composeRule.onAllNodesWithText(dismissLabel, useUnmergedTree = true)[0].performClick()
            composeRule.waitForIdle()
            assertEquals("Sync Now button must invoke onSyncNow once", 1, syncClicks)
            assertEquals("Dismiss button must invoke onDismiss once", 1, dismissClicks)

            val savedFile = ComposeLayoutAuditHelper.captureScreenshot(
                instrumentation = instrumentation,
                context = appContext,
                fileName = "ATT-8000_swim_busy_banner.png"
            )
            try {
                assertTrue("Expected cache screenshot file ${savedFile.absolutePath}", savedFile.exists() && savedFile.length() > 1000L)
            } finally {
                if (savedFile.exists()) savedFile.delete()
            }
        }
    }
}
