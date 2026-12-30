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

package com.atrainingtracker.trainingtracker.database

import android.content.Context
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.sensor.formater.DistanceFormatter
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.database.hrv.CalibrationProgressState
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessCalculator
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessResult
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.util.Locale

/**
 * Verifies pure-JVM decoupling of [ExtremaType], canonical distance delegation in [WorkoutAutoNamingHelper],
 * and absence of hardcoded English display strings in [HrvReadinessCalculator] / [HrvReadinessResult]
 * (`REQ-DAT-055.4`, `TST-DAT-055.3`, `ATT-10139`).
 */
class ExtremaTypeAndNamingDecouplingTest {

    @Test
    @Tst("TST-DAT-055.3")
    fun extremaType_toStringReturnsEnumNameWithoutTrainingApplication_andDisplayNameUsesContext() {
        for (type in ExtremaType.values()) {
            assertEquals("ExtremaType.toString() must return enum name without global context", type.name, type.toString())
        }
        assertEquals(R.string.max, ExtremaType.MAX.nameId)
        assertEquals(R.string.min, ExtremaType.MIN.nameId)

        val mockContext = mockk<Context>()
        every { mockContext.getString(R.string.max) } returns "Maximum"
        assertEquals("Maximum", ExtremaType.MAX.getDisplayName(mockContext))
    }

    @Test
    @Tst("TST-DAT-055.3")
    fun workoutAutoNamingHelper_formatSessionDistance_matchesDistanceFormatterAcrossMetricImperialAndLocales() {
        val mockContext = mockk<Context>(relaxed = true)
        val distances = listOf(450.0, 999.0, 1_000.0, 10_420.0, 42_195.0)
        val units = listOf(MyUnits.METRIC, MyUnits.IMPERIAL)
        val originalLocale = Locale.getDefault()
        try {
            for (locale in listOf(Locale.US, Locale.GERMANY)) {
                Locale.setDefault(locale)
                for (distance in distances) {
                    for (unit in units) {
                        val expected = DistanceFormatter.formatSessionDistance(distance, unit, locale)
                        val actual = WorkoutAutoNamingHelper.formatSessionDistance(mockContext, distance, unit)
                        assertEquals(
                            "Mismatch for distance=$distance unit=${unit.name} locale=$locale",
                            expected,
                            actual,
                        )
                    }
                }
            }
            assertEquals("10.4 km", DistanceFormatter.formatSessionDistance(10_420.0, MyUnits.METRIC, Locale.US))
            assertEquals("10,4 km", DistanceFormatter.formatSessionDistance(10_420.0, MyUnits.METRIC, Locale.GERMANY))
        } finally {
            Locale.setDefault(originalLocale)
        }
    }

    @Test
    @Tst("TST-DAT-055.3")
    fun hrvReadinessResult_exposesStructuredCalibrationStateWithoutHardcodedEnglishMessage() {
        val declaredFieldNames = HrvReadinessResult::class.java.declaredFields.map { it.name }.toSet()
        assertFalse(
            "HrvReadinessResult must not carry hardcoded English calibrationProgressMessage field",
            "calibrationProgressMessage" in declaredFieldNames,
        )

        val entries = (1..3).map { day ->
            HrvReadinessEntry(
                dateIso = String.format(Locale.US, "2026-12-%02d", 26 + day),
                timestampMs = day * 86_400_000L,
                timezoneId = "UTC",
                posture = HrvPosture.SUPINE,
                rmssdMs = 55.0 + day,
                lnRmssd = kotlin.math.ln(55.0 + day),
                restingHrBpm = 52,
                durationSec = 180,
                artifactRatePct = 1.0,
                isPrimaryForDay = true,
            )
        }
        val result = HrvReadinessCalculator.calculateReadiness("2026-12-29", HrvPosture.SUPINE, entries)
        assertEquals(3, result.calibrationDaysCount)
        assertEquals(CalibrationProgressState.BASELINE_60D, result.calibrationState)
    }
}
