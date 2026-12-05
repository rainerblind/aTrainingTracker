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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircleOutline
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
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
import com.atrainingtracker.trainingtracker.elevation.HgtDemReader
import com.atrainingtracker.trainingtracker.elevation.InstalledDemTile
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

internal const val DEM_INLINE_TILE_LIMIT: Int = 5
private const val DEM_DIVIDER_ALPHA: Float = 0.4f

internal data class OfflineDemCallbacks(
    val onImportDemClick: () -> Unit,
    val onToggleTilesExpanded: () -> Unit,
    val onRequestDeleteTile: (InstalledDemTile) -> Unit,
    val onRequestDeleteAll: () -> Unit,
    val onToggleHillshading: (Boolean) -> Unit = {},
    val onDownloadDemClick: () -> Unit = {},
    val onCancelDemDownloadClick: () -> Unit = {}
)

/**
 * Virtualized LazyColumn section managing local `.hgt` DEM tiles, 1-tap online Skadi SRTM1
 * downloads, and the 3D hillshading toggle (`REQ-MAP-080.5`, `REQ-MAP-081.4`, `REQ-MAP-081.6`,
 * `ATT-10046`, `ATT-10047`).
 */
internal fun LazyListScope.offlineDemSection(uiState: OfflineMapsUiState, callbacks: OfflineDemCallbacks) {
    val tiles = uiState.installedDemTiles
    val busy = uiState.isImportingDem || uiState.demDownloadState.isActive
    item(key = "dem_header") {
        SectionHeader(stringResource(R.string.offline_dem_section_title), tiles.size, Modifier.padding(top = 12.dp))
    }
    item(key = "dem_summary_card") {
        OfflineDemSummaryCard(
            tiles = tiles,
            totalDemBytes = uiState.totalDemBytes,
            isImporting = uiState.isImportingDem,
            isExpanded = uiState.isDemTileListExpanded,
            hillshadingEnabled = uiState.hillshadingEnabled,
            hasInstalledMaps = uiState.installedMaps.isNotEmpty(),
            missingDemTileCount = uiState.missingDemTileCount,
            estimatedDemDownloadBytes = uiState.estimatedDemDownloadBytes,
            demDownloadState = uiState.demDownloadState,
            callbacks = callbacks,
            modifier = Modifier.padding(top = 12.dp)
        )
    }
    if (tiles.isNotEmpty() && (tiles.size <= DEM_INLINE_TILE_LIMIT || uiState.isDemTileListExpanded)) {
        items(items = tiles, key = { "dem_tile_${it.fileName}" }) { tile ->
            InstalledDemTileRow(
                tile, !busy, { callbacks.onRequestDeleteTile(tile) }, Modifier.padding(top = 8.dp)
            )
        }
    }
}

@Composable
internal fun OfflineDemSummaryCard(
    tiles: List<InstalledDemTile>,
    totalDemBytes: Long,
    isImporting: Boolean,
    isExpanded: Boolean,
    callbacks: OfflineDemCallbacks,
    modifier: Modifier = Modifier,
    hillshadingEnabled: Boolean = OfflineMapPreferences.DEFAULT_HILLSHADING_ENABLED,
    hasInstalledMaps: Boolean = false,
    missingDemTileCount: Int = 0,
    estimatedDemDownloadBytes: Long = 0L,
    demDownloadState: OfflineDemDownloadState = OfflineDemDownloadState()
) {
    val busy = isImporting || demDownloadState.isActive
    OutlinedCard(
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.fillMaxWidth().testTag("offline_dem_section_card")
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            DemSummaryHeaderRow(tiles.size, totalDemBytes)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = DEM_DIVIDER_ALPHA))
            DemHillshadingToggleRow(
                hillshadingEnabled = hillshadingEnabled,
                hasDemTiles = tiles.isNotEmpty(),
                isDownloading = demDownloadState.isActive,
                onToggleHillshading = callbacks.onToggleHillshading
            )
            DemOnlineDownloadSection(
                hasInstalledMaps = hasInstalledMaps,
                hasInstalledDem = tiles.isNotEmpty(),
                missingDemTileCount = missingDemTileCount,
                estimatedDownloadBytes = estimatedDemDownloadBytes,
                demDownloadState = demDownloadState,
                isImporting = isImporting,
                onDownloadClick = callbacks.onDownloadDemClick,
                onCancelClick = callbacks.onCancelDemDownloadClick
            )
            if (isImporting) {
                DemImportingStatusRow()
            }
            OutlinedButton(
                onClick = callbacks.onImportDemClick,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().testTag("offline_dem_import_button")
            ) {
                Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.offline_dem_action_import),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (tiles.size > 1) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = DEM_DIVIDER_ALPHA))
                DemSecondaryActionsRow(tiles.size, isExpanded, busy, callbacks)
            }
            Text(
                text = stringResource(R.string.offline_dem_attribution),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("offline_dem_attribution")
            )
        }
    }
}

