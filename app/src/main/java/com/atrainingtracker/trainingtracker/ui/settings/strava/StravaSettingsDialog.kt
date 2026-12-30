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

package com.atrainingtracker.trainingtracker.ui.settings.strava

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.preference.PreferenceManager
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaAuthRepository
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaAuthState
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaDataPurgeManager
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaEquipmentSyncWorker
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaEquipmentSynchronizeThread
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaHelper
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaPhotoPreferences
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.routes.StravaRoutesSyncWorker
import com.atrainingtracker.trainingtracker.segments.SegmentsRepository
import com.atrainingtracker.trainingtracker.segments.StravaSegmentsSyncWorker
import com.atrainingtracker.trainingtracker.ui.components.core.AppBottomSheetContent
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val STRAVA_SWITCH_SCALE = 0.8f
private const val KEY_UPLOAD_STRAVA_GPS = "uploadStravaGPS"
private const val KEY_UPLOAD_STRAVA_ALTITUDE = "uploadStravaAltitude"
private const val KEY_UPLOAD_STRAVA_HR = "uploadStravaHR"
private const val KEY_UPLOAD_STRAVA_POWER = "uploadStravaPower"
private const val KEY_UPLOAD_STRAVA_CADENCE = "uploadStravaCadence"

private data class StravaUploadDraft(
    val uploadGps: Boolean = true,
    val uploadAltitude: Boolean = true,
    val uploadHr: Boolean = true,
    val uploadPower: Boolean = true,
    val uploadCadence: Boolean = true,
    val downloadStravaPhotos: Boolean = false
)

