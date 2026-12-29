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

package com.atrainingtracker.trainingtracker.ui.aftermath.milestones

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.aftermath.TriathlonSplits
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.TriathlonSplitsDisplayStrip
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import java.util.Locale

private const val GRID_SOLID_ALPHA = 0.4f
private const val GRID_DASHED_ALPHA = 0.25f
private const val GRID_VERTICAL_ALPHA = 0.22f
private const val GRID_MID_FRACTION = 0.5f
private const val H_GRID_DASH_PX = 8f
private const val V_GRID_DASH_PX = 6f
private const val V_GRID_MIN_X = 0.05f
private const val V_GRID_MAX_X = 0.95f
private const val AXIS_TEXT_BASELINE_FACTOR = 0.35f
private const val EDGE_TICK_EPSILON = 0.01f
private const val AGE_GROUP_DASH_ON_PX = 12f
private const val AGE_GROUP_DASH_OFF_PX = 6f
private const val SELECTED_HALO_ALPHA = 0.28f

internal data class ChartPlotBounds(
    val leftPad: Float,
    val topPad: Float,
    val plotW: Float,
    val plotH: Float
)

internal data class PrBadgeStyle(
    val leftBound: Float,
    val rightBound: Float,
    val topBound: Float,
    val containerColor: Color,
    val borderColor: Color,
    val textPaint: android.graphics.Paint
)

internal data class ChartAxesSpec(
    val leftPad: Float,
    val rightPad: Float,
    val topPad: Float,
    val plotH: Float,
    val yTop: String,
    val yMid: String,
    val yBottom: String,
    val xStartFallback: String,
    val xEndFallback: String,
    val xTicks: List<ChartAxisTick>,
    val minEpochSec: Long?,
    val maxEpochSec: Long?,
    val pointCount: Int,
    val locale: Locale
) {
    fun hasMultiPointEpochSpan(): Boolean {
        val spanPositive = minEpochSec != null && maxEpochSec != null && maxEpochSec > minEpochSec
        return pointCount > 1 && spanPositive
    }
}

private data class PositionedXTick(
    val tick: ChartAxisTick,
    val textLeft: Float,
    val textRight: Float,
    val gridX: Float
)

@StringRes
internal fun triathlonDisciplineLabelRes(discipline: TriathlonTrendDiscipline): Int = when (discipline) {
    TriathlonTrendDiscipline.TOTAL -> R.string.race_history_tri_discipline_total
    TriathlonTrendDiscipline.SWIM -> R.string.race_result_split_swim
    TriathlonTrendDiscipline.BIKE -> R.string.race_result_split_bike
    TriathlonTrendDiscipline.RUN -> R.string.race_result_split_run
}

