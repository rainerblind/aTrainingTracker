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

package com.atrainingtracker.trainingtracker.cloud.healthconnect

import android.content.Context
import androidx.health.connect.client.records.CyclingPedalingCadenceRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ElevationGainedRecord
import androidx.health.connect.client.records.ExerciseRoute
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.PowerRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.SpeedRecord
import androidx.health.connect.client.records.StepsCadenceRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Length
import androidx.health.connect.client.units.Power
import androidx.health.connect.client.units.Velocity
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesRepository
import com.atrainingtracker.trainingtracker.database.WorkoutTelemetrySample
import com.atrainingtracker.trainingtracker.repositories.ExportableWorkoutSnapshot
import kotlinx.coroutines.runBlocking
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/**
 * Transforms [WorkoutData] and per-second sample records from [WorkoutSamplesRepository]
 * into standardized Android Health Connect records (REQ-SET-101, REQ-SET-102).
 */
object HealthConnectRecordMapper {

    private const val MAX_CHUNK_SIZE = 2000
    private const val MAX_SAMPLE_SPAN_SECONDS = 86400L * 7
    private const val MIN_LAT = -90.0
    private const val MAX_LAT = 90.0
    private const val MIN_LON = -180.0
    private const val MAX_LON = 180.0
    private const val MIN_ALT_M = -500.0
    private const val MAX_ALT_M = 9000.0
    private const val MAX_HEART_RATE_BPM = 299
    private const val MAX_POWER_WATTS = 4000.0
    private const val MAX_SPEED_MPS = 150.0
    private const val MAX_CADENCE_RPM = 300.0
    private val DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    /**
     * Maps [BSportType] and indoor trainer flag to Health Connect exercise type integer constant.
     */
    fun mapSportTypeToExerciseType(sportType: BSportType?, isTrainer: Boolean): Int {
        return when (sportType) {
            BSportType.BIKE -> {
                if (isTrainer) ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY
                else ExerciseSessionRecord.EXERCISE_TYPE_BIKING
            }
            BSportType.RUN -> {
                if (isTrainer) ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL
                else ExerciseSessionRecord.EXERCISE_TYPE_RUNNING
            }
            else -> ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT
        }
    }

    /**
     * Builds the main [ExerciseSessionRecord] for Health Connect.
     */
    fun buildExerciseSessionRecord(
        workoutData: ExportableWorkoutSnapshot,
        route: ExerciseRoute? = null
    ): ExerciseSessionRecord {
        val startTime = Instant.ofEpochSecond(workoutData.startTimeS)
        val durationSec = maxOf(1L, workoutData.totalTimeSec)
        var endTime = startTime.plusSeconds(durationSec)
        val maxRouteTime = route?.route?.maxOfOrNull { it.time }
        if (maxRouteTime != null && !maxRouteTime.isBefore(endTime)) {
            endTime = maxRouteTime.plusSeconds(1)
        }
        val zoneOffset = ZoneId.systemDefault().rules.getOffset(startTime)

        val clientRecordId = "workout_${workoutData.fileBaseName ?: workoutData.id}"
        val metadata = createMetadata(clientRecordId)

        return ExerciseSessionRecord(
            startTime = startTime,
            startZoneOffset = zoneOffset,
            endTime = endTime,
            endZoneOffset = zoneOffset,
            exerciseType = mapSportTypeToExerciseType(workoutData.bSportType, workoutData.trainer),
            title = workoutData.workoutName.ifBlank { "Workout" },
            metadata = metadata,
            exerciseRoute = route
        )
    }

    /**
     * Synchronous convenience overload for [extractRecords].
     */
    fun extractRecords(
        context: Context,
        workoutData: ExportableWorkoutSnapshot
    ): Pair<ExerciseSessionRecord, List<Record>> = runBlocking {
        extractRecords(context, workoutData, hasRoutePermission = true)
    }

    private class ExtractedSampleBuffers {
        val routeLocations = mutableListOf<ExerciseRoute.Location>()
        val hrSamples = mutableListOf<HeartRateRecord.Sample>()
        val powerSamples = mutableListOf<PowerRecord.Sample>()
        val speedSamples = mutableListOf<SpeedRecord.Sample>()
        val cyclingCadenceSamples = mutableListOf<CyclingPedalingCadenceRecord.Sample>()
        val stepsCadenceSamples = mutableListOf<StepsCadenceRecord.Sample>()
    }

