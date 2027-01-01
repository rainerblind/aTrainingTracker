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

package com.atrainingtracker.trainingtracker.migration

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.util.Log
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.repositories.WorkoutClusterRepository
import com.atrainingtracker.trainingtracker.database.hrv.HrvPostWorkoutRecomputer
import com.atrainingtracker.trainingtracker.database.hrv.RrBeatTimestampReconstructor
import com.atrainingtracker.trainingtracker.database.hrv.WorkoutRrInterval
import com.atrainingtracker.trainingtracker.database.hrv.WorkoutRrRepository
import com.atrainingtracker.trainingtracker.migration.parsers.FitRrBeat
import com.atrainingtracker.trainingtracker.migration.parsers.ParsedWorkoutData
import com.atrainingtracker.trainingtracker.migration.parsers.WorkoutTimestampParser
import com.atrainingtracker.trainingtracker.physiology.PowerHrDynamicsCalculator
import com.atrainingtracker.trainingtracker.physiology.PowerOutlierClassifier
import com.atrainingtracker.trainingtracker.physiology.PowerOutlierInput
import com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator
import com.atrainingtracker.trainingtracker.repositories.ExistingSampleAnchor
import com.atrainingtracker.trainingtracker.repositories.KnownLocationsRepository
import com.atrainingtracker.trainingtracker.repositories.MatchedWorkoutTarget
import com.atrainingtracker.trainingtracker.repositories.MergedRowUpdate
import com.atrainingtracker.trainingtracker.repositories.WorkoutRepository
import com.atrainingtracker.trainingtracker.repositories.WorkoutSensorMergeRepository
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper
import com.google.android.gms.maps.model.LatLng
import kotlin.coroutines.coroutineContext
import kotlin.math.abs

/**
 * Pure-JVM sample representation of an incoming workout trackpoint for timestamp alignment
 * (`REQ-MIG-063.2`).
 */
data class IncomingSamplePoint(
    val timeEpochMs: Long,
    val values: Map<SensorType, Any>
)

/**
 * Orchestrates all-or-nothing missing sensor stream and RR interval merging onto matched finished
 * duplicate workouts (`REQ-MIG-063`).
 *
 * Strictly zero `*DatabaseManager`, `*DbHelper`, `Cursor`, or `SQLiteDatabase` imports — all
 * persistence delegates through [WorkoutSensorMergeRepository], [WorkoutRepository], and
 * [WorkoutRrRepository] (`RepositoryEngineCleanlinessContractTest`).
 */
object WorkoutSensorMergeEngine {

    private const val TAG = "WorkoutSensorMergeEng"
    const val DEFAULT_ALIGNMENT_TOLERANCE_MS = 2_000L

    /**
     * Eligible sensor columns that may be merged when 100% absent from the target workout table.
     * Excludes structural/timeline/bitmask columns (`TIME_*`, `LAP_NR`, `SENSORS`,
     * `ACCUMULATED_SENSORS`, `PHONE_BATTERY`, `BATTERY_REMAINING_TIME`, `LINE_DISTANCE_m`).
     */
    val ELIGIBLE_MERGE_SENSORS: Set<SensorType> = setOf(
        SensorType.LATITUDE,
        SensorType.LONGITUDE,
        SensorType.ALTITUDE,
        SensorType.ASCENT,
        SensorType.DESCENT,
        SensorType.DISTANCE_m,
        SensorType.SPEED_mps,
        SensorType.PACE_spm,
        SensorType.HR,
        SensorType.POWER,
        SensorType.CADENCE,
        SensorType.TORQUE,
        SensorType.PEDAL_POWER_BALANCE,
        SensorType.PEDAL_SMOOTHNESS,
        SensorType.PEDAL_SMOOTHNESS_L,
        SensorType.PEDAL_SMOOTHNESS_R,
        SensorType.TORQUE_EFFECTIVENESS_L,
        SensorType.TORQUE_EFFECTIVENESS_R,
        SensorType.VERTICAL_OSCILLATION,
        SensorType.GROUND_CONTACT_TIME,
        SensorType.GROUND_CONTACT_BALANCE,
        SensorType.STEP_LENGTH,
        SensorType.VERTICAL_RATIO,
        SensorType.STRIDES,
        SensorType.TEMPERATURE,
        SensorType.SLOPE,
        SensorType.VERTICAL_SPEED,
        SensorType.BEARING,
        SensorType.ACCURACY,
        SensorType.CALORIES,
        SensorType.RADAR_THREAT_COUNT,
        SensorType.RADAR_CLOSEST_DISTANCE_m,
        SensorType.RADAR_APPROACH_SPEED_mps,
        SensorType.RADAR_VEHICLE_COUNT,
        SensorType.RADAR_PASSING_DISTANCE_m,
        SensorType.RADAR_LARGE_VEHICLE_COUNT,
        SensorType.RR_INTERVAL,
        SensorType.HRV_RMSSD,
        SensorType.HRV_DFA_A1,
        SensorType.HRV_ARTIFACT_RATE,
        SensorType.HRV_SDNN,
        SensorType.LIVE_HR_DRIFT,
        SensorType.WORLD_YAW_RATE_radps,
        SensorType.ACTIVITY_AND_CARRIAGE_MODE
    )

    private val SENSOR_TYPE_BY_NAME: Map<String, SensorType> =
        ELIGIBLE_MERGE_SENSORS.associateBy { it.name }

