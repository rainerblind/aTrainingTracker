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

import android.content.ContentValues
import android.database.Cursor
import android.database.SQLException
import android.database.sqlite.SQLiteDatabase
import android.provider.BaseColumns
import android.util.Log
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.banalservice.sensor.SensorValueType
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper
import com.atrainingtracker.trainingtracker.tracker.model.ExtremaUpdate
import com.atrainingtracker.trainingtracker.tracker.model.StreamIncrement
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation

/** Pure database callback reporting live sample write or schema self-healing failures. */
fun interface SampleWriteFailureCallback {
    fun onFailure(message: String, exception: Exception?)
}

/** Commit status returned by [WorkoutSamplesRepositoryDao.recordLiveSampleTransaction]. */
data class LiveSampleCommitResult(
    val sampleInserted: Boolean,
    val summariesCommitted: Boolean
)

/** Raw exported sample row extracted from a `WorkoutSamples.db` cursor (`REQ-DAT-057.3`). */
data class WorkoutSampleRawRow(
    val time: String?,
    val lapNr: Int,
    val latitude: Double?,
    val longitude: Double?,
    val altitude: Double?,
    val distanceM: Double?,
    val speedMps: Double?,
    val hr: Int?,
    val cadence: Double?,
    val power: Double?,
    val temperature: Double?,
    val radarThreatCount: Int?,
    val radarClosestDistanceM: Double?,
    val radarApproachSpeedMps: Double?,
    val radarVehicleCount: Int?,
    val radarPassingDistanceM: Double?,
    val radarLargeVehicleCount: Int?,
    val pedalPowerBalance: Double?,
    val torqueEffectivenessL: Double?,
    val torqueEffectivenessR: Double?,
    val pedalSmoothnessL: Double?,
    val pedalSmoothnessR: Double?,
    val pedalSmoothnessCombined: Double?,
    val verticalOscillationCm: Double?,
    val groundContactTimeMs: Double?,
    val groundContactBalancePct: Double?,
    val stepLengthM: Double?,
    val verticalRatioPct: Double?,
    val timeTotalS: Int? = null,
    val torque: Double? = null
)

/** Column field type abstraction for raw sample table streaming without exposing `Cursor` (`§2.5`). */
enum class RawSampleValueType {
    NULL,
    INTEGER,
    DOUBLE,
    STRING
}

/** Cursor-free read-only row view for dynamic-column raw sample exports without leaking `Cursor` (`§2.5`). */
interface RawSampleRowView {
    fun isNull(columnIndex: Int): Boolean
    fun getType(columnIndex: Int): RawSampleValueType
    fun getDouble(columnIndex: Int): Double
    fun getInt(columnIndex: Int): Int
    fun getLong(columnIndex: Int): Long
    fun getString(columnIndex: Int): String?
}

/** Lazy forward iterator over [RawSampleRowView] entries backed by an open database cursor. */
fun interface RawSampleRowIterator {
    /** Invokes [consumer] for each row while it returns `true`; aborts early when `false` is returned. */
    fun forEach(consumer: (RawSampleRowView) -> Boolean)
}

/** Functional callback invoked once with ordered table column names and a lazy row iterator. */
fun interface RawSampleTableConsumer {
    fun accept(columnNames: List<String>, rows: RawSampleRowIterator)
}

/** Decoded shared telemetry row extracted symmetrically from a sample cursor (`REQ-DAT-057.3`). */
data class WorkoutPathTelemetryRowDto(
    val distance: Double,
    val altitude: Double?,
    val hr: Int?,
    val power: Int?,
    val cadence: Int?,
    val speedMps: Double?,
    val slope: Double?,
    val wPrimeBalKj: Double?,
    val hrvDfaA1: Double?,
    val hrvRmssd: Double?,
    val hrvArtifactRate: Double?,
    val verticalOscillationCm: Double?,
    val groundContactTimeMs: Double?,
    val stepLengthM: Double?,
    val verticalRatioPct: Double?,
    val groundContactBalancePct: Double?,
    val temperatureC: Double?,
    val pedalPowerBalancePct: Double?
) {
    /** Returns `true` when at least one non-coordinate telemetry channel is present on this row. */
    fun hasAnyTelemetrySample(): Boolean = hasCoreTelemetrySample() || hasExtendedTelemetrySample()

    private fun hasCoreTelemetrySample(): Boolean =
        hr != null || power != null || cadence != null || speedMps != null ||
            slope != null || altitude != null || hrvDfaA1 != null || hrvRmssd != null

    private fun hasExtendedTelemetrySample(): Boolean =
        verticalOscillationCm != null || groundContactTimeMs != null || stepLengthM != null ||
            verticalRatioPct != null || groundContactBalancePct != null ||
            temperatureC != null || pedalPowerBalancePct != null
}

/** Raw sample row for Power/Speed/HR physiology recomputation (`REQ-DAT-057.3`). */
data class PowerSpeedHrSampleRowDto(
    val timeStr: String?,
    val power: Double?,
    val speed: Double?,
    val hr: Double?,
    val lat: Double?,
    val lon: Double?
)

/** Raw sample row for lazy cardio-power dynamics computation (`REQ-DAT-057.3`). */
data class CardioPowerSampleRowDto(
    val timeActiveS: Long?,
    val timeTotalS: Long?,
    val timeStr: String?,
    val power: Double?,
    val hr: Double?
)

/** Raw sample row for workout cropping and lap splitting/moving (`REQ-DAT-057.3`). */
data class CropSampleRowDto(
    val rowId: Long,
    val index: Int,
    val timeStr: String?,
    val timeTotalS: Long,
    val timeActiveS: Long,
    val distanceTotalM: Double,
    val lat: Double?,
    val lon: Double?,
    val altitude: Double?,
    val lapNr: Long
)

/** Raw retained sample row passed into `WorkoutCropExtremaRecomputer` without leaking `Cursor`. */
data class RetainedCropSampleRowDto(
    val timeStr: String?,
    val lat: Double?,
    val lon: Double?,
    val speed: Double?,
    val hr: Double?,
    val power: Double?,
    val hasPowerColumn: Boolean,
    val calories: Long?,
    val dynamicSensorValues: List<Pair<SensorType, Double?>>
)

