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

package com.atrainingtracker.trainingtracker.ui.settings.tuning.categories

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.MyPreferenceManager
import com.atrainingtracker.trainingtracker.WorkoutCardSectionPreferences
import com.atrainingtracker.trainingtracker.WorkoutDetailPreferences
import com.atrainingtracker.trainingtracker.ui.aftermath.ReorderDragHandle
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabConfig
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabsConfigSheet
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutSectionType
import com.atrainingtracker.trainingtracker.ui.aftermath.rememberReorderDragState
import com.atrainingtracker.trainingtracker.ui.aftermath.reorderableRowElevation
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneCardDisplayMode
import com.atrainingtracker.trainingtracker.ui.components.workoutlaps.LapDisplayMode
import com.atrainingtracker.trainingtracker.ui.settings.tuning.TuningSubtitleFormatter
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import kotlinx.coroutines.launch

private const val MATRIX_CARD_ALPHA = 0.5f
private const val MATRIX_STRIPE_ALPHA = 0.25f

private data class MatrixFeatureRow(
    val sectionType: WorkoutSectionType,
    val titleRes: Int,
    val listChecked: Boolean,
    val onListChange: (Boolean) -> Unit
)

private fun matrixRow(
    type: WorkoutSectionType,
    titleRes: Int,
    checked: Boolean,
    onChange: (Boolean) -> Unit
): MatrixFeatureRow = MatrixFeatureRow(type, titleRes, checked, onChange)

private fun buildMatrixFeatureRow(
    type: WorkoutSectionType,
    p: WorkoutCardSectionPreferences,
    onChange: (WorkoutCardSectionPreferences) -> Unit
): MatrixFeatureRow = when (type) {
    WorkoutSectionType.RPE_AND_FEEL -> matrixRow(
        type,
        R.string.settings_workout_card_rpe_feel,
        p.showRpeAndFeel
    ) { onChange(p.copy(showRpeAndFeel = it)) }
    WorkoutSectionType.DETAILS -> matrixRow(
        type,
        R.string.workout_detail_section_details,
        p.showDetails
    ) { onChange(p.copy(showDetails = it)) }
    WorkoutSectionType.DESCRIPTION -> matrixRow(
        type,
        R.string.settings_workout_card_description,
        p.showDescription
    ) { onChange(p.copy(showDescription = it)) }
    WorkoutSectionType.EXTREMA ->
        matrixRow(type, R.string.settings_workout_card_extrema, p.showExtrema) { onChange(p.copy(showExtrema = it)) }
    WorkoutSectionType.LAPS ->
        matrixRow(type, R.string.settings_workout_card_laps, p.showLaps) { onChange(p.copy(showLaps = it)) }
    WorkoutSectionType.STRAVA ->
        matrixRow(type, R.string.settings_workout_card_strava, p.showStrava) { onChange(p.copy(showStrava = it)) }
    WorkoutSectionType.MAP ->
        matrixRow(type, R.string.settings_workout_card_map, p.showMapPreview) { onChange(p.copy(showMapPreview = it)) }
    WorkoutSectionType.ELEVATION ->
        matrixRow(type, R.string.settings_workout_card_elevation, p.showElevationProfile) {
            onChange(p.copy(showElevationProfile = it))
        }
    WorkoutSectionType.CHARTS ->
        matrixRow(type, R.string.settings_workout_card_charts, p.showTelemetryCharts) {
            onChange(p.copy(showTelemetryCharts = it))
        }
    WorkoutSectionType.ZONES -> matrixRow(
        type,
        R.string.settings_workout_card_zones,
        p.showZoneAnalysis
    ) { onChange(p.copy(showZoneAnalysis = it)) }
    WorkoutSectionType.GRADE_DISTRIBUTION ->
        matrixRow(type, R.string.settings_workout_card_grade_distribution, p.showGradeDistribution) {
            onChange(p.copy(showGradeDistribution = it))
        }
    WorkoutSectionType.HRV ->
        matrixRow(type, R.string.settings_workout_card_hrv, p.showHrv) { onChange(p.copy(showHrv = it)) }
    WorkoutSectionType.EXPORT_STATUS ->
        matrixRow(type, R.string.export_status, p.showExportStatus) { onChange(p.copy(showExportStatus = it)) }
    WorkoutSectionType.PHOTOS ->
        matrixRow(type, R.string.settings_workout_card_photos, p.showPhotos) { onChange(p.copy(showPhotos = it)) }
}

