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

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.elevation.InstalledDemTile
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import java.text.DateFormat
import java.util.Date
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
 * Reachable as a top-level Settings destination in [com.atrainingtracker.trainingtracker.ui.navigation.AppNavigationDrawer]
 * (rendering the Hamburger Menu icon via [onOpenDrawer]) and contextually from Map Layers & pre-ride
 * route coverage prompts (rendering the Back arrow via [onNavigateBack] when [onOpenDrawer] is `null`).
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
    val demImportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) viewModel.importDemUris(uris)
    }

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
        onToggleHillshading = viewModel::setHillshadingEnabled,
        onDownloadDemClick = viewModel::downloadMissingDemTiles,
        onCancelDemDownloadClick = viewModel::cancelDemDownload,
        onImportDemClick = { demImportLauncher.launch(arrayOf("*/*")) },
        onToggleDemTilesExpanded = viewModel::toggleDemTileListExpanded,
        onRequestDeleteDemTile = viewModel::requestDeleteDemTile,
        onConfirmDeleteDemTile = viewModel::confirmDeleteDemTile,
        onDismissDeleteDemTile = viewModel::dismissDeleteDemTileDialog,
        onRequestDeleteAllDem = viewModel::requestDeleteAllDemTiles,
        onConfirmDeleteAllDem = viewModel::confirmDeleteAllDemTiles,
        onDismissDeleteAllDem = viewModel::dismissDeleteAllDemDialog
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
    is OfflineMapsFeedback.DemImportSucceeded -> when {
        feedback.skippedCount > 0 -> resources.getString(
            R.string.offline_dem_feedback_import_partial,
            feedback.importedCount,
            feedback.skippedCount
        )
        feedback.importedCount == 1 ->
            resources.getString(R.string.offline_dem_feedback_import_success_single)
        else ->
            resources.getString(R.string.offline_dem_feedback_import_success_plural, feedback.importedCount)
    }
    OfflineMapsFeedback.DemImportInvalid ->
        resources.getString(R.string.offline_dem_feedback_import_invalid)
    OfflineMapsFeedback.DemImportInsufficientSpace ->
        resources.getString(R.string.offline_dem_feedback_import_no_space)
    is OfflineMapsFeedback.DemDeleteSucceeded ->
        resources.getString(R.string.offline_maps_feedback_delete_success, feedback.tileName)
    is OfflineMapsFeedback.DemDeleteAllSucceeded ->
        resources.getString(R.string.offline_dem_feedback_delete_all_success, feedback.deletedCount)
    OfflineMapsFeedback.DemDeleteFailed ->
        resources.getString(R.string.offline_maps_feedback_delete_failed)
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
    onToggleHillshading: (Boolean) -> Unit = {},
    onDownloadDemClick: () -> Unit = {},
    onCancelDemDownloadClick: () -> Unit = {},
    onImportDemClick: () -> Unit = {},
    onToggleDemTilesExpanded: () -> Unit = {},
    onRequestDeleteDemTile: (InstalledDemTile) -> Unit = {},
    onConfirmDeleteDemTile: () -> Unit = {},
    onDismissDeleteDemTile: () -> Unit = {},
    onRequestDeleteAllDem: () -> Unit = {},
    onConfirmDeleteAllDem: () -> Unit = {},
    onDismissDeleteAllDem: () -> Unit = {}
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
    val demCallbacks = remember(
        onImportDemClick, onToggleDemTilesExpanded, onRequestDeleteDemTile,
        onRequestDeleteAllDem, onToggleHillshading, onDownloadDemClick, onCancelDemDownloadClick
    ) {
        OfflineDemCallbacks(
            onImportDemClick, onToggleDemTilesExpanded, onRequestDeleteDemTile,
            onRequestDeleteAllDem, onToggleHillshading, onDownloadDemClick, onCancelDemDownloadClick
        )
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
                start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp + navBarBottomPadding
            ),
            verticalArrangement = Arrangement.Top
        ) {
            item(key = "storage_and_controls") {
                StorageAndControlsCard(
                    uiState = uiState,
                    onSelectBaseSource = onSelectBaseSource,
                    onToggleWifiOnly = onToggleWifiOnly,
                    onSelectRenderTheme = onSelectRenderTheme
                )
            }
            installedMapsSection(uiState, onDownloadRegion, onCancelDownload, onRequestDelete)
            offlineDemSection(uiState, demCallbacks)
            recommendedRegionsSection(uiState, installedByFileName, currentLocale, onDownloadRegion, onCancelDownload)
            catalogHeaderAndFilters(
                uiState, effectiveCountryGroups.size, onRefreshCatalog, onSearchQueryChange, onSelectContinent
            )
            catalogCountryGroupsSection(uiState, effectiveCountryGroups, installedByFileName, catalogCallbacks)
        }
    }

    OfflineMapsConfirmationDialogs(
        uiState, onConfirmDelete, onDismissDelete, onConfirmDeleteDemTile,
        onDismissDeleteDemTile, onConfirmDeleteAllDem, onDismissDeleteAllDem
    )
}

