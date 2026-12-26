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

import androidx.compose.ui.graphics.Color
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.LinearHistogramBin
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneThresholds
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Behavioral JVM unit tests for the polymorphic [MetricChartSpec] & [MetricChartSpecRegistry]
 * (`REQ-UI-2821.1`, `TST-UI-2821.1`, `ATT-10238`).
 */
class MetricChartSpecRegistryTest {

    private val origin = LatLng(48.52, 9.05)

    private fun defaultContext(
        unit: MyUnits = MyUnits.METRIC,
        paceCeilingMinKm: Float = TuningPreferencesDefaults.DEFAULT_PACE_CEILING_MIN_KM,
        hrThresholds: HeartRateZoneThresholds? = HeartRateZoneThresholds(130, 145, 160, 175),
        powerThresholds: PowerZoneThresholds? = PowerZoneThresholds(150, 200, 250, 300, 350, 450),
        dfaA1T1: Float = 0.75f,
        dfaA1T2: Float = 0.50f,
        isDarkSurface: Boolean = false,
        hasCustomColorOverride: Boolean = false
    ) = MetricChartContext(
        unit = unit,
        paceCeilingMinKm = paceCeilingMinKm,
        hrThresholds = hrThresholds,
        powerThresholds = powerThresholds,
        dfaA1ThresholdT1 = dfaA1T1,
        dfaA1ThresholdT2 = dfaA1T2,
        isDarkSurface = isDarkSurface,
        hasCustomColorOverride = hasCustomColorOverride
    )

    @Test
    @Tst("TST-UI-2821.1")
    fun registry_coversAllTelemetryMetricTypesExhaustivelyWithCorrectCapabilityFlags() {
        val registeredTypes = MetricChartSpecRegistry.allSpecs().map { it.metricType }.toSet()
        assertEquals(TelemetryMetricType.entries.toSet(), registeredTypes)

        for (type in TelemetryMetricType.entries) {
            val spec = MetricChartSpecRegistry.specFor(type)
            assertEquals(type, spec.metricType)
            assertEquals(
                type == TelemetryMetricType.PACE || type == TelemetryMetricType.HRV_DFA_A1,
                spec.isInvertedYAxis
            )
            assertEquals(
                type == TelemetryMetricType.HRV_DFA_A1 || type == TelemetryMetricType.HRV_RMSSD,
                spec.isHrvMetric
            )
            assertEquals(type == TelemetryMetricType.HEART_RATE, spec.supportsFreshModelOverlay)
            assertEquals(
                type == TelemetryMetricType.HEART_RATE || type == TelemetryMetricType.POWER,
                spec.supportsUnzonedNiceTicks
            )
        }
    }

