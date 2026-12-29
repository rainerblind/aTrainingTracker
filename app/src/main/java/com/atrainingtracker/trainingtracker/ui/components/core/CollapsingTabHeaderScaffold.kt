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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.LayoutConstants
import com.atrainingtracker.trainingtracker.ui.util.CollapsingAppBarNestedScrollConnection

/**
 * Optional override for the status-bar [WindowInsets] consumed by [CollapsingTabHeaderScaffold].
 *
 * Production callers leave this `null` so [WindowInsets.statusBars] is used directly. Compose UI
 * tests can provide a deterministic synthetic inset (e.g. `WindowInsets(top = 48.dp)`) to verify
 * status-bar inclusion and transparent scroll-away behavior across screens without modifying
 * screen-level composable signatures.
 */
val LocalCollapsingHeaderStatusBarInsets = compositionLocalOf<WindowInsets?> { null }

/**
 * Default test tags for [CollapsingTabHeaderScaffold].
 */
object CollapsingTabHeaderTestTags {
    const val HEADER = "collapsing_tab_header_surface"
    const val STATUS_BAR_SCRIM = "collapsing_tab_header_status_bar_scrim"
}

/**
 * Reactive scroll-coordination state exposed to [CollapsingTabHeaderScaffold] content slots.
 *
 * Reading [appBarOffsetPx] or [visibleHeaderHeightDp] inside child pager/list scopes keeps scroll
 * frame recompositions isolated from the scaffold's root `Box`, header `Surface`, and overlays.
 */
@Stable
class CollapsingTabHeaderState internal constructor(
    private val connection: CollapsingAppBarNestedScrollConnection,
    private val density: Density
) {
    /** Current maximum collapsible height of the header in pixels (including status bar). */
    val appBarMaxHeightPx: Int
        get() = connection.appBarMaxHeight

    /** Current vertical translation offset of the header in pixels (`-appBarMaxHeightPx..0`). */
    val appBarOffsetPx: Int
        get() = connection.appBarOffset.coerceIn(-connection.appBarMaxHeight, 0)

    /** Dynamic visible height of the collapsing header in [Dp] (`>= 0.dp`). */
    val visibleHeaderHeightDp: Dp
        get() = with(density) {
            (connection.appBarMaxHeight + connection.appBarOffset).coerceAtLeast(0).toDp()
        }
}

/**
 * Shared edge-to-edge collapsible tab-header container (`Design Guidelines §5.1`, `REQ-UI-250`,
 * `REQ-REV-026`, `ATT-10029`).
 *
 * Encapsulates the canonical collapsing tabbed list pattern established by `WorkoutTabsScreen`:
 * 1. Includes `statusBarHeight` (`WindowInsets.statusBars` top inset) in
 *    [CollapsingAppBarNestedScrollConnection.appBarMaxHeight] with **no** pinned opaque status-bar
 *    scrim, so the entire `primaryContainer` header (including the status-bar area) scrolls away
 *    transparently on upward drag and returns smoothly on downward Quick Return.
 * 2. Tracks the exact rendered header height via `Modifier.onSizeChanged` so large font scales
 *    (130%) or dynamic rows (such as active filter chips) collapse without residual slivers.
 * 3. Automatically re-expands a collapsed header whenever [expandHeaderKey] changes (e.g., tab or
 *    sub-view switch) so a collapsed header can never strand on an empty or non-scrollable page.
 * 4. Defers vertical header translation to the layout phase (`Modifier.offset { ... }`) and passes
 *    [CollapsingTabHeaderState] into [content] for 1:1 vertical header/list lockstep.
 */
@Composable
fun CollapsingTabHeaderScaffold(
    modifier: Modifier = Modifier,
    headerContentHeight: Dp = LayoutConstants.COMPACT_HEADER_CONTENT_HEIGHT,
    headerModifier: Modifier = Modifier.testTag(CollapsingTabHeaderTestTags.HEADER),
    headerContainerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    expandHeaderKey: Any? = Unit,
    statusBarInsets: WindowInsets? = null,
    header: @Composable ColumnScope.() -> Unit,
    overlay: @Composable BoxScope.() -> Unit = {},
    content: @Composable BoxScope.(CollapsingTabHeaderState) -> Unit
) {
    val density = LocalDensity.current
    val effectiveStatusBarInsets = statusBarInsets
        ?: LocalCollapsingHeaderStatusBarInsets.current
        ?: WindowInsets.statusBars
    val statusBarHeight = effectiveStatusBarInsets.asPaddingValues().calculateTopPadding()
    val initialAppBarMaxHeightPx = with(density) {
        (statusBarHeight + headerContentHeight).roundToPx()
    }
    val connection = remember(initialAppBarMaxHeightPx) {
        CollapsingAppBarNestedScrollConnection(initialAppBarMaxHeightPx)
    }
    val headerState = remember(connection, density) {
        CollapsingTabHeaderState(connection = connection, density = density)
    }

    LaunchedEffect(expandHeaderKey) {
        if (connection.appBarOffset < 0) {
            connection.onPreScroll(
                available = Offset(0f, connection.appBarMaxHeight.toFloat()),
                source = NestedScrollSource.SideEffect
            )
        }
    }

    Surface(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(connection)
        ) {
            content(headerState)

            CollapsingStatusBarFadeScrim(
                headerState = headerState,
                statusBarHeight = statusBarHeight,
                modifier = Modifier.align(Alignment.TopCenter)
            )

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { size ->
                        if (size.height > 0 && connection.appBarMaxHeight != size.height) {
                            connection.appBarMaxHeight = size.height
                        }
                    }
                    .offset { IntOffset(0, connection.appBarOffset) }
                    .then(headerModifier),
                color = headerContainerColor
            ) {
                Column(modifier = Modifier.windowInsetsPadding(effectiveStatusBarInsets)) {
                    header()
                }
            }

            overlay()
        }
    }
}

