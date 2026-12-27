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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.odometry.PhoneCarriageMode
import com.atrainingtracker.trainingtracker.settings.ProfileXAxisDomain
import com.atrainingtracker.trainingtracker.ui.aftermath.ActivityCarriageModeSummary
import com.atrainingtracker.trainingtracker.ui.aftermath.ActivityCarriageSegment
import com.atrainingtracker.trainingtracker.ui.aftermath.ActivityCarriageTimeline
import com.atrainingtracker.trainingtracker.ui.aftermath.carriageModeIcon
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.maps.model.LatLng

private const val LANDSCAPE_CONTENT_WEIGHT = 0.72f
private const val LANDSCAPE_TRAILING_WEIGHT = 0.28f
private const val MIN_PAN_SPAN_THRESHOLD = 10.0
private const val BORDER_ALPHA = 0.55f
private const val BAR_BG_ALPHA = 0.25f
private const val BADGE_BG_ALPHA = 0.14f
private const val HALF_DIVISOR = 2f

private val SAMPLE_TIMELINE_SEGMENTS = listOf(
    ActivityCarriageSegment(PhoneCarriageMode.BIKE_HANDLEBAR, 0L, 480L, 480L, 3800.0, 40f, 44.7f),
    ActivityCarriageSegment(PhoneCarriageMode.WALKING_TRANSITION, 480L, 600L, 120L, 200.0, 10f, 2.4f),
    ActivityCarriageSegment(PhoneCarriageMode.STATIONARY, 600L, 720L, 120L, 0.0, 10f, 0f),
    ActivityCarriageSegment(PhoneCarriageMode.BIKE_JERSEY_BACK, 720L, 1200L, 480L, 4500.0, 40f, 52.9f)
)
private val SAMPLE_TIMELINE_SUMMARIES = listOf(
    ActivityCarriageModeSummary(PhoneCarriageMode.BIKE_HANDLEBAR, 480L, 3800.0, 40f, 44.7f, 1),
    ActivityCarriageModeSummary(PhoneCarriageMode.BIKE_JERSEY_BACK, 480L, 4500.0, 40f, 52.9f, 1),
    ActivityCarriageModeSummary(PhoneCarriageMode.WALKING_TRANSITION, 120L, 200.0, 10f, 2.4f, 1),
    ActivityCarriageModeSummary(PhoneCarriageMode.STATIONARY, 120L, 0.0, 10f, 0f, 1)
)
private const val SAMPLE_TOTAL_DURATION_SEC = 1200L
private const val SAMPLE_TOTAL_DISTANCE_M = 8500.0
private const val SAMPLE_PATH_COUNT = 21
private const val SAMPLE_STEP_DISTANCE_M = 425.0
private const val SAMPLE_START_LAT = 48.10
private const val SAMPLE_START_LNG = 11.50
private const val SAMPLE_COORD_STEP = 0.001
private const val SAMPLE_BASE_ALTITUDE_M = 520.0
private const val SAMPLE_ALTITUDE_STEP_M = 4.0
private const val SAMPLE_TIME_STEP_SEC = 60L
private const val SAMPLE_LIGHT_SCRUB_DIST = 3900.0
private const val SAMPLE_DARK_SCRUB_DIST = 6000.0

private data class CarriageBarGestureState(
    val zoomScale: State<Float>,
    val startDist: State<Double>,
    val isPanMode: State<Boolean>,
    val onDistanceSelected: State<(Double?) -> Unit>,
    val onZoomChanged: State<((Float, Double) -> Unit)?>,
    val pathPoints: State<List<PathPoint>>,
    val isTimeDomain: State<Boolean>,
    val isTrackless: State<Boolean>,
    val totalSpan: State<Double>
)

