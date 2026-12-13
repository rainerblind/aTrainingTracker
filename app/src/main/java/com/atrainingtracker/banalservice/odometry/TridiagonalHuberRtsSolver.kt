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

import kotlin.math.hypot
import kotlin.math.max

/**
 * Pure-Kotlin, zero-external-dependency $O(N)$ symmetric positive-definite (SPD) tridiagonal
 * Huber-IRLS RTS trajectory solver (`REQ-FIL-084.2`, `ATT-10460`).
 *
 * Minimizes coupled 2D East/North quadratic odometry increments plus Huber-robust GNSS anchors:
 * $$\sum_{t=0}^{N-2} w_{\text{odom},t}\left[(E_{t+1}-E_t-dE_t)^2 + (N_{t+1}-N_t-dN_t)^2\right]
 *   + \sum_{t \in \text{GNSS}} w_{g,t}\left[(E_t-E_{g,t})^2 + (N_t-N_{g,t})^2\right]$$
 *
 * Features:
 * - Partitions strictly at `wOdom[t] <= 0.0` (`dt > 5 s` pause boundaries, `REQ-FIL-045.2`) into
 *   independent blocks with zero cross-pause pull.
 * - Handles `len == 1` single-sample blocks and marks zero-GNSS blocks unrefinable (`solvedMask = false`)
 *   so callers delegate those blocks to `ExtendedRtsOdometrySmoother` rather than teleporting to `(0, 0)`.
 * - Uses the cancellation-free Schur-complement diagonal excess recurrence
 *   `excess[k] = wG[k] + (w[k-1] * excess[k-1]) / (w[k-1] + excess[k-1])`, eliminating catastrophic
 *   subtraction under `wOdom = 1e4` (`0.01 m` ZUPT) vs `wG ~ 1e-5` across 10,000+ standing epochs.
 */
@Suppress(
    "MagicNumber", "LongParameterList", "ReturnCount",
    "LoopWithTooManyJumpStatements", "CyclomaticComplexMethod", "NestedBlockDepth", "ComplexCondition"
)
object TridiagonalHuberRtsSolver {

    const val DEFAULT_N_IRLS = 6
    const val DEFAULT_ACC_SCALE = 1.5
    const val DEFAULT_MIN_GNSS_SIGMA_M = 4.0
    const val DEFAULT_MAX_GNSS_ACC_M = 60.0
    const val DEFAULT_HUBER_K = 2.0
    private const val MIN_PIVOT = 1e-12
    private const val MIN_RESIDUAL = 1e-6

    data class SolveResult(val east: DoubleArray, val north: DoubleArray, val solvedMask: BooleanArray)

    private class BlockScratch(maxLen: Int) {
        val u = DoubleArray(max(1, maxLen - 1))
        val dE = DoubleArray(maxLen)
        val dN = DoubleArray(maxLen)
        val wG = DoubleArray(maxLen)
        val rhsEO = DoubleArray(maxLen)
        val rhsNO = DoubleArray(maxLen)
        val blockE = DoubleArray(maxLen)
        val blockN = DoubleArray(maxLen)
    }

    /** Solves all pause-delimited active blocks in $O(N)$ time with [nIrls] Huber-IRLS passes. */
    fun solve(
        gnssEast: DoubleArray,
        gnssNorth: DoubleArray,
        gnssAccM: DoubleArray,
        wOdom: DoubleArray,
        dE: DoubleArray,
        dN: DoubleArray,
        nIrls: Int = DEFAULT_N_IRLS,
        accScale: Double = DEFAULT_ACC_SCALE,
        minGnssSigmaM: Double = DEFAULT_MIN_GNSS_SIGMA_M,
        maxGnssAccM: Double = DEFAULT_MAX_GNSS_ACC_M,
        huberK: Double = DEFAULT_HUBER_K
    ): SolveResult? {
        val n = gnssEast.size
        if (n == 0 || gnssNorth.size != n || gnssAccM.size != n) return null
        if (n > 1 && (wOdom.size != n - 1 || dE.size != n - 1 || dN.size != n - 1)) return null

        val eastOut = DoubleArray(n) { Double.NaN }
        val northOut = DoubleArray(n) { Double.NaN }
        val solvedMask = BooleanArray(n)
        val validGnss = BooleanArray(n)
        val sigmaG = DoubleArray(n)
        val wGBase = DoubleArray(n)
        for (i in 0 until n) {
            val acc = gnssAccM[i]
            val ok = gnssEast[i].isFinite() && gnssNorth[i].isFinite() &&
                acc.isFinite() && acc > 0.0 && acc <= maxGnssAccM
            validGnss[i] = ok
            if (ok) {
                val sg = max(minGnssSigmaM, acc * accScale)
                sigmaG[i] = sg
                wGBase[i] = 1.0 / (sg * sg)
            }
        }

        val maxBlockLen = findMaxBlockLength(n, wOdom)
        val scratch = if (maxBlockLen >= 2) BlockScratch(maxBlockLen) else null

        var start = 0
        while (start < n) {
            var end = start
            while (end < n - 1 && isValidStep(wOdom[end], dE[end], dN[end])) end++
            val len = end - start + 1
            if (len == 1) {
                if (validGnss[start]) {
                    eastOut[start] = gnssEast[start]
                    northOut[start] = gnssNorth[start]
                    solvedMask[start] = true
                }
            } else if (scratch != null && hasAnyValidGnss(validGnss, start, end)) {
                val ok = solveSingleBlock(
                    start, len, gnssEast, gnssNorth, validGnss, sigmaG, wGBase,
                    wOdom, dE, dN, max(1, nIrls), huberK, scratch
                )
                if (ok) {
                    for (k in 0 until len) {
                        eastOut[start + k] = scratch.blockE[k]
                        northOut[start + k] = scratch.blockN[k]
                        solvedMask[start + k] = true
                    }
                }
            }
            start = end + 1
        }
        return SolveResult(eastOut, northOut, solvedMask)
    }

