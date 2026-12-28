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

package com.atrainingtracker.trainingtracker.ui.map

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.ui.aftermath.ReorderDragHandle
import com.atrainingtracker.trainingtracker.ui.aftermath.rememberReorderDragState
import com.atrainingtracker.trainingtracker.ui.aftermath.reorderableRowElevation
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions
import com.atrainingtracker.trainingtracker.ui.components.core.AppModalBottomSheet
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

/**
 * Deterministic semantics test tags for [TelemetryChartsConfigSheet] (`REQ-REV-021`, `TST-REV-022`).
 * Preserves legacy `charts_visibility_menu_item_<KIND>` row tags for regression parity.
 */
object TelemetryChartsConfigTestTags {
    const val SHEET = "charts_config_sheet"
    const val RESET_BUTTON = "charts_order_reset_button"
    fun chartRow(kind: TelemetryChartKind): String = "charts_visibility_menu_item_${kind.name}"
    fun dragHandle(kind: TelemetryChartKind): String = "charts_order_drag_handle_${kind.name}"
}

/**
 * Material 3 modal bottom sheet for configuring Workout Details telemetry chart visibility and
 * vertical drag-and-drop ordering (`REQ-REV-021.1`, `REQ-REV-021.2`, `REQ-REV-021.3`).
 *
 * Reuses `WorkoutDetailTabsConfigComponents`'s drag-handle reordering interaction and visual style.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TelemetryChartsConfigSheet(
    availableKinds: List<TelemetryChartKind>,
    chartOrder: List<TelemetryChartKind>,
    hiddenCharts: Set<TelemetryChartKind>,
    isRunning: Boolean,
    onToggleChartVisibility: (TelemetryChartKind) -> Unit,
    onChartOrderChange: (List<TelemetryChartKind>) -> Unit,
    onResetOrder: () -> Unit,
    onDismiss: () -> Unit,
    tuningConfig: TuningConfig? = null
) {
    val effectiveAvailableKinds = remember(availableKinds, tuningConfig) {
        if (tuningConfig != null) availableKinds.filter { it.isEnabledIn(tuningConfig) } else availableKinds
    }
    AppModalBottomSheet(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.charts_visibility_button),
        icon = Icons.Default.Tune,
        showCloseButton = true,
        scrollable = true,
        modifier = Modifier.testTag(TelemetryChartsConfigTestTags.SHEET),
        actions = {
            AppDialogActions.Confirm(onConfirm = onDismiss)
        }
    ) {
        TelemetryChartsConfigSheetBody(
            availableKinds = effectiveAvailableKinds,
            chartOrder = chartOrder,
            hiddenCharts = hiddenCharts,
            isRunning = isRunning,
            onToggleChartVisibility = onToggleChartVisibility,
            onChartOrderChange = onChartOrderChange,
            onResetOrder = onResetOrder
        )
    }
}

/**
 * Inner content column for [TelemetryChartsConfigSheet], factored cleanly for Compose Preview
 * and direct behavioral UI testing.
 */
