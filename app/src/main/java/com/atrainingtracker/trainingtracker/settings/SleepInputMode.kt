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

package com.atrainingtracker.trainingtracker.settings

/**
 * Input mode for subjective sleep tracking on Morning Check (`REQ-HRV-055.1`).
 */
enum class SleepInputMode {
    /** Default mode: enter Bedtime and Wake-up time with live computed duration. */
    BEDTIME_AND_WAKE,

    /** Legacy mode: direct 3h–12h sleep duration slider without bedtime/wake-up timestamps. */
    DURATION_SLIDER;

    companion object {
        /**
         * Defensively resolves a persisted enum name, falling back to [BEDTIME_AND_WAKE]
         * for null or unknown legacy values.
         */
        @JvmStatic
        fun fromNameOrDefault(raw: String?): SleepInputMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: BEDTIME_AND_WAKE
    }
}
