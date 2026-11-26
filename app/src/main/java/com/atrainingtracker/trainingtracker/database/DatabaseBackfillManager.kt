package com.atrainingtracker.trainingtracker.database

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Manages asynchronous, idempotent backfills of legacy SQLite database columns
 * (polylines, numerical streams, spatial bounds, extrema positions, cluster altitude extrema,
 * and historical MMP power peak benchmarks) off the UI thread (Dispatchers.IO) pursuant to
 * REQ-MIG-046.2, REQ-MIG-046.3, and REQ-DAT-052.4.
 */
object DatabaseBackfillManager {
    private const val TAG = "DatabaseBackfillManager"

    /** Batch size for transactional historical MMP peak upserts (`REQ-DAT-052.4`). */
    const val HISTORICAL_POWER_PEAK_BATCH_SIZE: Int = 25

    /**
     * Dedicated synchronous marker file stored in `filesDir` (outside `shared_prefs/` and `datastore/`)
     * after `.attbackup` restore/merge so restored legacy databases re-run the idempotent MMP peak
     * scan without touching in-memory `SharedPreferences` or clobbering restored XML/DataStore files
     * (`REQ-DAT-052.4`).
     */
    const val POWER_PEAK_BACKFILL_AFTER_RESTORE_MARKER_FILE: String =
        "power_peak_backfill_after_restore.flag"

    private val isPowerPeakBackfillRunning = AtomicBoolean(false)

    private const val POWER_PEAK_SENSORS_SQL =
        "'POWER_PEAK_5S', 'POWER_PEAK_1M', 'POWER_PEAK_5M', 'POWER_PEAK_20M'"

    private const val POWER_SOURCE_SENSORS_SQL = "'POWER', 'NORMALIZED_POWER'"

