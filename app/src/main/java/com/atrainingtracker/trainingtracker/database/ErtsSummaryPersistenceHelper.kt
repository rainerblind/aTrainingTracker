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
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteStatement
import android.util.Log
import com.atrainingtracker.banalservice.odometry.ExtendedRtsOdometrySmoother
import com.atrainingtracker.banalservice.odometry.PhoneCarriageMode
import com.atrainingtracker.banalservice.odometry.RawSidecarPdrRtsRefiner
import com.atrainingtracker.banalservice.odometry.SmoothedAltitudeSlopePoint
import com.atrainingtracker.banalservice.odometry.SmoothedOdometryPoint
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.database.inTransaction
import com.atrainingtracker.trainingtracker.database.ErtsPostWorkoutRecomputer.RawSampleRow
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.util.StreamSummaryCalculator
import com.google.android.gms.maps.model.LatLng

/**
 * Sample-table writeback, summary/extrema/lap synchronization, and output sanity guards extracted
 * from [ErtsPostWorkoutRecomputer].
 */
internal object ErtsSummaryPersistenceHelper {
    private const val TAG = "ErtsPostWorkoutRecomp"
    private const val POLYLINE_SIMPLIFY_TOLERANCE_M = 10.0
    private const val MIN_PACE_SPEED_MPS = 0.1
    private const val SECONDS_PER_HOUR = 3600.0
    private const val MS_PER_SEC = 1000.0
    private const val MAX_ACTIVE_SAMPLE_GAP_SEC = 5.0
    private const val MIN_LAT = -90.0
    private const val MAX_LAT = 90.0
    private const val MIN_LNG = -180.0
    private const val MAX_LNG = 180.0

    fun hasOutputGnssFix(row: RawSampleRow): Boolean =
        ExtendedRtsOdometrySmoother.hasValidGnssFix(row.latitude, row.longitude) || row.hasCanonicalGnssFix

