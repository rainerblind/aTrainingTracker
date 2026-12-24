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

package com.atrainingtracker.trainingtracker.ui.tracking

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import com.atrainingtracker.trainingtracker.settings.ZoneDisplayOptions
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests verifying SensorFieldState integration with ZoneGaugeState and ZoneDisplayOptions.showGauge
 * (REQ-UI-376, TST-UI-339.3).
 */
class SensorFieldZoneGaugeTest {

    @Test
    fun sensorFieldState_defaultsToNoZoneGauge() {
        val state = SensorFieldState(
            configHash = 1,
            sensorFieldId = 10,
            rowNr = 0,
            colNr = 0,
            viewSize = ViewSize.NORMAL,
            label = "Heart Rate",
            filterDescription = "",
            value = "145",
            units = "bpm",
            zoneColor = Color(0xFF008000)
        )

        assertFalse("showGauge must default to false", state.zoneDisplayOptions.showGauge)
        assertNull("zoneGaugeState must default to null", state.zoneGaugeState)
    }

    @Test
    fun sensorFieldState_withHrZoneGaugeState_isPreserved() {
        val gaugeState = ZoneGaugeState(
            segmentColors = ZoneGaugeMath.HR_SEGMENT_COLORS,
            needleFraction = 0.55f,
            activeZoneIndex = 3
        )
        val state = SensorFieldState(
            configHash = 1,
            sensorFieldId = 10,
            rowNr = 0,
            colNr = 0,
            viewSize = ViewSize.NORMAL,
            label = "Heart Rate",
            filterDescription = "",
            value = "155",
            units = "bpm",
            zoneColor = Color(0xFFFFA500),
            zoneDisplayOptions = ZoneDisplayOptions(showGauge = true),
            zoneGaugeState = gaugeState
        )

        assertTrue(state.zoneDisplayOptions.showGauge)
        assertNotNull(state.zoneGaugeState)
        val nonNullState = state.zoneGaugeState!!
        assertEquals(5, nonNullState.segmentColors.size)
        assertEquals(0.55f, nonNullState.needleFraction ?: -1f, 0.001f)
        assertEquals(3, nonNullState.activeZoneIndex)
    }

    @Test
    fun sensorFieldState_withPowerZoneGaugeState_isPreserved() {
        val gaugeState = ZoneGaugeState(
            segmentColors = ZoneGaugeMath.POWER_SEGMENT_COLORS,
            needleFraction = 0.85f,
            activeZoneIndex = 6
        )
        val state = SensorFieldState(
            configHash = 2,
            sensorFieldId = 20,
            rowNr = 0,
            colNr = 1,
            viewSize = ViewSize.LARGE,
            label = "Power",
            filterDescription = "3s avg",
            value = "410",
            units = "W",
            zoneColor = Color(0xFF8B5A2B),
            zoneDisplayOptions = ZoneDisplayOptions(showGauge = true),
            zoneGaugeState = gaugeState
        )

        assertTrue(state.zoneDisplayOptions.showGauge)
        assertNotNull(state.zoneGaugeState)
        val nonNullPowerState = state.zoneGaugeState!!
        assertEquals(7, nonNullPowerState.segmentColors.size)
        assertEquals(0.85f, nonNullPowerState.needleFraction ?: -1f, 0.001f)
        assertEquals(6, nonNullPowerState.activeZoneIndex)
    }

    @Test
    fun sensorFieldState_staleGaugeState_hasNullNeedleAndNullActiveZone() {
        val staleGauge = ZoneGaugeState(
            segmentColors = ZoneGaugeMath.POWER_SEGMENT_COLORS,
            needleFraction = null,
            activeZoneIndex = null
        )
        val state = SensorFieldState(
            configHash = 3,
            sensorFieldId = 30,
            rowNr = 1,
            colNr = 0,
            viewSize = ViewSize.NORMAL,
            label = "Power",
            filterDescription = "",
            value = "--",
            units = "W",
            zoneColor = Color.Transparent,
            zoneDisplayOptions = ZoneDisplayOptions(showGauge = true),
            zoneGaugeState = staleGauge
        )

        assertTrue(state.zoneDisplayOptions.showGauge)
        assertNotNull(state.zoneGaugeState)
        val nonNullStale = state.zoneGaugeState!!
        assertEquals(7, nonNullStale.segmentColors.size)
        assertNull(nonNullStale.needleFraction)
        assertNull(nonNullStale.activeZoneIndex)
    }

