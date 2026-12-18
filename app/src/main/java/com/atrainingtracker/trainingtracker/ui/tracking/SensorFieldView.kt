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

package com.atrainingtracker.trainingtracker.ui.tracking

import android.content.Context
import androidx.compose.foundation.BorderStroke
import com.atrainingtracker.trainingtracker.ui.components.WPrimeBatteryGaugeBar
import com.atrainingtracker.trainingtracker.ui.components.W_PRIME_BATTERY_GAUGE_HEIGHT
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CardElevation
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Typography
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.settings.TelemetryGraphColorPreferences
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.theme.TelemetryGraphColor
import com.atrainingtracker.trainingtracker.ui.tracking.typography.LocalCockpitTypography


enum class ViewSize {
    XSMALL, SMALL, NORMAL, LARGE, XLARGE, HUGE, XHUGE, XXHUGE, XXXHUGE
}

/**
 * An extension function that returns the localized display name for a ViewSize from string resources.
 */
fun ViewSize.getDisplayName(context: Context): String {
    val resourceId = when (this) {
        ViewSize.XSMALL -> R.string.view_size_xsmall
        ViewSize.SMALL -> R.string.view_size_small
        ViewSize.NORMAL -> R.string.view_size_normal
        ViewSize.LARGE -> R.string.view_size_large
        ViewSize.XLARGE -> R.string.view_size_xlarge
        ViewSize.HUGE -> R.string.view_size_huge
        ViewSize.XHUGE -> R.string.view_size_xhuge
        ViewSize.XXHUGE -> R.string.view_size_xxhuge
        ViewSize.XXXHUGE -> R.string.view_size_xxxhuge
    }
    return context.getString(resourceId)
}

/**
 * Resolves the typography style for the primary sensor metric value, enforcing configured or default font family and weight (ATT-1264, ATT-1751 / REQ-UI-212).
 */
fun getSensorValueTextStyle(
    viewSize: ViewSize,
    typography: Typography,
    fontFamily: FontFamily? = null,
    fontWeight: FontWeight = FontWeight.SemiBold
): TextStyle {
    val baseStyle = when (viewSize) {
        ViewSize.XSMALL -> typography.headlineSmall.copy(fontSize = 20.sp)
        ViewSize.SMALL -> typography.headlineMedium
        ViewSize.NORMAL -> typography.displaySmall
        ViewSize.LARGE -> typography.displayMedium
        ViewSize.XLARGE -> typography.displayLarge.copy(fontSize = 50.sp)
        ViewSize.HUGE -> typography.displayLarge.copy(fontSize = 76.sp)
        ViewSize.XHUGE -> typography.displayLarge.copy(fontSize = 100.sp)
        ViewSize.XXHUGE -> typography.displayLarge.copy(fontSize = 140.sp)
        ViewSize.XXXHUGE -> typography.displayLarge.copy(fontSize = 180.sp)
    }
    return if (fontFamily != null) {
        baseStyle.copy(fontWeight = fontWeight, fontFamily = fontFamily)
    } else {
        baseStyle.copy(fontWeight = fontWeight)
    }
}

/**
 * Resolves the typography style for the sensor metric unit annotation (ATT-1264, ATT-1751 / REQ-UI-212).
 */
fun getSensorUnitTextStyle(
    viewSize: ViewSize,
    typography: Typography,
    fontFamily: FontFamily? = null
): TextStyle {
    val baseStyle = when (viewSize) {
        ViewSize.XSMALL -> typography.bodySmall.copy(fontSize = 10.sp)
        ViewSize.SMALL -> typography.bodySmall
        ViewSize.NORMAL -> typography.bodyLarge
        ViewSize.LARGE -> typography.headlineSmall
        ViewSize.XLARGE -> typography.headlineMedium.copy(fontSize = 32.sp)
        ViewSize.HUGE -> typography.headlineMedium.copy(fontSize = 40.sp)
        ViewSize.XHUGE -> typography.headlineLarge.copy(fontSize = 48.sp)
        ViewSize.XXHUGE -> typography.headlineLarge.copy(fontSize = 56.sp)
        ViewSize.XXXHUGE -> typography.headlineLarge.copy(fontSize = 64.sp)
    }
    return if (fontFamily != null) baseStyle.copy(fontFamily = fontFamily) else baseStyle
}

