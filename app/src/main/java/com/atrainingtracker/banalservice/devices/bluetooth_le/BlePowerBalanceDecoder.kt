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
 * Per-device BLE Cycling Power Measurement (`0x2A63`) pedal power balance scaling state persisted
 * in unused bits `16..17` of `bikePowerSensorFlags` (`REQ-CON-084.2`).
 * Preserves `V5.0.0` (`ATT-10989`) storage codes (`0`, `1`, `2`) with zero migration/inversion:
 * `0` = [STANDARD_HALF_PERCENT] (default `0.5%` + signal detection, UI hidden),
 * `1` = [USER_OPTED_OUT_HALF_PERCENT] (user opt-out `0.5%`, suppresses latching, UI visible),
 * `2` = [AUTO_CORRECTED_ONE_PERCENT] (`1%` correction + `0.5%` self-heal, UI visible).
 */
enum class BlePowerBalanceScaleMode(val storageCode: Int) {
    STANDARD_HALF_PERCENT(0),
    USER_OPTED_OUT_HALF_PERCENT(1),
    AUTO_CORRECTED_ONE_PERCENT(2);

    companion object {
        @JvmStatic
        fun fromStorageCode(code: Int): BlePowerBalanceScaleMode = when (code) {
            USER_OPTED_OUT_HALF_PERCENT.storageCode -> USER_OPTED_OUT_HALF_PERCENT
            AUTO_CORRECTED_ONE_PERCENT.storageCode -> AUTO_CORRECTED_ONE_PERCENT
            else -> STANDARD_HALF_PERCENT
        }
    }
}

/** Effective resolution applied when decoding a single BLE `0x2A63` pedal power balance byte. */
enum class BlePowerBalanceResolution { HALF_PERCENT, ONE_PERCENT }

/** Pure-JVM decoding outcome for a BLE `0x2A63` pedal power balance sample (`REQ-CON-084.1`, `.4`). */
data class BlePowerBalanceDecodeResult(
    val rightPedalPercentage: Double,
    val effectiveResolution: BlePowerBalanceResolution,
    val isLeftReference: Boolean,
    val shouldLogDiagnostic: Boolean,
    val diagnosticReason: String?,
    val persistedModeTransition: BlePowerBalanceScaleMode? = null
)

/**
 * Thread-safe (leaf-`@Synchronized`, zero I/O, zero Android coupling) signal-driven decoder for
 * BLE `0x2A63` pedal power balance bytes (`REQ-CON-084.1`, `.4`, `REQ-CON-022.1`, `REQ-UI-377.1`):
 * `0.5%` CPS standard (`0..200`), 15-sample sliding ring-buffer `1%` auto-detection (`>= 25 W`,
 * zero `> 100`, mean in `[35, 65]`, `>= 12/15` in `[25, 75]`), cumulative `>= 3` active `> 100`
 * self-healing, `power == 0 && raw == 100 -> 50.0%` coasting neutral, `Bit 1` L/R inversion, and
 * bounded per-session diagnostics.
 */
class BlePowerBalanceDecoder {

    private val detectionWindow = IntArray(DETECTION_WINDOW_SIZE)
    private var detectionWindowHead: Int = 0
    private var detectionSampleCount: Int = 0
    private var detectionRawSum: Int = 0
    private var detectionInBandCount: Int = 0
    private var observedHalfPercentProof: Boolean = false
    private var halfPercentSelfHealCount: Int = 0
    private var activeDiagnosticBudget: Int = MAX_ACTIVE_DIAGNOSTIC_LOGS
    private var coastingDiagnosticBudget: Int = MAX_COASTING_DIAGNOSTIC_LOGS
    private var lastLoggedMode: BlePowerBalanceScaleMode? = null

    /**
     * Resets per-connection session state (detection ring buffer, self-heal counter, `0.5%` veto,
     * and bounded diagnostic budgets). Safe to invoke from any thread (`unregisterSensors`,
     * `onGattTeardownCleanup`, `pauseGattOperations`, `shutDown`, or live mode-change broadcast).
     */
    @Synchronized
    fun resetSession() {
        clearDetectionWindow()
        observedHalfPercentProof = false
        halfPercentSelfHealCount = 0
        activeDiagnosticBudget = MAX_ACTIVE_DIAGNOSTIC_LOGS
        coastingDiagnosticBudget = MAX_COASTING_DIAGNOSTIC_LOGS
        lastLoggedMode = null
    }

