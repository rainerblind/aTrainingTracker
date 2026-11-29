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

package com.atrainingtracker.trainingtracker.ui.tracking.tracking

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.res.Configuration
import androidx.compose.ui.platform.LocalConfiguration
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import com.atrainingtracker.util.safeUnregisterReceiver
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.runtime.DisposableEffect
import com.atrainingtracker.trainingtracker.TrainingApplication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Warning
import com.atrainingtracker.trainingtracker.ui.WorkoutNavigationEvents
import androidx.compose.material.icons.filled.DirectionsRun
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.filled.FlashlightOn
import com.atrainingtracker.trainingtracker.database.MmpPrReferenceWindow
import com.atrainingtracker.trainingtracker.ui.tracking.LiveMmpCurveChart
import com.atrainingtracker.trainingtracker.ui.tracking.MmpPrReferenceWindowSelector
import androidx.compose.material.icons.filled.HorizontalSplit
import androidx.compose.material.icons.filled.Title
import androidx.compose.material.icons.filled.Delete
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import com.atrainingtracker.trainingtracker.ui.tracking.ElevationProfileScope
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.material3.rememberStandardBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.material3.CardElevation
import androidx.compose.material3.CardDefaults
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.ActivityType
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.segments.LiveSegment
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.ui.settings.TrackingTabZoneDisplaySection
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atrainingtracker.trainingtracker.ui.map.ATrainingTrackerMap
import com.atrainingtracker.trainingtracker.ui.map.MapContentScope
import com.atrainingtracker.trainingtracker.ui.map.SavedMapCameraState
import com.atrainingtracker.trainingtracker.ui.map.offline.CockpitMapLayersButton
import com.atrainingtracker.trainingtracker.climbs.LiveClimbsRepository
import com.atrainingtracker.trainingtracker.routes.ForkDecisionState
import com.atrainingtracker.trainingtracker.routes.ForkNavigationRepository
import com.atrainingtracker.trainingtracker.routes.ReturnNavigationRepository
import com.atrainingtracker.trainingtracker.routes.ReturnNavigationState
import com.atrainingtracker.trainingtracker.routes.TurnByTurnNavigationRepository
import com.atrainingtracker.trainingtracker.routes.TurnNavigationState
import com.atrainingtracker.trainingtracker.ui.climbs.LiveClimbSheet
import com.atrainingtracker.trainingtracker.ui.routes.ForkDecisionCard
import com.atrainingtracker.trainingtracker.ui.routes.ReturnNavigationHud
import com.atrainingtracker.trainingtracker.ui.routes.TurnPromptBanner
import com.atrainingtracker.trainingtracker.ui.segments.LiveSegmentSheet
import com.atrainingtracker.trainingtracker.ui.components.core.BottomSheetDesign
import com.atrainingtracker.trainingtracker.ui.components.core.LiveTrackingSheetContainer
import com.atrainingtracker.trainingtracker.ui.components.core.sheetContour
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.theme.DarkOnWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.DarkWarning
import com.atrainingtracker.trainingtracker.ui.theme.DarkWarningAction
import com.atrainingtracker.trainingtracker.ui.theme.DarkWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.LightOnWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.LightWarningAction
import com.atrainingtracker.trainingtracker.ui.theme.LightWarningBorder
import com.atrainingtracker.trainingtracker.ui.theme.LightWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.tracking.ScreenMode
import com.atrainingtracker.trainingtracker.ui.tracking.SectionDividerInfo
import com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldState
import com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldStyle
import com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldView
import com.atrainingtracker.trainingtracker.ui.tracking.ViewSize
import com.atrainingtracker.trainingtracker.ui.tracking.packVisibleRowsForLandscape
import com.atrainingtracker.trainingtracker.ui.tracking.packVisibleRowsForTuning
import com.atrainingtracker.trainingtracker.ui.tracking.typography.CockpitTypography
import com.atrainingtracker.trainingtracker.ui.tracking.typography.LocalCockpitTypography
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.flow.StateFlow

interface GridActions {
    fun onEditField(fieldState: SensorFieldState)
    fun onDeleteField(fieldState: SensorFieldState)
    fun onAddRow(beforeRow: Int)
    fun onAddCol(atRow: Int, beforeCol: Int)
    fun onSelectFieldForMove(fieldState: SensorFieldState) {}
    fun onCancelMove() {}
    fun onSwapFields(sourceFieldId: Long, targetFieldId: Long) {}
    fun onMoveField(sourceFieldId: Long, targetRow: Int, targetCol: Int) {}
    fun onSetSectionDivider(rowNr: Int, title: String?) {}
    fun onDeleteSectionDivider(rowNr: Int) {}
}

interface TabToggleActions {
    fun onToggleMap(enabled: Boolean) {}
    fun onToggleElevationProfile(enabled: Boolean) {}
    fun onUpdateElevationProfileScope(scope: ElevationProfileScope) {}
    fun onUpdateElevationProfileLookahead(lookaheadMeters: Int) {}
    fun onToggleLiveSegments(enabled: Boolean) {}
    fun onToggleLiveClimbs(enabled: Boolean) {}
    fun onToggleNavigationHints(enabled: Boolean) {}
    fun onToggleLapButton(enabled: Boolean) {}
    fun onToggleBikeBell(enabled: Boolean) {}
    fun onToggleMmpCurve(enabled: Boolean) {}
    fun onUpdateMmpPrReferenceWindow(window: MmpPrReferenceWindow) {}
    fun onToggleRadarLight(enabled: Boolean) {}
    fun onRingBikeBell() {}

    companion object {
        val Empty: TabToggleActions = object : TabToggleActions {}
    }
}

/**
 * Bottom clearance reserved below the live Elevation Profile / MMP curve in Portrait mode
 * when floating action buttons (`RadarLightButton`, `BikeBellButton`, `LapButton`, height `72.dp`
 * + `8.dp` bottom margin in `TrackingTabsScreen`) are active (`REQ-UI-355`, `ATT-9816`).
 * Includes `8.dp` breathing air above the buttons so X-axis tick labels are never clipped.
 */
internal val FLOATING_ACTION_BUTTON_BOTTOM_CLEARANCE: Dp = 88.dp

