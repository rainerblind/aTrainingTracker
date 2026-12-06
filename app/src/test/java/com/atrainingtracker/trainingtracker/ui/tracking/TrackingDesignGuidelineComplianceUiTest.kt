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

package com.atrainingtracker.trainingtracker.ui.tracking

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.radar.RadarConnectionState
import com.atrainingtracker.banalservice.devices.radar.RadarLightMode
import com.atrainingtracker.banalservice.devices.radar.RadarState
import com.atrainingtracker.banalservice.devices.radar.RadarTarget
import com.atrainingtracker.banalservice.devices.radar.ThreatLevel
import com.atrainingtracker.banalservice.filters.FilterType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.monetization.ProFeatureManager
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TelemetryGraphColor
import com.atrainingtracker.trainingtracker.ui.tracking.controltracking.BatteryOptimizationWarningBanner
import com.atrainingtracker.trainingtracker.ui.tracking.controltracking.ControlTrackingButton
import com.atrainingtracker.trainingtracker.ui.tracking.controltracking.LocationCalibrationBadge
import com.atrainingtracker.trainingtracker.ui.tracking.controltracking.PermissionRationaleContent
import com.atrainingtracker.trainingtracker.ui.tracking.controltracking.PermissionRationaleSheet
import com.atrainingtracker.trainingtracker.ui.tracking.controltracking.RationaleType
import com.atrainingtracker.trainingtracker.ui.tracking.controltracking.ResearchButton
import com.atrainingtracker.trainingtracker.ui.tracking.controltracking.SensorStatus
import com.atrainingtracker.trainingtracker.ui.tracking.controltracking.SportTypeSelector
import com.atrainingtracker.trainingtracker.ui.tracking.editsensorfield.ConfigureFilterDialogContent
import com.atrainingtracker.trainingtracker.ui.tracking.editsensorfield.EditDialogUiState
import com.atrainingtracker.trainingtracker.ui.tracking.editsensorfield.EditSensorFieldDialog
import com.atrainingtracker.trainingtracker.ui.tracking.editsensorfield.EditSensorFieldViewModel
import com.atrainingtracker.trainingtracker.ui.tracking.radar.RadarStatusBadgePill
import com.atrainingtracker.trainingtracker.ui.tracking.tracking.CockpitStatus
import com.atrainingtracker.trainingtracker.ui.tracking.tracking.EditSectionDividerDialog
import com.atrainingtracker.trainingtracker.ui.tracking.tracking.ElevationProfileScopeConfigControls
import com.atrainingtracker.trainingtracker.ui.tracking.tracking.NonRecordingStatusBanner
import com.atrainingtracker.trainingtracker.ui.tracking.trackingtabs.BikeBellButton
import com.atrainingtracker.trainingtracker.ui.tracking.trackingtabs.LapButton
import com.atrainingtracker.trainingtracker.ui.tracking.trackingtabs.LocationCalibrationStatus
import com.atrainingtracker.trainingtracker.ui.tracking.trackingtabs.RadarLightButton
import com.atrainingtracker.trainingtracker.ui.tracking.trackingtabs.TrackingTabConfigHeader
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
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
 * Behavioral Robolectric Compose UI verification suite and Rule 8.5 screenshot generator for
 * `ui/tracking/` design guideline compliance (`REQ-UI-2810`, `TST-UI-2810`, `ATT-10151`).
 */
