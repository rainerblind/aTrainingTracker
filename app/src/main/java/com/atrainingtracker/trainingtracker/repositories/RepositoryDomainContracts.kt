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
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.database.DevicesDatabaseMigrationV20Helper
import com.atrainingtracker.trainingtracker.database.ClusterWorkoutSnapshot
import com.atrainingtracker.trainingtracker.exporter.db.ExportStatusDatabaseManager
import com.atrainingtracker.trainingtracker.exporter.db.StravaUploadDbHelper
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext

/**
 * Canonical domain route key constants shared by lifecycle/tracking coordinators without importing
 * presentation-layer `ui.navigation.NavRoutes` (`REQ-ARC-011.1`, `ATT-10145`).
 */
object AppRouteKeys {
    const val START_TRACKING: String = "start_tracking"
    const val SENSORS: String = "sensors"
    const val MORNING_HRV: String = "morning_hrv"
    const val HRV_TEST: String = "hrv_test"
    const val MAP: String = "map"
    const val START_LOCATIONS: String = "start_locations"
}

/** Semantic kind of an indirect tire pressure monitoring (iTPMS) alert (`REQ-ARC-011.1`). */
enum class TpmsAlertKind {
    LOW_PRESSURE,
    SLOW_PUNCTURE,
    DUAL_REAR_PUNCTURE,
    DUAL_FRONT_PUNCTURE
}

/** Domain severity tier for an iTPMS alert (`REQ-ARC-011.1`). */
enum class TpmsAlertSeverity {
    WARNING,
    CRITICAL
}

/** Locale-free domain event emitted by [ItpmsSessionCoordinator] and formatted at the UI boundary (`REQ-ARC-011.1`). */
data class TpmsAlertEvent(
    val kind: TpmsAlertKind,
    val severity: TpmsAlertSeverity,
    val dropPercentage: Double
)

/**
 * Domain event bus bridging iTPMS alerts from `repositories/` to `ui.WorkoutNavigationEvents`
 * without upward `ui.*` imports or hardcoded `Locale.US` UI formatting (`REQ-ARC-011.1`).
 */
object TpmsAlertEventBus {
    private val _events = MutableSharedFlow<TpmsAlertEvent?>(
        replay = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val events: SharedFlow<TpmsAlertEvent?> = _events.asSharedFlow()

    private val listeners = ArrayList<(Context, TpmsAlertEvent) -> Unit>()
    private var pendingUnbridged: Pair<Context, TpmsAlertEvent>? = null

    fun registerListener(listener: (Context, TpmsAlertEvent) -> Unit) {
        val pending = synchronized(this) {
            if (!listeners.contains(listener)) listeners.add(listener)
            pendingUnbridged.also { pendingUnbridged = null }
        }
        if (pending != null) {
            runCatching { listener(pending.first, pending.second) }
        }
    }

    fun unregisterListener(listener: (Context, TpmsAlertEvent) -> Unit) {
        synchronized(this) { listeners.remove(listener) }
    }

    fun publish(context: Context, event: TpmsAlertEvent) {
        _events.tryEmit(event)
        val snapshot = synchronized(this) {
            if (listeners.isEmpty()) {
                pendingUnbridged = context to event
                emptyList()
            } else {
                pendingUnbridged = null
                listeners.toList()
            }
        }
        for (listener in snapshot) {
            runCatching { listener(context, event) }
        }
    }

    fun consume() {
        synchronized(this) { pendingUnbridged = null }
        _events.tryEmit(null)
    }

    internal fun snapshotListenersForTesting(): List<(Context, TpmsAlertEvent) -> Unit> =
        synchronized(this) { listeners.toList() }
}

/**
 * Covariant domain snapshot of a workout being deleted, decoupling [WorkoutDeletionCoordinator]
 * from `ui.aftermath.WorkoutData` (`REQ-ARC-011.1`).
 */
interface DeletableWorkoutSnapshot {
    val id: Long
    val finished: Boolean
    val fileBaseName: String?
    val clusterId: Long
    val equipmentId: Long
    val sportId: Long

    fun toClusterWorkoutSnapshot(): ClusterWorkoutSnapshot
}

/**
 * Dependency-inversion port allowing [WorkoutDeletionCoordinator] to purge export-status rows and
 * evict any active UI status flows without importing `ui.components.export.ExportStatusRepository` (`REQ-ARC-011.1`).
 */
object ExportDeletionPort {
    @Volatile
    private var handler: ((Context, String) -> Unit)? = null

    fun register(deletionHandler: ((Context, String) -> Unit)?) {
        handler = deletionHandler
    }

    fun deleteExportWorkout(context: Context, fileBaseName: String) {
        val registered = handler
        if (registered != null) {
            registered(context, fileBaseName)
        } else {
            ExportStatusDatabaseManager.getInstance(context).deleteWorkout(fileBaseName)
        }
    }
}

/**
 * Repository-encapsulated snapshot of persisted workout identifiers and source provenance used
 * to seed `ExistingWorkoutsSnapshot` without exposing raw DB managers (`REQ-ARC-013.2`).
 */
data class ExistingWorkoutIdentifiers(
    val baseNames: Set<String> = emptySet(),
    val stravaIds: Set<String> = emptySet(),
    val baseNameSources: Map<String, com.atrainingtracker.trainingtracker.database.WorkoutSource> = emptyMap(),
    val stravaIdSources: Map<String, com.atrainingtracker.trainingtracker.database.WorkoutSource> = emptyMap()
)

/**
 * Dependency-inversion port decoupling `migration/` importers (e.g., `LegacyImportEngine`) from
 * `ui.components.export.ExportStatusRepository` for Strava upload cleanup and export-row checks
 * (`REQ-ARC-013.1`).
 */
object ExportStatusPersistencePort {
    @Volatile
    private var stravaDeleteHandler: ((Context, String) -> Int)? = null

