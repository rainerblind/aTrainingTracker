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

package com.atrainingtracker.banalservice.odometry

import com.atrainingtracker.banalservice.odometry.SmartphoneRunningDynamicsDsp as Dsp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Causal, magnetometer-free, zero-allocation Euler rigid-body pelvic-roll lever-arm compensator
 * (`ATT-10621`, `REQ-FIL-089.1`).
 *
 * Estimates `k = r x e_Up` (`k ⊥ e_Up`, `|k| <= 0.14 m`) via exponentially forgotten ridge RLS
 * (`lambda = 0.98`, `ridge = 1500.0`) on consecutive opposite-foot stance pairs and reconstructs
 * `a_COM,z(t) = a_st(t) - k · alpha_horiz(t)` to yield compensated peak, amplitude, and `compZeroCrossMs`.
 */
internal class WaistBeltLeverArmCompensator {

    companion object {
        private const val RLS_DECAY = 0.98; private const val RLS_RIDGE = 1500.0; private const val RLS_HALF_WIN = 14
        private const val RLS_STRIDE = 2; private const val MIN_SOLVE_UPDATES = 10; private const val MIN_DET = 1e-9
        private const val MAX_LEVER_ARM_METERS = 0.14; private const val MAX_PAIR_STEP_SAMPLES = 70
        private const val MAX_COMP_HALF_SPAN = 18; private const val SCRATCH_CAPACITY = 73
        private const val MIN_COMP_WINDOW_LEN = 9; private const val PEAK_SEARCH_RADIUS = 4
        private const val MIN_COMP_ZERO_CROSS_MS = 80.0; private const val MAX_COMP_ZERO_CROSS_MS = 360.0
        private const val LPF_SETTLE_SAMPLES = 8
    }

    /** Zero-allocation mutable output populated by [onStance]. */
    class CompensatedStanceResult(
        var valid: Boolean = false, var compPeakMps2: Double = 0.0, var compAmpMps2: Double = 0.0,
        var compZeroCrossMs: Double = 0.0, var leverArmMeters: Double = 0.0, var updateCount: Int = 0
    ) {
        fun clear() {
            valid = false; compPeakMps2 = 0.0; compAmpMps2 = 0.0
            compZeroCrossMs = 0.0; leverArmMeters = 0.0; updateCount = 0
        }
    }

    private val gyroLpfX = BiquadSection.lowPass(Dsp.FS_100_HZ, Dsp.STANCE_LPF_HZ)
    private val gyroLpfY = BiquadSection.lowPass(Dsp.FS_100_HZ, Dsp.STANCE_LPF_HZ)
    private val gyroLpfZ = BiquadSection.lowPass(Dsp.FS_100_HZ, Dsp.STANCE_LPF_HZ)
    private var hasPrevGyro = false; private var gyroSettleCount = 0
    private var prevFx = 0.0; private var prevFy = 0.0; private var prevFz = 0.0
    private val historyAlphaX = DoubleArray(Dsp.HISTORY_CAPACITY)
    private val historyAlphaY = DoubleArray(Dsp.HISTORY_CAPACITY)
    private val historyAlphaZ = DoubleArray(Dsp.HISTORY_CAPACITY)
    private val scratchComp = DoubleArray(SCRATCH_CAPACITY)

    private var g00 = 0.0; private var g01 = 0.0; private var g02 = 0.0
    private var g11 = 0.0; private var g12 = 0.0; private var g22 = 0.0
    private var b0 = 0.0; private var b1 = 0.0; private var b2 = 0.0
    private var kx = 0.0; private var ky = 0.0; private var kz = 0.0
    private var leverArmMeters = 0.0; private var updateCount = 0
    private var hasPrevStance = false; private var prevPeakIdx = -1; private var prevSide = 0

    fun currentLeverArmMeters(): Double = leverArmMeters
    fun currentUpdateCount(): Int = updateCount

    /** Clears all LPF, RLS normal-equation, lever-arm, and previous-stance pairing state. */
    fun clear() {
        resetGyroLpf()
        g00 = 0.0; g01 = 0.0; g02 = 0.0; g11 = 0.0; g12 = 0.0; g22 = 0.0
        b0 = 0.0; b1 = 0.0; b2 = 0.0; kx = 0.0; ky = 0.0; kz = 0.0
        leverArmMeters = 0.0; updateCount = 0; hasPrevStance = false; prevPeakIdx = -1; prevSide = 0
    }

