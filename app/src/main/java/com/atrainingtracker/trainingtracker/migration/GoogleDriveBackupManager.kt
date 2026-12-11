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

package com.atrainingtracker.trainingtracker.migration

import android.content.Context
import android.util.Log
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.cloud.googledrive.GoogleDriveAuthManager
import com.atrainingtracker.trainingtracker.cloud.googledrive.GoogleDriveClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Handles database backup upload and download specifically for Google Drive.
 * Files are stored under the app folder hierarchy `aTrainingTracker/Backups/`.
 */
object GoogleDriveBackupManager {
    private const val TAG = "GoogleDriveBackupManager"
    const val GOOGLE_DRIVE_BACKUP_FILENAME = "aTrainingTracker_backup.attbackup"
    val BACKUP_FOLDER_HIERARCHY = listOf("aTrainingTracker", "Backups")

    // Extensible client provider for dependency injection in unit tests
    var clientProvider: (Context) -> GoogleDriveClient = { context ->
        GoogleDriveClient(
            tokenProvider = { TrainingApplication.getGoogleDriveAuthToken() },
            tokenRefresher = { GoogleDriveAuthManager.refreshTokenSync(context.applicationContext ?: context).getOrNull() },
            accountProvider = { TrainingApplication.getGoogleDriveAccountEmail() }
        )
    }

    @androidx.annotation.VisibleForTesting
    fun resetForTesting() {
        clientProvider = { context ->
            GoogleDriveClient(
                tokenProvider = { TrainingApplication.getGoogleDriveAuthToken() },
                tokenRefresher = { GoogleDriveAuthManager.refreshTokenSync(context.applicationContext ?: context).getOrNull() },
                accountProvider = { TrainingApplication.getGoogleDriveAccountEmail() }
            )
        }
    }

    suspend fun uploadBackup(context: Context, backupFile: File): Boolean = withContext(Dispatchers.IO) {
        if (!TrainingApplication.uploadToGoogleDrive()) {
            Log.e(TAG, "No Google Drive credentials found or Google Drive disabled")
            return@withContext false
        }
        var token = TrainingApplication.getGoogleDriveAuthToken()
        if (token.isNullOrBlank()) {
            token = GoogleDriveAuthManager.refreshTokenSync(context.applicationContext ?: context).getOrNull()
        }
        if (token.isNullOrBlank()) {
            Log.e(TAG, "No Google Drive credentials found or Google Drive disabled")
            return@withContext false
        }

        if (!backupFile.exists()) {
            Log.e(TAG, "Backup file does not exist: ${backupFile.absolutePath}")
            return@withContext false
        }

        try {
            val client = clientProvider(context)
            val folderId = client.ensureFolderHierarchy(BACKUP_FOLDER_HIERARCHY)
            if (folderId == null) {
                Log.e(TAG, "Failed to resolve Google Drive folder hierarchy for backups")
                TrainingApplication.setGoogleDriveLastSyncStatus("FAILED")
                return@withContext false
            }

            var resolvedFolderId = folderId
            var success = client.uploadOrOverwriteFile(
                folderId = resolvedFolderId,
                fileName = GOOGLE_DRIVE_BACKUP_FILENAME,
                mimeType = "application/octet-stream",
                file = backupFile
            )

            // Bounded self-healing re-creation on HTTP 404 (REQ-DAT-030.3)
            if (!success && client.lastHttpCode == 404) {
                Log.w(TAG, "Backup upload returned HTTP 404 for folder $resolvedFolderId; attempting single self-healing re-creation...")
                client.evictFolder(resolvedFolderId)
                val recreatedFolderId = client.ensureFolderHierarchy(BACKUP_FOLDER_HIERARCHY)
                if (recreatedFolderId != null) {
                    resolvedFolderId = recreatedFolderId
                    success = client.uploadOrOverwriteFile(
                        folderId = resolvedFolderId,
                        fileName = GOOGLE_DRIVE_BACKUP_FILENAME,
                        mimeType = "application/octet-stream",
                        file = backupFile
                    )
                }
            }

            if (success) {
                TrainingApplication.setGoogleDriveLastSyncTimestamp(System.currentTimeMillis())
                TrainingApplication.setGoogleDriveLastSyncStatus("SUCCESS")
                Log.i(TAG, "Successfully uploaded backup to Google Drive")
                true
            } else {
                TrainingApplication.setGoogleDriveLastSyncStatus("FAILED")
                Log.e(TAG, "Failed to upload backup to Google Drive")
                false
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TrainingApplication.setGoogleDriveLastSyncStatus("FAILED")
            Log.e(TAG, "Error uploading backup to Google Drive", e)
            false
        }
    }

    suspend fun downloadBackup(context: Context, destinationFile: File): Boolean = withContext(Dispatchers.IO) {
        if (!TrainingApplication.uploadToGoogleDrive()) {
            Log.e(TAG, "No Google Drive credentials found or Google Drive disabled")
            return@withContext false
        }
        var token = TrainingApplication.getGoogleDriveAuthToken()
        if (token.isNullOrBlank()) {
            token = GoogleDriveAuthManager.refreshTokenSync(context.applicationContext ?: context).getOrNull()
        }
        if (token.isNullOrBlank()) {
            Log.e(TAG, "No Google Drive credentials found or Google Drive disabled")
            return@withContext false
        }

        try {
            val client = clientProvider(context)
            val folderId = client.resolveFolderHierarchy(BACKUP_FOLDER_HIERARCHY)
            if (folderId == null) {
                Log.e(TAG, "Google Drive backup folder hierarchy not found")
                return@withContext false
            }

            val success = client.downloadFile(folderId, GOOGLE_DRIVE_BACKUP_FILENAME, destinationFile)
            if (success) {
                Log.i(TAG, "Successfully downloaded backup from Google Drive")
                true
            } else {
                Log.e(TAG, "Failed to download backup from Google Drive")
                false
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Error downloading backup from Google Drive", e)
            false
        }
    }
}
