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

package com.atrainingtracker.trainingtracker.ui.settings.zones

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.ui.devices.devicelist.DeviceListViewModel
import com.atrainingtracker.trainingtracker.database.AthleteMetricType
import com.atrainingtracker.trainingtracker.database.ZoneSnapshotEntry
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore.ZoneType
import com.atrainingtracker.trainingtracker.settings.ZoneDisplayOptions
import com.atrainingtracker.trainingtracker.settings.ZoneProfileState
import com.atrainingtracker.trainingtracker.ui.settings.ZoneDisplayOptionsToggleList
import com.atrainingtracker.trainingtracker.ui.settings.ZoneHistoryDialog
import com.atrainingtracker.trainingtracker.ui.settings.ZoneOnboardingBanner
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldState
import com.atrainingtracker.trainingtracker.ui.tracking.ViewSize
import com.atrainingtracker.trainingtracker.ui.tracking.ZoneGaugeMath
import com.atrainingtracker.trainingtracker.ui.tracking.ZoneThresholdMarker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private const val DARK_LUMINANCE_THRESHOLD = 0.5f
private const val HRV_TAB_INDEX = 3
private const val HR_ZONE_COUNT = 5
private const val PWR_ZONE_COUNT = 7
private const val HR_MIN_DISPLAY_DEFAULT = 60
private const val HR_MIN_ALLOWED = 30
private const val HR_MAX_ALLOWED = 240
private const val HR_Z5_DISPLAY_MAX = 210
private const val PWR_MAX_ALLOWED = 2499
private const val ZONE_CARD_SURFACE_ALPHA = 0.4f
private const val PREVIEW_ZONE_1 = 1
private const val PREVIEW_ZONE_2 = 2
private const val PREVIEW_ZONE_3 = 3
private const val PREVIEW_ZONE_4 = 4
private const val PREVIEW_ZONE_5 = 5
private const val PREVIEW_ZONE_6 = 6

/**
 * Traverses context hierarchy to safely resolve [Activity] without unsafe casting (`REQ-UI-428.4`).
 */
tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ZoneSettingsScreen(
    initialTab: Int = 0,
    promptReason: String? = null,
    onFinish: () -> Unit = {},
    onOpenDrawer: (() -> Unit)? = null,
    onNavigateToHrvTest: (() -> Unit)? = null,
    viewModel: ZonesSettingsViewModel = viewModel()
) {
    val context = LocalContext.current
    ZoneSettingsStatusBarEffect(context = context)

    val dataStore = remember { SettingsDataStore.getInstance(context) }
    val scope = rememberCoroutineScope()
    val profileNameResIds = ZONE_PROFILE_TAB_RES_IDS
    val zoneTypes = ZONE_PROFILE_TYPES
    val allProfilesData by viewModel.allProfiles.collectAsState()
    val pagerState = rememberPagerState(
        initialPage = initialTab.coerceIn(0, profileNameResIds.lastIndex),
        pageCount = { profileNameResIds.size }
    )
    val currentType = zoneTypes.getOrElse(pagerState.currentPage) { ZoneType.HR_RUN }

    var showCalculatorDialog by remember { mutableStateOf(false) }
    var calculatorPendingThresholds by remember { mutableStateOf<Map<AthleteMetricType, Double>>(emptyMap()) }
    var showHistoryDialog by rememberSaveable { mutableStateOf(false) }
    val zoneHistoryMap by viewModel.zoneHistoryFlow.collectAsState()
    var bannerVisible by rememberSaveable { mutableStateOf(promptReason != null) }
    var isSliderGestureActive by remember { mutableStateOf(false) }
    val openCalculatorWithFlush = {
        calculatorPendingThresholds = viewModel.flushPendingThresholdSaves()
        showCalculatorDialog = true
    }

    LaunchedEffect(pagerState.currentPage) {
        viewModel.flushPendingThresholdSaves()
        if (pagerState.currentPage != HRV_TAB_INDEX && isSliderGestureActive) isSliderGestureActive = false
    }

    ZoneSettingsScaffoldSurface(
        pagerState = pagerState,
        allProfilesEmpty = allProfilesData.isEmpty(),
        currentType = currentType,
        zoneHistory = zoneHistoryMap[currentType] ?: emptyList(),
        bannerVisible = bannerVisible,
        promptReason = promptReason,
        dataStore = dataStore,
        isSliderGestureActive = isSliderGestureActive,
        showCalculatorDialog = showCalculatorDialog,
        showHistoryDialog = showHistoryDialog,
        calculatorPendingThresholds = calculatorPendingThresholds,
        onOpenDrawer = onOpenDrawer,
        onFinish = onFinish,
        onOpenCalculator = openCalculatorWithFlush,
        onDismissCalculator = {
            showCalculatorDialog = false
            calculatorPendingThresholds = emptyMap()
        },
        onShowHistoryChange = { showHistoryDialog = it },
        onDismissBanner = { bannerVisible = false },
        onSliderGestureActiveChange = { isSliderGestureActive = it },
        onSelectTab = { index -> scope.launch { pagerState.animateScrollToPage(index) } },
        onNavigateToHrvTest = onNavigateToHrvTest,
        viewModel = viewModel
    )
}

