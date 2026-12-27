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

package com.atrainingtracker.trainingtracker.ui.clusters

import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.trainingtracker.testing.Tst
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM tests for [ManualClusterScreen] finite/Null-Island validation helpers and
 * [ClusterTuningContent] master sensitivity clamping (`REQ-STB-058.4`).
 */
class ManualClusterValidationTest {

    @Tst("TST-STB-058.4")
    @Test
    fun parseManualClusterDistanceMeters_rejectsNonPositiveAndNonFinite_acceptsLocaleDecimals() {
        assertNull(parseManualClusterDistanceMeters("", isImperial = false))
        assertNull(parseManualClusterDistanceMeters("0", isImperial = false))
        assertNull(parseManualClusterDistanceMeters("-5.2", isImperial = false))
        assertNull(parseManualClusterDistanceMeters("NaN", isImperial = false))
        assertNull(parseManualClusterDistanceMeters("Infinity", isImperial = true))
        assertNull(parseManualClusterDistanceMeters("1e309", isImperial = false))
        assertNull(parseManualClusterDistanceMeters("10d", isImperial = false))

        val kmMeters = parseManualClusterDistanceMeters("12,5", isImperial = false)
        assertNotNull(kmMeters)
        assertEquals(12500.0, kmMeters!!, 0.01)

        val miMeters = parseManualClusterDistanceMeters("10.0", isImperial = true)
        assertNotNull(miMeters)
        assertEquals(10.0 * BANALService.METER_PER_MILE, miMeters!!, 0.01)
    }

    @Tst("TST-STB-058.4")
    @Test
    fun isValidManualClusterInput_rejectsNullIslandAndNonFiniteCoordinates() {
        val validStart = LatLng(48.137, 11.576)
        val validEnd = LatLng(48.140, 11.580)
        val validApex = LatLng(48.150, 11.590)

        assertTrue(isValidManualClusterInput("Munich Loop", validStart, validEnd, validApex, 10000.0))
        assertFalse(isValidManualClusterInput("   ", validStart, validEnd, validApex, 10000.0))
        assertFalse(isValidManualClusterInput("Loop", LatLng(0.0, 0.0), validEnd, validApex, 10000.0))
        assertFalse(isValidManualClusterInput("Loop", validStart, LatLng(Double.NaN, 11.5), validApex, 10000.0))
        assertFalse(isValidManualClusterInput("Loop", validStart, validEnd, validApex, 0.0))
        assertFalse(isValidManualClusterInput("Loop", validStart, validEnd, validApex, Double.POSITIVE_INFINITY))
    }

    @Tst("TST-STB-058.4")
    @Test
    fun computeClusterMasterSensitivity_alwaysClampsToZeroOneOnExtremeOrNonFiniteInputs() {
        val fromNaN = computeClusterMasterSensitivity(
            endpointTolerance = Float.NaN,
            apexTolerance = Float.POSITIVE_INFINITY,
            distanceTolerance = Float.NEGATIVE_INFINITY,
            altitudePositionTolerance = Float.NaN,
            clusterScoreThreshold = Float.NaN,
            useAltitudePosForClustering = true
        )
        assertTrue("Master sensitivity must be finite and in [0, 1], was $fromNaN", fromNaN.isFinite() && fromNaN in 0f..1f)

        val fromHuge = computeClusterMasterSensitivity(
            endpointTolerance = 9999f,
            apexTolerance = 9999f,
            distanceTolerance = 10f,
            altitudePositionTolerance = 9999f,
            clusterScoreThreshold = 99f,
            useAltitudePosForClustering = false
        )
        assertEquals(1f, fromHuge, 0.0001f)

        val fromNeg = computeClusterMasterSensitivity(
            endpointTolerance = -100f,
            apexTolerance = -100f,
            distanceTolerance = -5f,
            altitudePositionTolerance = -100f,
            clusterScoreThreshold = -10f,
            useAltitudePosForClustering = true
        )
        assertEquals(0f, fromNeg, 0.0001f)
    }
}