    /**
     * Reads per-second samples for the workout via [WorkoutSamplesRepository] and constructs
     * telemetry series records. Route points are attached to [ExerciseRoute] only when
     * [hasRoutePermission] is true.
     */
    suspend fun extractRecords(
        context: Context,
        workoutData: ExportableWorkoutSnapshot,
        hasRoutePermission: Boolean = true,
        repository: WorkoutSamplesRepository = WorkoutSamplesRepository.getInstance(context)
    ): Pair<ExerciseSessionRecord, List<Record>> {
        val startTime = Instant.ofEpochSecond(workoutData.startTimeS)
        val durationSec = maxOf(1L, workoutData.totalTimeSec)
        val zoneOffset = ZoneId.systemDefault().rules.getOffset(startTime)
        val baseId = "workout_${workoutData.fileBaseName ?: workoutData.id}"

        val buffers = collectWorkoutSeriesSamples(
            workoutData = workoutData,
            hasRoutePermission = hasRoutePermission,
            repository = repository,
            startTime = startTime,
            durationSec = durationSec
        )
        val distinctRouteLocations = buffers.routeLocations.distinctBy { it.time }.sortedBy { it.time }
        val route = if (hasRoutePermission && distinctRouteLocations.isNotEmpty()) {
            ExerciseRoute(distinctRouteLocations)
        } else {
            null
        }

        val sessionRecord = buildExerciseSessionRecord(workoutData, route)
        val seriesRecords = mutableListOf<Record>()
        appendSeriesRecords(buffers, baseId, zoneOffset, seriesRecords)
        appendScalarRecords(workoutData, baseId, startTime, sessionRecord.endTime, zoneOffset, seriesRecords)
        return Pair(sessionRecord, seriesRecords)
    }

    private suspend fun collectWorkoutSeriesSamples(
        workoutData: ExportableWorkoutSnapshot,
        hasRoutePermission: Boolean,
        repository: WorkoutSamplesRepository,
        startTime: Instant,
        durationSec: Long
    ): ExtractedSampleBuffers {
        val buffers = ExtractedSampleBuffers()
        val fileBaseName = workoutData.fileBaseName
        if (fileBaseName.isNullOrBlank()) return buffers

        val maxEndTime = startTime.plusSeconds(maxOf(durationSec, MAX_SAMPLE_SPAN_SECONDS))
        val includeRoute = hasRoutePermission && !workoutData.trainer
        for (sample in repository.getSamples(fileBaseName)) {
            val sampleTime = parseSampleTime(sample.timeString, startTime, sample.sampleIdx)
            if (sampleTime.isBefore(startTime) || sampleTime.isAfter(maxEndTime)) continue
            if (includeRoute) {
                appendRouteLocation(sample, sampleTime, buffers.routeLocations)
            }
            appendTelemetrySample(sample, sampleTime, workoutData.bSportType, buffers)
        }
        return buffers
    }

    private fun appendRouteLocation(
        sample: WorkoutTelemetrySample,
        sampleTime: Instant,
        target: MutableList<ExerciseRoute.Location>
    ) {
        val lat = sample.latitude
        val lon = sample.longitude
        val validCoords = lat != null && lon != null && !lat.isNaN() && !lon.isNaN() &&
            lat in MIN_LAT..MAX_LAT && lon in MIN_LON..MAX_LON && (lat != 0.0 || lon != 0.0)
        if (validCoords && lat != null && lon != null) {
            val alt = sample.altitude?.takeIf { !it.isNaN() && it in MIN_ALT_M..MAX_ALT_M }?.let { Length.meters(it) }
            target.add(ExerciseRoute.Location(time = sampleTime, latitude = lat, longitude = lon, altitude = alt))
        }
    }

    private fun appendTelemetrySample(
        sample: WorkoutTelemetrySample,
        sampleTime: Instant,
        sportType: BSportType,
        buffers: ExtractedSampleBuffers
    ) {
        sample.heartRate?.takeIf { it in 1..MAX_HEART_RATE_BPM }?.let {
            buffers.hrSamples.add(HeartRateRecord.Sample(time = sampleTime, beatsPerMinute = it.toLong()))
        }
        sample.powerWatts?.takeIf { !it.isNaN() && it in 0.0..MAX_POWER_WATTS }?.let {
            buffers.powerSamples.add(PowerRecord.Sample(time = sampleTime, power = Power.watts(it)))
        }
        sample.speedMps?.takeIf { !it.isNaN() && it in 0.0..MAX_SPEED_MPS }?.let {
            buffers.speedSamples.add(SpeedRecord.Sample(time = sampleTime, speed = Velocity.metersPerSecond(it)))
        }
        sample.cadenceRpm?.takeIf { !it.isNaN() && it in 0.0..MAX_CADENCE_RPM }?.let { cad ->
            if (sportType == BSportType.BIKE) {
                buffers.cyclingCadenceSamples.add(
                    CyclingPedalingCadenceRecord.Sample(time = sampleTime, revolutionsPerMinute = cad)
                )
            } else if (sportType == BSportType.RUN) {
                buffers.stepsCadenceSamples.add(StepsCadenceRecord.Sample(time = sampleTime, rate = cad))
            }
        }
    }