/**
 * A generic screen that displays a grid of sensor fields for either tracking or configuration.
 * It adapts its UI and behavior based on the provided [screenMode].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SensorGridScreen(
    state: TrackingScreenState,
    screenMode: ScreenMode,
    gridActions: GridActions,
    currentLocationFlow: StateFlow<LatLng?>,
    liveSegments: StateFlow<List<LiveSegment>>,
    selectedFieldForMove: SensorFieldState? = null,
    gridSpacing: Dp = 0.dp,
    fieldShape: Shape = RectangleShape,
    fieldElevation: CardElevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    tabToggleActions: TabToggleActions = TabToggleActions.Empty,
    isTabActive: Boolean = true,
    activityType: ActivityType = ActivityType.getDefaultActivityType(),
    mapStateFlow: StateFlow<TrackingMapState>? = null,
    savedMapCameraStateProvider: (() -> SavedMapCameraState?)? = null,
    onSaveMapCameraState: ((SavedMapCameraState) -> Unit)? = null
) {
    val context = LocalContext.current
    val tuningDataStore = remember { TuningPreferencesDataStore.getInstance(context) }
    val tuningConfig by tuningDataStore.tuningConfigFlow.collectAsState(
        initial = TuningConfig()
    )
    var trackingMode by remember { mutableStateOf(TrainingApplication.getTrackingMode()) }
    var isAutoPaused by remember { mutableStateOf(TrainingApplication.isAutoPaused()) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                trackingMode = TrainingApplication.getTrackingMode()
                isAutoPaused = TrainingApplication.isAutoPaused()
            }
        }
        val filter = IntentFilter(TrainingApplication.TRACKING_STATE_CHANGED)
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose {
            context.safeUnregisterReceiver(receiver, "SensorGridScreen")
        }
    }
    val cockpitStatus = remember(screenMode, trackingMode, isAutoPaused) {
        SensorGridStatusResolver.resolveCockpitStatus(screenMode, trackingMode, isAutoPaused)
    }
    val activeTpmsAlert by WorkoutNavigationEvents.tpmsAlert.collectAsState(initial = null)
    val gridAlpha = remember(screenMode, trackingMode) {
        SensorGridStatusResolver.resolveGridAlpha(screenMode, trackingMode)
    }
    val activeVariantStyle = remember(tuningConfig.sensorFieldVariant) {
        SensorFieldStyle.forVariant(tuningConfig.sensorFieldVariant)
    }
    val isDefaultStyling = gridSpacing == 0.dp && fieldShape == RectangleShape
    val effectiveSpacing = if (isDefaultStyling) {
        SensorFieldStyle.resolveGridSpacing(
            variant = tuningConfig.sensorFieldVariant,
            cornerRadius = tuningConfig.sensorFieldCornerRadius.dp,
            borderThickness = tuningConfig.sensorFieldBorderThickness.dp
        )
    } else gridSpacing
    val effectiveShape = if (isDefaultStyling) {
        if (tuningConfig.sensorFieldCornerRadius > 0f) {
            SensorFieldStyle.resolveShape(tuningConfig.sensorFieldCornerRadius.dp)
        } else {
            activeVariantStyle.shape
        }
    } else fieldShape
    val effectiveElevation = if (isDefaultStyling) activeVariantStyle.elevation else fieldElevation
    val isDarkTheme = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val effectiveBorder = remember(
        tuningConfig.sensorFieldBorderThickness,
        tuningConfig.sensorFieldBorderContrast,
        isDarkTheme
    ) {
        SensorFieldStyle.resolveBorder(
            borderThickness = tuningConfig.sensorFieldBorderThickness.dp,
            borderContrast = tuningConfig.sensorFieldBorderContrast,
            isDarkTheme = isDarkTheme
        )
    }

    val cockpitTypography = remember(tuningConfig.cockpitFontFamily, tuningConfig.cockpitFontWeight) {
        CockpitTypography.resolveConfig(
            family = tuningConfig.cockpitFontFamily,
            weight = tuningConfig.cockpitFontWeight
        )
    }

    val activeSegments by liveSegments.collectAsState()
    val activeSegment = activeSegments.firstOrNull()

    val showLiveSegments = state.showLiveSegments && activeSegment != null

    val liveClimbsRepo = remember { LiveClimbsRepository.getInstance(context) }
    val activeLiveClimb by liveClimbsRepo.activeLiveClimb.collectAsState()
    val showLiveClimbs = !showLiveSegments && state.showLiveClimbs && tuningConfig.showLiveClimbs && activeLiveClimb != null

    val shouldShowBottomSheet = isTabActive && (showLiveSegments || showLiveClimbs) && screenMode == ScreenMode.TRACKING
    val activeEntityKey = when {
        showLiveSegments -> "segment_${activeSegment.staticData.summary.stravaId}"
        showLiveClimbs -> "climb_${activeLiveClimb?.climb?.id}_${activeLiveClimb?.routeIndex}_${activeLiveClimb?.climb?.name}"
        else -> null
    }

    val navRepo = remember { TurnByTurnNavigationRepository.getInstance(context) }
    val navState by navRepo.navigationState.collectAsState()

    val returnNavRepo = remember { ReturnNavigationRepository.getInstance(context) }
    val returnNavState by returnNavRepo.navigationState.collectAsState()

    val forkNavRepo = remember { ForkNavigationRepository.getInstance(context) }
    val forkDecisionState by forkNavRepo.forkDecisionState.collectAsState()

    val coroutineScope = rememberCoroutineScope()

    // Control the sheet state (REQ-UI-327, REQ-UI-343)
    val initialSheetValue = if (shouldShowBottomSheet) SheetValue.Expanded else SheetValue.Hidden
    val scaffoldState = rememberBottomSheetScaffoldState(
        bottomSheetState = rememberStandardBottomSheetState(
            initialValue = initialSheetValue,
            skipHiddenState = false // Allow it to hide if no segment or climb
        )
    )

    // Reactively drive SheetValue transitions when active tab or climb/segment state changes (REQ-UI-343)
    LaunchedEffect(shouldShowBottomSheet, activeEntityKey) {
        if (!shouldShowBottomSheet) {
            if (scaffoldState.bottomSheetState.currentValue != SheetValue.Hidden) {
                scaffoldState.bottomSheetState.hide()
            }
        } else {
            // Unconditionally expand to full height when a sheet activates or a new entity appears (REQ-UI-343 / ATT-3319)
            scaffoldState.bottomSheetState.expand()
        }
    }

    val navBarHeight = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val isAvailable = screenMode != ScreenMode.CONFIGURATION
    val haptic = LocalHapticFeedback.current
    val doubleTapModifier = if (isAvailable && state.showBikeBell) {
        Modifier.detectCockpitDoubleTap(enabled = true) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            tabToggleActions.onRingBikeBell()
        }
    } else {
        Modifier
    }

    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val showMap = state.showMap || (mapStateFlow == null && state.mapState.showMap)
    val isLandscapeWithMap = isLandscape && showMap && screenMode != ScreenMode.CONFIGURATION

    val packedRows = remember(state.fields, tuningConfig, screenMode, isLandscape, showMap) {
        if (isLandscape && !showMap && screenMode != ScreenMode.CONFIGURATION) {
            packVisibleRowsForLandscape(
                fields = state.fields,
                tuningConfig = tuningConfig,
                screenMode = screenMode,
                isLandscape = isLandscape,
                showMap = showMap
            )
        } else {
            packVisibleRowsForTuning(state.fields, tuningConfig, screenMode)
        }
    }
    val trackingDividerMap = remember(state.sectionDividers) {
        state.sectionDividers.associateBy { it.rowNr }
    }

    val sheetContentLambda: @Composable ColumnScope.() -> Unit = {
        val showSegment = shouldShowBottomSheet && screenMode == ScreenMode.TRACKING && showLiveSegments && activeSegment != null
        val showClimb = shouldShowBottomSheet && screenMode == ScreenMode.TRACKING && showLiveClimbs && activeLiveClimb != null
        if (showSegment || showClimb) {
            // LiveTrackingSheetContainer encapsulates sheetContour(), surface styling, and click-to-expand (REQ-UI-366)
            LiveTrackingSheetContainer(
                isPartiallyExpanded = scaffoldState.bottomSheetState.currentValue == SheetValue.PartiallyExpanded,
                onExpand = {
                    coroutineScope.launch {
                        scaffoldState.bottomSheetState.expand()
                    }
                }
            ) {
                if (showSegment) {
                    LiveSegmentSheet(
                        liveSegment = activeSegment
                    )
                } else if (showClimb) {
                    LiveClimbSheet(
                        liveClimb = activeLiveClimb!!
                    )
                }
            }
        }
    }

    CompositionLocalProvider(LocalCockpitTypography provides cockpitTypography) {
        if (isLandscapeWithMap) {
            // Landscape Dual-Pane Layout: Left Pane Telemetry, Right Pane Map + Docked Bottom Sheet (REQ-TRK-040.2 / REQ-TRK-040.3)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(doubleTapModifier)
            ) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    // Left Pane: Sensor Grid (50% width, scrollable, REQ-TRK-040.2)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        SensorGridContent(
                            packedRows = packedRows,
                            trackingDividerMap = trackingDividerMap,
                            screenMode = screenMode,
                            effectiveShape = effectiveShape,
                            effectiveElevation = effectiveElevation,
                            effectiveBorder = effectiveBorder,
                            effectiveSpacing = effectiveSpacing,
                            gridActions = gridActions,
                            modifier = Modifier
                                .fillMaxWidth()
                                .alpha(gridAlpha)
                                .verticalScroll(rememberScrollState())
                        )
                    }

                    // Right Pane: Map + Elevation Profile + Docked BottomSheetScaffold (50% width, REQ-TRK-040.3)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        BottomSheetScaffold(
                            scaffoldState = scaffoldState,
                            sheetShape = BottomSheetDesign.SheetShape,
                            sheetContainerColor = MaterialTheme.colorScheme.surface,
                            sheetShadowElevation = BottomSheetDesign.SheetShadowElevation,
                            sheetTonalElevation = BottomSheetDesign.SheetTonalElevation,
                            sheetDragHandle = null,
                            sheetPeekHeight = if (shouldShowBottomSheet && screenMode == ScreenMode.TRACKING) BottomSheetDesign.PeekHeightLiveSegment + navBarHeight else 0.dp,
                            sheetSwipeEnabled = (showLiveSegments || showLiveClimbs) && screenMode == ScreenMode.TRACKING && isTabActive,
                            sheetContent = sheetContentLambda
                        ) {
                            Column(modifier = Modifier.fillMaxSize()) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(1f, fill = true)
                                ) {
                                    TrackingMapSlot(
                                        mapStateFlow, state.mapState, currentLocationFlow, Modifier.fillMaxSize(),
                                        isTabActive, savedMapCameraStateProvider, onSaveMapCameraState
                                    )
                                }

                                if (state.showElevationProfile) {
                                    TrackingElevationProfileSection(
                                        pathPoints = state.pathPoints,
                                        scope = state.elevationProfileScope,
                                        lookaheadMeters = state.elevationProfileLookahead,
                                        mapStateFlow = mapStateFlow,
                                        fallbackMapRoutes = state.mapRoutes,
                                        currentLocationFlow = currentLocationFlow,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 8.dp)
                                    )
                                }

                                if (state.showMmpCurve) {
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 8.dp)
                                    ) {
                                        LiveMmpCurveChart(
                                            curveData = state.mmpCurveData,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        }

                        // Right pane tap/drag to expand sheet
                        if (shouldShowBottomSheet && scaffoldState.bottomSheetState.currentValue != SheetValue.Expanded) {
                            var totalDragY by remember { mutableFloatStateOf(0f) }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(BottomSheetDesign.PeekHeightLiveSegment + navBarHeight)
                                    .align(Alignment.BottomCenter)
                                    .pointerInput(shouldShowBottomSheet) {
                                        detectVerticalDragGestures(
                                            onDragStart = { totalDragY = 0f },
                                            onDragEnd = { totalDragY = 0f },
                                            onDragCancel = { totalDragY = 0f },
                                            onVerticalDrag = { change, dragAmount ->
                                                totalDragY += dragAmount
                                                if (totalDragY < -30f) {
                                                    change.consume()
                                                    coroutineScope.launch {
                                                        scaffoldState.bottomSheetState.expand()
                                                    }
                                                }
                                            }
                                        )
                                    }
                                    .clickable {
                                        coroutineScope.launch {
                                            scaffoldState.bottomSheetState.expand()
                                        }
                                    }
                            )
                        }
                    }
                }

                // Ambient Navigation Overlays floating at top of tracking tab across all views (REQ-UI-348 / ATT-3170)
                if (state.showNavigationHints) {
                    NavigationHintsOverlay(
                        state = state,
                        tuningConfig = tuningConfig,
                        navigationState = navState,
                        returnNavigationState = returnNavState,
                        forkDecisionState = forkDecisionState,
                        onDismissReturnNav = { returnNavRepo.dismissHud() },
                        onSelectForkRoute = { routeId -> forkNavRepo.selectRouteManually(routeId) },
                        onDismissFork = { forkNavRepo.dismissPrompt() },
                        modifier = Modifier.align(Alignment.TopCenter)
                    )
                }

                // Indirect Tire Pressure Monitoring (iTPMS) Alert Banner (REQ-TRK-050 / ATT-4880)
                if (activeTpmsAlert != null) {
                    TpmsAlertBanner(
                        alert = activeTpmsAlert!!,
                        onDismiss = { WorkoutNavigationEvents.consumeTpmsAlert() },
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = if (state.showNavigationHints || cockpitStatus != null) 72.dp else 8.dp)
                    )
                }
            }
        } else {
        BottomSheetScaffold(
            scaffoldState = scaffoldState,
            sheetShape = BottomSheetDesign.SheetShape,
            sheetContainerColor = MaterialTheme.colorScheme.surface,
            sheetShadowElevation = BottomSheetDesign.SheetShadowElevation,
            sheetTonalElevation = BottomSheetDesign.SheetTonalElevation,
            sheetDragHandle = null,
            sheetPeekHeight = if (shouldShowBottomSheet && screenMode == ScreenMode.TRACKING) BottomSheetDesign.PeekHeightLiveSegment + navBarHeight else 0.dp,
            sheetSwipeEnabled = (showLiveSegments || showLiveClimbs) && screenMode == ScreenMode.TRACKING && isTabActive,
            sheetContent = sheetContentLambda
        ) { paddingValues ->
        if (screenMode == ScreenMode.CONFIGURATION) {
            var editingDividerRow by remember { mutableStateOf<Int?>(null) }
            val dividerMap = remember(state.sectionDividers) {
                state.sectionDividers.associateBy { it.rowNr }
            }

            if (editingDividerRow != null) {
                val row = editingDividerRow!!
                val existingDivider = dividerMap[row]
                EditSectionDividerDialog(
                    initialTitle = existingDivider?.title,
                    onConfirm = { newTitle ->
                        gridActions.onSetSectionDivider(row, newTitle)
                        editingDividerRow = null
                    },
                    onDelete = if (existingDivider != null) {
                        {
                            gridActions.onDeleteSectionDivider(row)
                            editingDividerRow = null
                        }
                    } else null,
                    onDismiss = { editingDividerRow = null }
                )
            }

            // UNIFIED SCROLLABLE CONFIGURATION CONTAINER (REQ-UI-295 / ATT-2620)
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(top = paddingValues.calculateTopPadding(), bottom = 16.dp)
            ) {
                // Pick & Place Guidance Banner (REQ-UI-200)
                if (selectedFieldForMove != null) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(8.dp),
                        tonalElevation = 2.dp
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = stringResource(R.string.move_tile_banner_instruction),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { gridActions.onCancelMove() }) {
                                Text(
                                    text = stringResource(R.string.move_tile_cancel),
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }

                // Turn-by-Turn Navigation Prompt HUD Banner / WYSIWYG Spatial Toggle (REQ-MAP-028 / REQ-UI-275)
                SpatialCockpitToggleCard(
                    title = stringResource(R.string.config_tracking__show_navigation_hints),
                    isActive = state.showNavigationHints,
                    onToggle = { tabToggleActions.onToggleNavigationHints(it) },
                    icon = Icons.Default.Navigation,
                    accentColor = TTColor.RouteSelected,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                )

                // 1. The Sensor Grid in Configuration Mode (Unscrollable to lay out naturally inside parent scroll)
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = if (effectiveSpacing > 0.dp) Arrangement.spacedBy(effectiveSpacing) else Arrangement.Top
                ) {
                    val fieldsByRow = state.fields.groupBy { it.rowNr }
                    val sortedRows = fieldsByRow.keys.sorted()
                    var maxRowNr = 0

                    sortedRows.forEach { rowNr ->
                        maxRowNr = rowNr
                        val existingDivider = dividerMap[rowNr]

                        if (rowNr > 1) {
                            // Inter-row controls: Add Row + Section Divider toggle/indicator
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(modifier = Modifier.weight(1f)) {
                                    RowAdder(onClick = {
                                        if (selectedFieldForMove != null) {
                                            gridActions.onMoveField(selectedFieldForMove.sensorFieldId, rowNr, -1)
                                        } else {
                                            gridActions.onAddRow(rowNr)
                                        }
                                    })
                                }
                                IconButton(onClick = { editingDividerRow = rowNr }) {
                                    Icon(
                                        imageVector = if (existingDivider != null) Icons.Default.Title else Icons.Default.HorizontalSplit,
                                        contentDescription = stringResource(
                                            if (existingDivider != null) R.string.cockpit_section_divider_edit
                                            else R.string.cockpit_section_divider_add
                                        ),
                                        tint = if (existingDivider != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                                    )
                                }
                            }

                            if (existingDivider != null) {
                                CockpitSectionDivider(
                                    divider = existingDivider,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                                )
                            }
                        } else {
                            RowAdder(onClick = {
                                if (selectedFieldForMove != null) {
                                    gridActions.onMoveField(selectedFieldForMove.sensorFieldId, rowNr, -1)
                                } else {
                                    gridActions.onAddRow(rowNr)
                                }
                            })
                        }

                        val fieldsInThisRow = fieldsByRow[rowNr]?.sortedBy { it.colNr } ?: emptyList()
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.height(IntrinsicSize.Min),
                            horizontalArrangement = if (effectiveSpacing > 0.dp) Arrangement.spacedBy(effectiveSpacing) else Arrangement.Start
                        ) {
                            var maxColNr = 0
                            fieldsInThisRow.forEach { fieldState ->
                                ColAdder(onClick = {
                                    if (selectedFieldForMove != null) {
                                        gridActions.onMoveField(selectedFieldForMove.sensorFieldId, rowNr, fieldState.colNr)
                                    } else {
                                        gridActions.onAddCol(rowNr, fieldState.colNr)
                                    }
                                })
                                maxColNr = fieldState.colNr
                                val effectiveWeight = if (fieldState.colWeight > 0f) fieldState.colWeight else 1.0f
                                Box(modifier = Modifier.weight(effectiveWeight).fillMaxHeight()) {
                                    val isSelected = selectedFieldForMove?.sensorFieldId == fieldState.sensorFieldId
                                    SensorFieldView(
                                        fieldState = fieldState,
                                        modifier = Modifier.fillMaxHeight(),
                                        screenMode = screenMode,
                                        isSelectedForMove = isSelected,
                                        shape = effectiveShape,
                                        cardElevation = effectiveElevation,
                                        border = if (isSelected) {
                                            BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                                        } else {
                                            effectiveBorder
                                        },
                                        onStartMove = { gridActions.onSelectFieldForMove(fieldState) },
                                        onEdit = {
                                            if (selectedFieldForMove != null) {
                                                if (isSelected) {
                                                    gridActions.onCancelMove()
                                                } else {
                                                    gridActions.onSwapFields(selectedFieldForMove.sensorFieldId, fieldState.sensorFieldId)
                                                }
                                            } else {
                                                gridActions.onEditField(fieldState)
                                            }
                                        },
                                        onDelete = { gridActions.onDeleteField(fieldState) }
                                    )
                                }
                            }
                            ColAdder(onClick = {
                                if (selectedFieldForMove != null) {
                                    gridActions.onMoveField(selectedFieldForMove.sensorFieldId, rowNr, maxColNr + 1)
                                } else {
                                    gridActions.onAddCol(rowNr, maxColNr + 1)
                                }
                            })
                        }
                    }
                    RowAdder(onClick = {
                        if (selectedFieldForMove != null) {
                            gridActions.onMoveField(selectedFieldForMove.sensorFieldId, maxRowNr + 1, -1)
                        } else {
                            gridActions.onAddRow(maxRowNr + 1)
                        }
                    })
                }

                // Spatial WYSIWYG Toggles for Map, Elevation, Segments, Climbs & Lap Button (REQ-UI-275 / REQ-UI-295)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SpatialCockpitToggleCard(
                        title = stringResource(R.string.config_tracking__show_map),
                        isActive = state.showMap,
                        onToggle = { tabToggleActions.onToggleMap(it) },
                        icon = Icons.Default.Map,
                        modifier = Modifier.fillMaxWidth()
                    )
                    SpatialCockpitToggleCard(
                        title = stringResource(R.string.config_tracking__showElevationProfile),
                        isActive = state.showElevationProfile,
                        onToggle = { tabToggleActions.onToggleElevationProfile(it) },
                        icon = Icons.Default.ShowChart,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (state.showElevationProfile) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FilterChip(
                                    selected = state.elevationProfileScope == ElevationProfileScope.FULL_ROUTE,
                                    onClick = { tabToggleActions.onUpdateElevationProfileScope(ElevationProfileScope.FULL_ROUTE) },
                                    label = { Text(stringResource(R.string.config_tracking__elevation_profile_scope_full_route), style = MaterialTheme.typography.labelMedium) }
                                )
                                FilterChip(
                                    selected = state.elevationProfileScope == ElevationProfileScope.ROLLING_WINDOW,
                                    onClick = { tabToggleActions.onUpdateElevationProfileScope(ElevationProfileScope.ROLLING_WINDOW) },
                                    label = { Text(stringResource(R.string.config_tracking__elevation_profile_scope_rolling_window), style = MaterialTheme.typography.labelMedium) }
                                )
                            }
                            if (state.elevationProfileScope == ElevationProfileScope.ROLLING_WINDOW) {
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    listOf(500 to "500m", 1000 to "1km", 2000 to "2km", 5000 to "5km", 10000 to "10km").forEach { (meters, label) ->
                                        FilterChip(
                                            selected = state.elevationProfileLookahead == meters,
                                            onClick = { tabToggleActions.onUpdateElevationProfileLookahead(meters) },
                                            label = {
                                                Text(
                                                    text = label,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                    SpatialCockpitToggleCard(
                        title = stringResource(R.string.config_tracking__showLiveSegments),
                        isActive = state.showLiveSegments,
                        onToggle = { tabToggleActions.onToggleLiveSegments(it) },
                        icon = Icons.Default.DirectionsRun,
                        modifier = Modifier.fillMaxWidth()
                    )
                    SpatialCockpitToggleCard(
                        title = stringResource(R.string.config_tracking__show_live_climbs),
                        isActive = state.showLiveClimbs,
                        onToggle = { tabToggleActions.onToggleLiveClimbs(it) },
                        icon = Icons.Default.Terrain,
                        modifier = Modifier.fillMaxWidth()
                    )
                    SpatialCockpitToggleCard(
                        title = stringResource(R.string.config_tracking__show_radar_light),
                        subtitle = stringResource(R.string.config_tracking__show_radar_light_subtitle),
                        isActive = state.showRadarLight,
                        onToggle = { tabToggleActions.onToggleRadarLight(it) },
                        icon = Icons.Default.FlashlightOn,
                        modifier = Modifier.fillMaxWidth()
                    )
                    SpatialCockpitToggleCard(
                        title = stringResource(R.string.config_tracking__showLapButton),
                        isActive = state.showLapButton,
                        onToggle = { tabToggleActions.onToggleLapButton(it) },
                        icon = Icons.Default.Timer,
                        modifier = Modifier.fillMaxWidth()
                    )
                    SpatialCockpitToggleCard(
                        title = stringResource(R.string.config_tracking__showBikeBell),
                        subtitle = stringResource(R.string.config_tracking__showBikeBell_subtitle),
                        isActive = state.showBikeBell,
                        onToggle = { tabToggleActions.onToggleBikeBell(it) },
                        icon = Icons.Default.Notifications,
                        modifier = Modifier.fillMaxWidth()
                    )
                    SpatialCockpitToggleCard(
                        title = stringResource(R.string.config_tracking__show_mmp_curve),
                        isActive = state.showMmpCurve,
                        onToggle = { tabToggleActions.onToggleMmpCurve(it) },
                        icon = Icons.Default.TrendingUp,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (state.showMmpCurve) {
                        MmpPrReferenceWindowSelector(
                            selectedWindow = state.mmpCurveData.referenceWindow,
                            onSelectWindow = { tabToggleActions.onUpdateMmpPrReferenceWindow(it) }
                        )
                    }

                    // Profile-scoped Zone Display options (REQ-UI-2783.3, ATT-9727)
                    TrackingTabZoneDisplaySection(
                        activityType = activityType,
                        enableCriticalPowerModel = state.tuningConfig.enableCriticalPowerModel,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        } else {
            // TRACKING & PREVIEW MODES (Top-level spatial Box overlay, independent inner sensor scroll, weighted map)
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .then(doubleTapModifier)
                    .padding(top = paddingValues.calculateTopPadding()) // Only pad the top
            ) {
                val availableHeight = maxHeight
                // Base Layer: Stationary Cockpit Content
                Column(
                    modifier = Modifier.fillMaxSize()
                ) {
                    // 1. The Sensor Grid (Scrollable, capped at 50% available height when map visible, or unweighted when map hidden; REQ-UI-358 / REQ-UI-409.3 / REQ-TRK-040.4)
                    val sensorGridModifier = (if (showMap) {
                        Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .heightIn(max = availableHeight * 0.5f)
                            .verticalScroll(rememberScrollState())
                    } else {
                        Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .verticalScroll(rememberScrollState())
                            .weight(1f, fill = false)
                    }).alpha(gridAlpha)

                    SensorGridContent(
                        packedRows = packedRows,
                        trackingDividerMap = trackingDividerMap,
                        screenMode = screenMode,
                        effectiveShape = effectiveShape,
                        effectiveElevation = effectiveElevation,
                        effectiveBorder = effectiveBorder,
                        effectiveSpacing = effectiveSpacing,
                        gridActions = gridActions,
                        modifier = sensorGridModifier
                    )

                    // 2. The Map (Expanded - Isolated Recomposition Barrier, REQ-UI-326 / ATT-2944 / REQ-UI-358 / ATT-3343 / REQ-UI-2793)
                    if (showMap) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = true) // Consumes all remaining vertical space (REQ-UI-358)
                        ) {
                            TrackingMapSlot(
                                mapStateFlow, state.mapState, currentLocationFlow, Modifier.fillMaxSize(),
                                isTabActive, savedMapCameraStateProvider, onSaveMapCameraState
                            )
                        }
                    }

                    // 3. The Elevation Profile (Below the Map or anchored with canonical adaptive height when map is hidden, REQ-UI-346 / ATT-3173 / REQ-UI-355 / ATT-3199 / REQ-NAV-056)
                    // NOTE (ATT-3311 Post-Review Revert / Fence): Do NOT apply scaffold bottom padding from paddingValues
                    // here! Material 3 BottomSheetScaffold passes static sheetPeekHeight (~174dp) in paddingValues even when
                    // the user swipes the Live Segment / Climb sheet down to SheetValue.Hidden (skipHiddenState = false),
                    // which creates a permanent 174dp blank whitespace below the ElevationProfile.
                    val hasBottomButton = state.showRadarLight || state.showBikeBell || state.showLapButton
                    val fabBottomClearance = if (
                        !isLandscape && hasBottomButton && screenMode != ScreenMode.CONFIGURATION
                    ) {
                        FLOATING_ACTION_BUTTON_BOTTOM_CLEARANCE
                    } else {
                        0.dp
                    }

                    if (state.showElevationProfile) {
                        TrackingElevationProfileSection(
                            pathPoints = state.pathPoints,
                            scope = state.elevationProfileScope,
                            lookaheadMeters = state.elevationProfileLookahead,
                            mapStateFlow = mapStateFlow,
                            fallbackMapRoutes = state.mapRoutes,
                            currentLocationFlow = currentLocationFlow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp, bottom = fabBottomClearance)
                        )
                    }

                    if (state.showMmpCurve) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp, bottom = fabBottomClearance)
                        ) {
                            LiveMmpCurveChart(
                                curveData = state.mmpCurveData,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                // Ambient Navigation Overlays floating at top of tracking tab across all views (REQ-UI-348 / ATT-3170)
                if (state.showNavigationHints) {
                    NavigationHintsOverlay(
                        state = state,
                        tuningConfig = tuningConfig,
                        navigationState = navState,
                        returnNavigationState = returnNavState,
                        forkDecisionState = forkDecisionState,
                        onDismissReturnNav = { returnNavRepo.dismissHud() },
                        onSelectForkRoute = { routeId -> forkNavRepo.selectRouteManually(routeId) },
                        onDismissFork = { forkNavRepo.dismissPrompt() },
                        modifier = Modifier.align(Alignment.TopCenter)
                    )
                }

                // Indirect Tire Pressure Monitoring (iTPMS) Alert Banner (REQ-TRK-050 / ATT-4880)
                if (activeTpmsAlert != null) {
                    TpmsAlertBanner(
                        alert = activeTpmsAlert!!,
                        onDismiss = { WorkoutNavigationEvents.consumeTpmsAlert() },
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = if (state.showNavigationHints || cockpitStatus != null) 72.dp else 8.dp)
                    )
                }

                // Bottom swipe-up gesture detector & tap-to-expand strip (REQ-UI-359 / ATT-3341)
                if (shouldShowBottomSheet && scaffoldState.bottomSheetState.currentValue != SheetValue.Expanded) {
                    var totalDragY by remember { mutableFloatStateOf(0f) }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(BottomSheetDesign.PeekHeightLiveSegment + navBarHeight)
                            .align(Alignment.BottomCenter)
                            .pointerInput(shouldShowBottomSheet) {
                                detectVerticalDragGestures(
                                    onDragStart = { totalDragY = 0f },
                                    onDragEnd = { totalDragY = 0f },
                                    onDragCancel = { totalDragY = 0f },
                                    onVerticalDrag = { change, dragAmount ->
                                        totalDragY += dragAmount
                                        if (totalDragY < -30f) {
                                            change.consume()
                                            coroutineScope.launch {
                                                scaffoldState.bottomSheetState.expand()
                                            }
                                        }
                                    }
                                )
                            }
                            .clickable {
                                coroutineScope.launch {
                                    scaffoldState.bottomSheetState.expand()
                                }
                            }
                    )
                }
            }
        }
    }
    }
}
}

/**
 * Reusable sensor grid content renderer for portrait, landscape widescreen, and landscape dual-pane left pane.
 */