internal val STATUS_BAR_SCRIM_FEATHER_DP = 16.dp
private const val STATUS_BAR_SCRIM_TOP_ALPHA = 0.99f
private const val STATUS_BAR_SCRIM_BAR_BOTTOM_ALPHA = 0.95f

/**
 * Lightweight translucent top gradient fade rendered over [statusBarHeight] plus a smooth
 * [STATUS_BAR_SCRIM_FEATHER_DP] bottom feather strictly when
 * [CollapsingTabHeaderState.appBarOffsetPx] is negative (`< 0`) (`REQ-UI-250.7`, `REQ-REV-026.4.1`,
 * `ATT-10737`).
 *
 * Scoped in its own composable so reading [CollapsingTabHeaderState.appBarOffsetPx] during scroll
 * never invalidates the parent scaffold or header `Surface`. Maintains high `surface` opacity
 * (`0.99f -> 0.95f`) across the full Android status-bar clock/icon band before feathering smoothly
 * to `0f` over `16.dp`, so empty background pixels remain identical while scrolled card text never
 * collides into system clock/status-bar icons without pinning an opaque `primaryContainer` bar
 * (`ATT-10029`).
 */
@Composable
private fun CollapsingStatusBarFadeScrim(
    headerState: CollapsingTabHeaderState,
    statusBarHeight: Dp,
    modifier: Modifier = Modifier
) {
    val offsetPx = headerState.appBarOffsetPx
    if (offsetPx >= 0 || statusBarHeight <= 0.dp) return
    val density = LocalDensity.current
    val totalHeight = statusBarHeight + STATUS_BAR_SCRIM_FEATHER_DP
    val statusBarPx = with(density) { statusBarHeight.toPx() }
    val totalHeightPx = with(density) { totalHeight.toPx() }
    if (statusBarPx <= 0f || totalHeightPx <= 0f) return
    val fadeProgress = (-offsetPx.toFloat() / statusBarPx).coerceIn(0f, 1f)
    val statusBarStop = (statusBarPx / totalHeightPx).coerceIn(0f, 1f)
    val surfaceBase = MaterialTheme.colorScheme.surface
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(totalHeight)
            .background(
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0f to surfaceBase.copy(alpha = STATUS_BAR_SCRIM_TOP_ALPHA * fadeProgress),
                        statusBarStop to surfaceBase.copy(alpha = STATUS_BAR_SCRIM_BAR_BOTTOM_ALPHA * fadeProgress),
                        1f to surfaceBase.copy(alpha = 0f)
                    )
                )
            )
            .testTag(CollapsingTabHeaderTestTags.STATUS_BAR_SCRIM)
    )
}

private const val PREVIEW_SAMPLE_ITEM_COUNT = 3

@Preview(name = "Collapsing Tab Header Light", showBackground = true)
@Preview(name = "Collapsing Tab Header Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewCollapsingTabHeaderScaffold() {
    ATrainingTrackerTheme(setWindowColors = false) {
        CollapsingTabHeaderPreviewBody()
    }
}

@Preview(name = "Collapsing Tab Header AMOLED", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewCollapsingTabHeaderScaffoldAmoled() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true, setWindowColors = false) {
        CollapsingTabHeaderPreviewBody()
    }
}

@Composable
private fun CollapsingTabHeaderPreviewBody() {
    CollapsingTabHeaderScaffold(
        header = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(LayoutConstants.HEADER_TITLE_ROW_HEIGHT)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Sample Tabbed Screen",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
    ) { headerState ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = headerState.visibleHeaderHeightDp + 12.dp,
                start = 16.dp,
                end = 16.dp,
                bottom = 16.dp
            )
        ) {
            items(PREVIEW_SAMPLE_ITEM_COUNT) { index ->
                Text(
                    text = "Item #${index + 1}",
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            }
        }
    }
}