    /**
     * Checks whether any legacy rows remain unpopulated across WorkoutSummaries,
     * WorkoutSummaries_ExtremaValues, or RouteClusters.
     */
    @JvmStatic
    fun hasPendingBackfills(context: Context): Boolean {
        try {
            val summariesDb = WorkoutSummariesDatabaseManager.getInstance(context).database
            if (hasPendingSpatialBounds(summariesDb) ||
                hasPendingExtremaPositions(summariesDb) ||
                hasPendingExistingWorkouts(summariesDb) ||
                hasPendingHistoricalPowerPeaks(summariesDb)
            ) {
                return true
            }

            val clusterDb = WorkoutClusterDatabaseManager.getInstance(context).getDatabase()
            if (hasPendingClusterAltitudeExtrema(clusterDb)) {
                return true
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error checking pending backfills", e)
        }
        return false
    }

    @JvmStatic
    fun hasPendingSpatialBounds(db: SQLiteDatabase): Boolean {
        val selection = "${WorkoutSummaries.BOUND_MIN_LAT} IS NULL AND " +
                "${WorkoutSummaries.MAP_POLYLINE} IS NOT NULL AND " +
                "${WorkoutSummaries.MAP_POLYLINE} != ''"
        return queryCount(db, WorkoutSummaries.TABLE, selection) > 0
    }

    @JvmStatic
    fun hasPendingExtremaPositions(db: SQLiteDatabase): Boolean {
        val selection = "${WorkoutSummaries.LATITUDE} IS NULL AND " +
                "${WorkoutSummaries.EXTREMA_TYPE} != '${ExtremaType.AVG.name}'"
        return queryCount(db, WorkoutSummaries.TABLE_EXTREMA_VALUES, selection) > 0
    }

    @JvmStatic
    fun hasPendingExistingWorkouts(db: SQLiteDatabase): Boolean {
        val selection = "${WorkoutSummaries.MAP_POLYLINE} IS NULL OR " +
                "${WorkoutSummaries.MAP_POLYLINE} = ''"
        return queryCount(db, WorkoutSummaries.TABLE, selection) > 0
    }

    @JvmStatic
    fun hasPendingClusterAltitudeExtrema(db: SQLiteDatabase): Boolean {
        val selection = "${WorkoutClusterDatabaseManager.WorkoutClusterContract.COLUMN_MIN_ALT_LAT} IS NULL"
        return queryCount(db, WorkoutClusterDatabaseManager.WorkoutClusterContract.TABLE_NAME, selection) > 0
    }

    /**
     * Checks whether any finished historical power workouts lack `POWER_PEAK_*` rows (`REQ-DAT-052.4`).
     */
    @JvmStatic
    fun hasPendingHistoricalPowerPeaks(db: SQLiteDatabase): Boolean {
        val sql = "SELECT 1 FROM ${WorkoutSummaries.TABLE} w " +
            "WHERE w.${WorkoutSummaries.FINISHED} = 1 " +
            "AND w.${WorkoutSummaries.FILE_BASE_NAME} IS NOT NULL " +
            "AND w.${WorkoutSummaries.FILE_BASE_NAME} != '' " +
            "AND EXISTS (SELECT 1 FROM ${WorkoutSummaries.TABLE_EXTREMA_VALUES} e " +
            "WHERE e.${WorkoutSummaries.WORKOUT_ID} = w.${WorkoutSummaries.C_ID} " +
            "AND e.${WorkoutSummaries.SENSOR_TYPE} IN ($POWER_SOURCE_SENSORS_SQL)) " +
            "AND NOT EXISTS (SELECT 1 FROM ${WorkoutSummaries.TABLE_EXTREMA_VALUES} e " +
            "WHERE e.${WorkoutSummaries.WORKOUT_ID} = w.${WorkoutSummaries.C_ID} " +
            "AND e.${WorkoutSummaries.SENSOR_TYPE} IN ($POWER_PEAK_SENSORS_SQL)) " +
            "LIMIT 1"
        return try {
            db.rawQuery(sql, null).use { cursor -> cursor.moveToFirst() }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to check pending historical power peaks", e)
            false
        }
    }

    internal fun getPowerPeakBackfillAfterRestoreMarkerFile(context: Context): File? {
        val appContext = context.applicationContext ?: context
        val dir = try {
            appContext.filesDir
        } catch (_: Throwable) {
            null
        } ?: return null
        if (dir.path.isNullOrEmpty()) return null
        return File(dir, POWER_PEAK_BACKFILL_AFTER_RESTORE_MARKER_FILE)
    }

    /**
     * Marks that historical power peak backfill must re-verify on next run after an `.attbackup`
     * restore or incremental merge (`REQ-DAT-052.4`). Writes a dedicated synchronous marker file
     * in `filesDir` (`FileOutputStream` + `fd.sync()`) completely outside `shared_prefs/` and
     * `datastore/` so neither restored preference XMLs nor DataStore files are touched or clobbered
     * prior to `Runtime.getRuntime().exit(0)`.
     */
    @JvmStatic
    fun markHistoricalPowerPeakBackfillRequiredAfterRestore(context: Context) {
        try {
            val markerFile = getPowerPeakBackfillAfterRestoreMarkerFile(context) ?: return
            markerFile.parentFile?.mkdirs()
            FileOutputStream(markerFile, false).use { fos ->
                fos.write("1\n".toByteArray(Charsets.UTF_8))
                fos.flush()
                fos.fd.sync()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to write post-restore power peak backfill marker file", e)
        }
    }

    private fun queryCount(db: SQLiteDatabase, table: String, selection: String): Int {
        try {
            db.query(table, arrayOf("COUNT(*)"), selection, null, null, null, null).use { cursor ->
                if (cursor.moveToFirst()) {
                    return cursor.getInt(0)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to count unpopulated rows in $table", e)
        }
        return 0
    }

    /**
     * Dispatches all pending backfills asynchronously off the UI thread (Dispatchers.IO).
     * Strictly idempotent: only rows with unpopulated/NULL fields are processed.
     */
    suspend fun executePendingBackfills(context: Context) = withContext(Dispatchers.IO) {
        executeLegacyBackfillsSynchronous(context)
        backfillHistoricalPowerPeaksIfPending(context)
    }

    /**
     * Synchronous implementation invoked by unit tests or blocking callers (zero `runBlocking` DataStore I/O).
     */
    @JvmStatic
    fun executePendingBackfillsSynchronous(context: Context) {
        executeLegacyBackfillsSynchronous(context)
        try {
            val summariesDb = WorkoutSummariesDatabaseManager.getInstance(context).database
            val samplesDb = WorkoutSamplesDatabaseManager.getInstance(context).database
            backfillHistoricalPowerPeaksSynchronous(context, summariesDb, samplesDb)
        } catch (e: Exception) {
            Log.e(TAG, "Error during synchronous historical power peak backfill", e)
        }
    }

    private fun executeLegacyBackfillsSynchronous(context: Context) {
        Log.i(TAG, "Starting database backfill execution...")
        try {
            val summariesDb = WorkoutSummariesDatabaseManager.getInstance(context).database

            // 1. Existing workouts stream & polyline backfill (if any)
            WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper.migrateExistingWorkouts(context, summariesDb, false)

            // 2. Spatial bounds backfill
            WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper.migrateSpatialBoundsStatic(summariesDb)

            // 3. Extrema positions backfill
            WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper.migrateExtremaPositions(context, summariesDb)

            // 4. Route cluster altitude extrema backfill
            val clusterDb = WorkoutClusterDatabaseManager.getInstance(context).getDatabase()
            WorkoutClusterDatabaseManager.backfillAltitudeExtrema(context, clusterDb)

            Log.i(TAG, "Database backfill execution completed successfully.")
        } catch (e: Exception) {
            Log.e(TAG, "Error during backfill execution", e)
        }
    }

    /**
     * One-time, crash-safe, re-entry-guarded background backfill of historical `POWER_PEAK_5S/1M/5M/20M`
     * extrema (`REQ-DAT-052.4`). Uses [SettingsDataStore.KEY_HISTORICAL_POWER_PEAK_BACKFILL_V1] as an O(1)
     * completion guard (honoring post-restore re-trigger markers) and invokes [onBenchmarksUpdated] when
     * `>= 1` workout is backfilled so UI observers refresh without upward `database -> ui` imports.
     *
     * @return Number of workouts whose `POWER_PEAK_*` rows were persisted during this pass.
     */
    suspend fun backfillHistoricalPowerPeaksIfPending(
        context: Context,
        onBenchmarksUpdated: (() -> Unit)? = null
    ): Int = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext ?: context
        val markerFile = getPowerPeakBackfillAfterRestoreMarkerFile(appContext) ?: return@withContext 0
        val forceAfterRestore = markerFile.exists()
        val settingsDataStore = SettingsDataStore.getInstance(appContext)

        if (!forceAfterRestore && settingsDataStore.isHistoricalPowerPeakBackfillCompleted()) {
            return@withContext 0
        }

        if (!isPowerPeakBackfillRunning.compareAndSet(false, true)) {
            return@withContext 0
        }
        try {
            val summariesDb = WorkoutSummariesDatabaseManager.getInstance(appContext).database
            val samplesDb = WorkoutSamplesDatabaseManager.getInstance(appContext).database
            val result = runPowerPeakBackfillScan(appContext, summariesDb, samplesDb)
            if (result.completedCleanly) {
                settingsDataStore.setHistoricalPowerPeakBackfillCompleted(true)
                if (forceAfterRestore && !markerFile.delete() && markerFile.exists()) {
                    Log.w(TAG, "Failed to delete post-restore power peak backfill marker file")
                }
            }
            if (result.updatedWorkouts > 0) {
                onBenchmarksUpdated?.invoke()
            }
            result.updatedWorkouts
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.e(TAG, "Error during historical power peak backfill", e)
            0
        } finally {
            isPowerPeakBackfillRunning.set(false)
        }
    }

    /**
     * In-session synchronous backfill executed after incremental `.attbackup` merges (which do not
     * restart the app, `REQ-DAT-052.4`). Durably writes the recovery marker file first so any crash
     * resumes cleanly on next launch, runs the idempotent SQLite scan immediately on the caller's
     * background thread, deletes the marker strictly upon clean completion, and invokes
     * [onBenchmarksUpdated] when `>= 1` workout receives new `POWER_PEAK_*` rows.
     */
    @JvmStatic
    @JvmOverloads
    fun backfillHistoricalPowerPeaksAfterIncrementalImport(
        context: Context,
        onBenchmarksUpdated: (() -> Unit)? = null
    ): Int {
        val appContext = context.applicationContext ?: context
        markHistoricalPowerPeakBackfillRequiredAfterRestore(appContext)
        if (!isPowerPeakBackfillRunning.compareAndSet(false, true)) {
            return 0
        }
        return try {
            val summariesDb = WorkoutSummariesDatabaseManager.getInstance(appContext).database
            val samplesDb = WorkoutSamplesDatabaseManager.getInstance(appContext).database
            val result = runPowerPeakBackfillScan(appContext, summariesDb, samplesDb)
            if (result.completedCleanly) {
                val markerFile = getPowerPeakBackfillAfterRestoreMarkerFile(appContext)
                if (markerFile != null && markerFile.exists() && !markerFile.delete() && markerFile.exists()) {
                    Log.w(TAG, "Failed to delete post-restore power peak backfill marker file")
                }
            }
            if (result.updatedWorkouts > 0) {
                onBenchmarksUpdated?.invoke()
            }
            result.updatedWorkouts
        } catch (e: Exception) {
            Log.e(TAG, "Error during incremental-import historical power peak backfill", e)
            0
        } finally {
            isPowerPeakBackfillRunning.set(false)
        }
    }

    /**
     * Purely synchronous SQLite core for historical MMP peak backfill (no DataStore `runBlocking` calls).
     * Strictly idempotent via `NOT EXISTS` candidate predicate and transactional upserts.
     */
    @JvmStatic
    @JvmOverloads
    fun backfillHistoricalPowerPeaksSynchronous(
        context: Context,
        summariesDb: SQLiteDatabase,
        samplesDb: SQLiteDatabase?,
        onBenchmarksUpdated: (() -> Unit)? = null
    ): Int {
        if (!isPowerPeakBackfillRunning.compareAndSet(false, true)) {
            return 0
        }
        return try {
            val appContext = context.applicationContext ?: context
            val result = runPowerPeakBackfillScan(appContext, summariesDb, samplesDb)
            if (result.updatedWorkouts > 0) {
                onBenchmarksUpdated?.invoke()
            }
            result.updatedWorkouts
        } catch (e: Exception) {
            Log.e(TAG, "Error during synchronous historical power peak backfill", e)
            0
        } finally {
            isPowerPeakBackfillRunning.set(false)
        }
    }

    private data class PowerPeakBackfillResult(
        val updatedWorkouts: Int,
        val completedCleanly: Boolean
    )

    private fun runPowerPeakBackfillScan(
        context: Context,
        summariesDb: SQLiteDatabase,
        samplesDb: SQLiteDatabase?
    ): PowerPeakBackfillResult {
        if (!summariesDb.isOpen || samplesDb == null || !samplesDb.isOpen) {
            return PowerPeakBackfillResult(updatedWorkouts = 0, completedCleanly = false)
        }

        val candidates = ArrayList<Pair<Long, String>>()
        val candidateSql = "SELECT w.${WorkoutSummaries.C_ID}, w.${WorkoutSummaries.FILE_BASE_NAME} " +
            "FROM ${WorkoutSummaries.TABLE} w " +
            "WHERE w.${WorkoutSummaries.FINISHED} = 1 " +
            "AND w.${WorkoutSummaries.FILE_BASE_NAME} IS NOT NULL " +
            "AND w.${WorkoutSummaries.FILE_BASE_NAME} != '' " +
            "AND EXISTS (SELECT 1 FROM ${WorkoutSummaries.TABLE_EXTREMA_VALUES} e " +
            "WHERE e.${WorkoutSummaries.WORKOUT_ID} = w.${WorkoutSummaries.C_ID} " +
            "AND e.${WorkoutSummaries.SENSOR_TYPE} IN ($POWER_SOURCE_SENSORS_SQL)) " +
            "AND NOT EXISTS (SELECT 1 FROM ${WorkoutSummaries.TABLE_EXTREMA_VALUES} e " +
            "WHERE e.${WorkoutSummaries.WORKOUT_ID} = w.${WorkoutSummaries.C_ID} " +
            "AND e.${WorkoutSummaries.SENSOR_TYPE} IN ($POWER_PEAK_SENSORS_SQL)) " +
            "ORDER BY w.${WorkoutSummaries.C_ID} ASC"

        try {
            summariesDb.rawQuery(candidateSql, null).use { cursor ->
                while (cursor.moveToNext()) {
                    val workoutId = cursor.getLong(0)
                    val baseFileName = cursor.getString(1)
                    if (workoutId > 0L && !baseFileName.isNullOrBlank()) {
                        candidates.add(workoutId to baseFileName)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to query candidate workouts for power peak backfill", e)
            return PowerPeakBackfillResult(updatedWorkouts = 0, completedCleanly = false)
        }

        if (candidates.isEmpty()) {
            return PowerPeakBackfillResult(updatedWorkouts = 0, completedCleanly = true)
        }

        val summariesManager = WorkoutSummariesDatabaseManager.getInstance(context)
        // Query sqlite_master once on the explicit samplesDb handle: avoids N per-workout table checks
        // and forces SQLite to validate the schema cookie after another connection (e.g. ImportEngine
        // ATTACH DDL) creates new sample tables in WorkoutSamples.db.
        val existingSampleTables = HashSet<String>()
        try {
            samplesDb.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table'", null).use { cursor ->
                while (cursor.moveToNext()) {
                    val name = cursor.getString(0)
                    if (!name.isNullOrEmpty()) {
                        existingSampleTables.add(name)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to list sample tables for power peak backfill", e)
            return PowerPeakBackfillResult(updatedWorkouts = 0, completedCleanly = false)
        }

        var updatedWorkouts = 0
        var hadFatalError = false

        for (batch in candidates.chunked(HISTORICAL_POWER_PEAK_BATCH_SIZE)) {
            val batchResults = ArrayList<Pair<Long, Map<SensorType, Double>>>(batch.size)
            for ((workoutId, baseFileName) in batch) {
                if (!existingSampleTables.contains(baseFileName)) continue
                val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
                if (!SqliteSchemaUtils.hasColumn(samplesDb, tableName, SensorType.POWER.name)) continue

                val hasTimeCol = SqliteSchemaUtils.hasColumn(samplesDb, tableName, WorkoutSamplesDbHelper.TIME)
                val powerSamples = ArrayList<Double?>()
                val timestampsSec = if (hasTimeCol) ArrayList<Long?>() else emptyList<Long?>()

                val sql = if (hasTimeCol) {
                    "SELECT CAST(strftime('%s', ${WorkoutSamplesDbHelper.TIME}) AS INTEGER), " +
                        "\"${SensorType.POWER.name}\" FROM $tableName ORDER BY ${WorkoutSamplesDbHelper.C_ID} ASC"
                } else {
                    "SELECT \"${SensorType.POWER.name}\" FROM $tableName ORDER BY ${WorkoutSamplesDbHelper.C_ID} ASC"
                }

                try {
                    samplesDb.rawQuery(sql, null).use { cursor ->
                        while (cursor.moveToNext()) {
                            if (hasTimeCol) {
                                val ts = if (!cursor.isNull(0)) cursor.getLong(0) else null
                                val power = if (!cursor.isNull(1)) cursor.getDouble(1) else null
                                (timestampsSec as ArrayList<Long?>).add(ts)
                                powerSamples.add(power)
                            } else {
                                val power = if (!cursor.isNull(0)) cursor.getDouble(0) else null
                                powerSamples.add(power)
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Skipping unreadable samples table $tableName during power peak backfill", e)
                    continue
                }

                val peaks = PowerPhysiologyCalculator.computeMmpPeakPowers(
                    powerSamplesWatts = powerSamples,
                    timestampsSec = timestampsSec
                )
                if (peaks.isNotEmpty()) {
                    batchResults.add(workoutId to peaks)
                }
            }

            if (batchResults.isEmpty()) continue

            summariesDb.beginTransaction()
            try {
                for ((workoutId, peaks) in batchResults) {
                    for ((sensorType, peakWatts) in peaks) {
                        summariesManager.updateExtremaValue(
                            summariesDb,
                            workoutId,
                            sensorType,
                            ExtremaType.MAX,
                            peakWatts,
                            null
                        )
                    }
                    summariesManager.saveAccumulatedSensorTypes(summariesDb, workoutId, peaks.keys)
                }
                summariesDb.setTransactionSuccessful()
                updatedWorkouts += batchResults.size
            } catch (e: Exception) {
                Log.e(TAG, "Failed committing historical power peak backfill batch", e)
                hadFatalError = true
                break
            } finally {
                summariesDb.endTransaction()
            }
        }

        return PowerPeakBackfillResult(
            updatedWorkouts = updatedWorkouts,
            completedCleanly = !hadFatalError
        )
    }
}