@Composable
private fun SensorGridContent(
    packedRows: List<List<SensorFieldState>>,
    trackingDividerMap: Map<Int, SectionDividerInfo>,
    screenMode: ScreenMode,
    effectiveShape: Shape,
    effectiveElevation: CardElevation,
    effectiveBorder: BorderStroke?,
    effectiveSpacing: Dp,
    gridActions: GridActions,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = if (effectiveSpacing > 0.dp) Arrangement.spacedBy(effectiveSpacing) else Arrangement.Top
    ) {
        packedRows.forEach { fieldsInThisRow ->
            val firstField = fieldsInThisRow.firstOrNull()
            if (firstField != null && firstField.rowNr > 1) {
                val divider = trackingDividerMap[firstField.rowNr]
                if (divider != null) {
                    CockpitSectionDivider(
                        divider = divider,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.height(IntrinsicSize.Min),
                horizontalArrangement = if (effectiveSpacing > 0.dp) Arrangement.spacedBy(effectiveSpacing) else Arrangement.Start
            ) {
                fieldsInThisRow.forEach { fieldState ->
                    val effectiveWeight = if (fieldState.colWeight > 0f) fieldState.colWeight else 1.0f
                    Box(modifier = Modifier.weight(effectiveWeight).fillMaxHeight()) {
                        SensorFieldView(
                            fieldState = fieldState,
                            modifier = Modifier.fillMaxHeight(),
                            screenMode = screenMode,
                            isSelectedForMove = false,
                            shape = effectiveShape,
                            cardElevation = effectiveElevation,
                            border = effectiveBorder,
                            onStartMove = {},
                            onEdit = { gridActions.onEditField(fieldState) },
                            onDelete = {}
                        )
                    }
                }
            }
        }
    }
}

/**
 * High-visibility cockpit status HUD banner displayed when tracking is not recording
 * (READY, MANUAL_PAUSED, AUTO_PAUSED) (REQ-TRK-045, ATT-4856).
 */
@Composable
fun NonRecordingStatusBanner(
    status: CockpitStatus,
    onAction: () -> Unit,
    modifier: Modifier = Modifier
) {
    val containerColor = MaterialTheme.colorScheme.primaryContainer
    val contentColor = MaterialTheme.colorScheme.onPrimaryContainer
    val actionColor = MaterialTheme.colorScheme.primary
    val onActionColor = MaterialTheme.colorScheme.onPrimary
    val borderColor = MaterialTheme.colorScheme.primary

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        contentColor = contentColor,
        border = BorderStroke(1.5.dp, borderColor),
        tonalElevation = 6.dp,
        modifier = modifier
            .padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = status.icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(24.dp)
            )
            Text(
                text = stringResource(status.titleRes),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = contentColor
            )
            FilledTonalButton(
                onClick = onAction,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = actionColor,
                    contentColor = onActionColor
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier.height(36.dp)
            ) {
                Text(
                    text = stringResource(status.actionRes),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

/**
 * Legacy delegate for backwards compatibility (REQ-TRK-018 / ATT-45).
 */
@Deprecated("Use NonRecordingStatusBanner instead", ReplaceWith("NonRecordingStatusBanner(CockpitStatus.AUTO_PAUSED, onManualResume, modifier)"))
@Composable
fun AutoPauseHudBanner(
    onManualResume: () -> Unit,
    modifier: Modifier = Modifier
) {
    NonRecordingStatusBanner(
        status = CockpitStatus.AUTO_PAUSED,
        onAction = onManualResume,
        modifier = modifier
    )
}

/**
 * Banner displaying indirect tire pressure monitoring (iTPMS) alerts (REQ-TRK-050, ATT-4880).
 */
@Composable
fun TpmsAlertBanner(
    alert: WorkoutNavigationEvents.TpmsAlert,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val (containerColor, contentColor, borderColor) = when (alert.severity) {
        WorkoutNavigationEvents.TpmsAlertSeverity.CRITICAL -> {
            Triple(
                MaterialTheme.colorScheme.errorContainer,
                MaterialTheme.colorScheme.onErrorContainer,
                MaterialTheme.colorScheme.error
            )
        }
        WorkoutNavigationEvents.TpmsAlertSeverity.WARNING -> {
            Triple(
                if (isDark) DarkWarningContainer else LightWarningContainer,
                if (isDark) DarkOnWarningContainer else LightOnWarningContainer,
                if (isDark) DarkWarning else LightWarningBorder
            )
        }
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        contentColor = contentColor,
        border = BorderStroke(1.5.dp, borderColor),
        tonalElevation = 6.dp,
        modifier = modifier
            .padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Warning,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(24.dp)
            )
            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = alert.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = contentColor
                )
                Text(
                    text = alert.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = contentColor
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.itpms_alert_dismiss),
                    tint = contentColor,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

/**
 * Ambient navigation overlay displaying turn prompts, return navigation HUD, and fork decisions (REQ-UI-348 / ATT-3170).
 * Anchored at the top of the tracking tab across all views regardless of map presence.
 */
@Composable
fun NavigationHintsOverlay(
    state: TrackingScreenState,
    tuningConfig: TuningConfig,
    navigationState: TurnNavigationState,
    returnNavigationState: ReturnNavigationState,
    forkDecisionState: ForkDecisionState?,
    onDismissReturnNav: () -> Unit,
    onSelectForkRoute: (Long) -> Unit,
    onDismissFork: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (state.showNavigationHints) {
        Column(
            modifier = modifier.fillMaxWidth()
        ) {
            TurnPromptBanner(
                navigationState = navigationState,
                promptsEnabled = state.showNavigationHints && tuningConfig.turnPromptsEnabled,
                dismissDurationSec = tuningConfig.navigationCueDismissDurationSec
            )

            ReturnNavigationHud(
                navigationState = returnNavigationState,
                onDismiss = onDismissReturnNav
            )

            ForkDecisionCard(
                decisionState = forkDecisionState,
                onRouteSelected = onSelectForkRoute,
                onDismiss = onDismissFork,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
        }
    }
}

@Composable
private fun TrackingMapSlot(
    mapStateFlow: StateFlow<TrackingMapState>?,
    fallbackMapState: TrackingMapState,
    currentLocationFlow: StateFlow<LatLng?>,
    modifier: Modifier,
    isTabActive: Boolean,
    savedMapCameraStateProvider: (() -> SavedMapCameraState?)? = null,
    onSaveMapCameraState: ((SavedMapCameraState) -> Unit)? = null
) {
    if (mapStateFlow != null) {
        TrackingMapContainer(
            mapStateFlow, currentLocationFlow, modifier, isTabActive,
            savedMapCameraStateProvider, onSaveMapCameraState
        )
    } else {
        TrackingMapContainer(
            fallbackMapState, currentLocationFlow, modifier, isTabActive,
            savedMapCameraStateProvider, onSaveMapCameraState
        )
    }
}

/**
 * Flow-collecting recomposition barrier for the live tracking map (`REQ-UI-326`, `REQ-UI-2793`).
 */
@Composable
fun TrackingMapContainer(
    mapStateFlow: StateFlow<TrackingMapState>,
    currentLocationFlow: StateFlow<LatLng?>,
    modifier: Modifier = Modifier,
    isTabActive: Boolean = true,
    savedMapCameraStateProvider: (() -> SavedMapCameraState?)? = null,
    onSaveMapCameraState: ((SavedMapCameraState) -> Unit)? = null
) {
    val mapState by mapStateFlow.collectAsStateWithLifecycle(minActiveState = Lifecycle.State.STARTED)
    TrackingMapContainer(
        mapState, currentLocationFlow, modifier, isTabActive, savedMapCameraStateProvider, onSaveMapCameraState
    )
}

/**
 * Isolated recomposition barrier for the live tracking map.
 * Because [mapState] is @Immutable, the Compose runtime skips this composable
 * whenever parent recompositions are driven solely by sensor grid telemetry updates (REQ-UI-326 / ATT-2944).
 */
@Composable
fun TrackingMapContainer(
    mapState: TrackingMapState,
    currentLocationFlow: StateFlow<LatLng?>,
    modifier: Modifier = Modifier,
    isTabActive: Boolean = true,
    savedMapCameraStateProvider: (() -> SavedMapCameraState?)? = null,
    onSaveMapCameraState: ((SavedMapCameraState) -> Unit)? = null
) {
    if (mapState.showMap && isTabActive) {
        val mapContent: MapContentScope.() -> Unit = remember(
            mapState.mapTracks,
            mapState.mapSegments,
            mapState.activeLiveSegmentIds,
            mapState.mapRoutes,
            mapState.mapMarkers,
            mapState.currentTrack
        ) {
            {
                tracks(mapState.mapTracks)
                segments(mapState.mapSegments, mapState.activeLiveSegmentIds)
                routes(mapState.mapRoutes)
                markers(mapState.mapMarkers)
                liveTrack(mapState.currentTrack)
            }
        }

        Box(modifier = modifier) {
            ATrainingTrackerMap(
                zoomFocus = mapState.zoomFocus,
                userBearing = mapState.userBearing,
                userSpeed = mapState.userSpeed,
                bSportType = mapState.bSportType,
                currentLocationFlow = currentLocationFlow,
                modifier = Modifier.fillMaxSize(),
                savedCameraStateProvider = savedMapCameraStateProvider,
                onSaveCameraState = onSaveMapCameraState,
                content = mapContent
            )
            CockpitMapLayersButton(
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)
            )
        }
    }
}

/**
 * Interactive spatial toggle card for tracking cockpit HUD elements and bottom sheets (REQ-UI-275).
 * Adheres strictly to Rule 23 UI Consistency tokens: 12.dp rounded corners, 8.dp status badge,
 * primaryContainer active state, and domain semantic accents.
 */
@Composable
fun SpatialCockpitToggleCard(
    title: String,
    isActive: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    accentColor: Color? = null
) {
    val containerColor = if (isActive) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val contentColor = if (isActive) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val borderStroke = when {
        isActive && accentColor != null -> BorderStroke(1.5.dp, accentColor)
        !isActive -> BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
        else -> null
    }

    Surface(
        onClick = { onToggle(!isActive) },
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        contentColor = contentColor,
        border = borderStroke,
        tonalElevation = if (isActive) 2.dp else 0.dp,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f, fill = false),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accentColor ?: contentColor,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f, fill = false)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (subtitle != null) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = contentColor.copy(alpha = 0.8f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (isActive) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                } else {
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.12f)
                },
                modifier = Modifier.padding(start = 6.dp)
            ) {
                Text(
                    text = if (isActive) {
                        stringResource(R.string.config_tracking__wysiwyg_active)
                    } else {
                        stringResource(R.string.config_tracking__wysiwyg_hidden)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = if (isActive) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outline
                    },
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
    }
}

/**
 * Zero-Look Double-Tap gesture detector for the Cockpit sensor grid (REQ-UI-421.3).
 * Evaluates pointer events in PointerEventPass.Main without consuming initial pointer down events,
 * strictly preserving screen wakefulness in BatterySaverController (PointerEventPass.Initial),
 * vertical sensor grid scrolling, and horizontal tab swiping in HorizontalPager.
 */
internal fun Modifier.detectCockpitDoubleTap(
    enabled: Boolean,
    onDoubleTap: () -> Unit
): Modifier = if (!enabled) this else pointerInput(Unit) {
    var lastTapTime = 0L
    var lastTapPosition = Offset.Zero
    val doubleTapTimeout = viewConfiguration.doubleTapTimeoutMillis
    val doubleTapMinTime = 40L
    val touchSlop = viewConfiguration.touchSlop

    awaitPointerEventScope {
        while (true) {
            val down = awaitFirstDown(pass = PointerEventPass.Main, requireUnconsumed = false)
            val downTime = System.currentTimeMillis()
            val downPos = down.position
            var isDrag = false

            while (true) {
                val event = awaitPointerEvent(pass = PointerEventPass.Main)
                val pressed = event.changes.filter { it.pressed }
                if (pressed.isEmpty()) {
                    // All pointers up
                    val upTime = System.currentTimeMillis()
                    val upChange = event.changes.firstOrNull()
                    if (!isDrag && (upTime - downTime) < doubleTapTimeout) {
                        val isCloseToFirst = (downPos - lastTapPosition).getDistance() < touchSlop * 2
                        val isSecondTap = (upTime - lastTapTime) in doubleTapMinTime..doubleTapTimeout && isCloseToFirst

                        if (isSecondTap) {
                            upChange?.consume()
                            onDoubleTap()
                            lastTapTime = 0L
                            lastTapPosition = Offset.Zero
                        } else {
                            lastTapTime = upTime
                            lastTapPosition = downPos
                        }
                    } else {
                        lastTapTime = 0L
                    }
                    break
                }

                // Check if pointer moved beyond touch slop (indicating scroll/drag/swipe)
                val currentPos = pressed[0].position
                if ((currentPos - downPos).getDistance() > touchSlop) {
                    isDrag = true
                    lastTapTime = 0L
                }
            }
        }
    }
}

/**
 * Renders a horizontal section divider within the cockpit sensor grid (REQ-UI-411.4).
 *
 * When unlabeled, renders a prominent 2.5 dp stroke in [MaterialTheme.colorScheme.outline]
 * to ensure high contrast against dark/AMOLED backgrounds and clear differentiation from
 * adjacent 1 dp cell borders while riding.
 *
 * When labeled with an optional title, centers the uppercase text horizontally across the full row,
 * flanked symmetrically by left and right divider segments with equal weight (1f) and 2 dp thickness,
 * strictly forbidding asymmetric weights (Rule 49, Design Guidelines Sec 5.11).
 * Total vertical footprint is bounded by compact padding and a max 20 dp height constraint.
 *
 * @param divider Metadata representing the section divider, including optional title.
 * @param modifier Composable modifier for styling and layout positioning.
 */
@Composable
fun CockpitSectionDivider(
    divider: SectionDividerInfo,
    modifier: Modifier = Modifier
) {
    val title = divider.title?.trim()
    if (title.isNullOrEmpty()) {
        HorizontalDivider(
            modifier = modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            thickness = 2.5.dp,
            color = MaterialTheme.colorScheme.outline
        )
    } else {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .heightIn(max = 20.dp)
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HorizontalDivider(
                modifier = Modifier.weight(1f),
                thickness = 2.dp,
                color = MaterialTheme.colorScheme.outline
            )
            Text(
                text = title.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 6.dp)
            )
            HorizontalDivider(
                modifier = Modifier.weight(1f),
                thickness = 2.dp,
                color = MaterialTheme.colorScheme.outline
            )
        }
    }
}

