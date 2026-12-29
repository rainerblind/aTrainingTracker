/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.atrainingtracker.trainingtracker.database

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.util.Log
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.trainingtracker.database.LapsDatabaseManager.Laps
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.util.NumericalEncodingUtils
import com.atrainingtracker.trainingtracker.util.StreamSummaryCalculator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.TreeMap

/**
 * Crash-safe, idempotent, non-destructive historical distance-offset backfill (`REQ-MIG-073.3`,
 * `REQ-MIG-073.4`, `ATT-10735`). Strictly DB-only (`0` `.ui.*` imports). Commits the detection-signal
 * DB LAST (`Summaries -> Laps -> Samples -> .done` for sample-backed; `Laps -> Summaries -> .done`
 * for summary-only).
 */
object DistanceOffsetBackfillHelper {

    private const val TAG = "DistanceOffsetBackfill"
    const val MIN_OFFSET_METERS: Double = 50.0
    const val BATCH_SIZE: Int = 25
    const val COMPLETION_MARKER_FILE: String = "distance_offset_backfill_v1.done"
    const val AFTER_RESTORE_MARKER_FILE: String = "distance_offset_backfill_after_restore.flag"

    private const val SUMMARY_STEP_RATIO_MIN: Double = 1.5
    private const val LAP_EXCESS_EPSILON_M: Double = 1.0
    private const val DEVICE_DISTANCE_PREFIX: String = "DISTANCE_m ("
    private const val CAND_COL_DIST = 2
    private const val CAND_COL_TIME = 3
    private const val CAND_COL_DIST_STREAM = 4
    private const val CAND_COL_ALT_STREAM = 5
    private const val LAP_COL_TIME = 2
    private const val LAP_COL_DIST = 3
    private const val SERIES_COL_LAP_WITH_ALT = 2

    private val lock = Any()
    private var isRunning: Boolean = false
    private var requestGeneration: Long = 0L

    private data class CandidateRow(
        val workoutId: Long, val fileBaseName: String?, val distanceTotalM: Double,
        val activeTimeS: Int, val distanceStream: String?, val hasAltitudeStream: Boolean
    )

    private data class LapRow(val rowId: Long, val lapNr: Long, val timeTotalS: Int, val distanceTotalM: Double)

    private data class RepairPlan(
        val workoutId: Long, val offsetMeters: Double, val correctedDistanceM: Double,
        val correctedAvgSpeedMps: Double, val encodedDistanceStream: String, val encodedAltitudeStream: String?,
        val lapEndByLapNr: Map<Long, Double>?, val sampleTableName: String?,
        val sampleColumnOffsets: List<Pair<String, Double>>
    )

    private data class ScanResult(val repairedWorkoutIds: List<Long>, val completedCleanly: Boolean)

    private data class NormalizedSampleSeries(
        val distances: List<Double>, val altitudes: List<Double>?, val lapEndByLapNr: Map<Long, Double>?
    )

    private fun getMarkerFile(context: Context, fileName: String): File? {
        val dir = try { (context.applicationContext ?: context).filesDir } catch (_: Exception) { null }
        return if (dir == null || dir.path.isNullOrEmpty()) null else File(dir, fileName)
    }

    private fun writeMarkerFile(file: File?, label: String): Boolean {
        if (file == null) return false
        return try {
            file.parentFile?.mkdirs()
            FileOutputStream(file, false).use { fos ->
                fos.write("1\n".toByteArray(Charsets.UTF_8)); fos.flush(); fos.fd.sync()
            }
            true
        } catch (e: IOException) { Log.w(TAG, "Failed writing $label marker file", e); false }
        catch (e: SecurityException) { Log.w(TAG, "Permission error writing $label marker file", e); false }
    }

    private fun deleteMarkerIfExists(file: File?) {
        val target = file?.takeIf { it.exists() } ?: return
        if (!target.delete() && target.exists()) Log.w(TAG, "Failed deleting marker file ${target.name}")
    }

    @JvmStatic
    fun markBackfillRequiredAfterRestore(context: Context) = synchronized(lock) {
        requestGeneration++
        writeMarkerFile(getMarkerFile(context, AFTER_RESTORE_MARKER_FILE), "post-restore distance offset")
        Unit
    }

    @JvmStatic
    fun isBackfillCompleted(context: Context): Boolean = synchronized(lock) {
        getMarkerFile(context, COMPLETION_MARKER_FILE)?.exists() == true &&
            getMarkerFile(context, AFTER_RESTORE_MARKER_FILE)?.exists() != true
    }

