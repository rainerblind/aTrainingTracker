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

package com.atrainingtracker.trainingtracker.ui.athleteprofile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.testTag
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.AthleteMetricEntry
import com.atrainingtracker.trainingtracker.database.AthleteMetricType
import com.atrainingtracker.trainingtracker.database.MmpTimeWindow
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.HrvReadinessTrendCard
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.HrvTrendMetricMode
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.HrvTrendSeries
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.ui.components.DeleteConfirmationDialog
import com.atrainingtracker.trainingtracker.ui.dialogs.PowerHrDynamicsInfoDialog
import com.atrainingtracker.trainingtracker.ui.navigation.NavRoutes
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.LayoutConstants
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Maps a [PlotMetricType] to its authoritative Zones settings tab index (`0` = HR Run,
 * `1` = HR Bike, `2` = Power Bike) (`REQ-SET-136.4`, `TST-SET-136.4`).
 */
fun resolveZonesTabForPlotMetric(metric: PlotMetricType): Int = when (metric) {
    PlotMetricType.FTP,
    PlotMetricType.CP,
    PlotMetricType.W_PRIME,
    PlotMetricType.POWER_TO_WEIGHT -> 2
    PlotMetricType.HR_MAX_BIKE,
    PlotMetricType.LTHR_BIKE -> 1
    PlotMetricType.WEIGHT,
    PlotMetricType.HR_REST,
    PlotMetricType.HR_MAX_RUN,
    PlotMetricType.LTHR_RUN -> 0
}

/**
 * Maps a semantic route tab key (e.g., [NavRoutes.ATHLETE_PROFILE_TAB_HRV]) to its corresponding
 * Fitness & Physiology tab string resource ID (`REQ-HRV-058.2`, `ATT-10430`).
 */
internal fun resolveFitnessHubTabResId(tabKey: String?): Int? =
    when (tabKey?.trim()?.lowercase(Locale.ROOT)) {
        NavRoutes.ATHLETE_PROFILE_TAB_HRV -> R.string.fitness_tab_hrv
        else -> null
    }

/**
 * Resolves the pager tab index for [initialTabKey] semantically against [tabTitleResIds],
 * falling back to [fallbackIndex] coerced into valid bounds when [initialTabKey] is null or unknown.
 */
internal fun resolveFitnessHubTabIndex(
    tabTitleResIds: List<Int>,
    initialTabKey: String?,
    fallbackIndex: Int = 0
): Int {
    if (tabTitleResIds.isEmpty()) return 0
    val targetResId = resolveFitnessHubTabResId(initialTabKey)
    val semanticIndex = targetResId?.let { tabTitleResIds.indexOf(it) } ?: -1
    return if (semanticIndex >= 0) {
        semanticIndex
    } else {
        fallbackIndex.coerceIn(0, tabTitleResIds.lastIndex)
    }
}

/**
 * Semantic tab navigation request provided to [AthleteProfileContent] (`REQ-HRV-058.2`, `ATT-10430`).
 */
internal data class AthleteProfileTabRequest(
    val tabKey: String? = null,
    val requestId: Long = 0L
)

internal val LocalAthleteProfileTabRequest = androidx.compose.runtime.compositionLocalOf {
    AthleteProfileTabRequest()
}

/**
 * Ambient state/callbacks for [PerformanceManagementChartCard] provided by [AthleteProfileScreen]
 * without altering [AthleteProfileContent]'s signature (`REQ-UI-2814.2`, `ATT-10905`).
 */
internal data class PmcChartCallbacks(
    val showChronic28dOverlay: Boolean? = null,
    val onToggleChronic28dOverlay: ((Boolean) -> Unit)? = null
)

internal val LocalPmcChartCallbacks = androidx.compose.runtime.compositionLocalOf {
    PmcChartCallbacks()
}

/**
 * Stateful entry composable for the unified **Fitness & Physiology** hub (`REQ-UI-513.4`).
 */
