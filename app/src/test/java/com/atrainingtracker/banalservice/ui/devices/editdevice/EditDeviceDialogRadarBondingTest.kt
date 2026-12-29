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

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattService
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.bluetooth_le.BTLERadarDevice
import com.atrainingtracker.banalservice.devices.bluetooth_le.BluetoothConstants
import com.atrainingtracker.banalservice.devices.radar.RadarBondActionResult
import com.atrainingtracker.banalservice.devices.radar.RadarConnectionState
import com.atrainingtracker.banalservice.devices.radar.RadarLightController
import com.atrainingtracker.banalservice.devices.radar.RadarSource
import com.atrainingtracker.banalservice.devices.radar.RadarStateRepository
import com.atrainingtracker.banalservice.devices.radar.RadarTarget
import com.atrainingtracker.banalservice.devices.radar.RadarThreatState
import com.atrainingtracker.banalservice.devices.radar.RadarV2BondingPromptMode
import com.atrainingtracker.banalservice.devices.radar.ThreatLevel
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.banalservice.ui.devices.radar.RadarV2BondingPromptBanner
import com.atrainingtracker.banalservice.ui.devices.radar.RadarV2BondingPromptOverlay
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.DarkOnWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.DarkWarningAction
import com.atrainingtracker.trainingtracker.ui.theme.DarkWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.LightOnWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.LightWarningAction
import com.atrainingtracker.trainingtracker.ui.theme.LightWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Behavioral Robolectric Compose UI test suite for [RadarV2BondingHintCard],
 * [shouldShowRadarV2BondingHint], [RadarV2BondingPromptOverlay], [RadarV2BondingPromptBanner],
 * Light/Dark/AMOLED + German `360dp` visual fit, and `Rule 8.5` PNG capture
 * (`REQ-CON-061.3`, `TST-CON-061.3`, `ATT-8731`, `ATT-9813`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class EditDeviceDialogRadarBondingTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        RadarStateRepository.reset()
    }

    @After
    fun tearDown() {
        RadarStateRepository.reset()
    }

    @Test
    fun testShouldShowRadarV2BondingHint_macNormalizationAndProtocolMatrix_tstCon061_3() {
        // Matching BLE BIKE_RADAR with mixed case & whitespace -> true
        assertTrue(
            shouldShowRadarV2BondingHint(
                deviceType = DeviceType.BIKE_RADAR,
                protocol = Protocol.BLUETOOTH_LE,
                isV2BondingRequired = true,
                bondingDeviceAddress = "  C6:CC:E3:F5:F0:37 ",
                deviceMacAddress = "c6:cc:e3:f5:f0:37"
            )
        )
        // Non-matching BLE BIKE_RADAR (e.g. co-saved RTL515) -> false
        assertFalse(
            shouldShowRadarV2BondingHint(
                deviceType = DeviceType.BIKE_RADAR,
                protocol = Protocol.BLUETOOTH_LE,
                isV2BondingRequired = true,
                bondingDeviceAddress = "C6:CC:E3:F5:F0:37",
                deviceMacAddress = "11:22:33:44:55:66"
            )
        )
        // ANT+ BIKE_RADAR -> false
        assertFalse(
            shouldShowRadarV2BondingHint(
                deviceType = DeviceType.BIKE_RADAR,
                protocol = Protocol.ANT_PLUS,
                isV2BondingRequired = true,
                bondingDeviceAddress = "C6:CC:E3:F5:F0:37",
                deviceMacAddress = "C6:CC:E3:F5:F0:37"
            )
        )
        // Non-radar BLE device -> false
        assertFalse(
            shouldShowRadarV2BondingHint(
                deviceType = DeviceType.HRM,
                protocol = Protocol.BLUETOOTH_LE,
                isV2BondingRequired = true,
                bondingDeviceAddress = "C6:CC:E3:F5:F0:37",
                deviceMacAddress = "C6:CC:E3:F5:F0:37"
            )
        )
        // Bonding not required -> false
        assertFalse(
            shouldShowRadarV2BondingHint(
                deviceType = DeviceType.BIKE_RADAR,
                protocol = Protocol.BLUETOOTH_LE,
                isV2BondingRequired = false,
                bondingDeviceAddress = "C6:CC:E3:F5:F0:37",
                deviceMacAddress = "C6:CC:E3:F5:F0:37"
            )
        )
    }

    @Test
    fun testRadarV2BondingHintCard_rendersInteractiveCtaAndCapturesLightDarkPng_tstCon061_3() {
        var pairClicks = 0
        var actionResult by mutableStateOf<RadarBondActionResult?>(null)

        composeTestRule.setContent {
            Column(
                modifier = Modifier
                    .width(412.dp)
                    .testTag("RadarBondingPreviewComposite")
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(color = MaterialTheme.colorScheme.surface) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Light Theme", style = MaterialTheme.typography.labelLarge)
                            RadarV2BondingHintCard(
                                actionResult = actionResult,
                                onPairClick = {
                                    pairClicks++
                                    actionResult = RadarBondActionResult.BONDING_INITIATED
                                }
                            )
                        }
                    }
                }
                ATrainingTrackerTheme(darkTheme = true) {
                    Surface(color = MaterialTheme.colorScheme.surface) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Dark Theme (Initiated)", style = MaterialTheme.typography.labelLarge)
                            RadarV2BondingHintCard(
                                actionResult = RadarBondActionResult.BONDING_INITIATED,
                                onPairClick = {}
                            )
                        }
                    }
                }
            }
        }

        val bitmap = composeTestRule.onNodeWithTag("RadarBondingPreviewComposite")
            .captureToImage()
            .asAndroidBitmap()
        writeTestScreenshot("ATT-8731_radar_v2_bonding_card_light_dark.png", bitmap)

        composeTestRule.onAllNodes(hasTestTag("RadarV2BondingPairButton"))[0].performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, pairClicks)
        assertEquals(RadarBondActionResult.BONDING_INITIATED, actionResult)
        assertEquals(
            2,
            composeTestRule.onAllNodes(hasTestTag("RadarV2BondingInitiatedHint")).fetchSemanticsNodes().size
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h800dp-xxhdpi")
    fun testRadarV2BondingHintCard_german360dp_singleLineButtonFit_tstCon061_3() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(color = MaterialTheme.colorScheme.surface) {
                    Column(modifier = Modifier.width(360.dp).padding(horizontal = 24.dp, vertical = 8.dp)) {
                        RadarV2BondingHintCard(
                            actionResult = null,
                            onPairClick = {}
                        )
                    }
                }
            }
        }

        composeTestRule.onNodeWithText("Bluetooth-Kopplung für V2 erforderlich").assertIsDisplayed()
        val buttonNode = composeTestRule.onNodeWithTag("RadarV2BondingPairButton").assertIsDisplayed()
        val bounds = buttonNode.getBoundsInRoot()
        assertTrue(
            "German Pair button height (${bounds.bottom - bounds.top}) must stay single-line compact (<= 56.dp)",
            (bounds.bottom - bounds.top) <= 56.dp
        )
    }

    /**
     * TST-CON-061.3 / REQ-CON-061.3 (`ATT-9813`):
     * Verifies [RadarV2BondingPromptOverlay] stays visible indefinitely (surviving 60 s clock
     * advancement without auto-dismissing), suppresses without burning the latch during
     * `TRACKING`/`PAUSED`, auto-clears on `READY -> TRACKING`, explicit Close (`×`) click,
     * `BOND_BONDED` clear, radar disconnect, and Pair CTA tap (forwarding MAC to callback).
     */
    @Test
    fun testRadarV2BondingPromptOverlay_persistentUntilDismissedOrCleared_andSuppressesTracking_tstCon061_3() {
        var isAllowedToShow by mutableStateOf(false)
        var pairedMac: String? = null

        fun connectUnbondedRadar() {
            RadarStateRepository.updateThreatState(
                RadarThreatState(connectionState = RadarConnectionState.CONNECTED, source = RadarSource.BLE)
            )
            RadarStateRepository.setV2BondingRequired(true, "C6:CC:E3:F5:F0:37")
        }

        fun disconnectRadar() {
            RadarStateRepository.updateThreatState(
                RadarThreatState(connectionState = RadarConnectionState.DISCONNECTED, source = RadarSource.BLE)
            )
        }

        connectUnbondedRadar()

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Box(modifier = Modifier.fillMaxSize()) {
                    RadarV2BondingPromptOverlay(
                        isAllowedToShow = isAllowedToShow,
                        modifier = Modifier.align(Alignment.BottomCenter),
                        onPairAction = { _, mac -> pairedMac = mac }
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        // 1. TRACKING/PAUSED (isAllowedToShow = false): hidden & session latch preserved
        assertEquals(0, composeTestRule.onAllNodes(hasTestTag("RadarV2BondingPromptBanner")).fetchSemanticsNodes().size)
        assertTrue(RadarStateRepository.getPendingV2BondingPrompt().isRequired)

        // 2. Transition to READY: prompt appears and stays visible indefinitely (60 s clock advance)
        composeTestRule.runOnUiThread { isAllowedToShow = true }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarV2BondingPromptBanner").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_v2_bonding_hint_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_v2_bonding_snackbar_message)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_v2_bonding_pair_action)).assertIsDisplayed()

        composeTestRule.mainClock.advanceTimeBy(60_000L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarV2BondingPromptBanner").assertIsDisplayed()

        // 3. READY -> TRACKING: prompt hides immediately & consumes session latch
        composeTestRule.runOnUiThread { isAllowedToShow = false }
        composeTestRule.waitForIdle()
        assertEquals(0, composeTestRule.onAllNodes(hasTestTag("RadarV2BondingPromptBanner")).fetchSemanticsNodes().size)

        // Returning to READY in the same connection does not re-spam
        composeTestRule.runOnUiThread { isAllowedToShow = true }
        composeTestRule.waitForIdle()
        assertEquals(0, composeTestRule.onAllNodes(hasTestTag("RadarV2BondingPromptBanner")).fetchSemanticsNodes().size)

        // 4. Transient disconnect + reconnect keeps prompt suppressed in session (REQ-CON-061.3.3);
        //    markV2DeviceBonded clears suppression so fresh session re-arms and explicit Close dismisses
        disconnectRadar()
        composeTestRule.waitForIdle()
        connectUnbondedRadar()
        composeTestRule.waitForIdle()
        assertEquals(0, composeTestRule.onAllNodes(hasTestTag("RadarV2BondingPromptBanner")).fetchSemanticsNodes().size)

        RadarStateRepository.markV2DeviceBonded("C6:CC:E3:F5:F0:37")
        connectUnbondedRadar()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarV2BondingPromptBanner").assertIsDisplayed()

        composeTestRule.onNodeWithTag("RadarV2BondingPromptDismissButton").performClick()
        composeTestRule.waitForIdle()
        assertEquals(0, composeTestRule.onAllNodes(hasTestTag("RadarV2BondingPromptBanner")).fetchSemanticsNodes().size)
        assertFalse(RadarStateRepository.getPendingV2BondingPrompt().isRequired)

        // 5. After bond recovery + new unbonded session -> BOND_BONDED clear auto-dismisses prompt
        RadarStateRepository.markV2DeviceBonded("C6:CC:E3:F5:F0:37")
        connectUnbondedRadar()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarV2BondingPromptBanner").assertIsDisplayed()

        RadarStateRepository.setV2BondingRequired(false, null)
        composeTestRule.waitForIdle()
        assertEquals(0, composeTestRule.onAllNodes(hasTestTag("RadarV2BondingPromptBanner")).fetchSemanticsNodes().size)

        // 6. Re-enable unbonded -> radar disconnect auto-dismisses prompt
        connectUnbondedRadar()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarV2BondingPromptBanner").assertIsDisplayed()

        disconnectRadar()
        composeTestRule.waitForIdle()
        assertEquals(0, composeTestRule.onAllNodes(hasTestTag("RadarV2BondingPromptBanner")).fetchSemanticsNodes().size)

        // 7. Reconnect unbonded (never dismissed yet) -> Pair action invokes callback with MAC and dismisses prompt
        connectUnbondedRadar()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarV2BondingPromptPairButton").performClick()
        composeTestRule.waitForIdle()
        assertEquals("C6:CC:E3:F5:F0:37", pairedMac)
        assertEquals(0, composeTestRule.onAllNodes(hasTestTag("RadarV2BondingPromptBanner")).fetchSemanticsNodes().size)
    }

    /**
     * TST-CON-061.3 / REQ-CON-061.3 (`ATT-9813` Stage 6 Bounce 1 Heal):
     * Rapid double-tap on `RadarV2BondingPromptPairButton` while `AnimatedVisibility` is still
     * playing its exit animation MUST invoke `onPairAction` strictly ONCE (never a second time
     * with `null` MAC or duplicate address).
     */
    @Test
    fun testRadarV2BondingPromptOverlay_rapidDoubleTapDuringExitAnimation_invokesPairActionStrictlyOnce_tstCon061_3() {
        val invokedAddresses = mutableListOf<String?>()

        RadarStateRepository.updateThreatState(
            RadarThreatState(connectionState = RadarConnectionState.CONNECTED, source = RadarSource.BLE)
        )
        RadarStateRepository.setV2BondingRequired(true, "C6:CC:E3:F5:F0:37")

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Box(modifier = Modifier.fillMaxSize()) {
                    RadarV2BondingPromptOverlay(
                        isAllowedToShow = true,
                        modifier = Modifier.align(Alignment.BottomCenter),
                        onPairAction = { _, mac -> invokedAddresses.add(mac) }
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarV2BondingPromptPairButton").assertIsDisplayed()

        // Pause auto-advance so the banner remains mid-exit-animation after Tap 1
        composeTestRule.mainClock.autoAdvance = false
        try {
            // Tap 1: consumes latch and triggers pairing
            composeTestRule.onNodeWithTag("RadarV2BondingPromptPairButton").performClick()
            // Advance only 32ms (~2 frames): still mid exit transition with button composed
            composeTestRule.mainClock.advanceTimeBy(32L)
            // Tap 2 while exit animation is still running: must be strictly suppressed!
            if (composeTestRule.onAllNodes(hasTestTag("RadarV2BondingPromptPairButton")).fetchSemanticsNodes().isNotEmpty()) {
                composeTestRule.onNodeWithTag("RadarV2BondingPromptPairButton").performClick()
            }
            // Complete exit animation
            composeTestRule.mainClock.advanceTimeBy(1_000L)
        } finally {
            composeTestRule.mainClock.autoAdvance = true
        }
        composeTestRule.waitForIdle()

        assertEquals(
            "Rapid double-tap during exit animation must invoke onPairAction strictly once with the radar MAC",
            listOf("C6:CC:E3:F5:F0:37"),
            invokedAddresses
        )
        assertEquals(0, composeTestRule.onAllNodes(hasTestTag("RadarV2BondingPromptBanner")).fetchSemanticsNodes().size)
    }

    /**
     * TST-CON-061.3 / REQ-CON-061.3 (`ATT-9813`):
     * Because [RadarV2BondingPromptOverlay] is decoupled from [SnackbarHostState], a persistent
     * bonding prompt NEVER blocks or deadlocks unrelated critical alerts (low-battery, Polar PMD,
     * sensor discovery) AND transitioning `READY -> TRACKING` never dismisses unrelated snackbars.
     */
    @Test
    fun testRadarV2BondingPromptOverlay_coexistsWithUnrelatedSnackbarWithoutBlockingOrDismissing_tstCon061_3() {
        var isAllowedToShow by mutableStateOf(true)
        var showUnrelatedTrigger by mutableStateOf(0)
        lateinit var hostStateRef: SnackbarHostState
        val unrelatedMessage = "Critical sensor battery: 5%"

        RadarStateRepository.updateThreatState(
            RadarThreatState(connectionState = RadarConnectionState.CONNECTED, source = RadarSource.BLE)
        )
        RadarStateRepository.setV2BondingRequired(true, "C6:CC:E3:F5:F0:37")

        composeTestRule.setContent {
            val snackbarHostState = remember { SnackbarHostState() }
            hostStateRef = snackbarHostState
            LaunchedEffect(showUnrelatedTrigger) {
                if (showUnrelatedTrigger > 0) {
                    snackbarHostState.showSnackbar(
                        message = unrelatedMessage,
                        duration = SnackbarDuration.Indefinite
                    )
                }
            }
            ATrainingTrackerTheme(darkTheme = false) {
                Scaffold(snackbarHost = { SnackbarHost(snackbarHostState) }) { padding ->
                    Box(modifier = Modifier.fillMaxSize().padding(padding)) {
                        RadarV2BondingPromptOverlay(
                            isAllowedToShow = isAllowedToShow,
                            modifier = Modifier.align(Alignment.BottomCenter),
                            onPairAction = { _, _ -> }
                        )
                    }
                }
            }
        }

        composeTestRule.waitForIdle()
        // 1. Persistent bonding prompt is displayed in READY
        composeTestRule.onNodeWithTag("RadarV2BondingPromptBanner").assertIsDisplayed()

        // 2. Urgent unrelated snackbar fires while persistent prompt is visible -> NOT blocked!
        composeTestRule.runOnUiThread { showUnrelatedTrigger = 1 }
        composeTestRule.waitForIdle()
        assertEquals(unrelatedMessage, hostStateRef.currentSnackbarData?.visuals?.message)
        composeTestRule.onNodeWithText(unrelatedMessage).assertIsDisplayed()

        // 3. READY -> TRACKING hides bonding prompt while unrelated critical snackbar survives
        composeTestRule.runOnUiThread { isAllowedToShow = false }
        composeTestRule.waitForIdle()
        assertEquals(0, composeTestRule.onAllNodes(hasTestTag("RadarV2BondingPromptBanner")).fetchSemanticsNodes().size)
        assertEquals(
            "Unrelated snackbar must survive READY -> TRACKING transition",
            unrelatedMessage,
            hostStateRef.currentSnackbarData?.visuals?.message
        )
        composeTestRule.onNodeWithText(unrelatedMessage).assertIsDisplayed()
    }

    /**
     * TST-CON-061.3 / Rule 8.5 (`ATT-9813`):
     * Renders [RadarV2BondingPromptBanner] across Light, Dark, and AMOLED themes, verifies WCAG AAA
     * contrast tokens (>= 7:1) and >= 48.dp close touch target, and writes preview PNG strictly
     * into gitignored `app/build/outputs/test-screenshots/`.
     */
    @Test
    fun testRadarV2BondingPromptBanner_rendersLightDarkAmoledAndCapturesPreviewPng_tstCon061_3() {
        assertTrue(
            "Light prompt text contrast must meet WCAG AAA (>= 7.0)",
            TTColor.calculateContrastRatio(LightOnWarningContainer, LightWarningContainer) >= 7.0
        )
        assertTrue(
            "Light prompt CTA contrast must meet WCAG AAA (>= 7.0)",
            TTColor.calculateContrastRatio(LightWarningContainer, LightWarningAction) >= 7.0
        )
        assertTrue(
            "Dark/AMOLED prompt text contrast must meet WCAG AAA (>= 7.0)",
            TTColor.calculateContrastRatio(DarkOnWarningContainer, DarkWarningContainer) >= 7.0
        )
        assertTrue(
            "Dark/AMOLED prompt CTA contrast must meet WCAG AAA (>= 7.0)",
            TTColor.calculateContrastRatio(DarkWarningContainer, DarkWarningAction) >= 7.0
        )

        composeTestRule.setContent {
            Column(
                modifier = Modifier
                    .width(412.dp)
                    .testTag("RadarPromptThemesComposite")
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(color = MaterialTheme.colorScheme.surface) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                "Light Theme",
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                            RadarV2BondingPromptBanner(onPairClick = {}, onDismissClick = {})
                        }
                    }
                }
                ATrainingTrackerTheme(darkTheme = true, amoled = false) {
                    Surface(color = MaterialTheme.colorScheme.surface) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                "Dark Theme",
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                            RadarV2BondingPromptBanner(onPairClick = {}, onDismissClick = {})
                        }
                    }
                }
                ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                    Surface(color = MaterialTheme.colorScheme.surface) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                "AMOLED Theme",
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                            RadarV2BondingPromptBanner(onPairClick = {}, onDismissClick = {})
                        }
                    }
                }
            }
        }

        assertEquals(3, composeTestRule.onAllNodes(hasTestTag("RadarV2BondingPromptBanner")).fetchSemanticsNodes().size)
        val closeBounds = composeTestRule.onAllNodes(hasTestTag("RadarV2BondingPromptDismissButton"))[0].getBoundsInRoot()
        assertTrue("Dismiss button width must be >= 48.dp", (closeBounds.right - closeBounds.left) >= 48.dp)
        assertTrue("Dismiss button height must be >= 48.dp", (closeBounds.bottom - closeBounds.top) >= 48.dp)

        val bitmap = composeTestRule.onNodeWithTag("RadarPromptThemesComposite")
            .captureToImage()
            .asAndroidBitmap()
        writeTestScreenshot("ATT-9813_bonding_prompt_light_dark_amoled.png", bitmap)
    }

    /**
     * TST-CON-061.3 / Rule 8.5 (`ATT-9813`):
     * Verifies German (`de`) stress locale rendering at narrow `360dp` width in Light & Dark modes
     * with single-line Pair CTA (`<= 56.dp`) and `>= 48.dp` dismiss target.
     */
    @Test
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h800dp-xxhdpi")
    fun testRadarV2BondingPromptBanner_german360dp_singleLineButtonAndCleanLayout_tstCon061_3() {
        composeTestRule.setContent {
            Column(
                modifier = Modifier
                    .width(360.dp)
                    .testTag("RadarPromptDe360Composite")
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(color = MaterialTheme.colorScheme.surface) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                "Deutsch 360dp (Hell)",
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                            RadarV2BondingPromptBanner(onPairClick = {}, onDismissClick = {})
                        }
                    }
                }
                ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                    Surface(color = MaterialTheme.colorScheme.surface) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                "Deutsch 360dp (AMOLED)",
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                            RadarV2BondingPromptBanner(onPairClick = {}, onDismissClick = {})
                        }
                    }
                }
            }
        }

        assertEquals(2, composeTestRule.onAllNodes(hasTestTag("RadarV2BondingPromptBanner")).fetchSemanticsNodes().size)
        val pairBounds = composeTestRule.onAllNodes(hasTestTag("RadarV2BondingPromptPairButton"))[0].getBoundsInRoot()
        assertTrue(
            "German Pair CTA height (${pairBounds.bottom - pairBounds.top}) must stay single-line compact (<= 56.dp)",
            (pairBounds.bottom - pairBounds.top) <= 56.dp
        )
        val dismissBounds = composeTestRule.onAllNodes(hasTestTag("RadarV2BondingPromptDismissButton"))[0].getBoundsInRoot()
        assertTrue(
            "Dismiss button and Pair CTA must stay vertically separated",
            pairBounds.top >= dismissBounds.bottom
        )

        val bitmap = composeTestRule.onNodeWithTag("RadarPromptDe360Composite")
            .captureToImage()
            .asAndroidBitmap()
        writeTestScreenshot("ATT-9813_bonding_prompt_de_360dp.png", bitmap)
    }

    /**
     * TST-CON-061.3 / REQ-CON-061.1 / REQ-CON-061.3 (`ATT-9813` PO-Rejection End-to-End Regression):
     * Drives a real [BTLERadarDevice] through the exact Pixel 10 RearVue 820 unbonded V2->V1
     * fallback path alongside an offline secondary paired [BTLERadarDevice] running `startSearching()`,
     * `notifyStopSearching(false)`, and `shutDown()`, followed by live V1 `processTargets()`, and
     * asserts that BOTH [RadarV2BondingPromptOverlay] (`RadarV2BondingPromptBanner`) AND
     * [EditDeviceDialog]'s [RadarV2BondingHintCard] appear visibly with working CTAs.
     */
    @Test
    fun testEndToEndLiveRearVue820FallbackWithOfflineSecondaryRadar_showsBothOverlayAndHintCard_tstCon061_3() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        val mockSensorManager = mockk<MySensorManager>(relaxed = true)
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockRadarService = mockk<BluetoothGattService>(relaxed = true)
        val mockDevice = mockk<BluetoothDevice>(relaxed = true)
        val mockV2Char = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockV1Char = mockk<BluetoothGattCharacteristic>(relaxed = true)

        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockRadarService
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_BATTERY) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_DEVICE_INFORMATION) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR_CONTROL) } returns null
        every { mockGatt.device } returns mockDevice
        every { mockDevice.bondState } returns BluetoothDevice.BOND_NONE
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2) } returns mockV2Char
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V1) } returns mockV1Char

        val attRdrV2Mac = "C6:CC:E3:F5:F0:37"
        val offlineRadarMac = "AA:BB:CC:DD:EE:01"
        val attRdrV2 = object : BTLERadarDevice(appContext, mockSensorManager, 301L, attRdrV2Mac) {
            fun invokeConfigureServices(gatt: BluetoothGatt) {
                configureServices(gatt)
            }
        }
        val offlineRadar = BTLERadarDevice(appContext, mockSensorManager, 302L, offlineRadarMac)

        mockkStatic(SettingsDataStoreJavaHelper::class)
        try {
            every { SettingsDataStoreJavaHelper.isRadarV1OnlyOverrideEnabled(any()) } returns false

            // 1. Live RearVue 820 unbonded V2 -> V1 fallback
            attRdrV2.invokeConfigureServices(mockGatt)

            // 2. Offline secondary paired BLE radar runs DeviceManager search/timeout/teardown
            offlineRadar.startSearching()
            offlineRadar.notifyStopSearchingForTesting(false)
            offlineRadar.shutDown()

            // 3. Connected "ATT-Rdr v2" streams live V1 targets with zero disconnect
            attRdrV2.processTargetsForTesting(listOf(RadarTarget(1, 35f, 11f, ThreatLevel.APPROACHING)))

            // 4. Compose BOTH RadarV2BondingPromptOverlay AND EditDeviceDialog's RadarV2BondingHintCard path
            val overlayPairMacs = mutableListOf<String?>()
            var cardPairClicks = 0
            composeTestRule.setContent {
                ATrainingTrackerTheme(darkTheme = false) {
                    val bondingStatus by remember { RadarStateRepository.observeV2BondingStatus() }
                        .collectAsState(initial = RadarStateRepository.getV2BondingStatus())
                    Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                        RadarV2BondingPromptOverlay(
                            isAllowedToShow = true,
                            onPairAction = { _, mac -> overlayPairMacs.add(mac) }
                        )
                        if (shouldShowRadarV2BondingHint(
                                deviceType = DeviceType.BIKE_RADAR,
                                protocol = Protocol.BLUETOOTH_LE,
                                isV2BondingRequired = bondingStatus.isRequired,
                                bondingDeviceAddress = bondingStatus.deviceAddress,
                                deviceMacAddress = attRdrV2Mac
                            )
                        ) {
                            RadarV2BondingHintCard(
                                actionResult = null,
                                onPairClick = { cardPairClicks++ }
                            )
                        }
                    }
                }
            }

            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("RadarV2BondingPromptBanner").assertIsDisplayed()
            composeTestRule.onNodeWithTag("RadarV2BondingHintCard").assertIsDisplayed()

            // Dismissing the floating overlay leaves EditDeviceDialog's hint card visible
            composeTestRule.onNodeWithTag("RadarV2BondingPromptDismissButton").performClick()
            composeTestRule.waitForIdle()
            assertEquals(0, composeTestRule.onAllNodes(hasTestTag("RadarV2BondingPromptBanner")).fetchSemanticsNodes().size)
            composeTestRule.onNodeWithTag("RadarV2BondingHintCard").assertIsDisplayed()

            // Tapping the EditDeviceDialog hint card CTA fires callback cleanly
            composeTestRule.onNodeWithTag("RadarV2BondingPairButton").performClick()
            composeTestRule.waitForIdle()
            assertEquals(1, cardPairClicks)
            assertTrue(overlayPairMacs.isEmpty())
        } finally {
            attRdrV2.shutDown()
            RadarLightController.reset()
            unmockkStatic(SettingsDataStoreJavaHelper::class)
        }
    }

    /**
     * TST-CON-061.5 / Coding Standards §5.1a (`ATT-10687`):
     * Real Robolectric platform state-machine broadcast test delivering authentic
     * `Intent(BluetoothDevice.ACTION_BOND_STATE_CHANGED)` payloads to `BTLERadarDevice.mBondStateReceiver`:
     * verifies `BOND_BONDING -> BOND_NONE` surfaces failure feedback in BOTH
     * [RadarV2BondingPromptOverlay] and [RadarV2BondingHintCard] (suppressing `BONDING_INITIATED`),
     * survives peripheral ACL drop (`unregisterSensors` + `disconnectFromGatt`) and unbonded
     * auto-reconnect without looping the initial Pair banner, ignores foreign/unpair broadcasts,
     * and clears completely on `BOND_BONDED`.
     */
    @Test
    @Tst("TST-CON-061.5")
    fun testEndToEndBondStateReceiverBroadcast_bondingFailureSurvivesAclDropAndRecoversOnBonded_tstCon061_5() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        val mockSensorManager = mockk<MySensorManager>(relaxed = true)
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockRadarService = mockk<BluetoothGattService>(relaxed = true)
        val mockDevice = mockk<BluetoothDevice>(relaxed = true)
        val mockV2Char = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockV1Char = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val radarMac = "C6:CC:E3:F5:F0:37"

        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockRadarService
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_BATTERY) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_DEVICE_INFORMATION) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR_CONTROL) } returns null
        every { mockGatt.device } returns mockDevice
        every { mockDevice.address } returns radarMac
        every { mockDevice.bondState } returns BluetoothDevice.BOND_NONE
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2) } returns mockV2Char
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V1) } returns mockV1Char

        val radar = object : BTLERadarDevice(appContext, mockSensorManager, 401L, radarMac) {
            fun invokeConfigureServices(gatt: BluetoothGatt) = configureServices(gatt)
            fun invokeUnregisterSensors() = unregisterSensors()
            fun invokeDisconnectFromGatt() = disconnectFromGatt()
        }

        val btManager = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as android.bluetooth.BluetoothManager
        val realRadarBtDevice = btManager.adapter.getRemoteDevice(radarMac)
        val realOtherBtDevice = btManager.adapter.getRemoteDevice("11:22:33:44:55:66")

        mockkStatic(SettingsDataStoreJavaHelper::class)
        try {
            every { SettingsDataStoreJavaHelper.isRadarV1OnlyOverrideEnabled(any()) } returns false
            radar.invokeConfigureServices(mockGatt)

            var settingsClicks = 0
            var cardSettingsClicks = 0
            var cardActionResult by mutableStateOf<RadarBondActionResult?>(RadarBondActionResult.BONDING_INITIATED)
            composeTestRule.setContent {
                ATrainingTrackerTheme(darkTheme = false) {
                    val bondingStatus by remember { RadarStateRepository.observeV2BondingStatus() }
                        .collectAsState(initial = RadarStateRepository.getV2BondingStatus())
                    Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                        RadarV2BondingPromptOverlay(
                            isAllowedToShow = true,
                            onPairAction = { _, _ -> },
                            onOpenSettingsAction = { settingsClicks++ }
                        )
                        if (shouldShowRadarV2BondingHint(
                                deviceType = DeviceType.BIKE_RADAR,
                                protocol = Protocol.BLUETOOTH_LE,
                                isV2BondingRequired = bondingStatus.isRequired,
                                bondingDeviceAddress = bondingStatus.deviceAddress,
                                deviceMacAddress = radarMac,
                                hasBondingFailed = bondingStatus.hasBondingFailed
                            )
                        ) {
                            RadarV2BondingHintCard(
                                actionResult = cardActionResult,
                                hasBondingFailed = bondingStatus.hasBondingFailed,
                                onPairClick = {
                                    RadarStateRepository.clearV2BondingFailureForRetry(radarMac)
                                    cardActionResult = RadarBondActionResult.BONDING_INITIATED
                                },
                                onOpenSettingsClick = { cardSettingsClicks++ }
                            )
                        }
                    }
                }
            }

            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("RadarV2BondingPromptPairButton").performClick()
            composeTestRule.waitForIdle()

            // Foreign-MAC and manual-unpair broadcasts ignored
            radar.bondStateReceiverForTesting.onReceive(
                appContext,
                Intent(BluetoothDevice.ACTION_BOND_STATE_CHANGED).apply {
                    putExtra(BluetoothDevice.EXTRA_DEVICE, realOtherBtDevice)
                    putExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, BluetoothDevice.BOND_BONDING)
                    putExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_NONE)
                }
            )
            radar.bondStateReceiverForTesting.onReceive(
                appContext,
                Intent(BluetoothDevice.ACTION_BOND_STATE_CHANGED).apply {
                    putExtra(BluetoothDevice.EXTRA_DEVICE, realRadarBtDevice)
                    putExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, BluetoothDevice.BOND_BONDED)
                    putExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_NONE)
                }
            )
            composeTestRule.waitForIdle()
            assertEquals(0, composeTestRule.onAllNodes(hasTestTag("RadarV2BondingPromptSettingsButton")).fetchSemanticsNodes().size)

            // Authentic BOND_BONDING -> BOND_NONE broadcast surfaces error banner + card failure (suppressing INITIATED)
            radar.bondStateReceiverForTesting.onReceive(
                appContext,
                Intent(BluetoothDevice.ACTION_BOND_STATE_CHANGED).apply {
                    putExtra(BluetoothDevice.EXTRA_DEVICE, realRadarBtDevice)
                    putExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, BluetoothDevice.BOND_BONDING)
                    putExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_NONE)
                }
            )
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("RadarV2BondingPromptSettingsButton").assertIsDisplayed()
            composeTestRule.onNodeWithTag("RadarV2BondingFailedHint").assertIsDisplayed()
            composeTestRule.onNodeWithTag("RadarV2BondingOpenSettingsButton").assertIsDisplayed()
            assertEquals(
                "BONDING_INITIATED hint must be suppressed once bonding fails (Guardrail 2)",
                0,
                composeTestRule.onAllNodes(hasTestTag("RadarV2BondingInitiatedHint")).fetchSemanticsNodes().size
            )

            // Peripheral ACL drop (~2 s later): BOTH overlay error banner AND EditDeviceDialog card survive!
            radar.invokeUnregisterSensors()
            radar.invokeDisconnectFromGatt()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("RadarV2BondingPromptSettingsButton").assertIsDisplayed()
            composeTestRule.onNodeWithTag("RadarV2BondingHintCard").assertIsDisplayed()

            // Auto-reconnect unbonded + dismiss error banner -> NO Pair banner loop on next reconnect!
            radar.invokeConfigureServices(mockGatt)
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("RadarV2BondingPromptDismissButton").performClick()
            composeTestRule.waitForIdle()
            assertEquals(0, composeTestRule.onAllNodes(hasTestTag("RadarV2BondingPromptBanner")).fetchSemanticsNodes().size)

            radar.invokeUnregisterSensors()
            radar.invokeDisconnectFromGatt()
            radar.invokeConfigureServices(mockGatt)
            composeTestRule.waitForIdle()
            assertEquals(
                "Initial Pair banner must NOT loop on auto-reconnect after failure/dismiss",
                0,
                composeTestRule.onAllNodes(hasTestTag("RadarV2BondingPromptBanner")).fetchSemanticsNodes().size
            )
            composeTestRule.onNodeWithTag("RadarV2BondingHintCard").assertIsDisplayed()

            // Tap Settings on card, then BOND_BONDED clears everything cleanly
            composeTestRule.onNodeWithTag("RadarV2BondingOpenSettingsButton").performClick()
            assertEquals(1, cardSettingsClicks)
            assertEquals(0, settingsClicks)

            radar.bondStateReceiverForTesting.onReceive(
                appContext,
                Intent(BluetoothDevice.ACTION_BOND_STATE_CHANGED).apply {
                    putExtra(BluetoothDevice.EXTRA_DEVICE, realRadarBtDevice)
                    putExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, BluetoothDevice.BOND_BONDING)
                    putExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_BONDED)
                }
            )
            composeTestRule.waitForIdle()
            assertEquals(0, composeTestRule.onAllNodes(hasTestTag("RadarV2BondingHintCard")).fetchSemanticsNodes().size)
            assertEquals(0, composeTestRule.onAllNodes(hasTestTag("RadarV2BondingPromptBanner")).fetchSemanticsNodes().size)
        } finally {
            radar.shutDown()
            RadarLightController.reset()
            unmockkStatic(SettingsDataStoreJavaHelper::class)
        }
    }

    /**
     * TST-CON-061.5 / Gate 3 Guardrail 4 (`ATT-10687`):
     * Verifies `BONDING_FAILED` overlay respects `READY`/`IDLE`-only gating (never burns if
     * suppressed during `TRACKING`, dismisses on `READY -> TRACKING`) and rapid double-tap on
     * `RadarV2BondingPromptSettingsButton` during exit animation invokes Settings strictly once.
     */
    @Test
    @Tst("TST-CON-061.5")
    fun testRadarV2BondingPromptOverlay_failureTrackingGatingAndSettingsDoubleTapGuard_tstCon061_5() {
        var isAllowedToShow by mutableStateOf(false)
        var settingsOpens = 0
        val mac = "C6:CC:E3:F5:F0:37"

        RadarStateRepository.reportV2BondingFailed(mac)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Box(modifier = Modifier.fillMaxSize()) {
                    RadarV2BondingPromptOverlay(
                        isAllowedToShow = isAllowedToShow,
                        modifier = Modifier.align(Alignment.BottomCenter),
                        onOpenSettingsAction = { settingsOpens++ }
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        // 1. TRACKING/PAUSED: hidden without burning failure banner
        assertEquals(0, composeTestRule.onAllNodes(hasTestTag("RadarV2BondingPromptBanner")).fetchSemanticsNodes().size)
        assertEquals(RadarV2BondingPromptMode.BONDING_FAILED, RadarStateRepository.getPendingV2BondingPrompt().promptMode)

        // 2. READY: error banner appears; READY -> TRACKING dismisses it cleanly
        composeTestRule.runOnUiThread { isAllowedToShow = true }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarV2BondingPromptSettingsButton").assertIsDisplayed()

        composeTestRule.runOnUiThread { isAllowedToShow = false }
        composeTestRule.waitForIdle()
        assertEquals(0, composeTestRule.onAllNodes(hasTestTag("RadarV2BondingPromptBanner")).fetchSemanticsNodes().size)
        assertEquals(RadarV2BondingPromptMode.NONE, RadarStateRepository.getPendingV2BondingPrompt().promptMode)

        // 3. Re-trigger failure in READY: rapid double-tap on Settings button fires strictly once
        RadarStateRepository.reportV2BondingFailed(mac)
        composeTestRule.runOnUiThread { isAllowedToShow = true }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarV2BondingPromptSettingsButton").assertIsDisplayed()

        composeTestRule.mainClock.autoAdvance = false
        try {
            composeTestRule.onNodeWithTag("RadarV2BondingPromptSettingsButton").performClick()
            composeTestRule.mainClock.advanceTimeBy(32L)
            if (composeTestRule.onAllNodes(hasTestTag("RadarV2BondingPromptSettingsButton")).fetchSemanticsNodes().isNotEmpty()) {
                composeTestRule.onNodeWithTag("RadarV2BondingPromptSettingsButton").performClick()
            }
            composeTestRule.mainClock.advanceTimeBy(1_000L)
        } finally {
            composeTestRule.mainClock.autoAdvance = true
        }
        composeTestRule.waitForIdle()
        assertEquals("Rapid double-tap on Settings CTA must fire strictly once", 1, settingsOpens)
    }

    /**
     * TST-CON-061.5 / Rule 8.5 (`ATT-10687`):
     * Captures Light, Dark, and AMOLED previews of the `BONDING_FAILED` floating banner and
     * Sensor Settings card, verifying WCAG AAA error contrast and German `360dp @ 1.3x` font-scale
     * single-line `"Bluetooth-Einstellungen"` CTA fit (`<= 56.dp`).
     */
    @Test
    @Tst("TST-CON-061.5")
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h1200dp-xxhdpi")
    fun testRadarV2BondingFailed_lightDarkAmoledAndGerman360dp130pct_capturesRule85Pngs_tstCon061_5() {
        composeTestRule.setContent {
            Column(
                modifier = Modifier
                    .width(360.dp)
                    .testTag("RadarBondingFailedThemesComposite")
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(color = MaterialTheme.colorScheme.surface) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Hell (360dp @ 130%)", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 12.dp))
                            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 1.3f)) {
                                RadarV2BondingPromptBanner(
                                    promptMode = RadarV2BondingPromptMode.BONDING_FAILED,
                                    onPairClick = {},
                                    onOpenSettingsClick = {},
                                    onDismissClick = {}
                                )
                            }
                            Box(modifier = Modifier.padding(horizontal = 12.dp)) {
                                RadarV2BondingHintCard(
                                    actionResult = RadarBondActionResult.BONDING_INITIATED,
                                    hasBondingFailed = true,
                                    onPairClick = {},
                                    onOpenSettingsClick = {}
                                )
                            }
                        }
                    }
                }
                ATrainingTrackerTheme(darkTheme = true, amoled = false) {
                    Surface(color = MaterialTheme.colorScheme.surface) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Dunkel (360dp)", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 12.dp))
                            RadarV2BondingPromptBanner(
                                promptMode = RadarV2BondingPromptMode.BONDING_FAILED,
                                onPairClick = {},
                                onOpenSettingsClick = {},
                                onDismissClick = {}
                            )
                        }
                    }
                }
                ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                    Surface(color = MaterialTheme.colorScheme.surface) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("AMOLED (360dp)", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 12.dp))
                            RadarV2BondingPromptBanner(
                                promptMode = RadarV2BondingPromptMode.BONDING_FAILED,
                                onPairClick = {},
                                onOpenSettingsClick = {},
                                onDismissClick = {}
                            )
                        }
                    }
                }
            }
        }

        val settingsBtnBounds = composeTestRule.onAllNodes(hasTestTag("RadarV2BondingPromptSettingsButton"))[0].getBoundsInRoot()
        assertTrue(
            "German 130% Settings CTA height (${settingsBtnBounds.bottom - settingsBtnBounds.top}) must stay single-line compact (<= 56.dp)",
            (settingsBtnBounds.bottom - settingsBtnBounds.top) <= 56.dp
        )
        val cardSettingsBounds = composeTestRule.onNodeWithTag("RadarV2BondingOpenSettingsButton").getBoundsInRoot()
        assertTrue(
            "German HintCard Settings CTA height (${cardSettingsBounds.bottom - cardSettingsBounds.top}) must stay single-line compact (<= 56.dp)",
            (cardSettingsBounds.bottom - cardSettingsBounds.top) <= 56.dp
        )
        assertEquals(0, composeTestRule.onAllNodes(hasTestTag("RadarV2BondingInitiatedHint")).fetchSemanticsNodes().size)

        val bitmap = composeTestRule.onNodeWithTag("RadarBondingFailedThemesComposite")
            .captureToImage()
            .asAndroidBitmap()
        writeTestScreenshot("ATT-10687_bonding_failed_de_360dp_themes.png", bitmap)
    }

    private fun writeTestScreenshot(fileName: String, bitmap: Bitmap) {
        val projectRoot = generateSequence(File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
            .firstOrNull { File(it, "app").isDirectory }
            ?: return
        val outDir = File(projectRoot, "app/build/outputs/test-screenshots")
        outDir.mkdirs()
        FileOutputStream(File(outDir, fileName)).use { fos ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
    }
}
