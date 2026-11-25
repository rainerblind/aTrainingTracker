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

package com.atrainingtracker.trainingtracker.ui.map.offline

/**
 * Selectable Mapsforge v5 render theme mode for Offline OpenStreetMap tiles (`REQ-MAP-073.1`,
 * `REQ-MAP-073.2`).
 *
 * - [AUTO] follows `ATrainingTrackerMap`'s Light vs. Dark/AMOLED mode automatically.
 * - [OUTDOOR_CYCLING_TOPO] forces the high-contrast Light Cycling/Gravel/Topo theme.
 * - [AMOLED_OUTDOOR_DARK] forces the battery-saving AMOLED Outdoor Dark theme (`REQ-MAP-021`).
 * - [CUSTOM] loads a SAF-imported external Mapsforge XML render theme (e.g., *Elevate*),
 *   falling back gracefully to [AUTO] if the file is absent or invalid.
 */
enum class OfflineMapRenderTheme {
    AUTO,
    OUTDOOR_CYCLING_TOPO,
    AMOLED_OUTDOOR_DARK,
    CUSTOM;

    companion object {
        /** Canonical default theme preference following Light/Dark app theme automatically. */
        val DEFAULT: OfflineMapRenderTheme = AUTO

        /**
         * Defensively resolves a persisted token into [OfflineMapRenderTheme], falling back to
         * [DEFAULT] for null, blank, or unrecognized future tokens.
         */
        @JvmStatic
        fun safeValueOf(raw: String?): OfflineMapRenderTheme {
            if (raw.isNullOrBlank()) return DEFAULT
            return entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) } ?: DEFAULT
        }

        /**
         * Resolves [preference] (excluding a valid [CUSTOM] file) into the concrete built-in
         * bundled theme ([OUTDOOR_CYCLING_TOPO] or [AMOLED_OUTDOOR_DARK]) for the given [isDark]
         * presentation state.
         */
        @JvmStatic
        fun resolveEffectiveBuiltIn(
            preference: OfflineMapRenderTheme,
            isDark: Boolean
        ): OfflineMapRenderTheme = when (preference) {
            OUTDOOR_CYCLING_TOPO -> OUTDOOR_CYCLING_TOPO
            AMOLED_OUTDOOR_DARK -> AMOLED_OUTDOOR_DARK
            AUTO, CUSTOM -> if (isDark) AMOLED_OUTDOOR_DARK else OUTDOOR_CYCLING_TOPO
        }
    }
}
