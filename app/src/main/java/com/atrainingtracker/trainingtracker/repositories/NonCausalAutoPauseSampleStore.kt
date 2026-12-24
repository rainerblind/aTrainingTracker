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

package com.atrainingtracker.trainingtracker.repositories

import android.content.ContentValues
import android.content.Context
import android.database.SQLException
import android.database.sqlite.SQLiteDatabase
import android.provider.BaseColumns
import android.util.Log
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.banalservice.sensor.SensorValueType
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesColumnCache
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.tracker.model.ExtremaUpdate
import com.atrainingtracker.trainingtracker.tracker.model.LiveWorkoutCardStateStore
import com.atrainingtracker.trainingtracker.tracker.model.StreamIncrement
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository

/**
 * Encapsulated SQLite persistence store for non-causal auto-pause sample trimming and
 * chronological resume-debounce batch backfilling (`REQ-TRK-111.1`–`.3`, `ATT-10895`).
 *
 * All database managers, table names, and cursors stay strictly private to the repository layer
 * (`docs/coding_standards.md` §2.5). Every method must execute on `TrackerService.mDbExecutor`
 * using the canonical `samplesDb -> summariesDb` nested transaction hierarchy.
 */
class NonCausalAutoPauseSampleStore internal constructor(
    private val samplesManagerProvider: () -> WorkoutSamplesDatabaseManager,
    private val summariesManagerProvider: () -> WorkoutSummariesDatabaseManager,
    private val cardStateStore: LiveWorkoutCardStateStore = LiveWorkoutCardStateStore.Default
) {
    constructor(context: Context) : this(
        samplesManagerProvider = {
            WorkoutSamplesDatabaseManager.getInstance(context.applicationContext ?: context)
        },
        summariesManagerProvider = {
            WorkoutSummariesDatabaseManager.getInstance(context.applicationContext ?: context)
        }
    )

    /**
     * Single buffered resume-debounce row ready for chronological SQLite batch insertion.
     */
    data class BackfillRow(
        val samplingValues: ContentValues,
        val name2Type: Map<String, SensorValueType>?
    )

    private data class DbContext(
        val samplesManager: WorkoutSamplesDatabaseManager,
        val summariesManager: WorkoutSummariesDatabaseManager,
        val samplesDb: SQLiteDatabase,
        val summariesDb: SQLiteDatabase,
        val tableName: String
    )

    /**
     * Queries `SELECT COALESCE(MAX(_id), 0)` for [baseFileName]'s samples table.
     *
     * Returns `null` on invalid input or SQLite error so callers fail closed and never execute
     * an unbounded delete (`REQ-TRK-111.1`). A return value of `0L` is valid for an empty table.
     */
    fun queryMaxSampleId(baseFileName: String?): Long? {
        if (baseFileName.isNullOrBlank()) return null
        return runCatching {
            val samplesDb: SQLiteDatabase? = samplesManagerProvider().database
            if (samplesDb == null) {
                null
            } else {
                val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
                samplesDb.rawQuery(
                    "SELECT COALESCE(MAX(${BaseColumns._ID}), 0) FROM $tableName",
                    null
                ).use { cursor ->
                    if (cursor.moveToFirst()) cursor.getLong(0) else 0L
                }
            }
        }.onFailure { err ->
            safeLogWarn("Failed querying max sample id for $baseFileName", err)
        }.getOrNull()
    }

    /**
     * Atomically trims stationary pause-debounce rows (`WHERE _id > afterSampleId`) and syncs
     * `WorkoutSummaries`, `SPEED_mps` `AVG` extrema, and [LiveWorkoutCardStateStore]
     * (`REQ-TRK-111.1`).
     *
     * When [afterSampleId] is `null` (e.g. `N == 1` direct pause or failed capture), fails closed
     * by skipping `DELETE` while still synchronizing summary and live card state.
     *
     * @return Number of deleted sample rows (`0` when fail-closed or on rollback).
     */
    @Suppress("LongParameterList")
    fun trimDebounceSamplesAndSyncSummary(
        baseFileName: String?,
        workoutId: Long,
        afterSampleId: Long?,
        activeTimeSec: Int,
        totalTimeSec: Int,
        distanceTotalM: Double,
        avgSpeedCount: Int?,
        isPaused: Boolean
    ): Int {
        val safeActive = activeTimeSec.coerceAtLeast(0)
        val safeTotal = totalTimeSec.coerceAtLeast(0)
        val avgSpeedMps = computeAuthoritativeAvgSpeed(distanceTotalM, safeActive)

        var deletedRows = 0
        if (afterSampleId == null || baseFileName.isNullOrBlank()) {
            syncRewoundSummaryOnly(workoutId, safeActive, safeTotal, distanceTotalM, avgSpeedCount, isPaused)
        } else {
            val dbCtx = resolveDbContext(baseFileName)
            if (dbCtx != null) {
                deletedRows = executeTrimTransaction(
                    dbCtx, workoutId, afterSampleId, safeActive, safeTotal, avgSpeedMps, avgSpeedCount, isPaused
                )
            }
        }
        return deletedRows
    }

    /**
     * Synchronizes `WorkoutSummaries` (`TIME_ACTIVE_s`, `TIME_TOTAL_s`, `SPEED_AVERAGE_mps`),
     * `SPEED_mps` `AVG` extrema, and [LiveWorkoutCardStateStore] without deleting sample rows
     * (used on `N == 1` fail-closed pause confirmation and stray `-1 s` pause-lag rewinds,
     * `REQ-TRK-111.1`, `REQ-TRK-111.3`).
     */
    @Suppress("LongParameterList")
    fun syncRewoundSummaryOnly(
        workoutId: Long,
        activeTimeSec: Int,
        totalTimeSec: Int,
        distanceTotalM: Double,
        avgSpeedCount: Int?,
        isPaused: Boolean
    ): Boolean {
        val summariesManager = if (workoutId > 0L) runCatching { summariesManagerProvider() }.getOrNull() else null
        val summariesDb = summariesManager?.database ?: return false

        val safeActive = activeTimeSec.coerceAtLeast(0)
        val safeTotal = totalTimeSec.coerceAtLeast(0)
        val avgSpeedMps = computeAuthoritativeAvgSpeed(distanceTotalM, safeActive)

        var committed = false
        summariesDb.beginTransaction()
        try {
            runCatching {
                applyRewoundSummaryLocked(
                    summariesDb, summariesManager, workoutId, safeActive, safeTotal, avgSpeedMps, avgSpeedCount
                )
                summariesDb.setTransactionSuccessful()
                committed = true
            }.onFailure { err ->
                safeLogWarn("Failed syncing rewound summary for workoutId=$workoutId", err)
            }
        } finally {
            summariesDb.endTransaction()
        }

        if (committed) {
            cardStateStore.onActiveTimeRewound(
                workoutId = workoutId,
                activeTimeSec = safeActive.toLong(),
                totalTimeSec = safeTotal.toLong(),
                avgSpeedMps = avgSpeedMps,
                isPaused = isPaused
            )
        }
        return committed
    }

    /**
     * Atomically batch-inserts all chronological resume-debounce [rows] inside a single nested
     * `samplesDb -> summariesDb` transaction and synchronizes `WorkoutSummaries`, `ExtremaValues`,
     * map/stream increments, and [LiveWorkoutCardStateStore] (`REQ-TRK-111.2`).
     *
     * @return Number of inserted sample rows (`0` on empty input or transaction failure).
     */
    @Suppress("LongParameterList")
    fun insertBackfilledSamplesAndSyncSummary(
        baseFileName: String,
        workoutId: Long,
        rows: List<BackfillRow>,
        lastSummaryValues: ContentValues,
        extremaUpdates: List<ExtremaUpdate>,
        streamIncrements: List<StreamIncrement>,
        onSampleFailure: WorkoutRepository.LiveSampleFailureCallback? = null
    ): Int {
        val dbCtx = if (baseFileName.isNotBlank() && rows.isNotEmpty()) resolveDbContext(baseFileName) else null
        if (dbCtx == null) return 0
        return executeBackfillTransaction(
            dbCtx, baseFileName, workoutId, rows, lastSummaryValues, extremaUpdates, streamIncrements, onSampleFailure
        )
    }

    private fun resolveDbContext(baseFileName: String): DbContext? {
        val samplesManager = runCatching { samplesManagerProvider() }.getOrNull()
        val summariesManager = runCatching { summariesManagerProvider() }.getOrNull()
        val samplesDb = samplesManager?.database
        val summariesDb = summariesManager?.database
        return samplesManager?.let { sMgr ->
            summariesManager?.let { sumMgr ->
                if (samplesDb != null && summariesDb != null) {
                    DbContext(
                        samplesManager = sMgr,
                        summariesManager = sumMgr,
                        samplesDb = samplesDb,
                        summariesDb = summariesDb,
                        tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
                    )
                } else {
                    null
                }
            }
        }
    }

    @Suppress("LongParameterList")
    private fun executeTrimTransaction(
        dbCtx: DbContext,
        workoutId: Long,
        afterSampleId: Long,
        safeActive: Int,
        safeTotal: Int,
        avgSpeedMps: Double,
        avgSpeedCount: Int?,
        isPaused: Boolean
    ): Int {
        var deletedRows = 0
        var samplesCommitted = false
        var summariesCommitted = false
        dbCtx.samplesDb.beginTransaction()
        try {
            runCatching {
                deletedRows = dbCtx.samplesDb.delete(
                    dbCtx.tableName,
                    "${BaseColumns._ID} > ?",
                    arrayOf(afterSampleId.toString())
                )
                dbCtx.summariesDb.beginTransaction()
                try {
                    applyRewoundSummaryLocked(
                        dbCtx.summariesDb, dbCtx.summariesManager,
                        workoutId, safeActive, safeTotal, avgSpeedMps, avgSpeedCount
                    )
                    dbCtx.summariesDb.setTransactionSuccessful()
                    summariesCommitted = true
                } finally {
                    dbCtx.summariesDb.endTransaction()
                }
                dbCtx.samplesDb.setTransactionSuccessful()
                samplesCommitted = true
            }.onFailure { err ->
                deletedRows = 0
                safeLogWarn("Failed trimming debounce samples for table ${dbCtx.tableName} afterId=$afterSampleId", err)
            }
        } finally {
            dbCtx.samplesDb.endTransaction()
            if (!samplesCommitted) {
                dbCtx.samplesManager.invalidateTableColumnsCache(dbCtx.tableName)
            }
        }

        if (summariesCommitted && workoutId > 0L) {
            cardStateStore.onActiveTimeRewound(
                workoutId = workoutId,
                activeTimeSec = safeActive.toLong(),
                totalTimeSec = safeTotal.toLong(),
                avgSpeedMps = avgSpeedMps,
                isPaused = isPaused
            )
        }
        return deletedRows
    }

    @Suppress("LongParameterList")
    private fun executeBackfillTransaction(
        dbCtx: DbContext,
        baseFileName: String,
        workoutId: Long,
        rows: List<BackfillRow>,
        lastSummaryValues: ContentValues,
        extremaUpdates: List<ExtremaUpdate>,
        streamIncrements: List<StreamIncrement>,
        onSampleFailure: WorkoutRepository.LiveSampleFailureCallback?
    ): Int {
        var insertedCount = 0
        var samplesCommitted = false
        var summariesCommitted = false
        dbCtx.samplesDb.beginTransaction()
        try {
            runCatching {
                insertedCount = insertAllBackfillRowsLocked(dbCtx, baseFileName, rows, onSampleFailure)
                if (insertedCount > 0) {
                    summariesCommitted = commitBackfillSummaryLocked(
                        dbCtx, workoutId, lastSummaryValues, extremaUpdates, streamIncrements
                    )
                    dbCtx.samplesDb.setTransactionSuccessful()
                    samplesCommitted = true
                }
            }.onFailure { err ->
                insertedCount = 0
                onSampleFailure?.onFailure(
                    "Error during resume backfill DB write for table ${dbCtx.tableName}",
                    err as? Exception
                )
            }
        } finally {
            dbCtx.samplesDb.endTransaction()
            if (!samplesCommitted) {
                dbCtx.samplesManager.invalidateTableColumnsCache(dbCtx.tableName)
            }
        }

        if (samplesCommitted && summariesCommitted && workoutId > 0L) {
            cardStateStore.onLiveSamplePersisted(
                workoutId, lastSummaryValues, rows.last().samplingValues, extremaUpdates
            )
        }
        return insertedCount
    }

    private fun insertAllBackfillRowsLocked(
        dbCtx: DbContext,
        baseFileName: String,
        rows: List<BackfillRow>,
        onSampleFailure: WorkoutRepository.LiveSampleFailureCallback?
    ): Int {
        var insertedCount = 0
        for (row in rows) {
            val ok = insertSingleRowWithSelfHeal(
                dbCtx.samplesManager, dbCtx.samplesDb, dbCtx.tableName, baseFileName, row, onSampleFailure
            )
            if (ok) insertedCount++
        }
        return insertedCount
    }

    private fun commitBackfillSummaryLocked(
        dbCtx: DbContext,
        workoutId: Long,
        lastSummaryValues: ContentValues,
        extremaUpdates: List<ExtremaUpdate>,
        streamIncrements: List<StreamIncrement>
    ): Boolean {
        var committed = false
        dbCtx.summariesDb.beginTransaction()
        try {
            if (workoutId > 0L) {
                applyBackfillExtremaAndSummaryLocked(
                    dbCtx.summariesDb, dbCtx.summariesManager,
                    workoutId, lastSummaryValues, extremaUpdates, streamIncrements
                )
            }
            dbCtx.summariesDb.setTransactionSuccessful()
            committed = true
        } finally {
            dbCtx.summariesDb.endTransaction()
        }
        return committed
    }

    @Suppress("LongParameterList")
    private fun applyRewoundSummaryLocked(
        summariesDb: SQLiteDatabase,
        summariesManager: WorkoutSummariesDatabaseManager,
        workoutId: Long,
        safeActive: Int,
        safeTotal: Int,
        avgSpeedMps: Double,
        avgSpeedCount: Int?
    ) {
        if (workoutId <= 0L) return
        val cv = ContentValues().apply {
            put(WorkoutSummaries.TIME_ACTIVE_s, safeActive)
            put(WorkoutSummaries.TIME_TOTAL_s, safeTotal)
            put(WorkoutSummaries.SPEED_AVERAGE_mps, avgSpeedMps)
        }
        summariesDb.update(
            WorkoutSummaries.TABLE,
            cv,
            "${WorkoutSummaries.C_ID}=?",
            arrayOf(workoutId.toString())
        )
        summariesManager.updateExtremaValue(
            summariesDb,
            workoutId,
            SensorType.SPEED_mps,
            ExtremaType.AVG,
            avgSpeedMps,
            null,
            avgSpeedCount
        )
    }

    @Suppress("LongParameterList")
    private fun applyBackfillExtremaAndSummaryLocked(
        summariesDb: SQLiteDatabase,
        summariesManager: WorkoutSummariesDatabaseManager,
        workoutId: Long,
        lastSummaryValues: ContentValues,
        extremaUpdates: List<ExtremaUpdate>,
        streamIncrements: List<StreamIncrement>
    ) {
        for (u in extremaUpdates) {
            summariesManager.updateExtremaValue(
                summariesDb, workoutId, u.type, u.extrema, u.value, u.pos, u.count
            )
        }
        summariesDb.update(
            WorkoutSummaries.TABLE,
            lastSummaryValues,
            "${WorkoutSummaries.C_ID}=?",
            arrayOf(workoutId.toString())
        )
        for (inc in streamIncrements) {
            summariesManager.appendToMapAndStreams(
                workoutId, inc.polylineIncrement, inc.altitudeIncrement, inc.distanceIncrement
            )
        }
    }

    @Suppress("LongParameterList")
    private fun insertSingleRowWithSelfHeal(
        samplesManager: WorkoutSamplesDatabaseManager,
        samplesDb: SQLiteDatabase,
        tableName: String,
        baseFileName: String,
        row: BackfillRow,
        onSampleFailure: WorkoutRepository.LiveSampleFailureCallback?
    ): Boolean {
        return try {
            samplesManager.ensureColumnsForInsert(samplesDb, tableName, row.samplingValues, row.name2Type)
            samplesDb.insertOrThrow(tableName, null, row.samplingValues)
            true
        } catch (e: SQLException) {
            samplesManager.invalidateTableColumnsCache(tableName)
            selfHealAndRetryInsert(samplesManager, samplesDb, tableName, baseFileName, row, e, onSampleFailure)
        }
    }

    @Suppress("LongParameterList")
    private fun selfHealAndRetryInsert(
        samplesManager: WorkoutSamplesDatabaseManager,
        samplesDb: SQLiteDatabase,
        tableName: String,
        baseFileName: String,
        row: BackfillRow,
        insertException: SQLException,
        onSampleFailure: WorkoutRepository.LiveSampleFailureCallback?
    ): Boolean {
        val errMsg = insertException.message
        val recoverable = when {
            errMsg != null && errMsg.contains("no such table") -> {
                runCatching {
                    samplesManager.createNewTable(baseFileName, SensorType.entries)
                }.onFailure { err ->
                    onSampleFailure?.onFailure(
                        "Failed to self-heal missing backfill table $tableName",
                        err as? Exception
                    )
                }.isSuccess
            }
            errMsg != null && !errMsg.contains("no such column") && !errMsg.contains("has no column named") -> {
                onSampleFailure?.onFailure("Unrecoverable SQLite error backfilling table $tableName", insertException)
                false
            }
            else -> true
        }
        if (!recoverable) return false

        return runCatching {
            val existingColumns = SqliteSchemaUtils.getTableColumnNames(samplesDb, tableName).toMutableSet()
            for (key in row.samplingValues.keySet()) {
                val queryKey = SqliteSchemaUtils.unquoteSqlIdentifier(key)
                if (queryKey.isNotEmpty() && !existingColumns.contains(queryKey)) {
                    val type = WorkoutSamplesColumnCache.sqlColumnTypeFor(
                        row.name2Type?.get(key) ?: row.name2Type?.get(queryKey)
                    )
                    val quotedColumn = SqliteSchemaUtils.quoteSqlIdentifier(queryKey)
                    samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN $quotedColumn $type null;")
                    existingColumns.add(queryKey)
                    samplesManager.recordColumnAdded(tableName, queryKey)
                }
            }
            samplesDb.insertOrThrow(tableName, null, row.samplingValues)
            true
        }.onFailure { err ->
            onSampleFailure?.onFailure(
                "Failed backfill insert after schema repair for table $tableName",
                err as? Exception
            )
        }.getOrDefault(false)
    }

    private fun safeLogWarn(message: String, t: Throwable) {
        try {
            Log.w(TAG, message, t)
        } catch (_: RuntimeException) {
            // Unmocked android.util.Log in plain JVM tests
        }
    }

    companion object {
        private const val TAG = "NonCausalAutoPauseStore"

        /**
         * Computes authoritative average speed (`distance / activeTimeSec`), explicitly returning
         * `0.0` whenever `activeTimeSec <= 0` or distance is non-finite/negative (`REQ-TRK-111.1`).
         */
        @JvmStatic
        fun computeAuthoritativeAvgSpeed(distanceTotalM: Double, activeTimeSec: Int): Double {
            if (activeTimeSec <= 0 || !distanceTotalM.isFinite() || distanceTotalM <= 0.0) {
                return 0.0
            }
            return distanceTotalM / activeTimeSec.toDouble()
        }
    }
}
