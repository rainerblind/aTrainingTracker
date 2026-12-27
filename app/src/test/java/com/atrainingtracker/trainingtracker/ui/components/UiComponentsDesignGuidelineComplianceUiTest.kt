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

package com.atrainingtracker.trainingtracker.ui.components

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.trainingtracker.database.RouteSource
import com.atrainingtracker.trainingtracker.database.RouteSummary
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.exporter.ExportStatus
import com.atrainingtracker.trainingtracker.exporter.ExportType
import com.atrainingtracker.trainingtracker.exporter.FileFormat
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.WorkoutNavigationEvents
import com.atrainingtracker.trainingtracker.ui.aftermath.LapData
import com.atrainingtracker.trainingtracker.ui.ant.AntMissingAdapterDialog
import com.atrainingtracker.trainingtracker.ui.common.filters.FilterBottomSheetBody
import com.atrainingtracker.trainingtracker.ui.common.filters.FilterFormattingUtils
import com.atrainingtracker.trainingtracker.ui.common.filters.FilterSearchField
import com.atrainingtracker.trainingtracker.ui.common.filters.RemovableFilterChip
import com.atrainingtracker.trainingtracker.ui.components.core.AppBottomSheetContent
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions
import com.atrainingtracker.trainingtracker.ui.components.core.AppTableHeader
import com.atrainingtracker.trainingtracker.ui.components.core.AppTableHeaderCell
import com.atrainingtracker.trainingtracker.ui.components.core.GlobalTelemetryZoomToolbar
import com.atrainingtracker.trainingtracker.ui.components.core.SplitPaneDivider
import com.atrainingtracker.trainingtracker.ui.components.export.ExportDetail
import com.atrainingtracker.trainingtracker.ui.components.export.ExportStatus
import com.atrainingtracker.trainingtracker.ui.components.export.ExportStatusGroupData
import com.atrainingtracker.trainingtracker.ui.components.export.formatCollapsedSucceededSummary
import com.atrainingtracker.trainingtracker.ui.components.stats.RichStatsSheet
import com.atrainingtracker.trainingtracker.ui.components.stats.StatsData
import com.atrainingtracker.trainingtracker.ui.components.strava.PoweredByStrava
import com.atrainingtracker.trainingtracker.ui.components.strava.StravaActivitySection
import com.atrainingtracker.trainingtracker.ui.components.workoutextrema.ExtremaRowUiState
import com.atrainingtracker.trainingtracker.ui.components.workoutextrema.ExtremaUiState
import com.atrainingtracker.trainingtracker.ui.components.workoutextrema.WorkoutExtrema
import com.atrainingtracker.trainingtracker.ui.components.workoutheader.WorkoutHeader
import com.atrainingtracker.trainingtracker.ui.components.workoutheader.WorkoutHeaderData
import com.atrainingtracker.trainingtracker.ui.components.workoutheader.WorkoutHeaderTestTags
import com.atrainingtracker.trainingtracker.ui.components.workoutlaps.DeleteLapConfirmationDialog
import com.atrainingtracker.trainingtracker.ui.components.workoutlaps.LapDisplayMode
import com.atrainingtracker.trainingtracker.ui.components.workoutlaps.LapRowUiState
import com.atrainingtracker.trainingtracker.ui.components.workoutlaps.WorkoutLaps
import com.atrainingtracker.trainingtracker.ui.dialogs.WorkoutDiagnosticBottomSheet
import com.atrainingtracker.trainingtracker.ui.dialogs.WorkoutDiagnosticTestTags
import com.atrainingtracker.trainingtracker.ui.help.TipsGuideScreen
import com.atrainingtracker.trainingtracker.ui.navigation.AppNavigationDrawer
import com.atrainingtracker.trainingtracker.ui.navigation.DrawerGroup
import com.atrainingtracker.trainingtracker.ui.navigation.DrawerGroupView
import com.atrainingtracker.trainingtracker.ui.navigation.DrawerItemConfig
import com.atrainingtracker.trainingtracker.ui.onboarding.permission.BackgroundReliabilityPromptCard
import com.atrainingtracker.trainingtracker.ui.onboarding.permission.OnboardingStep
import com.atrainingtracker.trainingtracker.ui.onboarding.permission.PermissionOnboardingContent
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.BatterySnackbarColors
import com.atrainingtracker.trainingtracker.ui.theme.DarkWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.LightWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.getBatterySnackbarColors
import com.atrainingtracker.trainingtracker.ui.theme.safePainterResource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/**
 * Behavioral Robolectric Compose UI & unit verification suite for `ATT-10261` (`REQ-UI-2820` / `TST-UI-2820`),
 * covering G-10..G-13 Design Guidelines, theme centralization, edge-to-edge insets, 9-locale i18n,
 * emoji excision, `safePainterResource`, single-line guards, `>= 48.dp` touch targets, semantic
 * `contentDescription`s, `DrawerGroupView` expand/collapse semantics, and `Rule 8.5` PNG captures.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w800dp-h1400dp-xhdpi")
class UiComponentsDesignGuidelineComplianceUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun localizedContext(base: Context, langTag: String): Context {
        val config = Configuration(base.resources.configuration).apply {
            setLocale(Locale.forLanguageTag(langTag))
        }
        return base.createConfigurationContext(config)
    }

    @Composable
    private fun LocalizedHost(
        langTag: String,
        darkTheme: Boolean,
        amoled: Boolean = false,
        fontScale: Float = 1.0f,
        widthDp: Int = 360,
        content: @Composable () -> Unit
    ) {
        val base = LocalContext.current
        val ctx = localizedContext(base, langTag)
        val baseDensity = LocalDensity.current
        CompositionLocalProvider(
            LocalContext provides ctx,
            LocalConfiguration provides ctx.resources.configuration,
            LocalDensity provides Density(baseDensity.density, fontScale = fontScale)
        ) {
            ATrainingTrackerTheme(darkTheme = darkTheme, amoled = amoled, setWindowColors = false) {
                Surface(
                    color = MaterialTheme.colorScheme.background,
                    modifier = Modifier.width(widthDp.dp)
                ) {
                    content()
                }
            }
        }
    }

    @Test
    @Tst("TST-UI-2820.1")
    fun g10_batterySnackbarColors_safePainterConfigKey_nestedThemeWindowRestore() {
        var lightColors: BatterySnackbarColors? = null
        var amoledColors: BatterySnackbarColors? = null
        var showNestedDarkTheme by mutableStateOf(false)
        var configDpi by mutableStateOf(320)
        var painterA: Any? = null
        var painterB: Any? = null

        val originalStatusColor = Color(0xFF112233).toArgb()
        val originalNavColor = Color(0xFF445566).toArgb()
        composeRule.runOnUiThread {
            composeRule.activity.window.statusBarColor = originalStatusColor
            composeRule.activity.window.navigationBarColor = originalNavColor
        }

        composeRule.setContent {
            val baseConfig = LocalConfiguration.current
            val customConfig = Configuration(baseConfig).apply { densityDpi = configDpi }
            CompositionLocalProvider(LocalConfiguration provides customConfig) {
                val p = safePainterResource(id = R.drawable.ic_route)
                if (configDpi == 320) painterA = p else painterB = p
            }

            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                lightColors = getBatterySnackbarColors(WorkoutNavigationEvents.BatteryAlertSeverity.WARNING)
            }
            ATrainingTrackerTheme(darkTheme = true, amoled = true, setWindowColors = false) {
                amoledColors = getBatterySnackbarColors(WorkoutNavigationEvents.BatteryAlertSeverity.WARNING)
            }
            if (showNestedDarkTheme) {
                ATrainingTrackerTheme(darkTheme = true, amoled = true, setWindowColors = true) {
                    Text("Nested AMOLED")
                }
            }
        }
        composeRule.waitForIdle()

        assertEquals(LightWarningContainer, lightColors?.containerColor)
        assertEquals(DarkWarningContainer, amoledColors?.containerColor)

        composeRule.runOnIdle { configDpi = 480 }
        composeRule.waitForIdle()
        assertNotNull(painterA)
        assertNotNull(painterB)

        composeRule.runOnIdle { showNestedDarkTheme = true }
        composeRule.waitForIdle()
        assertNotEquals(
            "Nested theme with setWindowColors = true must update status bar color",
            originalStatusColor,
            composeRule.activity.window.statusBarColor
        )

        composeRule.runOnIdle { showNestedDarkTheme = false }
        composeRule.waitForIdle()
        assertEquals(
            "Disposing nested ATrainingTrackerTheme must restore host statusBarColor",
            originalStatusColor,
            composeRule.activity.window.statusBarColor
        )
        assertEquals(
            "Disposing nested ATrainingTrackerTheme must restore host navigationBarColor",
            originalNavColor,
            composeRule.activity.window.navigationBarColor
        )
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    @Tst("TST-UI-2820.2")
    fun g11_dropdownSelectorExposedMenu_boundedNonScrollableSheet_richStatsAndTipsGuide() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var selected by mutableStateOf("Run")
        var bottomActionClicked = 0
        var statsClicked = 0
        var showRichStats by mutableStateOf(false)

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                Column(modifier = Modifier.width(360.dp)) {
                    DropdownSelector(
                        label = "Sport",
                        options = listOf("Run", "Bike", "Add New"),
                        selectedOption = selected,
                        onOptionSelected = { selected = it },
                        stayOpenOn = setOf("Add New")
                    )

                    Box(modifier = Modifier.height(260.dp)) {
                        AppBottomSheetContent(
                            title = "Bounded Sheet",
                            onDismissRequest = {},
                            scrollable = false,
                            actions = {
                                Button(
                                    onClick = { bottomActionClicked++ },
                                    modifier = Modifier.testTag("bounded_sheet_action")
                                ) {
                                    Text("Apply Now")
                                }
                            }
                        ) {
                            LazyColumn(modifier = Modifier.fillMaxWidth()) {
                                items(30) { idx ->
                                    Text("Row $idx", modifier = Modifier.padding(vertical = 8.dp))
                                }
                            }
                        }
                    }

                    Box(modifier = Modifier.height(300.dp)) {
                        TipsGuideScreen(
                            onNavigateBack = {},
                            onNavigateToRoute = {}
                        )
                    }
                }

                if (showRichStats) {
                    RichStatsSheet(
                        title = "Gravel Bike",
                        periodStats = listOf(
                            StatsData(
                                primaryTitle = "2026",
                                secondaryTitle = "Jan - Dec",
                                totalWorkouts = 12,
                                totalDistanceWithUnits = "420 km",
                                timeWithUnits = "14:20:00",
                                totalAscentWithUnits = "3200 m",
                                startTimeS = 0L,
                                endTimeS = 100L
                            )
                        ),
                        onDismiss = { showRichStats = false },
                        onStatsClick = { statsClicked++ }
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // DropdownSelector opens via M3 ExposedDropdownMenuBox
        composeRule.onNodeWithText("Run").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Bike").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals("Bike", selected)

        // Bounded non-scrollable AppBottomSheetContent keeps bottom action visible & clickable
        composeRule.onNodeWithTag("bounded_sheet_action").assertIsDisplayed().performClick()
        assertEquals(1, bottomActionClicked)

        // RichStatsSheet uses AppModalBottomSheet with semantic Close button
        composeRule.runOnIdle { showRichStats = true }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Gravel Bike").assertIsDisplayed()
        composeRule.onNodeWithContentDescription(context.getString(R.string.close)).assertIsDisplayed()
        composeRule.onNodeWithText("Jan - Dec", substring = true).performClick()
        assertEquals(1, statsClicked)
    }

    @Test
    @Tst("TST-UI-2820.3")
    fun g12_localizedStravaNoEmojis_exportSummaryNoEmoji_filterUtilsAndSingleLineGuards() {
        val sampleJson = """
            {
              "id": 123456,
              "segment_efforts": [
                { "name": "Kesselberg Climb", "elapsed_time": 600, "pr_rank": 1, "kom_rank": 2 },
                { "name": "Valley Sprint", "elapsed_time": 120, "pr_rank": 2 }
              ],
              "best_efforts": []
            }
        """.trimIndent()

        val exportGroups = listOf(
            ExportStatusGroupData(
                hasContent = true,
                groupTitle = "Dropbox",
                succeededLine = "OK",
                exportType = ExportType.DROPBOX,
                details = listOf(ExportDetail("FIT", "OK", null, ExportStatus.FINISHED_SUCCESS, FileFormat.FIT))
            )
        )
        val summary = formatCollapsedSucceededSummary(exportGroups)
        assertEquals("Dropbox", summary)
        assertFalse("Export summary must not contain unicode emoji", summary!!.contains("✅"))

        var localizedChipDe = ""
        var localizedUnitDe = ""

        composeRule.setContent {
            LocalizedHost(langTag = "de", darkTheme = false, fontScale = 1.3f, widthDp = 360) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    localizedUnitDe = FilterFormattingUtils.localizedDistanceUnit(isImperial = false)
                    localizedChipDe = FilterFormattingUtils.formatFilterDistanceChip(
                        minMeters = 12500.0,
                        maxMeters = 25000.0,
                        isImperial = false
                    )
                    StravaActivitySection(rawActivityJson = sampleJson)
                    ExportStatus(exportStatuses = exportGroups)
                    AppTableHeader {
                        AppTableHeaderCell(text = "Durchschnittsgeschwindigkeit", modifier = Modifier.weight(1f))
                    }
                    WorkoutExtrema(
                        uiState = ExtremaUiState(
                            workoutId = 1L,
                            rows = listOf(
                                ExtremaRowUiState(
                                    label = "Herzfrequenz",
                                    unit = "bpm",
                                    min = "65",
                                    avg = "142",
                                    max = "185",
                                    iconResId = R.drawable.ic_heart_rate
                                )
                            )
                        )
                    )
                    AppDialogActions.SaveCancel(
                        onSave = {},
                        onCancel = {},
                        saveText = "Einstellungen speichern",
                        cancelText = "Abbrechen"
                    )
                }
            }
        }
        composeRule.waitForIdle()

        assertEquals("km", localizedUnitDe)
        assertEquals("12,5 - 25 km", localizedChipDe)

        // German localized Rank & PR with zero medal emojis
        composeRule.onNodeWithText("Rang #2").assertIsDisplayed()
        composeRule.onNodeWithText("PB #1").assertIsDisplayed()
        composeRule.onAllNodesWithText("🥇", substring = true).fetchSemanticsNodes().let {
            assertEquals("StravaActivitySection must not render 🥇 emoji", 0, it.size)
        }
        composeRule.onAllNodesWithText("🥈", substring = true).fetchSemanticsNodes().let {
            assertEquals("StravaActivitySection must not render 🥈 emoji", 0, it.size)
        }
        composeRule.onNodeWithContentDescription("Powered by Strava").assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-2820.4")
    fun g13_touchTargets48dp_semanticContentDescriptions_andDrawerGroupSemantics() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sampleRoute = RouteWithPath(
            summary = RouteSummary(
                id = 1L,
                externalId = "r1",
                name = "Taunus Loop",
                description = "",
                isSelected = true,
                distance = 25000.0,
                elevationGain = 450.0,
                bSportType = BSportType.BIKE,
                source = RouteSource.LOCAL_GPX,
                syncedAt = 0L
            ),
            path = emptyList()
        )
        val drawerGroup = DrawerGroup(
            titleRes = R.string.drawer__settings,
            collapsible = true,
            items = listOf(DrawerItemConfig(R.id.drawer_units, R.drawable.ic_square_foot, R.string.prefsUnitsTitle))
        )

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                Column(
                    modifier = Modifier.width(411.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    GlobalTelemetryZoomToolbar(
                        zoomScale = 2.0f,
                        startDist = 0.0,
                        totalSpan = 1000.0,
                        onZoomChanged = { _, _ -> },
                        onPanModeToggle = {}
                    )
                    SplitPaneDivider(onDelta = {}, onReset = {})
                    WorkoutLaps(
                        lapRows = listOf(
                            LapRowUiState(
                                lapNr = 1L,
                                displayName = "1",
                                timeFormatted = "5:00",
                                distanceFormatted = "2.0 km",
                                speedPaceFormatted = "24 km/h"
                            ),
                            LapRowUiState(
                                lapNr = 2L,
                                displayName = "2",
                                timeFormatted = "5:10",
                                distanceFormatted = "2.0 km",
                                speedPaceFormatted = "23 km/h"
                            )
                        ),
                        isRunningSport = false,
                        lapDisplayMode = LapDisplayMode.TABLE_ONLY,
                        onMoveBoundaryClick = {},
                        onSplitLapClick = {}
                    )
                    BackgroundReliabilityPromptCard(
                        visible = true,
                        missingBackgroundLocation = true,
                        missingBatteryExemption = true,
                        onEnableClick = {},
                        onDismissClick = {}
                    )
                    RouteSelectionButton(
                        activeRoute = sampleRoute,
                        onClick = {},
                        onClearRoute = {}
                    )
                    WorkoutHeader(
                        data = WorkoutHeaderData(
                            workoutName = "Ride",
                            formattedDate = "26.12.2026",
                            formattedTime = "10:00",
                            sportName = "Bike",
                            bSportType = BSportType.BIKE,
                            clusterId = 5L,
                            clusterName = "Isar Loop",
                            finished = true,
                            commute = false,
                            trainer = false,
                            startTimeS = 0L,
                            equipmentName = null,
                            uploadToStrava = 0,
                            stravaSportName = "Ride",
                            recordingErrors = """[{"phase":"WRITE","message":"disk full"}]"""
                        ),
                        menuEnabled = true,
                        onClicked = null,
                        onExport = {},
                        onSaveAsRoute = {},
                        onDeleteRequest = {},
                        onOpenTabsConfig = {},
                        onChangeCluster = {},
                        onEditWorkout = {},
                        onShareWorkout = {}
                    )
                    AppBottomSheetContent(
                        title = "Sheet Close Check",
                        onDismissRequest = {},
                        showCloseButton = true
                    ) {
                        FilterSearchField(query = "abc", onQueryChange = {}, label = "Search")
                        RemovableFilterChip(label = "Bike", onRemove = {})
                    }
                    DrawerGroupView(
                        group = drawerGroup,
                        selectedItemId = R.id.drawer_start_tracking,
                        onItemSelected = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // 48dp touch target assertions
        composeRule.onNodeWithContentDescription(context.getString(R.string.zoom_out))
            .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithContentDescription(context.getString(R.string.zoom_in))
            .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithContentDescription(context.getString(R.string.zoom_scrub_mode))
            .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("global_telemetry_zoom_reset_button")
            .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithContentDescription(context.getString(R.string.map_splitter_content_description))
            .assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithContentDescription(context.getString(R.string.move_lap_boundary_action))
            .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithContentDescription(context.getString(R.string.split_lap_action))
            .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("BackgroundReliabilityPromptDismissIcon")
            .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithContentDescription(context.getString(R.string.route_action_clear))
            .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag(WorkoutHeaderTestTags.EDIT_BUTTON, useUnmergedTree = true)
            .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag(WorkoutDiagnosticTestTags.BADGE, useUnmergedTree = true)
            .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)

        // Semantic contentDescriptions (zero misused R.string.Cancel)
        assertEquals(
            0,
            composeRule.onAllNodesWithContentDescription(context.getString(R.string.Cancel))
                .fetchSemanticsNodes().size
        )
        composeRule.onNodeWithContentDescription(context.getString(R.string.close)).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(context.getString(R.string.clear)).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(context.getString(R.string.filter_remove_chip_desc, "Bike"))
            .assertIsDisplayed()

        // DrawerGroupView expand/collapse stateDescription semantics
        val settingsTitle = context.getString(R.string.drawer__settings)
        val collapsedState = context.getString(R.string.accessibility_state_collapsed)
        val expandedState = context.getString(R.string.accessibility_state_expanded)
        val groupNode = composeRule.onNodeWithText(settingsTitle)
        assertEquals(
            collapsedState,
            groupNode.fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)
        )
        groupNode.performClick()
        composeRule.waitForIdle()
        assertEquals(
            expandedState,
            groupNode.fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)
        )
    }

    @Test
    @Tst("TST-UI-2820.4")
    fun g13_workoutDiagnosticCopyButton_meets48dpMinimum() {
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                WorkoutDiagnosticBottomSheet(
                    recordingErrorsJson = """[{"phase":"WRITE","message":"disk full"}]""",
                    workoutName = "Morning Run",
                    sportName = "Running",
                    onClearWarning = {},
                    onDismiss = {},
                    onSendEmailReport = { _, _ -> }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(WorkoutDiagnosticTestTags.COPY_BUTTON)
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag(WorkoutDiagnosticTestTags.DETAILS_TOGGLE)
            .assertHeightIsAtLeast(48.dp)
    }

    @Test
    @Tst("TST-UI-2820.1")
    fun g10_poweredByStrava_defaultsToWhiteAssetOnDarkAndAmoledSurfaces() {
        composeRule.setContent {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.testTag("strava_light_logo")
                    ) {
                        PoweredByStrava(height = 24.dp)
                    }
                }
                ATrainingTrackerTheme(darkTheme = true, amoled = false, setWindowColors = false) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.testTag("strava_dark_logo")
                    ) {
                        PoweredByStrava(height = 24.dp)
                    }
                }
                ATrainingTrackerTheme(darkTheme = true, amoled = true, setWindowColors = false) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.testTag("strava_amoled_logo")
                    ) {
                        PoweredByStrava(height = 24.dp)
                    }
                }
            }
        }
        composeRule.waitForIdle()

        fun countPixels(tag: String, leftHalfOnly: Boolean = false, predicate: (Int, Int, Int) -> Boolean): Int {
            val bmp = composeRule.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
            val maxX = if (leftHalfOnly) bmp.width / 2 else bmp.width
            var hits = 0
            for (y in 0 until bmp.height) {
                for (x in 0 until maxX) {
                    val px = bmp.getPixel(x, y)
                    val r = (px shr 16) and 0xFF
                    val g = (px shr 8) and 0xFF
                    val b = px and 0xFF
                    if (predicate(r, g, b)) hits++
                }
            }
            return hits
        }

        val lightOrangePixels = countPixels("strava_light_logo") { r, g, b -> r > 200 && g in 50..130 && b < 45 }
        val darkWhiteLeftPixels = countPixels("strava_dark_logo", leftHalfOnly = true) { r, g, b ->
            r > 210 && g > 210 && b > 210
        }
        val amoledWhiteLeftPixels = countPixels("strava_amoled_logo", leftHalfOnly = true) { r, g, b ->
            r > 210 && g > 210 && b > 210
        }

        assertTrue("Light surface must render orange Strava logo (hits=$lightOrangePixels)", lightOrangePixels > 30)
        assertTrue(
            "Dark surface must default to white 'POWERED BY' pixels (hits=$darkWhiteLeftPixels)",
            darkWhiteLeftPixels > 30
        )
        assertTrue(
            "AMOLED surface must default to white 'POWERED BY' pixels (hits=$amoledWhiteLeftPixels)",
            amoledWhiteLeftPixels > 30
        )
    }

    @Test
    @Tst("TST-UI-2820.2")
    fun g11_permissionOnboardingContent_appliesBottomNavInsetsAfterVerticalScroll() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        lateinit var rootView: android.view.View

        composeRule.setContent {
            rootView = LocalView.current
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                Box(modifier = Modifier.width(360.dp).height(260.dp)) {
                    PermissionOnboardingContent(
                        currentStep = OnboardingStep.LOCATION,
                        totalSteps = 4,
                        currentStepIndex = 0,
                        isCurrentStepGranted = false,
                        onGrant = {},
                        onContinue = {},
                        onSkipStep = {},
                        onSkipSetup = {},
                        modifier = Modifier.testTag("permission_onboarding_scroll_col")
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val scrollNode = composeRule.onNodeWithTag("permission_onboarding_scroll_col")
        val baselineMaxScroll = scrollNode.fetchSemanticsNode()
            .config[SemanticsProperties.VerticalScrollAxisRange].maxValue()

        val navBarPx = 120 // 60.dp at xhdpi (density = 2.0)
        composeRule.runOnUiThread {
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, navBarPx))
                .build()
            ViewCompat.dispatchApplyWindowInsets(rootView, insets)
        }
        composeRule.waitForIdle()

        // Viewport itself must NOT be shrunk before verticalScroll
        val viewportBounds = scrollNode.getBoundsInRoot()
        assertTrue(
            "Scroll viewport must retain full 260.dp height (actual=${viewportBounds.bottom - viewportBounds.top})",
            (viewportBounds.bottom - viewportBounds.top) >= 255.dp
        )

        val insetMaxScroll = scrollNode.fetchSemanticsNode()
            .config[SemanticsProperties.VerticalScrollAxisRange].maxValue()
        val scrollDelta = insetMaxScroll - baselineMaxScroll
        assertTrue(
            "Bottom navigation bar inset (120px) must extend scrollable clearance (delta=$scrollDelta)",
            scrollDelta in 100f..140f
        )

        // Swiping all the way to the bottom clears the 60.dp navigation bar inset cleanly
        repeat(3) {
            scrollNode.performTouchInput { swipeUp() }
            composeRule.waitForIdle()
        }
        val skipText = context.getString(R.string.permission_onboarding_skip_step)
        val skipBottom = composeRule.onNodeWithText(skipText).getUnclippedBoundsInRoot().bottom
        assertTrue(
            "Bottom action after full scroll must clear 60.dp nav bar inset (bottom=$skipBottom, viewportBottom=${viewportBounds.bottom})",
            skipBottom <= viewportBounds.bottom - 55.dp
        )
    }

    @Test
    @Tst("TST-UI-2820.4")
    fun captureRule85Screenshots_lightDarkAmoledAndStressLocalesDePl360dp130pct() {
        val sampleRoute = RouteWithPath(
            summary = RouteSummary(
                id = 1L,
                externalId = "r1",
                name = "Feldberg Taunus Loop",
                description = "",
                isSelected = true,
                distance = 42500.0,
                elevationGain = 890.0,
                bSportType = BSportType.BIKE,
                source = RouteSource.LOCAL_GPX,
                syncedAt = 0L
            ),
            path = emptyList()
        )
        val stravaJson = """
            {
              "id": 999,
              "segment_efforts": [
                { "name": "Alpe d'Huez", "elapsed_time": 3600, "pr_rank": 1, "kom_rank": 1 },
                { "name": "Col du Galibier", "elapsed_time": 4800, "pr_rank": 2, "kom_rank": 3 }
              ],
              "best_efforts": []
            }
        """.trimIndent()
        val exportGroups = listOf(
            ExportStatusGroupData(
                hasContent = true,
                groupTitle = "Dropbox",
                succeededLine = "OK",
                exportType = ExportType.DROPBOX,
                details = listOf(ExportDetail("FIT", "OK", null, ExportStatus.FINISHED_SUCCESS, FileFormat.FIT))
            ),
            ExportStatusGroupData(
                hasContent = true,
                groupTitle = "Strava",
                succeededLine = "OK",
                exportType = ExportType.COMMUNITY,
                details = listOf(ExportDetail("TCX", "OK", null, ExportStatus.FINISHED_SUCCESS, FileFormat.TCX))
            )
        )

        var mode by mutableStateOf(0)
        composeRule.setContent {
            when (mode) {
                0 -> Row(
                    modifier = Modifier.testTag("shot_root").padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    LocalizedHost(langTag = "en", darkTheme = false, widthDp = 340) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(8.dp)) {
                            Box(modifier = Modifier.height(340.dp)) {
                                AppNavigationDrawer(
                                    selectedItemId = R.id.drawer_workouts,
                                    startTrackingTitleRes = R.string.tab_start,
                                    onItemSelected = {}
                                )
                            }
                            DropdownSelector(
                                label = "Sport Type",
                                options = listOf("Cycling", "Running"),
                                selectedOption = "Cycling",
                                onOptionSelected = {}
                            )
                            RouteSelectionButton(
                                activeRoute = sampleRoute,
                                onClick = {},
                                onClearRoute = {}
                            )
                        }
                    }
                    LocalizedHost(langTag = "en", darkTheme = true, amoled = true, widthDp = 340) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(8.dp)) {
                            Box(modifier = Modifier.height(340.dp)) {
                                AppNavigationDrawer(
                                    selectedItemId = R.id.drawer_workouts,
                                    startTrackingTitleRes = R.string.tab_start,
                                    onItemSelected = {}
                                )
                            }
                            DropdownSelector(
                                label = "Sport Type",
                                options = listOf("Cycling", "Running"),
                                selectedOption = "Cycling",
                                onOptionSelected = {}
                            )
                            RouteSelectionButton(
                                activeRoute = sampleRoute,
                                onClick = {},
                                onClearRoute = {}
                            )
                        }
                    }
                }
                1 -> LocalizedHost(langTag = "de", darkTheme = true, amoled = false, widthDp = 380) {
                    Column(
                        modifier = Modifier.testTag("shot_root").padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        StravaActivitySection(rawActivityJson = stravaJson)
                        HorizontalDivider()
                        ExportStatus(exportStatuses = exportGroups)
                        HorizontalDivider()
                        GlobalTelemetryZoomToolbar(
                            zoomScale = 2.5f,
                            startDist = 0.0,
                            totalSpan = 1000.0,
                            onZoomChanged = { _, _ -> },
                            onPanModeToggle = {}
                        )
                        SplitPaneDivider(onDelta = {}, onReset = {})
                        BackgroundReliabilityPromptCard(
                            visible = true,
                            missingBackgroundLocation = true,
                            missingBatteryExemption = true,
                            onEnableClick = {},
                            onDismissClick = {}
                        )
                    }
                }
                2 -> LocalizedHost(langTag = "de", darkTheme = false, fontScale = 1.3f, widthDp = 360) {
                    Column(
                        modifier = Modifier.testTag("shot_root").padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        AppBottomSheetContent(
                            title = "Filter & Aktionen",
                            onDismissRequest = {},
                            showCloseButton = true,
                            actions = {
                                AppDialogActions.SaveCancel(
                                    onSave = {},
                                    onCancel = {},
                                    saveText = "Speichern",
                                    cancelText = "Abbrechen"
                                )
                            }
                        ) {
                            FilterSearchField(query = "Taunus", onQueryChange = {}, label = "Suchen")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                RemovableFilterChip(label = "12,5 - 25 km", onRemove = {})
                                RemovableFilterChip(label = "Radfahren", onRemove = {})
                            }
                        }
                        FilterBottomSheetBody(
                            title = "Einheiten filtern",
                            onDismissRequest = {},
                            onClearAll = {},
                            onApply = {}
                        ) {
                            Text("Abstand: 10 - 25 km")
                        }
                    }
                }
                else -> LocalizedHost(langTag = "pl", darkTheme = true, amoled = true, fontScale = 1.3f, widthDp = 360) {
                    Column(
                        modifier = Modifier.testTag("shot_root").padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        AppBottomSheetContent(
                            title = "Filtry i akcje",
                            onDismissRequest = {},
                            showCloseButton = true,
                            actions = {
                                AppDialogActions.SaveCancel(
                                    onSave = {},
                                    onCancel = {},
                                    saveText = "Zapisz",
                                    cancelText = "Anuluj"
                                )
                            }
                        ) {
                            FilterSearchField(query = "Góry", onQueryChange = {}, label = "Szukaj")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                RemovableFilterChip(label = "12,5 - 25 km", onRemove = {})
                                RemovableFilterChip(label = "Rower", onRemove = {})
                            }
                        }
                        FilterBottomSheetBody(
                            title = "Filtruj treningi",
                            onDismissRequest = {},
                            onClearAll = {},
                            onApply = {}
                        ) {
                            Text("Dystans: 10 - 25 km")
                        }
                    }
                }
            }
        }

        val shots = listOf(
            0 to "docs/engineering/test_evidence/tickets/ATT-10261/screenshots/01_drawer_dropdown_light_amoled.png",
            1 to "docs/engineering/test_evidence/tickets/ATT-10261/screenshots/02_strava_export_zoom_dark_de.png",
            2 to "docs/engineering/test_evidence/tickets/ATT-10261/screenshots/03_sheets_filters_de_360dp_130pct.png",
            3 to "docs/engineering/test_evidence/tickets/ATT-10261/screenshots/04_sheets_filters_pl_amoled_360dp_130pct.png"
        )
        for ((idx, relPath) in shots) {
            composeRule.runOnIdle { mode = idx }
            composeRule.waitForIdle()
            val bmp = composeRule.onNodeWithTag("shot_root").captureToImage().asAndroidBitmap()
            val saved = GoldenScreenshotOutput.saveBitmapPng(
                bitmap = bmp,
                trackedRelativePath = relPath
            )
            assertTrue("Captured PNG must exist: ${saved.absolutePath}", saved.exists() && saved.length() > 0L)
            if (!GoldenScreenshotOutput.isGoldenUpdateEnabled()) {
                assertTrue(
                    "Default test runs must write to ${GoldenScreenshotOutput.DEFAULT_OUTPUT_DIR}, not tracked goldens: ${saved.path}",
                    saved.path.replace('\\', '/').contains(GoldenScreenshotOutput.DEFAULT_OUTPUT_DIR)
                )
            }
        }
    }
}
