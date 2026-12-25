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

import android.content.SharedPreferences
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Bottom sheet composable for configuring Strava integration, synchronizations, and selective upload settings.
 *
 * Architectural Role:
 * - Replaces the legacy full-screen [StravaUploadFragment] outlier with an [AppBottomSheetContent] dialog.
 * - Provides connection controls (OAuth initiation, disconnection, and loading indicator) using authentic brand assets.
 * - Provides manual synchronization triggers for Strava equipment and routes with formatted timestamp summaries.
 * - Provides interactive toggles for selective telemetry upload (GPS, Altitude, Heart Rate, Power, Cadence).
 * - Integrates standard [AppDialogActions.SaveCancel] to stage selective upload preference changes transactionally.
 *
 * @param onDismiss Callback invoked to dismiss the modal bottom sheet dialog.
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

    var isConnected by remember { mutableStateOf(TrainingApplication.getStravaAccessToken() != null) }
    val authState by StravaAuthRepository.getInstance().authState.collectAsState()

    var equipmentLastUpdate by remember {
        mutableStateOf(TrainingApplication.getLastUpdateTimeOfStravaEquipment())
    }
    var routesLastUpdate by remember {
        mutableStateOf(TrainingApplication.getLastUpdateTimeOfStravaRoutes())
    }
    var segmentsLastUpdate by remember {
        mutableStateOf(TrainingApplication.getLastUpdateTimeOfStravaSegments())
    }
    val isEquipmentSyncing by EquipmentRepository.isSyncing.collectAsState()
    var segmentsRepo by remember { mutableStateOf<SegmentsRepository?>(null) }
    var routesRepo by remember { mutableStateOf<RoutesRepository?>(null) }
    LaunchedEffect(appContext) {
        val (resolvedSegments, resolvedRoutes) = withContext(Dispatchers.IO) {
            SegmentsRepository.getInstance(appContext) to RoutesRepository.getInstance(appContext)
        }
        segmentsRepo = resolvedSegments
        routesRepo = resolvedRoutes
    }
    val idleSyncFlow = remember { MutableStateFlow(false) }
    val isSegmentsSyncing by (segmentsRepo?.isSyncing ?: idleSyncFlow).collectAsState()
    val isRoutesSyncing by (routesRepo?.isSyncing ?: idleSyncFlow).collectAsState()

    var uploadGps by remember {
        mutableStateOf(prefs.getBoolean("uploadStravaGPS", true))
    }
    var uploadAltitude by remember {
        mutableStateOf(prefs.getBoolean("uploadStravaAltitude", true))
    }
    var uploadHr by remember {
        mutableStateOf(prefs.getBoolean("uploadStravaHR", true))
    }
    var uploadPower by remember {
        mutableStateOf(prefs.getBoolean("uploadStravaPower", true))
    }
    var uploadCadence by remember {
        mutableStateOf(prefs.getBoolean("uploadStravaCadence", true))
    }
    var uploadRadarSummary by remember {
        mutableStateOf(TrainingApplication.uploadStravaRadarSummary())
    }
    var downloadStravaPhotos by remember {
        mutableStateOf(StravaPhotoPreferences.isDownloadEnabled(context))
    }
    var showDisconnectConfirmation by remember {
        mutableStateOf(false)
    }

    // Observer for SharedPreferences updates (e.g. sync timestamps, token changes)
    DisposableEffect(context) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when (key) {
                TrainingApplication.SP_LAST_UPDATE_TIME_OF_STRAVA_EQUIPMENT -> {
                    equipmentLastUpdate = TrainingApplication.getLastUpdateTimeOfStravaEquipment()
                }
                TrainingApplication.SP_LAST_UPDATE_TIME_OF_STRAVA_ROUTES -> {
                    routesLastUpdate = TrainingApplication.getLastUpdateTimeOfStravaRoutes()
                }
                TrainingApplication.SP_LAST_UPDATE_TIME_OF_STRAVA_SEGMENTS -> {
                    segmentsLastUpdate = TrainingApplication.getLastUpdateTimeOfStravaSegments()
                }
                TrainingApplication.SP_STRAVA_TOKEN -> {
                    isConnected = TrainingApplication.getStravaAccessToken() != null
                }
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose {
            prefs.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }

    // React to OAuth authentication completion
    LaunchedEffect(authState) {
        if (authState is StravaAuthState.Success) {
            if (!isEquipmentSyncing) {
                StravaEquipmentSynchronizeThread(appContext).start()
            }

            val resolvedSegments = segmentsRepo ?: withContext(Dispatchers.IO) {
                SegmentsRepository.getInstance(appContext)
            }.also { segmentsRepo = it }
            resolvedSegments.syncSegmentsAsync(BSportType.UNKNOWN)

            val resolvedRoutes = routesRepo ?: withContext(Dispatchers.IO) {
                RoutesRepository.getInstance(appContext)
            }.also { routesRepo = it }
            resolvedRoutes.syncRoutesFromStravaAsync()

            StravaSegmentsSyncWorker.schedule(appContext)
            StravaRoutesSyncWorker.schedule(appContext)
            StravaEquipmentSyncWorker.schedule(appContext)

            StravaAuthRepository.getInstance().resetState()
            isConnected = true
        }
    }

    AppBottomSheetContent(
        title = stringResource(R.string.Strava),
        iconPainter = painterResource(id = R.drawable.logo_square_strava),
        iconTint = Color.Unspecified,
        onDismissRequest = onDismiss,
        actions = {
            AppDialogActions.SaveCancel(
                onSave = {
                    prefs.edit()
                        .putBoolean("uploadStravaGPS", uploadGps)
                        .putBoolean("uploadStravaAltitude", uploadAltitude)
                        .putBoolean("uploadStravaHR", uploadHr)
                        .putBoolean("uploadStravaPower", uploadPower)
                        .putBoolean("uploadStravaCadence", uploadCadence)
                        .putBoolean("uploadStravaRadarSummary", uploadRadarSummary)
                        .putBoolean(StravaPhotoPreferences.SP_DOWNLOAD_STRAVA_PHOTOS, downloadStravaPhotos)
                        .apply()
                    if (isConnected) {
                        StravaSegmentsSyncWorker.schedule(appContext)
                        StravaRoutesSyncWorker.schedule(appContext)
                        StravaEquipmentSyncWorker.schedule(appContext)
                    }
                    onDismiss()
                },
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
            // Connection Status & Actions
            StravaConnectionHeader(
                isConnected = isConnected,
                isConnecting = authState is StravaAuthState.Loading,
                onConnectClick = {
                    StravaHelper.requestAccessToken(context)
                },
                onDisconnectClick = {
                    showDisconnectConfirmation = true
                }
            )

            if (showDisconnectConfirmation) {
                AlertDialog(
                    onDismissRequest = { showDisconnectConfirmation = false },
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp,
                    title = {
                        Text(text = stringResource(R.string.strava_disconnect_dialog_title))
                    },
                    text = {
                        Text(text = stringResource(R.string.strava_disconnect_dialog_message))
                    },
                    confirmButton = {
                        AppDialogActions.DestructiveConfirmButton(
                            onClick = {
                                showDisconnectConfirmation = false
                                StravaDataPurgeManager.purgeAllStravaData(appContext, alsoRevokeRemote = true) {
                                    isConnected = false
                                }
                                isConnected = false
                            },
                            text = stringResource(R.string.strava_disconnect_dialog_confirm)
                        )
                    },
                    dismissButton = {
                        TextButton(
                            onClick = { showDisconnectConfirmation = false }
                        ) {
                            Text(text = stringResource(R.string.Cancel))
                        }
                    }
                )
            }

            if (isConnected) {
                HorizontalDivider()

                // Manual Synchronization Actions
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
                        onClick = {
                            if (!isEquipmentSyncing) {
                                StravaEquipmentSynchronizeThread(appContext).start()
                            }
                        }
                    )

                    StravaManualSyncCard(
                        title = stringResource(R.string.updateStravaRoutes),
                        subtitle = if (isRoutesSyncing) {
                            stringResource(R.string.lastUpdateOfRoutesNow)
                        } else {
                            routesLastUpdate
                        },
                        isSyncing = isRoutesSyncing,
                        onClick = {
                            if (!isRoutesSyncing) {
                                val repo = routesRepo
                                if (repo != null) {
                                    repo.syncRoutesFromStravaAsync()
                                } else {
                                    coroutineScope.launch {
                                        val hydrated = withContext(Dispatchers.IO) {
                                            RoutesRepository.getInstance(appContext)
                                        }
                                        routesRepo = hydrated
                                        hydrated.syncRoutesFromStravaAsync()
                                    }
                                }
                            }
                        }
                    )

                    StravaManualSyncCard(
                        title = stringResource(R.string.updateStravaSegments),
                        subtitle = if (isSegmentsSyncing) {
                            stringResource(R.string.lastUpdateOfSegmentsNow)
                        } else {
                            segmentsLastUpdate
                        },
                        isSyncing = isSegmentsSyncing,
                        onClick = {
                            if (!isSegmentsSyncing) {
                                val repo = segmentsRepo
                                if (repo != null) {
                                    repo.syncSegmentsAsync(BSportType.UNKNOWN)
                                } else {
                                    coroutineScope.launch {
                                        val hydrated = withContext(Dispatchers.IO) {
                                            SegmentsRepository.getInstance(appContext)
                                        }
                                        segmentsRepo = hydrated
                                        hydrated.syncSegmentsAsync(BSportType.UNKNOWN)
                                    }
                                }
                            }
                        }
                    )
                }

                HorizontalDivider()

                // Selective Upload Configuration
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
                        checked = uploadGps,
                        onCheckedChange = { uploadGps = it }
                    )

                    SelectiveUploadToggleRow(
                        title = stringResource(R.string.uploadAltitude),
                        checked = uploadAltitude,
                        onCheckedChange = { uploadAltitude = it }
                    )

                    SelectiveUploadToggleRow(
                        title = stringResource(R.string.uploadHR),
                        checked = uploadHr,
                        onCheckedChange = { uploadHr = it }
                    )

                    SelectiveUploadToggleRow(
                        title = stringResource(R.string.uploadPower),
                        checked = uploadPower,
                        onCheckedChange = { uploadPower = it }
                    )

                    SelectiveUploadToggleRow(
                        title = stringResource(R.string.uploadCadence),
                        checked = uploadCadence,
                        onCheckedChange = { uploadCadence = it }
                    )

                    SelectiveUploadToggleRow(
                        title = stringResource(R.string.radar_strava_summary_title),
                        checked = uploadRadarSummary,
                        onCheckedChange = { uploadRadarSummary = it }
                    )
                }

                HorizontalDivider()

                // Activity Photos Download Configuration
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
                        onCheckedChange = { downloadStravaPhotos = it },
                        switchTestTag = "strava_download_photos_switch"
                    )
                }
            }
        }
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
                .scale(0.8f)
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
            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium
                )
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