private data class CarriageBarRenderParams(
    val projectedSegments: List<ActivityCarriageBarMath.ProjectedCarriageSegment>,
    val cursorDomainPosition: Double?,
    val startPaddingPx: Float,
    val endPaddingPx: Float,
    val totalSpan: Double,
    val zoomScale: Float,
    val startDist: Double,
    val surfaceColor: Color,
    val borderColor: Color,
    val cursorColor: Color,
    val cursorHaloColor: Color
)

/**
 * Synchronized, color-coded horizontal Activity & Carriage Mode segmented bar coupled 1:1 with
 * `MapDetailLayout`'s scrubbing cursor (`currentDistance`), zoom/pan viewport (`zoomScale`,
 * `startDist`), X-axis domain (`DISTANCE` / `TIME`), and `Rule 64` plot bounds (`startPaddingPx = 50.dp`)
 * (`REQ-UI-2796` / `ATT-9172`).
 */
@Composable
fun ActivityCarriageSyncBar(
    timeline: ActivityCarriageTimeline,
    pathPoints: List<PathPoint>,
    currentDistance: Double?,
    onDistanceSelected: (Double?) -> Unit,
    modifier: Modifier = Modifier,
    xAxisDomain: ProfileXAxisDomain = ProfileXAxisDomain.DISTANCE,
    zoomScale: Float = 1.0f,
    startDist: Double = 0.0,
    onZoomChanged: ((Float, Double) -> Unit)? = null,
    isPanMode: Boolean = false,
    alignWithTelemetryCharts: Boolean = true,
    enableGestures: Boolean = true
) {
    if (timeline.segments.isEmpty() || timeline.totalDurationSeconds <= 0L || pathPoints.isEmpty()) return

    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val isTrackless = remember(pathPoints) { ProfileDomainMath.isTracklessWorkout(pathPoints) }
    val isTimeDomain = remember(xAxisDomain, pathPoints) {
        ProfileDomainMath.isEffectiveTimeDomain(xAxisDomain, pathPoints)
    }
    val totalSpan = remember(xAxisDomain, pathPoints) {
        ProfileDomainMath.calculateTotalSpan(xAxisDomain, pathPoints).coerceAtLeast(1.0)
    }
    val projectedSegments = remember(timeline, isTimeDomain, totalSpan) {
        ActivityCarriageBarMath.projectSegmentsToDomain(timeline, isTimeDomain, totalSpan)
    }
    val cursorDomainPosition = remember(pathPoints, currentDistance, isTimeDomain, isTrackless) {
        ActivityCarriageBarMath.resolveCursorDomainPosition(pathPoints, currentDistance, isTimeDomain, isTrackless)
    }
    val activeScrubMode = remember(projectedSegments, cursorDomainPosition) {
        ActivityCarriageBarMath.resolveModeAtDomainPosition(projectedSegments, cursorDomainPosition)
    }

    val density = LocalDensity.current
    val startPaddingPx = with(density) { 50.dp.toPx() }
    val endPaddingPx = with(density) {
        if (isLandscape) 0.dp.toPx() else (if (alignWithTelemetryCharts) 52.dp else 25.dp).toPx()
    }
    val gestureState = CarriageBarGestureState(
        zoomScale = rememberUpdatedState(zoomScale), startDist = rememberUpdatedState(startDist),
        isPanMode = rememberUpdatedState(isPanMode), onDistanceSelected = rememberUpdatedState(onDistanceSelected),
        onZoomChanged = rememberUpdatedState(onZoomChanged), pathPoints = rememberUpdatedState(pathPoints),
        isTimeDomain = rememberUpdatedState(isTimeDomain), isTrackless = rememberUpdatedState(isTrackless),
        totalSpan = rememberUpdatedState(totalSpan)
    )
    val barGestureModifier = if (enableGestures) {
        buildCarriageBarGestureModifier(startPaddingPx, endPaddingPx, gestureState)
    } else {
        Modifier
    }
    val renderParams = CarriageBarRenderParams(
        projectedSegments = projectedSegments, cursorDomainPosition = cursorDomainPosition,
        startPaddingPx = startPaddingPx, endPaddingPx = endPaddingPx, totalSpan = totalSpan,
        zoomScale = zoomScale, startDist = startDist, surfaceColor = MaterialTheme.colorScheme.surface,
        borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = BORDER_ALPHA),
        cursorColor = MaterialTheme.colorScheme.onSurface, cursorHaloColor = MaterialTheme.colorScheme.surface
    )

    ActivityCarriageSyncBarContainer(
        isLandscape = isLandscape,
        activeScrubMode = activeScrubMode,
        renderParams = renderParams,
        barGestureModifier = barGestureModifier,
        modifier = modifier
    )
}

