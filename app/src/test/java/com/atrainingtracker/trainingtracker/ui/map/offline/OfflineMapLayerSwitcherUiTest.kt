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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.ui.aftermath.FullScreenWorkoutMapTestTags
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutMapLayersSheetBody
import com.atrainingtracker.trainingtracker.ui.map.TrackType
import com.atrainingtracker.trainingtracker.ui.map.WorkoutBaseMapType
import com.atrainingtracker.trainingtracker.ui.map.WorkoutMapLayerConfig
import com.atrainingtracker.trainingtracker.ui.map.WorkoutMapSpatialLayer
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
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
 * Behavioral Robolectric Jetpack Compose UI verification suite for the 2-tap orthogonal in-map
 * base-layer switcher (`OfflineMapBaseSourceSection`, `WorkoutMapLayersSheetBody`,
 * `CockpitMapLayersButton`, and `OfflineMapsScreenContent` theme controls)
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

    @Test
    fun workoutMapLayersSheetBody_togglesBaseSourceOrthogonallyPreservingHybridAndShowsZeroMapsPrompt() {
        var baseSource by mutableStateOf(MapBaseSource.GOOGLE)
        var renderTheme by mutableStateOf(OfflineMapRenderTheme.AUTO)
        var layerConfig by mutableStateOf(
            WorkoutMapLayerConfig(
                enabledLayers = WorkoutMapSpatialLayer.DEFAULT_ENABLED,
                baseMapType = WorkoutBaseMapType.HYBRID
            )
        )
        var openOfflineMapsClicks = 0

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                WorkoutMapLayersSheetBody(
                    layerConfig = layerConfig,
                    availableTrackTypes = setOf(TrackType.BEST),
                    enabledTrackTypes = setOf(TrackType.BEST),
                    showTechnicalTracks = false,
                    onToggleSpatialLayer = {},
                    onToggleTrackType = {},
                    onSelectBaseMapType = { layerConfig = layerConfig.copy(baseMapType = it) },
                    baseSource = baseSource,
                    onSelectBaseSource = { baseSource = it },
                    renderTheme = renderTheme,
                    onSelectRenderTheme = { renderTheme = it },
                    customThemeFileName = null,
                    installedMapCount = 0,
                    onOpenOfflineMaps = { openOfflineMapsClicks++ }
                )
            }
        }

        // Initially GOOGLE + HYBRID is selected
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.baseSourceOption(MapBaseSource.GOOGLE))
            .assertIsSelected()
        composeRule.onNodeWithTag(FullScreenWorkoutMapTestTags.baseMapOption(WorkoutBaseMapType.HYBRID))
            .assertIsDisplayed()
            .assertIsSelected()
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.NO_MAPS_PROMPT).assertDoesNotExist()

        // Toggle to Offline OSM -> shows Theme selector + 0-maps onboarding CTA
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.baseSourceOption(MapBaseSource.OFFLINE_OSM))
            .performClick()
        composeRule.waitForIdle()
        assertEquals(MapBaseSource.OFFLINE_OSM, baseSource)
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.THEME_ROW).assertIsDisplayed()
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.NO_MAPS_PROMPT).assertIsDisplayed()
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.NO_MAPS_CTA).performClick()
        assertEquals("Zero-maps CTA must dispatch 1-tap OfflineMapsScreen navigation", 1, openOfflineMapsClicks)

        // Select AMOLED Dark render theme
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.themeOption(OfflineMapRenderTheme.AMOLED_OUTDOOR_DARK))
            .performClick()
        assertEquals(OfflineMapRenderTheme.AMOLED_OUTDOOR_DARK, renderTheme)

        // Toggle back to Google Maps -> HYBRID is preserved untouched!
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.baseSourceOption(MapBaseSource.GOOGLE))
            .performClick()
        composeRule.waitForIdle()
        assertEquals(MapBaseSource.GOOGLE, baseSource)
        composeRule.onNodeWithTag(FullScreenWorkoutMapTestTags.baseMapOption(WorkoutBaseMapType.HYBRID))
            .assertIsDisplayed()
            .assertIsSelected()
        assertEquals(WorkoutBaseMapType.HYBRID, layerConfig.baseMapType)
    }

    @Test
    fun offlineMapBaseSourceSection_hidesZeroMapsPromptWhenMapsInstalledAndShowsCustomThemeOption() {
        var selectedTheme by mutableStateOf(OfflineMapRenderTheme.AUTO)
        var manageClicks = 0

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
                OfflineMapBaseSourceSection(
                    baseSource = MapBaseSource.OFFLINE_OSM,
                    onSelectBaseSource = {},
                    renderTheme = selectedTheme,
                    onSelectRenderTheme = { selectedTheme = it },
                    customThemeFileName = "elevate_v5.xml",
                    installedMapCount = 2,
                    onOpenOfflineMaps = { manageClicks++ }
                )
            }
        }

        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.NO_MAPS_PROMPT).assertDoesNotExist()
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.MANAGE_OFFLINE_MAPS)
            .assertIsDisplayed()
            .performClick()
        assertEquals(1, manageClicks)

        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.themeOption(OfflineMapRenderTheme.CUSTOM))
            .assertIsDisplayed()
            .performClick()
        assertEquals(OfflineMapRenderTheme.CUSTOM, selectedTheme)
    }

    @Test
    fun cockpitMapLayersButton_switchesBaseSourceInTwoTapsAndLinksToOfflineMaps() {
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

        // Tap 2: switch to Offline OSM (persisted immediately)
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.baseSourceOption(MapBaseSource.OFFLINE_OSM))
            .performClick()
        composeRule.waitForIdle()
        assertEquals(MapBaseSource.OFFLINE_OSM, OfflineMapPreferences.getBaseSource(context))

        // With 0 installed maps, tap the 1-tap Offline Maps onboarding CTA
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.NO_MAPS_CTA)
            .assertIsDisplayed()
            .performClick()
        assertTrue("Cockpit Layers CTA must navigate via LocalOpenOfflineMaps", openedOfflineMaps)
    }

    @Test
    fun offlineMapsScreen_exposesRenderThemeSelectorAndCustomXmlThemeActions() {
        var selectedTheme = OfflineMapRenderTheme.AUTO
        var importThemeClicked = false
        var clearThemeClicked = false

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                OfflineMapsScreenContent(
                    uiState = OfflineMapsUiState(
                        renderTheme = OfflineMapRenderTheme.CUSTOM,
                        customThemeFileName = "my_topo.xml"
                    ),
                    onNavigateBack = {},
                    onSelectBaseSource = {},
                    onToggleWifiOnly = {},
                    onImportLocalClick = {},
                    onDownloadRegion = {},
                    onCancelDownload = {},
                    onRequestDelete = {},
                    onConfirmDelete = {},
                    onDismissDelete = {},
                    onSearchQueryChange = {},
                    onSelectContinent = {},
                    onSelectRenderTheme = { selectedTheme = it },
                    onImportCustomThemeClick = { importThemeClicked = true },
                    onClearCustomThemeClick = { clearThemeClicked = true }
                )
            }
        }

        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.themeOption(OfflineMapRenderTheme.OUTDOOR_CYCLING_TOPO))
            .performScrollTo()
            .performClick()
        assertEquals(OfflineMapRenderTheme.OUTDOOR_CYCLING_TOPO, selectedTheme)

        composeRule.onNodeWithTag("offline_maps_import_theme_button")
            .performScrollTo()
            .performClick()
        assertTrue(importThemeClicked)

        composeRule.onNodeWithTag("offline_maps_clear_theme_button")
            .performScrollTo()
            .performClick()
        assertTrue(clearThemeClicked)
    }
}
