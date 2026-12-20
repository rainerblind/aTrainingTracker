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

package com.atrainingtracker.banalservice.tpms

import android.content.Context
import android.location.Location
import androidx.core.location.LocationCompat
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.devices.ClockDevice
import com.atrainingtracker.banalservice.devices.ClockTickSnapshot
import com.atrainingtracker.banalservice.devices.DeviceManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.MyDevice
import com.atrainingtracker.banalservice.odometry.PhoneCarriageMode
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.FootPodCalibrationSessionCoordinator
import com.google.android.gms.maps.model.LatLng
import kotlin.math.abs

/**
 * Service-level event-driven bridge delivering deduplicated pre-EKF raw GNSS fixes (with causal
 * bracketed wheel interpolation) and 1-Hz GPS-free dual-wheel clock ticks to [BANALServiceRepository]
 * independent of `MainActivity` binding (`REQ-SEN-040.2`, `.3`). Acyclic leaf-only [stateLock].
 */
@Suppress("TooGenericExceptionCaught")
object ItpmsLocationBridge {
    private data class PendingGnssFix(
        val context: Context?, val location: LatLng, val accuracyMeters: Double, val bearingDeg: Double,
        val speedMps: Double?, val altitudeMeters: Double?, val yawRateRadPerSec: Double?,
        val timestampMonoMs: Long, val expectedWheelSensorIds: List<Long>
    )

    private val stateLock = Any()
    private val synchronizer = WheelDistanceSynchronizer()
    private val pendingGnssQueue = ArrayDeque<PendingGnssFix>()
    private var lastRawGnssFixTsMonoMs: Long = Long.MIN_VALUE
    private var lastRawBearingDeg: Double? = null
    private var lastRawAccuracyMeters: Double? = null
    private var lastRawBearingTsMonoMs: Long? = null
    @Volatile internal var monotonicClockMsProvider: () -> Long = ClockDevice::getMonotonicTimeMs
    @JvmStatic fun isItpmsWheelDevice(device: MyDevice?): Boolean = when (device?.deviceType) {
        DeviceType.BIKE_SPEED, DeviceType.BIKE_SPEED_AND_CADENCE -> true
        DeviceType.BIKE_POWER -> device.getSensor(SensorType.DISTANCE_m)?.value is Number
        else -> false
    }
    @JvmStatic fun createWheelMeasurementListener(): MySensorManager.WheelMeasurementListener =
        object : MySensorManager.WheelMeasurementListener {
            override fun onWheelMeasurement(speedMps: Double, variance: Double, timestampMs: Long) = Unit
            override fun onWheelDistance(accumulatedDistanceMeters: Double, timestampMs: Long) = Unit
            override fun onWheelRevolutions(
                deltaRevolutions: Double, totalRevolutions: Double, timestampMs: Long
            ) = Unit
            override fun onWheelDistance(sensorId: Long, accumulatedDistanceMeters: Double, timestampMs: Long) =
                onWheelDistanceSample(sensorId, accumulatedDistanceMeters)
            override fun onWheelDistance(
                sensorId: Long, accumulatedDistanceMeters: Double, timestampMs: Long, eventTimestampMonoMs: Long
            ) = onWheelDistanceSample(sensorId, accumulatedDistanceMeters, eventTimestampMonoMs)
            override fun onWheelSensorRemoved(sensorId: Long) = onWheelSensorDisconnected(sensorId)
        }
    @JvmStatic @JvmOverloads
    fun onWheelDistanceSample(
        sensorId: Long,
        accumulatedDistanceMeters: Double,
        eventTimestampMonoMs: Long = NO_EVENT_TIMESTAMP
    ) {
        val nowMonoMs = safeCall { monotonicClockMsProvider() } ?: return
        val effectiveMonoMs = resolveWheelSampleTimestampMs(nowMonoMs, eventTimestampMonoMs)
        if (synchronizer.recordWheelDistance(sensorId, accumulatedDistanceMeters, effectiveMonoMs)) {
            synchronized(stateLock) { pendingGnssQueue.clear() }
            safeCall { BANALServiceRepository.getExistingInstanceOrNull()?.onWheelSensorDisconnected(sensorId) }
            return
        }
        val ready = synchronized(stateLock) { drainReadyFixesLocked(nowMonoMs) }
        ready.forEach(::dispatchPendingGnssFix)
    }
    @JvmStatic fun onWheelSensorDisconnected(sensorId: Long) {
        synchronizer.removeSensor(sensorId)
        safeCall { BANALServiceRepository.getExistingInstanceOrNull()?.onWheelSensorDisconnected(sensorId) }
        val nowMonoMs = safeCall { monotonicClockMsProvider() } ?: Long.MIN_VALUE
        val ready = synchronized(stateLock) {
            pruneDisconnectedSensorLocked(sensorId)
            drainReadyFixesLocked(nowMonoMs)
        }
        ready.forEach(::dispatchPendingGnssFix)
    }
    @JvmStatic fun onRawGnssLocation(context: Context?, location: Location?) {
        if (location != null) {
            dispatchFootPodRawGnssSample(context, location)
        }
        val activeWheelDevices = if (location != null) resolveActiveTrackingWheelDevices() else null
        val incoming = if (location != null && activeWheelDevices != null) {
            buildPendingFix(context, location, activeWheelDevices)
        } else null
        if (incoming == null) return
        val nowMonoMs = safeCall { monotonicClockMsProvider() } ?: incoming.timestampMonoMs
        val toDispatch = synchronized(stateLock) {
            if (incoming.timestampMonoMs <= lastRawGnssFixTsMonoMs) return
            lastRawGnssFixTsMonoMs = incoming.timestampMonoMs
            lastRawBearingDeg = incoming.bearingDeg
            lastRawAccuracyMeters = incoming.accuracyMeters
            lastRawBearingTsMonoMs = incoming.timestampMonoMs
            val drained = ArrayList<PendingGnssFix>()
            pendingGnssQueue.addLast(incoming)
            while (pendingGnssQueue.size > MAX_PENDING_GNSS_FIXES) {
                drained.add(pendingGnssQueue.removeFirst())
            }
            drained.addAll(drainReadyFixesLocked(nowMonoMs))
            drained
        }
        toDispatch.forEach(::dispatchPendingGnssFix)
    }

