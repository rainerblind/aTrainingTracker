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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions
import java.util.Locale

private data class CatalogListCallbacks(
    val onDownloadRegion: (OfflineMapRegion) -> Unit,
    val onCancelDownload: (String) -> Unit,
    val onToggleCountryExpanded: (String) -> Unit,
    val onRetryLoadCountry: (String) -> Unit
)

/**
 * Full-screen Material 3 Offline Maps Manager (`REQ-MAP-072.4`, `ATT-9771`, `ATT-9862`, `ATT-10048`).
 *
 * Reachable as a top-level Settings destination in
 * [com.atrainingtracker.trainingtracker.ui.navigation.AppNavigationDrawer] (rendering the Hamburger
 * Menu icon via [onOpenDrawer]) and contextually from Map Layers & pre-ride route coverage prompts
 * (rendering the Back arrow via [onNavigateBack] when [onOpenDrawer] is `null`).
 */
@Composable
fun OfflineMapsScreen(
    onNavigateBack: () -> Unit,
    onOpenDrawer: (() -> Unit)? = null,
    viewModel: OfflineMapsViewModel = viewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val resources = LocalResources.current

    LaunchedEffect(uiState.feedback) {
        val feedback = uiState.feedback ?: return@LaunchedEffect
        val message = formatFeedbackMessage(resources, feedback)
        snackbarHostState.showSnackbar(message)
        viewModel.clearFeedback()
    }

    OfflineMapsScreenContent(
        uiState = uiState,
        snackbarHostState = snackbarHostState,
        onNavigateBack = onNavigateBack,
        onOpenDrawer = onOpenDrawer,
        onSelectBaseSource = viewModel::setBaseSource,
        onToggleWifiOnly = viewModel::setWifiOnlyDownloads,
        onDownloadRegion = viewModel::downloadRegion,
        onCancelDownload = viewModel::cancelDownload,
        onRequestDelete = viewModel::requestDelete,
        onConfirmDelete = viewModel::confirmDelete,
        onDismissDelete = viewModel::dismissDeleteDialog,
        onSearchQueryChange = viewModel::updateSearchQuery,
        onSelectContinent = viewModel::selectContinent,
        onToggleCountryExpanded = viewModel::toggleCountryExpanded,
        onRetryLoadCountry = viewModel::retryLoadCountrySubfolder,
        onRefreshCatalog = viewModel::refreshRemoteCatalog,
        onSelectRenderTheme = viewModel::setRenderTheme,
        onSelectBSportRenderTheme = viewModel::setBSportRenderTheme,
        onSelectSportTypeRenderTheme = viewModel::setSportTypeRenderTheme,
        onToggleHillshading = viewModel::setHillshadingEnabled,
        onRetryDemDownload = viewModel::retryDemDownload,
        onCancelDemDownloadClick = viewModel::cancelDemDownload
    )
}

private fun formatFeedbackMessage(
    resources: android.content.res.Resources,
    feedback: OfflineMapsFeedback
): String = when (feedback) {
    is OfflineMapsFeedback.DeleteSucceeded ->
        resources.getString(R.string.offline_maps_feedback_delete_success, feedback.mapName)
    OfflineMapsFeedback.DeleteFailed ->
        resources.getString(R.string.offline_maps_feedback_delete_failed)
    is OfflineMapsFeedback.DownloadStarted ->
        resources.getString(R.string.offline_maps_feedback_download_started, feedback.regionName)
    OfflineMapsFeedback.DownloadUnavailable ->
        resources.getString(R.string.offline_maps_feedback_download_unavailable)
    is OfflineMapsFeedback.DemDownloadStarted -> if (feedback.tileCount == 1) {
        resources.getString(R.string.offline_dem_feedback_download_started_single)
    } else {
        resources.getString(R.string.offline_dem_feedback_download_started_plural, feedback.tileCount)
    }
    is OfflineMapsFeedback.DemDownloadSucceeded -> if (feedback.downloadedCount == 1) {
        resources.getString(R.string.offline_dem_feedback_download_complete_single)
    } else {
        resources.getString(R.string.offline_dem_feedback_download_complete_plural, feedback.downloadedCount)
    }
    OfflineMapsFeedback.DemDownloadAlreadyComplete ->
        resources.getString(R.string.offline_dem_feedback_already_complete)
    OfflineMapsFeedback.DemDownloadInsufficientSpace ->
        resources.getString(R.string.offline_maps_status_failed_space)
    OfflineMapsFeedback.DemDownloadFailed ->
        resources.getString(R.string.offline_dem_status_failed)
}