@Composable
fun AthleteProfileScreen(
    viewModel: AthleteProfileViewModel,
    initialTab: Int = 0,
    initialTabKey: String? = null,
    tabNavigationRequestId: Long = 0L,
    onOpenDrawer: (() -> Unit)? = null,
    onNavigateToMorningHrv: (() -> Unit)? = null,
    onNavigateToMorningWellness: (() -> Unit)? = onNavigateToMorningHrv,
    onNavigateToZones: ((Int) -> Unit)? = null,
    onNavigateToWorkoutDetail: ((Long) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsState()

    androidx.compose.runtime.CompositionLocalProvider(
        LocalWellnessTabCallbacks provides WellnessTabCallbacks(
            onSelectTimeRange = viewModel::selectWellnessTimeRange,
            onNavigateToMorningWellness = onNavigateToMorningWellness
        ),
        LocalHrvHistoryCallbacks provides HrvHistoryCallbacks(
            onUpdateHrvReadingWellness = viewModel::updateHrvEntryWellness,
            onToggleHrvRestingHr = viewModel::toggleHrvRestingHr
        ),
        LocalAthleteProfileTabRequest provides AthleteProfileTabRequest(
            tabKey = initialTabKey,
            requestId = tabNavigationRequestId
        ),
        LocalPmcChartCallbacks provides PmcChartCallbacks(
            showChronic28dOverlay = uiState.showChronic28dOverlay,
            onToggleChronic28dOverlay = viewModel::setPmcChronic28dOverlayEnabled
        )
    ) {
        AthleteProfileContent(
            uiState = uiState,
            onSelectPlotMetric = viewModel::selectPlotMetric,
            onSelectTimeRange = viewModel::selectTimeRange,
            onSelectPmcTimeRange = viewModel::selectTimeRange,
            onSelectCardioMetric = viewModel::selectCardioTrendMetric,
            onSelectCardioTimeRange = viewModel::selectTimeRange,
            onSelectMmpTimeWindow = viewModel::selectMmpTimeWindow,
            onToggleMmpDensityHeatmap = viewModel::setMmpDensityHeatmapEnabled,
            onSelectHistoryFilter = viewModel::selectHistoryFilter,
            onAddEntry = viewModel::addEntry,
            onUpdateEntry = viewModel::updateEntry,
            onDeleteEntry = viewModel::deleteEntry,
            onSelectHrvPosture = viewModel::selectHrvPosture,
            onSelectHrvMetricMode = viewModel::selectHrvMetricMode,
            onToggleHrvTrainingLoad = viewModel::toggleHrvTrainingLoad,
            onDeleteHrvReading = viewModel::deleteHrvReading,
            onOpenDrawer = onOpenDrawer,
            onNavigateToMorningHrv = onNavigateToMorningHrv,
            onNavigateToZones = onNavigateToZones,
            onNavigateToWorkoutDetail = onNavigateToWorkoutDetail,
            initialTab = initialTab,
            modifier = modifier
        )
    }
}

/**
 * Stateless UI content for the unified **Fitness & Physiology** hub (`REQ-UI-513.4`, `REQ-SET-138.2`, Rule 23, Rule 38, Rule 41).
 *
 * Hosts tabs in a [PrimaryScrollableTabRow] + [HorizontalPager] ordered by daily-workflow priority:
 * - Conditional (Page 0 when enabled): Fitness & Fatigue / PMC (`R.string.fitness_tab_pmc`)
 * - Always (Page 0 when PMC disabled): HRV & Readiness (`R.string.fitness_tab_hrv`)
 * - Always: Wellness (`R.string.fitness_tab_wellness`)
 * - Always: Body & Thresholds (`R.string.fitness_tab_body`)
 * - Conditional: Power Curve (MMP) (`R.string.fitness_tab_mmp`, strictly when `hasMmpBenchmarks == true`)
 * - Conditional: Cardio-Power (`R.string.fitness_tab_cardio_power`)
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun AthleteProfileContent(
    uiState: AthleteProfileUiState,
    onSelectPlotMetric: (PlotMetricType) -> Unit,
    onSelectTimeRange: (MetricsTimeRange) -> Unit,
    onSelectPmcTimeRange: (MetricsTimeRange) -> Unit = onSelectTimeRange,
    onSelectCardioMetric: (CardioTrendMetric) -> Unit = {},
    onSelectCardioTimeRange: (MetricsTimeRange) -> Unit = onSelectTimeRange,
    onSelectMmpTimeWindow: (MmpTimeWindow) -> Unit = {},
    onToggleMmpDensityHeatmap: (Boolean) -> Unit = {},
    onSelectHistoryFilter: (AthleteMetricType?) -> Unit,
    onAddEntry: (AthleteMetricType, Double, Long) -> Unit,
    onUpdateEntry: (Long, AthleteMetricType, Double, Long) -> Unit,
    onDeleteEntry: (Long, AthleteMetricType) -> Unit,
    onSelectHrvPosture: (HrvPosture) -> Unit = {},
    onSelectHrvMetricMode: (HrvTrendMetricMode) -> Unit = {},
    onToggleHrvTrainingLoad: (Boolean) -> Unit = {},
    onDeleteHrvReading: (Long) -> Unit = {},
    onOpenDrawer: (() -> Unit)? = null,
    onNavigateToMorningHrv: (() -> Unit)? = null,
    onNavigateToZones: ((Int) -> Unit)? = null,
    onNavigateToWorkoutDetail: ((Long) -> Unit)? = null,
    initialTab: Int = 0,
    modifier: Modifier = Modifier
) {
    var showAddDialogForMetric by remember { mutableStateOf<AthleteMetricType?>(null) }
    var editingEntry by remember { mutableStateOf<AthleteMetricEntry?>(null) }
    var deletingEntry by remember { mutableStateOf<AthleteMetricEntry?>(null) }
    var editingHrvEntry by remember { mutableStateOf<HrvReadinessEntry?>(null) }
    var deletingHrvEntry by remember { mutableStateOf<HrvReadinessEntry?>(null) }
    var showCardioInfoDialog by remember { mutableStateOf(false) }
    val navBarBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val tabTitleResIds = remember(
        uiState.enablePmcModel,
        uiState.enableCardioPowerDynamics,
        uiState.hasMmpBenchmarks
    ) {
        resolveFitnessHubTabs(
            enablePmcModel = uiState.enablePmcModel,
            enableCardioPowerDynamics = uiState.enableCardioPowerDynamics,
            hasMmpBenchmarks = uiState.hasMmpBenchmarks
        )
    }
    val tabRequest = LocalAthleteProfileTabRequest.current
    val tabRequestKey = remember(tabRequest) {
        val normalizedKey = tabRequest.tabKey?.trim()?.lowercase(Locale.ROOT)
        resolveFitnessHubTabResId(normalizedKey)?.let { "$normalizedKey|${tabRequest.requestId}" }
    }
    val resolvedInitialPage = remember(tabTitleResIds, tabRequest.tabKey, initialTab) {
        resolveFitnessHubTabIndex(
            tabTitleResIds = tabTitleResIds,
            initialTabKey = tabRequest.tabKey,
            fallbackIndex = initialTab
        )
    }
    val pagerState = rememberPagerState(
        initialPage = resolvedInitialPage,
        pageCount = { tabTitleResIds.size }
    )
    var lastHandledTabRequestKey by rememberSaveable { mutableStateOf<String?>(null) }
    var previousTabIds by remember { mutableStateOf(tabTitleResIds) }
    var activeTabResId by remember {
        mutableStateOf(tabTitleResIds.getOrNull(pagerState.currentPage))
    }
    var hasHydratedInitialTabs by remember { mutableStateOf(uiState.hasLoadedTuningConfig) }
    LaunchedEffect(tabRequestKey) {
        val requestKey = tabRequestKey ?: return@LaunchedEffect
        val targetResId = resolveFitnessHubTabResId(tabRequest.tabKey) ?: return@LaunchedEffect
        if (lastHandledTabRequestKey == requestKey) return@LaunchedEffect
        val targetIndex = tabTitleResIds.indexOf(targetResId)
        if (targetIndex >= 0) {
            lastHandledTabRequestKey = requestKey
            previousTabIds = tabTitleResIds
            if (pagerState.currentPage != targetIndex) {
                pagerState.scrollToPage(targetIndex)
            }
            activeTabResId = targetResId
        }
    }
    LaunchedEffect(pagerState.currentPage) {
        if (tabTitleResIds == previousTabIds) {
            activeTabResId = tabTitleResIds.getOrNull(pagerState.currentPage)
        }
    }
    LaunchedEffect(uiState.hasLoadedTuningConfig) {
        if (!hasHydratedInitialTabs && uiState.hasLoadedTuningConfig) {
            hasHydratedInitialTabs = true
            previousTabIds = tabTitleResIds
            val targetPage = resolveFitnessHubTabIndex(
                tabTitleResIds = tabTitleResIds,
                initialTabKey = tabRequest.tabKey,
                fallbackIndex = initialTab
            )
            if (pagerState.currentPage != targetPage) {
                pagerState.scrollToPage(targetPage)
            }
            activeTabResId = tabTitleResIds.getOrNull(targetPage)
        }
    }
    LaunchedEffect(tabTitleResIds) {
        val requestKey = tabRequestKey
        val pendingTargetResId = if (requestKey != null && lastHandledTabRequestKey != requestKey) {
            resolveFitnessHubTabResId(tabRequest.tabKey)
        } else {
            null
        }
        val pendingTargetIndex = pendingTargetResId?.let { tabTitleResIds.indexOf(it) } ?: -1
        if (pendingTargetIndex >= 0) {
            lastHandledTabRequestKey = requestKey
            previousTabIds = tabTitleResIds
            if (pagerState.currentPage != pendingTargetIndex) {
                pagerState.scrollToPage(pendingTargetIndex)
            }
            activeTabResId = pendingTargetResId
            return@LaunchedEffect
        }
        if (tabTitleResIds != previousTabIds) {
            previousTabIds = tabTitleResIds
            if (!hasHydratedInitialTabs) {
                val targetPage = resolveFitnessHubTabIndex(
                    tabTitleResIds = tabTitleResIds,
                    initialTabKey = tabRequest.tabKey,
                    fallbackIndex = initialTab
                )
                if (pagerState.currentPage != targetPage) {
                    pagerState.scrollToPage(targetPage)
                }
                activeTabResId = tabTitleResIds.getOrNull(targetPage)
            } else {
                val preservedIndex = activeTabResId?.let { tabTitleResIds.indexOf(it) } ?: -1
                when {
                    preservedIndex >= 0 && preservedIndex != pagerState.currentPage -> {
                        pagerState.scrollToPage(preservedIndex)
                    }
                    pagerState.currentPage > tabTitleResIds.lastIndex && tabTitleResIds.isNotEmpty() -> {
                        pagerState.scrollToPage(tabTitleResIds.lastIndex)
                    }
                }
                activeTabResId = tabTitleResIds.getOrNull(pagerState.currentPage)
            }
        }
    }
    val scope = rememberCoroutineScope()
    val bodyTabIndex = tabTitleResIds.indexOf(R.string.fitness_tab_body)

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 1. Standard App Header + Tab Row (Rule 23, REQ-UI-513.4)
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.statusBarsPadding()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(LayoutConstants.HEADER_TITLE_ROW_HEIGHT)
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            if (onOpenDrawer != null) {
                                IconButton(onClick = onOpenDrawer) {
                                    Icon(
                                        imageVector = Icons.Default.Menu,
                                        contentDescription = stringResource(R.string.navigation_drawer_open),
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                            Text(
                                text = stringResource(R.string.athlete_profile_title),
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (pagerState.currentPage == bodyTabIndex) {
                            IconButton(
                                onClick = {
                                    // Option 1 separation (REQ-SET-136.4): Body Weight stays directly editable here;
                                    // physiological threshold creation lives authoritatively in Zones.
                                    showAddDialogForMetric = AthleteMetricType.WEIGHT_KG
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = stringResource(R.string.athlete_profile_add_entry),
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }

                    PrimaryScrollableTabRow(
                        selectedTabIndex = pagerState.currentPage.coerceIn(0, (tabTitleResIds.size - 1).coerceAtLeast(0)),
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        divider = {}
                    ) {
                        tabTitleResIds.forEachIndexed { index, titleResId ->
                            val tabModifier = when (titleResId) {
                                R.string.fitness_tab_mmp -> Modifier.testTag("fitness_hub_tab_mmp")
                                R.string.fitness_tab_cardio_power -> Modifier.testTag("fitness_hub_tab_cardio_power")
                                R.string.fitness_tab_body -> Modifier.testTag("fitness_hub_tab_body")
                                R.string.fitness_tab_pmc -> Modifier.testTag("fitness_hub_tab_pmc")
                                R.string.fitness_tab_hrv -> Modifier.testTag("fitness_hub_tab_hrv")
                                R.string.fitness_tab_wellness -> Modifier.testTag("fitness_hub_tab_wellness")
                                else -> Modifier
                            }
                            Tab(
                                selected = pagerState.currentPage == index,
                                onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
                                modifier = tabModifier,
                                text = {
                                    Text(
                                        text = stringResource(titleResId),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            )
                        }
                    }
                }
            }

            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                beyondViewportPageCount = 1,
                key = { page -> tabTitleResIds.getOrNull(page) ?: page }
            ) { page ->
                when (tabTitleResIds.getOrNull(page)) {
                    R.string.fitness_tab_pmc -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                top = 16.dp,
                                end = 16.dp,
                                bottom = 16.dp + navBarBottomPadding
                            ),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            item {
                                PerformanceManagementChartCard(
                                    pmcSummary = uiState.pmcSummary,
                                    pmcPlotPoints = uiState.pmcPlotPoints,
                                    selectedPmcTimeRange = uiState.selectedPmcTimeRange,
                                    onSelectPmcTimeRange = onSelectPmcTimeRange
                                )
                            }
                        }
                    }
                    R.string.fitness_tab_hrv -> {
                        val sortedHrvHistory = remember(uiState.hrvReadinessEntries) {
                            sortHrvHistoryNewestFirst(uiState.hrvReadinessEntries)
                        }
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                top = 16.dp,
                                end = 16.dp,
                                bottom = 16.dp + navBarBottomPadding
                            ),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            // 1. Primary "Measure Morning HRV" CTA button
                            item {
                                Button(
                                    onClick = { onNavigateToMorningHrv?.invoke() },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Favorite,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.hrv_measure_morning_cta),
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                            }

                            // 2. Trend Card or Empty Onboarding Card
                            if (!uiState.hasHrvReadings) {
                                item {
                                    Card(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp),
                                        colors = CardDefaults.cardColors(
                                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                        )
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(24.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text(
                                                text = stringResource(R.string.hrv_empty_onboarding_title),
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                textAlign = TextAlign.Center
                                            )
                                            Text(
                                                text = stringResource(R.string.hrv_empty_onboarding_desc),
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                textAlign = TextAlign.Center
                                            )
                                        }
                                    }
                                }
                            } else {
                                item {
                                    val hrvCallbacks = LocalHrvHistoryCallbacks.current
                                    HrvReadinessTrendCard(
                                        series = uiState.hrvTrendSeries,
                                        selectedPosture = uiState.selectedHrvPosture,
                                        onSelectPosture = onSelectHrvPosture,
                                        metricMode = uiState.selectedHrvMetricMode,
                                        onSelectMetricMode = onSelectHrvMetricMode,
                                        showTrainingLoad = uiState.showHrvTrainingLoad,
                                        onToggleTrainingLoad = onToggleHrvTrainingLoad,
                                        showRestingHr = uiState.showHrvRestingHr,
                                        onToggleRestingHr = hrvCallbacks.onToggleHrvRestingHr
                                    )
                                }

                                // 3. Chronological History Log (newest-first, REQ-HRV-040 / REQ-HRV-041)
                                item {
                                    Text(
                                        text = stringResource(R.string.hrv_history_title),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }

                                items(
                                    items = sortedHrvHistory,
                                    key = { it.id }
                                ) { entry ->
                                    HrvHistoryEntryRow(
                                        entry = entry,
                                        onClick = { editingHrvEntry = entry },
                                        onDeleteClick = { deletingHrvEntry = entry }
                                    )
                                }
                            }
                        }
                    }
                    R.string.fitness_tab_wellness -> {
                        val wellnessCallbacks = LocalWellnessTabCallbacks.current
                        MorningWellnessTabContent(
                            series = uiState.wellnessTrendSeries,
                            hasAnyWellnessEntries = uiState.hasAnyWellnessEntries,
                            selectedTimeRange = uiState.selectedWellnessTimeRange,
                            onSelectTimeRange = wellnessCallbacks.onSelectTimeRange,
                            onNavigateToMorningWellness =
                                wellnessCallbacks.onNavigateToMorningWellness ?: onNavigateToMorningHrv,
                            navBarBottomPadding = navBarBottomPadding
                        )
                    }
                    R.string.fitness_tab_body -> {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("body_thresholds_list"),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                top = 16.dp,
                                end = 16.dp,
                                bottom = 16.dp + navBarBottomPadding
                            ),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                // 2. Summary Cards Grid (Body + HR block above Power block, REQ-SET-136.4, REQ-UI-399.1)
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        // Row 1: Weight | Resting HR
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            val weightText = uiState.latestWeightEntry?.let {
                                "${AthleteMetricsPlotMath.formatWeightValue(it.value, uiState.isImperial)} ${AthleteMetricsPlotMath.weightUnitLabel(uiState.isImperial)}"
                            } ?: stringResource(R.string.athlete_weight_unconfigured)
                            val weightDate = uiState.latestWeightEntry?.let {
                                AthleteMetricsPlotMath.formatMediumDate(it.timestampMs)
                            } ?: ""

                            MetricSummaryCard(
                                title = stringResource(R.string.athlete_profile_metric_weight),
                                valueText = weightText,
                                dateText = weightDate,
                                isSelected = uiState.selectedPlotMetric == PlotMetricType.WEIGHT,
                                onCardClick = { onSelectPlotMetric(PlotMetricType.WEIGHT) },
                                onAddClick = { showAddDialogForMetric = AthleteMetricType.WEIGHT_KG },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("summary_card_weight")
                            )

                            val hrRestText = uiState.latestHrRestEntry?.let {
                                "${AthleteMetricsPlotMath.formatHrRestValue(it.value)} bpm"
                            } ?: stringResource(R.string.athlete_weight_unconfigured)
                            val hrRestDate = uiState.latestHrRestEntry?.let {
                                AthleteMetricsPlotMath.formatMediumDate(it.timestampMs)
                            } ?: ""

                            MetricSummaryCard(
                                title = stringResource(R.string.athlete_profile_metric_hr_rest),
                                valueText = hrRestText,
                                dateText = hrRestDate,
                                isSelected = uiState.selectedPlotMetric == PlotMetricType.HR_REST,
                                onCardClick = { onSelectPlotMetric(PlotMetricType.HR_REST) },
                                onAddClick = null,
                                onEditInZonesClick = onNavigateToZones?.let { nav -> { nav(0) } },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("summary_card_hr_rest")
                            )
                        }

                        // Row 2 (conditional): Max HR Run | Max HR Bike (directly below Resting HR)
                        if (uiState.latestHrMaxRunEntry != null || uiState.latestHrMaxBikeEntry != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                MetricSummaryCard(
                                    title = stringResource(R.string.athlete_profile_metric_hr_max_run),
                                    valueText = uiState.latestHrMaxRunEntry?.let { "${AthleteMetricsPlotMath.formatHrRestValue(it.value)} bpm" }
                                        ?: stringResource(R.string.athlete_weight_unconfigured),
                                    dateText = uiState.latestHrMaxRunEntry?.let { AthleteMetricsPlotMath.formatMediumDate(it.timestampMs) } ?: "",
                                    isSelected = uiState.selectedPlotMetric == PlotMetricType.HR_MAX_RUN,
                                    onCardClick = { onSelectPlotMetric(PlotMetricType.HR_MAX_RUN) },
                                    onAddClick = null,
                                    onEditInZonesClick = onNavigateToZones?.let { nav -> { nav(0) } },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("summary_card_hr_max_run")
                                )
                                MetricSummaryCard(
                                    title = stringResource(R.string.athlete_profile_metric_hr_max_bike),
                                    valueText = uiState.latestHrMaxBikeEntry?.let { "${AthleteMetricsPlotMath.formatHrRestValue(it.value)} bpm" }
                                        ?: stringResource(R.string.athlete_weight_unconfigured),
                                    dateText = uiState.latestHrMaxBikeEntry?.let { AthleteMetricsPlotMath.formatMediumDate(it.timestampMs) } ?: "",
                                    isSelected = uiState.selectedPlotMetric == PlotMetricType.HR_MAX_BIKE,
                                    onCardClick = { onSelectPlotMetric(PlotMetricType.HR_MAX_BIKE) },
                                    onAddClick = null,
                                    onEditInZonesClick = onNavigateToZones?.let { nav -> { nav(1) } },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("summary_card_hr_max_bike")
                                )
                            }
                        }

                        // Row 3 (conditional): LTHR Run | LTHR Bike (completing Heart Rate block)
                        if (uiState.latestLthrRunEntry != null || uiState.latestLthrBikeEntry != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                MetricSummaryCard(
                                    title = stringResource(R.string.athlete_profile_metric_lthr_run),
                                    valueText = uiState.latestLthrRunEntry?.let { "${AthleteMetricsPlotMath.formatHrRestValue(it.value)} bpm" }
                                        ?: stringResource(R.string.athlete_weight_unconfigured),
                                    dateText = uiState.latestLthrRunEntry?.let { AthleteMetricsPlotMath.formatMediumDate(it.timestampMs) } ?: "",
                                    isSelected = uiState.selectedPlotMetric == PlotMetricType.LTHR_RUN,
                                    onCardClick = { onSelectPlotMetric(PlotMetricType.LTHR_RUN) },
                                    onAddClick = null,
                                    onEditInZonesClick = onNavigateToZones?.let { nav -> { nav(0) } },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("summary_card_lthr_run")
                                )
                                MetricSummaryCard(
                                    title = stringResource(R.string.athlete_profile_metric_lthr_bike),
                                    valueText = uiState.latestLthrBikeEntry?.let { "${AthleteMetricsPlotMath.formatHrRestValue(it.value)} bpm" }
                                        ?: stringResource(R.string.athlete_weight_unconfigured),
                                    dateText = uiState.latestLthrBikeEntry?.let { AthleteMetricsPlotMath.formatMediumDate(it.timestampMs) } ?: "",
                                    isSelected = uiState.selectedPlotMetric == PlotMetricType.LTHR_BIKE,
                                    onCardClick = { onSelectPlotMetric(PlotMetricType.LTHR_BIKE) },
                                    onAddClick = null,
                                    onEditInZonesClick = onNavigateToZones?.let { nav -> { nav(1) } },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("summary_card_lthr_bike")
                                )
                            }
                        }

                        // Row 4: FTP | W/kg (start of Power block)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            val ftpText = uiState.latestFtpEntry?.let {
                                "${AthleteMetricsPlotMath.formatFtpValue(it.value)} W"
                            } ?: stringResource(R.string.athlete_weight_unconfigured)
                            val ftpDate = uiState.latestFtpEntry?.let {
                                AthleteMetricsPlotMath.formatMediumDate(it.timestampMs)
                            } ?: ""

                            MetricSummaryCard(
                                title = stringResource(R.string.athlete_profile_metric_ftp),
                                valueText = ftpText,
                                dateText = ftpDate,
                                isSelected = uiState.selectedPlotMetric == PlotMetricType.FTP,
                                onCardClick = { onSelectPlotMetric(PlotMetricType.FTP) },
                                onAddClick = null,
                                onEditInZonesClick = onNavigateToZones?.let { nav -> { nav(2) } },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("summary_card_ftp")
                            )

                            val wPerKgText = uiState.currentPowerToWeight?.let {
                                "${AthleteMetricsPlotMath.formatPowerToWeightValue(it)} W/kg"
                            } ?: stringResource(R.string.athlete_weight_unconfigured)
                            val wPerKgDate = uiState.latestPowerToWeightTimestampMs?.let {
                                AthleteMetricsPlotMath.formatMediumDate(it)
                            } ?: ""

                            MetricSummaryCard(
                                title = stringResource(R.string.athlete_profile_metric_w_per_kg),
                                valueText = wPerKgText,
                                dateText = wPerKgDate,
                                isSelected = uiState.selectedPlotMetric == PlotMetricType.POWER_TO_WEIGHT,
                                onCardClick = { onSelectPlotMetric(PlotMetricType.POWER_TO_WEIGHT) },
                                onAddClick = null,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("summary_card_w_per_kg")
                            )
                        }

                        // Row 5 (conditional): CP | W' (completing Power block)
                        if (uiState.enableCriticalPowerModel) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                val effectiveCpEntry = uiState.latestCpEntry ?: uiState.latestFtpEntry
                                val cpText = effectiveCpEntry?.let {
                                    "${AthleteMetricsPlotMath.formatCpValue(it.value)} W"
                                } ?: stringResource(R.string.athlete_weight_unconfigured)
                                val cpDate = uiState.latestCpEntry?.let {
                                    AthleteMetricsPlotMath.formatMediumDate(it.timestampMs)
                                } ?: ""

                                MetricSummaryCard(
                                    title = stringResource(R.string.athlete_profile_metric_cp),
                                    valueText = cpText,
                                    dateText = cpDate,
                                    isSelected = uiState.selectedPlotMetric == PlotMetricType.CP,
                                    onCardClick = { onSelectPlotMetric(PlotMetricType.CP) },
                                    onAddClick = null,
                                    onEditInZonesClick = onNavigateToZones?.let { nav -> { nav(2) } },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("summary_card_cp")
                                )

                                val wPrimeText = uiState.latestWPrimeEntry?.let {
                                    "${AthleteMetricsPlotMath.formatWPrimeValue(it.value)} kJ"
                                } ?: "${AthleteMetricsPlotMath.formatWPrimeValue(SettingsDataStore.DEFAULT_W_PRIME_KJ.toDouble())} kJ"
                                val wPrimeDate = uiState.latestWPrimeEntry?.let {
                                    AthleteMetricsPlotMath.formatMediumDate(it.timestampMs)
                                } ?: ""

                                MetricSummaryCard(
                                    title = stringResource(R.string.athlete_profile_metric_w_prime),
                                    valueText = wPrimeText,
                                    dateText = wPrimeDate,
                                    isSelected = uiState.selectedPlotMetric == PlotMetricType.W_PRIME,
                                    onCardClick = { onSelectPlotMetric(PlotMetricType.W_PRIME) },
                                    onAddClick = null,
                                    onEditInZonesClick = onNavigateToZones?.let { nav -> { nav(2) } },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("summary_card_w_prime")
                                )
                            }
                        }

                        if (onNavigateToZones != null) {
                            OutlinedButton(
                                onClick = {
                                    onNavigateToZones(resolveZonesTabForPlotMetric(uiState.selectedPlotMetric))
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("athlete_profile_edit_in_zones_cta")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.athlete_profile_edit_in_zones),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                // 3. Interactive Time-Series Chart Card
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.athlete_profile_chart_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )

                            // Metric Selector Pills (Rule 38: compact non-wrapping single-line pills, aligned with card order)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                val metricOptions = resolveVisiblePlotMetrics(uiState.enableCriticalPowerModel).map { type ->
                                    val label = when (type) {
                                        PlotMetricType.WEIGHT -> stringResource(R.string.athlete_profile_metric_weight)
                                        PlotMetricType.HR_REST -> stringResource(R.string.athlete_profile_metric_hr_rest)
                                        PlotMetricType.HR_MAX_RUN -> stringResource(R.string.athlete_profile_metric_hr_max_run)
                                        PlotMetricType.HR_MAX_BIKE -> stringResource(R.string.athlete_profile_metric_hr_max_bike)
                                        PlotMetricType.LTHR_RUN -> stringResource(R.string.athlete_profile_metric_lthr_run)
                                        PlotMetricType.LTHR_BIKE -> stringResource(R.string.athlete_profile_metric_lthr_bike)
                                        PlotMetricType.FTP -> stringResource(R.string.athlete_profile_metric_ftp)
                                        PlotMetricType.POWER_TO_WEIGHT -> stringResource(R.string.athlete_profile_metric_w_per_kg)
                                        PlotMetricType.CP -> stringResource(R.string.athlete_profile_metric_cp)
                                        PlotMetricType.W_PRIME -> stringResource(R.string.athlete_profile_metric_w_prime)
                                    }
                                    type to label
                                }
                                metricOptions.forEach { (type, label) ->
                                    CompactSelectorPill(
                                        label = label,
                                        selected = uiState.selectedPlotMetric == type,
                                        onClick = { onSelectPlotMetric(type) },
                                        modifier = Modifier.weight(label.length.coerceIn(3, 9).toFloat())
                                            .testTag("progression_chip_${type.name}")
                                    )
                                }
                            }

                            // Time Range Selector Pills (Rule 38: compact non-wrapping single-line pills)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                val rangeOptions = listOf(
                                    MetricsTimeRange.ONE_MONTH to stringResource(R.string.athlete_profile_range_1m),
                                    MetricsTimeRange.THREE_MONTHS to stringResource(R.string.athlete_profile_range_3m),
                                    MetricsTimeRange.SIX_MONTHS to stringResource(R.string.athlete_profile_range_6m),
                                    MetricsTimeRange.ONE_YEAR to stringResource(R.string.athlete_profile_range_1y),
                                    MetricsTimeRange.ALL to stringResource(R.string.athlete_profile_range_all)
                                )
                                rangeOptions.forEach { (range, label) ->
                                    CompactSelectorPill(
                                        label = label,
                                        selected = uiState.selectedTimeRange == range,
                                        onClick = { onSelectTimeRange(range) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }

                            // Time-Series Canvas Plot
                            AthleteMetricTimeSeriesChart(
                                points = uiState.plotPoints,
                                metricType = uiState.selectedPlotMetric,
                                isImperial = uiState.isImperial,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(190.dp)
                            )
                        }
                    }
                }

                // 4. History Log Header & Filter Row
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(R.string.athlete_profile_history_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val filterOptions: List<Pair<AthleteMetricType?, String>> = buildList {
                                add(null to stringResource(R.string.athlete_profile_filter_all))
                                add(AthleteMetricType.WEIGHT_KG to stringResource(R.string.athlete_profile_metric_weight))
                                add(AthleteMetricType.HR_REST_BPM to stringResource(R.string.athlete_profile_metric_hr_rest))
                                add(AthleteMetricType.FTP_WATTS to stringResource(R.string.athlete_profile_metric_ftp))
                                if (uiState.enableCriticalPowerModel) {
                                    add(AthleteMetricType.CP_WATTS to stringResource(R.string.athlete_profile_metric_cp))
                                    add(AthleteMetricType.W_PRIME_KJ to stringResource(R.string.athlete_profile_metric_w_prime))
                                }
                            }
                            filterOptions.forEach { (filterType, label) ->
                                CompactSelectorPill(
                                    label = label,
                                    selected = uiState.historyFilterMetric == filterType,
                                    onClick = { onSelectHistoryFilter(filterType) },
                                    modifier = Modifier.weight(label.length.coerceIn(3, 9).toFloat())
                                )
                            }
                        }
                    }
                }

                // 5. History Entries List
                if (uiState.filteredHistory.isEmpty()) {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                            )
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = stringResource(R.string.athlete_profile_empty_history),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    items(
                        items = uiState.filteredHistory,
                        key = { it.id }
                    ) { entry ->
                        HistoryEntryRow(
                            entry = entry,
                            isImperial = uiState.isImperial,
                            onEditClick = { editingEntry = entry },
                            onDeleteClick = { deletingEntry = entry }
                        )
                    }
                }
                        }
                    }
                    R.string.fitness_tab_mmp -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                top = 16.dp,
                                end = 16.dp,
                                bottom = 16.dp + navBarBottomPadding
                            ),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            item(key = "athlete_mmp_curve_card") {
                                AthleteMmpCurveCard(
                                    selectedWindow = uiState.selectedMmpTimeWindow,
                                    selectedBenchmarks = uiState.selectedMmpBenchmarks,
                                    allTimeBenchmarks = uiState.allTimeMmpBenchmarks,
                                    athleteWeightKg = uiState.latestWeightEntry?.value,
                                    enableCriticalPowerModel = uiState.enableCriticalPowerModel,
                                    cpWatts = uiState.latestCpEntry?.value,
                                    wPrimeKj = uiState.latestWPrimeEntry?.value,
                                    onSelectWindow = onSelectMmpTimeWindow,
                                    onBenchmarkClick = { workoutId -> onNavigateToWorkoutDetail?.invoke(workoutId) },
                                    densityGrid = uiState.selectedMmpDensityGrid,
                                    showDensityHeatmap = uiState.showMmpDensityHeatmap,
                                    onShowDensityHeatmapChange = onToggleMmpDensityHeatmap
                                )
                            }
                        }
                    }
                    R.string.fitness_tab_cardio_power -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                top = 16.dp,
                                end = 16.dp,
                                bottom = 16.dp + navBarBottomPadding
                            ),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            item {
                                CardioPowerTrendsCard(
                                    points = uiState.cardioTrendPoints,
                                    rollingPoints = uiState.cardioTrendRollingPoints,
                                    selectedMetric = uiState.selectedCardioTrendMetric,
                                    selectedTimeRange = uiState.selectedCardioTimeRange,
                                    yDomain = uiState.cardioTrendYDomain,
                                    onSelectMetric = onSelectCardioMetric,
                                    onSelectTimeRange = onSelectCardioTimeRange,
                                    onInfoClick = { showCardioInfoDialog = true }
                                )
                            }
                        }
                    }
                    else -> Unit
                }
            }
        }
    }

    // Add Entry Dialog
    showAddDialogForMetric?.let { initialMetric ->
        val defaultVal = when (initialMetric) {
            AthleteMetricType.WEIGHT_KG -> uiState.latestWeightEntry?.value
            AthleteMetricType.HR_REST_BPM -> uiState.latestHrRestEntry?.value
            AthleteMetricType.FTP_WATTS -> uiState.latestFtpEntry?.value
            AthleteMetricType.CP_WATTS -> uiState.latestCpEntry?.value ?: uiState.latestFtpEntry?.value
            AthleteMetricType.W_PRIME_KJ -> uiState.latestWPrimeEntry?.value ?: SettingsDataStore.DEFAULT_W_PRIME_KJ.toDouble()
            AthleteMetricType.HR_MAX_RUN_BPM,
            AthleteMetricType.HR_MAX_BIKE_BPM,
            AthleteMetricType.LTHR_RUN_BPM,
            AthleteMetricType.LTHR_BIKE_BPM,
            AthleteMetricType.LT1_HR_RUN_BPM,
            AthleteMetricType.LT1_HR_BIKE_BPM,
            AthleteMetricType.LT1_PWR_BIKE_WATTS -> uiState.filteredHistory.firstOrNull { it.metricType == initialMetric }?.value
        }
        AthleteMetricEntryDialog(
            isEditMode = false,
            initialMetricType = initialMetric,
            initialCanonicalValue = defaultVal,
            initialTimestampMs = System.currentTimeMillis(),
            isImperial = uiState.isImperial,
            enableCriticalPowerModel = uiState.enableCriticalPowerModel,
            onDismiss = { showAddDialogForMetric = null },
            onSave = { metricType, canonicalValue, timestampMs ->
                onAddEntry(metricType, canonicalValue, timestampMs)
                showAddDialogForMetric = null
            }
        )
    }

    // Edit Entry Dialog
    editingEntry?.let { entry ->
        AthleteMetricEntryDialog(
            isEditMode = true,
            initialMetricType = entry.metricType,
            initialCanonicalValue = entry.value,
            initialTimestampMs = entry.timestampMs,
            isImperial = uiState.isImperial,
            enableCriticalPowerModel = uiState.enableCriticalPowerModel,
            onDismiss = { editingEntry = null },
            onSave = { metricType, canonicalValue, timestampMs ->
                onUpdateEntry(entry.id, metricType, canonicalValue, timestampMs)
                editingEntry = null
            }
        )
    }

    // Delete Confirmation Dialog (Rule 23: Reused DeleteConfirmationDialog)
    deletingEntry?.let { entry ->
        val metricLabel = metricDisplayName(entry.metricType)
        val formattedVal = formatEntryValueWithUnit(entry, uiState.isImperial)
        val formattedDate = AthleteMetricsPlotMath.formatMediumDate(entry.timestampMs)

        DeleteConfirmationDialog(
            title = stringResource(R.string.athlete_profile_delete_title),
            message = stringResource(
                R.string.athlete_profile_delete_message,
                metricLabel,
                formattedVal,
                formattedDate
            ),
            onConfirm = {
                onDeleteEntry(entry.id, entry.metricType)
                deletingEntry = null
            },
            onDismiss = { deletingEntry = null }
        )
    }

    // Edit Morning Check Wellness Values Bottom Sheet (REQ-HRV-040, REQ-HRV-041)
    val hrvHistoryCallbacks = LocalHrvHistoryCallbacks.current
    editingHrvEntry?.let { entry ->
        MorningHrvHistoryEditDialog(
            entry = entry,
            config = uiState.morningCheckEditConfig,
            onDismiss = { editingHrvEntry = null },
            onSave = { updated ->
                hrvHistoryCallbacks.onUpdateHrvReadingWellness(updated)
                editingHrvEntry = null
            }
        )
    }

    // Delete HRV Reading Confirmation Dialog
    deletingHrvEntry?.let { entry ->
        DeleteConfirmationDialog(
            title = stringResource(R.string.hrv_delete_entry_title),
            message = stringResource(R.string.hrv_delete_entry_confirm),
            onConfirm = {
                onDeleteHrvReading(entry.id)
                deletingHrvEntry = null
            },
            onDismiss = { deletingHrvEntry = null }
        )
    }

    if (showCardioInfoDialog) {
        PowerHrDynamicsInfoDialog(
            onDismissRequest = { showCardioInfoDialog = false }
        )
    }
}

@Composable
private fun MetricSummaryCard(
    title: String,
    valueText: String,
    dateText: String,
    isSelected: Boolean,
    onCardClick: () -> Unit,
    onAddClick: (() -> Unit)?,
    onEditInZonesClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val borderColor = if (isSelected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    }

    Card(
        modifier = modifier.clickable(onClick = onCardClick),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(if (isSelected) 2.dp else 1.dp, borderColor),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            }
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (onAddClick != null) {
                    IconButton(
                        onClick = onAddClick,
                        modifier = Modifier.size(24.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = stringResource(R.string.athlete_profile_add_entry),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                } else if (onEditInZonesClick != null) {
                    IconButton(
                        onClick = onEditInZonesClick,
                        modifier = Modifier.size(24.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = stringResource(R.string.athlete_profile_edit_in_zones),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
            Text(
                text = valueText,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = dateText.ifEmpty { " " },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Compact bordered selector pill preventing multi-line text wrapping (`REQ-UI-391.5` / Rule 38).
 */
@Composable
fun CompactSelectorPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    val outline = MaterialTheme.colorScheme.outlineVariant

    Surface(
        selected = selected,
        onClick = onClick,
        modifier = modifier.heightIn(min = 34.dp),
        shape = RoundedCornerShape(8.dp),
        color = if (selected) primary.copy(alpha = 0.18f) else Color.Transparent,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) primary else outline
        )
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 3.dp, vertical = 6.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Compose Canvas time-series chart rendering gridlines, Y-axis value labels, X-axis date labels,
 * connecting line path, and data point markers (`REQ-UI-391.4`, `REQ-UI-391.5`).
 */
