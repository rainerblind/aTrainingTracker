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

package com.atrainingtracker.trainingtracker.exporter.writer

import android.content.ContentValues
import com.atrainingtracker.banalservice.sensor.RunningDynamicsMath
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.LapRunningDynamics
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutSampleRecord
import com.garmin.fit.LapMesg
import com.garmin.fit.RecordMesg
import com.garmin.fit.SessionMesg

/**
 * Shared Garmin FIT SDK (`21.141.0`) Running Dynamics codec & bounded O(1) accumulator
 * enforcing symmetric encoding/decoding across `RecordMesg`, `LapMesg`, and `SessionMesg`
 * (`REQ-EXP-054.2`, `REQ-EXP-054.4`, `ATT-8191`).
 *
 * Units: VO `mm` (`cm * 10`), GCT `ms`, GCTB `%` (left-foot), SL `mm` (`m * 1000`), VR `%` (auto-derived if omitted).
 */
object FitRunningDynamicsCodec {

    /** Bounded O(1) online accumulator for all 5 Running Dynamics metrics. */
    class Accumulator {
        private var voSumCm = 0.0
        private var voCount = 0
        private var gctSumMs = 0.0
        private var gctCount = 0
        private var gctbSumPct = 0.0
        private var gctbCount = 0
        private var stepSumM = 0.0
        private var stepCount = 0
        private var vrSumPct = 0.0
        private var vrCount = 0

        /** Accumulates all valid Running Dynamics channels from [sample], auto-deriving VR when absent. */
        fun add(sample: WorkoutSampleRecord) {
            val vo = sample.verticalOscillationCm?.takeIf(RunningDynamicsMath::isValidVerticalOscillationCm)
            if (vo != null) { voSumCm += vo; voCount++ }
            val gct = sample.groundContactTimeMs?.takeIf(RunningDynamicsMath::isValidGroundContactTimeMs)
            if (gct != null) { gctSumMs += gct; gctCount++ }
            val gctb = sample.groundContactBalancePct?.takeIf(RunningDynamicsMath::isValidGroundContactBalancePct)
            if (gctb != null) { gctbSumPct += gctb; gctbCount++ }
            val step = sample.stepLengthM?.takeIf(RunningDynamicsMath::isValidStepLengthM)
            if (step != null) { stepSumM += step; stepCount++ }
            val vr = RunningDynamicsMath.resolveVerticalRatioPct(sample.verticalRatioPct, vo, step)
            if (vr != null) { vrSumPct += vr; vrCount++ }
        }

        fun avgVoCm(): Double? = if (voCount > 0) voSumCm / voCount else null
        fun avgGctMs(): Double? = if (gctCount > 0) gctSumMs / gctCount else null
        fun avgGctbPct(): Double? = if (gctbCount > 0) gctbSumPct / gctbCount else null
        fun avgStepM(): Double? = if (stepCount > 0) stepSumM / stepCount else null
        fun avgVrPct(): Double? = if (vrCount > 0) vrSumPct / vrCount else null

        /** Returns aggregated averages as [LapRunningDynamics], or `null` if no RD samples were seen. */
        fun toLapRunningDynamicsOrNull(): LapRunningDynamics? {
            val vo = avgVoCm()
            val sl = avgStepM()
            val vr = RunningDynamicsMath.resolveVerticalRatioPct(avgVrPct(), vo, sl)
            return LapRunningDynamics(vo, avgGctMs(), avgGctbPct(), sl, vr).takeIf { it.hasAnyValue() }
        }
    }

    /** Encodes all valid 1-Hz Running Dynamics fields from [sample] onto [record]. */
    fun writeRecordFields(record: RecordMesg, sample: WorkoutSampleRecord) {
        val voCm = sample.verticalOscillationCm?.takeIf(RunningDynamicsMath::isValidVerticalOscillationCm)
        voCm?.let { record.setVerticalOscillation((it * RunningDynamicsMath.CM_TO_MM).toFloat()) }
        sample.groundContactTimeMs?.takeIf(RunningDynamicsMath::isValidGroundContactTimeMs)
            ?.let { record.setStanceTime(it.toFloat()) }
        sample.groundContactBalancePct?.takeIf(RunningDynamicsMath::isValidGroundContactBalancePct)
            ?.let { record.setStanceTimeBalance(it.toFloat()) }
        val stepM = sample.stepLengthM?.takeIf(RunningDynamicsMath::isValidStepLengthM)
        stepM?.let { record.setStepLength((it * RunningDynamicsMath.M_TO_MM).toFloat()) }
        RunningDynamicsMath.resolveVerticalRatioPct(sample.verticalRatioPct, voCm, stepM)
            ?.let { record.setVerticalRatio(it.toFloat()) }
    }