@Composable
private fun ActivityCarriageSyncBarContainer(
    isLandscape: Boolean,
    activeScrubMode: PhoneCarriageMode?,
    renderParams: CarriageBarRenderParams,
    barGestureModifier: Modifier,
    modifier: Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 2.dp)
            .testTag("activity_carriage_sync_bar")
    ) {
        if (isLandscape) {
            Row(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(LANDSCAPE_CONTENT_WEIGHT)) {
                    ActivityCarriageBarHeaderRow(activeScrubMode, Modifier.fillMaxWidth())
                    ActivityCarriageBarCanvas(renderParams, barGestureModifier, Modifier.fillMaxWidth())
                }
                Spacer(modifier = Modifier.weight(LANDSCAPE_TRAILING_WEIGHT))
            }
        } else {
            ActivityCarriageBarHeaderRow(activeScrubMode, Modifier.fillMaxWidth())
            ActivityCarriageBarCanvas(renderParams, barGestureModifier, Modifier.fillMaxWidth())
        }
    }
}

private fun dispatchCarriageBarScrub(
    posX: Float,
    startPaddingPx: Float,
    chartWidthPx: Float,
    state: CarriageBarGestureState
) {
    val activeSpan = state.totalSpan.value
    val activeVisibleSpan = ElevationProfileZoomMath.calculateVisibleDistance(activeSpan, state.zoomScale.value)
    val localX = (posX - startPaddingPx).coerceIn(0f, chartWidthPx)
    val selectedVal = ElevationProfileZoomMath.canvasXToDistance(
        canvasX = localX,
        startDist = state.startDist.value,
        visibleDist = activeVisibleSpan,
        canvasWidth = chartWidthPx,
        totalDist = activeSpan
    )
    if (state.isTimeDomain.value) {
        val nearest = TelemetryMetricUtils.findNearestPoint(
            points = state.pathPoints.value,
            targetValue = selectedVal,
            isTimeDomain = true
        )
        val callback = state.onDistanceSelected.value
        callback(if (state.isTrackless.value) nearest?.timeSec?.toDouble() else nearest?.distance)
    } else {
        state.onDistanceSelected.value(selectedVal)
    }
}

private enum class CarriageGestureAxis { UNDECIDED, HORIZONTAL, VERTICAL }

private fun resolveCarriageGestureAxis(
    current: CarriageGestureAxis,
    diffX: Float,
    diffY: Float,
    touchSlop: Float
): CarriageGestureAxis = when {
    current != CarriageGestureAxis.UNDECIDED -> current
    ChartGestureDisambiguator.isDominantVertical(diffX, diffY, touchSlop) -> CarriageGestureAxis.VERTICAL
    ChartGestureDisambiguator.isDominantHorizontal(diffX, diffY, touchSlop) -> CarriageGestureAxis.HORIZONTAL
    else -> CarriageGestureAxis.UNDECIDED
}

