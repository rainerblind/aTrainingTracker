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
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.BuildConfig
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.dropbox.core.DbxRequestConfig
import com.dropbox.core.oauth.DbxCredential
import com.dropbox.core.v2.DbxClientV2
import com.dropbox.core.v2.files.CommitInfo
import com.dropbox.core.v2.files.UploadSessionCursor
import com.dropbox.core.v2.files.WriteMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/**
 * Handles backup operations specifically for Dropbox (`REQ-MIG-065.4`, `REQ-MIG-065.5`, `REQ-MIG-074`).
 */
object DropboxBackupManager {
    private const val TAG = "DropboxBackupManager"
    internal const val DROPBOX_BACKUP_PATH = "/Backups/aTrainingTracker_backup.attbackup"
    private const val PART_UUID_LENGTH = 8
    private const val BYTES_PER_KIB = 1024L
    private const val BYTES_PER_MIB = BYTES_PER_KIB * BYTES_PER_KIB
    internal const val DEFAULT_UPLOAD_CHUNK_SIZE_BYTES = 8L * BYTES_PER_MIB
    internal const val MAX_UPLOAD_CHUNK_SIZE_BYTES = 150L * BYTES_PER_MIB

    @VisibleForTesting
    internal var uploadChunkSizeBytes: Long = DEFAULT_UPLOAD_CHUNK_SIZE_BYTES

    @VisibleForTesting
    internal var clientProvider: (DbxCredential) -> DbxClientV2 = { credential ->
        DbxClientV2(DbxRequestConfig(BuildConfig.DROPBOX_APP_KEY), credential)
    }

    @VisibleForTesting
    fun resetForTesting() {
        uploadChunkSizeBytes = DEFAULT_UPLOAD_CHUNK_SIZE_BYTES
        clientProvider = { credential ->
            DbxClientV2(DbxRequestConfig(BuildConfig.DROPBOX_APP_KEY), credential)
        }
    }

    @VisibleForTesting
    internal fun computeUploadChunkSizes(totalSize: Long, chunkSizeBytes: Long): List<Long> {
        val effectiveChunk = chunkSizeBytes.coerceIn(1L, MAX_UPLOAD_CHUNK_SIZE_BYTES)
        return when {
            totalSize <= 0L -> emptyList()
            totalSize <= effectiveChunk -> listOf(totalSize)
            else -> {
                val chunkCount = ((totalSize + effectiveChunk - 1L) / effectiveChunk).toInt()
                val chunks = ArrayList<Long>(chunkCount)
                var remaining = totalSize
                while (remaining > effectiveChunk) {
                    chunks.add(effectiveChunk)
                    remaining -= effectiveChunk
                }
                if (remaining > 0L) {
                    chunks.add(remaining)
                }
                chunks
            }
        }
    }

    suspend fun uploadBackup(context: Context, backupFile: File): Boolean = withContext(Dispatchers.IO) {
        val credential = TrainingApplication.readDropboxCredential()
        if (credential == null) {
            Log.e(TAG, "No Dropbox credentials found")
            return@withContext false
        }

        val initialAccessToken = credential.accessToken
        val initialExpiresAt = credential.expiresAt
        val effectiveChunkSize = uploadChunkSizeBytes.coerceIn(1L, MAX_UPLOAD_CHUNK_SIZE_BYTES)
        try {
            val client = clientProvider(credential)
            val totalSize = backupFile.length()
            if (totalSize <= effectiveChunkSize) {
                FileInputStream(backupFile).use { inputStream ->
                    client.files().uploadBuilder(DROPBOX_BACKUP_PATH)
                        .withMode(WriteMode.OVERWRITE)
                        .uploadAndFinish(inputStream)
                }
            } else {
                uploadInSession(client, backupFile, totalSize, effectiveChunkSize)
            }
            TrainingApplication.setDropboxLastSyncTimestamp(System.currentTimeMillis())
            Log.i(TAG, "Successfully uploaded backup to Dropbox ($totalSize bytes)")
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to upload backup to Dropbox", e)
            false
        } finally {
            persistCredentialIfRefreshed(credential, initialAccessToken, initialExpiresAt)
        }
    }