@Composable
internal fun TelemetryChartsConfigSheetBody(
    availableKinds: List<TelemetryChartKind>,
    chartOrder: List<TelemetryChartKind>,
    hiddenCharts: Set<TelemetryChartKind>,
    isRunning: Boolean,
    onToggleChartVisibility: (TelemetryChartKind) -> Unit,
    onChartOrderChange: (List<TelemetryChartKind>) -> Unit,
    onResetOrder: () -> Unit,
    modifier: Modifier = Modifier
) {
    val normalizedChartOrder = remember(chartOrder) { normalizeTelemetryChartOrder(chartOrder) }
    var localFullOrder by remember { mutableStateOf(normalizedChartOrder) }
    var pendingOrder by remember { mutableStateOf<List<TelemetryChartKind>?>(null) }
    var pendingEmittedOrders by remember { mutableStateOf<Set<List<TelemetryChartKind>>>(emptySet()) }
    val orderedAvailableKinds = remember(availableKinds, localFullOrder) {
        orderAvailableTelemetryChartKinds(availableKinds, localFullOrder)
    }

    val reorderDragState = rememberReorderDragState(
        itemCount = orderedAvailableKinds.size,
        rowHeight = 56.dp,
        minIndex = 0,
        onMoveItem = { from, to ->
            val updated = moveTelemetryChartInOrder(
                localFullOrder,
                orderAvailableTelemetryChartKinds(availableKinds, localFullOrder),
                from,
                to
            )
            pendingEmittedOrders = recordEmittedOrder(pendingOrder, pendingEmittedOrders, normalizedChartOrder, updated)
            localFullOrder = updated
            pendingOrder = updated
            onChartOrderChange(updated)
        }
    )

    SyncExternalChartOrder(
        normalizedChartOrder = normalizedChartOrder,
        isDragging = reorderDragState.draggingIndex != null,
        pendingOrder = pendingOrder,
        pendingEmittedOrders = pendingEmittedOrders,
        onClearPendingOrder = { pendingOrder = null; pendingEmittedOrders = emptySet() },
        onSyncLocalOrder = { localFullOrder = it }
    )

    TelemetryChartsConfigListColumn(
        orderedAvailableKinds, hiddenCharts, isRunning, reorderDragState, onToggleChartVisibility,
        onResetClick = {
            localFullOrder = DEFAULT_TELEMETRY_CHART_ORDER
            val isDefault = normalizedChartOrder == DEFAULT_TELEMETRY_CHART_ORDER
            pendingEmittedOrders = if (isDefault) {
                emptySet()
            } else {
                recordEmittedOrder(
                    pendingOrder, pendingEmittedOrders, normalizedChartOrder, DEFAULT_TELEMETRY_CHART_ORDER
                )
            }
            pendingOrder = if (isDefault) null else DEFAULT_TELEMETRY_CHART_ORDER
            onResetOrder()
        },
        modifier = modifier
    )
}

private fun recordEmittedOrder(
    pendingOrder: List<TelemetryChartKind>?, emitted: Set<List<TelemetryChartKind>>,
    baseline: List<TelemetryChartKind>, next: List<TelemetryChartKind>
): Set<List<TelemetryChartKind>> = (if (pendingOrder == null) setOf(baseline) else emitted).plusElement(next)

@Composable
private fun TelemetryChartsConfigListColumn(
    orderedAvailableKinds: List<TelemetryChartKind>, hiddenCharts: Set<TelemetryChartKind>,
    isRunning: Boolean, reorderDragState: com.atrainingtracker.trainingtracker.ui.aftermath.ReorderDragState,
    onToggleChartVisibility: (TelemetryChartKind) -> Unit, onResetClick: () -> Unit, modifier: Modifier = Modifier
) {
    Column(modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.charts_order_config_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        orderedAvailableKinds.forEachIndexed { index, kind ->
            key(kind) {
                TelemetryChartsConfigRow(
                    kind, index, kind !in hiddenCharts, isRunning, reorderDragState, onToggleChartVisibility
                )
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        TelemetryChartsConfigResetButton(onClick = onResetClick)
        Spacer(modifier = Modifier.height(4.dp))
    }
}

@Composable
private fun SyncExternalChartOrder(
    normalizedChartOrder: List<TelemetryChartKind>,
    isDragging: Boolean,
    pendingOrder: List<TelemetryChartKind>?,
    pendingEmittedOrders: Set<List<TelemetryChartKind>>,
    onClearPendingOrder: () -> Unit,
    onSyncLocalOrder: (List<TelemetryChartKind>) -> Unit
) {
    LaunchedEffect(normalizedChartOrder, isDragging, pendingOrder) {
        if (isDragging) return@LaunchedEffect
        if (pendingOrder != null) {
            if (normalizedChartOrder == pendingOrder || normalizedChartOrder !in pendingEmittedOrders) {
                onClearPendingOrder()
                onSyncLocalOrder(normalizedChartOrder)
            }
            return@LaunchedEffect
        }
        onSyncLocalOrder(normalizedChartOrder)
    }
}

@Composable
private fun TelemetryChartsConfigRow(
    kind: TelemetryChartKind,
    index: Int,
    isVisible: Boolean,
    isRunning: Boolean,
    reorderDragState: com.atrainingtracker.trainingtracker.ui.aftermath.ReorderDragState,
    onToggleChartVisibility: (TelemetryChartKind) -> Unit
) {
    val isDragging = reorderDragState.draggingIndex == index
    val rowBg = when {
        isDragging -> MaterialTheme.colorScheme.surfaceContainerHighest
        isVisible -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.16f)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .reorderableRowElevation(index, reorderDragState)
            .clip(RoundedCornerShape(8.dp))
            .background(rowBg)
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ReorderDragHandle(
            index = index,
            dragState = reorderDragState,
            dragContentDescription = stringResource(R.string.action_drag_to_reorder),
            modifier = Modifier.testTag(TelemetryChartsConfigTestTags.dragHandle(kind))
        )
        Row(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 44.dp)
                .clip(RoundedCornerShape(6.dp))
                .clickable { onToggleChartVisibility(kind) }
                .testTag(TelemetryChartsConfigTestTags.chartRow(kind)),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(checked = isVisible, onCheckedChange = null)
            Text(
                text = telemetryChartKindLabel(kind, isRunning),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isVisible) FontWeight.Medium else FontWeight.Normal,
                color = if (isVisible) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 4.dp)
            )
        }
    }
}

