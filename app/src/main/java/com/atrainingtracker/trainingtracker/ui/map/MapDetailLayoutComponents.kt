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

import android.graphics.Bitmap
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.formater.AltitudeFormatter
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.settings.ProfileXAxisDomain
import com.atrainingtracker.trainingtracker.ui.aftermath.ActivityCarriageTimeline
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneCardDisplayMode
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneDistributionData
import com.atrainingtracker.trainingtracker.ui.components.core.GlobalTelemetryZoomToolbar
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapRenderTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.util.Locale

private val CHART_TOUCH_START_PADDING = 50.dp
private val CHART_TOUCH_HISTOGRAM_END_PADDING = 52.dp
private val CHART_TOUCH_COMPACT_END_PADDING = 25.dp
private val LANDSCAPE_TOOLBAR_TOP_PADDING = 4.dp
private val LANDSCAPE_TOOLBAR_END_PADDING = 8.dp
private val SCRUB_OVERLAY_TOP_PADDING = 2.dp
private val SCRUB_OVERLAY_END_PADDING = 8.dp
private val SCRUB_OVERLAY_SPACING = 4.dp
private val LAP_SPLIT_BUTTON_SIZE = 32.dp
private val LAP_SPLIT_ICON_SIZE = 18.dp
private val FLOATING_ACTION_PADDING = 16.dp
private val FLOATING_ACTION_SPACING = 16.dp
private val SHARE_FAB_SIZE = 44.dp
private val SHARE_FAB_SHADOW = 6.dp
private val SHARE_FAB_TONAL = 2.dp
private val SHARE_PROGRESS_SIZE = 24.dp
private val SHARE_ICON_SIZE = 22.dp

/**
 * Shared modifier notifying [onInteractiveCanvasTouch] with `false` on initial pointer contact so
 * non-canvas controls (toolbar, splitter, floating actions, lower chrome) yield horizontal pager
 * gestures cleanly (`REQ-UI-2822.2`).
 */
internal fun Modifier.resetInteractiveCanvasTouchOnPress(
    onInteractiveCanvasTouch: ((Boolean) -> Unit)?
): Modifier {
    if (onInteractiveCanvasTouch == null) return this
    return this.pointerInput(onInteractiveCanvasTouch) {
        awaitPointerEventScope {
            while (true) {
                awaitPointerEvent(PointerEventPass.Initial)
                onInteractiveCanvasTouch(false)
            }
        }
    }
}

internal fun Modifier.chartInteractiveTouchDetector(
    density: Density,
    isLandscape: Boolean,
    alignWithHistogram: Boolean = true,
    onInteractiveCanvasTouch: ((Boolean) -> Unit)?
): Modifier {
    if (onInteractiveCanvasTouch == null) return this
    return this.pointerInput(density, isLandscape, alignWithHistogram, onInteractiveCanvasTouch) {
        val startPaddingPx = with(density) { CHART_TOUCH_START_PADDING.toPx() }
        val endPaddingDp = if (alignWithHistogram) {
            CHART_TOUCH_HISTOGRAM_END_PADDING
        } else {
            CHART_TOUCH_COMPACT_END_PADDING
        }
        val endPaddingPx = if (isLandscape) 0f else with(density) { endPaddingDp.toPx() }
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val firstChange = event.changes.firstOrNull() ?: continue
                if (event.changes.none { it.pressed }) {
                    onInteractiveCanvasTouch(false)
                } else {
                    val isInPlot = firstChange.position.x in startPaddingPx..(size.width - endPaddingPx)
                    onInteractiveCanvasTouch(isInPlot)
                }
            }
        }
    }
}

/**
 * Scope provided to [MapDetailLayout]'s optional `customLowerContent` slot so callers such as
 * `WorkoutDetailTabbedContent` can interleave the synchronized [ElevationProfileSection] and
 * [TelemetryChartsSection] in user-configured section order while sharing a single scrubbing
 * cursor, zoom/pan viewport, multi-sensor overlay state, gesture isolation, and snapshot capture
 * (`REQ-UI-2795` / `ATT-9508`).
 */
