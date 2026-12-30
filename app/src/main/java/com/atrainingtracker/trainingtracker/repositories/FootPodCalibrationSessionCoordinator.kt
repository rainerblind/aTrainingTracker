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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.trainingtracker.repositories

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.MyDevice
import com.atrainingtracker.banalservice.devices.MyRemoteDevice
import com.atrainingtracker.banalservice.odometry.FootPodCalibrator
import com.atrainingtracker.banalservice.odometry.PhoneCarriageMode
import com.atrainingtracker.banalservice.odometry.RawFootPodDistanceProvider
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.database.FootPodCalibrationSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Coordinates live foot pod auto-calibration, per-shoe factor resolution with sensor fallback,
 * and off-main persistence + [BANALService.CALIBRATION_FACTOR_CHANGED] broadcasts (`REQ-SEN-044`).
 * Lifecycle owned by [BANALService.onCreate]/[BANALService.onDestroy]; leaf [stateLock] only.
 */
class FootPodCalibrationSessionCoordinator private constructor(private val appContext: Context) {

    data class ResolvedCalibrationScope(
        val deviceId: Long,
        val equipmentId: Long?,
        val effectiveFactor: Double,
        val autoCalibrateEnabled: Boolean,
        val isShoeSpecificFactorPresent: Boolean
    )

    private data class DeviceSessionState(
        val deviceId: Long,
        var hydrated: Boolean = false,
        var hydrationInFlight: Boolean = false,
        var autoCalibrateEnabled: Boolean = true,
        var activeEquipmentId: Long? = null,
        var activeFactor: Double = 1.0,
        var initialSessionFactor: Double = 1.0,
        var hasOnlinePersistence: Boolean = false,
        var lastBroadcastFactor: Double = Double.NaN,
        var calibrator: FootPodCalibrator = FootPodCalibrator(1.0)
    )

    private data class PersistRequest(
        val deviceId: Long,
        val equipmentId: Long?,
        val factor: Double,
        val qualifiedDistanceMeters: Double,
        val workoutId: Long?,
        val timestampMs: Long
    )

