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
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.ui.components.core.FastScrollableBox
import com.atrainingtracker.trainingtracker.ui.common.DateTimeUtils
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.*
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.safePainterResource
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.components.MappableListItem
import com.atrainingtracker.trainingtracker.ui.components.EmptyStatePlaceholder
import com.atrainingtracker.trainingtracker.ui.components.DeleteConfirmationDialog
import com.atrainingtracker.trainingtracker.ui.settings.supporter.GarageUpgradeNudgeDialog
import com.atrainingtracker.trainingtracker.ui.components.stats.RichStatsSheet
import com.atrainingtracker.trainingtracker.ui.components.stats.StatsData
import com.atrainingtracker.trainingtracker.ui.components.stats.StatsSummaryBlock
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
    val allSensors by viewModel.allRemoteSensors.collectAsState()
    val bikeSensors by viewModel.bikeSensors.collectAsState()
    val shoeSensors by viewModel.shoeSensors.collectAsState()
    val bikeSportTypes by viewModel.bikeSportTypes.collectAsState()
    val runSportTypes by viewModel.runSportTypes.collectAsState()
    val detailedStatsSheet by viewModel.detailedStatsSheet.collectAsState()
    val selectedCircumferenceHistory by viewModel.selectedCircumferenceHistory.collectAsState()
    val selectedFootPodCalibrationHistory by viewModel.selectedFootPodCalibrationHistory.collectAsState()

    // State to track which item is being edited or having stats viewed
    var itemToConfigure by remember { mutableStateOf<EquipmentItem?>(null) }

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
    var itemToDelete by remember { mutableStateOf<EquipmentItem?>(null) }

    // State for creating new equipment
    var isAddingNew by remember { mutableStateOf(false) }

    val tabs = listOf(
        stringResource(R.string.equipment_type_bike),
        stringResource(R.string.equipment_type_shoe)
    )
    val pagerState = rememberPagerState(
        initialPage = initialTab,
        pageCount = { tabs.size }
    )
    val scope = rememberCoroutineScope()

    // --- Header Animation Logic (Matches SegmentsTabsScreen) ---
    val density = LocalDensity.current
    val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val appBarMaxHeightPx = with(density) { (statusBarHeight + LayoutConstants.COMPACT_HEADER_CONTENT_HEIGHT).roundToPx() }
    
    val connection = remember(appBarMaxHeightPx) {
        CollapsingAppBarNestedScrollConnection(appBarMaxHeightPx)
    }

    Surface(modifier = Modifier.fillMaxSize()) {
        Box(Modifier.nestedScroll(connection)) {

            // 1. THE CONTENT (Pager)
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize()
            ) { page ->
                when (page) {
                    0 -> {
                        EquipmentList(
                            items = bikes,
                            emptyMessage = stringResource(R.string.equipment_no_bikes),
                            emptyIconRes = R.drawable.ic_equipment_bike,
                            onConfigClick = { itemToConfigure = it },
                            onStatsClick = { item -> viewModel.loadDetailedStats(item) },
                            onDelete = { itemToDelete = it },
                            appBarOffsetPx = connection.appBarOffset,
                            headerHeightPx = appBarMaxHeightPx.toFloat()
                        )
                    }
                    1 -> {
                        EquipmentList(
                            items = shoes,
                            emptyMessage = stringResource(R.string.equipment_no_shoes),
                            emptyIconRes = R.drawable.ic_equipment_shoe,
                            onConfigClick = { itemToConfigure = it },
                            onStatsClick = { item -> viewModel.loadDetailedStats(item) },
                            onDelete = { itemToDelete = it },
                            appBarOffsetPx = connection.appBarOffset,
                            headerHeightPx = appBarMaxHeightPx.toFloat()
                        )
                    }
                }
            }

            // 2. THE COLLAPSING HEADER (Matches Segments Style)
            Surface(
                modifier = Modifier.offset { IntOffset(0, connection.appBarOffset) },
                color = MaterialTheme.colorScheme.primaryContainer,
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

            // 3. THE FLOATING ACTION BUTTON
            // Rendered on both Bikes (0) and Shoes (1) tabs
            FloatingActionButton(
                onClick = { isAddingNew = true },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
                    .navigationBarsPadding() // Ensure it stays above nav bar
            ) {
                Icon(Icons.Default.Add, contentDescription = stringResource(R.string.text_new))
            }
        }
    }

    // --- Dialog/Sheet Triggers ---

    // ADD NEW EQUIPMENT
    if (isAddingNew) {
        val isBikeTab = pagerState.currentPage == 0
        val availableSensors = if (isBikeTab) bikeSensors else shoeSensors
        val availableSportTypes = if (isBikeTab) bikeSportTypes else runSportTypes

        // Create a blank template
        val newItem = EquipmentItem(
            id = -1, // Database will generate real ID
            name = "",
            frameType = if (isBikeTab) 3 else 0, // Default to Road (3) for bikes, 0 for shoes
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

        EditEquipmentDialog(
            item = newItem,
            availableSensors = availableSensors,
            availableSportTypes = availableSportTypes,
            onDismiss = { isAddingNew = false },
            onConfirm = { addedItem ->
                // Call add instead of update
                viewModel.addEquipment(
                    addedItem.name,
                    addedItem.frameType,
                    addedItem.linkedDeviceIds,
                    addedItem.linkedSportTypeIds,
                    addedItem.linkedDeviceWheelPositions
                )
                isAddingNew = false
            }
        )
    }

    // N+1 Garage Upgrade Nudge Dialog (REQ-SET-088.5)
    val garageNudgeEvent by viewModel.garageNudgeEvent.collectAsState()
    garageNudgeEvent?.let { event ->
        GarageUpgradeNudgeDialog(
            event = event,
            onUpgrade = { planId ->
                viewModel.dismissGarageNudge()
                onNavigateToSupporter?.invoke(planId)
            },
            onDismiss = {
                viewModel.dismissGarageNudge()
            }
        )
    }

    // Show Configuration Dialog if an item is selected
    itemToConfigure?.let { item ->
        // Determine which sensor list to use
        val availableSensors = if (item.isBike) bikeSensors else shoeSensors
        val availableSportTypes = if (item.isBike) bikeSportTypes else runSportTypes
        val historyRecords = if (item.isBike) selectedCircumferenceHistory else emptyList()
        val footPodHistoryRecords = if (!item.isBike) selectedFootPodCalibrationHistory else emptyList()

        EditEquipmentDialog(
            item = item,
            availableSensors = availableSensors,
            availableSportTypes = availableSportTypes,
            historyRecords = historyRecords,
            footPodHistoryRecords = footPodHistoryRecords,
            onResetBaseline = { viewModel.resetCircumferenceBaseline(item.id) },
            onDismiss = { itemToConfigure = null },
            onConfirm = { updated ->
                viewModel.updateEquipment(updated)
                itemToConfigure = null
            }
        )
    }

    // Delete Confirmation Dialog
    itemToDelete?.let { item ->
        DeleteConfirmationDialog(
            title = stringResource(R.string.delete),
            message = stringResource(R.string.really_delete_format, item.name),
            onConfirm = { viewModel.deleteEquipment(item) },
            onDismiss = { itemToDelete = null }
        )
    }

    // Show Stats Sheet
    detailedStatsSheet?.let { (name, data) ->
        RichStatsSheet(
            title = name,
            periodStats = data,
            onDismiss = { viewModel.dismissDetailedStats() },
            onStatsClick = { onNavigateToWorkouts(it) }
        )
    }
}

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
    topPadding: androidx.compose.ui.unit.Dp,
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

