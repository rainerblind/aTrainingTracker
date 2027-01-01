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
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.util.Log
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.database.inTransaction
import com.atrainingtracker.trainingtracker.database.LapsDatabaseManager.Laps
import com.atrainingtracker.trainingtracker.database.LapsDatabaseManager.LapsDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper
import com.atrainingtracker.util.safeEnumValueOf
import java.io.File
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/** Domain metadata row read from a staged `.attbackup` `SportType.db` (`REQ-ARC-013.2`). */
data class StagedSportTypeRecord(val id: Long, val name: String, val bSportType: BSportType)

/** Domain metadata row read from a staged `.attbackup` `Equipment.db` (`REQ-ARC-013.2`). */
data class StagedEquipmentRecord(val id: Long, val name: String, val bSportType: BSportType)

/** Combined staging analysis payload extracted from unpacked `.attbackup` databases (`REQ-ARC-013.2`). */
data class StagedBackupMetadata(
    val sportTypes: List<StagedSportTypeRecord>,
    val equipment: List<StagedEquipmentRecord>
)

/**
 * Persistence-layer engine encapsulating read-only `.attbackup` staging database analysis and
 * atomic cross-database SQLite `ATTACH` incremental workout merging (`REQ-MIG-043`, `REQ-ARC-013.2`).
 *
 * Isolates all `SQLiteDatabase`, `Cursor`, `ContentValues`, and `*DatabaseManager` operations inside
 * `database/` so `migration.ImportEngine` remains strictly free of raw SQLite / manager bypasses (`§2.5`).
 */
object IncrementalBackupImportStore {
    private const val TAG = "ImportEngine"
    private const val MILLIS_PER_SECOND = 1_000L
    private const val DUPLICATE_WINDOW_SECONDS = 180
    private const val MAX_BASE_PREFIX_LENGTH = 35
    private const val MAX_CANDIDATE_NAME_LENGTH = 60
    private const val SAMPLES_ATTACH_ALIAS = "samplesDb"
    private const val LAPS_ATTACH_ALIAS = "lapsDb"
    private const val ISO_DATETIME_PATTERN = "yyyy-MM-dd HH:mm:ss"

    private val NUMERIC_DEFAULT_REGEX = Regex("^-?[0-9]+(\\.[0-9]+)?$")
    private val ALLOWED_SAMPLE_COLUMN_TYPES = setOf("INTEGER", "REAL", "TEXT", "BLOB", "NUMERIC")
    private val importCounter = AtomicInteger(0)

    internal val ALLOWED_EXTREMA_COLUMNS = setOf(
        WorkoutSummaries.WORKOUT_ID,
        WorkoutSummaries.EXTREMA_TYPE,
        WorkoutSummaries.SENSOR_TYPE,
        WorkoutSummaries.VALUE,
        WorkoutSummaries.LATITUDE,
        WorkoutSummaries.LONGITUDE,
        WorkoutSummaries.SAMPLES_COLUMN_ID,
        WorkoutSummaries.COUNT
    )

    internal val ALLOWED_ACCUMULATED_COLUMNS = setOf(
        WorkoutSummaries.WORKOUT_ID,
        WorkoutSummaries.SENSOR_TYPE
    )

    internal val ALLOWED_LAPS_COLUMNS = setOf(
        Laps.WORKOUT_ID,
        Laps.LAP_NR,
        Laps.TIME_START,
        Laps.TIME_TOTAL_s,
        Laps.DISTANCE_TOTAL_m,
        Laps.SPEED_AVERAGE_mps,
        Laps.NAME,
        Laps.DESCRIPTION,
        Laps.AVG_VERTICAL_OSCILLATION_cm,
        Laps.AVG_GROUND_CONTACT_TIME_ms,
        Laps.AVG_GROUND_CONTACT_BALANCE_pct,
        Laps.AVG_STEP_LENGTH_m,
        Laps.AVG_VERTICAL_RATIO_pct
    )

