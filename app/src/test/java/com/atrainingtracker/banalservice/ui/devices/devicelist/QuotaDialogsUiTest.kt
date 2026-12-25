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

package com.atrainingtracker.banalservice.ui.devices.devicelist

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceUiData
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.components.core.AppBottomSheetContent
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Behavioral Compose UI verification and Rule 8.5 stress-locale (`en`, `de`, `pl` at `360.dp`,
 * Light & Dark) screenshot tests rendering authentic production [SwapOrUpgradeDialog] /
 * [SwapOrUpgradeSheetBody] and [KeepExternalSensorBottomSheet] / [KeepExternalSensorSheetBody]
 * (REQ-SET-084.5, REQ-SET-084.8, REQ-PRO-132, TST-SET-084.8, TST-SET-084.13, ATT-9931).
 */
// Linked test specs: TST-SET-084
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w820dp-h1600dp-xhdpi")
class QuotaDialogsUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun sampleExternalDevice(
        id: Long,
        name: String,
        protocol: Protocol = Protocol.BLUETOOTH_LE,
        deviceType: DeviceType = DeviceType.HRM
    ) = DeviceUiData(
        id = id,
        protocol = protocol,
        deviceType = deviceType,
        lastSeen = null,
        manufacturer = "Test",
        deviceName = name,
        isPaired = true,
        linkedEquipment = emptyList(),
        availableEquipment = emptyList(),
        powerFeaturesFlags = null,
        batteryPercentage = 90,
        linkedSportTypes = emptyList(),
        deviceTypeIconRes = 0,
        batteryStatusIconRes = 0,
        onEquipmentResId = 0,
        wheelCircumference = null,
        calibrationFactor = null,
        powerFeatures = null,
        isConnected = true,
        mainValue = null,
        allValues = null,
        isNewlyDiscovered = false
    )

    @Test
    fun keepExternalSensorBottomSheet_singleSelectRadioAndCallbacks_behavioral_TST_SET_084_8() {
        val devices = listOf(
            sampleExternalDevice(1L, "Polar H10", Protocol.BLUETOOTH_LE, DeviceType.HRM),
            sampleExternalDevice(2L, "Stages Power LR", Protocol.ANT_PLUS, DeviceType.BIKE_POWER)
        )
        var confirmedIds: Set<Long>? = null
        var supporterClicks = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                KeepExternalSensorBottomSheet(
                    currentlyPairedDevices = devices,
                    defaultKeepDeviceIds = setOf(1L),
                    onConfirmSelection = { confirmedIds = it },
                    onNavigateToSupporter = { supporterClicks++ },
                    onDismiss = {},
                    showFreeTrialHint = true
                )
            }
        }

        composeTestRule.onNodeWithText("Keep 1 Active External Sensor").assertIsDisplayed()
        composeTestRule.onNodeWithText("External Sensors (1/1):").assertIsDisplayed()
        composeTestRule.onNodeWithText("Polar H10").assertIsDisplayed()
        composeTestRule.onNodeWithText("Stages Power LR").assertIsDisplayed()

        // Switch single-select RadioButton to Stages Power LR and confirm
        composeTestRule.onNodeWithText("Stages Power LR").performClick()
        composeTestRule.onNodeWithText("Keep Selected").performClick()
        assertEquals(setOf(2L), confirmedIds)

        // Verify Support Development CTA callback
        composeTestRule.onNodeWithText("Support Development").performClick()
        assertEquals(1, supporterClicks)
    }

    @Test
    fun swapOrUpgradeDialog_rendersExternalCandidateAndDispatchesSwap_behavioral_TST_SET_084_8() {
        val candidate = sampleExternalDevice(2L, "Stages Power LR", Protocol.ANT_PLUS, DeviceType.BIKE_POWER)
        val paired = listOf(sampleExternalDevice(1L, "Polar H10", Protocol.BLUETOOTH_LE, DeviceType.HRM))
        var swapPair: Pair<Long, Long>? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                SwapOrUpgradeDialog(
                    candidateDevice = candidate,
                    currentlyPairedDevices = paired,
                    recommendedUnpairDeviceId = 1L,
                    onSwapConfirmed = { unpairId, pairId -> swapPair = unpairId to pairId },
                    onNavigateToSupporter = {},
                    onDismiss = {},
                    showFreeTrialHint = true
                )
            }
        }

        composeTestRule.onNodeWithText("External Sensor Limit (1/1 Slot Used)").assertIsDisplayed()
        composeTestRule.onNodeWithText("Select external sensor to unpair:").assertIsDisplayed()
        composeTestRule.onNodeWithText("Polar H10").assertIsDisplayed()

        composeTestRule.onNodeWithText("Swap & Pair").performClick()
        assertEquals(1L to 2L, swapPair)
    }

    @Test
    @Tst("TST-SET-084.13")
    fun captureQuotaDialogsComparisonScreenshot_en_TST_SET_084_13() {
        captureQuotaDialogsComparison("docs/engineering/test_evidence/tickets/ATT-9931/screenshots/ATT-9931_quota_dialogs_en_360dp.png")
    }

    @Test
    @Tst("TST-SET-084.13")
    @Config(sdk = [34], qualifiers = "de-w820dp-h1600dp-xhdpi")
    fun captureQuotaDialogsComparisonScreenshot_de_TST_SET_084_13() {
        captureQuotaDialogsComparison("docs/engineering/test_evidence/tickets/ATT-9931/screenshots/ATT-9931_quota_dialogs_de_360dp.png")
    }

    @Test
    @Tst("TST-SET-084.13")
    @Config(sdk = [34], qualifiers = "pl-w820dp-h1600dp-xhdpi")
    fun captureQuotaDialogsComparisonScreenshot_pl_TST_SET_084_13() {
        captureQuotaDialogsComparison("docs/engineering/test_evidence/tickets/ATT-9931/screenshots/ATT-9931_quota_dialogs_pl_360dp.png")
    }

    private fun captureQuotaDialogsComparison(relativeOutputPath: String) {
        val hrm = sampleExternalDevice(1L, "Polar H10", Protocol.BLUETOOTH_LE, DeviceType.HRM)
        val power = sampleExternalDevice(2L, "Stages Power LR", Protocol.ANT_PLUS, DeviceType.BIKE_POWER)

        composeTestRule.setContent {
            Column(
                modifier = Modifier
                    .width(760.dp)
                    .background(Color(0xFF888888))
                    .padding(8.dp)
                    .testTag("quota_dialogs_comparison"),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxWidth()) {
                        QuotaDialogsSideBySide(themeLabel = "Light (360dp)", hrm = hrm, power = power)
                    }
                }
                ATrainingTrackerTheme(darkTheme = true) {
                    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxWidth()) {
                        QuotaDialogsSideBySide(themeLabel = "Dark (360dp)", hrm = hrm, power = power)
                    }
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("quota_dialogs_comparison").assertIsDisplayed()
        composeTestRule.onNodeWithText("Light (360dp)").assertIsDisplayed()
        composeTestRule.onNodeWithText("Dark (360dp)").assertIsDisplayed()
        assertTrue(
            "Both Light and Dark quota dialogs must render Polar H10 sensor row",
            composeTestRule.onAllNodesWithText("Polar H10").fetchSemanticsNodes().size >= 2
        )

        val bmp = composeTestRule.onNodeWithTag("quota_dialogs_comparison")
            .captureToImage()
            .asAndroidBitmap()
        assertTrue("Screenshot bitmap width must be > 100px", bmp.width > 100)
        assertTrue("Screenshot bitmap height must be > 100px", bmp.height > 100)

        val repoRoot = if (File("..", "docs/engineering").exists()) File("..") else File(".")
        val outFile = File(repoRoot, relativeOutputPath)
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        assertTrue("Screenshot must exist: ${outFile.absolutePath}", outFile.exists())
        assertTrue("Screenshot must be non-empty", outFile.length() > 1024L)
    }

    @Composable
    private fun QuotaDialogsSideBySide(
        themeLabel: String,
        hrm: DeviceUiData,
        power: DeviceUiData
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(text = themeLabel, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AppBottomSheetContent(
                    title = stringResource(R.string.swap_dialog_title),
                    onDismissRequest = {},
                    modifier = Modifier.width(360.dp),
                    icon = Icons.Default.SwapHoriz,
                    scrollable = false,
                    actions = {
                        TextButton(onClick = {}, modifier = Modifier.fillMaxWidth()) {
                            Text(text = stringResource(R.string.cancel), textAlign = TextAlign.Center)
                        }
                    }
                ) {
                    SwapOrUpgradeSheetBody(
                        candidateDevice = power,
                        currentlyPairedDevices = listOf(hrm),
                        recommendedUnpairDeviceId = hrm.id,
                        selectedUnpairId = hrm.id,
                        onSelectUnpairId = {},
                        onSwapConfirmed = { _, _ -> },
                        onNavigateToSupporter = {},
                        onDismiss = {},
                        showFreeTrialHint = true
                    )
                }

                AppBottomSheetContent(
                    title = stringResource(R.string.keep_two_sensors_title),
                    onDismissRequest = {},
                    modifier = Modifier.width(360.dp),
                    icon = Icons.Default.Devices,
                    scrollable = false,
                    actions = null
                ) {
                    KeepExternalSensorSheetBody(
                        currentlyPairedDevices = listOf(hrm, power),
                        defaultId = hrm.id,
                        selectedId = hrm.id,
                        onSelectId = {},
                        onConfirmSelection = {},
                        onNavigateToSupporter = {},
                        onDismiss = {},
                        showFreeTrialHint = true
                    )
                }
            }
        }
    }
}
