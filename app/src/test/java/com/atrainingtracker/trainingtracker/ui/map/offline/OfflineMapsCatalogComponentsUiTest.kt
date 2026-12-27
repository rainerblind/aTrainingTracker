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
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Direct behavioral Robolectric Jetpack Compose verification suite for all reusable components in
 * `OfflineMapsCatalogComponents.kt` (`REQ-MAP-089.3`, `TST-MAP-089.3`, `ATT-10949`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class OfflineMapsCatalogComponentsUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    @Tst("TST-MAP-089.3")
    fun countryGroupHeaderCard_rendersSubtitlesStatesUserBadgeAndDispatchesToggle() {
        val bayern = OfflineMapCatalog.findById("de_bayern")!!
        val sachsen = OfflineMapCatalog.findById("de_sachsen")!!
        var group by mutableStateOf(
            OfflineMapCountryGroup(
                countryKey = "iso_DE",
                canonicalCountry = "Germany",
                displayCountry = "Germany",
                countryIsoCode = "DE",
                continent = OfflineMapContinent.EUROPE,
                regions = listOf(bayern, sachsen),
                remoteSubfolderPath = "europe/germany/",
                isSubfolderLoaded = true,
                isPrioritizedForUser = true
            )
        )
        var isExpanded by mutableStateOf(false)
        var isLoading by mutableStateOf(false)
        var installedCount by mutableIntStateOf(1)
        var toggleClicks = 0

        composeRule.setContent {
            ATrainingTrackerTheme {
                CountryGroupHeaderCard(
                    group = group,
                    isExpanded = isExpanded,
                    isLoading = isLoading,
                    installedCount = installedCount,
                    onToggle = {
                        toggleClicks++
                        isExpanded = !isExpanded
                    }
                )
            }
        }

        // Collapsed with prioritized badge & installed count in subtitle
        composeRule.onNodeWithTag("catalog_country_iso_DE").assertIsDisplayed()
        composeRule.onNodeWithTag("offline_maps_user_region_badge", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("catalog_country_chevron_collapsed_iso_DE", useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithTag("catalog_country_subtitle_iso_DE", useUnmergedTree = true)
            .assertTextContains(context.getString(R.string.offline_maps_country_regions_count, 2), substring = true)
            .assertTextContains("1 ${context.getString(R.string.offline_maps_installed_badge)}", substring = true)

        // Click toggles to expanded chevron
        composeRule.onNodeWithTag("catalog_country_iso_DE").performClick()
        composeRule.waitForIdle()
        assertEquals(1, toggleClicks)
        composeRule.onNodeWithTag("catalog_country_chevron_expanded_iso_DE", useUnmergedTree = true)
            .assertIsDisplayed()

        // Loading state hides chevrons
        isLoading = true
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("catalog_country_chevron_expanded_iso_DE", useUnmergedTree = true)
            .assertDoesNotExist()
        composeRule.onNodeWithTag("catalog_country_chevron_collapsed_iso_DE", useUnmergedTree = true)
            .assertDoesNotExist()

        // Unloaded remote subfolder shows truthful tap-to-load subregions subtitle (no fake count)
        isLoading = false
        installedCount = 0
        group = group.copy(isSubfolderLoaded = false, isPrioritizedForUser = false)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("offline_maps_user_region_badge", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("catalog_country_subtitle_iso_DE", useUnmergedTree = true)
            .assertTextContains(context.getString(R.string.offline_maps_country_subregions_tap_to_load))

        // Empty loaded group -> tap-to-load; single loaded region -> single-region label
        group = group.copy(regions = emptyList(), remoteSubfolderPath = null, isSubfolderLoaded = true)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("catalog_country_subtitle_iso_DE", useUnmergedTree = true)
            .assertTextContains(context.getString(R.string.offline_maps_country_tap_to_load))

        group = group.copy(regions = listOf(bayern))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("catalog_country_subtitle_iso_DE", useUnmergedTree = true)
            .assertTextContains(context.getString(R.string.offline_maps_country_single_region))
    }

    @Test
    @Tst("TST-MAP-089.3")
    fun catalogRegionCardAndSubRegionRow_coverIdleActiveFailedInstalledAndExpandedChildContainer() {
        val regionWithContours = OfflineMapCatalog.findById("de_bayern")!!
        val regionWithoutContours = regionWithContours.copy(
            id = "test_plain_region",
            displayName = "Plain Valley",
            provider = OfflineMapProvider.MAPSFORGE
        )
        var isInstalled by mutableStateOf(false)
        var downloadState by mutableStateOf<OfflineMapDownloadState?>(null)
        var downloadClicks = 0
        var cancelClicks = 0

        composeRule.setContent {
            ATrainingTrackerTheme {
                Column {
                    CatalogRegionCard(
                        region = regionWithContours,
                        isInstalled = isInstalled,
                        isPrioritizedForUser = true,
                        downloadState = downloadState,
                        onDownload = { downloadClicks++ },
                        onCancel = { cancelClicks++ },
                        tagPrefix = "catalog"
                    )
                    ExpandedCountryChildRowContainer(isFirst = true, isLast = false) {
                        CatalogSubRegionRow(
                            region = regionWithoutContours,
                            titleText = "Plain Valley",
                            subtitleLead = "Germany",
                            isInstalled = false,
                            downloadState = null,
                            onDownload = { downloadClicks++ },
                            onCancel = {},
                            tagPrefix = "sub"
                        )
                    }
                    ExpandedCountryChildRowContainer(isFirst = false, isLast = true) {
                        Text(text = "Trailing Sub-Region Row")
                    }
                }
            }
        }

        // Idle state: prioritized badge, download button works, expanded child rows render cleanly
        composeRule.onNodeWithTag("catalog_region_${regionWithContours.id}").assertIsDisplayed()
        composeRule.onNodeWithTag("offline_maps_user_region_badge").assertIsDisplayed()
        composeRule.onNodeWithTag("catalog_download_${regionWithContours.id}").performClick()
        assertEquals(1, downloadClicks)

        composeRule.onNodeWithTag("sub_region_test_plain_region").assertIsDisplayed()
        composeRule.onNodeWithTag("sub_download_test_plain_region").performClick()
        assertEquals(2, downloadClicks)
        composeRule.onNodeWithText("Trailing Sub-Region Row").assertIsDisplayed()

        // Active RUNNING state: progress percentage shown and Cancel button dispatches callback
        downloadState = OfflineMapDownloadState(
            regionId = regionWithContours.id,
            status = OfflineMapDownloadStatus.RUNNING,
            bytesDownloaded = 45_000_000L,
            totalBytes = 100_000_000L,
            progressFraction = 0.45f
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithText(context.getString(R.string.offline_maps_status_downloading_format, 45))
            .assertIsDisplayed()
        composeRule.onNodeWithTag("catalog_cancel_${regionWithContours.id}").performClick()
        assertEquals(1, cancelClicks)

        // FAILED (insufficient space) -> space error + Retry triggers onDownload
        downloadState = OfflineMapDownloadState(
            regionId = regionWithContours.id,
            status = OfflineMapDownloadStatus.FAILED,
            errorCode = OfflineMapDownloadWorker.ERR_INSUFFICIENT_SPACE
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithText(context.getString(R.string.offline_maps_status_failed_space))
            .assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.offline_maps_action_retry)).performClick()
        assertEquals(3, downloadClicks)

        // FAILED (generic error) -> generic failure string
        downloadState = OfflineMapDownloadState(
            regionId = regionWithContours.id,
            status = OfflineMapDownloadStatus.FAILED,
            errorCode = OfflineMapDownloadWorker.ERR_HTTP_ERROR
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithText(context.getString(R.string.offline_maps_status_failed))
            .assertIsDisplayed()

        // Installed state -> Installed badge rendered, download button hidden
        downloadState = null
        isInstalled = true
        composeRule.waitForIdle()
        composeRule.onNodeWithText(context.getString(R.string.offline_maps_installed_badge))
            .assertIsDisplayed()
        composeRule.onNodeWithTag("catalog_download_${regionWithContours.id}").assertDoesNotExist()
    }

    @Test
    @Tst("TST-MAP-089.3")
    fun catalogSectionHeaderDownloadProgressRowSectionHeaderAndContinentLabels_behaveCorrectly() {
        var isRefreshing by mutableStateOf(false)
        var refreshClicks = 0
        var progressState by mutableStateOf(
            OfflineMapDownloadState(
                regionId = "de_sachsen",
                status = OfflineMapDownloadStatus.ENQUEUED,
                isQueuedBehindActive = true
            )
        )
        var rowCancelClicks = 0

        composeRule.setContent {
            ATrainingTrackerTheme {
                Column {
                    CatalogSectionHeader(
                        title = "Catalog",
                        count = 42,
                        isRefreshing = isRefreshing,
                        onRefresh = { refreshClicks++ }
                    )
                    SectionHeader(title = "Installed", count = 3)
                    SectionHeader(title = "Recommended", count = null)
                    DownloadProgressRow(
                        state = progressState,
                        onCancel = { rowCancelClicks++ }
                    )
                    for (continent in OfflineMapContinent.entries) {
                        Text(text = continentLabel(continent))
                    }
                }
            }
        }

        // CatalogSectionHeader idle -> enabled refresh button fires callback; count shown
        composeRule.onNodeWithText("Catalog").assertIsDisplayed()
        composeRule.onNodeWithText("42").assertIsDisplayed()
        composeRule.onNodeWithTag("offline_maps_catalog_refresh").assertIsEnabled().performClick()
        assertEquals(1, refreshClicks)

        // Refreshing disables refresh button
        isRefreshing = true
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("offline_maps_catalog_refresh").assertIsNotEnabled()

        // SectionHeader renders with and without count
        composeRule.onNodeWithText("Installed").assertIsDisplayed()
        composeRule.onNodeWithText("3").assertIsDisplayed()
        composeRule.onNodeWithText("Recommended").assertIsDisplayed()

        // DownloadProgressRow: waiting in queue -> queued -> indeterminate running -> cancel callback
        composeRule.onNodeWithText(context.getString(R.string.offline_maps_status_waiting_in_queue))
            .assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.offline_maps_action_cancel)).performClick()
        assertEquals(1, rowCancelClicks)

        progressState = OfflineMapDownloadState(
            regionId = "de_sachsen",
            status = OfflineMapDownloadStatus.ENQUEUED,
            isQueuedBehindActive = false
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithText(context.getString(R.string.offline_maps_status_queued))
            .assertIsDisplayed()

        progressState = OfflineMapDownloadState(
            regionId = "de_sachsen",
            status = OfflineMapDownloadStatus.RUNNING,
            bytesDownloaded = 0L,
            totalBytes = 0L
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithText(context.getString(R.string.offline_maps_status_downloading_indeterminate))
            .assertIsDisplayed()

        // All 6 continent labels resolve cleanly
        composeRule.onNodeWithText(context.getString(R.string.offline_maps_continent_europe)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.offline_maps_continent_north_america)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.offline_maps_continent_south_america)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.offline_maps_continent_asia)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.offline_maps_continent_africa)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.offline_maps_continent_oceania)).assertIsDisplayed()
    }
}