    /** Records one 100 Hz grid sample of body angular velocity (`rad/s`) and unit gravity `(ux, uy, uz)`. */
    @Suppress("LongParameterList", "ReturnCount")
    fun recordGridSample(
        slot: Int, ox: Double, oy: Double, oz: Double, ux: Double, uy: Double, uz: Double, validGravity: Boolean
    ) {
        if (!validGravity || !allFinite(ox, oy, oz) || !allFinite(ux, uy, uz)) {
            resetGyroLpf(); storeAlpha(slot, 0.0, 0.0, 0.0); return
        }
        val fx = gyroLpfX.process(ox); val fy = gyroLpfY.process(oy); val fz = gyroLpfZ.process(oz)
        if (!allFinite(fx, fy, fz)) { resetGyroLpf(); storeAlpha(slot, 0.0, 0.0, 0.0); return }
        if (!hasPrevGyro || gyroSettleCount < LPF_SETTLE_SAMPLES) {
            prevFx = fx; prevFy = fy; prevFz = fz; hasPrevGyro = true; gyroSettleCount++
            storeAlpha(slot, 0.0, 0.0, 0.0); return
        }
        val ax = (fx - prevFx) * Dsp.FS_100_HZ; val ay = (fy - prevFy) * Dsp.FS_100_HZ
        val az = (fz - prevFz) * Dsp.FS_100_HZ; prevFx = fx; prevFy = fy; prevFz = fz
        val dot = ax * ux + ay * uy + az * uz
        val hx = ax - dot * ux; val hy = ay - dot * uy; val hz = az - dot * uz
        if (allFinite(hx, hy, hz)) storeAlpha(slot, hx, hy, hz) else storeAlpha(slot, 0.0, 0.0, 0.0)
    }

    /** Updates online ridge RLS on consecutive opposite-foot stances and reconstructs compensated stance. */
    @Suppress("LongParameterList", "ReturnCount")
    fun onStance(
        peakIdx: Int, side: Int, ux: Double, uy: Double, uz: Double,
        historyStanceMps2: DoubleArray, totalPushed: Int, out: CompensatedStanceResult
    ): Boolean {
        out.clear()
        val idxOk = peakIdx >= 0 && totalPushed > peakIdx
        if (!idxOk || side == 0 || !allFinite(ux, uy, uz)) return false
        val oldestValidIdx = max(0, totalPushed - Dsp.HISTORY_CAPACITY)
        val halfSpan = resolveHalfSpan(peakIdx)
        if (canUpdateRls(peakIdx, side, oldestValidIdx, totalPushed)) {
            updateRlsFromPair(prevPeakIdx, peakIdx, ux, uy, uz, historyStanceMps2)
        }
        hasPrevStance = true; prevPeakIdx = peakIdx; prevSide = side
        return reconstructCompensatedStance(peakIdx, halfSpan, oldestValidIdx, totalPushed, historyStanceMps2, out)
    }

    private fun resolveHalfSpan(peakIdx: Int): Int {
        val pairedStep = hasPrevStance && peakIdx > prevPeakIdx && peakIdx - prevPeakIdx <= MAX_PAIR_STEP_SAMPLES
        return if (pairedStep) ((peakIdx - prevPeakIdx) / 2).coerceIn(Dsp.MIN_HALF_SPAN_SAMPLES, MAX_COMP_HALF_SPAN)
        else MAX_COMP_HALF_SPAN
    }

    private fun canUpdateRls(peakIdx: Int, side: Int, oldestValidIdx: Int, totalPushed: Int): Boolean {
        val opposite = hasPrevStance && side == -prevSide
        val stepOk = peakIdx > prevPeakIdx && peakIdx - prevPeakIdx <= MAX_PAIR_STEP_SAMPLES
        val boundsOk = prevPeakIdx - RLS_HALF_WIN >= oldestValidIdx && peakIdx + RLS_HALF_WIN < totalPushed
        return opposite && stepOk && boundsOk
    }

