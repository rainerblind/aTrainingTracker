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

import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.physiology.PowerOutlierState

/**
 * Persistence-layer contract implemented by UI/domain workout models (such as `WorkoutData`)
 * passed into [WorkoutSummariesDatabaseManager.updateWorkoutData] without upward `database -> ui`
 * imports (`REQ-DAT-055.1`, `ATT-10139`).
 */
interface WorkoutSummaryUpdate {
    val id: Long
    val workoutName: String
    val sportId: Long
    val bSportType: BSportType
    val equipmentId: Long
    val description: String?
    val goal: String?
    val method: String?
    val commute: Boolean
    val trainer: Boolean
    val race: Boolean
    val epic: Boolean
    val excludeFromPrs: Boolean
    val powerOutlierState: PowerOutlierState
    val rpe: Int?
    val feel: Int?
    val source: WorkoutSource
    val uploadToStrava: Int
    val clusterId: Long
    val minLat: Double?
    val minLng: Double?
    val maxLat: Double?
    val maxLng: Double?
}
