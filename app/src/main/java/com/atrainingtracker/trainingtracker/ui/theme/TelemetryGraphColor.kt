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

package com.atrainingtracker.trainingtracker.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color

/**
 * Centralized Light/Dark-aware fixed telemetry color palette and theme-default option
 * for Workout Detail charts and Cockpit sparklines (REQ-UI-530.1, ATT-7759).
 *
 * Every fixed palette token is calibrated in [TTColor] (`Color.kt`) to achieve WCAG 2.1 non-text
 * contrast (>= 3.0:1) against Light (#FFFFFF), Dark (#16161A), and AMOLED (#000000) surfaces.
 */
enum class TelemetryGraphColor(
    val lightColor: Color,
    val darkColor: Color
) {
    THEME_DEFAULT(
        lightColor = LightPrimary,
        darkColor = DarkPrimary
    ),
    CRIMSON(
        lightColor = TTColor.TelemetryCrimsonLight,
        darkColor = TTColor.TelemetryCrimsonDark
    ),
    VIOLET(
        lightColor = TTColor.TelemetryVioletLight,
        darkColor = TTColor.TelemetryVioletDark
    ),
    EMERALD(
        lightColor = TTColor.TelemetryEmeraldLight,
        darkColor = TTColor.WPrimeBalGreen
    ),
    AMBER(
        lightColor = TTColor.TelemetryAmberLight,
        darkColor = TTColor.TelemetryAmberDark
    ),
    TEAL(
        lightColor = TTColor.TelemetryTealLight,
        darkColor = TTColor.TelemetryTealDark
    ),
    MAGENTA(
        lightColor = TTColor.TelemetryMagentaLight,
        darkColor = TTColor.TelemetryMagentaDark
    ),
    CYAN(
        lightColor = TTColor.TelemetryCyanLight,
        darkColor = TTColor.TelemetryCyanDark
    ),
    CORAL(
        lightColor = TTColor.TelemetryCoralLight,
        darkColor = TTColor.TelemetryCoralDark
    );

    /**
     * Resolves the theme-appropriate stroke/accent [Color] for [colorScheme].
     */
    fun resolveColor(
        colorScheme: ColorScheme,
        isDarkTheme: Boolean = isDarkSurface(colorScheme)
    ): Color = when (this) {
        THEME_DEFAULT -> colorScheme.primary
        else -> if (isDarkTheme) darkColor else lightColor
    }

    companion object {
        private const val DARK_SURFACE_LUMINANCE_THRESHOLD = 0.5

        /**
         * All 8 fixed non-theme-default palette colors in canonical display order.
         */
        val PALETTE_COLORS: List<TelemetryGraphColor> = entries.filter { it != THEME_DEFAULT }

        /**
         * Returns true when [colorScheme] uses a dark surface based on relative luminance.
         */
        fun isDarkSurface(colorScheme: ColorScheme): Boolean =
            TTColor.relativeLuminance(colorScheme.surface) < DARK_SURFACE_LUMINANCE_THRESHOLD
    }
}
