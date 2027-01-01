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

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.devices.ant_plus.AntAdapterAvailabilityTracker
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.settings.SensorSearchSettings
import java.util.Deque
import java.util.function.Supplier

/**
 * Coordinates periodic long-term re-search scheduling outside [DeviceManager] strictly for
 * previously connected lost/MIA sensors after sequential search tries (`mMyRemoteDeviceTries`)
 * are exhausted (ATT-8965, ATT-9178, REQ-CON-052.2).
 *
 * Keeps [DeviceManager] within its ratcheted monolith LoC ceiling while applying
 * [SensorReconnectBackoffPolicy.nextPeriodicResearchDelayMs] (`min(32s, cap) -> 64s -> 120s`,
 * capped at `15s/30s/1m/2m`) and resetting disconnected MIA state on workout end.
 */
class DeviceSearchPeriodicRetryCoordinator @JvmOverloads constructor(
    private val context: Context,
    initialScheduleDelayed: ((Long, Runnable) -> Unit)? = null,
    initialCancelScheduled: ((Runnable) -> Unit)? = null
) {
    private val lock = Any()
    private val lastScheduledDelayByDeviceId = HashMap<Long, Long>()
    private val pendingRunnablesByDeviceId = HashMap<Long, Runnable>()
    private var lastTrackingMode: TrackingMode = readCurrentTrackingModeSafely()

    private fun readCurrentTrackingModeSafely(): TrackingMode = try {
        TrainingApplication.getTrackingMode()
    } catch (_: Throwable) {
        TrackingMode.READY
    }

    private val defaultHandler: Handler? by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        try {
            Looper.getMainLooper()?.let { Handler(it) }
        } catch (_: Throwable) {
            null
        }
    }

    @Volatile
    private var scheduleDelayedFn: (Long, Runnable) -> Unit = initialScheduleDelayed ?: { delayMs, runnable ->
        defaultHandler?.postDelayed(runnable, delayMs)
    }

    @Volatile
    private var cancelScheduledFn: (Runnable) -> Unit = initialCancelScheduled ?: { runnable ->
        defaultHandler?.removeCallbacks(runnable)
    }

    @Volatile
    private var isShutDown = false

    @VisibleForTesting
    fun setSchedulerForTesting(
        scheduleDelayed: (Long, Runnable) -> Unit,
        cancelScheduled: (Runnable) -> Unit
    ) {
        scheduleDelayedFn = scheduleDelayed
        cancelScheduledFn = cancelScheduled
    }

    /**
     * Handles `SEARCHING_STOPPED_FOR_ONE_INTENT` queue progression for [current] while caller holds
     * `synchronized(searchQueue)`. Performs only in-lock registry/queue mutations and returns
     * [current] when the caller must invoke `detachIfRrBeatSource + shutDown()` strictly outside
     * `synchronized(searchQueue)` (`REQ-CON-072.4`).
     */
    @Suppress("LongParameterList")
    fun handleSearchStoppedForCurrentDevice(
        current: MyRemoteDevice,
        deviceId: Long,
        success: Boolean,
        remoteDevices: MutableMap<Long, MyRemoteDevice>,
        deviceTries: MutableMap<MyRemoteDevice, Int>,
        searchQueue: Deque<MyRemoteDevice>,
        currentlySearchingSupplier: Supplier<MyRemoteDevice?>,
        detachAndGiveUpDevice: Runnable,
        searchNextRunnable: Runnable
    ): MyRemoteDevice? {
        val tries = deviceTries[current]
        return when {
            success -> { onDeviceSearchSucceeded(deviceId); null }
            current.protocol == Protocol.ANT_PLUS && AntAdapterAvailabilityTracker.isAdapterAbsent() -> {
                cancelDevice(deviceId)
                removeForImmediateGiveUp(current, deviceId, remoteDevices, deviceTries)
            }
            current.shouldKeepAliveOnSearchTimeout() -> { deviceTries.remove(current); null }
            tries == null || tries <= 1 -> handleExhaustedTries(
                current, deviceId, remoteDevices, deviceTries, searchQueue,
                currentlySearchingSupplier, detachAndGiveUpDevice, searchNextRunnable
            )
            else -> { deviceTries[current] = tries - 1; searchQueue.addLast(current); null }
        }
    }

    @Suppress("LongParameterList")
    private fun handleExhaustedTries(
        current: MyRemoteDevice, deviceId: Long,
        remoteDevices: MutableMap<Long, MyRemoteDevice>, deviceTries: MutableMap<MyRemoteDevice, Int>,
        searchQueue: Deque<MyRemoteDevice>, currentlySearchingSupplier: Supplier<MyRemoteDevice?>,
        detachAndGiveUpDevice: Runnable, searchNextRunnable: Runnable
    ): MyRemoteDevice? {
        if (!current.hasConnectedInSession()) {
            cancelDevice(deviceId)
            return removeForImmediateGiveUp(current, deviceId, remoteDevices, deviceTries)
        }
        val scheduled = scheduleRetryIfEnabled(
            deviceId = deviceId,
            onDisabledGiveUp = {
                giveUpOutsideLockIfDisabled(
                    current, deviceId, remoteDevices, deviceTries,
                    searchQueue, currentlySearchingSupplier, detachAndGiveUpDevice
                )
            },
            onRetryDue = {
                enqueueDeviceForPeriodicResearch(
                    current, deviceId, remoteDevices, deviceTries, searchQueue,
                    currentlySearchingSupplier, detachAndGiveUpDevice, searchNextRunnable
                )
            }
        )
        return if (scheduled) null else removeForImmediateGiveUp(current, deviceId, remoteDevices, deviceTries)
    }

    private fun removeForImmediateGiveUp(
        current: MyRemoteDevice, deviceId: Long,
        remoteDevices: MutableMap<Long, MyRemoteDevice>, deviceTries: MutableMap<MyRemoteDevice, Int>
    ): MyRemoteDevice {
        deviceTries.remove(current)
        if (remoteDevices[deviceId] === current) remoteDevices.remove(deviceId)
        return current
    }

    /**
     * Evicts a skipped non-receiving ANT+ device from [remoteDevices] and [deviceTries] while
     * caller holds `synchronized(searchQueue)` and appends it to [acc] for outside-lock teardown
     * (`REQ-CON-079.1`, `ATT-10706`).
     */
    fun evictAbsentAntDeviceInLock(
        device: MyRemoteDevice,
        remoteDevices: MutableMap<Long, MyRemoteDevice>,
        deviceTries: MutableMap<MyRemoteDevice, Int>,
        acc: MutableList<MyRemoteDevice>?
    ): MutableList<MyRemoteDevice> {
        val list = acc ?: ArrayList()
        list.add(removeForImmediateGiveUp(device, device.deviceId, remoteDevices, deviceTries))
        return list
    }

    /** Cancels pending periodic retries, detaches RR sources, and shuts down evicted devices outside locks. */
    fun tearDownEvictedDevices(
        evicted: List<MyRemoteDevice>?,
        detachRr: java.util.function.Consumer<MyRemoteDevice>
    ) {
        if (evicted.isNullOrEmpty()) return
        for (device in evicted) {
            cancelDevice(device.deviceId)
            detachRr.accept(device)
            device.shutDown()
        }
    }

    @Suppress("LongParameterList")
    private fun giveUpOutsideLockIfDisabled(
        current: MyRemoteDevice, deviceId: Long,
        remoteDevices: MutableMap<Long, MyRemoteDevice>, deviceTries: MutableMap<MyRemoteDevice, Int>,
        searchQueue: Deque<MyRemoteDevice>, currentlySearchingSupplier: Supplier<MyRemoteDevice?>,
        detachAndGiveUpDevice: Runnable
    ) {
        val shouldGiveUp = synchronized(searchQueue) {
            val dev = if (isShutDown) null else remoteDevices[deviceId]
            val eligible = dev === current && !dev.isReceivingData &&
                currentlySearchingSupplier.get() !== dev && !searchQueue.contains(dev)
            if (eligible) { deviceTries.remove(dev); remoteDevices.remove(deviceId) }
            eligible
        }
        if (shouldGiveUp) detachAndGiveUpDevice.run()
    }

    /**
     * Tracks [TrackingMode] transitions: cancels pending periodic retries and resets disconnected MIA
     * remote devices strictly outside [lock] on workout end (`TRACKING|PAUSED -> READY|IDLE`,
     * `REQ-CON-052.2.3`), and returns `true` once on non-`TRACKING -> TRACKING` auto-pause finish
     * (`wasAutoPaused == true`) so [DeviceManager] triggers targeted MIA recovery (`REQ-CON-052.2.4`).
     */
    @JvmOverloads
    fun onTrackingModeChanged(
        newMode: TrackingMode,
        remoteDevices: Map<Long, MyRemoteDevice>,
        wasAutoPaused: Boolean = false
    ): Boolean {
        val isWorkoutEnded: Boolean
        val isAutoPauseResume: Boolean
        synchronized(lock) {
            if (isShutDown) return false
            val prevMode = lastTrackingMode
            val wasWorkoutActive =
                prevMode == TrackingMode.TRACKING || prevMode == TrackingMode.PAUSED
            lastTrackingMode = newMode
            isWorkoutEnded = wasWorkoutActive && (newMode == TrackingMode.READY || newMode == TrackingMode.IDLE)
            isAutoPauseResume = prevMode != TrackingMode.TRACKING &&
                newMode == TrackingMode.TRACKING &&
                wasAutoPaused
        }
        if (isWorkoutEnded) {
            cancelAllPending()
            val snapshot = remoteDevices.values.toList()
            for (device in snapshot) {
                if (!device.isReceivingData) {
                    device.resetSessionConnectionState()
                }
            }
        }
        return isAutoPauseResume
    }

    /** Cancels pending periodic retries for a full (`null`) or scoped paired search outside locks. */
    fun cancelPendingForSearch(
        filterDeviceType: DeviceType?,
        remoteDevices: Collection<MyRemoteDevice>
    ) {
        if (filterDeviceType == null) {
            cancelAllPending()
        } else {
            for (dev in remoteDevices) {
                if (dev.deviceType == filterDeviceType) cancelDevice(dev.deviceId)
            }
        }
    }

    /** Cancels pending periodic retry timers and clears backoff delays for all [deviceIds] outside locks. */
    fun cancelDevices(deviceIds: Collection<Long>) {
        for (deviceId in deviceIds) cancelDevice(deviceId)
    }

    /** Applies post-plan periodic-retry cancellations and evicted device teardowns strictly outside locks. */
    fun applyPostPlanCleanup(
        deviceIdsToCancel: Collection<Long>,
        evicted: List<MyRemoteDevice>?,
        detachRr: java.util.function.Consumer<MyRemoteDevice>
    ) {
        cancelDevices(deviceIdsToCancel)
        tearDownEvictedDevices(evicted, detachRr)
    }

    private fun enqueueDeviceForPeriodicResearch(
        current: MyRemoteDevice,
        deviceId: Long,
        remoteDevices: MutableMap<Long, MyRemoteDevice>,
        deviceTries: MutableMap<MyRemoteDevice, Int>,
        searchQueue: Deque<MyRemoteDevice>,
        currentlySearchingSupplier: Supplier<MyRemoteDevice?>,
        detachAndGiveUpDevice: Runnable,
        searchNextRunnable: Runnable
    ) {
        var shouldGiveUp = false
        val shouldSearchNext = synchronized(searchQueue) {
            if (isShutDown) return
            val device = remoteDevices[deviceId] ?: return
            if (device !== current || device.isReceivingData || searchQueue.contains(device) || currentlySearchingSupplier.get() === device) {
                return
            }
            if (!device.hasConnectedInSession() ||
                (device.protocol == Protocol.ANT_PLUS && AntAdapterAvailabilityTracker.isAdapterAbsent())
            ) {
                synchronized(lock) {
                    lastScheduledDelayByDeviceId.remove(deviceId)
                }
                deviceTries.remove(device)
                remoteDevices.remove(deviceId)
                shouldGiveUp = true
                return@synchronized false
            }
            deviceTries[device] = 1
            searchQueue.addLast(device)
            currentlySearchingSupplier.get() == null
        }
        if (shouldGiveUp) {
            detachAndGiveUpDevice.run()
        } else if (shouldSearchNext) {
            searchNextRunnable.run()
        }
    }

    @JvmOverloads
    fun scheduleRetryIfEnabled(
        deviceId: Long,
        onDisabledGiveUp: (() -> Unit)? = null,
        onRetryDue: () -> Unit
    ): Boolean {
        if (isShutDown || !SensorSearchSettings.isPeriodicResearchEnabled(context)) {
            cancelDevice(deviceId)
            return false
        }
        val finalPeriodMs = SensorSearchSettings.getPeriodicResearchFinalPeriodMs(context)
        lateinit var runnable: Runnable
        runnable = Runnable {
            val shouldExecute = synchronized(lock) {
                if (pendingRunnablesByDeviceId[deviceId] !== runnable) {
                    return@synchronized false
                }
                pendingRunnablesByDeviceId.remove(deviceId)
                !isShutDown
            }
            if (!shouldExecute) return@Runnable
            if (!SensorSearchSettings.isPeriodicResearchEnabled(context)) {
                synchronized(lock) {
                    lastScheduledDelayByDeviceId.remove(deviceId)
                }
                onDisabledGiveUp?.invoke()
                return@Runnable
            }
            onRetryDue()
        }
        synchronized(lock) {
            if (isShutDown) return false
            pendingRunnablesByDeviceId.remove(deviceId)?.let { cancelScheduledFn(it) }
            val previous = lastScheduledDelayByDeviceId[deviceId]
            val delayMs = SensorReconnectBackoffPolicy.nextPeriodicResearchDelayMs(previous, finalPeriodMs)
            lastScheduledDelayByDeviceId[deviceId] = delayMs
            pendingRunnablesByDeviceId[deviceId] = runnable
            scheduleDelayedFn(delayMs, runnable)
        }
        return true
    }

    fun onDeviceSearchSucceeded(deviceId: Long) {
        cancelDevice(deviceId)
    }

    fun cancelDevice(deviceId: Long) {
        val toCancel = synchronized(lock) {
            lastScheduledDelayByDeviceId.remove(deviceId)
            pendingRunnablesByDeviceId.remove(deviceId)
        }
        if (toCancel != null) {
            cancelScheduledFn(toCancel)
        }
    }

    fun cancelAllPending() {
        val toCancel = synchronized(lock) {
            val runnables = pendingRunnablesByDeviceId.values.toList()
            pendingRunnablesByDeviceId.clear()
            lastScheduledDelayByDeviceId.clear()
            runnables
        }
        for (runnable in toCancel) {
            cancelScheduledFn(runnable)
        }
    }

    fun shutDown() {
        isShutDown = true
        cancelAllPending()
    }

    @VisibleForTesting
    fun getLastDelayMsForTesting(deviceId: Long): Long? = synchronized(lock) {
        lastScheduledDelayByDeviceId[deviceId]
    }

    @VisibleForTesting
    fun hasPendingRetryForTesting(deviceId: Long): Boolean = synchronized(lock) {
        pendingRunnablesByDeviceId.containsKey(deviceId)
    }
}
