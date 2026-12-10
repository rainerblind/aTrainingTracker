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

package com.atrainingtracker.trainingtracker.ui.equipment

import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.SensorOrdering
import com.atrainingtracker.banalservice.ui.devices.devicedata.SimpleSensorInfo

/**
 * UI-layer facade delegating equipment sensor ordering to [SensorOrdering]
 * (`REQ-UI-283`, `TST-UI-243`, `REQ-SET-147.5`, zero DB references).
 */
object EquipmentSensorOrdering {

    @JvmStatic
    fun getPriorityRank(deviceType: DeviceType?, sportType: BSportType): Int =
        SensorOrdering.getPriorityRank(deviceType, sportType)

    @JvmStatic
    fun getComparator(sportType: BSportType): Comparator<SimpleSensorInfo> = Comparator { s1, s2 ->
        if (s1 == null && s2 == null) return@Comparator 0
        if (s1 == null) return@Comparator 1
        if (s2 == null) return@Comparator -1
        SensorOrdering.compareSensors(s1.deviceType, s1.name, s1.id, s2.deviceType, s2.name, s2.id, sportType)
    }

    @JvmStatic
    fun sortSensors(sensors: List<SimpleSensorInfo>, sportType: BSportType): List<SimpleSensorInfo> =
        sensors.sortedWith(getComparator(sportType))
}
