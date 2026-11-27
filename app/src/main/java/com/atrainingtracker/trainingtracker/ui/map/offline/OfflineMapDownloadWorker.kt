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

import android.content.Context
import android.util.Log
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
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
 * Pure stream response abstraction enabling deterministic unit testing of
 * [OfflineMapDownloadWorker.executeDownloadCore] without live network sockets.
 */
data class OfflineMapDownloadStream(
    val inputStream: InputStream,
    val contentLengthBytes: Long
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

    data object Cancelled : OfflineMapDownloadOutcome
}

/**
 * Resilient `WorkManager` [CoroutineWorker] downloading official Mapsforge v5 `.map` files
 * over HTTPS with atomic `.part` staging, binary header verification, storage-space checks,
 * progress reporting, and guaranteed partial-file cleanup (`REQ-MAP-072.2`).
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
        val workIdStr = id.toString()

        val completionHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause is CancellationException) {
                activeCallsByWorkId[workIdStr]?.cancel()
            }
        }

        return@withContext downloadExecutionMutex.withLock {
            activeWorkIdByRegion[regionId] = workIdStr
            val isCancelledCheck = { isStopped || cancelledWorkIds.contains(workIdStr) }
            try {
                if (isCancelledCheck()) {
                    Log.i(TAG, "Cancelled offline map download before start for region=$regionId")
                    return@withLock Result.failure(
                        workDataOf(
                            KEY_REGION_ID to regionId,
                            KEY_ERROR_CODE to ERR_CANCELLED
                        )
                    )
                }

                val mapsDir = OfflineMapStorage.getMapsDirectory(applicationContext, createIfMissing = true)
                    ?: return@withLock Result.failure(
                        workDataOf(
                            KEY_REGION_ID to regionId,
                            KEY_ERROR_CODE to ERR_STORAGE_UNAVAILABLE
                        )
                    )

                var lastProgressEmitMs = 0L
                var lastProgressPercent = -1

                val outcome = executeDownloadCore(
                    url = url,
                    rawFileName = rawFileName,
                    expectedBytes = expectedBytes,
                    mapsDir = mapsDir,
                    availableBytesProvider = OfflineMapStorage::getAvailableBytes,
                    streamOpener = { downloadUrl ->
                        streamOpenerOverrideForTesting?.invoke(downloadUrl)
                            ?: openHttpsStream(downloadUrl, workIdStr)
                    },
                    onProgress = { downloaded, total ->
                        val now = System.currentTimeMillis()
                        val percent = if (total > 0L) {
                            ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                        } else {
                            -1
                        }
                        val shouldEmit = (now - lastProgressEmitMs >= PROGRESS_THROTTLE_MS) ||
                            (percent >= 0 && percent != lastProgressPercent && (percent == 100 || percent - lastProgressPercent >= 2))
                        if (shouldEmit) {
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
                    },
                    isCancelled = isCancelledCheck,
                    onAtomicInstall = { partFile, targetFile ->
                        OfflineMapTileProviderManager.runWithClosedHandles(applicationContext) {
                            OfflineMapRepository.atomicReplaceFile(partFile, targetFile)
                        }
                    }
                )

                when (outcome) {
                    is OfflineMapDownloadOutcome.Success -> {
                        Log.i(TAG, "Downloaded offline map ${outcome.file.name} (${outcome.file.length()} bytes)")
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
                val wasExplicitlyCancelled = cancelledWorkIds.remove(workIdStr)
                completionHandle?.dispose()
                activeCallsByWorkId.remove(workIdStr)
                activeWorkIdByRegion.remove(regionId, workIdStr)
                // Preserve active slot on constraint-loss / OS-preemption stops (isStopped == true
                // without explicit user cancel) so WorkManager's re-enqueued WorkSpec never runs
                // concurrently with a prematurely promoted region.
                if (!isStopped && !wasExplicitlyCancelled) {
                    completeActiveAndPromoteNext(applicationContext, regionId, workIdStr)
                }
            }
        }
    }

    private fun openHttpsStream(url: String, workId: String): OfflineMapDownloadStream {
        if (isStopped || cancelledWorkIds.contains(workId)) {
            throw InterruptedIOException("Download cancelled")
        }
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .get()
            .build()
        val call = sharedHttpClient.newCall(request)
        activeCallsByWorkId[workId] = call
        if (isStopped || cancelledWorkIds.contains(workId)) {
            call.cancel()
            throw InterruptedIOException("Download cancelled")
        }
        val response = call.execute()
        if (!response.isSuccessful) {
            val code = response.code
            response.close()
            throw HttpStatusException(code)
        }
        val allHopsHttps = generateSequence(response) { it.priorResponse }
            .all { it.request.url.isHttps }
        if (!allHopsHttps) {
            val finalUrl = response.request.url
            response.close()
            throw SecurityException("Refused non-HTTPS redirect hop ending at $finalUrl")
        }
        val body = response.body
        val length = body.contentLength()
        return OfflineMapDownloadStream(
            inputStream = body.byteStream(),
            contentLengthBytes = length
        )
    }

    private class HttpStatusException(val statusCode: Int) :
        Exception("HTTP status $statusCode")

    companion object {
        private const val TAG = "OfflineMapDownloadWorker"
        private const val USER_AGENT = "aTrainingTracker/5.0 (OfflineMaps)"
        private const val STREAM_BUFFER_BYTES = 64 * 1024
        private const val PROGRESS_THROTTLE_MS = 250L

        const val TAG_OFFLINE_MAP_DOWNLOAD = "offline_map_download"
        const val REGION_TAG_PREFIX = "offline_map_region_"
        const val TIMESTAMP_TAG_PREFIX = "offline_map_ts_"
        const val UNIQUE_WORK_PREFIX = "offline_map_dl_"

        const val KEY_REGION_ID = "region_id"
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
                .build()
        }

        private val downloadExecutionMutex = Mutex()
        private val activeCallsByWorkId = ConcurrentHashMap<String, Call>()
        private val activeWorkIdByRegion = ConcurrentHashMap<String, String>()
        private val cancelledWorkIds: MutableSet<String> = ConcurrentHashMap.newKeySet()

        @Volatile
        internal var streamOpenerOverrideForTesting: ((String) -> OfflineMapDownloadStream)? = null

        fun uniqueWorkName(regionId: String): String = "$UNIQUE_WORK_PREFIX$regionId"

        fun regionTag(regionId: String): String = "$REGION_TAG_PREFIX$regionId"

        fun timestampTag(enqueuedAtMs: Long): String = "$TIMESTAMP_TAG_PREFIX$enqueuedAtMs"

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
                activatedAtMs = 0L
            )
            val outcome = OfflineMapDownloadQueue.enqueueOrQueue(context, request, nowMs = nowMs) { item ->
                enqueueSingleWorkManagerRequest(context, item)
            }
            return outcome != OfflineMapDownloadQueue.EnqueueOutcome.Failed
        }

        /**
         * Cancels an active or queued regional download cleanly (`REQ-MAP-072.2`, `ATT-9773`).
         * Active-vs-pending classification and cancellation execute atomically inside
         * [OfflineMapDownloadQueue.cancelRegion] to prevent TOCTOU races when a queued region is
         * promoted to active concurrently. Cancelling the active region aborts its HTTP call and
         * immediately promotes the next queued region; cancelling a queued region removes only
         * that region without disturbing the active download.
         */
        fun cancelDownload(context: Context, regionId: String): Boolean {
            return try {
                val outcome = OfflineMapDownloadQueue.cancelRegion(
                    context = context,
                    regionId = regionId,
                    onCancelActive = { active ->
                        cancelActiveWorkAndCall(context, regionId, active.workId)
                    },
                    onStartNext = { next ->
                        enqueueSingleWorkManagerRequest(context, next)
                    }
                )
                if (outcome is OfflineMapDownloadQueue.CancelOutcome.NotInQueue) {
                    cancelActiveWorkAndCall(context, regionId, knownWorkId = null)
                }
                true
            } catch (t: Throwable) {
                Log.w(TAG, "Unable to cancel offline map download for $regionId", t)
                false
            }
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
            return OfflineMapDownloadQueue.completeActiveAndPromoteNext(context, regionId, workId) { next ->
                enqueueSingleWorkManagerRequest(context, next)
            }
        }

        @JvmOverloads
        internal fun reconcileQueueWithWorkInfos(
            context: Context,
            workInfos: List<WorkInfo>,
            nowMs: Long = OfflineMapDownloadQueue.currentTimeMs()
        ): Boolean {
            return OfflineMapDownloadQueue.reconcileWithWorkInfos(context, workInfos, nowMs) { next ->
                enqueueSingleWorkManagerRequest(context, next)
            }
        }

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
                    .putString(KEY_DOWNLOAD_URL, item.downloadUrl)
                    .putString(KEY_FILE_NAME, item.fileName)
                    .putLong(KEY_EXPECTED_BYTES, item.expectedBytes)
                    .build()

                val request = OneTimeWorkRequestBuilder<OfflineMapDownloadWorker>()
                    .setConstraints(constraints)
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
            } catch (t: Throwable) {
                Log.w(TAG, "Unable to enqueue offline map download for ${item.regionId}", t)
                null
            }
        }

        /**
         * Maps WorkManager [WorkInfo] snapshots tagged with [TAG_OFFLINE_MAP_DOWNLOAD] (and optional
         * [OfflineMapDownloadQueueSnapshot]) into UI-consumable per-region [OfflineMapDownloadState]
         * entries.
         *
         * Active states (`RUNNING`, `ENQUEUED`) always take precedence over terminal states;
         * among terminal states, the most recently enqueued [WorkInfo] wins so a newer `FAILED`
         * retry is never masked by an older `SUCCEEDED` record.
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

        internal fun resetForTesting(context: Context? = null) {
            streamOpenerOverrideForTesting = null
            cancelledWorkIds.clear()
            activeCallsByWorkId.values.forEach { it.cancel() }
            activeCallsByWorkId.clear()
            activeWorkIdByRegion.clear()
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
         * Pure, deterministic download state-machine core verified directly by JVM/Robolectric
         * unit tests (`TST-MAP-075.2`).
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

            val preAvailable = availableBytesProvider(mapsDir)
            if (preAvailable >= 0L && expectedBytes > 0L) {
                val needed = expectedBytes + OfflineMapRepository.MIN_FREE_STORAGE_MARGIN_BYTES
                if (preAvailable < needed) {
                    return OfflineMapDownloadOutcome.Failure(
                        ERR_INSUFFICIENT_SPACE,
                        "Available $preAvailable < required $needed"
                    )
                }
            }

            val partFile = File(mapsDir, "$safeFileName${OfflineMapStorage.PART_FILE_EXTENSION}")
            if (partFile.exists()) {
                partFile.delete()
            }

            try {
                if (isCancelled()) {
                    return OfflineMapDownloadOutcome.Cancelled
                }

                val downloadStream = streamOpener(url)
                var bytesDownloaded = 0L
                downloadStream.inputStream.use { input ->
                    val totalBytes = if (downloadStream.contentLengthBytes > 0L) {
                        downloadStream.contentLengthBytes
                    } else {
                        expectedBytes.coerceAtLeast(0L)
                    }

                    val postAvailable = availableBytesProvider(mapsDir)
                    if (postAvailable >= 0L && totalBytes > 0L) {
                        val needed = totalBytes + OfflineMapRepository.MIN_FREE_STORAGE_MARGIN_BYTES
                        if (postAvailable < needed) {
                            return OfflineMapDownloadOutcome.Failure(
                                ERR_INSUFFICIENT_SPACE,
                                "Available $postAvailable < Content-Length + margin ($needed)"
                            )
                        }
                    }

                    FileOutputStream(partFile).use { output ->
                        val buffer = ByteArray(STREAM_BUFFER_BYTES)
                        var read = input.read(buffer)
                        while (read >= 0) {
                            if (isCancelled()) {
                                partFile.delete()
                                return OfflineMapDownloadOutcome.Cancelled
                            }
                            if (read > 0) {
                                output.write(buffer, 0, read)
                                bytesDownloaded += read.toLong()
                                onProgress(bytesDownloaded, totalBytes)
                            }
                            read = input.read(buffer)
                        }
                        output.fd.sync()
                    }
                }

                if (isCancelled()) {
                    partFile.delete()
                    return OfflineMapDownloadOutcome.Cancelled
                }

                if (downloadStream.contentLengthBytes > 0L &&
                    bytesDownloaded != downloadStream.contentLengthBytes
                ) {
                    partFile.delete()
                    return OfflineMapDownloadOutcome.Failure(
                        ERR_TRUNCATED_DOWNLOAD,
                        "Downloaded $bytesDownloaded bytes != Content-Length ${downloadStream.contentLengthBytes}"
                    )
                }

                val header = OfflineMapHeaderParser.parse(partFile)
                if (header == null) {
                    partFile.delete()
                    return OfflineMapDownloadOutcome.Failure(
                        ERR_INVALID_MAP_HEADER,
                        "Downloaded file failed Mapsforge binary header validation"
                    )
                }

                val installed = onAtomicInstall(partFile, targetFile)
                if (!installed || !targetFile.isFile) {
                    partFile.delete()
                    return OfflineMapDownloadOutcome.Failure(
                        ERR_IO_ERROR,
                        "Atomic move from ${partFile.name} to ${targetFile.name} failed"
                    )
                }

                onProgress(targetFile.length(), targetFile.length())
                return OfflineMapDownloadOutcome.Success(targetFile, header)
            } catch (e: HttpStatusException) {
                partFile.delete()
                return OfflineMapDownloadOutcome.Failure(ERR_HTTP_ERROR, e.message ?: "HTTP error")
            } catch (e: SecurityException) {
                partFile.delete()
                return OfflineMapDownloadOutcome.Failure(ERR_UNTRUSTED_URL, e.message ?: "Untrusted redirect")
            } catch (t: Throwable) {
                partFile.delete()
                if (isCancelled()) {
                    return OfflineMapDownloadOutcome.Cancelled
                }
                return OfflineMapDownloadOutcome.Failure(ERR_IO_ERROR, t.message ?: "I/O error")
            }
        }
    }
}
