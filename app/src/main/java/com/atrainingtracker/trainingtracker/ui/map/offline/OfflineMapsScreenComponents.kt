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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import java.text.DateFormat
import java.util.Date
import java.util.Locale

private const val BYTES_PER_KIB = 1024.0
private const val PREVIEW_MONACO_SIZE_BYTES = 354_495L
private const val PREVIEW_BAYERN_SIZE_BYTES = 648_000_000L
private const val PREVIEW_TOTAL_INSTALLED_BYTES = 648_354_495L
private const val PREVIEW_AVAILABLE_BYTES = 12_800_000_000L
private const val PREVIEW_MAP_DATE_MS = 1_764_028_800_000L
private const val PREVIEW_MONACO_MIN_LAT = 43.72
private const val PREVIEW_MONACO_MIN_LON = 7.40
private const val PREVIEW_MONACO_MAX_LAT = 43.76
private const val PREVIEW_MONACO_MAX_LON = 7.45
private const val PREVIEW_BAYERN_MIN_LAT = 47.27
private const val PREVIEW_BAYERN_MIN_LON = 8.97
private const val PREVIEW_BAYERN_MAX_LAT = 50.56
private const val PREVIEW_BAYERN_MAX_LON = 13.84
private const val PREVIEW_MUNICH_LAT = 48.137
private const val PREVIEW_MUNICH_LON = 11.576
private const val PREVIEW_AUSTRIA_DOWNLOADED_BYTES = 212_000_000L
private const val PREVIEW_AUSTRIA_TOTAL_BYTES = 530_000_000L
private const val PREVIEW_AUSTRIA_PROGRESS = 0.40f

