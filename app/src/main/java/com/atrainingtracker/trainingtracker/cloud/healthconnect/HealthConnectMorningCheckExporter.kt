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

package com.atrainingtracker.trainingtracker.cloud.healthconnect

import android.content.Context
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.preference.PreferenceManager
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

/**
 * Asynchronous, echo-loop-safe publisher for exporting Morning Check measurements (HRV, Resting HR
 * & Sleep) and reusable [HealthConnectWellnessSnapshot] records to Android Health Connect
 * (`REQ-SET-153.1`, `REQ-SET-153.4`, `REQ-SET-153.5`, `REQ-SET-153.6`).
 */
object HealthConnectMorningCheckExporter {

    private const val TAG = "HCMorningCheckExport"
    const val PREF_EXPORT_MORNING_CHECK = "exportMorningCheckToHealthConnect"
    const val PREF_CLIENT_RECORD_VERSION = "healthConnectMorningCheckRecordVersion"
    private const val HEALTH_CONNECT_NOTE_PREFIX = "HealthConnect"
    private const val SERIAL_EXPORT_CONCURRENCY = 1

    private val exportDispatcher = Dispatchers.IO.limitedParallelism(SERIAL_EXPORT_CONCURRENCY)
    private val exportScope = CoroutineScope(SupervisorJob() + exportDispatcher)
    private val exportQueue = Channel<QueuedExport>(Channel.UNLIMITED)
    private var consumerStarted = false
    private val lastVersion = AtomicLong(0L)

    private sealed interface QueuedExport {
        data class Entry(
            val appContext: Context,
            val entry: HrvReadinessEntry,
            val skipSleepExport: Boolean,
            val clientRecordVersion: Long
        ) : QueuedExport

        data class Barrier(val done: CompletableDeferred<Unit>) : QueuedExport
    }

    @VisibleForTesting
    var exportAsyncDelegate: ((Context, HrvReadinessEntry, Boolean) -> Unit)? = null

    @VisibleForTesting
    var nowMsProvider: () -> Long = { System.currentTimeMillis() }

    /**
     * Returns whether opt-in Morning Check export to Health Connect is enabled (default `false`).
     */
    @JvmStatic
    fun isEnabled(context: Context): Boolean = runCatching {
        val appContext = context.applicationContext ?: context
        PreferenceManager.getDefaultSharedPreferences(appContext)
            .getBoolean(PREF_EXPORT_MORNING_CHECK, false)
    }.getOrDefault(false)

    /**
     * Persists the opt-in Morning Check Health Connect export toggle state.
     */
    @JvmStatic
    fun setEnabled(context: Context, enabled: Boolean) {
        runCatching {
            val appContext = context.applicationContext ?: context
            PreferenceManager.getDefaultSharedPreferences(appContext)
                .edit()
                .putBoolean(PREF_EXPORT_MORNING_CHECK, enabled)
                .apply()
        }
    }

    /**
     * Returns `true` when [entry] originated from Health Connect (overnight wearable import or
     * Health Connect provenance note) and MUST NOT be written back (`REQ-SET-153.6`).
     */
    @JvmStatic
    fun isHealthConnectOriginated(entry: HrvReadinessEntry): Boolean =
        entry.posture == HrvPosture.OVERNIGHT_WEARABLE ||
            entry.notes?.trim()?.startsWith(HEALTH_CONNECT_NOTE_PREFIX, ignoreCase = true) == true

    /**
     * Allocates a strictly monotonically increasing `clientRecordVersion` persisted across
     * restarts so repeated edits always supersede prior Health Connect records (`REQ-SET-153.5`).
     */
    @Synchronized
    fun nextClientRecordVersion(
        context: Context,
        nowMs: Long = nowMsProvider()
    ): Long {
        val appContext = context.applicationContext ?: context
        val persisted = readPersistedVersion(appContext)
        val floor = maxOf(lastVersion.get(), persisted)
        val next = maxOf(floor + 1L, maxOf(1L, nowMs))
        lastVersion.set(next)
        writePersistedVersion(appContext, next)
        return next
    }

