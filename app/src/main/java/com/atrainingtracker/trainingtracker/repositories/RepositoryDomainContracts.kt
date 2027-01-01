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
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.database.DevicesDatabaseMigrationV20Helper
import com.atrainingtracker.database.DatabaseConstants
import com.atrainingtracker.trainingtracker.database.ClusterWorkoutSnapshot
import com.atrainingtracker.trainingtracker.exporter.ExportInfo
import com.atrainingtracker.trainingtracker.exporter.db.ExportStatusDatabaseManager
import com.atrainingtracker.trainingtracker.exporter.db.StravaUploadDbHelper
import com.google.android.gms.maps.model.LatLng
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

/**
 * Covariant domain snapshot of a workout for export & Health Connect sync, decoupling
 * `ExportManager`, `HealthConnectManager`, and `HealthConnectRecordMapper` from
 * `ui.aftermath.WorkoutData` (`REQ-ARC-015.1`).
 */
interface ExportableWorkoutSnapshot {
    val id: Long
    val fileBaseName: String?
    val workoutName: String
    val bSportType: BSportType
    val startTimeS: Long
    val totalTimeSec: Long
    val trainer: Boolean
    val totalDistance: Double
    val ascentMeters: Long
    val calories: Int?
    val uploadToStrava: Int
    val syncToHealthConnect: Boolean?
}

/**
 * Dependency-inversion port allowing `ExportWorker` to update export notifications without
 * importing `ui.components.export.ExportNotificationManager` (`REQ-ARC-015.1`).
 */
object ExportNotificationPort {
    @Volatile
    private var handler: ((Context, ExportInfo, Boolean) -> Unit)? = null

    fun register(notificationHandler: ((Context, ExportInfo, Boolean) -> Unit)?) {
        handler = notificationHandler
    }

    fun updateNotification(context: Context, exportInfo: ExportInfo, isFinished: Boolean) {
        handler?.invoke(context, exportInfo, isFinished)
    }
}

/**
 * Dependency-inversion port allowing `StravaUploader` to query and update Strava upload state
 * without importing `ui.components.export.ExportStatusRepository` (`REQ-ARC-015.1`).
 */
interface StravaUploadPersistencePort {
    fun getStravaActivityId(fileBaseName: String): String?
    fun deleteStravaWorkout(fileBaseName: String): Int
    fun updateStravaAll(
        fileBaseName: String,
        uploadId: String?,
        activityId: String?,
        status: String?,
        activityData: String?
    )
    fun updateStravaUploadId(fileBaseName: String, uploadId: String)
    fun updateStravaStatus(fileBaseName: String, status: String)
    fun updateStravaActivityId(fileBaseName: String, activityId: String)
    fun updateStravaActivityData(fileBaseName: String, activityData: String?)

    companion object {
        @Volatile
        private var provider: ((Context) -> StravaUploadPersistencePort)? = null

        fun registerProvider(portProvider: ((Context) -> StravaUploadPersistencePort)?) {
            provider = portProvider
        }

        fun resolve(context: Context): StravaUploadPersistencePort {
            val appCtx = runCatching { context.applicationContext ?: context }.getOrDefault(context)
            return provider?.invoke(appCtx) ?: DirectSqliteStravaUploadPort(appCtx)
        }
    }
}

private class DirectSqliteStravaUploadPort(private val appContext: Context) : StravaUploadPersistencePort {
    private val db get() = StravaUploadDbHelper.getInstance(appContext)
    override fun getStravaActivityId(fileBaseName: String): String? = db.getActivityId(fileBaseName)
    override fun deleteStravaWorkout(fileBaseName: String): Int = db.deleteWorkout(fileBaseName)
    override fun updateStravaAll(
        fileBaseName: String,
        uploadId: String?,
        activityId: String?,
        status: String?,
        activityData: String?
    ) = db.updateAll(fileBaseName, uploadId, activityId, status, activityData)
    override fun updateStravaUploadId(fileBaseName: String, uploadId: String) =
        db.updateUploadId(fileBaseName, uploadId)
    override fun updateStravaStatus(fileBaseName: String, status: String) =
        db.updateStatus(fileBaseName, status)
    override fun updateStravaActivityId(fileBaseName: String, activityId: String) =
        db.updateActivityId(fileBaseName, activityId)
    override fun updateStravaActivityData(fileBaseName: String, activityData: String?) =
        db.updateStravaActivityData(fileBaseName, activityData)
}

