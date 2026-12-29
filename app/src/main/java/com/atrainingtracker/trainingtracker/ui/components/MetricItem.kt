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

package com.atrainingtracker.trainingtracker.ui.components

import android.content.res.Configuration
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import com.atrainingtracker.trainingtracker.ui.theme.safePainterResource

/**
 * A unified component for displaying metrics (Icon + Label + Value).
 * Used across WorkoutDetails, SegmentDetails, and RouteHeaders for visual consistency.
 */
@Composable
fun MetricItem(
    @DrawableRes iconRes: Int?,
    value: String,
    modifier: Modifier = Modifier,
    label: String? = null,
    secondaryValue: String? = null,
    layout: MetricLayout = MetricLayout.HORIZONTAL,
    iconSize: Dp = 20.dp,
    isPrimary: Boolean = false,
    valueStyle: TextStyle? = null,
    labelStyle: TextStyle? = null,
    iconColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    labelColor: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    val resolvedValueStyle = valueStyle ?: resolveMetricValueStyle(layout, isPrimary)
    val resolvedLabelStyle = labelStyle ?: MaterialTheme.typography.labelSmall

    when (layout) {
        MetricLayout.HORIZONTAL -> HorizontalMetricItem(
            iconRes = iconRes,
            value = value,
            iconSize = iconSize,
            isPrimary = isPrimary,
            hasCustomValueStyle = valueStyle != null,
            valueStyle = resolvedValueStyle,
            iconColor = iconColor,
            valueColor = valueColor,
            modifier = modifier
        )
        MetricLayout.VERTICAL -> VerticalMetricItem(
            iconRes = iconRes,
            value = value,
            label = label,
            secondaryValue = secondaryValue,
            iconSize = iconSize,
            hasCustomValueStyle = valueStyle != null,
            valueStyle = resolvedValueStyle,
            labelStyle = resolvedLabelStyle,
            iconColor = iconColor,
            valueColor = valueColor,
            labelColor = labelColor,
            modifier = modifier
        )
    }
}

@Composable
private fun resolveMetricValueStyle(layout: MetricLayout, isPrimary: Boolean): TextStyle =
    when {
        layout == MetricLayout.HORIZONTAL && isPrimary -> MaterialTheme.typography.titleMedium
        layout == MetricLayout.VERTICAL && isPrimary -> MaterialTheme.typography.bodyLarge
        else -> MaterialTheme.typography.bodyMedium
    }

@Composable
private fun HorizontalMetricItem(
    @DrawableRes iconRes: Int?,
    value: String,
    iconSize: Dp,
    isPrimary: Boolean,
    hasCustomValueStyle: Boolean,
    valueStyle: TextStyle,
    iconColor: Color,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (iconRes != null && iconRes != 0) {
            Icon(
                painter = safePainterResource(id = iconRes),
                contentDescription = null,
                modifier = Modifier.size(iconSize),
                tint = iconColor
            )
            Spacer(modifier = Modifier.width(4.dp))
        }
        val weight = if (!hasCustomValueStyle && isPrimary) FontWeight.SemiBold else valueStyle.fontWeight
        Text(
            text = value,
            style = valueStyle,
            fontWeight = weight,
            color = valueColor
        )
    }
}

@Composable
private fun VerticalMetricItem(
    @DrawableRes iconRes: Int?,
    value: String,
    label: String?,
    secondaryValue: String?,
    iconSize: Dp,
    hasCustomValueStyle: Boolean,
    valueStyle: TextStyle,
    labelStyle: TextStyle,
    iconColor: Color,
    valueColor: Color,
    labelColor: Color,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Row(verticalAlignment = Alignment.Bottom) {
            if (iconRes != null && iconRes != 0) {
                Icon(
                    painter = safePainterResource(id = iconRes),
                    contentDescription = null,
                    modifier = Modifier.size(iconSize),
                    tint = iconColor
                )
                Spacer(modifier = Modifier.width(6.dp))
            }
            Column {
                if (label != null) {
                    Text(
                        text = label,
                        style = labelStyle,
                        color = labelColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                val resolvedWeight = if (!hasCustomValueStyle) FontWeight.Bold else valueStyle.fontWeight
                Text(
                    text = value,
                    style = valueStyle.copy(fontWeight = resolvedWeight),
                    color = valueColor
                )
            }
        }
        if (secondaryValue != null) {
            Text(
                text = secondaryValue,
                style = MaterialTheme.typography.bodySmall,
                color = labelColor.copy(alpha = TTAlpha.Medium),
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}

@Preview(showBackground = true, name = "Horizontal Basic - Light")
@Composable
private fun PreviewMetricItemHorizontal() {
    ATrainingTrackerTheme(setWindowColors = false) {
        Surface {
            Box(modifier = Modifier.padding(16.dp)) {
                MetricItem(
                    iconRes = R.drawable.ic_distance,
                    value = "12.5 km"
                )
            }
        }
    }
}

@Preview(showBackground = true, name = "Vertical Detailed - Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewMetricItemVertical() {
    ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
        Surface {
            Box(modifier = Modifier.padding(16.dp)) {
                MetricItem(
                    iconRes = R.drawable.ic_time_active,
                    label = "Active Time",
                    value = "1:20:45",
                    secondaryValue = "(Total: 1:35:12)",
                    layout = MetricLayout.VERTICAL,
                    iconSize = 28.dp,
                    isPrimary = true
                )
            }
        }
    }
}

@Preview(showBackground = true, name = "Metric Gallery")
@Composable
private fun PreviewMetricGallery() {
    ATrainingTrackerTheme(setWindowColors = false) {
        Surface {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                MetricItem(
                    iconRes = R.drawable.ic_distance,
                    value = "5.2 km",
                    isPrimary = true
                )
                MetricItem(
                    iconRes = R.drawable.ic_ascent,
                    value = "450 m"
                )
                HorizontalDivider()
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    MetricItem(
                        iconRes = R.drawable.ic_time_active,
                        label = "Time",
                        value = "0:45:00",
                        layout = MetricLayout.VERTICAL,
                        iconSize = 24.dp,
                        modifier = Modifier.weight(1f)
                    )
                    MetricItem(
                        iconRes = R.drawable.ic_distance,
                        label = "Distance",
                        value = "10.0 km",
                        layout = MetricLayout.VERTICAL,
                        iconSize = 24.dp,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

