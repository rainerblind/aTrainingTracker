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

@file:Suppress("MatchingDeclarationName")

package com.atrainingtracker.trainingtracker.ui.settings.tuning.categories

import android.content.res.Configuration
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.components.core.AppModalBottomSheet
import com.atrainingtracker.trainingtracker.ui.settings.tuning.TuningToggleItem
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

/**
 * Canonical Running Dynamics display-toggle metrics in Expert Settings (`REQ-SET-152.2`, `ATT-10486`).
 */
enum class RunningDynamicsMetricItem(
    @StringRes val titleRes: Int,
    @StringRes val summaryRes: Int,
    @StringRes val measurementRes: Int,
    @StringRes val rangesRes: Int,
    @StringRes val trendsRes: Int
) {
    STEP_LENGTH(
        titleRes = R.string.step_length,
        summaryRes = R.string.tuning_rd_step_length_summary,
        measurementRes = R.string.tuning_rd_info_step_length_measurement,
        rangesRes = R.string.tuning_rd_info_step_length_ranges,
        trendsRes = R.string.tuning_rd_info_step_length_trends
    ),
    VERTICAL_OSCILLATION(
        titleRes = R.string.vertical_oscillation,
        summaryRes = R.string.tuning_rd_vertical_oscillation_summary,
        measurementRes = R.string.tuning_rd_info_vo_measurement,
        rangesRes = R.string.tuning_rd_info_vo_ranges,
        trendsRes = R.string.tuning_rd_info_vo_trends
    ),
    GROUND_CONTACT_TIME(
        titleRes = R.string.ground_contact_time,
        summaryRes = R.string.tuning_rd_ground_contact_time_summary,
        measurementRes = R.string.tuning_rd_info_gct_measurement,
        rangesRes = R.string.tuning_rd_info_gct_ranges,
        trendsRes = R.string.tuning_rd_info_gct_trends
    ),
    VERTICAL_RATIO(
        titleRes = R.string.vertical_ratio,
        summaryRes = R.string.tuning_rd_vertical_ratio_summary,
        measurementRes = R.string.tuning_rd_info_vr_measurement,
        rangesRes = R.string.tuning_rd_info_vr_ranges,
        trendsRes = R.string.tuning_rd_info_vr_trends
    ),
    GROUND_CONTACT_BALANCE(
        titleRes = R.string.ground_contact_balance,
        summaryRes = R.string.tuning_rd_ground_contact_balance_summary,
        measurementRes = R.string.tuning_rd_info_gct_balance_measurement,
        rangesRes = R.string.tuning_rd_info_gct_balance_ranges,
        trendsRes = R.string.tuning_rd_info_gct_balance_trends
    )
}

/**
 * Expert Settings Running Dynamics section (`REQ-SET-152.2`, `ATT-10486`).
 *
 * Provides per-metric display toggles (Step Length & Vertical Oscillation ON by default;
 * Ground Contact Time, Vertical Ratio, and Ground Contact Balance OFF by default),
 * novice-friendly 1-sentence inline summaries, and `(i)` buttons opening an educational
 * bottom sheet with physiological reference ranges and a display-only data-retention note.
 */
