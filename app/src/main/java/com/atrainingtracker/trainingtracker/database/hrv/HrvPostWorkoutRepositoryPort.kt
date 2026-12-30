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

package com.atrainingtracker.trainingtracker.database.hrv

import android.content.Context
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.trainingtracker.geo.PathPoint

/**
 * Dependency-inversion port allowing [HrvPostWorkoutRecomputer] in `database/hrv/` to obtain
 * track/telemetry points and trigger workout refresh without importing
 * `ui.aftermath.WorkoutRepository` (`REQ-DAT-055.1`, `ATT-10139`).
 */
interface HrvPostWorkoutRepositoryPort {
    suspend fun getBestOrTelemetryTrackPoints(workoutId: Long): List<PathPoint>
    fun refreshWorkout(workoutId: Long)
}

/**
 * Process-wide registry where `PersistencePortBootstrap` (during `TrainingApplication.onCreate`)
 * and `WorkoutRepository` register the [HrvPostWorkoutRepositoryPort] adapter (`REQ-DAT-055.1`,
 * `REQ-PER-038`, `ATT-10139`).
 */
object HrvPostWorkoutRepositoryRegistry {

    @Volatile
    private var provider: ((Context) -> HrvPostWorkoutRepositoryPort)? = null

    @Volatile
    private var testOverride: HrvPostWorkoutRepositoryPort? = null

    fun registerProvider(factory: (Context) -> HrvPostWorkoutRepositoryPort) {
        provider = factory
    }

    @VisibleForTesting
    fun setTestOverride(override: HrvPostWorkoutRepositoryPort?) {
        testOverride = override
    }

    @VisibleForTesting
    fun clearForTesting() {
        provider = null
        testOverride = null
    }

    fun resolveOrNull(context: Context): HrvPostWorkoutRepositoryPort? =
        testOverride ?: provider?.invoke(context)
}
