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
import androidx.core.content.ContextCompat
import com.atrainingtracker.banalservice.ActivityType
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.filters.FilterType
import com.atrainingtracker.banalservice.filters.FilteredSensorData
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.segments.LiveSegmentsRepository
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.ZoneDisplayOptions
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldState
import com.atrainingtracker.trainingtracker.repositories.TrackingViewsRepository
import com.atrainingtracker.trainingtracker.ui.tracking.ViewSize
import com.atrainingtracker.trainingtracker.ui.tracking.WPrimeBatteryMath
import com.atrainingtracker.trainingtracker.ui.tracking.WPrimeWarningLevel
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Objects

/**
 * Unit tests for W'bal [ZoneDisplayOptions] & `zoneColor` live cockpit wiring and stale hygiene
 * in [TrackingViewModel] and [TrackingSparklineResolver] (`REQ-UI-2783`, `REQ-UI-416.4`, `ATT-9727`).
 */
// Traces to: REQ-UI-2783, REQ-UI-416, TST-UI-2783, TST-UI-379
class TrackingViewModelWPrimeZoneDisplayTest {

    private lateinit var viewModel: TrackingViewModel
    private lateinit var banalServiceRepo: BANALServiceRepository

    @Before
    fun setUp() {
        mockkStatic(ContextCompat::class)
        every { ContextCompat.getColor(any(), any()) } returns 0xFF000000.toInt()

        val app = mockk<Application>(relaxed = true)
        val trackingViewsRepo = mockk<TrackingViewsRepository>(relaxed = true)
        banalServiceRepo = mockk(relaxed = true)
        every { banalServiceRepo.activityType } returns MutableStateFlow(ActivityType.BIKE_POWER)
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
        viewModel.timeProvider = TrackingViewModel.TimeProvider { 10_000L }
    }

    @After
    fun tearDown() {
        unmockkStatic(ContextCompat::class)
    }

    private fun callResolveDisplayOptions(sensorType: SensorType, sportType: BSportType): ZoneDisplayOptions {
        val method = TrackingViewModel::class.java.declaredMethods.first { it.name.startsWith("resolveDisplayOptions") }
        method.isAccessible = true
        return method.invoke(viewModel, sensorType, sportType) as ZoneDisplayOptions
    }

    private fun setWPrimeDisplayOptions(options: ZoneDisplayOptions) {
        val field = TrackingViewModel::class.java.getDeclaredField("wPrimeDisplayOptions")
        field.isAccessible = true
        field.set(viewModel, options)
    }

    @Suppress("UNCHECKED_CAST")
    private fun callApplySensorData(
        currentFields: List<SensorFieldState>,
        allSensorData: List<FilteredSensorData<*>>,
        activityType: ActivityType = ActivityType.BIKE_POWER
    ): List<SensorFieldState> {
        val method = TrackingViewModel::class.java.getDeclaredMethod(
            "applySensorData",
            List::class.java,
            List::class.java,
            ActivityType::class.java
        )
        method.isAccessible = true
        return method.invoke(viewModel, currentFields, allSensorData, activityType) as List<SensorFieldState>
    }

    @Suppress("UNCHECKED_CAST")
    private fun setUiStateFields(fields: List<SensorFieldState>) {
        val field = TrackingViewModel::class.java.getDeclaredField("_uiState")
        field.isAccessible = true
        val flow = field.get(viewModel) as MutableStateFlow<TrackingScreenState>
        flow.value = flow.value.copy(fields = fields)
    }

    private fun callMarkWPrimeBalFieldsStale() {
        val method = TrackingViewModel::class.java.getDeclaredMethod("markWPrimeBalFieldsStale")
        method.isAccessible = true
        method.invoke(viewModel)
    }

    private fun callRefreshActiveZoneGaugeVisuals() {
        val method = TrackingViewModel::class.java.getDeclaredMethod("refreshActiveZoneGaugeVisuals")
        method.isAccessible = true
        method.invoke(viewModel)
    }

