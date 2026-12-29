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

package com.atrainingtracker.trainingtracker.database

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteStatement
import android.util.Log
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.devices.BarometricAltitudeFilter
import com.atrainingtracker.banalservice.odometry.ExtendedRtsAltitudeSlopeSmoother
import com.atrainingtracker.banalservice.odometry.ExtendedRtsOdometrySmoother
import com.atrainingtracker.banalservice.odometry.PhoneCarriageMode
import com.atrainingtracker.banalservice.odometry.PhoneRawBaroSidecarExtractor
import com.atrainingtracker.banalservice.odometry.RawAltitudeSample
import com.atrainingtracker.banalservice.odometry.RawOdometrySample
import com.atrainingtracker.banalservice.odometry.RawSidecarPdrRtsRefiner
import com.atrainingtracker.banalservice.odometry.SmoothedAltitudeSlopePoint
import com.atrainingtracker.banalservice.odometry.SmoothedOdometryPoint
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.util.EnumUtils
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt
import com.atrainingtracker.database.inTransaction
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.database.hrv.HrvPostWorkoutRecomputer
import com.atrainingtracker.trainingtracker.routes.GeoUtils
import com.atrainingtracker.trainingtracker.util.StreamSummaryCalculator
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.max

/**
 * Post-workout Extended Rauch-Tung-Striebel (ERTS/RTS) recomputation engine (REQ-FIL-017.3, TST-FIL-017.3, ATT-7750).
 *
 * Ingests recorded trackpoints from `WorkoutSamples.db`, runs non-causal bidirectional 5-state unicycle
 * odometry smoothing and 3-state kinematic altitude & slope smoothing, and updates STRICTLY canonical
 * unsuffixed columns in a single atomic transaction.
 *
 * Invariant: Device-attributed columns (containing `" ("`) are never modified and remain 100% byte-for-byte identical.
 */
@Suppress("TooManyFunctions", "LongMethod", "CyclomaticComplexMethod", "NestedBlockDepth", "MagicNumber")
object ErtsPostWorkoutRecomputer {

    private const val TAG = "ErtsPostWorkoutRecomp"

    /**
     * Whitelist of canonical unsuffixed sensor columns eligible for post-workout ERTS update.
     */
    val ALLOWED_CANONICAL_COLUMNS: Set<String> = setOf(
        SensorType.LATITUDE.name,
        SensorType.LONGITUDE.name,
        SensorType.SPEED_mps.name,
        SensorType.PACE_spm.name,
        SensorType.DISTANCE_m.name,
        SensorType.DISTANCE_m_LAP.name,
        SensorType.BEARING.name,
        SensorType.ALTITUDE.name,
        SensorType.SLOPE.name,
        SensorType.VERTICAL_SPEED.name,
        SensorType.ASCENT.name,
        SensorType.DESCENT.name,
        SensorType.ACTIVITY_AND_CARRIAGE_MODE.name,
        SensorType.STEP_LENGTH.name,
        SensorType.VERTICAL_RATIO.name
    )

    private const val POLYLINE_SIMPLIFY_TOLERANCE_M = 10.0

    // 9-locale defaults for R.string.devices_altitude_from_pressure + ATT-5073 legacy names
    // (mirrors WorkoutSamplesDatabaseManager.resolveBarometricDeviceNames).
    private val BARO_DEVICE_NAME_TOKENS = listOf(
        "Altitude from Pressure", "Höhe aus Luftdruck", "Altitud por presión",
        "Altitude par pression", "Altitudine da pressione", "気圧からの高度",
        "Hoogte uit luchtdruk", "Wysokość z ciśnienia", "Altitude por pressão",
        "Barometer",
        "Air Pressure", "Luftdruck", "Presión Aire", "Pression Air",
        "Pressione Aria", "気圧", "Luchtdruk", "Ciśnienie pow.", "Pressão do Ar"
    )

    private fun isBarometricAltitudeColumn(colName: String): Boolean {
        if (!colName.startsWith("ALTITUDE (", ignoreCase = true)) return false
        if (colName.contains("DEM", ignoreCase = true) ||
            colName.contains("Topografische", ignoreCase = true) ||
            colName.contains("GPS", ignoreCase = true) ||
            colName.contains("Google Fused", ignoreCase = true) ||
            colName.contains("att_fused", ignoreCase = true)
        ) {
            return false
        }
        return BARO_DEVICE_NAME_TOKENS.any { token -> colName.contains(token, ignoreCase = true) }
    }

    internal fun isWheelSpeedColumn(colName: String, knownWheelDeviceNames: Set<String> = emptySet()): Boolean =
        ErtsFootPodOdometryHelper.isWheelSpeedColumn(colName, knownWheelDeviceNames)

    internal fun subsampleStream(values: List<Double>, stepSize: Int = WorkoutSummaries.ENCODING_STEP_SIZE): List<Double> {
        return StreamSummaryCalculator.subsampleStream(values, stepSize)
    }

    const val MAX_PLAUSIBLE_SPEED_MPS = 100.0 // 360 km/h
    const val MAX_PLAUSIBLE_WORKOUT_DISTANCE_M = 1_000_000.0 // 1,000 km
    const val MAX_DISTANCE_DIVERGENCE_FACTOR = 3.0
    const val MIN_DISTANCE_DIVERGENCE_FACTOR = 0.85
    const val MIN_RAW_DISTANCE_FOR_DIVERGENCE_CHECK_M = 500.0
    private const val MAX_ACTIVE_SAMPLE_GAP_SEC = 5.0
    private const val PAUSE_GAP_THRESHOLD_MS = 5_000L
    private const val PAUSE_TIME_TOTAL_GAP_SEC = 5L
    private const val PAUSE_TIME_DIFF_THRESHOLD_SEC = 2L
    internal const val MAX_CARRIAGE_BORROW_WINDOW_MS = 60_000L
    const val MIN_PLAUSIBLE_ALTITUDE_M = -1000.0
    const val MAX_PLAUSIBLE_ALTITUDE_M = 9000.0
    const val MAX_PLAUSIBLE_ASCENT_M = 20_000.0

    @Suppress("TooGenericExceptionCaught")
    suspend fun recomputeWorkout(context: Context, workoutId: Long): Boolean = withContext(Dispatchers.IO) {
        try {
            val summariesDbManager = WorkoutSummariesDatabaseManager.getInstance(context)
            val baseFileName = summariesDbManager.getBaseFileName(workoutId) ?: run {
                Log.w(TAG, "No base file name for workout $workoutId")
                return@withContext false
            }

            val samplesDbManager = WorkoutSamplesDatabaseManager.getInstance(context)
            if (!samplesDbManager.existsTable(baseFileName)) {
                Log.w(TAG, "Samples table for $baseFileName does not exist")
                return@withContext false
            }

            val samplesDb = samplesDbManager.database
            val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
            val sportType = resolveWorkoutBSportType(context, summariesDbManager, workoutId)

            val readResult = readWorkoutSamplesWithFootPodContext(
                context, samplesDb, tableName, sportType, workoutId, baseFileName
            )
            var rawRows = readResult.first
            val footPodPlans = readResult.second
            if (rawRows.isEmpty()) {
                Log.w(TAG, "No samples found in $tableName for workout $workoutId")
                return@withContext false
            }

            // 1. Run Raw-Sidecar Pocket-PDR + Huber-IRLS RTS or 5-State Odometry ERTS (REQ-FIL-084, REQ-FIL-086.3)
            val hasGpsData = rawRows.any { ExtendedRtsOdometrySmoother.hasValidGnssFix(it.latitude, it.longitude) }
            var odomRefinement = if (hasGpsData) {
                runOdometrySmoothing(context, baseFileName, rawRows, sportType)
            } else null
            var smoothedOdometry = odomRefinement?.points?.takeIf { it.isNotEmpty() }

            // 2. Run Kinematic Altitude & Slope ERTS Backward Smoother if altitude or reference present (REQ-FIL-033.3)
            val hasAltitudeData = rawRows.any { it.rawAltitude != null || it.referenceAltitude != null }
            var smoothedAltitude = if (hasAltitudeData) runAltitudeSmoothing(rawRows, smoothedOdometry) else null

            // 2b. Bounded Pass-2 foot-pod refinement re-syncing both odometry & altitude before commit (REQ-FIL-086.3)
            val pauseMask = BooleanArray(rawRows.size) { i -> isPauseBoundary(rawRows, i) }
            val pass2Rows = if (hasGpsData && footPodPlans.isNotEmpty()) {
                ErtsFootPodOdometryHelper.maybeBuildPass2Rows(
                    context, workoutId, footPodPlans, rawRows, smoothedOdometry, smoothedAltitude, pauseMask
                )
            } else null
            if (pass2Rows != null) {
                val p2Ref = runOdometrySmoothing(context, baseFileName, pass2Rows, sportType)
                val p2Odom = p2Ref.points.takeIf { it.isNotEmpty() }
                val p2Alt = if (hasAltitudeData) runAltitudeSmoothing(pass2Rows, p2Odom) else null
                if (isSmoothedOutputSane(pass2Rows, p2Odom, p2Alt, p2Ref)) {
                    rawRows = pass2Rows; odomRefinement = p2Ref; smoothedOdometry = p2Odom; smoothedAltitude = p2Alt
                }
            }

            if (smoothedOdometry == null && smoothedAltitude == null) {
                Log.i(TAG, "Neither GPS nor Altitude data present to smooth for workout $workoutId")
                return@withContext false
            }

            // REQ-FIL-019.4: Output Sanity Guard before modifying SQLite
            if (!isSmoothedOutputSane(rawRows, smoothedOdometry, smoothedAltitude, odomRefinement)) {
                Log.e(
                    TAG,
                    "ERTS smoothed output failed sanity check for workout $workoutId; aborting recomputation and preserving live data"
                )
                return@withContext false
            }

            // 3. Prepare post-ERTS RD plan & update WorkoutSamples.db atomically (REQ-FIL-017.3, REQ-FIL-075.3)
            val rdPlan = ErtsRunningDynamicsRecomputer.preparePlan(
                samplesDb, tableName, sportType, rawRows, smoothedOdometry, pauseMask
            )
            val updated = updateSamplesDatabase(
                samplesDb, tableName, rawRows, smoothedOdometry, smoothedAltitude, rdPlan
            )
            if (!updated) {
                Log.w(TAG, "Failed to update samples table for workout $workoutId")
                return@withContext false
            }

            // 4. Update WorkoutSummaries.db (streams, polyline, total distance, ascent, extrema) & Laps.db
            updateWorkoutSummaries(context, workoutId, rawRows, smoothedOdometry, smoothedAltitude, rdPlan)

            // 5. Fault-isolated post-workout ERTS foot pod calibration (REQ-SEN-044.2)
            FootPodPostWorkoutCalibrator.calibratePostWorkoutSafely(
                context, workoutId, samplesDb, tableName, rawRows, smoothedOdometry, smoothedAltitude, pauseMask
            )

            // 6. Fault-isolated post-workout ERTS wheel circumference calibration (REQ-SEN-049.2)
            WheelCircumferencePostWorkoutCalibrator.calibratePostWorkoutSafely(
                context, workoutId, samplesDb, tableName, rawRows, smoothedOdometry, smoothedAltitude, pauseMask
            )

            Log.i(TAG, "Successfully completed ERTS post-workout recomputation for workout $workoutId ($baseFileName)")
            return@withContext true
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.e(TAG, "Error during ERTS post-workout recomputation for workout $workoutId", e)
            return@withContext false
        }
    }