private fun buildCarriageBarGestureModifier(
    startPaddingPx: Float,
    endPaddingPx: Float,
    state: CarriageBarGestureState
): Modifier = Modifier.pointerInput(startPaddingPx, endPaddingPx) {
    val touchSlop = viewConfiguration.touchSlop
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val chartWidthPx = (size.width - startPaddingPx - endPaddingPx).coerceAtLeast(1f)
        var axis = CarriageGestureAxis.UNDECIDED
        var prevX = down.position.x
        var localStartDist = state.startDist.value
        var keepReading = true

        while (keepReading) {
            val pressed = awaitPointerEvent().changes.filter { it.pressed }
            if (pressed.isEmpty()) {
                keepReading = false
            } else if (pressed.size == 1) {
                val pointer = pressed[0]
                axis = resolveCarriageGestureAxis(
                    axis,
                    pointer.position.x - down.position.x,
                    pointer.position.y - down.position.y,
                    touchSlop
                )
                if (axis == CarriageGestureAxis.HORIZONTAL) {
                    localStartDist = handleCarriageBarDrag(
                        pointerPosX = pointer.position.x,
                        dragDeltaX = pointer.position.x - prevX,
                        localStartDist = localStartDist,
                        startPaddingPx = startPaddingPx,
                        chartWidthPx = chartWidthPx,
                        state = state
                    )
                    pointer.consume()
                    prevX = pointer.position.x
                } else if (axis == CarriageGestureAxis.VERTICAL && pointer.isConsumed) {
                    keepReading = false
                }
            }
        }

        if (axis == CarriageGestureAxis.HORIZONTAL) {
            if (!state.isPanMode.value) state.onDistanceSelected.value(null)
        } else if (axis != CarriageGestureAxis.VERTICAL && !state.isPanMode.value) {
            dispatchCarriageBarScrub(down.position.x, startPaddingPx, chartWidthPx, state)
        }
    }
}

private fun handleCarriageBarDrag(
    pointerPosX: Float,
    dragDeltaX: Float,
    localStartDist: Double,
    startPaddingPx: Float,
    chartWidthPx: Float,
    state: CarriageBarGestureState
): Double {
    val activeZoom = state.zoomScale.value
    val activeSpan = state.totalSpan.value
    val activeVisibleSpan = ElevationProfileZoomMath.calculateVisibleDistance(activeSpan, activeZoom)
    val onZoomChangedFn = state.onZoomChanged.value
    return if (state.isPanMode.value && activeSpan > MIN_PAN_SPAN_THRESHOLD && onZoomChangedFn != null) {
        val panStart = ElevationProfileZoomMath.applyPan(
            currentStartDist = localStartDist,
            visibleDist = activeVisibleSpan,
            panDeltaX = dragDeltaX,
            canvasWidth = chartWidthPx,
            totalDist = activeSpan
        )
        onZoomChangedFn(activeZoom, panStart)
        panStart
    } else {
        dispatchCarriageBarScrub(pointerPosX, startPaddingPx, chartWidthPx, state)
        localStartDist
    }
}

@Composable
private fun ActivityCarriageBarCanvas(
    params: CarriageBarRenderParams,
    barGestureModifier: Modifier,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(34.dp)
            .then(barGestureModifier)
            .testTag("activity_carriage_sync_bar_canvas")
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val plotWidth = size.width - params.startPaddingPx - params.endPaddingPx
            if (plotWidth <= 0f) return@Canvas
            val barTop = 7.dp.toPx()
            val barHeight = (size.height - 14.dp.toPx()).coerceAtLeast(12.dp.toPx())
            val cornerRadiusPx = 6.dp.toPx()
            val visibleSpan = ElevationProfileZoomMath.calculateVisibleDistance(params.totalSpan, params.zoomScale)

            val plotRect = Rect(
                left = params.startPaddingPx,
                top = barTop,
                right = params.startPaddingPx + plotWidth,
                bottom = barTop + barHeight
            )
            val clipRoundRect = Path().apply {
                addRoundRect(RoundRect(plotRect, CornerRadius(cornerRadiusPx, cornerRadiusPx)))
            }

            clipPath(clipRoundRect) {
                drawCarriageSegments(params, plotRect, plotWidth, barTop, barHeight, visibleSpan)
            }

            drawRoundRect(
                color = params.borderColor,
                topLeft = Offset(plotRect.left, plotRect.top),
                size = Size(plotWidth, barHeight),
                cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx),
                style = Stroke(width = 0.75.dp.toPx())
            )
            drawCarriageScrubIndicator(params, plotRect, plotWidth, visibleSpan)
        }
    }
}

