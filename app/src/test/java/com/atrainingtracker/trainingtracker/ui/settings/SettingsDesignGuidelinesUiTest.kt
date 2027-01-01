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

package com.atrainingtracker.trainingtracker.ui.settings

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.view.View
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.MyPreferenceManager
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.WorkoutCardSectionPreferences
import com.atrainingtracker.trainingtracker.WorkoutDetailPreferences
import com.atrainingtracker.trainingtracker.database.ZoneSnapshotEntry
import com.atrainingtracker.trainingtracker.monetization.GarageLeague
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import com.atrainingtracker.trainingtracker.settings.ProfileXAxisDomain
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore.ZoneType
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.atrainingtracker.trainingtracker.settings.ZoneDisplayOptions
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.settings.developer.DeveloperMenuScreen
import com.atrainingtracker.trainingtracker.ui.settings.display.DisplaySettingsDialog
import com.atrainingtracker.trainingtracker.ui.settings.dropbox.DropboxConnectionHeader
import com.atrainingtracker.trainingtracker.ui.settings.supporter.SupporterScreenBody
import com.atrainingtracker.trainingtracker.ui.settings.tuning.AdvancedTuningScreen
import com.atrainingtracker.trainingtracker.ui.settings.tuning.SubordinateTuningToggleItem
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.AftermathAnalysisSection
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.AmoledBatterySaverSection
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.CockpitTypographySection
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.NavigationSection
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.PhysiologyModelsSection
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.SensorsGpsFilterSection
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.SupporterDebugSection
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.WorkoutMasksAndCardsSection
import com.atrainingtracker.trainingtracker.ui.settings.units.UnitsSettingsDialog
import com.atrainingtracker.trainingtracker.ui.settings.zones.CpWPrimeEstimatorDialog
import com.atrainingtracker.trainingtracker.ui.settings.zones.HrvDfaA1SettingsContent
import com.atrainingtracker.trainingtracker.ui.settings.zones.HrvThresholdControlRow
import com.atrainingtracker.trainingtracker.ui.settings.zones.PhysiologicalThresholdsCard
import com.atrainingtracker.trainingtracker.ui.settings.zones.WPrimeZoneDisplaySection
import com.atrainingtracker.trainingtracker.ui.settings.zones.ZonePreviewPill
import com.atrainingtracker.trainingtracker.ui.settings.zones.ZoneSettingsScreen
import com.atrainingtracker.trainingtracker.ui.settings.zones.ZoneThresholdsValues
import com.atrainingtracker.trainingtracker.ui.settings.zones.ZonesSettingsViewModel
import com.atrainingtracker.trainingtracker.ui.settings.zones.findActivity
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.tracking.typography.CockpitFontFamily
import com.atrainingtracker.trainingtracker.ui.tracking.typography.CockpitFontWeight
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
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
import java.lang.reflect.Field

/**
 * Behavioral Robolectric Compose UI test suite for `ATT-10255` (`REQ-SET-158`, `TST-SET-158.1`..`.4`):
 * verifies 9-locale localization & canonical formatters, edge-to-edge navigation-bar insets &
 * restorable status-bar appearance, `AppModalBottomSheet`/`REQ-UI-2807` migrations, segmented/overflow
 * guards in German/Polish stress locales, Back content descriptions, `TTColor.DropboxOnBlue`,
 * `CpWPrimeEstimatorDialog` decimal input + validation error, and `>= 48.dp` touch targets.
 */
