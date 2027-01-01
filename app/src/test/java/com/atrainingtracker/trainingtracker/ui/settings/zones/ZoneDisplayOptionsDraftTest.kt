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

package com.atrainingtracker.trainingtracker.ui.settings.zones

import com.atrainingtracker.banalservice.ActivityType
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.settings.SettingsSnapshot
import com.atrainingtracker.trainingtracker.settings.ZoneDisplayOptions
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.settings.ZoneDisplayOptionsDraft
import com.atrainingtracker.trainingtracker.ui.settings.ZoneProfileTarget
import com.atrainingtracker.trainingtracker.ui.settings.defaultZoneProfileTarget
import com.atrainingtracker.trainingtracker.ui.settings.resolveZoneProfileTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests for [ZoneDisplayOptionsDraft], [resolveZoneProfileTarget], and
 * [defaultZoneProfileTarget] (`ZoneDisplayOptionsControls.kt`, `REQ-UI-2783`, `REQ-SET-137`).
 */
class ZoneDisplayOptionsDraftTest {

    @Test
    @Tst("TST-SET-137.3")
    fun resolveZoneProfileTarget_mapsSupportedSensorAndSportPairs() {
        assertEquals(ZoneProfileTarget.HRV_DFA_A1, resolveZoneProfileTarget(SensorType.HRV_DFA_A1, BSportType.RUN))
        assertEquals(ZoneProfileTarget.W_PRIME_BAL, resolveZoneProfileTarget(SensorType.W_PRIME_BAL, BSportType.BIKE))
        assertEquals(ZoneProfileTarget.HR_RUN, resolveZoneProfileTarget(SensorType.HR, BSportType.RUN))
        assertEquals(ZoneProfileTarget.HR_BIKE, resolveZoneProfileTarget(SensorType.HR, BSportType.BIKE))
        assertNull(resolveZoneProfileTarget(SensorType.HR, BSportType.UNKNOWN))
        assertEquals(ZoneProfileTarget.PWR_BIKE, resolveZoneProfileTarget(SensorType.POWER, BSportType.BIKE))
        assertNull(resolveZoneProfileTarget(SensorType.POWER, BSportType.RUN))
        assertNull(resolveZoneProfileTarget(SensorType.SPEED_mps, BSportType.BIKE))
        assertNull(resolveZoneProfileTarget(null, BSportType.RUN))
    }

    @Test
    @Tst("TST-SET-137.3")
    fun defaultZoneProfileTarget_mapsAllActivityTypes() {
        assertEquals(ZoneProfileTarget.HR_RUN, defaultZoneProfileTarget(ActivityType.RUN_SPEED_AND_CADENCE))
        assertEquals(ZoneProfileTarget.HR_BIKE, defaultZoneProfileTarget(ActivityType.BIKE_SPEED_AND_CADENCE))
        assertEquals(ZoneProfileTarget.PWR_BIKE, defaultZoneProfileTarget(ActivityType.BIKE_POWER))
        assertEquals(ZoneProfileTarget.HRV_DFA_A1, defaultZoneProfileTarget(ActivityType.GENERIC_HR))
    }

    @Test
    @Tst("TST-SET-137.3")
    fun zoneDisplayOptionsDraft_applyToAllFromHrOrPower_propagatesMarkersAndPreservesHrvGauge() {
        val initial = ZoneDisplayOptionsDraft(
            hrRun = ZoneDisplayOptions(showBackground = false, showLeftBar = false, showThresholdMarkers = false),
            hrBike = ZoneDisplayOptions(
                showBackground = true,
                showLeftBar = false,
                showRightBar = true,
                showTextColor = true,
                showThresholdMarkers = true
            ),
            pwrBike = ZoneDisplayOptions(showThresholdMarkers = false),
            hrv = ZoneDisplayOptions(showGauge = true, showThresholdMarkers = false),
            wPrime = ZoneDisplayOptions(showBackground = false)
        )

        val applied = initial.applyToAllFrom(ZoneProfileTarget.HR_BIKE)

        assertTrue(applied.hrRun.showBackground)
        assertFalse(applied.hrRun.showLeftBar)
        assertTrue(applied.hrRun.showRightBar)
        assertTrue(applied.hrRun.showTextColor)
        assertTrue("HR/Power source must propagate showThresholdMarkers to HR_RUN", applied.hrRun.showThresholdMarkers)
        assertTrue("HR/Power source must propagate showThresholdMarkers to PWR_BIKE", applied.pwrBike.showThresholdMarkers)
        assertTrue("hrv.showGauge must be preserved on applyToAll", applied.hrv.showGauge)
        assertFalse("hrv.showThresholdMarkers must stay false", applied.hrv.showThresholdMarkers)
        assertFalse("wPrime.showThresholdMarkers must stay false", applied.wPrime.showThresholdMarkers)
    }

    @Test
    @Tst("TST-SET-137.3")
    fun zoneDisplayOptionsDraft_applyToAllFromHrvOrWPrime_preservesExistingThresholdMarkers() {
        val initial = ZoneDisplayOptionsDraft(
            hrRun = ZoneDisplayOptions(showThresholdMarkers = true),
            hrBike = ZoneDisplayOptions(showThresholdMarkers = false),
            pwrBike = ZoneDisplayOptions(showThresholdMarkers = true),
            hrv = ZoneDisplayOptions(showBackground = false, showLeftBar = true, showGauge = true, showThresholdMarkers = true)
        )

        val applied = initial.applyToAllFrom(ZoneProfileTarget.HRV_DFA_A1)

        assertFalse(applied.hrRun.showBackground)
        assertTrue(applied.hrRun.showLeftBar)
        assertTrue("Existing hrRun.showThresholdMarkers must be preserved", applied.hrRun.showThresholdMarkers)
        assertFalse("Existing hrBike.showThresholdMarkers must be preserved", applied.hrBike.showThresholdMarkers)
        assertTrue("Existing pwrBike.showThresholdMarkers must be preserved", applied.pwrBike.showThresholdMarkers)
        assertTrue("hrv.showGauge must remain true", applied.hrv.showGauge)
    }

    @Test
    @Tst("TST-SET-137.3")
    fun zoneDisplayOptionsDraft_withUpdatedAndFromSnapshot_roundTripCorrectly() {
        val hrRunOpts = ZoneDisplayOptions(showBackground = false, showThresholdMarkers = true)
        val snapshot = SettingsSnapshot(
            hrRunZoneMax = emptyList(),
            hrBikeZoneMax = emptyList(),
            pwrBikeZoneMax = emptyList(),
            ftp = null,
            athleteWeightKg = 70f,
            cpWatts = null,
            wPrimeKj = null,
            hrRunDisplayOptions = hrRunOpts,
            hrBikeDisplayOptions = ZoneDisplayOptions(),
            pwrBikeDisplayOptions = ZoneDisplayOptions()
        )
        val hydrated = ZoneDisplayOptionsDraft.fromSnapshot(snapshot)

        assertEquals(hrRunOpts, hydrated.optionsFor(ZoneProfileTarget.HR_RUN))
        val updatedPwr = ZoneDisplayOptions(showRightBar = true)
        val mutated = hydrated.withUpdated(ZoneProfileTarget.PWR_BIKE, updatedPwr)
        assertEquals(updatedPwr, mutated.optionsFor(ZoneProfileTarget.PWR_BIKE))
        assertEquals(hrRunOpts, mutated.optionsFor(ZoneProfileTarget.HR_RUN))
    }
}