    /**
     * Rejects Null-Island `(0.0, 0.0)` and non-finite coordinates (`docs/coding_standards.md` §5.9).
     */
    fun isNullIsland(lat: Double, lng: Double): Boolean =
        !lat.isFinite() || !lng.isFinite() || (abs(lat) < 1e-5 && abs(lng) < 1e-5)

    /**
     * Extracts pure-JVM [IncomingSamplePoint]s sorted ascending by UTC epoch ms from parser
     * [ContentValues] buffers, rejecting Null-Island `(0.0, 0.0)` GPS coordinates.
     */
    fun extractIncomingSamplePoints(
        bufferedSamples: List<ContentValues>,
        allowedSensors: Set<SensorType> = ELIGIBLE_MERGE_SENSORS
    ): List<IncomingSamplePoint> {
        if (bufferedSamples.isEmpty() || allowedSensors.isEmpty()) return emptyList()
        val points = ArrayList<IncomingSamplePoint>(bufferedSamples.size)
        for (cv in bufferedSamples) {
            val timeStr = cv.getAsString("time") ?: continue
            val timeMs = WorkoutTimestampParser.parseIsoToEpochMillis(timeStr) ?: continue
            val map = LinkedHashMap<SensorType, Any>()
            for (key in cv.keySet()) {
                if (key == "time") continue
                val sensor = SENSOR_TYPE_BY_NAME[key] ?: continue
                if (sensor !in allowedSensors) continue
                val raw = cv.get(key) ?: continue
                if (raw is Number) {
                    val d = raw.toDouble()
                    if (!d.isFinite()) continue
                }
                map[sensor] = raw
            }
            // Enforce Null-Island rejection and GPS pair integrity on incoming point
            val latObj = map[SensorType.LATITUDE] as? Number
            val lonObj = map[SensorType.LONGITUDE] as? Number
            if (latObj != null || lonObj != null) {
                if (latObj == null || lonObj == null || isNullIsland(latObj.toDouble(), lonObj.toDouble())) {
                    map.remove(SensorType.LATITUDE)
                    map.remove(SensorType.LONGITUDE)
                }
            }
            if (map.isNotEmpty()) {
                points.add(IncomingSamplePoint(timeEpochMs = timeMs, values = map))
            }
        }
        points.sortBy { it.timeEpochMs }
        return points
    }

    /**
     * Coalesces incoming records that share the exact same UTC timestamp into one merged record
     * per timestamp while strictly preserving atomic `(LATITUDE, LONGITUDE)` pair integrity and
     * Null-Island rejection (`REQ-MIG-063.2`).
     */
    internal fun coalesceIncomingPoints(
        incomingPoints: List<IncomingSamplePoint>
    ): List<IncomingSamplePoint> {
        if (incomingPoints.isEmpty()) return emptyList()
        val sorted = incomingPoints.sortedBy { it.timeEpochMs }
        val coalesced = ArrayList<IncomingSamplePoint>(sorted.size)
        var i = 0
        while (i < sorted.size) {
            val ts = sorted[i].timeEpochMs
            val merged = LinkedHashMap<SensorType, Any>()
            var hasValidGps = false
            while (i < sorted.size && sorted[i].timeEpochMs == ts) {
                val values = sorted[i].values
                if (!hasValidGps) {
                    val latObj = values[SensorType.LATITUDE] as? Number
                    val lonObj = values[SensorType.LONGITUDE] as? Number
                    if (latObj != null && lonObj != null && !isNullIsland(latObj.toDouble(), lonObj.toDouble())) {
                        merged[SensorType.LATITUDE] = latObj
                        merged[SensorType.LONGITUDE] = lonObj
                        hasValidGps = true
                    }
                }
                for ((sensor, value) in values) {
                    if (sensor == SensorType.LATITUDE || sensor == SensorType.LONGITUDE) continue
                    if (value is Number && !value.toDouble().isFinite()) continue
                    if (sensor !in merged) {
                        merged[sensor] = value
                    }
                }
                i++
            }
            if (merged.isNotEmpty()) {
                coalesced.add(IncomingSamplePoint(timeEpochMs = ts, values = merged))
            }
        }
        return coalesced
    }

