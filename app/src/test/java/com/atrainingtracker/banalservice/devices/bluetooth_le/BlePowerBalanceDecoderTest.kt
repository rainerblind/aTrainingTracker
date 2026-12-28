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
 * Pure-JVM unit tests verifying [BlePowerBalanceDecoder], [BlePowerBalanceScaleMode],
 * known `1%`-resolution quirk matching, coasting sentinel handling, `AUTO` self-healing latch,
 * and [BikePowerSensorsHelper] bits `16..17` isolation (`REQ-CON-084`, `TST-CON-085`).
 */
class BlePowerBalanceDecoderTest {

    @Test
    @Tst("TST-CON-085.1")
    fun zw73AndSensitivusAutoMode_scales1PctPreservesCoastingAndExcludesCompliantMeters_tstCon085_1() {
        // 1. Known 1%-resolution device classification + explicit negative cases (incl. "Zwift Hub")
        assertTrue(BlePowerBalanceDecoder.isKnownOnePercentDevice("ZW73-59847", null))
        assertTrue(BlePowerBalanceDecoder.isKnownOnePercentDevice("zw7-1234", null))
        assertTrue(BlePowerBalanceDecoder.isKnownOnePercentDevice("Team Zwatt Zpider", null))
        assertTrue(BlePowerBalanceDecoder.isKnownOnePercentDevice("Endurance Power", "Sensitivus"))
        assertTrue(BlePowerBalanceDecoder.isKnownOnePercentDevice("My Spider", "Team Zwatt"))
        assertFalse("Zwift Hub MUST NOT match ^ZW\\d quirk", BlePowerBalanceDecoder.isKnownOnePercentDevice("Zwift Hub", "Zwift"))
        assertFalse(BlePowerBalanceDecoder.isKnownOnePercentDevice("Assioma Duo", "Favero"))
        assertFalse(BlePowerBalanceDecoder.isKnownOnePercentDevice("Rally RS200", "Garmin"))
        assertFalse(BlePowerBalanceDecoder.isKnownOnePercentDevice(null, null))

        val decoder = BlePowerBalanceDecoder()
        val leftRefFlags = 0x0003 // Bit 0 present, Bit 1 Left reference
        val rightRefFlags = 0x0001 // Bit 0 present, Bit 1 Right/Unknown

        // 2. ZW73-59847 field distribution (raw 32..56 Left -> 44..68% Right, mode raw=48 -> 52.0% R)
        val r48 = decoder.decode(leftRefFlags, 210, 48, BlePowerBalanceScaleMode.AUTO, "ZW73-59847", "Sensitivus")
        assertNotNull(r48)
        assertEquals(52.0, r48!!.rightPedalPercentage, 1e-6)
        assertEquals(BlePowerBalanceResolution.ONE_PERCENT, r48.effectiveResolution)
        assertTrue(r48.isLeftReference)
        assertTrue(r48.shouldLogDiagnostic)
        assertEquals(BlePowerBalanceDecoder.REASON_INITIAL_ACTIVE, r48.diagnosticReason)

        val r32 = decoder.decode(leftRefFlags, 180, 32, BlePowerBalanceScaleMode.AUTO, "ZW73-59847", "Sensitivus")!!
        val r56 = decoder.decode(leftRefFlags, 240, 56, BlePowerBalanceScaleMode.AUTO, "ZW73-59847", "Sensitivus")!!
        assertEquals(68.0, r32.rightPedalPercentage, 1e-6)
        assertEquals(44.0, r56.rightPedalPercentage, 1e-6)
        assertTrue(r32.shouldLogDiagnostic)
        assertTrue(r56.shouldLogDiagnostic)

        // 4th active packet MUST NOT spam diagnostic logs
        val r50 = decoder.decode(leftRefFlags, 200, 50, BlePowerBalanceScaleMode.AUTO, "ZW73-59847", "Sensitivus")!!
        assertEquals(50.0, r50.rightPedalPercentage, 1e-6)
        assertFalse(r50.shouldLogDiagnostic)

        // 3. Coasting neutral sentinel: power == 0 && rawBalance == 100 -> 50.0% (NOT 0% or 100%)
        val coastLeft = decoder.decode(leftRefFlags, 0, 100, BlePowerBalanceScaleMode.AUTO, "ZW73-59847", "Sensitivus")!!
        assertEquals(50.0, coastLeft.rightPedalPercentage, 1e-6)
        assertTrue(coastLeft.shouldLogDiagnostic)
        assertEquals(BlePowerBalanceDecoder.REASON_INITIAL_COASTING, coastLeft.diagnosticReason)
        assertFalse("Coasting raw==100 must not latch 0.5%", decoder.hasObservedHalfPercentEvidence())

        val coastRight = decoder.decode(rightRefFlags, 0, 100, BlePowerBalanceScaleMode.AUTO, "ZW73-59847", "Sensitivus")!!
        assertEquals(50.0, coastRight.rightPedalPercentage, 1e-6)
        assertFalse("2nd coasting packet must not spam logs", coastRight.shouldLogDiagnostic)

        // 4. Compliant 0.5% BLE meters (Assioma Duo + Zwift Hub) remain untouched
        val compliantDecoder = BlePowerBalanceDecoder()
        val assiomaRight = compliantDecoder.decode(rightRefFlags, 250, 104, BlePowerBalanceScaleMode.AUTO, "Assioma Duo", "Favero")!!
        val assiomaLeft = compliantDecoder.decode(leftRefFlags, 250, 96, BlePowerBalanceScaleMode.AUTO, "Assioma Duo", "Favero")!!
        val zwiftLeft = compliantDecoder.decode(leftRefFlags, 220, 96, BlePowerBalanceScaleMode.AUTO, "Zwift Hub", "Zwift")!!
        assertEquals(52.0, assiomaRight.rightPedalPercentage, 1e-6)
        assertEquals(BlePowerBalanceResolution.HALF_PERCENT, assiomaRight.effectiveResolution)
        assertEquals(52.0, assiomaLeft.rightPedalPercentage, 1e-6)
        assertEquals(52.0, zwiftLeft.rightPedalPercentage, 1e-6)
        assertEquals(BlePowerBalanceResolution.HALF_PERCENT, zwiftLeft.effectiveResolution)

        // 5. Spec bounds: 0, 200 valid; < 0 and > 200 (0xFF) rejected
        assertEquals(100.0, compliantDecoder.decode(leftRefFlags, 100, 0, BlePowerBalanceScaleMode.AUTO, "Assioma", null)!!.rightPedalPercentage, 1e-6)
        assertEquals(0.0, compliantDecoder.decode(leftRefFlags, 100, 200, BlePowerBalanceScaleMode.AUTO, "Assioma", null)!!.rightPedalPercentage, 1e-6)
        assertNull(compliantDecoder.decode(leftRefFlags, 200, 255, BlePowerBalanceScaleMode.AUTO, "ZW73-59847", "Sensitivus"))
        assertNull(compliantDecoder.decode(leftRefFlags, 200, 201, BlePowerBalanceScaleMode.AUTO, "Assioma", null))
        assertNull(compliantDecoder.decode(leftRefFlags, 200, -1, BlePowerBalanceScaleMode.AUTO, "Assioma", null))
    }

