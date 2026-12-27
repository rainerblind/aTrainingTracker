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
 */

package com.atrainingtracker.trainingtracker.ui.components.strava

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import com.atrainingtracker.trainingtracker.ui.theme.safePainterResource
import com.atrainingtracker.banalservice.sensor.formater.TimeFormatter
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaHelper
import com.atrainingtracker.trainingtracker.segments.SegmentsRepository
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import com.atrainingtracker.trainingtracker.ui.aftermath.StravaActivity
import com.atrainingtracker.trainingtracker.ui.aftermath.StravaActivityParser
import com.atrainingtracker.trainingtracker.ui.aftermath.StravaBestEffort
import com.atrainingtracker.trainingtracker.ui.aftermath.StravaSegmentEffort
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.ui.aftermath.effectiveDistanceMeters
import com.atrainingtracker.trainingtracker.ui.aftermath.isHighlight
import com.atrainingtracker.trainingtracker.ui.aftermath.isMileEffort

@Composable
fun StravaActivitySection(
    rawActivityJson: String?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activity = remember(rawActivityJson) {
        StravaActivityParser.parse(rawActivityJson)
    } ?: return

    val starredState = androidx.compose.runtime.produceState(
        initialValue = Pair(emptySet<Long>(), emptySet<String>()),
        key1 = context
    ) {
        value = try {
            val summaries = SegmentsRepository.getInstance(context).getAllSegmentSummaries()
            Pair(
                summaries.map { it.stravaId }.toSet(),
                summaries.map { it.name.trim().lowercase() }.toSet()
            )
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Pair(emptySet<Long>(), emptySet<String>())
        }
    }
    val (starredIds, starredNames) = starredState.value

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable(enabled = activity.id != null) {
                activity.id?.let { StravaHelper.openActivity(context, it) }
            }
            .padding(horizontal = 12.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // --- Header Row ---
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painter = safePainterResource(R.drawable.logo_square_strava),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = Color.Unspecified
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.strava_results_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        val timeFormatter = remember { TimeFormatter() }

        // --- ATT-912 / REQ-EXP-010: Celebration Banner for new Personal Bests (PR #1 / KOM) ---
        val newPrEfforts = remember(activity.segmentEfforts) {
            activity.segmentEfforts.filter { it.prRank == 1 || it.komRank == 1 }
        }
        if (newPrEfforts.isNotEmpty()) {
            SegmentPrCelebrationBanner(newPrEfforts, timeFormatter = timeFormatter)
        }

        // --- Status message if no efforts/segments are available ---
        if (activity.segmentEfforts.isEmpty() && activity.bestEfforts.isEmpty()) {
            Text(
                text = stringResource(R.string.strava_uploaded_no_records),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // --- Best Efforts (e.g. for runs) ---
        if (activity.bestEfforts.isNotEmpty()) {
            val prCount = activity.bestEfforts.count { it.prRank != null }
            val bestEffortsTitle = if (prCount > 0) {
                pluralStringResource(R.plurals.strava_best_efforts_with_prs_format, prCount, prCount)
            } else {
                stringResource(R.string.strava_best_efforts)
            }
            Text(
                text = bestEffortsTitle,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.secondary
            )

            val isMetric = try {
                TrainingApplication.getUnit() == MyUnits.METRIC
            } catch (_: Exception) {
                true
            }

            val totalBestEfforts = activity.bestEfforts.size
            val eligibleEfforts = remember(activity.bestEfforts, isMetric) {
                if (isMetric) {
                    val nonMiles = activity.bestEfforts.filter { !it.isMileEffort }
                    if (nonMiles.isNotEmpty()) nonMiles else activity.bestEfforts
                } else {
                    activity.bestEfforts
                }
            }

            val longestEffort = remember(eligibleEfforts) {
                eligibleEfforts.maxByOrNull { it.effectiveDistanceMeters } ?: eligibleEfforts.lastOrNull()
            }

            val reducedBestEfforts = remember(eligibleEfforts, longestEffort) {
                eligibleEfforts.filter { effort ->
                    effort.isHighlight || effort == longestEffort
                }
            }

            val isCollapsible = totalBestEfforts > reducedBestEfforts.size
            var isExpanded by rememberSaveable { mutableStateOf(false) }

            val displayedBestEfforts = if (!isCollapsible || isExpanded) {
                activity.bestEfforts
            } else {
                reducedBestEfforts
            }

            displayedBestEfforts.forEach { effort ->
                BestEffortRow(effort = effort, timeFormatter = timeFormatter)
            }

            if (isCollapsible) {
                val hiddenCount = totalBestEfforts - displayedBestEfforts.size
                val buttonText = if (!isExpanded) {
                    stringResource(R.string.strava_show_all_best_efforts_format, totalBestEfforts, hiddenCount)
                } else {
                    stringResource(R.string.strava_show_less_best_efforts_format, reducedBestEfforts.size)
                }

                TextButton(
                    onClick = { isExpanded = !isExpanded },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp)
                ) {
                    Text(
                        text = buttonText,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // --- Segment Efforts ---
        if (activity.segmentEfforts.isNotEmpty()) {
            val prCount = activity.segmentEfforts.count { it.prRank != null }
            val segmentTitle = if (prCount > 0) {
                pluralStringResource(R.plurals.strava_segments_with_prs_format, prCount, prCount)
            } else {
                stringResource(R.string.strava_segments_title)
            }
            Text(
                text = segmentTitle,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.secondary
            )

            val totalSegments = activity.segmentEfforts.size
            val highlightEfforts = remember(activity.segmentEfforts, starredIds, starredNames) {
                activity.segmentEfforts.filter { effort ->
                    effort.isHighlight ||
                        (effort.segmentId != null && starredIds.contains(effort.segmentId)) ||
                        starredNames.contains(effort.name.trim().lowercase())
                }
            }
            val isCollapsible = totalSegments > 4 && totalSegments > highlightEfforts.size
            var isExpanded by rememberSaveable { mutableStateOf(false) }

            val displayedSegments = if (!isCollapsible || isExpanded) {
                activity.segmentEfforts
            } else {
                highlightEfforts
            }

            if (!isExpanded && isCollapsible && highlightEfforts.isEmpty()) {
                Text(
                    text = stringResource(R.string.strava_no_highlights),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            displayedSegments.forEach { effort ->
                val isEffortStarred = effort.isStarred ||
                    (effort.segmentId != null && starredIds.contains(effort.segmentId)) ||
                    starredNames.contains(effort.name.trim().lowercase())
                SegmentEffortRow(effort = effort, isStarred = isEffortStarred, timeFormatter = timeFormatter)
            }

            if (isCollapsible) {
                val hiddenCount = totalSegments - displayedSegments.size
                val buttonText = if (!isExpanded) {
                    stringResource(R.string.strava_show_all_segments_format, totalSegments, hiddenCount)
                } else {
                    stringResource(R.string.strava_show_less_segments_format, highlightEfforts.size)
                }

                TextButton(
                    onClick = { isExpanded = !isExpanded },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp)
                ) {
                    Text(
                        text = buttonText,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // --- Mandatory Branding ---
        PoweredByStrava(
            height = 16.dp,
            modifier = Modifier.align(Alignment.End).padding(top = 4.dp)
        )
    }
}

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
    val tf = timeFormatter
    val title = if (efforts.size == 1) {
        stringResource(R.string.strava_new_pr_banner_title_single)
    } else {
        stringResource(R.string.strava_new_pr_banner_title_multiple, efforts.size)
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = TTColor.Gold.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, TTColor.Gold.copy(alpha = 0.45f))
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
                        if (effort.komRank == 1) {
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
                        text = tf.format(effort.elapsedTimeSec.toLong()),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun BestEffortRow(
    effort: StravaBestEffort,
    timeFormatter: TimeFormatter = remember { TimeFormatter() }
) {
    val tf = timeFormatter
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
                text = tf.format(effort.elapsedTimeSec.toLong()),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SegmentEffortRow(
    effort: StravaSegmentEffort,
    isStarred: Boolean = false,
    timeFormatter: TimeFormatter = remember { TimeFormatter() }
) {
    val tf = timeFormatter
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
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Overall Rank (KOM / Top 10)
            effort.komRank?.let { rank ->
                OverallRankBadge(rank)
                Spacer(Modifier.width(8.dp))
            }
            
            // Personal Record Rank
            effort.prRank?.let { rank ->
                RankBadge(rank)
                Spacer(Modifier.width(8.dp))
            }

            Text(
                text = tf.format(effort.elapsedTimeSec.toLong()),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OverallRankBadge(rank: Int) {
    val color = when (rank) {
        1 -> TTColor.Gold
        2 -> TTColor.Silver
        3 -> TTColor.Bronze
        else -> MaterialTheme.colorScheme.tertiary
    }
    
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(),
        tooltip = {
            PlainTooltip {
                Text(
                    if (rank == 1) stringResource(R.string.strava_kom_description)
                    else stringResource(R.string.strava_overall_rank_description, rank)
                )
            }
        },
        state = rememberTooltipState()
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (rank <= 3) {
                Icon(
                    painter = safePainterResource(R.drawable.ic_crown),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = color
                )
                Spacer(Modifier.width(2.dp))
            }
            
            Text(
                text = if (rank == 1) {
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
private fun RankBadge(rank: Int) {
    val color = when (rank) {
        1 -> TTColor.Gold
        2 -> TTColor.Silver
        3 -> TTColor.Bronze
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

@Preview(showBackground = true)
@Composable
private fun PreviewStravaActivitySection() {
    val dummyJson = """
        {
          "id": 123456789,
          "segment_efforts": [
            { "name": "Alpe d'Huez", "elapsed_time": 3600, "pr_rank": 1, "kom_rank": 1 },
            { "name": "Col du Galibier", "elapsed_time": 4800, "pr_rank": 2, "kom_rank": 3},
            { "name": "Flat Sprint", "elapsed_time": 120 }
          ],
          "best_efforts": [
            { "name": "5k", "elapsed_time": 1200, "pr_rank": 1 },
            { "name": "10k", "elapsed_time": 2500 }
          ]
        }
    """.trimIndent()

    MaterialTheme {
        StravaActivitySection(rawActivityJson = dummyJson)
    }
}

@Preview(showBackground = true)
@Composable
private fun PreviewStravaActivitySection2() {
    val dummyJson = """
        {
          "id": 987654321,
          "segment_efforts": [
            { "name": "Alpe d'Huez", "elapsed_time": 3600, "pr_rank": 1, "kom_rank": 7 },
            { "name": "Col du Galibier", "elapsed_time": 4800, "pr_rank": 2 },
            { "name": "Flat Sprint", "elapsed_time": 120 }
          ],
          "best_efforts": [
            { "name": "5k", "elapsed_time": 1200, "pr_rank": 1 },
            { "name": "10k", "elapsed_time": 2500, "pr_rank": 3 }
          ]
        }
    """.trimIndent()

    MaterialTheme {
        StravaActivitySection(rawActivityJson = dummyJson)
    }
}

@Preview(showBackground = true)
@Composable
private fun PreviewStravaActivitySectionNoPRs() {
    val dummyJson = """
        {
          "id": 123456789,
          "segment_efforts": [
            { "name": "Local Hill", "elapsed_time": 300 }
          ],
          "best_efforts": []
        }
    """.trimIndent()

    MaterialTheme {
        StravaActivitySection(rawActivityJson = dummyJson)
    }
}

@Preview(showBackground = true)
@Composable
private fun PreviewStravaActivitySectionNoSegments() {
    val dummyJson = """
        {
          "id": 123456789,
          "segment_efforts": [],
          "best_efforts": []
        }
    """.trimIndent()

    MaterialTheme {
        StravaActivitySection(rawActivityJson = dummyJson)
    }
}
