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

@file:Suppress("PackageNaming")

package com.atrainingtracker.banalservice.devices.bluetooth_le.polar

import android.content.Context
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.BuildConfig
import com.atrainingtracker.banalservice.devices.RrBeatEvent
import com.atrainingtracker.banalservice.devices.RrBeatListener
import com.atrainingtracker.banalservice.devices.raw.DetachedRawSidecarHandle
import com.atrainingtracker.banalservice.devices.raw.RawSidecarAtomicFileMover
import com.atrainingtracker.trainingtracker.settings.RawSensorRetentionPolicy
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper
import com.polar.sdk.api.model.PolarAccelerometerData
import com.polar.sdk.api.model.PolarGyroData
import kotlinx.coroutines.CancellationException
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
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.GZIPOutputStream

/**
 * Non-blocking, buffered streaming GZIP sidecar writer for high-frequency Polar PMD
 * and offline sync telemetry (`REQ-SET-117.1`, `REQ-SET-117.2`, `REQ-STB-023`, `REQ-STB-025.2`,
 * `REQ-EXP-053`, `ATT-8019`, `ATT-9752`).
 *
 * Emits Schema v2 raw sensor frames (`12`-column CSV with `deviceId`) to
 * `files/raw_sensor/<fileBaseName>.polar_raw.csv.gz` through a bounded [Channel] of capacity 8192
 * drained on [Dispatchers.IO]. Isolates hardware clock anchors per `(deviceId, channel)` with
 * discontinuity re-anchoring across Polar SDK `setLocalTime` leaps, backward resets, and stalled
 * clock gaps, and opens the GZIP file lazily on first frame (or salvage on resume) so header
 * metadata and inline multi-device metadata updates are populated accurately. BLE GATT event loops
 * are strictly never blocked, and empty or aborted recording sessions leave zero orphan files.
 */
