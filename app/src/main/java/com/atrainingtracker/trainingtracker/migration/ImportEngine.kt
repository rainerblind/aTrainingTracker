/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.atrainingtracker.trainingtracker.migration

import android.content.Context
import android.database.sqlite.SQLiteDatabaseLockedException
import android.util.Log
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.DatabaseBackfillManager
import com.atrainingtracker.trainingtracker.database.IncrementalBackupImportStore
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.monetization.ProFeatureManager
import com.atrainingtracker.trainingtracker.repositories.WorkoutRepository
import java.io.File

/**
 * Handles incremental merging of workouts from an .attbackup archive.
 * Coordinates archive extraction, staging boundary validation, backup locking, delegated atomic
 * cross-database SQLite ATTACH merging via [IncrementalBackupImportStore], and post-merge cluster,
 * backfill, and Pioneer entitlement reconciliation (`REQ-MIG-043`, `REQ-ARC-013.2`).
 */
object ImportEngine {
    private const val TAG = "ImportEngine"

    interface ProgressListener {
        fun onProgress(current: Int, total: Int, name: String)
        fun onStatus(message: String)
    }

    data class SportTypeInfo(
        val id: Long,
        val name: String,
        val bSportType: BSportType
    )

    data class EquipmentInfo(
        val id: Long,
        val name: String,
        val bSportType: BSportType
    )

    data class AnalysisResult(
        val sportTypes: List<SportTypeInfo>,
        val equipment: List<EquipmentInfo>
    )

    /**
     * Analyzes the backup file to find all unique sport types and equipment used in the workouts,
     * cleaning up its temporary extraction directory upon return.
     */
    fun analyzeBackup(context: Context, backupFile: File): AnalysisResult {
        val tempDir = File(context.cacheDir, "import_analysis")
        return try {
            analyzeBackupToStaging(context, backupFile, tempDir)
        } finally {
            if (tempDir.exists()) {
                tempDir.deleteRecursively()
            }
        }
    }

    /**
     * Unpacks [backupFile] once via [SecureZipExtractor] into [stagedDir] and analyzes all unique
     * sport types and equipment (`REQ-MIG-061.5`).
     *
     * When analysis succeeds with non-empty [AnalysisResult.sportTypes], [stagedDir] is retained so
     * [performIncrementalImportFromStaging] can import directly without re-unzipping. On any
     * security violation, error, or empty analysis, [stagedDir] is purged immediately.
     */
    @Suppress("TooGenericExceptionCaught")
    fun analyzeBackupToStaging(
        context: Context,
        backupFile: File,
        stagedDir: File
    ): AnalysisResult {
        var result = AnalysisResult(emptyList(), emptyList())
        var keepStaging = false
        try {
            if (stagedDir.exists()) stagedDir.deleteRecursively()
            stagedDir.mkdirs()

            unzipBackup(backupFile, stagedDir)

            val metadata = IncrementalBackupImportStore.readStagedBackupMetadata(stagedDir)
            val sportTypes = metadata.sportTypes.map { SportTypeInfo(it.id, it.name, it.bSportType) }
            val equipment = metadata.equipment.map { EquipmentInfo(it.id, it.name, it.bSportType) }
            result = AnalysisResult(sportTypes, equipment)
            keepStaging = sportTypes.isNotEmpty()
        } catch (e: SecurityException) {
            Log.e(TAG, "Security violation in analyzeBackup", e)
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Analysis failed", e)
        } finally {
            if (!keepStaging && stagedDir.exists()) {
                stagedDir.deleteRecursively()
            }
        }
        return result
    }

    /**
     * Checks whether [stagedDir] contains the required extracted SQLite database files for
     * incremental import reuse (`REQ-MIG-061.5`).
     */
    fun hasRequiredStagedDatabases(stagedDir: File): Boolean {
        val dbDir = File(stagedDir, "databases")
        return File(dbDir, "WorkoutSummaries.db").isFile &&
            File(dbDir, "WorkoutSamples.db").isFile &&
            File(dbDir, "Laps.db").isFile
    }

    /**
     * Performs incremental import directly from a previously analyzed & validated [stagedDir]
     * without re-copying or re-unzipping the `.attbackup` archive (`REQ-MIG-061.5`, `REQ-MIG-043`).
     *
     * Closes all source SQLite handles before unconditionally deleting [stagedDir] in `finally`.
     */
    @Suppress("TooGenericExceptionCaught")
    fun performIncrementalImportFromStaging(
        context: Context,
        stagedDir: File,
        sportTypeMapping: Map<Long, Long>,
        equipmentMapping: Map<Long, Long>,
        listener: ProgressListener? = null
    ): Int {
        Log.i(TAG, "Starting incremental import from staged dir ${stagedDir.absolutePath}")
        val cacheRoot = context.cacheDir.toPath().toAbsolutePath().normalize()
        val stagedPath = stagedDir.toPath().toAbsolutePath().normalize()
        if (!stagedPath.startsWith(cacheRoot) || stagedPath == cacheRoot) {
            throw SecurityException("Staged backup directory escapes application cache boundary: ${stagedDir.absolutePath}")
        }

        val backupLock = BackupManager.acquireLock(context)
            ?: throw SQLiteDatabaseLockedException("Database locked by concurrent operation")

        return try {
            DatabaseConnectionManager.checkpointAll(context)
            importFromUnpackedDir(context, stagedDir, sportTypeMapping, equipmentMapping, listener)
        } catch (e: Exception) {
            Log.e(TAG, "Import from staging failed", e)
            0
        } finally {
            if (stagedDir.exists()) {
                stagedDir.deleteRecursively()
            }
            backupLock.close()
        }
    }