    @Test
    @Tst("TST-CON-085.2")
    fun autoSelfHealLatchExplicitOverridesAndBitmaskIsolation_tstCon085_2() {
        val leftRefFlags = 0x0003
        val decoder = BlePowerBalanceDecoder()

        // 1. AUTO self-heal: firmware-updated Sensitivus sending power > 0 && rawBalance == 104 (> 100) latches 0.5%
        assertEquals(
            52.0,
            decoder.decode(leftRefFlags, 200, 48, BlePowerBalanceScaleMode.AUTO, "ZW73-59847", "Sensitivus")!!.rightPedalPercentage,
            1e-6
        )
        val latched = decoder.decode(leftRefFlags, 220, 104, BlePowerBalanceScaleMode.AUTO, "ZW73-59847", "Sensitivus")!!
        assertTrue(decoder.hasObservedHalfPercentEvidence())
        assertEquals(BlePowerBalanceResolution.HALF_PERCENT, latched.effectiveResolution)
        assertEquals(48.0, latched.rightPedalPercentage, 1e-6)
        assertTrue(latched.shouldLogDiagnostic)
        assertEquals(BlePowerBalanceDecoder.REASON_AUTO_LATCH_HALF_PERCENT, latched.diagnosticReason)

        // Subsequent <= 100 packet stays on latched 0.5% until disconnect/resetSession()
        val postLatch = decoder.decode(leftRefFlags, 220, 96, BlePowerBalanceScaleMode.AUTO, "ZW73-59847", "Sensitivus")!!
        assertEquals(BlePowerBalanceResolution.HALF_PERCENT, postLatch.effectiveResolution)
        assertEquals(52.0, postLatch.rightPedalPercentage, 1e-6)

        decoder.resetSession()
        assertFalse(decoder.hasObservedHalfPercentEvidence())
        assertEquals(
            52.0,
            decoder.decode(leftRefFlags, 220, 48, BlePowerBalanceScaleMode.AUTO, "ZW73-59847", "Sensitivus")!!.rightPedalPercentage,
            1e-6
        )

        // 2. Explicit overrides: HALF_PERCENT overrides ZW73 quirk; ONE_PERCENT applies to unknown meter with >100 fallback
        val forcedHalf = decoder.decode(leftRefFlags, 220, 96, BlePowerBalanceScaleMode.HALF_PERCENT, "ZW73-59847", "Sensitivus")!!
        assertEquals(BlePowerBalanceResolution.HALF_PERCENT, forcedHalf.effectiveResolution)
        assertEquals(52.0, forcedHalf.rightPedalPercentage, 1e-6)
        assertEquals(BlePowerBalanceDecoder.REASON_MODE_CHANGED, forcedHalf.diagnosticReason)

        val forcedOne = decoder.decode(leftRefFlags, 220, 48, BlePowerBalanceScaleMode.ONE_PERCENT, "LegacyMeter", "Unknown")!!
        assertEquals(BlePowerBalanceResolution.ONE_PERCENT, forcedOne.effectiveResolution)
        assertEquals(52.0, forcedOne.rightPedalPercentage, 1e-6)

        val forcedOneHighRaw = decoder.decode(leftRefFlags, 220, 104, BlePowerBalanceScaleMode.ONE_PERCENT, "LegacyMeter", "Unknown")!!
        assertEquals("raw > 100 under ONE_PERCENT must fall back to 0.5% to stay in [0,100]", 48.0, forcedOneHighRaw.rightPedalPercentage, 1e-6)

        // 3. BikePowerSensorsHelper bits 16..17 round-trip preserves ALL hardware bits 0..15 (incl. ATT-6077 bits 13..15)
        var hwFlags = 0
        hwFlags = BikePowerSensorsHelper.addPowerBalanceFlag(hwFlags)
        hwFlags = BikePowerSensorsHelper.addCrankRevolutionDataFlag(hwFlags)
        hwFlags = BikePowerSensorsHelper.addOffsetCompensationFlag(hwFlags)
        hwFlags = BikePowerSensorsHelper.addCrankLengthAdjustmentFlag(hwFlags)
        hwFlags = BikePowerSensorsHelper.addEnhancedOffsetCompensationFlag(hwFlags)

        assertEquals(BlePowerBalanceScaleMode.AUTO, BikePowerSensorsHelper.getPowerBalanceScaleMode(hwFlags))

        for (mode in BlePowerBalanceScaleMode.values()) {
            val encoded = BikePowerSensorsHelper.withPowerBalanceScaleMode(hwFlags, mode)
            assertEquals(mode, BikePowerSensorsHelper.getPowerBalanceScaleMode(encoded))
            assertEquals("Hardware bits 0..15 must remain untouched", hwFlags and 0xFFFF, encoded and 0xFFFF)
            assertTrue(BikePowerSensorsHelper.isPowerBalanceSupported(encoded))
            assertTrue(BikePowerSensorsHelper.isOffsetCompensationSupported(encoded))
            assertTrue(BikePowerSensorsHelper.isCrankLengthAdjustmentSupported(encoded))
            assertTrue(BikePowerSensorsHelper.isEnhancedOffsetCompensationSupported(encoded))
        }

        // Reserved bit pattern 3 (11 at bits 16..17) decodes defensively to AUTO
        val reservedFlags = hwFlags or (3 shl 16)
        assertEquals(BlePowerBalanceScaleMode.AUTO, BikePowerSensorsHelper.getPowerBalanceScaleMode(reservedFlags))
    }
}
