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

import com.atrainingtracker.banalservice.devices.BikePowerSensorsHelper
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests verifying signal-driven [BlePowerBalanceDecoder], sliding ring buffer
 * recovery, single-leg/compliant non-false-positive guards, cumulative self-healing, user opt-out
 * suppression, coasting sentinel handling, and `V5.0.0`-compatible [BikePowerSensorsHelper]
 * bits `16..17` isolation (`REQ-CON-084`, `TST-CON-085`).
 */
class BlePowerBalanceDecoderTest {

    @Test
    @Tst("TST-CON-085.1")
    fun signalDrivenDetection_latches1PctWithoutNameMatchingPreservesCoastingAndRejectsSingleLegOrCompliant_tstCon085_1() {
        val leftRefFlags = 0x0003 // Bit 0 present, Bit 1 Left reference
        val rightRefFlags = 0x0001 // Bit 0 present, Bit 1 Right/Unknown

        // 1. Hardcoded brand/name matcher is completely removed
        val hasLegacyNameMatcher = BlePowerBalanceDecoder.Companion::class.java.declaredMethods
            .any { it.name == "isKnownOnePercentDevice" }
        assertFalse("Hardcoded isKnownOnePercentDevice must be deleted", hasLegacyNameMatcher)

        // 2. Pure signal-driven detection: 14 active packets stay 0.5%, 15th latches AUTO_CORRECTED_ONE_PERCENT
        val decoder = BlePowerBalanceDecoder()
        val activeRaws = listOf(46, 48, 50, 47, 49, 45, 51, 48, 46, 50, 49, 47, 48, 52)
        // Low-power coasting packets (< 25 W) must NOT advance the detection window
        repeat(10) {
            val lowPower = decoder.decode(leftRefFlags, 20, 48, BlePowerBalanceScaleMode.STANDARD_HALF_PERCENT)!!
            assertNull(lowPower.persistedModeTransition)
            assertEquals(BlePowerBalanceResolution.HALF_PERCENT, lowPower.effectiveResolution)
        }
        activeRaws.forEachIndexed { idx, raw ->
            val res = decoder.decode(leftRefFlags, 210, raw, BlePowerBalanceScaleMode.STANDARD_HALF_PERCENT)!!
            assertNull("Packet ${idx + 1}/15 must not trigger early", res.persistedModeTransition)
            assertEquals(BlePowerBalanceResolution.HALF_PERCENT, res.effectiveResolution)
        }
        val trigger = decoder.decode(leftRefFlags, 210, 48, BlePowerBalanceScaleMode.STANDARD_HALF_PERCENT)!!
        assertEquals(BlePowerBalanceScaleMode.AUTO_CORRECTED_ONE_PERCENT, trigger.persistedModeTransition)
        assertEquals(BlePowerBalanceResolution.ONE_PERCENT, trigger.effectiveResolution)
        assertEquals(52.0, trigger.rightPedalPercentage, 1e-6)
        assertTrue(trigger.shouldLogDiagnostic)
        assertEquals(BlePowerBalanceDecoder.REASON_AUTO_DETECTED_ONE_PERCENT, trigger.diagnosticReason)

        // 3. Coasting neutral sentinel under AUTO_CORRECTED_ONE_PERCENT: power == 0 && raw == 100 -> 50.0%
        val coastLeft = decoder.decode(leftRefFlags, 0, 100, BlePowerBalanceScaleMode.AUTO_CORRECTED_ONE_PERCENT)!!
        assertEquals(50.0, coastLeft.rightPedalPercentage, 1e-6)
        assertEquals(BlePowerBalanceResolution.ONE_PERCENT, coastLeft.effectiveResolution)
        assertTrue(coastLeft.shouldLogDiagnostic)
        assertEquals(BlePowerBalanceDecoder.REASON_INITIAL_COASTING, coastLeft.diagnosticReason)

        val coastRight = decoder.decode(rightRefFlags, 0, 100, BlePowerBalanceScaleMode.AUTO_CORRECTED_ONE_PERCENT)!!
        assertEquals(50.0, coastRight.rightPedalPercentage, 1e-6)
        assertFalse("2nd coasting packet must not spam logs", coastRight.shouldLogDiagnostic)

        // 4. Sliding ring buffer recovery after initial single-leg drill on a 1% meter
        val recoveryDecoder = BlePowerBalanceDecoder()
        repeat(5) {
            assertNull(
                recoveryDecoder.decode(leftRefFlags, 150, 10, BlePowerBalanceScaleMode.STANDARD_HALF_PERCENT)!!
                    .persistedModeTransition
            )
        }
        // First 11 normal 1% packets (total 16): still only 11/15 in-band (< 12) -> not yet latched
        repeat(11) {
            assertNull(
                recoveryDecoder.decode(leftRefFlags, 200, 48, BlePowerBalanceScaleMode.STANDARD_HALF_PERCENT)!!
                    .persistedModeTransition
            )
        }
        // 12th normal 1% packet evicts another single-leg slot: 12/15 in [25, 75], mean=40.4 -> latches!
        val recovered = recoveryDecoder.decode(leftRefFlags, 200, 48, BlePowerBalanceScaleMode.STANDARD_HALF_PERCENT)!!
        assertEquals(BlePowerBalanceScaleMode.AUTO_CORRECTED_ONE_PERCENT, recovered.persistedModeTransition)
        assertEquals(52.0, recovered.rightPedalPercentage, 1e-6)

        // 5. Single-leg drills (0..15, 185..200, bimodal 0/100) NEVER falsely latch 1%
        val singleLegLow = BlePowerBalanceDecoder()
        repeat(25) { i ->
            val r = singleLegLow.decode(leftRefFlags, 180, i % 16, BlePowerBalanceScaleMode.STANDARD_HALF_PERCENT)!!
            assertNull("Low single-leg drill must not latch 1%", r.persistedModeTransition)
        }
        val singleLegHigh = BlePowerBalanceDecoder()
        repeat(25) { i ->
            val r = singleLegHigh.decode(rightRefFlags, 180, 185 + (i % 16), BlePowerBalanceScaleMode.STANDARD_HALF_PERCENT)!!
            assertNull("High single-leg drill must not latch 1%", r.persistedModeTransition)
        }
        assertTrue(singleLegHigh.hasObservedHalfPercentEvidence())

        val bimodalDecoder = BlePowerBalanceDecoder()
        repeat(30) { i ->
            val raw = if (i % 2 == 0) 0 else 100
            val r = bimodalDecoder.decode(leftRefFlags, 180, raw, BlePowerBalanceScaleMode.STANDARD_HALF_PERCENT)!!
            assertNull("Bimodal 0/100 drill must not latch 1%", r.persistedModeTransition)
        }

        // 6. Compliant 0.5% meter observing raw > 100 vetoes 1% latching for entire session
        val compliantDecoder = BlePowerBalanceDecoder()
        val compliantHigh = compliantDecoder.decode(rightRefFlags, 250, 104, BlePowerBalanceScaleMode.STANDARD_HALF_PERCENT)!!
        assertEquals(52.0, compliantHigh.rightPedalPercentage, 1e-6)
        assertTrue(compliantDecoder.hasObservedHalfPercentEvidence())
        repeat(25) {
            val res = compliantDecoder.decode(leftRefFlags, 200, 48, BlePowerBalanceScaleMode.STANDARD_HALF_PERCENT)!!
            assertNull("Active raw > 100 veto must block 1% latching for session", res.persistedModeTransition)
        }

        // 7. Spec bounds: 0, 200 valid; < 0 and > 200 (0xFF) rejected cleanly
        assertEquals(100.0, compliantDecoder.decode(leftRefFlags, 100, 0, BlePowerBalanceScaleMode.STANDARD_HALF_PERCENT)!!.rightPedalPercentage, 1e-6)
        assertEquals(0.0, compliantDecoder.decode(leftRefFlags, 100, 200, BlePowerBalanceScaleMode.STANDARD_HALF_PERCENT)!!.rightPedalPercentage, 1e-6)
        assertNull(compliantDecoder.decode(leftRefFlags, 200, 255, BlePowerBalanceScaleMode.STANDARD_HALF_PERCENT))
        assertNull(compliantDecoder.decode(leftRefFlags, 200, 201, BlePowerBalanceScaleMode.AUTO_CORRECTED_ONE_PERCENT))
        assertNull(compliantDecoder.decode(leftRefFlags, 200, -1, BlePowerBalanceScaleMode.STANDARD_HALF_PERCENT))
    }

