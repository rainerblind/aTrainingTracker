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

package com.atrainingtracker.trainingtracker.migration.parsers

import android.content.ContentValues
import android.content.Context
import android.location.Location
import android.util.Log
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
import com.atrainingtracker.trainingtracker.database.WorkoutSource
import com.atrainingtracker.trainingtracker.migration.ParsedLap
import com.atrainingtracker.trainingtracker.routes.parsers.GpxStreamListener
import com.atrainingtracker.trainingtracker.routes.parsers.GpxTrackpointParser
import com.google.android.gms.maps.model.LatLng
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import kotlin.math.roundToInt

/**
 * Dedicated streaming parser for GPX workout XML files (GPX 1.0 and 1.1) consuming
 * [GpxTrackpointParser.parseStreaming] directly without intermediate trackpoint lists
 * (`REQ-MIG-038`, `REQ-MIG-055`, `REQ-MIG-058.3`, `REQ-MIG-061.1`).
 */
object GpxWorkoutParser : WorkoutParser {
    private const val TAG = "GpxWorkoutParser"
    private const val MS_PER_SECOND = 1000.0
    private const val MAX_PLAUSIBLE_SPEED_MPS = 100.0

    override val formatExtension: String = "gpx"
    override val workoutSource: WorkoutSource = WorkoutSource.GPX

