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

package com.atrainingtracker.trainingtracker.ui.settings.zones

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.CockpitThemeMode
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.theme.resolveEffectiveCockpitDarkTheme
import com.atrainingtracker.trainingtracker.ui.tracking.MarkerLabelPlacement
import com.atrainingtracker.trainingtracker.ui.tracking.ScreenMode
import com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldState
import com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldView
import com.atrainingtracker.trainingtracker.ui.tracking.ThresholdMarkerStyle
import com.atrainingtracker.trainingtracker.ui.tracking.ZoneGaugeMath
import com.atrainingtracker.trainingtracker.ui.tracking.ZoneThresholdMarker
import kotlin.math.roundToInt

/**
 * Shared live theme-aware [SensorFieldView] preview tile card used across HR/Power
 * ([SettingsScreenContent]) and HRV DFA a1 ([HrvDfaA1SettingsContent]) zone configuration tabs
 * (REQ-UI-2802 / ATT-8130).
 */
@Composable
fun ZoneLivePreviewTileCard(
    fieldState: SensorFieldState,
    modifier: Modifier = Modifier
) {
    val isSystemDark = isSystemInDarkTheme()
    val cockpitThemeMode = remember {
        try {
            TrainingApplication.getCockpitThemeMode()
        } catch (_: Exception) {
            CockpitThemeMode.SYSTEM
        }
    }
    val isCockpitDark = resolveEffectiveCockpitDarkTheme(cockpitThemeMode, isSystemDark)

    Box(
        modifier = resolveZonePreviewContainerModifier(modifier)
    ) {
        ATrainingTrackerTheme(
            darkTheme = isCockpitDark,
            amoled = isCockpitDark,
            setWindowColors = false
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.medium
            ) {
                SensorFieldView(
                    fieldState = fieldState,
                    modifier = Modifier.fillMaxSize(),
                    screenMode = ScreenMode.TRACKING
                )
            }
        }
    }
}

/**
 * Modifier applied to the container wrapping the live preview [SensorFieldView] in [SettingsScreenContent].
 *
 * Applies [IntrinsicSize.Min] bounding to prevent vertical collapsing under scrollable parent containers
 * (`REQ-UI-441` / `ATT-5071`, Rule 67, Design Guideline 5.14).
 */
fun resolveZonePreviewContainerModifier(baseModifier: Modifier = Modifier): Modifier =
    baseModifier
        .fillMaxWidth()
        .height(IntrinsicSize.Min)
        .padding(vertical = 4.dp)


/**
 * Compact zone-tinted bordered selector pill for the live zone preview row (`REQ-UI-384` / Rule 38).
 * Replaces Material 3 `FilterChip` + `leadingIcon` so that all 5 (HR) or 7 (Cycling Power) zones
 * render on a single line without vertical character wrapping (`"Z\n1"`..`"Z\n7"`).
 */
@Composable
fun ZonePreviewPill(
    label: String,
    zoneColor: androidx.compose.ui.graphics.Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        selected = selected,
        onClick = onClick,
        modifier = modifier.heightIn(min = 36.dp),
        shape = RoundedCornerShape(8.dp),
        color = zoneColor.copy(alpha = if (selected) 0.28f else 0.12f),
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) zoneColor else zoneColor.copy(alpha = 0.6f)
        )
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
fun ZoneDisplayToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}


