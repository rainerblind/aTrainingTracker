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
import com.atrainingtracker.banalservice.odometry.AttFusedStepLengthEstimator
import com.atrainingtracker.banalservice.odometry.PhoneCarriageMode
import com.atrainingtracker.banalservice.odometry.SmoothedOdometryPoint
import com.atrainingtracker.banalservice.sensor.RunningDynamicsMath
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.database.inTransaction
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation

/**
 * Post-workout ERTS Running Dynamics recomputation and per-lap `Laps.db` v4 aggregator
 * (`REQ-FIL-075.3`, `ATT-10011`). Zero upward `.ui.*` imports.
 */
@Suppress("TooManyFunctions", "LongParameterList", "CyclomaticComplexMethod", "TooGenericExceptionCaught")
object ErtsRunningDynamicsRecomputer {
    private const val TAG = "ErtsRdRecomputer"

    internal class ErtsRunningDynamicsPlan(
        val hasActiveHardwareStepLength: Boolean, val hasActiveHardwareVerticalRatio: Boolean,
        val shouldUpdateStepLength: Boolean, val shouldUpdateVerticalRatio: Boolean,
        val stepLengthSeries: Array<Double?>, val verticalRatioSeries: Array<Double?>,
        val voSeries: Array<Double?>, val gctSeries: Array<Double?>, val gctbSeries: Array<Double?>,
        val hasAnyRdData: Boolean
    )

    private class RdAccumulator {
        private var voSum = 0.0; private var voN = 0; private var gctSum = 0.0; private var gctN = 0
        private var gctbSum = 0.0; private var gctbN = 0; private var slSum = 0.0; private var slN = 0
        private var vrSum = 0.0; private var vrN = 0

        fun add(vo: Double?, gct: Double?, gctb: Double?, sl: Double?, vr: Double?) {
            val vVo = vo?.takeIf(RunningDynamicsMath::isValidVerticalOscillationCm)?.also { voSum += it; voN++ }
            gct?.takeIf(RunningDynamicsMath::isValidGroundContactTimeMs)?.let { gctSum += it; gctN++ }
            gctb?.takeIf(RunningDynamicsMath::isValidGroundContactBalancePct)?.let { gctbSum += it; gctbN++ }
            val vSl = sl?.takeIf(RunningDynamicsMath::isValidStepLengthM)?.also { slSum += it; slN++ }
            RunningDynamicsMath.resolveVerticalRatioPct(vr, vVo, vSl)?.let { vrSum += it; vrN++ }
        }

        fun toLapRdOrNull(): LapRunningDynamics? {
            val avgVo = if (voN > 0) voSum / voN else null; val avgSl = if (slN > 0) slSum / slN else null
            val avgVr = RunningDynamicsMath.resolveVerticalRatioPct(if (vrN > 0) vrSum / vrN else null, avgVo, avgSl)
            return LapRunningDynamics(
                avgVo, if (gctN > 0) gctSum / gctN else null, if (gctbN > 0) gctbSum / gctbN else null, avgSl, avgVr
            ).takeIf { it.hasAnyValue() }
        }
    }