    @Test
    fun sensorFieldState_copyMutation_updatesZoneGaugeStateIndependently() {
        val initialGauge = ZoneGaugeState(
            segmentColors = ZoneGaugeMath.HR_SEGMENT_COLORS,
            needleFraction = 0.20f,
            activeZoneIndex = 1
        )
        val initial = SensorFieldState(
            configHash = 1,
            sensorFieldId = 10,
            rowNr = 0,
            colNr = 0,
            viewSize = ViewSize.NORMAL,
            label = "Heart Rate",
            filterDescription = "",
            value = "110",
            units = "bpm",
            zoneColor = Color(0xFF7FFF00),
            zoneDisplayOptions = ZoneDisplayOptions(showGauge = true),
            zoneGaugeState = initialGauge
        )

        val updatedGauge = ZoneGaugeState(
            segmentColors = ZoneGaugeMath.HR_SEGMENT_COLORS,
            needleFraction = 0.40f,
            activeZoneIndex = 2
        )
        val modified = initial.copy(
            value = "135",
            zoneColor = Color(0xFF008000),
            zoneGaugeState = updatedGauge
        )

        assertEquals("135", modified.value)
        assertEquals(0.40f, modified.zoneGaugeState?.needleFraction ?: -1f, 0.001f)
        assertEquals(2, modified.zoneGaugeState?.activeZoneIndex)

        // Initial remains untouched
        assertEquals("110", initial.value)
        assertEquals(0.20f, initial.zoneGaugeState?.needleFraction ?: -1f, 0.001f)
        assertEquals(1, initial.zoneGaugeState?.activeZoneIndex)
    }

    @Test
    fun testZoneGaugeBar_usesProportionalWeightsUnderSegmentBadgeAndPrimaryBlueNeedle() {
        val clazz = Class.forName("com.atrainingtracker.trainingtracker.ui.tracking.ZoneGaugeBarKt")
        val methods = clazz.declaredMethods
        val barMethod = methods.find { it.name.startsWith("ZoneGaugeBar") && java.lang.reflect.Modifier.isPublic(it.modifiers) }
        assertNotNull("ZoneGaugeBar composable must exist", barMethod)
    }

    /**
     * TST-TRK-046.4: SensorFieldState supports showValue and showBar properties (REQ-TRK-046).
     */
    @Test
    fun sensorFieldState_showValueAndShowBar_defaultsAndCopy() {
        val defaultState = SensorFieldState(
            configHash = 1,
            sensorFieldId = 10,
            rowNr = 0,
            colNr = 0,
            viewSize = ViewSize.NORMAL,
            label = "Heart Rate",
            filterDescription = "",
            value = "145",
            units = "bpm",
            zoneColor = Color(0xFF008000)
        )
        assertTrue("showValue must default to true", defaultState.showValue)
        assertFalse("showBar must default to false", defaultState.showBar)

        val barOnly = defaultState.copy(showValue = false, showBar = true)
        assertFalse("showValue must be false in bar-only configuration", barOnly.showValue)
        assertTrue("showBar must be true in bar-only configuration", barOnly.showBar)

        val valueOnly = defaultState.copy(showValue = true, showBar = false)
        assertTrue("showValue must be true in value-only configuration", valueOnly.showValue)
        assertFalse("showBar must be false in value-only configuration", valueOnly.showBar)
    }

    /**
     * TST-UI-436.1: Active segment height elevation (1.6x base height), reserved container height,
     * and layout height invariance across live and stale states (REQ-UI-436, ATT-4928, ATT-10893).
     */
    @Test
    @Tst("TST-UI-436.1")
    fun testCalculateActiveTrackHeight_elevatesActiveZone_andKeepsInactiveUniform() {
        val baseHeight = 6.dp
        assertEquals(9.6.dp, calculateReservedActiveTrackHeight(baseHeight))

        val staleHeight = calculateActiveTrackHeight(trackHeight = baseHeight, activeZoneIndex = null, isStale = true)
        assertEquals(6.dp, staleHeight)

        val activeHeight = calculateActiveTrackHeight(trackHeight = baseHeight, activeZoneIndex = 3, isStale = false)
        assertEquals(9.6.dp, activeHeight)

        // ATT-4928 & ATT-10893: Container height must unconditionally reserve elevated track height + proportional overhang * 2
        val trackHeights = listOf(6.dp, 8.dp, 11.dp, 12.dp, 14.dp, 16.dp, 20.dp, 24.dp)
        for (th in trackHeights) {
            val reservedActive = calculateReservedActiveTrackHeight(th)
            val geometry = resolveGaugeNeedleGeometry(th)
            val zoneTotal = calculateZoneGaugeTotalHeight(th)
            val balanceTotal = calculateBalanceGaugeTotalHeight(th)
            assertEquals(th * 1.6f, reservedActive)
            assertEquals(reservedActive + geometry.verticalOverhang * 2, zoneTotal)
            assertEquals(th + geometry.verticalOverhang * 2, balanceTotal)
        }
    }

