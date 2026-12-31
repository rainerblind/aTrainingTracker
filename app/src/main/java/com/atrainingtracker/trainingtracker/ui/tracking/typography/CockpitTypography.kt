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

package com.atrainingtracker.trainingtracker.ui.tracking.typography

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.atrainingtracker.R
import java.util.concurrent.ConcurrentHashMap

/**
 * Compatibility typealiases preserving legacy `ui.tracking.typography` imports after relocating
 * [CockpitFontWeight] and [CockpitFontFamily] to `com.atrainingtracker.trainingtracker.settings` (`REQ-ARC-012.2`).
 */
typealias CockpitFontWeight = com.atrainingtracker.trainingtracker.settings.CockpitFontWeight
typealias CockpitFontFamily = com.atrainingtracker.trainingtracker.settings.CockpitFontFamily

/**
 * Maps a domain [CockpitFontWeight] to a Compose [FontWeight].
 */
fun CockpitFontWeight.asFontWeight(): FontWeight = when (this) {
    CockpitFontWeight.NORMAL -> FontWeight.Normal
    CockpitFontWeight.SEMI_BOLD -> FontWeight.SemiBold
    CockpitFontWeight.BOLD -> FontWeight.Bold
}

/**
 * Active typography configuration for the Cockpit HUD.
 */
data class CockpitTypographyConfig(
    val family: CockpitFontFamily = CockpitFontFamily.SYSTEM_DEFAULT,
    val weight: CockpitFontWeight = CockpitFontWeight.SEMI_BOLD,
    val resolvedFontFamily: FontFamily = FontFamily.Default
)

/**
 * CompositionLocal providing active Cockpit HUD typography configuration.
 * Decoupled from SensorFieldState and database schemas.
 */
val LocalCockpitTypography = compositionLocalOf { CockpitTypographyConfig() }

/**
 * Safe resolver for Cockpit typography with offline and JVM unit test fallbacks.
 */
object CockpitTypography {

    private val fontCache = ConcurrentHashMap<CockpitFontFamily, FontFamily>()

    /**
     * Resolves the [FontFamily] corresponding to the given [CockpitFontFamily].
     * Uses defensive fallback on exceptions or unavailable font resources.
     */
    fun resolveFontFamily(family: CockpitFontFamily): FontFamily {
        return fontCache.computeIfAbsent(family) {
            runCatching {
                when (family) {
                    CockpitFontFamily.SYSTEM_DEFAULT -> FontFamily.Default
                    CockpitFontFamily.SEVEN_SEGMENT -> FontFamily(Font(R.font.orbitron))
                    CockpitFontFamily.MODERN_ATHLETIC -> FontFamily(Font(R.font.roboto_condensed))
                    CockpitFontFamily.MONOSPACE -> FontFamily(Font(R.font.roboto_mono))
                    CockpitFontFamily.PLAYFUL -> FontFamily(Font(R.font.comic_neue))
                    CockpitFontFamily.BEBAS_NEUE -> FontFamily(Font(R.font.bebas_neue))
                    CockpitFontFamily.TEKO -> FontFamily(Font(R.font.teko))
                    CockpitFontFamily.BARLOW_CONDENSED -> FontFamily(Font(R.font.barlow_condensed))
                    CockpitFontFamily.OSWALD -> FontFamily(Font(R.font.oswald))
                    CockpitFontFamily.CHAKRA_PETCH -> FontFamily(Font(R.font.chakra_petch))
                    CockpitFontFamily.OXANIUM -> FontFamily(Font(R.font.oxanium))
                    CockpitFontFamily.RAJDHANI -> FontFamily(Font(R.font.rajdhani))
                    CockpitFontFamily.MONTSERRAT -> FontFamily(Font(R.font.montserrat))
                }
            }.getOrElse {
                fallbackFontFamily(family)
            }
        }
    }

    /**
     * Creates a [CockpitTypographyConfig] with the given family, weight, and resolved [FontFamily].
     */
    fun resolveConfig(
        family: CockpitFontFamily = CockpitFontFamily.SYSTEM_DEFAULT,
        weight: CockpitFontWeight = CockpitFontWeight.SEMI_BOLD
    ): CockpitTypographyConfig {
        return CockpitTypographyConfig(
            family = family,
            weight = weight,
            resolvedFontFamily = resolveFontFamily(family)
        )
    }

    /**
     * Standard fallback Compose font families for test environments and offline devices.
     */
    fun fallbackFontFamily(family: CockpitFontFamily): FontFamily {
        return when (family) {
            CockpitFontFamily.SYSTEM_DEFAULT -> FontFamily.Default
            CockpitFontFamily.SEVEN_SEGMENT -> FontFamily.Default
            CockpitFontFamily.MODERN_ATHLETIC -> FontFamily.SansSerif
            CockpitFontFamily.MONOSPACE -> FontFamily.Monospace
            CockpitFontFamily.PLAYFUL -> FontFamily.Cursive
            CockpitFontFamily.BEBAS_NEUE,
            CockpitFontFamily.TEKO,
            CockpitFontFamily.BARLOW_CONDENSED,
            CockpitFontFamily.OSWALD,
            CockpitFontFamily.CHAKRA_PETCH,
            CockpitFontFamily.OXANIUM,
            CockpitFontFamily.RAJDHANI,
            CockpitFontFamily.MONTSERRAT -> FontFamily.SansSerif
        }
    }
}
