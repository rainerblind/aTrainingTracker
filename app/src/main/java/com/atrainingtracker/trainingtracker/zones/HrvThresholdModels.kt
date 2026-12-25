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

package com.atrainingtracker.trainingtracker.zones

/**
 * Protocol provenance for post-workout HRV threshold analysis (REQ-PER-036.1, REQ-PER-036.5, REQ-GEO-004.2).
 */
enum class HrvProtocolType {
    FREE_WORKOUT,
    GUIDED_STEP,
    GUIDED_RAMP
}

/**
 * Three-tier statistical confidence classification for estimated thresholds (REQ-PER-036.4, REQ-GEO-004.2).
 */
enum class ThresholdConfidence {
    HIGH,
    MEDIUM,
    LOW,
    INSUFFICIENT_SPAN
}
