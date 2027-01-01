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
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries

/**
 * Raw persistence-layer snapshot of orphaned tables and child rows across `WorkoutSummaries.db`,
 * `WorkoutSamples.db`, and `Laps.db` (`REQ-MIG-043.3`, `REQ-ARC-013.2`).
 */
data class OrphanScanSnapshot(
    val unreferencedSampleTables: List<String>,
    val orphanExtremaRows: Int,
    val orphanAccumulatedSensorsRows: Int,
    val orphanLapRows: Int
)

/**
 * Persistence-layer summary of purged orphan tables and child rows (`REQ-MIG-043.3`, `REQ-ARC-013.2`).
 */
data class OrphanPurgeSnapshot(
    val droppedSampleTables: List<String>,
    val deletedExtremaRows: Int,
    val deletedAccumulatedRows: Int,
    val deletedLapRows: Int
)

/**
 * Encapsulates direct SQLite inspection and cleanup of orphan tables and rows across
 * `WorkoutSummariesDatabaseManager`, `WorkoutSamplesDatabaseManager`, and `LapsDatabaseManager`
 * so `migration.OrphanDataDiagnosticHelper` remains free of raw `*DatabaseManager` / `.database`
 * access (`§2.5`, `REQ-ARC-013.2`).
 */
object OrphanDataStore {
    private const val TAG = "OrphanDataStore"
    private const val USER_TABLES_SQL =
        "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'android_%' AND name NOT LIKE 'sqlite_%'"

    fun scanForOrphans(context: Context): OrphanScanSnapshot {
        val summariesDb = WorkoutSummariesDatabaseManager.getInstance(context).database
        val samplesDb = WorkoutSamplesDatabaseManager.getInstance(context).database
        val lapsDb = LapsDatabaseManager.getInstance(context).database

        val (existingWorkoutIds, existingBaseNames) = loadValidSummaryKeys(summariesDb)
        val unreferencedTables = findUnreferencedSampleTables(samplesDb, existingBaseNames)
        val orphanExtrema = countOrphanRows(
            summariesDb,
            WorkoutSummaries.TABLE_EXTREMA_VALUES,
            WorkoutSummaries.WORKOUT_ID,
            existingWorkoutIds
        )
        val orphanAccumulated = countOrphanRows(
            summariesDb,
            WorkoutSummaries.TABLE_ACCUMULATED_SENSORS,
            WorkoutSummaries.WORKOUT_ID,
            existingWorkoutIds
        )
        val orphanLaps = countOrphanRows(
            lapsDb,
            LapsDatabaseManager.Laps.TABLE,
            LapsDatabaseManager.Laps.WORKOUT_ID,
            existingWorkoutIds
        )

        return OrphanScanSnapshot(
            unreferencedSampleTables = unreferencedTables,
            orphanExtremaRows = orphanExtrema,
            orphanAccumulatedSensorsRows = orphanAccumulated,
            orphanLapRows = orphanLaps
        )
    }

    fun purgeOrphans(context: Context): OrphanPurgeSnapshot {
        val summariesDbManager = WorkoutSummariesDatabaseManager.getInstance(context)
        val samplesDbManager = WorkoutSamplesDatabaseManager.getInstance(context)
        val lapsDbManager = LapsDatabaseManager.getInstance(context)

        val scan = scanForOrphans(context)
        val droppedTables = dropUnreferencedSampleTables(samplesDbManager, scan.unreferencedSampleTables)
        val existingWorkoutIds = loadValidSummaryIds(summariesDbManager.database)

        val summaryWhere = buildNotInWhereClause(WorkoutSummaries.WORKOUT_ID, existingWorkoutIds)
        val deletedExtrema = summariesDbManager.database.delete(
            WorkoutSummaries.TABLE_EXTREMA_VALUES,
            summaryWhere,
            null
        )
        val deletedAccumulated = summariesDbManager.database.delete(
            WorkoutSummaries.TABLE_ACCUMULATED_SENSORS,
            summaryWhere,
            null
        )
        val lapsWhere = buildNotInWhereClause(LapsDatabaseManager.Laps.WORKOUT_ID, existingWorkoutIds)
        val deletedLaps = lapsDbManager.database.delete(
            LapsDatabaseManager.Laps.TABLE,
            lapsWhere,
            null
        )

        Log.i(
            TAG,
            "Purged ${droppedTables.size} sample tables, $deletedExtrema extrema rows, " +
                "$deletedAccumulated accumulated rows, $deletedLaps lap rows."
        )
        return OrphanPurgeSnapshot(
            droppedSampleTables = droppedTables,
            deletedExtremaRows = deletedExtrema,
            deletedAccumulatedRows = deletedAccumulated,
            deletedLapRows = deletedLaps
        )
    }