    /**
     * Safely parses a persisted [WorkoutSummaries.B_SPORT] string via [EnumUtils.safeValueOfOrNull]
     * (`REQ-FIL-055.1`, `ATT-9748`).
     */
    internal fun parseBSportType(raw: String?): BSportType? {
        val normalized = raw?.trim()?.takeIf { it.isNotEmpty() }?.uppercase(Locale.US) ?: return null
        return EnumUtils.safeValueOfOrNull(BSportType::class.java, normalized, TAG)
    }

    /**
     * Resolves the workout's authoritative [BSportType] from [WorkoutSummaries.B_SPORT] with fallback
     * to [SportTypeDatabaseManager.getBSportType] via [WorkoutSummaries.SPORT_ID] (`REQ-FIL-055.1`).
     */
    internal fun resolveWorkoutBSportType(
        context: Context,
        summariesDbManager: WorkoutSummariesDatabaseManager,
        workoutId: Long
    ): BSportType {
        val parsed = parseBSportType(summariesDbManager.getString(workoutId, WorkoutSummaries.B_SPORT))
        if (parsed == BSportType.RUN || parsed == BSportType.BIKE) {
            return parsed
        }
        val sportId = summariesDbManager.getLong(workoutId, WorkoutSummaries.SPORT_ID)
        if (sportId != null && sportId > 0L) {
            val fromSportType = runCatching {
                SportTypeDatabaseManager.getInstance(context).getBSportType(sportId)
            }.getOrNull()
            if (fromSportType == BSportType.RUN || fromSportType == BSportType.BIKE) {
                return fromSportType
            }
        }
        return parsed ?: BSportType.UNKNOWN
    }

    private fun readWorkoutSamplesWithFootPodContext(
        context: Context,
        db: SQLiteDatabase,
        tableName: String,
        sportType: BSportType = BSportType.UNKNOWN,
        workoutId: Long = -1L,
        baseFileName: String? = null
    ): Pair<List<RawSampleRow>, List<ErtsFootPodOdometryHelper.FootPodDeviceCalibrationPlan>> {
        val result = mutableListOf<RawSampleRow>()
        var hasExplicitDemColumn = false
        var baroAltIdx = -1
        var hasAttFused = false
        var rawGnssCapture: ErtsFootPodOdometryHelper.RawGnssColumnsCapture? = null
        var wheelCapture: ErtsFootPodOdometryHelper.WheelColumnsCapture? = null
        var footPodCaptures: List<ErtsFootPodOdometryHelper.FootPodDeviceCapture> = emptyList()
        val parsedWallTsList = mutableListOf<Long?>()
        val timeTotalSecList = mutableListOf<Long?>()
        val timeActiveSecList = mutableListOf<Long?>()
        // Pre-resolve wheel/foot-pod metadata before opening WorkoutSamples.db cursor (REQ-STB-060.4.3)
        val knownWheelNames = ErtsFootPodOdometryHelper.resolveKnownWheelDeviceNames(context)
        val preResolvedFootPods = ErtsFootPodOdometryHelper.resolveFootPodDevicesForWorkout(
            context, workoutId, sportType
        )
        db.query(tableName, null, null, null, null, null, "${WorkoutSamplesDbHelper.C_ID} ASC").use { cursor ->
            val colNames = cursor.columnNames.toSet()
            val idIdx = cursor.getColumnIndexOrThrow(WorkoutSamplesDbHelper.C_ID)
            val timeIdx = cursor.getColumnIndexOrThrow(WorkoutSamplesDbHelper.TIME)

            val latIdx = cursor.getColumnIndex(SensorType.LATITUDE.name)
            val lonIdx = cursor.getColumnIndex(SensorType.LONGITUDE.name)
            val speedIdx = cursor.getColumnIndex(SensorType.SPEED_mps.name)
            val bearingIdx = cursor.getColumnIndex(SensorType.BEARING.name)
            val accIdx = cursor.getColumnIndex(SensorType.ACCURACY.name)
            val yawRateIdx = cursor.getColumnIndex(SensorType.WORLD_YAW_RATE_radps.name)
            val carriageModeIdx = cursor.getColumnIndex(SensorType.ACTIVITY_AND_CARRIAGE_MODE.name)
            val altIdx = cursor.getColumnIndex(SensorType.ALTITUDE.name)
            val distIdx = cursor.getColumnIndex(SensorType.DISTANCE_m.name)
            val lapNrIdx = cursor.getColumnIndex(SensorType.LAP_NR.name)
            val timeTotalIdx = cursor.getColumnIndex(SensorType.TIME_TOTAL.name)
            val timeActiveIdx = cursor.getColumnIndex(SensorType.TIME_ACTIVE.name)

            // Look for raw 9-locale barometer altitude column for slew/median pre-filtering (REQ-FIL-027.5)
            val baroAltColName = colNames.firstOrNull { isBarometricAltitudeColumn(it) }
            baroAltIdx = if (baroAltColName != null) cursor.getColumnIndex(baroAltColName) else -1

            // Look for reference altitude (DEM / GPS altitude device column)
            val demColName = colNames.firstOrNull { it.contains("DEM", ignoreCase = true) || it.contains("Topografische", ignoreCase = true) }
            val demIdx = if (demColName != null) cursor.getColumnIndex(demColName) else -1
            hasExplicitDemColumn = demIdx >= 0

            val gpsAltColName = colNames.firstOrNull { it.startsWith("ALTITUDE (GPS", ignoreCase = true) }
            val gpsAltIdx = if (gpsAltColName != null) cursor.getColumnIndex(gpsAltColName) else -1

            // Discover raw GNSS, wheel & BSportType.RUN foot-pod columns without nested cross-DB reads
            hasAttFused = ErtsFootPodOdometryHelper.hasAttFusedColumns(colNames)
            val localRawGnss = ErtsFootPodOdometryHelper.discoverRawGnssColumns(colNames, cursor)
            val localWheel = ErtsFootPodOdometryHelper.discoverWheelColumns(
                context, colNames, cursor, knownWheelNames
            )
            val localFootPods = ErtsFootPodOdometryHelper.discoverFootPodColumns(
                context, workoutId, sportType, localWheel.isNotEmpty, colNames, cursor, preResolvedFootPods
            )
            rawGnssCapture = localRawGnss
            wheelCapture = localWheel
            footPodCaptures = localFootPods

            while (cursor.moveToNext()) {
                val rowId = cursor.getLong(idIdx)
                val timeStr = cursor.getString(timeIdx)
                val parsedTs = parseTimestampMs(timeStr)
                val timeTotalSec = if (timeTotalIdx >= 0 && !cursor.isNull(timeTotalIdx)) {
                    cursor.getLong(timeTotalIdx)
                } else null
                val timeActiveSec = if (timeActiveIdx >= 0 && !cursor.isNull(timeActiveIdx)) {
                    cursor.getLong(timeActiveIdx)
                } else null
                parsedWallTsList.add(parsedTs)
                timeTotalSecList.add(timeTotalSec)
                timeActiveSecList.add(timeActiveSec)

                val lat = readFiniteDouble(cursor, latIdx)
                val lon = readFiniteDouble(cursor, lonIdx)
                val speed = readFiniteDouble(cursor, speedIdx)
                val bearing = readFiniteDouble(cursor, bearingIdx)
                val acc = readFiniteDouble(cursor, accIdx)
                val yawRate = readFiniteDouble(cursor, yawRateIdx)
                val recordedCarriageMode = if (carriageModeIdx >= 0 && !cursor.isNull(carriageModeIdx)) {
                    PhoneCarriageMode.fromCode(cursor.getInt(carriageModeIdx))
                } else null
                val rawBaroAlt = readFiniteDouble(cursor, baroAltIdx)
                val canonicalAlt = readFiniteDouble(cursor, altIdx)
                val rawDist = readFiniteDouble(cursor, distIdx)
                val lapNr = if (lapNrIdx >= 0 && !cursor.isNull(lapNrIdx)) cursor.getLong(lapNrIdx) else null

                val hasDemRef = demIdx >= 0 && !cursor.isNull(demIdx)
                val refAlt = when {
                    hasDemRef -> cursor.getDouble(demIdx).takeIf { it.isFinite() }
                    gpsAltIdx >= 0 && !cursor.isNull(gpsAltIdx) -> cursor.getDouble(gpsAltIdx).takeIf { it.isFinite() }
                    else -> null
                }

                localRawGnss.captureRow(cursor)
                localWheel.captureRow(cursor)
                localFootPods.forEach { it.captureRow(cursor) }

                result.add(
                    RawSampleRow(
                        rowId = rowId, timestampMs = 0L, latitude = lat, longitude = lon, speedMps = speed,
                        bearingDeg = bearing, accuracyM = acc, yawRateRadPerSec = yawRate, rawAltitude = canonicalAlt,
                        referenceAltitude = refAlt, referenceIsGps = !hasDemRef && refAlt != null,
                        wheelSpeedMps = null, rawDistanceM = rawDist, lapNr = lapNr,
                        recordedCarriageMode = recordedCarriageMode, rawBaroAltitude = rawBaroAlt,
                        hasCanonicalGnssFix = ExtendedRtsOdometrySmoother.hasValidGnssFix(lat, lon)
                    )
                )
            }
        }
        // Prefer raw GNSS (GPS -> Google Fused) over ATT Fused / external-speed canonical cols (REQ-FIL-088.3)
        rawGnssCapture?.applyToRows(
            result,
            useRawPosition = hasAttFused,
            useRawSpeed = hasAttFused || (wheelCapture?.isNotEmpty == true) || footPodCaptures.isNotEmpty()
        )
        // Reconstruct beat-immune monotonic 1-Hz timestamps & pause boundaries strictly after cursor close
        val timing = reconstructTimingWithPauses(parsedWallTsList, timeTotalSecList, timeActiveSecList)
        val gnssSpds = DoubleArray(result.size) { result[it].speedMps ?: Double.NaN }
        val wheelAgg = wheelCapture?.aggregate(timing.timestampsMs, gnssSpds, timing.pauseGapMask)
        val podPass1 = ErtsFootPodOdometryHelper.buildPass1FootPodAggregation(
            context, workoutId, footPodCaptures, timing.timestampsMs, gnssSpds, timing.pauseGapMask
        )
        val footPodPlans = podPass1.plans
        val sidecarBaro = if (baroAltIdx < 0 && !baseFileName.isNullOrBlank()) {
            PhoneRawBaroSidecarExtractor.extract1HzMedianBaroAltitude(context, baseFileName, timing.timestampsMs)
        } else {
            null
        }
        val usedSidecarRawBaro = sidecarBaro != null
        ErtsFootPodOdometryHelper.applyTimingAndExternalSensors(
            result, timing, parsedWallTsList, wheelAgg, podPass1, sidecarBaro
        )
        if (!hasExplicitDemColumn && result.isNotEmpty()) {
            val offlineRef = ErtsDemReferenceResolver.resolveOfflineDemAndKnownLocationReferences(
                context, result.map { it.latitude }, result.map { it.longitude }, result.map { it.accuracyM }
            )
            for (i in result.indices) if (offlineRef.elevations[i].isFinite()) {
                result[i] = result[i].copy(
                    referenceAltitude = offlineRef.elevations[i], referenceIsGps = false,
                    referenceIsKnownLocation = offlineRef.isKnownLocationMask[i]
                )
            }
        }
        return resolveCarriageModesAndFilterBaro(result, sportType, usedSidecarRawBaro) to footPodPlans
    }

