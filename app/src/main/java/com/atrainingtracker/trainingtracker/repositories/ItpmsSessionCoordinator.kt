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
import android.util.Log
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.MyDevice
import com.atrainingtracker.banalservice.devices.MyRemoteDevice
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.banalservice.tpms.DualWheelTpmsEstimator
import com.atrainingtracker.banalservice.tpms.IndirectTpmsEstimator
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.trainingtracker.database.WheelCircumferenceRecord
import com.atrainingtracker.trainingtracker.database.WheelPosition
import com.atrainingtracker.trainingtracker.ui.WorkoutNavigationEvents
import com.google.android.gms.maps.model.LatLng
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Snapshot of one 1-Hz iTPMS telemetry tick forwarded from [BANALServiceRepository]. */
internal data class ItpmsTelemetryTick(
    val wheelDevices: List<MyDevice>,
    val location: LatLng?,
    val accuracyMeters: Double?,
    val bearingDeg: Double?,
    val speedMps: Double?,
    val altitudeMeters: Double?,
    val yawRateRadPerSec: Double?,
    val timestampMs: Long,
    val bearingTimestampMs: Long? = if (bearingDeg != null) timestampMs else null,
    val overrideWheelDistances: Map<Long, Double>? = null
)

/**
 * Coordinates single-wheel GNSS & GPS-free dual-wheel iTPMS telemetry, off-main-thread baseline
 * loading/backfill, mid-ride reset clearing, and workout-end persistence (`REQ-SEN-036`, `ATT-9948`).
 */