    /**
     * Fires an off-main-thread export when opt-in is active and [entry] is locally originated.
     * Short-circuits synchronously before launching any coroutine when disabled or HC-originated.
     * Allocates `clientRecordVersion` and enqueues onto the FIFO serial export queue atomically
     * so back-to-back mutations always publish in strict submission order (`REQ-SET-153.5`).
     */
    @JvmStatic
    @JvmOverloads
    fun exportEntryAsync(
        context: Context,
        entry: HrvReadinessEntry,
        skipSleepExport: Boolean = false
    ) {
        val delegate = exportAsyncDelegate
        if (delegate != null) {
            delegate.invoke(context, entry, skipSleepExport)
            return
        }
        val appContext = context.applicationContext ?: context
        if (isEnabled(appContext) && !isHealthConnectOriginated(entry)) {
            synchronized(this) {
                val version = nextClientRecordVersion(appContext)
                ensureQueueConsumerLocked()
                exportQueue.trySend(
                    QueuedExport.Entry(
                        appContext = appContext,
                        entry = entry,
                        skipSleepExport = skipSleepExport,
                        clientRecordVersion = version
                    )
                )
            }
        }
    }

    /**
     * Exports a local Morning Check [entry] to Health Connect on the serial IO dispatcher, honoring
     * opt-in state, provenance echo-loop suppression, availability, and partial permission grants.
     *
     * @return [Result.success] with the count of records written (`0` when skipped/unpermitted),
     *         or [Result.failure] on SDK error without throwing uncaught exceptions.
     */
    suspend fun exportEntry(
        context: Context,
        entry: HrvReadinessEntry,
        skipSleepExport: Boolean = false,
        clientOverride: HealthConnectClient? = null
    ): Result<Int> = exportEntryInternal(
        context = context,
        entry = entry,
        skipSleepExport = skipSleepExport,
        clientRecordVersion = null,
        clientOverride = clientOverride
    )

    /**
     * Reusable snapshot publisher for Morning Check and future wellness exporters (`ATT-9616`).
     */
    suspend fun publishSnapshot(
        context: Context,
        snapshot: HealthConnectWellnessSnapshot,
        clientOverride: HealthConnectClient? = null
    ): Result<Int> = publishSnapshotWithVersion(
        context = context,
        snapshot = snapshot,
        clientRecordVersion = null,
        clientOverride = clientOverride
    )