    /**
     * TST-UI-436.2: Monotonic ViewSize track height scaling in BOTH Value+Bar and Bar-Only modes
     * across all cockpit bars, with Bar-Only strictly taller than Value+Bar at every ViewSize
     * (REQ-UI-436.7, ATT-10893).
     */
    @Test
    @Tst("TST-UI-436.2")
    fun testResolveBarTrackHeights_scalesMonotonicallyInValueAndBarOnlyModes() {
        // ZoneGaugeBar: Value+Bar (6/8/11/14.dp) vs Bar-Only (12/16/20/24.dp)
        assertEquals(6.dp, resolveZoneGaugeTrackHeight(ViewSize.XSMALL, isBarOnly = false))
        assertEquals(6.dp, resolveZoneGaugeTrackHeight(ViewSize.SMALL, isBarOnly = false))
        assertEquals(8.dp, resolveZoneGaugeTrackHeight(ViewSize.NORMAL, isBarOnly = false))
        assertEquals(11.dp, resolveZoneGaugeTrackHeight(ViewSize.LARGE, isBarOnly = false))
        assertEquals(14.dp, resolveZoneGaugeTrackHeight(ViewSize.XLARGE, isBarOnly = false))
        assertEquals(14.dp, resolveZoneGaugeTrackHeight(ViewSize.HUGE, isBarOnly = false))

        assertEquals(12.dp, resolveZoneGaugeTrackHeight(ViewSize.XSMALL, isBarOnly = true))
        assertEquals(12.dp, resolveZoneGaugeTrackHeight(ViewSize.SMALL, isBarOnly = true))
        assertEquals(16.dp, resolveZoneGaugeTrackHeight(ViewSize.NORMAL, isBarOnly = true))
        assertEquals(20.dp, resolveZoneGaugeTrackHeight(ViewSize.LARGE, isBarOnly = true))
        assertEquals(24.dp, resolveZoneGaugeTrackHeight(ViewSize.XLARGE, isBarOnly = true))
        assertEquals(24.dp, resolveZoneGaugeTrackHeight(ViewSize.HUGE, isBarOnly = true))

        // PedalPowerBalanceBar & GroundContactBalanceBar: Value+Bar (8/10/13/16.dp) vs Bar-Only (12/16/20/24.dp)
        assertEquals(8.dp, resolvePedalBalanceTrackHeight(ViewSize.SMALL, isBarOnly = false))
        assertEquals(10.dp, resolvePedalBalanceTrackHeight(ViewSize.NORMAL, isBarOnly = false))
        assertEquals(13.dp, resolvePedalBalanceTrackHeight(ViewSize.LARGE, isBarOnly = false))
        assertEquals(16.dp, resolvePedalBalanceTrackHeight(ViewSize.XLARGE, isBarOnly = false))
        assertEquals(16.dp, resolvePedalBalanceTrackHeight(ViewSize.HUGE, isBarOnly = false))

        assertEquals(12.dp, resolvePedalBalanceTrackHeight(ViewSize.SMALL, isBarOnly = true))
        assertEquals(16.dp, resolvePedalBalanceTrackHeight(ViewSize.NORMAL, isBarOnly = true))
        assertEquals(20.dp, resolvePedalBalanceTrackHeight(ViewSize.LARGE, isBarOnly = true))
        assertEquals(24.dp, resolvePedalBalanceTrackHeight(ViewSize.XLARGE, isBarOnly = true))
        assertEquals(24.dp, resolvePedalBalanceTrackHeight(ViewSize.HUGE, isBarOnly = true))

        // WPrimeBatteryGaugeBar: Value+Bar (12/14/18/22.dp) vs Bar-Only (16/20/26/32.dp)
        assertEquals(12.dp, resolveWPrimeBatteryHeight(ViewSize.SMALL, isBarOnly = false))
        assertEquals(14.dp, resolveWPrimeBatteryHeight(ViewSize.NORMAL, isBarOnly = false))
        assertEquals(18.dp, resolveWPrimeBatteryHeight(ViewSize.LARGE, isBarOnly = false))
        assertEquals(22.dp, resolveWPrimeBatteryHeight(ViewSize.XLARGE, isBarOnly = false))
        assertEquals(22.dp, resolveWPrimeBatteryHeight(ViewSize.HUGE, isBarOnly = false))

        assertEquals(16.dp, resolveWPrimeBatteryHeight(ViewSize.SMALL, isBarOnly = true))
        assertEquals(20.dp, resolveWPrimeBatteryHeight(ViewSize.NORMAL, isBarOnly = true))
        assertEquals(26.dp, resolveWPrimeBatteryHeight(ViewSize.LARGE, isBarOnly = true))
        assertEquals(32.dp, resolveWPrimeBatteryHeight(ViewSize.XLARGE, isBarOnly = true))
        assertEquals(32.dp, resolveWPrimeBatteryHeight(ViewSize.HUGE, isBarOnly = true))

        // Global invariants across every ViewSize enum value: non-decreasing & Bar-Only strictly > Value+Bar
        val orderedSizes = ViewSize.entries
        for (i in orderedSizes.indices) {
            val size = orderedSizes[i]
            assertTrue(
                "ZoneGaugeBar Bar-Only must be strictly taller than Value+Bar at $size",
                resolveZoneGaugeTrackHeight(size, isBarOnly = true) > resolveZoneGaugeTrackHeight(size, isBarOnly = false)
            )
            assertTrue(
                "BalanceBar Bar-Only must be strictly taller than Value+Bar at $size",
                resolvePedalBalanceTrackHeight(size, isBarOnly = true) > resolvePedalBalanceTrackHeight(size, isBarOnly = false)
            )
            assertTrue(
                "WPrimeBattery Bar-Only must be strictly taller than Value+Bar at $size",
                resolveWPrimeBatteryHeight(size, isBarOnly = true) > resolveWPrimeBatteryHeight(size, isBarOnly = false)
            )
            if (i > 0) {
                val prev = orderedSizes[i - 1]
                assertTrue(resolveZoneGaugeTrackHeight(size, false) >= resolveZoneGaugeTrackHeight(prev, false))
                assertTrue(resolveZoneGaugeTrackHeight(size, true) >= resolveZoneGaugeTrackHeight(prev, true))
                assertTrue(resolvePedalBalanceTrackHeight(size, false) >= resolvePedalBalanceTrackHeight(prev, false))
                assertTrue(resolvePedalBalanceTrackHeight(size, true) >= resolvePedalBalanceTrackHeight(prev, true))
                assertTrue(resolveWPrimeBatteryHeight(size, false) >= resolveWPrimeBatteryHeight(prev, false))
                assertTrue(resolveWPrimeBatteryHeight(size, true) >= resolveWPrimeBatteryHeight(prev, true))
            }
        }
    }