/**
 * Strictly `database/`-scoped DAO encapsulating all raw `SQLiteDatabase` and `Cursor` operations
 * against `WorkoutSamples.db` on behalf of `repositories/` (`REQ-DAT-057.3`, `REQ-DAT-055.1`).
 *
 * Maintains zero upward imports to `ui.*`, `repositories.*`, `exporter.*`, or `cloud.*`.
 */
class WorkoutSamplesRepositoryDao(
    private val samplesManagerProvider: () -> WorkoutSamplesDatabaseManager
) {
    private val samplesManager: WorkoutSamplesDatabaseManager
        get() = samplesManagerProvider()

    /** Returns the existing column names for the sample table backing [baseFileName]. */
    fun getTableColumnNames(baseFileName: String): Set<String> {
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        return SqliteSchemaUtils.getTableColumnNames(samplesManager.database, tableName)
    }

    /** Executes the nested samples + summaries live-tick transaction with missing-column self-healing. */
    @Suppress("LongParameterList", "TooGenericExceptionCaught")
    fun recordLiveSampleTransaction(
        summariesDao: WorkoutSummariesRepositoryDao,
        summariesManager: WorkoutSummariesDatabaseManager,
        baseFileName: String,
        workoutId: Long,
        samplingValues: ContentValues,
        summaryValues: ContentValues,
        extremaUpdates: List<ExtremaUpdate>,
        streamIncrement: StreamIncrement?,
        name2Type: Map<String, SensorValueType>?,
        onFailure: SampleWriteFailureCallback?
    ): LiveSampleCommitResult {
        val samplesDb: SQLiteDatabase? = samplesManager.database
        val summariesDb: SQLiteDatabase? = summariesManager.database
        if (samplesDb == null || summariesDb == null) {
            return LiveSampleCommitResult(sampleInserted = false, summariesCommitted = false)
        }
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        var sampleInserted = false
        var samplesCommitted = false
        var summariesCommitted = false
        samplesDb.beginTransaction()
        try {
            sampleInserted = writeSampleAndSummaryNested(
                samplesDb = samplesDb,
                summariesDb = summariesDb,
                summariesDao = summariesDao,
                tableName = tableName,
                baseFileName = baseFileName,
                workoutId = workoutId,
                samplingValues = samplingValues,
                summaryValues = summaryValues,
                extremaUpdates = extremaUpdates,
                streamIncrement = streamIncrement,
                name2Type = name2Type,
                onFailure = onFailure
            )
            if (sampleInserted) {
                samplesDb.setTransactionSuccessful()
                samplesCommitted = true
            }
            summariesCommitted = true
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            onFailure?.onFailure("Error during async DB write for table $tableName", e)
        } finally {
            samplesDb.endTransaction()
            if (!samplesCommitted) {
                samplesManager.invalidateTableColumnsCache(tableName)
            }
        }
        return LiveSampleCommitResult(sampleInserted = sampleInserted, summariesCommitted = summariesCommitted)
    }

    @Suppress("LongParameterList")
    private fun writeSampleAndSummaryNested(
        samplesDb: SQLiteDatabase,
        summariesDb: SQLiteDatabase,
        summariesDao: WorkoutSummariesRepositoryDao,
        tableName: String,
        baseFileName: String,
        workoutId: Long,
        samplingValues: ContentValues,
        summaryValues: ContentValues,
        extremaUpdates: List<ExtremaUpdate>,
        streamIncrement: StreamIncrement?,
        name2Type: Map<String, SensorValueType>?,
        onFailure: SampleWriteFailureCallback?
    ): Boolean {
        summariesDb.beginTransaction()
        try {
            val inserted = try {
                samplesManager.ensureColumnsForInsert(samplesDb, tableName, samplingValues, name2Type)
                samplesDb.insertOrThrow(tableName, null, samplingValues)
                true
            } catch (e: SQLException) {
                samplesManager.invalidateTableColumnsCache(tableName)
                handleMissingColumnsOnDb(samplesDb, tableName, samplingValues, name2Type, e, baseFileName, onFailure)
            }
            summariesDao.applyLiveExtremaAndSummaryUpdate(
                summariesDb = summariesDb,
                workoutId = workoutId,
                summaryValues = summaryValues,
                extremaUpdates = extremaUpdates,
                streamIncrement = streamIncrement
            )
            summariesDb.setTransactionSuccessful()
            return inserted
        } finally {
            summariesDb.endTransaction()
        }
    }

    /** Self-heals missing sample table or columns on the active samples DB and retries insert. */
    fun handleMissingColumns(
        tableName: String,
        values: ContentValues,
        name2Type: Map<String, SensorValueType>?,
        insertException: SQLException?,
        baseFileName: String,
        onFailure: SampleWriteFailureCallback? = null
    ): Boolean {
        val db: SQLiteDatabase? = samplesManager.database
        if (db == null) return false
        return handleMissingColumnsOnDb(db, tableName, values, name2Type, insertException, baseFileName, onFailure)
    }

    @Suppress("LongParameterList", "TooGenericExceptionCaught")
    private fun handleMissingColumnsOnDb(
        samplesDb: SQLiteDatabase,
        tableName: String,
        values: ContentValues,
        name2Type: Map<String, SensorValueType>?,
        insertException: SQLException?,
        baseFileName: String,
        onFailure: SampleWriteFailureCallback?
    ): Boolean {
        val currentTable = resolveTableForSelfHealing(tableName, insertException, baseFileName, onFailure)
            ?: return false
        val existingColumns = loadExistingColumnsWithFallback(samplesDb, currentTable)
        return try {
            alterMissingColumnsAndInsert(samplesDb, currentTable, values, name2Type, existingColumns)
            true
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            onFailure?.onFailure("Failed to fix schema or insert after schema fix for table $currentTable", e)
            false
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun resolveTableForSelfHealing(
        tableName: String,
        insertException: SQLException?,
        baseFileName: String,
        onFailure: SampleWriteFailureCallback?
    ): String? {
        val errMsg = insertException?.message
        return when {
            errMsg == null -> tableName
            errMsg.contains("no such table") ->
                recreateMissingSampleTable(tableName, insertException, baseFileName, onFailure)
            errMsg.contains("no such column") || errMsg.contains("has no column named") -> tableName
            else -> {
                onFailure?.onFailure(
                    "Unrecoverable SQLite error inserting sample into table $tableName",
                    insertException
                )
                null
            }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun recreateMissingSampleTable(
        tableName: String,
        insertException: SQLException?,
        baseFileName: String,
        onFailure: SampleWriteFailureCallback?
    ): String? {
        val validTable = try {
            WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            null
        }
        return if (validTable != null) {
            try {
                samplesManager.createNewTable(baseFileName, SensorType.values().toList())
                validTable
            } catch (createEx: Exception) {
                createEx.rethrowIfCancellation()
                onFailure?.onFailure("Failed to self-heal missing sample table $validTable", createEx)
                null
            }
        } else {
            onFailure?.onFailure(
                "Unrecoverable SQLite error: sample table $tableName does not exist " +
                    "and baseFileName ($baseFileName) is invalid",
                insertException
            )
            null
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun loadExistingColumnsWithFallback(samplesDb: SQLiteDatabase, tableName: String): MutableSet<String> {
        val existingColumns = SqliteSchemaUtils.getTableColumnNames(samplesDb, tableName).toMutableSet()
        if (existingColumns.isNotEmpty()) return existingColumns
        try {
            val cursor: Cursor? = samplesDb.query(tableName, null, null, null, null, null, null, "1")
            cursor?.use { c ->
                c.columnNames?.let { existingColumns.addAll(it) }
            }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.w(TAG, "Fallback column discovery failed for $tableName", e)
        }
        return existingColumns
    }

    private fun alterMissingColumnsAndInsert(
        samplesDb: SQLiteDatabase,
        tableName: String,
        values: ContentValues,
        name2Type: Map<String, SensorValueType>?,
        existingColumns: MutableSet<String>
    ) {
        for (key in values.keySet()) {
            val queryKey = SqliteSchemaUtils.unquoteSqlIdentifier(key)
            if (queryKey.isNotEmpty() && queryKey !in existingColumns) {
                val sqlType = WorkoutSamplesColumnCache.sqlColumnTypeFor(
                    name2Type?.get(key) ?: name2Type?.get(queryKey)
                )
                val quotedColumn = SqliteSchemaUtils.quoteSqlIdentifier(queryKey)
                samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN $quotedColumn $sqlType null;")
                existingColumns.add(queryKey)
                samplesManager.recordColumnAdded(tableName, queryKey)
            }
        }
        samplesDb.insertOrThrow(tableName, null, values)
    }

    /** Creates the samples table for [baseFileName] and inserts [bufferedSamples] atomically. */
    fun insertWorkoutSamplesBatch(
        baseFileName: String,
        sensorTypes: List<SensorType>,
        bufferedSamples: List<ContentValues>
    ) {
        samplesManager.createNewTable(baseFileName, sensorTypes)
        val targetDb = samplesManager.database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        targetDb.beginTransaction()
        try {
            bufferedSamples.forEach { sampleValues ->
                val rowId = targetDb.insert(tableName, null, sampleValues)
                require(rowId >= 0) { "Failed to insert sample into $tableName" }
            }
            targetDb.setTransactionSuccessful()
        } finally {
            targetDb.endTransaction()
        }
    }

    /** Streams every sample row of [fileBaseName] into [consumer] using a single forward-only cursor. */
    fun streamSampleRows(fileBaseName: String, consumer: (WorkoutSampleRawRow) -> Unit) {
        streamSampleRowsWhile(fileBaseName) { row ->
            consumer(row)
            true
        }
    }

    /**
     * Streams sample rows of [fileBaseName] while [consumer] returns `true`, breaking out of the
     * cursor scan immediately when `false` is returned.
     */
    @Suppress("TooGenericExceptionCaught")
    fun streamSampleRowsWhile(fileBaseName: String, consumer: (WorkoutSampleRawRow) -> Boolean) {
        val tableName = WorkoutSamplesDatabaseManager.getTableName(fileBaseName)
        try {
            val cursor: Cursor? = samplesManager.database.query(tableName, null, null, null, null, null, null)
            cursor?.use { c ->
                val cols = SampleExportColumnIndices.from(c)
                while (c.moveToNext() && consumer(cols.readRow(c))) {
                    // Continue streaming while consumer returns true.
                }
            }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.w(TAG, "streamSampleRowsWhile failed for $fileBaseName", e)
            throw e
        }
    }

    /**
     * Streams arbitrary dynamic sample columns of [fileBaseName] behind a cursor-free [RawSampleRowView]
     * (`CSVFileWriter`, `SensorDiagnosticBundlePackager`) (`§2.5`, `REQ-ARC-013.2`).
     */
    @Suppress("TooGenericExceptionCaught")
    fun streamRawSampleTable(fileBaseName: String, consumer: RawSampleTableConsumer) {
        val tableName = WorkoutSamplesDatabaseManager.getTableName(fileBaseName)
        try {
            val cursor: Cursor? = samplesManager.database.query(tableName, null, null, null, null, null, null)
            cursor?.use { c ->
                val columns = c.columnNames?.toList() ?: emptyList()
                val rowView = CursorRawSampleRowView(c)
                consumer.accept(columns) { rowConsumer ->
                    while (c.moveToNext()) {
                        if (!rowConsumer(rowView)) break
                    }
                }
            }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.w(TAG, "streamRawSampleTable failed for $fileBaseName", e)
            throw e
        }
    }

    /** Checks whether at least one sample row has a finite non-NULL value in [radarColumns]. */
    fun hasNonNullRadarSample(fileBaseName: String, radarColumns: List<String>): Boolean {
        val tableName = WorkoutSamplesDatabaseManager.getTableName(fileBaseName)
        val (presentCols, row1HasValue) = samplesManager.database
            .query(tableName, null, null, null, null, null, null, "1")
            .use { cursor ->
                if (!cursor.moveToFirst()) {
                    emptyList<String>() to false
                } else {
                    val cols = radarColumns.filter { cursor.getColumnIndex(it) >= 0 }
                    cols to cursorHasFiniteColumnValue(cursor, cols)
                }
            }
        return when {
            presentCols.isEmpty() -> false
            row1HasValue -> true
            else -> {
                val selection = presentCols.joinToString(" OR ") { "$it IS NOT NULL" }
                samplesManager.database
                    .query(tableName, presentCols.toTypedArray(), selection, null, null, null, null, "1")
                    .use { cursor ->
                        cursor.moveToFirst() && cursorHasFiniteColumnValue(cursor, presentCols)
                    }
            }
        }
    }

    /** Reads ordered Power/Speed/HR/GPS rows for post-workout physiology recomputation. */
    @Suppress("TooGenericExceptionCaught")
    fun readPowerSpeedHrRows(baseFileName: String): List<PowerSpeedHrSampleRowDto> {
        if (!samplesManager.existsTable(baseFileName)) return emptyList()
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        val rows = mutableListOf<PowerSpeedHrSampleRowDto>()
        try {
            val cursor: Cursor? = samplesManager.database.query(
                tableName,
                null,
                null,
                null,
                null,
                null,
                "${WorkoutSamplesDbHelper.C_ID} ASC"
            )
            cursor?.use { c ->
                readPowerSpeedHrCursor(c, rows)
            }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.w(TAG, "readPowerSpeedHrRows failed for $baseFileName", e)
        }
        return rows
    }

    private fun readPowerSpeedHrCursor(cursor: Cursor, destination: MutableList<PowerSpeedHrSampleRowDto>) {
        val timeIdx = cursor.getColumnIndex(WorkoutSamplesDbHelper.TIME)
        val powerIdx = cursor.getColumnIndex(SensorType.POWER.name)
        val speedIdx = cursor.getColumnIndex(SensorType.SPEED_mps.name)
        val hrIdx = cursor.getColumnIndex(SensorType.HR.name)
        val latIdx = cursor.getColumnIndex(SensorType.LATITUDE.name)
        val lngIdx = cursor.getColumnIndex(SensorType.LONGITUDE.name)
        while (cursor.moveToNext()) {
            destination.add(
                PowerSpeedHrSampleRowDto(
                    timeStr = cursor.optString(timeIdx),
                    power = cursor.optDouble(powerIdx),
                    speed = cursor.optDouble(speedIdx),
                    hr = cursor.optDouble(hrIdx),
                    lat = cursor.optDouble(latIdx),
                    lon = cursor.optDouble(lngIdx)
                )
            )
        }
    }

    /** Streams projected GPS-track telemetry rows for [latCol]/[lonCol] in forward cursor order. */
    fun readTrackTelemetryRows(
        baseFileName: String,
        latCol: String,
        lonCol: String,
        existingColumns: Set<String>,
        onRow: (
            timeActiveS: Long?,
            timeTotalS: Long?,
            timeStr: String?,
            lat: Double?,
            lon: Double?,
            row: WorkoutPathTelemetryRowDto
        ) -> Unit
    ) {
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        val candidateCols = listOf(latCol, lonCol) + commonTelemetryColumns()
        val projection = candidateCols.filter { it in existingColumns }
            .map { SqliteSchemaUtils.quoteSqlIdentifier(it) }
            .toTypedArray()
        samplesManager.database.query(tableName, projection, null, null, null, null, null).use { cursor ->
            val latIdx = cursor.getColumnIndex(latCol)
            val lonIdx = cursor.getColumnIndex(lonCol)
            val cols = PathTelemetryColumnIndices.from(cursor)
            while (cursor.moveToNext()) {
                val lat = cursor.optDouble(latIdx)
                val lon = cursor.optDouble(lonIdx)
                onRow(
                    cursor.optLong(cols.timeActiveIdx),
                    cursor.optLong(cols.timeTotalIdx),
                    cursor.optString(cols.timeIdx),
                    lat,
                    lon,
                    cols.readRow(cursor)
                )
            }
        }
    }

    /** Streams trackless telemetry rows plus dynamically requested overlay column values. */
    fun readTracklessTelemetryRows(
        baseFileName: String,
        resolveOverlayColumns: (Set<String>) -> List<String>,
        onRow: (
            timeActiveS: Long?,
            timeTotalS: Long?,
            timeStr: String?,
            row: WorkoutPathTelemetryRowDto,
            overlayValues: List<Double?>
        ) -> Unit
    ) {
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        samplesManager.database.query(tableName, null, null, null, null, null, null).use { cursor ->
            val colMap = buildColumnIndexMap(cursor)
            val overlayCols = resolveOverlayColumns(colMap.keys)
            val overlayIndices = overlayCols.map { colMap[it] ?: -1 }
            val cols = PathTelemetryColumnIndices.from(cursor)
            while (cursor.moveToNext()) {
                val overlayValues = overlayIndices.map { idx -> cursor.optDouble(idx) }
                onRow(
                    cursor.optLong(cols.timeActiveIdx),
                    cursor.optLong(cols.timeTotalIdx),
                    cursor.optString(cols.timeIdx),
                    cols.readRow(cursor),
                    overlayValues
                )
            }
        }
    }

    /** Streams a single integer telemetry metric column (e.g. `HR` or `POWER`) for zone histograms. */
    fun readSingleIntMetricRows(
        baseFileName: String,
        metricColumn: String,
        existingColumns: Set<String>,
        onRow: (timeActiveS: Long?, timeTotalS: Long?, timeStr: String?, value: Int?) -> Unit
    ): Boolean {
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        val candidateCols = listOf(
            metricColumn,
            SensorType.TIME_ACTIVE.name,
            SensorType.TIME_TOTAL.name,
            WorkoutSamplesDbHelper.TIME
        )
        val projection = candidateCols.filter { it in existingColumns }
            .map { SqliteSchemaUtils.quoteSqlIdentifier(it) }
            .toTypedArray()
        samplesManager.database.query(tableName, projection, null, null, null, null, null).use { cursor ->
            val metricIdx = cursor.getColumnIndex(metricColumn)
            if (metricIdx == -1) return false
            val timeActiveIdx = cursor.getColumnIndex(SensorType.TIME_ACTIVE.name)
            val timeTotalIdx = cursor.getColumnIndex(SensorType.TIME_TOTAL.name)
            val timeIdx = cursor.getColumnIndex(WorkoutSamplesDbHelper.TIME)
            while (cursor.moveToNext()) {
                onRow(
                    cursor.optLong(timeActiveIdx),
                    cursor.optLong(timeTotalIdx),
                    cursor.optString(timeIdx),
                    cursor.optInt(metricIdx)
                )
            }
        }
        return true
    }

    /** Consolidated single-pass projected query for tracks, zones, overlays, and carriage mode. */
    @Suppress("LongParameterList")
    fun readDetailTelemetryRows(
        baseFileName: String,
        projectionCols: Set<String>,
        trackColPairs: List<Pair<String, String>>,
        overlayColNames: List<String>,
        includeCarriageMode: Boolean,
        onRow: (
            timeActiveS: Long?,
            timeTotalS: Long?,
            timeStr: String?,
            row: WorkoutPathTelemetryRowDto,
            trackCoords: List<Pair<Double, Double>?>,
            overlayValues: List<Double?>,
            carriageMode: Int?
        ) -> Unit
    ) {
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        val projection = projectionCols.map { SqliteSchemaUtils.quoteSqlIdentifier(it) }.toTypedArray()
        samplesManager.database.query(tableName, projection, null, null, null, null, null).use { cursor ->
            val colMap = buildColumnIndexMap(cursor)
            val trackIndices = trackColPairs.map { (lat, lon) ->
                (colMap[lat] ?: -1) to (colMap[lon] ?: -1)
            }
            val overlayIndices = overlayColNames.map { colMap[it] ?: -1 }
            val cols = PathTelemetryColumnIndices.from(cursor)
            val carriageIdx = if (includeCarriageMode) {
                cursor.getColumnIndex(SensorType.ACTIVITY_AND_CARRIAGE_MODE.name)
            } else {
                -1
            }
            while (cursor.moveToNext()) {
                val trackCoords = trackIndices.map { (latIdx, lonIdx) ->
                    val lat = cursor.optDouble(latIdx)
                    val lon = cursor.optDouble(lonIdx)
                    if (lat != null && lon != null) lat to lon else null
                }
                val overlayValues = overlayIndices.map { idx -> cursor.optDouble(idx) }
                onRow(
                    cursor.optLong(cols.timeActiveIdx),
                    cursor.optLong(cols.timeTotalIdx),
                    cursor.optString(cols.timeIdx),
                    cols.readRow(cursor),
                    trackCoords,
                    overlayValues,
                    cursor.optInt(carriageIdx)
                )
            }
        }
    }

    /** Reads ordered Power/HR/time rows for lazy cardio-power dynamics computation. */
    fun readCardioPowerSampleRows(
        baseFileName: String,
        existingColumns: Set<String>
    ): List<CardioPowerSampleRowDto>? {
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        val candidateCols = listOf(
            BaseColumns._ID,
            SensorType.POWER.name,
            SensorType.HR.name,
            SensorType.TIME_ACTIVE.name,
            SensorType.TIME_TOTAL.name,
            WorkoutSamplesDbHelper.TIME
        )
        val projection = candidateCols.filter { it in existingColumns }
            .map { SqliteSchemaUtils.quoteSqlIdentifier(it) }
            .toTypedArray()
        val rows = ArrayList<CardioPowerSampleRowDto>()
        samplesManager.database.query(
            tableName,
            projection,
            null,
            null,
            null,
            null,
            "${SqliteSchemaUtils.quoteSqlIdentifier(BaseColumns._ID)} ASC"
        ).use { cursor ->
            val powerIdx = cursor.getColumnIndex(SensorType.POWER.name)
            val hrIdx = cursor.getColumnIndex(SensorType.HR.name)
            if (powerIdx == -1 || hrIdx == -1) return null
            val timeActiveIdx = cursor.getColumnIndex(SensorType.TIME_ACTIVE.name)
            val timeTotalIdx = cursor.getColumnIndex(SensorType.TIME_TOTAL.name)
            val timeIdx = cursor.getColumnIndex(WorkoutSamplesDbHelper.TIME)
            while (cursor.moveToNext()) {
                rows.add(
                    CardioPowerSampleRowDto(
                        timeActiveS = cursor.optLong(timeActiveIdx),
                        timeTotalS = cursor.optLong(timeTotalIdx),
                        timeStr = cursor.optString(timeIdx),
                        power = cursor.optDouble(powerIdx),
                        hr = cursor.optDouble(hrIdx)
                    )
                )
            }
        }
        return rows
    }

    /** Reads lightweight ordered sample rows for crop UI and lap split/move operations. */
    fun readCropSampleRows(baseFileName: String): List<CropSampleRowDto> {
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        val rows = mutableListOf<CropSampleRowDto>()
        samplesManager.database.query(
            tableName,
            null,
            null,
            null,
            null,
            null,
            "${BaseColumns._ID} ASC"
        ).use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(BaseColumns._ID)
            val timeIdx = cursor.getColumnIndex(WorkoutSamplesDbHelper.TIME)
            val timeTotalIdx = cursor.getColumnIndex(SensorType.TIME_TOTAL.name)
            val timeActiveIdx = cursor.getColumnIndex(SensorType.TIME_ACTIVE.name)
            val distIdx = cursor.getColumnIndex(SensorType.DISTANCE_m.name)
            val latIdx = cursor.getColumnIndex(SensorType.LATITUDE.name)
            val lonIdx = cursor.getColumnIndex(SensorType.LONGITUDE.name)
            val altIdx = cursor.getColumnIndex(SensorType.ALTITUDE.name)
            val lapNrIdx = cursor.getColumnIndex(SensorType.LAP_NR.name)
            var idx = 0
            while (cursor.moveToNext()) {
                rows.add(
                    CropSampleRowDto(
                        rowId = cursor.getLong(idIdx),
                        index = idx++,
                        timeStr = cursor.optString(timeIdx),
                        timeTotalS = cursor.optLong(timeTotalIdx) ?: 0L,
                        timeActiveS = cursor.optLong(timeActiveIdx) ?: 0L,
                        distanceTotalM = cursor.optDouble(distIdx) ?: 0.0,
                        lat = cursor.optDouble(latIdx),
                        lon = cursor.optDouble(lonIdx),
                        altitude = cursor.optDouble(altIdx),
                        lapNr = cursor.optLong(lapNrIdx) ?: 1L
                    )
                )
            }
        }
        return rows
    }

    /** Streams retained `[startRowId..endRowId]` sample rows for pre-commit crop extrema recomputation. */
    fun streamRetainedCropSamples(
        tableName: String,
        startRowId: Long,
        endRowId: Long,
        skipDynamicSensors: Set<SensorType>,
        onDynamicSensorsDiscovered: (List<SensorType>) -> Unit,
        onRow: (RetainedCropSampleRowDto) -> Unit
    ) {
        samplesManager.database.query(
            tableName,
            null,
            "${BaseColumns._ID} >= ? AND ${BaseColumns._ID} <= ?",
            arrayOf(startRowId.toString(), endRowId.toString()),
            null,
            null,
            "${BaseColumns._ID} ASC"
        ).use { cursor ->
            val dynamicCols = (0 until cursor.columnCount).mapNotNull { i ->
                runCatching { SensorType.valueOf(cursor.getColumnName(i)) }.getOrNull()
                    ?.takeIf { it !in skipDynamicSensors }?.let { it to i }
            }
            onDynamicSensorsDiscovered(dynamicCols.map { it.first })
            val timeIdx = cursor.getColumnIndex(WorkoutSamplesDbHelper.TIME)
            val latIdx = cursor.getColumnIndex(SensorType.LATITUDE.name)
            val lonIdx = cursor.getColumnIndex(SensorType.LONGITUDE.name)
            val speedIdx = cursor.getColumnIndex(SensorType.SPEED_mps.name)
            val hrIdx = cursor.getColumnIndex(SensorType.HR.name)
            val powerIdx = cursor.getColumnIndex(SensorType.POWER.name)
            val calIdx = cursor.getColumnIndex(SensorType.CALORIES.name)
            val hasPowerCol = powerIdx != -1
            while (cursor.moveToNext()) {
                val dynamicValues = dynamicCols.map { (sensor, idx) -> sensor to cursor.optDouble(idx) }
                onRow(
                    RetainedCropSampleRowDto(
                        timeStr = cursor.optString(timeIdx),
                        lat = cursor.optDouble(latIdx),
                        lon = cursor.optDouble(lonIdx),
                        speed = cursor.optDouble(speedIdx),
                        hr = cursor.optDouble(hrIdx),
                        power = cursor.optDouble(powerIdx),
                        hasPowerColumn = hasPowerCol,
                        calories = cursor.optLong(calIdx),
                        dynamicSensorValues = dynamicValues
                    )
                )
            }
        }
    }

    companion object {
        private const val TAG = "WorkoutSamplesRepoDao"

        fun isMetadataColumn(columnName: String?): Boolean =
            WorkoutSamplesDbHelper.C_ID == columnName || WorkoutSamplesDbHelper.TIME == columnName

        /** Returns the canonical shared telemetry columns projected for `PathPoint` loading. */
        fun commonTelemetryColumns(): List<String> = listOf(
            SensorType.ALTITUDE.name,
            SensorType.DISTANCE_m.name,
            SensorType.TIME_ACTIVE.name,
            SensorType.TIME_TOTAL.name,
            WorkoutSamplesDbHelper.TIME,
            SensorType.HR.name,
            SensorType.POWER.name,
            SensorType.CADENCE.name,
            SensorType.SPEED_mps.name,
            SensorType.SLOPE.name,
            SensorType.W_PRIME_BAL.name,
            SensorType.HRV_DFA_A1.name,
            SensorType.HRV_RMSSD.name,
            SensorType.HRV_ARTIFACT_RATE.name,
            SensorType.VERTICAL_OSCILLATION.name,
            SensorType.GROUND_CONTACT_TIME.name,
            SensorType.STEP_LENGTH.name,
            SensorType.VERTICAL_RATIO.name,
            SensorType.GROUND_CONTACT_BALANCE.name,
            SensorType.TEMPERATURE.name,
            SensorType.PEDAL_POWER_BALANCE.name
        )

        private fun buildColumnIndexMap(cursor: Cursor): Map<String, Int> {
            val map = HashMap<String, Int>()
            val names = cursor.columnNames ?: return map
            names.forEachIndexed { idx, name -> map[name] = idx }
            return map
        }

        private fun cursorHasFiniteColumnValue(cursor: Cursor, cols: List<String>): Boolean =
            cols.any { col ->
                val idx = cursor.getColumnIndex(col)
                idx >= 0 && !cursor.isNull(idx) && cursor.getDouble(idx).isFinite()
            }
    }
}

private data class PathTelemetryColumnIndices(
    val altIdx: Int,
    val distIdx: Int,
    val timeActiveIdx: Int,
    val timeTotalIdx: Int,
    val timeIdx: Int,
    val hrIdx: Int,
    val powerIdx: Int,
    val cadenceIdx: Int,
    val speedIdx: Int,
    val slopeIdx: Int,
    val wPrimeIdx: Int,
    val hrvDfaIdx: Int,
    val hrvRmssdIdx: Int,
    val hrvArtifactIdx: Int,
    val verticalOscillationIdx: Int,
    val groundContactTimeIdx: Int,
    val stepLengthIdx: Int,
    val verticalRatioIdx: Int,
    val groundContactBalanceIdx: Int,
    val temperatureIdx: Int,
    val pedalPowerBalanceIdx: Int
) {
    fun readRow(cursor: Cursor): WorkoutPathTelemetryRowDto = WorkoutPathTelemetryRowDto(
        distance = cursor.optDouble(distIdx) ?: 0.0,
        altitude = cursor.optDouble(altIdx),
        hr = cursor.optInt(hrIdx),
        power = cursor.optInt(powerIdx),
        cadence = cursor.optInt(cadenceIdx),
        speedMps = cursor.optDouble(speedIdx),
        slope = cursor.optDouble(slopeIdx),
        wPrimeBalKj = cursor.optDouble(wPrimeIdx),
        hrvDfaA1 = cursor.optDouble(hrvDfaIdx),
        hrvRmssd = cursor.optDouble(hrvRmssdIdx),
        hrvArtifactRate = cursor.optDouble(hrvArtifactIdx),
        verticalOscillationCm = cursor.optDouble(verticalOscillationIdx),
        groundContactTimeMs = cursor.optDouble(groundContactTimeIdx),
        stepLengthM = cursor.optDouble(stepLengthIdx),
        verticalRatioPct = cursor.optDouble(verticalRatioIdx),
        groundContactBalancePct = cursor.optDouble(groundContactBalanceIdx),
        temperatureC = cursor.optDouble(temperatureIdx),
        pedalPowerBalancePct = cursor.optDouble(pedalPowerBalanceIdx)
    )

    companion object {
        fun from(cursor: Cursor): PathTelemetryColumnIndices = PathTelemetryColumnIndices(
            altIdx = cursor.getColumnIndex(SensorType.ALTITUDE.name),
            distIdx = cursor.getColumnIndex(SensorType.DISTANCE_m.name),
            timeActiveIdx = cursor.getColumnIndex(SensorType.TIME_ACTIVE.name),
            timeTotalIdx = cursor.getColumnIndex(SensorType.TIME_TOTAL.name),
            timeIdx = cursor.getColumnIndex(WorkoutSamplesDbHelper.TIME),
            hrIdx = cursor.getColumnIndex(SensorType.HR.name),
            powerIdx = cursor.getColumnIndex(SensorType.POWER.name),
            cadenceIdx = cursor.getColumnIndex(SensorType.CADENCE.name),
            speedIdx = cursor.getColumnIndex(SensorType.SPEED_mps.name),
            slopeIdx = cursor.getColumnIndex(SensorType.SLOPE.name),
            wPrimeIdx = cursor.getColumnIndex(SensorType.W_PRIME_BAL.name),
            hrvDfaIdx = cursor.getColumnIndex(SensorType.HRV_DFA_A1.name),
            hrvRmssdIdx = cursor.getColumnIndex(SensorType.HRV_RMSSD.name),
            hrvArtifactIdx = cursor.getColumnIndex(SensorType.HRV_ARTIFACT_RATE.name),
            verticalOscillationIdx = cursor.getColumnIndex(SensorType.VERTICAL_OSCILLATION.name),
            groundContactTimeIdx = cursor.getColumnIndex(SensorType.GROUND_CONTACT_TIME.name),
            stepLengthIdx = cursor.getColumnIndex(SensorType.STEP_LENGTH.name),
            verticalRatioIdx = cursor.getColumnIndex(SensorType.VERTICAL_RATIO.name),
            groundContactBalanceIdx = cursor.getColumnIndex(SensorType.GROUND_CONTACT_BALANCE.name),
            temperatureIdx = cursor.getColumnIndex(SensorType.TEMPERATURE.name),
            pedalPowerBalanceIdx = cursor.getColumnIndex(SensorType.PEDAL_POWER_BALANCE.name)
        )
    }
}

private data class SampleExportColumnIndices(
    val timeIdx: Int,
    val lapIdx: Int,
    val latIdx: Int,
    val lngIdx: Int,
    val altIdx: Int,
    val distIdx: Int,
    val spdIdx: Int,
    val hrIdx: Int,
    val cadIdx: Int,
    val pwrIdx: Int,
    val tempIdx: Int,
    val radarThreatCountIdx: Int,
    val radarClosestDistIdx: Int,
    val radarApproachSpdIdx: Int,
    val radarVehCountIdx: Int,
    val radarPassingDistIdx: Int,
    val radarLargeVehCountIdx: Int,
    val balanceIdx: Int,
    val teLIdx: Int,
    val teRIdx: Int,
    val psLIdx: Int,
    val psRIdx: Int,
    val psCombIdx: Int,
    val voIdx: Int,
    val gctIdx: Int,
    val gctbIdx: Int,
    val stepIdx: Int,
    val vrIdx: Int,
    val timeTotalIdx: Int,
    val torqueIdx: Int
) {
    fun readRow(cursor: Cursor): WorkoutSampleRawRow {
        val rawLap = cursor.safeOptInt(lapIdx) ?: 1
        return WorkoutSampleRawRow(
            time = cursor.safeOptString(timeIdx),
            lapNr = if (rawLap >= 0) rawLap else 1,
            latitude = cursor.safeOptDouble(latIdx),
            longitude = cursor.safeOptDouble(lngIdx),
            altitude = cursor.safeOptDouble(altIdx),
            distanceM = cursor.safeOptDouble(distIdx),
            speedMps = cursor.safeOptDouble(spdIdx),
            hr = cursor.safeOptInt(hrIdx),
            cadence = cursor.safeOptDouble(cadIdx),
            power = cursor.safeOptDouble(pwrIdx),
            temperature = cursor.safeOptDouble(tempIdx),
            radarThreatCount = cursor.safeOptInt(radarThreatCountIdx),
            radarClosestDistanceM = cursor.safeOptDouble(radarClosestDistIdx),
            radarApproachSpeedMps = cursor.safeOptDouble(radarApproachSpdIdx),
            radarVehicleCount = cursor.safeOptInt(radarVehCountIdx),
            radarPassingDistanceM = cursor.safeOptDouble(radarPassingDistIdx),
            radarLargeVehicleCount = cursor.safeOptInt(radarLargeVehCountIdx),
            pedalPowerBalance = cursor.safeOptDouble(balanceIdx),
            torqueEffectivenessL = cursor.safeOptDouble(teLIdx),
            torqueEffectivenessR = cursor.safeOptDouble(teRIdx),
            pedalSmoothnessL = cursor.safeOptDouble(psLIdx),
            pedalSmoothnessR = cursor.safeOptDouble(psRIdx),
            pedalSmoothnessCombined = cursor.safeOptDouble(psCombIdx),
            verticalOscillationCm = cursor.safeOptDouble(voIdx),
            groundContactTimeMs = cursor.safeOptDouble(gctIdx),
            groundContactBalancePct = cursor.safeOptDouble(gctbIdx),
            stepLengthM = cursor.safeOptDouble(stepIdx),
            verticalRatioPct = cursor.safeOptDouble(vrIdx),
            timeTotalS = cursor.safeOptInt(timeTotalIdx),
            torque = cursor.safeOptDouble(torqueIdx)
        )
    }

    companion object {
        fun from(cursor: Cursor): SampleExportColumnIndices = SampleExportColumnIndices(
            timeIdx = cursor.getColumnIndex(WorkoutSamplesDbHelper.TIME),
            lapIdx = cursor.getColumnIndex(SensorType.LAP_NR.name),
            latIdx = cursor.getColumnIndex(SensorType.LATITUDE.name),
            lngIdx = cursor.getColumnIndex(SensorType.LONGITUDE.name),
            altIdx = cursor.getColumnIndex(SensorType.ALTITUDE.name),
            distIdx = cursor.getColumnIndex(SensorType.DISTANCE_m.name),
            spdIdx = cursor.getColumnIndex(SensorType.SPEED_mps.name),
            hrIdx = cursor.getColumnIndex(SensorType.HR.name),
            cadIdx = cursor.getColumnIndex(SensorType.CADENCE.name),
            pwrIdx = cursor.getColumnIndex(SensorType.POWER.name),
            tempIdx = cursor.getColumnIndex(SensorType.TEMPERATURE.name),
            radarThreatCountIdx = cursor.getColumnIndex(SensorType.RADAR_THREAT_COUNT.name),
            radarClosestDistIdx = cursor.getColumnIndex(SensorType.RADAR_CLOSEST_DISTANCE_m.name),
            radarApproachSpdIdx = cursor.getColumnIndex(SensorType.RADAR_APPROACH_SPEED_mps.name),
            radarVehCountIdx = cursor.getColumnIndex(SensorType.RADAR_VEHICLE_COUNT.name),
            radarPassingDistIdx = cursor.getColumnIndex(SensorType.RADAR_PASSING_DISTANCE_m.name),
            radarLargeVehCountIdx = cursor.getColumnIndex(SensorType.RADAR_LARGE_VEHICLE_COUNT.name),
            balanceIdx = cursor.getColumnIndex(SensorType.PEDAL_POWER_BALANCE.name),
            teLIdx = cursor.getColumnIndex(SensorType.TORQUE_EFFECTIVENESS_L.name),
            teRIdx = cursor.getColumnIndex(SensorType.TORQUE_EFFECTIVENESS_R.name),
            psLIdx = cursor.getColumnIndex(SensorType.PEDAL_SMOOTHNESS_L.name),
            psRIdx = cursor.getColumnIndex(SensorType.PEDAL_SMOOTHNESS_R.name),
            psCombIdx = cursor.getColumnIndex(SensorType.PEDAL_SMOOTHNESS.name),
            voIdx = cursor.getColumnIndex(SensorType.VERTICAL_OSCILLATION.name),
            gctIdx = cursor.getColumnIndex(SensorType.GROUND_CONTACT_TIME.name),
            gctbIdx = cursor.getColumnIndex(SensorType.GROUND_CONTACT_BALANCE.name),
            stepIdx = cursor.getColumnIndex(SensorType.STEP_LENGTH.name),
            vrIdx = cursor.getColumnIndex(SensorType.VERTICAL_RATIO.name),
            timeTotalIdx = cursor.getColumnIndex(SensorType.TIME_TOTAL.name),
            torqueIdx = cursor.getColumnIndex(SensorType.TORQUE.name)
        )
    }
}

private class CursorRawSampleRowView(private val cursor: Cursor) : RawSampleRowView {
    override fun isNull(columnIndex: Int): Boolean = cursor.isNull(columnIndex)
    override fun getType(columnIndex: Int): RawSampleValueType = when (cursor.getType(columnIndex)) {
        Cursor.FIELD_TYPE_NULL -> RawSampleValueType.NULL
        Cursor.FIELD_TYPE_INTEGER -> RawSampleValueType.INTEGER
        Cursor.FIELD_TYPE_FLOAT -> RawSampleValueType.DOUBLE
        else -> RawSampleValueType.STRING
    }
    override fun getDouble(columnIndex: Int): Double = cursor.getDouble(columnIndex)
    override fun getInt(columnIndex: Int): Int = cursor.getInt(columnIndex)
    override fun getLong(columnIndex: Int): Long = cursor.getLong(columnIndex)
    override fun getString(columnIndex: Int): String? = cursor.getString(columnIndex)
}

private fun Cursor.optInt(idx: Int): Int? =
    if (idx != -1 && !isNull(idx)) getInt(idx) else null

private fun Cursor.optLong(idx: Int): Long? =
    if (idx != -1 && !isNull(idx)) getLong(idx) else null

private fun Cursor.optDouble(idx: Int): Double? =
    if (idx != -1 && !isNull(idx)) getDouble(idx) else null

private fun Cursor.optString(idx: Int): String? =
    if (idx != -1 && !isNull(idx)) getString(idx) else null

@Suppress("TooGenericExceptionCaught")
private fun Cursor.safeOptDouble(idx: Int): Double? =
    if (idx >= 0 && !isNull(idx)) {
        try { getDouble(idx) } catch (_: Exception) { null }
    } else {
        null
    }

@Suppress("TooGenericExceptionCaught")
private fun Cursor.safeOptInt(idx: Int): Int? =
    if (idx >= 0 && !isNull(idx)) {
        try { getInt(idx) } catch (_: Exception) { null }
    } else {
        null
    }

@Suppress("TooGenericExceptionCaught")
private fun Cursor.safeOptString(idx: Int): String? =
    if (idx >= 0) {
        try { getString(idx) } catch (_: Exception) { null }
    } else {
        null
    }
