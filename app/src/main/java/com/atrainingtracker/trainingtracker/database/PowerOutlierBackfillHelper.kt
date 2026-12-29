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

package com.atrainingtracker.trainingtracker.database

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.util.Log
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.physiology.PowerOutlierClassifier
import com.atrainingtracker.trainingtracker.physiology.PowerOutlierInput
import com.atrainingtracker.trainingtracker.physiology.PowerOutlierState
import com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.TreeMap

/**
 * Crash-safe, idempotent, re-entry-guarded historical workout-level power outlier backfill
 * (`REQ-DAT-053.7`, `ATT-10641`).
 *
 * Strictly DB-only (`0` `.ui.*` imports per `REQ-PRO-050.5`). Uses dedicated `filesDir` markers
 * (`power_outlier_backfill_v1.done` & `power_outlier_backfill_after_restore.flag`) so upgraded
 * installations with `KEY_HISTORICAL_POWER_PEAK_BACKFILL_V2 == true` execute the outlier scan
 * once off the Main Thread without adding keys to `SettingsDataStore.kt` (`1,498 / 1,500` LoC).
 */
object PowerOutlierBackfillHelper {

    private const val TAG = "PowerOutlierBackfill"

    /** Batch size for transactional SQLite auto-exclusion updates. */
    const val BATCH_SIZE: Int = 25

    /** Durable completion marker written via `fd.sync()` strictly after an error-free scan. */
    const val COMPLETION_MARKER_FILE: String = "power_outlier_backfill_v1.done"

    /** Durable post-restore marker written by `MigrationEngine` / `ImportEngine`. */
    const val AFTER_RESTORE_MARKER_FILE: String = "power_outlier_backfill_after_restore.flag"

    private const val COL_ID = 0
    private const val COL_FILE_BASE_NAME = 1
    private const val COL_ACTIVE_SEC = 2
    private const val COL_PEAK_1M = 3
    private const val COL_PEAK_5M = 4
    private const val COL_PEAK_20M = 5
    private const val COL_AVG_POWER = 6
    private const val COL_NP = 7
    private const val COL_AVG_HR = 8
    private const val COL_POWER_EF = 9

    private val lock = Any()
    private var isRunning: Boolean = false
    private var requestGeneration: Long = 0L

    private fun getMarkerFile(context: Context, fileName: String): File? {
        val appContext = context.applicationContext ?: context
        val dir = try { appContext.filesDir } catch (_: Exception) { null } ?: return null
        return if (dir.path.isNullOrEmpty()) null else File(dir, fileName)
    }

    private fun writeMarkerFile(file: File?, label: String): Boolean {
        if (file == null) return false
        return try {
            file.parentFile?.mkdirs()
            FileOutputStream(file, false).use { fos ->
                fos.write("1\n".toByteArray(Charsets.UTF_8))
                fos.flush()
                fos.fd.sync()
            }
            true
        } catch (e: IOException) {
            Log.w(TAG, "Failed writing $label marker file", e)
            false
        } catch (e: SecurityException) {
            Log.w(TAG, "Permission error writing $label marker file", e)
            false
        }
    }

    private fun deleteMarkerIfExists(file: File?) {
        val target = file?.takeIf { it.exists() } ?: return
        if (!target.delete() && target.exists()) {
            Log.w(TAG, "Failed deleting marker file ${target.name}")
        }
    }

    @JvmStatic
    fun markBackfillRequiredAfterRestore(context: Context) {
        synchronized(lock) {
            requestGeneration++
            writeMarkerFile(getMarkerFile(context, AFTER_RESTORE_MARKER_FILE), "post-restore power outlier")
        }
    }

    @JvmStatic
    fun isBackfillCompleted(context: Context): Boolean = synchronized(lock) {
        val doneFile = getMarkerFile(context, COMPLETION_MARKER_FILE)
        val restoreFile = getMarkerFile(context, AFTER_RESTORE_MARKER_FILE)
        doneFile?.exists() == true && restoreFile?.exists() != true
    }