    /** Returns whether this session observed active (`>= 25 W`) `rawBalance > 100` `0.5%` proof. */
    @Synchronized
    fun hasObservedHalfPercentEvidence(): Boolean = observedHalfPercentProof

    /** Decodes a `0x2A63` balance byte into Right-pedal `P_R in [0.0, 100.0]`, or `null` if invalid. */
    @Synchronized
    fun decode(
        flags: Int,
        powerWatts: Int,
        rawBalance: Int,
        configuredMode: BlePowerBalanceScaleMode
    ): BlePowerBalanceDecodeResult? {
        if (rawBalance < 0 || rawBalance > MAX_VALID_RAW_BALANCE) return null

        val transition = evaluateModeTransition(configuredMode, powerWatts >= MIN_ACTIVE_POWER_WATTS, rawBalance)
        val effectiveMode = transition ?: configuredMode
        val effectiveResolution = if (effectiveMode == BlePowerBalanceScaleMode.AUTO_CORRECTED_ONE_PERCENT) {
            BlePowerBalanceResolution.ONE_PERCENT
        } else {
            BlePowerBalanceResolution.HALF_PERCENT
        }

        val scaledPct = computeScaledPercentage(effectiveResolution, powerWatts, rawBalance)
        val isLeftReference = (flags and PEDAL_POWER_BALANCE_REFERENCE_MASK) != 0
        val rightPct = (if (isLeftReference) FULL_BALANCE_PERCENT - scaledPct else scaledPct)
            .coerceIn(0.0, FULL_BALANCE_PERCENT)

        val diagnosticReason = selectDiagnosticReason(transition, effectiveMode, powerWatts)
        lastLoggedMode = effectiveMode

        return BlePowerBalanceDecodeResult(
            rightPedalPercentage = rightPct,
            effectiveResolution = effectiveResolution,
            isLeftReference = isLeftReference,
            shouldLogDiagnostic = diagnosticReason != null,
            diagnosticReason = diagnosticReason,
            persistedModeTransition = transition
        )
    }

    private fun evaluateModeTransition(
        configuredMode: BlePowerBalanceScaleMode,
        isActivePedaling: Boolean,
        rawBalance: Int
    ): BlePowerBalanceScaleMode? {
        if (!isActivePedaling) return null
        return when (configuredMode) {
            BlePowerBalanceScaleMode.STANDARD_HALF_PERCENT -> evaluateStandardTransition(rawBalance)
            BlePowerBalanceScaleMode.AUTO_CORRECTED_ONE_PERCENT -> evaluateSelfHealTransition(rawBalance)
            BlePowerBalanceScaleMode.USER_OPTED_OUT_HALF_PERCENT -> null
        }
    }

    private fun evaluateStandardTransition(rawBalance: Int): BlePowerBalanceScaleMode? = when {
        rawBalance > MAX_ONE_PERCENT_RAW_BALANCE -> {
            observedHalfPercentProof = true
            clearDetectionWindow()
            null
        }
        !observedHalfPercentProof && recordActiveOnePercentCandidate(rawBalance) -> {
            clearDetectionWindow()
            halfPercentSelfHealCount = 0
            BlePowerBalanceScaleMode.AUTO_CORRECTED_ONE_PERCENT
        }
        else -> null
    }

    private fun evaluateSelfHealTransition(rawBalance: Int): BlePowerBalanceScaleMode? {
        if (rawBalance <= MAX_ONE_PERCENT_RAW_BALANCE) return null
        halfPercentSelfHealCount++
        return if (halfPercentSelfHealCount >= SELF_HEAL_REQUIRED_PACKETS) {
            halfPercentSelfHealCount = 0
            observedHalfPercentProof = true
            clearDetectionWindow()
            BlePowerBalanceScaleMode.STANDARD_HALF_PERCENT
        } else {
            null
        }
    }

