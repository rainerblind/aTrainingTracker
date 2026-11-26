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

package com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail

import android.graphics.Paint
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.WorkoutMmpBenchmarkQueries
import com.atrainingtracker.trainingtracker.ui.theme.DarkOnWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.DarkWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.LightOnWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.LightWarning
import com.atrainingtracker.trainingtracker.ui.theme.LightWarningBorder
import com.atrainingtracker.trainingtracker.ui.theme.LightWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import kotlin.math.roundToInt

/**
 * Semantic test tags for [WorkoutMmpCurveCard] (`TST-REV-023`).
 */
object WorkoutMmpCurveTestTags {
    const val CARD = "workout_mmp_curve_card"
    const val CHART_CANVAS = "workout_mmp_curve_canvas"
    const val REF_SEGMENT_ALL_TIME = "workout_mmp_ref_all_time"
    const val REF_SEGMENT_42_DAYS = "workout_mmp_ref_42_days"
    const val BREAKTHROUGH_ROW = "workout_mmp_breakthrough_row"
    const val SUMMARY_TABLE = "workout_mmp_summary_table"
    fun prBadge(label: String): String = "workout_mmp_pr_badge_$label"
    fun tableColumn(label: String): String = "workout_mmp_col_$label"
}

/**
 * Per-Workout Mean-Maximal Power (MMP) Curve Card mounted inside Workout Details (`REQ-REV-023`, `ATT-9722`).
 *
 * Strictly hidden when [snapshot] is `null` or contains zero valid power peaks (e.g., running or
 * HR-only workouts). Plots this workout's `5s / 1m / 5m / 20m` peaks on a clean `5s..20m`
 * logarithmic X-axis against the athlete's dashed All-Time or 42-Day PR curve (strictly excluding
 * the current workout), celebrates All-Time PR breakthroughs with WCAG-high-contrast Gold badges,
 * and presents a compact 4-column summary table (`W`, optional `W/kg`, `% of PR`).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WorkoutMmpCurveCard(
    snapshot: WorkoutMmpBenchmarkQueries.Snapshot?,
    athleteWeightKg: Double? = null,
    modifier: Modifier = Modifier,
    referenceMode: MmpReferenceMode? = null,
    onReferenceModeChange: ((MmpReferenceMode) -> Unit)? = null
) {
    var internalReferenceMode by rememberSaveable { mutableStateOf(MmpReferenceMode.ALL_TIME) }
    val activeReferenceMode = referenceMode ?: internalReferenceMode
    val setReferenceMode: (MmpReferenceMode) -> Unit = { mode ->
        if (onReferenceModeChange != null) {
            onReferenceModeChange(mode)
        } else {
            internalReferenceMode = mode
        }
    }

    val uiModel = remember(snapshot, activeReferenceMode, athleteWeightKg) {
        WorkoutMmpCurveMath.buildUiModel(
            snapshot = snapshot,
            referenceMode = activeReferenceMode,
            athleteWeightKg = athleteWeightKg
        )
    } ?: return

    val isDarkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val goldBadgeContainer = if (isDarkSurface) {
        DarkWarningContainer
    } else {
        LightWarningContainer.copy(alpha = 0.78f)
    }
    val goldBadgeBorder = if (isDarkSurface) {
        TTColor.Gold.copy(alpha = 0.75f)
    } else {
        LightWarningBorder
    }
    val goldBadgeContent = if (isDarkSurface) {
        TTColor.Gold
    } else {
        LightOnWarningContainer
    }
    val goldAccentText = if (isDarkSurface) {
        DarkOnWarningContainer
    } else {
        LightOnWarningContainer
    }
    val referenceLineColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag(WorkoutMmpCurveTestTags.CARD),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 1. Header Row: Power Icon + Title
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_power),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.workout_mmp_card_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }

            // 2. Compact Curve Legend Row
            MmpCurveLegendRow(
                referenceMode = uiModel.referenceMode,
                showReferenceLegend = uiModel.hasActiveReference,
                sessionColor = MaterialTheme.colorScheme.primary,
                referenceColor = referenceLineColor
            )

            // 3. Gold PR Breakthrough Badges (only when this ride beat or tied a prior All-Time PR)
            if (uiModel.breakthroughs.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(WorkoutMmpCurveTestTags.BREAKTHROUGH_ROW),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    uiModel.breakthroughs.forEach { row ->
                        val badgeText = when (row.allTimePrStatus) {
                            MmpPrStatus.NEW_PR -> stringResource(
                                R.string.workout_mmp_pr_badge_delta,
                                row.duration.label,
                                row.allTimeDeltaRoundedWatts ?: 0
                            )
                            MmpPrStatus.TIED_PR -> stringResource(
                                R.string.workout_mmp_pr_badge_tied,
                                row.duration.label
                            )
                            else -> return@forEach
                        }
                        Surface(
                            color = goldBadgeContainer,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, goldBadgeBorder),
                            modifier = Modifier.testTag(WorkoutMmpCurveTestTags.prBadge(row.duration.label))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.EmojiEvents,
                                    contentDescription = null,
                                    tint = goldBadgeContent,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = badgeText,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = goldBadgeContent,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // 4. Log-Scale MMP Curve Canvas (5s..20m)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(176.dp)
            ) {
                WorkoutMmpCurveCanvas(
                    uiModel = uiModel,
                    referenceLineColor = referenceLineColor,
                    goldMarkerColor = if (isDarkSurface) TTColor.Gold else LightWarningBorder,
                    goldLabelColor = if (isDarkSurface) TTColor.Gold else LightWarning,
                    goldHaloColor = TTColor.Gold.copy(alpha = if (isDarkSurface) 0.35f else 0.45f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(176.dp)
                        .testTag(WorkoutMmpCurveTestTags.CHART_CANVAS)
                )
            }

            // 5. Compact 4-Column Summary Table (5s, 1m, 5m, 20m)
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = if (isDarkSurface) 0.55f else 0.4f),
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(WorkoutMmpCurveTestTags.SUMMARY_TABLE)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        uiModel.rows.forEach { row ->
                            val isPr = row.isAllTimePrBreakthrough
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag(WorkoutMmpCurveTestTags.tableColumn(row.duration.label)),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = row.duration.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isPr) goldAccentText else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                    textAlign = TextAlign.Center
                                )
                                Text(
                                    text = row.sessionRoundedWatts?.let {
                                        stringResource(R.string.workout_mmp_watts_format, it)
                                    } ?: "—",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (row.sessionRoundedWatts != null) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                    },
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center
                                )
                                if (uiModel.hasWeight) {
                                    Text(
                                        text = row.sessionWPerKg?.let {
                                            stringResource(R.string.workout_mmp_w_per_kg_format, it)
                                        } ?: "—",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center
                                    )
                                }
                                if (uiModel.hasActiveReference) {
                                    Text(
                                        text = row.pctOfActiveRef?.let {
                                            stringResource(R.string.workout_mmp_pct_format, it)
                                        } ?: "—",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (isPr || (row.pctOfActiveRef != null && row.pctOfActiveRef >= 100)) {
                                            FontWeight.Bold
                                        } else {
                                            FontWeight.Medium
                                        },
                                        color = when {
                                            isPr -> goldAccentText
                                            row.pctOfActiveRef != null && row.pctOfActiveRef >= 100 -> MaterialTheme.colorScheme.primary
                                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                    )

                    val captionText = when {
                        uiModel.hasActiveReference && uiModel.referenceMode == MmpReferenceMode.ALL_TIME ->
                            stringResource(R.string.workout_mmp_table_pct_all_time_caption)
                        uiModel.hasActiveReference && uiModel.referenceMode == MmpReferenceMode.ROLLING_42_DAYS ->
                            stringResource(R.string.workout_mmp_table_pct_42_days_caption)
                        !uiModel.hasAllTimeReference ->
                            stringResource(R.string.workout_mmp_first_baseline_caption)
                        else ->
                            stringResource(R.string.workout_mmp_no_42d_baseline_caption)
                    }
                    Text(
                        text = captionText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // 6. Binary Reference Selector (Material 3 SingleChoiceSegmentedButtonRow, Design Guidelines §1.1)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(28.dp)
                ) {
                    val isAllTime = uiModel.referenceMode == MmpReferenceMode.ALL_TIME
                    SegmentedButton(
                        selected = isAllTime,
                        onClick = { setReferenceMode(MmpReferenceMode.ALL_TIME) },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                        icon = {},
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        modifier = Modifier.testTag(WorkoutMmpCurveTestTags.REF_SEGMENT_ALL_TIME)
                    ) {
                        Text(
                            text = stringResource(R.string.workout_mmp_ref_all_time),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isAllTime) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    val is42Days = uiModel.referenceMode == MmpReferenceMode.ROLLING_42_DAYS
                    SegmentedButton(
                        selected = is42Days,
                        onClick = { setReferenceMode(MmpReferenceMode.ROLLING_42_DAYS) },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                        icon = {},
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        modifier = Modifier.testTag(WorkoutMmpCurveTestTags.REF_SEGMENT_42_DAYS)
                    ) {
                        Text(
                            text = stringResource(R.string.workout_mmp_ref_42_days),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (is42Days) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MmpCurveLegendRow(
    referenceMode: MmpReferenceMode,
    showReferenceLegend: Boolean,
    sessionColor: Color,
    referenceColor: Color
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Canvas(modifier = Modifier.size(width = 16.dp, height = 6.dp)) {
                val y = size.height / 2f
                drawLine(
                    color = sessionColor,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 2.5.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
            Text(
                text = stringResource(R.string.workout_mmp_legend_session),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (showReferenceLegend) {
            val refLabel = if (referenceMode == MmpReferenceMode.ALL_TIME) {
                stringResource(R.string.workout_mmp_ref_all_time)
            } else {
                stringResource(R.string.workout_mmp_ref_42_days)
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Canvas(modifier = Modifier.size(width = 18.dp, height = 6.dp)) {
                    val y = size.height / 2f
                    drawLine(
                        color = referenceColor,
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 1.75.dp.toPx(),
                        cap = StrokeCap.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f), 0f)
                    )
                }
                Text(
                    text = refLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun WorkoutMmpCurveCanvas(
    uiModel: WorkoutMmpCurveUiModel,
    referenceLineColor: Color,
    goldMarkerColor: Color,
    goldLabelColor: Color,
    goldHaloColor: Color,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val primaryColor = MaterialTheme.colorScheme.primary
    val surfaceColor = MaterialTheme.colorScheme.surface
    val outlineVariantColor = MaterialTheme.colorScheme.outlineVariant
    val onSurfaceVariantColor = MaterialTheme.colorScheme.onSurfaceVariant

    val xAxisPaint = remember(density, onSurfaceVariantColor) {
        Paint().apply {
            color = onSurfaceVariantColor.toArgb()
            textSize = with(density) { 10.sp.toPx() }
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
        }
    }
    val yAxisPaint = remember(density, onSurfaceVariantColor) {
        Paint().apply {
            color = onSurfaceVariantColor.toArgb()
            textSize = with(density) { 10.sp.toPx() }
            isAntiAlias = true
            textAlign = Paint.Align.RIGHT
        }
    }
    val valuePaint = remember(density, primaryColor) {
        Paint().apply {
            color = primaryColor.toArgb()
            textSize = with(density) { 10.sp.toPx() }
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
    }
    val prValuePaint = remember(density, goldLabelColor) {
        Paint().apply {
            color = goldLabelColor.toArgb()
            textSize = with(density) { 10.sp.toPx() }
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
    }

    Canvas(modifier = modifier) {
        val leftPadding = 44.dp.toPx()
        val rightPadding = 26.dp.toPx()
        val topPadding = 22.dp.toPx()
        val bottomPadding = 22.dp.toPx()

        val plotWidth = (size.width - leftPadding - rightPadding).coerceAtLeast(1f)
        val plotHeight = (size.height - topPadding - bottomPadding).coerceAtLeast(1f)
        val maxWatts = uiModel.yAxisMaxWatts.coerceAtLeast(1.0)

        fun durationToX(duration: WorkoutMmpDuration): Float =
            leftPadding + WorkoutMmpDuration.durationToLogFraction(duration.durationSeconds) * plotWidth

        fun wattsToY(watts: Double): Float {
            val fracY = (watts / maxWatts).toFloat().coerceIn(0f, 1f)
            return topPadding + (1f - fracY) * plotHeight
        }

        // 1. Horizontal Y-axis gridlines & explicit Watt labels (Design Guidelines §2.6)
        val ySteps = 3
        for (i in 0..ySteps) {
            val frac = i.toFloat() / ySteps
            val y = topPadding + (1f - frac) * plotHeight
            val wattsLabel = "${(frac * maxWatts).roundToInt()}W"

            drawLine(
                color = outlineVariantColor.copy(alpha = 0.45f),
                start = Offset(leftPadding, y),
                end = Offset(size.width - rightPadding, y),
                strokeWidth = 1.dp.toPx()
            )
            drawContext.canvas.nativeCanvas.drawText(
                wattsLabel,
                leftPadding - 6.dp.toPx(),
                y + 3.5.dp.toPx(),
                yAxisPaint
            )
        }

        // 2. Vertical log-scale gridlines & X-axis duration labels (5s, 1m, 5m, 20m)
        WorkoutMmpDuration.entries.forEach { duration ->
            val x = durationToX(duration)
            drawLine(
                color = outlineVariantColor.copy(alpha = 0.35f),
                start = Offset(x, topPadding),
                end = Offset(x, topPadding + plotHeight),
                strokeWidth = 1.dp.toPx()
            )
            drawContext.canvas.nativeCanvas.drawText(
                duration.label,
                x,
                size.height - 4.dp.toPx(),
                xAxisPaint
            )
        }

        // 3. Dashed Reference PR Curve (All-Time or 42-Day, excluding current workout)
        val refPoints = uiModel.rows.mapNotNull { row ->
            val watts = row.activeRefWatts ?: return@mapNotNull null
            Offset(durationToX(row.duration), wattsToY(watts))
        }
        if (refPoints.size >= 2) {
            val refPath = Path().apply {
                moveTo(refPoints.first().x, refPoints.first().y)
                for (i in 1 until refPoints.size) {
                    lineTo(refPoints[i].x, refPoints[i].y)
                }
            }
            drawPath(
                path = refPath,
                color = referenceLineColor,
                style = Stroke(
                    width = 1.75.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                )
            )
        }
        refPoints.forEach { offset ->
            drawCircle(
                color = referenceLineColor,
                radius = 3.dp.toPx(),
                center = offset
            )
        }

        // 4. Solid Session MMP Curve + Vertical Gradient Fill
        val sessionPoints = uiModel.rows.mapNotNull { row ->
            val watts = row.sessionWatts ?: return@mapNotNull null
            Triple(Offset(durationToX(row.duration), wattsToY(watts)), watts, row.isAllTimePrBreakthrough)
        }

        if (sessionPoints.size >= 2) {
            val sessionPath = Path().apply {
                moveTo(sessionPoints.first().first.x, sessionPoints.first().first.y)
                for (i in 1 until sessionPoints.size) {
                    lineTo(sessionPoints[i].first.x, sessionPoints[i].first.y)
                }
            }

            val fillPath = Path().apply {
                addPath(sessionPath)
                lineTo(sessionPoints.last().first.x, topPadding + plotHeight)
                lineTo(sessionPoints.first().first.x, topPadding + plotHeight)
                close()
            }
            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        primaryColor.copy(alpha = 0.25f),
                        primaryColor.copy(alpha = 0.02f)
                    ),
                    startY = topPadding,
                    endY = topPadding + plotHeight
                )
            )

            drawPath(
                path = sessionPath,
                color = primaryColor,
                style = Stroke(
                    width = 2.5.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )
        }

        // 5. Session Peak Nodes + Value Labels (clamped within horizontal & top boundaries)
        sessionPoints.forEach { (offset, watts, isPr) ->
            if (isPr) {
                drawCircle(
                    color = goldHaloColor,
                    radius = 8.dp.toPx(),
                    center = offset
                )
            }
            drawCircle(
                color = if (isPr) goldMarkerColor else primaryColor,
                radius = if (isPr) 4.5.dp.toPx() else 4.dp.toPx(),
                center = offset
            )
            drawCircle(
                color = surfaceColor,
                radius = 2.dp.toPx(),
                center = offset
            )

            val label = "${watts.roundToInt()}W"
            val paint = if (isPr) prValuePaint else valuePaint
            val halfLabelWidth = paint.measureText(label) / 2f
            val clampedX = offset.x.coerceIn(
                leftPadding + halfLabelWidth - 4.dp.toPx(),
                size.width - rightPadding - halfLabelWidth + 8.dp.toPx()
            )
            val textY = (offset.y - 8.dp.toPx()).coerceAtLeast(topPadding - 6.dp.toPx())
            drawContext.canvas.nativeCanvas.drawText(
                label,
                clampedX,
                textY,
                paint
            )
        }
    }
}

private val previewPrSnapshot = WorkoutMmpBenchmarkQueries.Snapshot(
    workoutId = 42L,
    sessionPeaks = mapOf(
        5 to 892.0,
        60 to 465.0,
        300 to 352.0,
        1200 to 308.0
    ),
    allTimePrExcludingCurrent = mapOf(
        5 to 860.0,
        60 to 485.0,
        300 to 340.0,
        1200 to 308.0
    ),
    rolling42DayPrExcludingCurrent = mapOf(
        5 to 810.0,
        60 to 450.0,
        300 to 325.0,
        1200 to 295.0
    )
)

@Preview(name = "MMP Card - Light PR", showBackground = true, widthDp = 380)
@Composable
private fun WorkoutMmpCurveCardLightPreview() {
    ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
        Surface {
            WorkoutMmpCurveCard(
                snapshot = previewPrSnapshot,
                athleteWeightKg = 74.0,
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

@Preview(name = "MMP Card - Dark 42d", showBackground = true, widthDp = 380)
@Composable
private fun WorkoutMmpCurveCardDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
        Surface {
            WorkoutMmpCurveCard(
                snapshot = previewPrSnapshot,
                athleteWeightKg = 74.0,
                referenceMode = MmpReferenceMode.ROLLING_42_DAYS,
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

@Preview(name = "MMP Card - AMOLED", showBackground = true, widthDp = 380)
@Composable
private fun WorkoutMmpCurveCardAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true, setWindowColors = false) {
        Surface {
            WorkoutMmpCurveCard(
                snapshot = previewPrSnapshot,
                athleteWeightKg = 74.0,
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

@Preview(name = "MMP Card - First Baseline", showBackground = true, widthDp = 380)
@Composable
private fun WorkoutMmpCurveCardFirstBaselinePreview() {
    ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
        Surface {
            WorkoutMmpCurveCard(
                snapshot = WorkoutMmpBenchmarkQueries.Snapshot(
                    workoutId = 1L,
                    sessionPeaks = mapOf(5 to 680.0, 60 to 380.0, 300 to 290.0)
                ),
                athleteWeightKg = null,
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}
