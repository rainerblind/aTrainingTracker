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

package com.atrainingtracker.trainingtracker.activities

import android.content.Context
import android.util.Log
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.ui.devices.devicedata.CriticalBatteryDevice
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.trainingtracker.notifications.SensorBatteryNotificationManager
import com.atrainingtracker.trainingtracker.ui.WorkoutNavigationEvents
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Cohesive delegate encapsulating cold-launch, post-workout, and live in-ride sensor battery
 * monitoring and alert deduplication extracted from [MainActivityWithNavigation]
 * (ATT-10221 / REQ-ARC-012.3).
 */
internal class SensorBatteryMonitorDelegate(
    private val context: Context,
    private val scope: CoroutineScope,
    private val dispatcherProvider: () -> CoroutineDispatcher,
    private val shouldSkipColdLaunch: () -> Boolean
) {

    companion object {
        private const val TAG = "SensorBatteryMonitor"
        const val LOW_BATTERY_WARNING_LEVEL = 20
        const val CRITICAL_BATTERY_LEVEL = 10

        internal val inRideAlertedSensorIds: MutableSet<Long> = Collections.synchronizedSet(mutableSetOf())
        internal val inRideCriticalAlertedSensorIds: MutableSet<Long> = Collections.synchronizedSet(mutableSetOf())
        internal val hasPerformedColdLaunchBatteryCheck = AtomicBoolean(false)
        internal val batteryAlertLock = Any()
    }

    internal var inRideMonitoringJob: Job? = null

    fun checkSensorBatteryAfterWorkout(workoutId: Long) {
        scope.launch(dispatcherProvider()) {
            runCatching {
                val appContext = context.applicationContext
                val devRepo = DeviceDataRepository.getInstance(appContext)
                val activeDeviceIds = if (workoutId > 0) {
                    devRepo.getActiveDeviceIdsForWorkout(workoutId)
                } else {
                    emptyList()
                }
                val allCritical = devRepo.getCriticalBatteryDevices(LOW_BATTERY_WARNING_LEVEL)
                val criticalDevices = when {
                    activeDeviceIds.isNotEmpty() -> allCritical.filter { activeDeviceIds.contains(it.deviceId) }
                    workoutId <= 0 -> allCritical
                    else -> emptyList()
                }
                if (criticalDevices.isNotEmpty()) {
                    SensorBatteryNotificationManager(appContext).showLowBatteryNotification(criticalDevices)
                    emitLowBatterySnackbar(criticalDevices)
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err
                Log.e(TAG, "Error checking sensor battery after workout: ${err.message}", err)
            }
        }
    }

    fun checkSensorBatteryOnLaunch() {
        if (shouldSkipColdLaunch() || hasPerformedColdLaunchBatteryCheck.get()) {
            return
        }
        scope.launch(dispatcherProvider()) {
            evaluateColdLaunchBatteryCheck()
        }
    }

    fun evaluateColdLaunchBatteryCheck() {
        runCatching {
            val appContext = context.applicationContext
            val canProceed = !shouldSkipColdLaunch() &&
                !WorkoutRepository.getInstance(appContext).hasUnfinishedWorkout() &&
                hasPerformedColdLaunchBatteryCheck.compareAndSet(false, true)
            if (canProceed) {
                val devRepo = DeviceDataRepository.getInstance(appContext)
                val criticalDevices = devRepo.getCriticalBatteryDevices(LOW_BATTERY_WARNING_LEVEL)
                    .filter { devRepo.isPaired(it.deviceId) }
                emitLowBatterySnackbar(recordAlertedDevices(criticalDevices))
            }
        }.onFailure { err ->
            if (err is CancellationException) throw err
            Log.e(TAG, "Error checking sensor battery on launch: ${err.message}", err)
        }
    }

    fun startInRideBatteryMonitoring() {
        if (inRideMonitoringJob?.isActive == true) return
        inRideMonitoringJob = scope.launch(dispatcherProvider()) {
            DeviceDataRepository.deviceBatteryUpdates.collect { (deviceId, percentage) ->
                processLiveBatteryUpdate(deviceId, percentage)
            }
        }
    }

    fun stopInRideBatteryMonitoring() {
        inRideMonitoringJob?.cancel()
        inRideMonitoringJob = null
    }

    fun clearBatteryAlertDeduplication() {
        synchronized(batteryAlertLock) {
            inRideAlertedSensorIds.clear()
            inRideCriticalAlertedSensorIds.clear()
        }
    }

    fun processLiveBatteryUpdate(deviceId: Long, percentage: Int) {
        if (percentage !in 0..LOW_BATTERY_WARNING_LEVEL) return
        runCatching {
            val devRepo = DeviceDataRepository.getInstance(context.applicationContext)
            if (devRepo.isPaired(deviceId) && markSensorAlerted(deviceId, percentage)) {
                val deviceName = devRepo.getDeviceName(deviceId) ?: context.getString(R.string.sensor)
                emitLowBatterySnackbar(listOf(CriticalBatteryDevice(deviceName, percentage, deviceId)))
            }
        }.onFailure { err ->
            if (err is CancellationException) throw err
            Log.e(TAG, "Error processing live battery update: ${err.message}", err)
        }
    }

    internal fun recordAlertedDevices(devices: List<CriticalBatteryDevice>): List<CriticalBatteryDevice> =
        if (devices.isEmpty()) {
            emptyList()
        } else {
            synchronized(batteryAlertLock) {
                devices.filter { dev -> markSensorAlertedLocked(dev.deviceId, dev.batteryPercentage) }
            }
        }

    private fun markSensorAlerted(deviceId: Long, percentage: Int): Boolean =
        synchronized(batteryAlertLock) { markSensorAlertedLocked(deviceId, percentage) }

    private fun markSensorAlertedLocked(deviceId: Long, percentage: Int): Boolean =
        if (percentage <= CRITICAL_BATTERY_LEVEL) {
            val addedCritical = inRideCriticalAlertedSensorIds.add(deviceId)
            inRideAlertedSensorIds.add(deviceId)
            addedCritical
        } else {
            inRideAlertedSensorIds.add(deviceId)
        }

    private fun emitLowBatterySnackbar(criticalDevices: List<CriticalBatteryDevice>) {
        if (criticalDevices.isEmpty()) return
        val message = if (criticalDevices.size == 1) {
            val dev = criticalDevices[0]
            context.getString(R.string.sensor_battery_snackbar_single, dev.name, dev.batteryPercentage)
        } else {
            val names = criticalDevices.joinToString(", ") { "${it.name} (${it.batteryPercentage}%)" }
            context.getString(R.string.sensor_battery_snackbar_many, criticalDevices.size, names)
        }
        val minBattery = criticalDevices.minOf { it.batteryPercentage }
        val severity = if (criticalDevices.any { it.batteryPercentage <= CRITICAL_BATTERY_LEVEL }) {
            WorkoutNavigationEvents.BatteryAlertSeverity.CRITICAL
        } else {
            WorkoutNavigationEvents.BatteryAlertSeverity.WARNING
        }
        WorkoutNavigationEvents.triggerLowBatteryAlert(
            WorkoutNavigationEvents.LowBatteryAlert(
                message = message,
                deviceNames = criticalDevices.map { it.name },
                severity = severity,
                lowestBatteryPercentage = minBattery
            )
        )
    }
}