interface MapDetailLowerContentScope {
    @Composable
    fun ActivityCarriageBarSection(modifier: Modifier = Modifier)

    @Composable
    fun ElevationProfileSection(
        modifier: Modifier = Modifier,
        applyLandscapeToolbarTopPadding: Boolean = false
    )

    @Composable
    fun TelemetryChartsSection(
        modifier: Modifier = Modifier,
        applyLandscapeToolbarTopPadding: Boolean = false
    )
}

/**
 * Cohesive layout & visibility options for [MapDetailLayout] (`REQ-UI-2803.2`).
 */
data class MapDetailDisplayOptions(
    val useStatusBarsPadding: Boolean = true,
    val isBottomSheet: Boolean = !useStatusBarsPadding,
    val showHeader: Boolean = true,
    val showMap: Boolean = true,
    val showElevationProfile: Boolean = true,
    val showZoomControls: Boolean = true,
    val showTelemetryCharts: Boolean = true,
    val showElevationHistogram: Boolean = false,
    val showFloatingShareButton: Boolean = true,
    val showActivityCarriageBar: Boolean = false,
    val sportTypeId: Long? = null,
    val renderThemeOverride: OfflineMapRenderTheme? = null
)

/**
 * Cohesive telemetry, zone, climb, and overlay inputs for [MapDetailLayout] (`REQ-UI-2803.2`).
 */
data class MapDetailAnalyticsOptions(
    val initialBounds: LatLngBounds? = null,
    val minAltitudeOverride: Double? = null,
    val maxAltitudeOverride: Double? = null,
    val hrZoneDistribution: ZoneDistributionData? = null,
    val powerZoneDistribution: ZoneDistributionData? = null,
    val hrZoneDisplayMode: ZoneCardDisplayMode = ZoneCardDisplayMode.COLUMNS,
    val powerZoneDisplayMode: ZoneCardDisplayMode = ZoneCardDisplayMode.COLUMNS,
    val climbs: List<Climb> = emptyList(),
    val externalScrubDistance: Double? = null,
    val hrZoneThresholds: HeartRateZoneThresholds? = null,
    val powerZoneThresholds: PowerZoneThresholds? = null,
    val workoutData: WorkoutData? = null,
    val multiSensorOverlays: Map<TelemetryMetricType, List<TelemetrySourceSeries>> = emptyMap(),
    val hiddenCharts: Set<TelemetryChartKind> = emptySet(),
    val chartOrder: List<TelemetryChartKind> = DEFAULT_TELEMETRY_CHART_ORDER,
    val activityCarriageTimeline: ActivityCarriageTimeline? = null
)

/**
 * Cohesive interaction and lifecycle callbacks for [MapDetailLayout] (`REQ-UI-2803.2`).
 */
data class MapDetailInteractionCallbacks(
    val onMapClick: ((LatLng) -> Unit)? = null,
    val onHeaderHeightMeasured: ((Dp) -> Unit)? = null,
    val onCreateLapClick: ((Double) -> Unit)? = null,
    val onInteractiveCanvasTouch: ((Boolean) -> Unit)? = null,
    val onSnapshotComplete: (() -> Unit)? = null,
    val onToggleChartVisibility: ((TelemetryChartKind) -> Unit)? = null,
    val onChartOrderChange: ((List<TelemetryChartKind>) -> Unit)? = null,
    val onResetChartOrder: (() -> Unit)? = null,
    val onLowerScrollViewportPositioned: ((Float) -> Unit)? = null,
    val onScrubDistanceChange: ((Double?) -> Unit)? = null
)

internal data class MapDetailZoomState(
    val zoomScale: Float,
    val startDist: Double,
    val totalSpan: Double,
    val isPanMode: Boolean,
    val onZoomChanged: (Float, Double) -> Unit,
    val onPanModeToggle: () -> Unit
)

