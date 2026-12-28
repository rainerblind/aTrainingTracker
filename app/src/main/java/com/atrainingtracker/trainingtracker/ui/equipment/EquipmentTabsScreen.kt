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

package com.atrainingtracker.trainingtracker.ui.equipment

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.ui.components.DeleteConfirmationDialog
import com.atrainingtracker.trainingtracker.ui.components.EmptyStatePlaceholder
import com.atrainingtracker.trainingtracker.ui.components.core.FastScrollableBox
import com.atrainingtracker.trainingtracker.ui.components.stats.RichStatsSheet
import com.atrainingtracker.trainingtracker.ui.components.stats.StatsData
import com.atrainingtracker.trainingtracker.ui.settings.supporter.GarageUpgradeNudgeDialog
import com.atrainingtracker.trainingtracker.ui.theme.LayoutConstants
import com.atrainingtracker.trainingtracker.ui.util.CollapsingAppBarNestedScrollConnection
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EquipmentTabsScreen(
    viewModel: EquipmentViewModel,
    initialTab: Int,
    onNavigateToWorkouts: (StatsData) -> Unit,
    onNavigateToSupporter: ((String) -> Unit)? = null,
    onMenuClick: (() -> Unit)? = null,
    onBackClick: (() -> Unit)? = null
) {
    val bikes by viewModel.bikes.collectAsState()
    val shoes by viewModel.shoes.collectAsState()
    var itemToConfigure by remember { mutableStateOf<EquipmentItem?>(null) }
    var itemToDelete by remember { mutableStateOf<EquipmentItem?>(null) }
    var isAddingNew by remember { mutableStateOf(false) }

    LaunchedEffect(itemToConfigure?.id, itemToConfigure?.sportType) {
        viewModel.observeCircumferenceHistory(itemToConfigure?.takeIf { it.isBike }?.id)
        viewModel.observeFootPodCalibrationHistory(itemToConfigure?.takeIf { !it.isBike }?.id)
    }
    DisposableEffect(viewModel) {
        onDispose {
            viewModel.observeCircumferenceHistory(null)
            viewModel.observeFootPodCalibrationHistory(null)
            viewModel.dismissDetailedStats()
        }
    }

    val tabs = listOf(
        stringResource(R.string.equipment_type_bike),
        stringResource(R.string.equipment_type_shoe)
    )
    val pagerState = rememberPagerState(initialPage = initialTab, pageCount = { tabs.size })

    EquipmentTabsBody(
        tabs = tabs,
        pagerState = pagerState,
        bikes = bikes,
        shoes = shoes,
        onConfigClick = { itemToConfigure = it },
        onStatsClick = { viewModel.loadDetailedStats(it) },
        onDeleteClick = { itemToDelete = it },
        onAddClick = { isAddingNew = true },
        onMenuClick = onMenuClick,
        onBackClick = onBackClick
    )

    EquipmentTabsDialogs(
        viewModel = viewModel,
        isBikeTab = pagerState.currentPage == 0,
        isAddingNew = isAddingNew,
        itemToConfigure = itemToConfigure,
        itemToDelete = itemToDelete,
        onDismissAdd = { isAddingNew = false },
        onDismissConfigure = { itemToConfigure = null },
        onDismissDelete = { itemToDelete = null },
        onNavigateToWorkouts = onNavigateToWorkouts,
        onNavigateToSupporter = onNavigateToSupporter
    )
}