private const val FRAME_TYPE_MTB = 1
private const val FRAME_TYPE_CROSS = 2
private const val FRAME_TYPE_ROAD = 3
private const val FRAME_TYPE_TT = 4

@Composable
private fun resolveFrameDescription(frameType: Int): String = when (frameType) {
    FRAME_TYPE_MTB -> stringResource(R.string.equipment_bike_type_mtb)
    FRAME_TYPE_CROSS -> stringResource(R.string.equipment_bike_type_cross)
    FRAME_TYPE_ROAD -> stringResource(R.string.equipment_bike_type_road)
    FRAME_TYPE_TT -> stringResource(R.string.equipment_bike_type_tt)
    else -> ""
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EquipmentItemCard(
    item: EquipmentItem,
    onConfigClick: (EquipmentItem) -> Unit,
    onStatsClick: (EquipmentItem) -> Unit,
    onDelete: () -> Unit
) {
    var showMenu by remember { mutableStateOf(false) }
    val frameDesc = resolveFrameDescription(item.frameType)
    val isStravaIdentical = !item.stravaName.isNullOrBlank() && item.stravaName.trim().equals(item.name.trim(), ignoreCase = true)
    val isCompact = item.statsData.totalWorkouts == 0
    val cardAlpha = if (item.isRetired) EquipmentLayoutConstants.RETIRED_ALPHA else 1.0f

    Box {
        MappableListItem(
            modifier = Modifier
                .padding(
                    horizontal = EquipmentLayoutConstants.CARD_HORIZONTAL_MARGIN,
                    vertical = EquipmentLayoutConstants.CARD_VERTICAL_MARGIN
                )
                .defaultMinSize(minHeight = EquipmentLayoutConstants.MIN_TOUCH_TARGET_HEIGHT),
            alpha = cardAlpha,
            onClick = { onConfigClick(item) },
            onLongClick = { showMenu = true }
        ) {
            EquipmentItemConfigZone(
                item = item,
                frameDesc = frameDesc,
                isStravaIdentical = isStravaIdentical,
                isCompact = isCompact
            )
            if (item.statsData.totalWorkouts > 0) {
                EquipmentItemStatsZone(item = item, onStatsClick = onStatsClick)
            }
        }
        EquipmentItemContextMenu(
            expanded = showMenu,
            onDismiss = { showMenu = false },
            onDelete = onDelete,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 12.dp, top = 8.dp)
        )
    }
}

