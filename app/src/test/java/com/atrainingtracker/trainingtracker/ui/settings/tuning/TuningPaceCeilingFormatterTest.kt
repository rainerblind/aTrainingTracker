/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.atrainingtracker.trainingtracker.ui.settings.tuning

import android.content.res.Configuration
import android.os.LocaleList
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.settings.AppLanguageSettingsHelper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

/**
 * Unit tests for [TuningPaceCeilingFormatter] bounds/NaN/overflow safety and
 * [AppLanguageSettingsHelper.resolvePrimaryLocale] empty-LocaleList fallback
 * (`REQ-SET-157.4`, `TST-SET-157.4`, `ATT-10254`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TuningPaceCeilingFormatterTest {

    private lateinit var previousLocale: Locale

    @Before
    fun setUp() {
        previousLocale = Locale.getDefault()
        Locale.setDefault(Locale.US)
    }

    @After
    fun tearDown() {
        Locale.setDefault(previousLocale)
    }

    @Test
    @Tst("TST-SET-157.4")
    fun formatPaceCeiling_handlesNaNInfinityOverflowAndNegativeWithoutThrowing_tstSet157_4() {
        val invalidInputs = listOf(
            Float.NaN,
            Float.POSITIVE_INFINITY,
            Float.NEGATIVE_INFINITY,
            Float.MAX_VALUE,
            -0.01f,
            -1.5f,
            -100f
        )

        for (value in invalidInputs) {
            val metric = TuningPaceCeilingFormatter.formatPaceCeiling(value, isMetric = true)
            val imperial = TuningPaceCeilingFormatter.formatPaceCeiling(value, isMetric = false)
            assertEquals("Expected metric fallback for $value", "-- min/km", metric)
            assertEquals("Expected imperial fallback for $value", "-- min/mi", imperial)
            assertFalse("Metric output must not contain malformed negative minutes: $metric", metric.contains(":-"))
            assertFalse("Imperial output must not contain malformed negative minutes: $imperial", imperial.contains(":-"))
        }

        // Valid zero and standard paces remain intact
        assertEquals("0:00 min/km", TuningPaceCeilingFormatter.formatPaceCeiling(0f, isMetric = true))
        assertEquals("0:00 min/mi", TuningPaceCeilingFormatter.formatPaceCeiling(0f, isMetric = false))
        assertEquals("3:00 min/km", TuningPaceCeilingFormatter.formatPaceCeiling(3.0f, isMetric = true))
        assertEquals("4:50 min/mi", TuningPaceCeilingFormatter.formatPaceCeiling(3.0f, isMetric = false))
    }

    @Test
    @Tst("TST-SET-157.4")
    fun resolvePrimaryLocale_fallsBackToDefaultOnEmptyLocaleListAndReturnsFirstWhenPresent_tstSet157_4() {
        Locale.setDefault(Locale.GERMANY)
        val emptyConfig = Configuration().apply {
            setLocales(LocaleList.getEmptyLocaleList())
        }
        assertEquals(Locale.GERMANY, AppLanguageSettingsHelper.resolvePrimaryLocale(emptyConfig))

        val frenchConfig = Configuration().apply {
            setLocales(LocaleList(Locale.FRANCE, Locale.US))
        }
        assertEquals(Locale.FRANCE, AppLanguageSettingsHelper.resolvePrimaryLocale(frenchConfig))
    }
}
