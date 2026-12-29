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

package com.atrainingtracker.trainingtracker.ui.tracking

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * Categorical 5-zone anaerobic reserve fatigue level for remaining W' capacity (REQ-UI-416.2, ATT-9726).
 *
 * Harmonized with the 5-zone physiological strain palette (`TTColor.Zone1..Zone5`):
 * - [FULL] (`80%..100%`): Full / fresh anaerobic reserve (`TTColor.Zone1` Lime).
 * - [NORMAL] (`50%..79%`): Healthy reserve (`TTColor.Zone2` Green).
 * - [LOW] (`25%..49%`): Depleting reserve / burning matches (`TTColor.Zone3` Orange).
 * - [CRITICAL] (`10%..24%`): Critical anaerobic depletion (`TTColor.Zone4` Red); triggers card warning border.
 * - [DEPLETED] (`0%..9%`): Empty / exhausted anaerobic tank (`TTColor.Zone5` Violet); keeps card warning border.
 */
enum class WPrimeWarningLevel {
    FULL,      // 80% .. 100% (Zone 1 Lime)
    NORMAL,    // 50% .. 79%  (Zone 2 Green)
    LOW,       // 25% .. 49%  (Zone 3 Orange)
    CRITICAL,  // 10% .. 24%  (Zone 4 Red)
    DEPLETED   //  0% ..  9%  (Zone 5 Violet)
}

/**
 * Immutable UI state model representing the real-time W' anaerobic battery gauge (REQ-UI-416.2, ATT-9726).
 *
 * Implements the real-time visualization of the Skiba et al. (2012) W' anaerobic work capacity
 * model. When instantaneous power output exceeds Critical Power (P > CP), the anaerobic work
 * reservoir W' is progressively depleted. When power drops below Critical Power (P < CP),
 * W' reconstitutes continuously following exponential kinetics parameterized by recovery time constant tau_W'.
 *
 * In accordance with physiological safety and performance monitoring:
 * - Dropping below 25% remaining triggers [isWarning] = true ([WPrimeWarningLevel.CRITICAL] / [WPrimeWarningLevel.DEPLETED])
 *   and highlights the cockpit card border.
 * - Strictly transient in-memory state attached to [SensorFieldState]; never persisted to SQLite.
 *
 * @property remainingKj Instantaneous remaining anaerobic work capacity in kJ, or null if telemetry is absent.
 * @property totalKj Total configured anaerobic work capacity in kJ (denominator).
 * @property percentage Clamped remaining capacity percentage [0..100].
 * @property batteryFraction Normalized fill fraction [0.0f..1.0f], or null if stale/absent.
 * @property warningLevel Discrete 5-zone warning classification based on remaining percentage.
 * @property batteryColor Semantic 5-zone color token (`TTColor.Zone1..Zone5`) for battery fill and gauge elements.
 * @property isWarning True when battery level is critically low (<25%) and telemetry is not stale.
 * @property isStale True when telemetry is absent, null, non-finite, or older than 3000 ms.
 * @property timestampMs Telemetry sample epoch timestamp in milliseconds.
 */
@Immutable
data class WPrimeBatteryState(
    val remainingKj: Double?,
    val totalKj: Double,
    val percentage: Int,
    val batteryFraction: Float?,
    val warningLevel: WPrimeWarningLevel,
    val batteryColor: Color,
    val isWarning: Boolean,
    val isStale: Boolean,
    val timestampMs: Long
)
