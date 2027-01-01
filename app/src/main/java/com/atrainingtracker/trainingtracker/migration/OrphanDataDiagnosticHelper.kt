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

package com.atrainingtracker.trainingtracker.migration

import android.content.Context
import android.util.Log
import com.atrainingtracker.trainingtracker.database.OrphanDataStore

/**
 * Non-destructive diagnostic utility to inspect and report orphaned database tables and rows
 * (`REQ-MIG-043.3`, `REQ-ARC-013.2`).
 *
 * Delegates all SQLite persistence inspection and cleanup strictly through [OrphanDataStore].
 */
object OrphanDataDiagnosticHelper {
    private const val TAG = "OrphanDiagnosticHelper"

    data class OrphanReport(
        val unreferencedSampleTables: List<String>,
        val orphanExtremaRows: Int,
        val orphanAccumulatedSensorsRows: Int,
        val orphanLapRows: Int
    ) {
        val hasOrphans: Boolean
            get() = unreferencedSampleTables.isNotEmpty() ||
                orphanExtremaRows > 0 ||
                orphanAccumulatedSensorsRows > 0 ||
                orphanLapRows > 0
    }

    data class OrphanPurgeResult(
        val droppedSampleTables: List<String>,
        val deletedExtremaRows: Int,
        val deletedAccumulatedRows: Int,
        val deletedLapRows: Int
    )

    /**
     * Executes a non-destructive scan across WorkoutSamples.db, WorkoutSummaries.db, and Laps.db.
     * Logs diagnostic findings and returns an [OrphanReport].
     */
    fun scanForOrphans(context: Context): OrphanReport {
        val snapshot = OrphanDataStore.scanForOrphans(context)
        val report = OrphanReport(
            unreferencedSampleTables = snapshot.unreferencedSampleTables,
            orphanExtremaRows = snapshot.orphanExtremaRows,
            orphanAccumulatedSensorsRows = snapshot.orphanAccumulatedSensorsRows,
            orphanLapRows = snapshot.orphanLapRows
        )

        if (report.hasOrphans) {
            Log.w(
                TAG,
                "Diagnostic Orphan Report: ${report.unreferencedSampleTables.size} unreferenced sample tables, " +
                    "${report.orphanExtremaRows} orphan extrema rows, " +
                    "${report.orphanAccumulatedSensorsRows} orphan accumulated sensor rows, " +
                    "${report.orphanLapRows} orphan lap rows."
            )
        } else {
            Log.i(TAG, "Diagnostic Orphan Report: Clean database state, zero orphans found.")
        }

        return report
    }

    fun findOrphanRecords(context: Context): OrphanReport = scanForOrphans(context)

    fun purgeOrphanRecords(context: Context): OrphanPurgeResult = purgeOrphans(context)

    /**
     * Purges orphaned child rows and unreferenced sample tables across all three databases.
     */
    fun purgeOrphans(context: Context): OrphanPurgeResult {
        val purged = OrphanDataStore.purgeOrphans(context)
        Log.i(
            TAG,
            "Purged ${purged.droppedSampleTables.size} sample tables, ${purged.deletedExtremaRows} extrema rows, " +
                "${purged.deletedAccumulatedRows} accumulated rows, ${purged.deletedLapRows} lap rows."
        )
        return OrphanPurgeResult(
            droppedSampleTables = purged.droppedSampleTables,
            deletedExtremaRows = purged.deletedExtremaRows,
            deletedAccumulatedRows = purged.deletedAccumulatedRows,
            deletedLapRows = purged.deletedLapRows
        )
    }
}