/**
 * Pure-Compose behind-foreground snapshot slot used when `showHeader == false` and snapshot sharing
 * is active (`REQ-REV-015`, `REQ-UI-2822.3`). Measures [header] at full parent width with `layout(0, 0)`,
 * records solely into [headerLayer] (omitting `drawLayer` so nothing paints on screen), strips
 * accessibility semantics, and blocks pointer dispatch to [header] without `-10_000 px` offsets,
 * `zIndex(-1f)`, `AtomicBoolean`, or `Channel.CONFLATED`.
 */
@Composable
internal fun MapDetailHeaderSnapshotSlot(
    headerLayer: GraphicsLayer,
    header: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clearAndSetSemantics {}
            .layout { measurable, layoutConstraints ->
                val placeable = measurable.measure(layoutConstraints.copy(minHeight = 0))
                layout(0, 0) {
                    placeable.place(0, 0)
                }
            }
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            awaitPointerEvent(PointerEventPass.Initial)
                                .changes
                                .forEach { it.consume() }
                        }
                    }
                }
                .drawWithContent {
                    headerLayer.record {
                        this@drawWithContent.drawContent()
                    }
                }
        ) {
            header()
        }
    }
}

@Composable
internal fun MapDetailZoomToolbar(
    zoomState: MapDetailZoomState,
    isLandscape: Boolean,
    touchModifier: Modifier,
    modifier: Modifier = Modifier
) {
    val layoutModifier = if (isLandscape) {
        modifier
            .padding(top = LANDSCAPE_TOOLBAR_TOP_PADDING, end = LANDSCAPE_TOOLBAR_END_PADDING)
            .then(touchModifier)
    } else {
        modifier
            .fillMaxWidth()
            .then(touchModifier)
    }
    GlobalTelemetryZoomToolbar(
        zoomScale = zoomState.zoomScale,
        startDist = zoomState.startDist,
        totalSpan = zoomState.totalSpan,
        onZoomChanged = zoomState.onZoomChanged,
        isPanMode = zoomState.isPanMode,
        onPanModeToggle = zoomState.onPanModeToggle,
        modifier = layoutModifier
    )
}

@Composable
internal fun MapDetailLowerViewport(
    scrollable: Boolean,
    hasZoomToolbar: Boolean,
    isLandscape: Boolean,
    zoomState: MapDetailZoomState,
    zoomToolbarTouchModifier: Modifier,
    lowerColumn: @Composable (Modifier) -> Unit,
    scrubbingOverlay: @Composable BoxScope.() -> Unit,
    modifier: Modifier = Modifier,
    lowerScrollState: ScrollState? = null,
    onLowerScrollViewportPositioned: ((Float) -> Unit)? = null
) {
    if (scrollable) {
        MapDetailScrollableLowerViewport(
            hasZoomToolbar = hasZoomToolbar,
            isLandscape = isLandscape,
            zoomState = zoomState,
            zoomToolbarTouchModifier = zoomToolbarTouchModifier,
            lowerColumn = lowerColumn,
            scrubbingOverlay = scrubbingOverlay,
            modifier = modifier,
            lowerScrollState = lowerScrollState,
            onLowerScrollViewportPositioned = onLowerScrollViewportPositioned
        )
    } else {
        MapDetailIntrinsicLowerViewport(
            hasZoomToolbar = hasZoomToolbar,
            isLandscape = isLandscape,
            zoomState = zoomState,
            zoomToolbarTouchModifier = zoomToolbarTouchModifier,
            lowerColumn = lowerColumn,
            scrubbingOverlay = scrubbingOverlay,
            modifier = modifier
        )
    }
}

