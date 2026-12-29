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

package com.atrainingtracker.banalservice.devices.raw

import android.content.Context
import android.os.Build
import android.os.SystemClock
import com.atrainingtracker.BuildConfig
import com.atrainingtracker.banalservice.devices.radar.RadarTarget
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.GZIPOutputStream

/**
 * Bounded, crash-safe streaming recorder for raw cycling radar frames (BLE V2 `6a4e3204`,
 * BLE V1 `6a4e3203`, and ANT+ Pages `0x30`/`0x31`) writing
 * `files/raw_sensor/<fileBaseName>.radar_raw.csv.gz` synchronized to `CLOCK_BOOTTIME`
 * (`REQ-EXP-056.1`–`REQ-EXP-056.4`, `ATT-10547`).
 *
 * Mirrors [SmartphoneRawTelemetryRecorder]:
 * - Opt-in via `recordSmartphoneRawTelemetryEnabled` (`false` by default -> zero files/writers/allocations)
 * - Lazy `.tmp` open on first frame (non-radar workouts leave zero orphan files)
 * - Bounded `Channel(capacity = 8192, BufferOverflow.DROP_OLDEST)` with exact dropped-frame accounting
 * - Zero `String.format` hot-loop allocations (single reusable `StringBuilder` in IO drain loop)
 * - IO-thread-local `salvagedFrameSeqOffset` preserving strict monotonic `frameSeq` across crash resume
 * - Periodic flush (`<= 256` rows / `<= 5 s`) into `GZIPOutputStream(..., syncFlush = true)`
 * - Private `CoroutineScope` cancelled on [stop] / bounded [stopBlocking], drained outside `sessionLock`
 */
