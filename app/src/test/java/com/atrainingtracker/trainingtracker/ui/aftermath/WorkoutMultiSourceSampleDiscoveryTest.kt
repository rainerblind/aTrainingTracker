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

package com.atrainingtracker.trainingtracker.ui.aftermath

import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.testutil.MockCursorFactory
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.TelemetryMetricType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests for single-source attribution vs. multi-source overlay discovery in
 * [WorkoutMultiSourceSampleDiscovery] (`REQ-PER-044.6`, `TST-PER-052.6`, `ATT-10484`).
 */
class WorkoutMultiSourceSampleDiscoveryTest {

    @Test
    @Tst("TST-PER-052.6")
    fun resolveSingleSourceName_zeroNamedSources_returnsNullAndIgnoresNetworkSuffix() {
        val legacyColumns = listOf(
            SensorType.TIME_ACTIVE.name,
            SensorType.HR.name,
            SensorType.GROUND_CONTACT_BALANCE.name,
            SensorType.STEP_LENGTH.name,
            "${SensorType.SPEED_mps.name}_network",
            "${SensorType.ALTITUDE.name}_network"
        )

        assertNull(WorkoutMultiSourceSampleDiscovery.resolveSingleSourceName(legacyColumns, SensorType.HR))
        assertNull(
            WorkoutMultiSourceSampleDiscovery.resolveSingleSourceName(legacyColumns, SensorType.GROUND_CONTACT_BALANCE)
        )
        assertNull(WorkoutMultiSourceSampleDiscovery.resolveSingleSourceName(legacyColumns, SensorType.SPEED_mps))
        assertTrue(WorkoutMultiSourceSampleDiscovery.discoverSingleSourceNames(legacyColumns).isEmpty())
        assertTrue(WorkoutMultiSourceSampleDiscovery.discoverMultiSourceOverlayColumns(legacyColumns).isEmpty())
    }

    @Test
    @Tst("TST-PER-052.6")
    fun resolveSingleSourceName_oneParenthesizedOrTechnicalSuffixSource_returnsNormalizedDisplayName() {
        val columns = listOf(
            SensorType.GROUND_CONTACT_BALANCE.name,
            "${SensorType.GROUND_CONTACT_BALANCE.name} (Polar H10)",
            SensorType.STEP_LENGTH.name,
            "${SensorType.STEP_LENGTH.name}_att_fused",
            SensorType.VERTICAL_RATIO.name,
            "${SensorType.VERTICAL_RATIO.name}_att_fused",
            SensorType.SPEED_mps.name,
            "${SensorType.SPEED_mps.name}_gps",
            SensorType.ALTITUDE.name,
            "${SensorType.ALTITUDE.name} (att_fused_altitude_slope)",
            SensorType.SLOPE.name,
            "${SensorType.SLOPE.name} (Topografische Höhe (DEM))",
            SensorType.HR.name,
            "${SensorType.HR.name} (Run Pod 1)"
        )

        assertEquals(
            "Polar H10",
            WorkoutMultiSourceSampleDiscovery.resolveSingleSourceName(columns, SensorType.GROUND_CONTACT_BALANCE)
        )
        assertEquals(
            "ATT Fused",
            WorkoutMultiSourceSampleDiscovery.resolveSingleSourceName(columns, SensorType.STEP_LENGTH)
        )
        assertEquals(
            "ATT Fused",
            WorkoutMultiSourceSampleDiscovery.resolveSingleSourceName(columns, SensorType.VERTICAL_RATIO)
        )
        assertEquals(
            "GPS",
            WorkoutMultiSourceSampleDiscovery.resolveSingleSourceName(columns, SensorType.SPEED_mps)
        )
        assertEquals(
            "ATT Fused (Alt/Slope)",
            WorkoutMultiSourceSampleDiscovery.resolveSingleSourceName(columns, SensorType.ALTITUDE)
        )
        assertEquals(
            "Topografische Höhe (DEM)",
            WorkoutMultiSourceSampleDiscovery.resolveSingleSourceName(columns, SensorType.SLOPE)
        )
        assertEquals(
            "Run Pod 1",
            WorkoutMultiSourceSampleDiscovery.resolveSingleSourceName(columns, SensorType.HR)
        )

        val singleMap = WorkoutMultiSourceSampleDiscovery.discoverSingleSourceNames(columns)
        assertEquals("Polar H10", singleMap[TelemetryMetricType.GROUND_CONTACT_BALANCE])
        assertEquals("ATT Fused", singleMap[TelemetryMetricType.STEP_LENGTH])
        assertEquals("ATT Fused", singleMap[TelemetryMetricType.VERTICAL_RATIO])
        assertEquals("GPS", singleMap[TelemetryMetricType.SPEED])
        assertEquals("ATT Fused (Alt/Slope)", singleMap[TelemetryMetricType.ALTITUDE])
        assertEquals("Topografische Höhe (DEM)", singleMap[TelemetryMetricType.SLOPE])
        assertEquals("Run Pod 1", singleMap[TelemetryMetricType.HEART_RATE])
        assertTrue(WorkoutMultiSourceSampleDiscovery.discoverMultiSourceOverlayColumns(columns).isEmpty())
    }

