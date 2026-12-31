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
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutEquipmentDto
import com.atrainingtracker.trainingtracker.ui.aftermath.EquipmentData

/**
 * Resolves [EquipmentData] from a pure [WorkoutEquipmentDto] without depending on raw SQLite
 * cursors (`REQ-DAT-057.1`, `REQ-DAT-057.3`, `coding_standards.md` §2.5).
 */
class EquipmentDataProvider(
    private val equipmentDbHelper: EquipmentDbHelper,
    private val sportTypeDatabaseManager: SportTypeDatabaseManager
) {

    /** Resolves equipment metadata for [equipmentKey], skipping DB lookup when unassigned. */
    fun getEquipmentData(equipmentKey: WorkoutEquipmentDto): EquipmentData {
        val bSportType = sportTypeDatabaseManager.getBSportType(equipmentKey.sportId)
        val equipmentName = if (equipmentKey.equipmentId > 0L) {
            equipmentDbHelper.getEquipmentNameFromId(equipmentKey.equipmentId)
        } else {
            null
        }

        return EquipmentData(
            bSportType = bSportType,
            equipmentId = equipmentKey.equipmentId,
            equipmentName = equipmentName
        )
    }
}
