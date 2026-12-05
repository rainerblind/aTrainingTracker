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

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.MyPreferenceManager
import com.atrainingtracker.trainingtracker.settings.InMemoryPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.WorkoutBaseMapType
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Robolectric Jetpack Compose UI verification suite for the streamlined 2-tap
 * orthogonal in-map base-layer switcher (`OfflineMapBaseSourceSection`, `CockpitMapLayersButton`)
 * and `OfflineMapsScreenContent` automatic Light/Dark + optional Custom XML theme settings
 * (`REQ-MAP-073.3`, `TST-MAP-076.3`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class OfflineMapLayerSwitcherUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(OfflineMapPreferences.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        OfflineMapPreferences.resetForTesting()
    }

    @After
    fun tearDown() {
        OfflineMapPreferences.resetForTesting()
    }

    @Tst("TST-MAP-076.3")
    @Test
    fun offlineMapBaseSourceSection_togglesBaseSourceOrthogonallyWithoutManualThemePicker() {
        val prefManager = MyPreferenceManager.createForTesting(context, InMemoryPreferencesDataStore())
        runBlocking { prefManager.setWorkoutMapBaseType(WorkoutBaseMapType.HYBRID) }

        var baseSource by mutableStateOf(MapBaseSource.GOOGLE)
        var openOfflineMapsClicks = 0

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                OfflineMapBaseSourceSection(
                    baseSource = baseSource,
                    onSelectBaseSource = {
                        baseSource = it
                        OfflineMapPreferences.setBaseSource(context, it)
                    },
                    installedMapCount = 0,
                    onOpenOfflineMaps = { openOfflineMapsClicks++ }
                )
            }
        }

        // Initially GOOGLE is selected, 0-maps prompt is hidden, and no manual theme picker exists
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.baseSourceOption(MapBaseSource.GOOGLE))
            .assertIsSelected()
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.NO_MAPS_PROMPT).assertDoesNotExist()
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.THEME_ROW).assertDoesNotExist()

        // Toggle to Offline OSM -> shows 0-maps onboarding CTA without any manual AMOLED/Cycling picker
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.baseSourceOption(MapBaseSource.OFFLINE_OSM))
            .performClick()
        composeRule.waitForIdle()
        assertEquals(MapBaseSource.OFFLINE_OSM, baseSource)
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.THEME_ROW).assertDoesNotExist()
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.NO_MAPS_PROMPT).assertIsDisplayed()
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.NO_MAPS_CTA).performClick()
        assertEquals("Zero-maps CTA must dispatch 1-tap OfflineMapsScreen navigation", 1, openOfflineMapsClicks)

        // Toggle back to Google Maps -> persisted WorkoutBaseMapType.HYBRID is preserved untouched!
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.baseSourceOption(MapBaseSource.GOOGLE))
            .performClick()
        composeRule.waitForIdle()
        assertEquals(MapBaseSource.GOOGLE, baseSource)
        assertEquals(
            WorkoutBaseMapType.HYBRID,
            runBlocking { prefManager.workoutMapLayerConfigFlow.first().baseMapType }
        )
    }

    @Test
    fun offlineMapBaseSourceSection_hidesZeroMapsPromptWhenMapsInstalledAndOmitsManualThemePicker() {
        var manageClicks = 0

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
                OfflineMapBaseSourceSection(
                    baseSource = MapBaseSource.OFFLINE_OSM,
                    onSelectBaseSource = {},
                    installedMapCount = 2,
                    onOpenOfflineMaps = { manageClicks++ }
                )
            }
        }

        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.NO_MAPS_PROMPT).assertDoesNotExist()
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.THEME_ROW).assertDoesNotExist()
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.MANAGE_OFFLINE_MAPS)
            .assertIsDisplayed()
            .performClick()
        assertEquals(1, manageClicks)
    }

    @Test
    fun cockpitMapLayersButton_switchesBaseSourceInTwoTapsWithoutManualThemePicker() {
        var openedOfflineMaps = false

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                CompositionLocalProvider(
                    LocalOpenOfflineMaps provides { openedOfflineMaps = true }
                ) {
                    CockpitMapLayersButton()
                }
            }
        }

        // Tap 1: open Cockpit Map Layers dropdown
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.COCKPIT_LAYERS_BUTTON)
            .assertIsDisplayed()
            .performClick()
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.COCKPIT_LAYERS_MENU)
            .assertIsDisplayed()

        // Tap 2: switch to Offline OSM (persisted immediately) with zero manual theme picker
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.baseSourceOption(MapBaseSource.OFFLINE_OSM))
            .performClick()
        composeRule.waitForIdle()
        assertEquals(MapBaseSource.OFFLINE_OSM, OfflineMapPreferences.getBaseSource(context))
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.THEME_ROW).assertDoesNotExist()

        // With 0 installed maps, tap the 1-tap Offline Maps onboarding CTA
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.NO_MAPS_CTA)
            .assertIsDisplayed()
            .performClick()
        assertTrue("Cockpit Layers CTA must navigate via LocalOpenOfflineMaps", openedOfflineMaps)
    }

    @Tst("TST-MAP-076.3")
    @Test
    fun offlineMapsScreen_exposesAllSixBuiltInPresetsInDropdownAndOmitsManualImportControls() {
        var selectedTheme by mutableStateOf(OfflineMapRenderTheme.CYCLING_GRAVEL)

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                OfflineMapsScreenContent(
                    uiState = OfflineMapsUiState(
                        renderTheme = selectedTheme
                    ),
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
                    onSelectRenderTheme = { selectedTheme = it }
                )
            }
        }

        // Neither manual import button, theme hint, nor clear-custom-theme control exists (ATT-10048)
        composeRule.onNodeWithTag("offline_maps_import_button").assertDoesNotExist()
        composeRule.onNodeWithTag("offline_maps_import_theme_button").assertDoesNotExist()
        composeRule.onNodeWithTag("offline_maps_import_theme_hint").assertDoesNotExist()
        composeRule.onNodeWithTag("offline_maps_clear_theme_button").assertDoesNotExist()

        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.THEME_DROPDOWN_FIELD)
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()

        // Strictly all 6 built-in presets are exposed in the ExposedDropdownMenuBox (no CUSTOM item)
        for (preset in OfflineMapRenderTheme.BUILT_IN_PRESETS) {
            val node = composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.themeOption(preset))
                .assertIsDisplayed()
            if (preset == OfflineMapRenderTheme.CYCLING_GRAVEL) {
                node.assertIsSelected()
            } else {
                node.assertIsNotSelected()
            }
        }
        composeRule.onNodeWithTag("offline_switcher_theme_CUSTOM").assertDoesNotExist()

        // 5 horizontal dividers separate the 6 grouped preset items (none trailing after the last item)
        for (dividerIndex in 0 until OfflineMapRenderTheme.BUILT_IN_PRESETS.lastIndex) {
            composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.themeDivider(dividerIndex))
                .assertIsDisplayed()
        }
        composeRule.onNodeWithTag(
            OfflineMapLayerSwitcherTestTags.themeDivider(OfflineMapRenderTheme.BUILT_IN_PRESETS.lastIndex)
        ).assertDoesNotExist()

        // Hiking & Trail subtitle accurately describes footpaths, SAC trails, peaks & shelters (not misleading contours)
        val hikingSubtitle = context.getString(R.string.offline_map_theme_hiking_trail_subtitle)
        assertTrue(
            "Hiking subtitle must not unconditionally claim contours for worldwide packs",
            !hikingSubtitle.contains("contour", ignoreCase = true)
        )
        composeRule.onNodeWithText(hikingSubtitle).assertIsDisplayed()

        // Select HIKING_TRAIL from dropdown and confirm selected state updates
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.themeOption(OfflineMapRenderTheme.HIKING_TRAIL))
            .performClick()
        composeRule.waitForIdle()
        assertEquals(OfflineMapRenderTheme.HIKING_TRAIL, selectedTheme)

        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.THEME_DROPDOWN_FIELD).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.themeOption(OfflineMapRenderTheme.HIKING_TRAIL))
            .assertIsSelected()
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.themeOption(OfflineMapRenderTheme.CYCLING_GRAVEL))
            .assertIsNotSelected()
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.themeOption(OfflineMapRenderTheme.HIKING_TRAIL))
            .performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.THEME_AUTO_SUMMARY)
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Tst("TST-MAP-076.4")
    @Test
    fun offlineMapBaseSourceAndThemeDropdown_singleLineZeroOverflowAcrossStressLocales_TST_LOC_004_2() {
        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeRule,
            baseContext = context,
            content = { _, _ ->
                ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        OfflineMapBaseSourceSection(
                            baseSource = MapBaseSource.OFFLINE_OSM,
                            onSelectBaseSource = {},
                            installedMapCount = 2,
                            onOpenOfflineMaps = {}
                        )
                        OfflineMapThemeSettingsSection(
                            selectedTheme = OfflineMapRenderTheme.CYCLING_GRAVEL,
                            onSelectTheme = {}
                        )
                    }
                }
            },
            verify = { localeTag, localizedContext ->
                val baseRowBounds = composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.BASE_SOURCE_ROW)
                    .getUnclippedBoundsInRoot()
                val sourceLabels = mapOf(
                    MapBaseSource.GOOGLE to localizedContext.getString(R.string.offline_map_source_google),
                    MapBaseSource.OFFLINE_OSM to localizedContext.getString(R.string.offline_map_source_osm)
                )
                sourceLabels.forEach { (source, expectedLabel) ->
                    StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                        node = composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.baseSourceOption(source)),
                        label = "$localeTag/baseSource/$source",
                        expectedText = expectedLabel,
                        containerBounds = baseRowBounds
                    )
                }

                // Verify theme dropdown field renders cleanly on a single line across de/pl/en @ 360dp 1.3x
                val dropdownBounds = composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.THEME_DROPDOWN)
                    .getUnclippedBoundsInRoot()
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.THEME_DROPDOWN_FIELD),
                    label = "$localeTag/themeDropdownField",
                    expectedText = localizedContext.getString(R.string.offline_map_theme_cycling_gravel),
                    containerBounds = dropdownBounds
                )
            }
        )
    }

    @Tst("TST-MAP-081.4")
    @Test
    fun offlineMapBaseSourceSection_showsAndTogglesHillshadingOnlyWhenOfflineOsmAndMapsInstalled() {
        var baseSource by mutableStateOf(MapBaseSource.GOOGLE)
        var installedCount by mutableStateOf(0)
        var hillshading by mutableStateOf(true)

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                OfflineMapBaseSourceSection(
                    baseSource = baseSource,
                    onSelectBaseSource = { baseSource = it },
                    installedMapCount = installedCount,
                    onOpenOfflineMaps = {},
                    hillshadingEnabled = hillshading,
                    hasDemTiles = true,
                    onToggleHillshading = { hillshading = it }
                )
            }
        }

        // Hidden while Google Maps is selected
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.HILLSHADING_ROW).assertDoesNotExist()

        // Hidden while Offline OSM is selected with 0 installed maps
        composeRule.runOnIdle { baseSource = MapBaseSource.OFFLINE_OSM }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.HILLSHADING_ROW).assertDoesNotExist()

        // Visible & interactive when Offline OSM is active and >= 1 map is installed
        composeRule.runOnIdle { installedCount = 1 }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.HILLSHADING_ROW).assertIsDisplayed()
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.HILLSHADING_SWITCH)
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        assertEquals(false, hillshading)
    }

    @Tst("TST-MAP-081.5")
    @Test
    fun offlineMapHillshadingSwitcherRow_rendersZeroOverflowAcrossStressLocales() {
        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeRule,
            baseContext = context,
            content = { _, _ ->
                ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
                    OfflineMapBaseSourceSection(
                        baseSource = MapBaseSource.OFFLINE_OSM,
                        onSelectBaseSource = {},
                        installedMapCount = 1,
                        onOpenOfflineMaps = {},
                        compact = true,
                        hillshadingEnabled = true,
                        hasDemTiles = false,
                        onToggleHillshading = {}
                    )
                }
            },
            verify = { localeTag, localizedContext ->
                val rowBounds = composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.HILLSHADING_ROW)
                    .getUnclippedBoundsInRoot()
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.HILLSHADING_ROW),
                    label = "$localeTag/mapLayersHillshadingTitle",
                    expectedText = localizedContext.getString(R.string.offline_map_hillshading_title),
                    containerBounds = rowBounds
                )
            }
        )
    }
}
