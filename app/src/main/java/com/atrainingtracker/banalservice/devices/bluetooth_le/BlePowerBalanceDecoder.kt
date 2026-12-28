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

package com.atrainingtracker.banalservice.devices.bluetooth_le

/**
 * Per-device BLE Cycling Power Measurement (`0x2A63`) pedal power balance scaling mode
 * persisted in unused bits `16..17` of `bikePowerSensorFlags` (`REQ-CON-084.2`).
 */
enum class BlePowerBalanceScaleMode(val storageCode: Int) {
    AUTO(0),
    HALF_PERCENT(1),
    ONE_PERCENT(2);

    companion object {
        @JvmStatic
        fun fromStorageCode(code: Int): BlePowerBalanceScaleMode = when (code) {
            HALF_PERCENT.storageCode -> HALF_PERCENT
            ONE_PERCENT.storageCode -> ONE_PERCENT
            else -> AUTO
        }
    }
}

/**
 * Effective resolution applied when decoding a single BLE `0x2A63` pedal power balance byte.
 */
enum class BlePowerBalanceResolution {
    HALF_PERCENT,
    ONE_PERCENT
}

/**
 * Pure-JVM decoding outcome for a BLE `0x2A63` pedal power balance sample (`REQ-CON-084.1`, `.4`).
 */
data class BlePowerBalanceDecodeResult(
    val rightPedalPercentage: Double,
    val effectiveResolution: BlePowerBalanceResolution,
    val isLeftReference: Boolean,
    val shouldLogDiagnostic: Boolean,
    val diagnosticReason: String?
)

/**
 * Thread-safe (leaf-`@Synchronized`, zero I/O, zero Android coupling) decoder for BLE Cycling Power
 * Measurement (`0x2A63`) pedal power balance bytes (`REQ-CON-084.1`, `REQ-CON-084.4`, `REQ-CON-022.1`,
 * `REQ-UI-377.1`).
 *
 * Handles:
 * - Bluetooth SIG CPS 1.1 `0.5%` resolution (`raw / 2.0`, valid raw range `0..200`).
 * - Known legacy `1%`-resolution firmware quirks (Team Zwatt `ZW73-*` / `Zpider` / `Sensitivus`) in
 *   `AUTO` mode, with per-session self-healing to `0.5%` whenever `powerWatts > 0 && rawBalance > 100`.
 * - Neutral coasting sentinel `powerWatts == 0 && rawBalance == 100 -> 50.0%` under `1%` resolution
 *   (preventing `ZW73-59847` coasting rows from emitting `0%` / `100%`).
 * - Automatic `Bit 1` (`PEDAL_POWER_BALANCE_REFERENCE_MASK`) Left-to-Right pedal inversion.
 * - Bounded diagnostic logging budget per connection session.
 */
class BlePowerBalanceDecoder {

    private var observedHalfPercentEvidence: Boolean = false
    private var activeDiagnosticBudget: Int = MAX_ACTIVE_DIAGNOSTIC_LOGS
    private var coastingDiagnosticBudget: Int = MAX_COASTING_DIAGNOSTIC_LOGS
    private var lastLoggedMode: BlePowerBalanceScaleMode? = null

    /**
     * Resets per-connection session state (self-heal latch and bounded diagnostic counters).
     * Safe to invoke from any thread (`unregisterSensors`, `onGattTeardownCleanup`,
     * `pauseGattOperations`, `shutDown`, or live mode-change broadcast).
     */
    @Synchronized
    fun resetSession() {
        observedHalfPercentEvidence = false
        activeDiagnosticBudget = MAX_ACTIVE_DIAGNOSTIC_LOGS
        coastingDiagnosticBudget = MAX_COASTING_DIAGNOSTIC_LOGS
        lastLoggedMode = null
    }

    /**
     * Returns whether this connection session has observed `powerWatts > 0 && rawBalance > 100`,
     * proving `0.5%` Bluetooth SIG CPS firmware under [BlePowerBalanceScaleMode.AUTO].
     */
    @Synchronized
    fun hasObservedHalfPercentEvidence(): Boolean = observedHalfPercentEvidence

