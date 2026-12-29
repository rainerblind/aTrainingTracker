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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.trainingtracker.database

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.banalservice.sensor.SensorValueType
import com.atrainingtracker.database.SqliteSchemaUtils
import java.lang.ref.WeakReference
import java.util.TreeSet
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentSkipListSet

/**
 * Thread-safe per-table column cache for `WorkoutSamples.db` (`REQ-DAT-054`, `ATT-10720`).
 *
 * Tracks known column names in memory starting at `createNewTable()` (or lazily hydrated via
 * `PRAGMA table_info` after crash-recovery resume) so 1-Hz inserts proactively issue missing
 * `ALTER TABLE ADD COLUMN` statements before `insertOrThrow()`, eliminating repeated native
 * `E/SQLiteLog` missing-column errors on workout start.
 */
class WorkoutSamplesColumnCache {

    private val tableColumns = ConcurrentHashMap<String, ConcurrentSkipListSet<String>>()
    @Volatile
    private var boundDbRef: WeakReference<SQLiteDatabase>? = null
    private val lock = Any()

    /**
     * Seeds the cache for a freshly created workout samples table with base columns and [sensorTypes].
     */
    fun onTableCreated(db: SQLiteDatabase, tableName: String, sensorTypes: Collection<SensorType>) {
        val key = SqliteSchemaUtils.normalizeTableKey(tableName)
        val columns = ConcurrentSkipListSet<String>(String.CASE_INSENSITIVE_ORDER).apply {
            add(WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.C_ID)
            add(WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.TIME)
            for (sensorType in sensorTypes) {
                add(sensorType.name)
            }
        }
        synchronized(lock) {
            ensureDbBoundLocked(db)
            tableColumns[key] = columns
        }
    }

    /**
     * Ensures every column present in [values] exists in [tableName] before executing `INSERT`.
     *
     * Fast path avoids locking and allocations when the table is cached and all keys exist.
     * On cache miss (e.g. crash-recovery resume), hydrates lazily from `PRAGMA table_info`; if
     * the table does not exist yet (`PRAGMA` returns empty), returns without caching so the
     * caller's `SQLException` fallback self-heals via `createNewTable()`.
     */
    fun ensureColumnsForInsert(
        db: SQLiteDatabase,
        tableName: String,
        values: ContentValues,
        name2Type: Map<String, SensorValueType>?
    ) {
        val rawKeys = values.keySet()
        if (rawKeys.isNotEmpty() && db.isOpen) {
            val key = SqliteSchemaUtils.normalizeTableKey(tableName)
            val boundDb = boundDbRef?.get()
            val fastCached = if (boundDb === db && db.isOpen) tableColumns[key] else null
            if (fastCached == null || !allKeysPresent(fastCached, rawKeys)) {
                synchronized(lock) {
                    ensureDbBoundLocked(db)
                    if (!db.isOpen) return
                    getOrHydrateLocked(db, key)?.let { cached ->
                        provisionMissingColumnsLocked(db, key, cached, rawKeys, name2Type)
                    }
                }
            }
        }
    }

    /**
     * Records an out-of-band `ALTER TABLE ADD COLUMN` addition when [tableName] is already cached
     * on the active [db] handle.
     */
    fun recordColumnAdded(db: SQLiteDatabase, tableName: String, columnName: String) {
        if (tableName.isBlank() || columnName.isBlank() || !db.isOpen) return
        val key = SqliteSchemaUtils.normalizeTableKey(tableName)
        val unquoted = SqliteSchemaUtils.unquoteSqlIdentifier(columnName)
        if (unquoted.isEmpty()) return
        synchronized(lock) {
            ensureDbBoundLocked(db)
            tableColumns[key]?.add(unquoted)
        }
    }

    /**
     * Evicts the cached column set for [tableName] (on table drop, deletion, or transaction rollback).
     */
    fun invalidateTable(tableName: String?) {
        if (tableName.isNullOrBlank()) return
        val key = SqliteSchemaUtils.normalizeTableKey(tableName)
        synchronized(lock) {
            if (boundDbRef?.get()?.isOpen == false) {
                clearLocked()
            } else {
                tableColumns.remove(key)
            }
        }
    }

