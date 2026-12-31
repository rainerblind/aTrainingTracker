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

package com.atrainingtracker.trainingtracker

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.database.SportTypeMutationNotifier
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.trainingtracker.database.EquipmentMutationNotifier
import com.atrainingtracker.trainingtracker.database.PostWorkoutCalibrationPorts
import com.atrainingtracker.trainingtracker.database.hrv.HrvPostWorkoutRepositoryRegistry
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.repositories.PersistencePortBootstrap
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.repositories.WorkoutRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Verifies cold-process eager wiring in [PersistencePortBootstrap] (`REQ-DAT-055.1`, `REQ-PER-038`,
 * `TST-DAT-055.1`, `ATT-10139`, `ATT-11067`):
 * - [HrvPostWorkoutRepositoryRegistry] resolves `WorkoutRepository` immediately after bootstrap
 *   and respects [WorkoutRepository.resetForTesting] overrides.
 * - [PostWorkoutCalibrationPorts.notifyItpmsBaselineLearned] reaches [DeviceDataRepository]
 *   immediately after bootstrap without requiring `ItpmsSessionCoordinator` initialization.
 * - Repeated [PersistencePortBootstrap.install] calls are idempotent for mutation listeners.
 * - [TrainingApplication.onCreate] eagerly installs persistence ports and mutation listeners.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PersistencePortBootstrapTest {

    @After
    fun tearDown() {
        WorkoutRepository.resetForTesting(null)
        SportTypesRepository.resetForTesting(null)
        PersistencePortBootstrap.install()
        unmockkAll()
    }

    @Test
    @Tst("TST-DAT-055.1")
    fun install_wiresHrvRepositoryRegistryAndRespectsResetForTesting() {
        val mockCtx = mockk<Context>(relaxed = true)
        val providerRepo = mockk<WorkoutRepository>(relaxed = true)
        val overrideRepo = mockk<WorkoutRepository>(relaxed = true)
        mockkObject(WorkoutRepository.Companion)
        every { WorkoutRepository.getInstance(any<Context>()) } returns providerRepo

        HrvPostWorkoutRepositoryRegistry.clearForTesting()
        assertNull(
            "Cleared registry must return null prior to bootstrap",
            HrvPostWorkoutRepositoryRegistry.resolveOrNull(mockCtx),
        )

        PersistencePortBootstrap.install()
        assertSame(
            "Bootstrapped provider must resolve WorkoutRepository.getInstance without lazy companion init",
            providerRepo,
            HrvPostWorkoutRepositoryRegistry.resolveOrNull(mockCtx),
        )

        WorkoutRepository.resetForTesting(overrideRepo)
        assertSame(
            "resetForTesting(override) must redirect HrvPostWorkoutRepositoryRegistry",
            overrideRepo,
            HrvPostWorkoutRepositoryRegistry.resolveOrNull(mockCtx),
        )

        WorkoutRepository.resetForTesting(null)
        assertSame(
            "resetForTesting(null) must clear override and fall back to registered provider",
            providerRepo,
            HrvPostWorkoutRepositoryRegistry.resolveOrNull(mockCtx),
        )
    }

    @Test
    @Tst("TST-DAT-055.1")
    fun install_wiresItpmsBaselineLearnedObserverWithoutTouchingItpmsCoordinator() {
        mockkObject(DeviceDataRepository)
        every { DeviceDataRepository.notifyBaselineCircumferenceLearned(any(), any()) } returns Unit

        PostWorkoutCalibrationPorts.clearForTesting()
        PostWorkoutCalibrationPorts.notifyItpmsBaselineLearned(42L, 2.135)
        verify(exactly = 0) { DeviceDataRepository.notifyBaselineCircumferenceLearned(any(), any()) }

        PersistencePortBootstrap.install()
        PostWorkoutCalibrationPorts.notifyItpmsBaselineLearned(42L, 2.135)
        verify(exactly = 1) { DeviceDataRepository.notifyBaselineCircumferenceLearned(42L, 2.135) }
    }

    @Test
    @Tst("TST-DAT-055.1")
    fun install_isIdempotentForSportTypeAndEquipmentMutationNotifiers() = runTest {
        PersistencePortBootstrap.install()
        PersistencePortBootstrap.install()

        val sportEvents = mutableListOf<Unit>()
        val sportJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            SportTypesRepository.sportTypesChanged.take(2).toList(sportEvents)
        }
        SportTypeMutationNotifier.notifySportTypesChanged()
        sportJob.cancel()
        assertTrue(
            "Idempotent install must emit exactly once per sport mutation (got ${sportEvents.size})",
            sportEvents.size == 1,
        )

        val equipEvents = mutableListOf<Long?>()
        val equipJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            EquipmentRepository.equipmentLinksChanged.take(2).toList(equipEvents)
        }
        EquipmentMutationNotifier.notifyEquipmentLinksChanged(99L)
        equipJob.cancel()
        assertTrue(
            "Idempotent install must emit exactly once per equipment mutation (got ${equipEvents.size})",
            equipEvents.size == 1 && equipEvents.single() == 99L,
        )
    }

    @Test
    @Tst("TST-DAT-055.1")
    fun trainingApplicationOnCreate_invokesPersistencePortBootstrapInstall() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        assertTrue(
            "Manifest application must be TrainingApplication",
            app is TrainingApplication,
        )

        val providerRepo = mockk<WorkoutRepository>(relaxed = true)
        mockkObject(WorkoutRepository.Companion)
        every { WorkoutRepository.getInstance(any<Context>()) } returns providerRepo
        mockkObject(DeviceDataRepository)
        every { DeviceDataRepository.notifyBaselineCircumferenceLearned(any(), any()) } returns Unit

        HrvPostWorkoutRepositoryRegistry.clearForTesting()
        PostWorkoutCalibrationPorts.clearForTesting()
        assertNull(
            "Cleared HRV registry must return null prior to TrainingApplication.onCreate()",
            HrvPostWorkoutRepositoryRegistry.resolveOrNull(app),
        )
        PostWorkoutCalibrationPorts.notifyItpmsBaselineLearned(7L, 2.096)
        verify(exactly = 0) { DeviceDataRepository.notifyBaselineCircumferenceLearned(any(), any()) }

        app.onCreate()

        assertSame(
            "TrainingApplication.onCreate() must eagerly wire HrvPostWorkoutRepositoryRegistry",
            providerRepo,
            HrvPostWorkoutRepositoryRegistry.resolveOrNull(app),
        )
        PostWorkoutCalibrationPorts.notifyItpmsBaselineLearned(7L, 2.096)
        verify(exactly = 1) { DeviceDataRepository.notifyBaselineCircumferenceLearned(7L, 2.096) }

        val sportEvents = mutableListOf<Unit>()
        val sportJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            SportTypesRepository.sportTypesChanged.take(2).toList(sportEvents)
        }
        SportTypeMutationNotifier.notifySportTypesChanged()
        sportJob.cancel()
        assertTrue(
            "TrainingApplication.onCreate() must wire SportTypeMutationNotifier exactly once (got ${sportEvents.size})",
            sportEvents.size == 1,
        )
    }
}
