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

package com.atrainingtracker.banalservice.odometry

import android.content.Context
import android.content.Intent
import android.location.Location
import androidx.core.location.LocationCompat
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.devices.ClockDevice
import com.atrainingtracker.banalservice.devices.ClockTickSnapshot
import com.atrainingtracker.banalservice.devices.SportSpeedPriorsLoader
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrainingApplication
import kotlin.math.abs

/**
 * Package-scoped Intent codec, MSL-preferring GNSS sample forwarders, and non-blocking `1-Hz`
 * [ClockTickSnapshot] bridge connecting [VehicleDrivingDetector] with [BANALService],
 * `SpeedAndLocationDevice` (`GPS`/`GoogleFused`), and `AttFusedDevice`
 * (`REQ-FIL-059.4`, `ATT-9834`).
 */
@Suppress("TooGenericExceptionCaught")
object VehicleDrivingBridge {
    const val EXTRA_EXIT_TIMESTAMP_MS = "com.atrainingtracker.banalservice.VD_EXIT_TS_MS"
    const val EXTRA_EXIT_ACTIVE_TIME_S = "com.atrainingtracker.banalservice.VD_EXIT_ACTIVE_S"
    const val EXTRA_EXIT_TOTAL_TIME_S = "com.atrainingtracker.banalservice.VD_EXIT_TOTAL_S"
    const val EXTRA_EXIT_DISTANCE_M = "com.atrainingtracker.banalservice.VD_EXIT_DIST_M"
    const val EXTRA_CONFIRM_TIMESTAMP_MS = "com.atrainingtracker.banalservice.VD_CONFIRM_TS_MS"
    const val EXTRA_CONFIRM_ACTIVE_TIME_S = "com.atrainingtracker.banalservice.VD_CONFIRM_ACTIVE_S"
    const val EXTRA_CONFIRM_TOTAL_TIME_S = "com.atrainingtracker.banalservice.VD_CONFIRM_TOTAL_S"
    const val EXTRA_CONFIRM_DISTANCE_M = "com.atrainingtracker.banalservice.VD_CONFIRM_DIST_M"
    const val EXTRA_DETECTED_SPEED_MPS = "com.atrainingtracker.banalservice.VD_SPEED_MPS"
    const val EXTRA_TRIGGER_REASON = "com.atrainingtracker.banalservice.VD_TRIGGER_REASON"
    const val EXTRA_OBSERVED_GRADE_PCT = "com.atrainingtracker.banalservice.VD_GRADE_PCT"
    const val EXTRA_HAD_PRIOR_BIKE_HW = "com.atrainingtracker.banalservice.VD_PRIOR_BIKE_HW"

    private const val NANOS_PER_MS = 1_000_000L
    private const val MAX_LOCATION_CLOCK_SKEW_MS = 60_000L

    /** Serializes a confirmed [VehicleDrivingEvent] into a package-scoped intent. */
    @JvmStatic
    fun toIntent(event: VehicleDrivingEvent, packageName: String?): Intent {
        val intent = Intent(BANALService.VEHICLE_DRIVING_DETECTED_INTENT)
            .putExtra(EXTRA_EXIT_TIMESTAMP_MS, event.preDriveExitAnchor.timestampMs)
            .putExtra(EXTRA_EXIT_ACTIVE_TIME_S, event.preDriveExitAnchor.activeTimeS)
            .putExtra(EXTRA_EXIT_TOTAL_TIME_S, event.preDriveExitAnchor.totalTimeS)
            .putExtra(EXTRA_EXIT_DISTANCE_M, event.preDriveExitAnchor.totalDistanceM)
            .putExtra(EXTRA_CONFIRM_TIMESTAMP_MS, event.confirmedAnchor.timestampMs)
            .putExtra(EXTRA_CONFIRM_ACTIVE_TIME_S, event.confirmedAnchor.activeTimeS)
            .putExtra(EXTRA_CONFIRM_TOTAL_TIME_S, event.confirmedAnchor.totalTimeS)
            .putExtra(EXTRA_CONFIRM_DISTANCE_M, event.confirmedAnchor.totalDistanceM)
            .putExtra(EXTRA_DETECTED_SPEED_MPS, event.detectedSpeedMps)
            .putExtra(EXTRA_TRIGGER_REASON, event.triggerReason.name)
            .putExtra(EXTRA_HAD_PRIOR_BIKE_HW, event.hadPriorActiveBikeHardware)
        event.observedGradePercent?.takeIf { it.isFinite() }?.let { intent.putExtra(EXTRA_OBSERVED_GRADE_PCT, it) }
        if (!packageName.isNullOrBlank()) intent.setPackage(packageName)
        return intent
    }