@Composable
private fun MapDetailScrollableLowerViewport(
    hasZoomToolbar: Boolean,
    isLandscape: Boolean,
    zoomState: MapDetailZoomState,
    zoomToolbarTouchModifier: Modifier,
    lowerColumn: @Composable (Modifier) -> Unit,
    scrubbingOverlay: @Composable BoxScope.() -> Unit,
    modifier: Modifier,
    lowerScrollState: ScrollState?,
    onLowerScrollViewportPositioned: ((Float) -> Unit)?
) {
    val resolvedScrollState = lowerScrollState ?: rememberScrollState()
    Box(modifier = modifier) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (hasZoomToolbar && !isLandscape) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    MapDetailZoomToolbar(
                        zoomState = zoomState,
                        isLandscape = false,
                        touchModifier = zoomToolbarTouchModifier
                    )
                    scrubbingOverlay()
                }
            }
            val positionModifier = if (onLowerScrollViewportPositioned != null) {
                Modifier.onGloballyPositioned { coords ->
                    onLowerScrollViewportPositioned(coords.positionInRoot().y)
                }
            } else {
                Modifier
            }
            lowerColumn(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .then(positionModifier)
                    .verticalScroll(resolvedScrollState)
            )
        }
        if (hasZoomToolbar && isLandscape) {
            MapDetailZoomToolbar(
                zoomState = zoomState,
                isLandscape = true,
                touchModifier = zoomToolbarTouchModifier,
                modifier = Modifier.align(Alignment.TopEnd)
            )
        }
        if (!hasZoomToolbar || isLandscape) {
            scrubbingOverlay()
        }
    }
}

@Composable
private fun MapDetailIntrinsicLowerViewport(
    hasZoomToolbar: Boolean,
    isLandscape: Boolean,
    zoomState: MapDetailZoomState,
    zoomToolbarTouchModifier: Modifier,
    lowerColumn: @Composable (Modifier) -> Unit,
    scrubbingOverlay: @Composable BoxScope.() -> Unit,
    modifier: Modifier
) {
    Column(modifier = modifier.wrapContentHeight()) {
        if (hasZoomToolbar && !isLandscape) {
            Box(modifier = Modifier.fillMaxWidth()) {
                MapDetailZoomToolbar(
                    zoomState = zoomState,
                    isLandscape = false,
                    touchModifier = zoomToolbarTouchModifier
                )
                scrubbingOverlay()
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .wrapContentHeight()
        ) {
            lowerColumn(
                Modifier
                    .fillMaxWidth()
                    .wrapContentHeight()
            )
            if (hasZoomToolbar && isLandscape) {
                MapDetailZoomToolbar(
                    zoomState = zoomState,
                    isLandscape = true,
                    touchModifier = zoomToolbarTouchModifier,
                    modifier = Modifier.align(Alignment.TopEnd)
                )
            }
            if (!hasZoomToolbar || isLandscape) {
                scrubbingOverlay()
            }
        }
    }
}

@Composable
internal fun BoxScope.MapDetailScrubbingOverlay(
    selectedDistance: Double,
    activeScrubPoint: PathPoint,
    activeScrubAltitude: Double?,
    bSportType: BSportType,
    unit: MyUnits,
    showElevationProfile: Boolean,
    isElevationTimeDomain: Boolean,
    isTelemetryTimeDomain: Boolean,
    activeAltitudeOverlays: List<TelemetrySourceSeries>,
    altitudeFormatter: AltitudeFormatter,
    currentLocale: Locale,
    hrThresholds: HeartRateZoneThresholds?,
    powerThresholds: PowerZoneThresholds?,
    onCreateLapClick: ((Double) -> Unit)?
) {
    Row(
        modifier = Modifier
            .align(Alignment.TopEnd)
            .padding(top = SCRUB_OVERLAY_TOP_PADDING, end = SCRUB_OVERLAY_END_PADDING),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(SCRUB_OVERLAY_SPACING)
    ) {
        if (onCreateLapClick != null) {
            FilledTonalIconButton(
                onClick = { onCreateLapClick(selectedDistance) },
                modifier = Modifier.size(LAP_SPLIT_BUTTON_SIZE),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = TTAlpha.Overlay),
                    contentColor = MaterialTheme.colorScheme.primary
                )
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_lap_split_scissors),
                    contentDescription = stringResource(R.string.split_lap_action),
                    modifier = Modifier.size(LAP_SPLIT_ICON_SIZE)
                )
            }
        }
        val elevationOverlayReadout = if (showElevationProfile && activeAltitudeOverlays.isNotEmpty()) {
            val targetValue = if (isElevationTimeDomain) activeScrubPoint.timeSec.toDouble() else selectedDistance
            formatElevationOverlayScrubSummary(
                activeOverlaySeries = activeAltitudeOverlays,
                targetValue = targetValue,
                isTimeDomain = isElevationTimeDomain,
                unit = unit,
                altitudeFormatter = altitudeFormatter,
                locale = currentLocale
            )
        } else {
            null
        }
        val badgeDomain = if (showElevationProfile) {
            if (isElevationTimeDomain) ProfileXAxisDomain.TIME else ProfileXAxisDomain.DISTANCE
        } else {
            if (isTelemetryTimeDomain) ProfileXAxisDomain.TIME else ProfileXAxisDomain.DISTANCE
        }
        ScrubbingTelemetryBadge(
            point = activeScrubPoint,
            bSportType = bSportType,
            altitude = activeScrubAltitude,
            unit = unit,
            xAxisDomain = badgeDomain,
            hrZoneThresholds = hrThresholds,
            powerZoneThresholds = powerThresholds,
            overlayReadoutText = elevationOverlayReadout
        )
    }
}

