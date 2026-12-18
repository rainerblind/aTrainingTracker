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

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CardElevation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atrainingtracker.trainingtracker.routes.ForkNavigationRepository
import com.atrainingtracker.trainingtracker.routes.ReturnNavigationRepository
import com.atrainingtracker.trainingtracker.routes.TurnByTurnNavigationRepository
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.ui.WorkoutNavigationEvents
import com.atrainingtracker.trainingtracker.ui.routes.ForkDecisionCard
import com.atrainingtracker.trainingtracker.ui.routes.ReturnNavigationHud
import com.atrainingtracker.trainingtracker.ui.routes.TurnPromptBanner
import com.atrainingtracker.trainingtracker.ui.tracking.ScreenMode
import com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldState
import com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldView
import kotlinx.coroutines.flow.StateFlow

/**
 * Isolated recomposition barrier for per-tile cockpit rendering (`REQ-UI-2800.11`, `ATT-10681`).
 *
 * When [fieldStateFlowProvider] is supplied (live `TrackingTabGridContent` path), this slot
 * collects strictly the single tile's `StateFlow<SensorFieldState>` so 1-Hz updates on one tile
 * trigger `0` recompositions on sibling tiles or parent `SensorGridScreen` chrome. When
 * [fieldStateFlowProvider] is `null` (direct `SensorGridScreen(state = ...)` callers and tests),
 * Compose skips this slot whenever the `@Immutable` [fieldState] is structurally unchanged.
 */
@Composable
internal fun SensorGridTileSlot(
    fieldState: SensorFieldState,
    fieldStateFlowProvider: ((Long, SensorFieldState) -> StateFlow<SensorFieldState>)?,
    screenMode: ScreenMode,
    isSelectedForMove: Boolean,
    shape: Shape,
    cardElevation: CardElevation,
    border: BorderStroke?,
    gridActions: GridActions,
    selectedFieldForMove: SensorFieldState? = null,
    modifier: Modifier = Modifier,
    onTileRecomposed: ((Long) -> Unit)? = null
) {
    val liveField = if (fieldStateFlowProvider != null) {
        val tileFlow = remember(fieldStateFlowProvider, fieldState.sensorFieldId) {
            fieldStateFlowProvider(fieldState.sensorFieldId, fieldState)
        }
        val collected by tileFlow.collectAsStateWithLifecycle(minActiveState = Lifecycle.State.STARTED)
        collected
    } else {
        fieldState
    }

    if (onTileRecomposed != null) {
        SideEffect { onTileRecomposed(liveField.sensorFieldId) }
    }

    val latestField by rememberUpdatedState(liveField)
    val latestSelected by rememberUpdatedState(selectedFieldForMove)
    val latestIsSelected by rememberUpdatedState(isSelectedForMove)
    val isConfig = screenMode == ScreenMode.CONFIGURATION
    val onStartMoveCallback = remember(gridActions, isConfig) {
        if (isConfig) ({ gridActions.onSelectFieldForMove(latestField) }) else ({})
    }
    val onEditCallback = remember(gridActions, isConfig) {
        {
            dispatchTileEditAction(
                isConfig = isConfig,
                gridActions = gridActions,
                field = latestField,
                selected = latestSelected,
                isSelectedForMove = latestIsSelected
            )
        }
    }
    val onDeleteCallback = remember(gridActions, isConfig) {
        if (isConfig) ({ gridActions.onDeleteField(latestField) }) else ({})
    }

    SensorFieldView(
        fieldState = liveField,
        modifier = modifier,
        screenMode = screenMode,
        isSelectedForMove = isSelectedForMove,
        shape = shape,
        cardElevation = cardElevation,
        border = border,
        onStartMove = onStartMoveCallback,
        onEdit = onEditCallback,
        onDelete = onDeleteCallback
    )
}

private fun dispatchTileEditAction(
    isConfig: Boolean,
    gridActions: GridActions,
    field: SensorFieldState,
    selected: SensorFieldState?,
    isSelectedForMove: Boolean
) {
    if (isConfig && selected != null) {
        if (isSelectedForMove) {
            gridActions.onCancelMove()
        } else {
            gridActions.onSwapFields(selected.sensorFieldId, field.sensorFieldId)
        }
    } else {
        gridActions.onEditField(field)
    }
}

/**
 * Isolated overlay host for turn prompts, return navigation HUD, and fork decisions (`REQ-UI-2800.11`).
 * Collects 1-Hz navigation flows strictly inside this overlay scope (and only when
 * [showNavigationHints] is enabled) so navigation countdowns never recompose `SensorGridScreen`.
 */
@Composable
internal fun NavigationHintsOverlayHost(
    showNavigationHints: Boolean,
    tuningConfig: TuningConfig,
    modifier: Modifier = Modifier
) {
    if (!showNavigationHints) return
    val context = LocalContext.current
    val navRepo = remember(context) { TurnByTurnNavigationRepository.getInstance(context) }
    val returnNavRepo = remember(context) { ReturnNavigationRepository.getInstance(context) }
    val forkNavRepo = remember(context) { ForkNavigationRepository.getInstance(context) }

    val navState by navRepo.navigationState.collectAsState()
    val returnNavState by returnNavRepo.navigationState.collectAsState()
    val forkDecisionState by forkNavRepo.forkDecisionState.collectAsState()

    Column(modifier = modifier.fillMaxWidth()) {
        TurnPromptBanner(
            navigationState = navState,
            promptsEnabled = tuningConfig.turnPromptsEnabled,
            dismissDurationSec = tuningConfig.navigationCueDismissDurationSec
        )
        ReturnNavigationHud(
            navigationState = returnNavState,
            onDismiss = { returnNavRepo.dismissHud() }
        )
        ForkDecisionCard(
            decisionState = forkDecisionState,
            onRouteSelected = { routeId -> forkNavRepo.selectRouteManually(routeId) },
            onDismiss = { forkNavRepo.dismissPrompt() },
            modifier = Modifier.align(Alignment.CenterHorizontally)
        )
    }
}

/**
 * Isolated overlay host for indirect TPMS alerts (`REQ-TRK-050`, `REQ-UI-2800.11`) so alert
 * emissions never invalidate the outer `SensorGridScreen`.
 */
@Composable
internal fun TpmsAlertBannerHost(
    hasTopOverlay: Boolean,
    modifier: Modifier = Modifier
) {
    val activeTpmsAlert by WorkoutNavigationEvents.tpmsAlert.collectAsState(initial = null)
    activeTpmsAlert?.let { alert ->
        TpmsAlertBanner(
            alert = alert,
            onDismiss = { WorkoutNavigationEvents.consumeTpmsAlert() },
            modifier = modifier.padding(top = if (hasTopOverlay) 72.dp else 8.dp)
        )
    }
}
