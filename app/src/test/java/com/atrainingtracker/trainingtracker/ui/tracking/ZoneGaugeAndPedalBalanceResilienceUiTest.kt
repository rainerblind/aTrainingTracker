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

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Robolectric Compose & math tests verifying [ZoneGaugeBar] and [PedalPowerBalanceBar]
 * handle zero/narrow widths (`0.dp`, `1.dp`, `2.dp` at 3x density) and non-finite (`NaN`, `±Infinity`)
 * fractions, weights, and threshold markers without throwing (`REQ-STB-041.3`, `TST-STB-041.3`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ZoneGaugeAndPedalBalanceResilienceUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-STB-041.3")
    fun calculateClampedNeedleCenterX_handlesNarrowZeroAndNonFiniteInputs() {
        assertNull(calculateClampedNeedleCenterX(Float.NaN, 100f, 12f))
        assertNull(calculateClampedNeedleCenterX(Float.POSITIVE_INFINITY, 100f, 12f))
        assertNull(calculateClampedNeedleCenterX(0.5f, 0f, 12f))
        assertNull(calculateClampedNeedleCenterX(0.5f, -5f, 12f))
        assertNull(calculateClampedNeedleCenterX(0.5f, Float.NaN, 12f))
        assertNull(calculateClampedNeedleCenterX(0.5f, 100f, Float.POSITIVE_INFINITY))

        // Narrow width smaller than needle width (e.g. 3px container vs 12px needle) centers safely
        assertEquals(1.5f, calculateClampedNeedleCenterX(0.0f, 3f, 12f)!!, 0.001f)
        assertEquals(1.5f, calculateClampedNeedleCenterX(1.0f, 3f, 12f)!!, 0.001f)

        // Normal width clamps cleanly inside [halfNeedle, totalWidth - halfNeedle]
        assertEquals(6f, calculateClampedNeedleCenterX(0.0f, 100f, 12f)!!, 0.001f)
        assertEquals(94f, calculateClampedNeedleCenterX(1.0f, 100f, 12f)!!, 0.001f)
        assertEquals(50f, calculateClampedNeedleCenterX(0.5f, 100f, 12f)!!, 0.001f)
    }

    @Test
    @Tst("TST-STB-041.3")
    fun zoneGaugeBar_rendersWithoutCrashAtZeroNarrowWidthsAndNonFiniteInputs() {
        val validState = ZoneGaugeState(
            segmentColors = ZoneGaugeMath.HR_SEGMENT_COLORS,
            needleFraction = 0.5f,
            activeZoneIndex = 3,
            segmentWeights = listOf(0.2f, 0.2f, 0.2f, 0.2f, 0.2f),
            thresholdMarkers = listOf(
                ZoneThresholdMarker("LT1", 0.3f, ThresholdMarkerStyle.AEROBIC_THRESHOLD, 145),
                ZoneThresholdMarker("BAD_NAN", Float.NaN, ThresholdMarkerStyle.PRIMARY_THRESHOLD, 165),
                ZoneThresholdMarker("BAD_INF", Float.POSITIVE_INFINITY, ThresholdMarkerStyle.CEILING, 190)
            )
        )
        val nonFiniteState = ZoneGaugeState(
            segmentColors = ZoneGaugeMath.POWER_SEGMENT_COLORS,
            needleFraction = Float.NaN,
            activeZoneIndex = 2,
            segmentWeights = listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, 0f, -1f, 0.2f, 0.2f),
            thresholdMarkers = listOf(
                ZoneThresholdMarker("FTP", Float.NEGATIVE_INFINITY, ThresholdMarkerStyle.PRIMARY_THRESHOLD, 250)
            )
        )
        val infFractionState = validState.copy(needleFraction = Float.POSITIVE_INFINITY)

        composeTestRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(density = 3f, fontScale = 1f)) {
                ATrainingTrackerTheme(darkTheme = true) {
                    Column {
                        // Widths narrower than 4.dp needle (0dp, 1dp=3px, 2dp=6px vs 12px needle)
                        Box(Modifier.width(0.dp)) { ZoneGaugeBar(state = validState) }
                        Box(Modifier.width(1.dp)) { ZoneGaugeBar(state = validState) }
                        Box(Modifier.width(2.dp)) { ZoneGaugeBar(state = validState) }
                        // Normal width with NaN / Infinity inputs
                        Box(Modifier.width(200.dp)) { ZoneGaugeBar(state = nonFiniteState, showBadge = true) }
                        Box(Modifier.width(200.dp)) { ZoneGaugeBar(state = infFractionState, showBadge = true) }
                    }
                }
            }
        }

        composeTestRule.waitForIdle()
        // Only the two positive-width valid bars (1dp, 2dp) draw needles; 0dp & non-finite bars suppress needles safely
        composeTestRule.onAllNodesWithTag("zone_gauge_needle").assertCountEquals(2)
    }

    @Test
    @Tst("TST-STB-041.3")
    fun pedalPowerBalanceBar_rendersWithoutCrashAtZeroNarrowWidthsAndNonFiniteInputs() {
        val validState = PedalPowerBalanceMath.calculateBalanceState(56)
        val nanState = validState.copy(indicatorFraction = Float.NaN, isStale = false)
        val infState = validState.copy(indicatorFraction = Float.POSITIVE_INFINITY, isStale = false)
        val negInfState = validState.copy(indicatorFraction = Float.NEGATIVE_INFINITY, isStale = false)

        composeTestRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(density = 3f, fontScale = 1f)) {
                ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                    Column {
                        // Ultra-narrow containers where track width < 3.dp needle (9px at 3x density)
                        Box(Modifier.width(0.dp)) { PedalPowerBalanceBar(state = validState) }
                        Box(Modifier.width(1.dp)) { PedalPowerBalanceBar(state = validState) }
                        Box(Modifier.width(2.dp)) { PedalPowerBalanceBar(state = validState) }
                        Box(Modifier.width(20.dp)) { PedalPowerBalanceBar(state = validState) }
                        // Non-finite fractions even if isStale was falsely set false
                        Box(Modifier.width(200.dp)) { PedalPowerBalanceBar(state = nanState) }
                        Box(Modifier.width(200.dp)) { PedalPowerBalanceBar(state = infState) }
                        Box(Modifier.width(200.dp)) { PedalPowerBalanceBar(state = negInfState) }
                        Box(Modifier.width(200.dp)) { PedalPowerBalanceBar(state = validState) }
                    }
                }
            }
        }

        composeTestRule.waitForIdle()
        // At least the 200dp valid bar renders its needle, while none of the NaN/Inf/narrow bars throw
        val needles = composeTestRule.onAllNodesWithTag("pedal_balance_needle").fetchSemanticsNodes()
        assertEquals("Only valid finite positive-width balance bars should draw needles", true, needles.isNotEmpty())
    }
}
