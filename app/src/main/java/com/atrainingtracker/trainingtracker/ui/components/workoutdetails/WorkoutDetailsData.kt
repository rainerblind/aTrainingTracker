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

package com.atrainingtracker.trainingtracker.ui.components.workoutdetails


import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.CardioPowerDynamicsRecord
import com.atrainingtracker.trainingtracker.physiology.ResolvedTrainingLoad
import com.atrainingtracker.trainingtracker.ui.aftermath.PedalPowerBalanceSummary

/**
 * A simple Data Transfer Object (DTO) to hold all the necessary information
 * for the WorkoutDetailsViewHolder.
 *
 * Using a 'data class' provides component functions, equals(), hashCode(), and toString() automatically.
 */
data class WorkoutDetailsData(
    val totalDistance: Double,
    val activeTimeSec: Long,
    val totalTimeSec: Long,
    val avgSpeedMps: Double,
    val ascentMeters: Long,
    val descentMeters: Long,
    val bSportType: BSportType,  // necessary for distinguishing to show speed or pace

    val maxDisplacement: Double?,
    val minWPrimeBalKj: Double? = null,
    val minWPrimeBalPct: Double? = null,
    val isEmptyTankWarning: Boolean = false,
    val efficiencyFactor: Double? = null,
    val aerobicDecouplingPct: Double? = null,
    val isPowerBasedEfficiency: Boolean = true,
    val isAerobicDecouplingHighDrift: Boolean = false,
    val normalizedPowerWatts: Double? = null,
    val intensityFactor: Double? = null,
    val tss: Double? = null,
    val trainingLoad: ResolvedTrainingLoad? = null,
    val workKj: Double? = null,
    val avgPowerToWeight: Double? = null,
    val maxPowerToWeight: Double? = null,
    val variabilityIndex: Double? = null,
    val cardioPowerDynamics: CardioPowerDynamicsRecord? = null,
    val pedalPowerBalanceSummary: PedalPowerBalanceSummary? = null
)

internal object WorkoutDetailsPedalBalanceTestTags {
    const val SECTION = "workout_details_pedal_balance_section"
    const val PRIMARY_VALUE = "workout_details_pedal_balance_primary"
    const val RANGE_VALUE = "workout_details_pedal_balance_range"
}
