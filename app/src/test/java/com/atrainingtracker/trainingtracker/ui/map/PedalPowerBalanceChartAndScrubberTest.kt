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

package com.atrainingtracker.trainingtracker.ui.map

import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.formater.PaceFormatter
import com.atrainingtracker.banalservice.sensor.formater.SpeedFormatter
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.settings.TelemetryGraphColorPreferences
import com.atrainingtracker.trainingtracker.testing.Tst
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/**
 * Pure-JVM unit tests for `PEDAL_POWER_BALANCE` chart math (`50/50` reference line, symmetric
 * Y-axis bounds, 3-tier symmetry bands), series extraction with coasting guard, and Full-Screen
 * Map Scrubber availability & readout formatting (`REQ-REV-030.3`, `TST-REV-030.3`, `ATT-10993`).
 */
class PedalPowerBalanceChartAndScrubberTest {

    private val cyclingPathWithBalance = listOf(
        PathPoint(0.0, LatLng(48.13, 11.57), altitude = 520.0, timeSec = 0L, power = 210, pedalPowerBalancePct = 52.0),
        PathPoint(100.0, LatLng(48.14, 11.58), altitude = 525.0, timeSec = 12L, power = 0, pedalPowerBalancePct = 50.0),
        PathPoint(200.0, LatLng(48.15, 11.59), altitude = 530.0, timeSec = 24L, power = 245, pedalPowerBalancePct = 54.0),
        PathPoint(300.0, LatLng(48.16, 11.60), altitude = 528.0, timeSec = 36L, power = 230, pedalPowerBalancePct = 49.0)
    )

    private val cyclingPathWithoutBalance = listOf(
        PathPoint(0.0, LatLng(48.13, 11.57), altitude = 520.0, timeSec = 0L, power = 210),
        PathPoint(100.0, LatLng(48.14, 11.58), altitude = 525.0, timeSec = 12L, power = 235)
    )

    @Test
    @Tst("TST-REV-030.3")
    fun chartSeriesMapping_coastingGuardAndReferenceLine5050() {
        assertTrue(TelemetryMetricUtils.hasPedalPowerBalanceData(cyclingPathWithBalance))
        assertFalse(TelemetryMetricUtils.hasPedalPowerBalanceData(cyclingPathWithoutBalance))

        // Coasting point (power == 0) must extract null so 50% coasting is excluded
        assertEquals(
            52.0,
            TelemetryMetricUtils.extractMetricValue(
                cyclingPathWithBalance[0],
                TelemetryMetricType.PEDAL_POWER_BALANCE,
                MyUnits.METRIC
            )!!,
            1e-6
        )
        assertNull(
            TelemetryMetricUtils.extractMetricValue(
                cyclingPathWithBalance[1],
                TelemetryMetricType.PEDAL_POWER_BALANCE,
                MyUnits.METRIC
            )
        )

        // Workout average excludes coasting 50.0 => mean(52, 54, 49) = 51.666...
        val avg = TelemetryMetricUtils.computeWorkoutAverage(
            cyclingPathWithBalance,
            TelemetryMetricType.PEDAL_POWER_BALANCE
        )
        assertNotNull(avg)
        assertEquals((52.0 + 54.0 + 49.0) / 3.0, avg!!, 1e-6)

        // Chart spec provides symmetric bounds around 50.0, 50/50 reference dash, and symmetry bands
        val spec = MetricChartSpecRegistry.specFor(TelemetryMetricType.PEDAL_POWER_BALANCE)
        assertEquals(TelemetryMetricType.PEDAL_POWER_BALANCE, spec.metricType)
        assertTrue(spec.supportsIntermediateAxisLabels)
        val (minY, maxY) = PedalPowerBalanceChartMath.calculateYAxisBounds(listOf(49.0, 52.0, 54.0))
        assertEquals(50.0, (minY + maxY) / 2.0, 1e-6)
        assertTrue(minY <= 45.0 && maxY >= 55.0)
        assertEquals(listOf(50.0), PedalPowerBalanceChartMath.calculateThresholdDashes(minY, maxY))
        val bands = PedalPowerBalanceChartMath.calculateSymmetryBands(minY, maxY, isDarkTheme = false)
        assertTrue("Expected optimal/mild symmetry bands", bands.size >= 3)

        // Y-axis compact split & scrub pair formatting
        assertEquals("50/50", TelemetryMetricUtils.formatYAxisValue(50.0, TelemetryMetricType.PEDAL_POWER_BALANCE))
        assertEquals(
            "48% L / 52% R",
            TelemetryMetricUtils.formatValue(
                value = 52.0,
                metricType = TelemetryMetricType.PEDAL_POWER_BALANCE,
                unit = MyUnits.METRIC,
                speedFormatter = SpeedFormatter(),
                paceFormatter = PaceFormatter(),
                locale = Locale.US
            )
        )
    }