    private val stateLock = Any()
    private val deviceStates = LinkedHashMap<Long, DeviceSessionState>()
    private val workoutInitialLiveFactors = LinkedHashMap<Pair<Long, Long>, Double>()
    private val scopeExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        runCatching { Log.e(TAG, "Uncaught exception in FootPodCalibrationSessionCoordinator", throwable) }
    }
    private var observerScope: CoroutineScope? = null
    private var observerJob: Job? = null
    private var isObserving: Boolean = false

    @Volatile internal var ioDispatcher: CoroutineDispatcher = Dispatchers.IO
    @Volatile internal var clockMsProvider: () -> Long = System::currentTimeMillis
    @Volatile internal var broadcastDispatcher: (Context, Intent) -> Unit = { ctx, intent -> ctx.sendBroadcast(intent) }

    private fun getOrCreateManagedScopeLocked(): CoroutineScope =
        observerScope ?: CoroutineScope(SupervisorJob() + scopeExceptionHandler).also { observerScope = it }

    fun startObserving() {
        val scope = synchronized(stateLock) {
            if (isObserving) return
            isObserving = true
            getOrCreateManagedScopeLocked()
        }
        val job = scope.launch(ioDispatcher) {
            EquipmentRepository.equipmentLinksChanged.collectLatest { syncActiveFactorsNow() }
        }
        val shouldCancel = synchronized(stateLock) {
            if (!isObserving || observerScope !== scope) {
                true
            } else {
                observerJob = job
                false
            }
        }
        if (shouldCancel) {
            job.cancel()
            return
        }
        syncActiveFactorsAsync()
    }

    fun stopObservingAndReset() {
        val scopeToCancel = synchronized(stateLock) {
            isObserving = false
            observerJob = null
            observerScope.also {
                observerScope = null
                deviceStates.clear()
                workoutInitialLiveFactors.clear()
            }
        }
        scopeToCancel?.cancel()
    }

    internal fun getWorkoutInitialLiveFactor(workoutId: Long, deviceId: Long): Double? =
        synchronized(stateLock) { workoutInitialLiveFactors[workoutId to deviceId] }

    private fun recordWorkoutInitialFactorsLocked(workoutId: Long) {
        if (workoutId <= 0L) return
        deviceStates.values.filter { it.hydrated }.forEach { state ->
            if (workoutInitialLiveFactors.size >= MAX_CACHED_WORKOUT_FACTORS) {
                workoutInitialLiveFactors.keys.firstOrNull()?.let { workoutInitialLiveFactors.remove(it) }
            }
            workoutInitialLiveFactors[workoutId to state.deviceId] = state.initialSessionFactor
        }
    }

    fun resolveEffectiveScope(deviceId: Long): ResolvedCalibrationScope {
        val devicesDb = DevicesDatabaseManager.getInstance(appContext)
        val equipmentRepo = EquipmentRepository.getInstance(appContext)
        val fallbackFactor = sanitizeFactor(devicesDb.getCalibrationFactor(deviceId))
        val autoCalEnabled = devicesDb.isFootPodAutoCalibrateEnabled(deviceId)
        val uniqueShoeId = equipmentRepo.resolveUniqueActiveRunShoeForDevice(deviceId)?.id
        val shoeRecord = uniqueShoeId?.let { equipmentRepo.getFootPodShoeCalibrationFactor(deviceId, it) }
        val effectiveFactor = shoeRecord?.let { sanitizeFactor(it.calibrationFactor) } ?: fallbackFactor
        return ResolvedCalibrationScope(deviceId, uniqueShoeId, effectiveFactor, autoCalEnabled, shoeRecord != null)
    }

    fun syncFactorForDeviceAsync(deviceId: Long) {
        if (deviceId > 0L) launchIoTask { syncFactorForDeviceNow(deviceId) }
    }

    fun syncActiveFactorsAsync() {
        launchIoTask { syncActiveFactorsNow() }
    }

    internal fun syncActiveFactorsNow() {
        val activeIds = LinkedHashSet<Long>()
        val dm = runCatching { BANALService.getDeviceManager() }.getOrNull()
        dm?.activeDevicesIncludingSpeedAndLocationDevices?.forEach { dev ->
            if (dev.deviceType == DeviceType.RUN_SPEED && dev.deviceId > 0L) activeIds.add(dev.deviceId)
        }
        synchronized(stateLock) { activeIds.addAll(deviceStates.keys) }
        activeIds.forEach { syncFactorForDeviceNow(it) }
    }

    internal fun syncFactorForDeviceNow(deviceId: Long): ResolvedCalibrationScope? {
        val scope = deviceId.takeIf { it > 0L }?.let {
            runCatching { resolveEffectiveScope(it) }
                .onFailure { t -> Log.w(TAG, "syncFactorForDeviceNow failed for device $it", t) }
                .getOrNull()
        } ?: return null
        val liveDeviceFactor = findConnectedRunSpeedDevice(deviceId)?.calibrationFactor
        val shouldBroadcast = synchronized(stateLock) { applyResolvedScopeLocked(deviceId, scope, liveDeviceFactor) }
        if (shouldBroadcast) broadcastCalibrationFactor(deviceId, scope.effectiveFactor)
        return scope
    }

    private fun applyResolvedScopeLocked(
        deviceId: Long, scope: ResolvedCalibrationScope, liveDeviceFactor: Double?
    ): Boolean {
        val state = deviceStates.getOrPut(deviceId) { DeviceSessionState(deviceId) }
        val scopeOrFactorChanged = state.hydrated && (
            state.activeEquipmentId != scope.equipmentId ||
                abs(state.activeFactor - scope.effectiveFactor) > BROADCAST_EPSILON
            )
        val wasHydrated = state.hydrated
        state.hydrated = true; state.hydrationInFlight = false
        state.autoCalibrateEnabled = scope.autoCalibrateEnabled
        state.activeEquipmentId = scope.equipmentId; state.activeFactor = scope.effectiveFactor
        if (!wasHydrated || !state.hasOnlinePersistence) state.initialSessionFactor = scope.effectiveFactor
        val needsUnconvergedReset = !state.calibrator.isConverged &&
            state.calibrator.calibrationFactor != scope.effectiveFactor
        if (scopeOrFactorChanged || needsUnconvergedReset) state.calibrator = FootPodCalibrator(scope.effectiveFactor)
        val currentApplied = liveDeviceFactor ?: state.lastBroadcastFactor
        val diff = !currentApplied.isFinite() || abs(currentApplied - scope.effectiveFactor) > BROADCAST_EPSILON
        if (diff) state.lastBroadcastFactor = scope.effectiveFactor
        return diff
    }

    @Suppress("LongParameterList")
    fun onRawGnssSample(
        runSpeedDevices: List<MyDevice>, latitude: Double, longitude: Double, accuracyMeters: Double,
        speedMps: Double?, altitudeMeters: Double?, yawRateRadPerSec: Double?,
        bearingDeg: Double?, timestampMonoMs: Long,
        carriageMode: PhoneCarriageMode = PhoneCarriageMode.UNKNOWN
    ) {
        if (runSpeedDevices.isEmpty()) return
        val devicesToHydrate = mutableListOf<Long>()
        val persistRequests = mutableListOf<PersistRequest>()
        val nowWallMs = clockMsProvider()
        // Suppress body-mounted & UNKNOWN IMU yaw sway; keep rigid BIKE_HANDLEBAR IMU gate (REQ-SEN-047.2).
        val effectiveYawRad = if (carriageMode.isRigidChassisMount()) yawRateRadPerSec else null

        for (device in runSpeedDevices) {
            val rawDistM = extractRawDistanceMeters(device) ?: continue
            val cadenceSpm = (device.getSensor(SensorType.CADENCE)?.value as? Number)
                ?.toDouble()?.takeIf { it.isFinite() }
            processDeviceGnssSample(
                device.deviceId, latitude, longitude, accuracyMeters, speedMps, altitudeMeters,
                effectiveYawRad, bearingDeg, rawDistM, cadenceSpm, timestampMonoMs, nowWallMs,
                devicesToHydrate, persistRequests
            )
        }
        devicesToHydrate.forEach { syncFactorForDeviceAsync(it) }
        persistRequests.forEach { req -> launchIoTask { persistAndBroadcast(req) } }
    }

    private fun extractRawDistanceMeters(device: MyDevice): Double? =
        (device as? RawFootPodDistanceProvider)
            ?.takeIf { device.deviceType == DeviceType.RUN_SPEED && device.deviceId > 0L }
            ?.getRawCumulativeDistanceMeters()
            ?.takeIf { it.isFinite() && it >= 0.0 }

    @Suppress("LongParameterList")
    private fun processDeviceGnssSample(
        deviceId: Long, lat: Double, lon: Double, accM: Double, spdMps: Double?, altM: Double?,
        yawRad: Double?, bearingDeg: Double?, rawDistM: Double, cadenceSpm: Double?,
        tsMonoMs: Long, nowWallMs: Long, toHydrate: MutableList<Long>, toPersist: MutableList<PersistRequest>
    ) {
        synchronized(stateLock) {
            val state = deviceStates.getOrPut(deviceId) { DeviceSessionState(deviceId) }
            if (!state.hydrated) {
                if (!state.hydrationInFlight) { state.hydrationInFlight = true; toHydrate.add(deviceId) }
                return@synchronized
            }
            if (!state.autoCalibrateEnabled) return@synchronized
            state.calibrator.processTelemetry(
                lat, lon, altM, rawDistM, accM, spdMps, cadenceSpm, yawRad, bearingDeg, null, tsMonoMs
            )
            if (state.calibrator.shouldPersistOnlineUpdate()) {
                val factor = state.calibrator.calibrationFactor
                val dist = state.calibrator.totalQualifiedDistanceMeters
                state.calibrator.markOnlinePersisted(factor)
                state.hasOnlinePersistence = true
                state.activeFactor = factor; state.lastBroadcastFactor = factor
                toPersist.add(PersistRequest(deviceId, state.activeEquipmentId, factor, dist, null, nowWallMs))
            }
        }
    }

    fun onNonTrackingMode(mode: TrackingMode) {
        synchronized(stateLock) {
            when (mode) {
                TrackingMode.PAUSED -> deviceStates.values.forEach { it.calibrator.breakSegment() }
                TrackingMode.READY -> deviceStates.clear()
                else -> Unit
            }
        }
    }

    private fun isFlushEligible(state: DeviceSessionState): Boolean =
        state.hydrated && state.autoCalibrateEnabled && state.calibrator.hasUnpersistedChange()

    fun flushConvergedOnWorkoutEnd(
        workoutId: Long,
        workoutEquipmentId: Long?,
        timestampMs: Long = clockMsProvider()
    ): Int {
        val pending = synchronized(stateLock) {
            recordWorkoutInitialFactorsLocked(workoutId)
            deviceStates.values.mapNotNull { state ->
                if (isFlushEligible(state)) {
                    val factor = state.calibrator.calibrationFactor
                    val dist = state.calibrator.totalQualifiedDistanceMeters
                    state.calibrator.markOnlinePersisted(factor)
                    state.hasOnlinePersistence = true
                    state.activeFactor = factor; state.lastBroadcastFactor = factor
                    PersistRequest(
                        state.deviceId, state.activeEquipmentId, factor, dist,
                        workoutId.takeIf { it > 0L }, timestampMs
                    )
                } else {
                    null
                }
            }
        }
        if (pending.isEmpty()) return 0
        val equipmentRepo = EquipmentRepository.getInstance(appContext)
        val verifiedShoeId = workoutEquipmentId?.takeIf { it > 0L && equipmentRepo.isRunShoeEquipment(it) }
        return pending.count { req -> persistAndBroadcast(req.copy(equipmentId = verifiedShoeId ?: req.equipmentId)) }
    }

    private fun persistAndBroadcast(req: PersistRequest): Boolean = runCatching {
        val devicesDb = DevicesDatabaseManager.getInstance(appContext)
        val equipmentRepo = EquipmentRepository.getInstance(appContext)
        val clamped = sanitizeFactor(req.factor)
        if (req.equipmentId != null && req.equipmentId > 0L) {
            equipmentRepo.recordFootPodCalibration(
                req.deviceId, req.equipmentId, clamped, req.timestampMs,
                FootPodCalibrationSource.ONLINE_GNSS, req.workoutId, req.qualifiedDistanceMeters, true
            )
        } else {
            devicesDb.setCalibrationFactor(req.deviceId, clamped)
            equipmentRepo.recordFootPodCalibration(
                req.deviceId, null, clamped, req.timestampMs,
                FootPodCalibrationSource.ONLINE_GNSS, req.workoutId, req.qualifiedDistanceMeters, false
            )
        }
        broadcastCalibrationFactor(req.deviceId, clamped)
        true
    }.onFailure {
        Log.w(TAG, "Failed persisting online foot pod calibration for device ${req.deviceId}", it)
    }.getOrDefault(false)

    private fun broadcastCalibrationFactor(deviceId: Long, factor: Double) {
        val intent = Intent(BANALService.CALIBRATION_FACTOR_CHANGED).apply {
            putExtra(BANALService.DEVICE_ID, deviceId)
            putExtra(BANALService.CALIBRATION_FACTOR, factor)
            setPackage(appContext.packageName)
        }
        runCatching { broadcastDispatcher(appContext, intent) }
            .onFailure { Log.w(TAG, "Failed broadcasting CALIBRATION_FACTOR_CHANGED for device $deviceId", it) }
    }

    private fun findConnectedRunSpeedDevice(deviceId: Long): MyRemoteDevice? {
        val dm = runCatching { BANALService.getDeviceManager() }.getOrNull() ?: return null
        return dm.activeDevicesIncludingSpeedAndLocationDevices?.firstOrNull {
            it is MyRemoteDevice && it.deviceType == DeviceType.RUN_SPEED && it.deviceId == deviceId
        } as? MyRemoteDevice
    }

    private fun launchIoTask(block: suspend () -> Unit) {
        val scope = synchronized(stateLock) { getOrCreateManagedScopeLocked() }
        scope.launch(ioDispatcher) { block() }
    }

    private fun sanitizeFactor(raw: Double): Double =
        if (raw.isFinite() && raw > 0.0) {
            raw.coerceIn(FootPodCalibrator.MIN_CALIBRATION_FACTOR, FootPodCalibrator.MAX_CALIBRATION_FACTOR)
        } else {
            1.0
        }

    companion object {
        private const val TAG = "FootPodCalSessionCoord"
        private const val BROADCAST_EPSILON = 1e-6
        private const val MAX_CACHED_WORKOUT_FACTORS = 16
        @Volatile private var instance: FootPodCalibrationSessionCoordinator? = null

        init {
            PersistencePortBootstrap.registerFootPodPorts()
        }

        @JvmStatic fun getInstance(context: Context): FootPodCalibrationSessionCoordinator =
            instance ?: synchronized(this) {
                instance ?: FootPodCalibrationSessionCoordinator(context.applicationContext).also { instance = it }
            }
        @JvmStatic fun getExistingInstanceOrNull(): FootPodCalibrationSessionCoordinator? = instance
        @JvmStatic @VisibleForTesting fun resetForTesting() {
            synchronized(this) { instance?.stopObservingAndReset(); instance = null }
        }
    }
}
