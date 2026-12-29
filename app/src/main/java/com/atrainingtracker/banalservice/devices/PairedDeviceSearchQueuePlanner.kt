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

package com.atrainingtracker.banalservice.devices

import java.util.Deque

/**
 * Pure-JVM search-queue planner for [DeviceManager.startSearchForPairedDevices] (`REQ-CON-076`).
 * Executes strictly under `mRemoteDeviceLifecycleLock -> mSearchQueue` with zero IPC/teardown under locks.
 */
object PairedDeviceSearchQueuePlanner {

    /** Post-lock actions for [DeviceManager] to execute strictly outside locks. */
    data class PlanResult(
        val shouldStartNewCycle: Boolean, val shouldRefreshBleSession: Boolean,
        val bleSessionDevices: List<MyRemoteDevice>, val devicesToShutDown: List<MyRemoteDevice>,
        val nextActiveFilter: DeviceType?
    )

    private data class PlanInput(
        val current: MyRemoteDevice?, val activeFilter: DeviceType?,
        val existing: Collection<MyRemoteDevice>, val remoteDevices: MutableMap<Long, MyRemoteDevice>,
        val searchQueue: Deque<MyRemoteDevice>, val deviceTries: MutableMap<MyRemoteDevice, Int>,
        val filter: DeviceType?, val isWorkoutActive: Boolean,
        val freeTierRestricted: Boolean, val maxFreeDevices: Int, val tries: Int
    )

    @Suppress("LongParameterList")
    @JvmStatic
    fun planSearchQueue(
        currentlySearching: MyRemoteDevice?, activeSearchDeviceTypeFilter: DeviceType?,
        existingRemoteDevices: Collection<MyRemoteDevice>, remoteDevices: MutableMap<Long, MyRemoteDevice>,
        searchQueue: Deque<MyRemoteDevice>, deviceTries: MutableMap<MyRemoteDevice, Int>,
        filterDeviceType: DeviceType?, isWorkoutActive: Boolean,
        freeTierQuotaRestricted: Boolean, maxFreeExternalDevices: Int, defaultSearchTries: Int
    ): PlanResult {
        val input = PlanInput(
            currentlySearching, activeSearchDeviceTypeFilter, existingRemoteDevices, remoteDevices, searchQueue,
            deviceTries, filterDeviceType, isWorkoutActive, freeTierQuotaRestricted, maxFreeExternalDevices,
            defaultSearchTries.coerceAtLeast(1)
        )
        return when {
            currentlySearching == null -> planIdleCycle(input)
            filterDeviceType == null && activeSearchDeviceTypeFilter == null ->
                PlanResult(false, false, emptyList(), emptyList(), null)
            filterDeviceType == null -> planActiveWidening(input, currentlySearching)
            else -> planActiveScoped(input, currentlySearching, filterDeviceType)
        }
    }

    private fun planIdleCycle(p: PlanInput): PlanResult {
        val toShutDown = if (p.filter != null) evictNonMatching(p, null, p.filter) else emptyList()
        for (dev in p.existing) {
            val matches = p.filter == null || dev.deviceType == p.filter
            if (matches && !p.searchQueue.contains(dev)) p.searchQueue.addFirst(dev)
        }
        if (p.freeTierRestricted) while (p.searchQueue.size > p.maxFreeDevices) p.searchQueue.removeLast()
        if (p.filter == null) p.deviceTries.clear()
        for (dev in p.searchQueue) p.deviceTries[dev] = p.tries
        return PlanResult(true, true, ArrayList(p.searchQueue), toShutDown, p.filter)
    }

    private fun planActiveWidening(p: PlanInput, current: MyRemoteDevice): PlanResult {
        seedMinimumTries(p.deviceTries, current, p.tries)
        val prioritized = LinkedHashSet<MyRemoteDevice>(); val widened = LinkedHashSet<MyRemoteDevice>()
        for (dev in p.searchQueue) {
            if (dev === current || dev.isReceivingData) continue
            if (p.activeFilter != null && dev.deviceType == p.activeFilter) prioritized.add(dev) else widened.add(dev)
        }
        for (dev in p.existing) if (dev !== current && !dev.isReceivingData && dev !in prioritized) widened.add(dev)
        p.searchQueue.clear(); prioritized.forEach(p.searchQueue::addLast); widened.forEach(p.searchQueue::addLast)
        val maxQueued = (p.maxFreeDevices - 1).coerceAtLeast(0)
        if (p.freeTierRestricted) while (p.searchQueue.size > maxQueued) p.searchQueue.removeLast()
        for (dev in p.searchQueue) seedMinimumTries(p.deviceTries, dev, p.tries)
        return PlanResult(false, true, buildActiveBleTargets(current, p.searchQueue), emptyList(), null)
    }

    private fun planActiveScoped(p: PlanInput, current: MyRemoteDevice, filter: DeviceType): PlanResult {
        if (current.deviceType == filter) seedMinimumTries(p.deviceTries, current, p.tries)
        val candidates = LinkedHashSet<MyRemoteDevice>().apply {
            val addIfMatch: (MyRemoteDevice) -> Unit = { d ->
                if (d.deviceType == filter && !d.isReceivingData && d !== current) add(d)
            }
            p.searchQueue.forEach(addIfMatch)
            p.existing.forEach(addIfMatch)
            p.remoteDevices.values.forEach(addIfMatch)
        }.toList()
        val toShutDown = if (!p.isWorkoutActive) {
            if (current.deviceType != filter) p.deviceTries[current] = 1
            evictNonMatching(p, current, filter)
        } else emptyList()
        candidates.forEach { p.searchQueue.remove(it) }
        candidates.reversed().forEach { p.searchQueue.addFirst(it); seedMinimumTries(p.deviceTries, it, p.tries) }
        val nextFilter = if (!p.isWorkoutActive) filter else p.activeFilter
        return PlanResult(false, true, buildActiveBleTargets(current, p.searchQueue), toShutDown, nextFilter)
    }

    private fun evictNonMatching(p: PlanInput, current: MyRemoteDevice?, filter: DeviceType): List<MyRemoteDevice> {
        val toShutDown = LinkedHashSet<MyRemoteDevice>()
        val collect: (MyRemoteDevice) -> Unit = { dev ->
            if (dev !== current && !dev.isReceivingData && !dev.hasConnectedInSession()) {
                p.deviceTries.remove(dev)
                if (p.remoteDevices[dev.deviceId] === dev) p.remoteDevices.remove(dev.deviceId)
                toShutDown.add(dev)
            }
        }
        val iter = p.searchQueue.iterator()
        while (iter.hasNext()) { val dev = iter.next(); if (dev.deviceType != filter) { iter.remove(); collect(dev) } }
        for (dev in p.remoteDevices.values.toList()) if (dev.deviceType != filter) collect(dev)
        return toShutDown.toList()
    }

    private fun seedMinimumTries(triesMap: MutableMap<MyRemoteDevice, Int>, dev: MyRemoteDevice, tries: Int) {
        if ((triesMap[dev] ?: 0) < tries) triesMap[dev] = tries
    }

    private fun buildActiveBleTargets(current: MyRemoteDevice, queue: Deque<MyRemoteDevice>) =
        buildList(queue.size + 1) {
            if (!current.isReceivingData) add(current)
            for (dev in queue) if (dev !== current) add(dev)
        }
}
