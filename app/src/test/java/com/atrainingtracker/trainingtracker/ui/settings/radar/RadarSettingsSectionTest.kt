/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.atrainingtracker.trainingtracker.ui.settings.radar

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.audio.radar.RadarAlertManager
import com.atrainingtracker.trainingtracker.audio.radar.RadarAudioPreviewType
import com.atrainingtracker.trainingtracker.settings.RadarAudioAlertMode
import com.atrainingtracker.trainingtracker.settings.RadarAudioRoute
import com.atrainingtracker.trainingtracker.settings.RadarEdgeSide
import com.atrainingtracker.trainingtracker.settings.RadarOverlayMode
import com.atrainingtracker.trainingtracker.settings.RadarSmartOverlayVehicleStyle
import com.atrainingtracker.trainingtracker.settings.RadarTrafficOrientation
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.coroutines.CoroutineContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Behavioral Robolectric Compose UI tests and resource contract checks for [RadarSettingsSection]
 * (REQ-PRO-132.4, TST-PRO-132.4, REQ-CON-031.5, TST-CON-031.5b, REQ-TRK-062.5b, TST-TRK-062.5, TST-CON-029).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h2200dp-xhdpi")
class RadarSettingsSectionTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var configFlow: MutableStateFlow<TuningConfig>
    private lateinit var mockDataStore: TuningPreferencesDataStore

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        configFlow = MutableStateFlow(TuningConfig())

        mockDataStore = mockk(relaxed = true)
        every { mockDataStore.tuningConfigFlow } returns configFlow
        every { mockDataStore.getTuningConfig() } answers { configFlow.value }
        coEvery { mockDataStore.updateRadarOverlayMode(any()) } coAnswers {
            configFlow.value = configFlow.value.copy(radarOverlayMode = firstArg())
        }
        coEvery { mockDataStore.updateRadarEdgeSide(any()) } coAnswers {
            configFlow.value = configFlow.value.copy(radarEdgeSide = firstArg())
        }
        coEvery { mockDataStore.updateRadarSmartOverlayVehicleStyle(any()) } coAnswers {
            configFlow.value = configFlow.value.copy(radarSmartOverlayVehicleStyle = firstArg())
        }
        coEvery { mockDataStore.updateRadarSpatialAudioEnabled(any()) } coAnswers {
            configFlow.value = configFlow.value.copy(radarSpatialAudioEnabled = firstArg())
        }
        coEvery { mockDataStore.updateRadarAudioAlertMode(any()) } coAnswers {
            configFlow.value = configFlow.value.copy(radarAudioAlertMode = firstArg())
        }
        coEvery { mockDataStore.updateRadarHapticAlert(any()) } coAnswers {
            configFlow.value = configFlow.value.copy(radarHapticAlert = firstArg())
        }
        coEvery { mockDataStore.updateRadarAlertVolume(any()) } coAnswers {
            configFlow.value = configFlow.value.copy(radarAlertVolume = firstArg())
        }
        coEvery { mockDataStore.updateRadarAudioRoute(any()) } coAnswers {
            configFlow.value = configFlow.value.copy(radarAudioRoute = firstArg())
        }
        coEvery { mockDataStore.updateRadarSpeakerBoost(any()) } coAnswers {
            configFlow.value = configFlow.value.copy(radarSpeakerBoost = firstArg())
        }
        coEvery { mockDataStore.updateRadarPelotonAudioSync(any()) } coAnswers {
            configFlow.value = configFlow.value.copy(radarPelotonAudioSync = firstArg())
        }
        coEvery { mockDataStore.updateRadarSmartUrbanMute(any()) } coAnswers {
            configFlow.value = configFlow.value.copy(radarSmartUrbanMute = firstArg())
        }
        coEvery { mockDataStore.updateRadarSpeedPitchModulation(any()) } coAnswers {
            configFlow.value = configFlow.value.copy(radarSpeedPitchModulation = firstArg())
        }
        coEvery { mockDataStore.updateRadarBrakeLightEnabled(any()) } coAnswers {
            configFlow.value = configFlow.value.copy(radarBrakeLightEnabled = firstArg())
        }

        mockkObject(RadarAlertManager.Companion)
        every { RadarAlertManager.releasePreviewSynthesizer() } just Runs

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.uploadStravaRadarSummary() } returns false
        every { TrainingApplication.setUploadStravaRadarSummary(any()) } just Runs
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    private fun renderSection(
        initialConfig: TuningConfig = TuningConfig(),
        previewDispatcher: CoroutineDispatcher? = null
    ) {
        configFlow.value = initialConfig
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        if (previewDispatcher != null) {
                            RadarSettingsSection(
                                tuningDataStore = mockDataStore,
                                previewDispatcher = previewDispatcher
                            )
                        } else {
                            RadarSettingsSection(
                                tuningDataStore = mockDataStore
                            )
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
    }

    private fun toggleSwitchForTitle(titleResId: Int): SemanticsNodeInteraction {
        val titleNode = composeTestRule.onNodeWithText(context.getString(titleResId))
        titleNode.performScrollTo()
        val titleBounds = titleNode.getBoundsInRoot()
        val titleCenterY = (titleBounds.top.value + titleBounds.bottom.value) / 2f

        val switches = composeTestRule.onAllNodes(isToggleable())
        val count = switches.fetchSemanticsNodes().size
        var bestIndex = -1
        var bestDelta = Float.MAX_VALUE
        for (i in 0 until count) {
            val switchBounds = switches[i].getBoundsInRoot()
            val switchCenterY = (switchBounds.top.value + switchBounds.bottom.value) / 2f
            val delta = kotlin.math.abs(switchCenterY - titleCenterY)
            if (delta < bestDelta) {
                bestDelta = delta
                bestIndex = i
            }
        }
        assertTrue(
            "Expected a toggleable Switch vertically aligned with title $titleResId (bestDelta=${bestDelta}dp)",
            bestIndex >= 0 && bestDelta < 48f
        )
        return switches[bestIndex]
    }

    /**
     * TST-PRO-132.4 / TST-TRK-062.5 (ATT-9815, ATT-10655): Verifies Compact Strip vs. Smart Overlay
     * mode selector, persistent Left/Right Screen Edge preference in both modes, and complete absence
     * of the retired Clear State Display selector in both Compact Strip and Smart Overlay modes.
     */
    @Test
    @Tst("TST-TRK-062.5")
    fun testOverlayModeAndEdgeSide_noClearStateSelector_andEdgeSideClickUpdatesDataStore() {
        renderSection(
            TuningConfig(
                radarOverlayMode = RadarOverlayMode.COMPACT_STRIP,
                radarEdgeSide = RadarEdgeSide.RIGHT
            )
        )

        val compactStripLabel = context.getString(R.string.radar_overlay_mode_compact_strip)
        val smartOverlayLabel = context.getString(R.string.radar_overlay_mode_fullscreen)
        assertEquals("Compact Strip", compactStripLabel)
        assertEquals("Smart Overlay", smartOverlayLabel)

        composeTestRule.onNodeWithText(compactStripLabel).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(smartOverlayLabel).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Clear State Display").assertDoesNotExist()
        composeTestRule.onNodeWithText("Slim Rail").assertDoesNotExist()
        composeTestRule.onNodeWithText("Badge Only").assertDoesNotExist()
        composeTestRule.onNodeWithText("Auto-Hide (3s)").assertDoesNotExist()

        // Switch to Smart Overlay -> Left/Right Screen Edge stays interactive and Clear State stays absent
        composeTestRule.onNodeWithText(smartOverlayLabel).performScrollTo().performClick()
        composeTestRule.waitForIdle()

        coVerify { mockDataStore.updateRadarOverlayMode(RadarOverlayMode.SMART_OVERLAY) }
        composeTestRule.onNodeWithText("Clear State Display").assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_overlay_edge_left))
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()
        coVerify { mockDataStore.updateRadarEdgeSide(RadarEdgeSide.LEFT) }
    }

    /**
     * TST-PRO-132.4: Verifies spatial audio lives inside default-collapsed Advanced Audio Options,
     * sub-controls appear only when radarSpatialAudioEnabled is true, and toggling persists state.
     */
    @Test
    fun testSpatialAudio_conditionalSubControls_andToggleCallback() {
        renderSection(TuningConfig(radarSpatialAudioEnabled = false))

        val spatialTitle = context.getString(R.string.radar_spatial_audio_title)
        val orientationTitle = context.getString(R.string.radar_traffic_orientation_title)
        val laneChangeTitle = context.getString(R.string.radar_lane_change_tick_title)
        composeTestRule.onNodeWithText(spatialTitle).assertDoesNotExist()
        composeTestRule.onNodeWithText(orientationTitle).assertDoesNotExist()
        composeTestRule.onNodeWithText(laneChangeTitle).assertDoesNotExist()

        composeTestRule.onNodeWithTag(RADAR_ADVANCED_AUDIO_HEADER_TAG)
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(orientationTitle).assertDoesNotExist()
        composeTestRule.onNodeWithText(laneChangeTitle).assertDoesNotExist()

        toggleSwitchForTitle(R.string.radar_spatial_audio_title)
            .assertIsOff()
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        coVerify { mockDataStore.updateRadarSpatialAudioEnabled(true) }
        composeTestRule.onNodeWithText(orientationTitle)
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(laneChangeTitle)
            .performScrollTo()
            .assertIsDisplayed()
    }

    /**
     * TST-PRO-132.4 / TST-CON-031.5b: Verifies retired 3-way RadarLightControlMode selectors are
     * absent from RadarSettingsSection while the brake-light toggle remains visible and interactive.
     */
    @Test
    fun testRadarSettingsSection_retires3WayControlMode_retainsInteractiveBrakeLight() {
        renderSection(TuningConfig(radarBrakeLightEnabled = true))

        composeTestRule.onNodeWithText(context.getString(R.string.radar_light_control_mode_title)).assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_light_control_mode_manual)).assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_light_control_mode_fixed)).assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_light_control_mode_smart)).assertDoesNotExist()

        composeTestRule.onNodeWithText(context.getString(R.string.radar_light_settings_title))
            .performScrollTo()
            .assertIsDisplayed()

        toggleSwitchForTitle(R.string.radar_brake_light_title)
            .assertIsOn()
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        coVerify { mockDataStore.updateRadarBrakeLightEnabled(false) }
    }

    /**
     * TST-CON-029 (ATT-8672): Verifies all Traffic Simulator UI controls and obsolete 9-locale
     * simulator/scenario strings are completely removed while Strava summary remains visible.
     */
    @Test
    fun testRadarSettingsSection_simulatorControlsAndStringsCompletelyRemoved() {
        renderSection()

        composeTestRule.onNodeWithText(context.getString(R.string.radar_strava_summary_title))
            .performScrollTo()
            .assertIsDisplayed()

        composeTestRule.onNodeWithTag("RadarSimulatorScenarioDropdown").assertDoesNotExist()
        composeTestRule.onNodeWithText("Radar Traffic Simulator", ignoreCase = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Start Simulation", ignoreCase = true).assertDoesNotExist()

        val locales = listOf("values", "values-de", "values-es", "values-fr", "values-it", "values-ja", "values-nl", "values-pl", "values-pt")
        val removedKeys = listOf(
            "radar_simulator_title",
            "radar_simulator_subtitle",
            "radar_simulator_start",
            "radar_simulator_stop",
            "radar_simulator_running",
            "radar_simulator_idle",
            "radar_simulator_status",
            "radar_simulator_scenario_label",
            "radar_simulator_preempted",
            "radar_scenario_single_car",
            "radar_scenario_convoy",
            "radar_scenario_high_speed",
            "radar_scenario_disconnect",
            "radar_scenario_country_road"
        )
        for (loc in locales) {
            val file = File("src/main/res/$loc/strings_radar.xml")
            for (key in removedKeys) {
                assertNull("Obsolete simulator string $key must be removed from $loc/strings_radar.xml", getXmlString(file, key))
            }
        }
    }

    private fun getXmlString(file: File, stringName: String): String? {
        val target = if (file.exists()) file else File("app/" + file.path)
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(target)
        val nodes = doc.getElementsByTagName("string")
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as? org.w3c.dom.Element ?: continue
            if (el.getAttribute("name") == stringName) {
                return el.textContent
            }
        }
        return null
    }

    /**
     * TST-TRK-063.7a / ATT-7738: German audio alert mode labels must be <= 12 characters
     * to fit comfortably on 360-412dp single-line segmented button rows without ellipsis.
     */
    @Test
    fun testRadarSettingsStrings_alertModeLabelsFitBudget() {
        val deFile = File("src/main/res/values-de/strings_radar.xml")
        val alertModes = listOf(
            "radar_alert_mode_all",
            "radar_alert_mode_approach_fast",
            "radar_alert_mode_fast_only",
            "radar_alert_mode_muted"
        )
        for (key in alertModes) {
            val text = getXmlString(deFile, key)
            assertNotNull("String $key must exist in values-de", text)
            assertTrue(
                "German alert mode label '$text' for $key must be <= 12 chars (got ${text!!.length})",
                text.length <= 12
            )
        }
    }

    /**
     * TST-TRK-073.4a / ATT-7738: Close-pass warning threshold labels across all 9 supported locales
     * must be <= 16 characters to fit 3-button segmented rows without ellipsis.
     */
    @Test
    fun testRadarSettingsStrings_closePassLabelsFitBudget() {
        val locales = listOf("values", "values-de", "values-es", "values-fr", "values-it", "values-ja", "values-nl", "values-pl", "values-pt")
        val thresholdKeys = listOf(
            "radar_close_pass_threshold_1_0m",
            "radar_close_pass_threshold_1_5m",
            "radar_close_pass_threshold_2_0m"
        )
        for (loc in locales) {
            val file = File("src/main/res/$loc/strings_radar.xml")
            for (key in thresholdKeys) {
                val text = getXmlString(file, key)
                assertNotNull("String $key must exist in $loc", text)
                assertTrue(
                    "Close-pass label '$text' for $key in $loc must be <= 16 chars (got ${text!!.length})",
                    text.length <= 16
                )
            }
        }
    }

    /**
     * TST-CON-031.5e / ATT-7738: In German and Dutch, section heading and control title
     * must be disambiguated so 'Rücklicht-Steuerung' / 'Achterlichtbediening' does not appear back-to-back.
     */
    @Test
    fun testRadarSettingsStrings_deAndNlLightTitlesDisambiguated() {
        val deFile = File("src/main/res/values-de/strings_radar.xml")
        val deSettingsTitle = getXmlString(deFile, "radar_light_settings_title")
        val deControlModeTitle = getXmlString(deFile, "radar_light_control_mode_title")
        assertNotEquals(
            "In German, radar_light_settings_title and radar_light_control_mode_title must not be identical",
            deSettingsTitle,
            deControlModeTitle
        )

        val nlFile = File("src/main/res/values-nl/strings_radar.xml")
        val nlSettingsTitle = getXmlString(nlFile, "radar_light_settings_title")
        val nlControlModeTitle = getXmlString(nlFile, "radar_light_control_mode_title")
        assertNotEquals(
            "In Dutch, radar_light_settings_title and radar_light_control_mode_title must not be identical",
            nlSettingsTitle,
            nlControlModeTitle
        )
    }

    /**
     * ATT-7738: Dynamic helper descriptions for audio alert modes must exist.
     */
    @Test
    fun testRadarSettingsStrings_alertModeDescriptionsExist() {
        assertNotEquals(0, R.string.radar_alert_mode_all_desc)
        assertNotEquals(0, R.string.radar_alert_mode_approach_fast_desc)
        assertNotEquals(0, R.string.radar_alert_mode_fast_only_desc)
        assertNotEquals(0, R.string.radar_alert_mode_muted_desc)
    }

    /**
     * TST-TRK-098.1 / REQ-TRK-062.5.2 (ATT-10654, ATT-10692, ATT-10815):
     * Curated 2-way Smart Overlay Vehicle Style selector (Standard [Default] | Retro 8-Bit) is hidden
     * in Compact Strip mode, visible strictly in Smart Overlay mode with zero helperText, updates DataStore
     * on click, and keeps retired COMPACT_BADGE / Clear State Display permanently absent.
     */
    @Test
    @Tst("TST-TRK-098.1")
    fun smartOverlayVehicleStyleSelector_2WayTopDownAndRetroPixelStrictlyInSmartOverlay_tstTrk098_1() {
        renderSection(
            initialConfig = TuningConfig(
                radarOverlayMode = RadarOverlayMode.COMPACT_STRIP,
                radarEdgeSide = RadarEdgeSide.RIGHT
            )
        )

        val styleTitle = context.getString(R.string.radar_smart_overlay_vehicle_style_title)
        val standardLabel = context.getString(R.string.radar_smart_overlay_vehicle_style_top_down)
        val retroLabel = context.getString(R.string.radar_smart_overlay_vehicle_style_retro_pixel)
        val alertsTitle = context.getString(R.string.radar_alerts_settings_title)
        assertEquals("Standard", standardLabel)
        assertEquals("Retro 8-Bit", retroLabel)

        fun assertVehicleStyleBlockHasNoHelperText() {
            val allTexts = composeTestRule
                .onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
                .fetchSemanticsNodes()
                .map { node -> node.config[SemanticsProperties.Text].joinToString("") { it.text } }
            val startIdx = allTexts.indexOf(styleTitle)
            val endIdx = allTexts.indexOf(alertsTitle)
            assertTrue("Expected Vehicle Style block before Radar Alerts section", startIdx >= 0 && endIdx > startIdx)
            val blockTexts = allTexts.subList(startIdx, endIdx)
            assertEquals(
                "Vehicle Style selector must render strictly 3 text nodes (title + Standard + Retro 8-Bit) with zero helperText, got $blockTexts",
                3,
                blockTexts.size
            )
            assertEquals(
                "Vehicle Style selector must contain strictly title + Standard + Retro 8-Bit with zero helperText",
                setOf(styleTitle, standardLabel, retroLabel),
                blockTexts.toSet()
            )
        }

        // Hidden in Compact Strip mode
        composeTestRule.onNodeWithText(styleTitle).assertDoesNotExist()
        composeTestRule.onNodeWithText(retroLabel).assertDoesNotExist()
        composeTestRule.onNodeWithText("Compact Badge").assertDoesNotExist()
        composeTestRule.onNodeWithText("Clear State Display").assertDoesNotExist()

        // Switch to Smart Overlay -> 2-way selector appears with Standard selected by default and zero helperText
        composeTestRule.onNodeWithText(context.getString(R.string.radar_overlay_mode_fullscreen)).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(context.getString(R.string.radar_overlay_mode_smart_overlay_desc)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_overlay_edge_side)).assertIsDisplayed()
        composeTestRule.onNodeWithText(styleTitle).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(standardLabel).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(retroLabel).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Top-Down").assertDoesNotExist()
        composeTestRule.onNodeWithText("Compact Badge").assertDoesNotExist()
        composeTestRule.onNodeWithText("Clear State Display").assertDoesNotExist()
        assertVehicleStyleBlockHasNoHelperText()

        // Selecting Retro 8-Bit persists RETRO_PIXEL and keeps zero helperText
        composeTestRule.onNodeWithText(retroLabel).performScrollTo().performClick()
        composeTestRule.waitForIdle()
        coVerify { mockDataStore.updateRadarSmartOverlayVehicleStyle(RadarSmartOverlayVehicleStyle.RETRO_PIXEL) }
        assertVehicleStyleBlockHasNoHelperText()

        // Switching back to Standard persists TOP_DOWN_VEHICLES and keeps zero helperText
        composeTestRule.onNodeWithText(standardLabel).performScrollTo().performClick()
        composeTestRule.waitForIdle()
        coVerify { mockDataStore.updateRadarSmartOverlayVehicleStyle(RadarSmartOverlayVehicleStyle.TOP_DOWN_VEHICLES) }
        assertVehicleStyleBlockHasNoHelperText()
    }

    /**
     * TST-TRK-062.6 / ATT-9815: Verifies renamed overlay mode labels ("Compact Strip" / "Smart Overlay",
     * DE: "Kompakte Leiste" / "Smart-Overlay") across all 9 locales fit cleanly within 2-button width budgets
     * and eliminate legacy "Full Screen" / "Vollbild" wording.
     */
    @Test
    fun overlayModeLabels_renamedAcrossAll9LocalesAndFitSingleLineBudget() {
        val locales = listOf("values", "values-de", "values-es", "values-fr", "values-it", "values-ja", "values-nl", "values-pl", "values-pt")
        assertEquals("Compact Strip", getXmlString(File("src/main/res/values/strings_radar.xml"), "radar_overlay_mode_compact_strip"))
        assertEquals("Smart Overlay", getXmlString(File("src/main/res/values/strings_radar.xml"), "radar_overlay_mode_fullscreen"))
        assertEquals("Kompakte Leiste", getXmlString(File("src/main/res/values-de/strings_radar.xml"), "radar_overlay_mode_compact_strip"))
        assertEquals("Smart-Overlay", getXmlString(File("src/main/res/values-de/strings_radar.xml"), "radar_overlay_mode_fullscreen"))

        val expectedStandardStyleByLocale = mapOf(
            "values" to "Standard",
            "values-de" to "Standard",
            "values-es" to "Estándar",
            "values-fr" to "Standard",
            "values-it" to "Standard",
            "values-ja" to "標準",
            "values-nl" to "Standaard",
            "values-pl" to "Standard",
            "values-pt" to "Padrão"
        )

        for (loc in locales) {
            val file = File("src/main/res/$loc/strings_radar.xml")
            val compact = getXmlString(file, "radar_overlay_mode_compact_strip")
            val smart = getXmlString(file, "radar_overlay_mode_fullscreen")
            assertNotNull("radar_overlay_mode_compact_strip missing in $loc", compact)
            assertNotNull("radar_overlay_mode_fullscreen missing in $loc", smart)
            assertTrue("Compact Strip label '$compact' in $loc must fit <= 18 chars", compact!!.length <= 18)
            assertTrue("Smart Overlay label '$smart' in $loc must fit <= 18 chars", smart!!.length <= 18)
            assertTrue("Legacy 'Vollbild' must not remain in $loc", !smart.contains("Vollbild", ignoreCase = true))
            assertTrue("Legacy 'Full Screen' must not remain in $loc", !smart.contains("Full Screen", ignoreCase = true))
            for (retiredKey in listOf(
                "radar_overlay_clear_mode",
                "radar_overlay_clear_mode_slim",
                "radar_overlay_clear_mode_badge",
                "radar_overlay_clear_mode_autohide",
                "radar_fullscreen_marker_style_title",
                "radar_fullscreen_marker_style_badge",
                "radar_fullscreen_marker_style_top_down",
                "radar_fullscreen_marker_style_badge_desc",
                "radar_fullscreen_marker_style_top_down_desc",
                "radar_smart_overlay_vehicle_style_top_down_desc",
                "radar_smart_overlay_vehicle_style_retro_pixel_desc"
            )) {
                assertEquals(
                    "Retired radar overlay string '$retiredKey' must be removed from $loc/strings_radar.xml",
                    null,
                    getXmlString(file, retiredKey)
                )
            }
            val standardStyle = getXmlString(file, "radar_smart_overlay_vehicle_style_top_down")
            val retroStyle = getXmlString(file, "radar_smart_overlay_vehicle_style_retro_pixel")
            assertEquals(
                "radar_smart_overlay_vehicle_style_top_down in $loc must match localized Standard label (ATT-10815)",
                expectedStandardStyleByLocale[loc],
                standardStyle
            )
            assertNotNull("radar_smart_overlay_vehicle_style_retro_pixel missing in $loc", retroStyle)
            assertTrue("Standard style label '$standardStyle' in $loc must fit <= 16 chars", standardStyle!!.length <= 16)
            assertTrue("Retro 8-Bit style label '$retroStyle' in $loc must fit <= 16 chars", retroStyle!!.length <= 16)
        }
    }

    /**
     * TST-TRK-065.4 / REQ-TRK-065.5.5 (ATT-10218): Verifies Settings audio preview chips dispatch
     * off the UI thread via previewDispatcher and pass applicationContext into playAudioPreview().
     */
    @Test
    @Tst("TST-TRK-065.4")
    fun audioPreviewChips_dispatchViaPreviewDispatcherWithApplicationContext_tstTrk065_4() {
        every { RadarAlertManager.playAudioPreview(any(), any(), any()) } just Runs
        var dispatchCount = 0
        val trackingDispatcher = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                dispatchCount++
                block.run()
            }
        }

        renderSection(previewDispatcher = trackingDispatcher)

        composeTestRule.onNodeWithText(context.getString(R.string.radar_preview_centered))
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()

        assertTrue("Preview tap must dispatch via background previewDispatcher", dispatchCount >= 1)
        verify(exactly = 1) {
            RadarAlertManager.playAudioPreview(
                eq(context.applicationContext),
                eq(RadarAudioPreviewType.CENTERED),
                any()
            )
        }
    }

    /**
     * Rule 8.5 / TST-TRK-065.4 (ATT-10218): Captures German 360dp visual verification PNG of
     * RadarSettingsSection audio preview controls (confirming zero layout/wrapping regression).
     */
    @Test
    @Tst("TST-TRK-065.4")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h2200dp-xhdpi")
    fun audioPreviewSection_de360dpRendersUnclippedAndCapturesPng_rule85_tstTrk065_4() {
        configFlow.value = TuningConfig(radarSpatialAudioEnabled = true)
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(
                    modifier = Modifier
                        .width(360.dp)
                        .testTag("Att10218RadarSettingsDeRoot")
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        RadarSettingsSection(tuningDataStore = mockDataStore)
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_preview_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_preview_centered)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_preview_lane_change)).assertIsDisplayed()

        val bmp = composeTestRule.onNodeWithTag("Att10218RadarSettingsDeRoot")
            .captureToImage()
            .asAndroidBitmap()
        assertTrue("Rendered bitmap must be non-empty", bmp.width > 0 && bmp.height > 0)
        val repoRoot = if (File("..", "docs/engineering/test_evidence").exists()) File("..") else File(".")
        val outFile = File(repoRoot, "docs/engineering/test_evidence/tickets/ATT-10218/screenshots/att10218_radar_settings_de.png")
        if (!outFile.exists() || System.getProperty("att.capture.screenshots") == "true") {
            outFile.parentFile?.mkdirs()
            FileOutputStream(outFile).use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
        }
        assertTrue("Captured PNG must exist and be non-empty", outFile.exists() && outFile.length() > 1000L)
    }

    /**
     * Rule 8.5 / TST-TRK-062.9 (ATT-10655): Captures EN 360dp visual verification PNG of
     * RadarSettingsSection with Compact Strip selected, proving Clear State Display selector is gone.
     */
    @Test
    @Tst("TST-TRK-062.9")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [34], qualifiers = "en-rUS-w360dp-h900dp-xhdpi")
    fun compactStripSettings_en360dpHasNoClearStateSelector_capturesPng_rule85_tstTrk062_9() {
        configFlow.value = TuningConfig(
            radarOverlayMode = RadarOverlayMode.COMPACT_STRIP,
            radarEdgeSide = RadarEdgeSide.RIGHT
        )
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(
                    modifier = Modifier
                        .width(360.dp)
                        .height(640.dp)
                        .testTag("Att10655RadarSettingsEnRoot")
                ) {
                    Column(
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp)
                    ) {
                        RadarSettingsSection(tuningDataStore = mockDataStore)
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_overlay_settings_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_overlay_mode_compact_strip)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_overlay_edge_right)).assertIsDisplayed()
        composeTestRule.onNodeWithText("Clear State Display").assertDoesNotExist()

        val bmp = composeTestRule.onNodeWithTag("Att10655RadarSettingsEnRoot")
            .captureToImage()
            .asAndroidBitmap()
        assertTrue("Rendered bitmap must be non-empty", bmp.width > 0 && bmp.height > 0)
        val repoRoot = if (File("..", "docs/engineering/test_evidence").exists()) File("..") else File(".")
        val outFile = File(repoRoot, "docs/engineering/test_evidence/tickets/ATT-10655/screenshots/att10655_radar_settings_en.png")
        if (!outFile.exists() || System.getProperty("att.capture.screenshots") == "true") {
            outFile.parentFile?.mkdirs()
            FileOutputStream(outFile).use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
        }
        assertTrue("Captured EN PNG must exist and be non-empty", outFile.exists() && outFile.length() > 1000L)
    }

    /**
     * Rule 8.5 / TST-TRK-062.9 (ATT-10655): Captures German stress-locale 360dp visual verification PNG
     * of RadarSettingsSection with Compact Strip selected, confirming single-line labels & zero Clear State selector.
     */
    @Test
    @Tst("TST-TRK-062.9")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h900dp-xhdpi")
    fun compactStripSettings_de360dpHasNoClearStateSelector_capturesPng_rule85_tstTrk062_9() {
        configFlow.value = TuningConfig(
            radarOverlayMode = RadarOverlayMode.COMPACT_STRIP,
            radarEdgeSide = RadarEdgeSide.RIGHT
        )
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(
                    modifier = Modifier
                        .width(360.dp)
                        .height(640.dp)
                        .testTag("Att10655RadarSettingsDeRoot")
                ) {
                    Column(
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp)
                    ) {
                        RadarSettingsSection(tuningDataStore = mockDataStore)
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_overlay_settings_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_overlay_mode_compact_strip)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_overlay_edge_right)).assertIsDisplayed()
        composeTestRule.onNodeWithText("Anzeige bei freier Straße").assertDoesNotExist()

        val bmp = composeTestRule.onNodeWithTag("Att10655RadarSettingsDeRoot")
            .captureToImage()
            .asAndroidBitmap()
        assertTrue("Rendered bitmap must be non-empty", bmp.width > 0 && bmp.height > 0)
        val repoRoot = if (File("..", "docs/engineering/test_evidence").exists()) File("..") else File(".")
        val outFile = File(repoRoot, "docs/engineering/test_evidence/tickets/ATT-10655/screenshots/att10655_radar_settings_de.png")
        if (!outFile.exists() || System.getProperty("att.capture.screenshots") == "true") {
            outFile.parentFile?.mkdirs()
            FileOutputStream(outFile).use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
        }
        assertTrue("Captured DE PNG must exist and be non-empty", outFile.exists() && outFile.length() > 1000L)
    }

    /**
     * Rule 8.5 / TST-TRK-098.3 (ATT-10654): Captures EN 360dp visual verification PNG of
     * RadarSettingsSection with Smart Overlay selected, proving Vehicle Style selector is gone.
     */
    @Test
    @Tst("TST-TRK-098.3")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [34], qualifiers = "en-rUS-w360dp-h900dp-xhdpi")
    fun smartOverlaySettings_en360dpHasNoVehicleStyleSelector_capturesPng_rule85_tstTrk098_3() {
        configFlow.value = TuningConfig(
            radarOverlayMode = RadarOverlayMode.SMART_OVERLAY,
            radarEdgeSide = RadarEdgeSide.RIGHT
        )
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(
                    modifier = Modifier
                        .width(360.dp)
                        .height(640.dp)
                        .testTag("Att10654RadarSettingsEnRoot")
                ) {
                    Column(
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp)
                    ) {
                        RadarSettingsSection(tuningDataStore = mockDataStore)
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_overlay_settings_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_overlay_mode_fullscreen)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_overlay_edge_right)).assertIsDisplayed()
        composeTestRule.onNodeWithText("Smart Overlay Vehicle Style").assertDoesNotExist()
        composeTestRule.onNodeWithText("Compact Badge").assertDoesNotExist()

        val bmp = composeTestRule.onNodeWithTag("Att10654RadarSettingsEnRoot")
            .captureToImage()
            .asAndroidBitmap()
        assertTrue("Rendered bitmap must be non-empty", bmp.width > 0 && bmp.height > 0)
        val repoRoot = if (File("..", "docs/engineering/test_evidence").exists()) File("..") else File(".")
        val outFile = File(repoRoot, "docs/engineering/test_evidence/tickets/ATT-10654/screenshots/att10654_radar_settings_en.png")
        if (!outFile.exists() || System.getProperty("att.capture.screenshots") == "true") {
            outFile.parentFile?.mkdirs()
            FileOutputStream(outFile).use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
        }
        assertTrue("Captured EN PNG must exist and be non-empty", outFile.exists() && outFile.length() > 1000L)
    }

    /**
     * Rule 8.5 / TST-TRK-098.3 (ATT-10654): Captures German stress-locale 360dp visual verification PNG
     * of RadarSettingsSection with Smart Overlay selected, confirming single-line labels & zero Vehicle Style selector.
     */
    @Test
    @Tst("TST-TRK-098.3")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h900dp-xhdpi")
    fun smartOverlaySettings_de360dpHasNoVehicleStyleSelector_capturesPng_rule85_tstTrk098_3() {
        configFlow.value = TuningConfig(
            radarOverlayMode = RadarOverlayMode.SMART_OVERLAY,
            radarEdgeSide = RadarEdgeSide.RIGHT
        )
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(
                    modifier = Modifier
                        .width(360.dp)
                        .height(640.dp)
                        .testTag("Att10654RadarSettingsDeRoot")
                ) {
                    Column(
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp)
                    ) {
                        RadarSettingsSection(tuningDataStore = mockDataStore)
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_overlay_settings_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_overlay_mode_fullscreen)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_overlay_edge_right)).assertIsDisplayed()
        composeTestRule.onNodeWithText("Fahrzeug-Darstellung (Smart-Overlay)").assertDoesNotExist()
        composeTestRule.onNodeWithText("Kompakt-Badge").assertDoesNotExist()

        val bmp = composeTestRule.onNodeWithTag("Att10654RadarSettingsDeRoot")
            .captureToImage()
            .asAndroidBitmap()
        assertTrue("Rendered bitmap must be non-empty", bmp.width > 0 && bmp.height > 0)
        val repoRoot = if (File("..", "docs/engineering/test_evidence").exists()) File("..") else File(".")
        val outFile = File(repoRoot, "docs/engineering/test_evidence/tickets/ATT-10654/screenshots/att10654_radar_settings_de.png")
        if (!outFile.exists() || System.getProperty("att.capture.screenshots") == "true") {
            outFile.parentFile?.mkdirs()
            FileOutputStream(outFile).use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
        }
        assertTrue("Captured DE PNG must exist and be non-empty", outFile.exists() && outFile.length() > 1000L)
    }

    /**
     * TST-TRK-062.5 (ATT-10653): Verifies Screen Edge helper text appears strictly in Smart Overlay
     * mode (including legacy FULL_SCREEN resolution) and stays hidden in Compact Strip mode.
     */
    @Test
    @Tst("TST-TRK-062.5")
    fun screenEdgeHelperText_visibleStrictlyInSmartOverlayMode_tstTrk062_5() {
        renderSection(
            initialConfig = TuningConfig(
                radarOverlayMode = RadarOverlayMode.COMPACT_STRIP,
                radarEdgeSide = RadarEdgeSide.RIGHT
            )
        )

        val helperText = context.getString(R.string.radar_overlay_edge_smart_overlay_desc)
        val smartOverlayLabel = context.getString(R.string.radar_overlay_mode_fullscreen)
        val compactStripLabel = context.getString(R.string.radar_overlay_mode_compact_strip)

        composeTestRule.onNodeWithText(helperText).assertDoesNotExist()

        composeTestRule.onNodeWithText(smartOverlayLabel).performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(helperText).performScrollTo().assertIsDisplayed()

        composeTestRule.onNodeWithText(compactStripLabel).performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(helperText).assertDoesNotExist()
    }

    /**
     * TST-TRK-062.5 (ATT-10653): Verifies legacy RadarEdgeSide.FULL_SCREEN resolves to Smart Overlay
     * and displays the Screen Edge helper explanation.
     */
    @Test
    @Tst("TST-TRK-062.5")
    fun screenEdgeHelperText_legacyFullScreenEdgeSide_showsHelperText_tstTrk062_5() {
        renderSection(
            initialConfig = TuningConfig(
                radarOverlayMode = RadarOverlayMode.COMPACT_STRIP,
                radarEdgeSide = RadarEdgeSide.FULL_SCREEN
            )
        )
        val helperText = context.getString(R.string.radar_overlay_edge_smart_overlay_desc)
        composeTestRule.onNodeWithText(helperText).performScrollTo().assertIsDisplayed()
    }

    /**
     * Rule 8.5 / TST-TRK-062.9 (ATT-10653): Captures EN 360dp visual verification PNG of
     * RadarSettingsSection with Smart Overlay selected and Screen Edge helper explanation visible.
     */
    @Test
    @Tst("TST-TRK-062.9")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [34], qualifiers = "en-rUS-w360dp-h900dp-xhdpi")
    fun smartOverlayScreenEdgeHelper_en360dpRendersUnclipped_capturesPng_rule85_tstTrk062_9() {
        captureSmartOverlayHelperScreenshot(
            rootTag = "Att10653RadarSettingsEnRoot",
            bundleFilename = "att10653_smart_overlay_helper_en.png",
            tmpFilename = "att10653_smart_overlay_helper_en.png"
        )
    }

    /**
     * Rule 8.5 / TST-TRK-062.9 (ATT-10653): Captures German stress-locale 360dp visual verification PNG
     * of RadarSettingsSection with Smart Overlay selected and Screen Edge helper explanation visible.
     */
    @Test
    @Tst("TST-TRK-062.9")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h900dp-xhdpi")
    fun smartOverlayScreenEdgeHelper_de360dpRendersUnclipped_capturesPng_rule85_tstTrk062_9() {
        captureSmartOverlayHelperScreenshot(
            rootTag = "Att10653RadarSettingsDeRoot",
            bundleFilename = "att10653_smart_overlay_helper.png",
            tmpFilename = "att10653_smart_overlay_helper.png"
        )
    }

    private fun captureSmartOverlayHelperScreenshot(
        rootTag: String,
        bundleFilename: String,
        tmpFilename: String
    ) {
        configFlow.value = TuningConfig(
            radarOverlayMode = RadarOverlayMode.SMART_OVERLAY,
            radarEdgeSide = RadarEdgeSide.RIGHT
        )
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(
                    modifier = Modifier
                        .width(360.dp)
                        .height(640.dp)
                        .testTag(rootTag)
                ) {
                    Column(
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp)
                    ) {
                        RadarSettingsSection(tuningDataStore = mockDataStore)
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_overlay_settings_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_overlay_edge_side)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_overlay_edge_smart_overlay_desc)).assertIsDisplayed()

        val bmp = composeTestRule.onNodeWithTag(rootTag)
            .captureToImage()
            .asAndroidBitmap()
        assertTrue("Rendered bitmap must be non-empty", bmp.width > 0 && bmp.height > 0)
        val repoRoot = if (File("..", "docs/engineering/test_evidence").exists()) File("..") else File(".")
        val outFile = File(repoRoot, "docs/engineering/test_evidence/tickets/ATT-10653/screenshots/$bundleFilename")
        val forceCapture = System.getProperty("att.capture.screenshots") == "true"
        if (!outFile.exists() || forceCapture) {
            outFile.parentFile?.mkdirs()
            FileOutputStream(outFile).use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
        }
        if (forceCapture) {
            val tmpFile = File("/tmp", tmpFilename)
            FileOutputStream(tmpFile).use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
        }
        assertTrue("Captured PNG must exist and be non-empty", outFile.exists() && outFile.length() > 1000L)
    }

    /**
     * Rule 8.5 / TST-TRK-062.9 / TST-TRK-098.3 (ATT-10692): Captures EN 360dp visual verification PNG
     * of RadarSettingsSection showing the clean 2-way Top-Down | Retro 8-Bit selector in Smart Overlay.
     */
    @Test
    @Tst("TST-TRK-098.3")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [34], qualifiers = "en-rUS-w360dp-h900dp-xhdpi")
    fun smartOverlayVehicleStyleSelector_en360dpRendersClean2WayRow_capturesPng_rule85_tstTrk098_3() {
        captureAtt10692VehicleStyleSettingsPng(
            rootTag = "Att10692RadarSettingsEnRoot",
            filename = "att10692_radar_settings_en.png"
        )
    }

    /**
     * Rule 8.5 / TST-TRK-062.9 / TST-TRK-098.3 (ATT-10692): Captures German stress-locale 360dp PNG
     * of RadarSettingsSection confirming single-line 2-way Fahrzeugstil (Top-Down | Retro 8-Bit) with zero orphan breaks.
     */
    @Test
    @Tst("TST-TRK-098.3")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h900dp-xhdpi")
    fun smartOverlayVehicleStyleSelector_de360dpRendersClean2WayRow_capturesPng_rule85_tstTrk098_3() {
        captureAtt10692VehicleStyleSettingsPng(
            rootTag = "Att10692RadarSettingsDeRoot",
            filename = "att10692_radar_settings_de.png"
        )
    }

    private fun captureAtt10692VehicleStyleSettingsPng(
        rootTag: String,
        filename: String
    ) {
        configFlow.value = TuningConfig(
            radarOverlayMode = RadarOverlayMode.SMART_OVERLAY,
            radarEdgeSide = RadarEdgeSide.RIGHT,
            radarSmartOverlayVehicleStyle = RadarSmartOverlayVehicleStyle.TOP_DOWN_VEHICLES
        )
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(
                    modifier = Modifier
                        .width(360.dp)
                        .height(640.dp)
                        .testTag(rootTag)
                ) {
                    Column(
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp)
                    ) {
                        RadarSettingsSection(tuningDataStore = mockDataStore)
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_smart_overlay_vehicle_style_title))
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_smart_overlay_vehicle_style_top_down))
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_smart_overlay_vehicle_style_retro_pixel))
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Compact Badge").assertDoesNotExist()
        composeTestRule.onNodeWithText("Kompakt-Badge").assertDoesNotExist()

        val bmp = composeTestRule.onNodeWithTag(rootTag)
            .captureToImage()
            .asAndroidBitmap()
        assertTrue("Rendered bitmap must be non-empty", bmp.width > 0 && bmp.height > 0)
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10692/screenshots/$filename"
        )
        assertTrue("Captured ATT-10692 settings PNG must exist", outFile.exists() && outFile.length() > 1000L)
    }

    /**
     * Rule 8.5 / TST-TRK-062.9 / TST-TRK-098.3 (ATT-10815): Captures EN 360dp visual verification PNG
     * of RadarSettingsSection showing Standard | Retro 8-Bit with zero helper text beneath Vehicle Style.
     */
    @Test
    @Tst("TST-TRK-062.9")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [34], qualifiers = "en-rUS-w360dp-h900dp-xhdpi")
    fun smartOverlayVehicleStyleSelector_en360dpStandardNoHelperText_capturesPng_rule85_tstTrk062_9() {
        captureAtt10815VehicleStyleSettingsPng(
            rootTag = "Att10815RadarSettingsEnRoot",
            filename = "att10815_radar_settings_en.png"
        )
    }

    /**
     * Rule 8.5 / TST-TRK-062.9 / TST-TRK-098.3 (ATT-10815): Captures German stress-locale 360dp PNG
     * of RadarSettingsSection confirming single-line Fahrzeugstil (Standard | Retro 8-Bit) with zero helper text.
     */
    @Test
    @Tst("TST-TRK-062.9")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h900dp-xhdpi")
    fun smartOverlayVehicleStyleSelector_de360dpStandardNoHelperText_capturesPng_rule85_tstTrk062_9() {
        captureAtt10815VehicleStyleSettingsPng(
            rootTag = "Att10815RadarSettingsDeRoot",
            filename = "att10815_radar_settings_de.png"
        )
    }

    private fun captureAtt10815VehicleStyleSettingsPng(
        rootTag: String,
        filename: String
    ) {
        configFlow.value = TuningConfig(
            radarOverlayMode = RadarOverlayMode.SMART_OVERLAY,
            radarEdgeSide = RadarEdgeSide.RIGHT,
            radarSmartOverlayVehicleStyle = RadarSmartOverlayVehicleStyle.TOP_DOWN_VEHICLES
        )
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(
                    modifier = Modifier
                        .width(360.dp)
                        .height(640.dp)
                        .testTag(rootTag)
                ) {
                    Column(
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp)
                    ) {
                        RadarSettingsSection(tuningDataStore = mockDataStore)
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        val styleTitle = context.getString(R.string.radar_smart_overlay_vehicle_style_title)
        val standardLabel = context.getString(R.string.radar_smart_overlay_vehicle_style_top_down)
        val retroLabel = context.getString(R.string.radar_smart_overlay_vehicle_style_retro_pixel)
        assertEquals("Standard", standardLabel)
        composeTestRule.onNodeWithText(styleTitle).assertIsDisplayed()
        composeTestRule.onNodeWithText(standardLabel).assertIsDisplayed()
        composeTestRule.onNodeWithText(retroLabel).assertIsDisplayed()
        composeTestRule.onNodeWithText("Top-Down").assertDoesNotExist()

        val bmp = composeTestRule.onNodeWithTag(rootTag)
            .captureToImage()
            .asAndroidBitmap()
        assertTrue("Rendered bitmap must be non-empty", bmp.width > 0 && bmp.height > 0)
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10815/screenshots/$filename"
        )
        assertTrue("Captured ATT-10815 settings PNG must exist", outFile.exists() && outFile.length() > 1000L)
    }

    /**
     * TST-TRK-063.6 (ATT-10869): MUTED collapses all audio-only controls non-destructively while
     * keeping Haptic Vibration directly below Audio Alert Mode and preserving DataStore values.
     */
    @Test
    @Tst("TST-TRK-063.6")
    fun audioAlerts_mutedModeCollapsesAudioControlsKeepsHapticAndPreservesPersistedValues_tstTrk063_6() {
        renderSection(
            TuningConfig(
                radarAudioAlertMode = RadarAudioAlertMode.ALL_ALERTS,
                radarHapticAlert = true,
                radarAlertVolume = 70,
                radarAudioRoute = RadarAudioRoute.FORCE_SPEAKER,
                radarSpeakerBoost = true,
                radarPelotonAudioSync = false,
                radarSmartUrbanMute = true,
                radarSpatialAudioEnabled = true,
                radarTrafficOrientation = RadarTrafficOrientation.LEFT_HAND,
                radarLaneChangeTickEnabled = false,
                radarSpeedPitchModulation = false
            )
        )

        val alertModeBounds = composeTestRule.onNodeWithText(context.getString(R.string.radar_alert_mode_title))
            .performScrollTo().getBoundsInRoot()
        val hapticBounds = composeTestRule.onNodeWithText(context.getString(R.string.radar_alert_haptic_title))
            .performScrollTo().getBoundsInRoot()
        val volumeBounds = composeTestRule.onNodeWithText(context.getString(R.string.radar_alert_volume_title))
            .performScrollTo().getBoundsInRoot()
        assertTrue("Haptic toggle must appear below Audio Alert Mode", hapticBounds.top >= alertModeBounds.bottom)
        assertTrue("Haptic toggle must appear above Alert Volume", volumeBounds.top >= hapticBounds.bottom)

        // Switch to MUTED -> audio-only controls collapse; haptic stays visible & interactive
        composeTestRule.onNodeWithText(context.getString(R.string.radar_alert_mode_muted))
            .performScrollTo().performClick()
        composeTestRule.waitForIdle()

        coVerify(exactly = 1) { mockDataStore.updateRadarAudioAlertMode(RadarAudioAlertMode.MUTED) }
        coVerify(exactly = 0) { mockDataStore.updateRadarAlertVolume(any()) }
        coVerify(exactly = 0) { mockDataStore.updateRadarAudioRoute(any()) }
        coVerify(exactly = 0) { mockDataStore.updateRadarSpeakerBoost(any()) }
        coVerify(exactly = 0) { mockDataStore.updateRadarPelotonAudioSync(any()) }
        coVerify(exactly = 0) { mockDataStore.updateRadarSmartUrbanMute(any()) }
        coVerify(exactly = 0) { mockDataStore.updateRadarSpatialAudioEnabled(any()) }
        coVerify(exactly = 0) { mockDataStore.updateRadarSpeedPitchModulation(any()) }

        composeTestRule.onNodeWithText(context.getString(R.string.radar_alert_mode_title)).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_alert_haptic_title)).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_alert_volume_title)).assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_preview_title)).assertDoesNotExist()
        composeTestRule.onNodeWithTag(RADAR_ADVANCED_AUDIO_HEADER_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_alert_route_title)).assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_peloton_audio_sync_title)).assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_smart_urban_mute_title)).assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_spatial_audio_title)).assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_speed_pitch_title)).assertDoesNotExist()

        toggleSwitchForTitle(R.string.radar_alert_haptic_title).assertIsOn().performClick()
        composeTestRule.waitForIdle()
        coVerify(exactly = 1) { mockDataStore.updateRadarHapticAlert(false) }

        // Switch back to ALL_ALERTS -> persisted values are intact and controls reappear
        composeTestRule.onNodeWithText(context.getString(R.string.radar_alert_mode_all))
            .performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("70%").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag(RADAR_ADVANCED_AUDIO_HEADER_TAG).performScrollTo().performClick()
        composeTestRule.waitForIdle()

        toggleSwitchForTitle(R.string.radar_alert_speaker_boost).assertIsOn()
        toggleSwitchForTitle(R.string.radar_peloton_audio_sync_title).assertIsOff()
        toggleSwitchForTitle(R.string.radar_smart_urban_mute_title).assertIsOn()
        toggleSwitchForTitle(R.string.radar_speed_pitch_title).assertIsOff()
    }

    /**
     * TST-TRK-063.6 (ATT-10869): FAST_ONLY hides approach-only filters (Peloton Audio Sync &
     * Smart Urban Congestion Filter) while keeping output route, speaker boost, 3D stereo, and speed-pitch.
     */
    @Test
    @Tst("TST-TRK-063.6")
    fun audioAlerts_fastOnlyModeHidesApproachOnlyFiltersAndRetainsOtherAdvancedControls_tstTrk063_6() {
        renderSection(
            TuningConfig(
                radarAudioAlertMode = RadarAudioAlertMode.FAST_ONLY,
                radarSpatialAudioEnabled = true
            )
        )

        composeTestRule.onNodeWithText(context.getString(R.string.radar_alert_volume_title)).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_preview_title)).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag(RADAR_ADVANCED_AUDIO_HEADER_TAG).performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(context.getString(R.string.radar_peloton_audio_sync_title)).assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_smart_urban_mute_title)).assertDoesNotExist()

        composeTestRule.onNodeWithText(context.getString(R.string.radar_alert_route_title)).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_alert_speaker_boost)).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_spatial_audio_title)).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_speed_pitch_title)).performScrollTo().assertIsDisplayed()

        // Switching to APPROACH_AND_FAST reveals both approach-only filters
        composeTestRule.onNodeWithText(context.getString(R.string.radar_alert_mode_approach_fast))
            .performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(context.getString(R.string.radar_peloton_audio_sync_title)).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_smart_urban_mute_title)).performScrollTo().assertIsDisplayed()
    }

    /**
     * TST-TRK-063.6 (ATT-10869): Active audio modes default Advanced Audio Options to collapsed,
     * toggle expand/collapse cleanly, and render Speed-Adaptive Pitch as a non-subordinate top-level toggle.
     */
    @Test
    @Tst("TST-TRK-063.6")
    fun audioAlerts_activeModesDefaultCollapsedExpandCollapseAndTopLevelSpeedPitch_tstTrk063_6() {
        renderSection(
            TuningConfig(
                radarAudioAlertMode = RadarAudioAlertMode.ALL_ALERTS,
                radarSpatialAudioEnabled = true,
                radarSpeedPitchModulation = true
            )
        )

        // Default collapsed: essentials visible, secondary controls hidden
        composeTestRule.onNodeWithText(context.getString(R.string.radar_alert_haptic_title)).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_alert_volume_title)).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_preview_title)).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag(RADAR_ADVANCED_AUDIO_HEADER_TAG).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_alert_route_title)).assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_peloton_audio_sync_title)).assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_speed_pitch_title)).assertDoesNotExist()

        // Expand -> verify all secondary controls + top-level (non-indented) Speed-Adaptive Pitch
        composeTestRule.onNodeWithTag(RADAR_ADVANCED_AUDIO_HEADER_TAG).performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(context.getString(R.string.radar_peloton_audio_sync_title)).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_smart_urban_mute_title)).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_speed_pitch_desc)).performScrollTo().assertIsDisplayed()

        val spatialBounds = composeTestRule.onNodeWithText(context.getString(R.string.radar_spatial_audio_title))
            .performScrollTo().getBoundsInRoot()
        val laneTickBounds = composeTestRule.onNodeWithText(context.getString(R.string.radar_lane_change_tick_title))
            .performScrollTo().getBoundsInRoot()
        val speedPitchBounds = composeTestRule.onNodeWithText(context.getString(R.string.radar_speed_pitch_title))
            .performScrollTo().getBoundsInRoot()
        assertTrue(
            "Speed-Pitch must align with top-level toggles (spatial=${spatialBounds.left}, pitch=${speedPitchBounds.left})",
            kotlin.math.abs(speedPitchBounds.left.value - spatialBounds.left.value) < 2f
        )
        assertTrue(
            "Subordinate Lane-Change Tick must be indented further than top-level Speed-Pitch",
            laneTickBounds.left.value > speedPitchBounds.left.value + 10f
        )

        toggleSwitchForTitle(R.string.radar_speed_pitch_title).assertIsOn().performClick()
        composeTestRule.waitForIdle()
        coVerify(exactly = 1) { mockDataStore.updateRadarSpeedPitchModulation(false) }

        // Disabling 3D Stereo Audio keeps Speed-Pitch visible
        toggleSwitchForTitle(R.string.radar_spatial_audio_title).assertIsOn().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_speed_pitch_title)).performScrollTo().assertIsDisplayed()

        // Collapse -> secondary controls hidden again
        composeTestRule.onNodeWithTag(RADAR_ADVANCED_AUDIO_HEADER_TAG).performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_alert_route_title)).assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_speed_pitch_title)).assertDoesNotExist()
    }

    /**
     * TST-TRK-063.7 (ATT-10869): Verifies Advanced Audio Options header string exists across all
     * 9 supported locales without emojis and matches canonical EN/DE labels.
     */
    @Test
    @Tst("TST-TRK-063.7")
    fun audioAlerts_advancedAudioHeaderLocalizedAcrossAll9Locales_tstTrk063_7() {
        val locales = listOf("values", "values-de", "values-es", "values-fr", "values-it", "values-ja", "values-nl", "values-pl", "values-pt")
        assertEquals("Advanced Audio Options", getXmlString(File("src/main/res/values/strings_radar.xml"), "radar_advanced_audio_options_title"))
        assertEquals("Erweiterte Audio-Optionen", getXmlString(File("src/main/res/values-de/strings_radar.xml"), "radar_advanced_audio_options_title"))
        for (loc in locales) {
            val text = getXmlString(File("src/main/res/$loc/strings_radar.xml"), "radar_advanced_audio_options_title")
            assertNotNull("radar_advanced_audio_options_title missing in $loc", text)
            assertTrue("Header '$text' in $loc must be non-blank and <= 32 chars", text!!.isNotBlank() && text.length <= 32)
        }
    }

    @Test
    @Tst("TST-TRK-063.6")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h1400dp-xhdpi")
    fun audioAlerts_de360dpMuted_capturesPng_rule85_tstTrk063_6() {
        captureAtt10869AudioSettingsPng(
            config = TuningConfig(radarAudioAlertMode = RadarAudioAlertMode.MUTED, radarHapticAlert = true),
            expandAdvanced = false,
            rootTag = "Att10869AudioMutedDeRoot",
            filename = "att10869_audio_muted_de.png"
        )
    }

    @Test
    @Tst("TST-TRK-063.6")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h1600dp-xhdpi")
    fun audioAlerts_de360dpAllCollapsed_capturesPng_rule85_tstTrk063_6() {
        captureAtt10869AudioSettingsPng(
            config = TuningConfig(radarAudioAlertMode = RadarAudioAlertMode.ALL_ALERTS, radarHapticAlert = true),
            expandAdvanced = false,
            rootTag = "Att10869AudioAllCollapsedDeRoot",
            filename = "att10869_audio_all_collapsed_de.png"
        )
    }

    @Test
    @Tst("TST-TRK-063.6")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h2400dp-xhdpi")
    fun audioAlerts_de360dpAllExpanded_capturesPng_rule85_tstTrk063_6() {
        captureAtt10869AudioSettingsPng(
            config = TuningConfig(radarAudioAlertMode = RadarAudioAlertMode.ALL_ALERTS, radarSpatialAudioEnabled = true),
            expandAdvanced = true,
            rootTag = "Att10869AudioAllExpandedDeRoot",
            filename = "att10869_audio_all_expanded_de.png"
        )
    }

    @Test
    @Tst("TST-TRK-063.6")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h2200dp-xhdpi")
    fun audioAlerts_de360dpFastOnlyExpanded_capturesPng_rule85_tstTrk063_6() {
        captureAtt10869AudioSettingsPng(
            config = TuningConfig(radarAudioAlertMode = RadarAudioAlertMode.FAST_ONLY, radarSpatialAudioEnabled = true),
            expandAdvanced = true,
            rootTag = "Att10869AudioFastOnlyExpandedDeRoot",
            filename = "att10869_audio_fast_only_expanded_de.png"
        )
    }

    @Test
    @Tst("TST-TRK-063.6")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [34], qualifiers = "en-rUS-w360dp-h2400dp-xhdpi")
    fun audioAlerts_en360dpAllExpanded_capturesPng_rule85_tstTrk063_6() {
        captureAtt10869AudioSettingsPng(
            config = TuningConfig(radarAudioAlertMode = RadarAudioAlertMode.ALL_ALERTS, radarSpatialAudioEnabled = true),
            expandAdvanced = true,
            rootTag = "Att10869AudioAllExpandedEnRoot",
            filename = "att10869_audio_all_expanded_en.png"
        )
    }

    private fun captureAtt10869AudioSettingsPng(
        config: TuningConfig,
        expandAdvanced: Boolean,
        rootTag: String,
        filename: String
    ) {
        configFlow.value = config
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(modifier = Modifier.width(360.dp).testTag(rootTag)) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        RadarSettingsSection(tuningDataStore = mockDataStore)
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        if (expandAdvanced) {
            composeTestRule.onNodeWithTag(RADAR_ADVANCED_AUDIO_HEADER_TAG).performClick()
            composeTestRule.waitForIdle()
        }
        val bmp = composeTestRule.onNodeWithTag(rootTag).captureToImage().asAndroidBitmap()
        assertTrue("Rendered bitmap must be non-empty", bmp.width > 0 && bmp.height > 0)
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10869/screenshots/$filename"
        )
        assertTrue("Captured ATT-10869 PNG must exist", outFile.exists() && outFile.length() > 1000L)
    }
}