    private fun readFiniteDouble(cursor: Cursor, idx: Int): Double? =
        if (idx >= 0 && !cursor.isNull(idx)) cursor.getDouble(idx).takeIf { it.isFinite() } else null

    internal data class ReconstructedTiming(
        val timestampsMs: LongArray,
        val pauseGapMask: BooleanArray
    )

    private fun isPauseBoundary(rows: List<RawSampleRow>, idx: Int): Boolean {
        return idx > 0 && (
            rows[idx].isPauseGap ||
                ExtendedRtsOdometrySmoother.isTimestampPauseGap(rows[idx - 1].timestampMs, rows[idx].timestampMs)
            )
    }

    /**
     * Reconstructs monotonic 1-Hz sample timestamps in milliseconds from `(parsedWallTsMs, timeTotalSec)`
     * pairs without ratcheting on asynchronous `ClockDevice`/`TrackerService` `TIME_TOTAL` `{0, 2}`
     * clock-beat pairs in any ordering, while preserving genuine `> 5 s` wall-clock or `TIME_TOTAL`
     * pauses and `<= 6 s` SQLite batch-flush stalls (`REQ-FIL-027.1`, `REQ-FIL-032.1`).
     */
    internal fun reconstructTimestamps(
        samples: List<Pair<Long?, Long?>>,
        fallbackStartMs: Long = System.currentTimeMillis()
    ): LongArray {
        return reconstructTimingWithPauses(
            parsedWallTsMs = samples.map { it.first },
            timeTotalSecs = samples.map { it.second },
            timeActiveSecs = emptyList(),
            fallbackStartMs = fallbackStartMs
        ).timestampsMs
    }

    /**
     * Reconstructs monotonic 1-Hz timestamps alongside an authoritative [ReconstructedTiming.pauseGapMask]
     * detecting `> 5 s` wall-clock/`TIME_TOTAL` pauses AND short auto-pauses (`>= 3 s`) where paired
     * `TIME_TOTAL` advances more than `2 s` ahead of `TIME_ACTIVE` with missing rows (`REQ-FIL-045.1`).
     */
    internal fun reconstructTimingWithPauses(
        parsedWallTsMs: List<Long?>,
        timeTotalSecs: List<Long?>,
        timeActiveSecs: List<Long?>,
        fallbackStartMs: Long = System.currentTimeMillis()
    ): ReconstructedTiming {
        val n = parsedWallTsMs.size
        val result = LongArray(n)
        val pauseGapMask = BooleanArray(n)
        var prevTs = 0L
        var prevTimeTotalSec: Long? = null
        var prevTimeTotalIdx = -1
        var prevPairTotalSec: Long? = null
        var prevPairActiveSec: Long? = null
        var prevPairIdx = -1

        for (i in 0 until n) {
            val parsedTs = parsedWallTsMs[i]
            val timeTotalSec = timeTotalSecs.getOrNull(i)
            val timeActiveSec = timeActiveSecs.getOrNull(i)
            val ts: Long
            if (i == 0) {
                ts = parsedTs ?: fallbackStartMs
                pauseGapMask[0] = false
            } else {
                val oneHzTs = prevTs + 1000L
                val wallPauseTs = if (
                    parsedTs != null &&
                    parsedTs > oneHzTs &&
                    oneHzTs <= Long.MAX_VALUE - PAUSE_GAP_THRESHOLD_MS &&
                    parsedTs > oneHzTs + PAUSE_GAP_THRESHOLD_MS
                ) {
                    parsedTs
                } else {
                    null
                }
                val timeTotalPauseTs = if (timeTotalSec != null && prevTimeTotalSec != null) {
                    val extraGapSec = (timeTotalSec - prevTimeTotalSec) - (i - prevTimeTotalIdx).toLong()
                    if (extraGapSec >= PAUSE_TIME_TOTAL_GAP_SEC) {
                        oneHzTs + extraGapSec * 1000L
                    } else {
                        null
                    }
                } else {
                    null
                }
                val timeActivePauseTs = if (
                    timeTotalSec != null &&
                    timeActiveSec != null &&
                    prevPairTotalSec != null &&
                    prevPairActiveSec != null
                ) {
                    val deltaTotal = timeTotalSec - prevPairTotalSec
                    val deltaActive = timeActiveSec - prevPairActiveSec
                    val pauseDiffSec = deltaTotal - deltaActive
                    val extraPairGapSec = deltaTotal - (i - prevPairIdx).toLong()
                    if (
                        deltaTotal > 0L &&
                        deltaActive >= 0L &&
                        pauseDiffSec > PAUSE_TIME_DIFF_THRESHOLD_SEC &&
                        extraPairGapSec >= PAUSE_TIME_DIFF_THRESHOLD_SEC
                    ) {
                        oneHzTs + extraPairGapSec * 1000L
                    } else {
                        null
                    }
                } else {
                    null
                }

                var resolvedPauseTs: Long? = null
                if (wallPauseTs != null) resolvedPauseTs = wallPauseTs
                if (timeTotalPauseTs != null) {
                    resolvedPauseTs = if (resolvedPauseTs != null) max(resolvedPauseTs, timeTotalPauseTs) else timeTotalPauseTs
                }
                if (timeActivePauseTs != null) {
                    resolvedPauseTs = if (resolvedPauseTs != null) max(resolvedPauseTs, timeActivePauseTs) else timeActivePauseTs
                }
                ts = resolvedPauseTs ?: oneHzTs
                pauseGapMask[i] = resolvedPauseTs != null ||
                    ExtendedRtsOdometrySmoother.isTimestampPauseGap(prevTs, ts)
            }

            result[i] = ts
            prevTs = ts
            if (timeTotalSec != null) {
                prevTimeTotalSec = timeTotalSec
                prevTimeTotalIdx = i
            } else if (i > 0 && ts > result[i - 1] + 1000L) {
                // Re-anchor TIME_TOTAL reference after a wall-clock pause on a null TIME_TOTAL row
                prevTimeTotalSec = null
                prevTimeTotalIdx = -1
            }
            if (timeTotalSec != null && timeActiveSec != null) {
                prevPairTotalSec = timeTotalSec
                prevPairActiveSec = timeActiveSec
                prevPairIdx = i
            } else if (pauseGapMask[i]) {
                // Re-anchor paired TIME_TOTAL/TIME_ACTIVE reference across any pause landing on a null row
                prevPairTotalSec = null
                prevPairActiveSec = null
                prevPairIdx = -1
            }
        }
        return ReconstructedTiming(result, pauseGapMask)
    }

