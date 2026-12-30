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
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import com.atrainingtracker.banalservice.ActivityType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.TrackingViewsDatabaseManager.TrackingViewsDbHelper
import com.atrainingtracker.util.EnumUtils
import java.util.Collections

/**
 * Grid layout normalization and tab mutation helpers extracted from [TrackingViewsDatabaseManager].
 */
internal object TrackingViewsGridMutationHelper {
    private const val TAG = "TrackingViewsGridMut"
    private val DEBUG = TrainingApplication.getDebug(false)
    private const val PARK_COORDINATE = -999
    private const val DEFAULT_ELEVATION_LOOKAHEAD_M = 2000

    @JvmStatic
    fun moveSensorField(db: SQLiteDatabase, sensorFieldId: Long, initialTargetRow: Int, initialTargetCol: Int) {
        if (initialTargetRow < 1 || (initialTargetCol != -1 && initialTargetCol < 1)) {
            Log.w(
                TAG,
                "moveSensorField ignored invalid target ($initialTargetRow, $initialTargetCol) for $sensorFieldId",
            )
            return
        }
        db.beginTransaction()
        try {
            val origin = queryFieldOrigin(db, sensorFieldId) ?: return
            val (tabViewId, oldRow, oldCol) = origin
            updateFieldCoordinates(db, sensorFieldId, PARK_COORDINATE, PARK_COORDINATE)
            val adjustedRow = closeOriginGapAndAdjustRow(db, tabViewId, oldRow, oldCol, initialTargetRow)
            val resolvedCol = openTargetSlot(db, tabViewId, adjustedRow, initialTargetCol)
            updateFieldCoordinates(db, sensorFieldId, adjustedRow, resolvedCol)
            normalizeGrid(db, tabViewId)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun updateFieldCoordinates(db: SQLiteDatabase, sensorFieldId: Long, row: Int, col: Int) {
        val values = ContentValues().apply {
            put(TrackingViewsDbHelper.ROW_NR, row)
            put(TrackingViewsDbHelper.COL_NR, col)
        }
        db.update(
            TrackingViewsDbHelper.ROWS_TABLE,
            values,
            "${TrackingViewsDbHelper.ROW_ID}=?",
            arrayOf(sensorFieldId.toString()),
        )
    }

    private fun closeOriginGapAndAdjustRow(
        db: SQLiteDatabase,
        tabViewId: Long,
        oldRow: Int,
        oldCol: Int,
        initialTargetRow: Int,
    ): Int {
        db.execSQL(
            "UPDATE ${TrackingViewsDbHelper.ROWS_TABLE} " +
                "SET ${TrackingViewsDbHelper.COL_NR}=${TrackingViewsDbHelper.COL_NR}-1 " +
                "WHERE ${TrackingViewsDbHelper.VIEW_ID}=? AND ${TrackingViewsDbHelper.ROW_NR}=? " +
                "AND ${TrackingViewsDbHelper.COL_NR} > ?",
            arrayOf<Any>(tabViewId, oldRow, oldCol),
        )
        var targetRow = initialTargetRow
        if (countFieldsInRow(db, tabViewId, oldRow) == 0) {
            db.execSQL(
                "UPDATE ${TrackingViewsDbHelper.ROWS_TABLE} " +
                    "SET ${TrackingViewsDbHelper.ROW_NR}=${TrackingViewsDbHelper.ROW_NR}-1 " +
                    "WHERE ${TrackingViewsDbHelper.VIEW_ID}=? AND ${TrackingViewsDbHelper.ROW_NR} > ?",
                arrayOf<Any>(tabViewId, oldRow),
            )
            // Keep SECTION_DIVIDERS_TABLE synchronized without UNIQUE(ViewId, RowNr) ON CONFLICT REPLACE collisions.
            db.delete(
                TrackingViewsDbHelper.SECTION_DIVIDERS_TABLE,
                "${TrackingViewsDbHelper.VIEW_ID}=? AND ${TrackingViewsDbHelper.ROW_NR}=?",
                arrayOf(tabViewId.toString(), oldRow.toString()),
            )
            shiftSectionDividersCollisionSafe(db, tabViewId, "> ?", oldRow, -1)
            if (targetRow > oldRow) targetRow--
        }
        return targetRow
    }

    private fun openTargetSlot(db: SQLiteDatabase, tabViewId: Long, targetRow: Int, initialTargetCol: Int): Int {
        return if (initialTargetCol == -1) {
            db.execSQL(
                "UPDATE ${TrackingViewsDbHelper.ROWS_TABLE} " +
                    "SET ${TrackingViewsDbHelper.ROW_NR}=${TrackingViewsDbHelper.ROW_NR}+1 " +
                    "WHERE ${TrackingViewsDbHelper.VIEW_ID}=? AND ${TrackingViewsDbHelper.ROW_NR} >= ?",
                arrayOf<Any>(tabViewId, targetRow),
            )
            shiftSectionDividersCollisionSafe(db, tabViewId, ">= ?", targetRow, +1)
            1
        } else {
            db.execSQL(
                "UPDATE ${TrackingViewsDbHelper.ROWS_TABLE} " +
                    "SET ${TrackingViewsDbHelper.COL_NR}=${TrackingViewsDbHelper.COL_NR}+1 " +
                    "WHERE ${TrackingViewsDbHelper.VIEW_ID}=? AND ${TrackingViewsDbHelper.ROW_NR}=? " +
                    "AND ${TrackingViewsDbHelper.COL_NR} >= ?",
                arrayOf<Any>(tabViewId, targetRow, initialTargetCol),
            )
            initialTargetCol
        }
    }

    /**
     * Two-pass negative-temp shift for `SECTION_DIVIDERS_TABLE` to prevent SQLite
     * `UNIQUE(ViewId, RowNr) ON CONFLICT REPLACE` from silently dropping adjacent consecutive dividers.
     */
    @JvmStatic
    fun shiftSectionDividersCollisionSafe(
        db: SQLiteDatabase,
        tabViewId: Long,
        rowPredicate: String,
        thresholdRow: Int,
        delta: Int,
    ) {
        val deltaExpr = if (delta >= 0) "+$delta" else "$delta"
        db.execSQL(
            "UPDATE ${TrackingViewsDbHelper.SECTION_DIVIDERS_TABLE} " +
                "SET ${TrackingViewsDbHelper.ROW_NR}=-(${TrackingViewsDbHelper.ROW_NR}$deltaExpr) " +
                "WHERE ${TrackingViewsDbHelper.VIEW_ID}=? AND ${TrackingViewsDbHelper.ROW_NR} $rowPredicate",
            arrayOf<Any>(tabViewId, thresholdRow),
        )
        db.execSQL(
            "UPDATE ${TrackingViewsDbHelper.SECTION_DIVIDERS_TABLE} " +
                "SET ${TrackingViewsDbHelper.ROW_NR}=-${TrackingViewsDbHelper.ROW_NR} " +
                "WHERE ${TrackingViewsDbHelper.VIEW_ID}=? AND ${TrackingViewsDbHelper.ROW_NR} < 0",
            arrayOf<Any>(tabViewId),
        )
    }

    private fun queryFieldOrigin(db: SQLiteDatabase, sensorFieldId: Long): Triple<Long, Int, Int>? {
        db.query(
            TrackingViewsDbHelper.ROWS_TABLE,
            arrayOf(TrackingViewsDbHelper.VIEW_ID, TrackingViewsDbHelper.ROW_NR, TrackingViewsDbHelper.COL_NR),
            "${TrackingViewsDbHelper.ROW_ID}=?",
            arrayOf(sensorFieldId.toString()),
            null,
            null,
            null,
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            return Triple(cursor.getLong(0), cursor.getInt(1), cursor.getInt(2))
        }
    }

    private fun countFieldsInRow(db: SQLiteDatabase, tabViewId: Long, rowNr: Int): Int {
        db.query(
            TrackingViewsDbHelper.ROWS_TABLE,
            arrayOf(TrackingViewsDbHelper.ROW_ID),
            "${TrackingViewsDbHelper.VIEW_ID}=? AND ${TrackingViewsDbHelper.ROW_NR}=?",
            arrayOf(tabViewId.toString(), rowNr.toString()),
            null,
            null,
            null,
        ).use { cursor ->
            return cursor.count
        }
    }

    @JvmStatic
    fun normalizeGrid(db: SQLiteDatabase, tabViewId: Long) {
        val distinctRows = ArrayList<Int>()
        db.query(
            true,
            TrackingViewsDbHelper.ROWS_TABLE,
            arrayOf(TrackingViewsDbHelper.ROW_NR),
            "${TrackingViewsDbHelper.VIEW_ID}=? AND ${TrackingViewsDbHelper.ROW_NR} > 0",
            arrayOf(tabViewId.toString()),
            null,
            null,
            "${TrackingViewsDbHelper.ROW_NR} ASC",
            null,
        ).use { rowCursor ->
            while (rowCursor.moveToNext()) {
                distinctRows.add(rowCursor.getInt(0))
            }
        }

        for (r in distinctRows.indices) {
            val valTemp = ContentValues().apply { put(TrackingViewsDbHelper.ROW_NR, -(r + 1)) }
            db.update(
                TrackingViewsDbHelper.ROWS_TABLE,
                valTemp,
                "${TrackingViewsDbHelper.VIEW_ID}=? AND ${TrackingViewsDbHelper.ROW_NR}=?",
                arrayOf(tabViewId.toString(), distinctRows[r].toString()),
            )
        }
        db.execSQL(
            "UPDATE ${TrackingViewsDbHelper.ROWS_TABLE} " +
                "SET ${TrackingViewsDbHelper.ROW_NR}=- ${TrackingViewsDbHelper.ROW_NR} " +
                "WHERE ${TrackingViewsDbHelper.VIEW_ID}=? AND ${TrackingViewsDbHelper.ROW_NR} < 0",
            arrayOf<Any>(tabViewId),
        )

        reindexColumns(db, tabViewId, distinctRows.size)
        remapSectionDividers(db, tabViewId, distinctRows)
    }

    private fun reindexColumns(db: SQLiteDatabase, tabViewId: Long, rowCount: Int) {
        for (r in 1..rowCount) {
            reindexRowColumns(db, tabViewId, r)
        }
    }

    private fun reindexRowColumns(db: SQLiteDatabase, tabViewId: Long, rowNr: Int) {
        db.query(
            TrackingViewsDbHelper.ROWS_TABLE,
            arrayOf(TrackingViewsDbHelper.ROW_ID),
            "${TrackingViewsDbHelper.VIEW_ID}=? AND ${TrackingViewsDbHelper.ROW_NR}=?",
            arrayOf(tabViewId.toString(), rowNr.toString()),
            null,
            null,
            "${TrackingViewsDbHelper.COL_NR} ASC, ${TrackingViewsDbHelper.ROW_ID} ASC",
        ).use { colCursor ->
            var colIndex = 1
            while (colCursor.moveToNext()) {
                val fieldId = colCursor.getLong(0)
                val colVal = ContentValues().apply { put(TrackingViewsDbHelper.COL_NR, colIndex++) }
                db.update(
                    TrackingViewsDbHelper.ROWS_TABLE,
                    colVal,
                    "${TrackingViewsDbHelper.ROW_ID}=?",
                    arrayOf(fieldId.toString()),
                )
            }
        }
    }

    private fun remapSectionDividers(db: SQLiteDatabase, tabViewId: Long, distinctRows: List<Int>) {
        val dividers = ArrayList<Pair<Long, Int>>()
        db.query(
            TrackingViewsDbHelper.SECTION_DIVIDERS_TABLE,
            arrayOf(TrackingViewsDbHelper.C_ID, TrackingViewsDbHelper.ROW_NR),
            "${TrackingViewsDbHelper.VIEW_ID}=?",
            arrayOf(tabViewId.toString()),
            null,
            null,
            "${TrackingViewsDbHelper.ROW_NR} ASC",
        ).use { divCursor ->
            while (divCursor.moveToNext()) {
                dividers.add(divCursor.getLong(0) to divCursor.getInt(1))
            }
        }
        var parkedNegative = false
        for ((divId, origRow) in dividers) {
            val newRowIndex = distinctRows.indexOf(origRow) + 1
            if (newRowIndex <= 1) {
                db.delete(
                    TrackingViewsDbHelper.SECTION_DIVIDERS_TABLE,
                    "${TrackingViewsDbHelper.C_ID}=?",
                    arrayOf(divId.toString()),
                )
            } else if (newRowIndex != origRow) {
                val divVal = ContentValues().apply { put(TrackingViewsDbHelper.ROW_NR, -newRowIndex) }
                db.update(
                    TrackingViewsDbHelper.SECTION_DIVIDERS_TABLE,
                    divVal,
                    "${TrackingViewsDbHelper.C_ID}=?",
                    arrayOf(divId.toString()),
                )
                parkedNegative = true
            }
        }
        if (parkedNegative) {
            db.execSQL(
                "UPDATE ${TrackingViewsDbHelper.SECTION_DIVIDERS_TABLE} " +
                    "SET ${TrackingViewsDbHelper.ROW_NR}=-${TrackingViewsDbHelper.ROW_NR} " +
                    "WHERE ${TrackingViewsDbHelper.VIEW_ID}=? AND ${TrackingViewsDbHelper.ROW_NR} < 0",
                arrayOf<Any>(tabViewId),
            )
        }
    }

    @JvmStatic
    fun deleteTabView(db: SQLiteDatabase, viewId: Long) {
        db.beginTransaction()
        try {
            val viewMeta = queryViewActivityAndLayoutNr(db, viewId)
            if (viewMeta != null && viewMeta.second >= 0) {
                deleteTabViewIfNotLast(db, viewId, viewMeta.first, viewMeta.second)
            }
        } finally {
            db.endTransaction()
        }
    }

    private fun deleteTabViewIfNotLast(db: SQLiteDatabase, viewId: Long, activityTypeName: String, layoutNr: Int) {
        val tabCount = db.query(
            TrackingViewsDbHelper.VIEWS_TABLE,
            arrayOf(TrackingViewsDbHelper.C_ID),
            "${TrackingViewsDbHelper.ACTIVITY_TYPE}=?",
            arrayOf(activityTypeName),
            null,
            null,
            null,
        ).use { it.count }
        if (tabCount <= 1) {
            Log.w(TAG, "deleteTabView blocked: cannot delete last remaining tab for $activityTypeName")
            return
        }

        val idArg = arrayOf(viewId.toString())
        db.delete(TrackingViewsDbHelper.VIEWS_TABLE, "${TrackingViewsDbHelper.C_ID}=?", idArg)
        db.delete(TrackingViewsDbHelper.ROWS_TABLE, "${TrackingViewsDbHelper.VIEW_ID}=?", idArg)
        db.delete(TrackingViewsDbHelper.SECTION_DIVIDERS_TABLE, "${TrackingViewsDbHelper.VIEW_ID}=?", idArg)

        val execSql =
            "UPDATE ${TrackingViewsDbHelper.VIEWS_TABLE} " +
                "SET ${TrackingViewsDbHelper.LAYOUT_NR} = ${TrackingViewsDbHelper.LAYOUT_NR} - 1 " +
                "WHERE ${TrackingViewsDbHelper.ACTIVITY_TYPE}=? AND ${TrackingViewsDbHelper.LAYOUT_NR} > ?"
        if (DEBUG) Log.i(TAG, "DeleteView viewId=$viewId code: $execSql")
        db.execSQL(execSql, arrayOf<Any>(activityTypeName, layoutNr))
        db.setTransactionSuccessful()
    }

    @JvmStatic
    fun addEmptyTabView(db: SQLiteDatabase, viewId: Long, addAfterLayout: Boolean) {
        db.beginTransaction()
        try {
            val viewMeta = queryViewActivityAndLayoutNr(db, viewId)
            val activityTypeName = viewMeta?.first
            val layoutNr = viewMeta?.second ?: -1
            if (activityTypeName == null || layoutNr < 0) {
                Log.w(TAG, "addEmptyTabView skipped: viewId=$viewId not found or invalid layoutNr=$layoutNr")
                return
            }
            val newLayoutNr = if (addAfterLayout) layoutNr + 1 else layoutNr
            if (DEBUG) {
                Log.i(
                    TAG,
                    "addEmptyView viewId=$viewId, activityType=$activityTypeName, " +
                        "layoutNr=$layoutNr, addAfterLayout=$addAfterLayout, newLayoutNr=$newLayoutNr",
                )
            }
            val sqlCommand =
                "UPDATE ${TrackingViewsDbHelper.VIEWS_TABLE} " +
                    "SET ${TrackingViewsDbHelper.LAYOUT_NR} = ${TrackingViewsDbHelper.LAYOUT_NR} + 1 " +
                    "WHERE ${TrackingViewsDbHelper.ACTIVITY_TYPE}=? AND ${TrackingViewsDbHelper.LAYOUT_NR} >= ?"
            if (DEBUG) Log.i(TAG, "execSQL=$sqlCommand")
            db.execSQL(sqlCommand, arrayOf<Any>(activityTypeName, newLayoutNr))

            val values = ContentValues().apply {
                put(TrackingViewsDbHelper.ACTIVITY_TYPE, activityTypeName)
                put(TrackingViewsDbHelper.NAME, newLayoutNr)
                put(TrackingViewsDbHelper.LAYOUT_NR, newLayoutNr)
                put(TrackingViewsDbHelper.SHOW_LAP_BUTTON, 1)
                put(TrackingViewsDbHelper.SHOW_ELEVATION_PROFILE, 0)
                put(TrackingViewsDbHelper.ELEVATION_PROFILE_SCOPE, 0)
                put(TrackingViewsDbHelper.ELEVATION_PROFILE_LOOKAHEAD, DEFAULT_ELEVATION_LOOKAHEAD_M)
                put(TrackingViewsDbHelper.SHOW_BIKE_BELL, 0)
                put(TrackingViewsDbHelper.SHOW_MMP_CURVE, 0)
                put(TrackingViewsDbHelper.SHOW_RADAR_LIGHT, 0)
            }
            db.insertOrThrow(TrackingViewsDbHelper.VIEWS_TABLE, null, values)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @JvmStatic
    fun moveTabView(db: SQLiteDatabase, viewId: Long, moveLeft: Boolean): Int {
        db.beginTransaction()
        try {
            val activityType = queryActivityTypeForTab(db, viewId)
            val tabIds = ArrayList<Long>()
            db.query(
                TrackingViewsDbHelper.VIEWS_TABLE,
                arrayOf(TrackingViewsDbHelper.C_ID),
                "${TrackingViewsDbHelper.ACTIVITY_TYPE}=?",
                arrayOf(activityType.name),
                null,
                null,
                "${TrackingViewsDbHelper.LAYOUT_NR} ASC, ${TrackingViewsDbHelper.C_ID} ASC",
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    tabIds.add(cursor.getLong(0))
                }
            }
            val currentIndex = tabIds.indexOf(viewId)
            val targetIndex = if (moveLeft) currentIndex - 1 else currentIndex + 1
            val resultIndex = when {
                currentIndex == -1 -> -1
                targetIndex !in tabIds.indices -> currentIndex
                else -> {
                    persistSwappedTabOrder(db, tabIds, currentIndex, targetIndex)
                    db.setTransactionSuccessful()
                    targetIndex
                }
            }
            return resultIndex
        } finally {
            db.endTransaction()
        }
    }

    private fun persistSwappedTabOrder(
        db: SQLiteDatabase,
        tabIds: MutableList<Long>,
        currentIndex: Int,
        targetIndex: Int,
    ) {
        Collections.swap(tabIds, currentIndex, targetIndex)
        for (i in tabIds.indices) {
            val values = ContentValues().apply { put(TrackingViewsDbHelper.LAYOUT_NR, i + 1) }
            db.update(
                TrackingViewsDbHelper.VIEWS_TABLE,
                values,
                "${TrackingViewsDbHelper.C_ID}=?",
                arrayOf(tabIds[i].toString()),
            )
        }
    }

    @JvmStatic
    fun copyTabViewToActivityTypes(
        db: SQLiteDatabase,
        sourceViewId: Long,
        targetTypes: List<ActivityType>,
    ): List<Long> {
        val newViewIds = ArrayList<Long>()
        if (targetTypes.isEmpty()) return newViewIds

        val sourceIdArg = arrayOf(sourceViewId.toString())
        db.beginTransaction()
        try {
            val sourceViewValues = readSingleViewRowWithoutId(db, sourceIdArg)
            if (sourceViewValues == null) {
                Log.e(TAG, "copyTabViewToActivityTypes: sourceViewId $sourceViewId not found")
            } else {
                cloneTabToActivityTypes(db, sourceViewValues, sourceIdArg, targetTypes, newViewIds)
                db.setTransactionSuccessful()
            }
        } finally {
            db.endTransaction()
        }
        return newViewIds
    }

    private fun cloneTabToActivityTypes(
        db: SQLiteDatabase,
        sourceViewValues: ContentValues,
        sourceIdArg: Array<String>,
        targetTypes: List<ActivityType>,
        newViewIds: MutableList<Long>,
    ) {
        val sourceRows = readRowsWithoutKey(
            db,
            TrackingViewsDbHelper.ROWS_TABLE,
            sourceIdArg,
            TrackingViewsDbHelper.ROW_ID,
        )
        val sourceDividers = readRowsWithoutKey(
            db,
            TrackingViewsDbHelper.SECTION_DIVIDERS_TABLE,
            sourceIdArg,
            TrackingViewsDbHelper.C_ID,
        )
        for (targetType in targetTypes) {
            val nextLayoutNr = getMaxLayoutNr(db, targetType) + 1
            val viewValues = ContentValues(sourceViewValues).apply {
                put(TrackingViewsDbHelper.ACTIVITY_TYPE, targetType.name)
                put(TrackingViewsDbHelper.LAYOUT_NR, nextLayoutNr)
            }
            val newViewId = db.insert(TrackingViewsDbHelper.VIEWS_TABLE, null, viewValues)
            if (newViewId == -1L) {
                Log.e(TAG, "copyTabViewToActivityTypes: Failed to insert new view for $targetType")
                continue
            }
            newViewIds.add(newViewId)
            insertClonedChildren(db, TrackingViewsDbHelper.ROWS_TABLE, sourceRows, newViewId)
            insertClonedChildren(db, TrackingViewsDbHelper.SECTION_DIVIDERS_TABLE, sourceDividers, newViewId)
        }
    }

    private fun queryViewActivityAndLayoutNr(db: SQLiteDatabase, viewId: Long): Pair<String, Int>? {
        return db.query(
            TrackingViewsDbHelper.VIEWS_TABLE,
            arrayOf(TrackingViewsDbHelper.ACTIVITY_TYPE, TrackingViewsDbHelper.LAYOUT_NR),
            "${TrackingViewsDbHelper.C_ID}=?",
            arrayOf(viewId.toString()),
            null,
            null,
            null,
        ).use { cursor ->
            val activityType = if (cursor.moveToFirst()) cursor.getString(0) else null
            activityType?.let { Pair(it, cursor.getInt(1)) }
        }
    }

    private fun queryActivityTypeForTab(db: SQLiteDatabase, tabViewId: Long): ActivityType {
        db.query(
            TrackingViewsDbHelper.VIEWS_TABLE,
            arrayOf(TrackingViewsDbHelper.ACTIVITY_TYPE),
            "${TrackingViewsDbHelper.C_ID}=?",
            arrayOf(tabViewId.toString()),
            null,
            null,
            null,
        ).use { cursor ->
            if (!cursor.moveToFirst()) return ActivityType.getDefaultActivityType()
            return EnumUtils.safeValueOf(
                ActivityType::class.java,
                cursor.getString(0),
                ActivityType.getDefaultActivityType(),
                TAG,
            )
        }
    }

    private fun readSingleViewRowWithoutId(db: SQLiteDatabase, sourceIdArg: Array<String>): ContentValues? {
        db.query(
            TrackingViewsDbHelper.VIEWS_TABLE,
            null,
            "${TrackingViewsDbHelper.C_ID}=?",
            sourceIdArg,
            null,
            null,
            null,
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            return cursorRowToContentValues(cursor).apply { remove(TrackingViewsDbHelper.C_ID) }
        }
    }

    private fun readRowsWithoutKey(
        db: SQLiteDatabase,
        table: String,
        sourceIdArg: Array<String>,
        keyCol: String,
    ): List<ContentValues> {
        val result = ArrayList<ContentValues>()
        db.query(
            table,
            null,
            "${TrackingViewsDbHelper.VIEW_ID}=?",
            sourceIdArg,
            null,
            null,
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result.add(cursorRowToContentValues(cursor).apply { remove(keyCol) })
            }
        }
        return result
    }

    private fun insertClonedChildren(
        db: SQLiteDatabase,
        table: String,
        rows: List<ContentValues>,
        newViewId: Long,
    ) {
        for (rowVals in rows) {
            val cloned = ContentValues(rowVals).apply { put(TrackingViewsDbHelper.VIEW_ID, newViewId) }
            if (db.insert(table, null, cloned) == -1L) {
                throw android.database.sqlite.SQLiteException(
                    "Failed to clone row into $table for viewId=$newViewId"
                )
            }
        }
    }

    private fun getMaxLayoutNr(db: SQLiteDatabase, activityType: ActivityType): Int {
        val query =
            "SELECT MAX(${TrackingViewsDbHelper.LAYOUT_NR}) FROM ${TrackingViewsDbHelper.VIEWS_TABLE} " +
                "WHERE ${TrackingViewsDbHelper.ACTIVITY_TYPE}=?"
        db.rawQuery(query, arrayOf(activityType.name)).use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) {
                return cursor.getInt(0)
            }
        }
        return 0
    }

    private fun cursorRowToContentValues(cursor: Cursor): ContentValues {
        val values = ContentValues()
        for (i in 0 until cursor.columnCount) {
            val colName = cursor.getColumnName(i)
            if (cursor.isNull(i)) {
                values.putNull(colName)
            } else {
                when (cursor.getType(i)) {
                    Cursor.FIELD_TYPE_INTEGER -> values.put(colName, cursor.getLong(i))
                    Cursor.FIELD_TYPE_FLOAT -> values.put(colName, cursor.getDouble(i))
                    Cursor.FIELD_TYPE_STRING -> values.put(colName, cursor.getString(i))
                    Cursor.FIELD_TYPE_BLOB -> values.put(colName, cursor.getBlob(i))
                }
            }
        }
        return values
    }
}