@Composable
private fun TelemetryChartsConfigResetButton(onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().testTag(TelemetryChartsConfigTestTags.RESET_BUTTON),
        shape = RoundedCornerShape(12.dp)
    ) {
        Icon(
            imageVector = Icons.Default.RestartAlt,
            contentDescription = null,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.charts_order_reset_defaults),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun telemetryChartKindLabel(kind: TelemetryChartKind, isRunning: Boolean): String = when (kind) {
    TelemetryChartKind.SPEED_PACE -> stringResource(if (isRunning) R.string.graph_heading_pace else R.string.graph_heading_speed)
    TelemetryChartKind.SLOPE -> stringResource(R.string.graph_heading_slope)
    TelemetryChartKind.CADENCE -> stringResource(R.string.graph_heading_cadence)
    TelemetryChartKind.POWER -> stringResource(R.string.graph_heading_power)
    TelemetryChartKind.PEDAL_POWER_BALANCE -> stringResource(R.string.graph_heading_pedal_power_balance)
    TelemetryChartKind.HEART_RATE -> stringResource(R.string.graph_heading_heart_rate)
    TelemetryChartKind.W_PRIME_BAL -> stringResource(R.string.w_prime_bal)
    TelemetryChartKind.HRV_DFA_A1 -> stringResource(R.string.hrv_dfa_a1)
    TelemetryChartKind.HRV_RMSSD -> stringResource(R.string.hrv_rmssd)
    TelemetryChartKind.VERTICAL_OSCILLATION -> stringResource(R.string.vertical_oscillation)
    TelemetryChartKind.GROUND_CONTACT_TIME -> stringResource(R.string.ground_contact_time)
    TelemetryChartKind.STEP_LENGTH -> stringResource(R.string.step_length)
    TelemetryChartKind.VERTICAL_RATIO -> stringResource(R.string.vertical_ratio)
    TelemetryChartKind.GROUND_CONTACT_BALANCE -> stringResource(R.string.ground_contact_balance)
    TelemetryChartKind.TEMPERATURE -> stringResource(R.string.graph_heading_temperature)
}

@Preview(name = "TelemetryChartsConfigSheet Light", showBackground = true)
@Preview(name = "TelemetryChartsConfigSheet Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun TelemetryChartsConfigSheetBodyPreview() {
    ATrainingTrackerTheme {
        Surface(color = MaterialTheme.colorScheme.surface) {
            TelemetryChartsConfigSheetBody(
                availableKinds = listOf(
                    TelemetryChartKind.SPEED_PACE,
                    TelemetryChartKind.SLOPE,
                    TelemetryChartKind.CADENCE,
                    TelemetryChartKind.POWER,
                    TelemetryChartKind.HEART_RATE
                ),
                chartOrder = listOf(
                    TelemetryChartKind.HEART_RATE,
                    TelemetryChartKind.POWER,
                    TelemetryChartKind.SPEED_PACE,
                    TelemetryChartKind.SLOPE,
                    TelemetryChartKind.CADENCE
                ),
                hiddenCharts = setOf(TelemetryChartKind.SLOPE),
                isRunning = false,
                onToggleChartVisibility = {},
                onChartOrderChange = {},
                onResetOrder = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}