    /** Executes one-time / post-restore distance-offset backfill on `Dispatchers.IO`. */
    suspend fun backfillIfPending(
        context: Context,
        onWorkoutsRepaired: ((List<Long>) -> Unit)? = null
    ): List<Long> = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext ?: context
        val doneFile = getMarkerFile(appContext, COMPLETION_MARKER_FILE)
        val restoreFile = getMarkerFile(appContext, AFTER_RESTORE_MARKER_FILE)
        val acquired = if (doneFile == null) false else synchronized(lock) {
            val forceAfterRestore = restoreFile?.exists() == true
            if (isRunning || (!forceAfterRestore && doneFile.exists())) false else { isRunning = true; true }
        }
        if (acquired) executeGuardedBackfill(appContext, doneFile, restoreFile, onWorkoutsRepaired) else emptyList()
    }

    /** Synchronous in-session backfill triggered after incremental `.attbackup` merges. */
    @JvmStatic
    @JvmOverloads
    fun backfillAfterIncrementalImport(
        context: Context,
        onWorkoutsRepaired: ((List<Long>) -> Unit)? = null
    ): List<Long> {
        val appContext = context.applicationContext ?: context
        markBackfillRequiredAfterRestore(appContext)
        val acquired = synchronized(lock) { if (isRunning) false else { isRunning = true; true } }
        return if (!acquired) emptyList() else executeGuardedBackfill(
            appContext, getMarkerFile(appContext, COMPLETION_MARKER_FILE),
            getMarkerFile(appContext, AFTER_RESTORE_MARKER_FILE), onWorkoutsRepaired
        )
    }

    /** Purely synchronous, non-destructive, idempotent SQLite core. */
    @JvmStatic
    @JvmOverloads
    fun backfillSynchronous(
        summariesDb: SQLiteDatabase,
        samplesDb: SQLiteDatabase?,
        lapsDb: SQLiteDatabase?,
        onWorkoutsRepaired: ((List<Long>) -> Unit)? = null
    ): List<Long> {
        val acquired = synchronized(lock) {
            if (isRunning) {
                false
            } else {
                isRunning = true
                true
            }
        }
        if (!acquired) return emptyList()
        return try {
            runScan({ summariesDb }, { samplesDb }, { lapsDb }).repairedWorkoutIds.also { ids ->
                if (ids.isNotEmpty()) onWorkoutsRepaired?.invoke(ids)
            }
        } finally {
            synchronized(lock) { isRunning = false }
        }
    }

    internal fun isQualifyingDistanceColumn(columnName: String): Boolean =
        columnName == SensorType.DISTANCE_m.name || columnName.startsWith(DEVICE_DISTANCE_PREFIX)

    private fun quoteIdentifier(identifier: String): String = "\"${identifier.replace("\"", "\"\"")}\""

    private fun executeGuardedBackfill(
        appContext: Context, doneFile: File?, restoreFile: File?, onWorkoutsRepaired: ((List<Long>) -> Unit)?
    ): List<Long> {
        var released = false
        return try {
            val (repairedIds, wasReleased) = runBackfillLoop(appContext, doneFile, restoreFile)
            released = wasReleased
            if (repairedIds.isNotEmpty()) onWorkoutsRepaired?.invoke(repairedIds)
            repairedIds
        } catch (ce: CancellationException) { throw ce }
        catch (e: SQLiteException) { Log.e(TAG, "SQLite error during distance offset backfill", e); emptyList() }
        catch (e: IllegalStateException) { Log.e(TAG, "State error during distance offset backfill", e); emptyList() }
        finally { if (!released) synchronized(lock) { isRunning = false } }
    }

    private fun runBackfillLoop(appContext: Context, doneFile: File?, restoreFile: File?): Pair<List<Long>, Boolean> {
        val summariesProvider: () -> SQLiteDatabase = {
            WorkoutSummariesDatabaseManager.getInstance(appContext).database
        }
        val samplesProvider: () -> SQLiteDatabase? = {
            WorkoutSamplesDatabaseManager.getInstance(appContext).database
        }
        val lapsProvider: () -> SQLiteDatabase? = {
            LapsDatabaseManager.getInstance(appContext).database
        }
        val allRepaired = ArrayList<Long>()
        var released = false
        var keepScanning = true
        while (keepScanning) {
            val scanGen = synchronized(lock) { requestGeneration }
            val result = runScan(summariesProvider, samplesProvider, lapsProvider)
            allRepaired.addAll(result.repairedWorkoutIds)
            if (!result.completedCleanly) {
                keepScanning = false
            } else {
                val wroteDone = writeMarkerFile(doneFile, "distance offset backfill done")
                if (!wroteDone) {
                    keepScanning = false
                } else {
                    keepScanning = synchronized(lock) {
                        if (requestGeneration != scanGen) {
                            true
                        } else {
                            deleteMarkerIfExists(restoreFile)
                            isRunning = false
                            released = true
                            false
                        }
                    }
                }
            }
        }
        return allRepaired to released
    }

    private fun runScan(
        summariesDbProvider: () -> SQLiteDatabase,
        samplesDbProvider: () -> SQLiteDatabase?,
        lapsDbProvider: () -> SQLiteDatabase?
    ): ScanResult {
        val initialSummariesDb = summariesDbProvider()
        val initialSamplesDb = samplesDbProvider()
        val candidates = if (initialSummariesDb.isOpen) loadCandidates(initialSummariesDb) else null
        val sampleTables = when {
            candidates == null -> null
            initialSamplesDb?.isOpen == true -> loadSampleTablesCaseInsensitive(initialSamplesDb)
            else -> emptyMap()
        }
        if (candidates == null || sampleTables == null) return ScanResult(emptyList(), completedCleanly = false)
        val repairedIds = ArrayList<Long>()
        var hadError = false
        for (batch in candidates.chunked(BATCH_SIZE)) {
            val ok = processBatch(
                batch,
                summariesDbProvider(),
                samplesDbProvider(),
                lapsDbProvider(),
                sampleTables,
                repairedIds
            )
            if (!ok) {
                hadError = true
                break
            }
        }
        return ScanResult(repairedIds, completedCleanly = !hadError)
    }

    private fun processBatch(
        batch: List<CandidateRow>,
        summariesDb: SQLiteDatabase,
        samplesDb: SQLiteDatabase?,
        lapsDb: SQLiteDatabase?,
        sampleTables: Map<String, String>,
        repairedIds: MutableList<Long>
    ): Boolean {
        if (!summariesDb.isOpen) return false
        return batch.all { candidate ->
            val plan = buildRepairPlan(candidate, samplesDb, sampleTables)
            val applied = plan == null || applyRepairPlan(plan, summariesDb, samplesDb, lapsDb)
            if (plan != null && applied) {
                repairedIds.add(plan.workoutId)
            }
            applied
        }
    }

    private fun loadCandidates(summariesDb: SQLiteDatabase): List<CandidateRow>? {
        val sql = "SELECT ${WorkoutSummaries.C_ID}, ${WorkoutSummaries.FILE_BASE_NAME}, " +
            "COALESCE(${WorkoutSummaries.DISTANCE_TOTAL_m}, 0.0), COALESCE(${WorkoutSummaries.TIME_ACTIVE_s}, 0), " +
            "${WorkoutSummaries.DISTANCE_STREAM}, ${WorkoutSummaries.ALTITUDE_STREAM} " +
            "FROM ${WorkoutSummaries.TABLE} ORDER BY ${WorkoutSummaries.C_ID} ASC"
        return try {
            summariesDb.rawQuery(sql, null).use(::readCandidateRows)
        } catch (e: SQLiteException) { Log.e(TAG, "Failed querying candidate workouts", e); null }
    }

    private fun readCandidateRows(cursor: Cursor): List<CandidateRow> = buildList {
        while (cursor.moveToNext()) {
            val id = cursor.getLong(0)
            if (id > 0L) {
                val base = if (!cursor.isNull(1)) cursor.getString(1) else null
                val dStream = if (!cursor.isNull(CAND_COL_DIST_STREAM)) cursor.getString(CAND_COL_DIST_STREAM) else null
                val hasAlt = !cursor.isNull(CAND_COL_ALT_STREAM) && cursor.getString(CAND_COL_ALT_STREAM).isNotEmpty()
                val dist = cursor.getDouble(CAND_COL_DIST)
                add(CandidateRow(id, base, dist, cursor.getInt(CAND_COL_TIME), dStream, hasAlt))
            }
        }
    }

    private fun loadSampleTablesCaseInsensitive(samplesDb: SQLiteDatabase): Map<String, String>? = try {
        samplesDb.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table'", null).use(::readTableNames)
    } catch (e: SQLiteException) { Log.e(TAG, "Failed listing sample tables", e); null }

    private fun readTableNames(cursor: Cursor): Map<String, String> = TreeMap<String, String>(
        String.CASE_INSENSITIVE_ORDER
    ).apply { while (cursor.moveToNext()) cursor.getString(0)?.takeIf { it.isNotEmpty() }?.let { this[it] = it } }

    private fun buildRepairPlan(
        candidate: CandidateRow, samplesDb: SQLiteDatabase?, sampleTables: Map<String, String>
    ): RepairPlan? {
        val tableInfo = resolveSampleDistanceTable(candidate.fileBaseName, samplesDb, sampleTables)
        return if (tableInfo != null && samplesDb != null) {
            buildSampleBackedPlan(candidate, samplesDb, tableInfo.first, tableInfo.second)
        } else buildSummaryOnlyPlan(candidate)
    }

    private fun resolveSampleDistanceTable(
        baseName: String?, samplesDb: SQLiteDatabase?, sampleTables: Map<String, String>
    ): Pair<String, Set<String>>? {
        val actual = if (samplesDb?.isOpen == true && !baseName.isNullOrBlank()) sampleTables[baseName] else null
        val tbl = actual?.let { runCatching { WorkoutSamplesDatabaseManager.getTableName(it) }.getOrNull() }
        val cols = if (tbl != null && samplesDb != null) SqliteSchemaUtils.getTableColumnNames(samplesDb, tbl) else null
        return if (tbl != null && cols != null && cols.contains(SensorType.DISTANCE_m.name)) tbl to cols else null
    }

    private fun buildSampleBackedPlan(
        candidate: CandidateRow, samplesDb: SQLiteDatabase, tableName: String, cols: Set<String>
    ): RepairPlan? {
        val primaryOffset = queryFirstFiniteDistance(samplesDb, tableName, SensorType.DISTANCE_m.name)
            ?.takeIf { it >= MIN_OFFSET_METERS }
        val hasAlt = cols.contains(SensorType.ALTITUDE.name) && candidate.hasAltitudeStream
        val hasLap = cols.contains(SensorType.LAP_NR.name)
        val series = primaryOffset?.let { readNormalizedSampleSeries(samplesDb, tableName, it, hasAlt, hasLap) }
        return if (primaryOffset != null && series != null) {
            val colOffsets = collectQualifyingColumnOffsets(samplesDb, tableName, cols, primaryOffset)
            val correctedDist = series.distances.lastOrNull() ?: 0.0
            val correctedSpeed = if (candidate.activeTimeS > 0) correctedDist / candidate.activeTimeS else 0.0
            val encodedDist = StreamSummaryCalculator.encodeDoubleStreamOrEmpty(
                StreamSummaryCalculator.subsampleAnchorPreserving(series.distances)
            )
            val encodedAlt = series.altitudes?.let {
                StreamSummaryCalculator.encodeDoubleStreamOrEmpty(StreamSummaryCalculator.subsampleAnchorPreserving(it))
            }
            RepairPlan(
                candidate.workoutId, primaryOffset, correctedDist, correctedSpeed,
                encodedDist, encodedAlt, series.lapEndByLapNr, tableName, colOffsets
            )
        } else null
    }

    private fun isSummaryOffsetSignificant(decoded: List<Double>, d0: Double): Boolean =
        decoded.size == 1 || d0 > (decoded[1] - d0).coerceAtLeast(0.0) * SUMMARY_STEP_RATIO_MIN

    private fun buildSummaryOnlyPlan(candidate: CandidateRow): RepairPlan? {
        val decoded = candidate.distanceStream?.takeIf { it.isNotEmpty() }
            ?.let { runCatching { NumericalEncodingUtils.decodeDoubles(it) }.getOrNull() }
            ?.takeIf { it.isNotEmpty() }
        val d0 = decoded?.get(0)?.takeIf { it.isFinite() && it >= MIN_OFFSET_METERS }
        return if (decoded != null && d0 != null && isSummaryOffsetSignificant(decoded, d0)) {
            val shifted = decoded.map { raw -> if (raw.isFinite()) (raw - d0).coerceAtLeast(0.0) else 0.0 }
            val correctedDist = if (candidate.distanceTotalM.isFinite() && candidate.distanceTotalM >= d0) {
                (candidate.distanceTotalM - d0).coerceAtLeast(0.0)
            } else shifted.lastOrNull() ?: 0.0
            val correctedSpeed = if (candidate.activeTimeS > 0) correctedDist / candidate.activeTimeS else 0.0
            RepairPlan(
                candidate.workoutId, d0, correctedDist, correctedSpeed,
                StreamSummaryCalculator.encodeDoubleStreamOrEmpty(shifted), null, null, null, emptyList()
            )
        } else null
    }

    private fun queryFirstFiniteDistance(samplesDb: SQLiteDatabase, tableName: String, columnName: String): Double? {
        val col = quoteIdentifier(columnName)
        val idCol = WorkoutSamplesDbHelper.C_ID
        val sql = "SELECT $col FROM $tableName WHERE $col IS NOT NULL ORDER BY $idCol ASC LIMIT 1"
        return try {
            samplesDb.rawQuery(sql, null).use { c -> if (c.moveToFirst()) readFiniteDouble(c, 0) else null }
        } catch (_: SQLiteException) { null }
    }

    private fun collectQualifyingColumnOffsets(
        samplesDb: SQLiteDatabase, tableName: String, cols: Set<String>, primaryOffset: Double
    ): List<Pair<String, Double>> {
        val out = ArrayList<Pair<String, Double>>()
        out.add(SensorType.DISTANCE_m.name to primaryOffset)
        for (col in cols) {
            if (col != SensorType.DISTANCE_m.name && isQualifyingDistanceColumn(col)) {
                val colOffset = queryFirstFiniteDistance(samplesDb, tableName, col)
                if (colOffset != null && colOffset >= MIN_OFFSET_METERS) out.add(col to colOffset)
            }
        }
        return out
    }

    private fun readNormalizedSampleSeries(
        samplesDb: SQLiteDatabase, tableName: String, offsetMeters: Double, includeAlt: Boolean, includeLapNr: Boolean
    ): NormalizedSampleSeries? {
        val distCol = quoteIdentifier(SensorType.DISTANCE_m.name)
        val selectCols = buildList {
            add(distCol)
            if (includeAlt) add(quoteIdentifier(SensorType.ALTITUDE.name))
            if (includeLapNr) add(quoteIdentifier(SensorType.LAP_NR.name))
        }
        val sql = "SELECT ${selectCols.joinToString(", ")} FROM $tableName " +
            "WHERE $distCol IS NOT NULL ORDER BY ${WorkoutSamplesDbHelper.C_ID} ASC"
        val distances = ArrayList<Double>()
        val altitudes = if (includeAlt) ArrayList<Double>() else null
        val lapEndByLapNr = if (includeLapNr) LinkedHashMap<Long, Double>() else null
        return try {
            samplesDb.rawQuery(sql, null).use { cursor ->
                collectNormalizedSampleRows(
                    cursor, offsetMeters, includeAlt, includeLapNr, distances, altitudes, lapEndByLapNr
                )
            }
            val alignedAlts = altitudes?.takeIf { it.size == distances.size && it.isNotEmpty() }
            NormalizedSampleSeries(distances, alignedAlts, lapEndByLapNr?.takeIf { it.isNotEmpty() })
        } catch (e: SQLiteException) {
            Log.w(TAG, "Skipping unreadable sample table $tableName during distance offset backfill", e); null
        }
    }

    private fun readFiniteDouble(cursor: Cursor, colIdx: Int): Double? =
        if (colIdx >= 0 && !cursor.isNull(colIdx)) cursor.getDouble(colIdx).takeIf { it.isFinite() } else null

    private fun recordLapEnd(
        cursor: Cursor, lapColIdx: Int, normDist: Double, lapEndByLapNr: MutableMap<Long, Double>?
    ) {
        if (lapColIdx >= 0 && lapEndByLapNr != null && !cursor.isNull(lapColIdx)) {
            val lapNr = cursor.getLong(lapColIdx)
            val existing = lapEndByLapNr[lapNr]
            if (existing == null || normDist >= existing) lapEndByLapNr[lapNr] = normDist
        }
    }

    @Suppress("LongParameterList")
    private fun collectNormalizedSampleRows(
        cursor: Cursor, offsetMeters: Double, includeAlt: Boolean, includeLapNr: Boolean,
        distances: MutableList<Double>, altitudes: MutableList<Double>?, lapEndByLapNr: MutableMap<Long, Double>?
    ) {
        val altColIdx = if (includeAlt) 1 else -1
        val lapColIdx = when { includeAlt && includeLapNr -> SERIES_COL_LAP_WITH_ALT; includeLapNr -> 1; else -> -1 }
        while (cursor.moveToNext()) {
            val raw = readFiniteDouble(cursor, 0)
            if (raw != null) {
                val norm = (raw - offsetMeters).coerceAtLeast(0.0)
                distances.add(norm)
                altitudes?.let { list -> readFiniteDouble(cursor, altColIdx)?.let(list::add) }
                recordLapEnd(cursor, lapColIdx, norm, lapEndByLapNr)
            }
        }
    }

    private fun runInTransaction(db: SQLiteDatabase, failureMessage: String, block: () -> Unit): Boolean {
        db.beginTransaction()
        return try {
            block()
            db.setTransactionSuccessful(); true
        } catch (e: SQLiteException) { Log.e(TAG, failureMessage, e); false }
        finally { db.endTransaction() }
    }

    private fun applyRepairPlan(
        plan: RepairPlan, summariesDb: SQLiteDatabase, samplesDb: SQLiteDatabase?, lapsDb: SQLiteDatabase?
    ): Boolean = if (plan.sampleTableName != null && samplesDb != null) {
        commitSummaryUpdate(summariesDb, plan) && commitLapsUpdate(lapsDb, plan) &&
            commitSamplesUpdate(samplesDb, plan.sampleTableName, plan.sampleColumnOffsets)
    } else commitLapsUpdate(lapsDb, plan) && commitSummaryUpdate(summariesDb, plan)

    private fun commitSummaryUpdate(summariesDb: SQLiteDatabase, plan: RepairPlan): Boolean =
        runInTransaction(summariesDb, "Failed committing summary repair for workoutId=${plan.workoutId}") {
            val cv = ContentValues().apply {
                put(WorkoutSummaries.DISTANCE_TOTAL_m, plan.correctedDistanceM)
                put(WorkoutSummaries.SPEED_AVERAGE_mps, plan.correctedAvgSpeedMps)
                put(WorkoutSummaries.DISTANCE_STREAM, plan.encodedDistanceStream)
                plan.encodedAltitudeStream?.let { put(WorkoutSummaries.ALTITUDE_STREAM, it) }
            }
            val where = "${WorkoutSummaries.C_ID} = ?"
            summariesDb.update(WorkoutSummaries.TABLE, cv, where, arrayOf(plan.workoutId.toString()))
            upsertSpeedAndPaceExtrema(summariesDb, plan.workoutId, plan.correctedAvgSpeedMps)
        }

    private fun upsertSpeedAndPaceExtrema(summariesDb: SQLiteDatabase, workoutId: Long, avgSpeedMps: Double) {
        val where = "${WorkoutSummaries.WORKOUT_ID} = ? AND " +
            "${WorkoutSummaries.SENSOR_TYPE} = ? AND ${WorkoutSummaries.EXTREMA_TYPE} = ?"
        val speedArgs = arrayOf(workoutId.toString(), SensorType.SPEED_mps.name, ExtremaType.AVG.name)
        val speedCv = ContentValues().apply {
            put(WorkoutSummaries.WORKOUT_ID, workoutId); put(WorkoutSummaries.SENSOR_TYPE, SensorType.SPEED_mps.name)
            put(WorkoutSummaries.EXTREMA_TYPE, ExtremaType.AVG.name); put(WorkoutSummaries.VALUE, avgSpeedMps)
        }
        if (summariesDb.update(WorkoutSummaries.TABLE_EXTREMA_VALUES, speedCv, where, speedArgs) == 0) {
            summariesDb.insertWithOnConflict(
                WorkoutSummaries.TABLE_EXTREMA_VALUES, null, speedCv, SQLiteDatabase.CONFLICT_IGNORE
            )
        }
        val paceArgs = arrayOf(workoutId.toString(), SensorType.PACE_spm.name, ExtremaType.AVG.name)
        val paceSql = "SELECT 1 FROM ${WorkoutSummaries.TABLE_EXTREMA_VALUES} WHERE $where LIMIT 1"
        if (summariesDb.rawQuery(paceSql, paceArgs).use { it.moveToFirst() }) {
            if (avgSpeedMps > 0.0) {
                val cv = ContentValues().apply { put(WorkoutSummaries.VALUE, 1.0 / avgSpeedMps) }
                summariesDb.update(WorkoutSummaries.TABLE_EXTREMA_VALUES, cv, where, paceArgs)
            } else summariesDb.delete(WorkoutSummaries.TABLE_EXTREMA_VALUES, where, paceArgs)
        }
    }

    private fun commitLapsUpdate(lapsDb: SQLiteDatabase?, plan: RepairPlan): Boolean {
        val laps = if (lapsDb != null && lapsDb.isOpen) loadLapsForWorkout(lapsDb, plan.workoutId) else emptyList()
        return when {
            laps == null -> false
            laps.isEmpty() || lapsDb == null -> true
            else -> runInTransaction(lapsDb, "Failed committing laps repair for workoutId=${plan.workoutId}") {
                applyLapRepairsInTransaction(lapsDb, laps, plan)
            }
        }
    }

    private fun loadLapsForWorkout(lapsDb: SQLiteDatabase, workoutId: Long): List<LapRow>? {
        val sql = "SELECT ${Laps.C_ID}, ${Laps.LAP_NR}, COALESCE(${Laps.TIME_TOTAL_s}, 0), " +
            "COALESCE(${Laps.DISTANCE_TOTAL_m}, 0.0) FROM ${Laps.TABLE} WHERE ${Laps.WORKOUT_ID} = ? " +
            "ORDER BY ${Laps.LAP_NR} ASC, ${Laps.C_ID} ASC"
        return try {
            lapsDb.rawQuery(sql, arrayOf(workoutId.toString())).use { c ->
                buildList {
                    while (c.moveToNext()) {
                        add(LapRow(c.getLong(0), c.getLong(1), c.getInt(LAP_COL_TIME), c.getDouble(LAP_COL_DIST)))
                    }
                }
            }
        } catch (e: SQLiteException) { Log.e(TAG, "Failed querying laps for workoutId=$workoutId", e); null }
    }

    private fun applyLapRepairsInTransaction(lapsDb: SQLiteDatabase, laps: List<LapRow>, plan: RepairPlan) {
        val lapEndMap = plan.lapEndByLapNr
        if (laps.size == 1) {
            updateLapRow(lapsDb, laps[0], plan.correctedDistanceM)
        } else if (lapEndMap != null && lapEndMap.isNotEmpty()) {
            var prevEnd = 0.0
            for (lap in laps) {
                val candidateEnd = lapEndMap[lap.lapNr]
                val lapEnd = if (candidateEnd != null && candidateEnd > prevEnd) candidateEnd else prevEnd
                updateLapRow(lapsDb, lap, (lapEnd - prevEnd).coerceAtLeast(0.0))
                prevEnd = lapEnd
            }
        } else {
            val sumExistingLaps = laps.sumOf { it.distanceTotalM.coerceAtLeast(0.0) }
            if (sumExistingLaps > plan.correctedDistanceM + LAP_EXCESS_EPSILON_M) {
                val delta = minOf((sumExistingLaps - plan.correctedDistanceM).coerceAtLeast(0.0), plan.offsetMeters)
                updateLapRow(lapsDb, laps[0], (laps[0].distanceTotalM - delta).coerceAtLeast(0.0))
            }
        }
    }

    private fun updateLapRow(lapsDb: SQLiteDatabase, lap: LapRow, newDistanceM: Double) {
        val cv = ContentValues().apply {
            put(Laps.DISTANCE_TOTAL_m, newDistanceM)
            put(Laps.SPEED_AVERAGE_mps, if (lap.timeTotalS > 0) newDistanceM / lap.timeTotalS else 0.0)
        }
        lapsDb.update(Laps.TABLE, cv, "${Laps.C_ID} = ?", arrayOf(lap.rowId.toString()))
    }

    private fun commitSamplesUpdate(
        samplesDb: SQLiteDatabase, tableName: String, columnOffsets: List<Pair<String, Double>>
    ): Boolean = if (columnOffsets.isEmpty()) true else {
        runInTransaction(samplesDb, "Failed committing samples distance repair for table=$tableName") {
            for ((colName, colOffset) in columnOffsets) {
                val quotedCol = quoteIdentifier(colName)
                val sql = "UPDATE $tableName SET $quotedCol = MAX(0.0, $quotedCol - ?) WHERE $quotedCol IS NOT NULL"
                samplesDb.execSQL(sql, arrayOf<Any>(colOffset))
            }
        }
    }
}