    private fun createWPrimeField(
        sensorFieldId: Long = 42L,
        showBar: Boolean = true,
        showValue: Boolean = true,
        zoneColor: Color = Color.Transparent,
        displayOptions: ZoneDisplayOptions = ZoneDisplayOptions()
    ): SensorFieldState = SensorFieldState(
        configHash = Objects.hash(SensorType.W_PRIME_BAL, FilterType.INSTANTANEOUS, 1.0, null),
        sensorFieldId = sensorFieldId,
        rowNr = 0,
        colNr = 0,
        viewSize = ViewSize.NORMAL,
        label = "W'bal",
        filterDescription = "",
        value = "--",
        units = "kJ",
        zoneColor = zoneColor,
        zoneDisplayOptions = displayOptions,
        sensorType = SensorType.W_PRIME_BAL,
        showValue = showValue,
        showBar = showBar
    )

    @Test
    fun resolveDisplayOptions_wPrimeBal_returnsDedicatedWPrimeDisplayOptions() {
        val custom = ZoneDisplayOptions(
            showBackground = false,
            showLeftBar = true,
            showRightBar = false,
            showTextColor = true
        )
        setWPrimeDisplayOptions(custom)

        assertEquals(custom, callResolveDisplayOptions(SensorType.W_PRIME_BAL, BSportType.BIKE))
        assertEquals(custom, callResolveDisplayOptions(SensorType.W_PRIME_BAL, BSportType.RUN))
    }

    @Test
    fun applySensorData_wPrimeBal_populatesZoneColorFrom5ZoneBatteryColorAndOptions() {
        val customOpts = ZoneDisplayOptions(
            showBackground = true,
            showLeftBar = true,
            showRightBar = true,
            showTextColor = true
        )
        setWPrimeDisplayOptions(customOpts)
        val baseField = createWPrimeField(showBar = true)

        val cases = listOf(
            Triple(18.0, TTColor.Zone1, WPrimeWarningLevel.FULL),
            Triple(13.0, TTColor.Zone2, WPrimeWarningLevel.NORMAL),
            Triple(7.0, TTColor.Zone3, WPrimeWarningLevel.LOW),
            Triple(3.5, TTColor.Zone4, WPrimeWarningLevel.CRITICAL),
            Triple(1.0, TTColor.Zone5, WPrimeWarningLevel.DEPLETED)
        )

        cases.forEach { (kj, expectedColor, expectedLevel) ->
            val data = FilteredSensorData<Double>(
                SensorType.W_PRIME_BAL,
                kj,
                String.format(java.util.Locale.US, "%.1f", kj),
                null,
                FilterType.INSTANTANEOUS,
                1.0
            )
            val updated = callApplySensorData(listOf(baseField), listOf(data)).single()
            assertEquals("zoneColor must match 5-zone batteryColor for $kj kJ", expectedColor, updated.zoneColor)
            assertEquals(customOpts, updated.zoneDisplayOptions)
            val wState = checkNotNull(updated.wPrimeBatteryState)
            assertEquals(expectedLevel, wState.warningLevel)
            assertEquals(expectedColor, wState.batteryColor)
            assertEquals(kj < 5.0, wState.isWarning)
        }
    }

    @Test
    fun applySensorData_wPrimeBal_nullOrNaNTelemetry_fallsBackToTransparentWithoutWarning() {
        val activeField = createWPrimeField(zoneColor = TTColor.Zone4)

        val nullData = FilteredSensorData<Double>(
            SensorType.W_PRIME_BAL,
            null,
            "--",
            null,
            FilterType.INSTANTANEOUS,
            1.0
        )
        val afterNull = callApplySensorData(listOf(activeField), listOf(nullData)).single()
        assertEquals("Stale null telemetry must reset zoneColor to Transparent", Color.Transparent, afterNull.zoneColor)
        assertTrue(afterNull.wPrimeBatteryState?.isStale == true)
        assertFalse(afterNull.wPrimeBatteryState?.isWarning == true)

        val nanData = FilteredSensorData<Double>(
            SensorType.W_PRIME_BAL,
            Double.NaN,
            "--",
            null,
            FilterType.INSTANTANEOUS,
            1.0
        )
        val afterNaN = callApplySensorData(listOf(activeField), listOf(nanData)).single()
        assertEquals("Non-finite telemetry must reset zoneColor to Transparent", Color.Transparent, afterNaN.zoneColor)
        assertTrue(afterNaN.wPrimeBatteryState?.isStale == true)
        assertFalse(afterNaN.wPrimeBatteryState?.isWarning == true)
    }