    /**
     * Resolves recorded 1-Hz [PhoneCarriageMode] entries (falling back to sport-aware deterministic
     * 1-Hz kinematic/barometric inference and pause-bounded adjacent persisted-mode borrowing on
     * missing/`UNKNOWN` rows) and pre-filters raw barometer columns using each epoch's adaptive
     * median/slew parameters (`REQ-FIL-028.4`, `REQ-FIL-045.1`, `REQ-FIL-055.2`).
     */
    internal fun resolveCarriageModesAndFilterBaro(
        rows: List<RawSampleRow>,
        sportType: BSportType = BSportType.UNKNOWN,
        usedSidecarRawBaro: Boolean = false
    ): List<RawSampleRow> {
        if (rows.isEmpty()) return rows
        // Strip MSL rawAltitude when sidecar ISA baro is authoritative so isolated missing-baro gap rows
        // never mix MSL (~438 m) with ISA (~497 m) in either filtering or inferLegacyCarriageModeAt (REQ-FIL-093.2).
        val inputRows = if (usedSidecarRawBaro) rows.map { it.copy(rawAltitude = null) } else rows
        val (compensatedBaro, resetStepIndices) = detectAndCompensateBaroResetSteps(inputRows)
        val hasPersistedModes = inputRows.any {
            it.recordedCarriageMode != null && it.recordedCarriageMode != PhoneCarriageMode.UNKNOWN
        }
        val baroFilter = BarometricAltitudeFilter()
        val n = inputRows.size
        val resolved = ArrayList<RawSampleRow>(n)
        for (i in 0 until n) {
            val row = inputRows[i]
            if (isPauseBoundary(inputRows, i)) {
                // Reset median/slew buffer across pause boundaries so pre-pause pressure never smears into resume
                baroFilter.reset()
            }
            val mode = row.recordedCarriageMode?.takeIf { it != PhoneCarriageMode.UNKNOWN }
                ?: inferLegacyCarriageModeAt(inputRows, i, sportType, hasPersistedModes)
            val epochSpeedMps = row.wheelSpeedMps?.takeIf { it.isFinite() && it >= 0.0 }
                ?: row.speedMps?.takeIf { it.isFinite() && it >= 0.0 }
                ?: 0.0
            val baroInput = compensatedBaro[i]
            val filteredAlt = when {
                baroInput != null -> {
                    baroFilter.setFilterParameters(mode.profile.baroMaxSlewRateMps, mode.profile.baroMedianWindowSize)
                    baroFilter.filterSlewOnly(baroInput, row.timestampMs, epochSpeedMps).takeIf { it.isFinite() }
                }
                else -> row.rawAltitude
            }
            resolved.add(
                row.copy(
                    rawAltitude = filteredAlt,
                    effectiveCarriageMode = mode,
                    baroResetStep = resetStepIndices.contains(i)
                )
            )
        }
        return resolved
    }

    /**
     * Detects sustained barometer reset/calibration steps (e.g., `+20.2 m` after mid-workout crash
     * recovery) on raw un-slewed barometer readings independently per pause-delimited active segment
     * BEFORE [BarometricAltitudeFilter.filterSlewOnly] can smear the step (`REQ-STB-025.4`, `REQ-FIL-045.1`).
     *
     * Distinguishes sustained steps (`>= 3` shifted post-step samples) from transient 1–2 sample
     * pocket-compression pulses (`REQ-TRK-057.1`) and genuine alpine climbs (`REQ-FIL-033.2`), while
     * preventing null-baro pause masking, cross-pause medians, and cross-pause `cumulativeShift` leakage.
     */
    internal fun detectAndCompensateBaroResetSteps(
        rows: List<RawSampleRow>
    ): Pair<List<Double?>, Set<Int>> {
        val compensated = rows.map { it.rawBaroAltitude }.toMutableList()
        val resetIndices = mutableSetOf<Int>()
        val n = rows.size
        var segStart = 0

        while (segStart < n) {
            var segEnd = segStart + 1
            while (segEnd < n && !isPauseBoundary(rows, segEnd)) {
                segEnd++
            }
            val validIndices = (segStart until segEnd).filter { rows[it].rawBaroAltitude?.isFinite() == true }
            if (validIndices.size >= 4) {
                var cumulativeShift = 0.0
                for (pos in 1 until validIndices.size) {
                    val prevIdx = validIndices[pos - 1]
                    val currIdx = validIndices[pos]
                    val prevRaw = rows[prevIdx].rawBaroAltitude!!
                    val currRaw = rows[currIdx].rawBaroAltitude!!

                    val dtSec = max(1.0, (rows[currIdx].timestampMs - rows[prevIdx].timestampMs) / 1000.0)
                    val vPrev = rows[prevIdx].wheelSpeedMps?.takeIf { it.isFinite() && it >= 0.0 }
                        ?: rows[prevIdx].speedMps?.takeIf { it.isFinite() && it >= 0.0 }
                        ?: 0.0
                    val vCurr = rows[currIdx].wheelSpeedMps?.takeIf { it.isFinite() && it >= 0.0 }
                        ?: rows[currIdx].speedMps?.takeIf { it.isFinite() && it >= 0.0 }
                        ?: 0.0
                    val refSpeed = max(max(vPrev, vCurr), 2.0)
                    val stepThresholdM = max(
                        ExtendedRtsAltitudeSlopeSmoother.BARO_RESET_STEP_MIN_M,
                        ExtendedRtsAltitudeSlopeSmoother.MAX_PHYSICAL_SLOPE * refSpeed * min(dtSec, 15.0) + 3.0
                    )

                    val jump = currRaw - prevRaw
                    if (abs(jump) >= stepThresholdM) {
                        val preStart = max(0, pos - 5)
                        val preVals = (preStart until pos).map { rows[validIndices[it]].rawBaroAltitude!! }.sorted()
                        val preMedian = (preVals[(preVals.size - 1) / 2] + preVals[preVals.size / 2]) / 2.0
                        val preStableCount = preVals.count { abs(it - preMedian) <= 0.5 * stepThresholdM }
                        val preBaselineStable = preStableCount >= min(3, preVals.size) &&
                            abs(prevRaw - preMedian) <= 0.5 * stepThresholdM

                        val postEnd = min(validIndices.size, pos + 4)
                        if (preBaselineStable && postEnd - pos >= 3) {
                            val postVals = (pos until postEnd).map { rows[validIndices[it]].rawBaroAltitude!! }
                            val sortedPost = postVals.sorted()
                            val postMedian = (sortedPost[(sortedPost.size - 1) / 2] + sortedPost[sortedPost.size / 2]) / 2.0
                            val stepOffset = postMedian - preMedian

                            val sustainedCount = postVals.count { v ->
                                (v - preMedian) * stepOffset > 0.0 && abs(v - preMedian) >= 0.5 * abs(stepOffset)
                            }
                            if (abs(stepOffset) >= stepThresholdM && stepOffset * jump > 0.0 && sustainedCount >= 3) {
                                cumulativeShift += stepOffset
                                resetIndices.add(currIdx)
                                Log.i(
                                    TAG,
                                    "Compensated sustained barometric reset step of ${"%.2f".format(Locale.US, stepOffset)} m " +
                                        "at row=${rows[currIdx].rowId} (dt=${"%.1f".format(Locale.US, dtSec)} s)"
                                )
                            }
                        }
                    }
                    compensated[currIdx] = currRaw - cumulativeShift
                }
            }
            segStart = segEnd
        }
        return compensated to resetIndices
    }

    private fun isBorrowableCarriageMode(mode: PhoneCarriageMode, sportType: BSportType): Boolean = when (sportType) {
        BSportType.RUN -> mode.isRunningMode() || mode == PhoneCarriageMode.WALKING_TRANSITION
        BSportType.BIKE -> mode.isCyclingMode()
        BSportType.UNKNOWN, BSportType.CONFLICT -> mode.isRunningMode() || mode.isCyclingMode()
    }

