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

package com.atrainingtracker.trainingtracker.ui.settings.healthconnect

import android.content.Context
import android.content.res.Configuration
import android.os.RemoteException
import android.text.format.DateFormat
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectHrvImporter
import com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectManager
import com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectMorningCheckExporter
import com.atrainingtracker.trainingtracker.ui.components.core.AppBottomSheetContent
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.safePainterResource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.Date

private const val TAG = "HealthConnectSettings"
private const val HRV_BACKFILL_DAYS = 60
private const val DIVIDER_ALPHA = 0.5f

/**
 * Settings bottom sheet dialog for configuring Android Health Connect integration (`REQ-SET-103`)
 * and opening [HealthConnectRationaleSheet] directly (`REQ-SET-100.2`).
 *
 * @param onDismiss Callback invoked when the settings sheet is dismissed or saved.
 * @param onShowRationale Callback invoked when the user taps the Privacy & Data Usage action.
 */
@Composable
fun HealthConnectSettingsDialog(
    onDismiss: () -> Unit,
    onShowRationale: () -> Unit
) {
    val context = LocalContext.current
    val state = rememberHealthConnectDialogState()
    val lastSyncText = rememberLastSyncLabel(TrainingApplication.getHealthConnectLastSyncTimestamp())

    AppBottomSheetContent(
        title = stringResource(R.string.health_connect_title),
        iconPainter = safePainterResource(id = R.drawable.ic_health_connect, fallback = Icons.Default.Favorite),
        iconTint = Color.Unspecified,
        onDismissRequest = onDismiss,
        actions = {
            AppDialogActions.SaveCancel(
                onSave = {
                    state.savePreferences(context)
                    onDismiss()
                },
                onCancel = onDismiss,
                saveText = stringResource(R.string.save),
                saveEnabled = state.permissionsLoaded
            )
        }
    ) {
        HealthConnectSettingsBody(
            uiState = HealthConnectSettingsUiState(
                isAvailable = state.isAvailable,
                sdkStatus = state.sdkStatus,
                syncEnabled = state.syncEnabled,
                hasPermissions = state.hasPermissions,
                lastSyncText = lastSyncText,
                recoveryImportEnabled = state.recoveryImportEnabled,
                hasAnyRecoveryPermissions = state.hasAnyRecoveryPermissions,
                hasAllRecoveryPermissions = state.hasAllRecoveryPermissions,
                morningCheckExportEnabled = state.morningCheckExportEnabled,
                hasAllMorningCheckPermissions = state.hasAllMorningCheckPermissions
            ),
            onSyncCheckedChange = state::onSyncCheckedChange,
            onRequestSyncPermissions = state::requestSyncPermissions,
            onRecoveryImportCheckedChange = state::onRecoveryImportCheckedChange,
            onRequestRecoveryPermissions = state::requestRecoveryPermissions,
            onMorningCheckExportCheckedChange = state::onMorningCheckExportCheckedChange,
            onRequestMorningCheckPermissions = state::requestMorningCheckPermissions,
            onShowRationale = onShowRationale
        )
    }
}

internal data class HealthConnectSettingsUiState(
    val isAvailable: Boolean,
    val sdkStatus: Int,
    val syncEnabled: Boolean,
    val hasPermissions: Boolean,
    val lastSyncText: String,
    val recoveryImportEnabled: Boolean,
    val hasAnyRecoveryPermissions: Boolean,
    val hasAllRecoveryPermissions: Boolean,
    val morningCheckExportEnabled: Boolean,
    val hasAllMorningCheckPermissions: Boolean
)