/**
 * Reusable 3-way [ZoneCardDisplayMode] segmented button selector (`REQ-UI-386` / `REQ-UI-388` / `REQ-UI-414.4`).
 */
@Composable
private fun ZoneDisplayModeSelector(
    label: String,
    selectedMode: ZoneCardDisplayMode,
    onModeSelected: (ZoneCardDisplayMode) -> Unit
) {
    val zoneModes = listOf(
        ZoneCardDisplayMode.STACKED_BAR to R.string.zone_mode_stacked_bar,
        ZoneCardDisplayMode.COLUMNS to R.string.zone_mode_columns,
        ZoneCardDisplayMode.HISTOGRAM to R.string.zone_mode_histogram
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            zoneModes.forEachIndexed { index, (mode, labelRes) ->
                val selected = selectedMode == mode
                SegmentedButton(
                    selected = selected,
                    onClick = { onModeSelected(mode) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = zoneModes.size),
                    icon = {},
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                ) {
                    Text(
                        stringResource(labelRes),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Workout cards and detail settings tuning category composable (`REQ-UI-262` / `REQ-UI-414` / `REQ-SET-159.2`).
 * Encapsulates the collapsible summary cards reorder list, domain-scoped zone display mode selectors,
 * and the workout detail tabs configuration launcher.
 */
@Composable
fun WorkoutMasksAndCardsSection(
    workoutCardPrefs: WorkoutCardSectionPreferences,
    onWorkoutCardPrefsChange: (WorkoutCardSectionPreferences) -> Unit,
    workoutDetailPrefs: WorkoutDetailPreferences = WorkoutDetailPreferences(),
    onWorkoutDetailPrefsChange: (WorkoutDetailPreferences) -> Unit = {},
    workoutSectionsOrder: List<WorkoutSectionType> = WorkoutSectionType.DEFAULT_ORDER,
    onWorkoutSectionsOrderChange: (List<WorkoutSectionType>) -> Unit = {},
    detailTabs: List<WorkoutDetailTabConfig>? = null,
    onDetailTabsChange: ((List<WorkoutDetailTabConfig>) -> Unit)? = null,
    onResetDetailTabs: (() -> Unit)? = null
) {
    val resolvedOrder = remember(workoutSectionsOrder) {
        val present = workoutSectionsOrder.distinct()
        val missing = WorkoutSectionType.entries.filter { !present.contains(it) }
        present + missing
    }
    var isSummaryListExpanded by remember { mutableStateOf(false) }
    val activeCardCount = remember(workoutCardPrefs) {
        TuningSubtitleFormatter.countActiveWorkoutCardSections(workoutCardPrefs)
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        WorkoutSummaryCardSettingsBlock(
            resolvedOrder = resolvedOrder,
            activeCardCount = activeCardCount,
            isSummaryListExpanded = isSummaryListExpanded,
            onToggleSummaryList = { isSummaryListExpanded = !isSummaryListExpanded },
            workoutCardPrefs = workoutCardPrefs,
            onWorkoutCardPrefsChange = onWorkoutCardPrefsChange,
            onWorkoutSectionsOrderChange = onWorkoutSectionsOrderChange
        )
        HorizontalDivider(
            modifier = Modifier.padding(vertical = 4.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = MATRIX_CARD_ALPHA)
        )
        WorkoutDetailSectionSubsection(
            workoutDetailPrefs = workoutDetailPrefs,
            onWorkoutDetailPrefsChange = onWorkoutDetailPrefsChange,
            detailTabs = detailTabs,
            onDetailTabsChange = onDetailTabsChange,
            onResetDetailTabs = onResetDetailTabs
        )
    }
}

@Suppress("LongParameterList")
@Composable
private fun WorkoutSummaryCardSettingsBlock(
    resolvedOrder: List<WorkoutSectionType>,
    activeCardCount: Int,
    isSummaryListExpanded: Boolean,
    onToggleSummaryList: () -> Unit,
    workoutCardPrefs: WorkoutCardSectionPreferences,
    onWorkoutCardPrefsChange: (WorkoutCardSectionPreferences) -> Unit,
    onWorkoutSectionsOrderChange: (List<WorkoutSectionType>) -> Unit
) {
    Text(
        text = stringResource(R.string.settings_workout_card_title),
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary
    )
    SummaryCardsExpandHeader(
        activeCardCount = activeCardCount,
        isExpanded = isSummaryListExpanded,
        onToggle = onToggleSummaryList
    )
    if (isSummaryListExpanded) {
        WorkoutSummaryCardsReorderTable(
            resolvedOrder = resolvedOrder,
            workoutCardPrefs = workoutCardPrefs,
            onWorkoutCardPrefsChange = onWorkoutCardPrefsChange,
            onWorkoutSectionsOrderChange = onWorkoutSectionsOrderChange
        )
    }
    if (workoutCardPrefs.showLaps) {
        SummaryLapDisplayModeSelector(
            lapDisplayMode = workoutCardPrefs.lapDisplayMode,
            onModeSelected = { mode ->
                onWorkoutCardPrefsChange(workoutCardPrefs.copy(lapDisplayMode = mode))
            }
        )
    }
    if (workoutCardPrefs.showZoneAnalysis) {
        ZoneDisplayModeSelector(
            label = stringResource(R.string.settings_zone_card_display_mode_title),
            selectedMode = workoutCardPrefs.zoneCardDisplayMode,
            onModeSelected = { mode ->
                onWorkoutCardPrefsChange(workoutCardPrefs.copy(zoneCardDisplayMode = mode))
            }
        )
    }
    SummaryPhotoSubSettings(workoutCardPrefs, onWorkoutCardPrefsChange)
}

@Composable
private fun SummaryCardsExpandHeader(
    activeCardCount: Int,
    isExpanded: Boolean,
    onToggle: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onToggle),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = MATRIX_CARD_ALPHA)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.workout_card_reorder_toggle, activeCardCount),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

@Composable
private fun WorkoutSummaryCardsReorderTable(
    resolvedOrder: List<WorkoutSectionType>,
    workoutCardPrefs: WorkoutCardSectionPreferences,
    onWorkoutCardPrefsChange: (WorkoutCardSectionPreferences) -> Unit,
    onWorkoutSectionsOrderChange: (List<WorkoutSectionType>) -> Unit
) {
    val features = resolvedOrder.map { type ->
        buildMatrixFeatureRow(type, workoutCardPrefs, onWorkoutCardPrefsChange)
    }
    val reorderDragState = rememberReorderDragState(
        itemCount = features.size,
        rowHeight = 44.dp,
        minIndex = 0,
        onMoveItem = { from, to ->
            if (from in resolvedOrder.indices && to in resolvedOrder.indices) {
                val mutable = resolvedOrder.toMutableList()
                val item = mutable.removeAt(from)
                mutable.add(to, item)
                onWorkoutSectionsOrderChange(mutable)
            }
        }
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        ReorderMatrixTableHeader()
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = MATRIX_CARD_ALPHA))
        features.forEachIndexed { index, feature ->
            key(feature.sectionType) {
                ReorderMatrixFeatureItemRow(
                    index = index,
                    feature = feature,
                    reorderDragState = reorderDragState
                )
            }
        }
    }
}

@Composable
private fun ReorderMatrixTableHeader() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Spacer(modifier = Modifier.width(44.dp))
        Text(
            text = stringResource(R.string.tuning_matrix_feature),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 4.dp)
        )
        Box(modifier = Modifier.width(50.dp), contentAlignment = Alignment.Center) {
            Text(
                text = stringResource(R.string.tuning_matrix_col_list),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ReorderMatrixFeatureItemRow(
    index: Int,
    feature: MatrixFeatureRow,
    reorderDragState: com.atrainingtracker.trainingtracker.ui.aftermath.ReorderDragState
) {
    val isDragging = reorderDragState.draggingIndex == index
    val rowBg = when {
        isDragging -> MaterialTheme.colorScheme.surfaceContainerHighest
        index % 2 == 0 -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = MATRIX_STRIPE_ALPHA)
        else -> Color.Transparent
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .reorderableRowElevation(index, reorderDragState)
            .clip(RoundedCornerShape(6.dp))
            .background(rowBg)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ReorderDragHandle(
            index = index,
            dragState = reorderDragState,
            dragContentDescription = stringResource(R.string.action_drag_to_reorder)
        )
        Text(
            text = stringResource(feature.titleRes),
            style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 18.sp),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 4.dp)
        )
        Box(modifier = Modifier.size(50.dp, 44.dp), contentAlignment = Alignment.Center) {
            Checkbox(checked = feature.listChecked, onCheckedChange = feature.onListChange)
        }
    }
}

