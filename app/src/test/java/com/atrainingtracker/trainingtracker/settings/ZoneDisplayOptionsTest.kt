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

package com.atrainingtracker.trainingtracker.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit test for [ZoneDisplayOptions] domain model (TST-UI-124).
 */
class ZoneDisplayOptionsTest {

    @Test
    fun defaultValues_matchEstablishedBehavior() {
        val options = ZoneDisplayOptions()
        assertTrue("showBackground must default to true", options.showBackground)
        assertTrue("showLeftBar must default to true", options.showLeftBar)
        assertTrue("showRightBar must default to true", options.showRightBar)
        assertFalse("showTextColor must default to false", options.showTextColor)
        assertFalse("showGauge must default to false", options.showGauge)
        assertFalse("showThresholdMarkers must default to false", options.showThresholdMarkers)
    }

    @Test
    fun showThresholdMarkers_copyAndEquality_TST_SET_137_1() {
        val base = ZoneDisplayOptions()
        val withMarkers = base.copy(showThresholdMarkers = true)
        assertFalse(base.showThresholdMarkers)
        assertTrue(withMarkers.showThresholdMarkers)
        assertNotEquals(base, withMarkers)
        assertEquals(withMarkers, ZoneDisplayOptions(showThresholdMarkers = true))
    }

    @Test
    fun customValues_areProperlyAssigned() {
        val options = ZoneDisplayOptions(
            showBackground = false,
            showLeftBar = false,
            showRightBar = false,
            showTextColor = true,
            showGauge = true
        )
        assertFalse(options.showBackground)
        assertFalse(options.showLeftBar)
        assertFalse(options.showRightBar)
        assertTrue(options.showTextColor)
        assertTrue(options.showGauge)
    }

    @Test
    fun copy_updatesTargetPropertiesOnly() {
        val original = ZoneDisplayOptions()
        val modified = original.copy(showRightBar = false, showTextColor = true, showGauge = true)

        assertTrue(modified.showBackground)
        assertTrue(modified.showLeftBar)
        assertFalse(modified.showRightBar)
        assertTrue(modified.showTextColor)
        assertTrue(modified.showGauge)

        // Original remains immutable and unchanged
        assertTrue(original.showBackground)
        assertTrue(original.showLeftBar)
        assertTrue(original.showRightBar)
        assertFalse(original.showTextColor)
        assertFalse(original.showGauge)
    }

    @Test
    fun equalityAndHashCode_respectAllFields() {
        val opt1 = ZoneDisplayOptions(showBackground = true, showLeftBar = true, showRightBar = true, showTextColor = false, showGauge = false)
        val opt2 = ZoneDisplayOptions(showBackground = true, showLeftBar = true, showRightBar = true, showTextColor = false, showGauge = false)
        val opt3 = ZoneDisplayOptions(showBackground = true, showLeftBar = true, showRightBar = true, showTextColor = false, showGauge = true)

        assertEquals(opt1, opt2)
        assertEquals(opt1.hashCode(), opt2.hashCode())
        assertNotEquals(opt1, opt3)
        assertNotEquals(opt1.hashCode(), opt3.hashCode())
    }
}