@Composable
fun EditSectionDividerDialog(
    initialTitle: String?,
    onConfirm: (String?) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    var titleText by remember { mutableStateOf(initialTitle ?: "") }
    val presetChips = listOf(
        R.string.cockpit_section_divider_chip_power,
        R.string.cockpit_section_divider_chip_heart_rate,
        R.string.cockpit_section_divider_chip_lap,
        R.string.cockpit_section_divider_chip_pacing,
        R.string.cockpit_section_divider_chip_navigation,
        R.string.cockpit_section_divider_chip_total
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.cockpit_section_divider_dialog_title),
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = titleText,
                    onValueChange = { titleText = it },
                    label = { Text(stringResource(R.string.cockpit_section_divider_title_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = "Presets",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // Wrapping preset chips for fast tap-selection across narrow AlertDialog widths
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    presetChips.forEach { resId ->
                        val chipLabel = stringResource(resId)
                        FilterChip(
                            selected = titleText.equals(chipLabel, ignoreCase = true),
                            onClick = { titleText = chipLabel },
                            label = {
                                Text(
                                    text = chipLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(titleText.ifBlank { null }) }) {
                Text(stringResource(android.R.string.ok))
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Text(
                            text = stringResource(R.string.cockpit_section_divider_delete),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(android.R.string.cancel))
                }
            }
        }
    )
}

@Composable
private fun RowAdder(onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Icon(
            imageVector = Icons.Default.Add,
            contentDescription = stringResource(R.string.cd_add_row),
            tint = MaterialTheme.colorScheme.primary
        )
    }
}

@Composable
private fun ColAdder(onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.fillMaxHeight()) {
        Icon(
            imageVector = Icons.Default.Add,
            contentDescription = stringResource(R.string.cd_add_column),
            tint = MaterialTheme.colorScheme.primary
        )
    }
}

