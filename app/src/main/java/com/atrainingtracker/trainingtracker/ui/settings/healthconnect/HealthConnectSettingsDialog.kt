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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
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
            isAvailable = state.isAvailable,
            sdkStatus = state.sdkStatus,
            syncEnabled = state.syncEnabled,
            hasPermissions = state.hasPermissions,
            lastSyncText = lastSyncText,
            hrvImportEnabled = state.hrvImportEnabled,
            hasHrvPermissions = state.hasHrvPermissions,
            morningCheckExportEnabled = state.morningCheckExportEnabled,
            hasAllMorningCheckPermissions = state.hasAllMorningCheckPermissions,
            onSyncCheckedChange = state::onSyncCheckedChange,
            onRequestSyncPermissions = state::requestSyncPermissions,
            onHrvCheckedChange = state::onHrvCheckedChange,
            onRequestHrvPermissions = state::requestHrvPermissions,
            onMorningCheckExportCheckedChange = state::onMorningCheckExportCheckedChange,
            onRequestMorningCheckPermissions = state::requestMorningCheckPermissions,
            onShowRationale = onShowRationale
        )
    }
}

private class HealthConnectDialogState(
    val isAvailable: Boolean,
    val sdkStatus: Int,
    initialMorningCheckExportEnabled: Boolean
) {
    private val initialHrvImportEnabled: Boolean = TrainingApplication.isHealthConnectHrvImportEnabled()

    var syncEnabled by mutableStateOf(TrainingApplication.syncToHealthConnect())
    var hasPermissions by mutableStateOf(false)
    var hrvImportEnabled by mutableStateOf(initialHrvImportEnabled)
    var hasHrvPermissions by mutableStateOf(false)
    var morningCheckExportEnabled by mutableStateOf(initialMorningCheckExportEnabled)
    var hasAnyMorningCheckPermissions by mutableStateOf(false)
    var hasAllMorningCheckPermissions by mutableStateOf(false)
    var permissionsLoaded by mutableStateOf(!isAvailable)

    var launchSyncPermissions: () -> Unit = {}
    var launchHrvPermissions: () -> Unit = {}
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

    fun onHrvCheckedChange(checked: Boolean) {
        hrvImportEnabled = checked
        if (checked && !hasHrvPermissions) {
            launchHrvPermissions()
        }
    }

    fun requestHrvPermissions() {
        launchHrvPermissions()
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
        hasHrvPermissions = false
        hasAnyMorningCheckPermissions = false
        hasAllMorningCheckPermissions = false
    }

    fun savePreferences(context: Context) {
        val appContext = context.applicationContext ?: context
        val effectiveSync = syncEnabled && isAvailable && hasPermissions
        val effectiveHrv = hrvImportEnabled && isAvailable && hasHrvPermissions
        val effectiveMorningCheck =
            morningCheckExportEnabled && isAvailable && hasAnyMorningCheckPermissions

        TrainingApplication.setSyncToHealthConnect(effectiveSync)
        TrainingApplication.setHealthConnectHrvImportEnabled(effectiveHrv)
        HealthConnectMorningCheckExporter.setEnabled(appContext, effectiveMorningCheck)

        if (effectiveHrv && !initialHrvImportEnabled) {
            HealthConnectHrvImporter.launchRecentHrvBackfill(appContext, daysBack = HRV_BACKFILL_DAYS)
        }
    }
}

@Composable
private fun rememberHealthConnectDialogState(): HealthConnectDialogState {
    val context = LocalContext.current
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
    val hrvPermissionLauncher = rememberLauncherForActivityResult(
        contract = PermissionController.createRequestPermissionResultContract()
    ) { granted ->
        state.hasHrvPermissions =
            HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class) in granted
        if (!state.hasHrvPermissions) {
            state.hrvImportEnabled = false
        }
    }
    val morningCheckPermissionLauncher = rememberLauncherForActivityResult(
        contract = PermissionController.createRequestPermissionResultContract()
    ) { granted ->
        state.applyMorningCheckPermissionResult(granted)
    }

    state.launchSyncPermissions = { permissionLauncher.launch(HealthConnectManager.REQUIRED_PERMISSIONS) }
    state.launchHrvPermissions = { hrvPermissionLauncher.launch(HealthConnectManager.HRV_READ_PERMISSIONS) }
    state.launchMorningCheckPermissions = {
        morningCheckPermissionLauncher.launch(HealthConnectManager.MORNING_CHECK_WRITE_PERMISSIONS)
    }

    LaunchedEffect(Unit) {
        loadHealthConnectPermissionsSafely(context, isAvailable, state)
    }
    return state
}