@Composable
private fun DemImportingStatusRow() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.testTag("offline_dem_importing_row")
    ) {
        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
        Text(
            text = stringResource(R.string.offline_dem_importing_status),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun DemOnlineDownloadSection(
    hasInstalledMaps: Boolean,
    hasInstalledDem: Boolean,
    missingDemTileCount: Int,
    estimatedDownloadBytes: Long,
    demDownloadState: OfflineDemDownloadState,
    isImporting: Boolean,
    onDownloadClick: () -> Unit,
    onCancelClick: () -> Unit
) {
    when {
        demDownloadState.isActive -> DemActiveDownloadProgress(demDownloadState, onCancelClick)
        hasInstalledMaps && missingDemTileCount > 0 -> DemMissingTilesAction(
            missingDemTileCount = missingDemTileCount,
            estimatedDownloadBytes = estimatedDownloadBytes,
            failedErrorCode = if (demDownloadState.status == OfflineDemDownloadStatus.FAILED) {
                demDownloadState.errorCode ?: OfflineDemDownloadWorker.ERR_IO_ERROR
            } else {
                null
            },
            enabled = !isImporting,
            onDownloadClick = onDownloadClick
        )
        hasInstalledMaps && hasInstalledDem -> DemCompleteStatusRow()
        !hasInstalledMaps -> Text(
            text = stringResource(R.string.offline_dem_install_map_first_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("offline_dem_no_maps_hint")
        )
    }
}

@Composable
private fun DemActiveDownloadProgress(
    demDownloadState: OfflineDemDownloadState,
    onCancelClick: () -> Unit
) {
    val statusText = if (demDownloadState.status == OfflineDemDownloadStatus.RUNNING &&
        demDownloadState.totalTiles > 0
    ) {
        stringResource(
            R.string.offline_dem_downloading_progress_format,
            demDownloadState.completedTiles.coerceAtMost(demDownloadState.totalTiles),
            demDownloadState.totalTiles
        )
    } else {
        stringResource(R.string.offline_maps_status_queued)
    }
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().testTag("offline_dem_download_progress_container")
    ) {
        Text(
            text = statusText,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.testTag("offline_dem_download_status")
        )
        if (demDownloadState.status == OfflineDemDownloadStatus.RUNNING && demDownloadState.totalTiles > 0) {
            LinearProgressIndicator(
                progress = { demDownloadState.progressFraction },
                modifier = Modifier.fillMaxWidth().testTag("offline_dem_download_progress_bar")
            )
        } else {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().testTag("offline_dem_download_progress_bar")
            )
        }
        OutlinedButton(
            onClick = onCancelClick,
            modifier = Modifier.fillMaxWidth().testTag("offline_dem_cancel_download_button")
        ) {
            Text(
                text = stringResource(R.string.offline_maps_action_cancel),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun DemMissingTilesAction(
    missingDemTileCount: Int,
    estimatedDownloadBytes: Long,
    failedErrorCode: String?,
    enabled: Boolean,
    onDownloadClick: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        if (failedErrorCode != null) {
            val errorRes = if (failedErrorCode == OfflineDemDownloadWorker.ERR_INSUFFICIENT_SPACE) {
                R.string.offline_maps_status_failed_space
            } else {
                R.string.offline_dem_status_failed
            }
            Text(
                text = stringResource(errorRes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("offline_dem_download_error")
            )
        }
        val sizeStr = formatByteSize(estimatedDownloadBytes)
        val missingInfo = if (missingDemTileCount == 1) {
            stringResource(R.string.offline_dem_missing_single_format, sizeStr)
        } else {
            stringResource(R.string.offline_dem_missing_plural_format, missingDemTileCount, sizeStr)
        }
        Text(
            text = missingInfo,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("offline_dem_missing_info")
        )
        Button(
            onClick = onDownloadClick,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().testTag("offline_dem_download_button")
        ) {
            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.offline_dem_action_download),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun DemCompleteStatusRow() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().testTag("offline_dem_complete_status")
    ) {
        Icon(
            imageVector = Icons.Default.CheckCircleOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = stringResource(R.string.offline_dem_complete_for_maps),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun DemSummaryHeaderRow(tileCount: Int, totalDemBytes: Long) {
    val summaryText = when (tileCount) {
        0 -> stringResource(R.string.offline_dem_empty_hint)
        1 -> stringResource(R.string.offline_dem_summary_single_format, formatByteSize(totalDemBytes))
        else -> stringResource(R.string.offline_dem_summary_format, tileCount, formatByteSize(totalDemBytes))
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(Icons.Default.Terrain, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        val textColor = if (tileCount == 0) {
            MaterialTheme.colorScheme.onSurfaceVariant
        } else {
            MaterialTheme.colorScheme.onSurface
        }
        Text(
            text = summaryText,
            style = if (tileCount == 0) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
            color = textColor,
            modifier = Modifier.weight(1f).testTag("offline_dem_summary_text")
        )
    }
}

@Composable
private fun DemHillshadingToggleRow(
    hillshadingEnabled: Boolean,
    hasDemTiles: Boolean,
    isDownloading: Boolean,
    onToggleHillshading: (Boolean) -> Unit
) {
    val subtitleRes = when {
        isDownloading -> R.string.offline_dem_notification_downloading_title
        !hasDemTiles -> R.string.offline_map_hillshading_summary_no_dem
        hillshadingEnabled -> R.string.offline_map_hillshading_summary_active
        else -> R.string.offline_map_hillshading_summary_disabled
    }
    Row(
        modifier = Modifier.fillMaxWidth().testTag("offline_dem_hillshading_row"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.offline_map_hillshading_title),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = stringResource(subtitleRes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("offline_dem_hillshading_subtitle")
            )
        }
        Switch(
            checked = hillshadingEnabled,
            onCheckedChange = onToggleHillshading,
            modifier = Modifier.testTag("offline_dem_hillshading_switch")
        )
    }
}

@Composable
private fun DemSecondaryActionsRow(
    tileCount: Int,
    isExpanded: Boolean,
    busy: Boolean,
    callbacks: OfflineDemCallbacks
) {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        if (tileCount > DEM_INLINE_TILE_LIMIT) {
            TextButton(callbacks.onToggleTilesExpanded, Modifier.testTag("offline_dem_toggle_tiles")) {
                val label = if (isExpanded) {
                    stringResource(R.string.offline_dem_hide_tiles)
                } else {
                    stringResource(R.string.offline_dem_show_tiles_format, tileCount)
                }
                Text(label, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(4.dp))
                Icon(
                    if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
            }
        } else {
            Spacer(Modifier.width(1.dp))
        }
        TextButton(
            onClick = callbacks.onRequestDeleteAll,
            enabled = !busy,
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            modifier = Modifier.testTag("offline_dem_delete_all_button")
        ) {
            Text(
                stringResource(R.string.offline_dem_action_delete_all),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun InstalledDemTileRow(
    tile: InstalledDemTile,
    enabled: Boolean,
    onRequestDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        tonalElevation = 1.dp,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.fillMaxWidth().testTag("installed_dem_${tile.fileName}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    tile.fileName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val res = if (tile.resolution == HgtDemReader.HgtResolution.SRTM1) "SRTM1 (1″)" else "SRTM3 (3″)"
                val sz = formatByteSize(tile.fileSizeBytes)
                Text(
                    stringResource(R.string.offline_dem_tile_meta_format, res, sz),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onRequestDelete, Modifier.testTag("delete_dem_${tile.fileName}"), enabled = enabled) {
                Icon(
                    Icons.Default.DeleteOutline,
                    contentDescription = stringResource(R.string.offline_maps_action_delete),
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
internal fun DeleteDemTileDialog(pendingTile: InstalledDemTile, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val title = stringResource(R.string.offline_dem_delete_dialog_title)
    val sz = formatByteSize(pendingTile.fileSizeBytes)
    val msg = stringResource(R.string.offline_dem_delete_dialog_message, pendingTile.fileName, sz)
    DemDeleteDialog(title, msg, "offline_dem_confirm_delete", onConfirm, onDismiss)
}

@Composable
internal fun DeleteAllDemDialog(tileCount: Int, totalDemBytes: Long, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val title = stringResource(R.string.offline_dem_delete_all_dialog_title)
    val msg = stringResource(R.string.offline_dem_delete_all_dialog_message, tileCount, formatByteSize(totalDemBytes))
    DemDeleteDialog(title, msg, "offline_dem_confirm_delete_all", onConfirm, onDismiss)
}

@Composable
private fun DemDeleteDialog(title: String, msg: String, tag: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        title = { Text(title) },
        text = { Text(msg) },
        confirmButton = {
            AppDialogActions.DestructiveConfirmButton(
                onConfirm, Modifier.testTag(tag), stringResource(R.string.offline_maps_action_delete)
            )
        },
        dismissButton = {
            TextButton(onDismiss) {
                Text(stringResource(R.string.offline_maps_action_cancel), maxLines = 1, softWrap = false)
            }
        }
    )
}

@Preview(name = "OfflineDem States", showBackground = true)
@Composable
private fun OfflineDemStatesPreview() {
    val s1 = HgtDemReader.SRTM1_FILE_SIZE_BYTES
    val s3 = HgtDemReader.SRTM3_FILE_SIZE_BYTES
    val t1 = InstalledDemTile("N47E011.hgt", "/dem/N47E011.hgt", s1, HgtDemReader.HgtResolution.SRTM1, 0L)
    val t2 = InstalledDemTile("N48E009.hgt", "/dem/N48E009.hgt", s3, HgtDemReader.HgtResolution.SRTM3, 0L)
    val cb = OfflineDemCallbacks({}, {}, {}, {})
    ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OfflineDemSummaryCard(
                tiles = emptyList(),
                totalDemBytes = 0L,
                isImporting = false,
                isExpanded = false,
                hasInstalledMaps = true,
                missingDemTileCount = 12,
                estimatedDemDownloadBytes = 84L * 1024L * 1024L,
                callbacks = cb
            )
            OfflineDemSummaryCard(
                tiles = listOf(t1, t2),
                totalDemBytes = s1 + s3,
                isImporting = false,
                isExpanded = false,
                hasInstalledMaps = true,
                demDownloadState = OfflineDemDownloadState(
                    status = OfflineDemDownloadStatus.RUNNING,
                    completedTiles = 3,
                    totalTiles = 12
                ),
                callbacks = cb
            )
        }
    }
}