val dummyLocationFlow = kotlinx.coroutines.flow.MutableStateFlow(
    com.google.android.gms.maps.model.LatLng(48.8566, 2.3522) // Paris, for example
)
val dummySegmentsFlow = kotlinx.coroutines.flow.MutableStateFlow<List<LiveSegment>>(emptyList())

// Preview for Configuration Mode
@Preview(showBackground = true, name = "Config Mode")
@Composable
private fun SensorGridScreenConfigPreview() {
    val context = LocalContext.current
    ATrainingTrackerTheme {
        val previewFields = listOf(
            SensorFieldState(configHash = 1, sensorFieldId = 1, rowNr = 0, colNr = 0, viewSize = ViewSize.NORMAL, label = "Pace", value = "5:31", units = "/min", zoneColor = Color.Transparent, filterDescription = "GPS: 5s avg"),
            SensorFieldState(configHash = 2, sensorFieldId = 2, rowNr = 0, colNr = 1, viewSize = ViewSize.NORMAL, label = "Heart Rate", value = "145", units = "bpm", zoneColor = TTColor.Zone1, filterDescription = ""),
            SensorFieldState(configHash = 3, sensorFieldId = 3, rowNr = 1, colNr = 0, viewSize = ViewSize.NORMAL, label = "Distance", value = "10.3", units = "km", zoneColor = Color.Transparent, filterDescription = "")
        )
        val mockActions = object : GridActions {
            override fun onEditField(fieldState: SensorFieldState) {}
            override fun onDeleteField(fieldState: SensorFieldState) {}
            override fun onAddRow(beforeRow: Int) {}
            override fun onAddCol(atRow: Int, beforeCol: Int) {}
        }
        SensorGridScreen(
            state = TrackingScreenState(fields = previewFields),
            screenMode = ScreenMode.CONFIGURATION,
            gridActions = mockActions,
            currentLocationFlow = dummyLocationFlow,
            liveSegments = dummySegmentsFlow
        )
    }
}

