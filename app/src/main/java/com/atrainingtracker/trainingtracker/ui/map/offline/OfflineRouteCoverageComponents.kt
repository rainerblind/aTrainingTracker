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

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.DarkOnWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.DarkWarning
import com.atrainingtracker.trainingtracker.ui.theme.DarkWarningAction
import com.atrainingtracker.trainingtracker.ui.theme.DarkWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.LightOnWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.LightWarningAction
import com.atrainingtracker.trainingtracker.ui.theme.LightWarningBorder
import com.atrainingtracker.trainingtracker.ui.theme.LightWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.TTColor

private const val DARK_LUMINANCE_THRESHOLD = 0.5
private const val DARK_WARNING_BORDER_ALPHA = 0.45f
private const val PROGRESS_TRACK_ALPHA = 0.22f
private const val READY_CHIP_DARK_BG_ALPHA = 0.2f

private const val PREVIEW_PARTIAL_PERCENT = 64
private const val PREVIEW_PARTIAL_TOTAL_POINTS = 50
private const val PREVIEW_PARTIAL_COVERED_POINTS = 32
private const val PREVIEW_CHIP_PERCENT = 55
private const val PREVIEW_CHIP_TOTAL_POINTS = 20
private const val PREVIEW_CHIP_COVERED_POINTS = 11
private const val PREVIEW_FULL_PERCENT = 100
private const val PREVIEW_DOWNLOAD_BYTES_RUNNING = 76_000_000L
private const val PREVIEW_DOWNLOAD_BYTES_TOTAL = 170_000_000L
private const val PREVIEW_DOWNLOAD_FRACTION_RUNNING = 0.45f
private const val PREVIEW_DOWNLOAD_BYTES_CHIP = 3_400_000L
private const val PREVIEW_DOWNLOAD_FRACTION_CHIP = 0.02f

@Immutable
internal data class WarningSurfacePalette(
    val containerColor: Color,
    val contentColor: Color,
    val borderColor: Color,
    val actionAccentColor: Color
)

@Composable
internal fun rememberWarningSurfacePalette(): WarningSurfacePalette {
    val isDark = TTColor.relativeLuminance(MaterialTheme.colorScheme.surface) < DARK_LUMINANCE_THRESHOLD
    return WarningSurfacePalette(
        containerColor = if (isDark) DarkWarningContainer else LightWarningContainer,
        contentColor = if (isDark) DarkOnWarningContainer else LightOnWarningContainer,
        borderColor = if (isDark) DarkWarning.copy(alpha = DARK_WARNING_BORDER_ALPHA) else LightWarningBorder,
        actionAccentColor = if (isDark) DarkWarningAction else LightWarningAction
    )
}

@Composable
internal fun CoverageBannerHeader(
    coverage: OfflineRouteCoverageResult,
    palette: WarningSurfacePalette,
    onDismiss: (() -> Unit)?
) {
    val title = when (coverage.status) {
        OfflineRouteCoverageStatus.PARTIALLY_COVERED ->
            stringResource(R.string.offline_route_coverage_partial_title, coverage.coveragePercent)
        else ->
            stringResource(R.string.offline_route_coverage_missing_title)
    }
    val subtitle = resolveCoverageBannerSubtitle(coverage)

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.Default.CloudOff,
            contentDescription = null,
            tint = palette.actionAccentColor,
            modifier = Modifier.size(20.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = palette.contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = palette.contentColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (onDismiss != null) {
            CoverageBannerDismissButton(contentColor = palette.contentColor, onDismiss = onDismiss)
        }
    }
}

@Composable
private fun resolveCoverageBannerSubtitle(coverage: OfflineRouteCoverageResult): String {
    val missingRegions = coverage.missingRegions
    val missingNames = remember(missingRegions) {
        missingRegions.joinToString(", ") { it.displayName }
    }
    return if (missingRegions.isNotEmpty()) {
        stringResource(
            R.string.offline_route_coverage_missing_regions_format,
            missingNames,
            coverage.totalMissingApproxMb
        )
    } else {
        stringResource(R.string.offline_route_coverage_uncatalogued_hint)
    }
}

