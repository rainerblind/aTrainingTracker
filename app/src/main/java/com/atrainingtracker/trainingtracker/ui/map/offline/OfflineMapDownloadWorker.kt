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

package com.atrainingtracker.trainingtracker.ui.map.offline

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.elevation.OfflineDemTilePlanner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * UI-facing lifecycle status of a regional Mapsforge `.map` download (`REQ-MAP-072.2`).
 */
enum class OfflineMapDownloadStatus {
    ENQUEUED,
    RUNNING,
    SUCCEEDED,
    FAILED,
    CANCELLED
}

/**
 * Reactive download status snapshot mapped from WorkManager [WorkInfo] and
 * [OfflineMapDownloadQueue] (`REQ-MAP-072.2`).
 */
data class OfflineMapDownloadState(
    val regionId: String,
    val status: OfflineMapDownloadStatus,
    val workId: String = "",
    val enqueuedAtMs: Long = 0L,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = 0L,
    val progressFraction: Float = 0f,
    val errorCode: String? = null,
    val isQueuedBehindActive: Boolean = false
)

/**
 * HTTP download request parameters supporting optional RFC 9110 `Range` + `If-Range` resume
 * (`REQ-MAP-072.5`, `ATT-9770`).
 */
internal data class OfflineMapDownloadRequest(
    val url: String,
    val rangeStartBytes: Long = 0L,
    val ifRangeValidator: String? = null
)

/**
 * Pure stream response abstraction enabling deterministic unit testing of
 * [OfflineMapDownloadWorker.executeDownloadCore] without live network sockets.
 */
data class OfflineMapDownloadStream(
    val inputStream: InputStream,
    val contentLengthBytes: Long,
    val statusCode: Int = 200,
    val contentRangeStart: Long = 0L,
    val contentRangeEnd: Long = -1L,
    val totalLengthBytes: Long = contentLengthBytes,
    val etag: String? = null,
    val lastModified: String? = null
)

/**
 * Pure outcome returned by [OfflineMapDownloadWorker.executeDownloadCore].
 */
sealed interface OfflineMapDownloadOutcome {
    data class Success(
        val file: File,
        val header: OfflineMapHeaderMetadata
    ) : OfflineMapDownloadOutcome

    data class Failure(
        val errorCode: String,
        val detail: String
    ) : OfflineMapDownloadOutcome

    data class Interrupted(
        val errorCode: String,
        val detail: String,
        val retriable: Boolean = true
    ) : OfflineMapDownloadOutcome

    data object Cancelled : OfflineMapDownloadOutcome
}

/**
 * Resilient `WorkManager` [CoroutineWorker] downloading official Mapsforge v5 `.map` and
 * Freizeitkarte `.map.zip` files over HTTPS with persistent `.part` + `.part.meta` sidecars,
 * RFC 9110 HTTP `Range` (`206`) resume, direct `NotificationManagerCompat` progress updates
 * (zero `dataSync` FGS permission), binary header verification, storage-space checks, progress
 * reporting, and deterministic cleanup (`REQ-MAP-072.2`, `REQ-MAP-072.5`, `ATT-9770`, `ATT-10168`).
 */
class OfflineMapDownloadWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val regionId = inputData.getString(KEY_REGION_ID).orEmpty()
        val url = inputData.getString(KEY_DOWNLOAD_URL).orEmpty()
        val rawFileName = inputData.getString(KEY_FILE_NAME).orEmpty()
        val expectedBytes = inputData.getLong(KEY_EXPECTED_BYTES, 0L)
        val regionDisplayName = resolveRegionDisplayName(
            regionId = regionId,
            explicitDisplayName = inputData.getString(KEY_REGION_NAME),
            rawFileName = rawFileName
        )
        val workIdStr = id.toString()

        val completionHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause is CancellationException) {
                activeCallsByWorkId[workIdStr]?.cancel()
            }
        }

        return@withContext downloadExecutionMutex.withLock {
            activeWorkIdByRegion[regionId] = workIdStr
            val isExplicitlyCancelledCheck = { cancelledWorkIds.contains(workIdStr) }
            val isTransientStopCheck = { isStopped && !cancelledWorkIds.contains(workIdStr) }
            var shouldRetry = false
            try {
                if (isExplicitlyCancelledCheck()) {
                    Log.i(TAG, "Explicitly cancelled offline map download before start for region=$regionId")
                    deletePartialArtifactsForFileName(applicationContext, rawFileName)
                    return@withLock Result.failure(
                        workDataOf(
                            KEY_REGION_ID to regionId,
                            KEY_ERROR_CODE to ERR_CANCELLED
                        )
                    )
                }

                if (isTransientStopCheck()) {
                    Log.i(TAG, "Worker stopped before start for region=$regionId; preserving partial file for retry")
                    shouldRetry = true
                    return@withLock Result.retry()
                }

                val mapsDir = OfflineMapStorage.getMapsDirectory(applicationContext, createIfMissing = true)
                    ?: return@withLock Result.failure(
                        workDataOf(
                            KEY_REGION_ID to regionId,
                            KEY_ERROR_CODE to ERR_STORAGE_UNAVAILABLE
                        )
                    )

                notifyProgressUpdate(
                    context = applicationContext,
                    regionDisplayName = regionDisplayName,
                    progressPercent = -1
                )

                var lastProgressEmitMs = 0L
                var lastProgressPercent = -1
                var lastNotifEmitMs = 0L
                var lastNotifPercent = -1

                val outcome = executeDownloadCoreWithRange(
                    url = url,
                    rawFileName = rawFileName,
                    expectedBytes = expectedBytes,
                    mapsDir = mapsDir,
                    availableBytesProvider = OfflineMapStorage::getAvailableBytes,
                    streamOpener = { downloadRequest ->
                        rangeStreamOpenerOverrideForTesting?.invoke(downloadRequest)
                            ?: streamOpenerOverrideForTesting?.invoke(downloadRequest.url)
                            ?: openHttpsStream(downloadRequest, workIdStr)
                    },
                    onProgress = { downloaded, total ->
                        val now = System.currentTimeMillis()
                        val percent = if (total > 0L) {
                            ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                        } else {
                            -1
                        }
                        val shouldEmitWorkProgress = (now - lastProgressEmitMs >= PROGRESS_THROTTLE_MS) ||
                            (percent >= 0 && percent != lastProgressPercent && (percent == 100 || percent - lastProgressPercent >= 2))
                        if (shouldEmitWorkProgress) {
                            lastProgressEmitMs = now
                            lastProgressPercent = percent
                            setProgressAsync(
                                workDataOf(
                                    KEY_REGION_ID to regionId,
                                    KEY_BYTES_DOWNLOADED to downloaded,
                                    KEY_TOTAL_BYTES to total
                                )
                            )
                        }
                        val shouldEmitNotif =
                            (now - lastNotifEmitMs >= NOTIFICATION_THROTTLE_MS) ||
                                (percent >= 0 && percent != lastNotifPercent && (percent == 100 || percent - lastNotifPercent >= 2))
                        if (shouldEmitNotif) {
                            lastNotifEmitMs = now
                            lastNotifPercent = percent
                            notifyProgressUpdate(
                                context = applicationContext,
                                regionDisplayName = regionDisplayName,
                                progressPercent = percent
                            )
                        }
                    },
                    isExplicitlyCancelled = isExplicitlyCancelledCheck,
                    isStopped = isTransientStopCheck,
                    onAtomicInstall = { partFile, targetFile ->
                        OfflineMapTileProviderManager.runWithClosedHandles(applicationContext) {
                            OfflineMapRepository.atomicReplaceFile(partFile, targetFile)
                        }
                    }
                )

                when (outcome) {
                    is OfflineMapDownloadOutcome.Success -> {
                        Log.i(TAG, "Downloaded offline map ${outcome.file.name} (${outcome.file.length()} bytes)")
                        try {
                            OfflineDemDownloadWorker.enqueueForInstalledMaps(
                                context = applicationContext,
                                wifiOnly = OfflineMapPreferences.isWifiOnlyDownloads(applicationContext),
                                replaceExisting = false
                            )
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Exception) {
                            // Non-fatal; OfflineMapsViewModel refresh also ensures DEM sync
                        }
                        Result.success(
                            workDataOf(
                                KEY_REGION_ID to regionId,
                                KEY_FILE_NAME to outcome.file.name,
                                KEY_BYTES_DOWNLOADED to outcome.file.length(),
                                KEY_TOTAL_BYTES to outcome.file.length()
                            )
                        )
                    }

                    OfflineMapDownloadOutcome.Cancelled -> {
                        Log.i(TAG, "Cancelled offline map download for region=$regionId")
                        Result.failure(
                            workDataOf(
                                KEY_REGION_ID to regionId,
                                KEY_ERROR_CODE to ERR_CANCELLED
                            )
                        )
                    }

                    is OfflineMapDownloadOutcome.Interrupted -> {
                        if (isStopped || (outcome.retriable && runAttemptCount < MAX_TRANSIENT_RETRY_ATTEMPTS)) {
                            Log.i(
                                TAG,
                                "Interrupted offline map download for region=$regionId " +
                                    "(attempt=${runAttemptCount + 1}/$MAX_TRANSIENT_RETRY_ATTEMPTS, " +
                                    "isStopped=$isStopped): ${outcome.detail}; preserving .part for retry"
                            )
                            shouldRetry = true
                            Result.retry()
                        } else {
                            Log.w(
                                TAG,
                                "Offline map download exhausted retries for region=$regionId " +
                                    "(attempt=$runAttemptCount): ${outcome.errorCode} (${outcome.detail})"
                            )
                            OfflineMapPartialDownloadStore.deletePartialArtifacts(mapsDir, rawFileName)
                            Result.failure(
                                workDataOf(
                                    KEY_REGION_ID to regionId,
                                    KEY_ERROR_CODE to outcome.errorCode
                                )
                            )
                        }
                    }

                    is OfflineMapDownloadOutcome.Failure -> {
                        Log.w(TAG, "Offline map download failed for region=$regionId: ${outcome.errorCode} (${outcome.detail})")
                        Result.failure(
                            workDataOf(
                                KEY_REGION_ID to regionId,
                                KEY_ERROR_CODE to outcome.errorCode
                            )
                        )
                    }
                }
            } finally {
                cancelProgressNotification(applicationContext)
                val wasExplicitlyCancelled = cancelledWorkIds.remove(workIdStr)
                completionHandle?.dispose()
                activeCallsByWorkId.remove(workIdStr)
                activeWorkIdByRegion.remove(regionId, workIdStr)
                // Preserve active slot on constraint-loss / OS-preemption stops and scheduled
                // transient retries so WorkManager's re-enqueued WorkSpec never runs concurrently
                // with a prematurely promoted region.
                if (!isStopped && !wasExplicitlyCancelled && !shouldRetry) {
                    completeActiveAndPromoteNext(applicationContext, regionId, workIdStr)
                }
            }
        }
    }

    private fun openHttpsStream(
        downloadRequest: OfflineMapDownloadRequest,
        workId: String
    ): OfflineMapDownloadStream {
        if (isStopped || cancelledWorkIds.contains(workId)) {
            throw InterruptedIOException("Download interrupted")
        }
        val requestBuilder = Request.Builder()
            .url(downloadRequest.url)
            .header("User-Agent", USER_AGENT)
            .get()
        if (downloadRequest.rangeStartBytes > 0L) {
            requestBuilder.header("Range", "bytes=${downloadRequest.rangeStartBytes}-")
            downloadRequest.ifRangeValidator?.takeIf { it.isNotBlank() }?.let { validator ->
                requestBuilder.header("If-Range", validator)
            }
        }
        val call = sharedHttpClient.newCall(requestBuilder.build())
        activeCallsByWorkId[workId] = call
        if (isStopped || cancelledWorkIds.contains(workId)) {
            call.cancel()
            throw InterruptedIOException("Download interrupted")
        }
        val response = call.execute()
        val allHopsTrusted = OfflineMapDirectoryBrowser.isAllRedirectHopsTrusted(response) { hop ->
            OfflineMapCatalog.isTrustedMapRedirectUrl(hop.scheme, hop.host)
        }
        if (!allHopsTrusted) {
            val finalUrl = response.request.url
            response.close()
            throw SecurityException("Refused untrusted or non-HTTPS redirect hop ending at $finalUrl")
        }
        val code = response.code
        if (code == HTTP_RANGE_NOT_SATISFIABLE) {
            val unsatisfiableTotal = OfflineMapPartialDownloadStore.parseUnsatisfiableTotal(
                response.header("Content-Range")
            )
            response.close()
            throw HttpRangeNotSatisfiableException(unsatisfiableTotal)
        }
        if (code != HTTP_OK && code != HTTP_PARTIAL_CONTENT) {
            response.close()
            throw HttpStatusException(code)
        }
        val body = response.body
        val contentLength = body.contentLength()
        val etag = response.header("ETag")
        val lastModified = response.header("Last-Modified")

        if (code == HTTP_PARTIAL_CONTENT) {
            val parsedRange = OfflineMapPartialDownloadStore.parseContentRange(response.header("Content-Range"))
            return OfflineMapDownloadStream(
                inputStream = body.byteStream(),
                contentLengthBytes = contentLength,
                statusCode = HTTP_PARTIAL_CONTENT,
                contentRangeStart = parsedRange?.start ?: -1L,
                contentRangeEnd = parsedRange?.end ?: -1L,
                totalLengthBytes = parsedRange?.total ?: -1L,
                etag = etag,
                lastModified = lastModified
            )
        }

        return OfflineMapDownloadStream(
            inputStream = body.byteStream(),
            contentLengthBytes = contentLength,
            statusCode = HTTP_OK,
            contentRangeStart = 0L,
            contentRangeEnd = if (contentLength > 0L) contentLength - 1L else -1L,
            totalLengthBytes = contentLength,
            etag = etag,
            lastModified = lastModified
        )
    }

    internal class HttpStatusException(val statusCode: Int) :
        Exception("HTTP status $statusCode")

    internal class HttpRangeNotSatisfiableException(val unsatisfiableTotalBytes: Long = -1L) :
        Exception("HTTP 416 Range Not Satisfiable (total=$unsatisfiableTotalBytes)")

    companion object {
        private const val TAG = "OfflineMapDownloadWorker"
        private const val USER_AGENT = "aTrainingTracker/5.0 (OfflineMaps)"
        private const val STREAM_BUFFER_BYTES = 64 * 1024
        private const val PROGRESS_THROTTLE_MS = 250L
        private const val NOTIFICATION_THROTTLE_MS = 1_000L
        private const val HTTP_OK = 200
        private const val HTTP_PARTIAL_CONTENT = 206
        private const val HTTP_REQUEST_TIMEOUT = 408
        private const val HTTP_RANGE_NOT_SATISFIABLE = 416
        private const val HTTP_TOO_MANY_REQUESTS = 429

        const val MAX_TRANSIENT_RETRY_ATTEMPTS = 5
        const val RETRY_BACKOFF_DELAY_SECONDS = 30L
        const val NOTIFICATION_CHANNEL_OFFLINE_MAP_DOWNLOAD = "offline_map_downloads"
        const val NOTIFICATION_ID_OFFLINE_MAP_DOWNLOAD = 8049

        const val TAG_OFFLINE_MAP_DOWNLOAD = "offline_map_download"
        const val REGION_TAG_PREFIX = "offline_map_region_"
        const val TIMESTAMP_TAG_PREFIX = "offline_map_ts_"
        const val UNIQUE_WORK_PREFIX = "offline_map_dl_"

        const val KEY_REGION_ID = "region_id"
        const val KEY_REGION_NAME = "region_name"
        const val KEY_DOWNLOAD_URL = "download_url"
        const val KEY_FILE_NAME = "file_name"
        const val KEY_EXPECTED_BYTES = "expected_bytes"
        const val KEY_BYTES_DOWNLOADED = "bytes_downloaded"
        const val KEY_TOTAL_BYTES = "total_bytes"
        const val KEY_ERROR_CODE = "error_code"

        const val ERR_UNTRUSTED_URL = "untrusted_url"
        const val ERR_INVALID_FILENAME = "invalid_filename"
        const val ERR_STORAGE_UNAVAILABLE = "storage_unavailable"
        const val ERR_INSUFFICIENT_SPACE = "insufficient_space"
        const val ERR_HTTP_ERROR = "http_error"
        const val ERR_INVALID_ARCHIVE = "invalid_archive"
        const val ERR_INVALID_MAP_HEADER = "invalid_map_header"
        const val ERR_TRUNCATED_DOWNLOAD = "truncated_download"
        const val ERR_IO_ERROR = "io_error"
        const val ERR_CANCELLED = "cancelled"

        internal val sharedHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(false)
                .addNetworkInterceptor(
                    OfflineMapDirectoryBrowser.createTrustedHostNetworkInterceptor { url ->
                        OfflineMapCatalog.isTrustedMapRedirectUrl(url.scheme, url.host) ||
                            OfflineDemTilePlanner.isTrustedSkadiRedirectUrl(url.scheme, url.host)
                    }
                )
                .build()
        }

        private val downloadExecutionMutex = Mutex()
        private val activeCallsByWorkId = ConcurrentHashMap<String, Call>()
        private val activeWorkIdByRegion = ConcurrentHashMap<String, String>()
        private val cancelledWorkIds: MutableSet<String> = ConcurrentHashMap.newKeySet()

        @Volatile
        private var latestObservedDownloads: Map<String, OfflineMapDownloadState> = emptyMap()

        @Volatile
        internal var streamOpenerOverrideForTesting: ((String) -> OfflineMapDownloadStream)? = null

        @Volatile
        internal var rangeStreamOpenerOverrideForTesting: ((OfflineMapDownloadRequest) -> OfflineMapDownloadStream)? = null

        fun uniqueWorkName(regionId: String): String = "$UNIQUE_WORK_PREFIX$regionId"

        fun regionTag(regionId: String): String = "$REGION_TAG_PREFIX$regionId"

        fun timestampTag(enqueuedAtMs: Long): String = "$TIMESTAMP_TAG_PREFIX$enqueuedAtMs"

        internal fun isRetriableHttpStatus(statusCode: Int): Boolean =
            statusCode == HTTP_REQUEST_TIMEOUT ||
                statusCode == HTTP_TOO_MANY_REQUESTS ||
                statusCode in 500..599

        internal fun resolveRegionDisplayName(
            regionId: String,
            explicitDisplayName: String?,
            rawFileName: String
        ): String {
            explicitDisplayName?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
            OfflineMapDirectoryBrowser.findKnownRegionById(regionId)?.displayName
                ?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
            OfflineMapCatalog.findById(regionId)?.displayName
                ?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
            if (rawFileName.isNotBlank()) {
                return OfflineMapRepository.humanizeFileName(rawFileName)
            }
            return regionId
        }

        internal fun ensureNotificationChannel(
            context: Context,
            sdkInt: Int = Build.VERSION.SDK_INT
        ) {
            if (sdkInt < Build.VERSION_CODES.O) return
            try {
                val manager = context.getSystemService(NotificationManager::class.java) ?: return
                if (manager.getNotificationChannel(NOTIFICATION_CHANNEL_OFFLINE_MAP_DOWNLOAD) == null) {
                    val channelName = try {
                        context.getString(R.string.offline_maps_notification_channel_name)
                    } catch (_: Throwable) {
                        "Offline map downloads"
                    }
                    val channel = NotificationChannel(
                        NOTIFICATION_CHANNEL_OFFLINE_MAP_DOWNLOAD,
                        channelName,
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        setShowBadge(false)
                    }
                    manager.createNotificationChannel(channel)
                }
            } catch (_: Throwable) {
                // Non-fatal in mocked/JVM test environments
            }
        }

        internal fun buildProgressNotification(
            context: Context,
            regionDisplayName: String,
            progressPercent: Int
        ): Notification {
            val title = try {
                context.getString(R.string.offline_maps_notification_downloading_title)
            } catch (_: Throwable) {
                "Downloading offline map"
            }
            val safeName = regionDisplayName.ifBlank { title }
            val text = if (progressPercent in 0..100) {
                try {
                    context.getString(
                        R.string.offline_maps_notification_downloading_progress,
                        safeName,
                        progressPercent
                    )
                } catch (_: Throwable) {
                    "$safeName · $progressPercent%"
                }
            } else {
                safeName
            }
            val indeterminate = progressPercent !in 0..100
            return NotificationCompat.Builder(context, NOTIFICATION_CHANNEL_OFFLINE_MAP_DOWNLOAD)
                .setSmallIcon(R.drawable.ic_stat_notify_logo)
                .setContentTitle(title)
                .setContentText(text)
                .setProgress(100, progressPercent.coerceIn(0, 100), indeterminate)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build()
        }

        @SuppressLint("MissingPermission")
        internal fun notifyProgressUpdate(
            context: Context,
            regionDisplayName: String,
            progressPercent: Int,
            sdkInt: Int = Build.VERSION.SDK_INT
        ): Boolean {
            val canPost = sdkInt != 0 && (
                sdkInt < Build.VERSION_CODES.TIRAMISU || try {
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) == PackageManager.PERMISSION_GRANTED
                } catch (_: Throwable) {
                    false
                }
                )
            return if (!canPost) {
                false
            } else {
                try {
                    ensureNotificationChannel(context, sdkInt)
                    val notification = buildProgressNotification(context, regionDisplayName, progressPercent)
                    NotificationManagerCompat.from(context)
                        .notify(NOTIFICATION_ID_OFFLINE_MAP_DOWNLOAD, notification)
                    true
                } catch (_: Throwable) {
                    // Non-fatal; download continues without progress notification
                    false
                }
            }
        }

        internal fun cancelProgressNotification(
            context: Context,
            sdkInt: Int = Build.VERSION.SDK_INT
        ) {
            if (sdkInt == 0) return
            try {
                NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID_OFFLINE_MAP_DOWNLOAD)
            } catch (_: Throwable) {
                // Non-fatal in mocked/JVM environments
            }
        }

        /**
         * Enqueues a regional download into the 1-at-a-time FIFO queue (`REQ-MAP-072.2`, `ATT-9773`)
         * honoring [wifiOnly] constraints. Starts immediately in WorkManager when no download is
         * active; otherwise queues behind the active region so `download.mapsforge.org` never
         * sees parallel streams from the same device.
         */
        fun enqueueDownload(
            context: Context,
            region: OfflineMapRegion,
            wifiOnly: Boolean
        ): Boolean {
            if (!OfflineMapCatalog.isTrustedMapsforgeUrl(region.downloadUrl)) {
                return false
            }
            val nowMs = OfflineMapDownloadQueue.currentTimeMs()
            val request = QueuedOfflineMapDownload(
                regionId = region.id,
                downloadUrl = region.downloadUrl,
                fileName = region.fileName,
                expectedBytes = region.approxSizeBytes,
                wifiOnly = wifiOnly,
                enqueuedAtMs = nowMs,
                activatedAtMs = 0L,
                displayName = region.displayName
            )
            val outcome = OfflineMapDownloadQueue.enqueueOrQueue(
                context = context,
                request = request,
                nowMs = nowMs,
                onCancelOrphan = { orphan -> cancelActiveWorkAndCall(context, orphan.regionId, orphan.workId) }
            ) { item ->
                enqueueSingleWorkManagerRequest(context, item)
            }
            return outcome != OfflineMapDownloadQueue.EnqueueOutcome.Failed
        }

        /**
         * Cancels an active or queued regional download cleanly (`REQ-MAP-072.2`, `REQ-MAP-072.5`).
         * Active-vs-pending classification and cancellation execute atomically inside
         * [OfflineMapDownloadQueue.cancelRegion] to prevent TOCTOU races when a queued region is
         * promoted to active concurrently. Deletes any persisted `.part` + `.part.meta` partial
         * artifacts for the cancelled region across active, queued, and dynamic `ATT-9771` packs.
         */
        @Suppress("TooGenericExceptionCaught")
        fun cancelDownload(context: Context, regionId: String): Boolean {
            return try {
                val outcome = OfflineMapDownloadQueue.cancelRegion(
                    context = context,
                    regionId = regionId,
                    onCancelActive = { active ->
                        cancelActiveWorkAndCall(context, regionId, active.workId)
                    },
                    onCancelOrphan = { orphan ->
                        cancelActiveWorkAndCall(context, orphan.regionId, orphan.workId)
                    },
                    onStartNext = { next ->
                        enqueueSingleWorkManagerRequest(context, next)
                    }
                )
                val fileNameToClean = when (outcome) {
                    is OfflineMapDownloadQueue.CancelOutcome.CancelledActive -> outcome.cancelled.fileName
                    is OfflineMapDownloadQueue.CancelOutcome.RemovedPending -> outcome.removed.fileName
                    OfflineMapDownloadQueue.CancelOutcome.NotInQueue -> {
                        cancelActiveWorkAndCall(context, regionId, knownWorkId = null)
                        OfflineMapDirectoryBrowser.findKnownRegionById(regionId)?.fileName
                            ?: OfflineMapCatalog.findById(regionId)?.fileName
                    }
                }
                if (!fileNameToClean.isNullOrBlank()) {
                    deletePartialArtifactsForFileName(context, fileNameToClean)
                }
                latestObservedDownloads = latestObservedDownloads - regionId
                true
            } catch (e: Exception) {
                Log.w(TAG, "Unable to cancel offline map download for $regionId", e)
                false
            }
        }

        private fun deletePartialArtifactsForFileName(context: Context, rawFileName: String) {
            if (rawFileName.isBlank()) return
            val mapsDir = OfflineMapStorage.getMapsDirectory(context, createIfMissing = false) ?: return
            OfflineMapPartialDownloadStore.deletePartialArtifacts(mapsDir, rawFileName)
            OfflineMapZipExtractor.deleteExtractTemp(mapsDir, rawFileName)
        }

        private fun cancelActiveWorkAndCall(
            context: Context,
            regionId: String,
            knownWorkId: String?
        ) {
            val candidateWorkIds = buildSet {
                activeWorkIdByRegion[regionId]?.takeIf { it.isNotBlank() }?.let(::add)
                knownWorkId?.takeIf { it.isNotBlank() }?.let(::add)
            }
            cancelledWorkIds.addAll(candidateWorkIds)

            // Cancel WorkManager before aborting the active OkHttp Call so WorkManager records
            // State.CANCELLED rather than racing with an early Result.failure().
            try {
                WorkManager.getInstance(context).cancelUniqueWork(uniqueWorkName(regionId))
            } finally {
                for (wid in candidateWorkIds) {
                    activeCallsByWorkId[wid]?.cancel()
                }
            }
        }

        internal fun registerActiveCallForTesting(workId: String, call: Call) {
            activeCallsByWorkId[workId] = call
        }

        internal fun completeActiveAndPromoteNext(
            context: Context,
            regionId: String,
            workId: String?
        ): QueuedOfflineMapDownload? {
            return OfflineMapDownloadQueue.completeActiveAndPromoteNext(
                context = context,
                regionId = regionId,
                workId = workId,
                onCancelOrphan = { orphan -> cancelActiveWorkAndCall(context, orphan.regionId, orphan.workId) }
            ) { next ->
                enqueueSingleWorkManagerRequest(context, next)
            }
        }

        @JvmOverloads
        internal fun reconcileQueueWithWorkInfos(
            context: Context,
            workInfos: List<WorkInfo>,
            nowMs: Long = OfflineMapDownloadQueue.currentTimeMs()
        ): Boolean {
            return OfflineMapDownloadQueue.reconcileWithWorkInfos(
                context = context,
                workInfos = workInfos,
                nowMs = nowMs,
                onHealedActive = { deadActive ->
                    deletePartialArtifactsForFileName(context, deadActive.fileName)
                },
                onCancelOrphan = { orphan ->
                    cancelActiveWorkAndCall(context, orphan.regionId, orphan.workId)
                }
            ) { next ->
                enqueueSingleWorkManagerRequest(context, next)
            }
        }

        @Suppress("TooGenericExceptionCaught")
        private fun enqueueSingleWorkManagerRequest(
            context: Context,
            item: QueuedOfflineMapDownload
        ): String? {
            return try {
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(
                        if (item.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
                    )
                    .setRequiresStorageNotLow(true)
                    .build()

                val inputData = Data.Builder()
                    .putString(KEY_REGION_ID, item.regionId)
                    .putString(KEY_REGION_NAME, item.displayName)
                    .putString(KEY_DOWNLOAD_URL, item.downloadUrl)
                    .putString(KEY_FILE_NAME, item.fileName)
                    .putLong(KEY_EXPECTED_BYTES, item.expectedBytes)
                    .build()

                val request = OneTimeWorkRequestBuilder<OfflineMapDownloadWorker>()
                    .setConstraints(constraints)
                    .setBackoffCriteria(
                        BackoffPolicy.EXPONENTIAL,
                        RETRY_BACKOFF_DELAY_SECONDS,
                        TimeUnit.SECONDS
                    )
                    .setInputData(inputData)
                    .addTag(TAG_OFFLINE_MAP_DOWNLOAD)
                    .addTag(regionTag(item.regionId))
                    .addTag(timestampTag(item.effectiveActivatedAtMs))
                    .build()

                WorkManager.getInstance(context).enqueueUniqueWork(
                    uniqueWorkName(item.regionId),
                    ExistingWorkPolicy.REPLACE,
                    request
                )
                request.id.toString()
            } catch (e: Exception) {
                Log.w(TAG, "Unable to enqueue offline map download for ${item.regionId}", e)
                null
            }
        }

        /**
         * Maps WorkManager [WorkInfo] snapshots tagged with [TAG_OFFLINE_MAP_DOWNLOAD] (and optional
         * [OfflineMapDownloadQueueSnapshot]) into UI-consumable per-region [OfflineMapDownloadState]
         * entries.
         */
        @JvmOverloads
        fun parseWorkInfos(
            workInfos: List<WorkInfo>,
            queueSnapshot: OfflineMapDownloadQueueSnapshot = OfflineMapDownloadQueueSnapshot()
        ): Map<String, OfflineMapDownloadState> {
            val result = LinkedHashMap<String, OfflineMapDownloadState>()
            for (info in workInfos) {
                val regionId = info.tags
                    .firstOrNull { it.startsWith(REGION_TAG_PREFIX) }
                    ?.removePrefix(REGION_TAG_PREFIX)
                    ?: info.progress.getString(KEY_REGION_ID)
                    ?: info.outputData.getString(KEY_REGION_ID)
                    ?: continue

                val enqueuedAtMs = info.tags
                    .firstOrNull { it.startsWith(TIMESTAMP_TAG_PREFIX) }
                    ?.removePrefix(TIMESTAMP_TAG_PREFIX)
                    ?.toLongOrNull()
                    ?: 0L

                val rawErrorCode = if (info.state == WorkInfo.State.FAILED) {
                    info.outputData.getString(KEY_ERROR_CODE)
                } else {
                    null
                }
                val status = when {
                    info.state == WorkInfo.State.ENQUEUED || info.state == WorkInfo.State.BLOCKED ->
                        OfflineMapDownloadStatus.ENQUEUED
                    info.state == WorkInfo.State.RUNNING ->
                        OfflineMapDownloadStatus.RUNNING
                    info.state == WorkInfo.State.SUCCEEDED ->
                        OfflineMapDownloadStatus.SUCCEEDED
                    info.state == WorkInfo.State.FAILED && rawErrorCode == ERR_CANCELLED ->
                        OfflineMapDownloadStatus.CANCELLED
                    info.state == WorkInfo.State.FAILED ->
                        OfflineMapDownloadStatus.FAILED
                    else ->
                        OfflineMapDownloadStatus.CANCELLED
                }

                val data = if (status == OfflineMapDownloadStatus.RUNNING) info.progress else info.outputData
                val downloaded = data.getLong(KEY_BYTES_DOWNLOADED, 0L).coerceAtLeast(0L)
                val total = data.getLong(KEY_TOTAL_BYTES, 0L).coerceAtLeast(0L)
                val fraction = when {
                    status == OfflineMapDownloadStatus.SUCCEEDED -> 1f
                    total > 0L -> (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                    else -> 0f
                }
                val errorCode = if (status == OfflineMapDownloadStatus.FAILED) rawErrorCode else null

                val candidate = OfflineMapDownloadState(
                    regionId = regionId,
                    status = status,
                    workId = info.id.toString(),
                    enqueuedAtMs = enqueuedAtMs,
                    bytesDownloaded = downloaded,
                    totalBytes = total,
                    progressFraction = fraction,
                    errorCode = errorCode,
                    isQueuedBehindActive = false
                )

                val existing = result[regionId]
                if (existing == null || shouldReplaceState(existing, candidate)) {
                    result[regionId] = candidate
                }
            }

            val activeItem = queueSnapshot.active
            if (activeItem != null) {
                val activeWorkAlreadyKnown = activeItem.workId.isNotBlank() &&
                    workInfos.any { it.id.toString() == activeItem.workId }
                if (!activeWorkAlreadyKnown) {
                    val candidate = OfflineMapDownloadState(
                        regionId = activeItem.regionId,
                        status = OfflineMapDownloadStatus.ENQUEUED,
                        workId = activeItem.workId,
                        enqueuedAtMs = activeItem.effectiveActivatedAtMs,
                        isQueuedBehindActive = false
                    )
                    val existing = result[activeItem.regionId]
                    if (existing == null || shouldReplaceState(existing, candidate)) {
                        result[activeItem.regionId] = candidate
                    }
                }
            }

            for (pendingItem in queueSnapshot.pending) {
                val candidate = OfflineMapDownloadState(
                    regionId = pendingItem.regionId,
                    status = OfflineMapDownloadStatus.ENQUEUED,
                    workId = "",
                    enqueuedAtMs = pendingItem.enqueuedAtMs,
                    isQueuedBehindActive = true
                )
                val existing = result[pendingItem.regionId]
                if (existing == null || shouldReplaceState(existing, candidate)) {
                    result[pendingItem.regionId] = candidate
                }
            }

            return result
        }

        /**
         * Returns the latest synchronously available per-region download states for zero-flash
         * initial Compose state (e.g., when returning via Back from `OfflineMapsScreen` to
         * `RouteOnMapScreen`), combining the last observed WorkManager snapshot with the
         * persistent FIFO queue (`REQ-MAP-074.3`, `ATT-9864`).
         */
        fun currentDownloadsSnapshot(context: Context?): Map<String, OfflineMapDownloadState> {
            val cached = latestObservedDownloads
            val queueSnapshot = OfflineMapDownloadQueue.getSnapshot(context)
            return when {
                queueSnapshot.active == null && queueSnapshot.pending.isEmpty() -> cached
                cached.isEmpty() -> parseWorkInfos(emptyList(), queueSnapshot)
                else -> {
                    val queueParsed = parseWorkInfos(emptyList(), queueSnapshot)
                    val merged = LinkedHashMap<String, OfflineMapDownloadState>(cached.size + queueParsed.size)
                    merged.putAll(cached)
                    for ((regionId, queueState) in queueParsed) {
                        val existing = merged[regionId]
                        if (existing == null || shouldReplaceState(existing, queueState)) {
                            merged[regionId] = queueState
                        }
                    }
                    merged
                }
            }
        }

        /**
         * Authoritative reactive stream of per-region [OfflineMapDownloadState] combining live
         * `WorkManager` [WorkInfo] updates (`TAG_OFFLINE_MAP_DOWNLOAD`) with the persistent
         * 1-at-a-time FIFO queue ([OfflineMapDownloadQueue]) (`REQ-MAP-072.2`, `REQ-MAP-074.3`,
         * `ATT-9864`).
         *
         * Gracefully handles uninitialized `WorkManager` instances (such as Robolectric Compose
         * unit tests) by falling back cleanly to the queue snapshot flow without crashing
         * (`Coding Standards §5.5`).
         */
        fun observeDownloads(context: Context): Flow<Map<String, OfflineMapDownloadState>> {
            val appContext = context.applicationContext ?: context
            val workInfosFlow = try {
                WorkManager.getInstance(appContext)
                    .getWorkInfosByTagFlow(TAG_OFFLINE_MAP_DOWNLOAD)
            } catch (_: Throwable) {
                null
            }
            val queueFlow = OfflineMapDownloadQueue.observeQueue(appContext)

            val rawFlow = if (workInfosFlow != null) {
                combine(workInfosFlow, queueFlow) { workInfos, queueSnapshot ->
                    val reconciled = reconcileQueueWithWorkInfos(appContext, workInfos)
                    val effectiveSnapshot = if (reconciled) {
                        OfflineMapDownloadQueue.getSnapshot(appContext)
                    } else {
                        queueSnapshot
                    }
                    parseWorkInfos(workInfos, effectiveSnapshot)
                }
            } else {
                queueFlow.map { queueSnapshot ->
                    parseWorkInfos(emptyList(), queueSnapshot)
                }
            }

            return rawFlow.onEach { mapped ->
                latestObservedDownloads = mapped
            }
        }

        internal fun resetForTesting(context: Context? = null) {
            streamOpenerOverrideForTesting = null
            rangeStreamOpenerOverrideForTesting = null
            cancelledWorkIds.clear()
            activeCallsByWorkId.values.forEach { it.cancel() }
            activeCallsByWorkId.clear()
            activeWorkIdByRegion.clear()
            latestObservedDownloads = emptyMap()
            OfflineMapDownloadQueue.resetForTesting(context)
        }

        private fun shouldReplaceState(
            existing: OfflineMapDownloadState,
            candidate: OfflineMapDownloadState
        ): Boolean {
            val existingActive = isActiveStatus(existing.status)
            val candidateActive = isActiveStatus(candidate.status)
            if (candidateActive != existingActive) {
                return candidateActive
            }
            if (candidate.enqueuedAtMs != existing.enqueuedAtMs) {
                return candidate.enqueuedAtMs > existing.enqueuedAtMs
            }
            return statusPriority(candidate.status) >= statusPriority(existing.status)
        }

        private fun isActiveStatus(status: OfflineMapDownloadStatus): Boolean =
            status == OfflineMapDownloadStatus.RUNNING || status == OfflineMapDownloadStatus.ENQUEUED

        private fun statusPriority(status: OfflineMapDownloadStatus): Int = when (status) {
            OfflineMapDownloadStatus.RUNNING -> 5
            OfflineMapDownloadStatus.ENQUEUED -> 4
            OfflineMapDownloadStatus.FAILED -> 3
            OfflineMapDownloadStatus.SUCCEEDED -> 2
            OfflineMapDownloadStatus.CANCELLED -> 1
        }

        /**
         * Backward-compatible wrapper around [executeDownloadCoreWithRange] for single-request tests.
         */
        internal fun executeDownloadCore(
            url: String,
            rawFileName: String,
            expectedBytes: Long,
            mapsDir: File,
            availableBytesProvider: (File) -> Long = OfflineMapStorage::getAvailableBytes,
            streamOpener: (String) -> OfflineMapDownloadStream,
            onProgress: (bytesDownloaded: Long, totalBytes: Long) -> Unit = { _, _ -> },
            isCancelled: () -> Boolean = { false },
            onAtomicInstall: (partFile: File, targetFile: File) -> Boolean = OfflineMapRepository::atomicReplaceFile
        ): OfflineMapDownloadOutcome = executeDownloadCoreWithRange(
            url = url,
            rawFileName = rawFileName,
            expectedBytes = expectedBytes,
            mapsDir = mapsDir,
            availableBytesProvider = availableBytesProvider,
            streamOpener = { req -> streamOpener(req.url) },
            onProgress = onProgress,
            isExplicitlyCancelled = isCancelled,
            isStopped = { false },
            onAtomicInstall = onAtomicInstall
        )

        /**
         * Pure, deterministic resumable download state-machine core verified directly by
         * JVM/Robolectric unit tests (`TST-MAP-075.2`, `TST-MAP-075.5`).
         */
        internal fun executeDownloadCoreWithRange(
            url: String,
            rawFileName: String,
            expectedBytes: Long,
            mapsDir: File,
            availableBytesProvider: (File) -> Long = OfflineMapStorage::getAvailableBytes,
            streamOpener: (OfflineMapDownloadRequest) -> OfflineMapDownloadStream,
            onProgress: (bytesDownloaded: Long, totalBytes: Long) -> Unit = { _, _ -> },
            isExplicitlyCancelled: () -> Boolean = { false },
            isStopped: () -> Boolean = { false },
            onAtomicInstall: (partFile: File, targetFile: File) -> Boolean = OfflineMapRepository::atomicReplaceFile
        ): OfflineMapDownloadOutcome {
            if (!OfflineMapCatalog.isTrustedMapsforgeUrl(url)) {
                return OfflineMapDownloadOutcome.Failure(ERR_UNTRUSTED_URL, "Untrusted URL: $url")
            }

            if (rawFileName.isBlank()) {
                return OfflineMapDownloadOutcome.Failure(ERR_INVALID_FILENAME, "Empty filename")
            }

            if (!mapsDir.exists() && !mapsDir.mkdirs()) {
                return OfflineMapDownloadOutcome.Failure(ERR_STORAGE_UNAVAILABLE, "Cannot create mapsDir")
            }

            val safeFileName = OfflineMapStorage.sanitizeMapFileName(rawFileName)
            val targetFile = File(mapsDir, safeFileName)
            if (!OfflineMapStorage.isInsideAnyDirectory(targetFile, listOf(mapsDir))) {
                return OfflineMapDownloadOutcome.Failure(ERR_INVALID_FILENAME, "Target escaped mapsDir")
            }

            val partFile = OfflineMapPartialDownloadStore.partFileFor(mapsDir, safeFileName)
            val metaFile = OfflineMapPartialDownloadStore.metaFileFor(mapsDir, safeFileName)

            if (isExplicitlyCancelled()) {
                OfflineMapPartialDownloadStore.deletePartialArtifacts(partFile, metaFile)
                return OfflineMapDownloadOutcome.Cancelled
            }
            if (isStopped()) {
                return OfflineMapDownloadOutcome.Interrupted(ERR_IO_ERROR, "Worker stopped before start")
            }

            for (attempt in 0..1) {
                var existingMeta: OfflineMapPartialMeta? = null
                var resumeOffset = 0L
                var ifRangeValidator: String? = null

                val existingLength = if (partFile.isFile) partFile.length().coerceAtLeast(0L) else 0L
                if (existingLength > 0L) {
                    val meta = OfflineMapPartialDownloadStore.readMeta(metaFile)
                    val validator = OfflineMapPartialDownloadStore.selectIfRangeValidator(meta)
                    val invalidMeta = meta == null ||
                        meta.url != url ||
                        (meta.totalBytes > 0L && existingLength > meta.totalBytes) ||
                        validator == null
                    if (invalidMeta) {
                        OfflineMapPartialDownloadStore.deletePartialArtifacts(partFile, metaFile)
                    } else if (meta.totalBytes > 0L && existingLength == meta.totalBytes) {
                        val finalized = OfflineMapZipExtractor.finalizeDownloadedPart(
                            url = url,
                            files = OfflineMapPartFiles(mapsDir, safeFileName, partFile, metaFile, targetFile),
                            callbacks = OfflineMapPartCallbacks(
                                availableBytesProvider = availableBytesProvider,
                                onProgress = onProgress,
                                isExplicitlyCancelled = isExplicitlyCancelled,
                                isStopped = isStopped,
                                onAtomicInstall = onAtomicInstall
                            )
                        )
                        if (shouldReturnFinalizedOutcome(finalized)) {
                            return finalized
                        }
                        OfflineMapPartialDownloadStore.deletePartialArtifacts(partFile, metaFile)
                    } else {
                        existingMeta = meta
                        resumeOffset = existingLength
                        ifRangeValidator = validator
                    }
                } else if (metaFile.exists()) {
                    metaFile.delete()
                }

                val expectedTotal = existingMeta?.totalBytes?.takeIf { it > 0L } ?: expectedBytes
                val preRemaining = (expectedTotal - resumeOffset).coerceAtLeast(0L)
                val isZipDownload = OfflineMapZipExtractor.isZipUrl(url)
                val preAvailable = availableBytesProvider(mapsDir)
                if (preAvailable >= 0L && preRemaining > 0L) {
                    val needed = OfflineMapZipExtractor.computeRequiredStorageBytes(
                        preRemaining,
                        expectedTotal,
                        isZipDownload
                    )
                    if (preAvailable < needed) {
                        OfflineMapPartialDownloadStore.deletePartialArtifacts(partFile, metaFile)
                        return OfflineMapDownloadOutcome.Failure(
                            ERR_INSUFFICIENT_SPACE,
                            "Available $preAvailable < required $needed"
                        )
                    }
                }

                @Suppress("TooGenericExceptionCaught") try {
                    if (isExplicitlyCancelled()) {
                        OfflineMapPartialDownloadStore.deletePartialArtifacts(partFile, metaFile)
                        return OfflineMapDownloadOutcome.Cancelled
                    }
                    if (isStopped()) {
                        return OfflineMapDownloadOutcome.Interrupted(ERR_IO_ERROR, "Worker stopped before request")
                    }

                    val downloadStream = streamOpener(
                        OfflineMapDownloadRequest(
                            url = url,
                            rangeStartBytes = resumeOffset,
                            ifRangeValidator = ifRangeValidator
                        )
                    )

                    val appendMode: Boolean
                    val startOffset: Long
                    val authoritativeTotalBytes: Long
                    val progressTotalBytes: Long

                    when (downloadStream.statusCode) {
                        HTTP_PARTIAL_CONTENT -> {
                            val metaForCheck = existingMeta
                            val rangeLengthValid = downloadStream.contentLengthBytes < 0L ||
                                (downloadStream.contentRangeEnd - downloadStream.contentRangeStart + 1L) ==
                                downloadStream.contentLengthBytes
                            val totalMatchesMeta = metaForCheck != null &&
                                (metaForCheck.totalBytes <= 0L || downloadStream.totalLengthBytes == metaForCheck.totalBytes)
                            val validatorMatches = metaForCheck != null &&
                                OfflineMapPartialDownloadStore.isMatchingValidator(
                                    meta = metaForCheck,
                                    responseEtag = downloadStream.etag,
                                    responseLastModified = downloadStream.lastModified
                                )
                            val valid206 = resumeOffset > 0L &&
                                metaForCheck != null &&
                                downloadStream.contentRangeStart == resumeOffset &&
                                downloadStream.contentRangeEnd >= downloadStream.contentRangeStart &&
                                downloadStream.totalLengthBytes > downloadStream.contentRangeEnd &&
                                rangeLengthValid &&
                                totalMatchesMeta &&
                                validatorMatches

                            if (!valid206) {
                                try {
                                    downloadStream.inputStream.close()
                                } catch (_: Exception) {
                                    // Best-effort close
                                }
                                OfflineMapPartialDownloadStore.deletePartialArtifacts(partFile, metaFile)
                                if (attempt == 0) {
                                    continue
                                }
                                return OfflineMapDownloadOutcome.Failure(
                                    ERR_HTTP_ERROR,
                                    "Invalid HTTP 206 Content-Range or validator mismatch"
                                )
                            }
                            appendMode = true
                            startOffset = resumeOffset
                            authoritativeTotalBytes = downloadStream.totalLengthBytes
                            progressTotalBytes = authoritativeTotalBytes
                        }

                        HTTP_OK -> {
                            appendMode = false
                            startOffset = 0L
                            authoritativeTotalBytes = downloadStream.totalLengthBytes.takeIf { it > 0L }
                                ?: downloadStream.contentLengthBytes.takeIf { it > 0L }
                                ?: -1L
                            progressTotalBytes = authoritativeTotalBytes.takeIf { it > 0L }
                                ?: expectedBytes.coerceAtLeast(0L)
                        }

                        else -> {
                            try {
                                downloadStream.inputStream.close()
                            } catch (_: Exception) {
                                // Best-effort close
                            }
                            throw HttpStatusException(downloadStream.statusCode)
                        }
                    }

                    var bytesReadThisAttempt = 0L
                    var bytesDownloaded = startOffset
                    downloadStream.inputStream.use { input ->
                        if (!appendMode && (resumeOffset > 0L || partFile.exists() || metaFile.exists())) {
                            // Reclaim stale .part/.part.meta before StatFs headroom check on HTTP 200 fallback
                            OfflineMapPartialDownloadStore.deletePartialArtifacts(partFile, metaFile)
                        }
                        val remainingBytes = (progressTotalBytes - startOffset).coerceAtLeast(0L)
                        val postAvailable = availableBytesProvider(mapsDir)
                        if (postAvailable >= 0L && remainingBytes > 0L) {
                            val needed = OfflineMapZipExtractor.computeRequiredStorageBytes(
                                remainingBytes,
                                progressTotalBytes,
                                isZipDownload
                            )
                            if (postAvailable < needed) {
                                OfflineMapPartialDownloadStore.deletePartialArtifacts(partFile, metaFile)
                                return OfflineMapDownloadOutcome.Failure(
                                    ERR_INSUFFICIENT_SPACE,
                                    "Available $postAvailable < remaining + margin ($needed)"
                                )
                            }
                        }

                        val responseStrongEtag = OfflineMapPartialDownloadStore.normalizeStrongEtag(downloadStream.etag)
                        val responseLastModified = downloadStream.lastModified?.trim()?.takeIf { it.isNotEmpty() }
                        val metaToPersist = OfflineMapPartialMeta(
                            url = url,
                            etag = responseStrongEtag ?: existingMeta?.takeIf { appendMode }?.etag,
                            lastModified = responseLastModified ?: existingMeta?.takeIf { appendMode }?.lastModified,
                            totalBytes = authoritativeTotalBytes
                        )
                        OfflineMapPartialDownloadStore.writeMeta(metaFile, metaToPersist)

                        if (startOffset > 0L) {
                            onProgress(bytesDownloaded, progressTotalBytes)
                        }

                        FileOutputStream(partFile, appendMode).use { output ->
                            try {
                                val buffer = ByteArray(STREAM_BUFFER_BYTES)
                                var read = input.read(buffer)
                                while (read >= 0) {
                                    if (isExplicitlyCancelled()) {
                                        return@use
                                    }
                                    if (isStopped()) {
                                        return@use
                                    }
                                    if (read > 0) {
                                        output.write(buffer, 0, read)
                                        bytesReadThisAttempt += read.toLong()
                                        bytesDownloaded += read.toLong()
                                        onProgress(bytesDownloaded, progressTotalBytes)
                                    }
                                    read = input.read(buffer)
                                }
                            } finally {
                                try {
                                    output.fd.sync()
                                } catch (_: Exception) {
                                    // Best-effort sync
                                }
                            }
                        }
                    }

                    if (isExplicitlyCancelled()) {
                        OfflineMapPartialDownloadStore.deletePartialArtifacts(partFile, metaFile)
                        return OfflineMapDownloadOutcome.Cancelled
                    }
                    if (isStopped()) {
                        return OfflineMapDownloadOutcome.Interrupted(
                            ERR_IO_ERROR,
                            "Worker stopped mid-stream; preserved $bytesDownloaded bytes"
                        )
                    }

                    if (downloadStream.contentLengthBytes > 0L &&
                        bytesReadThisAttempt != downloadStream.contentLengthBytes
                    ) {
                        OfflineMapPartialDownloadStore.deletePartialArtifacts(partFile, metaFile)
                        return OfflineMapDownloadOutcome.Failure(
                            ERR_TRUNCATED_DOWNLOAD,
                            "Attempt read $bytesReadThisAttempt bytes != Content-Length ${downloadStream.contentLengthBytes}"
                        )
                    }

                    if (authoritativeTotalBytes > 0L && bytesDownloaded != authoritativeTotalBytes) {
                        OfflineMapPartialDownloadStore.deletePartialArtifacts(partFile, metaFile)
                        return OfflineMapDownloadOutcome.Failure(
                            ERR_TRUNCATED_DOWNLOAD,
                            "Cumulative $bytesDownloaded bytes != authoritative total $authoritativeTotalBytes"
                        )
                    }
                    if (authoritativeTotalBytes <= 0L && bytesDownloaded <= 0L) {
                        OfflineMapPartialDownloadStore.deletePartialArtifacts(partFile, metaFile)
                        return OfflineMapDownloadOutcome.Failure(
                            ERR_TRUNCATED_DOWNLOAD,
                            "Empty chunked HTTP 200 download payload"
                        )
                    }

                    return OfflineMapZipExtractor.finalizeDownloadedPart(
                        url = url,
                        files = OfflineMapPartFiles(mapsDir, safeFileName, partFile, metaFile, targetFile),
                        callbacks = OfflineMapPartCallbacks(
                            availableBytesProvider = availableBytesProvider,
                            onProgress = onProgress,
                            isExplicitlyCancelled = isExplicitlyCancelled,
                            isStopped = isStopped,
                            onAtomicInstall = onAtomicInstall
                        )
                    )
                } catch (e: HttpRangeNotSatisfiableException) {
                    val sizeMatches = resumeOffset > 0L &&
                        existingMeta != null &&
                        (
                            e.unsatisfiableTotalBytes == resumeOffset ||
                                (e.unsatisfiableTotalBytes < 0L && existingMeta.totalBytes == resumeOffset)
                            )
                    if (sizeMatches) {
                        val finalized = OfflineMapZipExtractor.finalizeDownloadedPart(
                            url = url,
                            files = OfflineMapPartFiles(mapsDir, safeFileName, partFile, metaFile, targetFile),
                            callbacks = OfflineMapPartCallbacks(
                                availableBytesProvider = availableBytesProvider,
                                onProgress = onProgress,
                                isExplicitlyCancelled = isExplicitlyCancelled,
                                isStopped = isStopped,
                                onAtomicInstall = onAtomicInstall
                            )
                        )
                        if (shouldReturnFinalizedOutcome(finalized)) {
                            return finalized
                        }
                    }
                    OfflineMapPartialDownloadStore.deletePartialArtifacts(partFile, metaFile)
                    if (attempt == 0 && resumeOffset > 0L) {
                        continue
                    }
                    return OfflineMapDownloadOutcome.Failure(
                        ERR_HTTP_ERROR,
                        e.message ?: "HTTP 416 Range Not Satisfiable"
                    )
                } catch (e: HttpStatusException) {
                    if (isRetriableHttpStatus(e.statusCode)) {
                        return OfflineMapDownloadOutcome.Interrupted(
                            ERR_HTTP_ERROR,
                            e.message ?: "Transient HTTP ${e.statusCode}",
                            retriable = true
                        )
                    }
                    OfflineMapPartialDownloadStore.deletePartialArtifacts(partFile, metaFile)
                    return OfflineMapDownloadOutcome.Failure(ERR_HTTP_ERROR, e.message ?: "HTTP error")
                } catch (e: SecurityException) {
                    OfflineMapPartialDownloadStore.deletePartialArtifacts(partFile, metaFile)
                    return OfflineMapDownloadOutcome.Failure(ERR_UNTRUSTED_URL, e.message ?: "Untrusted redirect")
                } catch (e: IOException) {
                    if (isExplicitlyCancelled()) {
                        OfflineMapPartialDownloadStore.deletePartialArtifacts(partFile, metaFile)
                        return OfflineMapDownloadOutcome.Cancelled
                    }
                    return OfflineMapDownloadOutcome.Interrupted(
                        ERR_IO_ERROR,
                        e.message ?: "Transient I/O error",
                        retriable = true
                    )
                } catch (ce: CancellationException) {
                    if (isExplicitlyCancelled()) {
                        OfflineMapPartialDownloadStore.deletePartialArtifacts(partFile, metaFile)
                    }
                    throw ce
                } catch (e: Exception) {
                    OfflineMapPartialDownloadStore.deletePartialArtifacts(partFile, metaFile)
                    if (isExplicitlyCancelled()) {
                        return OfflineMapDownloadOutcome.Cancelled
                    }
                    return OfflineMapDownloadOutcome.Failure(ERR_IO_ERROR, e.message ?: "I/O error")
                }
            }

            OfflineMapPartialDownloadStore.deletePartialArtifacts(partFile, metaFile)
            return OfflineMapDownloadOutcome.Failure(ERR_HTTP_ERROR, "Download did not complete after restart")
        }

        private fun shouldReturnFinalizedOutcome(outcome: OfflineMapDownloadOutcome): Boolean = when (outcome) {
            is OfflineMapDownloadOutcome.Success,
            is OfflineMapDownloadOutcome.Cancelled,
            is OfflineMapDownloadOutcome.Interrupted -> true
            is OfflineMapDownloadOutcome.Failure -> outcome.errorCode == ERR_INSUFFICIENT_SPACE
        }
    }
}