class PolarRawTelemetryRecorder @JvmOverloads constructor(
    private val context: Context,
    val fileBaseName: String,
    val sessionStartTimeMs: Long,
    @Volatile var metadata: PolarRawMetadata = PolarRawMetadata(schemaVersion = 2),
    private val resumeExisting: Boolean = false,
    private val wallClockMsProvider: () -> Long = { System.currentTimeMillis() }
) : PolarOnlineStreamingBridge.ImuFrameListener, RrBeatListener {

    private class ChannelClockAnchor {
        private var initialized = false
        private var anchorHwNs = 0L
        private var anchorElapsedMs = 0L
        private var lastHwNs = 0L
        private var lastWallMs = 0L
        private var lastElapsedMs = 0L

        @Synchronized
        fun seedFloorElapsedMs(floorMs: Long) {
            if (floorMs > lastElapsedMs) {
                lastElapsedMs = floorMs
                anchorElapsedMs = floorMs
                if (initialized) {
                    anchorHwNs = lastHwNs
                }
            }
        }

        @Synchronized
        fun resolveHwElapsedMs(hwTimestampNs: Long, wallNowMs: Long, sessionStartTimeMs: Long): Long {
            val wallElapsedMs = maxOf(0L, wallNowMs - sessionStartTimeMs)
            if (hwTimestampNs <= 0L) {
                val resolved = maxOf(lastElapsedMs, wallElapsedMs)
                lastElapsedMs = resolved
                lastWallMs = wallNowMs
                return resolved
            }
            if (!initialized) {
                val initialElapsed = maxOf(lastElapsedMs, wallElapsedMs)
                initialized = true
                anchorHwNs = hwTimestampNs
                anchorElapsedMs = initialElapsed
                lastHwNs = hwTimestampNs
                lastWallMs = wallNowMs
                lastElapsedMs = initialElapsed
                return initialElapsed
            }

            // Overflow-safe ms step comparison; clamp stepWallMs >= 0 so backward NTP adjustments
            // cannot inflate (stepHwMs - stepWallMs) and false-trigger forward-jump re-anchoring.
            val stepHwMs = (hwTimestampNs / NS_PER_MS) - (lastHwNs / NS_PER_MS)
            val stepWallMs = maxOf(0L, wallNowMs - lastWallMs)
            val isDiscontinuity = hwTimestampNs < lastHwNs ||
                (stepHwMs - stepWallMs) > MAX_FORWARD_CLOCK_JUMP_MS ||
                (stepWallMs - stepHwMs) > MAX_STALL_CLOCK_GAP_MS

            if (isDiscontinuity) {
                val reanchored = maxOf(lastElapsedMs, wallElapsedMs)
                anchorHwNs = hwTimestampNs
                anchorElapsedMs = reanchored
                lastHwNs = hwTimestampNs
                lastWallMs = wallNowMs
                lastElapsedMs = reanchored
                return reanchored
            }

            val deltaFromAnchorMs = (hwTimestampNs / NS_PER_MS) - (anchorHwNs / NS_PER_MS)
            val candidate = maxOf(lastElapsedMs, anchorElapsedMs + maxOf(0L, deltaFromAnchorMs))
            lastHwNs = hwTimestampNs
            lastWallMs = wallNowMs
            lastElapsedMs = candidate
            return candidate
        }

        @Synchronized
        fun resolveEpochElapsedMs(timestampNs: Long, sessionStartTimeMs: Long): Long {
            val eventMs = timestampNs / NS_PER_MS
            val rawElapsed = maxOf(0L, eventMs - sessionStartTimeMs)
            val monotonic = maxOf(lastElapsedMs, rawElapsed)
            lastElapsedMs = monotonic
            return monotonic
        }
    }

    private class DeviceClockState {
        val acc = ChannelClockAnchor()
        val gyro = ChannelClockAnchor()
        val hr = ChannelClockAnchor()
        val rr = ChannelClockAnchor()

        fun anchorFor(channel: RawTelemetryChannel): ChannelClockAnchor = when (channel) {
            RawTelemetryChannel.ACC -> acc
            RawTelemetryChannel.GYRO -> gyro
            RawTelemetryChannel.HR -> hr
            RawTelemetryChannel.RR -> rr
        }
    }

    private val isRunning = AtomicBoolean(false)
    private val isClosed = AtomicBoolean(false)
    private val rowCount = AtomicLong(0)
    private val rowCountLock = java.util.concurrent.locks.ReentrantLock()
    private val rowCountChanged = rowCountLock.newCondition()
    @Volatile
    private var hasRowCountWaiters = false
    private val droppedFrameCount = AtomicLong(0)
    private val metadataGeneration = AtomicLong(0L)
    private val metadataLock = Any()

    private val deviceClocks = ConcurrentHashMap<String, DeviceClockState>()
    private val wildcardChannelFloors = ConcurrentHashMap<RawTelemetryChannel, Long>()
    private val registeredDevices = ConcurrentHashMap<String, PolarRawDeviceMetadata>()
    @Volatile
    private var baseMetadata: PolarRawMetadata = metadata.let { initial ->
        val normalized = if (initial.schemaVersion < 2) initial.copy(schemaVersion = 2) else initial
        for (dev in normalized.devices) {
            val cleanId = RawTelemetryRow.sanitizeDeviceId(dev.deviceId)
            if (cleanId.isNotEmpty()) {
                registeredDevices[cleanId] = dev.copy(deviceId = cleanId)
            }
        }
        metadata = normalized
        normalized
    }

    private val channel = Channel<RawTelemetryRow>(
        capacity = CHANNEL_CAPACITY,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
        onUndeliveredElement = { droppedFrameCount.incrementAndGet() }
    )
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var writeJob: Job? = null

    val tempFile: File by lazy {
        File(getRawSensorDir(context), "$fileBaseName$SIDECAR_EXTENSION$TMP_EXTENSION")
    }

    val targetFile: File by lazy {
        File(getRawSensorDir(context), "$fileBaseName$SIDECAR_EXTENSION")
    }

    private fun getClockState(deviceId: String): DeviceClockState {
        deviceClocks[deviceId]?.let { return it }
        val created = DeviceClockState()
        val state = deviceClocks.putIfAbsent(deviceId, created) ?: created
        if (wildcardChannelFloors.isNotEmpty()) {
            for ((ch, floorMs) in wildcardChannelFloors) {
                state.anchorFor(ch).seedFloorElapsedMs(floorMs)
            }
        }
        return state
    }

    /**
     * Registers or enriches per-device metadata (`sensorModel`, `firmwareVersion`, `accRateHz`,
     * `gyroRateHz`) without blocking BLE callbacks. Non-blank/non-zero fields merge monotonically
     * so partial updates never clear previously discovered attributes (`REQ-EXP-053.3`).
     */
    fun registerDeviceMetadata(incoming: PolarRawDeviceMetadata) {
        val cleanId = RawTelemetryRow.sanitizeDeviceId(incoming.deviceId)
        if (cleanId.isEmpty()) return
        synchronized(metadataLock) {
            val sanitizedIncoming = incoming.copy(deviceId = cleanId)
            val existing = registeredDevices[cleanId]
            val merged = if (existing == null) {
                sanitizedIncoming
            } else {
                mergeDeviceEntry(existing, sanitizedIncoming)
            }
            if (merged == existing) return
            registeredDevices[cleanId] = merged
            rebuildMetadataSnapshotLocked()
        }
    }

    private fun mergeDeviceEntry(
        existing: PolarRawDeviceMetadata,
        incoming: PolarRawDeviceMetadata
    ): PolarRawDeviceMetadata {
        val resolvedModel = when {
            incoming.sensorModel.isBlank() -> existing.sensorModel
            existing.sensorModel.isBlank() -> incoming.sensorModel
            // Prefer descriptive model name (e.g. "Polar H10") over raw fallback deviceId
            existing.sensorModel.equals(existing.deviceId, ignoreCase = true) &&
                !incoming.sensorModel.equals(incoming.deviceId, ignoreCase = true) -> incoming.sensorModel
            incoming.sensorModel.equals(incoming.deviceId, ignoreCase = true) &&
                !existing.sensorModel.equals(existing.deviceId, ignoreCase = true) -> existing.sensorModel
            else -> incoming.sensorModel
        }
        return PolarRawDeviceMetadata(
            deviceId = existing.deviceId,
            sensorModel = resolvedModel,
            firmwareVersion = incoming.firmwareVersion.ifBlank { existing.firmwareVersion },
            accRateHz = if (incoming.accRateHz > 0) incoming.accRateHz else existing.accRateHz,
            gyroRateHz = if (incoming.gyroRateHz > 0) incoming.gyroRateHz else existing.gyroRateHz
        )
    }

    private fun mergeSalvagedMetadata(salvaged: PolarRawMetadata) {
        synchronized(metadataLock) {
            baseMetadata = baseMetadata.copy(
                schemaVersion = maxOf(baseMetadata.schemaVersion, salvaged.schemaVersion, 2),
                appVersion = baseMetadata.appVersion.ifBlank { salvaged.appVersion },
                sensorModel = baseMetadata.sensorModel.ifBlank { salvaged.sensorModel },
                firmwareVersion = baseMetadata.firmwareVersion.ifBlank { salvaged.firmwareVersion },
                streamMode = salvaged.streamMode.ifBlank { baseMetadata.streamMode },
                accRateHz = if (baseMetadata.accRateHz > 0) baseMetadata.accRateHz else salvaged.accRateHz,
                gyroRateHz = if (baseMetadata.gyroRateHz > 0) baseMetadata.gyroRateHz else salvaged.gyroRateHz,
                sportId = if (baseMetadata.sportId != 0) baseMetadata.sportId else salvaged.sportId,
                bSportType = baseMetadata.bSportType.ifBlank { salvaged.bSportType },
                sportDbId = baseMetadata.sportDbId ?: salvaged.sportDbId,
                poolLengthM = baseMetadata.poolLengthM ?: salvaged.poolLengthM
            )
            for (dev in salvaged.devices) {
                val cleanId = RawTelemetryRow.sanitizeDeviceId(dev.deviceId)
                if (cleanId.isNotEmpty()) {
                    val existing = registeredDevices[cleanId]
                    registeredDevices[cleanId] = if (existing == null) {
                        dev.copy(deviceId = cleanId)
                    } else {
                        // Live metadata takes precedence; salvaged only backfills blank/zero fields
                        mergeDeviceEntry(dev.copy(deviceId = cleanId), existing)
                    }
                }
            }
            rebuildMetadataSnapshotLocked()
        }
    }

    private fun rebuildMetadataSnapshotLocked() {
        val sortedDevices = registeredDevices.values.sortedBy { it.deviceId }
        val base = baseMetadata
        val next = if (sortedDevices.isEmpty()) {
            base.copy(schemaVersion = maxOf(base.schemaVersion, 2), devices = emptyList())
        } else {
            val aggregatedModel = sortedDevices
                .map { it.sensorModel.ifBlank { it.deviceId } }
                .distinct()
                .joinToString(" + ")
                .ifBlank { base.sensorModel }
            val distinctFirmware = sortedDevices.mapNotNull { dev ->
                dev.firmwareVersion.takeIf { it.isNotBlank() }?.let { fw ->
                    if (sortedDevices.size == 1) fw else "${dev.sensorModel.ifBlank { dev.deviceId }}:$fw"
                }
            }.distinct()
            val aggregatedFirmware = if (distinctFirmware.isNotEmpty()) {
                distinctFirmware.joinToString("; ")
            } else {
                base.firmwareVersion
            }
            val maxAccHz = maxOf(base.accRateHz, sortedDevices.maxOf { it.accRateHz })
            val maxGyroHz = maxOf(base.gyroRateHz, sortedDevices.maxOf { it.gyroRateHz })
            base.copy(
                schemaVersion = maxOf(base.schemaVersion, 2),
                sensorModel = aggregatedModel,
                firmwareVersion = aggregatedFirmware,
                accRateHz = maxAccHz,
                gyroRateHz = maxGyroHz,
                devices = sortedDevices
            )
        }
        if (next != metadata) {
            metadata = next
            metadataGeneration.incrementAndGet()
        }
    }

    private fun ensureFallbackDeviceRegistered(polarId: String): String {
        val cleanId = RawTelemetryRow.sanitizeDeviceId(polarId)
        if (cleanId.isNotEmpty() && !registeredDevices.containsKey(cleanId)) {
            registerDeviceMetadata(PolarRawDeviceMetadata(deviceId = cleanId, sensorModel = cleanId))
        }
        return cleanId
    }

    /**
     * Updates workout sport metadata (`sportId`, `bSportType`, `sportDbId`) without blocking caller
     * threads so finalized line-1 headers reflect resolved workout sport identity (`REQ-EXP-059.3`).
     */
    fun updateSportMetadata(sportId: Int, bSportType: String, sportDbId: Long?) {
        synchronized(metadataLock) {
            val resolvedSportId = if (sportId > 0) sportId else baseMetadata.sportId
            val resolvedBSport = bSportType.ifBlank { baseMetadata.bSportType }
            val resolvedDbId = sportDbId?.takeIf { it > 0L } ?: baseMetadata.sportDbId
            val updated = baseMetadata.copy(
                sportId = resolvedSportId,
                bSportType = resolvedBSport,
                sportDbId = resolvedDbId
            )
            if (updated == baseMetadata) return
            baseMetadata = updated
            rebuildMetadataSnapshotLocked()
        }
    }

    /**
     * Starts background writer coroutine. Opens disk output lazily on first drained frame (or
     * immediately when [resumeExisting] finds salvageable `.tmp` / `.polar_raw.csv.gz` data).
     */
    @Synchronized
    fun start() {
        if (isRunning.getAndSet(true)) return

        writeJob = scope.launch {
            var writer: BufferedWriter? = null
            var opened = false
            var lastWrittenMetadataGen = -1L
            var line1Metadata: PolarRawMetadata? = null
            var hasMidStreamMetadata = false
            var rowsSinceFlush = 0
            var lastFlushMs = wallClockMsProvider()
            val salvagedFloors = HashMap<Pair<String, RawTelemetryChannel>, Long>()

            fun openWriterIfNeeded(): BufferedWriter? {
                if (opened) return writer
                opened = true
                val dir = getRawSensorDir(context)
                if (!dir.exists()) {
                    dir.mkdirs()
                }
                val salvageFile = if (resumeExisting) {
                    PolarRawSidecarRecovery.prepareSalvageSource(tempFile, targetFile)
                } else {
                    null
                }
                if (tempFile.exists()) {
                    tempFile.delete()
                }

                val fos = FileOutputStream(tempFile)
                val gzipOut = GZIPOutputStream(fos, true)
                val bw = BufferedWriter(OutputStreamWriter(gzipOut, StandardCharsets.UTF_8))

                if (salvageFile != null) {
                    val salvageResult = PolarRawSidecarRecovery.salvageIntoWriter(salvageFile, bw, metadata)
                    mergeSalvagedMetadata(salvageResult.metadata)
                    applySalvagedFloors(salvagedFloors, salvageResult.maxElapsedMsByDeviceChannel)
                    if (salvageResult.salvagedRowCount > 0L) {
                        rowCount.addAndGet(salvageResult.salvagedRowCount)
                        notifyRowCountWaiters()
                        Log.i(TAG, "Salvaged ${salvageResult.salvagedRowCount} pre-crash rows for $fileBaseName")
                    }
                    // If live metadata merged ahead of what salvageIntoWriter emitted, mark dirty
                    // so the next drained row (or stop() flush) emits an updated # metadata: line.
                    val postMergeGen = metadataGeneration.get()
                    val currentSnapshot = metadata
                    line1Metadata = salvageResult.line1Metadata
                    hasMidStreamMetadata = salvageResult.hadMidStreamMetadata
                    lastWrittenMetadataGen = if (currentSnapshot == salvageResult.metadata) {
                        postMergeGen
                    } else {
                        -1L
                    }
                } else {
                    val snapshotGen = metadataGeneration.get()
                    val snapshot = metadata
                    bw.write("# metadata: ${snapshot.toJsonString()}")
                    bw.newLine()
                    bw.write(RawTelemetryRow.CSV_HEADER_V2)
                    bw.newLine()
                    line1Metadata = snapshot
                    lastWrittenMetadataGen = snapshotGen
                }
                bw.flush()
                writer = bw
                return bw
            }

            try {
                if (resumeExisting && ((tempFile.exists() && tempFile.length() > 0L) ||
                        (targetFile.exists() && targetFile.length() > 0L))
                ) {
                    openWriterIfNeeded()
                }

                // Drain channel loop reusing a single line buffer (zero per-row String.format churn, REQ-STB-023.4)
                val lineBuffer = StringBuilder(LINE_BUFFER_CAPACITY)
                for (rawRow in channel) {
                    val bw = openWriterIfNeeded() ?: continue
                    val currentGen = metadataGeneration.get()
                    if (currentGen != lastWrittenMetadataGen) {
                        val snapshot = metadata
                        bw.write("# metadata: ${snapshot.toJsonString()}")
                        bw.newLine()
                        hasMidStreamMetadata = true
                        lastWrittenMetadataGen = currentGen
                    }

                    val floorMs = maxOf(
                        salvagedFloors[rawRow.deviceId to rawRow.channel] ?: 0L,
                        salvagedFloors["" to rawRow.channel] ?: 0L
                    )
                    val row = if (floorMs > 0L && rawRow.elapsedMs < floorMs) {
                        rawRow.copy(elapsedMs = floorMs)
                    } else {
                        rawRow
                    }
                    if (floorMs > 0L && row.elapsedMs >= floorMs) {
                        salvagedFloors[row.deviceId to row.channel] = row.elapsedMs
                    }

                    lineBuffer.setLength(0)
                    row.appendCsvLine(lineBuffer, includeDeviceIdColumn = true)
                    bw.append(lineBuffer)
                    bw.newLine()
                    rowCount.incrementAndGet()
                    notifyRowCountWaiters()
                    rowsSinceFlush++

                    val nowMs = wallClockMsProvider()
                    if (rowsSinceFlush >= FLUSH_INTERVAL_ROWS || (nowMs - lastFlushMs) >= FLUSH_INTERVAL_MS) {
                        bw.flush()
                        rowsSinceFlush = 0
                        lastFlushMs = nowMs
                    }
                }

                // Emit any trailing dirty # metadata: snapshot (e.g., resume-then-stop with 0 new rows
                // or late DIS 0x2A26 firmware / device update right before stop()) before closing writer.
                val trailingWriter = writer
                if (trailingWriter != null && rowCount.get() > 0L) {
                    val currentGen = metadataGeneration.get()
                    if (currentGen != lastWrittenMetadataGen) {
                        val snapshot = metadata
                        trailingWriter.write("# metadata: ${snapshot.toJsonString()}")
                        trailingWriter.newLine()
                        lastWrittenMetadataGen = currentGen
                    }
                }
            } catch (e: IOException) {
                Log.w(TAG, "IOException during raw telemetry streaming for $fileBaseName: ${e.message}")
            } catch (e: CancellationException) {
                Log.d(TAG, "Streaming coroutine cancelled for $fileBaseName", e)
            } finally {
                try {
                    writer?.flush()
                    writer?.close()
                } catch (e: IOException) {
                    Log.w(TAG, "Error closing GZIP writer for $fileBaseName: ${e.message}")
                }
                finalizeFile(line1Metadata, hasMidStreamMetadata)
            }
        }
    }

    private fun finalizeFile(line1Metadata: PolarRawMetadata?, hasMidStreamMetadata: Boolean) {
        val count = rowCount.get()
        if (count == 0L) {
            if (tempFile.exists()) {
                val deleted = tempFile.delete()
                Log.d(TAG, "Discarded empty raw telemetry session file $tempFile (deleted=$deleted)")
            }
            return
        }
        if (!tempFile.exists()) return
        val finalMeta = metadata
        val needsRewrite = hasMidStreamMetadata || finalMeta != line1Metadata
        val renamed = if (needsRewrite) {
            val stagingFile = File(targetFile.parentFile, "${targetFile.name}$RECOVERED_TMP_EXTENSION")
            val rewritten = RawSidecarAtomicFileMover.rewriteWithSingleHeader(
                sourceFile = tempFile,
                stagingFile = stagingFile,
                targetFile = targetFile,
                headerLine = "$METADATA_PREFIX ${finalMeta.toJsonString()}",
                metadataPrefix = METADATA_PREFIX,
                csvHeaderPrefix = HEADER_PREFIX,
                defaultCsvHeaderLine = RawTelemetryRow.CSV_HEADER_V2
            )
            if (rewritten) {
                tempFile.delete()
                true
            } else {
                RawSidecarAtomicFileMover.moveAtomically(tempFile, targetFile)
            }
        } else {
            RawSidecarAtomicFileMover.moveAtomically(tempFile, targetFile)
        }
        val dropped = droppedFrameCount.get()
        Log.i(
            TAG,
            "Finalized raw telemetry sidecar $targetFile with $count frames " +
                "(dropped=$dropped, renamed=$renamed, rewritten=$needsRewrite)"
        )
    }

    /**
     * Non-blocking record call. Drops frame if channel is saturated rather than blocking GATT callbacks.
     */
    fun recordRow(row: RawTelemetryRow) {
        if (!isRunning.get() || isClosed.get()) return
        channel.trySend(row)
    }

    @JvmOverloads
    fun recordAcc(sensorTimestampNs: Long, axMg: Int, ayMg: Int, azMg: Int, deviceId: String = "") {
        val cleanId = RawTelemetryRow.sanitizeDeviceId(deviceId)
        val elapsed = getClockState(cleanId).acc.resolveHwElapsedMs(
            hwTimestampNs = sensorTimestampNs,
            wallNowMs = wallClockMsProvider(),
            sessionStartTimeMs = sessionStartTimeMs
        )
        recordRow(
            RawTelemetryRow(
                sensorTimestampNs = sensorTimestampNs,
                elapsedMs = elapsed,
                channel = RawTelemetryChannel.ACC,
                axMg = axMg,
                ayMg = ayMg,
                azMg = azMg,
                deviceId = cleanId
            )
        )
    }

    @JvmOverloads
    fun recordGyro(sensorTimestampNs: Long, gxMdps: Float, gyMdps: Float, gzMdps: Float, deviceId: String = "") {
        val cleanId = RawTelemetryRow.sanitizeDeviceId(deviceId)
        val elapsed = getClockState(cleanId).gyro.resolveHwElapsedMs(
            hwTimestampNs = sensorTimestampNs,
            wallNowMs = wallClockMsProvider(),
            sessionStartTimeMs = sessionStartTimeMs
        )
        recordRow(
            RawTelemetryRow(
                sensorTimestampNs = sensorTimestampNs,
                elapsedMs = elapsed,
                channel = RawTelemetryChannel.GYRO,
                gxMdps = gxMdps,
                gyMdps = gyMdps,
                gzMdps = gzMdps,
                deviceId = cleanId
            )
        )
    }

    @JvmOverloads
    fun recordHr(sensorTimestampNs: Long, hrBpm: Int, deviceId: String = "") {
        val cleanId = RawTelemetryRow.sanitizeDeviceId(deviceId)
        val elapsed = resolveWallClockOrMonotonicElapsedMs(
            timestampNs = sensorTimestampNs,
            anchor = getClockState(cleanId).hr
        )
        recordRow(
            RawTelemetryRow(
                sensorTimestampNs = sensorTimestampNs,
                elapsedMs = elapsed,
                channel = RawTelemetryChannel.HR,
                hrBpm = hrBpm,
                deviceId = cleanId
            )
        )
    }

    @JvmOverloads
    fun recordRr(sensorTimestampNs: Long, rrMs: Double, deviceId: String = "") {
        val cleanId = RawTelemetryRow.sanitizeDeviceId(deviceId)
        val elapsed = resolveWallClockOrMonotonicElapsedMs(
            timestampNs = sensorTimestampNs,
            anchor = getClockState(cleanId).rr
        )
        recordRow(
            RawTelemetryRow(
                sensorTimestampNs = sensorTimestampNs,
                elapsedMs = elapsed,
                channel = RawTelemetryChannel.RR,
                rrMs = rrMs,
                deviceId = cleanId
            )
        )
    }

    private fun resolveWallClockOrMonotonicElapsedMs(
        timestampNs: Long,
        anchor: ChannelClockAnchor
    ): Long {
        return if (timestampNs >= EPOCH_THRESHOLD_NS) {
            anchor.resolveEpochElapsedMs(timestampNs, sessionStartTimeMs)
        } else {
            anchor.resolveHwElapsedMs(timestampNs, wallClockMsProvider(), sessionStartTimeMs)
        }
    }

    // ImuFrameListener
    override fun onAccFrame(polarId: String, data: PolarAccelerometerData) {
        val cleanId = ensureFallbackDeviceRegistered(polarId)
        for (sample in data.samples) {
            recordAcc(sample.timeStamp, sample.x, sample.y, sample.z, deviceId = cleanId)
        }
    }

    override fun onGyroFrame(polarId: String, data: PolarGyroData) {
        val cleanId = ensureFallbackDeviceRegistered(polarId)
        for (sample in data.samples) {
            recordGyro(sample.timeStamp, sample.x, sample.y, sample.z, deviceId = cleanId)
        }
    }

    override fun onHrSample(polarId: String, hrBpm: Int, timestampNs: Long) {
        val cleanId = ensureFallbackDeviceRegistered(polarId)
        recordHr(timestampNs, hrBpm, deviceId = cleanId)
    }

    override fun onRrSample(polarId: String, event: RrBeatEvent) {
        val cleanId = ensureFallbackDeviceRegistered(polarId)
        val tsNs = event.beatTimestampMs * NS_PER_MS
        recordRr(tsNs, event.rrMs, deviceId = cleanId)
    }

    // RrBeatListener (preserved for direct callers / legacy tests)
    override fun onRrBeat(event: RrBeatEvent) {
        val tsNs = event.beatTimestampMs * NS_PER_MS
        recordRr(tsNs, event.rrMs)
    }

    /**
     * Closes the recorder, drains the channel buffer strictly OUTSIDE `synchronized(this)`,
     * flushes output to disk, and cancels the private coroutine scope (`REQ-STB-023.4`, `REQ-SET-147.3`).
     */
    fun stop(timeoutMs: Long = DEFAULT_TIMEOUT_MS) {
        val jobToJoin: Job? = synchronized(this) {
            if (isClosed.getAndSet(true)) return
            channel.close()
            writeJob
        }
        try {
            runBlocking {
                withTimeoutOrNull(timeoutMs) {
                    jobToJoin?.join()
                }
            }
        } finally {
            scope.cancel()
            isRunning.set(false)
        }
    }

    /** Non-blocking async stop: closes channel so buffered rows drain with `dropped = 0` (`REQ-TRK-109.1`). */
    internal fun beginAsyncStop(): Job? = synchronized(this) {
        if (isClosed.getAndSet(true)) return@synchronized writeJob
        channel.close()
        writeJob
    }

    internal fun cancelScopeAfterAsyncDrain() { scope.cancel(); isRunning.set(false) }

    internal fun forceCancelScopeOnly() = scope.cancel()

    private fun applySalvagedFloors(
        salvagedFloors: MutableMap<Pair<String, RawTelemetryChannel>, Long>,
        floorMap: Map<Pair<String, RawTelemetryChannel>, Long>
    ) {
        for ((key, floorMs) in floorMap) {
            salvagedFloors[key] = floorMs
            if (key.first.isEmpty()) {
                wildcardChannelFloors.merge(key.second, floorMs) { prev, next -> maxOf(prev, next) }
                for (state in deviceClocks.values) {
                    state.anchorFor(key.second).seedFloorElapsedMs(floorMs)
                }
                getClockState("").anchorFor(key.second).seedFloorElapsedMs(floorMs)
            } else {
                getClockState(key.first).anchorFor(key.second).seedFloorElapsedMs(floorMs)
            }
        }
    }

    fun getRecordedRowCount(): Long = rowCount.get()

    private fun notifyRowCountWaiters() {
        if (!hasRowCountWaiters) return
        rowCountLock.lock()
        try {
            rowCountChanged.signalAll()
        } finally {
            rowCountLock.unlock()
        }
    }

    @VisibleForTesting
    internal fun awaitRecordedRowCountForTesting(minRows: Long, timeoutMs: Long = 3_000L): Boolean {
        hasRowCountWaiters = true
        val deadlineNs = System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        rowCountLock.lock()
        try {
            var remainingNs = deadlineNs - System.nanoTime()
            while (rowCount.get() < minRows && remainingNs > 0L) {
                rowCountChanged.awaitNanos(remainingNs)
                remainingNs = deadlineNs - System.nanoTime()
            }
        } finally {
            rowCountLock.unlock()
        }
        return rowCount.get() >= minRows
    }

    /**
     * Returns total rows evicted under [BufferOverflow.DROP_OLDEST] backpressure (`REQ-STB-023.3`).
     */
    fun getDroppedFrameCount(): Long = droppedFrameCount.get()

    @VisibleForTesting
    internal fun isScopeActiveForTesting(): Boolean = scope.coroutineContext[Job]?.isActive == true

    @VisibleForTesting
    internal fun enqueueRowForBackpressureTest(row: RawTelemetryRow) {
        channel.trySend(row)
    }

    companion object {
        private const val TAG = "PolarRawTelemetryRec"
        const val CHANNEL_CAPACITY = 8192
        private const val LINE_BUFFER_CAPACITY = 128
        const val FLUSH_INTERVAL_ROWS = 256
        const val FLUSH_INTERVAL_MS = 5_000L
        const val MAX_FORWARD_CLOCK_JUMP_MS = 5_000L
        const val MAX_STALL_CLOCK_GAP_MS = 15_000L
        const val NS_PER_MS = 1_000_000L
        const val EPOCH_THRESHOLD_NS = 1_000_000_000_000_000_000L
        const val DEFAULT_TIMEOUT_MS = 5000L
        const val MIN_HEART_RATE_BPM = 30
        const val MAX_HEART_RATE_BPM = 250
        const val MS_PER_MINUTE = 60_000.0
        const val RAW_SENSOR_DIR = "raw_sensor"
        const val SIDECAR_EXTENSION = ".polar_raw.csv.gz"
        const val TMP_EXTENSION = ".tmp"
        const val OFFLINE_TMP_EXTENSION = ".offline.tmp"
        private const val RECOVERED_TMP_EXTENSION = ".recovered.tmp"
        private const val METADATA_PREFIX = "# metadata:"
        private const val HEADER_PREFIX = "sensorTimestampNs,"

        @Volatile
        private var activeRecorder: PolarRawTelemetryRecorder? = null
        private val companionLock = Any()
        private val drainingByFileBaseName = HashMap<String, CountDownLatch>()
        private var sessionGeneration: Long = 0L

        private data class DetachedPolarSession(
            val recorder: PolarRawTelemetryRecorder?,
            val drainLatch: CountDownLatch?,
            val sameFileLatch: CountDownLatch?,
            val generation: Long
        )

        private fun detachActiveLocked(targetFileBaseName: String?): DetachedPolarSession {
            val gen = ++sessionGeneration
            val prev = activeRecorder
            activeRecorder = null
            val prevLatch = prev?.let { CountDownLatch(1).also { l -> drainingByFileBaseName[it.fileBaseName] = l } }
            val sameFileLatch = targetFileBaseName?.let { drainingByFileBaseName[it] }
            return DetachedPolarSession(prev, prevLatch, sameFileLatch, gen)
        }

        private fun drainDetachedOutsideLock(
            detached: DetachedPolarSession,
            awaitSameFileOnly: Boolean,
            sameFileTimeoutMs: Long = DetachedRawSidecarHandle.ASYNC_FINALIZE_TIMEOUT_MS
        ): Boolean {
            val prev = detached.recorder; val prevLatch = detached.drainLatch
            if (prev != null && prevLatch != null) {
                PolarOnlineStreamingBridge.detachActiveRecorder(prev)
                try {
                    prev.stop()
                    Log.i(TAG, "Stopped active PolarRawTelemetryRecorder session for ${prev.fileBaseName}")
                } catch (e: IOException) {
                    Log.w(TAG, "IOException stopping active recorder: ${e.message}")
                } finally {
                    synchronized(companionLock) {
                        if (drainingByFileBaseName[prev.fileBaseName] === prevLatch) {
                            drainingByFileBaseName.remove(prev.fileBaseName)
                        }
                    }
                    prevLatch.countDown()
                }
            }
            val sameLatch = detached.sameFileLatch
            if (awaitSameFileOnly && sameLatch != null && sameLatch !== prevLatch) {
                val cleared = runCatching { sameLatch.await(sameFileTimeoutMs, TimeUnit.MILLISECONDS) }
                    .getOrDefault(false)
                if (!cleared) {
                    Log.w(TAG, "Timed out after ${sameFileTimeoutMs}ms waiting for draining Polar sidecar")
                    return false
                }
            }
            return true
        }

        private fun resolveAppVersion(): String = try {
            BuildConfig.VERSION_NAME.takeIf { it.isNotBlank() } ?: "5.0.0"
        } catch (_: Throwable) {
            "5.0.0"
        }

        /**
         * Builds a populated [PolarRawDeviceMetadata] snapshot from Polar DIS/capability store and
         * live bridge sample-rate state (`REQ-EXP-053.3`).
         */
        @JvmStatic
        fun buildDeviceMetadata(
            context: Context?,
            polarId: String,
            macAddress: String,
            deviceName: String,
            isVeritySense: Boolean,
            accRateHz: Int = 0,
            gyroRateHz: Int = 0
        ): PolarRawDeviceMetadata {
            val cleanId = RawTelemetryRow.sanitizeDeviceId(polarId).ifEmpty {
                RawTelemetryRow.sanitizeDeviceId(macAddress)
            }
            val disModel = PolarOfflineCapabilityStore.getModelNumber(context, macAddress).orEmpty()
            val firmware = PolarOfflineCapabilityStore.getFirmwareVersion(context, macAddress).orEmpty()
            val resolvedModel = when {
                disModel.isNotBlank() -> {
                    val lower = disModel.lowercase(Locale.ROOT)
                    when {
                        lower == "sense" -> "Polar Verity Sense"
                        lower == "h10" -> "Polar H10"
                        else -> disModel
                    }
                }
                deviceName.isNotBlank() && !deviceName.equals(macAddress, ignoreCase = true) -> deviceName.trim()
                isVeritySense -> "Polar Verity Sense"
                else -> "Polar H10"
            }
            return PolarRawDeviceMetadata(
                deviceId = cleanId,
                sensorModel = resolvedModel,
                firmwareVersion = firmware,
                accRateHz = accRateHz.coerceAtLeast(0),
                gyroRateHz = gyroRateHz.coerceAtLeast(0)
            )
        }

        @JvmStatic
        fun getRawSensorDir(context: Context): File {
            val dir = File(context.filesDir, RAW_SENSOR_DIR)
            if (!dir.exists()) {
                dir.mkdirs()
            }
            return dir
        }

        @JvmStatic
        fun getSidecarFile(context: Context, fileBaseName: String): File {
            return File(getRawSensorDir(context), "$fileBaseName$SIDECAR_EXTENSION")
        }

        @JvmStatic
        fun getActiveRecorder(): PolarRawTelemetryRecorder? = activeRecorder

        @JvmStatic
        fun isSessionActive(): Boolean = activeRecorder != null

        /**
         * Returns `true` while [fileBaseName] is actively recording or draining its `.tmp` archive,
         * guarding salvage and retention pruning from touching live staging files (`REQ-TRK-109.2`).
         */
        @JvmStatic
        fun isSessionActiveOrDraining(fileBaseName: String?): Boolean = !fileBaseName.isNullOrBlank() &&
            synchronized(companionLock) {
                activeRecorder?.fileBaseName == fileBaseName || drainingByFileBaseName.containsKey(fileBaseName)
            }

        @JvmStatic
        fun startActiveSession(
            context: Context,
            fileBaseName: String,
            startTimeMs: Long,
            sportId: Int = 0
        ): PolarRawTelemetryRecorder? {
            if (SettingsDataStoreJavaHelper.getRawSensorRetentionPolicy(context) == RawSensorRetentionPolicy.OFF) {
                Log.d(TAG, "Raw telemetry retention is OFF; skipping recorder start")
                return null
            }
            return launchActiveSession(context, fileBaseName, startTimeMs, sportId, resumeExisting = false)
        }

        /**
         * Resumes an active raw telemetry session across service recreation or user resume,
         * preserving an active recorder or salvaging `.tmp`/archive (`REQ-STB-025.2`, `REQ-SET-147.3`).
         */
        @JvmStatic
        fun resumeOrStartActiveSession(
            context: Context,
            fileBaseName: String,
            startTimeMs: Long,
            sportId: Int = 0
        ): PolarRawTelemetryRecorder? {
            val existing = synchronized(companionLock) {
                val cur = activeRecorder
                if (cur != null && cur.fileBaseName == fileBaseName) cur else null
            }
            if (existing != null) return existing
            val retentionOff = fileBaseName.isBlank() ||
                SettingsDataStoreJavaHelper.getRawSensorRetentionPolicy(context) == RawSensorRetentionPolicy.OFF
            return if (retentionOff) {
                null
            } else {
                launchActiveSession(context, fileBaseName, startTimeMs, sportId, resumeExisting = true)
            }
        }

        private fun launchActiveSession(
            context: Context,
            fileBaseName: String,
            startTimeMs: Long,
            sportId: Int,
            resumeExisting: Boolean
        ): PolarRawTelemetryRecorder? {
            val detached = synchronized(companionLock) { detachActiveLocked(fileBaseName) }
            if (!drainDetachedOutsideLock(detached, awaitSameFileOnly = true)) {
                Log.w(TAG, "Refusing to clobber actively draining Polar sidecar for $fileBaseName")
                return null
            }
            val metadata = PolarRawMetadata(
                schemaVersion = 2, appVersion = resolveAppVersion(), streamMode = "LIVE",
                sportId = sportId, sportDbId = sportId.takeIf { it > 0 }?.toLong()
            )
            val recorder = synchronized(companionLock) {
                if (detached.generation != sessionGeneration) {
                    null
                } else {
                    PolarRawTelemetryRecorder(
                        context = context, fileBaseName = fileBaseName,
                        sessionStartTimeMs = startTimeMs, metadata = metadata, resumeExisting = resumeExisting
                    ).also {
                        it.start()
                        activeRecorder = it
                    }
                }
            }
            if (recorder != null) {
                PolarOnlineStreamingBridge.attachActiveRecorder(recorder)
                Log.i(TAG, "Activated PolarRawTelemetryRecorder session for $fileBaseName")
            }
            return recorder
        }

        @JvmStatic
        fun stopActiveSession() {
            val detached = synchronized(companionLock) { detachActiveLocked(null) }
            drainDetachedOutsideLock(detached, awaitSameFileOnly = false)
        }

        /** Non-blocking detach where `writeJob` completion owns `isRunning` & draining cleanup (`REQ-TRK-109.1`). */
        @JvmStatic
        fun detachActiveSessionForAsyncFinalization(): DetachedRawSidecarHandle? {
            val detached = synchronized(companionLock) { detachActiveLocked(null) }
            val prev = detached.recorder
            val prevLatch = detached.drainLatch
            if (prev == null || prevLatch == null) return null
            PolarOnlineStreamingBridge.detachActiveRecorder(prev)
            return DetachedRawSidecarHandle.fromWriteJob(
                family = "polar",
                fileBaseName = prev.fileBaseName,
                writeJob = prev.beginAsyncStop(),
                onComplete = {
                    prev.cancelScopeAfterAsyncDrain()
                    synchronized(companionLock) {
                        if (drainingByFileBaseName[prev.fileBaseName] === prevLatch) {
                            drainingByFileBaseName.remove(prev.fileBaseName)
                        }
                    }
                    prevLatch.countDown()
                    runCatching { Log.i(TAG, "Finalized async PolarRawTelemetryRecorder for ${prev.fileBaseName}") }
                },
                forceCancelOnTimeout = { prev.forceCancelScopeOnly() }
            )
        }

        /**
         * Updates active Polar sidecar sport metadata (`sportId`, `bSportType`, `sportDbId`)
         * without disturbing existing 4-arg session startup signatures (`REQ-EXP-059.3`).
         */
        @JvmStatic
        fun updateActiveSessionSportMetadata(sportId: Int, bSportType: String, sportDbId: Long?) {
            activeRecorder?.updateSportMetadata(sportId, bSportType, sportDbId)
        }

        /**
         * Persists an offline exercise sync session strictly when no active/draining live recorder or
         * live sidecar exists for [fileBaseName] (`REQ-SET-117.1`, `ATT-10008`, `REQ-SET-147.3`).
         */
        @JvmStatic
        fun recordOfflineExercise(
            context: Context,
            fileBaseName: String,
            sensorModel: String,
            startTimeMs: Long,
            hrSamples: List<Int>
        ): Boolean {
            val policyOff = SettingsDataStoreJavaHelper.getRawSensorRetentionPolicy(context) ==
                RawSensorRetentionPolicy.OFF
            val eligible = fileBaseName.isNotBlank() && hrSamples.any { it > 0 } && !policyOff &&
                !shouldPreserveExistingLiveSidecar(context, fileBaseName)
            return eligible && writeOfflineExerciseFile(context, fileBaseName, sensorModel, startTimeMs, hrSamples)
        }

        private fun hasUsableFilesDir(context: Context): Boolean = try {
            !context.filesDir?.path.isNullOrBlank()
        } catch (_: Throwable) {
            false
        }

        private fun shouldPreserveExistingLiveSidecar(context: Context, fileBaseName: String): Boolean {
            var preserve = false
            val liveActiveOrDraining = synchronized(companionLock) {
                activeRecorder?.fileBaseName == fileBaseName || drainingByFileBaseName.containsKey(fileBaseName)
            }
            if (!hasUsableFilesDir(context)) {
                preserve = true
            } else if (liveActiveOrDraining) {
                Log.i(TAG, "Live/draining PolarRawTelemetryRecorder owns $fileBaseName; skipping offline write")
                preserve = true
            } else {
                val targetFile = getSidecarFile(context, fileBaseName)
                val liveTempFile = File(getRawSensorDir(context), "$fileBaseName$SIDECAR_EXTENSION$TMP_EXTENSION")
                if (PolarRawTelemetryReader.probeFile(targetFile).isNonEmptyLiveSidecar) {
                    Log.i(TAG, "Preserving existing non-empty live raw sidecar $targetFile; skipping offline overwrite")
                    preserve = true
                } else if (PolarRawTelemetryReader.probeFile(liveTempFile).isNonEmptyLiveSidecar) {
                    Log.i(TAG, "Preserving salvageable live raw sidecar temp $liveTempFile; skipping offline overwrite")
                    preserve = true
                }
            }
            return preserve
        }

        private fun writeOfflineExerciseFile(
            context: Context,
            fileBaseName: String,
            sensorModel: String,
            startTimeMs: Long,
            hrSamples: List<Int>
        ): Boolean {
            val cleanDeviceId = RawTelemetryRow.sanitizeDeviceId(sensorModel)
            val devices = if (cleanDeviceId.isNotEmpty()) {
                listOf(PolarRawDeviceMetadata(deviceId = cleanDeviceId, sensorModel = sensorModel))
            } else {
                emptyList()
            }
            val metadata = PolarRawMetadata(
                schemaVersion = 2,
                appVersion = resolveAppVersion(),
                sensorModel = sensorModel,
                streamMode = "OFFLINE",
                devices = devices
            )
            val targetFile = getSidecarFile(context, fileBaseName)
            val stagingFile = File(getRawSensorDir(context), "$fileBaseName$SIDECAR_EXTENSION$OFFLINE_TMP_EXTENSION")
            return try {
                val writtenRows = writeOfflineGzipArchive(stagingFile, metadata, cleanDeviceId, startTimeMs, hrSamples)
                if (writtenRows == 0) {
                    false
                } else {
                    RawSidecarAtomicFileMover.moveAtomically(stagingFile, targetFile)
                }
            } catch (e: IOException) {
                Log.w(TAG, "Failed to record offline exercise for $fileBaseName: ${e.message}")
                false
            } finally {
                if (stagingFile.exists()) stagingFile.delete()
            }
        }

        private fun writeOfflineGzipArchive(
            stagingFile: File,
            metadata: PolarRawMetadata,
            cleanDeviceId: String,
            startTimeMs: Long,
            hrSamples: List<Int>
        ): Int = FileOutputStream(stagingFile).use { fos ->
            GZIPOutputStream(fos, true).use { gzipOut ->
                BufferedWriter(OutputStreamWriter(gzipOut, StandardCharsets.UTF_8)).use { writer ->
                    writeOfflineRrRows(writer, metadata, cleanDeviceId, startTimeMs, hrSamples)
                }
            }
        }

        private fun writeOfflineRrRows(
            writer: BufferedWriter,
            metadata: PolarRawMetadata,
            cleanDeviceId: String,
            startTimeMs: Long,
            hrSamples: List<Int>
        ): Int {
            writer.write("# metadata: ${metadata.toJsonString()}\n${RawTelemetryRow.CSV_HEADER_V2}\n")
            var cumulativeMs = 0L
            var writtenRows = 0
            val lineBuffer = StringBuilder(LINE_BUFFER_CAPACITY)
            for (rr in hrSamples) {
                if (rr <= 0) continue
                cumulativeMs += rr
                val bpm = (MS_PER_MINUTE / rr).toInt().coerceIn(MIN_HEART_RATE_BPM, MAX_HEART_RATE_BPM)
                val row = RawTelemetryRow(
                    sensorTimestampNs = (startTimeMs + cumulativeMs) * NS_PER_MS,
                    elapsedMs = cumulativeMs,
                    channel = RawTelemetryChannel.RR,
                    hrBpm = bpm,
                    rrMs = rr.toDouble(),
                    deviceId = cleanDeviceId
                )
                lineBuffer.setLength(0)
                row.appendCsvLine(lineBuffer, includeDeviceIdColumn = true)
                writer.append(lineBuffer).append('\n')
                writtenRows++
            }
            writer.flush()
            return writtenRows
        }
    }
}
