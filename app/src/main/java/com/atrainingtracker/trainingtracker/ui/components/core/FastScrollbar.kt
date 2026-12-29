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

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private class DragScrollJobHolder(var job: Job? = null)

/**
 * A shared layout container that overlays [FastScrollbar] flush on the right edge of a scrollable composable
 * (REQ-UI-148, ATT-866, ATT-939).
 *
 * @param state The [LazyListState] governing the contained list.
 * @param modifier Modifier applied to the outer Box container.
 * @param topPadding Top inset padding applied to the scrollbar (e.g. for collapsing headers).
 * @param bottomPadding Bottom inset padding applied to the scrollbar (e.g. for system navigation bar or FABs).
 * @param thumbColor Color of the scrollbar thumb pill.
 * @param trackColor Color of the background scrollbar track.
 * @param content Composable lambda containing the [androidx.compose.foundation.lazy.LazyColumn] or other content.
 */
@Composable
fun FastScrollableBox(
    state: LazyListState,
    modifier: Modifier = Modifier,
    topPadding: Dp = 0.dp,
    bottomPadding: Dp = 0.dp,
    thumbColor: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f),
    content: @Composable BoxScope.() -> Unit
) {
    Box(modifier = modifier.fillMaxSize()) {
        content()
        FastScrollbar(
            state = state,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(top = topPadding, bottom = bottomPadding),
            thumbColor = thumbColor,
            trackColor = trackColor
        )
    }
}

/**
 * A draggable fast-scroll bar for LazyColumn housed in core design package (REQ-UI-148, ATT-939).
 *
 * @param state The [LazyListState] being scrolled.
 * @param modifier Modifier applied to the scrollbar layout.
 * @param thumbColor Tint color applied to the thumb indicator.
 * @param trackColor Background color of the scroll track line.
 */
@Composable
fun FastScrollbar(
    state: LazyListState,
    modifier: Modifier = Modifier,
    thumbColor: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f)
) {
    val coroutineScope = rememberCoroutineScope()
    val dragScrollHolder = remember { DragScrollJobHolder() }
    var trackHeightPx by remember { mutableIntStateOf(0) }
    val isScrollable by remember(state) { derivedStateOf { isLazyListScrollable(state) } }
    if (!isScrollable) return

    val scrollProgress by remember(state) { derivedStateOf { computeLazyListScrollProgress(state) } }
    val alpha by animateFloatAsState(
        targetValue = if (state.isScrollInProgress) 1f else 0.4f,
        animationSpec = tween(durationMillis = 500),
        label = "scrollbar_alpha"
    )
    val thumbHeightDp = 48.dp
    val thumbHeightPx = with(LocalDensity.current) { thumbHeightDp.toPx() }
    var isDragging by remember { mutableStateOf(false) }
    var dragProgress by remember { mutableFloatStateOf(0f) }
    val currentScrollProgress by rememberUpdatedState(scrollProgress)
    val canRenderTrackAndThumb = trackHeightPx == 0 || trackHeightPx >= thumbHeightPx

    LaunchedEffect(scrollProgress, isDragging) { if (!isDragging) dragProgress = scrollProgress }
    LaunchedEffect(canRenderTrackAndThumb) {
        if (!canRenderTrackAndThumb) {
            isDragging = false
            dragScrollHolder.job?.cancel()
            dragScrollHolder.job = null
        }
    }

    // Keep outer measurement Box mounted across transient height shrinks (REQ-UI-2816.4)
    Box(
        modifier = modifier
            .fillMaxHeight()
            .width(28.dp)
            .alpha(if (canRenderTrackAndThumb) alpha else 0f)
            .onGloballyPositioned { trackHeightPx = it.size.height }
    ) {
        if (canRenderTrackAndThumb) {
            FastScrollbarTrackAndThumb(
                state, trackColor, thumbColor, thumbHeightDp, thumbHeightPx, trackHeightPx,
                if (isDragging) dragProgress else scrollProgress,
                onDragStart = {
                    isDragging = true
                    dragProgress = currentScrollProgress
                },
                onDragEndOrCancel = { isDragging = false },
                onDragDeltaY = { deltaY ->
                    dragProgress = dispatchFastScrollDrag(
                        state, dragProgress, deltaY, trackHeightPx, thumbHeightPx, dragScrollHolder, coroutineScope
                    )
                }
            )
        }
    }
}

private fun isLazyListScrollable(state: LazyListState): Boolean {
    val layoutInfo = state.layoutInfo
    return layoutInfo.totalItemsCount > layoutInfo.visibleItemsInfo.size && layoutInfo.totalItemsCount > 0
}

@Suppress("LongParameterList")
private fun dispatchFastScrollDrag(
    state: LazyListState,
    currentDragProgress: Float,
    deltaY: Float,
    trackHeightPx: Int,
    thumbHeightPx: Float,
    dragScrollHolder: DragScrollJobHolder,
    coroutineScope: kotlinx.coroutines.CoroutineScope
): Float {
    val totalItemsCount = state.layoutInfo.totalItemsCount
    if (totalItemsCount <= 0) return currentDragProgress
    val travelDistancePx = (trackHeightPx - thumbHeightPx).coerceAtLeast(1f)
    val nextProgress = calculateAccumulatedProgress(currentDragProgress, deltaY, travelDistancePx)
    val targetIndex = calculateTargetIndexFromProgress(nextProgress, totalItemsCount)
    dragScrollHolder.job?.cancel()
    dragScrollHolder.job = coroutineScope.launch { state.scrollToItem(targetIndex) }
    return nextProgress
}