    /**
     * Asynchronously executes the one-time/post-restore historical power outlier backfill on `Dispatchers.IO`.
     * Invokes [onOutliersExcluded] with the list of newly excluded workout IDs iff `>= 1` workout changed.
     */
    suspend fun backfillIfPending(
        context: Context,
        onOutliersExcluded: ((List<Long>) -> Unit)? = null
    ): List<Long> = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext ?: context
        val doneFile = getMarkerFile(appContext, COMPLETION_MARKER_FILE) ?: return@withContext emptyList()
        val restoreFile = getMarkerFile(appContext, AFTER_RESTORE_MARKER_FILE)
        val acquired = synchronized(lock) {
            val forceAfterRestore = restoreFile?.exists() == true
            if (isRunning || (!forceAfterRestore && doneFile.exists())) {
                false
            } else {
                isRunning = true
                true
            }
        }
        if (!acquired) return@withContext emptyList()
        executeGuardedBackfill(appContext, doneFile, restoreFile, onOutliersExcluded)
    }

    /**
     * Synchronous in-session outlier backfill triggered after incremental `.attbackup` merges
     * (Gate 3 guardrail #5). Writes the durable restore marker first so any crash resumes cleanly.
     */
    @JvmStatic
    @JvmOverloads
    fun backfillAfterIncrementalImport(
        context: Context,
        onOutliersExcluded: ((List<Long>) -> Unit)? = null
    ): List<Long> {
        val appContext = context.applicationContext ?: context
        markBackfillRequiredAfterRestore(appContext)
        val acquired = synchronized(lock) {
            if (isRunning) false else { isRunning = true; true }
        }
        if (!acquired) return emptyList()
        val doneFile = getMarkerFile(appContext, COMPLETION_MARKER_FILE)
        val restoreFile = getMarkerFile(appContext, AFTER_RESTORE_MARKER_FILE)
        return executeGuardedBackfill(appContext, doneFile, restoreFile, onOutliersExcluded)
    }

    /**
     * Purely synchronous SQLite core for unit tests or blocking backfill callers.
     * Strictly non-destructive to `WorkoutSamples` and strictly preserves `USER_INCLUDED` workouts.
     */
    @JvmStatic
    @JvmOverloads
    fun backfillSynchronous(
        summariesDb: SQLiteDatabase,
        samplesDb: SQLiteDatabase?,
        onOutliersExcluded: ((List<Long>) -> Unit)? = null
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
            val result = runOutlierScan({ summariesDb }, { samplesDb })
            if (result.excludedWorkoutIds.isNotEmpty()) {
                onOutliersExcluded?.invoke(result.excludedWorkoutIds)
            }
            result.excludedWorkoutIds
        } finally {
            synchronized(lock) { isRunning = false }
        }
    }

    private fun executeGuardedBackfill(
        appContext: Context,
        doneFile: File?,
        restoreFile: File?,
        onOutliersExcluded: ((List<Long>) -> Unit)?
    ): List<Long> {
        var released = false
        return try {
            val (excludedIds, wasReleased) = runBackfillLoop(appContext, doneFile, restoreFile)
            released = wasReleased
            if (excludedIds.isNotEmpty()) {
                onOutliersExcluded?.invoke(excludedIds)
            }
            excludedIds
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: SQLiteException) {
            Log.e(TAG, "SQLite error during historical power outlier backfill", e)
            emptyList()
        } catch (e: IllegalStateException) {
            Log.e(TAG, "State error during historical power outlier backfill", e)
            emptyList()
        } finally {
            if (!released) {
                synchronized(lock) { isRunning = false }
            }
        }
    }

    private fun runBackfillLoop(
        appContext: Context,
        doneFile: File?,
        restoreFile: File?
    ): Pair<List<Long>, Boolean> {
        val summariesProvider: () -> SQLiteDatabase = {
            WorkoutSummariesDatabaseManager.getInstance(appContext).database
        }
        val samplesProvider: () -> SQLiteDatabase? = {
            WorkoutSamplesDatabaseManager.getInstance(appContext).database
        }
        val allExcluded = ArrayList<Long>()
        var released = false
        var keepScanning = true
        while (keepScanning) {
            val scanGen = synchronized(lock) { requestGeneration }
            val result = runOutlierScan(summariesProvider, samplesProvider)
            allExcluded.addAll(result.excludedWorkoutIds)
            if (!result.completedCleanly) {
                keepScanning = false
            } else {
                val (nextKeepScanning, didRelease) = finalizeCleanBackfillPass(scanGen, doneFile, restoreFile)
                released = didRelease
                keepScanning = nextKeepScanning
            }
        }
        return allExcluded to released
    }

    private fun finalizeCleanBackfillPass(
        scanGen: Long,
        doneFile: File?,
        restoreFile: File?
    ): Pair<Boolean, Boolean> {
        if (!writeMarkerFile(doneFile, "power outlier backfill done")) {
            return false to false
        }
        return synchronized(lock) {
            if (requestGeneration != scanGen) {
                true to false
            } else {
                deleteMarkerIfExists(restoreFile)
                isRunning = false
                false to true
            }
        }
    }

    private data class CandidateWorkout(
        val workoutId: Long,
        val fileBaseName: String?,
        val activeDurationSec: Int,
        val peak1m: Double?,
        val peak5m: Double?,
        val peak20m: Double?,
        val avgPower: Double?,
        val npWatts: Double?,
        val avgHr: Double?,
        val powerEf: Double?
    )

    private data class ScanResult(
        val excludedWorkoutIds: List<Long>,
        val completedCleanly: Boolean
    )

    private data class LoadedRawPowerSeries(
        val powerSamples: List<Double?> = emptyList(),
        val timestampsSec: List<Long?> = emptyList()
    )

    private fun runOutlierScan(
        summariesDbProvider: () -> SQLiteDatabase,
        samplesDbProvider: () -> SQLiteDatabase?
    ): ScanResult {
        val initialSummariesDb = summariesDbProvider()
        val initialSamplesDb = samplesDbProvider()
        val candidates = if (initialSummariesDb.isOpen) loadCandidateWorkouts(initialSummariesDb) else null
        val sampleTables = if (candidates != null && initialSamplesDb != null && initialSamplesDb.isOpen) {
            loadSampleTablesCaseInsensitive(initialSamplesDb)
        } else if (candidates != null) {
            emptyMap()
        } else {
            null
        }
        return if (candidates == null || sampleTables == null) {
            ScanResult(emptyList(), completedCleanly = false)
        } else {
            executeBatchedOutlierScan(summariesDbProvider, samplesDbProvider, candidates, sampleTables)
        }
    }

    private fun executeBatchedOutlierScan(
        summariesDbProvider: () -> SQLiteDatabase,
        samplesDbProvider: () -> SQLiteDatabase?,
        candidates: List<CandidateWorkout>,
        sampleTables: Map<String, String>
    ): ScanResult {
        val excludedIds = ArrayList<Long>()
        var hadFatalError = false
        for (batch in candidates.chunked(BATCH_SIZE)) {
            val ok = processOutlierBatch(
                batch,
                summariesDbProvider(),
                samplesDbProvider(),
                sampleTables,
                excludedIds
            )
            if (!ok) {
                hadFatalError = true
                break
            }
        }
        return ScanResult(excludedWorkoutIds = excludedIds, completedCleanly = !hadFatalError)
    }

    private fun processOutlierBatch(
        batch: List<CandidateWorkout>,
        summariesDb: SQLiteDatabase,
        samplesDb: SQLiteDatabase?,
        sampleTables: Map<String, String>,
        excludedIds: MutableList<Long>
    ): Boolean {
        if (!summariesDb.isOpen) return false
        val toExclude = classifyBatchHardOutliers(batch, samplesDb, sampleTables)
        return toExclude.isEmpty() || commitBatchAutoExclusions(summariesDb, toExclude, excludedIds)
    }

    private fun classifyBatchHardOutliers(
        batch: List<CandidateWorkout>,
        samplesDb: SQLiteDatabase?,
        sampleTables: Map<String, String>
    ): List<Long> {
        val toExclude = ArrayList<Long>()
        for (candidate in batch) {
            val rawSeries = readCandidatePowerSamples(samplesDb, sampleTables, candidate.fileBaseName)
            val peaksFromSamples = if (needsSamplePeaks(candidate, rawSeries.powerSamples)) {
                PowerPhysiologyCalculator.computeMmpPeakPowers(
                    powerSamplesWatts = rawSeries.powerSamples,
                    timestampsSec = rawSeries.timestampsSec
                )
            } else {
                emptyMap()
            }
            val classification = PowerOutlierClassifier.classifyHardOutlier(
                PowerOutlierInput(
                    powerSamplesWatts = rawSeries.powerSamples,
                    peak1mWatts = candidate.peak1m ?: peaksFromSamples[SensorType.POWER_PEAK_1M],
                    peak5mWatts = candidate.peak5m ?: peaksFromSamples[SensorType.POWER_PEAK_5M],
                    peak20mWatts = candidate.peak20m ?: peaksFromSamples[SensorType.POWER_PEAK_20M],
                    activeDurationSec = candidate.activeDurationSec,
                    avgPowerWatts = candidate.avgPower,
                    normalizedPowerWatts = candidate.npWatts,
                    avgHrBpm = candidate.avgHr,
                    precomputedPowerEf = candidate.powerEf
                )
            )
            if (classification.isHardOutlier) {
                toExclude.add(candidate.workoutId)
            }
        }
        return toExclude
    }

    private fun commitBatchAutoExclusions(
        summariesDb: SQLiteDatabase,
        toExclude: List<Long>,
        excludedIds: MutableList<Long>
    ): Boolean {
        summariesDb.beginTransaction()
        return try {
            for (workoutId in toExclude) {
                val changed = WorkoutPowerOutlierQueries.applyAutoHardOutlierExclusionIfNotOverridden(
                    summariesDb,
                    workoutId
                )
                if (changed) excludedIds.add(workoutId)
            }
            summariesDb.setTransactionSuccessful()
            true
        } catch (e: SQLiteException) {
            Log.e(TAG, "Failed committing power outlier backfill batch", e)
            false
        } finally {
            summariesDb.endTransaction()
        }
    }

    private fun needsSamplePeaks(candidate: CandidateWorkout, rawSamples: List<Double?>): Boolean =
        rawSamples.isNotEmpty() && hasMissingSustainedPeaks(candidate)

    private fun hasMissingSustainedPeaks(candidate: CandidateWorkout): Boolean =
        candidate.peak1m == null || candidate.peak5m == null || candidate.peak20m == null

    private fun readCandidatePowerSamples(
        samplesDb: SQLiteDatabase?,
        sampleTables: Map<String, String>,
        fileBaseName: String?
    ): LoadedRawPowerSeries = if (samplesDb != null && samplesDb.isOpen && !fileBaseName.isNullOrBlank()) {
        readRawPowerSamplesUnbounded(samplesDb, sampleTables, fileBaseName)
    } else {
        LoadedRawPowerSeries()
    }

    private fun loadCandidateWorkouts(summariesDb: SQLiteDatabase): List<CandidateWorkout>? {
        val sql = buildCandidateWorkoutsSql(summariesDb)
        return try {
            summariesDb.rawQuery(sql, null).use { cursor -> readCandidateWorkoutRows(cursor) }
        } catch (e: SQLiteException) {
            Log.e(TAG, "Failed querying candidate workouts for power outlier backfill", e)
            null
        }
    }

    private fun readCandidateWorkoutRows(cursor: Cursor): List<CandidateWorkout> {
        val out = ArrayList<CandidateWorkout>()
        while (cursor.moveToNext()) {
            val id = cursor.getLong(COL_ID)
            if (id <= 0L) continue
            out.add(readCandidateWorkoutRow(cursor, id))
        }
        return out
    }

    private fun readCandidateWorkoutRow(c: Cursor, id: Long): CandidateWorkout = CandidateWorkout(
        workoutId = id,
        fileBaseName = if (!c.isNull(COL_FILE_BASE_NAME)) c.getString(COL_FILE_BASE_NAME) else null,
        activeDurationSec = if (!c.isNull(COL_ACTIVE_SEC)) c.getInt(COL_ACTIVE_SEC) else 0,
        peak1m = readNullableDouble(c, COL_PEAK_1M),
        peak5m = readNullableDouble(c, COL_PEAK_5M),
        peak20m = readNullableDouble(c, COL_PEAK_20M),
        avgPower = readNullableDouble(c, COL_AVG_POWER),
        npWatts = readNullableDouble(c, COL_NP),
        avgHr = readNullableDouble(c, COL_AVG_HR),
        powerEf = readNullableDouble(c, COL_POWER_EF)
    )

    private fun buildCandidateWorkoutsSql(summariesDb: SQLiteDatabase): String {
        val summaryCols = WorkoutPowerOutlierQueries.getWorkoutSummariesColumnNames(summariesDb)
        val hasExcludeCol = summaryCols.contains(WorkoutSummaries.EXCLUDE_FROM_PRS)
        val hasStateCol = summaryCols.contains(WorkoutSummaries.POWER_OUTLIER_STATE)
        val excludeFilter = if (hasExcludeCol) "AND COALESCE(w.${WorkoutSummaries.EXCLUDE_FROM_PRS}, 0) = 0 " else ""
        val userInclCode = PowerOutlierState.USER_INCLUDED.dbCode
        val overrideFilter = if (hasStateCol) {
            "AND COALESCE(w.${WorkoutSummaries.POWER_OUTLIER_STATE}, 0) != $userInclCode "
        } else {
            ""
        }
        val st = WorkoutSummaries.SENSOR_TYPE
        val et = WorkoutSummaries.EXTREMA_TYPE
        val v = WorkoutSummaries.VALUE
        val wid = WorkoutSummaries.WORKOUT_ID
        val id = WorkoutSummaries.C_ID
        val fbn = WorkoutSummaries.FILE_BASE_NAME
        val tAct = WorkoutSummaries.TIME_ACTIVE_s
        val tTot = WorkoutSummaries.TIME_TOTAL_s
        val extTbl = WorkoutSummaries.TABLE_EXTREMA_VALUES
        val powerSensors = "'POWER', 'NORMALIZED_POWER', 'POWER_PEAK_5S', 'POWER_PEAK_1M', " +
            "'POWER_PEAK_5M', 'POWER_PEAK_20M'"
        return "SELECT w.$id, w.$fbn, COALESCE(w.$tAct, w.$tTot, 0), " +
            "MAX(CASE WHEN e.$st = '${SensorType.POWER_PEAK_1M.name}' AND e.$et = '${ExtremaType.MAX.name}' " +
            "THEN CAST(e.$v AS REAL) END), " +
            "MAX(CASE WHEN e.$st = '${SensorType.POWER_PEAK_5M.name}' AND e.$et = '${ExtremaType.MAX.name}' " +
            "THEN CAST(e.$v AS REAL) END), " +
            "MAX(CASE WHEN e.$st = '${SensorType.POWER_PEAK_20M.name}' AND e.$et = '${ExtremaType.MAX.name}' " +
            "THEN CAST(e.$v AS REAL) END), " +
            "MAX(CASE WHEN e.$st = '${SensorType.POWER.name}' AND e.$et = '${ExtremaType.AVG.name}' " +
            "THEN CAST(e.$v AS REAL) END), " +
            "MAX(CASE WHEN e.$st = '${SensorType.NORMALIZED_POWER.name}' " +
            "AND e.$et IN ('${ExtremaType.END.name}', '${ExtremaType.AVG.name}') " +
            "THEN CAST(e.$v AS REAL) END), " +
            "MAX(CASE WHEN e.$st = '${SensorType.HR.name}' AND e.$et = '${ExtremaType.AVG.name}' " +
            "THEN CAST(e.$v AS REAL) END), " +
            "MAX(CASE WHEN e.$st = '${SensorType.POWER.name}' AND e.$et = '${ExtremaType.EFFICIENCY_FACTOR.name}' " +
            "THEN CAST(e.$v AS REAL) END) " +
            "FROM ${WorkoutSummaries.TABLE} w " +
            "LEFT JOIN $extTbl e ON e.$wid = w.$id " +
            "WHERE 1=1 $excludeFilter$overrideFilter" +
            "AND (EXISTS (SELECT 1 FROM $extTbl ep WHERE ep.$wid = w.$id AND ep.$st IN ($powerSensors)) " +
            "OR (w.$fbn IS NOT NULL AND w.$fbn != '')) " +
            "GROUP BY w.$id ORDER BY w.$id ASC"
    }

    private fun loadSampleTablesCaseInsensitive(samplesDb: SQLiteDatabase): Map<String, String>? = try {
        samplesDb.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table'", null).use { cursor ->
            readSampleTableNames(cursor)
        }
    } catch (e: SQLiteException) {
        Log.e(TAG, "Failed listing sample tables for power outlier backfill", e)
        null
    }

    private fun readSampleTableNames(cursor: Cursor): Map<String, String> {
        val tables = TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER)
        while (cursor.moveToNext()) {
            val name = cursor.getString(0)
            if (!name.isNullOrEmpty()) tables[name] = name
        }
        return tables
    }

    /**
     * Reads raw power samples (and optional epoch `TIME` timestamps) without an upper `<= 2500 W`
     * cap (Gate 3 guardrail #2) so 100%-above-2500W rides are detected cleanly while auto-pause
     * gaps and variable-interval recordings never stitch non-adjacent sprints into false peaks.
     */
    private fun readRawPowerSamplesUnbounded(
        samplesDb: SQLiteDatabase,
        sampleTables: Map<String, String>,
        baseFileName: String
    ): LoadedRawPowerSeries {
        val resolved = resolvePowerSampleTable(samplesDb, sampleTables, baseFileName)
        return if (resolved == null || !hasPositivePowerSample(samplesDb, resolved.first)) {
            LoadedRawPowerSeries()
        } else {
            queryRawPowerSeries(samplesDb, resolved.first, resolved.second)
        }
    }

    private fun resolvePowerSampleTable(
        samplesDb: SQLiteDatabase,
        sampleTables: Map<String, String>,
        baseFileName: String
    ): Pair<String, Boolean>? = sampleTables[baseFileName]?.let { actualTableName ->
        val tableName = try {
            WorkoutSamplesDatabaseManager.getTableName(actualTableName)
        } catch (_: IllegalArgumentException) {
            null
        }
        tableName?.let { name ->
            val cols = SqliteSchemaUtils.getTableColumnNames(samplesDb, name)
            if (cols.contains(SensorType.POWER.name)) {
                name to cols.contains(WorkoutSamplesDbHelper.TIME)
            } else {
                null
            }
        }
    }

    private fun hasPositivePowerSample(samplesDb: SQLiteDatabase, tableName: String): Boolean = try {
        samplesDb.rawQuery(
            "SELECT 1 FROM $tableName WHERE \"${SensorType.POWER.name}\" > 0 LIMIT 1",
            null
        ).use { cursor -> cursor.moveToFirst() }
    } catch (_: SQLiteException) {
        false
    }

    private fun queryRawPowerSeries(
        samplesDb: SQLiteDatabase,
        tableName: String,
        hasTimeCol: Boolean
    ): LoadedRawPowerSeries {
        val samples = ArrayList<Double?>()
        val timestamps = if (hasTimeCol) ArrayList<Long?>() else emptyList<Long?>()
        val sql = if (hasTimeCol) {
            "SELECT CAST(strftime('%s', TRIM(${WorkoutSamplesDbHelper.TIME})) AS INTEGER), " +
                "\"${SensorType.POWER.name}\" FROM $tableName ORDER BY ${WorkoutSamplesDbHelper.C_ID} ASC"
        } else {
            "SELECT \"${SensorType.POWER.name}\" FROM $tableName ORDER BY ${WorkoutSamplesDbHelper.C_ID} ASC"
        }
        try {
            samplesDb.rawQuery(sql, null).use { cursor ->
                collectRawPowerRows(cursor, hasTimeCol, samples, timestamps as? MutableList<Long?>)
            }
        } catch (e: SQLiteException) {
            Log.w(TAG, "Skipping unreadable samples table $tableName during power outlier backfill", e)
        }
        return LoadedRawPowerSeries(powerSamples = samples, timestampsSec = timestamps)
    }

    private fun collectRawPowerRows(
        cursor: Cursor,
        hasTimeCol: Boolean,
        samples: MutableList<Double?>,
        timestamps: MutableList<Long?>?
    ) {
        while (cursor.moveToNext()) {
            if (hasTimeCol) {
                timestamps?.add(if (!cursor.isNull(0)) cursor.getLong(0) else null)
                samples.add(readNullableDouble(cursor, 1))
            } else {
                samples.add(readNullableDouble(cursor, 0))
            }
        }
    }

    private fun readNullableDouble(cursor: Cursor, index: Int): Double? =
        if (!cursor.isNull(index)) cursor.getDouble(index) else null
}
