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

package com.atrainingtracker.trainingtracker.ui.components.export

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.exporter.ExportStatus
import com.atrainingtracker.trainingtracker.exporter.ExportType
import com.atrainingtracker.trainingtracker.exporter.FileFormat
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions
import com.atrainingtracker.trainingtracker.ui.components.core.AppModalBottomSheet
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

/**
 * Renders the workout export status section with smart auto-collapse (`isExpanded = false` by default)
 * and inline expansion (`REQ-UI-407`, `REQ-EXP-060.1`):
 * - Summarizes fully succeeded groups in a compact 1-line clickable header.
 * - Automatically surfaces attention groups (waiting, running, failed) below the header when collapsed.
 * - Expands all active groups via `AnimatedVisibility` when tapped.
 */
@Composable
fun ExportStatus(
    exportStatuses: List<ExportStatusGroupData>,
    modifier: Modifier = Modifier,
    onRetryFailedExports: ((ExportStatusGroupData, List<ExportDetail>) -> Unit)? = null
) {
    val activeExports = remember(exportStatuses) { exportStatuses.filter { it.hasContent } }
    if (activeExports.isEmpty()) return

    var isExpanded by remember { mutableStateOf(false) }
    val succeededSummary = remember(activeExports) { formatCollapsedSucceededSummary(activeExports) }
    val attentionGroups = remember(activeExports) { filterAttentionGroups(activeExports) }

    Column(modifier = modifier.fillMaxWidth()) {
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant
        )
        Column(
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ExportStatusHeaderRow(
                isExpanded = isExpanded,
                succeededSummary = succeededSummary,
                onToggleExpanded = { isExpanded = !isExpanded }
            )
            if (!isExpanded && attentionGroups.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    attentionGroups.forEach { statusGroup ->
                        ExportStatusGroup(
                            data = statusGroup,
                            showSucceededLine = false,
                            onRetryFailedExports = onRetryFailedExports
                        )
                    }
                }
            }
            AnimatedVisibility(visible = isExpanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    activeExports.forEach { statusGroup ->
                        ExportStatusGroup(
                            data = statusGroup,
                            showSucceededLine = true,
                            onRetryFailedExports = onRetryFailedExports
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExportStatusHeaderRow(
    isExpanded: Boolean,
    succeededSummary: String?,
    onToggleExpanded: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggleExpanded)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.export_status),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        if (!isExpanded && succeededSummary != null) {
            Icon(
                imageVector = Icons.Default.CheckCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .padding(start = 12.dp, end = 4.dp)
                    .size(16.dp)
            )
            Text(
                text = succeededSummary,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 4.dp)
            )
        } else {
            Spacer(modifier = Modifier.weight(1f))
        }
        Icon(
            imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
            contentDescription = stringResource(R.string.export_status),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * Export Status for one export type (File, Dropbox, Google Drive, Community).
 * Tapping the group opens [ExportDetailsDialog] (`REQ-UI-149`, `REQ-UI-407.2`, `REQ-EXP-060.1`).
 */
@Composable
fun ExportStatusGroup(
    data: ExportStatusGroupData,
    modifier: Modifier = Modifier,
    showSucceededLine: Boolean = true,
    onRetryFailedExports: ((ExportStatusGroupData, List<ExportDetail>) -> Unit)? = null
) {
    var showDialog by remember { mutableStateOf(false) }

    if (showDialog) {
        ExportDetailsDialog(
            data = data,
            onDismiss = { showDialog = false },
            onRetryFailedExports = onRetryFailedExports
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable { showDialog = true }
            .padding(vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = data.groupTitle,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )

        StatusLine(text = data.waitingLine)
        StatusLine(text = data.runningLine)
        if (showSucceededLine) {
            StatusLine(text = data.succeededLine)
        }
        StatusLine(text = data.failedLine)
    }
}

/**
 * Modernized bottom sheet dialog for inspecting export format upload statuses and logs
 * (`REQ-UI-149`, `TST-UI-102`, `REQ-EXP-060.1`).
 *
 * Renders the retry CTA strictly when at least one detail has typed
 * [ExportStatus.FINISHED_FAILED] and [onRetryFailedExports] is provided.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportDetailsDialog(
    data: ExportStatusGroupData,
    onDismiss: () -> Unit,
    onRetryFailedExports: ((ExportStatusGroupData, List<ExportDetail>) -> Unit)? = null
) {
    val failedDetails = remember(data.details) {
        data.details.filter { it.exportStatus == ExportStatus.FINISHED_FAILED }
    }

    AppModalBottomSheet(
        onDismissRequest = onDismiss,
        title = data.groupTitle,
        icon = Icons.Default.Upload,
        actions = {
            AppDialogActions.Confirm(onConfirm = onDismiss)
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            data.details.forEach { detail ->
                Column {
                    Text(
                        text = "${detail.formatName}: ${detail.status}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold
                    )
                    if (!detail.answer.isNullOrBlank()) {
                        Text(
                            text = detail.answer,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            if (failedDetails.isNotEmpty() && onRetryFailedExports != null) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        onRetryFailedExports(data, failedDetails)
                        onDismiss()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.crop_force_reexport),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun StatusLine(text: String?) {
    if (!text.isNullOrBlank()) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp, top = 2.dp)
        )
    }
}

private fun sampleFailedDropboxGroup(): ExportStatusGroupData = ExportStatusGroupData(
    groupTitle = "Dropbox",
    waitingLine = "Waiting: TCX, GPX",
    runningLine = "Uploading: FIT",
    succeededLine = "Succeeded: CSV",
    failedLine = "Failed: GPX",
    hasContent = true,
    exportType = ExportType.DROPBOX,
    details = listOf(
        ExportDetail("TCX", "Waiting", null, ExportStatus.WAITING, FileFormat.TCX),
        ExportDetail("FIT", "Processing", "Uploading to Dropbox...", ExportStatus.PROCESSING, FileFormat.FIT),
        ExportDetail("CSV", "Succeeded", "Successfully uploaded", ExportStatus.FINISHED_SUCCESS, FileFormat.CSV),
        ExportDetail("GPX", "Failed", "Network error: 503", ExportStatus.FINISHED_FAILED, FileFormat.GPX)
    )
)

@Preview(showBackground = true)
@Composable
private fun PreviewExportStatusGroupLight() {
    ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
        Column(Modifier.padding(16.dp)) {
            ExportStatusGroup(data = sampleFailedDropboxGroup())
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun PreviewExportStatusGroupDark() {
    ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
        Column(Modifier.padding(16.dp)) {
            ExportStatusGroup(data = sampleFailedDropboxGroup())
        }
    }
}