    /**
     * Pure-JVM per-sensor nearest-row UTC alignment (`±toleranceMs`, default `2,000 ms`,
     * deterministic tie-break toward earlier sample, zero interpolation, zero row creation/deletion)
     * (`REQ-MIG-063.2`).
     *
     * Duplicate-timestamp records are coalesced first, and each eligible missing sensor (with
     * `(LATITUDE, LONGITUDE)` aligned atomically as one GPS unit) searches strictly across incoming
     * timestamps carrying a valid non-null value for that sensor/pair so denser already-populated
     * streams never shadow sparse/interleaved missing streams.
     */
    fun alignIncomingSamples(
        existingTimeline: List<ExistingSampleAnchor>,
        incomingPoints: List<IncomingSamplePoint>,
        eligibleSensors: Set<SensorType>,
        toleranceMs: Long = DEFAULT_ALIGNMENT_TOLERANCE_MS
    ): List<MergedRowUpdate> {
        if (existingTimeline.isEmpty() || incomingPoints.isEmpty() || eligibleSensors.isEmpty()) {
            return emptyList()
        }
        val coalesced = coalesceIncomingPoints(incomingPoints)
        if (coalesced.isEmpty()) return emptyList()

        val gpsEligible = SensorType.LATITUDE in eligibleSensors && SensorType.LONGITUDE in eligibleSensors
        val gpsTimestampsList = if (gpsEligible) ArrayList<Long>() else null
        val gpsLatsList = if (gpsEligible) ArrayList<Any>() else null
        val gpsLonsList = if (gpsEligible) ArrayList<Any>() else null

        val nonGpsSensors = eligibleSensors.filter { it != SensorType.LATITUDE && it != SensorType.LONGITUDE }
        val sensorSeries = LinkedHashMap<SensorType, Pair<ArrayList<Long>, ArrayList<Any>>>(nonGpsSensors.size)
        for (sensor in nonGpsSensors) {
            sensorSeries[sensor] = ArrayList<Long>() to ArrayList<Any>()
        }

        for (pt in coalesced) {
            if (gpsEligible) {
                val lat = pt.values[SensorType.LATITUDE] as? Number
                val lon = pt.values[SensorType.LONGITUDE] as? Number
                if (lat != null && lon != null && !isNullIsland(lat.toDouble(), lon.toDouble())) {
                    gpsTimestampsList!!.add(pt.timeEpochMs)
                    gpsLatsList!!.add(lat)
                    gpsLonsList!!.add(lon)
                }
            }
            for ((sensor, pair) in sensorSeries) {
                val value = pt.values[sensor]
                if (value != null) {
                    pair.first.add(pt.timeEpochMs)
                    pair.second.add(value)
                }
            }
        }

        val gpsTimestamps = gpsTimestampsList?.takeIf { it.isNotEmpty() }?.toLongArray()
        val activeNonGps = ArrayList<Triple<SensorType, LongArray, List<Any>>>(sensorSeries.size)
        for ((sensor, pair) in sensorSeries) {
            if (pair.first.isNotEmpty()) {
                activeNonGps.add(Triple(sensor, pair.first.toLongArray(), pair.second))
            }
        }
        if (gpsTimestamps == null && activeNonGps.isEmpty()) {
            return emptyList()
        }

        val updates = ArrayList<MergedRowUpdate>()
        for (anchor in existingTimeline) {
            val filtered = LinkedHashMap<SensorType, Any>()
            if (gpsTimestamps != null) {
                val gpsIdx = findNearestTimestampIndex(gpsTimestamps, anchor.timeEpochMs, toleranceMs)
                if (gpsIdx >= 0) {
                    filtered[SensorType.LATITUDE] = gpsLatsList!![gpsIdx]
                    filtered[SensorType.LONGITUDE] = gpsLonsList!![gpsIdx]
                }
            }
            for ((sensor, timestamps, values) in activeNonGps) {
                val idx = findNearestTimestampIndex(timestamps, anchor.timeEpochMs, toleranceMs)
                if (idx >= 0) {
                    filtered[sensor] = values[idx]
                }
            }
            if (filtered.isNotEmpty()) {
                updates.add(MergedRowUpdate(rowId = anchor.rowId, values = filtered))
            }
        }
        return updates
    }

    /**
     * Binary-searches [sortedTimestamps] for the index closest to [targetMs] within [toleranceMs].
     * On exact equidistance, deterministically prefers the earlier timestamp. Returns `-1` if no
     * timestamp lies within `[targetMs - toleranceMs, targetMs + toleranceMs]`.
     */
    internal fun findNearestTimestampIndex(
        sortedTimestamps: LongArray,
        targetMs: Long,
        toleranceMs: Long = DEFAULT_ALIGNMENT_TOLERANCE_MS
    ): Int {
        if (sortedTimestamps.isEmpty()) return -1
        val pos = sortedTimestamps.binarySearch(targetMs)
        if (pos >= 0) return pos
        val insertionPoint = -(pos + 1)
        val leftIdx = insertionPoint - 1
        val rightIdx = insertionPoint

        val leftDelta = if (leftIdx >= 0) abs(targetMs - sortedTimestamps[leftIdx]) else Long.MAX_VALUE
        val rightDelta = if (rightIdx < sortedTimestamps.size) abs(sortedTimestamps[rightIdx] - targetMs) else Long.MAX_VALUE
        val minDelta = minOf(leftDelta, rightDelta)
        if (minDelta > toleranceMs) return -1
        return if (leftDelta <= rightDelta) leftIdx else rightIdx
    }

    /**
     * Evaluates whether reconstructed RR beats overlap the existing workout timeline within
     * `±toleranceMs` (`REQ-MIG-063.2`, `REQ-MIG-063.3`).
     */
    fun hasOverlappingRrBeats(
        rrIntervals: List<WorkoutRrInterval>,
        existingTimeline: List<ExistingSampleAnchor>,
        toleranceMs: Long = DEFAULT_ALIGNMENT_TOLERANCE_MS
    ): Boolean {
        if (rrIntervals.isEmpty()) return false
        if (existingTimeline.isEmpty()) return true
        var minMs = Long.MAX_VALUE
        var maxMs = Long.MIN_VALUE
        for (anchor in existingTimeline) {
            if (anchor.timeEpochMs < minMs) minMs = anchor.timeEpochMs
            if (anchor.timeEpochMs > maxMs) maxMs = anchor.timeEpochMs
        }
        val windowStart = minMs - toleranceMs
        val windowEnd = maxMs + toleranceMs
        return rrIntervals.any { it.beatTimestampMs in windowStart..windowEnd }
    }

