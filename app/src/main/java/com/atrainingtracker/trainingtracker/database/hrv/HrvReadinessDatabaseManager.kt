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

package com.atrainingtracker.trainingtracker.database.hrv

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.atrainingtracker.database.inTransaction
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.database.TrackingSQLiteOpenHelper
import android.provider.BaseColumns
import androidx.annotation.VisibleForTesting

/**
 * SQLiteOpenHelper managing the dedicated morning HRV readiness database `HrvReadiness.db` (`REQ-PER-030.1`).
 *
 * Traceability:
 * - REQ-PER-030.1: Dedicated SQLite persistence with symmetric DTO mapping.
 * - Architecture Rule 62: Direct DB_VERSION reference in DatabaseSchemaRegistry.
 * - Architecture Rule 64: Schema parity between onCreate and future onUpgrade.
 */
class HrvReadinessDbHelper(context: Context) :
    TrackingSQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    companion object {
        const val DB_NAME = "HrvReadiness.db"
        private const val DB_VERSION_WELLNESS = 2
        private const val DB_VERSION_MODALITY = 3
        private const val DB_VERSION_SLEEP_TIMES = 4
        const val DB_VERSION = DB_VERSION_SLEEP_TIMES

        const val TABLE_HRV_READINESS = "hrv_readiness_entries"

        const val COLUMN_ID = BaseColumns._ID
        const val COLUMN_TIMESTAMP_MS = "timestamp_ms"
        const val COLUMN_DATE_ISO = "date_iso"
        const val COLUMN_TIMEZONE_ID = "timezone_id"
        const val COLUMN_RESTING_HR_BPM = "resting_hr_bpm"
        const val COLUMN_RMSSD_MS = "rmssd_ms"
        const val COLUMN_LN_RMSSD = "ln_rmssd"
        const val COLUMN_HRV_SCORE_100 = "hrv_score_100"
        const val COLUMN_SDNN_MS = "sdnn_ms"
        const val COLUMN_ARTIFACT_RATE_PCT = "artifact_rate_pct"
        const val COLUMN_DURATION_SEC = "duration_sec"
        const val COLUMN_POSTURE = "posture"
        const val COLUMN_IS_PRIMARY_FOR_DAY = "is_primary_for_day"
        const val COLUMN_NOTES = "notes"
        const val COLUMN_SLEEP_DURATION_MIN = "sleep_duration_min"
        const val COLUMN_SLEEP_QUALITY_1_5 = "sleep_quality_1_5"
        const val COLUMN_MORNING_ENERGY_1_5 = "morning_energy_1_5"
        const val COLUMN_MUSCLE_SORENESS_1_5 = "muscle_soreness_1_5"
        const val COLUMN_CONTEXT_TAGS = "context_tags"
        const val COLUMN_SENSOR_MODALITY = "sensor_modality"
        const val COLUMN_SLEEP_BEDTIME_MIN = "sleep_bedtime_min"
        const val COLUMN_SLEEP_WAKE_MIN = "sleep_wake_min"

        const val CREATE_TABLE_HRV_READINESS = """
            CREATE TABLE IF NOT EXISTS $TABLE_HRV_READINESS (
                $COLUMN_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COLUMN_TIMESTAMP_MS INTEGER NOT NULL,
                $COLUMN_DATE_ISO TEXT NOT NULL,
                $COLUMN_TIMEZONE_ID TEXT NOT NULL,
                $COLUMN_RESTING_HR_BPM INTEGER,
                $COLUMN_RMSSD_MS REAL,
                $COLUMN_LN_RMSSD REAL,
                $COLUMN_HRV_SCORE_100 REAL,
                $COLUMN_SDNN_MS REAL,
                $COLUMN_ARTIFACT_RATE_PCT REAL,
                $COLUMN_DURATION_SEC INTEGER,
                $COLUMN_POSTURE TEXT NOT NULL,
                $COLUMN_IS_PRIMARY_FOR_DAY INTEGER NOT NULL DEFAULT 0,
                $COLUMN_NOTES TEXT,
                $COLUMN_SLEEP_DURATION_MIN INTEGER,
                $COLUMN_SLEEP_QUALITY_1_5 INTEGER,
                $COLUMN_MORNING_ENERGY_1_5 INTEGER,
                $COLUMN_MUSCLE_SORENESS_1_5 INTEGER,
                $COLUMN_CONTEXT_TAGS TEXT,
                $COLUMN_SENSOR_MODALITY TEXT NOT NULL DEFAULT 'ECG',
                $COLUMN_SLEEP_BEDTIME_MIN INTEGER,
                $COLUMN_SLEEP_WAKE_MIN INTEGER
            );
        """

        const val CREATE_INDEX_DATE_POSTURE = """
            CREATE INDEX IF NOT EXISTS idx_hrv_readiness_date_posture
            ON $TABLE_HRV_READINESS ($COLUMN_DATE_ISO, $COLUMN_POSTURE);
        """

        const val CREATE_INDEX_TIMESTAMP = """
            CREATE INDEX IF NOT EXISTS idx_hrv_readiness_ts
            ON $TABLE_HRV_READINESS ($COLUMN_TIMESTAMP_MS);
        """
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(CREATE_TABLE_HRV_READINESS)
        db.execSQL(CREATE_INDEX_DATE_POSTURE)
        db.execSQL(CREATE_INDEX_TIMESTAMP)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < DB_VERSION_WELLNESS) {
            upgradeToV2(db)
        }
        if (oldVersion < DB_VERSION_MODALITY) {
            SqliteSchemaUtils.addColumnIfNotExists(
                db, TABLE_HRV_READINESS, COLUMN_SENSOR_MODALITY, "TEXT NOT NULL", "'ECG'"
            )
        }
        if (oldVersion < DB_VERSION_SLEEP_TIMES) {
            SqliteSchemaUtils.addColumnIfNotExists(
                db, TABLE_HRV_READINESS, COLUMN_SLEEP_BEDTIME_MIN, "INTEGER"
            )
            SqliteSchemaUtils.addColumnIfNotExists(
                db, TABLE_HRV_READINESS, COLUMN_SLEEP_WAKE_MIN, "INTEGER"
            )
        }
    }

    private fun upgradeToV2(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE ${TABLE_HRV_READINESS}_v2 (
                $COLUMN_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COLUMN_TIMESTAMP_MS INTEGER NOT NULL,
                $COLUMN_DATE_ISO TEXT NOT NULL,
                $COLUMN_TIMEZONE_ID TEXT NOT NULL,
                $COLUMN_RESTING_HR_BPM INTEGER,
                $COLUMN_RMSSD_MS REAL,
                $COLUMN_LN_RMSSD REAL,
                $COLUMN_HRV_SCORE_100 REAL,
                $COLUMN_SDNN_MS REAL,
                $COLUMN_ARTIFACT_RATE_PCT REAL,
                $COLUMN_DURATION_SEC INTEGER,
                $COLUMN_POSTURE TEXT NOT NULL,
                $COLUMN_IS_PRIMARY_FOR_DAY INTEGER NOT NULL DEFAULT 0,
                $COLUMN_NOTES TEXT,
                $COLUMN_SLEEP_DURATION_MIN INTEGER,
                $COLUMN_SLEEP_QUALITY_1_5 INTEGER,
                $COLUMN_MORNING_ENERGY_1_5 INTEGER,
                $COLUMN_MUSCLE_SORENESS_1_5 INTEGER,
                $COLUMN_CONTEXT_TAGS TEXT
            );
            """.trimIndent()
        )
        db.execSQL(
            """
            INSERT INTO ${TABLE_HRV_READINESS}_v2 (
                $COLUMN_ID, $COLUMN_TIMESTAMP_MS, $COLUMN_DATE_ISO, $COLUMN_TIMEZONE_ID,
                $COLUMN_RESTING_HR_BPM, $COLUMN_RMSSD_MS, $COLUMN_LN_RMSSD, $COLUMN_HRV_SCORE_100,
                $COLUMN_SDNN_MS, $COLUMN_ARTIFACT_RATE_PCT, $COLUMN_DURATION_SEC, $COLUMN_POSTURE,
                $COLUMN_IS_PRIMARY_FOR_DAY, $COLUMN_NOTES
            )
            SELECT
                $COLUMN_ID, $COLUMN_TIMESTAMP_MS, $COLUMN_DATE_ISO, $COLUMN_TIMEZONE_ID,
                $COLUMN_RESTING_HR_BPM, $COLUMN_RMSSD_MS, $COLUMN_LN_RMSSD, $COLUMN_HRV_SCORE_100,
                $COLUMN_SDNN_MS, $COLUMN_ARTIFACT_RATE_PCT, $COLUMN_DURATION_SEC, $COLUMN_POSTURE,
                $COLUMN_IS_PRIMARY_FOR_DAY, $COLUMN_NOTES
            FROM $TABLE_HRV_READINESS;
            """.trimIndent()
        )
        db.execSQL("DROP TABLE $TABLE_HRV_READINESS;")
        db.execSQL("ALTER TABLE ${TABLE_HRV_READINESS}_v2 RENAME TO $TABLE_HRV_READINESS;")
        db.execSQL(CREATE_INDEX_DATE_POSTURE)
        db.execSQL(CREATE_INDEX_TIMESTAMP)
    }
}

/**
 * Thread-safe singleton manager for `HrvReadiness.db` (`REQ-PER-030.1`, `REQ-PER-030.3`).
 *
 * Implements transactional daily deduplication and primary reading maintenance per `(date_iso, posture)`
 * so that queries consistently evaluate the user-pinned or earliest valid morning measurement.
 */
class HrvReadinessDatabaseManager private constructor(context: Context) {

    private val dbHelper = HrvReadinessDbHelper(context.applicationContext ?: context)

    val database: SQLiteDatabase
        @Synchronized get() = dbHelper.writableDatabase

    companion object {
        const val MAX_VALID_ARTIFACT_RATE_PCT = 5.0

        @Volatile
        private var instance: HrvReadinessDatabaseManager? = null

        @JvmStatic
        fun getInstance(context: Context): HrvReadinessDatabaseManager {
            return instance ?: synchronized(this) {
                val appContext = context.applicationContext ?: context
                instance ?: HrvReadinessDatabaseManager(appContext).also {
                    instance = it
                }
            }
        }

        @JvmStatic
        @VisibleForTesting
        fun resetForTesting(newInstance: HrvReadinessDatabaseManager? = null) {
            val previous = synchronized(this) {
                instance.also { instance = newInstance }
            }
            if (previous != null && previous !== newInstance) {
                runCatching { previous.close() }
            }
        }
    }

    /**
     * Inserts an [entry] into `HrvReadiness.db` and transactionally recomputes the primary reading
     * flag for its `(date_iso, posture)` group (`REQ-PER-030.3`).
     */
    @Synchronized
    fun insertEntry(entry: HrvReadinessEntry): Long {
        return database.inTransaction { db ->
            val cv = entry.toContentValues()
            val rowId = db.insert(HrvReadinessDbHelper.TABLE_HRV_READINESS, null, cv)
            if (rowId > 0) {
                val isPinned = entry.isPrimaryForDay && (entry.artifactRatePct == null || entry.artifactRatePct <= MAX_VALID_ARTIFACT_RATE_PCT)
                recomputePrimaryForDayInternal(
                    db = db,
                    dateIso = entry.dateIso,
                    posture = entry.posture,
                    sensorModality = entry.sensorModality,
                    pinnedId = if (isPinned) rowId else null
                )
            }
            rowId
        }
    }

    /**
     * Updates an existing [entry] in `HrvReadiness.db` identified by [entry.id] (`REQ-PER-031.4`, `REQ-HRV-049.3`).
     * Transactionally recomputes `is_primary_for_day` for both the previous cohort (if date, posture, or modality changed)
     * and the target `(date_iso, posture, sensor_modality)` cohort.
     */
    @Synchronized
    fun updateEntry(entry: HrvReadinessEntry): Boolean {
        if (entry.id <= 0) return false
        val previous = getEntryById(entry.id)
        return database.inTransaction { db ->
            val cv = entry.toContentValues()
            val rows = db.update(
                HrvReadinessDbHelper.TABLE_HRV_READINESS,
                cv,
                "${HrvReadinessDbHelper.COLUMN_ID} = ?",
                arrayOf(entry.id.toString())
            )
            if (rows > 0) {
                if (previous != null && (
                        previous.dateIso != entry.dateIso ||
                            previous.posture != entry.posture ||
                            previous.sensorModality != entry.sensorModality
                        )
                ) {
                    recomputePrimaryForDayInternal(
                        db = db,
                        dateIso = previous.dateIso,
                        posture = previous.posture,
                        sensorModality = previous.sensorModality,
                        pinnedId = null
                    )
                }
                val isPinned = entry.isPrimaryForDay &&
                    (entry.artifactRatePct == null || entry.artifactRatePct <= MAX_VALID_ARTIFACT_RATE_PCT)
                recomputePrimaryForDayInternal(
                    db = db,
                    dateIso = entry.dateIso,
                    posture = entry.posture,
                    sensorModality = entry.sensorModality,
                    pinnedId = if (isPinned) entry.id else null
                )
            }
            rows > 0
        }
    }

    /**
     * Deletes the entry with [id] and recomputes the primary flag for its `(date_iso, posture, sensor_modality)`.
     */
    @Synchronized
    fun deleteEntry(id: Long): Boolean {
        val existing = getEntryById(id) ?: return false
        return database.inTransaction { db ->
            val rows = db.delete(
                HrvReadinessDbHelper.TABLE_HRV_READINESS,
                "${HrvReadinessDbHelper.COLUMN_ID} = ?",
                arrayOf(id.toString())
            )
            if (rows > 0) {
                recomputePrimaryForDayInternal(
                    db = db,
                    dateIso = existing.dateIso,
                    posture = existing.posture,
                    sensorModality = existing.sensorModality,
                    pinnedId = null
                )
            }
            rows > 0
        }
    }

    /**
     * Explicitly pins or unpins an entry as the primary reading for its `(date_iso, posture, sensor_modality)` (`REQ-PER-030.3`, `REQ-HRV-049.3`).
     */
    @Synchronized
    fun setPrimaryReading(id: Long, isPrimary: Boolean = true): Boolean {
        val existing = getEntryById(id) ?: return false
        if (isPrimary && existing.artifactRatePct != null && existing.artifactRatePct > MAX_VALID_ARTIFACT_RATE_PCT) {
            return false
        }
        return database.inTransaction { db ->
            if (isPrimary) {
                recomputePrimaryForDayInternal(
                    db = db,
                    dateIso = existing.dateIso,
                    posture = existing.posture,
                    sensorModality = existing.sensorModality,
                    pinnedId = id
                )
            } else {
                // Remove primary flag from this id, then recompute among remaining valid readings
                db.execSQL(
                    "UPDATE ${HrvReadinessDbHelper.TABLE_HRV_READINESS} SET ${HrvReadinessDbHelper.COLUMN_IS_PRIMARY_FOR_DAY} = 0 WHERE ${HrvReadinessDbHelper.COLUMN_ID} = ?",
                    arrayOf(id.toString())
                )
                recomputePrimaryForDayInternal(
                    db = db,
                    dateIso = existing.dateIso,
                    posture = existing.posture,
                    sensorModality = existing.sensorModality,
                    pinnedId = null
                )
            }
            true
        }
    }

    /**
     * Recomputes `is_primary_for_day` for [dateIso], [posture], and [sensorModality] (`REQ-PER-030.3`, `REQ-HRV-049.3`).
     */
    @Synchronized
    fun recomputePrimaryForDay(
        dateIso: String,
        posture: HrvPosture,
        sensorModality: HrvSensorModality = HrvSensorModality.ECG
    ) {
        database.inTransaction { db ->
            recomputePrimaryForDayInternal(db, dateIso, posture, sensorModality, null)
        }
    }

    private fun recomputePrimaryForDayInternal(
        db: SQLiteDatabase,
        dateIso: String,
        posture: HrvPosture,
        sensorModality: HrvSensorModality,
        pinnedId: Long?
    ) {
        if (pinnedId != null) {
            val checkQuery = """
                SELECT 1 FROM ${HrvReadinessDbHelper.TABLE_HRV_READINESS}
                WHERE ${HrvReadinessDbHelper.COLUMN_ID} = ?
                  AND (${HrvReadinessDbHelper.COLUMN_ARTIFACT_RATE_PCT} IS NULL OR ${HrvReadinessDbHelper.COLUMN_ARTIFACT_RATE_PCT} <= ?)
            """
            var isValidPin = false
            db.rawQuery(checkQuery, arrayOf(pinnedId.toString(), MAX_VALID_ARTIFACT_RATE_PCT.toString())).use { cursor ->
                isValidPin = cursor.moveToFirst()
            }
            if (isValidPin) {
                db.execSQL(
                    """
                    UPDATE ${HrvReadinessDbHelper.TABLE_HRV_READINESS}
                    SET ${HrvReadinessDbHelper.COLUMN_IS_PRIMARY_FOR_DAY} = CASE WHEN ${HrvReadinessDbHelper.COLUMN_ID} = ? THEN 1 ELSE 0 END
                    WHERE ${HrvReadinessDbHelper.COLUMN_DATE_ISO} = ?
                      AND ${HrvReadinessDbHelper.COLUMN_POSTURE} = ?
                      AND ${HrvReadinessDbHelper.COLUMN_SENSOR_MODALITY} = ?
                    """,
                    arrayOf(pinnedId.toString(), dateIso, posture.name, sensorModality.name)
                )
                return
            }
        }

        // Query all valid readings for (dateIso, posture, sensorModality) ordered by is_primary_for_day DESC, timestamp_ms ASC
        val query = """
            SELECT ${HrvReadinessDbHelper.COLUMN_ID}, ${HrvReadinessDbHelper.COLUMN_IS_PRIMARY_FOR_DAY}
            FROM ${HrvReadinessDbHelper.TABLE_HRV_READINESS}
            WHERE ${HrvReadinessDbHelper.COLUMN_DATE_ISO} = ?
              AND ${HrvReadinessDbHelper.COLUMN_POSTURE} = ?
              AND ${HrvReadinessDbHelper.COLUMN_SENSOR_MODALITY} = ?
              AND (${HrvReadinessDbHelper.COLUMN_ARTIFACT_RATE_PCT} IS NULL OR ${HrvReadinessDbHelper.COLUMN_ARTIFACT_RATE_PCT} <= ?)
            ORDER BY ${HrvReadinessDbHelper.COLUMN_IS_PRIMARY_FOR_DAY} DESC, ${HrvReadinessDbHelper.COLUMN_TIMESTAMP_MS} ASC
        """

        var chosenPrimaryId: Long? = null
        db.rawQuery(
            query,
            arrayOf(dateIso, posture.name, sensorModality.name, MAX_VALID_ARTIFACT_RATE_PCT.toString())
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                chosenPrimaryId = cursor.getLong(0)
            }
        }

        if (chosenPrimaryId != null) {
            db.execSQL(
                """
                UPDATE ${HrvReadinessDbHelper.TABLE_HRV_READINESS}
                SET ${HrvReadinessDbHelper.COLUMN_IS_PRIMARY_FOR_DAY} = CASE WHEN ${HrvReadinessDbHelper.COLUMN_ID} = ? THEN 1 ELSE 0 END
                WHERE ${HrvReadinessDbHelper.COLUMN_DATE_ISO} = ?
                  AND ${HrvReadinessDbHelper.COLUMN_POSTURE} = ?
                  AND ${HrvReadinessDbHelper.COLUMN_SENSOR_MODALITY} = ?
                """,
                arrayOf(chosenPrimaryId.toString(), dateIso, posture.name, sensorModality.name)
            )
        } else {
            // No valid readings: clear all primary flags for this date/posture/modality cohort
            db.execSQL(
                """
                UPDATE ${HrvReadinessDbHelper.TABLE_HRV_READINESS}
                SET ${HrvReadinessDbHelper.COLUMN_IS_PRIMARY_FOR_DAY} = 0
                WHERE ${HrvReadinessDbHelper.COLUMN_DATE_ISO} = ?
                  AND ${HrvReadinessDbHelper.COLUMN_POSTURE} = ?
                  AND ${HrvReadinessDbHelper.COLUMN_SENSOR_MODALITY} = ?
                """,
                arrayOf(dateIso, posture.name, sensorModality.name)
            )
        }
    }

    /**
     * Retrieves an entry by its primary key [id].
     */
    @Synchronized
    fun getEntryById(id: Long): HrvReadinessEntry? {
        val db = database
        val query = "SELECT * FROM ${HrvReadinessDbHelper.TABLE_HRV_READINESS} WHERE ${HrvReadinessDbHelper.COLUMN_ID} = ?"
        db.rawQuery(query, arrayOf(id.toString())).use { cursor ->
            return if (cursor.moveToFirst()) {
                HrvReadinessEntry.fromCursor(cursor)
            } else {
                null
            }
        }
    }

    /**
     * Retrieves all entries for a specific [dateIso] and [posture] ordered by timestamp.
     */
    @Synchronized
    fun getEntriesForDate(dateIso: String, posture: HrvPosture): List<HrvReadinessEntry> {
        val db = database
        val query = """
            SELECT * FROM ${HrvReadinessDbHelper.TABLE_HRV_READINESS}
            WHERE ${HrvReadinessDbHelper.COLUMN_DATE_ISO} = ? AND ${HrvReadinessDbHelper.COLUMN_POSTURE} = ?
            ORDER BY ${HrvReadinessDbHelper.COLUMN_TIMESTAMP_MS} ASC
        """
        db.rawQuery(query, arrayOf(dateIso, posture.name)).use { cursor ->
            return HrvReadinessEntry.fromCursorBatch(cursor)
        }
    }

    /**
     * Retrieves all entries for a specific local calendar date [dateIso] across all postures
     * ordered by timestamp ascending (`REQ-HRV-055.2`).
     */
    @Synchronized
    fun getEntriesForDateIso(dateIso: String): List<HrvReadinessEntry> {
        val db = database
        val query = """
            SELECT * FROM ${HrvReadinessDbHelper.TABLE_HRV_READINESS}
            WHERE ${HrvReadinessDbHelper.COLUMN_DATE_ISO} = ?
            ORDER BY ${HrvReadinessDbHelper.COLUMN_TIMESTAMP_MS} ASC
        """
        db.rawQuery(query, arrayOf(dateIso)).use { cursor ->
            return HrvReadinessEntry.fromCursorBatch(cursor)
        }
    }

    /**
     * Checks whether at least one waking morning HRV/wellness entry exists for the given [dateIso]
     * (`ATT-7532` / `REQ-UI-525.3`, refined in `ATT-11026` / `REQ-PER-031.3`).
     *
     * Excludes passive Health Connect overnight wearable imports ([HrvPosture.OVERNIGHT_WEARABLE])
     * so overnight Sleep/Resting HR sync never falsely hides the athlete's waking Morning Check prompt.
     *
     * @param dateIso ISO-8601 calendar date ("YYYY-MM-DD").
     * @return true if at least one waking Morning Check entry has been recorded for [dateIso], false otherwise.
     */
    @Synchronized
    fun hasCompletedMorningCheck(dateIso: String): Boolean {
        val db = database
        if (!db.isOpen) return false
        val query = """
            SELECT ${HrvReadinessDbHelper.COLUMN_ID} FROM ${HrvReadinessDbHelper.TABLE_HRV_READINESS}
            WHERE ${HrvReadinessDbHelper.COLUMN_DATE_ISO} = ?
              AND ${HrvReadinessDbHelper.COLUMN_POSTURE} != ?
            LIMIT 1
        """
        db.rawQuery(query, arrayOf(dateIso, HrvPosture.OVERNIGHT_WEARABLE.name)).use { cursor ->
            return cursor.moveToFirst()
        }
    }

    /**
     * Checks whether at least one non-optical (ECG chest-strap) morning HRV measurement exists in
     * `HrvReadiness.db` (`REQ-HRV-049.2`, `ATT-10472`).
     *
     * Excludes standalone wellness-only rows (`rmssd_ms IS NULL` or `<= 0`) and passive Health Connect
     * overnight wearable imports ([HrvPosture.OVERNIGHT_WEARABLE]), which default to `ECG` modality
     * without representing ECG chest-strap morning HRV history.
     */
    @Synchronized
    fun hasEcgMorningHrvHistory(): Boolean {
        val db = database
        if (!db.isOpen) return false
        val query = """
            SELECT ${HrvReadinessDbHelper.COLUMN_ID} FROM ${HrvReadinessDbHelper.TABLE_HRV_READINESS}
            WHERE ${HrvReadinessDbHelper.COLUMN_SENSOR_MODALITY} = ?
              AND ${HrvReadinessDbHelper.COLUMN_RMSSD_MS} IS NOT NULL
              AND ${HrvReadinessDbHelper.COLUMN_RMSSD_MS} > 0
              AND ${HrvReadinessDbHelper.COLUMN_POSTURE} != ?
            LIMIT 1
        """
        db.rawQuery(
            query,
            arrayOf(HrvSensorModality.ECG.name, HrvPosture.OVERNIGHT_WEARABLE.name)
        ).use { cursor ->
            return cursor.moveToFirst()
        }
    }

    /**
     * Retrieves the primary valid reading for a specific [dateIso], [posture], and optional [sensorModality] (`REQ-PER-030.3`, `REQ-HRV-049.3`).
     */
    @Synchronized
    fun getPrimaryEntryForDate(
        dateIso: String,
        posture: HrvPosture,
        sensorModality: HrvSensorModality? = null
    ): HrvReadinessEntry? {
        val db = database
        val modalityClause = if (sensorModality != null) "AND ${HrvReadinessDbHelper.COLUMN_SENSOR_MODALITY} = ?" else ""
        val query = """
            SELECT * FROM ${HrvReadinessDbHelper.TABLE_HRV_READINESS}
            WHERE ${HrvReadinessDbHelper.COLUMN_DATE_ISO} = ?
              AND ${HrvReadinessDbHelper.COLUMN_POSTURE} = ?
              $modalityClause
              AND (${HrvReadinessDbHelper.COLUMN_ARTIFACT_RATE_PCT} IS NULL OR ${HrvReadinessDbHelper.COLUMN_ARTIFACT_RATE_PCT} <= ?)
            ORDER BY ${HrvReadinessDbHelper.COLUMN_IS_PRIMARY_FOR_DAY} DESC, ${HrvReadinessDbHelper.COLUMN_TIMESTAMP_MS} ASC
            LIMIT 1
        """
        val args = if (sensorModality != null) {
            arrayOf(dateIso, posture.name, sensorModality.name, MAX_VALID_ARTIFACT_RATE_PCT.toString())
        } else {
            arrayOf(dateIso, posture.name, MAX_VALID_ARTIFACT_RATE_PCT.toString())
        }
        db.rawQuery(query, args).use { cursor ->
            return if (cursor.moveToFirst()) {
                HrvReadinessEntry.fromCursor(cursor)
            } else {
                null
            }
        }
    }

    /**
     * Retrieves the list of primary valid entries across all distinct dates within `[startDateIso, endDateIso]`,
     * optionally restricted to [sensorModality] (`REQ-HRV-049.3`).
     */
    @Synchronized
    fun getPrimaryEntriesInWindow(
        posture: HrvPosture,
        startDateIso: String,
        endDateIso: String,
        sensorModality: HrvSensorModality? = null
    ): List<HrvReadinessEntry> {
        val db = database
        val modalityClause = if (sensorModality != null) "AND ${HrvReadinessDbHelper.COLUMN_SENSOR_MODALITY} = ?" else ""
        val query = """
            SELECT * FROM ${HrvReadinessDbHelper.TABLE_HRV_READINESS}
            WHERE ${HrvReadinessDbHelper.COLUMN_POSTURE} = ?
              AND ${HrvReadinessDbHelper.COLUMN_DATE_ISO} >= ?
              AND ${HrvReadinessDbHelper.COLUMN_DATE_ISO} <= ?
              $modalityClause
              AND (${HrvReadinessDbHelper.COLUMN_ARTIFACT_RATE_PCT} IS NULL OR ${HrvReadinessDbHelper.COLUMN_ARTIFACT_RATE_PCT} <= ?)
              AND ${HrvReadinessDbHelper.COLUMN_RMSSD_MS} IS NOT NULL
            ORDER BY ${HrvReadinessDbHelper.COLUMN_DATE_ISO} ASC, ${HrvReadinessDbHelper.COLUMN_IS_PRIMARY_FOR_DAY} DESC, ${HrvReadinessDbHelper.COLUMN_TIMESTAMP_MS} ASC
        """
        val args = if (sensorModality != null) {
            arrayOf(posture.name, startDateIso, endDateIso, sensorModality.name, MAX_VALID_ARTIFACT_RATE_PCT.toString())
        } else {
            arrayOf(posture.name, startDateIso, endDateIso, MAX_VALID_ARTIFACT_RATE_PCT.toString())
        }
        val allValid = ArrayList<HrvReadinessEntry>()
        db.rawQuery(query, args).use { cursor ->
            allValid.addAll(HrvReadinessEntry.fromCursorBatch(cursor))
        }

        // Deduplicate by (dateIso, sensorModality) taking the first (is_primary_for_day DESC, timestamp ASC)
        val result = LinkedHashMap<Pair<String, HrvSensorModality>, HrvReadinessEntry>()
        for (entry in allValid) {
            val key = entry.dateIso to entry.sensorModality
            if (!result.containsKey(key)) {
                result[key] = entry
            }
        }
        return result.values.toList()
    }

    /**
     * Retrieves all entries in the database, optionally filtered by [posture] and [sensorModality].
     */
    @Synchronized
    fun getAllEntries(
        posture: HrvPosture? = null,
        sensorModality: HrvSensorModality? = null
    ): List<HrvReadinessEntry> {
        val db = database
        val clauses = mutableListOf<String>()
        val argsList = mutableListOf<String>()
        if (posture != null) {
            clauses.add("${HrvReadinessDbHelper.COLUMN_POSTURE} = ?")
            argsList.add(posture.name)
        }
        if (sensorModality != null) {
            clauses.add("${HrvReadinessDbHelper.COLUMN_SENSOR_MODALITY} = ?")
            argsList.add(sensorModality.name)
        }
        val where = if (clauses.isNotEmpty()) "WHERE ${clauses.joinToString(" AND ")}" else ""
        val query = "SELECT * FROM ${HrvReadinessDbHelper.TABLE_HRV_READINESS} $where ORDER BY ${HrvReadinessDbHelper.COLUMN_TIMESTAMP_MS} ASC"
        val args = if (argsList.isNotEmpty()) argsList.toTypedArray() else null
        db.rawQuery(query, args).use { cursor ->
            return HrvReadinessEntry.fromCursorBatch(cursor)
        }
    }

    /**
     * Returns total number of records.
     */
    @Synchronized
    fun getEntriesCount(): Long {
        val db = database
        db.rawQuery("SELECT COUNT(*) FROM ${HrvReadinessDbHelper.TABLE_HRV_READINESS}", null).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getLong(0) else 0L
        }
    }

    /**
     * Deletes all records.
     */
    @Synchronized
    fun clearDatabase(): Int {
        val db = database
        return db.delete(HrvReadinessDbHelper.TABLE_HRV_READINESS, null, null)
    }

    @Synchronized
    fun close() {
        dbHelper.close()
    }
}