    private fun isValidStep(w: Double, de: Double, dn: Double): Boolean =
        w.isFinite() && w > 0.0 && de.isFinite() && dn.isFinite()

    private fun findMaxBlockLength(n: Int, wOdom: DoubleArray): Int {
        var maxLen = 1
        var start = 0
        while (start < n) {
            var end = start
            while (end < n - 1 && wOdom[end].isFinite() && wOdom[end] > 0.0) end++
            maxLen = max(maxLen, end - start + 1)
            start = end + 1
        }
        return maxLen
    }

    private fun hasAnyValidGnss(valid: BooleanArray, start: Int, end: Int): Boolean {
        for (i in start..end) if (valid[i]) return true
        return false
    }

    private fun solveSingleBlock(
        start: Int, len: Int, gnssEast: DoubleArray, gnssNorth: DoubleArray, validGnss: BooleanArray,
        sigmaG: DoubleArray, wGBase: DoubleArray, wOdom: DoubleArray, dE: DoubleArray, dN: DoubleArray,
        nIrls: Int, huberK: Double, s: BlockScratch
    ): Boolean {
        for (k in 0 until len) { s.rhsEO[k] = 0.0; s.rhsNO[k] = 0.0; s.wG[k] = wGBase[start + k] }
        for (k in 0 until len - 1) {
            val w = wOdom[start + k]; val wde = w * dE[start + k]; val wdn = w * dN[start + k]
            s.rhsEO[k] -= wde; s.rhsEO[k + 1] += wde; s.rhsNO[k] -= wdn; s.rhsNO[k + 1] += wdn
        }
        for (iter in 0 until nIrls) {
            var excess = s.wG[0]; val w0 = wOdom[start]; val p0 = w0 + excess
            if (!p0.isFinite() || p0 < MIN_PIVOT) return false
            s.u[0] = w0 / p0
            s.dE[0] = (s.rhsEO[0] + if (validGnss[start]) s.wG[0] * gnssEast[start] else 0.0) / p0
            s.dN[0] = (s.rhsNO[0] + if (validGnss[start]) s.wG[0] * gnssNorth[start] else 0.0) / p0
            for (k in 1 until len - 1) {
                val wPrev = wOdom[start + k - 1]; val wCurr = wOdom[start + k]; val prevSum = wPrev + excess
                if (!prevSum.isFinite() || prevSum < MIN_PIVOT) return false
                excess = s.wG[k] + (wPrev * excess) / prevSum; val pk = wCurr + excess
                if (!pk.isFinite() || pk < MIN_PIVOT) return false
                s.u[k] = wCurr / pk; val g = start + k
                val rEk = s.rhsEO[k] + if (validGnss[g]) s.wG[k] * gnssEast[g] else 0.0
                val rNk = s.rhsNO[k] + if (validGnss[g]) s.wG[k] * gnssNorth[g] else 0.0
                s.dE[k] = (rEk + wPrev * s.dE[k - 1]) / pk; s.dN[k] = (rNk + wPrev * s.dN[k - 1]) / pk
            }
            val last = len - 1; val wLastPrev = wOdom[start + last - 1]; val lastPrevSum = wLastPrev + excess
            if (!lastPrevSum.isFinite() || lastPrevSum < MIN_PIVOT) return false
            val pLast = s.wG[last] + (wLastPrev * excess) / lastPrevSum
            if (!pLast.isFinite() || pLast < MIN_PIVOT) return false
            val gLast = start + last
            val rELast = s.rhsEO[last] + if (validGnss[gLast]) s.wG[last] * gnssEast[gLast] else 0.0
            val rNLast = s.rhsNO[last] + if (validGnss[gLast]) s.wG[last] * gnssNorth[gLast] else 0.0
            s.dE[last] = (rELast + wLastPrev * s.dE[last - 1]) / pLast
            s.dN[last] = (rNLast + wLastPrev * s.dN[last - 1]) / pLast
            s.blockE[last] = s.dE[last]; s.blockN[last] = s.dN[last]
            if (!s.blockE[last].isFinite() || !s.blockN[last].isFinite()) return false
            for (k in last - 1 downTo 0) {
                val ek = s.dE[k] + s.u[k] * s.blockE[k + 1]; val nk = s.dN[k] + s.u[k] * s.blockN[k + 1]
                if (!ek.isFinite() || !nk.isFinite()) return false
                s.blockE[k] = ek; s.blockN[k] = nk
            }
            if (iter + 1 < nIrls) {
                for (k in 0 until len) {
                    val g = start + k
                    if (validGnss[g]) {
                        val res = hypot(s.blockE[k] - gnssEast[g], s.blockN[k] - gnssNorth[g]) / sigmaG[g]
                        s.wG[k] = wGBase[g] * if (res > huberK) huberK / max(res, MIN_RESIDUAL) else 1.0
                    }
                }
            }
        }
        return true
    }
}
