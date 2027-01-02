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

package com.atrainingtracker.trainingtracker.ui.aftermath

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import com.atrainingtracker.trainingtracker.ui.util.CollapsingAppBarNestedScrollConnection
import kotlinx.coroutines.launch

@Composable
internal fun WorkoutDetailMainPagerAndChromeBox(
    state: WorkoutDetailContainerState,
    props: WorkoutDetailRenderProps,
    isTouchingInteractiveCanvas: Boolean,
    onInteractiveCanvasTouch: (Boolean) -> Unit,
    lastTouchXDp: Float?,
    onLastTouchXDpChange: (Float?) -> Unit,
    modifier: Modifier = Modifier
) {
    val currentPageIndex = state.pagerState.currentPage.coerceIn(0, (state.visibleTabs.size - 1).coerceAtLeast(0))
    val activeTab = state.visibleTabs[currentPageIndex]
    BoxWithConstraints(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        val density = LocalDensity.current
        val screenWidthDp = maxWidth.value
        val activeTabRequiresGestureIsolation = remember(
            activeTab, props.availability, props.detailPreferences,
            isTouchingInteractiveCanvas, lastTouchXDp, screenWidthDp
        ) {
            activeTab.requiresHorizontalGestureIsolation(
                props.availability, props.detailPreferences, isTouchingInteractiveCanvas, lastTouchXDp, screenWidthDp
            )
        }
        val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
        val connection = remember { CollapsingAppBarNestedScrollConnection(0) }
        var headerHeightPx by remember { mutableIntStateOf(0) }
        var totalTopChromeHeightPx by remember { mutableIntStateOf(0) }
        LaunchedEffect(isLandscape, totalTopChromeHeightPx, headerHeightPx) {
            val maxCollapse = calculateWorkoutDetailMaxCollapsePx(isLandscape, headerHeightPx, totalTopChromeHeightPx)
            if (maxCollapse > 0) connection.appBarMaxHeight = maxCollapse
        }
        val currentTopPaddingDp = with(density) {
            (totalTopChromeHeightPx + connection.appBarOffset).coerceAtLeast(0).toDp()
        }
        WorkoutDetailGestureScopeBox(
            useStatusBarsPadding = props.useStatusBarsPadding,
            connection = connection,
            onLastTouchXDpChange = onLastTouchXDpChange,
            onInteractiveCanvasTouch = onInteractiveCanvasTouch
        ) {
            WorkoutDetailHorizontalPagerHost(
                state = state, props = props,
                activeTabRequiresGestureIsolation = activeTabRequiresGestureIsolation,
                currentTopPaddingDp = currentTopPaddingDp,
                onInteractiveCanvasTouch = onInteractiveCanvasTouch
            )
            WorkoutDetailTopChromeHost(
                state = state, props = props, currentPageIndex = currentPageIndex, activeTabId = activeTab.id,
                isLandscape = isLandscape, connection = connection, headerHeightPx = headerHeightPx,
                totalTopChromeHeightPx = totalTopChromeHeightPx,
                onHeaderHeightMeasured = { headerHeightPx = it },
                onTotalTopChromeHeightMeasured = { totalTopChromeHeightPx = it }
            )
        }
    }
}

@Composable
private fun WorkoutDetailTopChromeHost(
    state: WorkoutDetailContainerState,
    props: WorkoutDetailRenderProps,
    currentPageIndex: Int,
    activeTabId: String,
    isLandscape: Boolean,
    connection: CollapsingAppBarNestedScrollConnection,
    headerHeightPx: Int,
    totalTopChromeHeightPx: Int,
    onHeaderHeightMeasured: (Int) -> Unit,
    onTotalTopChromeHeightMeasured: (Int) -> Unit
) {
    val coroutineScope = rememberCoroutineScope()
    WorkoutDetailTopChrome(
        context = LocalContext.current, workoutData = props.workoutData, visibleTabs = state.visibleTabs,
        currentPageIndex = currentPageIndex, activeTabId = activeTabId, isLandscape = isLandscape,
        connection = connection, headerHeightPx = headerHeightPx,
        totalTopChromeHeightPx = totalTopChromeHeightPx,
        onHeaderHeightMeasured = onHeaderHeightMeasured,
        onTotalTopChromeHeightMeasured = onTotalTopChromeHeightMeasured,
        onClusterClick = props.onClusterClick, onEditWorkout = props.onEditWorkout,
        onShareWorkout = { state.showShareModeSheetState.value = true },
        onOpenTabsConfig = props.onOpenTabsConfig, onOpenTabsConfigForTab = props.onOpenTabsConfigForTab,
        onChangeCluster = props.onChangeCluster, headerActions = props.headerActions,
        workoutMmpSnapshot = props.workoutMmpSnapshot, onExcludedFromPrsChange = props.onExcludedFromPrsChange,
        onDismissSoftPowerAnomaly = props.onDismissSoftPowerAnomaly,
        onSelectTab = { index ->
            state.pendingTargetTabSectionState.value = null
            state.pendingScrollSectionState.value = null
            coroutineScope.launch { state.pagerState.animateScrollToPage(index) }
        }
    )
}

@Composable
private fun WorkoutDetailGestureScopeBox(
    useStatusBarsPadding: Boolean,
    connection: CollapsingAppBarNestedScrollConnection,
    onLastTouchXDpChange: (Float?) -> Unit,
    onInteractiveCanvasTouch: (Boolean) -> Unit,
    content: @Composable BoxScope.() -> Unit
) {
    val density = LocalDensity.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(if (useStatusBarsPadding) Modifier.statusBarsPadding() else Modifier)
            .clipToBounds()
            .nestedScroll(connection)
            .pointerInput(density) {
                awaitEachGesture {
                    val down = awaitFirstDown(pass = PointerEventPass.Initial, requireUnconsumed = false)
                    onLastTouchXDpChange(with(density) { down.position.x.toDp().value })
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                    } while (event.changes.any { it.pressed })
                    onLastTouchXDpChange(null)
                    onInteractiveCanvasTouch(false)
                }
            },
        content = content
    )
}

@Composable
private fun WorkoutDetailHorizontalPagerHost(
    state: WorkoutDetailContainerState,
    props: WorkoutDetailRenderProps,
    activeTabRequiresGestureIsolation: Boolean,
    currentTopPaddingDp: Dp,
    onInteractiveCanvasTouch: (Boolean) -> Unit
) {
    val coroutineScope = rememberCoroutineScope()
    HorizontalPager(
        state = state.pagerState,
        userScrollEnabled = !activeTabRequiresGestureIsolation,
        modifier = Modifier.fillMaxSize().padding(top = currentTopPaddingDp)
    ) { pageIndex ->
        WorkoutDetailTabPage(
            pageIndex = pageIndex,
            tab = state.visibleTabs[pageIndex],
            state = state,
            props = props,
            onSnapshotComplete = {
                state.triggerMapSnapshotState.value = false
                coroutineScope.launch {
                    state.originPageIndexState.value?.let { target ->
                        if (target in 0 until state.visibleTabs.size) state.pagerState.scrollToPage(target)
                        state.originPageIndexState.value = null
                    }
                    props.onSnapshotComplete?.invoke()
                }
            },
            onAddPhotos = { uris ->
                coroutineScope.launch {
                    uris.forEach { uri -> state.repository.addWorkoutPhoto(props.workoutData.id, uri, null) }
                    state.photosRefreshKeyState.intValue++
                    props.onPhotosRefreshRequested?.invoke()
                }
            },
            onInteractiveCanvasTouch = onInteractiveCanvasTouch
        )
    }
}