private class HealthConnectDialogState(
    val isAvailable: Boolean,
    val sdkStatus: Int,
    initialMorningCheckExportEnabled: Boolean
) {
    private val initialRecoveryImportEnabled: Boolean = TrainingApplication.isHealthConnectHrvImportEnabled()
    private var initialGrantedRecoveryPermissions: Set<String> = emptySet()
    private var newlyGrantedRecoveryPermission: Boolean = false

    var syncEnabled by mutableStateOf(TrainingApplication.syncToHealthConnect())
    var hasPermissions by mutableStateOf(false)
    var recoveryImportEnabled by mutableStateOf(initialRecoveryImportEnabled)
    var hasAnyRecoveryPermissions by mutableStateOf(false)
    var hasAllRecoveryPermissions by mutableStateOf(false)
    var morningCheckExportEnabled by mutableStateOf(initialMorningCheckExportEnabled)
    var hasAnyMorningCheckPermissions by mutableStateOf(false)
    var hasAllMorningCheckPermissions by mutableStateOf(false)
    var permissionsLoaded by mutableStateOf(!isAvailable)

    var launchSyncPermissions: () -> Unit = {}
    var launchRecoveryPermissions: () -> Unit = {}
    var launchMorningCheckPermissions: () -> Unit = {}

    fun onSyncCheckedChange(checked: Boolean) {
        syncEnabled = checked
        if (checked && !hasPermissions) {
            launchSyncPermissions()
        }
    }

    fun requestSyncPermissions() {
        launchSyncPermissions()
    }

    fun onRecoveryImportCheckedChange(checked: Boolean) {
        recoveryImportEnabled = checked
        if (checked && !hasAllRecoveryPermissions) {
            launchRecoveryPermissions()
        }
    }

    fun requestRecoveryPermissions() {
        launchRecoveryPermissions()
    }

    fun applyLoadedRecoveryPermissions(grantedSubset: Set<String>) {
        initialGrantedRecoveryPermissions = grantedSubset
        hasAnyRecoveryPermissions = grantedSubset.isNotEmpty()
        hasAllRecoveryPermissions =
            grantedSubset.containsAll(HealthConnectManager.RECOVERY_READ_PERMISSIONS)
    }

    fun applyRecoveryPermissionResult(granted: Set<String>) {
        val grantedSubset = granted.intersect(HealthConnectManager.RECOVERY_READ_PERMISSIONS)
        if (grantedSubset.any { it !in initialGrantedRecoveryPermissions }) {
            newlyGrantedRecoveryPermission = true
        }
        hasAnyRecoveryPermissions = grantedSubset.isNotEmpty()
        hasAllRecoveryPermissions =
            grantedSubset.containsAll(HealthConnectManager.RECOVERY_READ_PERMISSIONS)
        if (!hasAnyRecoveryPermissions) {
            recoveryImportEnabled = false
        }
    }

    fun onMorningCheckExportCheckedChange(checked: Boolean) {
        morningCheckExportEnabled = checked
        if (checked && !hasAllMorningCheckPermissions) {
            launchMorningCheckPermissions()
        }
    }

    fun requestMorningCheckPermissions() {
        launchMorningCheckPermissions()
    }

    fun applyMorningCheckPermissionResult(granted: Set<String>) {
        val grantedSubset = granted.intersect(HealthConnectManager.MORNING_CHECK_WRITE_PERMISSIONS)
        hasAnyMorningCheckPermissions = grantedSubset.isNotEmpty()
        hasAllMorningCheckPermissions =
            grantedSubset.containsAll(HealthConnectManager.MORNING_CHECK_WRITE_PERMISSIONS)
        if (!hasAnyMorningCheckPermissions) {
            morningCheckExportEnabled = false
        }
    }

    fun resetPermissionsFailClosed() {
        hasPermissions = false
        hasAnyRecoveryPermissions = false
        hasAllRecoveryPermissions = false
        hasAnyMorningCheckPermissions = false
        hasAllMorningCheckPermissions = false
    }

    fun savePreferences(context: Context) {
        val appContext = context.applicationContext ?: context
        val effectiveSync = syncEnabled && isAvailable && hasPermissions
        val effectiveRecovery = recoveryImportEnabled && isAvailable && hasAnyRecoveryPermissions
        val effectiveMorningCheck =
            morningCheckExportEnabled && isAvailable && hasAnyMorningCheckPermissions

        TrainingApplication.setSyncToHealthConnect(effectiveSync)
        TrainingApplication.setHealthConnectHrvImportEnabled(effectiveRecovery)
        HealthConnectMorningCheckExporter.setEnabled(appContext, effectiveMorningCheck)

        if (effectiveRecovery && (!initialRecoveryImportEnabled || newlyGrantedRecoveryPermission)) {
            HealthConnectHrvImporter.launchRecentHrvBackfill(appContext, daysBack = HRV_BACKFILL_DAYS)
        }
    }
}