    private fun findNearestPersistedCarriageMode(
        rows: List<RawSampleRow>,
        idx: Int,
        sportType: BSportType
    ): PhoneCarriageMode? {
        val rowTs = rows[idx].timestampMs
        var backMode: PhoneCarriageMode? = null
        var backDt = Long.MAX_VALUE
        for (j in idx - 1 downTo 0) {
            if (isPauseBoundary(rows, j + 1)) break
            val dt = abs(rowTs - rows[j].timestampMs)
            if (dt > MAX_CARRIAGE_BORROW_WINDOW_MS) break
            val candidate = rows[j].recordedCarriageMode
                ?.takeIf { it != PhoneCarriageMode.UNKNOWN && isBorrowableCarriageMode(it, sportType) }
            if (candidate != null) {
                backMode = candidate
                backDt = dt
                break
            }
        }
        var fwdMode: PhoneCarriageMode? = null
        var fwdDt = Long.MAX_VALUE
        for (j in idx + 1 until rows.size) {
            if (isPauseBoundary(rows, j)) break
            val dt = abs(rows[j].timestampMs - rowTs)
            if (dt > MAX_CARRIAGE_BORROW_WINDOW_MS) break
            val candidate = rows[j].recordedCarriageMode
                ?.takeIf { it != PhoneCarriageMode.UNKNOWN && isBorrowableCarriageMode(it, sportType) }
            if (candidate != null) {
                fwdMode = candidate
                fwdDt = dt
                break
            }
        }
        return when {
            backMode == null -> fwdMode
            fwdMode == null -> backMode
            fwdDt < backDt -> fwdMode
            backDt < fwdDt -> backMode
            sportType == BSportType.RUN && !backMode.isRunningMode() && fwdMode.isRunningMode() -> fwdMode
            else -> backMode
        }
    }

    /**
     * Infers a sport-aware fallback [PhoneCarriageMode] for rows missing persisted carriage telemetry
     * (`REQ-FIL-028.4`, `REQ-FIL-055.2`). Never infers `BIKE_*` modes for [BSportType.RUN].
     */
    internal fun inferLegacyCarriageModeAt(
        rows: List<RawSampleRow>,
        idx: Int,
        sportType: BSportType = BSportType.UNKNOWN,
        hasPersistedModes: Boolean = true
    ): PhoneCarriageMode {
        if (idx !in rows.indices) return PhoneCarriageMode.UNKNOWN
        val row = rows[idx]
        val speed = row.speedMps?.takeIf { it.isFinite() }
        val wheel = row.wheelSpeedMps?.takeIf { it.isFinite() }

        if (speed != null && speed <= 0.05 && (wheel == null || wheel <= 0.05)) {
            return PhoneCarriageMode.STATIONARY
        }

        var lo = idx
        while (lo > max(0, idx - 3) && !isPauseBoundary(rows, lo)) {
            lo--
        }
        var hi = idx
        while (hi < min(rows.size - 1, idx + 3) && !isPauseBoundary(rows, hi + 1)) {
            hi++
        }
        var yawSumSq = 0.0
        var yawCount = 0
        val baros = mutableListOf<Pair<Long, Double>>()
        for (j in lo..hi) {
            if (abs(rows[j].timestampMs - row.timestampMs) > 4_000L) continue
            val y = rows[j].yawRateRadPerSec
            if (y != null && y.isFinite()) {
                yawSumSq += y * y
                yawCount++
            }
            val b = rows[j].rawBaroAltitude ?: rows[j].rawAltitude
            if (b != null && b.isFinite()) {
                baros.add(rows[j].timestampMs to b)
            }
        }
        val yawRms = if (yawCount > 0) sqrt(yawSumSq / yawCount) else null
        var baroSecondDiffSq = 0.0
        var baroDiffCount = 0
        for (k in 2 until baros.size) {
            val dt1 = (baros[k - 1].first - baros[k - 2].first) / 1000.0
            val dt2 = (baros[k].first - baros[k - 1].first) / 1000.0
            if (dt1 in 0.5..3.0 && dt2 in 0.5..3.0) {
                val vz1 = (baros[k - 1].second - baros[k - 2].second) / dt1
                val vz2 = (baros[k].second - baros[k - 1].second) / dt2
                val d2 = vz2 - vz1
                baroSecondDiffSq += d2 * d2
                baroDiffCount++
            }
        }
        val baroJitterRms = if (baroDiffCount > 0) sqrt(baroSecondDiffSq / baroDiffCount) else null

        if (wheel == null && speed != null && speed in 0.35..2.05 &&
            (yawRms == null || yawRms in 0.08..0.45) && (baroJitterRms == null || baroJitterRms < 0.65)
        ) {
            return PhoneCarriageMode.WALKING_TRANSITION
        }

        if (sportType == BSportType.RUN) {
            if (speed != null && speed > 2.05) {
                val borrowed = if (hasPersistedModes) findNearestPersistedCarriageMode(rows, idx, sportType) else null
                return borrowed ?: PhoneCarriageMode.RUN_WAIST_HIP
            }
            return PhoneCarriageMode.UNKNOWN
        }

        val isMovingCycling = (wheel != null && wheel > 0.5) || (speed != null && speed > 2.2)
        if (isMovingCycling) {
            val borrowed = if (hasPersistedModes) findNearestPersistedCarriageMode(rows, idx, sportType) else null
            if (borrowed != null) return borrowed
            if ((yawRms != null && yawRms >= 0.35) || (baroJitterRms != null && baroJitterRms >= 0.65)) {
                return PhoneCarriageMode.BIKE_FRONT_POCKET
            }
            if ((yawRms != null && yawRms in 0.08..0.28) || (baroJitterRms != null && baroJitterRms in 0.22..0.50)) {
                return PhoneCarriageMode.BIKE_JERSEY_BACK
            }
            if (yawRms != null && yawRms < 0.06 && (baroJitterRms == null || baroJitterRms < 0.16)) {
                return PhoneCarriageMode.BIKE_HANDLEBAR
            }
        }
        return PhoneCarriageMode.UNKNOWN
    }

    private fun runOdometrySmoothing(
        context: Context,
        baseFileName: String,
        rawRows: List<RawSampleRow>,
        sportType: BSportType
    ): RawSidecarPdrRtsRefiner.RefinementResult {
        val rawSamples = rawRows.map { row ->
            RawOdometrySample(
                timestampMs = row.timestampMs, latitude = row.latitude, longitude = row.longitude,
                speedMps = row.speedMps, bearingDeg = row.bearingDeg, accuracyMeters = row.accuracyM,
                worldYawRateRadPerSec = row.yawRateRadPerSec, wheelSpeedMps = row.wheelSpeedMps,
                carriageMode = row.effectiveCarriageMode, isPauseGap = row.isPauseGap,
                wheelDistanceM = row.wheelDistanceM, wheelStoppedConfirmed = row.wheelStoppedConfirmed,
                footPodSpeedMps = row.footPodSpeedMps, footPodStoppedConfirmed = row.footPodStoppedConfirmed,
                footPodDistanceM = row.footPodDistanceM
            )
        }
        return RawSidecarPdrRtsRefiner.smoothOrRefine(context, baseFileName, rawSamples, sportType)
    }

    private fun resolveGnssFixAt(
        rawRows: List<RawSampleRow>,
        smoothedOdometry: List<SmoothedOdometryPoint>?,
        idx: Int
    ): Pair<Double, Double>? {
        val row = rawRows[idx]
        if (!ExtendedRtsOdometrySmoother.hasValidGnssFix(row.latitude, row.longitude)) return null
        val odom = smoothedOdometry?.getOrNull(idx)
        return if (odom != null && ExtendedRtsOdometrySmoother.hasValidGnssFix(odom.latitude, odom.longitude)) {
            odom.latitude to odom.longitude
        } else {
            row.latitude!! to row.longitude!!
        }
    }

    /**
     * Computes horizontal GNSS displacement (m) across a pause boundary at [pauseIdx] via pure-JVM
     * [GeoUtils.haversineDistanceMeters], bounded by adjacent [isPauseBoundary] limits and
     * [ExtendedRtsAltitudeSlopeSmoother.SAME_LOCATION_REF_LOOKAHEAD_MS] (`REQ-FIL-060.4`).
     */
    internal fun computePauseDisplacementMeters(
        rawRows: List<RawSampleRow>,
        smoothedOdometry: List<SmoothedOdometryPoint>?,
        pauseIdx: Int
    ): Double? {
        if (pauseIdx !in 1 until rawRows.size) return null
        var preFix: Pair<Double, Double>? = null
        var j = pauseIdx - 1
        while (j >= 0 && preFix == null) {
            if (j < pauseIdx - 1 && isPauseBoundary(rawRows, j + 1)) break
            preFix = resolveGnssFixAt(rawRows, smoothedOdometry, j)
            j--
        }
        var postFix: Pair<Double, Double>? = null
        if (preFix != null) {
            val pauseTs = rawRows[pauseIdx].timestampMs
            val winMs = ExtendedRtsAltitudeSlopeSmoother.SAME_LOCATION_REF_LOOKAHEAD_MS
            var k = pauseIdx
            while (k < rawRows.size && postFix == null) {
                val ts = rawRows[k].timestampMs
                val expired = ts > pauseTs && pauseTs <= Long.MAX_VALUE - winMs && ts > pauseTs + winMs
                if (expired || (k > pauseIdx && isPauseBoundary(rawRows, k))) break
                postFix = resolveGnssFixAt(rawRows, smoothedOdometry, k)
                k++
            }
        }
        return if (preFix != null && postFix != null) {
            GeoUtils.haversineDistanceMeters(preFix.first, preFix.second, postFix.first, postFix.second)
        } else null
    }

