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

package com.atrainingtracker.banalservice.devices.radar

import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import java.util.concurrent.atomic.AtomicLong

/** Per-category RearVue 820 hardware threat-flash policy (`REQ-CON-077.2`, `ATT-10606`). */
data class RadarHardwareThreatFlashPolicy(
    val inOff: Boolean = TuningPreferencesDefaults.RADAR_HARDWARE_THREAT_FLASH_IN_OFF,
    val inAuto: Boolean = TuningPreferencesDefaults.RADAR_HARDWARE_THREAT_FLASH_IN_AUTO,
    val inFixed: Boolean = TuningPreferencesDefaults.RADAR_HARDWARE_THREAT_FLASH_IN_FIXED
)

/** Updates the active per-category RearVue 820 hardware threat-flash policy and re-syncs GATT (`REQ-CON-077.2`). */
fun RadarLightController.setHardwareThreatFlashPolicy(inOff: Boolean, inAuto: Boolean, inFixed: Boolean) {
    hardwareThreatFlashPolicy = RadarHardwareThreatFlashPolicy(inOff, inAuto, inFixed)
}

/**
 * Coordinates pending atomic mode + hardware threat-flash DataStore save latches so concurrent
 * `editAndSync` callbacks never replay pre-edit booleans (`REQ-CON-077.2`, `ATT-10606`).
 */
internal object RadarLightAtomicSaveLatch {
    private val policyGeneration = AtomicLong(0L)

    @Volatile
    private var pendingPolicy: RadarHardwareThreatFlashPolicy? = null

    @Volatile
    private var pendingPolicyGeneration: Long = 0L

    fun shouldIgnoreStalePolicy(observed: RadarHardwareThreatFlashPolicy): Boolean {
        val pending = pendingPolicy
        return pending != null && observed != pending
    }

    fun begin(isAuto: Boolean?, policy: RadarHardwareThreatFlashPolicy?): Pair<Long, Long> =
        synchronized(RadarLightController.lock) {
            val selGen = if (isAuto != null) {
                RadarLightController.selectionGeneration.incrementAndGet().also {
                    RadarLightController.pendingPersistedAutoMode = isAuto
                    RadarLightController.pendingPersistedGeneration = it
                }
            } else {
                0L
            }
            val polGen = if (policy != null) {
                policyGeneration.incrementAndGet().also {
                    pendingPolicy = policy
                    pendingPolicyGeneration = it
                }
            } else {
                0L
            }
            selGen to polGen
        }

    fun finish(selectionGen: Long, policyGen: Long) {
        synchronized(RadarLightController.lock) {
            if (selectionGen != 0L && RadarLightController.pendingPersistedGeneration == selectionGen) {
                RadarLightController.pendingPersistedAutoMode = null
            }
            if (policyGen != 0L && pendingPolicyGeneration == policyGen) {
                pendingPolicy = null
            }
        }
    }

    fun resetLocked() {
        pendingPolicy = null
        pendingPolicyGeneration = 0L
        policyGeneration.set(0L)
    }
}
