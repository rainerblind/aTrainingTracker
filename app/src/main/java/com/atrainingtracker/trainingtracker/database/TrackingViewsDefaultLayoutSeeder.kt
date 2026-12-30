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
import android.util.Log
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.ActivityType
import com.atrainingtracker.banalservice.filters.SensorFilterDefaults
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.TrackingViewsDatabaseManager.TrackingViewsDbHelper
import com.atrainingtracker.trainingtracker.database.TrackingViewsDatabaseManager.TrackingViewsDbHelper.RowData
import java.util.EnumMap
import java.util.LinkedList

/**
 * Default cockpit tab seeding and layout presets extracted from [TrackingViewsDbHelper].
 */
internal object TrackingViewsDefaultLayoutSeeder {
    private const val TAG = "TrackingViewsSeeder"
    private val DEBUG = TrainingApplication.getDebug(false)
    private const val DEFAULT_ELEVATION_LOOKAHEAD_M = 2000
    private const val DEFAULT_GRAPH_HORIZON_S = 300
    private const val LAYOUT_NR_DEFAULT = 1
    private const val LAYOUT_NR_SECOND = 2
    private const val LAYOUT_NR_THIRD = 3
    private const val LAYOUT_NR_FOURTH = 4
    private const val LAYOUT_NR_FIFTH = 5
    private const val ROW_1 = 1
    private const val ROW_2 = 2
    private const val ROW_3 = 3
    private const val ROW_4 = 4
    private const val COL_1 = 1
    private const val COL_2 = 2
    private const val COL_3 = 3
    private const val WEIGHT_STANDARD = 1.0f
    private const val WEIGHT_SLOPE = 0.9f
    private const val WEIGHT_ASCENT = 1.1f
    private const val WEIGHT_MAP_SLOPE = 0.8f
    private const val WEIGHT_POWER_PLUS_POWER = 1.25f
    private const val WEIGHT_POWER_PLUS_CADENCE = 0.90f
    private const val WEIGHT_POWER_PLUS_WORK = 0.85f
    private const val WEIGHT_LAP_TIME = 1.6f
    private const val WEIGHT_LAP_NR = 0.6f
    private const val WEIGHT_LAP_PRIMARY = 1.4f
    private const val WEIGHT_LAP_DISTANCE = 0.9f

    @JvmStatic
    fun seedDefaults(db: SQLiteDatabase, context: Context) {
        if (DEBUG) Log.d(TAG, "filling db")
        val viewMap = createViewMap()
        for (activityType in viewMap.keys) {
            val isCycling = activityType == ActivityType.BIKE_SPEED_AND_CADENCE ||
                activityType == ActivityType.BIKE_POWER
            val startRows = viewMap[activityType] ?: emptyList()
            addDefaultTab(
                db = db,
                activityType = activityType,
                name = context.getString(R.string.text_default),
                layoutNr = LAYOUT_NR_DEFAULT,
                showLapButton = false,
                showMap = false,
                showLiveSegments = true,
                showLiveClimbs = true,
                showNavigationHints = true,
                showBikeBell = isCycling,
                showRadarLight = isCycling,
                showMmpCurve = false,
                rowDataList = startRows,
            )
            if (activityType == ActivityType.BIKE_POWER) {
                seedBikePowerTabs(db, context, activityType)
            } else {
                addDefaultTab(
                    db = db,
                    activityType = activityType,
                    name = context.getString(R.string.tab_map),
                    layoutNr = LAYOUT_NR_SECOND,
                    showLapButton = false,
                    showMap = true,
                    showLiveSegments = false,
                    showLiveClimbs = true,
                    showNavigationHints = true,
                    showBikeBell = isCycling,
                    showRadarLight = isCycling,
                    showMmpCurve = false,
                    rowDataList = getDefaultMapRowDataList(activityType),
                )
                addDefaultTab(
                    db = db,
                    activityType = activityType,
                    name = context.getString(R.string.tab_laps),
                    layoutNr = LAYOUT_NR_THIRD,
                    showLapButton = true,
                    showMap = false,
                    showLiveSegments = false,
                    showLiveClimbs = false,
                    showNavigationHints = false,
                    showBikeBell = isCycling,
                    showRadarLight = isCycling,
                    showMmpCurve = false,
                    rowDataList = getDefaultLapRowDataList(activityType),
                )
            }
        }
        if (DEBUG) Log.d(TAG, "filled db")
    }