    /**
     * Reconstructs [WorkoutRrInterval] entities from parsed FIT RR beats or raw RR intervals
     * (DRY helper shared between fresh imports in [LegacyImportEngine] and duplicate merges).
     */
    internal fun reconstructRrIntervals(
        workoutId: Long,
        firstTime: String?,
        parsedRrBeats: List<FitRrBeat>,
        rawRrIntervals: List<Double>
    ): List<WorkoutRrInterval> {
        if (workoutId <= 0L || (parsedRrBeats.isEmpty() && rawRrIntervals.isEmpty())) return emptyList()
        val startMs = firstTime?.let { WorkoutTimestampParser.parseIsoToEpochMillis(it) }
            ?: System.currentTimeMillis()
        val reconstructor = RrBeatTimestampReconstructor(startMs)
        val beatsToProcess = if (parsedRrBeats.isNotEmpty()) {
            parsedRrBeats
        } else {
            rawRrIntervals.map { FitRrBeat(it, startMs) }
        }
        val entities = ArrayList<WorkoutRrInterval>(beatsToProcess.size)
        for ((idx, beatInfo) in beatsToProcess.withIndex()) {
            val anchorMs = if (beatInfo.anchorTimestampMs > 0L) beatInfo.anchorTimestampMs else startMs
            val beat = reconstructor.reconstruct(anchorMs, beatInfo.rrMs)
            entities.add(
                WorkoutRrInterval(
                    workoutId = workoutId,
                    beatIndex = idx,
                    beatTimestampMs = beat.beatTimestampMs,
                    rrMs = beatInfo.rrMs.toFloat(),
                    artifactFlag = beat.artifactFlag,
                    gapBeats = beat.gapBeats
                )
            )
        }
        return entities
    }

