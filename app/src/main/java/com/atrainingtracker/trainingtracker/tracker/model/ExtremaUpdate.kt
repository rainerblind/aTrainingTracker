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

package com.atrainingtracker.trainingtracker.tracker.model

import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.google.android.gms.maps.model.LatLng

/**
 * Immutable live extrema update transferred from `TrackerService` to `WorkoutRepository` and
 * `LiveWorkoutCardStateStore` without coupling persistence to `TrackerService` (`REQ-PRO-143.4`).
 */
data class ExtremaUpdate @JvmOverloads constructor(
    @JvmField val type: SensorType,
    @JvmField val extrema: ExtremaType,
    @JvmField val value: Double,
    @JvmField val pos: LatLng?,
    @JvmField val count: Int? = null
)