private fun DrawScope.drawCarriageSegments(
    params: CarriageBarRenderParams,
    plotRect: Rect,
    plotWidth: Float,
    barTop: Float,
    barHeight: Float,
    visibleSpan: Double
) {
    val separatorWidthPx = 1.dp.toPx()
    val stopMarkerWidthPx = 2.5.dp.toPx()
    drawRect(
        color = params.borderColor.copy(alpha = BAR_BG_ALPHA),
        topLeft = Offset(plotRect.left, plotRect.top),
        size = Size(plotWidth, barHeight)
    )

    params.projectedSegments.forEachIndexed { idx, seg ->
        if (seg.endDomain <= seg.startDomain) return@forEachIndexed
        val rawLeft = params.startPaddingPx + ElevationProfileZoomMath.distanceToCanvasX(
            dist = seg.startDomain, startDist = params.startDist,
            visibleDist = visibleSpan, canvasWidth = plotWidth
        )
        val rawRight = params.startPaddingPx + ElevationProfileZoomMath.distanceToCanvasX(
            dist = seg.endDomain, startDist = params.startDist,
            visibleDist = visibleSpan, canvasWidth = plotWidth
        )
        val clampedLeft = rawLeft.coerceIn(plotRect.left, plotRect.right)
        val clampedRight = rawRight.coerceIn(plotRect.left, plotRect.right)
        if (clampedRight > clampedLeft) {
            drawRect(
                color = TTColor.getCarriageModeColor(seg.mode),
                topLeft = Offset(clampedLeft, barTop),
                size = Size(clampedRight - clampedLeft, barHeight)
            )
            if (idx > 0 && rawLeft > plotRect.left && rawLeft < plotRect.right) {
                drawLine(
                    color = params.surfaceColor,
                    start = Offset(rawLeft, barTop),
                    end = Offset(rawLeft, barTop + barHeight),
                    strokeWidth = separatorWidthPx
                )
            }
        }
    }

    val effectiveMarkerWidth = stopMarkerWidthPx.coerceAtMost(plotRect.width)
    val maxMarkerLeft = (plotRect.right - effectiveMarkerWidth).coerceAtLeast(plotRect.left)
    params.projectedSegments.forEach { seg ->
        if (seg.endDomain > seg.startDomain) return@forEach
        val x = params.startPaddingPx + ElevationProfileZoomMath.distanceToCanvasX(
            dist = seg.startDomain, startDist = params.startDist,
            visibleDist = visibleSpan, canvasWidth = plotWidth
        )
        if (x in plotRect.left..plotRect.right) {
            val markerLeft = (x - effectiveMarkerWidth / HALF_DIVISOR).coerceIn(plotRect.left, maxMarkerLeft)
            drawRect(
                color = TTColor.getCarriageModeColor(seg.mode),
                topLeft = Offset(markerLeft, barTop),
                size = Size(effectiveMarkerWidth, barHeight)
            )
        }
    }
}

private fun DrawScope.drawCarriageScrubIndicator(
    params: CarriageBarRenderParams,
    plotRect: Rect,
    plotWidth: Float,
    visibleSpan: Double
) {
    val cursorPos = params.cursorDomainPosition ?: return
    val inVisibleSpan = cursorPos >= params.startDist && cursorPos <= params.startDist + visibleSpan
    if (!inVisibleSpan) return
    val cursorX = params.startPaddingPx + ElevationProfileZoomMath.distanceToCanvasX(
        dist = cursorPos, startDist = params.startDist,
        visibleDist = visibleSpan, canvasWidth = plotWidth
    )
    if (cursorX in plotRect.left..plotRect.right) {
        val indicatorTop = 2.dp.toPx()
        val indicatorBottom = size.height - 2.dp.toPx()
        drawLine(
            color = params.cursorHaloColor,
            start = Offset(cursorX, indicatorTop),
            end = Offset(cursorX, indicatorBottom),
            strokeWidth = 4.dp.toPx()
        )
        drawLine(
            color = params.cursorColor,
            start = Offset(cursorX, indicatorTop),
            end = Offset(cursorX, indicatorBottom),
            strokeWidth = 2.dp.toPx()
        )
        drawCircle(
            color = params.cursorColor,
            radius = 3.dp.toPx(),
            center = Offset(cursorX, indicatorTop + 1.5.dp.toPx())
        )
    }
}