    @Suppress("LongParameterList")
    private fun updateRlsFromPair(
        prevIdx: Int, currIdx: Int, ux: Double, uy: Double, uz: Double, historyStanceMps2: DoubleArray
    ) {
        if (!isPairFinite(prevIdx, currIdx, historyStanceMps2)) return
        g00 *= RLS_DECAY; g01 *= RLS_DECAY; g02 *= RLS_DECAY; g11 *= RLS_DECAY; g12 *= RLS_DECAY; g22 *= RLS_DECAY
        b0 *= RLS_DECAY; b1 *= RLS_DECAY; b2 *= RLS_DECAY
        var off = -RLS_HALF_WIN
        while (off <= RLS_HALF_WIN) {
            val s0 = (prevIdx + off) % Dsp.HISTORY_CAPACITY; val s1 = (currIdx + off) % Dsp.HISTORY_CAPACITY
            val da = historyStanceMps2[s1] - historyStanceMps2[s0]
            val vx = historyAlphaX[s1] - historyAlphaX[s0]; val vy = historyAlphaY[s1] - historyAlphaY[s0]
            val vz = historyAlphaZ[s1] - historyAlphaZ[s0]
            g00 += vx * vx; g01 += vx * vy; g02 += vx * vz; g11 += vy * vy; g12 += vy * vz; g22 += vz * vz
            b0 += vx * da; b1 += vy * da; b2 += vz * da; off += RLS_STRIDE
        }
        updateCount++
        if (updateCount >= MIN_SOLVE_UPDATES) solveAndProjectLeverArm(ux, uy, uz)
    }

    private fun isPairFinite(prevIdx: Int, currIdx: Int, historyStanceMps2: DoubleArray): Boolean {
        var off = -RLS_HALF_WIN
        while (off <= RLS_HALF_WIN) {
            val s0 = (prevIdx + off) % Dsp.HISTORY_CAPACITY; val s1 = (currIdx + off) % Dsp.HISTORY_CAPACITY
            val da = historyStanceMps2[s1] - historyStanceMps2[s0]
            val vx = historyAlphaX[s1] - historyAlphaX[s0]; val vy = historyAlphaY[s1] - historyAlphaY[s0]
            val vz = historyAlphaZ[s1] - historyAlphaZ[s0]
            if (!da.isFinite() || !allFinite(vx, vy, vz)) return false
            off += RLS_STRIDE
        }
        return true
    }

    @Suppress("ReturnCount")
    private fun solveAndProjectLeverArm(ux: Double, uy: Double, uz: Double) {
        val a00 = g00 + RLS_RIDGE; val a01 = g01; val a02 = g02
        val a11 = g11 + RLS_RIDGE; val a12 = g12; val a22 = g22 + RLS_RIDGE
        val c00 = a11 * a22 - a12 * a12; val c01 = a02 * a12 - a01 * a22; val c02 = a01 * a12 - a02 * a11
        val det = a00 * c00 + a01 * c01 + a02 * c02
        if (!det.isFinite() || det <= MIN_DET) return
        val c11 = a00 * a22 - a02 * a02; val c12 = a01 * a02 - a00 * a12; val c22 = a00 * a11 - a01 * a01
        val rawX = (c00 * b0 + c01 * b1 + c02 * b2) / det; val rawY = (c01 * b0 + c11 * b1 + c12 * b2) / det
        val rawZ = (c02 * b0 + c12 * b1 + c22 * b2) / det
        if (!allFinite(rawX, rawY, rawZ)) return
        val kDotU = rawX * ux + rawY * uy + rawZ * uz
        val px = rawX - kDotU * ux; val py = rawY - kDotU * uy; val pz = rawZ - kDotU * uz
        if (!allFinite(px, py, pz)) return
        val norm = sqrt(px * px + py * py + pz * pz)
        if (!norm.isFinite()) return
        val scale = if (norm > MAX_LEVER_ARM_METERS) MAX_LEVER_ARM_METERS / norm else 1.0
        kx = px * scale; ky = py * scale; kz = pz * scale; leverArmMeters = min(norm, MAX_LEVER_ARM_METERS)
    }

