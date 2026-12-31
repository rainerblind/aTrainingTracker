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

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import com.atrainingtracker.banalservice.ActivityType
import com.atrainingtracker.banalservice.filters.FilterType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.TrackingViewsDatabaseManager.SensorFieldRecord
import com.atrainingtracker.trainingtracker.database.TrackingViewsDatabaseManager.TrackingViewRecord
import com.atrainingtracker.trainingtracker.database.TrackingViewsDatabaseManager.TrackingViewsDbHelper
import com.atrainingtracker.util.safeEnumValueOf

/**
 * Typed SQLite query and shared cursor-mapping helper for [TrackingViewsDatabaseManager]
 * (`REQ-DAT-058.2`, `§2.1`, `§2.5`). Resides strictly in `trainingtracker/database/` with zero
 * upward layer dependencies.
 */
internal object TrackingViewsQueryHelper {
    private const val TAG = "TrackingViewsQueryHelper"
    private const val DEFAULT_GRAPH_HORIZON_S = 300
    private const val MIN_ELEVATION_LOOKAHEAD_M = 500
    private const val DEFAULT_ELEVATION_LOOKAHEAD_M = 2000

    private val VIEW_PROJECTION = arrayOf(
        TrackingViewsDbHelper.C_ID,
        TrackingViewsDbHelper.NAME,
        TrackingViewsDbHelper.SHOW_MAP,
        TrackingViewsDbHelper.SHOW_LAP_BUTTON,
        TrackingViewsDbHelper.SHOW_LIVE_SEGMENTS,
        TrackingViewsDbHelper.SHOW_ELEVATION_PROFILE,
        TrackingViewsDbHelper.SHOW_LIVE_CLIMBS,
        TrackingViewsDbHelper.SHOW_NAVIGATION_HINTS,
        TrackingViewsDbHelper.ELEVATION_PROFILE_SCOPE,
        TrackingViewsDbHelper.ELEVATION_PROFILE_LOOKAHEAD,
        TrackingViewsDbHelper.SHOW_BIKE_BELL,
        TrackingViewsDbHelper.SHOW_MMP_CURVE,
        TrackingViewsDbHelper.SHOW_RADAR_LIGHT
    )

    @JvmStatic
    fun getTrackingView(db: SQLiteDatabase, tabViewId: Long): TrackingViewRecord? {
        val cursor: Cursor? = db.query(
            TrackingViewsDbHelper.VIEWS_TABLE,
            VIEW_PROJECTION,
            "${TrackingViewsDbHelper.C_ID}=?",
            arrayOf(tabViewId.toString()),
            null,
            null,
            null
        )
        return cursor?.use { c -> if (c.moveToFirst()) mapTrackingViewRecord(c) else null }
    }

