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

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.AthleteMetricEntry
import com.atrainingtracker.trainingtracker.database.AthleteMetricType
import com.atrainingtracker.trainingtracker.database.MmpTimeWindow
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.HrvTrendMetricMode
import com.atrainingtracker.trainingtracker.ui.components.DeleteConfirmationDialog
import com.atrainingtracker.trainingtracker.ui.dialogs.PowerHrDynamicsInfoDialog
import com.atrainingtracker.trainingtracker.ui.navigation.NavRoutes
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.LayoutConstants
import kotlinx.coroutines.launch
import java.util.Locale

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
 * Stateful entry composable for the unified **Fitness & Physiology** hub (`REQ-UI-513.4`, `REQ-UI-2825.1`).
 * Collects only lightweight [AthleteProfileViewModel.hubTabStructureState] at screen root while each
 * pager tab collects its own isolated [kotlinx.coroutines.flow.StateFlow] independently.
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
    val tabStructure by viewModel.hubTabStructureState.collectAsState()
    var showAddWeightDialog by remember { mutableStateOf(false) }

    androidx.compose.runtime.CompositionLocalProvider(
        LocalAthleteProfileTabRequest provides AthleteProfileTabRequest(
            tabKey = initialTabKey,
            requestId = tabNavigationRequestId
        )
    ) {
        AthleteProfilePagerScaffold(
            enablePmcModel = tabStructure.enablePmcModel,
            enableCardioPowerDynamics = tabStructure.enableCardioPowerDynamics,
            hasMmpBenchmarks = tabStructure.hasMmpBenchmarks,
            hasLoadedTuningConfig = tabStructure.hasLoadedTuningConfig,
            initialTab = initialTab,
            onOpenDrawer = onOpenDrawer,
            onAddBodyWeightClick = { showAddWeightDialog = true },
            modifier = modifier
        ) { tabResId, navBarBottomPadding ->
            when (tabResId) {
                R.string.fitness_tab_pmc -> PmcTabCollectorPage(viewModel, navBarBottomPadding)
                R.string.fitness_tab_hrv -> HrvTabCollectorPage(
                    viewModel = viewModel,
                    onNavigateToMorningHrv = onNavigateToMorningHrv,
                    navBarBottomPadding = navBarBottomPadding
                )
                R.string.fitness_tab_wellness -> WellnessTabCollectorPage(
                    viewModel = viewModel,
                    onNavigateToMorningWellness = onNavigateToMorningWellness,
                    navBarBottomPadding = navBarBottomPadding
                )
                R.string.fitness_tab_body -> BodyTabCollectorPage(
                    viewModel = viewModel,
                    onNavigateToZones = onNavigateToZones,
                    navBarBottomPadding = navBarBottomPadding
                )
                R.string.fitness_tab_mmp -> MmpTabCollectorPage(
                    viewModel = viewModel,
                    onNavigateToWorkoutDetail = onNavigateToWorkoutDetail,
                    navBarBottomPadding = navBarBottomPadding
                )
                R.string.fitness_tab_cardio_power -> CardioPowerTabCollectorPage(viewModel, navBarBottomPadding)
                else -> Unit
            }
        }
    }

    if (showAddWeightDialog) {
        AddWeightHeaderDialogHost(
            viewModel = viewModel,
            onDismiss = { showAddWeightDialog = false }
        )
    }
}

/**
 * Stateless UI content for the unified **Fitness & Physiology** hub
 * (`REQ-UI-513.4`, `REQ-SET-138.2`, Rule 23, Rule 38, Rule 41).
 */