/**
 * Bottom sheet composable for configuring Strava integration, synchronizations, and selective upload settings
 * (`REQ-UI-488`, `REQ-EXP-050`, `REQ-SET-156.4`, `REQ-SET-159.1`, `REQ-RAD-007.1`).
 *
 * Note: `uploadStravaRadarSummary` is exclusively governed by `RadarSettingsSection` (`§3.2`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StravaSettingsDialog(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext ?: context }
    val coroutineScope = rememberCoroutineScope()
    val prefs = remember(appContext) { PreferenceManager.getDefaultSharedPreferences(appContext) }
    val authState by StravaAuthRepository.getInstance().authState.collectAsState()
    val syncState = rememberStravaSyncState(appContext = appContext, prefs = prefs)
    var uploadDraft by remember(prefs, context) { mutableStateOf(loadStravaUploadDraft(prefs, context)) }
    var showDisconnectConfirmation by remember { mutableStateOf(false) }

    HandleStravaAuthSuccess(
        authState = authState,
        appContext = appContext,
        isEquipmentSyncing = syncState.isEquipmentSyncing,
        segmentsRepo = syncState.segmentsRepo,
        routesRepo = syncState.routesRepo,
        onReposResolved = syncState::onReposResolved,
        onConnected = { syncState.isConnected = true }
    )

    StravaSettingsSheetHost(
        context = context,
        appContext = appContext,
        prefs = prefs,
        coroutineScope = coroutineScope,
        syncState = syncState,
        isConnecting = authState is StravaAuthState.Loading,
        uploadDraft = uploadDraft,
        onUploadDraftChange = { uploadDraft = it },
        onDisconnectClick = { showDisconnectConfirmation = true },
        onDismiss = onDismiss
    )

    if (showDisconnectConfirmation) {
        StravaDisconnectConfirmationDialog(
            onConfirm = {
                showDisconnectConfirmation = false
                StravaDataPurgeManager.purgeAllStravaData(appContext, alsoRevokeRemote = true) {
                    syncState.isConnected = false
                }
                syncState.isConnected = false
            },
            onDismiss = { showDisconnectConfirmation = false }
        )
    }
}

@Suppress("LongParameterList")
@Composable
private fun StravaSettingsSheetHost(
    context: Context,
    appContext: Context,
    prefs: android.content.SharedPreferences,
    coroutineScope: kotlinx.coroutines.CoroutineScope,
    syncState: StravaSyncUiState,
    isConnecting: Boolean,
    uploadDraft: StravaUploadDraft,
    onUploadDraftChange: (StravaUploadDraft) -> Unit,
    onDisconnectClick: () -> Unit,
    onDismiss: () -> Unit
) {
    StravaSettingsSheetBody(
        isConnected = syncState.isConnected,
        isConnecting = isConnecting,
        equipmentLastUpdate = syncState.equipmentLastUpdate,
        routesLastUpdate = syncState.routesLastUpdate,
        segmentsLastUpdate = syncState.segmentsLastUpdate,
        isEquipmentSyncing = syncState.isEquipmentSyncing,
        isRoutesSyncing = syncState.isRoutesSyncing,
        isSegmentsSyncing = syncState.isSegmentsSyncing,
        uploadDraft = uploadDraft,
        onUploadDraftChange = onUploadDraftChange,
        onConnectClick = { StravaHelper.requestAccessToken(context) },
        onDisconnectClick = onDisconnectClick,
        onSyncEquipment = {
            if (!syncState.isEquipmentSyncing) StravaEquipmentSynchronizeThread(appContext).start()
        },
        onSyncRoutes = {
            triggerRoutesSync(syncState.isRoutesSyncing, syncState.routesRepo, appContext, coroutineScope) {
                syncState.routesRepo = it
            }
        },
        onSyncSegments = {
            triggerSegmentsSync(syncState.isSegmentsSyncing, syncState.segmentsRepo, appContext, coroutineScope) {
                syncState.segmentsRepo = it
            }
        },
        onSave = {
            persistStravaDraft(prefs, uploadDraft, syncState.isConnected, appContext)
            onDismiss()
        },
        onDismiss = onDismiss
    )
}

private class StravaSyncMutableState {
    var isConnected by mutableStateOf(TrainingApplication.getStravaAccessToken() != null)
    var equipmentLastUpdate by mutableStateOf(TrainingApplication.getLastUpdateTimeOfStravaEquipment())
    var routesLastUpdate by mutableStateOf(TrainingApplication.getLastUpdateTimeOfStravaRoutes())
    var segmentsLastUpdate by mutableStateOf(TrainingApplication.getLastUpdateTimeOfStravaSegments())
    var segmentsRepo by mutableStateOf<SegmentsRepository?>(null)
    var routesRepo by mutableStateOf<RoutesRepository?>(null)

    fun onReposResolved(segments: SegmentsRepository, routes: RoutesRepository) {
        segmentsRepo = segments
        routesRepo = routes
    }
}

private class StravaSyncUiState(
    private val backing: StravaSyncMutableState,
    private val equipmentSyncingState: State<Boolean>,
    private val segmentsSyncingState: State<Boolean>,
    private val routesSyncingState: State<Boolean>
) {
    var isConnected: Boolean
        get() = backing.isConnected
        set(value) { backing.isConnected = value }
    val equipmentLastUpdate: String get() = backing.equipmentLastUpdate.orEmpty()
    val routesLastUpdate: String get() = backing.routesLastUpdate.orEmpty()
    val segmentsLastUpdate: String get() = backing.segmentsLastUpdate.orEmpty()
    var segmentsRepo: SegmentsRepository?
        get() = backing.segmentsRepo
        set(value) { backing.segmentsRepo = value }
    var routesRepo: RoutesRepository?
        get() = backing.routesRepo
        set(value) { backing.routesRepo = value }
    val isEquipmentSyncing: Boolean get() = equipmentSyncingState.value
    val isSegmentsSyncing: Boolean get() = segmentsSyncingState.value
    val isRoutesSyncing: Boolean get() = routesSyncingState.value

    fun onReposResolved(segments: SegmentsRepository, routes: RoutesRepository) {
        backing.onReposResolved(segments, routes)
    }
}

@Composable
private fun rememberStravaSyncState(appContext: Context, prefs: SharedPreferences): StravaSyncUiState {
    val backing = remember { StravaSyncMutableState() }
    val idleSyncFlow = remember { MutableStateFlow(false) }
    val equipmentSyncingState = EquipmentRepository.isSyncing.collectAsState()
    val segmentsSyncingState = (backing.segmentsRepo?.isSyncing ?: idleSyncFlow).collectAsState()
    val routesSyncingState = (backing.routesRepo?.isSyncing ?: idleSyncFlow).collectAsState()

    LaunchedEffect(appContext) {
        val (resolvedSegments, resolvedRoutes) = withContext(Dispatchers.IO) {
            SegmentsRepository.getInstance(appContext) to RoutesRepository.getInstance(appContext)
        }
        backing.onReposResolved(resolvedSegments, resolvedRoutes)
    }
    ObserveStravaPreferenceChanges(
        prefs = prefs,
        onEquipmentUpdate = { backing.equipmentLastUpdate = TrainingApplication.getLastUpdateTimeOfStravaEquipment() },
        onRoutesUpdate = { backing.routesLastUpdate = TrainingApplication.getLastUpdateTimeOfStravaRoutes() },
        onSegmentsUpdate = { backing.segmentsLastUpdate = TrainingApplication.getLastUpdateTimeOfStravaSegments() },
        onTokenChange = { backing.isConnected = TrainingApplication.getStravaAccessToken() != null }
    )
    return remember(backing, equipmentSyncingState, segmentsSyncingState, routesSyncingState) {
        StravaSyncUiState(backing, equipmentSyncingState, segmentsSyncingState, routesSyncingState)
    }
}

private fun loadStravaUploadDraft(prefs: SharedPreferences, context: Context): StravaUploadDraft =
    StravaUploadDraft(
        uploadGps = prefs.getBoolean(KEY_UPLOAD_STRAVA_GPS, true),
        uploadAltitude = prefs.getBoolean(KEY_UPLOAD_STRAVA_ALTITUDE, true),
        uploadHr = prefs.getBoolean(KEY_UPLOAD_STRAVA_HR, true),
        uploadPower = prefs.getBoolean(KEY_UPLOAD_STRAVA_POWER, true),
        uploadCadence = prefs.getBoolean(KEY_UPLOAD_STRAVA_CADENCE, true),
        downloadStravaPhotos = StravaPhotoPreferences.isDownloadEnabled(context)
    )

private fun persistStravaDraft(
    prefs: SharedPreferences,
    draft: StravaUploadDraft,
    isConnected: Boolean,
    appContext: Context
) {
    prefs.edit()
        .putBoolean(KEY_UPLOAD_STRAVA_GPS, draft.uploadGps)
        .putBoolean(KEY_UPLOAD_STRAVA_ALTITUDE, draft.uploadAltitude)
        .putBoolean(KEY_UPLOAD_STRAVA_HR, draft.uploadHr)
        .putBoolean(KEY_UPLOAD_STRAVA_POWER, draft.uploadPower)
        .putBoolean(KEY_UPLOAD_STRAVA_CADENCE, draft.uploadCadence)
        .putBoolean(StravaPhotoPreferences.SP_DOWNLOAD_STRAVA_PHOTOS, draft.downloadStravaPhotos)
        .apply()
    if (isConnected) {
        StravaSegmentsSyncWorker.schedule(appContext)
        StravaRoutesSyncWorker.schedule(appContext)
        StravaEquipmentSyncWorker.schedule(appContext)
    }
}

private fun triggerRoutesSync(
    isSyncing: Boolean,
    repo: RoutesRepository?,
    appContext: Context,
    scope: CoroutineScope,
    onHydrated: (RoutesRepository) -> Unit
) {
    if (isSyncing) return
    if (repo != null) {
        repo.syncRoutesFromStravaAsync()
    } else {
        scope.launch {
            val hydrated = withContext(Dispatchers.IO) { RoutesRepository.getInstance(appContext) }
            onHydrated(hydrated)
            hydrated.syncRoutesFromStravaAsync()
        }
    }
}

private fun triggerSegmentsSync(
    isSyncing: Boolean,
    repo: SegmentsRepository?,
    appContext: Context,
    scope: CoroutineScope,
    onHydrated: (SegmentsRepository) -> Unit
) {
    if (isSyncing) return
    if (repo != null) {
        repo.syncSegmentsAsync(BSportType.UNKNOWN)
    } else {
        scope.launch {
            val hydrated = withContext(Dispatchers.IO) { SegmentsRepository.getInstance(appContext) }
            onHydrated(hydrated)
            hydrated.syncSegmentsAsync(BSportType.UNKNOWN)
        }
    }
}

@Composable
private fun ObserveStravaPreferenceChanges(
    prefs: SharedPreferences,
    onEquipmentUpdate: () -> Unit,
    onRoutesUpdate: () -> Unit,
    onSegmentsUpdate: () -> Unit,
    onTokenChange: () -> Unit
) {
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when (key) {
                TrainingApplication.SP_LAST_UPDATE_TIME_OF_STRAVA_EQUIPMENT -> onEquipmentUpdate()
                TrainingApplication.SP_LAST_UPDATE_TIME_OF_STRAVA_ROUTES -> onRoutesUpdate()
                TrainingApplication.SP_LAST_UPDATE_TIME_OF_STRAVA_SEGMENTS -> onSegmentsUpdate()
                TrainingApplication.SP_STRAVA_TOKEN -> onTokenChange()
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
}

@Composable
private fun HandleStravaAuthSuccess(
    authState: StravaAuthState,
    appContext: Context,
    isEquipmentSyncing: Boolean,
    segmentsRepo: SegmentsRepository?,
    routesRepo: RoutesRepository?,
    onReposResolved: (SegmentsRepository, RoutesRepository) -> Unit,
    onConnected: () -> Unit
) {
    LaunchedEffect(authState) {
        if (authState is StravaAuthState.Success) {
            if (!isEquipmentSyncing) {
                StravaEquipmentSynchronizeThread(appContext).start()
            }
            val resolvedSegments = segmentsRepo ?: withContext(Dispatchers.IO) {
                SegmentsRepository.getInstance(appContext)
            }
            val resolvedRoutes = routesRepo ?: withContext(Dispatchers.IO) {
                RoutesRepository.getInstance(appContext)
            }
            onReposResolved(resolvedSegments, resolvedRoutes)
            resolvedSegments.syncSegmentsAsync(BSportType.UNKNOWN)
            resolvedRoutes.syncRoutesFromStravaAsync()
            StravaSegmentsSyncWorker.schedule(appContext)
            StravaRoutesSyncWorker.schedule(appContext)
            StravaEquipmentSyncWorker.schedule(appContext)
            StravaAuthRepository.getInstance().resetState()
            onConnected()
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun StravaSettingsSheetBody(
    isConnected: Boolean,
    isConnecting: Boolean,
    equipmentLastUpdate: String,
    routesLastUpdate: String,
    segmentsLastUpdate: String,
    isEquipmentSyncing: Boolean,
    isRoutesSyncing: Boolean,
    isSegmentsSyncing: Boolean,
    uploadDraft: StravaUploadDraft,
    onUploadDraftChange: (StravaUploadDraft) -> Unit,
    onConnectClick: () -> Unit,
    onDisconnectClick: () -> Unit,
    onSyncEquipment: () -> Unit,
    onSyncRoutes: () -> Unit,
    onSyncSegments: () -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit
) {
    AppBottomSheetContent(
        title = stringResource(R.string.Strava),
        iconPainter = painterResource(id = R.drawable.logo_square_strava),
        iconTint = Color.Unspecified,
        onDismissRequest = onDismiss,
        actions = {
            AppDialogActions.SaveCancel(
                onSave = onSave,
                onCancel = onDismiss,
                saveText = stringResource(R.string.save)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            StravaConnectionHeader(
                isConnected = isConnected,
                isConnecting = isConnecting,
                onConnectClick = onConnectClick,
                onDisconnectClick = onDisconnectClick
            )
            if (isConnected) {
                HorizontalDivider()
                StravaManualSyncSection(
                    equipmentLastUpdate = equipmentLastUpdate,
                    routesLastUpdate = routesLastUpdate,
                    segmentsLastUpdate = segmentsLastUpdate,
                    isEquipmentSyncing = isEquipmentSyncing,
                    isRoutesSyncing = isRoutesSyncing,
                    isSegmentsSyncing = isSegmentsSyncing,
                    onSyncEquipment = onSyncEquipment,
                    onSyncRoutes = onSyncRoutes,
                    onSyncSegments = onSyncSegments
                )
                HorizontalDivider()
                StravaSelectiveUploadSection(
                    draft = uploadDraft,
                    onDraftChange = onUploadDraftChange
                )
                HorizontalDivider()
                StravaPhotoDownloadSection(
                    downloadStravaPhotos = uploadDraft.downloadStravaPhotos,
                    onDownloadChange = { onUploadDraftChange(uploadDraft.copy(downloadStravaPhotos = it)) }
                )
            }
        }
    }
}

@Composable
private fun StravaDisconnectConfirmationDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        title = { Text(text = stringResource(R.string.strava_disconnect_dialog_title)) },
        text = { Text(text = stringResource(R.string.strava_disconnect_dialog_message)) },
        confirmButton = {
            AppDialogActions.DestructiveConfirmButton(
                onClick = onConfirm,
                text = stringResource(R.string.strava_disconnect_dialog_confirm)
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.Cancel))
            }
        }
    )
}

@Suppress("LongParameterList")
@Composable
private fun StravaManualSyncSection(
    equipmentLastUpdate: String,
    routesLastUpdate: String,
    segmentsLastUpdate: String,
    isEquipmentSyncing: Boolean,
    isRoutesSyncing: Boolean,
    isSegmentsSyncing: Boolean,
    onSyncEquipment: () -> Unit,
    onSyncRoutes: () -> Unit,
    onSyncSegments: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        StravaManualSyncCard(
            title = stringResource(R.string.updateStravaEquipment),
            subtitle = if (isEquipmentSyncing) {
                stringResource(R.string.lastUpdateOfEquipmentNow)
            } else {
                equipmentLastUpdate
            },
            isSyncing = isEquipmentSyncing,
            onClick = onSyncEquipment
        )
        StravaManualSyncCard(
            title = stringResource(R.string.updateStravaRoutes),
            subtitle = if (isRoutesSyncing) {
                stringResource(R.string.lastUpdateOfRoutesNow)
            } else {
                routesLastUpdate
            },
            isSyncing = isRoutesSyncing,
            onClick = onSyncRoutes
        )
        StravaManualSyncCard(
            title = stringResource(R.string.updateStravaSegments),
            subtitle = if (isSegmentsSyncing) {
                stringResource(R.string.lastUpdateOfSegmentsNow)
            } else {
                segmentsLastUpdate
            },
            isSyncing = isSegmentsSyncing,
            onClick = onSyncSegments
        )
    }
}

@Composable
private fun StravaSelectiveUploadSection(
    draft: StravaUploadDraft,
    onDraftChange: (StravaUploadDraft) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = stringResource(R.string.selectiveUpload),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary
        )
        SelectiveUploadToggleRow(
            title = stringResource(R.string.uploadGPS),
            checked = draft.uploadGps,
            onCheckedChange = { onDraftChange(draft.copy(uploadGps = it)) }
        )
        SelectiveUploadToggleRow(
            title = stringResource(R.string.uploadAltitude),
            checked = draft.uploadAltitude,
            onCheckedChange = { onDraftChange(draft.copy(uploadAltitude = it)) }
        )
        SelectiveUploadToggleRow(
            title = stringResource(R.string.uploadHR),
            checked = draft.uploadHr,
            onCheckedChange = { onDraftChange(draft.copy(uploadHr = it)) }
        )
        SelectiveUploadToggleRow(
            title = stringResource(R.string.uploadPower),
            checked = draft.uploadPower,
            onCheckedChange = { onDraftChange(draft.copy(uploadPower = it)) }
        )
        SelectiveUploadToggleRow(
            title = stringResource(R.string.uploadCadence),
            checked = draft.uploadCadence,
            onCheckedChange = { onDraftChange(draft.copy(uploadCadence = it)) }
        )
    }
}

@Composable
private fun StravaPhotoDownloadSection(
    downloadStravaPhotos: Boolean,
    onDownloadChange: (Boolean) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = stringResource(R.string.strava_activity_photos_section),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary
        )
        SelectiveUploadToggleRow(
            title = stringResource(R.string.strava_download_photos_title),
            subtitle = stringResource(R.string.strava_download_photos_desc),
            checked = downloadStravaPhotos,
            onCheckedChange = onDownloadChange,
            switchTestTag = "strava_download_photos_switch"
        )
    }
}

@Composable
private fun SelectiveUploadToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    switchTestTag: String? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 16.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier
                .scale(STRAVA_SWITCH_SCALE)
                .then(if (switchTestTag != null) Modifier.testTag(switchTestTag) else Modifier)
        )
    }
}

@Composable
private fun StravaManualSyncCard(
    title: String,
    subtitle: String,
    isSyncing: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedCard(
        onClick = onClick,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            if (isSyncing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary
                )
            } else {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Preview(name = "StravaSettingsDialog Connected - Light", showBackground = true)
@Preview(
    name = "StravaSettingsDialog Connected - Dark",
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    showBackground = true
)
@Composable
private fun StravaSettingsDialogPreview() {
    ATrainingTrackerTheme {
        Surface {
            StravaSettingsSheetBody(
                isConnected = true,
                isConnecting = false,
                equipmentLastUpdate = "2026-12-29",
                routesLastUpdate = "2026-12-29",
                segmentsLastUpdate = "2026-12-29",
                isEquipmentSyncing = false,
                isRoutesSyncing = false,
                isSegmentsSyncing = false,
                uploadDraft = StravaUploadDraft(),
                onUploadDraftChange = {},
                onConnectClick = {},
                onDisconnectClick = {},
                onSyncEquipment = {},
                onSyncRoutes = {},
                onSyncSegments = {},
                onSave = {},
                onDismiss = {}
            )
        }
    }
}