    @Test
    @Tst("TST-UI-2821.1")
    fun computeYAxisBounds_matchesExactDomainFormulasAcrossCoreAndExtendedMetrics() {
        val ctx = defaultContext()

        val (hrMin, hrMax) = MetricChartSpecRegistry.specFor(TelemetryMetricType.HEART_RATE)
            .computeYAxisBounds(listOf(115.0, 172.0), emptyList(), emptyList(), emptyList(), emptyList(), ctx)
        assertEquals(110.0, hrMin, 1e-6)
        assertEquals(177.0, hrMax, 1e-6)

        val (pwrMin, pwrMax) = MetricChartSpecRegistry.specFor(TelemetryMetricType.POWER)
            .computeYAxisBounds(listOf(100.0, 300.0), emptyList(), emptyList(), emptyList(), emptyList(), ctx)
        assertEquals(0.0, pwrMin, 1e-6)
        assertEquals(330.0, pwrMax, 1e-6)

        val (cadMin, cadMax) = MetricChartSpecRegistry.specFor(TelemetryMetricType.CADENCE)
            .computeYAxisBounds(listOf(70.0, 80.0), emptyList(), emptyList(), emptyList(), emptyList(), ctx)
        assertEquals(0.0, cadMin, 1e-6)
        assertEquals(100.0, cadMax, 1e-6)

        val (slopeMin, slopeMax) = MetricChartSpecRegistry.specFor(TelemetryMetricType.SLOPE)
            .computeYAxisBounds(listOf(-4.0, 6.0), emptyList(), emptyList(), emptyList(), emptyList(), ctx)
        assertEquals(-5.0, slopeMin, 1e-6)
        assertEquals(7.0, slopeMax, 1e-6)
        assertEquals(0.0, MetricChartSpecRegistry.specFor(TelemetryMetricType.SLOPE).resolveFillBaselineValue(slopeMin, slopeMax)!!, 1e-6)
        assertNull(MetricChartSpecRegistry.specFor(TelemetryMetricType.SLOPE).resolveFillBaselineValue(1.0, 6.0))

        val (altMin, altMax) = MetricChartSpecRegistry.specFor(TelemetryMetricType.ALTITUDE)
            .computeYAxisBounds(listOf(400.0, 600.0), emptyList(), emptyList(), emptyList(), emptyList(), ctx)
        assertEquals(390.0, altMin, 1e-6)
        assertEquals(610.0, altMax, 1e-6)

        val (wpMin, wpMax) = MetricChartSpecRegistry.specFor(TelemetryMetricType.W_PRIME_BAL)
            .computeYAxisBounds(listOf(5.0, 20.0), emptyList(), emptyList(), emptyList(), emptyList(), ctx)
        assertEquals(0.0, wpMin, 1e-6)
        assertEquals(22.0, wpMax, 1e-6)

        val (spdMin, spdMax) = MetricChartSpecRegistry.specFor(TelemetryMetricType.SPEED)
            .computeYAxisBounds(listOf(10.0, 40.0), emptyList(), emptyList(), emptyList(), emptyList(), ctx)
        assertEquals(0.0, spdMin, 1e-6)
        assertEquals(44.0, spdMax, 1e-6)

        // Pace Metric vs Imperial ceiling clamping
        val (paceMinMetric, paceMaxMetric) = MetricChartSpecRegistry.specFor(TelemetryMetricType.PACE)
            .computeYAxisBounds(listOf(3.0, 6.0), emptyList(), emptyList(), emptyList(), emptyList(), ctx)
        assertEquals(3.0, paceMinMetric, 1e-6) // clamped to 3.0 min/km ceiling
        assertEquals(6.3, paceMaxMetric, 1e-6)

        val imperialCtx = defaultContext(unit = MyUnits.IMPERIAL, paceCeilingMinKm = 3.0f)
        val expectedImpCeiling = 3.0 * (BANALService.METER_PER_MILE / 1000.0)
        val (paceMinImp, paceMaxImp) = MetricChartSpecRegistry.specFor(TelemetryMetricType.PACE)
            .computeYAxisBounds(listOf(4.5, 9.0), emptyList(), emptyList(), emptyList(), emptyList(), imperialCtx)
        assertEquals(expectedImpCeiling, paceMinImp, 1e-4)
        assertEquals(9.45, paceMaxImp, 1e-4)

        // HRV_DFA_A1 fixed outlier-resilient bounds
        val (dfaMin, dfaMax) = MetricChartSpecRegistry.specFor(TelemetryMetricType.HRV_DFA_A1)
            .computeYAxisBounds(listOf(0.5, 1.1), emptyList(), emptyList(), emptyList(), emptyList(), ctx)
        assertEquals(0.2, dfaMin, 1e-6)
        assertEquals(1.4, dfaMax, 1e-6)
    }

    @Test
    @Tst("TST-UI-2821.1")
    fun hrvRmssdSpec_excludesHighArtifactSamplesAndPreservesOverlays() {
        val ctx = defaultContext()
        val spec = MetricChartSpecRegistry.specFor(TelemetryMetricType.HRV_RMSSD)
        val pts = listOf(
            PathPoint(distance = 0.0, latLng = origin, timeSec = 0L, hrvRmssd = 25.0, hrvArtifactRate = 1.0),
            PathPoint(distance = 100.0, latLng = origin, timeSec = 30L, hrvRmssd = 32.0, hrvArtifactRate = 2.0),
            PathPoint(distance = 200.0, latLng = origin, timeSec = 60L, hrvRmssd = 280.0, hrvArtifactRate = 12.0)
        )
        val raw = listOf<Double?>(25.0, 32.0, 280.0)
        val valid = listOf(25.0, 32.0, 280.0)
        val (cleanMin, cleanMax) = spec.computeYAxisBounds(valid, pts, raw, valid, emptyList(), ctx)
        assertEquals(0.0, cleanMin, 1e-6)
        assertEquals(40.0, cleanMax, 1e-6) // 32 * 1.15 = 36.8 -> rounded up to 40 (280 artifact excluded!)

        val overlay = listOf(
            TelemetrySourceSeries(
                metricType = TelemetryMetricType.HRV_RMSSD,
                sourceName = "Backup HR",
                columnName = "hrv_backup",
                points = listOf(TelemetrySourcePoint(100.0, 30L, 65.0)),
                meanValue = 65.0
            )
        )
        val (_, withOverlayMax) = spec.computeYAxisBounds(valid + 65.0, pts, raw, valid, overlay, ctx)
        assertEquals(80.0, withOverlayMax, 1e-6) // overlay 65 * 1.15 = 74.75 -> 80
    }

