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

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.hardware.Sensor
import android.hardware.SensorManager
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.AttFusedAltitudePreferences
import com.atrainingtracker.banalservice.devices.AttFusedPreferences
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.Manufacturer
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceRawData
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceUiData
import com.atrainingtracker.banalservice.ui.devices.devicedata.raw2UiDeviceData
import com.atrainingtracker.banalservice.ui.devices.devicelist.DeviceItem
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/**
 * Behavioral Robolectric Compose UI, layout-geometry, and ViewModel tests for the unified
 * `ATT-Fused` smartphone card and two-section `EditDeviceDialog` (`REQ-FIL-066`, `TST-FIL-066`,
 * `ATT-8112`, `ATT-9861`).
 */
// Linked test specs: TST-FIL-066, TST-FIL-066.1, TST-FIL-066.2, TST-FIL-066.3, TST-FIL-066.4
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h1200dp-xxhdpi")
class EditDeviceFusedSourcesUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        PreferenceManager.getDefaultSharedPreferences(app).edit().clear().commit()
    }

    @After
    fun tearDown() {
        PreferenceManager.getDefaultSharedPreferences(app).edit().clear().commit()
        unmockkAll()
    }

    @Test
    fun testSplitToggleTitleAndSubtitle_handlesAsciiFullWidthAndPlainLabels() {
        assertEquals(
            "GPS-Höhe" to "Langzeit-Driftkorrektur",
            splitToggleTitleAndSubtitle("GPS-Höhe (Langzeit-Driftkorrektur)")
        )
        assertEquals(
            "Geschwindigkeits-Kopplung" to "Stillstands-Fix & dh = g * ds",
            splitToggleTitleAndSubtitle("Geschwindigkeits-Kopplung (Stillstands-Fix & dh = g * ds)")
        )
        assertEquals("気圧高度" to "気圧計", splitToggleTitleAndSubtitle("気圧高度（気圧計）"))
        val (plainTitle, plainSub) = splitToggleTitleAndSubtitle("GNSS-Positionen nutzen")
        assertEquals("GNSS-Positionen nutzen", plainTitle)
        assertNull(plainSub)
    }

    // TST-FIL-066.1: Single ATT-Fused card icon, manufacturer, and dynamic capability subtitle
    @Test
    fun testDeviceItemAndRaw2Ui_attFusedSingleCardIconAndDynamicCapabilitySubtitle_tstFil066_1() {
        val raw = sampleAttFusedRaw(id = 42L)

        AttFusedPreferences.setPositionFusionEnabled(app, true)
        AttFusedPreferences.setAltitudeFusionEnabled(app, true)
        val bothUi = raw2UiDeviceData(raw, app)
        assertEquals(R.drawable.ic_att_fused, bothUi.deviceTypeIconRes)
        assertEquals(Manufacturer.MANUFACTURER_A_TRAINING_TRACKER, bothUi.manufacturer)
        assertEquals(app.getString(R.string.device_att_fused_capabilities_both), bothUi.capabilitySubtitle)

        assertCapabilitySubtitle(raw, pos = true, alt = false, R.string.device_att_fused_capabilities_position_only)
        assertCapabilitySubtitle(raw, pos = false, alt = true, R.string.device_att_fused_capabilities_altitude_only)
        assertCapabilitySubtitle(raw, pos = false, alt = false, R.string.device_att_fused_capabilities_none)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(modifier = Modifier.padding(12.dp)) {
                    DeviceItem(device = bothUi, onPairClick = {}, onItemClick = {}, onLongClick = {})
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("ATT Fused").assertIsDisplayed()
        composeTestRule.onNodeWithText(Manufacturer.MANUFACTURER_A_TRAINING_TRACKER).assertIsDisplayed()
        composeTestRule.onNodeWithTag("device_item_capability_subtitle", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithText(app.getString(R.string.device_att_fused_capabilities_both)).assertIsDisplayed()
    }

    // TST-FIL-066.2: Unified two-section EditDeviceDialog & master toggle cascade preserving drafts
    @Test
    fun testAttFusedUnifiedConfig_masterToggleCascadeDisablesChildrenAndPreservesDrafts_tstFil066_2() {
        var posDraft by mutableStateOf(AttFusedDraftConfig(wheelEnabled = false))
        var altDraft by mutableStateOf(AttFusedAltitudeDraftConfig(demEnabled = true))

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(modifier = Modifier.padding(12.dp)) {
                    AttFusedUnifiedConfigContent(
                        positionDraft = posDraft,
                        altitudeDraft = altDraft,
                        availability = defaultAvailability(wheelAvailable = false, autoCalibAvailable = false),
                        onPositionDraftChanged = { posDraft = it(posDraft) },
                        onAltitudeDraftChanged = { altDraft = it(altDraft) }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        assertUnifiedInitialState()

        // Disable Position master -> child switches disable cleanly, section hint shown, wheel hint hidden
        composeTestRule.onNodeWithTag("att_fused_master_position").performClick()
        composeTestRule.waitForIdle()
        assertFalse(posDraft.positionFusionEnabled)
        composeTestRule.onNodeWithTag("att_fused_master_position_disabled_hint").assertIsDisplayed()
        composeTestRule.onNodeWithTag("att_fused_odo_switch_gnss").assertIsNotEnabled().assertIsOff()
        composeTestRule.onNodeWithTag("att_fused_odo_switch_gyro").assertIsNotEnabled().assertIsOff()
        composeTestRule.onNodeWithText(app.getString(R.string.device_att_fused_toggle_wheel_hint_disabled))
            .assertDoesNotExist()
        composeTestRule.onNodeWithTag("att_fused_alt_switch_baro").assertIsEnabled().assertIsOn()

        // Re-enable Position master -> child draft booleans preserved!
        composeTestRule.onNodeWithTag("att_fused_master_position").performClick()
        composeTestRule.waitForIdle()
        assertTrue(posDraft.positionFusionEnabled)
        composeTestRule.onNodeWithTag("att_fused_odo_switch_gnss").assertIsEnabled().assertIsOn()
        composeTestRule.onNodeWithTag("att_fused_odo_switch_gyro").assertIsEnabled().assertIsOn()

        // Disable Altitude master -> all 4 vertical child switches disable cleanly
        composeTestRule.onNodeWithTag("att_fused_master_altitude").performClick()
        composeTestRule.waitForIdle()
        assertFalse(altDraft.altitudeFusionEnabled)
        composeTestRule.onNodeWithTag("att_fused_master_altitude_disabled_hint").assertIsDisplayed()
        listOf("baro", "dem", "gps", "speed").forEach { key ->
            composeTestRule.onNodeWithTag("att_fused_alt_switch_$key").assertIsNotEnabled().assertIsOff()
        }
    }

    // TST-FIL-066.3: Direct barometer availability without pairing legacy ALTITUDE_FROM_PRESSURE
    @Test
    fun testAttFusedDirectHardwareAvailability_barometerEnabledWithoutLegacyPairing_tstFil066_3() {
        val mockCtx = mockk<Context>(relaxed = true)
        val mockSensorMgr = mockk<SensorManager>(relaxed = true)
        val mockPressureSensor = mockk<Sensor>(relaxed = true)
        val mockDb = mockk<DevicesDatabaseManager>(relaxed = true)
        every { mockCtx.getSystemService(Context.SENSOR_SERVICE) } returns mockSensorMgr
        every { mockSensorMgr.getDefaultSensor(Sensor.TYPE_PRESSURE) } returns mockPressureSensor
        mockkStatic(DevicesDatabaseManager::class)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDb
        every { mockDb.getSmartphoneDeviceId(DeviceType.ALTITUDE_FROM_PRESSURE) } returns 99L
        every { mockDb.isPaired(99L) } returns false

        assertFalse(AttFusedAltitudePreferences.isBarometerAvailable(mockCtx))
        assertTrue(
            "Direct barometer availability must be true without legacy pairing",
            AttFusedHardwareAvailability.resolve(mockCtx).baroAvailable
        )
        listOf(
            R.string.device_att_fused_alt_toggle_baro_hint_disabled,
            R.string.device_att_fused_alt_toggle_dem_hint_disabled,
            R.string.device_att_fused_alt_toggle_gps_hint_disabled
        ).forEach { resId ->
            assertFalse(app.getString(resId).contains("pair", ignoreCase = true))
        }
    }

    // TST-FIL-066.3: EditDeviceViewModel atomic Save, Cancel zero-write, rotation preservation & repo refresh
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun testEditDeviceViewModel_attFusedUnifiedAtomicSaveCancelRotationAndRepoRefresh_tstFil066_3() {
        val devicesRepo = mockk<DeviceDataRepository>(relaxed = true)
        val vm = createUnifiedViewModel(devicesRepo, deviceId = 77L)
        AttFusedPreferences.saveUnifiedConfig(
            app,
            AttFusedPreferences.PositionConfig(),
            AttFusedPreferences.AltitudeConfig()
        )

        // Load -> edit both sections -> simulate rotation -> dirty draft preserved -> Cancel writes ZERO
        vm.loadInitialDeviceData(77L)
        vm.onAttFusedConfigChanged { it.copy(positionFusionEnabled = false, autoCalibEnabled = true) }
        vm.onAttFusedAltitudeConfigChanged { it.copy(altitudeFusionEnabled = false, demEnabled = true) }
        vm.loadInitialDeviceData(77L)
        assertEquals(false, vm.attFusedDraft.value?.positionFusionEnabled)
        assertEquals(true, vm.attFusedDraft.value?.autoCalibEnabled)
        assertEquals(false, vm.attFusedAltitudeDraft.value?.altitudeFusionEnabled)
        assertEquals(true, vm.attFusedAltitudeDraft.value?.demEnabled)
        vm.discardDraft()
        assertTrue(AttFusedPreferences.isPositionFusionEnabled(app))
        assertTrue(AttFusedPreferences.isAltitudeFusionEnabled(app))
        assertFalse(AttFusedPreferences.isAutoCalibEnabled(app))
        assertFalse(AttFusedAltitudePreferences.isDemEnabled(app))

        // Reopen -> edit both sections -> Save persists all keys atomically & refreshes Devices list row
        vm.loadInitialDeviceData(77L)
        vm.onAttFusedConfigChanged {
            it.copy(positionFusionEnabled = false, gnssEnabled = false, autoCalibEnabled = true)
        }
        vm.onAttFusedAltitudeConfigChanged {
            it.copy(altitudeFusionEnabled = true, barometerEnabled = false, demEnabled = true, gpsEnabled = true)
        }
        vm.saveChanges()

        assertFalse(AttFusedPreferences.isPositionFusionEnabled(app))
        assertFalse(AttFusedPreferences.isGnssEnabled(app))
        assertTrue(AttFusedPreferences.isAutoCalibEnabled(app))
        assertTrue(AttFusedPreferences.isAltitudeFusionEnabled(app))
        assertFalse(AttFusedAltitudePreferences.isBarometerEnabled(app))
        assertTrue(AttFusedAltitudePreferences.isDemEnabled(app))
        assertTrue(AttFusedAltitudePreferences.isGpsEnabled(app))
        coVerify(atLeast = 1) { devicesRepo.refreshDeviceFromDb(77L) }
    }

    // TST-FIL-066.4: German 130% font scale zero overlap or switch cutoff
    @Test
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h1200dp-xxhdpi")
    fun testAttFusedAltitudeSourcesCard_german130FontScale_zeroSwitchOverlapOrCutoff_tstFil066_4() {
        var gpsToggledTo: Boolean? = null

        composeTestRule.setContent {
            ScaledThemeHost(darkTheme = false, fontScale = 1.3f) {
                AttFusedAltitudeSourcesCard(
                    draft = AttFusedAltitudeDraftConfig(barometerEnabled = true, speedEnabled = true),
                    baroAvailable = true,
                    demAvailable = false,
                    gpsAvailable = true,
                    speedAvailable = true,
                    onBaroChanged = {},
                    onDemChanged = {},
                    onGpsChanged = { gpsToggledTo = it },
                    onSpeedChanged = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Höhe & Steigung").assertIsDisplayed()

        assertNoRowSwitchOverlap(
            cardTag = "att_fused_altitude_sources_card",
            rows = listOf(
                "Höhe aus Luftdruck" to "att_fused_alt_switch_baro",
                "Topografische Höhe" to "att_fused_alt_switch_dem",
                "GPS-Höhe" to "att_fused_alt_switch_gps",
                "Geschwindigkeits-Kopplung" to "att_fused_alt_switch_speed"
            )
        )
        composeTestRule.onNodeWithText("Langzeit-Driftkorrektur").assertIsDisplayed()
        composeTestRule.onNodeWithText("Stillstands-Fix & dh = g * ds").assertIsDisplayed()
        composeTestRule.onNodeWithText("Standortberechtigung für Höhenabfrage erforderlich").assertIsDisplayed()
        composeTestRule.onNodeWithTag("att_fused_alt_switch_baro").assertIsEnabled().assertIsOn()
        composeTestRule.onNodeWithTag("att_fused_alt_switch_dem").assertIsNotEnabled().assertIsOff()
        composeTestRule.onNodeWithTag("att_fused_alt_switch_gps").assertIsEnabled().assertIsOff().performClick()
        composeTestRule.waitForIdle()
        assertEquals(true, gpsToggledTo)
    }

    // TST-FIL-066.4: Polish 130% font scale zero overlap or switch cutoff across both sections
    @Test
    @Config(sdk = [34], qualifiers = "pl-rPL-w360dp-h1400dp-xxhdpi")
    fun testAttFusedOdometryAndAltitudeCards_polish130FontScale_zeroSwitchOverlap_tstFil066_4() {
        var gyroToggledTo: Boolean? = null

        composeTestRule.setContent {
            ScaledThemeHost(darkTheme = true, fontScale = 1.3f) {
                AttFusedUnifiedConfigContent(
                    positionDraft = AttFusedDraftConfig(),
                    altitudeDraft = AttFusedAltitudeDraftConfig(),
                    availability = defaultAvailability(
                        wheelAvailable = false,
                        autoCalibAvailable = false,
                        baroAvailable = false
                    ),
                    onPositionDraftChanged = { update -> gyroToggledTo = update(AttFusedDraftConfig()).gyroEnabled },
                    onAltitudeDraftChanged = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Fuzja pozycji i prędkości").assertIsDisplayed()
        composeTestRule.onNodeWithText("Fuzja wysokości i nachylenia").assertIsDisplayed()
        composeTestRule.onNodeWithText("Brak wbudowanego barometru w telefonie").assertIsDisplayed()

        assertNoRowSwitchOverlap(
            cardTag = "att_fused_odometry_sources_card",
            rows = listOf(
                "Użyj pozycji GNSS" to "att_fused_odo_switch_gnss",
                "Użyj czujników prędkości koła" to "att_fused_odo_switch_wheel",
                "Użyj IMU żyroskopu" to "att_fused_odo_switch_gyro",
                "Ciągła autokalibracja koła" to "att_fused_odo_switch_autocalib"
            )
        )
        composeTestRule.onNodeWithTag("att_fused_odo_switch_wheel").assertIsNotEnabled().assertIsOff()
        composeTestRule.onNodeWithTag("att_fused_odo_switch_gyro").assertIsEnabled().assertIsOn().performClick()
        composeTestRule.waitForIdle()
        assertEquals(false, gyroToggledTo)
    }

    // TST-FIL-066.4: Rule 8.5 PNG capture — Light, Dark, AMOLED side-by-side
    @Test
    @Tst("TST-FIL-066.4")
    @Config(sdk = [34], qualifiers = "w1280dp-h1800dp-xxhdpi")
    fun testCaptureAttFusedVisualEvidencePng_lightDarkAmoled_tstFil066_4() {
        val sampleDevice = raw2UiDeviceData(sampleAttFusedRaw(id = 1L), app)
            .copy(isConnected = true, mainValue = "24.5 km/h")
        val availability = defaultAvailability(wheelAvailable = false, autoCalibAvailable = false)

        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .width(1200.dp)
                    .background(Color(0xFF607D8B))
                    .padding(12.dp)
                    .testTag("Att9861ThemeMatrixRoot"),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ThemeShowcaseColumn(
                    label = "Light (Both Active)",
                    dark = false,
                    amoled = false,
                    device = sampleDevice,
                    posEnabled = true,
                    availability = availability,
                    modifier = Modifier.weight(1f)
                )
                ThemeShowcaseColumn(
                    label = "Dark (Baro Missing)",
                    dark = true,
                    amoled = false,
                    device = sampleDevice,
                    posEnabled = true,
                    availability = availability.copy(baroAvailable = false),
                    modifier = Modifier.weight(1f)
                )
                ThemeShowcaseColumn(
                    label = "AMOLED (Pos Master OFF)",
                    dark = true,
                    amoled = true,
                    device = sampleDevice.copy(
                        capabilitySubtitle = app.getString(R.string.device_att_fused_capabilities_altitude_only)
                    ),
                    posEnabled = false,
                    availability = availability,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("Att9861ThemeMatrixRoot").assertIsDisplayed()
        composeTestRule.onNodeWithText("Light (Both Active)").assertIsDisplayed()
        composeTestRule.onNodeWithText("Dark (Baro Missing)").assertIsDisplayed()
        composeTestRule.onNodeWithText("AMOLED (Pos Master OFF)").assertIsDisplayed()
        savePng("Att9861ThemeMatrixRoot", "docs/engineering/walkthroughs/img/ATT-9861_light_dark_amoled.png")
    }

    // TST-FIL-066.4: Rule 8.5 PNG capture — Stress locales DE & PL at 360dp / 130% font scale
    @Test
    @Tst("TST-FIL-066.4")
    @Config(sdk = [34], qualifiers = "w820dp-h1800dp-xxhdpi")
    fun testCaptureAttFusedVisualEvidencePng_stressLocalesDeAndPl_tstFil066_4() {
        val availability = defaultAvailability(
            wheelAvailable = false,
            autoCalibAvailable = false,
            baroAvailable = false,
            demAvailable = false
        )

        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .width(760.dp)
                    .background(Color(0xFF607D8B))
                    .padding(12.dp)
                    .testTag("Att9861StressLocalesRoot"),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                StressLocaleShowcaseColumn(
                    title = "DE — 360dp @ 130%",
                    context = localizedContext(Locale.GERMANY),
                    darkTheme = false,
                    altEnabled = true,
                    ertsEnabled = true,
                    availability = availability
                )
                StressLocaleShowcaseColumn(
                    title = "PL — 360dp @ 130%",
                    context = localizedContext(Locale.forLanguageTag("pl-PL")),
                    darkTheme = true,
                    altEnabled = false,
                    ertsEnabled = false,
                    availability = availability.copy(baroAvailable = true, demAvailable = true)
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("Att9861StressLocalesRoot").assertIsDisplayed()
        composeTestRule.onNodeWithText("DE — 360dp @ 130%").assertIsDisplayed()
        composeTestRule.onNodeWithText("PL — 360dp @ 130%").assertIsDisplayed()
        savePng("Att9861StressLocalesRoot", "docs/engineering/walkthroughs/img/ATT-9861_stress_de_pl_130.png")
    }

    private fun sampleAttFusedRaw(id: Long) = DeviceRawData(
        id = id,
        protocol = Protocol.SMARTPHONE,
        deviceType = DeviceType.ATT_FUSED,
        lastSeen = "Now",
        batteryPercentage = 92,
        manufacturer = Manufacturer.MANUFACTURER_A_TRAINING_TRACKER,
        deviceName = "ATT Fused",
        isPaired = true,
        calibrationValue = null,
        linkedEquipment = emptyList(),
        availableEquipment = emptyList(),
        powerFeaturesFlags = null
    )

    private fun defaultAvailability(
        wheelAvailable: Boolean = true,
        autoCalibAvailable: Boolean = true,
        baroAvailable: Boolean = true,
        demAvailable: Boolean = true
    ) = AttFusedHardwareAvailability(
        gnssAvailable = true,
        wheelAvailable = wheelAvailable,
        gyroAvailable = true,
        autoCalibAvailable = autoCalibAvailable,
        baroAvailable = baroAvailable,
        demAvailable = demAvailable,
        gpsAvailable = true,
        speedAvailable = true
    )

    private fun assertCapabilitySubtitle(raw: DeviceRawData, pos: Boolean, alt: Boolean, expectedRes: Int) {
        AttFusedPreferences.setPositionFusionEnabled(app, pos)
        AttFusedPreferences.setAltitudeFusionEnabled(app, alt)
        assertEquals(app.getString(expectedRes), raw2UiDeviceData(raw, app).capabilitySubtitle)
    }

    private fun assertUnifiedInitialState() {
        composeTestRule.onNodeWithText(app.getString(R.string.device_att_fused_section_position_title))
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(app.getString(R.string.device_att_fused_section_altitude_title))
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("att_fused_master_position").assertIsEnabled().assertIsOn()
        composeTestRule.onNodeWithTag("att_fused_master_altitude").assertIsEnabled().assertIsOn()
        composeTestRule.onNodeWithTag("att_fused_odo_switch_gnss").assertIsEnabled().assertIsOn()
        composeTestRule.onNodeWithTag("att_fused_odo_switch_wheel").assertIsNotEnabled().assertIsOff()
        composeTestRule.onNodeWithText(app.getString(R.string.device_att_fused_toggle_wheel_hint_disabled))
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("att_fused_alt_switch_baro").assertIsEnabled().assertIsOn()
        composeTestRule.onNodeWithTag("att_fused_alt_switch_dem").assertIsEnabled().assertIsOn()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun createUnifiedViewModel(devicesRepo: DeviceDataRepository, deviceId: Long): EditDeviceViewModel {
        every { devicesRepo.getDeviceSnapshotById(deviceId) } returns raw2UiDeviceData(sampleAttFusedRaw(deviceId), app)
        return EditDeviceViewModel(
            application = app,
            devicesRepository = devicesRepo,
            banalServiceRepository = mockk<BANALServiceRepository>(relaxed = true),
            discoveryManager = mockk<EquipmentAndSportTypeDiscoveryManager>(relaxed = true),
            equipmentRepository = mockk<EquipmentRepository>(relaxed = true),
            ioDispatcher = UnconfinedTestDispatcher()
        )
    }

    private fun assertNoRowSwitchOverlap(cardTag: String, rows: List<Pair<String, String>>) {
        val cardBounds = composeTestRule.onNodeWithTag(cardTag).assertIsDisplayed().getUnclippedBoundsInRoot()
        for ((title, switchTag) in rows) {
            val titleBounds = composeTestRule.onNodeWithText(title).assertIsDisplayed().getUnclippedBoundsInRoot()
            val switchBounds = composeTestRule.onNodeWithTag(switchTag).assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue(
                "Title '$title' right (${titleBounds.right}) must stay left of switch left (${switchBounds.left})",
                titleBounds.right < switchBounds.left
            )
            assertTrue(
                "Switch '$switchTag' right (${switchBounds.right}) must stay inside card right (${cardBounds.right})",
                switchBounds.right <= cardBounds.right
            )
        }
    }

    @Composable
    private fun ScaledThemeHost(darkTheme: Boolean, fontScale: Float, content: @Composable () -> Unit) {
        val baseDensity = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density = baseDensity.density, fontScale = fontScale)) {
            ATrainingTrackerTheme(darkTheme = darkTheme) {
                Surface(modifier = Modifier.padding(16.dp), content = content)
            }
        }
    }

    @Composable
    private fun ThemeShowcaseColumn(
        label: String,
        dark: Boolean,
        amoled: Boolean,
        device: DeviceUiData,
        posEnabled: Boolean,
        availability: AttFusedHardwareAvailability,
        modifier: Modifier = Modifier
    ) {
        ATrainingTrackerTheme(darkTheme = dark, amoled = amoled) {
            Surface(color = MaterialTheme.colorScheme.background, modifier = modifier) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    DeviceItem(device = device, onPairClick = {}, onItemClick = {}, onLongClick = {})
                    AttFusedUnifiedConfigContent(
                        positionDraft = AttFusedDraftConfig(positionFusionEnabled = posEnabled, wheelEnabled = false),
                        altitudeDraft = AttFusedAltitudeDraftConfig(demEnabled = true),
                        availability = availability,
                        onPositionDraftChanged = {},
                        onAltitudeDraftChanged = {}
                    )
                    PostWorkoutErtsSmoothingCard(checked = true, onCheckedChange = {})
                }
            }
        }
    }

    @Composable
    private fun StressLocaleShowcaseColumn(
        title: String,
        context: Context,
        darkTheme: Boolean,
        altEnabled: Boolean,
        ertsEnabled: Boolean,
        availability: AttFusedHardwareAvailability
    ) {
        val baseDensity = LocalDensity.current
        CompositionLocalProvider(
            LocalContext provides context,
            LocalDensity provides Density(density = baseDensity.density, fontScale = 1.3f)
        ) {
            ATrainingTrackerTheme(darkTheme = darkTheme) {
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.width(360.dp)) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        AttFusedUnifiedConfigContent(
                            positionDraft = AttFusedDraftConfig(positionFusionEnabled = true),
                            altitudeDraft = AttFusedAltitudeDraftConfig(altitudeFusionEnabled = altEnabled),
                            availability = availability,
                            onPositionDraftChanged = {},
                            onAltitudeDraftChanged = {}
                        )
                        PostWorkoutErtsSmoothingCard(checked = ertsEnabled, onCheckedChange = {})
                    }
                }
            }
        }
    }

    private fun localizedContext(locale: Locale): Context {
        val config = Configuration(app.resources.configuration)
        config.setLocale(locale)
        return app.createConfigurationContext(config)
    }

    private fun savePng(tag: String, relativePath: String) {
        val bmp = composeTestRule.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(bmp, relativePath)
        assertTrue("Screenshot PNG must exist and be non-empty", outFile.exists() && outFile.length() > 1000L)
        assertTrue("Screenshot width must be > 100px", bmp.width > 100)
        assertTrue("Screenshot height must be > 100px", bmp.height > 100)
    }
}
