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

package com.atrainingtracker.trainingtracker.ui.components.export

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.core.content.ContextCompat
import com.atrainingtracker.trainingtracker.exporter.ExportStatusChangedBroadcaster
import com.atrainingtracker.trainingtracker.exporter.ExportType
import com.atrainingtracker.trainingtracker.exporter.db.ExportStatusDatabaseManager
import com.atrainingtracker.trainingtracker.exporter.db.StravaUploadDbHelper
import com.atrainingtracker.trainingtracker.repositories.ExportDeletionPort
import com.atrainingtracker.trainingtracker.repositories.StravaUploadPersistencePort
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import com.atrainingtracker.util.safeUnregisterReceiver
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Domain alias for persisted export status rows so UI providers avoid direct DB manager
 * coupling (`REQ-DAT-055.3`).
 */
typealias ExportStatusRow = ExportStatusDatabaseManager.ExportRow

/** Repository encapsulating workout export/Strava persistence and off-Main-thread status flows (`REQ-EXP-060.4`). */
class ExportStatusRepository private constructor(
    context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val stopTimeoutMillis: Long = DEFAULT_STOP_TIMEOUT_MS,
    private val maxCachedFlows: Int = DEFAULT_MAX_CACHED_FLOWS
) : StravaUploadPersistencePort {
    private val appContext: Context = context.applicationContext ?: context
    private val dataProvider = ExportStatusDataProvider(appContext)
    private val dbManager get() = ExportStatusDatabaseManager.getInstance(appContext)
    private val stravaUploadDbHelper get() = StravaUploadDbHelper.getInstance(appContext)
    private val repositoryScope = CoroutineScope(SupervisorJob() + ioDispatcher)

    private class CachedFlowEntry(var activeUpstreams: Int = 0) {
        lateinit var flow: StateFlow<List<ExportStatusGroupData>>
    }

    private val statusFlows = LinkedHashMap<String, CachedFlowEntry>(
        INITIAL_CACHE_CAPACITY,
        CACHE_LOAD_FACTOR,
        true
    )

    fun getExportStatusEntries(fileBaseName: String): List<ExportStatusEntry> =
        dbManager.getExportRows(fileBaseName).map {
            ExportStatusEntry(it.type, it.format, it.status, it.answer)
        }
    fun getExportStatusEntriesForWorkouts(fileBaseNames: Collection<String>): Map<String, List<ExportStatusEntry>> =
        dbManager.getExportRowsForWorkouts(fileBaseNames).mapValues { (_, rows) ->
            rows.map { ExportStatusEntry(it.type, it.format, it.status, it.answer) }
        }
    fun deleteExportWorkout(fileBaseName: String) {
        dbManager.deleteWorkout(fileBaseName)
        synchronized(statusFlows) { statusFlows.remove(fileBaseName) }
    }

    override fun getStravaActivityId(fileBaseName: String): String? {
        return stravaUploadDbHelper.getActivityId(fileBaseName)
    }

    override fun deleteStravaWorkout(fileBaseName: String): Int {
        return stravaUploadDbHelper.deleteWorkout(fileBaseName)
    }
    override fun updateStravaAll(
        fileBaseName: String,
        uploadId: String?,
        activityId: String?,
        status: String?,
        activityData: String?
    ) = stravaUploadDbHelper.updateAll(fileBaseName, uploadId, activityId, status, activityData)
    override fun updateStravaUploadId(fileBaseName: String, uploadId: String) =
        stravaUploadDbHelper.updateUploadId(fileBaseName, uploadId)
    override fun updateStravaStatus(fileBaseName: String, status: String) =
        stravaUploadDbHelper.updateStatus(fileBaseName, status)
    override fun updateStravaActivityId(fileBaseName: String, activityId: String) =
        stravaUploadDbHelper.updateActivityId(fileBaseName, activityId)
    override fun updateStravaActivityData(fileBaseName: String, activityData: String?) =
        stravaUploadDbHelper.updateStravaActivityData(fileBaseName, activityData)

    /** Returns a bounded, auto-evicting reactive [StateFlow] whose SQLite reads run on [ioDispatcher]. */
    fun getExportStatusFlow(fileBaseName: String): StateFlow<List<ExportStatusGroupData>> =
        synchronized(statusFlows) {
            statusFlows[fileBaseName]?.flow ?: createAndCacheFlowLocked(fileBaseName)
        }

    /** Delegates UI group formatting exclusively to [ExportStatusDataProvider] (`REQ-EXP-060.4`). */
    fun createGroupData(
        exportType: ExportType,
        rows: List<ExportStatusDatabaseManager.ExportRow>
    ): ExportStatusGroupData = dataProvider.createGroupDataFromRows(exportType, rows)

    @VisibleForTesting
    internal fun cachedStatusFlowCount(): Int = synchronized(statusFlows) { statusFlows.size }

    @VisibleForTesting
    internal fun closeScope() {
        repositoryScope.cancel()
        synchronized(statusFlows) { statusFlows.clear() }
    }

    private fun createAndCacheFlowLocked(fileBaseName: String): StateFlow<List<ExportStatusGroupData>> {
        val entry = CachedFlowEntry()
        entry.flow = createStatusFlow(fileBaseName, entry)
        statusFlows[fileBaseName] = entry
        trimCacheLocked(excludeKey = fileBaseName)
        return entry.flow
    }

    private fun trimCacheLocked(excludeKey: String) {
        while (statusFlows.size > maxCachedFlows) {
            val evictKey = statusFlows.entries
                .firstOrNull { (key, value) -> key != excludeKey && value.activeUpstreams == 0 }?.key
                ?: statusFlows.keys.firstOrNull { it != excludeKey }
                ?: break
            statusFlows.remove(evictKey)
        }
    }

    private fun createStatusFlow(
        fileBaseName: String,
        entry: CachedFlowEntry
    ): StateFlow<List<ExportStatusGroupData>> = callbackFlow {
        synchronized(statusFlows) { entry.activeUpstreams += 1 }
        val refreshSignals = Channel<Unit>(Channel.CONFLATED)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                val changedFile = intent?.getStringExtra(ExportStatusChangedBroadcaster.EXTRA_FILE_BASE_NAME)
                if (changedFile == null || changedFile == fileBaseName) {
                    refreshSignals.trySend(Unit)
                }
            }
        }
        registerStatusReceiver(
            receiver,
            IntentFilter(ExportStatusChangedBroadcaster.EXPORT_STATUS_CHANGED_INTENT)
        )
        val refreshJob = launch(ioDispatcher) {
            while (refreshSignals.receiveCatching().isSuccess) {
                val uiData = loadExportGroupsOffMain(fileBaseName) ?: continue
                send(uiData)
            }
        }
        refreshSignals.trySend(Unit)
        awaitClose {
            refreshSignals.close()
            refreshJob.cancel()
            appContext.safeUnregisterReceiver(receiver, TAG)
            synchronized(statusFlows) {
                entry.activeUpstreams = (entry.activeUpstreams - 1).coerceAtLeast(0)
                if (statusFlows[fileBaseName] === entry && entry.activeUpstreams == 0) {
                    statusFlows.remove(fileBaseName)
                }
            }
        }
    }.stateIn(repositoryScope, SharingStarted.WhileSubscribed(stopTimeoutMillis), emptyList())

    @Suppress("TooGenericExceptionCaught")
    private fun loadExportGroupsOffMain(fileBaseName: String): List<ExportStatusGroupData>? = try {
        dataProvider.createOrderedGroupDataList(dbManager.getExportRows(fileBaseName))
    } catch (e: Exception) {
        e.rethrowIfCancellation()
        Log.w(TAG, "Failed loading export status rows for $fileBaseName", e)
        null
    }

    private fun registerStatusReceiver(receiver: BroadcastReceiver, filter: IntentFilter) {
        if (Build.VERSION.SDK_INT == 0) {
            appContext.registerReceiver(receiver, filter)
        } else {
            ContextCompat.registerReceiver(appContext, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }
    }

    companion object {
        private const val TAG = "ExportStatusRepository"
        private const val DEFAULT_STOP_TIMEOUT_MS = 5_000L
        private const val DEFAULT_MAX_CACHED_FLOWS = 64
        private const val INITIAL_CACHE_CAPACITY = 16
        private const val CACHE_LOAD_FACTOR = 0.75f

        @Volatile
        private var INSTANCE: ExportStatusRepository? = null

        init {
            ExportDeletionPort.register { ctx, fileBaseName ->
                getInstance(ctx).deleteExportWorkout(fileBaseName)
            }
            StravaUploadPersistencePort.registerProvider { ctx ->
                getInstance(ctx)
            }
        }

        @JvmStatic
        fun getInstance(context: Context): ExportStatusRepository =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: ExportStatusRepository(context.applicationContext ?: context).also { INSTANCE = it }
            }

        @VisibleForTesting
        internal fun createForTesting(
            context: Context,
            ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
            stopTimeoutMillis: Long = DEFAULT_STOP_TIMEOUT_MS,
            maxCachedFlows: Int = DEFAULT_MAX_CACHED_FLOWS
        ): ExportStatusRepository = ExportStatusRepository(context, ioDispatcher, stopTimeoutMillis, maxCachedFlows)

        @VisibleForTesting
        fun resetForTesting(testInstance: ExportStatusRepository? = null) {
            val previous = INSTANCE
            INSTANCE = testInstance
            if (previous != null && previous !== testInstance) previous.closeScope()
        }
    }
}

