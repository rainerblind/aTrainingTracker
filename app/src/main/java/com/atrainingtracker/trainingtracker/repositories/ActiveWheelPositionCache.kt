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

import android.content.Context
import android.util.Log
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.MyDevice
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.WheelPosition
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Focused collaborator owning the generation-guarded in-memory wheel-position and active-bike
 * cache extracted from [BANALServiceRepository] (`REQ-SEN-030.2`, `REQ-STB-045.3`, `REQ-ARC-011.3`).
 */
internal class ActiveWheelPositionCache(
    private val appContext: Context,
    private val repositoryScope: CoroutineScope,
    private val trackBackgroundIoJob: (Job) -> Unit,
    private val activeDeviceIdsProvider: () -> Set<Long>,
    private val onActiveEquipmentResolved: (Long?) -> Unit,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val wheelCacheLock = Any()
    private val wheelPositionsRefreshGeneration = AtomicLong(0L)

    @Volatile internal var cachedActiveWheelPositions: Map<Long, WheelPosition> = emptyMap()
        private set
    @Volatile private var cachedScopedWheelPositions: Map<Pair<Long, Long>, WheelPosition> = emptyMap()
    @Volatile internal var activeEquipmentId: Long? = null
        private set
    @Volatile private var lastObservedItpmsWheelIds: Set<Long> = emptySet()

    fun resetObservedWheelIds() {
        lastObservedItpmsWheelIds = emptySet()
    }

    fun ensureFreshForDevices(wheelDevices: List<MyDevice>, onStaleDetected: () -> Unit) {
        val ids = wheelDevices.map { it.deviceId }.filter { it > 0L }.toSet()
        if (ids.isNotEmpty() && ids != lastObservedItpmsWheelIds) {
            lastObservedItpmsWheelIds = ids
            refreshWheelPositionsCache()
            onStaleDetected()
        }
    }

    fun resolveCachedWheelPosition(eqId: Long?, deviceId: Long): WheelPosition? =
        if (eqId != null && eqId > 0L) {
            cachedScopedWheelPositions[Pair(eqId, deviceId)] ?: cachedActiveWheelPositions[deviceId]
        } else {
            cachedActiveWheelPositions[deviceId]
        }

    fun lookupPositionWithDbFallback(eqId: Long, devId: Long): WheelPosition =
        cachedScopedWheelPositions[Pair(eqId, devId)]
            ?: cachedActiveWheelPositions[devId]
            ?: EquipmentRepository.getInstance(appContext).getWheelPosition(eqId, devId)
            ?: WheelPosition.UNSPECIFIED

    /** Refreshes in-memory wheel position mappings off the main thread (`REQ-SEN-030.2`, `REQ-SEN-040.2`, `.4`). */
    @Suppress("TooGenericExceptionCaught")
    fun refreshWheelPositionsCache() {
        val generation = wheelPositionsRefreshGeneration.incrementAndGet()
        trackBackgroundIoJob(repositoryScope.launch(ioDispatcher) {
            try {
                val eqRepo = EquipmentRepository.getInstance(appContext)
                val equipmentList = eqRepo.equipmentList.filter { !it.isRetired }
                val newScopedMap = mutableMapOf<Pair<Long, Long>, WheelPosition>()
                val activeDeviceIds = activeDeviceIdsProvider()

                for (eq in equipmentList) {
                    for ((devId, pos) in eqRepo.getDeviceWheelPositionsForEquipment(eq.id)) {
                        newScopedMap[Pair(eq.id, devId)] = pos
                    }
                }
                val resolvedEqId = resolveUniqueBikeIdForDevices(activeDeviceIds, eqRepo, equipmentList)
                val newActiveDeviceMap = mutableMapOf<Long, WheelPosition>()
                if (resolvedEqId != null) {
                    for ((key, pos) in newScopedMap) {
                        if (key.first == resolvedEqId) newActiveDeviceMap[key.second] = pos
                    }
                } else {
                    for ((key, pos) in newScopedMap) newActiveDeviceMap.putIfAbsent(key.second, pos)
                }

                val committed = synchronized(wheelCacheLock) {
                    if (wheelPositionsRefreshGeneration.get() != generation) {
                        false
                    } else {
                        cachedScopedWheelPositions = newScopedMap.toMap()
                        activeEquipmentId = resolvedEqId
                        cachedActiveWheelPositions = newActiveDeviceMap.toMap()
                        true
                    }
                }
                if (committed && wheelPositionsRefreshGeneration.get() == generation) {
                    onActiveEquipmentResolved(resolvedEqId)
                }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                runCatching { if (DEBUG) Log.w(TAG, "Failed to refresh wheel positions cache: ${e.message}") }
            }
        })
    }

    fun resolveUniqueBikeIdForWheelDevices(convergedWheelIds: Set<Long>): Long? = runCatching {
        if (convergedWheelIds.isEmpty()) return@runCatching null
        val eqRepo = EquipmentRepository.getInstance(appContext)
        resolveUniqueBikeIdForDevices(convergedWheelIds, eqRepo, eqRepo.equipmentList.filter { !it.isRetired })
    }.getOrNull()

    fun setCachedWheelPosition(deviceId: Long, position: WheelPosition, equipmentId: Long? = null) {
        synchronized(wheelCacheLock) {
            wheelPositionsRefreshGeneration.incrementAndGet()
            cachedActiveWheelPositions = cachedActiveWheelPositions + (deviceId to position)
            if (equipmentId != null) {
                cachedScopedWheelPositions = cachedScopedWheelPositions + (Pair(equipmentId, deviceId) to position)
                activeEquipmentId = equipmentId
            }
        }
    }

    fun simulateActiveEquipmentResolved(equipmentId: Long?) {
        synchronized(wheelCacheLock) {
            wheelPositionsRefreshGeneration.incrementAndGet()
            activeEquipmentId = equipmentId
        }
    }

    private fun resolveUniqueBikeIdForDevices(
        deviceIds: Set<Long>,
        eqRepo: EquipmentRepository,
        nonRetiredEquipment: List<EquipmentDbHelper.EquipmentData>
    ): Long? {
        if (deviceIds.isEmpty()) return null
        val activeBikes = nonRetiredEquipment.filter { it.sportType == BSportType.BIKE }
        val bikeLinkedDevices = activeBikes.associate { it.id to eqRepo.getDeviceIdsForEquipment(it.id).toSet() }
        val nonEmptyPerDeviceBikeSets = deviceIds.mapNotNull { devId ->
            activeBikes.filter { bikeLinkedDevices[it.id]?.contains(devId) == true }
                .map { it.id }.toSet().takeIf { it.isNotEmpty() }
        }
        val intersection = nonEmptyPerDeviceBikeSets.reduceOrNull { acc, set -> acc intersect set }.orEmpty()
        return intersection.singleOrNull()
    }

    companion object {
        private const val TAG = "ActiveWheelPosCache"
        private val DEBUG = BANALService.getDebug(true)
    }
}