@Composable
internal fun OfflineMapsScreenContent(
    uiState: OfflineMapsUiState,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    onNavigateBack: () -> Unit,
    onOpenDrawer: (() -> Unit)? = null,
    onSelectBaseSource: (MapBaseSource) -> Unit,
    onToggleWifiOnly: (Boolean) -> Unit,
    onDownloadRegion: (OfflineMapRegion) -> Unit,
    onCancelDownload: (String) -> Unit,
    onRequestDelete: (InstalledOfflineMap) -> Unit,
    onConfirmDelete: () -> Unit,
    onDismissDelete: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSelectContinent: (OfflineMapContinent?) -> Unit,
    onToggleCountryExpanded: (String) -> Unit = {},
    onRetryLoadCountry: (String) -> Unit = {},
    onRefreshCatalog: () -> Unit = {},
    onSelectRenderTheme: (OfflineMapRenderTheme) -> Unit = {},
    onSelectBSportRenderTheme: (BSportType, OfflineMapRenderTheme?) -> Unit = { _, _ -> },
    onSelectSportTypeRenderTheme: (Long, OfflineMapRenderTheme?) -> Unit = { _, _ -> },
    onToggleHillshading: (Boolean) -> Unit = {},
    onRetryDemDownload: () -> Unit = {},
    onCancelDemDownloadClick: () -> Unit = {}
) {
    val installedByFileName = remember(uiState.installedMaps) {
        uiState.installedMaps.associateBy { it.fileName.lowercase(Locale.ROOT) }
    }
    val currentLocale = LocalConfiguration.current.locales[0]
    val effectiveCountryGroups = rememberEffectiveCountryGroups(uiState, currentLocale)
    val navBarBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val catalogCallbacks = remember(onDownloadRegion, onCancelDownload, onToggleCountryExpanded, onRetryLoadCountry) {
        CatalogListCallbacks(onDownloadRegion, onCancelDownload, onToggleCountryExpanded, onRetryLoadCountry)
    }

    Scaffold(
        topBar = { OfflineMapsTopBar(onOpenDrawer = onOpenDrawer, onNavigateBack = onNavigateBack) },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .testTag("offline_maps_list"),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 12.dp,
                bottom = 24.dp + navBarBottomPadding
            ),
            verticalArrangement = Arrangement.Top
        ) {
            item(key = "storage_and_controls") {
                StorageAndControlsCard(
                    uiState = uiState,
                    onSelectBaseSource = onSelectBaseSource,
                    onToggleWifiOnly = onToggleWifiOnly,
                    onSelectRenderTheme = onSelectRenderTheme,
                    onSelectBSportRenderTheme = onSelectBSportRenderTheme,
                    onSelectSportTypeRenderTheme = onSelectSportTypeRenderTheme,
                    onToggleHillshading = onToggleHillshading,
                    onRetryDemDownload = onRetryDemDownload,
                    onCancelDemDownload = onCancelDemDownloadClick
                )
            }
            installedMapsSection(uiState, onDownloadRegion, onCancelDownload, onRequestDelete)
            recommendedRegionsSection(uiState, installedByFileName, currentLocale, onDownloadRegion, onCancelDownload)
            catalogHeaderAndFilters(
                uiState,
                effectiveCountryGroups.size,
                onRefreshCatalog,
                onSearchQueryChange,
                onSelectContinent
            )
            catalogCountryGroupsSection(uiState, effectiveCountryGroups, installedByFileName, catalogCallbacks)
        }
    }

    uiState.pendingDeleteMap?.let { DeleteOfflineMapDialog(it, onConfirmDelete, onDismissDelete) }
}

