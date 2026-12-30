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
import android.database.sqlite.SQLiteDatabase
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.database.TrackingSQLiteOpenHelper
import android.util.Log
import androidx.core.database.sqlite.transaction

class SportTypeEquipmentLinkManager private constructor(context: Context) {

    // Internal Helper to manage the database file
    internal class LinkDbHelper(context: Context) : TrackingSQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(CREATE_TABLE_SQL)
            db.execSQL(CREATE_EQUIP_INDEX_SQL)
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) {
                db.execSQL(CREATE_EQUIP_INDEX_SQL)
            }
        }
    }

    private val dbHelper = LinkDbHelper(context)
    private val db: SQLiteDatabase get() = dbHelper.writableDatabase

    /**
     * Returns a writable database instance and ensures it remains open.
     */
    fun getDatabase(): SQLiteDatabase {
        val currentDb = db
        if (currentDb.isOpen) return currentDb
        return dbHelper.writableDatabase
    }

    companion object {
        private val DEBUG = com.atrainingtracker.BuildConfig.DEBUG
        private const val TAG = "SportTypeEquipmentLinkManager"
        const val DB_NAME = "SportTypeLinks.db"
        const val DB_VERSION = 2
        internal const val TABLE_NAME = "SportTypeEquipmentLink"
        internal const val COLUMN_SPORT_ID = "sport_type_id"
        internal const val COLUMN_EQUIP_ID = "equipment_id"
        internal const val INDEX_EQUIP_ID = "idx_sport_type_equipment_link_equipment_id"

        private const val CREATE_TABLE_SQL = """
            CREATE TABLE $TABLE_NAME (
                $COLUMN_SPORT_ID INTEGER,
                $COLUMN_EQUIP_ID INTEGER,
                PRIMARY KEY ($COLUMN_SPORT_ID, $COLUMN_EQUIP_ID)
            )
        """

        private const val CREATE_EQUIP_INDEX_SQL =
            "CREATE INDEX IF NOT EXISTS $INDEX_EQUIP_ID ON $TABLE_NAME ($COLUMN_EQUIP_ID)"

        @Volatile
        private var instance: SportTypeEquipmentLinkManager? = null

        fun getInstance(context: Context): SportTypeEquipmentLinkManager {
            return instance ?: synchronized(this) {
                val appContext = context.applicationContext ?: context
                instance ?: SportTypeEquipmentLinkManager(appContext).also { instance = it }
            }
        }

        @JvmStatic
        @JvmOverloads
        @VisibleForTesting
        fun resetForTesting(newInstance: SportTypeEquipmentLinkManager? = null) {
            val prev = synchronized(this) {
                instance.also { instance = newInstance }
            }
            if (prev != null && prev !== newInstance) {
                runCatching { prev.dbHelper.close() }
            }
        }
    }

    /**
     * Replaces all equipment links for a specific Sport Type.
     */
    fun updateLinksForSportType(sportId: Long, equipmentIds: List<Long>) {
        db.transaction {
            delete(TABLE_NAME, "$COLUMN_SPORT_ID = ?", arrayOf(sportId.toString()))
            equipmentIds.forEach { equipId ->
                val cv = ContentValues().apply {
                    put(COLUMN_SPORT_ID, sportId)
                    put(COLUMN_EQUIP_ID, equipId)
                }
                insertWithOnConflict(TABLE_NAME, null, cv, SQLiteDatabase.CONFLICT_IGNORE)
            }
        }
    }

    /**
     * Replaces all sport type links for a specific piece of Equipment.
     */
    fun updateLinksForEquipment(equipmentId: Long, sportTypeIds: List<Long>) {
        if (DEBUG) Log.i(TAG, "updateLinksForEquipment: $equipmentId, $sportTypeIds")

        db.transaction {
            delete(TABLE_NAME, "$COLUMN_EQUIP_ID = ?", arrayOf(equipmentId.toString()))
            sportTypeIds.forEach { sportId ->
                val cv = ContentValues().apply {
                    put(COLUMN_SPORT_ID, sportId)
                    put(COLUMN_EQUIP_ID, equipmentId)
                }
                insertWithOnConflict(TABLE_NAME, null, cv, SQLiteDatabase.CONFLICT_IGNORE)
            }
        }
    }

    /**
     * Returns the IDs of all equipment linked to a sport.
     */
    fun getEquipmentIdsForSport(sportId: Long): List<Long> {
        val ids = mutableListOf<Long>()
        db.query(
            TABLE_NAME, arrayOf(COLUMN_EQUIP_ID),
            "$COLUMN_SPORT_ID = ?", arrayOf(sportId.toString()),
            null, null, null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                ids.add(cursor.getLong(0))
            }
        }

        if (DEBUG) Log.i(TAG, "getEquipmentIdsForSport: $sportId, $ids")
        return ids
    }

    /**
     * Returns the IDs of all sports linked to an equipment.
     */
    fun getSportTypeIdsForEquipment(equipmentId: Long): List<Long> {
        val ids = mutableListOf<Long>()
        db.query(
            TABLE_NAME, arrayOf(COLUMN_SPORT_ID),
            "$COLUMN_EQUIP_ID = ?", arrayOf(equipmentId.toString()),
            null, null, null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                ids.add(cursor.getLong(0))
            }
        }
        return ids
    }
}