    internal val ALLOWED_WORKOUT_PAUSES_COLUMNS = setOf(
        WorkoutPauseSchema.WORKOUT_ID,
        WorkoutPauseSchema.PAUSE_TYPE,
        WorkoutPauseSchema.START_TIME_MS,
        WorkoutPauseSchema.END_TIME_MS,
        WorkoutPauseSchema.DURATION_SEC,
        WorkoutPauseSchema.LATITUDE,
        WorkoutPauseSchema.LONGITUDE,
        WorkoutPauseSchema.DISTANCE_M
    )

    private class SourceDatabases(
        val summariesDb: SQLiteDatabase,
        val samplesDb: SQLiteDatabase,
        val lapsDb: SQLiteDatabase
    )

    private data class TargetDatabasePaths(
        val summariesPath: String,
        val samplesPath: String,
        val lapsPath: String
    )

    /**
     * Reads unique sport types and equipment referenced by workouts in an unpacked `.attbackup`
     * [stagedDir] using read-only SQLite handles and closes all handles before returning.
     */
    fun readStagedBackupMetadata(stagedDir: File): StagedBackupMetadata {
        var srcSummariesDb: SQLiteDatabase? = null
        var srcSportDb: SQLiteDatabase? = null
        var srcEquipDb: SQLiteDatabase? = null
        return try {
            srcSummariesDb = openReadOnly(File(stagedDir, "databases/WorkoutSummaries.db"))
            srcSportDb = openReadOnly(File(stagedDir, "databases/SportType.db"))
            val srcEquipFile = File(stagedDir, "databases/Equipment.db")
            srcEquipDb = if (srcEquipFile.exists()) openReadOnly(srcEquipFile) else null

            val (usedSportIds, usedEquipIds) = readUsedSportAndEquipmentIds(srcSummariesDb)
            val sportTypes = readStagedSportTypes(srcSportDb, usedSportIds)
            val equipment = if (srcEquipDb != null) {
                readStagedEquipment(srcEquipDb, usedEquipIds)
            } else {
                emptyList()
            }
            StagedBackupMetadata(sportTypes = sportTypes, equipment = equipment)
        } finally {
            closeQuietly(srcSummariesDb, "srcSummariesDb")
            closeQuietly(srcSportDb, "srcSportDb")
            closeQuietly(srcEquipDb, "srcEquipDb")
        }
    }

    /**
     * Performs the atomic cross-database SQLite `ATTACH` merge from an unpacked backup [unpackedDir],
     * detaching and closing the dedicated connection and all source handles before returning so
     * post-import hooks (e.g., Pioneer reconciliation `ATT-11052`) observe committed state cleanly.
     */
    fun mergeFromUnpackedDir(
        context: Context,
        unpackedDir: File,
        sportTypeMapping: Map<Long, Long>,
        equipmentMapping: Map<Long, Long>,
        onStatus: ((String) -> Unit)? = null,
        onProgress: ((current: Int, total: Int, name: String) -> Unit)? = null
    ): Int {
        var srcSummariesDb: SQLiteDatabase? = null
        var srcSamplesDb: SQLiteDatabase? = null
        var srcLapsDb: SQLiteDatabase? = null

        return try {
            onStatus?.invoke("Opening databases...")
            srcSummariesDb = openReadOnly(File(unpackedDir, "databases/WorkoutSummaries.db"))
            srcSamplesDb = openReadOnly(File(unpackedDir, "databases/WorkoutSamples.db"))
            srcLapsDb = openReadOnly(File(unpackedDir, "databases/Laps.db"))

            val paths = resolveValidatedTargetPaths(context)
            val sources = SourceDatabases(srcSummariesDb, srcSamplesDb, srcLapsDb)
            executeDedicatedAttachMerge(paths, sources, sportTypeMapping, equipmentMapping, onProgress)
        } finally {
            // Always close all source handles BEFORE caller deletes stagedDir (REQ-MIG-061.5)
            closeQuietly(srcSummariesDb, "srcSummariesDb")
            closeQuietly(srcSamplesDb, "srcSamplesDb")
            closeQuietly(srcLapsDb, "srcLapsDb")
        }
    }