    @JvmStatic fun onClockTick(service: BANALService?, snapshot: ClockTickSnapshot?) {
        if (service == null || snapshot == null) return
        val mode = safeCall { TrainingApplication.getTrackingMode() } ?: TrackingMode.READY
        if (mode != TrackingMode.TRACKING) {
            if (mode == TrackingMode.READY) resetSessionState()
            else synchronized(stateLock) { pendingGnssQueue.clear() }
            safeCall { BANALServiceRepository.getExistingInstanceOrNull()?.onItpmsNonTrackingTick(mode) }
            safeCall { FootPodCalibrationSessionCoordinator.getExistingInstanceOrNull()?.onNonTrackingMode(mode) }
        } else {
            dispatchTrackingClockTick(service, snapshot)
        }
    }

    private fun dispatchTrackingClockTick(service: BANALService, snapshot: ClockTickSnapshot) {
        val wheelDevices = resolveActiveWheelDevices(BANALService.getDeviceManager())
        if (wheelDevices.isEmpty()) {
            synchronized(stateLock) { pendingGnssQueue.clear() }
            safeCall { BANALServiceRepository.getExistingInstanceOrNull()?.onItpmsNoActiveWheelDevices() }
        } else {
            val nowMonoMs = safeCall { monotonicClockMsProvider() } ?: snapshot.tickElapsedRealtimeMs
            val tickState = synchronized(stateLock) {
                val ready = drainReadyFixesLocked(nowMonoMs)
                ClockTickState(ready, lastRawBearingDeg, lastRawAccuracyMeters, lastRawBearingTsMonoMs)
            }
            tickState.readyFixes.forEach(::dispatchPendingGnssFix)
            val spd = wheelDevices.firstNotNullOfOrNull {
                (it.getSensor(SensorType.SPEED_mps)?.value as? Number)?.toDouble()?.takeIf { s -> s.isFinite() }
            }
            safeCall { BANALServiceRepository.getInstance(service) }?.let { repo ->
                safeCall {
                    repo.onDualWheelClockTick(
                        wheelDevices, spd, readActiveDoubleSensor(SensorType.WORLD_YAW_RATE_radps),
                        tickState.bearingDeg, tickState.accuracyM, tickState.bearingTsMs, snapshot.tickElapsedRealtimeMs
                    )
                }
            }
        }
    }
    private data class ClockTickState(
        val readyFixes: List<PendingGnssFix>, val bearingDeg: Double?, val accuracyM: Double?, val bearingTsMs: Long?
    )
    private fun resolveWheelSampleTimestampMs(nowMonoMs: Long, eventTimestampMonoMs: Long): Long =
        if (eventTimestampMonoMs in 0L..nowMonoMs && (nowMonoMs - eventTimestampMonoMs) <= MAX_WHEEL_EVENT_LAG_MS) {
            eventTimestampMonoMs
        } else {
            nowMonoMs
        }
    private fun isFixBracketed(fix: PendingGnssFix): Boolean =
        fix.expectedWheelSensorIds.isNotEmpty() &&
            fix.expectedWheelSensorIds.all { synchronizer.hasSampleAtOrAfter(it, fix.timestampMonoMs) }
    private fun drainReadyFixesLocked(nowMonoMs: Long): List<PendingGnssFix> {
        if (pendingGnssQueue.isEmpty()) return emptyList()
        val ready = ArrayList<PendingGnssFix>()
        while (pendingGnssQueue.isNotEmpty()) {
            val head = pendingGnssQueue.first()
            val expired = nowMonoMs != Long.MIN_VALUE && (nowMonoMs - head.timestampMonoMs) >= PENDING_FLUSH_AGE_MS
            if (isFixBracketed(head) || expired) {
                ready.add(pendingGnssQueue.removeFirst())
            } else {
                break
            }
        }
        return ready
    }
    private fun pruneDisconnectedSensorLocked(sensorId: Long) {
        if (pendingGnssQueue.isEmpty()) return
        val remaining = ArrayList<PendingGnssFix>(pendingGnssQueue.size)
        for (fix in pendingGnssQueue) {
            val filtered = fix.expectedWheelSensorIds.filter { it != sensorId }
            if (filtered.isNotEmpty()) {
                val updated = if (filtered.size == fix.expectedWheelSensorIds.size) {
                    fix
                } else {
                    fix.copy(expectedWheelSensorIds = filtered)
                }
                remaining.add(updated)
            }
        }
        pendingGnssQueue.clear()
        pendingGnssQueue.addAll(remaining)
    }
    @JvmStatic fun resetSessionState() {
        synchronizer.reset()
        synchronized(stateLock) {
            pendingGnssQueue.clear(); lastRawGnssFixTsMonoMs = Long.MIN_VALUE
            lastRawBearingDeg = null; lastRawAccuracyMeters = null; lastRawBearingTsMonoMs = null
        }
    }
    internal fun resetForTesting() { resetSessionState(); monotonicClockMsProvider = ClockDevice::getMonotonicTimeMs }
    private fun buildPendingFix(context: Context?, loc: Location, wheels: List<MyDevice>): PendingGnssFix? {
        val lat = safeCall { loc.latitude }?.takeIf { it.isFinite() }
        val lon = safeCall { loc.longitude }?.takeIf { it.isFinite() }
        val acc = readNonNegFloat(loc, Location::hasAccuracy, Location::getAccuracy)
        val bearing = readFiniteFloat(loc, Location::hasBearing, Location::getBearing)
        val latLng = if (lat != null && lon != null) LatLng(lat, lon) else null
        return if (latLng == null || acc == null || bearing == null) null else PendingGnssFix(
            context, latLng, acc, bearing, readNonNegFloat(loc, Location::hasSpeed, Location::getSpeed),
            extractRawAltitudeMeters(loc), readActiveDoubleSensor(SensorType.WORLD_YAW_RATE_radps),
            resolveMonotonicTimestampMs(loc), wheels.map { MySensorManager.resolveWheelDeviceId(it) }
        )
    }
    private fun readFiniteFloat(loc: Location, has: (Location) -> Boolean, get: (Location) -> Float): Double? =
        safeCall { if (has(loc)) get(loc).toDouble().takeIf { it.isFinite() } else null }
    private fun readNonNegFloat(loc: Location, has: (Location) -> Boolean, get: (Location) -> Float): Double? =
        readFiniteFloat(loc, has, get)?.takeIf { it >= 0.0 }
    private fun dispatchPendingGnssFix(pending: PendingGnssFix) {
        val wheels = resolveActiveTrackingWheelDevices() ?: return
        val interp = LinkedHashMap<Long, Double>(wheels.size)
        wheels.forEach { d ->
            synchronizer.interpolateAt(MySensorManager.resolveWheelDeviceId(d), pending.timestampMonoMs)
                ?.let { interp[d.deviceId] = it }
        }
        val ctx = if (interp.isNotEmpty()) pending.context ?: BANALService.getServiceContext() else null
        val repo = ctx?.let { safeCall { BANALServiceRepository.getInstance(it) } }
        if (repo != null) safeCall {
            repo.onRawGnssItpmsSample(
                wheels, interp, pending.location, pending.accuracyMeters, pending.bearingDeg,
                pending.speedMps, pending.altitudeMeters, pending.yawRateRadPerSec, pending.timestampMonoMs
            )
        }
    }
    private fun resolveActiveTrackingWheelDevices(): List<MyDevice>? {
        val dm = BANALService.getDeviceManager()
        val ok = dm != null && safeCall { TrainingApplication.getTrackingMode() } == TrackingMode.TRACKING &&
            safeCall { BANALService.isStaticIndoorMode() } != true
        return if (ok) resolveActiveWheelDevices(dm).takeIf { it.isNotEmpty() } else null
    }
    private fun resolveActiveWheelDevices(dm: DeviceManager?): List<MyDevice> =
        safeCall { dm?.activeDevicesIncludingSpeedAndLocationDevices }?.filter { isItpmsWheelDevice(it) }.orEmpty()

