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

package com.atrainingtracker.banalservice.filters

import com.atrainingtracker.banalservice.sensor.SensorType

data class FilterData @JvmOverloads constructor(
    @JvmField val deviceName: String?,
    @JvmField val sensorType: SensorType,
    @JvmField val filterType: FilterType,
    @JvmField val filterConstant: Double,
    @JvmField val deviceId: Long = -1L
) {
    val hashKey: String
        get() {
            val deviceKey = if (deviceId > 0L) "id:$deviceId" else deviceName
            return "$deviceKey-${sensorType.name}-${filterType.name}-$filterConstant"
        }

    /** Returns an immutable normalized copy forcing INSTANTANEOUS when filtering is unsupported (REQ-TRK-102.3). */
    fun normalized(): FilterData =
        if (!sensorType.filteringPossible && filterType != FilterType.INSTANTANEOUS) {
            copy(filterType = FilterType.INSTANTANEOUS)
        } else {
            this
        }
}
