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
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.elevation.HgtDemReader
import com.atrainingtracker.trainingtracker.elevation.InstalledDemTile
import com.atrainingtracker.trainingtracker.testing.Tst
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
 * Robolectric Jetpack Compose UI verification suite for [OfflineMapsScreenContent] (drawer vs.
 * pushed navigation modes) and retirement of the legacy `NavigationSection` entry point
 * (`REQ-MAP-072.4`, `TST-MAP-075.3`, `ATT-9862`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class OfflineMapsScreenUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Tst("TST-MAP-075.3")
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

        // Manual .map and .zip/.xml theme import buttons are removed (ATT-10048)
        composeRule.onNodeWithTag("offline_maps_import_button").assertDoesNotExist()
        composeRule.onNodeWithTag("offline_maps_import_theme_button").assertDoesNotExist()
        composeRule.onNodeWithTag("offline_maps_import_theme_hint").assertDoesNotExist()
        composeRule.onNodeWithTag("offline_maps_clear_theme_button").assertDoesNotExist()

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
    fun navigationSection_retiresBuriedOfflineMapsEntryPoint() {
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    NavigationSection(
                        routeSelectionRadiusKm = 2.0f,
                        onRadiusChange = {}
                    )
                }
            }
        }

        composeRule.onNodeWithTag("navigation_section_offline_maps_entry").assertDoesNotExist()
        composeRule.onNodeWithText("Offline Maps").assertDoesNotExist()
    }

    @Test
    fun offlineMapsScreen_drawerModeRendersMenuIcon_andDispatchesOpenDrawer() {
        var drawerOpened = false
        var navigatedBack = false

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                OfflineMapsScreenContent(
                    uiState = OfflineMapsUiState(
                        installedMaps = emptyList(),
                        recommendedRegions = emptyList(),
                        filteredCatalogRegions = emptyList()
                    ),
                    onNavigateBack = { navigatedBack = true },
                    onOpenDrawer = { drawerOpened = true },
                    onSelectBaseSource = {},
                    onToggleWifiOnly = {},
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

        composeRule.onNodeWithTag("offline_maps_menu_button").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("offline_maps_back_button").assertDoesNotExist()
        composeRule.waitForIdle()
        assertTrue("Top-level drawer mode must invoke onOpenDrawer", drawerOpened)
        assertFalse("Top-level drawer mode must not invoke onNavigateBack", navigatedBack)
    }

    @Test
    fun offlineMapsScreen_pushedModeRendersBackArrow_andDispatchesNavigateBack() {
        var navigatedBack = false

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                OfflineMapsScreenContent(
                    uiState = OfflineMapsUiState(
                        installedMaps = emptyList(),
                        recommendedRegions = emptyList(),
                        filteredCatalogRegions = emptyList()
                    ),
                    onNavigateBack = { navigatedBack = true },
                    onOpenDrawer = null,
                    onSelectBaseSource = {},
                    onToggleWifiOnly = {},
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

        composeRule.onNodeWithTag("offline_maps_back_button").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("offline_maps_menu_button").assertDoesNotExist()
        composeRule.waitForIdle()
        assertTrue("Pushed contextual mode must invoke onNavigateBack", navigatedBack)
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

    @Tst("TST-MAP-076.3")
    @Test
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h800dp-xxhdpi")
    fun offlineMapsScreen_germanStressLocaleShowsPresetDropdownAndAutoLightDarkSummary() {
        var selectedTheme by mutableStateOf(OfflineMapRenderTheme.CYCLING_GRAVEL)

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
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

        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.THEME_DROPDOWN_FIELD).assertIsDisplayed()
        composeRule.onNodeWithText("Rad & Gravel").assertIsDisplayed()
        composeRule.onNodeWithText("Folgt automatisch dem Hell- und Dunkelmodus").assertIsDisplayed()

        // Open preset dropdown and pick Wandern & Trail
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.THEME_DROPDOWN_FIELD).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Wandern & Trail").assertIsDisplayed()
        composeRule.onNodeWithText("Minimal / Routenfokus").assertIsDisplayed()
        composeRule.onNodeWithText("Mapsforge Biker").assertIsDisplayed()
        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.themeOption(OfflineMapRenderTheme.HIKING_TRAIL))
            .performClick()
        composeRule.waitForIdle()
        assertEquals(OfflineMapRenderTheme.HIKING_TRAIL, selectedTheme)
        composeRule.onNodeWithText("Wandern & Trail").assertIsDisplayed()
    }

    @Test
    fun offlineMapsScreen_collapsesMultiRegionCountriesExpandsOnTapAndRefreshesCatalog() {
        val groups = OfflineMapCatalog.groupRegionsByCountry(
            catalogRegions = OfflineMapCatalog.ALL_REGIONS,
            continent = OfflineMapContinent.EUROPE,
            locale = java.util.Locale.ENGLISH,
            prioritizedCountryIso = "FR"
        )
        var refreshClicked = false
        var downloadedId: String? = null
        var uiState by mutableStateOf(
            OfflineMapsUiState(
                installedMaps = emptyList(),
                recommendedRegions = OfflineMapCatalog.recommendRegions(
                    latitude = null,
                    longitude = null,
                    locale = java.util.Locale.FRANCE
                ).regions,
                recommendationSource = OfflineMapRecommendationSource.LOCALE,
                prioritizedCountryIso = "FR",
                filteredCatalogRegions = OfflineMapCatalog.filterRegions(continent = OfflineMapContinent.EUROPE),
                catalogCountryGroups = groups,
                expandedCountryKeys = emptySet()
            )
        )

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                OfflineMapsScreenContent(
                    uiState = uiState,
                    onNavigateBack = {},
                    onSelectBaseSource = {},
                    onToggleWifiOnly = {},
                    onDownloadRegion = { downloadedId = it.id },
                    onCancelDownload = {},
                    onRequestDelete = {},
                    onConfirmDelete = {},
                    onDismissDelete = {},
                    onSearchQueryChange = {},
                    onSelectContinent = {},
                    onToggleCountryExpanded = { key ->
                        val next = if (key in uiState.expandedCountryKeys) {
                            uiState.expandedCountryKeys - key
                        } else {
                            uiState.expandedCountryKeys + key
                        }
                        uiState = uiState.copy(expandedCountryKeys = next)
                    },
                    onRefreshCatalog = { refreshClicked = true }
                )
            }
        }

        // Locale fallback hint is displayed when GPS is unavailable
        composeRule.onNodeWithTag("offline_maps_list")
            .performScrollToNode(hasTestTag("offline_maps_recommended_locale_hint"))
        composeRule.onNodeWithTag("offline_maps_recommended_locale_hint").assertIsDisplayed()

        // Catalog refresh button dispatches callback
        composeRule.onNodeWithTag("offline_maps_list")
            .performScrollToNode(hasTestTag("offline_maps_catalog_refresh"))
        composeRule.onNodeWithTag("offline_maps_catalog_refresh").performClick()
        assertTrue(refreshClicked)

        // Prioritized user country (France) header shows badge and starts collapsed
        composeRule.onNodeWithTag("offline_maps_list")
            .performScrollToNode(hasTestTag("catalog_country_iso_FR"))
        composeRule.onNodeWithTag("catalog_country_iso_FR").assertIsDisplayed()
        composeRule.onNodeWithTag("offline_maps_user_region_badge", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Your region").assertIsDisplayed()

        // Germany starts collapsed: Bayern sub-region is hidden until tapped
        composeRule.onNodeWithTag("offline_maps_list")
            .performScrollToNode(hasTestTag("catalog_country_iso_DE"))
        composeRule.onNodeWithTag("catalog_region_de_bayern").assertDoesNotExist()

        // Tapping Germany expands its 16 Bundeslaender and allows downloading Bayern
        composeRule.onNodeWithTag("catalog_country_iso_DE").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("offline_maps_list")
            .performScrollToNode(hasTestTag("catalog_region_de_bayern"))
        composeRule.onNodeWithTag("catalog_download_de_bayern").performClick()
        assertEquals("de_bayern", downloadedId)
    }

    @Test
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h800dp-xxhdpi")
    fun offlineMapsScreen_germanStressLocaleRendersCountryGroupAndUserRegionBadgeCleanly() {
        val groups = OfflineMapCatalog.groupRegionsByCountry(
            catalogRegions = OfflineMapCatalog.ALL_REGIONS,
            locale = java.util.Locale.GERMANY,
            prioritizedCountryIso = "DE"
        )
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
                OfflineMapsScreenContent(
                    uiState = OfflineMapsUiState(
                        installedMaps = emptyList(),
                        recommendedRegions = OfflineMapCatalog.recommendRegions(
                            latitude = null,
                            longitude = null,
                            locale = java.util.Locale.GERMANY
                        ).regions,
                        recommendationSource = OfflineMapRecommendationSource.LOCALE,
                        prioritizedCountryIso = "DE",
                        filteredCatalogRegions = OfflineMapCatalog.ALL_REGIONS,
                        catalogCountryGroups = groups,
                        expandedCountryKeys = setOf("iso_DE")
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
                    onSelectContinent = {}
                )
            }
        }

        composeRule.onNodeWithTag("offline_maps_list")
            .performScrollToNode(hasTestTag("offline_maps_recommended_locale_hint"))
        composeRule.onNodeWithText("Basierend auf Gerätesprache & Region").assertIsDisplayed()

        composeRule.onNodeWithTag("offline_maps_list")
            .performScrollToNode(hasTestTag("catalog_country_iso_DE"))
        composeRule.onNodeWithText("Deutschland").assertIsDisplayed()
        composeRule.onNodeWithText("Deine Region").assertIsDisplayed()

        composeRule.onNodeWithTag("offline_maps_list")
            .performScrollToNode(hasTestTag("catalog_region_de_baden_wuerttemberg"))
        composeRule.onNodeWithTag("catalog_region_de_baden_wuerttemberg").assertIsDisplayed()
        composeRule.onAllNodes(androidx.compose.ui.test.hasText("Baden-Württemberg"))[0].assertIsDisplayed()
    }

    @Test
    fun offlineMapsScreen_failedDownloadAllowsCollapseAndOfflineEmptyCountryShowsRetryFeedback() {
        val bayern = OfflineMapCatalog.findById("de_bayern")!!
        val bawu = OfflineMapCatalog.findById("de_baden_wuerttemberg")!!
        val russiaGroup = OfflineMapCountryGroup(
            countryKey = "iso_RU",
            canonicalCountry = "Russia",
            displayCountry = "Russia",
            countryIsoCode = "RU",
            continent = OfflineMapContinent.EUROPE,
            regions = emptyList(),
            remoteSubfolderPath = "russia/",
            isSubfolderLoaded = false
        )
        val germanyGroup = OfflineMapCountryGroup(
            countryKey = "iso_DE",
            canonicalCountry = "Germany",
            displayCountry = "Germany",
            countryIsoCode = "DE",
            continent = OfflineMapContinent.EUROPE,
            regions = listOf(bawu, bayern),
            remoteSubfolderPath = "europe/germany/",
            isSubfolderLoaded = true
        )
        var retriedCountryKey: String? = null
        var uiState by mutableStateOf(
            OfflineMapsUiState(
                installedMaps = emptyList(),
                recommendedRegions = emptyList(),
                filteredCatalogRegions = listOf(bawu, bayern),
                catalogCountryGroups = listOf(germanyGroup, russiaGroup),
                expandedCountryKeys = setOf("iso_DE", "iso_RU"),
                loadingCountryKeys = emptySet(),
                downloadsByRegionId = mapOf(
                    "de_bayern" to OfflineMapDownloadState(
                        regionId = "de_bayern",
                        status = OfflineMapDownloadStatus.FAILED,
                        errorCode = OfflineMapDownloadWorker.ERR_IO_ERROR
                    )
                )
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
                    onToggleCountryExpanded = { key ->
                        val next = if (key in uiState.expandedCountryKeys) {
                            uiState.expandedCountryKeys - key
                        } else {
                            uiState.expandedCountryKeys + key
                        }
                        uiState = uiState.copy(expandedCountryKeys = next)
                    },
                    onRetryLoadCountry = { retriedCountryKey = it }
                )
            }
        }

        // 1. Country with a FAILED download can be collapsed cleanly by tapping header
        composeRule.onNodeWithTag("offline_maps_list")
            .performScrollToNode(hasTestTag("catalog_region_de_bayern"))
        composeRule.onNodeWithTag("catalog_region_de_bayern").assertIsDisplayed()

        composeRule.onNodeWithTag("offline_maps_list")
            .performScrollToNode(hasTestTag("catalog_country_iso_DE"))
        composeRule.onNodeWithTag("catalog_country_iso_DE").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("catalog_region_de_bayern").assertDoesNotExist()

        // 2. Expanded uncached country while offline displays localized offline message & Retry CTA
        composeRule.onNodeWithTag("offline_maps_list")
            .performScrollToNode(hasTestTag("country_offline_empty_iso_RU"))
        composeRule.onNodeWithTag("country_offline_empty_iso_RU").assertIsDisplayed()
        composeRule.onNodeWithTag("country_retry_iso_RU").performClick()
        assertEquals("iso_RU", retriedCountryKey)
    }

    @Test
    fun offlineMapsScreen_prioritizedUserRegionCollapsesAndReExpandsEvenWithActiveDownloadAndInstalledMap() {
        val bayern = OfflineMapCatalog.findById("de_bayern")!!
        val bawu = OfflineMapCatalog.findById("de_baden_wuerttemberg")!!
        val installedBayern = InstalledOfflineMap(
            fileName = bayern.fileName,
            absolutePath = "/files/maps/${bayern.fileName}",
            displayName = bayern.displayName,
            catalogRegionId = bayern.id,
            fileSizeBytes = 620_000_000L,
            creationDateMs = 1764028800000L,
            boundingBox = bayern.boundingBox
        )
        val germanyGroup = OfflineMapCountryGroup(
            countryKey = "iso_DE",
            canonicalCountry = "Germany",
            displayCountry = "Germany",
            countryIsoCode = "DE",
            continent = OfflineMapContinent.EUROPE,
            regions = listOf(bawu, bayern),
            remoteSubfolderPath = "europe/germany/",
            isSubfolderLoaded = true,
            isPrioritizedForUser = true
        )
        var uiState by mutableStateOf(
            OfflineMapsUiState(
                installedMaps = listOf(installedBayern),
                recommendedRegions = listOf(bawu),
                recommendationSource = OfflineMapRecommendationSource.LOCALE,
                prioritizedCountryIso = "DE",
                filteredCatalogRegions = listOf(bawu, bayern),
                catalogCountryGroups = listOf(germanyGroup),
                expandedCountryKeys = emptySet(),
                collapsedCountryKeys = emptySet(),
                downloadsByRegionId = mapOf(
                    "de_baden_wuerttemberg" to OfflineMapDownloadState(
                        regionId = "de_baden_wuerttemberg",
                        status = OfflineMapDownloadStatus.RUNNING,
                        bytesDownloaded = 110_000_000L,
                        totalBytes = 440_000_000L,
                        progressFraction = 0.25f
                    )
                )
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
                    onToggleCountryExpanded = { key ->
                        val target = uiState.catalogCountryGroups.first { it.countryKey == key }
                        val wasExpanded = isCountryGroupExpanded(
                            group = target,
                            expandedCountryKeys = uiState.expandedCountryKeys,
                            collapsedCountryKeys = uiState.collapsedCountryKeys,
                            searchQuery = uiState.searchQuery,
                            downloadsByRegionId = uiState.downloadsByRegionId
                        )
                        uiState = uiState.copy(
                            expandedCountryKeys = if (wasExpanded) {
                                uiState.expandedCountryKeys - key
                            } else {
                                uiState.expandedCountryKeys + key
                            },
                            collapsedCountryKeys = if (wasExpanded) {
                                uiState.collapsedCountryKeys + key
                            } else {
                                uiState.collapsedCountryKeys - key
                            }
                        )
                    }
                )
            }
        }

        // Initially auto-expanded due to active download in prioritized Germany group
        composeRule.onNodeWithTag("offline_maps_list")
            .performScrollToNode(hasTestTag("catalog_country_iso_DE"))
        composeRule.onNodeWithTag("catalog_country_chevron_expanded_iso_DE", useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithTag("catalog_country_chevron_collapsed_iso_DE", useUnmergedTree = true)
            .assertDoesNotExist()
        composeRule.onNodeWithTag("offline_maps_list")
            .performScrollToNode(hasTestTag("catalog_region_de_baden_wuerttemberg"))
        composeRule.onNodeWithTag("catalog_region_de_baden_wuerttemberg").assertIsDisplayed()

        // Tap 1 on prioritized header MUST collapse even though active download + installed + recommended exist
        composeRule.onNodeWithTag("offline_maps_list")
            .performScrollToNode(hasTestTag("catalog_country_iso_DE"))
        composeRule.onNodeWithTag("catalog_country_iso_DE").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("catalog_region_de_baden_wuerttemberg").assertDoesNotExist()
        composeRule.onNodeWithTag("catalog_region_de_bayern").assertDoesNotExist()
        composeRule.onNodeWithTag("catalog_country_chevron_collapsed_iso_DE", useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithTag("catalog_country_chevron_expanded_iso_DE", useUnmergedTree = true)
            .assertDoesNotExist()

        // Tap 2 on prioritized header MUST re-expand cleanly
        composeRule.onNodeWithTag("catalog_country_iso_DE").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("catalog_country_chevron_expanded_iso_DE", useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithTag("offline_maps_list")
            .performScrollToNode(hasTestTag("catalog_region_de_baden_wuerttemberg"))
        composeRule.onNodeWithTag("catalog_region_de_baden_wuerttemberg").assertIsDisplayed()
    }

    @Test
    fun offlineMapsScreen_unloadedSubfolderHidesMisleadingSingleCountAndUpdatesToLoadedCountAfterFetch() {
        val nlFull = OfflineMapCatalog.findById("eu_netherlands")!!
        val nlProvinces = (1..12).map { idx ->
            OfflineMapRegion(
                id = "dyn_europe_netherlands_prov_$idx",
                displayName = "Netherlands — Province $idx",
                continent = OfflineMapContinent.EUROPE,
                country = "Netherlands",
                relativePath = "europe/netherlands/prov-$idx.map",
                fileName = "netherlands-prov-$idx.map",
                approxSizeMb = 50 + idx,
                boundingBox = OfflineMapBounds.UNKNOWN,
                countryIsoCode = "NL",
                isFullCountryPack = false
            )
        }
        val unloadedNl = OfflineMapCountryGroup(
            countryKey = "iso_NL",
            canonicalCountry = "Netherlands",
            displayCountry = "Netherlands",
            countryIsoCode = "NL",
            continent = OfflineMapContinent.EUROPE,
            regions = listOf(nlFull),
            remoteSubfolderPath = "europe/netherlands/",
            isSubfolderLoaded = false
        )
        val loadedNl = unloadedNl.copy(
            regions = listOf(nlFull) + nlProvinces,
            isSubfolderLoaded = true
        )
        var uiState by mutableStateOf(
            OfflineMapsUiState(
                installedMaps = emptyList(),
                recommendedRegions = emptyList(),
                filteredCatalogRegions = listOf(nlFull),
                catalogCountryGroups = listOf(unloadedNl),
                expandedCountryKeys = emptySet(),
                loadingCountryKeys = emptySet()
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
                    onToggleCountryExpanded = { key ->
                        uiState = uiState.copy(
                            expandedCountryKeys = uiState.expandedCountryKeys + key,
                            loadingCountryKeys = uiState.loadingCountryKeys + key
                        )
                    }
                )
            }
        }

        // Before expanding, Netherlands has 1 bundled region + unloaded subfolder:
        // MUST show "Sub-regions · Tap to load" and NEVER "1 region" / "1+ regions"
        composeRule.onNodeWithTag("offline_maps_list")
            .performScrollToNode(hasTestTag("catalog_country_iso_NL"))
        composeRule.onNodeWithTag("catalog_country_subtitle_iso_NL", useUnmergedTree = true)
            .assertTextEquals("Sub-regions · Tap to load")
        composeRule.onNodeWithText("1 region").assertDoesNotExist()
        composeRule.onNodeWithText("1+ regions · Tap to load all").assertDoesNotExist()

        // Tapping Netherlands expands and shows inline loading indicator below Full country pack
        composeRule.onNodeWithTag("catalog_country_iso_NL").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("offline_maps_list")
            .performScrollToNode(hasTestTag("country_loading_iso_NL"))
        composeRule.onNodeWithTag("country_loading_iso_NL").assertIsDisplayed()

        // Once subfolder finishes loading 13 entries, subtitle updates accurately to "13 regions"
        uiState = uiState.copy(
            catalogCountryGroups = listOf(loadedNl),
            loadingCountryKeys = emptySet()
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("offline_maps_list")
            .performScrollToNode(hasTestTag("catalog_country_iso_NL"))
        composeRule.onNodeWithTag("catalog_country_subtitle_iso_NL", useUnmergedTree = true)
            .assertTextEquals("13 regions")
        composeRule.onNodeWithTag("country_loading_iso_NL").assertDoesNotExist()
    }

    @Test
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h800dp-xxhdpi")
    fun offlineMapsScreen_germanDarkModeShowsUnloadedSubfolderPromptAndDistinctExpandedCollapsedChevrons() {
        val groups = OfflineMapCatalog.groupRegionsByCountry(
            catalogRegions = OfflineMapCatalog.ALL_REGIONS,
            continent = OfflineMapContinent.EUROPE,
            locale = java.util.Locale.GERMANY,
            prioritizedCountryIso = "DE",
            loadedSubfolderPaths = setOf("europe/germany/")
        )

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
                OfflineMapsScreenContent(
                    uiState = OfflineMapsUiState(
                        installedMaps = emptyList(),
                        recommendedRegions = emptyList(),
                        prioritizedCountryIso = "DE",
                        filteredCatalogRegions = OfflineMapCatalog.ALL_REGIONS,
                        catalogCountryGroups = groups,
                        expandedCountryKeys = setOf("iso_DE")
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
                    onSelectContinent = {}
                )
            }
        }

        // Expanded prioritized Deutschland shows active expanded chevron & exact loaded count
        composeRule.onNodeWithTag("offline_maps_list")
            .performScrollToNode(hasTestTag("catalog_country_iso_DE"))
        composeRule.onNodeWithTag("catalog_country_chevron_expanded_iso_DE", useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithTag("catalog_country_subtitle_iso_DE", useUnmergedTree = true)
            .assertTextEquals("16 Regionen")

        // Collapsed unloaded Niederlande shows collapsed chevron & localized tap-to-load prompt (never "1+")
        composeRule.onNodeWithTag("offline_maps_list")
            .performScrollToNode(hasTestTag("catalog_country_iso_NL"))
        composeRule.onNodeWithTag("catalog_country_chevron_collapsed_iso_NL", useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithTag("catalog_country_subtitle_iso_NL", useUnmergedTree = true)
            .assertTextEquals("Regionen · Tippen zum Laden")
    }

    @Tst("TST-MAP-076.4")
    @Test
    fun offlineMapsScreen_themeDropdownHasZeroMidWordWrapAndNoManualImportControlsAcrossStressLocales() {
        val baseContext = ApplicationProvider.getApplicationContext<android.content.Context>()
        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeRule,
            baseContext = baseContext,
            content = { _, _ ->
                ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                    OfflineMapsScreenContent(
                        uiState = OfflineMapsUiState(
                            installedMaps = emptyList(),
                            recommendedRegions = emptyList(),
                            filteredCatalogRegions = emptyList(),
                            renderTheme = OfflineMapRenderTheme.MINIMAL_COURSE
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
                        onSelectContinent = {}
                    )
                }
            },
            verify = { localeTag, localizedContext ->
                val cardBounds = composeRule.onNodeWithTag("offline_maps_storage_card")
                    .getUnclippedBoundsInRoot()
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.THEME_DROPDOWN_FIELD),
                    label = "$localeTag/minimalCourseDropdownField",
                    expectedText = localizedContext.getString(R.string.offline_map_theme_minimal_course),
                    containerBounds = cardBounds
                )
                composeRule.onNodeWithTag("offline_maps_import_button").assertDoesNotExist()
                composeRule.onNodeWithTag("offline_maps_import_theme_button").assertDoesNotExist()
                composeRule.onNodeWithTag("offline_maps_import_theme_hint").assertDoesNotExist()
                composeRule.onNodeWithTag("offline_maps_clear_theme_button").assertDoesNotExist()
            }
        )
    }

    @Tst("TST-MAP-080.5")
    @Test
    fun offlineMapsScreen_demSectionSupportsImportSingleDeleteAndDeleteAllDialogs() {
        val tile1 = InstalledDemTile("N47E011.hgt", "/dem/N47E011.hgt", HgtDemReader.SRTM1_FILE_SIZE_BYTES, HgtDemReader.HgtResolution.SRTM1, 0L)
        val tile2 = InstalledDemTile("N48E009.hgt", "/dem/N48E009.hgt", HgtDemReader.SRTM3_FILE_SIZE_BYTES, HgtDemReader.HgtResolution.SRTM3, 0L)
        var importClicked = false
        var deletedTileName: String? = null
        var deletedAll = false
        var uiState by mutableStateOf(
            OfflineMapsUiState(
                installedMaps = emptyList(),
                installedDemTiles = listOf(tile1, tile2),
                totalDemBytes = tile1.fileSizeBytes + tile2.fileSizeBytes,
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
                    onImportDemClick = { importClicked = true },
                    onRequestDeleteDemTile = { uiState = uiState.copy(pendingDeleteDemTile = it) },
                    onConfirmDeleteDemTile = {
                        deletedTileName = uiState.pendingDeleteDemTile?.fileName
                        uiState = uiState.copy(pendingDeleteDemTile = null)
                    },
                    onDismissDeleteDemTile = { uiState = uiState.copy(pendingDeleteDemTile = null) },
                    onRequestDeleteAllDem = { uiState = uiState.copy(pendingDeleteAllDem = true) },
                    onConfirmDeleteAllDem = {
                        deletedAll = true
                        uiState = uiState.copy(pendingDeleteAllDem = false, installedDemTiles = emptyList(), totalDemBytes = 0L)
                    },
                    onDismissDeleteAllDem = { uiState = uiState.copy(pendingDeleteAllDem = false) }
                )
            }
        }

        // ATT-10048 retired .map & theme import buttons stay absent
        composeRule.onNodeWithTag("offline_maps_import_button").assertDoesNotExist()
        composeRule.onNodeWithTag("offline_maps_import_theme_button").assertDoesNotExist()

        composeRule.onNodeWithTag("offline_maps_list").performScrollToNode(hasTestTag("offline_dem_import_button"))
        composeRule.onNodeWithTag("offline_dem_import_button").performClick()
        assertTrue(importClicked)

        composeRule.onNodeWithTag("offline_maps_list").performScrollToNode(hasTestTag("installed_dem_N47E011.hgt"))
        composeRule.onNodeWithTag("delete_dem_N47E011.hgt").performClick()
        composeRule.onNodeWithTag("offline_dem_confirm_delete").assertIsDisplayed().performClick()
        assertEquals("N47E011.hgt", deletedTileName)

        composeRule.onNodeWithTag("offline_maps_list").performScrollToNode(hasTestTag("offline_dem_delete_all_button"))
        composeRule.onNodeWithTag("offline_dem_delete_all_button").performClick()
        composeRule.onNodeWithTag("offline_dem_confirm_delete_all").assertIsDisplayed().performClick()
        assertTrue(deletedAll)
    }

    @Tst("TST-MAP-080.5")
    @Test
    fun offlineMapsScreen_demSectionCollapsesPacksOverFiveTilesAndExpandsOnTap() {
        val tiles = (45..52).map { lat ->
            InstalledDemTile("N${lat}E009.hgt", "/dem/N${lat}E009.hgt", HgtDemReader.SRTM3_FILE_SIZE_BYTES, HgtDemReader.HgtResolution.SRTM3, 0L)
        }
        var uiState by mutableStateOf(
            OfflineMapsUiState(
                installedMaps = emptyList(),
                installedDemTiles = tiles,
                totalDemBytes = tiles.sumOf { it.fileSizeBytes },
                isDemTileListExpanded = false,
                recommendedRegions = emptyList(),
                filteredCatalogRegions = emptyList()
            )
        )

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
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
                    onToggleDemTilesExpanded = { uiState = uiState.copy(isDemTileListExpanded = !uiState.isDemTileListExpanded) }
                )
            }
        }

        // > 5 tiles collapsed by default
        composeRule.onNodeWithTag("installed_dem_N45E009.hgt").assertDoesNotExist()
        composeRule.onNodeWithTag("offline_maps_list").performScrollToNode(hasTestTag("offline_dem_toggle_tiles"))
        composeRule.onNodeWithTag("offline_dem_toggle_tiles").performClick()
        composeRule.waitForIdle()

        // Expanded renders tiles via LazyColumn virtualization
        composeRule.onNodeWithTag("offline_maps_list").performScrollToNode(hasTestTag("installed_dem_N45E009.hgt"))
        composeRule.onNodeWithTag("installed_dem_N45E009.hgt").assertIsDisplayed()
    }

    @Tst("TST-MAP-080.5")
    @Test
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h800dp-xxhdpi")
    fun offlineMapsScreen_demSectionGermanStressLocaleRendersWithoutOverflow() {
        val baseContext = ApplicationProvider.getApplicationContext<android.content.Context>()
        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeRule,
            baseContext = baseContext,
            content = { _, _ ->
                ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
                    OfflineDemSummaryCard(
                        tiles = listOf(
                            InstalledDemTile("N47E011.hgt", "/dem/N47E011.hgt", HgtDemReader.SRTM1_FILE_SIZE_BYTES, HgtDemReader.HgtResolution.SRTM1, 0L),
                            InstalledDemTile("N48E009.hgt", "/dem/N48E009.hgt", HgtDemReader.SRTM3_FILE_SIZE_BYTES, HgtDemReader.HgtResolution.SRTM3, 0L)
                        ),
                        totalDemBytes = HgtDemReader.SRTM1_FILE_SIZE_BYTES + HgtDemReader.SRTM3_FILE_SIZE_BYTES,
                        isImporting = false,
                        isExpanded = false,
                        callbacks = OfflineDemCallbacks({}, {}, {}, {})
                    )
                }
            },
            verify = { localeTag, localizedContext ->
                val cardBounds = composeRule.onNodeWithTag("offline_dem_section_card").getUnclippedBoundsInRoot()
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag("offline_dem_import_button"),
                    label = "$localeTag/demImportButton",
                    expectedText = localizedContext.getString(R.string.offline_dem_action_import),
                    containerBounds = cardBounds
                )
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag("offline_dem_delete_all_button"),
                    label = "$localeTag/demDeleteAllButton",
                    expectedText = localizedContext.getString(R.string.offline_dem_action_delete_all),
                    containerBounds = cardBounds
                )
            }
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h800dp-xxhdpi")
    fun offlineMapsScreen_rendersFreizeitkarteContourAttributionAndContourIndicatorInGerman() {
        val bayern = OfflineMapCatalog.findById("de_bayern")!!
        val california = OfflineMapCatalog.findById("na_us_california")!!
        val groups = OfflineMapCatalog.groupRegionsByCountry(
            catalogRegions = listOf(bayern, california),
            locale = java.util.Locale.GERMANY,
            prioritizedCountryIso = "DE"
        )
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                OfflineMapsScreenContent(
                    uiState = OfflineMapsUiState(
                        installedMaps = emptyList(),
                        recommendedRegions = listOf(bayern),
                        recommendationSource = OfflineMapRecommendationSource.LOCATION,
                        prioritizedCountryIso = "DE",
                        filteredCatalogRegions = listOf(bayern, california),
                        catalogCountryGroups = groups,
                        expandedCountryKeys = setOf("iso_DE", "iso_US")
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
                    onSelectContinent = {}
                )
            }
        }

        // Contour-enabled Bayern displays localized "Höhenlinien" indicator
        composeRule.onNodeWithTag("offline_maps_list")
            .performScrollToNode(hasTestTag("recommended_region_de_bayern"))
        composeRule.onAllNodesWithText("Höhenlinien", substring = true).onFirst().assertIsDisplayed()

        // Catalog header displays CC-BY-3.0 / Freizeitkarte / OpenStreetMap attribution
        composeRule.onNodeWithTag("offline_maps_list")
            .performScrollToNode(hasTestTag("offline_maps_catalog_attribution"))
        composeRule.onNodeWithTag("offline_maps_catalog_attribution").assertIsDisplayed()
        composeRule.onNodeWithText("Freizeitkarte (CC-BY-3.0)", substring = true).assertIsDisplayed()
    }

    @Tst("TST-MAP-081.4")
    @Test
    fun offlineDemSection_rendersHillshadingToggleWithDynamicDemSubtitlesAndDispatchesCallback() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val tile = InstalledDemTile(
            "N48E009.hgt",
            "/dem/N48E009.hgt",
            HgtDemReader.SRTM3_FILE_SIZE_BYTES,
            HgtDemReader.HgtResolution.SRTM3,
            0L
        )
        var uiState by mutableStateOf(
            OfflineMapsUiState(
                installedDemTiles = emptyList(),
                hillshadingEnabled = true
            )
        )
        val toggledValues = mutableListOf<Boolean>()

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
                    onToggleHillshading = { enabled ->
                        toggledValues.add(enabled)
                        uiState = uiState.copy(hillshadingEnabled = enabled)
                    }
                )
            }
        }

        // 0 DEM tiles -> displays no-DEM requirement hint
        composeRule.onNodeWithTag("offline_maps_list")
            .performScrollToNode(hasTestTag("offline_dem_section_card"))
        composeRule.onNodeWithTag("offline_dem_hillshading_row").assertIsDisplayed()
        composeRule.onNodeWithTag("offline_dem_hillshading_subtitle")
            .assertTextEquals(ctx.getString(R.string.offline_map_hillshading_summary_no_dem))

        // Populate a DEM tile while enabled -> displays Active subtitle
        composeRule.runOnIdle {
            uiState = uiState.copy(
                installedDemTiles = listOf(tile),
                totalDemBytes = tile.fileSizeBytes
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("offline_dem_hillshading_subtitle")
            .assertTextEquals(ctx.getString(R.string.offline_map_hillshading_summary_active))

        // Toggle switch OFF -> dispatches callback and switches subtitle to Disabled
        composeRule.onNodeWithTag("offline_dem_hillshading_switch").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(false), toggledValues)
        composeRule.onNodeWithTag("offline_dem_hillshading_subtitle")
            .assertTextEquals(ctx.getString(R.string.offline_map_hillshading_summary_disabled))
    }

    @Tst("TST-MAP-076.3")
    @Test
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h800dp-xxhdpi")
    fun offlineMapsScreen_styleDropdownRendersDividersSelectedStateAndHonestHikingSubtitleInGerman() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                OfflineMapsScreenContent(
                    uiState = OfflineMapsUiState(
                        installedMaps = emptyList(),
                        recommendedRegions = emptyList(),
                        filteredCatalogRegions = emptyList(),
                        renderTheme = OfflineMapRenderTheme.HIKING_TRAIL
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
                    onSelectContinent = {}
                )
            }
        }

        composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.THEME_DROPDOWN_FIELD)
            .performScrollTo()
            .performClick()
        composeRule.waitForIdle()

        // Selected item carries selected semantics; all others are unselected
        for (preset in OfflineMapRenderTheme.BUILT_IN_PRESETS) {
            val item = composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.themeOption(preset))
                .assertIsDisplayed()
            if (preset == OfflineMapRenderTheme.HIKING_TRAIL) {
                item.assertIsSelected()
            } else {
                item.assertIsNotSelected()
            }
        }

        // 5 dividers separate the 6 style items
        for (i in 0 until OfflineMapRenderTheme.BUILT_IN_PRESETS.lastIndex) {
            composeRule.onNodeWithTag(OfflineMapLayerSwitcherTestTags.themeDivider(i)).assertIsDisplayed()
        }

        // Honest German Hiking & Trail subtitle (no unconditional "Höhenlinien" claim)
        val deHikingSubtitle = ctx.getString(R.string.offline_map_theme_hiking_trail_subtitle)
        assertEquals("Wanderwege, SAC-Pfade, Gipfel & Hütten", deHikingSubtitle)
        assertFalse(deHikingSubtitle.contains("Höhenlinien", ignoreCase = true))
        composeRule.onNodeWithText(deHikingSubtitle).assertIsDisplayed()
    }

    @Tst("TST-MAP-081.6")
    @Test
    fun offlineDemSection_renders1TapDownloadCtaLiveProgressCancelCompleteAndErrorStates() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val monaco = InstalledOfflineMap(
            fileName = "monaco.map",
            absolutePath = "/files/maps/monaco.map",
            displayName = "Monaco",
            catalogRegionId = "eu_monaco",
            fileSizeBytes = 354_495L,
            creationDateMs = 1764028800000L,
            boundingBox = OfflineMapBounds(43.72, 7.40, 43.76, 7.45)
        )
        val tile = InstalledDemTile(
            "N43E007.hgt",
            "/dem/N43E007.hgt",
            HgtDemReader.SRTM1_FILE_SIZE_BYTES,
            HgtDemReader.HgtResolution.SRTM1,
            0L
        )
        var downloadClicks = 0
        var cancelClicks = 0
        var uiState by mutableStateOf(
            OfflineMapsUiState(
                installedMaps = listOf(monaco),
                installedDemTiles = emptyList(),
                missingDemTileCount = 12,
                estimatedDemDownloadBytes = 84L * 1024L * 1024L,
                hillshadingEnabled = true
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
                    onDownloadDemClick = { downloadClicks++ },
                    onCancelDemDownloadClick = { cancelClicks++ }
                )
            }
        }

        // 1. Installed maps + missing DEM tiles -> prominent 1-tap Download CTA + info line
        composeRule.onNodeWithTag("offline_maps_list")
            .performScrollToNode(hasTestTag("offline_dem_download_button"))
        composeRule.onNodeWithTag("offline_dem_missing_info").assertIsDisplayed()
        composeRule.onNodeWithTag("offline_dem_download_button").assertIsDisplayed().performClick()
        assertEquals(1, downloadClicks)

        // 2. Active RUNNING download -> progress bar, tile counter, and Cancel button
        composeRule.runOnIdle {
            uiState = uiState.copy(
                demDownloadState = OfflineDemDownloadState(
                    status = OfflineDemDownloadStatus.RUNNING,
                    completedTiles = 3,
                    totalTiles = 12,
                    currentTileId = "N48E009"
                )
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("offline_dem_download_status")
            .assertIsDisplayed()
            .assertTextEquals(ctx.getString(R.string.offline_dem_downloading_progress_format, 3, 12))
        composeRule.onNodeWithTag("offline_dem_download_progress_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("offline_dem_cancel_download_button").assertIsDisplayed().performClick()
        assertEquals(1, cancelClicks)

        // 3. Failed state -> surfaces localized error message and allows 1-tap retry
        composeRule.runOnIdle {
            uiState = uiState.copy(
                demDownloadState = OfflineDemDownloadState(
                    status = OfflineDemDownloadStatus.FAILED,
                    errorCode = OfflineDemDownloadWorker.ERR_INSUFFICIENT_SPACE
                )
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("offline_dem_download_error")
            .assertIsDisplayed()
            .assertTextEquals(ctx.getString(R.string.offline_maps_status_failed_space))
        composeRule.onNodeWithTag("offline_dem_download_button").assertIsDisplayed()

        // 4. Complete state -> hides Download button and shows complete confirmation row
        composeRule.runOnIdle {
            uiState = uiState.copy(
                installedDemTiles = listOf(tile),
                totalDemBytes = tile.fileSizeBytes,
                missingDemTileCount = 0,
                demDownloadState = OfflineDemDownloadState(status = OfflineDemDownloadStatus.SUCCEEDED, downloadedTiles = 1)
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("offline_dem_complete_status").assertIsDisplayed()
        composeRule.onNodeWithTag("offline_dem_download_button").assertDoesNotExist()
    }

    @Tst("TST-MAP-081.5", "TST-MAP-081.6")
    @Test
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h800dp-xxhdpi")
    fun offlineDemDownloadCta_rendersSingleLineZeroOverflowAcrossStressLocales() {
        val baseContext = ApplicationProvider.getApplicationContext<android.content.Context>()
        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeRule,
            baseContext = baseContext,
            content = { _, _ ->
                ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
                    OfflineDemSummaryCard(
                        tiles = emptyList(),
                        totalDemBytes = 0L,
                        isImporting = false,
                        isExpanded = false,
                        hasInstalledMaps = true,
                        missingDemTileCount = 12,
                        estimatedDemDownloadBytes = 84L * 1024L * 1024L,
                        callbacks = OfflineDemCallbacks({}, {}, {}, {})
                    )
                }
            },
            verify = { localeTag, localizedContext ->
                val cardBounds = composeRule.onNodeWithTag("offline_dem_section_card").getUnclippedBoundsInRoot()
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag("offline_dem_download_button"),
                    label = "$localeTag/demDownloadButton",
                    expectedText = localizedContext.getString(R.string.offline_dem_action_download),
                    containerBounds = cardBounds
                )
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag("offline_dem_import_button"),
                    label = "$localeTag/demImportSecondaryButton",
                    expectedText = localizedContext.getString(R.string.offline_dem_action_import),
                    containerBounds = cardBounds
                )
            }
        )
    }
}
