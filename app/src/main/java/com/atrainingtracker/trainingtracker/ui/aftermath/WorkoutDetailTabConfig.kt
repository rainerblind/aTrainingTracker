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

package com.atrainingtracker.trainingtracker.ui.aftermath

import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.toWorkoutDetailSectionType as toDomainDetailSectionType

typealias WorkoutDetailSectionType = com.atrainingtracker.trainingtracker.settings.WorkoutDetailSectionType
typealias WorkoutDetailTabPreset = com.atrainingtracker.trainingtracker.settings.WorkoutDetailTabPreset
typealias WorkoutDetailTabLayoutMode = com.atrainingtracker.trainingtracker.settings.WorkoutDetailTabLayoutMode
typealias WorkoutDetailSectionAvailability =
    com.atrainingtracker.trainingtracker.settings.WorkoutDetailSectionAvailability
typealias WorkoutDetailTabConfig = com.atrainingtracker.trainingtracker.settings.WorkoutDetailTabConfig

fun WorkoutSectionType.toWorkoutDetailSectionType(): WorkoutDetailSectionType =
    this.toDomainDetailSectionType()

fun deriveSummarySectionOrder(
    tabs: List<WorkoutDetailTabConfig>,
    fallbackOrder: List<WorkoutSectionType> = WorkoutSectionType.DEFAULT_ORDER
): List<WorkoutSectionType> =
    com.atrainingtracker.trainingtracker.settings.deriveSummarySectionOrder(tabs, fallbackOrder)

/**
 * Computes [WorkoutDetailSectionAvailability] from UI [WorkoutData] and computed telemetry flags (`REQ-UI-408.4`).
 */
@Suppress("LongParameterList")
fun com.atrainingtracker.trainingtracker.settings.WorkoutDetailSectionAvailability.Companion.fromWorkoutState(
    workoutData: WorkoutData,
    showMap: Boolean,
    hasGpsTrack: Boolean,
    hasTracklessAltitude: Boolean,
    hasAltitudeData: Boolean,
    hasTelemetrySeries: Boolean,
    hasZonesData: Boolean,
    hasLapsData: Boolean,
    hasPhotos: Boolean = true,
    hasGradeDistribution: Boolean = false,
    hasPowerCurve: Boolean = false,
    hasHrvData: Boolean = false,
    hasActivityCarriageBar: Boolean = false,
    hasPauses: Boolean = false,
    tuningConfig: TuningConfig? = null,
    hasRunningDynamics: Boolean = workoutData.bSportType != BSportType.BIKE &&
        (if (tuningConfig != null) {
            workoutData.runningDynamicsSummary?.filterVisible(tuningConfig)
        } else {
            workoutData.runningDynamicsSummary
        })?.hasAnyMetric == true
): WorkoutDetailSectionAvailability {
    val desc = workoutData.descriptionData
    val hasDescriptionContent = !desc.description.isNullOrBlank() ||
        !desc.goal.isNullOrBlank() ||
        !desc.method.isNullOrBlank()
    val visibleExtrema = if (tuningConfig != null) {
        workoutData.extremaData.filterVisibleRunningDynamics(tuningConfig)
    } else {
        workoutData.extremaData
    }
    return WorkoutDetailSectionAvailability(
        hasRpeAndFeel = workoutData.rpe != null || workoutData.feel != null,
        hasDetails = true,
        hasRunningDynamics = workoutData.bSportType != BSportType.BIKE && hasRunningDynamics,
        hasDescription = hasDescriptionContent,
        hasExtrema = visibleExtrema.dataRows.isNotEmpty(),
        hasMap = showMap && hasGpsTrack,
        hasActivityCarriageBar = hasActivityCarriageBar,
        hasElevation = (hasGpsTrack || hasTracklessAltitude) && hasAltitudeData,
        hasCharts = hasTelemetrySeries,
        hasZones = hasZonesData,
        hasGradeDistribution = hasGradeDistribution,
        hasPowerCurve = hasPowerCurve,
        hasHrv = hasHrvData,
        hasLaps = hasLapsData,
        hasStrava = !workoutData.stravaActivityData.isNullOrBlank(),
        hasPauses = hasPauses,
        hasExportStatus = workoutData.exportStatuses.any { it.hasContent },
        hasPhotos = hasPhotos
    )
}
