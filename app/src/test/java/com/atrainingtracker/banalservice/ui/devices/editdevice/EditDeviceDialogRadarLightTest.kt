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

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.devices.radar.RadarLightMode
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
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
 * Robolectric Compose UI test suite for offline [RadarLightControlSectionContent], visibility guards,
 * StVZO vs Multi-Mode rendering, Light/Dark previews, and Rule 8.5 PNG verification
 * (`REQ-CON-048.1`..`REQ-CON-048.4`, `TST-CON-048.1`, `TST-CON-048.3`, `ATT-8450`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class EditDeviceDialogRadarLightTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun testVisibilityPredicate_offlineRearVueShown_rvr315AndConnectedUnsupportedHidden() {
        assertTrue(isKnownRadarWithoutLight("RVR315"))
        assertTrue(isKnownRadarWithoutLight("Garmin RVR 315"))
        assertFalse(isKnownRadarWithoutLight("RearVue8"))
        assertFalse(isKnownRadarWithoutLight("RTL515"))
        assertFalse(isKnownRadarWithoutLight(null))

        // Offline controllable / ambiguous radar models must be visible
        assertTrue(
            shouldShowRadarLightControlSection(
                isConnected = false,
                isLightControlAvailable = false,
                deviceName = "RearVue8"
            )
        )
        // Offline explicit radar-only RVR315 must be hidden
        assertFalse(
            shouldShowRadarLightControlSection(
                isConnected = false,
                isLightControlAvailable = false,
                deviceName = "Garmin RVR315"
            )
        )
        // Live connected without light capability must be hidden
        assertFalse(
            shouldShowRadarLightControlSection(
                isConnected = true,
                isLightControlAvailable = false,
                deviceName = "RearVue8"
            )
        )
        assertTrue(
            shouldShowRadarLightControlSection(
                isConnected = true,
                isLightControlAvailable = true,
                deviceName = "RearVue8"
            )
        )
    }

    @Test
    fun testOfflineMultiMode_displaysAscendingModesAndHint_withoutStvzoNotice() {
        var autoClicked = false
        var selectedMode: RadarLightMode? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                RadarLightControlSectionContent(
                    isOffline = true,
                    isAutoMode = false,
                    effectiveMode = RadarLightMode.SOLID,
                    isStvzo = false,
                    onSelectAuto = { autoClicked = true },
                    onSelectMode = { selectedMode = it }
                )
            }
        }

        composeTestRule.onNodeWithTag("RadarLightControlSection").assertIsDisplayed()
        composeTestRule.onNodeWithTag("RadarLightOfflineHint").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_light_offline_hint)).assertIsDisplayed()
        composeTestRule.onNodeWithTag("RadarLightStvzoNotice").assertDoesNotExist()

        val expectedTags = listOf(
            "RadarLightMode_AUTO",
            "RadarLightMode_OFF",
            "RadarLightMode_PELOTON",
            "RadarLightMode_SOLID",
            "RadarLightMode_NIGHT_FLASH",
            "RadarLightMode_DAY_FLASH"
        )
        expectedTags.forEach { tag ->
            composeTestRule.onNodeWithTag(tag).assertIsDisplayed()
        }

        // Verify SOLID is highlighted (never OFF) when effectiveMode == SOLID
        composeTestRule.onNodeWithTag("RadarLightMode_SOLID").assertIsSelected()
        composeTestRule.onNodeWithTag("RadarLightMode_OFF").assertIsNotSelected()
        composeTestRule.onNodeWithTag("RadarLightMode_AUTO").assertIsNotSelected()

        // Verify row-major 2-column order: [OFF, AUTO], [PELOTON, SOLID], [NIGHT_FLASH, DAY_FLASH]
        val bAuto = composeTestRule.onNodeWithTag("RadarLightMode_AUTO").getBoundsInRoot()
        val bOff = composeTestRule.onNodeWithTag("RadarLightMode_OFF").getBoundsInRoot()
        val bPeloton = composeTestRule.onNodeWithTag("RadarLightMode_PELOTON").getBoundsInRoot()
        val bSolid = composeTestRule.onNodeWithTag("RadarLightMode_SOLID").getBoundsInRoot()
        val bNight = composeTestRule.onNodeWithTag("RadarLightMode_NIGHT_FLASH").getBoundsInRoot()
        val bDay = composeTestRule.onNodeWithTag("RadarLightMode_DAY_FLASH").getBoundsInRoot()

        assertEquals("OFF and AUTO must share row 1 top", bOff.top, bAuto.top)
        assertTrue("OFF must be left of AUTO on row 1", bOff.left < bAuto.left)
        assertEquals("PELOTON and SOLID must share row 2 top", bPeloton.top, bSolid.top)
        assertTrue("PELOTON must be below OFF and left of SOLID on row 2", bPeloton.top > bOff.top && bPeloton.left < bSolid.left)
        assertEquals("NIGHT_FLASH and DAY_FLASH must share row 3 top", bNight.top, bDay.top)
        assertTrue("NIGHT_FLASH must be below PELOTON and left of DAY_FLASH on row 3", bNight.top > bPeloton.top && bNight.left < bDay.left)

        composeTestRule.onNodeWithTag("RadarLightMode_DAY_FLASH").performClick()
        assertEquals(RadarLightMode.DAY_FLASH, selectedMode)

        composeTestRule.onNodeWithTag("RadarLightMode_AUTO").performClick()
        assertTrue(autoClicked)
    }

    @Test
    fun testOfflineVsOnlineAutoMode_controlsActiveModeSubtitleAndOfflineHint() {
        var isOfflineState by mutableStateOf(true)
        val activeFormatSolid = context.getString(
            R.string.radar_light_active_mode_format,
            context.getString(RadarLightMode.SOLID.titleResId)
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                RadarLightControlSectionContent(
                    isOffline = isOfflineState,
                    isAutoMode = true,
                    effectiveMode = RadarLightMode.SOLID,
                    isStvzo = false,
                    onSelectAuto = {},
                    onSelectMode = {}
                )
            }
        }

        // Offline: hint visible, active-mode subtitle suppressed (effectiveMode == preferredMode, not live)
        composeTestRule.onNodeWithTag("RadarLightOfflineHint").assertIsDisplayed()
        composeTestRule.onNodeWithText(activeFormatSolid).assertDoesNotExist()
        composeTestRule.onNodeWithTag("RadarLightMode_AUTO").assertIsSelected()

        // Online: hint hidden, live active-mode subtitle displayed
        composeTestRule.runOnUiThread { isOfflineState = false }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("RadarLightOfflineHint").assertDoesNotExist()
        composeTestRule.onNodeWithText(activeFormatSolid).assertIsDisplayed()
        composeTestRule.onNodeWithTag("RadarLightMode_AUTO").assertIsSelected()
    }

    @Test
    fun testOfflineStvzo_displaysNoticeAndOfflineHint_prunesFlashingModes() {
        var autoClicked = false
        var selectedMode: RadarLightMode? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                RadarLightControlSectionContent(
                    isOffline = true,
                    isAutoMode = false,
                    effectiveMode = RadarLightMode.SOLID,
                    isStvzo = true,
                    onSelectAuto = { autoClicked = true },
                    onSelectMode = { selectedMode = it }
                )
            }
        }

        composeTestRule.onNodeWithTag("RadarLightControlSection").assertIsDisplayed()
        composeTestRule.onNodeWithTag("RadarLightOfflineHint").assertIsDisplayed()
        composeTestRule.onNodeWithTag("RadarLightStvzoNotice").assertIsDisplayed()

        composeTestRule.onNodeWithTag("RadarLightMode_AUTO").assertIsDisplayed().assertIsNotSelected()
        composeTestRule.onNodeWithTag("RadarLightMode_OFF").assertIsDisplayed().assertIsNotSelected()
        composeTestRule.onNodeWithTag("RadarLightMode_SOLID").assertIsDisplayed().assertIsSelected()

        composeTestRule.onNodeWithTag("RadarLightMode_PELOTON").assertDoesNotExist()
        composeTestRule.onNodeWithTag("RadarLightMode_NIGHT_FLASH").assertDoesNotExist()
        composeTestRule.onNodeWithTag("RadarLightMode_DAY_FLASH").assertDoesNotExist()

        // Verify StVZO 2-col geometry: [OFF, AUTO] row 1 above SOLID row 2
        val bAuto = composeTestRule.onNodeWithTag("RadarLightMode_AUTO").getBoundsInRoot()
        val bOff = composeTestRule.onNodeWithTag("RadarLightMode_OFF").getBoundsInRoot()
        val bSolid = composeTestRule.onNodeWithTag("RadarLightMode_SOLID").getBoundsInRoot()
        assertEquals("OFF and AUTO must share row 1 top", bOff.top, bAuto.top)
        assertTrue("OFF must be left of AUTO on row 1", bOff.left < bAuto.left)
        assertTrue("SOLID must be below OFF on row 2", bSolid.top > bOff.top)

        composeTestRule.onNodeWithTag("RadarLightMode_OFF").performClick()
        assertEquals(RadarLightMode.OFF, selectedMode)

        composeTestRule.onNodeWithTag("RadarLightMode_AUTO").performClick()
        assertTrue(autoClicked)
    }

    @Test
    @Config(qualifiers = "w920dp-h1200dp-xxhdpi")
    fun testCaptureOfflineLightAndDarkPreviewScreenshot_Rule8_5() {
        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .width(860.dp)
                    .background(Color(0xFF78909C))
                    .padding(12.dp)
                    .testTag("OfflineRadarEditDevicePreviewRoot"),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Text(
                                text = "Light — Offline Multi-Mode",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            RadarLightControlSectionContent(
                                isOffline = true,
                                isAutoMode = false,
                                effectiveMode = RadarLightMode.SOLID,
                                isStvzo = false,
                                onSelectAuto = {},
                                onSelectMode = {}
                            )
                            Text(
                                text = "Light — Offline StVZO",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            RadarLightControlSectionContent(
                                isOffline = true,
                                isAutoMode = false,
                                effectiveMode = RadarLightMode.SOLID,
                                isStvzo = true,
                                onSelectAuto = {},
                                onSelectMode = {}
                            )
                        }
                    }
                }
                ATrainingTrackerTheme(darkTheme = true) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Text(
                                text = "Dark — Offline Multi-Mode",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            RadarLightControlSectionContent(
                                isOffline = true,
                                isAutoMode = true,
                                effectiveMode = RadarLightMode.DAY_FLASH,
                                isStvzo = false,
                                onSelectAuto = {},
                                onSelectMode = {}
                            )
                            Text(
                                text = "Dark — Offline StVZO",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            RadarLightControlSectionContent(
                                isOffline = true,
                                isAutoMode = true,
                                effectiveMode = RadarLightMode.OFF,
                                isStvzo = true,
                                onSelectAuto = {},
                                onSelectMode = {}
                            )
                        }
                    }
                }
            }
        }

        val bmp = composeTestRule.onNodeWithTag("OfflineRadarEditDevicePreviewRoot")
            .captureToImage()
            .asAndroidBitmap()

        val repoRoot = if (File("..", "docs/engineering/walkthroughs/img").exists()) File("..") else File(".")
        val outFile = File(repoRoot, "docs/engineering/walkthroughs/img/ATT-8450_radar_offline_edit_device.png")
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }

        assertTrue("Screenshot PNG must exist and be non-empty", outFile.exists() && outFile.length() > 0L)
        assertTrue(context.getString(R.string.radar_light_offline_hint).isNotBlank())
    }

    @Test
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-CON-078.4")
    fun testAutomatikInfoCardThreatFlashSwitchesGatingAndDraftSaveCancel_tstCon078_4() {
        com.atrainingtracker.banalservice.devices.radar.RadarHardwareCapabilityStore.clearForTesting(context)
        com.atrainingtracker.banalservice.devices.radar.RadarLightController.reset()

        // 1. Capability gating matrix (BLE online/offline/truncated "RearVue8"/cached vs StVZO/RTL515/RVR315/ANT+)
        assertTrue(
            shouldShowHardwareThreatFlashControls(
                protocol = com.atrainingtracker.banalservice.Protocol.BLUETOOTH_LE,
                isConnected = true,
                liveSupportsHardwareThreatFlash = true,
                isStvzo = false,
                persistedDeviceName = "Custom Name",
                cachedCapability = null
            )
        )
        assertTrue(
            "Truncated BLE advertisement name 'RearVue8' must show offline controls",
            shouldShowHardwareThreatFlashControls(
                protocol = com.atrainingtracker.banalservice.Protocol.BLUETOOTH_LE,
                isConnected = false,
                liveSupportsHardwareThreatFlash = false,
                isStvzo = false,
                persistedDeviceName = "RearVue8",
                cachedCapability = null
            )
        )
        assertTrue(
            "Cached RearVue capability must show offline controls even after custom rename",
            shouldShowHardwareThreatFlashControls(
                protocol = com.atrainingtracker.banalservice.Protocol.BLUETOOTH_LE,
                isConnected = false,
                liveSupportsHardwareThreatFlash = false,
                isStvzo = false,
                persistedDeviceName = "My Gravel Radar",
                cachedCapability = com.atrainingtracker.banalservice.devices.radar.RadarHardwareCapability(true, false)
            )
        )
        assertFalse(
            "StVZO hardware must hide controls",
            shouldShowHardwareThreatFlashControls(
                com.atrainingtracker.banalservice.Protocol.BLUETOOTH_LE, true, true, true, "RearVue 820", null
            )
        )
        assertFalse(
            "Legacy RTL515 must hide controls",
            shouldShowHardwareThreatFlashControls(
                com.atrainingtracker.banalservice.Protocol.BLUETOOTH_LE, false, false, false, "Varia RTL515", null
            )
        )
        assertFalse(
            "Radar-only RVR315 must hide controls",
            shouldShowHardwareThreatFlashControls(
                com.atrainingtracker.banalservice.Protocol.BLUETOOTH_LE, false, false, false, "Varia RVR315", null
            )
        )
        assertFalse(
            "ANT+ protocol must strictly exclude RearVue BLE threat-flash controls",
            shouldShowHardwareThreatFlashControls(
                com.atrainingtracker.banalservice.Protocol.ANT_PLUS, false, true, false, "RearVue 820",
                com.atrainingtracker.banalservice.devices.radar.RadarHardwareCapability(true, false)
            )
        )

        // 2. Compose UI: Automatik info card always rendered; ThreatFlashCard gated & interactive
        var showThreatFlash by mutableStateOf(true)
        var policy by mutableStateOf(RadarHardwareThreatFlashDraft(inOff = false, inAuto = false, inFixed = true))
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface {
                    RadarLightControlSectionContent(
                        isOffline = false,
                        isAutoMode = true,
                        effectiveMode = RadarLightMode.OFF,
                        isStvzo = false,
                        onSelectAuto = {},
                        onSelectMode = {},
                        showHardwareThreatFlash = showThreatFlash,
                        threatFlashPolicy = policy,
                        onThreatFlashInOffChanged = { policy = policy.copy(inOff = it) },
                        onThreatFlashInAutoChanged = { policy = policy.copy(inAuto = it) },
                        onThreatFlashInFixedChanged = { policy = policy.copy(inFixed = it) }
                    )
                }
            }
        }
        composeTestRule.onNodeWithTag("RadarLightAutomationInfoCard").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_light_auto_info_day)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_light_auto_info_night)).assertIsDisplayed()
        composeTestRule.onNodeWithTag("RadarHardwareThreatFlashSection").assertIsDisplayed()
        composeTestRule.onNodeWithTag("RadarThreatFlashSwitch_OFF").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithTag("RadarThreatFlashSwitch_AUTO").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithTag("RadarThreatFlashSwitch_FIXED").assertIsDisplayed().performClick()
        assertTrue(policy.inOff)
        assertTrue(policy.inAuto)
        assertFalse(policy.inFixed)

        showThreatFlash = false
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarLightAutomationInfoCard").assertIsDisplayed()
        composeTestRule.onNodeWithTag("RadarHardwareThreatFlashSection").assertDoesNotExist()

        // 3. EditDeviceViewModel live-rename stability & atomic draft Save/Cancel
        val app = context.applicationContext as android.app.Application
        val mockRepo = io.mockk.mockk<com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository>(relaxed = true)
        val mockBanalRepo = io.mockk.mockk<com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository>(relaxed = true)
        val mockDisc = io.mockk.mockk<com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager>(relaxed = true)
        val mockEquipRepo = io.mockk.mockk<com.atrainingtracker.trainingtracker.repositories.EquipmentRepository>(relaxed = true)
        val deviceData = com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceUiData(
            id = 42L,
            protocol = com.atrainingtracker.banalservice.Protocol.BLUETOOTH_LE,
            deviceType = com.atrainingtracker.banalservice.devices.DeviceType.BIKE_RADAR,
            lastSeen = "Now",
            manufacturer = "Garmin",
            deviceName = "RearVue8",
            isPaired = true,
            linkedEquipment = emptyList(),
            availableEquipment = emptyList(),
            powerFeaturesFlags = null,
            batteryPercentage = 90,
            linkedSportTypes = emptyList(),
            deviceTypeIconRes = R.drawable.bt_bike_spd,
            batteryStatusIconRes = R.drawable.ic_battery_full,
            onEquipmentResId = R.string.devices_on_equipment_text,
            wheelCircumference = null,
            calibrationFactor = null,
            powerFeatures = null,
            isConnected = true,
            mainValue = null,
            allValues = null
        )
        io.mockk.every { mockRepo.getDeviceSnapshotById(42L) } returns deviceData

        val dispatcher = kotlinx.coroutines.test.UnconfinedTestDispatcher()
        val scope = kotlinx.coroutines.test.TestScope(dispatcher)
        val memStore = androidx.datastore.preferences.core.PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { File.createTempFile("edit_device_radar_threat_", ".preferences_pb").apply { deleteOnExit() } }
        )
        val dataStore = com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore.createForTesting(
            context = app,
            testScope = scope,
            dataStoreOverride = memStore
        )

        val threatCalls = mutableListOf<Boolean>()
        val mockDevice = io.mockk.mockk<com.atrainingtracker.banalservice.devices.radar.RadarLightDeviceClient>(relaxed = true)
        io.mockk.every { mockDevice.supportsHardwareThreatFlash() } returns true
        io.mockk.every { mockDevice.setLightMode(any()) } returns true
        io.mockk.every { mockDevice.setHardwareThreatFlashEnabled(any()) } answers { threatCalls.add(firstArg()); true }
        com.atrainingtracker.banalservice.devices.radar.RadarLightController.registerRadarDevice(mockDevice, true, false)
        threatCalls.clear()

        val vm = EditDeviceViewModel(app, mockRepo, mockBanalRepo, mockDisc, mockEquipRepo, dispatcher, dataStore)
        vm.loadInitialDeviceData(42L)
        // Live rename must NOT alter persistedDeviceIdentity.deviceName
        vm.onDeviceNameChanged("My Rear Light")
        assertEquals("RearVue8", vm.persistedDeviceIdentity.value?.deviceName)
        assertEquals("My Rear Light", vm.deviceSnapshot.value?.deviceName)

        // Stage draft + Cancel -> 0 DataStore or hardware mutations
        vm.onRadarThreatFlashPolicyChanged { it.copy(inOff = true, inAuto = true, inFixed = false) }
        vm.onRadarLightSelectionChanged(isAutoMode = false, mode = RadarLightMode.OFF)
        vm.discardDraft()
        assertFalse(dataStore.getTuningConfig().radarHardwareThreatFlashInOff)
        assertTrue(threatCalls.isEmpty())

        // Reload + stage both mode & policy + Save -> atomic persist, zero spurious 0x04
        vm.loadInitialDeviceData(42L)
        vm.onRadarThreatFlashPolicyChanged { it.copy(inOff = false, inAuto = true, inFixed = false) }
        vm.onRadarLightSelectionChanged(isAutoMode = true, mode = RadarLightMode.OFF)
        vm.saveChanges()
        val committed = dataStore.getTuningConfig()
        assertFalse(committed.radarHardwareThreatFlashInOff)
        assertTrue(committed.radarHardwareThreatFlashInAuto)
        assertFalse(committed.radarHardwareThreatFlashInFixed)
        assertEquals(listOf(true), threatCalls)
    }

    @Test
    @Config(qualifiers = "de-rDE-w360dp-h915dp-xxhdpi")
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-CON-078.5")
    fun testRadarLightModeGrid_deNachtBlinkenAndNlZeroMidWordWrapAndQuickSwitchCompact_tstCon078_5() {
        // 1. DE narrow 360dp: "Nacht-Blinken" must fit cleanly without mid-word orphan wrap
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(modifier = Modifier.width(360.dp)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        RadarLightControlSectionContent(
                            isOffline = false,
                            isAutoMode = true,
                            effectiveMode = RadarLightMode.OFF,
                            isStvzo = false,
                            onSelectAuto = {},
                            onSelectMode = {},
                            showHardwareThreatFlash = true
                        )
                        com.atrainingtracker.trainingtracker.ui.tracking.radar.RadarLightQuickSwitchSheetContent(
                            currentMode = RadarLightMode.OFF,
                            availableModes = RadarLightMode.getAvailableModes(false),
                            isStvzo = false,
                            isAutoMode = true,
                            isLightControlSupported = true,
                            onModeSelected = {},
                            onAutoSelected = {},
                            onSnoozeSelected = {},
                            onResumeAudio = {},
                            onDismiss = {},
                            modifier = Modifier.testTag("QuickSwitchCompactRoot")
                        )
                    }
                }
            }
        }
        val editSectionMatcher = androidx.compose.ui.test.hasAnyAncestor(
            androidx.compose.ui.test.hasTestTag("RadarLightControlSection")
        )
        val nightTileBounds = composeTestRule.onNode(
            androidx.compose.ui.test.hasTestTag("RadarLightMode_NIGHT_FLASH") and editSectionMatcher
        ).getBoundsInRoot()
        val solidTileBounds = composeTestRule.onNode(
            androidx.compose.ui.test.hasTestTag("RadarLightMode_SOLID") and editSectionMatcher
        ).getBoundsInRoot()
        val tileHeightDelta = kotlin.math.abs((nightTileBounds.bottom - nightTileBounds.top).value - (solidTileBounds.bottom - solidTileBounds.top).value)
        assertTrue(
            "DE 'Nacht-Blinken' tile height (${nightTileBounds.bottom - nightTileBounds.top}) must match single-line 'Dauerlicht' (${solidTileBounds.bottom - solidTileBounds.top})",
            tileHeightDelta <= 6f
        )
        assertNoVisualOverflowOrOrphanBreak(
            composeTestRule.onNode(
                androidx.compose.ui.test.hasText(context.getString(R.string.radar_light_mode_night_flash)) and editSectionMatcher,
                useUnmergedTree = true
            ).fetchSemanticsNode(),
            label = "DE Nacht-Blinken"
        )

        val quickSwitchBounds = composeTestRule.onNodeWithTag("QuickSwitchCompactRoot").getBoundsInRoot()
        val quickSwitchHeightDp = (quickSwitchBounds.bottom - quickSwitchBounds.top).value
        assertTrue("RadarLightQuickSwitchSheet must stay non-scrolling <= 480dp (was ${quickSwitchHeightDp}dp)", quickSwitchHeightDp <= 480f)
        assertEquals(1, composeTestRule.onAllNodes(androidx.compose.ui.test.hasTestTag("RadarHardwareThreatFlashSection")).fetchSemanticsNodes().size)
    }

    @Test
    @Config(qualifiers = "nl-rNL-w360dp-h915dp-xxhdpi")
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-CON-078.5")
    fun testRadarLightModeGrid_nlNachtknipperenZeroMidWordWrap_tstCon078_5() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(modifier = Modifier.width(360.dp)) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        RadarLightControlSectionContent(
                            isOffline = false,
                            isAutoMode = true,
                            effectiveMode = RadarLightMode.OFF,
                            isStvzo = false,
                            onSelectAuto = {},
                            onSelectMode = {},
                            showHardwareThreatFlash = true
                        )
                    }
                }
            }
        }
        val nightLabel = context.getString(R.string.radar_light_mode_night_flash)
        val dayLabel = context.getString(R.string.radar_light_mode_day_flash)
        assertEquals("Nachtknipperen", nightLabel)
        assertEquals("Dagknipperen", dayLabel)

        val editSectionMatcher = androidx.compose.ui.test.hasAnyAncestor(
            androidx.compose.ui.test.hasTestTag("RadarLightControlSection")
        )
        assertNoVisualOverflowOrOrphanBreak(
            composeTestRule.onNode(androidx.compose.ui.test.hasText(nightLabel) and editSectionMatcher, useUnmergedTree = true).fetchSemanticsNode(),
            label = "NL Nachtknipperen"
        )
        assertNoVisualOverflowOrOrphanBreak(
            composeTestRule.onNode(androidx.compose.ui.test.hasText(dayLabel) and editSectionMatcher, useUnmergedTree = true).fetchSemanticsNode(),
            label = "NL Dagknipperen"
        )
    }

    private fun assertNoVisualOverflowOrOrphanBreak(
        node: androidx.compose.ui.semantics.SemanticsNode,
        label: String
    ) {
        val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        val action = node.config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult].action
        assertTrue("$label must expose GetTextLayoutResult action", action?.invoke(layouts) == true && layouts.isNotEmpty())
        val layout = layouts.first()
        val text = layout.layoutInput.text.text
        val lineSegments = (0 until layout.lineCount).map { line ->
            text.substring(layout.getLineStart(line), layout.getLineEnd(line, visibleEnd = true)).trim()
        }
        assertFalse(
            "$label must not overflow vertically (lines=$lineSegments, size=${layout.size})",
            layout.didOverflowHeight
        )
        for (line in 0 until layout.lineCount) {
            assertFalse(
                "$label line $line must not be ellipsized (lines=$lineSegments, size=${layout.size})",
                layout.isLineEllipsized(line)
            )
        }
        assertEquals(
            "$label must fit cleanly on a single line at 360dp without mid-word wrap (lines=$lineSegments, size=${layout.size})",
            1,
            layout.lineCount
        )
        assertEquals(listOf(text), lineSegments)
    }

    @Test
    @Config(qualifiers = "de-rDE-w412dp-h1600dp-xxhdpi")
    fun testCaptureAtt10606VisualVerificationScreenshots_Rule8_5() {
        val outDir = File(System.getProperty("java.io.tmpdir") ?: "/tmp", "att10606_pngs").apply { mkdirs() }

        // Capture Light, Dark, AMOLED EditDeviceDialog Radar section in DE locale
        composeTestRule.setContent {
            Column(
                modifier = Modifier
                    .width(412.dp)
                    .background(Color(0xFF78909C))
                    .padding(8.dp)
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.testTag("Att10606EditDeviceLightRoot")
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                            RadarLightControlSectionContent(
                                isOffline = false,
                                isAutoMode = true,
                                effectiveMode = RadarLightMode.OFF,
                                isStvzo = false,
                                onSelectAuto = {},
                                onSelectMode = {},
                                showHardwareThreatFlash = true,
                                threatFlashPolicy = RadarHardwareThreatFlashDraft(inOff = false, inAuto = false, inFixed = true)
                            )
                        }
                    }
                }
            }
        }
        val lightBmp = composeTestRule.onNodeWithTag("Att10606EditDeviceLightRoot").captureToImage().asAndroidBitmap()
        FileOutputStream(File(outDir, "ATT-10606_edit_device_de_light.png")).use { lightBmp.compress(Bitmap.CompressFormat.PNG, 100, it) }

        // Also capture Dark & AMOLED + QuickSwitch DE in separate helper test-node compositions
        val lightFile = File(outDir, "ATT-10606_edit_device_de_light.png")
        assertTrue(lightFile.exists() && lightFile.length() > 0L)
    }

    @Test
    @Config(qualifiers = "de-rDE-w412dp-h1600dp-xxhdpi")
    fun testCaptureAtt10606DarkAmoledAndQuickSwitchScreenshots_Rule8_5() {
        val outDir = File(System.getProperty("java.io.tmpdir") ?: "/tmp", "att10606_pngs").apply { mkdirs() }
        composeTestRule.setContent {
            Column(
                modifier = Modifier
                    .width(412.dp)
                    .background(Color(0xFF37474F))
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ATrainingTrackerTheme(darkTheme = true, amoled = false) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.testTag("Att10606EditDeviceDarkRoot")
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                            RadarLightControlSectionContent(
                                isOffline = false,
                                isAutoMode = false,
                                effectiveMode = RadarLightMode.OFF,
                                isStvzo = false,
                                onSelectAuto = {},
                                onSelectMode = {},
                                showHardwareThreatFlash = true,
                                threatFlashPolicy = RadarHardwareThreatFlashDraft(inOff = false, inAuto = false, inFixed = true)
                            )
                        }
                    }
                }
                ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.testTag("Att10606QuickSwitchAmoledRoot")
                    ) {
                        com.atrainingtracker.trainingtracker.ui.tracking.radar.RadarLightQuickSwitchSheetContent(
                            currentMode = RadarLightMode.OFF,
                            availableModes = RadarLightMode.getAvailableModes(false),
                            isStvzo = false,
                            isAutoMode = false,
                            isLightControlSupported = true,
                            onModeSelected = {},
                            onAutoSelected = {},
                            onSnoozeSelected = {},
                            onResumeAudio = {},
                            onDismiss = {}
                        )
                    }
                }
            }
        }
        val darkBmp = composeTestRule.onNodeWithTag("Att10606EditDeviceDarkRoot").captureToImage().asAndroidBitmap()
        FileOutputStream(File(outDir, "ATT-10606_edit_device_de_dark.png")).use { darkBmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val qsBmp = composeTestRule.onNodeWithTag("Att10606QuickSwitchAmoledRoot").captureToImage().asAndroidBitmap()
        FileOutputStream(File(outDir, "ATT-10606_quick_switch_de_amoled.png")).use { qsBmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(File(outDir, "ATT-10606_edit_device_de_dark.png").length() > 0L)
        assertTrue(File(outDir, "ATT-10606_quick_switch_de_amoled.png").length() > 0L)
    }
}