    private fun openReadOnly(file: File): SQLiteDatabase =
        SQLiteDatabase.openDatabase(file.canonicalPath, null, SQLiteDatabase.OPEN_READONLY)

    private fun resolveValidatedTargetPaths(context: Context): TargetDatabasePaths {
        val canonicalSummariesPath =
            File(WorkoutSummariesDatabaseManager.getInstance(context).database.path).canonicalPath
        val canonicalSamplesPath =
            File(WorkoutSamplesDatabaseManager.getInstance(context).database.path).canonicalPath
        val canonicalLapsPath =
            File(LapsDatabaseManager.getInstance(context).database.path).canonicalPath

        validateDatabasePath(context, canonicalSummariesPath, WorkoutSummariesDbHelper.DB_NAME)
        validateDatabasePath(context, canonicalSamplesPath, WorkoutSamplesDbHelper.DB_NAME)
        validateDatabasePath(context, canonicalLapsPath, LapsDbHelper.DB_NAME)

        return TargetDatabasePaths(canonicalSummariesPath, canonicalSamplesPath, canonicalLapsPath)
    }

    private fun executeDedicatedAttachMerge(
        paths: TargetDatabasePaths,
        sources: SourceDatabases,
        sportTypeMapping: Map<Long, Long>,
        equipmentMapping: Map<Long, Long>,
        onProgress: ((Int, Int, String) -> Unit)?
    ): Int {
        val dedicatedDb = SQLiteDatabase.openDatabase(paths.summariesPath, null, SQLiteDatabase.OPEN_READWRITE)
        return try {
            dedicatedDb.execSQL("ATTACH DATABASE ? AS $LAPS_ATTACH_ALIAS", arrayOf(paths.lapsPath))
            dedicatedDb.execSQL("ATTACH DATABASE ? AS $SAMPLES_ATTACH_ALIAS", arrayOf(paths.samplesPath))

            val importedCount = mergeAllWorkouts(sources, dedicatedDb, sportTypeMapping, equipmentMapping, onProgress)
            StandaloneRaceImportStore.importStandaloneRowsTransactional(
                sources.summariesDb,
                dedicatedDb,
                sportTypeMapping
            )
            importedCount
        } finally {
            detachAndCloseDedicatedDb(dedicatedDb)
        }
    }