    private fun runAltitudeSmoothing(
        rawRows: List<RawSampleRow>,
        smoothedOdometry: List<SmoothedOdometryPoint>?
    ): List<SmoothedAltitudeSlopePoint> {
        val rawAltSamples = rawRows.mapIndexed { idx, row ->
            val speed = smoothedOdometry?.getOrNull(idx)?.speedMps ?: row.speedMps ?: 0.0
            val pauseDispM = if (isPauseBoundary(rawRows, idx)) {
                computePauseDisplacementMeters(rawRows, smoothedOdometry, idx)
            } else null
            RawAltitudeSample(
                timestampMs = row.timestampMs,
                rawAltitudeM = row.rawAltitude ?: Double.NaN, referenceAltitudeM = row.referenceAltitude,
                referenceIsGps = row.referenceIsGps, referenceAccuracyMeters = row.accuracyM,
                referenceIsKnownLocation = row.referenceIsKnownLocation, smoothedSpeedMps = speed,
                carriageMode = row.effectiveCarriageMode, baroResetStep = row.baroResetStep,
                isPauseGap = row.isPauseGap,
                pauseDisplacementMeters = pauseDispM
            )
        }
        return ExtendedRtsAltitudeSlopeSmoother.smooth(rawAltSamples)
    }

    private fun updateSamplesDatabase(
        db: SQLiteDatabase,
        tableName: String,
        rawRows: List<RawSampleRow>,
        smoothedOdometry: List<SmoothedOdometryPoint>?,
        smoothedAltitude: List<SmoothedAltitudeSlopePoint>?,
        rdPlan: ErtsRunningDynamicsRecomputer.ErtsRunningDynamicsPlan? = null
    ): Boolean {
        // Query column names of the table to update only existing columns
        val existingColumns = db.query(tableName, null, "1=0", null, null, null, null).use {
            it.columnNames.toSet()
        }

        val colsToUpdate = mutableListOf<String>()
        if (smoothedOdometry != null) {
            if (existingColumns.contains(SensorType.LATITUDE.name)) colsToUpdate.add(SensorType.LATITUDE.name)
            if (existingColumns.contains(SensorType.LONGITUDE.name)) colsToUpdate.add(SensorType.LONGITUDE.name)
            if (existingColumns.contains(SensorType.SPEED_mps.name)) colsToUpdate.add(SensorType.SPEED_mps.name)
            if (existingColumns.contains(SensorType.PACE_spm.name)) colsToUpdate.add(SensorType.PACE_spm.name)
            if (existingColumns.contains(SensorType.DISTANCE_m.name)) colsToUpdate.add(SensorType.DISTANCE_m.name)
            if (existingColumns.contains(SensorType.DISTANCE_m_LAP.name)) colsToUpdate.add(SensorType.DISTANCE_m_LAP.name)
            if (existingColumns.contains(SensorType.BEARING.name)) colsToUpdate.add(SensorType.BEARING.name)
        }
        if (smoothedAltitude != null) {
            if (existingColumns.contains(SensorType.ALTITUDE.name)) colsToUpdate.add(SensorType.ALTITUDE.name)
            if (existingColumns.contains(SensorType.SLOPE.name)) colsToUpdate.add(SensorType.SLOPE.name)
            if (existingColumns.contains(SensorType.VERTICAL_SPEED.name)) colsToUpdate.add(SensorType.VERTICAL_SPEED.name)
            if (existingColumns.contains(SensorType.ASCENT.name)) colsToUpdate.add(SensorType.ASCENT.name)
            if (existingColumns.contains(SensorType.DESCENT.name)) colsToUpdate.add(SensorType.DESCENT.name)
        }
        if ((smoothedOdometry != null || smoothedAltitude != null) &&
            existingColumns.contains(SensorType.ACTIVITY_AND_CARRIAGE_MODE.name)
        ) {
            colsToUpdate.add(SensorType.ACTIVITY_AND_CARRIAGE_MODE.name)
        }
        if (rdPlan != null) {
            ErtsRunningDynamicsRecomputer.ensureAndCollectCanonicalColumns(
                db, tableName, existingColumns, rdPlan, colsToUpdate
            )
        }

        // Enforce strict canonical invariant: every column must be in whitelist and MUST NOT contain " ("
        for (col in colsToUpdate) {
            if (!ALLOWED_CANONICAL_COLUMNS.contains(col) || col.contains(" (")) {
                throw IllegalStateException("Strict Column Invariant Violation: attempt to update non-canonical column $col")
            }
        }

        if (colsToUpdate.isEmpty()) {
            return false
        }

        val sql = "UPDATE $tableName SET " + colsToUpdate.joinToString(", ") { "$it = ?" } +
            " WHERE ${WorkoutSamplesDbHelper.C_ID} = ?"

        var cumulativeDist = 0.0
        var lapCumulativeDist = 0.0
        var currentLapNr: Long? = null

        return db.inTransaction {
            db.compileStatement(sql).use { stmt ->
                for (i in rawRows.indices) {
                    val row = rawRows[i]
                    val odom = smoothedOdometry?.getOrNull(i)
                    val alt = smoothedAltitude?.getOrNull(i)

                    if (row.lapNr != null) {
                        if (currentLapNr != null && row.lapNr != currentLapNr) {
                            lapCumulativeDist = 0.0
                        }
                        currentLapNr = row.lapNr
                    }

                    if (odom != null) {
                        cumulativeDist += odom.deltaDistanceMeters
                        lapCumulativeDist += odom.deltaDistanceMeters
                    }

                    var bindIdx = 1
                    for (col in colsToUpdate) {
                        val boundRd = rdPlan != null &&
                            ErtsRunningDynamicsRecomputer.bindRdColumn(stmt, bindIdx, col, rdPlan, i)
                        if (!boundRd) {
                            bindColumnValue(stmt, bindIdx, col, odom, alt, cumulativeDist, row, lapCumulativeDist)
                        }
                        bindIdx++
                    }
                    stmt.bindLong(bindIdx, row.rowId)
                    stmt.executeUpdateDelete()
                }
            }
            true
        }
    }

    private fun hasOutputGnssFix(row: RawSampleRow): Boolean =
        ExtendedRtsOdometrySmoother.hasValidGnssFix(row.latitude, row.longitude) || row.hasCanonicalGnssFix

    internal fun bindColumnValue(
        stmt: SQLiteStatement,
        bindIdx: Int,
        columnName: String,
        odom: SmoothedOdometryPoint?,
        alt: SmoothedAltitudeSlopePoint?,
        cumulativeDist: Double,
        row: RawSampleRow,
        lapCumulativeDist: Double = cumulativeDist
    ) {
        val hasRawFix = hasOutputGnssFix(row)
        when (columnName) {
            SensorType.LATITUDE.name -> {
                // REQ-FIL-019.3: Pre-fix / missing-fix rows preserve SQLite NULL; never populate (0.0, 0.0)
                if (odom != null && hasRawFix) stmt.bindDouble(bindIdx, odom.latitude) else stmt.bindNull(bindIdx)
            }
            SensorType.LONGITUDE.name -> {
                if (odom != null && hasRawFix) stmt.bindDouble(bindIdx, odom.longitude) else stmt.bindNull(bindIdx)
            }
            SensorType.SPEED_mps.name -> {
                if (odom != null) stmt.bindDouble(bindIdx, odom.speedMps) else stmt.bindNull(bindIdx)
            }
            SensorType.PACE_spm.name -> {
                if (odom != null && odom.speedMps > 0.1) {
                    stmt.bindDouble(bindIdx, 1.0 / odom.speedMps)
                } else {
                    stmt.bindNull(bindIdx)
                }
            }
            SensorType.DISTANCE_m.name -> {
                stmt.bindDouble(bindIdx, cumulativeDist)
            }
            SensorType.DISTANCE_m_LAP.name -> {
                stmt.bindDouble(bindIdx, lapCumulativeDist)
            }
            SensorType.BEARING.name -> {
                if (odom != null && hasRawFix) stmt.bindDouble(bindIdx, odom.bearingDeg) else stmt.bindNull(bindIdx)
            }
            SensorType.ALTITUDE.name -> {
                if (alt != null) stmt.bindDouble(bindIdx, alt.altitudeM) else stmt.bindNull(bindIdx)
            }
            SensorType.SLOPE.name -> {
                if (alt != null) stmt.bindDouble(bindIdx, alt.slopePercent) else stmt.bindNull(bindIdx)
            }
            SensorType.VERTICAL_SPEED.name -> {
                if (alt != null && alt.verticalSpeedMps.isFinite()) {
                    val clampedVam = (alt.verticalSpeedMps * 3600.0)
                        .coerceIn(SensorType.MIN_VERTICAL_SPEED_MPH, SensorType.MAX_VERTICAL_SPEED_MPH)
                    stmt.bindLong(bindIdx, Math.round(clampedVam))
                } else {
                    stmt.bindNull(bindIdx)
                }
            }
            SensorType.ASCENT.name -> {
                if (alt != null) stmt.bindDouble(bindIdx, alt.ascentM) else stmt.bindNull(bindIdx)
            }
            SensorType.DESCENT.name -> {
                if (alt != null) stmt.bindDouble(bindIdx, alt.descentM) else stmt.bindNull(bindIdx)
            }
            SensorType.ACTIVITY_AND_CARRIAGE_MODE.name -> {
                val persistedMode = row.recordedCarriageMode
                    ?.takeIf { it != PhoneCarriageMode.UNKNOWN }
                    ?: row.effectiveCarriageMode
                stmt.bindLong(bindIdx, persistedMode.code.toLong())
            }
            else -> {
                stmt.bindNull(bindIdx)
            }
        }
    }

