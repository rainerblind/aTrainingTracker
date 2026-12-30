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

import com.atrainingtracker.trainingtracker.database.TrackingViewsDatabaseManager.TrackingViewsDbHelper

/**
 * Legacy SQLite CREATE TABLE DDL fixtures moved out of production [TrackingViewsDbHelper]
 * so migration contract tests can seed historical schema versions without retaining dead DDL in production.
 */
object TrackingViewsLegacySchemaFixtures {
    const val CREATE_VIEWS_TABLE_V3: String =
        "create table ${TrackingViewsDbHelper.VIEWS_TABLE} (" +
            "${TrackingViewsDbHelper.C_ID} INTEGER PRIMARY KEY AUTOINCREMENT, " +
            "${TrackingViewsDbHelper.ACTIVITY_TYPE} text, " +
            "${TrackingViewsDbHelper.NAME} text, " +
            "${TrackingViewsDbHelper.LAYOUT_NR} int, " +
            "${TrackingViewsDbHelper.NEXT_POSITION} int, " +
            "${TrackingViewsDbHelper.SHOW_LAP_BUTTON} int, " +
            "${TrackingViewsDbHelper.SHOW_MAP} int)"

    const val CREATE_VIEWS_TABLE_V9: String =
        "create table ${TrackingViewsDbHelper.VIEWS_TABLE} (" +
            "${TrackingViewsDbHelper.C_ID} INTEGER PRIMARY KEY AUTOINCREMENT, " +
            "${TrackingViewsDbHelper.ACTIVITY_TYPE} text, " +
            "${TrackingViewsDbHelper.NAME} text, " +
            "${TrackingViewsDbHelper.LAYOUT_NR} int, " +
            "${TrackingViewsDbHelper.NEXT_POSITION} int, " +
            "${TrackingViewsDbHelper.SHOW_LAP_BUTTON} int, " +
            "${TrackingViewsDbHelper.SHOW_MAP} int, " +
            "FullScreen int, " +
            "SystemSetting int, " +
            "Day int, " +
            "Night int, " +
            "${TrackingViewsDbHelper.SHOW_LIVE_SEGMENTS} int)"

    const val CREATE_VIEWS_TABLE_V13: String =
        "create table ${TrackingViewsDbHelper.VIEWS_TABLE} (" +
            "${TrackingViewsDbHelper.C_ID} INTEGER PRIMARY KEY AUTOINCREMENT, " +
            "${TrackingViewsDbHelper.ACTIVITY_TYPE} text, " +
            "${TrackingViewsDbHelper.NAME} text, " +
            "${TrackingViewsDbHelper.LAYOUT_NR} int, " +
            "${TrackingViewsDbHelper.NEXT_POSITION} int, " +
            "${TrackingViewsDbHelper.SHOW_LAP_BUTTON} int, " +
            "${TrackingViewsDbHelper.SHOW_MAP} int, " +
            "FullScreen int, " +
            "SystemSetting int, " +
            "Day int, " +
            "Night int, " +
            "${TrackingViewsDbHelper.SHOW_LIVE_SEGMENTS} int, " +
            "${TrackingViewsDbHelper.SHOW_ELEVATION_PROFILE} int, " +
            "${TrackingViewsDbHelper.SHOW_LIVE_CLIMBS} int, " +
            "${TrackingViewsDbHelper.SHOW_NAVIGATION_HINTS} int, " +
            "${TrackingViewsDbHelper.ELEVATION_PROFILE_SCOPE} int, " +
            "${TrackingViewsDbHelper.ELEVATION_PROFILE_LOOKAHEAD} int)"