/** Encapsulated domain DTO for workout export headers (`REQ-DAT-042.3`, `REQ-ARC-015.1`). */
data class WorkoutExportHeader(
    val workoutId: Long = DatabaseConstants.INVALID_ID,
    val fileBaseName: String = "",
    val startTime: String = "",
    val totalTime: String = "0",
    val data: String = "--------",
    val goal: String = "",
    val method: String = "",
    val totalDistance: String = "0",
    val description: String = "",
    val workoutName: String = "",
    val sportTypeId: Long = DatabaseConstants.INVALID_ID,
    val indoorTrainerSession: Boolean = false,
    val calories: Int? = null,
    val totalAscent: Int? = null,
    val totalDescent: Int? = null,
    val avgSpeedMps: Double? = null,
    val rpe: Int? = null,
    val feel: Int? = null,
    val commute: Boolean = false,
    val race: Boolean = false,
    val epic: Boolean = false,
    val equipmentId: Long? = null,
    val equipmentName: String? = null,
    val normalizedPower: Double? = null,
    val intensityFactor: Double? = null,
    val tss: Double? = null,
    val workKj: Double? = null
)

/** Domain record representing an individual sample during workout stream export (`REQ-DAT-042.2`, `REQ-ARC-015.1`). */
data class WorkoutSampleRecord(
    val time: String? = null,
    val lapNr: Int = 0,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val altitude: Double? = null,
    val distanceM: Double? = null,
    val speedMps: Double? = null,
    val hr: Int? = null,
    val cadence: Double? = null,
    val power: Double? = null,
    val temperature: Double? = null,
    val radarThreatCount: Int? = null,
    val radarClosestDistanceM: Double? = null,
    val radarApproachSpeedMps: Double? = null,
    val radarVehicleCount: Int? = null,
    val radarPassingDistanceM: Double? = null,
    val radarLargeVehicleCount: Int? = null,
    val pedalPowerBalance: Double? = null,
    val torqueEffectivenessL: Double? = null,
    val torqueEffectivenessR: Double? = null,
    val pedalSmoothnessL: Double? = null,
    val pedalSmoothnessR: Double? = null,
    val pedalSmoothnessCombined: Double? = null,
    val verticalOscillationCm: Double? = null,
    val groundContactTimeMs: Double? = null,
    val groundContactBalancePct: Double? = null,
    val stepLengthM: Double? = null,
    val verticalRatioPct: Double? = null,
    val timeTotalS: Int? = null,
    val torque: Double? = null
)

/** Functional streaming consumer for sample iteration (`REQ-DAT-042.2`, `REQ-ARC-015.1`). */
fun interface SampleConsumer {
    fun accept(sample: WorkoutSampleRecord)
}

/** Abortable streaming consumer returning `true` to continue or `false` to stop the cursor scan early. */
fun interface AbortableSampleConsumer {
    fun accept(sample: WorkoutSampleRecord): Boolean
}

/** Column field type abstraction for raw sample table streaming without exposing `Cursor` (`§2.5`). */
typealias RawSampleValueType = com.atrainingtracker.trainingtracker.database.RawSampleValueType

/**
 * Cursor-free read-only row view for dynamic-column raw sample exports
 * (`CSVFileWriter`, `SensorDiagnosticBundlePackager`).
 */
typealias RawSampleRowView = com.atrainingtracker.trainingtracker.database.RawSampleRowView

/** Lazy forward iterator over [RawSampleRowView] entries backed by an open database cursor (`§2.5`). */
typealias RawSampleRowIterator = com.atrainingtracker.trainingtracker.database.RawSampleRowIterator

/** Functional callback invoked once with ordered table column names and a lazy row iterator (`§2.5`). */
typealias RawSampleTableConsumer = com.atrainingtracker.trainingtracker.database.RawSampleTableConsumer

/** Encapsulated metadata DTO for workout summary updates (`REQ-DAT-042.3`, `REQ-ARC-015.1`). */
data class WorkoutSummaryUpdateData(
    val sportId: Long,
    val workoutName: String,
    val description: String,
    val trainer: Boolean,
    val commute: Boolean,
    val race: Boolean,
    val bSportString: String,
    val bSportType: BSportType,
    val equipmentId: Long?
)

/** Encapsulated metadata DTO for workout duplicate checks (`REQ-DAT-042.3`, `REQ-ARC-015.1`). */
data class WorkoutDuplicateMetadata(
    val timeStartStr: String?,
    val startEpochSeconds: Long?,
    val bSportType: BSportType?,
    val durationSeconds: Long?
)

/** Encapsulated sample data collections for physiology computation (`REQ-DAT-042.4`, `REQ-WKO-044.3`). */
data class PowerSpeedHrSamples(
    val powerSamples: List<Double?>,
    val speedSamples: List<Double?>,
    val hrSamples: List<Double?>,
    val timestampsSec: List<Long?> = emptyList(),
    val positions: List<LatLng?> = emptyList()
)

/** Encapsulated domain model representing post-workout traffic and cycling rearview radar analytics (`REQ-RAD-005`). */
data class RadarTrafficSummary(
    val totalVehicles: Int = 0,
    val vehiclesPerKm: Double = 0.0,
    val vehiclesPerHour: Double = 0.0,
    val maxApproachSpeedMps: Double = 0.0,
    val maxVehicleSpeedMps: Double = 0.0,
    val highThreatPassCount: Int = 0,
    val closePassCount: Int = 0,
    val minPassingDistanceM: Double? = null,
    val heavyVehicleCount: Int = 0
)
