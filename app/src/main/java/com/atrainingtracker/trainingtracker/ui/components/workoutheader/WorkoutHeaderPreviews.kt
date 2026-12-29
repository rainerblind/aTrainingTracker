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

package com.atrainingtracker.trainingtracker.ui.components.workoutheader

import android.content.res.Configuration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

private object WorkoutHeaderPreviewDefaults {
    const val SAMPLE_START_TIME_S = 0L
}

/**
 * Parameter Provider allowing multi-state [WorkoutHeader] Android Studio previews.
 */
class WorkoutHeaderPreviewProvider : PreviewParameterProvider<WorkoutHeaderData> {
    override val values = sequenceOf(
        WorkoutHeaderData(
            workoutName = "Afternoon Ride",
            formattedDate = "Tuesday, Apr 21",
            formattedTime = "14:30",
            sportName = "Cycling",
            bSportType = BSportType.BIKE,
            finished = true,
            equipmentName = "Specialized Tarmac",
            startTimeS = WorkoutHeaderPreviewDefaults.SAMPLE_START_TIME_S,
            commute = false,
            trainer = false,
            uploadToStrava = 0,
            stravaSportName = "Ride",
            startLocationName = "Home",
            endLocationName = "Office"
        ),
        WorkoutHeaderData(
            workoutName = "Morning Run",
            formattedDate = "Wednesday, Apr 22",
            formattedTime = "08:00",
            sportName = "Running",
            bSportType = BSportType.RUN,
            finished = true,
            commute = false,
            trainer = true,
            startTimeS = 0,
            equipmentName = null,
            uploadToStrava = 1,
            stravaSportName = "Run"
        ),
        WorkoutHeaderData(
            workoutName = "Private Walk",
            formattedDate = "Thursday, Apr 23",
            formattedTime = "10:00",
            sportName = "Walk",
            bSportType = BSportType.RUN,
            finished = true,
            commute = false,
            trainer = false,
            startTimeS = 0,
            equipmentName = null,
            uploadToStrava = 1,
            stravaSportName = "NONE"
        )
    )
}

@Preview(name = "Light Mode", showBackground = true)
@Preview(name = "Dark Mode", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewWorkoutHeader(
    @PreviewParameter(WorkoutHeaderPreviewProvider::class) data: WorkoutHeaderData
) {
    ATrainingTrackerTheme(setWindowColors = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            WorkoutHeader(
                data = data,
                onClicked = {},
                onExport = {},
                onSaveAsRoute = {},
                onDeleteRequest = {}
            )
        }
    }
}

@Preview(name = "Commute Tag", showBackground = true)
@Composable
private fun PreviewCommuteHeader() {
    ATrainingTrackerTheme(setWindowColors = false) {
        WorkoutHeader(
            data = WorkoutHeaderData(
                workoutName = "Ride to Work",
                formattedDate = "Today",
                formattedTime = "09:00",
                sportName = "Cycling",
                bSportType = BSportType.BIKE,
                commute = true,
                finished = true,
                startTimeS = 0,
                equipmentName = null,
                trainer = false,
                uploadToStrava = -1,
                stravaSportName = "Ride"
            ),
            onClicked = {},
            onExport = {},
            onSaveAsRoute = {},
            onDeleteRequest = {}
        )
    }
}

@Preview(name = "Detail Actions Unified - Light", showBackground = true, widthDp = 411)
@Preview(
    name = "Detail Actions Unified - Dark",
    showBackground = true,
    widthDp = 411,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Preview(name = "Detail Actions Narrow 360dp - Light", showBackground = true, widthDp = 360)
@Composable
private fun PreviewWorkoutHeaderDetailActionsUnified() {
    ATrainingTrackerTheme(setWindowColors = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            WorkoutHeader(
                data = WorkoutHeaderData(
                    workoutName = "Morning Tempo Ride Along Isar Valley",
                    formattedDate = "Today",
                    formattedTime = "07:30",
                    sportName = "Cycling",
                    bSportType = BSportType.BIKE,
                    clusterId = 1L,
                    clusterName = "Isar Valley Loop",
                    finished = true,
                    commute = false,
                    trainer = false,
                    startTimeS = 0,
                    equipmentName = "Gravel Bike",
                    uploadToStrava = 1,
                    stravaSportName = "Ride"
                ),
                menuEnabled = false,
                canDelete = false,
                onClicked = null,
                onExport = {},
                onSaveAsRoute = {},
                onDeleteRequest = {},
                onOpenTabsConfig = {},
                onChangeCluster = {},
                onEditWorkout = {},
                onShareWorkout = {}
            )
        }
    }
}

@Preview(name = "Edit and Share Buttons Active - Light", showBackground = true)
@Preview(
    name = "Edit and Share Buttons Active - Dark",
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun PreviewWorkoutHeaderWithEditAndShare() {
    ATrainingTrackerTheme(setWindowColors = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            WorkoutHeader(
                data = WorkoutHeaderData(
                    workoutName = "Morning Tempo Ride with Clustered Intervals",
                    formattedDate = "Today",
                    formattedTime = "07:30",
                    sportName = "Cycling",
                    bSportType = BSportType.BIKE,
                    finished = true,
                    commute = false,
                    trainer = false,
                    startTimeS = 0,
                    equipmentName = null,
                    uploadToStrava = 1,
                    stravaSportName = "Ride"
                ),
                onClicked = {},
                onExport = {},
                onSaveAsRoute = {},
                onDeleteRequest = {},
                onEditWorkout = {},
                onShareWorkout = {}
            )
        }
    }
}

@Preview(name = "Epic & Race Badges - Light", showBackground = true)
@Preview(
    name = "Epic & Race Badges - Dark",
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun PreviewWorkoutHeaderEpicAndRaceBadges() {
    ATrainingTrackerTheme(setWindowColors = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            WorkoutHeader(
                data = WorkoutHeaderData(
                    workoutName = "Ötztaler Radmarathon",
                    formattedDate = "Aug 30, 2026",
                    formattedTime = "06:30",
                    sportName = "Road Cycling",
                    bSportType = BSportType.BIKE,
                    finished = true,
                    commute = false,
                    trainer = false,
                    race = true,
                    epic = true,
                    startTimeS = 0,
                    equipmentName = "Canyon Ultimate",
                    uploadToStrava = 1,
                    stravaSportName = "Ride"
                ),
                onClicked = {},
                onExport = {},
                onSaveAsRoute = {},
                onDeleteRequest = {},
                onEditWorkout = {},
                onShareWorkout = {}
            )
        }
    }
}