// Preview for Tracking Mode
@Preview(showBackground = true, name = "Tracking Mode")
@Composable
private fun SensorGridScreenTrackingPreview() {
    val context = LocalContext.current
    ATrainingTrackerTheme {
        val previewFields = listOf(
            SensorFieldState(configHash = 1, sensorFieldId = 1, rowNr = 0, colNr = 0, viewSize = ViewSize.LARGE, label = "Pace", value = "5:31", units = "/min", zoneColor = Color.Transparent, filterDescription = "GPS: 5s avg"),
            SensorFieldState(configHash = 2, sensorFieldId = 2, rowNr = 0, colNr = 1, viewSize = ViewSize.LARGE, label = "Heart Rate", value = "145", zoneColor = TTColor.Zone1, units = "bpm", filterDescription = ""),
            SensorFieldState(configHash = 3, sensorFieldId = 3, rowNr = 1, colNr = 0, viewSize = ViewSize.NORMAL, label = "Distance", value = "10.3", units = "km", zoneColor = Color.Transparent, filterDescription = "")
        )
        val mockActions = object : GridActions {
            override fun onEditField(fieldState: SensorFieldState) {}
            override fun onDeleteField(fieldState: SensorFieldState) {}
            override fun onAddRow(beforeRow: Int) {}
            override fun onAddCol(atRow: Int, beforeCol: Int) {}
        }
        SensorGridScreen(
            state = TrackingScreenState(fields = previewFields),
            screenMode = ScreenMode.TRACKING,
            gridActions = mockActions,
            currentLocationFlow = dummyLocationFlow,
            liveSegments = dummySegmentsFlow
        )
    }
}