/**
 * Compact bordered/tinted pill selector (`Total | Swim | Bike | Run`) for Triathlon split trends
 * (`REQ-REV-027.3.2`, `Design Guidelines §1.2` & `§5.6 Rule 38`, `ATT-10738`).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TriathlonDisciplineSelectorRow(
    selected: TriathlonTrendDiscipline,
    onSelect: (TriathlonTrendDiscipline) -> Unit,
    modifier: Modifier = Modifier
) {
    FlowRow(
        modifier = modifier
            .fillMaxWidth()
            .testTag(RaceHistoryTestTags.TRIATHLON_DISCIPLINE_ROW),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        TriathlonTrendDiscipline.entries.forEach { discipline ->
            val isSelected = discipline == selected
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (isSelected) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surface
                },
                border = BorderStroke(
                    width = 1.dp,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    }
                ),
                modifier = Modifier
                    .heightIn(min = 36.dp)
                    .selectable(
                        selected = isSelected,
                        onClick = { onSelect(discipline) },
                        role = Role.Tab
                    )
                    .testTag(RaceHistoryTestTags.triathlonDisciplineChip(discipline.key))
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = stringResource(triathlonDisciplineLabelRes(discipline)),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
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
internal fun formatPlacementSummary(
    prefix: String,
    place: Int?,
    total: Int?,
    pct: Double?
): String? {
    if (place == null) return null
    val rankPart = if (total != null && total >= place) {
        stringResource(R.string.race_history_rank_of_format, place, total)
    } else {
        stringResource(R.string.race_history_rank_format, place)
    }
    val pctPart = pct?.let {
        " (${stringResource(R.string.race_history_top_percent_format, it)})"
    }.orEmpty()
    return "$prefix $rankPart$pctPart"
}

@Composable
internal fun ChartSeriesLegendItem(
    color: Color,
    label: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(color = color, shape = CircleShape)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
internal fun SelectedRacePointBanner(
    entry: EvaluatedRaceEntry,
    primaryValue: String,
    secondaryValue: String,
    showPrBadge: Boolean,
    onOpenWorkout: (Long) -> Unit,
    triathlonSplits: TriathlonSplits? = null,
    highlightedTriathlonLegKey: String? = null
) {
    val epicColors = TTColor.epicBadgeColors()
    val linkedId = entry.workoutId
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(RaceHistoryTestTags.SELECTED_POINT_DETAIL)
            .then(
                if (linkedId != null) Modifier.clickable { onOpenWorkout(linkedId) } else Modifier
            ),
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SelectedRacePointHeaderRow(
                entry = entry,
                primaryValue = primaryValue,
                secondaryValue = secondaryValue,
                showPrBadge = showPrBadge,
                epicColors = epicColors,
                showOpenLink = linkedId != null
            )
            if (triathlonSplits != null && RaceHistoryChartMath.hasMainLegSplitTime(triathlonSplits)) {
                TriathlonSplitsDisplayStrip(
                    splits = triathlonSplits,
                    highlightedLegKey = highlightedTriathlonLegKey,
                    showTransitions = false,
                    modifier = Modifier.testTag(RaceHistoryTestTags.SELECTED_POINT_SPLITS)
                )
            }
        }
    }
}

@Composable
private fun SelectedRacePointHeaderRow(
    entry: EvaluatedRaceEntry,
    primaryValue: String,
    secondaryValue: String,
    showPrBadge: Boolean,
    epicColors: TTColor.EpicBadgeColors,
    showOpenLink: Boolean
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = entry.eventName,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (showPrBadge) {
                    SelectedRacePrPill(epicColors = epicColors)
                }
            }
            Text(
                text = primaryValue,
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = listOf(entry.displayDate, secondaryValue)
                    .filter { it.isNotBlank() }
                    .joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (showOpenLink) {
            SelectedRaceOpenWorkoutLink()
        }
    }
}

@Composable
private fun SelectedRaceOpenWorkoutLink() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = stringResource(R.string.race_history_open_workout),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            softWrap = false
        )
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun SelectedRacePrPill(epicColors: TTColor.EpicBadgeColors) {
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = epicColors.container,
        border = BorderStroke(0.75.dp, epicColors.accent.copy(alpha = 0.6f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.EmojiEvents,
                contentDescription = null,
                tint = epicColors.accent,
                modifier = Modifier.size(11.dp)
            )
            Text(
                text = stringResource(R.string.race_history_pr_badge),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = epicColors.onContainer,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
internal fun rememberAxisPaint(
    color: Color,
    textSizePx: Float,
    bold: Boolean = false
): android.graphics.Paint {
    val argb = color.toArgb()
    return remember(argb, textSizePx, bold) {
        android.graphics.Paint().apply {
            isAntiAlias = true
            this.color = argb
            textSize = textSizePx
            typeface = if (bold) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
        }
    }
}

internal fun DrawScope.drawGridAndAxes(
    spec: ChartAxesSpec,
    gridColor: Color,
    textPaint: android.graphics.Paint
) {
    val strokePx = 1.dp.toPx()
    val plotRight = size.width - spec.rightPad
    val plotW = (plotRight - spec.leftPad).coerceAtLeast(1f)
    val midY = spec.topPad + spec.plotH * GRID_MID_FRACTION
    val bottomY = spec.topPad + spec.plotH

    drawLine(
        color = gridColor.copy(alpha = GRID_SOLID_ALPHA),
        start = Offset(spec.leftPad, spec.topPad),
        end = Offset(plotRight, spec.topPad),
        strokeWidth = strokePx
    )
    drawLine(
        color = gridColor.copy(alpha = GRID_DASHED_ALPHA),
        start = Offset(spec.leftPad, midY),
        end = Offset(plotRight, midY),
        strokeWidth = strokePx,
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(H_GRID_DASH_PX, H_GRID_DASH_PX), 0f)
    )
    drawLine(
        color = gridColor.copy(alpha = GRID_SOLID_ALPHA),
        start = Offset(spec.leftPad, bottomY),
        end = Offset(plotRight, bottomY),
        strokeWidth = strokePx
    )

    val visibleXTicks = resolveAdaptiveVisibleXTicks(spec, plotW, textPaint, minGapPx = 8.dp.toPx())
    val verticalDash = PathEffect.dashPathEffect(floatArrayOf(V_GRID_DASH_PX, V_GRID_DASH_PX), 0f)
    for (positioned in visibleXTicks) {
        if (positioned.tick.normalizedX > V_GRID_MIN_X && positioned.tick.normalizedX < V_GRID_MAX_X) {
            drawLine(
                color = gridColor.copy(alpha = GRID_VERTICAL_ALPHA),
                start = Offset(positioned.gridX, spec.topPad),
                end = Offset(positioned.gridX, bottomY),
                strokeWidth = strokePx,
                pathEffect = verticalDash
            )
        }
    }

    val textOffset = textPaint.textSize * AXIS_TEXT_BASELINE_FACTOR
    val xBaseline = size.height - 4.dp.toPx()
    drawContext.canvas.nativeCanvas.apply {
        if (spec.yTop.isNotEmpty()) drawText(spec.yTop, 2.dp.toPx(), spec.topPad + textOffset, textPaint)
        if (spec.yMid.isNotEmpty()) drawText(spec.yMid, 2.dp.toPx(), midY + textOffset, textPaint)
        if (spec.yBottom.isNotEmpty()) drawText(spec.yBottom, 2.dp.toPx(), bottomY + textOffset, textPaint)
        for (positioned in visibleXTicks) {
            drawText(positioned.tick.label, positioned.textLeft, xBaseline, textPaint)
        }
    }
}

private fun resolveAdaptiveVisibleXTicks(
    spec: ChartAxesSpec,
    plotW: Float,
    textPaint: android.graphics.Paint,
    minGapPx: Float
): List<PositionedXTick> {
    val candidates = resolveCandidateXTicks(spec, plotW, textPaint, minGapPx)
    val positioned = positionXAxisTicks(candidates, spec.leftPad, plotW, textPaint)
    return filterNonOverlappingXTicks(positioned, minGapPx)
}

private fun resolveCandidateXTicks(
    spec: ChartAxesSpec,
    plotW: Float,
    textPaint: android.graphics.Paint,
    minGapPx: Float
): List<ChartAxisTick> = when {
    spec.hasMultiPointEpochSpan() -> {
        val sampleWidth = spec.xTicks.maxOfOrNull { textPaint.measureText(it.label) }
            ?: textPaint.measureText("2024")
        val comfortableGapPx = minGapPx * 2f
        val maxTicks = RaceHistoryChartMath.computeAdaptiveMaxTicks(plotW, sampleWidth, comfortableGapPx)
        RaceHistoryChartMath.computeTimeAxisTicks(
            minEpochSec = spec.minEpochSec ?: 0L,
            maxEpochSec = spec.maxEpochSec ?: 0L,
            pointCount = spec.pointCount,
            locale = spec.locale,
            desiredTickCount = maxTicks
        )
    }
    spec.xTicks.isNotEmpty() -> spec.xTicks
    else -> buildList {
        if (spec.xStartFallback.isNotEmpty()) add(ChartAxisTick(0f, spec.xStartFallback))
        if (spec.xEndFallback.isNotEmpty()) add(ChartAxisTick(1f, spec.xEndFallback))
    }
}

private fun positionXAxisTicks(
    candidates: List<ChartAxisTick>,
    leftPad: Float,
    plotW: Float,
    textPaint: android.graphics.Paint
): List<PositionedXTick> {
    val plotRight = leftPad + plotW
    return candidates.map { tick ->
        val w = textPaint.measureText(tick.label)
        val gridX = leftPad + tick.normalizedX * plotW
        val rawLeft = when {
            tick.normalizedX <= EDGE_TICK_EPSILON -> leftPad
            tick.normalizedX >= 1f - EDGE_TICK_EPSILON -> plotRight - w
            else -> gridX - w / 2f
        }
        val clampedLeft = rawLeft.coerceIn(leftPad, (plotRight - w).coerceAtLeast(leftPad))
        PositionedXTick(tick = tick, textLeft = clampedLeft, textRight = clampedLeft + w, gridX = gridX)
    }
}

private fun filterNonOverlappingXTicks(
    positioned: List<PositionedXTick>,
    minGapPx: Float
): List<PositionedXTick> = when {
    positioned.size <= 1 -> positioned
    positioned.first().textRight + minGapPx > positioned.last().textLeft -> listOf(positioned.first())
    else -> buildList {
        val first = positioned.first()
        val last = positioned.last()
        add(first)
        var prevRight = first.textRight
        for (i in 1 until positioned.lastIndex) {
            val item = positioned[i]
            if (item.textLeft >= prevRight + minGapPx && item.textRight <= last.textLeft - minGapPx) {
                add(item)
                prevRight = item.textRight
            }
        }
        add(last)
    }
}

internal fun DrawScope.drawPrCalloutBadge(
    anchor: Offset,
    label: String,
    style: PrBadgeStyle
) {
    val padH = 5.dp.toPx()
    val padV = 2.dp.toPx()
    val textW = style.textPaint.measureText(label)
    val badgeW = textW + padH * 2f
    val badgeH = style.textPaint.textSize + padV * 2f
    val maxLeft = (style.rightBound - badgeW).coerceAtLeast(style.leftBound)
    val desiredLeft = (anchor.x - badgeW / 2f).coerceIn(style.leftBound, maxLeft)
    val aboveTop = anchor.y - 10.dp.toPx() - badgeH
    val badgeTop = if (aboveTop >= style.topBound) aboveTop else anchor.y + 10.dp.toPx()

    drawRoundRect(
        color = style.containerColor,
        topLeft = Offset(desiredLeft, badgeTop),
        size = Size(badgeW, badgeH),
        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
    )
    drawRoundRect(
        color = style.borderColor.copy(alpha = TTAlpha.Medium),
        topLeft = Offset(desiredLeft, badgeTop),
        size = Size(badgeW, badgeH),
        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
        style = Stroke(width = 1.dp.toPx())
    )
    drawContext.canvas.nativeCanvas.drawText(
        label,
        desiredLeft + padH,
        badgeTop + badgeH - padV - 1.dp.toPx(),
        style.textPaint
    )
}

internal fun DrawScope.drawPlacementPolylineAndMarkers(
    points: List<RacePlacementPoint>,
    lineColor: Color,
    surfaceColor: Color,
    selectedEntryKey: String?,
    dashed: Boolean,
    bounds: ChartPlotBounds
) {
    if (points.isEmpty()) return
    val coords = points.map { p ->
        Offset(
            x = bounds.leftPad + p.normalizedX * bounds.plotW,
            y = bounds.topPad + (1f - p.normalizedY) * bounds.plotH
        )
    }

    if (coords.size >= 2) {
        val path = Path().apply {
            moveTo(coords.first().x, coords.first().y)
            for (i in 1 until coords.size) lineTo(coords[i].x, coords[i].y)
        }
        val dashEffect = if (dashed) {
            PathEffect.dashPathEffect(floatArrayOf(AGE_GROUP_DASH_ON_PX, AGE_GROUP_DASH_OFF_PX), 0f)
        } else {
            null
        }
        drawPath(
            path = path,
            color = lineColor,
            style = Stroke(
                width = 2.4.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
                pathEffect = dashEffect
            )
        )
    }

    for (i in points.indices) {
        val pt = points[i]
        val c = coords[i]
        if (pt.entry.entryKey == selectedEntryKey) {
            drawCircle(color = lineColor.copy(alpha = SELECTED_HALO_ALPHA), radius = 9.5.dp.toPx(), center = c)
        }
        if (pt.isPodium) {
            drawCircle(color = TTColor.Gold, radius = 6.dp.toPx(), center = c)
            drawCircle(color = lineColor, radius = 3.5.dp.toPx(), center = c)
        } else {
            drawCircle(color = lineColor, radius = 4.5.dp.toPx(), center = c)
            drawCircle(color = surfaceColor, radius = 2.dp.toPx(), center = c)
        }
    }
}