    const val CREATE_VIEWS_TABLE_V15: String =
        "create table ${TrackingViewsDbHelper.VIEWS_TABLE} (" +
            "${TrackingViewsDbHelper.C_ID} INTEGER PRIMARY KEY AUTOINCREMENT, " +
            "${TrackingViewsDbHelper.ACTIVITY_TYPE} text, " +
            "${TrackingViewsDbHelper.NAME} text, " +
            "${TrackingViewsDbHelper.LAYOUT_NR} int, " +
            "${TrackingViewsDbHelper.NEXT_POSITION} int, " +
            "${TrackingViewsDbHelper.SHOW_LAP_BUTTON} int, " +
            "${TrackingViewsDbHelper.SHOW_MAP} int, " +
            "FullScreen int, " +
            "SystemSetting int, " +
            "Day int, " +
            "Night int, " +
            "${TrackingViewsDbHelper.SHOW_LIVE_SEGMENTS} int, " +
            "${TrackingViewsDbHelper.SHOW_ELEVATION_PROFILE} int, " +
            "${TrackingViewsDbHelper.SHOW_LIVE_CLIMBS} int, " +
            "${TrackingViewsDbHelper.SHOW_NAVIGATION_HINTS} int, " +
            "${TrackingViewsDbHelper.ELEVATION_PROFILE_SCOPE} int, " +
            "${TrackingViewsDbHelper.ELEVATION_PROFILE_LOOKAHEAD} int, " +
            "${TrackingViewsDbHelper.SHOW_BIKE_BELL} int)"

    const val CREATE_VIEWS_TABLE_V20: String =
        "create table ${TrackingViewsDbHelper.VIEWS_TABLE} (" +
            "${TrackingViewsDbHelper.C_ID} INTEGER PRIMARY KEY AUTOINCREMENT, " +
            "${TrackingViewsDbHelper.ACTIVITY_TYPE} text, " +
            "${TrackingViewsDbHelper.NAME} text, " +
            "${TrackingViewsDbHelper.LAYOUT_NR} int, " +
            "${TrackingViewsDbHelper.NEXT_POSITION} int, " +
            "${TrackingViewsDbHelper.SHOW_LAP_BUTTON} int, " +
            "${TrackingViewsDbHelper.SHOW_MAP} int, " +
            "FullScreen int, " +
            "SystemSetting int, " +
            "Day int, " +
            "Night int, " +
            "${TrackingViewsDbHelper.SHOW_LIVE_SEGMENTS} int, " +
            "${TrackingViewsDbHelper.SHOW_ELEVATION_PROFILE} int, " +
            "${TrackingViewsDbHelper.SHOW_LIVE_CLIMBS} int, " +
            "${TrackingViewsDbHelper.SHOW_NAVIGATION_HINTS} int, " +
            "${TrackingViewsDbHelper.ELEVATION_PROFILE_SCOPE} int, " +
            "${TrackingViewsDbHelper.ELEVATION_PROFILE_LOOKAHEAD} int, " +
            "${TrackingViewsDbHelper.SHOW_BIKE_BELL} int, " +
            "${TrackingViewsDbHelper.SHOW_MMP_CURVE} int DEFAULT 0)"

    const val CREATE_LAYOUTS_TABLE_V3: String =
        "create table ${TrackingViewsDbHelper.ROWS_TABLE} (" +
            "${TrackingViewsDbHelper.ROW_ID} INTEGER PRIMARY KEY AUTOINCREMENT, " +
            "${TrackingViewsDbHelper.VIEW_ID} int, " +
            "${TrackingViewsDbHelper.SENSOR_TYPE} text, " +
            "${TrackingViewsDbHelper.TEXT_SIZE} int)"

    const val CREATE_LAYOUTS_TABLE_V8: String =
        "create table ${TrackingViewsDbHelper.ROWS_TABLE} (" +
            "${TrackingViewsDbHelper.ROW_ID} INTEGER PRIMARY KEY AUTOINCREMENT, " +
            "${TrackingViewsDbHelper.VIEW_ID} int, " +
            "${TrackingViewsDbHelper.ROW_NR} int, " +
            "${TrackingViewsDbHelper.COL_NR} int, " +
            "${TrackingViewsDbHelper.SENSOR_TYPE} text, " +
            "${TrackingViewsDbHelper.TEXT_SIZE} int, " +
            "${TrackingViewsDbHelper.VIEW_SIZE} text, " +
            "${TrackingViewsDbHelper.SOURCE_DEVICE_ID} int, " +
            "${TrackingViewsDbHelper.FILTER_TYPE} text, " +
            "${TrackingViewsDbHelper.FILTER_CONSTANT} real)"