@Composable
private fun EquipmentItemConfigZone(
    item: EquipmentItem,
    frameDesc: String,
    isStravaIdentical: Boolean,
    isCompact: Boolean
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = 12.dp,
                vertical = if (isCompact) EquipmentLayoutConstants.COMPACT_INNER_VERTICAL_PADDING else EquipmentLayoutConstants.STANDARD_INNER_VERTICAL_PADDING
            )
    ) {
        EquipmentItemHeaderRow(
            item = item,
            frameDesc = frameDesc,
            isStravaIdentical = isStravaIdentical,
            isCompact = isCompact
        )
        if (!item.stravaName.isNullOrBlank() && !isStravaIdentical) {
            Spacer(modifier = Modifier.height(EquipmentLayoutConstants.SUBTITLE_SPACING))
            Row(verticalAlignment = Alignment.CenterVertically) {
                StravaOriginalLogo()
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = item.stravaName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (item.linkedSportTypeNames.isNotBlank()) {
            Spacer(modifier = Modifier.height(EquipmentLayoutConstants.SUBTITLE_SPACING))
            Text(
                text = "${stringResource(R.string.equipment_sport_types)} ${item.linkedSportTypeNames}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (item.linkedDeviceNames.isNotBlank()) {
            Spacer(modifier = Modifier.height(EquipmentLayoutConstants.SUBTITLE_SPACING))
            Text(
                text = "${stringResource(R.string.SensorTypes)} ${item.linkedDeviceNames}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun EquipmentItemHeaderRow(
    item: EquipmentItem,
    frameDesc: String,
    isStravaIdentical: Boolean,
    isCompact: Boolean
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = item.name,
                style = if (isCompact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (isStravaIdentical) {
                Spacer(modifier = Modifier.width(8.dp))
                StravaOriginalLogo(modifier = Modifier.height(14.dp))
            }
            if (item.isRetired) {
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.8f)
                ) {
                    Text(
                        text = stringResource(R.string.equipment_retired),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }
        if (frameDesc.isNotEmpty()) {
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = frameDesc,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun EquipmentItemStatsZone(
    item: EquipmentItem,
    onStatsClick: (EquipmentItem) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onStatsClick(item) }
            .padding(horizontal = 12.dp)
    ) {
        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(modifier = Modifier.height(12.dp))
        if (!item.firstUsed.isNullOrBlank() || !item.lastUsed.isNullOrBlank()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                item.firstUsed?.let {
                    UsageItem(label = stringResource(R.string.stats_first_use), date = it)
                }
                item.lastUsed?.let {
                    UsageItem(label = stringResource(R.string.stats_last_use), date = it, alignEnd = true)
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
        StatsSummaryBlock(stats = item.statsData, onStatsClick = { onStatsClick(item) })
    }
    Spacer(modifier = Modifier.height(16.dp))
}

@Composable
private fun EquipmentItemContextMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        DropdownMenu(
            containerColor = MaterialTheme.colorScheme.surface,
            expanded = expanded,
            onDismissRequest = onDismiss
        ) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.delete)) },
                onClick = {
                    onDismiss()
                    onDelete()
                },
                leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) }
            )
        }
    }
}


@Composable
fun UsageItem(label: String, date: String, alignEnd: Boolean = false) {
    Column(horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start) {
        // Value on Top (Localized date formatting - REQ-UI-492.2)
        Text(
            text = DateTimeUtils.formatIsoDate(date),
            style = MaterialTheme.typography.bodyMedium, // Match importance of stats
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        // Label Below
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline
        )
    }
}

@Composable
fun StravaOriginalLogo(modifier: Modifier = Modifier.height(14.dp)) {
    Image(
        painter = safePainterResource(id = R.drawable.logo_square_strava),
        contentDescription = "Strava",
        modifier = modifier,
        contentScale = ContentScale.Fit
    )
}