// Previews for Landscape Dual-Pane and Landscape Widescreen (REQ-TRK-040)
@Preview(showBackground = true, name = "Landscape Dual-Pane Light", widthDp = 840, heightDp = 390)
@Composable
private fun SensorGridScreenLandscapeDualPanePreview() {
    ATrainingTrackerTheme(darkTheme = false) {
        val previewFields = listOf(
            SensorFieldState(configHash = 1, sensorFieldId = 1, rowNr = 0, colNr = 0, viewSize = ViewSize.LARGE, label = "Speed", value = "28.4", units = "km/h", zoneColor = Color.Transparent, filterDescription = ""),
            SensorFieldState(configHash = 2, sensorFieldId = 2, rowNr = 0, colNr = 1, viewSize = ViewSize.LARGE, label = "Heart Rate", value = "152", units = "bpm", zoneColor = TTColor.Zone3, filterDescription = ""),
            SensorFieldState(configHash = 3, sensorFieldId = 3, rowNr = 1, colNr = 0, viewSize = ViewSize.LARGE, label = "Power", value = "245", units = "W", zoneColor = TTColor.Zone4, filterDescription = ""),
            SensorFieldState(configHash = 4, sensorFieldId = 4, rowNr = 1, colNr = 1, viewSize = ViewSize.LARGE, label = "Cadence", value = "88", units = "rpm", zoneColor = Color.Transparent, filterDescription = "")
        )
        val mockActions = object : GridActions {
            override fun onEditField(fieldState: SensorFieldState) {}
            override fun onDeleteField(fieldState: SensorFieldState) {}
            override fun onAddRow(beforeRow: Int) {}
            override fun onAddCol(atRow: Int, beforeCol: Int) {}
        }
        SensorGridScreen(
            state = TrackingScreenState(
                fields = previewFields,
                showMap = true,
                mapState = TrackingMapState(showMap = true)
            ),
            screenMode = ScreenMode.TRACKING,
            gridActions = mockActions,
            currentLocationFlow = dummyLocationFlow,
            liveSegments = dummySegmentsFlow
        )
    }
}

