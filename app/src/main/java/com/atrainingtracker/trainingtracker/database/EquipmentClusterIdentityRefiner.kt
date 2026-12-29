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

package com.atrainingtracker.trainingtracker.database

import com.atrainingtracker.banalservice.BSportType

/**
 * Returns `true` when [EquipmentAndSportTypeDiscoveryManager.InferredIdentity.isHighConfidence]
 * stems from multi-sport hardware (`linkedSportIds.size >= 2`) without an explicit detailed user
 * override and [cluster]'s `probableSportId` belongs to `linkedSportIds` (`REQ-SET-030.4`).
 */
@JvmOverloads
fun EquipmentAndSportTypeDiscoveryManager.InferredIdentity.canRefineWithCluster(
    cluster: WorkoutCluster,
    explicitUserSportId: Long = -1L
): Boolean {
    if (explicitUserSportId > 0L || !isHighConfidence || linkedSportIds.size < 2) return false
    val clusterSportId = cluster.probableSportId
    return clusterSportId > 0L && clusterSportId in linkedSportIds
}

/**
 * Refines a high-confidence multi-sport hardware [identity] against a matched [cluster]
 * (`REQ-SET-030.4`).
 *
 * Explicit user detailed sport pre-selection ([explicitUserSportId] > 0L, `REQ-TRK-104.3`),
 * single-sport hardware (`linkedSportIds.size <= 1`, `REQ-SET-030.2`), and disjoint clusters
 * (`cluster.probableSportId !in linkedSportIds`) preserve [identity] verbatim.
 */
@JvmOverloads
fun EquipmentAndSportTypeDiscoveryManager.refineIdentityWithCluster(
    identity: EquipmentAndSportTypeDiscoveryManager.InferredIdentity,
    cluster: WorkoutCluster,
    explicitUserSportId: Long = -1L
): EquipmentAndSportTypeDiscoveryManager.InferredIdentity {
    if (!identity.canRefineWithCluster(cluster, explicitUserSportId)) return identity
    val clusterSportId = cluster.probableSportId
    val resolvedBSport = sportTypeManager.getBSportType(clusterSportId).takeIf { it != BSportType.UNKNOWN }
        ?: identity.bSportType
    val resolvedStravaName = sportTypeManager.getStravaName(clusterSportId)
    return identity.copy(
        sportId = clusterSportId,
        bSportType = resolvedBSport,
        stravaSportName = resolvedStravaName,
        uploadToStrava = if (resolvedStravaName != null) 1 else 0
    )
}