@Composable
private fun rememberHealthConnectDialogState(): HealthConnectDialogState {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isAvailable = remember { HealthConnectManager.isAvailable(context) }
    val sdkStatus = remember { HealthConnectManager.getSdkStatus(context) }
    val initialMorningExport = remember { HealthConnectMorningCheckExporter.isEnabled(context) }
    val state = remember(isAvailable, sdkStatus) {
        HealthConnectDialogState(isAvailable, sdkStatus, initialMorningExport)
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = PermissionController.createRequestPermissionResultContract()
    ) { granted ->
        state.hasPermissions = HealthConnectManager.REQUIRED_PERMISSIONS.all { it in granted }
        if (!state.hasPermissions) state.syncEnabled = false
    }
    val recoveryPermissionLauncher = rememberLauncherForActivityResult(
        contract = PermissionController.createRequestPermissionResultContract()
    ) { granted ->
        handleRecoveryPermissionCallback(context, scope, state, granted)
    }
    val morningCheckPermissionLauncher = rememberLauncherForActivityResult(
        contract = PermissionController.createRequestPermissionResultContract()
    ) { granted ->
        state.applyMorningCheckPermissionResult(granted)
    }

    state.launchSyncPermissions = { permissionLauncher.launch(HealthConnectManager.REQUIRED_PERMISSIONS) }
    state.launchRecoveryPermissions = {
        recoveryPermissionLauncher.launch(HealthConnectManager.RECOVERY_READ_PERMISSIONS)
    }
    state.launchMorningCheckPermissions = {
        morningCheckPermissionLauncher.launch(HealthConnectManager.MORNING_CHECK_WRITE_PERMISSIONS)
    }

    LaunchedEffect(Unit) {
        loadHealthConnectPermissionsSafely(context, isAvailable, state)
    }
    return state
}

private fun handleRecoveryPermissionCallback(
    context: Context,
    scope: CoroutineScope,
    state: HealthConnectDialogState,
    granted: Set<String>
) {
    val directSubset = granted.intersect(HealthConnectManager.RECOVERY_READ_PERMISSIONS)
    if (directSubset.isNotEmpty() || !state.isAvailable) {
        state.applyRecoveryPermissionResult(directSubset)
        return
    }
    // Dismissing/cancelling Health Connect's system sheet (RESULT_CANCELED) returns emptySet()
    // even when partial permissions remain granted; re-query authoritative granted set first.
    state.permissionsLoaded = false
    scope.launch {
        try {
            val effectiveGranted = queryRecoveryPermissionsSafely(context)
            state.applyRecoveryPermissionResult(effectiveGranted)
        } finally {
            state.permissionsLoaded = true
        }
    }
}

private suspend fun queryRecoveryPermissionsSafely(context: Context): Set<String> = try {
    HealthConnectManager.getGrantedRecoveryReadPermissions(context)
} catch (e: CancellationException) {
    throw e
} catch (e: SecurityException) {
    Log.w(TAG, "SecurityException re-querying Health Connect recovery permissions", e)
    emptySet()
} catch (e: RemoteException) {
    Log.w(TAG, "RemoteException re-querying Health Connect recovery permissions", e)
    emptySet()
} catch (e: IllegalStateException) {
    Log.w(TAG, "IllegalStateException re-querying Health Connect recovery permissions", e)
    emptySet()
}

private suspend fun loadHealthConnectPermissionsSafely(
    context: Context,
    isAvailable: Boolean,
    state: HealthConnectDialogState
) {
    try {
        if (isAvailable) {
            state.hasPermissions = HealthConnectManager.hasAllPermissions(context)
            state.applyLoadedRecoveryPermissions(
                HealthConnectManager.getGrantedRecoveryReadPermissions(context)
            )
            val grantedMorning = HealthConnectManager.getGrantedMorningCheckWritePermissions(context)
            state.hasAnyMorningCheckPermissions = grantedMorning.isNotEmpty()
            state.hasAllMorningCheckPermissions =
                grantedMorning.containsAll(HealthConnectManager.MORNING_CHECK_WRITE_PERMISSIONS)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: SecurityException) {
        Log.w(TAG, "SecurityException querying Health Connect permissions", e)
        state.resetPermissionsFailClosed()
    } catch (e: RemoteException) {
        Log.w(TAG, "RemoteException querying Health Connect permissions", e)
        state.resetPermissionsFailClosed()
    } catch (e: IllegalStateException) {
        Log.w(TAG, "IllegalStateException querying Health Connect permissions", e)
        state.resetPermissionsFailClosed()
    } finally {
        state.permissionsLoaded = true
    }
}

@Composable
private fun rememberLastSyncLabel(lastSyncTimestamp: Long): String {
    val context = LocalContext.current
    return if (lastSyncTimestamp > 0L) {
        val dateStr = DateFormat.getMediumDateFormat(context).format(Date(lastSyncTimestamp))
        val timeStr = DateFormat.getTimeFormat(context).format(Date(lastSyncTimestamp))
        stringResource(R.string.google_drive_last_sync, "$dateStr $timeStr")
    } else {
        stringResource(R.string.google_drive_never_synced)
    }
}

@Composable
internal fun HealthConnectSettingsBody(
    uiState: HealthConnectSettingsUiState,
    onSyncCheckedChange: (Boolean) -> Unit,
    onRequestSyncPermissions: () -> Unit,
    onRecoveryImportCheckedChange: (Boolean) -> Unit,
    onRequestRecoveryPermissions: () -> Unit,
    onMorningCheckExportCheckedChange: (Boolean) -> Unit,
    onRequestMorningCheckPermissions: () -> Unit,
    onShowRationale: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (!uiState.isAvailable) {
            HealthConnectUnavailableBanner(sdkStatus = uiState.sdkStatus)
        } else {
            HealthConnectWorkoutSyncSection(
                syncEnabled = uiState.syncEnabled,
                hasPermissions = uiState.hasPermissions,
                lastSyncText = uiState.lastSyncText,
                onCheckedChange = onSyncCheckedChange,
                onRequestPermissions = onRequestSyncPermissions
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = DIVIDER_ALPHA))
            HealthConnectRecoveryImportSection(
                recoveryImportEnabled = uiState.recoveryImportEnabled,
                hasAnyPermissions = uiState.hasAnyRecoveryPermissions,
                hasAllPermissions = uiState.hasAllRecoveryPermissions,
                onCheckedChange = onRecoveryImportCheckedChange,
                onRequestPermissions = onRequestRecoveryPermissions
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = DIVIDER_ALPHA))
            HealthConnectMorningCheckExportSection(
                exportEnabled = uiState.morningCheckExportEnabled,
                hasAllPermissions = uiState.hasAllMorningCheckPermissions,
                onCheckedChange = onMorningCheckExportCheckedChange,
                onRequestPermissions = onRequestMorningCheckPermissions
            )
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = DIVIDER_ALPHA))
        HealthConnectPrivacyRationaleButton(onShowRationale = onShowRationale)
    }
}

