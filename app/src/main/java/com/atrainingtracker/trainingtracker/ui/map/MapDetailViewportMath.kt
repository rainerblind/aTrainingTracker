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

/**
 * Pure mathematical functions for normalizing and projecting horizontal viewport offsets
 * across decoupled spatial (distance) and temporal (time) domains in [MapDetailLayout] (REQ-UI-232, REQ-UI-234).
 */
object MapDetailViewportMath {

    /**
     * Translates a normalized start progress fraction in [0.0, 1.0 - 1.0/zoomScale]
     * to a concrete domain start offset in meters or seconds.
     *
     * @param fraction Dimensionless start fraction.
     * @param totalSpan Total domain span (meters or seconds).
     * @param zoomScale Viewport horizontal magnification factor (>= 1.0f).
     * @return Clamped domain start value in `[0.0, totalSpan - totalSpan / zoomScale]`.
     */
    fun fractionToDomain(fraction: Double, totalSpan: Double, zoomScale: Float): Double {
        if (!totalSpan.isFinite() || totalSpan <= 0.0 || !fraction.isFinite()) return 0.0
        val safeZoom = if (zoomScale.isFinite()) zoomScale.coerceAtLeast(1.0f) else 1.0f
        val maxStart = (totalSpan - totalSpan / safeZoom).coerceAtLeast(0.0)
        val raw = fraction * totalSpan
        return if (raw.isFinite()) raw.coerceIn(0.0, maxStart) else 0.0
    }

    /**
     * Translates a concrete domain start offset in meters or seconds to a normalized
     * dimensionless start progress fraction in `[0.0, 1.0 - 1.0/zoomScale]`.
     *
     * @param domainVal Concrete domain start value (meters or seconds).
     * @param totalSpan Total domain span (meters or seconds).
     * @param zoomScale Viewport horizontal magnification factor (>= 1.0f).
     * @return Clamped dimensionless start fraction.
     */
    fun domainToFraction(domainVal: Double, totalSpan: Double, zoomScale: Float): Double {
        if (!totalSpan.isFinite() || totalSpan <= 0.0 || !domainVal.isFinite()) return 0.0
        val safeZoom = if (zoomScale.isFinite()) zoomScale.coerceAtLeast(1.0f) else 1.0f
        val maxFraction = (1.0 - 1.0 / safeZoom).coerceAtLeast(0.0)
        val raw = domainVal / totalSpan
        return if (raw.isFinite()) raw.coerceIn(0.0, maxFraction) else 0.0
    }

    /**
     * Calculates the dynamic status bar clearance top offset (in pixels) for floating map controls
     * (e.g. Share FAB and overlay buttons) when the collapsing header moves offscreen (REQ-UI-491).
     *
     * @param useStatusBarsPadding Whether the layout is in full-screen mode applying status bars padding.
     * @param statusBarHeightPx Height of the Android system status bar in pixels.
     * @param currentTopPaddingPx Current uncollapsed top padding of the layout viewport in pixels.
     * @return Extra top clearance offset in pixels needed to prevent controls colliding with status bar.
     */
    fun calculateFloatingControlsTopOffsetPx(
        useStatusBarsPadding: Boolean,
        statusBarHeightPx: Int,
        currentTopPaddingPx: Int
    ): Int {
        if (!useStatusBarsPadding) return 0
        return (statusBarHeightPx - currentTopPaddingPx).coerceAtLeast(0)
    }
}