@Composable
private fun ActivityCarriageBarHeaderRow(
    activeScrubMode: PhoneCarriageMode?,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.padding(horizontal = 16.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = stringResource(R.string.carriage_timeline_card_title),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (activeScrubMode != null) {
            val modeColor = TTColor.getCarriageModeColor(activeScrubMode)
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = modeColor.copy(alpha = BADGE_BG_ALPHA),
                border = BorderStroke(1.dp, modeColor.copy(alpha = BORDER_ALPHA)),
                modifier = Modifier.testTag("activity_carriage_scrub_readout")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(modeColor)
                    )
                    Icon(
                        imageVector = carriageModeIcon(activeScrubMode),
                        contentDescription = null,
                        tint = modeColor,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = stringResource(activeScrubMode.labelResId),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

private fun sampleSyncBarTimeline(): ActivityCarriageTimeline = ActivityCarriageTimeline(
    segments = SAMPLE_TIMELINE_SEGMENTS,
    modeSummaries = SAMPLE_TIMELINE_SUMMARIES,
    totalDurationSeconds = SAMPLE_TOTAL_DURATION_SEC,
    totalDistanceMeters = SAMPLE_TOTAL_DISTANCE_M,
    startSec = 0L,
    endSec = SAMPLE_TOTAL_DURATION_SEC
)

private fun sampleSyncBarPath(): List<PathPoint> = List(SAMPLE_PATH_COUNT) { idx ->
    PathPoint(
        distance = idx * SAMPLE_STEP_DISTANCE_M,
        latLng = LatLng(SAMPLE_START_LAT + idx * SAMPLE_COORD_STEP, SAMPLE_START_LNG + idx * SAMPLE_COORD_STEP),
        altitude = SAMPLE_BASE_ALTITUDE_M + idx * SAMPLE_ALTITUDE_STEP_M,
        timeSec = idx * SAMPLE_TIME_STEP_SEC
    )
}

@Preview(showBackground = true, name = "Light - Scrubbing Walking Phase")
@Composable
private fun ActivityCarriageSyncBarLightPreview() {
    ATrainingTrackerTheme(darkTheme = false) {
        Surface {
            ActivityCarriageSyncBar(
                timeline = sampleSyncBarTimeline(),
                pathPoints = sampleSyncBarPath(),
                currentDistance = SAMPLE_LIGHT_SCRUB_DIST,
                onDistanceSelected = {}
            )
        }
    }
}

@Preview(showBackground = true, name = "Dark - Scrubbing Bike Phase")
@Composable
private fun ActivityCarriageSyncBarDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true) {
        Surface {
            ActivityCarriageSyncBar(
                timeline = sampleSyncBarTimeline(),
                pathPoints = sampleSyncBarPath(),
                currentDistance = SAMPLE_DARK_SCRUB_DIST,
                onDistanceSelected = {}
            )
        }
    }
}

@Preview(showBackground = true, name = "AMOLED - Idle")
@Composable
private fun ActivityCarriageSyncBarAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        Surface {
            ActivityCarriageSyncBar(
                timeline = sampleSyncBarTimeline(),
                pathPoints = sampleSyncBarPath(),
                currentDistance = null,
                onDistanceSelected = {}
            )
        }
    }
}