@Composable
fun RunningDynamicsSection(
    showStepLength: Boolean,
    onShowStepLengthChange: (Boolean) -> Unit,
    showVerticalOscillation: Boolean,
    onShowVerticalOscillationChange: (Boolean) -> Unit,
    showGroundContactTime: Boolean,
    onShowGroundContactTimeChange: (Boolean) -> Unit,
    showVerticalRatio: Boolean,
    onShowVerticalRatioChange: (Boolean) -> Unit,
    showGroundContactBalance: Boolean,
    onShowGroundContactBalanceChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    onInfoClick: ((RunningDynamicsMetricItem) -> Unit)? = null
) {
    var activeInfoMetric by remember { mutableStateOf<RunningDynamicsMetricItem?>(null) }

    val handleInfoClick: (RunningDynamicsMetricItem) -> Unit = { metric ->
        if (onInfoClick != null) onInfoClick(metric) else activeInfoMetric = metric
    }
    val rows = listOf(
        Triple(RunningDynamicsMetricItem.STEP_LENGTH, showStepLength, onShowStepLengthChange),
        Triple(
            RunningDynamicsMetricItem.VERTICAL_OSCILLATION,
            showVerticalOscillation, onShowVerticalOscillationChange
        ),
        Triple(
            RunningDynamicsMetricItem.GROUND_CONTACT_TIME,
            showGroundContactTime, onShowGroundContactTimeChange
        ),
        Triple(RunningDynamicsMetricItem.VERTICAL_RATIO, showVerticalRatio, onShowVerticalRatioChange),
        Triple(
            RunningDynamicsMetricItem.GROUND_CONTACT_BALANCE,
            showGroundContactBalance, onShowGroundContactBalanceChange
        )
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .testTag("running_dynamics_tuning_section"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = stringResource(R.string.tuning_rd_section_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        rows.forEachIndexed { index, (metric, checked, onCheckedChange) ->
            if (index > 0) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            }
            RunningDynamicsMetricToggleRow(
                metric = metric,
                isChecked = checked,
                onCheckedChange = onCheckedChange,
                onInfoClick = { handleInfoClick(metric) }
            )
        }
    }

    activeInfoMetric?.let { metric ->
        RunningDynamicsMetricInfoSheet(
            metric = metric,
            onDismissRequest = { activeInfoMetric = null }
        )
    }
}

@Composable
private fun RunningDynamicsMetricToggleRow(
    metric: RunningDynamicsMetricItem,
    isChecked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onInfoClick: () -> Unit
) {
    val metricTitle = stringResource(metric.titleRes)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("rd_toggle_row_${metric.name}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TuningToggleItem(
            title = metricTitle,
            isChecked = isChecked,
            onCheckedChange = onCheckedChange,
            summary = stringResource(metric.summaryRes),
            modifier = Modifier
                .weight(1f)
                .testTag("rd_toggle_item_${metric.name}")
        )
        IconButton(
            onClick = onInfoClick,
            modifier = Modifier
                .size(48.dp)
                .testTag("rd_info_button_${metric.name}")
        ) {
            Icon(
                imageVector = Icons.Default.Info,
                contentDescription = stringResource(R.string.tuning_rd_info_cd, metricTitle),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/**
 * Educational modal bottom sheet explaining a Running Dynamics metric's measurement method,
 * typical physiological ranges, training/form guidance, and display-only recording guarantee
 * (`REQ-SET-152.2`, `docs/design_guidelines.md` §5.3 & §5.8).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RunningDynamicsMetricInfoSheet(
    metric: RunningDynamicsMetricItem,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier
) {
    AppModalBottomSheet(
        title = stringResource(metric.titleRes),
        icon = Icons.AutoMirrored.Filled.DirectionsRun,
        onDismissRequest = onDismissRequest,
        modifier = modifier.testTag("rd_info_sheet_${metric.name}"),
        actions = {
            Button(
                onClick = onDismissRequest,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("rd_info_sheet_close_button")
            ) {
                Text(text = stringResource(R.string.close))
            }
        }
    ) {
        RunningDynamicsMetricInfoContent(metric = metric)
    }
}

/**
 * Structured inner content for [RunningDynamicsMetricInfoSheet], factored cleanly for previews
 * and deterministic Compose layout verification.
 */
@Composable
internal fun RunningDynamicsMetricInfoContent(
    metric: RunningDynamicsMetricItem,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 8.dp)
            .testTag("rd_info_content_${metric.name}"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        RunningDynamicsInfoCard(
            icon = Icons.Default.Sensors,
            title = stringResource(R.string.tuning_rd_info_section_measurement),
            body = stringResource(metric.measurementRes),
            highlighted = false
        )
        RunningDynamicsInfoCard(
            icon = Icons.Default.Straighten,
            title = stringResource(R.string.tuning_rd_info_section_ranges),
            body = stringResource(metric.rangesRes),
            highlighted = false
        )
        RunningDynamicsInfoCard(
            icon = Icons.AutoMirrored.Filled.TrendingUp,
            title = stringResource(R.string.tuning_rd_info_section_trends),
            body = stringResource(metric.trendsRes),
            highlighted = false
        )
        RunningDynamicsInfoCard(
            icon = Icons.Default.VisibilityOff,
            title = stringResource(R.string.tuning_rd_info_section_display_only_title),
            body = stringResource(R.string.tuning_rd_info_section_display_only_body),
            highlighted = true
        )
        Spacer(modifier = Modifier.height(4.dp))
    }
}

@Composable
private fun RunningDynamicsInfoCard(
    icon: ImageVector,
    title: String,
    body: String,
    highlighted: Boolean
) {
    val containerColor = if (highlighted) {
        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Preview(name = "RunningDynamicsSection Default - Light", showBackground = true, widthDp = 360)
@Preview(
    name = "RunningDynamicsSection Default - Dark",
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    showBackground = true,
    widthDp = 360
)
@Composable
private fun RunningDynamicsSectionDefaultPreview() {
    ATrainingTrackerTheme {
        Surface {
            Column(modifier = Modifier.padding(16.dp)) {
                RunningDynamicsSection(
                    showStepLength = true,
                    onShowStepLengthChange = {},
                    showVerticalOscillation = true,
                    onShowVerticalOscillationChange = {},
                    showGroundContactTime = false,
                    onShowGroundContactTimeChange = {},
                    showVerticalRatio = false,
                    onShowVerticalRatioChange = {},
                    showGroundContactBalance = false,
                    onShowGroundContactBalanceChange = {}
                )
            }
        }
    }
}

@Preview(name = "RunningDynamicsMetricInfoContent - Light", showBackground = true, widthDp = 360)
@Preview(
    name = "RunningDynamicsMetricInfoContent - Dark",
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    showBackground = true,
    widthDp = 360
)
@Composable
private fun RunningDynamicsMetricInfoContentPreview() {
    ATrainingTrackerTheme {
        Surface {
            Column(modifier = Modifier.padding(16.dp)) {
                RunningDynamicsMetricInfoContent(metric = RunningDynamicsMetricItem.GROUND_CONTACT_BALANCE)
            }
        }
    }
}