    @JvmStatic
    fun getTrackingViews(db: SQLiteDatabase, activityType: ActivityType): List<TrackingViewRecord> {
        val cursor: Cursor? = db.query(
            TrackingViewsDbHelper.VIEWS_TABLE,
            VIEW_PROJECTION,
            "${TrackingViewsDbHelper.ACTIVITY_TYPE}=?",
            arrayOf(activityType.name),
            null,
            null,
            "${TrackingViewsDbHelper.LAYOUT_NR} ASC"
        )
        return cursor?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(mapTrackingViewRecord(c))
                }
            }
        } ?: emptyList()
    }

    @JvmStatic
    fun getSensorFieldRecordsForView(db: SQLiteDatabase, tabViewId: Long): List<SensorFieldRecord> {
        val cursor: Cursor? = db.query(
            TrackingViewsDbHelper.ROWS_TABLE,
            null,
            "${TrackingViewsDbHelper.VIEW_ID}=?",
            arrayOf(tabViewId.toString()),
            null,
            null,
            "${TrackingViewsDbHelper.ROW_NR} ASC, ${TrackingViewsDbHelper.COL_NR} ASC"
        )
        return cursor?.use { c ->
            buildList {
                if (c.moveToFirst()) {
                    do {
                        add(mapSensorFieldRecord(c))
                    } while (c.moveToNext())
                }
            }
        } ?: emptyList()
    }

    @JvmStatic
    fun getSensorFieldRecord(db: SQLiteDatabase, sensorFieldId: Long): SensorFieldRecord? {
        val cursor: Cursor? = db.query(
            TrackingViewsDbHelper.ROWS_TABLE,
            null,
            "${TrackingViewsDbHelper.ROW_ID}=?",
            arrayOf(sensorFieldId.toString()),
            null,
            null,
            null
        )
        return cursor?.use { c -> if (c.moveToFirst()) mapSensorFieldRecord(c) else null }
    }

    @JvmStatic
    @Suppress("TooGenericExceptionCaught")
    fun hasAnyViewWithMmpCurve(db: SQLiteDatabase): Boolean = try {
        val cursor: Cursor? = db.query(
            TrackingViewsDbHelper.VIEWS_TABLE,
            arrayOf(TrackingViewsDbHelper.C_ID),
            "${TrackingViewsDbHelper.SHOW_MMP_CURVE}=1",
            null,
            null,
            null,
            null,
            "1"
        )
        cursor?.use { it.moveToFirst() } ?: false
    } catch (e: Exception) {
        Log.w(TAG, "hasAnyViewWithMmpCurve failed: ${e.message}")
        false
    }

    private fun mapTrackingViewRecord(c: Cursor): TrackingViewRecord {
        val id = c.getLong(c.getColumnIndexOrThrow(TrackingViewsDbHelper.C_ID))
        val rawName = c.getString(c.getColumnIndexOrThrow(TrackingViewsDbHelper.NAME)) ?: ""
        val showMap = c.getInt(c.getColumnIndexOrThrow(TrackingViewsDbHelper.SHOW_MAP)) == 1
        val showLap = c.getInt(c.getColumnIndexOrThrow(TrackingViewsDbHelper.SHOW_LAP_BUTTON)) == 1
        val showLiveSeg = c.getInt(c.getColumnIndexOrThrow(TrackingViewsDbHelper.SHOW_LIVE_SEGMENTS)) == 1
        val showElev = c.getInt(c.getColumnIndexOrThrow(TrackingViewsDbHelper.SHOW_ELEVATION_PROFILE)) == 1
        val showLiveClimbs = c.optionalBoolean(TrackingViewsDbHelper.SHOW_LIVE_CLIMBS, defaultValue = true)
        val showNavHints = c.optionalBoolean(TrackingViewsDbHelper.SHOW_NAVIGATION_HINTS, defaultValue = true)
        val scopeIdx = c.getColumnIndex(TrackingViewsDbHelper.ELEVATION_PROFILE_SCOPE)
        val elevScopeDbValue = if (scopeIdx != -1) c.getInt(scopeIdx) else 0
        val lookaheadIdx = c.getColumnIndex(TrackingViewsDbHelper.ELEVATION_PROFILE_LOOKAHEAD)
        val elevLookahead = if (lookaheadIdx != -1) {
            c.getInt(lookaheadIdx).coerceAtLeast(MIN_ELEVATION_LOOKAHEAD_M)
        } else {
            DEFAULT_ELEVATION_LOOKAHEAD_M
        }
        val showBell = c.optionalBoolean(TrackingViewsDbHelper.SHOW_BIKE_BELL, defaultValue = false)
        val showMmp = c.optionalBoolean(TrackingViewsDbHelper.SHOW_MMP_CURVE, defaultValue = false)
        val showRadarLight = c.optionalBoolean(TrackingViewsDbHelper.SHOW_RADAR_LIGHT, defaultValue = false)
        return TrackingViewRecord(
            id,
            rawName,
            showMap,
            showLap,
            showLiveSeg,
            showElev,
            showLiveClimbs,
            showNavHints,
            elevScopeDbValue,
            elevLookahead,
            showBell,
            showMmp,
            showRadarLight
        )
    }

    private fun mapSensorFieldRecord(c: Cursor): SensorFieldRecord {
        val sensorFieldId = c.getLong(c.getColumnIndexOrThrow(TrackingViewsDbHelper.ROW_ID))
        val rowNr = c.getInt(c.getColumnIndexOrThrow(TrackingViewsDbHelper.ROW_NR))
        val colNr = c.getInt(c.getColumnIndexOrThrow(TrackingViewsDbHelper.COL_NR))
        val viewSize = safeEnumValueOf(
            c.getString(c.getColumnIndexOrThrow(TrackingViewsDbHelper.VIEW_SIZE)),
            ViewSize.NORMAL
        )
        val sensorType = safeEnumValueOf(
            c.getString(c.getColumnIndexOrThrow(TrackingViewsDbHelper.SENSOR_TYPE)),
            SensorType.TIME_ACTIVE
        )
        val filterType = safeEnumValueOf(
            c.getString(c.getColumnIndexOrThrow(TrackingViewsDbHelper.FILTER_TYPE)),
            FilterType.INSTANTANEOUS
        )
        val filterConstant = c.getDouble(c.getColumnIndexOrThrow(TrackingViewsDbHelper.FILTER_CONSTANT))
        val sourceDeviceId = c.getLong(c.getColumnIndexOrThrow(TrackingViewsDbHelper.SOURCE_DEVICE_ID))
        val showValue = c.optionalNonNullBoolean(TrackingViewsDbHelper.SHOW_VALUE, defaultValue = true)
        val showBar = c.optionalNonNullBoolean(
            TrackingViewsDbHelper.SHOW_BAR,
            defaultValue = TrackingViewsDbHelper.isBarSupportedSensorType(sensorType)
        )
        val colWeightIdx = c.getColumnIndex(TrackingViewsDbHelper.COL_WEIGHT)
        val colWeight = if (colWeightIdx != -1 && !c.isNull(colWeightIdx)) {
            c.getFloat(colWeightIdx).takeIf { it > 0f } ?: 1.0f
        } else {
            1.0f
        }
        val showGraph = c.optionalNonNullBoolean(TrackingViewsDbHelper.SHOW_GRAPH, defaultValue = false)
        val horizonIdx = c.getColumnIndex(TrackingViewsDbHelper.GRAPH_HORIZON_S)
        val graphHorizonSeconds = if (horizonIdx != -1 && !c.isNull(horizonIdx)) {
            c.getInt(horizonIdx)
        } else {
            DEFAULT_GRAPH_HORIZON_S
        }
        val graphColorIdx = c.getColumnIndex(TrackingViewsDbHelper.GRAPH_COLOR)
        val graphColor = if (graphColorIdx != -1 && !c.isNull(graphColorIdx)) {
            c.getString(graphColorIdx) ?: TrackingViewsDbHelper.DEFAULT_GRAPH_COLOR
        } else {
            TrackingViewsDbHelper.DEFAULT_GRAPH_COLOR
        }
        return SensorFieldRecord(
            sensorFieldId,
            rowNr,
            colNr,
            viewSize,
            sensorType,
            filterType,
            filterConstant,
            sourceDeviceId,
            showValue,
            showBar,
            showGraph,
            graphHorizonSeconds,
            colWeight,
            graphColor
        )
    }

    private fun Cursor.optionalBoolean(columnName: String, defaultValue: Boolean): Boolean {
        val idx = getColumnIndex(columnName)
        return if (idx != -1) getInt(idx) == 1 else defaultValue
    }

    private fun Cursor.optionalNonNullBoolean(columnName: String, defaultValue: Boolean): Boolean {
        val idx = getColumnIndex(columnName)
        return if (idx != -1 && !isNull(idx)) getInt(idx) == 1 else defaultValue
    }
}
