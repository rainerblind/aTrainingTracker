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
import com.atrainingtracker.banalservice.tpms.ItpmsCalibrationCarryOverStore
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.trainingtracker.database.WheelCircumferenceRecord
import com.atrainingtracker.trainingtracker.database.WheelPosition
import com.atrainingtracker.trainingtracker.routes.GeoUtils
import com.atrainingtracker.trainingtracker.ui.WorkoutNavigationEvents
import com.atrainingtracker.trainingtracker.util.runCatchingCancellable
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
    val wheelDevices: List<MyDevice>, val location: LatLng?, val accuracyMeters: Double?,
    val bearingDeg: Double?, val speedMps: Double?, val altitudeMeters: Double?,
    val yawRateRadPerSec: Double?, val timestampMs: Long,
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
    private val activeDeviceIdsProvider: () -> List<Long>,
    private val activeEquipmentIdProvider: () -> Long? = { null }
) {
    private data class PendingTpmsAlert(
        val titleRes: Int, val msgRes: Int,
        val severity: WorkoutNavigationEvents.TpmsAlertSeverity, val dropPercentage: Double
    )
    private val itpmsLock = Any()
    private val cachedBaselineCircumferences = ConcurrentHashMap<Long, Double>()
    private val pendingBaselineLoads = ConcurrentHashMap.newKeySet<Long>()
    private val baselineLoadGenerations = ConcurrentHashMap<Long, AtomicLong>()
    private val explicitResetGenerations = ConcurrentHashMap<Long, AtomicLong>()
    private val explicitEquipmentResetGenerations = ConcurrentHashMap<Long, AtomicLong>()
    private val sessionGeneration = AtomicLong(0L)
    private val pendingPersistPerDevice = LinkedHashMap<Long, Double>()
    private val pendingPartialBlocksPerDevice =
        LinkedHashMap<Long, List<IndirectTpmsEstimator.CalibrationBlock>>()
    private val restoredOrPendingCarryOverPairs = HashSet<Pair<Long, Long>>()
    private val restoredCarryOverEquipmentPerDevice = HashMap<Long, Long>()
    private var pendingPersistFallbackMeters: Double? = null
    private var prevDualBearingDeg: Double? = null; private var prevDualBearingTimestampMs: Long? = null
    private var activeDualFrontId: Long = -1L; private var activeDualRearId: Long = -1L
    private var lastDualActiveTimestampMs: Long = Long.MIN_VALUE
    private var lastDualFrontDistMeters: Double = Double.NaN; private var lastDualRearDistMeters: Double = Double.NaN
    private var dualFrontStallTicks: Int = 0; private var dualRearStallTicks: Int = 0
    @Volatile private var itpmsIoDispatcher: CoroutineDispatcher = Dispatchers.IO
    @Volatile private var baselineCircumferenceLoader: suspend (Long) -> Double = ::loadPersistedBaselineMeters
    @Volatile private var rawBaselineReader: (Long) -> Double = ::readRawBaselineMeters
    @Volatile private var baselineCircumferenceWriter: (Long, Double) -> Unit = ::writeBaselineMeters
    @Volatile private var circumferenceHistoryReader: (Long) -> List<WheelCircumferenceRecord> =
        ::readCircumferenceHistoryForDevice
    private val defaultCarryOverLoader: (Long, Long, Long) -> List<IndirectTpmsEstimator.CalibrationBlock> =
        { d, e, now -> ItpmsCalibrationCarryOverStore.load(appContext, d, e, now) }
    private val defaultCarryOverSaver: (Long, Long, List<IndirectTpmsEstimator.CalibrationBlock>, Long) -> Unit =
        { d, e, b, ts -> ItpmsCalibrationCarryOverStore.save(appContext, d, e, b, ts) }
    private val defaultCarryOverClearPair: (Long, Long) -> Unit =
        { d, e -> ItpmsCalibrationCarryOverStore.clear(appContext, d, e) }
    private val defaultCarryOverClearDevice: (Long) -> Unit =
        { d -> ItpmsCalibrationCarryOverStore.clearForDevice(appContext, d) }
    @Volatile private var carryOverLoader = defaultCarryOverLoader
    @Volatile private var carryOverSaver = defaultCarryOverSaver
    @Volatile private var carryOverClearPair = defaultCarryOverClearPair
    @Volatile private var carryOverClearDevice = defaultCarryOverClearDevice
    @Volatile private var wallClockMsProvider: () -> Long = System::currentTimeMillis
    @Suppress("LongParameterList")
    internal fun configureForTesting(
        loader: (suspend (Long) -> Double)? = null, ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        rawReader: ((Long) -> Double)? = null, writer: ((Long, Double) -> Unit)? = null,
        historyReader: ((Long) -> List<WheelCircumferenceRecord>)? = null,
        carryOverReader: ((Long, Long, Long) -> List<IndirectTpmsEstimator.CalibrationBlock>)? = null,
        carryOverWriter: ((Long, Long, List<IndirectTpmsEstimator.CalibrationBlock>, Long) -> Unit)? = null,
        carryOverPairClearer: ((Long, Long) -> Unit)? = null, carryOverDeviceClearer: ((Long) -> Unit)? = null,
        clockProvider: (() -> Long)? = null
    ) {
        itpmsIoDispatcher = ioDispatcher
        rawBaselineReader = rawReader ?: ::readRawBaselineMeters
        baselineCircumferenceWriter = writer ?: ::writeBaselineMeters
        circumferenceHistoryReader = historyReader ?: ::readCircumferenceHistoryForDevice
        baselineCircumferenceLoader = loader ?: ::loadPersistedBaselineMeters
        carryOverLoader = carryOverReader ?: defaultCarryOverLoader
        carryOverSaver = carryOverWriter ?: defaultCarryOverSaver
        carryOverClearPair = carryOverPairClearer ?: defaultCarryOverClearPair
        carryOverClearDevice = carryOverDeviceClearer ?: defaultCarryOverClearDevice
        wallClockMsProvider = clockProvider ?: System::currentTimeMillis
        cachedBaselineCircumferences.clear(); pendingBaselineLoads.clear(); baselineLoadGenerations.clear()
        explicitResetGenerations.clear(); explicitEquipmentResetGenerations.clear()
        sessionGeneration.incrementAndGet()
        synchronized(itpmsLock) {
            clearPendingPersistLocked(); clearCarryOverTrackingLocked()
            clearDualBearingFallbackLocked(); clearActiveDualWheelPairLocked()
        }
    }
    internal fun processTelemetryTick(tick: ItpmsTelemetryTick, wheelPositionResolver: (MyDevice) -> WheelPosition?) {
        val pendingAlerts = mutableListOf<PendingTpmsAlert>()
        synchronized(itpmsLock) {
            if (tick.wheelDevices.size >= 2) processDualWheelTick(tick, wheelPositionResolver, pendingAlerts)
            else breakDualWheelSegmentLocked()
            if (tick.wheelDevices.isNotEmpty() && isValidGnssTick(tick)) processSingleWheelGnssTick(tick, pendingAlerts)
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
        tick: ItpmsTelemetryTick, wheelPositionResolver: (MyDevice) -> WheelPosition?
    ) {
        val pendingAlerts = mutableListOf<PendingTpmsAlert>()
        synchronized(itpmsLock) {
            if (tick.wheelDevices.size >= 2) processDualWheelTick(tick, wheelPositionResolver, pendingAlerts)
            else breakDualWheelSegmentLocked()
        }
        for (alert in pendingAlerts) emitTpmsAlert(alert)
    }
    private fun isValidGnssTick(tick: ItpmsTelemetryTick): Boolean {
        val loc = tick.location; val acc = tick.accuracyMeters; val bearing = tick.bearingDeg
        return loc != null && GeoUtils.isValidGpsCoordinate(loc.latitude, loc.longitude) &&
            acc != null && acc.isFinite() && acc >= 0.0 && bearing != null && bearing.isFinite()
    }
    private fun readFiniteDistance(dev: MyDevice): Double? =
        (dev.getSensor(SensorType.DISTANCE_m)?.value as? Number)?.toDouble()?.takeIf { it.isFinite() }
    private fun resolveCalibrationMeters(dev: MyDevice): Double =
        ((dev as? MyRemoteDevice)?.calibrationFactor ?: DEFAULT_CALIBRATION_METERS)
            .takeIf { it.isFinite() && it > 0.0 } ?: DEFAULT_CALIBRATION_METERS
    private fun processSingleWheelGnssTick(tick: ItpmsTelemetryTick, pendingAlerts: MutableList<PendingTpmsAlert>) {
        val loc = tick.location; val acc = tick.accuracyMeters; val bearing = tick.bearingDeg
        if (loc == null || acc == null || bearing == null) return
        val overrides = tick.overrideWheelDistances
        val activeEqId = activeEquipmentIdProvider()?.takeIf { it > 0L }
        val speed = tick.speedMps?.takeIf { it.isFinite() } ?: 0.0
        val altitude = tick.altitudeMeters?.takeIf { it.isFinite() }
        val yawRate = tick.yawRateRadPerSec?.takeIf { it.isFinite() }
        for (dev in tick.wheelDevices) {
            if (activeEqId != null && dev.deviceId > 0L) ensureCarryOverLoadedLocked(dev.deviceId, activeEqId)
            val dist = (if (overrides != null) overrides[dev.deviceId] else readFiniteDistance(dev))
                ?.takeIf { it.isFinite() }
            if (dist != null) {
                val est = getOrCreateItpmsEstimator(dev.deviceId)
                val alert = est.processTelemetry(
                    loc.latitude, loc.longitude, bearing, acc, speed, altitude, dist,
                    resolveCalibrationMeters(dev), tick.timestampMs, yawRate
                )
                if (alert is IndirectTpmsEstimator.TpmsAlertResult.SlowPuncture &&
                    shouldSuppressSingleWheelSlowPunctureLocked(dev.deviceId, tick)
                ) est.resetPhase2Detector() else if (alert != null) pendingAlerts.add(mapSingleWheelAlert(alert))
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
        val fDist = readFiniteDistance(front)
        val rDist = readFiniteDistance(rear)
        if (fDist == null || rDist == null) { breakDualWheelSegmentLocked(); return }
        val frontCal = ensureBaselineLoaded(front.deviceId) > 0.0
        val rearCal = ensureBaselineLoaded(rear.deviceId) > 0.0
        dualWheelTpmsEstimator.isCalibrated = frontCal && rearCal
        val effectiveYawRate = resolveEffectiveYawRateRadPerSecLocked(tick)
        val speed = tick.speedMps?.takeIf { it.isFinite() } ?: 0.0
        dualWheelTpmsEstimator.processTelemetry(
            fDist, rDist, speed, effectiveYawRate, resolveCalibrationMeters(front), resolveCalibrationMeters(rear)
        )?.let { pendingAlerts.add(mapDualWheelAlert(it)) }
        updateActiveDualSuppressionStateLocked(front.deviceId, rear.deviceId, fDist, rDist, tick.timestampMs)
    }

    private fun updateActiveDualSuppressionStateLocked(
        frontId: Long, rearId: Long, fDist: Double, rDist: Double, timestampMs: Long
    ) {
        val prevF = lastDualFrontDistMeters; val prevR = lastDualRearDistMeters
        if (isBackStep(prevF, fDist) || isBackStep(prevR, rDist)) {
            clearActiveDualWheelPairLocked(); lastDualFrontDistMeters = fDist; lastDualRearDistMeters = rDist; return
        }
        val frontMoved = isFwdStep(prevF, fDist); val rearMoved = isFwdStep(prevR, rDist)
        lastDualFrontDistMeters = fDist; lastDualRearDistMeters = rDist
        val stalled = advanceDualStallCountersLocked(frontMoved, rearMoved)
        val ready = dualWheelTpmsEstimator.isCalibrated && dualWheelTpmsEstimator.isStartLocked
        val samePair = activeDualFrontId == frontId && activeDualRearId == rearId
        if (stalled || !ready) disengageDualSuppressionLocked()
        else if ((frontMoved && rearMoved) || samePair) {
            activeDualFrontId = frontId; activeDualRearId = rearId; lastDualActiveTimestampMs = timestampMs
        }
    }
    private fun isBackStep(prev: Double, curr: Double): Boolean = prev.isFinite() && curr < prev - DUAL_DIST_EPSILON_M
    private fun isFwdStep(prev: Double, curr: Double): Boolean = prev.isFinite() && curr > prev + DUAL_DIST_EPSILON_M
    private fun advanceDualStallCountersLocked(frontMoved: Boolean, rearMoved: Boolean): Boolean {
        when {
            frontMoved && rearMoved -> { dualFrontStallTicks = 0; dualRearStallTicks = 0 }
            frontMoved -> { dualFrontStallTicks = 0; dualRearStallTicks++ }
            rearMoved -> { dualRearStallTicks = 0; dualFrontStallTicks++ }
        }
        val limit = DualWheelTpmsEstimator.MAX_SINGLE_WHEEL_STALL_TICKS
        return dualFrontStallTicks > limit || dualRearStallTicks > limit
    }
    private fun shouldSuppressSingleWheelSlowPunctureLocked(deviceId: Long, tick: ItpmsTelemetryTick): Boolean {
        val fId = activeDualFrontId; val rId = activeDualRearId
        if (!isDualSuppressionEligibleLocked(deviceId, fId, rId, tick.timestampMs)) return false
        val hasBoth = tick.wheelDevices.any { it.deviceId == fId } && tick.wheelDevices.any { it.deviceId == rId }
        val ov = tick.overrideWheelDistances
        val ovOk = ov == null || (ov[fId]?.isFinite() == true && ov[rId]?.isFinite() == true)
        return hasBoth && ovOk
    }
    private fun isDualSuppressionEligibleLocked(deviceId: Long, fId: Long, rId: Long, tsMs: Long): Boolean {
        val locked = dualWheelTpmsEstimator.isStartLocked && dualWheelTpmsEstimator.isCalibrated
        val matches = deviceId == fId || deviceId == rId
        val tracked = fId > 0L && rId > 0L && matches
        val lastTs = lastDualActiveTimestampMs
        val fresh = lastTs >= 0L && tsMs >= 0L && abs(tsMs - lastTs) <= MAX_DUAL_SUPPRESSION_AGE_MS
        return locked && tracked && fresh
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
        dualWheelTpmsEstimator.breakSegment(); clearDualBearingFallbackLocked(); clearActiveDualWheelPairLocked()
    }
    private fun clearDualBearingFallbackLocked() { prevDualBearingDeg = null; prevDualBearingTimestampMs = null }
    private fun disengageDualSuppressionLocked() {
        activeDualFrontId = -1L; activeDualRearId = -1L; lastDualActiveTimestampMs = Long.MIN_VALUE
    }
    private fun clearActiveDualWheelPairLocked() {
        disengageDualSuppressionLocked(); lastDualFrontDistMeters = Double.NaN; lastDualRearDistMeters = Double.NaN
        dualFrontStallTicks = 0; dualRearStallTicks = 0
    }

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
    /** Clears stale snapshots on start, pre-warms carry-over & baselines (`REQ-SEN-036.3`, `REQ-SEN-041.3`). */
    internal fun onTrackingStarted() {
        sessionGeneration.incrementAndGet()
        val activeEqId = activeEquipmentIdProvider()?.takeIf { it > 0L }
        val targetIds = if (activeEqId != null) collectActiveDeviceIds() else emptyList()
        synchronized(itpmsLock) {
            clearPendingPersistLocked(); clearCarryOverTrackingLocked()
            clearDualBearingFallbackLocked(); clearActiveDualWheelPairLocked()
            if (activeEqId != null) targetIds.forEach { ensureCarryOverLoadedLocked(it, activeEqId) }
        }
        refreshAllBaselines()
    }
    /** Evicts wrong-bike carry-over and triggers deduped async restore once bike resolves (`REQ-SEN-041.3`). */
    internal fun onActiveEquipmentResolved(resolvedEquipmentId: Long?) {
        val eqId = resolvedEquipmentId?.takeIf { it > 0L }
        val targetIds = if (eqId != null) collectActiveDeviceIds() else emptyList()
        synchronized(itpmsLock) {
            evictMismatchedCarryOverLocked(eqId)
            if (eqId != null) targetIds.forEach { ensureCarryOverLoadedLocked(it, eqId) }
        }
    }
    /** Discards pending locked & partial snapshots on abort/idle/fresh start (`REQ-SEN-038.2`, `REQ-SEN-041.3`). */
    internal fun discardPendingPersist() {
        sessionGeneration.incrementAndGet()
        synchronized(itpmsLock) { clearPendingPersistLocked() }
    }
    /** Snapshots locked & new-block partials before reset across duplicate calls (`REQ-SEN-036.3`, `REQ-SEN-041.3`). */
    internal fun clearSession() {
        sessionGeneration.incrementAndGet()
        synchronized(itpmsLock) {
            snapshotLockedEstimatorsLocked(pendingPersistPerDevice)
            for (lockedId in pendingPersistPerDevice.keys) pendingPartialBlocksPerDevice.remove(lockedId)
            snapshotPartialEstimatorsLocked(pendingPartialBlocksPerDevice)
            liveLockedFallbackMeters()?.let { pendingPersistFallbackMeters = it }
            itpmsEstimator.resetSession(); dualWheelTpmsEstimator.resetSession()
            perDeviceItpmsEstimators.values.forEach { it.resetSession() }
            clearCarryOverTrackingLocked(); clearDualBearingFallbackLocked(); clearActiveDualWheelPairLocked()
        }
        refreshAllBaselines()
    }
    /** Clears in-memory session & pending carry-over state when a device is unpaired or deleted (`REQ-SEN-041.4`). */
    internal fun onDeviceUnpairedOrDeleted(deviceId: Long) {
        if (deviceId <= 0L) return
        nextExplicitResetGeneration(deviceId)
        synchronized(itpmsLock) {
            pendingPersistPerDevice.remove(deviceId); pendingPartialBlocksPerDevice.remove(deviceId)
            clearCarryOverTrackingForDeviceLocked(deviceId); cachedBaselineCircumferences.remove(deviceId)
            perDeviceItpmsEstimators.remove(deviceId)?.resetSession(); breakDualWheelSegmentLocked()
        }
    }
    /** Invalidates equipment carry-over generation; clears live state only if active (`REQ-SEN-041.4`). */
    internal fun onEquipmentCarryOverCleared(equipmentId: Long) {
        if (equipmentId <= 0L) return
        nextExplicitEquipmentResetGeneration(equipmentId)
        synchronized(itpmsLock) {
            restoredOrPendingCarryOverPairs.removeAll { it.second == equipmentId }
            val matched = restoredCarryOverEquipmentPerDevice.entries.filter { it.value == equipmentId }.map { it.key }
            matched.forEach { restoredCarryOverEquipmentPerDevice.remove(it) }
            if (activeEquipmentIdProvider() == equipmentId) {
                pendingPartialBlocksPerDevice.clear()
                perDeviceItpmsEstimators.values.forEach { est -> if (!est.isStartLocked) est.resetSession() }
            } else {
                matched.forEach { id -> perDeviceItpmsEstimators[id]?.evictRestoredCarryOverBlocks() }
            }
        }
    }
    private fun evictMismatchedCarryOverLocked(resolvedEqId: Long?) {
        if (resolvedEqId == null && activeDeviceIdsProvider().none { it > 0L }) return
        val stale = restoredCarryOverEquipmentPerDevice.entries.filter { it.value != resolvedEqId }
        for ((devId, prevEqId) in stale) {
            val est = perDeviceItpmsEstimators[devId]
            if (resolvedEqId == null && (est?.totalCalibrationBlocksCompleted ?: 0) > 0) continue
            restoredCarryOverEquipmentPerDevice.remove(devId)
            restoredOrPendingCarryOverPairs.remove(Pair(devId, prevEqId))
            est?.evictRestoredCarryOverBlocks()
        }
    }
    private fun clearCarryOverTrackingLocked() {
        restoredOrPendingCarryOverPairs.clear(); restoredCarryOverEquipmentPerDevice.clear()
    }
    private fun clearCarryOverTrackingForDeviceLocked(id: Long) {
        restoredOrPendingCarryOverPairs.removeAll { it.first == id }; restoredCarryOverEquipmentPerDevice.remove(id)
    }
    private fun collectActiveDeviceIds(): List<Long> = activeDeviceIdsProvider().filter { it > 0L }.distinct()
        .ifEmpty { perDeviceItpmsEstimators.keys.filter { it > 0L }.distinct() }
    private fun clearPendingPersistLocked() {
        pendingPersistPerDevice.clear(); pendingPartialBlocksPerDevice.clear(); pendingPersistFallbackMeters = null
    }
    private fun liveLockedFallbackMeters(): Double? = itpmsEstimator.startCircumferenceMeters
        .takeIf { itpmsEstimator.isStartLocked && isValidCircumferenceMeters(it) }
    private fun snapshotLockedEstimatorsLocked(target: MutableMap<Long, Double>) {
        for ((devId, est) in perDeviceItpmsEstimators) {
            if (est.isStartLocked && isValidCircumferenceMeters(est.startCircumferenceMeters)) {
                target[devId] = est.startCircumferenceMeters
            }
        }
    }
    private fun snapshotPartialEstimatorsLocked(
        target: MutableMap<Long, List<IndirectTpmsEstimator.CalibrationBlock>>
    ) {
        for ((devId, est) in perDeviceItpmsEstimators) {
            if (!est.isStartLocked && est.totalCalibrationBlocksCompleted > 0 && devId !in pendingPersistPerDevice) {
                val exported = est.exportPartialCalibrationBlocks()
                if (exported.isNotEmpty()) target[devId] = exported
            }
        }
    }
    internal fun persistConvergedCircumferences(
        targetEquipmentId: Long?, positionLookup: (Long, Long) -> WheelPosition,
        timestampMs: Long, fallbackEquipmentResolver: ((Set<Long>) -> Long?)? = null
    ): List<Long> {
        val mergedPerDevice = LinkedHashMap<Long, Double>()
        val mergedPartialPerDevice = LinkedHashMap<Long, List<IndirectTpmsEstimator.CalibrationBlock>>()
        val estimatorDiagnostics: List<String>
        val resolvedFallback: Double?; val snapshotGen: Long
        synchronized(itpmsLock) {
            snapshotGen = sessionGeneration.get()
            mergedPerDevice.putAll(pendingPersistPerDevice); snapshotLockedEstimatorsLocked(mergedPerDevice)
            mergedPartialPerDevice.putAll(pendingPartialBlocksPerDevice)
            snapshotPartialEstimatorsLocked(mergedPartialPerDevice)
            for (lockedId in mergedPerDevice.keys) mergedPartialPerDevice.remove(lockedId)
            resolvedFallback = liveLockedFallbackMeters() ?: pendingPersistFallbackMeters
            estimatorDiagnostics = collectEstimatorDiagnosticsLocked()
        }
        val baselines = persistLearnedDeviceBaselines(mergedPerDevice)
        val resolvedEqId = targetEquipmentId?.takeIf { it > 0L }
            ?: fallbackEquipmentResolver?.invoke(mergedPerDevice.keys + mergedPartialPerDevice.keys)?.takeIf { it > 0L }
        if (resolvedEqId == null) {
            logFinalizationDiagnostics(null, mergedPerDevice.size, baselines, 0, 0, estimatorDiagnostics)
            return emptyList()
        }
        val persistedDeviceIds = HashSet<Long>(); val savedPartialDeviceIds = HashSet<Long>()
        var fallbackPersisted = false
        try {
            val inserted = persistHistoryRecords(
                resolvedEqId, mergedPerDevice, resolvedFallback, positionLookup, timestampMs, persistedDeviceIds
            ) { fallbackPersisted = true }
            persistPartialCarryOverLockedSafe(mergedPartialPerDevice, resolvedEqId, timestampMs, savedPartialDeviceIds)
            logFinalizationDiagnostics(
                resolvedEqId, mergedPerDevice.size, baselines, inserted.size,
                savedPartialDeviceIds.size, estimatorDiagnostics
            )
            return inserted
        } finally {
            finalizePersistCleanup(
                resolvedEqId, snapshotGen, mergedPerDevice.keys, persistedDeviceIds,
                savedPartialDeviceIds, fallbackPersisted
            )
        }
    }
    private fun collectEstimatorDiagnosticsLocked(): List<String> = perDeviceItpmsEstimators.entries.map { (id, est) ->
        val r95 = est.calibrationCiRelativeHalfWidth.takeIf { it.isFinite() }
            ?.let { String.format(Locale.US, "%.3f%%", it * PERCENT_SCALE) } ?: "n/a"
        "$id(L=${est.isStartLocked},b=${est.calibrationBlockCount},r95=$r95)"
    }
    private fun persistPartialCarryOverLockedSafe(
        partials: Map<Long, List<IndirectTpmsEstimator.CalibrationBlock>>,
        eqId: Long, timestampMs: Long, savedIds: MutableSet<Long>
    ) {
        for ((devId, blocks) in partials) {
            if (runCatching { carryOverSaver(devId, eqId, blocks, timestampMs) }.isSuccess) savedIds.add(devId)
        }
    }
    @Suppress("LongParameterList")
    private fun finalizePersistCleanup(
        eqId: Long, snapshotGen: Long, lockedKeys: Set<Long>, persistedIds: Set<Long>,
        savedPartialIds: Set<Long>, fallbackPersisted: Boolean
    ) {
        for (lockedId in persistedIds) runCatching { carryOverClearPair(lockedId, eqId) }
        val allPerDevicePersisted = lockedKeys.isNotEmpty() && persistedIds.containsAll(lockedKeys)
        synchronized(itpmsLock) {
            if (sessionGeneration.get() == snapshotGen) {
                for (devId in persistedIds) {
                    pendingPersistPerDevice.remove(devId); pendingPartialBlocksPerDevice.remove(devId)
                }
                for (devId in savedPartialIds) pendingPartialBlocksPerDevice.remove(devId)
                if (fallbackPersisted || allPerDevicePersisted) pendingPersistFallbackMeters = null
            }
        }
    }
    @Suppress("LongParameterList")
    private fun persistHistoryRecords(
        eqId: Long, mergedPerDevice: Map<Long, Double>, fallbackMeters: Double?,
        positionLookup: (Long, Long) -> WheelPosition, timestampMs: Long,
        persistedDeviceIds: MutableSet<Long>, onFallbackPersisted: () -> Unit
    ): List<Long> {
        val eqRepo = EquipmentRepository.getInstance(appContext)
        val inserted = mutableListOf<Long>()
        val src = WheelCircumferenceRecord.SOURCE_GNSS_AUTO
        for ((devId, meters) in mergedPerDevice) {
            val rowId = eqRepo.addCircumferenceHistory(
                eqId, timestampMs, positionLookup(eqId, devId), (meters * MILLIMETERS_PER_METER).roundToInt(), src
            )
            if (rowId > 0L) { inserted.add(rowId); persistedDeviceIds.add(devId) }
        }
        if (inserted.isEmpty() && fallbackMeters != null) {
            val rowId = eqRepo.addCircumferenceHistory(
                eqId, timestampMs, WheelPosition.UNSPECIFIED, (fallbackMeters * MILLIMETERS_PER_METER).roundToInt(), src
            )
            if (rowId > 0L) { inserted.add(rowId); onFallbackPersisted() }
        }
        return inserted
    }
    private fun persistLearnedDeviceBaselines(convergedPerDevice: Map<Long, Double>): Int {
        var persistedCount = 0
        for ((devId, circMeters) in convergedPerDevice) {
            val existingRaw = if (devId > 0L && isValidCircumferenceMeters(circMeters)) {
                runCatching { rawBaselineReader(devId) }.getOrNull()
            } else null
            val needsPersist = existingRaw != null && (!existingRaw.isFinite() || existingRaw <= 0.0)
            if (needsPersist && runCatching { baselineCircumferenceWriter(devId, circMeters) }.isSuccess) {
                persistedCount++
                synchronized(itpmsLock) {
                    nextBaselineLoadGeneration(devId); cachedBaselineCircumferences[devId] = circMeters
                    perDeviceItpmsEstimators[devId]?.baselineCircumferenceMeters = circMeters
                }
                DeviceDataRepository.notifyBaselineCircumferenceLearned(devId, circMeters)
            }
        }
        return persistedCount
    }

    @Suppress("LongParameterList")
    private fun logFinalizationDiagnostics(
        eqId: Long?, locked: Int, baselines: Int, history: Int, partials: Int, diag: List<String>
    ) {
        if ((locked + baselines + history + partials) == 0 && diag.isEmpty()) return
        runCatching {
            Log.i(
                TAG,
                "iTPMS finalize eq=${eqId ?: "unresolved"} locked=$locked baselines=$baselines " +
                    "history=$history partials=$partials est=${diag.joinToString(",")}"
            )
        }
    }
    private fun ensureBaselineLoaded(deviceId: Long): Double {
        cachedBaselineCircumferences[deviceId]?.let { return it }
        if (deviceId > 0L && pendingBaselineLoads.add(deviceId)) {
            val gen = nextBaselineLoadGeneration(deviceId)
            repositoryScope.launch {
                try { loadAndApplyBaseline(deviceId, gen, fromExplicitEvent = false) } finally {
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
    private fun ensureCarryOverLoadedLocked(deviceId: Long, equipmentId: Long) {
        if (deviceId <= 0L || equipmentId <= 0L || perDeviceItpmsEstimators[deviceId]?.isStartLocked == true) return
        if (!restoredOrPendingCarryOverPairs.add(Pair(deviceId, equipmentId))) return
        val sGen = sessionGeneration.get()
        val dGen = explicitResetGenerations[deviceId]?.get() ?: 0L
        val eGen = explicitEquipmentResetGenerations[equipmentId]?.get() ?: 0L
        repositoryScope.launch { loadAndApplyCarryOver(deviceId, equipmentId, sGen, dGen, eGen) }
    }
    private suspend fun loadAndApplyCarryOver(
        deviceId: Long, equipmentId: Long, sessGen: Long, devResetGen: Long, eqResetGen: Long
    ) {
        val pair = Pair(deviceId, equipmentId)
        val loaded = runCatching {
            withContext(itpmsIoDispatcher) { carryOverLoader(deviceId, equipmentId, wallClockMsProvider()) }
        }.onFailure { err ->
            synchronized(itpmsLock) {
                if (sessionGeneration.get() == sessGen) restoredOrPendingCarryOverPairs.remove(pair)
            }
            if (err is CancellationException) throw err
        }.getOrNull() ?: return
        val pendingAlert = synchronized(itpmsLock) {
            if (!isCarryOverGenerationValid(deviceId, equipmentId, sessGen, devResetGen, eqResetGen)) {
                restoredOrPendingCarryOverPairs.remove(pair); null
            } else if (loaded.isEmpty()) null else {
                val est = getOrCreateItpmsEstimator(deviceId); val wasUnlocked = !est.isStartLocked
                val alert = est.restorePartialCalibrationBlocks(loaded)?.let(::mapSingleWheelAlert)
                if (wasUnlocked && est.calibrationBlockCount > 0) {
                    restoredCarryOverEquipmentPerDevice[deviceId] = equipmentId
                }
                alert
            }
        }
        if (pendingAlert != null) emitTpmsAlert(pendingAlert)
    }
    private fun isCarryOverGenerationValid(
        deviceId: Long, equipmentId: Long, sessGen: Long, devResetGen: Long, eqResetGen: Long
    ): Boolean = sessionGeneration.get() == sessGen &&
        (explicitResetGenerations[deviceId]?.get() ?: 0L) == devResetGen &&
        (explicitEquipmentResetGenerations[equipmentId]?.get() ?: 0L) == eqResetGen &&
        activeEquipmentIdProvider() == equipmentId
    private fun nextBaselineLoadGeneration(deviceId: Long): Long =
        baselineLoadGenerations.computeIfAbsent(deviceId) { AtomicLong(0L) }.incrementAndGet()
    private fun nextExplicitResetGeneration(deviceId: Long): Long =
        explicitResetGenerations.computeIfAbsent(deviceId) { AtomicLong(0L) }.incrementAndGet()
    private fun nextExplicitEquipmentResetGeneration(equipmentId: Long): Long =
        explicitEquipmentResetGenerations.computeIfAbsent(equipmentId) { AtomicLong(0L) }.incrementAndGet()
    private suspend fun loadAndApplyBaseline(deviceId: Long, generation: Long, fromExplicitEvent: Boolean) {
        if (deviceId <= 0L) return
        val raw = runCatching {
            withContext(itpmsIoDispatcher) { baselineCircumferenceLoader(deviceId) }
        }.onFailure { err ->
            if (err is CancellationException) throw err
            if (DEBUG) runCatching { Log.w(TAG, "Failed to load iTPMS baseline for $deviceId: ${err.message}") }
        }.getOrNull()
        val resetTriggered = if (raw != null) {
            synchronized(itpmsLock) {
                if (baselineLoadGenerations[deviceId]?.get() == generation) {
                    applyResolvedBaseline(deviceId, raw, fromExplicitEvent)
                } else false
            }
        } else false
        if (resetTriggered) {
            runCatchingCancellable { withContext(itpmsIoDispatcher) { carryOverClearDevice(deviceId) } }
        }
    }
    private fun applyResolvedBaseline(deviceId: Long, rawBaselineMeters: Double, fromExplicitEvent: Boolean): Boolean {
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
            nextExplicitResetGeneration(deviceId)
            pendingPersistPerDevice.remove(deviceId); pendingPartialBlocksPerDevice.remove(deviceId)
            clearCarryOverTrackingForDeviceLocked(deviceId)
            dualWheelTpmsEstimator.resetSession(); dualWheelTpmsEstimator.isCalibrated = false
            clearDualBearingFallbackLocked(); clearActiveDualWheelPairLocked()
        }
        return resetTriggered
    }
    private fun loadPersistedBaselineMeters(deviceId: Long): Double = rawBaselineReader(deviceId).let { raw ->
        if (!raw.isFinite()) 0.0 else if (raw != 0.0) raw else tryBackfillLegacyGnssBaseline(deviceId)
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
        private const val PERCENT_SCALE = 100.0
        private const val MAX_DUAL_BEARING_DT_SEC = 5.0
        private const val MAX_DUAL_BEARING_AGE_MS = 5_000L
        internal const val MAX_DUAL_SUPPRESSION_AGE_MS = 10_000L
        private const val DUAL_DIST_EPSILON_M = 1e-6
        private const val MAX_FALLBACK_ACC_M = 12.0
        private const val FULL_CIRCLE_DEG = 360.0; private const val HALF_CIRCLE_DEG = 180.0
        private const val HALF_CIRCLE_OFFSET_DEG = 540.0
        internal const val MIN_VALID_CIRCUMFERENCE_METERS = 0.5
        internal const val MAX_VALID_CIRCUMFERENCE_METERS = 4.0
        internal fun isValidCircumferenceMeters(meters: Double): Boolean =
            meters.isFinite() && meters in MIN_VALID_CIRCUMFERENCE_METERS..MAX_VALID_CIRCUMFERENCE_METERS
        internal fun notifyBaselineCircumferenceLearned(deviceId: Long, circumferenceMeters: Double) =
            DeviceDataRepository.notifyBaselineCircumferenceLearned(deviceId, circumferenceMeters)

        init {
            PersistencePortBootstrap.registerItpmsPorts()
        }
    }
}
