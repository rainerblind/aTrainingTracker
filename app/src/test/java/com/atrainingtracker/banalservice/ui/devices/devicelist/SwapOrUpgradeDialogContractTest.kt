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

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceUiData
import com.atrainingtracker.testing.LocalizationTestCache
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.regex.Pattern

/**
 * Behavioral Compose UI and 9-locale resource contract tests for [SwapOrUpgradeDialog]
 * (REQ-SET-084.4, REQ-SET-084.8, REQ-UI-149, TST-SET-084, TST-UI-102, ATT-5470, ATT-5661, ATT-9931).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SwapOrUpgradeDialogContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun createDevice(id: Long, name: String): DeviceUiData = DeviceUiData(
        id = id,
        protocol = Protocol.BLUETOOTH_LE,
        deviceType = DeviceType.HRM,
        lastSeen = null,
        manufacturer = "Polar",
        deviceName = name,
        isPaired = true,
        linkedEquipment = emptyList(),
        availableEquipment = emptyList(),
        powerFeaturesFlags = null,
        batteryPercentage = 90,
        deviceTypeIconRes = 0,
        batteryStatusIconRes = 0,
        onEquipmentResId = 0,
        wheelCircumference = null,
        calibrationFactor = null,
        powerFeatures = null,
        isConnected = false,
        mainValue = null,
        allValues = null
    )

    @Test
    fun testSwapOrUpgradeDialog_rendersCandidateAndDispatchesSwapAndSupporterCallbacks() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val candidate = createDevice(id = 30L, name = "Wahoo KICKR")
        val existing1 = createDevice(id = 10L, name = "Polar H10")
        val existing2 = createDevice(id = 20L, name = "Garmin Speed")

        var swappedPair: Pair<Long, Long>? = null
        var supporterClicked = false
        var dismissCount = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                SwapOrUpgradeDialog(
                    candidateDevice = candidate,
                    currentlyPairedDevices = listOf(existing1, existing2),
                    recommendedUnpairDeviceId = existing2.id,
                    onSwapConfirmed = { unpairId, pairId -> swappedPair = unpairId to pairId },
                    onNavigateToSupporter = { supporterClicked = true },
                    onDismiss = { dismissCount++ }
                )
            }
        }

        composeTestRule.onNodeWithText(context.getString(R.string.swap_dialog_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText(
            context.getString(R.string.swap_dialog_message, candidate.deviceName)
        ).assertIsDisplayed()
        composeTestRule.onNodeWithText(existing1.deviceName).assertExists()
        composeTestRule.onNodeWithText(existing2.deviceName).assertExists()

        // Default selection must be recommendedUnpairDeviceId (existing2)
        composeTestRule.onNodeWithText(context.getString(R.string.swap_dialog_action_swap))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        assertEquals(existing2.id to candidate.id, swappedPair)

        // Clicking unlock must invoke onDismiss and onNavigateToSupporter
        composeTestRule.onNodeWithText(context.getString(R.string.swap_dialog_action_unlock))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        assertTrue("Unlock CTA must invoke onNavigateToSupporter", supporterClicked)
        assertTrue("Unlock CTA must dismiss the sheet first", dismissCount >= 1)
    }

    @Test
    fun testSwapAndKeepSensorsStrings_existAcrossAll9LocalesWithPlaceholderParity_TST_SET_084_13() {
        val keys = listOf(
            "swap_dialog_title",
            "swap_dialog_select_device_to_unpair",
            "swap_dialog_message",
            "swap_dialog_action_swap",
            "swap_dialog_action_unlock",
            "keep_two_sensors_title",
            "keep_two_sensors_message",
            "keep_two_sensors_selection_header",
            "keep_two_sensors_action_confirm",
            "keep_two_sensors_action_unlock"
        )

        val emojiPattern = Pattern.compile(
            "[\\x{1F300}-\\x{1F64F}\\x{1F680}-\\x{1F6FF}\\x{2600}-\\x{26FF}\\x{2700}-\\x{27BF}]"
        )

        for (locale in LocalizationTestCache.LOCALES) {
            val strings = LocalizationTestCache.getStrings(locale)

            for (key in keys) {
                val rawContent = strings[key]
                assertNotNull("Key '$key' must exist in $locale/strings.xml", rawContent)
                assertFalse("Key '$key' in $locale must not be blank", rawContent!!.isBlank())
                assertFalse(
                    "Key '$key' in $locale must not contain decorative emojis (ATT-5400)",
                    emojiPattern.matcher(rawContent).find()
                )
            }

            val swapTitle = strings["swap_dialog_title"]!!
            assertTrue(
                "swap_dialog_title in $locale must reflect 1/1 slot limit: $swapTitle",
                swapTitle.contains("1/1")
            )
            assertFalse(
                "swap_dialog_title in $locale must NOT contain legacy 2/2: $swapTitle",
                swapTitle.contains("2/2")
            )

            val swapMessage = strings["swap_dialog_message"]!!
            assertTrue(
                "swap_dialog_message in $locale must contain positional placeholder '%1\$s'",
                swapMessage.contains("%1\$s")
            )
            assertTrue("swap_dialog_message in $locale must mention BLE/ANT+", swapMessage.contains("BLE/ANT+"))

            val keepHeader = strings["keep_two_sensors_selection_header"]!!
            assertTrue(
                "keep_two_sensors_selection_header in $locale must contain '%1\$d/%2\$d'",
                keepHeader.contains("%1\$d/%2\$d")
            )

            val keepMessage = strings["keep_two_sensors_message"]!!
            assertTrue("keep_two_sensors_message in $locale must mention BLE/ANT+", keepMessage.contains("BLE/ANT+"))
        }
    }

    @Test
    fun testSwapAndKeepSensorsStrings_appreciativeExternalQuotaWordingGermanAndEnglish_TST_SET_084_13() {
        val deStrings = LocalizationTestCache.getStrings("values-de")
        val deTitle = deStrings["swap_dialog_title"]
        val deMessage = deStrings["swap_dialog_message"]
        val deSwapUnlock = deStrings["swap_dialog_action_unlock"]
        val deKeepTitle = deStrings["keep_two_sensors_title"]
        val deKeepUnlock = deStrings["keep_two_sensors_action_unlock"]
        val deKeepMessage = deStrings["keep_two_sensors_message"]

        assertEquals("Externes Sensor-Limit (1/1 Platz belegt)", deTitle)
        assertTrue("DE message must contain 'In der Basisversion'", deMessage!!.contains("In der Basisversion"))
        assertTrue("DE message must clarify 1 external sensor", deMessage.contains("1 externer Sensor (BLE/ANT+)"))
        assertTrue(
            "DE message must contain 'unterstütze die Weiterentwicklung'",
            deMessage.contains("unterstütze die Weiterentwicklung")
        )
        assertFalse("DE message must not contain 'Free-Tier'", deMessage.contains("Free-Tier"))
        assertFalse("DE message must not contain 'Pay what you want'", deMessage.contains("Pay what you want"))
        assertEquals("Entwicklung unterstützen", deSwapUnlock)
        assertEquals("1 aktiven externen Sensor auswählen", deKeepTitle)
        assertEquals("Entwicklung unterstützen", deKeepUnlock)
        assertTrue(
            "DE keep message must contain 'In der Basisversion'",
            deKeepMessage!!.contains("In der Basisversion")
        )
        assertTrue(
            "DE keep message must clarify 1 external sensor",
            deKeepMessage.contains("1 externer Sensor (BLE/ANT+)")
        )
        assertFalse("DE keep message must not contain 'Free-Tarif'", deKeepMessage.contains("Free-Tarif"))

        val enStrings = LocalizationTestCache.getStrings("values")
        val enTitle = enStrings["swap_dialog_title"]
        val enMessage = enStrings["swap_dialog_message"]
        val enSwapUnlock = enStrings["swap_dialog_action_unlock"]
        val enKeepTitle = enStrings["keep_two_sensors_title"]
        val enKeepUnlock = enStrings["keep_two_sensors_action_unlock"]
        val enKeepMessage = enStrings["keep_two_sensors_message"]

        assertEquals("External Sensor Limit (1/1 Slot Used)", enTitle)
        assertTrue("EN message must contain 'In the base version'", enMessage!!.contains("In the base version"))
        assertTrue("EN message must clarify 1 external sensor", enMessage.contains("1 external sensor (BLE/ANT+)"))
        assertTrue(
            "EN message must contain 'support the ongoing development'",
            enMessage.contains("support the ongoing development")
        )
        assertFalse("EN message must not contain 'Free tier'", enMessage.contains("Free tier"))
        assertFalse("EN message must not contain 'Pay what you want'", enMessage.contains("Pay what you want"))
        assertEquals("Support Development", enSwapUnlock)
        assertEquals("Keep 1 Active External Sensor", enKeepTitle)
        assertEquals("Support Development", enKeepUnlock)
        assertTrue(
            "EN keep message must contain 'In the base version'",
            enKeepMessage!!.contains("In the base version")
        )
        assertTrue(
            "EN keep message must clarify 1 external sensor",
            enKeepMessage.contains("1 external sensor (BLE/ANT+)")
        )
        assertFalse("EN keep message must not contain 'Free tier'", enKeepMessage.contains("Free tier"))
    }
}