    const val CREATE_LAYOUTS_TABLE_V16: String =
        "create table ${TrackingViewsDbHelper.ROWS_TABLE} (" +
            "${TrackingViewsDbHelper.ROW_ID} INTEGER PRIMARY KEY AUTOINCREMENT, " +
            "${TrackingViewsDbHelper.VIEW_ID} int, " +
            "${TrackingViewsDbHelper.ROW_NR} int, " +
            "${TrackingViewsDbHelper.COL_NR} int, " +
            "${TrackingViewsDbHelper.SENSOR_TYPE} text, " +
            "${TrackingViewsDbHelper.TEXT_SIZE} int, " +
            "${TrackingViewsDbHelper.VIEW_SIZE} text, " +
            "${TrackingViewsDbHelper.SOURCE_DEVICE_ID} int, " +
            "${TrackingViewsDbHelper.FILTER_TYPE} text, " +
            "${TrackingViewsDbHelper.FILTER_CONSTANT} real, " +
            "${TrackingViewsDbHelper.SHOW_VALUE} int DEFAULT 1, " +
            "${TrackingViewsDbHelper.SHOW_BAR} int DEFAULT 0)"

    const val CREATE_LAYOUTS_TABLE_V17: String =
        "create table ${TrackingViewsDbHelper.ROWS_TABLE} (" +
            "${TrackingViewsDbHelper.ROW_ID} INTEGER PRIMARY KEY AUTOINCREMENT, " +
            "${TrackingViewsDbHelper.VIEW_ID} int, " +
            "${TrackingViewsDbHelper.ROW_NR} int, " +
            "${TrackingViewsDbHelper.COL_NR} int, " +
            "${TrackingViewsDbHelper.SENSOR_TYPE} text, " +
            "${TrackingViewsDbHelper.TEXT_SIZE} int, " +
            "${TrackingViewsDbHelper.VIEW_SIZE} text, " +
            "${TrackingViewsDbHelper.SOURCE_DEVICE_ID} int, " +
            "${TrackingViewsDbHelper.FILTER_TYPE} text, " +
            "${TrackingViewsDbHelper.FILTER_CONSTANT} real, " +
            "${TrackingViewsDbHelper.SHOW_VALUE} int DEFAULT 1, " +
            "${TrackingViewsDbHelper.SHOW_BAR} int DEFAULT 0, " +
            "${TrackingViewsDbHelper.COL_WEIGHT} real DEFAULT 1.0)"

    const val CREATE_LAYOUTS_TABLE_V18: String = CREATE_LAYOUTS_TABLE_V17

    const val CREATE_LAYOUTS_TABLE_V19: String =
        "create table ${TrackingViewsDbHelper.ROWS_TABLE} (" +
            "${TrackingViewsDbHelper.ROW_ID} INTEGER PRIMARY KEY AUTOINCREMENT, " +
            "${TrackingViewsDbHelper.VIEW_ID} int, " +
            "${TrackingViewsDbHelper.ROW_NR} int, " +
            "${TrackingViewsDbHelper.COL_NR} int, " +
            "${TrackingViewsDbHelper.SENSOR_TYPE} text, " +
            "${TrackingViewsDbHelper.TEXT_SIZE} int, " +
            "${TrackingViewsDbHelper.VIEW_SIZE} text, " +
            "${TrackingViewsDbHelper.SOURCE_DEVICE_ID} int, " +
            "${TrackingViewsDbHelper.FILTER_TYPE} text, " +
            "${TrackingViewsDbHelper.FILTER_CONSTANT} real, " +
            "${TrackingViewsDbHelper.SHOW_VALUE} int DEFAULT 1, " +
            "${TrackingViewsDbHelper.SHOW_BAR} int DEFAULT 0, " +
            "${TrackingViewsDbHelper.COL_WEIGHT} real DEFAULT 1.0, " +
            "${TrackingViewsDbHelper.SHOW_GRAPH} int DEFAULT 0, " +
            "${TrackingViewsDbHelper.GRAPH_HORIZON_S} int DEFAULT 300)"
}