    @Test
    @Tst("TST-UI-2821.1")
    fun zoneBandsThresholdDashesAndCanonicalPalette_preservedAcrossThemes() {
        val lightCtx = defaultContext(isDarkSurface = false)
        val darkCtx = defaultContext(isDarkSurface = true)

        val hrSpec = MetricChartSpecRegistry.specFor(TelemetryMetricType.HEART_RATE)
        assertTrue(hrSpec.hasConfiguredZones(lightCtx))
        assertFalse(hrSpec.hasConfiguredZones(defaultContext(hrThresholds = null)))
        val hrBandsLight = hrSpec.computeZoneBands(100.0, 190.0, lightCtx)
        val hrBandsDark = hrSpec.computeZoneBands(100.0, 190.0, darkCtx)
        assertEquals(5, hrBandsLight.size)
        assertEquals(hrBandsLight, hrBandsDark)
        assertEquals(TTColor.Zone1, hrBandsLight[0].color)
        assertEquals(TTColor.Zone2, hrBandsLight[1].color)
        assertEquals(listOf(130.0, 145.0, 160.0, 175.0), hrSpec.computeThresholdDashes(100.0, 190.0, lightCtx))

        val pwrSpec = MetricChartSpecRegistry.specFor(TelemetryMetricType.POWER)
        val pwrBands = pwrSpec.computeZoneBands(0.0, 500.0, lightCtx)
        assertEquals(7, pwrBands.size)
        for (z in 1..6) {
            assertEquals("Canonical Z$z must match verbatim", TelemetryZoneMath.ZONE_COLORS[z - 1], pwrBands[z - 1].color)
        }
        assertEquals(listOf(150.0, 200.0, 250.0, 300.0, 350.0, 450.0), pwrSpec.computeThresholdDashes(0.0, 500.0, lightCtx))

        val dfaSpec = MetricChartSpecRegistry.specFor(TelemetryMetricType.HRV_DFA_A1)
        assertEquals(3, dfaSpec.computeZoneBands(0.2, 1.4, lightCtx).size)
        assertEquals(listOf(0.5, 0.75), dfaSpec.computeThresholdDashes(0.2, 1.4, lightCtx))
    }

    @Test
    @Tst("TST-UI-2821.1")
    fun recolorMarginalHistogramBins_respectsFormBandsAndCustomColorOverride() {
        val accent = Color(0xFF123456)
        val bins = listOf(
            LinearHistogramBin(0, 6.0, 7.0, 60L, 50f, accent),
            LinearHistogramBin(1, 10.5, 11.5, 60L, 50f, accent)
        )
        val voSpec = MetricChartSpecRegistry.specFor(TelemetryMetricType.VERTICAL_OSCILLATION)
        val recolored = voSpec.recolorMarginalHistogramBins(bins, defaultContext(hasCustomColorOverride = false))
        assertNotEquals(accent, recolored[0].color)
        assertNotEquals(recolored[0].color, recolored[1].color)

        val preserved = voSpec.recolorMarginalHistogramBins(bins, defaultContext(hasCustomColorOverride = true))
        assertEquals(accent, preserved[0].color)
        assertEquals(accent, preserved[1].color)

        val dfaBins = listOf(
            LinearHistogramBin(0, 0.3, 0.4, 60L, 50f, accent),
            LinearHistogramBin(1, 0.9, 1.0, 60L, 50f, accent)
        )
        val dfaRecolored = MetricChartSpecRegistry.specFor(TelemetryMetricType.HRV_DFA_A1)
            .recolorMarginalHistogramBins(dfaBins, defaultContext())
        assertEquals(TTColor.Zone4, dfaRecolored[0].color)
        assertEquals(TTColor.Zone2, dfaRecolored[1].color)
    }

    @Test
    @Tst("TST-UI-2821.1")
    fun computeFallbackReferenceLines_handlesUnzonedNiceTicksSlopeZeroAndTemperatureFreezing() {
        val metricCtx = defaultContext(unit = MyUnits.METRIC, hrThresholds = null)
        val imperialCtx = defaultContext(unit = MyUnits.IMPERIAL)

        val hrLines = MetricChartSpecRegistry.specFor(TelemetryMetricType.HEART_RATE)
            .computeFallbackReferenceLines(100.0, 180.0, listOf(120.0, 140.0, 160.0), metricCtx)
        assertEquals(listOf(120.0, 140.0, 160.0), hrLines.map { it.value })
        assertTrue(hrLines.all { it.alpha == 0.25f })

        val slopeSpec = MetricChartSpecRegistry.specFor(TelemetryMetricType.SLOPE)
        val slopeZero = slopeSpec.computeFallbackReferenceLines(-3.0, 5.0, emptyList(), metricCtx)
        assertEquals(listOf(MetricReferenceLine(0.0, 0.5f)), slopeZero)
        assertTrue(slopeSpec.computeFallbackReferenceLines(1.0, 5.0, emptyList(), metricCtx).isEmpty())

        val tempSpec = MetricChartSpecRegistry.specFor(TelemetryMetricType.TEMPERATURE)
        assertEquals(
            listOf(MetricReferenceLine(0.0, 0.45f)),
            tempSpec.computeFallbackReferenceLines(-5.0, 10.0, emptyList(), metricCtx)
        )
        assertEquals(
            listOf(MetricReferenceLine(32.0, 0.45f)),
            tempSpec.computeFallbackReferenceLines(20.0, 50.0, emptyList(), imperialCtx)
        )
        assertTrue(tempSpec.computeFallbackReferenceLines(5.0, 20.0, emptyList(), metricCtx).isEmpty())
    }
}