    @Test
    @Tst("TST-REV-030.3")
    fun chartKindsAndScrubberMetric_presentWhenRecordedAndHiddenWhenAbsent() {
        val availableKinds = availableTelemetryChartKinds(cyclingPathWithBalance, enableCriticalPowerModel = false)
        assertTrue(TelemetryChartKind.PEDAL_POWER_BALANCE in availableKinds)
        assertEquals(
            availableKinds.indexOf(TelemetryChartKind.POWER) + 1,
            availableKinds.indexOf(TelemetryChartKind.PEDAL_POWER_BALANCE)
        )

        val missingKinds = availableTelemetryChartKinds(cyclingPathWithoutBalance, enableCriticalPowerModel = false)
        assertFalse(TelemetryChartKind.PEDAL_POWER_BALANCE in missingKinds)

        val availableScrubber = resolveAvailableScrubberMetrics(cyclingPathWithBalance)
        assertTrue(FullScreenScrubberMetric.PEDAL_POWER_BALANCE in availableScrubber)
        assertEquals(
            TelemetryMetricType.PEDAL_POWER_BALANCE,
            FullScreenScrubberMetric.PEDAL_POWER_BALANCE.toTelemetryMetricType(BSportType.BIKE)
        )
        assertFalse(
            FullScreenScrubberMetric.PEDAL_POWER_BALANCE in resolveAvailableScrubberMetrics(cyclingPathWithoutBalance)
        )

        // Active pedaling point readout
        val activeReadout = formatFullScreenScrubReadout(
            point = cyclingPathWithBalance[0],
            selectedMetric = FullScreenScrubberMetric.PEDAL_POWER_BALANCE,
            bSportType = BSportType.BIKE,
            unit = MyUnits.METRIC,
            locale = Locale.US
        )
        assertEquals("48% L / 52% R", activeReadout.selectedMetricText)

        // Coasting point (power == 0) readout renders "--"
        val coastingReadout = formatFullScreenScrubReadout(
            point = cyclingPathWithBalance[1],
            selectedMetric = FullScreenScrubberMetric.PEDAL_POWER_BALANCE,
            bSportType = BSportType.BIKE,
            unit = MyUnits.METRIC,
            locale = Locale.US,
            hasPowerChannel = true
        )
        assertEquals("--", coastingReadout.selectedMetricText)

        // Null-power coasting point inside a power-bearing ride also extracts null & renders "--"
        val nullPowerCoastingPoint = PathPoint(
            150.0, LatLng(48.145, 11.585), altitude = 526.0, timeSec = 18L, power = null, pedalPowerBalancePct = 50.0
        )
        assertNull(
            TelemetryMetricUtils.extractMetricValue(
                nullPowerCoastingPoint,
                TelemetryMetricType.PEDAL_POWER_BALANCE,
                MyUnits.METRIC,
                hasPowerChannel = true
            )
        )
        val nullPowerReadout = formatFullScreenScrubReadout(
            point = nullPowerCoastingPoint,
            selectedMetric = FullScreenScrubberMetric.PEDAL_POWER_BALANCE,
            bSportType = BSportType.BIKE,
            unit = MyUnits.METRIC,
            locale = Locale.US,
            hasPowerChannel = true
        )
        assertEquals("--", nullPowerReadout.selectedMetricText)

        // Color preference key is wired cleanly
        assertEquals(
            "${TelemetryGraphColorPreferences.KEY_PREFIX}PEDAL_POWER_BALANCE",
            TelemetryGraphColorPreferences.preferenceKey(TelemetryMetricType.PEDAL_POWER_BALANCE)
        )
    }
}
