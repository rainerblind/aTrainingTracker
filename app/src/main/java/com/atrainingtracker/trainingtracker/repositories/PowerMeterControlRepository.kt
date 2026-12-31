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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.trainingtracker.repositories

import android.content.Context
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.devices.power.PowerMeterCalibrationCallback
import com.atrainingtracker.banalservice.devices.power.PowerMeterCalibrationError
import com.atrainingtracker.banalservice.devices.power.PowerMeterControlBridge
import com.atrainingtracker.banalservice.devices.power.PowerMeterControlSnapshot
import com.atrainingtracker.banalservice.devices.power.PowerMeterCrankLengthCallback
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Result of an interactive power-meter zero-offset calibration request.
 */
sealed interface PowerMeterCalibrationOutcome {
    data class Success(val offsetValue: Int?) : PowerMeterCalibrationOutcome
    data class Failure(val error: PowerMeterCalibrationError) : PowerMeterCalibrationOutcome
}

/**
 * Result of an interactive power-meter crank-length write or read request.
 */
sealed interface PowerMeterCrankLengthOutcome {
    data class Success(val crankLengthMm: Double) : PowerMeterCrankLengthOutcome
    data class Failure(val error: PowerMeterCalibrationError) : PowerMeterCrankLengthOutcome
}

/**
 * UI-facing repository bridging Compose ViewModels to `BANALService.getPowerMeterControlBridge()`
 * and `DeviceDataRepository.updateCrankLengthMm()` (`REQ-CON-083.3`, `REQ-UI-2813.1`, `.2`).
 *
 * Placed in `com.atrainingtracker.trainingtracker.repositories` (zero `*DatabaseManager` exposure
 * in `ui.*`, keeping `BANALServiceRepository.kt` strictly untouched at `1,499/1,500` LoC and
 * avoiding duplicate `bindService` connections).
 */
class PowerMeterControlRepository @JvmOverloads constructor(
    private val crankLengthPersistencePort: CrankLengthPersistencePort,
    private val bridgeProvider: () -> PowerMeterControlBridge = { BANALService.getPowerMeterControlBridge() }
) {
    companion object {
        @Volatile
        private var INSTANCE: PowerMeterControlRepository? = null

        @JvmStatic
        fun getInstance(context: Context): PowerMeterControlRepository =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: run {
                    val appCtx = context.applicationContext ?: context
                    val dynamicPort = object : CrankLengthPersistencePort {
                        override suspend fun updateCrankLengthMm(
                            deviceId: Long,
                            crankLengthMm: Double?
                        ): Boolean = CrankLengthPersistencePort.resolve(appCtx)
                            .updateCrankLengthMm(deviceId, crankLengthMm)
                    }
                    PowerMeterControlRepository(dynamicPort).also { INSTANCE = it }
                }
            }

        @androidx.annotation.VisibleForTesting
        fun resetForTesting(newInstance: PowerMeterControlRepository? = null) {
            INSTANCE = newInstance
        }
    }

    /**
     * Observes live connection, calibration, Auto-Zero, and crank-length capability snapshots for [deviceId].
     */
    fun observeDevice(deviceId: Long): Flow<PowerMeterControlSnapshot> {
        val bridge = bridgeProvider()
        // Trigger initial lookup so an already-connected driver attaches its snapshot listener immediately.
        bridge.getSnapshot(deviceId)
        return bridge.snapshots
            .map { map -> map[deviceId] ?: PowerMeterControlSnapshot(deviceId = deviceId) }
            .distinctUntilChanged()
    }

    /** Returns the instantaneous snapshot for [deviceId]. */
    fun getSnapshot(deviceId: Long): PowerMeterControlSnapshot =
        bridgeProvider().getSnapshot(deviceId)

    /**
     * Requests manual zero-offset calibration on [deviceId], cancelling callback delivery cleanly if
     * the calling coroutine scope is cancelled (e.g., dialog dismissal or ViewModel clear).
     */
    suspend fun requestManualZeroOffset(deviceId: Long): PowerMeterCalibrationOutcome =
        suspendCancellableCoroutine { cont ->
            val handle = bridgeProvider().requestManualZeroOffset(
                deviceId,
                object : PowerMeterCalibrationCallback {
                    override fun onCalibrationSuccess(offsetValue: Int?) {
                        if (cont.isActive) cont.resume(PowerMeterCalibrationOutcome.Success(offsetValue))
                    }

                    override fun onCalibrationFailure(error: PowerMeterCalibrationError) {
                        if (cont.isActive) cont.resume(PowerMeterCalibrationOutcome.Failure(error))
                    }
                }
            )
            cont.invokeOnCancellation { handle.cancel() }
        }

    /**
     * Sends [crankLengthMm] to the connected power meter and persists it in `Devices.db` v20 +
     * `DeviceDataRepository._allDevices` strictly upon hardware `SUCCESS` (`REQ-CON-083.3`, `REQ-UI-2813.1`).
     */
    suspend fun applyCrankLength(deviceId: Long, crankLengthMm: Double): PowerMeterCrankLengthOutcome {
        val outcome = suspendCancellableCoroutine { cont ->
            val handle = bridgeProvider().setCrankLength(
                deviceId,
                crankLengthMm,
                object : PowerMeterCrankLengthCallback {
                    override fun onCrankLengthSuccess(crankLengthMm: Double) {
                        if (cont.isActive) cont.resume(PowerMeterCrankLengthOutcome.Success(crankLengthMm))
                    }

                    override fun onCrankLengthFailure(error: PowerMeterCalibrationError) {
                        if (cont.isActive) cont.resume(PowerMeterCrankLengthOutcome.Failure(error))
                    }
                }
            )
            cont.invokeOnCancellation { handle.cancel() }
        }
        if (outcome is PowerMeterCrankLengthOutcome.Success) {
            crankLengthPersistencePort.updateCrankLengthMm(deviceId, outcome.crankLengthMm)
        }
        return outcome
    }
}
