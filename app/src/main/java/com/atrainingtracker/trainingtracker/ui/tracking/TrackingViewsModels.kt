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

package com.atrainingtracker.trainingtracker.ui.tracking

import androidx.compose.runtime.Immutable
import com.atrainingtracker.banalservice.filters.FilterType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.ViewSize

private const val DEFAULT_ELEVATION_PROFILE_LOOKAHEAD_M = 2000
private const val DEFAULT_GRAPH_HORIZON_SECONDS = 300

enum class ElevationProfileScope(val dbValue: Int) {
    FULL_ROUTE(0),
    ROLLING_WINDOW(1);

    companion object {
        fun fromDbValue(value: Int): ElevationProfileScope =
            entries.firstOrNull { it.dbValue == value } ?: FULL_ROUTE
    }
}

@Immutable
data class TrackingViewInfo(
    val tabViewId: Long,
    val name: String,
    val showMap: Boolean,
    val showLapButton: Boolean,
    val showLiveSegments: Boolean,
    val showElevationProfile: Boolean,
    val showLiveClimbs: Boolean = true,
    val showNavigationHints: Boolean = true,
    val elevationProfileScope: ElevationProfileScope = ElevationProfileScope.FULL_ROUTE,
    val elevationProfileLookahead: Int = DEFAULT_ELEVATION_PROFILE_LOOKAHEAD_M,
    val showBikeBell: Boolean = false,
    val showMmpCurve: Boolean = false,
    val showRadarLight: Boolean = false
)

/**
 * Data class representing a horizontal section divider configuration for Cockpit rows (REQ-UI-411).
 */
@Immutable
data class SectionDividerInfo(
    val id: Long = 0,
    val viewId: Long,
    val rowNr: Int,
    val title: String? = null
)

/**
 * Immutable configuration for a single sensor tile rendered in the Tracking Cockpit.
 */
data class SensorFieldConfig(
    val sensorFieldId: Long,
    val rowNr: Int,
    val colNr: Int,
    val viewSize: ViewSize,
    val sensorType: SensorType,
    val filterType: FilterType,
    val filterConstant: Double,
    val sourceDeviceId: Long,
    val sourceDeviceName: String? = null,
    val showValue: Boolean = true,
    val showBar: Boolean = false,
    val showGraph: Boolean = false,
    val graphHorizonSeconds: Int = DEFAULT_GRAPH_HORIZON_SECONDS,
    val colWeight: Float = 1.0f,
    val graphColor: String = "GLOBAL_DEFAULT"
)

/**
 * Domain DTO encapsulating paired device identifier and name lists (REQ-ARC-009.1).
 */
data class DeviceIdAndNameLists(
    val deviceIds: List<Long>?,
    val names: List<String>?
)

enum class ScreenMode {
    /** The screen is used for actively tracking a workout. Long-clicks are handled. */
    TRACKING,
    /** The screen is used for configuring the layout. Normal clicks are handled for editing. */
    CONFIGURATION,
    PREVIEW
}