    /**
     * Clears all cached table schemas (on database close or test reset).
     */
    fun clear() {
        synchronized(lock) {
            clearLocked()
        }
    }

    /**
     * Returns an immutable case-insensitive snapshot of cached columns for [tableName], or `null`.
     */
    @VisibleForTesting
    fun getCachedColumnsSnapshot(tableName: String): Set<String>? {
        val key = SqliteSchemaUtils.normalizeTableKey(tableName)
        return synchronized(lock) {
            val bound = boundDbRef?.get()
            if (bound != null && !bound.isOpen) {
                clearLocked()
            }
            tableColumns[key]?.let { cached ->
                TreeSet<String>(String.CASE_INSENSITIVE_ORDER).apply { addAll(cached) }
            }
        }
    }

    private fun ensureDbBoundLocked(db: SQLiteDatabase) {
        val current = boundDbRef?.get()
        if (current !== db || !db.isOpen) {
            tableColumns.clear()
            boundDbRef = if (db.isOpen) WeakReference(db) else null
        }
    }

    private fun clearLocked() {
        tableColumns.clear()
        boundDbRef = null
    }

    private fun getOrHydrateLocked(db: SQLiteDatabase, key: String): ConcurrentSkipListSet<String>? {
        var result = tableColumns[key]
        if (result == null) {
            val hydrated = SqliteSchemaUtils.getTableColumnNames(db, key)
            if (hydrated.isNotEmpty()) {
                result = ConcurrentSkipListSet<String>(String.CASE_INSENSITIVE_ORDER).apply {
                    addAll(hydrated)
                    tableColumns[key] = this
                }
            }
        }
        return result
    }

    private fun provisionMissingColumnsLocked(
        db: SQLiteDatabase,
        key: String,
        cached: ConcurrentSkipListSet<String>,
        rawKeys: Set<String>,
        name2Type: Map<String, SensorValueType>?
    ) {
        for (rawKey in rawKeys) {
            val unquoted = SqliteSchemaUtils.unquoteSqlIdentifier(rawKey)
            if (unquoted.isEmpty() || cached.contains(unquoted)) continue
            val sqlType = sqlColumnTypeFor(name2Type?.get(rawKey) ?: name2Type?.get(unquoted))
            addColumnWithResyncLocked(db, key, cached, unquoted, sqlType)
        }
    }

    private fun addColumnWithResyncLocked(
        db: SQLiteDatabase,
        key: String,
        cached: ConcurrentSkipListSet<String>,
        unquoted: String,
        sqlType: String
    ) {
        val quotedCol = SqliteSchemaUtils.quoteSqlIdentifier(unquoted)
        try {
            db.execSQL("ALTER TABLE $key ADD COLUMN $quotedCol $sqlType null;")
            cached.add(unquoted)
        } catch (e: SQLiteException) {
            if (e.message?.contains("duplicate column name", ignoreCase = true) == true) {
                val refreshed = SqliteSchemaUtils.getTableColumnNames(db, key)
                if (refreshed.isNotEmpty()) {
                    cached.clear()
                    cached.addAll(refreshed)
                } else {
                    tableColumns.remove(key)
                }
            } else {
                throw e
            }
        }
    }

    private fun allKeysPresent(knownCols: Set<String>, rawKeys: Set<String>): Boolean {
        for (rawKey in rawKeys) {
            val colName = SqliteSchemaUtils.unquoteSqlIdentifier(rawKey)
            if (colName.isNotEmpty() && !knownCols.contains(colName)) {
                return false
            }
        }
        return true
    }

    companion object {
        @JvmStatic
        fun sqlColumnTypeFor(valueType: SensorValueType?): String = when (valueType) {
            SensorValueType.INTEGER -> "int"
            SensorValueType.DOUBLE -> "double"
            else -> "text"
        }
    }
}