    @Suppress("LongParameterList", "ReturnCount")
    private fun reconstructCompensatedStance(
        peakIdx: Int, halfSpan: Int, oldestValidIdx: Int, totalPushed: Int,
        historyStanceMps2: DoubleArray, out: CompensatedStanceResult
    ): Boolean {
        val lb = max(oldestValidIdx, peakIdx - halfSpan); val rb = min(totalPushed - 1, peakIdx + halfSpan)
        val len = rb - lb + 1
        if (len !in MIN_COMP_WINDOW_LEN..scratchComp.size || peakIdx !in (lb + 1) until rb) return false
        for (m in 0 until len) {
            val s = (lb + m) % Dsp.HISTORY_CAPACITY
            val v = historyStanceMps2[s] - (kx * historyAlphaX[s] + ky * historyAlphaY[s] + kz * historyAlphaZ[s])
            if (!v.isFinite()) return false
            scratchComp[m] = v
        }
        val pc = findLocalPeakRel(peakIdx - lb, len); val compPeak = scratchComp[pc]
        val compFloor = Dsp.HALF * (minScratch(0, pc - 1) + minScratch(pc + 1, len - 1))
        val compAmp = compPeak - compFloor
        if (compPeak <= 0.0 || !compAmp.isFinite() || compAmp < Dsp.MIN_STANCE_AMPLITUDE_MPS2) return false
        val zeroCrossMs = computeZeroCrossWidthMs(pc, len)
        if (!zeroCrossMs.isFinite() || zeroCrossMs !in MIN_COMP_ZERO_CROSS_MS..MAX_COMP_ZERO_CROSS_MS) return false
        out.valid = true; out.compPeakMps2 = compPeak; out.compAmpMps2 = compAmp
        out.compZeroCrossMs = zeroCrossMs; out.leverArmMeters = leverArmMeters; out.updateCount = updateCount
        return true
    }

    private fun findLocalPeakRel(peakRel: Int, len: Int): Int {
        val from = max(1, peakRel - PEAK_SEARCH_RADIUS); val to = min(len - 2, peakRel + PEAK_SEARCH_RADIUS)
        var best = from; for (i in (from + 1)..to) if (scratchComp[i] > scratchComp[best]) best = i; return best
    }

    private fun minScratch(from: Int, to: Int): Double {
        var m = scratchComp[from]; for (i in (from + 1)..to) if (scratchComp[i] < m) m = scratchComp[i]; return m
    }

    @Suppress("ReturnCount")
    private fun computeZeroCrossWidthMs(pc: Int, len: Int): Double {
        var ic = -1; for (i in pc downTo 0) if (scratchComp[i] <= 0.0) { ic = i; break }
        var to = -1; for (i in pc until len) if (scratchComp[i] <= 0.0) { to = i; break }
        if (ic < 0 || to < 0) return Double.NaN
        var tIcMs = ic * Dsp.GRID_STEP_MS.toDouble()
        if (ic < pc && scratchComp[ic + 1] > scratchComp[ic]) {
            val f = ((0.0 - scratchComp[ic]) / (scratchComp[ic + 1] - scratchComp[ic])).coerceIn(0.0, 1.0)
            tIcMs += f * Dsp.GRID_STEP_MS
        }
        var tToMs = to * Dsp.GRID_STEP_MS.toDouble()
        if (to > pc && scratchComp[to - 1] > scratchComp[to]) {
            val f = ((0.0 - scratchComp[to]) / (scratchComp[to - 1] - scratchComp[to])).coerceIn(0.0, 1.0)
            tToMs -= f * Dsp.GRID_STEP_MS
        }
        return tToMs - tIcMs
    }

    private fun resetGyroLpf() {
        gyroLpfX.reset(); gyroLpfY.reset(); gyroLpfZ.reset()
        hasPrevGyro = false; gyroSettleCount = 0; prevFx = 0.0; prevFy = 0.0; prevFz = 0.0
    }
    private fun storeAlpha(slot: Int, hx: Double, hy: Double, hz: Double) {
        historyAlphaX[slot] = hx; historyAlphaY[slot] = hy; historyAlphaZ[slot] = hz
    }
    private fun allFinite(a: Double, b: Double, c: Double): Boolean = a.isFinite() && b.isFinite() && c.isFinite()
}