    /** Deserializes a [BANALService.VEHICLE_DRIVING_DETECTED_INTENT] into a [VehicleDrivingEvent]. */
    @JvmStatic
    fun fromIntent(intent: Intent?): VehicleDrivingEvent? {
        val reason = intent?.getStringExtra(EXTRA_TRIGGER_REASON)
            ?.let { runCatching { VehicleDrivingTriggerReason.valueOf(it) }.getOrNull() }
        val speedMps = intent?.getDoubleExtra(EXTRA_DETECTED_SPEED_MPS, Double.NaN) ?: Double.NaN
        val isSpeedValid = speedMps.isFinite() && speedMps >= 0.0
        if (intent == null || reason == null || !isSpeedValid) return null
        val exitAnchor = MultisportTelemetryAnchor(
            intent.getLongExtra(EXTRA_EXIT_TIMESTAMP_MS, 0L),
            intent.getIntExtra(EXTRA_EXIT_ACTIVE_TIME_S, 0),
            intent.getIntExtra(EXTRA_EXIT_TOTAL_TIME_S, 0),
            intent.getDoubleExtra(EXTRA_EXIT_DISTANCE_M, 0.0)
        )
        val confirmedAnchor = MultisportTelemetryAnchor(
            intent.getLongExtra(EXTRA_CONFIRM_TIMESTAMP_MS, exitAnchor.timestampMs),
            intent.getIntExtra(EXTRA_CONFIRM_ACTIVE_TIME_S, exitAnchor.activeTimeS),
            intent.getIntExtra(EXTRA_CONFIRM_TOTAL_TIME_S, exitAnchor.totalTimeS),
            intent.getDoubleExtra(EXTRA_CONFIRM_DISTANCE_M, exitAnchor.totalDistanceM)
        )
        val gradePct = if (intent.hasExtra(EXTRA_OBSERVED_GRADE_PCT)) {
            intent.getDoubleExtra(EXTRA_OBSERVED_GRADE_PCT, Double.NaN).takeIf { it.isFinite() }
        } else {
            null
        }
        return VehicleDrivingEvent(
            preDriveExitAnchor = exitAnchor,
            confirmedAnchor = confirmedAnchor,
            detectedSpeedMps = speedMps,
            triggerReason = reason,
            observedGradePercent = gradePct,
            hadPriorActiveBikeHardware = intent.getBooleanExtra(EXTRA_HAD_PRIOR_BIKE_HW, false)
        )
    }

    /** Lock-free check whether motorized vehicle driving is currently active & undismissed (`REQ-FIL-083.2`). */
    @JvmStatic
    fun isVehicleDrivingActive(context: Context?): Boolean = safeCall {
        val service = context as? BANALService
        if (service != null) {
            !service.isVehicleDrivingAlertDismissed && service.vehicleDrivingDetector.isVehicleDrivingCurrentlyActive
        } else {
            BANALService.isActiveVehicleDrivingDetected()
        }
    } ?: false

    /** Loads user-configured [SportSpeedPriors] off the main thread into [detector] (`REQ-FIL-059.4`). */
    @JvmStatic
    fun refreshSportSpeedPriorsAsync(context: Context, detector: VehicleDrivingDetector) {
        SportSpeedPriorsLoader.loadAsync(context) { detector.setSportSpeedPriors(it) }
    }

    /** Forwards a raw `GPS`/`GoogleFused` [Location] from `SpeedAndLocationDevice.onNewLocation`. */
    @JvmStatic
    fun forwardLocationSample(context: Context?, location: Location?) {
        if (location == null) return
        val speedMps = safeCall {
            if (location.hasSpeed() && !location.speed.isNaN() && location.speed >= 0.0f) {
                location.speed.toDouble()
            } else {
                null
            }
        }
        val accM = safeCall {
            if (location.hasAccuracy() && !location.accuracy.isNaN()) location.accuracy.toDouble() else null
        }
        val (altM, altSource) = extractDatumTaggedAltitude(location)
        dispatchGnssSample(context, speedMps, accM, altM, altSource, resolveMonotonicTimestampMs(location))
    }

    /** Pre-EKF forwarder invoked from `AttFusedDevice`. */
    @JvmStatic
    fun forwardAttFusedGnssSample(
        context: Context?,
        location: Location,
        speedMps: Double?,
        accuracyMeters: Double,
        attFusedMonotonicMs: Long
    ) {
        val (altM, altSource) = extractDatumTaggedAltitude(location)
        val nowMono = ClockDevice.getMonotonicTimeMs()
        val monoMs = if (attFusedMonotonicMs >= 0L &&
            abs(attFusedMonotonicMs - nowMono) <= MAX_LOCATION_CLOCK_SKEW_MS
        ) {
            attFusedMonotonicMs
        } else {
            resolveMonotonicTimestampMs(location)
        }
        dispatchGnssSample(context, speedMps, accuracyMeters, altM, altSource, monoMs)
    }