@Composable
internal fun InstalledMapsEmptyPlaceholder() {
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

@Composable
internal fun CatalogSearchAndContinentFilters(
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
                        Text(
                            text = stringResource(R.string.offline_maps_continent_all),
                            maxLines = 1,
                            softWrap = false
                        )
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

internal fun LazyListScope.countryLoadingRow(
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

internal fun LazyListScope.countryOfflineEmptyRow(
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
internal fun StorageAndControlsCard(
    uiState: OfflineMapsUiState,
    onSelectBaseSource: (MapBaseSource) -> Unit,
    onToggleWifiOnly: (Boolean) -> Unit,
    onSelectRenderTheme: (OfflineMapRenderTheme) -> Unit,
    onSelectBSportRenderTheme: (BSportType, OfflineMapRenderTheme?) -> Unit,
    onSelectSportTypeRenderTheme: (Long, OfflineMapRenderTheme?) -> Unit,
    onToggleHillshading: (Boolean) -> Unit,
    onRetryDemDownload: () -> Unit,
    onCancelDemDownload: () -> Unit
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
                totalDemBytes = uiState.totalDemBytes,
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
            OfflineMapSportStylesSection(
                globalTheme = uiState.renderTheme,
                bSportThemes = uiState.bSportRenderThemes,
                sportStyleEntries = uiState.sportStyleEntries,
                onSelectGlobalTheme = onSelectRenderTheme,
                onSelectBSportTheme = onSelectBSportRenderTheme,
                onSelectSportTheme = onSelectSportTypeRenderTheme
            )
            HorizontalDivider()
            OfflineDemHillshadingControls(
                hillshadingEnabled = uiState.hillshadingEnabled,
                hasDemTiles = uiState.installedDemTiles.isNotEmpty(),
                hasInstalledMaps = uiState.installedMaps.isNotEmpty(),
                missingDemTileCount = uiState.missingDemTileCount,
                demDownloadState = uiState.demDownloadState,
                onToggleHillshading = onToggleHillshading,
                onRetryDemDownload = onRetryDemDownload,
                onCancelDemDownload = onCancelDemDownload
            )
        }
    }
}

@Composable
private fun StorageSummaryHeader(
    totalInstalledBytes: Long,
    totalDemBytes: Long,
    availableStorageBytes: Long
) {
    val combinedUsedBytes = totalInstalledBytes.coerceAtLeast(0L) + totalDemBytes.coerceAtLeast(0L)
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
            val usedStr = formatByteSize(combinedUsedBytes)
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
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("offline_maps_storage_summary")
            )
            if (totalDemBytes > 0L) {
                Text(
                    text = stringResource(
                        R.string.offline_maps_storage_breakdown_format,
                        formatByteSize(totalInstalledBytes),
                        formatByteSize(totalDemBytes)
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("offline_maps_storage_breakdown")
                )
            }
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
internal fun InstalledMapCard(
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
            InstalledMapCardHeaderRow(
                map = map,
                hasCatalogRegion = catalogRegion != null,
                isActiveDownload = isActiveDownload,
                onUpdate = onUpdate,
                onRequestDelete = onRequestDelete
            )
            if (isActiveDownload) {
                DownloadProgressRow(
                    state = downloadState,
                    onCancel = onCancelDownload
                )
            }
        }
    }
}

@Composable
private fun InstalledMapCardHeaderRow(
    map: InstalledOfflineMap,
    hasCatalogRegion: Boolean,
    isActiveDownload: Boolean,
    onUpdate: () -> Unit,
    onRequestDelete: () -> Unit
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
            Text(
                text = stringResource(
                    R.string.offline_maps_installed_meta_format,
                    formatByteSize(map.fileSizeBytes),
                    formatMapDate(map.creationDateMs)
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (hasCatalogRegion && !isActiveDownload) {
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
}

internal fun formatByteSize(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    val kb = BYTES_PER_KIB
    val mb = kb * BYTES_PER_KIB
    val gb = mb * BYTES_PER_KIB
    return when {
        safe >= gb -> String.format(Locale.getDefault(), "%.1f GB", safe / gb)
        safe >= mb -> String.format(Locale.getDefault(), "%.1f MB", safe / mb)
        safe >= kb -> String.format(Locale.getDefault(), "%.0f KB", safe / kb)
        else -> "$safe B"
    }
}

private fun formatMapDate(epochMs: Long): String = if (epochMs <= 0L) {
    "—"
} else {
    runCatching {
        DateFormat.getDateInstance(DateFormat.MEDIUM, Locale.getDefault()).format(Date(epochMs))
    }.getOrDefault("—")
}

private fun previewInstalledMaps(): List<InstalledOfflineMap> = listOf(
    InstalledOfflineMap(
        fileName = "monaco.map",
        absolutePath = "/files/maps/monaco.map",
        displayName = "Monaco",
        catalogRegionId = "eu_monaco",
        fileSizeBytes = PREVIEW_MONACO_SIZE_BYTES,
        creationDateMs = PREVIEW_MAP_DATE_MS,
        boundingBox = OfflineMapBounds(
            PREVIEW_MONACO_MIN_LAT,
            PREVIEW_MONACO_MIN_LON,
            PREVIEW_MONACO_MAX_LAT,
            PREVIEW_MONACO_MAX_LON
        )
    ),
    InstalledOfflineMap(
        fileName = "bayern.map",
        absolutePath = "/files/maps/bayern.map",
        displayName = "Bayern",
        catalogRegionId = "de_bayern",
        fileSizeBytes = PREVIEW_BAYERN_SIZE_BYTES,
        creationDateMs = PREVIEW_MAP_DATE_MS,
        boundingBox = OfflineMapBounds(
            PREVIEW_BAYERN_MIN_LAT,
            PREVIEW_BAYERN_MIN_LON,
            PREVIEW_BAYERN_MAX_LAT,
            PREVIEW_BAYERN_MAX_LON
        )
    )
)

private fun previewUiState(): OfflineMapsUiState {
    val groups = OfflineMapCatalog.groupRegionsByCountry(
        catalogRegions = OfflineMapCatalog.ALL_REGIONS,
        prioritizedCountryIso = "DE"
    )
    return OfflineMapsUiState(
        installedMaps = previewInstalledMaps(),
        totalInstalledBytes = PREVIEW_TOTAL_INSTALLED_BYTES,
        availableStorageBytes = PREVIEW_AVAILABLE_BYTES,
        recommendedRegions = OfflineMapCatalog.recommendRegionsForLocation(PREVIEW_MUNICH_LAT, PREVIEW_MUNICH_LON),
        recommendationSource = OfflineMapRecommendationSource.LOCATION,
        prioritizedCountryIso = "DE",
        filteredCatalogRegions = OfflineMapCatalog.ALL_REGIONS,
        catalogCountryGroups = groups,
        expandedCountryKeys = setOf("iso_DE"),
        downloadsByRegionId = mapOf(
            "eu_austria" to OfflineMapDownloadState(
                regionId = "eu_austria",
                status = OfflineMapDownloadStatus.RUNNING,
                bytesDownloaded = PREVIEW_AUSTRIA_DOWNLOADED_BYTES,
                totalBytes = PREVIEW_AUSTRIA_TOTAL_BYTES,
                progressFraction = PREVIEW_AUSTRIA_PROGRESS
            ),
            "de_baden_wuerttemberg" to OfflineMapDownloadState(
                regionId = "de_baden_wuerttemberg",
                status = OfflineMapDownloadStatus.ENQUEUED,
                isQueuedBehindActive = true
            )
        ),
        wifiOnlyDownloads = true,
        baseSource = MapBaseSource.OFFLINE_OSM,
        sportStyleEntries = previewSportStyleEntries()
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
