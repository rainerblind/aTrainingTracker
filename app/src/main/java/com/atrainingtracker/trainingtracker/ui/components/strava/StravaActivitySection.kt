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

import android.content.res.Configuration
import android.database.sqlite.SQLiteException
import android.util.Log
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.sensor.formater.TimeFormatter
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaHelper
import com.atrainingtracker.trainingtracker.segments.SegmentsRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.StravaActivityParser
import com.atrainingtracker.trainingtracker.ui.aftermath.StravaBestEffort
import com.atrainingtracker.trainingtracker.ui.aftermath.StravaSegmentEffort
import com.atrainingtracker.trainingtracker.ui.aftermath.effectiveDistanceMeters
import com.atrainingtracker.trainingtracker.ui.aftermath.isHighlight
import com.atrainingtracker.trainingtracker.ui.aftermath.isMileEffort
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.safePainterResource
import java.util.Locale

private const val STRAVA_SECTION_LOG_TAG = "StravaActivitySection"
private const val COLLAPSIBLE_SEGMENTS_THRESHOLD = 4

@Composable
fun StravaActivitySection(
    rawActivityJson: String?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activity = remember(rawActivityJson) {
        StravaActivityParser.parse(rawActivityJson)
    } ?: return
    val (starredIds, starredNames) = rememberStarredStravaSegments(context)
    val isMetric = resolveIsMetricUnit()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable(enabled = activity.id != null) {
                activity.id?.let { StravaHelper.openActivity(context, it) }
            }
            .padding(horizontal = 12.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        StravaHeaderRow()
        val timeFormatter = remember { TimeFormatter() }
        val newPrEfforts = remember(activity.segmentEfforts) {
            activity.segmentEfforts.filter { it.prRank == 1 || it.komRank == 1 }
        }
        if (newPrEfforts.isNotEmpty()) {
            SegmentPrCelebrationBanner(newPrEfforts, timeFormatter = timeFormatter)
        }
        if (activity.segmentEfforts.isEmpty() && activity.bestEfforts.isEmpty()) {
            Text(
                text = stringResource(R.string.strava_uploaded_no_records),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (activity.bestEfforts.isNotEmpty()) {
            StravaBestEffortsBlock(
                bestEfforts = activity.bestEfforts,
                isMetric = isMetric,
                timeFormatter = timeFormatter
            )
        }
        if (activity.segmentEfforts.isNotEmpty()) {
            StravaSegmentEffortsBlock(
                segmentEfforts = activity.segmentEfforts,
                starredIds = starredIds,
                starredNames = starredNames,
                timeFormatter = timeFormatter
            )
        }
        PoweredByStrava(
            height = 16.dp,
            modifier = Modifier
                .align(Alignment.End)
                .padding(top = 4.dp)
        )
    }
}

@Composable
private fun rememberStarredStravaSegments(
    context: android.content.Context
): Pair<Set<Long>, Set<String>> {
    val starredState = produceState(
        initialValue = Pair(emptySet<Long>(), emptySet<String>()),
        key1 = context
    ) {
        value = try {
            val summaries = SegmentsRepository.getInstance(context).getAllSegmentSummaries()
            Pair(
                summaries.map { it.stravaId }.toSet(),
                summaries.map { it.name.trim().lowercase(Locale.ROOT) }.toSet()
            )
        } catch (e: SQLiteException) {
            Log.w(STRAVA_SECTION_LOG_TAG, "Failed to load starred Strava segments", e)
            Pair(emptySet(), emptySet())
        } catch (e: IllegalStateException) {
            Log.w(STRAVA_SECTION_LOG_TAG, "SegmentsRepository unavailable", e)
            Pair(emptySet(), emptySet())
        }
    }
    return starredState.value
}

@Composable
private fun StravaHeaderRow() {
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
}

@Composable
private fun StravaBestEffortsBlock(
    bestEfforts: List<StravaBestEffort>,
    isMetric: Boolean,
    timeFormatter: TimeFormatter
) {
    val prCount = bestEfforts.count { it.prRank != null }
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

    val reducedBestEfforts = remember(bestEfforts, isMetric) {
        computeReducedBestEfforts(bestEfforts, isMetric)
    }
    val totalBestEfforts = bestEfforts.size
    val isCollapsible = totalBestEfforts > reducedBestEfforts.size
    var isExpanded by rememberSaveable { mutableStateOf(false) }
    val displayedBestEfforts = if (!isCollapsible || isExpanded) bestEfforts else reducedBestEfforts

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
        StravaExpandToggleButton(text = buttonText, onClick = { isExpanded = !isExpanded })
    }
}

private fun resolveIsMetricUnit(): Boolean = try {
    TrainingApplication.getUnit() == MyUnits.METRIC
} catch (_: IllegalStateException) {
    true
} catch (_: NullPointerException) {
    true
}

private fun computeReducedBestEfforts(
    bestEfforts: List<StravaBestEffort>,
    isMetric: Boolean
): List<StravaBestEffort> {
    val eligibleEfforts = if (isMetric) {
        bestEfforts.filter { !it.isMileEffort }.ifEmpty { bestEfforts }
    } else {
        bestEfforts
    }
    val longestEffort = eligibleEfforts.maxByOrNull { it.effectiveDistanceMeters } ?: eligibleEfforts.lastOrNull()
    return eligibleEfforts.filter { effort -> effort.isHighlight || effort == longestEffort }
}

private fun isEffortMatchedInStarred(
    effort: StravaSegmentEffort,
    starredIds: Set<Long>,
    starredNames: Set<String>
): Boolean = (effort.segmentId != null && starredIds.contains(effort.segmentId)) ||
    starredNames.contains(effort.name.trim().lowercase(Locale.ROOT))

@Composable
private fun StravaSegmentEffortsBlock(
    segmentEfforts: List<StravaSegmentEffort>,
    starredIds: Set<Long>,
    starredNames: Set<String>,
    timeFormatter: TimeFormatter
) {
    val prCount = segmentEfforts.count { it.prRank != null }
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

    val totalSegments = segmentEfforts.size
    val highlightEfforts = remember(segmentEfforts, starredIds, starredNames) {
        segmentEfforts.filter { effort ->
            effort.isHighlight || isEffortMatchedInStarred(effort, starredIds, starredNames)
        }
    }
    val isCollapsible = totalSegments > COLLAPSIBLE_SEGMENTS_THRESHOLD &&
        totalSegments > highlightEfforts.size
    var isExpanded by rememberSaveable { mutableStateOf(false) }
    val displayedSegments = if (!isCollapsible || isExpanded) segmentEfforts else highlightEfforts

    if (!isExpanded && isCollapsible && highlightEfforts.isEmpty()) {
        Text(
            text = stringResource(R.string.strava_no_highlights),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    displayedSegments.forEach { effort ->
        SegmentEffortRow(
            effort = effort,
            isStarred = effort.isStarred || isEffortMatchedInStarred(effort, starredIds, starredNames),
            timeFormatter = timeFormatter
        )
    }

    if (isCollapsible) {
        val hiddenCount = totalSegments - displayedSegments.size
        val buttonText = if (!isExpanded) {
            stringResource(R.string.strava_show_all_segments_format, totalSegments, hiddenCount)
        } else {
            stringResource(R.string.strava_show_less_segments_format, highlightEfforts.size)
        }
        StravaExpandToggleButton(text = buttonText, onClick = { isExpanded = !isExpanded })
    }
}

@Composable
private fun StravaExpandToggleButton(
    text: String,
    onClick: () -> Unit
) {
    TextButton(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold
        )
    }
}

@Preview(name = "Strava PRs - Light", showBackground = true)
@Preview(name = "Strava PRs - Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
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

    ATrainingTrackerTheme(setWindowColors = false) {
        StravaActivitySection(rawActivityJson = dummyJson)
    }
}

@Preview(name = "Strava Top 10 - Light", showBackground = true)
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

    ATrainingTrackerTheme(setWindowColors = false) {
        StravaActivitySection(rawActivityJson = dummyJson)
    }
}

@Preview(name = "Strava No PRs - Light", showBackground = true)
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

    ATrainingTrackerTheme(setWindowColors = false) {
        StravaActivitySection(rawActivityJson = dummyJson)
    }
}

@Preview(name = "Strava Empty - Light", showBackground = true)
@Composable
private fun PreviewStravaActivitySectionNoSegments() {
    val dummyJson = """
        {
          "id": 123456789,
          "segment_efforts": [],
          "best_efforts": []
        }
    """.trimIndent()

    ATrainingTrackerTheme(setWindowColors = false) {
        StravaActivitySection(rawActivityJson = dummyJson)
    }
}