@Composable
private fun OfflineMapsConfirmationDialogs(
    uiState: OfflineMapsUiState,
    onConfirmDelete: () -> Unit,
    onDismissDelete: () -> Unit,
    onConfirmDeleteDemTile: () -> Unit,
    onDismissDeleteDemTile: () -> Unit,
    onConfirmDeleteAllDem: () -> Unit,
    onDismissDeleteAllDem: () -> Unit
) {
    uiState.pendingDeleteMap?.let { DeleteOfflineMapDialog(it, onConfirmDelete, onDismissDelete) }
    uiState.pendingDeleteDemTile?.let { DeleteDemTileDialog(it, onConfirmDeleteDemTile, onDismissDeleteDemTile) }
    if (uiState.pendingDeleteAllDem) {
        DeleteAllDemDialog(
            tileCount = uiState.installedDemTiles.size,
            totalDemBytes = uiState.totalDemBytes,
            onConfirm = onConfirmDeleteAllDem,
            onDismiss = onDismissDeleteAllDem
        )
    }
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

@Composable
private fun InstalledMapsEmptyPlaceholder() {
    Surface(
        tonalElevation = 1.dp,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .testTag("offline_maps_installed_empty")
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Map,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = stringResource(R.string.offline_maps_installed_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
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

@Composable
private fun CatalogSearchAndContinentFilters(
    searchQuery: String,
    selectedContinent: OfflineMapContinent?,
    onSearchQueryChange: (String) -> Unit,
    onSelectContinent: (OfflineMapContinent?) -> Unit
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(top = 12.dp)
    ) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchQueryChange,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("offline_maps_search_input"),
            singleLine = true,
            placeholder = {
                Text(
                    text = stringResource(R.string.offline_maps_search_placeholder),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            leadingIcon = { Icon(imageVector = Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchQueryChange("") }) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.offline_maps_search_clear)
                        )
                    }
                }
            }
        )

        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            item(key = "chip_all") {
                FilterChip(
                    selected = selectedContinent == null,
                    onClick = { onSelectContinent(null) },
                    label = {
                        Text(text = stringResource(R.string.offline_maps_continent_all), maxLines = 1, softWrap = false)
                    }
                )
            }
            items(items = OfflineMapContinent.entries, key = { "chip_${it.name}" }) { continent ->
                FilterChip(
                    selected = selectedContinent == continent,
                    onClick = { onSelectContinent(continent) },
                    label = { Text(text = continentLabel(continent), maxLines = 1, softWrap = false) }
                )
            }
        }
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