    private fun loadValidSummaryKeys(summariesDb: SQLiteDatabase): Pair<Set<Long>, Set<String>> {
        val workoutIds = mutableSetOf<Long>()
        val baseNames = mutableSetOf<String>()
        summariesDb.query(
            WorkoutSummaries.TABLE,
            arrayOf(WorkoutSummaries.C_ID, WorkoutSummaries.FILE_BASE_NAME),
            null,
            null,
            null,
            null,
            null
        ).use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.C_ID)
            val baseNameIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.FILE_BASE_NAME)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idIdx)
                val baseName = cursor.getString(baseNameIdx)
                if (id > 0L) workoutIds.add(id)
                if (!baseName.isNullOrBlank()) baseNames.add(baseName.lowercase())
            }
        }
        return workoutIds to baseNames
    }

    private fun loadValidSummaryIds(summariesDb: SQLiteDatabase): Set<Long> {
        val workoutIds = mutableSetOf<Long>()
        summariesDb.query(
            WorkoutSummaries.TABLE,
            arrayOf(WorkoutSummaries.C_ID),
            null,
            null,
            null,
            null,
            null
        ).use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.C_ID)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idIdx)
                if (id > 0L) workoutIds.add(id)
            }
        }
        return workoutIds
    }

    private fun findUnreferencedSampleTables(
        samplesDb: SQLiteDatabase,
        existingBaseNames: Set<String>
    ): List<String> {
        val unreferencedTables = mutableListOf<String>()
        samplesDb.rawQuery(USER_TABLES_SQL, null).use { cursor ->
            while (cursor.moveToNext()) {
                val tableName = cursor.getString(0) ?: continue
                val cleanName = tableName.removeSurrounding("\"").replace("\"\"", "\"")
                val isSystemTable = cleanName.startsWith("android_", ignoreCase = true) ||
                    cleanName.startsWith("sqlite_", ignoreCase = true)
                if (!isSystemTable && !existingBaseNames.contains(cleanName.lowercase())) {
                    unreferencedTables.add(tableName)
                }
            }
        }
        return unreferencedTables
    }

    private fun countOrphanRows(
        db: SQLiteDatabase,
        table: String,
        workoutIdColumn: String,
        existingWorkoutIds: Set<Long>
    ): Int {
        var orphanCount = 0
        db.query(table, arrayOf(workoutIdColumn), null, null, null, null, null).use { cursor ->
            val wIdIdx = cursor.getColumnIndexOrThrow(workoutIdColumn)
            while (cursor.moveToNext()) {
                val workoutId = cursor.getLong(wIdIdx)
                if (workoutId <= 0L || !existingWorkoutIds.contains(workoutId)) {
                    orphanCount++
                }
            }
        }
        return orphanCount
    }

    private fun dropUnreferencedSampleTables(
        samplesDbManager: WorkoutSamplesDatabaseManager,
        unreferencedSampleTables: List<String>
    ): List<String> {
        val droppedTables = mutableListOf<String>()
        for (table in unreferencedSampleTables) {
            val safeTable = if (table.startsWith("\"") && table.endsWith("\"")) table else "\"$table\""
            samplesDbManager.database.execSQL("DROP TABLE IF EXISTS $safeTable")
            samplesDbManager.invalidateTableColumnsCache(safeTable)
            droppedTables.add(table)
        }
        return droppedTables
    }

    private fun buildNotInWhereClause(workoutIdColumn: String, existingWorkoutIds: Set<Long>): String =
        if (existingWorkoutIds.isEmpty()) {
            "1 = 1"
        } else {
            "$workoutIdColumn NOT IN (${existingWorkoutIds.joinToString(", ")})"
        }
}