    /**
     * Executes missing sensor stream & RR interval merge for an already-matched duplicate workout
     * under `LegacyImportEngine.importMutex` (`REQ-MIG-063.1`–`.4`).
     *
     * Returns [LegacyImportEngine.ImportStatus.MERGED] when at least one missing sensor stream or
     * RR interval series was persisted; returns [LegacyImportEngine.ImportStatus.DUPLICATE_SKIPPED]
     * with **zero** database mutations when no mergeable streams or timestamp overlaps exist.
     */
    suspend fun mergeIntoExistingWorkout(
        context: Context,
        target: MatchedWorkoutTarget,
        parsedWorkout: ParsedWorkoutData,
        listener: LegacyImportEngine.ProgressListener? = null,
        mergeRepo: WorkoutSensorMergeRepository = WorkoutSensorMergeRepository.getInstance(context),
        rrRepo: WorkoutRrRepository = WorkoutRrRepository.getInstance(context),
        workoutRepo: WorkoutRepository = WorkoutRepository.getInstance(context)
    ): LegacyImportEngine.ImportResult {
        // REQ-STB-020.4: Strictly never mutate an active unfinished live TrackerService workout
        if (!target.finished) {
            return LegacyImportEngine.ImportResult(LegacyImportEngine.ImportStatus.DUPLICATE_SKIPPED, target.workoutId)
        }

        // 1. Identify candidate sensors present in incoming samples
        val incomingPoints = extractIncomingSamplePoints(parsedWorkout.bufferedSamples, ELIGIBLE_MERGE_SENSORS)
        val incomingSensors = LinkedHashSet<SensorType>()
        for (pt in incomingPoints) {
            incomingSensors.addAll(pt.values.keys)
        }
        // Atomic GPS pair: require both LATITUDE & LONGITUDE in incoming
        if (SensorType.LATITUDE in incomingSensors != SensorType.LONGITUDE in incomingSensors) {
            incomingSensors.remove(SensorType.LATITUDE)
            incomingSensors.remove(SensorType.LONGITUDE)
        }

        // 2. Inspect existing WorkoutSamples.db table for strictly absent columns & timeline
        val inspection = mergeRepo.inspectMissingStreamsAndTimeline(target.fileBaseName, incomingSensors)
        val eligibleMissingSensors = LinkedHashSet(inspection.missingSensors)
        // Atomic GPS pair: merge GPS only if BOTH LATITUDE and LONGITUDE are 100% absent
        val gpsCanMerge = SensorType.LATITUDE in eligibleMissingSensors && SensorType.LONGITUDE in eligibleMissingSensors
        if (!gpsCanMerge) {
            eligibleMissingSensors.remove(SensorType.LATITUDE)
            eligibleMissingSensors.remove(SensorType.LONGITUDE)
        }

        val rowUpdates = if (inspection.tableExists && eligibleMissingSensors.isNotEmpty()) {
            alignIncomingSamples(
                existingTimeline = inspection.timeline,
                incomingPoints = incomingPoints,
                eligibleSensors = eligibleMissingSensors,
                toleranceMs = DEFAULT_ALIGNMENT_TOLERANCE_MS
            )
        } else {
            emptyList()
        }

        // Actual sensors that received >= 1 aligned non-null value
        val actualSensorsToWrite = LinkedHashSet<SensorType>()
        for (u in rowUpdates) {
            actualSensorsToWrite.addAll(u.values.keys)
        }
        val actualGpsMerged = SensorType.LATITUDE in actualSensorsToWrite && SensorType.LONGITUDE in actualSensorsToWrite
        if (!actualGpsMerged) {
            actualSensorsToWrite.remove(SensorType.LATITUDE)
            actualSensorsToWrite.remove(SensorType.LONGITUDE)
        }
        val finalRowUpdates = if (actualSensorsToWrite.isEmpty()) {
            emptyList()
        } else if (actualGpsMerged) {
            rowUpdates
        } else {
            rowUpdates.mapNotNull { u ->
                val filtered = u.values.filterKeys { it in actualSensorsToWrite }
                if (filtered.isNotEmpty()) MergedRowUpdate(u.rowId, filtered) else null
            }
        }

        // 3. Evaluate missing RR/HRV intervals
        val hasIncomingRr = parsedWorkout.parsedRrBeats.isNotEmpty() || parsedWorkout.rawRrIntervals.isNotEmpty()
        val rrToInsert = if (hasIncomingRr && !rrRepo.hasIntervalsForWorkoutBlocking(target.workoutId)) {
            val reconstructed = reconstructRrIntervals(
                workoutId = target.workoutId,
                firstTime = parsedWorkout.firstTime ?: target.timeStart,
                parsedRrBeats = parsedWorkout.parsedRrBeats,
                rawRrIntervals = parsedWorkout.rawRrIntervals
            )
            if (hasOverlappingRrBeats(reconstructed, inspection.timeline, DEFAULT_ALIGNMENT_TOLERANCE_MS)) {
                reconstructed
            } else {
                emptyList()
            }
        } else {
            emptyList()
        }

        // 4. Zero-Write No-Op Guardrail (REQ-MIG-063.2)
        if (finalRowUpdates.isEmpty() && rrToInsert.isEmpty()) {
            return LegacyImportEngine.ImportResult(LegacyImportEngine.ImportStatus.DUPLICATE_SKIPPED, target.workoutId)
        }

        // 5. Atomic persistence: WorkoutSamples.db txn + WorkoutRr.db txn with compensatory rollback
        val orderedSensorsToWrite = actualSensorsToWrite.toList()
        var samplesWritten = false
        if (finalRowUpdates.isNotEmpty()) {
            val updatedCount = mergeRepo.applyMergedSamplesAtomically(
                baseFileName = target.fileBaseName,
                sensorsToWrite = orderedSensorsToWrite,
                columnsToAdd = inspection.columnsToAdd.filter { it in actualSensorsToWrite },
                rowUpdates = finalRowUpdates
            )
            samplesWritten = updatedCount > 0
        }

        var rrWritten = false
        if (rrToInsert.isNotEmpty()) {
            try {
                if (inspection.tableExists) {
                    mergeRepo.ensureHrvSampleColumns(target.fileBaseName)
                }
                rrWritten = rrRepo.insertIntervalsBlocking(rrToInsert) > 0
            } catch (t: Throwable) {
                if (samplesWritten) {
                    try {
                        mergeRepo.rollbackMergedColumns(target.fileBaseName, orderedSensorsToWrite)
                    } catch (rollbackErr: Throwable) {
                        Log.e(TAG, "Compensatory rollback failed for ${target.fileBaseName}", rollbackErr)
                    }
                }
                throw t
            }
        }

        if (!samplesWritten && !rrWritten) {
            return LegacyImportEngine.ImportResult(LegacyImportEngine.ImportStatus.DUPLICATE_SKIPPED, target.workoutId)
        }

        // 6. Post-merge analytics recalculation, GPS/KnownLocation/Cluster rebuild & cache resync
        recalculatePostMergeAnalytics(
            context = context,
            target = target,
            mergedSensors = actualSensorsToWrite,
            parsedWorkout = parsedWorkout,
            rrWritten = rrWritten,
            gpsAdded = actualGpsMerged,
            altitudeAdded = SensorType.ALTITUDE in actualSensorsToWrite,
            distanceAdded = SensorType.DISTANCE_m in actualSensorsToWrite,
            mergeRepo = mergeRepo,
            workoutRepo = workoutRepo,
            listener = listener
        )

        return LegacyImportEngine.ImportResult(LegacyImportEngine.ImportStatus.MERGED, target.workoutId)
    }

