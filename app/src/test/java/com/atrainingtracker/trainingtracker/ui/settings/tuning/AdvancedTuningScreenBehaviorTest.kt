/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.atrainingtracker.trainingtracker.ui.settings.tuning

import android.content.Context
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.height
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.devices.radar.RadarLightMode
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.MyPreferenceManager
import com.atrainingtracker.trainingtracker.WorkoutCardSectionPreferences
import com.atrainingtracker.trainingtracker.WorkoutDetailPreferences
import com.atrainingtracker.trainingtracker.settings.RadarAudioAlertMode
import com.atrainingtracker.trainingtracker.settings.RadarEdgeSide
import com.atrainingtracker.trainingtracker.settings.RadarLightControlMode
import com.atrainingtracker.trainingtracker.settings.RadarOverlayMode
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailSectionType
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabConfig
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabPreset
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabsConfigTestTags
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutSectionType
import com.atrainingtracker.trainingtracker.ui.components.core.FactoryResetConfirmationDialog
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.MorningCheckSection
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.PhysiologyModelsSection
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.SensorSearchPreferences
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.SensorsGpsFilterSection
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Behavioral Robolectric Compose UI tests for [AdvancedTuningScreen] and
 * [FactoryResetConfirmationDialog] (`REQ-SET-157.1`–`.3`, `.5`, `TST-SET-157`, `ATT-10254`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "en-rUS-w412dp-h915dp-xhdpi")
class AdvancedTuningScreenBehaviorTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-SET-157.1")
    fun frame0UnhydratedSaveIsDisabled_andLoadersExecuteOffMainThread_tstSet157_1() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val configFlow = MutableSharedFlow<TuningConfig>(replay = 1)
        val cardFlow = MutableSharedFlow<WorkoutCardSectionPreferences>(replay = 1)
        val detailFlow = MutableSharedFlow<WorkoutDetailPreferences>(replay = 1)
        val orderFlow = MutableSharedFlow<List<WorkoutSectionType>>(replay = 1)
        val tabsFlow = MutableSharedFlow<List<WorkoutDetailTabConfig>>(replay = 1)

        val mockTuningStore = mockk<TuningPreferencesDataStore>(relaxed = true) {
            every { tuningConfigFlow } returns configFlow
        }
        val mockPrefMgr = mockk<MyPreferenceManager>(relaxed = true) {
            every { workoutCardPreferencesFlow } returns cardFlow
            every { workoutDetailPreferencesFlow } returns detailFlow
            every { workoutSectionsOrderFlow } returns orderFlow
            every { workoutDetailTabsOrderFlow } returns tabsFlow
        }

        val swimLoadedOffMain = AtomicBoolean(false)
        val searchLoadedOffMain = AtomicBoolean(false)
        val stravaLoadedOffMain = AtomicBoolean(false)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                AdvancedTuningScreen(
                    onNavigateBack = {},
                    tuningDataStoreOverride = mockTuningStore,
                    preferenceManagerOverride = mockPrefMgr,
                    ioDispatcher = Dispatchers.IO,
                    swimActivatedLoader = {
                        swimLoadedOffMain.set(!Looper.getMainLooper().isCurrentThread)
                        true
                    },
                    sensorSearchLoader = {
                        searchLoadedOffMain.set(!Looper.getMainLooper().isCurrentThread)
                        SensorSearchPreferences(numberOfSearchTries = 5)
                    },
                    stravaRadarSummaryLoader = {
                        stravaLoadedOffMain.set(!Looper.getMainLooper().isCurrentThread)
                        true
                    },
                    stravaRadarSummarySaver = {},
                    sensorSearchSaver = { _, _ -> },
                    sensorSearchResetter = {},
                    swimActivator = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // Before persisted flows emit: Save button MUST stay disabled and write nothing
        val saveLabel = context.getString(R.string.save)
        composeTestRule.onNodeWithText(saveLabel).assertIsNotEnabled()
        coVerify(exactly = 0) { mockTuningStore.saveTuningConfig(any()) }

        // Emit persisted settings including non-default fields that must survive untouched
        val persisted = TuningConfig(
            gpsAccuracyThresholdMeters = 75f,
            autoPauseBikeEnabled = true,
            radarLightDefaultMode = RadarLightMode.DAY_FLASH,
            radarLightControlMode = RadarLightControlMode.SMART_AUTOMATION,
            radarHardwareThreatFlashInAuto = true,
            radarBrakeLightEnabled = true
        )
        configFlow.tryEmit(persisted)
        cardFlow.tryEmit(WorkoutCardSectionPreferences(showHrv = true))
        detailFlow.tryEmit(WorkoutDetailPreferences())
        orderFlow.tryEmit(WorkoutSectionType.DEFAULT_ORDER)
        tabsFlow.tryEmit(WorkoutDetailTabConfig.DEFAULT_TABS)

        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            swimLoadedOffMain.get() && searchLoadedOffMain.get() && stravaLoadedOffMain.get()
        }
        composeTestRule.waitForIdle()

        assertTrue("isSwimSportTypeActivated must execute off Main thread", swimLoadedOffMain.get())
        assertTrue("SensorSearchPreferences.load must execute off Main thread", searchLoadedOffMain.get())
        assertTrue("uploadStravaRadarSummary must execute off Main thread", stravaLoadedOffMain.get())

        composeTestRule.onNodeWithText(saveLabel).assertIsEnabled().performClick()
        composeTestRule.waitForIdle()

        val savedSlot = slot<TuningConfig>()
        coVerify(exactly = 1) { mockTuningStore.saveTuningConfig(capture(savedSlot)) }
        assertEquals(75f, savedSlot.captured.gpsAccuracyThresholdMeters, 0.01f)
        assertTrue(savedSlot.captured.autoPauseBikeEnabled)
        assertEquals(RadarLightMode.DAY_FLASH, savedSlot.captured.radarLightDefaultMode)
        assertEquals(RadarLightControlMode.SMART_AUTOMATION, savedSlot.captured.radarLightControlMode)
        assertTrue(savedSlot.captured.radarHardwareThreatFlashInAuto)
        assertTrue(savedSlot.captured.radarBrakeLightEnabled)
    }

    @Test
    @Tst("TST-SET-157.2")
    fun stagedRadarAndDetailTabs_cancelDiscardsAndSavePersistsAtomically_tstSet157_2() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val initialConfig = TuningConfig(
            radarOverlayMode = RadarOverlayMode.COMPACT_STRIP,
            radarEdgeSide = RadarEdgeSide.RIGHT,
            radarAudioAlertMode = RadarAudioAlertMode.ALL_ALERTS
        )
        val initialTabs = listOf(
            WorkoutDetailTabConfig(
                id = "tab_only",
                preset = WorkoutDetailTabPreset.OVERVIEW,
                sections = listOf(WorkoutDetailSectionType.DETAILS)
            )
        )
        val mockTuningStore = mockk<TuningPreferencesDataStore>(relaxed = true) {
            every { tuningConfigFlow } returns MutableStateFlow(initialConfig)
        }
        val mockPrefMgr = mockk<MyPreferenceManager>(relaxed = true) {
            every { workoutCardPreferencesFlow } returns MutableStateFlow(WorkoutCardSectionPreferences())
            every { workoutDetailPreferencesFlow } returns MutableStateFlow(WorkoutDetailPreferences())
            every { workoutSectionsOrderFlow } returns MutableStateFlow(WorkoutSectionType.DEFAULT_ORDER)
            every { workoutDetailTabsOrderFlow } returns MutableStateFlow(initialTabs)
        }

        var stravaSavedValue: Boolean? = null
        var navigatedBack = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                AdvancedTuningScreen(
                    onNavigateBack = { navigatedBack++ },
                    tuningDataStoreOverride = mockTuningStore,
                    preferenceManagerOverride = mockPrefMgr,
                    ioDispatcher = Dispatchers.Unconfined,
                    swimActivatedLoader = { false },
                    sensorSearchLoader = { SensorSearchPreferences() },
                    stravaRadarSummaryLoader = { false },
                    stravaRadarSummarySaver = { stravaSavedValue = it },
                    sensorSearchSaver = { _, _ -> },
                    sensorSearchResetter = {},
                    swimActivator = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // Expand Radar section and change Overlay Mode to Smart Overlay (staged!)
        composeTestRule.onNodeWithText(context.getString(R.string.tuning_cat_cycling_radar))
            .performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(context.getString(R.string.radar_overlay_mode_fullscreen))
            .performScrollTo().performClick()
        composeTestRule.waitForIdle()

        // Zero immediate DataStore writes before Save!
        coVerify(exactly = 0) { mockTuningStore.updateRadarOverlayMode(any()) }
        coVerify(exactly = 0) { mockTuningStore.saveTuningConfig(any()) }

        // Expand Workout Masks & Cards -> open Tabs Config Sheet -> tap Reset Defaults (staged!)
        composeTestRule.onNodeWithText(context.getString(R.string.tuning_cat_workout_masks_cards))
            .performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(context.getString(R.string.workout_detail_tabs_config_title))
            .performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(WorkoutDetailTabsConfigTestTags.RESET_DEFAULTS_BUTTON)
            .performScrollTo().performClick()
        composeTestRule.waitForIdle()
        // Verify default Overview tab pill is now displayed inside the sheet
        composeTestRule.onNodeWithTag(WorkoutDetailTabsConfigTestTags.tabPill("tab_overview"))
            .performScrollTo().assertIsDisplayed()
        // Dismiss tabs sheet via OK
        composeTestRule.onNodeWithText(context.getString(android.R.string.ok)).performClick()
        composeTestRule.waitForIdle()

        // Still ZERO immediate MyPreferenceManager writes!
        coVerify(exactly = 0) { mockPrefMgr.setWorkoutDetailTabs(any()) }
        coVerify(exactly = 0) { mockPrefMgr.resetWorkoutDetailTabs() }

        // Tapping Cancel discards all staged edits with zero persistence
        composeTestRule.onNodeWithText(context.getString(R.string.Cancel)).performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, navigatedBack)
        coVerify(exactly = 0) { mockTuningStore.saveTuningConfig(any()) }
        coVerify(exactly = 0) { mockPrefMgr.setWorkoutDetailTabs(any()) }
        assertEquals(null, stravaSavedValue)

        // Tapping Save persists both staged Radar mode and staged Detail Tabs atomically
        composeTestRule.onNodeWithText(context.getString(R.string.save)).performClick()
        composeTestRule.waitForIdle()
        val savedConfig = slot<TuningConfig>()
        coVerify(exactly = 1) { mockTuningStore.saveTuningConfig(capture(savedConfig)) }
        assertEquals(RadarOverlayMode.SMART_OVERLAY, savedConfig.captured.radarOverlayMode)
        coVerify(exactly = 1) { mockPrefMgr.setWorkoutDetailTabs(WorkoutDetailTabConfig.DEFAULT_TABS) }
        assertEquals(false, stravaSavedValue)
    }

    @Test
    @Tst("TST-SET-157.3")
    fun resetToDefaults_requiresConfirmation_andResetsDetailTabsRadarAndStravaSummary_tstSet157_3() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val mockTuningStore = mockk<TuningPreferencesDataStore>(relaxed = true) {
            every { tuningConfigFlow } returns MutableStateFlow(TuningConfig())
        }
        val mockPrefMgr = mockk<MyPreferenceManager>(relaxed = true) {
            every { workoutCardPreferencesFlow } returns MutableStateFlow(WorkoutCardSectionPreferences())
            every { workoutDetailPreferencesFlow } returns MutableStateFlow(WorkoutDetailPreferences())
            every { workoutSectionsOrderFlow } returns MutableStateFlow(WorkoutSectionType.DEFAULT_ORDER)
            every { workoutDetailTabsOrderFlow } returns MutableStateFlow(WorkoutDetailTabConfig.DEFAULT_TABS)
            coEvery { resetWorkoutDetailTabs() } returns Unit
        }
        var searchResetCalled = false
        var stravaSavedValue: Boolean? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                AdvancedTuningScreen(
                    onNavigateBack = {},
                    tuningDataStoreOverride = mockTuningStore,
                    preferenceManagerOverride = mockPrefMgr,
                    ioDispatcher = Dispatchers.Unconfined,
                    swimActivatedLoader = { false },
                    sensorSearchLoader = { SensorSearchPreferences() },
                    stravaRadarSummaryLoader = { true },
                    stravaRadarSummarySaver = { stravaSavedValue = it },
                    sensorSearchSaver = { _, _ -> },
                    sensorSearchResetter = { searchResetCalled = true },
                    swimActivator = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        val resetDesc = context.getString(R.string.reset_to_defaults)
        val dialogTitle = context.getString(R.string.tuning_reset_defaults_dialog_title)

        // Tap Reset -> confirmation dialog opens, zero wipes
        composeTestRule.onNodeWithContentDescription(resetDesc).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(dialogTitle).assertIsDisplayed()
        coVerify(exactly = 0) { mockTuningStore.resetToDefaults() }
        coVerify(exactly = 0) { mockPrefMgr.resetWorkoutDetailTabs() }

        // Tap Cancel -> nothing wiped
        composeTestRule.onNodeWithTag("factory_reset_cancel_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(dialogTitle).assertDoesNotExist()
        coVerify(exactly = 0) { mockTuningStore.resetToDefaults() }
        assertFalse(searchResetCalled)

        // Tap Reset -> Confirm -> full reset including workoutDetailTabs, sensor search & Strava radar summary
        composeTestRule.onNodeWithContentDescription(resetDesc).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("factory_reset_confirm_button").performClick()
        composeTestRule.waitForIdle()

        coVerify(exactly = 1) { mockTuningStore.resetToDefaults() }
        coVerify(exactly = 1) { mockPrefMgr.resetWorkoutDetailTabs() }
        assertTrue(searchResetCalled)
        assertEquals(false, stravaSavedValue)
    }

    @Test
    @Tst("TST-SET-157.3", "TST-SET-157.5")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [34], qualifiers = "en-rUS-w360dp-h640dp-xhdpi")
    fun factoryResetDialog_visualSnapshots_lightDarkAndGermanStress_rule85_tstSet157_3() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        data class Scenario(val localeTag: String, val dark: Boolean, val fontScale: Float, val fileName: String)
        val scenarios = listOf(
            Scenario("en", false, 1.0f, "ATT-10254_factory_reset_en_light.png"),
            Scenario("en", true, 1.0f, "ATT-10254_factory_reset_en_dark.png"),
            Scenario("de", false, 1.3f, "ATT-10254_factory_reset_de_360dp_130pct.png")
        )
        val activeIndex = androidx.compose.runtime.mutableIntStateOf(0)

        composeTestRule.setContent {
            val scenario = scenarios[activeIndex.intValue]
            val localizedContext = StressLocaleComposeTestHelper.createLocalizedContext(
                baseContext = app,
                languageTag = scenario.localeTag,
                fontScale = scenario.fontScale
            )
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalConfiguration provides localizedContext.resources.configuration,
                LocalResources provides localizedContext.resources,
                LocalDensity provides Density(density = baseDensity.density, fontScale = scenario.fontScale)
            ) {
                Box(modifier = Modifier.width(StressLocaleComposeTestHelper.COMPACT_WIDTH_DP)) {
                    ATrainingTrackerTheme(darkTheme = scenario.dark) {
                        FactoryResetConfirmationDialog(
                            title = localizedContext.getString(R.string.tuning_reset_defaults_dialog_title),
                            message = localizedContext.getString(R.string.tuning_reset_defaults_dialog_message),
                            confirmText = localizedContext.getString(R.string.reset_defaults_dialog_confirm),
                            onConfirm = {},
                            onDismiss = {}
                        )
                    }
                }
            }
        }

        scenarios.forEachIndexed { idx, scenario ->
            composeTestRule.runOnIdle { activeIndex.intValue = idx }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("factory_reset_confirm_button").assertIsDisplayed()
            composeTestRule.onNodeWithTag("factory_reset_cancel_button").assertIsDisplayed()

            val bmp = composeTestRule.onRoot()
                .captureToImage()
                .asAndroidBitmap()
            val outFile = GoldenScreenshotOutput.saveBitmapPng(
                bitmap = bmp,
                trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10254/screenshots/${scenario.fileName}"
            )
            assertTrue("Expected PNG to exist: ${outFile.absolutePath}", outFile.exists() && outFile.length() > 1_000L)
        }
    }

    @Test
    @Tst("TST-WKO-036.1", "TST-TRK-061.4", "TST-SET-115.1")
    fun physiologySensorsAndMorningCheckSections_renderRelocatedControlsAndRpeToggle() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var rpeFeelChecked by androidx.compose.runtime.mutableStateOf(false)
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                androidx.compose.foundation.layout.Column(
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    PhysiologyModelsSection(
                        enableCogganPowerMetrics = true,
                        onEnableCogganPowerMetricsChange = {},
                        enablePmcModel = false,
                        onEnablePmcModelChange = {},
                        enableAerobicEfficiencyModel = false,
                        onEnableAerobicEfficiencyModelChange = {},
                        enableCriticalPowerModel = false,
                        onEnableCriticalPowerModelChange = {},
                        showRpeAndFeel = rpeFeelChecked,
                        onShowRpeAndFeelChange = { rpeFeelChecked = it }
                    )
                    SensorsGpsFilterSection(
                        gpsAccuracy = 50f,
                        onGpsAccuracyChange = {},
                        altitudeWindowSec = 21,
                        onAltitudeWindowChange = {},
                        slopeMinSpeed = 0.5f,
                        onSlopeMinSpeedChange = {}
                    )
                    MorningCheckSection(
                        enableMorningSleepAndWellness = true,
                        showMorningCheckOnStartScreen = true,
                        morningCheckCutoffHour = 9
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // PhysiologyModelsSection hosts RPE & Feel toggle and omits relocated HRV sliders/link
        composeTestRule.onNodeWithText(context.getString(R.string.settings_workout_card_rpe_feel))
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()
        assertTrue("Tapping RPE & Feel toggle must invoke callback", rpeFeelChecked)
        composeTestRule.onNodeWithText(context.getString(R.string.tuning_dfa_a1_t1_title)).assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.tuning_dfa_a1_t2_title)).assertDoesNotExist()

        // SensorsGpsFilterSection hosts HRV artifact gate; MorningCheckSection hosts all 7 Morning Check controls
        composeTestRule.onNodeWithText(context.getString(R.string.tuning_hrv_artifact_gate_title))
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.tuning_morning_sleep_wellness_title))
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.tuning_morning_sleep_duration_quality_title))
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.tuning_morning_sleep_input_mode_title))
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.tuning_morning_energy_title))
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.tuning_morning_muscle_soreness_title))
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.tuning_morning_context_tags_title))
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.tuning_show_morning_check_on_start_screen_title))
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.tuning_morning_check_cutoff_hour_title))
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-388.3")
    fun subordinateTuningToggleItem_rendersCheckedUncheckedAndDisabledGating_with48dpMinTarget() {
        var enabledChecked by mutableStateOf(false)
        var disabledClicks = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                androidx.compose.foundation.layout.Column {
                    SubordinateTuningToggleItem(
                        title = "Show in Summary (Enabled)",
                        isChecked = enabledChecked,
                        onCheckedChange = { enabledChecked = it },
                        enabled = true
                    )
                    SubordinateTuningToggleItem(
                        title = "Show in Summary (Disabled)",
                        isChecked = true,
                        onCheckedChange = { disabledClicks++ },
                        enabled = false
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        val enabledNode = composeTestRule.onNodeWithText("Show in Summary (Enabled)")
        assertTrue(
            "SubordinateTuningToggleItem must meet 48.dp minimum height",
            enabledNode.getUnclippedBoundsInRoot().height >= 48.dp
        )
        enabledNode.performClick()
        composeTestRule.waitForIdle()
        assertTrue("Enabled SubordinateTuningToggleItem must toggle state on click", enabledChecked)

        composeTestRule.onNodeWithText("Show in Summary (Disabled)").performClick()
        composeTestRule.waitForIdle()
        assertEquals("Disabled SubordinateTuningToggleItem must inhibit clicks", 0, disabledClicks)
    }

    @Test
    @Tst("TST-SET-157.1", "TST-SET-077")
    fun advancedTuningScreen_initiallyCollapsedWithoutSupporterDebug_andTuningControlsGateDisabled() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val mockTuningStore = mockk<TuningPreferencesDataStore>(relaxed = true) {
            every { tuningConfigFlow } returns MutableStateFlow(TuningConfig())
        }
        val mockPrefMgr = mockk<MyPreferenceManager>(relaxed = true) {
            every { workoutCardPreferencesFlow } returns MutableStateFlow(WorkoutCardSectionPreferences())
            every { workoutDetailPreferencesFlow } returns MutableStateFlow(WorkoutDetailPreferences())
            every { workoutSectionsOrderFlow } returns MutableStateFlow(WorkoutSectionType.DEFAULT_ORDER)
            every { workoutDetailTabsOrderFlow } returns MutableStateFlow(WorkoutDetailTabConfig.DEFAULT_TABS)
        }
        var showScreen by mutableStateOf(true)
        var disabledToggleClicks = 0
        var enabledToggleClicks = 0
        var segmentedSelection = "A"

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                if (showScreen) {
                    AdvancedTuningScreen(
                        onNavigateBack = {},
                        tuningDataStoreOverride = mockTuningStore,
                        preferenceManagerOverride = mockPrefMgr,
                        ioDispatcher = Dispatchers.Unconfined,
                        swimActivatedLoader = { false },
                        sensorSearchLoader = { SensorSearchPreferences() },
                        stravaRadarSummaryLoader = { false }
                    )
                } else {
                    androidx.compose.foundation.layout.Column {
                        TuningToggleItem(
                            title = "Disabled Toggle",
                            isChecked = false,
                            onCheckedChange = { disabledToggleClicks++ },
                            enabled = false
                        )
                        TuningToggleItem(
                            title = "Enabled Toggle",
                            isChecked = false,
                            onCheckedChange = { enabledToggleClicks++ },
                            enabled = true
                        )
                        TuningSegmentedButtonRow(
                            title = "Mode",
                            options = listOf("A", "B"),
                            selectedOption = segmentedSelection,
                            onOptionSelected = { segmentedSelection = it },
                            labelProvider = { "Opt $it" }
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Screen starts collapsed and excludes SupporterDebugSection
        composeTestRule.onNodeWithText(context.getString(R.string.advanced_tuning_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.tuning_physiology_coggan_title)).assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.debug_garage_preview_diamond)).assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.advanced_tuning_warning_title)).assertIsDisplayed()

        // Switch to form controls to test disabled callback gating and segmented selection
        showScreen = false
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Disabled Toggle").performClick()
        assertEquals(0, disabledToggleClicks)
        composeTestRule.onNodeWithText("Enabled Toggle").performClick()
        assertEquals(1, enabledToggleClicks)
        composeTestRule.onNodeWithText("Opt B").performClick()
        assertEquals("B", segmentedSelection)
    }
}