    /**
     * Filters [records] strictly to granted Health Connect write permissions and upserts them
     * via `insertRecords` (with `updateRecords` fallback), catching all SDK failures cleanly.
     */
    @Suppress("TooGenericExceptionCaught")
    suspend fun publishRecords(
        context: Context,
        records: List<Record>,
        clientOverride: HealthConnectClient? = null
    ): Result<Int> = withContext(exportDispatcher) {
        val appContext = context.applicationContext ?: context
        if (records.isEmpty() || !HealthConnectManager.isAvailable(appContext)) {
            Result.success(0)
        } else {
            try {
                val client = clientOverride ?: HealthConnectManager.getClient(appContext)
                val granted = client.permissionController.getGrantedPermissions()
                val permitted = records.filter { isRecordPermitted(it, granted) }
                if (permitted.isEmpty()) {
                    Result.success(0)
                } else {
                    insertOrUpdateRecords(client, permitted)
                    Log.d(TAG, "Published ${permitted.size} Morning Check record(s) to Health Connect")
                    Result.success(permitted.size)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Morning Check Health Connect export failed: ${e.message}", e)
                Result.failure(e)
            }
        }
    }

    /**
     * Suspends until all previously enqueued [exportEntryAsync] tasks have completed on the FIFO
     * serial consumer.
     */
    @VisibleForTesting
    suspend fun awaitPendingExportsForTesting() {
        val barrier = CompletableDeferred<Unit>()
        synchronized(this) {
            if (!consumerStarted) {
                barrier.complete(Unit)
            } else {
                exportQueue.trySend(QueuedExport.Barrier(barrier))
            }
        }
        barrier.await()
    }

    @VisibleForTesting
    @Synchronized
    fun resetForTesting() {
        exportAsyncDelegate = null
        nowMsProvider = { System.currentTimeMillis() }
        lastVersion.set(0L)
    }

    private fun ensureQueueConsumerLocked() {
        if (!consumerStarted) {
            consumerStarted = true
            exportScope.launch {
                for (item in exportQueue) {
                    when (item) {
                        is QueuedExport.Entry -> runCatching {
                            exportEntryInternal(
                                context = item.appContext,
                                entry = item.entry,
                                skipSleepExport = item.skipSleepExport,
                                clientRecordVersion = item.clientRecordVersion,
                                clientOverride = null
                            )
                        }.onFailure { err ->
                            Log.w(TAG, "Unexpected async Morning Check export failure: ${err.message}", err)
                        }
                        is QueuedExport.Barrier -> item.done.complete(Unit)
                    }
                }
            }
        }
    }

    private suspend fun exportEntryInternal(
        context: Context,
        entry: HrvReadinessEntry,
        skipSleepExport: Boolean,
        clientRecordVersion: Long?,
        clientOverride: HealthConnectClient?
    ): Result<Int> = withContext(exportDispatcher) {
        val appContext = context.applicationContext ?: context
        if (!isEnabled(appContext) || isHealthConnectOriginated(entry)) {
            Result.success(0)
        } else {
            val snapshot = HealthConnectMorningCheckMapper.fromMorningCheckEntry(
                entry = entry,
                includeSleep = !skipSleepExport
            )
            publishSnapshotWithVersion(appContext, snapshot, clientRecordVersion, clientOverride)
        }
    }

    private suspend fun publishSnapshotWithVersion(
        context: Context,
        snapshot: HealthConnectWellnessSnapshot,
        clientRecordVersion: Long?,
        clientOverride: HealthConnectClient?
    ): Result<Int> = withContext(exportDispatcher) {
        val appContext = context.applicationContext ?: context
        if (!HealthConnectManager.isAvailable(appContext)) {
            Result.success(0)
        } else {
            val version = clientRecordVersion ?: nextClientRecordVersion(appContext)
            val records = HealthConnectMorningCheckMapper.buildRecords(snapshot, version)
            publishRecords(appContext, records, clientOverride)
        }
    }

    private fun isRecordPermitted(record: Record, granted: Set<String>): Boolean = when (record) {
        is HeartRateVariabilityRmssdRecord ->
            HealthPermission.getWritePermission(HeartRateVariabilityRmssdRecord::class) in granted
        is RestingHeartRateRecord ->
            HealthPermission.getWritePermission(RestingHeartRateRecord::class) in granted
        is SleepSessionRecord ->
            HealthPermission.getWritePermission(SleepSessionRecord::class) in granted
        else -> false
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun insertOrUpdateRecords(client: HealthConnectClient, records: List<Record>) {
        try {
            client.insertRecords(records)
        } catch (insertEx: Exception) {
            try {
                client.updateRecords(records)
            } catch (updateEx: Exception) {
                Log.w(TAG, "Update fallback failed after insert failure: ${updateEx.message}")
                throw insertEx
            }
        }
    }

    private fun readPersistedVersion(context: Context): Long = runCatching {
        PreferenceManager.getDefaultSharedPreferences(context)
            .getLong(PREF_CLIENT_RECORD_VERSION, 0L)
    }.getOrDefault(0L)

    private fun writePersistedVersion(context: Context, version: Long) {
        runCatching {
            PreferenceManager.getDefaultSharedPreferences(context)
                .edit()
                .putLong(PREF_CLIENT_RECORD_VERSION, version)
                .apply()
        }
    }
}
