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

package com.atrainingtracker.trainingtracker.ui.map

import kotlin.math.roundToInt

/**
 * Precomputed 256-entry color lookup table (LUT) for line-density heatmaps.
 * Maps 8-bit accumulated pass intensity to sequential gradients:
 * - Canonical Blue: Light Cyan (#00E5FF) -> Pure Blue (#0000FF) -> Deep Indigo (#311B92) (ATT-4769 / REQ-MAP-056.2).
 * - Warm Hot: Yellow (#FFF176) -> Orange (#FF9800) -> Red (#E53935) -> Dark Red (#880E4F) (ATT-4933 / REQ-MAP-057.2).
 *
 * @param opacity The global layer opacity scaling (0.0 to 1.0).
 * @param stops Custom color stops array: (position 0.0..1.0, intArrayOf(R, G, B, baseAlpha)). Defaults to [BLUE_STOPS].
 */
class ThermalColorLut(
    val opacity: Double = 1.0,
    val stops: Array<Pair<Float, IntArray>> = BLUE_STOPS
) {
    val table: IntArray = IntArray(LUT_SIZE)

    init {
        table[0] = 0 // Index 0 is fully transparent

        for (i in 1..MAX_CHANNEL_VALUE) {
            val t = i / MAX_CHANNEL_FLOAT
            var lower = stops[0]
            var upper = stops.last()
            for (s in 0 until stops.size - 1) {
                if (t >= stops[s].first && t <= stops[s + 1].first) {
                    lower = stops[s]
                    upper = stops[s + 1]
                    break
                }
            }

            val range = upper.first - lower.first
            val frac = if (range > 0f) ((t - lower.first) / range).coerceIn(0f, 1f) else 0f

            val r = interpolateChannel(lower.second[0], upper.second[0], frac)
            val g = interpolateChannel(lower.second[1], upper.second[1], frac)
            val b = interpolateChannel(lower.second[2], upper.second[2], frac)
            val baseAlpha = interpolateChannel(lower.second[ALPHA_INDEX], upper.second[ALPHA_INDEX], frac)
            val a = (baseAlpha * opacity).roundToInt().coerceIn(0, MAX_CHANNEL_VALUE)

            table[i] = ((a and CHANNEL_MASK) shl ALPHA_SHIFT) or
                ((r and CHANNEL_MASK) shl RED_SHIFT) or
                ((g and CHANNEL_MASK) shl GREEN_SHIFT) or
                (b and CHANNEL_MASK)
        }
    }

    private fun interpolateChannel(start: Int, end: Int, fraction: Float): Int =
        (start + fraction * (end - start)).roundToInt().coerceIn(0, MAX_CHANNEL_VALUE)

    /**
     * Resolves the 32-bit ARGB color for an accumulated intensity [0..255].
     */
    fun getColor(intensity: Int): Int {
        val clamped = intensity.coerceIn(0, MAX_CHANNEL_VALUE)
        return table[clamped]
    }

    companion object {
        private const val LUT_SIZE = 256
        private const val MAX_CHANNEL_VALUE = 255
        private const val MAX_CHANNEL_FLOAT = 255.0f
        private const val CHANNEL_MASK = 0xFF
        private const val ALPHA_INDEX = 3
        private const val ALPHA_SHIFT = 24
        private const val RED_SHIFT = 16
        private const val GREEN_SHIFT = 8

        /**
         * Classic 3-stop sequential blue gradient stops (pre-ATT-4833 / REQ-MAP-058.1).
         * Single-pass paths remain subtle (~20% base alpha), moderate overlap ~30%, frequent ~70%.
         */
        val CLASSIC_BLUE_STOPS: Array<Pair<Float, IntArray>> = arrayOf(
            Pair(0.00f, intArrayOf(0, 229, 255, 51)),
            Pair(0.50f, intArrayOf(0, 0, 255, 77)),
            Pair(1.00f, intArrayOf(49, 27, 146, 180))
        )

        /**
         * Canonical 3-stop sequential blue gradient stops (ATT-504 / REQ-MAP-056.2).
         * Single-pass paths remain clearly legible (~55% alpha); frequent corridors reach ~85-100%.
         */
        val BLUE_STOPS: Array<Pair<Float, IntArray>> = arrayOf(
            Pair(0.00f, intArrayOf(0, 229, 255, 140)),
            Pair(0.50f, intArrayOf(0, 0, 255, 204)),
            Pair(1.00f, intArrayOf(49, 27, 146, 255))
        )

        /**
         * Warm sequential "hot" palette stops (REQ-MAP-057.2, ATT-4933):
         * Aligned with TTColor.HeatmapHot* design tokens (Yellow -> Orange -> Red -> Dark Red).
         */
        val HOT_STOPS: Array<Pair<Float, IntArray>> = arrayOf(
            Pair(0.00f, intArrayOf(255, 241, 118, 140)),
            Pair(0.35f, intArrayOf(255, 152, 0, 204)),
            Pair(0.70f, intArrayOf(229, 57, 53, 235)),
            Pair(1.00f, intArrayOf(136, 14, 79, 255))
        )

        val DEFAULT = ThermalColorLut(opacity = 1.0, stops = BLUE_STOPS)
        val BLUE = DEFAULT
        val HOT = ThermalColorLut(opacity = 1.0, stops = HOT_STOPS)
        val CLASSIC_BLUE = ThermalColorLut(opacity = 0.8, stops = CLASSIC_BLUE_STOPS)
    }
}