    /**
     * Decodes a raw `0x2A63` pedal power balance byte into Right-pedal percentage `P_R in [0.0, 100.0]`.
     * Returns `null` when [rawBalance] is outside Bluetooth SIG valid bounds (`0..200`).
     */
    @Synchronized
    fun decode(
        flags: Int,
        powerWatts: Int,
        rawBalance: Int,
        configuredMode: BlePowerBalanceScaleMode,
        deviceName: String?,
        manufacturerName: String?
    ): BlePowerBalanceDecodeResult? {
        if (rawBalance < 0 || rawBalance > MAX_VALID_RAW_BALANCE) {
            return null
        }

        val isAutoHalfPercentProof = configuredMode == BlePowerBalanceScaleMode.AUTO &&
            powerWatts > 0 &&
            rawBalance > MAX_ONE_PERCENT_RAW_BALANCE
        val latchedNow = if (isAutoHalfPercentProof && !observedHalfPercentEvidence) {
            observedHalfPercentEvidence = true
            true
        } else {
            false
        }

        val effectiveResolution = when (configuredMode) {
            BlePowerBalanceScaleMode.HALF_PERCENT -> BlePowerBalanceResolution.HALF_PERCENT
            BlePowerBalanceScaleMode.ONE_PERCENT -> BlePowerBalanceResolution.ONE_PERCENT
            BlePowerBalanceScaleMode.AUTO -> {
                if (isKnownOnePercentDevice(deviceName, manufacturerName) && !observedHalfPercentEvidence) {
                    BlePowerBalanceResolution.ONE_PERCENT
                } else {
                    BlePowerBalanceResolution.HALF_PERCENT
                }
            }
        }

        val scaledPct = when (effectiveResolution) {
            BlePowerBalanceResolution.HALF_PERCENT -> rawBalance / 2.0
            BlePowerBalanceResolution.ONE_PERCENT -> when {
                powerWatts == 0 && rawBalance == COASTING_NEUTRAL_RAW_BALANCE -> NEUTRAL_BALANCE_PERCENT
                rawBalance > MAX_ONE_PERCENT_RAW_BALANCE -> rawBalance / 2.0
                else -> rawBalance.toDouble()
            }
        }

        val isLeftReference = (flags and PEDAL_POWER_BALANCE_REFERENCE_MASK) != 0
        val rightPct = (if (isLeftReference) FULL_BALANCE_PERCENT - scaledPct else scaledPct)
            .coerceIn(0.0, FULL_BALANCE_PERCENT)

        val diagnosticReason = selectDiagnosticReason(
            latchedNow = latchedNow,
            configuredMode = configuredMode,
            powerWatts = powerWatts
        )
        lastLoggedMode = configuredMode

        return BlePowerBalanceDecodeResult(
            rightPedalPercentage = rightPct,
            effectiveResolution = effectiveResolution,
            isLeftReference = isLeftReference,
            shouldLogDiagnostic = diagnosticReason != null,
            diagnosticReason = diagnosticReason
        )
    }

    private fun selectDiagnosticReason(
        latchedNow: Boolean,
        configuredMode: BlePowerBalanceScaleMode,
        powerWatts: Int
    ): String? = when {
        latchedNow -> REASON_AUTO_LATCH_HALF_PERCENT
        lastLoggedMode != null && lastLoggedMode != configuredMode -> REASON_MODE_CHANGED
        powerWatts > 0 && activeDiagnosticBudget > 0 -> {
            activeDiagnosticBudget--
            REASON_INITIAL_ACTIVE
        }
        powerWatts == 0 && coastingDiagnosticBudget > 0 -> {
            coastingDiagnosticBudget--
            REASON_INITIAL_COASTING
        }
        else -> null
    }

    companion object {
        const val PEDAL_POWER_BALANCE_REFERENCE_MASK: Int = 1 shl 1
        const val MAX_VALID_RAW_BALANCE: Int = 200
        const val MAX_ONE_PERCENT_RAW_BALANCE: Int = 100
        const val COASTING_NEUTRAL_RAW_BALANCE: Int = 100
        const val NEUTRAL_BALANCE_PERCENT: Double = 50.0
        const val FULL_BALANCE_PERCENT: Double = 100.0
        const val MAX_ACTIVE_DIAGNOSTIC_LOGS: Int = 3
        const val MAX_COASTING_DIAGNOSTIC_LOGS: Int = 1

        const val REASON_INITIAL_ACTIVE: String = "initial_active"
        const val REASON_INITIAL_COASTING: String = "initial_coasting"
        const val REASON_AUTO_LATCH_HALF_PERCENT: String = "auto_latch_half_percent"
        const val REASON_MODE_CHANGED: String = "mode_changed"

        private val ZW_NUMERIC_PREFIX_REGEX = Regex("^ZW\\d", RegexOption.IGNORE_CASE)

        /**
         * Returns `true` iff [deviceName] or [manufacturerName] matches a known legacy
         * `1%`-resolution BLE cycling power meter (Team Zwatt `ZW73-*` / `Zpider` / `Sensitivus`).
         * Deliberately excludes unrelated `Zw*` trainers such as `"Zwift Hub"`.
         */
        @JvmStatic
        fun isKnownOnePercentDevice(deviceName: String?, manufacturerName: String?): Boolean {
            val name = deviceName?.trim().orEmpty()
            val mfg = manufacturerName?.trim().orEmpty()
            if (name.isNotEmpty()) {
                if (ZW_NUMERIC_PREFIX_REGEX.containsMatchIn(name) ||
                    name.contains("zpider", ignoreCase = true) ||
                    name.contains("zwatt", ignoreCase = true)
                ) {
                    return true
                }
            }
            return mfg.isNotEmpty() && (
                mfg.contains("sensitivus", ignoreCase = true) ||
                    mfg.contains("zwatt", ignoreCase = true)
                )
        }
    }
}
