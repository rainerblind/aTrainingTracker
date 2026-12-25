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

package com.atrainingtracker.banalservice.ui.devices.editdevice

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented Compose semantics, interaction, and screenshot verification rendering
 * [PolarBackupRecordingCard] for Polar Verity Sense on an Android emulator
 * (`ATT-7923`, `REQ-SET-108.1`, `TST-SET-110.5`, `REQ-PRO-183.3`).
 */
@RunWith(AndroidJUnit4::class)
class EditDevicePolarBackupAndroidTest {

    @get:Rule(order = 0)
    val permissionRule: GrantPermissionRule = AndroidTestHarness.createDefaultPermissionRule()

    @get:Rule(order = 1)
    val composeRule = createEmptyComposeRule()

    @Test
    @Tst("TST-SET-110.5", "TST-PRO-183.3")
    fun testRenderPolarVerityBackupCardsAndCaptureScreenshot() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val appContext = instrumentation.targetContext
        val titleText = appContext.getString(R.string.device_polar_verity_backup_recording_title)
        val disabledHint = appContext.getString(R.string.device_polar_h10_backup_recording_requires_android_13)

        var checkedAndroid13Plus by mutableStateOf(true)
        var toggleEvents = 0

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
                                Text(
                                    text = "Polar Sense A1B2C3D4",
                                    style = MaterialTheme.typography.titleLarge
                                )
                                PolarBackupRecordingCard(
                                    checked = checkedAndroid13Plus,
                                    isVeritySense = true,
                                    isAndroid13Plus = true,
                                    onCheckedChange = { newValue ->
                                        toggleEvents++
                                        checkedAndroid13Plus = newValue
                                    }
                                )
                                PolarBackupRecordingCard(
                                    checked = true,
                                    isVeritySense = true,
                                    isAndroid13Plus = false,
                                    onCheckedChange = {}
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

            composeRule.onNodeWithText("Polar Sense A1B2C3D4").assertIsDisplayed()
            composeRule.onAllNodesWithText(titleText, useUnmergedTree = true).assertCountEquals(2)
            composeRule.onNodeWithText(disabledHint, useUnmergedTree = true).assertIsDisplayed()
            composeRule.onAllNodesWithTag("polar_backup_recording_card", useUnmergedTree = true).assertCountEquals(2)
            val switches = composeRule.onAllNodesWithTag("polar_backup_recording_switch", useUnmergedTree = true)
            switches.assertCountEquals(2)
            switches[0].assertIsEnabled().assertIsOn()
            switches[1].assertIsNotEnabled()

            ComposeLayoutAuditHelper.assertComposeScreenHealthy(
                composeRule = composeRule,
                screenLabel = "EditDevicePolarBackup"
            )

            // Verify interactive toggle callback updates state cleanly
            switches[0].performClick()
            composeRule.waitForIdle()
            assertEquals("Expected one toggle callback invocation", 1, toggleEvents)
            assertFalse("Switch state must toggle to false after click", checkedAndroid13Plus)
            switches[0].assertIsOff()

            val outFile = ComposeLayoutAuditHelper.captureScreenshot(
                instrumentation = instrumentation,
                context = appContext,
                fileName = "att7923_verity_backup_card.png"
            )
            try {
                assertTrue("Captured screenshot in cacheDir must exist and be non-empty", outFile.exists() && outFile.length() > 1024L)
            } finally {
                if (outFile.exists()) outFile.delete()
            }
        }
    }
}