    @Volatile
    private var exportRowCountHandler: ((Context, String) -> Int)? = null

    @Volatile
    private var stravaUpdateHandler: ((Context, String, String?, String?, String?, String?) -> Unit)? = null

    fun registerHandlers(
        onDeleteStravaWorkout: ((Context, String) -> Int)? = null,
        onGetExportRowCount: ((Context, String) -> Int)? = null,
        onUpdateStravaAll: ((Context, String, String?, String?, String?, String?) -> Unit)? = null
    ) {
        stravaDeleteHandler = onDeleteStravaWorkout
        exportRowCountHandler = onGetExportRowCount
        stravaUpdateHandler = onUpdateStravaAll
    }

    fun deleteStravaWorkout(context: Context, fileBaseName: String): Int {
        val registered = stravaDeleteHandler
        return if (registered != null) {
            registered(context, fileBaseName)
        } else {
            StravaUploadDbHelper.getInstance(context).deleteWorkout(fileBaseName)
        }
    }

    fun getExportStatusRowCount(context: Context, fileBaseName: String): Int {
        val registered = exportRowCountHandler
        return if (registered != null) {
            registered(context, fileBaseName)
        } else {
            ExportStatusDatabaseManager.getInstance(context).getExportRows(fileBaseName).size
        }
    }

    @Suppress("LongParameterList")
    fun updateStravaAll(
        context: Context,
        fileBaseName: String,
        uploadId: String?,
        activityId: String?,
        status: String?,
        activityData: String?
    ) {
        val registered = stravaUpdateHandler
        if (registered != null) {
            registered(context, fileBaseName, uploadId, activityId, status, activityData)
        } else {
            StravaUploadDbHelper.getInstance(context)
                .updateAll(fileBaseName, uploadId, activityId, status, activityData)
        }
    }
}

/**
 * Domain event bus for persisted iTPMS baseline circumference updates, decoupling
 * [BANALServiceRepository] and [ItpmsSessionCoordinator] from `DeviceDataRepository` (`REQ-ARC-011.1`).
 */
object DeviceBaselineEvents {
    const val BASELINE_PENDING_RECALIBRATION: Double = -1.0

    private val _baselineCircumferenceChanged = MutableSharedFlow<Long>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    @JvmStatic
    val baselineCircumferenceChanged: SharedFlow<Long> = _baselineCircumferenceChanged.asSharedFlow()

    private val learnedListeners = CopyOnWriteArrayList<(Long, Double) -> Unit>()

    fun registerBaselineLearnedListener(listener: (Long, Double) -> Unit) {
        if (!learnedListeners.contains(listener)) {
            learnedListeners.add(listener)
        }
    }

    fun unregisterBaselineLearnedListener(listener: (Long, Double) -> Unit): Boolean =
        learnedListeners.remove(listener)

    @JvmStatic
    fun notifyBaselineCircumferenceChanged(deviceId: Long) {
        _baselineCircumferenceChanged.tryEmit(deviceId)
    }

    @JvmStatic
    @JvmOverloads
    fun notifyBaselineCircumferenceLearned(
        deviceId: Long,
        baselineMeters: Double,
        emitChanged: Boolean = true
    ) {
        if (deviceId <= 0L || !baselineMeters.isFinite() || baselineMeters <= 0.0) return
        for (listener in learnedListeners) {
            runCatching { listener(deviceId, baselineMeters) }
        }
        if (emitChanged) {
            _baselineCircumferenceChanged.tryEmit(deviceId)
        }
    }
}

/**
 * Dependency-inversion port for persisting power-meter crank length without [PowerMeterControlRepository]
 * importing `banalservice.ui.devices.devicedata.DeviceDataRepository` (`REQ-ARC-011.1`).
 */
interface CrankLengthPersistencePort {
    suspend fun updateCrankLengthMm(deviceId: Long, crankLengthMm: Double?): Boolean

    companion object {
        @Volatile
        private var provider: ((Context) -> CrankLengthPersistencePort)? = null

        fun registerProvider(portProvider: ((Context) -> CrankLengthPersistencePort)?) {
            provider = portProvider
        }

        internal fun currentProviderForTesting(): ((Context) -> CrankLengthPersistencePort)? = provider

        fun resolve(context: Context): CrankLengthPersistencePort {
            val appCtx = runCatching { context.applicationContext ?: context }.getOrDefault(context)
            return provider?.invoke(appCtx) ?: DirectSqliteCrankLengthPort(appCtx)
        }
    }
}

private class DirectSqliteCrankLengthPort(private val appContext: Context) : CrankLengthPersistencePort {
    override suspend fun updateCrankLengthMm(deviceId: Long, crankLengthMm: Double?): Boolean =
        withContext(Dispatchers.IO) {
            val normalized = crankLengthMm?.let {
                if (!DevicesDatabaseMigrationV20Helper.isValidCrankLengthMm(it)) return@withContext false
                DevicesDatabaseMigrationV20Helper.normalizeCrankLengthMm(it)
            }
            val dbManager = DevicesDatabaseManager.getInstance(appContext)
            DevicesDatabaseMigrationV20Helper.setCrankLengthMm(dbManager, deviceId, normalized)
        }
}