/**
 * Resolves the ZoneGaugeBar track height dynamically based on tile [ViewSize] and display mode (REQ-UI-436).
 * In bar-only mode (!showValue && showBar), expands track height to fill vertical tile space cleanly.
 */
fun resolveZoneGaugeTrackHeight(viewSize: ViewSize, isBarOnly: Boolean): Dp =
    if (isBarOnly) {
        when {
            viewSize <= ViewSize.SMALL -> 10.dp
            viewSize == ViewSize.NORMAL -> 14.dp
            viewSize == ViewSize.LARGE -> 18.dp
            else -> 22.dp
        }
    } else {
        6.dp
    }

/**
 * Resolves the PedalPowerBalanceBar track height dynamically based on tile [ViewSize] and display mode (REQ-UI-436).
 */
fun resolvePedalBalanceTrackHeight(viewSize: ViewSize, isBarOnly: Boolean): Dp =
    if (isBarOnly) {
        when {
            viewSize <= ViewSize.SMALL -> 12.dp
            viewSize == ViewSize.NORMAL -> 16.dp
            viewSize == ViewSize.LARGE -> 20.dp
            else -> 24.dp
        }
    } else {
        8.dp
    }

/**
 * Resolves the WPrimeBatteryGaugeBar height dynamically based on tile [ViewSize] and display mode (REQ-UI-436).
 */
fun resolveWPrimeBatteryHeight(viewSize: ViewSize, isBarOnly: Boolean): Dp =
    if (isBarOnly) {
        when {
            viewSize <= ViewSize.SMALL -> 14.dp
            viewSize == ViewSize.NORMAL -> 20.dp
            viewSize == ViewSize.LARGE -> 26.dp
            else -> 32.dp
        }
    } else {
        W_PRIME_BATTERY_GAUGE_HEIGHT
    }

/**
 * Resolves the effective [SparklineZoneThresholds] for a Cockpit tile sparkline (`REQ-TRK-082`, `REQ-TRK-103.3`).
 * When rendering [ScreenMode.CONFIGURATION] previews without live samples (`!hasLiveSamples && !isPlaceholder`),
 * maps sensors whose real physiological cutoffs differ from [DEFAULT_PREVIEW_SPARKLINE_SAMPLES] (`130..171`)
 * (`W_PRIME_BAL` and Running Dynamics form sensors `VO`/`GCT`/`VR`) onto preview-calibrated thresholds so the
 * multi-zone gradient previews faithfully instead of collapsing into a monochrome band.
 */
internal fun resolveEffectiveSparklineZoneThresholds(
    sensorType: SensorType?,
    graphColor: String,
    configuredThresholds: SparklineZoneThresholds?,
    hasLiveSamples: Boolean,
    isPlaceholder: Boolean
): SparklineZoneThresholds? {
    if (graphColor != "DYNAMIC_ZONE") return null
    val needsPreviewCalibration = sensorType == SensorType.W_PRIME_BAL ||
        RunningDynamicsFormGaugeMath.isFormGaugeSensor(sensorType)
    return if (!hasLiveSamples && !isPlaceholder && needsPreviewCalibration) {
        resolvePreviewSparklineZoneThresholds(sensorType, graphColor)
    } else {
        configuredThresholds
    }
}

private val HRV_METRIC_TYPES: Set<SensorType> = setOf(
    SensorType.HRV_DFA_A1,
    SensorType.HRV_RMSSD,
    SensorType.RR_INTERVAL,
    SensorType.HRV_ARTIFACT_RATE,
    SensorType.HRV_SDNN
)

