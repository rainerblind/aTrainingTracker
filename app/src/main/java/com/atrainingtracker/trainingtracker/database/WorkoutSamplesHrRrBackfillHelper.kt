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

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteStatement
import android.util.Log
import android.util.Pair
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineGattCoordinator
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.database.inTransaction
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper
import com.atrainingtracker.trainingtracker.database.hrv.HrvPostWorkoutRecomputer
import java.util.Locale
import java.util.TreeMap
import kotlin.math.abs

/**
 * Shared SQLite gap-only backfill engine for Polar offline HR/RR samples (`REQ-SET-141.1`, `REQ-SET-130.2`).
 * Populates strictly `NULL`/`<= 0` cells in main `HR`, main `RR_INTERVAL` (when positive RR values exist),
 * and existing per-device `"HR (<dev>)"`/`"RR_INTERVAL (<dev>)"` columns within `maxToleranceMs`.
 */
object WorkoutSamplesHrRrBackfillHelper {

    const val DEFAULT_INITIAL_HR_STARTUP_GRACE_SECONDS = 5L
    private const val TAG = "WorkoutSamplesBackfill"
    private const val MS_PER_SECOND = 1000L
    private const val MISSING_FLAG_COLUMN_OFFSET = 3
    private const val COL_TOTAL_COUNT = 0
    private const val COL_VALID_HR_COUNT = 1
    private const val COL_LEADING_MISSING = 2
    private const val COL_POST_FIRST_MISSING = 3
    private const val COL_FIRST_ROW_TIME = 4
    private const val COL_FIRST_VALID_TIME = 5

    /** Timestamped offline heart-rate sample with optional beat RR duration in milliseconds. */
    data class HrRrSample @JvmOverloads constructor(val timestampMs: Long, val hrBpm: Int, val rrMs: Int? = null)

    /** Exact SQLite cell-level patch counters returned by [patchMissingHrAndRrSamples] (`REQ-SET-141.1`). */
    data class BackfillPatchResult(val patchedRowCount: Int, val hrCellsPatched: Int, val rrCellsPatched: Int)

    private data class TargetColumn(val name: String, val quoted: String, val isRr: Boolean)
    private data class CandidateRow(val rowId: Long, val tsMs: Long, val missingFlags: BooleanArray)

