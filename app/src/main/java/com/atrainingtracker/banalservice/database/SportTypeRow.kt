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

package com.atrainingtracker.banalservice.database

import com.atrainingtracker.banalservice.BSportType

/**
 * Pure domain row projection for `SportType.db` queries (`REQ-SET-147.5`).
 */
data class SportTypeRow(
    val id: Long,
    val uiName: String,
    val bSportType: BSportType,
    val minAvgSpeed: Double,
    val maxAvgSpeed: Double,
    val stravaName: String?,
    val tcxName: String,
    val gcName: String,
    val gcSubSport: String,
    val isPlaceholder: Boolean,
    val osmRenderTheme: String? = null
)