class RadarRawTelemetryRecorder(
    private val targetFile: File,
    metadata: RadarRawMetadata,
    private val resumeExisting: Boolean = false,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val channelCapacity: Int = CHANNEL_CAPACITY,
    private val onBeforeDrainRow: (() -> Unit)? = null,
    val fileBaseName: String = targetFile.name.removeSuffix(SIDECAR_EXTENSION)
) {
    private val metadataLock = Any()

    @Volatile
    private var currentMetadata: RadarRawMetadata = metadata
    private val tempFile = File(targetFile.parentFile, "${targetFile.name}$TMP_EXTENSION")
    private val droppedFrameCount = AtomicLong(0L)
    private val writtenRowCount = AtomicLong(0L)
    private val frameSeqCounter = AtomicLong(0L)
    private val isStopped = AtomicBoolean(false)

    private val channel = Channel<RadarRawTelemetryRow>(
        capacity = channelCapacity,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
        onUndeliveredElement = { droppedFrameCount.incrementAndGet() }
    )

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private var writeJob: Job? = null

    private class WriterHandle(
        val gzipOut: GZIPOutputStream,
        val writer: BufferedWriter,
        val salvagedFrameSeqOffset: Long,
        val initialWrittenMetadata: RadarRawMetadata
    )

    /** Starts the single IO drain coroutine. Does not open disk files until the first frame or resume salvage. */
    fun start() {
        if (writeJob != null || isStopped.get()) return
        writeJob = scope.launch {
            drainLoop()
        }
    }

    private suspend fun drainLoop() {
        var handle: WriterHandle? = null
        var openAttempted = false
        var salvagedFrameSeqOffset = 0L
        var rowsSinceFlush = 0
        var lastFlushMs = System.currentTimeMillis()
        val lineBuilder = StringBuilder(LINE_BUILDER_CAPACITY)

        fun ensureOpen(): BufferedWriter? {
            if (!openAttempted) {
                openAttempted = true
                handle = openWriter()
                salvagedFrameSeqOffset = handle?.salvagedFrameSeqOffset ?: 0L
            }
            return handle?.writer
        }

        try {
            if (resumeExisting && hasExistingArchiveData()) {
                ensureOpen()
            }
            for (row in channel) {
                onBeforeDrainRow?.invoke()
                val bw = ensureOpen() ?: continue
                lineBuilder.setLength(0)
                row.appendCsvLine(lineBuilder, frameSeqOverride = row.frameSeq + salvagedFrameSeqOffset)
                bw.write(lineBuilder.toString())
                bw.newLine()
                writtenRowCount.incrementAndGet()
                rowsSinceFlush++
                val nowMs = System.currentTimeMillis()
                if (rowsSinceFlush >= FLUSH_INTERVAL_ROWS || (nowMs - lastFlushMs) >= FLUSH_INTERVAL_MS) {
                    bw.flush()
                    rowsSinceFlush = 0
                    lastFlushMs = nowMs
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Best-effort cleanup in finally block
        } finally {
            closeAndFinalize(handle)
        }
    }

    private fun hasExistingArchiveData(): Boolean =
        (tempFile.exists() && tempFile.length() > 0L) ||
            (targetFile.exists() && targetFile.length() > 0L)

    private fun openWriter(): WriterHandle? = try {
        val parent = targetFile.parentFile
        if (parent != null && !parent.exists()) {
            parent.mkdirs()
        }
        val salvageFile = if (resumeExisting) {
            RadarRawSidecarRecovery.prepareSalvageSource(tempFile, targetFile)
        } else {
            if (tempFile.exists()) tempFile.delete()
            null
        }
        val gOut = GZIPOutputStream(FileOutputStream(tempFile), true)
        val bw = BufferedWriter(OutputStreamWriter(gOut, StandardCharsets.UTF_8))
        val initialMeta: RadarRawMetadata
        val seqOffset = if (salvageFile != null) {
            val fallbackMeta = synchronized(metadataLock) { currentMetadata }
            val result = RadarRawSidecarRecovery.salvageIntoWriter(salvageFile, bw, fallbackMeta)
            writtenRowCount.addAndGet(result.salvagedRowCount)
            initialMeta = result.metadata
            mergeSalvagedMetadata(result.metadata)
            result.maxFrameSeq
        } else {
            val snapshot = synchronized(metadataLock) { currentMetadata }
            RadarRawSidecarRecovery.writeHeader(bw, snapshot)
            initialMeta = snapshot
            0L
        }
        bw.flush()
        WriterHandle(gOut, bw, seqOffset, initialMeta)
    } catch (_: IOException) {
        null
    }

    private fun closeAndFinalize(handle: WriterHandle?) {
        try {
            handle?.writer?.flush()
        } catch (_: IOException) {
            // Best-effort flush on close
        }
        try {
            handle?.writer?.close()
        } catch (_: IOException) {
            // Best-effort writer close
        }
        try {
            handle?.gzipOut?.close()
        } catch (_: IOException) {
            // Best-effort gzip close
        }
        finalizeTempFile(handle?.initialWrittenMetadata)
    }

    private fun finalizeTempFile(initialWrittenMetadata: RadarRawMetadata?) {
        if (writtenRowCount.get() <= 0L || !tempFile.exists() || tempFile.length() <= 0L) {
            if (tempFile.exists()) tempFile.delete()
            return
        }
        val finalMeta = synchronized(metadataLock) { currentMetadata }
        var finalizedByRewrite = false
        if (initialWrittenMetadata != null && finalMeta != initialWrittenMetadata) {
            val stagingFile = File(
                targetFile.parentFile,
                "${targetFile.name}${RadarRawSidecarRecovery.RECOVERED_TMP_SUFFIX}"
            )
            finalizedByRewrite = RawSidecarAtomicFileMover.rewriteWithSingleHeader(
                sourceFile = tempFile,
                stagingFile = stagingFile,
                targetFile = targetFile,
                headerLine = finalMeta.toHeaderLine(),
                metadataPrefix = RadarRawMetadata.METADATA_PREFIX,
                csvHeaderPrefix = RadarRawTelemetryRow.CSV_HEADER,
                defaultCsvHeaderLine = RadarRawTelemetryRow.CSV_HEADER
            )
            if (finalizedByRewrite) {
                tempFile.delete()
            }
        }
        if (!finalizedByRewrite) {
            RawSidecarAtomicFileMover.moveAtomically(tempFile, targetFile)
        }
    }

    internal fun updateMetadataSport(sportId: Long) {
        if (sportId <= 0L) return
        synchronized(metadataLock) {
            val base = currentMetadata
            val isDowngrade = base.sportId > UNRESOLVED_SPORT_ID && sportId <= UNRESOLVED_SPORT_ID
            if (!isDowngrade && base.sportId != sportId) {
                currentMetadata = base.copy(sportId = sportId)
            }
        }
    }

    private fun mergeSalvagedMetadata(salvaged: RadarRawMetadata): RadarRawMetadata = synchronized(metadataLock) {
        val cur = currentMetadata
        val resolvedSportId = when {
            cur.sportId > UNRESOLVED_SPORT_ID -> cur.sportId
            salvaged.sportId > UNRESOLVED_SPORT_ID -> salvaged.sportId
            cur.sportId > 0L -> cur.sportId
            else -> salvaged.sportId
        }
        val merged = salvaged.copy(
            schemaVersion = cur.schemaVersion,
            appVersion = salvaged.appVersion.ifBlank { cur.appVersion },
            deviceModel = salvaged.deviceModel.ifBlank { cur.deviceModel },
            sessionStartTimeMs = salvaged.sessionStartTimeMs.takeIf { it > 0L } ?: cur.sessionStartTimeMs,
            sportId = resolvedSportId
        )
        currentMetadata = merged
        merged
    }

    /** Non-blocking row enqueue from BLE/ANT+ callbacks. Never blocks calling thread. */
    fun record(row: RadarRawTelemetryRow) {
        if (isStopped.get()) return
        val result = channel.trySend(row)
        if (!result.isSuccess) {
            droppedFrameCount.incrementAndGet()
        }
    }

    /** Records a wire frame plus all decoded [targets] under a single monotonic `frameSeq`. */
    fun recordFrame(
        elapsedRealtimeNs: Long,
        epochMs: Long,
        protocol: RadarRawProtocol,
        sourceId: String,
        payload: ByteArray?,
        targets: List<RadarTarget>?
    ) {
        if (isStopped.get()) return
        val seq = frameSeqCounter.incrementAndGet()
        val cleanSource = RadarRawTelemetryRow.sanitizeSourceId(sourceId)
        val hex = RadarRawTelemetryRow.bytesToHex(payload)
        if (targets.isNullOrEmpty()) {
            record(RadarRawTelemetryRow.emptyFrame(elapsedRealtimeNs, epochMs, seq, protocol, cleanSource, hex))
            return
        }
        val count = targets.size
        val frame = RadarRawFrameHeader(elapsedRealtimeNs, epochMs, seq, protocol, cleanSource, hex)
        for (idx in 0 until count) {
            record(RadarRawTelemetryRow.fromTarget(frame, count, idx, targets[idx]))
        }
    }

    /** Closes the channel, waits for atomic `.tmp` finalization, and cancels the private [CoroutineScope]. */
    suspend fun stop() {
        if (!isStopped.compareAndSet(false, true)) return
        channel.close()
        try {
            writeJob?.join()
        } finally {
            scope.cancel()
        }
    }

    /** Timeout-bounded synchronous stop helper for Java lifecycle callers (`TrackerService`). */
    @JvmOverloads
    fun stopBlocking(timeoutMs: Long = STOP_TIMEOUT_MS): Boolean {
        val completed = runBlocking {
            withTimeoutOrNull(timeoutMs) {
                stop()
                true
            }
        }
        return if (completed == null) {
            isStopped.set(true)
            channel.close()
            scope.cancel()
            false
        } else {
            true
        }
    }

    /**
     * Non-blocking async stop initiation: closes the channel so buffered rows drain with
     * `dropped = 0` on the existing IO `writeJob` (`REQ-TRK-109.1`).
     */
    internal fun beginAsyncStop(): Job? {
        isStopped.set(true)
        channel.close()
        return writeJob
    }

    internal fun cancelScopeAfterAsyncDrain() {
        scope.cancel()
    }

    fun isStopped(): Boolean = isStopped.get()

    fun getDroppedFrameCount(): Long = droppedFrameCount.get()

    fun getWrittenRowCount(): Long = writtenRowCount.get()

    fun getTempFile(): File = tempFile

    fun getTargetFile(): File = targetFile

    companion object {
        const val RAW_SENSOR_DIR = "raw_sensor"
        const val SIDECAR_EXTENSION = ".radar_raw.csv.gz"
        const val TMP_EXTENSION = ".tmp"
        const val CHANNEL_CAPACITY = 8192
        const val FLUSH_INTERVAL_ROWS = 256
        const val FLUSH_INTERVAL_MS = 5_000L
        const val STOP_TIMEOUT_MS = 5_000L
        private const val LINE_BUILDER_CAPACITY = 192
        private const val UNRESOLVED_SPORT_ID = 1L

        @Volatile
        private var activeRecorder: RadarRawTelemetryRecorder? = null

        @Volatile
        private var enabledOverrideForTests: Boolean? = null

        @Volatile
        internal var elapsedRealtimeNanosProvider: () -> Long = { defaultElapsedRealtimeNanos() }

        @Volatile
        internal var wallClockMsProvider: () -> Long = { System.currentTimeMillis() }

        private val sessionLock = Any()
        private val drainingByFileBaseName = HashMap<String, CountDownLatch>()
        private var sessionGeneration: Long = 0L

        private data class DetachedSession(
            val recorder: RadarRawTelemetryRecorder?,
            val drainLatch: CountDownLatch?,
            val sameFileLatch: CountDownLatch?,
            val generation: Long
        )

        private fun detachActiveLocked(targetFileBaseName: String?): DetachedSession {
            val gen = ++sessionGeneration
            val prev = activeRecorder
            activeRecorder = null
            val prevLatch = prev?.let {
                CountDownLatch(1).also { latch -> drainingByFileBaseName[it.fileBaseName] = latch }
            }
            val sameFileLatch = targetFileBaseName?.let { drainingByFileBaseName[it] }
            return DetachedSession(prev, prevLatch, sameFileLatch, gen)
        }

        private fun drainDetachedOutsideLock(
            detached: DetachedSession,
            awaitSameFileOnly: Boolean,
            sameFileTimeoutMs: Long = DetachedRawSidecarHandle.ASYNC_FINALIZE_TIMEOUT_MS
        ): Boolean {
            val prev = detached.recorder
            val prevLatch = detached.drainLatch
            if (prev != null && prevLatch != null) {
                try {
                    prev.stopBlocking()
                } finally {
                    synchronized(sessionLock) {
                        if (drainingByFileBaseName[prev.fileBaseName] === prevLatch) {
                            drainingByFileBaseName.remove(prev.fileBaseName)
                        }
                    }
                    prevLatch.countDown()
                }
            }
            val sameLatch = detached.sameFileLatch
            if (awaitSameFileOnly && sameLatch != null && sameLatch !== prevLatch) {
                return runCatching { sameLatch.await(sameFileTimeoutMs, TimeUnit.MILLISECONDS) }
                    .getOrDefault(false)
            }
            return true
        }

        /** Returns unified `CLOCK_BOOTTIME` nanoseconds aligned with `.phone_raw.csv.gz`. */
        @JvmStatic
        fun currentElapsedRealtimeNanos(): Long = elapsedRealtimeNanosProvider()

        private fun defaultElapsedRealtimeNanos(): Long = try {
            val ns = SystemClock.elapsedRealtimeNanos()
            if (ns > 0L) ns else System.nanoTime()
        } catch (_: Throwable) {
            System.nanoTime()
        }

        /**
         * Returns `files/raw_sensor`, or `null` if [context] lacks a valid non-blank `filesDir`
         * (safe in plain-JVM MockK tests where Objenesis may produce `File` with blank/null `path`).
         */
        @JvmStatic
        fun getRawSensorDir(context: Context?): File? {
            if (context == null) return null
            return try {
                val filesDir = context.filesDir
                if (filesDir == null || filesDir.path.isNullOrBlank()) null else File(filesDir, RAW_SENSOR_DIR)
            } catch (_: Throwable) {
                null
            }
        }

        /** Returns the finalized `.radar_raw.csv.gz` sidecar [File] for [fileBaseName]. */
        @JvmStatic
        fun getSidecarFile(context: Context?, fileBaseName: String?): File? =
            if (fileBaseName.isNullOrBlank()) {
                null
            } else {
                getRawSensorDir(context)?.let { dir -> File(dir, "$fileBaseName$SIDECAR_EXTENSION") }
            }

        /** Returns the active `.radar_raw.csv.gz.tmp` staging [File] for [fileBaseName]. */
        @JvmStatic
        fun getTempSidecarFile(context: Context?, fileBaseName: String?): File? {
            val sidecar = getSidecarFile(context, fileBaseName) ?: return null
            return File(sidecar.parentFile, "${sidecar.name}$TMP_EXTENSION")
        }

        /**
         * Non-blocking O(1) check piggybacking on the existing *"Record Smartphone Raw Telemetry"*
         * preference (`recordSmartphoneRawTelemetryEnabled`, `REQ-EXP-056.1`).
         */
        @JvmStatic
        fun isEnabled(context: Context?): Boolean =
            enabledOverrideForTests ?: if (context == null) {
                false
            } else {
                try {
                    SettingsDataStoreJavaHelper.isRecordSmartphoneRawTelemetryEnabled(context)
                } catch (_: Throwable) {
                    false
                }
            }

        /** Fast lock-free check whether an active radar recording session is running. */
        @JvmStatic
        fun isRecordingActive(): Boolean = activeRecorder != null

        /**
         * Returns `true` while [fileBaseName] is actively recording or draining its `.tmp` archive,
         * guarding export/bundle salvage from touching live staging files (`REQ-EXP-056.3`, `.4`).
         */
        @JvmStatic
        fun isSessionActiveOrDraining(fileBaseName: String?): Boolean {
            if (fileBaseName.isNullOrBlank()) return false
            return synchronized(sessionLock) {
                activeRecorder?.fileBaseName == fileBaseName || drainingByFileBaseName.containsKey(fileBaseName)
            }
        }

        /** Starts a fresh active session when opted in. Strict no-op when disabled. */
        @JvmStatic
        fun startActiveSession(
            context: Context?,
            fileBaseName: String?,
            sportId: Long
        ): RadarRawTelemetryRecorder? {
            val target = resolveEligibleTarget(context, fileBaseName) ?: return null
            val base = fileBaseName!!
            val detached = synchronized(sessionLock) { detachActiveLocked(base) }
            return if (!drainDetachedOutsideLock(detached, awaitSameFileOnly = true)) {
                null
            } else {
                synchronized(sessionLock) {
                    if (detached.generation != sessionGeneration) {
                        null
                    } else {
                        activateRecorderLocked(target, base, sportId, resumeExisting = false)
                    }
                }
            }
        }

        /** Resumes an active session across service recreation, salvaging any truncated `.tmp` archive. */
        @JvmStatic
        fun resumeOrStartActiveSession(
            context: Context?,
            fileBaseName: String?,
            sportId: Long
        ): RadarRawTelemetryRecorder? {
            val target = resolveEligibleTarget(context, fileBaseName) ?: return null
            val base = fileBaseName!!
            var reused: RadarRawTelemetryRecorder? = null
            val detached: DetachedSession? = synchronized(sessionLock) {
                val existing = activeRecorder
                if (existing != null && existing.fileBaseName == base && !existing.isStopped()) {
                    existing.updateMetadataSport(sportId)
                    reused = existing
                    null
                } else {
                    detachActiveLocked(base)
                }
            }
            return reused ?: run {
                val cleared = detached?.let { drainDetachedOutsideLock(it, awaitSameFileOnly = true) } ?: true
                if (!cleared) {
                    null
                } else {
                    synchronized(sessionLock) {
                        if (detached != null && detached.generation != sessionGeneration) {
                            null
                        } else {
                            activateRecorderLocked(target, base, sportId, resumeExisting = true)
                        }
                    }
                }
            }
        }

        /** Stops and finalizes the active session strictly outside [sessionLock] (`REQ-SET-147.3`). */
        @JvmStatic
        fun stopActiveSession() {
            val detached = synchronized(sessionLock) { detachActiveLocked(null) }
            drainDetachedOutsideLock(detached, awaitSameFileOnly = false)
        }

        /** Non-blocking detach whose `writeJob` completion owns draining-map cleanup (`REQ-TRK-109.1`). */
        @JvmStatic
        fun detachActiveSessionForAsyncFinalization(): DetachedRawSidecarHandle? {
            val detached = synchronized(sessionLock) { detachActiveLocked(null) }
            val prev = detached.recorder
            val prevLatch = detached.drainLatch
            if (prev == null || prevLatch == null) return null
            return DetachedRawSidecarHandle.fromWriteJob(
                family = "radar",
                fileBaseName = prev.fileBaseName,
                writeJob = prev.beginAsyncStop(),
                onComplete = {
                    prev.cancelScopeAfterAsyncDrain()
                    synchronized(sessionLock) {
                        if (drainingByFileBaseName[prev.fileBaseName] === prevLatch) {
                            drainingByFileBaseName.remove(prev.fileBaseName)
                        }
                    }
                    prevLatch.countDown()
                },
                forceCancelOnTimeout = { prev.cancelScopeAfterAsyncDrain() }
            )
        }

        private fun resolveEligibleTarget(context: Context?, fileBaseName: String?): File? =
            if (context == null || fileBaseName.isNullOrBlank() || !isEnabled(context)) {
                null
            } else {
                getSidecarFile(context, fileBaseName)
            }

        private fun activateRecorderLocked(
            target: File,
            fileBaseName: String,
            sportId: Long,
            resumeExisting: Boolean
        ): RadarRawTelemetryRecorder {
            val rec = RadarRawTelemetryRecorder(
                targetFile = target,
                metadata = buildMetadata(sportId),
                resumeExisting = resumeExisting,
                fileBaseName = fileBaseName
            )
            rec.start()
            activeRecorder = rec
            return rec
        }

        private fun buildMetadata(sportId: Long): RadarRawMetadata {
            val appVer = try {
                BuildConfig.VERSION_NAME.takeIf { it.isNotBlank() } ?: "unknown"
            } catch (_: Throwable) {
                "unknown"
            }
            val model = try {
                listOfNotNull(Build.MANUFACTURER, Build.MODEL)
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
                    .ifBlank { "unknown" }
            } catch (_: Throwable) {
                "unknown"
            }
            return RadarRawMetadata(
                schemaVersion = RadarRawMetadata.CURRENT_SCHEMA_VERSION,
                appVersion = appVer,
                deviceModel = model,
                sportId = sportId,
                sessionStartTimeMs = wallClockMsProvider()
            )
        }

        /**
         * Updates authoritative resolved workout `sportId` on the active radar sidecar session
         * without blocking BLE/ANT+ callbacks (`REQ-EXP-059.3`, `ATT-10753`).
         */
        @JvmStatic
        fun updateActiveSessionSportMetadata(sportId: Long) {
            if (sportId <= 0L) return
            synchronized(sessionLock) {
                activeRecorder?.takeIf { !it.isStopped() }?.updateMetadataSport(sportId)
            }
        }

        // --- Fast lock-free static tap helpers (zero allocations when inactive) ---

        /** Non-blocking tap for BLE V2 (`6a4e3204`) notifications (`REQ-EXP-056.2`). */
        @JvmStatic
        fun recordBleV2Frame(
            deviceAddress: String?,
            payload: ByteArray?,
            targets: List<RadarTarget>?
        ) {
            val rec = activeRecorder ?: return
            rec.recordFrame(
                elapsedRealtimeNs = currentElapsedRealtimeNanos(),
                epochMs = wallClockMsProvider(),
                protocol = RadarRawProtocol.BLE_V2,
                sourceId = deviceAddress.orEmpty(),
                payload = payload,
                targets = targets
            )
        }

        /** Non-blocking tap for BLE V1 (`6a4e3203`) notifications (`REQ-EXP-056.2`). */
        @JvmStatic
        fun recordBleV1Frame(
            deviceAddress: String?,
            payload: ByteArray?,
            targets: List<RadarTarget>?
        ) {
            val rec = activeRecorder ?: return
            rec.recordFrame(
                elapsedRealtimeNs = currentElapsedRealtimeNanos(),
                epochMs = wallClockMsProvider(),
                protocol = RadarRawProtocol.BLE_V1,
                sourceId = deviceAddress.orEmpty(),
                payload = payload,
                targets = targets
            )
        }

        /**
         * Non-blocking tap for ANT+ Pages `0x30`/`0x31` (`REQ-EXP-056.2`).
         * Resolves `<= 0L` timestamps strictly after confirming an active recorder (`REQ-EXP-056.1`).
         */
        @JvmStatic
        @JvmOverloads
        fun recordAntPlusFrame(
            antDeviceNumber: Int,
            payload: ByteArray?,
            targets: List<RadarTarget>?,
            elapsedRealtimeNs: Long = 0L,
            epochMs: Long = 0L
        ) {
            val rec = activeRecorder ?: return
            val resolvedNs = if (elapsedRealtimeNs > 0L) elapsedRealtimeNs else currentElapsedRealtimeNanos()
            val resolvedMs = if (epochMs > 0L) epochMs else wallClockMsProvider()
            rec.recordFrame(
                elapsedRealtimeNs = resolvedNs,
                epochMs = resolvedMs,
                protocol = RadarRawProtocol.ANT_PLUS,
                sourceId = "ANT:$antDeviceNumber",
                payload = payload,
                targets = targets
            )
        }

        @JvmStatic
        internal fun setActiveRecorderForTest(recorder: RadarRawTelemetryRecorder?) {
            synchronized(sessionLock) {
                activeRecorder = recorder
            }
        }

        @JvmStatic
        internal fun setEnabledOverrideForTest(enabled: Boolean?) {
            enabledOverrideForTests = enabled
        }

        @JvmStatic
        internal fun registerDrainingLatchForTest(fileBaseName: String, latch: CountDownLatch?) {
            synchronized(sessionLock) {
                if (latch == null) {
                    drainingByFileBaseName.remove(fileBaseName)
                } else {
                    drainingByFileBaseName[fileBaseName] = latch
                }
            }
        }

        @JvmStatic
        internal fun resetClockProvidersForTest() {
            elapsedRealtimeNanosProvider = { defaultElapsedRealtimeNanos() }
            wallClockMsProvider = { System.currentTimeMillis() }
        }
    }
}
