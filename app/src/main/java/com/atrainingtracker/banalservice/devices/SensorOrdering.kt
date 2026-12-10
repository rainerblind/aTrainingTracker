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

package com.atrainingtracker.banalservice.devices

import com.atrainingtracker.banalservice.BSportType

/**
 * Pure domain ordering rules for sport-specific sensor precedence (`REQ-UI-283`, `REQ-SET-147.5`).
 *
 * Lives in `banalservice/devices/` so persistence and UI layers share identical priority ordering
 * without introducing upward `banalservice/database -> ui/` dependencies.
 */
object SensorOrdering {
    private const val RANK_PRIMARY = 10
    private const val RANK_COMBO = 20
    private const val RANK_SPEED = 30
    private const val RANK_CADENCE = 40
    private const val RANK_RADAR = 45
    private const val RANK_BIKE_OTHER = 50
    private const val RANK_HRM = 100
    private const val RANK_ENVIRONMENT = 110
    private const val RANK_SHARED = 120
    private const val RANK_DEFAULT = 200

    @JvmStatic
    fun isBikeSensor(deviceType: DeviceType?): Boolean = when (deviceType) {
        DeviceType.BIKE_SPEED,
        DeviceType.BIKE_CADENCE,
        DeviceType.BIKE_SPEED_AND_CADENCE,
        DeviceType.BIKE_POWER,
        DeviceType.BIKE_RADAR -> true
        else -> false
    }

    @JvmStatic
    fun isRunSensor(deviceType: DeviceType?): Boolean = deviceType == DeviceType.RUN_SPEED

    @JvmStatic
    @Suppress("DEPRECATION")
    fun isSharedSensor(deviceType: DeviceType?): Boolean = when (deviceType) {
        DeviceType.HRM,
        DeviceType.ENVIRONMENT,
        DeviceType.CLOCK,
        DeviceType.BATTERY,
        DeviceType.SPEED_AND_LOCATION_GPS,
        DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED,
        DeviceType.ATT_FUSED,
        DeviceType.SPEED_AND_LOCATION_ATT_FUSED,
        DeviceType.ALTITUDE_AND_SLOPE_ATT_FUSED -> true
        else -> false
    }

    /**
     * Returns the integer priority rank for [deviceType] in [sportType] (lower = higher priority).
     */
    @JvmStatic
    fun getPriorityRank(deviceType: DeviceType?, sportType: BSportType): Int {
        if (deviceType == null) return RANK_DEFAULT

        return when (sportType) {
            BSportType.BIKE -> when (deviceType) {
                DeviceType.BIKE_POWER -> RANK_PRIMARY
                DeviceType.BIKE_SPEED_AND_CADENCE -> RANK_COMBO
                DeviceType.BIKE_SPEED -> RANK_SPEED
                DeviceType.BIKE_CADENCE -> RANK_CADENCE
                DeviceType.BIKE_RADAR -> RANK_RADAR
                else -> when {
                    isBikeSensor(deviceType) -> RANK_BIKE_OTHER
                    deviceType == DeviceType.HRM -> RANK_HRM
                    deviceType == DeviceType.ENVIRONMENT -> RANK_ENVIRONMENT
                    isSharedSensor(deviceType) -> RANK_SHARED
                    else -> RANK_DEFAULT
                }
            }
            BSportType.RUN -> when (deviceType) {
                DeviceType.RUN_SPEED -> RANK_PRIMARY
                else -> when {
                    isRunSensor(deviceType) -> RANK_COMBO
                    deviceType == DeviceType.HRM -> RANK_HRM
                    deviceType == DeviceType.ENVIRONMENT -> RANK_ENVIRONMENT
                    isSharedSensor(deviceType) -> RANK_SHARED
                    else -> RANK_DEFAULT
                }
            }
            else -> RANK_DEFAULT
        }
    }

    /**
     * Deterministic comparator kernel: priority rank -> case-insensitive name -> ID ascending.
     */
    @JvmStatic
    fun compareSensors(
        type1: DeviceType?,
        name1: String?,
        id1: Long,
        type2: DeviceType?,
        name2: String?,
        id2: Long,
        sportType: BSportType
    ): Int {
        val rankCmp = getPriorityRank(type1, sportType).compareTo(getPriorityRank(type2, sportType))
        val nameCmp = String.CASE_INSENSITIVE_ORDER.compare(name1 ?: "", name2 ?: "")
        return when {
            rankCmp != 0 -> rankCmp
            nameCmp != 0 -> nameCmp
            else -> id1.compareTo(id2)
        }
    }
}
