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

import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSportSummaryDto
import com.atrainingtracker.trainingtracker.ui.aftermath.SportData

/**
 * Resolves [SportData] from a pure [WorkoutSportSummaryDto] without depending on raw SQLite
 * cursors (`REQ-DAT-057.1`, `REQ-DAT-057.3`, `coding_standards.md` §2.5).
 */
class SportDataProvider(
    private val sportTypeDatabaseManager: SportTypeDatabaseManager
) {

    /** Resolves UI sport metadata for [sportSummary]. */
    fun getSportData(sportSummary: WorkoutSportSummaryDto): SportData {
        val bSportType = sportTypeDatabaseManager.getBSportType(sportSummary.sportId)
        val sportName = sportTypeDatabaseManager.getUIName(sportSummary.sportId)

        return SportData(
            sportId = sportSummary.sportId,
            bSportType = bSportType,
            sportName = sportName,
            avgSpeedMps = sportSummary.avgSpeedMps
        )
    }
}