private fun LazyListScope.countryLoadingRow(
    itemKey: String,
    countryKey: String,
    isFirst: Boolean
) {
    item(key = itemKey) {
        ExpandedCountryChildRowContainer(
            isFirst = isFirst,
            isLast = true,
            modifier = Modifier.testTag("country_loading_$countryKey")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Text(
                    text = stringResource(R.string.offline_maps_country_loading),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private fun LazyListScope.countryOfflineEmptyRow(
    countryKey: String,
    onRetryLoadCountry: (String) -> Unit
) {
    item(key = "country_offline_empty_$countryKey") {
        ExpandedCountryChildRowContainer(
            isFirst = true,
            isLast = true,
            modifier = Modifier.testTag("country_offline_empty_$countryKey")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.offline_maps_country_offline_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = { onRetryLoadCountry(countryKey) },
                    modifier = Modifier.testTag("country_retry_$countryKey")
                ) {
                    Text(
                        text = stringResource(R.string.offline_maps_action_retry),
                        maxLines = 1,
                        softWrap = false
                    )
                }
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

@Composable
private fun StorageAndControlsCard(
    uiState: OfflineMapsUiState,
    onSelectBaseSource: (MapBaseSource) -> Unit,
    onToggleWifiOnly: (Boolean) -> Unit,
    onSelectRenderTheme: (OfflineMapRenderTheme) -> Unit
) {
    OutlinedCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("offline_maps_storage_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            StorageSummaryHeader(
                totalInstalledBytes = uiState.totalInstalledBytes,
                availableStorageBytes = uiState.availableStorageBytes
            )
            BaseMapSourceSelector(
                baseSource = uiState.baseSource,
                onSelectBaseSource = onSelectBaseSource
            )
            HorizontalDivider()
            WifiOnlyDownloadRow(
                wifiOnlyDownloads = uiState.wifiOnlyDownloads,
                onToggleWifiOnly = onToggleWifiOnly
            )
            HorizontalDivider()
            OfflineMapThemeSettingsSection(
                selectedTheme = uiState.renderTheme,
                onSelectTheme = onSelectRenderTheme
            )
        }
    }
}

@Composable
private fun StorageSummaryHeader(
    totalInstalledBytes: Long,
    availableStorageBytes: Long
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = Icons.Default.Storage,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.offline_maps_storage_section_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            val usedStr = formatByteSize(totalInstalledBytes)
            val storageSummary = if (availableStorageBytes >= 0L) {
                stringResource(
                    R.string.offline_maps_storage_summary_format,
                    usedStr,
                    formatByteSize(availableStorageBytes)
                )
            } else {
                stringResource(R.string.offline_maps_storage_used_only_format, usedStr)
            }
            Text(
                text = storageSummary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BaseMapSourceSelector(
    baseSource: MapBaseSource,
    onSelectBaseSource: (MapBaseSource) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = stringResource(R.string.offline_maps_base_source_label),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        val sources = listOf(MapBaseSource.GOOGLE, MapBaseSource.OFFLINE_OSM)
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("offline_maps_base_source_selector")
        ) {
            sources.forEachIndexed { index, source ->
                val label = when (source) {
                    MapBaseSource.GOOGLE -> stringResource(R.string.offline_map_source_google)
                    MapBaseSource.OFFLINE_OSM -> stringResource(R.string.offline_map_source_osm)
                }
                SegmentedButton(
                    modifier = Modifier.testTag("offline_map_source_${source.name}"),
                    selected = baseSource == source,
                    onClick = { onSelectBaseSource(source) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = sources.size),
                    icon = {},
                    label = {
                        Text(
                            text = label,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            }
        }
    }
}

@Composable
private fun WifiOnlyDownloadRow(
    wifiOnlyDownloads: Boolean,
    onToggleWifiOnly: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.offline_maps_wifi_only_title),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = stringResource(R.string.offline_maps_wifi_only_summary),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = wifiOnlyDownloads,
            onCheckedChange = onToggleWifiOnly,
            modifier = Modifier.testTag("offline_maps_wifi_only_switch")
        )
    }
}

@Composable
private fun InstalledMapCard(
    map: InstalledOfflineMap,
    catalogRegion: OfflineMapRegion?,
    downloadState: OfflineMapDownloadState?,
    onUpdate: () -> Unit,
    onCancelDownload: () -> Unit,
    onRequestDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isActiveDownload = downloadState?.status == OfflineMapDownloadStatus.ENQUEUED ||
        downloadState?.status == OfflineMapDownloadStatus.RUNNING

    OutlinedCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("installed_map_${map.fileName}")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = map.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val dateLabel = formatMapDate(map.creationDateMs)
                    Text(
                        text = stringResource(
                            R.string.offline_maps_installed_meta_format,
                            formatByteSize(map.fileSizeBytes),
                            dateLabel
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (catalogRegion != null && !isActiveDownload) {
                    IconButton(
                        onClick = onUpdate,
                        modifier = Modifier.testTag("update_map_${map.fileName}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = stringResource(R.string.offline_maps_action_update)
                        )
                    }
                }

                IconButton(
                    onClick = onRequestDelete,
                    enabled = !isActiveDownload,
                    modifier = Modifier.testTag("delete_map_${map.fileName}")
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = stringResource(R.string.offline_maps_action_delete),
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }

            if (isActiveDownload) {
                DownloadProgressRow(
                    state = downloadState,
                    onCancel = onCancelDownload
                )
            }
        }
    }
}

internal fun formatByteSize(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        safe >= gb -> String.format(Locale.getDefault(), "%.1f GB", safe / gb)
        safe >= mb -> String.format(Locale.getDefault(), "%.1f MB", safe / mb)
        safe >= kb -> String.format(Locale.getDefault(), "%.0f KB", safe / kb)
        else -> "$safe B"
    }
}

private fun formatMapDate(epochMs: Long): String {
    if (epochMs <= 0L) return "—"
    return try {
        DateFormat.getDateInstance(DateFormat.MEDIUM, Locale.getDefault()).format(Date(epochMs))
    } catch (_: Throwable) {
        "—"
    }
}

private fun previewUiState(): OfflineMapsUiState {
    val groups = OfflineMapCatalog.groupRegionsByCountry(
        catalogRegions = OfflineMapCatalog.ALL_REGIONS,
        prioritizedCountryIso = "DE"
    )
    return OfflineMapsUiState(
        installedMaps = listOf(
            InstalledOfflineMap(
                fileName = "monaco.map",
                absolutePath = "/files/maps/monaco.map",
                displayName = "Monaco",
                catalogRegionId = "eu_monaco",
                fileSizeBytes = 354_495L,
                creationDateMs = 1764028800000L,
                boundingBox = OfflineMapBounds(43.72, 7.40, 43.76, 7.45)
            ),
            InstalledOfflineMap(
                fileName = "bayern.map",
                absolutePath = "/files/maps/bayern.map",
                displayName = "Bayern",
                catalogRegionId = "de_bayern",
                fileSizeBytes = 648_000_000L,
                creationDateMs = 1764028800000L,
                boundingBox = OfflineMapBounds(47.27, 8.97, 50.56, 13.84)
            )
        ),
        totalInstalledBytes = 648_354_495L,
        availableStorageBytes = 12_800_000_000L,
        recommendedRegions = OfflineMapCatalog.recommendRegionsForLocation(48.137, 11.576),
        recommendationSource = OfflineMapRecommendationSource.LOCATION,
        prioritizedCountryIso = "DE",
        filteredCatalogRegions = OfflineMapCatalog.ALL_REGIONS,
        catalogCountryGroups = groups,
        expandedCountryKeys = setOf("iso_DE"),
        downloadsByRegionId = mapOf(
            "eu_austria" to OfflineMapDownloadState(
                regionId = "eu_austria",
                status = OfflineMapDownloadStatus.RUNNING,
                bytesDownloaded = 212_000_000L,
                totalBytes = 530_000_000L,
                progressFraction = 0.40f
            ),
            "de_baden_wuerttemberg" to OfflineMapDownloadState(
                regionId = "de_baden_wuerttemberg",
                status = OfflineMapDownloadStatus.ENQUEUED,
                isQueuedBehindActive = true
            )
        ),
        wifiOnlyDownloads = true,
        baseSource = MapBaseSource.OFFLINE_OSM
    )
}

@Preview(name = "OfflineMaps Light", showBackground = true)
@Composable
private fun OfflineMapsScreenLightPreview() {
    ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
        OfflineMapsScreenContent(
            uiState = previewUiState(),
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

@Preview(name = "OfflineMaps Dark", showBackground = true)
@Composable
private fun OfflineMapsScreenDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
        OfflineMapsScreenContent(
            uiState = previewUiState(),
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

@Preview(name = "OfflineMaps AMOLED", showBackground = true)
@Composable
private fun OfflineMapsScreenAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true, setWindowColors = false) {
        OfflineMapsScreenContent(
            uiState = previewUiState(),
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