    private suspend fun uploadInSession(
        client: DbxClientV2,
        backupFile: File,
        totalSize: Long,
        chunkSizeBytes: Long
    ) {
        val chunkSizes = computeUploadChunkSizes(totalSize, chunkSizeBytes)
        FileInputStream(backupFile).use { inputStream ->
            currentCoroutineContext().ensureActive()
            val firstChunk = chunkSizes.first()
            val sessionId = client.files().uploadSessionStart()
                .uploadAndFinish(inputStream, firstChunk)
                .sessionId
            var offset = firstChunk

            for (i in 1 until chunkSizes.lastIndex) {
                currentCoroutineContext().ensureActive()
                val appendSize = chunkSizes[i]
                val cursor = UploadSessionCursor(sessionId, offset)
                client.files().uploadSessionAppendV2(cursor)
                    .uploadAndFinish(inputStream, appendSize)
                offset += appendSize
            }

            currentCoroutineContext().ensureActive()
            val finalChunk = chunkSizes.last()
            val finishCursor = UploadSessionCursor(sessionId, offset)
            val commitInfo = CommitInfo.newBuilder(DROPBOX_BACKUP_PATH)
                .withMode(WriteMode.OVERWRITE)
                .build()
            client.files().uploadSessionFinish(finishCursor, commitInfo)
                .uploadAndFinish(inputStream, finalChunk)
        }
    }

    suspend fun downloadBackup(context: Context, destinationFile: File): Boolean = withContext(Dispatchers.IO) {
        val credential = TrainingApplication.readDropboxCredential()
        if (credential == null) {
            Log.e(TAG, "No Dropbox credentials found")
            return@withContext false
        }

        val initialAccessToken = credential.accessToken
        val initialExpiresAt = credential.expiresAt
        val parentDir = destinationFile.parentFile ?: File(".")
        if (!parentDir.exists()) parentDir.mkdirs()
        val partToken = UUID.randomUUID().toString().take(PART_UUID_LENGTH)
        val tempFile = File(parentDir, "${destinationFile.name}.part_${System.currentTimeMillis()}_$partToken")
        var completed = false

        try {
            val client = clientProvider(credential)
            val expectedSize = client.files().download(DROPBOX_BACKUP_PATH).use { downloader ->
                FileOutputStream(tempFile).use { fos ->
                    downloader.download(fos)
                    fos.fd.sync()
                }
                downloader.result?.size ?: -1L
            }
            if (expectedSize > 0L && tempFile.length() != expectedSize) {
                Log.e(TAG, "Incomplete Dropbox download: expected $expectedSize bytes, wrote ${tempFile.length()}")
                return@withContext false
            }
            moveAtomically(tempFile, destinationFile)
            completed = true
            Log.i(TAG, "Successfully downloaded backup from Dropbox")
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to download backup from Dropbox", e)
            false
        } finally {
            if (!completed && tempFile.exists()) tempFile.delete()
            persistCredentialIfRefreshed(credential, initialAccessToken, initialExpiresAt)
        }
    }

    /**
     * Attempts to query the current athlete's account email from Dropbox API,
     * gracefully catching [Exception] (such as DbxException or network failures) and returning null,
     * while always propagating coroutine [CancellationException].
     */
    suspend fun fetchAccountEmail(): String? = withContext(Dispatchers.IO) {
        val credential = TrainingApplication.readDropboxCredential() ?: return@withContext null
        val initialAccessToken = credential.accessToken
        val initialExpiresAt = credential.expiresAt
        try {
            val client = clientProvider(credential)
            val account = client.users().currentAccount
            account?.email
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to fetch Dropbox account email: ${e.message}")
            null
        } finally {
            persistCredentialIfRefreshed(credential, initialAccessToken, initialExpiresAt)
        }
    }

    private fun persistCredentialIfRefreshed(
        credential: DbxCredential,
        initialAccessToken: String?,
        initialExpiresAt: Long?
    ) {
        if (credential.accessToken != initialAccessToken || credential.expiresAt != initialExpiresAt) {
            try {
                TrainingApplication.storeDropboxCredential(credential)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to persist refreshed Dropbox credential", e)
            }
        }
    }

    private fun moveAtomically(source: File, destination: File) {
        try {
            Files.move(
                source.toPath(),
                destination.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING
            )
        } catch (e: Exception) {
            Log.w(TAG, "ATOMIC_MOVE failed for Dropbox download, falling back to REPLACE_EXISTING", e)
            Files.move(
                source.toPath(),
                destination.toPath(),
                StandardCopyOption.REPLACE_EXISTING
            )
        }
    }
}