private suspend fun loadHealthConnectPermissionsSafely(
    context: Context,
    isAvailable: Boolean,
    state: HealthConnectDialogState
) {
    try {
        if (isAvailable) {
            state.hasPermissions = HealthConnectManager.hasAllPermissions(context)
            state.hasHrvPermissions = HealthConnectManager.hasHrvReadPermissions(context)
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

@Suppress("LongParameterList")
@Composable
internal fun HealthConnectSettingsBody(
    isAvailable: Boolean,
    sdkStatus: Int,
    syncEnabled: Boolean,
    hasPermissions: Boolean,
    lastSyncText: String,
    hrvImportEnabled: Boolean,
    hasHrvPermissions: Boolean,
    morningCheckExportEnabled: Boolean,
    hasAllMorningCheckPermissions: Boolean,
    onSyncCheckedChange: (Boolean) -> Unit,
    onRequestSyncPermissions: () -> Unit,
    onHrvCheckedChange: (Boolean) -> Unit,
    onRequestHrvPermissions: () -> Unit,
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
        if (!isAvailable) {
            HealthConnectUnavailableBanner(sdkStatus = sdkStatus)
        } else {
            HealthConnectWorkoutSyncSection(
                syncEnabled = syncEnabled,
                hasPermissions = hasPermissions,
                lastSyncText = lastSyncText,
                onCheckedChange = onSyncCheckedChange,
                onRequestPermissions = onRequestSyncPermissions
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = DIVIDER_ALPHA))
            HealthConnectHrvImportSection(
                hrvImportEnabled = hrvImportEnabled,
                hasHrvPermissions = hasHrvPermissions,
                onCheckedChange = onHrvCheckedChange,
                onRequestPermissions = onRequestHrvPermissions
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = DIVIDER_ALPHA))
            HealthConnectMorningCheckExportSection(
                exportEnabled = morningCheckExportEnabled,
                hasAllPermissions = hasAllMorningCheckPermissions,
                onCheckedChange = onMorningCheckExportCheckedChange,
                onRequestPermissions = onRequestMorningCheckPermissions
            )
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = DIVIDER_ALPHA))
        HealthConnectPrivacyRationaleButton(onShowRationale = onShowRationale)
    }
}

@Composable
private fun HealthConnectUnavailableBanner(sdkStatus: Int) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = if (sdkStatus == HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED) {
                stringResource(R.string.health_connect_update_required)
            } else {
                stringResource(R.string.health_connect_not_available)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Composable
private fun HealthConnectWorkoutSyncSection(
    syncEnabled: Boolean,
    hasPermissions: Boolean,
    lastSyncText: String,
    onCheckedChange: (Boolean) -> Unit,
    onRequestPermissions: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.health_connect_sync_title),
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = stringResource(R.string.health_connect_sync_summary),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = lastSyncText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = syncEnabled,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.semantics { testTag = "health_connect_sync_switch" }
        )
    }

    if (syncEnabled && !hasPermissions) {
        Text(
            text = stringResource(R.string.health_connect_permissions_needed),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error
        )
        Button(
            onClick = onRequestPermissions,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.health_connect_sync_title))
        }
    }
}

@Composable
private fun HealthConnectHrvImportSection(
    hrvImportEnabled: Boolean,
    hasHrvPermissions: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onRequestPermissions: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.health_connect_hrv_import_title),
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = stringResource(R.string.health_connect_hrv_import_summary),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = hrvImportEnabled,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.semantics { testTag = "health_connect_hrv_switch" }
        )
    }

    if (hrvImportEnabled && !hasHrvPermissions) {
        Text(
            text = stringResource(R.string.health_connect_hrv_permissions_needed),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error
        )
        Button(
            onClick = onRequestPermissions,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.health_connect_hrv_import_title))
        }
    }
}

@Composable
private fun HealthConnectMorningCheckExportSection(
    exportEnabled: Boolean,
    hasAllPermissions: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onRequestPermissions: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.health_connect_morning_check_export_title),
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = stringResource(R.string.health_connect_morning_check_export_summary),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = exportEnabled,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.semantics { testTag = "health_connect_morning_check_export_switch" }
        )
    }

    if (exportEnabled && !hasAllPermissions) {
        Text(
            text = stringResource(R.string.health_connect_morning_check_permissions_needed),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error
        )
        Button(
            onClick = onRequestPermissions,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { testTag = "health_connect_morning_check_permissions_button" }
        ) {
            Text(
                text = stringResource(R.string.health_connect_grant_permissions_cta),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun HealthConnectPrivacyRationaleButton(onShowRationale: () -> Unit) {
    OutlinedButton(
        onClick = onShowRationale,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .semantics { testTag = "health_connect_show_rationale_button" }
    ) {
        Icon(
            imageVector = Icons.Default.Shield,
            contentDescription = null,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.health_connect_privacy_info_cta),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Composable
private fun HealthConnectSettingsBodyLightPreview() {
    ATrainingTrackerTheme {
        HealthConnectSettingsBody(
            isAvailable = true,
            sdkStatus = HealthConnectClient.SDK_AVAILABLE,
            syncEnabled = true,
            hasPermissions = true,
            lastSyncText = "Last synced: Today 10:00",
            hrvImportEnabled = false,
            hasHrvPermissions = false,
            morningCheckExportEnabled = true,
            hasAllMorningCheckPermissions = false,
            onSyncCheckedChange = {},
            onRequestSyncPermissions = {},
            onHrvCheckedChange = {},
            onRequestHrvPermissions = {},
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
            isAvailable = false,
            sdkStatus = HealthConnectClient.SDK_UNAVAILABLE,
            syncEnabled = false,
            hasPermissions = false,
            lastSyncText = "Never synced",
            hrvImportEnabled = false,
            hasHrvPermissions = false,
            morningCheckExportEnabled = false,
            hasAllMorningCheckPermissions = false,
            onSyncCheckedChange = {},
            onRequestSyncPermissions = {},
            onHrvCheckedChange = {},
            onRequestHrvPermissions = {},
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
            isAvailable = true,
            sdkStatus = HealthConnectClient.SDK_AVAILABLE,
            syncEnabled = true,
            hasPermissions = true,
            lastSyncText = "Last synced: Today 10:00",
            hrvImportEnabled = true,
            hasHrvPermissions = true,
            morningCheckExportEnabled = true,
            hasAllMorningCheckPermissions = true,
            onSyncCheckedChange = {},
            onRequestSyncPermissions = {},
            onHrvCheckedChange = {},
            onRequestHrvPermissions = {},
            onMorningCheckExportCheckedChange = {},
            onRequestMorningCheckPermissions = {},
            onShowRationale = {}
        )
    }
}