@Composable
fun ZoneRow(
    zoneLabel: String,
    minValue: Int,
    maxValue: Int,
    onMinChange: (Int) -> Unit,
    onMaxChange: (Int) -> Unit,
    minEnabled: Boolean = true,
    maxEnabled: Boolean = true,
    minAllowed: Int? = null,
    maxAllowed: Int? = null,
    containerColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.surface
) {
    val tintAlpha = TTColor.resolveZoneBackgroundTintAlpha(MaterialTheme.colorScheme)
    Card(
        // Theme-aware zone background tint alpha (0.12f Light, 0.28f Dark/AMOLED; REQ-UI-172.2, ATT-10892)
        colors = CardDefaults.cardColors(
            containerColor = containerColor.copy(alpha = tintAlpha)
                .compositeOver(MaterialTheme.colorScheme.surface)
        ),
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium
    ) {
        // Row with IntrinsicSize.Min allows the Spacer to match the Column height
        Row(modifier = Modifier.height(IntrinsicSize.Min)) {

            // 1. The Indicator Strip (Solid Color)
            Spacer(
                modifier = Modifier
                    .width(6.dp)
                    .fillMaxHeight()
                    .background(containerColor)
            )

            // 2. The Content
            Column(
                modifier = Modifier.padding(12.dp)
            ) {
                Text(
                    text = zoneLabel,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Min Field
                    Box(modifier = Modifier.weight(1f)) {
                        IntegerInputField(
                            label = stringResource(R.string.label_min),
                            currentValue = minValue,
                            onValueChange = onMinChange,
                            enabled = minEnabled
                        )
                    }
                    // Max Field
                    Box(modifier = Modifier.weight(1f)) {
                        IntegerInputField(
                            label = stringResource(R.string.label_max),
                            currentValue = maxValue,
                            onValueChange = onMaxChange,
                            enabled = maxEnabled,
                            minAllowed = minAllowed,
                            maxAllowed = maxAllowed
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun IntegerInputField(
    label: String,
    currentValue: Int,
    onValueChange: (Int) -> Unit,
    enabled: Boolean = true,
    minAllowed: Int? = null,
    maxAllowed: Int? = null
) {
    var textState by remember(currentValue) { mutableStateOf(currentValue.toString()) }
    val isOutOfRange = (minAllowed != null && currentValue < minAllowed) || (maxAllowed != null && currentValue > maxAllowed)

    OutlinedTextField(
        value = if (enabled) textState else "--",
        onValueChange = { input ->
            if (input.all { it.isDigit() }) {
                textState = input
                if (input.isNotEmpty()) {
                    input.toIntOrNull()?.let(onValueChange)
                } else {
                    onValueChange(0)
                }
            }
        },
        label = { Text(label) },
        enabled = enabled,
        readOnly = !enabled,
        isError = enabled && isOutOfRange,
        supportingText = if (enabled && isOutOfRange && minAllowed != null && maxAllowed != null) {
            {
                Text(
                    text = stringResource(R.string.zone_calc_error_monotonicity, minAllowed, maxAllowed),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        } else null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
}

/**
 * Always-visible proportional **Zone & Threshold Overview Bar** rendered inside the Zones
 * Settings tabs (`HR_RUN`, `HR_BIKE`, `PWR_BIKE`), updating live as zone cutoffs or physiological
 * thresholds change (`REQ-SET-137.3`, `ATT-9626`).
 *
 * Draws proportionally weighted zone segments (`Z1`..`Z5` or `Z1`..`Z7`), AMOLED-safe contrasting
 * threshold ticks, and collision-free clamped marker labels below the track.
 */
@Composable
fun ZoneThresholdOverviewBar(
    zoneType: SettingsDataStore.ZoneType,
    cutoffs: List<Int>,
    markers: List<ZoneThresholdMarker>,
    modifier: Modifier = Modifier
) {
    val isPower = (zoneType == SettingsDataStore.ZoneType.PWR_BIKE)
    val segmentColors = if (isPower) ZoneGaugeMath.POWER_SEGMENT_COLORS else ZoneGaugeMath.HR_SEGMENT_COLORS
    val segmentWeights = remember(cutoffs, isPower) {
        ZoneGaugeMath.calculateSegmentWeights(cutoffs, isPower)
    }
    val placements = remember(markers) {
        ZoneGaugeMath.resolveMarkerLabelPlacements(
            markers = markers,
            staggerThreshold = 0.22f
        )
    }
    val maxLane = placements.maxOfOrNull { it.lane } ?: -1
    val barShape = RoundedCornerShape(7.dp)
    val borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("zone_threshold_overview_bar"),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = stringResource(R.string.zone_threshold_overview_title),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            // Proportional Z1..Zn segment caption row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                segmentColors.indices.forEach { idx ->
                    val weight = segmentWeights.getOrElse(idx) { 1f }.coerceAtLeast(0.001f)
                    Box(
                        modifier = Modifier.weight(weight),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Z${idx + 1}",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    if (idx < segmentColors.lastIndex) {
                        Spacer(modifier = Modifier.width(1.dp))
                    }
                }
            }

            // Proportional zone bar + contrasting AMOLED-safe threshold pins
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(20.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(12.dp)
                        .clip(barShape)
                        .border(BorderStroke(0.5.dp, borderColor), barShape)
                ) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        segmentColors.forEachIndexed { idx, color ->
                            val weight = segmentWeights.getOrElse(idx) { 1f }.coerceAtLeast(0.001f)
                            Box(
                                modifier = Modifier
                                    .weight(weight)
                                    .fillMaxHeight()
                                    .background(color)
                            )
                            if (idx < segmentColors.lastIndex) {
                                Spacer(
                                    modifier = Modifier
                                        .width(1.dp)
                                        .fillMaxHeight()
                                        .background(MaterialTheme.colorScheme.surface)
                                )
                            }
                        }
                    }
                }

                if (markers.isNotEmpty()) {
                    val markersSummary = markers.joinToString(", ") { marker ->
                        if (marker.rawValue != null) "${marker.label} ${marker.rawValue}" else marker.label
                    }
                    val markersCd = stringResource(R.string.zone_threshold_markers_cd, markersSummary)
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("zone_overview_marker_pins")
                            .semantics { contentDescription = markersCd }
                    ) {
                        val halfHalo = 2.dp.toPx()
                        val haloWidth = 4.dp.toPx()
                        val coreWidth = 2.dp.toPx()
                        val haloColor = TTColor.ZoneThresholdMarkerHalo

                        markers.forEach { marker ->
                            val cx = (marker.fraction.coerceIn(0.0f, 1.0f) * size.width)
                                .coerceIn(halfHalo, (size.width - halfHalo).coerceAtLeast(halfHalo))
                            val coreColor = when (marker.style) {
                                ThresholdMarkerStyle.CRITICAL_POWER -> TTColor.ZoneThresholdMarkerCp
                                ThresholdMarkerStyle.AEROBIC_THRESHOLD -> TTColor.ZoneThresholdMarkerAerobic
                                ThresholdMarkerStyle.PRIMARY_THRESHOLD,
                                ThresholdMarkerStyle.CEILING -> TTColor.ZoneThresholdMarkerPrimary
                            }
                            drawLine(
                                color = haloColor,
                                start = Offset(cx, 1.dp.toPx()),
                                end = Offset(cx, size.height - 1.dp.toPx()),
                                strokeWidth = haloWidth,
                                cap = StrokeCap.Round
                            )
                            drawLine(
                                color = coreColor,
                                start = Offset(cx, 1.dp.toPx()),
                                end = Offset(cx, size.height - 1.dp.toPx()),
                                strokeWidth = coreWidth,
                                cap = StrokeCap.Round
                            )
                        }
                    }
                }
            }

            // Collision-free clamped marker label lanes below the bar
            if (maxLane >= 0) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    for (lane in 0..maxLane) {
                        val lanePlacements = placements.filter { it.lane == lane }
                        if (lanePlacements.isNotEmpty()) {
                            ThresholdMarkerLabelRow(placements = lanePlacements)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Custom clamped horizontal row placing each marker label centered at its proportional bar fraction
 * while clamping strictly within `[0 .. maxWidth - width]` so edge markers (`HRmax`, `LT1`) never clip.
 */
@Composable
private fun ThresholdMarkerLabelRow(
    placements: List<MarkerLabelPlacement>,
    modifier: Modifier = Modifier
) {
    Layout(
        modifier = modifier.fillMaxWidth(),
        content = {
            placements.forEach { placement ->
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier.testTag("zone_overview_marker_label_${placement.label}")
                ) {
                    Text(
                        text = placement.label,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }
    ) { measurables, constraints ->
        val childConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val placeables = measurables.map { it.measure(childConstraints) }
        val maxWidth = constraints.maxWidth
        val rowHeight = placeables.maxOfOrNull { it.height } ?: 0
        val minGapPx = 4.dp.roundToPx()

        layout(width = maxWidth, height = rowHeight) {
            var nextMinX = 0
            placeables.forEachIndexed { index, placeable ->
                val anchor = placements[index].anchorFraction.coerceIn(0.0f, 1.0f)
                val idealX = (anchor * maxWidth).roundToInt() - (placeable.width / 2)
                val maxAllowedX = (maxWidth - placeable.width).coerceAtLeast(0)
                val x = idealX.coerceIn(nextMinX.coerceAtMost(maxAllowedX), maxAllowedX)
                placeable.placeRelative(x = x, y = 0)
                nextMinX = x + placeable.width + minGapPx
            }
        }
    }
}

@Preview(name = "ZoneThresholdOverviewBar Power - Light", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Composable
private fun ZoneThresholdOverviewBarPowerLightPreview() {
    val cutoffs = listOf(149, 203, 243, 284, 324, 405)
    ATrainingTrackerTheme(darkTheme = false) {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.padding(16.dp)) {
            ZoneThresholdOverviewBar(
                zoneType = SettingsDataStore.ZoneType.PWR_BIKE,
                cutoffs = cutoffs,
                markers = listOf(
                    ZoneThresholdMarker("LT1", 0.27f, ThresholdMarkerStyle.AEROBIC_THRESHOLD, 205),
                    ZoneThresholdMarker("FTP", 0.48f, ThresholdMarkerStyle.PRIMARY_THRESHOLD, 270),
                    ZoneThresholdMarker("CP", 0.51f, ThresholdMarkerStyle.CRITICAL_POWER, 280)
                )
            )
        }
    }
}

@Preview(name = "ZoneThresholdOverviewBar HR - AMOLED Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ZoneThresholdOverviewBarHrAmoledPreview() {
    val cutoffs = listOf(132, 145, 158, 171)
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        Surface(color = Color.Black, modifier = Modifier.padding(16.dp)) {
            ZoneThresholdOverviewBar(
                zoneType = SettingsDataStore.ZoneType.HR_RUN,
                cutoffs = cutoffs,
                markers = listOf(
                    ZoneThresholdMarker("LT1", 0.36f, ThresholdMarkerStyle.AEROBIC_THRESHOLD, 145),
                    ZoneThresholdMarker("LTHR", 0.80f, ThresholdMarkerStyle.PRIMARY_THRESHOLD, 166),
                    ZoneThresholdMarker("HRmax", 1.00f, ThresholdMarkerStyle.CEILING, 188)
                )
            )
        }
    }
}