@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Composable
private fun HealthConnectSettingsBodyLightPreview() {
    ATrainingTrackerTheme {
        HealthConnectSettingsBody(
            uiState = HealthConnectSettingsUiState(
                isAvailable = true,
                sdkStatus = HealthConnectClient.SDK_AVAILABLE,
                syncEnabled = true,
                hasPermissions = true,
                lastSyncText = "Last synced: Today 10:00",
                recoveryImportEnabled = true,
                hasAnyRecoveryPermissions = true,
                hasAllRecoveryPermissions = false,
                morningCheckExportEnabled = true,
                hasAllMorningCheckPermissions = false
            ),
            onSyncCheckedChange = {},
            onRequestSyncPermissions = {},
            onRecoveryImportCheckedChange = {},
            onRequestRecoveryPermissions = {},
            onMorningCheckExportCheckedChange = {},
            onRequestMorningCheckPermissions = {},
            onShowRationale = {}
        )
    }
}

@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun HealthConnectSettingsBodyDarkPreview() {
    ATrainingTrackerTheme {
        HealthConnectSettingsBody(
            uiState = HealthConnectSettingsUiState(
                isAvailable = false,
                sdkStatus = HealthConnectClient.SDK_UNAVAILABLE,
                syncEnabled = false,
                hasPermissions = false,
                lastSyncText = "Never synced",
                recoveryImportEnabled = false,
                hasAnyRecoveryPermissions = false,
                hasAllRecoveryPermissions = false,
                morningCheckExportEnabled = false,
                hasAllMorningCheckPermissions = false
            ),
            onSyncCheckedChange = {},
            onRequestSyncPermissions = {},
            onRecoveryImportCheckedChange = {},
            onRequestRecoveryPermissions = {},
            onMorningCheckExportCheckedChange = {},
            onRequestMorningCheckPermissions = {},
            onShowRationale = {}
        )
    }
}

@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun HealthConnectSettingsBodyAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        HealthConnectSettingsBody(
            uiState = HealthConnectSettingsUiState(
                isAvailable = true,
                sdkStatus = HealthConnectClient.SDK_AVAILABLE,
                syncEnabled = true,
                hasPermissions = true,
                lastSyncText = "Last synced: Today 10:00",
                recoveryImportEnabled = true,
                hasAnyRecoveryPermissions = true,
                hasAllRecoveryPermissions = true,
                morningCheckExportEnabled = true,
                hasAllMorningCheckPermissions = true
            ),
            onSyncCheckedChange = {},
            onRequestSyncPermissions = {},
            onRecoveryImportCheckedChange = {},
            onRequestRecoveryPermissions = {},
            onMorningCheckExportCheckedChange = {},
            onRequestMorningCheckPermissions = {},
            onShowRationale = {}
        )
    }
}
