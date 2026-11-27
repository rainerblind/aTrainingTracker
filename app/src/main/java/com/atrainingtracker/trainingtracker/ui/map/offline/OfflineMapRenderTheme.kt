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
 * Persisted Mapsforge v5 render theme preference for Offline OpenStreetMap tiles (`REQ-MAP-073.1`,
 * `REQ-MAP-073.2`).
 *
 * - [AUTO] (default) always follows the active Light vs. Dark/AMOLED mode automatically (both
 *   global app theme and tracking-tab `CockpitThemeMode.ALWAYS_DARK` override, mirroring
 *   `REQ-MAP-021`): Light -> `outdoor_cycling_topo.xml`, Dark/AMOLED -> `amoled_outdoor_dark.xml`.
 * - [CUSTOM] loads a SAF-imported external Mapsforge XML render theme (e.g., *Elevate*),
 *   falling back gracefully to [AUTO] if the file is absent or invalid.
 */
enum class OfflineMapRenderTheme {
    AUTO,
    CUSTOM;

    companion object {
        /** Canonical default theme preference following Light/Dark app & cockpit theme automatically. */
        val DEFAULT: OfflineMapRenderTheme = AUTO

        /**
         * Defensively resolves a persisted token into [OfflineMapRenderTheme].
         *
         * Safely upgrades legacy manual mode tokens (`OUTDOOR_CYCLING_TOPO`, `AMOLED_OUTDOOR_DARK`,
         * `CYCLING_TOPO`, `AMOLED_DARK`), null, blank, or unrecognized future tokens to [DEFAULT]
         * (`AUTO`) so upgraded users automatically follow Light/Dark mode without crashes.
         */
        @JvmStatic
        fun safeValueOf(raw: String?): OfflineMapRenderTheme {
            if (raw.isNullOrBlank()) return DEFAULT
            return if (raw.trim().equals(CUSTOM.name, ignoreCase = true)) {
                CUSTOM
            } else {
                DEFAULT
            }
        }
    }
}