internal class ItpmsSessionCoordinator(
    private val appContext: Context,
    private val repositoryScope: CoroutineScope,
    private val itpmsEstimator: IndirectTpmsEstimator,
    private val perDeviceItpmsEstimators: ConcurrentHashMap<Long, IndirectTpmsEstimator>,
    private val dualWheelTpmsEstimator: DualWheelTpmsEstimator,
    private val activeDeviceIdsProvider: () -> List<Long>
) {
    private data class PendingTpmsAlert(
        val titleRes: Int,
        val msgRes: Int,
        val severity: WorkoutNavigationEvents.TpmsAlertSeverity,
        val dropPercentage: Double
    )
    private val itpmsLock = Any()
    private val cachedBaselineCircumferences = ConcurrentHashMap<Long, Double>()
    private val pendingBaselineLoads = ConcurrentHashMap.newKeySet<Long>()
    private val baselineLoadGenerations = ConcurrentHashMap<Long, AtomicLong>()
    private val pendingPersistPerDevice = LinkedHashMap<Long, Double>()
    private var pendingPersistFallbackMeters: Double? = null
    private var prevDualBearingDeg: Double? = null
    private var prevDualBearingTimestampMs: Long? = null
    @Volatile private var itpmsIoDispatcher: CoroutineDispatcher = Dispatchers.IO
    @Volatile private var baselineCircumferenceLoader: suspend (Long) -> Double = ::loadPersistedBaselineMeters
    @Volatile private var rawBaselineReader: (Long) -> Double = ::readRawBaselineMeters
    @Volatile private var baselineCircumferenceWriter: (Long, Double) -> Unit = ::writeBaselineMeters
    @Volatile private var circumferenceHistoryReader: (Long) -> List<WheelCircumferenceRecord> =
        ::readCircumferenceHistoryForDevice
    internal fun configureForTesting(
        loader: (suspend (Long) -> Double)? = null,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        rawReader: ((Long) -> Double)? = null,
        writer: ((Long, Double) -> Unit)? = null,
        historyReader: ((Long) -> List<WheelCircumferenceRecord>)? = null
    ) {
        itpmsIoDispatcher = ioDispatcher
        rawBaselineReader = rawReader ?: ::readRawBaselineMeters
        baselineCircumferenceWriter = writer ?: ::writeBaselineMeters
        circumferenceHistoryReader = historyReader ?: ::readCircumferenceHistoryForDevice
        baselineCircumferenceLoader = loader ?: ::loadPersistedBaselineMeters
        cachedBaselineCircumferences.clear()
        pendingBaselineLoads.clear()
        baselineLoadGenerations.clear()
        synchronized(itpmsLock) { clearPendingPersistLocked(); clearDualBearingFallbackLocked() }
    }
    internal fun processTelemetryTick(tick: ItpmsTelemetryTick, wheelPositionResolver: (MyDevice) -> WheelPosition?) {
        val pendingAlerts = mutableListOf<PendingTpmsAlert>()
        synchronized(itpmsLock) {
            if (tick.wheelDevices.isNotEmpty() && isValidGnssTick(tick)) processSingleWheelGnssTick(tick, pendingAlerts)
            if (tick.wheelDevices.size >= 2) processDualWheelTick(tick, wheelPositionResolver, pendingAlerts)
            else breakDualWheelSegmentLocked()
        }
        for (alert in pendingAlerts) emitTpmsAlert(alert)
    }

    /** Event-driven single-wheel raw GNSS path decoupled from the 1-Hz dual-wheel clock (`REQ-SEN-040.2`). */
    internal fun processSingleWheelGnssSample(tick: ItpmsTelemetryTick) {
        if (tick.wheelDevices.isEmpty() || !isValidGnssTick(tick)) return
        val pendingAlerts = mutableListOf<PendingTpmsAlert>()
        synchronized(itpmsLock) { processSingleWheelGnssTick(tick, pendingAlerts) }
        for (alert in pendingAlerts) emitTpmsAlert(alert)
    }

    /** 1-Hz GPS-free dual-wheel evaluation driven by `ClockDevice` (`REQ-SEN-040.2`). */
    internal fun processDualWheelClockTick(
        tick: ItpmsTelemetryTick,
        wheelPositionResolver: (MyDevice) -> WheelPosition?
    ) {
        val pendingAlerts = mutableListOf<PendingTpmsAlert>()
        synchronized(itpmsLock) {
            if (tick.wheelDevices.size >= 2) processDualWheelTick(tick, wheelPositionResolver, pendingAlerts)
            else breakDualWheelSegmentLocked()
        }
        for (alert in pendingAlerts) emitTpmsAlert(alert)
    }

    private fun isValidGnssTick(tick: ItpmsTelemetryTick): Boolean {
        val acc = tick.accuracyMeters
        val bearing = tick.bearingDeg
        return tick.location != null && acc != null && acc.isFinite() && acc >= 0.0 &&
            bearing != null && bearing.isFinite()
    }
    private fun processSingleWheelGnssTick(tick: ItpmsTelemetryTick, pendingAlerts: MutableList<PendingTpmsAlert>) {
        val loc = tick.location
        val acc = tick.accuracyMeters
        val bearing = tick.bearingDeg
        if (loc == null || acc == null || bearing == null) return
        val overrides = tick.overrideWheelDistances
        for (dev in tick.wheelDevices) {
            val dist = if (overrides != null) {
                overrides[dev.deviceId]
            } else {
                (dev.getSensor(SensorType.DISTANCE_m)?.value as? Number)?.toDouble()
            }
            if (dist != null) {
                val calib = (dev as? MyRemoteDevice)?.calibrationFactor ?: DEFAULT_CALIBRATION_METERS
                getOrCreateItpmsEstimator(dev.deviceId).processTelemetry(
                    loc.latitude, loc.longitude, bearing, acc, tick.speedMps ?: 0.0,
                    tick.altitudeMeters, dist, calib, tick.timestampMs, tick.yawRateRadPerSec
                )?.let { pendingAlerts.add(mapSingleWheelAlert(it)) }
            }
        }
    }
    private fun processDualWheelTick(
        tick: ItpmsTelemetryTick,
        wheelPositionResolver: (MyDevice) -> WheelPosition?,
        pendingAlerts: MutableList<PendingTpmsAlert>
    ) {
        val front = tick.wheelDevices.firstOrNull { wheelPositionResolver(it) == WheelPosition.FRONT }
        val rear = tick.wheelDevices.firstOrNull { wheelPositionResolver(it) == WheelPosition.REAR }
        if (front == null || rear == null) { breakDualWheelSegmentLocked(); return }
        val fDist = (front.getSensor(SensorType.DISTANCE_m)?.value as? Number)?.toDouble()
        val rDist = (rear.getSensor(SensorType.DISTANCE_m)?.value as? Number)?.toDouble()
        if (fDist == null || rDist == null) { breakDualWheelSegmentLocked(); return }
        val frontCal = ensureBaselineLoaded(front.deviceId) > 0.0
        val rearCal = ensureBaselineLoaded(rear.deviceId) > 0.0
        dualWheelTpmsEstimator.isCalibrated = frontCal && rearCal
        val effectiveYawRate = resolveEffectiveYawRateRadPerSecLocked(tick)
        val fCalib = (front as? MyRemoteDevice)?.calibrationFactor ?: DEFAULT_CALIBRATION_METERS
        val rCalib = (rear as? MyRemoteDevice)?.calibrationFactor ?: DEFAULT_CALIBRATION_METERS
        dualWheelTpmsEstimator.processTelemetry(
            fDist, rDist, tick.speedMps ?: 0.0, effectiveYawRate, fCalib, rCalib
        )?.let { pendingAlerts.add(mapDualWheelAlert(it)) }
    }

    private fun resolveEffectiveYawRateRadPerSecLocked(tick: ItpmsTelemetryTick): Double? =
        tick.yawRateRadPerSec?.takeIf { it.isFinite() }?.also { clearDualBearingFallbackLocked() }
            ?: computeGnssBearingRateLocked(tick)

    private fun computeGnssBearingRateLocked(tick: ItpmsTelemetryTick): Double? {
        val bTs = resolveFreshBearingTimestamp(tick)
        val validBearing = tick.bearingDeg?.takeIf { it.isFinite() && isValidFallbackAccuracy(tick.accuracyMeters) }
        val prevB = prevDualBearingDeg; val prevT = prevDualBearingTimestampMs
        val dtSec = if (bTs != null && prevT != null) (bTs - prevT) / MILLIS_PER_SECOND else Double.NaN
        val backwardTs = dtSec.isFinite() && dtSec < 0.0
        var rateRadPerSec: Double? = null
        if (bTs == null || validBearing == null || backwardTs) {
            clearDualBearingFallbackLocked()
        } else if (dtSec != 0.0) {
            prevDualBearingDeg = validBearing; prevDualBearingTimestampMs = bTs
            if (prevB != null && dtSec.isFinite() && dtSec <= MAX_DUAL_BEARING_DT_SEC) {
                val wrapped = ((validBearing - prevB) % FULL_CIRCLE_DEG + HALF_CIRCLE_OFFSET_DEG) % FULL_CIRCLE_DEG
                rateRadPerSec = Math.toRadians(abs(wrapped - HALF_CIRCLE_DEG) / dtSec)
            }
        }
        return rateRadPerSec
    }

    private fun resolveFreshBearingTimestamp(tick: ItpmsTelemetryTick): Long? =
        tick.bearingTimestampMs?.takeIf { it > 0L && (tick.timestampMs - it) in 0L..MAX_DUAL_BEARING_AGE_MS }

    private fun isValidFallbackAccuracy(acc: Double?): Boolean =
        acc != null && acc.isFinite() && acc in 0.0..MAX_FALLBACK_ACC_M

    internal fun breakDualWheelSegment() = synchronized(itpmsLock) { breakDualWheelSegmentLocked() }
    internal fun breakAllSegments() = synchronized(itpmsLock) {
        itpmsEstimator.breakSegment()
        perDeviceItpmsEstimators.values.forEach { it.breakSegment() }
        breakDualWheelSegmentLocked()
    }
    internal fun onWheelSensorDisconnected(sensorId: Long) = synchronized(itpmsLock) {
        perDeviceItpmsEstimators[sensorId]?.breakSegment()
        breakDualWheelSegmentLocked()
    }
    private fun breakDualWheelSegmentLocked() {
        dualWheelTpmsEstimator.breakSegment()
        clearDualBearingFallbackLocked()
    }
    private fun clearDualBearingFallbackLocked() { prevDualBearingDeg = null; prevDualBearingTimestampMs = null }

    private fun mapSingleWheelAlert(alert: IndirectTpmsEstimator.TpmsAlertResult): PendingTpmsAlert = when (alert) {
        is IndirectTpmsEstimator.TpmsAlertResult.LowPressure -> PendingTpmsAlert(
            R.string.itpms_low_pressure_reminder_title, R.string.itpms_low_pressure_reminder_message,
            WorkoutNavigationEvents.TpmsAlertSeverity.WARNING, alert.dropPercentage
        )
        is IndirectTpmsEstimator.TpmsAlertResult.SlowPuncture -> PendingTpmsAlert(
            R.string.itpms_slow_puncture_alert_title, R.string.itpms_slow_puncture_alert_message,
            WorkoutNavigationEvents.TpmsAlertSeverity.CRITICAL, alert.dropPercentage
        )
    }
    private fun mapDualWheelAlert(alert: DualWheelTpmsEstimator.DualWheelTpmsAlert): PendingTpmsAlert = when (alert) {
        is DualWheelTpmsEstimator.DualWheelTpmsAlert.RearPuncture -> PendingTpmsAlert(
            R.string.itpms_dual_puncture_rear_title, R.string.itpms_dual_puncture_rear_message,
            WorkoutNavigationEvents.TpmsAlertSeverity.CRITICAL, alert.dropPercentage
        )
        is DualWheelTpmsEstimator.DualWheelTpmsAlert.FrontPuncture -> PendingTpmsAlert(
            R.string.itpms_dual_puncture_front_title, R.string.itpms_dual_puncture_front_message,
            WorkoutNavigationEvents.TpmsAlertSeverity.CRITICAL, alert.dropPercentage
        )
    }
    private fun emitTpmsAlert(alert: PendingTpmsAlert) {
        val dropStr = String.format(Locale.US, "%.1f%%", alert.dropPercentage)
        WorkoutNavigationEvents.triggerTpmsAlert(
            WorkoutNavigationEvents.TpmsAlert(
                appContext.getString(alert.titleRes), appContext.getString(alert.msgRes, dropStr),
                alert.severity, alert.dropPercentage
            )
        )
    }
    internal fun refreshBaselineForDevice(deviceId: Long) {
        if (deviceId <= 0L) return
        val gen = nextBaselineLoadGeneration(deviceId)
        repositoryScope.launch { loadAndApplyBaseline(deviceId, gen, fromExplicitEvent = true) }
    }
    internal fun refreshAllBaselines() {
        val ids = (perDeviceItpmsEstimators.keys + cachedBaselineCircumferences.keys + activeDeviceIdsProvider())
            .filter { it > 0L }.distinct()
        val targets = ids.associateWith { nextBaselineLoadGeneration(it) }
        if (targets.isEmpty()) return
        repositoryScope.launch { for ((id, gen) in targets) loadAndApplyBaseline(id, gen, fromExplicitEvent = false) }
    }
    /** Clears unconsumed stale snapshots on `READY -> TRACKING` start and refreshes baselines (`REQ-SEN-036.3`). */
    internal fun onTrackingStarted() {
        synchronized(itpmsLock) { clearPendingPersistLocked(); clearDualBearingFallbackLocked() }
        refreshAllBaselines()
    }
    /** Discards any unconsumed pending circumference snapshot (abort, idle-stop, fresh start; `REQ-SEN-038.2`). */
    internal fun discardPendingPersist() = synchronized(itpmsLock) { clearPendingPersistLocked() }
    /** Snapshots locked circumferences before reset across duplicate `clearBreadcrumbs()` (`REQ-SEN-036.3`). */
    internal fun clearSession() {
        synchronized(itpmsLock) {
            snapshotLockedEstimatorsLocked(pendingPersistPerDevice)
            liveLockedFallbackMeters()?.let { pendingPersistFallbackMeters = it }
            itpmsEstimator.resetSession()
            perDeviceItpmsEstimators.values.forEach { it.resetSession() }
            dualWheelTpmsEstimator.resetSession()
            clearDualBearingFallbackLocked()
        }
        refreshAllBaselines()
    }
    private fun clearPendingPersistLocked() { pendingPersistPerDevice.clear(); pendingPersistFallbackMeters = null }
    private fun liveLockedFallbackMeters(): Double? = itpmsEstimator.startCircumferenceMeters
        .takeIf { itpmsEstimator.isStartLocked && isValidCircumferenceMeters(it) }
    private fun snapshotLockedEstimatorsLocked(target: MutableMap<Long, Double>) {
        for ((devId, est) in perDeviceItpmsEstimators) {
            if (est.isStartLocked && isValidCircumferenceMeters(est.startCircumferenceMeters)) {
                target[devId] = est.startCircumferenceMeters
            }
        }
    }
    internal fun persistConvergedCircumferences(
        targetEquipmentId: Long?,
        positionLookup: (Long, Long) -> WheelPosition,
        timestampMs: Long,
        fallbackEquipmentResolver: ((Set<Long>) -> Long?)? = null
    ): List<Long> {
        val mergedPerDevice = LinkedHashMap<Long, Double>()
        val resolvedFallback: Double?
        synchronized(itpmsLock) {
            mergedPerDevice.putAll(pendingPersistPerDevice)
            snapshotLockedEstimatorsLocked(mergedPerDevice)
            resolvedFallback = liveLockedFallbackMeters() ?: pendingPersistFallbackMeters
            clearPendingPersistLocked()
        }
        persistLearnedDeviceBaselines(mergedPerDevice)
        val resolvedEqId = targetEquipmentId?.takeIf { it > 0L }
            ?: fallbackEquipmentResolver?.invoke(mergedPerDevice.keys)?.takeIf { it > 0L }
            ?: return emptyList()
        return persistHistoryRecords(resolvedEqId, mergedPerDevice, resolvedFallback, positionLookup, timestampMs)
    }
    private fun persistHistoryRecords(
        eqId: Long,
        mergedPerDevice: Map<Long, Double>,
        fallbackMeters: Double?,
        positionLookup: (Long, Long) -> WheelPosition,
        timestampMs: Long
    ): List<Long> {
        val eqRepo = EquipmentRepository.getInstance(appContext)
        val inserted = mutableListOf<Long>()
        val src = WheelCircumferenceRecord.SOURCE_GNSS_AUTO
        for ((devId, meters) in mergedPerDevice) {
            val rowId = eqRepo.addCircumferenceHistory(
                eqId, timestampMs, positionLookup(eqId, devId), (meters * MILLIMETERS_PER_METER).roundToInt(), src
            )
            if (rowId > 0L) inserted.add(rowId)
        }
        if (inserted.isEmpty() && fallbackMeters != null) {
            val rowId = eqRepo.addCircumferenceHistory(
                eqId, timestampMs, WheelPosition.UNSPECIFIED, (fallbackMeters * MILLIMETERS_PER_METER).roundToInt(), src
            )
            if (rowId > 0L) inserted.add(rowId)
        }
        return inserted
    }
    private fun persistLearnedDeviceBaselines(convergedPerDevice: Map<Long, Double>) {
        for ((devId, circMeters) in convergedPerDevice) {
            val existingRaw = if (devId > 0L && isValidCircumferenceMeters(circMeters)) {
                runCatching { rawBaselineReader(devId) }.getOrNull()
            } else {
                null
            }
            val needsPersist = existingRaw != null && (!existingRaw.isFinite() || existingRaw <= 0.0)
            if (needsPersist && runCatching { baselineCircumferenceWriter(devId, circMeters) }.isSuccess) {
                synchronized(itpmsLock) {
                    nextBaselineLoadGeneration(devId)
                    cachedBaselineCircumferences[devId] = circMeters
                    perDeviceItpmsEstimators[devId]?.baselineCircumferenceMeters = circMeters
                }
                DeviceDataRepository.notifyBaselineCircumferenceLearned(devId, circMeters)
            }
        }
    }
    private fun ensureBaselineLoaded(deviceId: Long): Double {
        cachedBaselineCircumferences[deviceId]?.let { return it }
        if (deviceId > 0L && pendingBaselineLoads.add(deviceId)) {
            val gen = nextBaselineLoadGeneration(deviceId)
            repositoryScope.launch {
                try {
                    loadAndApplyBaseline(deviceId, gen, fromExplicitEvent = false)
                } finally {
                    pendingBaselineLoads.remove(deviceId)
                }
            }
        }
        return 0.0
    }
    private fun getOrCreateItpmsEstimator(deviceId: Long): IndirectTpmsEstimator {
        val baseline = ensureBaselineLoaded(deviceId)
        val est = perDeviceItpmsEstimators.getOrPut(deviceId) { IndirectTpmsEstimator(baseline) }
        if (cachedBaselineCircumferences.containsKey(deviceId)) est.baselineCircumferenceMeters = baseline
        return est
    }
    private fun nextBaselineLoadGeneration(deviceId: Long): Long =
        baselineLoadGenerations.computeIfAbsent(deviceId) { AtomicLong(0L) }.incrementAndGet()
    private suspend fun loadAndApplyBaseline(deviceId: Long, generation: Long, fromExplicitEvent: Boolean) {
        if (deviceId <= 0L) return
        val raw = runCatching {
            withContext(itpmsIoDispatcher) { baselineCircumferenceLoader(deviceId) }
        }.onFailure { err ->
            if (err is CancellationException) throw err
            if (DEBUG) runCatching { Log.w(TAG, "Failed to load iTPMS baseline for $deviceId: ${err.message}") }
        }.getOrNull()
        if (raw != null) {
            synchronized(itpmsLock) {
                if (baselineLoadGenerations[deviceId]?.get() == generation) {
                    applyResolvedBaseline(deviceId, raw, fromExplicitEvent)
                }
            }
        }
    }
    private fun applyResolvedBaseline(deviceId: Long, rawBaselineMeters: Double, fromExplicitEvent: Boolean) {
        val prev = cachedBaselineCircumferences[deviceId] ?: 0.0
        val resolved = if (rawBaselineMeters.isFinite() && rawBaselineMeters > 0.0) rawBaselineMeters else 0.0
        val explicitReset = fromExplicitEvent && rawBaselineMeters.isFinite() && rawBaselineMeters < 0.0
        val resetTriggered = explicitReset || (prev > 0.0 && resolved <= 0.0)
        cachedBaselineCircumferences[deviceId] = resolved
        perDeviceItpmsEstimators[deviceId]?.let { est ->
            est.baselineCircumferenceMeters = resolved
            if (resetTriggered) est.resetSession()
        }
        if (resetTriggered) {
            pendingPersistPerDevice.remove(deviceId)
            dualWheelTpmsEstimator.resetSession()
            dualWheelTpmsEstimator.isCalibrated = false
            clearDualBearingFallbackLocked()
        }
    }
    private fun loadPersistedBaselineMeters(deviceId: Long): Double = rawBaselineReader(deviceId).let { raw ->
        when {
            !raw.isFinite() -> 0.0
            raw != 0.0 -> raw
            else -> tryBackfillLegacyGnssBaseline(deviceId)
        }
    }
    private fun tryBackfillLegacyGnssBaseline(deviceId: Long): Double {
        val latest = runCatching { circumferenceHistoryReader(deviceId).lastOrNull() }.getOrNull()
        val backfilled = latest?.takeIf { it.source == WheelCircumferenceRecord.SOURCE_GNSS_AUTO }
            ?.let { it.circumferenceMm / MILLIMETERS_PER_METER }
            ?.takeIf { isValidCircumferenceMeters(it) }
        if (backfilled != null) {
            runCatching { baselineCircumferenceWriter(deviceId, backfilled) }
            DeviceDataRepository.notifyBaselineCircumferenceLearned(deviceId, backfilled, emitChanged = false)
        }
        return backfilled ?: 0.0
    }
    private fun readRawBaselineMeters(deviceId: Long): Double =
        DevicesDatabaseManager.getInstance(appContext).getBaselineCircumference(deviceId)
    private fun writeBaselineMeters(deviceId: Long, baselineMeters: Double) =
        DevicesDatabaseManager.getInstance(appContext).setBaselineCircumference(deviceId, baselineMeters)
    private fun readCircumferenceHistoryForDevice(deviceId: Long): List<WheelCircumferenceRecord> =
        EquipmentRepository.getInstance(appContext).getCircumferenceHistoryForDevice(deviceId)

    companion object {
        private const val TAG = "ItpmsSessionCoordinator"
        private val DEBUG = BANALService.getDebug(true)
        private const val DEFAULT_CALIBRATION_METERS = 2.100
        private const val MILLIMETERS_PER_METER = 1000.0
        private const val MILLIS_PER_SECOND = 1000.0
        private const val MAX_DUAL_BEARING_DT_SEC = 5.0
        private const val MAX_DUAL_BEARING_AGE_MS = 5_000L
        private const val MAX_FALLBACK_ACC_M = 12.0
        private const val FULL_CIRCLE_DEG = 360.0
        private const val HALF_CIRCLE_DEG = 180.0
        private const val HALF_CIRCLE_OFFSET_DEG = 540.0
        internal const val MIN_VALID_CIRCUMFERENCE_METERS = 0.5
        internal const val MAX_VALID_CIRCUMFERENCE_METERS = 4.0
        internal fun isValidCircumferenceMeters(meters: Double): Boolean =
            meters.isFinite() && meters in MIN_VALID_CIRCUMFERENCE_METERS..MAX_VALID_CIRCUMFERENCE_METERS
    }
}