@Suppress("LongMethod")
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

    val bodyState = AthleteBodyTabUiState(
        latestWeightEntry = uiState.latestWeightEntry,
        latestHrRestEntry = uiState.latestHrRestEntry,
        latestFtpEntry = uiState.latestFtpEntry,
        latestCpEntry = uiState.latestCpEntry,
        latestWPrimeEntry = uiState.latestWPrimeEntry,
        latestHrMaxRunEntry = uiState.latestHrMaxRunEntry,
        latestHrMaxBikeEntry = uiState.latestHrMaxBikeEntry,
        latestLthrRunEntry = uiState.latestLthrRunEntry,
        latestLthrBikeEntry = uiState.latestLthrBikeEntry,
        currentPowerToWeight = uiState.currentPowerToWeight,
        latestPowerToWeightTimestampMs = uiState.latestPowerToWeightTimestampMs,
        selectedPlotMetric = uiState.selectedPlotMetric,
        selectedTimeRange = uiState.selectedTimeRange,
        plotPoints = uiState.plotPoints,
        historyFilterMetric = uiState.historyFilterMetric,
        filteredHistory = uiState.filteredHistory,
        isImperial = uiState.isImperial,
        enableCriticalPowerModel = uiState.enableCriticalPowerModel
    )

    AthleteProfilePagerScaffold(
        enablePmcModel = uiState.enablePmcModel,
        enableCardioPowerDynamics = uiState.enableCardioPowerDynamics,
        hasMmpBenchmarks = uiState.hasMmpBenchmarks,
        hasLoadedTuningConfig = uiState.hasLoadedTuningConfig,
        initialTab = initialTab,
        onOpenDrawer = onOpenDrawer,
        onAddBodyWeightClick = { showAddDialogForMetric = AthleteMetricType.WEIGHT_KG },
        modifier = modifier
    ) { tabResId, navBarBottomPadding ->
        when (tabResId) {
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
                HrvTabPageContent(
                    hrvState = AthleteHrvTabUiState(
                        hrvReadinessEntries = uiState.hrvReadinessEntries,
                        hrvTrendSeries = uiState.hrvTrendSeries,
                        selectedHrvPosture = uiState.selectedHrvPosture,
                        selectedHrvMetricMode = uiState.selectedHrvMetricMode,
                        showHrvTrainingLoad = uiState.showHrvTrainingLoad,
                        showHrvRestingHr = uiState.showHrvRestingHr,
                        hasHrvReadings = uiState.hasHrvReadings,
                        morningCheckEditConfig = uiState.morningCheckEditConfig
                    ),
                    onSelectHrvPosture = onSelectHrvPosture,
                    onSelectHrvMetricMode = onSelectHrvMetricMode,
                    onToggleHrvTrainingLoad = onToggleHrvTrainingLoad,
                    onNavigateToMorningHrv = onNavigateToMorningHrv,
                    onEditHrvEntry = { editingHrvEntry = it },
                    onDeleteHrvEntry = { deletingHrvEntry = it },
                    navBarBottomPadding = navBarBottomPadding
                )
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
                BodyTabPageContent(
                    bodyState = bodyState,
                    onSelectPlotMetric = onSelectPlotMetric,
                    onSelectTimeRange = onSelectTimeRange,
                    onSelectHistoryFilter = onSelectHistoryFilter,
                    onAddMetricClick = { showAddDialogForMetric = it },
                    onEditEntryClick = { editingEntry = it },
                    onDeleteEntryClick = { deletingEntry = it },
                    onNavigateToZones = onNavigateToZones,
                    navBarBottomPadding = navBarBottomPadding
                )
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

    BodyEntryDialogsHost(
        bodyState = bodyState,
        showAddDialogForMetric = showAddDialogForMetric,
        editingEntry = editingEntry,
        deletingEntry = deletingEntry,
        onDismissAdd = { showAddDialogForMetric = null },
        onDismissEdit = { editingEntry = null },
        onDismissDelete = { deletingEntry = null },
        onAddEntry = onAddEntry,
        onUpdateEntry = onUpdateEntry,
        onDeleteEntry = onDeleteEntry
    )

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

/**
 * Shared header + [PrimaryScrollableTabRow] + [HorizontalPager] scaffold for the Fitness & Physiology hub.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun AthleteProfilePagerScaffold(
    enablePmcModel: Boolean,
    enableCardioPowerDynamics: Boolean,
    hasMmpBenchmarks: Boolean,
    hasLoadedTuningConfig: Boolean,
    initialTab: Int,
    onOpenDrawer: (() -> Unit)?,
    onAddBodyWeightClick: () -> Unit,
    modifier: Modifier = Modifier,
    pageContent: @Composable (tabResId: Int?, navBarBottomPadding: Dp) -> Unit
) {
    val navBarBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val tabTitleResIds = remember(enablePmcModel, enableCardioPowerDynamics, hasMmpBenchmarks) {
        resolveFitnessHubTabs(
            enablePmcModel = enablePmcModel,
            enableCardioPowerDynamics = enableCardioPowerDynamics,
            hasMmpBenchmarks = hasMmpBenchmarks
        )
    }
    val tabRequest = LocalAthleteProfileTabRequest.current
    val resolvedInitialPage = remember(tabTitleResIds, tabRequest.tabKey, initialTab) {
        resolveFitnessHubTabIndex(tabTitleResIds, tabRequest.tabKey, fallbackIndex = initialTab)
    }
    val pagerState = rememberPagerState(initialPage = resolvedInitialPage, pageCount = { tabTitleResIds.size })

    SyncAthleteProfilePagerTabs(
        pagerState = pagerState,
        tabTitleResIds = tabTitleResIds,
        tabRequest = tabRequest,
        hasLoadedTuningConfig = hasLoadedTuningConfig,
        initialTab = initialTab
    )

    val scope = rememberCoroutineScope()
    val bodyTabIndex = tabTitleResIds.indexOf(R.string.fitness_tab_body)

    Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(modifier = Modifier.fillMaxSize()) {
            AthleteProfileHeaderAndTabs(
                tabTitleResIds = tabTitleResIds,
                currentPage = pagerState.currentPage,
                showAddWeightButton = pagerState.currentPage == bodyTabIndex,
                onOpenDrawer = onOpenDrawer,
                onAddBodyWeightClick = onAddBodyWeightClick,
                onSelectTab = { index -> scope.launch { pagerState.animateScrollToPage(index) } }
            )
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                beyondViewportPageCount = 1,
                key = { page -> tabTitleResIds.getOrNull(page) ?: page }
            ) { page ->
                pageContent(tabTitleResIds.getOrNull(page), navBarBottomPadding)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SyncAthleteProfilePagerTabs(
    pagerState: androidx.compose.foundation.pager.PagerState,
    tabTitleResIds: List<Int>,
    tabRequest: AthleteProfileTabRequest,
    hasLoadedTuningConfig: Boolean,
    initialTab: Int
) {
    val tabRequestKey = remember(tabRequest) {
        val normalizedKey = tabRequest.tabKey?.trim()?.lowercase(Locale.ROOT)
        resolveFitnessHubTabResId(normalizedKey)?.let { "$normalizedKey|${tabRequest.requestId}" }
    }
    var lastHandledTabRequestKey by rememberSaveable { mutableStateOf<String?>(null) }
    var previousTabIds by remember { mutableStateOf(tabTitleResIds) }
    var activeTabResId by remember { mutableStateOf(tabTitleResIds.getOrNull(pagerState.currentPage)) }
    var hasHydratedInitialTabs by remember { mutableStateOf(hasLoadedTuningConfig) }

    LaunchedEffect(tabRequestKey, tabTitleResIds) {
        val targetIndex = resolvePendingTabRequestIndex(
            tabRequestKey = tabRequestKey,
            lastHandledTabRequestKey = lastHandledTabRequestKey,
            tabKey = tabRequest.tabKey,
            tabTitleResIds = tabTitleResIds
        )
        if (targetIndex >= 0) {
            lastHandledTabRequestKey = tabRequestKey
            previousTabIds = tabTitleResIds
            pagerState.scrollToPageIfChanged(targetIndex)
            activeTabResId = tabTitleResIds.getOrNull(targetIndex)
        } else if (tabTitleResIds != previousTabIds) {
            previousTabIds = tabTitleResIds
            val nextPage = resolveTabPageAfterListChange(
                hasHydratedInitialTabs = hasHydratedInitialTabs,
                tabTitleResIds = tabTitleResIds,
                tabKey = tabRequest.tabKey,
                initialTab = initialTab,
                activeTabResId = activeTabResId,
                currentPage = pagerState.currentPage
            )
            if (nextPage != null) pagerState.scrollToPageIfChanged(nextPage)
            activeTabResId = tabTitleResIds.getOrNull(nextPage ?: pagerState.currentPage)
        }
    }
    LaunchedEffect(pagerState.currentPage) {
        if (tabTitleResIds == previousTabIds) {
            activeTabResId = tabTitleResIds.getOrNull(pagerState.currentPage)
        }
    }
    LaunchedEffect(hasLoadedTuningConfig) {
        if (!hasHydratedInitialTabs && hasLoadedTuningConfig) {
            hasHydratedInitialTabs = true
            previousTabIds = tabTitleResIds
            val targetPage = resolveFitnessHubTabIndex(
                tabTitleResIds = tabTitleResIds,
                initialTabKey = tabRequest.tabKey,
                fallbackIndex = initialTab
            )
            pagerState.scrollToPageIfChanged(targetPage)
            activeTabResId = tabTitleResIds.getOrNull(targetPage)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
private suspend fun androidx.compose.foundation.pager.PagerState.scrollToPageIfChanged(targetPage: Int) {
    if (currentPage != targetPage) scrollToPage(targetPage)
}

private fun resolvePendingTabRequestIndex(
    tabRequestKey: String?,
    lastHandledTabRequestKey: String?,
    tabKey: String?,
    tabTitleResIds: List<Int>
): Int = if (tabRequestKey == null || lastHandledTabRequestKey == tabRequestKey) {
    -1
} else {
    resolveFitnessHubTabResId(tabKey)?.let(tabTitleResIds::indexOf) ?: -1
}

private fun resolveTabPageAfterListChange(
    hasHydratedInitialTabs: Boolean,
    tabTitleResIds: List<Int>,
    tabKey: String?,
    initialTab: Int,
    activeTabResId: Int?,
    currentPage: Int
): Int? = if (!hasHydratedInitialTabs) {
    resolveFitnessHubTabIndex(tabTitleResIds, tabKey, fallbackIndex = initialTab)
} else {
    val preservedIndex = activeTabResId?.let { tabTitleResIds.indexOf(it) } ?: -1
    when {
        preservedIndex >= 0 -> preservedIndex
        currentPage > tabTitleResIds.lastIndex && tabTitleResIds.isNotEmpty() -> tabTitleResIds.lastIndex
        else -> null
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AthleteProfileHeaderAndTabs(
    tabTitleResIds: List<Int>,
    currentPage: Int,
    showAddWeightButton: Boolean,
    onOpenDrawer: (() -> Unit)?,
    onAddBodyWeightClick: () -> Unit,
    onSelectTab: (Int) -> Unit
) {
    Surface(color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.statusBarsPadding()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(LayoutConstants.HEADER_TITLE_ROW_HEIGHT)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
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
                if (showAddWeightButton) {
                    IconButton(onClick = onAddBodyWeightClick) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = stringResource(R.string.athlete_profile_add_entry),
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
            val selectedIdx = currentPage.coerceIn(0, (tabTitleResIds.size - 1).coerceAtLeast(0))
            PrimaryScrollableTabRow(
                selectedTabIndex = selectedIdx,
                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                divider = {}
            ) {
                tabTitleResIds.forEachIndexed { index, titleResId ->
                    Tab(
                        selected = currentPage == index,
                        onClick = { onSelectTab(index) },
                        modifier = resolveFitnessHubTabTagModifier(titleResId),
                        text = { Text(text = stringResource(titleResId), maxLines = 1, softWrap = false) }
                    )
                }
            }
        }
    }
}

private fun resolveFitnessHubTabTagModifier(titleResId: Int): Modifier = when (titleResId) {
    R.string.fitness_tab_mmp -> Modifier.testTag("fitness_hub_tab_mmp")
    R.string.fitness_tab_cardio_power -> Modifier.testTag("fitness_hub_tab_cardio_power")
    R.string.fitness_tab_body -> Modifier.testTag("fitness_hub_tab_body")
    R.string.fitness_tab_pmc -> Modifier.testTag("fitness_hub_tab_pmc")
    R.string.fitness_tab_hrv -> Modifier.testTag("fitness_hub_tab_hrv")
    R.string.fitness_tab_wellness -> Modifier.testTag("fitness_hub_tab_wellness")
    else -> Modifier
}

// BodyTabPageContent, MetricSummaryCard, CompactSelectorPill, HistoryEntryRow, metricDisplayName,
// and formatEntryValueWithUnit reside in sibling AthleteProfileBodyTab.kt (REQ-UI-2826.1).
// AthleteMetricTimeSeriesChart resides in sibling AthleteMetricTimeSeriesChart.kt (REQ-UI-2826.2).
// AthleteMetricEntryDialog resides in sibling AthleteMetricEntrySheet.kt (REQ-UI-2818.2).
// PerformanceManagementChartCard resides in sibling PerformanceManagementChartCard.kt (REQ-UI-2791).

@Suppress("MagicNumber")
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

