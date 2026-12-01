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

/**
 * Immutable persistence value object encapsulating optional per-lap Running Dynamics averages
 * stored in `Laps.db` v4 (`REQ-EXP-054.3`, `ATT-8191`).
 *
 * Hosted in `database/` so `LapsDatabaseManager` requires zero upward `.ui.*` imports.
 */
data class LapRunningDynamics(
    val avgVerticalOscillationCm: Double? = null,
    val avgGroundContactTimeMs: Double? = null,
    val avgGroundContactBalancePct: Double? = null,
    val avgStepLengthM: Double? = null,
    val avgVerticalRatioPct: Double? = null
) {
    /** Returns true if at least one Running Dynamics lap average is present and finite. */
    fun hasAnyValue(): Boolean =
        (avgVerticalOscillationCm != null && avgVerticalOscillationCm.isFinite()) ||
            (avgGroundContactTimeMs != null && avgGroundContactTimeMs.isFinite()) ||
            (avgGroundContactBalancePct != null && avgGroundContactBalancePct.isFinite()) ||
            (avgStepLengthM != null && avgStepLengthM.isFinite()) ||
            (avgVerticalRatioPct != null && avgVerticalRatioPct.isFinite())
}