    @Test
    @Tst("TST-PER-052.6")
    fun mixedSchema_partitionsZeroOneAndMultiSourceMetricsCleanly() {
        val columns = listOf(
            // 0 named sources (canonical only)
            SensorType.CADENCE.name,
            // 1 named source (parenthesized & technical suffix)
            SensorType.GROUND_CONTACT_BALANCE.name,
            "${SensorType.GROUND_CONTACT_BALANCE.name} (Polar H10)",
            SensorType.STEP_LENGTH.name,
            "${SensorType.STEP_LENGTH.name}_att_fused",
            // 2 named sources (multi-source overlay)
            SensorType.GROUND_CONTACT_TIME.name,
            "${SensorType.GROUND_CONTACT_TIME.name} (Polar H10)",
            "${SensorType.GROUND_CONTACT_TIME.name}_att_fused",
            // 2 named sources for POWER
            SensorType.POWER.name,
            "${SensorType.POWER.name} (Assioma Duo)",
            "${SensorType.POWER.name} (KICKR v5.0)"
        )

        val singleNames = WorkoutMultiSourceSampleDiscovery.discoverSingleSourceNames(columns)
        val multiOverlays = WorkoutMultiSourceSampleDiscovery.discoverMultiSourceOverlayColumns(columns)

        assertFalse(singleNames.containsKey(TelemetryMetricType.CADENCE))
        assertEquals("Polar H10", singleNames[TelemetryMetricType.GROUND_CONTACT_BALANCE])
        assertEquals("ATT Fused", singleNames[TelemetryMetricType.STEP_LENGTH])
        assertFalse(singleNames.containsKey(TelemetryMetricType.GROUND_CONTACT_TIME))
        assertFalse(singleNames.containsKey(TelemetryMetricType.POWER))

        assertEquals(2, multiOverlays[TelemetryMetricType.GROUND_CONTACT_TIME]?.size)
        assertEquals(2, multiOverlays[TelemetryMetricType.POWER]?.size)
        assertFalse(multiOverlays.containsKey(TelemetryMetricType.GROUND_CONTACT_BALANCE))
        assertFalse(multiOverlays.containsKey(TelemetryMetricType.STEP_LENGTH))
    }

    @Test
    @Tst("TST-PER-052.6")
    fun resolveSingleSourceNames_promotesSoleActiveSourceWhenSecondOverlayColumnHasNoValidSamples() {
        val columns = listOf(
            "${SensorType.HR.name} (Polar H10)",
            "${SensorType.HR.name} (Garmin Watch)",
            "${SensorType.GROUND_CONTACT_BALANCE.name} (Polar H10)"
        )
        val cursor = MockCursorFactory.create(
            columns,
            listOf(
                listOf(148.0, null, 50.4),
                listOf(152.0, 0.0, 50.1)
            )
        )
        val colIndexMap = WorkoutMultiSourceSampleDiscovery.buildColumnIndexMap(cursor)
        val overlayColumns = WorkoutMultiSourceSampleDiscovery.discoverMultiSourceOverlayColumns(columns)
        val accumulators = WorkoutMultiSourceSampleDiscovery.createOverlayAccumulators(overlayColumns, colIndexMap)

        var idx = 0L
        while (cursor.moveToNext()) {
            accumulators.forEach { it.record(cursor, idx * 10.0, idx) }
            idx++
        }

        val grouped = WorkoutMultiSourceSampleDiscovery.buildOverlaySeriesByMetric(accumulators)
        val multiOverlays = WorkoutMultiSourceSampleDiscovery.selectMultiSourceOverlays(grouped)
        val singleNames = WorkoutMultiSourceSampleDiscovery.resolveSingleSourceNames(columns, grouped)

        assertTrue("HR with only 1 active source must not emit multi-source overlay", multiOverlays.isEmpty())
        assertEquals("Polar H10", singleNames[TelemetryMetricType.HEART_RATE])
        assertEquals("Polar H10", singleNames[TelemetryMetricType.GROUND_CONTACT_BALANCE])
    }

