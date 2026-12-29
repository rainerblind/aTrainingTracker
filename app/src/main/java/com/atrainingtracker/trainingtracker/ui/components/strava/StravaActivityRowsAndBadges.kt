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

package com.atrainingtracker.trainingtracker.ui.components.strava

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.sensor.formater.TimeFormatter
import com.atrainingtracker.trainingtracker.ui.aftermath.StravaBestEffort
import com.atrainingtracker.trainingtracker.ui.aftermath.StravaSegmentEffort
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.theme.safePainterResource

private const val PR_BANNER_BG_ALPHA = 0.12f
private const val PR_BANNER_BORDER_ALPHA = 0.45f
private const val PODIUM_GOLD_RANK = 1
private const val PODIUM_SILVER_RANK = 2
private const val PODIUM_BRONZE_RANK = 3

/**
 * Renders a prominent celebratory highlight card at the top of the Strava results section
 * when one or more personal records (PR #1) or course records (KOM) were achieved.
 */
@Composable
internal fun SegmentPrCelebrationBanner(
    efforts: List<StravaSegmentEffort>,
    modifier: Modifier = Modifier,
    timeFormatter: TimeFormatter = remember { TimeFormatter() }
) {
    val title = if (efforts.size == 1) {
        stringResource(R.string.strava_new_pr_banner_title_single)
    } else {
        stringResource(R.string.strava_new_pr_banner_title_multiple, efforts.size)
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = TTColor.Gold.copy(alpha = PR_BANNER_BG_ALPHA),
        border = BorderStroke(1.dp, TTColor.Gold.copy(alpha = PR_BANNER_BORDER_ALPHA))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            efforts.forEach { effort ->
                SegmentPrBannerRow(effort = effort, timeFormatter = timeFormatter)
            }
        }
    }
}

@Composable
private fun SegmentPrBannerRow(
    effort: StravaSegmentEffort,
    timeFormatter: TimeFormatter
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (effort.komRank == PODIUM_GOLD_RANK) {
                Icon(
                    painter = safePainterResource(R.drawable.ic_crown),
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = TTColor.Gold
                )
            } else {
                Icon(
                    imageVector = Icons.Default.WorkspacePremium,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = TTColor.Gold
                )
            }
            Text(
                text = effort.name,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = timeFormatter.format(effort.elapsedTimeSec.toLong()),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
internal fun BestEffortRow(
    effort: StravaBestEffort,
    timeFormatter: TimeFormatter = remember { TimeFormatter() }
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = effort.name, style = MaterialTheme.typography.bodyMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (effort.prRank != null) {
                RankBadge(effort.prRank)
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = timeFormatter.format(effort.elapsedTimeSec.toLong()),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
internal fun SegmentEffortRow(
    effort: StravaSegmentEffort,
    isStarred: Boolean = false,
    timeFormatter: TimeFormatter = remember { TimeFormatter() }
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isStarred) {
                Icon(
                    imageVector = Icons.Default.Star,
                    contentDescription = null,
                    modifier = Modifier
                        .size(16.dp)
                        .padding(end = 4.dp),
                    tint = TTColor.Gold
                )
            }
            Text(
                text = effort.name,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            effort.komRank?.let { rank ->
                OverallRankBadge(rank)
                Spacer(Modifier.width(8.dp))
            }

            effort.prRank?.let { rank ->
                RankBadge(rank)
                Spacer(Modifier.width(8.dp))
            }

            Text(
                text = timeFormatter.format(effort.elapsedTimeSec.toLong()),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OverallRankBadge(rank: Int) {
    val color = when (rank) {
        PODIUM_GOLD_RANK -> TTColor.Gold
        PODIUM_SILVER_RANK -> TTColor.Silver
        PODIUM_BRONZE_RANK -> TTColor.Bronze
        else -> MaterialTheme.colorScheme.tertiary
    }

    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(),
        tooltip = {
            PlainTooltip {
                Text(
                    if (rank == PODIUM_GOLD_RANK) {
                        stringResource(R.string.strava_kom_description)
                    } else {
                        stringResource(R.string.strava_overall_rank_description, rank)
                    }
                )
            }
        },
        state = rememberTooltipState()
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (rank <= PODIUM_BRONZE_RANK) {
                Icon(
                    painter = safePainterResource(R.drawable.ic_crown),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = color
                )
                Spacer(Modifier.width(2.dp))
            }

            Text(
                text = if (rank == PODIUM_GOLD_RANK) {
                    stringResource(R.string.strava_kom_short)
                } else {
                    stringResource(R.string.strava_rank_format, rank)
                },
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.ExtraBold,
                color = color
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RankBadge(rank: Int) {
    val color = when (rank) {
        PODIUM_GOLD_RANK -> TTColor.Gold
        PODIUM_SILVER_RANK -> TTColor.Silver
        PODIUM_BRONZE_RANK -> TTColor.Bronze
        else -> MaterialTheme.colorScheme.primary
    }

    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(),
        tooltip = {
            PlainTooltip {
                Text(stringResource(R.string.strava_pr_description, rank))
            }
        },
        state = rememberTooltipState()
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Default.WorkspacePremium,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = color
            )
            Spacer(Modifier.width(2.dp))
            Text(
                text = stringResource(R.string.strava_pr_rank_format, rank),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.ExtraBold,
                color = color
            )
        }
    }
}
