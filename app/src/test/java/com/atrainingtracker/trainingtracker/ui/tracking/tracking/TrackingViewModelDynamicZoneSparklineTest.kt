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

package com.atrainingtracker.trainingtracker.ui.tracking.tracking

import android.app.Application
import androidx.compose.ui.graphics.Color
import com.atrainingtracker.banalservice.ActivityType
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityStatus
import com.atrainingtracker.banalservice.filters.FilterType
import com.atrainingtracker.banalservice.filters.FilteredSensorData
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.segments.LiveSegmentsRepository
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldState
import com.atrainingtracker.trainingtracker.repositories.TrackingViewsRepository
import com.atrainingtracker.trainingtracker.ui.tracking.ViewSize
import com.atrainingtracker.trainingtracker.ui.tracking.editsensorfield.EditDialogUiState
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Objects

/**
 * Unit tests verifying Dynamic Zone sparkline threshold projection, POWER_TO_WEIGHT exclusion,
 * and HRV DFA alpha 1 stream-quality suppression in [TrackingViewModel]
 * (TST-TRK-082.3, REQ-TRK-082.2, ATT-7761).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TrackingViewModelDynamicZoneSparklineTest {

    private lateinit var viewModel: TrackingViewModel
    private val banalServiceRepo = mockk<BANALServiceRepository>(relaxed = true)

    @Before
    fun setUp() {
        val app = mockk<Application>(relaxed = true)
        val trackingViewsRepo = mockk<TrackingViewsRepository>(relaxed = true)
        val liveSegmentsRepo = mockk<LiveSegmentsRepository>(relaxed = true)
        val routesRepo = mockk<RoutesRepository>(relaxed = true)

        viewModel = TrackingViewModel(
            application = app,
            trackingViewsRepository = trackingViewsRepo,
            banalServiceRepository = banalServiceRepo,
            liveSegmentsRepository = liveSegmentsRepo,
            routesRepository = routesRepo,
            viewId = 1L
        )
    }

    @Suppress("UNCHECKED_CAST")
    private fun invokeApplySensorData(
        currentFields: List<SensorFieldState>,
        allSensorData: List<FilteredSensorData<*>>,
        activityType: ActivityType
    ): List<SensorFieldState> {
        val applyMethod = TrackingViewModel::class.java.getDeclaredMethod(
            "applySensorData",
            List::class.java,
            List::class.java,
            ActivityType::class.java
        )
        applyMethod.isAccessible = true
        return applyMethod.invoke(viewModel, currentFields, allSensorData, activityType) as List<SensorFieldState>
    }

    @Test
    fun resolveSparklineZoneThresholds_hrRunAndBike_projectsFourCutoffsAndFiveZones() {
        // TST-TRK-082
        val runThresholds = viewModel.resolveSparklineZoneThresholds(
            sensorType = SensorType.HR,
            sportType = BSportType.RUN,
            graphColor = "DYNAMIC_ZONE"
        )
        assertNotNull(runThresholds)
        assertEquals(listOf(132f, 145f, 158f, 171f), runThresholds!!.cutoffs)
        assertEquals(
            listOf(TTColor.Zone1, TTColor.Zone2, TTColor.Zone3, TTColor.Zone4, TTColor.Zone5),
            runThresholds.zoneColors
        )
        assertFalse(runThresholds.invertedPolarity)

        val bikeThresholds = viewModel.resolveSparklineZoneThresholds(
            sensorType = SensorType.HR,
            sportType = BSportType.BIKE,
            graphColor = "DYNAMIC_ZONE"
        )
        assertNotNull(bikeThresholds)
        assertEquals(listOf(127f, 140f, 153f, 166f), bikeThresholds!!.cutoffs)
    }

    @Test
    fun resolveSparklineZoneThresholds_powerFamilyAndPowerToWeightGuard() {
        // TST-TRK-082
        val wattTypes = listOf(
            SensorType.POWER,
            SensorType.NORMALIZED_POWER,
            SensorType.POWER_5S,
            SensorType.POWER_1M,
            SensorType.POWER_5M,
            SensorType.POWER_20M,
            SensorType.POWER_PEAK_5S,
            SensorType.POWER_PEAK_1M,
            SensorType.POWER_PEAK_5M,
            SensorType.POWER_PEAK_20M
        )
        for (sensorType in wattTypes) {
            val thresholds = viewModel.resolveSparklineZoneThresholds(
                sensorType = sensorType,
                sportType = BSportType.BIKE,
                graphColor = "DYNAMIC_ZONE"
            )
            assertNotNull("Expected 7-zone thresholds for $sensorType", thresholds)
            assertEquals(listOf(149f, 203f, 243f, 284f, 324f, 405f), thresholds!!.cutoffs)
            assertEquals(7, thresholds.zoneColors.size)
            assertEquals(TTColor.Zone7, thresholds.zoneColors.last())
        }

        // POWER_TO_WEIGHT (W/kg) MUST NEVER receive raw Watt cutoffs
        val wkgThresholds = viewModel.resolveSparklineZoneThresholds(
            sensorType = SensorType.POWER_TO_WEIGHT,
            sportType = BSportType.BIKE,
            graphColor = "DYNAMIC_ZONE"
        )
        assertNull("POWER_TO_WEIGHT must be excluded from Watt cutoffs", wkgThresholds)
    }

    @Test
    fun resolveSparklineZoneThresholds_dfaAlpha1PolarityAndStreamSuppression() {
        // TST-TRK-082
        val tuning = TuningConfig(dfaA1ThresholdT1 = 0.78f, dfaA1ThresholdT2 = 0.52f)

        val valid = viewModel.resolveSparklineZoneThresholds(
            sensorType = SensorType.HRV_DFA_A1,
            sportType = BSportType.RUN,
            graphColor = "DYNAMIC_ZONE",
            tuningConfig = tuning,
            signalQuality = HrvSignalQualityStatus.VALID
        )
        assertNotNull(valid)
        assertEquals(listOf(0.52f, 0.78f), valid!!.cutoffs)
        assertEquals(listOf(TTColor.Zone4, TTColor.Zone3, TTColor.Zone2), valid.zoneColors)
        assertTrue(valid.invertedPolarity)

        // Suppressed for SMOOTHED_STREAM and QUANTIZED_SYNTHETIC
        assertNull(
            viewModel.resolveSparklineZoneThresholds(
                sensorType = SensorType.HRV_DFA_A1,
                sportType = BSportType.RUN,
                graphColor = "DYNAMIC_ZONE",
                tuningConfig = tuning,
                signalQuality = HrvSignalQualityStatus.SMOOTHED_STREAM
            )
        )
        assertNull(
            viewModel.resolveSparklineZoneThresholds(
                sensorType = SensorType.HRV_DFA_A1,
                sportType = BSportType.RUN,
                graphColor = "DYNAMIC_ZONE",
                tuningConfig = tuning,
                signalQuality = HrvSignalQualityStatus.QUANTIZED_SYNTHETIC
            )
        )
    }

    @Test
    fun resolveSparklineZoneThresholds_nonDynamicModeReturnsNull() {
        // TST-TRK-082
        assertNull(
            viewModel.resolveSparklineZoneThresholds(
                sensorType = SensorType.HR,
                sportType = BSportType.RUN,
                graphColor = "CRIMSON"
            )
        )
        assertNull(
            viewModel.resolveSparklineZoneThresholds(
                sensorType = SensorType.HR,
                sportType = BSportType.RUN,
                graphColor = "GLOBAL_DEFAULT"
            )
        )
    }

    @Test
    fun applySensorData_projectsThresholdsForDynamicZoneTilesOnly() {
        // TST-TRK-082
        val hrFieldId = 2001L
        val wkgFieldId = 2002L
        val fixedFieldId = 2003L

        every { banalServiceRepo.getSparklineSamples(hrFieldId) } returns listOf(128f, 150f, 174f)
        every { banalServiceRepo.getSparklineSamples(wkgFieldId) } returns listOf(2.5f, 3.8f, 4.5f)
        every { banalServiceRepo.getSparklineSamples(fixedFieldId) } returns listOf(200f, 250f, 300f)

        val hrField = SensorFieldState(
            configHash = Objects.hash(SensorType.HR, FilterType.INSTANTANEOUS, 0.0, null),
            sensorFieldId = hrFieldId,
            rowNr = 0,
            colNr = 0,
            viewSize = ViewSize.NORMAL,
            label = "HR",
            filterDescription = "Inst.",
            value = "174",
            units = "bpm",
            zoneColor = TTColor.Zone5,
            sensorType = SensorType.HR,
            showGraph = true,
            graphColor = "DYNAMIC_ZONE"
        )
        val wkgField = SensorFieldState(
            configHash = Objects.hash(SensorType.POWER_TO_WEIGHT, FilterType.INSTANTANEOUS, 0.0, null),
            sensorFieldId = wkgFieldId,
            rowNr = 1,
            colNr = 0,
            viewSize = ViewSize.NORMAL,
            label = "W/kg",
            filterDescription = "Inst.",
            value = "4.5",
            units = "W/kg",
            zoneColor = Color.Transparent,
            sensorType = SensorType.POWER_TO_WEIGHT,
            showGraph = true,
            graphColor = "DYNAMIC_ZONE"
        )
        val fixedPowerField = SensorFieldState(
            configHash = Objects.hash(SensorType.POWER, FilterType.INSTANTANEOUS, 0.0, null),
            sensorFieldId = fixedFieldId,
            rowNr = 2,
            colNr = 0,
            viewSize = ViewSize.NORMAL,
            label = "Power",
            filterDescription = "Inst.",
            value = "300",
            units = "W",
            zoneColor = TTColor.Zone4,
            sensorType = SensorType.POWER,
            showGraph = true,
            graphColor = "CRIMSON"
        )

        val result = invokeApplySensorData(
            currentFields = listOf(hrField, wkgField, fixedPowerField),
            allSensorData = emptyList(),
            activityType = ActivityType.BIKE_POWER
        )

        assertNotNull("HR DYNAMIC_ZONE must project thresholds", result[0].sparklineZoneThresholds)
        assertEquals(4, result[0].sparklineZoneThresholds!!.cutoffs.size)
        assertNull("HR sparkline must keep auto-scaled Y bounds", result[0].sparklineYAxisMin)
        assertNull("HR sparkline must keep auto-scaled Y bounds", result[0].sparklineYAxisMax)
        assertNull("POWER_TO_WEIGHT must stay null", result[1].sparklineZoneThresholds)
        assertNull("Fixed color tile must not attach zone thresholds", result[2].sparklineZoneThresholds)
    }

    @Test
    fun resolveSparklineZoneThresholds_wPrimeBal_matchesFiveZoneBatteryScaleAndFixedYBounds() {
        // TST-TRK-082 / ATT-9726 Criterion 1 & 2
        val thresholds = viewModel.resolveSparklineZoneThresholds(
            sensorType = SensorType.W_PRIME_BAL,
            sportType = BSportType.BIKE,
            graphColor = "DYNAMIC_ZONE",
            totalWPrimeKj = 20.0
        )
        assertNotNull("W_PRIME_BAL must emit 5-zone DYNAMIC_ZONE thresholds", thresholds)
        assertEquals(listOf(2.0f, 5.0f, 10.0f, 16.0f), thresholds!!.cutoffs)
        assertEquals(
            listOf(TTColor.Zone5, TTColor.Zone4, TTColor.Zone3, TTColor.Zone2, TTColor.Zone1),
            thresholds.zoneColors
        )
        assertFalse("100% must stay at top (invertedPolarity = false)", thresholds.invertedPolarity)
        assertTrue("W_PRIME_BAL must use exclusive upper cutoffs for exact boundary parity", thresholds.exclusiveUpperCutoffs)

        // Exact 1:1 semantic parity with WPrimeBatteryMath & TelemetryZoneMath.ZONE_COLORS across Light, Dark, and AMOLED (ATT-10831)
        val testPoints = listOf(
            20.0 to TTColor.Zone1,
            18.0 to TTColor.Zone1,
            16.0 to TTColor.Zone1,
            13.0 to TTColor.Zone2,
            10.0 to TTColor.Zone2,
            7.0 to TTColor.Zone3,
            5.0 to TTColor.Zone3,
            3.5 to TTColor.Zone4,
            2.0 to TTColor.Zone4,
            1.0 to TTColor.Zone5,
            0.0 to TTColor.Zone5
        )
        val schemes = listOf(
            androidx.compose.material3.lightColorScheme(),
            androidx.compose.material3.darkColorScheme(surface = androidx.compose.ui.graphics.Color.Black)
        )
        for (scheme in schemes) {
            for ((remainingKj, expectedZoneColor) in testPoints) {
                val battery = com.atrainingtracker.trainingtracker.ui.tracking.WPrimeBatteryMath.calculateBatteryState(
                    remainingKj = remainingKj,
                    totalKj = 20.0,
                    timestampMs = 1000L,
                    nowMs = 1000L
                )
                val sparklineZone = com.atrainingtracker.trainingtracker.ui.tracking.resolveSparklineZoneColorForValue(
                    value = remainingKj.toFloat(),
                    thresholds = thresholds,
                    colorScheme = scheme
                )
                assertEquals("Battery color mismatch at $remainingKj kJ", expectedZoneColor, battery.batteryColor)
                assertEquals("Sparkline color mismatch at $remainingKj kJ", expectedZoneColor, sparklineZone)
            }
        }

        // Guard invalid/non-positive totalWPrimeKj cleanly
        assertNull(
            viewModel.resolveSparklineZoneThresholds(
                sensorType = SensorType.W_PRIME_BAL,
                sportType = BSportType.BIKE,
                graphColor = "DYNAMIC_ZONE",
                totalWPrimeKj = 0.0
            )
        )
        assertNull(
            viewModel.resolveSparklineZoneThresholds(
                sensorType = SensorType.W_PRIME_BAL,
                sportType = BSportType.BIKE,
                graphColor = "DYNAMIC_ZONE",
                totalWPrimeKj = -10.0
            )
        )
        assertNull(
            viewModel.resolveSparklineZoneThresholds(
                sensorType = SensorType.W_PRIME_BAL,
                sportType = BSportType.BIKE,
                graphColor = "DYNAMIC_ZONE",
                totalWPrimeKj = Double.NaN
            )
        )
        assertNull(
            viewModel.resolveSparklineZoneThresholds(
                sensorType = SensorType.W_PRIME_BAL,
                sportType = BSportType.BIKE,
                graphColor = "DYNAMIC_ZONE",
                totalWPrimeKj = Double.POSITIVE_INFINITY
            )
        )

        // Fixed [0..totalWPrimeKj] Y-axis bounds helper
        assertEquals(
            0f to 20f,
            viewModel.resolveSparklineYAxisBoundsForField(SensorType.W_PRIME_BAL, showGraph = true, totalWPrimeKj = 20.0)
        )
        assertEquals(
            null to null,
            viewModel.resolveSparklineYAxisBoundsForField(SensorType.W_PRIME_BAL, showGraph = true, totalWPrimeKj = 0.0)
        )
        assertEquals(
            null to null,
            viewModel.resolveSparklineYAxisBoundsForField(SensorType.W_PRIME_BAL, showGraph = false, totalWPrimeKj = 20.0)
        )
        assertEquals(
            null to null,
            viewModel.resolveSparklineYAxisBoundsForField(SensorType.POWER, showGraph = true, totalWPrimeKj = 20.0)
        )
    }

    @Test
    fun applySensorData_projectsWPrimeBalDynamicZonesAndFixedYAxisBounds() {
        // TST-TRK-082 / ATT-9726
        val dynamicFieldId = 3001L
        val fixedColorFieldId = 3002L
        every { banalServiceRepo.getSparklineSamples(dynamicFieldId) } returns listOf(17.2f, 18.0f, 19.0f)
        every { banalServiceRepo.getSparklineSamples(fixedColorFieldId) } returns listOf(17.2f, 18.0f, 19.0f)

        val dynamicField = SensorFieldState(
            configHash = Objects.hash(SensorType.W_PRIME_BAL, FilterType.INSTANTANEOUS, 0.0, null),
            sensorFieldId = dynamicFieldId,
            rowNr = 0,
            colNr = 0,
            viewSize = ViewSize.LARGE,
            label = "W'bal",
            filterDescription = "Inst.",
            value = "19.0",
            units = "kJ",
            zoneColor = Color.Transparent,
            sensorType = SensorType.W_PRIME_BAL,
            showGraph = true,
            graphColor = "DYNAMIC_ZONE"
        )
        val fixedColorField = dynamicField.copy(
            sensorFieldId = fixedColorFieldId,
            rowNr = 1,
            graphColor = "EMERALD"
        )

        val result = invokeApplySensorData(
            currentFields = listOf(dynamicField, fixedColorField),
            allSensorData = emptyList(),
            activityType = ActivityType.BIKE_POWER
        )

        // Dynamic-zone W_PRIME_BAL receives both 5-zone thresholds AND fixed [0..20] Y-axis bounds
        assertNotNull(result[0].sparklineZoneThresholds)
        assertEquals(4, result[0].sparklineZoneThresholds!!.cutoffs.size)
        assertFalse(result[0].sparklineZoneThresholds!!.invertedPolarity)
        assertEquals(0f, result[0].sparklineYAxisMin!!, 0.001f)
        assertEquals(20f, result[0].sparklineYAxisMax!!, 0.001f)

        // Fixed-color W_PRIME_BAL has null zoneThresholds but STILL gets fixed [0..20] Y-axis bounds
        assertNull(result[1].sparklineZoneThresholds)
        assertEquals(0f, result[1].sparklineYAxisMin!!, 0.001f)
        assertEquals(20f, result[1].sparklineYAxisMax!!, 0.001f)
    }

    @Test
    @Tst("TST-TRK-101.4")
    fun resolveSparklineZoneThresholds_matchesSharedDynamicZonePredicateAcrossAllSensors_tstTrk101_4() {
        for (sensorType in SensorType.entries) {
            val supported = TrackingSparklineResolver.isDynamicZoneSupported(sensorType)
            assertEquals(
                "EditDialogUiState must match shared predicate for $sensorType",
                supported,
                EditDialogUiState(selectedSensorType = sensorType).isDynamicZoneSupported
            )
            val resolved = viewModel.resolveSparklineZoneThresholds(
                sensorType = sensorType,
                sportType = BSportType.BIKE,
                graphColor = "DYNAMIC_ZONE",
                signalQuality = HrvSignalQualityStatus.VALID,
                totalWPrimeKj = 20.0
            )
            assertEquals(
                "Bike DYNAMIC_ZONE threshold resolution must match shared predicate for $sensorType",
                supported,
                resolved != null
            )
        }
    }
}
