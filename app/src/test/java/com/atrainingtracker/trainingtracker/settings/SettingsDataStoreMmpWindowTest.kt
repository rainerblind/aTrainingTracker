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
import com.atrainingtracker.trainingtracker.database.MmpPrReferenceWindow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Persistence & defensive-default tests for [SettingsDataStore.mmpPrReferenceWindowFlow]
 * (`REQ-DAT-053.4`, `TST-DAT-053.4`, `ATT-9817`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SettingsDataStoreMmpWindowTest {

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
    fun mmpPrReferenceWindow_defaultsToAllTimeAndPersistsAllWindows_TST_DAT_053_4() = runBlocking {
        val store = SettingsDataStore.getInstance(context)
        assertEquals(MmpPrReferenceWindow.ALL_TIME, store.mmpPrReferenceWindowFlow.first())

        for (window in listOf(
            MmpPrReferenceWindow.LAST_42_DAYS,
            MmpPrReferenceWindow.LAST_90_DAYS,
            MmpPrReferenceWindow.LAST_12_MONTHS,
            MmpPrReferenceWindow.ALL_TIME
        )) {
            store.setMmpPrReferenceWindow(window)
            assertEquals(window, store.mmpPrReferenceWindowFlow.first())
        }
    }

    @Test
    fun mmpPrReferenceWindow_fromStoredName_defensivelyFallsBackToAllTime() {
        assertEquals(MmpPrReferenceWindow.ALL_TIME, MmpPrReferenceWindow.fromStoredName(null))
        assertEquals(MmpPrReferenceWindow.ALL_TIME, MmpPrReferenceWindow.fromStoredName(""))
        assertEquals(MmpPrReferenceWindow.ALL_TIME, MmpPrReferenceWindow.fromStoredName("LEGACY_UNKNOWN"))
        assertEquals(MmpPrReferenceWindow.LAST_90_DAYS, MmpPrReferenceWindow.fromStoredName("LAST_90_DAYS"))
    }
}