    private fun mergeAllWorkouts(
        sources: SourceDatabases,
        dedicatedDb: SQLiteDatabase,
        sportTypeMapping: Map<Long, Long>,
        equipmentMapping: Map<Long, Long>,
        onProgress: ((Int, Int, String) -> Unit)?
    ): Int {
        var importedCount = 0
        sources.summariesDb.query(WorkoutSummaries.TABLE, null, null, null, null, null, null).use { cursor ->
            val total = cursor.count
            var current = 0
            while (cursor.moveToNext()) {
                if (Thread.currentThread().isInterrupted) {
                    throw InterruptedException("Import cancelled")
                }
                current++
                val fileBaseName = cursor.getString(cursor.getColumnIndexOrThrow(WorkoutSummaries.FILE_BASE_NAME))
                val workoutName = cursor.getString(cursor.getColumnIndexOrThrow(WorkoutSummaries.WORKOUT_NAME))
                onProgress?.invoke(current, total, workoutName)

                val timeStart = readOptionalColumnString(cursor, WorkoutSummaries.TIME_START)
                if (isTrueDuplicate(dedicatedDb, fileBaseName, timeStart)) {
                    Log.i(TAG, "Skipping duplicate workout $fileBaseName (start time: $timeStart)")
                    continue
                }

                val oldId = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.C_ID))
                val merged = mergeSingleWorkout(
                    sources = sources,
                    dedicatedDb = dedicatedDb,
                    cursor = cursor,
                    oldId = oldId,
                    fileBaseName = fileBaseName,
                    timeStart = timeStart,
                    sportTypeMapping = sportTypeMapping,
                    equipmentMapping = equipmentMapping
                )
                if (merged) importedCount++
            }
        }
        return importedCount
    }

    @Suppress("TooGenericExceptionCaught", "LongParameterList")
    private fun mergeSingleWorkout(
        sources: SourceDatabases,
        dedicatedDb: SQLiteDatabase,
        cursor: Cursor,
        oldId: Long,
        fileBaseName: String,
        timeStart: String?,
        sportTypeMapping: Map<Long, Long>,
        equipmentMapping: Map<Long, Long>
    ): Boolean {
        var effectiveBaseName = fileBaseName
        return try {
            dedicatedDb.inTransaction {
                if (isBaseNameTakenAttached(dedicatedDb, fileBaseName)) {
                    effectiveBaseName = disambiguateBaseNameAttached(dedicatedDb, fileBaseName, timeStart)
                }
                val newId = insertSummaryWithResolution(
                    dedicatedDb,
                    cursor,
                    sportTypeMapping,
                    equipmentMapping,
                    effectiveBaseName
                )
                require(newId > 0L) { "Inserted summary returned non-positive id: $newId" }

                copyRelatedRows(sources.summariesDb, dedicatedDb, WorkoutSummaries.TABLE_EXTREMA_VALUES, oldId, newId)
                copyRelatedRows(
                    sources.summariesDb,
                    dedicatedDb,
                    WorkoutSummaries.TABLE_ACCUMULATED_SENSORS,
                    oldId,
                    newId
                )
                StandaloneRaceImportStore.copyLinkedRaceResultRow(
                    sources.summariesDb,
                    dedicatedDb,
                    oldId,
                    newId,
                    sportTypeMapping
                )
                copyWorkoutPauses(sources.summariesDb, dedicatedDb, oldId, newId)
                copyLapsAttached(sources.lapsDb, dedicatedDb, oldId, newId)
                copySamplesTableAttached(sources.samplesDb, dedicatedDb, fileBaseName, effectiveBaseName)
            }
            true
        } catch (e: InterruptedException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to import workout $fileBaseName (effective: $effectiveBaseName)", e)
            false
        }
    }

    private fun readOptionalColumnString(cursor: Cursor, columnName: String): String? {
        val idx = cursor.getColumnIndex(columnName)
        return if (idx >= 0 && !cursor.isNull(idx)) cursor.getString(idx) else null
    }

    private fun readUsedSportAndEquipmentIds(srcSummariesDb: SQLiteDatabase): Pair<Set<Long>, Set<Long>> {
        val usedSportIds = mutableSetOf<Long>()
        val usedEquipIds = mutableSetOf<Long>()
        srcSummariesDb.query(
            WorkoutSummaries.TABLE,
            arrayOf(WorkoutSummaries.SPORT_ID, WorkoutSummaries.EQUIPMENT_ID),
            null, null, null, null, null
        ).use { cursor ->
            val sportIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.SPORT_ID)
            val equipIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.EQUIPMENT_ID)
            while (cursor.moveToNext()) {
                usedSportIds.add(cursor.getLong(sportIdx))
                val equipId = if (cursor.isNull(equipIdx)) -1L else cursor.getLong(equipIdx)
                if (equipId != -1L) usedEquipIds.add(equipId)
            }
        }
        return usedSportIds to usedEquipIds
    }

    private fun readStagedSportTypes(
        srcSportDb: SQLiteDatabase,
        usedSportIds: Set<Long>
    ): List<StagedSportTypeRecord> {
        val sportTypes = LinkedHashMap<Long, StagedSportTypeRecord>()
        usedSportIds.forEach { id ->
            srcSportDb.query(
                "SportTypes", arrayOf("UIName", "baseSportType"),
                "_id = ?", arrayOf(id.toString()), null, null, null
            ).use { cursor ->
                if (cursor.moveToFirst()) {
                    val name = cursor.getString(0)
                    val bSport = safeEnumValueOf(cursor.getString(1), BSportType.UNKNOWN, TAG)
                    sportTypes[id] = StagedSportTypeRecord(id, name, bSport)
                }
            }
        }
        return sportTypes.values.toList()
    }

    private fun readStagedEquipment(
        srcEquipDb: SQLiteDatabase,
        usedEquipIds: Set<Long>
    ): List<StagedEquipmentRecord> {
        val equipment = LinkedHashMap<Long, StagedEquipmentRecord>()
        usedEquipIds.forEach { id ->
            srcEquipDb.query(
                "Equipment", arrayOf("Name", "SportType"),
                "_id = ?", arrayOf(id.toString()), null, null, null
            ).use { cursor ->
                if (cursor.moveToFirst()) {
                    val name = cursor.getString(0)
                    val bSport = safeEnumValueOf(cursor.getString(1), BSportType.UNKNOWN, TAG)
                    equipment[id] = StagedEquipmentRecord(id, name, bSport)
                }
            }
        }
        return equipment.values.toList()
    }

    private fun detachAndCloseDedicatedDb(dedicatedDb: SQLiteDatabase) {
        try {
            try {
                runCatching { dedicatedDb.execSQL("DETACH DATABASE $LAPS_ATTACH_ALIAS") }
                    .onFailure { e -> Log.w(TAG, "Failed to detach $LAPS_ATTACH_ALIAS", e) }
            } finally {
                runCatching { dedicatedDb.execSQL("DETACH DATABASE $SAMPLES_ATTACH_ALIAS") }
                    .onFailure { e -> Log.w(TAG, "Failed to detach $SAMPLES_ATTACH_ALIAS", e) }
            }
        } finally {
            closeQuietly(dedicatedDb, "dedicatedDb")
        }
    }

    private fun closeQuietly(db: SQLiteDatabase?, label: String) {
        if (db == null) return
        runCatching { db.close() }
            .onFailure { e -> Log.w(TAG, "Failed to close $label", e) }
    }

    private fun validateDatabasePath(context: Context, canonicalPath: String, expectedDbName: String) {
        val file = File(canonicalPath)
        val expectedFile = runCatching { context.getDatabasePath(expectedDbName) }.getOrNull()
        val expectedParent = expectedFile?.parentFile?.canonicalPath
        if (expectedParent != null && !file.canonicalPath.startsWith(expectedParent)) {
            throw SecurityException(
                "Security violation: Database path '$canonicalPath' is not inside " +
                    "application databases directory '$expectedParent'"
            )
        }
        if (file.name != expectedDbName) {
            throw SecurityException(
                "Security violation: Database file '${file.name}' does not match expected '$expectedDbName'"
            )
        }
    }

    internal fun disambiguateBaseNameAttached(
        db: SQLiteDatabase,
        originalBaseName: String,
        timeStart: String?
    ): String {
        val epochSeconds = parseStartEpochSeconds(timeStart)
        val truncatedBase = if (originalBaseName.length > MAX_BASE_PREFIX_LENGTH) {
            originalBaseName.substring(0, MAX_BASE_PREFIX_LENGTH)
        } else {
            originalBaseName
        }
        var candidate = "${truncatedBase}_$epochSeconds"

        while (isBaseNameTakenAttached(db, candidate)) {
            val counter = importCounter.incrementAndGet()
            candidate = "${truncatedBase}_${epochSeconds}_$counter"
            if (candidate.length > MAX_CANDIDATE_NAME_LENGTH) {
                candidate = "w_${epochSeconds}_$counter"
            }
        }
        return candidate
    }

    private fun parseStartEpochSeconds(timeStart: String?): Long {
        if (timeStart.isNullOrBlank()) return System.currentTimeMillis() / MILLIS_PER_SECOND
        return try {
            val format = SimpleDateFormat(ISO_DATETIME_PATTERN, Locale.US)
            (format.parse(timeStart)?.time ?: System.currentTimeMillis()) / MILLIS_PER_SECOND
        } catch (e: ParseException) {
            Log.w(TAG, "Unparseable start time '$timeStart', falling back to current epoch seconds", e)
            System.currentTimeMillis() / MILLIS_PER_SECOND
        }
    }

    internal fun isBaseNameTakenAttached(db: SQLiteDatabase, baseName: String): Boolean {
        if (existsInTarget(db, baseName)) return true
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseName)
        val sql = "SELECT name FROM $SAMPLES_ATTACH_ALIAS.sqlite_master WHERE type='table' AND name=$tableName"
        db.rawQuery(sql, null).use {
            return it.count > 0
        }
    }

    internal fun isTrueDuplicate(summariesDb: SQLiteDatabase, fileBaseName: String, timeStart: String?): Boolean {
        if (timeStart.isNullOrBlank()) {
            return existsInTarget(summariesDb, fileBaseName)
        }
        val selection = "${WorkoutSummaries.FILE_BASE_NAME} = ? COLLATE NOCASE AND " +
            "(${WorkoutSummaries.TIME_START} = ? OR " +
            "ABS(strftime('%s', ${WorkoutSummaries.TIME_START}) - strftime('%s', ?)) <= $DUPLICATE_WINDOW_SECONDS)"
        summariesDb.query(
            WorkoutSummaries.TABLE, arrayOf(WorkoutSummaries.C_ID),
            selection, arrayOf(fileBaseName, timeStart, timeStart), null, null, null
        ).use {
            return it.count > 0
        }
    }

    private fun existsInTarget(db: SQLiteDatabase, fileBaseName: String): Boolean {
        db.query(
            WorkoutSummaries.TABLE, arrayOf(WorkoutSummaries.C_ID),
            "${WorkoutSummaries.FILE_BASE_NAME} = ? COLLATE NOCASE", arrayOf(fileBaseName),
            null, null, null
        ).use {
            return it.count > 0
        }
    }

    private fun insertSummaryWithResolution(
        db: SQLiteDatabase,
        cursor: Cursor,
        sportTypeMapping: Map<Long, Long>,
        equipmentMapping: Map<Long, Long>,
        targetBaseName: String? = null
    ): Long {
        val values = ContentValues()
        val srcEquipId = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.EQUIPMENT_ID))
        val srcSportId = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.SPORT_ID))

        for (i in 0 until cursor.columnCount) {
            val name = cursor.getColumnName(i)
            when {
                name == WorkoutSummaries.C_ID -> Unit
                name == WorkoutSummaries.SPORT_ID -> {
                    val localSportId = sportTypeMapping[srcSportId] ?: SportTypeDatabaseManager.getDefaultSportTypeId()
                    values.put(name, localSportId)
                }
                name == WorkoutSummaries.EQUIPMENT_ID -> {
                    val localEquipId = equipmentMapping[srcEquipId] ?: -1L
                    if (localEquipId == -1L) values.putNull(name) else values.put(name, localEquipId)
                }
                name == WorkoutSummaries.FILE_BASE_NAME && targetBaseName != null -> values.put(name, targetBaseName)
                else -> copyCursorField(cursor, i, name, values)
            }
        }
        return db.insertOrThrow(WorkoutSummaries.TABLE, null, values)
    }

    internal fun copyRelatedRows(
        srcDb: SQLiteDatabase,
        targetDb: SQLiteDatabase,
        table: String,
        oldId: Long,
        newId: Long
    ) {
        require(newId > 0L) { "Valid newWorkoutId (> 0) required: $newId" }
        val allowedColumns = if (table == WorkoutSummaries.TABLE_EXTREMA_VALUES) {
            ALLOWED_EXTREMA_COLUMNS
        } else {
            ALLOWED_ACCUMULATED_COLUMNS
        }

        srcDb.query(
            table,
            null,
            "${WorkoutSummaries.WORKOUT_ID} = ?",
            arrayOf(oldId.toString()),
            null,
            null,
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val values = buildFilteredRowValues(
                    cursor = cursor,
                    table = table,
                    idCol = WorkoutSummaries.C_ID,
                    workoutIdCol = WorkoutSummaries.WORKOUT_ID,
                    newId = newId,
                    allowedColumns = allowedColumns
                )
                insertRelatedRow(targetDb, table, values, newId)
            }
        }
    }

    private fun insertRelatedRow(
        targetDb: SQLiteDatabase,
        table: String,
        values: ContentValues,
        newId: Long
    ) {
        if (table == WorkoutSummaries.TABLE_EXTREMA_VALUES) {
            val rowId = targetDb.insertWithOnConflict(table, null, values, SQLiteDatabase.CONFLICT_REPLACE)
            if (rowId == -1L) {
                throw SQLiteException("Failed to upsert extrema row for workout $newId")
            }
        } else {
            targetDb.insertOrThrow(table, null, values)
        }
    }

    internal fun copyLinkedRaceResultRow(
        srcDb: SQLiteDatabase,
        targetDb: SQLiteDatabase,
        oldId: Long,
        newId: Long,
        sportTypeMapping: Map<Long, Long>
    ) {
        StandaloneRaceImportStore.copyLinkedRaceResultRow(srcDb, targetDb, oldId, newId, sportTypeMapping)
    }

    internal fun copyStandaloneRaceResultRows(
        srcDb: SQLiteDatabase,
        targetDb: SQLiteDatabase,
        sportTypeMapping: Map<Long, Long>
    ): Int = StandaloneRaceImportStore.copyStandaloneRaceResultRows(srcDb, targetDb, sportTypeMapping)

    internal fun copyWorkoutPauses(
        srcDb: SQLiteDatabase,
        targetDb: SQLiteDatabase,
        oldId: Long,
        newId: Long
    ) {
        require(newId > 0L) { "Valid newWorkoutId (> 0) required: $newId" }
        val hasTable = srcDb.rawQuery(
            "SELECT 1 FROM sqlite_master WHERE type='table' AND name=?",
            arrayOf(WorkoutPauseSchema.TABLE)
        ).use { it.moveToFirst() }
        if (!hasTable) return

        srcDb.query(
            WorkoutPauseSchema.TABLE, null, "${WorkoutPauseSchema.WORKOUT_ID} = ?",
            arrayOf(oldId.toString()), null, null, null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val values = buildFilteredRowValues(
                    cursor = cursor,
                    table = WorkoutPauseSchema.TABLE,
                    idCol = WorkoutPauseSchema.C_ID,
                    workoutIdCol = WorkoutPauseSchema.WORKOUT_ID,
                    newId = newId,
                    allowedColumns = ALLOWED_WORKOUT_PAUSES_COLUMNS
                )
                targetDb.insertOrThrow(WorkoutPauseSchema.TABLE, null, values)
            }
        }
    }

    internal fun copyLapsAttached(srcDb: SQLiteDatabase, targetDb: SQLiteDatabase, oldId: Long, newId: Long) {
        require(newId > 0L) { "Valid newWorkoutId (> 0) required: $newId" }
        srcDb.query(
            Laps.TABLE, null, "${Laps.WORKOUT_ID} = ?",
            arrayOf(oldId.toString()), null, null, null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val values = buildFilteredRowValues(
                    cursor = cursor,
                    table = Laps.TABLE,
                    idCol = Laps.C_ID,
                    workoutIdCol = Laps.WORKOUT_ID,
                    newId = newId,
                    allowedColumns = ALLOWED_LAPS_COLUMNS
                )
                targetDb.insertOrThrow("$LAPS_ATTACH_ALIAS.${Laps.TABLE}", null, values)
            }
        }
    }

    internal fun copySamplesTableAttached(
        srcDb: SQLiteDatabase,
        targetDb: SQLiteDatabase,
        srcBaseName: String,
        targetBaseName: String = srcBaseName
    ) {
        val srcTableName = WorkoutSamplesDatabaseManager.getTableName(srcBaseName)
        val targetTableName = "$SAMPLES_ATTACH_ALIAS.${WorkoutSamplesDatabaseManager.getTableName(targetBaseName)}"
        val columnInfos = SqliteSchemaUtils.getTableColumnInfos(srcDb, srcTableName)
        if (columnInfos.isEmpty()) return

        val columnNames = columnInfos.map { it.name }.toSet()
        val columnDefs = columnInfos.map { buildSanitizedColumnDef(it) }
        val ddl = "CREATE TABLE IF NOT EXISTS $targetTableName (${columnDefs.joinToString(", ")})"
        targetDb.execSQL(ddl)

        copySamplesRows(srcDb, targetDb, srcTableName, targetTableName, columnNames)
    }

    private fun buildSanitizedColumnDef(colInfo: SqliteSchemaUtils.ColumnInfo): String {
        val rawType = colInfo.type.trim().uppercase(Locale.ROOT).ifEmpty { "TEXT" }
        val colType = if (ALLOWED_SAMPLE_COLUMN_TYPES.contains(rawType)) rawType else "TEXT"
        val escapedColName = colInfo.name.replace("\"", "\"\"")
        val defBuilder = StringBuilder("\"$escapedColName\" $colType")
        if (colInfo.isPrimaryKey) defBuilder.append(" PRIMARY KEY")
        if (colInfo.notNull) defBuilder.append(" NOT NULL")
        colInfo.defaultValue?.let { dfltVal ->
            defBuilder.append(" DEFAULT ${sanitizeDefaultLiteral(dfltVal)}")
        }
        return defBuilder.toString()
    }

    private fun sanitizeDefaultLiteral(dfltVal: String): String = when {
        NUMERIC_DEFAULT_REGEX.matches(dfltVal) -> dfltVal
        dfltVal.equals("CURRENT_TIMESTAMP", ignoreCase = true) -> "CURRENT_TIMESTAMP"
        dfltVal.equals("NULL", ignoreCase = true) -> "NULL"
        else -> {
            val unquoted = if (dfltVal.startsWith("'") && dfltVal.endsWith("'") && dfltVal.length >= 2) {
                dfltVal.substring(1, dfltVal.length - 1).replace("''", "'")
            } else {
                dfltVal
            }
            "'" + unquoted.replace("'", "''") + "'"
        }
    }

    private fun copySamplesRows(
        srcDb: SQLiteDatabase,
        targetDb: SQLiteDatabase,
        srcTableName: String,
        targetTableName: String,
        allowedColumns: Set<String>
    ) {
        srcDb.query(srcTableName, null, null, null, null, null, null).use { cursor ->
            while (cursor.moveToNext()) {
                val values = buildSampleRowValues(cursor, allowedColumns)
                targetDb.insertOrThrow(targetTableName, null, values)
            }
        }
    }

    private fun buildSampleRowValues(cursor: Cursor, allowedColumns: Set<String>): ContentValues {
        val values = ContentValues()
        for (i in 0 until cursor.columnCount) {
            val name = cursor.getColumnName(i)
            if (allowedColumns.contains(name)) {
                copyCursorField(cursor, i, name, values)
            }
        }
        return values
    }

    @Suppress("LongParameterList")
    private fun buildFilteredRowValues(
        cursor: Cursor,
        table: String,
        idCol: String,
        workoutIdCol: String,
        newId: Long,
        allowedColumns: Set<String>
    ): ContentValues {
        val values = ContentValues()
        values.put(workoutIdCol, newId)
        for (i in 0 until cursor.columnCount) {
            val name = cursor.getColumnName(i)
            when {
                name == idCol || name == workoutIdCol -> Unit
                !allowedColumns.contains(name) -> {
                    Log.w(
                        TAG,
                        "Schema evolution notice: Discarding unrecognized source column '$name' in table '$table'."
                    )
                }
                else -> copyCursorField(cursor, i, name, values)
            }
        }
        return values
    }

    private fun copyCursorField(cursor: Cursor, index: Int, name: String, values: ContentValues) {
        when (cursor.getType(index)) {
            Cursor.FIELD_TYPE_INTEGER -> values.put(name, cursor.getLong(index))
            Cursor.FIELD_TYPE_FLOAT -> values.put(name, cursor.getDouble(index))
            Cursor.FIELD_TYPE_STRING -> values.put(name, cursor.getString(index))
            Cursor.FIELD_TYPE_BLOB -> values.put(name, cursor.getBlob(index))
            Cursor.FIELD_TYPE_NULL -> values.putNull(name)
        }
    }
}
