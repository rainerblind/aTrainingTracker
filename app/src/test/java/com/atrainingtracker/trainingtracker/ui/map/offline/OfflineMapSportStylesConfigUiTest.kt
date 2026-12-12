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

package com.atrainingtracker.trainingtracker.ui.map.offline

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager.SportTypeDbHelper
import com.atrainingtracker.banalservice.ui.sporttype.EditSportOsmStyleTestTags
import com.atrainingtracker.banalservice.ui.sporttype.EditSportTypeDialog
import com.atrainingtracker.banalservice.ui.sporttype.OfflineMapStyleDropdown
import com.atrainingtracker.banalservice.ui.sporttype.SportTypeItem
import com.atrainingtracker.banalservice.ui.sporttype.SportTypeViewModel
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.SportTypeEquipmentLinkManager
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutStatsSummary
import com.atrainingtracker.trainingtracker.ui.components.stats.StatsData
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.spyk
import io.mockk.unmockkAll
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Robolectric Compose & ViewModel verification suite for `ATT-10054` (`REQ-MAP-084.1`..
 * `REQ-MAP-084.4`, `TST-MAP-084.1`..`TST-MAP-084.4`):
 * - `EditSportTypeDialog` Offline Map Style `ExposedDropdownMenuBox` + dynamic `BSportType` preview
 * - `OfflineMapsScreen` Sport Map Styles hierarchy (`Global -> BSportType -> SportType`)
 * - Reactive inheritance cascade (`BSportType.RUN` -> `Run`) and bidirectional sync
 * - Stress-locale (`en`/`de`/`pl`, `360.dp @ 1.3x`) single-line zero-overflow verification.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class OfflineMapSportStylesConfigUiTest {

    @get:Rule
    val composeRule = createComposeRule()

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

        application.getSharedPreferences(OfflineMapPreferences.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        OfflineMapPreferences.resetForTesting()
        OfflineMapThemeResolver.resetForTesting()
        OfflineMapTileProviderManager.resetForTesting()
        SportTypesRepository.resetForTesting(null)
        SportTypeDatabaseManager.resetForTesting(null)
        application.deleteDatabase(SportTypeDbHelper.DB_NAME)
    }

    @After
    fun tearDown() {
        OfflineMapPreferences.resetForTesting()
        OfflineMapThemeResolver.resetForTesting()
        OfflineMapTileProviderManager.resetForTesting()
        SportTypesRepository.resetForTesting(null)
        SportTypeDatabaseManager.resetForTesting(null)
        application.deleteDatabase(SportTypeDbHelper.DB_NAME)
        WorkoutRepository.resetForTesting(null)
        EquipmentDbHelper.resetForTesting(null)
        unmockkAll()
    }

    @Test
    @Tst("TST-MAP-084.1")
    fun editSportTypeDialog_configuresMtbPresetAndRevertToInheritPersistingToDbAndUpdatingPreviewOnBSportChange() {
        val dbManager = SportTypeDatabaseManager.getInstance(application)
        val dispatcher = UnconfinedTestDispatcher()
        val sportVm = SportTypeViewModel(
            application = application,
            workoutRepository = mockWorkoutRepository,
            ioDispatcher = dispatcher
        )
        val mtbItem = sportVm.sportTypes.value.first { it.name == "MTB" }
        assertEquals("HIKING_TRAIL", mtbItem.osmRenderTheme)

        var currentItem by mutableStateOf(mtbItem)
        composeRule.setContent {
            ATrainingTrackerTheme {
                EditSportTypeDialog(
                    item = currentItem,
                    viewModel = sportVm,
                    onDismiss = {},
                    onConfirm = { updated ->
                        sportVm.saveSportType(updated)
                        currentItem = updated
                    }
                )
            }
        }

        // Initial explicit MTB override displays Hiking & Trail Running
        composeRule.onNodeWithTag(EditSportOsmStyleTestTags.FIELD)
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("Hiking & Trail Running")

        // Open OSM style dropdown and switch MTB to Road / Touring, then save
        composeRule.onNodeWithTag(EditSportOsmStyleTestTags.FIELD).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(EditSportOsmStyleTestTags.OPTION_INHERIT)
            .assertIsDisplayed()
            .assertTextContains("Inherit from Bike (Cycling & Gravel)")
        composeRule.onNodeWithTag(EditSportOsmStyleTestTags.option(OfflineMapRenderTheme.ROAD_TOURING))
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(EditSportOsmStyleTestTags.FIELD)
            .assertTextContains("Road / Touring")

        composeRule.onNodeWithText(application.getString(R.string.save))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        assertEquals("ROAD_TOURING", dbManager.getOsmRenderTheme(mtbItem.id))

        // Switch back to Inherit from Bike (Cycling & Gravel)
        composeRule.onNodeWithTag(EditSportOsmStyleTestTags.FIELD).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(EditSportOsmStyleTestTags.OPTION_INHERIT).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(EditSportOsmStyleTestTags.FIELD)
            .assertTextContains("Inherit from Bike (Cycling & Gravel)")

        // Change BSportType inside dialog from Bike -> Run: inherited preview updates live!
        composeRule.onNodeWithText(application.getString(R.string.basic_sport_type))
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(application.resources.getString(BSportType.RUN.stringResId))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(EditSportOsmStyleTestTags.FIELD)
            .performScrollTo()
            .assertTextContains("Inherit from Run (Hiking & Trail Running)")

        // Save -> persists NULL (Inherit) to SportType.db
        composeRule.onNodeWithText(application.getString(R.string.save))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        assertNull("Saving Inherit must persist NULL to SportType.db", dbManager.getOsmRenderTheme(mtbItem.id))
    }

    @Test
    @Tst("TST-MAP-084.2")
    fun offlineMapsScreen_rendersHierarchicalSportMapStylesInCanonicalOrderWithBadgesAndInlineEditing() {
        val entries = listOf(
            SportMapStyleEntry(3L, "Bike", BSportType.BIKE, isLockedBaseSport = true, osmRenderTheme = OfflineMapRenderTheme.MAPSFORGE_BIKER),
            SportMapStyleEntry(5L, "MTB", BSportType.BIKE, osmRenderTheme = OfflineMapRenderTheme.HIKING_TRAIL),
            SportMapStyleEntry(2L, "Run", BSportType.RUN, isLockedBaseSport = true, osmRenderTheme = null),
            SportMapStyleEntry(1L, "Other", BSportType.UNKNOWN, isLockedBaseSport = true, osmRenderTheme = null)
        )
        var uiState by mutableStateOf(
            OfflineMapsUiState(
                renderTheme = OfflineMapRenderTheme.CYCLING_GRAVEL,
                bSportRenderThemes = mapOf(
                    BSportType.BIKE to OfflineMapRenderTheme.CYCLING_GRAVEL,
                    BSportType.RUN to OfflineMapRenderTheme.HIKING_TRAIL,
                    BSportType.UNKNOWN to null
                ),
                sportStyleEntries = entries,
                installedMaps = emptyList(),
                recommendedRegions = emptyList(),
                filteredCatalogRegions = emptyList()
            )
        )

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                OfflineMapsScreenContent(
                    uiState = uiState,
                    onNavigateBack = {},
                    onSelectBaseSource = {},
                    onToggleWifiOnly = {},
                    onDownloadRegion = {},
                    onCancelDownload = {},
                    onRequestDelete = {},
                    onConfirmDelete = {},
                    onDismissDelete = {},
                    onSearchQueryChange = {},
                    onSelectContinent = {},
                    onSelectRenderTheme = { uiState = uiState.copy(renderTheme = it) },
                    onSelectBSportRenderTheme = { bSport, theme ->
                        uiState = uiState.copy(
                            bSportRenderThemes = uiState.bSportRenderThemes.toMutableMap().apply {
                                put(bSport, theme)
                            }
                        )
                    },
                    onSelectSportTypeRenderTheme = { sportId, theme ->
                        uiState = uiState.copy(
                            sportStyleEntries = uiState.sportStyleEntries.map {
                                if (it.id == sportId) it.copy(osmRenderTheme = theme) else it
                            }
                        )
                    }
                )
            }
        }

        // Canonical order: BIKE < RUN < UNKNOWN (Other always last per Design Guidelines §1.2)
        val bikeBounds = composeRule.onNodeWithTag(OfflineMapSportStylesTestTags.bSportRow(BSportType.BIKE))
            .getUnclippedBoundsInRoot()
        val runBounds = composeRule.onNodeWithTag(OfflineMapSportStylesTestTags.bSportRow(BSportType.RUN))
            .getUnclippedBoundsInRoot()
        val otherBounds = composeRule.onNodeWithTag(OfflineMapSportStylesTestTags.bSportRow(BSportType.UNKNOWN))
            .getUnclippedBoundsInRoot()
        assertTrue("BIKE header must appear above RUN header", bikeBounds.top < runBounds.top)
        assertTrue("RUN header must appear above OTHER header", runBounds.top < otherBounds.top)

        // Visual distinction between Inherited vs Override badges
        composeRule.onNodeWithTag(OfflineMapSportStylesTestTags.bSportBadge(BSportType.BIKE), useUnmergedTree = true)
            .assertTextEquals("Override")
        composeRule.onNodeWithTag(OfflineMapSportStylesTestTags.bSportBadge(BSportType.UNKNOWN), useUnmergedTree = true)
            .assertTextEquals("Inherited")
        composeRule.onNodeWithTag(OfflineMapSportStylesTestTags.sportBadge(5L), useUnmergedTree = true)
            .assertTextEquals("Override")
        composeRule.onNodeWithTag(OfflineMapSportStylesTestTags.sportBadge(2L), useUnmergedTree = true)
            .assertTextEquals("Inherited")

        // Inline edit MTB (id=5L) back to Inherit from Bike -> badge flips to Inherited, value to Cycling & Gravel
        composeRule.onNodeWithTag(OfflineMapSportStylesTestTags.sportRow(5L)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OfflineMapSportStylesTestTags.sportPresetOption(5L, OfflineMapRenderTheme.HIKING_TRAIL))
            .assertIsSelected()
        composeRule.onNodeWithTag(OfflineMapSportStylesTestTags.sportInheritOption(5L))
            .assertTextContains("Inherit from Bike (Cycling & Gravel)")
            .performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(OfflineMapSportStylesTestTags.sportBadge(5L), useUnmergedTree = true)
            .assertTextEquals("Inherited")
        composeRule.onNodeWithTag(OfflineMapSportStylesTestTags.sportValue(5L), useUnmergedTree = true)
            .assertTextEquals("Cycling & Gravel")

        // Inline edit BSportType.BIKE to Inherit Global -> badge flips to Inherited
        composeRule.onNodeWithTag(OfflineMapSportStylesTestTags.bSportRow(BSportType.BIKE)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OfflineMapSportStylesTestTags.bSportInheritOption(BSportType.BIKE))
            .assertTextContains("Inherit Global (Cycling & Gravel)")
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OfflineMapSportStylesTestTags.bSportBadge(BSportType.BIKE), useUnmergedTree = true)
            .assertTextEquals("Inherited")
    }

    @Test
    @Tst("TST-MAP-084.3")
    fun reactiveInheritanceCascadeAndBidirectionalSync_betweenOfflineMapsAndEditSportViewModels() {
        val dispatcher = UnconfinedTestDispatcher()
        val sportVm = SportTypeViewModel(
            application = application,
            workoutRepository = mockWorkoutRepository,
            ioDispatcher = dispatcher
        )
        val offlineVm = OfflineMapsViewModel(
            application = application,
            ioDispatcher = dispatcher,
            observeWorkManager = false,
            autoSyncRemoteCatalog = false
        )

        val runId = offlineVm.uiState.value.sportStyleEntries.first { it.bSportType == BSportType.RUN && it.isLockedBaseSport }.id
        val mtbId = offlineVm.uiState.value.sportStyleEntries.first { it.name == "MTB" }.id

        composeRule.setContent {
            val state by offlineVm.uiState.collectAsStateWithLifecycle()
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                OfflineMapsScreenContent(
                    uiState = state,
                    onNavigateBack = {},
                    onSelectBaseSource = offlineVm::setBaseSource,
                    onToggleWifiOnly = offlineVm::setWifiOnlyDownloads,
                    onDownloadRegion = {},
                    onCancelDownload = {},
                    onRequestDelete = {},
                    onConfirmDelete = {},
                    onDismissDelete = {},
                    onSearchQueryChange = {},
                    onSelectContinent = {},
                    onSelectRenderTheme = offlineVm::setRenderTheme,
                    onSelectBSportRenderTheme = offlineVm::setBSportRenderTheme,
                    onSelectSportTypeRenderTheme = offlineVm::setSportTypeRenderTheme
                )
            }
        }

        // Criterion 3: Run inherits BSportType.RUN (HIKING_TRAIL initially)
        composeRule.onNodeWithTag("offline_maps_list")
            .performScrollToNode(hasTestTag(OfflineMapSportStylesTestTags.sportRow(runId)))
        composeRule.onNodeWithTag(OfflineMapSportStylesTestTags.sportValue(runId), useUnmergedTree = true)
            .assertTextEquals("Hiking & Trail Running")

        // Change BSportType.RUN from HIKING_TRAIL -> MINIMAL_COURSE inline in OfflineMapsScreen
        composeRule.onNodeWithTag(OfflineMapSportStylesTestTags.bSportRow(BSportType.RUN)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OfflineMapSportStylesTestTags.bSportPresetOption(BSportType.RUN, OfflineMapRenderTheme.MINIMAL_COURSE))
            .performClick()
        composeRule.waitForIdle()

        // Run row IMMEDIATELY updates displayed inherited style to Minimal / Course Focus!
        composeRule.onNodeWithTag(OfflineMapSportStylesTestTags.sportValue(runId), useUnmergedTree = true)
            .assertTextEquals("Minimal / Course Focus")
        assertEquals(
            OfflineMapRenderTheme.MINIMAL_COURSE,
            sportVm.resolveInheritedOsmRenderTheme(BSportType.RUN)
        )

        // Bidirectional sync A: Save MTB -> ROAD_TOURING via SportTypeViewModel (EditSportTypeDialog path)
        val mtbItem = sportVm.sportTypes.value.first { it.id == mtbId }
        sportVm.saveSportType(mtbItem.copy(osmRenderTheme = OfflineMapRenderTheme.ROAD_TOURING.name))
        composeRule.waitForIdle()

        assertEquals(
            OfflineMapRenderTheme.ROAD_TOURING,
            offlineVm.uiState.value.sportStyleEntries.first { it.id == mtbId }.osmRenderTheme
        )
        composeRule.onNodeWithTag(OfflineMapSportStylesTestTags.sportValue(mtbId), useUnmergedTree = true)
            .assertTextEquals("Road / Touring")

        // Bidirectional sync B: Change MTB -> null (Inherit) via OfflineMapsViewModel -> SportTypeViewModel syncs
        offlineVm.setSportTypeRenderTheme(mtbId, null)
        composeRule.waitForIdle()
        assertNull(
            "SportTypeViewModel must reflect OfflineMapsViewModel Tier-1 revert to Inherit",
            sportVm.sportTypes.value.first { it.id == mtbId }.osmRenderTheme
        )
    }

    @Test
    @Tst("TST-MAP-084.4")
    fun sportMapStylesAndEditSportDropdown_renderZeroOverflowAcrossEnDePlStressLocales() {
        val entries = listOf(
            SportMapStyleEntry(3L, "Bike", BSportType.BIKE, isLockedBaseSport = true, osmRenderTheme = OfflineMapRenderTheme.MAPSFORGE_BIKER),
            SportMapStyleEntry(5L, "MTB", BSportType.BIKE, osmRenderTheme = OfflineMapRenderTheme.HIKING_TRAIL),
            SportMapStyleEntry(2L, "Run", BSportType.RUN, isLockedBaseSport = true, osmRenderTheme = null),
            SportMapStyleEntry(1L, "Other", BSportType.UNKNOWN, isLockedBaseSport = true, osmRenderTheme = null)
        )
        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeRule,
            baseContext = application,
            locales = listOf("en", "de", "pl"),
            widthDp = StressLocaleComposeTestHelper.COMPACT_WIDTH_DP,
            fontScale = StressLocaleComposeTestHelper.STRESS_FONT_SCALE,
            content = { _, _ ->
                ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp)
                            .testTag("stress_host")
                    ) {
                        OfflineMapStyleDropdown(
                            bSportType = BSportType.BIKE,
                            selectedTheme = null,
                            inheritedTheme = OfflineMapRenderTheme.CYCLING_GRAVEL,
                            onSelectTheme = {}
                        )
                        OfflineMapSportStylesSection(
                            globalTheme = OfflineMapRenderTheme.CYCLING_GRAVEL,
                            bSportThemes = mapOf(
                                BSportType.BIKE to OfflineMapRenderTheme.CYCLING_GRAVEL,
                                BSportType.RUN to OfflineMapRenderTheme.HIKING_TRAIL,
                                BSportType.UNKNOWN to null
                            ),
                            sportStyleEntries = entries,
                            onSelectGlobalTheme = {},
                            onSelectBSportTheme = { _, _ -> },
                            onSelectSportTheme = { _, _ -> }
                        )
                    }
                }
            },
            verify = { localeTag, localizedContext ->
                val hostBounds = composeRule.onNodeWithTag("stress_host").getUnclippedBoundsInRoot()
                val hierarchyBounds = composeRule.onNodeWithTag(OfflineMapSportStylesTestTags.HIERARCHY_CONTAINER)
                    .getUnclippedBoundsInRoot()

                // Verify EditSport dropdown field fits cleanly within host width
                val editFieldBounds = composeRule.onNodeWithTag(EditSportOsmStyleTestTags.FIELD)
                    .assertIsDisplayed()
                    .getUnclippedBoundsInRoot()
                assertTrue(
                    "[$localeTag] EditSport OSM dropdown field (${editFieldBounds.right}) must fit within host (${hostBounds.right})",
                    editFieldBounds.right <= hostBounds.right + 1.dp
                )

                // Verify badges & effective values render single-line with zero mid-word wrapping
                val overrideBadge = localizedContext.getString(R.string.offline_map_style_badge_override)
                val inheritedBadge = localizedContext.getString(R.string.offline_map_style_badge_inherited)
                val hikingLabel = localizedContext.getString(R.string.offline_map_theme_hiking_trail)

                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag(OfflineMapSportStylesTestTags.sportBadge(5L), useUnmergedTree = true),
                    label = "$localeTag/sportOverrideBadge",
                    expectedText = overrideBadge,
                    containerBounds = hierarchyBounds
                )
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag(OfflineMapSportStylesTestTags.sportBadge(2L), useUnmergedTree = true),
                    label = "$localeTag/sportInheritedBadge",
                    expectedText = inheritedBadge,
                    containerBounds = hierarchyBounds
                )
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag(OfflineMapSportStylesTestTags.sportValue(2L), useUnmergedTree = true),
                    label = "$localeTag/runInheritedValue",
                    expectedText = hikingLabel,
                    containerBounds = hierarchyBounds
                )
            }
        )
    }
}