@Composable
fun AthleteMetricTimeSeriesChart(
    points: List<MetricPlotPoint>,
    metricType: PlotMetricType,
    isImperial: Boolean,
    modifier: Modifier = Modifier
) {
    if (points.isEmpty()) {
        Box(
            modifier = modifier,
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.athlete_profile_empty_chart),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    val lineColor = MaterialTheme.colorScheme.primary
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant

    Canvas(modifier = modifier) {
        val leftPad = 48.dp.toPx()
        val rightPad = 14.dp.toPx()
        val topPad = 12.dp.toPx()
        val bottomPad = 24.dp.toPx()

        val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
        val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)

        val minValRaw = points.minOf { it.value }
        val maxValRaw = points.maxOf { it.value }
        val rawSpan = maxValRaw - minValRaw
        val pad = if (rawSpan < 1e-3) {
            when (metricType) {
                PlotMetricType.POWER_TO_WEIGHT -> 0.25
                PlotMetricType.WEIGHT -> 2.0
                PlotMetricType.HR_REST,
                PlotMetricType.HR_MAX_RUN,
                PlotMetricType.HR_MAX_BIKE,
                PlotMetricType.LTHR_RUN,
                PlotMetricType.LTHR_BIKE -> 3.0
                PlotMetricType.FTP, PlotMetricType.CP -> 10.0
                PlotMetricType.W_PRIME -> 2.0
            }
        } else {
            rawSpan * 0.15
        }
        val yMin = (minValRaw - pad).coerceAtLeast(0.0)
        val yMax = maxValRaw + pad
        val yRange = (yMax - yMin).coerceAtLeast(1e-3)

        val minTs = points.first().timestampMs
        val maxTs = points.last().timestampMs
        val tsSpan = (maxTs - minTs).coerceAtLeast(1L)

        val textPaint = android.graphics.Paint().apply {
            isAntiAlias = true
            color = labelColor.toArgb()
            textSize = 10.sp.toPx()
        }

        // Draw 3 horizontal grid lines + Y-axis labels
        val gridSteps = 2
        for (i in 0..gridSteps) {
            val frac = i.toFloat() / gridSteps.toFloat()
            val y = topPad + plotH * (1f - frac)
            drawLine(
                color = gridColor,
                start = Offset(leftPad, y),
                end = Offset(leftPad + plotW, y),
                strokeWidth = 1.dp.toPx()
            )
            val v = yMin + frac * yRange
            val label = when (metricType) {
                PlotMetricType.WEIGHT, PlotMetricType.W_PRIME -> String.format(Locale.getDefault(), "%.1f", v)
                PlotMetricType.HR_REST,
                PlotMetricType.HR_MAX_RUN,
                PlotMetricType.HR_MAX_BIKE,
                PlotMetricType.LTHR_RUN,
                PlotMetricType.LTHR_BIKE,
                PlotMetricType.FTP,
                PlotMetricType.CP -> v.roundToInt().toString()
                PlotMetricType.POWER_TO_WEIGHT -> String.format(Locale.getDefault(), "%.2f", v)
            }
            drawContext.canvas.nativeCanvas.drawText(
                label,
                4.dp.toPx(),
                y + 4.dp.toPx(),
                textPaint
            )
        }

        // Map points to canvas coordinates
        val canvasPoints = points.mapIndexed { idx, pt ->
            val x = if (points.size == 1 || maxTs == minTs) {
                leftPad + plotW * 0.5f
            } else {
                leftPad + ((pt.timestampMs - minTs).toDouble() / tsSpan.toDouble()).toFloat() * plotW
            }
            val normY = ((pt.value - yMin) / yRange).toFloat().coerceIn(0f, 1f)
            val y = topPad + plotH * (1f - normY)
            Offset(x, y)
        }

        // Subtle gradient area fill + connecting line when >= 2 points
        if (canvasPoints.size >= 2) {
            val fillPath = Path().apply {
                moveTo(canvasPoints.first().x, topPad + plotH)
                canvasPoints.forEach { lineTo(it.x, it.y) }
                lineTo(canvasPoints.last().x, topPad + plotH)
                close()
            }
            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(lineColor.copy(alpha = 0.25f), Color.Transparent),
                    startY = topPad,
                    endY = topPad + plotH
                )
            )

            val strokePath = Path().apply {
                moveTo(canvasPoints.first().x, canvasPoints.first().y)
                for (i in 1 until canvasPoints.size) {
                    lineTo(canvasPoints[i].x, canvasPoints[i].y)
                }
            }
            drawPath(
                path = strokePath,
                color = lineColor,
                style = Stroke(
                    width = 2.5.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )
        }

        // Data point markers
        canvasPoints.forEach { offset ->
            drawCircle(
                color = lineColor,
                radius = 4.dp.toPx(),
                center = offset
            )
        }

        // X-axis date ticks (start and end)
        if (points.size == 1 || minTs == maxTs) {
            val dateStr = AthleteMetricsPlotMath.formatShortDate(minTs)
            val w = textPaint.measureText(dateStr)
            drawContext.canvas.nativeCanvas.drawText(
                dateStr,
                (leftPad + plotW * 0.5f - w * 0.5f).coerceAtLeast(leftPad),
                size.height - 4.dp.toPx(),
                textPaint
            )
        } else {
            val startStr = AthleteMetricsPlotMath.formatShortDate(minTs)
            val endStr = AthleteMetricsPlotMath.formatShortDate(maxTs)
            val endW = textPaint.measureText(endStr)
            drawContext.canvas.nativeCanvas.drawText(
                startStr,
                leftPad,
                size.height - 4.dp.toPx(),
                textPaint
            )
            drawContext.canvas.nativeCanvas.drawText(
                endStr,
                (leftPad + plotW - endW).coerceAtLeast(leftPad),
                size.height - 4.dp.toPx(),
                textPaint
            )
        }
    }
}