@Composable
private fun CoverageBannerDismissButton(
    contentColor: Color,
    onDismiss: () -> Unit
) {
    IconButton(
        onClick = onDismiss,
        modifier = Modifier
            .size(32.dp)
            .testTag(OfflineRouteCoverageTestTags.DISMISS_BUTTON)
    ) {
        Icon(
            imageVector = Icons.Default.Close,
            contentDescription = stringResource(R.string.offline_route_coverage_dismiss),
            tint = contentColor,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
internal fun CoverageBannerActionBody(
    missingRegions: List<OfflineMapRegion>,
    downloadUiState: OfflineRouteCoverageDownloadUiState,
    palette: WarningSurfacePalette,
    onDownloadRegions: (List<OfflineMapRegion>) -> Unit,
    onCancelDownload: ((List<String>) -> Unit)?,
    onOpenOfflineMaps: (() -> Unit)?
) {
    if (missingRegions.isEmpty()) {
        if (onOpenOfflineMaps != null) {
            CoverageBannerUncataloguedButton(palette = palette, onOpenOfflineMaps = onOpenOfflineMaps)
        }
        return
    }
    when (downloadUiState) {
        is OfflineRouteCoverageDownloadUiState.Running -> CoverageBannerRunningBody(
            state = downloadUiState,
            palette = palette,
            onCancelDownload = onCancelDownload,
            onOpenOfflineMaps = onOpenOfflineMaps
        )
        is OfflineRouteCoverageDownloadUiState.Queued -> CoverageBannerQueuedBody(
            state = downloadUiState,
            palette = palette,
            onCancelDownload = onCancelDownload,
            onOpenOfflineMaps = onOpenOfflineMaps
        )
        is OfflineRouteCoverageDownloadUiState.Failed -> CoverageBannerFailedBody(
            state = downloadUiState,
            missingRegions = missingRegions,
            palette = palette,
            onDownloadRegions = onDownloadRegions,
            onOpenOfflineMaps = onOpenOfflineMaps
        )
        OfflineRouteCoverageDownloadUiState.Idle -> CoverageBannerIdleBody(
            missingRegions = missingRegions,
            palette = palette,
            onDownloadRegions = onDownloadRegions,
            onOpenOfflineMaps = onOpenOfflineMaps
        )
    }
}

@Composable
private fun CoverageBannerRunningBody(
    state: OfflineRouteCoverageDownloadUiState.Running,
    palette: WarningSurfacePalette,
    onCancelDownload: ((List<String>) -> Unit)?,
    onOpenOfflineMaps: (() -> Unit)?
) {
    val statusText = if (state.progressPercent != null) {
        stringResource(
            R.string.offline_route_coverage_downloading_region_percent,
            state.activeRegion.displayName,
            state.progressPercent
        )
    } else {
        stringResource(
            R.string.offline_route_coverage_downloading_region_indeterminate,
            state.activeRegion.displayName
        )
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        CoverageSpinnerStatusRow(
            text = statusText,
            palette = palette,
            testTag = OfflineRouteCoverageTestTags.DOWNLOADING_STATUS
        )
        CoverageDownloadProgressBar(
            progressFraction = state.progressFraction,
            accentColor = palette.actionAccentColor
        )
        if (onCancelDownload != null || onOpenOfflineMaps != null) {
            CoverageSecondaryActionsRow(
                actionAccentColor = palette.actionAccentColor,
                onCancel = onCancelDownload?.let { cancel -> { cancel(listOf(state.activeRegion.id)) } },
                onOpenOfflineMaps = onOpenOfflineMaps
            )
        }
    }
}

@Composable
private fun CoverageSpinnerStatusRow(
    text: String,
    palette: WarningSurfacePalette,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(14.dp),
            strokeWidth = 2.dp,
            color = palette.actionAccentColor
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = palette.contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun CoverageDownloadProgressBar(
    progressFraction: Float?,
    accentColor: Color
) {
    val trackColor = accentColor.copy(alpha = PROGRESS_TRACK_ALPHA)
    val modifier = Modifier
        .fillMaxWidth()
        .height(6.dp)
        .clip(RoundedCornerShape(3.dp))
        .testTag(OfflineRouteCoverageTestTags.DOWNLOAD_PROGRESS_BAR)
    if (progressFraction != null) {
        LinearProgressIndicator(
            progress = { progressFraction },
            color = accentColor,
            trackColor = trackColor,
            drawStopIndicator = {},
            gapSize = 0.dp,
            modifier = modifier
        )
    } else {
        LinearProgressIndicator(
            color = accentColor,
            trackColor = trackColor,
            gapSize = 0.dp,
            modifier = modifier
        )
    }
}

@Composable
private fun CoverageBannerQueuedBody(
    state: OfflineRouteCoverageDownloadUiState.Queued,
    palette: WarningSurfacePalette,
    onCancelDownload: ((List<String>) -> Unit)?,
    onOpenOfflineMaps: (() -> Unit)?
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        CoverageSpinnerStatusRow(
            text = stringResource(R.string.offline_route_coverage_download_queued),
            palette = palette,
            testTag = OfflineRouteCoverageTestTags.QUEUED_STATUS
        )
        if (onCancelDownload != null || onOpenOfflineMaps != null) {
            CoverageSecondaryActionsRow(
                actionAccentColor = palette.actionAccentColor,
                onCancel = onCancelDownload?.let { cancel -> { cancel(state.regionIds) } },
                onOpenOfflineMaps = onOpenOfflineMaps
            )
        }
    }
}

@Composable
private fun CoverageBannerFailedBody(
    state: OfflineRouteCoverageDownloadUiState.Failed,
    missingRegions: List<OfflineMapRegion>,
    palette: WarningSurfacePalette,
    onDownloadRegions: (List<OfflineMapRegion>) -> Unit,
    onOpenOfflineMaps: (() -> Unit)?
) {
    val errorResId = if (state.errorCode == OfflineMapDownloadWorker.ERR_INSUFFICIENT_SPACE) {
        R.string.offline_maps_status_failed_space
    } else {
        R.string.offline_maps_status_failed
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag(OfflineRouteCoverageTestTags.FAILED_STATUS),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Default.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = stringResource(errorResId),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.error,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        CoveragePrimaryCtaRow(
            label = stringResource(R.string.offline_route_coverage_retry_download_cta),
            icon = Icons.Default.Refresh,
            palette = palette,
            onPrimaryClick = { onDownloadRegions(missingRegions) },
            onOpenOfflineMaps = onOpenOfflineMaps
        )
    }
}

@Composable
private fun CoverageBannerIdleBody(
    missingRegions: List<OfflineMapRegion>,
    palette: WarningSurfacePalette,
    onDownloadRegions: (List<OfflineMapRegion>) -> Unit,
    onOpenOfflineMaps: (() -> Unit)?
) {
    val ctaLabel = if (missingRegions.size == 1) {
        stringResource(
            R.string.offline_route_coverage_download_region_cta,
            missingRegions.first().displayName
        )
    } else {
        stringResource(
            R.string.offline_route_coverage_download_regions_cta,
            missingRegions.size
        )
    }
    CoveragePrimaryCtaRow(
        label = ctaLabel,
        icon = Icons.Default.Download,
        palette = palette,
        onPrimaryClick = { onDownloadRegions(missingRegions) },
        onOpenOfflineMaps = onOpenOfflineMaps
    )
}

@Composable
private fun CoveragePrimaryCtaRow(
    label: String,
    icon: ImageVector,
    palette: WarningSurfacePalette,
    onPrimaryClick: () -> Unit,
    onOpenOfflineMaps: (() -> Unit)?
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Button(
            onClick = onPrimaryClick,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = palette.actionAccentColor,
                contentColor = palette.containerColor
            ),
            modifier = Modifier
                .weight(1f)
                .testTag(OfflineRouteCoverageTestTags.DOWNLOAD_BUTTON)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (onOpenOfflineMaps != null) {
            ManageOfflineMapsTextButton(
                actionAccentColor = palette.actionAccentColor,
                onClick = onOpenOfflineMaps
            )
        }
    }
}

@Composable
private fun CoverageBannerUncataloguedButton(
    palette: WarningSurfacePalette,
    onOpenOfflineMaps: () -> Unit
) {
    Button(
        onClick = onOpenOfflineMaps,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = palette.actionAccentColor,
            contentColor = palette.containerColor
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(OfflineRouteCoverageTestTags.MANAGE_BUTTON)
    ) {
        Icon(
            imageVector = Icons.Default.Map,
            contentDescription = null,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = stringResource(R.string.offline_maps_menu_shortcut),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun CoverageSecondaryActionsRow(
    actionAccentColor: Color,
    onCancel: (() -> Unit)?,
    onOpenOfflineMaps: (() -> Unit)?
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onCancel != null) {
            TextButton(
                onClick = onCancel,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = actionAccentColor),
                modifier = Modifier.testTag(OfflineRouteCoverageTestTags.CANCEL_BUTTON)
            ) {
                Text(
                    text = stringResource(R.string.offline_maps_action_cancel),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (onOpenOfflineMaps != null) {
            ManageOfflineMapsTextButton(
                actionAccentColor = actionAccentColor,
                onClick = onOpenOfflineMaps
            )
        }
    }
}

@Composable
private fun ManageOfflineMapsTextButton(
    actionAccentColor: Color,
    onClick: () -> Unit
) {
    TextButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = actionAccentColor),
        modifier = Modifier.testTag(OfflineRouteCoverageTestTags.MANAGE_BUTTON)
    ) {
        Text(
            text = stringResource(R.string.offline_route_coverage_manage_cta),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Compact, subtle offline coverage pill for route cards, list items, and route headers
 * (`REQ-MAP-074.3`, `ATT-9864`).
 */
@Composable
fun OfflineRouteCoverageChip(
    coverage: OfflineRouteCoverageResult,
    modifier: Modifier = Modifier,
    downloadStates: Map<String, OfflineMapDownloadState> = emptyMap(),
    isQueued: Boolean = false,
    onMissingClick: (() -> Unit)? = null
) {
    if (coverage.status == OfflineRouteCoverageStatus.UNKNOWN) return

    if (coverage.isFullyCovered) {
        OfflineReadyChip(modifier = modifier)
        return
    }

    val palette = rememberWarningSurfacePalette()
    val downloadUiState = remember(coverage.missingRegions, downloadStates, isQueued) {
        resolveRouteCoverageDownloadUiState(
            missingRegions = coverage.missingRegions,
            downloadStates = downloadStates,
            fallbackIsQueued = isQueued
        )
    }
    val isActiveDownload = downloadUiState is OfflineRouteCoverageDownloadUiState.Running ||
        downloadUiState is OfflineRouteCoverageDownloadUiState.Queued
    val chipModifier = modifier
        .testTag(OfflineRouteCoverageTestTags.MISSING_CHIP)
        .let { base ->
            if (onMissingClick != null && !isActiveDownload) base.clickable(onClick = onMissingClick) else base
        }

    Surface(
        modifier = chipModifier,
        shape = RoundedCornerShape(8.dp),
        color = palette.containerColor,
        contentColor = palette.contentColor,
        border = BorderStroke(0.75.dp, palette.borderColor)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            CoverageMissingChipLeadingIndicator(
                downloadUiState = downloadUiState,
                iconColor = palette.actionAccentColor
            )
            Text(
                text = resolveMissingChipLabel(coverage, downloadUiState),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = if (downloadUiState is OfflineRouteCoverageDownloadUiState.Failed) {
                    MaterialTheme.colorScheme.error
                } else {
                    palette.contentColor
                },
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun OfflineReadyChip(modifier: Modifier = Modifier) {
    val isDark = TTColor.relativeLuminance(MaterialTheme.colorScheme.surface) < DARK_LUMINANCE_THRESHOLD
    val bgColor = if (isDark) {
        TTColor.ConnectionConnected.copy(alpha = READY_CHIP_DARK_BG_ALPHA)
    } else {
        TTColor.LocationBadgeHomeContainer
    }
    val fgColor = if (isDark) TTColor.WPrimeBalGreen else TTColor.LocationBadgeHomeContent

    Surface(
        modifier = modifier.testTag(OfflineRouteCoverageTestTags.READY_CHIP),
        shape = RoundedCornerShape(8.dp),
        color = bgColor,
        contentColor = fgColor
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Default.CheckCircle,
                contentDescription = null,
                tint = fgColor,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = stringResource(R.string.offline_route_coverage_ready_badge),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = fgColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CoverageMissingChipLeadingIndicator(
    downloadUiState: OfflineRouteCoverageDownloadUiState,
    iconColor: Color
) {
    when (downloadUiState) {
        is OfflineRouteCoverageDownloadUiState.Running,
        is OfflineRouteCoverageDownloadUiState.Queued -> CircularProgressIndicator(
            modifier = Modifier.size(12.dp),
            strokeWidth = 1.75.dp,
            color = iconColor
        )
        is OfflineRouteCoverageDownloadUiState.Failed -> Icon(
            imageVector = Icons.Default.ErrorOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(14.dp)
        )
        OfflineRouteCoverageDownloadUiState.Idle -> Icon(
            imageVector = Icons.Default.CloudOff,
            contentDescription = null,
            tint = iconColor,
            modifier = Modifier.size(14.dp)
        )
    }
}

@Composable
private fun resolveMissingChipLabel(
    coverage: OfflineRouteCoverageResult,
    downloadUiState: OfflineRouteCoverageDownloadUiState
): String = when (downloadUiState) {
    is OfflineRouteCoverageDownloadUiState.Running -> {
        if (downloadUiState.progressPercent != null) {
            stringResource(
                R.string.offline_route_coverage_chip_downloading_percent,
                downloadUiState.activeRegion.displayName,
                downloadUiState.progressPercent
            )
        } else {
            stringResource(
                R.string.offline_route_coverage_chip_downloading_indeterminate,
                downloadUiState.activeRegion.displayName
            )
        }
    }
    is OfflineRouteCoverageDownloadUiState.Queued ->
        stringResource(R.string.offline_route_coverage_download_queued)
    is OfflineRouteCoverageDownloadUiState.Failed -> {
        val errorRes = if (downloadUiState.errorCode == OfflineMapDownloadWorker.ERR_INSUFFICIENT_SPACE) {
            R.string.offline_maps_status_failed_space
        } else {
            R.string.offline_maps_status_failed
        }
        stringResource(errorRes)
    }
    OfflineRouteCoverageDownloadUiState.Idle -> when {
        coverage.missingRegions.size == 1 -> stringResource(
            R.string.offline_route_coverage_chip_missing_region,
            coverage.missingRegions.first().displayName
        )
        coverage.missingRegions.size > 1 -> stringResource(
            R.string.offline_route_coverage_chip_missing_count,
            coverage.missingRegions.size
        )
        else -> stringResource(R.string.offline_route_coverage_chip_incomplete)
    }
}

private fun previewPartialCoverage(region: OfflineMapRegion): OfflineRouteCoverageResult =
    OfflineRouteCoverageResult(
        status = OfflineRouteCoverageStatus.PARTIALLY_COVERED,
        coveragePercent = PREVIEW_PARTIAL_PERCENT,
        totalSampledPoints = PREVIEW_PARTIAL_TOTAL_POINTS,
        coveredPointCount = PREVIEW_PARTIAL_COVERED_POINTS,
        missingRegions = listOf(region)
    )

@Preview(name = "Coverage Banner - Partial Light", showBackground = true)
@Preview(name = "Coverage Banner - Partial Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun OfflineRouteCoverageBannerPartialPreview() {
    val sachsen = OfflineMapCatalog.findById("de_sachsen")!!
    ATrainingTrackerTheme {
        Surface(color = MaterialTheme.colorScheme.surface) {
            OfflineRouteCoverageBanner(
                coverage = previewPartialCoverage(sachsen),
                onDownloadRegions = {},
                onOpenOfflineMaps = {},
                onDismiss = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

@Preview(name = "Coverage Banner - Queued Light", showBackground = true)
@Preview(name = "Coverage Banner - Queued Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun OfflineRouteCoverageBannerQueuedPreview() {
    val sachsen = OfflineMapCatalog.findById("de_sachsen")!!
    ATrainingTrackerTheme {
        Surface(color = MaterialTheme.colorScheme.surface) {
            OfflineRouteCoverageBanner(
                coverage = previewPartialCoverage(sachsen),
                downloadStates = mapOf(
                    sachsen.id to OfflineMapDownloadState(
                        regionId = sachsen.id,
                        status = OfflineMapDownloadStatus.ENQUEUED
                    )
                ),
                onDownloadRegions = {},
                onCancelDownload = {},
                onOpenOfflineMaps = {},
                onDismiss = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

@Preview(name = "Coverage Banner - Downloading Light", showBackground = true)
@Preview(name = "Coverage Banner - Downloading Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun OfflineRouteCoverageBannerDownloadingPreview() {
    val sachsen = OfflineMapCatalog.findById("de_sachsen")!!
    ATrainingTrackerTheme {
        Surface(color = MaterialTheme.colorScheme.surface) {
            OfflineRouteCoverageBanner(
                coverage = previewPartialCoverage(sachsen),
                downloadStates = mapOf(
                    sachsen.id to OfflineMapDownloadState(
                        regionId = sachsen.id,
                        status = OfflineMapDownloadStatus.RUNNING,
                        bytesDownloaded = PREVIEW_DOWNLOAD_BYTES_RUNNING,
                        totalBytes = PREVIEW_DOWNLOAD_BYTES_TOTAL,
                        progressFraction = PREVIEW_DOWNLOAD_FRACTION_RUNNING
                    )
                ),
                onDownloadRegions = {},
                onCancelDownload = {},
                onOpenOfflineMaps = {},
                onDismiss = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

@Preview(name = "Coverage Banner - Failed Light", showBackground = true)
@Preview(name = "Coverage Banner - Failed Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun OfflineRouteCoverageBannerFailedPreview() {
    val sachsen = OfflineMapCatalog.findById("de_sachsen")!!
    ATrainingTrackerTheme {
        Surface(color = MaterialTheme.colorScheme.surface) {
            OfflineRouteCoverageBanner(
                coverage = previewPartialCoverage(sachsen),
                downloadStates = mapOf(
                    sachsen.id to OfflineMapDownloadState(
                        regionId = sachsen.id,
                        status = OfflineMapDownloadStatus.FAILED,
                        errorCode = OfflineMapDownloadWorker.ERR_HTTP_ERROR
                    )
                ),
                onDownloadRegions = {},
                onOpenOfflineMaps = {},
                onDismiss = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

@Preview(name = "Coverage Chips - Light", showBackground = true)
@Preview(name = "Coverage Chips - Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun OfflineRouteCoverageChipsPreview() {
    val sachsen = OfflineMapCatalog.findById("de_sachsen")!!
    val chipPartial = OfflineRouteCoverageResult(
        status = OfflineRouteCoverageStatus.PARTIALLY_COVERED,
        coveragePercent = PREVIEW_CHIP_PERCENT,
        totalSampledPoints = PREVIEW_CHIP_TOTAL_POINTS,
        coveredPointCount = PREVIEW_CHIP_COVERED_POINTS,
        missingRegions = listOf(sachsen)
    )
    ATrainingTrackerTheme {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OfflineRouteCoverageChip(
                        coverage = OfflineRouteCoverageResult(
                            status = OfflineRouteCoverageStatus.FULLY_COVERED,
                            coveragePercent = PREVIEW_FULL_PERCENT,
                            totalSampledPoints = PREVIEW_CHIP_TOTAL_POINTS,
                            coveredPointCount = PREVIEW_CHIP_TOTAL_POINTS
                        )
                    )
                    OfflineRouteCoverageChip(coverage = chipPartial, onMissingClick = {})
                }
                OfflineRouteCoverageChip(
                    coverage = chipPartial,
                    downloadStates = mapOf(
                        sachsen.id to OfflineMapDownloadState(
                            regionId = sachsen.id,
                            status = OfflineMapDownloadStatus.RUNNING,
                            bytesDownloaded = PREVIEW_DOWNLOAD_BYTES_CHIP,
                            totalBytes = PREVIEW_DOWNLOAD_BYTES_TOTAL,
                            progressFraction = PREVIEW_DOWNLOAD_FRACTION_CHIP
                        )
                    )
                )
            }
        }
    }
}