    @Test
    @Tst("TST-CON-085.2")
    fun selfHealOptOutSuppressionAndV500BitmaskCompatibility_tstCon085_2() {
        val leftRefFlags = 0x0003
        val decoder = BlePowerBalanceDecoder()

        // 1. Under AUTO_CORRECTED_ONE_PERCENT, 1-2 active glitch bytes (> 100) fall back to 0.5% without unlatching
        val glitch1 = decoder.decode(leftRefFlags, 220, 104, BlePowerBalanceScaleMode.AUTO_CORRECTED_ONE_PERCENT)!!
        assertEquals(48.0, glitch1.rightPedalPercentage, 1e-6)
        assertNull("Single glitch byte must not self-heal", glitch1.persistedModeTransition)

        // Interleaved <= 100 compliant packets (oscillating ~50% balance: 98, 99) do NOT reset self-heal progress
        val mid98 = decoder.decode(leftRefFlags, 220, 98, BlePowerBalanceScaleMode.AUTO_CORRECTED_ONE_PERCENT)!!
        assertNull(mid98.persistedModeTransition)

        val glitch2 = decoder.decode(leftRefFlags, 220, 102, BlePowerBalanceScaleMode.AUTO_CORRECTED_ONE_PERCENT)!!
        assertNull("2nd high byte still below 3-packet self-heal threshold", glitch2.persistedModeTransition)

        // Low-power high byte (< 25 W) must NOT trigger self-heal
        val lowPowerHigh = decoder.decode(leftRefFlags, 10, 106, BlePowerBalanceScaleMode.AUTO_CORRECTED_ONE_PERCENT)!!
        assertNull("Low-power packet (< 25 W) must not count toward self-heal", lowPowerHigh.persistedModeTransition)

        // 3rd cumulative active packet with rawBalance in 101..200 triggers atomic self-heal to STANDARD_HALF_PERCENT
        val healed = decoder.decode(leftRefFlags, 220, 104, BlePowerBalanceScaleMode.AUTO_CORRECTED_ONE_PERCENT)!!
        assertEquals(BlePowerBalanceScaleMode.STANDARD_HALF_PERCENT, healed.persistedModeTransition)
        assertEquals(BlePowerBalanceResolution.HALF_PERCENT, healed.effectiveResolution)
        assertEquals(48.0, healed.rightPedalPercentage, 1e-6)
        assertTrue(healed.shouldLogDiagnostic)
        assertEquals(BlePowerBalanceDecoder.REASON_SELF_HEALED_HALF_PERCENT, healed.diagnosticReason)
        assertTrue("Self-heal must atomically set 0.5% proof veto", decoder.hasObservedHalfPercentEvidence())

        // Post-self-heal: 20 active raw=48 packets in same session cannot immediately re-latch 1%
        repeat(20) {
            val postHeal = decoder.decode(leftRefFlags, 200, 48, BlePowerBalanceScaleMode.STANDARD_HALF_PERCENT)!!
            assertNull(postHeal.persistedModeTransition)
        }

        // Disconnect reset clears veto cleanly
        decoder.resetSession()
        assertFalse(decoder.hasObservedHalfPercentEvidence())

        // 2. USER_OPTED_OUT_HALF_PERCENT always decodes 0.5% and suppresses auto-latch & auto-revert
        val optOutDecoder = BlePowerBalanceDecoder()
        repeat(25) {
            val r = optOutDecoder.decode(leftRefFlags, 220, 48, BlePowerBalanceScaleMode.USER_OPTED_OUT_HALF_PERCENT)!!
            assertEquals(BlePowerBalanceResolution.HALF_PERCENT, r.effectiveResolution)
            assertEquals(76.0, r.rightPedalPercentage, 1e-6)
            assertNull(r.persistedModeTransition)
        }
        repeat(5) {
            val r = optOutDecoder.decode(leftRefFlags, 220, 104, BlePowerBalanceScaleMode.USER_OPTED_OUT_HALF_PERCENT)!!
            assertEquals(BlePowerBalanceResolution.HALF_PERCENT, r.effectiveResolution)
            assertNull("Opted-out state must not auto-revert", r.persistedModeTransition)
        }

        // 3. V5.0.0 backward-compatible bits 16..17 mapping preserving ALL hardware bits 0..15 (incl. ATT-6077 13..15)
        assertEquals(0, BlePowerBalanceScaleMode.STANDARD_HALF_PERCENT.storageCode)
        assertEquals(1, BlePowerBalanceScaleMode.USER_OPTED_OUT_HALF_PERCENT.storageCode)
        assertEquals(2, BlePowerBalanceScaleMode.AUTO_CORRECTED_ONE_PERCENT.storageCode)
        assertEquals(BlePowerBalanceScaleMode.STANDARD_HALF_PERCENT, BlePowerBalanceScaleMode.fromStorageCode(0))
        assertEquals(BlePowerBalanceScaleMode.USER_OPTED_OUT_HALF_PERCENT, BlePowerBalanceScaleMode.fromStorageCode(1))
        assertEquals(BlePowerBalanceScaleMode.AUTO_CORRECTED_ONE_PERCENT, BlePowerBalanceScaleMode.fromStorageCode(2))
        assertEquals(BlePowerBalanceScaleMode.STANDARD_HALF_PERCENT, BlePowerBalanceScaleMode.fromStorageCode(3))

        var hwFlags = 0
        hwFlags = BikePowerSensorsHelper.addPowerBalanceFlag(hwFlags)
        hwFlags = BikePowerSensorsHelper.addCrankRevolutionDataFlag(hwFlags)
        hwFlags = BikePowerSensorsHelper.addOffsetCompensationFlag(hwFlags)
        hwFlags = BikePowerSensorsHelper.addCrankLengthAdjustmentFlag(hwFlags)
        hwFlags = BikePowerSensorsHelper.addEnhancedOffsetCompensationFlag(hwFlags)

        assertEquals(BlePowerBalanceScaleMode.STANDARD_HALF_PERCENT, BikePowerSensorsHelper.getPowerBalanceScaleMode(hwFlags))

        for (mode in BlePowerBalanceScaleMode.values()) {
            val encoded = BikePowerSensorsHelper.withPowerBalanceScaleMode(hwFlags, mode)
            assertEquals(mode, BikePowerSensorsHelper.getPowerBalanceScaleMode(encoded))
            assertEquals("Hardware bits 0..15 must remain untouched", hwFlags and 0xFFFF, encoded and 0xFFFF)
            assertTrue(BikePowerSensorsHelper.isPowerBalanceSupported(encoded))
            assertTrue(BikePowerSensorsHelper.isOffsetCompensationSupported(encoded))
            assertTrue(BikePowerSensorsHelper.isCrankLengthAdjustmentSupported(encoded))
            assertTrue(BikePowerSensorsHelper.isEnhancedOffsetCompensationSupported(encoded))
        }

        // Reserved bit pattern 3 (11 at bits 16..17) decodes defensively to STANDARD_HALF_PERCENT
        val reservedFlags = hwFlags or (3 shl 16)
        assertEquals(BlePowerBalanceScaleMode.STANDARD_HALF_PERCENT, BikePowerSensorsHelper.getPowerBalanceScaleMode(reservedFlags))
    }
}