    /**
     * Performs incremental import from an .attbackup file.
     * Enforces single cross-database transaction via SQLite ATTACH (REQ-MIG-043.1).
     *
     * @throws android.database.sqlite.SQLiteException If SQLite execution or constraint fails during import.
     * @throws InterruptedException If the import operation is cancelled or interrupted.
     * @throws SecurityException If database path verification fails.
     */
    @Suppress("TooGenericExceptionCaught")
    fun performIncrementalImport(
        context: Context,
        backupFile: File,
        sportTypeMapping: Map<Long, Long>,
        equipmentMapping: Map<Long, Long>,
        listener: ProgressListener? = null
    ): Int {
        Log.i(TAG, "Starting incremental import from ${backupFile.absolutePath}")

        val backupLock = BackupManager.acquireLock(context)
            ?: throw SQLiteDatabaseLockedException("Database locked by concurrent operation")

        val tempDir = File(context.cacheDir, "import_temp")
        return try {
            DatabaseConnectionManager.checkpointAll(context)

            listener?.onStatus("Unpacking backup...")
            if (tempDir.exists()) tempDir.deleteRecursively()
            tempDir.mkdirs()

            unzipBackup(backupFile, tempDir)

            importFromUnpackedDir(context, tempDir, sportTypeMapping, equipmentMapping, listener)
        } catch (e: Exception) {
            Log.e(TAG, "Import failed", e)
            0
        } finally {
            if (tempDir.exists()) {
                tempDir.deleteRecursively()
            }
            backupLock.close()
        }
    }

    private fun importFromUnpackedDir(
        context: Context,
        tempDir: File,
        sportTypeMapping: Map<Long, Long>,
        equipmentMapping: Map<Long, Long>,
        listener: ProgressListener?
    ): Int {
        val importedCount = IncrementalBackupImportStore.mergeFromUnpackedDir(
            context = context,
            unpackedDir = tempDir,
            sportTypeMapping = sportTypeMapping,
            equipmentMapping = equipmentMapping,
            onStatus = { message -> listener?.onStatus(message) },
            onProgress = { current, total, name -> listener?.onProgress(current, total, name) }
        )

        if (importedCount > 0) {
            reconcileAfterIncrementalImport(context, listener)
        }

        Log.i(TAG, "Import finished. Imported $importedCount new workouts.")
        return importedCount
    }

    @Suppress("TooGenericExceptionCaught")
    private fun reconcileAfterIncrementalImport(context: Context, listener: ProgressListener?) {
        listener?.onStatus("Updating workout clusters...")
        WorkoutClusterEngine.getInstance(context).migrateHistory(context)
        // REQ-DAT-052.4 (ATT-9720): Backfill missing POWER_PEAK_* rows immediately in-session
        DatabaseBackfillManager.backfillHistoricalPowerPeaksAfterIncrementalImport(context) {
            try {
                WorkoutRepository.getInstance(context).notifyHistoricalPowerBenchmarksUpdated()
            } catch (e: Exception) {
                Log.w(TAG, "Failed to notify WorkoutRepository after incremental power peak backfill", e)
            }
        }
        // REQ-DAT-053.7 (ATT-10641): Evaluate imported workouts for Tier 1 hard power outliers in-session
        DatabaseBackfillManager.backfillHistoricalPowerOutliersAfterIncrementalImport(context) { excludedIds ->
            try {
                WorkoutRepository.getInstance(context).onHistoricalPowerOutliersExcluded(excludedIds)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to notify WorkoutRepository after incremental power outlier backfill", e)
            }
        }
        // REQ-MIG-073.3 (ATT-10735): Normalize legacy non-zero initial distance offsets in-session
        DatabaseBackfillManager.backfillHistoricalDistanceOffsetsAfterIncrementalImport(context) { repairedIds ->
            try {
                val repo = WorkoutRepository.getInstance(context)
                repairedIds.forEach { workoutId -> repo.refreshWorkout(workoutId) }
            } catch (e: Exception) {
                Log.w(TAG, "Failed notifying WorkoutRepository after distance backfill", e)
            }
        }
        // REQ-SET-085.10 (ATT-11052): Reconcile Pioneer eligibility in-session strictly after dedicatedDb.close()
        ProFeatureManager.notifyWorkoutPersisted(context)
    }

    private fun unzipBackup(backupFile: File, destDir: File) {
        SecureZipExtractor.extractBackupArchive(backupFile, destDir)
    }
}