    private fun seedBikePowerTabs(db: SQLiteDatabase, context: Context, activityType: ActivityType) {
        addBikePowerTab(
            db, activityType, context.getString(R.string.tab_power), LAYOUT_NR_SECOND,
            getDefaultPowerRowDataList(),
        )
        addBikePowerTab(
            db, activityType, context.getString(R.string.tab_power_plus), LAYOUT_NR_THIRD,
            getDefaultPowerPlusRowDataList(), showMmpCurve = true,
        )
        addBikePowerTab(
            db, activityType, context.getString(R.string.tab_map), LAYOUT_NR_FOURTH,
            getDefaultMapRowDataList(activityType), showMap = true, showLiveClimbs = true,
        )
        addBikePowerTab(
            db, activityType, context.getString(R.string.tab_laps), LAYOUT_NR_FIFTH,
            getDefaultLapRowDataList(activityType), showLapButton = true, showNavigationHints = false,
        )
    }

    @Suppress("LongParameterList")
    private fun addBikePowerTab(
        db: SQLiteDatabase,
        activityType: ActivityType,
        name: String,
        layoutNr: Int,
        rowDataList: List<RowData>,
        showLapButton: Boolean = false,
        showMap: Boolean = false,
        showLiveClimbs: Boolean = false,
        showNavigationHints: Boolean = true,
        showMmpCurve: Boolean = false,
    ) {
        addDefaultTab(
            db = db,
            activityType = activityType,
            name = name,
            layoutNr = layoutNr,
            showLapButton = showLapButton,
            showMap = showMap,
            showLiveSegments = false,
            showLiveClimbs = showLiveClimbs,
            showNavigationHints = showNavigationHints,
            showBikeBell = true,
            showRadarLight = true,
            showMmpCurve = showMmpCurve,
            rowDataList = rowDataList,
        )
    }

