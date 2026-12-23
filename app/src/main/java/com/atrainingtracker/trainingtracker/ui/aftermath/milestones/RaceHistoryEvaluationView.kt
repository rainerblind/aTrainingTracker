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

package com.atrainingtracker.trainingtracker.ui.aftermath.milestones

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceDistanceCategory
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceResult
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceSportType
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.TriathlonSplitsDisplayStrip
import com.atrainingtracker.trainingtracker.ui.components.EmptyStatePlaceholder
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import java.util.Locale

/**
 * Binary Material 3 segmented switcher mounted inside the **Races** tab header extension slot
 * (`REQ-REV-019.2`, `REQ-REV-020.1`, `Design Guidelines §1.1`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RacesSubViewSwitcher(
    selected: RacesSubView,
    onSelect: (RacesSubView) -> Unit,
    modifier: Modifier = Modifier
) {
    val segmentedColors = SegmentedButtonDefaults.colors(
        activeContainerColor = MaterialTheme.colorScheme.primaryContainer,
        activeContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        inactiveContainerColor = MaterialTheme.colorScheme.surface,
        inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        activeBorderColor = MaterialTheme.colorScheme.outlineVariant,
        inactiveBorderColor = MaterialTheme.colorScheme.outlineVariant
    )
    SingleChoiceSegmentedButtonRow(
        modifier = modifier
            .fillMaxWidth()
            .height(36.dp)
            .testTag(RaceHistoryTestTags.SUBVIEW_SWITCHER)
    ) {
        SegmentedButton(
            selected = selected == RacesSubView.LIST,
            onClick = { onSelect(RacesSubView.LIST) },
            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
            colors = segmentedColors,
            icon = {},
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            modifier = Modifier.testTag(RaceHistoryTestTags.SUBVIEW_LIST)
        ) {
            Text(
                text = stringResource(R.string.race_history_view_list),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
        SegmentedButton(
            selected = selected == RacesSubView.HISTORY,
            onClick = { onSelect(RacesSubView.HISTORY) },
            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
            colors = segmentedColors,
            icon = {},
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            modifier = Modifier.testTag(RaceHistoryTestTags.SUBVIEW_HISTORY)
        ) {
            Text(
                text = stringResource(R.string.race_history_view_trends),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Full Race History Evaluation view rendered inside the **Races** tab when [RacesSubView.HISTORY]
 * is active (`REQ-REV-020`, `ATT-9027`).
 */
@Composable
fun RaceHistoryEvaluationContent(
    raceResults: List<RaceResult>,
    workouts: List<WorkoutData>,
    onOpenWorkout: (Long) -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    topContentPadding: Dp = 12.dp,
    bottomContentPadding: Dp = 24.dp,
    headerExtensionSlot: (@Composable () -> Unit)? = null,
    onEditStandaloneRace: ((RaceResult) -> Unit)? = null,
    onDeleteStandaloneRace: ((RaceResult) -> Unit)? = null,
    unit: MyUnits = remember { runCatching { TrainingApplication.getUnit() }.getOrDefault(MyUnits.METRIC) },
    locale: Locale = Locale.getDefault()
) {
    val standaloneResultsById = remember(raceResults) {
        raceResults.filter { it.workoutId == null && it.id > 0L }.associateBy { it.id }
    }
    var selectedSportName by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedBucketName by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedCustomDistanceKey by rememberSaveable { mutableStateOf<String?>(null) }
    var placementModeOverrideName by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedTriathlonDisciplineName by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedEntryKey by rememberSaveable { mutableStateOf<String?>(null) }

    val requestedSport = resolveSavedRaceSport(selectedSportName)
    val requestedBucket = resolveSavedDistanceBucket(selectedBucketName)
    val requestedPlacementMode = resolveSavedPlacementMode(placementModeOverrideName)
    val requestedTriathlonDiscipline = resolveSavedTriathlonDiscipline(selectedTriathlonDisciplineName)
    val evaluation = remember(
        raceResults, workouts, requestedSport, requestedBucket,
        selectedCustomDistanceKey, requestedPlacementMode, requestedTriathlonDiscipline, unit, locale
    ) {
        RaceHistoryEvaluator.evaluate(
            raceResults, workouts, requestedSport, requestedBucket,
            selectedCustomDistanceKey, requestedPlacementMode, unit, locale, requestedTriathlonDiscipline
        )
    }

    RaceHistoryEvaluationList(
        evaluation = evaluation,
        standaloneResultsById = standaloneResultsById,
        placementMode = evaluation.placementSeries.mode,
        selectedEntryKey = selectedEntryKey,
        locale = locale,
        listState = listState,
        topContentPadding = topContentPadding,
        bottomContentPadding = bottomContentPadding,
        headerExtensionSlot = headerExtensionSlot,
        onSelectSport = { sport ->
            selectedSportName = sport.storageKey; selectedBucketName = null
            selectedCustomDistanceKey = null; placementModeOverrideName = null
            selectedTriathlonDisciplineName = null; selectedEntryKey = null
        },
        onSelectBucket = { bucket ->
            selectedBucketName = bucket.name; selectedCustomDistanceKey = null
            placementModeOverrideName = null; selectedTriathlonDisciplineName = null; selectedEntryKey = null
        },
        onSelectCustomDistance = { key ->
            selectedCustomDistanceKey = key; placementModeOverrideName = null
            selectedTriathlonDisciplineName = null; selectedEntryKey = null
        },
        onPlacementModeChange = { mode -> placementModeOverrideName = mode.name },
        onSelectTriathlonDiscipline = { discipline ->
            selectedTriathlonDisciplineName = discipline.name
            selectedEntryKey = null
        },
        onSelectEntry = { key -> selectedEntryKey = key },
        onOpenWorkout = onOpenWorkout,
        onEditStandaloneRace = onEditStandaloneRace,
        onDeleteStandaloneRace = onDeleteStandaloneRace,
        modifier = modifier
    )
}