private fun computeLazyListScrollProgress(state: LazyListState): Float {
    val layoutInfo = state.layoutInfo
    val totalItemsCount = layoutInfo.totalItemsCount
    val visibleItemsCount = layoutInfo.visibleItemsInfo.size
    val firstVisibleItem = layoutInfo.visibleItemsInfo.firstOrNull()
    return if (totalItemsCount == 0 || firstVisibleItem == null) {
        0f
    } else {
        calculateNormalizedScrollProgress(
            firstVisibleIndex = state.firstVisibleItemIndex,
            firstVisibleOffset = state.firstVisibleItemScrollOffset,
            itemSize = firstVisibleItem.size,
            visibleItemsCount = visibleItemsCount,
            totalItems = totalItemsCount,
            canScrollForward = state.canScrollForward
        )
    }
}

@Suppress("LongParameterList")
@Composable
private fun androidx.compose.foundation.layout.BoxScope.FastScrollbarTrackAndThumb(
    state: LazyListState,
    trackColor: Color,
    thumbColor: Color,
    thumbHeightDp: androidx.compose.ui.unit.Dp,
    thumbHeightPx: Float,
    trackHeightPx: Int,
    effectiveProgress: Float,
    onDragStart: () -> Unit,
    onDragEndOrCancel: () -> Unit,
    onDragDeltaY: (Float) -> Unit
) {
    val currentOnDragStart by rememberUpdatedState(onDragStart)
    val currentOnDragEndOrCancel by rememberUpdatedState(onDragEndOrCancel)
    val currentOnDragDeltaY by rememberUpdatedState(onDragDeltaY)

    Box(
        modifier = Modifier
            .fillMaxHeight()
            .width(4.dp)
            .background(trackColor)
            .align(Alignment.CenterEnd)
    )
    Box(
        modifier = Modifier
            .testTag("fast_scrollbar_thumb")
            .offset {
                val maxOffsetPx = (trackHeightPx - thumbHeightPx).coerceAtLeast(0f)
                val offsetY = (effectiveProgress * maxOffsetPx)
                    .roundToInt()
                    .coerceIn(0, maxOffsetPx.roundToInt())
                IntOffset(0, offsetY)
            }
            .height(thumbHeightDp)
            .width(28.dp)
            .align(Alignment.TopEnd)
            .pointerInput(state) {
                detectDragGestures(
                    onDragStart = { currentOnDragStart() },
                    onDragEnd = { currentOnDragEndOrCancel() },
                    onDragCancel = { currentOnDragEndOrCancel() },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        currentOnDragDeltaY(dragAmount.y)
                    }
                )
            }
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(8.dp)
                .clip(CircleShape)
                .background(thumbColor)
                .align(Alignment.CenterEnd)
        )
    }
}

/**
 * Calculates full-range normalized scroll progress (0.0 at top to 1.0 at bottom) accounting for visible viewport items
 * and [canScrollForward] so the thumb reaches the bottom of the track (REQ-UI-2816.4).
 */
fun calculateNormalizedScrollProgress(
    firstVisibleIndex: Int,
    firstVisibleOffset: Int,
    itemSize: Int,
    visibleItemsCount: Int,
    totalItems: Int,
    canScrollForward: Boolean
): Float {
    val scrollableItems = (totalItems - visibleItemsCount.coerceAtLeast(0)).coerceAtLeast(0)
    return when {
        totalItems <= 0 || itemSize <= 0 || scrollableItems == 0 -> 0f
        !canScrollForward -> 1f
        else -> {
            val rawProgress = firstVisibleIndex.toFloat() + firstVisibleOffset.toFloat() / itemSize
            (rawProgress / scrollableItems.toFloat()).coerceIn(0f, 1f)
        }
    }
}

/**
 * Calculates the current scroll progress (0.0 to 1.0) based on the first visible item and total item count.
 */
fun calculateScrollProgress(
    firstVisibleIndex: Int,
    firstVisibleOffset: Int,
    itemSize: Int,
    totalItems: Int
): Float {
    if (totalItems <= 0 || itemSize <= 0) return 0f
    val progress = (firstVisibleIndex.toFloat() + firstVisibleOffset.toFloat() / itemSize) / totalItems.toFloat()
    return progress.coerceIn(0f, 1f)
}

/**
 * Continuously accumulates fractional drag displacement into a normalized scroll progress (0.0 to 1.0).
 */
fun calculateAccumulatedProgress(
    currentProgress: Float,
    dragDeltaY: Float,
    trackLengthPx: Float
): Float {
    if (trackLengthPx <= 0f) return currentProgress.coerceIn(0f, 1f)
    return (currentProgress + dragDeltaY / trackLengthPx).coerceIn(0f, 1f)
}

/**
 * Calculates the target item index from continuous scroll progress.
 */
fun calculateTargetIndexFromProgress(
    progress: Float,
    totalItems: Int
): Int {
    if (totalItems <= 0) return 0
    return (progress.coerceIn(0f, 1f) * (totalItems - 1)).roundToInt().coerceIn(0, totalItems - 1)
}