    /** Quotes a raw SQLite column identifier with SQL double quotes and `""` escaping (`REQ-TRK-029.1`). */
    @JvmStatic
    fun quoteSqlIdentifier(rawColumnName: String): String = "\"${rawColumnName.replace("\"", "\"\"")}\""

    /** Formats the canonical unquoted per-device column name (`"<SENSOR_TYPE> (<deviceName>)"`). */
    @JvmStatic
    fun perDeviceColumnName(sensorType: SensorType, deviceName: String): String = "${sensorType.name} ($deviceName)"

    /** Checks whether HR has missing (`NULL`/`<= 0`) rows beyond bounded initial BLE grace (`REQ-SET-154.4`). */
    @JvmStatic
    @JvmOverloads
    fun hasMissingHeartRateSamples(
        db: SQLiteDatabase, table: String, maxStartupGraceSeconds: Long = DEFAULT_INITIAL_HR_STARTUP_GRACE_SECONDS
    ): Boolean {
        val cols = SqliteSchemaUtils.getTableColumnNames(db, table)
        val hrCol = findExactColumn(cols, SensorType.HR.name) ?: return true
        val hasTimeCol = findExactColumn(cols, WorkoutSamplesDbHelper.TIME) != null
        val sql = buildMissingHrCoverageQuery(table, quoteSqlIdentifier(hrCol), hasTimeCol)
        return try {
            db.rawQuery(sql, null).use { c ->
                if (!c.moveToFirst()) true else isHrCoverageMissing(c, hasTimeCol, maxStartupGraceSeconds)
            }
        } catch (e: SQLiteException) {
            Log.w(TAG, "Error checking missing HR samples in $table: ${e.message}"); true
        }
    }

    private fun buildMissingHrCoverageQuery(table: String, quotedHr: String, hasTimeCol: Boolean): String {
        val idCol = WorkoutSamplesDbHelper.C_ID
        val valid = "$quotedHr IS NOT NULL AND $quotedHr > 0"
        val missing = "t.$quotedHr IS NULL OR t.$quotedHr <= 0"
        val tCol = WorkoutSamplesDbHelper.TIME
        val timeCols = if (hasTimeCol) {
            ", MIN(CASE WHEN t.$idCol = s.f0 THEN t.$tCol END), MIN(CASE WHEN t.$idCol = s.fv THEN t.$tCol END)"
        } else ""
        return "WITH s AS (SELECT COUNT(*) AS tot, COUNT(CASE WHEN $valid THEN 1 END) AS ok, " +
            "MIN($idCol) AS f0, MIN(CASE WHEN $valid THEN $idCol END) AS fv FROM $table) " +
            "SELECT s.tot, s.ok, COUNT(CASE WHEN t.$idCol < s.fv THEN 1 END), " +
            "COUNT(CASE WHEN t.$idCol > s.fv AND ($missing) THEN 1 END)$timeCols " +
            "FROM s LEFT JOIN $table t ON 1=1"
    }

    private fun isHrCoverageMissing(c: Cursor, hasTimeCol: Boolean, maxStartupGraceSeconds: Long): Boolean {
        val total = if (c.isNull(COL_TOTAL_COUNT)) 0 else c.getInt(COL_TOTAL_COUNT)
        val valid = if (c.isNull(COL_VALID_HR_COUNT)) 0 else c.getInt(COL_VALID_HR_COUNT)
        val spanExceeded = hasTimeCol && isStartupSpanExceeded(c, maxStartupGraceSeconds)
        return when {
            total == 0 || valid == 0 -> true
            valid >= total -> false
            maxStartupGraceSeconds <= 0L -> true
            else -> c.getInt(COL_POST_FIRST_MISSING) > 0 ||
                c.getInt(COL_LEADING_MISSING) > maxStartupGraceSeconds || spanExceeded
        }
    }

    private fun isStartupSpanExceeded(c: Cursor, maxStartupGraceSeconds: Long): Boolean {
        val firstRowStr = if (c.isNull(COL_FIRST_ROW_TIME)) null else c.getString(COL_FIRST_ROW_TIME)
        val firstValidStr = if (c.isNull(COL_FIRST_VALID_TIME)) null else c.getString(COL_FIRST_VALID_TIME)
        val firstRowMs = HrvPostWorkoutRecomputer.parseTimestampMs(firstRowStr) ?: 0L
        val firstValidMs = HrvPostWorkoutRecomputer.parseTimestampMs(firstValidStr) ?: 0L
        val ordered = firstRowMs > 0L && firstValidMs >= firstRowMs
        return ordered && (firstValidMs - firstRowMs) > maxStartupGraceSeconds * MS_PER_SECOND
    }

    /**
     * Checks strictly **existing** `RR_INTERVAL` and matching Polar H10 per-device `HR`/`RR_INTERVAL`
     * columns for missing (`NULL` or `<= 0`) cells (`REQ-SET-141.2`). Returns `false` when none exist.
     */
    @JvmStatic
    fun hasMissingPerDeviceOrRrSamples(db: SQLiteDatabase, table: String, deviceName: String?): Boolean {
        val existingCols = SqliteSchemaUtils.getTableColumnNames(db, table)
        val columnsToCheck = mutableListOf<String>()
        if (existingCols.isNotEmpty()) {
            findExactColumn(existingCols, SensorType.RR_INTERVAL.name)?.let { columnsToCheck.add(it) }
            val (perDevHr, perDevRr) = resolvePerDeviceTargetColumns(
                existingCols, deviceName, includeRr = true, allowH10NameFallback = true
            )
            perDevHr?.let { columnsToCheck.add(it) }
            perDevRr?.let { columnsToCheck.add(it) }
        }
        if (columnsToCheck.isEmpty()) return false
        val allValidExpr = columnsToCheck.joinToString(" AND ") { col ->
            val q = quoteSqlIdentifier(col)
            "$q IS NOT NULL AND $q > 0"
        }
        val sql = "SELECT COUNT(*), COUNT(CASE WHEN $allValidExpr THEN 1 END) FROM $table"
        return try {
            db.rawQuery(sql, null).use { c ->
                c.moveToFirst() && c.getInt(0).let { total -> total > 0 && c.getInt(1) < total }
            }
        } catch (e: SQLiteException) {
            Log.w(TAG, "Error checking missing per-device/RR samples in $table: ${e.message}")
            false
        }
    }

    /** Backwards-compatible HR-only backfill delegate for `patchMissingHeartRateSamples()`. */
    @JvmStatic
    @JvmOverloads
    @Suppress("LongParameterList")
    fun patchMissingHrSamples(
        db: SQLiteDatabase,
        table: String,
        startTimeMs: Long,
        hrSamples: List<Pair<Long, Int>?>,
        maxToleranceMs: Long,
        ensureColumn: (SQLiteDatabase, String, String, String, String?) -> Boolean = ::defaultEnsureColumn
    ): Int {
        if (hrSamples.isEmpty()) return 0
        val mapped = ArrayList<HrRrSample>(hrSamples.size)
        for (sample in hrSamples) {
            val ts = sample?.first
            val bpm = sample?.second
            if (ts != null && bpm != null && bpm > 0) mapped.add(HrRrSample(ts, bpm, null))
        }
        return patchMissingHrAndRrSamples(
            db, table, startTimeMs, mapped, null, maxToleranceMs, ensureColumn
        ).patchedRowCount
    }

    /**
     * Atomically backfills missing (`NULL`/`<= 0`) main `HR`, main `RR_INTERVAL` (when positive RR
     * values exist), and existing per-device H10 `HR`/`RR_INTERVAL` cells in one transaction (`REQ-SET-141.1`).
     */
    @JvmStatic
    @JvmOverloads
    @Suppress("LongParameterList")
    fun patchMissingHrAndRrSamples(
        db: SQLiteDatabase,
        table: String,
        startTimeMs: Long,
        samples: List<HrRrSample>,
        deviceName: String?,
        maxToleranceMs: Long,
        ensureColumn: (SQLiteDatabase, String, String, String, String?) -> Boolean = ::defaultEnsureColumn
    ): BackfillPatchResult {
        val sampleMap = buildValidSampleMap(samples)
        if (sampleMap.isEmpty()) return BackfillPatchResult(0, 0, 0)
        val hasRrData = sampleMap.values.any { it.rrMs != null && it.rrMs > 0 }
        ensureColumn(db, table, SensorType.HR.name, "int", null)
        if (hasRrData) ensureColumn(db, table, SensorType.RR_INTERVAL.name, "int", null)
        val targetCols = buildTargetColumns(SqliteSchemaUtils.getTableColumnNames(db, table), deviceName, hasRrData)
        return if (targetCols.isEmpty()) {
            BackfillPatchResult(0, 0, 0)
        } else {
            db.inTransaction { txDb ->
                val missingRows = queryCandidateRows(txDb, table, targetCols)
                if (missingRows.isNotEmpty()) {
                    executeGapUpdates(txDb, table, startTimeMs, targetCols, missingRows, sampleMap, maxToleranceMs)
                } else {
                    executeEmptyTableInsertIfNeeded(txDb, table, targetCols, sampleMap)
                }
            }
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

    private fun buildValidSampleMap(samples: List<HrRrSample>): TreeMap<Long, HrRrSample> {
        val sampleMap = TreeMap<Long, HrRrSample>()
        for (s in samples) {
            if (s.hrBpm > 0) sampleMap[s.timestampMs] = HrRrSample(s.timestampMs, s.hrBpm, s.rrMs?.takeIf { it > 0 })
        }
        return sampleMap
    }

    private fun buildTargetColumns(
        existingCols: Set<String>, deviceName: String?, hasRrData: Boolean
    ): List<TargetColumn> {
        val result = mutableListOf<TargetColumn>()
        findExactColumn(existingCols, SensorType.HR.name)?.let {
            result.add(TargetColumn(it, quoteSqlIdentifier(it), false))
        }
        if (hasRrData) {
            findExactColumn(existingCols, SensorType.RR_INTERVAL.name)?.let {
                result.add(TargetColumn(it, quoteSqlIdentifier(it), true))
            }
        }
        val (perDevHr, perDevRr) = resolvePerDeviceTargetColumns(
            existingCols, deviceName, includeRr = hasRrData, allowH10NameFallback = hasRrData
        )
        perDevHr?.let { result.add(TargetColumn(it, quoteSqlIdentifier(it), false)) }
        if (hasRrData) perDevRr?.let { result.add(TargetColumn(it, quoteSqlIdentifier(it), true)) }
        return result
    }

    private fun queryCandidateRows(
        db: SQLiteDatabase, table: String, targetCols: List<TargetColumn>
    ): List<CandidateRow> {
        val flagExprs = targetCols.joinToString(", ") {
            "CASE WHEN ${it.quoted} IS NULL OR ${it.quoted} <= 0 THEN 1 ELSE 0 END"
        }
        val whereExpr = targetCols.joinToString(" OR ") { "(${it.quoted} IS NULL OR ${it.quoted} <= 0)" }
        val sql = "SELECT ${WorkoutSamplesDbHelper.C_ID}, ${WorkoutSamplesDbHelper.TIME}, " +
            "CAST(strftime('%s', ${WorkoutSamplesDbHelper.TIME}) AS INTEGER), $flagExprs FROM $table WHERE $whereExpr"
        val rows = ArrayList<CandidateRow>()
        db.rawQuery(sql, null).use { c ->
            while (c.moveToNext()) {
                val timeSec = c.getLong(2)
                val tsMs = if (timeSec > 0L) timeSec * MS_PER_SECOND
                else (HrvPostWorkoutRecomputer.parseTimestampMs(c.getString(1)) ?: 0L)
                val flags = BooleanArray(targetCols.size) { idx -> c.getInt(idx + MISSING_FLAG_COLUMN_OFFSET) == 1 }
                rows.add(CandidateRow(c.getLong(0), tsMs, flags))
            }
        }
        return rows
    }

    @Suppress("LongParameterList", "CyclomaticComplexMethod", "NestedBlockDepth")
    private fun executeGapUpdates(
        db: SQLiteDatabase, table: String, startTimeMs: Long, targetCols: List<TargetColumn>,
        missingRows: List<CandidateRow>, sampleMap: TreeMap<Long, HrRrSample>, maxToleranceMs: Long
    ): BackfillPatchResult {
        val setClause = targetCols.joinToString(", ") { col ->
            "${col.quoted} = CASE WHEN ${col.quoted} IS NULL OR ${col.quoted} <= 0 " +
                "THEN COALESCE(?, ${col.quoted}) ELSE ${col.quoted} END"
        }
        val updateSql = "UPDATE $table SET $setClause WHERE ${WorkoutSamplesDbHelper.C_ID} = ?"
        var patchedRowCount = 0
        var hrCellsPatched = 0
        var rrCellsPatched = 0
        db.compileStatement(updateSql).use { stmt ->
            for (row in missingRows) {
                val tsMs = if (row.tsMs > 0L) row.tsMs else startTimeMs
                val matched = findNearestSampleWithinTolerance(sampleMap, tsMs, maxToleranceMs) ?: continue
                var rowHrPatched = 0
                var rowRrPatched = 0
                for (idx in targetCols.indices) {
                    if (row.missingFlags[idx]) {
                        val col = targetCols[idx]
                        if (!col.isRr && matched.hrBpm > 0) rowHrPatched++
                        else if (col.isRr && matched.rrMs != null && matched.rrMs > 0) rowRrPatched++
                    }
                }
                if (rowHrPatched > 0 || rowRrPatched > 0) {
                    for (idx in targetCols.indices) {
                        val value = sampleValueForColumn(targetCols[idx], matched)
                        if (value != null) stmt.bindLong(idx + 1, value.toLong()) else stmt.bindNull(idx + 1)
                    }
                    stmt.bindLong(targetCols.size + 1, row.rowId)
                    stmt.executeUpdateDelete()
                    patchedRowCount++
                    hrCellsPatched += rowHrPatched
                    rrCellsPatched += rowRrPatched
                }
            }
        }
        return BackfillPatchResult(patchedRowCount, hrCellsPatched, rrCellsPatched)
    }

    private fun executeEmptyTableInsertIfNeeded(
        db: SQLiteDatabase, table: String, targetCols: List<TargetColumn>, sampleMap: TreeMap<Long, HrRrSample>
    ): BackfillPatchResult {
        val totalRows = db.rawQuery("SELECT COUNT(*) FROM $table", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
        if (totalRows > 0) return BackfillPatchResult(0, 0, 0)
        val colList = targetCols.joinToString(", ") { it.quoted }
        val placeholders = targetCols.joinToString(", ") { "?" }
        val insertSql = "INSERT INTO $table (${WorkoutSamplesDbHelper.TIME}, $colList) " +
            "VALUES (datetime(?, 'unixepoch'), $placeholders)"
        var patchedRowCount = 0
        var hrCellsPatched = 0
        var rrCellsPatched = 0
        db.compileStatement(insertSql).use { insertStmt ->
            for ((tsMs, sample) in sampleMap) {
                val (rowHr, rowRr) = bindEmptyInsertRow(insertStmt, tsMs, targetCols, sample)
                insertStmt.executeInsert()
                patchedRowCount++
                hrCellsPatched += rowHr
                rrCellsPatched += rowRr
            }
        }
        return BackfillPatchResult(patchedRowCount, hrCellsPatched, rrCellsPatched)
    }

    private fun bindEmptyInsertRow(
        insertStmt: SQLiteStatement, tsMs: Long, targetCols: List<TargetColumn>, sample: HrRrSample
    ): kotlin.Pair<Int, Int> {
        insertStmt.bindLong(1, tsMs / MS_PER_SECOND)
        var rowHr = 0
        var rowRr = 0
        for (idx in targetCols.indices) {
            val col = targetCols[idx]
            val value = sampleValueForColumn(col, sample)
            if (value != null) {
                insertStmt.bindLong(idx + 2, value.toLong())
                if (col.isRr) rowRr++ else rowHr++
            } else {
                insertStmt.bindNull(idx + 2)
            }
        }
        return rowHr to rowRr
    }

    private fun sampleValueForColumn(col: TargetColumn, sample: HrRrSample): Int? =
        if (!col.isRr) sample.hrBpm.takeIf { it > 0 } else sample.rrMs?.takeIf { it > 0 }

    private fun findNearestSampleWithinTolerance(
        sampleMap: TreeMap<Long, HrRrSample>, tsMs: Long, maxToleranceMs: Long
    ): HrRrSample? {
        val floor = sampleMap.floorEntry(tsMs)
        val ceiling = sampleMap.ceilingEntry(tsMs)
        val floorDelta = if (floor != null) abs(tsMs - floor.key) else Long.MAX_VALUE
        val ceilingDelta = if (ceiling != null) abs(tsMs - ceiling.key) else Long.MAX_VALUE
        if (minOf(floorDelta, ceilingDelta) > maxToleranceMs) return null
        return if (floorDelta <= ceilingDelta && floor != null) floor.value else ceiling?.value
    }

    private fun resolvePerDeviceTargetColumns(
        existingCols: Set<String>, deviceName: String?, includeRr: Boolean, allowH10NameFallback: Boolean
    ): kotlin.Pair<String?, String?> {
        if (!deviceName.isNullOrBlank()) {
            val exactHr = findExactColumn(existingCols, perDeviceColumnName(SensorType.HR, deviceName))
            val exactRr = if (includeRr) {
                findExactColumn(existingCols, perDeviceColumnName(SensorType.RR_INTERVAL, deviceName))
            } else null
            if (exactHr != null || exactRr != null) return exactHr to exactRr
        }
        return if (allowH10NameFallback) resolveUniqueH10Fallback(existingCols, includeRr) else (null to null)
    }

    private fun resolveUniqueH10Fallback(
        existingCols: Set<String>, includeRr: Boolean
    ): kotlin.Pair<String?, String?> {
        val h10DeviceNames = LinkedHashMap<String, String>()
        val hrPrefix = "${SensorType.HR.name} ("
        val rrPrefix = "${SensorType.RR_INTERVAL.name} ("
        for (col in existingCols) {
            if (!col.endsWith(")")) continue
            val devName = when {
                col.startsWith(hrPrefix, ignoreCase = true) -> col.substring(hrPrefix.length, col.length - 1)
                includeRr && col.startsWith(rrPrefix, ignoreCase = true) ->
                    col.substring(rrPrefix.length, col.length - 1)
                else -> null
            }
            if (!devName.isNullOrBlank() && PolarOfflineGattCoordinator.isPolarH10Name(devName)) {
                h10DeviceNames.putIfAbsent(devName.lowercase(Locale.ROOT), devName)
            }
        }
        if (h10DeviceNames.size != 1) return null to null
        val uniqueDev = h10DeviceNames.values.first()
        val fallbackHr = findExactColumn(existingCols, perDeviceColumnName(SensorType.HR, uniqueDev))
        val fallbackRr = if (includeRr) {
            findExactColumn(existingCols, perDeviceColumnName(SensorType.RR_INTERVAL, uniqueDev))
        } else null
        return fallbackHr to fallbackRr
    }

    private fun findExactColumn(existingCols: Set<String>, target: String): String? =
        existingCols.firstOrNull { it.equals(target, ignoreCase = true) }
}