    private fun computeScaledPercentage(
        effectiveResolution: BlePowerBalanceResolution,
        powerWatts: Int,
        rawBalance: Int
    ): Double = when (effectiveResolution) {
        BlePowerBalanceResolution.HALF_PERCENT -> rawBalance / 2.0
        BlePowerBalanceResolution.ONE_PERCENT -> when {
            powerWatts == 0 && rawBalance == COASTING_NEUTRAL_RAW_BALANCE -> NEUTRAL_BALANCE_PERCENT
            rawBalance > MAX_ONE_PERCENT_RAW_BALANCE -> rawBalance / 2.0
            else -> rawBalance.toDouble()
        }
    }

    private fun clearDetectionWindow() {
        detectionWindowHead = 0
        detectionSampleCount = 0
        detectionRawSum = 0
        detectionInBandCount = 0
    }

    private fun recordActiveOnePercentCandidate(rawBalance: Int): Boolean {
        val inBand = rawBalance in ONE_PERCENT_SAMPLE_MIN..ONE_PERCENT_SAMPLE_MAX
        if (detectionSampleCount < DETECTION_WINDOW_SIZE) {
            detectionWindow[detectionWindowHead] = rawBalance
            detectionRawSum += rawBalance
            if (inBand) detectionInBandCount++
            detectionSampleCount++
        } else {
            val evicted = detectionWindow[detectionWindowHead]
            detectionRawSum -= evicted
            if (evicted in ONE_PERCENT_SAMPLE_MIN..ONE_PERCENT_SAMPLE_MAX) detectionInBandCount--
            detectionWindow[detectionWindowHead] = rawBalance
            detectionRawSum += rawBalance
            if (inBand) detectionInBandCount++
        }
        detectionWindowHead = (detectionWindowHead + 1) % DETECTION_WINDOW_SIZE
        if (detectionSampleCount < DETECTION_WINDOW_SIZE) {
            return false
        }
        val mean = detectionRawSum.toDouble() / DETECTION_WINDOW_SIZE
        return mean in ONE_PERCENT_MEAN_MIN..ONE_PERCENT_MEAN_MAX &&
            detectionInBandCount >= ONE_PERCENT_MIN_IN_BAND_SAMPLES
    }

    private fun selectDiagnosticReason(
        transition: BlePowerBalanceScaleMode?,
        effectiveMode: BlePowerBalanceScaleMode,
        powerWatts: Int
    ): String? = when {
        transition == BlePowerBalanceScaleMode.AUTO_CORRECTED_ONE_PERCENT -> REASON_AUTO_DETECTED_ONE_PERCENT
        transition == BlePowerBalanceScaleMode.STANDARD_HALF_PERCENT -> REASON_SELF_HEALED_HALF_PERCENT
        lastLoggedMode != null && lastLoggedMode != effectiveMode -> REASON_MODE_CHANGED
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
        const val MIN_ACTIVE_POWER_WATTS: Int = 25
        const val DETECTION_WINDOW_SIZE: Int = 15
        const val ONE_PERCENT_MEAN_MIN: Double = 35.0
        const val ONE_PERCENT_MEAN_MAX: Double = 65.0
        const val ONE_PERCENT_SAMPLE_MIN: Int = 25
        const val ONE_PERCENT_SAMPLE_MAX: Int = 75
        const val ONE_PERCENT_MIN_IN_BAND_SAMPLES: Int = 12
        const val SELF_HEAL_REQUIRED_PACKETS: Int = 3
        const val MAX_ACTIVE_DIAGNOSTIC_LOGS: Int = 3
        const val MAX_COASTING_DIAGNOSTIC_LOGS: Int = 1

        const val REASON_INITIAL_ACTIVE: String = "initial_active"
        const val REASON_INITIAL_COASTING: String = "initial_coasting"
        const val REASON_AUTO_DETECTED_ONE_PERCENT: String = "auto_detected_one_percent"
        const val REASON_SELF_HEALED_HALF_PERCENT: String = "self_healed_half_percent"
        const val REASON_MODE_CHANGED: String = "mode_changed"
    }
}
