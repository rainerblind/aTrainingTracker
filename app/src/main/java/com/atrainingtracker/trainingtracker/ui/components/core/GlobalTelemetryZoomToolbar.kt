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

package com.atrainingtracker.trainingtracker.ui.components.core

import android.content.res.Configuration
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.map.ElevationProfileZoomMath
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import java.util.Locale

private const val ZOOM_BOUND_EPSILON = 0.01f
private const val ZOOM_ACTIVE_THRESHOLD = 1.01f
private const val ZOOM_STEP_FACTOR = 1.5f
private const val ZOOM_CENTROID_MIDPOINT = 0.5f
private const val PORTRAIT_TOOLBAR_SURFACE_ALPHA = 0.25f

/**
 * Persistent sticky global zoom toolbar positioned directly between the Map viewport and
 * the scrollable telemetry graph container in
 * [com.atrainingtracker.trainingtracker.ui.map.MapDetailLayout] (REQ-UI-225 / ATT-1876).
 */
@Composable
fun GlobalTelemetryZoomToolbar(
    zoomScale: Float,
    startDist: Double,
    totalSpan: Double,
    onZoomChanged: (zoomScale: Float, startDist: Double) -> Unit,
    modifier: Modifier = Modifier,
    isPanMode: Boolean = false,
    onPanModeToggle: (() -> Unit)? = null
) {
    val colorScheme = MaterialTheme.colorScheme
    val canZoomIn = zoomScale < ElevationProfileZoomMath.MAX_ZOOM - ZOOM_BOUND_EPSILON
    val canZoomOut = zoomScale > ElevationProfileZoomMath.MIN_ZOOM + ZOOM_BOUND_EPSILON
    val isZoomed = zoomScale > ZOOM_ACTIVE_THRESHOLD
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    val containerModifier = if (isLandscape) {
        modifier
            .wrapContentSize()
            .height(GlobalTelemetryZoomToolbarDefaults.TOOLBAR_HEIGHT)
    } else {
        modifier
            .fillMaxWidth()
            .height(GlobalTelemetryZoomToolbarDefaults.TOOLBAR_HEIGHT)
    }

    Surface(
        modifier = containerModifier.testTag("global_telemetry_zoom_toolbar"),
        shape = if (isLandscape) RoundedCornerShape(14.dp) else RectangleShape,
        color = if (isLandscape) {
            colorScheme.surface.copy(alpha = TTAlpha.Overlay)
        } else {
            colorScheme.surfaceVariant.copy(alpha = PORTRAIT_TOOLBAR_SURFACE_ALPHA)
        },
        tonalElevation = if (isLandscape) 2.dp else 0.dp,
        shadowElevation = if (isLandscape) 3.dp else 0.dp
    ) {
        GlobalTelemetryZoomControlsRow(
            zoomScale = zoomScale,
            canZoomIn = canZoomIn,
            canZoomOut = canZoomOut,
            isZoomed = isZoomed,
            isLandscape = isLandscape,
            isPanMode = isPanMode,
            onStepZoom = { targetZoom ->
                val (newZoom, newStart) = ElevationProfileZoomMath.applyZoomAtCentroid(
                    totalDist = totalSpan,
                    currentZoom = zoomScale,
                    targetZoom = targetZoom,
                    centroidX = ZOOM_CENTROID_MIDPOINT,
                    canvasWidth = 1.0f,
                    currentStartDist = startDist
                )
                onZoomChanged(newZoom, newStart)
            },
            onResetZoom = { onZoomChanged(1.0f, 0.0) },
            onPanModeToggle = onPanModeToggle
        )
    }
}

