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

package com.atrainingtracker.trainingtracker.ui.segments

import com.atrainingtracker.testing.LocalizationTestCache
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Localization parity and correctness test for live segment details across all 9 supported locales
 * (REQ-UI-379, TST-UI-342, Rule 29).
 */
class SegmentLiveDetailsLocalizationTest {

    @Tst("TST-UI-342", "TST-UI-2815")
    @Test
    fun testPastFinishString_existsAndHasSpecifierInAllNineLocales() {
        for (locale in LocalizationTestCache.LOCALES) {
            val value = LocalizationTestCache.getStrings(locale)["segment_status_past_finish"]
            assertTrue("segment_status_past_finish must exist and not be empty in $locale", !value.isNullOrBlank())
            assertTrue(
                "segment_status_past_finish in $locale must contain %1\$s placeholder, got: '$value'",
                value!!.contains("%1\$s")
            )
        }
    }

    @Test
    fun testPrDeltaString_existsAndHasSpecifierInAllNineLocales() {
        for (locale in LocalizationTestCache.LOCALES) {
            val value = LocalizationTestCache.getStrings(locale)["segment_status_pr_delta"]
            assertTrue("segment_status_pr_delta must exist and not be empty in $locale", !value.isNullOrBlank())
            assertTrue(
                "segment_status_pr_delta in $locale must contain %1\$s placeholder, got: '$value'",
                value!!.contains("%1\$s")
            )
        }
    }

    @Test
    fun testSegmentOffset_japaneseMistranslationFixed() {
        val value = LocalizationTestCache.getStrings("values-ja")["segment_status_offset"]
        assertTrue("segment_status_offset must exist in values-ja", !value.isNullOrBlank())
        assertFalse(
            "values-ja segment_status_offset must NOT use misleading 'タイム差' (time difference)",
            value!!.contains("タイム差")
        )
        assertTrue(
            "values-ja segment_status_offset must use accurate lateral course offset term 'コースずれ', got: '$value'",
            value.contains("コースずれ")
        )
    }

    @Test
    fun testSegmentOffset_refinedAcrossAllLocales() {
        for (locale in LocalizationTestCache.LOCALES) {
            val value = LocalizationTestCache.getStrings(locale)["segment_status_offset"]
            assertTrue("segment_status_offset must exist in $locale", !value.isNullOrBlank())
            assertTrue(
                "segment_status_offset in $locale must contain %1\$s placeholder",
                value!!.contains("%1\$s")
            )
        }
    }
}