    private fun appendSeriesRecords(
        buffers: ExtractedSampleBuffers,
        baseId: String,
        zoneOffset: java.time.ZoneOffset,
        seriesRecords: MutableList<Record>
    ) {
        addChunkedSeries(
            buffers.hrSamples.distinctBy { it.time }.sortedBy { it.time },
            MAX_CHUNK_SIZE,
            seriesRecords
        ) { chunk, start, end, suffix ->
            HeartRateRecord(start, zoneOffset, end, zoneOffset, chunk, createMetadata("${baseId}_hr$suffix"))
        }
        addChunkedSeries(
            buffers.powerSamples.distinctBy { it.time }.sortedBy { it.time },
            MAX_CHUNK_SIZE,
            seriesRecords
        ) { chunk, start, end, suffix ->
            PowerRecord(start, zoneOffset, end, zoneOffset, chunk, createMetadata("${baseId}_power$suffix"))
        }
        addChunkedSeries(
            buffers.speedSamples.distinctBy { it.time }.sortedBy { it.time },
            MAX_CHUNK_SIZE,
            seriesRecords
        ) { chunk, start, end, suffix ->
            SpeedRecord(start, zoneOffset, end, zoneOffset, chunk, createMetadata("${baseId}_speed$suffix"))
        }
        addChunkedSeries(
            buffers.cyclingCadenceSamples.distinctBy { it.time }.sortedBy { it.time },
            MAX_CHUNK_SIZE,
            seriesRecords
        ) { chunk, start, end, suffix ->
            CyclingPedalingCadenceRecord(
                start,
                zoneOffset,
                end,
                zoneOffset,
                chunk,
                createMetadata("${baseId}_cadence$suffix")
            )
        }
        addChunkedSeries(
            buffers.stepsCadenceSamples.distinctBy { it.time }.sortedBy { it.time },
            MAX_CHUNK_SIZE,
            seriesRecords
        ) { chunk, start, end, suffix ->
            StepsCadenceRecord(
                start,
                zoneOffset,
                end,
                zoneOffset,
                chunk,
                createMetadata("${baseId}_step_cadence$suffix")
            )
        }
    }

    private fun appendScalarRecords(
        workoutData: ExportableWorkoutSnapshot,
        baseId: String,
        startTime: Instant,
        effectiveEndTime: Instant,
        zoneOffset: java.time.ZoneOffset,
        seriesRecords: MutableList<Record>
    ) {
        if (workoutData.totalDistance > 0.0) {
            seriesRecords.add(
                DistanceRecord(
                    startTime,
                    zoneOffset,
                    effectiveEndTime,
                    zoneOffset,
                    Length.meters(workoutData.totalDistance),
                    createMetadata("${baseId}_distance")
                )
            )
        }
        if (workoutData.ascentMeters > 0) {
            seriesRecords.add(
                ElevationGainedRecord(
                    startTime,
                    zoneOffset,
                    effectiveEndTime,
                    zoneOffset,
                    Length.meters(workoutData.ascentMeters.toDouble()),
                    createMetadata("${baseId}_elevation")
                )
            )
        }
        val calories = extractCalories(workoutData)
        if (calories > 0.0) {
            seriesRecords.add(
                TotalCaloriesBurnedRecord(
                    startTime,
                    zoneOffset,
                    effectiveEndTime,
                    zoneOffset,
                    Energy.kilocalories(calories),
                    createMetadata("${baseId}_calories")
                )
            )
        }
    }

    private fun createMetadata(clientRecordId: String): Metadata {
        return Metadata.activelyRecorded(
            device = Device(type = Device.TYPE_PHONE),
            clientRecordId = clientRecordId
        )
    }

    private fun <T> addChunkedSeries(
        samples: List<T>,
        chunkSize: Int,
        target: MutableList<Record>,
        factory: (chunk: List<T>, chunkStart: Instant, chunkEnd: Instant, idSuffix: String) -> Record
    ) where T : Any {
        if (samples.isEmpty()) return
        val chunks = samples.chunked(chunkSize)
        chunks.forEachIndexed { idx, chunk ->
            val chunkStart = getSampleTime(chunk.first())
            val lastTime = getSampleTime(chunk.last())
            val chunkEnd = if (lastTime > chunkStart) lastTime else chunkStart.plusSeconds(1)
            val suffix = if (chunks.size == 1) "" else "_$idx"
            target.add(factory(chunk, chunkStart, chunkEnd, suffix))
        }
    }

    private fun getSampleTime(sample: Any): Instant {
        return when (sample) {
            is HeartRateRecord.Sample -> sample.time
            is PowerRecord.Sample -> sample.time
            is SpeedRecord.Sample -> sample.time
            is CyclingPedalingCadenceRecord.Sample -> sample.time
            is StepsCadenceRecord.Sample -> sample.time
            else -> Instant.now()
        }
    }

    private fun parseSampleTime(timeStr: String?, fallbackStartTime: Instant, sampleIdx: Long): Instant {
        if (!timeStr.isNullOrBlank()) {
            try {
                val ldt = LocalDateTime.parse(timeStr.trim(), DATE_TIME_FORMATTER)
                return ldt.toInstant(ZoneOffset.UTC)
            } catch (ignored: DateTimeParseException) {
            }
        }
        return fallbackStartTime.plusSeconds(sampleIdx)
    }

    private fun extractCalories(workoutData: ExportableWorkoutSnapshot): Double {
        return workoutData.calories?.takeIf { it > 0 }?.toDouble() ?: 0.0
    }
}
