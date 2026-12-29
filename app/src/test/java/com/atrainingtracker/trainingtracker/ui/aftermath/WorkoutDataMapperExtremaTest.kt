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

import android.content.Context
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.exporter.db.StravaUploadDbHelper
import com.atrainingtracker.trainingtracker.ui.components.workoutextrema.ExtremaDataRow
import com.google.android.gms.maps.model.LatLng
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Locale

/**
 * Unit tests verifying numeric `isMinRelevant` evaluation (locale-independent) and
 * [ExtremaDataRow.sensorType] population in [WorkoutDataMapper]
 * (REQ-DAT-048.5, TST-DAT-044.5, ATT-8128).
 */
class WorkoutDataMapperExtremaTest {

    private lateinit var originalLocale: Locale
    private val mockContext = mockk<Context>(relaxed = true)
    private val mockSummariesDb = mockk<WorkoutSummariesDatabaseManager>(relaxed = true)
    private val mockSportDb = mockk<SportTypeDatabaseManager>(relaxed = true)
    private val mockEquipmentDb = mockk<EquipmentDbHelper>(relaxed = true)
    private val mockStravaDb = mockk<StravaUploadDbHelper>(relaxed = true)

    private lateinit var mapper: WorkoutDataMapper

    @Before
    fun setUp() {
        originalLocale = Locale.getDefault()
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.getUnit() } returns MyUnits.METRIC
        every { mockContext.getString(any()) } answers { "label_${firstArg<Int>()}" }