    /**
     * Applies per-lap RD averages in priority order: 1-Hz [lapAcc] -> persisted [persistedLapRd],
     * falling back to [sessionAcc] strictly when BOTH [lapAcc] and [persistedLapRd] have zero RD
     * values (and callers pass non-null [sessionAcc] only for single-lap workouts).
     */
    fun applyToLap(
        lapMesg: LapMesg,
        lapAcc: Accumulator?,
        persistedLapRd: LapRunningDynamics?,
        sessionAcc: Accumulator?
    ) {
        val hasLapAcc = lapAcc?.toLapRunningDynamicsOrNull() != null
        val hasPersisted = persistedLapRd?.hasAnyValue() == true
        val effectiveSessionFallback = if (!hasLapAcc && !hasPersisted) sessionAcc else null
        val resolved = resolvePriority(lapAcc, persistedLapRd, effectiveSessionFallback) ?: return
        resolved.avgVerticalOscillationCm?.let {
            lapMesg.setAvgVerticalOscillation((it * RunningDynamicsMath.CM_TO_MM).toFloat())
        }
        resolved.avgGroundContactTimeMs?.let { lapMesg.setAvgStanceTime(it.toFloat()) }
        resolved.avgGroundContactBalancePct?.let { lapMesg.setAvgStanceTimeBalance(it.toFloat()) }
        resolved.avgStepLengthM?.let {
            lapMesg.setAvgStepLength((it * RunningDynamicsMath.M_TO_MM).toFloat())
        }
        resolved.avgVerticalRatioPct?.let { lapMesg.setAvgVerticalRatio(it.toFloat()) }
    }

    /** Applies session RD averages in priority order: 1-Hz [sessionAcc] -> [extremaFallbackRd]. */
    fun applyToSession(
        sessionMesg: SessionMesg,
        sessionAcc: Accumulator?,
        extremaFallbackRd: LapRunningDynamics?
    ) {
        val resolved = resolvePriority(sessionAcc, extremaFallbackRd, null) ?: return
        resolved.avgVerticalOscillationCm?.let {
            sessionMesg.setAvgVerticalOscillation((it * RunningDynamicsMath.CM_TO_MM).toFloat())
        }
        resolved.avgGroundContactTimeMs?.let { sessionMesg.setAvgStanceTime(it.toFloat()) }
        resolved.avgGroundContactBalancePct?.let { sessionMesg.setAvgStanceTimeBalance(it.toFloat()) }
        resolved.avgStepLengthM?.let {
            sessionMesg.setAvgStepLength((it * RunningDynamicsMath.M_TO_MM).toFloat())
        }
        resolved.avgVerticalRatioPct?.let { sessionMesg.setAvgVerticalRatio(it.toFloat()) }
    }

    /** Decodes all 5 RD fields from [record] into [values] and [foundSensors], deriving VR when absent. */
    fun readRecordFields(record: RecordMesg, values: ContentValues, foundSensors: MutableSet<SensorType>) {
        val voCm = record.verticalOscillation?.toDouble()
            ?.let { it / RunningDynamicsMath.CM_TO_MM }
            ?.takeIf(RunningDynamicsMath::isValidVerticalOscillationCm)
        putIfPresent(values, foundSensors, SensorType.VERTICAL_OSCILLATION, voCm)
        putIfPresent(
            values, foundSensors, SensorType.GROUND_CONTACT_TIME,
            record.stanceTime?.toDouble()?.takeIf(RunningDynamicsMath::isValidGroundContactTimeMs)
        )
        putIfPresent(
            values, foundSensors, SensorType.GROUND_CONTACT_BALANCE,
            record.stanceTimeBalance?.toDouble()?.takeIf(RunningDynamicsMath::isValidGroundContactBalancePct)
        )
        val stepM = record.stepLength?.toDouble()
            ?.let { it / RunningDynamicsMath.M_TO_MM }
            ?.takeIf(RunningDynamicsMath::isValidStepLengthM)
        putIfPresent(values, foundSensors, SensorType.STEP_LENGTH, stepM)
        val vrPct = RunningDynamicsMath.resolveVerticalRatioPct(record.verticalRatio?.toDouble(), voCm, stepM)
        putIfPresent(values, foundSensors, SensorType.VERTICAL_RATIO, vrPct)
    }