    /** Returns true iff [colName] is an external hardware `STEP_LENGTH (<device>)` column. */
    @JvmStatic fun isHardwareStepLengthColumn(colName: String): Boolean = isHwRdCol(colName, SensorType.STEP_LENGTH)
    /** Returns true iff [colName] is an external hardware `VERTICAL_RATIO (<device>)` column. */
    @JvmStatic fun isHardwareVerticalRatioColumn(colName: String): Boolean =
        isHwRdCol(colName, SensorType.VERTICAL_RATIO)
    private fun isHwRdCol(colName: String, type: SensorType): Boolean =
        colName.startsWith("${type.name} (", true) && colName.endsWith(")") && !colName.contains("att_fused", true)
    private val rdCanonicalCols = listOf(
        SensorType.VERTICAL_OSCILLATION, SensorType.GROUND_CONTACT_TIME,
        SensorType.GROUND_CONTACT_BALANCE, SensorType.STEP_LENGTH, SensorType.VERTICAL_RATIO
    ).map(SensorType::name)
    private fun quoteCol(col: String): String = "\"${col.replace("\"", "\"\"")}\""
    internal fun preparePlan(
        db: SQLiteDatabase, tableName: String, sportType: BSportType,
        rawRows: List<ErtsPostWorkoutRecomputer.RawSampleRow>,
        smoothedOdometry: List<SmoothedOdometryPoint>?, pauseBoundaryMask: BooleanArray
    ): ErtsRunningDynamicsPlan {
        val n = rawRows.size; val cad = arrayOfNulls<Double>(n); val vos = arrayOfNulls<Double>(n)
        val gcts = arrayOfNulls<Double>(n); val gctbs = arrayOfNulls<Double>(n)
        val recSl = arrayOfNulls<Double>(n); val recVr = arrayOfNulls<Double>(n)
        val cols = SqliteSchemaUtils.getTableColumnNames(db, tableName)
        val hasSlCol = SensorType.STEP_LENGTH.name in cols; val hasVrCol = SensorType.VERTICAL_RATIO.name in cols
        val hwSlCols = cols.filter(::isHardwareStepLengthColumn)
        val hwVrCols = cols.filter(::isHardwareVerticalRatioColumn)
        val baseCols = (listOf(SensorType.CADENCE.name) + rdCanonicalCols).filter(cols::contains)
        val proj = (baseCols + hwSlCols + hwVrCols).distinct().map(::quoteCol).toTypedArray()
        var hasHwSl = false; var hasHwVr = false
        if (proj.isNotEmpty() && n > 0) {
            db.query(tableName, proj, null, null, null, null, "${WorkoutSamplesDbHelper.C_ID} ASC").use { c ->
                val idx = { s: SensorType -> c.getColumnIndex(s.name) }
                val cadI = idx(SensorType.CADENCE); val voI = idx(SensorType.VERTICAL_OSCILLATION)
                val gctI = idx(SensorType.GROUND_CONTACT_TIME); val gctbI = idx(SensorType.GROUND_CONTACT_BALANCE)
                val slI = idx(SensorType.STEP_LENGTH); val vrI = idx(SensorType.VERTICAL_RATIO)
                val hwSlIdx = hwSlCols.map(c::getColumnIndex).filter { it >= 0 }
                val hwVrIdx = hwVrCols.map(c::getColumnIndex).filter { it >= 0 }
                val isSl = { x: Int -> RunningDynamicsMath.isValidStepLengthM(readFiniteDouble(c, x)) }
                val isVr = { x: Int -> RunningDynamicsMath.isValidVerticalRatioPct(readFiniteDouble(c, x)) }
                var i = 0
                while (c.moveToNext() && i < n) {
                    cad[i] = readFiniteDouble(c, cadI); vos[i] = readFiniteDouble(c, voI)
                    gcts[i] = readFiniteDouble(c, gctI); gctbs[i] = readFiniteDouble(c, gctbI)
                    recSl[i] = readFiniteDouble(c, slI); recVr[i] = readFiniteDouble(c, vrI)
                    hasHwSl = hasHwSl || hwSlIdx.any(isSl)
                    hasHwVr = hasHwVr || hwVrIdx.any(isVr)
                    i++
                }
            }
        }
        return buildPlan(sportType, rawRows, smoothedOdometry, pauseBoundaryMask, cad, vos, gcts, gctbs,
            recSl, recVr, hasHwSl, hasHwVr, hasSlCol, hasVrCol)
    }
    private fun buildPlan(
        sportType: BSportType, rawRows: List<ErtsPostWorkoutRecomputer.RawSampleRow>,
        smoothedOdometry: List<SmoothedOdometryPoint>?, pauseMask: BooleanArray,
        cad: Array<Double?>, vos: Array<Double?>, gcts: Array<Double?>, gctbs: Array<Double?>,
        recSl: Array<Double?>, recVr: Array<Double?>,
        hasHwSl: Boolean, hasHwVr: Boolean, hasSlCol: Boolean, hasVrCol: Boolean
    ): ErtsRunningDynamicsPlan {
        val n = rawRows.size; val recompute = sportType == BSportType.RUN && smoothedOdometry != null && !hasHwSl
        val effSl: Array<Double?>; val effVr: Array<Double?>; val updSl: Boolean; val updVr: Boolean
        if (recompute) {
            val spds = DoubleArray(n) { smoothedOdometry.getOrNull(it)?.speedMps ?: Double.NaN }
            val stat = BooleanArray(n) {
                rawRows[it].effectiveCarriageMode == PhoneCarriageMode.STATIONARY ||
                    !spds[it].isFinite() || spds[it] < AttFusedStepLengthEstimator.MIN_SPEED_MPS
            }
            val batch = AttFusedStepLengthEstimator.recomputeBatch(sportType, spds, cad, vos, stat, pauseMask)
            effSl = batch.stepLengthM; effVr = if (!hasHwVr) batch.verticalRatioPct else recVr
            updSl = effSl.any { it != null } || hasSlCol; updVr = !hasHwVr && (effVr.any { it != null } || hasVrCol)
        } else { effSl = recSl; effVr = recVr; updSl = false; updVr = false }
        val anyRd = (0 until n).any {
            vos[it] != null || gcts[it] != null || gctbs[it] != null || effSl[it] != null || effVr[it] != null
        }
        return ErtsRunningDynamicsPlan(hasHwSl, hasHwVr, updSl, updVr, effSl, effVr, vos, gcts, gctbs, anyRd)
    }
    @Suppress("LongParameterList")
    internal fun ensureAndCollectCanonicalColumns(
        db: SQLiteDatabase,
        table: String,
        existing: Set<String>,
        plan: ErtsRunningDynamicsPlan,
        outCols: MutableList<String>,
        ensureColumn: (SQLiteDatabase, String, String, String, String?) -> Boolean = ::defaultEnsureColumn
    ) {
        val sl = SensorType.STEP_LENGTH.name
        val vr = SensorType.VERTICAL_RATIO.name
        ensureCol(db, table, existing, sl, plan.shouldUpdateStepLength, plan.stepLengthSeries, outCols, ensureColumn)
        ensureCol(
            db, table, existing, vr, plan.shouldUpdateVerticalRatio, plan.verticalRatioSeries, outCols, ensureColumn
        )
    }

    @Suppress("LongParameterList")
    private fun ensureCol(
        db: SQLiteDatabase,
        table: String,
        existing: Set<String>,
        col: String,
        shouldUpdate: Boolean,
        series: Array<Double?>,
        outCols: MutableList<String>,
        ensureColumn: (SQLiteDatabase, String, String, String, String?) -> Boolean
    ) {
        if (!shouldUpdate) return
        if (existing.contains(col)) {
            outCols.add(col)
        } else if (series.any { it != null } && ensureColumn(db, table, col, "real", null)) {
            outCols.add(col)
        }
    }

    private fun defaultEnsureColumn(
        db: SQLiteDatabase,
        table: String,
        col: String,
        sqlType: String,
        defaultSql: String?
    ): Boolean = SqliteSchemaUtils.addColumnIfNotExistsLenient(db, table, col, sqlType, defaultSql) ||
        SqliteSchemaUtils.hasColumn(db, table, col)
    internal fun bindRdColumn(
        stmt: SQLiteStatement, bindIdx: Int, col: String, plan: ErtsRunningDynamicsPlan, rowIndex: Int
    ): Boolean {
        val v = when (col) {
            SensorType.STEP_LENGTH.name -> plan.stepLengthSeries.getOrNull(rowIndex)
            SensorType.VERTICAL_RATIO.name -> plan.verticalRatioSeries.getOrNull(rowIndex)
            else -> return false
        }
        if (v != null && v.isFinite()) stmt.bindDouble(bindIdx, v) else stmt.bindNull(bindIdx)
        return true
    }
    internal fun persistSummaryExtrema(
        mgr: WorkoutSummariesDatabaseManager,
        db: SQLiteDatabase,
        workoutId: Long,
        plan: ErtsRunningDynamicsPlan
    ) {
        if (!plan.shouldUpdateStepLength && !plan.shouldUpdateVerticalRatio) return
        val updated = mutableSetOf<SensorType>()
        val sl = SensorType.STEP_LENGTH; val vr = SensorType.VERTICAL_RATIO
        if (plan.shouldUpdateStepLength && persistExtrema(mgr, db, workoutId, sl, plan.stepLengthSeries)) {
            updated.add(sl)
        }
        if (plan.shouldUpdateVerticalRatio && persistExtrema(mgr, db, workoutId, vr, plan.verticalRatioSeries)) {
            updated.add(vr)
        }
        if (updated.isNotEmpty()) mgr.saveAccumulatedSensorTypes(db, workoutId, updated)
    }

    internal fun syncLaps(
        context: Context,
        workoutId: Long,
        rawRows: List<ErtsPostWorkoutRecomputer.RawSampleRow>,
        plan: ErtsRunningDynamicsPlan
    ) {
        val slOrVrUpdated = plan.shouldUpdateStepLength || plan.shouldUpdateVerticalRatio
        if (!plan.hasAnyRdData && !slOrVrUpdated) return
        val perLap = LinkedHashMap<Long, RdAccumulator>(); val session = RdAccumulator()
        val observedLaps = LinkedHashSet<Long>()
        for (i in rawRows.indices) {
            val vo = plan.voSeries[i]; val gct = plan.gctSeries[i]; val gctb = plan.gctbSeries[i]
            val sl = plan.stepLengthSeries[i]; val vr = plan.verticalRatioSeries[i]
            session.add(vo, gct, gctb, sl, vr)
            val lapNr = rawRows[i].lapNr
            if (lapNr != null && lapNr > 0L) {
                observedLaps.add(lapNr)
                perLap.getOrPut(lapNr) { RdAccumulator() }.add(vo, gct, gctb, sl, vr)
            }
        }
        val clearedLaps = if (slOrVrUpdated) {
            observedLaps.filterTo(LinkedHashSet()) { perLap[it]?.toLapRdOrNull() == null }
                .also { if (observedLaps.isEmpty() && session.toLapRdOrNull() == null) it.add(1L) }
        } else emptySet()
        syncAccToLapsDb(context, workoutId, perLap, session, clearedLaps)
    }

    internal fun updateSummariesAndLaps(
        context: Context, mgr: WorkoutSummariesDatabaseManager, db: SQLiteDatabase,
        workoutId: Long, rawRows: List<ErtsPostWorkoutRecomputer.RawSampleRow>, plan: ErtsRunningDynamicsPlan
    ) {
        if (plan.shouldUpdateStepLength || plan.shouldUpdateVerticalRatio) {
            db.inTransaction { persistSummaryExtrema(mgr, db, workoutId, plan) }
        }
        syncLaps(context, workoutId, rawRows, plan)
    }

    /** Recomputes per-lap [LapRunningDynamics] from `WorkoutSamples.db` and syncs `Laps.db` v4 (`REQ-FIL-075.3`). */
    @JvmStatic fun refreshLapRunningDynamicsFromSamples(context: Context, workoutId: Long, baseFileName: String?) {
        val mgr = if (workoutId > 0L && !baseFileName.isNullOrBlank()) {
            WorkoutSamplesDatabaseManager.getInstance(context)
        } else null
        if (mgr == null || !mgr.existsTable(baseFileName)) return
        val perLap = LinkedHashMap<Long, RdAccumulator>(); val session = RdAccumulator()
        try {
            val table = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
            val cols = SqliteSchemaUtils.getTableColumnNames(mgr.database, table)
            val rdCols = rdCanonicalCols.filter(cols::contains)
            if (rdCols.isEmpty()) return
            val proj = (listOfNotNull(SensorType.LAP_NR.name.takeIf(cols::contains)) + rdCols)
                .map(::quoteCol).toTypedArray()
            val hasRd = mgr.database.query(
                table, proj, null, null, null, null, "${WorkoutSamplesDbHelper.C_ID} ASC"
            ).use { readLapAccumulatorsFromCursor(it, perLap, session) }
            if (hasRd) syncAccToLapsDb(context, workoutId, perLap, session, emptySet())
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.w(TAG, "Failed refreshing Laps.db Running Dynamics for workout $workoutId: ${e.message}")
        }
    }
    private fun readLapAccumulatorsFromCursor(
        c: Cursor, perLap: MutableMap<Long, RdAccumulator>, session: RdAccumulator
    ): Boolean {
        val idx = { s: SensorType -> c.getColumnIndex(s.name) }
        val lapI = idx(SensorType.LAP_NR); val voI = idx(SensorType.VERTICAL_OSCILLATION)
        val gctI = idx(SensorType.GROUND_CONTACT_TIME); val gctbI = idx(SensorType.GROUND_CONTACT_BALANCE)
        val slI = idx(SensorType.STEP_LENGTH); val vrI = idx(SensorType.VERTICAL_RATIO)
        if (maxOf(voI, gctI, gctbI, slI, vrI) < 0) return false
        while (c.moveToNext()) {
            val vo = readFiniteDouble(c, voI); val gct = readFiniteDouble(c, gctI)
            val gctb = readFiniteDouble(c, gctbI); val sl = readFiniteDouble(c, slI)
            val vr = readFiniteDouble(c, vrI); session.add(vo, gct, gctb, sl, vr)
            val lapNr = if (lapI >= 0 && !c.isNull(lapI)) c.getLong(lapI) else -1L
            if (lapNr > 0L) perLap.getOrPut(lapNr) { RdAccumulator() }.add(vo, gct, gctb, sl, vr)
        }
        return true
    }
    private fun syncAccToLapsDb(
        ctx: Context, wId: Long, perLap: Map<Long, RdAccumulator>, s: RdAccumulator, cleared: Set<Long>
    ) {
        val rdMap = LinkedHashMap<Long, LapRunningDynamics>()
        for ((lapNr, acc) in perLap) acc.toLapRdOrNull()?.let { rdMap[lapNr] = it }
        LapsDatabaseManager.getInstance(ctx).syncLapRunningDynamics(wId, rdMap, s.toLapRdOrNull(), cleared)
    }
    private fun persistExtrema(
        mgr: WorkoutSummariesDatabaseManager, db: SQLiteDatabase, wId: Long, sensor: SensorType, series: Array<Double?>
    ): Boolean {
        var min = Double.MAX_VALUE; var max = -Double.MAX_VALUE; var sum = 0.0; var count = 0
        for (v in series) if (v != null && v.isFinite()) { min = minOf(min, v); max = maxOf(max, v); sum += v; count++ }
        if (count == 0) {
            val where = "${WorkoutSummaries.WORKOUT_ID} = ? AND ${WorkoutSummaries.SENSOR_TYPE} = ?"
            db.delete(WorkoutSummaries.TABLE_EXTREMA_VALUES, where, arrayOf(wId.toString(), sensor.name)); return false
        }
        mgr.updateExtremaValue(db, wId, sensor, ExtremaType.MIN, min, null)
        mgr.updateExtremaValue(db, wId, sensor, ExtremaType.MAX, max, null)
        mgr.updateExtremaValue(db, wId, sensor, ExtremaType.AVG, sum / count, null, count); return true
    }
    private fun readFiniteDouble(cursor: Cursor, colIdx: Int): Double? =
        if (colIdx >= 0 && !cursor.isNull(colIdx)) cursor.getDouble(colIdx).takeIf { it.isFinite() } else null
}
