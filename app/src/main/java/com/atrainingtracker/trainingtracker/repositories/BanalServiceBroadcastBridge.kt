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

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.devices.AttFusedDevice
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.util.LifecycleUtils
import kotlin.math.abs

/**
 * Focused collaborator managing inbound [BroadcastReceiver] registrations/teardown and outbound
 * package-scoped broadcast intents for [BANALServiceRepository] (`REQ-ARC-011.3`).
 */
@Suppress("LongParameterList")
internal class BanalServiceBroadcastBridge(
    private val appContext: Context,
    private val registeredReceivers: MutableList<BroadcastReceiver>,
    private val onLapEvent: (LapEvent) -> Unit,
    private val onAltitudeCorrection: (Double, Long, Long) -> Unit,
    private val onUserSportTypeChanged: () -> Unit,
    private val onCalibrationFactorChanged: (Intent?) -> Unit
) {
    private val lapSummaryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            intent?.let {
                if (it.getBooleanExtra(BANALService.IS_PAUSE, false)) {
                    if (DEBUG) Log.i(TAG, "Suppressing lap summary dialog due to pause")
                    return
                }
                onLapEvent(
                    LapEvent(
                        lapNumber = it.getIntExtra(BANALService.PREV_LAP_NR, 0),
                        lapTime = it.getStringExtra(BANALService.PREV_LAP_TIME_STRING),
                        lapDistance = it.getStringExtra(BANALService.PREV_LAP_DISTANCE_STRING),
                        lapSpeed = it.getStringExtra(BANALService.PREV_LAP_SPEED_STRING)
                    )
                )
            }
        }
    }

    private val altitudeCorrectionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            intent?.let {
                val delta = it.getDoubleExtra(AttFusedDevice.ALTITUDE_CORRECTION_VALUE, 0.0)
                if (abs(delta) in ALTITUDE_CORRECTION_MIN_DELTA_M..ALTITUDE_CORRECTION_MAX_DELTA_M) {
                    val t0 = it.getLongExtra(AttFusedDevice.PREV_CALIBRATION_TIME_MS_EXTRA, -1L)
                    val t1 = it.getLongExtra(AttFusedDevice.CALIBRATION_TIME_MS_EXTRA, System.currentTimeMillis())
                    onAltitudeCorrection(delta, t0, t1)
                }
            }
        }
    }

    private val sportTypeChangedByUserReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            onUserSportTypeChanged()
        }
    }

    private val calibrationFactorChangedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            onCalibrationFactorChanged(intent)
        }
    }

    fun registerAll(trackingModeReceiver: BroadcastReceiver, resetAccumulatorsReceiver: BroadcastReceiver) {
        registerInternal(trackingModeReceiver, IntentFilter(TrainingApplication.TRACKING_STATE_CHANGED))
        registerInternal(lapSummaryReceiver, IntentFilter(BANALService.LAP_SUMMARY))
        registerInternal(altitudeCorrectionReceiver, IntentFilter(AttFusedDevice.ALTITUDE_CORRECTION_INTENT))
        registerInternal(resetAccumulatorsReceiver, IntentFilter(BANALService.RESET_ACCUMULATORS_INTENT))
        registerInternal(calibrationFactorChangedReceiver, IntentFilter(BANALService.CALIBRATION_FACTOR_CHANGED))
        registerInternal(
            sportTypeChangedByUserReceiver,
            IntentFilter(BANALService.SPORT_TYPE_CHANGED_BY_USER_INTENT)
        )
    }

    private fun registerInternal(receiver: BroadcastReceiver, filter: IntentFilter) {
        if (Build.VERSION.SDK_INT == 0) return
        ContextCompat.registerReceiver(appContext, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        synchronized(registeredReceivers) { registeredReceivers.add(receiver) }
    }

    fun unregisterAll() {
        val toUnregister = synchronized(registeredReceivers) {
            registeredReceivers.toList().also { registeredReceivers.clear() }
        }
        for (receiver in toUnregister) {
            LifecycleUtils.safeUnregisterReceiver(appContext, receiver, TAG)
        }
    }

    fun sendPairedDeviceSearchBroadcast(deviceTypeFilter: DeviceType?, manual: Boolean) {
        val intent = Intent(TrainingApplication.REQUEST_START_SEARCH_FOR_PAIRED_DEVICES).apply {
            deviceTypeFilter?.let { putExtra(BANALService.EXTRA_SEARCH_DEVICE_TYPE, it.name) }
            if (manual) putExtra(BANALService.EXTRA_MANUAL_SEARCH, true)
            `package` = appContext.packageName
        }
        appContext.sendBroadcast(intent)
    }

    fun sendStartSearchingForNewDevices(protocol: Protocol, deviceType: DeviceType) {
        val intent = Intent(BANALService.START_SEARCHING_FOR_NEW_DEVICES_INTENT).apply {
            putExtra(BANALService.PROTOCOL, protocol.name)
            putExtra(BANALService.DEVICE_TYPE, deviceType.name)
            `package` = appContext.packageName
        }
        appContext.sendBroadcast(intent)
    }

    fun sendStopSearchingForNewDevices() {
        val intent = Intent(BANALService.STOP_SEARCHING_FOR_NEW_DEVICES_INTENT).apply {
            `package` = appContext.packageName
        }
        appContext.sendBroadcast(intent)
    }

    companion object {
        private const val TAG = "BanalBroadcastBridge"
        private const val ALTITUDE_CORRECTION_MIN_DELTA_M = 0.1
        private const val ALTITUDE_CORRECTION_MAX_DELTA_M = 500.0
        private val DEBUG = BANALService.getDebug(true)
    }
}