@Suppress("LongParameterList")
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ZoneSettingsScaffoldSurface(
    pagerState: androidx.compose.foundation.pager.PagerState,
    allProfilesEmpty: Boolean,
    currentType: ZoneType,
    zoneHistory: List<ZoneSnapshotEntry>,
    bannerVisible: Boolean,
    promptReason: String?,
    dataStore: SettingsDataStore,
    isSliderGestureActive: Boolean,
    showCalculatorDialog: Boolean,
    showHistoryDialog: Boolean,
    calculatorPendingThresholds: Map<AthleteMetricType, Double>,
    onOpenDrawer: (() -> Unit)?,
    onFinish: () -> Unit,
    onOpenCalculator: () -> Unit,
    onDismissCalculator: () -> Unit,
    onShowHistoryChange: (Boolean) -> Unit,
    onDismissBanner: () -> Unit,
    onSliderGestureActiveChange: (Boolean) -> Unit,
    onSelectTab: (Int) -> Unit,
    onNavigateToHrvTest: (() -> Unit)?,
    viewModel: ZonesSettingsViewModel
) {
    Surface(modifier = Modifier.fillMaxSize()) {
        Column {
            ZoneSettingsTopHeader(
                profileNameResIds = ZONE_PROFILE_TAB_RES_IDS,
                selectedTabIndex = pagerState.currentPage,
                onOpenDrawer = onOpenDrawer,
                onFinish = onFinish,
                onOpenCalculator = onOpenCalculator,
                onOpenHistory = { onShowHistoryChange(true) },
                onSelectTab = onSelectTab
            )
            ZoneSettingsOnboardingBannerIfVisible(bannerVisible, promptReason, dataStore, onDismissBanner)
            ZoneSettingsPagerBody(
                isLoading = allProfilesEmpty,
                pagerState = pagerState,
                zoneTypes = ZONE_PROFILE_TYPES,
                isSliderGestureActive = isSliderGestureActive,
                onSliderGestureActiveChange = onSliderGestureActiveChange,
                showCalculatorDialog = showCalculatorDialog,
                onDismissCalculatorDialog = onDismissCalculator,
                onOpenCalculatorDialog = onOpenCalculator,
                calculatorThresholdOverrides = calculatorPendingThresholds,
                onNavigateToHrvTest = onNavigateToHrvTest,
                viewModel = viewModel
            )
        }
        ZoneHistoryDialogHost(
            visible = showHistoryDialog,
            currentType = currentType,
            history = zoneHistory,
            viewModel = viewModel,
            onDismiss = { onShowHistoryChange(false) }
        )
    }
}

private val ZONE_PROFILE_TAB_RES_IDS = listOf(
    R.string.tab_hr_run,
    R.string.tab_hr_bike,
    R.string.tab_pwr_bike,
    R.string.tab_hrv_dfa_a1
)