@Composable
private fun rememberEffectiveCountryGroups(
    uiState: OfflineMapsUiState,
    currentLocale: Locale
): List<OfflineMapCountryGroup> = remember(
    uiState.catalogCountryGroups,
    uiState.filteredCatalogRegions,
    uiState.prioritizedCountryIso,
    currentLocale
) {
    if (uiState.catalogCountryGroups.isNotEmpty() || uiState.filteredCatalogRegions.isEmpty()) {
        uiState.catalogCountryGroups
    } else {
        OfflineMapCatalog.groupRegionsByCountry(
            catalogRegions = uiState.filteredCatalogRegions,
            locale = currentLocale,
            prioritizedCountryIso = uiState.prioritizedCountryIso,
            knownSubfolders = emptyList()
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OfflineMapsTopBar(
    onOpenDrawer: (() -> Unit)?,
    onNavigateBack: () -> Unit
) {
    TopAppBar(
        title = {
            Text(
                text = stringResource(R.string.offline_maps_title),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        navigationIcon = {
            if (onOpenDrawer != null) {
                IconButton(
                    onClick = onOpenDrawer,
                    modifier = Modifier.testTag("offline_maps_menu_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Menu,
                        contentDescription = stringResource(R.string.navigation_drawer_open)
                    )
                }
            } else {
                IconButton(
                    onClick = onNavigateBack,
                    modifier = Modifier.testTag("offline_maps_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.back)
                    )
                }
            }
        }
    )
}

private fun LazyListScope.installedMapsSection(
    uiState: OfflineMapsUiState,
    onDownloadRegion: (OfflineMapRegion) -> Unit,
    onCancelDownload: (String) -> Unit,
    onRequestDelete: (InstalledOfflineMap) -> Unit
) {
    item(key = "installed_header") {
        SectionHeader(
            title = stringResource(R.string.offline_maps_installed_section_title),
            count = uiState.installedMaps.size,
            modifier = Modifier.padding(top = 12.dp)
        )
    }
    if (uiState.installedMaps.isEmpty()) {
        item(key = "installed_empty") { InstalledMapsEmptyPlaceholder() }
    } else {
        items(items = uiState.installedMaps, key = { "installed_${it.fileName}" }) { installedMap ->
            val matchingRegion = installedMap.catalogRegionId?.let { id ->
                uiState.catalogRegionsById[id] ?: OfflineMapCatalog.findById(id)
            }
            val downloadState = matchingRegion?.let { uiState.downloadsByRegionId[it.id] }
            InstalledMapCard(
                map = installedMap,
                catalogRegion = matchingRegion,
                downloadState = downloadState,
                onUpdate = { matchingRegion?.let(onDownloadRegion) },
                onCancelDownload = { matchingRegion?.let { onCancelDownload(it.id) } },
                onRequestDelete = { onRequestDelete(installedMap) },
                modifier = Modifier.padding(top = 12.dp)
            )
        }
    }
}

private fun LazyListScope.recommendedRegionsSection(
    uiState: OfflineMapsUiState,
    installedByFileName: Map<String, InstalledOfflineMap>,
    currentLocale: Locale,
    onDownloadRegion: (OfflineMapRegion) -> Unit,
    onCancelDownload: (String) -> Unit
) {
    if (uiState.recommendedRegions.isEmpty() || uiState.searchQuery.isNotBlank() || uiState.selectedContinent != null) {
        return
    }
    item(key = "recommended_header") {
        Column(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.padding(top = 12.dp)
        ) {
            SectionHeader(title = stringResource(R.string.offline_maps_recommended_section_title))
            if (uiState.recommendationSource == OfflineMapRecommendationSource.LOCALE) {
                Text(
                    text = stringResource(R.string.offline_maps_recommended_by_locale_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("offline_maps_recommended_locale_hint")
                )
            }
        }
    }
    items(items = uiState.recommendedRegions, key = { "recommended_${it.id}" }) { region ->
        val isInstalled = region.fileName.lowercase(Locale.ROOT) in installedByFileName
        val localizedCountry = OfflineMapCatalog.localizedCountryName(
            region.country,
            region.countryIsoCode,
            currentLocale
        )
        CatalogRegionCard(
            region = region,
            titleText = region.displayName,
            subtitleLead = localizedCountry,
            isInstalled = isInstalled,
            downloadState = uiState.downloadsByRegionId[region.id],
            onDownload = { onDownloadRegion(region) },
            onCancel = { onCancelDownload(region.id) },
            tagPrefix = "recommended",
            modifier = Modifier.padding(top = 12.dp)
        )
    }
}

private fun LazyListScope.catalogHeaderAndFilters(
    uiState: OfflineMapsUiState,
    groupCount: Int,
    onRefreshCatalog: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSelectContinent: (OfflineMapContinent?) -> Unit
) {
    item(key = "catalog_header") {
        Column(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.padding(top = 12.dp)
        ) {
            CatalogSectionHeader(
                title = stringResource(R.string.offline_maps_catalog_section_title),
                count = groupCount,
                isRefreshing = uiState.isRefreshingCatalog,
                onRefresh = onRefreshCatalog
            )
            Text(
                text = stringResource(R.string.offline_maps_catalog_attribution),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("offline_maps_catalog_attribution")
            )
            Text(
                text = stringResource(R.string.offline_dem_attribution),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("offline_dem_attribution")
            )
        }
    }
    item(key = "catalog_search_and_chips") {
        CatalogSearchAndContinentFilters(
            searchQuery = uiState.searchQuery,
            selectedContinent = uiState.selectedContinent,
            onSearchQueryChange = onSearchQueryChange,
            onSelectContinent = onSelectContinent
        )
    }
}

private fun LazyListScope.catalogCountryGroupsSection(
    uiState: OfflineMapsUiState,
    effectiveCountryGroups: List<OfflineMapCountryGroup>,
    installedByFileName: Map<String, InstalledOfflineMap>,
    callbacks: CatalogListCallbacks
) {
    if (effectiveCountryGroups.isEmpty()) {
        item(key = "catalog_empty") {
            Text(
                text = stringResource(R.string.offline_maps_catalog_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp, bottom = 8.dp)
            )
        }
        return
    }
    for (group in effectiveCountryGroups) {
        if (!group.isCollapsibleGroup && group.regions.size == 1) {
            singleRegionCountryRow(group, group.regions.first(), uiState, installedByFileName, callbacks)
        } else {
            collapsibleCountryGroupItems(group, uiState, installedByFileName, callbacks)
        }
    }
}

private fun LazyListScope.singleRegionCountryRow(
    group: OfflineMapCountryGroup,
    region: OfflineMapRegion,
    uiState: OfflineMapsUiState,
    installedByFileName: Map<String, InstalledOfflineMap>,
    callbacks: CatalogListCallbacks
) {
    item(key = "catalog_${region.id}") {
        val isInstalled = region.fileName.lowercase(Locale.ROOT) in installedByFileName
        CatalogRegionCard(
            region = region,
            titleText = if (region.isFullCountryPack) group.displayCountry else region.displayName,
            subtitleLead = continentLabel(group.continent),
            isInstalled = isInstalled,
            isPrioritizedForUser = group.isPrioritizedForUser,
            downloadState = uiState.downloadsByRegionId[region.id],
            onDownload = { callbacks.onDownloadRegion(region) },
            onCancel = { callbacks.onCancelDownload(region.id) },
            tagPrefix = "catalog",
            modifier = Modifier.padding(top = 12.dp)
        )
    }
}

private fun LazyListScope.collapsibleCountryGroupItems(
    group: OfflineMapCountryGroup,
    uiState: OfflineMapsUiState,
    installedByFileName: Map<String, InstalledOfflineMap>,
    callbacks: CatalogListCallbacks
) {
    val isExpanded = isCountryGroupExpanded(
        group = group,
        expandedCountryKeys = uiState.expandedCountryKeys,
        collapsedCountryKeys = uiState.collapsedCountryKeys,
        searchQuery = uiState.searchQuery,
        downloadsByRegionId = uiState.downloadsByRegionId
    )
    val isLoadingCountry = group.countryKey in uiState.loadingCountryKeys
    val installedCount = group.regions.count { it.fileName.lowercase(Locale.ROOT) in installedByFileName }

    item(key = "country_header_${group.countryKey}") {
        CountryGroupHeaderCard(
            group = group,
            isExpanded = isExpanded,
            isLoading = isLoadingCountry,
            installedCount = installedCount,
            onToggle = { callbacks.onToggleCountryExpanded(group.countryKey) },
            modifier = Modifier.padding(top = 12.dp)
        )
    }
    if (isExpanded) {
        expandedCountryGroupChildren(group, isLoadingCountry, uiState, installedByFileName, callbacks)
    }
}

private fun LazyListScope.expandedCountryGroupChildren(
    group: OfflineMapCountryGroup,
    isLoadingCountry: Boolean,
    uiState: OfflineMapsUiState,
    installedByFileName: Map<String, InstalledOfflineMap>,
    callbacks: CatalogListCallbacks
) {
    when {
        group.regions.isEmpty() && isLoadingCountry -> countryLoadingRow(
            itemKey = "country_loading_${group.countryKey}",
            countryKey = group.countryKey,
            isFirst = true
        )
        group.regions.isEmpty() -> countryOfflineEmptyRow(group.countryKey, callbacks.onRetryLoadCountry)
        else -> {
            itemsIndexed(items = group.regions, key = { _, region -> "catalog_${region.id}" }) { index, region ->
                val isInstalled = region.fileName.lowercase(Locale.ROOT) in installedByFileName
                val subTitle = if (region.isFullCountryPack) {
                    stringResource(R.string.offline_maps_full_country_label)
                } else {
                    region.subRegionDisplayName()
                }
                ExpandedCountryChildRowContainer(
                    isFirst = index == 0,
                    isLast = !isLoadingCountry && index == group.regions.lastIndex
                ) {
                    CatalogSubRegionRow(
                        region = region,
                        titleText = subTitle,
                        subtitleLead = group.displayCountry,
                        isInstalled = isInstalled,
                        downloadState = uiState.downloadsByRegionId[region.id],
                        onDownload = { callbacks.onDownloadRegion(region) },
                        onCancel = { callbacks.onCancelDownload(region.id) },
                        tagPrefix = "catalog"
                    )
                }
            }
            if (isLoadingCountry) {
                countryLoadingRow(
                    itemKey = "country_loading_more_${group.countryKey}",
                    countryKey = group.countryKey,
                    isFirst = false
                )
            }
        }
    }
}

@Composable
private fun DeleteOfflineMapDialog(
    pendingDelete: InstalledOfflineMap,
    onConfirmDelete: () -> Unit,
    onDismissDelete: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismissDelete,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        title = { Text(text = stringResource(R.string.offline_maps_delete_dialog_title)) },
        text = {
            Text(
                text = stringResource(
                    R.string.offline_maps_delete_dialog_message,
                    pendingDelete.displayName,
                    formatByteSize(pendingDelete.fileSizeBytes)
                )
            )
        },
        confirmButton = {
            AppDialogActions.DestructiveConfirmButton(
                onClick = onConfirmDelete,
                modifier = Modifier.testTag("offline_maps_confirm_delete"),
                text = stringResource(R.string.offline_maps_action_delete)
            )
        },
        dismissButton = {
            TextButton(onClick = onDismissDelete) {
                Text(
                    text = stringResource(R.string.offline_maps_action_cancel),
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    )
}
