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

package com.atrainingtracker.trainingtracker.tracker.model

/**
 * Shared broadcast action and intent-extra contracts emitted by `TrackerService` and observed by
 * repository/UI consumers without introducing a package dependency on `TrackerService`
 * (`REQ-PRO-143.4`, `ATT-9944`).
 */
object TrackerBroadcastContracts {
    const val WORKOUT_NAME: String = "de.rainerblind.trainingtracker.TrackerService.WORKOUT_NAME"
    const val TRACKING_STARTED_INTENT: String =
        "de.rainerblind.trainingtracker.TrackerService.TRACKING_STARTED_INTENT"
    const val TRACKING_FINISHED_INTENT: String =
        "de.rainerblind.trainingtracker.TrackerService.TRACKING_FINISHED_INTENT"
    const val TRACKING_ABORTED_INTENT: String =
        "com.atrainingtracker.trainingtracker.tracker.TrackerService.TRACKING_ABORTED_INTENT"
    const val WORKOUT_ID: String = "WORKOUT_ID"
    const val WORKOUT_UPDATED_INTENT: String = "com.atrainingtracker.trainingtracker.WOKRKOUT_UPDATED_INTENT"
}