    private fun dispatchFootPodRawGnssSample(context: Context?, loc: Location) {
        val dm = BANALService.getDeviceManager()
        val ok = dm != null &&
            safeCall { TrainingApplication.getTrackingMode() } == TrackingMode.TRACKING &&
            safeCall { BANALService.isStaticIndoorMode() } != true
        val runSpeedDevices = if (ok) {
            safeCall { dm.activeDevicesIncludingSpeedAndLocationDevices }
                ?.filter { it.deviceType == DeviceType.RUN_SPEED }.orEmpty()
        } else {
            emptyList()
        }
        val lat = if (runSpeedDevices.isNotEmpty()) safeCall { loc.latitude }?.takeIf { it.isFinite() } else null
        val lon = if (lat != null) safeCall { loc.longitude }?.takeIf { it.isFinite() } else null
        val coords = if (lat != null && lon != null) Pair(lat, lon) else null
        val acc = if (coords != null) readNonNegFloat(loc, Location::hasAccuracy, Location::getAccuracy) else null
        val ctx = if (acc != null) context ?: BANALService.getServiceContext() else null
        if (coords != null && acc != null && ctx != null) {
            safeCall {
                FootPodCalibrationSessionCoordinator.getInstance(ctx).onRawGnssSample(
                    runSpeedDevices = runSpeedDevices,
                    latitude = coords.first,
                    longitude = coords.second,
                    accuracyMeters = acc,
                    speedMps = readNonNegFloat(loc, Location::hasSpeed, Location::getSpeed),
                    altitudeMeters = extractRawAltitudeMeters(loc),
                    yawRateRadPerSec = readActiveDoubleSensor(SensorType.WORLD_YAW_RATE_radps),
                    bearingDeg = readFiniteFloat(loc, Location::hasBearing, Location::getBearing),
                    timestampMonoMs = resolveMonotonicTimestampMs(loc),
                    carriageMode = readActiveCarriageMode()
                )
            }
        }
    }
    private fun resolveMonotonicTimestampMs(loc: Location): Long {
        val now = safeCall { monotonicClockMsProvider() } ?: 0L
        val ns = safeCall { loc.elapsedRealtimeNanos } ?: 0L
        return if (ns > 0L && abs(ns / NANOS_PER_MS - now) <= MAX_LOCATION_CLOCK_SKEW_MS) ns / NANOS_PER_MS else now
    }
    private fun extractRawAltitudeMeters(loc: Location): Double? = when {
        safeCall { LocationCompat.hasMslAltitude(loc) } == true ->
            safeCall { LocationCompat.getMslAltitudeMeters(loc) }?.takeIf { it.isFinite() }
        safeCall { loc.hasAltitude() } == true -> safeCall { loc.altitude }?.takeIf { it.isFinite() }
        else -> null
    }
    private fun readActiveDoubleSensor(type: SensorType): Double? =
        safeCall { (BANALService.getActiveSensorData(type)?.value as? Number)?.toDouble()?.takeIf { it.isFinite() } }
    private fun readActiveCarriageMode(): PhoneCarriageMode {
        val code = safeCall {
            (BANALService.getActiveSensorData(SensorType.ACTIVITY_AND_CARRIAGE_MODE)?.value as? Number)?.toInt()
        }
        return PhoneCarriageMode.fromCode(code)
    }
    private inline fun <T> safeCall(block: () -> T): T? = try { block() } catch (_: Throwable) { null }
    private const val NANOS_PER_MS = 1_000_000L
    private const val MAX_LOCATION_CLOCK_SKEW_MS = 60_000L
    private const val MAX_WHEEL_EVENT_LAG_MS = 10_000L
    private const val NO_EVENT_TIMESTAMP = -1L
    private const val MAX_PENDING_GNSS_FIXES = 6
    private const val PENDING_FLUSH_AGE_MS = 4_500L
}