    /** Non-blocking O(1) `1-Hz` evaluation invoked from [BANALService]'s [ClockTickSnapshot] listener. */
    @JvmStatic
    fun evaluateOnClockTick(service: BANALService?, snapshot: ClockTickSnapshot?): VehicleDrivingEvent? {
        if (service == null || snapshot == null) return null
        val isTracking = safeCall { TrainingApplication.isTracking() } ?: false
        val isPaused = safeCall { TrainingApplication.isPaused() || TrainingApplication.isAutoPaused() } ?: false
        val safeDist = readActiveDoubleSensor(SensorType.DISTANCE_m)?.takeIf { it >= 0.0 } ?: 0.0
        val anchor = MultisportTelemetryAnchor(
            timestampMs = snapshot.tickWallTimeMs,
            activeTimeS = snapshot.timeActiveSeconds.coerceAtLeast(0),
            totalTimeS = snapshot.timeTotalSeconds.coerceAtLeast(0),
            totalDistanceM = safeDist
        )
        val dm = BANALService.getDeviceManager()
        val hw = MultisportTransitionBridge.inspectHardwareSignals(dm)
        val attFused = safeCall { dm?.attFusedDevice }
        val attMonoMs = attFused?.timestampNormalizer?.currentMonotonicMs() ?: snapshot.tickElapsedRealtimeMs
        val fusedAlt = readActiveDoubleSensor(SensorType.ALTITUDE)
        val telemetry = VehicleDrivingTelemetry(
            carriageMode = attFused?.carriageClassifier?.currentMode ?: PhoneCarriageMode.UNKNOWN,
            sportContext = service.effectiveBSportType,
            isUserSportLocked = service.isUserSportLocked,
            hardwareSignals = hw,
            anchor = anchor,
            isTracking = isTracking,
            isPausedOrAutoPaused = isPaused,
            monotonicTimestampMs = snapshot.tickElapsedRealtimeMs,
            altitudeM = fusedAlt,
            altitudeSource = if (fusedAlt != null) AltitudeSource.FUSED_OR_BARO_MSL else AltitudeSource.NONE,
            fusedSlopePercent = readActiveDoubleSensor(SensorType.SLOPE),
            hasActiveRunFootstrike = safeCall { attFused?.carriageClassifier?.hasActiveRunFootstrike(attMonoMs) }
                ?: false,
            gyroRmsRadPerSec = attFused?.sportDiscriminator?.latestGyroRmsRadPerSec(attMonoMs),
            impactRmsMps2 = attFused?.sportDiscriminator?.latestImpactRmsMps2(attMonoMs),
            isDismissedForSession = service.isVehicleDrivingAlertDismissed
        )
        return service.vehicleDrivingDetector.onTick(telemetry)?.also { event ->
            safeCall { service.onConfirmedVehicleDriving(event) }
        }
    }

    private fun dispatchGnssSample(
        context: Context?,
        speedMps: Double?,
        accuracyMeters: Double?,
        altitudeM: Double?,
        altitudeSource: AltitudeSource,
        monotonicTimestampMs: Long
    ) {
        safeCall {
            val service = context as? BANALService
            if (service != null) {
                service.vehicleDrivingDetector.onGnssSample(
                    speedMps, accuracyMeters, altitudeM, altitudeSource, monotonicTimestampMs
                )
            } else {
                BANALService.forwardActiveVehicleGnssSample(
                    speedMps, accuracyMeters, altitudeM, altitudeSource, monotonicTimestampMs
                )
            }
        }
    }

    private fun extractDatumTaggedAltitude(location: Location): Pair<Double?, AltitudeSource> {
        val msl = if (safeCall { LocationCompat.hasMslAltitude(location) } == true) {
            safeCall { LocationCompat.getMslAltitudeMeters(location) }?.takeIf { it.isFinite() }
        } else {
            null
        }
        val wgs = if (msl == null && safeCall { location.hasAltitude() } == true) {
            safeCall { location.altitude }?.takeIf { it.isFinite() }
        } else {
            null
        }
        return when {
            msl != null -> msl to AltitudeSource.GNSS_MSL
            wgs != null -> wgs to AltitudeSource.GNSS_WGS84
            else -> null to AltitudeSource.NONE
        }
    }

    private fun resolveMonotonicTimestampMs(location: Location): Long {
        val nowMono = ClockDevice.getMonotonicTimeMs()
        val locElapsedNs = safeCall { location.elapsedRealtimeNanos } ?: 0L
        if (locElapsedNs > 0L) {
            val locMonoMs = locElapsedNs / NANOS_PER_MS
            if (abs(locMonoMs - nowMono) <= MAX_LOCATION_CLOCK_SKEW_MS) return locMonoMs
        }
        return nowMono
    }

    private fun readActiveDoubleSensor(sensorType: SensorType): Double? = safeCall {
        (BANALService.getActiveSensorData(sensorType)?.value as? Number)?.toDouble()?.takeIf { it.isFinite() }
    }

    private inline fun <T> safeCall(block: () -> T): T? = try {
        block()
    } catch (_: Throwable) {
        null
    }
}
