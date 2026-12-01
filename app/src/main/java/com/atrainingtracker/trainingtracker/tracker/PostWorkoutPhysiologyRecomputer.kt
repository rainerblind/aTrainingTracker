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

package com.atrainingtracker.trainingtracker.tracker

import android.content.Context
import android.util.Log
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.physiology.PowerHrDynamicsCalculator
import com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.CancellationException

/**
 * Shared post-workout physiology recomputation engine computing HR summary extrema (MIN/MAX/AVG
 * while preserving authentic peak GPS coordinates), Efficiency Factor (EF), Aerobic Decoupling
 * (Pw:Hr / Pa:Hr), and 1st-order Power-HR Dynamics (`REQ-TRK-093.3`, `REQ-WKO-044.3`, `ATT-9943`).
 *
 * Encapsulates all persistence strictly via [WorkoutRepository] without direct `*DatabaseManager`
 * or `Cursor` access (`coding_standards.md` §2.5).
 */
object PostWorkoutPhysiologyRecomputer {

    private const val TAG = "PostWorkoutPhysRecomp"

    /**
     * Single shared DRY helper invoked by both [PostWorkoutFinalizer] (Stage 3) and
     * [recomputeAfterHrBackfill] to compute and persist Aerobic Efficiency Factor,
     * Aerobic Decoupling, and 1st-order Power-HR Dynamics (`REQ-WKO-044.3`).
     */
    @JvmStatic
    fun computeAndPersistAerobicAndDynamics(
        repository: WorkoutRepository,
        workoutId: Long,
        powerSamples: List<Double?>,
        speedSamples: List<Double?>,
        hrSamples: List<Double?>,
        bSportType: BSportType
    ): Boolean {
        if (powerSamples.isEmpty() && speedSamples.isEmpty() && hrSamples.isEmpty()) {
            return false
        }
        var updatedAny = false
        val aerobicResult = PowerPhysiologyCalculator.computeAerobicEfficiencyAndDecoupling(
            powerSamples,
            speedSamples,
            hrSamples,
            bSportType
        )
        val targetSensor = if (aerobicResult.isPowerBased) SensorType.POWER else SensorType.SPEED_mps
        aerobicResult.efficiencyFactor?.let { ef ->
            repository.updateExtremaValue(workoutId, targetSensor, ExtremaType.EFFICIENCY_FACTOR, ef, null)
            updatedAny = true
        }
        aerobicResult.decouplingPct?.let { dec ->
            repository.updateExtremaValue(workoutId, targetSensor, ExtremaType.AEROBIC_DECOUPLING, dec, null)
            updatedAny = true
        }
        val dynamics = PowerHrDynamicsCalculator.calculate(
            powerSamples,
            hrSamples,
            workoutId,
            1.0
        )
        if (dynamics != null) {
            repository.saveCardioPowerDynamics(workoutId, dynamics)
            updatedAny = true
        }
        return updatedAny
    }

    @JvmStatic
    fun recomputeAfterHrBackfill(
        context: Context,
        workoutId: Long,
        baseFileName: String?
    ): Boolean {
        if (workoutId <= 0L || baseFileName.isNullOrBlank()) {
            return false
        }
        return try {
            val appContext = context.applicationContext ?: context
            val repo = WorkoutRepository.getInstance(appContext)
            val samples = repo.getPowerSpeedHrSamples(baseFileName)
            val hrUpdated = persistHrSummaryExtrema(repo, workoutId, samples.hrSamples, samples.positions)
            val aerobicUpdated = if (
                samples.powerSamples.isNotEmpty() ||
                samples.speedSamples.isNotEmpty() ||
                samples.hrSamples.isNotEmpty()
            ) {
                val bSportType = repo.getWorkoutSummaryUpdateData(baseFileName)?.bSportType ?: BSportType.UNKNOWN
                computeAndPersistAerobicAndDynamics(
                    repository = repo,
                    workoutId = workoutId,
                    powerSamples = samples.powerSamples,
                    speedSamples = samples.speedSamples,
                    hrSamples = samples.hrSamples,
                    bSportType = bSportType
                )
            } else {
                false
            }
            hrUpdated || aerobicUpdated
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.e(TAG, "Error recomputing post-backfill physiology for workout $workoutId: ${t.message}", t)
            false
        }
    }

    private fun persistHrSummaryExtrema(
        repo: WorkoutRepository,
        workoutId: Long,
        hrSamples: List<Double?>,
        positions: List<LatLng?>
    ): Boolean {
        var minHr = Double.POSITIVE_INFINITY
        var maxHr = Double.NEGATIVE_INFINITY
        var minIdx = -1
        var maxIdx = -1
        var sum = 0.0
        var count = 0
        for (i in hrSamples.indices) {
            val v = hrSamples[i]
            if (v != null && v.isFinite() && v > 0.0) {
                if (v < minHr) {
                    minHr = v
                    minIdx = i
                }
                if (v > maxHr) {
                    maxHr = v
                    maxIdx = i
                }
                sum += v
                count++
            }
        }
        if (count == 0) return false
        val minPos = positions.getOrNull(minIdx) ?: repo.getExtremaPosition(workoutId, SensorType.HR, ExtremaType.MIN)
        val maxPos = positions.getOrNull(maxIdx) ?: repo.getExtremaPosition(workoutId, SensorType.HR, ExtremaType.MAX)
        repo.updateExtremaValue(workoutId, SensorType.HR, ExtremaType.MIN, minHr, minPos, count)
        repo.updateExtremaValue(workoutId, SensorType.HR, ExtremaType.MAX, maxHr, maxPos, count)
        repo.updateExtremaValue(workoutId, SensorType.HR, ExtremaType.AVG, sum / count, null, count)
        return true
    }
}
