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

package com.atrainingtracker.banalservice.ui.sporttype

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager.SportTypeDbHelper
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.SportTypeEquipmentLinkManager
import com.atrainingtracker.trainingtracker.exporter.writer.ExportSportMapper
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutStatsSummary
import com.atrainingtracker.trainingtracker.ui.components.stats.StatsData
import com.atrainingtracker.trainingtracker.ui.settings.tuning.TuningAccordionSection
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.spyk
import io.mockk.unmockkAll
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Jetpack Compose UI tests for [EditSportTypeDialog] and [GoldenCheetahSubSportDropdown]
 * covering preset selection, custom text entry, clear/reset, indoor auto-fallback preview,
 * `osmRenderTheme`-preserving persistence, and `en`/`de`/`pl` `360.dp`/`1.3x` stress-locale layout
 * (`REQ-SET-143.3`, `REQ-SET-143.4`, `TST-SET-144.3`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class EditSportTypeDialogComposeTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var application: Application
    private lateinit var mockWorkoutRepository: WorkoutRepository

    @Before
    fun setUp() {
        val baseApp = ApplicationProvider.getApplicationContext<Application>()
        application = spyk(baseApp)
        every { application.applicationContext } returns application
        every { application.getString(R.string.sport_type_other) } returns "Other"
        every { application.getString(R.string.sport_type_run) } returns "Run"
        every { application.getString(R.string.sport_type_bike) } returns "Bike"
        every { application.getString(R.string.sport_type_walk) } returns "Walk"
        every { application.getString(R.string.sport_type_MTB) } returns "MTB"
        every { application.getString(R.string.sport_type_gravel) } returns "Gravel"
        every { application.getString(R.string.sport_type_hike) } returns "Hike"
        every { application.getString(R.string.sport_type_swim) } returns "Swimming"
        every { application.getString(R.string.stats_total) } returns "Total"

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.getAppContext() } returns application
        every { TrainingApplication.getMinWalkSpeed_mps() } returns 0.5
        every { TrainingApplication.getMaxWalkSpeed_mps() } returns 2.0
        every { TrainingApplication.getMaxRunSpeed_mps() } returns 6.0
        every { TrainingApplication.getMaxMTBSpeed_mps() } returns 7.0
        every { TrainingApplication.getMaxBikeSpeed_mps() } returns 15.0

        mockWorkoutRepository = mockk(relaxed = true)
        every { mockWorkoutRepository.workoutMutationEvents } returns MutableSharedFlow()
        every { mockWorkoutRepository.getSportTypeStats(any()) } returns WorkoutStatsSummary()
        WorkoutRepository.resetForTesting(mockWorkoutRepository)

        val mockLinksHelper = mockk<SportTypeEquipmentLinkManager>(relaxed = true)
        every { mockLinksHelper.getEquipmentIdsForSport(any()) } returns emptyList()
        mockkObject(SportTypeEquipmentLinkManager.Companion)
        every { SportTypeEquipmentLinkManager.getInstance(any()) } returns mockLinksHelper

        val mockEquipmentHelper = mockk<EquipmentDbHelper>(relaxed = true)
        every { mockEquipmentHelper.getEquipmentItems(any(), any()) } returns emptyList()
        EquipmentDbHelper.resetForTesting(mockEquipmentHelper)

        SportTypesRepository.resetForTesting(null)
        SportTypeDatabaseManager.resetForTesting(null)
        application.deleteDatabase(SportTypeDbHelper.DB_NAME)
    }

    @After
    fun tearDown() {
        SportTypesRepository.resetForTesting(null)
        SportTypeDatabaseManager.resetForTesting(null)
        application.deleteDatabase(SportTypeDbHelper.DB_NAME)
        WorkoutRepository.resetForTesting(null)
        EquipmentDbHelper.resetForTesting(null)
        unmockkAll()
    }

    private fun sampleItem(
        id: Long,
        name: String,
        bSportType: BSportType,
        gcName: String,
        gcSubSport: String,
        isEditable: Boolean = true,
        osmRenderTheme: String? = null
    ) = SportTypeItem(
        id = id,
        name = name,
        bSportType = bSportType,
        minSpeed = 2.0,
        maxSpeed = 10.0,
        stravaName = "Ride",
        tcxName = "Biking",
        gcName = gcName,
        gcSubSport = gcSubSport,
        linkedEquipmentIds = emptyList(),
        linkedEquipmentNames = "",
        isEditable = isEditable,
        firstUsed = null,
        lastUsed = null,
        statsData = StatsData(name, "Total", 0, "0", "0", "0"),
        osmRenderTheme = osmRenderTheme
    )

    private fun expandAdvancedOptions() {
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(application.getString(R.string.sport_type_advanced_options))
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        composeTestRule.waitUntil(timeoutMillis = 3000) {
            composeTestRule.onAllNodesWithTag("gc_subsport_field").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    @Tst("TST-SET-144.3")
    fun editSportTypeDialog_lockedBaseBike_editsAndSavesTrimmedGcSubSportPreservingOsmTheme() {
        val dbManager = SportTypeDatabaseManager.getInstance(application)
        dbManager.updateOsmRenderTheme(3L, "ROAD_TOURING")
        val viewModel = SportTypeViewModel(application, mockWorkoutRepository)
        var confirmed: SportTypeItem? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                EditSportTypeDialog(
                    item = sampleItem(
                        3L,
                        "Bike",
                        BSportType.BIKE,
                        "bike",
                        "",
                        isEditable = false,
                        osmRenderTheme = dbManager.getOsmRenderTheme(3L)
                    ),
                    viewModel = viewModel,
                    onDismiss = {},
                    onConfirm = {
                        confirmed = it
                        viewModel.saveSportType(it)
                    }
                )
            }
        }

        expandAdvancedOptions()

        // Field visible, clear button absent while blank
        composeTestRule.onNodeWithTag("gc_subsport_field").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("gc_subsport_clear_button").assertDoesNotExist()

        // Type custom SubSport with surrounding spaces, verify clear button appears, then save
        composeTestRule.onNodeWithTag("gc_subsport_field").performTextInput("  Bikepacking  ")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("gc_subsport_clear_button").assertIsDisplayed()

        composeTestRule.onNodeWithText(application.getString(R.string.save))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()

        assertEquals("Bikepacking", confirmed?.gcSubSport)
        composeTestRule.waitUntil(timeoutMillis = 3000) {
            dbManager.getGcSubSport(3L) == "Bikepacking"
        }
        assertEquals("Saving from EditSportTypeDialog must preserve osmRenderTheme", "ROAD_TOURING", dbManager.getOsmRenderTheme(3L))
    }

    @Test
    @Tst("TST-SET-144.3")
    fun editSportTypeDialog_indoorNamePreview_presetSelection_clearButton_andBaseTypeReset() {
        val viewModel = SportTypeViewModel(application, mockWorkoutRepository)
        var confirmed: SportTypeItem? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                EditSportTypeDialog(
                    item = sampleItem(9L, "Spinning", BSportType.BIKE, "bike", "Road", isEditable = true),
                    viewModel = viewModel,
                    onDismiss = {},
                    onConfirm = { confirmed = it }
                )
            }
        }

        expandAdvancedOptions()

        // Clear button resets to blank and live supportingText previews 'Automatic: Indoor Cycling'
        composeTestRule.onNodeWithTag("gc_subsport_field").performScrollTo()
        composeTestRule.onNodeWithTag("gc_subsport_clear_button")
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("gc_subsport_hint", useUnmergedTree = true)
            .assertTextContains("Automatic: Indoor Cycling")

        // Open preset dropdown via chevron toggle, pick 'Cyclocross', then switch Base Sport Type from Bike -> Run
        composeTestRule.onNodeWithTag("gc_subsport_dropdown_toggle")
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("gc_subsport_menu").assertIsDisplayed()
        composeTestRule.onNodeWithText("Cyclocross")
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("gc_subsport_field").assertTextContains("Cyclocross")

        composeTestRule.onNodeWithText(application.getString(R.string.basic_sport_type))
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(application.resources.getString(BSportType.RUN.stringResId))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(application.getString(R.string.save))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        assertEquals("Switching Base Sport Type must reset gcSubSport to blank", "", confirmed?.gcSubSport)
    }

    @Test
    @Tst("TST-SET-144.3")
    fun goldenCheetahSubSportDropdown_chevronToggle_opensDisplaysPresetsAndTogglesClosed() {
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                var value by remember { mutableStateOf("Gravel Cycling") }
                GoldenCheetahSubSportDropdown(
                    value = value,
                    onValueChange = { value = it },
                    presets = ExportSportMapper.recommendedGcSubSportsFor(
                        BSportType.BIKE, "gravel", "GravelRide", "Biking", "Gravel"
                    ),
                    autoFallbackSubSport = "Gravel Cycling"
                )
            }
        }

        composeTestRule.onNodeWithTag("gc_subsport_menu").assertDoesNotExist()
        composeTestRule.onNodeWithTag("gc_subsport_dropdown_toggle")
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("gc_subsport_menu").assertIsDisplayed()
        composeTestRule.onNodeWithText("Road").assertIsDisplayed()
        composeTestRule.onNodeWithText("Mountain").assertIsDisplayed()
        composeTestRule.onNodeWithText("Cyclocross").assertIsDisplayed()

        composeTestRule.onNodeWithTag("gc_subsport_dropdown_toggle")
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("gc_subsport_menu").assertDoesNotExist()
    }

    @Test
    @Tst("TST-SET-144.3")
    fun goldenCheetahSubSportDropdown_stressLocales360dp_130pct_fitsNarrowAccordionWithoutOverflow() {
        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeTestRule,
            baseContext = application,
            locales = listOf("en", "de", "pl"),
            widthDp = StressLocaleComposeTestHelper.COMPACT_WIDTH_DP,
            fontScale = StressLocaleComposeTestHelper.STRESS_FONT_SCALE,
            content = { _, _ ->
                ATrainingTrackerTheme {
                    var value by remember { mutableStateOf("Gravel Cycling") }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 8.dp)
                            .testTag("accordion_host")
                    ) {
                        TuningAccordionSection(
                            icon = Icons.Default.Tune,
                            title = "Advanced",
                            subtitle = "Mappings",
                            isExpanded = true,
                            onToggle = {}
                        ) {
                            GoldenCheetahSubSportDropdown(
                                value = value,
                                onValueChange = { value = it },
                                presets = ExportSportMapper.recommendedGcSubSportsFor(
                                    BSportType.BIKE, "gravel", "GravelRide", "Biking", "Gravel"
                                ),
                                autoFallbackSubSport = "Gravel Cycling"
                            )
                        }
                    }
                }
            },
            verify = { localeTag, _ ->
                val hostBounds = composeTestRule.onNodeWithTag("accordion_host").getUnclippedBoundsInRoot()
                val fieldBounds = composeTestRule.onNodeWithTag("gc_subsport_field").getUnclippedBoundsInRoot()
                val clearBounds = composeTestRule.onNodeWithTag("gc_subsport_clear_button").getUnclippedBoundsInRoot()

                composeTestRule.onNodeWithTag("gc_subsport_field").assertIsDisplayed()
                composeTestRule.onNodeWithTag("gc_subsport_clear_button").assertIsDisplayed()
                assertTrue(
                    "[$localeTag] Field right (${fieldBounds.right}) must fit within host (${hostBounds.right})",
                    fieldBounds.right <= hostBounds.right + 1.dp
                )
                assertTrue(
                    "[$localeTag] Clear button (${clearBounds.right}) must fit within field (${fieldBounds.right})",
                    clearBounds.right <= fieldBounds.right + 1.dp
                )
            }
        )
    }
}
