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

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteStatement
import android.util.Log
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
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
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.database.hrv.HrvPostWorkoutRecomputer
import com.atrainingtracker.trainingtracker.util.StreamSummaryCalculator
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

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
                samplesDb, tableName, rawRows, smoothedOdometry, smoothedAltitude, rdPlan,
                samplesDbManager::ensureColumnExists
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

    private fun isPauseBoundary(rows: List<RawSampleRow>, idx: Int): Boolean =
        ErtsSampleTimingReconstructor.isPauseBoundary(rows, idx)

    internal fun reconstructTimestamps(
        samples: List<Pair<Long?, Long?>>,
        fallbackStartMs: Long = System.currentTimeMillis()
    ): LongArray = ErtsSampleTimingReconstructor.reconstructTimestamps(samples, fallbackStartMs)

    internal fun reconstructTimingWithPauses(
        parsedWallTsMs: List<Long?>,
        timeTotalSecs: List<Long?>,
        timeActiveSecs: List<Long?>,
        fallbackStartMs: Long = System.currentTimeMillis()
    ): ReconstructedTiming = ErtsSampleTimingReconstructor.reconstructTimingWithPauses(
        parsedWallTsMs, timeTotalSecs, timeActiveSecs, fallbackStartMs
    )

    internal fun resolveCarriageModesAndFilterBaro(
        rows: List<RawSampleRow>,
        sportType: BSportType = BSportType.UNKNOWN,
        usedSidecarRawBaro: Boolean = false
    ): List<RawSampleRow> = ErtsSampleTimingReconstructor.resolveCarriageModesAndFilterBaro(
        rows, sportType, usedSidecarRawBaro
    )

    internal fun detectAndCompensateBaroResetSteps(
        rows: List<RawSampleRow>
    ): Pair<List<Double?>, Set<Int>> = ErtsSampleTimingReconstructor.detectAndCompensateBaroResetSteps(rows)

    internal fun inferLegacyCarriageModeAt(
        rows: List<RawSampleRow>,
        idx: Int,
        sportType: BSportType = BSportType.UNKNOWN,
        hasPersistedModes: Boolean = true
    ): PhoneCarriageMode = ErtsSampleTimingReconstructor.inferLegacyCarriageModeAt(
        rows, idx, sportType, hasPersistedModes
    )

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

    internal fun computePauseDisplacementMeters(
        rawRows: List<RawSampleRow>,
        smoothedOdometry: List<SmoothedOdometryPoint>?,
        pauseIdx: Int
    ): Double? = ErtsSampleTimingReconstructor.computePauseDisplacementMeters(rawRows, smoothedOdometry, pauseIdx)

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

    @Suppress("LongParameterList")
    private fun updateSamplesDatabase(
        db: SQLiteDatabase,
        tableName: String,
        rawRows: List<RawSampleRow>,
        smoothedOdometry: List<SmoothedOdometryPoint>?,
        smoothedAltitude: List<SmoothedAltitudeSlopePoint>?,
        rdPlan: ErtsRunningDynamicsRecomputer.ErtsRunningDynamicsPlan? = null
    ): Boolean = updateSamplesDatabase(
        db,
        tableName,
        rawRows,
        smoothedOdometry,
        smoothedAltitude,
        rdPlan,
        ensureColumn = { d, t, c, typ, def ->
            com.atrainingtracker.database.SqliteSchemaUtils.addColumnIfNotExistsLenient(d, t, c, typ, def) ||
                com.atrainingtracker.database.SqliteSchemaUtils.hasColumn(d, t, c)
        }
    )

    @Suppress("LongParameterList")
    private fun updateSamplesDatabase(
        db: SQLiteDatabase,
        tableName: String,
        rawRows: List<RawSampleRow>,
        smoothedOdometry: List<SmoothedOdometryPoint>?,
        smoothedAltitude: List<SmoothedAltitudeSlopePoint>?,
        rdPlan: ErtsRunningDynamicsRecomputer.ErtsRunningDynamicsPlan?,
        ensureColumn: (SQLiteDatabase, String, String, String, String?) -> Boolean
    ): Boolean = ErtsSummaryPersistenceHelper.updateSamplesDatabase(
        db, tableName, rawRows, smoothedOdometry, smoothedAltitude, rdPlan, ensureColumn
    )

    internal fun bindColumnValue(
        stmt: SQLiteStatement,
        bindIdx: Int,
        columnName: String,
        odom: SmoothedOdometryPoint?,
        alt: SmoothedAltitudeSlopePoint?,
        cumulativeDist: Double,
        row: RawSampleRow,
        lapCumulativeDist: Double = cumulativeDist
    ) = ErtsSummaryPersistenceHelper.bindColumnValue(
        stmt, bindIdx, columnName, odom, alt, cumulativeDist, row, lapCumulativeDist
    )

    private fun updateWorkoutSummaries(
        context: Context,
        workoutId: Long,
        rawRows: List<RawSampleRow>,
        smoothedOdometry: List<SmoothedOdometryPoint>?,
        smoothedAltitude: List<SmoothedAltitudeSlopePoint>?,
        rdPlan: ErtsRunningDynamicsRecomputer.ErtsRunningDynamicsPlan? = null
    ) = ErtsSummaryPersistenceHelper.updateWorkoutSummaries(
        context, workoutId, rawRows, smoothedOdometry, smoothedAltitude, rdPlan
    )

    internal fun computeAuthoritativeAverageSpeedMps(
        totalDistanceM: Double,
        timeActiveSec: Int?,
        smoothedOdometry: List<SmoothedOdometryPoint>,
        pauseGapMask: BooleanArray? = null
    ): Double = ErtsSummaryPersistenceHelper.computeAuthoritativeAverageSpeedMps(
        totalDistanceM, timeActiveSec, smoothedOdometry, pauseGapMask
    )

    internal fun isSmoothedOutputSane(
        rawRows: List<RawSampleRow>,
        smoothedOdometry: List<SmoothedOdometryPoint>?,
        smoothedAltitude: List<SmoothedAltitudeSlopePoint>?,
        odometryRefinement: RawSidecarPdrRtsRefiner.RefinementResult? = null
    ): Boolean = ErtsSummaryPersistenceHelper.isSmoothedOutputSane(
        rawRows, smoothedOdometry, smoothedAltitude, odometryRefinement
    )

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