    private fun updateWorkoutSummaries(
        context: Context,
        workoutId: Long,
        rawRows: List<RawSampleRow>,
        smoothedOdometry: List<SmoothedOdometryPoint>?,
        smoothedAltitude: List<SmoothedAltitudeSlopePoint>?,
        rdPlan: ErtsRunningDynamicsRecomputer.ErtsRunningDynamicsPlan? = null
    ) {
        val summariesDbManager = WorkoutSummariesDatabaseManager.getInstance(context)
        val summariesDb = summariesDbManager.database

        // Compute polyline and distance stream
        var polyline: String? = null
        var distanceStream: String? = null
        var cumulativeDistances: List<Double>? = null
        var totalDistance = 0.0

        if (smoothedOdometry != null && smoothedOdometry.isNotEmpty()) {
            // REQ-FIL-019.3: Exclude invalid/Null-Island coordinates from mapPolyline
            val validLatLngs = rawRows.indices.mapNotNull { i ->
                val row = rawRows[i]
                val odom = smoothedOdometry.getOrNull(i)
                if (odom != null && hasOutputGnssFix(row)) {
                    LatLng(odom.latitude, odom.longitude)
                } else null
            }
            if (validLatLngs.isNotEmpty()) {
                polyline = StreamSummaryCalculator.encodePolyline(validLatLngs, POLYLINE_SIMPLIFY_TOLERANCE_M)
            }

            var cumDist = 0.0
            val distances = smoothedOdometry.map { pt ->
                cumDist += pt.deltaDistanceMeters
                cumDist
            }
            cumulativeDistances = distances
            distanceStream = StreamSummaryCalculator.encodeDoubleStreamOrEmpty(subsampleStream(distances))
            totalDistance = cumDist
        }

        // Compute altitude stream, ascent, descent
        var altitudeStream: String? = null
        var totalAscent = 0.0
        var totalDescent = 0.0

        if (smoothedAltitude != null && smoothedAltitude.isNotEmpty()) {
            val altitudes = smoothedAltitude.map { it.altitudeM }
            altitudeStream = StreamSummaryCalculator.encodeDoubleStreamOrEmpty(subsampleStream(altitudes))
            totalAscent = smoothedAltitude.last().ascentM
            totalDescent = smoothedAltitude.last().descentM
        }

        // Pre-compute authoritative average speed & scalars before single WorkoutSummaries.db tx (REQ-STB-048.4)
        val pauseGapMask = BooleanArray(rawRows.size) { i -> isPauseBoundary(rawRows, i) }
        val authoritativeAvgSpeed = if (smoothedOdometry != null && smoothedOdometry.isNotEmpty()) {
            val timeActiveSec = summariesDbManager.getInt(workoutId, WorkoutSummaries.TIME_ACTIVE_s)
            computeAuthoritativeAverageSpeedMps(totalDistance, timeActiveSec, smoothedOdometry, pauseGapMask)
        } else null
        val cv = ContentValues()
        if (smoothedOdometry != null) {
            cv.put(WorkoutSummaries.DISTANCE_TOTAL_m, totalDistance)
            if (authoritativeAvgSpeed != null) cv.put(WorkoutSummaries.SPEED_AVERAGE_mps, authoritativeAvgSpeed)
        }
        if (smoothedAltitude != null) {
            cv.put(WorkoutSummaries.ASCENDING, totalAscent)
            cv.put(WorkoutSummaries.DESCENDING, totalDescent)
        }

        // Commit map/streams, scalar summary totals, extrema, and RD summary extrema atomically in one transaction
        summariesDb.inTransaction {
            summariesDbManager.updateMapAndStreams(workoutId, polyline, altitudeStream, distanceStream)
            if (cv.size() > 0) {
                summariesDb.update(WorkoutSummaries.TABLE, cv, "${WorkoutSummaries.C_ID} = ?", arrayOf(workoutId.toString()))
            }
            updateExtrema(
                summariesDbManager, summariesDb, workoutId, rawRows,
                smoothedOdometry, smoothedAltitude, authoritativeAvgSpeed, pauseGapMask
            )
            if (rdPlan != null) {
                ErtsRunningDynamicsRecomputer.persistSummaryExtrema(summariesDbManager, summariesDb, workoutId, rdPlan)
            }
            ErtsFootPodOdometryHelper.syncPausesIfAnchored(
                summariesDbManager, summariesDb, workoutId, rawRows,
                smoothedOdometry, cumulativeDistances, ::hasOutputGnssFix
            )
        }

        // REQ-FIL-025.4 / REQ-STB-048.4: Sync Laps.db strictly post-commit (never nested inside WorkoutSummaries.db tx)
        if (smoothedOdometry != null && smoothedOdometry.isNotEmpty()) {
            val smoothedLapDistances = mutableMapOf<Long, Double>()
            for (i in rawRows.indices) {
                val lapNr = rawRows[i].lapNr
                val pt = smoothedOdometry.getOrNull(i)
                if (lapNr != null && lapNr > 0L && pt != null) {
                    smoothedLapDistances[lapNr] = (smoothedLapDistances[lapNr] ?: 0.0) + pt.deltaDistanceMeters
                }
            }
            LapsDatabaseManager.getInstance(context)
                .syncLapDistancesAndSpeeds(workoutId, smoothedLapDistances, totalDistance)
        }
        if (rdPlan != null) {
            ErtsRunningDynamicsRecomputer.syncLaps(context, workoutId, rawRows, rdPlan)
        }
    }

    /**
     * Resolves one authoritative finite non-negative workout average speed in m/s shared across
     * `WorkoutSummaries.SPEED_AVERAGE_mps` and `ExtremumValues(SPEED_mps, AVG)` (`REQ-FIL-032.2`).
     *
     * Precedence:
     * 1. `totalDistanceM / timeActiveSec` when persisted `WorkoutSummaries.TIME_ACTIVE_s > 0`
     *    (matching `TrackerService.getAverageSpeed()` and `LapsDatabaseManager.syncLapDistancesAndSpeeds()`).
     * 2. Matched active-step ratio `activeDist / activeDt` summed strictly over consecutive samples
     *    with `dt in (0.0, MAX_ACTIVE_SAMPLE_GAP_SEC]` (preventing pause-gap `deltaDistanceMeters`
     *    inflation when `TIME_ACTIVE_s` is `NULL` or `<= 0`).
     * 3. Finite non-negative unweighted mean of finite `speedMps` values (`0.0` if empty/non-finite).
     */
    internal fun computeAuthoritativeAverageSpeedMps(
        totalDistanceM: Double,
        timeActiveSec: Int?,
        smoothedOdometry: List<SmoothedOdometryPoint>,
        pauseGapMask: BooleanArray? = null
    ): Double {
        if (timeActiveSec != null && timeActiveSec > 0 && totalDistanceM.isFinite() && totalDistanceM >= 0.0) {
            val speed = totalDistanceM / timeActiveSec.toDouble()
            if (speed.isFinite() && speed >= 0.0) return speed
        }

        if (smoothedOdometry.size >= 2) {
            var activeDistM = 0.0
            var activeDtSec = 0.0
            for (i in 1 until smoothedOdometry.size) {
                if (pauseGapMask != null && i < pauseGapMask.size && pauseGapMask[i]) continue
                val dtSec = (smoothedOdometry[i].timestampMs - smoothedOdometry[i - 1].timestampMs) / 1000.0
                if (dtSec > 0.0 && dtSec <= MAX_ACTIVE_SAMPLE_GAP_SEC) {
                    val stepDist = smoothedOdometry[i].deltaDistanceMeters
                    if (stepDist.isFinite() && stepDist >= 0.0) {
                        activeDistM += stepDist
                        activeDtSec += dtSec
                    }
                }
            }
            if (activeDtSec > 0.0) {
                val matchedSpeed = activeDistM / activeDtSec
                if (matchedSpeed.isFinite() && matchedSpeed >= 0.0) return matchedSpeed
            }
        }

        var finiteSum = 0.0
        var finiteCount = 0
        for (pt in smoothedOdometry) {
            if (pt.speedMps.isFinite() && pt.speedMps >= 0.0) {
                finiteSum += pt.speedMps
                finiteCount++
            }
        }
        return if (finiteCount > 0) finiteSum / finiteCount else 0.0
    }