@Preview(showBackground = true, name = "Landscape Dual-Pane Dark", widthDp = 840, heightDp = 390)
@Composable
private fun SensorGridScreenLandscapeDualPaneDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true) {
        val previewFields = listOf(
            SensorFieldState(configHash = 1, sensorFieldId = 1, rowNr = 0, colNr = 0, viewSize = ViewSize.LARGE, label = "Speed", value = "28.4", units = "km/h", zoneColor = Color.Transparent, filterDescription = ""),
            SensorFieldState(configHash = 2, sensorFieldId = 2, rowNr = 0, colNr = 1, viewSize = ViewSize.LARGE, label = "Heart Rate", value = "152", units = "bpm", zoneColor = TTColor.Zone3, filterDescription = "")
        )
        val mockActions = object : GridActions {
            override fun onEditField(fieldState: SensorFieldState) {}
            override fun onDeleteField(fieldState: SensorFieldState) {}
            override fun onAddRow(beforeRow: Int) {}
            override fun onAddCol(atRow: Int, beforeCol: Int) {}
        }
        SensorGridScreen(
            state = TrackingScreenState(
                fields = previewFields,
                showMap = true,
                mapState = TrackingMapState(showMap = true)
            ),
            screenMode = ScreenMode.TRACKING,
            gridActions = mockActions,
            currentLocationFlow = dummyLocationFlow,
            liveSegments = dummySegmentsFlow
        )
    }
}

@Preview(showBackground = true, name = "Landscape Widescreen Light", widthDp = 840, heightDp = 390)
@Composable
private fun SensorGridScreenLandscapeWidescreenPreview() {
    ATrainingTrackerTheme(darkTheme = false) {
        val previewFields = listOf(
            SensorFieldState(configHash = 1, sensorFieldId = 1, rowNr = 0, colNr = 0, viewSize = ViewSize.LARGE, label = "Speed", value = "32.1", units = "km/h", zoneColor = Color.Transparent, filterDescription = ""),
            SensorFieldState(configHash = 2, sensorFieldId = 2, rowNr = 1, colNr = 0, viewSize = ViewSize.LARGE, label = "Power", value = "280", units = "W", zoneColor = TTColor.Zone4, filterDescription = "")
        )
        val mockActions = object : GridActions {
            override fun onEditField(fieldState: SensorFieldState) {}
            override fun onDeleteField(fieldState: SensorFieldState) {}
            override fun onAddRow(beforeRow: Int) {}
            override fun onAddCol(atRow: Int, beforeCol: Int) {}
        }
        SensorGridScreen(
            state = TrackingScreenState(
                fields = previewFields,
                showMap = false,
                mapState = TrackingMapState(showMap = false)
            ),
            screenMode = ScreenMode.TRACKING,
            gridActions = mockActions,
            currentLocationFlow = dummyLocationFlow,
            liveSegments = dummySegmentsFlow
        )
    }
}

@Preview(showBackground = true, name = "Landscape Widescreen Dark", widthDp = 840, heightDp = 390)
@Composable
private fun SensorGridScreenLandscapeWidescreenDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true) {
        val previewFields = listOf(
            SensorFieldState(configHash = 1, sensorFieldId = 1, rowNr = 0, colNr = 0, viewSize = ViewSize.LARGE, label = "Speed", value = "32.1", units = "km/h", zoneColor = Color.Transparent, filterDescription = ""),
            SensorFieldState(configHash = 2, sensorFieldId = 2, rowNr = 1, colNr = 0, viewSize = ViewSize.LARGE, label = "Power", value = "280", units = "W", zoneColor = TTColor.Zone4, filterDescription = "")
        )
        val mockActions = object : GridActions {
            override fun onEditField(fieldState: SensorFieldState) {}
            override fun onDeleteField(fieldState: SensorFieldState) {}
            override fun onAddRow(beforeRow: Int) {}
            override fun onAddCol(atRow: Int, beforeCol: Int) {}
        }
        SensorGridScreen(
            state = TrackingScreenState(
                fields = previewFields,
                showMap = false,
                mapState = TrackingMapState(showMap = false)
            ),
            screenMode = ScreenMode.TRACKING,
            gridActions = mockActions,
            currentLocationFlow = dummyLocationFlow,
            liveSegments = dummySegmentsFlow
        )
    }
}