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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

/**
 * Compact 3D Hillshading toggle & inline background elevation download status embedded inside
 * `StorageAndControlsCard` (`REQ-MAP-080.5`, `REQ-MAP-081.4`, `REQ-MAP-081.6`, `ATT-10166`).
 *
 * `.hgt` elevation tiles are strictly lifecycle-coupled to installed `.map` regions behind the
 * scenes; this control exposes only the 3D Hillshading switch and surfaces a compact inline
 * progress/cancel or retry row strictly while background DEM download is active or failed/cancelled
 * with missing tiles.
 */
@Composable
internal fun OfflineDemHillshadingControls(
    hillshadingEnabled: Boolean,
    hasDemTiles: Boolean,
    hasInstalledMaps: Boolean,
    missingDemTileCount: Int,
    demDownloadState: OfflineDemDownloadState,
    onToggleHillshading: (Boolean) -> Unit,
    onRetryDemDownload: () -> Unit,
    onCancelDemDownload: () -> Unit,
    modifier: Modifier = Modifier
) {
    val showRetryRow = !demDownloadState.isActive &&
        hasInstalledMaps &&
        missingDemTileCount > 0 &&
        (
            demDownloadState.status == OfflineDemDownloadStatus.FAILED ||
                demDownloadState.status == OfflineDemDownloadStatus.CANCELLED
            )

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        DemHillshadingToggleRow(
            hillshadingEnabled = hillshadingEnabled,
            hasDemTiles = hasDemTiles,
            isDownloading = demDownloadState.isActive,
            onToggleHillshading = onToggleHillshading
        )
        if (demDownloadState.isActive) {
            DemInlineActiveProgressRow(
                demDownloadState = demDownloadState,
                onCancelClick = onCancelDemDownload
            )
        } else if (showRetryRow) {
            DemInlineRetryRow(
                status = demDownloadState.status,
                errorCode = demDownloadState.errorCode,
                onRetryClick = onRetryDemDownload
            )
        }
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
        modifier = Modifier
            .fillMaxWidth()
            .testTag("offline_dem_hillshading_row"),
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
private fun DemInlineActiveProgressRow(
    demDownloadState: OfflineDemDownloadState,
    onCancelClick: () -> Unit
) {
    val isDeterminate = demDownloadState.status == OfflineDemDownloadStatus.RUNNING &&
        demDownloadState.totalTiles > 0
    val statusText = if (isDeterminate) {
        stringResource(
            R.string.offline_dem_downloading_progress_format,
            demDownloadState.completedTiles.coerceAtMost(demDownloadState.totalTiles),
            demDownloadState.totalTiles
        )
    } else {
        stringResource(R.string.offline_maps_status_queued)
    }
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth().testTag("offline_dem_download_progress_container")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f).testTag("offline_dem_download_status")
            )
            TextButton(
                onClick = onCancelClick,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.testTag("offline_dem_cancel_download_button")
            ) {
                Text(
                    text = stringResource(R.string.offline_maps_action_cancel),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        DemInlineProgressBar(isDeterminate = isDeterminate, progressFraction = demDownloadState.progressFraction)
    }
}

@Composable
private fun DemInlineProgressBar(isDeterminate: Boolean, progressFraction: Float) {
    val barModifier = Modifier.fillMaxWidth().height(6.dp).testTag("offline_dem_download_progress_bar")
    if (isDeterminate) {
        LinearProgressIndicator(progress = { progressFraction }, drawStopIndicator = {}, modifier = barModifier)
    } else {
        LinearProgressIndicator(modifier = barModifier)
    }
}

@Composable
private fun DemInlineRetryRow(
    status: OfflineDemDownloadStatus,
    errorCode: String?,
    onRetryClick: () -> Unit
) {
    val isCancelled = status == OfflineDemDownloadStatus.CANCELLED
    val messageRes = when {
        isCancelled -> R.string.offline_map_hillshading_no_dem_short
        errorCode == OfflineDemDownloadWorker.ERR_INSUFFICIENT_SPACE -> R.string.offline_maps_status_failed_space
        else -> R.string.offline_dem_status_failed
    }
    val messageColor = if (isCancelled) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        MaterialTheme.colorScheme.error
    }
    val messageTag = if (isCancelled) {
        "offline_dem_download_cancelled"
    } else {
        "offline_dem_download_error"
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("offline_dem_retry_container"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = stringResource(messageRes),
            style = MaterialTheme.typography.bodySmall,
            color = messageColor,
            modifier = Modifier
                .weight(1f)
                .testTag(messageTag)
        )
        TextButton(
            onClick = onRetryClick,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            modifier = Modifier.testTag("offline_dem_retry_button")
        ) {
            Text(
                text = stringResource(R.string.offline_maps_action_retry),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Preview(name = "Hillshading Controls Light", showBackground = true)
@Composable
private fun OfflineDemHillshadingControlsLightPreview() {
    ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
        Surface {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                OfflineDemHillshadingControls(
                    hillshadingEnabled = true,
                    hasDemTiles = true,
                    hasInstalledMaps = true,
                    missingDemTileCount = 0,
                    demDownloadState = OfflineDemDownloadState(),
                    onToggleHillshading = {},
                    onRetryDemDownload = {},
                    onCancelDemDownload = {}
                )
                OfflineDemHillshadingControls(
                    hillshadingEnabled = true,
                    hasDemTiles = false,
                    hasInstalledMaps = true,
                    missingDemTileCount = 12,
                    demDownloadState = OfflineDemDownloadState(
                        status = OfflineDemDownloadStatus.RUNNING,
                        completedTiles = 3,
                        totalTiles = 12
                    ),
                    onToggleHillshading = {},
                    onRetryDemDownload = {},
                    onCancelDemDownload = {}
                )
                OfflineDemHillshadingControls(
                    hillshadingEnabled = true,
                    hasDemTiles = false,
                    hasInstalledMaps = true,
                    missingDemTileCount = 12,
                    demDownloadState = OfflineDemDownloadState(
                        status = OfflineDemDownloadStatus.FAILED,
                        errorCode = OfflineDemDownloadWorker.ERR_IO_ERROR
                    ),
                    onToggleHillshading = {},
                    onRetryDemDownload = {},
                    onCancelDemDownload = {}
                )
            }
        }
    }
}

@Preview(name = "Hillshading Controls Dark AMOLED", showBackground = true)
@Composable
private fun OfflineDemHillshadingControlsAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true, setWindowColors = false) {
        Surface {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                OfflineDemHillshadingControls(
                    hillshadingEnabled = true,
                    hasDemTiles = true,
                    hasInstalledMaps = true,
                    missingDemTileCount = 0,
                    demDownloadState = OfflineDemDownloadState(),
                    onToggleHillshading = {},
                    onRetryDemDownload = {},
                    onCancelDemDownload = {}
                )
                OfflineDemHillshadingControls(
                    hillshadingEnabled = false,
                    hasDemTiles = false,
                    hasInstalledMaps = true,
                    missingDemTileCount = 4,
                    demDownloadState = OfflineDemDownloadState(
                        status = OfflineDemDownloadStatus.FAILED,
                        errorCode = OfflineDemDownloadWorker.ERR_INSUFFICIENT_SPACE
                    ),
                    onToggleHillshading = {},
                    onRetryDemDownload = {},
                    onCancelDemDownload = {}
                )
            }
        }
    }
}