    @Test
    @Tst("TST-PER-052.6")
    fun hrvDfaA1AndRmssd_coverZeroOneMultiAndSingleActiveFallback() {
        // AC #3: Canonical-only HRV columns -> 0 named sources, no fabricated attribution
        val canonicalOnly = listOf(
            SensorType.TIME_ACTIVE.name,
            SensorType.HRV_DFA_A1.name,
            SensorType.HRV_RMSSD.name
        )
        assertNull(WorkoutMultiSourceSampleDiscovery.resolveSingleSourceName(canonicalOnly, SensorType.HRV_DFA_A1))
        assertNull(WorkoutMultiSourceSampleDiscovery.resolveSingleSourceName(canonicalOnly, SensorType.HRV_RMSSD))
        assertTrue(WorkoutMultiSourceSampleDiscovery.discoverSingleSourceNames(canonicalOnly).isEmpty())
        assertTrue(WorkoutMultiSourceSampleDiscovery.discoverMultiSourceOverlayColumns(canonicalOnly).isEmpty())

        // AC #1: Single named source per HRV metric -> resolved display name
        val singleHrvCols = listOf(
            SensorType.HRV_DFA_A1.name,
            "${SensorType.HRV_DFA_A1.name} (Polar H10)",
            SensorType.HRV_RMSSD.name,
            "${SensorType.HRV_RMSSD.name} (Polar H10)"
        )
        val singleNames = WorkoutMultiSourceSampleDiscovery.discoverSingleSourceNames(singleHrvCols)
        assertEquals("Polar H10", singleNames[TelemetryMetricType.HRV_DFA_A1])
        assertEquals("Polar H10", singleNames[TelemetryMetricType.HRV_RMSSD])
        assertTrue(WorkoutMultiSourceSampleDiscovery.discoverMultiSourceOverlayColumns(singleHrvCols).isEmpty())

        // AC #2 & fallback: 2 named HRV sources -> overlay discovery for DFA a1, 1-active fallback for rMSSD
        val dualHrvCols = listOf(
            "${SensorType.HRV_DFA_A1.name} (Polar H10)",
            "${SensorType.HRV_DFA_A1.name} (Polar Verity Sense)",
            "${SensorType.HRV_RMSSD.name} (Polar H10)",
            "${SensorType.HRV_RMSSD.name} (Polar Verity Sense)"
        )
        val overlayCols = WorkoutMultiSourceSampleDiscovery.discoverMultiSourceOverlayColumns(dualHrvCols)
        assertEquals(2, overlayCols[TelemetryMetricType.HRV_DFA_A1]?.size)
        assertEquals(2, overlayCols[TelemetryMetricType.HRV_RMSSD]?.size)

        val cursor = MockCursorFactory.create(
            dualHrvCols,
            listOf(
                listOf(0.82, 0.85, 44.0, null),
                listOf(0.76, 0.79, 46.0, 0.0)
            )
        )
        val colIndexMap = WorkoutMultiSourceSampleDiscovery.buildColumnIndexMap(cursor)
        val accumulators = WorkoutMultiSourceSampleDiscovery.createOverlayAccumulators(overlayCols, colIndexMap)
        var idx = 0L
        while (cursor.moveToNext()) {
            accumulators.forEach { it.record(cursor, idx * 10.0, idx) }
            idx++
        }

        val grouped = WorkoutMultiSourceSampleDiscovery.buildOverlaySeriesByMetric(accumulators)
        val multiOverlays = WorkoutMultiSourceSampleDiscovery.selectMultiSourceOverlays(grouped)
        val resolvedSingle = WorkoutMultiSourceSampleDiscovery.resolveSingleSourceNames(dualHrvCols, grouped)

        assertEquals(2, multiOverlays[TelemetryMetricType.HRV_DFA_A1]?.size)
        assertFalse(multiOverlays.containsKey(TelemetryMetricType.HRV_RMSSD))
        assertFalse(resolvedSingle.containsKey(TelemetryMetricType.HRV_DFA_A1))
        assertEquals("Polar H10", resolvedSingle[TelemetryMetricType.HRV_RMSSD])
    }