private fun resolveSavedRaceSport(name: String?): RaceSportType? =
    name?.let { n -> RaceSportType.entries.firstOrNull { it.name == n || it.storageKey == n } }

private fun resolveSavedDistanceBucket(name: String?): RaceDistanceBucket? =
    name?.let { n -> RaceDistanceBucket.entries.firstOrNull { it.name == n } }

private fun resolveSavedPlacementMode(name: String?): RacePlacementMode? =
    name?.let { n -> RacePlacementMode.entries.firstOrNull { it.name == n } }

private fun resolveSavedTriathlonDiscipline(name: String?): TriathlonTrendDiscipline =
    name?.let { n -> TriathlonTrendDiscipline.entries.firstOrNull { it.name == n || it.key == n } }
        ?: TriathlonTrendDiscipline.TOTAL

@Suppress("LongParameterList", "LongMethod")
@Composable
private fun RaceHistoryEvaluationList(
    evaluation: RaceHistoryEvaluation,
    standaloneResultsById: Map<Long, RaceResult>,
    placementMode: RacePlacementMode,
    selectedEntryKey: String?,
    locale: Locale,
    listState: LazyListState,
    topContentPadding: Dp,
    bottomContentPadding: Dp,
    headerExtensionSlot: (@Composable () -> Unit)?,
    onSelectSport: (RaceSportType) -> Unit,
    onSelectBucket: (RaceDistanceBucket) -> Unit,
    onSelectCustomDistance: (String?) -> Unit,
    onPlacementModeChange: (RacePlacementMode) -> Unit,
    onSelectTriathlonDiscipline: (TriathlonTrendDiscipline) -> Unit,
    onSelectEntry: (String) -> Unit,
    onOpenWorkout: (Long) -> Unit,
    onEditStandaloneRace: ((RaceResult) -> Unit)?,
    onDeleteStandaloneRace: ((RaceResult) -> Unit)?,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .testTag(RaceHistoryTestTags.CONTENT),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = topContentPadding,
            bottom = bottomContentPadding
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (headerExtensionSlot != null) {
            item(key = "history_extension_slot") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(MilestoneTestTags.RACES_EXTENSION_SLOT)
                ) {
                    headerExtensionSlot()
                }
            }
        }

        if (evaluation.allActiveEntries.isEmpty()) {
            item(key = "race_history_empty") {
                EmptyStatePlaceholder(
                    message = stringResource(R.string.race_history_empty_title),
                    hint = stringResource(R.string.race_history_empty_hint),
                    icon = Icons.Filled.EmojiEvents,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp)
                        .testTag(RaceHistoryTestTags.EMPTY_STATE)
                )
            }
            return@LazyColumn
        }

        item(key = "career_summary") {
            RaceCareerSummaryCard(
                summary = evaluation.careerSummary,
                onPrClick = onOpenWorkout,
                showSportScope = evaluation.availableSports.size > 1
            )
        }

        item(key = "sport_and_distance_filters") {
            RaceHistoryFilterControls(
                availableSports = evaluation.availableSports,
                selectedSport = evaluation.selectedSport,
                onSelectSport = onSelectSport,
                availableBuckets = evaluation.availableBuckets,
                selectedBucket = evaluation.selectedBucket,
                onSelectBucket = onSelectBucket,
                customDistanceOptions = evaluation.customDistanceOptions,
                selectedCustomDistanceKey = evaluation.selectedCustomDistanceKey,
                onSelectCustomDistance = onSelectCustomDistance
            )
        }

        if (evaluation.filteredEntries.isEmpty()) {
            item(key = "race_history_empty_filter") {
                EmptyStatePlaceholder(
                    message = stringResource(R.string.race_history_empty_filter_title),
                    hint = stringResource(R.string.race_history_empty_filter_hint),
                    icon = Icons.Filled.EmojiEvents,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp)
                        .testTag(RaceHistoryTestTags.EMPTY_FILTER_STATE)
                )
            }
            return@LazyColumn
        }

        item(key = "performance_chart") {
            RacePerformanceTrendChartCard(
                series = evaluation.performanceSeries,
                selectedEntryKey = selectedEntryKey,
                onSelectEntry = { entry -> onSelectEntry(entry.entryKey) },
                onOpenWorkout = onOpenWorkout,
                supportsTriathlonSplitTrends = evaluation.supportsTriathlonSplitTrends,
                selectedTriathlonDiscipline = evaluation.selectedTriathlonDiscipline,
                onSelectTriathlonDiscipline = onSelectTriathlonDiscipline,
                locale = locale
            )
        }

        item(key = "placement_chart") {
            RacePlacementTrendChartCard(
                series = evaluation.placementSeries,
                placementMode = placementMode,
                onPlacementModeChange = onPlacementModeChange,
                selectedEntryKey = selectedEntryKey,
                onSelectEntry = { entry -> onSelectEntry(entry.entryKey) },
                onOpenWorkout = onOpenWorkout,
                locale = locale
            )
        }

        item(key = "entries_header") {
            Text(
                text = stringResource(R.string.race_history_entries_title, evaluation.filteredEntries.size),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        items(items = evaluation.filteredEntries, key = { it.entryKey }) { entry ->
            val standaloneResult = if (entry.workoutId == null) {
                standaloneResultsById[entry.raceResultId]
            } else {
                null
            }
            EvaluatedRaceEntryCard(
                entry = entry,
                isSelected = entry.entryKey == selectedEntryKey,
                onClick = {
                    onSelectEntry(entry.entryKey)
                    entry.workoutId?.let(onOpenWorkout)
                },
                onEditStandalone = standaloneResult?.let { target ->
                    onEditStandaloneRace?.let { cb -> { cb(target) } }
                },
                onDeleteStandalone = standaloneResult?.let { target ->
                    onDeleteStandaloneRace?.let { cb -> { cb(target) } }
                }
            )
        }

        item(key = "history_bottom_spacer") {
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

/**
 * Sport-scoped Career Race Summary header displaying active-sport race total, non-zero podium
 * counts (or best finishes / season span when `podiums == 0`), and Personal Bests per standard
 * distance (`REQ-REV-020.1.2`, `ATT-10737`).
 */
@Composable
fun RaceCareerSummaryCard(
    summary: RaceCareerSummary,
    onPrClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
    showSportScope: Boolean = false
) {
    val journeyPalette = TTColor.resolveSportingJourneyPalette(MaterialTheme.colorScheme)
    val baseTitle = stringResource(R.string.race_history_career_title)
    val headerTitle = if (showSportScope && summary.selectedSport != null) {
        "$baseTitle · ${stringResource(sportTypeLabelRes(summary.selectedSport))}"
    } else {
        baseTitle
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(RaceHistoryTestTags.CAREER_SUMMARY),
        shape = RoundedCornerShape(12.dp),
        color = journeyPalette.accentContainer,
        contentColor = journeyPalette.onAccentContainer,
        border = BorderStroke(1.dp, journeyPalette.accent.copy(alpha = 0.35f)),
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            RaceCareerSummaryHeaderRow(
                title = headerTitle,
                accentColor = journeyPalette.accent,
                contentColor = journeyPalette.onAccentContainer
            )
            HorizontalDivider(color = journeyPalette.accent.copy(alpha = 0.22f))
            RaceCareerSummaryMetricsRow(
                summary = summary,
                contentColor = journeyPalette.onAccentContainer
            )
            if (summary.standardPrs.isNotEmpty()) {
                HorizontalDivider(color = journeyPalette.accent.copy(alpha = 0.2f))
                RaceCareerStandardPrsSection(
                    standardPrs = summary.standardPrs,
                    contentColor = journeyPalette.onAccentContainer,
                    onPrClick = onPrClick
                )
            }
        }
    }
}

@Composable
private fun RaceCareerSummaryHeaderRow(
    title: String,
    accentColor: Color,
    contentColor: Color
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.Filled.EmojiEvents,
            contentDescription = null,
            tint = accentColor,
            modifier = Modifier.size(22.dp)
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RaceCareerStandardPrsSection(
    standardPrs: List<StandardDistancePr>,
    contentColor: Color,
    onPrClick: (Long) -> Unit
) {
    val epicColors = TTColor.epicBadgeColors()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = stringResource(R.string.race_history_prs_title),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = contentColor.copy(alpha = TTAlpha.Medium),
            maxLines = 1,
            softWrap = false
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            standardPrs.forEach { pr ->
                val linkedId = pr.workoutId
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = epicColors.container,
                    border = BorderStroke(0.75.dp, epicColors.accent.copy(alpha = 0.55f)),
                    modifier = if (linkedId != null) {
                        Modifier.clickable { onPrClick(linkedId) }
                    } else {
                        Modifier
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = stringResource(distanceBucketLabelRes(pr.bucket)),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = epicColors.onContainer,
                            maxLines = 1,
                            softWrap = false
                        )
                        Text(
                            text = pr.formattedTime,
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.Bold,
                            color = epicColors.onContainer,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

private const val MAX_CAREER_SUMMARY_METRICS = 3

private data class CareerSummaryMetricSpec(
    val label: String,
    val value: String,
    val tag: String? = null
)

@Composable
private fun buildCareerSummaryMetrics(summary: RaceCareerSummary): List<CareerSummaryMetricSpec> {
    val racesLabel = stringResource(R.string.race_history_total_races)
    val overallPodiumsLabel = stringResource(R.string.race_history_overall_podiums)
    val agPodiumsLabel = stringResource(R.string.race_history_ag_podiums)
    val bestFinishLabel = stringResource(R.string.race_history_best_finish)
    val bestAgLabel = stringResource(R.string.race_history_best_ag_finish)
    val seasonsLabel = stringResource(R.string.race_history_seasons)
    val bestFinishValue = summary.bestOverallPercentilePct?.let {
        stringResource(R.string.race_history_top_percent_format, it)
    } ?: summary.bestOverallPlace?.let {
        stringResource(R.string.race_history_rank_format, it)
    }
    val bestAgValue = summary.bestAgeGroupPlace?.let {
        stringResource(R.string.race_history_rank_format, it)
    }

    return buildList {
        add(CareerSummaryMetricSpec(label = racesLabel, value = summary.totalRaces.toString()))
        if (summary.overallPodiums > 0) {
            add(
                CareerSummaryMetricSpec(
                    label = overallPodiumsLabel,
                    value = summary.overallPodiums.toString(),
                    tag = RaceHistoryTestTags.CAREER_OVERALL_PODIUMS
                )
            )
        }
        if (summary.ageGroupPodiums > 0) {
            add(
                CareerSummaryMetricSpec(
                    label = agPodiumsLabel,
                    value = summary.ageGroupPodiums.toString(),
                    tag = RaceHistoryTestTags.CAREER_AG_PODIUMS
                )
            )
        }
        if (size == 1) {
            bestFinishValue?.let {
                add(CareerSummaryMetricSpec(bestFinishLabel, it, RaceHistoryTestTags.CAREER_BEST_FINISH))
            }
            bestAgValue?.let {
                add(CareerSummaryMetricSpec(bestAgLabel, it, RaceHistoryTestTags.CAREER_BEST_AG))
            }
        }
        if (size < MAX_CAREER_SUMMARY_METRICS && summary.seasonCount > 0) {
            add(
                CareerSummaryMetricSpec(
                    label = seasonsLabel,
                    value = summary.seasonCount.toString(),
                    tag = RaceHistoryTestTags.CAREER_SEASONS
                )
            )
        }
    }
}

@Composable
private fun RaceCareerSummaryMetricsRow(
    summary: RaceCareerSummary,
    contentColor: Color
) {
    val cells = buildCareerSummaryMetrics(summary)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        cells.forEach { cell ->
            CareerStatCell(
                label = cell.label,
                value = cell.value,
                contentColor = contentColor,
                modifier = Modifier
                    .weight(1f)
                    .then(if (cell.tag != null) Modifier.testTag(cell.tag) else Modifier)
            )
        }
    }
}

@Composable
private fun CareerStatCell(
    label: String,
    value: String,
    contentColor: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor.copy(alpha = TTAlpha.Medium),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            color = contentColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun RaceHistoryFilterControls(
    availableSports: List<RaceSportType>,
    selectedSport: RaceSportType,
    onSelectSport: (RaceSportType) -> Unit,
    availableBuckets: List<RaceDistanceBucket>,
    selectedBucket: RaceDistanceBucket,
    onSelectBucket: (RaceDistanceBucket) -> Unit,
    customDistanceOptions: List<CustomDistanceOption>,
    selectedCustomDistanceKey: String?,
    onSelectCustomDistance: (String?) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (availableSports.size > 1) {
            RaceHistorySportFilterRow(availableSports, selectedSport, onSelectSport)
        }
        if (availableBuckets.isNotEmpty()) {
            RaceHistoryBucketFilterRow(availableBuckets, selectedBucket, onSelectBucket)
        }
        if (selectedBucket == RaceDistanceBucket.CAT_CUSTOM && customDistanceOptions.size >= 2) {
            RaceHistoryCustomDistanceFilterRow(
                customDistanceOptions,
                selectedCustomDistanceKey,
                onSelectCustomDistance
            )
        }
    }
}

@Composable
private fun harmonizedRaceFilterChipColors() = FilterChipDefaults.filterChipColors(
    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
)

@Composable
private fun RaceHistorySportFilterRow(
    availableSports: List<RaceSportType>,
    selectedSport: RaceSportType,
    onSelectSport: (RaceSportType) -> Unit
) {
    val chipColors = harmonizedRaceFilterChipColors()
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        items(items = availableSports, key = { it.storageKey }) { sport ->
            FilterChip(
                selected = sport == selectedSport,
                onClick = { onSelectSport(sport) },
                label = {
                    Text(
                        text = stringResource(sportTypeLabelRes(sport)),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                colors = chipColors,
                modifier = Modifier.testTag(RaceHistoryTestTags.sportChip(sport.storageKey))
            )
        }
    }
}

@Composable
private fun RaceHistoryBucketFilterRow(
    availableBuckets: List<RaceDistanceBucket>,
    selectedBucket: RaceDistanceBucket,
    onSelectBucket: (RaceDistanceBucket) -> Unit
) {
    val chipColors = harmonizedRaceFilterChipColors()
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        items(items = availableBuckets, key = { it.name }) { bucket ->
            FilterChip(
                selected = bucket == selectedBucket,
                onClick = { onSelectBucket(bucket) },
                label = {
                    Text(
                        text = stringResource(distanceBucketLabelRes(bucket)),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                colors = chipColors,
                modifier = Modifier.testTag(RaceHistoryTestTags.distanceChip(bucket.categoryKey))
            )
        }
    }
}

@Composable
private fun RaceHistoryCustomDistanceFilterRow(
    customDistanceOptions: List<CustomDistanceOption>,
    selectedCustomDistanceKey: String?,
    onSelectCustomDistance: (String?) -> Unit
) {
    val chipColors = harmonizedRaceFilterChipColors()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(RaceHistoryTestTags.CUSTOM_DISTANCE_FILTER_ROW),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = stringResource(R.string.race_history_custom_distance_filter_label),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false
        )
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            item(key = "custom_all") {
                FilterChip(
                    selected = selectedCustomDistanceKey == null,
                    onClick = { onSelectCustomDistance(null) },
                    label = {
                        Text(
                            text = stringResource(R.string.race_history_custom_distance_all),
                            maxLines = 1,
                            softWrap = false
                        )
                    },
                    colors = chipColors,
                    modifier = Modifier.testTag(RaceHistoryTestTags.CUSTOM_DISTANCE_ALL_CHIP)
                )
            }
            items(items = customDistanceOptions, key = { it.key }) { option ->
                FilterChip(
                    selected = selectedCustomDistanceKey == option.key,
                    onClick = { onSelectCustomDistance(option.key) },
                    label = {
                        Text(
                            text = "${option.label} (${option.count})",
                            maxLines = 1,
                            softWrap = false
                        )
                    },
                    colors = chipColors,
                    modifier = Modifier.testTag(RaceHistoryTestTags.customDistanceChip(option.key))
                )
            }
        }
    }
}

@Composable
private fun EvaluatedRaceEntryCard(
    entry: EvaluatedRaceEntry,
    isSelected: Boolean,
    onClick: () -> Unit,
    onEditStandalone: (() -> Unit)? = null,
    onDeleteStandalone: (() -> Unit)? = null
) {
    val borderStroke = if (isSelected) {
        BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
    } else {
        BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    }

    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(RaceHistoryTestTags.entryRow(entry.entryKey))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 1.dp)
    ) {
        Surface(
            color = Color.Transparent,
            border = borderStroke,
            shape = RoundedCornerShape(12.dp)
        ) {
            EvaluatedRaceEntryCardBody(
                entry = entry,
                onEditStandalone = onEditStandalone,
                onDeleteStandalone = onDeleteStandalone
            )
        }
    }
}

@Composable
private fun EvaluatedRaceEntryCardBody(
    entry: EvaluatedRaceEntry,
    onEditStandalone: (() -> Unit)?,
    onDeleteStandalone: (() -> Unit)?
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            EvaluatedRaceEntryTitleRow(
                entry = entry,
                modifier = Modifier.weight(1f)
            )
            EvaluatedRaceEntryTrailingAction(
                entry = entry,
                onEditStandalone = onEditStandalone,
                onDeleteStandalone = onDeleteStandalone
            )
        }
        EvaluatedRaceEntryMetadataRow(entry = entry)
        entry.triathlonSplits?.takeIf { it.hasAnySplit() }?.let { splits ->
            TriathlonSplitsDisplayStrip(splits = splits)
        }
        EvaluatedRaceEntryPlacementLine(entry = entry)
        if (entry.workoutId == null) {
            Text(
                text = stringResource(R.string.race_history_standalone_entry),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = TTAlpha.Medium),
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EvaluatedRaceEntryMetadataRow(
    entry: EvaluatedRaceEntry,
    modifier: Modifier = Modifier
) {
    val epicColors = TTColor.epicBadgeColors()
    val tokens = listOf(
        entry.displayDate,
        entry.formattedDistance,
        entry.formattedTime,
        entry.formattedPaceOrSpeed
    ).filter { it.isNotBlank() }
    if (tokens.isEmpty() && !entry.isPr) return
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        if (entry.isPr) {
            Surface(
                shape = RoundedCornerShape(4.dp),
                color = epicColors.container,
                border = BorderStroke(0.75.dp, epicColors.accent.copy(alpha = 0.6f))
            ) {
                Text(
                    text = stringResource(R.string.race_history_pr_badge),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = epicColors.onContainer,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
        tokens.forEachIndexed { index, token ->
            Text(
                text = if (index < tokens.lastIndex) "$token ·" else token,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun EvaluatedRaceEntryTitleRow(
    entry: EvaluatedRaceEntry,
    modifier: Modifier = Modifier
) {
    Text(
        text = entry.eventName,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

@Composable
private fun EvaluatedRaceEntryPlacementLine(entry: EvaluatedRaceEntry) {
    val placementParts = buildList {
        entry.placeOverall?.let { place ->
            val rank = entry.totalFinishers?.takeIf { it >= place }?.let { total ->
                stringResource(R.string.race_history_rank_of_format, place, total)
            } ?: stringResource(R.string.race_history_rank_format, place)
            val pct = entry.overallPercentilePct?.let {
                " (${stringResource(R.string.race_history_top_percent_format, it)})"
            }.orEmpty()
            add("${stringResource(R.string.race_history_series_overall)} $rank$pct")
        }
        entry.placeAgeGroup?.let { place ->
            val rank = entry.totalAgeGroupFinishers?.takeIf { it >= place }?.let { total ->
                stringResource(R.string.race_history_rank_of_format, place, total)
            } ?: stringResource(R.string.race_history_rank_format, place)
            val agName = entry.ageGroup ?: stringResource(R.string.race_history_series_age_group)
            val pct = entry.ageGroupPercentilePct?.let {
                " (${stringResource(R.string.race_history_top_percent_format, it)})"
            }.orEmpty()
            add("$agName $rank$pct")
        }
    }
    if (placementParts.isNotEmpty()) {
        Text(
            text = placementParts.joinToString("  ·  "),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun EvaluatedRaceEntryTrailingAction(
    entry: EvaluatedRaceEntry,
    onEditStandalone: (() -> Unit)?,
    onDeleteStandalone: (() -> Unit)?
) {
    if (entry.workoutId != null) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = stringResource(R.string.race_history_open_workout),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    } else if (onEditStandalone != null || onDeleteStandalone != null) {
        StandaloneRaceOverflowMenu(
            raceResultId = entry.raceResultId,
            onEditStandalone = onEditStandalone,
            onDeleteStandalone = onDeleteStandalone
        )
    }
}

@Composable
private fun StandaloneRaceOverflowMenu(
    raceResultId: Long,
    onEditStandalone: (() -> Unit)?,
    onDeleteStandalone: (() -> Unit)?
) {
    var menuExpanded by remember { mutableStateOf(false) }
    Box {
        IconButton(
            onClick = { menuExpanded = true },
            modifier = Modifier
                .size(36.dp)
                .testTag(ManualRaceTestTags.historyOverflowButton(raceResultId))
        ) {
            Icon(
                imageVector = Icons.Default.MoreVert,
                contentDescription = stringResource(R.string.race_history_more_actions),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false }
        ) {
            onEditStandalone?.let { onEdit ->
                StandaloneRaceOverflowItem(
                    label = stringResource(R.string.race_manual_edit_action),
                    icon = Icons.Default.Edit,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    testTag = ManualRaceTestTags.historyEditButton(raceResultId),
                    onClick = { menuExpanded = false; onEdit() }
                )
            }
            onDeleteStandalone?.let { onDelete ->
                StandaloneRaceOverflowItem(
                    label = stringResource(R.string.race_manual_delete_action),
                    icon = Icons.Default.DeleteOutline,
                    tint = MaterialTheme.colorScheme.error,
                    isDestructive = true,
                    testTag = ManualRaceTestTags.historyDeleteButton(raceResultId),
                    onClick = { menuExpanded = false; onDelete() }
                )
            }
        }
    }
}

@Composable
private fun StandaloneRaceOverflowItem(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    testTag: String,
    onClick: () -> Unit,
    isDestructive: Boolean = false
) {
    DropdownMenuItem(
        text = {
            Text(
                text = label,
                color = if (isDestructive) MaterialTheme.colorScheme.error else Color.Unspecified
            )
        },
        leadingIcon = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(18.dp)
            )
        },
        onClick = onClick,
        modifier = Modifier.testTag(testTag)
    )
}

private fun sportTypeLabelRes(sport: RaceSportType): Int = sport.labelRes

private fun distanceBucketLabelRes(bucket: RaceDistanceBucket): Int = when (bucket) {
    RaceDistanceBucket.CAT_5K -> R.string.race_history_dist_5k
    RaceDistanceBucket.CAT_10K -> R.string.race_history_dist_10k
    RaceDistanceBucket.CAT_HALF_MARATHON -> R.string.race_history_dist_half_marathon
    RaceDistanceBucket.CAT_MARATHON -> R.string.race_history_dist_marathon
    RaceDistanceBucket.CAT_40K_TT -> R.string.race_history_dist_40k_tt
    RaceDistanceBucket.CAT_100K -> R.string.race_history_dist_100k
    RaceDistanceBucket.CAT_150K -> R.string.race_history_dist_150k
    RaceDistanceBucket.CAT_200K -> R.string.race_history_dist_200k
    RaceDistanceBucket.CAT_TRI_SPRINT -> R.string.race_history_dist_tri_sprint
    RaceDistanceBucket.CAT_TRI_OLYMPIC -> R.string.race_history_dist_tri_olympic
    RaceDistanceBucket.CAT_TRI_MIDDLE_70_3 -> R.string.race_history_dist_tri_middle
    RaceDistanceBucket.CAT_TRI_FULL -> R.string.race_history_dist_tri_full
    RaceDistanceBucket.CAT_CUSTOM -> R.string.race_history_dist_custom
}

// --- PREVIEWS (Design Guidelines §4: Light, Dark, AMOLED, Populated & Empty) ---

private fun previewSampleRaceResults(): List<RaceResult> = listOf(
    RaceResult(
        id = 1L,
        workoutId = 10L,
        bSport = "RUN",
        raceDate = "2024-04-14",
        eventName = "City Spring 10K",
        distanceCategory = RaceDistanceCategory.CAT_10K,
        officialDistanceM = 10_000.0,
        officialTimeMs = 2_610_000L,
        placeOverall = 92,
        totalFinishers = 600,
        ageGroup = "M40",
        placeAgeGroup = 14,
        totalAgeGroupFinishers = 90
    ),
    RaceResult(
        id = 2L,
        workoutId = 11L,
        bSport = "RUN",
        raceDate = "2025-05-11",
        eventName = "Riverfront 10K",
        distanceCategory = RaceDistanceCategory.CAT_10K,
        officialDistanceM = 10_000.0,
        officialTimeMs = 2_475_000L,
        placeOverall = 48,
        totalFinishers = 650,
        ageGroup = "M40",
        placeAgeGroup = 6,
        totalAgeGroupFinishers = 95
    ),
    RaceResult(
        id = 3L,
        workoutId = 12L,
        bSport = "RUN",
        raceDate = "2026-10-18",
        eventName = "Autumn Championship 10K",
        distanceCategory = RaceDistanceCategory.CAT_10K,
        officialDistanceM = 10_000.0,
        officialTimeMs = 2_382_000L,
        placeOverall = 21,
        totalFinishers = 720,
        ageGroup = "M40",
        placeAgeGroup = 2,
        totalAgeGroupFinishers = 105
    ),
    RaceResult(
        id = 4L,
        workoutId = 13L,
        bSport = "RUN",
        raceDate = "2026-09-20",
        eventName = "Berlin Half Marathon",
        distanceCategory = RaceDistanceCategory.CAT_HALF_MARATHON,
        officialDistanceM = 21_097.5,
        officialTimeMs = 5_265_000L,
        placeOverall = 180,
        totalFinishers = 4_500,
        ageGroup = "M40",
        placeAgeGroup = 22,
        totalAgeGroupFinishers = 620
    )
)

@Preview(name = "Race History Populated Light", showBackground = true)
@Preview(name = "Race History Populated Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewRaceHistoryEvaluationContent() {
    ATrainingTrackerTheme {
        Surface {
            RaceHistoryEvaluationContent(
                raceResults = previewSampleRaceResults(),
                workouts = emptyList(),
                onOpenWorkout = {},
                headerExtensionSlot = {
                    RacesSubViewSwitcher(selected = RacesSubView.HISTORY, onSelect = {})
                },
                unit = MyUnits.METRIC,
                locale = Locale.US
            )
        }
    }
}

@Preview(name = "Race History Empty Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewRaceHistoryEvaluationEmpty() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        Surface {
            RaceHistoryEvaluationContent(
                raceResults = emptyList(),
                workouts = emptyList(),
                onOpenWorkout = {},
                headerExtensionSlot = {
                    RacesSubViewSwitcher(selected = RacesSubView.HISTORY, onSelect = {})
                },
                unit = MyUnits.METRIC,
                locale = Locale.US
            )
        }
    }
}
