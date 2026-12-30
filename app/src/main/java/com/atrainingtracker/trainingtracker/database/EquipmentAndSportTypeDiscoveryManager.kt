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

import android.content.Context
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.odometry.MovingSpeedSummary
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation

/**
 * High-level manager to coordinate lookups across multiple database helpers.
 */
class EquipmentAndSportTypeDiscoveryManager @androidx.annotation.VisibleForTesting internal constructor(
    context: Context,
    val sportTypeManager: SportTypeDatabaseManager = SportTypeDatabaseManager.getInstance(context),
    val activeDevicesHelper: ActiveDevicesDbHelper = ActiveDevicesDbHelper.getInstance(context),
    val equipmentDbHelper: EquipmentDbHelper = EquipmentDbHelper.getInstance(context),
    val sportTypeEquipmentLinkHelper: SportTypeEquipmentLinkManager = SportTypeEquipmentLinkManager.getInstance(context),
    val workoutSummariesManager: WorkoutSummariesDatabaseManager = WorkoutSummariesDatabaseManager.getInstance(context)
) {

    data class InferredIdentity @JvmOverloads constructor(
        val sportId: Long,
        val bSportType: BSportType,
        val equipmentId: Long,
        val stravaSportName: String?,
        val uploadToStrava: Int,
        val isHighConfidence: Boolean,
        val linkedSportIds: Set<Long> = emptySet()
    )

    companion object {
        /**
         * Minimum stop-filtered moving seconds (`v > 0.8 m/s`) required before substituting
         * moving-speed statistics for session-wide average speed during sport/equipment
         * identity resolution (`REQ-FIL-030.4`, `ATT-8891`).
         */
        const val MIN_MOVING_SAMPLES_FOR_IDENTITY = 10

        @Volatile
        private var INSTANCE: EquipmentAndSportTypeDiscoveryManager? = null

        @JvmStatic
        fun getInstance(context: Context): EquipmentAndSportTypeDiscoveryManager {
            return INSTANCE ?: synchronized(this) {
                val appContext = context.applicationContext ?: context
                INSTANCE ?: EquipmentAndSportTypeDiscoveryManager(appContext).also {
                    INSTANCE = it
                }
            }
        }

        /**
         * Selects the speed in m/s used for sport/equipment candidate resolution (`REQ-FIL-030.4`).
         *
         * - Below [MIN_MOVING_SAMPLES_FOR_IDENTITY] moving seconds (e.g. indoor/treadmill or short
         *   walks), falls back strictly to [sessionAvgSpeed].
         * - For [BSportType.BIKE], evaluates representative cycling cruising speed
         *   `max(movingMeanMps, 0.5 * (p50Mps + p90Mps))` so multi-stop errand rides resolve cleanly
         *   to cycling sports/equipment rather than walking/running brackets.
         * - For `UNKNOWN`, `RUN`, or `CONFLICT`, uses `movingMeanMps` (never `p90Mps`) so fast
         *   `4.3–5.6 m/s` running intervals are not misclassified into `MTB`/`BIKE`.
         */
        @JvmStatic
        fun resolveEffectiveSpeedForIdentity(
            bSportType: BSportType,
            sessionAvgSpeed: Double,
            movingSummary: MovingSpeedSummary?
        ): Double {
            if (movingSummary == null ||
                movingSummary.movingSampleCount < MIN_MOVING_SAMPLES_FOR_IDENTITY ||
                !movingSummary.movingMeanMps.isFinite() ||
                movingSummary.movingMeanMps <= 0.0
            ) {
                return sessionAvgSpeed
            }
            if (bSportType == BSportType.BIKE) {
                val mean = movingSummary.movingMeanMps
                val p50 = if (movingSummary.p50Mps.isFinite() && movingSummary.p50Mps > 0.0) movingSummary.p50Mps else mean
                val p90 = if (movingSummary.p90Mps.isFinite() && movingSummary.p90Mps > 0.0) movingSummary.p90Mps else mean
                return maxOf(mean, 0.5 * (p50 + p90))
            }
            return movingSummary.movingMeanMps
        }

        /**
         * Resolves the `sportTypeId` captured in `TrackerService.BanalFinalizationSnapshot`
         * (`REQ-FIL-030.4`, `ATT-8891`, `REQ-TRK-104.3`, `REQ-TRK-104.4`).
         *
         * Preserves explicit detailed user selection (`banalService.explicitUserSelectedSportTypeId > 0L`)
         * verbatim, preserves explicit `OTHER` (`userSelectedSport == BSportType.UNKNOWN`) Tier-1
         * sovereignty (with optional `UNKNOWN`-consistent sensor refinement), and lets base-only
         * `BIKE`/`RUN` selection refine via sensors/moving-speed discovery within that `BSportType`.
         */
        @JvmStatic
        @Suppress("TooGenericExceptionCaught")
        fun resolveSnapshotSportTypeId(
            context: Context,
            banalService: BANALService.BANALServiceComm,
            deviceIds: Set<Long>,
            bSport: BSportType,
            userSelectedSport: BSportType?,
            avgSpeed: Double,
            avgSpeedCalculable: Boolean,
            movingSummary: MovingSpeedSummary?
        ): Long {
            val explicitUserSportId = runCatching { banalService.explicitUserSelectedSportTypeId }.getOrDefault(-1L)
            val resolvedExplicitOrOther = when {
                explicitUserSportId > 0L -> explicitUserSportId
                userSelectedSport == BSportType.UNKNOWN -> resolveBaseOtherSnapshotSportId(
                    context = context,
                    banalService = banalService,
                    deviceIds = deviceIds
                )
                else -> -1L
            }
            if (resolvedExplicitOrOther > 0L) return resolvedExplicitOrOther
            return try {
                val discoveryManager = getInstance(context)
                val effectiveBSport = userSelectedSport ?: bSport
                val requireBaseMatch = userSelectedSport != null &&
                    (deviceIds.isNotEmpty() || effectiveBSport == BSportType.UNKNOWN)
                val hasMovingFloor = movingSummary != null &&
                    movingSummary.movingSampleCount >= MIN_MOVING_SAMPLES_FOR_IDENTITY
                if (avgSpeedCalculable || hasMovingFloor) {
                    val identitySpeed = resolveEffectiveSpeedForIdentity(effectiveBSport, avgSpeed, movingSummary)
                    if (requireBaseMatch) {
                        discoveryManager.resolveSportTypeForLockedBaseSport(deviceIds, effectiveBSport, identitySpeed)
                    } else {
                        discoveryManager.resolveSportType(deviceIds, effectiveBSport, identitySpeed)
                    }
                } else {
                    if (requireBaseMatch) {
                        discoveryManager.resolveSportTypeForLockedBaseSport(deviceIds, effectiveBSport)
                    } else {
                        discoveryManager.resolveSportType(deviceIds, effectiveBSport)
                    }
                }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                BANALService.getDefaultSportTypeId()
            }
        }

        private fun resolveBaseOtherSnapshotSportId(
            context: Context,
            banalService: BANALService.BANALServiceComm,
            deviceIds: Set<Long>
        ): Long {
            val linkedOther = if (deviceIds.isNotEmpty()) {
                runCatching {
                    getInstance(context).resolveLiveLinkedSportTypeId(deviceIds, BSportType.UNKNOWN, true)
                }.getOrNull()
            } else {
                null
            }
            val fallbackId = runCatching { banalService.sportTypeId }.getOrDefault(0L)
            return linkedOther?.takeIf { it > 0L } ?: fallbackId.takeIf { it > 0L } ?: -1L
        }

        @JvmStatic
        @JvmOverloads
        @androidx.annotation.VisibleForTesting
        fun resetForTesting(newInstance: EquipmentAndSportTypeDiscoveryManager? = null) {
            synchronized(this) {
                INSTANCE = newInstance
            }
        }
    }

    /**
     * Returns all linked equipment ids for a given set of active devices
     */
    fun getLinkedEquipmentIds(activeDeviceIds: Set<Long>): Set<Long> {
        if (activeDeviceIds.isEmpty()) return emptySet()

        return activeDeviceIds.flatMap { deviceId ->
            equipmentDbHelper.getLinkedEquipmentIdsFromDeviceId(deviceId)
        }.filter { id -> !equipmentDbHelper.isEquipmentRetired(id) }.toSet()
    }

    /**
     *  Returns the names of all equipment linked to the active devices.
     */
    fun getLinkedEquipmentNames(activeDeviceIds: Set<Long>): Set<String> {
        val equipmentIds = getLinkedEquipmentIds(activeDeviceIds)
        if (equipmentIds.isEmpty()) return emptySet()

        return equipmentIds.filter { it > 0 }.mapNotNull { id ->
            equipmentDbHelper.getEquipmentNameFromId(id)
        }.toSet()
    }

    /**
     * Returns all linked equipment ids for a workoutId
     */
    fun getLinkedEquipmentIds(workoutId: Long): Set<Long> {
        val activeDeviceIds = activeDevicesHelper.getDatabaseIdsOfActiveDevices(workoutId)
        return getLinkedEquipmentIds(activeDeviceIds.toSet())
    }

    /**
     * Helper for workout-based lookup of equipment names
     */
    fun getLinkedEquipmentNames(workoutId: Long): Set<String> {
        val activeDeviceIds = activeDevicesHelper.getDatabaseIdsOfActiveDevices(workoutId).toSet()
        return getLinkedEquipmentNames(activeDeviceIds)
    }

    /**
     * Returns all SportType IDs linked to a set of active devices.
     * Logic: Devices -> Equipment -> SportTypes
     */
    fun getLinkedSportTypeIds(activeDeviceIds: Set<Long>): Set<Long> {
        val linkedEquipmentIds = getLinkedEquipmentIds(activeDeviceIds)
        if (linkedEquipmentIds.isEmpty()) return emptySet()

        return linkedEquipmentIds.flatMap { equipmentId ->
            sportTypeEquipmentLinkHelper.getSportTypeIdsForEquipment(equipmentId)
        }.toSet()
    }

    /**
    * Returns the names of all SportTypes linked to the active devices.
    */
    fun getLinkedSportTypeNames(activeDeviceIds: Set<Long>): Set<String> {
        val sportTypeIds = getLinkedSportTypeIds(activeDeviceIds)
        if (sportTypeIds.isEmpty()) return emptySet()

        return sportTypeIds.mapNotNull { id ->
            sportTypeManager.getUIName(id)
        }.toSet()
    }

    /**
     * Bulk-loads linked sport type UI names keyed by equipment ID for `O(1)` device list hydration
     * (`REQ-SET-147.5`).
     */
    fun getLinkedSportTypeNamesByEquipmentId(): Map<Long, List<String>> {
        val sportRows = runCatching { sportTypeManager.allSportTypeRecords }.getOrDefault(emptyList())
        if (sportRows.isEmpty()) return emptyMap()
        val retiredIds = runCatching { equipmentDbHelper.retiredEquipmentIds }.getOrDefault(emptySet())
        val result = mutableMapOf<Long, LinkedHashSet<String>>()
        for (row in sportRows) {
            val eqIds = runCatching {
                sportTypeEquipmentLinkHelper.getEquipmentIdsForSport(row.id)
            }.getOrDefault(emptyList())
            for (eqId in eqIds) {
                if (eqId > 0L && eqId !in retiredIds && row.uiName.isNotBlank()) {
                    result.getOrPut(eqId) { LinkedHashSet() }.add(row.uiName)
                }
            }
        }
        return result.mapValues { it.value.toList() }
    }

    /**
     * Returns all SportType IDs linked to a specific workout.
     */
    fun getLinkedSportTypeIds(workoutId: Long): Set<Long> {
        val activeDeviceIds = activeDevicesHelper.getDatabaseIdsOfActiveDevices(workoutId)
        return getLinkedSportTypeIds(activeDeviceIds.toSet())
    }

    /**
     * Helper for workout-based lookup of SportType names
     */
    fun getLinkedSportTypeNames(workoutId: Long): Set<String> {
        val activeDeviceIds = activeDevicesHelper.getDatabaseIdsOfActiveDevices(workoutId).toSet()
        if (activeDeviceIds.isEmpty()) return emptySet()

        return getLinkedSportTypeNames(activeDeviceIds)
    }


    /**
     * Returns all SportType IDs that match to a given BSportType and average speed.
     */
    fun getSpeedBasedSportTypeIds(bSportType: BSportType, averageSpeed: Double): Set<Long> {
        return sportTypeManager.getSportTypesIdList(bSportType, averageSpeed).toSet()
    }

    fun getSpeedBasedSportTypeNames(bSportType: BSportType?, averageSpeed: Double): Set<String> {
        if (bSportType == null) return emptySet()

        val sportTypeIds = getSpeedBasedSportTypeIds(bSportType, averageSpeed)
        if (sportTypeIds.isEmpty()) return emptySet()

        return sportTypeIds.mapNotNull { id ->
            sportTypeManager.getUIName(id)
        }.toSet()
    }

    /**
     * Returns all candidate BSportTypes supported by a given base sport type and average speed (ATT-773, REQ-SET-064).
     * When tracking without sensors or explicit user pre-selection, intermediate speeds (e.g. ~3.0 m/s)
     * may suggest multiple plausible base sports (e.g. RUN and BIKE).
     *
     * @param bSportType The initial base sport type (e.g. UNKNOWN).
     * @param averageSpeed The session's average speed in m/s.
     * @return A set of candidate BSportTypes matching the speed profile.
     */
    fun getCandidateBSportTypes(bSportType: BSportType, averageSpeed: Double): Set<BSportType> {
        val speedSportTypeIds = getSpeedBasedSportTypeIds(bSportType, averageSpeed)
        val candidateBSports = speedSportTypeIds.mapNotNull { sportTypeManager.getBSportType(it) }.toSet()
        return when {
            candidateBSports.isNotEmpty() -> candidateBSports
            bSportType != BSportType.UNKNOWN -> setOf(bSportType)
            else -> emptySet()
        }
    }

    /**
     * Moving-speed-aware overload of [getCandidateBSportTypes] (`REQ-FIL-030.4`, `ATT-8891`).
     */
    fun getCandidateBSportTypes(
        bSportType: BSportType,
        averageSpeed: Double,
        movingSummary: MovingSpeedSummary?
    ): Set<BSportType> = getCandidateBSportTypes(
        bSportType,
        resolveEffectiveSpeedForIdentity(bSportType, averageSpeed, movingSummary)
    )

    fun getEquipmentNamesForSport(sportName: String): Set<String> {
        val sportId = sportTypeManager.getSportTypeIdFromUIName(sportName)
        if (sportId == -1L) return emptySet()

        val equipmentIds = sportTypeEquipmentLinkHelper.getEquipmentIdsForSport(sportId)
        return equipmentIds.filter { it > 0 && !equipmentDbHelper.isEquipmentRetired(it) }.mapNotNull { id ->
            equipmentDbHelper.getEquipmentNameFromId(id)
        }.toSet()
    }

    fun getEquipmentNamesForSports(sportNames: Set<String>): Set<String> {
        if (sportNames.isEmpty()) return emptySet()

        return sportNames.mapNotNull { sportName ->
            getEquipmentNamesForSport(sportName)
        }.flatten().toSet()
    }



    fun getSportNamesForEquipment(equipmentName: String): Set<String> {
        val equipmentId = equipmentDbHelper.getEquipmentId(equipmentName)
        if (equipmentId == -1L) return emptySet()

        val sportTypeIds = sportTypeEquipmentLinkHelper.getSportTypeIdsForEquipment(equipmentId)
        return sportTypeIds.mapNotNull { id ->
            sportTypeManager.getUIName(id)
        }.toSet()
    }

    /**
     * Returns the names of all SportTypes linked to a list of equipment names.
     */
    fun getSportNamesForEquipmentList(equipmentNames: List<String>): List<String> {
        return equipmentNames.flatMap { getSportNamesForEquipment(it) }.distinct()
    }


    /**
     * Resolves the "Best" SportType ID by cross-referencing sensors and speed.
     */
    fun resolveSportType(
        activeDeviceIds: Set<Long>,
        bSportType: BSportType,
        averageSpeed: Double
    ): Long = resolveSportTypeInternal(activeDeviceIds, bSportType, averageSpeed, requireMatchingBSportType = false)

    /**
     * Resolves the "Best" SportType ID strictly constrained to a base-locked [bSportType] so
     * cross-sport hardware sensors and speed matches cannot overwrite the locked base sport
     * (`REQ-TRK-104.4`).
     */
    fun resolveSportTypeForLockedBaseSport(
        activeDeviceIds: Set<Long>,
        bSportType: BSportType,
        averageSpeed: Double
    ): Long = resolveSportTypeInternal(activeDeviceIds, bSportType, averageSpeed, requireMatchingBSportType = true)

    private fun resolveSportTypeInternal(
        activeDeviceIds: Set<Long>,
        bSportType: BSportType,
        averageSpeed: Double,
        requireMatchingBSportType: Boolean
    ): Long {
        val enforceBaseMatch = requireMatchingBSportType && bSportType != BSportType.CONFLICT
        val matchesBase: (Long) -> Boolean = { sportId ->
            !enforceBaseMatch || sportTypeManager.getBSportType(sportId) == bSportType
        }
        val candidatesFromDevices = getLinkedSportTypeIds(activeDeviceIds)
            .filter { it > 0L && matchesBase(it) }
            .toSet()

        // first, the most simple case:  Everything is fine and the sport type is unique
        if (candidatesFromDevices.size == 1) {
            return candidatesFromDevices.first()
        }

        val candidatesFromAverageSpeed = getSpeedBasedSportTypeIds(bSportType, averageSpeed)
            .filter { it > 0L && matchesBase(it) }
            .toSet()

        // 1. Get the intersection of devices and speed
        val candidates = candidatesFromDevices intersect candidatesFromAverageSpeed

        return when {
            // Perfect match: Both sensors and speed-based guess point to the same sport(s)
            candidates.isNotEmpty() -> candidates.first()

            // Disagreement: Sensors found something, but speed doesn't match
            // Trust the hardware sensors over the speed-based guess
            candidatesFromDevices.isNotEmpty() -> candidatesFromDevices.first()

            // Fallback: No hardware links, use the speed-based guess
            candidatesFromAverageSpeed.isNotEmpty() -> candidatesFromAverageSpeed.first()

            // Absolute Fallback: First of BSportType based (default sport ID if empty)
            else -> sportTypeManager.getSportTypesIdList(bSportType).firstOrNull()
                ?: BANALService.getDefaultSportTypeId()
        }
    }

    /**
     * Moving-speed-aware overload of [resolveSportType] (`REQ-FIL-030.4`, `ATT-8891`).
     */
    fun resolveSportType(
        activeDeviceIds: Set<Long>,
        bSportType: BSportType,
        averageSpeed: Double,
        movingSummary: MovingSpeedSummary?
    ): Long = resolveSportType(
        activeDeviceIds,
        bSportType,
        resolveEffectiveSpeedForIdentity(bSportType, averageSpeed, movingSummary)
    )

    /**
     * Return the first SportType ID that is linked to a set of active device or the first of the given BSportType.
     */
    fun resolveSportType(activeDeviceIds: Set<Long>, bSportType: BSportType): Long =
        getLinkedSportTypeIds(activeDeviceIds).firstOrNull()
            ?: sportTypeManager.getSportTypesIdList(bSportType).firstOrNull()
            ?: BANALService.getDefaultSportTypeId()

    /**
     * Base-locked variant of [resolveSportType] (no speed) that filters linked sensors strictly to
     * [bSportType] (`REQ-TRK-104.4`).
     */
    fun resolveSportTypeForLockedBaseSport(activeDeviceIds: Set<Long>, bSportType: BSportType): Long {
        val enforceBaseMatch = bSportType != BSportType.CONFLICT
        val linkedSportTypeIds = getLinkedSportTypeIds(activeDeviceIds).filter { sportId ->
            sportId > 0L && (!enforceBaseMatch || sportTypeManager.getBSportType(sportId) == bSportType)
        }
        return linkedSportTypeIds.firstOrNull()
            ?: sportTypeManager.getSportTypesIdList(bSportType).firstOrNull()
            ?: BANALService.getDefaultSportTypeId()
    }

    /**
     * Resolves identity using in-memory active devices for immediate accuracy in TrackerService.
     */
    fun resolveIdentity(deviceIds: Set<Long>, bSportType: BSportType, averageSpeed: Double): InferredIdentity =
        resolveIdentityInternal(deviceIds, bSportType, averageSpeed, requireMatchingBSportType = false)

    /**
     * Resolves identity strictly constrained to a base-locked [bSportType] so cross-sport hardware
     * sensors and equipment cannot override the locked base sport (`REQ-TRK-104.4`).
     */
    fun resolveIdentityForLockedBaseSport(
        deviceIds: Set<Long>,
        bSportType: BSportType,
        averageSpeed: Double
    ): InferredIdentity =
        resolveIdentityInternal(deviceIds, bSportType, averageSpeed, requireMatchingBSportType = true)

    private fun resolveIdentityInternal(
        deviceIds: Set<Long>,
        bSportType: BSportType,
        averageSpeed: Double,
        requireMatchingBSportType: Boolean
    ): InferredIdentity {
        val enforceBaseMatch = requireMatchingBSportType && bSportType != BSportType.CONFLICT
        val matchesBase: (Long) -> Boolean = { sportId ->
            !enforceBaseMatch || sportTypeManager.getBSportType(sportId) == bSportType
        }
        val uniqueEquipmentId = resolveUniqueEquipmentFromDevices(deviceIds, bSportType)?.takeIf { eqId ->
            !enforceBaseMatch || sportTypeEquipmentLinkHelper.getSportTypeIdsForEquipment(eqId)
                .any { it > 0L && matchesBase(it) }
        }

        var sportId: Long = -1
        var equipmentId: Long = -1
        var isHighConfidence = false
        var resolvedLinkedSportIds: Set<Long> = emptySet()

        if (uniqueEquipmentId != null) {
            equipmentId = uniqueEquipmentId
            isHighConfidence = true
            val linkedSportIds = sportTypeEquipmentLinkHelper.getSportTypeIdsForEquipment(equipmentId)
                .filter { it > 0L && matchesBase(it) }
            resolvedLinkedSportIds = linkedSportIds.toSet()
            sportId = when {
                linkedSportIds.isEmpty() ->
                    resolveSportTypeInternal(deviceIds, bSportType, averageSpeed, requireMatchingBSportType)
                linkedSportIds.size == 1 -> linkedSportIds.first()
                else -> {
                    val candidatesFromSpeed = getSpeedBasedSportTypeIds(bSportType, averageSpeed)
                        .filter { it > 0L && matchesBase(it) }
                        .toSet()
                    val intersect = linkedSportIds intersect candidatesFromSpeed
                    if (intersect.isNotEmpty()) intersect.first() else linkedSportIds.first()
                }
            }
        } else {
            sportId = resolveSportTypeInternal(deviceIds, bSportType, averageSpeed, requireMatchingBSportType)
            val gearCandidates = sportTypeEquipmentLinkHelper.getEquipmentIdsForSport(sportId)
                .filter { !equipmentDbHelper.isEquipmentRetired(it) }
            if (gearCandidates.size == 1) {
                equipmentId = gearCandidates.first()
            }
        }

        val stravaSportName = sportTypeManager.getStravaName(sportId)

        return InferredIdentity(
            sportId = sportId,
            bSportType = sportTypeManager.getBSportType(sportId),
            equipmentId = equipmentId,
            stravaSportName = stravaSportName,
            uploadToStrava = if (stravaSportName != null) 1 else 0,
            isHighConfidence = isHighConfidence,
            linkedSportIds = resolvedLinkedSportIds
        )
    }

    /**
     * Resolves a specific live `sportTypeId` strictly from active remote sensor -> equipment ->
     * sport links without falling back to generic `BSportType` defaults (`REQ-MAP-082.3`).
     *
     * Uses multi-sensor equipment intersection ([resolveUniqueEquipmentFromDevices]) first so a
     * shared HRM plus a bike-specific power/cadence sensor uniquely identifies the active bike's
     * sport (e.g., `MTB` -> `5L`), falling back to a single unique sport across all linked
     * equipment. Returns `null` when sensors are unlinked or ambiguous across multiple sports so
     * callers cleanly defer to Tier-2 `BSportType` resolution.
     */
    internal fun resolveLiveLinkedSportTypeId(
        activeDeviceIds: Set<Long>,
        bSportType: BSportType,
        requireMatchingBSportType: Boolean = false
    ): Long? {
        val enforceBaseMatch = requireMatchingBSportType && bSportType != BSportType.CONFLICT
        val matchesBase: (Long) -> Boolean = { sportId ->
            !enforceBaseMatch || sportTypeManager.getBSportType(sportId) == bSportType
        }
        val resolvedFromUniqueEq = if (activeDeviceIds.isNotEmpty()) {
            resolveUniqueEquipmentFromDevices(activeDeviceIds, bSportType)?.let { eqId ->
                sportTypeEquipmentLinkHelper.getSportTypeIdsForEquipment(eqId)
                    .filter { it > 0L && matchesBase(it) }
                    .toSet()
                    .singleOrNull()
            }
        } else {
            null
        }
        return when {
            activeDeviceIds.isEmpty() -> null
            resolvedFromUniqueEq != null -> resolvedFromUniqueEq
            else -> getLinkedSportTypeIds(activeDeviceIds)
                .filter { it > 0L && matchesBase(it) }
                .toSet()
                .singleOrNull()
        }
    }

    /** Intersects non-empty per-device non-retired equipment sets with `bSportType` fallback (`REQ-SEN-040.4`). */
    private fun resolveUniqueEquipmentFromDevices(deviceIds: Set<Long>, bSportType: BSportType): Long? {
        val perDeviceSets = deviceIds.mapNotNull { deviceId ->
            equipmentDbHelper.getLinkedEquipmentIdsFromDeviceId(deviceId)
                .filter { !equipmentDbHelper.isEquipmentRetired(it) }.toSet().takeIf { it.isNotEmpty() }
        }
        val fullIntersection = if (perDeviceSets.isEmpty()) {
            emptySet()
        } else {
            perDeviceSets.reduce { a, b -> a intersect b }
        }
        return when {
            fullIntersection.size == 1 -> fullIntersection.first()
            fullIntersection.isEmpty() && perDeviceSets.isNotEmpty() && bSportType != BSportType.UNKNOWN ->
                intersectSportFilteredSets(perDeviceSets, bSportType)
            else -> null
        }
    }

    private fun intersectSportFilteredSets(perDeviceSets: List<Set<Long>>, bSportType: BSportType): Long? {
        val sportEqIds = equipmentDbHelper.getEquipmentItems(bSportType, true).map { it.id }.toSet()
        val filtered = perDeviceSets.mapNotNull { (it intersect sportEqIds).takeIf { s -> s.isNotEmpty() } }
        val intersection = if (filtered.isEmpty()) emptySet() else filtered.reduce { a, b -> a intersect b }
        return if (intersection.size == 1) intersection.first() else null
    }

    /**
     * Moving-speed-aware overload of [resolveIdentity] (`REQ-FIL-030.4`, `ATT-8891`).
     */
    fun resolveIdentity(
        deviceIds: Set<Long>,
        bSportType: BSportType,
        averageSpeed: Double,
        movingSummary: MovingSpeedSummary?
    ): InferredIdentity = resolveIdentity(
        deviceIds,
        bSportType,
        resolveEffectiveSpeedForIdentity(bSportType, averageSpeed, movingSummary)
    )

    /**
     *  Determines the best identity (Sport, Equipment, Strava) for a workout.
     *  Implements the arbitration between hardware sensors and route clusters (SCRUM-200).
     */
    fun resolveIdentity(workoutId: Long, bSportType: BSportType, averageSpeed: Double): InferredIdentity {
        val activeDeviceIds = activeDevicesHelper.getDatabaseIdsOfActiveDevices(workoutId).toSet()
        return resolveIdentity(activeDeviceIds, bSportType, averageSpeed)
    }

    /**
     * Workout-ID overload of [resolveIdentityForLockedBaseSport] (`REQ-TRK-104.4`).
     */
    fun resolveIdentityForLockedBaseSport(
        workoutId: Long,
        bSportType: BSportType,
        averageSpeed: Double
    ): InferredIdentity {
        val activeDeviceIds = activeDevicesHelper.getDatabaseIdsOfActiveDevices(workoutId).toSet()
        return resolveIdentityForLockedBaseSport(activeDeviceIds, bSportType, averageSpeed)
    }

    /**
     * Helper to infer identity purely from a sportId (e.g. during manual edit/dialog).
     */
    fun inferIdentityFromSport(sportId: Long): InferredIdentity {
        val sportName = sportTypeManager.getUIName(sportId)
        val linkedEquipment = getEquipmentNamesForSport(sportName)
        val bestEquipmentName = if (linkedEquipment.size == 1) linkedEquipment.first() else null
        val bestEquipmentId = if (bestEquipmentName != null) equipmentDbHelper.getEquipmentId(bestEquipmentName) else -1L

        val stravaSportName = sportTypeManager.getStravaName(sportId)

        return InferredIdentity(
            sportId = sportId,
            bSportType = sportTypeManager.getBSportType(sportId),
            equipmentId = bestEquipmentId,
            stravaSportName = stravaSportName,
            uploadToStrava = if (stravaSportName != null) 1 else 0,
            isHighConfidence = false
        )
    }
}