    @Suppress("LongParameterList")
    fun updateSamplesDatabase(
        db: SQLiteDatabase,
        tableName: String,
        rawRows: List<RawSampleRow>,
        smoothedOdometry: List<SmoothedOdometryPoint>?,
        smoothedAltitude: List<SmoothedAltitudeSlopePoint>?,
        rdPlan: ErtsRunningDynamicsRecomputer.ErtsRunningDynamicsPlan? = null,
        ensureColumn: (SQLiteDatabase, String, String, String, String?) -> Boolean = ::defaultEnsureColumn,
    ): Boolean {
        val existingColumns = db.query(tableName, null, "1=0", null, null, null, null).use {
            it.columnNames.toSet()
        }
        val colsToUpdate = collectCanonicalUpdateColumns(
            db,
            tableName,
            existingColumns,
            smoothedOdometry,
            smoothedAltitude,
            rdPlan,
            ensureColumn,
        )
        for (col in colsToUpdate) {
            if (!ErtsPostWorkoutRecomputer.ALLOWED_CANONICAL_COLUMNS.contains(col) || col.contains(" (")) {
                error("Strict Column Invariant Violation: attempt to update non-canonical column $col")
            }
        }
        if (colsToUpdate.isEmpty()) return false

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
                    if (row.lapNr != null && currentLapNr != null && row.lapNr != currentLapNr) {
                        lapCumulativeDist = 0.0
                    }
                    if (row.lapNr != null) currentLapNr = row.lapNr
                    if (odom != null) {
                        cumulativeDist += odom.deltaDistanceMeters
                        lapCumulativeDist += odom.deltaDistanceMeters
                    }
                    bindSampleUpdateStatement(
                        stmt, colsToUpdate, rdPlan, i, odom, alt, cumulativeDist, row, lapCumulativeDist,
                    )
                    stmt.executeUpdateDelete()
                }
            }
            true
        }
    }

    @Suppress("LongParameterList")
    private fun bindSampleUpdateStatement(
        stmt: SQLiteStatement,
        colsToUpdate: List<String>,
        rdPlan: ErtsRunningDynamicsRecomputer.ErtsRunningDynamicsPlan?,
        sampleIdx: Int,
        odom: SmoothedOdometryPoint?,
        alt: SmoothedAltitudeSlopePoint?,
        cumulativeDist: Double,
        row: RawSampleRow,
        lapCumulativeDist: Double,
    ) {
        var bindIdx = 1
        for (col in colsToUpdate) {
            val boundRd = rdPlan != null &&
                ErtsRunningDynamicsRecomputer.bindRdColumn(stmt, bindIdx, col, rdPlan, sampleIdx)
            if (!boundRd) {
                bindColumnValue(stmt, bindIdx, col, odom, alt, cumulativeDist, row, lapCumulativeDist)
            }
            bindIdx++
        }
        stmt.bindLong(bindIdx, row.rowId)
    }

    @Suppress("LongParameterList")
    private fun collectCanonicalUpdateColumns(
        db: SQLiteDatabase,
        tableName: String,
        existingColumns: Set<String>,
        smoothedOdometry: List<SmoothedOdometryPoint>?,
        smoothedAltitude: List<SmoothedAltitudeSlopePoint>?,
        rdPlan: ErtsRunningDynamicsRecomputer.ErtsRunningDynamicsPlan?,
        ensureColumn: (SQLiteDatabase, String, String, String, String?) -> Boolean,
    ): List<String> {
        val colsToUpdate = mutableListOf<String>()
        if (smoothedOdometry != null) {
            listOf(
                SensorType.LATITUDE.name,
                SensorType.LONGITUDE.name,
                SensorType.SPEED_mps.name,
                SensorType.PACE_spm.name,
                SensorType.DISTANCE_m.name,
                SensorType.DISTANCE_m_LAP.name,
                SensorType.BEARING.name,
            ).filterTo(colsToUpdate) { existingColumns.contains(it) }
        }
        if (smoothedAltitude != null) {
            listOf(
                SensorType.ALTITUDE.name,
                SensorType.SLOPE.name,
                SensorType.VERTICAL_SPEED.name,
                SensorType.ASCENT.name,
                SensorType.DESCENT.name,
            ).filterTo(colsToUpdate) { existingColumns.contains(it) }
        }
        if ((smoothedOdometry != null || smoothedAltitude != null) &&
            existingColumns.contains(SensorType.ACTIVITY_AND_CARRIAGE_MODE.name)
        ) {
            colsToUpdate.add(SensorType.ACTIVITY_AND_CARRIAGE_MODE.name)
        }
        if (rdPlan != null) {
            ErtsRunningDynamicsRecomputer.ensureAndCollectCanonicalColumns(
                db,
                tableName,
                existingColumns,
                rdPlan,
                colsToUpdate,
                ensureColumn,
            )
        }
        return colsToUpdate
    }

    private fun defaultEnsureColumn(
        db: SQLiteDatabase,
        table: String,
        col: String,
        sqlType: String,
        defaultSql: String?,
    ): Boolean = com.atrainingtracker.database.SqliteSchemaUtils.addColumnIfNotExistsLenient(
        db, table, col, sqlType, defaultSql
    ) || com.atrainingtracker.database.SqliteSchemaUtils.hasColumn(db, table, col)

    @Suppress("LongParameterList", "CyclomaticComplexMethod")
    fun bindColumnValue(
        stmt: SQLiteStatement,
        bindIdx: Int,
        columnName: String,
        odom: SmoothedOdometryPoint?,
        alt: SmoothedAltitudeSlopePoint?,
        cumulativeDist: Double,
        row: RawSampleRow,
        lapCumulativeDist: Double = cumulativeDist,
    ) {
        val hasRawFix = hasOutputGnssFix(row)
        when (columnName) {
            SensorType.LATITUDE.name ->
                if (odom != null && hasRawFix) stmt.bindDouble(bindIdx, odom.latitude) else stmt.bindNull(bindIdx)
            SensorType.LONGITUDE.name ->
                if (odom != null && hasRawFix) stmt.bindDouble(bindIdx, odom.longitude) else stmt.bindNull(bindIdx)
            SensorType.SPEED_mps.name ->
                if (odom != null) stmt.bindDouble(bindIdx, odom.speedMps) else stmt.bindNull(bindIdx)
            SensorType.PACE_spm.name ->
                if (odom != null && odom.speedMps > MIN_PACE_SPEED_MPS) {
                    stmt.bindDouble(bindIdx, 1.0 / odom.speedMps)
                } else {
                    stmt.bindNull(bindIdx)
                }
            SensorType.DISTANCE_m.name -> stmt.bindDouble(bindIdx, cumulativeDist)
            SensorType.DISTANCE_m_LAP.name -> stmt.bindDouble(bindIdx, lapCumulativeDist)
            SensorType.BEARING.name ->
                if (odom != null && hasRawFix) stmt.bindDouble(bindIdx, odom.bearingDeg) else stmt.bindNull(bindIdx)
            SensorType.ALTITUDE.name ->
                if (alt != null) stmt.bindDouble(bindIdx, alt.altitudeM) else stmt.bindNull(bindIdx)
            SensorType.SLOPE.name ->
                if (alt != null) stmt.bindDouble(bindIdx, alt.slopePercent) else stmt.bindNull(bindIdx)
            SensorType.VERTICAL_SPEED.name ->
                if (alt != null && alt.verticalSpeedMps.isFinite()) {
                    val clampedVam = (alt.verticalSpeedMps * SECONDS_PER_HOUR)
                        .coerceIn(SensorType.MIN_VERTICAL_SPEED_MPH, SensorType.MAX_VERTICAL_SPEED_MPH)
                    stmt.bindLong(bindIdx, Math.round(clampedVam))
                } else {
                    stmt.bindNull(bindIdx)
                }
            SensorType.ASCENT.name ->
                if (alt != null) stmt.bindDouble(bindIdx, alt.ascentM) else stmt.bindNull(bindIdx)
            SensorType.DESCENT.name ->
                if (alt != null) stmt.bindDouble(bindIdx, alt.descentM) else stmt.bindNull(bindIdx)
            SensorType.ACTIVITY_AND_CARRIAGE_MODE.name -> {
                val persistedMode = row.recordedCarriageMode
                    ?.takeIf { it != PhoneCarriageMode.UNKNOWN }
                    ?: row.effectiveCarriageMode
                stmt.bindLong(bindIdx, persistedMode.code.toLong())
            }
            else -> stmt.bindNull(bindIdx)
        }
    }

    private data class SummaryOdometryPayload(
        val polyline: String?,
        val distanceStream: String?,
        val cumulativeDistances: List<Double>?,
        val totalDistance: Double,
    )

    private data class SummaryAltitudePayload(
        val altitudeStream: String?,
        val totalAscent: Double,
        val totalDescent: Double,
    )

    @Suppress("LongParameterList")
    fun updateWorkoutSummaries(
        context: Context,
        workoutId: Long,
        rawRows: List<RawSampleRow>,
        smoothedOdometry: List<SmoothedOdometryPoint>?,
        smoothedAltitude: List<SmoothedAltitudeSlopePoint>?,
        rdPlan: ErtsRunningDynamicsRecomputer.ErtsRunningDynamicsPlan? = null,
    ) {
        val summariesDbManager = WorkoutSummariesDatabaseManager.getInstance(context)
        val summariesDb = summariesDbManager.database
        val odomPayload = buildSummaryOdometryPayload(rawRows, smoothedOdometry)
        val altPayload = buildSummaryAltitudePayload(smoothedAltitude)
        val pauseGapMask = BooleanArray(rawRows.size) { i -> ErtsSampleTimingReconstructor.isPauseBoundary(rawRows, i) }
        val authoritativeAvgSpeed = if (!smoothedOdometry.isNullOrEmpty()) {
            val timeActiveSec = summariesDbManager.getInt(workoutId, WorkoutSummaries.TIME_ACTIVE_s)
            computeAuthoritativeAverageSpeedMps(
                odomPayload.totalDistance, timeActiveSec, smoothedOdometry, pauseGapMask,
            )
        } else {
            null
        }
        val cv = buildSummaryScalarUpdates(
            smoothedOdometry, smoothedAltitude, odomPayload, altPayload, authoritativeAvgSpeed,
        )

        summariesDb.inTransaction {
            summariesDbManager.updateMapAndStreams(
                workoutId,
                odomPayload.polyline,
                altPayload.altitudeStream,
                odomPayload.distanceStream,
            )
            if (cv.size() > 0) {
                summariesDb.update(
                    WorkoutSummaries.TABLE,
                    cv,
                    "${WorkoutSummaries.C_ID} = ?",
                    arrayOf(workoutId.toString()),
                )
            }
            updateExtrema(
                summariesDbManager,
                summariesDb,
                workoutId,
                rawRows,
                smoothedOdometry,
                smoothedAltitude,
                authoritativeAvgSpeed,
                pauseGapMask,
            )
            if (rdPlan != null) {
                ErtsRunningDynamicsRecomputer.persistSummaryExtrema(summariesDbManager, summariesDb, workoutId, rdPlan)
            }
            ErtsFootPodOdometryHelper.syncPausesIfAnchored(
                summariesDb,
                workoutId,
                rawRows,
                smoothedOdometry,
                odomPayload.cumulativeDistances,
                ::hasOutputGnssFix,
            )
        }

        syncPostCommitLaps(context, workoutId, rawRows, smoothedOdometry, odomPayload.totalDistance, rdPlan)
    }

    private fun buildSummaryOdometryPayload(
        rawRows: List<RawSampleRow>,
        smoothedOdometry: List<SmoothedOdometryPoint>?,
    ): SummaryOdometryPayload {
        if (smoothedOdometry.isNullOrEmpty()) return SummaryOdometryPayload(null, null, null, 0.0)
        val validLatLngs = rawRows.indices.mapNotNull { i ->
            val odom = smoothedOdometry.getOrNull(i)
            if (odom != null && hasOutputGnssFix(rawRows[i])) LatLng(odom.latitude, odom.longitude) else null
        }
        val polyline = if (validLatLngs.isNotEmpty()) {
            StreamSummaryCalculator.encodePolyline(validLatLngs, POLYLINE_SIMPLIFY_TOLERANCE_M)
        } else {
            null
        }
        var cumDist = 0.0
        val distances = smoothedOdometry.map { pt ->
            cumDist += pt.deltaDistanceMeters
            cumDist
        }
        val distanceStream = StreamSummaryCalculator.encodeDoubleStreamOrEmpty(
            ErtsPostWorkoutRecomputer.subsampleStream(distances),
        )
        return SummaryOdometryPayload(polyline, distanceStream, distances, cumDist)
    }

    private fun buildSummaryAltitudePayload(
        smoothedAltitude: List<SmoothedAltitudeSlopePoint>?,
    ): SummaryAltitudePayload {
        if (smoothedAltitude.isNullOrEmpty()) return SummaryAltitudePayload(null, 0.0, 0.0)
        val altitudes = smoothedAltitude.map { it.altitudeM }
        val altitudeStream = StreamSummaryCalculator.encodeDoubleStreamOrEmpty(
            ErtsPostWorkoutRecomputer.subsampleStream(altitudes),
        )
        return SummaryAltitudePayload(
            altitudeStream = altitudeStream,
            totalAscent = smoothedAltitude.last().ascentM,
            totalDescent = smoothedAltitude.last().descentM,
        )
    }

    private fun buildSummaryScalarUpdates(
        smoothedOdometry: List<SmoothedOdometryPoint>?,
        smoothedAltitude: List<SmoothedAltitudeSlopePoint>?,
        odomPayload: SummaryOdometryPayload,
        altPayload: SummaryAltitudePayload,
        authoritativeAvgSpeed: Double?,
    ): ContentValues = ContentValues().apply {
        if (smoothedOdometry != null) {
            put(WorkoutSummaries.DISTANCE_TOTAL_m, odomPayload.totalDistance)
            if (authoritativeAvgSpeed != null) put(WorkoutSummaries.SPEED_AVERAGE_mps, authoritativeAvgSpeed)
        }
        if (smoothedAltitude != null) {
            put(WorkoutSummaries.ASCENDING, altPayload.totalAscent)
            put(WorkoutSummaries.DESCENDING, altPayload.totalDescent)
        }
    }

    @Suppress("LongParameterList")
    private fun syncPostCommitLaps(
        context: Context,
        workoutId: Long,
        rawRows: List<RawSampleRow>,
        smoothedOdometry: List<SmoothedOdometryPoint>?,
        totalDistance: Double,
        rdPlan: ErtsRunningDynamicsRecomputer.ErtsRunningDynamicsPlan?,
    ) {
        if (!smoothedOdometry.isNullOrEmpty()) {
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

    fun computeAuthoritativeAverageSpeedMps(
        totalDistanceM: Double,
        timeActiveSec: Int?,
        smoothedOdometry: List<SmoothedOdometryPoint>,
        pauseGapMask: BooleanArray? = null,
    ): Double {
        val summarySpeed = computeSummarySpeedOrNull(totalDistanceM, timeActiveSec)
        val intervalSpeed = if (summarySpeed == null) {
            computeActiveIntervalSpeedOrNull(smoothedOdometry, pauseGapMask)
        } else {
            null
        }
        return summarySpeed ?: intervalSpeed ?: computeMeanPointSpeed(smoothedOdometry)
    }

    private fun computeSummarySpeedOrNull(totalDistanceM: Double, timeActiveSec: Int?): Double? {
        if (timeActiveSec == null || timeActiveSec <= 0 || !isNonNegativeFinite(totalDistanceM)) return null
        val speed = totalDistanceM / timeActiveSec.toDouble()
        return speed.takeIf(::isNonNegativeFinite)
    }

    private fun computeActiveIntervalSpeedOrNull(
        smoothedOdometry: List<SmoothedOdometryPoint>,
        pauseGapMask: BooleanArray?,
    ): Double? {
        if (smoothedOdometry.size < 2) return null
        var activeDistM = 0.0
        var activeDtSec = 0.0
        for (i in 1 until smoothedOdometry.size) {
            val isPause = pauseGapMask != null && i < pauseGapMask.size && pauseGapMask[i]
            val dtSec = (smoothedOdometry[i].timestampMs - smoothedOdometry[i - 1].timestampMs) / MS_PER_SEC
            val stepDist = smoothedOdometry[i].deltaDistanceMeters
            val validWindow = !isPause && dtSec > 0.0 && dtSec <= MAX_ACTIVE_SAMPLE_GAP_SEC
            if (validWindow && isNonNegativeFinite(stepDist)) {
                activeDistM += stepDist
                activeDtSec += dtSec
            }
        }
        return if (activeDtSec > 0.0) (activeDistM / activeDtSec).takeIf(::isNonNegativeFinite) else null
    }

    private fun computeMeanPointSpeed(smoothedOdometry: List<SmoothedOdometryPoint>): Double {
        var finiteSum = 0.0
        var finiteCount = 0
        for (pt in smoothedOdometry) {
            if (isNonNegativeFinite(pt.speedMps)) {
                finiteSum += pt.speedMps
                finiteCount++
            }
        }
        return if (finiteCount > 0) finiteSum / finiteCount else 0.0
    }

    private fun isNonNegativeFinite(value: Double): Boolean = value.isFinite() && value >= 0.0

    @Suppress("LongParameterList")
    private fun updateExtrema(
        summariesManager: WorkoutSummariesDatabaseManager,
        summariesDb: SQLiteDatabase,
        workoutId: Long,
        rawRows: List<RawSampleRow>,
        smoothedOdometry: List<SmoothedOdometryPoint>?,
        smoothedAltitude: List<SmoothedAltitudeSlopePoint>?,
        authoritativeAvgSpeed: Double? = null,
        pauseGapMask: BooleanArray? = null,
    ) {
        summariesDb.inTransaction {
            if (!smoothedOdometry.isNullOrEmpty()) {
                val maxSpeed = smoothedOdometry.maxOfOrNull { it.speedMps } ?: 0.0
                val avgSpeed = authoritativeAvgSpeed
                    ?: computeAuthoritativeAverageSpeedMps(
                        totalDistanceM = smoothedOdometry.sumOf { it.deltaDistanceMeters },
                        timeActiveSec = null,
                        smoothedOdometry = smoothedOdometry,
                        pauseGapMask = pauseGapMask,
                    )
                summariesManager.updateExtremaValue(
                    summariesDb, workoutId, SensorType.SPEED_mps, ExtremaType.MAX, maxSpeed, null,
                )
                summariesManager.updateExtremaValue(
                    summariesDb, workoutId, SensorType.SPEED_mps, ExtremaType.AVG, avgSpeed, null,
                )

                val validIndices = rawRows.indices.filter { i -> hasOutputGnssFix(rawRows[i]) }
                if (validIndices.isNotEmpty()) {
                    val startPt = smoothedOdometry[validIndices.first()]
                    val endPt = smoothedOdometry[validIndices.last()]
                    val startPos = LatLng(startPt.latitude, startPt.longitude)
                    val endPos = LatLng(endPt.latitude, endPt.longitude)
                    summariesManager.updateExtremaValue(
                        summariesDb, workoutId, SensorType.LATITUDE, ExtremaType.START, startPos.latitude, startPos,
                    )
                    summariesManager.updateExtremaValue(
                        summariesDb, workoutId, SensorType.LONGITUDE, ExtremaType.START, startPos.longitude, startPos,
                    )
                    summariesManager.updateExtremaValue(
                        summariesDb, workoutId, SensorType.LATITUDE, ExtremaType.END, endPos.latitude, endPos,
                    )
                    summariesManager.updateExtremaValue(
                        summariesDb, workoutId, SensorType.LONGITUDE, ExtremaType.END, endPos.longitude, endPos,
                    )
                }
            }

            if (!smoothedAltitude.isNullOrEmpty()) {
                val alts = smoothedAltitude.map { it.altitudeM }
                summariesManager.updateExtremaValue(
                    summariesDb, workoutId, SensorType.ALTITUDE, ExtremaType.MIN, alts.minOrNull() ?: 0.0, null,
                )
                summariesManager.updateExtremaValue(
                    summariesDb, workoutId, SensorType.ALTITUDE, ExtremaType.MAX, alts.maxOrNull() ?: 0.0, null,
                )
                summariesManager.updateExtremaValue(
                    summariesDb, workoutId, SensorType.ALTITUDE, ExtremaType.AVG, alts.average(), null,
                )

                val slopes = smoothedAltitude.map { it.slopePercent }
                summariesManager.updateExtremaValue(
                    summariesDb, workoutId, SensorType.SLOPE, ExtremaType.MIN, slopes.minOrNull() ?: 0.0, null,
                )
                summariesManager.updateExtremaValue(
                    summariesDb, workoutId, SensorType.SLOPE, ExtremaType.MAX, slopes.maxOrNull() ?: 0.0, null,
                )
            }
        }
    }

    fun isSmoothedOutputSane(
        rawRows: List<RawSampleRow>,
        smoothedOdometry: List<SmoothedOdometryPoint>?,
        smoothedAltitude: List<SmoothedAltitudeSlopePoint>?,
        odometryRefinement: RawSidecarPdrRtsRefiner.RefinementResult? = null,
    ): Boolean = (smoothedOdometry == null || isOdometrySane(rawRows, smoothedOdometry, odometryRefinement)) &&
        (smoothedAltitude == null || isAltitudeSane(smoothedAltitude))

    private fun isNonFinite(vararg values: Double): Boolean = values.any { it.isNaN() || it.isInfinite() }

    @Suppress("ReturnCount")
    private fun isOdometrySane(
        rawRows: List<RawSampleRow>,
        smoothedOdometry: List<SmoothedOdometryPoint>,
        odometryRefinement: RawSidecarPdrRtsRefiner.RefinementResult? = null,
    ): Boolean {
        var cumulativeDist = 0.0
        for (pt in smoothedOdometry) {
            if (isNonFinite(pt.speedMps, pt.latitude, pt.longitude, pt.deltaDistanceMeters)) {
                Log.w(TAG, "Sanity check failed: Non-finite value in smoothed odometry point")
                return false
            }
            if (pt.speedMps > ErtsPostWorkoutRecomputer.MAX_PLAUSIBLE_SPEED_MPS || pt.speedMps < 0.0) {
                Log.w(TAG, "Sanity check failed: Non-physical smoothed speed: ${pt.speedMps} m/s")
                return false
            }
            val inBounds = pt.latitude in MIN_LAT..MAX_LAT && pt.longitude in MIN_LNG..MAX_LNG
            if (!inBounds) {
                Log.w(TAG, "Sanity check failed: Smoothed coordinates out of bounds: (${pt.latitude}, ${pt.longitude})")
                return false
            }
            cumulativeDist += pt.deltaDistanceMeters
        }

        if (cumulativeDist > ErtsPostWorkoutRecomputer.MAX_PLAUSIBLE_WORKOUT_DISTANCE_M) {
            Log.w(TAG, "Sanity check failed: Total smoothed distance exceeds 1,000 km: $cumulativeDist m")
            return false
        }

        val rawRefDist = estimateRawReferenceDistanceMeters(rawRows)
        if (odometryRefinement?.usedRawSidecarPdr == true) {
            return RawSidecarPdrRtsRefiner.isRefinedDistanceSane(
                cumulativeDist,
                rawRefDist,
                ErtsPostWorkoutRecomputer.MIN_RAW_DISTANCE_FOR_DIVERGENCE_CHECK_M,
                odometryRefinement,
            )
        }
        return checkDistanceDivergence(cumulativeDist, rawRefDist)
    }

    private fun checkDistanceDivergence(cumulativeDist: Double, rawRefDist: Double?): Boolean = when {
        rawRefDist == null || rawRefDist < ErtsPostWorkoutRecomputer.MIN_RAW_DISTANCE_FOR_DIVERGENCE_CHECK_M -> true
        cumulativeDist > rawRefDist * ErtsPostWorkoutRecomputer.MAX_DISTANCE_DIVERGENCE_FACTOR -> {
            Log.w(
                TAG,
                "Sanity check failed: Smoothed distance ($cumulativeDist m) diverges > " +
                    "${ErtsPostWorkoutRecomputer.MAX_DISTANCE_DIVERGENCE_FACTOR}x " +
                    "from raw estimate ($rawRefDist m)",
            )
            false
        }
        cumulativeDist < rawRefDist * ErtsPostWorkoutRecomputer.MIN_DISTANCE_DIVERGENCE_FACTOR -> {
            Log.w(
                TAG,
                "Sanity check failed: Smoothed distance ($cumulativeDist m) collapsed < " +
                    "${ErtsPostWorkoutRecomputer.MIN_DISTANCE_DIVERGENCE_FACTOR}x of raw estimate ($rawRefDist m)",
            )
            false
        }
        else -> true
    }

    private fun estimateRawReferenceDistanceMeters(rawRows: List<RawSampleRow>): Double? {
        if (rawRows.size < 2) return null
        return computeRawDistanceDeltaOrNull(rawRows) ?: integrateRawSpeedDistanceOrNull(rawRows)
    }

    private fun computeRawDistanceDeltaOrNull(rawRows: List<RawSampleRow>): Double? {
        val validDistances = rawRows.mapNotNull { row ->
            row.rawDistanceM?.takeIf(::isNonNegativeFinite)
        }
        val delta = if (validDistances.size >= 2) validDistances.last() - validDistances.first() else 0.0
        return delta.takeIf { it > 0.0 }
    }

    private fun integrateRawSpeedDistanceOrNull(rawRows: List<RawSampleRow>): Double? {
        var integratedDist = 0.0
        for (i in 1 until rawRows.size) {
            val dtSec = (rawRows[i].timestampMs - rawRows[i - 1].timestampMs) / MS_PER_SEC
            val speed = rawRows[i].speedMps ?: rawRows[i - 1].speedMps
            val validStep = !ErtsSampleTimingReconstructor.isPauseBoundary(rawRows, i) &&
                dtSec > 0.0 &&
                dtSec <= MAX_ACTIVE_SAMPLE_GAP_SEC
            val validSpeed = speed?.takeIf { it.isFinite() && it > 0.0 }
            if (validStep && validSpeed != null) {
                integratedDist += validSpeed * dtSec
            }
        }
        return integratedDist.takeIf { it > 0.0 }
    }

    @Suppress("ReturnCount")
    private fun isAltitudeSane(smoothedAltitude: List<SmoothedAltitudeSlopePoint>): Boolean {
        for (alt in smoothedAltitude) {
            if (isNonFinite(alt.altitudeM, alt.slopePercent, alt.verticalSpeedMps, alt.ascentM, alt.descentM)) {
                Log.w(TAG, "Sanity check failed: Non-finite value in smoothed altitude point")
                return false
            }
            val altInBounds = alt.altitudeM in ErtsPostWorkoutRecomputer.MIN_PLAUSIBLE_ALTITUDE_M..
                ErtsPostWorkoutRecomputer.MAX_PLAUSIBLE_ALTITUDE_M
            if (!altInBounds) {
                Log.w(TAG, "Sanity check failed: Smoothed altitude out of physical bounds: ${alt.altitudeM} m")
                return false
            }
            if (alt.ascentM > ErtsPostWorkoutRecomputer.MAX_PLAUSIBLE_ASCENT_M ||
                alt.descentM > ErtsPostWorkoutRecomputer.MAX_PLAUSIBLE_ASCENT_M
            ) {
                Log.w(TAG, "Sanity check failed: Smoothed ascent/descent exceeds 20,000 m")
                return false
            }
        }
        return true
    }
}
