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

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.NavigationSection
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Robolectric Jetpack Compose UI verification suite for [OfflineMapsScreenContent] and the
 * `NavigationSection` Map Settings entry point (`REQ-MAP-072.4`, `TST-MAP-075.4`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class OfflineMapsScreenUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun offlineMapsScreen_displaysControlsInstalledMapsDeleteDialogAndActions() {
        val monaco = InstalledOfflineMap(
            fileName = "monaco.map",
            absolutePath = "/files/maps/monaco.map",
            displayName = "Monaco",
            catalogRegionId = "eu_monaco",
            fileSizeBytes = 354_495L,
            creationDateMs = 1764028800000L,
            boundingBox = OfflineMapBounds(43.72, 7.40, 43.76, 7.45)
        )
        val bayern = OfflineMapCatalog.findById("de_bayern")!!

        var selectedSource = MapBaseSource.GOOGLE
        var wifiOnly = true
        var importClicked = false
        var deletedConfirmed = false
        var downloadedRegionId: String? = null
        var uiState by mutableStateOf(
            OfflineMapsUiState(
                installedMaps = listOf(monaco),
                totalInstalledBytes = monaco.fileSizeBytes,
                availableStorageBytes = 4L * 1024L * 1024L * 1024L,
                recommendedRegions = listOf(bayern),
                filteredCatalogRegions = listOf(bayern),
                wifiOnlyDownloads = true,
                baseSource = MapBaseSource.GOOGLE
            )
        )

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                OfflineMapsScreenContent(
                    uiState = uiState,
                    onNavigateBack = {},
                    onSelectBaseSource = {
                        selectedSource = it
                        uiState = uiState.copy(baseSource = it)
                    },
                    onToggleWifiOnly = {
                        wifiOnly = it
                        uiState = uiState.copy(wifiOnlyDownloads = it)
                    },
                    onImportLocalClick = { importClicked = true },
                    onDownloadRegion = { downloadedRegionId = it.id },
                    onCancelDownload = {},
                    onRequestDelete = { uiState = uiState.copy(pendingDeleteMap = it) },
                    onConfirmDelete = {
                        deletedConfirmed = true
                        uiState = uiState.copy(pendingDeleteMap = null, installedMaps = emptyList())
                    },
                    onDismissDelete = { uiState = uiState.copy(pendingDeleteMap = null) },
                    onSearchQueryChange = { q ->
                        uiState = uiState.copy(
                            searchQuery = q,
                            filteredCatalogRegions = OfflineMapCatalog.filterRegions(q, uiState.selectedContinent)
                        )
                    },
                    onSelectContinent = { c ->
                        uiState = uiState.copy(
                            selectedContinent = c,
                            filteredCatalogRegions = OfflineMapCatalog.filterRegions(uiState.searchQuery, c)
                        )
                    }
                )
            }
        }

        // Toggle binary Base-Map Source to Offline OSM
        composeRule.onNodeWithTag("offline_map_source_OFFLINE_OSM").performClick()
        composeRule.waitForIdle()
        assertEquals(MapBaseSource.OFFLINE_OSM, selectedSource)

        // Toggle Wi-Fi-only switch
        composeRule.onNodeWithTag("offline_maps_wifi_only_switch").performClick()
        assertFalse(wifiOnly)

        // Trigger SAF local import
        composeRule.onNodeWithTag("offline_maps_import_button").performClick()
        assertTrue(importClicked)

        // Verify installed Monaco map renders and delete flow requires confirmation dialog
        composeRule.onNodeWithTag("offline_maps_list")
            .performScrollToNode(hasTestTag("installed_map_monaco.map"))
        composeRule.onNodeWithTag("installed_map_monaco.map").assertIsDisplayed()
        composeRule.onNodeWithTag("delete_map_monaco.map").performClick()
        composeRule.onNodeWithTag("offline_maps_confirm_delete").assertIsDisplayed().performClick()
        assertTrue(deletedConfirmed)

        // Trigger download from catalog card
        composeRule.onNodeWithTag("offline_maps_list")
            .performScrollToNode(hasTestTag("catalog_region_de_bayern"))
        composeRule.onNodeWithTag("catalog_download_de_bayern").performClick()
        assertEquals("de_bayern", downloadedRegionId)
    }

    @Test
    fun offlineMapsScreen_filtersCatalogViaSearchField() {
        var latestQuery = ""
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
                OfflineMapsScreenContent(
                    uiState = OfflineMapsUiState(
                        installedMaps = emptyList(),
                        recommendedRegions = emptyList(),
                        filteredCatalogRegions = OfflineMapCatalog.ALL_REGIONS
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
                    onSearchQueryChange = { latestQuery = it },
                    onSelectContinent = {}
                )
            }
        }

        composeRule.onNodeWithTag("offline_maps_list")
            .performScrollToNode(hasTestTag("offline_maps_search_input"))
        composeRule.onNodeWithTag("offline_maps_search_input").performTextInput("Austria")
        assertEquals("Austria", latestQuery)
    }

    @Test
    fun navigationSection_rendersOfflineMapsEntryPointAndDispatchesClick() {
        var openedOfflineMaps = false
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    NavigationSection(
                        routeSelectionRadiusKm = 2.0f,
                        onRadiusChange = {},
                        onNavigateToOfflineMaps = { openedOfflineMaps = true }
                    )
                }
            }
        }

        composeRule.onNodeWithTag("navigation_section_offline_maps_entry")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        assertTrue("NavigationSection must dispatch click to Offline Maps Manager", openedOfflineMaps)
    }

    @Test
    fun offlineMapsScreen_showsDownloadingAndQueuedStatesSeparatelyAndCancelsQueuedRegion() {
        val bayern = OfflineMapCatalog.findById("de_bayern")!!
        val bawu = OfflineMapCatalog.findById("de_baden_wuerttemberg")!!
        val cancelledIds = mutableListOf<String>()

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                OfflineMapsScreenContent(
                    uiState = OfflineMapsUiState(
                        installedMaps = emptyList(),
                        recommendedRegions = emptyList(),
                        filteredCatalogRegions = listOf(bayern, bawu),
                        downloadsByRegionId = mapOf(
                            "de_bayern" to OfflineMapDownloadState(
                                regionId = "de_bayern",
                                status = OfflineMapDownloadStatus.RUNNING,
                                bytesDownloaded = 45_000_000L,
                                totalBytes = 100_000_000L,
                                progressFraction = 0.45f,
                                isQueuedBehindActive = false
                            ),
                            "de_baden_wuerttemberg" to OfflineMapDownloadState(
                                regionId = "de_baden_wuerttemberg",
                                status = OfflineMapDownloadStatus.ENQUEUED,
                                isQueuedBehindActive = true
                            )
                        )
                    ),
                    onNavigateBack = {},
                    onSelectBaseSource = {},
                    onToggleWifiOnly = {},
                    onImportLocalClick = {},
                    onDownloadRegion = {},
                    onCancelDownload = { cancelledIds.add(it) },
                    onRequestDelete = {},
                    onConfirmDelete = {},
                    onDismissDelete = {},
                    onSearchQueryChange = {},
                    onSelectContinent = {}
                )
            }
        }

        composeRule.onNodeWithTag("offline_maps_list")
            .performScrollToNode(hasTestTag("catalog_region_de_bayern"))
        composeRule.onNodeWithText("Downloading… 45%").assertIsDisplayed()

        composeRule.onNodeWithTag("offline_maps_list")
            .performScrollToNode(hasTestTag("catalog_region_de_baden_wuerttemberg"))
        composeRule.onNodeWithText("Queued…").assertIsDisplayed()
        composeRule.onNodeWithTag("catalog_cancel_de_baden_wuerttemberg").performClick()
        assertEquals(listOf("de_baden_wuerttemberg"), cancelledIds)
    }

    @Test
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h800dp-xxhdpi")
    fun offlineMapsScreen_germanStressLocaleRendersQueuedBadgeAndCancelWithoutTruncation() {
        val bawu = OfflineMapCatalog.findById("de_baden_wuerttemberg")!!

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
                OfflineMapsScreenContent(
                    uiState = OfflineMapsUiState(
                        installedMaps = emptyList(),
                        recommendedRegions = emptyList(),
                        filteredCatalogRegions = listOf(bawu),
                        downloadsByRegionId = mapOf(
                            "de_baden_wuerttemberg" to OfflineMapDownloadState(
                                regionId = "de_baden_wuerttemberg",
                                status = OfflineMapDownloadStatus.ENQUEUED,
                                isQueuedBehindActive = true
                            )
                        )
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
                    onSelectContinent = {}
                )
            }
        }

        composeRule.onNodeWithTag("offline_maps_list")
            .performScrollToNode(hasTestTag("catalog_region_de_baden_wuerttemberg"))
        composeRule.onNodeWithText("In Warteschlange…").assertIsDisplayed()
        composeRule.onNodeWithTag("catalog_cancel_de_baden_wuerttemberg").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h800dp-xxhdpi")
    fun offlineMapsScreen_germanStressLocaleShowsAutoLightDarkSummaryWithoutManualStylePicker() {
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
                OfflineMapsScreenContent(
                    uiState = OfflineMapsUiState(
                        renderTheme = OfflineMapRenderTheme.AUTO,
                        customThemeFileName = null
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
                    onSelectContinent = {}
                )
            }
        }

        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.THEME_ROW).assertDoesNotExist()
        composeRule.onNodeWithText("Folgt automatisch dem Hell- und Dunkelmodus").assertIsDisplayed()
    }
}
