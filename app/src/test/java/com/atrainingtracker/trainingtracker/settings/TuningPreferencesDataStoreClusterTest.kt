/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.atrainingtracker.trainingtracker.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for workout route clustering parameter defaults, clamping bounds,
 * and TuningConfig integration (TST-UI-318.3 / REQ-SET-075 / ATT-3355).
 */
class TuningPreferencesDataStoreClusterTest {

    @Test
    fun defaultConstants_matchExpectedSpecification() {
        assertEquals(200.0f, TuningPreferencesDefaults.CLUSTER_TOL_ENDPOINTS, 0.001f)
        assertEquals(10.0f, TuningPreferencesDefaults.MIN_CLUSTER_TOL_ENDPOINTS, 0.001f)
        assertEquals(500.0f, TuningPreferencesDefaults.MAX_CLUSTER_TOL_ENDPOINTS, 0.001f)

        assertEquals(400.0f, TuningPreferencesDefaults.CLUSTER_TOL_APEX, 0.001f)
        assertEquals(10.0f, TuningPreferencesDefaults.MIN_CLUSTER_TOL_APEX, 0.001f)
        assertEquals(500.0f, TuningPreferencesDefaults.MAX_CLUSTER_TOL_APEX, 0.001f)

        assertEquals(0.20f, TuningPreferencesDefaults.CLUSTER_TOL_DISTANCE, 0.001f)
        assertEquals(0.01f, TuningPreferencesDefaults.MIN_CLUSTER_TOL_DISTANCE, 0.001f)
        assertEquals(0.20f, TuningPreferencesDefaults.MAX_CLUSTER_TOL_DISTANCE, 0.001f)

        assertEquals(400.0f, TuningPreferencesDefaults.CLUSTER_TOL_ALTITUDE_POS, 0.001f)
        assertEquals(10.0f, TuningPreferencesDefaults.MIN_CLUSTER_TOL_ALTITUDE_POS, 0.001f)
        assertEquals(500.0f, TuningPreferencesDefaults.MAX_CLUSTER_TOL_ALTITUDE_POS, 0.001f)

        assertEquals(1.2f, TuningPreferencesDefaults.CLUSTER_SCORE_THRESHOLD, 0.001f)
        assertEquals(0.5f, TuningPreferencesDefaults.MIN_CLUSTER_SCORE_THRESHOLD, 0.001f)
        assertEquals(2.5f, TuningPreferencesDefaults.MAX_CLUSTER_SCORE_THRESHOLD, 0.001f)
        assertEquals(0.1f, TuningPreferencesDefaults.STEP_CLUSTER_SCORE_THRESHOLD, 0.001f)

        assertTrue(TuningPreferencesDefaults.CLUSTER_USE_SPORT_TYPE)
        assertTrue(TuningPreferencesDefaults.CLUSTER_USE_ALTITUDE_POS)
        assertFalse(TuningPreferencesDefaults.CLUSTER_ASK_ON_NEW_DURING_IMPORT)
        assertTrue(
            TuningPreferencesDataStore.ALL_KEYS.contains(
                TuningPreferencesDataStore.KEY_CLUSTER_ASK_ON_NEW_DURING_IMPORT
            )
        )
        assertEquals(5, TuningPreferencesDefaults.DEFAULT_KNOWN_LOCATIONS_MIN_STARTS)
        assertEquals(1, TuningPreferencesDefaults.MIN_KNOWN_LOCATIONS_MIN_STARTS)
        assertEquals(20, TuningPreferencesDefaults.MAX_KNOWN_LOCATIONS_MIN_STARTS)
        assertEquals(1, TuningPreferencesDefaults.STEP_KNOWN_LOCATIONS_MIN_STARTS)
        assertTrue(
            TuningPreferencesDataStore.ALL_KEYS.contains(
                TuningPreferencesDataStore.KEY_KNOWN_LOCATIONS_MIN_STARTS
            )
        )
    }

    @Test
    fun tuningConfig_defaultsMatchConstants() {
        val config = TuningConfig()
        assertEquals(200.0f, config.clusterTolEndpoints, 0.001f)
        assertEquals(400.0f, config.clusterTolApex, 0.001f)
        assertEquals(0.20f, config.clusterTolDistance, 0.001f)
        assertEquals(400.0f, config.clusterTolAltitudePos, 0.001f)
        assertEquals(1.2f, config.clusterScoreThreshold, 0.001f)
        assertTrue(config.clusterUseSportType)
        assertTrue(config.clusterUseAltitudePos)
        assertFalse(config.askOnNewClusterDuringImport)
        assertEquals(5, config.knownLocationsMinStarts)
    }

