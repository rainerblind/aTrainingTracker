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

package com.atrainingtracker.trainingtracker.repositories

import android.content.Context
import android.util.Pair
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarBackfillPersistencePort
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository

/**
 * Production implementation of [PolarBackfillPersistencePort] registered by `TrainingApplication`
 * (`REQ-SET-147.5`, `Rule 81`).
 */
object WorkoutPolarBackfillAdapter : PolarBackfillPersistencePort {
    override fun patchMissingHeartRateSamples(
        appContext: Context,
        baseFileName: String,
        anchorMs: Long,
        hrPairs: List<Pair<Long, Int>>
    ): Int {
        val samplesManager = WorkoutSamplesDatabaseManager.getInstance(appContext)
        return samplesManager.patchMissingHeartRateSamples(baseFileName, anchorMs, hrPairs)
    }

    override fun addAccumulatedSensorTypes(
        context: Context,
        workoutId: Long,
        sensorTypes: Set<SensorType>
    ) {
        WorkoutRepository.getInstance(context).addAccumulatedSensorTypes(workoutId, sensorTypes)
    }
}
