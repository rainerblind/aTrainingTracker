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

package com.atrainingtracker.trainingtracker.util

import kotlin.math.roundToInt

/** Finite-safe [Double] integer rounding (`REQ-STB-058.5`); saturates overflow, uses [fallback] on non-finite. */
fun Double.safeRoundToInt(fallback: Int = 0): Int =
    if (isFinite()) coerceIn(Int.MIN_VALUE.toDouble(), Int.MAX_VALUE.toDouble()).roundToInt() else fallback

/** Finite-safe non-negative integer rounding for distance/telemetry [Double] metrics (`REQ-STB-058.5`). */
fun Double.safeNonNegativeRoundToInt(fallback: Int = 0): Int = safeRoundToInt(fallback).coerceAtLeast(0)

/** Finite-safe [Float] integer rounding (`REQ-STB-058.5`); saturates overflow, uses [fallback] on non-finite. */
fun Float.safeRoundToInt(fallback: Int = 0): Int =
    if (isFinite()) coerceIn(Int.MIN_VALUE.toFloat(), Int.MAX_VALUE.toFloat()).roundToInt() else fallback

/** Finite-safe [Float] clamp (`REQ-STB-058.4`, `REQ-STB-058.5`); guards non-finite and inverted bounds. */
fun Float.safeCoerceIn(min: Float, max: Float, fallback: Float = min): Float {
    val safeFallback = if (fallback.isFinite()) fallback else 0f
    return when {
        !min.isFinite() || !max.isFinite() || min > max -> safeFallback
        !isFinite() -> safeFallback.coerceIn(min, max)
        else -> coerceIn(min, max)
    }
}