    @JvmStatic
    fun ensurePowerTabExistsForBikePower(db: SQLiteDatabase, context: Context?) {
        val powerTabName = context?.getString(R.string.tab_power)?.takeIf { it.isNotEmpty() } ?: "Power"
        db.beginTransaction()
        try {
            val exists = db.query(
                TrackingViewsDbHelper.VIEWS_TABLE,
                arrayOf(TrackingViewsDbHelper.C_ID),
                "${TrackingViewsDbHelper.ACTIVITY_TYPE}=? AND ${TrackingViewsDbHelper.NAME}=?",
                arrayOf(ActivityType.BIKE_POWER.name, powerTabName),
                null,
                null,
                null,
            ).use { cursor -> cursor.moveToFirst() }
            if (!exists) {
                db.execSQL(
                    "UPDATE ${TrackingViewsDbHelper.VIEWS_TABLE} " +
                        "SET ${TrackingViewsDbHelper.LAYOUT_NR} = ${TrackingViewsDbHelper.LAYOUT_NR} + 1 " +
                        "WHERE ${TrackingViewsDbHelper.ACTIVITY_TYPE} = ? AND ${TrackingViewsDbHelper.LAYOUT_NR} >= ?",
                    arrayOf<Any>(ActivityType.BIKE_POWER.name, LAYOUT_NR_SECOND),
                )
                addDefaultTab(
                    db = db,
                    activityType = ActivityType.BIKE_POWER,
                    name = powerTabName,
                    layoutNr = LAYOUT_NR_SECOND,
                    showLapButton = false,
                    showMap = false,
                    showLiveSegments = false,
                    showLiveClimbs = false,
                    showNavigationHints = true,
                    showBikeBell = true,
                    showRadarLight = true,
                    showMmpCurve = false,
                    rowDataList = getDefaultPowerRowDataList(),
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @JvmStatic
    @Suppress("LongParameterList")
    fun addDefaultTab(
        db: SQLiteDatabase,
        activityType: ActivityType,
        name: String?,
        layoutNr: Int,
        showLapButton: Boolean,
        showMap: Boolean,
        showLiveSegments: Boolean,
        showLiveClimbs: Boolean,
        showNavigationHints: Boolean,
        showBikeBell: Boolean,
        showRadarLight: Boolean,
        showMmpCurve: Boolean,
        rowDataList: List<RowData>,
    ): Long {
        if (DEBUG) Log.i(TAG, "addDefaultActivity: activityType=$activityType, layoutNr=$layoutNr")
        val values = buildViewContentValues(
            activityType = activityType,
            name = name,
            layoutNr = layoutNr,
            showLapButton = showLapButton,
            showMap = showMap,
            showLiveSegments = showLiveSegments,
            showLiveClimbs = showLiveClimbs,
            showNavigationHints = showNavigationHints,
            showBikeBell = showBikeBell,
            showRadarLight = showRadarLight,
            showMmpCurve = showMmpCurve,
        )
        val newViewId = db.insert(TrackingViewsDbHelper.VIEWS_TABLE, null, values)
        if (newViewId == -1L) {
            Log.e(TAG, "addDefaultActivity: failed to insert view for $activityType (layoutNr=$layoutNr)")
            return -1L
        }
        for (rowData in rowDataList) {
            insertDefaultRowData(db, newViewId, activityType, rowData, values)
        }
        return newViewId
    }

    private fun Boolean.toSqliteInt(): Int = if (this) 1 else 0

    @Suppress("LongParameterList")
    private fun buildViewContentValues(
        activityType: ActivityType,
        name: String?,
        layoutNr: Int,
        showLapButton: Boolean,
        showMap: Boolean,
        showLiveSegments: Boolean,
        showLiveClimbs: Boolean,
        showNavigationHints: Boolean,
        showBikeBell: Boolean,
        showRadarLight: Boolean,
        showMmpCurve: Boolean,
    ): ContentValues = ContentValues().apply {
        put(TrackingViewsDbHelper.ACTIVITY_TYPE, activityType.name)
        put(TrackingViewsDbHelper.NAME, name)
        put(TrackingViewsDbHelper.LAYOUT_NR, layoutNr)
        put(TrackingViewsDbHelper.NEXT_POSITION, -1)
        put(TrackingViewsDbHelper.SHOW_LAP_BUTTON, showLapButton.toSqliteInt())
        put(TrackingViewsDbHelper.SHOW_MAP, showMap.toSqliteInt())
        put(TrackingViewsDbHelper.SHOW_ELEVATION_PROFILE, showMap.toSqliteInt())
        put(TrackingViewsDbHelper.FULL_SCREEN, 0)
        put(TrackingViewsDbHelper.SYSTEM_SETTING, 1)
        put(TrackingViewsDbHelper.DAY, 0)
        put(TrackingViewsDbHelper.NIGHT, 0)
        put(TrackingViewsDbHelper.SHOW_LIVE_SEGMENTS, showLiveSegments.toSqliteInt())
        put(TrackingViewsDbHelper.SHOW_LIVE_CLIMBS, showLiveClimbs.toSqliteInt())
        put(TrackingViewsDbHelper.SHOW_NAVIGATION_HINTS, showNavigationHints.toSqliteInt())
        put(TrackingViewsDbHelper.ELEVATION_PROFILE_SCOPE, 0)
        put(TrackingViewsDbHelper.ELEVATION_PROFILE_LOOKAHEAD, DEFAULT_ELEVATION_LOOKAHEAD_M)
        put(TrackingViewsDbHelper.SHOW_BIKE_BELL, showBikeBell.toSqliteInt())
        put(TrackingViewsDbHelper.SHOW_MMP_CURVE, showMmpCurve.toSqliteInt())
        put(TrackingViewsDbHelper.SHOW_RADAR_LIGHT, showRadarLight.toSqliteInt())
    }

    private fun insertDefaultRowData(
        db: SQLiteDatabase,
        newViewId: Long,
        activityType: ActivityType,
        rowData: RowData,
        values: ContentValues,
    ) {
        if (DEBUG) Log.i(TAG, "adding new row: newViewId=$newViewId, sensorType=${rowData.sensorType.name}")
        values.clear()
        values.put(TrackingViewsDbHelper.VIEW_ID, newViewId)
        values.put(TrackingViewsDbHelper.ROW_NR, rowData.row)
        values.put(TrackingViewsDbHelper.COL_NR, rowData.col)
        values.put(TrackingViewsDbHelper.SENSOR_TYPE, rowData.sensorType.name)
        values.put(TrackingViewsDbHelper.TEXT_SIZE, 0)
        values.put(TrackingViewsDbHelper.VIEW_SIZE, rowData.viewSize.name)
        val filterConfig = SensorFilterDefaults.getDefaultFilterConfig(rowData.sensorType)
        values.put(TrackingViewsDbHelper.FILTER_TYPE, filterConfig.filterType.name)
        values.put(TrackingViewsDbHelper.FILTER_CONSTANT, filterConfig.filterConstant)
        values.put(TrackingViewsDbHelper.SHOW_VALUE, rowData.showValue.toSqliteInt())
        values.put(TrackingViewsDbHelper.SHOW_BAR, rowData.resolveShowBar(activityType).toSqliteInt())
        values.put(
            TrackingViewsDbHelper.COL_WEIGHT,
            if (rowData.colWeight > 0f) rowData.colWeight else WEIGHT_STANDARD,
        )
        values.put(TrackingViewsDbHelper.SHOW_GRAPH, rowData.showGraph.toSqliteInt())
        values.put(TrackingViewsDbHelper.GRAPH_HORIZON_S, rowData.graphHorizonS)
        values.put(TrackingViewsDbHelper.GRAPH_COLOR, rowData.graphColor)
        if (db.insert(TrackingViewsDbHelper.ROWS_TABLE, null, values) == -1L) {
            throw android.database.sqlite.SQLiteException(
                "Failed to insert default row ${rowData.sensorType.name} for viewId=$newViewId"
            )
        }
    }

    private fun createUnifiedRow1(): MutableList<RowData> = LinkedList<RowData>().apply {
        add(RowData(SensorType.TIME_ACTIVE, ViewSize.XSMALL, ROW_1, COL_1))
        add(RowData(SensorType.DISTANCE_m, ViewSize.XSMALL, ROW_1, COL_2))
        add(RowData(SensorType.TIME_OF_DAY, ViewSize.XSMALL, ROW_1, COL_3))
    }

    @JvmStatic
    fun getDefaultStartRowDataList(activityType: ActivityType): List<RowData> {
        val rows = createUnifiedRow1()
        if (activityType == ActivityType.BIKE_POWER) {
            rows.add(
                RowData(SensorType.POWER, ViewSize.HUGE, ROW_2, COL_1)
                    .withDisplay(true, true)
                    .withGraph(DEFAULT_GRAPH_HORIZON_S, TrackingViewsDbHelper.DYNAMIC_ZONE_GRAPH_COLOR),
            )
            rows.add(RowData(SensorType.SPEED_mps, ViewSize.LARGE, ROW_3, COL_1))
            rows.add(RowData(SensorType.HR, ViewSize.LARGE, ROW_3, COL_2).withDisplay(true, true))
            rows.add(RowData(SensorType.CADENCE, ViewSize.NORMAL, ROW_4, COL_1, WEIGHT_STANDARD))
            rows.add(RowData(SensorType.SLOPE, ViewSize.NORMAL, ROW_4, COL_2, WEIGHT_SLOPE))
            rows.add(RowData(SensorType.ASCENT, ViewSize.NORMAL, ROW_4, COL_3, WEIGHT_ASCENT))
            return rows
        }
        val primary = if (activityType == ActivityType.RUN_SPEED_AND_CADENCE) {
            SensorType.PACE_spm
        } else {
            SensorType.SPEED_mps
        }
        rows.add(RowData(primary, ViewSize.HUGE, ROW_2, COL_1).withGraph(DEFAULT_GRAPH_HORIZON_S))
        rows.add(
            RowData(SensorType.HR, ViewSize.LARGE, ROW_3, COL_1)
                .withDisplay(true, true)
                .withGraph(DEFAULT_GRAPH_HORIZON_S, TrackingViewsDbHelper.DYNAMIC_ZONE_GRAPH_COLOR),
        )
        when (activityType) {
            ActivityType.RUN_SPEED_AND_CADENCE -> {
                rows.add(RowData(SensorType.CADENCE, ViewSize.NORMAL, ROW_4, COL_1))
                rows.add(RowData(SensorType.ASCENT, ViewSize.NORMAL, ROW_4, COL_2))
                rows.add(RowData(SensorType.ALTITUDE, ViewSize.NORMAL, ROW_4, COL_3))
            }
            ActivityType.BIKE_SPEED_AND_CADENCE -> {
                rows.add(RowData(SensorType.CADENCE, ViewSize.NORMAL, ROW_4, COL_1, WEIGHT_STANDARD))
                rows.add(RowData(SensorType.SLOPE, ViewSize.NORMAL, ROW_4, COL_2, WEIGHT_SLOPE))
                rows.add(RowData(SensorType.ASCENT, ViewSize.NORMAL, ROW_4, COL_3, WEIGHT_ASCENT))
            }
            else -> {
                rows.add(RowData(SensorType.ALTITUDE, ViewSize.NORMAL, ROW_4, COL_1, WEIGHT_STANDARD))
                rows.add(RowData(SensorType.SLOPE, ViewSize.NORMAL, ROW_4, COL_2, WEIGHT_SLOPE))
                rows.add(RowData(SensorType.ASCENT, ViewSize.NORMAL, ROW_4, COL_3, WEIGHT_ASCENT))
            }
        }
        return rows
    }

    @JvmStatic
    fun getDefaultPowerRowDataList(): List<RowData> = createUnifiedRow1().apply {
        add(
            RowData(SensorType.POWER, ViewSize.XLARGE, ROW_2, COL_1)
                .withDisplay(true, true)
                .withGraph(DEFAULT_GRAPH_HORIZON_S, TrackingViewsDbHelper.DYNAMIC_ZONE_GRAPH_COLOR),
        )
        add(
            RowData(SensorType.HR, ViewSize.NORMAL, ROW_3, COL_1)
                .withDisplay(true, true)
                .withGraph(DEFAULT_GRAPH_HORIZON_S, TrackingViewsDbHelper.DYNAMIC_ZONE_GRAPH_COLOR),
        )
        add(
            RowData(SensorType.W_PRIME_BAL, ViewSize.NORMAL, ROW_4, COL_1)
                .withDisplay(false, true)
                .withGraph(DEFAULT_GRAPH_HORIZON_S, TrackingViewsDbHelper.DYNAMIC_ZONE_GRAPH_COLOR),
        )
    }

    @JvmStatic
    fun getDefaultPowerPlusRowDataList(): List<RowData> = createUnifiedRow1().apply {
        add(RowData(SensorType.NORMALIZED_POWER, ViewSize.NORMAL, ROW_2, COL_1))
        add(RowData(SensorType.INTENSITY_FACTOR, ViewSize.NORMAL, ROW_2, COL_2))
        add(RowData(SensorType.TSS, ViewSize.NORMAL, ROW_2, COL_3))
        add(RowData(SensorType.PEDAL_POWER_BALANCE, ViewSize.SMALL, ROW_3, COL_1).withDisplay(true, true))
        add(RowData(SensorType.POWER, ViewSize.SMALL, ROW_4, COL_1, WEIGHT_POWER_PLUS_POWER).withDisplay(true, true))
        add(RowData(SensorType.CADENCE, ViewSize.SMALL, ROW_4, COL_2, WEIGHT_POWER_PLUS_CADENCE))
        add(RowData(SensorType.WORK_KJ, ViewSize.SMALL, ROW_4, COL_3, WEIGHT_POWER_PLUS_WORK))
    }

    @JvmStatic
    fun getDefaultMapRowDataList(activityType: ActivityType): List<RowData> {
        val rows = createUnifiedRow1()
        when (activityType) {
            ActivityType.BIKE_POWER -> {
                rows.add(RowData(SensorType.SPEED_mps, ViewSize.NORMAL, ROW_2, COL_1))
                rows.add(RowData(SensorType.POWER, ViewSize.NORMAL, ROW_2, COL_2).withDisplay(true, true))
                rows.add(RowData(SensorType.HR, ViewSize.NORMAL, ROW_2, COL_3).withDisplay(true, true))
            }
            ActivityType.BIKE_SPEED_AND_CADENCE -> {
                rows.add(RowData(SensorType.SPEED_mps, ViewSize.NORMAL, ROW_2, COL_1, WEIGHT_STANDARD))
                rows.add(RowData(SensorType.HR, ViewSize.NORMAL, ROW_2, COL_2, WEIGHT_STANDARD).withDisplay(true, true))
                rows.add(RowData(SensorType.SLOPE, ViewSize.NORMAL, ROW_2, COL_3, WEIGHT_MAP_SLOPE))
            }
            else -> {
                val primary = if (activityType == ActivityType.RUN_SPEED_AND_CADENCE) {
                    SensorType.PACE_spm
                } else {
                    SensorType.SPEED_mps
                }
                rows.add(RowData(primary, ViewSize.NORMAL, ROW_2, COL_1, WEIGHT_STANDARD))
                rows.add(RowData(SensorType.HR, ViewSize.NORMAL, ROW_2, COL_2, WEIGHT_STANDARD).withDisplay(true, true))
                rows.add(RowData(SensorType.ASCENT, ViewSize.NORMAL, ROW_2, COL_3, WEIGHT_SLOPE))
            }
        }
        return rows
    }

    @JvmStatic
    fun getDefaultLapRowDataList(activityType: ActivityType): List<RowData> {
        val rows = createUnifiedRow1()
        rows.add(RowData(SensorType.TIME_LAP, ViewSize.HUGE, ROW_2, COL_1, WEIGHT_LAP_TIME))
        rows.add(RowData(SensorType.LAP_NR, ViewSize.SMALL, ROW_2, COL_2, WEIGHT_LAP_NR))
        if (activityType == ActivityType.BIKE_POWER) {
            rows.add(
                RowData(SensorType.POWER, ViewSize.LARGE, ROW_3, COL_1, WEIGHT_LAP_PRIMARY)
                    .withDisplay(true, true)
                    .withGraph(DEFAULT_GRAPH_HORIZON_S, TrackingViewsDbHelper.DYNAMIC_ZONE_GRAPH_COLOR),
            )
        } else {
            val primary = if (activityType == ActivityType.RUN_SPEED_AND_CADENCE) {
                SensorType.PACE_spm
            } else {
                SensorType.SPEED_mps
            }
            rows.add(
                RowData(primary, ViewSize.LARGE, ROW_3, COL_1, WEIGHT_LAP_PRIMARY)
                    .withGraph(DEFAULT_GRAPH_HORIZON_S),
            )
        }
        rows.add(RowData(SensorType.DISTANCE_m_LAP, ViewSize.NORMAL, ROW_3, COL_2, WEIGHT_LAP_DISTANCE))
        rows.add(RowData(SensorType.HR, ViewSize.NORMAL, ROW_4, COL_1).withDisplay(true, true))
        val secondarySensor = if (activityType == ActivityType.GENERIC_HR) SensorType.ASCENT else SensorType.CADENCE
        rows.add(RowData(secondarySensor, ViewSize.NORMAL, ROW_4, COL_2))
        return rows
    }

    @JvmStatic
    fun createViewMap(): EnumMap<ActivityType, List<RowData>> {
        if (DEBUG) Log.d(TAG, "createViewMap")
        val viewMap = EnumMap<ActivityType, List<RowData>>(ActivityType::class.java)
        for (type in ActivityType.values()) {
            viewMap[type] = getDefaultStartRowDataList(type)
        }
        return viewMap
    }
}
