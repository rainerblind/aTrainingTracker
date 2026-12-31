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

import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.filters.FilterType
import com.atrainingtracker.banalservice.filters.FilteredSensorData
import com.atrainingtracker.banalservice.sensor.HrHealthTier
import com.atrainingtracker.banalservice.sensor.HrModality
import com.atrainingtracker.banalservice.sensor.PrimaryHrSensorArbitrator
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.geo.PathPoint
import com.atrainingtracker.trainingtracker.routes.GeoUtils
import com.google.android.gms.maps.model.LatLng
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.Objects
import kotlin.math.abs

private const val MAX_TRACK_OVERLAP_WINDOW = 64
private const val TRACK_COORD_EPSILON_DEG = 1e-7
private const val MIN_ALTITUDE_DELTA_M = 0.001
private const val MAX_ALTITUDE_DELTA_M = 500.0

private val WORKOUT_SAMPLE_TIME_FORMATTERS: List<DateTimeFormatter> = listOf(
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US),
    DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss", Locale.US),
    DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US),
    DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmmss", Locale.US)
)

/** Represents a single lap event holding the data needed for the summary dialog. */
data class LapEvent(val lapNumber: Int, val lapTime: String?, val lapDistance: String?, val lapSpeed: String?)

/** Represents the real-time telemetry state of a device for StateFlow diffing. */
data class DeviceTelemetry(
    val deviceId: Long,
    val mainValue: com.atrainingtracker.banalservice.devices.SimpleSensorData?,
    val allValues: List<com.atrainingtracker.banalservice.devices.SimpleSensorData>,
    val batteryPercentage: Int = -1,
    val hrHealthTier: HrHealthTier? = null,
    val hrModality: HrModality? = null
)

/**
 * Registration record for a live sparkline buffer in the singleton repository (REQ-TRK-059.6, ATT-6710).
 */
data class SparklineRegistration(
    val sensorFieldId: Long,
    val horizonSeconds: Int,
    val sensorType: SensorType,
    val filterType: FilterType,
    val filterConstant: Double,
    val sourceDeviceName: String?,
    val configHash: Int,
    val buffer: LiveSparklineBuffer,
    val sourceDeviceId: Long = -1L,
    val deviceIdHash: Int = if (sourceDeviceId > 0L) {
        Objects.hash(sensorType, filterType, filterConstant, sourceDeviceId)
    } else 0
) {
    /** Verifies exact structural equality for re-registration matching (`REQ-STB-045.3`). */
    fun matchesRegistration(
        sensorType: SensorType, filterType: FilterType, filterConstant: Double,
        sourceDeviceName: String?, sourceDeviceId: Long
    ): Boolean {
        val core = this.sensorType == sensorType && this.filterType == filterType &&
            filterConstantEquals(this.filterConstant, filterConstant)
        val source = if (sourceDeviceId > 0L) this.sourceDeviceId == sourceDeviceId
        else this.sourceDeviceId <= 0L && this.sourceDeviceName == sourceDeviceName
        return core && source
    }

    /** Verifies exact structural equality against incoming filtered sensor data (`REQ-STB-045.3`). */
    fun matchesSensorData(sensorData: FilteredSensorData<*>): Boolean {
        val core = this.sensorType == sensorData.sensorType && this.filterType == sensorData.filterType &&
            filterConstantEquals(this.filterConstant, sensorData.filterConstant)
        val source = if (sensorData.deviceId > 0L && this.sourceDeviceId > 0L) {
            this.sourceDeviceId == sensorData.deviceId
        } else {
            this.sourceDeviceName == sensorData.deviceName
        }
        return core && source
    }
}

private fun filterConstantEquals(a: Double, b: Double): Boolean =
    a == b || (a.isNaN() && b.isNaN())

private fun latLngClose(a: LatLng, b: LatLng): Boolean =
    abs(a.latitude - b.latitude) < TRACK_COORD_EPSILON_DEG &&
        abs(a.longitude - b.longitude) < TRACK_COORD_EPSILON_DEG

private fun findSuffixPrefixOverlap(historical: List<LatLng>, live: List<LatLng>): Int {
    val maxOverlap = minOf(historical.size, live.size, MAX_TRACK_OVERLAP_WINDOW)
    for (k in maxOverlap downTo 1) {
        val startIdx = historical.size - k
        if ((0 until k).all { i -> latLngClose(historical[startIdx + i], live[i]) }) return k
    }
    return 0
}

/**
 * Merges asynchronously rehydrated [historical] track coordinates with concurrently collected [live]
 * coordinates, rejecting Null-Island/non-finite points and deduplicating suffix-prefix overlap (`REQ-STB-045.1`).
 */