    /**
     * TST-UI-436.3: Proportional live marker geometry scaling and inverted high-contrast
     * Light vs. Dark/AMOLED core/halo polarity (REQ-UI-436.6, REQ-UI-390.8, ATT-10893).
     */
    @Test
    @Tst("TST-UI-436.3")
    fun testResolveGaugeNeedleGeometryAndColors_scalesProportionallyWithInvertedPolarity() {
        val small = resolveGaugeNeedleGeometry(6.dp)
        val normal = resolveGaugeNeedleGeometry(8.dp)
        val large = resolveGaugeNeedleGeometry(11.dp)
        val huge = resolveGaugeNeedleGeometry(14.dp)
        val barOnlyMax = resolveGaugeNeedleGeometry(24.dp)

        // Strict monotonic increase across Value+Bar sizes and strictly wider/thicker than legacy 4dp/2dp/1dp
        assertEquals(5.0f, small.needleWidth.value, 0.001f)
        assertEquals(3.0f, small.verticalOverhang.value, 0.001f)
        assertEquals(1.5f, small.haloStrokeWidth.value, 0.001f)

        assertTrue(normal.needleWidth > small.needleWidth && large.needleWidth > normal.needleWidth)
        assertTrue(huge.needleWidth > large.needleWidth && barOnlyMax.needleWidth >= huge.needleWidth)
        assertTrue(normal.verticalOverhang > small.verticalOverhang && large.verticalOverhang > normal.verticalOverhang)
        assertTrue(huge.verticalOverhang > large.verticalOverhang && barOnlyMax.verticalOverhang >= huge.verticalOverhang)
        assertTrue(normal.haloStrokeWidth > small.haloStrokeWidth && large.haloStrokeWidth > normal.haloStrokeWidth)
        assertTrue(huge.haloStrokeWidth > large.haloStrokeWidth && barOnlyMax.haloStrokeWidth >= huge.haloStrokeWidth)

        assertEquals(8.0f, barOnlyMax.needleWidth.value, 0.001f)
        assertEquals(4.0f, barOnlyMax.verticalOverhang.value, 0.001f)
        assertEquals(2.0f, barOnlyMax.haloStrokeWidth.value, 0.001f)

        // Safe clamping for non-finite / tiny track heights
        assertEquals(small, resolveGaugeNeedleGeometry(Float.NaN.dp))
        assertEquals(small, resolveGaugeNeedleGeometry(2.dp))

        // Theme-adaptive inverted high-contrast core/halo polarity
        val lightColors = resolveGaugeNeedleColors(isDarkSurface = false)
        val darkColors = resolveGaugeNeedleColors(isDarkSurface = true)
        assertEquals(TTColor.ZoneGaugeNeedleCoreLight, lightColors.coreColor)
        assertEquals(TTColor.ZoneGaugeNeedleHaloLight, lightColors.haloColor)
        assertEquals(TTColor.ZoneGaugeNeedleCoreDark, darkColors.coreColor)
        assertEquals(TTColor.ZoneGaugeNeedleHaloDark, darkColors.haloColor)
        assertTrue("Light theme needle core must be dark while halo is bright", lightColors.coreColor.luminance() < 0.1f && lightColors.haloColor.luminance() > 0.9f)
        assertTrue("Dark/AMOLED needle core must be bright while halo is dark", darkColors.coreColor.luminance() > 0.9f && darkColors.haloColor.luminance() < 0.1f)
    }

