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

package com.atrainingtracker.trainingtracker.ui.components.core

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Pure mathematical calculations and boundary constants for split pane viewports (REQ-UI-223 / ATT-1890).
 */
object SplitPaneMath {
    const val DEFAULT_SPLIT_FRACTION: Float = 0.50f
    private const val MIN_SPLIT_FRACTION: Float = 0.05f
    private const val MAX_SPLIT_FRACTION: Float = 0.95f
    val MIN_MAP_HEIGHT: Dp = 120.dp
    val MIN_LOWER_HEIGHT: Dp = 160.dp
    val DIVIDER_TOUCH_HEIGHT: Dp = 48.dp
    val GRIP_WIDTH: Dp = 32.dp
    val GRIP_HEIGHT: Dp = 4.dp

    fun calculateAvailableHeight(totalHeightPx: Float, dividerHeightPx: Float): Float {
        if (!totalHeightPx.isFinite() || !dividerHeightPx.isFinite()) return 1f
        return (totalHeightPx - dividerHeightPx).coerceAtLeast(1f)
    }

    fun calculateMinFraction(minTopHeightPx: Float, availableHeightPx: Float): Float {
        if (!minTopHeightPx.isFinite() || !availableHeightPx.isFinite() || availableHeightPx <= 0f) {
            return MIN_SPLIT_FRACTION
        }
        return (minTopHeightPx / availableHeightPx).coerceIn(MIN_SPLIT_FRACTION, MAX_SPLIT_FRACTION)
    }

    fun calculateMaxFraction(minBottomHeightPx: Float, availableHeightPx: Float, minFraction: Float): Float {
        val safeMin = if (minFraction.isFinite()) {
            minFraction.coerceIn(MIN_SPLIT_FRACTION, MAX_SPLIT_FRACTION)
        } else {
            MIN_SPLIT_FRACTION
        }
        if (!minBottomHeightPx.isFinite() || !availableHeightPx.isFinite() || availableHeightPx <= 0f) {
            return MAX_SPLIT_FRACTION.coerceAtLeast(safeMin)
        }
        return (1f - (minBottomHeightPx / availableHeightPx)).coerceIn(safeMin, MAX_SPLIT_FRACTION)
    }

    fun updateFraction(
        currentFraction: Float,
        deltaPx: Float,
        availableHeightPx: Float,
        minFraction: Float,
        maxFraction: Float
    ): Float {
        val safeMin = if (minFraction.isFinite()) {
            minFraction.coerceIn(MIN_SPLIT_FRACTION, MAX_SPLIT_FRACTION)
        } else {
            MIN_SPLIT_FRACTION
        }
        val safeMax = if (maxFraction.isFinite()) {
            maxFraction.coerceIn(safeMin, MAX_SPLIT_FRACTION)
        } else {
            MAX_SPLIT_FRACTION.coerceAtLeast(safeMin)
        }
        val safeCurrent = if (currentFraction.isFinite()) {
            currentFraction.coerceIn(safeMin, safeMax)
        } else {
            DEFAULT_SPLIT_FRACTION.coerceIn(safeMin, safeMax)
        }
        if (!deltaPx.isFinite() || !availableHeightPx.isFinite() || availableHeightPx <= 0f) {
            return safeCurrent
        }
        val deltaFraction = deltaPx / availableHeightPx
        return (safeCurrent + deltaFraction).coerceIn(safeMin, safeMax)
    }
}