@Suppress("LongParameterList")
@Composable
private fun GlobalTelemetryZoomControlsRow(
    zoomScale: Float,
    canZoomIn: Boolean,
    canZoomOut: Boolean,
    isZoomed: Boolean,
    isLandscape: Boolean,
    isPanMode: Boolean,
    onStepZoom: (Float) -> Unit,
    onResetZoom: () -> Unit,
    onPanModeToggle: (() -> Unit)?
) {
    val colorScheme = MaterialTheme.colorScheme
    Row(
        modifier = if (isLandscape) {
            Modifier.wrapContentWidth().padding(horizontal = 6.dp)
        } else {
            Modifier.fillMaxWidth().padding(horizontal = 16.dp)
        },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (isLandscape) 4.dp else 8.dp)
    ) {
        ZoomStepIconButton(
            icon = Icons.Default.Remove,
            contentDescription = stringResource(R.string.zoom_out),
            enabled = canZoomOut,
            isLandscape = isLandscape,
            onClick = { onStepZoom(zoomScale / ZOOM_STEP_FACTOR) }
        )
        ZoomStepIconButton(
            icon = Icons.Default.Add,
            contentDescription = stringResource(R.string.zoom_in),
            enabled = canZoomIn,
            isLandscape = isLandscape,
            onClick = { onStepZoom(zoomScale * ZOOM_STEP_FACTOR) }
        )
        if (onPanModeToggle != null) {
            IconButton(onClick = onPanModeToggle, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = if (isPanMode) Icons.Default.PanTool else Icons.Default.TouchApp,
                    contentDescription = stringResource(
                        if (isPanMode) R.string.zoom_pan_mode else R.string.zoom_scrub_mode
                    ),
                    modifier = Modifier.size(if (isLandscape) 16.dp else 18.dp),
                    tint = if (isPanMode) colorScheme.primary else colorScheme.onSurfaceVariant
                )
            }
        }
        if (isZoomed) {
            ZoomResetPill(
                zoomScale = zoomScale,
                isLandscape = isLandscape,
                onReset = onResetZoom
            )
        }
    }
}

@Composable
private fun ZoomStepIconButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    isLandscape: Boolean,
    onClick: () -> Unit
) {
    val tint = if (enabled) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = TTAlpha.Disabled)
    }
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(48.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(if (isLandscape) 16.dp else 18.dp),
            tint = tint
        )
    }
}

@Composable
private fun ZoomResetPill(
    zoomScale: Float,
    isLandscape: Boolean,
    onReset: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 48.dp)
            .clickable(onClick = onReset)
            .testTag("global_telemetry_zoom_reset_button"),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = colorScheme.primaryContainer,
            modifier = Modifier.height(if (isLandscape) 22.dp else 24.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = if (isLandscape) 6.dp else 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = String.format(Locale.US, "%.1fx", zoomScale),
                    style = MaterialTheme.typography.labelSmall,
                    color = colorScheme.onPrimaryContainer
                )
                Icon(
                    imageVector = Icons.Default.RestartAlt,
                    contentDescription = stringResource(R.string.zoom_reset),
                    modifier = Modifier.size(if (isLandscape) 12.dp else 14.dp),
                    tint = colorScheme.onPrimaryContainer
                )
            }
        }
    }
}

private const val PREVIEW_ZOOM_SCALE = 2.5f
private const val PREVIEW_TOTAL_SPAN = 10_000.0

@Preview(showBackground = true, name = "Global Telemetry Zoom Toolbar - Light")
@Composable
private fun PreviewGlobalTelemetryZoomToolbarLight() {
    ATrainingTrackerTheme(setWindowColors = false) {
        GlobalTelemetryZoomToolbar(
            zoomScale = PREVIEW_ZOOM_SCALE,
            startDist = 0.0,
            totalSpan = PREVIEW_TOTAL_SPAN,
            onZoomChanged = { _, _ -> },
            isPanMode = true,
            onPanModeToggle = {}
        )
    }
}

@Preview(
    showBackground = true,
    name = "Global Telemetry Zoom Toolbar - Dark",
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun PreviewGlobalTelemetryZoomToolbarDark() {
    ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
        GlobalTelemetryZoomToolbar(
            zoomScale = PREVIEW_ZOOM_SCALE,
            startDist = 0.0,
            totalSpan = PREVIEW_TOTAL_SPAN,
            onZoomChanged = { _, _ -> },
            isPanMode = false,
            onPanModeToggle = {}
        )
    }
}

