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
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Regression verification suite ensuring relaxed MockK [Context]s and failing DataStore flows
 * never leak uncaught `Dispatchers.Default` exceptions into subsequent `runTest` blocks while
 * preserving real disk-backed DataStore persistence when `filesDir` is valid (`REQ-STB-030`,
 * `TST-STB-030.1`, `TST-STB-030.2`, `ATT-9846`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TuningPreferencesDataStoreIsolationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Before
    fun setUp() {
        TuningPreferencesDataStore.setInstanceForTesting(null)
        SettingsDataStore.setInstanceForTesting(null)
    }

    @After
    fun tearDown() {
        TuningPreferencesDataStore.setInstanceForTesting(null)
        SettingsDataStore.setInstanceForTesting(null)
    }

    @Test
    fun getInstance_withRelaxedMockContext_doesNotLeakDispatcherExceptionIntoSubsequentRunTest() {
        val relaxedContext = mockk<Context>(relaxed = true)
        assertFalse(
            "Relaxed MockK Context must not be classified as having a usable filesDir",
            hasUsableFilesDir(relaxedContext)
        )

        val tuningStore = TuningPreferencesDataStore.getInstance(relaxedContext)
        val settingsStore = SettingsDataStore.getInstance(relaxedContext)

        assertNotNull(tuningStore.getTuningConfig())
        assertEquals(TuningPreferencesDefaults.SHOW_LIVE_CLIMBS, tuningStore.getTuningConfig().showLiveClimbs)
        assertNotNull(settingsStore.snapshotStateFlow.value)

        // Allow any Dispatchers.Default / Dispatchers.IO init work to settle, then verify runTest stays clean
        runBlocking {
            withContext(Dispatchers.Default) { delay(50) }
            tuningStore.updateShowLiveClimbs(false)
            assertFalse(tuningStore.tuningConfigFlow.first().showLiveClimbs)
        }

        runTest {
            assertEquals(TuningPreferencesDefaults.SHOW_LIVE_CLIMBS, TuningConfig().showLiveClimbs)
        }
    }

    @Test
    fun createForTesting_withThrowingDataStoreFlow_absorbsErrorWithoutContaminatingRunTest() {
        val relaxedContext = mockk<Context>(relaxed = true)
        val throwingDataStore = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = flow {
                error("Simulated DataStore read failure")
            }

            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
                error("Simulated DataStore write failure")
            }
        }

        val store = TuningPreferencesDataStore.createForTesting(
            context = relaxedContext,
            dataStoreOverride = throwingDataStore
        )

        runBlocking {
            withContext(Dispatchers.Default) { delay(50) }
            assertEquals(
                TuningPreferencesDefaults.SHOW_LIVE_CLIMBS,
                store.getTuningConfig().showLiveClimbs
            )
        }

        runTest {
            assertTrue(store.getTuningConfig().showLiveClimbs)
        }
    }

    @Test
    fun getInstance_withValidFilesDir_preservesRealDiskBackedPersistence() = runBlocking {
        val filesDir = tempFolder.newFolder("valid_tuning_files")
        val mockApplication = mockk<Application>(relaxed = true)
        every { mockApplication.applicationContext } returns mockApplication
        every { mockApplication.filesDir } returns filesDir

        assertTrue(
            "Valid TemporaryFolder filesDir must be classified as usable",
            hasUsableFilesDir(mockApplication)
        )

        val singleton = TuningPreferencesDataStore.getInstance(mockApplication)
        val isRealField = TuningPreferencesDataStore::class.java.getDeclaredField("isRealDataStore").apply {
            isAccessible = true
        }
        assertTrue(
            "Valid filesDir must keep isRealDataStore=true",
            isRealField.getBoolean(singleton)
        )

        // Verify resolveSafePreferencesDataStore invokes realProvider and persists to disk cleanly
        // without colliding with process-wide Context.backingDataStore delegate across tests.
        val pbFile = File(filesDir, "datastore/test_tuning_${System.nanoTime()}.preferences_pb")
        var realProviderInvoked = false
        val diskBackedDataStore = resolveSafePreferencesDataStore(mockApplication) { ctx ->
            realProviderInvoked = true
            PreferenceDataStoreFactory.create(produceFile = { File(ctx.filesDir, "datastore/${pbFile.name}") })
        }
        assertTrue("resolveSafePreferencesDataStore must invoke realProvider for valid filesDir", realProviderInvoked)

        val diskStore = TuningPreferencesDataStore.createForTesting(
            context = mockApplication,
            dataStoreOverride = diskBackedDataStore
        )
        diskStore.updateShowLiveClimbs(false)
        assertFalse(diskStore.tuningConfigFlow.first().showLiveClimbs)
        assertTrue(
            "Disk-backed DataStore file must be created under filesDir/datastore",
            pbFile.exists()
        )
    }

    @Test
    fun safeData_whenUpstreamEmitsCancellationException_rethrowsInsteadOfEmptyPreferences() = runBlocking {
        val cancellingDataStore = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = flow {
                throw CancellationException("Simulated coroutine cancellation")
            }

            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
                error("Unused in test")
            }
        }

        var caughtCancellation: CancellationException? = null
        try {
            cancellingDataStore.safeData("TuningPreferencesDataStore").first()
        } catch (e: CancellationException) {
            caughtCancellation = e
        }
        assertNotNull(
            "safeData() must rethrow CancellationException instead of emitting emptyPreferences()",
            caughtCancellation
        )
    }
}
