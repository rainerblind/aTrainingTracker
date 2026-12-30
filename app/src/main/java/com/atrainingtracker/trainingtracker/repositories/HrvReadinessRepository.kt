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

package com.atrainingtracker.trainingtracker.repositories

import android.content.Context
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectMorningCheckExporter
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessCalculator
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessDatabaseManager
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessResult
import com.atrainingtracker.trainingtracker.database.hrv.HrvSensorModality
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * Repository coordinating morning HRV readiness database persistence and Smallest Worthwhile Change (SWC)
 * autonomic readiness calculation (`REQ-PER-030.1`, `REQ-PER-030.4`).
 */
class HrvReadinessRepository(
    private val databaseManager: HrvReadinessDatabaseManager,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val onEntryPersisted: ((HrvReadinessEntry, Boolean) -> Unit)? = null
) {

    /**
     * Process-wide mutation signal shared across all [HrvReadinessRepository] instances so
     * Morning HRV auto-saves, manual saves, updates, deletions, and primary-flag changes
     * immediately refresh every active observer (`REQ-PER-032.5`, `REQ-PER-033`, `REQ-UI-525.3`).
     */
    val readinessMutationEvents: SharedFlow<Unit> = sharedReadinessMutationEvents.asSharedFlow()

    suspend fun insertEntry(entry: HrvReadinessEntry): Long =
        insertEntry(entry, skipHealthConnectSleepExport = false)

    /**
     * Inserts [entry] and notifies the asynchronous Health Connect Morning Check exporter with
     * the persisted row ID (`entry.copy(id = rowId)`), optionally suppressing `SleepSessionRecord`
     * export when sleep came from an unedited external Health Connect prefill (`REQ-SET-153.4`,
     * `REQ-SET-153.5`, `REQ-SET-153.6`).
     */
    suspend fun insertEntry(
        entry: HrvReadinessEntry,
        skipHealthConnectSleepExport: Boolean
    ): Long = withContext(ioDispatcher) {
        databaseManager.insertEntry(entry).also { rowId ->
            if (rowId > 0L) {
                sharedReadinessMutationEvents.tryEmit(Unit)
                onEntryPersisted?.invoke(entry.copy(id = rowId), skipHealthConnectSleepExport)
            }
        }
    }

    suspend fun updateEntry(entry: HrvReadinessEntry): Boolean =
        updateEntry(entry, skipHealthConnectSleepExport = false)

    /**
     * Updates [entry] in-place and notifies the asynchronous Health Connect Morning Check exporter,
     * optionally suppressing `SleepSessionRecord` export for unedited external Health Connect sleep
     * prefills (`REQ-SET-153.4`, `REQ-SET-153.5`, `REQ-SET-153.6`).
     */
    suspend fun updateEntry(
        entry: HrvReadinessEntry,
        skipHealthConnectSleepExport: Boolean
    ): Boolean = withContext(ioDispatcher) {
        databaseManager.updateEntry(entry).also { updated ->
            if (updated) {
                sharedReadinessMutationEvents.tryEmit(Unit)
                onEntryPersisted?.invoke(entry, skipHealthConnectSleepExport)
            }
        }
    }

    suspend fun deleteEntry(id: Long): Boolean = withContext(ioDispatcher) {
        databaseManager.deleteEntry(id).also { deleted ->
            if (deleted) sharedReadinessMutationEvents.tryEmit(Unit)
        }
    }

    suspend fun setPrimaryReading(id: Long, isPrimary: Boolean = true): Boolean = withContext(ioDispatcher) {
        databaseManager.setPrimaryReading(id, isPrimary).also { updated ->
            if (updated) sharedReadinessMutationEvents.tryEmit(Unit)
        }
    }

    suspend fun getEntryById(id: Long): HrvReadinessEntry? = withContext(ioDispatcher) {
        databaseManager.getEntryById(id)
    }

    suspend fun getEntriesForDate(dateIso: String, posture: HrvPosture): List<HrvReadinessEntry> = withContext(ioDispatcher) {
        databaseManager.getEntriesForDate(dateIso, posture)
    }

    suspend fun getEntriesForDateIso(dateIso: String): List<HrvReadinessEntry> = withContext(ioDispatcher) {
        databaseManager.getEntriesForDateIso(dateIso)
    }

    suspend fun getPrimaryEntryForDate(
        dateIso: String,
        posture: HrvPosture,
        sensorModality: HrvSensorModality? = null
    ): HrvReadinessEntry? = withContext(ioDispatcher) {
        databaseManager.getPrimaryEntryForDate(dateIso, posture, sensorModality)
    }

    /**
     * Checks whether a morning check entry has already been recorded for [dateIso] (ATT-7532 / REQ-UI-525.3).
     */
    suspend fun hasCompletedMorningCheck(dateIso: String): Boolean = withContext(ioDispatcher) {
        databaseManager.hasCompletedMorningCheck(dateIso)
    }

    /**
     * Checks off the Main thread whether at least one ECG chest-strap morning HRV entry exists in
     * `HrvReadiness.db` (`REQ-HRV-049.2`, `ATT-10472`).
     */
    suspend fun hasEcgMorningHrvHistory(): Boolean = withContext(ioDispatcher) {
        databaseManager.hasEcgMorningHrvHistory()
    }

    suspend fun getAllEntries(
        posture: HrvPosture? = null,
        sensorModality: HrvSensorModality? = null
    ): List<HrvReadinessEntry> = withContext(ioDispatcher) {
        databaseManager.getAllEntries(posture, sensorModality)
    }

    suspend fun calculateReadiness(
        targetDateIso: String,
        posture: HrvPosture,
        sensorModality: HrvSensorModality = HrvSensorModality.ECG
    ): HrvReadinessResult = withContext(ioDispatcher) {
        val targetDate = LocalDate.parse(targetDateIso)
        val dMinus59Iso = targetDate.minusDays(59).toString()
        val entries = databaseManager.getPrimaryEntriesInWindow(posture, dMinus59Iso, targetDateIso, sensorModality)
        HrvReadinessCalculator.calculateReadiness(targetDateIso, posture, entries, sensorModality)
    }

    companion object {
        private const val MUTATION_EVENT_BUFFER_CAPACITY = 32

        private val sharedReadinessMutationEvents = MutableSharedFlow<Unit>(
            replay = 0,
            extraBufferCapacity = MUTATION_EVENT_BUFFER_CAPACITY,
            onBufferOverflow = BufferOverflow.DROP_OLDEST
        )

        @Volatile
        private var instance: HrvReadinessRepository? = null

        @Volatile
        private var managedDatabaseManager: HrvReadinessDatabaseManager? = null

        @JvmStatic
        fun getInstance(context: Context): HrvReadinessRepository {
            val appContext = context.applicationContext ?: context
            return instance ?: synchronized(this) {
                instance ?: run {
                    val dbManager = HrvReadinessDatabaseManager.getInstance(appContext)
                    managedDatabaseManager = dbManager
                    HrvReadinessRepository(
                        databaseManager = dbManager,
                        onEntryPersisted = { persistedEntry, skipSleepExport ->
                            HealthConnectMorningCheckExporter.exportEntryAsync(
                                context = appContext,
                                entry = persistedEntry,
                                skipSleepExport = skipSleepExport
                            )
                        }
                    ).also { instance = it }
                }
            }
        }

        @JvmStatic
        @VisibleForTesting
        fun resetForTesting(newInstance: HrvReadinessRepository? = null) {
            val previousManagedDb: HrvReadinessDatabaseManager?
            synchronized(this) {
                val previous = instance
                instance = newInstance
                if (previous !== newInstance) {
                    previousManagedDb = managedDatabaseManager
                    managedDatabaseManager = null
                } else {
                    previousManagedDb = null
                }
            }
            if (previousManagedDb != null) {
                HrvReadinessDatabaseManager.resetForTesting(null)
            }
        }
    }
}
