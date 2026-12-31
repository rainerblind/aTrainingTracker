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
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import java.io.File
import java.io.FileOutputStream
import java.util.TreeMap
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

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

    /**
     * Durable synchronous marker file stored in `filesDir` after `.attbackup` restore of a legacy
     * archive lacking `Climbs.db`, triggering historical climbs backfill without mutating in-process
     * `SharedPreferences` (`REQ-MIG-066.2`).
     */
    const val CLIMBS_BACKFILL_AFTER_RESTORE_MARKER_FILE: String =
        "climbs_backfill_after_restore.flag"

    /**
     * Durable synchronous marker file written by `EquipmentDbHelper.onUpgrade` (`oldVersion < 3`)
     * so cross-DB equipment deduplication runs off-upgrade via [reconcileEquipmentDuplicatesIfPending]
     * (`REQ-STB-048.3`).
     */
    const val EQUIPMENT_RECONCILIATION_MARKER_FILE: String =
        "equipment_reconciliation_pending.flag"

    private val markerLock = Any()
    private var isPowerPeakBackfillRunning: Boolean = false
    private var powerPeakBackfillRequestGeneration: Long = 0L
    private var isEquipmentReconciliationRunning: Boolean = false
    private var equipmentReconciliationGeneration: Long = 0L

    @Volatile
    private var equipmentReconcileExecutorOverride: Executor? = null

    private val defaultEquipmentReconcileExecutor: ExecutorService by lazy {
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "EquipmentReconcileBackfill").apply { isDaemon = true }
        }
    }

    @androidx.annotation.VisibleForTesting
    internal fun setEquipmentReconcileExecutorForTesting(executor: Executor?) {
        equipmentReconcileExecutorOverride = executor
    }

    private const val POWER_PEAK_SENSORS_SQL =
        "'POWER_PEAK_5S', 'POWER_PEAK_1M', 'POWER_PEAK_5M', 'POWER_PEAK_20M'"

    private const val POWER_SOURCE_SENSORS_SQL = "'POWER', 'NORMALIZED_POWER'"

    private const val MIN_20M_DURATION_SECONDS: Int = 1200

    private val POWER_PEAK_SENSOR_BY_NAME: Map<String, SensorType> = mapOf(
        SensorType.POWER_PEAK_5S.name to SensorType.POWER_PEAK_5S,
        SensorType.POWER_PEAK_1M.name to SensorType.POWER_PEAK_1M,
        SensorType.POWER_PEAK_5M.name to SensorType.POWER_PEAK_5M,
        SensorType.POWER_PEAK_20M.name to SensorType.POWER_PEAK_20M
    )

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

            if (hasPendingEquipmentReconciliation(context)) {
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
     * Checks whether any historical power workouts lack valid `POWER_PEAK_*` (`MAX`) rows,
     * including workouts holding partial peaks missing `POWER_PEAK_20M` (`REQ-DAT-052.4`, `ATT-9911`).
     */
    @JvmStatic
    fun hasPendingHistoricalPowerPeaks(db: SQLiteDatabase): Boolean {
        val maxWattsInt = PowerPhysiologyCalculator.MAX_PLAUSIBLE_POWER_WATTS.toInt()
        val durationExpr = "COALESCE(w.${WorkoutSummaries.TIME_TOTAL_s}, w.${WorkoutSummaries.TIME_ACTIVE_s}, 0)"
        val sql = "SELECT 1 FROM ${WorkoutSummaries.TABLE} w " +
            "WHERE w.${WorkoutSummaries.FILE_BASE_NAME} IS NOT NULL " +
            "AND w.${WorkoutSummaries.FILE_BASE_NAME} != '' " +
            "AND EXISTS (SELECT 1 FROM ${WorkoutSummaries.TABLE_EXTREMA_VALUES} e " +
            "WHERE e.${WorkoutSummaries.WORKOUT_ID} = w.${WorkoutSummaries.C_ID} " +
            "AND e.${WorkoutSummaries.SENSOR_TYPE} IN ($POWER_SOURCE_SENSORS_SQL, $POWER_PEAK_SENSORS_SQL)) " +
            "AND (NOT EXISTS (SELECT 1 FROM ${WorkoutSummaries.TABLE_EXTREMA_VALUES} e " +
            "WHERE e.${WorkoutSummaries.WORKOUT_ID} = w.${WorkoutSummaries.C_ID} " +
            "AND e.${WorkoutSummaries.SENSOR_TYPE} = '${SensorType.POWER_PEAK_5S.name}' " +
            "AND e.${WorkoutSummaries.EXTREMA_TYPE} = '${ExtremaType.MAX.name}' " +
            "AND CAST(e.${WorkoutSummaries.VALUE} AS REAL) > 0 " +
            "AND CAST(e.${WorkoutSummaries.VALUE} AS REAL) <= $maxWattsInt) " +
            "OR (($durationExpr >= $MIN_20M_DURATION_SECONDS OR $durationExpr <= 0) " +
            "AND NOT EXISTS (SELECT 1 FROM ${WorkoutSummaries.TABLE_EXTREMA_VALUES} e " +
            "WHERE e.${WorkoutSummaries.WORKOUT_ID} = w.${WorkoutSummaries.C_ID} " +
            "AND e.${WorkoutSummaries.SENSOR_TYPE} = '${SensorType.POWER_PEAK_20M.name}' " +
            "AND e.${WorkoutSummaries.EXTREMA_TYPE} = '${ExtremaType.MAX.name}' " +
            "AND CAST(e.${WorkoutSummaries.VALUE} AS REAL) > 0 " +
            "AND CAST(e.${WorkoutSummaries.VALUE} AS REAL) <= $maxWattsInt))) " +
            "LIMIT 1"
        return try {
            db.rawQuery(sql, null).use { cursor -> cursor.moveToFirst() }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to check pending historical power peaks", e)
            false
        }
    }

    private fun getMarkerFile(context: Context, fileName: String): File? {
        val appContext = context.applicationContext ?: context
        val dir = try { appContext.filesDir } catch (_: Exception) { null } ?: return null
        return if (dir.path.isNullOrEmpty()) null else File(dir, fileName)
    }

    private fun writeMarkerFile(markerFile: File?, label: String) {
        if (markerFile == null) return
        try {
            markerFile.parentFile?.mkdirs()
            FileOutputStream(markerFile, false).use { fos ->
                fos.write("1\n".toByteArray(Charsets.UTF_8))
                fos.flush()
                fos.fd.sync()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to write $label marker file", e)
        }
    }

    internal fun getPowerPeakBackfillAfterRestoreMarkerFile(context: Context): File? =
        getMarkerFile(context, POWER_PEAK_BACKFILL_AFTER_RESTORE_MARKER_FILE)

    /** Marks post-restore historical power peak backfill required (`REQ-DAT-052.4`). */
    @JvmStatic
    fun markHistoricalPowerPeakBackfillRequiredAfterRestore(context: Context) {
        synchronized(markerLock) {
            powerPeakBackfillRequestGeneration++
            writeMarkerFile(getPowerPeakBackfillAfterRestoreMarkerFile(context), "post-restore power peak")
        }
    }

    internal fun getClimbsBackfillAfterRestoreMarkerFile(context: Context): File? =
        getMarkerFile(context, CLIMBS_BACKFILL_AFTER_RESTORE_MARKER_FILE)

    /** Marks post-restore historical power outlier backfill required (`REQ-DAT-053.7`). */
    @JvmStatic
    fun markHistoricalPowerOutlierBackfillRequiredAfterRestore(context: Context) {
        PowerOutlierBackfillHelper.markBackfillRequiredAfterRestore(context)
    }

    /**
     * Executes idempotent one-time/post-restore historical power outlier backfill on
     * `Dispatchers.IO` (`REQ-DAT-053.7`).
     */
    suspend fun backfillHistoricalPowerOutliersIfPending(
        context: Context,
        onOutliersExcluded: ((List<Long>) -> Unit)? = null
    ): List<Long> = PowerOutlierBackfillHelper.backfillIfPending(context, onOutliersExcluded)

    /** Executes synchronous post-incremental-import historical power outlier backfill (`REQ-DAT-053.7`). */
    @JvmStatic
    @JvmOverloads
    fun backfillHistoricalPowerOutliersAfterIncrementalImport(
        context: Context,
        onOutliersExcluded: ((List<Long>) -> Unit)? = null
    ): List<Long> = PowerOutlierBackfillHelper.backfillAfterIncrementalImport(context, onOutliersExcluded)

    /** Marks post-restore historical distance-offset backfill required (`REQ-MIG-073.3`). */
    @JvmStatic
    fun markHistoricalDistanceOffsetBackfillRequiredAfterRestore(context: Context) {
        DistanceOffsetBackfillHelper.markBackfillRequiredAfterRestore(context)
    }

    /** Executes one-time / post-restore distance-offset backfill on `Dispatchers.IO` (`REQ-MIG-073.3`). */
    suspend fun backfillHistoricalDistanceOffsetsIfPending(
        context: Context,
        onWorkoutsRepaired: ((List<Long>) -> Unit)? = null
    ): List<Long> = DistanceOffsetBackfillHelper.backfillIfPending(context, onWorkoutsRepaired)

    /** Executes synchronous post-incremental-import historical distance-offset backfill (`REQ-MIG-073.3`). */
    @JvmStatic
    @JvmOverloads
    fun backfillHistoricalDistanceOffsetsAfterIncrementalImport(
        context: Context,
        onWorkoutsRepaired: ((List<Long>) -> Unit)? = null
    ): List<Long> = DistanceOffsetBackfillHelper.backfillAfterIncrementalImport(context, onWorkoutsRepaired)

    /** Marks post-restore historical climbs backfill required (`REQ-MIG-066.2`). */
    @JvmStatic
    fun markClimbsBackfillRequiredAfterRestore(context: Context) {
        synchronized(markerLock) {
            writeMarkerFile(getClimbsBackfillAfterRestoreMarkerFile(context), "post-restore climbs")
        }
    }

    /** Returns true when a durable post-restore climbs backfill marker is pending (`REQ-MIG-066.2`). */
    @JvmStatic
    fun hasPendingClimbsBackfillAfterRestore(context: Context?): Boolean =
        context != null && synchronized(markerLock) {
            getClimbsBackfillAfterRestoreMarkerFile(context)?.exists() == true
        }

    /** Clears the durable post-restore climbs backfill marker file (`REQ-MIG-066.2`). */
    @JvmStatic
    fun clearClimbsBackfillAfterRestoreMarker(context: Context?) {
        if (context == null) return
        synchronized(markerLock) {
            deleteMarkerFileIfExists(getClimbsBackfillAfterRestoreMarkerFile(context))
        }
    }

    internal fun getEquipmentReconciliationMarkerFile(context: Context): File? =
        getMarkerFile(context, EQUIPMENT_RECONCILIATION_MARKER_FILE)

    /** Marks off-upgrade equipment reconciliation pending (`REQ-STB-048.3`, null/empty-`filesDir` safe). */
    @JvmStatic
    fun markEquipmentReconciliationRequired(context: Context?) {
        if (context == null) return
        synchronized(markerLock) {
            equipmentReconciliationGeneration++
            writeMarkerFile(getEquipmentReconciliationMarkerFile(context), "equipment reconciliation")
        }
    }

    /** Returns true when a durable equipment reconciliation marker is pending (`REQ-STB-048.3`). */
    @JvmStatic
    fun hasPendingEquipmentReconciliation(context: Context?): Boolean =
        context != null && synchronized(markerLock) { getEquipmentReconciliationMarkerFile(context)?.exists() == true }

    /** Generation-fenced off-upgrade duplicate equipment reconciliation (`REQ-STB-048.3`). */
    @JvmStatic
    @JvmOverloads
    fun reconcileEquipmentDuplicatesIfPending(
        context: Context,
        equipmentDb: SQLiteDatabase? = null,
        summariesDb: SQLiteDatabase? = null,
        sportTypeDb: SQLiteDatabase? = null
    ): Int {
        val appContext = context.applicationContext ?: context
        val markerFile = getEquipmentReconciliationMarkerFile(appContext)
        val acquired = markerFile != null && synchronized(markerLock) {
            if (!markerFile.exists() || isEquipmentReconciliationRunning) false
            else { isEquipmentReconciliationRunning = true; true }
        }
        if (!acquired) return 0
        var totalPruned = 0; var released = false; var keepRunning = true
        try {
            while (keepRunning) {
                val runGen = synchronized(markerLock) { equipmentReconciliationGeneration }
                val res = EquipmentReconciliationHelper.reconcileDuplicatesDetailed(
                    appContext, equipmentDb, summariesDb, sportTypeDb
                )
                totalPruned += res.prunedCount
                keepRunning = if (res.hadFailures) false else !synchronized(markerLock) {
                    if (equipmentReconciliationGeneration != runGen) false
                    else {
                        deleteMarkerFileIfExists(markerFile)
                        isEquipmentReconciliationRunning = false; released = true; true
                    }
                }
            }
        } finally {
            if (!released) synchronized(markerLock) { isEquipmentReconciliationRunning = false }
        }
        return totalPruned
    }

    /**
     * Dispatches pending equipment reconciliation onto the managed daemon executor
     * (`REQ-STB-048.3`, `REQ-STB-066.4.1`).
     */
    @JvmStatic
    @Suppress("TooGenericExceptionCaught")
    fun reconcileEquipmentDuplicatesAsync(context: Context) {
        val appContext = context.applicationContext ?: context
        if (!hasPendingEquipmentReconciliation(appContext)) return
        val executor: Executor = equipmentReconcileExecutorOverride ?: defaultEquipmentReconcileExecutor
        try {
            executor.execute {
                try {
                    reconcileEquipmentDuplicatesIfPending(appContext)
                } catch (e: Exception) {
                    runCatching { Log.w(TAG, "Background equipment reconciliation failed", e) }
                }
            }
        } catch (e: RejectedExecutionException) {
            runCatching { Log.w(TAG, "Equipment reconciliation executor rejected task", e) }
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
        backfillHistoricalPowerOutliersIfPending(context)
        backfillHistoricalDistanceOffsetsIfPending(context)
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
            val lapsDb = LapsDatabaseManager.getInstance(context).database
            backfillHistoricalPowerPeaksSynchronous(context, summariesDb, samplesDb)
            PowerOutlierBackfillHelper.backfillSynchronous(summariesDb, samplesDb)
            DistanceOffsetBackfillHelper.backfillSynchronous(summariesDb, samplesDb, lapsDb)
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

            // 5. Off-upgrade duplicate equipment reconciliation (REQ-STB-048.3)
            reconcileEquipmentDuplicatesIfPending(context)

            Log.i(TAG, "Database backfill execution completed successfully.")
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.e(TAG, "Error during backfill execution", e)
        }
    }

    /**
     * One-time, crash-safe, re-entry-guarded background backfill of historical `POWER_PEAK_5S/1M/5M/20M`
     * extrema (`REQ-DAT-052.4`, `ATT-9911`). Uses [SettingsDataStore.KEY_HISTORICAL_POWER_PEAK_BACKFILL_V2]
     * as an O(1) completion guard (honoring post-restore re-trigger markers) and invokes [onBenchmarksUpdated]
     * when `>= 1` workout receives missing `POWER_PEAK_*` rows without upward `database -> ui` imports.
     *
     * @return Number of workouts whose missing `POWER_PEAK_*` rows were persisted during this pass.
     */
    private fun tryAcquirePowerPeakBackfillLock(): Boolean = synchronized(markerLock) {
        if (isPowerPeakBackfillRunning) {
            false
        } else {
            isPowerPeakBackfillRunning = true
            true
        }
    }

    private fun deleteMarkerFileIfExists(markerFile: File?) {
        if (markerFile != null && markerFile.exists() && !markerFile.delete() && markerFile.exists()) {
            Log.w(TAG, "Failed to delete post-restore power peak backfill marker file")
        }
    }

    private fun tryCompleteAndReleaseBackfillLocked(scanGen: Long, markerFile: File?): Boolean =
        synchronized(markerLock) {
            if (powerPeakBackfillRequestGeneration != scanGen) {
                false
            } else {
                deleteMarkerFileIfExists(markerFile)
                isPowerPeakBackfillRunning = false
                true
            }
        }

    private inline fun runPowerPeakBackfillLoop(
        appContext: Context,
        markerFile: File?,
        onCleanPass: () -> Unit
    ): Pair<Int, Boolean> {
        val summariesProvider: () -> SQLiteDatabase = {
            WorkoutSummariesDatabaseManager.getInstance(appContext).database
        }
        val samplesProvider: () -> SQLiteDatabase? = {
            WorkoutSamplesDatabaseManager.getInstance(appContext).database
        }
        var totalUpdated = 0
        var released = false
        var keepScanning = true
        while (keepScanning) {
            val scanGen = synchronized(markerLock) { powerPeakBackfillRequestGeneration }
            val result = runPowerPeakBackfillScan(appContext, summariesProvider, samplesProvider)
            totalUpdated += result.updatedWorkouts
            if (!result.completedCleanly) {
                keepScanning = false
            } else {
                onCleanPass()
                if (tryCompleteAndReleaseBackfillLocked(scanGen, markerFile)) {
                    released = true
                    keepScanning = false
                }
            }
        }
        return totalUpdated to released
    }

    suspend fun backfillHistoricalPowerPeaksIfPending(
        context: Context,
        onBenchmarksUpdated: (() -> Unit)? = null
    ): Int = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext ?: context
        val markerFile = getPowerPeakBackfillAfterRestoreMarkerFile(appContext) ?: return@withContext 0
        val forceAfterRestore = synchronized(markerLock) { markerFile.exists() }
        val settingsDataStore = SettingsDataStore.getInstance(appContext)

        if (!forceAfterRestore && settingsDataStore.isHistoricalPowerPeakBackfillCompleted()) {
            return@withContext 0
        }
        if (!tryAcquirePowerPeakBackfillLock()) {
            return@withContext 0
        }
        var released = false
        try {
            val (totalUpdated, wasReleased) = runPowerPeakBackfillLoop(appContext, markerFile) {
                settingsDataStore.setHistoricalPowerPeakBackfillCompleted(true)
            }
            released = wasReleased
            if (totalUpdated > 0) {
                onBenchmarksUpdated?.invoke()
            }
            totalUpdated
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.e(TAG, "Error during historical power peak backfill", e)
            0
        } finally {
            if (!released) {
                synchronized(markerLock) { isPowerPeakBackfillRunning = false }
            }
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
        if (!tryAcquirePowerPeakBackfillLock()) {
            return 0
        }
        var released = false
        return try {
            val markerFile = getPowerPeakBackfillAfterRestoreMarkerFile(appContext)
            val (totalUpdated, wasReleased) = runPowerPeakBackfillLoop(appContext, markerFile) {}
            released = wasReleased
            if (totalUpdated > 0) {
                onBenchmarksUpdated?.invoke()
            }
            totalUpdated
        } catch (e: Exception) {
            Log.e(TAG, "Error during incremental-import historical power peak backfill", e)
            0
        } finally {
            if (!released) {
                synchronized(markerLock) { isPowerPeakBackfillRunning = false }
            }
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
        synchronized(markerLock) {
            if (isPowerPeakBackfillRunning) {
                return 0
            }
            isPowerPeakBackfillRunning = true
        }
        return try {
            val appContext = context.applicationContext ?: context
            val result = runPowerPeakBackfillScan(appContext, { summariesDb }, { samplesDb })
            if (result.updatedWorkouts > 0) {
                onBenchmarksUpdated?.invoke()
            }
            result.updatedWorkouts
        } catch (e: Exception) {
            Log.e(TAG, "Error during synchronous historical power peak backfill", e)
            0
        } finally {
            synchronized(markerLock) {
                isPowerPeakBackfillRunning = false
            }
        }
    }

    private data class PowerPeakBackfillResult(
        val updatedWorkouts: Int,
        val completedCleanly: Boolean
    )

    private fun runPowerPeakBackfillScan(
        context: Context,
        summariesDbProvider: () -> SQLiteDatabase,
        samplesDbProvider: () -> SQLiteDatabase?
    ): PowerPeakBackfillResult {
        val initialSummariesDb = summariesDbProvider()
        val initialSamplesDb = samplesDbProvider()
        val maxWattsInt = PowerPhysiologyCalculator.MAX_PLAUSIBLE_POWER_WATTS.toInt()
        val candidates = if (initialSummariesDb.isOpen && initialSamplesDb != null && initialSamplesDb.isOpen) {
            loadPowerPeakCandidates(initialSummariesDb, maxWattsInt)
        } else {
            null
        }
        val existingSampleTables = if (candidates != null && initialSamplesDb != null) {
            if (candidates.isEmpty()) emptyMap() else loadSampleTablesCaseInsensitive(initialSamplesDb)
        } else {
            null
        }
        return when {
            candidates == null || existingSampleTables == null ->
                PowerPeakBackfillResult(updatedWorkouts = 0, completedCleanly = false)
            candidates.isEmpty() ->
                PowerPeakBackfillResult(updatedWorkouts = 0, completedCleanly = true)
            else -> executePowerPeakBatches(
                context = context,
                candidates = candidates,
                initialSummariesDb = initialSummariesDb,
                summariesDbProvider = summariesDbProvider,
                samplesDbProvider = samplesDbProvider,
                existingSampleTables = existingSampleTables,
                maxWattsInt = maxWattsInt
            )
        }
    }

    @Suppress("LongParameterList")
    private fun executePowerPeakBatches(
        context: Context,
        candidates: List<Pair<Long, String>>,
        initialSummariesDb: SQLiteDatabase,
        summariesDbProvider: () -> SQLiteDatabase,
        samplesDbProvider: () -> SQLiteDatabase?,
        existingSampleTables: Map<String, String>,
        maxWattsInt: Int
    ): PowerPeakBackfillResult {
        val existingPeakSensorsByWorkout = loadExistingValidMaxPeakSensors(initialSummariesDb, maxWattsInt)
        val summariesManager = WorkoutSummariesDatabaseManager.getInstance(context)
        var updatedWorkouts = 0
        var hadFatalError = false
        for (batch in candidates.chunked(HISTORICAL_POWER_PEAK_BATCH_SIZE)) {
            val batchUpdated = processPowerPeakBatch(
                batch = batch,
                summariesDb = summariesDbProvider(),
                samplesDb = samplesDbProvider(),
                summariesManager = summariesManager,
                existingPeakSensorsByWorkout = existingPeakSensorsByWorkout,
                existingSampleTables = existingSampleTables,
                maxWattsInt = maxWattsInt
            )
            if (batchUpdated < 0) {
                hadFatalError = true
                break
            }
            updatedWorkouts += batchUpdated
        }
        return PowerPeakBackfillResult(updatedWorkouts = updatedWorkouts, completedCleanly = !hadFatalError)
    }

    private fun loadPowerPeakCandidates(
        summariesDb: SQLiteDatabase,
        maxWattsInt: Int
    ): List<Pair<Long, String>>? {
        val expectedPeakCount = POWER_PEAK_SENSOR_BY_NAME.size
        val candidateSql = "SELECT w.${WorkoutSummaries.C_ID}, w.${WorkoutSummaries.FILE_BASE_NAME} " +
            "FROM ${WorkoutSummaries.TABLE} w " +
            "WHERE w.${WorkoutSummaries.FILE_BASE_NAME} IS NOT NULL " +
            "AND w.${WorkoutSummaries.FILE_BASE_NAME} != '' " +
            "AND (SELECT COUNT(DISTINCT e.${WorkoutSummaries.SENSOR_TYPE}) " +
            "FROM ${WorkoutSummaries.TABLE_EXTREMA_VALUES} e " +
            "WHERE e.${WorkoutSummaries.WORKOUT_ID} = w.${WorkoutSummaries.C_ID} " +
            "AND e.${WorkoutSummaries.SENSOR_TYPE} IN ($POWER_PEAK_SENSORS_SQL) " +
            "AND e.${WorkoutSummaries.EXTREMA_TYPE} = '${ExtremaType.MAX.name}' " +
            "AND CAST(e.${WorkoutSummaries.VALUE} AS REAL) > 0 " +
            "AND CAST(e.${WorkoutSummaries.VALUE} AS REAL) <= $maxWattsInt) < $expectedPeakCount " +
            "ORDER BY w.${WorkoutSummaries.C_ID} ASC"
        return try {
            summariesDb.rawQuery(candidateSql, null).use(::readPowerPeakCandidates)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to query candidate workouts for power peak backfill", e)
            null
        }
    }

    private fun readPowerPeakCandidates(cursor: android.database.Cursor): List<Pair<Long, String>> {
        val candidates = ArrayList<Pair<Long, String>>()
        while (cursor.moveToNext()) {
            val workoutId = cursor.getLong(0)
            val baseFileName = cursor.getString(1)
            if (workoutId > 0L && !baseFileName.isNullOrBlank()) {
                candidates.add(workoutId to baseFileName)
            }
        }
        return candidates
    }

    @Suppress("LongParameterList")
    private fun processPowerPeakBatch(
        batch: List<Pair<Long, String>>,
        summariesDb: SQLiteDatabase,
        samplesDb: SQLiteDatabase?,
        summariesManager: WorkoutSummariesDatabaseManager,
        existingPeakSensorsByWorkout: Map<Long, MutableSet<SensorType>>,
        existingSampleTables: Map<String, String>,
        maxWattsInt: Int
    ): Int {
        if (!summariesDb.isOpen || samplesDb == null || !samplesDb.isOpen) {
            return -1
        }
        val batchResults = ArrayList<Pair<Long, Map<SensorType, Double>>>(batch.size)
        for ((workoutId, baseFileName) in batch) {
            val existingPeaks = existingPeakSensorsByWorkout[workoutId].orEmpty()
            val missingPeaks = computeMissingPowerPeaksForWorkout(
                samplesDb = samplesDb,
                existingSampleTables = existingSampleTables,
                baseFileName = baseFileName,
                existingPeaks = existingPeaks,
                maxWattsInt = maxWattsInt
            )
            if (missingPeaks.isNotEmpty()) {
                batchResults.add(workoutId to missingPeaks)
            }
        }
        return if (batchResults.isEmpty()) 0 else commitPowerPeakBatch(summariesDb, summariesManager, batchResults)
    }

    private fun commitPowerPeakBatch(
        summariesDb: SQLiteDatabase,
        summariesManager: WorkoutSummariesDatabaseManager,
        batchResults: List<Pair<Long, Map<SensorType, Double>>>
    ): Int {
        summariesDb.beginTransaction()
        return try {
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
            batchResults.size
        } catch (e: Exception) {
            Log.e(TAG, "Failed committing historical power peak backfill batch", e)
            -1
        } finally {
            summariesDb.endTransaction()
        }
    }

    private fun loadExistingValidMaxPeakSensors(
        summariesDb: SQLiteDatabase,
        maxWattsInt: Int
    ): Map<Long, MutableSet<SensorType>> {
        val map = HashMap<Long, MutableSet<SensorType>>()
        val sql = "SELECT ${WorkoutSummaries.WORKOUT_ID}, ${WorkoutSummaries.SENSOR_TYPE} " +
            "FROM ${WorkoutSummaries.TABLE_EXTREMA_VALUES} " +
            "WHERE ${WorkoutSummaries.SENSOR_TYPE} IN ($POWER_PEAK_SENSORS_SQL) " +
            "AND ${WorkoutSummaries.EXTREMA_TYPE} = '${ExtremaType.MAX.name}' " +
            "AND CAST(${WorkoutSummaries.VALUE} AS REAL) > 0 " +
            "AND CAST(${WorkoutSummaries.VALUE} AS REAL) <= $maxWattsInt"
        try {
            collectValidPeakSensors(summariesDb, sql, map)
        } catch (e: Exception) {
            Log.w(TAG, "Failed preloading existing power peak sensor sets", e)
        }
        return map
    }

    private fun collectValidPeakSensors(
        summariesDb: SQLiteDatabase,
        sql: String,
        target: MutableMap<Long, MutableSet<SensorType>>
    ) {
        summariesDb.rawQuery(sql, null).use { cursor ->
            while (cursor.moveToNext()) {
                val workoutId = cursor.getLong(0)
                val sensorType = cursor.getString(1)?.let { POWER_PEAK_SENSOR_BY_NAME[it] }
                if (sensorType != null) {
                    target.getOrPut(workoutId) { HashSet() }.add(sensorType)
                }
            }
        }
    }

    private fun loadSampleTablesCaseInsensitive(samplesDb: SQLiteDatabase): Map<String, String>? {
        val tables = TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER)
        return try {
            collectSampleTableNames(samplesDb, tables)
            tables
        } catch (e: Exception) {
            Log.e(TAG, "Failed to list sample tables for power peak backfill", e)
            null
        }
    }

    private fun collectSampleTableNames(samplesDb: SQLiteDatabase, tables: MutableMap<String, String>) {
        samplesDb.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table'", null).use { cursor ->
            while (cursor.moveToNext()) {
                val name = cursor.getString(0)
                if (!name.isNullOrEmpty()) {
                    tables[name] = name
                }
            }
        }
    }

    private fun computeMissingPowerPeaksForWorkout(
        samplesDb: SQLiteDatabase,
        existingSampleTables: Map<String, String>,
        baseFileName: String,
        existingPeaks: Set<SensorType>,
        maxWattsInt: Int
    ): Map<SensorType, Double> {
        val tableName = resolveValidatedPowerTableName(samplesDb, existingSampleTables, baseFileName, maxWattsInt)
        val samples = tableName?.let { readPowerSamplesFromTable(samplesDb, it) }
        return if (samples == null) {
            emptyMap()
        } else {
            PowerPhysiologyCalculator.computeMmpPeakPowers(
                powerSamplesWatts = samples.first,
                timestampsSec = samples.second
            ).filterKeys { it !in existingPeaks }
        }
    }

    private fun resolveValidatedPowerTableName(
        samplesDb: SQLiteDatabase,
        existingSampleTables: Map<String, String>,
        baseFileName: String,
        maxWattsInt: Int
    ): String? {
        val actualTableName = existingSampleTables[baseFileName]
        val tableName = actualTableName?.let {
            try {
                WorkoutSamplesDatabaseManager.getTableName(it)
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "Skipping invalid sample table name during power peak backfill: $it", e)
                null
            }
        }
        val isValidPowerTable = tableName != null &&
            SqliteSchemaUtils.hasColumn(samplesDb, tableName, SensorType.POWER.name) &&
            checkPositivePowerSample(samplesDb, tableName, maxWattsInt)
        return if (isValidPowerTable) tableName else null
    }

    private fun checkPositivePowerSample(
        samplesDb: SQLiteDatabase,
        tableName: String,
        maxWattsInt: Int
    ): Boolean = try {
        samplesDb.rawQuery(
            "SELECT 1 FROM $tableName WHERE \"${SensorType.POWER.name}\" > 0 " +
                "AND \"${SensorType.POWER.name}\" <= $maxWattsInt LIMIT 1",
            null
        ).use { cursor -> cursor.moveToFirst() }
    } catch (e: Exception) {
        Log.w(TAG, "Skipping unreadable power probe on $tableName during power peak backfill", e)
        false
    }

    private fun readPowerSamplesFromTable(
        samplesDb: SQLiteDatabase,
        tableName: String
    ): Pair<List<Double?>, List<Long?>>? {
        val hasTimeCol = SqliteSchemaUtils.hasColumn(samplesDb, tableName, WorkoutSamplesDbHelper.TIME)
        val powerSamples = ArrayList<Double?>()
        val timestampsSec = if (hasTimeCol) ArrayList<Long?>() else emptyList<Long?>()
        val sql = if (hasTimeCol) {
            "SELECT CAST(strftime('%s', TRIM(${WorkoutSamplesDbHelper.TIME})) AS INTEGER), " +
                "\"${SensorType.POWER.name}\" FROM $tableName ORDER BY ${WorkoutSamplesDbHelper.C_ID} ASC"
        } else {
            "SELECT \"${SensorType.POWER.name}\" FROM $tableName ORDER BY ${WorkoutSamplesDbHelper.C_ID} ASC"
        }
        return try {
            readPowerCursorRows(samplesDb, sql, hasTimeCol, powerSamples, timestampsSec as? ArrayList<Long?>)
            powerSamples to timestampsSec
        } catch (e: Exception) {
            Log.w(TAG, "Skipping unreadable samples table $tableName during power peak backfill", e)
            null
        }
    }

    private fun readPowerCursorRows(
        samplesDb: SQLiteDatabase,
        sql: String,
        hasTimeCol: Boolean,
        powerSamples: MutableList<Double?>,
        timestampsSec: MutableList<Long?>?
    ) {
        samplesDb.rawQuery(sql, null).use { cursor ->
            while (cursor.moveToNext()) {
                if (hasTimeCol) {
                    timestampsSec?.add(if (!cursor.isNull(0)) cursor.getLong(0) else null)
                    powerSamples.add(if (!cursor.isNull(1)) cursor.getDouble(1) else null)
                } else {
                    powerSamples.add(if (!cursor.isNull(0)) cursor.getDouble(0) else null)
                }
            }
        }
    }
}
