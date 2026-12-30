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
 * SQL predicate builder filtering valid non-coasting `PEDAL_POWER_BALANCE` rows in
 * `workout_samples` (`REQ-REV-030.1`, `REQ-DAT-055.1`, `ATT-10139`).
 */
object PedalPowerBalanceSqlFilter {

    /**
     * Builds the SQL `WHERE` / `CASE` predicate filtering valid non-coasting `PEDAL_POWER_BALANCE`
     * rows in `workout_samples` (`REQ-REV-030.1`).
     */
    @JvmStatic
    fun buildSqlCoastingFilter(hasPowerColumn: Boolean): String = if (hasPowerColumn) {
        "PEDAL_POWER_BALANCE IS NOT NULL AND PEDAL_POWER_BALANCE >= 0 AND PEDAL_POWER_BALANCE <= 100 " +
            "AND POWER IS NOT NULL AND POWER > 0"
    } else {
        "PEDAL_POWER_BALANCE IS NOT NULL AND PEDAL_POWER_BALANCE > 0 AND PEDAL_POWER_BALANCE <= 100"
    }
}