private val ZONE_PROFILE_TYPES = listOf(ZoneType.HR_RUN, ZoneType.HR_BIKE, ZoneType.PWR_BIKE)

@Composable
private fun ZoneHistoryDialogHost(
    visible: Boolean,
    currentType: ZoneType,
    history: List<ZoneSnapshotEntry>,
    viewModel: ZonesSettingsViewModel,
    onDismiss: () -> Unit
) {
    if (!visible) return
    ZoneHistoryDialog(
        zoneType = currentType,
        history = history,
        onDismiss = onDismiss,
        onSaveSnapshot = { timestampMs, boundaries ->
            viewModel.saveBackdatedSnapshot(currentType, boundaries, timestampMs)
        },
        onUpdateSnapshot = { id, timestampMs, boundaries ->
            viewModel.updateHistoricalSnapshot(id, currentType, boundaries, timestampMs)
        },
        onDeleteSnapshot = { id -> viewModel.deleteHistoricalSnapshot(id, currentType) }
    )
}

@Composable
private fun ZoneSettingsOnboardingBannerIfVisible(
    visible: Boolean,
    promptReason: String?,
    dataStore: SettingsDataStore,
    onDismissLocal: () -> Unit
) {
    val scope = rememberCoroutineScope()
    if (!visible || promptReason == null) return
    ZoneOnboardingBanner(
        promptReason = promptReason,
        onDismiss = {
            onDismissLocal()
            scope.launch(Dispatchers.IO) {
                if (promptReason == DeviceListViewModel.PROMPT_REASON_HR_PAIRED) {
                    dataStore.setHrZonesConfigured(true)
                } else if (promptReason == DeviceListViewModel.PROMPT_REASON_PWR_PAIRED) {
                    dataStore.setPwrZonesConfigured(true)
                }
            }
        },
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
    )
}

@Suppress("LongParameterList")
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ZoneSettingsPagerBody(
    isLoading: Boolean,
    pagerState: androidx.compose.foundation.pager.PagerState,
    zoneTypes: List<ZoneType>,
    isSliderGestureActive: Boolean,
    onSliderGestureActiveChange: (Boolean) -> Unit,
    showCalculatorDialog: Boolean,
    onDismissCalculatorDialog: () -> Unit,
    onOpenCalculatorDialog: () -> Unit,
    calculatorThresholdOverrides: Map<AthleteMetricType, Double>,
    onNavigateToHrvTest: (() -> Unit)?,
    viewModel: ZonesSettingsViewModel
) {
    if (isLoading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }
    HorizontalPager(
        state = pagerState,
        userScrollEnabled = !isSliderGestureActive,
        modifier = Modifier
            .fillMaxSize()
            .testTag("ZoneSettingsHorizontalPager"),
        beyondViewportPageCount = 1
    ) { page ->
        if (page == HRV_TAB_INDEX) {
            HrvDfaA1SettingsContent(
                onOpenHrvTest = onNavigateToHrvTest,
                onSliderGestureActiveChange = onSliderGestureActiveChange
            )
        } else {
            val pageZoneType = zoneTypes.getOrNull(page) ?: return@HorizontalPager
            ZoneProfileTabContent(
                zoneType = pageZoneType,
                showCalculatorDialog = showCalculatorDialog && pagerState.currentPage == page,
                onDismissCalculatorDialog = onDismissCalculatorDialog,
                onOpenCalculatorDialog = onOpenCalculatorDialog,
                calculatorThresholdOverrides = calculatorThresholdOverrides,
                viewModel = viewModel
            )
        }
    }
}

