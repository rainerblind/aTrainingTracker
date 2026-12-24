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

package com.atrainingtracker.trainingtracker.settings

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.testing.Tst
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Persistence & fresh-install default tests for [SettingsDataStore.pmcShowChronic28dOverlayFlow]
 * (`REQ-UI-2814.2`, `TST-UI-2814.2`, `ATT-10905`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SettingsDataStorePmcOverlayTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        SettingsDataStore.setInstanceForTesting(null)
    }

    @After
    fun tearDown() {
        SettingsDataStore.setInstanceForTesting(null)
    }

    @Test
    @Tst("TST-UI-2814.2")
    fun pmcShowChronic28dOverlay_defaultsToFalseAndPersistsAcrossReload_tstUi2814_2() = runBlocking {
        val initialStore = SettingsDataStore.getInstance(context)
        assertFalse(
            "Fresh install must default pmcShowChronic28dOverlayFlow to false",
            initialStore.pmcShowChronic28dOverlayFlow.first()
        )

        initialStore.setPmcShowChronic28dOverlay(true)
        assertTrue(initialStore.pmcShowChronic28dOverlayFlow.first())

        // Simulate app restart / SettingsDataStore singleton reload
        SettingsDataStore.setInstanceForTesting(null)
        val reloadedOnStore = SettingsDataStore.getInstance(context)
        assertTrue(
            "Persisted true choice must survive SettingsDataStore reload",
            reloadedOnStore.pmcShowChronic28dOverlayFlow.first()
        )

        reloadedOnStore.setPmcShowChronic28dOverlay(false)
        SettingsDataStore.setInstanceForTesting(null)
        val reloadedOffStore = SettingsDataStore.getInstance(context)
        assertFalse(
            "Persisted false choice must survive SettingsDataStore reload",
            reloadedOffStore.pmcShowChronic28dOverlayFlow.first()
        )
    }
}