@Composable
internal fun MapDetailMapPane(
    modifier: Modifier,
    controlsTopOffsetDp: Dp,
    bSportType: BSportType,
    zoomFocus: MapZoomFocus,
    displayOptions: MapDetailDisplayOptions,
    analyticsOptions: MapDetailAnalyticsOptions,
    callbacks: MapDetailInteractionCallbacks,
    noLocation: StateFlow<LatLng?>,
    selectedDistance: Double?,
    activeScrubPath: List<PathPoint>?,
    activeScrubPoint: PathPoint?,
    readyToTakeMapSnapshot: Boolean,
    isSharing: Boolean,
    onShareButtonClick: () -> Unit,
    onSnapshotReady: (Bitmap) -> Unit,
    onSnapshotError: () -> Unit,
    mapContent: MapContentScope.() -> Unit,
    overlay: @Composable BoxScope.() -> Unit,
    topEndActions: (@Composable ColumnScope.() -> Unit)?
) {
    val mapTouchModifier = if (callbacks.onInteractiveCanvasTouch != null) {
        Modifier.pointerInput(callbacks.onInteractiveCanvasTouch) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    callbacks.onInteractiveCanvasTouch.invoke(event.changes.any { it.pressed })
                }
            }
        }
    } else {
        Modifier
    }

    Box(modifier = modifier) {
        Box(modifier = Modifier.fillMaxSize().then(mapTouchModifier)) {
            ATrainingTrackerMap(
                zoomFocus = zoomFocus,
                initialBounds = analyticsOptions.initialBounds,
                bSportType = bSportType,
                sportTypeId = displayOptions.sportTypeId ?: analyticsOptions.workoutData?.sportId,
                currentLocationFlow = noLocation,
                selectedDistance = selectedDistance,
                activeScrubPath = activeScrubPath,
                activeScrubPoint = activeScrubPoint,
                renderThemeOverride = displayOptions.renderThemeOverride,
                modifier = Modifier.fillMaxSize(),
                shouldTakeSnapshot = readyToTakeMapSnapshot,
                onMapClick = callbacks.onMapClick,
                onSnapshotReady = onSnapshotReady,
                onSnapshotError = onSnapshotError,
                content = mapContent
            )
        }

        // FLOATING CONTROLS (Overlay & Share Button - REQ-UI-491 / ATT-5851 / REQ-REV-016.1: isolated above GoogleMap)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(1f)
                .padding(top = controlsTopOffsetDp)
        ) {
            overlay()

            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(FLOATING_ACTION_PADDING)
                    .resetInteractiveCanvasTouchOnPress(callbacks.onInteractiveCanvasTouch),
                verticalArrangement = Arrangement.spacedBy(FLOATING_ACTION_SPACING),
                horizontalAlignment = Alignment.End
            ) {
                if (displayOptions.showFloatingShareButton) {
                    MapDetailShareFab(
                        isSharing = isSharing,
                        onClick = onShareButtonClick
                    )
                }
                topEndActions?.invoke(this)
            }
        }
    }
}