    private suspend fun recalculatePostMergeAnalytics(
        context: Context,
        target: MatchedWorkoutTarget,
        mergedSensors: Set<SensorType>,
        parsedWorkout: ParsedWorkoutData,
        rrWritten: Boolean,
        gpsAdded: Boolean,
        altitudeAdded: Boolean,
        distanceAdded: Boolean,
        mergeRepo: WorkoutSensorMergeRepository,
        workoutRepo: WorkoutRepository,
        @Suppress("UNUSED_PARAMETER") listener: LegacyImportEngine.ProgressListener?
    ) {
        val persistedStreams = if (gpsAdded || altitudeAdded || distanceAdded) {
            mergeRepo.readPersistedMergedTrackAndStreams(target.fileBaseName)
        } else {
            com.atrainingtracker.trainingtracker.repositories.PersistedMergedStreams(
                emptyList(), emptyList(), emptyList(), null, null, null
            )
        }

        var apex: LatLng? = null
        var maxDisp: Double? = null
        if (gpsAdded && persistedStreams.points.isNotEmpty()) {
            val start = persistedStreams.points.first()
            val end = persistedStreams.points.last()
            val clusterEngine = WorkoutClusterEngine.getInstance(context)
            val computedApex = clusterEngine.findApexFromPoints(start, persistedStreams.points, end)
            apex = computedApex
            maxDisp = clusterEngine.distanceBetween(start, computedApex).toDouble()
        }

        val effectiveMergedSensors = LinkedHashSet(mergedSensors)
        if (rrWritten) {
            // REQ-TRK-084.4 / Rule 52: record only RR_INTERVAL here; HrvPostWorkoutRecomputer
            // conditionally upserts HRV_ARTIFACT_RATE / HRV_RMSSD / HRV_DFA_A1 / HRV_SDNN strictly
            // when actually computed.
            effectiveMergedSensors.add(SensorType.RR_INTERVAL)
        }

        val encodedPolyline = mergeRepo.recomputeMergedSummaries(
            target = target,
            mergedSensors = effectiveMergedSensors,
            persistedStreams = persistedStreams,
            gpsAdded = gpsAdded,
            altitudeAdded = altitudeAdded,
            distanceAdded = distanceAdded,
            apex = apex,
            maxDisp = maxDisp
        )

        // Power & HR physiological metrics whenever POWER, HR, or SPEED_mps was merged
        if (SensorType.POWER in mergedSensors || SensorType.HR in mergedSensors || SensorType.SPEED_mps in mergedSensors) {
            recomputePowerAndHrPhysiology(context, target, parsedWorkout, workoutRepo)
        }

        // HRV post-workout recomputation when RR beats were newly persisted
        if (rrWritten) {
            try {
                HrvPostWorkoutRecomputer.recomputeWorkout(context, target.workoutId)
            } catch (t: Throwable) {
                Log.w(TAG, "HrvPostWorkoutRecomputer failed post-merge for workout ${target.workoutId}: ${t.message}")
            }
        }

        // GPS newly added: KnownLocations start recording + hit-count reconciliation + metadata-preserving cluster assignment
        if (gpsAdded && persistedStreams.points.isNotEmpty()) {
            val start = persistedStreams.points.first()
            val end = persistedStreams.points.last()
            try {
                val knownLocRepo = KnownLocationsRepository.getInstance(context)
                knownLocRepo.recordWorkoutStartSuspended(start, persistedStreams.startAltitude)
                knownLocRepo.reconcileHitCounts()
            } catch (t: Throwable) {
                Log.w(TAG, "KnownLocations update skipped/failed post-merge: ${t.message}")
            }

            if (target.clusterId <= 0L && apex != null) {
                val effectiveClusterDistance = when {
                    target.totalDistanceM > 0.0 -> target.totalDistanceM
                    persistedStreams.distances.isNotEmpty() -> persistedStreams.distances.last()
                    persistedStreams.points.size >= 2 -> WorkoutSensorMergeRepository.computeCumulativeDistanceMeters(persistedStreams.points)
                    else -> 0.0
                }
                val finiteAlts = persistedStreams.altitudes.filter { it.isFinite() }
                assignOrCreateClusterPreservingMetadata(
                    context = context,
                    target = target,
                    start = start,
                    end = end,
                    apex = apex,
                    points = persistedStreams.points,
                    totalDistance = effectiveClusterDistance,
                    minAltPos = persistedStreams.minAltPos,
                    maxAltPos = persistedStreams.maxAltPos,
                    minAltValue = finiteAlts.minOrNull(),
                    maxAltValue = finiteAlts.maxOrNull(),
                    polyline = encodedPolyline,
                    mergeRepo = mergeRepo
                )
            }
        }

        // Surgical local derived-file export invalidation (preserves STRAVA/COMMUNITY/UNWANTED & RAW_SENSOR)
        mergeRepo.invalidateDerivedFileExportsPreservingCommunityStatus(target.fileBaseName)

        // Reactive cache & downstream repository synchronization
        val batchContext = coroutineContext[BulkImportBatchContext]
        try {
            val app = (context.applicationContext as? Application) ?: (context as? Application)
            if (app != null) {
                val appWorkoutRepo = WorkoutRepository.getInstance(app)
                if (batchContext != null) {
                    if (gpsAdded || altitudeAdded) {
                        val persistedClimbIds = appWorkoutRepo.extractAndPersistClimbsWithoutRefresh(target.workoutId)
                        if (persistedClimbIds.isNotEmpty()) {
                            batchContext.markClimbsPersisted()
                        }
                    }
                } else {
                    if (gpsAdded || altitudeAdded) {
                        appWorkoutRepo.extractAndPersistClimbsFromWorkout(target.workoutId)
                    }
                    appWorkoutRepo.reloadWorkoutData(target.workoutId)
                    // Explicitly emit WorkoutMutationEvent.Finalized for PMC/AthleteProfile/MMP/SportingJourney/Equipment/SportType
                    appWorkoutRepo.notifyHistoricalPowerBenchmarksUpdated(target.workoutId)
                    if (gpsAdded) {
                        WorkoutClusterRepository.getInstance(app).refreshClusters()
                    }
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Post-merge reactive cache notification failed for workout ${target.workoutId}: ${t.message}")
        }
    }

    private fun recomputePowerAndHrPhysiology(
        context: Context,
        target: MatchedWorkoutTarget,
        parsedWorkout: ParsedWorkoutData,
        workoutRepo: WorkoutRepository
    ) {
        try {
            val samples = workoutRepo.getPowerSpeedHrSamples(target.fileBaseName)
            val powerSamples = samples.powerSamples
            val speedSamples = samples.speedSamples
            val hrSamples = samples.hrSamples
            if (powerSamples.isEmpty() && speedSamples.isEmpty() && hrSamples.isEmpty()) return

            val effectiveCp = SettingsDataStoreJavaHelper.getEffectiveCpWatts(context)
            val effectiveWPrimeKj = SettingsDataStoreJavaHelper.getEffectiveWPrimeKj(context).toDouble()
            if (effectiveCp != null && effectiveCp > 0 && effectiveWPrimeKj > 0.0 && powerSamples.any { it != null && it > 0.0 }) {
                val wPrimeSummary = PowerPhysiologyCalculator.computeWPrimeBalanceSeries(
                    powerSamplesWatts = powerSamples,
                    cpWatts = effectiveCp.toDouble(),
                    wPrimeKj = effectiveWPrimeKj
                )
                wPrimeSummary.minWPrimeBalKj?.let {
                    workoutRepo.updateExtremaValue(target.workoutId, SensorType.W_PRIME_BAL, ExtremaType.MIN, it, null)
                }
                wPrimeSummary.avgWPrimeBalKj?.let {
                    workoutRepo.updateExtremaValue(target.workoutId, SensorType.W_PRIME_BAL, ExtremaType.AVG, it, null)
                }
                wPrimeSummary.endWPrimeBalKj?.let {
                    workoutRepo.updateExtremaValue(target.workoutId, SensorType.W_PRIME_BAL, ExtremaType.END, it, null)
                }
            }

            val aerobicResult = PowerPhysiologyCalculator.computeAerobicEfficiencyAndDecoupling(
                powerSamplesWatts = powerSamples,
                speedSamplesMps = speedSamples,
                hrSamplesBpm = hrSamples,
                bSportType = target.bSportType
            )
            val targetSensor = if (aerobicResult.isPowerBased) SensorType.POWER else SensorType.SPEED_mps
            aerobicResult.efficiencyFactor?.let {
                workoutRepo.updateExtremaValue(target.workoutId, targetSensor, ExtremaType.EFFICIENCY_FACTOR, it, null)
            }
            aerobicResult.decouplingPct?.let {
                workoutRepo.updateExtremaValue(target.workoutId, targetSensor, ExtremaType.AEROBIC_DECOUPLING, it, null)
            }

            val workoutStartMs = target.timeStart?.let { WorkoutTimestampParser.parseIsoToEpochMillis(it) }
            val effectiveFtp = SettingsDataStoreJavaHelper.resolveEffectiveFtpAt(context, workoutStartMs)
            val effectiveWeightKg = SettingsDataStoreJavaHelper.resolveEffectiveWeightKgAt(context, workoutStartMs)
            val activeTime = if (target.activeTimeS > 0) target.activeTimeS else powerSamples.size
            val powerMetrics = PowerPhysiologyCalculator.computePowerTrainingMetrics(
                powerSamplesWatts = powerSamples,
                activeTimeSeconds = activeTime,
                ftpWatts = effectiveFtp?.toDouble(),
                athleteWeightKg = effectiveWeightKg.toDouble().takeIf { it > 0.0 },
                fallbackNpWatts = parsedWorkout.sessionNormalizedPowerWatts,
                fallbackIf = parsedWorkout.sessionIntensityFactor,
                fallbackTss = parsedWorkout.sessionTss,
                fallbackWorkKj = parsedWorkout.sessionWorkKj
            )
            powerMetrics.normalizedPowerWatts?.let { np ->
                workoutRepo.updateExtremaValue(target.workoutId, SensorType.NORMALIZED_POWER, ExtremaType.AVG, np, null)
                workoutRepo.updateExtremaValue(target.workoutId, SensorType.NORMALIZED_POWER, ExtremaType.END, np, null)
            }
            powerMetrics.intensityFactor?.let { ifVal ->
                workoutRepo.updateExtremaValue(target.workoutId, SensorType.INTENSITY_FACTOR, ExtremaType.AVG, ifVal, null)
                workoutRepo.updateExtremaValue(target.workoutId, SensorType.INTENSITY_FACTOR, ExtremaType.END, ifVal, null)
            }
            powerMetrics.tss?.let { tss ->
                workoutRepo.updateExtremaValue(target.workoutId, SensorType.TSS, ExtremaType.AVG, tss, null)
                workoutRepo.updateExtremaValue(target.workoutId, SensorType.TSS, ExtremaType.MAX, tss, null)
                workoutRepo.updateExtremaValue(target.workoutId, SensorType.TSS, ExtremaType.END, tss, null)
            }
            powerMetrics.workKj?.let { workKj ->
                workoutRepo.updateExtremaValue(target.workoutId, SensorType.WORK_KJ, ExtremaType.AVG, workKj, null)
                workoutRepo.updateExtremaValue(target.workoutId, SensorType.WORK_KJ, ExtremaType.MAX, workKj, null)
                workoutRepo.updateExtremaValue(target.workoutId, SensorType.WORK_KJ, ExtremaType.END, workKj, null)
            }
            powerMetrics.avgPowerToWeight?.let { avgWPerKg ->
                workoutRepo.updateExtremaValue(target.workoutId, SensorType.POWER_TO_WEIGHT, ExtremaType.AVG, avgWPerKg, null)
            }
            powerMetrics.maxPowerToWeight?.let { maxWPerKg ->
                workoutRepo.updateExtremaValue(target.workoutId, SensorType.POWER_TO_WEIGHT, ExtremaType.MAX, maxWPerKg, null)
            }

            val mmpPeaks = PowerPhysiologyCalculator.computeMmpPeakPowers(
                powerSamplesWatts = powerSamples,
                timestampsSec = samples.timestampsSec
            )
            if (mmpPeaks.isNotEmpty()) {
                for ((peakSensor, peakWatts) in mmpPeaks) {
                    workoutRepo.updateExtremaValue(target.workoutId, peakSensor, ExtremaType.MAX, peakWatts, null)
                }
                workoutRepo.addAccumulatedSensorTypes(target.workoutId, mmpPeaks.keys)
                workoutRepo.notifyHistoricalPowerBenchmarksUpdated(target.workoutId)
            }

            // REQ-DAT-053.7 (ATT-10641): Non-destructive Tier 1 hard outlier evaluation after sensor merge
            val avgHrBpm = hrSamples.mapNotNull { it?.takeIf { hr -> hr.isFinite() && hr > 0.0 } }
                .takeIf { it.isNotEmpty() }?.average()
            val hardOutlier = PowerOutlierClassifier.classifyHardOutlier(
                PowerOutlierInput(
                    powerSamplesWatts = powerSamples,
                    peak1mWatts = mmpPeaks[SensorType.POWER_PEAK_1M],
                    peak5mWatts = mmpPeaks[SensorType.POWER_PEAK_5M],
                    peak20mWatts = mmpPeaks[SensorType.POWER_PEAK_20M],
                    activeDurationSec = activeTime,
                    avgPowerWatts = powerMetrics.avgPowerWatts,
                    normalizedPowerWatts = powerMetrics.normalizedPowerWatts,
                    avgHrBpm = avgHrBpm,
                    precomputedPowerEf = if (aerobicResult.isPowerBased) aerobicResult.efficiencyFactor else null
                )
            )
            if (hardOutlier.isHardOutlier) {
                workoutRepo.applyHardPowerOutlierIfNotOverridden(target.workoutId)
            }

            val dynamics = PowerHrDynamicsCalculator.calculate(
                powerSamples = powerSamples,
                hrSamples = hrSamples,
                workoutId = target.workoutId
            )
            if (dynamics != null) {
                workoutRepo.saveCardioPowerDynamics(target.workoutId, dynamics)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Post-merge physiology recomputation failed for workout ${target.workoutId}: ${t.message}")
        }
    }

    private fun assignOrCreateClusterPreservingMetadata(
        context: Context,
        target: MatchedWorkoutTarget,
        start: LatLng,
        end: LatLng,
        apex: LatLng,
        points: List<LatLng>,
        totalDistance: Double,
        minAltPos: LatLng?,
        maxAltPos: LatLng?,
        minAltValue: Double?,
        maxAltValue: Double?,
        polyline: String?,
        mergeRepo: WorkoutSensorMergeRepository
    ) {
        try {
            val clusterEngine = WorkoutClusterEngine.getInstance(context)
            val candidateSports = if (target.bSportType != BSportType.UNKNOWN) {
                setOf(target.bSportType)
            } else {
                try {
                    val avgSpeed = if (target.activeTimeS > 0) totalDistance / target.activeTimeS else 0.0
                    EquipmentAndSportTypeDiscoveryManager.getInstance(context)
                        .getCandidateBSportTypes(BSportType.UNKNOWN, avgSpeed)
                } catch (_: Exception) {
                    emptySet()
                }
            }
            val matchingCluster = clusterEngine.suggestCluster(
                start = start,
                end = end,
                apex = apex,
                distance = totalDistance,
                workoutName = target.workoutName,
                candidateSportTypes = candidateSports,
                minAltPos = minAltPos,
                maxAltPos = maxAltPos,
                workoutPolyline = points,
                minAltValue = minAltValue,
                maxAltValue = maxAltValue
            )

            val assignedClusterId = if (matchingCluster != null) {
                clusterEngine.learnFromWorkout(
                    start, end, apex, totalDistance,
                    matchingCluster.name, target.sportId, matchingCluster.id,
                    minAltPos = minAltPos, maxAltPos = maxAltPos,
                    minAltValue = minAltValue, maxAltValue = maxAltValue
                )
                matchingCluster.id
            } else {
                val baseName = target.workoutName?.trim()
                    ?.takeIf { it.isNotEmpty() && it != target.fileBaseName }
                    ?: target.timeStart?.take(10)?.takeIf { it.isNotBlank() }
                    ?: target.fileBaseName.take(10).ifEmpty { "Workout" }
                val uniqueName = clusterEngine.findUniqueClusterName(baseName).ifEmpty { baseName }
                clusterEngine.learnFromWorkout(
                    start, end, apex, totalDistance,
                    uniqueName, target.sportId, -1L,
                    minAltPos = minAltPos, maxAltPos = maxAltPos,
                    minAltValue = minAltValue, maxAltValue = maxAltValue,
                    workoutPolyline = points
                )
            }

            if (assignedClusterId > 0L) {
                mergeRepo.assignClusterPreservingMetadata(target.workoutId, assignedClusterId, polyline)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Post-merge cluster assignment skipped/failed for workout ${target.workoutId}: ${t.message}")
        }
    }
}