    /**
     * Parses a GPX file into [ParsedWorkoutData].
     */
    override fun parse(file: File, context: Context): Result<ParsedWorkoutData> {
        return try {
            FileInputStream(file).use { fis ->
                parse(fis, context)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Exception reading GPX file ${file.name}", e)
            Result.failure(e)
        }
    }

    private class AltitudeTracker {
        var minVal: Double = Double.MAX_VALUE
        var minPos: LatLng? = null
        var maxVal: Double = -Double.MAX_VALUE
        var maxPos: LatLng? = null

        fun record(alt: Double, pos: LatLng) {
            if (alt < minVal) {
                minVal = alt
                minPos = pos
            }
            if (alt > maxVal) {
                maxVal = alt
                maxPos = pos
            }
        }
    }

    private class LapSpeedTracker {
        var firstTime: String? = null
        var lastTime: String? = null
        var startDistance: Double = 0.0
        var maxExplicitSpeed: Double? = null
        var maxSegmentSpeed: Double? = null
        var prevLat: Double? = null
        var prevLng: Double? = null
        var prevEpochMs: Long? = null

        fun reset(startDist: Double) {
            firstTime = null
            lastTime = null
            startDistance = startDist
            maxExplicitSpeed = null
            maxSegmentSpeed = null
            prevLat = null
            prevLng = null
            prevEpochMs = null
        }

        fun recordTime(formatted: String) {
            if (firstTime == null) firstTime = formatted
            lastTime = formatted
        }

        fun recordExplicitSpeed(spd: Double) {
            maxExplicitSpeed = maxExplicitSpeed?.let { maxOf(it, spd) } ?: spd
        }

        fun recordGpsSegmentSpeed(lat: Double, lng: Double, curEpochMs: Long, cachedStepM: Double?) {
            val pLat = prevLat
            val pLng = prevLng
            val pEpoch = prevEpochMs
            if (pLat == null || pLng == null || pEpoch == null) {
                prevLat = lat; prevLng = lng; prevEpochMs = curEpochMs
                return
            }
            val dtMs = curEpochMs - pEpoch
            if (dtMs > 0L) {
                val segDistM = cachedStepM ?: computeGeoStepMeters(pLat, pLng, lat, lng)
                val segSpeed = segDistM / (dtMs / MS_PER_SECOND)
                if (segSpeed.isFinite() && segSpeed in 0.0..MAX_PLAUSIBLE_SPEED_MPS) {
                    maxSegmentSpeed = maxSegmentSpeed?.let { maxOf(it, segSpeed) } ?: segSpeed
                }
            }
            if (curEpochMs >= pEpoch) {
                prevLat = lat; prevLng = lng; prevEpochMs = curEpochMs
            }
        }
    }

    private fun computeGeoStepMeters(prevLat: Double, prevLng: Double, lat: Double, lng: Double): Double {
        val results = FloatArray(1)
        Location.distanceBetween(prevLat, prevLng, lat, lng, results)
        return results[0].toDouble()
    }

    private fun putSensorInt(
        values: ContentValues,
        foundSensors: MutableSet<SensorType>,
        sensor: SensorType,
        value: Int?
    ) {
        if (value != null) {
            values.put(sensor.name, value)
            foundSensors.add(sensor)
        }
    }

    private fun putSensorDouble(
        values: ContentValues,
        foundSensors: MutableSet<SensorType>,
        sensor: SensorType,
        value: Double?
    ) {
        if (value != null) {
            values.put(sensor.name, value)
            foundSensors.add(sensor)
        }
    }

    /**
     * Parses a GPX stream into [ParsedWorkoutData] in a single streaming XML pass (`REQ-MIG-048.1`, `REQ-MIG-061.1`).
     */
    override fun parse(stream: InputStream, context: Context): Result<ParsedWorkoutData> {
        return try {
            var workoutName: String? = null
            var workoutNotes: String? = null
            var sportName: String? = null

            var firstTime: String? = null
            var lastTime: String? = null
            val points = mutableListOf<LatLng>()
            val altitudes = mutableListOf<Double>()
            val distances = mutableListOf<Double>()
            val parsedLaps = mutableListOf<ParsedLap>()
            val altTracker = AltitudeTracker()

            val foundSensors = mutableSetOf<SensorType>()
            val bufferedSamples = mutableListOf<ContentValues>()
            val timestampSamples = mutableListOf<TimestampSample>()
            val distanceSamples = mutableListOf<DistanceSample>()

            var prevLat: Double? = null
            var prevLng: Double? = null
            var cumDist = 0.0

            var currentParsedLap: ParsedLap? = null
            val lapTracker = LapSpeedTracker()

            val streamResult = GpxTrackpointParser.parseStreaming(stream, object : GpxStreamListener {
                override fun onLapStart(lapNr: Long) {
                    val lap = ParsedLap(lapNr = lapNr)
                    parsedLaps.add(lap)
                    currentParsedLap = lap
                    lapTracker.reset(cumDist)
                }

                override fun onTrackpoint(
                    lapNr: Long,
                    lat: Double,
                    lng: Double,
                    altitude: Double?,
                    time: String?,
                    speedMps: Double?,
                    hr: Int?,
                    cadence: Int?,
                    temperature: Double?,
                    power: Int?,
                    distanceMeters: Double?
                ) {
                    val parsedLap = currentParsedLap ?: ParsedLap(lapNr = lapNr).also {
                        parsedLaps.add(it)
                        currentParsedLap = it
                    }
                    val values = ContentValues().apply { put(SensorType.LAP_NR.name, lapNr) }
                    val geoPrevLat = prevLat
                    val geoPrevLng = prevLng
                    val lastGeoStepDistM = if (geoPrevLat != null && geoPrevLng != null) {
                        computeGeoStepMeters(geoPrevLat, geoPrevLng, lat, lng).also { cumDist += it }
                    } else null
                    prevLat = lat
                    prevLng = lng

                    val explicitDist = distanceMeters?.takeIf { it.isFinite() && it >= 0.0 }
                    if (explicitDist != null) cumDist = explicitDist
                    val sampleDist = explicitDist ?: cumDist

                    putSensorDouble(values, foundSensors, SensorType.LATITUDE, lat)
                    putSensorDouble(values, foundSensors, SensorType.LONGITUDE, lng)
                    putSensorDouble(values, foundSensors, SensorType.DISTANCE_m, sampleDist)

                    val pos = LatLng(lat, lng)
                    points.add(pos)
                    altitude?.let { alt ->
                        putSensorDouble(values, foundSensors, SensorType.ALTITUDE, alt)
                        altitudes.add(alt)
                        altTracker.record(alt, pos)
                    }

                    val ptFormattedTime = time?.let { WorkoutTimestampParser.formatIsoToUtcDbString(it) }
                    val ptEpochMs = time?.let { WorkoutTimestampParser.parseIsoToEpochMillis(it) }
                    if (ptFormattedTime != null) {
                        values.put("time", ptFormattedTime)
                        if (firstTime == null) firstTime = ptFormattedTime
                        lastTime = ptFormattedTime
                        lapTracker.recordTime(ptFormattedTime)
                        if (parsedLap.startTime == null) parsedLap.startTime = ptFormattedTime
                    }

                    speedMps?.takeIf { it.isFinite() && it in 0.0..100.0 }?.let { spd ->
                        putSensorDouble(values, foundSensors, SensorType.SPEED_mps, spd)
                        lapTracker.recordExplicitSpeed(spd)
                    }
                    if (ptEpochMs != null) {
                        val cachedStep = lastGeoStepDistM?.takeIf {
                            geoPrevLat == lapTracker.prevLat && geoPrevLng == lapTracker.prevLng
                        }
                        lapTracker.recordGpsSegmentSpeed(lat, lng, ptEpochMs, cachedStep)
                    }

                    putSensorInt(values, foundSensors, SensorType.HR, hr)
                    putSensorInt(values, foundSensors, SensorType.CADENCE, cadence)
                    putSensorDouble(values, foundSensors, SensorType.TEMPERATURE, temperature)
                    putSensorInt(values, foundSensors, SensorType.POWER, power)
                    distances.add(sampleDist)

                    if (ptFormattedTime != null) {
                        bufferedSamples.add(values)
                        timestampSamples.add(TimestampSample(lapNr, ptEpochMs, ptFormattedTime))
                        distanceSamples.add(DistanceSample(lapNr, bufferedSamples.lastIndex, sampleDist))
                    }
                }

                override fun onLapEnd(lapNr: Long) {
                    val parsedLap = currentParsedLap ?: return
                    // Finalize lap stats (REQ-MIG-058.3: true peak maxSpeed, never lap average)
                    parsedLap.distanceMeters = (cumDist - lapTracker.startDistance).coerceAtLeast(0.0)
                    val startT = lapTracker.firstTime
                    val endT = lapTracker.lastTime
                    if (startT != null && endT != null) {
                        WorkoutTimestampParser.computeDurationSeconds(startT, endT)?.let { duration ->
                            parsedLap.totalTimeSeconds = duration
                        }
                    }
                    parsedLap.maxSpeed = lapTracker.maxExplicitSpeed ?: lapTracker.maxSegmentSpeed
                    currentParsedLap = null
                }

                override fun onDocumentMetadata(
                    name: String?,
                    description: String?,
                    trackName: String?,
                    trackDesc: String?,
                    sport: String?
                ) {
                    if (!name.isNullOrBlank()) workoutName = name
                    if (!trackName.isNullOrBlank()) workoutName = trackName
                    if (!description.isNullOrBlank()) workoutNotes = description
                    if (!trackDesc.isNullOrBlank()) workoutNotes = trackDesc
                    if (!sport.isNullOrBlank()) sportName = sport
                }
            })

            if (streamResult.isFailure) {
                Log.e(TAG, "Failed to parse GPX XML: ${streamResult.exceptionOrNull()?.message}")
                return Result.failure(streamResult.exceptionOrNull() ?: Exception("Unknown GPX parse error"))
            }

            if (parsedLaps.isEmpty() && points.isNotEmpty()) {
                parsedLaps.add(ParsedLap(lapNr = 0L, startTime = firstTime, distanceMeters = cumDist))
            } else if (parsedLaps.size == 1 && parsedLaps[0].distanceMeters <= 0.0 && cumDist > 0.0) {
                parsedLaps[0].distanceMeters = cumDist
            }

            if (firstTime == null && parsedLaps.isNotEmpty() && parsedLaps.first().startTime != null) {
                firstTime = parsedLaps.first().startTime
            }

            // Sanitize opening cold-start outlier timestamps & compute gap-bounded active time (REQ-MIG-064)
            val appliedTimeline = WorkoutTimestampSanitizer.applyToParsedWorkout(
                timestampSamples = timestampSamples,
                bufferedSamples = bufferedSamples,
                parsedLaps = parsedLaps,
                initialFirstTime = firstTime,
                initialLastTime = lastTime,
                updateLapDurations = true
            )
            firstTime = appliedTimeline.firstTime
            lastTime = appliedTimeline.lastTime
            val sanitizedActiveTimeSeconds = appliedTimeline.activeTimeSeconds

            // Zero-base non-zero initial distances before sport inference (REQ-MIG-073)
            WorkoutDistanceNormalizer.trimDroppedPrefix(distanceSamples, distances, appliedTimeline.droppedSampleCount)
            WorkoutDistanceNormalizer.applyToParsedWorkout(
                distanceSamples = distanceSamples,
                distances = distances,
                bufferedSamples = bufferedSamples,
                parsedLaps = parsedLaps,
                hadDroppedPrefix = appliedTimeline.droppedSampleCount > 0
            )
            cumDist = distances.lastOrNull() ?: 0.0

            val sportTypeManager = SportTypeDatabaseManager.getInstance(context)
            var bSportType = BSportType.UNKNOWN
            var resolvedSportId = -1L

            val resolvedSportName = sportName
            if (resolvedSportName != null) {
                val sportId = sportTypeManager.getSportTypeIdFromTcxName(resolvedSportName)
                if (sportId != -1L) {
                    resolvedSportId = sportId
                    bSportType = sportTypeManager.getBSportType(sportId)
                } else {
                    bSportType = when (resolvedSportName.lowercase()) {
                        "running", "run", "jogging" -> BSportType.RUN
                        "biking", "cycling", "bike", "ride", "mountain biking", "road cycling" -> BSportType.BIKE
                        "walking", "hiking", "hike", "walk" -> BSportType.RUN
                        else -> BSportType.UNKNOWN
                    }
                    if (bSportType != BSportType.UNKNOWN) {
                        resolvedSportId = SportTypeDatabaseManager.getSportTypeId(bSportType)
                    }
                }
            }

            // Infer sport from movement speed if still unknown (ATT-1116)
            if (bSportType == BSportType.UNKNOWN && cumDist > 0) {
                val activeTimeSec = sanitizedActiveTimeSeconds ?: if (parsedLaps.any { it.totalTimeSeconds > 0 }) {
                    parsedLaps.sumOf { it.totalTimeSeconds }.roundToInt()
                } else {
                    points.size.coerceAtLeast(altitudes.size).coerceAtLeast(distances.size)
                }
                val avgSpd = if (activeTimeSec > 0) cumDist / activeTimeSec else 0.0
                val candidateSports = try {
                    EquipmentAndSportTypeDiscoveryManager.getInstance(context)
                        .getCandidateBSportTypes(BSportType.UNKNOWN, avgSpd)
                } catch (_: Exception) {
                    emptySet()
                }
                if (candidateSports.size == 1) {
                    bSportType = candidateSports.first()
                    val inferredSportId = SportTypeDatabaseManager.getSportTypeId(bSportType)
                    if (inferredSportId != -1L) {
                        resolvedSportId = inferredSportId
                    }
                }
            }

            Result.success(
                ParsedWorkoutData(
                    workoutName = workoutName,
                    workoutNotes = workoutNotes,
                    sportName = sportName,
                    bSportType = bSportType,
                    resolvedSportId = resolvedSportId,
                    firstTime = firstTime,
                    lastTime = lastTime,
                    activeTimeSeconds = sanitizedActiveTimeSeconds,
                    points = points,
                    altitudes = altitudes,
                    distances = distances,
                    minAltVal = altTracker.minVal,
                    minAltPos = altTracker.minPos,
                    maxAltVal = altTracker.maxVal,
                    maxAltPos = altTracker.maxPos,
                    parsedLaps = parsedLaps,
                    bufferedSamples = bufferedSamples,
                    foundSensors = foundSensors
                )
            )
        } catch (e: Exception) {
            Log.e(TAG, "Exception parsing GPX stream", e)
            Result.failure(e)
        }
    }
}