@Composable
private fun SummaryLapDisplayModeSelector(
    lapDisplayMode: LapDisplayMode,
    onModeSelected: (LapDisplayMode) -> Unit
) {
    val options = listOf(
        LapDisplayMode.TABLE_ONLY to R.string.settings_lap_display_mode_table,
        LapDisplayMode.VISUALIZER_ONLY to R.string.settings_lap_display_mode_visualizer
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = stringResource(R.string.settings_lap_display_mode_title),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, (mode, labelRes) ->
                val selected = lapDisplayMode == mode
                SegmentedButton(
                    selected = selected,
                    onClick = { onModeSelected(mode) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                    icon = {},
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                ) {
                    Text(
                        text = stringResource(labelRes),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun WorkoutDetailSectionSubsection(
    workoutDetailPrefs: WorkoutDetailPreferences,
    onWorkoutDetailPrefsChange: (WorkoutDetailPreferences) -> Unit,
    detailTabs: List<WorkoutDetailTabConfig>?,
    onDetailTabsChange: ((List<WorkoutDetailTabConfig>) -> Unit)?,
    onResetDetailTabs: (() -> Unit)?
) {
    Text(
        text = stringResource(R.string.settings_workout_details_title),
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary
    )

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val appCtx = remember(context) { context.applicationContext ?: context }
    val isStagedTabsMode = detailTabs != null && onDetailTabsChange != null
    val prefMgr = if (isStagedTabsMode) null else remember(appCtx) { MyPreferenceManager.getInstance(appCtx) }
    val resolvedDetailTabs = detailTabs ?: requireNotNull(prefMgr).let { mgr ->
        mgr.workoutDetailTabsOrderFlow.collectAsState(initial = remember(mgr) { mgr.getWorkoutDetailTabs() }).value
    }
    var showTabsConfigSheet by remember { mutableStateOf(false) }

    OutlinedButton(
        onClick = { showTabsConfigSheet = true },
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp)
    ) {
        Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(stringResource(R.string.workout_detail_tabs_config_title))
    }

    if (showTabsConfigSheet) {
        WorkoutDetailTabsSheetOverlay(
            resolvedDetailTabs = resolvedDetailTabs,
            prefMgr = prefMgr,
            appCtx = appCtx,
            scope = scope,
            onDetailTabsChange = onDetailTabsChange,
            onResetDetailTabs = onResetDetailTabs,
            onDismiss = { showTabsConfigSheet = false }
        )
    }

    if (WorkoutDetailTabConfig.hasAnyZoneOrGradeSection(resolvedDetailTabs)) {
        ZoneDisplayModeSelector(
            label = stringResource(R.string.settings_zone_card_display_mode_title),
            selectedMode = workoutDetailPrefs.zoneCardDisplayMode,
            onModeSelected = { mode ->
                onWorkoutDetailPrefsChange(workoutDetailPrefs.copy(zoneCardDisplayMode = mode))
            }
        )
    }
    DetailPhotoSubSettings(workoutDetailPrefs, onWorkoutDetailPrefsChange)
}

@Composable
private fun WorkoutDetailTabsSheetOverlay(
    resolvedDetailTabs: List<WorkoutDetailTabConfig>,
    prefMgr: MyPreferenceManager?,
    appCtx: android.content.Context,
    scope: kotlinx.coroutines.CoroutineScope,
    onDetailTabsChange: ((List<WorkoutDetailTabConfig>) -> Unit)?,
    onResetDetailTabs: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    WorkoutDetailTabsConfigSheet(
        tabs = resolvedDetailTabs,
        onTabsChange = { updated ->
            if (onDetailTabsChange != null) {
                onDetailTabsChange(updated)
            } else {
                scope.launch {
                    (prefMgr ?: MyPreferenceManager.getInstance(appCtx)).setWorkoutDetailTabs(updated)
                }
            }
        },
        onResetDefaults = {
            when {
                onResetDetailTabs != null -> onResetDetailTabs()
                onDetailTabsChange != null -> onDetailTabsChange(WorkoutDetailTabConfig.DEFAULT_TABS)
                else -> scope.launch {
                    (prefMgr ?: MyPreferenceManager.getInstance(appCtx)).resetWorkoutDetailTabs()
                }
            }
        },
        onDismiss = onDismiss
    )
}

@Preview(name = "WorkoutMasksAndCardsSection - Light", showBackground = true)
@Preview(name = "WorkoutMasksAndCardsSection - Dark", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
private fun WorkoutMasksAndCardsSectionPreview() {
    ATrainingTrackerTheme {
        Surface {
            WorkoutMasksAndCardsSection(
                workoutCardPrefs = WorkoutCardSectionPreferences(),
                onWorkoutCardPrefsChange = {},
                detailTabs = WorkoutDetailTabConfig.DEFAULT_TABS,
                onDetailTabsChange = {}
            )
        }
    }
}
