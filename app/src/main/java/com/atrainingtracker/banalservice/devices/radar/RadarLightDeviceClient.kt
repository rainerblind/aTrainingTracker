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

/**
 * Common client interface for radar tail light hardware peripherals (REQ-CON-033.4, ATT-5103).
 *
 * Implemented by [com.atrainingtracker.banalservice.devices.bluetooth_le.BTLERadarDevice]
 * and [com.atrainingtracker.banalservice.devices.ant_plus.ANTBikeLightDevice].
 */
interface RadarLightDeviceClient {
    /**
     * Dispatches a light mode change to the peripheral.
     *
     * @param mode Desired tail light operating mode.
     * @return `true` if the command was successfully queued/transmitted.
     */
    fun setLightMode(mode: RadarLightMode): Boolean

    /**
     * Releases light network association when a workout ends (e.g. ANT+ Page 0x20 Disconnect Command).
     */
    fun disconnectLight() {}

    /**
     * Returns `true` when this peripheral exposes independent hardware vehicle-approach threat
     * flash control (e.g. non-StVZO Garmin RearVue 820 BLE `6a4e2f11` command `0x04`, `REQ-CON-077.1`).
     */
    fun supportsHardwareThreatFlash(): Boolean = false

    /**
     * Enables or disables autonomous hardware threat flashing on supported peripherals via safe
     * read-modify-write (`REQ-CON-077.1`, `ATT-10606`).
     *
     * @return `true` if accepted/queued or already satisfied; `false` if unsupported.
     */
    fun setHardwareThreatFlashEnabled(enabled: Boolean): Boolean = false
}