    @Test
    fun markWPrimeBalFieldsStale_clearsZoneColorAndWarningForBarAndBarlessTiles() {
        val criticalBattery = WPrimeBatteryMath.calculateBatteryState(
            remainingKj = 3.0,
            totalKj = 20.0,
            timestampMs = 5_000L,
            nowMs = 5_500L
        )
        val barTile = createWPrimeField(sensorFieldId = 1L, showBar = true, zoneColor = TTColor.Zone4)
            .copy(value = "3.0", wPrimeBatteryState = criticalBattery)
        val valueOnlyTile = createWPrimeField(sensorFieldId = 2L, showBar = false, zoneColor = TTColor.Zone4)
            .copy(value = "3.0", wPrimeBatteryState = null)

        setUiStateFields(listOf(barTile, valueOnlyTile))
        callMarkWPrimeBalFieldsStale()

        val result = viewModel.uiState.value.fields
        val staleBar = result.first { it.sensorFieldId == 1L }
        assertEquals("Timed-out bar tile must clear zoneColor to Transparent", Color.Transparent, staleBar.zoneColor)
        assertTrue(staleBar.wPrimeBatteryState?.isStale == true)
        assertNull(staleBar.wPrimeBatteryState?.batteryFraction)
        assertFalse(staleBar.wPrimeBatteryState?.isWarning == true)

        val staleValueOnly = result.first { it.sensorFieldId == 2L }
        assertEquals("Timed-out barless tile must also clear zoneColor to Transparent", Color.Transparent, staleValueOnly.zoneColor)
    }

    @Test
    fun refreshActiveZoneGaugeVisuals_updatesLiveWPrimeDisplayOptionsImmediately() {
        val initialField = createWPrimeField(
            zoneColor = TTColor.Zone2,
            displayOptions = ZoneDisplayOptions(showBackground = true, showTextColor = false)
        )
        setUiStateFields(listOf(initialField))

        val updatedOpts = ZoneDisplayOptions(
            showBackground = false,
            showLeftBar = false,
            showRightBar = true,
            showTextColor = true
        )
        setWPrimeDisplayOptions(updatedOpts)
        callRefreshActiveZoneGaugeVisuals()

        val refreshed = viewModel.uiState.value.fields.single()
        assertEquals("Live W'bal tile must reflect updated wPrimeDisplayOptions immediately", updatedOpts, refreshed.zoneDisplayOptions)
    }

    @Test
    fun refreshWPrimeFieldsForCapacityChange_updatesZoneColorWhenCapacityChanges() {
        val initialBattery = WPrimeBatteryMath.calculateBatteryState(
            remainingKj = 15.0,
            totalKj = 20.0,
            timestampMs = 10_000L,
            nowMs = 10_000L
        )
        assertEquals(TTColor.Zone2, initialBattery.batteryColor)

        val tile = createWPrimeField(showBar = true, zoneColor = initialBattery.batteryColor)
            .copy(value = "15.0", wPrimeBatteryState = initialBattery)

        // Increase total W' from 20 kJ to 35 kJ -> 15 / 35 = 43% -> Zone3 Orange
        val refreshed = TrackingSparklineResolver.refreshWPrimeFieldsForCapacityChange(
            fields = listOf(tile),
            newWPrimeKj = 35.0,
            sportType = BSportType.BIKE,
            tuningConfig = TuningConfig(),
            nowMs = 10_500L,
            zoneTypeResolver = { _, _ -> null },
            zoneCutoffsResolver = { emptyList() }
        ).single()

        assertNotNull(refreshed.wPrimeBatteryState)
        assertEquals(TTColor.Zone3, refreshed.wPrimeBatteryState?.batteryColor)
        assertEquals("zoneColor must update to match recalculated batteryColor", TTColor.Zone3, refreshed.zoneColor)
    }
}