        mapper = WorkoutDataMapper(
            context = mockContext,
            workoutSummariesDatabaseManager = mockSummariesDb,
            sportTypeDatabaseManager = mockSportDb,
            equipmentDbHelper = mockEquipmentDb,
            stravaUploadDbHelper = mockStravaDb
        )
    }

    @After
    fun tearDown() {
        Locale.setDefault(originalLocale)
        unmockkAll()
    }

    private fun invokeCreateExtremaRow(
        sensorType: SensorType,
        rawMinVal: Double?,
        avgVal: Double? = 50.0,
        rawMaxVal: Double? = 100.0
    ): ExtremaDataRow? {
        val method = WorkoutDataMapper::class.java.getDeclaredMethod(
            "createExtremaRow",
            SensorType::class.java,
            java.lang.Double::class.java,
            LatLng::class.java,
            java.lang.Double::class.java,
            java.lang.Double::class.java,
            LatLng::class.java,
            Boolean::class.javaPrimitiveType
        )
        method.isAccessible = true
        return method.invoke(mapper, sensorType, rawMinVal, null, avgVal, rawMaxVal, null, false) as ExtremaDataRow?
    }

    private fun invokeCreateDerivedPaceRow(
        speedMin: Double?,
        speedAvg: Double?,
        speedMax: Double?
    ): ExtremaDataRow? {
        val method = WorkoutDataMapper::class.java.getDeclaredMethod(
            "createDerivedPaceRow",
            java.lang.Double::class.java,
            LatLng::class.java,
            java.lang.Double::class.java,
            java.lang.Double::class.java,
            LatLng::class.java
        )
        method.isAccessible = true
        return method.invoke(mapper, speedMin, null, speedAvg, speedMax, null) as ExtremaDataRow?
    }

    @Test
    fun createExtremaRow_evaluatesIsMinRelevantNumericallyAcrossLocalesAndSetsSensorType_TST_DAT_044_5() {
        for (locale in listOf(Locale.GERMANY, Locale.US)) {
            Locale.setDefault(locale)

            // Non-positive, null, and non-finite rawMinVal -> isMinRelevant == false for speed/power/cadence
            val zeroSpeed = invokeCreateExtremaRow(SensorType.SPEED_mps, rawMinVal = 0.0, avgVal = 3.0, rawMaxVal = 5.0)
            assertNotNull(zeroSpeed)
            assertFalse("0.0 speed min must not be relevant in $locale", zeroSpeed!!.isMinRelevant)
            assertEquals(SensorType.SPEED_mps, zeroSpeed.sensorType)

            val negativePower = invokeCreateExtremaRow(SensorType.POWER, rawMinVal = -5.0, avgVal = 200.0, rawMaxVal = 400.0)
            assertNotNull(negativePower)
            assertFalse("Negative power min must not be relevant in $locale", negativePower!!.isMinRelevant)
            assertEquals(SensorType.POWER, negativePower.sensorType)

            val nanCadence = invokeCreateExtremaRow(SensorType.CADENCE, rawMinVal = Double.NaN, avgVal = 85.0, rawMaxVal = 100.0)
            assertNotNull(nanCadence)
            assertFalse("NaN cadence min must not be relevant in $locale", nanCadence!!.isMinRelevant)
            assertEquals(SensorType.CADENCE, nanCadence.sensorType)

            val nullSpeed = invokeCreateExtremaRow(SensorType.SPEED_mps, rawMinVal = null, avgVal = 3.0, rawMaxVal = 5.0)
            assertNotNull(nullSpeed)
            assertFalse("Null speed min must not be relevant in $locale", nullSpeed!!.isMinRelevant)

            // Positive rawMinVal -> isMinRelevant == true
            val positivePower = invokeCreateExtremaRow(SensorType.POWER, rawMinVal = 120.0, avgVal = 210.0, rawMaxVal = 420.0)
            assertNotNull(positivePower)
            assertTrue("Positive power min must be relevant in $locale", positivePower!!.isMinRelevant)
            assertEquals(SensorType.POWER, positivePower.sensorType)

            // Altitude & Temperature keep else -> true even at 0.0 or negative values
            val freezingTemp = invokeCreateExtremaRow(SensorType.TEMPERATURE, rawMinVal = 0.0, avgVal = 4.0, rawMaxVal = 8.0)
            assertNotNull(freezingTemp)
            assertTrue("0°C temperature min must remain relevant in $locale", freezingTemp!!.isMinRelevant)
            assertEquals(SensorType.TEMPERATURE, freezingTemp.sensorType)

            val seaLevelAlt = invokeCreateExtremaRow(SensorType.ALTITUDE, rawMinVal = -10.0, avgVal = 50.0, rawMaxVal = 120.0)
            assertNotNull(seaLevelAlt)
            assertTrue("Negative altitude min must remain relevant in $locale", seaLevelAlt!!.isMinRelevant)
            assertEquals(SensorType.ALTITUDE, seaLevelAlt.sensorType)
        }
    }

    @Test
    fun createDerivedPaceRow_populatesPaceSensorTypeAndUsesNumericSpeedMaxGuard_TST_DAT_044_5() {
        val paceRow = invokeCreateDerivedPaceRow(speedMin = 2.0, speedAvg = 3.0, speedMax = 4.0)
        assertNotNull(paceRow)
        assertEquals(SensorType.PACE_spm, paceRow!!.sensorType)
        assertTrue(paceRow.isMinRelevant)

        val noMaxSpeedPaceRow = invokeCreateDerivedPaceRow(speedMin = 2.0, speedAvg = 3.0, speedMax = 0.0)
        assertNotNull(noMaxSpeedPaceRow)
        assertEquals(SensorType.PACE_spm, noMaxSpeedPaceRow!!.sensorType)
        assertFalse("speedMax <= 0.001 must mark derived pace min irrelevant", noMaxSpeedPaceRow.isMinRelevant)
    }

    @Test
    fun createExtremaRow_groundContactBalance_emitsLocalizedLeftUnitAndSingleLineNumericValues_ATT_10485() {
        every { mockContext.getString(R.string.ground_contact_balance_short) } returns "BKZ-Bal."
        every { mockContext.getString(R.string.gct_balance_left_short) } returns "L"
        Locale.setDefault(Locale.GERMANY)

        val germanRow = invokeCreateExtremaRow(
            sensorType = SensorType.GROUND_CONTACT_BALANCE,
            rawMinVal = 46.8,
            avgVal = 50.9,
            rawMaxVal = 53.5
        )
        assertNotNull(germanRow)
        assertEquals("BKZ-Bal.", germanRow!!.sensorLabel)
        assertEquals("% L", germanRow.unitLabel)
        assertEquals("46,8", germanRow.minValue)
        assertEquals("50,9", germanRow.avgValue)
        assertEquals("53,5", germanRow.maxValue)
        assertTrue(germanRow.isMinRelevant)
        assertTrue(germanRow.boldAvg)
        assertEquals(SensorType.GROUND_CONTACT_BALANCE, germanRow.sensorType)

        // English decimal separator
        every { mockContext.getString(R.string.ground_contact_balance_short) } returns "GCT Bal."
        every { mockContext.getString(R.string.gct_balance_left_short) } returns "L"
        Locale.setDefault(Locale.US)
        val englishRow = invokeCreateExtremaRow(
            sensorType = SensorType.GROUND_CONTACT_BALANCE,
            rawMinVal = 46.8,
            avgVal = 50.9,
            rawMaxVal = 53.5
        )
        assertNotNull(englishRow)
        assertEquals("% L", englishRow!!.unitLabel)
        assertEquals("46.8", englishRow.minValue)
        assertEquals("50.9", englishRow.avgValue)
        assertEquals("53.5", englishRow.maxValue)

        // French / Japanese localized directional markers
        every { mockContext.getString(R.string.gct_balance_left_short) } returns "G"
        Locale.setDefault(Locale.FRANCE)
        val frenchRow = invokeCreateExtremaRow(
            sensorType = SensorType.GROUND_CONTACT_BALANCE,
            rawMinVal = 46.8,
            avgVal = 50.9,
            rawMaxVal = 53.5
        )
        assertEquals("% G", frenchRow!!.unitLabel)
        assertEquals("50,9", frenchRow.avgValue)

        every { mockContext.getString(R.string.gct_balance_left_short) } returns "左"
        Locale.setDefault(Locale.JAPAN)
        val japaneseRow = invokeCreateExtremaRow(
            sensorType = SensorType.GROUND_CONTACT_BALANCE,
            rawMinVal = 46.8,
            avgVal = 50.9,
            rawMaxVal = 53.5
        )
        assertEquals("% 左", japaneseRow!!.unitLabel)
        assertEquals("50.9", japaneseRow.avgValue)

        // Out-of-bounds min renders "--" and marks min irrelevant
        val outOfBoundsMinRow = invokeCreateExtremaRow(
            sensorType = SensorType.GROUND_CONTACT_BALANCE,
            rawMinVal = 105.0,
            avgVal = 50.9,
            rawMaxVal = 53.5
        )
        assertNotNull(outOfBoundsMinRow)
        assertEquals("--", outOfBoundsMinRow!!.minValue)
        assertFalse(outOfBoundsMinRow.isMinRelevant)
    }

    @Test
    fun createExtremaRow_pedalPowerBalance_emitsCompactLeftRightSplitAndLocalizedUnit_ATT_10993() {
        every { mockContext.getString(R.string.pedal_power_balance_extrema_label) } returns "L/R Bal."
        every { mockContext.getString(R.string.pedal_balance_left_marker) } returns "L"
        every { mockContext.getString(R.string.pedal_balance_right_marker) } returns "R"

        val row = invokeCreateExtremaRow(
            sensorType = SensorType.PEDAL_POWER_BALANCE,
            rawMinVal = 46.0,
            avgVal = 52.0,
            rawMaxVal = 56.0
        )
        assertNotNull(row)
        assertEquals("L/R Bal.", row!!.sensorLabel)
        assertEquals("% L/R", row.unitLabel)
        assertEquals("54/46", row.minValue)
        assertEquals("48/52", row.avgValue)
        assertEquals("44/56", row.maxValue)
        assertTrue(row.isMinRelevant)
        assertTrue(row.boldAvg)
        assertEquals(R.drawable.ic_power, row.iconResId)
        assertEquals(SensorType.PEDAL_POWER_BALANCE, row.sensorType)
    }
}