@Composable
private fun MapDetailShareFab(
    isSharing: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.size(SHARE_FAB_SIZE),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = TTAlpha.Overlay),
        shadowElevation = SHARE_FAB_SHADOW,
        tonalElevation = SHARE_FAB_TONAL
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (isSharing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(SHARE_PROGRESS_SIZE),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary
                )
            } else {
                Icon(
                    imageVector = Icons.Default.Share,
                    contentDescription = stringResource(R.string.share),
                    modifier = Modifier.size(SHARE_ICON_SIZE),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

internal fun interpolateScrubAltitude(
    selectedDistance: Double,
    path: List<PathPoint>,
    isTrackless: Boolean
): Double? {
    val activeIndex = TelemetryChartSearch.findFloorIndex(
        points = path,
        targetValue = selectedDistance,
        isTimeDomain = isTrackless
    ).coerceAtLeast(0)
    val pLeft = path[activeIndex]
    val pRight = path.getOrNull(activeIndex + 1)
    val leftAlt = pLeft.altitude
    val rightAlt = pRight?.altitude
    val span = if (pRight == null) {
        0.0
    } else if (isTrackless) {
        (pRight.timeSec - pLeft.timeSec).toDouble()
    } else {
        pRight.distance - pLeft.distance
    }
    val hasInterpolatablePair = pRight != null && span > 0.0
    return if (hasInterpolatablePair && leftAlt != null && rightAlt != null) {
        val leftCoord = if (isTrackless) pLeft.timeSec.toDouble() else pLeft.distance
        val factor = ((selectedDistance - leftCoord) / span).coerceIn(0.0, 1.0)
        leftAlt + factor * (rightAlt - leftAlt)
    } else {
        leftAlt ?: rightAlt
    }
}

internal suspend fun executeSnapshotCaptureAndShare(
    captureHeader: suspend () -> Bitmap?,
    captureElevation: suspend () -> Bitmap?,
    captureAnalytics: suspend () -> Bitmap?,
    mapBitmap: Bitmap,
    shareAction: suspend (
        headerBmp: Bitmap?,
        mapBmp: Bitmap,
        elevationBmp: Bitmap?,
        analyticsBmp: Bitmap?
    ) -> Unit,
    onError: (Throwable) -> Unit,
    onFinally: () -> Unit
) {
    var hBmp: Bitmap? = null
    var eBmp: Bitmap? = null
    var aBmp: Bitmap? = null
    try {
        hBmp = captureHeader()
        eBmp = captureElevation()
        aBmp = captureAnalytics()
        withContext(NonCancellable) {
            shareAction(hBmp, mapBitmap, eBmp, aBmp)
        }
    } catch (_: CancellationException) {
        // Ignored: coroutine scope left composition (e.g. ChooserActivity was presented).
        // Prevents false failure toasts when the share operation succeeded (REQ-REV-006.5.d / ATT-7316).
    } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
        onError(e)
    } finally {
        listOfNotNull(hBmp, eBmp, aBmp, mapBitmap).forEach { bmp ->
            if (!bmp.isRecycled) bmp.recycle()
        }
        onFinally()
    }
}