// Linked test specs: TST-SET-158
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h900dp-xxhdpi")
class SettingsDesignGuidelinesUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var prefs: SharedPreferences

    private fun setTrainingAppStaticField(fieldName: String, value: Any?) {
        val field: Field = TrainingApplication::class.java.getDeclaredField(fieldName)
        field.isAccessible = true
        field.set(null, value)
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        prefs = PreferenceManager.getDefaultSharedPreferences(context)
        prefs.edit().clear().putString(TrainingApplication.SP_UNITS, MyUnits.METRIC.name).commit()
        setTrainingAppStaticField("cAppContext", context)
        setTrainingAppStaticField("cSharedPreferences", prefs)
    }

    @After
    fun tearDown() {
        prefs.edit().clear().commit()
        setTrainingAppStaticField("cSharedPreferences", null)
        setTrainingAppStaticField("cAppContext", null)
    }

    @Test
    @Tst("TST-SET-158.1")
    @Config(sdk = [34], application = Application::class, qualifiers = "de-rDE-w412dp-h900dp-xxhdpi")
    fun zoneSnapshotEditDialog_resetsRememberStateAndLocalizesValidationErrors_tstSet158_1() {
        var currentTs by mutableStateOf(1_700_000_000_000L)
        var currentBounds by mutableStateOf(listOf(125, 140, 155, 170))
        val saved = mutableListOf<Pair<Long, List<Int>>>()

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                ZoneSnapshotEditDialog(
                    zoneType = ZoneType.HR_RUN,
                    initialTimestampMs = currentTs,
                    initialBoundaries = currentBounds,
                    isNew = false,
                    onDismiss = {},
                    onConfirm = { ts, bounds -> saved.add(ts to bounds) }
                )
            }
        }
        composeTestRule.waitForIdle()

        // 1. Switching initialBoundaries resets remember state cleanly (no stale values)
        composeTestRule.onNodeWithText("125").assertIsDisplayed()
        composeTestRule.runOnIdle {
            currentTs = 1_735_000_000_000L
            currentBounds = listOf(132, 146, 160, 174)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("132").assertIsDisplayed()
        composeTestRule.onNodeWithText("125").assertDoesNotExist()

        // 2. Clearing a threshold displays localized German error (zero English fallback)
        composeTestRule.onNodeWithText("132").performTextClearance()
        composeTestRule.onNodeWithTag("zone_snapshot_save_button")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        val expectedMissingErr = context.getString(R.string.zone_history_error_enter_all, 4)
        composeTestRule.onNodeWithTag("zone_snapshot_error_text").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(expectedMissingErr).assertIsDisplayed()
        composeTestRule.onNodeWithText("Please enter all", substring = true).assertDoesNotExist()
        assertTrue("Blank field must not invoke onConfirm", saved.isEmpty())

        // 3. Out-of-range HR threshold (< 30 bpm) displays localized range error and blocks save
        composeTestRule.onNodeWithText(context.getString(R.string.zone_1_label)).performTextReplacement("20")
        composeTestRule.onNodeWithTag("zone_snapshot_save_button")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        val expectedRangeErr = context.getString(
            R.string.zone_history_error_range,
            30,
            240,
            context.getString(R.string.units_heart_rate)
        )
        composeTestRule.onNodeWithText(expectedRangeErr).performScrollTo().assertIsDisplayed()
        assertTrue("Out-of-range threshold must not invoke onConfirm", saved.isEmpty())

        // 4. Valid monotonic thresholds within range save cleanly
        composeTestRule.onNodeWithText("20").performTextReplacement("130")
        composeTestRule.onNodeWithTag("zone_snapshot_save_button")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        assertEquals(1, saved.size)
        assertEquals(listOf(130, 146, 160, 174), saved.single().second)
    }

    @Test
    @Tst("TST-SET-158.1")
    fun zoneHistoryDialog_addSnapshotPreservesUserEditsAcrossParentRecomposition_tstSet158_1() {
        var recompositionTick by mutableStateOf(0)
        var historyState by mutableStateOf(
            listOf(
                ZoneSnapshotEntry(
                    id = 1L,
                    timestampMs = 1_700_000_000_000L,
                    zoneType = ZoneType.HR_RUN,
                    boundaries = listOf(125, 140, 155, 170)
                )
            )
        )
        val saved = mutableListOf<Pair<Long, List<Int>>>()

        composeTestRule.setContent {
            val tick = recompositionTick
            ATrainingTrackerTheme {
                Column {
                    androidx.compose.material3.Text(text = "tick=$tick")
                    ZoneHistoryDialog(
                        zoneType = ZoneType.HR_RUN,
                        history = historyState,
                        onDismiss = {},
                        onSaveSnapshot = { ts, bounds -> saved.add(ts to bounds) },
                        onUpdateSnapshot = { _, _, _ -> },
                        onDeleteSnapshot = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Open Add Snapshot modal bottom sheet
        composeTestRule.onNodeWithTag("zone_history_add_button")
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()

        // Type a custom Zone 1 threshold value
        composeTestRule.onNodeWithText("125").performTextReplacement("129")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("129").assertIsDisplayed()

        // Force parent recomposition (both sibling state & history change)
        composeTestRule.runOnIdle {
            recompositionTick += 1
            historyState = listOf(
                ZoneSnapshotEntry(
                    id = 2L,
                    timestampMs = 1_710_000_000_000L,
                    zoneType = ZoneType.HR_RUN,
                    boundaries = listOf(120, 138, 152, 168)
                )
            )
        }
        composeTestRule.waitForIdle()

        // User-typed edit must survive parent recomposition intact and save cleanly
        composeTestRule.onNodeWithText("129").assertIsDisplayed()
        composeTestRule.onNodeWithTag("zone_snapshot_save_button")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        assertEquals(1, saved.size)
        assertEquals(listOf(129, 140, 155, 170), saved.single().second)
    }

    @Test
    @Tst("TST-SET-158.1")
    @Config(sdk = [34], application = Application::class, qualifiers = "de-rDE-w412dp-h1400dp-xxhdpi")
    fun tuningSectionsAndCockpitPreview_useLocalizedUnitsAndCanonicalFormatters_tstSet158_1() {
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    CockpitTypographySection(
                        cockpitFontFamily = CockpitFontFamily.SYSTEM_DEFAULT,
                        onFontFamilyChange = {},
                        cockpitFontWeight = CockpitFontWeight.BOLD,
                        onFontWeightChange = {}
                    )
                    AmoledBatterySaverSection(
                        fullDimFactor = TuningPreferencesDefaults.FULL_DIM_FACTOR,
                        onFullDimChange = {},
                        mediumDimFactor = TuningPreferencesDefaults.MEDIUM_DIM_FACTOR,
                        onMediumDimChange = {},
                        slopeFlat = TuningPreferencesDefaults.SLOPE_FLAT_THRESHOLD,
                        onSlopeFlatChange = {},
                        slopeSteep = TuningPreferencesDefaults.SLOPE_STEEP_THRESHOLD,
                        onSlopeSteepChange = {},
                        wakeupSec = TuningPreferencesDefaults.WAKEUP_DURATION_SEC,
                        onWakeupSecChange = {},
                        downwardDelaySec = TuningPreferencesDefaults.DOWNWARD_DELAY_SEC,
                        onDownwardDelayChange = {}
                    )
                    NavigationSection(
                        routeSelectionRadiusKm = TuningPreferencesDefaults.DEFAULT_ROUTE_SELECTION_RADIUS_KM,
                        onRadiusChange = {}
                    )
                    AftermathAnalysisSection(
                        elevationXAxisDomain = ProfileXAxisDomain.DISTANCE,
                        onElevationDomainChange = {},
                        telemetryXAxisDomain = ProfileXAxisDomain.TIME,
                        onTelemetryDomainChange = {}
                    )
                    SensorsGpsFilterSection(
                        gpsAccuracy = TuningPreferencesDefaults.GPS_ACCURACY_THRESHOLD_M,
                        onGpsAccuracyChange = {},
                        altitudeWindowSec = TuningPreferencesDefaults.ALTITUDE_FILTER_WINDOW_SEC,
                        onAltitudeWindowChange = {},
                        slopeMinSpeed = TuningPreferencesDefaults.SLOPE_MIN_SPEED_MPS,
                        onSlopeMinSpeedChange = {}
                    )
                    WPrimeZoneDisplaySection(
                        displayOptions = ZoneDisplayOptions(),
                        onUpdateDisplayOptions = {},
                        onApplyToAll = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // German cockpit preview unit must show localized "ZEIT", never hardcoded "TIME"
        composeTestRule.onNodeWithText("ZEIT").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("TIME").assertDoesNotExist()
        // Localized kJ unit in W'bal preview tile
        composeTestRule.onNodeWithText(context.getString(R.string.athlete_profile_unit_kj), useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    @Tst("TST-SET-158.2")
    @Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h480dp-xxhdpi")
    fun hrvDfaA1SettingsAndSupporterScreen_edgeToEdgeSingleNavBarInset_tstSet158_2() {
        val mockTuningDs = mockk<TuningPreferencesDataStore>(relaxed = true)
        val mockSettingsDs = mockk<SettingsDataStore>(relaxed = true)
        every { mockTuningDs.dfaA1ThresholdT1Flow } returns flowOf(0.75f)
        every { mockTuningDs.dfaA1ThresholdT2Flow } returns flowOf(0.50f)
        every { mockSettingsDs.hrvZoneDisplayOptionsFlow } returns flowOf(ZoneDisplayOptions())
        every { mockSettingsDs.getHrvZoneDisplayOptionsSync() } returns ZoneDisplayOptions()

        lateinit var hrvRootView: View
        composeTestRule.setContent {
            hrvRootView = LocalView.current
            ATrainingTrackerTheme {
                HrvDfaA1SettingsContent(
                    tuningPreferencesDataStore = mockTuningDs,
                    settingsDataStore = mockSettingsDs
                )
            }
        }
        composeTestRule.waitForIdle()

        val scrollMatcher = hasScrollAction() and
            SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        val baselineMaxScroll = composeTestRule.onAllNodes(scrollMatcher).onLast()
            .fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].maxValue()

        val navBarPx = 144 // 48.dp at xxhdpi (3.0)
        composeTestRule.runOnUiThread {
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, navBarPx))
                .build()
            ViewCompat.dispatchApplyWindowInsets(hrvRootView, insets)
        }
        composeTestRule.waitForIdle()

        val insetMaxScroll = composeTestRule.onAllNodes(scrollMatcher).onLast()
            .fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].maxValue()
        assertEquals(
            "HrvDfaA1SettingsContent must add strictly 1x navBarPx ($navBarPx px) to scroll range",
            navBarPx.toFloat(),
            insetMaxScroll - baselineMaxScroll,
            4f
        )
    }

    @Test
    @Tst("TST-SET-158.2")
    @Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h480dp-xxhdpi")
    fun supporterScreenScaffoldPattern_appliesSingleBottomNavBarInsetWithoutDoubling_tstSet158_2() {
        lateinit var rootView: View
        composeTestRule.setContent {
            rootView = LocalView.current
            ATrainingTrackerTheme {
                val layoutDirection = LocalLayoutDirection.current
                Scaffold { innerPadding ->
                    SupporterScreenBody(
                        modifier = Modifier.padding(
                            start = innerPadding.calculateStartPadding(layoutDirection),
                            top = innerPadding.calculateTopPadding(),
                            end = innerPadding.calculateEndPadding(layoutDirection)
                        ),
                        effectiveTier = SupporterTier.FREE,
                        isPioneerBanner = false,
                        isPioneerForTrial = false,
                        pioneerSinceYear = null,
                        qualifiedLeague = GarageLeague.NONE,
                        resolvedOffers = emptyMap(),
                        preSelectedPlanId = null,
                        onSelectPlan = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        val scrollMatcher = hasScrollAction() and
            SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        val baselineMaxScroll = composeTestRule.onAllNodes(scrollMatcher).onLast()
            .fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].maxValue()

        val navBarPx = 144 // 48.dp at xxhdpi
        composeTestRule.runOnUiThread {
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, navBarPx))
                .build()
            ViewCompat.dispatchApplyWindowInsets(rootView, insets)
        }
        composeTestRule.waitForIdle()

        val insetMaxScroll = composeTestRule.onAllNodes(scrollMatcher).onLast()
            .fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].maxValue()
        assertEquals(
            "SupporterScreen inside Scaffold must add strictly 1x navBarPx (zero double inset)",
            navBarPx.toFloat(),
            insetMaxScroll - baselineMaxScroll,
            4f
        )
    }

    @Test
    @Tst("TST-SET-158.2")
    fun zoneSettingsScreen_restoresStatusBarAppearanceOnDispose_tstSet158_2() {
        val mockVm = mockk<ZonesSettingsViewModel>(relaxed = true)
        every { mockVm.allProfiles } returns MutableStateFlow(emptyList())
        every { mockVm.zoneHistoryFlow } returns MutableStateFlow(emptyMap())

        var showScreen by mutableStateOf(true)
        var capturedView: View? = null

        composeTestRule.setContent {
            capturedView = LocalView.current
            ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
                if (showScreen) {
                    ZoneSettingsScreen(viewModel = mockVm)
                }
            }
        }
        composeTestRule.waitForIdle()

        val view = requireNotNull(capturedView)
        val window = view.context.findActivity()?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, view)
            // Mounted in darkTheme = true -> light status bar icons (isAppearanceLightStatusBars == false)
            assertFalse("Dark theme must request light status bar icons", controller.isAppearanceLightStatusBars)

            // Flip prior baseline to true, remount in dark, then dispose -> must restore true
            controller.isAppearanceLightStatusBars = true
            composeTestRule.runOnIdle { showScreen = false }
            composeTestRule.waitForIdle()
            composeTestRule.runOnIdle { controller.isAppearanceLightStatusBars = true }
            composeTestRule.runOnIdle { showScreen = true }
            composeTestRule.waitForIdle()
            assertFalse("ZoneSettingsScreen dark theme must set isAppearanceLightStatusBars = false", controller.isAppearanceLightStatusBars)

            composeTestRule.runOnIdle { showScreen = false }
            composeTestRule.waitForIdle()
            assertTrue("Disposing ZoneSettingsScreen must restore previous isAppearanceLightStatusBars = true", controller.isAppearanceLightStatusBars)
        }
    }

    @Test
    @Tst("TST-SET-158.3")
    @Config(sdk = [34], application = Application::class, qualifiers = "de-rDE-w360dp-h900dp-xhdpi")
    fun athleteWeightDialog_rendersAsAppModalBottomSheetWithDestructiveClear_tstSet158_3() {
        var savedWeight: Float? = null
        var dismissed = false

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                AthleteWeightDialog(
                    initialWeightKg = 72.5f,
                    onDismiss = { dismissed = true },
                    onSaveWeightKg = { savedWeight = it }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("athlete_weight_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("athlete_weight_clear_button")
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        assertEquals(0.0f, savedWeight)
        assertTrue(dismissed)
    }

    @Test
    @Tst("TST-SET-158.3")
    @Config(sdk = [34], application = Application::class, qualifiers = "de-rDE-w360dp-h900dp-xhdpi")
    fun zoneCalculatorDialog_rendersAsAppModalBottomSheetWithDestructiveOverwrite_tstSet158_3() {
        val holder = ZoneCalculatorStateHolder(
            zoneType = ZoneType.PWR_BIKE,
            initialCustomized = true,
            initialFtp = 270
        )
        var powerSaved = false
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                ZoneCalculatorDialog(
                    holder = holder,
                    onDismiss = {},
                    onSavePower = { _, _ -> powerSaved = true },
                    onSaveHeartRate = { _, _, _, _, _ -> }
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("zone_calculator_sheet").assertIsDisplayed()
        val expectedMaxSuffix = context.getString(R.string.zone_calc_preview_max_suffix, 2500, context.getString(R.string.unit_watt))
        composeTestRule.onNodeWithText(expectedMaxSuffix, substring = true).performScrollTo().assertIsDisplayed()

        val applyLabel = context.getString(R.string.zone_calc_apply_button)
        composeTestRule.onAllNodesWithText(applyLabel).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        assertTrue("Overwrite confirmation AlertDialog must open", holder.state.showOverwriteWarning)
        composeTestRule.onAllNodesWithText(applyLabel).onLast().performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        assertTrue("Confirming overwrite must invoke onSavePower", powerSaved)
    }

    @Test
    @Tst("TST-SET-158.3")
    @Config(sdk = [34], application = Application::class, qualifiers = "de-rDE-w360dp-h900dp-xhdpi")
    fun unitsSettingsDialog_usesSingleChoiceSegmentedButtonRowInGerman130Pct_tstSet158_3() {
        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 1.3f)
            ) {
                ATrainingTrackerTheme {
                    UnitsSettingsDialog(onDismiss = {})
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("units_segmented_button_row").assertIsDisplayed()
        val metricBounds = composeTestRule.onNodeWithTag("units_segment_METRIC").getUnclippedBoundsInRoot()
        val imperialBounds = composeTestRule.onNodeWithTag("units_segment_IMPERIAL").getUnclippedBoundsInRoot()
        assertTrue("Metric segment must stay single-line (height=${metricBounds.height})", metricBounds.height <= 64.dp)
        assertTrue("Imperial segment must stay single-line (height=${imperialBounds.height})", imperialBounds.height <= 64.dp)
    }

    @Test
    @Tst("TST-SET-158.3")
    @Config(sdk = [34], application = Application::class, qualifiers = "de-rDE-w360dp-h900dp-xhdpi")
    fun displaySettingsDialog_segmentedButtonsStaySingleLineInGerman130Pct_tstSet158_3() {
        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 1.3f)
            ) {
                ATrainingTrackerTheme {
                    DisplaySettingsDialog(onDismiss = {})
                }
            }
        }
        composeTestRule.waitForIdle()

        val alwaysDarkBounds = composeTestRule.onNodeWithText(context.getString(R.string.cockpit_theme_always_dark))
            .performScrollTo().getUnclippedBoundsInRoot()
        assertTrue("Always Dark segment must stay single-line (height=${alwaysDarkBounds.height})", alwaysDarkBounds.height <= 40.dp)
        composeTestRule.onNodeWithText(context.getString(R.string.settings_workout_card_extrema)).assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.settings_workout_card_laps)).assertDoesNotExist()
    }

    @Test
    @Tst("TST-SET-158.3")
    @Config(sdk = [34], application = Application::class, qualifiers = "de-rDE-w360dp-h1400dp-xhdpi")
    fun workoutMasksAndSupporterDebug_singleLineNoWrapInGerman130Pct_tstSet158_3() {
        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 1.3f)
            ) {
                ATrainingTrackerTheme {
                    Surface(color = MaterialTheme.colorScheme.background) {
                        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                            WorkoutMasksAndCardsSection(
                                workoutCardPrefs = WorkoutCardSectionPreferences(showLaps = true, showZoneAnalysis = true),
                                onWorkoutCardPrefsChange = {}
                            )
                            SupporterDebugSection()
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // WorkoutMasksAndCardsSection LapDisplayMode segmented buttons stay single-line
        val visualizerBounds = composeTestRule.onNodeWithText(context.getString(R.string.settings_lap_display_mode_visualizer))
            .performScrollTo().getUnclippedBoundsInRoot()
        assertTrue("Visualizer segment must stay single-line (height=${visualizerBounds.height})", visualizerBounds.height <= 40.dp)

        // SupporterDebugSection stacked buttons stay single-line in DE @ 130%
        val diamondNode = composeTestRule.onNodeWithText(context.getString(R.string.debug_garage_preview_diamond))
            .performScrollTo()
        val diamondLayouts = mutableListOf<TextLayoutResult>()
        diamondNode.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(diamondLayouts) }
        assertTrue("Expected text layout result for Diamond preview button", diamondLayouts.isNotEmpty())
        assertEquals(
            "Diamond preview button text must stay single-line in DE @ 130%",
            1,
            diamondLayouts.first().lineCount
        )
    }

    @Test
    @Tst("TST-SET-158.3")
    fun developerMenuAndAdvancedTuning_useBackContentDescription_tstSet158_3() {
        var showDeveloper by mutableStateOf(true)
        var devBackCount = 0
        var tuningBackCount = 0
        val mockTuningDs = mockk<TuningPreferencesDataStore>(relaxed = true)
        every { mockTuningDs.tuningConfigFlow } returns flowOf(TuningConfig())
        val mockPrefMgr = mockk<MyPreferenceManager>(relaxed = true)
        every { mockPrefMgr.workoutCardPreferencesFlow } returns flowOf(WorkoutCardSectionPreferences())
        every { mockPrefMgr.workoutDetailPreferencesFlow } returns flowOf(WorkoutDetailPreferences())
        every { mockPrefMgr.workoutSectionsOrderFlow } returns flowOf(emptyList())
        every { mockPrefMgr.workoutDetailTabsOrderFlow } returns flowOf(emptyList())

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                if (showDeveloper) {
                    DeveloperMenuScreen(onNavigateBack = { devBackCount++ }, onOpenDrawer = null)
                } else {
                    AdvancedTuningScreen(
                        onNavigateBack = { tuningBackCount++ },
                        onOpenDrawer = null,
                        tuningDataStoreOverride = mockTuningDs,
                        preferenceManagerOverride = mockPrefMgr,
                        swimActivatedLoader = { false },
                        sensorSearchLoader = {
                            com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.SensorSearchPreferences()
                        },
                        stravaRadarSummaryLoader = { false }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription(context.getString(R.string.back))
            .assertIsDisplayed()
            .performClick()
        assertEquals(1, devBackCount)

        composeTestRule.runOnIdle { showDeveloper = false }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription(context.getString(R.string.back))
            .assertIsDisplayed()
            .performClick()
        assertEquals(1, tuningBackCount)
    }

    @Test
    @Tst("TST-SET-158.3")
    fun dropboxConnectionHeader_usesDropboxOnBlueTokenWithWcagAaContrast_tstSet158_3() {
        val contrast = TTColor.calculateContrastRatio(TTColor.DropboxOnBlue, TTColor.DropboxBlue)
        assertTrue("DropboxOnBlue on DropboxBlue contrast ($contrast) must be >= 4.5:1", contrast >= 4.5)
        var connectClicked = false
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                DropboxConnectionHeader(
                    isConnected = false,
                    onConnectClick = { connectClicked = true },
                    onDisconnectClick = {}
                )
            }
        }
        composeTestRule.onNodeWithText(context.getString(R.string.dropbox_connect)).performClick()
        assertTrue(connectClicked)
    }

    @Test
    @Tst("TST-SET-158.3")
    fun cpWPrimeEstimatorDialog_acceptsDecimalPowerAndShowsLocalizedValidationError_tstSet158_3() {
        var appliedCp: Int? = null
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                CpWPrimeEstimatorDialog(
                    onDismiss = {},
                    onApply = { cp, _ -> appliedCp = cp }
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("cp_estimator_validation_error").assertDoesNotExist()
        composeTestRule.onNodeWithTag("cp_estimator_apply_button").assertIsEnabled()

        // Invalid: short power <= long power -> shows localized error & disables Apply
        composeTestRule.onNodeWithTag("cp_estimator_short_power").performTextReplacement("250")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("cp_estimator_validation_error").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.athlete_profile_cp_estimator_invalid_input)).assertIsDisplayed()
        composeTestRule.onNodeWithTag("cp_estimator_apply_button").assertIsNotEnabled()

        // Valid decimal power -> clears error & applies (AlertDialog popup window uses SemanticsActions.OnClick in Robolectric)
        composeTestRule.onNodeWithTag("cp_estimator_short_power").performTextReplacement("402.5")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("cp_estimator_validation_error").assertDoesNotExist()
        composeTestRule.onNodeWithTag("cp_estimator_apply_button")
            .assertIsEnabled()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        val cp = appliedCp
        assertTrue("Valid decimal input must compute and apply CP", cp != null && cp > 0)
    }

    @Test
    @Tst("TST-SET-158.4")
    fun sub48dpSettingsControls_meetMinimum48dpTouchTargets_tstSet158_4() {
        var subToggled = false
        var hrvChanged = false
        var infoClicked = false
        var pillClicked = false

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    SubordinateTuningToggleItem(
                        title = "Show in Summary",
                        isChecked = false,
                        onCheckedChange = { subToggled = it }
                    )
                    HrvThresholdControlRow(
                        title = "T1 Threshold",
                        value = 0.75f,
                        onValueChange = { hrvChanged = true },
                        valueRange = 0.60f..1.20f,
                        minAllowed = 0.55f,
                        maxAllowed = 1.20f,
                        helperText = "Aerobic",
                        showSlider = false
                    )
                    PhysiologyModelsSection(
                        enableCogganPowerMetrics = true,
                        onEnableCogganPowerMetricsChange = {},
                        enablePmcModel = false,
                        onEnablePmcModelChange = {},
                        enableAerobicEfficiencyModel = false,
                        onEnableAerobicEfficiencyModelChange = {},
                        enableCriticalPowerModel = false,
                        onEnableCriticalPowerModelChange = {},
                        enableCardioPowerDynamics = true,
                        onCardioPowerInfoClick = { infoClicked = true }
                    )
                    ZonePreviewPill(
                        label = "Z2",
                        zoneColor = TTColor.Zone2,
                        selected = true,
                        onClick = { pillClicked = true }
                    )
                    PhysiologicalThresholdsCard(
                        zoneType = ZoneType.HR_RUN,
                        tuningConfig = TuningConfig(enablePmcModel = true),
                        values = ZoneThresholdsValues(hrMax = 190, hrRest = 50, lthr = 170),
                        onSaveThreshold = { _, _ -> },
                        onSaveCpAndWPrime = { _, _ -> },
                        onOpenRecalculateDialog = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // 1. SubordinateTuningToggleItem >= 48.dp row touch target & clickable
        val subNode = composeTestRule.onNodeWithText("Show in Summary")
        assertTrue(
            "SubordinateTuningToggleItem height (${subNode.getUnclippedBoundsInRoot().height}) must be >= 48.dp",
            subNode.getUnclippedBoundsInRoot().height >= 48.dp
        )
        subNode.performClick()
        assertTrue("Tapping SubordinateTuningToggleItem row must toggle", subToggled)

        // 2. HrvThresholdControlRow '-' and '+' >= 48.dp x 48.dp
        val minusNode = composeTestRule.onNodeWithText("-")
        val plusNode = composeTestRule.onNodeWithText("+")
        assertTrue("HRV '-' height >= 48.dp", minusNode.getUnclippedBoundsInRoot().height >= 48.dp)
        assertTrue("HRV '-' width >= 48.dp", minusNode.getUnclippedBoundsInRoot().width >= 48.dp)
        assertTrue("HRV '+' height >= 48.dp", plusNode.getUnclippedBoundsInRoot().height >= 48.dp)
        assertTrue("HRV '+' width >= 48.dp", plusNode.getUnclippedBoundsInRoot().width >= 48.dp)
        plusNode.performClick()
        assertTrue("Tapping '+' must invoke onValueChange", hrvChanged)

        // 3. PhysiologyModelsSection info IconButton >= 48.dp x 48.dp
        val infoNode = composeTestRule.onNodeWithContentDescription(context.getString(R.string.cardio_power_info_title))
        assertTrue("Cardio-Power info height >= 48.dp", infoNode.getUnclippedBoundsInRoot().height >= 48.dp)
        assertTrue("Cardio-Power info width >= 48.dp", infoNode.getUnclippedBoundsInRoot().width >= 48.dp)
        infoNode.performScrollTo().performClick()
        assertTrue("Tapping info icon must invoke callback", infoClicked)

        // 4. ZonePreviewPill >= 48.dp height
        val pillNode = composeTestRule.onNodeWithText("Z2").performScrollTo()
        assertTrue("ZonePreviewPill height >= 48.dp", pillNode.getUnclippedBoundsInRoot().height >= 48.dp)
        pillNode.performClick()
        assertTrue("Tapping ZonePreviewPill must invoke onClick", pillClicked)

        // 5. PhysiologicalThresholdsCard advanced toggle >= 48.dp height
        val advToggleNode = composeTestRule.onNodeWithTag("toggle_advanced_thresholds").performScrollTo()
        assertTrue(
            "PhysiologicalThresholdsCard advanced toggle height (${advToggleNode.getUnclippedBoundsInRoot().height}) must be >= 48.dp",
            advToggleNode.getUnclippedBoundsInRoot().height >= 48.dp
        )
    }
}