    private fun updateExtrema(
        summariesManager: WorkoutSummariesDatabaseManager,
        summariesDb: SQLiteDatabase,
        workoutId: Long,
        rawRows: List<RawSampleRow>,
        smoothedOdometry: List<SmoothedOdometryPoint>?,
        smoothedAltitude: List<SmoothedAltitudeSlopePoint>?,
        authoritativeAvgSpeed: Double? = null,
        pauseGapMask: BooleanArray? = null
    ) {
        summariesDb.inTransaction {
            if (smoothedOdometry != null && smoothedOdometry.isNotEmpty()) {
                val speeds = smoothedOdometry.map { it.speedMps }
                val maxSpeed = speeds.maxOrNull() ?: 0.0
                val avgSpeed = authoritativeAvgSpeed
                    ?: computeAuthoritativeAverageSpeedMps(
                        totalDistanceM = smoothedOdometry.sumOf { it.deltaDistanceMeters },
                        timeActiveSec = null,
                        smoothedOdometry = smoothedOdometry,
                        pauseGapMask = pauseGapMask
                    )

                summariesManager.updateExtremaValue(summariesDb, workoutId, SensorType.SPEED_mps, ExtremaType.MAX, maxSpeed, null)
                summariesManager.updateExtremaValue(summariesDb, workoutId, SensorType.SPEED_mps, ExtremaType.AVG, avgSpeed, null)

                // REQ-FIL-019.3 / REQ-FIL-088.3: Exclude Null Island / pre-fix rows from START and END extrema
                val validIndices = rawRows.indices.filter { i -> hasOutputGnssFix(rawRows[i]) }
                if (validIndices.isNotEmpty()) {
                    val startPt = smoothedOdometry[validIndices.first()]
                    val endPt = smoothedOdometry[validIndices.last()]
                    val startPos = LatLng(startPt.latitude, startPt.longitude)
                    val endPos = LatLng(endPt.latitude, endPt.longitude)
                    summariesManager.updateExtremaValue(summariesDb, workoutId, SensorType.LATITUDE, ExtremaType.START, startPos.latitude, startPos)
                    summariesManager.updateExtremaValue(summariesDb, workoutId, SensorType.LONGITUDE, ExtremaType.START, startPos.longitude, startPos)
                    summariesManager.updateExtremaValue(summariesDb, workoutId, SensorType.LATITUDE, ExtremaType.END, endPos.latitude, endPos)
                    summariesManager.updateExtremaValue(summariesDb, workoutId, SensorType.LONGITUDE, ExtremaType.END, endPos.longitude, endPos)
                }
            }

            if (smoothedAltitude != null && smoothedAltitude.isNotEmpty()) {
                val alts = smoothedAltitude.map { it.altitudeM }
                val minAlt = alts.minOrNull() ?: 0.0
                val maxAlt = alts.maxOrNull() ?: 0.0
                val avgAlt = alts.average()

                summariesManager.updateExtremaValue(summariesDb, workoutId, SensorType.ALTITUDE, ExtremaType.MIN, minAlt, null)
                summariesManager.updateExtremaValue(summariesDb, workoutId, SensorType.ALTITUDE, ExtremaType.MAX, maxAlt, null)
                summariesManager.updateExtremaValue(summariesDb, workoutId, SensorType.ALTITUDE, ExtremaType.AVG, avgAlt, null)

                val slopes = smoothedAltitude.map { it.slopePercent }
                val minSlope = slopes.minOrNull() ?: 0.0
                val maxSlope = slopes.maxOrNull() ?: 0.0
                summariesManager.updateExtremaValue(summariesDb, workoutId, SensorType.SLOPE, ExtremaType.MIN, minSlope, null)
                summariesManager.updateExtremaValue(summariesDb, workoutId, SensorType.SLOPE, ExtremaType.MAX, maxSlope, null)
            }
        }
    }

    /**
     * Enforces the post-workout ERTS output sanity guard (REQ-FIL-019.4).
     *
     * Verifies that smoothed odometry and altitude results are finite, plausible, and do not
     * exhibit non-physical divergence before committing to SQLite.
     */
    internal fun isSmoothedOutputSane(
        rawRows: List<RawSampleRow>,
        smoothedOdometry: List<SmoothedOdometryPoint>?,
        smoothedAltitude: List<SmoothedAltitudeSlopePoint>?,
        odometryRefinement: RawSidecarPdrRtsRefiner.RefinementResult? = null
    ): Boolean = (smoothedOdometry == null || isOdometrySane(rawRows, smoothedOdometry, odometryRefinement)) &&
        (smoothedAltitude == null || isAltitudeSane(smoothedAltitude))

    private fun isNonFinite(vararg values: Double): Boolean = values.any { it.isNaN() || it.isInfinite() }

    @Suppress("ReturnCount")
    private fun isOdometrySane(
        rawRows: List<RawSampleRow>,
        smoothedOdometry: List<SmoothedOdometryPoint>,
        odometryRefinement: RawSidecarPdrRtsRefiner.RefinementResult? = null
    ): Boolean {
        var cumulativeDist = 0.0
        for (pt in smoothedOdometry) {
            if (isNonFinite(pt.speedMps, pt.latitude, pt.longitude, pt.deltaDistanceMeters)) {
                Log.w(TAG, "Sanity check failed: Non-finite value in smoothed odometry point")
                return false
            }

            if (pt.speedMps > MAX_PLAUSIBLE_SPEED_MPS || pt.speedMps < 0.0) {
                Log.w(TAG, "Sanity check failed: Non-physical smoothed speed: ${pt.speedMps} m/s")
                return false
            }

            val inBounds = pt.latitude in -90.0..90.0 && pt.longitude in -180.0..180.0
            if (!inBounds) {
                Log.w(TAG, "Sanity check failed: Smoothed coordinates out of bounds: (${pt.latitude}, ${pt.longitude})")
                return false
            }

            cumulativeDist += pt.deltaDistanceMeters
        }

        if (cumulativeDist > MAX_PLAUSIBLE_WORKOUT_DISTANCE_M) {
            Log.w(TAG, "Sanity check failed: Total smoothed distance exceeds 1,000 km: $cumulativeDist m")
            return false
        }

        val rawRefDist = estimateRawReferenceDistanceMeters(rawRows)
        if (odometryRefinement?.usedRawSidecarPdr == true) {
            return RawSidecarPdrRtsRefiner.isRefinedDistanceSane(
                cumulativeDist, rawRefDist, MIN_RAW_DISTANCE_FOR_DIVERGENCE_CHECK_M, odometryRefinement
            )
        }
        if (rawRefDist != null && rawRefDist >= MIN_RAW_DISTANCE_FOR_DIVERGENCE_CHECK_M) {
            if (cumulativeDist > rawRefDist * MAX_DISTANCE_DIVERGENCE_FACTOR) {
                Log.w(
                    TAG,
                    "Sanity check failed: Smoothed distance ($cumulativeDist m) diverges > ${MAX_DISTANCE_DIVERGENCE_FACTOR}x from raw estimate ($rawRefDist m)"
                )
                return false
            }
            if (cumulativeDist < rawRefDist * MIN_DISTANCE_DIVERGENCE_FACTOR) {
                Log.w(
                    TAG,
                    "Sanity check failed: Smoothed distance ($cumulativeDist m) collapsed < ${MIN_DISTANCE_DIVERGENCE_FACTOR}x of raw estimate ($rawRefDist m)"
                )
                return false
            }
        }
        return true
    }

    /**
     * Estimates raw reference distance in meters from `DISTANCE_m` delta when populated, or via
     * pause-aware step-by-step speed integration over active gaps (`<= 5 s`) so pauses do not
     * inflate expected distance (REQ-FIL-025.3, ATT-8705).
     */
    private fun estimateRawReferenceDistanceMeters(rawRows: List<RawSampleRow>): Double? {
        if (rawRows.size < 2) return null

        val validDistances = rawRows.mapNotNull { row ->
            row.rawDistanceM?.takeIf { it.isFinite() && it >= 0.0 }
        }
        if (validDistances.size >= 2) {
            val deltaDist = validDistances.last() - validDistances.first()
            if (deltaDist > 0.0) {
                return deltaDist
            }
        }

        var integratedDist = 0.0
        var hasValidSpeed = false
        for (i in 1 until rawRows.size) {
            if (isPauseBoundary(rawRows, i)) continue
            val dtSec = (rawRows[i].timestampMs - rawRows[i - 1].timestampMs) / 1000.0
            if (dtSec > 0.0 && dtSec <= MAX_ACTIVE_SAMPLE_GAP_SEC) {
                val speed = rawRows[i].speedMps ?: rawRows[i - 1].speedMps
                if (speed != null && speed.isFinite() && speed > 0.0) {
                    integratedDist += speed * dtSec
                    hasValidSpeed = true
                }
            }
        }
        return if (hasValidSpeed && integratedDist > 0.0) integratedDist else null
    }

    private fun isAltitudeSane(smoothedAltitude: List<SmoothedAltitudeSlopePoint>): Boolean {
        for (alt in smoothedAltitude) {
            if (isNonFinite(alt.altitudeM, alt.slopePercent, alt.verticalSpeedMps, alt.ascentM, alt.descentM)) {
                Log.w(TAG, "Sanity check failed: Non-finite value in smoothed altitude point")
                return false
            }

            val altInBounds = alt.altitudeM in MIN_PLAUSIBLE_ALTITUDE_M..MAX_PLAUSIBLE_ALTITUDE_M
            if (!altInBounds) {
                Log.w(TAG, "Sanity check failed: Smoothed altitude out of physical bounds: ${alt.altitudeM} m")
                return false
            }

            if (alt.ascentM > MAX_PLAUSIBLE_ASCENT_M || alt.descentM > MAX_PLAUSIBLE_ASCENT_M) {
                Log.w(TAG, "Sanity check failed: Smoothed ascent/descent exceeds 20,000 m")
                return false
            }
        }
        return true
    }

    internal fun parseTimestampMs(timeStr: String?): Long? =
        HrvPostWorkoutRecomputer.parseTimestampMs(timeStr)

    internal data class RawSampleRow(
        val rowId: Long,
        val timestampMs: Long,
        val latitude: Double?,
        val longitude: Double?,
        val speedMps: Double?,
        val bearingDeg: Double?,
        val accuracyM: Double?,
        val yawRateRadPerSec: Double?,
        val rawAltitude: Double?,
        val referenceAltitude: Double?,
        val wheelSpeedMps: Double?,
        val rawDistanceM: Double? = null,
        val lapNr: Long? = null,
        val recordedCarriageMode: PhoneCarriageMode? = null,
        val effectiveCarriageMode: PhoneCarriageMode = PhoneCarriageMode.UNKNOWN,
        val rawBaroAltitude: Double? = null,
        val baroResetStep: Boolean = false,
        val isPauseGap: Boolean = false,
        val wheelStoppedConfirmed: Boolean = false,
        val referenceIsGps: Boolean = false,
        val footPodSpeedMps: Double? = null,
        val footPodStoppedConfirmed: Boolean = false,
        val hasCanonicalGnssFix: Boolean = false,
        val parsedWallTsMs: Long? = null,
        val wheelDistanceM: Double? = null,
        val footPodDistanceM: Double? = null,
        val referenceIsKnownLocation: Boolean = false
    )
}
