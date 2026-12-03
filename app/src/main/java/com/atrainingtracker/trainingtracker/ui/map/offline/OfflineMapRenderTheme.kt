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

import java.util.Locale

/**
 * Persisted Mapsforge v5 render theme preset for Offline OpenStreetMap tiles (`REQ-MAP-073.1`,
 * `REQ-MAP-073.2`, `ATT-9865`).
 *
 * Every built-in preset (`CYCLING_GRAVEL` through `ROAD_TOURING`) works 100% offline with zero
 * separate downloads and follows active Light vs. Dark/AMOLED mode automatically (including
 * tracking-tab `CockpitThemeMode.ALWAYS_DARK` overrides, preserving `ATT-9772` & `REQ-MAP-021`):
 * - [CYCLING_GRAVEL] (default): `outdoor_cycling_topo.xml` (Light) / `amoled_outdoor_dark.xml` (Dark).
 * - [HIKING_TRAIL]: `outdoor_hiking_trail.xml` (Light) / `amoled_hiking_trail_dark.xml` (Dark).
 * - [MINIMAL_COURSE]: `minimal_course_light.xml` (Light) / `minimal_course_amoled.xml` (Dark).
 * - [STANDARD_STREET]: `MapsforgeThemes.DEFAULT` (Light) / `amoled_outdoor_dark.xml` (Dark).
 * - [MAPSFORGE_BIKER]: `MapsforgeThemes.BIKER` (Light) / `amoled_outdoor_dark.xml` (Dark).
 * - [ROAD_TOURING]: `MapsforgeThemes.MOTORIDER` (Light) / `amoled_outdoor_dark.xml` (Dark).
 * - [CUSTOM]: SAF-imported external `.zip` theme package (e.g. *Elevate* / *Freizeitkarte*) or
 *   standalone `.xml` render theme, falling back cleanly to [CYCLING_GRAVEL] if absent/unreadable.
 */
enum class OfflineMapRenderTheme {
    CYCLING_GRAVEL,
    HIKING_TRAIL,
    MINIMAL_COURSE,
    STANDARD_STREET,
    MAPSFORGE_BIKER,
    ROAD_TOURING,
    CUSTOM;

    companion object {
        /** Canonical default preset following Light/AMOLED Dark automatically. */
        val DEFAULT: OfflineMapRenderTheme = CYCLING_GRAVEL

        /** All 6 built-in presets available immediately offline inside the APK. */
        val BUILT_IN_PRESETS: List<OfflineMapRenderTheme> = listOf(
            CYCLING_GRAVEL,
            HIKING_TRAIL,
            MINIMAL_COURSE,
            STANDARD_STREET,
            MAPSFORGE_BIKER,
            ROAD_TOURING
        )

        /**
         * Defensively resolves a persisted preference token into [OfflineMapRenderTheme].
         *
         * Safely migrates legacy tokens (`AUTO` from `ATT-9772`, `OUTDOOR_CYCLING_TOPO`,
         * `AMOLED_OUTDOOR_DARK`, `CYCLING_TOPO`, `AMOLED_DARK`), null, blank, or unknown future
         * tokens to [DEFAULT] (`CYCLING_GRAVEL`), reproducing previous users' exact Light/Dark
         * behavior (`Coding Standards §5.6`).
         */
        @JvmStatic
        fun safeValueOf(raw: String?): OfflineMapRenderTheme {
            if (raw.isNullOrBlank()) return DEFAULT
            val normalized = raw.trim().uppercase(Locale.ROOT)
            return when (normalized) {
                "AUTO",
                "OUTDOOR_CYCLING_TOPO",
                "AMOLED_OUTDOOR_DARK",
                "CYCLING_TOPO",
                "AMOLED_DARK" -> CYCLING_GRAVEL
                else -> entries.firstOrNull { it.name == normalized } ?: DEFAULT
            }
        }
    }
}
