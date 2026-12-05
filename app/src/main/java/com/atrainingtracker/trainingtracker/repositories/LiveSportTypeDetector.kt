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

package com.atrainingtracker.trainingtracker.repositories

import com.atrainingtracker.banalservice.BSportType

/**
 * Snapshot of live session signals driving automatic `SportType` resolution for Offline OSM render
 * theme switching (`REQ-MAP-082.3`).
 */
internal data class LiveSportTypeDetectionInput(
    val isUserSportLocked: Boolean,
    val userSportTypeId: Long,
    val activeRemoteDeviceIds: Set<Long>,
    val bSportType: BSportType
)

/**
 * Pure-JVM resolver separating specific `SportType` detection (Tier 1: explicit user lock or
 * unique sensor/equipment linkage) from base-sport inference (Tier 2: movement-pattern
 * `KinematicSportTypeDiscriminator` or unlinked hardware sensors) (`REQ-MAP-082.3`).
 *
 * Returning `null` when no specific `SportType` is detected prevents movement-inferred
 * `BSportType.BIKE` from falsely mapping to `Bike` (`MAPSFORGE_BIKER`) instead of Tier-2
 * `BSportType.BIKE` (`CYCLING_GRAVEL`).
 */
internal object LiveSportTypeDetector {

    /**
     * Resolves the active specific `sportTypeId` or `null` when only `BSportType` / Global
     * fallback should apply (`REQ-MAP-082.3`).
     */
    fun resolveLiveSportTypeId(
        input: LiveSportTypeDetectionInput,
        linkedSportResolver: (activeDeviceIds: Set<Long>, bSportType: BSportType) -> Long?
    ): Long? = when {
        input.isUserSportLocked -> input.userSportTypeId.takeIf { it > 0L }
        input.activeRemoteDeviceIds.isEmpty() -> null
        else -> linkedSportResolver(input.activeRemoteDeviceIds, input.bSportType)?.takeIf { it > 0L }
    }
}