/**
 * A Composable that displays a single sensor field.
 * It is a "dumb" component that simply renders the FieldState it's given.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SensorFieldView(
    fieldState: SensorFieldState,
    modifier: Modifier = Modifier,
    screenMode: ScreenMode,
    isSelectedForMove: Boolean = false,
    shape: Shape = RectangleShape,
    cardElevation: CardElevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    border: BorderStroke? = if (isSelectedForMove) {
        BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    },
    onStartMove: () -> Unit = {},
    onEdit: () -> Unit = {},
    onDelete: () -> Unit = {}
) {
    val isWarning = fieldState.wPrimeBatteryState?.isWarning == true
    val warningBorderColor = MaterialTheme.colorScheme.error
    val effectiveBorder = remember(border, isSelectedForMove, isWarning, warningBorderColor) {
        if (isSelectedForMove) {
            border
        } else if (isWarning) {
            BorderStroke(1.5.dp, warningBorderColor)
        } else {
            border
        }
    }

    val cockpitTypography = LocalCockpitTypography.current
    val typography = MaterialTheme.typography
    val colorScheme = MaterialTheme.colorScheme
    // Determine text styles based on size and cockpit typography (remembered per viewSize/typography).
    val baseValueStyle = remember(fieldState.viewSize, typography, cockpitTypography) {
        getSensorValueTextStyle(
            viewSize = fieldState.viewSize,
            typography = typography,
            fontFamily = cockpitTypography.resolvedFontFamily,
            fontWeight = cockpitTypography.weight.asFontWeight()
        )
    }
    val valueStyle = remember(baseValueStyle, screenMode, fieldState.value.length) {
        if (screenMode == ScreenMode.CONFIGURATION && fieldState.value.length >= 6) {
            val scaleFactor = when {
                fieldState.value.length >= 8 -> 0.72f
                fieldState.value.length >= 7 -> 0.80f
                else -> 0.88f
            }
            baseValueStyle.copy(fontSize = baseValueStyle.fontSize * scaleFactor)
        } else {
            baseValueStyle
        }
    }
    val unitStyle = remember(fieldState.viewSize, typography, cockpitTypography) {
        getSensorUnitTextStyle(
            viewSize = fieldState.viewSize,
            typography = typography,
            fontFamily = cockpitTypography.resolvedFontFamily
        )
    }
    val labelStyle = remember(fieldState.viewSize, typography) {
        when (fieldState.viewSize) {
            ViewSize.XSMALL -> typography.bodySmall
            ViewSize.SMALL -> typography.bodyMedium
            ViewSize.NORMAL -> typography.titleMedium
            ViewSize.LARGE -> typography.titleLarge
            ViewSize.XLARGE -> typography.headlineSmall
            ViewSize.HUGE -> typography.headlineSmall.copy(fontSize = 28.sp)
            ViewSize.XHUGE -> typography.headlineMedium.copy(fontSize = 32.sp)
            ViewSize.XXHUGE -> typography.headlineMedium.copy(fontSize = 36.sp)
            ViewSize.XXXHUGE -> typography.headlineLarge.copy(fontSize = 40.sp)
        }
    }
    val filterStyle = remember(fieldState.viewSize, typography) {
        when (fieldState.viewSize) {
            ViewSize.XSMALL -> typography.labelSmall
            ViewSize.SMALL -> typography.bodySmall
            ViewSize.NORMAL -> typography.bodySmall
            ViewSize.LARGE -> typography.bodyMedium
            ViewSize.XLARGE -> typography.bodyLarge
            ViewSize.HUGE -> typography.bodyLarge
            ViewSize.XHUGE -> typography.titleMedium
            ViewSize.XXHUGE -> typography.titleMedium.copy(fontSize = 18.sp)
            ViewSize.XXXHUGE -> typography.titleLarge.copy(fontSize = 22.sp)
        }
    }

    var showHrvInfoSheet by remember { mutableStateOf(false) }
    val isHrvMetric = fieldState.sensorType != null && fieldState.sensorType in HRV_METRIC_TYPES

    Card(
        modifier = modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .combinedClickable(
                // Implement correct click behavior based on screen mode
                onClick = {
                    if (screenMode == ScreenMode.CONFIGURATION) {
                        onEdit()
                    } else if (screenMode == ScreenMode.TRACKING && isHrvMetric) {
                        showHrvInfoSheet = true
                    }
                },
                onLongClick = {
                    if (screenMode == ScreenMode.CONFIGURATION) {
                        onStartMove()
                    } else if (screenMode == ScreenMode.TRACKING) {
                        onEdit()
                    }
                }
            ),
        shape = shape,
        elevation = cardElevation,
        colors = CardDefaults.cardColors(
            containerColor = if (fieldState.zoneColor != Color.Transparent && fieldState.zoneDisplayOptions.showBackground) {
                fieldState.zoneColor.copy(alpha = 0.12f).compositeOver(MaterialTheme.colorScheme.surface)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        border = effectiveBorder
    ) {
        Row(modifier = Modifier.fillMaxWidth().fillMaxHeight()) {
            // 1. Left Indicator Strip
            if (fieldState.zoneColor != Color.Transparent && fieldState.zoneDisplayOptions.showLeftBar) {
                Spacer(
                    modifier = Modifier
                        .width(6.dp)
                        .fillMaxHeight()
                        .background(fieldState.zoneColor)
                        .testTag("sensor_field_left_zone_bar")
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                // Top row for Label and Filter information
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    // Label on the top-left
                    Text(
                        text = fieldState.label,
                        style = labelStyle,
                        maxLines = 1,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (fieldState.filterDescription.isNotEmpty()) {
                        Spacer(modifier = Modifier.width(4.dp))
                        // Filter info on the top-right
                        Text(
                            text = fieldState.filterDescription,
                            style = filterStyle,
                            fontStyle = FontStyle.Italic,
                            textAlign = TextAlign.End,
                            maxLines = 1,
                            softWrap = false,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Centered telemetry content column (REQ-UI-438.3)
                val hasActiveBar = fieldState.showBar && (
                    fieldState.zoneGaugeState != null ||
                    fieldState.pedalBalanceState != null ||
                    fieldState.groundContactBalanceState != null ||
                    fieldState.wPrimeBatteryState != null
                )
                val hasActiveVisual = hasActiveBar || fieldState.showGraph

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.Center
                ) {
                    // Value and Unit Row, centered (REQ-TRK-046, REQ-TRK-046.3 empty-tile fallback)
                    if (fieldState.showValue || !hasActiveVisual) {
                        Row(
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.Bottom,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (fieldState.isArtifactGated) {
                                Icon(
                                    imageVector = Icons.Default.WarningAmber,
                                    contentDescription = stringResource(R.string.hrv_artifact_rate),
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier
                                        .size(18.dp)
                                        .padding(end = 4.dp, bottom = 4.dp)
                                        .align(Alignment.CenterVertically)
                                        .testTag("sensor_field_artifact_warning_icon")
                                )
                            }
                            Text(
                                text = fieldState.value,
                                style = valueStyle,
                                maxLines = 1,
                                softWrap = false,
                                color = if (fieldState.zoneColor != Color.Transparent && fieldState.zoneDisplayOptions.showTextColor) {
                                    fieldState.zoneColor
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                            Text(
                                text = fieldState.units,
                                style = unitStyle,
                                modifier = Modifier.padding(start = 4.dp, bottom = 4.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Optional Zone Gauge Bar (REQ-UI-376, REQ-TRK-046, REQ-UI-436)
                    if (fieldState.showBar && fieldState.zoneGaugeState != null) {
                        Spacer(modifier = Modifier.height(4.dp))
                        ZoneGaugeBar(
                            state = fieldState.zoneGaugeState,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            trackHeight = resolveZoneGaugeTrackHeight(fieldState.viewSize, isBarOnly = !fieldState.showValue),
                            showBadge = (fieldState.viewSize >= ViewSize.NORMAL)
                        )
                    }

                    // Optional Pedal Power Balance Bar (REQ-UI-377, REQ-TRK-046, REQ-UI-436)
                    if (fieldState.showBar && fieldState.pedalBalanceState != null) {
                        Spacer(modifier = Modifier.height(4.dp))
                        PedalPowerBalanceBar(
                            state = fieldState.pedalBalanceState,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            trackHeight = resolvePedalBalanceTrackHeight(fieldState.viewSize, isBarOnly = !fieldState.showValue)
                        )
                    }

                    // Optional Running Ground Contact Balance Symmetry Bar (REQ-TRK-103.2, ATT-8194)
                    if (fieldState.showBar && fieldState.groundContactBalanceState != null) {
                        Spacer(modifier = Modifier.height(4.dp))
                        GroundContactBalanceBar(
                            state = fieldState.groundContactBalanceState,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            trackHeight = resolvePedalBalanceTrackHeight(fieldState.viewSize, isBarOnly = !fieldState.showValue),
                            showDirectionalPercentages = !fieldState.showValue
                        )
                    }

                    // Optional W' Anaerobic Battery Gauge Bar (REQ-UI-416, REQ-TRK-046, REQ-UI-436)
                    if (fieldState.showBar && fieldState.wPrimeBatteryState != null) {
                        Spacer(modifier = Modifier.height(4.dp))
                        WPrimeBatteryGaugeBar(
                            state = fieldState.wPrimeBatteryState,
                            viewSize = fieldState.viewSize,
                            barHeight = resolveWPrimeBatteryHeight(fieldState.viewSize, isBarOnly = !fieldState.showValue),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp)
                        )
                    }

                    // Optional Live Sparkline Graph (REQ-TRK-059, REQ-TRK-082, ATT-1294, ATT-7314, ATT-7522, ATT-7760, ATT-7761)
                    if (fieldState.showGraph) {
                        Spacer(modifier = Modifier.height(4.dp))
                        val context = LocalContext.current
                        val dynamicZoneColorKey = if (fieldState.graphColor == "DYNAMIC_ZONE") {
                            fieldState.zoneColor
                        } else {
                            Color.Unspecified
                        }
                        val sparklineLineColor = remember(
                            fieldState.graphColor,
                            dynamicZoneColorKey,
                            fieldState.sensorType,
                            colorScheme,
                            context
                        ) {
                            resolveSparklineLineColor(
                                graphColor = fieldState.graphColor,
                                zoneColor = fieldState.zoneColor,
                                sensorType = fieldState.sensorType,
                                colorScheme = colorScheme,
                                context = context
                            )
                        }
                        val hasLiveSamples = fieldState.sparklineSamples.isNotEmpty()
                        val effectiveSamples = resolveSparklineEffectiveSamples(fieldState.sparklineSamples)
                        val effectiveSpanSeconds = resolveSparklineEffectiveSpanSeconds(
                            fieldState.sparklineSamples,
                            fieldState.sparklineSpanSeconds,
                            fieldState.graphHorizonSeconds
                        )
                        val isPlaceholder = resolveSparklineIsPlaceholder(hasLiveSamples, screenMode)
                        val sparklineZoneThresholds = resolveEffectiveSparklineZoneThresholds(
                            sensorType = fieldState.sensorType,
                            graphColor = fieldState.graphColor,
                            configuredThresholds = fieldState.sparklineZoneThresholds,
                            hasLiveSamples = hasLiveSamples,
                            isPlaceholder = isPlaceholder
                        )
                        val effectiveYAxisMin = if (hasLiveSamples) fieldState.sparklineYAxisMin else null
                        val effectiveYAxisMax = if (hasLiveSamples) fieldState.sparklineYAxisMax else null

                        SensorSparklineView(
                            samples = effectiveSamples,
                            spanSeconds = effectiveSpanSeconds,
                            lineColor = sparklineLineColor,
                            isPlaceholder = isPlaceholder,
                            zoneThresholds = sparklineZoneThresholds,
                            invertYAxis = fieldState.sensorType == SensorType.HRV_DFA_A1 || (sparklineZoneThresholds?.invertedPolarity == true),
                            yAxisMin = effectiveYAxisMin,
                            yAxisMax = effectiveYAxisMax,
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (!fieldState.showValue) {
                                        Modifier
                                            .heightIn(min = resolveSparklineHeight(fieldState.viewSize, isGraphOnly = true))
                                            .weight(1f)
                                            .padding(horizontal = 4.dp, vertical = 2.dp)
                                    } else {
                                        Modifier
                                            .heightIn(min = resolveSparklineHeight(fieldState.viewSize, isGraphOnly = false))
                                            .weight(1f)
                                            .padding(horizontal = 4.dp)
                                    }
                                )
                        )
                    }
                }

                // Conditionally add the action buttons at the bottom in configuration mode.
                // FlowRow wraps vertically on narrow 3-column XSMALL tiles so both >=48.dp
                // Move and Delete targets remain unclipped and tappable (REQ-UI-2810.4).
                if (screenMode == ScreenMode.CONFIGURATION) {
                    Spacer(modifier = Modifier.height(4.dp))
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        IconButton(
                            onClick = onStartMove,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.SwapHoriz,
                                contentDescription = stringResource(R.string.cd_move_field),
                                modifier = Modifier.size(20.dp),
                                tint = if (isSelectedForMove) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = stringResource(R.string.cd_delete_field),
                                modifier = Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            // 2. Right Indicator Strip
            if (fieldState.zoneColor != Color.Transparent && fieldState.zoneDisplayOptions.showRightBar) {
                Spacer(
                    modifier = Modifier
                        .width(6.dp)
                        .fillMaxHeight()
                        .background(fieldState.zoneColor)
                        .testTag("sensor_field_right_zone_bar")
                )
            }
        }
    }

    if (showHrvInfoSheet) {
        HrvInfoBottomSheet(
            onDismissRequest = { showHrvInfoSheet = false },
            signalQualityStatus = fieldState.hrvSignalQualityStatus,
            dfaA1ThresholdT1 = fieldState.dfaA1ThresholdT1,
            dfaA1ThresholdT2 = fieldState.dfaA1ThresholdT2
        )
    }
}



//================================================================================
// PREVIEW IMPLEMENTATION
//================================================================================

private class ViewSizeProvider : PreviewParameterProvider<ViewSize> {
    override val values = ViewSize.values().asSequence()
}

// Modify preview to pass the new required parameter
@Preview(showBackground = true, widthDp = 320)
@Composable
private fun SensorFieldViewPreview(
    @PreviewParameter(ViewSizeProvider::class) size: ViewSize
) {
    val mockSensorFieldState = SensorFieldState(
        configHash = 1,
        sensorFieldId = 0,
        rowNr = 1,
        colNr = 1,
        viewSize = size,
        label = "Pace",
        filterDescription = "GPS: 5 s avg",
        value = "5:32",
        units = "/km",
        zoneColor = Color.Transparent
    )

    MaterialTheme {
        SensorFieldView(
            fieldState = mockSensorFieldState,
            screenMode = ScreenMode.TRACKING // Default preview to tracking mode
        )
    }
}

// Add a specific preview for the configuration mode to see the delete button
@Preview(showBackground = true, widthDp = 320)
@Composable
private fun SensorFieldViewConfigPreview() {
    val mockSensorFieldState = SensorFieldState(
        configHash = 1,
        sensorFieldId = 0,
        rowNr = 1,
        colNr = 1,
        viewSize = ViewSize.NORMAL,
        label = "Pace",
        filterDescription = "GPS: 5 s avg",
        value = "5:32",
        units = "/km",
        zoneColor = Color.Transparent
    )

    MaterialTheme {
        SensorFieldView(
            fieldState = mockSensorFieldState,
            screenMode = ScreenMode.CONFIGURATION, // Set mode to CONFIGURATION
            onDelete = {} // Provide dummy lambda
        )
    }
}


@Preview(showBackground = true, widthDp = 320)
@Composable
private fun SensorFieldViewZone1Preview() {
    val mockSensorFieldStateInZone = SensorFieldState(
        configHash = 2,
        sensorFieldId = 2,
        rowNr = 1,
        colNr = 2,
        viewSize = ViewSize.NORMAL,
        label = "Heart Rate",
        filterDescription = "Inst.",
        value = "175",
        units = "bpm",
        zoneColor = TTColor.Zone1
    )

    MaterialTheme {
        SensorFieldView(
            fieldState = mockSensorFieldStateInZone,
            screenMode = ScreenMode.TRACKING // Default preview to tracking mode
        )
    }
}

@Preview(showBackground = true, widthDp = 320)
@Composable
private fun SensorFieldViewZone2Preview() {
    val mockSensorFieldStateInZone = SensorFieldState(
        configHash = 2,
        sensorFieldId = 2,
        rowNr = 1,
        colNr = 2,
        viewSize = ViewSize.NORMAL,
        label = "Heart Rate",
        filterDescription = "Inst.",
        value = "175",
        units = "bpm",
        zoneColor = TTColor.Zone2
    )

    MaterialTheme {
        SensorFieldView(
            fieldState = mockSensorFieldStateInZone,
            screenMode = ScreenMode.TRACKING // Default preview to tracking mode
        )
    }
}

@Preview(showBackground = true, widthDp = 320)
@Composable
private fun SensorFieldViewZone3Preview() {
    val mockSensorFieldStateInZone = SensorFieldState(
        configHash = 2,
        sensorFieldId = 2,
        rowNr = 1,
        colNr = 2,
        viewSize = ViewSize.NORMAL,
        label = "Heart Rate",
        filterDescription = "Inst.",
        value = "175",
        units = "bpm",
        zoneColor = TTColor.Zone3
    )

    MaterialTheme {
        SensorFieldView(
            fieldState = mockSensorFieldStateInZone,
            screenMode = ScreenMode.TRACKING // Default preview to tracking mode
        )
    }
}

@Preview(showBackground = true, widthDp = 320)
@Composable
private fun SensorFieldViewZone4Preview() {
    val mockSensorFieldStateInZone = SensorFieldState(
        configHash = 2,
        sensorFieldId = 2,
        rowNr = 1,
        colNr = 2,
        viewSize = ViewSize.NORMAL,
        label = "Heart Rate",
        filterDescription = "Inst.",
        value = "175",
        units = "bpm",
        zoneColor = TTColor.Zone4
    )

    MaterialTheme {
        SensorFieldView(
            fieldState = mockSensorFieldStateInZone,
            screenMode = ScreenMode.TRACKING // Default preview to tracking mode
        )
    }
}

@Preview(showBackground = true, widthDp = 320)
@Composable
private fun SensorFieldViewZone5Preview() {
    val mockSensorFieldStateInZone = SensorFieldState(
        configHash = 2,
        sensorFieldId = 2,
        rowNr = 1,
        colNr = 2,
        viewSize = ViewSize.NORMAL,
        label = "Heart Rate",
        filterDescription = "Inst.",
        value = "175",
        units = "bpm",
        zoneColor = TTColor.Zone5
    )

    MaterialTheme {
        SensorFieldView(
            fieldState = mockSensorFieldStateInZone,
            screenMode = ScreenMode.TRACKING // Default preview to tracking mode
        )
    }
}

//================================================================================
// PROTOTYPING VARIANTS PREVIEW SUITE (REQ-UI-258, ATT-2058)
//================================================================================

@Composable
private fun MockCockpitGrid(style: SensorFieldStyle) {
    val heartRate = SensorFieldState(
        configHash = 1,
        sensorFieldId = 1,
        rowNr = 1,
        colNr = 1,
        viewSize = ViewSize.NORMAL,
        label = "Heart Rate",
        filterDescription = "Inst.",
        value = "168",
        units = "bpm",
        zoneColor = TTColor.Zone4
    )
    val speed = SensorFieldState(
        configHash = 2,
        sensorFieldId = 2,
        rowNr = 1,
        colNr = 2,
        viewSize = ViewSize.NORMAL,
        label = "Speed",
        filterDescription = "3 s avg",
        value = "32.4",
        units = "km/h",
        zoneColor = Color.Transparent
    )
    val cadence = SensorFieldState(
        configHash = 3,
        sensorFieldId = 3,
        rowNr = 2,
        colNr = 1,
        viewSize = ViewSize.NORMAL,
        label = "Cadence",
        filterDescription = "Inst.",
        value = "92",
        units = "rpm",
        zoneColor = Color.Transparent
    )
    val time = SensorFieldState(
        configHash = 4,
        sensorFieldId = 4,
        rowNr = 2,
        colNr = 2,
        viewSize = ViewSize.NORMAL,
        label = "Time",
        filterDescription = "Active",
        value = "1:24:35",
        units = "h:m:s",
        zoneColor = Color.Transparent
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(if (style.gridSpacing > 0.dp) 8.dp else 0.dp),
        verticalArrangement = if (style.gridSpacing > 0.dp) Arrangement.spacedBy(style.gridSpacing) else Arrangement.Top
    ) {
        // Row 1
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = if (style.gridSpacing > 0.dp) Arrangement.spacedBy(style.gridSpacing) else Arrangement.Start
        ) {
            Box(modifier = Modifier.weight(1f)) {
                SensorFieldView(
                    fieldState = heartRate,
                    screenMode = ScreenMode.TRACKING,
                    shape = style.shape,
                    cardElevation = CardDefaults.cardElevation(defaultElevation = style.defaultElevation)
                )
            }
            Box(modifier = Modifier.weight(1f)) {
                SensorFieldView(
                    fieldState = speed,
                    screenMode = ScreenMode.TRACKING,
                    shape = style.shape,
                    cardElevation = CardDefaults.cardElevation(defaultElevation = style.defaultElevation)
                )
            }
        }
        // Row 2
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = if (style.gridSpacing > 0.dp) Arrangement.spacedBy(style.gridSpacing) else Arrangement.Start
        ) {
            Box(modifier = Modifier.weight(1f)) {
                SensorFieldView(
                    fieldState = cadence,
                    screenMode = ScreenMode.TRACKING,
                    shape = style.shape,
                    cardElevation = CardDefaults.cardElevation(defaultElevation = style.defaultElevation)
                )
            }
            Box(modifier = Modifier.weight(1f)) {
                SensorFieldView(
                    fieldState = time,
                    screenMode = ScreenMode.TRACKING,
                    shape = style.shape,
                    cardElevation = CardDefaults.cardElevation(defaultElevation = style.defaultElevation)
                )
            }
        }
    }
}

@Preview(showBackground = true, name = "Cockpit V0: Baseline (Status Quo)", widthDp = 360)
@Composable
private fun PreviewCockpitVariant0_Baseline() {
    MaterialTheme {
        MockCockpitGrid(style = SensorFieldStyle.Variant0_Baseline)
    }
}

@Preview(showBackground = true, name = "Cockpit V1: Modern Outlined Sport Tiles", widthDp = 360)
@Composable
private fun PreviewCockpitVariant1_OutlinedTiles() {
    MaterialTheme {
        MockCockpitGrid(style = SensorFieldStyle.Variant1_OutlinedTiles)
    }
}

@Preview(showBackground = true, name = "Cockpit V2: Elevated Sports Cards", widthDp = 360)
@Composable
private fun PreviewCockpitVariant2_ElevatedCards() {
    MaterialTheme {
        MockCockpitGrid(style = SensorFieldStyle.Variant2_ElevatedCards)
    }
}

@Preview(showBackground = true, name = "Cockpit V3: Soft Accent Capsules", widthDp = 360)
@Composable
private fun PreviewCockpitVariant3_Capsules() {
    MaterialTheme {
        MockCockpitGrid(style = SensorFieldStyle.Variant3_Capsules)
    }
}

@Preview(showBackground = true, name = "Cockpit Variants Comparison", widthDp = 360, heightDp = 1000)
@Composable
private fun PreviewCockpitVariantsComparison() {
    MaterialTheme {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(text = "Variant 0: Baseline (Status Quo)", style = MaterialTheme.typography.titleSmall)
            MockCockpitGrid(style = SensorFieldStyle.Variant0_Baseline)

            Text(text = "Variant 1: Outlined Sport Tiles (6dp radius, 4dp gap)", style = MaterialTheme.typography.titleSmall)
            MockCockpitGrid(style = SensorFieldStyle.Variant1_OutlinedTiles)

            Text(text = "Variant 2: Elevated Sports Cards (8dp radius, 6dp gap)", style = MaterialTheme.typography.titleSmall)
            MockCockpitGrid(style = SensorFieldStyle.Variant2_ElevatedCards)

            Text(text = "Variant 3: Soft Accent Capsules (12dp radius, 8dp gap)", style = MaterialTheme.typography.titleSmall)
            MockCockpitGrid(style = SensorFieldStyle.Variant3_Capsules)
        }
    }
}