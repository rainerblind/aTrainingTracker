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

package com.atrainingtracker.trainingtracker.settings

import androidx.annotation.StringRes
import com.atrainingtracker.R

/**
 * Boldness / weight options for the Cockpit HUD (`REQ-UI-212`, `REQ-ARC-012.2`).
 */
enum class CockpitFontWeight {
    NORMAL,
    SEMI_BOLD,
    BOLD;

    fun getDisplayNameRes(): Int = when (this) {
        NORMAL -> R.string.tuning_weight_normal
        SEMI_BOLD -> R.string.tuning_weight_semi_bold
        BOLD -> R.string.tuning_weight_bold
    }
}

/**
 * Curated selectable font families for the Cockpit HUD (`REQ-UI-212`, `REQ-ARC-012.2`).
 */
enum class CockpitFontFamily {
    SYSTEM_DEFAULT,
    SEVEN_SEGMENT,
    MODERN_ATHLETIC,
    MONOSPACE,
    PLAYFUL,
    BEBAS_NEUE,
    TEKO,
    BARLOW_CONDENSED,
    OSWALD,
    CHAKRA_PETCH,
    OXANIUM,
    RAJDHANI,
    MONTSERRAT;

    fun getDisplayNameRes(): Int = when (this) {
        SYSTEM_DEFAULT -> R.string.tuning_font_system_default
        SEVEN_SEGMENT -> R.string.tuning_font_seven_segment
        MODERN_ATHLETIC -> R.string.tuning_font_modern_athletic
        MONOSPACE -> R.string.tuning_font_monospace
        PLAYFUL -> R.string.tuning_font_playful
        BEBAS_NEUE -> R.string.tuning_font_bebas_neue
        TEKO -> R.string.tuning_font_teko
        BARLOW_CONDENSED -> R.string.tuning_font_barlow_condensed
        OSWALD -> R.string.tuning_font_oswald
        CHAKRA_PETCH -> R.string.tuning_font_chakra_petch
        OXANIUM -> R.string.tuning_font_oxanium
        RAJDHANI -> R.string.tuning_font_rajdhani
        MONTSERRAT -> R.string.tuning_font_montserrat
    }
}

/**
 * Configurable visual styling variants for cockpit sensor tiles (`REQ-UI-258`, `REQ-UI-276`, `REQ-ARC-012.2`).
 */
enum class SensorFieldVariant(@StringRes val titleResId: Int) {
    CLASSIC_SEAMLESS(R.string.sensor_field_variant_v0),
    OUTLINED_TILES(R.string.sensor_field_variant_v1),
    ELEVATED_CARDS(R.string.sensor_field_variant_v2),
    SOFT_CAPSULES(R.string.sensor_field_variant_v3);

    val displayName: String
        get() = when (this) {
            CLASSIC_SEAMLESS -> "Classic Seamless Grid"
            OUTLINED_TILES -> "Modern Outlined Sport Tiles"
            ELEVATED_CARDS -> "Elevated Sports Cards"
            SOFT_CAPSULES -> "Soft Accent Capsules"
        }

    companion object {
        val VARIANT_0_BASELINE = CLASSIC_SEAMLESS
        val VARIANT_1_OUTLINED_TILES = OUTLINED_TILES
        val VARIANT_2_ELEVATED_CARDS = ELEVATED_CARDS
        val VARIANT_3_CAPSULES = SOFT_CAPSULES

        fun fromStorage(name: String?): SensorFieldVariant = when (name) {
            "CLASSIC_SEAMLESS", "VARIANT_0_BASELINE" -> CLASSIC_SEAMLESS
            "OUTLINED_TILES", "VARIANT_1_OUTLINED_TILES" -> OUTLINED_TILES
            "ELEVATED_CARDS", "VARIANT_2_ELEVATED_CARDS" -> ELEVATED_CARDS
            "SOFT_CAPSULES", "VARIANT_3_CAPSULES" -> SOFT_CAPSULES
            else -> CLASSIC_SEAMLESS
        }
    }
}
