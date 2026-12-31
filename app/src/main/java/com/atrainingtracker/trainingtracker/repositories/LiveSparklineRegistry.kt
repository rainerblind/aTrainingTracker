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

import com.atrainingtracker.banalservice.filters.FilterType
import com.atrainingtracker.banalservice.filters.FilteredSensorData
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.WorkoutTelemetrySample
import java.util.Objects
import java.util.concurrent.ConcurrentHashMap

/**
 * Focused collaborator owning live cockpit [LiveSparklineBuffer] registrations, 1-Hz sample fan-out,
 * and historical sample backfill extracted from [BANALServiceRepository] (`REQ-TRK-059.6`, `REQ-ARC-011.3`).
 */
internal class LiveSparklineRegistry {

    private val sparklineBuffers = ConcurrentHashMap<Long, SparklineRegistration>()

    @Suppress("LongParameterList")
    fun registerBuffer(
        sensorFieldId: Long,
        horizonSeconds: Int,
        sensorType: SensorType,
        filterType: FilterType,
        filterConstant: Double,
        sourceDeviceName: String?,
        sourceDeviceId: Long = -1L,
        cachedSamplesProvider: () -> List<WorkoutTelemetrySample>? = { null }
    ): LiveSparklineBuffer {
        val configHash = Objects.hash(sensorType, filterType, filterConstant, sourceDeviceName)
        val deviceIdHash = if (sourceDeviceId > 0L) {
            Objects.hash(sensorType, filterType, filterConstant, sourceDeviceId)
        } else {
            0
        }
        val matchingExisting = sparklineBuffers[sensorFieldId]?.takeIf {
            it.matchesRegistration(sensorType, filterType, filterConstant, sourceDeviceName, sourceDeviceId)
        }
        if (matchingExisting != null && matchingExisting.horizonSeconds == horizonSeconds) {
            return matchingExisting.buffer
        }
        val buffer = LiveSparklineBuffer(horizonSeconds)
        if (matchingExisting != null) {
            buffer.transferFrom(matchingExisting.buffer)
        } else {
            cachedSamplesProvider()?.let { cached ->
                val metricValues = cached.mapNotNull { extractSampleValue(it, sensorType) }
                if (metricValues.isNotEmpty()) {
                    buffer.backfillHistoricalSamples(metricValues)
                }
            }
        }
        sparklineBuffers[sensorFieldId] = SparklineRegistration(
            sensorFieldId = sensorFieldId,
            horizonSeconds = horizonSeconds,
            sensorType = sensorType,
            filterType = filterType,
            filterConstant = filterConstant,
            sourceDeviceName = sourceDeviceName,
            configHash = configHash,
            buffer = buffer,
            sourceDeviceId = sourceDeviceId,
            deviceIdHash = deviceIdHash
        )
        return buffer
    }

    fun removeBuffer(sensorFieldId: Long) {
        sparklineBuffers.remove(sensorFieldId)
    }

    fun getSamples(sensorFieldId: Long): List<Float> =
        sparklineBuffers[sensorFieldId]?.buffer?.getSamples() ?: emptyList()

    fun getSpanSeconds(sensorFieldId: Long): Int =
        sparklineBuffers[sensorFieldId]?.buffer?.currentSpanSeconds ?: 0

    fun getBuffer(sensorFieldId: Long): LiveSparklineBuffer? =
        sparklineBuffers[sensorFieldId]?.buffer

    fun clearAll() {
        sparklineBuffers.values.forEach { it.buffer.clear() }
    }

    /**
     * Feeds incoming filtered sensor data to active sparkline buffers (`REQ-TRK-059.6`, `REQ-UI-2800.3`).
     *
     * @return `true` if at least one registered sparkline buffer appended a sample.
     */
    fun updateFromSensorData(sensorDataList: List<FilteredSensorData<*>>): Boolean {
        if (sparklineBuffers.isEmpty() || sensorDataList.isEmpty()) return false
        var updated = false
        for (sensorData in sensorDataList) {
            val numericVal = (sensorData.value as? Number)?.toFloat()?.takeIf { it.isFinite() } ?: continue
            for (reg in sparklineBuffers.values) {
                if (reg.matchesSensorData(sensorData)) {
                    reg.buffer.addSample(numericVal)
                    updated = true
                }
            }
        }
        return updated
    }

    /** Backfills all currently registered sparkline buffers from historical [samples] (`REQ-TRK-080.4`). */
    fun backfillFromSamples(samples: List<WorkoutTelemetrySample>) {
        for (reg in sparklineBuffers.values) {
            val metricValues = samples.mapNotNull { extractSampleValue(it, reg.sensorType) }
            if (metricValues.isNotEmpty()) {
                reg.buffer.backfillHistoricalSamples(metricValues)
            }
        }
    }

    internal fun extractSampleValue(
        sample: WorkoutTelemetrySample,
        sensorType: SensorType
    ): Float? = when (sensorType) {
        SensorType.HR -> sample.heartRate?.toFloat()
        SensorType.SPEED_mps -> sample.speedMps?.toFloat()
        SensorType.POWER -> sample.powerWatts?.toFloat()
        SensorType.CADENCE -> sample.cadenceRpm?.toFloat()
        SensorType.ALTITUDE -> sample.altitude?.toFloat()
        SensorType.DISTANCE_m -> sample.distanceMeters?.toFloat()
        else -> null
    }?.takeIf { it.isFinite() }
}