@Composable
private fun ZoneSettingsStatusBarEffect(context: Context) {
    val view = LocalView.current
    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < DARK_LUMINANCE_THRESHOLD
    if (!view.isInEditMode) {
        DisposableEffect(view, isDarkTheme) {
            val activity = context.findActivity()
            val windowInsetsController = activity?.window?.let { WindowCompat.getInsetsController(it, view) }
            val previousLightStatusBars = windowInsetsController?.isAppearanceLightStatusBars
            if (windowInsetsController != null) {
                windowInsetsController.isAppearanceLightStatusBars = !isDarkTheme
            }
            onDispose {
                val isActivityAlive = activity != null && !activity.isFinishing && !activity.isDestroyed
                if (isActivityAlive && windowInsetsController != null && previousLightStatusBars != null) {
                    windowInsetsController.isAppearanceLightStatusBars = previousLightStatusBars
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ZoneSettingsTopHeader(
    profileNameResIds: List<Int>,
    selectedTabIndex: Int,
    onOpenDrawer: (() -> Unit)?,
    onFinish: () -> Unit,
    onOpenCalculator: () -> Unit,
    onOpenHistory: () -> Unit,
    onSelectTab: (Int) -> Unit
) {
    Surface(color = MaterialTheme.colorScheme.primaryContainer) {
        Column(modifier = Modifier.statusBarsPadding()) {
            ZoneSettingsTitleBarRow(
                showZoneActions = selectedTabIndex < HRV_TAB_INDEX,
                onOpenDrawer = onOpenDrawer,
                onFinish = onFinish,
                onOpenCalculator = onOpenCalculator,
                onOpenHistory = onOpenHistory
            )
            PrimaryScrollableTabRow(
                selectedTabIndex = selectedTabIndex,
                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                divider = {}
            ) {
                profileNameResIds.forEachIndexed { index, titleResId ->
                    Tab(
                        selected = selectedTabIndex == index,
                        onClick = { onSelectTab(index) },
                        text = { Text(stringResource(titleResId)) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ZoneSettingsTitleBarRow(
    showZoneActions: Boolean,
    onOpenDrawer: (() -> Unit)?,
    onFinish: () -> Unit,
    onOpenCalculator: () -> Unit,
    onOpenHistory: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f, fill = false),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(onClick = onOpenDrawer ?: onFinish) {
                if (onOpenDrawer != null) {
                    Icon(
                        imageVector = Icons.Default.Menu,
                        contentDescription = stringResource(R.string.navigation_drawer_open),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                } else {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.back),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
            Text(
                text = stringResource(R.string.title_edit_zones),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (showZoneActions) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(onClick = onOpenCalculator) {
                    Icon(
                        imageVector = Icons.Default.Calculate,
                        contentDescription = stringResource(R.string.zone_calc_button),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                IconButton(onClick = onOpenHistory) {
                    Icon(
                        imageVector = Icons.Default.History,
                        contentDescription = stringResource(R.string.zone_history_action_history),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }
    }
}

fun isProfileMonotonic(p: ZoneProfileState): Boolean = p.isMonotonic()

@Suppress("LongParameterList")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreenContent(
    z1Max: Int,
    z2Max: Int,
    z3Max: Int,
    z4Max: Int,
    z5Max: Int = 0,
    z6Max: Int = 0,
    displayOptions: ZoneDisplayOptions = ZoneDisplayOptions(),
    zoneType: ZoneType = ZoneType.HR_RUN,
    onUpdateZone1Max: (Int) -> Unit,
    onUpdateZone2Max: (Int) -> Unit,
    onUpdateZone3Max: (Int) -> Unit,
    onUpdateZone4Max: (Int) -> Unit,
    onUpdateZone5Max: (Int) -> Unit = {},
    onUpdateZone6Max: (Int) -> Unit = {},
    onUpdateDisplayOptions: (ZoneDisplayOptions) -> Unit = {},
    thresholdsSection: (@Composable () -> Unit)? = null,
    thresholdMarkers: List<ZoneThresholdMarker> = emptyList(),
    wPrimeDisplaySection: (@Composable () -> Unit)? = null
) {
    val zoneColors = loadCanonicalZoneColors()
    val currentCutoffs = if (zoneType == ZoneType.PWR_BIKE) {
        listOf(z1Max, z2Max, z3Max, z4Max, z5Max, z6Max)
    } else {
        listOf(z1Max, z2Max, z3Max, z4Max)
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        thresholdsSection?.let {
            it()
            Spacer(modifier = Modifier.height(4.dp))
        }
        ZoneThresholdOverviewBar(zoneType = zoneType, cutoffs = currentCutoffs, markers = thresholdMarkers)
        Spacer(modifier = Modifier.height(4.dp))
        ZoneCutoffRowsSection(
            zoneType = zoneType,
            z1Max = z1Max,
            z2Max = z2Max,
            z3Max = z3Max,
            z4Max = z4Max,
            z5Max = z5Max,
            z6Max = z6Max,
            zoneColors = zoneColors,
            onUpdateZone1Max = onUpdateZone1Max,
            onUpdateZone2Max = onUpdateZone2Max,
            onUpdateZone3Max = onUpdateZone3Max,
            onUpdateZone4Max = onUpdateZone4Max,
            onUpdateZone5Max = onUpdateZone5Max,
            onUpdateZone6Max = onUpdateZone6Max
        )
        Spacer(modifier = Modifier.height(16.dp))
        ZoneDisplayOptionsCard(displayOptions = displayOptions, onUpdateDisplayOptions = onUpdateDisplayOptions)
        Spacer(modifier = Modifier.height(16.dp))
        ZoneLivePreviewSection(zoneType, currentCutoffs, zoneColors, displayOptions, thresholdMarkers)
        wPrimeDisplaySection?.let {
            Spacer(modifier = Modifier.height(16.dp))
            it()
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun loadCanonicalZoneColors(): List<Color> = listOf(
    colorResource(id = R.color.zone_1),
    colorResource(id = R.color.zone_2),
    colorResource(id = R.color.zone_3),
    colorResource(id = R.color.zone_4),
    colorResource(id = R.color.zone_5),
    colorResource(id = R.color.zone_6),
    colorResource(id = R.color.zone_7)
)

@Suppress("LongParameterList")
@Composable
private fun ZoneCutoffRowsSection(
    zoneType: ZoneType,
    z1Max: Int,
    z2Max: Int,
    z3Max: Int,
    z4Max: Int,
    z5Max: Int,
    z6Max: Int,
    zoneColors: List<Color>,
    onUpdateZone1Max: (Int) -> Unit,
    onUpdateZone2Max: (Int) -> Unit,
    onUpdateZone3Max: (Int) -> Unit,
    onUpdateZone4Max: (Int) -> Unit,
    onUpdateZone5Max: (Int) -> Unit,
    onUpdateZone6Max: (Int) -> Unit
) {
    val isPower = zoneType == ZoneType.PWR_BIKE
    LowerZoneCutoffRows(
        isPower = isPower,
        z1Max = z1Max,
        z2Max = z2Max,
        z3Max = z3Max,
        z4Max = z4Max,
        z5Max = z5Max,
        zoneColors = zoneColors,
        onUpdateZone1Max = onUpdateZone1Max,
        onUpdateZone2Max = onUpdateZone2Max,
        onUpdateZone3Max = onUpdateZone3Max,
        onUpdateZone4Max = onUpdateZone4Max
    )
    if (isPower) {
        PowerUpperZoneRows(
            z4Max = z4Max,
            z5Max = z5Max,
            z6Max = z6Max,
            zoneColors = zoneColors,
            onUpdateZone4Max = onUpdateZone4Max,
            onUpdateZone5Max = onUpdateZone5Max,
            onUpdateZone6Max = onUpdateZone6Max
        )
    } else {
        ZoneRow(
            zoneLabel = stringResource(R.string.zone_5_label),
            minValue = z4Max + 1,
            maxValue = HR_Z5_DISPLAY_MAX,
            onMinChange = { onUpdateZone4Max(it - 1) },
            onMaxChange = {},
            maxEnabled = false,
            containerColor = zoneColors[PREVIEW_ZONE_4]
        )
    }
}

@Suppress("LongParameterList")
@Composable
private fun LowerZoneCutoffRows(
    isPower: Boolean,
    z1Max: Int,
    z2Max: Int,
    z3Max: Int,
    z4Max: Int,
    z5Max: Int,
    zoneColors: List<Color>,
    onUpdateZone1Max: (Int) -> Unit,
    onUpdateZone2Max: (Int) -> Unit,
    onUpdateZone3Max: (Int) -> Unit,
    onUpdateZone4Max: (Int) -> Unit
) {
    ZoneRow(
        zoneLabel = stringResource(R.string.zone_1_label),
        minValue = if (isPower) 0 else HR_MIN_DISPLAY_DEFAULT,
        maxValue = z1Max,
        onMinChange = {},
        onMaxChange = onUpdateZone1Max,
        minEnabled = false,
        minAllowed = if (isPower) 1 else HR_MIN_ALLOWED,
        maxAllowed = z2Max - 1,
        containerColor = zoneColors[0]
    )
    ZoneRow(
        zoneLabel = stringResource(R.string.zone_2_label),
        minValue = z1Max + 1,
        maxValue = z2Max,
        onMinChange = { onUpdateZone1Max(it - 1) },
        onMaxChange = onUpdateZone2Max,
        minAllowed = z1Max + 1,
        maxAllowed = z3Max - 1,
        containerColor = zoneColors[1]
    )
    ZoneRow(
        zoneLabel = stringResource(R.string.zone_3_label),
        minValue = z2Max + 1,
        maxValue = z3Max,
        onMinChange = { onUpdateZone2Max(it - 1) },
        onMaxChange = onUpdateZone3Max,
        minAllowed = z2Max + 1,
        maxAllowed = z4Max - 1,
        containerColor = zoneColors[2]
    )
    ZoneRow(
        zoneLabel = stringResource(R.string.zone_4_label),
        minValue = z3Max + 1,
        maxValue = z4Max,
        onMinChange = { onUpdateZone3Max(it - 1) },
        onMaxChange = onUpdateZone4Max,
        minAllowed = z3Max + 1,
        maxAllowed = if (isPower) z5Max - 1 else HR_MAX_ALLOWED,
        containerColor = zoneColors[PREVIEW_ZONE_3]
    )
}

@Suppress("LongParameterList")
@Composable
private fun PowerUpperZoneRows(
    z4Max: Int,
    z5Max: Int,
    z6Max: Int,
    zoneColors: List<Color>,
    onUpdateZone4Max: (Int) -> Unit,
    onUpdateZone5Max: (Int) -> Unit,
    onUpdateZone6Max: (Int) -> Unit
) {
    ZoneRow(
        zoneLabel = stringResource(R.string.zone_5_label),
        minValue = z4Max + 1,
        maxValue = z5Max,
        onMinChange = { onUpdateZone4Max(it - 1) },
        onMaxChange = onUpdateZone5Max,
        minAllowed = z4Max + 1,
        maxAllowed = z6Max - 1,
        containerColor = zoneColors[PREVIEW_ZONE_4]
    )
    ZoneRow(
        zoneLabel = stringResource(R.string.zone_6_label),
        minValue = z5Max + 1,
        maxValue = z6Max,
        onMinChange = { onUpdateZone5Max(it - 1) },
        onMaxChange = onUpdateZone6Max,
        minAllowed = z5Max + 1,
        maxAllowed = PWR_MAX_ALLOWED,
        containerColor = zoneColors[PREVIEW_ZONE_5]
    )
    ZoneRow(
        zoneLabel = stringResource(R.string.zone_7_label),
        minValue = z6Max + 1,
        maxValue = z6Max + 1,
        onMinChange = { onUpdateZone6Max(it - 1) },
        onMaxChange = {},
        maxEnabled = false,
        containerColor = zoneColors[PREVIEW_ZONE_6]
    )
}

@Composable
private fun ZoneDisplayOptionsCard(
    displayOptions: ZoneDisplayOptions,
    onUpdateDisplayOptions: (ZoneDisplayOptions) -> Unit
) {
    Text(
        text = stringResource(R.string.zone_display_title),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
    )
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = ZONE_CARD_SURFACE_ALPHA)
        )
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
            ZoneDisplayOptionsToggleList(
                displayOptions = displayOptions,
                onUpdateDisplayOptions = onUpdateDisplayOptions,
                showGaugeToggle = false,
                showThresholdMarkersToggle = true
            ) { label, checked, onCheckedChange ->
                ZoneDisplayToggleRow(label = label, checked = checked, onCheckedChange = onCheckedChange)
            }
        }
    }
}

@Composable
private fun ZoneLivePreviewSection(
    zoneType: ZoneType,
    cutoffs: List<Int>,
    zoneColors: List<Color>,
    displayOptions: ZoneDisplayOptions,
    thresholdMarkers: List<ZoneThresholdMarker>
) {
    val zoneCount = if (zoneType == ZoneType.PWR_BIKE) PWR_ZONE_COUNT else HR_ZONE_COUNT
    val activeColors = zoneColors.take(zoneCount)
    var previewZone by remember(zoneType) { mutableIntStateOf(PREVIEW_ZONE_2) }

    Text(
        text = stringResource(R.string.zone_display_preview_title),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(top = 4.dp, bottom = 4.dp)
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        for (zIndex in 1..zoneCount) {
            ZonePreviewPill(
                label = "Z$zIndex",
                zoneColor = activeColors[zIndex - 1],
                selected = previewZone == zIndex,
                onClick = { previewZone = zIndex },
                modifier = Modifier.weight(1f)
            )
        }
    }
    Spacer(modifier = Modifier.height(8.dp))

    val safePreviewZone = previewZone.coerceIn(1, zoneCount)
    val previewValue = resolvePreviewSampleValue(safePreviewZone, cutoffs)
    val previewLabel = stringResource(
        if (zoneType == ZoneType.PWR_BIKE) R.string.graph_heading_power else R.string.graph_heading_heart_rate
    )
    val previewUnits = stringResource(
        if (zoneType == ZoneType.PWR_BIKE) R.string.units_power else R.string.units_heart_rate
    )
    val previewGaugeState = ZoneGaugeMath.calculateZoneGaugeState(
        value = previewValue.toDoubleOrNull(),
        zoneType = zoneType,
        cutoffs = cutoffs,
        thresholdMarkers = if (displayOptions.showThresholdMarkers) thresholdMarkers else emptyList()
    )
    ZoneLivePreviewTileCard(
        fieldState = SensorFieldState(
            configHash = 0,
            sensorFieldId = 0,
            rowNr = 0,
            colNr = 0,
            viewSize = ViewSize.NORMAL,
            label = previewLabel,
            filterDescription = "",
            value = previewValue,
            units = previewUnits,
            zoneColor = activeColors[safePreviewZone - 1],
            zoneDisplayOptions = displayOptions,
            zoneGaugeState = previewGaugeState,
            showValue = true,
            showBar = true
        ),
        modifier = Modifier.testTag("zone_live_preview_tile_card")
    )
}

private fun resolvePreviewSampleValue(zoneIndex: Int, cutoffs: List<Int>): String = when (zoneIndex) {
    PREVIEW_ZONE_1 -> cutoffs.getOrElse(0) { 0 }.toString()
    else -> (cutoffs.getOrElse(zoneIndex - 2) { cutoffs.lastOrNull() ?: 0 } + 1).toString()
}

@Preview(name = "SettingsScreenContent - Light", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "SettingsScreenContent - Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SettingsScreenPreview() {
    ATrainingTrackerTheme {
        Surface {
            SettingsScreenContent(
                z1Max = 130,
                z2Max = 150,
                z3Max = 170,
                z4Max = 180,
                onUpdateZone1Max = {},
                onUpdateZone2Max = {},
                onUpdateZone3Max = {},
                onUpdateZone4Max = {}
            )
        }
    }
}
