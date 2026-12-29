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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.trainingtracker.ui.equipment

import com.atrainingtracker.trainingtracker.database.WheelCircumferenceRecord
import com.atrainingtracker.trainingtracker.database.WheelPosition
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.lang.reflect.Modifier
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

/**
 * Architectural and contract verification for WheelCircumferenceHistoryChart (REQ-SEN-030.4, TST-SEN-030.4, ATT-7753).
 */
class WheelCircumferenceHistoryChartTest {

    private fun findFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("app/$relativePath"),
            File("../$relativePath")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("File not found in candidates: $relativePath")
    }

    @Test
    fun testWheelCircumferenceRecordDomainModel() {
        val record = WheelCircumferenceRecord(
            id = 1L,
            equipmentId = 10L,
            timestampMs = 1700000000000L,
            wheelPosition = WheelPosition.FRONT,
            circumferenceMm = 2105,
            source = WheelCircumferenceRecord.SOURCE_GNSS_AUTO
        )
        assertEquals(1L, record.id)
        assertEquals(10L, record.equipmentId)
        assertEquals(1700000000000L, record.timestampMs)
        assertEquals(WheelPosition.FRONT, record.wheelPosition)
        assertEquals(2105, record.circumferenceMm)
        assertEquals(WheelCircumferenceRecord.SOURCE_GNSS_AUTO, record.source)
    }

    @Test
    fun testWheelCircumferenceHistoryChartStructureAndTags() {
        val clazz = Class.forName("com.atrainingtracker.trainingtracker.ui.equipment.WheelCircumferenceHistoryChartKt")
        assertNotNull("WheelCircumferenceHistoryChartKt class must exist", clazz)
        val method = clazz.declaredMethods.firstOrNull { it.name.startsWith("WheelCircumferenceHistoryChart") && Modifier.isPublic(it.modifiers) }
        assertNotNull("WheelCircumferenceHistoryChart composable must exist", method)

        assertTrue(com.atrainingtracker.R.string.equipment_tpms_history_title != 0)
        assertTrue(com.atrainingtracker.R.string.equipment_tpms_reset_baseline != 0)
        assertTrue(com.atrainingtracker.R.string.equipment_tpms_no_history != 0)
        assertTrue(com.atrainingtracker.R.string.equipment_tpms_front_legend != 0)
        assertTrue(com.atrainingtracker.R.string.equipment_tpms_rear_legend != 0)
    }

    @Test
    fun testEditEquipmentDialog_composableExists() {
        val clazz = Class.forName("com.atrainingtracker.trainingtracker.ui.equipment.EditEquipmentDialogKt")
        assertNotNull("EditEquipmentDialogKt class must exist", clazz)
        val method = clazz.declaredMethods.firstOrNull { it.name.startsWith("EditEquipmentDialog") && Modifier.isPublic(it.modifiers) }
        assertNotNull("EditEquipmentDialog composable must exist", method)
    }

    // REQ-SEN-030.4 / TST-SEN-030.4 (ATT-10036 AC #1): Shared chronological X domain aligns misaligned Front (days 0,10,20,30) and Rear (days 0,15)
    @Test
    @Tst("TST-SEN-030.4")
    fun testChronologicalXAlignment_misalignedFront4AndRear2_rearDay15AtMidpoint() {
        val dayMs = 86_400_000L
        val day0 = LocalDate.of(2026, 11, 1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val records = listOf(
            // Deliberately unsorted to verify chronological sorting
            WheelCircumferenceRecord(4, 1, day0 + 30 * dayMs, WheelPosition.FRONT, 2096),
            WheelCircumferenceRecord(1, 1, day0, WheelPosition.FRONT, 2136),
            WheelCircumferenceRecord(3, 1, day0 + 20 * dayMs, WheelPosition.FRONT, 2110),
            WheelCircumferenceRecord(2, 1, day0 + 10 * dayMs, WheelPosition.FRONT, 2124),
            WheelCircumferenceRecord(6, 1, day0 + 15 * dayMs, WheelPosition.REAR, 2090),
            WheelCircumferenceRecord(5, 1, day0, WheelPosition.REAR, 2122)
        )

        val plotData = buildWheelChartPlotData(records, locale = Locale.US, zoneId = ZoneOffset.UTC)
        assertEquals(day0, plotData.minTimestampMs)
        assertEquals(day0 + 30 * dayMs, plotData.maxTimestampMs)

        val frontX = plotData.frontRecords.map {
            mapTimestampToXFraction(it.timestampMs, plotData.minTimestampMs, plotData.maxTimestampMs)
        }
        assertEquals(listOf(0f, 1f / 3f, 2f / 3f, 1f).size, frontX.size)
        assertEquals(0f, frontX[0], 1e-5f)
        assertEquals(1f / 3f, frontX[1], 1e-5f)
        assertEquals(2f / 3f, frontX[2], 1e-5f)
        assertEquals(1f, frontX[3], 1e-5f)

        val rearX = plotData.rearRecords.map {
            mapTimestampToXFraction(it.timestampMs, plotData.minTimestampMs, plotData.maxTimestampMs)
        }
        assertEquals(2, rearX.size)
        assertEquals(0f, rearX[0], 1e-5f)
        assertEquals("Rear day-15 point must land at horizontal midpoint (0.5f), not right edge", 0.5f, rearX[1], 1e-5f)
    }

    // REQ-SEN-030.4 / TST-SEN-030.4 (ATT-10036 AC #2): Clean unique mm Y-axis ticks bracket any circumference span
    @Test
    @Tst("TST-SEN-030.4")
    fun testYAxisSpec_cleanUniqueMmTicksBracketRange() {
        val sampleRanges = listOf(
            listOf(2090, 2136),
            listOf(2102, 2105),
            listOf(2136),
            listOf(1950, 2300),
            listOf(1500, 3600)
        )
        for (values in sampleRanges) {
            val spec = computeWheelChartYAxisSpec(values)
            val dataMin = values.min()
            val dataMax = values.max()
            assertTrue("minMm (${spec.minMm}) must be <= dataMin ($dataMin)", spec.minMm <= dataMin)
            assertTrue("maxMm (${spec.maxMm}) must be >= dataMax ($dataMax)", spec.maxMm >= dataMax)
            assertTrue("Y-axis must have at least 3 ticks", spec.ticksAscending.size >= 3)
            assertTrue("Y-axis must have at most 5 ticks", spec.ticksAscending.size <= 5)

            val labels = spec.ticksAscending.map { it.label }
            assertEquals("Y-axis labels must be unique: $labels", labels.size, labels.toSet().size)
            labels.forEach { label ->
                assertTrue("Y-axis label '$label' must end with ' mm'", label.endsWith(" mm"))
            }
            for (i in 1 until spec.ticksAscending.size) {
                assertTrue(
                    "Y-axis ticks must be strictly ascending",
                    spec.ticksAscending[i].valueMm > spec.ticksAscending[i - 1].valueMm
                )
            }
            for (v in values) {
                val frac = mapCircumferenceToYFraction(v, spec.minMm, spec.maxMm)
                assertFalse("Y fraction must not be NaN", frac.isNaN())
                assertTrue("Y fraction ($frac) must be in [0, 1]", frac in 0f..1f)
            }
        }
    }

    // REQ-SEN-030.4 / TST-SEN-030.4 (ATT-10036 AC #2): Localized X-axis date ticks and narrow-width mid-label drop
    @Test
    @Tst("TST-SEN-030.4")
    fun testXAxisTicks_localizedStartMidEndAndNarrowCollapse() {
        val dayMs = 86_400_000L
        val day0 = LocalDate.of(2026, 11, 1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val day30 = day0 + 30 * dayMs

        val ticksDe = computeWheelChartXAxisTicks(day0, day30, locale = Locale.GERMANY, zoneId = ZoneOffset.UTC)
        assertEquals(3, ticksDe.size)
        assertEquals(0f, ticksDe[0].fraction, 1e-5f)
        assertEquals(0.5f, ticksDe[1].fraction, 1e-5f)
        assertEquals(1f, ticksDe[2].fraction, 1e-5f)
        assertTrue("German start date should contain day dot", ticksDe[0].label.contains("1."))
        assertEquals(3, ticksDe.map { it.label }.toSet().size)

        val ticksUs = computeWheelChartXAxisTicks(day0, day30, locale = Locale.US, zoneId = ZoneOffset.UTC)
        assertEquals(3, ticksUs.size)
        assertTrue("US start date should contain Nov", ticksUs[0].label.contains("Nov"))

        val ticksJa = computeWheelChartXAxisTicks(day0, day30, locale = Locale.JAPAN, zoneId = ZoneOffset.UTC)
        assertEquals(3, ticksJa.size)
        assertTrue("Japanese start date should use 月/日", ticksJa[0].label.contains("月") && ticksJa[0].label.contains("日"))

        // Narrow width gracefully collapses 3 ticks to [start, end]
        val collapsed = resolveVisibleXAxisTicks(
            ticks = ticksDe,
            availableWidthPx = 140f,
            minGapPx = 12f,
            measureLabelWidthPx = { 60f }
        )
        assertEquals(2, collapsed.size)
        assertEquals(ticksDe.first(), collapsed.first())
        assertEquals(ticksDe.last(), collapsed.last())

        // Consecutive 2 days produces 2 ticks without duplicate midpoint label
        val ticksTwoDays = computeWheelChartXAxisTicks(day0, day0 + dayMs, locale = Locale.US, zoneId = ZoneOffset.UTC)
        assertEquals(2, ticksTwoDays.size)

        // Multi-year span (>= 365 days) includes year format
        val ticksMultiYear = computeWheelChartXAxisTicks(
            day0,
            day0 + 400 * dayMs,
            locale = Locale.US,
            zoneId = ZoneOffset.UTC
        )
        assertTrue("Multi-year end label should contain '27'", ticksMultiYear.last().label.contains("27"))
    }

    // REQ-SEN-030.4 / TST-SEN-030.4 (ATT-10036 AC #3): Single timestamp & same-day records center cleanly without NaN
    @Test
    @Tst("TST-SEN-030.4")
    fun testSingleTimestampAndSameDay_centeredWithoutNaN() {
        val ts = LocalDate.of(2026, 11, 14).atTime(9, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val singleTsRecords = listOf(
            WheelCircumferenceRecord(1, 1, ts, WheelPosition.FRONT, 2136),
            WheelCircumferenceRecord(2, 1, ts, WheelPosition.REAR, 2122)
        )
        val plotData = buildWheelChartPlotData(singleTsRecords, locale = Locale.GERMANY, zoneId = ZoneOffset.UTC)
        val frontX = mapTimestampToXFraction(ts, plotData.minTimestampMs, plotData.maxTimestampMs)
        val rearX = mapTimestampToXFraction(ts, plotData.minTimestampMs, plotData.maxTimestampMs)
        assertFalse("Front X fraction must not be NaN", frontX.isNaN())
        assertFalse("Rear X fraction must not be NaN", rearX.isNaN())
        assertEquals(0.5f, frontX, 1e-5f)
        assertEquals(0.5f, rearX, 1e-5f)
        assertEquals("Single timestamp must collapse to 1 centered X-axis tick", 1, plotData.xAxisTicks.size)
        assertEquals(0.5f, plotData.xAxisTicks.first().fraction, 1e-5f)

        // Two timestamps on the same calendar day collapse X-axis to 1 date tick while separating X points
        val tsLaterSameDay = ts + 4 * 3_600_000L
        val sameDayTicks = computeWheelChartXAxisTicks(ts, tsLaterSameDay, locale = Locale.GERMANY, zoneId = ZoneOffset.UTC)
        assertEquals("Same-day records must collapse to 1 centered X-axis date label", 1, sameDayTicks.size)
        assertEquals(0.5f, sameDayTicks.first().fraction, 1e-5f)
        assertEquals(0f, mapTimestampToXFraction(ts, ts, tsLaterSameDay), 1e-5f)
        assertEquals(1f, mapTimestampToXFraction(tsLaterSameDay, ts, tsLaterSameDay), 1e-5f)
    }
}