@Composable
private fun HistoryEntryRow(
    entry: AthleteMetricEntry,
    isImperial: Boolean,
    onEditClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = formatEntryValueWithUnit(entry, isImperial),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "${metricDisplayName(entry.metricType)} • ${AthleteMetricsPlotMath.formatMediumDate(entry.timestampMs)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(onClick = onEditClick) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = stringResource(R.string.athlete_weight_edit),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDeleteClick) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = stringResource(R.string.athlete_weight_clear),
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AthleteMetricEntryDialog(
    isEditMode: Boolean,
    initialMetricType: AthleteMetricType,
    initialCanonicalValue: Double?,
    initialTimestampMs: Long,
    isImperial: Boolean,
    enableCriticalPowerModel: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (AthleteMetricType, Double, Long) -> Unit
) {
    val selectedMetric = initialMetricType
    var selectedTimestampMs by remember(initialTimestampMs) { mutableStateOf(initialTimestampMs) }
    var showDatePicker by remember { mutableStateOf(false) }

    val initialText = remember(selectedMetric, initialCanonicalValue, isImperial) {
        if (initialCanonicalValue == null || initialCanonicalValue <= 0.0) {
            ""
        } else {
            when (selectedMetric) {
                AthleteMetricType.WEIGHT_KG -> AthleteMetricsPlotMath.formatWeightValue(initialCanonicalValue, isImperial)
                AthleteMetricType.HR_REST_BPM,
                AthleteMetricType.HR_MAX_RUN_BPM,
                AthleteMetricType.HR_MAX_BIKE_BPM,
                AthleteMetricType.LTHR_RUN_BPM,
                AthleteMetricType.LTHR_BIKE_BPM,
                AthleteMetricType.LT1_HR_RUN_BPM,
                AthleteMetricType.LT1_HR_BIKE_BPM -> AthleteMetricsPlotMath.formatHrRestValue(initialCanonicalValue)
                AthleteMetricType.FTP_WATTS,
                AthleteMetricType.LT1_PWR_BIKE_WATTS -> AthleteMetricsPlotMath.formatFtpValue(initialCanonicalValue)
                AthleteMetricType.CP_WATTS -> AthleteMetricsPlotMath.formatCpValue(initialCanonicalValue)
                AthleteMetricType.W_PRIME_KJ -> AthleteMetricsPlotMath.formatWPrimeValue(initialCanonicalValue)
            }
        }
    }

    var textValue by remember(selectedMetric) { mutableStateOf(initialText) }
    var hasValidationError by remember(selectedMetric, textValue) { mutableStateOf(false) }

    // 2-Point CP & W' Estimator state (`REQ-UI-399.1`)
    var shortPowerInput by remember { mutableStateOf("400") }
    var shortSecInput by remember { mutableStateOf("180") }
    var longPowerInput by remember { mutableStateOf("310") }
    var longSecInput by remember { mutableStateOf("720") }

    val twoPointEstimate = remember(shortPowerInput, shortSecInput, longPowerInput, longSecInput) {
        val p1 = shortPowerInput.trim().replace(',', '.').toDoubleOrNull()
        val t1 = shortSecInput.trim().toIntOrNull()
        val p2 = longPowerInput.trim().replace(',', '.').toDoubleOrNull()
        val t2 = longSecInput.trim().toIntOrNull()
        if (p1 != null && t1 != null && p2 != null && t2 != null) {
            com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator.estimateCpAndWPrime(p1, t1, p2, t2)
        } else {
            null
        }
    }

    val unitStr = when (selectedMetric) {
        AthleteMetricType.WEIGHT_KG -> AthleteMetricsPlotMath.weightUnitLabel(isImperial)
        AthleteMetricType.HR_REST_BPM,
        AthleteMetricType.HR_MAX_RUN_BPM,
        AthleteMetricType.HR_MAX_BIKE_BPM,
        AthleteMetricType.LTHR_RUN_BPM,
        AthleteMetricType.LTHR_BIKE_BPM,
        AthleteMetricType.LT1_HR_RUN_BPM,
        AthleteMetricType.LT1_HR_BIKE_BPM -> "bpm"
        AthleteMetricType.FTP_WATTS,
        AthleteMetricType.CP_WATTS,
        AthleteMetricType.LT1_PWR_BIKE_WATTS -> "W"
        AthleteMetricType.W_PRIME_KJ -> "kJ"
    }

    fun parseToCanonicalValue(input: String): Double? {
        val normalized = input.trim().replace(',', '.')
        val raw = normalized.toDoubleOrNull() ?: return null
        val canonical = if (selectedMetric == AthleteMetricType.WEIGHT_KG && isImperial) {
            raw / SettingsDataStore.LBS_PER_KG
        } else {
            raw
        }
        return canonical.takeIf { selectedMetric.isValidMetricValue(it) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(
                    if (isEditMode) R.string.athlete_profile_edit_entry else R.string.athlete_profile_add_entry
                )
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!isEditMode && selectedMetric == AthleteMetricType.WEIGHT_KG) {
                    Text(
                        text = stringResource(R.string.athlete_profile_metric_weight),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                OutlinedTextField(
                    value = textValue,
                    onValueChange = {
                        textValue = it
                        hasValidationError = false
                    },
                    label = {
                        Text(stringResource(R.string.athlete_profile_value_label, unitStr))
                    },
                    isError = hasValidationError,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (selectedMetric == AthleteMetricType.WEIGHT_KG || selectedMetric == AthleteMetricType.W_PRIME_KJ) {
                            KeyboardType.Decimal
                        } else {
                            KeyboardType.Number
                        }
                    ),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (enableCriticalPowerModel && (selectedMetric == AthleteMetricType.CP_WATTS || selectedMetric == AthleteMetricType.W_PRIME_KJ)) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.athlete_profile_cp_estimator_title),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = shortPowerInput,
                                    onValueChange = { shortPowerInput = it },
                                    label = { Text(stringResource(R.string.athlete_profile_cp_estimator_short_power)) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = shortSecInput,
                                    onValueChange = { shortSecInput = it },
                                    label = { Text(stringResource(R.string.athlete_profile_cp_estimator_short_sec)) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = longPowerInput,
                                    onValueChange = { longPowerInput = it },
                                    label = { Text(stringResource(R.string.athlete_profile_cp_estimator_long_power)) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = longSecInput,
                                    onValueChange = { longSecInput = it },
                                    label = { Text(stringResource(R.string.athlete_profile_cp_estimator_long_sec)) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            twoPointEstimate?.let { est ->
                                OutlinedButton(
                                    onClick = {
                                        textValue = if (selectedMetric == AthleteMetricType.CP_WATTS) {
                                            est.cpWattsRounded.toString()
                                        } else {
                                            String.format(Locale.getDefault(), "%.1f", est.wPrimeKj)
                                        }
                                        hasValidationError = false
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = stringResource(
                                            R.string.athlete_profile_cp_estimator_apply,
                                            est.cpWattsRounded,
                                            est.wPrimeKj
                                        )
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                OutlinedButton(
                    onClick = { showDatePicker = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Default.CalendarToday,
                        contentDescription = stringResource(R.string.athlete_profile_date_label),
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "${stringResource(R.string.athlete_profile_date_label)}: ${AthleteMetricsPlotMath.formatMediumDate(selectedTimestampMs)}"
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val canonical = parseToCanonicalValue(textValue)
                    if (canonical != null) {
                        onSave(selectedMetric, canonical, selectedTimestampMs)
                    } else {
                        hasValidationError = true
                    }
                }
            ) {
                Text(stringResource(R.string.athlete_weight_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.zone_calc_cancel_button))
            }
        }
    )

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = selectedTimestampMs)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { pickedMs ->
                            selectedTimestampMs = pickedMs
                        }
                        showDatePicker = false
                    }
                ) {
                    Text(stringResource(R.string.athlete_weight_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text(stringResource(R.string.zone_calc_cancel_button))
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }
}

@Composable
private fun metricDisplayName(metricType: AthleteMetricType): String = when (metricType) {
    AthleteMetricType.WEIGHT_KG -> stringResource(R.string.athlete_profile_metric_weight)
    AthleteMetricType.HR_REST_BPM -> stringResource(R.string.athlete_profile_metric_hr_rest)
    AthleteMetricType.FTP_WATTS -> stringResource(R.string.athlete_profile_metric_ftp)
    AthleteMetricType.CP_WATTS -> stringResource(R.string.athlete_profile_metric_cp)
    AthleteMetricType.W_PRIME_KJ -> stringResource(R.string.athlete_profile_metric_w_prime)
    AthleteMetricType.HR_MAX_RUN_BPM -> stringResource(R.string.athlete_profile_metric_hr_max_run)
    AthleteMetricType.HR_MAX_BIKE_BPM -> stringResource(R.string.athlete_profile_metric_hr_max_bike)
    AthleteMetricType.LTHR_RUN_BPM -> stringResource(R.string.athlete_profile_metric_lthr_run)
    AthleteMetricType.LTHR_BIKE_BPM -> stringResource(R.string.athlete_profile_metric_lthr_bike)
    AthleteMetricType.LT1_HR_RUN_BPM -> stringResource(R.string.athlete_profile_metric_lt1_hr_run)
    AthleteMetricType.LT1_HR_BIKE_BPM -> stringResource(R.string.athlete_profile_metric_lt1_hr_bike)
    AthleteMetricType.LT1_PWR_BIKE_WATTS -> stringResource(R.string.athlete_profile_metric_lt1_pwr_bike)
}

private fun formatEntryValueWithUnit(entry: AthleteMetricEntry, isImperial: Boolean): String =
    when (entry.metricType) {
        AthleteMetricType.WEIGHT_KG ->
            "${AthleteMetricsPlotMath.formatWeightValue(entry.value, isImperial)} ${AthleteMetricsPlotMath.weightUnitLabel(isImperial)}"
        AthleteMetricType.HR_REST_BPM,
        AthleteMetricType.HR_MAX_RUN_BPM,
        AthleteMetricType.HR_MAX_BIKE_BPM,
        AthleteMetricType.LTHR_RUN_BPM,
        AthleteMetricType.LTHR_BIKE_BPM,
        AthleteMetricType.LT1_HR_RUN_BPM,
        AthleteMetricType.LT1_HR_BIKE_BPM ->
            "${AthleteMetricsPlotMath.formatHrRestValue(entry.value)} bpm"
        AthleteMetricType.FTP_WATTS,
        AthleteMetricType.LT1_PWR_BIKE_WATTS ->
            "${AthleteMetricsPlotMath.formatFtpValue(entry.value)} W"
        AthleteMetricType.CP_WATTS ->
            "${AthleteMetricsPlotMath.formatCpValue(entry.value)} W"
        AthleteMetricType.W_PRIME_KJ ->
            "${AthleteMetricsPlotMath.formatWPrimeValue(entry.value)} kJ"
    }

// PerformanceManagementChartCard, PmcStatBadge, and PerformanceManagementChartCanvas
// reside in sibling PerformanceManagementChartCard.kt (REQ-UI-401.3, REQ-UI-2791).

@Preview(showBackground = true, name = "AthleteProfile - Populated Light")
@Composable
private fun AthleteProfilePopulatedLightPreview() {
    val now = 1_760_000_000_000L
    val day = 86_400_000L
    val sampleEntries = listOf(
        AthleteMetricEntry(3L, now, AthleteMetricType.WEIGHT_KG, 71.8),
        AthleteMetricEntry(2L, now - 7 * day, AthleteMetricType.FTP_WATTS, 285.0),
        AthleteMetricEntry(1L, now - 14 * day, AthleteMetricType.HR_REST_BPM, 48.0)
    )
    ATrainingTrackerTheme(darkTheme = false) {
        AthleteProfileContent(
            uiState = AthleteProfileUiState(
                latestWeightEntry = sampleEntries[0],
                latestFtpEntry = sampleEntries[1],
                latestHrRestEntry = sampleEntries[2],
                currentPowerToWeight = 285.0 / 71.8,
                latestPowerToWeightTimestampMs = now,
                selectedPlotMetric = PlotMetricType.WEIGHT,
                selectedTimeRange = MetricsTimeRange.THREE_MONTHS,
                plotPoints = listOf(
                    MetricPlotPoint(now - 30 * day, 73.2),
                    MetricPlotPoint(now - 14 * day, 72.4),
                    MetricPlotPoint(now, 71.8)
                ),
                filteredHistory = sampleEntries
            ),
            onSelectPlotMetric = {},
            onSelectTimeRange = {},
            onSelectHistoryFilter = {},
            onAddEntry = { _, _, _ -> },
            onUpdateEntry = { _, _, _, _ -> },
            onDeleteEntry = { _, _ -> }
        )
    }
}

@Preview(showBackground = true, name = "AthleteProfile - Dark AMOLED Empty")
@Composable
private fun AthleteProfileEmptyDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        AthleteProfileContent(
            uiState = AthleteProfileUiState(),
            onSelectPlotMetric = {},
            onSelectTimeRange = {},
            onSelectHistoryFilter = {},
            onAddEntry = { _, _, _ -> },
            onUpdateEntry = { _, _, _, _ -> },
            onDeleteEntry = { _, _ -> }
        )
    }
}