// Helper to create mock stats for previews
private fun mockStats(
    title: String,
    dist: String,
    workouts: Int,
    timeWithUnits: String,
    ascent: String
) = StatsData(
    primaryTitle = "Foo",
    secondaryTitle = title,
    totalWorkouts = workouts,
    totalDistanceWithUnits = dist,
    timeWithUnits = timeWithUnits,
    totalAscentWithUnits = ascent
)

@Preview(showBackground = true, name = "Equipment Card - Linked Strava")
@Composable
private fun PreviewEquipmentCardLinked() {
    ATrainingTrackerTheme {
        Box(modifier = Modifier.padding(16.dp)) {
            EquipmentItemCard(
                item = EquipmentItem(
                    id = 1,
                    name = "Specialized Epic MTB",
                    linkedDeviceIds = listOf(1, 2),
                    linkedDeviceNames = "Garmin HRM, Wahoo Speed",
                    linkedSportTypeIds = listOf(1, 2),
                    linkedSportTypeNames = "Ride",
                    frameType = 1, // MTB
                    stravaName = "My Epic",
                    stravaId = "b12345",
                    firstUsed = "2024-10-11",
                    lastUsed = "2024-10-12",
                    statsData = mockStats(
                        title = "All Time Stats",
                        dist = "1250 km",
                        workouts = 42,
                        timeWithUnits = "42:34:00",
                        ascent = "15400 m"
                    )
                ),
                onConfigClick = { },
                onStatsClick = { },
                onDelete = { }
            )
        }
    }
}

@Preview(showBackground = true, name = "Equipment Card - Simple Shoe")
@Composable
private fun PreviewEquipmentCardSimple() {
    ATrainingTrackerTheme {
        Box(modifier = Modifier.padding(16.dp)) {
            EquipmentItemCard(
                item = EquipmentItem(
                    id = 2,
                    name = "Asics Gel-Nimbus",
                    linkedDeviceIds = listOf(1, 2),
                    linkedDeviceNames = "",
                    linkedSportTypeIds = listOf(1, 2),
                    linkedSportTypeNames = "",
                    frameType = 0,
                    stravaName = null,
                    stravaId = null,
                    firstUsed = "2024-10-11",
                    lastUsed = "2024-10-12",
                    statsData = mockStats(
                        title = "All Time Stats",
                        dist = "450 km",
                        workouts = 38,
                        timeWithUnits = "12:34:00",
                        ascent = "1200 m"
                    )
                ),
                onConfigClick = { },
                onStatsClick = { },
                onDelete = { }
            )
        }
    }
}

@Preview(showBackground = true, name = "Equipment Card - Empty")
@Composable
private fun PreviewEquipmentCardEmpty() {
    ATrainingTrackerTheme {
        Box(modifier = Modifier.padding(16.dp)) {
            EquipmentItemCard(
                item = EquipmentItem(
                    id = 3,
                    name = "New Road Bike",
                    linkedDeviceIds = listOf(3),
                    linkedDeviceNames = "Cycplus Speed",
                    linkedSportTypeIds = listOf(1, 2),
                    linkedSportTypeNames = "Ride",
                    frameType = 3, // Road
                    stravaName = null,
                    stravaId = null,
                    firstUsed = null,
                    lastUsed = null,
                    statsData = mockStats(
                        title = "All Time Stats",
                        dist = "0 km",
                        workouts = 0,
                        timeWithUnits = "00:00:00",
                        ascent = "0 m"
                    )
                ),
                onConfigClick = { },
                onStatsClick = { },
                onDelete = { }
            )
        }
    }
}

@Preview(showBackground = true, name = "Equipment Card - Retired Bike")
@Composable
private fun PreviewEquipmentCardRetired() {
    ATrainingTrackerTheme {
        Box(modifier = Modifier.padding(16.dp)) {
            EquipmentItemCard(
                item = EquipmentItem(
                    id = 4,
                    name = "Old Mountain Bike",
                    linkedDeviceIds = emptyList(),
                    linkedDeviceNames = "",
                    linkedSportTypeIds = listOf(1),
                    linkedSportTypeNames = "Mountain Bike",
                    frameType = 1,
                    stravaName = null,
                    stravaId = null,
                    firstUsed = "2020-05-01",
                    lastUsed = "2023-09-15",
                    statsData = mockStats(
                        title = "All Time Stats",
                        dist = "2500 km",
                        workouts = 120,
                        timeWithUnits = "98:00:00",
                        ascent = "15000 m"
                    ),
                    isRetired = true
                ),
                onConfigClick = { },
                onStatsClick = { },
                onDelete = { }
            )
        }
    }
}