    @Test
    fun tuningConfig_customValuesRetained() {
        val config = TuningConfig(
            clusterTolEndpoints = 150f,
            clusterTolApex = 350f,
            clusterTolDistance = 0.15f,
            clusterTolAltitudePos = 300f,
            clusterUseSportType = false,
            clusterUseAltitudePos = false,
            clusterScoreThreshold = 1.8f,
            askOnNewClusterDuringImport = true,
            knownLocationsMinStarts = 8
        )
        assertEquals(150.0f, config.clusterTolEndpoints, 0.001f)
        assertEquals(350.0f, config.clusterTolApex, 0.001f)
        assertEquals(0.15f, config.clusterTolDistance, 0.001f)
        assertEquals(300.0f, config.clusterTolAltitudePos, 0.001f)
        assertEquals(1.8f, config.clusterScoreThreshold, 0.001f)
        assertEquals(false, config.clusterUseSportType)
        assertEquals(false, config.clusterUseAltitudePos)
        assertTrue(config.askOnNewClusterDuringImport)
        assertEquals(8, config.knownLocationsMinStarts)
    }

    @Test
    fun tuningConfig_clampingBoundsEnforced() {
        val clampedEndpoint = 600f.coerceIn(
            TuningPreferencesDefaults.MIN_CLUSTER_TOL_ENDPOINTS,
            TuningPreferencesDefaults.MAX_CLUSTER_TOL_ENDPOINTS
        )
        assertEquals(500f, clampedEndpoint, 0.001f)

        val clampedApex = 5f.coerceIn(
            TuningPreferencesDefaults.MIN_CLUSTER_TOL_APEX,
            TuningPreferencesDefaults.MAX_CLUSTER_TOL_APEX
        )
        assertEquals(10f, clampedApex, 0.001f)

        val clampedDistance = 0.30f.coerceIn(
            TuningPreferencesDefaults.MIN_CLUSTER_TOL_DISTANCE,
            TuningPreferencesDefaults.MAX_CLUSTER_TOL_DISTANCE
        )
        assertEquals(0.20f, clampedDistance, 0.001f)

        val clampedAlt = 0f.coerceIn(
            TuningPreferencesDefaults.MIN_CLUSTER_TOL_ALTITUDE_POS,
            TuningPreferencesDefaults.MAX_CLUSTER_TOL_ALTITUDE_POS
        )
        assertEquals(10f, clampedAlt, 0.001f)

        val clampedScoreHigh = 3.0f.coerceIn(
            TuningPreferencesDefaults.MIN_CLUSTER_SCORE_THRESHOLD,
            TuningPreferencesDefaults.MAX_CLUSTER_SCORE_THRESHOLD
        )
        assertEquals(2.5f, clampedScoreHigh, 0.001f)

        val clampedScoreLow = 0.2f.coerceIn(
            TuningPreferencesDefaults.MIN_CLUSTER_SCORE_THRESHOLD,
            TuningPreferencesDefaults.MAX_CLUSTER_SCORE_THRESHOLD
        )
        assertEquals(0.5f, clampedScoreLow, 0.001f)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Tst("TST-SET-077")
    @Test
    fun knownLocationsMinStarts_persistsClampsAndResetsToDefault() = runTest {
        val backingState = MutableStateFlow(emptyPreferences())
        val fakeStore = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = backingState
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
                val updated = transform(backingState.value)
                backingState.value = updated
                return updated
            }
        }
        val mockContext = mockk<Context>(relaxed = true)
        val ds = TuningPreferencesDataStore.createForTesting(
            context = mockContext,
            testScope = TestScope(UnconfinedTestDispatcher(testScheduler)),
            dataStoreOverride = fakeStore
        )

        // Default is 5
        assertEquals(5, ds.knownLocationsMinStartsFlow.first())
        assertEquals(5, ds.tuningConfigFlow.first().knownLocationsMinStarts)

        // Update to 8
        ds.updateKnownLocationsMinStarts(8)
        assertEquals(8, ds.knownLocationsMinStartsFlow.first())
        assertEquals(8, ds.getTuningConfig().knownLocationsMinStarts)

        // Clamps below 1 -> 1 and above 20 -> 20
        ds.updateKnownLocationsMinStarts(0)
        assertEquals(1, ds.knownLocationsMinStartsFlow.first())
        ds.updateKnownLocationsMinStarts(42)
        assertEquals(20, ds.knownLocationsMinStartsFlow.first())

        // Persists via saveTuningConfig
        ds.saveTuningConfig(TuningConfig(knownLocationsMinStarts = 11))
        assertEquals(11, ds.knownLocationsMinStartsFlow.first())

        // Reset to Defaults restores 5
        ds.resetToDefaults()
        assertEquals(5, ds.knownLocationsMinStartsFlow.first())
        assertEquals(5, ds.getTuningConfig().knownLocationsMinStarts)
    }
}