@Composable
private fun EquipmentTabsBody(
    tabs: List<String>,
    pagerState: PagerState,
    bikes: List<EquipmentItem>,
    shoes: List<EquipmentItem>,
    onConfigClick: (EquipmentItem) -> Unit,
    onStatsClick: (EquipmentItem) -> Unit,
    onDeleteClick: (EquipmentItem) -> Unit,
    onAddClick: () -> Unit,
    onMenuClick: (() -> Unit)?,
    onBackClick: (() -> Unit)?
) {
    val density = LocalDensity.current
    val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val appBarMaxHeightPx = with(density) {
        (statusBarHeight + LayoutConstants.COMPACT_HEADER_CONTENT_HEIGHT).roundToPx()
    }
    val connection = remember(appBarMaxHeightPx) {
        CollapsingAppBarNestedScrollConnection(appBarMaxHeightPx)
    }

    Surface(modifier = Modifier.fillMaxSize()) {
        Box(Modifier.nestedScroll(connection)) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize()
            ) { page ->
                EquipmentList(
                    items = if (page == 0) bikes else shoes,
                    emptyMessage = stringResource(
                        if (page == 0) R.string.equipment_no_bikes else R.string.equipment_no_shoes
                    ),
                    emptyIconRes = if (page == 0) R.drawable.ic_equipment_bike else R.drawable.ic_equipment_shoe,
                    onConfigClick = onConfigClick,
                    onStatsClick = onStatsClick,
                    onDelete = onDeleteClick,
                    appBarOffsetPx = connection.appBarOffset,
                    headerHeightPx = appBarMaxHeightPx.toFloat()
                )
            }

            EquipmentTabsCollapsingHeader(
                tabs = tabs,
                pagerState = pagerState,
                appBarOffset = connection.appBarOffset,
                onMenuClick = onMenuClick,
                onBackClick = onBackClick
            )

            FloatingActionButton(
                onClick = onAddClick,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
                    .navigationBarsPadding()
            ) {
                Icon(Icons.Default.Add, contentDescription = stringResource(R.string.text_new))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EquipmentTabsCollapsingHeader(
    tabs: List<String>,
    pagerState: PagerState,
    appBarOffset: Int,
    onMenuClick: (() -> Unit)?,
    onBackClick: (() -> Unit)?
) {
    val scope = rememberCoroutineScope()
    Surface(
        modifier = Modifier.offset { IntOffset(0, appBarOffset) },
        color = MaterialTheme.colorScheme.primaryContainer
    ) {
        Column(modifier = Modifier.statusBarsPadding()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(LayoutConstants.HEADER_TITLE_ROW_HEIGHT)
                    .padding(start = 4.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    EquipmentTabsNavIcon(onBackClick = onBackClick, onMenuClick = onMenuClick)
                    Text(
                        text = stringResource(R.string.equipment_management_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 4.dp)
                    )
                }
            }

            PrimaryScrollableTabRow(
                selectedTabIndex = pagerState.currentPage,
                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                divider = {}
            ) {
                tabs.forEachIndexed { index, title ->
                    Tab(
                        selected = pagerState.currentPage == index,
                        onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
                        text = { Text(title) }
                    )
                }
            }
        }
    }
}

@Composable
private fun EquipmentTabsNavIcon(
    onBackClick: (() -> Unit)?,
    onMenuClick: (() -> Unit)?
) {
    if (onBackClick != null) {
        IconButton(onClick = onBackClick) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.back),
                tint = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
    } else if (onMenuClick != null) {
        IconButton(onClick = onMenuClick) {
            Icon(
                imageVector = Icons.Default.Menu,
                contentDescription = stringResource(R.string.navigation_drawer_open),
                tint = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
    }
}

@Composable
private fun EquipmentTabsDialogs(
    viewModel: EquipmentViewModel,
    isBikeTab: Boolean,
    isAddingNew: Boolean,
    itemToConfigure: EquipmentItem?,
    itemToDelete: EquipmentItem?,
    onDismissAdd: () -> Unit,
    onDismissConfigure: () -> Unit,
    onDismissDelete: () -> Unit,
    onNavigateToWorkouts: (StatsData) -> Unit,
    onNavigateToSupporter: ((String) -> Unit)?
) {
    EquipmentTabsAddEditDialogs(
        viewModel = viewModel,
        isBikeTab = isBikeTab,
        isAddingNew = isAddingNew,
        itemToConfigure = itemToConfigure,
        onDismissAdd = onDismissAdd,
        onDismissConfigure = onDismissConfigure
    )
    val garageNudgeEvent by viewModel.garageNudgeEvent.collectAsState()
    garageNudgeEvent?.let { event ->
        GarageUpgradeNudgeDialog(
            event = event,
            onUpgrade = { planId ->
                viewModel.dismissGarageNudge()
                onNavigateToSupporter?.invoke(planId)
            },
            onDismiss = { viewModel.dismissGarageNudge() }
        )
    }
    itemToDelete?.let { item ->
        DeleteConfirmationDialog(
            title = stringResource(R.string.delete),
            message = stringResource(R.string.really_delete_format, item.name),
            onConfirm = { viewModel.deleteEquipment(item) },
            onDismiss = onDismissDelete
        )
    }
    val detailedStatsSheet by viewModel.detailedStatsSheet.collectAsState()
    detailedStatsSheet?.let { (name, data) ->
        RichStatsSheet(
            title = name,
            periodStats = data,
            onDismiss = { viewModel.dismissDetailedStats() },
            onStatsClick = { onNavigateToWorkouts(it) }
        )
    }
}

@Composable
private fun EquipmentTabsAddEditDialogs(
    viewModel: EquipmentViewModel,
    isBikeTab: Boolean,
    isAddingNew: Boolean,
    itemToConfigure: EquipmentItem?,
    onDismissAdd: () -> Unit,
    onDismissConfigure: () -> Unit
) {
    val bikeSensors by viewModel.bikeSensors.collectAsState()
    val shoeSensors by viewModel.shoeSensors.collectAsState()
    val bikeSportTypes by viewModel.bikeSportTypes.collectAsState()
    val runSportTypes by viewModel.runSportTypes.collectAsState()
    val selectedCircumferenceHistory by viewModel.selectedCircumferenceHistory.collectAsState()
    val selectedFootPodCalibrationHistory by viewModel.selectedFootPodCalibrationHistory.collectAsState()

    if (isAddingNew) {
        EditEquipmentDialog(
            item = createBlankEquipmentTemplate(isBikeTab),
            availableSensors = if (isBikeTab) bikeSensors else shoeSensors,
            availableSportTypes = if (isBikeTab) bikeSportTypes else runSportTypes,
            onDismiss = onDismissAdd,
            onConfirm = { addedItem ->
                viewModel.addEquipment(
                    addedItem.name, addedItem.frameType, addedItem.linkedDeviceIds,
                    addedItem.linkedSportTypeIds, addedItem.linkedDeviceWheelPositions
                )
                onDismissAdd()
            }
        )
    }
    itemToConfigure?.let { item ->
        EditEquipmentDialog(
            item = item,
            availableSensors = if (item.isBike) bikeSensors else shoeSensors,
            availableSportTypes = if (item.isBike) bikeSportTypes else runSportTypes,
            historyRecords = if (item.isBike) selectedCircumferenceHistory else emptyList(),
            footPodHistoryRecords = if (!item.isBike) selectedFootPodCalibrationHistory else emptyList(),
            onResetBaseline = { viewModel.resetCircumferenceBaseline(item.id) },
            onDismiss = onDismissConfigure,
            onConfirm = { updated ->
                viewModel.updateEquipment(updated)
                onDismissConfigure()
            }
        )
    }
}

private fun createBlankEquipmentTemplate(isBikeTab: Boolean): EquipmentItem = EquipmentItem(
    id = -1,
    name = "",
    frameType = if (isBikeTab) FRAME_TYPE_ROAD else 0,
    linkedDeviceIds = emptyList(),
    linkedDeviceNames = "",
    linkedSportTypeIds = emptyList(),
    linkedSportTypeNames = "",
    stravaName = null,
    stravaId = null,
    firstUsed = null,
    lastUsed = null,
    statsData = StatsData(
        primaryTitle = "",
        secondaryTitle = "",
        totalWorkouts = 0,
        totalDistanceWithUnits = "0",
        timeWithUnits = "0",
        totalAscentWithUnits = "0"
    ),
    sportType = if (isBikeTab) BSportType.BIKE else BSportType.RUN
)

object EquipmentLayoutConstants {
    val CARD_SPACING = 6.dp
    val CARD_HORIZONTAL_MARGIN = 4.dp
    val CARD_VERTICAL_MARGIN = 0.dp
    val COMPACT_INNER_VERTICAL_PADDING = 8.dp
    val STANDARD_INNER_VERTICAL_PADDING = 12.dp
    val SUBTITLE_SPACING = 4.dp
    const val RETIRED_ALPHA = 0.75f
    val MIN_TOUCH_TARGET_HEIGHT = 48.dp
}

@Composable
fun EquipmentList(
    items: List<EquipmentItem>,
    emptyMessage: String,
    @DrawableRes emptyIconRes: Int,
    onConfigClick: (EquipmentItem) -> Unit,
    onStatsClick: (EquipmentItem) -> Unit,
    onDelete: (EquipmentItem) -> Unit,
    appBarOffsetPx: Int,
    headerHeightPx: Float,
    scrollState: LazyListState = rememberLazyListState()
) {
    val density = LocalDensity.current
    val topPadding = with(density) { (headerHeightPx + appBarOffsetPx).toDp() }

    if (items.isEmpty()) {
        EmptyStatePlaceholder(
            modifier = Modifier.padding(top = topPadding + 16.dp),
            iconRes = emptyIconRes,
            message = emptyMessage
        )
    } else {
        EquipmentListContent(
            items = items,
            topPadding = topPadding,
            onConfigClick = onConfigClick,
            onStatsClick = onStatsClick,
            onDelete = onDelete,
            scrollState = scrollState
        )
    }
}

@Composable
private fun EquipmentListContent(
    items: List<EquipmentItem>,
    topPadding: Dp,
    onConfigClick: (EquipmentItem) -> Unit,
    onStatsClick: (EquipmentItem) -> Unit,
    onDelete: (EquipmentItem) -> Unit,
    scrollState: LazyListState
) {
    val bottomPadding = WindowInsets.systemBars.asPaddingValues().calculateBottomPadding()
    val (activeItems, retiredItems) = remember(items) { items.partition { !it.isRetired } }

    FastScrollableBox(
        state = scrollState,
        modifier = Modifier.fillMaxSize(),
        topPadding = topPadding,
        bottomPadding = bottomPadding
    ) {
        LazyColumn(
            state = scrollState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = topPadding + 16.dp,
                bottom = bottomPadding + 16.dp,
                start = 4.dp,
                end = 4.dp
            ),
            verticalArrangement = Arrangement.spacedBy(EquipmentLayoutConstants.CARD_SPACING)
        ) {
            if (activeItems.isNotEmpty() && retiredItems.isNotEmpty()) {
                item(key = "header_active") {
                    Text(
                        text = stringResource(R.string.equipment_section_active),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 8.dp, top = 8.dp, bottom = 4.dp)
                    )
                }
            }
            items(activeItems, key = { it.id }) { item ->
                EquipmentItemCard(item, onConfigClick, onStatsClick, onDelete = { onDelete(item) })
            }
            if (retiredItems.isNotEmpty()) {
                item(key = "header_retired") {
                    Text(
                        text = stringResource(R.string.equipment_section_retired),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.padding(start = 8.dp, top = 16.dp, bottom = 4.dp)
                    )
                }
                items(retiredItems, key = { it.id }) { item ->
                    EquipmentItemCard(item, onConfigClick, onStatsClick, onDelete = { onDelete(item) })
                }
            }
        }
    }
}
