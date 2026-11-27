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
import com.atrainingtracker.trainingtracker.database.WorkoutSource
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.exporter.db.StravaUploadDbHelper
import com.atrainingtracker.trainingtracker.repositories.WorkoutSensorMergeRepository
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Thread-safe in-memory snapshot of existing workout identifiers and source provenance
 * (`REQ-MIG-050.1`, `REQ-MIG-063.1`).
 *
 * Pre-loaded before executing bulk import batches (Strava export ZIPs, local SAF multi-file imports,
 * Dropbox/Google Drive cloud recovery, incremental auto-import) to enable zero-I/O O(1) upstream
 * fast-skipping for identical-format duplicates while allowing cross-format duplicates (e.g., `.fit`
 * over stored `TCX`/`GPX`/`TRACKED`) through for missing-sensor merge evaluation.
 */
class ExistingWorkoutsSnapshot(
    initialBaseNames: Set<String> = emptySet(),
    initialStravaIds: Set<String> = emptySet(),
    initialBaseNameSources: Map<String, WorkoutSource> = emptyMap(),
    initialStravaIdSources: Map<String, WorkoutSource> = emptyMap()
) {
    private val baseNames: MutableSet<String> = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    private val stravaIds: MutableSet<String> = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    private val baseNameSources: ConcurrentHashMap<String, WorkoutSource> = ConcurrentHashMap()
    private val stravaIdSources: ConcurrentHashMap<String, WorkoutSource> = ConcurrentHashMap()

    init {
        initialBaseNames.forEach { name ->
            if (name.isNotBlank()) {
                baseNames.add(normalizeBaseName(name))
            }
        }
        initialBaseNameSources.forEach { (name, source) ->
            if (name.isNotBlank()) {
                val norm = normalizeBaseName(name)
                baseNames.add(norm)
                baseNameSources[norm] = source
            }
        }
        initialStravaIds.forEach { id ->
            if (id.isNotBlank()) {
                stravaIds.add(id.trim())
            }
        }
        initialStravaIdSources.forEach { (id, source) ->
            if (id.isNotBlank()) {
                val trimmed = id.trim()
                stravaIds.add(trimmed)
                stravaIdSources[trimmed] = source
            }
        }
    }

    /**
     * Checks if a workout with the given [baseFileName] already exists in the snapshot (case-insensitive).
     */
    fun containsFileBaseName(baseFileName: String?): Boolean {
        if (baseFileName.isNullOrBlank()) return false
        return baseNames.contains(normalizeBaseName(baseFileName))
    }

    /**
     * Checks if a Strava activity with the given [activityId] already exists in the snapshot.
     */
    fun containsStravaActivityId(activityId: String?): Boolean {
        if (activityId.isNullOrBlank()) return false
        return stravaIds.contains(activityId.trim())
    }

    /**
     * Checks whether a workout is already recorded in the snapshot by base name or Strava activity ID.
     */
    fun isDuplicate(baseFileName: String?, stravaActivityId: String? = null): Boolean {
        if (containsFileBaseName(baseFileName)) return true
        if (containsStravaActivityId(stravaActivityId)) return true
        return false
    }

    /**
     * Format-aware O(1) bulk fast-skip check (`REQ-MIG-063.1`).
     *
     * Returns `true` ONLY when the matching existing workout was stored with the exact same
     * [WorkoutSource] as [incomingSource] (or when the snapshot was constructed via the legacy
     * sourceless constructor in unit tests). Cross-format duplicates (e.g., incoming [WorkoutSource.FIT]
     * over stored [WorkoutSource.TCX]/[WorkoutSource.GPX]/[WorkoutSource.TRACKED]) return `false`
     * so they proceed to `WorkoutSensorMergeEngine`.
     */
    fun canFastSkip(
        baseFileName: String?,
        incomingSource: WorkoutSource?,
        stravaActivityId: String? = null
    ): Boolean {
        if (!baseFileName.isNullOrBlank()) {
            val norm = normalizeBaseName(baseFileName)
            if (baseNames.contains(norm)) {
                val storedSource = baseNameSources[norm]
                if (storedSource == null) {
                    return true
                }
                if (incomingSource != null && storedSource == incomingSource) {
                    return true
                }
            }
        }
        if (!stravaActivityId.isNullOrBlank()) {
            val trimmed = stravaActivityId.trim()
            if (stravaIds.contains(trimmed)) {
                val storedSource = stravaIdSources[trimmed]
                if (storedSource == null) {
                    return true
                }
                if (incomingSource != null && storedSource == incomingSource) {
                    return true
                }
            }
        }
        return false
    }

    /**
     * Registers a newly imported or merged workout's identifiers and optional source provenance.
     */
    fun register(
        baseFileName: String?,
        stravaActivityId: String? = null,
        source: WorkoutSource? = null
    ) {
        if (!baseFileName.isNullOrBlank()) {
            val norm = normalizeBaseName(baseFileName)
            baseNames.add(norm)
            if (source != null) {
                baseNameSources[norm] = source
            }
        }
        if (!stravaActivityId.isNullOrBlank()) {
            val trimmed = stravaActivityId.trim()
            stravaIds.add(trimmed)
            if (source != null) {
                stravaIdSources[trimmed] = source
            }
        }
    }

    val totalBaseNames: Int
        get() = baseNames.size

    val totalStravaIds: Int
        get() = stravaIds.size

    companion object {
        fun normalizeBaseName(name: String): String = name.trim().lowercase(Locale.ROOT)

        /**
         * Factory method to load a format-aware [ExistingWorkoutsSnapshot] from persistence in a
         * single pass (`REQ-MIG-050.1`, `REQ-MIG-063.1`).
         */
        fun create(context: Context): ExistingWorkoutsSnapshot {
            return try {
                val mergeRepo = WorkoutSensorMergeRepository.getInstance(context)
                val baseNameSources = mergeRepo.loadBaseNameSources()
                val fallbackBaseNames = if (baseNameSources.isEmpty()) {
                    try {
                        WorkoutSummariesDatabaseManager.getInstance(context).allFileBaseNames
                    } catch (_: Throwable) {
                        emptySet()
                    }
                } else {
                    baseNameSources.keys
                }
                val stravaIdSources = try {
                    mergeRepo.loadStravaActivitySources(baseNameSources)
                } catch (_: Throwable) {
                    emptyMap()
                }
                val stravaIds = try {
                    StravaUploadDbHelper.getInstance(context).allActivityIds
                } catch (_: Throwable) {
                    stravaIdSources.keys
                }
                ExistingWorkoutsSnapshot(
                    initialBaseNames = fallbackBaseNames,
                    initialStravaIds = stravaIds,
                    initialBaseNameSources = baseNameSources,
                    initialStravaIdSources = stravaIdSources
                )
            } catch (_: Throwable) {
                val summaryDb = WorkoutSummariesDatabaseManager.getInstance(context)
                val stravaDb = StravaUploadDbHelper.getInstance(context)
                create(summaryDb, stravaDb)
            }
        }

        fun create(
            summaryDb: WorkoutSummariesDatabaseManager,
            stravaDb: StravaUploadDbHelper
        ): ExistingWorkoutsSnapshot {
            val baseNames = summaryDb.allFileBaseNames
            val stravaIds = stravaDb.allActivityIds
            return ExistingWorkoutsSnapshot(baseNames, stravaIds)
        }
    }
}
