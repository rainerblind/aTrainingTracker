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

package com.atrainingtracker.trainingtracker.geo

import com.google.android.gms.maps.model.LatLng

/**
 * Pure geographic track point encapsulating cumulative distance, coordinate, and optional
 * synchronized telemetry streams (REQ-UI-201, REQ-GEO-004.2 / ATT-1391, ATT-10231).
 */
data class PathPoint @JvmOverloads constructor(
    val distance: Double,
    val latLng: LatLng,
    val altitude: Double? = null,
    val timeSec: Long = 0L,
    val hr: Int? = null,
    val power: Int? = null,
    val speedMps: Double? = null,
    val slope: Double? = null,
    val wPrimeBalKj: Double? = null,
    val hrvDfaA1: Double? = null,
    val hrvRmssd: Double? = null,
    val hrvArtifactRate: Double? = null,
    val cadence: Int? = null,
    val verticalOscillationCm: Double? = null,
    val groundContactTimeMs: Double? = null,
    val stepLengthM: Double? = null,
    val verticalRatioPct: Double? = null,
    val groundContactBalancePct: Double? = null,
    val temperatureC: Double? = null,
    val pedalPowerBalancePct: Double? = null
)
