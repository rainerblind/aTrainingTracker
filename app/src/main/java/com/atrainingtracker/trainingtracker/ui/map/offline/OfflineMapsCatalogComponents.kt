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

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R

private const val PERCENT_SCALE = 100f
private const val MAX_PERCENT = 100
private const val EXPANDED_HEADER_BORDER_ALPHA = 0.45f
private const val PRIORITIZED_HEADER_BORDER_ALPHA = 0.5f
private const val EXPANDED_SUBTITLE_ALPHA = 0.85f
private const val CHILD_RAIL_ALPHA = 0.7f
private const val CHILD_DIVIDER_ALPHA = 0.45f
private const val RIGHT_ANGLE_DEGREES = 90f

private data class CountryGroupHeaderColors(
    val containerColor: androidx.compose.ui.graphics.Color,
    val borderColor: androidx.compose.ui.graphics.Color,
    val titleColor: androidx.compose.ui.graphics.Color,
    val subtitleColor: androidx.compose.ui.graphics.Color,
    val leadingIconTint: androidx.compose.ui.graphics.Color
)

@Composable
private fun rememberCountryGroupHeaderColors(
    isExpanded: Boolean,
    isPrioritizedForUser: Boolean
): CountryGroupHeaderColors = CountryGroupHeaderColors(
    containerColor = when {
        isExpanded -> MaterialTheme.colorScheme.secondaryContainer
        isPrioritizedForUser -> MaterialTheme.colorScheme.surfaceContainer
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    },
    borderColor = when {
        isExpanded -> MaterialTheme.colorScheme.primary.copy(alpha = EXPANDED_HEADER_BORDER_ALPHA)
        isPrioritizedForUser -> MaterialTheme.colorScheme.primary.copy(alpha = PRIORITIZED_HEADER_BORDER_ALPHA)
        else -> MaterialTheme.colorScheme.outlineVariant
    },
    titleColor = if (isExpanded) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    },
    subtitleColor = if (isExpanded) {
        MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = EXPANDED_SUBTITLE_ALPHA)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    },
    leadingIconTint = if (isExpanded || isPrioritizedForUser) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
)

/**
 * Reusable Material 3 catalog header, collapsible country group, cohesive expanded child container,
 * region card/row, and download progress components powering [OfflineMapsScreen]
 * (`REQ-MAP-072.4`, `ATT-9771`, `ATT-9806`).
 */
@Composable
internal fun CountryGroupHeaderCard(
    group: OfflineMapCountryGroup,
    isExpanded: Boolean,
    isLoading: Boolean,
    installedCount: Int,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = rememberCountryGroupHeaderColors(isExpanded, group.isPrioritizedForUser)
    val shape = if (isExpanded) {
        RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp, bottomStart = 0.dp, bottomEnd = 0.dp)
    } else {
        RoundedCornerShape(12.dp)
    }

    Surface(
        color = colors.containerColor,
        shape = shape,
        border = BorderStroke(1.dp, colors.borderColor),
        tonalElevation = 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("catalog_country_${group.countryKey}")
            .clickable(onClick = onToggle)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Public,
                contentDescription = null,
                tint = colors.leadingIconTint,
                modifier = Modifier.size(20.dp)
            )
            CountryGroupHeaderTextColumn(
                group = group,
                isExpanded = isExpanded,
                installedCount = installedCount,
                titleColor = colors.titleColor,
                subtitleColor = colors.subtitleColor,
                modifier = Modifier.weight(1f)
            )
            CountryGroupHeaderTrailingIndicator(
                group = group,
                isExpanded = isExpanded,
                isLoading = isLoading
            )
        }
    }
}