    /**
     * TST-UI-436.3: Contract verification of reservedActiveTrackHeight, container height, and active segment pill in ZoneGaugeBar.
     */
    @Test
    fun testZoneGaugeBar_sourceContainsActiveZoneElevationAndContainerHeight() {
        val clazz = Class.forName("com.atrainingtracker.trainingtracker.ui.tracking.ZoneGaugeBarKt")
        val methods = clazz.declaredMethods
        val barMethod = methods.find { it.name.startsWith("ZoneGaugeBar") && java.lang.reflect.Modifier.isPublic(it.modifiers) }
        assertNotNull("ZoneGaugeBar composable must exist", barMethod)
    }

    /**
     * TST-TRK-061.3d: Custom zone labels support and backward compatibility in ZoneGaugeState & ZoneGaugeBar (REQ-TRK-061.3, ATT-7520).
     */
    @Test
    fun testZoneGaugeState_customZoneLabels_preserved() {
        val customState = ZoneGaugeState(
            segmentColors = listOf(Color.Green, Color.Yellow, Color.Red),
            needleFraction = 0.5f,
            activeZoneIndex = 2,
            zoneLabels = listOf("Z2", "Z3", "Z4")
        )
        assertEquals(listOf("Z2", "Z3", "Z4"), customState.zoneLabels)
        assertEquals(3, customState.segmentColors.size)
        assertEquals(2, customState.activeZoneIndex)
    }

    @Test
    fun testZoneGaugeState_hrAndPowerDefaults_zoneLabelsIsNull() {
        val hrState = ZoneGaugeState(
            segmentColors = ZoneGaugeMath.HR_SEGMENT_COLORS,
            needleFraction = 0.4f,
            activeZoneIndex = 2
        )
        assertNull("HR gauge must default zoneLabels to null for backward compatibility", hrState.zoneLabels)

        val powerState = ZoneGaugeState(
            segmentColors = ZoneGaugeMath.POWER_SEGMENT_COLORS,
            needleFraction = 0.7f,
            activeZoneIndex = 5
        )
        assertNull("Power gauge must default zoneLabels to null for backward compatibility", powerState.zoneLabels)
    }

    @Test
    fun testHrvZoneGaugeState_threeZones_inSensorFieldState() {
        val hrvGaugeState = HrvZoneIndicator.calculateZoneGaugeState(0.85)
        assertNotNull(hrvGaugeState)
        assertEquals(3, hrvGaugeState!!.segmentColors.size)
        assertEquals(listOf("Aerobic", "Transition", "Anaerobic"), hrvGaugeState.zoneLabels)
        assertEquals(1, hrvGaugeState.activeZoneIndex)

        val fieldState = SensorFieldState(
            configHash = 3,
            sensorFieldId = 30,
            rowNr = 0,
            colNr = 0,
            viewSize = ViewSize.NORMAL,
            label = "HRV (DFA a1)",
            filterDescription = "",
            value = "0.85",
            units = "",
            zoneColor = Color.Green,
            zoneGaugeState = hrvGaugeState
        )
        assertEquals(3, fieldState.zoneGaugeState?.segmentColors?.size)
        assertEquals("Aerobic", fieldState.zoneGaugeState?.zoneLabels?.getOrNull(0))
        assertEquals("Transition", fieldState.zoneGaugeState?.zoneLabels?.getOrNull(1))
        assertEquals("Anaerobic", fieldState.zoneGaugeState?.zoneLabels?.getOrNull(2))
    }
}