    @Test
    @Tst("TST-PER-052.6")
    fun hrvMetricsVirtualComposite_isSuppressedWhenPhysicalOrPrimaryExists_andDualPhysicalRetained_ATT10834() {
        // 1. Single physical sensor (Polar H10) + virtual HRV metrics + primary HRV_* -> no overlay, Polar H10 pill
        val singlePhysicalWithVirtual = listOf(
            SensorType.HRV_DFA_A1.name,
            "${SensorType.HRV_DFA_A1.name} (Polar H10)",
            "${SensorType.HRV_DFA_A1.name} (HRV metrics)",
            SensorType.HRV_RMSSD.name,
            "${SensorType.HRV_RMSSD.name} (Polar H10)",
            "${SensorType.HRV_RMSSD.name} (HRV metrics)"
        )
        assertTrue(
            "Single physical HRV sensor + virtual HRV metrics must not create multi-source overlay",
            WorkoutMultiSourceSampleDiscovery.discoverMultiSourceOverlayColumns(singlePhysicalWithVirtual).isEmpty()
        )
        assertTrue(
            "WorkoutRepository delegate must match suppressed overlay discovery",
            WorkoutRepository.discoverMultiSourceOverlayColumns(singlePhysicalWithVirtual).isEmpty()
        )
        assertEquals(
            listOf("Polar H10" to "${SensorType.HRV_DFA_A1.name} (Polar H10)"),
            WorkoutRepository.discoverNamedSourceColumns(singlePhysicalWithVirtual, SensorType.HRV_DFA_A1)
        )
        val singleNames = WorkoutMultiSourceSampleDiscovery.discoverSingleSourceNames(singlePhysicalWithVirtual)
        assertEquals("Polar H10", singleNames[TelemetryMetricType.HRV_DFA_A1])
        assertEquals("Polar H10", singleNames[TelemetryMetricType.HRV_RMSSD])

        // 2. Two physical sensors (Polar H10 + Polar Verity Sense) + virtual HRV metrics -> 2 physical overlays only
        val dualPhysicalWithVirtual = listOf(
            SensorType.HRV_DFA_A1.name,
            "${SensorType.HRV_DFA_A1.name} (Polar H10)",
            "${SensorType.HRV_DFA_A1.name} (Polar Verity Sense)",
            "${SensorType.HRV_DFA_A1.name} (HRV metrics)",
            SensorType.HRV_RMSSD.name,
            "${SensorType.HRV_RMSSD.name} (Polar H10)",
            "${SensorType.HRV_RMSSD.name} (Polar Verity Sense)",
            "${SensorType.HRV_RMSSD.name} (HRV metrics)"
        )
        val dualOverlays = WorkoutMultiSourceSampleDiscovery.discoverMultiSourceOverlayColumns(dualPhysicalWithVirtual)
        assertEquals(
            listOf("Polar H10", "Polar Verity Sense"),
            dualOverlays[TelemetryMetricType.HRV_DFA_A1]?.map { it.first }
        )
        assertEquals(
            listOf("Polar H10", "Polar Verity Sense"),
            dualOverlays[TelemetryMetricType.HRV_RMSSD]?.map { it.first }
        )

        // 2b. When second physical sensor has no valid samples while HRV metrics exists, resolve to Polar H10 only
        val cursor = MockCursorFactory.create(
            dualPhysicalWithVirtual,
            listOf(
                listOf(0.82, 0.82, null, 0.75, 44.0, 44.0, 0.0, 41.0),
                listOf(0.76, 0.76, 0.0, 0.72, 46.0, 46.0, null, 43.0)
            )
        )
        val colIndexMap = WorkoutMultiSourceSampleDiscovery.buildColumnIndexMap(cursor)
        val accumulators = WorkoutMultiSourceSampleDiscovery.createOverlayAccumulators(dualOverlays, colIndexMap)
        var idx = 0L
        while (cursor.moveToNext()) {
            accumulators.forEach { it.record(cursor, idx * 10.0, idx) }
            idx++
        }
        val grouped = WorkoutMultiSourceSampleDiscovery.buildOverlaySeriesByMetric(accumulators)
        assertTrue(WorkoutMultiSourceSampleDiscovery.selectMultiSourceOverlays(grouped).isEmpty())
        val resolvedSingle = WorkoutMultiSourceSampleDiscovery.resolveSingleSourceNames(dualPhysicalWithVirtual, grouped)
        assertEquals("Polar H10", resolvedSingle[TelemetryMetricType.HRV_DFA_A1])
        assertEquals("Polar H10", resolvedSingle[TelemetryMetricType.HRV_RMSSD])

        // 3. Legacy virtual-only (primary HRV_* + HRV metrics, zero physical columns) -> no overlay & no fake pill
        val virtualWithPrimaryOnly = listOf(
            SensorType.HRV_DFA_A1.name,
            "${SensorType.HRV_DFA_A1.name} (HRV metrics)",
            SensorType.HRV_RMSSD.name,
            "${SensorType.HRV_RMSSD.name} (HRV_METRICS)"
        )
        assertTrue(WorkoutMultiSourceSampleDiscovery.discoverMultiSourceOverlayColumns(virtualWithPrimaryOnly).isEmpty())
        assertTrue(WorkoutMultiSourceSampleDiscovery.discoverSingleSourceNames(virtualWithPrimaryOnly).isEmpty())
    }
}
