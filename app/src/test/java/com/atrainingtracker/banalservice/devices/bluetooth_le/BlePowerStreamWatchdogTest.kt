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

import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests for [BlePowerStreamWatchdog] (`ATT-10690`, `REQ-CON-078`, `TST-CON-079`).
 */
class BlePowerStreamWatchdogTest {

    @Test
    @Tst("TST-CON-079.1")
    fun testMonotonicStalenessAndTwoStageWatchdogTransitions_tstCon079_1() {
        val watchdog = BlePowerStreamWatchdog()
        assertEquals(6_000L, BlePowerStreamWatchdog.DEFAULT_STALENESS_TIMEOUT_MS)
        assertEquals(12_000L, BlePowerStreamWatchdog.DEFAULT_SILENT_WATCHDOG_TIMEOUT_MS)
        assertEquals(BleHrmSilentConnectionWatchdog.State.IDLE, watchdog.getSilentWatchdogState())

        // 1. Cold-connect silence: 12s -> REENABLE_CCCD, +12s -> DISCONNECT_AND_RECONNECT
        val coldGen = watchdog.onConnected()
        assertEquals(BleHrmSilentConnectionWatchdog.State.ARMED_INITIAL, watchdog.getSilentWatchdogState())
        assertEquals(
            BleHrmSilentConnectionWatchdog.Action.REENABLE_CCCD,
            watchdog.onSilentWatchdogElapsed(coldGen)
        )
        assertEquals(BleHrmSilentConnectionWatchdog.State.ARMED_AFTER_RESUBSCRIBE, watchdog.getSilentWatchdogState())
        assertEquals(
            BleHrmSilentConnectionWatchdog.Action.DISCONNECT_AND_RECONNECT,
            watchdog.onSilentWatchdogElapsed(coldGen)
        )
        assertEquals(BleHrmSilentConnectionWatchdog.State.RECOVERING, watchdog.getSilentWatchdogState())
        assertEquals(BleHrmSilentConnectionWatchdog.Action.NONE, watchdog.onSilentWatchdogElapsed(coldGen))

        // 2. Fresh connection + valid packet disarms silent watchdog and arms 6s staleness
        val connectedGen = watchdog.onConnected()
        assertTrue(watchdog.consumeCccdFailureRetry())
        assertFalse("Second CCCD retry on same connection must be rejected", watchdog.consumeCccdFailureRetry())

        val packetDecision = watchdog.onValidPacketReceived(10_000L)
        assertTrue(packetDecision.cancelSilentWatchdog)
        assertEquals(6_000L, packetDecision.stalenessDelayMs)
        assertEquals(BleHrmSilentConnectionWatchdog.State.DISARMED, watchdog.getSilentWatchdogState())
        assertEquals(BleHrmSilentConnectionWatchdog.Action.NONE, watchdog.onSilentWatchdogElapsed(connectedGen))

        // 3. Backward clock step (plain-JVM fallback resilience) clamps elapsed to 0 and reschedules full 6s
        val backwardDecision = watchdog.evaluateStaleness(packetDecision.stalenessGeneration, 9_500L)
        assertFalse(backwardDecision.shouldClearSensors)
        assertEquals(6_000L, backwardDecision.rescheduleDelayMs)
        assertEquals(BlePowerStreamWatchdog.NO_GENERATION, backwardDecision.armSilentWatchdogGeneration)

        // 4. Early wakeup (< 6s) reschedules remaining ms without clearing sensors
        val earlyDecision = watchdog.evaluateStaleness(packetDecision.stalenessGeneration, 15_999L)
        assertFalse(earlyDecision.shouldClearSensors)
        assertEquals(1L, earlyDecision.rescheduleDelayMs)
        assertEquals(BlePowerStreamWatchdog.NO_GENERATION, earlyDecision.armSilentWatchdogGeneration)

        // 5. Elapsed >= 6s clears sensors and re-arms silent-connection watchdog for remaining 12s - 6s = 6s
        val staleDecision = watchdog.evaluateStaleness(packetDecision.stalenessGeneration, 16_000L)
        assertTrue(staleDecision.shouldClearSensors)
        assertEquals(BlePowerStreamWatchdog.NO_DELAY, staleDecision.rescheduleDelayMs)
        assertTrue(staleDecision.armSilentWatchdogGeneration > connectedGen)
        assertEquals(6_000L, staleDecision.silentWatchdogDelayMs)
        assertEquals(BleHrmSilentConnectionWatchdog.State.ARMED_INITIAL, watchdog.getSilentWatchdogState())

        // Duplicate evaluation after already cleared is a strict no-op
        val duplicateStale = watchdog.evaluateStaleness(packetDecision.stalenessGeneration, 17_000L)
        assertFalse(duplicateStale.shouldClearSensors)
        assertEquals(BlePowerStreamWatchdog.NO_DELAY, duplicateStale.rescheduleDelayMs)

        // Mid-stream watchdog escalates Stage 1 -> Stage 2 cleanly
        assertEquals(
            BleHrmSilentConnectionWatchdog.Action.REENABLE_CCCD,
            watchdog.onSilentWatchdogElapsed(staleDecision.armSilentWatchdogGeneration)
        )
        assertEquals(
            BleHrmSilentConnectionWatchdog.Action.DISCONNECT_AND_RECONNECT,
            watchdog.onSilentWatchdogElapsed(staleDecision.armSilentWatchdogGeneration)
        )

        // Reset invalidates prior generations and restores CCCD retry budget
        watchdog.reset()
        assertEquals(BleHrmSilentConnectionWatchdog.State.IDLE, watchdog.getSilentWatchdogState())
        assertEquals(
            BleHrmSilentConnectionWatchdog.Action.NONE,
            watchdog.onSilentWatchdogElapsed(staleDecision.armSilentWatchdogGeneration)
        )
        assertTrue("Reset must restore CCCD retry budget", watchdog.consumeCccdFailureRetry())
    }
}