    /** Decodes per-lap Running Dynamics averages from [lapMesg], deriving VR when absent. */
    fun readLapAverages(lapMesg: LapMesg): LapRunningDynamics? = decodeAverages(
        rawVoMm = lapMesg.avgVerticalOscillation?.toDouble(),
        rawGctMs = lapMesg.avgStanceTime?.toDouble(),
        rawGctbPct = lapMesg.avgStanceTimeBalance?.toDouble(),
        rawStepMm = lapMesg.avgStepLength?.toDouble(),
        rawVrPct = lapMesg.avgVerticalRatio?.toDouble()
    )

    /** Decodes session-level Running Dynamics averages from [sessionMesg], deriving VR when absent. */
    fun readSessionAverages(sessionMesg: SessionMesg?): LapRunningDynamics? = sessionMesg?.let {
        decodeAverages(
            rawVoMm = it.avgVerticalOscillation?.toDouble(),
            rawGctMs = it.avgStanceTime?.toDouble(),
            rawGctbPct = it.avgStanceTimeBalance?.toDouble(),
            rawStepMm = it.avgStepLength?.toDouble(),
            rawVrPct = it.avgVerticalRatio?.toDouble()
        )
    }

    private fun putIfPresent(
        values: ContentValues,
        foundSensors: MutableSet<SensorType>,
        sensor: SensorType,
        value: Double?
    ) {
        if (value != null) {
            values.put(sensor.name, value)
            foundSensors.add(sensor)
        }
    }

    private fun decodeAverages(
        rawVoMm: Double?,
        rawGctMs: Double?,
        rawGctbPct: Double?,
        rawStepMm: Double?,
        rawVrPct: Double?
    ): LapRunningDynamics? {
        val voCm = rawVoMm?.let { it / RunningDynamicsMath.CM_TO_MM }
            ?.takeIf(RunningDynamicsMath::isValidVerticalOscillationCm)
        val gctMs = rawGctMs?.takeIf(RunningDynamicsMath::isValidGroundContactTimeMs)
        val gctbPct = rawGctbPct?.takeIf(RunningDynamicsMath::isValidGroundContactBalancePct)
        val stepM = rawStepMm?.let { it / RunningDynamicsMath.M_TO_MM }
            ?.takeIf(RunningDynamicsMath::isValidStepLengthM)
        val vrPct = RunningDynamicsMath.resolveVerticalRatioPct(rawVrPct, voCm, stepM)
        return LapRunningDynamics(voCm, gctMs, gctbPct, stepM, vrPct).takeIf { it.hasAnyValue() }
    }

    private fun resolvePriority(
        primary: Accumulator?,
        secondary: LapRunningDynamics?,
        tertiary: Accumulator?
    ): LapRunningDynamics? {
        val vo = primary?.avgVoCm()
            ?: secondary?.avgVerticalOscillationCm?.takeIf(RunningDynamicsMath::isValidVerticalOscillationCm)
            ?: tertiary?.avgVoCm()
        val gct = primary?.avgGctMs()
            ?: secondary?.avgGroundContactTimeMs?.takeIf(RunningDynamicsMath::isValidGroundContactTimeMs)
            ?: tertiary?.avgGctMs()
        val gctb = primary?.avgGctbPct()
            ?: secondary?.avgGroundContactBalancePct?.takeIf(RunningDynamicsMath::isValidGroundContactBalancePct)
            ?: tertiary?.avgGctbPct()
        val step = primary?.avgStepM()
            ?: secondary?.avgStepLengthM?.takeIf(RunningDynamicsMath::isValidStepLengthM)
            ?: tertiary?.avgStepM()
        val explicitVr = primary?.avgVrPct()
            ?: secondary?.avgVerticalRatioPct?.takeIf(RunningDynamicsMath::isValidVerticalRatioPct)
            ?: tertiary?.avgVrPct()
        val vr = RunningDynamicsMath.resolveVerticalRatioPct(explicitVr, vo, step)
        return LapRunningDynamics(vo, gct, gctb, step, vr).takeIf { it.hasAnyValue() }
    }
}