internal fun mergeRehydratedTrack(historical: List<LatLng>, live: List<LatLng>): List<LatLng> {
    val cleanHistorical = historical.filter { GeoUtils.isValidGpsCoordinate(it.latitude, it.longitude) }
    val cleanLive = live.filter { GeoUtils.isValidGpsCoordinate(it.latitude, it.longitude) }
    return when {
        cleanHistorical.isEmpty() -> cleanLive
        cleanLive.isEmpty() -> cleanHistorical
        else -> {
            val overlap = findSuffixPrefixOverlap(cleanHistorical, cleanLive)
            val lastHistorical = cleanHistorical.last()
            val tail = cleanLive.drop(overlap).dropWhile { latLngClose(it, lastHistorical) }
            if (tail.isEmpty()) cleanHistorical else cleanHistorical + tail
        }
    }
}

/** Applies Case A shift or Case B linear drift over `[t0Ms, t1Ms]` (`REQ-TRK-047.2`, `REQ-STB-045.3`). */
internal fun applyRetroactiveAltitudeDrift(
    points: List<PathPoint>, timestampsByDistance: Map<Double, Long>, deltaOffset: Double, t0Ms: Long, t1Ms: Long
): List<PathPoint> {
    val validDelta = deltaOffset.isFinite() && abs(deltaOffset) in MIN_ALTITUDE_DELTA_M..MAX_ALTITUDE_DELTA_M
    if (!validDelta || points.isEmpty()) return points
    val isCaseA = t0Ms <= 0L || t1Ms <= t0Ms
    val hasWallTimestamps = !isCaseA && points.any { (timestampsByDistance[it.distance] ?: 0L) > 0L }
    val duration = (t1Ms - t0Ms).toDouble()
    val count = points.size
    return points.mapIndexed { index, point ->
        val fraction = resolveAltitudeDriftFraction(
            isCaseA, hasWallTimestamps, timestampsByDistance[point.distance] ?: 0L, t0Ms, t1Ms, duration, index, count
        )
        point.copy(altitude = point.altitude?.let { if (it.isFinite()) it + deltaOffset * fraction else it })
    }
}

@Suppress("LongParameterList")
private fun resolveAltitudeDriftFraction(
    isCaseA: Boolean, hasWallTimestamps: Boolean, ts: Long,
    t0Ms: Long, t1Ms: Long, duration: Double, index: Int, count: Int
): Double = when {
    isCaseA -> 1.0
    hasWallTimestamps && (ts <= 0L || ts <= t0Ms) -> 0.0
    hasWallTimestamps && ts >= t1Ms -> 1.0
    hasWallTimestamps -> (ts - t0Ms).toDouble() / duration
    count > 1 -> index.toDouble() / (count - 1)
    else -> 1.0
}

/** Parses SQLite UTC sample timestamps to epoch milliseconds, returning `0L` if absent or invalid. */
internal fun parseWorkoutSampleTimeMs(timeStr: String?): Long {
    val trimmed = timeStr?.trim().orEmpty()
    if (trimmed.isEmpty()) return 0L
    return WORKOUT_SAMPLE_TIME_FORMATTERS.firstNotNullOfOrNull { formatter ->
        runCatching {
            LocalDateTime.parse(trimmed, formatter).toInstant(ZoneOffset.UTC).toEpochMilli()
        }.getOrNull()
    } ?: 0L
}

/** Maps active binder devices into immutable [DeviceTelemetry] snapshots for StateFlow diffing. */
internal fun extractActiveDevicesTelemetry(binder: BANALService.BANALServiceComm): List<DeviceTelemetry> =
    binder.activeDevicesIncludingSpeedAndLocationDevices?.map { device ->
        val (hrHealthTier, hrModality) = PrimaryHrSensorArbitrator.resolveDeviceHrTelemetryMetadata(device)
        DeviceTelemetry(
            deviceId = device.deviceId,
            mainValue = device.mainSensorData,
            allValues = device.allSensorData ?: emptyList(),
            batteryPercentage = device.batteryPercentage,
            hrHealthTier = hrHealthTier,
            hrModality = hrModality
        )
    } ?: emptyList()

/** Extracts sensor-type-to-source-device-ID mapping from [binder] for [activeSensors]. */
internal fun extractSensorSourceMapping(
    binder: BANALService.BANALServiceComm,
    activeSensors: Set<SensorType>
): Map<SensorType, Long> = buildMap(activeSensors.size) {
    activeSensors.forEach { type -> put(type, binder.getSourceDeviceId(type)) }
}

/** Extracts a valid finite non-Null-Island [LatLng] from [binder], or `null` if unavailable. */
internal fun extractValidLocation(binder: BANALService.BANALServiceComm): LatLng? {
    val lat = binder.getBestSensorData(SensorType.LATITUDE)?.value as? Double
    val lon = binder.getBestSensorData(SensorType.LONGITUDE)?.value as? Double
    return if (lat != null && lon != null && GeoUtils.isValidGpsCoordinate(lat, lon)) LatLng(lat, lon) else null
}
