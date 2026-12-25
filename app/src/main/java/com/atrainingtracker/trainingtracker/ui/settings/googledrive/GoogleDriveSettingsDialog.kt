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

package com.atrainingtracker.trainingtracker.ui.settings.googledrive

import android.text.format.DateFormat
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.preference.PreferenceManager
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.cloud.googledrive.GoogleDriveAuthErrorResolver
import com.atrainingtracker.trainingtracker.cloud.googledrive.GoogleDriveAuthManager
import com.atrainingtracker.trainingtracker.exporter.ExportManager
import com.atrainingtracker.trainingtracker.migration.BackupWorker
import com.atrainingtracker.trainingtracker.ui.components.core.AppBottomSheetContent
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions
import com.atrainingtracker.trainingtracker.ui.settings.cloud.CloudDisconnectConfirmationDialog
import com.atrainingtracker.trainingtracker.ui.settings.cloud.CloudProviderSettingsContent
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Date

/**
 * Bottom sheet composable for configuring Google Drive cloud synchronization and automated backup settings.
 *
 * Architectural Role:
 * - Provides Google Drive cloud integration modal bottom sheet dialog.
 * - Integrates native Google Play Services Sign-In activity result launcher.
 * - Enforces least-privilege OAuth scope (drive.file) with real Bearer token acquisition.
 * - Integrates shared [CloudProviderSettingsContent] and [GoogleDriveConnectionHeader] per Rule 36 and Rule 62.
 * - Provides interactive toggles for automated workout export, database backup, backup interval, and Wi-Fi restriction.
 * - Displays last sync and last backup timestamps.
 * - Conditionally suppresses synchronization switches when disconnected, displaying an informative connect prompt.
 * - Integrates standard [AppDialogActions.SaveCancel] to stage preference changes transactionally.
 *
 * @param onDismiss Callback invoked to dismiss the modal bottom sheet dialog.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GoogleDriveSettingsDialog(
    onDismiss: () -> Unit
) {
    if (!GoogleDriveAuthManager.isSupported) {
        GoogleDriveUnavailableSheetContent(onDismiss = onDismiss)
        return
    }
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext ?: context }
    val coroutineScope = rememberCoroutineScope()
    val prefs = remember(appContext) { PreferenceManager.getDefaultSharedPreferences(appContext) }

    var isConnected by remember {
        mutableStateOf(
            TrainingApplication.uploadToGoogleDrive() &&
            (!TrainingApplication.getGoogleDriveAuthToken().isNullOrBlank() ||
             GoogleDriveAuthManager.hasSignedInAccount(context))
        )
    }
    var accountEmail by remember {
        mutableStateOf(
            TrainingApplication.getGoogleDriveAccountEmail()
                ?: GoogleDriveAuthManager.getSignedInAccountEmail(context)
        )
    }
    var uploadWorkouts by remember { mutableStateOf(TrainingApplication.uploadWorkoutsToGoogleDrive()) }
    var uploadBackup by remember { mutableStateOf(TrainingApplication.uploadBackupToGoogleDrive()) }
    var wifiOnly by remember { mutableStateOf(TrainingApplication.uploadToGoogleDriveOnlyOnWifi()) }
    var backupIntervalDays by remember {
        mutableStateOf(prefs.getString("backup_interval_days", "1") ?: "1")
    }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessageResId by remember { mutableStateOf<Int?>(null) }
    var showDisconnectConfirmation by remember { mutableStateOf(false) }

    val signInLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        isLoading = true
        errorMessageResId = null
        coroutineScope.launch {
            val signInResult = GoogleDriveAuthManager.handleSignInResult(context, result.data)
            signInResult.onSuccess { email ->
                isConnected = true
                accountEmail = email
                isLoading = false
                try {
                    withContext(Dispatchers.IO) {
                        ExportManager.recoverStuckGoogleDriveExports(appContext)
                    }
                } catch (e: Exception) {
                    e.rethrowIfCancellation()
                    Log.w("GoogleDriveSettings", "Failed recovering stuck exports on sign-in", e)
                }
            }.onFailure { ex ->
                isLoading = false
                errorMessageResId = GoogleDriveAuthErrorResolver.resolveErrorMessageResId(ex)
            }
        }
    }

    val lastSyncTimestamp = TrainingApplication.getGoogleDriveLastSyncTimestamp()
    val lastSyncText = if (lastSyncTimestamp > 0) {
        val dateStr = DateFormat.getMediumDateFormat(context).format(Date(lastSyncTimestamp))
        val timeStr = DateFormat.getTimeFormat(context).format(Date(lastSyncTimestamp))
        stringResource(R.string.google_drive_last_sync, "$dateStr $timeStr")
    } else {
        stringResource(R.string.google_drive_never_synced)
    }

    val lastBackupTimestamp = prefs.getLong("last_backup_timestamp", 0L)
    val lastBackupText = if (lastBackupTimestamp > 0L) {
        val dateStr = DateFormat.getMediumDateFormat(context).format(Date(lastBackupTimestamp))
        val timeStr = DateFormat.getTimeFormat(context).format(Date(lastBackupTimestamp))
        stringResource(R.string.last_backup, "$dateStr $timeStr")
    } else {
        stringResource(R.string.last_backup_never)
    }

    AppBottomSheetContent(
        title = stringResource(R.string.google_drive),
        iconPainter = painterResource(id = R.drawable.ic_google_drive),
        iconTint = Color.Unspecified,
        onDismissRequest = onDismiss,
        actions = {
            AppDialogActions.SaveCancel(
                onSave = {
                    TrainingApplication.setUploadWorkoutsToGoogleDrive(uploadWorkouts)
                    TrainingApplication.setUploadBackupToGoogleDrive(uploadBackup)
                    TrainingApplication.setUploadToGoogleDriveOnlyOnWifi(wifiOnly)
                    prefs.edit().apply {
                        putString("backup_interval_days", backupIntervalDays)
                        if (isConnected && uploadBackup) {
                            putBoolean("automated_backups", true)
                        }
                    }.apply()
                    BackupWorker.schedule(appContext)
                    if (isConnected) {
                        ExportManager.recoverStuckGoogleDriveExportsAsync(appContext)
                    }
                    onDismiss()
                },
                onCancel = onDismiss,
                saveText = stringResource(R.string.save)
            )
        }
    ) {
        CloudProviderSettingsContent(
            isConnected = isConnected,
            isLoading = isLoading,
            errorMessage = errorMessageResId?.let { stringResource(it) },
            header = {
                GoogleDriveConnectionHeader(
                    isConnected = isConnected,
                    accountEmail = accountEmail,
                    onConnectClick = {
                        errorMessageResId = null
                        val signInIntent = GoogleDriveAuthManager.getSignInIntent(context)
                        if (signInIntent != null) {
                            signInLauncher.launch(signInIntent)
                        } else {
                            errorMessageResId = R.string.google_drive_error_generic
                        }
                    },
                    onDisconnectClick = {
                        showDisconnectConfirmation = true
                    }
                )
            },
            connectPrompt = stringResource(R.string.google_drive_connect_prompt),
            uploadWorkouts = uploadWorkouts,
            onUploadWorkoutsChange = { uploadWorkouts = it },
            uploadWorkoutsSummary = stringResource(R.string.upload_workouts_to_google_drive_summary),
            uploadBackup = uploadBackup,
            onUploadBackupChange = { uploadBackup = it },
            uploadBackupSummary = stringResource(R.string.upload_backup_to_google_drive_summary),
            backupIntervalDays = backupIntervalDays,
            onBackupIntervalChange = { backupIntervalDays = it },
            wifiOnly = wifiOnly,
            onWifiOnlyChange = { wifiOnly = it },
            lastSyncText = lastSyncText,
            lastBackupText = lastBackupText
        )

        if (showDisconnectConfirmation) {
            CloudDisconnectConfirmationDialog(
                title = stringResource(R.string.google_drive_disconnect_dialog_title),
                message = stringResource(R.string.google_drive_disconnect_dialog_message),
                onConfirm = {
                    showDisconnectConfirmation = false
                    coroutineScope.launch {
                        isLoading = true
                        errorMessageResId = null
                        try {
                            GoogleDriveAuthManager.disconnect(appContext)
                            isConnected = false
                            accountEmail = null
                            BackupWorker.schedule(appContext)
                        } catch (e: Exception) {
                            e.rethrowIfCancellation()
                            Log.w("GoogleDriveSettings", "Failed disconnecting Google Drive", e)
                            errorMessageResId = GoogleDriveAuthErrorResolver.resolveErrorMessageResId(e)
                        } finally {
                            isLoading = false
                        }
                    }
                },
                onDismiss = { showDisconnectConfirmation = false }
            )
        }
    }
}

@Composable
private fun GoogleDriveUnavailableSheetContent(
    onDismiss: () -> Unit
) {
    AppBottomSheetContent(
        title = stringResource(R.string.google_drive),
        iconPainter = painterResource(id = R.drawable.ic_google_drive),
        iconTint = Color.Unspecified,
        onDismissRequest = onDismiss,
        actions = {
            AppDialogActions.Confirm(
                onConfirm = onDismiss,
                confirmText = stringResource(R.string.OK)
            )
        }
    ) {
        Text(
            text = stringResource(R.string.google_drive_unavailable_opensource),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