@Composable
private fun CountryGroupHeaderTextColumn(
    group: OfflineMapCountryGroup,
    isExpanded: Boolean,
    installedCount: Int,
    titleColor: androidx.compose.ui.graphics.Color,
    subtitleColor: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = group.displayCountry,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (isExpanded) FontWeight.Bold else FontWeight.SemiBold,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (group.isPrioritizedForUser) {
                UserRegionBadge(isOnExpandedHeader = isExpanded)
            }
        }
        val baseSubtitle = resolveCountryGroupSubtitle(group)
        val subtitle = if (installedCount > 0) {
            "$baseSubtitle · $installedCount ${stringResource(R.string.offline_maps_installed_badge)}"
        } else {
            baseSubtitle
        }
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = subtitleColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.testTag("catalog_country_subtitle_${group.countryKey}")
        )
    }
}

@Composable
private fun CountryGroupHeaderTrailingIndicator(
    group: OfflineMapCountryGroup,
    isExpanded: Boolean,
    isLoading: Boolean
) {
    when {
        isLoading -> CircularProgressIndicator(
            modifier = Modifier.size(20.dp),
            strokeWidth = 2.dp
        )
        isExpanded -> Surface(
            color = MaterialTheme.colorScheme.primary,
            shape = CircleShape,
            modifier = Modifier
                .size(28.dp)
                .testTag("catalog_country_chevron_expanded_${group.countryKey}")
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Default.ExpandLess,
                    contentDescription = stringResource(
                        R.string.offline_maps_country_collapse_cd,
                        group.displayCountry
                    ),
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        else -> Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(28.dp)
                .testTag("catalog_country_chevron_collapsed_${group.countryKey}")
        ) {
            Icon(
                imageVector = Icons.Default.ExpandMore,
                contentDescription = stringResource(
                    R.string.offline_maps_country_expand_cd,
                    group.displayCountry
                ),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

/**
 * Resolves the truthful subtitle for a collapsible country header (`REQ-MAP-072.4`, `ATT-9806`).
 *
 * Unloaded multi-region country subfolders NEVER display a misleading static fallback count
 * (such as `"1+"` for Netherlands before fetching its 13 provinces); instead they clearly indicate
 * that sub-regions will be loaded on expand.
 */
@Composable
private fun resolveCountryGroupSubtitle(group: OfflineMapCountryGroup): String = when {
    !group.isSubfolderLoaded && group.remoteSubfolderPath != null ->
        stringResource(R.string.offline_maps_country_subregions_tap_to_load)
    group.regions.isEmpty() ->
        stringResource(R.string.offline_maps_country_tap_to_load)
    group.regions.size == 1 ->
        stringResource(R.string.offline_maps_country_single_region)
    else ->
        stringResource(R.string.offline_maps_country_regions_count, group.regions.size)
}

/**
 * Cohesive virtualized child row wrapper that attaches directly beneath an expanded
 * [CountryGroupHeaderCard] with a leading `3.dp` primary accent rail, `surfaceContainerLow`
 * container fill, internal hairline dividers, and bottom-rounded corners on the final row —
 * avoiding nested cards inside accordions (`docs/design_guidelines.md §3.3`, `ATT-9806`).
 */
@Composable
internal fun ExpandedCountryChildRowContainer(
    isFirst: Boolean,
    isLast: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val shape = if (isLast) {
        RoundedCornerShape(bottomStart = 12.dp, bottomEnd = 12.dp)
    } else {
        RectangleShape
    }
    val containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    val railColor = MaterialTheme.colorScheme.primary.copy(alpha = CHILD_RAIL_ALPHA)
    val borderColor = MaterialTheme.colorScheme.outlineVariant

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(color = containerColor, shape = shape)
            .drawWithContent {
                drawContent()
                drawExpandedChildBorder(
                    isLast = isLast,
                    railColor = railColor,
                    borderColor = borderColor
                )
            }
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (!isFirst) {
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = CHILD_DIVIDER_ALPHA),
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp)
                )
            }
            content()
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.ContentDrawScope.drawExpandedChildBorder(
    isLast: Boolean,
    railColor: androidx.compose.ui.graphics.Color,
    borderColor: androidx.compose.ui.graphics.Color
) {
    val strokePx = 1.dp.toPx()
    val halfStroke = strokePx / 2f
    val railPx = 3.dp.toPx()
    if (!isLast) {
        drawRect(
            color = railColor,
            topLeft = Offset.Zero,
            size = Size(width = railPx, height = size.height)
        )
        drawLine(
            color = borderColor,
            start = Offset(size.width - halfStroke, 0f),
            end = Offset(size.width - halfStroke, size.height),
            strokeWidth = strokePx
        )
        return
    }
    drawExpandedChildBottomBorder(strokePx, halfStroke, railPx, railColor, borderColor)
}

private fun androidx.compose.ui.graphics.drawscope.ContentDrawScope.drawExpandedChildBottomBorder(
    strokePx: Float,
    halfStroke: Float,
    railPx: Float,
    railColor: androidx.compose.ui.graphics.Color,
    borderColor: androidx.compose.ui.graphics.Color
) {
    val cornerRadiusPx = 12.dp.toPx()
    val edgeEndY = (size.height - cornerRadiusPx).coerceAtLeast(0f)
    drawRect(
        color = railColor,
        topLeft = Offset.Zero,
        size = Size(width = railPx, height = edgeEndY)
    )
    val railArcDiameter = (cornerRadiusPx * 2f - railPx).coerceAtLeast(1f)
    drawArc(
        color = railColor,
        startAngle = RIGHT_ANGLE_DEGREES,
        sweepAngle = RIGHT_ANGLE_DEGREES,
        useCenter = false,
        topLeft = Offset(
            x = railPx / 2f,
            y = size.height - cornerRadiusPx * 2f + railPx / 2f
        ),
        size = Size(railArcDiameter, railArcDiameter),
        style = Stroke(width = railPx)
    )
    drawLine(
        color = borderColor,
        start = Offset(size.width - halfStroke, 0f),
        end = Offset(size.width - halfStroke, edgeEndY),
        strokeWidth = strokePx
    )
    val arcDiameter = (cornerRadiusPx * 2f - strokePx).coerceAtLeast(1f)
    drawArc(
        color = borderColor,
        startAngle = 0f,
        sweepAngle = RIGHT_ANGLE_DEGREES,
        useCenter = false,
        topLeft = Offset(
            x = size.width - cornerRadiusPx * 2f + halfStroke,
            y = size.height - cornerRadiusPx * 2f + halfStroke
        ),
        size = Size(arcDiameter, arcDiameter),
        style = Stroke(width = strokePx)
    )
    drawLine(
        color = borderColor,
        start = Offset(cornerRadiusPx, size.height - halfStroke),
        end = Offset(size.width - cornerRadiusPx, size.height - halfStroke),
        strokeWidth = strokePx
    )
}

@Composable
internal fun UserRegionBadge(isOnExpandedHeader: Boolean = false) {
    val containerColor = if (isOnExpandedHeader) {
        MaterialTheme.colorScheme.surface
    } else {
        MaterialTheme.colorScheme.primaryContainer
    }
    val contentColor = if (isOnExpandedHeader) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer
    }
    Surface(
        color = containerColor,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.testTag("offline_maps_user_region_badge")
    ) {
        Text(
            text = stringResource(R.string.offline_maps_your_region_badge),
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
internal fun CatalogSectionHeader(
    title: String,
    count: Int,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false
        )
        IconButton(
            onClick = onRefresh,
            enabled = !isRefreshing,
            modifier = Modifier
                .size(36.dp)
                .testTag("offline_maps_catalog_refresh")
        ) {
            if (isRefreshing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp
                )
            } else {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = stringResource(R.string.offline_maps_catalog_refresh_cd),
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
internal fun CatalogRegionCard(
    region: OfflineMapRegion,
    titleText: String = region.displayName,
    subtitleLead: String = region.country,
    isInstalled: Boolean,
    isPrioritizedForUser: Boolean = false,
    downloadState: OfflineMapDownloadState?,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    tagPrefix: String = "catalog",
    modifier: Modifier = Modifier
) {
    OutlinedCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("${tagPrefix}_region_${region.id}")
    ) {
        CatalogRegionRowContent(
            region = region,
            titleText = titleText,
            subtitleLead = subtitleLead,
            isInstalled = isInstalled,
            isPrioritizedForUser = isPrioritizedForUser,
            downloadState = downloadState,
            onDownload = onDownload,
            onCancel = onCancel,
            tagPrefix = tagPrefix,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
        )
    }
}

/**
 * Flat sub-region row rendered inside an [ExpandedCountryChildRowContainer] without nested cards
 * (`docs/design_guidelines.md §3.3`, `ATT-9806`).
 */
@Composable
internal fun CatalogSubRegionRow(
    region: OfflineMapRegion,
    titleText: String,
    subtitleLead: String,
    isInstalled: Boolean,
    downloadState: OfflineMapDownloadState?,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    tagPrefix: String = "catalog",
    modifier: Modifier = Modifier
) {
    CatalogRegionRowContent(
        region = region,
        titleText = titleText,
        subtitleLead = subtitleLead,
        isInstalled = isInstalled,
        isPrioritizedForUser = false,
        downloadState = downloadState,
        onDownload = onDownload,
        onCancel = onCancel,
        tagPrefix = tagPrefix,
        contentPadding = PaddingValues(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
        modifier = modifier.testTag("${tagPrefix}_region_${region.id}")
    )
}

@Composable
private fun CatalogRegionRowContent(
    region: OfflineMapRegion,
    titleText: String,
    subtitleLead: String,
    isInstalled: Boolean,
    isPrioritizedForUser: Boolean,
    downloadState: OfflineMapDownloadState?,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    tagPrefix: String,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier
) {
    val isActiveDownload = downloadState?.status == OfflineMapDownloadStatus.ENQUEUED ||
        downloadState?.status == OfflineMapDownloadStatus.RUNNING
    val isFailed = downloadState?.status == OfflineMapDownloadStatus.FAILED

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(contentPadding),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CatalogRegionRowSummaryText(
                region = region,
                titleText = titleText,
                subtitleLead = subtitleLead,
                isPrioritizedForUser = isPrioritizedForUser,
                modifier = Modifier.weight(1f)
            )
            CatalogRegionRowAction(
                regionId = region.id,
                tagPrefix = tagPrefix,
                isActiveDownload = isActiveDownload,
                isFailed = isFailed,
                isInstalled = isInstalled,
                onDownload = onDownload,
                onCancel = onCancel
            )
        }

        CatalogRegionRowStatusFooter(
            isActiveDownload = isActiveDownload,
            isFailed = isFailed,
            downloadState = downloadState
        )
    }
}

@Composable
private fun CatalogRegionRowSummaryText(
    region: OfflineMapRegion,
    titleText: String,
    subtitleLead: String,
    isPrioritizedForUser: Boolean,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = titleText,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (isPrioritizedForUser) {
                UserRegionBadge()
            }
        }
        val sizeLabel = stringResource(R.string.offline_maps_region_size_approx, region.approxSizeMb)
        val subtitleText = if (region.hasContourLines) {
            "$subtitleLead · $sizeLabel · ${stringResource(R.string.offline_maps_contours_label)}"
        } else {
            "$subtitleLead · $sizeLabel"
        }
        Text(
            text = subtitleText,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun CatalogRegionRowStatusFooter(
    isActiveDownload: Boolean,
    isFailed: Boolean,
    downloadState: OfflineMapDownloadState?
) {
    if (isActiveDownload && downloadState != null) {
        DownloadProgressRow(
            state = downloadState,
            onCancel = null
        )
    } else if (isFailed && downloadState != null) {
        val errorText = if (downloadState.errorCode == OfflineMapDownloadWorker.ERR_INSUFFICIENT_SPACE) {
            stringResource(R.string.offline_maps_status_failed_space)
        } else {
            stringResource(R.string.offline_maps_status_failed)
        }
        Text(
            text = errorText,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error
        )
    }
}

@Composable
private fun CatalogRegionRowAction(
    regionId: String,
    tagPrefix: String,
    isActiveDownload: Boolean,
    isFailed: Boolean,
    isInstalled: Boolean,
    onDownload: () -> Unit,
    onCancel: () -> Unit
) {
    when {
        isActiveDownload -> TextButton(
            onClick = onCancel,
            modifier = Modifier.testTag("${tagPrefix}_cancel_$regionId")
        ) {
            Text(
                text = stringResource(R.string.offline_maps_action_cancel),
                maxLines = 1,
                softWrap = false
            )
        }
        isFailed -> FilledTonalButton(
            onClick = onDownload,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text(
                text = stringResource(R.string.offline_maps_action_retry),
                maxLines = 1,
                softWrap = false
            )
        }
        isInstalled -> Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Default.CheckCircle,
                contentDescription = stringResource(R.string.offline_maps_installed_badge),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = stringResource(R.string.offline_maps_installed_badge),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                softWrap = false
            )
        }
        else -> FilledTonalButton(
            onClick = onDownload,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            modifier = Modifier.testTag("${tagPrefix}_download_$regionId")
        ) {
            Icon(
                imageVector = Icons.Default.Download,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.offline_maps_action_download),
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
internal fun DownloadProgressRow(
    state: OfflineMapDownloadState,
    onCancel: (() -> Unit)?
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val statusText = resolveDownloadProgressLabel(state)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
            if (onCancel != null) {
                TextButton(onClick = onCancel) {
                    Text(
                        text = stringResource(R.string.offline_maps_action_cancel),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
        DownloadProgressIndicatorBar(state = state)
    }
}

@Composable
private fun resolveDownloadProgressLabel(state: OfflineMapDownloadState): String = when {
    state.status == OfflineMapDownloadStatus.ENQUEUED && state.isQueuedBehindActive ->
        stringResource(R.string.offline_maps_status_waiting_in_queue)
    state.status == OfflineMapDownloadStatus.ENQUEUED ->
        stringResource(R.string.offline_maps_status_queued)
    state.totalBytes > 0L ->
        stringResource(
            R.string.offline_maps_status_downloading_format,
            (state.progressFraction * PERCENT_SCALE).toInt().coerceIn(0, MAX_PERCENT)
        )
    else ->
        stringResource(R.string.offline_maps_status_downloading_indeterminate)
}

@Composable
private fun DownloadProgressIndicatorBar(state: OfflineMapDownloadState) {
    val barModifier = Modifier
        .fillMaxWidth()
        .height(6.dp)
    when {
        state.status == OfflineMapDownloadStatus.RUNNING && state.totalBytes > 0L ->
            LinearProgressIndicator(progress = { state.progressFraction }, modifier = barModifier)
        state.status == OfflineMapDownloadStatus.ENQUEUED && state.isQueuedBehindActive ->
            LinearProgressIndicator(progress = { 0f }, modifier = barModifier)
        else ->
            LinearProgressIndicator(modifier = barModifier)
    }
}

@Composable
internal fun SectionHeader(
    title: String,
    count: Int? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (count != null) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
internal fun continentLabel(continent: OfflineMapContinent): String = when (continent) {
    OfflineMapContinent.EUROPE -> stringResource(R.string.offline_maps_continent_europe)
    OfflineMapContinent.NORTH_AMERICA -> stringResource(R.string.offline_maps_continent_north_america)
    OfflineMapContinent.SOUTH_AMERICA -> stringResource(R.string.offline_maps_continent_south_america)
    OfflineMapContinent.ASIA -> stringResource(R.string.offline_maps_continent_asia)
    OfflineMapContinent.AFRICA -> stringResource(R.string.offline_maps_continent_africa)
    OfflineMapContinent.OCEANIA -> stringResource(R.string.offline_maps_continent_oceania)
}