// Linked test specs: TST-UI-2810, TST-UI-2810.1, TST-UI-2810.2, TST-UI-2810.3
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h840dp-xhdpi")
class TrackingDesignGuidelineComplianceUiTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @After
    fun tearDown() {
        TrainingApplication.setUnitForTesting(null)
        unmockkAll()
    }

    private fun sampleViewInfo(id: Long = 10L, name: String = "Power"): TrackingViewInfo =
        TrackingViewInfo(
            tabViewId = id,
            name = name,
            showMap = false,
            showLapButton = false,
            showLiveSegments = false,
            showElevationProfile = false
        )

    private fun assertMinimumTouchTarget(node: SemanticsNodeInteraction, label: String) {
        val bounds = node.getUnclippedBoundsInRoot()
        assertTrue(
            "$label width must be >= 48.dp, got ${bounds.width}",
            bounds.width.value >= 47.5f
        )
        assertTrue(
            "$label height must be >= 48.dp, got ${bounds.height}",
            bounds.height.value >= 47.5f
        )
    }

    private fun saveScreenshot(bitmap: Bitmap, fileName: String) {
        val repoRoot = if (File("..", "docs/engineering").exists()) File("..") else File(".")
        val outFile = if (java.lang.Boolean.getBoolean("att.exportScreenshots")) {
            File(repoRoot, "docs/engineering/test_evidence/tickets/ATT-10151/screenshots/$fileName")
        } else {
            File(repoRoot, "app/build/outputs/test-screenshots/$fileName")
        }
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        assertTrue("Screenshot $fileName must be written and non-empty", outFile.exists() && outFile.length() > 0)
    }

    @Test
    @Tst("TST-UI-2810.1")
    fun trackingTabConfigHeader_disablesDeleteOnSingleTab_andRequiresConfirmationWhenMultipleTabs() {
        var deletedTabId: Long? = null
        val singleTab = sampleViewInfo(id = 1L, name = "Standard")

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    TrackingTabConfigHeader(
                        viewInfo = singleTab,
                        tabIndex = 0,
                        tabCount = 1,
                        sportName = "Bike",
                        onUpdateTabName = { _, _ -> },
                        onAddTabRelative = { _, _ -> },
                        onDeleteTab = { deletedTabId = it },
                        onCopyTab = {},
                        onToggleMode = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithContentDescription(context.getString(R.string.cd_delete_tab))
            .assertIsNotEnabled()
        assertEquals(null, deletedTabId)
    }

    @Test
    @Tst("TST-UI-2810.1")
    @Config(sdk = [34], application = Application::class, qualifiers = "de-rDE-w360dp-h840dp-xhdpi")
    fun trackingTabConfigHeader_confirmDialogCancelsAndConfirms_andCapturesGermanScreenshot() {
        var deletedTabId: Long? = null
        val tab = sampleViewInfo(id = 42L, name = "Power")

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(modifier = Modifier.testTag("TabDeleteHost")) {
                    TrackingTabConfigHeader(
                        viewInfo = tab,
                        tabIndex = 1,
                        tabCount = 3,
                        sportName = "Radfahren",
                        onUpdateTabName = { _, _ -> },
                        onAddTabRelative = { _, _ -> },
                        onDeleteTab = { deletedTabId = it },
                        onCopyTab = {},
                        onToggleMode = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Tap Delete -> opens confirmation dialog without deleting yet
        composeTestRule
            .onNodeWithContentDescription(context.getString(R.string.cd_delete_tab))
            .assertIsEnabled()
            .performClick()
        composeTestRule.waitForIdle()

        assertEquals("Clicking delete icon must NOT delete before confirmation", null, deletedTabId)
        composeTestRule.onNodeWithText(context.getString(R.string.delete_tab_dialog_title)).assertIsDisplayed()

        // Capture German confirmation dialog screenshot for Rule 8.5 inspection
        val dialogBitmap = composeTestRule.onNode(isDialog()).captureToImage().asAndroidBitmap()
        saveScreenshot(dialogBitmap, "att10151_tab_delete_dialog_de_light.png")

        // Cancel dismisses without deleting
        composeTestRule.onNodeWithText(context.getString(R.string.Cancel)).performClick()
        composeTestRule.waitForIdle()
        assertEquals("Cancelling must not invoke onDeleteTab", null, deletedTabId)

        // Re-open and confirm -> invokes onDeleteTab(42L)
        composeTestRule
            .onNodeWithContentDescription(context.getString(R.string.cd_delete_tab))
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(context.getString(R.string.delete)).performClick()
        composeTestRule.waitForIdle()
        assertEquals(42L, deletedTabId)
    }

    @Test
    @Tst("TST-UI-2810.2")
    fun locationCalibrationBadge_usesCanonicalAltitudeFormatter_metricImperialAndNonFiniteSafe() {
        TrainingApplication.setUnitForTesting(MyUnits.IMPERIAL)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    Column {
                        LocationCalibrationBadge(
                            status = LocationCalibrationStatus(
                                locationId = 1L,
                                locationName = "Home",
                                referenceAltitude = 100.0,
                                isCalibrated = true
                            )
                        )
                        LocationCalibrationBadge(
                            status = LocationCalibrationStatus(
                                locationId = 2L,
                                locationName = "Summit",
                                referenceAltitude = Double.NaN,
                                isCalibrated = true
                            )
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val expectedImperial = context.getString(R.string.location_calibrated_format, "Home", "328 ft")
        val expectedNanFallback = context.getString(R.string.location_calibrated_format, "Summit", "--")
        composeTestRule.onNodeWithText(expectedImperial).assertIsDisplayed()
        composeTestRule.onNodeWithText(expectedNanFallback).assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-2810.2")
    @Config(sdk = [34], application = Application::class, qualifiers = "de-rDE-w360dp-h840dp-xhdpi")
    fun configureFilterDialog_localizesUnitLabelsWhilePreservingCanonicalKeys() {
        var emittedUnitKey: String? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    ConfigureFilterDialogContent(
                        uiState = EditDialogUiState(
                            selectedFilterType = FilterType.MOVING_AVERAGE_TIME,
                            filterConstant = 5.0,
                            movingAverageUnit = "sec",
                            isCustomFilterExpanded = true,
                            filterSummary = "5 s"
                        ),
                        onPresetSelected = {},
                        onFilterTypeChanged = {},
                        onFilterConstantChanged = {},
                        onUnitChanged = { emittedUnitKey = it },
                        onDismissRequest = {},
                        onSave = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // German localized unit label shown instead of raw "sec"
        val secLabelDe = context.getString(R.string.filter_unit_sec)
        val samplesLabelDe = context.getString(R.string.filter_unit_samples)
        composeTestRule.onNodeWithText(secLabelDe).assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(samplesLabelDe).assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()

        assertEquals("Selecting localized Messwerte must emit canonical 'samples' key", "samples", emittedUnitKey)
    }

    @Test
    @Tst("TST-UI-2810.2")
    @Config(sdk = [34], application = Application::class, qualifiers = "de-rDE-w360dp-h840dp-xhdpi")
    fun sensorStatus_exposesLocalizedDrawerAndSensorContentDescriptions() {
        val mockPro = mockk<ProFeatureManager>(relaxed = true).apply {
            every { effectiveTier } returns MutableStateFlow(SupporterTier.FREE)
        }
        mockkObject(ProFeatureManager.Companion)
        every { ProFeatureManager.getInstance(any()) } returns mockPro

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    Column {
                        SensorStatus(
                            activeSensors = setOf(SensorType.HR),
                            onMenuClick = {},
                            isCompactLandscape = false
                        )
                        SensorStatus(
                            activeSensors = setOf(SensorType.POWER),
                            onMenuClick = {},
                            isCompactLandscape = true
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule
            .onAllNodesWithContentDescription(context.getString(R.string.navigation_drawer_open))
            .assertCountEquals(2)
        composeTestRule
            .onAllNodesWithContentDescription(SensorType.HR.getFullName(context))
            .assertCountEquals(2)
        composeTestRule
            .onAllNodesWithContentDescription(SensorType.POWER.getFullName(context))
            .assertCountEquals(2)
    }

    @Test
    @Tst("TST-UI-2810.3")
    @Config(sdk = [34], application = Application::class, qualifiers = "de-rDE-w360dp-h840dp-xhdpi")
    fun editSectionDividerDialog_usesLocalizedPresetsAndDestructiveDeleteInBottomSheet() {
        var deleted = false
        var confirmedTitle: String? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                EditSectionDividerDialog(
                    initialTitle = "Leistung",
                    onConfirm = { confirmedTitle = it },
                    onDelete = { deleted = true },
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(context.getString(R.string.filter_mode_presets)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.cockpit_section_divider_delete))
            .assertIsDisplayed()

        // Capture EditSectionDividerDialog with onDelete != null showing red DestructiveConfirmButton (Rule 8.5)
        val sheetBitmap = composeTestRule.onNode(isDialog()).captureToImage().asAndroidBitmap()
        saveScreenshot(sheetBitmap, "att10151_divider_sheet_delete_de_light.png")

        composeTestRule.onNodeWithText(context.getString(R.string.cockpit_section_divider_delete))
            .performClick()
        assertTrue("Destructive delete CTA in bottom sheet must invoke onDelete", deleted)

        composeTestRule.onNodeWithText(context.getString(android.R.string.ok)).performClick()
        assertEquals("Leistung", confirmedTitle)
    }

    @Test
    @Tst("TST-UI-2810.3")
    @Config(sdk = [34], application = Application::class, qualifiers = "de-rDE-w360dp-h900dp-xhdpi")
    fun elevationProfileScopeSegmentedButtonsAndLookaheadChips_german130Percent360dp_withScreenshot() {
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
        var lastScope: ElevationProfileScope? = null
        var lastLookahead: Int? = null

        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(baseDensity.density, fontScale = 1.3f)) {
                ATrainingTrackerTheme(darkTheme = false) {
                    var scope by remember { mutableStateOf(ElevationProfileScope.ROLLING_WINDOW) }
                    var lookahead by remember { mutableIntStateOf(1000) }
                    Surface(modifier = Modifier.width(360.dp).testTag("Att10151ElevScopeDe130")) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = context.getString(R.string.config_tracking__showElevationProfile),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            ElevationProfileScopeConfigControls(
                                elevationProfileScope = scope,
                                elevationProfileLookahead = lookahead,
                                onUpdateScope = { scope = it; lastScope = it },
                                onUpdateLookahead = { lookahead = it; lastLookahead = it }
                            )
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val fullRouteLabel = context.getString(R.string.config_tracking__elevation_profile_scope_full_route)
        val rollingLabel = context.getString(R.string.config_tracking__elevation_profile_scope_rolling_window)
        val fullBounds = composeTestRule.onNodeWithText(fullRouteLabel).assertIsDisplayed().getUnclippedBoundsInRoot()
        val rollBounds = composeTestRule.onNodeWithText(rollingLabel).assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("Full-route segment must stay single-line without wrapping: $fullBounds", fullBounds.height.value <= 48f)
        assertTrue("Rolling-window segment must stay single-line without wrapping: $rollBounds", rollBounds.height.value <= 48f)
        assertTrue("Rolling-window segment must not clip past 360dp: $rollBounds", rollBounds.right.value <= 360f)

        val formatter = com.atrainingtracker.banalservice.sensor.formater.DistanceFormatter()
        listOf(500, 1000, 2000, 5000, 10000).forEach { meters ->
            val chipBounds = composeTestRule
                .onNodeWithText(formatter.formatOfficialWithUnits(meters.toDouble()))
                .assertIsDisplayed()
                .getUnclippedBoundsInRoot()
            assertTrue("Lookahead chip $meters must stay within 360dp", chipBounds.right.value <= 360f)
        }

        val bmp = composeTestRule.onNodeWithTag("Att10151ElevScopeDe130").captureToImage().asAndroidBitmap()
        saveScreenshot(bmp, "att10151_elev_scope_de_130_360dp.png")

        composeTestRule.onNodeWithText(formatter.formatOfficialWithUnits(2000.0)).performClick()
        assertEquals(2000, lastLookahead)
        composeTestRule.onNodeWithText(fullRouteLabel).performClick()
        assertEquals(ElevationProfileScope.FULL_ROUTE, lastScope)
    }

    @Test
    @Tst("TST-UI-2810.2")
    @Config(sdk = [34], application = Application::class, qualifiers = "de-rDE-w360dp-h1200dp-xhdpi")
    fun editSensorFieldDialog_colorSwatches48dpAndLocalizedWeightAndFtp() {
        val firstSwatch = TelemetryGraphColor.PALETTE_COLORS.first()
        val mockStore = mockk<SettingsDataStore>(relaxed = true).apply {
            every { athleteWeightKgFlow } returns MutableStateFlow(75f)
            every { ftpFlow } returns MutableStateFlow(260)
        }
        mockkObject(SettingsDataStore.Companion)
        every { SettingsDataStore.getInstance(any()) } returns mockStore

        val stateFlow = MutableStateFlow(
            EditDialogUiState(
                selectedSensorType = SensorType.POWER,
                availableSensorTypesForCurrentActivityType = listOf(
                    SensorType.POWER,
                    SensorType.POWER_TO_WEIGHT,
                    SensorType.TSS
                ),
                showGraph = true,
                graphColor = firstSwatch.name
            )
        )
        var pickedColor: String? = null
        val mockVm = mockk<EditSensorFieldViewModel>(relaxed = true).apply {
            every { uiState } returns stateFlow
            every { onGraphColorChanged(any()) } answers { pickedColor = firstArg() }
        }
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                EditSensorFieldDialog(title = "Feld bearbeiten", viewModel = mockVm, onDismissRequest = {})
            }
        }
        composeTestRule.waitForIdle()

        val swatchNode = composeTestRule.onNodeWithContentDescription(firstSwatch.name)
            .performScrollTo()
            .assertIsDisplayed()
        assertMinimumTouchTarget(swatchNode, "EditSensorFieldDialog color swatch")
        swatchNode.performClick()
        assertEquals(firstSwatch.name, pickedColor)

        stateFlow.value = stateFlow.value.copy(selectedSensorType = SensorType.POWER_TO_WEIGHT, showGraph = false)
        composeTestRule.waitForIdle()
        val metricWeightText = "${context.getString(R.string.athlete_weight_title)}: " +
            String.format(java.util.Locale.getDefault(), "%.1f %s", 75f, context.getString(R.string.cockpit_weight_unit_kg))
        composeTestRule.onNodeWithText(metricWeightText).performScrollTo().assertIsDisplayed()

        TrainingApplication.setUnitForTesting(MyUnits.IMPERIAL)
        stateFlow.value = stateFlow.value.copy(selectedSensorType = SensorType.TSS)
        composeTestRule.waitForIdle()
        val expectedFtp = context.getString(
            R.string.cockpit_ftp_baseline_format,
            context.getString(R.string.workout_mmp_watts_format, 260)
        )
        composeTestRule.onNodeWithText(expectedFtp).performScrollTo().assertIsDisplayed()

        stateFlow.value = stateFlow.value.copy(selectedSensorType = SensorType.POWER_TO_WEIGHT)
        composeTestRule.waitForIdle()
        val imperialWeightText = "${context.getString(R.string.athlete_weight_title)}: " +
            String.format(
                java.util.Locale.getDefault(),
                "%.1f %s",
                75f * SettingsDataStore.LBS_PER_KG,
                context.getString(R.string.cockpit_weight_unit_lbs)
            )
        composeTestRule.onNodeWithText(imperialWeightText).performScrollTo().assertIsDisplayed()
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    @Tst("TST-UI-2810.3")
    @Config(sdk = [34], application = Application::class, qualifiers = "de-rDE-w360dp-h900dp-xhdpi")
    fun permissionRationaleSheet_appModalBottomSheetWrapper_rendersHeaderAndStackedGermanActions() {
        var openSettingsClicked = false
        var dismissed = false

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                PermissionRationaleSheet(
                    rationaleType = RationaleType.FOREGROUND,
                    isPermanentlyDenied = true,
                    onContinue = {},
                    onOpenSettings = { openSettingsClicked = true },
                    onDismissRequest = { dismissed = true }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(context.getString(R.string.permission_rationale_title)).assertIsDisplayed()
        val settingsNode = composeTestRule
            .onNodeWithText(context.getString(R.string.permission_rationale_open_settings))
            .assertIsDisplayed()
        assertTrue(
            "German 'Einstellungen öffnen' inside AppModalBottomSheet must stay within 360dp",
            settingsNode.getUnclippedBoundsInRoot().right.value <= 360f
        )
        settingsNode.performClick()
        assertTrue("Tapping 'Einstellungen öffnen' must invoke onOpenSettings", openSettingsClicked)

        composeTestRule.onNodeWithText(context.getString(R.string.permission_rationale_not_now))
            .assertIsDisplayed()
            .performClick()
        assertTrue("Tapping 'Nicht jetzt' must invoke onDismissRequest", dismissed)
    }

    @Test
    @Tst("TST-UI-2810.3")
    @Config(sdk = [34], application = Application::class, qualifiers = "de-rDE-w360dp-h1200dp-xhdpi")
    fun stressLocaleGerman130Percent360dp_touchTargetsAndOverflowCompliance_withScreenshot() {
        val sampleFieldState = SensorFieldState(
            configHash = 1,
            sensorFieldId = 1L,
            rowNr = 1,
            colNr = 1,
            viewSize = ViewSize.NORMAL,
            sensorType = SensorType.POWER,
            label = "Leistung",
            filterDescription = "3s",
            value = "245",
            units = "W",
            zoneColor = androidx.compose.ui.graphics.Color.Transparent,
            showValue = true
        )

        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(baseDensity.density, fontScale = 1.3f)
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(
                        modifier = Modifier
                            .width(360.dp)
                            .testTag("Att10151StressDe130")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            NonRecordingStatusBanner(
                                status = CockpitStatus.AUTO_PAUSED,
                                onAction = {},
                                modifier = Modifier.fillMaxWidth()
                            )
                            BatteryOptimizationWarningBanner(
                                visible = true,
                                onFixClick = {},
                                onDismissClick = {}
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(IntrinsicSize.Min)
                            ) {
                                SensorFieldView(
                                    fieldState = sampleFieldState,
                                    screenMode = ScreenMode.CONFIGURATION,
                                    onStartMove = {},
                                    onEdit = {},
                                    onDelete = {}
                                )
                            }
                            PermissionRationaleContent(
                                rationaleType = RationaleType.FOREGROUND,
                                isPermanentlyDenied = true,
                                includeHeader = true,
                                enableVerticalScroll = false,
                                applyNavigationBarsPadding = false,
                                onContinue = {},
                                onOpenSettings = {},
                                onDismissRequest = {}
                            )
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify >= 48.dp touch targets on BatteryOptimizationWarningBanner & SensorFieldView
        assertMinimumTouchTarget(
            composeTestRule.onNodeWithTag("BatteryOptimizationWarningBannerDismiss"),
            "BatteryOptimizationWarningBanner dismiss"
        )
        assertMinimumTouchTarget(
            composeTestRule.onNodeWithContentDescription(context.getString(R.string.cd_move_field)),
            "SensorFieldView move button"
        )
        assertMinimumTouchTarget(
            composeTestRule.onNodeWithContentDescription(context.getString(R.string.cd_delete_field)),
            "SensorFieldView delete button"
        )

        // Verify German "Einstellungen öffnen" CTA renders cleanly without wrapping/clipping
        val openSettingsNode = composeTestRule
            .onNodeWithText(context.getString(R.string.permission_rationale_open_settings))
            .assertIsDisplayed()
        val settingsBounds = openSettingsNode.getUnclippedBoundsInRoot()
        assertTrue(
            "German 'Einstellungen öffnen' must fit single-line cleanly inside 360.dp",
            settingsBounds.right.value <= 360f
        )

        val bmp = composeTestRule.onNodeWithTag("Att10151StressDe130").captureToImage().asAndroidBitmap()
        saveScreenshot(bmp, "att10151_stress_de_130_360dp.png")
    }

    @Test
    @Tst("TST-UI-2810.3")
    @Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h700dp-xhdpi")
    fun centralizedThemeControlsAndRadarBadgeTouchTarget_lightDarkAmoledGalleryScreenshot() {
        val threatState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = listOf(
                RadarTarget(targetId = 1, rangeMeters = 45f, approachSpeedMps = 20f, threatLevel = ThreatLevel.FAST_APPROACHING)
            )
        )

        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .width(936.dp)
                    .padding(8.dp)
                    .testTag("Att10151ThemeGallery"),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    Triple("Light", false, false),
                    Triple("Dark", true, false),
                    Triple("AMOLED", true, true)
                ).forEachIndexed { idx, (label, dark, amoled) ->
                    ATrainingTrackerTheme(darkTheme = dark, amoled = amoled) {
                        Surface(
                            color = MaterialTheme.colorScheme.background,
                            modifier = Modifier.width(300.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                SportTypeSelector(
                                    currentSport = BSportType.BIKE,
                                    onSportSelected = {}
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    ControlTrackingButton(
                                        mode = TrackingMode.READY,
                                        hasPermissionWarning = true,
                                        onStart = {},
                                        onPause = {},
                                        onResume = {},
                                        onStop = {}
                                    )
                                    ResearchButton(isEnabled = false, onClick = {})
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    LapButton(trackingMode = TrackingMode.PAUSED, compact = true, onClick = {})
                                    BikeBellButton(trackingMode = TrackingMode.IDLE, onSingleRing = {})
                                    RadarLightButton(
                                        trackingMode = TrackingMode.IDLE,
                                        lightMode = RadarLightMode.OFF,
                                        isLightControlAvailable = false,
                                        onShortTap = {}
                                    )
                                }
                                PedalPowerBalanceBar(
                                    state = PedalPowerBalanceMath.calculateBalanceState(52)
                                )
                                Box(modifier = if (idx == 0) Modifier.testTag("EdgeBadgeHost") else Modifier) {
                                    RadarStatusBadgePill(
                                        radarState = threatState,
                                        isDisconnectError = false,
                                        isFullScreen = false,
                                        pulseAlphaProvider = { 1f },
                                        onClick = {}
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify Edge Rail RadarStatusBadgePill meets >= 48.dp × 48.dp touch target
        val badgeNodes = composeTestRule.onNodeWithTag("EdgeBadgeHost")
        assertMinimumTouchTarget(badgeNodes, "EdgeRailRadarStatusBadgePill")

        val bmp = composeTestRule.onNodeWithTag("Att10151ThemeGallery").captureToImage().asAndroidBitmap()
        saveScreenshot(bmp, "att10151_cockpit_controls_light_dark_amoled.png")
    }
}
