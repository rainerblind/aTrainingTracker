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

/**
 * Immutable snapshot of persisted workout counters restored from `WorkoutRepository` when
 * resuming an interrupted or paused tracking session (`REQ-TRK-026`, `REQ-STB-025`, `REQ-PRO-143.4`).
 */
data class ResumedWorkoutState @JvmOverloads constructor(
    @JvmField val baseFileName: String,
    @JvmField val workoutId: Long,
    @JvmField val timeTotalS: Int,
    @JvmField val timeActiveS: Int,
    @JvmField val calories: Int,
    @JvmField val lapNr: Int,
    @JvmField val distanceTotalM: Double,
    @JvmField val ascent: Double = 0.0,
    @JvmField val descent: Double = 0.0,
    @JvmField val timeLapS: Int = timeActiveS,
    @JvmField val distanceLapM: Double = distanceTotalM,
    @JvmField val lastAltitudeM: Double = Double.NaN
)
