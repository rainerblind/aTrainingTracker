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

package com.atrainingtracker.trainingtracker.zones

/**
 * Upper heart rate bounds for Zones 1 through 4.
 * Zone 5 corresponds to HR > z4Max (REQ-GEO-004.2 / ATT-10231).
 */
data class HeartRateZoneThresholds(
    val z1Max: Int,
    val z2Max: Int,
    val z3Max: Int,
    val z4Max: Int
)

/**
 * Upper cycling power bounds in Watts for Zones 1 through 6.
 * Zone 7 corresponds to Power > z6Max (Neuromuscular Sprint Power) (REQ-GEO-004.2 / ATT-10231).
 */
data class PowerZoneThresholds(
    val z1Max: Int,
    val z2Max: Int,
    val z3Max: Int,
    val z4Max: Int,
    val z5Max: Int,
    val z6Max: Int
)
