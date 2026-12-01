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

package com.atrainingtracker.trainingtracker.migration.parsers

import android.content.ContentValues
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.LapRunningDynamics
import com.atrainingtracker.trainingtracker.migration.ParsedLap
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceResult
import com.google.android.gms.maps.model.LatLng

/**
 * Data transfer object encapsulating all extracted data from a parsed workout file
 * (TCX, GPX, or FIT) before persistence into SQLite databases.
 *
 * Enforces REQ-MIG-038.
 */
data class ParsedWorkoutData(
    val workoutName: String? = null,
    val workoutNotes: String? = null,
    val sportName: String? = null,
    val bSportType: BSportType = BSportType.UNKNOWN,
    val resolvedSportId: Long = -1L,
    val equipmentId: Long = -1L,
    val equipmentName: String? = null,
    val isCommute: Boolean = false,
    val isTrainer: Boolean = false,
    val isRace: Boolean = false,
    val isEpic: Boolean = false,
    val method: String? = null,
    val goal: String? = null,
    val stravaActivityId: String? = null,
    val firstTime: String? = null,
    val lastTime: String? = null,
    val activeTimeSeconds: Int? = null,
    val points: List<LatLng> = emptyList(),
    val altitudes: List<Double> = emptyList(),
    val distances: List<Double> = emptyList(),
    val minAltVal: Double = Double.MAX_VALUE,
    val minAltPos: LatLng? = null,
    val maxAltVal: Double = -Double.MAX_VALUE,
    val maxAltPos: LatLng? = null,
    val parsedLaps: List<ParsedLap> = emptyList(),
    val bufferedSamples: List<ContentValues> = emptyList(),
    val foundSensors: Set<SensorType> = emptySet(),
    val sessionNormalizedPowerWatts: Double? = null,
    val sessionIntensityFactor: Double? = null,
    val sessionTss: Double? = null,
    val sessionWorkKj: Double? = null,
    val sessionRpe: Int? = null,
    val sessionFeel: Int? = null,
    val rawRrIntervals: List<Double> = emptyList(),
    val parsedRrBeats: List<FitRrBeat> = emptyList(),
    val raceResult: RaceResult? = null,
    val sessionRunningDynamics: LapRunningDynamics? = null
)

/**
 * Encapsulates a parsed RR interval paired with its chronologically interleaved
 * FIT RecordMesg or SessionMesg reference timestamp anchor (REQ-PER-034.5, ATT-6716).
 */
data class FitRrBeat(
    val rrMs: Double,
    val anchorTimestampMs: Long
)
